"""AG-018: Agent+ database special verification on a real MySQL 8 (R5), with evidence.

  1. runs the four per-version proofs (verify_agent_v10..v13_database.py) and records their results;
  2. adds the invariants that need several connections or a transaction, which the per-version proofs do not:
       * stock stays a canonical non-negative integer (negative, leading zero, empty and non-digit are refused);
       * the same idempotency scope inserted by 8 connections at once: exactly one receipt, every other one is refused (1062);
         the stored response is immutable;
       * 8 connections turning the same checkout session into an order: exactly one order (one session, one order);
       * 8 sellers saving the same SKU on 8 products at once: exactly one wins (the others get 1062);
       * a cart replacement is atomic: a failed replacement leaves the old lines; while another connection keeps reading,
         it only ever sees a complete old or a complete new list, never an empty or half-written one;
       * a cancel racing a replacement: the replacement that waited for the row lock is refused after the cancel
         (the cancelled cart and its snapshot do not change).
  3. writes the result as JSON and Markdown (with the SQL used) into --evidence-dir.

Needs a disposable MySQL 8 server and the `mysql` client; scratch databases only (agdb_<random>), dropped at the end:

    docker run -d --name agdb -e MYSQL_ROOT_PASSWORD=<pw> -e TZ=Asia/Shanghai -p 127.0.0.1:3399:3306 mysql:8.0.46
    $env:MYSQL_PWD = "<pw>"; python scripts/verify_agent_database.py --port 3399 --evidence-dir docs/iteration-agent/evidence/ag-018
"""
from __future__ import annotations

import argparse
from datetime import datetime
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import threading
import time

from verify_agent_v10_database import Server, Run, ROOT, SCHEMA_PATH, CHK, DUP, SIGNAL

T0 = "2026-12-21 10:00:00.000000"
PER_VERSION = ["verify_agent_v10_database.py", "verify_agent_v11_database.py", "verify_agent_v12_database.py",
               "verify_agent_v13_database.py"]
SQL_USED: list[tuple[str, str]] = []   # (check name, SQL) for the evidence file


def errno_of(stderr: bytes) -> int:
    found = re.search(r"ERROR (\d+)", stderr.decode("utf-8", errors="replace"))
    return int(found.group(1)) if found else 0


def parallel(args, server, db, statements):
    """Start one mysql client per statement block at (nearly) the same moment; return [(returncode, errno)] in order."""
    cmd = [args.mysql, f"-h{args.host}", f"-P{args.port}", f"-u{args.user}", "--default-character-set=utf8mb4",
           "--batch", "--skip-column-names", db]
    gate = threading.Barrier(len(statements))
    out = [None] * len(statements)

    def work(i, sql):
        proc = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=server.env)
        gate.wait()
        _, err = proc.communicate(("SET NAMES utf8mb4;\n" + sql).encode("utf-8"), timeout=120)
        out[i] = (proc.returncode, errno_of(err))

    threads = [threading.Thread(target=work, args=(i, s)) for i, s in enumerate(statements)]
    [t.start() for t in threads]
    [t.join() for t in threads]
    return out


def record(name, sql):
    SQL_USED.append((name, sql.strip()))


def seed(server, db):
    server.run(db, f"""
INSERT INTO category(id,name,parent_id) VALUES (1,'一级',NULL),(2,'二级',1);
INSERT INTO customer(id,username,password_hash,phone,registered_at) VALUES (1,'buyer','x','13800000000','{T0}');
""")
    server.run(db, ";".join(
        f"INSERT INTO product(id,name,description,price,stock,category2_id,status,published_at,sku,spu_code) VALUES "
        f"({n},'p{n}','d',10.00,'9',2,'ONLINE','{T0}','SKU-{n}','SPU-{n}')" for n in range(1, 13)))


