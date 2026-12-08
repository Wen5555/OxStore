#!/usr/bin/env python3
"""Runnable helpers used by cases and by run_case.py.

Every former ``helper:*`` reference expands to these functions — no dangling refs.
"""
from __future__ import annotations

import json
import uuid
from pathlib import Path
from typing import Any

from c030_common import (
    ROOT,
    auth_headers,
    base_url,
    http_json,
    load_env,
    login_customer,
    login_seller,
    new_idem_key,
    urlopen as c030_urlopen,
)

FIXTURE_IDS = ROOT / "runs" / "fixture-ids.json"


def load_fixtures() -> dict:
    if not FIXTURE_IDS.exists():
        raise RuntimeError(
            f"Missing {FIXTURE_IDS}. Run: python3 scripts/prepare_fixtures.py"
        )
    data = json.loads(FIXTURE_IDS.read_text(encoding="utf-8"))
    if data.get("blocked") or data.get("ready") is False:
        raise RuntimeError(f"Fixtures not ready: {data.get('blocked') or data}")
    return data


def product_id(code: str, fixtures: dict | None = None) -> str:
    fx = fixtures or load_fixtures()
    p = fx["products"].get(code) or {}
    pid = p.get("productId")
    if not pid:
        raise RuntimeError(f"Product {code} has no productId in fixture-ids.json: {p}")
    return str(pid)


def ensure_tokens(env: dict) -> dict[str, str]:
    return {
        "A": login_customer(env, "CUSTOMER_A"),
        "B": login_customer(env, "CUSTOMER_B"),
        "S": login_seller(env),
    }


def require_ok(label: str, code: int, body: Any, expect_http=(200, 201)) -> Any:
    if code not in expect_http:
        raise RuntimeError(f"{label} failed HTTP {code}: {body}")
    if isinstance(body, dict) and "code" in body and body["code"] not in (0, 200, None):
        # ApiResponse business code: 0 means ok in this project typically
        if body.get("code") not in (0,):
            # some endpoints use code==0 for success
            if body.get("message") and code in expect_http and body.get("data") is not None:
                return body
            if body.get("code") != 0:
                raise RuntimeError(f"{label} business code={body.get('code')}: {body}")
    return body


def cart_add(env: dict, token: str, product_code: str, qty: str = "1") -> dict:
    pid = product_id(product_code)
    code, body = http_json(
        "POST",
        f"{base_url(env)}/api/me/cart/items",
        {"productId": pid},
        auth_headers(token, new_idem_key()),
    )
    require_ok(f"cart_add {product_code}", code, body)
    cart_item_id = body["data"]["cartItemId"]
    if str(qty) != "1":
        code2, body2 = http_json(
            "PATCH",
            f"{base_url(env)}/api/me/cart/items/{cart_item_id}",
            {"quantity": str(qty)},
            auth_headers(token),
        )
        require_ok(f"cart_qty {product_code}->{qty}", code2, body2)
        return {"cartItemId": cart_item_id, "quantity": str(qty), "response": body2}
    return {"cartItemId": cart_item_id, "quantity": "1", "response": body}


def cart_qty(env: dict, token: str, product: str = "P-ON-10", qty: str = "1") -> dict:
    """helper:cart_qty — clear is caller's job via reset; add+set quantity."""
    return cart_add(env, token, product, qty)


def checkout_confirm(env: dict, token: str, cart_item_ids: list[str]) -> dict:
    code, body = http_json(
        "POST",
        f"{base_url(env)}/api/me/checkout/confirmations",
        {"cartItemIds": cart_item_ids},
        auth_headers(token),
    )
    require_ok("checkout_confirm", code, body)
    return {
        "confirmationToken": body["data"]["confirmationToken"],
        "response": body,
    }


