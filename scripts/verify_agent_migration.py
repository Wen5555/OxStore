"""Proof for scripts/migrate_agent.py: upgrade a real challenge-C database (MySQL 8.0.46 in a throw-away container) to the
Agent+ schema and check what the upgrade promises. Needs Docker and the mysql:8.0.46 image; touches nothing else.

  python scripts/verify_agent_migration.py [--c-ref 8ad0137] [--keep]

The challenge-C baseline is read with `git show` from a pinned commit (default: the last commit before V10).
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import uuid

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "scripts" / "migrate_agent.py"
IMAGE = "mysql:8.0.46"
PASSWORD = "verify-only-" + uuid.uuid4().hex[:12]

SEED = """
INSERT INTO seller(id,username,password_hash) VALUES (1,'seller','x');
INSERT INTO category(id,name,parent_id) VALUES (1,'一级',NULL),(2,'二级',1);
INSERT INTO product(id,name,description,price,stock,category2_id,selling_mode,status,freeze_source,offline_reason,
                    published_at,status_updated_at,sold_at) VALUES
 (1,'在售','说明',19.99,'5',2,'FIXED_PRICE','ONLINE',NULL,NULL,'2026-10-01 10:00:00.000000','2026-10-05 11:00:00.123456',NULL),
 (2,'下架','说明',5.00,'0',2,'FIXED_PRICE','OFFLINE',NULL,'AUTO_ZERO','2026-10-03 10:00:00.000000','2026-10-04 09:00:00.000000',NULL),
 (3,'拍卖','说明',100.00,'1',2,'AUCTION','ONLINE',NULL,NULL,'2026-10-06 10:00:00.000000','2026-10-06 10:00:00.000000',NULL),
 (12345678901,'大编号','说明',1.00,'123456789012345678901234567890',2,'FIXED_PRICE','ONLINE',NULL,NULL,'2026-10-07 10:00:00.000000',NULL,NULL);
INSERT INTO customer(id,username,password_hash,phone,location,registered_at) VALUES (1,'buyer','x','13800000001','杭州','2026-10-01 08:00:00.000000');
INSERT INTO shop_order(id,order_no,customer_id,status,total_amount,created_at,contract_version) VALUES
 (1,'11111111-1111-4111-8111-111111111111',1,'PLACED','19.99','2026-10-10 10:00:00.000000','B'),
 (2,'22222222-2222-4222-8222-222222222222',1,'COMPLETED','5.00','2026-10-11 10:00:00.000000','B');
INSERT INTO shop_order(id,order_no,customer_id,status,total_amount,created_at,contract_version,
                       delivery_recipient,delivery_phone,delivery_region,delivery_detail) VALUES
 (3,'33333333-3333-4333-8333-333333333333',1,'PENDING_PAYMENT','19.99','2026-12-01 10:00:00.000000','C',
  '张三','13800000001','浙江省杭州市','文三路1号');
"""


def sh(*args, stdin=None, check=True):
    done = subprocess.run(args, input=stdin, capture_output=True)
    if check and done.returncode:
        raise RuntimeError(f"{' '.join(args[:4])} failed: {done.stderr.decode('utf-8', errors='replace')[-800:]}")
    return done


class Run:
    def __init__(self):
        self.results = []

    def check(self, name, ok, detail: object = ""):
        self.results.append(bool(ok))
        print(("PASS " if ok else "FAIL ") + name + (f"  [{detail}]" if detail and not ok else ""))


def mysql(container, database, sql, check=True):
    cmd = 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --default-character-set=utf8mb4 --batch --skip-column-names ' + (database or "")
    done = sh("docker", "exec", "-i", container, "sh", "-c", cmd, stdin=("SET NAMES utf8mb4;\n" + sql).encode("utf-8"), check=check)
    return done.stdout.decode("utf-8").replace("\r\n", "\n").strip()


def tool(container, database, *extra, backup_dir):
    done = sh(sys.executable, str(SCRIPT), "--container", container, "--database", database,
              "--backup-dir", str(backup_dir), *extra, check=False)
    out = done.stdout.decode("utf-8", errors="replace")
    try:
        data = json.loads(out)
    except ValueError:
        data = {}
    return done.returncode, data, done.stderr.decode("utf-8", errors="replace")


# Accounts as they can exist before V14: id, username, phone. The expected owner of each number follows MobilePhones.
PHONE_SEED = """
INSERT INTO customer(id,username,password_hash,phone,registered_at) VALUES
 (2,'alone','x','13800000002',NOW(6)),
 (3,'dup-spaced','x','138 0000-0003',NOW(6)),
 (4,'dup-prefixed','x','+8613800000003',NOW(6)),
 (5,'landline','x','0571-88888888',NOW(6)),
 (6,'13800000006','x','13800000007',NOW(6)),
 (7,'holder','x','13800000008',NOW(6)),
 (8,'13800000008','x','none',NOW(6)),
 (9,'tabbed','x','86\\t13800000009',NOW(6)),
 (10,'not-mobile','x','12800000000',NOW(6)),
 (11,'13800000011','x','008613800000011',NOW(6));
