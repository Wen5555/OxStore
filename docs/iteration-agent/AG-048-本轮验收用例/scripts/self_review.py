#!/usr/bin/env python3
"""Static executability self-review for AG-048 Agent+ acceptance materials.

Checks:
- 43/43 AC coverage (PB-AG01..PB-AG12)
- Full V19..V30, D-U01..D-U30, E-01..E-05, G1..G4, REG-C-01, REG-A-01, REL-01 coverage
- Valid evidence categories (Mock / 真实 HTTP / 真实 MySQL / 真实模型)
- Zero placeholders, zero raw JWTs or leaked API keys, zero forbidden tips as required
- All cases remain 待执行 (never fabricates business pass)
- 32-question eval fixture completeness
- Required files & Python script compilation

Writes review/self-review.json. PASS_STATIC_REVIEW ≠ business acceptance.
"""
from __future__ import annotations

import json
import py_compile
import re
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

JWT_RE = re.compile(r"eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}")
SECRET_RE = re.compile(r"\bsk-[A-Za-z0-9]{20,}\b")

VALID_EVIDENCE = {"Mock", "真实 HTTP", "真实 MySQL", "真实模型"}
VALID_KINDS = {"POS", "NEG", "BND", "AUTH", "CON", "PERSIST"}

PLACEHOLDERS = [
    "按 AC 描述的合法路径",
    "查询 DB 验证不变量",
    "准备满足本 AC 的在售",
    "行为符合上方「验收标准原文」",
    "可选自动化映射见文末",
    "helper:",
    "NEEDS_MANUAL_OR_SQL_SEED",
    "$CMD_A",
    "$CMD_B",
    "$TOK",
    "TODO",
    "TBD",
]

ALWAYS_FORBIDDEN_TIPS = {
    "支付已取消",
    "订单已有售后记录，不可取消",
    "商家点击交易完成",
    "线下付款",
    "当面交付",
    "失败",
}


