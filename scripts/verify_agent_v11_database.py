"""R5 database self-test for AG-015 (PB-AG02/PB-AG07): V11 idempotency receipts, checkout sessions, order link.

Same rules as verify_agent_v10_database.py: Python standard library + the `mysql` client, only scratch databases
named agv11_<random> on the server you point it at, dropped at the end. Start a throwaway server first, for example

    docker run -d --name agv11 -e MYSQL_ROOT_PASSWORD=<pw> -e TZ=Asia/Shanghai -p 127.0.0.1:3399:3306 mysql:8.0.46
    $env:MYSQL_PWD = "<pw>"; python scripts/verify_agent_v11_database.py --port 3399

What it proves (MySQL only, H2 is never used):
  1. fresh schema.sql and the V10 -> V11 upgrade end in the same tables, columns, keys, CHECKs and triggers;
  2. the upgrade keeps every existing order byte-identical, gives them checkout_session_id NULL, repeats cleanly,
     and refuses a database that lacks V10;
  3. receipts: unique per (merchant, method, path, key); only 2xx; never edited; retention is decided by the
     database (24 h after the write without a session; none while the session is in progress; 24 h after the
     session ends) and nothing can be deleted before its time, including a receipt of an in-progress session;
  4. sessions: IN_PROGRESS only at insert; a terminal session is frozen and never deleted; COMPLETED must point at
     the order that was created from it; state/order/timestamps must agree;
  5. orders: one session creates at most one order, only from an in-progress session, and the link never changes;
     ordinary Web orders and the existing order triggers are not affected.

The V10 baseline is read with `git show` from a pinned commit (--v10-ref). It is a DB-layer check by R5, not the
independent R2 acceptance; it does not cover the Java services (see AgentCheckoutIdempotencyRepositoryTest for H2).
Orders linked to a session are Agent orders (contract A, added by V12); the upgraded database is taken to V12 as well so it
is compared with the latest schema.sql.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
import time
from typing import Optional, Tuple  # noqa: F401

from verify_agent_v10_database import Server, Run, git_show, ROOT, SCHEMA_PATH, CHK, DUP, SIGNAL

V11_FILE = ROOT / "backend/src/main/resources/db/migrations/V11__agent_idempotency_checkout.sql"
# schema.sql is always the latest version, so the upgraded database is brought to the same version: V11, then V12 (which
# adds contract A and the rule that an order has a session if and only if it is an Agent order).
V12_FILE = ROOT / "backend/src/main/resources/db/migrations/V12__agent_order_contract_a.sql"
NEW_TABLES = ("agent_checkout_session", "agent_idempotency_record")
NEW_TRIGGERS = ("trg_agent_session_insert", "trg_agent_session_update", "trg_agent_session_after_update",
                "trg_agent_session_delete", "trg_agent_idem_insert", "trg_agent_idem_update", "trg_agent_idem_delete",
                "trg_shop_order_session_insert", "trg_shop_order_session_update")
ORDER_OLD_COLUMNS = ("id,order_no,customer_id,status,total_amount,created_at,cancelled_by,cancelled_at,cancel_reason,"
                     "version,contract_version,paid_at,active_payment_attempt_id,delivery_recipient,delivery_phone,"
                     "delivery_region,delivery_detail")
LINES = '[{"id":"1","quantity":2,"unit_price":1999}]'
DIGEST = "a" * 64
BODY = '{"id":"cs_1"}'


def uu(n):
    return f"{n:08d}-0000-4000-8000-{n:012d}"


def shape(server, db):
    """Columns, keys, CHECK names and triggers of the V11 objects, as one comparable text."""
    parts = []
    for table in NEW_TABLES + ("shop_order",):
        cols = server.query(db, "SELECT column_name, column_type, is_nullable FROM information_schema.columns "
                                f"WHERE table_schema=DATABASE() AND table_name='{table}' ORDER BY column_name")
        idx = server.query(db, "SELECT index_name, non_unique, GROUP_CONCAT(column_name ORDER BY seq_in_index) "
                               "FROM information_schema.statistics WHERE table_schema=DATABASE() AND "
                               f"table_name='{table}' GROUP BY index_name, non_unique ORDER BY index_name")
        chk = server.query(db, "SELECT constraint_name FROM information_schema.table_constraints WHERE "
                               f"constraint_schema=DATABASE() AND table_name='{table}' ORDER BY constraint_name")
        parts += [table, cols, idx, chk]
    parts.append(server.query(db, "SELECT trigger_name, event_object_table, action_timing, event_manipulation "
                                  "FROM information_schema.triggers WHERE trigger_schema=DATABASE() "
                                  "AND trigger_name NOT LIKE 'trg_agent_cart%' ORDER BY trigger_name"))   # V13 objects are not V11's
    return "\n".join(parts)


def seed_order_basics(server, db):
    server.run(db, """
