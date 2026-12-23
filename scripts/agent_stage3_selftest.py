#!/usr/bin/env python3
"""阶段 3 并发自测（AG-050 / AG-054 的开发自测，不代替 R2 独立验收）。

对一套正在运行的本地或演练环境发真实 HTTP 请求。会建订单、扣库存，不要对正式数据运行。

需要的环境变量：AGENT_MERCHANT_API_KEY、ADMIN_INITIAL_PASSWORD、SMS_OUTBOX_DIR（与后端一致，脚本从中读验证码）。
"""
import argparse
import json
import os
import random
import sys
import threading
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

WORKERS = 10


def http(base, method, path, body=None, headers=None):
    data = None if body is None else json.dumps(body).encode("utf-8")
    request = urllib.request.Request(base + path, data=data, method=method, headers=headers or {})
    if data is not None:
        request.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return response.status, json.loads(response.read() or b"null"), response.headers
    except urllib.error.HTTPError as error:
        return error.code, json.loads(error.read() or b"null"), error.headers


def together(calls):
    """Start all calls at the same moment and return their results in order."""
    barrier = threading.Barrier(len(calls))
    results = [None] * len(calls)

    def run(index, call):
        barrier.wait()
        results[index] = call()

    threads = [threading.Thread(target=run, args=(i, c)) for i, c in enumerate(calls)]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    return results


class Shop:
    def __init__(self, base, key, admin_password, outbox):
        self.base, self.key, self.outbox = base.rstrip("/"), key, Path(outbox)
        status, body, _ = http(self.base, "POST", "/api/admin/auth/login",
                               {"username": "admin", "password": admin_password})
        assert status == 200, body
        self.seller = body["data"]["token"]

    def acp(self, path, body=None, key=None):
        return http(self.base, "POST", path, body, {
            "Authorization": "Bearer " + self.key, "API-Version": "2026-11-19",
            "Idempotency-Key": key or str(uuid.uuid4())})

    def session(self, product, quantity=1):
        status, body, _ = self.acp("/checkout_sessions",
                                   {"line_items": [{"id": str(product), "quantity": quantity}]})
        assert status == 201, body
        return body["id"]

    def complete(self, session, phone, key=None):
        return self.acp(f"/checkout_sessions/{session}/complete", {"buyer": {"phone": phone}}, key)

    def web(self, method, path, body=None, token=None, extra=None):
        headers = {"Authorization": "Bearer " + token} if token else {}
        headers.update(extra or {})
        return http(self.base, method, path, body, headers)

    def login(self, phone):
        status, body, _ = self.web("POST", "/api/auth/phone/code", {"phone": phone})
        assert status == 200, body
        code = (self.outbox / f"{phone}.txt").read_text(encoding="utf-8").strip()
        status, body, _ = self.web("POST", "/api/auth/phone/login", {"phone": phone, "code": code})
        assert status == 200, body
        return body["data"]["token"]

    def paid_and_prepared(self, order, buyer):
        status, body, _ = self.web("POST", f"/api/me/orders/{order}/payments", {"method": "ALIPAY"}, buyer,
                                   {"Idempotency-Key": str(uuid.uuid4())})
        assert status == 201, body
        attempt = body["data"]["attemptId"]
        status, body, _ = self.web("POST", f"/api/me/orders/{order}/payments/{attempt}/simulate-result",
                                   {"outcome": "SUCCESS"}, buyer)
        assert status == 200, body
        for action, expected in (("CONFIRM", "PAID"), ("PREPARE", "CONFIRMED")):
            status, body, _ = self.web("POST", f"/api/admin/orders/{order}/actions",
                                       {"action": action, "expectedStatus": expected}, self.seller)
            assert status == 200, body

    def ship(self, order):
        return self.web("POST", f"/api/admin/orders/{order}/actions",
                        {"action": "SHIP", "expectedStatus": "PREPARED", "carrierCode": "SF",
                         "trackingNo": "SF" + uuid.uuid4().hex[:12]}, self.seller)


def new_phone():
    return "138" + "".join(random.choice("0123456789") for _ in range(8))


def order_row(permalink):
    return permalink.rsplit("/", 1)[1]


