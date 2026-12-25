package com.pianoreflex.trainer;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The drills in the order to take them, each with a mark to reach before the next. It only points:
 * nothing is locked, and levels and saved history are scored as before. A mark is judged on the most
 * recent prompts, so early slow rounds do not hold a step shut.
 *
 * The marks are a first setting and are all here, so that they can be changed in one place.
 */
final class LessonPath {
  /** The drill of each step, in order. */
  static final int[] MODE = {StatsStore.LETTERS, StatsStore.FINGER, StatsStore.BOTH, StatsStore.RUNS, StatsStore.STAFF, StatsStore.STAFF_PAIR, StatsStore.RHYTHM, StatsStore.STAFF_BASS, StatsStore.SCALE, StatsStore.SCALE};
  /** The lesson each step belongs to. */
  static final int[] LESSON = {1, 1, 1, 1, 2, 2, 3, 4, 4, 4};
  /** The hand a step is for where the same drill is two steps: 1 the right, 2 the left, else 0. */
  static final int[] HAND = {0, 0, 0, 0, 0, 0, 0, 0, 1, 2};
  static final int STEPS = MODE.length;

  static final int LETTERS_PROMPTS = 40, LETTERS_FIRST_TRY = 95, LETTERS_MEDIAN_MS = 2000;
  static final int FINGER_PROMPTS = 90, FINGER_FIRST_TRY = 90, FINGER_MEDIAN_MS = 2500, FINGER_SLOWEST_MS = 4000, FINGER_PART_MS = 3000;
  static final int BOTH_PROMPTS = 35, BOTH_FIRST_TRY = 90, BOTH_MEDIAN_MS = 2500, BOTH_GAP_MS = 100;
  static final int RUN_STARTS = 14, RUN_EVENNESS = 80, RUN_WINDOW = 14;
  /** Fewer runs than this that say where they were slow say nothing about a habit. */
  static final int RUN_SLOW_LEAST = 6;
  /** How long the app asks a run to take, in ms: an uneven one from {@code RUN_EASY_MS} up to {@code RUN_CALM_MS}, and an even one no less than {@code RUN_QUICK_MS}. */
  static final int RUN_CALM_MS = 2200, RUN_EASY_MS = 1600, RUN_QUICK_MS = 1000;
  static final int STAFF_PROMPTS = 60, STAFF_FIRST_TRY = 90, STAFF_MEDIAN_MS = 2200, STAFF_SLOWEST_MS = 3500;
  static final int STAFF_PAIR_PROMPTS = 30, STAFF_PAIR_FIRST_TRY = 85, STAFF_PAIR_MEDIAN_MS = 3000;
  static final int STAFF_BASS_PROMPTS = 60, STAFF_BASS_FIRST_TRY = 90, STAFF_BASS_MEDIAN_MS = 2500, STAFF_BASS_SLOWEST_MS = 3800;
  /** Rhythm: this many of the latest notes in each metre, played with the click at the mark's tempo, and this share of them in time. */
  static final int RHYTHM_NOTES = 24, RHYTHM_IN_TIME = Rhythm.MARK_SHARE;
  static final int[] RHYTHM_METRES = {3, 4};
  /** Right answers needed on one note or finger before its own time is judged. */
  private static final int PART_MIN = 3;

  /** What a step is still short of. */
  enum Lack { NOTHING, PROMPTS, FIRST_TRY, MEDIAN, SLOWEST, SLOW_NOTE, SLOW_FINGER, GAP, CLEAN_STARTS, EVENNESS, RHYTHM_NOTES, RHYTHM_IN_TIME, SCALE_RUNS }

  /** Where one step stands against its mark. */
  static final class Standing {
    final int step;
    final Lack lack;
    /** What there is and what the mark asks: prompts, per cent, or milliseconds, as {@link #lack} says. */
    final int have, want;
    /** 1 for the right hand and 2 for the left where the shortfall is one hand's, else 0. */
    final int hand;
    /** The note, or the finger number, that is slow; else empty. */
    final String part;
    /** For Rhythm, the beats in a bar of the metre that is short; else 0. */
    int metre;
    /** For uneven runs, the gap that is the longest in most of them (as {@link Rep#slowGap}), else -1; and in how many of how many. */
    int slowGap = -1, slowGapIn, slowGapOf;
    /** For uneven runs that are hurried, how long one is to take instead, in ms; else 0. */
    int slowerMs;

