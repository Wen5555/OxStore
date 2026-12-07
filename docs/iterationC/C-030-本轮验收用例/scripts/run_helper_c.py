#!/usr/bin/env python3
"""C-030 helper CLI — named entrypoints used by cases (no dangling helper: refs)."""
from __future__ import annotations
import argparse, json, os, sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parent))
from c030_common import load_env
import helpers_lib as H

def main():
    p = argparse.ArgumentParser()
    p.add_argument("cmd", choices=[
        "place_awaiting_payment","pay_success","advance_to_shipped",
        "run_unpaid_timeout_scan","set_test_clock","place_order","cart_add"
    ])
    p.add_argument("--product", default="P-ON-10")
    p.add_argument("--qty", default="1")
    p.add_argument("--address", default="ADDR-A-DEFAULT")
    p.add_argument("--order", default="")
    p.add_argument("--channel", default="ALIPAY")
    p.add_argument("--carrier", default="SF")
    p.add_argument("--waybill", default="SF1234567890")
    p.add_argument("--now", default="")
    args = p.parse_args()
    env = load_env()
    if args.cmd == "place_awaiting_payment":
        r = H.place_awaiting_payment(env, args.product, args.qty, args.address)
    elif args.cmd == "pay_success":
        r = H.pay_success(env, args.order, args.channel)
    elif args.cmd == "advance_to_shipped":
        r = H.advance_to_shipped(env, args.order, args.carrier, args.waybill)
    elif args.cmd == "run_unpaid_timeout_scan":
        r = H.run_unpaid_timeout_scan(env)
    elif args.cmd == "set_test_clock":
        r = H.set_test_clock(env, args.now)
    elif args.cmd == "place_order":
        r = H.place_order(env, args.product, args.qty) if hasattr(H, "place_order") else H.place_awaiting_payment(env, args.product, args.qty, args.address)
    elif args.cmd == "cart_add":
        tok = H.ensure_tokens(env)["A"]
        r = H.cart_add(env, tok, args.product, args.qty)
    else:
        raise SystemExit("unknown")
    print(json.dumps(r, ensure_ascii=False, default=str))

if __name__ == "__main__":
    main()
