"""阶段 3 部署演练：线上现状（阶段 2 镜像、V13 库）→ 升级到 V15 → 阶段 3 镜像经 HTTPS 运行。

在一个一次性 Compose 项目 `oxstore-test-stage3` 里做，结束即删，不接触其他容器和数据卷。
需要本机已有新旧两套 oxstore 镜像、openssl、node，以及 frontend/node_modules。

  python scripts/verify_agent_stage3_rehearsal.py --old-version 0.1.0-agent-stage2.0 \
         --new-version 0.1.0-agent-stage3.0-rc1 [--evidence-dir docs/iteration-agent/evidence/stage3-rehearsal] [--keep]
"""
from __future__ import annotations

import argparse
import contextlib
import io
import json
import os
from datetime import datetime
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

import check_agent_public
import verify_agent_upgrade_drill as lib
from verify_agent_upgrade_drill import ROOT, check, results

PRODUCTION_SCHEMA_REF = "63f4e82"  # the develop commit production was built from: V13
PROJECT, HTTP_PORT, HTTPS_PORT = "oxstore-test-stage3", 18090, 18443
HTTPS = f"https://127.0.0.1:{HTTPS_PORT}"
lib.BASE = f"http://127.0.0.1:{HTTP_PORT}"


class Rehearsal(lib.Drill):
    stage, outbox_setting, public_url = 2, "", lib.BASE

    def write_env(self, version):
        s = self.secrets
        self.env_file.write_text("\n".join([
            f"OXSTORE_VERSION={version}", f"COMPOSE_PROJECT_NAME={PROJECT}", "APP_BIND_ADDRESS=127.0.0.1",
            f"APP_PORT={HTTP_PORT}", f"APP_HTTPS_PORT={HTTPS_PORT}", f"DB_PASSWORD={s['DB_PASSWORD']}",
            f"JWT_SECRET={s['JWT_SECRET']}", f"ADMIN_INITIAL_PASSWORD={s['ADMIN_INITIAL_PASSWORD']}",
            f"AGENT_MERCHANT_API_KEY={s['AGENT_MERCHANT_API_KEY']}", f"PLATFORM_BASE_URL={self.public_url}",
            "AGENT_MERCHANT_ID=acp-platform", f"AGENT_RELEASE_STAGE={self.stage}",
            f"SMS_OUTBOX_DIR={self.outbox_setting}"]) + "\n", encoding="utf-8")

    def compose(self, *a, check=True, timeout=600, input=None):
        files = []
        for name in ("compose.yml", "compose.https.yml", "compose.stage3.yml"):
            files += ["-f", str(self.work / name)]
        done = subprocess.run(["docker", "compose", "--project-directory", str(self.work), *files, *a],
                              capture_output=True, timeout=timeout, input=input)
        if check and done.returncode:
            raise RuntimeError(f"{' '.join(a)} failed: {done.stderr.decode('utf-8', errors='replace')[-600:]}")
        return done

    def switch(self, version, stage, outbox="", public_url=lib.BASE):
        self.stage, self.outbox_setting, self.public_url = stage, outbox, public_url
        self.write_env(version)
        self.up()

    def probe(self, base, expect_stage):
        out = io.StringIO()
        probe = check_agent_public.Probe(base, self.secrets["AGENT_MERCHANT_API_KEY"], insecure=True,
                                         expect_stage=expect_stage)
        with contextlib.redirect_stdout(out):
            probe.run()
        # the only accepted failure is the https rule while the old images are probed over plain http
        failed = [line for line in out.getvalue().splitlines()
                  if line.startswith("FAIL") and not (base.startswith("http://") and "入口为 https" in line)]
        return failed, out.getvalue().count("PASS ")

    def add_product(self, category, name, stock):
        self.sql("INSERT INTO product (name, description, price, stock, category2_id, status, published_at) VALUES "
                 f"('{name}', '演练商品', 12.50, '{stock}', {category}, 'ONLINE', NOW(6))")
        return self.sql(f"SELECT id FROM product WHERE name='{name}'")