    Standing(int step, Lack lack, int have, int want, int hand, String part) {
      this.step = step; this.lack = lack; this.have = have; this.want = want; this.hand = hand; this.part = part;
    }
    boolean met() { return lack == Lack.NOTHING; }
  }

  private LessonPath() {}

  /** One prompt as it was answered: the first key pressed for it and the last. */
  private static final class Prompt {
    final Rep first, last;
    Prompt(Rep first, Rep last) { this.first = first; this.last = last; }
    boolean firstTry() { return first.correct && first.attempt <= 1; }
  }

  private static List<Prompt> prompts(List<Rep> reps, int latest) {
    List<Prompt> out = new ArrayList<>();
    int i = 0;
    while (i < reps.size()) {
      Rep first = reps.get(i);
      int j = i;
      while (!reps.get(j).correct && j + 1 < reps.size() && same(first, reps.get(j + 1))) j++;
      out.add(new Prompt(first, reps.get(j)));
      i = j + 1;
    }
    return out.size() > latest ? new ArrayList<>(out.subList(out.size() - latest, out.size())) : out;
  }

  private static boolean same(Rep a, Rep b) {
    return a.rightHand == b.rightHand && a.finger == b.finger && a.note != null && a.note.equals(b.note);
  }

  private static int firstTryPct(List<Prompt> prompts) {
    int n = 0;
    for (Prompt p : prompts) if (p.firstTry()) n++;
    return prompts.isEmpty() ? 0 : n * 100 / prompts.size();
  }

  private static List<Integer> times(List<Prompt> prompts) {
    List<Integer> out = new ArrayList<>();
    for (Prompt p : prompts) if (p.last.correct) out.add(p.last.pathMs());
    Collections.sort(out);
    return out;
  }

  /** The value a given share of the sorted list is at or below; 0 for an empty list. */
  private static int at(List<Integer> sorted, double share) {
    if (sorted.isEmpty()) return 0;
    return sorted.get(Math.max(0, Math.min(sorted.size() - 1, (int) Math.ceil(share * sorted.size()) - 1)));
  }

  private static int median(List<Integer> sorted) {
    if (sorted.isEmpty()) return 0;
    int n = sorted.size();
    return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2;
  }

  /** The count, first-try share and median that every prompt drill is held to; null when all three are met. */
  private static Standing basics(int step, List<Prompt> prompts, int need, int firstTry, int medianMs, int hand) {
    if (prompts.size() < need) return new Standing(step, Lack.PROMPTS, prompts.size(), need, hand, "");
    int pct = firstTryPct(prompts);
    if (pct < firstTry) return new Standing(step, Lack.FIRST_TRY, pct, firstTry, hand, "");
    int median = median(times(prompts));
    if (median > medianMs) return new Standing(step, Lack.MEDIAN, median, medianMs, hand, "");
    return null;
  }

  private static Standing met(int step) { return new Standing(step, Lack.NOTHING, 0, 0, 0, ""); }

  private static Standing letters(List<Rep> all) {
    for (int hand = 1; hand <= 2; hand++) {
      List<Prompt> prompts = prompts(StatsStore.lettersForHand(all, hand == 1), LETTERS_PROMPTS);
      Standing lacking = basics(0, prompts, LETTERS_PROMPTS, LETTERS_FIRST_TRY, LETTERS_MEDIAN_MS, hand);
      if (lacking != null) return lacking;
    }
    return met(0);
  }

