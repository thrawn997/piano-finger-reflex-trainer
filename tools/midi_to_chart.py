#!/usr/bin/env python3
"""Converts a Standard MIDI File (.mid) into a single-note SongChart entry for Piano Finger Reflex Trainer.

Plain Python 3, no external dependencies.

Examples:
    python3 tools/midi_to_chart.py --info path/to/piece.mid
    python3 tools/midi_to_chart.py path/to/piece.mid --id my-piece --title "My Piece" --composer "Composer"
    python3 tools/midi_to_chart.py --check app/src/main/kotlin/com/pianoreflex/trainer/ConcertSongs.kt
"""
import argparse
import math
import os
import re
import struct
import sys

PITCH_NAMES_SHARP = ["C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B", "C+"]
PITCH_NAMES_FLAT = ["C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B", "C+"]
PITCH_MAP = {
    "C": 0, "C#": 1, "Db": 1, "D": 2, "D#": 3, "Eb": 3, "E": 4,
    "F": 5, "F#": 6, "Gb": 6, "G": 7, "G#": 8, "Ab": 8, "A": 9,
    "A#": 10, "Bb": 10, "B": 11, "C+": 12,
}
METERS = {
    "COMMON": (4, 2, 8),
    "WALTZ": (3, 2, 6),
    "JIG": (2, 3, 6),
}
ID_RE = re.compile(r"^[a-z0-9]+(?:-[a-z0-9]+)*$")


def read_vlq(data, pos):
    val = 0
    while True:
        b = data[pos]
        pos += 1
        val = (val << 7) | (b & 0x7F)
        if not (b & 0x80):
            return val, pos


def parse_midi(path):
    with open(path, "rb") as f:
        data = f.read()
    if data[0:4] != b"MThd":
        raise ValueError(f"{path}: not a MIDI file (missing MThd header)")
    hlen = struct.unpack(">I", data[4:8])[0]
    fmt, ntrks, division = struct.unpack(">HHH", data[8:14])
    if division & 0x8000:
        raise ValueError(f"{path}: SMPTE time division is not supported")
    pos = 8 + hlen
    tempos = []
    time_sigs = []
    tracks = []
    for t in range(ntrks):
        if data[pos:pos + 4] != b"MTrk":
            raise ValueError(f"{path}: missing MTrk at track {t}")
        tlen = struct.unpack(">I", data[pos + 4:pos + 8])[0]
        end = pos + 8 + tlen
        p = pos + 8
        tick = 0
        running = 0
        name = ""
        active = {}
        notes = []
        while p < end:
            delta, p = read_vlq(data, p)
            tick += delta
            st = data[p]
            if st & 0x80:
                p += 1
                if st < 0xF0:
                    running = st
            else:
                st = running
            if st == 0xFF:
                mtype = data[p]
                p += 1
                mlen, p = read_vlq(data, p)
                mdata = data[p:p + mlen]
                p += mlen
                if mtype == 0x03 and not name:
                    name = mdata.decode("latin1", errors="replace").strip()
                elif mtype == 0x51 and mlen == 3:
                    us = (mdata[0] << 16) | (mdata[1] << 8) | mdata[2]
                    if us > 0:
                        tempos.append((tick, 60_000_000.0 / us))
                elif mtype == 0x58 and mlen >= 2:
                    time_sigs.append((tick, mdata[0], 2 ** mdata[1]))
            elif st in (0xF0, 0xF7):
                mlen, p = read_vlq(data, p)
                p += mlen
            else:
                cmd = st & 0xF0
                ch = st & 0x0F
                d1 = data[p]
                p += 1
                d2 = 0
                if cmd not in (0xC0, 0xD0):
                    d2 = data[p]
                    p += 1
                if cmd == 0x90 and d2 > 0:
                    if (ch, d1) in active:
                        s_tick, s_vel = active.pop((ch, d1))
                        if tick > s_tick:
                            notes.append((s_tick, tick - s_tick, d1, s_vel, ch))
                    active[(ch, d1)] = (tick, d2)
                elif cmd == 0x80 or (cmd == 0x90 and d2 == 0):
                    if (ch, d1) in active:
                        s_tick, s_vel = active.pop((ch, d1))
                        if tick > s_tick:
                            notes.append((s_tick, tick - s_tick, d1, s_vel, ch))
        for (ch, pitch), (s_tick, s_vel) in active.items():
            notes.append((s_tick, max(1, tick - s_tick), pitch, s_vel, ch))
        notes.sort(key=lambda n: (n[0], -n[2]))
        tracks.append({"index": t, "name": name, "notes": notes})
        pos = end
    return {"format": fmt, "ppq": division, "tempos": tempos, "time_sigs": time_sigs, "tracks": tracks}


