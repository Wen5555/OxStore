"""R5 database self-test for AG-013 (PB-AG03): the V10 product catalog model, on a disposable MySQL server.

Python standard library + the `mysql` client only. It never touches an existing database: it creates scratch
databases named agv10_<random> on the server you point it at and drops them at the end. Point it at a throwaway
server, for example a disposable container:

    docker run -d --name agv10 -e MYSQL_ROOT_PASSWORD=<pw> -e TZ=Asia/Shanghai -p 127.0.0.1:3399:3306 mysql:8.0.46
    $env:MYSQL_PWD = "<pw>"; python scripts/verify_agent_v10_database.py --port 3399

What it proves (MySQL only, H2 is never used):
  1. fresh schema.sql: the five catalog columns, their keys and CHECKs exist; a product inserted by an old-style
     statement that names none of them still gets a unique SKU/SPU, '{}', 0 and a current updated_at;
  2. V9 -> V10 upgrade of a database that already holds products: SKU/SPU come from the id only, attributes are
     '{}', requires_customization is 0, updated_at is the old status_updated_at/published_at (never the migration
     time), and every pre-existing column of every product is byte-identical;
  3. repeat run changes nothing; a half-applied V10 resumes; V10 refuses a database that lacks V9;
  4. upgraded and fresh databases end up with the same catalog columns, keys and CHECK names;
  5. rejections by MySQL error number (duplicate SKU, blank or padded SKU/SPU, non-object or invalid JSON,
     bad customization flag) and ON UPDATE moves updated_at.

The V9 baseline is read with `git show` from a pinned commit (--v9-ref, default the last commit before V10), so
the upgrade is checked against the real V9 schema, not a reconstruction. It is a DB-layer check by R5, not the
independent R2 acceptance, and it does not cover the Java services (see ProductCatalogRepositoryTest for H2).
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import uuid

ROOT = Path(__file__).resolve().parents[1]
SCHEMA_PATH = "backend/src/main/resources/db/schema.sql"
V10_FILE = ROOT / "backend/src/main/resources/db/migrations/V10__agent_product_catalog.sql"
CATALOG_COLUMNS = ("sku", "spu_code", "attributes_json", "requires_customization", "updated_at")
CATALOG_INDEXES = ("uk_product_sku", "idx_product_spu", "idx_product_updated")
CATALOG_CHECKS = ("chk_product_sku", "chk_product_spu", "chk_product_attributes", "chk_product_customization")
OLD_COLUMNS = ("id,name,description,price,stock,category2_id,selling_mode,status,freeze_source,offline_reason,"
               "published_at,status_updated_at,sold_at")
CHK, DUP, SIGNAL = 3819, 1062, 1644


class Server:
    def __init__(self, args):
        self.args = args
        self.env = dict(os.environ)

    def run(self, database, payload, check=True):
        a = self.args
        cmd = [a.mysql, f"-h{a.host}", f"-P{a.port}", f"-u{a.user}", "--default-character-set=utf8mb4",
               "--batch", "--skip-column-names"]
        if database:
            cmd.append(database)
        done = subprocess.run(cmd, input=("SET NAMES utf8mb4;\n" + payload).encode("utf-8"),
                              capture_output=True, env=self.env, timeout=180)
        if check and done.returncode:
            raise RuntimeError(done.stderr.decode("utf-8", errors="replace")[-1500:])
        return done

    def query(self, database, sql):
        # The Windows mysql client ends lines with CRLF; compare on \n everywhere.
        return self.run(database, sql).stdout.decode("utf-8").replace("\r\n", "\n").strip()

    def errno(self, database, sql):
        """MySQL error number of a statement that must fail, or 0 if it succeeded."""
        done = self.run(database, sql, check=False)
        if not done.returncode:
            return 0
        found = re.search(r"ERROR (\d+)", done.stderr.decode("utf-8", errors="replace"))
        return int(found.group(1)) if found else -1


def git_show(ref, path):
    done = subprocess.run(["git", "show", f"{ref}:{path}"], cwd=ROOT, capture_output=True)
    if done.returncode:
        raise RuntimeError(f"cannot read {path} at {ref}: {done.stderr.decode(errors='replace')[:300]}")
    return done.stdout.decode("utf-8")


class Run:
    def __init__(self, server):
        self.server, self.results, self.dbs = server, [], []

    def check(self, name, ok, detail=""):
        self.results.append({"check": name, "ok": bool(ok), "detail": str(detail)[:900]})
        print(("PASS " if ok else "FAIL ") + name + (f"  [{detail}]" if detail and not ok else ""))

    def scratch(self):
        name = "agv10_" + uuid.uuid4().hex[:8]
        self.server.run(None, f"CREATE DATABASE {name} CHARACTER SET utf8mb4;")
        self.dbs.append(name)
        return name

    def cleanup(self):
        for name in self.dbs:
            self.server.run(None, f"DROP DATABASE IF EXISTS {name};", check=False)


def seed_v9(server, db):
    """Products a real V9 database could hold: online, frozen, offline, auction, with and without status time."""
    server.run(db, """
