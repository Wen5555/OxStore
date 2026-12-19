#!/usr/bin/env python3
"""2-way and N-way barrier runner for AG-048 concurrency SEQ-AG01..SEQ-AG10.

Modes:
- a_first / b_first / simultaneous: 2-worker barrier (--a-cmd, --b-cmd)
- n_way: N-worker barrier (--workers 10 --cmd-template '... {worker_id} {uuid} ...')

Writes redacted summary to runs/<SEQ>-<mode>.json. Never prints raw Authorization headers.
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import threading
import time
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "runs"

BEARER_RE = re.compile(r"(Bearer\s+)[A-Za-z0-9._\-+/=]{6,}", re.IGNORECASE)


def redact_text(text: str) -> str:
    return BEARER_RE.sub(r"\1***REDACTED***", text)


def run_worker(name: str, cmd: str, barrier: threading.Barrier, delay_ms: int, results: dict):
    try:
        barrier.wait(timeout=60)
        if delay_ms:
            time.sleep(delay_ms / 1000.0)
        started = time.time()
        p = subprocess.run(cmd, shell=True, capture_output=True, text=True, timeout=120)
        results[name] = {
            "returncode": p.returncode,
            "stdout": redact_text(p.stdout[-4000:]),
            "stderr": redact_text(p.stderr[-2000:]),
            "elapsed_ms": int((time.time() - started) * 1000),
        }
    except Exception as e:
        results[name] = {"error": str(e)}


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--seq", required=True)
    ap.add_argument("--mode", choices=["a_first", "b_first", "simultaneous", "n_way"], required=True)
    ap.add_argument("--a-cmd", default="")
    ap.add_argument("--b-cmd", default="")
    ap.add_argument("--cmd-template", default="", help="Used with --mode n_way; supports {worker_id} and {uuid}")
    ap.add_argument("--workers", type=int, default=10, help="Worker count for n_way mode")
    ap.add_argument("--delay-ms", type=int, default=50, help="Stagger for a_first/b_first")
    args = ap.parse_args()

    results: dict = {}
    threads: list[threading.Thread] = []

    if args.mode == "n_way":
        if not args.cmd_template:
            raise SystemExit("--cmd-template is required for --mode n_way")
        barrier = threading.Barrier(args.workers)
        for i in range(1, args.workers + 1):
            cmd = args.cmd_template.format(worker_id=i, uuid=str(uuid.uuid4()))
            t = threading.Thread(target=run_worker, args=(f"W{i:02d}", cmd, barrier, 0, results))
            threads.append(t)
    else:
        if not args.a_cmd or not args.b_cmd:
            raise SystemExit("--a-cmd and --b-cmd are required for 2-way modes")
        delay_a = args.delay_ms if args.mode == "b_first" else 0
        delay_b = args.delay_ms if args.mode == "a_first" else 0
        barrier = threading.Barrier(2)
        threads = [
            threading.Thread(target=run_worker, args=("A", args.a_cmd, barrier, delay_a, results)),
            threading.Thread(target=run_worker, args=("B", args.b_cmd, barrier, delay_b, results)),
        ]

    for t in threads:
        t.start()
    for t in threads:
        t.join()

    OUT.mkdir(parents=True, exist_ok=True)
    path = OUT / f"{args.seq}-{args.mode}.json"
    payload = {
        "seq": args.seq,
        "mode": args.mode,
        "workers": len(threads),
        "results": results,
        "note": "Compare against concurrency/SEQ.md invariants; do not mark PASS without real MySQL snapshot.",
    }
    path.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
    print("wrote", path)
    summary = {k: {kk: vv for kk, vv in v.items() if kk != "stdout"} for k, v in results.items()}
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
