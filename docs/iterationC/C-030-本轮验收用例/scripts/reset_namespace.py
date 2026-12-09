#!/usr/bin/env python3
"""Reset C030 namespace data for a case (or all C030 rows).

Safety gates:
- DB name must match oxstore_c030_* / oxstore_test_*
- Only deletes rows tied to C030- product names or c030_ usernames
- Never DROP DATABASE / TRUNCATE whole tables

V9 note: payment_success / after_sale_application 有禁止删除触发器。
一旦产生支付/售后数据，本脚本可能失败——优先用 C-046 整库重建：
  python scripts/seed_challenge_c_demo.py reset-seed --container <mysql> \
    --database <oxstore_c030_*> --confirm-reset <db> ...
本脚本按外键依赖序尽量清理；遇触发器拒绝时打印指引并非 0 退出。
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from c030_common import connect_mysql, load_env, require_test_db  # noqa: E402


# Order matters: children before parents; skip trigger-protected tables first with best-effort.
SQL_RESET = r"""
SET @ns := 'C030';

-- Best-effort: provider events / attempts (no delete-forbid trigger on attempt/event typically)
DELETE e FROM payment_provider_event e
  JOIN shop_order so ON so.id = e.order_id
  JOIN customer c ON c.id = so.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE a FROM payment_attempt a
  JOIN shop_order so ON so.id = a.order_id
  JOIN customer c ON c.id = so.customer_id
 WHERE c.username LIKE 'c030\_%';

-- Clear active attempt pointer before order delete
UPDATE shop_order so
  JOIN customer c ON c.id = so.customer_id
   SET so.active_payment_attempt_id = NULL
 WHERE c.username LIKE 'c030\_%';

DELETE l FROM order_logistics l
  JOIN shop_order so ON so.id = l.order_id
  JOIN customer c ON c.id = so.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE att FROM after_sale_attachment att
  JOIN customer c ON c.id = att.uploader_customer_id
 WHERE c.username LIKE 'c030\_%';

-- refund_record / payment_success / after_sale_application may be trigger-protected;
-- attempt delete and surface errors to caller.

DELETE r FROM refund_record r
  JOIN shop_order so ON so.id = r.order_id
  JOIN customer c ON c.id = so.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE ps FROM payment_success ps
  JOIN shop_order so ON so.id = ps.order_id
  JOIN customer c ON c.id = so.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE asa FROM after_sale_application asa
  JOIN shop_order so ON so.id = asa.order_id
  JOIN customer c ON c.id = so.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE oi FROM order_item oi
  JOIN shop_order so ON so.id = oi.order_id
  JOIN customer c ON c.id = so.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE so FROM shop_order so
  JOIN customer c ON c.id = so.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE ci FROM cart_item ci
  JOIN customer c ON c.id = ci.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE t FROM cart_item_tombstone t
  JOIN customer c ON c.id = t.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE f FROM favorite f
  JOIN customer c ON c.id = f.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE fm FROM favorite_mutation fm
  JOIN customer c ON c.id = fm.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE cci FROM checkout_confirmation_item cci
  JOIN checkout_confirmation cc ON cc.id = cci.confirmation_id
  JOIN customer c ON c.id = cc.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE cc FROM checkout_confirmation cc
  JOIN customer c ON c.id = cc.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE r FROM operation_receipt r
  JOIN customer c ON c.id = r.customer_id
 WHERE c.username LIKE 'c030\_%';

DELETE ca FROM customer_address ca
  JOIN customer c ON c.id = ca.customer_id
 WHERE c.username LIKE 'c030\_%';

-- Restore product fixtures by name (stock/status from catalog applied by prepare)
UPDATE product SET stock = '10', status = 'ONLINE', offline_reason = NULL
 WHERE name = 'C030-在售足库存-10';
UPDATE product SET stock = '5', status = 'ONLINE', offline_reason = NULL
 WHERE name = 'C030-在售足库存-5';
UPDATE product SET stock = '1', status = 'ONLINE', offline_reason = NULL
 WHERE name = 'C030-低库存-1';
UPDATE product SET stock = '0', status = 'OFFLINE', offline_reason = 'AUTO_ZERO'
 WHERE name = 'C030-零库存自动下架';
UPDATE product SET stock = '5', status = 'OFFLINE', offline_reason = 'MANUAL'
 WHERE name = 'C030-人工下架-库存5';
UPDATE product SET stock = '9007199254740993', status = 'ONLINE', offline_reason = NULL
 WHERE name = 'C030-大整数库存';
"""


REBUILD_HINT = (
    "RESET_BLOCKED_BY_V9_TRIGGER_OR_FK: prefer whole-DB rebuild via "
    "scripts/seed_challenge_c_demo.py reset-seed "
    "(only oxstore_test_* / oxstore_c030_* / oxstore_c046_*)."
)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--case-id", default="", help="Recorded in runs for audit; filter reserved")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument(
        "--prefer-rebuild-hint",
        action="store_true",
        help="Print C-046 rebuild guidance and exit 0 without deleting",
    )
    args = ap.parse_args()
    env = load_env()
    try:
        require_test_db(env.get("C030_DB_NAME", ""))
    except SystemExit as e:
        print("BLOCKED:", e)
        return 2
    if args.prefer_rebuild_hint:
        print(REBUILD_HINT)
        return 0
    if args.dry_run:
        print("Would execute namespace reset SQL on", env["C030_DB_NAME"], "case=", args.case_id or "*")
        print(SQL_RESET[:500], "...")
        print("NOTE:", REBUILD_HINT)
        return 0
    try:
        conn = connect_mysql(env)
    except SystemExit as e:
        print("BLOCKED:", e)
        return 2
    except Exception as e:
        print("BLOCKED: cannot connect MySQL:", e)
        return 3
    try:
        with conn.cursor() as cur:
            for stmt in [s.strip() for s in SQL_RESET.split(";") if s.strip() and not s.strip().startswith("--")]:
                if stmt.upper().startswith("SET "):
                    cur.execute(stmt)
                    continue
                try:
                    cur.execute(stmt)
                    print(f"ok rows={cur.rowcount}: {stmt.split()[0:4]}")
                except Exception as e:
                    print("FAIL:", stmt.split()[0:6], "->", e)
                    print(REBUILD_HINT)
                    return 4
            conn.commit()
    finally:
        conn.close()
    print("PASS reset", args.case_id or "ALL_C030")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
