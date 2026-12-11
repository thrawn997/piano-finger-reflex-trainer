#!/usr/bin/env python3
"""Cut a release: python3 tools/cut_release.py 2.30.0 ["One-line headline"]

Branches do not touch the version or docs/release-notes.md. Each pull request that changes what a
player sees adds one small file under docs/changes/. This gathers those files into the release
notes for the new version, removes them, and raises versionCode and versionName. Commit the result
on a branch of its own and merge it: the build on main then publishes the release.

With --check it changes nothing and fails if the notes and the version disagree, or a change file
is malformed. The pull request check runs that.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
GRADLE = ROOT / "app/build.gradle"
NOTES = ROOT / "docs/release-notes.md"
CHANGES = ROOT / "docs/changes"


def version():
    text = GRADLE.read_text()
    code = re.search(r"^\s*versionCode (\d+)\s*$", text, re.M)
    name = re.search(r'^\s*versionName "(\d+\.\d+\.\d+)"\s*$', text, re.M)
    if not code or not name:
        sys.exit("app/build.gradle: versionCode or versionName not found")
    return int(code.group(1)), name.group(1)


def changes():
    """The change files, oldest name first, each as its text. README.md there is the how-to, not a change."""
    found = []
    for path in sorted(CHANGES.glob("*.md")):
        if path.name == "README.md":
            continue
        text = path.read_text().strip()
        if not text:
            sys.exit(f"{path.relative_to(ROOT)} is empty")
        if text.startswith("<!--") or text.startswith("#"):
            sys.exit(f"{path.relative_to(ROOT)}: start with the change itself, not a heading or a comment")
        found.append((path, text))
    return found


def number(text):
    return tuple(int(part) for part in text.split("."))


def check():
    _, name = version()
    first = NOTES.read_text().splitlines()[0]
    if first != f"<!-- v{name} -->":
        sys.exit(f"docs/release-notes.md starts with {first!r} but app/build.gradle is at {name}. "
                 "Do not edit either on a branch: add a file under docs/changes/ instead.")
    print(f"v{name}: notes and version agree, {len(changes())} change(s) waiting for the next release")


def cut(new, headline):
    if not re.fullmatch(r"\d+\.\d+\.\d+", new):
        sys.exit("give the new version as X.Y.Z")
    code, old = version()
    if number(new) <= number(old):
        sys.exit(f"{new} is not above {old}: Android will not install a lower version over a higher one")
    waiting = changes()
    if not waiting:
        sys.exit("nothing under docs/changes/: there is nothing to release")
    lines = [f"<!-- v{new} -->"]
    if headline:
        lines += [headline, ""]
    for _, text in waiting:
        # One bullet per change; a change that runs to several lines keeps them, indented under its bullet.
        first, *rest = text.splitlines()
        lines.append("- " + first.removeprefix("- "))
        lines += ["  " + line if line else "" for line in rest]
    NOTES.write_text("\n".join(lines) + "\n")
    text = GRADLE.read_text()
    text = re.sub(r"^(\s*versionCode )\d+", lambda m: m.group(1) + str(code + 1), text, count=1, flags=re.M)
    text = re.sub(r'^(\s*versionName )"[^"]+"', lambda m: f'{m.group(1)}"{new}"', text, count=1, flags=re.M)
    GRADLE.write_text(text)
    for path, _ in waiting:
        path.unlink()
    print(f"v{new} (versionCode {code + 1}) from {len(waiting)} change(s). Review docs/release-notes.md, then commit and merge.")


if __name__ == "__main__":
    args = sys.argv[1:]
    if args == ["--check"]:
        check()
    elif 1 <= len(args) <= 2 and not args[0].startswith("-"):
        cut(args[0], args[1] if len(args) == 2 else "")
    else:
        sys.exit(__doc__)
