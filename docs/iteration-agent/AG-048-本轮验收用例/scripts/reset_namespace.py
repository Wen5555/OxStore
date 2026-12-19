#!/usr/bin/env python3
"""Reset AG-048 namespace data safely on an isolated test DB.

Safety gates:
- DB name must start with oxstore_ag048_ or oxstore_test_.
- Never executes DROP DATABASE or full-table TRUNCATE.
- Respects V9/V11 immutable triggers (trg_agent_session_delete, trg_agent_idem_delete,
  payment_success, after_sale_application): when blocked by a trigger, prints explicit
  whole-test-DB rebuild guidance and exits non-zero.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from ag048_common import CATALOG, connect_mysql, load_env, require_test_db  # noqa: E402

REBUILD_HINT = (
    "RESET_BLOCKED_BY_TRIGGER: V9/V11 immutable triggers protect agent_checkout_session, "
    "active agent_idempotency_record, payment_success, and after_sale_application from DELETE. "
    "Rebuild the isolated test database (oxstore_ag048_*) cleanly via schema + V10/V11+ migrations "
    "and rerun scripts/prepare_fixtures.py."
)


def restore_product_fixtures(cur) -> None:
    for spec in CATALOG["products"].values():
        if spec["selling_mode"] != "FIXED_PRICE":
            continue
        cur.execute(
            "UPDATE product SET stock=%s, status=%s, offline_reason=%s, price=%s, requires_customization=%s "
            "WHERE name=%s",
            (
                spec["stock"],
                spec["status"],
                spec["offline_reason"],
                spec["price"],
                1 if spec.get("requires_customization") else 0,
                spec["name"],
            ),
        )


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--case-id", default="", help="Recorded for audit trace")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--prefer-rebuild-hint", action="store_true")
    args = ap.parse_args()

    env = load_env()
    try:
        db = require_test_db(env.get("AG048_DB_NAME", ""))
    except SystemExit as e:
        print("BLOCKED:", e)
        return 2

    if args.prefer_rebuild_hint:
        print(REBUILD_HINT)
        return 0

    if args.dry_run:
        print(f"Would reset AG048 namespace fixtures on {db} for case={args.case_id or '*'}")
        print("NOTE:", REBUILD_HINT)
        return 0

    try:
        conn = connect_mysql(env)
    except Exception as e:
        print("BLOCKED: cannot connect MySQL:", e)
        return 3

    try:
        with conn.cursor() as cur:
            # Clean non-trigger-protected Web cart/favorite/address rows for ag048_ buyers
            for sql in [
                "DELETE ci FROM cart_item ci JOIN customer c ON c.id=ci.customer_id WHERE c.username LIKE 'ag048\\_%'",
                "DELETE f FROM favorite f JOIN customer c ON c.id=f.customer_id WHERE c.username LIKE 'ag048\\_%'",
                "DELETE ca FROM customer_address ca JOIN customer c ON c.id=ca.customer_id WHERE c.username LIKE 'ag048\\_%'",
            ]:
                try:
                    cur.execute(sql)
                except Exception as e:
                    print("WARN:", sql.split()[:4], "->", e)

            # Check if immutable agent_checkout_session rows exist for AG048 test orders
            cur.execute(
                "SELECT COUNT(*) AS c FROM shop_order so "
                "JOIN customer c ON c.id=so.customer_id "
                "WHERE (c.username LIKE 'ag048\\_%' OR c.phone LIKE '138048%') "
                "AND so.checkout_session_id IS NOT NULL"
            )
            immutable_orders = cur.fetchone()["c"]
            restore_product_fixtures(cur)
            conn.commit()
            if immutable_orders > 0:
                print(f"Products restored, but {immutable_orders} immutable Agent order/session rows remain.")
                print(REBUILD_HINT)
                return 4
    finally:
        conn.close()

    print("PASS reset", args.case_id or "ALL_AG048")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
