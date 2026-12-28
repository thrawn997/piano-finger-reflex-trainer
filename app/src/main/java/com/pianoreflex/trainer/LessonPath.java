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

  /** One requirement of a step, with what the player has now and what passes it. */
  static final class Check {
    final Lack kind;
    /** What the player has now (-1 when not yet measured) and what passes this requirement. */
    final int have, want;
    /** 1 right hand, 2 left hand, 0 both/either. */
    final int hand;
    /** Note, finger, or metre label when specific to one; else empty. */
    final String part;
    final boolean met;
    /** Smooth progress toward this requirement, from 0 to 1 (1 when met). */
    final float progress;

    Check(Lack kind, int have, int want, int hand, String part, boolean met, float progress) {
      this.kind = kind;
      this.have = have;
      this.want = want;
      this.hand = hand;
      this.part = part;
      this.met = met;
      this.progress = met ? 1f : Math.max(0f, Math.min(0.99f, progress));
    }
  }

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
    /** Every requirement of this step in display order, with its current standing. */
    final List<Check> checks;
    /** Monotonic overall progress toward passing this step, from 0 to 1 (1 only when {@link #met()}). */
    final float progress;

    Standing(int step, Lack lack, int have, int want, int hand, String part, List<Check> checks, float progress) {
      this.step = step; this.lack = lack; this.have = have; this.want = want; this.hand = hand; this.part = part;
      this.checks = Collections.unmodifiableList(checks);
      this.progress = lack == Lack.NOTHING ? 1f : Math.max(0f, Math.min(0.99f, progress));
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

  private static float up(int have, int want) {
    return want <= 0 ? 1f : Math.min(1f, Math.max(0, have) / (float) want);
  }

  private static float down(int have, int want) {
    return have <= 0 ? 0f : have <= want ? 1f : Math.min(1f, want / (float) have);
  }

  /** Summary of count, first-try accuracy and median time for one prompt list (one hand or both). */
  private static final class Basics {
    final int count, firstTryPct, medianMs;
    final List<Integer> sortedTimes;
    final Lack lack;
    final int have, want;
    final float progress;

    Basics(List<Prompt> prompts, int need, int firstTry, int medianTarget) {
      this.count = prompts.size();
      this.firstTryPct = firstTryPct(prompts);
      this.sortedTimes = times(prompts);
      this.medianMs = median(sortedTimes);
      float pCount = up(count, need);
      float pAcc = count == 0 ? 0f : up(firstTryPct, firstTry);
      float pSpeed = medianMs <= 0 ? 0f : down(medianMs, medianTarget);
      this.progress = pCount * pAcc * pSpeed;
      if (count < need) { this.lack = Lack.PROMPTS; this.have = count; this.want = need; }
      else if (firstTryPct < firstTry) { this.lack = Lack.FIRST_TRY; this.have = firstTryPct; this.want = firstTry; }
      else if (medianMs > medianTarget) { this.lack = Lack.MEDIAN; this.have = medianMs; this.want = medianTarget; }
      else { this.lack = Lack.NOTHING; this.have = 0; this.want = 0; }
    }

    boolean met() { return lack == Lack.NOTHING; }

    void addChecks(List<Check> out, int need, int firstTry, int medianTarget, int hand) {
      boolean enough = count >= PART_MIN;
      out.add(new Check(Lack.PROMPTS, count, need, hand, "", count >= need, up(count, need)));
      out.add(new Check(Lack.FIRST_TRY, enough ? firstTryPct : -1, firstTry, hand, "",
          enough && firstTryPct >= firstTry, count == 0 ? 0f : up(firstTryPct, firstTry)));
      out.add(new Check(Lack.MEDIAN, enough && medianMs > 0 ? medianMs : -1, medianTarget, hand, "",
          enough && medianMs > 0 && medianMs <= medianTarget, medianMs <= 0 ? 0f : down(medianMs, medianTarget)));
    }
  }

  private static Standing met(int step, List<Check> checks) {
    return new Standing(step, Lack.NOTHING, 0, 0, 0, "", checks, 1f);
  }

  private static Standing letters(List<Rep> all) {
    Basics right = new Basics(prompts(StatsStore.lettersForHand(all, true), LETTERS_PROMPTS), LETTERS_PROMPTS, LETTERS_FIRST_TRY, LETTERS_MEDIAN_MS);
    Basics left = new Basics(prompts(StatsStore.lettersForHand(all, false), LETTERS_PROMPTS), LETTERS_PROMPTS, LETTERS_FIRST_TRY, LETTERS_MEDIAN_MS);
    float progress = (right.progress + left.progress) / 2f;
    List<Check> checks = new ArrayList<>();
    if (!right.met()) {
      right.addChecks(checks, LETTERS_PROMPTS, LETTERS_FIRST_TRY, LETTERS_MEDIAN_MS, 1);
      checks.add(left.met()
          ? new Check(Lack.NOTHING, LETTERS_PROMPTS, LETTERS_PROMPTS, 2, "", true, 1f)
          : new Check(Lack.PROMPTS, left.count, LETTERS_PROMPTS, 2, "", false, left.progress));
      return new Standing(0, right.lack, right.have, right.want, 1, "", checks, progress);
    }
    checks.add(new Check(Lack.NOTHING, LETTERS_PROMPTS, LETTERS_PROMPTS, 1, "", true, 1f));
    if (!left.met()) {
      left.addChecks(checks, LETTERS_PROMPTS, LETTERS_FIRST_TRY, LETTERS_MEDIAN_MS, 2);
      return new Standing(0, left.lack, left.have, left.want, 2, "", checks, progress);
    }
    checks.add(new Check(Lack.NOTHING, LETTERS_PROMPTS, LETTERS_PROMPTS, 2, "", true, 1f));
    return met(0, checks);
  }

  private static Standing finger(List<Rep> all) {
    List<Prompt> prompts = prompts(StatsStore.forMode(all, StatsStore.FINGER), FINGER_PROMPTS);
    Basics b = new Basics(prompts, FINGER_PROMPTS, FINGER_FIRST_TRY, FINGER_MEDIAN_MS);
    int slowest = at(b.sortedTimes, .9);
    String slowNote = "";
    int slowNoteMs = 0;
    for (String note : StatsStore.WHITE_NOTES) {
      List<Prompt> mine = new ArrayList<>();
      for (Prompt p : prompts) if (note.equals(p.last.note)) mine.add(p);
      List<Integer> t = times(mine);
      if (t.size() >= PART_MIN) {
        int m = median(t);
        if (m > FINGER_PART_MS && slowNote.isEmpty()) { slowNote = note; slowNoteMs = m; }
      }
    }
    String slowFinger = "";
    int slowFingerMs = 0;
    for (int f = 1; f <= 5; f++) {
      List<Prompt> mine = new ArrayList<>();
      for (Prompt p : prompts) if (p.last.finger == f) mine.add(p);
      List<Integer> t = times(mine);
      if (t.size() >= PART_MIN) {
        int m = median(t);
        if (m > FINGER_PART_MS && slowFinger.isEmpty()) { slowFinger = String.valueOf(f); slowFingerMs = m; }
      }
    }
    float pSlowest = slowest <= 0 ? 0f : down(slowest, FINGER_SLOWEST_MS);
    int worstPart = Math.max(slowNoteMs, slowFingerMs);
    float pPart = worstPart > 0 ? down(worstPart, FINGER_PART_MS) : 1f;
    float progress = b.progress * pSlowest * pPart;

    List<Check> checks = new ArrayList<>();
    b.addChecks(checks, FINGER_PROMPTS, FINGER_FIRST_TRY, FINGER_MEDIAN_MS, 0);
    boolean enough = b.count >= PART_MIN;
    if (!slowNote.isEmpty()) {
      checks.add(new Check(Lack.SLOW_NOTE, slowNoteMs, FINGER_PART_MS, 0, slowNote, false, down(slowNoteMs, FINGER_PART_MS)));
    } else if (!slowFinger.isEmpty()) {
      checks.add(new Check(Lack.SLOW_FINGER, slowFingerMs, FINGER_PART_MS, 0, slowFinger, false, down(slowFingerMs, FINGER_PART_MS)));
    } else {
      checks.add(new Check(Lack.SLOWEST, enough && slowest > 0 ? slowest : -1, FINGER_SLOWEST_MS, 0, "",
          enough && slowest > 0 && slowest <= FINGER_SLOWEST_MS, pSlowest));
    }

    if (!b.met()) return new Standing(1, b.lack, b.have, b.want, 0, "", checks, progress);
    if (slowest > FINGER_SLOWEST_MS) return new Standing(1, Lack.SLOWEST, slowest, FINGER_SLOWEST_MS, 0, "", checks, progress);
    if (!slowNote.isEmpty()) return new Standing(1, Lack.SLOW_NOTE, slowNoteMs, FINGER_PART_MS, 0, slowNote, checks, progress);
    if (!slowFinger.isEmpty()) return new Standing(1, Lack.SLOW_FINGER, slowFingerMs, FINGER_PART_MS, 0, slowFinger, checks, progress);
    return met(1, checks);
  }

  private static Standing both(List<Rep> all) {
    List<Prompt> prompts = prompts(StatsStore.forMode(all, StatsStore.BOTH), BOTH_PROMPTS);
    Basics b = new Basics(prompts, BOTH_PROMPTS, BOTH_FIRST_TRY, BOTH_MEDIAN_MS);
    List<Integer> gaps = new ArrayList<>();
    for (Prompt p : prompts) if (p.last.correct && p.last.gapMs >= 0) gaps.add(p.last.gapMs);
    Collections.sort(gaps);
    int gapMed = gaps.isEmpty() ? -1 : median(gaps);
    // Where the gap was never measured there is nothing to hold the step to.
    float pGap = gapMed < 0 ? 1f : down(gapMed, BOTH_GAP_MS);
    float progress = b.progress * pGap;

    List<Check> checks = new ArrayList<>();
    b.addChecks(checks, BOTH_PROMPTS, BOTH_FIRST_TRY, BOTH_MEDIAN_MS, 0);
    boolean gapMeasured = gaps.size() >= PART_MIN || (b.count >= BOTH_PROMPTS && gapMed >= 0);
    checks.add(new Check(Lack.GAP, gapMeasured ? gapMed : -1, BOTH_GAP_MS, 0, "",
        gapMeasured && gapMed <= BOTH_GAP_MS, gapMed < 0 ? 0f : pGap));

    if (!b.met()) return new Standing(2, b.lack, b.have, b.want, 0, "", checks, progress);
    if (gapMed > BOTH_GAP_MS) return new Standing(2, Lack.GAP, gapMed, BOTH_GAP_MS, 0, "", checks, progress);
    return met(2, checks);
  }

  private static Standing runs(List<Rep> all) {
    List<Rep> runs = StatsStore.forMode(all, StatsStore.RUNS);
    int cleanR = 0, cleanL = 0;
    for (int hand = 1; hand <= 2; hand++) {
      for (String note : StatsStore.WHITE_NOTES) {
        // The latest run from this key with this hand decides: a clean one long ago does not stand for today.
        for (int i = runs.size() - 1; i >= 0; i--) {
          Rep r = runs.get(i);
          if (r.rightHand == (hand == 1) && note.equals(r.note)) {
            if (r.correct) { if (hand == 1) cleanR++; else cleanL++; }
            break;
          }
        }
      }
    }
    int clean = cleanR + cleanL;
    Runs latelyR = runsLately(all, true);
    Runs latelyL = runsLately(all, false);
    float pR = latelyR.even < 0 ? (cleanR == 7 ? 1f : 0f) : up(latelyR.even, RUN_EVENNESS);
    float pL = latelyL.even < 0 ? (cleanL == 7 ? 1f : 0f) : up(latelyL.even, RUN_EVENNESS);
    float progress = ((cleanR / 7f) * pR + (cleanL / 7f) * pL) / 2f;

    List<Check> checks = new ArrayList<>();
    checks.add(new Check(Lack.CLEAN_STARTS, clean, RUN_STARTS, 0, "", clean >= RUN_STARTS, up(clean, RUN_STARTS)));
    checks.add(new Check(Lack.EVENNESS, latelyR.even, RUN_EVENNESS, 1, "", latelyR.even >= RUN_EVENNESS, pR));
    checks.add(new Check(Lack.EVENNESS, latelyL.even, RUN_EVENNESS, 2, "", latelyL.even >= RUN_EVENNESS, pL));

    if (clean < RUN_STARTS) return new Standing(3, Lack.CLEAN_STARTS, clean, RUN_STARTS, 0, "", checks, progress);
    // With both hands short of the mark, the one further from it is the one to work on.
    Standing behind = null;
    for (int hand = 1; hand <= 2; hand++) {
      Runs lately = hand == 1 ? latelyR : latelyL;
      if (lately.even >= 0 && lately.even < (behind == null ? RUN_EVENNESS : behind.have)) {
        behind = new Standing(3, Lack.EVENNESS, lately.even, RUN_EVENNESS, hand, "", checks, progress);
        behind.slowGap = lately.slowGap;
        behind.slowGapIn = lately.slowGapIn;
        behind.slowGapOf = lately.slowGapOf;
        behind.slowerMs = lately.hurried() ? lately.pace() : 0;
      }
    }
    return behind == null ? met(3, checks) : behind;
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
    return staffSingle(4, StatsStore.STAFF, all, STAFF_PROMPTS, STAFF_FIRST_TRY, STAFF_MEDIAN_MS, STAFF_SLOWEST_MS);
  }

  /** Reading two stacked notes on the treble staff, struck together with the right hand. */
  private static Standing staffPairs(List<Rep> all) {
    List<Prompt> prompts = prompts(StatsStore.forMode(all, StatsStore.STAFF_PAIR), STAFF_PAIR_PROMPTS);
    Basics b = new Basics(prompts, STAFF_PAIR_PROMPTS, STAFF_PAIR_FIRST_TRY, STAFF_PAIR_MEDIAN_MS);
    List<Check> checks = new ArrayList<>();
    b.addChecks(checks, STAFF_PAIR_PROMPTS, STAFF_PAIR_FIRST_TRY, STAFF_PAIR_MEDIAN_MS, 0);
    return b.met() ? met(5, checks) : new Standing(5, b.lack, b.have, b.want, 0, "", checks, b.progress);
  }

  /** Reading single notes from the bass staff with the left hand. A key in the wrong octave is a miss here too. */
  private static Standing staffBass(List<Rep> all) {
    return staffSingle(7, StatsStore.STAFF_BASS, all, STAFF_BASS_PROMPTS, STAFF_BASS_FIRST_TRY, STAFF_BASS_MEDIAN_MS, STAFF_BASS_SLOWEST_MS);
  }

  private static Standing staffSingle(int step, int mode, List<Rep> all, int need, int firstTry, int medianMs, int slowestMs) {
    List<Prompt> prompts = prompts(StatsStore.forMode(all, mode), need);
    Basics b = new Basics(prompts, need, firstTry, medianMs);
    int slowest = at(b.sortedTimes, .9);
    float pSlowest = slowest <= 0 ? 0f : down(slowest, slowestMs);
    float progress = b.progress * pSlowest;
    List<Check> checks = new ArrayList<>();
    b.addChecks(checks, need, firstTry, medianMs, 0);
    boolean enough = b.count >= PART_MIN;
    checks.add(new Check(Lack.SLOWEST, enough && slowest > 0 ? slowest : -1, slowestMs, 0, "",
        enough && slowest > 0 && slowest <= slowestMs, pSlowest));
    if (!b.met()) return new Standing(step, b.lack, b.have, b.want, 0, "", checks, progress);
    return slowest > slowestMs ? new Standing(step, Lack.SLOWEST, slowest, slowestMs, 0, "", checks, progress) : met(step, checks);
  }

  /**
   * Keeping time with the click in both metres. Each metre is judged on its latest notes played at
   * the mark's tempo. Missed notes and extra presses reduce accuracy as they do in the phrase,
   * without counting toward the number played. Older rows have only the timing of the press.
   */
  private static Standing rhythm(List<Rep> all) {
    List<Rep> rows = StatsStore.forMode(all, StatsStore.RHYTHM);
    List<Check> checks = new ArrayList<>();
    float sumProgress = 0f;
    Lack firstLack = Lack.NOTHING;
    int firstHave = 0, firstWant = 0, firstMetre = 0;
    String firstPart = "";
    for (int metre : RHYTHM_METRES) {
      int notes = 0, inTime = 0, penalties = 0;
      for (int i = rows.size() - 1; i >= 0 && notes < RHYTHM_NOTES; i--) {
        Rep r = rows.get(i);
        if (r.metre != metre || r.bpm < Rhythm.MARK_LOW_BPM || r.bpm > Rhythm.MARK_HIGH_BPM) continue;
        notes++;
        penalties += r.rhythmPenalties;
        if (r.correct) inTime++;
      }
      int pct = Rhythm.share(inTime, notes + penalties);
      float pMetre = up(notes, RHYTHM_NOTES) * (notes == 0 ? 0f : up(pct, RHYTHM_IN_TIME));
      sumProgress += pMetre;
      String label = metre + "/4";
      if (notes < RHYTHM_NOTES) {
        checks.add(new Check(Lack.RHYTHM_NOTES, notes, RHYTHM_NOTES, 0, label, false, pMetre));
        if (firstLack == Lack.NOTHING) {
          firstLack = Lack.RHYTHM_NOTES; firstHave = notes; firstWant = RHYTHM_NOTES; firstMetre = metre; firstPart = label;
        }
      } else {
        boolean ok = pct >= RHYTHM_IN_TIME;
        checks.add(new Check(Lack.RHYTHM_IN_TIME, pct, RHYTHM_IN_TIME, 0, label, ok, up(pct, RHYTHM_IN_TIME)));
        if (!ok && firstLack == Lack.NOTHING) {
          firstLack = Lack.RHYTHM_IN_TIME; firstHave = pct; firstWant = RHYTHM_IN_TIME; firstMetre = metre; firstPart = label;
        }
      }
    }
    float progress = sumProgress / RHYTHM_METRES.length;
    if (firstLack == Lack.NOTHING) return met(6, checks);
    Standing s = new Standing(6, firstLack, firstHave, firstWant, 0, firstPart, checks, progress);
    s.metre = firstMetre;
    return s;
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
    float progress = up(streak, Scale.MARK_RUNS);
    List<Check> checks = Collections.singletonList(new Check(Lack.SCALE_RUNS, streak, Scale.MARK_RUNS, 0, "", streak >= Scale.MARK_RUNS, progress));
    return streak >= Scale.MARK_RUNS ? met(step, checks) : new Standing(step, Lack.SCALE_RUNS, streak, Scale.MARK_RUNS, 0, "", checks, progress);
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
