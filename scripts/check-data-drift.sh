#!/usr/bin/env bash
# Compares data/airports.json with airport-data-js, the source of truth.
# Exits 0 when they match, 1 when they differ and 2 when the check itself fails.
# Usage: scripts/check-data-drift.sh [git ref of airport-data-js, default main]
set -euo pipefail
ref="${1:-main}"
url="https://raw.githubusercontent.com/aashishvanand/airport-data-js/$ref/data/airports.json"
upstream=$(mktemp) || exit 2
trap 'rm -f "$upstream"' EXIT
curl --fail --silent --show-error --location --retry 3 --max-time 120 --output "$upstream" "$url" || exit 2

python3 -I - "$(dirname "$0")/../data/airports.json" "$upstream" "$ref" <<'PY'
import json
import sys

try:
    ours, theirs = (json.load(open(path, encoding="utf-8")) for path in sys.argv[1:3])
except (OSError, ValueError) as error:
    print(f"Could not read a dataset: {error}", file=sys.stderr)
    sys.exit(2)
for name, airports in (("data/airports.json", ours), ("airport-data-js", theirs)):
    if not (isinstance(airports, list) and airports and all(isinstance(a, dict) for a in airports)):
        print(f"{name} is not a list of airports.", file=sys.stderr)
        sys.exit(2)
if ours == theirs:
    print(f"data/airports.json matches airport-data-js@{sys.argv[3]} ({len(ours):,} airports).")
    sys.exit(0)

def rows(airports):
    return {json.dumps(airport, sort_keys=True) for airport in airports}

print(f"data/airports.json differs from airport-data-js@{sys.argv[3]}:")
print(f"- airports: {len(ours):,} here, {len(theirs):,} there")
print(f"- records there that are new or changed: {len(rows(theirs) - rows(ours)):,}")
sys.exit(1)
PY
