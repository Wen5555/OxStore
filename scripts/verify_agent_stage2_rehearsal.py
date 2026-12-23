#!/usr/bin/env python3
"""Stage 2 deployment rehearsal: today's production state -> stage 2 -> back to stage 1 -> stage 2 again.

Runs a disposable Compose project (real images, Nginx, MySQL 8.0.46) on 127.0.0.1 and removes it at the end.
It starts from what production runs now (stage 1 images, V12 schema), upgrades the database with migrate_agent.py,
switches to the stage 2 images with AGENT_RELEASE_STAGE=2, drives the cart lifecycle through Nginx, then proves the
rollback path. It never touches a server.

    python scripts/verify_agent_stage2_rehearsal.py --old-version 0.1.0-agent-stage1.1 \
        --new-version 0.1.0-agent-stage2.0-rc --evidence-dir docs/iteration-agent/evidence/stage2-rehearsal
"""
from __future__ import annotations

import argparse
import contextlib
from datetime import datetime
import io
import json
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import uuid

import check_agent_public
import verify_agent_upgrade_drill as lib
from verify_agent_upgrade_drill import ROOT, check, results

PRODUCTION_SCHEMA_REF = "e2a672e"  # the develop commit production was built from: V12, no cart tables


class Rehearsal(lib.Drill):
    stage = 1

    def write_env(self, version):
        super().write_env(version)
        text = self.env_file.read_text(encoding="utf-8").replace("AGENT_RELEASE_STAGE=1", f"AGENT_RELEASE_STAGE={self.stage}")
        self.env_file.write_text(text, encoding="utf-8")

    def switch(self, version, stage):
        self.stage = stage
        self.write_env(version)
        self.up()

    def agent(self, method, path, body=None, key=None):
        headers = {"Authorization": "Bearer " + self.secrets["AGENT_MERCHANT_API_KEY"], "API-Version": "2026-11-19"}
        if key:
            headers["Idempotency-Key"] = key
        if body is not None:
            headers["Content-Type"] = "application/json"
        status, raw = self.http(method, path, headers, json.dumps(body).encode() if body is not None else None)
        try:
            return status, json.loads(raw)
        except ValueError:
            return status, {}

    def probe(self, expect_stage):
        """The public probe; the only accepted failure is the https rule, because the rehearsal is plain http."""
        out = io.StringIO()
        probe = check_agent_public.Probe(lib.BASE, self.secrets["AGENT_MERCHANT_API_KEY"], expect_stage=expect_stage)
        with contextlib.redirect_stdout(out):
            probe.run()
        failed = [line for line in out.getvalue().splitlines() if line.startswith("FAIL") and "入口为 https" not in line]
        return failed, out.getvalue().count("PASS ")

    def hold_cart_lock(self, public_id, seconds):
        statement = (f"BEGIN; SELECT id FROM agent_cart WHERE public_id='{public_id}' FOR UPDATE; "
                     f"SELECT SLEEP({seconds}); COMMIT;")
        cmd = ["docker", "compose", "--project-directory", str(self.work), "-f", str(self.work / "compose.yml"), "exec", "-T",
               "mysql", "sh", "-c", 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot shop']
        process = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        assert process.stdin
        process.stdin.write(statement.encode())
        process.stdin.close()
        deadline = time.time() + 20
        while time.time() < deadline:  # wait until the lock is really held
            if self.sql("SELECT COUNT(*) FROM information_schema.processlist WHERE info LIKE 'SELECT SLEEP%'") != "0":
                return process
            time.sleep(0.3)
        raise RuntimeError("the row lock was never taken")


def rehearse(args, work: Path):
    d = Rehearsal(work, args)
    shutil.copy2(ROOT / "deploy/docker/compose.yml", work / "compose.yml")
    d.write_env(args.old_version)
    d.down(volumes=True)

    print("== 1. production as it is today: stage 1 images, V12 database")
    d.prepare_release_folder(lib.git_show(PRODUCTION_SCHEMA_REF, "backend/src/main/resources/db/schema.sql"))
    d.up()
    d.sql("INSERT INTO category(name,parent_id) VALUES ('演练分类',NULL); SET @p=LAST_INSERT_ID(); "
          "INSERT INTO category(name,parent_id) VALUES ('演练子类',@p)")
    category = d.sql("SELECT id FROM category WHERE parent_id IS NOT NULL ORDER BY id DESC LIMIT 1")
    seller = d.login("/api/admin/auth/login", "admin", d.secrets["ADMIN_INITIAL_PASSWORD"])
    ids = []
    for _ in range(2):
        status, product = d.upload_product(seller, category, lib.png())
        ids.append(str(product.get("productId")))
    check("1.1 two products published through the API", all(i.isdigit() for i in ids), ids)
    check("1.2 the database has no cart tables yet",
          d.sql("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='shop' AND table_name LIKE 'agent_cart%'") == "0")
    failed, passed = d.probe(1)
    check("1.3 public probe passes at stage 1 (https rule aside)", not failed, failed)

    print("== 2. upgrade the database")
    before = d.counts()
    d.compose("stop", "backend")
    code, data, err = d.migrate()
    check("2.1 migrate_agent.py applies V13 to V15, backup restorable, equals a fresh install",
          code == 0 and data.get("applied") == ["V13", "V14", "V15"] and data.get("restore_check", {}).get("digests_equal") is True
          and data.get("schema_equals_fresh_install") is True, err or data.get("error") or data)
    check("2.2 no business row changed", d.counts() == before, d.counts())

    print("== 3. stage 2 images, AGENT_RELEASE_STAGE=2")
    d.switch(args.new_version, 2)
    failed, passed = d.probe(2)
    check(f"3.1 public probe passes at stage 2, {passed} checks (https rule aside)", not failed, failed)
    line = lambda pid, quantity: {"line_items": [{"id": pid, "quantity": quantity}]}
    stock = d.sql("SELECT GROUP_CONCAT(stock ORDER BY id) FROM product")
    key = str(uuid.uuid4())
    status, cart = d.agent("POST", "/carts", line(ids[0], 2), key)
    check("3.2 create through Nginx -> 201 with integer-cent totals",
          status == 201 and cart.get("totals", [{}, {}])[1].get("amount") == 17600, f"{status} {cart}")
    status, replay = d.agent("POST", "/carts", line(ids[0], 2), key)
    check("3.3 same Idempotency-Key replays the same cart", status == 201 and replay == cart, status)
    cart_id = cart.get("id", "")
    status, replaced = d.agent("PUT", "/carts/" + cart_id, line(ids[1], 1))
    check("3.4 PUT replaces the whole list", status == 200 and [r["item"]["id"] for r in replaced.get("line_items", [])] == [ids[1]], status)
    status, raw = d.http("GET", "/api/cart-previews/" + cart_id)
    preview = json.loads(raw).get("data", {}) if status == 200 else {}
    check("3.5 public preview answers without any credential and carries no buyer",
          status == 200 and preview.get("id") == cart_id and "buyer" not in preview, status)

    holder = d.hold_cart_lock(cart_id, 8)
    started = time.time()
    status, _ = d.http("GET", "/api/cart-previews/" + cart_id)
    preview_seconds = time.time() - started
    status_agent, _ = d.agent("GET", "/carts/" + cart_id)
    agent_seconds = time.time() - started
    holder.wait(timeout=30)
    check("3.6 with the cart row locked on real MySQL the preview still answers at once (the platform GET waits)",
          status == 200 and preview_seconds < 3 and status_agent == 200 and agent_seconds > 4,
          f"preview {preview_seconds:.1f}s, platform GET done at {agent_seconds:.1f}s")

    status, _ = d.agent("POST", f"/carts/{cart_id}/cancel", key=str(uuid.uuid4()))
    gone, error = d.agent("GET", "/carts/" + cart_id)
    check("3.7 cancel, then 404 CART_NOT_FOUND", status == 200 and gone == 404 and error.get("code") == "CART_NOT_FOUND", f"{status} {gone}")
    status, kept = d.agent("POST", "/carts", line(ids[0], 1), str(uuid.uuid4()))
    kept_id = kept.get("id", "")
    check("3.8 stock, orders and the web cart are untouched",
          d.sql("SELECT GROUP_CONCAT(stock ORDER BY id) FROM product") == stock and d.counts() == before, d.counts())
    seller = d.login("/api/admin/auth/login", "admin", d.secrets["ADMIN_INITIAL_PASSWORD"])
    status, raw = d.http("GET", "/api/admin/agent/status", {"Authorization": f"Bearer {seller}"})
    admin = json.loads(raw).get("data", {})
    check("3.9 seller status page: stage 2, checks pass, gateway self-check succeeds inside the container",
          admin.get("releaseStage") == 2 and admin.get("lastProbe", {}).get("success") is True, admin.get("lastProbe"))

    print("== 4. rollback to the stage 1 images (database stays at V15)")
    d.switch(args.old_version, 1)
    failed, _ = d.probe(1)
    check("4.1 the old stage 1 images run on the V15 database and pass the stage 1 probe", not failed, failed)
    status, product = d.upload_product(d.login("/api/admin/auth/login", "admin", d.secrets["ADMIN_INITIAL_PASSWORD"]), category, lib.png())
    check("4.2 the old images can still write (a product is published)", status in (200, 201), status)

    print("== 5. stage 2 images but AGENT_RELEASE_STAGE=1")
    d.switch(args.new_version, 1)
    failed, _ = d.probe(1)
    check("5.1 discovery stops advertising carts", not failed, failed)
    status, _ = d.agent("GET", "/carts/" + kept_id)
    check("5.2 the cart routes themselves stay reachable at stage 1: the stage flag only controls what is advertised",
          status == 200, status)

    print("== 6. forward again")
    d.switch(args.new_version, 2)
    status, again = d.agent("GET", "/carts/" + kept_id)
    check("6.1 the cart created before the rollback is still there", status == 200 and again.get("id") == kept_id, status)
    d.down(volumes=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--old-version", required=True)
    parser.add_argument("--new-version", required=True)
    parser.add_argument("--evidence-dir", type=Path)
    args = parser.parse_args()
    work = Path(tempfile.mkdtemp(prefix="oxstage2-"))
    started = datetime.now().astimezone()
    try:
        rehearse(args, work)
    except Exception as ex:  # keep the evidence honest when a step blows up
        check("rehearsal ran to the end", False, f"{type(ex).__name__}: {ex}")
    finally:
        if (work / "compose.yml").exists():
            Rehearsal(work, args).down(volumes=True)
        shutil.rmtree(work, ignore_errors=True)
    failed = [r for r in results if not r["ok"]]
    print(f"\n{len(results) - len(failed)}/{len(results)} checks passed")
    if args.evidence_dir:
        args.evidence_dir.mkdir(parents=True, exist_ok=True)
        report = {"old_version": args.old_version, "new_version": args.new_version, "mysql": "8.0.46",
                  "started": started.isoformat(timespec="seconds"),
                  "finished": datetime.now().astimezone().isoformat(timespec="seconds"), "results": results}
        (args.evidence_dir / "stage2-rehearsal.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        lines = ["# 阶段 2 部署演练（本地，未触碰任何服务器）", "",
                 f"- 执行人：R5；开始 {started:%Y-%m-%d %H:%M}；`{args.old_version}`（线上现状）→ `{args.new_version}`，MySQL 8.0.46，一次性 Compose 项目，结束即删",
                 f"- 结果：**{len(results) - len(failed)}/{len(results)} 项通过**", "", "| 检查 | 结果 | 备注 |", "| --- | --- | --- |"]
        for r in results:
            lines.append(f"| {r['check']} | {'通过' if r['ok'] else '**失败**'} | {'' if r['ok'] else r['detail'].replace('|', '/')} |")
        lines += ["", "## 给部署的人", "",
                  "1. 停后端 → `python scripts/migrate_agent.py --container <mysql容器> --database shop --backup-dir <备份目录>`（只会执行 V13）。",
                  "2. 换阶段 2 镜像，`.env` 里 `AGENT_RELEASE_STAGE=2`，`docker compose up -d --wait`。",
                  "3. `AGENT_MERCHANT_API_KEY=… python scripts/check_agent_public.py --base-url <公网地址> --expect-stage 2`。",
                  "4. 回退：换回阶段 1 镜像和 `AGENT_RELEASE_STAGE=1` 即可，V13 的表保留，不需要回滚数据库。",
                  "5. 只把 `AGENT_RELEASE_STAGE` 改回 1 而保留新镜像时，`/carts` 接口仍然可以调用，只是发现文档不再公布。要彻底关闭须换回旧镜像。", "",
                  "演练用明文 http，探测脚本里“入口为 https”一项按预期失败、不计入；公网部署时它必须通过。", ""]
        (args.evidence_dir / "README.md").write_text("\n".join(lines), encoding="utf-8")
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
