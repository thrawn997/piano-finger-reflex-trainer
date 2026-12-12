#!/usr/bin/env python3
"""Lists what to look at on the glasses: every `needs-glasses` pull request merged since a tag.

Under its "On the glasses" heading a pull request may put one question to the person, on a line starting
`Ask:` (or `Ask (important):`), and says what the diagnostic log should show on lines starting `Log:`.
The questions come first, the important ones at the top. Steps written any other way are listed last.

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
ASK = re.compile(r"^\**ask\s*(\(\s*important\s*\))?\s*:\**\s*(.*\S)\s*$", re.IGNORECASE)
LOG = re.compile(r"^\**log\s*:\**\s*(.*\S)\s*$", re.IGNORECASE)
SHOWN = 5  # questions put to the person before the rest are set aside as "further"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "docs", "device-checklist.md")
QUESTIONS_OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "assets", "device-questions.json")


def get(path):
    request = urllib.request.Request("https://api.github.com/repos/%s/%s" % (REPO, path),
                                     headers={"Accept": "application/vnd.github+json", "User-Agent": "device-checklist"})
    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
    if token:
        request.add_header("Authorization", "Bearer " + token)
    with urllib.request.urlopen(request, timeout=30) as answer:
        return json.load(answer)


def merged_pulls(since=None):
    """Every merged pull request, newest first. Stops early once updated_at falls at or before `since`."""
    found = []
    page = 1
    while True:
        batch = get("pulls?state=closed&sort=updated&direction=desc&per_page=100&page=%d" % page)
        found += [p for p in batch if p.get("merged_at")]
        if len(batch) < 100 or (since and batch and (batch[-1].get("updated_at") or "") <= since):
            return found
        page += 1


def steps(body):
    """The steps under the pull request's "On the glasses" heading, and what it says before them."""
    lines = (body or "").replace("\r\n", "\n").split("\n")
    start = next((i for i, line in enumerate(lines) if HEADING.match(line.strip())), None)
    if start is None:
        return [], []
    notes, found = [], []
    running = False  # whether the last line was part of a step, so the next may carry it on
    for line in lines[start + 1:]:
        if NEXT_HEADING.match(line.strip()):
            break
        step = STEP.match(line)
        if step:
            found.append(step.group(1))
        elif ASK.match(line.strip()) or LOG.match(line.strip()):
            found.append(line.strip())  # a question or a log check written without a bullet
        elif line.strip() and running:
            found[-1] += " " + line.strip()  # a step that runs on to the next line
        elif line.strip() and not found:
            notes.append(line.strip())
        running = bool(line.strip()) and bool(found) and (running or bool(step) or bool(ASK.match(line.strip()) or LOG.match(line.strip())))
    return notes, found


def sort_steps(found):
    """Splits a pull request's steps into (questions, log checks, other steps). A question is (important, text)."""
    asks, logs, other = [], [], []
    for step in found:
        ask, log = ASK.match(step), LOG.match(step)
        if ask:
            asks.append((bool(ask.group(1)), ask.group(2)))
        elif log:
            logs.append(log.group(1))
        else:
            other.append(step)
    return asks, logs, other


def link(pull):
    return "[#%d](%s)" % (pull["number"], pull["html_url"])


