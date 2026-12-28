#!/usr/bin/env python3
"""Converts a Standard MIDI File (.mid) into a single-note or two-hand SongChart entry
for Piano Finger Reflex Trainer, and validates/audits Kotlin song catalog files.

Plain Python 3, no external dependencies.

Examples:
    python tools/midi_to_chart.py --info path/to/piece.mid
    python tools/midi_to_chart.py path/to/piece.mid --id my-piece --title "My Piece" --composer "Composer"
    python tools/midi_to_chart.py path/to/piece.mid --two-hands --id my-duet --title "My Duet" --composer "Composer"
    python tools/midi_to_chart.py --check --audit app/src/main/kotlin/com/pianoreflex/trainer/SongChart.kt app/src/main/kotlin/com/pianoreflex/trainer/ConcertSongs.kt app/src/main/kotlin/com/pianoreflex/trainer/ExpandedSongs.kt app/src/main/kotlin/com/pianoreflex/trainer/TwoHandSongs.kt
"""
import argparse
import math
import re
import struct
import sys

PITCH_NAMES_SHARP = ["C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B", "C+"]
PITCH_NAMES_FLAT = ["C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B", "C+"]
DISPLAY_NAMES = [
    "C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B",
    "C+", "C#+", "D+", "Eb+", "E+", "F+", "F#+", "G+", "Ab+", "A+", "Bb+", "B+",
]
PITCH_MAP = {
    "C": 0, "C#": 1, "Db": 1, "D": 2, "D#": 3, "Eb": 3, "E": 4,
    "F": 5, "F#": 6, "Gb": 6, "G": 7, "G#": 8, "Ab": 8, "A": 9,
    "A#": 10, "Bb": 10, "B": 11,
    "C+": 12, "C#+": 13, "Db+": 13, "D+": 14, "D#+": 15, "Eb+": 15, "E+": 16,
    "F+": 17, "F#+": 18, "Gb+": 18, "G+": 19, "G#+": 20, "Ab+": 20,
    "A+": 21, "A#+": 22, "Bb+": 22, "B+": 23,
}
METERS = {
    "COMMON": (4, 2, 8),
    "WALTZ": (3, 2, 6),
    "JIG": (2, 3, 6),
}
FINGER_KEYS = (0, 2, 4, 5, 7)
BLACK_PCS = {1, 3, 6, 8, 10}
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
    tempos.sort(key=lambda x: x[0])
    time_sigs.sort(key=lambda x: x[0])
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


def detect_bpm(tempos, meter_name, time_sigs=None):
    if not tempos:
        return 100
    quarter_bpm = tempos[0][1]
    if meter_name == "JIG":
        return int(round(quarter_bpm * 2.0 / 3.0))
    if time_sigs and (time_sigs[0][1], time_sigs[0][2]) == (3, 8):
        return int(round(quarter_bpm * 2.0))
    return int(round(quarter_bpm))


def _matches_hand_name(name, words):
    low = (name or "").lower()
    tokens = set(re.split(r"[^a-z0-9]+", low))
    return any(w in tokens or w in low for w in words)


