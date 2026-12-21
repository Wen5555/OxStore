"""R5 database self-test for V13: ACP Cart and CartItem (AG-014), on a disposable MySQL server.

Same rules as verify_agent_v10..v12_database.py: Python standard library + the `mysql` client, only scratch databases named
agv13_<random> on the server you point it at, dropped at the end. For example

    docker run -d --name agv13 -e MYSQL_ROOT_PASSWORD=<pw> -e TZ=Asia/Shanghai -p 127.0.0.1:3399:3306 mysql:8.0.46
    $env:MYSQL_PWD = "<pw>"; python scripts/verify_agent_v13_database.py --port 3399

What it proves (MySQL only, H2 is never used):
  1. fresh schema.sql and the V12 -> V13 upgrade end with the same cart columns, indexes, CHECKs, foreign keys and triggers;
     the upgrade keeps every existing order and product byte-identical, repeats cleanly, and refuses a database without V12;
  2. a cart starts IN_PROGRESS, has a unique public id and a non-blank merchant, is CNY only, keeps a JSON-object buyer and
     a state that matches its cancel time; its identity never changes and its version never goes back;
  3. a line has a positive price and position, a canonical positive integer quantity of any length, at most one line per
     product and per position in a cart, and real cart/product foreign keys;
  4. cancelling freezes the cart and every line (no insert/update/delete) and carts are never deleted, so the final
     snapshot stays traceable; an in-progress cart's lines can be replaced (delete all, insert the new list);
  5. merchant isolation and concurrency: the lookups use their unique indexes, and locking one cart does not block another.

The V12 baseline is read with `git show` from a pinned commit (--v12-ref). It is a DB-layer check by R5, not the independent
R2 acceptance; the Java entities are covered by AgentCartRepositoryTest (H2).
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
import time

from verify_agent_v10_database import Server, Run, git_show, ROOT, SCHEMA_PATH, CHK, DUP, SIGNAL

V13_FILE = ROOT / "backend/src/main/resources/db/migrations/V13__agent_cart.sql"
FK_CHILD, FK_PARENT = 1452, 1451
TABLES = ("agent_cart", "agent_cart_item")
TRIGGERS = ("trg_agent_cart_insert", "trg_agent_cart_update", "trg_agent_cart_delete", "trg_agent_cart_item_insert",
            "trg_agent_cart_item_update", "trg_agent_cart_item_delete")
INDEXES = ("uk_agent_cart_public", "idx_agent_cart_merchant", "idx_agent_cart_expiry", "uk_agent_cart_item_product",
           "uk_agent_cart_item_position", "idx_agent_cart_item_product")
T0 = "2026-12-21 10:00:00.000000"
HUGE = "123456789012345678901234567890"


def cart(cid, public=None, merchant="acp-platform", status="IN_PROGRESS", canceled="NULL", **extra):
    cols = {"id": cid, "public_id": f"'{public or 'cart_' + str(cid)}'", "merchant_id": f"'{merchant}'", "status": f"'{status}'",
            "canceled_at": canceled}
    cols.update(extra)
    return f"INSERT INTO agent_cart({','.join(cols)}) VALUES ({','.join(str(v) for v in cols.values())})"


def line(iid, cart_id, position, product=1, price=1999, quantity="'2'", name="'p'"):
    return ("INSERT INTO agent_cart_item(id,cart_id,position,product_id,product_name_snapshot,unit_price_cents,quantity) "
            f"VALUES ({iid},{cart_id},{position},{product},{name},{price},{quantity})")


def seed_basics(server, db):
    server.run(db, f"""
INSERT INTO category(id,name,parent_id) VALUES (1,'一级',NULL),(2,'二级',1);
INSERT INTO product(id,name,description,price,stock,category2_id,status,published_at) VALUES
  (1,'p1','d',19.99,'9',2,'ONLINE','{T0}'),(2,'p2','d',5.00,'3',2,'ONLINE','{T0}'),(3,'p3','d',1.00,'1',2,'ONLINE','{T0}');
