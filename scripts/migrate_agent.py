"""Backup-first upgrade of an explicitly selected Docker MySQL database from the challenge-C schema to the Agent+
schema (V10 product catalog, V11 idempotency receipts + checkout sessions, V12 Agent order contract A, V13 ACP carts,
V14 one account per mobile number + login codes, V15 merchant knowledge + chat audit).

Stage 2 (carts) stays behind the stage-1 gate: pass --through V12 to stop there. The default goes to the latest version.

Stop application writes first (the tool refuses while other connections are open, unless told otherwise). The
container must expose MYSQL_ROOT_PASSWORD to its mysql client (the stock mysql image does). Nothing is changed
before step 4:

  1. classify the database (an unrecognised or partial layout is refused; a database older than challenge C must be
     upgraded with migrate_challenge_c.py first);
  2. count the data that must survive (per-table row count + SHA-256 over the columns that exist today);
  3. write a non-empty backup and prove it restorable (load it into a scratch database, compare the digests, drop it);
  4. apply V10 -> V11 -> V12 -> V13 -> V14 -> V15 up to --through (each script is repeatable; DDL commits implicitly, so a failure is never rolled back
     automatically - restore the backup);
  5. verify: every pre-existing row is byte-identical on its old columns, orders keep their contract version and
     status, every product got a unique SKU/SPU, the Agent tables are empty, and (when going to the latest version)
     the upgraded schema has exactly the same columns, indexes, constraints and triggers as a database built from
     schema.sql.

  challenge_c (or a repeated / interrupted run) -> V10, V11, V12 [, V13, V14, V15]     agent_v12 -> V13 [, V14, V15]
  agent_cart -> V14 [, V15]     agent_phone -> V15

V14 assigns a mobile number to an account only when nothing is in question; numbers carried by several accounts, or taken
as another account's username, are listed in customer_phone_conflict for a person to resolve (the result reports counts,
never the numbers). The backend of the same release needs V14: upgrade the database before starting it.

  python scripts/migrate_agent.py --container <name> --database <db> [--through V12|V13|V14|V15] [--check-only]
"""
from __future__ import annotations

import argparse
from datetime import datetime
import hashlib
import json
from pathlib import Path
import re
import subprocess
import uuid

from migrate_iteration2 import DockerMySQL, MIGRATIONS, ROOT
from migrate_challenge_b import UpgradeFailed
from migrate_challenge_c import C_COLUMNS, C_TABLES, ChallengeCUpgrade

FILES = {"V10": "V10__agent_product_catalog.sql", "V11": "V11__agent_idempotency_checkout.sql",
         "V12": "V12__agent_order_contract_a.sql", "V13": "V13__agent_cart.sql", "V14": "V14__agent_phone_identity.sql",
         "V15": "V15__agent_knowledge_audit.sql"}
ORDER = ["V10", "V11", "V12", "V13", "V14", "V15"]
LATEST = ORDER[-1]
V12_TABLES = C_TABLES | {"agent_idempotency_record", "agent_checkout_session"}
CART_TABLES = {"agent_cart", "agent_cart_item"}
PHONE_TABLES = {"phone_identity_lock", "customer_phone_conflict", "phone_verification_code"}
KNOWLEDGE_TABLES = {"agent_merchant_knowledge", "agent_chat_audit_log"}
AGENT_TABLES = V12_TABLES | CART_TABLES | PHONE_TABLES | KNOWLEDGE_TABLES
PHASE_OF = {"V12": "agent_v12", "V13": "agent_cart", "V14": "agent_phone", "V15": "agent_knowledge"}   # the phase a database is in once it is complete up to that version
V10_COLUMNS = {"sku", "spu_code", "attributes_json", "requires_customization", "updated_at"}
CHARSET_INTRODUCER = re.compile(r"_(?:latin1|utf8mb4|utf8mb3|utf8)(?=\\*')")
SCHEMA_SQL = next(p for p in (ROOT / "backend/src/main/resources/db/schema.sql", ROOT / "database/schema.sql") if p.is_file())