def checkout_submit(
    env: dict,
    token: str,
    confirmation_token: str | None = None,
    cart_item_ids: list[str] | None = None,
    idem: str | None = None,
    address_id: str | None = None,
) -> dict:
    """helper:checkout_submit — confirm if needed then POST /api/me/orders (C-000 addressId)."""
    if confirmation_token is None:
        if not cart_item_ids:
            raise RuntimeError("checkout_submit needs confirmation_token or cart_item_ids")
        confirmation_token = checkout_confirm(env, token, cart_item_ids)["confirmationToken"]
    key = idem or new_idem_key()
    payload = {"confirmationToken": confirmation_token}
    if address_id is None:
        try:
            fx = load_fixtures()
            address_id = (fx.get("addresses") or {}).get("ADDR-A-DEFAULT")
        except Exception:
            address_id = None
    if address_id:
        payload["addressId"] = address_id
    code, body = http_json(
        "POST",
        f"{base_url(env)}/api/me/orders",
        payload,
        auth_headers(token, key),
    )
    return {
        "http": code,
        "body": body,
        "idempotencyKey": key,
        "confirmationToken": confirmation_token,
        "orderId": (
            ((body or {}).get("data") or {}).get("orderId")
            or ((body or {}).get("data") or {}).get("id")
        )
        if isinstance(body, dict)
        else None,
        "orderNo": ((body or {}).get("data") or {}).get("orderNo") if isinstance(body, dict) else None,
        "message": (body or {}).get("message") if isinstance(body, dict) else None,
    }


def place_order(
    env: dict,
    token: str | None = None,
    product: str = "P-ON-10",
    qty: str = "1",
    account: str = "CUSTOMER_A",
) -> dict:
    """helper:place_order"""
    env = env or load_env()
    token = token or login_customer(env, account)
    cart = cart_add(env, token, product, qty)
    result = checkout_submit(env, token, cart_item_ids=[cart["cartItemId"]])
    if result["http"] not in (200, 201):
        raise RuntimeError(f"place_order failed: {result}")
    return {**result, "token": token, "cartItemId": cart["cartItemId"], "product": product, "qty": qty}


def dual_confirm(env: dict, product: str = "P-ON-1", qty: str = "1") -> dict:
    """helper:dual_confirm — A and B each confirm qty on same product (for SEQ-01)."""
    ta = login_customer(env, "CUSTOMER_A")
    tb = login_customer(env, "CUSTOMER_B")
    ca = cart_add(env, ta, product, qty)
    cb = cart_add(env, tb, product, qty)
    conf_a = checkout_confirm(env, ta, [ca["cartItemId"]])
    conf_b = checkout_confirm(env, tb, [cb["cartItemId"]])
    return {
        "A": {"token": ta, "cartItemId": ca["cartItemId"], "confirmationToken": conf_a["confirmationToken"], "idem": new_idem_key()},
        "B": {"token": tb, "cartItemId": cb["cartItemId"], "confirmationToken": conf_b["confirmationToken"], "idem": new_idem_key()},
        "productId": product_id(product),
    }


def advance_to(env: dict, order_id: str, status: str, seller_token: str | None = None) -> dict:
    """helper:advance_to — walk PLACED→…→target via admin actions."""
    token = seller_token or login_seller(env)
    chain = ["PLACED", "CONFIRMED", "PREPARED", "SHIPPED", "COMPLETED"]
    actions = {
        "CONFIRMED": ("CONFIRM", "PLACED"),
        "PREPARED": ("PREPARE", "CONFIRMED"),
        "SHIPPED": ("SHIP", "PREPARED"),
        "COMPLETED": ("COMPLETE", "SHIPPED"),
    }
    if status not in chain:
        raise RuntimeError(f"unsupported target status {status}")
    # read current
    code, body = http_json(
        "GET",
        f"{base_url(env)}/api/admin/orders/{order_id}",
        headers=auth_headers(token),
    )
    require_ok("get order", code, body)
    current = body["data"]["status"]
    target_idx = chain.index(status)
    cur_idx = chain.index(current)
    if cur_idx > target_idx:
        raise RuntimeError(f"order already {current}, cannot advance to {status}")
    for step_status in chain[cur_idx + 1 : target_idx + 1]:
        action, expected = actions[step_status]
        payload = {"action": action, "expectedStatus": expected}
        if action == "SHIP":
            payload["carrierCode"] = "SF"
            payload["trackingNo"] = "SF1234567890"
        code, body = http_json(
            "POST",
            f"{base_url(env)}/api/admin/orders/{order_id}/actions",
            payload,
            auth_headers(token),
        )
        require_ok(f"advance {action}", code, body)
        current = body["data"]["status"]
    return {"orderId": order_id, "status": current, "tokenS": token}


