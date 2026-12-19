#!/usr/bin/env python3
"""AG-048 helper CLI — named entrypoints referenced by cases (no dangling refs)."""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from ag048_common import load_env  # noqa: E402
import helpers_lib as H  # noqa: E402


def main() -> int:
    p = argparse.ArgumentParser()
    p.add_argument(
        "cmd",
        choices=[
            "get_discovery",
            "get_feed",
            "create_cart",
            "put_cart",
            "cancel_cart",
            "create_checkout",
            "complete_checkout",
            "cancel_checkout",
            "post_chat",
            "snapshot_business_tables",
            "web_pay_order",
            "web_seller_action",
        ],
    )
    p.add_argument("--public", action="store_true")
    p.add_argument("--page", default="1")
    p.add_argument("--size", default="50")
    p.add_argument("--product", default="P-STD-10")
    p.add_argument("--qty", type=int, default=1)
    p.add_argument("--items-json", default="")
    p.add_argument("--buyer-json", default="")
    p.add_argument("--shipping-json", default="")
    p.add_argument("--cart-id", default="")
    p.add_argument("--session-id", default="")
    p.add_argument("--order-id", default="")
    p.add_argument("--idem", default="")
    p.add_argument("--merchant", default="MERCHANT_A")
    p.add_argument("--question", default="")
    p.add_argument("--context-json", default="")
    p.add_argument("--account", default="BUYER_EXISTING")
    p.add_argument("--method", default="ALIPAY")
    p.add_argument("--action", default="CONFIRM")
    p.add_argument("--carrier-code", default="SF")
    p.add_argument("--tracking-no", default="SF0480001")
    args = p.parse_args()

    env = load_env()
    buyer = json.loads(args.buyer_json) if args.buyer_json else None
    shipping = json.loads(args.shipping_json) if args.shipping_json else None
    context = json.loads(args.context_json) if args.context_json else None
    idem = args.idem or None

    def resolve_items() -> list[dict]:
        if args.items_json:
            return json.loads(args.items_json)
        return [{"id": H.product_id(args.product), "quantity": args.qty}]

    if args.cmd == "get_discovery":
        res = H.get_discovery(env, use_public=args.public)
    elif args.cmd == "get_feed":
        res = H.get_feed(env, page=args.page, size=args.size, use_public=args.public)
    elif args.cmd == "create_cart":
        res = H.create_cart(env, resolve_items(), buyer=buyer, idem=idem, merchant=args.merchant)
    elif args.cmd == "put_cart":
        res = H.put_cart(env, args.cart_id, resolve_items(), buyer=buyer)
    elif args.cmd == "cancel_cart":
        res = H.cancel_cart(env, args.cart_id, idem=idem)
    elif args.cmd == "create_checkout":
        res = H.create_checkout(env, resolve_items(), buyer=buyer, idem=idem, merchant=args.merchant)
    elif args.cmd == "complete_checkout":
        res = H.complete_checkout(env, args.session_id, buyer=buyer, shipping_address=shipping, idem=idem, merchant=args.merchant)
    elif args.cmd == "cancel_checkout":
        res = H.cancel_checkout(env, args.session_id, idem=idem)
    elif args.cmd == "post_chat":
        res = H.post_chat(env, args.session_id or "ag048-chat-sess", args.question, context=context, idem=idem)
    elif args.cmd == "snapshot_business_tables":
        res = H.snapshot_business_tables(env)
    elif args.cmd == "web_pay_order":
        res = H.web_pay_order(env, args.account, args.order_id, method=args.method)
    elif args.cmd == "web_seller_action":
        res = H.web_seller_action(env, args.order_id, args.action, args.carrier_code, args.tracking_no)
    else:
        raise SystemExit(f"unknown cmd: {args.cmd}")

    print(json.dumps(res, ensure_ascii=False, indent=2, default=str))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