def pick_melody_track(tracks):
    candidates = [t for t in tracks if t["notes"] and any(n[4] != 9 for n in t["notes"])]
    if not candidates:
        raise ValueError("MIDI contains no melodic note tracks")
    max_count = max(len(t["notes"]) for t in candidates)

    def score(t):
        pitches = sorted(n[2] for n in t["notes"] if n[4] != 9)
        med = pitches[len(pitches) // 2]
        density = min(1.0, len(pitches) / max(1.0, max_count * 0.25))
        name_bonus = 6.0 if _matches_hand_name(t["name"], ("right", "rh", "treble", "melody", "soprano", "upper")) else 0.0
        return med + 12.0 * density + name_bonus

    return max(candidates, key=score)["index"]


def pick_two_hand_tracks(tracks, left_idx=None, right_idx=None, split_midi=60):
    candidates = [t for t in tracks if t["notes"] and any(n[4] != 9 for n in t["notes"])]
    if not candidates:
        raise ValueError("MIDI contains no melodic note tracks")
    by_idx = {t["index"]: t for t in tracks}
    if left_idx is not None and right_idx is not None:
        if left_idx == right_idx:
            notes = [n for n in by_idx[left_idx]["notes"] if n[4] != 9]
            return split_single_track(notes, split_midi)
        return (
            [n for n in by_idx[left_idx]["notes"] if n[4] != 9],
            [n for n in by_idx[right_idx]["notes"] if n[4] != 9],
        )
    if len(candidates) == 1:
        return split_single_track([n for n in candidates[0]["notes"] if n[4] != 9], split_midi)

    lh_named = [t for t in candidates if _matches_hand_name(t["name"], ("left", "lh", "bass", "lower"))]
    rh_named = [t for t in candidates if _matches_hand_name(t["name"], ("right", "rh", "treble", "upper", "melody", "soprano"))]
    if lh_named and rh_named:
        l_tr = max(lh_named, key=lambda t: len(t["notes"]))
        r_candidates = [t for t in rh_named if t["index"] != l_tr["index"]]
        if r_candidates:
            r_tr = max(r_candidates, key=lambda t: len(t["notes"]))
            return (
                [n for n in l_tr["notes"] if n[4] != 9],
                [n for n in r_tr["notes"] if n[4] != 9],
            )

    top_two = sorted(candidates, key=lambda t: (-len(t["notes"]), t["index"]))[:2]
    avg_a = sum(n[2] for n in top_two[0]["notes"] if n[4] != 9) / max(1, len(top_two[0]["notes"]))
    avg_b = sum(n[2] for n in top_two[1]["notes"] if n[4] != 9) / max(1, len(top_two[1]["notes"]))
    l_tr, r_tr = (top_two[0], top_two[1]) if avg_a < avg_b else (top_two[1], top_two[0])
    return (
        [n for n in l_tr["notes"] if n[4] != 9],
        [n for n in r_tr["notes"] if n[4] != 9],
    )


def split_single_track(notes, split_midi=60):
    left = [n for n in notes if n[2] < split_midi]
    right = [n for n in notes if n[2] >= split_midi]
    if left and right:
        return left, right
    pitches = sorted(n[2] for n in notes)
    med = pitches[len(pitches) // 2]
    left = [n for n in notes if n[2] < med]
    right = [n for n in notes if n[2] >= med]
    if left and right:
        return left, right
    return [n for n in notes if n[2] <= med], [n for n in notes if n[2] > med]


def extract_monophonic(notes, ppq, grid_scale=1.0, pick_highest=True):
    """Quantizes note onsets/durations onto the grid, one note per step."""
    step_ticks = (ppq / 2.0) / grid_scale
    by_onset = {}
    for s_tick, d_tick, pitch, vel, ch in notes:
        if ch == 9:
            continue
        pos = int(round(s_tick / step_ticks))
        dur = max(1, int(round(d_tick / step_ticks)))
        off = abs(s_tick - pos * step_ticks)
        tie = -pitch if pick_highest else pitch
        if pos not in by_onset or (off, tie) < (by_onset[pos][2], (-by_onset[pos][0] if pick_highest else by_onset[pos][0])):
            by_onset[pos] = (pitch, dur, off)
    ordered = sorted(by_onset.items())
    result = []
    for i, (pos, (pitch, dur, _)) in enumerate(ordered):
        if i + 1 < len(ordered):
            gap = ordered[i + 1][0] - pos
            dur = max(1, min(dur, gap))
        result.append((pos, dur, pitch))
    return result


def extract_polyphonic(notes, ppq, grid_scale=1.0):
    """Quantizes note onsets/durations onto the grid, keeping simultaneous pitches as chords."""
    step_ticks = (ppq / 2.0) / grid_scale
    by_onset = {}
    for s_tick, d_tick, pitch, vel, ch in notes:
        if ch == 9:
            continue
        pos = int(round(s_tick / step_ticks))
        dur = max(1, int(round(d_tick / step_ticks)))
        by_onset.setdefault(pos, {})[pitch] = max(dur, by_onset.get(pos, {}).get(pitch, 0))
    ordered = sorted(by_onset.items())
    result = []
    for i, (pos, p_map) in enumerate(ordered):
        gap = (ordered[i + 1][0] - pos) if i + 1 < len(ordered) else None
        pitches = sorted(p_map.keys())
        dur = max(p_map.values())
        if gap is not None:
            dur = max(1, min(dur, gap))
        result.append((pos, dur, tuple(pitches)))
    return result


def choose_transpose(mono, explicit=None, max_pitch=12):
    if explicit is not None:
        return explicit
    pitches = [p for _, _, p in mono]
    best_shift = 0
    best_cost = None
    min_p, max_p = min(pitches), max(pitches)
    for shift in range(-max_p, (max_pitch + 1) - min_p):
        out_of_range = 0
        black_keys = 0
        span_penalty = 0
        for p in pitches:
            q = p + shift
            if q < 0 or q > max_pitch:
                out_of_range += 1
            if (q % 12) in BLACK_PCS:
                black_keys += 1
        low = min(p + shift for p in pitches)
        high = max(p + shift for p in pitches)
        if low < 0:
            span_penalty += -low
        if high > max_pitch:
            span_penalty += high - max_pitch
        cost = (out_of_range, span_penalty, black_keys, abs((low + high) / 2.0 - max_pitch / 2.0))
        if best_cost is None or cost < best_cost:
            best_cost = cost
            best_shift = shift
    return best_shift


def _extract_pitches(events):
    out = []
    for _, _, p in events:
        if isinstance(p, tuple):
            out.extend(p)
        else:
            out.append(p)
    return out


def choose_two_hand_shift(left_events, right_events, explicit=None):
    if explicit is not None:
        return explicit % 12
    lp = _extract_pitches(left_events)
    rp = _extract_pitches(right_events)
    best_t = 0
    best_cost = None
    for t in range(12):
        # Best octave fit for each hand independently in 0..11
        def fit_hand(ps):
            best = None
            min_p, max_p = min(ps) + t, max(ps) + t
            for k in range((0 - max_p) // 12 - 1, (11 - min_p) // 12 + 2):
                d = t + 12 * k
                out = sum(1 for p in ps if not (0 <= p + d <= 11))
                ex = sum(max(0, -(p + d)) + max(0, (p + d) - 11) for p in ps)
                lo = min(p + d for p in ps)
                hi = max(p + d for p in ps)
                c = (out, ex, abs((lo + hi) - 11))
                if best is None or c < best:
                    best = c
            return best
        lf = fit_hand(lp)
        rf = fit_hand(rp)
        blacks = sum(1 for p in lp + rp if ((p + t) % 12) in BLACK_PCS)
        cost = (lf[0] + rf[0], lf[1] + rf[1], blacks, min(t, 12 - t), lf[2] + rf[2])
        if best_cost is None or cost < best_cost:
            best_cost = cost
            best_t = t
    return best_t


def fold_to_range(semitone, max_pitch=12):
    if 0 <= semitone <= max_pitch:
        return semitone
    while semitone > max_pitch:
        semitone -= 12
    while semitone < 0:
        semitone += 12
    return semitone


def prefer_flats(semitones):
    flats = sum(1 for s in semitones if (s % 12) in (1, 3, 8, 10))
    sharps = sum(1 for s in semitones if (s % 12) in (1, 6))
    return flats >= sharps


def format_token(symbol, length, default_len=2):
    return symbol if length == default_len else f"{symbol}{length}"


def pitch_symbol(semitone, use_flats):
    names = PITCH_NAMES_FLAT if use_flats else PITCH_NAMES_SHARP
    if semitone < 12:
        return names[semitone]
    if semitone == 12:
        return "C+"
    return names[semitone - 12] + "+"


def build_bars(events, meter_name, pickup=0, max_bars=None, skip_bars=0, use_flats=None, subdivision=1):
    _, _, base_bar = METERS[meter_name]
    bar_units = base_bar * subdivision
    default_len = 2 * subdivision
    if not events:
        raise ValueError("No notes extracted")
    first_pos = events[0][0]
    offset = skip_bars * bar_units
    base_pos = offset if skip_bars > 0 else (first_pos // bar_units) * bar_units
    if pickup > 0 and skip_bars == 0:
        base_pos = first_pos

    shifted = [(pos - base_pos, dur, p) for pos, dur, p in events if pos - base_pos >= 0]
    if not shifted:
        raise ValueError("No notes remaining after skip_bars")

    return _format_events_to_bars(shifted, bar_units, default_len, pickup, max_bars, use_flats)


def _format_events_to_bars(events, bar_units, default_len, pickup, max_bars, use_flats):
    last_end = max(rel + dur for rel, dur, _ in events)
    if pickup == 0:
        total_bars = max(1, math.ceil(last_end / bar_units))
        if max_bars is not None:
            total_bars = min(total_bars, max_bars)
        bar_bounds = [(b * bar_units, (b + 1) * bar_units) for b in range(total_bars)]
    else:
        body = max(0, last_end - pickup)
        full_bars = max(1, math.ceil(body / bar_units))
        rem_bar = bar_units - pickup
        if max_bars is not None:
            full_bars = min(full_bars, max(0, max_bars - 1))
        bar_bounds = [(0, pickup)]
        cur = pickup
        for _ in range(max(0, full_bars - 1)):
            bar_bounds.append((cur, cur + bar_units))
            cur += bar_units
        bar_bounds.append((cur, cur + rem_bar))

    total_units = bar_bounds[-1][1]
    clipped = [(rel, min(dur, total_units - rel), p) for rel, dur, p in events if rel < total_units]
    all_ps = _extract_pitches(clipped)
    if use_flats is None:
        use_flats = prefer_flats(all_ps)

    bar_strings = []
    ev_idx = 0
    for b_start, b_end in bar_bounds:
        tokens = []
        cursor = b_start
        while ev_idx < len(clipped) and clipped[ev_idx][0] < b_start:
            ev_idx += 1
        while ev_idx < len(clipped) and clipped[ev_idx][0] < b_end:
            rel, dur, p = clipped[ev_idx]
            if rel > cursor:
                tokens.append(format_token("R", rel - cursor, default_len))
                cursor = rel
            if ev_idx + 1 < len(clipped):
                dur = min(dur, clipped[ev_idx + 1][0] - rel)
            seg_dur = max(1, min(dur, b_end - cursor))
            if isinstance(p, tuple):
                uniq = sorted(set(p))
                if len(uniq) == 1:
                    sym = pitch_symbol(uniq[0], use_flats)
                    tokens.append(format_token(sym, seg_dur, default_len))
                else:
                    inner = " ".join(pitch_symbol(x, use_flats) for x in uniq)
                    tokens.append(f"({inner})" if seg_dur == default_len else f"({inner}){seg_dur}")
            else:
                sym = pitch_symbol(p, use_flats)
                tokens.append(format_token(sym, seg_dur, default_len))
            cursor += seg_dur
            ev_idx += 1
        if cursor < b_end:
            tokens.append(format_token("R", b_end - cursor, default_len))
        bar_strings.append(" ".join(tokens))
    return bar_strings, total_units


def tokenize_bar(title, measure):
    tokens = []
    s = measure.strip()
    i = 0
    while i < len(s):
        while i < len(s) and s[i].isspace():
            i += 1
        if i >= len(s):
            break
        if s[i] == "(":
            close = s.find(")", i + 1)
            if close <= i + 1:
                raise ValueError(f"{title}: unclosed or empty chord in {measure!r}")
            end = close + 1
            while end < len(s) and not s[end].isspace():
                end += 1
            tokens.append(s[i:end])
            i = end
        else:
            j = i
            while j < len(s) and not s[j].isspace():
                j += 1
            tokens.append(s[i:j])
            i = j
    return tokens


def parse_voice_notes(title, bars_str, meter_name="COMMON", pickup=0, subdivision=1, max_pitch=12):
    beats, epb, base_bar = METERS[meter_name]
    bar_units = base_bar * subdivision
    default_len = 2 * subdivision
    if not (0 <= pickup < bar_units):
        raise ValueError(f"{title}: invalid pickup {pickup} for {meter_name} sub={subdivision}")
    measures = bars_str.split("|")
    pos = 0
    notes = []
    for i, measure in enumerate(measures):
        start = pos
        for token in tokenize_bar(title, measure):
            if token.startswith("("):
                close = token.index(")")
                inside = token[1:close].strip().split()
                if len(inside) < 2:
                    raise ValueError(f"{title}: chord {token!r} needs at least two notes")
                digits = token[close + 1:]
                if digits and not digits.isdigit():
                    raise ValueError(f"{title}: invalid duration in {token!r}")
                length = default_len if not digits else int(digits)
                if length <= 0:
                    raise ValueError(f"{title}: invalid duration in {token!r}")
                seen_p = set()
                for sym in inside:
                    if sym not in PITCH_MAP:
                        raise ValueError(f"{title}: unknown pitch {sym!r} in {token!r}")
                    p = PITCH_MAP[sym]
                    if not (0 <= p <= max_pitch):
                        raise ValueError(f"{title}: pitch {sym} ({p}) outside 0..{max_pitch} in {token!r}")
                    if p in seen_p:
                        raise ValueError(f"{title}: duplicate pitch {sym} in {token!r}")
                    seen_p.add(p)
                    notes.append((p, pos, length))
                pos += length
            else:
                m = re.match(r"^([A-Ga-gR][#b]?\+?)(\d*)$", token)
                if not m:
                    raise ValueError(f"{title}: invalid token {token!r}")
                sym, digits = m.group(1), m.group(2)
                length = default_len if not digits else int(digits)
                if length <= 0:
                    raise ValueError(f"{title}: invalid duration in {token!r}")
                if sym != "R":
                    if sym not in PITCH_MAP:
                        raise ValueError(f"{title}: unknown pitch {sym!r}")
                    p = PITCH_MAP[sym]
                    if not (0 <= p <= max_pitch):
                        raise ValueError(f"{title}: pitch {sym} ({p}) outside 0..{max_pitch}")
                    notes.append((p, pos, length))
                pos += length
        if pickup == 0:
            expected = bar_units
        elif i == 0:
            expected = pickup
        elif i == len(measures) - 1:
            expected = bar_units - pickup
        else:
            expected = bar_units
        if pos - start != expected:
            raise ValueError(f"{title}: bar {i + 1} ending at tick {pos} has {pos - start} ticks, needs {expected}")
    if pos % bar_units != 0:
        raise ValueError(f"{title}: total ticks {pos} not divisible by {bar_units}")
    return notes, pos


def _check_bpm(title, bpm, meter_name, subdivision):
    if bpm <= 0:
        raise ValueError(f"{title}: invalid bpm {bpm}")
    # Match SongRunTest: reach = straightTimeFor(subdivision).coerceIn(WINDOW=150, FAR_MS=350) <= straightTimeFor(subdivision)+1
    # straightTimeFor(subdivision) = 60000 / (bpm * epb) >= 150  => bpm <= 400 / epb
    _, epb, _ = METERS[meter_name]
    max_bpm = 400 // epb
    if bpm > max_bpm:
        raise ValueError(f"{title}: bpm {bpm} exceeds {max_bpm} for {meter_name} (reach < WINDOW=150ms)")


def _check_no_overlaps(label, notes, total):
    free = 0
    onset = -1
    for p, s, ln in notes:
        if ln < 1:
            raise ValueError(f"{label}: note with length {ln} at tick {s}")
        if s != onset:
            if s < free:
                raise ValueError(f"{label}: overlapping notes at tick {s} (previous ends {free})")
            onset = s
            free = s + ln
        else:
            free = max(free, s + ln)
    if free > total:
        raise ValueError(f"{label}: note extends to {free} past end {total}")


def validate_chart_string(
    title, bpm, bars_str, meter_name="COMMON", pickup=0,
    subdivision=1, two_octaves=False, left_bars=None, right_bars=None,
):
    _check_bpm(title, bpm, meter_name, subdivision)
    _, _, base_bar = METERS[meter_name]
    bar_units = base_bar * subdivision
    two_hands = left_bars is not None and right_bars is not None
    if two_hands:
        ln, l_len = parse_voice_notes(f"{title} (left)", left_bars, meter_name, pickup, subdivision, max_pitch=11)
        rn, r_len = parse_voice_notes(f"{title} (right)", right_bars, meter_name, pickup, subdivision, max_pitch=11)
        if l_len != r_len:
            raise ValueError(f"{title}: left ({l_len}) and right ({r_len}) tick lengths differ")
        if not ln or not rn:
            raise ValueError(f"{title}: both hands must have notes")
        _check_no_overlaps(f"{title} (left)", ln, l_len)
        _check_no_overlaps(f"{title} (right)", rn, r_len)
        total = l_len
        rn_off = [(p + 12, s, ln_) for p, s, ln_ in rn]
        all_notes = sorted([(p, s, ln_, "L") for p, s, ln_ in ln] + [(p, s, ln_, "R") for p, s, ln_ in rn_off], key=lambda x: (x[1], x[0]))
        if all_notes[0][1] != 0:
            raise ValueError(f"{title}: first note starts at tick {all_notes[0][1]}, must start at 0")
    else:
        max_pitch = 23 if two_octaves else 12
        notes, total = parse_voice_notes(title, bars_str, meter_name, pickup, subdivision, max_pitch=max_pitch)
        if not notes:
            raise ValueError(f"{title}: chart has no notes")
        _check_no_overlaps(title, notes, total)
        if notes[0][1] != 0:
            raise ValueError(f"{title}: first note starts at tick {notes[0][1]}, must start at 0")
        all_notes = [(p, s, ln_, "N") for p, s, ln_ in notes]

    # 4-bar phrase splitting checks (matches SongChart.parts, SongRunTest, PlayAlongTest)
    phrase = 4 * bar_units
    count = total // phrase + (1 if total % phrase >= phrase // 2 else 0)
    parts = 0
    if count >= 2:
        for idx in range(count):
            lo = idx * phrase
            hi = total if idx == count - 1 else (idx + 1) * phrase
            inside = [n for n in all_notes if lo <= n[1] < hi]
            if not inside:
                raise ValueError(f"{title}: empty 4-bar phrase at part {idx + 1} (ticks {lo}..{hi})")
            if two_hands:
                if not any(n[3] == "L" for n in inside):
                    raise ValueError(f"{title}: part {idx + 1} has NO left-hand notes (PlayAlongTest requires both hands per part)")
                if not any(n[3] == "R" for n in inside):
                    raise ValueError(f"{title}: part {idx + 1} has NO right-hand notes (PlayAlongTest requires both hands per part)")
        parts = count
    elif total >= 6 * bar_units:
        raise ValueError(f"{title}: {total // bar_units} bars must split into parts")

    return {
        "notes": len(all_notes),
        "units": total,
        "bars": total // bar_units,
        "lanes": len({n[0] for n in all_notes}),
        "parts": parts,
        "all_notes": all_notes,
        "bar_units": bar_units,
    }


def _audit_chart(cid, info, two_hands):
    all_notes = info["all_notes"]
    bar_units = info["bar_units"]
    total = info["units"]
    clashes = []
    leaps = []
    if two_hands:
        ln = [(s, ln_, p) for p, s, ln_, h in all_notes if h == "L"]
        rn = [(s, ln_, p - 12) for p, s, ln_, h in all_notes if h == "R"]
        seen = set()
        for t in range(total):
            lp = [p for s, d, p in ln if s <= t < s + d]
            rp = [p for s, d, p in rn if s <= t < s + d]
            for a in lp:
                for b in rp:
                    iv = (b - a) % 12
                    if iv in (1, 11):
                        key = (t // bar_units + 1, a, b)
                        if key not in seen:
                            seen.add(key)
                            clashes.append((t // bar_units + 1, t % bar_units, DISPLAY_NAMES[a], DISPLAY_NAMES[b], iv))
        for k in range(1, len(rn)):
            if rn[k][0] != rn[k - 1][0]:
                diff = abs(rn[k][2] - rn[k - 1][2])
                if diff >= 10:
                    leaps.append((rn[k][0] // bar_units + 1, DISPLAY_NAMES[rn[k - 1][2]], DISPLAY_NAMES[rn[k][2]], diff))
    else:
        single = [(s, ln_, p) for p, s, ln_, _ in all_notes]
        for k in range(1, len(single)):
            if single[k][0] != single[k - 1][0]:
                diff = abs(single[k][2] - single[k - 1][2])
                if diff >= 10:
                    leaps.append((single[k][0] // bar_units + 1, DISPLAY_NAMES[single[k - 1][2]], DISPLAY_NAMES[single[k][2]], diff))
    return clashes, leaps


def _extract_songchart_calls(text):
    """Extracts balanced SongChart(...) call bodies from Kotlin source text."""
    calls = []
    idx = 0
    while True:
        pos = text.find("SongChart(", idx)
        if pos < 0:
            break
        start = pos + len("SongChart(")
        # Skip if inside a line comment
        line_start = text.rfind("\n", 0, pos) + 1
        prefix = text[line_start:pos]
        if "//" in prefix:
            idx = start
            continue
        depth = 1
        i = start
        in_str = False
        while i < len(text) and depth > 0:
            ch = text[i]
            if in_str:
                if ch == "\\":
                    i += 2
                    continue
                if ch == '"':
                    in_str = False
            else:
                if ch == '"':
                    in_str = True
                elif ch == "(":
                    depth += 1
                elif ch == ")":
                    depth -= 1
            i += 1
        if depth == 0:
            calls.append(text[start:i - 1])
        idx = i
    return calls


def _split_top_level_args(body):
    args = []
    cur = []
    depth = 0
    in_str = False
    i = 0
    while i < len(body):
        ch = body[i]
        if in_str:
            cur.append(ch)
            if ch == "\\" and i + 1 < len(body):
                cur.append(body[i + 1])
                i += 2
                continue
            if ch == '"':
                in_str = False
        else:
            if ch == '"':
                in_str = True
                cur.append(ch)
            elif ch in "([{":
                depth += 1
                cur.append(ch)
            elif ch in ")]}":
                depth -= 1
                cur.append(ch)
            elif ch == "," and depth == 0:
                a = "".join(cur).strip()
                if a:
                    args.append(a)
                cur = []
                i += 1
                continue
            else:
                cur.append(ch)
        i += 1
    a = "".join(cur).strip()
    if a:
        args.append(a)
    return args


def _join_kotlin_strings(expr):
    return "".join(re.findall(r'"((?:[^"\\]|\\.)*)"', expr))


def _parse_songchart_call(body):
    args = _split_top_level_args(body)
    named = {}
    pos = []
    for a in args:
        m = re.match(r"^([a-zA-Z_]\w*)\s*=\s*(.+)$", a, re.S)
        if m:
            named[m.group(1)] = m.group(2).strip()
        else:
            pos.append(a)

    def get_str(idx, key, default=None):
        if key in named:
            return _join_kotlin_strings(named[key])
        if idx < len(pos):
            return _join_kotlin_strings(pos[idx])
        return default

    cid = get_str(0, "id")
    title = get_str(1, "title")
    composer = get_str(2, "composer")
    bpm_expr = named.get("bpm", pos[3] if len(pos) > 3 else None)
    if not cid or not title or not bpm_expr:
        return None
    bpm = int(bpm_expr)

    left_bars = _join_kotlin_strings(named["leftBars"]) if "leftBars" in named else None
    right_bars = _join_kotlin_strings(named["rightBars"]) if "rightBars" in named else None
    bars_str = None
    if left_bars is None and right_bars is None:
        if "bars" in named:
            bars_str = _join_kotlin_strings(named["bars"])
        elif len(pos) > 4:
            bars_str = _join_kotlin_strings(pos[4])
        else:
            return None

    meter = "COMMON"
    meter_expr = named.get("meter")
    if meter_expr is None:
        for p in pos[5:]:
            if "SongMeter." in p:
                meter_expr = p
                break
    if meter_expr:
        mm = re.search(r"SongMeter\.(COMMON|WALTZ|JIG)", meter_expr)
        if mm:
            meter = mm.group(1)

    pickup = int(named["pickup"]) if "pickup" in named else 0
    subdivision = int(named["subdivision"]) if "subdivision" in named else 1
    two_octaves = named.get("twoOctaves", "false").lower() == "true"
    has_opening = ("opening" in named) or ("leftOpening" in named and "rightOpening" in named)
    return {
        "id": cid, "title": title, "composer": composer, "bpm": bpm,
        "bars": bars_str, "leftBars": left_bars, "rightBars": right_bars,
        "meter": meter, "pickup": pickup, "subdivision": subdivision,
        "twoOctaves": two_octaves, "hasOpening": has_opening,
    }


def check_kotlin_file(path, seen_ids=None, audit=False):
    text = open(path, encoding="utf-8").read()
    calls = _extract_songchart_calls(text)
    found = 0
    errors = []
    ids = seen_ids if seen_ids is not None else set()
    total_clashes = 0
    total_leaps = 0
    for body in calls:
        entry = _parse_songchart_call(body)
        if entry is None:
            continue
        cid = entry["id"]
        if not ID_RE.match(cid):
            errors.append(f"{path}: invalid id {cid!r}")
            continue
        if cid in ids:
            errors.append(f"{path}: duplicate id {cid!r}")
            continue
        ids.add(cid)
        two_hands = entry["leftBars"] is not None
        try:
            info = validate_chart_string(
                entry["title"], entry["bpm"], entry["bars"], entry["meter"],
                entry["pickup"], entry["subdivision"], entry["twoOctaves"],
                entry["leftBars"], entry["rightBars"],
            )
            if not two_hands:
                pitches = [n[0] for n in info["all_notes"]]
                five = (not entry["twoOctaves"]) and all(p in FINGER_KEYS for p in pitches)
                if not five and pitches[0] not in FINGER_KEYS and not entry["hasOpening"]:
                    raise ValueError(f"{entry['title']}: starts on semitone {pitches[0]} (outside C-G) and needs opening = R to L")
            elif not entry["hasOpening"]:
                l_first = next(n[0] for n in info["all_notes"] if n[3] == "L")
                r_first = next(n[0] - 12 for n in info["all_notes"] if n[3] == "R")
                if l_first not in FINGER_KEYS or r_first not in FINGER_KEYS:
                    raise ValueError(f"{entry['title']}: two-hand opening outside C-G needs leftOpening & rightOpening")
            found += 1
            tag = "2H" if two_hands else ("2O" if entry["twoOctaves"] else "1O")
            extra = ""
            if audit:
                clashes, leaps = _audit_chart(cid, info, two_hands)
                total_clashes += len(clashes)
                total_leaps += len(leaps)
                extra = f" | clashes={len(clashes):2d} leaps={len(leaps):2d}"
                print(f"  OK [{tag}] {cid:38s} {info['bars']:2d}b {info['notes']:3d}n {info['lanes']:2d}l {info['parts']}p sub={entry['subdivision']}{extra}")
                for c in clashes[:8]:
                    print(f"      CLASH b{c[0]}:{c[1]} LH {c[2]} vs RH {c[3]} ({c[4]}st)")
                if len(clashes) > 8:
                    print(f"      ... +{len(clashes) - 8} more clashes")
                if leaps and (two_hands or len(leaps) >= 2):
                    print(f"      LEAPS: {leaps[:6]}")
            else:
                print(f"  OK [{tag}] {cid:38s} {info['bars']:2d} bars, {info['notes']:3d} notes, {info['lanes']:2d} lanes, {info['parts']} parts")
        except ValueError as e:
            errors.append(f"{path}: {e}")
    if errors:
        for err in errors:
            print(f"  FAIL {err}", file=sys.stderr)
        raise ValueError(f"{len(errors)} validation error(s) in {path}")
    summary = f"Checked {found} SongChart entries in {path}: all valid."
    if audit:
        summary += f" (clashes={total_clashes}, leaps>=10st={total_leaps})"
    print(summary)


def suggest_opening(first_semitone):
    s = first_semitone % 12
    if s <= 2:
        return (1, 5)
    if s <= 4:
        return (2, 4)
    if s <= 7:
        return (3, 3)
    if s <= 9:
        return (4, 2)
    return (5, 1)


def main():
    ap = argparse.ArgumentParser(description="Convert MIDI (.mid) to Piano Reflex SongChart format or validate/audit charts.")
    ap.add_argument("input", nargs="?", help="Path to .mid file")
    ap.add_argument("--info", action="store_true", help="Inspect MIDI tracks, tempo, time signature, and pitch ranges")
    ap.add_argument("--check", nargs="+", help="Validate SongChart definitions in Kotlin source file(s)")
    ap.add_argument("--audit", action="store_true", help="With --check, also report harmonic clashes (m2/M7) and big leaps (>=10st)")
    ap.add_argument("--track", type=int, default=None, help="Track index to extract single-line melody from")
    ap.add_argument("--two-hands", action="store_true", help="Emit a two-hand SongChart arrangement")
    ap.add_argument("--left-track", type=int, default=None, help="Track index for left hand (--two-hands)")
    ap.add_argument("--right-track", type=int, default=None, help="Track index for right hand (--two-hands)")
    ap.add_argument("--split-midi", type=int, default=60, help="Split point MIDI note for single-track --two-hands")
    ap.add_argument("--chords", action="store_true", help="Preserve simultaneous pitches as parenthesized chords")
    ap.add_argument("--subdivision", type=int, default=1, choices=[1, 2, 3, 4], help="Grid subdivision (1=8ths, 2=16ths, 3=triplets)")
    ap.add_argument("--triplet", action="store_true", help="Shortcut for --subdivision 3 with triplet-eighth grid")
    ap.add_argument("--two-octaves", action="store_true", help="Single-line two-octave range (0..23)")
    ap.add_argument("--meter", choices=["COMMON", "WALTZ", "JIG"], default=None)
    ap.add_argument("--bpm", type=int, default=None)
    ap.add_argument("--pickup", type=int, default=0, help="Pickup duration in grid units")
    ap.add_argument("--skip-bars", type=int, default=0, help="Bars to skip from start")
    ap.add_argument("--max-bars", type=int, default=None, help="Maximum bars to output")
    ap.add_argument("--transpose", type=int, default=None, help="Semitones to transpose (default: auto)")
    ap.add_argument("--grid-scale", type=float, default=None, help="Grid scale override (default: subdivision)")
    ap.add_argument("--flats", action="store_true", help="Force flat spellings")
    ap.add_argument("--sharps", action="store_true", help="Force sharp spellings")
    ap.add_argument("--id", default="untitled")
    ap.add_argument("--title", default="Untitled")
    ap.add_argument("--composer", default="Unknown")
    args = ap.parse_args()

    if args.check:
        seen = set()
        for path in args.check:
            check_kotlin_file(path, seen, audit=args.audit)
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

    sub = 3 if args.triplet else args.subdivision
    meter = args.meter or detect_meter(midi["time_sigs"])
    grid_scale = args.grid_scale if args.grid_scale is not None else float(sub)
    if midi["time_sigs"] and (midi["time_sigs"][0][1], midi["time_sigs"][0][2]) == (3, 8) and args.grid_scale is None:
        grid_scale = 2.0 * sub
    bpm = args.bpm or detect_bpm(midi["tempos"], meter, midi["time_sigs"])
    use_flats = True if args.flats else (False if args.sharps else None)
    _, _, base_bar = METERS[meter]
    bar_units = base_bar * sub
    default_len = 2 * sub

    if args.two_hands:
        raw_l, raw_r = pick_two_hand_tracks(midi["tracks"], args.left_track, args.right_track, args.split_midi)
        if args.chords:
            l_ev = extract_polyphonic(raw_l, midi["ppq"], grid_scale)
            r_ev = extract_polyphonic(raw_r, midi["ppq"], grid_scale)
        else:
            l_ev = extract_monophonic(raw_l, midi["ppq"], grid_scale, pick_highest=False)
            r_ev = extract_monophonic(raw_r, midi["ppq"], grid_scale, pick_highest=True)
        shift = choose_two_hand_shift(l_ev, r_ev, args.transpose)

        def map_hand(ev_list):
            out = []
            for pos, dur, p in ev_list:
                if isinstance(p, tuple):
                    mapped = tuple(sorted({fold_to_range(x + shift, 11) for x in p}))
                    out.append((pos, dur, mapped[0] if len(mapped) == 1 else mapped))
                else:
                    out.append((pos, dur, fold_to_range(p + shift, 11)))
            return out

        l_tr = map_hand(l_ev)
        r_tr = map_hand(r_ev)
        first_pos = min(l_tr[0][0], r_tr[0][0])
        offset = args.skip_bars * bar_units
        base_pos = offset if args.skip_bars > 0 else (first_pos // bar_units) * bar_units
        if args.pickup > 0 and args.skip_bars == 0:
            base_pos = first_pos
        l_rel = [(pos - base_pos, dur, p) for pos, dur, p in l_tr if pos - base_pos >= 0]
        r_rel = [(pos - base_pos, dur, p) for pos, dur, p in r_tr if pos - base_pos >= 0]
        all_ps = _extract_pitches(l_rel) + _extract_pitches(r_rel)
        if use_flats is None:
            use_flats = prefer_flats(all_ps)
        l_bars, _ = _format_events_to_bars(l_rel, bar_units, default_len, args.pickup, args.max_bars, use_flats)
        r_bars, _ = _format_events_to_bars(r_rel, bar_units, default_len, args.pickup, args.max_bars, use_flats)
        # Equalize bar counts if one hand ended early
        target_len = max(len(l_bars), len(r_bars))
        while len(l_bars) < target_len:
            need = (bar_units - args.pickup) if (args.pickup and len(l_bars) == target_len - 1) else bar_units
            l_bars.append(format_token("R", need, default_len))
        while len(r_bars) < target_len:
            need = (bar_units - args.pickup) if (args.pickup and len(r_bars) == target_len - 1) else bar_units
            r_bars.append(format_token("R", need, default_len))
        lb_str = " | ".join(l_bars)
        rb_str = " | ".join(r_bars)
        info = validate_chart_string(args.title, bpm, None, meter, args.pickup, sub, False, lb_str, rb_str)
        clashes, leaps = _audit_chart(args.id, info, True)
        l0 = next(n[0] for n in info["all_notes"] if n[3] == "L")
        r0 = next(n[0] - 12 for n in info["all_notes"] if n[3] == "R")
        lo_f = suggest_opening(l0)[1]
        ro_f = suggest_opening(r0)[0]
        print(f"// Two hands, shift={shift:+d} pc, {info['bars']}b, {info['notes']}n, clashes={len(clashes)}, rhLeaps={len(leaps)}")
        print("  SongChart(")
        print(f'    id = "{args.id}",')
        print(f'    title = "{args.title}",')
        print(f'    composer = "{args.composer}",')
        print(f"    bpm = {bpm},")
        print("    leftBars = " + " +\n      ".join(f'"{(" | ".join(l_bars[i:i+4]))}{" | " if i+4 < len(l_bars) else ""}"' for i in range(0, len(l_bars), 4)) + ",")
        print("    rightBars = " + " +\n      ".join(f'"{(" | ".join(r_bars[i:i+4]))}{" | " if i+4 < len(r_bars) else ""}"' for i in range(0, len(r_bars), 4)) + ",")
        if meter != "COMMON":
            print(f"    meter = SongMeter.{meter},")
        if args.pickup:
            print(f"    pickup = {args.pickup},")
        if sub != 1:
            print(f"    subdivision = {sub},")
        print(f"    leftOpening = {lo_f},")
        print(f"    rightOpening = {ro_f},")
        print("  ),")
        return

    max_pitch = 23 if args.two_octaves else 12
    track_idx = args.track if args.track is not None else pick_melody_track(midi["tracks"])
    notes = midi["tracks"][track_idx]["notes"]
    mono = extract_monophonic(notes, midi["ppq"], grid_scale, pick_highest=True)
    shift = choose_transpose(mono, args.transpose, max_pitch=max_pitch)
    folded = [(pos, dur, fold_to_range(p + shift, max_pitch)) for pos, dur, p in mono]
    out_count = sum(1 for _, _, p in mono if not (0 <= p + shift <= max_pitch))
    bar_strings, _ = build_bars(folded, meter, pickup=args.pickup, max_bars=args.max_bars, skip_bars=args.skip_bars, use_flats=use_flats, subdivision=sub)
    bars_str = " | ".join(bar_strings)
    info = validate_chart_string(args.title, bpm, bars_str, meter, args.pickup, sub, args.two_octaves)
    opening = suggest_opening(folded[0][2])
    print(f"// Track {track_idx}, transpose={shift:+d} st, folded={out_count}/{len(mono)} notes, {info['bars']}b, {info['notes']}n")
    opts = []
    if meter != "COMMON":
        opts.append(f"SongMeter.{meter}")
    if args.pickup:
        opts.append(f"pickup = {args.pickup}")
    opts.append(f"opening = {opening[0]} to {opening[1]}")
    if sub != 1:
        opts.append(f"subdivision = {sub}")
    if args.two_octaves:
        opts.append("twoOctaves = true")
    opt_str = (", " + ", ".join(opts)) if opts else ""
    print(f'SongChart("{args.id}", "{args.title}", "{args.composer}", {bpm},')
    for i in range(0, len(bar_strings), 4):
        chunk = " | ".join(bar_strings[i:i + 4])
        suffix = ' | " +' if i + 4 < len(bar_strings) else f'"{opt_str}),'
        print(f'  "{chunk}{suffix}')


if __name__ == "__main__":
    main()
