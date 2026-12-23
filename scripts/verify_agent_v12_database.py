"""R5 database self-test for V12: order contract version 'A' (Agent orders), on a disposable MySQL server.

Same rules as verify_agent_v10_database.py / verify_agent_v11_database.py: Python standard library + the `mysql` client,
only scratch databases named agv12_<random> on the server you point it at, dropped at the end. For example

    docker run -d --name agv12 -e MYSQL_ROOT_PASSWORD=<pw> -e TZ=Asia/Shanghai -p 127.0.0.1:3399:3306 mysql:8.0.46
    $env:MYSQL_PWD = "<pw>"; python scripts/verify_agent_v12_database.py --port 3399

What it proves (MySQL only, H2 is never used):
  1. fresh schema.sql and the V11 -> V12 upgrade end with the same CHECK clauses and the same trigger bodies;
  2. the upgrade keeps every existing B and C order byte-identical, repeats cleanly, and refuses a database without V11;
  3. an A order must come from exactly one checkout session, and no other contract may have one;
  4. an A order may be created without an address; the address can be supplied once, only as a complete record, and only
     while the order is not shipped, completed or cancelled; SHIPPED and COMPLETED require a complete address;
  5. B stays address-less, C always has an address, and neither the contract version nor an existing address can change;
  6. A orders can be paid, refunded, cancelled by the 24 h rule and appealed (after-sale) exactly like C orders, and B
     orders still cannot;
  7. the V11 session <-> order invariants keep working for A orders.

The V11 baseline is read with `git show` from a pinned commit (--v11-ref). It is a DB-layer check by R5, not the
independent R2 acceptance; the Java services are covered by AgentOrderContractRepositoryTest (H2).
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys

from verify_agent_v10_database import Server, Run, git_show, ROOT, SCHEMA_PATH, CHK, DUP, SIGNAL

V12_FILE = ROOT / "backend/src/main/resources/db/migrations/V12__agent_order_contract_a.sql"
CHECKS = ("chk_shop_order_agent", "chk_shop_order_cancel", "chk_shop_order_contract", "chk_shop_order_delivery",
          "chk_shop_order_paid")
TRIGGERS = ("trg_shop_order_guard", "trg_payment_success_insert", "trg_refund_record_insert", "trg_after_sale_insert")
ORDER_COLUMNS = ("id,order_no,customer_id,status,total_amount,created_at,cancelled_by,cancelled_at,cancel_reason,version,"
                 "contract_version,paid_at,active_payment_attempt_id,delivery_recipient,delivery_phone,delivery_region,"
                 "delivery_detail,checkout_session_id")
T0 = "2026-11-01 10:00:00.000000"
IN_WINDOW = "2026-11-02 09:59:59.000000"
AT_DUE = "2026-11-02 10:00:00.000000"
BEFORE_DUE = "2026-11-02 09:59:59.000000"
FULL = "delivery_recipient='张三',delivery_phone='13900000000',delivery_detail='某路1号'"
LINES = '[{"id":"1","quantity":3,"unit_price":1000}]'


def uu(n, tail="0"):
    return f"{n:08d}-0000-4000-8000-{tail * 12}"


def order(oid, contract="C", status="PENDING_PAYMENT", session="NULL", address="full", paid=None, cancel=None, total="30.00"):
    cols = "id,order_no,customer_id,status,total_amount,created_at,contract_version,checkout_session_id"
    vals = f"{oid},'{uu(oid)}',1,'{status}','{total}','{T0}','{contract}',{session}"
    if address == "full":
        cols += ",delivery_recipient,delivery_phone,delivery_region,delivery_detail"
        vals += ",'张三','13900000000','浙江省','某路1号'"
    elif address == "partial":
        cols += ",delivery_recipient"
        vals += ",'张三'"
    if paid:
        cols += ",paid_at"
        vals += f",'{paid}'"
    if cancel:
        cols += ",cancelled_by,cancelled_at,cancel_reason"
        vals += f",'{cancel[0]}','{cancel[1]}','r'"
    return f"INSERT INTO shop_order({cols}) VALUES ({vals})"


def session(n):
    return ("INSERT INTO agent_checkout_session(id,public_id,merchant_id,lines_json,total_cents) "
            f"VALUES ({n},'cs_{n}','acp-platform','{LINES}',3000)")


def item(iid, oid):
    return ("INSERT INTO order_item(id,order_id,product_id,product_name_snapshot,unit_price_snapshot,quantity_snapshot,"
            f"line_amount_snapshot) VALUES ({iid},{oid},1,'p1',10.00,'3','30.00')")


def attempt(aid, oid):
    return ("INSERT INTO payment_attempt(id,order_id,method,status,request_key,request_hash,created_at) VALUES "
            f"({aid},{oid},'ALIPAY','PROCESSING','{uu(aid, '1')}','{'a' * 64}','{T0}')")


def success(sid, oid, aid, paid=IN_WINDOW):
    return f"INSERT INTO payment_success(id,order_id,attempt_id,method,amount,paid_at) VALUES ({sid},{oid},{aid},'ALIPAY','30.00','{paid}')"


def after_sale(sid, item_id, oid):
    return ("INSERT INTO after_sale_application(id,order_item_id,order_id,customer_id,quantity,title,description,status,"
            f"submitted_at) VALUES ({sid},{item_id},{oid},1,'1','质量问题',NULL,'PENDING','2026-11-03 10:00:00')")


def refund(rid, oid):
    return f"INSERT INTO refund_record(id,source_type,source_id,order_id,amount,refunded_at) VALUES ({rid},'CANCELLATION',{oid},{oid},'30.00','2026-11-03 11:00:00')"


def seed_basics(server, db):
    server.run(db, f"""