# What a schema "is": names and shapes, not data. Column order is ignored (ALTER appends, CREATE places in place).
SIGNATURES = {
    "columns": "SELECT table_name, column_name, column_type, is_nullable, IFNULL(column_default,'<null>'), extra "
               "FROM information_schema.columns WHERE table_schema=DATABASE() ORDER BY 1,2",
    "indexes": "SELECT table_name, index_name, GROUP_CONCAT(CONCAT(seq_in_index,':',column_name) ORDER BY seq_in_index), "
               "non_unique FROM information_schema.statistics WHERE table_schema=DATABASE() "
               "GROUP BY table_name, index_name, non_unique ORDER BY 1,2",
    "checks": "SELECT tc.table_name, tc.constraint_name, cc.check_clause FROM information_schema.table_constraints tc "
              "JOIN information_schema.check_constraints cc ON cc.constraint_schema=tc.constraint_schema "
              "AND cc.constraint_name=tc.constraint_name WHERE tc.table_schema=DATABASE() AND tc.constraint_type='CHECK' ORDER BY 1,2",
    "foreign_keys": "SELECT table_name, constraint_name, column_name, referenced_table_name, referenced_column_name "
                    "FROM information_schema.key_column_usage WHERE table_schema=DATABASE() "
                    "AND referenced_table_name IS NOT NULL ORDER BY 1,2,3",
    "triggers": "SELECT trigger_name, event_object_table, action_timing, event_manipulation FROM information_schema.triggers "
                "WHERE trigger_schema=DATABASE() ORDER BY 1",
}


