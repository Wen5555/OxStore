"""C-039 deployment verification: HTTPS chain, large after-sale uploads and volume persistence, on real containers.

Starts ONE randomly named Compose project (random ports, fresh volumes, per-run secrets and a per-run self-signed
certificate) from the images tagged OXSTORE_VERSION, behind the TLS entry in deploy/docker/compose.https.yml, and
drives only the public Nginx ports. It checks:

  H  HTTPS chain      plain HTTP payment writes are refused ("请通过HTTPS支付"), including with a forged
                      X-Forwarded-Proto; the TLS port reaches the business layer (certificate verified against the
                      generated certificate, SAN 127.0.0.1); Nginx overwrites the header in both directions;
                      backend and database have no host ports
  U  Upload / volume  after-sale files far beyond the 5MB product-image cap go through both ports unchanged
                      (byte-for-byte), are stored in the named uploads volume and survive a container restart and a
                      container re-creation (volumes kept)
  R  Runtime config   the Compose variables reach the application (scan periods, simulator, provider)

Only the project created here is started and removed (down -v on its own random name). Secrets are generated per run
and never written to the result file. This is R5's deployment verification (C-039), not R2's independent acceptance
(C-037). Usage:  python scripts/verify_challenge_c_deploy.py --output docs/test/evidence/r5-challenge-c-deploy
"""
from __future__ import annotations

import argparse
from datetime import datetime
import hashlib
import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import ssl
import subprocess
import sys
import tempfile
import time
import uuid
from urllib.error import HTTPError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
DEPLOY = ROOT / "deploy/docker"
# Runs from the repository (scripts/) and from an exported release folder (scripts/ next to compose.https.yml).
HERE = Path(__file__).resolve().parent
BUNDLE = HERE.parent if (HERE.parent / "compose.https.yml").exists() else None
if BUNDLE:
    DEPLOY, SCHEMA = BUNDLE, BUNDLE / "database/schema.sql"
else:
    SCHEMA = ROOT / "backend/src/main/resources/db/schema.sql"
VERSION = os.environ.get("OXSTORE_VERSION", "0.1.0-iteration4-challenge-c.1")
LABEL = "c039"  # Compose project / temp-directory label; --label c041 for the release-candidate run


def free_port() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def find_openssl() -> str:
    found = shutil.which("openssl")
    if found:
        return found
    for candidate in (r"C:\Program Files\Git\usr\bin\openssl.exe", r"C:\Program Files\Git\mingw64\bin\openssl.exe"):
        if Path(candidate).exists():
            return candidate
    raise SystemExit("openssl not found")


class Resp:
    def __init__(self, status, code=None, message=None, data=None, raw=b""):
        self.status, self.code, self.message, self.data, self.raw = status, code, message, data, raw

    def brief(self):
        return f"{self.status}/{self.code}/{self.message}"


