"""C-046 reproducible challenge-C test dataset (dataset id C046-v1) for an EXPLICIT test database.

Why SQL and why a rebuild: V9 triggers forbid deleting payment, refund and after-sale rows and forbid changing
created_at, so a "reset" cannot be a DELETE and a time-based demo cannot back-date an existing order. `reset-seed`
therefore drops and re-creates the whole test database from schema.sql, then inserts the fixed dataset; orders that
must look old are INSERTed with an old created_at (inserts are allowed). The 24-hour rule itself is never touched.

Safety (all enforced before anything is changed):
  * the database must be `oxstore_test_*`, `oxstore_c046_*` or `oxstore_c030_*`, OR be `shop` inside a Compose project
    whose name starts with `oxstore-c039-`, `oxstore-c041-`, `oxstore-c046-` or `oxstore-test-`  (never a deployment's `oxstore` project)
  * `--confirm-reset` must repeat the database name
  * no other connection may be open on the database (stop the backend first; restart it afterwards)
  * the database server clock must be Asia/Shanghai (UTC+8), the zone the application uses for business time
No card numbers or payment credentials exist in the dataset (the payment simulator never collects them). The customer
password is supplied through an environment variable and is only stored as a BCrypt hash.

  python scripts/seed_challenge_c_demo.py reset-seed --container <mysql container> --database <db> \
        --confirm-reset <db> --customer-password-env C046_CUSTOMER_PASSWORD [--manifest out.json]
  python scripts/seed_challenge_c_demo.py add-boundary-order --container ... --database ... --due-in-seconds 30
  python scripts/seed_challenge_c_demo.py status --container ... --database ...
"""
from __future__ import annotations

import argparse
from datetime import datetime
from decimal import Decimal
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
DATASET_ID = "C046-v1"
ALLOWED_DATABASE = re.compile(r"^oxstore_(test|c046|c030)_[a-z0-9_]+$")
ALLOWED_PROJECT = re.compile(r"^oxstore-(c039|c041|c046|test)-[a-z0-9-]+$")
# the exported release folder ships the schema as database/schema.sql
SCHEMA = ROOT / "database/schema.sql" if (ROOT / "database/schema.sql").exists() else ROOT / "backend/src/main/resources/db/schema.sql"
BASELINE_STOCK = {"A": 100, "B": 50}
PRICES = {"A": Decimal("10.00"), "B": Decimal("25.50")}
DAY = 24 * 3600

# (key, order_no, contract, status, created N seconds ago, paid N seconds after creation, items, logistics, what it is for)
# order_no values are fixed so any piece of evidence can name its order.
ORDERS = [
    ("EXPIRED_UNPAID", "00004601-0000-4000-8000-000000000001", "C", "PENDING_PAYMENT", DAY + 300, None, [("A", 2)], None,
     "unpaid for 24h5m: the next scan must cancel it as SYSTEM and return product A stock by 2"),
    ("FRESH_UNPAID", "00004601-0000-4000-8000-000000000003", "C", "PENDING_PAYMENT", 60, None, [("A", 1)], None,
     "control: created a minute ago, must stay PENDING_PAYMENT through the whole demo window"),
    ("SHIPPED_LOGISTICS_IDLE", "00004601-0000-4000-8000-000000000004", "C", "SHIPPED", 7200, 3600, [("B", 1)], "idle",
     "paid and shipped, logistics status NULL: the simulator advances COLLECTED > IN_TRANSIT > OUT_FOR_DELIVERY > DELIVERED"),
    ("COMPLETED_FOR_AFTERSALE", "00004601-0000-4000-8000-000000000005", "C", "COMPLETED", 3 * DAY, 3600, [("B", 3)], "delivered",
     "paid, delivered, completed: after-sale applications can target its item (no application exists yet)"),
    ("LEGACY_B_PLACED", "00004601-0000-4000-8000-000000000006", "B", "PLACED", 3 * DAY, None, [("A", 1)], None,
     "history order from before V9 (contract B), 3 days old: must NOT be cancelled by the 24h rule"),
    ("PAID_WAIT_SHIP", "00004601-0000-4000-8000-000000000007", "C", "PAID", 7200, 3600, [("B", 1)], None,
     "paid, not shipped: merchant confirm/ship flows start here"),
    ("PAYMENT_EVENT_PENDING", "00004601-0000-4000-8000-000000000008", "C", "PENDING_PAYMENT", 600, None, [("A", 1)], "event",
     "PROCESSING attempt with a stored SUCCESS event not yet applied: the replay job must make it PAID (restart-safe inbox)"),
]


def sql_literal(value: str) -> str:
    return "'" + value.replace("\\", "\\\\").replace("'", "''") + "'"


