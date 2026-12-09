"""R5 challenge-C database self-test for C-001～C-004 and C-029 on a disposable MySQL container.

Python standard library + Docker only (no backend JAR). Only the container created by this run is mutated and
removed; the root password is generated per run and never written to the JSON. Covers: the fresh schema.sql,
the V9 upgrade of a challenge-B database that already holds B orders, repeat/resume/refusal behaviour,
constraint and trigger rejections (by MySQL error number), and real two-session races on the unique keys
and on the order-row lock.

It is a DB-layer self-check by R5. It is not the Java service transaction test and not the independent R2
acceptance: the lock order customer -> order -> related rows -> product id asc is only rehearsed here as SQL.
H2 is never used; every statement runs on the MySQL image given by --image (default mysql:8.0.46).
"""
from __future__ import annotations

import argparse
from datetime import datetime
import hashlib
import json
from pathlib import Path
import re
import threading
import time
import traceback

from migrate_iteration2 import DockerMySQL, ROOT, MIGRATIONS
from verify_challenge_b_database import (ChallengeBVerification, V, CATEGORY, UPGRADE_SEED, HUGE, FIXTURE, LEGACY_SEED,
                                         NEW_TABLES as B_TABLES, TRIGGERS as B_TRIGGERS)

V9 = (MIGRATIONS / "V9__challenge_c_order_payment_address_aftersale.sql").read_text(encoding="utf-8")
SCHEMA = ROOT / "backend/src/main/resources/db/schema.sql"
C_TABLES = B_TABLES | {"customer_address", "payment_attempt", "payment_provider_event", "payment_success",
                       "refund_record", "logistics_carrier", "order_logistics", "after_sale_application",
                       "after_sale_attachment"}
C_TRIGGERS = B_TRIGGERS | {
    "trg_customer_address_guard", "trg_payment_attempt_guard", "trg_payment_provider_event_guard",
    "trg_payment_success_insert", "trg_payment_success_update", "trg_payment_success_delete",
    "trg_refund_record_insert", "trg_refund_record_update", "trg_refund_record_delete", "trg_order_logistics_guard",
    "trg_after_sale_insert", "trg_after_sale_update", "trg_after_sale_delete",
    "trg_after_sale_attachment_update", "trg_after_sale_attachment_delete"}
CHK, TRG, DUP, FK_INS, FK_DEL = 3819, 1644, 1062, 1452, 1451

T0 = "2026-11-01 10:00:00.000000"          # order creation; the payment window is [T0, T0 + 24h)
IN_WINDOW = "2026-11-02 09:59:59.000000"
AT_DUE = "2026-11-02 10:00:00.000000"
ADDRESS = "'张三','13800000001','浙江省杭州市','文一西路1号'"


def uu(n, tail="0"):
    return f"{n:08d}-0000-4000-8000-{tail * 12}"


def order(oid, status="PENDING_PAYMENT", *, cust=1, total="30.00", created=T0, contract="C", paid=None, cancel=None,
          address=True):
    cols = "id,order_no,customer_id,status,total_amount,created_at,contract_version"
    vals = f"{oid},'{uu(oid)}',{cust},'{status}','{total}','{created}','{contract}'"
    if contract == "C" and address:
        cols += ",delivery_recipient,delivery_phone,delivery_region,delivery_detail"
        vals += "," + ADDRESS
    if paid:
        cols += ",paid_at"
        vals += f",'{paid}'"
    if cancel:
        cols += ",cancelled_by,cancelled_at,cancel_reason"
        vals += f",'{cancel[0]}','{cancel[1]}','r'"
    return f"INSERT INTO shop_order({cols}) VALUES ({vals})"


def item(iid, oid, product=1, qty="3", unit="10.00", line="30.00"):
    return ("INSERT INTO order_item(id,order_id,product_id,product_name_snapshot,unit_price_snapshot,quantity_snapshot,"
            f"line_amount_snapshot) VALUES ({iid},{oid},{product},'p{product}',{unit},'{qty}','{line}')")


def attempt(aid, oid, status="PROCESSING", method="ALIPAY", key=None, result=None):
    finished = "NULL" if status == "PROCESSING" else "'2026-11-01 10:05:00'"
    outcome = result or ("SUCCESS" if status == "SUCCEEDED" else None)
    provider = f"'{outcome}','2026-11-01 10:04:00'" if outcome else "NULL,NULL"
    return ("INSERT INTO payment_attempt(id,order_id,method,status,request_key,request_hash,provider_result,"
            "provider_result_at,created_at,finished_at) VALUES "
            f"({aid},{oid},'{method}','{status}','{key or uu(aid, '1')}','{'a' * 64}',{provider},'2026-11-01 10:03:00',{finished})")


def success(sid, oid, aid, amount="30.00", method="ALIPAY", paid=IN_WINDOW):
    return (f"INSERT INTO payment_success(id,order_id,attempt_id,method,amount,paid_at) "
            f"VALUES ({sid},{oid},{aid},'{method}','{amount}','{paid}')")


def address(aid, cust=1, default=0, recipient="张三"):
    return ("INSERT INTO customer_address(id,customer_id,recipient,phone,region,detail,is_default,created_at,updated_at) "
            f"VALUES ({aid},{cust},'{recipient}','13800000001','浙江省','文一西路1号',{default},'2026-11-01 09:00:00','2026-11-01 09:00:00')")


def after_sale(sid, item_id, oid, cust=1, qty="1", title="质量问题"):
    return ("INSERT INTO after_sale_application(id,order_item_id,order_id,customer_id,quantity,title,description,status,"
            f"submitted_at) VALUES ({sid},{item_id},{oid},{cust},'{qty}','{title}',NULL,'PENDING','2026-11-03 10:00:00')")


def attachment(aid, cust=1, key=None, bound=None):
    app = bound if bound is not None else "NULL"
    return ("INSERT INTO after_sale_attachment(id,uploader_customer_id,application_id,storage_key,original_name,"
            f"content_type,size_bytes,uploaded_at) VALUES ({aid},{cust},{app},'{key or f'file-{aid}'}','证据.png',NULL,NULL,"
            "'2026-11-03 10:00:00')")


def refund(rid, source_type, source_id, oid, amount="30.00"):
    return ("INSERT INTO refund_record(id,source_type,source_id,order_id,amount,refunded_at) "
            f"VALUES ({rid},'{source_type}',{source_id},{oid},'{amount}','2026-11-03 11:00:00')")


