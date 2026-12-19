#!/usr/bin/env python3
"""Runnable ACP & Web helpers for AG-048 cases (zero dangling helper refs)."""
from __future__ import annotations

import json
from pathlib import Path
from typing import Any

from ag048_common import (
    CATALOG,
    ROOT,
    agent_headers,
    base_url,
    connect_mysql,
    http_json,
    login_customer,
    login_seller,
    new_idem_key,
    public_base_url,
    redact_headers,
    web_auth_headers,
)

FIXTURE_IDS = ROOT / "runs" / "fixture-ids.json"


def load_fixtures() -> dict:
    if not FIXTURE_IDS.exists():
        raise RuntimeError(f"Missing {FIXTURE_IDS}. Run: python3 scripts/prepare_fixtures.py")
    data = json.loads(FIXTURE_IDS.read_text(encoding="utf-8"))
    if data.get("ready") is not True:
        raise RuntimeError(f"Fixtures not ready: {data.get('blocked') or data}")
    return data


def product_id(code: str, fixtures: dict | None = None) -> str:
    fx = fixtures or load_fixtures()
    p = (fx.get("products") or {}).get(code) or {}
    pid = p.get("productId")
    if not pid:
        raise RuntimeError(f"Product {code} has no productId in fixture-ids.json")
    return str(pid)


def _envelope(method: str, url: str, headers: dict[str, str], req_body: Any, status: int, resp_headers: dict[str, str], resp_body: Any) -> dict:
    return {
        "request": {
            "method": method,
            "url": url,
            "headers": redact_headers(headers),
            "body": req_body,
        },
        "response": {
            "status": status,
            "replayed": resp_headers.get("idempotent-replayed"),
            "body": resp_body,
        },
    }


def get_discovery(env: dict[str, str], use_public: bool = False) -> dict:
    root = public_base_url(env) if use_public else base_url(env)
    url = f"{root}/.well-known/acp.json"
    hdrs = agent_headers(env)
    code, rh, body = http_json("GET", url, headers=hdrs, env=env)
    return _envelope("GET", url, hdrs, None, code, rh, body)


def get_feed(env: dict[str, str], page: str = "1", size: str = "50", use_public: bool = False) -> dict:
    root = public_base_url(env) if use_public else base_url(env)
    url = f"{root}/api/agent/feed?page={page}&size={size}"
    hdrs = agent_headers(env)
    code, rh, body = http_json("GET", url, headers=hdrs, env=env)
    return _envelope("GET", url, hdrs, None, code, rh, body)


def create_cart(env: dict[str, str], items: list[dict], buyer: dict | None = None, idem: str | None = None, merchant: str = "MERCHANT_A") -> dict:
    url = f"{base_url(env)}/carts"
    hdrs = agent_headers(env, merchant=merchant, idem=idem or new_idem_key())
    payload: dict[str, Any] = {"line_items": items}
    if buyer is not None:
        payload["buyer"] = buyer
    code, rh, body = http_json("POST", url, payload, hdrs, env=env)
    return _envelope("POST", url, hdrs, payload, code, rh, body)


def put_cart(env: dict[str, str], cart_id: str, items: list[dict], buyer: dict | None = None) -> dict:
    url = f"{base_url(env)}/carts/{cart_id}"
    hdrs = agent_headers(env)
    payload: dict[str, Any] = {"line_items": items}
    if buyer is not None:
        payload["buyer"] = buyer
    code, rh, body = http_json("PUT", url, payload, hdrs, env=env)
    return _envelope("PUT", url, hdrs, payload, code, rh, body)


def cancel_cart(env: dict[str, str], cart_id: str, idem: str | None = None) -> dict:
    url = f"{base_url(env)}/carts/{cart_id}/cancel"
    hdrs = agent_headers(env, idem=idem or new_idem_key())
    code, rh, body = http_json("POST", url, {}, hdrs, env=env)
    return _envelope("POST", url, hdrs, {}, code, rh, body)


def create_checkout(env: dict[str, str], items: list[dict], buyer: dict | None = None, idem: str | None = None, merchant: str = "MERCHANT_A") -> dict:
    url = f"{base_url(env)}/checkout_sessions"
    hdrs = agent_headers(env, merchant=merchant, idem=idem or new_idem_key())
    payload: dict[str, Any] = {"line_items": items}
    if buyer is not None:
        payload["buyer"] = buyer
    code, rh, body = http_json("POST", url, payload, hdrs, env=env)
    return _envelope("POST", url, hdrs, payload, code, rh, body)


