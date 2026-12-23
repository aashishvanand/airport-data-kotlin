#!/usr/bin/env bash
# Prints the CHANGELOG.md section of a version, without its heading. Fails if there is none.
# Usage: scripts/changelog-section.sh 2.0.0
set -euo pipefail
version="${1:?usage: changelog-section.sh VERSION}"
section=$(awk -v heading="## [$version]" '
  index($0, "## [") == 1 { inside = (index($0, heading) == 1); next }
  inside { print }
' "$(dirname "$0")/../CHANGELOG.md")
if [[ -z "${section//[[:space:]]/}" ]]; then
  echo "CHANGELOG.md has no entry for $version" >&2
  exit 1
fi
printf '%s\n' "$section"