def extra_checks(args, server, run):
    db = run.scratch()
    server.run(db, (ROOT / SCHEMA_PATH).read_text(encoding="utf-8"))
    seed(server, db)

    # -- stock ---------------------------------------------------------------------------------------------------
    for bad in ("-1", "01", "", "1.5", "abc", " 1"):
        err = server.errno(db, f"UPDATE product SET stock='{bad}' WHERE id=1")
        run.check(f"stock '{bad}' is refused (CHECK {CHK})", err == CHK, err)
    run.check("stock 0 and a 30-digit stock are accepted exactly",
              server.errno(db, "UPDATE product SET stock='0' WHERE id=1; UPDATE product SET stock='123456789012345678901234567890' WHERE id=2") == 0
              and server.query(db, "SELECT stock FROM product WHERE id=2") == "123456789012345678901234567890")

    # -- idempotent replay: same scope, 8 connections --------------------------------------------------------------
    key = "11111111-1111-4111-8111-111111111111"
    insert = ("INSERT INTO agent_idempotency_record(merchant_id,http_method,resource_path,idempotency_key,request_digest,"
              f"response_status,response_body) VALUES ('acp-platform','POST','/carts','{key}','{'a' * 64}',201,'{{\"id\":\"cart_1\"}}')")
    record("same idempotency scope inserted by 8 connections at once", insert)
    results = parallel(args, server, db, [insert] * 8)
    wins = sum(1 for rc, _ in results if rc == 0)
    run.check("8 concurrent first requests with one key: exactly one receipt is stored, the rest are refused (1062)",
              wins == 1 and all(e == DUP for rc, e in results if rc), results)
    run.check("the receipt count is 1 and its response is unchanged",
              server.query(db, "SELECT COUNT(*), MIN(response_body) FROM agent_idempotency_record") == '1\t{"id":"cart_1"}')
    run.check("a stored response cannot be edited (replay returns the first answer forever, 1644)",
              server.errno(db, "UPDATE agent_idempotency_record SET response_body='{\"id\":\"cart_2\"}'") == SIGNAL)

    # -- one session, one order ------------------------------------------------------------------------------------
    server.run(db, "INSERT INTO agent_checkout_session(id,public_id,merchant_id,lines_json,total_cents) VALUES "
                   "(1,'cs_1','acp-platform','[{\"id\":\"1\",\"quantity\":1,\"unit_price\":1000}]',1000)")
    orders = []
    for n in range(1, 9):
        orders.append("INSERT INTO shop_order(order_no,customer_id,status,total_amount,created_at,contract_version,checkout_session_id) "
                      f"VALUES ('{n:08d}-0000-4000-8000-000000000000',1,'PENDING_PAYMENT','10.00','{T0}','A',1)")
    record("8 connections turning checkout session 1 into an order", orders[0] + "  -- x8, different order_no")
    results = parallel(args, server, db, orders)
    wins = sum(1 for rc, _ in results if rc == 0)
    run.check("8 concurrent completes of one session: exactly one order, the rest refused (1062)",
              wins == 1 and all(e == DUP for rc, e in results if rc), results)
    run.check("the session has exactly one order", server.query(db, "SELECT COUNT(*) FROM shop_order WHERE checkout_session_id=1") == "1")

    # -- SKU race --------------------------------------------------------------------------------------------------
    sets = [f"UPDATE product SET sku='SKU-RACE' WHERE id={n}" for n in range(3, 11)]
    record("8 sellers saving the same SKU on 8 different products", sets[0] + "  -- x8, different id")
    results = parallel(args, server, db, sets)
    wins = sum(1 for rc, _ in results if rc == 0)
    run.check("8 concurrent saves of one SKU: exactly one wins, the rest get 1062",
              wins == 1 and all(e == DUP for rc, e in results if rc), results)
    run.check("exactly one product has that SKU", server.query(db, "SELECT COUNT(*) FROM product WHERE sku='SKU-RACE'") == "1")

    # -- cart: atomic replacement ----------------------------------------------------------------------------------
    server.run(db, "INSERT INTO agent_cart(id,public_id,merchant_id) VALUES (1,'cart_1','acp-platform'),(2,'cart_2','acp-platform')")
    line = lambda i, c, pos, prod, q: ("INSERT INTO agent_cart_item(id,cart_id,position,product_id,product_name_snapshot,unit_price_cents,quantity) "
                                       f"VALUES ({i},{c},{pos},{prod},'p{prod}',1000,'{q}')")
    server.run(db, ";".join(line(i, 1, i - 1, i, 2) for i in (1, 2, 3)))
    before = server.query(db, "SELECT GROUP_CONCAT(CONCAT(position,':',product_id,':',quantity) ORDER BY position) FROM agent_cart_item WHERE cart_id=1")
    failed = ("START TRANSACTION; DELETE FROM agent_cart_item WHERE cart_id=1;" + line(10, 1, 0, 1, 9) + ";" + line(11, 1, 1, 2, 9) + ";"
              + line(12, 1, 2, 2, 9) + "; COMMIT;")   # the third line repeats product 2: the whole replacement must fail
    record("a replacement whose last line is invalid (duplicate product)", failed)
    run.check("a failed replacement is refused (1062)", server.errno(db, failed) == DUP)
    run.check("the failed replacement left the old lines exactly as they were (atomic)",
              server.query(db, "SELECT GROUP_CONCAT(CONCAT(position,':',product_id,':',quantity) ORDER BY position) FROM agent_cart_item WHERE cart_id=1") == before, before)

    writer_sql = "".join("START TRANSACTION;DELETE FROM agent_cart_item WHERE cart_id=2;" + ";".join(
        line(1000 + k * 10 + j, 2, j, 1 + j, k) for j in range(2 + (k % 2))) + ";COMMIT;" for k in range(1, 61))
    reader_sql = "".join("SELECT COUNT(*) FROM agent_cart_item WHERE cart_id=2;" for _ in range(600))
    record("writer: 60 x (BEGIN; DELETE; INSERT 2 or 3 lines; COMMIT) on cart 2", writer_sql[:400] + " ...")
    record("reader: 600 x SELECT COUNT(*) FROM agent_cart_item WHERE cart_id=2 while the writer runs", reader_sql[:120] + " ...")
    server.run(db, ";".join(line(900 + j, 2, j, 1 + j, 1) for j in range(2)))   # the cart starts with 2 lines
    cmd = [args.mysql, f"-h{args.host}", f"-P{args.port}", f"-u{args.user}", "--batch", "--skip-column-names", db]
    reader = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=server.env)
    writer = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=server.env)
    writer.stdin.write(writer_sql.encode())
    writer.stdin.close()
    seen_out, _ = reader.communicate(reader_sql.encode(), timeout=120)
    writer.wait(timeout=120)
    seen = [int(x) for x in seen_out.decode().split()]
    run.check("while a writer replaces the list 60 times, a reader only ever sees a complete list (2 or 3 lines, never 0/1)",
              len(seen) == 600 and set(seen) <= {2, 3} and writer.returncode == 0, f"values seen: {sorted(set(seen))}, writer rc {writer.returncode}")

    # -- cart: cancel racing a replacement -------------------------------------------------------------------------
    server.run(db, "INSERT INTO agent_cart(id,public_id,merchant_id) VALUES (3,'cart_3','acp-platform');" + line(2000, 3, 0, 1, 1))
    snapshot = server.query(db, "SELECT GROUP_CONCAT(CONCAT(position,':',product_id,':',quantity) ORDER BY position) FROM agent_cart_item WHERE cart_id=3")
    canceller = ("START TRANSACTION; SELECT id FROM agent_cart WHERE id=3 FOR UPDATE; SELECT SLEEP(2);"
                 f"UPDATE agent_cart SET status='CANCELED', canceled_at='{T0}', version=1 WHERE id=3; COMMIT;")
    replacer = ("SELECT SLEEP(0.5); START TRANSACTION; SELECT id FROM agent_cart WHERE id=3 FOR UPDATE;"   # waits for the canceller's lock
                "DELETE FROM agent_cart_item WHERE cart_id=3;" + line(2001, 3, 0, 2, 7) + "; COMMIT;")
    record("cancel (holds the cart row 2 s) racing a replacement that waits for the row lock", canceller + "\n" + replacer)
    results = parallel(args, server, db, [canceller, replacer])
    run.check("cancel wins, the replacement that waited is refused (1644: a cancelled cart cannot change)",
              results[0][0] == 0 and results[1][0] != 0 and results[1][1] == SIGNAL, results)
    run.check("the cancelled cart's snapshot is unchanged and the cart is CANCELED",
              server.query(db, "SELECT GROUP_CONCAT(CONCAT(position,':',product_id,':',quantity) ORDER BY position) FROM agent_cart_item WHERE cart_id=3") == snapshot
              and server.query(db, "SELECT status FROM agent_cart WHERE id=3") == "CANCELED")


