#!/usr/bin/env python3
"""CLI for helpers formerly referenced as helper:* in cases.

Examples:
  python3 scripts/run_helper.py place_order --product P-ON-10 --qty 2
  python3 scripts/run_helper.py pay_success --order-id <id> --method ALIPAY
  python3 scripts/run_helper.py place_awaiting_payment --address ADDR-A-DEFAULT
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from c030_common import load_env, login_customer, login_seller  # noqa: E402
from helpers_lib import HELPERS, load_fixtures  # noqa: E402
from redact import redact_obj  # noqa: E402


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("helper", choices=sorted(HELPERS.keys()))
    ap.add_argument("--product", default="P-ON-10")
    ap.add_argument("--qty", default="1")
    ap.add_argument("--order-id", default="")
    ap.add_argument("--order", default="", help="alias of --order-id")
    ap.add_argument("--status", default="PLACED")
    ap.add_argument("--cart-item-id", default="")
    ap.add_argument("--confirmation-token", default="")
    ap.add_argument("--as-seller", action="store_true")
    ap.add_argument("--account", default="CUSTOMER_A")
    ap.add_argument("--address", default="ADDR-A-DEFAULT")
    ap.add_argument("--method", default="ALIPAY")
    ap.add_argument("--channel", default="", help=argparse.SUPPRESS)
    ap.add_argument("--carrier-code", default="SF")
    ap.add_argument("--tracking-no", default="SF1234567890")
    ap.add_argument("--carrier", default="", help=argparse.SUPPRESS)
    ap.add_argument("--waybill", default="", help=argparse.SUPPRESS)
    ap.add_argument("--now", default="")
    ap.add_argument("--file", default="")
    args = ap.parse_args()
    env = load_env()
    if args.helper not in (
        "run_unpaid_timeout_scan",
        "set_test_clock",
    ):
        load_fixtures()  # ensure ready (clock helpers may run without fixtures)
    fn = HELPERS[args.helper]
    order_id = args.order_id or args.order
    method = args.method or args.channel or "ALIPAY"
    carrier = args.carrier_code or args.carrier or "SF"
    tracking = args.tracking_no or args.waybill or "SF1234567890"
    try:
        if args.helper == "place_order":
            out = fn(env, product=args.product, qty=args.qty, account=args.account)
        elif args.helper == "cart_qty":
            token = login_customer(env, args.account)
            out = fn(env, token, product=args.product, qty=args.qty)
        elif args.helper == "checkout_submit":
            token = login_customer(env, args.account)
            if args.confirmation_token:
                out = fn(env, token, confirmation_token=args.confirmation_token)
            elif args.cart_item_id:
                out = fn(env, token, cart_item_ids=[args.cart_item_id])
            else:
                raise SystemExit("need --confirmation-token or --cart-item-id")
        elif args.helper == "dual_confirm":
            out = fn(env, product=args.product, qty=args.qty)
        elif args.helper == "advance_to":
            if not order_id:
                raise SystemExit("--order-id required")
            out = fn(env, order_id, args.status)
        elif args.helper == "order_in_status":
            out = fn(env, status=args.status, product=args.product, qty=args.qty)
        elif args.helper == "cancel":
            if not order_id:
                raise SystemExit("--order-id required")
            out = fn(env, order_id, args.status, as_seller=args.as_seller)
        elif args.helper == "confirm":
            token = login_customer(env, args.account)
            out = fn(env, token, args.cart_item_id)
        elif args.helper == "submit":
            token = login_customer(env, args.account)
            out = fn(env, token, args.confirmation_token)
        elif args.helper in ("seed_terminal_orders", "cart_two_lines", "cancel_restock_matrix"):
            out = fn(env)
        elif args.helper == "mutate_product":
            out = fn(env, product=args.product)
        elif args.helper == "favorite_then_offline":
            out = fn(env, product=args.product)
        elif args.helper == "place_awaiting_payment":
            out = fn(env, product=args.product, qty=args.qty, address_code=args.address)
        elif args.helper == "pay_success":
            if not order_id:
                raise SystemExit("--order / --order-id required")
            out = fn(env, order_id, method)
        elif args.helper == "advance_to_shipped":
            if not order_id:
                raise SystemExit("--order / --order-id required")
            out = fn(env, order_id, carrier, tracking)
        elif args.helper == "run_unpaid_timeout_scan":
            out = fn(env)
        elif args.helper == "set_test_clock":
            out = fn(env, args.now)
        elif args.helper == "get_payment":
            if not order_id:
                raise SystemExit("--order / --order-id required")
            out = fn(env, order_id)
        elif args.helper == "list_carriers":
            out = fn(env)
        elif args.helper == "correct_tracking_number":
            if not order_id:
                raise SystemExit("--order / --order-id required")
            out = fn(env, order_id, tracking)
        elif args.helper == "upload_after_sale_attachment":
            if not args.file:
                raise SystemExit("--file required")
            out = fn(env, args.file)
        else:
            out = fn(env)
    except Exception as e:
        print(json.dumps(redact_obj({"ok": False, "helper": args.helper, "error": str(e)}), ensure_ascii=False, indent=2))
        return 1
    print(json.dumps(redact_obj({"ok": True, "helper": args.helper, "result": out}), ensure_ascii=False, indent=2, default=str))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
