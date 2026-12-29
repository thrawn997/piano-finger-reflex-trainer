#!/usr/bin/env python3
"""Partitions unit test classes into balanced shards for parallel CI jobs.

Pure-JVM tests (no Robolectric) run together in ~3s inside the lint-and-build job.
Robolectric tests are weighted by measured CI runtime (with a heuristic fallback
for unmeasured classes) and balanced across N parallel CI shards via capped LPT
bin-packing so each shard runs in a single worker JVM with minimal tail time.

Usage:
    python3 tools/test_shards.py --verify 8
    python3 tools/test_shards.py --gradle-args jvm
    python3 tools/test_shards.py --gradle-args robo 0 8
    python3 tools/test_shards.py --has-panels robo 2 8
"""
import argparse
import os
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TEST_ROOT = ROOT / "app" / "src" / "test"
PANEL_TEST = "com.pianoreflex.trainer.SpatialPanelRenderTest"

# Measured CI durations (seconds) so heavy UI/studio classes are balanced evenly across shards.
KNOWN_SECONDS = {
    "SpatialDockTest": 33.2,
    "SpatialDrillsTest": 20.6,
    "SpatialPanelRenderTest": 20.3,
    "KeyboardMemoryTest": 19.1,
    "BlackKeyLogTest": 17.3,
    "AlignmentReplayHarnessTest": 16.8,
    "GuideAtTheKeysTest": 16.1,
    "MixedReviewUiTest": 14.5,
    "SpatialGamesTest": 14.5,
    "RhythmViewTest": 13.2,
    "SpokenPromptsTest": 13.2,
    "StudioSafeStartTest": 13.2,
    "PianoStrikeEffectsTest": 12.2,
    "MelodyDrillTest": 11.9,
    "SongRoadTest": 8.6,
    "HumPitchMonitorTest": 6.3,
    "ClosingTest": 5.8,
    "PictureCheckTest": 5.1,
    "KeyLightsTest": 4.0,
    "LessonPathScreenTest": 3.5,
    "ProgressPageTest": 1.7,
    "SongBrowserTest": 1.3,
    "CrashLeadUpLogTest": 1.1,
    "StudioModelsTest": 0.6,
    "RoundTallyTest": 0.2,
    "CoachingSummaryTest": 0.1,
    "StaffCoachTest": 0.1,
    "SongSignTest": 0.1,
}

PKG_RE = re.compile(r"^\s*package\s+([\w.]+)", re.M)
CLASS_RE = re.compile(r"(?:^|\s)class\s+(\w+)\b")
TEST_RE = re.compile(r"@Test\b")


def robo_weight(stem, text, size):
    if stem in KNOWN_SECONDS:
        return KNOWN_SECONDS[stem]
    if any(token in text for token in ("MainActivity", "AtThePiano", "SpatialStudio")):
        return max(3.0, size / 1500.0)
    return max(1.0, size / 4000.0)


def discover():
    """Returns (jvm_classes, robo_classes), each a list of (weight, fqcn)."""
    jvm, robo = [], []
    paths = sorted(list(TEST_ROOT.rglob("*.java")) + list(TEST_ROOT.rglob("*.kt")))
    for path in paths:
        text = path.read_text(encoding="utf-8")
        if not TEST_RE.search(text):
            continue
        pkg_match = PKG_RE.search(text)
        pkg = pkg_match.group(1) if pkg_match else ""
        stem = path.stem
        classes = CLASS_RE.findall(text)
        if stem not in classes:
            sys.exit(
                f"{path.relative_to(ROOT)}: contains @Test but no top-level class named {stem!r} "
                f"(found {classes}); rename the file or class so CI sharding cannot miss it"
            )
        fqcn = f"{pkg}.{stem}" if pkg else stem
        size = path.stat().st_size
        if "RobolectricTestRunner" in text:
            robo.append((robo_weight(stem, text, size), fqcn))
        else:
            jvm.append((size, fqcn))
    # Sort descending by weight, breaking ties deterministically by class name.
    jvm.sort(key=lambda item: (-item[0], item[1]))
    robo.sort(key=lambda item: (-item[0], item[1]))
    return jvm, robo


def robo_shards(robo, total):
    """Balances Robolectric classes across `total` shards with capped LPT bin-packing."""
    if total < 1:
        sys.exit("shard total must be >= 1")
    buckets = [[] for _ in range(total)]
    loads = [0.0] * total
    cap = (len(robo) + total - 1) // total
    for weight, fqcn in robo:
        slot = min(
            (i for i in range(total) if len(buckets[i]) < cap),
            key=lambda i: (loads[i], len(buckets[i]), i),
        )
        buckets[slot].append(fqcn)
        loads[slot] += weight
    return buckets


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--verify", type=int, metavar="N", help="verify every @Test file is covered across jvm + N Robolectric shards")
    parser.add_argument("--gradle-args", action="store_true", help="emit one token per line: --tests\\n<fqcn>")
    parser.add_argument("--has-panels", action="store_true", help="print true/false for whether SpatialPanelRenderTest is in this shard")
    parser.add_argument("kind", nargs="?", choices=["jvm", "robo"], help="bucket kind")
    parser.add_argument("index", nargs="?", type=int, help="0-based Robolectric shard index")
    parser.add_argument("total", nargs="?", type=int, help="total number of Robolectric shards")
    args = parser.parse_args()

    jvm, robo = discover()

    if args.verify is not None:
        buckets = robo_shards(robo, args.verify)
        all_assigned = [fqcn for _, fqcn in jvm] + [fqcn for b in buckets for fqcn in b]
        if len(all_assigned) != len(set(all_assigned)):
            sys.exit("duplicate test class across shards")
        expected = {fqcn for _, fqcn in jvm} | {fqcn for _, fqcn in robo}
        if set(all_assigned) != expected:
            sys.exit("shard coverage mismatch")
        if PANEL_TEST not in expected:
            sys.exit(f"expected {PANEL_TEST} in discovered tests")
        panel_shard = next(i for i, b in enumerate(buckets) if PANEL_TEST in b)
        print(
            f"Verified {len(expected)} test classes: {len(jvm)} pure-JVM + {len(robo)} Robolectric "
            f"across {args.verify} shards ({', '.join(str(len(b)) for b in buckets)}); "
            f"SpatialPanelRenderTest in shard {panel_shard}"
        )
        return

    if args.kind == "jvm":
        selected = [fqcn for _, fqcn in jvm]
    elif args.kind == "robo":
        if args.index is None or args.total is None:
            parser.error("robo requires INDEX and TOTAL")
        if not (0 <= args.index < args.total):
            parser.error(f"index {args.index} out of range for total {args.total}")
        selected = robo_shards(robo, args.total)[args.index]
    else:
        parser.print_help(sys.stderr)
        sys.exit(2)

    if args.has_panels:
        print("true" if PANEL_TEST in selected else "false")
        return

    if args.gradle_args:
        for fqcn in selected:
            print("--tests")
            print(fqcn)
    else:
        for fqcn in selected:
            print(fqcn)


if __name__ == "__main__":
    main()