  private static Standing finger(List<Rep> all) {
    List<Prompt> prompts = prompts(StatsStore.forMode(all, StatsStore.FINGER), FINGER_PROMPTS);
    Standing lacking = basics(1, prompts, FINGER_PROMPTS, FINGER_FIRST_TRY, FINGER_MEDIAN_MS, 0);
    if (lacking != null) return lacking;
    int slowest = at(times(prompts), .9);
    if (slowest > FINGER_SLOWEST_MS) return new Standing(1, Lack.SLOWEST, slowest, FINGER_SLOWEST_MS, 0, "");
    for (String note : StatsStore.WHITE_NOTES) {
      List<Prompt> mine = new ArrayList<>();
      for (Prompt p : prompts) if (note.equals(p.last.note)) mine.add(p);
      List<Integer> t = times(mine);
      if (t.size() >= PART_MIN && median(t) > FINGER_PART_MS) return new Standing(1, Lack.SLOW_NOTE, median(t), FINGER_PART_MS, 0, note);
    }
    for (int f = 1; f <= 5; f++) {
      List<Prompt> mine = new ArrayList<>();
      for (Prompt p : prompts) if (p.last.finger == f) mine.add(p);
      List<Integer> t = times(mine);
      if (t.size() >= PART_MIN && median(t) > FINGER_PART_MS) return new Standing(1, Lack.SLOW_FINGER, median(t), FINGER_PART_MS, 0, String.valueOf(f));
    }
    return met(1);
  }

  private static Standing both(List<Rep> all) {
    List<Prompt> prompts = prompts(StatsStore.forMode(all, StatsStore.BOTH), BOTH_PROMPTS);
    Standing lacking = basics(2, prompts, BOTH_PROMPTS, BOTH_FIRST_TRY, BOTH_MEDIAN_MS, 0);
    if (lacking != null) return lacking;
    List<Integer> gaps = new ArrayList<>();
    for (Prompt p : prompts) if (p.last.correct && p.last.gapMs >= 0) gaps.add(p.last.gapMs);
    Collections.sort(gaps);
    // Where the gap was never measured there is nothing to hold the step to.
    if (!gaps.isEmpty() && median(gaps) > BOTH_GAP_MS) return new Standing(2, Lack.GAP, median(gaps), BOTH_GAP_MS, 0, "");
    return met(2);
  }

  private static Standing runs(List<Rep> all) {
    List<Rep> runs = StatsStore.forMode(all, StatsStore.RUNS);
    int clean = 0;
    for (int hand = 1; hand <= 2; hand++) {
      for (String note : StatsStore.WHITE_NOTES) {
        // The latest run from this key with this hand decides: a clean one long ago does not stand for today.
        for (int i = runs.size() - 1; i >= 0; i--) {
          Rep r = runs.get(i);
          if (r.rightHand == (hand == 1) && note.equals(r.note)) { if (r.correct) clean++; break; }
        }
      }
    }
    if (clean < RUN_STARTS) return new Standing(3, Lack.CLEAN_STARTS, clean, RUN_STARTS, 0, "");
    // With both hands short of the mark, the one further from it is the one to work on.
    Standing behind = null;
    for (int hand = 1; hand <= 2; hand++) {
      Runs lately = runsLately(all, hand == 1);
      if (lately.even >= 0 && lately.even < (behind == null ? RUN_EVENNESS : behind.have)) {
        behind = new Standing(3, Lack.EVENNESS, lately.even, RUN_EVENNESS, hand, "");
        behind.slowGap = lately.slowGap;
        behind.slowGapIn = lately.slowGapIn;
        behind.slowGapOf = lately.slowGapOf;
        behind.slowerMs = lately.hurried() ? lately.pace() : 0;
      }
    }
    return behind == null ? met(3) : behind;
  }

  /** The latest runs of one hand, up to {@link #RUN_WINDOW} of them. */
  static final class Runs {
    /** Half of them were at least this even, in per cent, and took at least this long, in ms. -1 where there are none. */
    int even = -1, millis = -1;
    /** The gap that is the longest in more than half of them, else -1; and in how many of how many. */
    int slowGap = -1, slowGapIn, slowGapOf;
    /** Most of them hang where the hand turns round: on the way to the little finger or back from it. */
    boolean lateInTheTurn;

