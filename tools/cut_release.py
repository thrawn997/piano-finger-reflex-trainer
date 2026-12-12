#!/usr/bin/env python3
"""Cut a release: python3 tools/cut_release.py 2.30.0 ["One-line headline"]

Branches do not touch the version or docs/release-notes.md. Each pull request that changes what a
player sees adds one small file under docs/changes/. This gathers those files into the release
notes for the new version, removes them, bundles up to five device questions from merged
`needs-glasses` pull requests into app/src/main/assets/device-questions.json, and raises
versionCode and versionName. Commit the result on a branch of its own and merge it: the build on
main then publishes the release.

With --check it changes nothing and fails if the notes and the version disagree, or a change file
or bundled questions file is malformed. The pull request check runs that.
"""
import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
GRADLE = ROOT / "app/build.gradle"
NOTES = ROOT / "docs/release-notes.md"
CHANGES = ROOT / "docs/changes"
QUESTIONS_ASSET = ROOT / "app/src/main/assets/device-questions.json"

sys.path.insert(0, str(Path(__file__).resolve().parent))
import device_checklist  # noqa: E402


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


def check_questions_asset():
    if not QUESTIONS_ASSET.exists():
        return
    try:
        data = json.loads(QUESTIONS_ASSET.read_text(encoding="utf-8"))
    except Exception as e:
        sys.exit(f"{QUESTIONS_ASSET.relative_to(ROOT)} is not valid JSON: {e}")
    if not isinstance(data, dict) or not isinstance(data.get("questions"), list):
        sys.exit(f"{QUESTIONS_ASSET.relative_to(ROOT)}: expected a JSON object with a 'questions' list")
    questions = data["questions"]
    if len(questions) > device_checklist.SHOWN:
        sys.exit(f"{QUESTIONS_ASSET.relative_to(ROOT)}: has {len(questions)} questions (max {device_checklist.SHOWN})")
    for i, item in enumerate(questions):
        if (not isinstance(item, dict) or not isinstance(item.get("pr"), int) or item["pr"] <= 0
                or not isinstance(item.get("question"), str) or not item["question"].strip()):
            sys.exit(f"{QUESTIONS_ASSET.relative_to(ROOT)}: malformed question at index {i}")


def check():
    _, name = version()
    first = NOTES.read_text().splitlines()[0]
    if first != f"<!-- v{name} -->":
        sys.exit(f"docs/release-notes.md starts with {first!r} but app/build.gradle is at {name}. "
                 "Do not edit either on a branch: add a file under docs/changes/ instead.")
    check_questions_asset()
    print(f"v{name}: notes and version agree, {len(changes())} change(s) waiting for the next release")


def bundle_questions(new, old, since_tag=None, pulls_json=None, since_iso=None):
    tag = since_tag or f"v{old}"
    if pulls_json:
        if not since_iso:
            sys.exit("--questions-json requires --since")
        with open(pulls_json, encoding="utf-8") as saved:
            pulls = json.load(saved)
        since = since_iso
    else:
        try:
            since = device_checklist.get("commits/" + tag)["commit"]["committer"]["date"]
            pulls = device_checklist.merged_pulls(since)
        except Exception as problem:
            print(f"Warning: could not fetch device questions since {tag} ({problem}); bundling 0 questions.", file=sys.stderr)
            device_checklist.write_questions(str(QUESTIONS_ASSET), new, [])
            return 0
    bundled = device_checklist.gather_questions(since, pulls)
    device_checklist.write_questions(str(QUESTIONS_ASSET), new, bundled)
    return len(bundled)


def cut(new, headline, since_tag=None, pulls_json=None, since_iso=None):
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
    bundled = bundle_questions(new, old, since_tag=since_tag, pulls_json=pulls_json, since_iso=since_iso)
    for path, _ in waiting:
        path.unlink()
    print(f"v{new} (versionCode {code + 1}) from {len(waiting)} change(s), {bundled} device question(s) bundled. "
          "Review docs/release-notes.md, then commit and merge.")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="verify version, release notes, changes, and questions asset")
    parser.add_argument("--since-tag", help="tag to gather device questions since (default: previous version vX.Y.Z)")
    parser.add_argument("--questions-json", help="read pull requests from this JSON file instead of GitHub")
    parser.add_argument("--since", help="with --questions-json: ISO timestamp of the previous release")
    parser.add_argument("version", nargs="?", help="new version as X.Y.Z")
    parser.add_argument("headline", nargs="?", default="", help="optional one-line release headline")
    args = parser.parse_args()
    if args.check:
        check()
    elif args.version:
        cut(args.version, args.headline, since_tag=args.since_tag, pulls_json=args.questions_json, since_iso=args.since)
    else:
        parser.print_help(sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()