def complete_checkout(
    env: dict[str, str],
    session_id: str,
    buyer: dict | None = None,
    shipping_address: dict | None = None,
    idem: str | None = None,
    merchant: str = "MERCHANT_A",
) -> dict:
    url = f"{base_url(env)}/checkout_sessions/{session_id}/complete"
    hdrs = agent_headers(env, merchant=merchant, idem=idem or new_idem_key())
    payload: dict[str, Any] = {}
    if buyer is not None:
        payload["buyer"] = buyer
    if shipping_address is not None:
        payload["shipping_address"] = shipping_address
    code, rh, body = http_json("POST", url, payload, hdrs, env=env)
    return _envelope("POST", url, hdrs, payload, code, rh, body)


def cancel_checkout(env: dict[str, str], session_id: str, idem: str | None = None) -> dict:
    url = f"{base_url(env)}/checkout_sessions/{session_id}/cancel"
    hdrs = agent_headers(env, idem=idem or new_idem_key())
    code, rh, body = http_json("POST", url, {}, hdrs, env=env)
    return _envelope("POST", url, hdrs, {}, code, rh, body)


def post_chat(
    env: dict[str, str],
    session_id: str,
    question: str,
    context: dict | None = None,
    idem: str | None = None,
) -> dict:
    url = f"{base_url(env)}/api/agent/chat"
    hdrs = agent_headers(env, idem=idem or new_idem_key())
    payload: dict[str, Any] = {"session_id": session_id, "question": question}
    if context is not None:
        payload["context"] = context
    code, rh, body = http_json("POST", url, payload, hdrs, timeout=30.0, env=env)
    return _envelope("POST", url, hdrs, payload, code, rh, body)


def snapshot_business_tables(env: dict[str, str]) -> dict:
    """Read-only counts of core business tables for Stage 4 zero-write proof."""
    conn = connect_mysql(env)
    try:
        out: dict[str, Any] = {}
        with conn.cursor() as cur:
            for tbl in ("product", "shop_order", "order_item", "cart_item", "after_sale_application"):
                cur.execute(f"SELECT COUNT(*) AS c FROM {tbl}")
                out[tbl] = cur.fetchone()["c"]
            cur.execute("SELECT id, sku, price, stock, status FROM product WHERE name LIKE 'AG048-%' ORDER BY id")
            out["ag048_products"] = cur.fetchall()
        return out
    finally:
        conn.close()


def web_pay_order(env: dict[str, str], account_key: str, order_id: str, method: str = "ALIPAY") -> dict:
    token = login_customer(env, account_key)
    p_url = f"{base_url(env)}/api/me/orders/{order_id}/payments"
    hdrs = web_auth_headers(token, new_idem_key())
    c1, rh1, b1 = http_json("POST", p_url, {"method": method}, hdrs, env=env)
    if c1 not in (200, 201) or not isinstance(b1, dict):
        return _envelope("POST", p_url, hdrs, {"method": method}, c1, rh1, b1)
    attempt_id = (b1.get("data") or {}).get("attemptId") or (b1.get("data") or {}).get("id")
    s_url = f"{base_url(env)}/api/me/orders/{order_id}/payments/{attempt_id}/simulate-result"
    c2, rh2, b2 = http_json("POST", s_url, {"outcome": "SUCCESS"}, web_auth_headers(token), env=env)
    return {"initiate": b1, "simulate": _envelope("POST", s_url, web_auth_headers(token), {"outcome": "SUCCESS"}, c2, rh2, b2)}


def web_seller_action(env: dict[str, str], order_id: str, action: str, carrier_code: str = "SF", tracking_no: str = "SF0480001") -> dict:
    token = login_seller(env)
    url = f"{base_url(env)}/api/admin/orders/{order_id}/actions"
    body: dict[str, Any] = {"action": action}
    if action.upper() == "SHIP":
        body["carrierCode"] = carrier_code
        body["trackingNo"] = tracking_no
    hdrs = web_auth_headers(token)
    code, rh, resp = http_json("POST", url, body, hdrs, env=env)
    return _envelope("POST", url, hdrs, body, code, rh, resp)