    /** How long the next ones should take, in ms: longer while they are uneven, until there is time to hear each key, and a little shorter once they are even. */
    int pace() {
      if (millis < 0) return RUN_CALM_MS;
      if (even >= RUN_EVENNESS) return Math.max(RUN_QUICK_MS, Math.min(RUN_CALM_MS, millis * 9 / 10));
      return Math.max(millis, Math.min(RUN_CALM_MS, Math.max(RUN_EASY_MS, millis * 5 / 4)));
    }

    /** They are uneven, and there would be more time for them. */
    boolean hurried() { return even >= 0 && even < RUN_EVENNESS && pace() > millis * 1.1; }
  }

  static Runs runsLately(List<Rep> all, boolean right) {
    List<Integer> even = new ArrayList<>(), took = new ArrayList<>();
    RunJudge.Way whole = RunJudge.Way.WHOLE;
    int[] slow = new int[whole.getKeys() - 1];
    int told = 0;
    for (int i = all.size() - 1; i >= 0 && even.size() < RUN_WINDOW; i--) {
      Rep r = all.get(i);
      if (r.mode != StatsStore.RUNS || r.rightHand != right || !r.correct || r.evenness < 0) continue;
      even.add(r.evenness);
      if (r.runMs > 0) took.add(r.runMs);
      if (r.slowGap >= 0 && r.slowGap < slow.length) { slow[r.slowGap]++; told++; }
    }
    Runs lately = new Runs();
    Collections.sort(even);
    Collections.sort(took);
    if (!even.isEmpty()) lately.even = median(even);
    if (!took.isEmpty()) lately.millis = median(took);
    if (told < RUN_SLOW_LEAST) return lately;
    int turning = 0;
    for (int i = 0; i < slow.length; i++) {
      // More than half of them slow in one place: that place is what there is to work on.
      if (slow[i] * 2 > told) { lately.slowGap = i; lately.slowGapIn = slow[i]; lately.slowGapOf = told; }
      if (whole.finger[i] == 5 || whole.finger[i + 1] == 5) turning += slow[i];
    }
    lately.lateInTheTurn = turning * 2 > told;
    return lately;
  }

  /** Reading single notes from the treble staff. A key in the wrong octave is saved as a miss, so it counts against the first-try share. */
  private static Standing staff(List<Rep> all) {
    List<Prompt> prompts = prompts(StatsStore.forMode(all, StatsStore.STAFF), STAFF_PROMPTS);
    Standing lacking = basics(4, prompts, STAFF_PROMPTS, STAFF_FIRST_TRY, STAFF_MEDIAN_MS, 0);
    if (lacking != null) return lacking;
    int slowest = at(times(prompts), .9);
    return slowest > STAFF_SLOWEST_MS ? new Standing(4, Lack.SLOWEST, slowest, STAFF_SLOWEST_MS, 0, "") : met(4);
  }

  /** Reading two stacked notes on the treble staff, struck together with the right hand. */
  private static Standing staffPairs(List<Rep> all) {
    List<Prompt> prompts = prompts(StatsStore.forMode(all, StatsStore.STAFF_PAIR), STAFF_PAIR_PROMPTS);
    Standing lacking = basics(5, prompts, STAFF_PAIR_PROMPTS, STAFF_PAIR_FIRST_TRY, STAFF_PAIR_MEDIAN_MS, 0);
    return lacking != null ? lacking : met(5);
  }

  /** Reading single notes from the bass staff with the left hand. A key in the wrong octave is a miss here too. */
  private static Standing staffBass(List<Rep> all) {
    List<Prompt> prompts = prompts(StatsStore.forMode(all, StatsStore.STAFF_BASS), STAFF_BASS_PROMPTS);
    Standing lacking = basics(7, prompts, STAFF_BASS_PROMPTS, STAFF_BASS_FIRST_TRY, STAFF_BASS_MEDIAN_MS, 0);
    if (lacking != null) return lacking;
    int slowest = at(times(prompts), .9);
    return slowest > STAFF_BASS_SLOWEST_MS ? new Standing(7, Lack.SLOWEST, slowest, STAFF_BASS_SLOWEST_MS, 0, "") : met(7);
  }