def dataset_sql(password_hash: str) -> tuple[str, dict]:
    """Return (SQL, expectations). password_hash is the only run-specific input."""
    out: list[str] = []
    out += ["SET NAMES utf8mb4;", "SET @now = NOW(6);"]
    out.append("INSERT INTO customer (username, password_hash, phone, location, registered_at) VALUES "
               f"('c046v1_buyer1', {sql_literal(password_hash)}, '13800004601', NULL, @now), "
               f"('c046v1_buyer2', {sql_literal(password_hash)}, '13800004602', NULL, @now);")
    out += ["SET @b1 = (SELECT id FROM customer WHERE username = 'c046v1_buyer1');",
            "SET @b2 = (SELECT id FROM customer WHERE username = 'c046v1_buyer2');"]
    out += ["INSERT INTO category (name, parent_id) VALUES ('C046v1 分类', NULL);", "SET @cat1 = LAST_INSERT_ID();",
            "INSERT INTO category (name, parent_id) VALUES ('C046v1 子类', @cat1);", "SET @cat2 = LAST_INSERT_ID();"]
    # stock = baseline minus everything still held by a live order (a cancelled order would hand it back)
    held = {"A": 0, "B": 0}
    for _, _, _, status, _, _, items, _, _ in ORDERS:
        if status != "CANCELLED":
            for product, quantity in items:
                held[product] += quantity
    for product, name in (("A", "C046v1 商品A"), ("B", "C046v1 商品B")):
        out.append("INSERT INTO product (name, description, price, stock, category2_id, selling_mode, status, published_at) VALUES "
                   f"({sql_literal(name)}, {sql_literal('演示商品' + product)}, {PRICES[product]}, "
                   f"'{BASELINE_STOCK[product] - held[product]}', @cat2, 'FIXED_PRICE', 'ONLINE', @now);")
        out.append(f"SET @p{product} = LAST_INSERT_ID();")
    # buyer1 has two addresses (one default), buyer2 none -> the "please choose a delivery address" case
    out.append("INSERT INTO customer_address (customer_id, recipient, phone, region, detail, is_default, created_at, updated_at) VALUES "
               "(@b1, '演示收货人甲', '13800004601', '浙江省杭州市', 'C046演示地址1号', 1, @now, @now), "
               "(@b1, '演示收货人乙', '13800004611', NULL, 'C046演示地址2号', 0, @now, @now);")
    expectations = {}
    for index, (key, order_no, contract, status, age, paid_after, items, extra, purpose) in enumerate(ORDERS, start=1):
        total = sum(PRICES[p] * q for p, q in items)
        created = f"DATE_SUB(@now, INTERVAL {age} SECOND)"
        delivery = ("'演示收货人甲', '13800004601', '浙江省杭州市', 'C046演示地址1号'" if contract == "C" else "NULL, NULL, NULL, NULL")
        initial = "PENDING_PAYMENT" if paid_after is not None or extra in ("event",) else status
        out.append("INSERT INTO shop_order (order_no, customer_id, status, total_amount, created_at, contract_version, "
                   "delivery_recipient, delivery_phone, delivery_region, delivery_detail) VALUES "
                   f"('{order_no}', @b1, '{initial}', '{total:.2f}', {created}, '{contract}', {delivery});")
        out.append(f"SET @o{index} = LAST_INSERT_ID();")
        for product, quantity in items:
            line = PRICES[product] * quantity
            out.append("INSERT INTO order_item (order_id, product_id, product_name_snapshot, unit_price_snapshot, "
                       "quantity_snapshot, line_amount_snapshot) VALUES "
                       f"(@o{index}, @p{product}, (SELECT name FROM product WHERE id = @p{product}), {PRICES[product]}, "
                       f"'{quantity}', '{line:.2f}');")
        request_key = f"00004601-0000-4000-9000-{index:012d}"
        if paid_after is not None:
            # same order of writes as the application: attempt -> bind -> succeed -> success row -> order PAID
            paid = f"DATE_SUB(@now, INTERVAL {age - paid_after} SECOND)"
            attempt_at = f"DATE_SUB(@now, INTERVAL {age - paid_after + 60} SECOND)"
            out += [
                "INSERT INTO payment_attempt (order_id, method, status, request_key, request_hash, created_at) VALUES "
                f"(@o{index}, 'ALIPAY', 'PROCESSING', '{request_key}', SHA2('ALIPAY', 256), {attempt_at});",
                f"SET @a{index} = LAST_INSERT_ID();",
                f"UPDATE shop_order SET active_payment_attempt_id = @a{index} WHERE id = @o{index};",
                f"UPDATE payment_attempt SET status = 'SUCCEEDED', provider_result = 'SUCCESS', provider_result_at = {paid}, "
                f"finished_at = {paid} WHERE id = @a{index};",
                f"INSERT INTO payment_success (order_id, attempt_id, method, amount, paid_at) VALUES "
                f"(@o{index}, @a{index}, 'ALIPAY', '{total:.2f}', {paid});",
                f"UPDATE shop_order SET status = '{status}', paid_at = {paid} WHERE id = @o{index};",
            ]
        if extra == "event":
            out += [
                "INSERT INTO payment_attempt (order_id, method, status, request_key, request_hash, created_at) VALUES "
                f"(@o{index}, 'ALIPAY', 'PROCESSING', '{request_key}', SHA2('ALIPAY', 256), DATE_SUB(@now, INTERVAL {age - 60} SECOND));",
                f"SET @a{index} = LAST_INSERT_ID();",
                f"UPDATE shop_order SET active_payment_attempt_id = @a{index} WHERE id = @o{index};",
                "INSERT INTO payment_provider_event (attempt_id, order_id, event_key, outcome, occurred_at) VALUES "
                f"(@a{index}, @o{index}, 'simulated-result', 'SUCCESS', DATE_SUB(@now, INTERVAL 30 SECOND));",
            ]
        if extra in ("idle", "delivered"):
            state = ("NULL, NULL" if extra == "idle" else "'DELIVERED', DATE_SUB(@now, INTERVAL 3600 SECOND)")
            out.append("INSERT INTO order_logistics (order_id, carrier_code, tracking_no, status, status_time, created_at, updated_at) VALUES "
                       f"(@o{index}, 'SF', 'SF-C046-{index:04d}', {state}, DATE_SUB(@now, INTERVAL 7200 SECOND), "
                       f"DATE_SUB(@now, INTERVAL 7200 SECOND));")
        expectations[key] = {"order_no": order_no, "contract": contract, "seeded_status": status, "purpose": purpose}
    return "\n".join(out) + "\n", expectations