def rehearse(args, work: Path):
    d = Rehearsal(work, args)
    for name in ("compose.yml", "compose.https.yml", "nginx.https.conf"):
        shutil.copy2(ROOT / "deploy/docker" / name, work / name)
    (work / "compose.stage3.yml").write_text(
        "services:\n  backend:\n    volumes:\n      - ./sms:/tmp/sms-outbox\n", encoding="utf-8")
    (work / "certs").mkdir()
    (work / "sms").mkdir()
    subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2",
                    "-keyout", str(work / "certs/server.key"), "-out", str(work / "certs/server.crt"),
                    "-subj", "/CN=localhost", "-addext", "subjectAltName=DNS:localhost,IP:127.0.0.1"],
                   check=True, capture_output=True)
    d.write_env(args.old_version)
    d.down(volumes=True)

    print("== 1. production as it is today: stage 2 images, V13 database")
    d.prepare_release_folder(lib.git_show(PRODUCTION_SCHEMA_REF, "backend/src/main/resources/db/schema.sql"))
    d.up()
    d.sql("INSERT INTO category(name,parent_id) VALUES ('演练分类',NULL); SET @p=LAST_INSERT_ID(); "
          "INSERT INTO category(name,parent_id) VALUES ('演练子类',@p)")
    category = d.sql("SELECT id FROM category WHERE parent_id IS NOT NULL ORDER BY id DESC LIMIT 1")
    status, _ = d.http("POST", "/api/auth/register", {"Content-Type": "application/json"}, json.dumps(
        {"username": "old_buyer", "password": d.secrets["CUSTOMER_PASSWORD"], "phone": "13800001111"}).encode())
    check("1.1 a buyer registers on the old version", status == 201, status)
    seller = d.login("/api/admin/auth/login", "admin", d.secrets["ADMIN_INITIAL_PASSWORD"])
    status, product = d.upload_product(seller, category, lib.png())
    check("1.2 a product with an image is published", status in (200, 201), status)
    failed, _ = d.probe(lib.BASE, 2)
    check("1.3 public probe passes at stage 2 (https rule aside)", not failed, failed)

    print("== 2. upgrade the database")
    before = d.counts()
    d.compose("stop", "backend")
    code, data, err = d.migrate()
    check("2.1 migrate_agent.py applies V14 and V15, backup restorable, equals a fresh install",
          code == 0 and data.get("applied") == ["V14", "V15"] and data.get("restore_check", {}).get("digests_equal") is True
          and data.get("schema_equals_fresh_install") is True, err or data.get("error") or data)
    check("2.2 no business row changed", d.counts() == before, d.counts())

    print("== 3. stage 3 images behind HTTPS")
    d.switch(args.new_version, 3, "/tmp/sms-outbox", HTTPS)
    failed, passed = d.probe(HTTPS, 3)
    check(f"3.1 public probe passes at stage 3 over https, {passed} checks", not failed, failed)
    status = d.login("/api/auth/login", "old_buyer", d.secrets["CUSTOMER_PASSWORD"])
    check("3.2 the buyer registered before the upgrade still logs in", bool(status))

    env = dict(os.environ, AGENT_MERCHANT_API_KEY=d.secrets["AGENT_MERCHANT_API_KEY"],
               ADMIN_INITIAL_PASSWORD=d.secrets["ADMIN_INITIAL_PASSWORD"], SMS_OUTBOX_DIR=str(work / "sms"),
               SSL_CERT_FILE=str(work / "certs/server.crt"), NODE_EXTRA_CA_CERTS=str(work / "certs/server.crt"),
               PYTHONUTF8="1")
    plenty, limited = d.add_product(category, "演练充足", 1000), d.add_product(category, "演练限量", 5)
    run = subprocess.run([sys.executable, str(ROOT / "scripts/agent_stage3_selftest.py"), "--base", HTTPS,
                          "--product", plenty, "--limited", limited], env=env, capture_output=True, text=True,
                         encoding="utf-8", timeout=600)
    print(run.stdout)
    check("3.3 concurrency self-test through Nginx over https, codes read from the container's outbox",
          run.returncode == 0, run.stdout[-600:] + run.stderr[-600:])
    shown = d.add_product(category, "演练展示", 100)
    shots = work / "shots"
    shots.mkdir()
    walk = subprocess.run(["node", str(ROOT / "scripts/agent_stage3_browser.js")], capture_output=True, text=True,
                          encoding="utf-8", timeout=600,
                          env=dict(env, FRONT=HTTPS, API=HTTPS, SHOTS=str(shots), PRODUCT=shown,
                                   NODE_PATH=str(ROOT / "frontend/node_modules")))
    print(walk.stdout)
    check("3.4 buyer walk in a real browser over https (payment requires https here)", walk.returncode == 0,
          walk.stdout[-900:] + walk.stderr[-600:])

    print("== 4. rollback to the stage 2 images (database stays at V15)")
    d.switch(args.old_version, 2)
    failed, _ = d.probe(lib.BASE, 2)
    check("4.1 the old images run on the V15 database and pass the stage 2 probe", not failed, failed)
    status, _ = d.upload_product(d.login("/api/admin/auth/login", "admin", d.secrets["ADMIN_INITIAL_PASSWORD"]),
                                 category, lib.png())
    check("4.2 the old images can still write", status in (200, 201), status)

    print("== 5. forward again")
    d.switch(args.new_version, 3, "/tmp/sms-outbox", HTTPS)
    failed, _ = d.probe(HTTPS, 3)
    check("5.1 stage 3 comes back", not failed, failed)
    d.down(volumes=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--old-version", required=True)
    parser.add_argument("--new-version", required=True)
    parser.add_argument("--evidence-dir", type=Path)
    parser.add_argument("--keep", action="store_true")
    args = parser.parse_args()
    started = datetime.now()
    work = Path(tempfile.mkdtemp(prefix="oxstore-stage3-"))
    try:
        rehearse(args, work)
    except Exception as error:  # record the failure, then still clean up
        check("rehearsal ran to the end", False, repr(error))
    finally:
        if not args.keep:
            with contextlib.suppress(Exception):
                Rehearsal(work, args).down(volumes=True)
            shutil.rmtree(work, ignore_errors=True)
    passed = sum(1 for r in results if r["ok"])
    print(f"\n{passed}/{len(results)} 通过")
    if args.evidence_dir:
        args.evidence_dir.mkdir(parents=True, exist_ok=True)
        lines = [f"# 阶段 3 部署演练（{started:%Y-%m-%d %H:%M}）", "",
                 f"`{args.old_version}`（V13，阶段 2）→ `{args.new_version}`（V15，阶段 3），MySQL 8.0.46，"
                 "一次性 Compose 项目，HTTPS 用自签证书，结束即删。没有接触线上环境。", "",
                 f"结果：**{passed}/{len(results)}**", "", "| 检查 | 结果 |", "| --- | --- |"]
        lines += [f"| {r['check']} | {'通过' if r['ok'] else '**失败**'} |" for r in results]
        (args.evidence_dir / "README.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    return 0 if passed == len(results) else 1


if __name__ == "__main__":
    sys.exit(main())