INSERT INTO seller(id,username,password_hash) VALUES (1,'seller','x');
INSERT INTO category(id,name,parent_id) VALUES (1,'一级',NULL),(2,'二级',1);
INSERT INTO product(id,name,description,price,stock,category2_id,selling_mode,status,freeze_source,offline_reason,
                    published_at,status_updated_at,sold_at) VALUES
 (1,'在售','说明',19.99,'5',2,'FIXED_PRICE','ONLINE',NULL,NULL,'2026-10-01 10:00:00.000000','2026-10-05 11:00:00.123456',NULL),
 (2,'冻结','说明',29.50,'3',2,'FIXED_PRICE','FROZEN','TRADE',NULL,'2026-10-02 10:00:00.000000',NULL,NULL),
 (3,'下架','说明',5.00,'0',2,'FIXED_PRICE','OFFLINE',NULL,'AUTO_ZERO','2026-10-03 10:00:00.000000','2026-10-04 09:00:00.000000',NULL),
 (4,'拍卖','说明',100.00,'1',2,'AUCTION','ONLINE',NULL,NULL,'2026-10-06 10:00:00.000000','2026-10-06 10:00:00.000000',NULL),
 (12345678901,'大编号','说明',1.00,'123456789012345678901234567890',2,'FIXED_PRICE','ONLINE',NULL,NULL,'2026-10-07 10:00:00.000000',NULL,NULL);
