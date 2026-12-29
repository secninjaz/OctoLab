#!/usr/bin/env bash
# Prepares a release (#349): from the repository's root, scripts/prepare_release.sh X.Y.Z
# (or a hotfix's X.Y.Z.W, as in 1.6.8.1, #438)
# - app/build.gradle: versionName "X.Y.Z", versionCode one more
# - CHANGELOG.md: "## [Unreleased]" becomes "## [X.Y.Z] - <today>", a new empty one above it
# - metadata/en-US/changelogs/<versionCode>.txt: F-Droid's "What's new" (at most 500 characters)
# Commits, tags and pushes nothing: review the changes, then release as usual.
set -euo pipefail

usage() { echo "Usage: scripts/prepare_release.sh X.Y.Z (or X.Y.Z.W)" >&2; exit 1; }
die() { echo "prepare_release: $*" >&2; exit 1; }

[ $# -eq 1 ] || usage
VERSION=$1
[[ $VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+(\.[0-9]+)?$ ]] || die "'$VERSION' isn't X.Y.Z or X.Y.Z.W"
[ -f CHANGELOG.md ] && [ -f app/build.gradle ] && [ -f scripts/fdroid_changelog.py ] \
  || die "run it from the repository's root"

grep -q '^## \[Unreleased\]' CHANGELOG.md || die "CHANGELOG.md has no '## [Unreleased]'"
if grep -q "^## \[${VERSION//./\\.}\]" CHANGELOG.md; then
  die "CHANGELOG.md already has a '## [$VERSION]' section"
fi
# The Unreleased section's items: "- " lines up to the next "## ["
ITEMS=$(awk '/^## \[Unreleased\]/{f=1; next} f && /^## \[/{exit} f && /^- /{n++} END{print n+0}' CHANGELOG.md)
[ "$ITEMS" -gt 0 ] || die "'## [Unreleased]' in CHANGELOG.md has no items"

OLD_CODE=$(sed -n 's/^[[:space:]]*versionCode \([0-9]*\).*/\1/p' app/build.gradle | head -n1)
OLD_NAME=$(sed -n 's/^[[:space:]]*versionName "\([^"]*\)".*/\1/p' app/build.gradle | head -n1)
[ -n "$OLD_CODE" ] && [ -n "$OLD_NAME" ] || die "no versionCode/versionName in app/build.gradle"
CODE=$((OLD_CODE + 1))
TODAY=$(date +%F)

# The same patterns as the CI's build jobs
sed -i "s/versionName \"[^\"]*\"/versionName \"${VERSION}\"/" app/build.gradle
sed -i "s/versionCode [0-9]*/versionCode ${CODE}/" app/build.gradle

# "## [Unreleased]" -> a new empty one, then "## [X.Y.Z] - today"
awk -v v="$VERSION" -v d="$TODAY" '
  !done && /^## \[Unreleased\]/ { print; print ""; print "## [" v "] - " d; done=1; next }
  { print }' CHANGELOG.md > CHANGELOG.md.tmp
mv CHANGELOG.md.tmp CHANGELOG.md

FILE=$(python3 scripts/fdroid_changelog.py "$VERSION" "$CODE")
LEN=$(python3 -c 'import sys; print(len(open(sys.argv[1], encoding="utf-8").read()))' "$FILE")
[ "$LEN" -le 500 ] || die "$FILE has $LEN characters, F-Droid shows at most 500; undo with: git checkout app/build.gradle CHANGELOG.md && rm $FILE"

cat <<EOF
Prepared $VERSION:
  versionName $OLD_NAME -> $VERSION, versionCode $OLD_CODE -> $CODE (app/build.gradle)
  CHANGELOG.md: '## [$VERSION] - $TODAY' with $ITEMS item(s), a new empty '## [Unreleased]' above it
  F-Droid What's new: metadata/en-US/changelogs/$CODE.txt ($LEN characters):
----
$(cat "$FILE")
----
Next steps:
  1. Review: git diff; git status (the new metadata file is untracked)
  2. Commit the release as usual (signed), tag v$VERSION (signed) and push
  3. CI's check:release checks the tag first: python3 scripts/check_release.py v$VERSION
Nothing was committed, tagged or pushed.
EOF
