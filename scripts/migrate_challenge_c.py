"""Backup-first upgrade of an explicitly selected Docker MySQL database to the challenge-C schema (V9).

Stop application writes first (the tool refuses while other connections are open, unless told otherwise). The
container must expose MYSQL_ROOT_PASSWORD to its mysql client (the stock mysql image does).

Order of work, nothing is changed before step 4:
  1. classify the database (an unrecognised or partial layout is refused);
  2. count the connections other than this one and the data that must survive (per-table row count + SHA-256);
  3. write a non-empty backup (private data: it defaults to the ignored .work/) and prove it restorable by
     loading it into a scratch database and comparing the digests, then drop the scratch database;
  4. apply the versions the phase needs (V9 only for a challenge-B database; older phases run their own B
     versions first); DDL commits implicitly, so a failure is never rolled back automatically;
  5. re-count: every pre-existing row must be byte-identical, every historical order must be contract B, none
     may have become PENDING_PAYMENT/PAID/paid, and the schema must be the challenge-C layout.

  legacy / iteration2 / auction / challenge_b -> (their B versions) + V9
  challenge_c (already upgraded)               -> V9 again (repeatable; changes nothing)

Historical orders stay what they were: contract version B, status unchanged, no delivery address, no payment
time. The 24-hour unpaid expiry never applies to them. A CSV of the historical orders that are not finished
(PLACED/CONFIRMED/PREPARED/SHIPPED) is written next to the backup so the project manager can decide, per order,
how to settle them; this tool never changes them.

  python scripts/migrate_challenge_c.py --container <name> --database <db> [--check-only]
"""
from __future__ import annotations

import argparse
import csv
from datetime import datetime
import hashlib
import json
from pathlib import Path
import subprocess
import uuid

from migrate_iteration2 import AUCTION_COLUMNS, DockerMySQL, ITERATION2_COLUMNS, MIGRATIONS, ROOT
from migrate_challenge_b import (ALL_TABLES, CHALLENGE_B_COLUMNS, ChallengeBUpgrade, FILES as B_FILES, PLAN as B_PLAN,
                                 UpgradeFailed)

FILES = dict(B_FILES, V9="V9__challenge_c_order_payment_address_aftersale.sql")
PLAN = {phase: steps + ["V9"] for phase, steps in B_PLAN.items()}
PLAN["challenge_b"] = PLAN["challenge_c"] = PLAN["challenge_c_partial"] = ["V9"]   # V7/V8 are already in place
C_TABLES = ALL_TABLES | {"customer_address", "payment_attempt", "payment_provider_event", "payment_success",
                         "refund_record", "logistics_carrier", "order_logistics", "after_sale_application",
                         "after_sale_attachment"}
C_COLUMNS = {
    "shop_order": {"contract_version", "paid_at", "active_payment_attempt_id", "delivery_recipient", "delivery_phone",
                   "delivery_region", "delivery_detail"},
    "checkout_confirmation": {"consumed_at", "consumed_order_id"},
}
# V9 adds columns to these tables, so the "must survive" digest names the columns that already existed.
DIGEST_COLUMNS = {
    "shop_order": "id,order_no,customer_id,status,total_amount,created_at,cancelled_by,cancelled_at,cancel_reason,version",
    "checkout_confirmation": "id,token,customer_id,total_amount,digest,created_at",
}
UNFINISHED = ("PLACED", "CONFIRMED", "PREPARED", "SHIPPED")