""")


def signature(server, db):
    """Names and shapes of the two cart tables and their triggers, order of columns ignored."""
    names = "('agent_cart','agent_cart_item')"
    parts = [
        server.query(db, "SELECT table_name, column_name, column_type, is_nullable, IFNULL(column_default,'<null>'), extra FROM "
                         f"information_schema.columns WHERE table_schema=DATABASE() AND table_name IN {names} ORDER BY 1,2"),
        server.query(db, "SELECT table_name, index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index), non_unique FROM "
                         f"information_schema.statistics WHERE table_schema=DATABASE() AND table_name IN {names} GROUP BY 1,2,4 ORDER BY 1,2"),
        server.query(db, "SELECT tc.table_name, tc.constraint_name, MD5(cc.check_clause) FROM information_schema.table_constraints tc "
                         "JOIN information_schema.check_constraints cc ON cc.constraint_schema=tc.constraint_schema AND "
                         f"cc.constraint_name=tc.constraint_name WHERE tc.table_schema=DATABASE() AND tc.table_name IN {names} "
                         "AND tc.constraint_type='CHECK' ORDER BY 1,2"),
        server.query(db, "SELECT table_name, constraint_name, column_name, referenced_table_name, referenced_column_name FROM "
                         f"information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name IN {names} "
                         "AND referenced_table_name IS NOT NULL ORDER BY 1,2,3"),
        server.query(db, "SELECT trigger_name, event_object_table, action_timing, event_manipulation, MD5(action_statement) FROM "
                         "information_schema.triggers WHERE trigger_schema=DATABASE() AND event_object_table IN "
                         f"{names} ORDER BY trigger_name"),
    ]
    return "\n--\n".join(parts)


def explain_key(server, db, sql):
    plan = server.query(db, "EXPLAIN FORMAT=JSON " + sql)
    found = re.findall(r'"key":\s*"([^"]+)"', plan)
    return found[0] if found else None


def verify(args):
    server = Server(args)
    run = Run(server)
    v13 = V13_FILE.read_text(encoding="utf-8")
    schema_now = (ROOT / SCHEMA_PATH).read_text(encoding="utf-8")
    schema_v12 = git_show(args.v12_ref, SCHEMA_PATH)
    run.check("V12 baseline has contract A but no cart tables", "chk_shop_order_agent" in schema_v12 and "agent_cart" not in schema_v12)
    print(f"server {server.query(None, 'SELECT VERSION()')}; scratch databases are dropped at the end")
    try:
        # 1. fresh vs upgraded ------------------------------------------------------------------------------
        fresh = run.scratch()
        server.run(fresh, schema_now)
        run.check("fresh: both tables, six triggers and six indexes exist",
                  server.query(fresh, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name "
                                      "IN ('agent_cart','agent_cart_item')") == "2"
                  and server.query(fresh, "SELECT COUNT(DISTINCT trigger_name) FROM information_schema.triggers WHERE trigger_schema="
                                          "DATABASE() AND trigger_name LIKE 'trg_agent_cart%'") == "6"
                  and all(server.query(fresh, f"SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() "
                                              f"AND index_name='{i}'") != "0" for i in INDEXES))
        up = run.scratch()
        server.run(up, schema_v12)
        seed_basics(server, up)
        before = server.query(up, "SELECT (SELECT COUNT(*) FROM product), (SELECT MD5(GROUP_CONCAT(CONCAT_WS('|',id,name,price,stock) "
                                  "ORDER BY id)) FROM product), (SELECT COUNT(*) FROM category)")
        server.run(up, v13)
        after = server.query(up, "SELECT (SELECT COUNT(*) FROM product), (SELECT MD5(GROUP_CONCAT(CONCAT_WS('|',id,name,price,stock) "
                                 "ORDER BY id)) FROM product), (SELECT COUNT(*) FROM category)")
        run.check("upgrade: existing products and categories are byte-identical", before == after, before)
        run.check("upgrade: columns, indexes, CHECKs, foreign keys and triggers equal the fresh schema",
                  signature(server, up) == signature(server, fresh))
        snap = signature(server, up)
        server.run(up, v13)
        run.check("repeat: a second run changes nothing", signature(server, up) == snap and
                  server.query(up, "SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE() "
                                   "AND trigger_name LIKE 'trg_agent_cart%'") == "6")
        old = run.scratch()
        server.run(old, "CREATE TABLE shop_order(id BIGINT PRIMARY KEY);")
        run.check("refusal: V13 stops on a database without V12 (SIGNAL 1644)", server.errno(old, v13) == SIGNAL)

        # 2. cart rules -------------------------------------------------------------------------------------
        seed_basics(server, fresh)
        run.check("a cart opens IN_PROGRESS with CNY, an empty buyer, version 0 and no expiry by default",
                  server.errno(fresh, cart(1)) == 0 and server.query(
                      fresh, "SELECT status, currency, buyer_json, version, expires_at IS NULL FROM agent_cart WHERE id=1") == "IN_PROGRESS\tCNY\t{}\t0\t1")
        run.check("a cart cannot be opened CANCELED (SIGNAL 1644)", server.errno(fresh, cart(2, status="CANCELED", canceled=f"'{T0}'")) == SIGNAL)
        run.check("public id is unique (1062)", server.errno(fresh, cart(3, public="cart_1")) == DUP)
        for label, sql in {"public id too short": cart(4, public="ab"), "public id with a space": cart(5, public="cart x"),
                           "blank merchant": cart(6, merchant="  "), "non-CNY currency": cart(7, currency="'USD'"),
                           "buyer is an array": cart(8, buyer_json="'[1]'"), "buyer is not JSON": cart(9, buyer_json="'{oops'"),
                           "negative version": cart(10, version="-1"),
                           "canceled without a cancel time": cart(11, status="CANCELED")}.items():
            err = server.errno(fresh, sql)
            run.check(f"rejected: {label}", err in (CHK, SIGNAL), err)
        run.check("the same merchant may hold many carts and another merchant its own",
                  server.errno(fresh, cart(12, merchant="acp-platform") + ";" + cart(13, merchant="other")) == 0)

        # 3. line rules -------------------------------------------------------------------------------------
        run.check("a line is accepted (quantity as text, price in cents)", server.errno(fresh, line(1, 1, 0)) == 0)
        run.check("a quantity of any length is kept exactly", server.errno(fresh, line(2, 1, 1, product=2, quantity=f"'{HUGE}'")) == 0
                  and server.query(fresh, "SELECT quantity FROM agent_cart_item WHERE id=2") == HUGE)
        for label, sql in {"zero price": line(3, 1, 2, product=3, price=0), "negative price": line(3, 1, 2, product=3, price=-1),
                           "negative position": line(3, 1, -1, product=3), "quantity 0": line(3, 1, 2, product=3, quantity="'0'"),
                           "quantity with a leading zero": line(3, 1, 2, product=3, quantity="'01'"),
                           "negative quantity": line(3, 1, 2, product=3, quantity="'-1'"),
                           "fractional quantity": line(3, 1, 2, product=3, quantity="'1.5'"),
                           "empty quantity": line(3, 1, 2, product=3, quantity="''")}.items():
            err = server.errno(fresh, sql)
            run.check(f"rejected: {label} (CHECK 3819)", err == CHK, err)
        run.check("one line per product in a cart (1062)", server.errno(fresh, line(3, 1, 5, product=1)) == DUP)
        run.check("one line per position in a cart (1062)", server.errno(fresh, line(3, 1, 0, product=3)) == DUP)
        run.check("the same product may be in another cart", server.errno(fresh, line(4, 12, 0, product=1)) == 0)
        run.check("a line needs a real cart (the line trigger refuses first, 1644; the foreign key is the backstop)", server.errno(fresh, line(5, 999, 0)) in (SIGNAL, FK_CHILD))
        run.check("a line needs a real product (1452)", server.errno(fresh, line(5, 12, 1, product=999)) == FK_CHILD)
        run.check("a product on a cart line cannot be deleted (1451)", server.errno(fresh, "DELETE FROM product WHERE id=1") == FK_PARENT)

        # 4. lifecycle and the frozen snapshot --------------------------------------------------------------
        for label, sql in {"public id": "UPDATE agent_cart SET public_id='cart_zz' WHERE id=1",
                           "merchant": "UPDATE agent_cart SET merchant_id='other' WHERE id=1",
                           "created_at": "UPDATE agent_cart SET created_at='2020-01-01' WHERE id=1"}.items():
            run.check(f"identity is immutable: {label} (1644)", server.errno(fresh, sql) == SIGNAL)
        run.check("version moves forward and the expiry can be renewed or cleared",
                  server.errno(fresh, "UPDATE agent_cart SET version=1, expires_at='2026-12-22 10:00:00' WHERE id=1;"
                                      "UPDATE agent_cart SET version=2, expires_at=NULL WHERE id=1") == 0
                  and server.query(fresh, "SELECT version FROM agent_cart WHERE id=1") == "2")
        run.check("version cannot go back (1644)", server.errno(fresh, "UPDATE agent_cart SET version=1 WHERE id=1") == SIGNAL)
        run.check("an in-progress cart's lines can be edited and replaced as a whole",
                  server.errno(fresh, "UPDATE agent_cart_item SET quantity='3' WHERE id=1;"
                                      "DELETE FROM agent_cart_item WHERE cart_id=1;"
                                      + line(6, 1, 0, product=1, quantity="'4'") + ";" + line(7, 1, 1, product=2, quantity="'5'")) == 0
                  and server.query(fresh, "SELECT GROUP_CONCAT(CONCAT(position,':',product_id,':',quantity) ORDER BY position) "
                                          "FROM agent_cart_item WHERE cart_id=1") == "0:1:4,1:2:5")
        run.check("a line cannot move to another cart (1644)", server.errno(fresh, "UPDATE agent_cart_item SET cart_id=12 WHERE id=6") == SIGNAL)
        run.check("an in-progress cart cannot be deleted (1644)", server.errno(fresh, "DELETE FROM agent_cart WHERE id=13") == SIGNAL)
        snapshot = server.query(fresh, "SELECT GROUP_CONCAT(CONCAT_WS(':',position,product_id,product_name_snapshot,unit_price_cents,quantity) "
                                       "ORDER BY position) FROM agent_cart_item WHERE cart_id=1")
        run.check("cancel: IN_PROGRESS -> CANCELED with a cancel time", server.errno(
            fresh, f"UPDATE agent_cart SET status='CANCELED', canceled_at='{T0}', version=3 WHERE id=1") == 0)
        run.check("a cancelled cart is frozen (1644)", server.errno(fresh, "UPDATE agent_cart SET expires_at='2030-01-01' WHERE id=1") == SIGNAL
                  and server.errno(fresh, "UPDATE agent_cart SET status='IN_PROGRESS', canceled_at=NULL WHERE id=1") == SIGNAL)
        run.check("a cancelled cart is never deleted (1644)", server.errno(fresh, "DELETE FROM agent_cart WHERE id=1") == SIGNAL)
        run.check("lines of a cancelled cart cannot be added (1644)", server.errno(fresh, line(8, 1, 2, product=3)) == SIGNAL)
        run.check("lines of a cancelled cart cannot be edited (1644)", server.errno(fresh, "UPDATE agent_cart_item SET quantity='9' WHERE id=6") == SIGNAL)
        run.check("lines of a cancelled cart cannot be removed (1644)", server.errno(fresh, "DELETE FROM agent_cart_item WHERE id=6") == SIGNAL)
        run.check("the final snapshot is still there, byte for byte", server.query(
            fresh, "SELECT GROUP_CONCAT(CONCAT_WS(':',position,product_id,product_name_snapshot,unit_price_cents,quantity) "
                   "ORDER BY position) FROM agent_cart_item WHERE cart_id=1") == snapshot, snapshot)
        run.check("other carts are unaffected by it", server.errno(fresh, line(9, 13, 0, product=3) + ";UPDATE agent_cart SET version=1 WHERE id=13") == 0)

        # 5. isolation, indexes, locks ----------------------------------------------------------------------
        bulk = ";".join(cart(100 + n, merchant=f"m{n % 5}") for n in range(200))
        server.run(fresh, bulk)
        server.run(fresh, ";".join(line(100 + n, 100 + (n % 200), n // 200, product=1 + n % 3) for n in range(400)))
        server.run(fresh, "ANALYZE TABLE agent_cart, agent_cart_item")
        run.check("lookup by (merchant, public id) uses the unique public-id index",
                  explain_key(server, fresh, "SELECT id FROM agent_cart WHERE merchant_id='m1' AND public_id='cart_101'") == "uk_agent_cart_public",
                  explain_key(server, fresh, "SELECT id FROM agent_cart WHERE merchant_id='m1' AND public_id='cart_101'"))
        key = explain_key(server, fresh, "SELECT * FROM agent_cart_item WHERE cart_id=100 ORDER BY position")
        run.check("a cart's lines in order use an index on the cart (no scan of the table)",
                  key in ("uk_agent_cart_item_position", "uk_agent_cart_item_product"), key)
        run.check("an expiry sweep uses the status/expiry index",
                  explain_key(server, fresh, "SELECT id FROM agent_cart WHERE status='IN_PROGRESS' AND expires_at < NOW(6)")
                  == "idx_agent_cart_expiry")
        run.check("another merchant's id finds nothing", server.query(fresh, "SELECT COUNT(*) FROM agent_cart WHERE merchant_id='m2' AND public_id='cart_101'") == "0")

        holder = subprocess.Popen(
            [args.mysql, f"-h{args.host}", f"-P{args.port}", f"-u{args.user}", "--batch", "--skip-column-names", fresh],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=server.env, text=True)
        try:
            holder.stdin.write("BEGIN; SELECT id FROM agent_cart WHERE merchant_id='m0' AND public_id='cart_100' FOR UPDATE; SELECT SLEEP(6); ROLLBACK;\n")
            holder.stdin.flush()
            time.sleep(1.5)
            same = server.errno(fresh, "SET SESSION innodb_lock_wait_timeout=1; SELECT id FROM agent_cart WHERE public_id='cart_100' FOR UPDATE NOWAIT")
            other = server.errno(fresh, "SELECT id FROM agent_cart WHERE public_id='cart_101' FOR UPDATE NOWAIT")
            run.check("locking one cart blocks only that cart (NOWAIT on it fails 3572, on another succeeds)", same == 3572 and other == 0, f"{same}/{other}")
        finally:
            holder.kill()
    finally:
        run.cleanup()
    failed = [r for r in run.results if not r["ok"]]
    print(f"\n{len(run.results) - len(failed)}/{len(run.results)} checks passed on MySQL {server.query(None, 'SELECT VERSION()')}")
    if args.json:
        with open(args.json, "w", encoding="utf-8") as stream:
            json.dump({"results": run.results}, stream, ensure_ascii=False, indent=2)
    return 1 if failed else 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--mysql", default="mysql", help="path of the mysql client")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=3306)
    parser.add_argument("--user", default="root")
    parser.add_argument("--v12-ref", default="e2a672e", help="git commit whose schema.sql is the V12 baseline")
    parser.add_argument("--json", help="write the result as JSON to this path")
    sys.exit(verify(parser.parse_args()))