def run_per_version(args, run, workdir):
    summary = []
    for name in PER_VERSION:
        out = Path(workdir) / (name + ".json")
        done = subprocess.run([sys.executable, str(ROOT / "scripts" / name), "--host", args.host, "--port", str(args.port),
                               "--user", args.user, "--mysql", args.mysql, "--json", str(out)], capture_output=True, text=True,
                              cwd=ROOT / "scripts", timeout=900)
        results = json.loads(out.read_text(encoding="utf-8"))["results"] if out.exists() else []
        passed = sum(1 for r in results if r["ok"])
        summary.append({"script": name, "passed": passed, "total": len(results), "exit": done.returncode,
                        "failed": [r["check"] for r in results if not r["ok"]]})
        run.check(f"{name}: {passed}/{len(results)} checks", done.returncode == 0 and passed == len(results) > 0,
                  summary[-1]["failed"] or done.stderr[-300:])
    return summary


def write_evidence(folder: Path, server_version, per_version, run):
    folder.mkdir(parents=True, exist_ok=True)
    now = datetime.now().astimezone().isoformat(timespec="seconds")
    total = len(run.results)
    ok = sum(1 for r in run.results if r["ok"])
    (folder / "ag018-result.json").write_text(json.dumps(
        {"task": "AG-018", "mysql": server_version, "run_at": now, "per_version": per_version, "results": run.results},
        ensure_ascii=False, indent=2), encoding="utf-8")
    lines = [f"# AG-018 Agent+ 数据库专项验证（MySQL {server_version}）", "",
             f"- 执行时间：{now}；执行人：R5；一次性 MySQL 容器，临时库用后即删，未触碰任何线上库",
             f"- 结果：**{ok}/{total} 项通过**", "", "## 一、分版本验证（V10～V13）", "",
             "| 脚本 | 通过 | 说明 |", "| --- | --- | --- |"]
    for s in per_version:
        lines.append(f"| `{s['script']}` | {s['passed']}/{s['total']} | {'全部通过' if not s['failed'] else '；'.join(s['failed'])} |")
    lines += ["", "## 二、事务、并发与不变量专项", "", "| # | 检查 | 结果 | 备注 |", "| --- | --- | --- | --- |"]
    extra = [r for r in run.results if not re.match(r"verify_agent_v1\d_database\.py", r["check"])]
    for i, r in enumerate(extra, 1):
        lines.append(f"| {i} | {r['check']} | {'通过' if r['ok'] else '**失败**'} | {r['detail'] if not r['ok'] or 'concurrent' in r['check'] else ''} |".replace("\n", " "))
    lines += ["", "## 三、使用的并发与事务 SQL（节选）", ""]
    for name, sql in SQL_USED:
        lines += [f"**{name}**", "", "```sql", sql, "```", ""]
    lines += ["## 四、覆盖的任务要求（AG-018）", "",
              "| 要求 | 验证位置 |", "| --- | --- |",
              "| 唯一键 | v10 SKU 唯一；v11 会话编号、幂等范围、订单一单一会话；v13 购物车编号、一车一品、一车一位；本脚本并发验证 |",
              "| 非负库存 | 本脚本：库存只接受规范非负整数（含 30 位数） |",
              "| 会话状态 | v11：只能以进行中创建、终态冻结、完成必须指向本会话的订单 |",
              "| 回执重放 | v11 保留期与不可改；本脚本：8 连接同键只存一份、响应不可改 |",
              "| 购物车原子替换 | v13 全量替换；本脚本：失败整体回滚、并发读者只见完整列表、取消与替换竞争 |",
              "| 订单一单一会话 | v11；本脚本：8 连接同时完成同一会话只产生 1 单 |",
              "| 索引 | v13：`EXPLAIN` 确认走唯一索引；v10/v11 的键与索引形状 |", ""]
    (folder / "README.md").write_text("\n".join(lines), encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--mysql", default="mysql")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=3306)
    parser.add_argument("--user", default="root")
    parser.add_argument("--evidence-dir", type=Path, help="write ag018-result.json and README.md here")
    args = parser.parse_args()
    server = Server(args)
    run = Run(server)
    version = server.query(None, "SELECT VERSION()")
    print(f"server MySQL {version}")
    try:
        with tempfile.TemporaryDirectory() as workdir:
            per_version = run_per_version(args, run, workdir)
        extra_checks(args, server, run)
    finally:
        run.cleanup()
    failed = [r for r in run.results if not r["ok"]]
    print(f"\n{len(run.results) - len(failed)}/{len(run.results)} checks passed on MySQL {version}")
    if args.evidence_dir:
        write_evidence(args.evidence_dir, version, per_version, run)
        print(f"evidence written to {args.evidence_dir}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