class Database:
    def __init__(self, container: str, database: str):
        self.container, self.database = container, database

    def run(self, sql: str, database: str | None = None, check: bool = True) -> str:
        command = ["docker", "exec", "-i", self.container, "sh", "-c",
                   'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --default-character-set=utf8mb4 --batch -N'
                   + (f" {database}" if database else "")]
        result = subprocess.run(command, input=sql.encode("utf-8"), stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        text = result.stdout.decode("utf-8", errors="replace").replace("\r", "")
        if check and result.returncode:
            raise SystemExit(f"mysql failed ({result.returncode}): {text[-800:]}")
        return text.strip()

    def project(self) -> str:
        found = subprocess.run(["docker", "inspect", "-f", '{{ index .Config.Labels "com.docker.compose.project" }}', self.container],
                               capture_output=True, text=True)
        if found.returncode:
            raise SystemExit(f"container not found: {self.container}")
        return found.stdout.strip()


def guard(db: Database, confirm: str | None, need_confirm: bool):
    allowed = ALLOWED_DATABASE.match(db.database) or (db.database == "shop" and ALLOWED_PROJECT.match(db.project()))
    if not allowed:
        raise SystemExit(f"refused: database '{db.database}' (compose project '{db.project()}') is not an explicit test target; "
                         "see the safety rules at the top of this script")
    if need_confirm and confirm != db.database:
        raise SystemExit("refused: --confirm-reset must repeat the database name")
    offset = db.run("SELECT TIMESTAMPDIFF(HOUR, UTC_TIMESTAMP(), NOW());")
    if offset != "8":
        raise SystemExit(f"refused: database clock is UTC{offset:+}h, business time must be Asia/Shanghai (UTC+8)")


def reset_seed(args) -> dict:
    password = os.environ.get(args.customer_password_env)
    if not password:
        raise SystemExit(f"set the customer password in the environment variable {args.customer_password_env}")
    import bcrypt  # only needed here; BCrypt matches Spring's BCryptPasswordEncoder ($2b$ is accepted)
    password_hash = bcrypt.hashpw(password.encode(), bcrypt.gensalt(10)).decode()
    db = Database(args.container, args.database)
    guard(db, args.confirm_reset, True)
    open_connections = db.run(f"SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE DB = '{db.database}' AND ID <> CONNECTION_ID();")
    if open_connections != "0":
        raise SystemExit(f"refused: {open_connections} other connection(s) are open on {db.database}; stop the backend first")
    schema_text = SCHEMA.read_text(encoding="utf-8")
    db.run(f"DROP DATABASE IF EXISTS `{db.database}`; CREATE DATABASE `{db.database}` CHARACTER SET utf8mb4;")
    db.run(schema_text, database=db.database)
    sql, expectations = dataset_sql(password_hash)
    db.run(sql, database=db.database)
    template, _ = dataset_sql("<hash>")
    manifest = {
        "dataset_id": DATASET_ID, "database": db.database, "container": db.container, "compose_project": db.project(),
        "seeded_at": datetime.now().astimezone().isoformat(),
        "seed_sql_sha256": hashlib.sha256(template.encode("utf-8")).hexdigest(),
        "schema_sha256": hashlib.sha256(schema_text.encode("utf-8")).hexdigest(),
        "accounts": {"customers": ["c046v1_buyer1 (2 addresses, one default)", "c046v1_buyer2 (no address)"],
                     "password": f"from environment variable {args.customer_password_env}; never stored in the repository",
                     "merchant": "created by the backend at startup from ADMIN_INITIAL_PASSWORD"},
        "products": {"A": "C046v1 商品A 10.00", "B": "C046v1 商品B 25.50"},
        "baseline_stock": BASELINE_STOCK, "orders": expectations,
        "not_in_dataset": "card numbers or any payment credentials (the simulator never collects them)",
    }
    if args.manifest:
        Path(args.manifest).write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({"dataset_id": DATASET_ID, "seed_sql_sha256": manifest["seed_sql_sha256"], "orders": len(ORDERS)}))
    return manifest


