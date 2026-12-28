#!/usr/bin/env bash
#
# Fan-out release notes from CHANGELOG.md to every distribution channel.
#
# Usage:
#   ./scripts/release_notes.sh [version]
#
# - With no argument, the version is taken from versionName in
#   app/build.gradle.kts.
# - Extracts the "## [<version>]" section from CHANGELOG.md.
# - Writes metadata/<locale>/changelogs/<versionCode>.txt (F-Droid, all locales).
# - Writes release-notes.txt at the repo root (paste into Play Console).
#
# Release ritual:
#   1. Bump versionCode/versionName in app/build.gradle.kts.
#   2. Add the "## [<version>] - <date>" section to CHANGELOG.md.
#   3. Run this script.
#   4. Commit the generated metadata/*/changelogs/<code>.txt files
#      (F-Droid reads them from the tag, so they must be committed first).
#   5. Tag and push, then paste release-notes.txt into wherever you publish
#      (Play Console release notes, GitHub release description, ...).

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BUILD_FILE="$REPO_ROOT/app/build.gradle.kts"
CHANGELOG="$REPO_ROOT/CHANGELOG.md"
NOTES_FILE="$REPO_ROOT/release-notes.txt"

VERSION_NAME="$(sed -n 's/.*versionName[[:space:]]*=[[:space:]]*"\([^"]*\)".*/\1/p' "$BUILD_FILE" | head -n1)"
VERSION_CODE="$(sed -n 's/.*versionCode[[:space:]]*=[[:space:]]*\([0-9]\+\).*/\1/p' "$BUILD_FILE" | head -n1)"

if [ -z "$VERSION_NAME" ] || [ -z "$VERSION_CODE" ]; then
    echo "ERROR: could not read versionName/versionCode from $BUILD_FILE" >&2
    exit 1
fi

VERSION="${1:-$VERSION_NAME}"

if [ "$VERSION" != "$VERSION_NAME" ]; then
    echo "ERROR: version '$VERSION' does not match versionName '$VERSION_NAME' in $BUILD_FILE." >&2
    echo "       Bump the version in the build file first, then re-run." >&2
    exit 1
fi

if [ ! -f "$CHANGELOG" ]; then
    echo "ERROR: $CHANGELOG not found." >&2
    exit 1
fi

# Extract everything between "## [<version>]" and the next "## [" heading.
# The closing bracket in the match prevents "1.2.1" from grabbing "1.2.12".
NOTES="$(awk -v ver="$VERSION" '
    index($0, "## [" ver "]") == 1 { found = 1; next }
    found && /^## \[/ { exit }
    found { print }
' "$CHANGELOG" | sed '/./,$!d')"

if [ -z "$NOTES" ]; then
    echo "WARNING: no '## [$VERSION]' section found in $CHANGELOG; using placeholder notes." >&2
    NOTES="Improvements and bug fixes in this version."
fi

for locale_dir in "$REPO_ROOT"/metadata/*/changelogs; do
    mkdir -p "$locale_dir"
    printf '%s\n' "$NOTES" > "$locale_dir/$VERSION_CODE.txt"
    echo "F-Droid -> ${locale_dir#$REPO_ROOT/}/$VERSION_CODE.txt"
done

printf '%s\n' "$NOTES" > "$NOTES_FILE"
echo "Notes   -> ${NOTES_FILE#$REPO_ROOT/} (paste into Play Console / GitHub release / any other channel)"