def order_in_status(env: dict, status: str = "PLACED", product: str = "P-ON-10", qty: str = "1") -> dict:
    """helper:order_in_status"""
    placed = place_order(env, product=product, qty=qty)
    if status == "PLACED":
        return placed
    adv = advance_to(env, str(placed["orderId"]), status)
    return {**placed, **adv}


def cancel_order(env: dict, order_id: str, expected_status: str, as_seller: bool = False, token: str | None = None) -> dict:
    """helper:cancel"""
    if as_seller:
        token = token or login_seller(env)
        path = f"/api/admin/orders/{order_id}/cancel"
    else:
        token = token or login_customer(env, "CUSTOMER_A")
        path = f"/api/me/orders/{order_id}/cancel"
    code, body = http_json(
        "POST",
        f"{base_url(env)}{path}",
        {"expectedStatus": expected_status, "reason": "C030-test"},
        auth_headers(token),
    )
    return {"http": code, "body": body, "message": (body or {}).get("message")}


def seed_terminal_orders(env: dict) -> dict:
    """helper:seed_terminal_orders — one COMPLETED and one CANCELLED."""
    completed = order_in_status(env, "COMPLETED", "P-ON-10", "1")
    cancelled = order_in_status(env, "PLACED", "P-ON-5", "1")
    c = cancel_order(env, str(cancelled["orderId"]), "PLACED", as_seller=False, token=cancelled["token"])
    return {
        "completedId": completed["orderId"],
        "cancelledId": cancelled["orderId"],
        "tokenA": completed["token"],
        "tokenS": login_seller(env),
        "cancel_result": c,
    }


def mutate_product(env: dict, product: str = "P-ON-10") -> dict:
    """helper:mutate_product — change stock after order to prove snapshot immutability."""
    token = login_seller(env)
    pid = product_id(product)
    code, body = http_json(
        "PATCH",
        f"{base_url(env)}/api/admin/products/{pid}",
        {"stock": "99"},
        auth_headers(token),
    )
    require_ok("mutate stock", code, body)
    return {"productId": pid, "newStock": "99", "response": body}


def favorite_then_offline(env: dict, product: str = "P-ON-10") -> dict:
    """helper:favorite_then_offline"""
    ta = login_customer(env, "CUSTOMER_A")
    ts = login_seller(env)
    pid = product_id(product)
    code, body = http_json("PUT", f"{base_url(env)}/api/me/favorites/{pid}", headers=auth_headers(ta))
    require_ok("favorite", code, body)
    code2, body2 = http_json(
        "POST", f"{base_url(env)}/api/admin/products/{pid}/offline", headers=auth_headers(ts)
    )
    require_ok("offline", code2, body2)
    return {"tokenA": ta, "tokenS": ts, "productId": pid}


def cart_two_lines(env: dict) -> dict:
    """helper:cart_two_lines"""
    ta = login_customer(env, "CUSTOMER_A")
    c1 = cart_add(env, ta, "P-ON-10", "1")
    c2 = cart_add(env, ta, "P-ON-5", "1")
    return {"tokenA": ta, "c1": c1["cartItemId"], "c2": c2["cartItemId"]}


def cancel_restock_matrix(env: dict) -> dict:
    """helper:cancel_restock_matrix — order that zeros AUTO_ZERO product path + MANUAL offline product context."""
    # Use P-ON-1 (stock 1): order qty 1 → stock 0 AUTO_ZERO; cancel should restock+online
    # And ensure P-OFF-M stays MANUAL offline
    placed = place_order(env, product="P-ON-1", qty="1")
    return {
        "autoZeroOrderId": placed["orderId"],
        "tokenA": placed["token"],
        "productAuto": product_id("P-ON-1"),
        "productManual": product_id("P-OFF-M"),
    }


def confirm(env: dict, token: str, cart_item_id: str) -> dict:
    return checkout_confirm(env, token, [cart_item_id])