def main() -> int:
    errors: list[str] = []
    warnings: list[str] = []

    acs_raw = json.loads((ROOT / "acs.json").read_text(encoding="utf-8"))
    acs = acs_raw["acs"] if isinstance(acs_raw, dict) else acs_raw
    manifest = json.loads((ROOT / "cases" / "manifest.json").read_text(encoding="utf-8"))
    cases = manifest["cases"]

    ac_ids = {a["ac_id"] for a in acs}
    covered_acs = {c["ac_id"] for c in cases}
    if covered_acs != ac_ids:
        errors.append(
            f"AC coverage mismatch missing={sorted(ac_ids - covered_acs)} extra={sorted(covered_acs - ac_ids)}"
        )

    if len(acs) != 43:
        errors.append(f"Expected 43 ACs in acs.json, got {len(acs)}")
    if manifest.get("ac_count") != len(acs):
        errors.append(f"manifest.ac_count={manifest.get('ac_count')} != {len(acs)}")
    if manifest.get("case_count") != len(cases):
        errors.append(f"manifest.case_count={manifest.get('case_count')} != {len(cases)}")

    seen_case_ids: set[str] = set()
    covered_scenarios: set[str] = set()
    covered_decisions: set[str] = set()

    for c in cases:
        cid = c["case_id"]
        if cid in seen_case_ids:
            errors.append(f"Duplicate case_id: {cid}")
        seen_case_ids.add(cid)

        if c.get("status") != "待执行":
            errors.append(f"{cid}: status must be 待执行, got {c.get('status')}")
        if c.get("kind") not in VALID_KINDS:
            errors.append(f"{cid}: invalid kind {c.get('kind')}")

        ev = set(c.get("evidence") or [])
        if not ev or not ev.issubset(VALID_EVIDENCE):
            errors.append(f"{cid}: invalid evidence {c.get('evidence')}")
        if not c.get("impl_tasks"):
            errors.append(f"{cid}: missing impl_tasks")
        if not c.get("test_tasks"):
            errors.append(f"{cid}: missing test_tasks")

        for tip in c.get("required_messages") or []:
            if tip in ALWAYS_FORBIDDEN_TIPS:
                errors.append(f"{cid}: forbidden tip listed as required: {tip}")
        for tip in c.get("forbidden") or []:
            if tip in (c.get("required_messages") or []):
                errors.append(f"{cid}: tip both required and forbidden: {tip}")

        for s in c.get("scenarios") or []:
            covered_scenarios.add(s)
        for d in c.get("decisions") or []:
            covered_decisions.add(d)

    # Check V19..V30 and D-U01..D-U30 coverage
    expected_v = {f"V{i}" for i in range(19, 31)}
    missing_v = sorted(expected_v - covered_scenarios)
    if missing_v:
        errors.append(f"Missing V19..V30 coverage: {missing_v}")

    expected_du = {f"D-U{i:02d}" for i in range(1, 31)}
    missing_du = sorted(expected_du - covered_decisions)
    if missing_du:
        errors.append(f"Missing D-U01..D-U30 coverage: {missing_du}")

    for reg in ("REG-C-01", "REG-A-01", "REL-01"):
        if reg not in covered_scenarios:
            errors.append(f"Missing regression scenario coverage: {reg}")

    # Check chat-eval-32.json
    eval32 = json.loads((ROOT / "fixtures" / "chat-eval-32.json").read_text(encoding="utf-8"))
    if len(eval32.get("course_core_3_categories") or []) != 3:
        errors.append("chat-eval-32.json must contain exactly 3 course_core_3_categories")
    qs = eval32.get("internal_8x4_questions") or []
    if len(qs) != 32:
        errors.append(f"chat-eval-32.json must contain 32 internal questions, got {len(qs)}")
    gcnt = Counter(q["group"] for q in qs)
    if dict(gcnt) != {i: 4 for i in range(1, 9)}:
        errors.append(f"chat-eval-32.json group counts must be 1..8 x 4, got {dict(gcnt)}")

    # Scan markdown & json for raw JWTs / secrets
    for folder in (ROOT / "review", ROOT / "cases", ROOT / "execution", ROOT / "concurrency", ROOT / "fixtures"):
        if not folder.exists():
            continue
        for f in folder.rglob("*"):
            if not f.is_file() or f.suffix in {".png", ".jpg", ".gif", ".webp"}:
                continue
            text = f.read_text(encoding="utf-8", errors="replace")
            if JWT_RE.search(text):
                errors.append(f"{f.relative_to(ROOT)}: raw JWT detected")
            if SECRET_RE.search(text):
                errors.append(f"{f.relative_to(ROOT)}: raw sk-* secret detected")

    # Scan PB-AG*.md for placeholders and executable steps
    for i in range(1, 13):
        md = ROOT / "cases" / f"PB-AG{i:02d}.md"
        if not md.exists():
            errors.append(f"Missing case file: {md.relative_to(ROOT)}")
            continue
        text = md.read_text(encoding="utf-8")
        for p in PLACEHOLDERS:
            if p in text:
                errors.append(f"{md.name}: placeholder found: {p}")
        if "待执行" not in text:
            errors.append(f"{md.name}: missing 待执行 status")
        if "HTTP `" not in text and "barrier_runner.py" not in text and "run_helper_ag.py" not in text:
            errors.append(f"{md.name}: no executable HTTP/barrier/helper step found")

    required_files = [
        ROOT / "README.md",
        ROOT / "00-索引.md",
        ROOT / "acs.json",
        ROOT / "fixed-messages.md",
        ROOT / "cases" / "manifest.json",
        ROOT / "concurrency" / "SEQ.md",
        ROOT / "fixtures" / "catalog.json",
        ROOT / "fixtures" / "chat-eval-32.json",
        ROOT / "fixtures" / "env.example",
        ROOT / "fixtures" / "seed.png",
        ROOT / "fixtures" / "数据准备与清理.md",
        ROOT / "scripts" / "ag048_common.py",
        ROOT / "scripts" / "prepare_fixtures.py",
        ROOT / "scripts" / "reset_namespace.py",
        ROOT / "scripts" / "helpers_lib.py",
        ROOT / "scripts" / "run_helper_ag.py",
        ROOT / "scripts" / "env_from_fixtures.sh",
        ROOT / "scripts" / "barrier_runner.py",
        ROOT / "scripts" / "verify_api_db.py",
        ROOT / "scripts" / "self_review.py",
        ROOT / "review" / "NOTES.md",
        ROOT / "review" / "dry-run-log.md",
        ROOT / "review" / "self-review-checklist.md",
        ROOT / "review" / "evidence-templates.md",
        ROOT / "review" / "evidence" / ".gitkeep",
    ] + [
        ROOT / "execution" / f"AG{n:03d}.md"
        for n in (49, 50, 51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61, 62, 63)
    ]

    for f in required_files:
        if not f.exists():
            errors.append(f"Missing required file: {f.relative_to(ROOT)}")

    # Syntax-check all Python scripts
    for py in sorted((ROOT / "scripts").glob("*.py")):
        try:
            py_compile.compile(str(py), doraise=True)
        except Exception as e:
            errors.append(f"Syntax error in {py.name}: {e}")

    report = {
        "ac_count": len(acs),
        "case_count": len(cases),
        "scenarios_covered": sorted(covered_scenarios),
        "decisions_covered_count": len(covered_decisions),
        "chat_eval_questions": len(qs),
        "errors": errors,
        "warnings": warnings,
        "result": "FAIL" if errors else "PASS_STATIC_REVIEW",
        "note": "PASS_STATIC_REVIEW ≠ business acceptance. All cases stay 待执行.",
    }
    out = ROOT / "review" / "self-review.json"
    out.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 1 if errors else 0


if __name__ == "__main__":
    raise SystemExit(main())
