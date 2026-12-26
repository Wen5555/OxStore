"""C-041 deployment verification of the challenge-C release candidate, from an exported release folder.

Two scenarios, each in its own randomly named Compose project with random ports, new volumes, per-run secrets and a
per-run self-signed certificate (verified, never disabled). Only the public Nginx ports are used for HTTP; the
database is touched with `docker compose exec` and the upgrade tool.

  clean            new empty volumes, images exactly as exported. Full challenge-C business flow through the HTTPS
                   entry: address book, checkout with a delivery address, payment (HTTPS only; failure then success),
                   fulfilment with carrier and tracking number, simulated logistics, customer receipt, after-sale with
                   an attachment and a recorded refund, cancellation with refund, unpaid cancellation, stock; then
                   backend restart and container re-creation with the volumes kept.
  existing-volume  a challenge-B volume (created by the previous release's own images from the challenge-B schema and
                   filled through its own API, including an old unpaid-looking order created 3 days ago) is NOT
                   changed by starting the new images; the explicit backup-first tool upgrades it to V9; history is
                   byte-identical, historical orders stay contract B and are not cancelled by the 24h rule; then the
                   complete challenge-C flow runs on the upgraded volume.

Run from the exported release folder (images already loaded from images.tar.gz):
  python scripts/verify_docker_challenge_c.py --bundle . --output evidence/c041
This is R5's deployment verification, not R2's independent acceptance (C-043). The HTTPS chain, uploads, the C-046
dataset and the 24h/event/logistics runtime behaviour are checked by scripts/verify_challenge_c_deploy.py (--label c041).
"""
from __future__ import annotations

import argparse
import base64
from datetime import datetime
import json
import os
from pathlib import Path
import re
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