INSERT INTO category(id,name,parent_id) VALUES (1,'一级',NULL),(2,'二级',1);
INSERT INTO customer(id,username,password_hash,phone,registered_at) VALUES (1,'buyer','x','13800000000','{T0}');
INSERT INTO product(id,name,description,price,stock,category2_id,status,published_at) VALUES (1,'p','d',10.00,'9',2,'ONLINE','{T0}');
""")


def logic(server, db):
    """The V12 logic as MySQL stores it: CHECK clauses and trigger bodies (hashed), by name."""
    checks = server.query(db, "SELECT constraint_name, MD5(check_clause) FROM information_schema.check_constraints "
                              "WHERE constraint_schema=DATABASE() AND constraint_name LIKE 'chk_shop_order%' ORDER BY 1")
    trig = server.query(db, "SELECT trigger_name, event_object_table, action_timing, event_manipulation, MD5(action_statement) "
                            "FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND trigger_name NOT LIKE 'trg_agent_cart%' "
                            "ORDER BY trigger_name")   # V13 objects are not V12's
    return checks + "\n--\n" + trig


def verify(args):
    server = Server(args)
    run = Run(server)
    v12 = V12_FILE.read_text(encoding="utf-8")
    schema_now = (ROOT / SCHEMA_PATH).read_text(encoding="utf-8")
    schema_v11 = git_show(args.v11_ref, SCHEMA_PATH)
    run.check("V11 baseline has the session link but not contract A",
              "checkout_session_id" in schema_v11 and "chk_shop_order_agent" not in schema_v11)
    version = server.query(None, "SELECT VERSION()")
    print(f"server {version}; scratch databases are dropped at the end")
    try:
        # 1. fresh vs upgraded --------------------------------------------------------------------------------
        fresh = run.scratch()
        server.run(fresh, schema_now)
        run.check("fresh: the five order CHECKs and the four triggers exist",
                  all(c in logic(server, fresh) for c in CHECKS + TRIGGERS))
        up = run.scratch()
        server.run(up, schema_v11)
        seed_basics(server, up)
        server.run(up, order(1, "B", "PLACED", address="none") + ";" + order(2, "C") + ";" + order(3, "C", "CANCELLED",
                   cancel=("SYSTEM", AT_DUE)) + ";" + item(1, 2) + ";" + attempt(1, 2) + ";" + success(1, 2, 1))
        before = server.query(up, f"SELECT {ORDER_COLUMNS} FROM shop_order ORDER BY id")
        server.run(up, v12)
        after = server.query(up, f"SELECT {ORDER_COLUMNS} FROM shop_order ORDER BY id")
        run.check("upgrade: existing B and C orders are byte-identical", before == after and before.count("\n") == 2, f"{before.count(chr(10)) + 1} rows")
        run.check("upgrade: CHECK clauses and trigger bodies equal the fresh schema", logic(server, up) == logic(server, fresh))
        snapshot = logic(server, up)
        server.run(up, v12)
        run.check("repeat: a second run changes nothing", logic(server, up) == snapshot and
                  server.query(up, f"SELECT {ORDER_COLUMNS} FROM shop_order ORDER BY id") == after)
        old = run.scratch()
        server.run(old, "CREATE TABLE shop_order(id BIGINT PRIMARY KEY, contract_version CHAR(1));")
        run.check("refusal: V12 stops on a database without V11 (SIGNAL 1644)", server.errno(old, v12) == SIGNAL)

        # 2. contract A creation --------------------------------------------------------------------------------
        seed_basics(server, fresh)
        for n in range(1, 13):
            server.run(fresh, session(n))
        e = lambda sql: server.errno(fresh, sql)
        run.check("create: an A order from a session without an address is accepted", e(order(10, "A", session="1", address="none")) == 0)
        run.check("create: an A order from a session with a full address is accepted", e(order(11, "A", session="2")) == 0)
        run.check("create: an A order without a session is rejected (CHECK)", e(order(12, "A", session="NULL", address="none")) == CHK)
        run.check("create: a C order with a session is rejected (CHECK)", e(order(13, "C", session="3")) == CHK)
        run.check("create: a B order with a session is rejected (CHECK)", e(order(14, "B", "PLACED", session="3", address="none")) == CHK)
        run.check("create: two orders cannot share one session", e(order(15, "A", session="1", address="none")) in (DUP, SIGNAL))
        run.check("create: an A order needs an in-progress session (trigger)", e(order(16, "A", session="99", address="none")) == SIGNAL)
        run.check("create: a partial address is rejected for A", e(order(17, "A", session="4", address="partial")) == CHK)
        run.check("create: C still must have an address", e(order(18, "C", address="none")) == CHK)
        run.check("create: B still must not have an address", e(order(19, "B", "PLACED", address="full")) == CHK)
        run.check("create: an unknown contract version is rejected", e(order(20, "Z", address="none")) == CHK)
        run.check("create: a Web order without any session is unaffected", e(order(21, "C")) == 0)

        # 3. supplying the address once ------------------------------------------------------------------------
        run.check("address: a complete address can be supplied once to an A order", e(f"UPDATE shop_order SET {FULL}, delivery_region='浙江省' WHERE id=10") == 0)
        run.check("address: ...and then it is fixed (trigger)", e("UPDATE shop_order SET delivery_detail='别处' WHERE id=10") == SIGNAL)
        server.run(fresh, order(22, "A", session="5", address="none"))
        run.check("address: supplying only part of it is rejected (CHECK)", e("UPDATE shop_order SET delivery_recipient='李四' WHERE id=22") == CHK)
        run.check("address: a blank detail is rejected (CHECK)", e("UPDATE shop_order SET delivery_recipient='李四', delivery_phone='1', delivery_detail='  ' WHERE id=22") == CHK)
        server.run(fresh, order(23, "A", session="6", address="none"))
        server.run(fresh, "UPDATE shop_order SET status='CANCELLED', cancelled_by='CUSTOMER', cancelled_at='2026-11-01 11:00:00', cancel_reason='r' WHERE id=23")
        run.check("address: a cancelled A order can no longer be given one (trigger)", e(f"UPDATE shop_order SET {FULL} WHERE id=23") == SIGNAL)
        run.check("address: a C order's address cannot change (trigger)", e("UPDATE shop_order SET delivery_detail='别处' WHERE id=21") == SIGNAL)
        run.check("address: a C order cannot lose its address (trigger)", e("UPDATE shop_order SET delivery_recipient=NULL, delivery_phone=NULL, delivery_detail=NULL, delivery_region=NULL WHERE id=21") == SIGNAL)
        server.run(fresh, order(24, "B", "PLACED", address="none"))
        run.check("address: a B order cannot be given an address (trigger)", e(f"UPDATE shop_order SET {FULL} WHERE id=24") == SIGNAL)
        run.check("contract: it never changes, in any direction (trigger)",
                  all(e(f"UPDATE shop_order SET contract_version='{v}' WHERE id={i}") == SIGNAL for i, v in ((10, "C"), (21, "A"), (24, "C"), (21, "B"))))

        # 4. shipping needs an address ---------------------------------------------------------------------------
        server.run(fresh, order(25, "A", session="7", address="none"))
        run.check("ship: an A order without an address cannot become SHIPPED (CHECK)",
                  e(f"UPDATE shop_order SET status='SHIPPED', paid_at='{IN_WINDOW}' WHERE id=25") == CHK)
        run.check("ship: ...nor COMPLETED (CHECK)", e(f"UPDATE shop_order SET status='COMPLETED', paid_at='{IN_WINDOW}' WHERE id=25") == CHK)
        run.check("ship: supplying the address in the same update lets it ship",
                  e(f"UPDATE shop_order SET {FULL}, status='SHIPPED', paid_at='{IN_WINDOW}' WHERE id=25") == 0)
        run.check("ship: a shipped A order's address is fixed (trigger)", e("UPDATE shop_order SET delivery_detail='别处' WHERE id=25") == SIGNAL)
        run.check("ship: an A order that can be paid without an address", e(f"UPDATE shop_order SET status='PAID', paid_at='{IN_WINDOW}' WHERE id=22") == 0)
        server.run(fresh, session(15) + ";" + order(31, "A", session="15", address="none"))
        run.check("ship: payment time outside the 24 h window is rejected for A (CHECK)",
                  e("UPDATE shop_order SET status='PAID', paid_at='2026-11-02 10:00:01.000000' WHERE id=31") == CHK)
        run.check("ship: a payment time cannot be changed once set (trigger runs before the CHECK)",
                  e("UPDATE shop_order SET paid_at='2026-11-02 10:00:01.000000' WHERE id=22") == SIGNAL)

        # 5. payment, refund, cancellation, after-sale ---------------------------------------------------------
        server.run(fresh, session(13) + ";" + order(26, "A", session="13", address="none") + ";" + item(1, 26) + ";" + attempt(1, 26))
        run.check("pay: a payment success is accepted for an A order", e(success(1, 26, 1)) == 0)
        server.run(fresh, order(27, "B", "PLACED", address="none") + ";" + item(2, 27) + ";" + attempt(2, 27))
        run.check("pay: a payment success is still refused for a B order (trigger)", e(success(2, 27, 2)) == SIGNAL)
        run.check("refund: a cancellation refund is accepted for an A order", e(refund(1, 26)) == 0)
        run.check("refund: still refused for a B order (trigger)", e(refund(2, 27)) == SIGNAL)
        run.check("after-sale: an application is accepted for an A order", e(after_sale(1, 1, 26)) == 0)
        run.check("after-sale: still refused for a B order (trigger)", e(after_sale(2, 2, 27)) == SIGNAL)
        server.run(fresh, session(14) + ";" + order(28, "A", session="14", address="none"))
        run.check("expiry: an unpaid A order can be cancelled by the system only after 24 h",
                  e(f"UPDATE shop_order SET status='CANCELLED', cancelled_by='SYSTEM', cancelled_at='{BEFORE_DUE}', cancel_reason='r' WHERE id=28") == CHK and
                  e(f"UPDATE shop_order SET status='CANCELLED', cancelled_by='SYSTEM', cancelled_at='{AT_DUE}', cancel_reason='r' WHERE id=28") == 0)
        run.check("expiry: a historical B order still cannot be cancelled by the system (CHECK)",
                  e(f"UPDATE shop_order SET status='CANCELLED', cancelled_by='SYSTEM', cancelled_at='{AT_DUE}', cancel_reason='r' WHERE id=24") == CHK)
        run.check("paid rule: an A order still waiting for payment cannot carry a payment time (CHECK)",
                  e(f"UPDATE shop_order SET paid_at='{IN_WINDOW}' WHERE id=11") == CHK)

        # 6. the V11 session <-> order invariants still hold for A orders ----------------------------------------------
        sid = 8
        server.run(fresh, order(29, "A", session=str(sid), address="none"))
        run.check("session: completes with its own A order", e(f"UPDATE agent_checkout_session SET status='COMPLETED', completed_at=NOW(6), order_id=29 WHERE id={sid}") == 0)
        run.check("session: ...and is then frozen (trigger)", e(f"UPDATE agent_checkout_session SET lines_json='[{{\"id\":\"2\"}}]' WHERE id={sid}") == SIGNAL)
        run.check("session: an A order cannot be made from the completed session (trigger)", e(order(30, "A", session=str(sid), address="none")) in (DUP, SIGNAL))
        run.check("session: its session link never changes (trigger)", e("UPDATE shop_order SET checkout_session_id=9 WHERE id=29") == SIGNAL)
    finally:
        run.cleanup()
    failed = [r for r in run.results if not r["ok"]]
    summary = {"server_version": version, "v11_ref": args.v11_ref, "checks": len(run.results), "failed": len(failed), "results": run.results}
    if args.json:
        Path(args.json).write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"\n{len(run.results) - len(failed)}/{len(run.results)} checks passed on MySQL {version}")
    return 1 if failed else 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=(__doc__ or "").split("\n")[0])
    parser.add_argument("--mysql", default="mysql", help="path of the mysql client")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=3306)
    parser.add_argument("--user", default="root")
    parser.add_argument("--v11-ref", default="dcdaa09", help="git commit whose schema.sql is the V11 baseline")
    parser.add_argument("--json", help="write the result as JSON to this path")
    sys.exit(verify(parser.parse_args()))