"""
ASSIGNED = ("SELECT GROUP_CONCAT(CONCAT(id,':',phone_normalized) ORDER BY id) FROM customer "
            "WHERE phone_normalized IS NOT NULL")
CONFLICTS = ("SELECT GROUP_CONCAT(CONCAT(phone_normalized,':',customer_id,':',reason) "
             "ORDER BY phone_normalized,customer_id) FROM customer_phone_conflict")
EXPECTED_ASSIGNED = "1:13800000001,2:13800000002,6:13800000007,9:13800000009,11:13800000011"
EXPECTED_CONFLICTS = ("13800000003:3:DUPLICATE_PHONE,13800000003:4:DUPLICATE_PHONE,13800000006:6:USERNAME_TAKEN,"
                      "13800000008:7:USERNAME_TAKEN,13800000008:8:USERNAME_TAKEN")


def phone_identity_checks(run, container, load_baseline, backups):
    load_baseline("phones")
    mysql(container, "phones", PHONE_SEED)
    before = mysql(container, "phones", "SELECT id,username,phone FROM customer ORDER BY id")
    code, data, err = tool(container, "phones", "--through", "V13", backup_dir=backups)
    run.check("phones: upgrade through V13 first", code == 0 and data.get("phase_after") == "agent_cart", err or data)
    # an interrupted V14: the column exists, the tables do not
    mysql(container, "phones", "ALTER TABLE customer ADD COLUMN phone_normalized VARCHAR(11) NULL, "
                               "ADD UNIQUE KEY uk_customer_phone_normalized (phone_normalized)")
    code, data, err = tool(container, "phones", backup_dir=backups)
    run.check("phones: an interrupted V14 is finished by running again and equals a fresh install",
              code == 0 and data.get("applied") == ["V14", "V15"] and data.get("schema_equals_fresh_install") is True,
              err or data.get("error") or data)
    run.check("phones: the result reports counts, not numbers", data.get("phone_identity") == {
        "unresolved_conflict_numbers": 3, "accounts_in_conflict": 5, "accounts_with_assigned_number": 5}
        and "13800000003" not in json.dumps(data), data.get("phone_identity"))
    run.check("phones: only unquestioned numbers are assigned", mysql(container, "phones", ASSIGNED) == EXPECTED_ASSIGNED,
              mysql(container, "phones", ASSIGNED))
    run.check("phones: every side of each conflict is listed", mysql(container, "phones", CONFLICTS) == EXPECTED_CONFLICTS,
              mysql(container, "phones", CONFLICTS))
    run.check("phones: no existing account value changed",
              mysql(container, "phones", "SELECT id,username,phone FROM customer ORDER BY id") == before)

    mysql(container, "phones", "UPDATE customer SET phone_normalized='13800000003' WHERE id=3;"
                               "UPDATE customer_phone_conflict SET resolved_at=NOW(6), resolution_note='checked' "
                               "WHERE phone_normalized='13800000003'")
    code, data, err = tool(container, "phones", backup_dir=backups)
    run.check("phones: repeating keeps a person's decision and adds nothing",
              code == 0 and mysql(container, "phones", CONFLICTS) == EXPECTED_CONFLICTS
              and mysql(container, "phones", "SELECT COUNT(*) FROM customer_phone_conflict WHERE resolved_at IS NULL") == "3"
              and mysql(container, "phones", "SELECT phone_normalized FROM customer WHERE id=3") == "13800000003",
              err or data.get("error") or mysql(container, "phones", CONFLICTS))
    duplicate = sh("docker", "exec", "-i", container, "sh", "-c",
                   'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot phones',
                   stdin=b"UPDATE customer SET phone_normalized='13800000003' WHERE id=4;", check=False)
    run.check("phones: the number unique key is live", duplicate.returncode != 0 and b"1062" in duplicate.stderr)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--c-ref", default="8ad0137")
    parser.add_argument("--keep", action="store_true", help="leave the container running for inspection")
    args = parser.parse_args()
    run = Run()
    container = "oxagmig-" + uuid.uuid4().hex[:8]
    backups = Path(tempfile.mkdtemp(prefix="oxagmig-"))
    sh("docker", "run", "-d", "--name", container, "-e", f"MYSQL_ROOT_PASSWORD={PASSWORD}", "-e", "TZ=Asia/Shanghai",
       IMAGE, "--character-set-server=utf8mb4")
    try:
        for _ in range(90):
            if sh("docker", "exec", container, "sh", "-c", 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -h127.0.0.1 -e "SELECT 1"',
                  check=False).returncode == 0:
                break
            time.sleep(2)
        else:
            raise RuntimeError("MySQL did not become ready")
        time.sleep(3)  # the entrypoint restarts the server once after initialisation

        baseline = sh("git", "show", f"{args.c_ref}:backend/src/main/resources/db/schema.sql").stdout
        mysql(container, None, "CREATE DATABASE shop CHARACTER SET utf8mb4")
        # The stock image's init script loads schema.sql with the client's default charset (latin1), which is how the
        # production database was created: its CHECK texts carry `_latin1'..'`. Load the baseline the same way.
        sh("docker", "exec", "-i", container, "sh", "-c", 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --default-character-set=latin1 shop',
           stdin=baseline)
        mysql(container, "shop", SEED)
        print(f"challenge-C database ready in {container} ({mysql(container, None, 'SELECT VERSION()')})")

        def load_baseline(database):
            mysql(container, None, f"CREATE DATABASE {database} CHARACTER SET utf8mb4")
            # The stock image's init script loads schema.sql with the client's default charset (latin1), which is how the
            # production database was created: its CHECK texts carry `_latin1'..'`. Load the baseline the same way.
            sh("docker", "exec", "-i", container, "sh", "-c",
               f'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --default-character-set=latin1 {database}', stdin=baseline)
            mysql(container, database, SEED)

        code, data, err = tool(container, "shop", "--check-only", backup_dir=backups)
        run.check("check-only: challenge_c, plan V10..V15 by default, nothing changed",
                  code == 0 and data.get("phase") == "challenge_c" and data.get("plan") == ["V10", "V11", "V12", "V13", "V14", "V15"]
                  and data.get("changes_made") is False and data.get("products") == 4, err or data)
        run.check("check-only changed nothing", mysql(container, "shop", "SHOW TABLES LIKE 'agent_%'") == "")

        # stage-1 style: stop at V12, the cart tables must not exist yet
        code, data, err = tool(container, "shop", "--through", "V12", backup_dir=backups)
        run.check("upgrade --through V12 applies V10, V11, V12 in order", code == 0 and data.get("applied") == ["V10", "V11", "V12"]
                  and data.get("phase_after") == "agent_v12", err or data.get("error") or data)
        run.check("backup is non-empty and was proven restorable", data.get("restore_check", {}).get("digests_equal") is True
                  and data.get("backup_bytes", 0) > 1000 and Path(data.get("backup", "x")).is_file(), data.get("restore_check"))
        run.check("a V12 stop does not claim equality with the (V15) schema.sql", data.get("schema_equals_fresh_install") is None)
        run.check("the stage-2 cart tables do not exist yet", mysql(container, "shop", "SHOW TABLES LIKE 'agent_cart%'") == "")
        run.check("orders keep their contract versions (B,B,C)", data.get("contract_profile_after") == {"B": "2", "C": "1"}
                  and data.get("contract_profile_before") == {"B": "2", "C": "1"}, data.get("contract_profile_after"))
        run.check("every product has a unique SKU/SPU, 4 products",
                  mysql(container, "shop", "SELECT COUNT(*), COUNT(DISTINCT sku), SUM(sku LIKE 'OX-%'), SUM(spu_code LIKE 'SPU-%') FROM product") == "4\t4\t4\t4",
                  mysql(container, "shop", "SELECT id, sku, spu_code FROM product ORDER BY id"))
        run.check("the 11-digit id gets a full SKU (no truncation)",
                  mysql(container, "shop", "SELECT sku FROM product WHERE id=12345678901") == "OX-12345678901")
        run.check("Agent tables exist and are empty",
                  mysql(container, "shop", "SELECT (SELECT COUNT(*) FROM agent_idempotency_record)+(SELECT COUNT(*) FROM agent_checkout_session)") == "0")
        run.check("historical order data untouched (status, totals)",
                  mysql(container, "shop", "SELECT id,status,total_amount,contract_version FROM shop_order ORDER BY id")
                  == "1\tPLACED\t19.99\tB\n2\tCOMPLETED\t5.00\tB\n3\tPENDING_PAYMENT\t19.99\tC")

        code, data, err = tool(container, "shop", "--through", "V12", "--check-only", backup_dir=backups)
        run.check("after a V12 stop: phase agent_v12, nothing left to do with --through V12",
                  code == 0 and data.get("phase") == "agent_v12" and data.get("plan") == [], err or data)
        code, data, err = tool(container, "shop", "--check-only", backup_dir=backups)
        run.check("by default the next steps are V13..V15", code == 0 and data.get("phase") == "agent_v12" and data.get("plan") == ["V13", "V14", "V15"], err or data)

        # stage 2: V13 on top
        code, data, err = tool(container, "shop", backup_dir=backups)
        run.check("upgrade to the latest applies only V13..V15", code == 0 and data.get("applied") == ["V13", "V14", "V15"]
                  and data.get("phase_after") == "agent_knowledge", err or data.get("error") or data)
        run.check("upgraded schema equals a fresh install", data.get("schema_equals_fresh_install") is True, data.get("schema_differences"))
        run.check("cart tables exist, are empty and have their six triggers",
                  mysql(container, "shop", "SELECT (SELECT COUNT(*) FROM agent_cart)+(SELECT COUNT(*) FROM agent_cart_item), "
                                           "(SELECT COUNT(DISTINCT trigger_name) FROM information_schema.triggers WHERE trigger_schema=DATABASE() "
                                           "AND trigger_name LIKE 'trg_agent_cart%')") == "0\t6")
        code, data, err = tool(container, "shop", "--check-only", backup_dir=backups)
        run.check("afterwards the database classifies as agent_knowledge", code == 0 and data.get("phase") == "agent_knowledge" and data.get("plan") == ["V15"], err or data)
        code, data, err = tool(container, "shop", backup_dir=backups)
        run.check("a second run is repeatable and changes nothing", code == 0 and data.get("phase_after") == "agent_knowledge"
                  and data.get("schema_equals_fresh_install") is True and data.get("products_after") == 4, err or data.get("error"))
        code, data, err = tool(container, "shop", "--through", "V12", backup_dir=backups)
        run.check("going back to --through V12 on a V13 database is refused", code != 0 and "never downgrades" in err, err[-200:])

        # a challenge-C database straight to the latest version
        load_baseline("direct")
        code, data, err = tool(container, "direct", backup_dir=backups)
        run.check("challenge C -> latest in one run applies V10..V15 and equals a fresh install",
                  code == 0 and data.get("applied") == ["V10", "V11", "V12", "V13", "V14", "V15"] and data.get("schema_equals_fresh_install") is True
                  and data.get("phase_after") == "agent_knowledge", err or data.get("error") or data)

        # Agent tables must really enforce their rules after an upgrade, not only exist.
        bad = sh("docker", "exec", "-i", container, "sh", "-c", 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot shop',
                 stdin=b"UPDATE product SET sku='OX-00000002' WHERE id=1;", check=False)
        run.check("the SKU unique key is live after the upgrade", bad.returncode != 0 and b"1062" in bad.stderr)
        cancelled = sh("docker", "exec", "-i", container, "sh", "-c", 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot shop',
                       stdin=(b"INSERT INTO agent_cart(public_id,merchant_id) VALUES ('cart_a','m');"
                              b"UPDATE agent_cart SET status='CANCELED', canceled_at=NOW(6) WHERE public_id='cart_a';"
                              b"UPDATE agent_cart SET expires_at=NOW(6) WHERE public_id='cart_a';"), check=False)
        run.check("a cancelled cart is frozen after the upgrade (trigger live)", cancelled.returncode != 0 and b"1644" in cancelled.stderr)

        def rejected(sql):
            result = sh("docker", "exec", "-i", container, "sh", "-c", 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot shop',
                        stdin=sql.encode("utf-8"), check=False)
            return result.returncode != 0 and b"3819" in result.stderr
        audit = "INSERT INTO agent_chat_audit_log(session_id,latency_ms,{}) VALUES ('s',1,{});"
        run.check("V15: a blocked question cannot be recorded as a model call",
                  rejected(audit.format("model_called,provider,guard_blocked", "1,'deepseek',1")))
        run.check("V15: only a sandbox row can carry an injected fault", rejected(audit.format("fault_injected", "'TIMEOUT'")))
        run.check("V15: an unknown policy category is refused", rejected(
            "INSERT INTO agent_merchant_knowledge(category,title,content) VALUES ('OTHER','t','c');"))
        mysql(container, "shop", "DROP TABLE agent_chat_audit_log")
        code, data, err = tool(container, "shop", backup_dir=backups)
        run.check("an interrupted V15 (one table missing) is finished by running again",
                  code == 0 and data.get("phase_before") == "agent_partial" and data.get("phase_after") == "agent_knowledge"
                  and data.get("schema_equals_fresh_install") is True, err or data.get("error") or data)

        phone_identity_checks(run, container, load_baseline, backups)

        mysql(container, None, "CREATE DATABASE odd CHARACTER SET utf8mb4; CREATE TABLE odd.t (a INT)")
        code, data, err = tool(container, "odd", backup_dir=backups)
        run.check("an unrecognised database is refused", code != 0 and "Unrecognised" in err or "older than" in err, err[-200:])
    finally:
        if not args.keep:
            sh("docker", "rm", "-f", container, check=False)
        print(f"backups in {backups}" if args.keep else "")
    failed = run.results.count(False)
    print(f"\n{len(run.results) - failed}/{len(run.results)} checks passed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