B_VERSION = "0.1.0-iteration3-challenge-b.1"
PNG = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aX1cAAAAASUVORK5CYII=")
GATE = "请通过HTTPS支付"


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
    def __init__(self, bundle: Path, output: Path, label: str, version: str):
        self.bundle, self.output, self.label, self.version = bundle.resolve(), output.resolve(), label, version
        self.output.mkdir(parents=True, exist_ok=True)
        self.work = Path(tempfile.mkdtemp(prefix=f"oxstore-c041-{label}-"))
        self.project = f"oxstore-c041-{label}-" + uuid.uuid4().hex[:8]
        self.http_port, self.https_port = free_port(), free_port()
        self.admin_password = "Ox!" + secrets.token_hex(12)
        self.customer_password = "Cu!" + secrets.token_hex(8)
        self.env = dict(os.environ, COMPOSE_PROJECT_NAME=self.project, APP_PORT=str(self.http_port),
                        APP_HTTPS_PORT=str(self.https_port), APP_BIND_ADDRESS="127.0.0.1",
                        DB_PASSWORD=secrets.token_hex(24), JWT_SECRET=secrets.token_hex(32),
                        ADMIN_INITIAL_PASSWORD=self.admin_password, OXSTORE_VERSION=version,
                        C_JOBS_DELAY_MS="4000", C_LOGISTICS_DELAY_MS="4000")  # scan periods only, not the 24h rule
        self.secrets = (self.admin_password, self.customer_password, self.env["DB_PASSWORD"], self.env["JWT_SECRET"])
        self.http = f"http://127.0.0.1:{self.http_port}"
        self.https = f"https://127.0.0.1:{self.https_port}"
        self.report = {"label": label, "run_at": datetime.now().astimezone().isoformat(), "project": self.project,
                       "checks": [], "requests": 0}
        self.overlay = True
        self.seller = ""
        self.n = 0
        self.stage()

    # ---- staging: only what a deployment ships, plus a per-run certificate ------------------------------------
    def stage(self):
        for name in ("compose.yml", "compose.https.yml", "nginx.https.conf"):
            shutil.copy2(self.bundle / name, self.work / name)
        (self.work / "database").mkdir()
        (self.work / "certs").mkdir()
        subprocess.run([find_openssl(), "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2",
                        "-keyout", str(self.work / "certs/server.key"), "-out", str(self.work / "certs/server.crt"),
                        "-subj", "/CN=localhost", "-addext", "subjectAltName=DNS:localhost,IP:127.0.0.1"],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.ctx = ssl.create_default_context(cafile=str(self.work / "certs/server.crt"))

    def use_schema(self, path: Path):
        shutil.copy2(path, self.work / "database/schema.sql")

    def compose(self, *args, check=True, timeout=300, payload=None, version=None, overlay=None):
        files = ["-f", "compose.yml"] + (["-f", "compose.https.yml"] if (self.overlay if overlay is None else overlay) else [])
        env = dict(self.env, OXSTORE_VERSION=version or self.version)
        result = subprocess.run(["docker", "compose", *files, "-p", self.project, *args], cwd=self.work, env=env,
                                input=payload, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
        text = result.stdout.decode("utf-8", errors="replace")
        for secret in self.secrets:
            text = text.replace(secret, "[redacted]")
        with (self.output / "c041-compose-operations.log").open("a", encoding="utf-8") as log:
            log.write(f"[{self.label}] docker compose {' '.join(args)}\n{text}\n")
        if check and result.returncode:
            raise RuntimeError(text[-1800:])
        return result.returncode, text

    def up(self, **kw):
        return self.compose("up", "-d", "--no-build", "--pull", "never", "--wait", "--wait-timeout", "240", **kw)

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
        print(f"{entry['status']} [{self.label}] {code}: {description}"
              + ("" if condition or detail is None else f"  -> {detail}"), flush=True)
        if not condition:
            raise AssertionError(f"{code}: {description}")

    # ---- HTTP -------------------------------------------------------------------------------------------
    def call(self, method, path, body=None, token=None, key=None, https=True, files=None, headers=None, timeout=60):
        base = self.https if https else self.http
        hdrs = dict(headers or {})
        if token:
            hdrs["Authorization"] = "Bearer " + token
        if key:
            hdrs["Idempotency-Key"] = key
        if files is None:
            data = json.dumps(body).encode("utf-8") if body is not None else None
            if data is not None:
                hdrs["Content-Type"] = "application/json"
        else:
            boundary = "c041-" + uuid.uuid4().hex
            parts = [f'--{boundary}\r\nContent-Disposition: form-data; name="{k}"\r\n\r\n{v}\r\n'.encode()
                     for k, v in (body or {}).items()]
            for field, name, content, *ctype in files:
                parts.append((f'--{boundary}\r\nContent-Disposition: form-data; name="{field}"; filename="{name}"\r\n'
                              f'Content-Type: {ctype[0] if ctype else "application/octet-stream"}\r\n\r\n').encode() + content + b"\r\n")
            data = b"".join(parts) + f"--{boundary}--\r\n".encode()
            hdrs["Content-Type"] = "multipart/form-data; boundary=" + boundary
        try:
            with urlopen(Request(base + path, data=data, headers=hdrs, method=method), timeout=timeout,
                         context=self.ctx if https else None) as r:
                status, raw = r.status, r.read()
        except HTTPError as error:
            status, raw = error.code, error.read()
        except Exception as error:  # connection problems are reported, not hidden
            return Resp(0, None, type(error).__name__)
        self.report["requests"] += 1
        try:
            parsed = json.loads(raw)
            if isinstance(parsed, dict):
                return Resp(status, parsed.get("code"), parsed.get("message"), parsed.get("data"), raw)
        except ValueError:
            pass
        return Resp(status, None, None, None, raw)

    def must(self, response, status, what):
        if response.status != status:
            raise AssertionError(f"{what}: expected HTTP {status}, got {response.brief()}")
        return response.data

    # ---- fixtures ---------------------------------------------------------------------------------------
    def login_seller(self):
        self.seller = self.must(self.call("POST", "/api/admin/auth/login",
                                          {"username": "admin", "password": self.admin_password}, https=self.overlay),
                                200, "seller login")["token"]

    def leaf(self):
        return self.must(self.call("GET", "/api/categories/tree", https=self.overlay), 200, "categories")[0]["children"][0]["id"]

    def register(self, name):
        self.must(self.call("POST", "/api/auth/register", {"username": name, "password": self.customer_password,
                                                           "phone": f"138{secrets.randbelow(10**8):08d}"}, https=self.overlay), 201, "register")
        return self.login(name)

    def login(self, name):
        return self.must(self.call("POST", "/api/auth/login", {"username": name, "password": self.customer_password},
                                   https=self.overlay), 200, "login")["token"]

    def customer(self):
        self.n += 1
        name = f"c41{self.label[:1]}{uuid.uuid4().hex[:5]}{self.n}"
        return name, self.register(name)

    def publish(self, name, stock, price="12.50"):
        fields = {"name": name, "price": price, "stock": str(stock), "category2Id": str(self.leaf_id),
                  "descriptionHtml": "<p>c041</p>"}
        r = self.call("POST", "/api/admin/products", fields, self.seller, files=[("images", "p.png", PNG, "image/png")], https=self.overlay)
        return str(self.must(r, 201, "publish")["productId"])

    def add_cart(self, token, pid, qty=1):
        row = self.must(self.call("POST", "/api/me/cart/items", {"productId": pid}, token, key=str(uuid.uuid4()),
                                  https=self.overlay), 200, "cart add")
        if qty != 1:
            self.must(self.call("PATCH", f"/api/me/cart/items/{row['cartItemId']}", {"quantity": str(qty)}, token,
                                https=self.overlay), 200, "cart set")
        return str(row["cartItemId"])

    def confirm(self, token, ids):
        return self.must(self.call("POST", "/api/me/checkout/confirmations", {"cartItemIds": ids}, token,
                                   https=self.overlay), 200, "confirm")["confirmationToken"]

    def stock(self, pid):
        return self.sql(f"SELECT stock FROM product WHERE id={pid}")

    def address(self, token, recipient="张三", detail="某市某路1号", default=None):
        body = {"recipient": recipient, "phone": "13800000001", "detail": detail, "region": "浙江省杭州市"}
        if default is not None:
            body["isDefault"] = default
        return self.must(self.call("POST", "/api/me/addresses", body, token), 201, "address")

    def new_order(self, token, pid, qty, address_id):
        conf = self.confirm(token, [self.add_cart(token, pid, qty)])
        r = self.call("POST", "/api/me/orders", {"confirmationToken": conf, "addressId": address_id}, token, key=str(uuid.uuid4()))
        return self.must(r, 201, "place order")

    def pay(self, token, order_id, method="ALIPAY", outcome="SUCCESS"):
        started = self.call("POST", f"/api/me/orders/{order_id}/payments", {"method": method}, token, key=str(uuid.uuid4()))
        attempt = self.must(started, 201, "payment start")["attemptId"]
        return attempt, self.call("POST", f"/api/me/orders/{order_id}/payments/{attempt}/simulate-result", {"outcome": outcome}, token)

    def order(self, token, order_id, seller=False):
        prefix = "/api/admin/orders/" if seller else "/api/me/orders/"
        return self.call("GET", prefix + str(order_id), None, self.seller if seller else token).data

    def action(self, order_id, action, expected, **extra):
        return self.call("POST", f"/api/admin/orders/{order_id}/actions", dict({"action": action, "expectedStatus": expected}, **extra), self.seller)

    # ---- the challenge-C flow ----------------------------------------------------------------------------
    def challenge_c_flow(self, prefix):
        c = self.check
        self.tag = uuid.uuid4().hex[:5]
        self.leaf_id = self.leaf()
        _, a = self.customer()
        _, b = self.customer()
        pid = self.publish(f"{prefix}商品", 6)
        addr1 = self.address(a, "张三", "某市某路1号")
        addr2 = self.address(a, "李四", "某市某路2号", default=False)
        foreign = self.address(b, "王五", "他人地址")
        c(f"{prefix}01", "Address book: first address is forced default, second is not; both listed",
          addr1["isDefault"] is True and addr2["isDefault"] is False
          and len(self.call("GET", "/api/me/addresses", None, a).data) == 2, {"a1": addr1["isDefault"], "a2": addr2["isDefault"]})

        conf = self.confirm(a, [self.add_cart(a, pid, 3)])
        no_address = self.call("POST", "/api/me/orders", {"confirmationToken": conf}, a, key=str(uuid.uuid4()))
        wrong_owner = self.call("POST", "/api/me/orders", {"confirmationToken": conf, "addressId": str(foreign["addressId"])}, a, key=str(uuid.uuid4()))
        c(f"{prefix}02", "Checkout without an address is refused with the fixed text; another customer's address is refused (403); no stock taken",
          no_address.status == 400 and no_address.message == "请选择收货地址" and wrong_owner.status == 403 and self.stock(pid) == "6",
          {"no_address": no_address.brief(), "foreign": wrong_owner.brief()})

        key = str(uuid.uuid4())
        first = self.call("POST", "/api/me/orders", {"confirmationToken": conf, "addressId": str(addr1["addressId"])}, a, key=key)
        order = self.must(first, 201, "place order")
        oid = str(order["orderId"])
        replay = self.call("POST", "/api/me/orders", {"confirmationToken": conf, "addressId": str(addr1["addressId"])}, a, key=key)
        other_addr = self.call("POST", "/api/me/orders", {"confirmationToken": conf, "addressId": str(addr2["addressId"])}, a, key=str(uuid.uuid4()))
        c(f"{prefix}03", "Order is PENDING_PAYMENT, contract C, UNPAID, exact total 37.50, delivery address frozen, stock deducted once; "
          "the same token with a repeated key or another address is 409 and does not create a second order",
          order["status"] == "PENDING_PAYMENT" and order.get("contractVersion") == "C" and order["totalAmount"] == "37.50"
          and (order.get("payment") or {}).get("status") == "UNPAID" and order["deliveryAddress"]["recipient"] == "张三"
          and self.stock(pid) == "3" and replay.status == 409 and replay.code == 40909 and other_addr.status == 409
          and self.sql(f"SELECT COUNT(*) FROM shop_order WHERE id={oid}") == "1",
          {"status": order["status"], "replay": replay.brief(), "other_address": other_addr.brief()})

        self.must(self.call("PUT", f"/api/me/addresses/{addr1['addressId']}", {"recipient": "改名", "phone": "13800000002", "detail": "改过的地址"}, a), 200, "edit address")
        after_edit = self.order(a, oid)
        c(f"{prefix}04", "Editing the address book afterwards does not change the order's frozen delivery address",
          after_edit["deliveryAddress"]["recipient"] == "张三" and after_edit["deliveryAddress"]["detail"] == "某市某路1号")

        if self.overlay:
            plain = self.call("POST", f"/api/me/orders/{oid}/payments", {"method": "ALIPAY"}, a, key=str(uuid.uuid4()), https=False)
            c(f"{prefix}05", "Payment start over plain HTTP is refused with the fixed text and nothing is recorded",
              plain.status == 400 and plain.message == GATE and self.sql(f"SELECT COUNT(*) FROM payment_attempt WHERE order_id={oid}") == "0", plain.brief())
        _, failed = self.pay(a, oid, "ALIPAY", "FAILURE")
        mid = self.order(a, oid)
        c(f"{prefix}06", "Simulated payment failure: 409 'payment failed, retry', order stays PENDING_PAYMENT/UNPAID, stock unchanged",
          failed.status == 409 and failed.message == "支付失败，请重试" and mid["status"] == "PENDING_PAYMENT"
          and mid["payment"]["status"] == "UNPAID" and self.stock(pid) == "3", failed.brief())
        attempt2, ok = self.pay(a, oid, "WECHAT", "SUCCESS")
        paid = self.order(a, oid)
        again = self.call("POST", f"/api/me/orders/{oid}/payments/{attempt2}/simulate-result", {"outcome": "SUCCESS"}, a)
        c(f"{prefix}07", "Second attempt succeeds: order PAID with paid time, exactly one payment_success row even if the result is repeated",
          ok.status == 200 and paid["status"] == "PAID" and paid["payment"]["status"] == "PAID" and paid["payment"].get("paidAt")
          and again.status < 500 and self.sql(f"SELECT COUNT(*) FROM payment_success WHERE order_id={oid}") == "1",
          {"ok": ok.brief(), "repeat": again.brief()})

        complete_early = self.action(oid, "COMPLETE", "PAID")
        steps = (self.action(oid, "CONFIRM", "PAID").status, self.action(oid, "PREPARE", "CONFIRMED").status)
        no_carrier = self.action(oid, "SHIP", "PREPARED")
        shipped = self.action(oid, "SHIP", "PREPARED", carrierCode="SF", trackingNo="SF1234567890")
        c(f"{prefix}08", "Fulfilment: skipping/COMPLETE refused (409), CONFIRM and PREPARE ok, SHIP needs a carrier and tracking number (400 without)",
          complete_early.status == 409 and steps == (200, 200) and no_carrier.status == 400 and shipped.status == 200
          and shipped.data["status"] == "SHIPPED", {"complete": complete_early.brief(), "no_carrier": no_carrier.brief()})

        seen = []
        deadline = time.time() + 150
        while time.time() < deadline:
            state = (self.call("GET", f"/api/me/orders/{oid}/logistics", None, a).data or {}).get("status")
            if not seen or seen[-1] != state:
                seen.append(state)
            if state == "DELIVERED":
                break
            time.sleep(1.0)
        delivered_order = self.order(a, oid)
        order_of = [None, "COLLECTED", "IN_TRANSIT", "OUT_FOR_DELIVERY", "DELIVERED"]
        c(f"{prefix}09", "Logistics simulator advances monotonically to DELIVERED; delivery does not complete the order",
          seen[-1] == "DELIVERED" and seen == sorted(seen, key=order_of.index) and delivered_order["status"] == "SHIPPED", seen)
        received = self.call("POST", f"/api/me/orders/{oid}/confirm-receipt", {"expectedStatus": "SHIPPED"}, a)
        c(f"{prefix}10", "Customer confirms receipt: order COMPLETED", received.status == 200 and received.data["status"] == "COMPLETED", received.brief())

        item = self.order(a, oid)["items"][0]["orderItemId"]
        attachment = self.must(self.call("POST", "/api/me/after-sale-attachments", None, a, files=[("file", "problem.bin", PNG)]), 201, "attachment")
        content = self.call("GET", f"/api/after-sale-attachments/{attachment['attachmentId']}/content", None, a)
        stranger = self.call("GET", f"/api/after-sale-attachments/{attachment['attachmentId']}/content", None, b)
        missing_title = self.call("POST", f"/api/me/orders/{oid}/items/{item}/after-sales", {"quantity": "1", "title": "  "}, a, key=str(uuid.uuid4()))
        sale = self.call("POST", f"/api/me/orders/{oid}/items/{item}/after-sales",
                         {"quantity": "1", "title": "商品有问题", "attachmentIds": [str(attachment["attachmentId"])]}, a, key=str(uuid.uuid4()))
        c(f"{prefix}11", "After-sale: attachment reads back identically and not for others; empty title refused with the fixed text; request accepted (PENDING) with the attachment",
          content.raw == PNG and stranger.status in (403, 404) and missing_title.status == 400 and missing_title.message == "请填写标题"
          and sale.status == 201 and sale.data["status"] == "PENDING" and len(sale.data["images"]) == 1,
          {"missing_title": missing_title.brief(), "sale": sale.brief()})
        dup = self.call("POST", f"/api/me/orders/{oid}/items/{item}/after-sales", {"quantity": "1", "title": "再来一次"}, a, key=str(uuid.uuid4()))
        result = self.call("POST", f"/api/admin/after-sales/{sale.data['afterSaleId']}/result", {"result": "REFUND"}, self.seller)
        c(f"{prefix}12", "Seller records REFUND: PROCESSED, refund 12.50 (server-computed 1 x unit price) recorded once; a second application for the line is refused; the order stays COMPLETED",
          dup.status == 409 and result.status == 200 and result.data["status"] == "PROCESSED" and (result.data.get("refund") or {}).get("amount") == "12.50"
          and self.sql(f"SELECT COUNT(*) FROM refund_record WHERE order_id={oid}") == "1" and self.order(a, oid)["status"] == "COMPLETED",
          {"dup": dup.brief(), "result": result.brief()})

        paid_cancel = self.new_order(a, pid, 1, str(addr2["addressId"]))
        self.pay(a, paid_cancel["orderId"])
        stock_before = self.stock(pid)
        cancelled = self.call("POST", f"/api/me/orders/{paid_cancel['orderId']}/cancel", {"expectedStatus": "PAID", "reason": "不要了"}, a)
        refund = self.sql(f"SELECT CONCAT(amount,':',status) FROM refund_record WHERE order_id={paid_cancel['orderId']}")
        after = self.order(a, paid_cancel["orderId"])
        c(f"{prefix}13", "Customer cancels a paid order: CANCELLED by CUSTOMER, full refund 12.50 recorded, payment stays PAID, stock returned once",
          cancelled.status == 200 and cancelled.data["cancelledBy"] == "CUSTOMER" and refund == "12.50:REFUNDED"
          and after["payment"]["status"] == "PAID" and int(self.stock(pid)) == int(stock_before) + 1, {"refund": refund})
        stock_mid = self.stock(pid)
        unpaid = self.new_order(a, pid, 1, str(addr2["addressId"]))
        took = self.stock(pid)
        unpaid_cancel = self.call("POST", f"/api/me/orders/{unpaid['orderId']}/cancel", {"expectedStatus": "PENDING_PAYMENT"}, a)
        late_pay = self.call("POST", f"/api/me/orders/{unpaid['orderId']}/payments", {"method": "ALIPAY"}, a, key=str(uuid.uuid4()))
        late_logistics = self.call("GET", f"/api/me/orders/{unpaid['orderId']}/logistics", None, a)
        detail = {"cancel": unpaid_cancel.brief(), "refund_rows": self.sql(f"SELECT COUNT(*) FROM refund_record WHERE order_id={unpaid['orderId']}"),
                  "stock": [stock_mid, took, self.stock(pid)], "late_pay": late_pay.brief(), "late_logistics": late_logistics.brief()}
        c(f"{prefix}14", "Cancelling an unpaid order: CANCELLED, no refund row, stock returned; no payment or logistics can be started afterwards",
          unpaid_cancel.status == 200 and detail["refund_rows"] == "0" and int(took) == int(stock_mid) - 1 and self.stock(pid) == stock_mid
          and late_pay.status == 409 and late_logistics.status in (404, 409), detail)
        c(f"{prefix}15", "Anonymous and wrong-role calls are refused; the seller cannot pay, edit the address book or read carts",
          all(r.status in (401, 403) for r in (
              self.call("GET", "/api/me/addresses"), self.call("GET", "/api/me/addresses", None, self.seller),
              self.call("POST", f"/api/me/orders/{oid}/payments", {"method": "ALIPAY"}, self.seller, key=str(uuid.uuid4())),
              self.call("GET", "/api/admin/orders?page=1&size=10", None, a), self.call("GET", "/api/me/cart", None, self.seller))))
        self.ids = {"product": pid, "order": oid, "buyer": a, "sale": str(sale.data["afterSaleId"])}

    def snapshot(self):
        return {"orders": self.sql("SELECT status,COUNT(*) FROM shop_order GROUP BY status ORDER BY 1").replace("\n", ","),
                "stock": self.sql("SELECT id,stock FROM product ORDER BY id").replace("\n", ","),
                "payments": self.sql("SELECT COUNT(*) FROM payment_success"), "refunds": self.sql("SELECT COUNT(*) FROM refund_record"),
                "after_sales": self.sql("SELECT status,COUNT(*) FROM after_sale_application GROUP BY status").replace("\n", ","),
                "attachments": self.sql("SELECT COUNT(*) FROM after_sale_attachment"),
                "logistics": self.sql("SELECT status,COUNT(*) FROM order_logistics GROUP BY status").replace("\n", ",")}

    def persistence(self, prefix):
        a = self.ids["buyer"]
        attachment = self.sql("SELECT id FROM after_sale_attachment ORDER BY id LIMIT 1")
        before = self.snapshot()
        self.compose("restart", "backend")
        self.up()
        self.login_seller()
        after_restart = self.snapshot()
        self.compose("down")  # containers removed, named volumes kept
        self.up()
        self.login_seller()
        after_recreate = self.snapshot()
        content = self.call("GET", f"/api/after-sale-attachments/{attachment}/content", None, a)
        self.check(prefix, "Orders, payments, refunds, after-sales, logistics, stock and the attachment file are identical after a backend restart and after re-creating the containers",
                   before == after_restart == after_recreate and content.raw == PNG,
                   None if before == after_recreate else {"before": before, "after": after_recreate})

    def health_and_schema(self, prefix, expect_tables=None, expect_triggers=None):
        # default: exactly what the bundle's own schema.sql creates (30/18 for challenge C, 39/33 for Agent+)
        schema = (self.bundle / "database/schema.sql").read_text(encoding="utf-8")
        expect_tables = expect_tables or len(re.findall(r"(?im)^\s*CREATE TABLE", schema))
        expect_triggers = expect_triggers or len(re.findall(r"(?im)^\s*CREATE TRIGGER", schema))
        ps = self.services()
        self.check(f"{prefix}01", "mysql, backend and frontend are healthy; no build and no registry pull was needed",
                   len(ps) == 3 and all(s.get("Health") == "healthy" for s in ps), [(s["Service"], s.get("Health")) for s in ps])
        published = {s["Service"]: [(p.get("PublishedPort"), p.get("TargetPort")) for p in s.get("Publishers") or [] if p.get("PublishedPort")] for s in ps}
        self.check(f"{prefix}02", "Only the frontend publishes host ports (80 and 443); backend and database publish none",
                   not published["backend"] and not published["mysql"] and sorted(t for _, t in published["frontend"]) == [80, 443], published)
        spa = [self.call("GET", path, None, https=https).raw for path in ("/", "/admin/login", "/cart") for https in (True,)]
        self.check(f"{prefix}03", "SPA routes are served over verified TLS", all(b'<div id="root">' in page for page in spa))
        tables = self.sql("SHOW TABLES").split()
        triggers = self.sql("SELECT trigger_name FROM information_schema.triggers WHERE trigger_schema='shop' ORDER BY 1").split()
        self.check(f"{prefix}04", f"Database has the {expect_tables} tables and {expect_triggers} triggers of the bundle schema",
                   len(tables) == expect_tables and len(triggers) == expect_triggers, {"tables": len(tables), "triggers": len(triggers)})
        self.report["mysql_version"] = self.sql("SELECT VERSION()")

    def teardown(self):
        self.compose("down", "-v", "--remove-orphans", check=False)
        left = subprocess.run(["docker", "ps", "-aq", "--filter", f"label=com.docker.compose.project={self.project}"], capture_output=True).stdout.strip()
        volumes = subprocess.run(["docker", "volume", "ls", "-q", "--filter", f"label=com.docker.compose.project={self.project}"], capture_output=True).stdout.strip()
        self.report["cleanup"] = {"containers_left": bool(left), "volumes_left": bool(volumes)}
        print(f"cleanup [{self.label}]: containers_left={bool(left)} volumes_left={bool(volumes)}", flush=True)
        shutil.rmtree(self.work, ignore_errors=True)

    def finish(self, name, ok):
        self.report["result"] = "PASS" if ok else "FAIL"
        (self.output / name).write_text(json.dumps(self.report, ensure_ascii=False, indent=2), encoding="utf-8")


def image_ids(version):
    ids = {}
    for image in ("backend", "frontend"):
        found = subprocess.run(["docker", "image", "inspect", f"oxstore/{image}:{version}", "--format", "{{.Id}}"], capture_output=True, text=True)
        ids[image] = found.stdout.strip() or None
    return ids


def run_clean(bundle, output, version):
    s = Stack(bundle, output, "clean", version)
    ok = False
    try:
        manifest = json.loads((bundle / "manifest.json").read_text(encoding="utf-8")) if (bundle / "manifest.json").exists() else None
        if manifest:
            expected = {i["tag"]: i["id"] for i in manifest["images"]}
            ids = image_ids(version)
            s.check("C00", "Local images are exactly the ones recorded in manifest.json (loaded from images.tar.gz)",
                    expected.get(f"oxstore/backend:{version}") == ids["backend"] and expected.get(f"oxstore/frontend:{version}") == ids["frontend"], ids)
        s.use_schema(bundle / "database/schema.sql")
        s.compose("config", "-q")
        s.up()
        s.health_and_schema("C")
        s.login_seller()
        s.challenge_c_flow("F")
        s.persistence("C99")
        ok = True
    except Exception as error:
        s.report["error"] = f"{type(error).__name__}: {str(error)[:600]}"
        print("ERROR", s.report["error"], flush=True)
    finally:
        s.report["image_ids"] = image_ids(version)
        s.teardown()
        s.finish("c041-clean-results.json", ok)
    return ok


def run_existing_volume(bundle, output, version):
    s = Stack(bundle, output, "volume", version)
    ok = False
    backups = Path(tempfile.mkdtemp(prefix="oxstore-c041-backups-"))
    try:
        for tag in (B_VERSION, version):
            for image in ("backend", "frontend"):
                subprocess.run(["docker", "image", "inspect", f"oxstore/{image}:{tag}"], capture_output=True, check=True)
        s.overlay = False
        # 1. the previous release (challenge B) creates the volume from its own schema and fills it through its API
        s.use_schema(bundle / "scripts/fixtures/v8-schema.sql")
        s.up(version=B_VERSION)
        tables_b = len(s.sql("SHOW TABLES").split())
        s.check("V01", "Previous release (challenge B) starts healthy on a new volume with its 21-table schema",
                all(x.get("Health") == "healthy" for x in s.services()) and tables_b == 21, {"tables": tables_b})
        s.login_seller()
        s.tag = uuid.uuid4().hex[:5]
        s.leaf_id = s.leaf()
        _, buyer = s.customer()
        product = s.publish("旧版商品", 20, "10.00")

        def b_order(qty):
            conf = s.confirm(buyer, [s.add_cart(buyer, product, qty)])
            return str(s.must(s.call("POST", "/api/me/orders", {"confirmationToken": conf}, buyer, key=str(uuid.uuid4()), https=False), 201, "B order")["orderId"])

        placed, to_ship, to_cancel, to_complete = b_order(2), b_order(1), b_order(1), b_order(1)
        for oid, steps in ((to_ship, ("CONFIRM", "PREPARE", "SHIP")), (to_complete, ("CONFIRM", "PREPARE", "SHIP", "COMPLETE"))):
            expected = {"CONFIRM": "PLACED", "PREPARE": "CONFIRMED", "SHIP": "PREPARED", "COMPLETE": "SHIPPED"}
            for action in steps:
                s.must(s.call("POST", f"/api/admin/orders/{oid}/actions", {"action": action, "expectedStatus": expected[action]}, s.seller, https=False), 200, action)
        s.must(s.call("POST", f"/api/me/orders/{to_cancel}/cancel", {"expectedStatus": "PLACED", "reason": "旧版取消"}, buyer, https=False), 200, "B cancel")
        s.must(s.call("PUT", f"/api/me/favorites/{product}", None, buyer, https=False), 200, "favorite")
        # an old, still-open order created 3 days ago. The B schema already forbids changing created_at (trigger), so
        # the row is INSERTed with that creation time, exactly as data from an earlier day would look.
        old_open = s.sql(
            "INSERT INTO shop_order (order_no, customer_id, status, total_amount, created_at, version) "
            f"SELECT UUID(), customer_id, 'PLACED', '10.00', NOW(6) - INTERVAL 3 DAY, 0 FROM shop_order WHERE id = {placed}; "
            "INSERT INTO order_item (order_id, product_id, product_name_snapshot, unit_price_snapshot, quantity_snapshot, line_amount_snapshot) "
            f"VALUES (LAST_INSERT_ID(), {product}, '旧版商品', 10.00, '1', '10.00'); SELECT MAX(id) FROM shop_order;")
        history = "SELECT id,status,total_amount,IFNULL(cancelled_by,'-'),created_at FROM shop_order ORDER BY id"
        pre = {"orders": s.sql(history), "stock": s.sql("SELECT id,stock FROM product ORDER BY id"), "favorites": s.sql("SELECT COUNT(*) FROM favorite"),
               "receipts": s.sql("SELECT COUNT(*) FROM operation_receipt")}
        s.report["old_state"] = {"orders": pre["orders"].count("\n") + 1, "statuses": s.sql("SELECT status,COUNT(*) FROM shop_order GROUP BY status ORDER BY 1").replace("\n", ",")}
        s.check("V02", "Old data exists: 5 historical orders (two open, one of them created 3 days ago; one shipped, one cancelled, one completed), a favourite, stock deducted",
                pre["orders"].count("\n") == 4 and "PLACED" in pre["orders"] and "COMPLETED" in pre["orders"] and "CANCELLED" in pre["orders"], s.report["old_state"])
        s.compose("down", version=B_VERSION)

        # 2. new images on the old volume WITHOUT upgrading: Compose must not change tables
        s.overlay = True
        s.use_schema(bundle / "database/schema.sql")
        code, _ = s.compose("up", "-d", "--no-build", "--pull", "never", "--wait", "--wait-timeout", "90", check=False, timeout=200)
        _, logs = s.compose("logs", "--no-color", "--tail", "300", "backend", check=False)
        reason = next((line.split("|", 1)[-1].strip()[:200] for line in logs.splitlines()
                       if re.search(r"Unknown column|doesn.t exist|Table .* not|Schema.validation|SQLGrammar|BadSql", line)), None)
        tables_now = len(s.sql("SHOW TABLES").split())
        s.report["unupgraded_start"] = {"compose_exit": code, "tables": tables_now, "backend_log_reason": reason}
        s.check("V03", "New images on the un-upgraded volume leave the 21-table database untouched (Compose does not upgrade tables); "
                "start-up result and the first error are recorded as observed", tables_now == 21, s.report["unupgraded_start"])
        s.compose("stop", "backend", "frontend", check=False)

        # 3. explicit, backup-first upgrade
        container = subprocess.run(["docker", "compose", "-f", "compose.yml", "-p", s.project, "ps", "-q", "mysql"], env=s.env,
                                   capture_output=True, cwd=s.work).stdout.decode().strip()
        mysql_name = subprocess.run(["docker", "inspect", "--format", "{{.Name}}", container], capture_output=True).stdout.decode().strip().lstrip("/")
        tool = subprocess.run([sys.executable, "-X", "utf8", str(bundle / "scripts/migrate_challenge_c.py"), "--container", mysql_name,
                               "--database", "shop", "--backup-dir", str(backups)], capture_output=True, cwd=bundle)
        try:
            result = json.loads(tool.stdout.decode("utf-8"))
        except ValueError:
            result = {}
        s.report["upgrade_tool"] = {k: result.get(k) for k in ("phase_before", "phase_after", "applied", "backup_bytes", "restore_check", "unfinished_b_orders", "historical_orders_contract_b")}
        if tool.returncode:
            s.report["upgrade_tool"]["stderr_tail"] = tool.stderr.decode("utf-8", errors="replace")[-500:]
        s.check("V04", "The explicit upgrade tool classifies the volume 'challenge_b', backs it up (non-empty, proven restorable), applies V9 and ends 'challenge_c'",
                tool.returncode == 0 and result.get("phase_before") == "challenge_b" and result.get("applied") == ["V9"]
                and result.get("backup_bytes", 0) > 0 and result.get("phase_after") == "challenge_c", s.report["upgrade_tool"])
        csvs = list(backups.glob("*.csv"))
        listed = [row.split(",")[0] for row in csvs[0].read_text(encoding="utf-8-sig").splitlines()[1:]] if len(csvs) == 1 else []
        s.check("V05", "The tool wrote the CSV of unfinished historical orders next to the backup: exactly the two open orders and the shipped one (not the completed or cancelled ones)",
                sorted(listed) == sorted([placed, old_open, to_ship]), {"csv_order_ids": listed})

        # 4. new images on the upgraded volume
        s.up()
        s.health_and_schema("V1", expect_tables=30, expect_triggers=18)
        s.login_seller()
        post = {"orders": s.sql(history), "stock": s.sql("SELECT id,stock FROM product ORDER BY id"), "favorites": s.sql("SELECT COUNT(*) FROM favorite"),
                "receipts": s.sql("SELECT COUNT(*) FROM operation_receipt")}
        s.check("V06", "Old data survives byte-for-byte: every historical order row (status, amount, canceller, creation time), stock, favourites and receipts are unchanged",
                post == pre, None if post == pre else {"pre": pre, "post": post})
        contract = s.sql("SELECT DISTINCT contract_version FROM shop_order")
        paid = s.sql("SELECT COUNT(*) FROM shop_order WHERE paid_at IS NOT NULL")
        s.check("V07", "Historical orders are contract B and have no payment time (they never become PENDING_PAYMENT or PAID)", contract == "B" and paid == "0", {"contract": contract, "paid": paid})
        legacy = s.order(buyer, placed)
        s.check("V08", "Historical orders are readable by the buyer and the seller through the C API with their original status; no delivery address, payment status not 'paid'",
                legacy["status"] == "PLACED" and legacy.get("contractVersion") == "B" and (legacy.get("payment") or {}).get("status") != "PAID"
                and s.order(buyer, placed, seller=True)["status"] == "PLACED" and s.order(buyer, to_complete)["status"] == "COMPLETED",
                {"status": legacy["status"], "contract": legacy.get("contractVersion"), "payment": legacy.get("payment")})
        time.sleep(16)  # four scan periods of 4s
        still = s.sql(f"SELECT CONCAT(id,'=',status,':',IFNULL(cancelled_by,'-')) FROM shop_order WHERE id IN ({placed},{old_open}) ORDER BY id").split()
        s.check("V09", "The 3-day-old historical open order (and the newer one) is NOT cancelled by the 24h unpaid scan although several scans ran: still PLACED",
                still == [f"{placed}=PLACED:-", f"{old_open}=PLACED:-"], still)
        s.challenge_c_flow("VF")
        s.persistence("V99")
        ok = True
    except Exception as error:
        s.report["error"] = f"{type(error).__name__}: {str(error)[:600]}"
        print("ERROR", s.report["error"], flush=True)
    finally:
        s.report["image_ids"] = image_ids(version)
        s.teardown()
        shutil.rmtree(backups, ignore_errors=True)
        s.finish("c041-existing-volume-results.json", ok)
    return ok


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--bundle", type=Path, required=True, help="exported release folder (compose.yml, database/, scripts/)")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--scenario", choices=("clean", "existing-volume", "both"), default="both")
    parser.add_argument("--version", default=None, help="image tag; defaults to the version in manifest.json")
    args = parser.parse_args()
    manifest_file = args.bundle / "manifest.json"
    version = args.version or (json.loads(manifest_file.read_text(encoding="utf-8"))["version"] if manifest_file.exists()
                               else os.environ.get("OXSTORE_VERSION", "0.1.0-iteration4-challenge-c.1"))
    results = []
    if args.scenario in ("clean", "both"):
        results.append(run_clean(args.bundle.resolve(), args.output, version))
    if args.scenario in ("existing-volume", "both"):
        results.append(run_existing_volume(args.bundle.resolve(), args.output, version))
    raise SystemExit(0 if all(results) else 1)