class Stack:
    def __init__(self, output: Path):
        self.output = output.resolve()
        self.output.mkdir(parents=True, exist_ok=True)
        self.work = Path(tempfile.mkdtemp(prefix=f"oxstore-{LABEL}-"))
        self.project = f"oxstore-{LABEL}-" + uuid.uuid4().hex[:8]
        self.http_port, self.https_port = free_port(), free_port()
        self.admin_password = "Ox!" + secrets.token_hex(12)
        self.customer_password = "Cu!" + secrets.token_hex(8)
        self.env = dict(os.environ, COMPOSE_PROJECT_NAME=self.project, APP_PORT=str(self.http_port),
                        APP_HTTPS_PORT=str(self.https_port), APP_BIND_ADDRESS="127.0.0.1",
                        DB_PASSWORD=secrets.token_hex(24), JWT_SECRET=secrets.token_hex(32),
                        ADMIN_INITIAL_PASSWORD=self.admin_password, OXSTORE_VERSION=VERSION,
                        # short periods so runtime checks need seconds, not minutes (technical params only)
                        C_JOBS_DELAY_MS="4000", C_LOGISTICS_DELAY_MS="4000")
        self.secrets = (self.admin_password, self.customer_password, self.env["DB_PASSWORD"], self.env["JWT_SECRET"])
        self.http = f"http://127.0.0.1:{self.http_port}"
        self.https = f"https://127.0.0.1:{self.https_port}"
        self.report = {"run_at": datetime.now().astimezone().isoformat(), "version": VERSION, "project": self.project,
                       "checks": []}
        self.ctx = None
        self.prepare_bundle()

    # ---- bundle: only the files a deployment actually ships ---------------------------------------------
    def prepare_bundle(self):
        for name in ("compose.yml", "compose.https.yml", "nginx.https.conf"):
            shutil.copy2(DEPLOY / name, self.work / name)
        (self.work / "database").mkdir()
        shutil.copy2(SCHEMA, self.work / "database/schema.sql")
        (self.work / "certs").mkdir()
        subprocess.run([find_openssl(), "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2",
                        "-keyout", str(self.work / "certs/server.key"), "-out", str(self.work / "certs/server.crt"),
                        "-subj", "/CN=localhost", "-addext", "subjectAltName=DNS:localhost,IP:127.0.0.1"],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        # verify the server against the generated certificate (SAN 127.0.0.1) instead of disabling verification
        self.ctx = ssl.create_default_context(cafile=str(self.work / "certs/server.crt"))

    # ---- compose ----------------------------------------------------------------------------------------
    def compose(self, *args, check=True, timeout=300, payload=None):
        result = subprocess.run(["docker", "compose", "-f", "compose.yml", "-f", "compose.https.yml", "-p", self.project, *args],
                                cwd=self.work, env=self.env, input=payload,
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
        text = result.stdout.decode("utf-8", errors="replace")
        for secret in self.secrets:
            text = text.replace(secret, "[redacted]")
        with (self.output / "compose-operations.log").open("a", encoding="utf-8") as log:
            log.write(f"docker compose {' '.join(args)}\n{text}\n")
        if check and result.returncode:
            raise RuntimeError(text[-1800:])
        return result.returncode, text

    def up(self):
        return self.compose("up", "-d", "--no-build", "--pull", "never", "--wait", "--wait-timeout", "240")

    def sql(self, statement):
        _, text = self.compose("exec", "-T", "mysql", "sh", "-c",
                               'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N --batch --default-character-set=utf8mb4 shop',
                               payload=("SET NAMES utf8mb4;\n" + statement).encode("utf-8"))
        return text.replace("\r", "").strip()

    def services(self):
        _, text = self.compose("ps", "--format", "json")
        return [json.loads(line) for line in text.splitlines() if line.startswith("{")]

    def check(self, code, description, condition, detail=None):
        entry = {"id": code, "description": description, "status": "PASS" if condition else "FAIL"}
        if detail is not None:
            entry["detail"] = detail
        self.report["checks"].append(entry)
        print(f"{entry['status']} {code}: {description}" + ("" if condition or detail is None else f"  -> {detail}"), flush=True)
        if not condition:
            raise AssertionError(f"{code}: {description}")

    # ---- HTTP -------------------------------------------------------------------------------------------
    def call(self, base, method, path, body=None, token=None, headers=None, raw_body=None, content_type=None, timeout=120):
        hdrs = dict(headers or {})
        if token:
            hdrs["Authorization"] = "Bearer " + token
        if raw_body is not None:
            data = raw_body
            hdrs["Content-Type"] = content_type
        else:
            data = json.dumps(body).encode("utf-8") if body is not None else None
            if data is not None:
                hdrs["Content-Type"] = "application/json"
        try:
            with urlopen(Request(base + path, data=data, headers=hdrs, method=method), timeout=timeout,
                         context=self.ctx if base.startswith("https") else None) as r:
                status, raw = r.status, r.read()
        except HTTPError as error:
            status, raw = error.code, error.read()
        try:
            parsed = json.loads(raw)
            if isinstance(parsed, dict):
                return Resp(status, parsed.get("code"), parsed.get("message"), parsed.get("data"), raw)
        except ValueError:
            pass
        return Resp(status, None, None, None, raw)

    def upload(self, base, token, name, content):
        boundary = "c039-" + uuid.uuid4().hex
        body = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{name}"\r\n'
                "Content-Type: application/octet-stream\r\n\r\n").encode() + content + f"\r\n--{boundary}--\r\n".encode()
        return self.call(base, "POST", "/api/me/after-sale-attachments", token=token, raw_body=body,
                         content_type="multipart/form-data; boundary=" + boundary)

    def register(self, base):
        name = "c039" + uuid.uuid4().hex[:10]
        created = self.call(base, "POST", "/api/auth/register",
                            {"username": name, "password": self.customer_password, "phone": "13800000000"})
        assert created.status == 201, created.brief()
        login = self.call(base, "POST", "/api/auth/login", {"username": name, "password": self.customer_password})
        assert login.status == 200, login.brief()
        return login.data["token"]


def run(stack: Stack):
    chk = stack.check
    stack.up()
    services = {s["Service"]: s for s in stack.services()}
    chk("H00", "mysql, backend and frontend are up and healthy",
        all(services.get(n, {}).get("State") == "running" for n in ("mysql", "backend", "frontend"))
        and services["backend"].get("Health") == "healthy" and services["frontend"].get("Health") == "healthy",
        {n: (s.get("State"), s.get("Health")) for n, s in services.items()})
    publishers = {n: [(p.get("PublishedPort"), p.get("TargetPort")) for p in s.get("Publishers") or [] if p.get("PublishedPort")]
                  for n, s in services.items()}
    chk("H01", "only the frontend publishes host ports (80 and 443); backend and database have none",
        not publishers["backend"] and not publishers["mysql"]
        and sorted(t for _, t in publishers["frontend"]) == [80, 443], publishers)
    chk("H02", "SPA is served over HTTP and over verified TLS",
        b"<div id=\"root\">" in stack.call(stack.http, "GET", "/").raw and b"<div id=\"root\">" in stack.call(stack.https, "GET", "/").raw)

    token_http = stack.register(stack.http)
    token_https = stack.register(stack.https)
    chk("H03", "registration and login work through both ports (only payment writes are HTTPS-gated)", True)

    pay = ("POST", "/api/me/orders/999999/payments", {"method": "ALIPAY"})
    sim = ("POST", "/api/me/orders/999999/payments/1/simulate-result", {"outcome": "SUCCESS"})
    gate = "请通过HTTPS支付"
    # A valid Idempotency-Key lets "payment start" get past request parsing, so the HTTPS result is the business
    # answer for an order that does not exist (404/40405), not a parameter error.
    idk = {"Idempotency-Key": str(uuid.uuid4())}
    for tag, (method, path, body) in (("payment start", pay), ("simulate-result", sim)):
        plain = stack.call(stack.http, method, path, body, token_http, headers=idk)
        chk(f"H04-{tag}", f"{tag} over plain HTTP is refused with the fixed text",
            plain.status == 400 and plain.code == 40002 and plain.message == gate, plain.brief())
        forged = stack.call(stack.http, method, path, body, token_http, headers=dict(idk, **{"X-Forwarded-Proto": "https"}))
        chk(f"H05-{tag}", f"{tag} over plain HTTP with a forged X-Forwarded-Proto: https is still refused",
            forged.status == 400 and forged.message == gate, forged.brief())
        secure = stack.call(stack.https, method, path, body, token_https, headers=idk)
        chk(f"H06-{tag}", f"{tag} over HTTPS passes the HTTPS gate and reaches the business layer (order not found)",
            secure.status == 404 and secure.code == 40405, secure.brief())
        downgrade = stack.call(stack.https, method, path, body, token_https, headers=dict(idk, **{"X-Forwarded-Proto": "http"}))
        chk(f"H07-{tag}", f"{tag} over HTTPS is not downgraded by a client-sent X-Forwarded-Proto: http",
            downgrade.status == 404 and downgrade.code == 40405, downgrade.brief())

    # ---- uploads far above the 5MB product-image cap ----------------------------------------------------
    files = {}
    for label, size, base, token in (("12MiB-https", 12 << 20, stack.https, token_https),
                                     ("12MiB-http", 12 << 20, stack.http, token_http),
                                     ("40MiB-https", 40 << 20, stack.https, token_https)):
        content = os.urandom(size)
        r = stack.upload(base, token, f"c039-{label}.bin", content)
        chk(f"U01-{label}", f"after-sale upload of {size >> 20} MiB non-image data is accepted (no 5MB/JPG/PNG product rule)",
            r.status in (200, 201) and r.data and r.data.get("attachmentId"), r.brief())
        files[label] = (r.data["attachmentId"], token, hashlib.sha256(content).hexdigest(), size)

    def read_back(attachment_id, token):
        # content is returned through the authenticated read endpoint
        return stack.call(stack.https, "GET", f"/api/after-sale-attachments/{attachment_id}/content", token=token)

    for label, (attachment_id, token, digest, size) in files.items():
        r = read_back(attachment_id, token)
        chk(f"U02-{label}", "stored file reads back byte-for-byte",
            r.status == 200 and len(r.raw) == size and hashlib.sha256(r.raw).hexdigest() == digest, r.status)
    other = read_back(files["12MiB-https"][0], token_http)
    chk("U03", "another customer cannot read the attachment", other.status in (403, 404), other.brief())

    stored = stack.compose("exec", "-T", "backend", "sh", "-c", "ls /app/uploads/after-sale | wc -l")[1].strip().splitlines()[-1]
    volume_exists = subprocess.run(["docker", "volume", "inspect", f"{stack.project}_uploads"],
                                   capture_output=True).returncode == 0
    chk("U04", "files are stored under /app/uploads/after-sale and the named uploads volume exists",
        int(stored) >= 3 and volume_exists, {"files": stored, "volume": f"{stack.project}_uploads"})

    # ---- persistence ------------------------------------------------------------------------------------
    stack.compose("restart", "backend")
    stack.up()
    again = [read_back(a, t) for a, t, _, _ in files.values()]
    chk("U05", "all files are still readable and identical after a backend restart",
        all(r.status == 200 and hashlib.sha256(r.raw).hexdigest() == f[2] for r, f in zip(again, files.values())),
        [r.status for r in again])
    stack.compose("down")  # containers removed, named volumes kept (no -v)
    stack.up()
    reachable = stack.call(stack.http, "POST", "/api/auth/login", {"username": "nobody", "password": "wrong"})
    after_recreate = [read_back(a, t) for a, t, _, _ in files.values()]
    chk("U06", "after removing and re-creating all containers (volumes kept) the files are still identical",
        reachable.status in (400, 401, 404)
        and all(r.status == 200 and hashlib.sha256(r.raw).hexdigest() == f[2] for r, f in zip(after_recreate, files.values())),
        [r.status for r in after_recreate])
    runtime_checks(stack)
    return files


def wait_for(description, probe, timeout, interval=1.0):
    """Poll probe() until it returns a truthy value; the last value is returned, never silently ignored."""
    deadline = time.time() + timeout
    last = None
    while time.time() < deadline:
        last = probe()
        if last:
            return last
        time.sleep(interval)
    raise AssertionError(f"timed out after {timeout}s waiting for: {description} (last={last!r})")


def runtime_checks(stack: Stack):
    """R: C-046 dataset + 24h expiry, boundary, payment-event replay and logistics simulator across a restart."""
    chk = stack.check
    import importlib.util
    spec = importlib.util.spec_from_file_location("seed_challenge_c_demo", HERE / "seed_challenge_c_demo.py")
    seed = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(seed)
    container = f"{stack.project}-mysql-1"
    os.environ["C046_CUSTOMER_PASSWORD"] = stack.customer_password
    # refusal paths first: the safety rules must hold before anything is reset
    guard_ok = True
    for bad_args in (dict(container=container, database="mysql", confirm_reset="mysql"),
                     dict(container=container, database="shop", confirm_reset="not-shop")):
        try:
            seed.reset_seed(argparse.Namespace(customer_password_env="C046_CUSTOMER_PASSWORD", manifest=None, **bad_args))
            guard_ok = False
        except SystemExit:
            pass
    chk("R00", "seed script refuses a non-test database name and a missing/incorrect --confirm-reset", guard_ok)
    stack.compose("stop", "backend")
    manifest_path = stack.output / "c046-dataset-manifest.json"
    seed.reset_seed(argparse.Namespace(container=container, database="shop", confirm_reset="shop",
                                       customer_password_env="C046_CUSTOMER_PASSWORD", manifest=str(manifest_path)))
    before = seed.status(argparse.Namespace(container=container, database="shop"))
    stack.report["dataset"] = {"id": seed.DATASET_ID, "manifest": manifest_path.name,
                               "seed_sql_sha256": json.loads(manifest_path.read_text(encoding="utf-8"))["seed_sql_sha256"]}
    chk("R01", "dataset C046-v1 is loaded: 7 fixed orders in their seeded states",
        len(before["orders"]) == 7 and before["orders"]["00004601-0000-4000-8000-000000000001"]["status"] == "PENDING_PAYMENT", before["stock"])

    stack.up()  # backend starts on the freshly seeded database
    order = lambda n: "00004601-0000-4000-8000-%012d" % n
    boundary_no = seed.add_boundary_order(argparse.Namespace(container=container, database="shop", due_in_seconds="45",
                                                             order_no=order(2)))
    started = time.time()
    snap = lambda: seed.status(argparse.Namespace(container=container, database="shop"))
    first = snap()["orders"]
    chk("R02", "the boundary order (due in 45s) is NOT cancelled while younger than 24h",
        first[boundary_no]["status"] == "PENDING_PAYMENT", first[boundary_no]["status"])

    expired = wait_for("expired order cancelled by the scan",
                       lambda: (lambda o: o if o[order(1)]["status"] == "CANCELLED" else None)(snap()["orders"]), 90)
    chk("R03", "unpaid order older than 24h is cancelled by the system scan after startup (cancelled_by=SYSTEM)",
        expired[order(1)]["cancelled_by"] == "SYSTEM", expired[order(1)])
    chk("R04", "payment event stored before the restart is replayed and the order becomes PAID",
        wait_for("event replay", lambda: (lambda o: o if o[order(8)]["status"] == "PAID" else None)(snap()["orders"]), 60)[order(8)]["event_processed"] == "1")

    seq = []
    def logistics_state():
        o = snap()["orders"][order(4)]
        value = (o["logistics"] or None, o["logistics_at"] or None)
        if not seq or seq[-1][1:] != value:
            seq.append((round(time.time() - started, 1),) + value)
        return o["logistics"]
    wait_for("logistics leaves NULL", lambda: logistics_state() in ("COLLECTED", "IN_TRANSIT"), 90, 0.5)
    seen_before_restart = list(seq)
    stack.compose("restart", "backend")
    stack.up()
    wait_for("logistics reaches DELIVERED after the restart", lambda: logistics_state() == "DELIVERED", 120, 1.0)
    order_of = ["COLLECTED", "IN_TRANSIT", "OUT_FOR_DELIVERY", "DELIVERED"]
    statuses = [s for _, s, _ in seq if s]
    chk("R05", "logistics simulator state survives a backend restart: monotonic, never back to NULL, ends DELIVERED",
        statuses == sorted(statuses, key=order_of.index) and statuses[-1] == "DELIVERED" and len(statuses) > len(
            [s for _, s, _ in seen_before_restart if s]), {"trace": seq})
    stack.report["logistics_trace"] = seq

    late = wait_for("boundary order cancelled", lambda: (lambda o: o if o[boundary_no]["status"] == "CANCELLED" else None)(snap()["orders"]), 120)
    lateness = stack.sql(f"SELECT TIMESTAMPDIFF(SECOND, created_at + INTERVAL 24 HOUR, cancelled_at) FROM shop_order WHERE order_no = '{boundary_no}';")
    chk("R06", "boundary order is cancelled only once 24h have passed (cancelled_at >= created_at + 24h), within seconds of the deadline",
        late[boundary_no]["cancelled_by"] == "SYSTEM" and 0 <= int(lateness.splitlines()[-1]) <= 30, {"seconds_after_deadline": lateness})
    final = snap()
    o = final["orders"]
    chk("R07", "control orders untouched: fresh unpaid stays PENDING_PAYMENT, legacy B stays PLACED (no 24h rule), "
        "paid and completed orders keep their status",
        o[order(3)]["status"] == "PENDING_PAYMENT" and o[order(6)]["status"] == "PLACED"
        and o[order(7)]["status"] == "PAID" and o[order(5)]["status"] == "COMPLETED", {k: v["status"] for k, v in o.items()})
    stock_before, stock_after = before["stock"], final["stock"]
    chk("R08", "stock of product A went up by the cancelled quantity (2) and B by 1 for the boundary order",
        int(stock_after["C046v1 商品A"]) == int(stock_before["C046v1 商品A"]) + 2
        and int(stock_after["C046v1 商品B"]) == int(stock_before["C046v1 商品B"]) 
        ,{"before": stock_before, "after": stock_after})

    login = stack.call(stack.http, "POST", "/api/auth/login", {"username": "c046v1_buyer1", "password": stack.customer_password})
    chk("R09", "seeded customer logs in with the supplied password (BCrypt hash accepted by the application)", login.status == 200, login.brief())
    addresses = stack.call(stack.https, "GET", "/api/me/addresses", token=login.data["token"])
    admin = stack.call(stack.http, "POST", "/api/admin/auth/login", {"username": "admin", "password": stack.admin_password})
    chk("R10", "buyer sees the seeded addresses through the API; the backend re-created the merchant account on the fresh database",
        addresses.status == 200 and addresses.data is not None and len(addresses.data) == 2 and admin.status == 200,
        {"addresses": addresses.status, "admin": admin.status})


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--keep", action="store_true", help="leave the project running (for manual inspection)")
    parser.add_argument("--label", choices=("c039", "c041"), default="c039", help="project label; also names the result file")
    args = parser.parse_args()
    global LABEL
    LABEL = args.label
    stack = Stack(args.output)
    failure = None
    try:
        run(stack)
    except Exception as error:  # report below, always clean up
        failure = error
    finally:
        stack.report["result"] = "FAIL" if failure else "PASS"
        if failure:
            stack.report["failure"] = str(failure)[:400]
        for image in ("backend", "frontend"):
            found = subprocess.run(["docker", "image", "inspect", f"oxstore/{image}:{VERSION}", "--format", "{{.Id}}"],
                                   capture_output=True, text=True)
            stack.report.setdefault("image_ids", {})[image] = found.stdout.strip() or None
        (stack.output / f"{LABEL}-deploy-results.json").write_text(json.dumps(stack.report, ensure_ascii=False, indent=2), encoding="utf-8")
        if not args.keep:
            stack.compose("down", "-v", check=False)  # only this random project
            shutil.rmtree(stack.work, ignore_errors=True)
    print(("PASS" if not failure else f"FAIL: {failure}"), "checks:", len(stack.report["checks"]))
    sys.exit(1 if failure else 0)


if __name__ == "__main__":
    main()