def add_boundary_order(args) -> str:
    """An unpaid order that reaches exactly 24h in N seconds, created now relative to the DB clock."""
    db = Database(args.container, args.database)
    guard(db, None, False)
    seconds = int(args.due_in_seconds)
    if not 1 <= seconds <= 3600:
        raise SystemExit("--due-in-seconds must be 1..3600")
    order_no = args.order_no
    db.run(f"""
SET @now = NOW(6);
SET @b1 = (SELECT id FROM customer WHERE username = 'c046v1_buyer1');
SET @pb = (SELECT id FROM product WHERE name = 'C046v1 商品B');
UPDATE product SET stock = CAST(CAST(stock AS DECIMAL(65,0)) - 1 AS CHAR) WHERE id = @pb;
INSERT INTO shop_order (order_no, customer_id, status, total_amount, created_at, contract_version,
    delivery_recipient, delivery_phone, delivery_region, delivery_detail)
VALUES ('{order_no}', @b1, 'PENDING_PAYMENT', '25.50', DATE_SUB(DATE_ADD(@now, INTERVAL {seconds} SECOND), INTERVAL 86400 SECOND),
    'C', '演示收货人甲', '13800004601', '浙江省杭州市', 'C046演示地址1号');
INSERT INTO order_item (order_id, product_id, product_name_snapshot, unit_price_snapshot, quantity_snapshot, line_amount_snapshot)
VALUES (LAST_INSERT_ID(), @pb, 'C046v1 商品B', 25.50, '1', '25.50');
""", database=db.database)
    return order_no


def status(args) -> dict:
    db = Database(args.container, args.database)
    rows = db.run("""
SELECT o.order_no, o.contract_version, o.status, IFNULL(o.cancelled_by,''), IFNULL(o.cancelled_at,''), IFNULL(o.paid_at,''),
       IFNULL(l.status,''), IFNULL(l.status_time,''), IFNULL((SELECT outcome FROM payment_provider_event e WHERE e.order_id = o.id LIMIT 1),''),
       IFNULL((SELECT processed_at IS NOT NULL FROM payment_provider_event e WHERE e.order_id = o.id LIMIT 1),'')
FROM shop_order o LEFT JOIN order_logistics l ON l.order_id = o.id
WHERE o.order_no LIKE '00004601-%' ORDER BY o.order_no;""", database=db.database)
    keys = ("order_no", "contract", "status", "cancelled_by", "cancelled_at", "paid_at", "logistics", "logistics_at", "event", "event_processed")
    orders = {line.split("\t")[0]: dict(zip(keys, line.split("\t"))) for line in rows.splitlines() if line}
    stock = db.run("SELECT name, stock FROM product WHERE name LIKE 'C046v1 %' ORDER BY name;", database=db.database)
    return {"orders": orders, "stock": dict(line.split("\t") for line in stock.splitlines() if line)}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    for name in ("reset-seed", "add-boundary-order", "status"):
        p = sub.add_parser(name)
        p.add_argument("--container", required=True)
        p.add_argument("--database", required=True)
        if name == "reset-seed":
            p.add_argument("--confirm-reset", required=True)
            p.add_argument("--customer-password-env", required=True)
            p.add_argument("--manifest")
        if name == "add-boundary-order":
            p.add_argument("--due-in-seconds", required=True)
            p.add_argument("--order-no", default="00004601-0000-4000-8000-000000000002")
    args = parser.parse_args()
    if args.command == "reset-seed":
        reset_seed(args)
    elif args.command == "add-boundary-order":
        print(add_boundary_order(args))
    else:
        print(json.dumps(status(args), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    sys.exit(main())