class AgentUpgrade(ChallengeCUpgrade):
    def has_v10(self):
        return V10_COLUMNS <= self.column_set("product")

    def column_set(self, table):
        return set(filter(None, self.query("SELECT column_name FROM information_schema.columns "
                                           f"WHERE table_schema=DATABASE() AND table_name='{table}'").splitlines()))

    def classify_agent(self):
        """challenge_c | agent_partial (an interrupted run, repeatable) | agent_v12 (V10-V12 complete) | agent_cart (V13 too)
        | agent_phone (V14 too) | agent_knowledge (V15 too)."""
        tables = self.tables()
        if tables <= C_TABLES:
            phase_c = self.classify_c()
            if phase_c != "challenge_c":
                raise RuntimeError(f"The database is '{phase_c}', older than challenge C; upgrade it with "
                                   "migrate_challenge_c.py first, then run this tool")
            return "agent_partial" if self.has_v10() else "challenge_c"
        if C_TABLES < tables <= AGENT_TABLES:
            v12 = (V12_TABLES <= tables and self.has_v10() and "checkout_session_id" in self.column_set("shop_order")
                   and self.query("SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_schema=DATABASE() "
                                  "AND constraint_name='chk_shop_order_agent'") == "1")
            carts = (CART_TABLES <= tables and self.query("SELECT COUNT(DISTINCT trigger_name) FROM information_schema.triggers "
                                                          "WHERE trigger_schema=DATABASE() AND trigger_name LIKE 'trg_agent_cart%'") == "6")
            if v12 and tables == V12_TABLES:
                return "agent_v12"
            if v12 and carts and tables == V12_TABLES | CART_TABLES:
                return "agent_cart"
            phones = carts and PHONE_TABLES <= tables and "phone_normalized" in self.column_set("customer")
            if v12 and phones and tables == AGENT_TABLES - KNOWLEDGE_TABLES:
                return "agent_phone"
            if v12 and phones and tables == AGENT_TABLES:
                return "agent_knowledge"
            return "agent_partial"
        raise RuntimeError("Unrecognised or partial schema (tables: %s); inspect it and restore a verified backup "
                           "into a scratch database instead of forcing a migration" % ", ".join(sorted(tables)))

    @staticmethod
    def plan_for(phase, through):
        """The versions to run. An interrupted run repeats everything up to --through (all scripts are repeatable)."""
        wanted = ORDER[:ORDER.index(through) + 1]
        if phase == "agent_v12":
            return [v for v in wanted if v in ("V13", "V14", "V15")]
        if phase == "agent_cart":
            # complete up to V13: apply what follows, or repeat V13 (a no-op) when the run stops there
            return [v for v in wanted if v in ("V14", "V15")] or ["V13"]
        if phase == "agent_phone":
            return ["V15"] if "V15" in wanted else ["V14"]
        if phase == "agent_knowledge":
            return ["V15"]   # complete already: only the newest script is repeated, never the older ones
        return wanted

    def digests_of(self, columns_by_table):
        out = {}
        for table, columns in sorted(columns_by_table.items()):
            data = self.query("SELECT " + ",".join(f"`{c}`" for c in columns) + f" FROM `{table}` ORDER BY 1")
            out[table] = {"rows": int(self.query(f"SELECT COUNT(*) FROM `{table}`")),
                          "sha256": hashlib.sha256(data.encode("utf-8")).hexdigest()}
        return out

    def columns_by_table(self, tables):
        """Existing column names per table in table order, so the digest keeps meaning after ALTER adds columns."""
        out = {}
        for table in tables:
            out[table] = self.query("SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() "
                                    f"AND table_name='{table}' ORDER BY ordinal_position").splitlines()
        return out

    def phone_profile(self):
        """Counts only: the numbers themselves are personal data and stay in the database."""
        numbers, accounts, assigned = self.query(
            "SELECT CONCAT_WS(',', "
            "(SELECT COUNT(DISTINCT phone_normalized) FROM customer_phone_conflict WHERE resolved_at IS NULL), "
            "(SELECT COUNT(DISTINCT customer_id) FROM customer_phone_conflict WHERE resolved_at IS NULL), "
            "(SELECT COUNT(*) FROM customer WHERE phone_normalized IS NOT NULL))").split(",")
        return {"unresolved_conflict_numbers": int(numbers), "accounts_in_conflict": int(accounts),
                "accounts_with_assigned_number": int(assigned)}

    def contract_profile(self):
        if "contract_version" not in self.column_set("shop_order"):
            return {}
        return dict(line.split("\t") for line in self.query(
            "SELECT contract_version, COUNT(*) FROM shop_order GROUP BY contract_version ORDER BY 1").splitlines() if line)

    def schema_signature(self):
        """The stored text of a CHECK carries the client charset of whoever created it (`_latin1'X'` when the stock image's
        init script created the table, `_utf8mb4'X'` when this tool's client did). The literals are ASCII, so the
        introducer is not a schema difference and is removed before comparing."""
        return {name: CHARSET_INTRODUCER.sub("", self.query(statement)) for name, statement in SIGNATURES.items()}

    def fresh_signature(self):
        """Build a scratch database from schema.sql (the fresh-install definition) and take its signature."""
        scratch = f"{self.database}_fresh_{uuid.uuid4().hex[:8]}"
        self.sql(f"CREATE DATABASE `{scratch}` CHARACTER SET utf8mb4")
        try:
            target = AgentUpgrade(self.container, scratch)
            target.client(payload=SCHEMA_SQL.read_bytes())
            return target.schema_signature()
        finally:
            self.sql(f"DROP DATABASE IF EXISTS `{scratch}`")

    def restore_check_agent(self, backup: Path, expected, columns):
        scratch = f"{self.database}_restorecheck_{uuid.uuid4().hex[:8]}"
        self.sql(f"CREATE DATABASE `{scratch}` CHARACTER SET utf8mb4")
        try:
            DockerMySQL(self.container, scratch).client(payload=backup.read_bytes())
            return AgentUpgrade(self.container, scratch).digests_of(columns) == expected, scratch
        finally:
            self.sql(f"DROP DATABASE IF EXISTS `{scratch}`")

    def check_only(self, through=LATEST):
        phase = self.classify_agent()
        self.require_not_newer(phase, through)
        return {"database": self.database, "mysql_version": self.query("SELECT VERSION()"), "phase": phase,
                "plan": self.plan_for(phase, through), "through": through, "open_connections": self.other_connections(), "contract_profile": self.contract_profile(),
                "products": int(self.query("SELECT COUNT(*) FROM product")), "changes_made": False}

    @staticmethod
    def require_not_newer(phase, through):
        newest = {"agent_cart": "V13", "agent_phone": "V14", "agent_knowledge": "V15"}.get(phase)
        if newest and ORDER.index(through) < ORDER.index(newest):
            raise RuntimeError(f"The database already has {newest}; this tool never downgrades. "
                               f"Use --through {newest} or later to repeat it")

    def upgrade_to_agent(self, backup_dir: Path, allow_open_connections=False, skip_restore_check=False, through=LATEST):
        phase = self.classify_agent()
        self.require_not_newer(phase, through)
        plan = self.plan_for(phase, through)
        others = self.other_connections()
        if others and not allow_open_connections:
            raise RuntimeError(f"{others} other connection(s) are open; stop the application (all writes) before the "
                               "upgrade, or pass --allow-open-connections if you know they are idle")
        before_tables = self.tables()
        columns = self.columns_by_table(before_tables)
        before = self.digests_of(columns)
        # What V14 itself derives may change when an interrupted run is finished or V14 is repeated; nothing else may.
        kept = columns
        if "V14" in plan:
            kept = {table: [c for c in names if (table, c) != ("customer", "phone_normalized")]
                    for table, names in columns.items() if table != "customer_phone_conflict"}
        kept_before = self.digests_of(kept)
        contracts_before, products_before = self.contract_profile(), int(self.query("SELECT COUNT(*) FROM product"))
        status_before = self.order_profile()
        backup_dir = backup_dir.resolve()
        backup_dir.mkdir(parents=True, exist_ok=True)
        stamp = f"{datetime.now():%Y%m%d-%H%M%S}-{uuid.uuid4().hex[:8]}"
        backup = backup_dir / f"{self.database}-before-agent-{stamp}.sql"
        data = self.dump()
        if not data:
            raise RuntimeError("Backup was empty; no migration executed")
        with backup.open("xb") as stream:
            stream.write(data)
        result = {"database": self.database, "mysql_version": self.query("SELECT VERSION()"), "phase_before": phase,
                  "plan": plan, "through": through, "open_connections_ignored": others if allow_open_connections else 0,
                  "backup": str(backup), "backup_bytes": len(data), "backup_sha256": hashlib.sha256(data).hexdigest(),
                  "contract_profile_before": contracts_before, "products_before": products_before, "applied": []}
        if not skip_restore_check:
            ok, scratch = self.restore_check_agent(backup, before, columns)
            result["restore_check"] = {"scratch_database_dropped": scratch, "digests_equal": ok}
            if not ok:
                raise UpgradeFailed(dict(result, error="The backup does not restore to the same data; nothing was changed. "
                                                       "Do not proceed until the backup is understood."))
        for version in plan:
            try:
                self.sql((MIGRATIONS / FILES[version]).read_text(encoding="utf-8"))
            except RuntimeError as error:
                result["failed_at"] = version
                result["error"] = str(error).strip()[-600:]
                result["recovery"] = (f"Stop writes and keep {backup}. Either fix the reported data and re-run (V10-V15 are "
                                      "repeatable), or restore the backup into the database. DDL already applied is not rolled back.")
                raise UpgradeFailed(result) from error
            result["applied"].append(version)

        problems = []
        target = PHASE_OF[through]
        if self.classify_agent() != target:
            problems.append(f"post-upgrade schema is not the Agent+ layout for {through} (expected {target})")
        after = self.digests_of(kept)
        changed = [t for t in kept_before if after.get(t) != kept_before[t]]
        if changed:
            problems.append("data that existed before the upgrade changed: " + ", ".join(changed))
        if self.contract_profile() != contracts_before:
            problems.append("orders per contract version changed")
        if self.order_profile() != status_before:
            problems.append("orders per status changed")
        if int(self.query("SELECT COUNT(*) FROM product")) != products_before:
            problems.append("the number of products changed")
        missing = self.query("SELECT COUNT(*) FROM product WHERE sku IS NULL OR sku='' OR spu_code IS NULL OR spu_code=''")
        if missing != "0":
            problems.append(f"{missing} product(s) have no SKU/SPU")
        if phase == "challenge_c":   # nothing Agent-related existed, so nothing may exist right after the upgrade either
            rows = ["(SELECT COUNT(*) FROM agent_idempotency_record)", "(SELECT COUNT(*) FROM agent_checkout_session)",
                    "(SELECT COUNT(*) FROM shop_order WHERE checkout_session_id IS NOT NULL)"]
            if "V13" in plan:
                rows += ["(SELECT COUNT(*) FROM agent_cart)", "(SELECT COUNT(*) FROM agent_cart_item)"]
            if "V14" in plan:
                rows += ["(SELECT COUNT(*) FROM phone_identity_lock)", "(SELECT COUNT(*) FROM phone_verification_code)"]
            if "V15" in plan:
                rows += ["(SELECT COUNT(*) FROM agent_merchant_knowledge)", "(SELECT COUNT(*) FROM agent_chat_audit_log)"]
            if self.query("SELECT " + " + ".join(rows)) != "0":
                problems.append("Agent tables are not empty right after the upgrade")
        differences = {}
        if through == LATEST:
            fresh, upgraded = self.fresh_signature(), self.schema_signature()
            differences = {name: {"fresh_install": fresh[name].splitlines(), "upgraded": upgraded[name].splitlines()}
                           for name in fresh if fresh[name] != upgraded[name]}
            result["schema_equals_fresh_install"] = not differences
        else:
            result["schema_equals_fresh_install"] = None   # schema.sql describes the latest version only
            result["schema_compared_note"] = f"not compared: schema.sql is the {LATEST} schema and this run stopped at {through}"
        if differences:
            result["schema_differences"] = {name: sorted(set(d["fresh_install"]) ^ set(d["upgraded"]))[:12]
                                            for name, d in differences.items()}
            problems.append("the upgraded schema differs from a fresh install (" + ", ".join(differences) + ")")
        if problems:
            raise UpgradeFailed(dict(result, error="; ".join(problems) + "; keep the backup and inspect"))
        if "V14" in plan:
            result["phone_identity"] = self.phone_profile()
        result["contract_profile_after"] = self.contract_profile()
        result["products_after"] = products_before
        result["phase_after"] = target
        return result


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--container", required=True)
    parser.add_argument("--database", required=True)
    parser.add_argument("--backup-dir", type=Path, default=ROOT / ".work/db-backups")
    parser.add_argument("--through", choices=["V12", "V13", "V14", "V15"], default=LATEST,
                        help="last version to apply (V12 = stop before the cart tables, V13 = before phone identity, V14 = before knowledge/audit); default: the latest")
    parser.add_argument("--check-only", action="store_true", help="classify and report; change nothing")
    parser.add_argument("--allow-open-connections", action="store_true")
    parser.add_argument("--skip-restore-check", action="store_true")
    args = parser.parse_args()
    upgrade = AgentUpgrade(args.container, args.database)
    try:
        if args.check_only:
            print(json.dumps(upgrade.check_only(args.through), ensure_ascii=False, indent=2))
        else:
            print(json.dumps(upgrade.upgrade_to_agent(args.backup_dir, args.allow_open_connections,
                                                      args.skip_restore_check, args.through), ensure_ascii=False, indent=2))
    except UpgradeFailed as error:
        print(json.dumps(error.result, ensure_ascii=False, indent=2))
        parser.exit(1, "Upgrade stopped; see the JSON above. The backup was kept.\n")
    except (RuntimeError, ValueError, subprocess.TimeoutExpired) as error:
        parser.exit(1, f"Upgrade refused: {error}\n")


if __name__ == "__main__":
    main()