  /**
   * Keeping time with the click in both metres. Each metre is judged on its latest notes played at
   * the mark's tempo; a note counts as in time when it was saved so. Rows from before the metre was
   * recorded count for neither, and a note that was not played has no row, so it is not counted.
   */
  private static Standing rhythm(List<Rep> all) {
    List<Rep> rows = StatsStore.forMode(all, StatsStore.RHYTHM);
    for (int metre : RHYTHM_METRES) {
      int notes = 0, inTime = 0;
      for (int i = rows.size() - 1; i >= 0 && notes < RHYTHM_NOTES; i--) {
        Rep r = rows.get(i);
        if (r.metre != metre || r.bpm < Rhythm.MARK_LOW_BPM || r.bpm > Rhythm.MARK_HIGH_BPM) continue;
        notes++;
        if (r.correct) inTime++;
      }
      Standing lacking = notes < RHYTHM_NOTES ? new Standing(6, Lack.RHYTHM_NOTES, notes, RHYTHM_NOTES, 0, metre + "/4")
          : inTime * 100 / notes < RHYTHM_IN_TIME ? new Standing(6, Lack.RHYTHM_IN_TIME, inTime * 100 / notes, RHYTHM_IN_TIME, 0, metre + "/4")
          : null;
      if (lacking != null) { lacking.metre = metre; return lacking; }
    }
    return met(6);
  }

  /**
   * The scale with one hand: the latest finished runs in a row that met the drill's mark. A run is
   * fifteen rows in a row with the hand's keys in order; it is judged again from what was saved. A
   * run ended by a wrong key was not saved, so it does not break the row of good ones.
   */
  private static Standing scale(List<Rep> all, int step, boolean right) {
    List<Rep> rows = new ArrayList<>();
    for (Rep r : StatsStore.forMode(all, StatsStore.SCALE)) if (r.rightHand == right) rows.add(r);
    int[] keys = Scale.keys(right);
    int n = Scale.NOTES, streak = 0;
    for (int end = rows.size(); end >= n && streak < Scale.MARK_RUNS; ) {
      boolean run = true;
      for (int i = 0; i < n && run; i++) run = rows.get(end - n + i).targetMidi == keys[i];
      if (!run) { end--; continue; }
      long[] at = new long[n];
      int[] velocity = new int[n];
      Integer[] gap = new Integer[n];
      boolean[] ok = new boolean[n];
      for (int i = 0; i < n; i++) {
        Rep r = rows.get(end - n + i);
        at[i] = r.ts; velocity[i] = r.velocity; ok[i] = r.correct;
        gap[i] = r.legatoGapMs == Rep.NO_TIMING ? null : Integer.valueOf(r.legatoGapMs);
      }
      if (Scale.fromRows(right, at, velocity, gap, ok).getLack() != null) break;
      streak++;
      end -= n;
    }
    return streak >= Scale.MARK_RUNS ? met(step) : new Standing(step, Lack.SCALE_RUNS, streak, Scale.MARK_RUNS, 0, "");
  }

  /** Where every step stands, from the saved presses. */
  static Standing[] standing(List<Rep> all) {
    return new Standing[]{letters(all), finger(all), both(all), runs(all), staff(all), staffPairs(all), rhythm(all), staffBass(all), scale(all, 8, true), scale(all, 9, false)};
  }

  /** The steps whose mark is met now, one bit each, to add to those reached before. */
  static int reached(Standing[] standing) {
    int mask = 0;
    for (Standing s : standing) if (s.met()) mask |= 1 << s.step;
    return mask;
  }

  /** The first step not yet reached, or {@link #STEPS} when all are. A step once reached stays reached. */
  static int current(int reachedMask) {
    for (int i = 0; i < STEPS; i++) if ((reachedMask & 1 << i) == 0) return i;
    return STEPS;
  }
}