def submit(env: dict, token: str, confirmation_token: str, idem: str | None = None) -> dict:
    return checkout_submit(env, token, confirmation_token=confirmation_token, idem=idem)



def place_awaiting_payment(env: dict, product: str = "P-ON-10", qty: str = "1", address_code: str = "ADDR-A-DEFAULT") -> dict:
    """Create order that must land in 待支付. Requires addressId (C-000)."""
    tokens = ensure_tokens(env)
    token = tokens["A"]
    fx = load_fixtures()
    address_id = (fx.get("addresses") or {}).get(address_code) or (fx.get("addresses") or {}).get("ADDR-A-DEFAULT")
    if not address_id:
        raise RuntimeError(
            f"Missing address fixture {address_code}. Run prepare_fixtures.py (POST /api/me/addresses)."
        )
    cart = cart_add(env, token, product, qty)
    conf = checkout_confirm(env, token, [cart["cartItemId"]])
    body = {"confirmationToken": conf["confirmationToken"], "addressId": address_id}
    code, resp = http_json(
        "POST",
        f"{base_url(env)}/api/me/orders",
        body,
        auth_headers(token, new_idem_key()),
    )
    return {
        "http": code,
        "response": resp,
        "tokenA": token,
        "addressId": address_id,
        "orderId": ((resp or {}).get("data") or {}).get("orderId") or ((resp or {}).get("data") or {}).get("id")
        if isinstance(resp, dict) else None,
        "note": "status must be 待支付 same instant; C-000 addressId required",
    }


def pay_success(env: dict, order_id: str, method: str = "ALIPAY") -> dict:
    """Simulated pay success via C-000 simulate-result (HTTPS required when PAYMENT_REQUIRE_HTTPS=true)."""
    token = ensure_tokens(env)["A"]
    base = base_url(env)
    code1, body1 = http_json(
        "POST",
        f"{base}/api/me/orders/{order_id}/payments",
        {"method": method},
        auth_headers(token, new_idem_key()),
    )
    attempt_id = None
    if isinstance(body1, dict):
        data = body1.get("data") or {}
        attempt_id = data.get("attemptId") or data.get("paymentId") or data.get("id")
    code2, body2 = (None, None)
    if attempt_id:
        code2, body2 = http_json(
            "POST",
            f"{base}/api/me/orders/{order_id}/payments/{attempt_id}/simulate-result",
            {"outcome": "SUCCESS"},
            auth_headers(token),
        )
    return {
        "create": (code1, body1),
        "simulate": (code2, body2),
        "attemptId": attempt_id,
        "note": "C-000 §3 method + simulate-result outcome",
    }


def get_payment(env: dict, order_id: str, token: str | None = None) -> dict:
    """GET /api/me/orders/{orderId}/payment — read local payment fact only."""
    token = token or ensure_tokens(env)["A"]
    code, body = http_json(
        "GET",
        f"{base_url(env)}/api/me/orders/{order_id}/payment",
        headers=auth_headers(token),
    )
    return {"http": code, "response": body}


def list_carriers(env: dict, token: str | None = None) -> dict:
    """GET /api/logistics/carriers"""
    token = token or ensure_tokens(env)["A"]
    code, body = http_json(
        "GET",
        f"{base_url(env)}/api/logistics/carriers",
        headers=auth_headers(token),
    )
    return {"http": code, "response": body}


def correct_tracking_number(env: dict, order_id: str, tracking_no: str, token: str | None = None) -> dict:
    """PUT /api/admin/orders/{orderId}/tracking-number"""
    token = token or ensure_tokens(env)["S"]
    code, body = http_json(
        "PUT",
        f"{base_url(env)}/api/admin/orders/{order_id}/tracking-number",
        {"trackingNo": tracking_no},
        auth_headers(token),
    )
    return {"http": code, "response": body}


