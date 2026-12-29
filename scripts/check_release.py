#!/usr/bin/env python3
"""Checks that a release tag has what a release needs (#349), before anything is built.

For a release tag vX.Y.Z, or a hotfix's vX.Y.Z.W (#438):
- app/build.gradle's versionName is X.Y.Z (X.Y.Z.W);
- CHANGELOG.md has a "## [X.Y.Z]" (or "## [X.Y.Z.W]") section with items;
- metadata/en-US/changelogs/<versionCode>.txt (F-Droid's "What's new") is there and is what
  fdroid_changelog.py makes from that section;
- versionCode is greater than the previous release's (the previous vX.Y.Z or vX.Y.Z.W tag's
  build.gradle, read with git; v1.6.8.1's previous is v1.6.8; skipped when there's none or
  git can't show it).

Changes nothing. Exits 1 on any failure, after listing them all.

Usage: check_release.py vX.Y.Z | vX.Y.Z.W
"""
import os
import re
import subprocess
import sys

sys.dont_write_bytecode = True  # no __pycache__ in scripts/
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import fdroid_changelog  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TAG = re.compile(r"^v(\d+)\.(\d+)\.(\d+)(?:\.(\d+))?$")  # a hotfix's fourth part (#438)
CODE = re.compile(r"versionCode (\d+)")
NAME = re.compile(r'versionName "([^"]*)"')


def git(*args):
    """git's output, or None when git or the history isn't available."""
    try:
        return subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True,
                              check=True).stdout
    except (OSError, subprocess.CalledProcessError):
        return None


def version_of(match):
    """A TAG match as a 4-number tuple; X.Y.Z is X.Y.Z.0, so v1.6.8 < v1.6.8.1 < v1.6.9."""
    return tuple(int(part or 0) for part in match.groups())


def previous_release(version):
    """The highest vX.Y.Z or vX.Y.Z.W tag below this version, or None."""
    tags = git("tag", "--list", "v*")
    if tags is None:
        return None
    older = []
    for tag in tags.split():
        m = TAG.match(tag)
        if m and version_of(m) < version:
            older.append((version_of(m), tag))
    return max(older)[1] if older else None


def main():
    if len(sys.argv) != 2 or not TAG.match(sys.argv[1]):
        sys.exit(__doc__)
    tag = sys.argv[1]
    version = tag[1:]
    errors = []

    def ok(message):
        print("OK   " + message)

    def fail(message):
        print("FAIL " + message)
        errors.append(message)

    with open(os.path.join(ROOT, "app", "build.gradle"), encoding="utf-8") as f:
        gradle = f.read()
    name, code = NAME.search(gradle), CODE.search(gradle)
    if not name or not code:
        sys.exit("FAIL app/build.gradle has no versionName or versionCode")
    name, code = name.group(1), int(code.group(1))

    if name == version:
        ok('versionName "%s" in app/build.gradle' % name)
    else:
        fail('app/build.gradle has versionName "%s", the tag is %s' % (name, tag))

    # The section, and what fdroid_changelog.py makes from it
    expected = None
    try:
        expected = fdroid_changelog.whats_new(version)
        ok("CHANGELOG.md has a section for %s" % version)
    except SystemExit as e:  # no section, or an empty one
        fail("CHANGELOG.md: %s (run scripts/prepare_release.sh)" % e.code)

    path = os.path.join("metadata", "en-US", "changelogs", "%d.txt" % code)
    if not os.path.isfile(os.path.join(ROOT, path)):
        fail("%s (F-Droid's What's new) is missing: python3 scripts/fdroid_changelog.py %s %d"
             % (path, version, code))
    elif expected is not None:
        with open(os.path.join(ROOT, path), encoding="utf-8") as f:
            actual = f.read()
        if actual == expected:
            ok("%s matches the changelog (%d characters)" % (path, len(actual)))
        else:
            fail("%s differs from CHANGELOG.md's section; regenerate it: "
                 "python3 scripts/fdroid_changelog.py %s %d" % (path, version, code))

    previous = previous_release(version_of(TAG.match(tag)))
    old = git("show", "%s:app/build.gradle" % previous) if previous else None
    old_code = CODE.search(old) if old else None
    if not previous:
        print("SKIP no earlier release tag found, versionCode not compared")
    elif not old_code:
        print("SKIP can't read %s's app/build.gradle, versionCode not compared" % previous)
    elif code > int(old_code.group(1)):
        ok("versionCode %d > %s's %s" % (code, previous, old_code.group(1)))
    else:
        fail("versionCode %d isn't greater than %s's %s" % (code, previous, old_code.group(1)))

    if errors:
        print("\n%s isn't ready for release: %d problem(s) above." % (tag, len(errors)))
        sys.exit(1)
    print("\n%s is ready for release." % tag)


if __name__ == "__main__":
    main()
