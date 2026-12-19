#!/usr/bin/env bash
# Source this after scripts/prepare_fixtures.py succeeded.
# Usage: set -a; source runs/.env.local; set +a; source scripts/env_from_fixtures.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
IDS="$ROOT/runs/fixture-ids.json"
ENVF="$ROOT/runs/.env.local"

if [[ ! -f "$ENVF" ]]; then
  echo "missing $ENVF — copy fixtures/env.example to runs/.env.local first" >&2
  return 1 2>/dev/null || exit 1
fi
# shellcheck disable=SC1090
set -a; source "$ENVF"; set +a

if [[ ! -f "$IDS" ]]; then
  echo "missing $IDS — run python3 scripts/prepare_fixtures.py first" >&2
  return 1 2>/dev/null || exit 1
fi

READY=$(python3 -c "import json; print(json.load(open('$IDS')).get('ready'))")
if [[ "$READY" != "True" && "$READY" != "true" ]]; then
  echo "fixtures not ready" >&2
  return 1 2>/dev/null || exit 1
fi

eval "$(python3 - "$IDS" <<'PY'
import json, sys
from pathlib import Path
ids = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
print(f"export BASE={ids['base_url']!r}")
print(f"export PUBLIC_BASE={ids.get('public_base_url', ids['base_url'])!r}")
print(f"export AG048_DB_NAME={ids['db']!r}")
print(f"export AG048_SUT_SHA={ids.get('sut_sha') or ''!r}")
for code, p in (ids.get("products") or {}).items():
    if "productId" in p:
        safe = code.replace("-", "_")
        print(f"export PID_{safe}={p['productId']!r}")
PY
)"

echo "AG-048 env ready: BASE=$BASE PUBLIC_BASE=$PUBLIC_BASE DB=$AG048_DB_NAME SUT=$AG048_SUT_SHA"