INSERT INTO category(id,name,parent_id) VALUES (1,'一级',NULL),(2,'二级',1);
INSERT INTO customer(id,username,password_hash,phone,registered_at) VALUES
  (1,'buyer','x','13800000000','2026-11-01 10:00:00.000000'),(2,'buyer2','x','13800000002','2026-11-01 10:00:00.000000');
""")


def legacy_order_sql(n):
    """An order as a V10 database holds it: no checkout_session_id column yet."""
    return ("INSERT INTO shop_order(order_no,customer_id,status,total_amount,created_at,contract_version,"
            "delivery_recipient,delivery_phone,delivery_detail) VALUES "
            f"('{uu(n)}',1,'PENDING_PAYMENT','39.98',NOW(6),'C','张三','13800000001','某路1号')")


def order_sql(n, session="NULL"):
    """A Web order (contract C, with an address) without a session; an Agent order (contract A) with one."""
    if session == "NULL":
        return ("INSERT INTO shop_order(order_no,customer_id,status,total_amount,created_at,contract_version,"
                "delivery_recipient,delivery_phone,delivery_detail) VALUES "
                f"('{uu(n)}',1,'PENDING_PAYMENT','39.98',NOW(6),'C','张三','13800000001','某路1号')")
    return ("INSERT INTO shop_order(order_no,customer_id,status,total_amount,created_at,contract_version,"
            f"checkout_session_id) VALUES ('{uu(n)}',1,'PENDING_PAYMENT','39.98',NOW(6),'A',{session})")


def session_sql(public_id, merchant="m1", lines=LINES, total=3998, extra: Optional[Tuple[str, str]] = None):
    cols, vals = extra if extra else ("", "")
    return (f"INSERT INTO agent_checkout_session(public_id,merchant_id,lines_json,total_cents{cols}) "
            f"VALUES ('{public_id}','{merchant}','{lines}',{total}{vals})")


def receipt_sql(key, merchant="m1", method="POST", path="/carts", status=201, digest=DIGEST, body=BODY, session="NULL"):
    return ("INSERT INTO agent_idempotency_record(merchant_id,http_method,resource_path,idempotency_key,request_digest,"
            f"response_status,response_body,checkout_session_id) VALUES ('{merchant}','{method}','{path}','{key}',"
            f"'{digest}',{status},'{body}',{session})")


def verify(args):
    server = Server(args)
    run = Run(server)
    v11 = V11_FILE.read_text(encoding="utf-8")
    schema_now = (ROOT / SCHEMA_PATH).read_text(encoding="utf-8")
    schema_v10 = git_show(args.v10_ref, SCHEMA_PATH)
    run.check("V10 baseline has the catalog columns but no agent tables",
              "attributes_json" in schema_v10 and "agent_checkout_session" not in schema_v10)
    version = server.query(None, "SELECT VERSION()")
    print(f"server {version}; scratch databases are dropped at the end")
    k = lambda n: uu(100 + n)   # idempotency keys
    try:
        # 1. fresh vs upgraded ------------------------------------------------------------------------------
        fresh = run.scratch()
        server.run(fresh, schema_now)
        fresh_shape = shape(server, fresh)
        run.check("fresh: both tables, nine triggers and the order link exist",
                  all(t in fresh_shape for t in NEW_TABLES + NEW_TRIGGERS) and "checkout_session_id" in fresh_shape)
        up = run.scratch()
        server.run(up, schema_v10)
        seed_order_basics(server, up)
        server.run(up, legacy_order_sql(1) + ";" + legacy_order_sql(2))
        before = server.query(up, f"SELECT {ORDER_OLD_COLUMNS} FROM shop_order ORDER BY id")
        server.run(up, v11)
        server.run(up, V12_FILE.read_text(encoding="utf-8"))
        after = server.query(up, f"SELECT {ORDER_OLD_COLUMNS} FROM shop_order ORDER BY id")
        run.check("upgrade: existing orders byte-identical, session link NULL",
                  before == after and server.query(up, "SELECT COUNT(*), COUNT(checkout_session_id) FROM shop_order") == "2\t0")
        run.check("upgrade: tables, columns, keys, CHECKs and triggers equal the fresh schema", shape(server, up) == fresh_shape)
        snapshot = shape(server, up)
        server.run(up, v11)
        run.check("repeat: a second run changes nothing", shape(server, up) == snapshot and
                  server.query(up, f"SELECT {ORDER_OLD_COLUMNS} FROM shop_order ORDER BY id") == after)
        none = run.scratch()
        server.run(none, "CREATE TABLE product(id BIGINT PRIMARY KEY); CREATE TABLE shop_order(id BIGINT PRIMARY KEY);")
        run.check("refusal: V11 stops on a database without V10 (SIGNAL 1644)", server.errno(none, v11) == SIGNAL)

        # 2. checkout sessions ---------------------------------------------------------------------------------
        seed_order_basics(server, fresh)
        run.check("session: opens IN_PROGRESS with defaults", server.errno(fresh, session_sql("cs_a")) == 0 and
                  server.query(fresh, "SELECT status, currency, buyer_json, order_id FROM agent_checkout_session WHERE public_id='cs_a'")
                  == "IN_PROGRESS\tCNY\t{}\tNULL")
        run.check("session: duplicate public_id rejected (1062)", server.errno(fresh, session_sql("cs_a")) == DUP)
        run.check("session: cannot be inserted as COMPLETED (trigger)", server.errno(fresh, session_sql("cs_b", extra=(",status", ",'COMPLETED'"))) == SIGNAL)
        for name, sql in [("empty lines array", session_sql("cs_c", lines="[]")), ("lines is an object", session_sql("cs_c", lines="{}")),
                          ("zero total", session_sql("cs_c", total=0)), ("blank merchant", session_sql("cs_c", merchant=" ")),
                          ("bad public id", session_sql("x!")), ("currency USD", session_sql("cs_c", extra=(",currency", ",'USD'"))),
                          ("buyer is an array", session_sql("cs_c", extra=(",buyer_json", ",'[]'")))]:
            err = server.errno(fresh, sql)
            run.check(f"session: rejects {name}", err in (CHK, 3141), f"errno {err}")
        # a COMPLETED session must point at the order created from it
        server.run(fresh, session_sql("cs_ord"))
        sid = server.query(fresh, "SELECT id FROM agent_checkout_session WHERE public_id='cs_ord'")
        # BEFORE UPDATE triggers run ahead of CHECK constraints, so the trigger (1644) answers first; either way it is refused.
        run.check("session: COMPLETED without an order is rejected", server.errno(
            fresh, "UPDATE agent_checkout_session SET status='COMPLETED', completed_at=NOW(6) WHERE public_id='cs_ord'") in (CHK, SIGNAL))
        run.check("session: state, order and timestamps must agree (CHECK)", server.errno(
            fresh, "UPDATE agent_checkout_session SET status='CANCELED' WHERE public_id='cs_ord'") == CHK)
        server.run(fresh, order_sql(10, session=sid))
        oid = server.query(fresh, f"SELECT id FROM shop_order WHERE checkout_session_id={sid}")
        server.run(fresh, order_sql(11))   # an ordinary Web order of the same customer
        other = server.query(fresh, "SELECT id FROM shop_order WHERE checkout_session_id IS NULL AND order_no='" + uu(11) + "'")
        run.check("session: COMPLETED pointing at someone else's order is rejected (trigger)", server.errno(
            fresh, f"UPDATE agent_checkout_session SET status='COMPLETED', completed_at=NOW(6), order_id={other} WHERE id={sid}") == SIGNAL)
        run.check("session: COMPLETED pointing at its own order is accepted", server.errno(
            fresh, f"UPDATE agent_checkout_session SET status='COMPLETED', completed_at=NOW(6), order_id={oid} WHERE id={sid}") == 0)
        for name, sql in [("changing lines", f"UPDATE agent_checkout_session SET lines_json='[{{\"id\":\"9\"}}]' WHERE id={sid}"),
                          ("cancelling", f"UPDATE agent_checkout_session SET status='CANCELED', canceled_at=NOW(6), order_id=NULL, completed_at=NULL WHERE id={sid}"),
                          ("deleting", f"DELETE FROM agent_checkout_session WHERE id={sid}")]:
            run.check(f"session: a COMPLETED session refuses {name}", server.errno(fresh, sql) == SIGNAL)
        run.check("session: identity (public_id) never changes", server.errno(
            fresh, "UPDATE agent_checkout_session SET public_id='cs_zzz' WHERE public_id='cs_a'") == SIGNAL)
        run.check("session: an in-progress session is replaced as a whole", server.errno(
            fresh, "UPDATE agent_checkout_session SET lines_json='[{\"id\":\"2\",\"quantity\":1}]', total_cents=500 WHERE public_id='cs_a'") == 0)

        # 3. orders ---------------------------------------------------------------------------------------------
        run.check("order: a second order for the same session is rejected (1062)", server.errno(fresh, order_sql(12, session=sid)) in (DUP, SIGNAL))
        server.run(fresh, session_sql("cs_cancelled"))
        server.run(fresh, "UPDATE agent_checkout_session SET status='CANCELED', canceled_at=NOW(6) WHERE public_id='cs_cancelled'")
        csid = server.query(fresh, "SELECT id FROM agent_checkout_session WHERE public_id='cs_cancelled'")
        run.check("order: cannot be created from a canceled or completed session (trigger)", server.errno(fresh, order_sql(13, session=csid)) == SIGNAL)
        run.check("order: cannot be created from an unknown session", server.errno(fresh, order_sql(14, session="99999")) == SIGNAL)
        run.check("order: its session link never changes", server.errno(fresh, f"UPDATE shop_order SET checkout_session_id=NULL WHERE id={oid}") == SIGNAL)
        run.check("order: an ordinary Web order has no session and still updates normally",
                  server.errno(fresh, f"UPDATE shop_order SET version = version + 1 WHERE id={other}") == 0 and
                  server.query(fresh, f"SELECT checkout_session_id FROM shop_order WHERE id={other}") == "NULL")
        run.check("order: V9 guard still blocks changing the owner (existing trigger intact)",
                  server.errno(fresh, f"UPDATE shop_order SET customer_id=2 WHERE id={other}") == SIGNAL)

        # 4. receipts -------------------------------------------------------------------------------------------
        run.check("receipt: stored once per scope", server.errno(fresh, receipt_sql(k(1))) == 0 and server.errno(fresh, receipt_sql(k(1))) == DUP)
        run.check("receipt: same key on another merchant, path or method is another scope",
                  all(server.errno(fresh, s) == 0 for s in (receipt_sql(k(1), merchant="m2"), receipt_sql(k(1), path="/carts/1"),
                                                            receipt_sql(k(1), method="PUT", status=200))))
        for name, sql in [("a 4xx response", receipt_sql(k(2), status=400)), ("a 5xx response", receipt_sql(k(2), status=500)),
                          ("a 3xx response", receipt_sql(k(2), status=302)), ("a non-JSON body", receipt_sql(k(2), body="oops")),
                          ("a non-UUID key", receipt_sql("not-a-uuid")), ("a short digest", receipt_sql(k(2), digest="abc")),
                          ("a path without a leading slash", receipt_sql(k(2), path="carts")), ("a query string in the path", receipt_sql(k(2), path="/carts?x=1")),
                          ("a lower-case method", receipt_sql(k(2), method="post")), ("a blank merchant", receipt_sql(k(2), merchant=" "))]:
            err = server.errno(fresh, sql)
            run.check(f"receipt: rejects {name}", err in (CHK, 3141), f"errno {err}")
        row = server.query(fresh, f"SELECT expires_at IS NOT NULL, TIMESTAMPDIFF(HOUR, created_at, expires_at) FROM agent_idempotency_record WHERE idempotency_key='{k(1)}' AND merchant_id='m1' AND http_method='POST' AND resource_path='/carts'")
        run.check("receipt: without a session it expires 24 h after the write", row == "1\t24", row)
        server.run(fresh, session_sql("cs_live"))
        live = server.query(fresh, "SELECT id FROM agent_checkout_session WHERE public_id='cs_live'")
        server.run(fresh, receipt_sql(k(3), path="/checkout_sessions/cs_live", session=live))
        run.check("receipt: during an in-progress session it has no expiry",
                  server.query(fresh, f"SELECT expires_at IS NULL FROM agent_idempotency_record WHERE idempotency_key='{k(3)}'") == "1")
        run.check("receipt: of an in-progress session cannot be deleted at all (trigger)",
                  server.errno(fresh, f"DELETE FROM agent_idempotency_record WHERE idempotency_key='{k(3)}'") == SIGNAL)
        run.check("receipt: a receipt inside its retention time cannot be deleted (trigger)",
                  server.errno(fresh, f"DELETE FROM agent_idempotency_record WHERE idempotency_key='{k(1)}' AND merchant_id='m1' AND http_method='POST'") == SIGNAL)
        for name, sql in [("the response body", f"UPDATE agent_idempotency_record SET response_body='{{}}' WHERE idempotency_key='{k(3)}'"),
                          ("the digest", f"UPDATE agent_idempotency_record SET request_digest='{'b' * 64}' WHERE idempotency_key='{k(3)}'"),
                          ("the status", f"UPDATE agent_idempotency_record SET response_status=200 WHERE idempotency_key='{k(3)}'"),
                          ("the session", f"UPDATE agent_idempotency_record SET checkout_session_id=NULL, expires_at=NOW(6) WHERE idempotency_key='{k(3)}'")]:
            run.check(f"receipt: a stored response refuses editing {name}", server.errno(fresh, sql) == SIGNAL)
        time.sleep(1.1)
        server.run(fresh, "UPDATE agent_checkout_session SET status='CANCELED', canceled_at=NOW(6) WHERE public_id='cs_live'")
        row = server.query(fresh, "SELECT TIMESTAMPDIFF(HOUR, s.canceled_at, r.expires_at), TIMESTAMPDIFF(MINUTE, s.canceled_at, r.expires_at) "
                                  "FROM agent_idempotency_record r JOIN agent_checkout_session s ON s.id = r.checkout_session_id WHERE s.public_id='cs_live'")
        run.check("receipt: when the session ends the receipt expires 24 h after the terminal time", row == "24\t1440", row)
        server.run(fresh, receipt_sql(k(4), path="/checkout_sessions/cs_live/cancel", session=live))
        row = server.query(fresh, "SELECT TIMESTAMPDIFF(MINUTE, s.canceled_at, r.expires_at) FROM agent_idempotency_record r "
                                  f"JOIN agent_checkout_session s ON s.id = r.checkout_session_id WHERE r.idempotency_key='{k(4)}'")
        run.check("receipt: one written after the session ended gets the same expiry", row == "1440", row)
        run.check("receipt: a caller-supplied expires_at cannot shorten the retention",
                  server.errno(fresh, receipt_sql(k(5), session=live).replace("response_body,checkout_session_id)", "response_body,checkout_session_id,expires_at)")
                               .replace(f",{live})", f",{live},NOW(6))")) == 0 and
                  server.query(fresh, f"SELECT TIMESTAMPDIFF(HOUR, NOW(6), expires_at) >= 22 FROM agent_idempotency_record WHERE idempotency_key='{k(5)}'") == "1")
        server.run(fresh, f"UPDATE agent_idempotency_record SET expires_at = NOW(6) - INTERVAL 1 MINUTE WHERE idempotency_key='{k(4)}'")
        run.check("receipt: once past its retention time it can be cleaned up",
                  server.errno(fresh, f"DELETE FROM agent_idempotency_record WHERE idempotency_key='{k(4)}'") == 0)
        run.check("receipt: a session cannot be deleted while receipts point at it",
                  server.errno(fresh, f"DELETE FROM agent_checkout_session WHERE id={live}") == SIGNAL)
    finally:
        run.cleanup()
    failed = [r for r in run.results if not r["ok"]]
    summary = {"server_version": version, "v10_ref": args.v10_ref, "checks": len(run.results), "failed": len(failed), "results": run.results}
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
    parser.add_argument("--v10-ref", default="fc07589", help="git commit whose schema.sql is the V10 baseline")
    parser.add_argument("--json", help="write the result as JSON to this path")
    sys.exit(verify(parser.parse_args()))