def note_name(midi):
    names = ["C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"]
    return f"{names[midi % 12]}{midi // 12 - 1}"


def detect_meter(time_sigs):
    if not time_sigs:
        return "COMMON"
    _, num, den = time_sigs[0]
    if (num, den) in ((3, 4), (3, 8)):
        return "WALTZ"
    if (num, den) in ((6, 8), (12, 8)):
        return "JIG"
    return "COMMON"


def pick_melody_track(tracks):
    candidates = [t for t in tracks if t["notes"] and any(n[4] != 9 for n in t["notes"])]
    if not candidates:
        raise ValueError("MIDI contains no melodic note tracks")
    # Prefer the non-drum track with highest median pitch and substantial note count.
    max_count = max(len(t["notes"]) for t in candidates)
    def score(t):
        pitches = sorted(n[2] for n in t["notes"] if n[4] != 9)
        med = pitches[len(pitches) // 2]
        density = min(1.0, len(pitches) / max(1.0, max_count * 0.25))
        return med + 12.0 * density
    return max(candidates, key=score)["index"]


def extract_monophonic(notes, ppq, grid_scale=1.0):
    """Quantizes note onsets/durations onto an eighth-note grid, one note per step.

    Where several notes fall on a step, the one that starts nearest to it is kept, and the highest of
    those that start together. So a grace note or a sixteenth before the beat does not take the place of
    the note on the beat. What this cannot tell apart is still yours to check against the score: a trill
    written out in the file, and a lower voice that moves while the melody holds.
    """
    eighth_ticks = (ppq / 2.0) / grid_scale
    by_onset = {}
    for s_tick, d_tick, pitch, vel, ch in notes:
        if ch == 9:
            continue
        pos = int(round(s_tick / eighth_ticks))
        dur = max(1, int(round(d_tick / eighth_ticks)))
        off = abs(s_tick - pos * eighth_ticks)
        if pos not in by_onset or (off, -pitch) < (by_onset[pos][2], -by_onset[pos][0]):
            by_onset[pos] = (pitch, dur, off)
    ordered = sorted(by_onset.items())
    result = []
    for i, (pos, (pitch, dur, _)) in enumerate(ordered):
        if i + 1 < len(ordered):
            gap = ordered[i + 1][0] - pos
            dur = max(1, min(dur, gap))
        result.append((pos, dur, pitch))
    return result


def choose_transpose(mono, explicit=None):
    if explicit is not None:
        return explicit
    pitches = [p for _, _, p in mono]
    best_shift = 0
    best_cost = None
    # Try every semitone shift so melody fits cleanly inside 0..12 (C..C+).
    min_p, max_p = min(pitches), max(pitches)
    for shift in range(-max_p, 13 - min_p):
        out_of_range = 0
        black_keys = 0
        span_penalty = 0
        for p in pitches:
            q = p + shift
            if q < 0 or q > 12:
                out_of_range += 1
            folded = fold_to_octave(q)
            if folded in (1, 3, 6, 8, 10):
                black_keys += 1
        # Strongly prefer zero notes out of 0..12, then fewer black keys, then centering in 0..12.
        low = min(p + shift for p in pitches)
        high = max(p + shift for p in pitches)
        if low < 0:
            span_penalty += -low
        if high > 12:
            span_penalty += high - 12
        cost = (out_of_range, span_penalty, black_keys, abs((low + high) / 2.0 - 6.0))
        if best_cost is None or cost < best_cost:
            best_cost = cost
            best_shift = shift
    return best_shift


def fold_to_octave(semitone):
    """Folds a semitone outside 0..12 into 0..12 by octaves, keeping upper C as 12 when coming from above."""
    if 0 <= semitone <= 12:
        return semitone
    if semitone > 12:
        while semitone > 12:
            semitone -= 12
        return semitone
    while semitone < 0:
        semitone += 12
    return semitone


def prefer_flats(semitones):
    # If the melody uses Bb (10) or Eb (3) more than F# (6) / C# (1), spell accidentals with flats.
    flats = sum(1 for s in semitones if s in (1, 3, 8, 10))
    sharps = sum(1 for s in semitones if s in (1, 6))
    return flats >= sharps


def format_token(symbol, length):
    return symbol if length == 2 else f"{symbol}{length}"


def build_bars(mono, meter_name, pickup=0, max_bars=None, skip_bars=0, use_flats=None):
    _, _, bar_eighths = METERS[meter_name]
    if not mono:
        raise ValueError("No notes extracted")
    # Shift start so first note aligns with bar 0 (or pickup).
    first_pos = mono[0][0]
    offset = skip_bars * bar_eighths
    # Keep relative alignment within the bar if first_pos > 0 and skip_bars == 0.
    base_pos = offset if skip_bars > 0 else (first_pos // bar_eighths) * bar_eighths
    if pickup > 0 and skip_bars == 0:
        # Align the very first note to the start of the pickup bar.
        base_pos = first_pos

    # Build timeline of (rel_pos, dur, semitone).
    events = []
    for pos, dur, semi in mono:
        rel = pos - base_pos
        if rel < 0:
            continue
        events.append((rel, dur, semi))
    if not events:
        raise ValueError("No notes remaining after skip_bars")

    last_end = max(rel + dur for rel, dur, _ in events)
    # Round total length up to a full multiple of bar_eighths (taking pickup into account).
    if pickup == 0:
        total_bars = max(1, math.ceil(last_end / bar_eighths))
        if max_bars is not None:
            total_bars = min(total_bars, max_bars)
        bar_bounds = [(b * bar_eighths, (b + 1) * bar_eighths) for b in range(total_bars)]
    else:
        body = max(0, last_end - pickup)
        full_bars = math.ceil(body / bar_eighths)
        rem_bar = bar_eighths - pickup
        # End with a complementary final bar of length (bar_eighths - pickup) so total eighths % bar_eighths == 0.
        if max_bars is not None:
            full_bars = min(full_bars, max(0, max_bars - 1))
        bar_bounds = [(0, pickup)]
        cur = pickup
        for _ in range(max(0, full_bars - 1)):
            bar_bounds.append((cur, cur + bar_eighths))
            cur += bar_eighths
        bar_bounds.append((cur, cur + rem_bar))

    total_eighths = bar_bounds[-1][1]
    events = [(rel, min(dur, total_eighths - rel), semi) for rel, dur, semi in events if rel < total_eighths]
    names = PITCH_NAMES_FLAT if (use_flats if use_flats is not None else prefer_flats([s for _, _, s in events])) else PITCH_NAMES_SHARP

    # Fill each bar cleanly; notes crossing barlines are trimmed at the barline so every bar sums cleanly.
    bar_strings = []
    ev_idx = 0
    for b_start, b_end in bar_bounds:
        tokens = []
        cursor = b_start
        while ev_idx < len(events) and events[ev_idx][0] < b_start:
            ev_idx += 1
        while ev_idx < len(events) and events[ev_idx][0] < b_end:
            rel, dur, semi = events[ev_idx]
            if rel > cursor:
                tokens.append(format_token("R", rel - cursor))
                cursor = rel
            if ev_idx + 1 < len(events):
                next_rel = events[ev_idx + 1][0]
                dur = min(dur, next_rel - rel)
            seg_dur = max(1, min(dur, b_end - cursor))
            tokens.append(format_token(names[semi], seg_dur))
            cursor += seg_dur
            ev_idx += 1
        if cursor < b_end:
            tokens.append(format_token("R", b_end - cursor))
        bar_strings.append(" ".join(tokens))
    return bar_strings, total_eighths


def validate_chart_string(title, bpm, bars_str, meter_name="COMMON", pickup=0):
    beats, epb, bar_eighths = METERS[meter_name]
    if bpm <= 0:
        raise ValueError(f"{title}: invalid bpm {bpm}")
    if not (0 <= pickup < bar_eighths):
        raise ValueError(f"{title}: invalid pickup {pickup} for {meter_name}")
    measures = bars_str.split("|")
    pos = 0
    notes = []
    for i, measure in enumerate(measures):
        start = pos
        for token in measure.strip().split():
            m = re.match(r"^([A-Ga-gR][#b+]?)(\d*)$", token)
            if not m:
                raise ValueError(f"{title}: invalid token {token!r}")
            sym, digits = m.group(1), m.group(2)
            length = 2 if not digits else int(digits)
            if length <= 0:
                raise ValueError(f"{title}: invalid duration in {token!r}")
            if sym != "R":
                if sym not in PITCH_MAP:
                    raise ValueError(f"{title}: unknown pitch {sym!r}")
                notes.append((PITCH_MAP[sym], pos, length))
            pos += length
        if pickup == 0:
            expected = bar_eighths
        elif i == 0:
            expected = pickup
        elif i == len(measures) - 1:
            expected = bar_eighths - pickup
        else:
            expected = bar_eighths
        if pos - start != expected:
            raise ValueError(f"{title}: bar {i + 1} ending at eighth {pos} has {pos - start} eighths, needs {expected}")
    if not notes:
        raise ValueError(f"{title}: chart has no notes")
    if notes[0][1] != 0:
        raise ValueError(f"{title}: first note starts at eighth {notes[0][1]}, must start at 0 (use pickup instead of a leading rest)")
    if pos % bar_eighths != 0:
        raise ValueError(f"{title}: total eighths {pos} not divisible by {bar_eighths}")
    # Also verify 4-bar phrase splitting has no empty phrase (matches SongChart.parts and SongRunTest).
    phrase = 4 * bar_eighths
    count = pos // phrase + (1 if pos % phrase >= phrase // 2 else 0)
    parts = 0
    if count >= 2:
        cuts = [range(idx * phrase, pos if idx == count - 1 else (idx + 1) * phrase) for idx in range(count)]
        inside = [[n for n in notes if n[1] in cut] for cut in cuts]
        if any(not p for p in inside):
            raise ValueError(f"{title}: has an empty 4-bar phrase (no notes in one of its parts)")
        parts = len(cuts)
    elif pos >= 6 * bar_eighths:
        raise ValueError(f"{title}: {pos // bar_eighths} bars must split into parts")
    return {"notes": len(notes), "eighths": pos, "bars": pos // bar_eighths, "lanes": len({n[0] for n in notes}), "parts": parts}


def check_kotlin_file(path, seen_ids=None):
    text = open(path, encoding="utf-8").read()
    # Extract SongChart(...) calls (supporting concatenated Kotlin string literals).
    pattern = re.compile(r'SongChart\(\s*"([^"]+)"\s*,\s*"([^"]+)"\s*,\s*"([^"]+)"\s*,\s*(\d+)\s*,\s*(.*?)\)\s*(?:,|\n\s*\))', re.S)
    found = 0
    ids = seen_ids if seen_ids is not None else set()
    for m in pattern.finditer(text):
        cid, title, composer, bpm_s, rest = m.groups()
        if not ID_RE.match(cid):
            raise ValueError(f"{path}: invalid id {cid!r}")
        if cid in ids:
            raise ValueError(f"{path}: duplicate id {cid!r}")
        ids.add(cid)
        # Collect quoted string literals concatenated with +
        strings = re.findall(r'"([^"]*)"', rest)
        bars_str = "".join(strings)
        meter = "COMMON"
        mm = re.search(r"SongMeter\.(COMMON|WALTZ|JIG)", rest)
        if mm:
            meter = mm.group(1)
        pickup = 0
        pm = re.search(r"pickup\s*=\s*(\d+)", rest)
        if pm:
            pickup = int(pm.group(1))
        info = validate_chart_string(title, int(bpm_s), bars_str, meter, pickup)
        five = all(PITCH_MAP[re.match(r"^([A-G][#b+]?)", tok).group(1)] in (0, 2, 4, 5, 7)
                   for tok in bars_str.replace("|", " ").split() if not tok.startswith("R"))
        first_pitch = next(PITCH_MAP[re.match(r"^([A-G][#b+]?)", tok).group(1)]
                           for tok in bars_str.replace("|", " ").split() if not tok.startswith("R"))
        has_opening = "opening" in rest
        if not five and first_pitch not in (0, 2, 4, 5, 7) and not has_opening:
            raise ValueError(f"{path}: {title} starts on semitone {first_pitch} (outside C-G) and needs opening = R to L")
        found += 1
        print(f"  OK  {cid:36s} {info['bars']:2d} bars, {info['notes']:3d} notes, {info['lanes']:2d} lanes, {info['parts']} parts")
    print(f"Checked {found} SongChart entries in {path}: all valid.")


def suggest_opening(first_semitone):
    if first_semitone <= 2:
        return (1, 5)
    if first_semitone <= 4:
        return (2, 4)
    if first_semitone <= 7:
        return (3, 3)
    if first_semitone <= 9:
        return (4, 2)
    return (5, 1)


def main():
    ap = argparse.ArgumentParser(description="Convert MIDI (.mid) to Piano Reflex SongChart format or validate charts.")
    ap.add_argument("input", nargs="?", help="Path to .mid file (or Kotlin file with --check)")
    ap.add_argument("--info", action="store_true", help="Inspect MIDI tracks, tempo, time signature, and pitch ranges")
    ap.add_argument("--check", nargs="+", help="Validate SongChart definitions in Kotlin source file(s)")
    ap.add_argument("--track", type=int, default=None, help="Track index to extract melody from")
    ap.add_argument("--meter", choices=["COMMON", "WALTZ", "JIG"], default=None)
    ap.add_argument("--bpm", type=int, default=None)
    ap.add_argument("--pickup", type=int, default=0, help="Pickup duration in eighths")
    ap.add_argument("--skip-bars", type=int, default=0, help="Bars to skip from start")
    ap.add_argument("--max-bars", type=int, default=None, help="Maximum bars to output")
    ap.add_argument("--transpose", type=int, default=None, help="Semitones to transpose (default: auto)")
    ap.add_argument("--grid-scale", type=float, default=1.0, help="Grid scale (2.0 maps 16ths to eighths)")
    ap.add_argument("--id", default="untitled")
    ap.add_argument("--title", default="Untitled")
    ap.add_argument("--composer", default="Unknown")
    args = ap.parse_args()

    if args.check:
        seen = set()
        for path in args.check:
            check_kotlin_file(path, seen)
        print(f"Total unique SongChart entries verified: {len(seen)}")
        return

    if not args.input:
        ap.error("provide a .mid file or --check FILE")

    midi = parse_midi(args.input)
    if args.info:
        print(f"File: {args.input} (format {midi['format']}, ppq={midi['ppq']})")
        print(f"Tempos: {[(t, round(b, 1)) for t, b in midi['tempos'][:6]]}")
        print(f"Time signatures: {midi['time_sigs'][:6]}")
        for tr in midi["tracks"]:
            notes = tr["notes"]
            if not notes:
                print(f"  Track {tr['index']}: '{tr['name']}' (0 notes)")
                continue
            pitches = [n[2] for n in notes]
            print(f"  Track {tr['index']}: '{tr['name']}' ({len(notes)} notes, {note_name(min(pitches))}..{note_name(max(pitches))})")
        return

    track_idx = args.track if args.track is not None else pick_melody_track(midi["tracks"])
    notes = midi["tracks"][track_idx]["notes"]
    mono = extract_monophonic(notes, midi["ppq"], args.grid_scale)
    shift = choose_transpose(mono, args.transpose)
    folded = [(pos, dur, fold_to_octave(p + shift)) for pos, dur, p in mono]
    out_count = sum(1 for _, _, p in mono if not (0 <= p + shift <= 12))
    meter = args.meter or detect_meter(midi["time_sigs"])
    bpm = args.bpm or (int(round(midi["tempos"][0][1] * args.grid_scale)) if midi["tempos"] else 100)
    bar_strings, total_eighths = build_bars(folded, meter, pickup=args.pickup, max_bars=args.max_bars, skip_bars=args.skip_bars)
    bars_str = " | ".join(bar_strings)
    info = validate_chart_string(args.title, bpm, bars_str, meter, args.pickup)
    opening = suggest_opening(folded[0][2])

    print(f"// Track {track_idx}, transpose={shift:+d} st, folded={out_count}/{len(mono)} notes, {info}")
    opts = []
    if meter != "COMMON":
        opts.append(f"SongMeter.{meter}")
    if args.pickup:
        opts.append(f"pickup = {args.pickup}")
    opts.append(f"opening = {opening[0]} to {opening[1]}")
    opt_str = (", " + ", ".join(opts)) if opts else ""
    print(f'SongChart("{args.id}", "{args.title}", "{args.composer}", {bpm},')
    for i in range(0, len(bar_strings), 4):
        chunk = " | ".join(bar_strings[i:i + 4])
        suffix = ' | " +' if i + 4 < len(bar_strings) else f'"{opt_str}),'
        print(f'  "{chunk}{suffix}')


if __name__ == "__main__":
    main()