class ChallengeCVerification(ChallengeBVerification):
    def __init__(self, args):
        super().__init__(args)
        self.container = "oxstore-c-db-" + self.container.rsplit("-", 1)[1]
        self.report["image"] = args.image
        self.report["races"] = []

    def verify(self, code, tasks, description, condition):
        """Record every result and keep going, so one run lists all failures; main() fails if any FAIL exists."""
        self.report["checks"].append({"id": code, "tasks": tasks.split(","), "description": description,
                                      "status": "PASS" if condition else "FAIL"})
        print(f"{'PASS' if condition else 'FAIL'} {code}: {description}", flush=True)

    def start(self):
        # same container bootstrap as challenge B, with this run's own database names
        import os
        env = os.environ.copy()
        env["MYSQL_ROOT_PASSWORD"] = self.password
        self.command(["docker", "run", "-d", "--pull=never", "--name", self.container,
                      "--label", "oxstore.r5.challenge-c=1", "-e", "MYSQL_ROOT_PASSWORD", self.args.image,
                      "--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci"], env=env)
        self.created = True
        deadline = time.monotonic() + 120
        while time.monotonic() < deadline:
            r = self.command(["docker", "exec", self.container, "sh", "-c",
                              'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -h127.0.0.1 --protocol=TCP -uroot -N -e "SELECT 1"'],
                             check=False)
            if r.returncode == 0 and r.stdout.strip() == b"1":
                break
            time.sleep(1)
        else:
            raise TimeoutError("Disposable MySQL did not become ready")
        names = ("fresh", "upgraded", "needsv7", "resume", "tool", "toolpartial", "toolunknown")
        self.admin_sql(";".join(f"CREATE DATABASE {n} CHARACTER SET utf8mb4" for n in names) + ";")
        self.db = {n: DockerMySQL(self.container, n) for n in names}
        self.report["mysql_version"] = self.db["fresh"].query("SELECT VERSION()")
        self.report["image_id"] = self.command(["docker", "inspect", "--format", "{{.Image}}", self.container]
                                               ).stdout.decode().strip()
        self.report["source_sha256"] = {
            "V9": hashlib.sha256(V9.encode("utf-8")).hexdigest(),
            "schema.sql": hashlib.sha256(SCHEMA.read_bytes()).hexdigest()}

    def stop(self):
        if getattr(self, "created", False):
            self.command(["docker", "rm", "-f", self.container], check=False)
            left = self.command(["docker", "ps", "-aq", "--filter", f"name={self.container}"]).stdout.strip()
            self.verify("Z01", "C-029", "Disposable container removed", not left)

    # ---- helpers ------------------------------------------------------------------------------------
    def run_all(self, db, code, tasks, description, statements, errno):
        """Every statement must be rejected with errno."""
        for index, statement in enumerate(statements, 1):
            self.rejected(db, f"{code}.{index}" if len(statements) > 1 else code, tasks, description, statement, errno)

    def race(self, db, code, tasks, description, a_stmt, b_stmt, errno=DUP):
        """Two real sessions. A holds its transaction open for 3 s; B starts 1 s later with the conflicting
        statement. B must block on A and then fail with errno (A committed first)."""
        out = {}

        def session(name, sql, delay):
            time.sleep(delay)
            began = time.monotonic()
            result = db.sql(sql, check=False)
            out[name] = (result, time.monotonic() - began)

        a = threading.Thread(target=session, args=("a", f"START TRANSACTION; {a_stmt}; DO SLEEP(3); COMMIT;", 0))
        b = threading.Thread(target=session, args=("b", f"START TRANSACTION; {b_stmt}; COMMIT;", 1.0))
        a.start(); b.start(); a.join(); b.join()
        (ra, _), (rb, waited) = out["a"], out["b"]
        ok = ra.returncode == 0 and rb.returncode != 0 and self.errno(rb) == errno and waited >= 1.2
        self.report["races"].append({"id": code, "b_waited_seconds": round(waited, 2), "b_errno": self.errno(rb)})
        self.verify(code, tasks, f"{description} (two sessions; B waited {waited:.1f}s, MySQL error {errno})", ok)

    def b_snapshot(self, db, tables):
        """Digest of the data that existed before V9 (explicit column lists where V9 adds columns)."""
        explicit = {
            "shop_order": "id,order_no,customer_id,status,total_amount,created_at,cancelled_by,cancelled_at,cancel_reason,version",
            "checkout_confirmation": "id,token,customer_id,total_amount,digest,created_at"}
        parts = {}
        for table in sorted(tables):
            cols = explicit.get(table, "*")
            parts[table] = db.query(f"SELECT {cols} FROM `{table}` ORDER BY 1")
        return parts

    # ---- fresh schema ---------------------------------------------------------------------------------
    def schema_checks(self):
        db = self.db["fresh"]
        db.sql(SCHEMA.read_text(encoding="utf-8"))
        tasks = "C-001,C-002,C-003"
        self.verify("S01", tasks, "Fresh schema.sql creates the nine B tables plus the nine C tables", C_TABLES == db.tables() - {
            t for t in db.tables() if t not in C_TABLES} and C_TABLES <= db.tables())
        self.verify("S02", tasks, "Exactly the expected 18 triggers are installed",
                    set(db.query("SELECT trigger_name FROM information_schema.triggers WHERE trigger_schema=DATABASE()").splitlines())
                    == C_TRIGGERS)
        self.verify("S03", "C-001", "shop_order.contract_version defaults to C and the delivery columns are LONGTEXT",
                    db.query("SELECT column_default FROM information_schema.columns WHERE table_schema=DATABASE() AND "
                             "table_name='shop_order' AND column_name='contract_version'") == "C" and
                    db.query("SELECT GROUP_CONCAT(data_type) FROM information_schema.columns WHERE table_schema=DATABASE() "
                             "AND table_name='shop_order' AND column_name LIKE 'delivery\\_%'") == "longtext,longtext,longtext,longtext")
        self.verify("S04", "C-001", "Carrier dictionary is seeded with five carriers",
                    db.query("SELECT GROUP_CONCAT(code ORDER BY sort_order) FROM logistics_carrier") == "SF,ZTO,YTO,STO,YD")
        self.verify("S05", "C-003", "Money columns of payment/refund and the after-sale quantity are LONGTEXT",
                    set(db.query("SELECT CONCAT(table_name,'.',column_name) FROM information_schema.columns WHERE table_schema=DATABASE() "
                                 "AND table_name IN ('payment_success','refund_record','after_sale_application') AND data_type='longtext' "
                                 "AND column_name IN ('amount','quantity')"
                                 ).splitlines()) == {"payment_success.amount", "refund_record.amount", "after_sale_application.quantity"})

    # ---- constraints (fresh) --------------------------------------------------------------------------
    def constraint_checks(self):
        db = self.db["fresh"]
        db.sql("""INSERT INTO customer(id,username,password_hash,phone,registered_at) VALUES
 (1,'c1','h','13800000000','2026-11-01 09:00:00'),(2,'c2','h','13800000000','2026-11-01 09:00:00');
INSERT INTO category(id,name,parent_id) VALUES (1,'一级',NULL),(2,'二级',1);
INSERT INTO product(id,name,description,price,stock,category2_id,selling_mode,status,published_at) VALUES
 (1,'p1','',10.00,'500',2,'FIXED_PRICE','ONLINE','2026-11-01 10:00:00'),
 (2,'p2','',20.00,'500',2,'FIXED_PRICE','ONLINE','2026-11-01 10:00:00');""")
        self.order_checks(db)
        self.address_checks(db)
        self.payment_checks(db)
        self.refund_logistics_checks(db)
        self.after_sale_checks(db)
        self.confirmation_checks(db)

    def order_checks(self, db):
        t = "C-001"
        self.accepted(db, "O01", t, "A C order in PENDING_PAYMENT with a delivery address is accepted", order(1))
        self.verify("O02", t, "A plain insert without contract_version becomes C",
                    db.sql("INSERT INTO shop_order(id,order_no,customer_id,status,total_amount,created_at,delivery_recipient,"
                           f"delivery_phone,delivery_detail) VALUES (40,'{uu(40)}',1,'PENDING_PAYMENT','1.00','{T0}','a','1','x')",
                           check=False).returncode == 0 and db.query("SELECT contract_version FROM shop_order WHERE id=40") == "C")
        self.accepted(db, "O03", t, "A B order (PLACED, no address, no payment) is accepted", order(2, "PLACED", contract="B", total="10.00"))
        self.rejected(db, "O04", t, "A B order cannot be PENDING_PAYMENT", order(41, "PENDING_PAYMENT", contract="B"), CHK)
        self.rejected(db, "O05", t, "A B order cannot be PAID", order(42, "PAID", contract="B", paid=IN_WINDOW), CHK)
        self.rejected(db, "O06", t, "A B order cannot carry a delivery address",
                      order(43, "PLACED", contract="B").replace("contract_version)", "contract_version,delivery_recipient,delivery_phone,delivery_detail)")
                      .replace("'B')", "'B','a','1','x')"), CHK)
        self.rejected(db, "O07", t, "A C order without a delivery address is rejected", order(44, address=False), CHK)
        self.rejected(db, "O08", t, "A blank delivery recipient is rejected",
                      order(45).replace("'张三'", "'   '"), CHK)
        self.rejected(db, "O09", t, "PAID without paid_at is rejected", order(46, "PAID"), CHK)
        self.rejected(db, "O10", t, "PENDING_PAYMENT with paid_at is rejected", order(47, paid=IN_WINDOW), CHK)
        self.rejected(db, "O11", t, "paid_at exactly at createdAt+24h is rejected", order(48, "PAID", paid=AT_DUE), CHK)
        self.rejected(db, "O12", t, "paid_at before creation is rejected", order(49, "PAID", paid="2026-11-01 09:59:59"), CHK)
        self.accepted(db, "O13", t, "paid_at one second before createdAt+24h is accepted", order(3, "PAID", paid=IN_WINDOW))
        self.rejected(db, "O14", t, "SYSTEM cancel before createdAt+24h is rejected",
                      order(50, "CANCELLED", cancel=("SYSTEM", "2026-11-02 09:59:59")), CHK)
        self.accepted(db, "O15", t, "SYSTEM cancel at exactly createdAt+24h of an unpaid C order is accepted",
                      order(4, "CANCELLED", cancel=("SYSTEM", AT_DUE)))
        self.rejected(db, "O16", t, "SYSTEM cancel of a B order is rejected",
                      order(51, "CANCELLED", contract="B", cancel=("SYSTEM", AT_DUE)), CHK)
        self.rejected(db, "O17", t, "SYSTEM cancel of a paid order is rejected",
                      order(52, "CANCELLED", paid=IN_WINDOW, cancel=("SYSTEM", AT_DUE)), CHK)
        self.accepted(db, "O18", t, "A paid order can be cancelled by the customer and keeps paid_at",
                      order(5, "CANCELLED", paid=IN_WINDOW, cancel=("CUSTOMER", "2026-11-02 11:00:00")))
        self.rejected(db, "O37", t, "CANCELLED with a cancel time but no initiator is rejected (NULL must not pass a CHECK)",
                      f"INSERT INTO shop_order(id,order_no,customer_id,status,total_amount,created_at,cancelled_at,contract_version) "
                      f"VALUES (53,'{uu(53)}',1,'CANCELLED','1.00','{T0}','{AT_DUE}','B')", CHK)
        for code, column, value in (("O19", "total_amount", "'99.00'"), ("O20", "customer_id", "2"),
                                    ("O21", "delivery_detail", "'别处'"), ("O22", "delivery_recipient", "'李四'"),
                                    ("O23", "contract_version", "'B'"), ("O24", "created_at", f"'{AT_DUE}'")):
            self.rejected(db, code, t, f"shop_order.{column} is immutable", f"UPDATE shop_order SET {column}={value} WHERE id=1", TRG)
        self.rejected(db, "O25", t, "paid_at cannot change once set", f"UPDATE shop_order SET paid_at='2026-11-01 11:00:00' WHERE id=3", TRG)
        self.rejected(db, "O26", t, "A cancelled order cannot return to another state", "UPDATE shop_order SET status='PAID' WHERE id=4", TRG)
        self.rejected(db, "O27", t, "A terminal order cannot change its cancellation record",
                      "UPDATE shop_order SET cancel_reason='改' WHERE id=4", TRG)
        self.rejected(db, "O28", t, "A B order cannot be given paid_at",
                      f"UPDATE shop_order SET paid_at='{IN_WINDOW}' WHERE id=2", CHK)
        self.accepted(db, "O29", t, "B history still moves through the old flow (PLACED to CONFIRMED)",
                      "UPDATE shop_order SET status='CONFIRMED' WHERE id=2")
        self.accepted(db, "O30", t, "A C order moves PENDING_PAYMENT to PAID with paid_at",
                      f"UPDATE shop_order SET status='PAID', paid_at='{IN_WINDOW}' WHERE id=1")
        self.accepted(db, "O31", t, "Order items attach to the order", item(1, 1) + "; " + item(2, 3, product=2, qty="2", unit="20.00", line="40.00"))
        # active attempt must belong to the order (checked by trigger; FK covers a missing attempt)
        db.sql(order(6) + "; " + order(7) + "; " + attempt(60, 6) + "; " + attempt(61, 7))
        self.rejected(db, "O32", t, "An order cannot point at another order's attempt",
                      "UPDATE shop_order SET active_payment_attempt_id=61 WHERE id=6", TRG)
        self.rejected(db, "O33", t, "An order cannot point at a missing attempt",
                      "UPDATE shop_order SET active_payment_attempt_id=9999 WHERE id=6", TRG)
        self.accepted(db, "O34", t, "An order can point at its own attempt", "UPDATE shop_order SET active_payment_attempt_id=60 WHERE id=6")
        db.sql(f"UPDATE shop_order SET status='PAID', paid_at='{IN_WINDOW}' WHERE id=6")
        self.rejected(db, "O35", t, "The active attempt is frozen once the order is paid",
                      "UPDATE shop_order SET active_payment_attempt_id=NULL WHERE id=6", TRG)
        self.rejected(db, "O36", t, "An order cannot be deleted while it has attempts", "DELETE FROM shop_order WHERE id=6", FK_DEL)

    def address_checks(self, db):
        t = "C-002"
        self.accepted(db, "A01", t, "A default address is accepted", address(1, 1, 1))
        self.rejected(db, "A02", t, "A second default for the same customer is rejected", address(2, 1, 1), DUP)
        self.accepted(db, "A03", t, "A non-default address for the same customer is accepted", address(3, 1, 0))
        self.accepted(db, "A04", t, "Another customer may have a default of their own", address(4, 2, 1))
        self.accepted(db, "A05", t, "Switching the default (clear, then set) in one transaction is accepted",
                      "START TRANSACTION; UPDATE customer_address SET is_default=0 WHERE id=1; "
                      "UPDATE customer_address SET is_default=1 WHERE id=3; COMMIT")
        self.rejected(db, "A06", t, "Setting a second default without clearing the first is rejected",
                      "UPDATE customer_address SET is_default=1 WHERE id=1", DUP)
        self.rejected(db, "A07", t, "A blank recipient is rejected", address(5, 1, 0, recipient=" "), CHK)
        self.rejected(db, "A08", t, "is_default outside 0/1 is rejected", address(6, 1, 2), CHK)
        self.rejected(db, "A09", t, "An address cannot change owner", "UPDATE customer_address SET customer_id=2 WHERE id=3", TRG)
        self.rejected(db, "A10", t, "updated_at before created_at is rejected",
                      "UPDATE customer_address SET updated_at='2026-10-01 00:00:00' WHERE id=3", CHK)
        self.accepted(db, "A11", t, "A 210 KB address text is accepted (beyond the 64 KB of TEXT; C-000 sets no length limit)",
                      address(7, 2, 0).replace("'文一西路1号'", "'" + "路" * 70000 + "'"))
        before = db.query("SELECT CONCAT_WS('|',delivery_recipient,delivery_phone,delivery_region,delivery_detail) FROM shop_order WHERE id=1")
        self.accepted(db, "A12", t, "Deleting an address is accepted", "DELETE FROM customer_address WHERE id=7")
        self.verify("A13", t, "Deleting or editing the address book never changes an order's address snapshot",
                    db.sql("UPDATE customer_address SET recipient='改名' WHERE id=3", check=False).returncode == 0 and
                    db.query("SELECT CONCAT_WS('|',delivery_recipient,delivery_phone,delivery_region,delivery_detail) FROM shop_order WHERE id=1") == before)

    def payment_checks(self, db):
        t = "C-001"
        db.sql(order(10) + "; " + order(11))
        self.accepted(db, "P01", t, "One PROCESSING attempt for an order is accepted", attempt(1, 10))
        self.rejected(db, "P02", t, "A second PROCESSING attempt for the same order is rejected", attempt(2, 10), DUP)
        self.rejected(db, "P03", t, "The same request key twice for one order is rejected", attempt(3, 10, "FAILED", key=uu(1, "1")), DUP)
        self.accepted(db, "P04", t, "A FAILED attempt next to a PROCESSING one is accepted (history)", attempt(4, 10, "FAILED", result="FAILURE"))
        self.accepted(db, "P05", t, "The same request key for a different order is accepted", attempt(5, 11, key=uu(1, "1")))
        self.rejected(db, "P06", t, "A bad request hash is rejected", attempt(6, 11, "FAILED").replace("'" + "a" * 64 + "'", "'xyz'"), CHK)
        self.rejected(db, "P07", t, "A bad request key is rejected", attempt(7, 10, "FAILED", key="not-a-uuid"), CHK)
        self.rejected(db, "P08", t, "A finished attempt without finished_at is rejected",
                      attempt(8, 10, "FAILED").replace("'2026-11-01 10:05:00')", "NULL)"), CHK)
        self.rejected(db, "P09", t, "SUCCEEDED requires provider_result SUCCESS", attempt(9, 10, "SUCCEEDED", result="FAILURE"), CHK)
        self.rejected(db, "P09b", t, "SUCCEEDED without any provider result is rejected (NULL must not pass a CHECK)",
                      attempt(15, 10, "FAILED").replace("'FAILED'", "'SUCCEEDED'"), CHK)
        self.rejected(db, "P09c", t, "A provider result time without a result is rejected",
                      "INSERT INTO payment_attempt(id,order_id,method,status,request_key,request_hash,provider_result,provider_result_at,created_at,finished_at) "
                      f"VALUES (16,10,'ALIPAY','FAILED','{uu(16, '1')}','{'a' * 64}',NULL,'2026-11-01 10:04:00','2026-11-01 10:03:00','2026-11-01 10:05:00')", CHK)
        self.rejected(db, "P10", t, "An unknown payment method is rejected", attempt(12, 10, "FAILED", method="CASH"), CHK)
        self.rejected(db, "P11", t, "An attempt for an unknown order is rejected", attempt(13, 9999), FK_INS)
        self.rejected(db, "P12", t, "A finished attempt cannot be reopened", "UPDATE payment_attempt SET status='PROCESSING', finished_at=NULL WHERE id=4", TRG)
        self.rejected(db, "P13", t, "An attempt's request key is immutable", f"UPDATE payment_attempt SET request_key='{uu(77, '2')}' WHERE id=1", TRG)
        self.accepted(db, "P14", t, "A processing attempt records the provider result once",
                      "UPDATE payment_attempt SET provider_result='ABANDON', provider_result_at='2026-11-01 10:04:00' WHERE id=1")
        self.rejected(db, "P15", t, "The provider result cannot be overwritten",
                      "UPDATE payment_attempt SET provider_result='SUCCESS' WHERE id=1", TRG)
        self.accepted(db, "P16", t, "An attempt is closed (VOIDED) after the provider abandon",
                      "UPDATE payment_attempt SET status='VOIDED', finished_at='2026-11-01 10:06:00' WHERE id=1")
        self.accepted(db, "P17", t, "After the attempt is closed a new PROCESSING attempt is accepted", attempt(14, 10, key=uu(14, "3")))
        # provider events
        ev = lambda eid, attempt_id, key, outcome="SUCCESS": (
            "INSERT INTO payment_provider_event(id,attempt_id,order_id,event_key,outcome,occurred_at) VALUES "
            f"({eid},{attempt_id},10,'{key}','{outcome}','2026-11-01 10:04:00')")
        self.accepted(db, "E01", t, "A provider event is stored before the order accepts it", ev(1, 14, uu(1, "4")))
        self.rejected(db, "E02", t, "The same event key for the same attempt is rejected (replay is idempotent)", ev(2, 14, uu(1, "4")), DUP)
        self.rejected(db, "E03", t, "An unknown outcome is rejected", ev(3, 14, uu(3, "4"), "PAID"), CHK)
        self.accepted(db, "E04", t, "An event is marked processed once",
                      "UPDATE payment_provider_event SET processed_at='2026-11-01 10:05:00', process_result='APPLIED' WHERE id=1")
        self.rejected(db, "E05", t, "A processed event cannot be processed again",
                      "UPDATE payment_provider_event SET process_result='IGNORED', ignore_reason='x' WHERE id=1", TRG)
        self.accepted(db, "E06", t, "A second event of another attempt is stored", ev(4, 4, uu(4, "4"), "FAILURE"))
        self.rejected(db, "E07", t, "IGNORED without a reason is rejected",
                      "UPDATE payment_provider_event SET processed_at='2026-11-01 10:05:00', process_result='IGNORED' WHERE id=4", CHK)
        self.rejected(db, "E08", t, "processed_at without a process_result is rejected (NULL must not pass a CHECK)",
                      "UPDATE payment_provider_event SET processed_at='2026-11-01 10:05:00' WHERE id=4", CHK)
        # payment success
        db.sql(order(12, total="30.00") + "; " + attempt(20, 12, "FAILED", result="FAILURE") + "; " + attempt(21, 12, "FAILED", result="FAILURE")
               + "; " + order(13, "PLACED", contract="B", total="10.00") + "; " + order(14, total="30.00") + "; " + attempt(22, 14)
               + "; " + attempt(23, 14, "FAILED", method="WECHAT", result="FAILURE"))
        self.rejected(db, "S01", t, "A success with the wrong amount is rejected", success(1, 12, 20, "29.99"), TRG)
        self.rejected(db, "S02", t, "A success whose method differs from the attempt is rejected", success(1, 12, 20, method="WECHAT"), TRG)
        self.rejected(db, "S03", t, "A success naming another order's attempt is rejected", success(1, 12, 22), TRG)
        self.rejected(db, "S04", t, "A success for a B order is rejected",
                      "INSERT INTO payment_attempt(id,order_id,method,status,request_key,request_hash,created_at) VALUES "
                      f"(24,13,'ALIPAY','PROCESSING','{uu(24, '1')}','{'a' * 64}','2026-11-01 10:03:00'); "
                      + success(1, 13, 24, "10.00"), TRG)
        self.rejected(db, "S05", t, "A success at createdAt+24h is rejected", success(1, 12, 20, paid=AT_DUE), TRG)
        self.rejected(db, "S06", t, "A success before the order exists in time is rejected", success(1, 12, 20, paid="2026-11-01 09:00:00"), TRG)
        db.sql(order(60, total="0.00") + "; " + attempt(70, 60, "FAILED", result="FAILURE"))
        self.rejected(db, "S07", t, "A zero payment amount is rejected even for a 0.00 order", success(9, 60, 70, "0.00"), CHK)
        self.accepted(db, "S08", t, "A valid success is accepted", success(1, 12, 20))
        self.rejected(db, "S09", t, "A second success for the same order is rejected", success(2, 12, 21), DUP)
        self.rejected(db, "S10", t, "The same attempt cannot succeed twice", success(2, 14, 20), TRG)
        self.rejected(db, "S11", t, "A success cannot be changed", "UPDATE payment_success SET amount='1.00' WHERE id=1", TRG)
        self.rejected(db, "S12", t, "A success cannot be deleted", "DELETE FROM payment_success WHERE id=1", TRG)
        self.accepted(db, "S13", t, "A huge exact amount is accepted when it equals the order total",
                      order(15, total=HUGE + ".00") + "; " + attempt(25, 15, "FAILED", result="FAILURE") + "; " + success(3, 15, 25, HUGE + ".00"))

    def refund_logistics_checks(self, db):
        t = "C-001"
        self.accepted(db, "R01", t, "A cancellation refund equal to the order total is accepted", refund(1, "CANCELLATION", 5, 5, "30.00"))
        self.rejected(db, "R02", t, "A second refund for the same cancellation is rejected", refund(2, "CANCELLATION", 5, 5, "30.00"), DUP)
        self.rejected(db, "R03", t, "A cancellation refund with a different amount is rejected", refund(3, "CANCELLATION", 3, 3, "29.00"), TRG)
        self.rejected(db, "R04", t, "A cancellation refund whose source id is not the order id is rejected", refund(4, "CANCELLATION", 1, 3, "30.00"), CHK)
        self.rejected(db, "R05", t, "A zero refund is rejected even for a 0.00 order", refund(5, "CANCELLATION", 60, 60, "0.00"), CHK)
        self.rejected(db, "R06", t, "A refund for a B order is rejected", refund(6, "CANCELLATION", 2, 2, "10.00"), TRG)
        self.rejected(db, "R07", t, "An after-sale refund must name an existing application", refund(7, "AFTER_SALE", 9999, 3, "40.00"), TRG)
        self.rejected(db, "R08", t, "A refund cannot be changed", "UPDATE refund_record SET amount='1.00' WHERE id=1", TRG)
        self.rejected(db, "R09", t, "A refund cannot be deleted", "DELETE FROM refund_record WHERE id=1", TRG)
        # logistics
        lg = lambda oid, carrier="SF", status=None: (
            "INSERT INTO order_logistics(order_id,carrier_code,tracking_no,status,status_time,created_at,updated_at) VALUES "
            f"({oid},'{carrier}','SF123',{'NULL,NULL' if status is None else f'{chr(39)}{status}{chr(39)},{chr(39)}2026-11-03 10:00:00{chr(39)}'},"
            "'2026-11-03 09:00:00','2026-11-03 09:00:00')")
        self.accepted(db, "L01", t, "A logistics row with no tracking status yet is accepted", lg(3))
        self.rejected(db, "L02", t, "A second logistics row for the same order is rejected", lg(3), DUP)
        self.rejected(db, "L03", t, "An unknown carrier is rejected", lg(1, "XX"), FK_INS)
        self.rejected(db, "L04", t, "A status without a time is rejected",
                      lg(1, status="COLLECTED").replace("'2026-11-03 10:00:00',", "NULL,", 1), CHK)
        self.rejected(db, "L05", t, "A blank tracking number is rejected", lg(1).replace("'SF123'", "'  '"), CHK)
        self.accepted(db, "L06", t, "Logistics progress moves forward",
                      "UPDATE order_logistics SET status='IN_TRANSIT', status_time='2026-11-03 12:00:00' WHERE order_id=3")
        self.rejected(db, "L07", t, "Logistics progress cannot move backwards",
                      "UPDATE order_logistics SET status='COLLECTED', status_time='2026-11-03 13:00:00' WHERE order_id=3", TRG)
        self.rejected(db, "L08", t, "Logistics progress cannot be cleared",
                      "UPDATE order_logistics SET status=NULL, status_time=NULL WHERE order_id=3", TRG)
        self.rejected(db, "L10", t, "A status time without a status is rejected (NULL must not pass a CHECK)",
                      lg(1).replace("NULL,NULL,", "NULL,'2026-11-03 10:00:00',"), CHK)
        self.accepted(db, "L09", t, "The tracking number may be corrected", "UPDATE order_logistics SET tracking_no='SF999' WHERE order_id=3")

    def after_sale_checks(self, db):
        t = "C-003"
        self.accepted(db, "F01", t, "An application for a purchased item is accepted", after_sale(1, 1, 1, qty="2"))
        self.rejected(db, "F02", t, "A second application for the same item is rejected (once for life)", after_sale(2, 1, 1, qty="1"), DUP)
        self.rejected(db, "F03", t, "An item that is not in the order is rejected", after_sale(2, 2, 1, qty="1"), TRG)
        self.rejected(db, "F04", t, "Another customer cannot apply for the order", after_sale(2, 2, 3, cust=2, qty="1"), TRG)
        self.rejected(db, "F05", t, "A quantity longer than the purchased quantity is rejected (2 -> 10)", after_sale(2, 2, 3, qty="10"), TRG)
        self.rejected(db, "F06", t, "A quantity above the purchased quantity with equal length is rejected (2 -> 3)", after_sale(2, 2, 3, qty="3"), TRG)
        self.rejected(db, "F07", t, "Quantity zero is rejected", after_sale(2, 2, 3, qty="0"), CHK)
        self.rejected(db, "F09", t, "A blank title is rejected", after_sale(2, 2, 3, qty="1", title="  "), CHK)
        # huge purchased quantity: string comparison keeps working beyond 64-bit
        db.sql(order(16, "PAID", paid=IN_WINDOW, total=HUGE + "0.00") + "; " + item(3, 16, qty=HUGE, line=HUGE + "0.00"))
        self.accepted(db, "F10", t, "Applying for exactly a huge purchased quantity is accepted", after_sale(3, 3, 16, qty=HUGE))
        db.sql(order(17, "PAID", paid=IN_WINDOW, total=HUGE + "0.00") + "; " + item(4, 17, qty=HUGE, line=HUGE + "0.00"))
        self.rejected(db, "F08", t, "A leading-zero quantity is rejected", after_sale(9, 4, 17, qty="01"), CHK)
        self.rejected(db, "F11", t, "One more than the huge purchased quantity is rejected",
                      after_sale(4, 4, 17, qty=str(int(HUGE) + 1)), TRG)
        self.rejected(db, "F12", t, "An application for a B order is rejected",
                      item(5, 2, product=1, qty="1", line="10.00") + "; " + after_sale(5, 5, 2, qty="1"), TRG)
        self.rejected(db, "F13", t, "Application content cannot change", "UPDATE after_sale_application SET quantity='1' WHERE id=1", TRG)
        self.rejected(db, "F14", t, "PROCESSED without a result is rejected",
                      "UPDATE after_sale_application SET status='PROCESSED', processed_at='2026-11-04 10:00:00' WHERE id=1", CHK)
        self.accepted(db, "F15", t, "A result is registered once",
                      "UPDATE after_sale_application SET status='PROCESSED', result='REFUND', processed_at='2026-11-04 10:00:00' WHERE id=1")
        self.rejected(db, "F16", t, "A registered result cannot change",
                      "UPDATE after_sale_application SET result='EXCHANGE' WHERE id=1", TRG)
        self.rejected(db, "F17", t, "An application is never deleted", "DELETE FROM after_sale_application WHERE id=1", TRG)
        self.accepted(db, "F18", t, "An after-sale refund naming the application of the same order is accepted", refund(10, "AFTER_SALE", 1, 1, "20.00"))
        self.rejected(db, "F19", t, "An after-sale refund naming another order's application is rejected", refund(11, "AFTER_SALE", 3, 1, "20.00"), TRG)
        self.rejected(db, "F20", t, "A second refund for the same application is rejected", refund(12, "AFTER_SALE", 1, 1, "20.00"), DUP)
        # attachments
        self.accepted(db, "T01", t, "An uploaded file waits unbound", attachment(1))
        self.rejected(db, "T02", t, "A storage key is unique", attachment(2, key="file-1"), DUP)
        self.rejected(db, "T03", t, "A storage key with a path separator is rejected", attachment(2, key="a/b"), CHK)
        self.rejected(db, "T04", t, "A file uploaded by another customer cannot be bound",
                      attachment(3, cust=2) + "; UPDATE after_sale_attachment SET application_id=1 WHERE id=3", TRG)
        self.accepted(db, "T05", t, "The uploader binds the file to their application", "UPDATE after_sale_attachment SET application_id=1 WHERE id=1")
        self.rejected(db, "T06", t, "A bound file cannot be rebound", "UPDATE after_sale_attachment SET application_id=3 WHERE id=1", TRG)
        self.rejected(db, "T07", t, "A bound file cannot be deleted", "DELETE FROM after_sale_attachment WHERE id=1", TRG)
        self.accepted(db, "T08", t, "An unbound file can be cleaned up", "DELETE FROM after_sale_attachment WHERE id=3")
        self.rejected(db, "T09", t, "A file's storage key cannot change", "UPDATE after_sale_attachment SET storage_key='other' WHERE id=1", TRG)
        self.accepted(db, "T10", t, "There is no cap on the number of files per application",
                      "INSERT INTO after_sale_attachment(uploader_customer_id,application_id,storage_key,original_name,uploaded_at) "
                      "SELECT 1,1,CONCAT('bulk-',seq),'f','2026-11-03 10:00:00' FROM (SELECT 1 AS seq UNION SELECT 2 UNION SELECT 3 UNION SELECT 4 "
                      "UNION SELECT 5 UNION SELECT 6 UNION SELECT 7 UNION SELECT 8 UNION SELECT 9 UNION SELECT 10 UNION SELECT 11) s")

    def confirmation_checks(self, db):
        t = "C-001"
        cc = lambda cid, token_n, consumed="NULL, NULL": (
            "INSERT INTO checkout_confirmation(id,token,customer_id,total_amount,digest,created_at,consumed_at,consumed_order_id) VALUES "
            f"({cid},'{uu(token_n, '9')}',1,'30.00','{'b' * 64}','2026-11-01 09:50:00',{consumed})")
        self.accepted(db, "K01", t, "An unconsumed token is accepted", cc(1, 1))
        self.accepted(db, "K02", t, "A token consumed by an order is accepted", cc(2, 2, f"'{T0}', 1"))
        self.rejected(db, "K03", t, "A second token cannot consume the same order", cc(3, 3, f"'{T0}', 1"), DUP)
        self.rejected(db, "K04", t, "consumed_at without an order is rejected", cc(4, 4, f"'{T0}', NULL"), CHK)
        self.rejected(db, "K05", t, "An order without consumed_at is rejected", cc(5, 5, "NULL, 3"), CHK)
        self.rejected(db, "K06", t, "consumed_order_id must reference an order", cc(6, 6, f"'{T0}', 9999"), FK_INS)

    # ---- two-session races ------------------------------------------------------------------------------
    def race_checks(self):
        db = self.db["fresh"]
        db.sql(order(20) + "; " + order(21) + "; " + order(22, "PAID", paid=IN_WINDOW) + "; " + item(20, 22, qty="5", line="50.00") + "; " + order(23) + "; " + attempt(30, 23, "FAILED", result="FAILURE")
               + "; " + attempt(31, 23, "FAILED", key=uu(31, "1"), result="FAILURE") + "; " + order(24, "CANCELLED", cancel=("CUSTOMER", "2026-11-02 08:00:00"))
               + "; " + order(25) + "; " + order(26) + "; " + order(27) + "; " + order(28))
        t = "C-029"
        self.race(db, "X01", t, "Two PROCESSING attempts for one order: exactly one survives",
                  attempt(40, 20), attempt(41, 20, key=uu(41, "1")))
        self.race(db, "X02", t, "Two default addresses for one customer: exactly one survives",
                  "UPDATE customer_address SET is_default=0 WHERE customer_id=2; " + address(30, 2, 1),
                  address(31, 2, 1))
        self.race(db, "X03", t, "Two after-sale applications for one item: exactly one survives",
                  after_sale(30, 20, 22, qty="1"), after_sale(31, 20, 22, qty="2"))
        self.race(db, "X04", t, "Two payment successes for one order: exactly one survives",
                  success(30, 23, 30), success(31, 23, 31))
        self.race(db, "X05", t, "Two cancellation refunds for one order: exactly one survives",
                  refund(30, "CANCELLATION", 24, 24, "30.00"), refund(31, "CANCELLATION", 24, 24, "30.00"))
        db.sql("INSERT INTO checkout_confirmation(id,token,customer_id,total_amount,digest,created_at) VALUES "
               f"(30,'{uu(30, '8')}',1,'30.00','{'b' * 64}','2026-11-01 09:50:00'),(31,'{uu(31, '8')}',1,'30.00','{'b' * 64}','2026-11-01 09:50:00')")
        self.race(db, "X06", t, "Two tokens consuming one order: exactly one survives",
                  f"UPDATE checkout_confirmation SET consumed_at='{T0}', consumed_order_id=25 WHERE id=30",
                  f"UPDATE checkout_confirmation SET consumed_at='{T0}', consumed_order_id=25 WHERE id=31")
        self.pay_vs_expire(db)

    def pay_vs_expire(self, db):
        """Order-row lock rehearsal (SQL only): the loser re-reads under the lock and changes nothing."""
        t = "C-029"
        for code, first, second, expected in (
                ("X07", f"UPDATE shop_order SET status='PAID', paid_at='{IN_WINDOW}' WHERE id=26 AND status='PENDING_PAYMENT' AND paid_at IS NULL",
                 f"UPDATE shop_order SET status='CANCELLED', cancelled_by='SYSTEM', cancelled_at='{AT_DUE}', cancel_reason='expired' "
                 "WHERE id=26 AND status='PENDING_PAYMENT' AND paid_at IS NULL", ("PAID", 26)),
                ("X08", f"UPDATE shop_order SET status='CANCELLED', cancelled_by='SYSTEM', cancelled_at='{AT_DUE}', cancel_reason='expired' "
                 "WHERE id=27 AND status='PENDING_PAYMENT' AND paid_at IS NULL",
                 f"UPDATE shop_order SET status='PAID', paid_at='{IN_WINDOW}' WHERE id=27 AND status='PENDING_PAYMENT' AND paid_at IS NULL",
                 ("CANCELLED", 27))):
            out = {}

            def session(name, sql, delay):
                time.sleep(delay)
                began = time.monotonic()
                out[name] = (db.sql(sql, check=False), time.monotonic() - began)

            oid = expected[1]
            a = threading.Thread(target=session, args=("a", f"START TRANSACTION; SELECT id FROM shop_order WHERE id={oid} FOR UPDATE; DO SLEEP(3); {first}; SELECT ROW_COUNT(); COMMIT;", 0))
            b = threading.Thread(target=session, args=("b", f"START TRANSACTION; SELECT id FROM shop_order WHERE id={oid} FOR UPDATE; {second}; SELECT ROW_COUNT(); COMMIT;", 1.0))
            a.start(); b.start(); a.join(); b.join()
            (ra, _), (rb, waited) = out["a"], out["b"]
            a_rows = ra.stdout.decode().split()[-1:] if ra.returncode == 0 else None
            b_rows = rb.stdout.decode().split()[-1:] if rb.returncode == 0 else None
            final = db.query(f"SELECT status FROM shop_order WHERE id={oid}")
            self.verify(code, t, f"The lock holder wins ({'pay' if code == 'X07' else 'expiry'} first): the other side blocks, re-reads, "
                                  f"changes 0 rows and the order ends {expected[0]} (B waited {waited:.1f}s)",
                        ra.returncode == 0 and rb.returncode == 0 and a_rows == ["1"] and b_rows == ["0"]
                        and final == expected[0] and waited >= 1.2)
            self.report["races"].append({"id": code, "b_waited_seconds": round(waited, 2), "final_status": final})

    def seed_b_orders(self, db):
        db.sql(f"""INSERT INTO shop_order(id,order_no,customer_id,status,total_amount,created_at,cancelled_by,cancelled_at,cancel_reason) VALUES
 (1000,'{uu(1000)}',1,'PLACED','10.00','2026-11-03 10:00:00',NULL,NULL,NULL),
 (1001,'{uu(1001)}',1,'CONFIRMED','11.00','2026-11-03 10:01:00',NULL,NULL,NULL),
 (1002,'{uu(1002)}',1,'SHIPPED','12.00','2026-11-03 10:02:00',NULL,NULL,NULL),
 (1003,'{uu(1003)}',1,'COMPLETED','13.00','2026-11-03 10:03:00',NULL,NULL,NULL),
 (1004,'{uu(1004)}',1,'CANCELLED','14.00','2026-11-03 10:04:00','CUSTOMER','2026-11-03 12:00:00','改主意');
INSERT INTO order_item(order_id,product_id,product_name_snapshot,unit_price_snapshot,quantity_snapshot,line_amount_snapshot) VALUES
 (1000,10,'在售一口价',10.00,'1','10.00'),(1001,11,'交易冻结一口价',11.00,'1','11.00'),
 (1002,12,'排队中一口价',12.00,'1','12.00'),(1003,13,'手动冻结一口价',13.00,'1','13.00'),(1004,14,'零库存下架',14.00,'1','14.00');
INSERT INTO checkout_confirmation(id,token,customer_id,total_amount,digest,created_at) VALUES
 (1,'{uu(1, '9')}',1,'10.00','{'b' * 64}','2026-11-03 09:50:00');""")

    # ---- upgrade B -> C ---------------------------------------------------------------------------------
    def upgrade_checks(self):
        t = "C-004"
        db = self.db["upgraded"]
        self.build_v6(db)
        db.sql(V["V7"])
        db.sql(V["V8"])
        self.seed_b_orders(db)
        before_tables = db.tables()
        before = self.b_snapshot(db, before_tables)
        counts_before = {name: db.query(f"SELECT COUNT(*) FROM `{name}`") for name in before_tables}
        r = db.sql(V9, check=False)
        self.verify("U01", t, "V9 applies to a B database that already holds orders", r.returncode == 0)
        after = self.b_snapshot(db, before_tables)
        self.verify("U02", t, "Every row that existed before V9 (all pre-existing tables) is byte-identical afterwards", before == after)
        self.verify("U03", t, "Row counts of all pre-existing tables are unchanged",
                    counts_before == {name: db.query(f"SELECT COUNT(*) FROM `{name}`") for name in before_tables})
        self.verify("U04", t, "All five historical orders are contract B, none became PENDING_PAYMENT or PAID, none carries paid_at or an address",
                    db.query("SELECT GROUP_CONCAT(CONCAT(id,':',contract_version,':',status) ORDER BY id) FROM shop_order") ==
                    "1000:B:PLACED,1001:B:CONFIRMED,1002:B:SHIPPED,1003:B:COMPLETED,1004:B:CANCELLED" and
                    db.query("SELECT COUNT(*) FROM shop_order WHERE paid_at IS NOT NULL OR active_payment_attempt_id IS NOT NULL "
                             "OR delivery_recipient IS NOT NULL OR delivery_phone IS NOT NULL OR delivery_region IS NOT NULL "
                             "OR delivery_detail IS NOT NULL") == "0")
        self.verify("U05", t, "The historical checkout token stays unconsumed (not back-filled)",
                    db.query("SELECT COUNT(*) FROM checkout_confirmation WHERE consumed_at IS NULL AND consumed_order_id IS NULL") == "1")
        self.verify("U06", t, "The new C tables exist and are empty; the carrier dictionary is seeded",
                    C_TABLES <= db.tables() and
                    all(db.query(f"SELECT COUNT(*) FROM `{n}`") == "0" for n in C_TABLES - B_TABLES - {"logistics_carrier"}) and
                    db.query("SELECT COUNT(*) FROM logistics_carrier") == "5")
        after_v9 = self.b_snapshot(db, db.tables())
        r = db.sql(V9, check=False)
        self.verify("U07", t, "Re-running V9 changes nothing", r.returncode == 0 and self.b_snapshot(db, db.tables()) == after_v9)
        self.verify("U08", t, "The upgraded schema equals the fresh schema.sql (columns, constraints, checks, indexes, triggers)",
                    self.signature(db) == self.signature(self.db["fresh"]))
        self.verify("U09", t, "The upgraded database installs exactly the expected 18 triggers",
                    set(db.query("SELECT trigger_name FROM information_schema.triggers WHERE trigger_schema=DATABASE()").splitlines()) == C_TRIGGERS)
        # old and new orders after the upgrade
        self.rejected(db, "U10", t, "A historical B order cannot be paid", f"UPDATE shop_order SET paid_at='{IN_WINDOW}' WHERE id=1000", CHK)
        self.rejected(db, "U11", t, "A historical B order cannot be cancelled by SYSTEM",
                      "UPDATE shop_order SET status='CANCELLED', cancelled_by='SYSTEM', cancelled_at='2026-12-01 00:00:00', cancel_reason='x' WHERE id=1000", CHK)
        self.accepted(db, "U12", t, "A historical B order still follows the old cancel path (legacy flow stays valid at DB level)",
                      "UPDATE shop_order SET status='CANCELLED', cancelled_by='SELLER', cancelled_at='2026-11-04 00:00:00', cancel_reason='x' WHERE id=1001")
        self.rejected(db, "U13", t, "A new order without an address is rejected (it defaults to C)",
                      f"INSERT INTO shop_order(order_no,customer_id,status,total_amount,created_at) VALUES ('{uu(2000)}',1,'PENDING_PAYMENT','1.00','{T0}')", CHK)
        self.accepted(db, "U14", t, "A new order with an address is accepted and is contract C",
                      f"INSERT INTO shop_order(id,order_no,customer_id,status,total_amount,created_at,delivery_recipient,delivery_phone,delivery_detail) "
                      f"VALUES (2001,'{uu(2001)}',1,'PENDING_PAYMENT','1.00','{T0}','a','1','x')")
        self.verify("U15", t, "That new order is contract C", db.query("SELECT contract_version FROM shop_order WHERE id=2001") == "C")
        self.accepted(db, "U16", t, "After-sale of a B order's item is refused while a C order item is accepted",
                      "INSERT INTO order_item(order_id,product_id,product_name_snapshot,unit_price_snapshot,quantity_snapshot,line_amount_snapshot) "
                      "VALUES (2001,10,'p',1.00,'1','1.00')")
        self.rejected(db, "U17", t, "After-sale of a historical B order's item is rejected",
                      "INSERT INTO after_sale_application(order_item_id,order_id,customer_id,quantity,title,status,submitted_at) "
                      "SELECT id,order_id,1,'1','x','PENDING','2026-11-05 00:00:00' FROM order_item WHERE order_id=1003", TRG)
        # refusal and resume
        needs = self.db["needsv7"]
        self.build_v6(needs)
        fingerprint = self.fingerprint(needs)
        r = needs.sql(V9, check=False)
        self.verify("U18", t, "V9 on a database without V7 stops and changes nothing",
                    r.returncode != 0 and b"requires the complete V7" in r.stderr and self.fingerprint(needs) == fingerprint
                    and "customer_address" not in needs.tables())
        resume = self.db["resume"]
        self.build_v6(resume)
        resume.sql(V["V7"] + V["V8"])
        resume.sql(V9)
        resume.sql("DROP TRIGGER trg_payment_success_insert; ALTER TABLE shop_order DROP CHECK chk_shop_order_paid; "
                   "DROP TABLE after_sale_attachment; DROP TABLE after_sale_application; "
                   "ALTER TABLE shop_order DROP CHECK chk_shop_order_cancel")
        self.verify("U19", t, "Simulated interruption leaves triggers, CHECKs and tables missing",
                    resume.query("SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND trigger_name='trg_payment_success_insert'") == "0"
                    and "after_sale_application" not in resume.tables())
        r = resume.sql(V9, check=False)
        self.verify("U20", t, "Re-running V9 restores everything and ends equal to the fresh schema",
                    r.returncode == 0 and self.signature(resume) == self.signature(self.db["fresh"]) and
                    set(resume.query("SELECT trigger_name FROM information_schema.triggers WHERE trigger_schema=DATABASE()").splitlines()) == C_TRIGGERS)
        self.rejected(resume, "U21", t, "The restored SYSTEM-cancel CHECK rejects an early expiry again",
                      f"INSERT INTO shop_order(order_no,customer_id,status,total_amount,created_at,cancelled_by,cancelled_at,delivery_recipient,delivery_phone,delivery_detail) "
                      f"VALUES ('{uu(3000)}',1,'CANCELLED','1.00','{T0}','SYSTEM','2026-11-01 11:00:00','a','1','x')", CHK)


    # ---- the migration tool (C-004 / C-040) -----------------------------------------------------------
    def run_tool(self, database, *extra, backup_dir):
        import subprocess
        import sys
        result = subprocess.run([sys.executable, str(ROOT / "scripts/migrate_challenge_c.py"), "--container", self.container,
                                 "--database", database, "--backup-dir", str(backup_dir), *extra],
                                capture_output=True, cwd=ROOT, timeout=300)
        text = result.stdout.decode("utf-8", errors="replace")
        try:
            data = json.loads(text) if text.strip() else None
        except ValueError:
            data = None
        return result.returncode, data, result.stderr.decode("utf-8", errors="replace")

    def tool_checks(self):
        import shutil
        import tempfile
        t = "C-004,C-040"
        backups = Path(tempfile.mkdtemp(prefix="oxstore-c-backups-"))
        try:
            db = self.db["tool"]
            self.build_v6(db)
            db.sql(V["V7"] + V["V8"])
            self.seed_b_orders(db)
            tables = db.tables()
            code, data, _ = self.run_tool("tool", "--check-only", backup_dir=backups)
            self.verify("M01", t, "--check-only classifies a challenge-B database, plans V9 only and changes nothing",
                        code == 0 and data["phase"] == "challenge_b" and data["plan"] == ["V9"] and data["changes_made"] is False
                        and db.tables() == tables and not list(backups.iterdir()))
            busy = threading.Thread(target=lambda: db.sql("DO SLEEP(8)", check=False))
            busy.start()
            time.sleep(1.5)
            code, data, err = self.run_tool("tool", backup_dir=backups)
            busy.join()
            self.verify("M02", t, "The tool refuses while another connection is open on the database, and changes nothing",
                        code != 0 and "other connection" in err and db.tables() == tables and not list(backups.iterdir()))
            code, data, err = self.run_tool("tool", backup_dir=backups)
            ok = code == 0 and data is not None
            self.verify("M03", t, "The upgrade succeeds: phase challenge_b -> challenge_c with V9 applied", ok and
                        data["phase_before"] == "challenge_b" and data["phase_after"] == "challenge_c" and data["applied"] == ["V9"])
            if ok:
                backup = Path(data["backup"])
                self.verify("M04", t, "A non-empty backup exists and its SHA-256 matches the report",
                            backup.is_file() and backup.stat().st_size == data["backup_bytes"] > 0
                            and hashlib.sha256(backup.read_bytes()).hexdigest() == data["backup_sha256"])
                self.verify("M05", t, "The backup was proven restorable (scratch database, equal digests) before V9 ran, and the scratch database is gone",
                            data["restore_check"]["digests_equal"] is True and not any(
                                n.startswith("tool_restorecheck") for n in db.query("SHOW DATABASES").splitlines()))
                self.verify("M06", t, "Order counts per status are identical before and after; all 5 historical orders are contract B",
                            data["order_profile_before"] == data["order_profile_after"] and data["historical_orders_contract_b"] == 5
                            and data["order_profile_before"]["by_status"] == {"CANCELLED": "1", "COMPLETED": "1", "CONFIRMED": "1",
                                                                           "PLACED": "1", "SHIPPED": "1"})
                rows = Path(data["unfinished_b_orders_csv"]).read_text(encoding="utf-8-sig").splitlines()
                self.verify("M07", t, "The unfinished-B-order list holds exactly the PLACED/CONFIRMED/SHIPPED historical orders",
                            data["unfinished_b_orders"] == 3 and len(rows) == 4 and rows[0].startswith("order_id,order_no")
                            and {r.split(",")[3] for r in rows[1:]} == {"PLACED", "CONFIRMED", "SHIPPED"})
            code, again, _ = self.run_tool("tool", backup_dir=backups)
            self.verify("M08", t, "Running the tool again is accepted as challenge_c -> V9 and changes nothing",
                        code == 0 and again["phase_before"] == "challenge_c" and again["phase_after"] == "challenge_c")
            self.verify("M09", t, "The tool-upgraded schema equals the fresh schema.sql", self.signature(db) == self.signature(self.db["fresh"]))
            # interrupted V9: the tool recognises it and finishes it
            partial = self.db["toolpartial"]
            self.build_v6(partial)
            partial.sql(V["V7"] + V["V8"])
            self.seed_b_orders(partial)
            partial.sql(V9)
            partial.sql("DROP TABLE after_sale_attachment; DROP TABLE after_sale_application; DROP TABLE order_logistics")
            code, data, err = self.run_tool("toolpartial", backup_dir=backups)
            self.verify("M10", t, "An interrupted V9 (tables missing) is recognised and completed; the result equals the fresh schema",
                        code == 0 and data["phase_before"] == "challenge_c_partial" and data["phase_after"] == "challenge_c"
                        and self.signature(partial) == self.signature(self.db["fresh"]))
            # an auction-phase database is chained through V7, V8 and V9 under one backup
            chain = self.db["needsv7"]
            code, data, err = self.run_tool("needsv7", backup_dir=backups)
            self.verify("M11", t, "An auction-phase database is upgraded through V7, V8 and V9 under one backup",
                        code == 0 and data["phase_before"] == "auction" and data["applied"] == ["V7", "V8", "V9"]
                        and data["phase_after"] == "challenge_c" and self.signature(chain) == self.signature(self.db["fresh"]))
            # unknown layout: refused, no backup, no change
            unknown = self.db["toolunknown"]
            self.build_v6(unknown)
            unknown.sql(V["V7"] + V["V8"] + "CREATE TABLE stray_table(id INT)")
            before_files = set(backups.iterdir())
            before_tables = unknown.tables()
            code, data, err = self.run_tool("toolunknown", backup_dir=backups)
            self.verify("M12", t, "A database with an unknown extra table is refused with no backup written and no change",
                        code != 0 and "Unrecognised" in err and set(backups.iterdir()) == before_files and unknown.tables() == before_tables)
        finally:
            shutil.rmtree(backups, ignore_errors=True)

    def save(self):
        self.report["summary"] = {"pass": sum(c["status"] == "PASS" for c in self.report["checks"]),
                                  "fail": sum(c["status"] == "FAIL" for c in self.report["checks"])}
        self.args.output.parent.mkdir(parents=True, exist_ok=True)
        self.args.output.write_text(json.dumps(self.report, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"summary {self.report['summary']} -> {self.args.output}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--image", default="mysql:8.0.46")
    parser.add_argument("--output", type=Path, default=ROOT / "docs/test/evidence/r5-challenge-c-db/mysql-results.json")
    args = parser.parse_args()
    run = ChallengeCVerification(args)
    error = None
    try:
        run.start()
        run.schema_checks()
        run.constraint_checks()
        run.race_checks()
        run.upgrade_checks()
        run.tool_checks()
    except Exception as exc:
        error = exc
        run.report["error"] = str(exc)
        traceback.print_exc()
    finally:
        try:
            run.finish()
        except Exception as exc:
            error = error or exc
            run.report["cleanup_error"] = str(exc)
        failed = [c["id"] for c in run.report["checks"] if c["status"] == "FAIL"]
        run.report["failed_checks"] = failed
        run.report["success"] = error is None and not failed
        run.save()
    return 0 if run.report["success"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
