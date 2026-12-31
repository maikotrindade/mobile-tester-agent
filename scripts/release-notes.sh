#!/usr/bin/env bash
# Print the CHANGELOG.md section of the version in build.gradle.kts.
# With a tag, first check that the tag names that version.
# Usage: scripts/release-notes.sh [vX.Y.Z]

set -euo pipefail
cd "$(dirname "$0")/.."

fail() { echo "ERROR: $1" >&2; exit 1; }

version=$(sed -n 's/^version = "\(.*\)"$/\1/p' build.gradle.kts)
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?$ ]] ||
  fail "'$version' in build.gradle.kts is not a version like 1.2.3 or 1.2.3-rc.1"

if [ $# -gt 0 ] && [ "$1" != "v$version" ]; then
  fail "tag $1 does not match version $version in build.gradle.kts"
fi

# The section ends at the next version or at the link list.
notes=$(awk -v heading="## [$version]" '
  index($0, heading) == 1 { found = 1; next }
  found && /^(## |\[[^]]+\]: )/ { exit }
  found' CHANGELOG.md)
[[ $notes =~ [^[:space:]] ]] || fail "CHANGELOG.md has no notes under ## [$version]"

echo "$notes"