""")


def digest(server, db, columns, table="product"):
    rows = server.query(db, f"SELECT {columns} FROM {table} ORDER BY id")
    return hashlib.sha256(rows.encode("utf-8")).hexdigest(), rows.count("\n") + 1 if rows else 0


def catalog_shape(server, db):
    cols = server.query(db, "SELECT column_name, column_type, is_nullable FROM information_schema.columns "
                            "WHERE table_schema=DATABASE() AND table_name='product' AND column_name IN "
                            f"({','.join(repr(c) for c in CATALOG_COLUMNS)}) ORDER BY column_name")
    idx = server.query(db, "SELECT index_name, non_unique, GROUP_CONCAT(column_name ORDER BY seq_in_index) "
                           "FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='product' "
                           f"AND index_name IN ({','.join(repr(c) for c in CATALOG_INDEXES)}) GROUP BY index_name, non_unique "
                           "ORDER BY index_name")
    chk = server.query(db, "SELECT constraint_name FROM information_schema.check_constraints WHERE constraint_schema="
                           f"DATABASE() AND constraint_name IN ({','.join(repr(c) for c in CATALOG_CHECKS)}) ORDER BY constraint_name")
    return cols, idx, chk


def verify(args):
    server = Server(args)
    run = Run(server)
    v10 = V10_FILE.read_text(encoding="utf-8")
    schema_now = (ROOT / SCHEMA_PATH).read_text(encoding="utf-8")
    schema_v9 = git_show(args.v9_ref, SCHEMA_PATH)
    run.check("V9 baseline really has no catalog columns", "attributes_json" not in schema_v9)
    version = server.query(None, "SELECT VERSION()")
    print(f"server {version}; scratch databases are dropped at the end")
    try:
        # 1. fresh schema.sql ------------------------------------------------------------------------------
        fresh = run.scratch()
        server.run(fresh, schema_now)
        cols, idx, chk = catalog_shape(server, fresh)
        run.check("fresh: five catalog columns exist", len(cols.splitlines()) == 5, cols)
        run.check("fresh: three keys exist (uk_product_sku is unique)",
                  [l.split("\t")[:2] for l in idx.splitlines()] == [["idx_product_spu", "1"], ["idx_product_updated", "1"], ["uk_product_sku", "0"]], idx)
        run.check("fresh: four CHECKs exist", len(chk.splitlines()) == 4, chk)
        server.run(fresh, "INSERT INTO category(id,name,parent_id) VALUES (1,'一级',NULL),(2,'二级',1);")
        server.run(fresh, "INSERT INTO product(name,description,price,stock,category2_id,status,published_at) VALUES "
                          "('老式甲','说明',1.00,'2',2,'ONLINE',NOW(6)),('老式乙','说明',2.00,'2',2,'ONLINE',NOW(6));")
        row = server.query(fresh, "SELECT MIN(sku LIKE 'OX-%'), MIN(spu_code LIKE 'SPU-%'), COUNT(DISTINCT sku), "
                                  "COUNT(DISTINCT spu_code), MIN(attributes_json='{}'), MAX(requires_customization), "
                                  "MIN(updated_at >= NOW(6) - INTERVAL 1 MINUTE) FROM product")
        run.check("fresh: old-style INSERT gets unique SKU/SPU, '{}', 0 and a current updated_at", row == "1\t1\t2\t2\t1\t0\t1", row)

        # 2. V9 -> V10 upgrade of real data -------------------------------------------------------------------
        up = run.scratch()
        server.run(up, schema_v9)
        seed_v9(server, up)
        before, n = digest(server, up, OLD_COLUMNS)
        other_before = server.query(up, "SELECT (SELECT COUNT(*) FROM category),(SELECT COUNT(*) FROM seller)")
        server.run(up, v10)
        after, n2 = digest(server, up, OLD_COLUMNS)
        run.check("upgrade: every pre-existing product column is byte-identical", before == after and n == n2 == 5, f"{n} rows")
        run.check("upgrade: other tables untouched", other_before == server.query(up, "SELECT (SELECT COUNT(*) FROM category),(SELECT COUNT(*) FROM seller)"))
        got = server.query(up, "SELECT id, sku, spu_code, attributes_json, requires_customization, updated_at FROM product ORDER BY id")
        want = "\n".join([
            "1\tOX-00000001\tSPU-00000001\t{}\t0\t2026-10-05 11:00:00.123456",
            "2\tOX-00000002\tSPU-00000002\t{}\t0\t2026-10-02 10:00:00.000000",
            "3\tOX-00000003\tSPU-00000003\t{}\t0\t2026-10-04 09:00:00.000000",
            "4\tOX-00000004\tSPU-00000004\t{}\t0\t2026-10-06 10:00:00.000000",
            "12345678901\tOX-12345678901\tSPU-12345678901\t{}\t0\t2026-10-07 10:00:00.000000"])
        run.check("upgrade: SKU/SPU from id only, '{}', 0, updated_at = old status_updated_at else published_at", got == want, got)
        upgraded_shape = catalog_shape(server, up)
        run.check("upgrade: catalog columns, keys and CHECKs equal the fresh schema", upgraded_shape == catalog_shape(server, fresh), str(upgraded_shape))
        run.check("upgrade: Web fields still readable (stock string, status, mode)",
                  server.query(up, "SELECT stock, status, selling_mode FROM product WHERE id=12345678901") == "123456789012345678901234567890\tONLINE\tFIXED_PRICE")

        # 3. repeat, resume, refusal ----------------------------------------------------------------------------
        snapshot = server.query(up, "SELECT id, sku, spu_code, attributes_json, requires_customization, updated_at FROM product ORDER BY id")
        time.sleep(1.1)
        server.run(up, v10)
        run.check("repeat: a second run changes nothing, not even updated_at",
                  snapshot == server.query(up, "SELECT id, sku, spu_code, attributes_json, requires_customization, updated_at FROM product ORDER BY id"))
        part = run.scratch()
        server.run(part, schema_v9)
        seed_v9(server, part)
        server.run(part, "ALTER TABLE product ADD COLUMN sku VARCHAR(64) NULL; ALTER TABLE product ADD COLUMN updated_at DATETIME(6) NULL;")
        server.run(part, v10)
        run.check("resume: a half-applied V10 completes", catalog_shape(server, part) == catalog_shape(server, fresh) and
                  server.query(part, "SELECT sku FROM product WHERE id=1") == "OX-00000001")
        none = run.scratch()
        server.run(none, "CREATE TABLE product(id BIGINT PRIMARY KEY); CREATE TABLE shop_order(id BIGINT PRIMARY KEY);")
        run.check("refusal: V10 stops on a database without V9 (SIGNAL 1644)", server.errno(none, v10) == SIGNAL)

        # 5. rejections and ON UPDATE -----------------------------------------------------------------------------
        base = ("INSERT INTO product(name,description,price,stock,category2_id,status,published_at{c}) "
                "VALUES ('x','x',1.00,'1',2,'ONLINE',NOW(6){v})")
        def ins(cols, vals):
            return base.format(c=cols, v=vals)
        cases = [
            ("duplicate SKU", server.errno(fresh, ins(",sku", ",'DUP-1'")) == 0 and server.errno(fresh, ins(",sku", ",'DUP-1'")) == DUP),
            ("blank SKU", server.errno(fresh, ins(",sku", ",'   '")) == CHK),
            ("SKU with surrounding space", server.errno(fresh, ins(",sku", ",' A '")) == CHK),
            ("blank SPU", server.errno(fresh, ins(",spu_code", ",''")) == CHK),
            ("attributes is an array", server.errno(fresh, ins(",attributes_json", ",'[]'")) == CHK),
            ("attributes is a scalar", server.errno(fresh, ins(",attributes_json", ",'\"x\"'")) == CHK),
            ("attributes is not JSON", server.errno(fresh, ins(",attributes_json", ",'not json'")) in (CHK, 3141)),
            ("requires_customization = 2", server.errno(fresh, ins(",requires_customization", ",2")) == CHK),
            ("flat object accepted", server.errno(fresh, ins(",sku,attributes_json", ",'OK-1','{\"color\":\"红\",\"capacity\":\"256GB\"}'")) == 0),
        ]
        for name, ok in cases:
            run.check(f"constraint: {name}", ok)
        before_ts = server.query(fresh, "SELECT updated_at FROM product WHERE sku='OK-1'")
        time.sleep(1.1)
        server.run(fresh, "UPDATE product SET stock='9' WHERE sku='OK-1'")
        after_ts = server.query(fresh, "SELECT updated_at FROM product WHERE sku='OK-1'")
        run.check("ON UPDATE moves updated_at", after_ts > before_ts, f"{before_ts} -> {after_ts}")
        run.check("selling_mode trigger still blocks a mode change",
                  server.errno(fresh, "UPDATE product SET selling_mode='AUCTION' WHERE sku='OK-1'") == 1644)
    finally:
        run.cleanup()
    failed = [r for r in run.results if not r["ok"]]
    summary = {"server_version": version, "v9_ref": args.v9_ref, "checks": len(run.results), "failed": len(failed), "results": run.results}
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
    parser.add_argument("--v9-ref", default="8ad0137", help="git commit whose schema.sql is the V9 baseline")
    parser.add_argument("--json", help="write the result as JSON to this path")
    sys.exit(verify(parser.parse_args()))