def checklist(tag, since, pulls):
    wanted = [p for p in pulls if p["merged_at"] > since
              and (LABEL in [label["name"] for label in p.get("labels", [])] or steps(p.get("body"))[1])]
    wanted.sort(key=lambda p: p["merged_at"])
    questions, checks, older = [], [], []
    for pull in wanted:
        asks, logs, other = sort_steps(steps(pull.get("body"))[1])
        questions += [(important, text, pull) for important, text in asks]
        checks += [(text, pull) for text in logs]
        if other or not (asks or logs):
            older.append((pull, other))
    questions.sort(key=lambda q: not q[0])  # important first; otherwise oldest first, as gathered
    out = ["# What to look at on the glasses",
           "",
           "From every pull request merged since %s that needs the glasses. "
           "Written by `python3 tools/device_checklist.py %s --write`: run it again rather than editing this." % (tag, tag),
           "",
           "%d pull request(s). Nothing here has been tried on the device unless a person says so in the pull request." % len(wanted),
           "",
           "## Questions for the person",
           ""]
    if not questions:
        out.append("None yet.")
    for important, text, pull in questions[:SHOWN]:
        out.append("- [ ] %s%s (%s)" % ("**Important.** " if important else "", text, link(pull)))
    if len(questions) > SHOWN:
        out += ["", "### Further questions, if there is time", ""]
        out += ["- [ ] %s (%s)" % (text, link(pull)) for _, text, pull in questions[SHOWN:]]
    out += ["", "## For an agent to find in the diagnostic log", ""]
    if not checks:
        out.append("None yet.")
    out += ["- [ ] %s (%s)" % (text, link(pull)) for text, pull in checks]
    if older:
        out += ["", "## Steps written before the one-question rule", "",
                "%d pull request(s), %d step(s). These were not narrowed to one question each." % (len(older), sum(len(o) for _, o in older)),
                ""]
    for pull, other in older:
        out.append("### %s %s" % (link(pull), pull["title"]))
        out.append("")
        out.append("Merged %s." % pull["merged_at"][:10])
        out.append("")
        if not other:
            out.append("- [ ] This pull request lists no steps. Read it and try what it changed.")
        for step in other:
            out.append("- [ ] " + step)
        out.append("")
    return "\n".join(out).rstrip() + "\n", wanted


def gather_questions(since, pulls, limit=SHOWN):
    """Returns up to `limit` bundled device questions from merged PRs since `since`, important first then oldest first."""
    wanted = [p for p in pulls if p.get("merged_at") and p["merged_at"] > since
              and (LABEL in [label["name"] for label in p.get("labels", [])] or steps(p.get("body"))[1])]
    wanted.sort(key=lambda p: p["merged_at"])
    gathered = []
    seen_prs = set()
    for pull in wanted:
        pr_num = pull.get("number")
        if not isinstance(pr_num, int) or pr_num <= 0 or pr_num in seen_prs:
            continue
        asks, _, _ = sort_steps(steps(pull.get("body"))[1])
        if not asks:
            continue
        important, text = asks[0]
        seen_prs.add(pr_num)
        gathered.append({"pr": pr_num, "important": bool(important), "question": text})
    gathered.sort(key=lambda q: not q["important"])  # stable: important first, oldest first within each group
    return gathered[:limit]


def write_questions(path, release, questions):
    """Writes the bundled in-app device questions asset as UTF-8 JSON."""
    parent = os.path.dirname(os.path.abspath(path))
    if parent:
        os.makedirs(parent, exist_ok=True)
    payload = {"release": release or "", "questions": list(questions)}
    with open(path, "w", encoding="utf-8") as out:
        json.dump(payload, out, indent=2, ensure_ascii=False)
        out.write("\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("tag", help="the last version that was tried on the glasses, such as v2.29.0")
    parser.add_argument("--write", action="store_true", help="write docs/device-checklist.md instead of printing")
    parser.add_argument("--write-questions", nargs="?", const=QUESTIONS_OUT, metavar="PATH",
                        help="write the in-app JSON asset of up to %d Ask: questions (default: app/src/main/assets/device-questions.json)" % SHOWN)
    parser.add_argument("--release", default="", help="release version recorded inside the questions asset (with --write-questions)")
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
        pulls = merged_pulls(since)
    if args.write_questions:
        bundled = gather_questions(since, pulls)
        write_questions(args.write_questions, args.release, bundled)
        print("Wrote %s: %d question(s) since %s" % (args.write_questions, len(bundled), args.tag))
    if args.write or not args.write_questions:
        text, wanted = checklist(args.tag, since, pulls)
        if args.write:
            with open(OUT, "w", encoding="utf-8") as out:
                out.write(text)
            print("Wrote docs/device-checklist.md: %d pull request(s) since %s" % (len(wanted), args.tag))
        elif not args.write_questions:
            sys.stdout.write(text)


if __name__ == "__main__":
    main()