def upload_after_sale_attachment(env: dict, file_path: str | Path, token: str | None = None) -> dict:
    """POST /api/me/after-sale-attachments (multipart field file)."""
    import mimetypes
    from urllib import error, request as urlrequest

    token = token or ensure_tokens(env)["A"]
    path = Path(file_path)
    boundary = f"----C030{uuid.uuid4().hex}"
    data = path.read_bytes()
    ctype = mimetypes.guess_type(str(path))[0] or "application/octet-stream"
    body = bytearray()
    body.extend(f"--{boundary}\r\n".encode())
    body.extend(
        f'Content-Disposition: form-data; name="file"; filename="{path.name}"\r\n'.encode()
    )
    body.extend(f"Content-Type: {ctype}\r\n\r\n".encode())
    body.extend(data)
    body.extend(b"\r\n")
    body.extend(f"--{boundary}--\r\n".encode())
    hdrs = {**auth_headers(token), "Content-Type": f"multipart/form-data; boundary={boundary}"}
    req = urlrequest.Request(
        f"{base_url(env)}/api/me/after-sale-attachments",
        data=bytes(body),
        headers=hdrs,
        method="POST",
    )
    try:
        with c030_urlopen(req, timeout=60) as resp:
            raw = resp.read().decode("utf-8")
            parsed = json.loads(raw) if raw else None
            return {"http": resp.status, "response": parsed}
    except error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        try:
            parsed = json.loads(raw) if raw else None
        except json.JSONDecodeError:
            parsed = {"raw": raw}
        return {"http": e.code, "response": parsed}


def advance_to_shipped(
    env: dict,
    order_id: str,
    carrier_code: str = "SF",
    tracking_no: str = "SF1234567890",
) -> dict:
    """CONFIRM→PREPARE→SHIP with C-000 logistics fields carrierCode+trackingNo."""
    token = ensure_tokens(env)["S"]
    base = base_url(env)
    out = []
    for action, expected, extra in [
        ("CONFIRM", "PAID", {}),
        ("PREPARE", "CONFIRMED", {}),
        ("SHIP", "PREPARED", {"carrierCode": carrier_code, "trackingNo": tracking_no}),
    ]:
        body = {"action": action, "expectedStatus": expected, **extra}
        out.append(http_json("POST", f"{base}/api/admin/orders/{order_id}/actions", body, auth_headers(token)))
    return {"steps": out, "note": "C-000 SHIP requires carrierCode+trackingNo"}


def run_unpaid_timeout_scan(env: dict) -> dict:
    """No manual scan HTTP in C-000. Document workaround only — do not invent endpoint."""
    return {
        "http": None,
        "response": None,
        "available": False,
        "note": (
            "C-000 未定义 POST /api/admin/jobs/unpaid-timeout/run。"
            "改用 C-046 add-boundary-order --due-in-seconds N，等待 ChallengeCJobs 扫描"
            "（C_JOBS_DELAY_MS）或写命令到期兜底。"
        ),
    }


def set_test_clock(env: dict, now_iso: str) -> dict:
    """No test-clock HTTP in C-000. Official timer ≠ editing created_at on a page."""
    return {
        "http": None,
        "response": None,
        "available": False,
        "requestedNow": now_iso,
        "note": (
            "C-000 未定义 POST /api/test/clock。"
            "24h 边界用 C-046 add-boundary-order（SQL 直插 created_at）；"
            "禁止改正式 24h 常量；禁止页面改 created_at 充当官方计时。"
        ),
    }

HELPERS = {
    "place_order": place_order,
    "cart_qty": cart_qty,
    "checkout_submit": checkout_submit,
    "dual_confirm": dual_confirm,
    "advance_to": advance_to,
    "order_in_status": order_in_status,
    "cancel": cancel_order,
    "seed_terminal_orders": seed_terminal_orders,
    "mutate_product": mutate_product,
    "favorite_then_offline": favorite_then_offline,
    "cart_two_lines": cart_two_lines,
    "cancel_restock_matrix": cancel_restock_matrix,
    "confirm": confirm,
    "submit": submit,
    # C-000 aligned
    "place_awaiting_payment": place_awaiting_payment,
    "pay_success": pay_success,
    "advance_to_shipped": advance_to_shipped,
    "run_unpaid_timeout_scan": run_unpaid_timeout_scan,
    "set_test_clock": set_test_clock,
    "get_payment": get_payment,
    "list_carriers": list_carriers,
    "correct_tracking_number": correct_tracking_number,
    "upload_after_sale_attachment": upload_after_sale_attachment,
}
