"""AG-019 drill: empty database, challenge-C upgrade, restart, backup and restore, on a throw-away Docker Compose project.

It starts the real images against a real MySQL 8.0.46 and checks, with evidence, that

  A. an empty database starts the Agent+ images with the complete schema;
  B. a challenge-C database (full C dataset from seed_challenge_c_demo.py: orders, payments, refunds, logistics, after-sale,
     plus a product with a real uploaded image) is upgraded by migrate_agent.py without losing anything, then the new
     images serve it (products, SKUs in the Feed, the image bytes, seller and buyer login);
  C. Agent rows (receipt, checkout session, cart with a line) and the image survive a restart of every service;
  D. a backup (mysqldump + the uploads volume) restores into a brand-new empty project with identical data, images and
     Agent rows, and the restored database classifies as the latest schema;
  E. running the migration again duplicates nothing (rows, SKUs).

Only the project `oxstore-test-agentdrill` is touched (its containers and volumes are removed at the end); nothing else.

  python scripts/verify_agent_upgrade_drill.py --old-version 0.1.0-iteration4-challenge-c.1 --new-version 0.1.0-agent-stage1.1 \
         [--evidence-dir docs/iteration-agent/evidence/ag-019] [--keep]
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
import struct
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
import zlib

ROOT = Path(__file__).resolve().parents[1]
PROJECT = "oxstore-test-agentdrill"
PORT = 18088
BASE = f"http://127.0.0.1:{PORT}"
C_BASELINE_REF = "8ad0137"   # last commit before V10: the challenge-C schema.sql
LATEST_PHASE = "agent_knowledge"   # migrate_agent.py name for a V15 (latest) database
COUNT_TABLES = ["shop_order", "order_item", "payment_attempt", "payment_success", "refund_record", "order_logistics",
                "after_sale_application", "customer", "product", "category"]
results: list[dict] = []


def check(name, ok, detail: object = ""):
    results.append({"check": name, "ok": bool(ok), "detail": str(detail)[:2500]})
    print(("PASS " if ok else "FAIL ") + name + (f"  [{str(detail)[:300]}]" if detail and not ok else ""))


def png() -> bytes:
    def chunk(tag, data):
        body = tag + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body))
    raw = b"\x00" + bytes([200, 30, 30]) * 8
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 8, 1, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


class Drill:
    def __init__(self, work: Path, args):
        self.work, self.args = work, args
        self.env_file = work / ".env"
        self.secrets = {"DB_PASSWORD": secrets.token_hex(16), "JWT_SECRET": secrets.token_hex(32),
                        "ADMIN_INITIAL_PASSWORD": "Ox!" + secrets.token_hex(12), "AGENT_MERCHANT_API_KEY": secrets.token_hex(32),
                        "CUSTOMER_PASSWORD": "Cust-" + secrets.token_hex(8)}

    # -- compose helpers ------------------------------------------------------------------------------------------
    def write_env(self, version):
        s = self.secrets
        self.env_file.write_text("\n".join([
            f"OXSTORE_VERSION={version}", f"COMPOSE_PROJECT_NAME={PROJECT}", "APP_BIND_ADDRESS=127.0.0.1", f"APP_PORT={PORT}",
            f"DB_PASSWORD={s['DB_PASSWORD']}", f"JWT_SECRET={s['JWT_SECRET']}", f"ADMIN_INITIAL_PASSWORD={s['ADMIN_INITIAL_PASSWORD']}",
            f"AGENT_MERCHANT_API_KEY={s['AGENT_MERCHANT_API_KEY']}", f"PLATFORM_BASE_URL={BASE}", "AGENT_MERCHANT_ID=acp-platform",
            "AGENT_RELEASE_STAGE=1", "PAYMENT_REQUIRE_HTTPS=false"]) + "\n", encoding="utf-8")

    def compose(self, *a, check=True, timeout=600, input=None):
        cmd = ["docker", "compose", "--project-directory", str(self.work), "-f", str(self.work / "compose.yml"), *a]
        done = subprocess.run(cmd, capture_output=True, timeout=timeout, input=input)
        if check and done.returncode:
            raise RuntimeError(f"{' '.join(a)} failed: {done.stderr.decode('utf-8', errors='replace')[-600:]}")
        return done

    def up(self):
        self.compose("up", "-d", "--no-build", "--pull", "never", "--wait", "--wait-timeout", "240", timeout=400)

    def down(self, volumes=False):
        self.compose("down", *(["-v"] if volumes else []), check=False, timeout=300)

    def mysql_container(self):
        return self.compose("ps", "-q", "mysql").stdout.decode().strip()

    def sql(self, statement, database="shop", check=True):
        done = self.compose("exec", "-T", "mysql", "sh", "-c",
                            f'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --default-character-set=utf8mb4 --batch --skip-column-names {database}',
                            check=check, input=("SET NAMES utf8mb4;\n" + statement).encode("utf-8"))
        return done.stdout.decode("utf-8").replace("\r\n", "\n").strip()

    def counts(self):
        return {t: int(self.sql(f"SELECT COUNT(*) FROM {t}")) for t in COUNT_TABLES}

    # -- http helpers ---------------------------------------------------------------------------------------------
    def http(self, method, path, headers=None, data=None, timeout=30):
        request = urllib.request.Request(BASE + path, data=data, headers=headers or {}, method=method)
        try:
            with urllib.request.urlopen(request, timeout=timeout) as r:
                return r.status, r.read()
        except urllib.error.HTTPError as e:
            return e.code, e.read()

    def login(self, path, username, password):
        status, body = self.http("POST", path, {"Content-Type": "application/json"},
                                 json.dumps({"username": username, "password": password}).encode())
        return json.loads(body)["data"]["token"] if status == 200 else None

    def feed(self):
        status, body = self.http("GET", "/api/agent/feed?page=1&size=100", {
            "Authorization": "Bearer " + self.secrets["AGENT_MERCHANT_API_KEY"], "API-Version": "2026-11-19"})
        return status, (json.loads(body) if status == 200 else {})

    def upload_product(self, token, category_id, image_bytes):
        boundary = uuid.uuid4().hex
        parts = []
        for k, v in {"name": "演练商品（带图）", "price": "88.00", "category2Id": str(category_id), "stock": "7"}.items():
            parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{k}"\r\n\r\n{v}\r\n'.encode())
        parts.append((f'--{boundary}\r\nContent-Disposition: form-data; name="images"; filename="drill.png"\r\n'
                      "Content-Type: image/png\r\n\r\n").encode() + image_bytes + b"\r\n")
        parts.append(f"--{boundary}--\r\n".encode())
        status, body = self.http("POST", "/api/admin/products", {"Authorization": "Bearer " + token,
                                 "Content-Type": f"multipart/form-data; boundary={boundary}"}, b"".join(parts))
        return status, (json.loads(body).get("data") or {})

    def migrate(self, *extra):
        done = subprocess.run([sys.executable, str(ROOT / "scripts/migrate_agent.py"), "--container", self.mysql_container(),
                               "--database", "shop", "--backup-dir", str(self.work / "backups"), *extra],
                              capture_output=True, text=True, timeout=600, cwd=ROOT / "scripts")
        try:
            data = json.loads(done.stdout)
        except ValueError:
            data = {}
        return done.returncode, data, done.stderr[-400:]

    def prepare_release_folder(self, schema_text):
        """A folder shaped like an exported release (database/schema.sql, scripts/), which the seed tool expects."""
        (self.work / "database").mkdir(exist_ok=True)
        (self.work / "database/schema.sql").write_text(schema_text, encoding="utf-8")
        (self.work / "scripts").mkdir(exist_ok=True)
        shutil.copy2(ROOT / "scripts/seed_challenge_c_demo.py", self.work / "scripts/seed_challenge_c_demo.py")


def git_show(ref, path):
    return subprocess.run(["git", "show", f"{ref}:{path}"], cwd=ROOT, capture_output=True, check=True).stdout.decode("utf-8")


def drill(args, work: Path):
    d = Drill(work, args)
    shutil.copy2(ROOT / "deploy/docker/compose.yml", work / "compose.yml")
    latest_schema = (ROOT / "backend/src/main/resources/db/schema.sql").read_text(encoding="utf-8")
    c_schema = git_show(C_BASELINE_REF, "backend/src/main/resources/db/schema.sql")
    d.write_env(args.new_version)
    d.down(volumes=True)   # a leftover from an interrupted drill

    # ---- A. empty database -------------------------------------------------------------------------------------
    print("\n== A. empty database, new images")
    d.write_env(args.new_version)
    d.prepare_release_folder(latest_schema)
    d.up()
    tables = int(d.sql("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='shop'"))
    check("A1 the empty database starts with the complete schema (agent + cart tables present)",
          d.sql("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='shop' AND table_name IN "
                "('agent_idempotency_record','agent_checkout_session','agent_cart','agent_cart_item')") == "4", f"{tables} tables")
    code, data, err = d.migrate("--check-only")
    check("A2 the tool classifies a new database as the latest schema", code == 0 and data.get("phase") == LATEST_PHASE, err or data)
    status, feed = d.feed()
    check("A3 the Feed answers on an empty store (200, 0 products)", status == 200 and feed.get("total") == 0, status)
    status, _ = d.http("GET", "/api/agent/feed")
    check("A4 the Feed without the key is refused (401)", status == 401, status)
    d.down(volumes=True)

    # ---- B. challenge-C database -> upgrade -----------------------------------------------------------------------
    print("\n== B. challenge-C database with the full C dataset and an uploaded image")
    d.write_env(args.old_version)
    d.prepare_release_folder(c_schema)
    d.up()
    d.compose("stop", "backend")
    seed = subprocess.run([sys.executable, str(d.work / "scripts/seed_challenge_c_demo.py"), "reset-seed", "--container", d.mysql_container(),
                           "--database", "shop", "--confirm-reset", "shop", "--customer-password-env", "DRILL_CUSTOMER_PASSWORD"],
                          capture_output=True, text=True, timeout=300, env=dict(os.environ, DRILL_CUSTOMER_PASSWORD=d.secrets["CUSTOMER_PASSWORD"]))
    check("B1 the challenge-C dataset is seeded (orders, payments, logistics)", seed.returncode == 0, seed.stderr[-300:] or seed.stdout[-200:])
    d.compose("start", "backend")
    d.compose("up", "-d", "--wait", "--wait-timeout", "240", timeout=400)
    seller = d.login("/api/admin/auth/login", "admin", d.secrets["ADMIN_INITIAL_PASSWORD"])
    check("B2 the old stack serves and the seller can log in", seller is not None)
    category = d.sql("SELECT id FROM category WHERE parent_id IS NOT NULL ORDER BY id LIMIT 1")
    image = png()
    status, product = d.upload_product(seller, category, image)
    image_url = (product.get("images") or [None])[0]
    check("B3 a product with a real image is published through the API", status in (200, 201) and image_url, f"{status} {product}")
    status, served = d.http("GET", image_url) if image_url else (0, b"")
    check("B4 the image is served byte for byte", status == 200 and hashlib.sha256(served).hexdigest() == hashlib.sha256(image).hexdigest(), status)
    before = d.counts()
    # The seed leaves a provider "success" event stored but unprocessed; the backend's own recovery settles it some time after
    # it is running. That is a legitimate business transition (one more payment_success), not a loss, but its timing is not
    # fixed, so it is measured explicitly (B13) and the later comparisons use the settled counts.
    unprocessed_events = int(d.sql("SELECT COUNT(*) FROM payment_provider_event WHERE processed_at IS NULL"))
    print("   rows before:", before, "| unprocessed provider events:", unprocessed_events)
    # The seed tool creates orders, payments, logistics and customers; it creates no refund or after-sale rows, so those
    # two tables are counted (and must stay unchanged) but are not required to be non-empty.
    check("B5 the dataset has history to lose (orders, payments, logistics, customers, products all non-empty)",
          all(before[t] > 0 for t in ("shop_order", "payment_success", "order_logistics", "customer", "product")), before)
    buyer = d.sql("SELECT username FROM customer ORDER BY id LIMIT 1")
    check("B6 a buyer can log in before the upgrade", d.login("/api/auth/login", buyer, d.secrets["CUSTOMER_PASSWORD"]) is not None, buyer)

    print("\n== upgrade")
    d.compose("stop", "backend")
    code, data, err = d.migrate()
    check("B7 migrate_agent.py upgrades C -> latest (V10..V15), backup restorable, equals a fresh install",
          code == 0 and data.get("applied") == ["V10", "V11", "V12", "V13", "V14", "V15"] and data.get("restore_check", {}).get("digests_equal") is True
          and data.get("schema_equals_fresh_install") is True and data.get("phase_after") == LATEST_PHASE, err or data.get("error") or data)
    after = d.counts()
    check("B8 no row of history was lost or added (same counts in every table)", after == before, {t: (before[t], after[t]) for t in before if before[t] != after[t]})
    d.write_env(args.new_version)
    d.up()
    check("B9 the new images start on the upgraded database", d.http("GET", "/")[0] == 200)
    status, feed = d.feed()
    skus = [p["sku"] for p in feed.get("products", [])]
    check("B10 every product on sale is in the Feed with a unique SKU", status == 200 and feed.get("total", 0) >= 1 and len(set(skus)) == len(skus)
          and all(s.startswith("OX-") for s in skus), f"{status} {skus[:5]}")
    status, served = d.http("GET", image_url)
    check("B11 the uploaded image is still served byte for byte by the new images", status == 200 and hashlib.sha256(served).hexdigest() == hashlib.sha256(image).hexdigest(), status)
    check("B12 seller and buyer still log in", d.login("/api/admin/auth/login", "admin", d.secrets["ADMIN_INITIAL_PASSWORD"]) is not None
          and d.login("/api/auth/login", buyer, d.secrets["CUSTOMER_PASSWORD"]) is not None)

    deadline = time.time() + 240
    while time.time() < deadline and int(d.sql("SELECT COUNT(*) FROM payment_provider_event WHERE processed_at IS NULL")) > 0:
        time.sleep(3)
    settled = d.counts()
    check("B13 the new backend's own recovery settles the stored provider event: exactly that payment_success is added, nothing else moves",
          settled == {**before, "payment_success": before["payment_success"] + unprocessed_events},
          {t: (before[t], settled[t]) for t in before if before[t] != settled[t]})

    # ---- C. Agent data and restart ----------------------------------------------------------------------------------
    print("\n== C. Agent rows survive a restart of every service")
    pid = d.sql("SELECT id FROM product ORDER BY id LIMIT 1")
    d.sql("INSERT INTO agent_idempotency_record(merchant_id,http_method,resource_path,idempotency_key,request_digest,response_status,response_body) "
          f"VALUES ('acp-platform','POST','/carts','{uuid.uuid4()}','{'b' * 64}',201,'{{\"id\":\"cart_drill\"}}');"
          "INSERT INTO agent_checkout_session(public_id,merchant_id,lines_json,total_cents) VALUES ('cs_drill','acp-platform','[{\"id\":\"1\",\"quantity\":1,\"unit_price\":1000}]',1000);"
          "INSERT INTO agent_cart(public_id,merchant_id) VALUES ('cart_drill','acp-platform');"
          f"INSERT INTO agent_cart_item(cart_id,position,product_id,product_name_snapshot,unit_price_cents,quantity) SELECT id,0,{pid},'p',1000,'3' FROM agent_cart WHERE public_id='cart_drill'")
    agent_rows = lambda: d.sql("SELECT (SELECT COUNT(*) FROM agent_idempotency_record),(SELECT COUNT(*) FROM agent_checkout_session),"
                               "(SELECT COUNT(*) FROM agent_cart),(SELECT COUNT(*) FROM agent_cart_item),"
                               "(SELECT MD5(GROUP_CONCAT(CONCAT_WS('|',public_id,merchant_id,status,version) ORDER BY id)) FROM agent_cart)")
    agent_before = agent_rows()
    d.compose("restart", timeout=400)
    d.up()
    check("C1 receipt, session, cart and line are all still there after restarting every service", agent_rows() == agent_before and agent_before.startswith("1\t1\t1\t1"), agent_before)
    check("C2 history and images are still there after the restart", d.counts() == settled and
          d.http("GET", image_url)[0] == 200, d.counts())

    # ---- D. backup and restore into a brand-new project ----------------------------------------------------------------
    print("\n== D. backup, destroy, restore")
    dump = d.compose("exec", "-T", "mysql", "sh", "-c", 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysqldump -uroot --single-transaction --routines --triggers '
                     '--no-tablespaces --set-gtid-purged=OFF --hex-blob shop').stdout
    (work / "backups").mkdir(exist_ok=True)
    (work / "backups/shop.sql").write_bytes(dump)
    volume = f"{PROJECT}_uploads"
    uploads = subprocess.run(["docker", "run", "--rm", "-v", f"{volume}:/data:ro", "--entrypoint", "tar", "mysql:8.0.46", "czf", "-", "-C", "/data", "."],
                             capture_output=True, timeout=300).stdout
    (work / "backups/uploads.tar.gz").write_bytes(uploads)
    check("D1 the backup (database dump + uploads archive) is non-empty", len(dump) > 10000 and len(uploads) > 100, f"{len(dump)} / {len(uploads)} bytes")
    d.down(volumes=True)
    check("D2 the project's volumes are gone (a real loss, not a restart)",
          subprocess.run(["docker", "volume", "ls", "-q", "--filter", f"name={PROJECT}"], capture_output=True, text=True).stdout.strip() == "")
    d.prepare_release_folder(latest_schema)
    d.up()
    d.compose("stop", "backend")
    d.sql("DROP DATABASE shop; CREATE DATABASE shop CHARACTER SET utf8mb4", database="")
    d.compose("exec", "-T", "mysql", "sh", "-c", 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --default-character-set=utf8mb4 shop', input=dump)
    subprocess.run(["docker", "run", "--rm", "-i", "-v", f"{volume}:/data", "--entrypoint", "tar", "mysql:8.0.46", "xzf", "-", "-C", "/data"],
                   input=uploads, capture_output=True, timeout=300, check=True)
    d.compose("start", "backend")
    d.up()
    check("D3 the restored database has exactly the data it had (same counts)", d.counts() == settled, d.counts())
    check("D4 the Agent rows are back, byte for byte", agent_rows() == agent_before, agent_rows())
    status, served = d.http("GET", image_url)
    check("D5 the restored uploads serve the image byte for byte", status == 200 and hashlib.sha256(served).hexdigest() == hashlib.sha256(image).hexdigest(), status)
    code, data, err = d.migrate("--check-only")
    check("D6 the restored database classifies as the latest schema", code == 0 and data.get("phase") == LATEST_PHASE, err or data)
    check("D7 the restored stack serves logins and the Feed", d.login("/api/admin/auth/login", "admin", d.secrets["ADMIN_INITIAL_PASSWORD"]) is not None
          and d.feed()[0] == 200)

    # ---- E. repeat the migration ----------------------------------------------------------------------------------------
    print("\n== E. repeated migration duplicates nothing")
    skus_before = d.sql("SELECT COUNT(*), COUNT(DISTINCT sku) FROM product")
    d.compose("stop", "backend")
    for run in (1, 2):
        code, data, err = d.migrate()
        parts = {"exit_code": code, "schema_equals_fresh_install": data.get("schema_equals_fresh_install"),
                 "rows_unchanged": d.counts() == settled,
                 "row_differences": {t: (settled[t], n) for t, n in d.counts().items() if settled[t] != n},
                 "agent_rows_unchanged": agent_rows() == agent_before,
                 "skus_unchanged": d.sql("SELECT COUNT(*), COUNT(DISTINCT sku) FROM product") == skus_before}
        check(f"E{run} run {run}: repeatable, nothing changes (rows, SKUs, schema equals a fresh install)",
              code == 0 and parts["schema_equals_fresh_install"] is True and all(parts[k] for k in
              ("rows_unchanged", "agent_rows_unchanged", "skus_unchanged")),
              json.dumps({**parts, "error": err or data.get("error"), "schema_differences": data.get("schema_differences")}, ensure_ascii=False))
    d.compose("start", "backend")
    d.up()
    d.down(volumes=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--old-version", required=True)
    parser.add_argument("--new-version", required=True)
    parser.add_argument("--evidence-dir", type=Path)
    parser.add_argument("--keep", action="store_true", help="keep the working folder and the project")
    args = parser.parse_args()
    work = Path(tempfile.mkdtemp(prefix="oxdrill-"))
    started = datetime.now().astimezone()
    try:
        drill(args, work)
    finally:
        if not args.keep:
            Drill(work, args).down(volumes=True) if (work / "compose.yml").exists() else None
            shutil.rmtree(work, ignore_errors=True)
    failed = [r for r in results if not r["ok"]]
    print(f"\n{len(results) - len(failed)}/{len(results)} checks passed")
    if args.evidence_dir:
        args.evidence_dir.mkdir(parents=True, exist_ok=True)
        (args.evidence_dir / "ag019-drill-result.json").write_text(json.dumps(
            {"task": "AG-019", "old_version": args.old_version, "new_version": args.new_version, "mysql": "8.0.46",
             "started": started.isoformat(timespec="seconds"), "finished": datetime.now().astimezone().isoformat(timespec="seconds"),
             "results": results}, ensure_ascii=False, indent=2), encoding="utf-8")
        lines = ["# AG-019 空库、旧库升级、重复迁移、备份恢复与重启演练", "",
                 f"- 执行人：R5；开始 {started:%Y-%m-%d %H:%M}；真实镜像 `{args.old_version}` → `{args.new_version}`，MySQL 8.0.46，一次性 Compose 项目 `{PROJECT}`（结束即删），未触碰任何线上环境",
                 f"- 结果：**{len(results) - len(failed)}/{len(results)} 项通过**", "", "| 检查 | 结果 | 备注 |", "| --- | --- | --- |"]
        for r in results:
            lines.append(f"| {r['check']} | {'通过' if r['ok'] else '**失败**'} | {'' if r['ok'] else r['detail'].replace('|', '/')} |")
        lines += ["", "## 说明（给复核的人）", "",
                  "- 种子数据（`seed_challenge_c_demo.py`）有订单、支付、物流，**没有退款和售后记录**；这两张表照常统计，升级前后行数必须一致，但不要求非空。",
                  "- 种子里有一条已存下的服务商“支付成功”事件，状态是待处理。新后端启动后会自己处理它，使 `payment_success` 恰好多 1 行；"
                  "这是后端的正常恢复，不是迁移造成的。B13 等它处理完并断言“只多这 1 行、其他表不动”，C、D、E 对照这个稳定后的基线。",
                  "- 本演练的第一版曾在 D3/E 因为这个时机问题时好时坏地失败；原因查清后才改成 B13 的写法，没有放宽任何一项断言。", "",
                  "命令：`python scripts/verify_agent_upgrade_drill.py --old-version <旧版本> --new-version <新版本> --evidence-dir <目录>`", ""]
        (args.evidence_dir / "README.md").write_text("\n".join(lines), encoding="utf-8")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