class ChallengeCUpgrade(ChallengeBUpgrade):
    def classify_c(self):
        tables = self.tables()
        b_layout = self.has(ITERATION2_COLUMNS) and self.has(AUCTION_COLUMNS) and self.has(CHALLENGE_B_COLUMNS)
        if tables == C_TABLES and b_layout and self.has(C_COLUMNS):
            return "challenge_c"
        if ALL_TABLES < tables <= C_TABLES and b_layout:
            return "challenge_c_partial"    # an interrupted V9: repeatable, a re-run finishes it
        if tables <= ALL_TABLES:
            return self.classify()          # legacy / iteration2 / auction / challenge_b, or refusal
        raise RuntimeError("Unrecognised or partial schema (tables: %s); inspect it and restore a verified backup "
                           "into a scratch database instead of forcing a migration" % ", ".join(sorted(tables)))

    def other_connections(self):
        """Connections of other client sessions (the application pool shows up here as Sleep)."""
        return int(self.query("SELECT COUNT(*) FROM performance_schema.processlist WHERE id <> CONNECTION_ID() "
                              "AND user NOT IN ('system user', 'event_scheduler') AND command <> 'Daemon' AND db = DATABASE()"))

    def digests(self, tables):
        out = {}
        for table in sorted(tables):
            columns = DIGEST_COLUMNS.get(table, "*")
            data = self.query(f"SELECT {columns} FROM `{table}` ORDER BY 1")
            out[table] = {"rows": int(self.query(f"SELECT COUNT(*) FROM `{table}`")),
                          "sha256": hashlib.sha256(data.encode("utf-8")).hexdigest()}
        return out

    def order_profile(self):
        """Counts that describe the historical orders; used before and after to prove nothing was reclassified."""
        if "shop_order" not in self.tables():
            return {}
        by_status = dict(line.split("\t") for line in self.query(
            "SELECT status, COUNT(*) FROM shop_order GROUP BY status ORDER BY status").splitlines() if line)
        return {"by_status": by_status, "total": int(self.query("SELECT COUNT(*) FROM shop_order"))}

    def restore_check(self, backup: Path, expected):
        """Load the backup into a scratch database and compare it with the digests taken before the upgrade."""
        scratch = f"{self.database}_restorecheck_{uuid.uuid4().hex[:8]}"
        self.sql(f"CREATE DATABASE `{scratch}` CHARACTER SET utf8mb4")
        try:
            target = DockerMySQL(self.container, scratch)
            target.client(payload=backup.read_bytes())
            restored = ChallengeCUpgrade(self.container, scratch).digests(expected)
            return restored == expected, scratch
        finally:
            self.sql(f"DROP DATABASE IF EXISTS `{scratch}`")

    def export_unfinished_b_orders(self, backup_dir: Path, stamp: str):
        """Historical orders that are not finished (they stay B and are never touched): one CSV for the manager."""
        if "shop_order" not in self.tables() or "contract_version" not in self.columns_of("shop_order"):
            statuses = ",".join(f"'{s}'" for s in UNFINISHED)
            where = f"status IN ({statuses})"
        else:
            statuses = ",".join(f"'{s}'" for s in UNFINISHED)
            where = f"contract_version='B' AND status IN ({statuses})"
        rows = self.query(f"SELECT id,order_no,customer_id,status,total_amount,created_at FROM shop_order WHERE {where} ORDER BY id")
        path = backup_dir / f"{self.database}-{stamp}-unfinished-B-orders.csv"
        lines = [line.split("\t") for line in rows.splitlines() if line]
        with path.open("x", newline="", encoding="utf-8-sig") as stream:
            writer = csv.writer(stream)
            writer.writerow(["order_id", "order_no", "customer_id", "status", "total_amount", "created_at"])
            writer.writerows(lines)
        return str(path), len(lines)

    def upgrade_to_challenge_c(self, backup_dir: Path, allow_open_connections=False, skip_restore_check=False):
        phase = self.classify_c()
        others = self.other_connections()
        if others and not allow_open_connections:
            raise RuntimeError(f"{others} other connection(s) are open; stop the application (all writes) before the "
                               "upgrade, or pass --allow-open-connections if you know they are idle")
        if phase == "legacy" and self.query("SELECT COUNT(*) FROM purchase_intent WHERE status='IN_TRANSACTION'") != "0":
            raise RuntimeError("Finish all in-progress trades and stop application writes before upgrading")
        before_tables = self.tables()
        before = self.digests(before_tables)
        profile_before = self.order_profile()
        backup_dir = backup_dir.resolve()
        backup_dir.mkdir(parents=True, exist_ok=True)
        stamp = f"{datetime.now():%Y%m%d-%H%M%S}-{uuid.uuid4().hex[:8]}"
        backup = backup_dir / f"{self.database}-{stamp}.sql"
        data = self.dump()
        if not data:
            raise RuntimeError("Backup was empty; no migration executed")
        with backup.open("xb") as stream:
            stream.write(data)
        result = {"database": self.database, "mysql_version": self.query("SELECT VERSION()"), "phase_before": phase,
                  "plan": PLAN[phase], "open_connections_ignored": others if allow_open_connections else 0,
                  "backup": str(backup), "backup_bytes": len(data), "backup_sha256": hashlib.sha256(data).hexdigest(),
                  "order_profile_before": profile_before, "applied": [], "v8_counts": None}
        if phase in ("challenge_b", "challenge_c", "challenge_c_partial"):
            result["unfinished_b_orders_csv"], result["unfinished_b_orders"] = self.export_unfinished_b_orders(backup_dir, stamp)
        if not skip_restore_check:
            ok, scratch = self.restore_check(backup, before)
            result["restore_check"] = {"scratch_database_dropped": scratch, "digests_equal": ok}
            if not ok:
                raise UpgradeFailed(dict(result, error="The backup does not restore to the same data; nothing was changed. "
                                                       "Do not proceed until the backup is understood."))
        for version in PLAN[phase]:
            try:
                out = self.sql((MIGRATIONS / FILES[version]).read_text(encoding="utf-8"))
            except RuntimeError as error:
                result["failed_at"] = version
                result["error"] = str(error).strip()[-600:]
                result["recovery"] = (f"Stop writes, keep {backup}, restore it into a scratch database to compare, "
                                      "fix the reported data and re-run. DDL already applied is not rolled back; V9 is "
                                      "repeatable, so a re-run after the cause is removed finishes the upgrade.")
                raise UpgradeFailed(result) from error
            result["applied"].append(version)
            if version == "V8":
                counts = out.stdout.decode("utf-8", errors="replace").split()
                if len(counts) == 4:
                    result["v8_counts"] = dict(zip(("closed_intents", "closed_attempts", "unfrozen_products", "paused_products"),
                                                   map(int, counts)))
        problems = []
        if self.classify_c() != "challenge_c":
            problems.append("post-upgrade schema is not the challenge-C layout")
        if "shop_order" in before_tables:
            after = self.digests(before_tables)
            if after != before:
                problems.append("data that existed before the upgrade changed: "
                                + ", ".join(t for t in before if after.get(t) != before[t]))
            profile_after = self.order_profile()
            result["order_profile_after"] = profile_after
            if profile_after != profile_before:
                problems.append("order counts per status changed")
            wrong = self.query("SELECT COUNT(*) FROM shop_order WHERE contract_version <> 'B' OR paid_at IS NOT NULL "
                               "OR status IN ('PENDING_PAYMENT','PAID') OR delivery_detail IS NOT NULL"
                               if phase != "challenge_c" else "SELECT 0")
            if wrong != "0":
                problems.append(f"{wrong} historical order(s) are not plain contract-B orders")
            result["historical_orders_contract_b"] = (
                int(self.query("SELECT COUNT(*) FROM shop_order WHERE contract_version='B'")) if phase != "challenge_c" else None)
        if problems:
            raise UpgradeFailed(dict(result, error="; ".join(problems) + "; keep the backup and inspect"))
        result["phase_after"] = "challenge_c"
        return result

    def check_only(self):
        phase = self.classify_c()
        return {"database": self.database, "mysql_version": self.query("SELECT VERSION()"), "phase": phase,
                "plan": PLAN[phase], "open_connections": self.other_connections(),
                "order_profile": self.order_profile(), "changes_made": False}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--container", required=True)
    parser.add_argument("--database", required=True)
    parser.add_argument("--backup-dir", type=Path, default=ROOT / ".work/db-backups")
    parser.add_argument("--check-only", action="store_true", help="classify and report; change nothing")
    parser.add_argument("--allow-open-connections", action="store_true")
    parser.add_argument("--skip-restore-check", action="store_true")
    args = parser.parse_args()
    upgrade = ChallengeCUpgrade(args.container, args.database)
    try:
        if args.check_only:
            print(json.dumps(upgrade.check_only(), ensure_ascii=False, indent=2))
        else:
            print(json.dumps(upgrade.upgrade_to_challenge_c(args.backup_dir, args.allow_open_connections,
                                                            args.skip_restore_check), ensure_ascii=False, indent=2))
    except UpgradeFailed as error:
        print(json.dumps(error.result, ensure_ascii=False, indent=2))
        parser.exit(1, "Upgrade stopped; see the JSON above. The backup was kept.\n")
    except (RuntimeError, ValueError, subprocess.TimeoutExpired) as error:
        parser.exit(1, f"Upgrade refused: {error}\n")


if __name__ == "__main__":
    main()