def codes(results):
    tally = {}
    for status, body, _ in results:
        label = f"{status}" if status < 300 else f"{status} {body.get('code')}"
        tally[label] = tally.get(label, 0) + 1
    return tally


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", default="http://127.0.0.1:8080")
    parser.add_argument("--product", type=int, required=True, help="库存充足的商品 ID")
    parser.add_argument("--limited", type=int, required=True, help="库存恰好为 5 的商品 ID")
    args = parser.parse_args()
    shop = Shop(args.base, os.environ["AGENT_MERCHANT_API_KEY"], os.environ["ADMIN_INITIAL_PASSWORD"],
                os.environ["SMS_OUTBOX_DIR"])
    report, failures = [], []

    def check(name, passed, detail):
        report.append({"check": name, "passed": bool(passed), "detail": detail})
        print(("PASS " if passed else "FAIL ") + name + "  " + json.dumps(detail, ensure_ascii=False))
        if not passed:
            failures.append(name)

    session, phone, key = shop.session(args.product), new_phone(), str(uuid.uuid4())
    results = together([lambda: shop.complete(session, phone, key)] * WORKERS)
    orders = {body.get("order", {}).get("id") for _, body, _ in results}
    replays = sum(1 for _, _, headers in results if headers.get("Idempotent-Replayed") == "true")
    check("同键并发下单只建一单", codes(results) == {"200": WORKERS} and len(orders) == 1 and replays == WORKERS - 1,
          {"responses": codes(results), "orders": len(orders), "replayed": replays})

    session, phone = shop.session(args.product), new_phone()
    results = together([lambda: shop.complete(session, phone)] * WORKERS)
    orders = {body.get("order", {}).get("id") for _, body, _ in results}
    check("异键并发下单一成九拒",
          codes(results) == {"200": 1, "409 ORDER_ALREADY_EXISTS": WORKERS - 1} and len(orders) == 1,
          {"responses": codes(results), "orders": len(orders)})

    sessions = [shop.session(args.limited) for _ in range(WORKERS)]
    results = together([lambda s=s, p=new_phone(): shop.complete(s, p) for s in sessions])
    # a sold-out product takes itself offline, so "nothing left" is checked by asking for one more
    after = shop.acp("/checkout_sessions", {"line_items": [{"id": str(args.limited), "quantity": 1}]})
    check("末 5 件 10 人抢不超卖",
          codes(results) == {"200": 5, "409 STOCK_NOT_ENOUGH": 5} and after[0] == 409,
          {"responses": codes(results), "oneMore": f"{after[0]} {after[1].get('code')}"})

    phone = new_phone()
    sessions = [shop.session(args.product) for _ in range(WORKERS)]
    results = together([lambda s=s: shop.complete(s, phone) for s in sessions])
    buyer = shop.login(phone)
    status, body, _ = shop.web("GET", "/api/me/orders?page=1&size=50", token=buyer)
    check("同一新手机号并发下单只建一个账号", codes(results) == {"200": WORKERS} and body["data"]["total"] == WORKERS,
          {"responses": codes(results), "ordersOfAccount": body["data"]["total"]})

    mine = [order_row(body["order"]["permalink_url"]) for _, body, _ in results]
    address = {"recipient": "自测", "phone": phone, "detail": "学正街 18 号"}
    results = together([lambda: shop.web("PUT", f"/api/me/orders/{mine[0]}/delivery-address", address, buyer)]
                       * WORKERS)
    tally = codes(results)
    check("并发补址只生效一次", tally.get("200") == 1 and sum(tally.values()) == WORKERS
          and all(status in (200, 409) for status, _, _ in results), {"responses": tally})

    outcomes, broken = {"shipped": 0, "refused": 0}, []
    for order in mine[1:]:
        shop.paid_and_prepared(order, buyer)
        shipped, supplied = together([
            lambda o=order: shop.ship(o),
            lambda o=order: shop.web("PUT", f"/api/me/orders/{o}/delivery-address", address, buyer)])
        _, body, _ = shop.web("GET", f"/api/me/orders/{order}", token=buyer)
        current = body["data"]
        outcomes["shipped" if shipped[0] == 200 else "refused"] += 1
        expected = "SHIPPED" if shipped[0] == 200 else "PREPARED"
        if supplied[0] != 200 or current["status"] != expected or current["deliveryAddress"] is None \
                or shipped[0] not in (200, 409):
            broken.append({"order": order, "ship": shipped[0], "address": supplied[0], "status": current["status"]})
        time.sleep(0.05)
    check("补址与发货对撞不出现无地址已发货", not broken, {"rounds": len(mine) - 1, **outcomes, "broken": broken})

    print(f"\n{len(report) - len(failures)}/{len(report)} 通过")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
