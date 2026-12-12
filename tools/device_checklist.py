#!/usr/bin/env python3
"""Lists what to look at on the glasses: every `needs-glasses` pull request merged since a tag.

Plain Python 3, no external dependencies. Reads the public repository through the GitHub API.

Examples:
    python3 tools/device_checklist.py v2.29.0
    python3 tools/device_checklist.py v2.29.0 --write          # writes docs/device-checklist.md
    python3 tools/device_checklist.py v2.29.0 --json pulls.json  # from a saved API answer, for trying it offline

Set GITHUB_TOKEN if the API says you have asked too often.
"""
import argparse
import json
import os
import re
import sys
import urllib.request

REPO = "thrawn997/piano-finger-reflex-trainer"
LABEL = "needs-glasses"
HEADING = re.compile(r"^(#{1,6}\s*|\*\*)\s*on the glasses\b.*$", re.IGNORECASE)
NEXT_HEADING = re.compile(r"^(#{1,6}\s+\S|\*\*[^*]+\*\*\s*$)")
STEP = re.compile(r"^\s*(?:\d+[.)]|[-*•])\s+(?:\[[ xX]\]\s*)?(.*\S)\s*$")
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "docs", "device-checklist.md")


def get(path):
    request = urllib.request.Request("https://api.github.com/repos/%s/%s" % (REPO, path),
                                     headers={"Accept": "application/vnd.github+json", "User-Agent": "device-checklist"})
    token = os.environ.get("GITHUB_TOKEN")
    if token:
        request.add_header("Authorization", "Bearer " + token)
    with urllib.request.urlopen(request, timeout=30) as answer:
        return json.load(answer)


def merged_pulls():
    """Every merged pull request, newest first. Stops at the first page that comes back short."""
    found = []
    page = 1
    while True:
        batch = get("pulls?state=closed&sort=updated&direction=desc&per_page=100&page=%d" % page)
        found += [p for p in batch if p.get("merged_at")]
        if len(batch) < 100:
            return found
        page += 1


def steps(body):
    """The steps under the pull request's "On the glasses" heading, and what it says before them."""
    lines = (body or "").replace("\r\n", "\n").split("\n")
    start = next((i for i, line in enumerate(lines) if HEADING.match(line.strip())), None)
    if start is None:
        return [], []
    notes, found = [], []
    for line in lines[start + 1:]:
        if NEXT_HEADING.match(line.strip()):
            break
        step = STEP.match(line)
        if step:
            found.append(step.group(1))
        elif line.strip() and found:
            found[-1] += " " + line.strip()  # a step that runs on to the next line
        elif line.strip():
            notes.append(line.strip())
    return notes, found


def checklist(tag, since, pulls):
    wanted = [p for p in pulls if p["merged_at"] > since
              and (LABEL in [label["name"] for label in p.get("labels", [])] or steps(p.get("body"))[1])]
    wanted.sort(key=lambda p: p["merged_at"])
    out = ["# What to look at on the glasses",
           "",
           "Every pull request merged since %s that needs a person to wear the glasses, oldest first. "
           "Written by `python3 tools/device_checklist.py %s --write`: run it again rather than editing this." % (tag, tag),
           "",
           "%d to look at. Nothing here has been tried on the device unless a person says so in the pull request." % len(wanted),
           ""]
    for pull in wanted:
        notes, found = steps(pull.get("body"))
        out.append("## [#%d](%s) %s" % (pull["number"], pull["html_url"], pull["title"]))
        out.append("")
        out.append("Merged %s." % pull["merged_at"][:10])
        out.append("")
        if not found:
            out.append("- [ ] This pull request lists no steps. Read it and try what it changed.")
        for step in found:
            out.append("- [ ] " + step)
        out.append("")
    return "\n".join(out).rstrip() + "\n", wanted


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("tag", help="the last version that was tried on the glasses, such as v2.29.0")
    parser.add_argument("--write", action="store_true", help="write docs/device-checklist.md instead of printing")
    parser.add_argument("--json", help="read pull requests from this file instead of the API")
    parser.add_argument("--since", help="with --json: the time of the tag, such as 2026-12-11T18:40:00Z")
    args = parser.parse_args()
    if args.json:
        if not args.since:
            parser.error("--json needs --since")
        with open(args.json, encoding="utf-8") as saved:
            pulls, since = json.load(saved), args.since
    else:
        try:
            since = get("commits/" + args.tag)["commit"]["committer"]["date"]
        except Exception as problem:  # an unknown tag, or no network
            sys.exit("Could not read %s from GitHub: %s" % (args.tag, problem))
        pulls = merged_pulls()
    text, wanted = checklist(args.tag, since, pulls)
    if args.write:
        with open(OUT, "w", encoding="utf-8") as out:
            out.write(text)
        print("Wrote docs/device-checklist.md: %d pull request(s) since %s" % (len(wanted), args.tag))
    else:
        sys.stdout.write(text)


if __name__ == "__main__":
    main()
