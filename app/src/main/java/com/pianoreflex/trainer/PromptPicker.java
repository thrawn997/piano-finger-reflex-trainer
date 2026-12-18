package com.pianoreflex.trainer;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Chooses what to ask for next so that practice goes where it is needed. Every combination of hand,
 * finger and key is followed on its own: how long it takes the player lately, and how often it is missed
 * at the first try. A combination that is slow or missed is asked for more often, one that is quick and
 * sure less often but never not at all, and one that was just missed or hunted for comes back a few
 * prompts later, once the hand has been somewhere else.
 *
 * <p>What is slow is measured against the player's own recent pace and not against a fixed time, so the
 * choice keeps its edge as the player gets quicker. A combination played only a few times borrows from
 * what is known of its key and of its finger.
 */
final class PromptPicker {
  static final int NOTES = 7;
  static final int BLACK_NOTES = StatsStore.BLACK_NOTES.length;
  /** Finger 0 is a prompt that names no finger. */
  static final int FINGERS = 6;
  /** A prompt left unanswered while the player looked away says nothing about the fingers: times count up to this. */
  static final int LONGEST_MS = 6000;
  /** Longer clean solves are treated as pauses away from the keys, not slow hunts to re-queue. */
  static final int DISTRACTED_MS = 10000;
  /** Slow-only re-queues wait this many prompts into a resumed session so cold hands can warm up. */
  static final int WARMUP_PROMPTS = 8;
  static final int START_MS = 2600;
  static final double START_MISS = .10;
  private static final double CELL = .28, GROUP = .15, NOTE = .12;
  private static final int PACE_OVER = 50, PACE_FROM = 8;
  /** The pace to aim for is a little quicker than the player's own. */
  private static final double AIM = .85;
  /** Slower than this many times the usual pace, a prompt was hunted for, and comes back like a missed one. */
  static final double HUNTED = 1.35;
  static final int[] BACK_GAPS = {5, 10, 20}, BACK_SPREADS = {4, 5, 7};
  static final int BACK_AFTER = BACK_GAPS[0], BACK_SPREAD = BACK_SPREADS[0];
  /** Clean hits within this many prompts of a struggle carry short-term echo and update long-term pace lightly. */
  static final int ECHO_WINDOW = 12;
  static final double RETRY_DISCOUNT = .35;
  /** Rolling live-session window used to softly cap single-finger and single-note clustering. */
  static final int WINDOW = 20;
  private static final int NOTE_CAP = 4;
  private static final double ADJ_FINGER_DECAY = .60, ADJ_NOTE_DECAY = .55, CAP_DECAY = .18;
  private static final double SHARPNESS = .55, EVEN_SHARE = .16, REFRESH_SHARE = .14, STALE_AFTER = 70;
  static final long DAY_MS = 86_400_000L;
  /** Within one wall-clock day, forgetting-curve decay stays off so same-day sessions behave as before. */
  static final double DECAY_START_DAYS = 1.0;
  /** Baseline half-life in days for a newly seen or shaky combination, growing with clean hits. */
  static final double BASE_STABILITY_DAYS = 2.0;
  /** Upper bound on stability in days for a thoroughly consolidated combination. */
  static final double MAX_STABILITY_DAYS = 21.0;
  /** Smooth upper bound on elapsed-day need boost so overdue items rise without swamping acute misses. */
  static final double MAX_DECAY_BOOST = .65;
  /** Wall-clock days without practice after which a picked prompt notes its refresh reason in the log. */
  static final int STALE_DAYS_REFRESH = 5;
  private static final int MAX_CLEAN_STREAK = 8;
  private static final double STABILITY_GROWTH = 1.45;

  /** One thing to ask for. */
  static final class Pick {
    final boolean right;
    final int finger, note;
    /** Why it was chosen, for the diagnostic log. */
    final String why;

    Pick(boolean right, int finger, int note, String why) { this.right = right; this.finger = finger; this.note = note; this.why = why; }
  }

  final int noteCount;
  private final double[][][] time, miss;
  private final int[][][] count, last, retries, cleanStreak;
  private final long[][][] lastTs;
  private final boolean[][][] struggled;
  private final double[][] fingerTime = new double[2][FINGERS], fingerMiss = new double[2][FINGERS];
  private final double[] noteTime, noteMiss;
  private final int[] pace = new int[PACE_OVER];
  private final int[] recentHand = new int[WINDOW], recentFinger = new int[WINDOW], recentNote = new int[WINDOW];
  private int paced, clock, warmAt, recentCount;
  private long referenceNowMs;
  /** Combinations to come back to, and the prompt each is due at. */
  private final List<int[]> back = new ArrayList<>();

  PromptPicker() { this(NOTES); }

  PromptPicker(int noteCount) {
    this.noteCount = noteCount;
    time = new double[2][FINGERS][noteCount];
    miss = new double[2][FINGERS][noteCount];
    count = new int[2][FINGERS][noteCount];
    last = new int[2][FINGERS][noteCount];
    retries = new int[2][FINGERS][noteCount];
    cleanStreak = new int[2][FINGERS][noteCount];
    lastTs = new long[2][FINGERS][noteCount];
    struggled = new boolean[2][FINGERS][noteCount];
    noteTime = new double[noteCount];
    noteMiss = new double[noteCount];
    for (double[][] hand : time) for (double[] finger : hand) Arrays.fill(finger, START_MS);
    for (double[][] hand : miss) for (double[] finger : hand) Arrays.fill(finger, START_MISS);
    for (double[] hand : fingerTime) Arrays.fill(hand, START_MS);
    for (double[] hand : fingerMiss) Arrays.fill(hand, START_MISS);
    Arrays.fill(noteTime, START_MS);
    Arrays.fill(noteMiss, START_MISS);
  }

  /**
   * What the saved presses of one way of practising say. Rows that follow one another for the same hand,
   * finger and key are one prompt: missed at the first try if the first of them was wrong, and answered
   * by the last of them if that was right.
   */
  static PromptPicker from(List<Rep> reps) {
    boolean black = !reps.isEmpty() && reps.get(0).mode() == StatsStore.BLACK;
    return from(reps, black ? StatsStore.BLACK : StatsStore.LETTERS);
  }

  static PromptPicker from(List<Rep> reps, int mode) {
    return from(reps, mode, 0L);
  }

  /**
   * Rebuilds picker state from saved history and sets wall-clock reference {@code nowMs} for
   * cross-session retention decay. When {@code nowMs <= 0}, the latest saved timestamp is used so
   * multi-day gaps inside {@code reps} still register while single-session histories see zero decay.
   */
  static PromptPicker from(List<Rep> reps, int mode, long nowMs) {
    boolean black = mode == StatsStore.BLACK;
    PromptPicker picker = new PromptPicker(black ? BLACK_NOTES : NOTES);
    int i = 0;
    while (i < reps.size()) {
      Rep first = reps.get(i);
      int j = i;
      while (j + 1 < reps.size() && !reps.get(j).correct && same(first, reps.get(j + 1))) j++;
      Rep end = reps.get(j);
      int note = black ? StatsStore.blackNoteIndex(first.note)
          : first.note == null || first.note.isEmpty() ? -1 : "CDEFGAB".indexOf(first.note.charAt(0));
      if (note >= 0 && first.finger >= 0 && first.finger < FINGERS) {
        picker.answered(first.rightHand, first.finger, note, first.correct, end.correct ? end.ms : -1, end.ts, null);
      }
      i = j + 1;
    }
    if (nowMs > picker.referenceNowMs) picker.referenceNowMs = nowMs;
    picker.back.clear();
    picker.recentCount = 0;
    if (picker.clock > 0) picker.warmAt = picker.clock + WARMUP_PROMPTS;
    return picker;
  }

  /** Advances the wall-clock reference forward (e.g. when a session resumes on a later day). */
  void setReferenceNow(long nowMs) {
    if (nowMs > referenceNowMs) referenceNowMs = nowMs;
  }

  private static boolean same(Rep a, Rep b) {
    return a.rightHand == b.rightHand && a.finger == b.finger && a.note != null && a.note.equals(b.note);
  }

  /**
   * A prompt has been dealt with.
   *
   * @param firstTry whether the first key played for it was the right one, played as asked.
   * @param ms how long it took to be answered, or -1 if it never was.
   * @param rng for how soon a missed one comes back; null when only learning from what is saved.
   */
  void answered(boolean right, int finger, int note, boolean firstTry, int ms, Random rng) {
    answered(right, finger, note, firstTry, ms, 0L, rng);
  }

  /** Overload recording the wall-clock timestamp {@code tsMs} (0 when untimed) for forgetting-curve decay. */
  void answered(boolean right, int finger, int note, boolean firstTry, int ms, long tsMs, Random rng) {
    int h = right ? 1 : 0;
    int gap = count[h][finger][note] == 0 ? Integer.MAX_VALUE : clock - last[h][finger][note];
    clock++;
    boolean hunted = false;
    int took = -1;
    if (ms >= 0) {
      took = Math.min(ms, LONGEST_MS);
      boolean distracted = ms > DISTRACTED_MS;
      hunted = !distracted && clock > warmAt && paced >= PACE_FROM && took > HUNTED * usual();
    }
    // A fast clean hit right after a miss or slow hunt reflects short-term echo; discount its EMA pull
    // and wait for a clean cold hit before clearing the struggle flag.
    boolean echo = firstTry && !hunted && struggled[h][finger][note] && gap <= ECHO_WINDOW
        && (took < 0 || took < time[h][finger][note]);
    double rate = echo ? RETRY_DISCOUNT : 1.0;
    double missed = firstTry ? 0 : 1;
    miss[h][finger][note] += CELL * rate * (missed - miss[h][finger][note]);
    fingerMiss[h][finger] += GROUP * rate * (missed - fingerMiss[h][finger]);
    noteMiss[note] += NOTE * rate * (missed - noteMiss[note]);
    count[h][finger][note]++;
    last[h][finger][note] = clock;
    if (tsMs > 0L) {
      if (tsMs > lastTs[h][finger][note]) lastTs[h][finger][note] = tsMs;
      if (tsMs > referenceNowMs) referenceNowMs = tsMs;
    }
    if (took >= 0) {
      time[h][finger][note] += CELL * rate * (took - time[h][finger][note]);
      fingerTime[h][finger] += GROUP * rate * (took - fingerTime[h][finger]);
      noteTime[note] += NOTE * rate * (took - noteTime[note]);
      if (!echo) pace[paced++ % PACE_OVER] = took;
    }
    if (!firstTry || hunted) {
      struggled[h][finger][note] = true;
      cleanStreak[h][finger][note] /= 2;
    } else if (!echo) {
      struggled[h][finger][note] = false;
      if (cleanStreak[h][finger][note] < MAX_CLEAN_STREAK) cleanStreak[h][finger][note]++;
    }
    if (rng != null) {
      int slot = recentCount++ % WINDOW;
      recentHand[slot] = h;
      recentFinger[slot] = finger;
      recentNote[slot] = note;
      if (firstTry && !hunted) {
        for (int i = back.size() - 1; i >= 0; i--) {
          int[] due = back.get(i);
          if (due[0] == h && due[1] == finger && due[2] == note) back.remove(i);
        }
        retries[h][finger][note] = 0;
      } else {
        for (int[] due : back) if (due[0] == h && due[1] == finger && due[2] == note) return;
        int stage = retries[h][finger][note];
        if (stage < BACK_GAPS.length) {
          back.add(new int[] {h, finger, note, clock + BACK_GAPS[stage] + rng.nextInt(BACK_SPREADS[stage])});
          retries[h][finger][note] = stage + 1;
        }
      }
    }
  }

  /** The player's usual time for a prompt lately: the middle one of the last fifty. */
  int usual() {
    int n = Math.min(paced, PACE_OVER);
    if (n < PACE_FROM) return START_MS;
    int[] sorted = Arrays.copyOf(pace, n);
    Arrays.sort(sorted);
    return sorted[n / 2];
  }

  /** How many are waiting to come back. */
  int waiting() { return back.size(); }

  private boolean inBack(int h, int finger, int note) {
    for (int[] due : back) if (due[0] == h && due[1] == finger && due[2] == note) return true;
    return false;
  }

  private int ageOf(int h, int finger, int note) {
    return count[h][finger][note] == 0 ? clock : clock - last[h][finger][note];
  }

  private double blended(double own, double ofFinger, double ofNote, int times) {
    double trust = times / (times + 4.0);
    return trust * own + (1 - trust) * (ofFinger + ofNote) / 2;
  }

  /** Wall-clock days since this combination was last practised, or 0 when untimed or under one day. */
  double elapsedDays(boolean right, int finger, int note) {
    int h = right ? 1 : 0;
    long seen = lastTs[h][finger][note];
    if (referenceNowMs <= 0L || seen <= 0L || referenceNowMs <= seen) return 0.0;
    return (referenceNowMs - seen) / (double) DAY_MS;
  }

  /** Estimated memory stability in days: grows with consecutive clean cold hits and softens with misses. */
  double stabilityDays(boolean right, int finger, int note) {
    int h = right ? 1 : 0;
    int streak = cleanStreak[h][finger][note];
    double reliability = Math.max(0.25, 1.0 - 1.5 * miss[h][finger][note]);
    double raw = BASE_STABILITY_DAYS * Math.pow(STABILITY_GROWTH, Math.min(streak, MAX_CLEAN_STREAK)) * reliability;
    return Math.max(1.0, Math.min(MAX_STABILITY_DAYS, raw));
  }

  /** Bounded wall-clock forgetting-curve boost in [0, MAX_DECAY_BOOST], zero within the first day. */
  double retentionDecay(boolean right, int finger, int note) {
    double days = elapsedDays(right, finger, note);
    if (days <= DECAY_START_DAYS) return 0.0;
    double elapsed = days - DECAY_START_DAYS;
    double stability = stabilityDays(right, finger, note);
    return MAX_DECAY_BOOST * (elapsed / (elapsed + stability));
  }

  /** How much a combination needs practice: nought is on the pace aimed for and sure. */
  double need(boolean right, int finger, int note) {
    int h = right ? 1 : 0;
    double aim = AIM * usual();
    double slow = blended(time[h][finger][note], fingerTime[h][finger], noteTime[note], count[h][finger][note]);
    double missed = blended(miss[h][finger][note], fingerMiss[h][finger], noteMiss[note], count[h][finger][note]);
    double age = ageOf(h, finger, note);
    double stale = count[h][finger][note] == 0 ? 1 : Math.min(1, age / STALE_AFTER);
    if (age > STALE_AFTER) stale += Math.min(.8, (age - STALE_AFTER) / STALE_AFTER * .5);
    double decay = retentionDecay(right, finger, note);
    return Math.max(-1, Math.min(2.5, (slow - aim) / aim + 2 * missed + .3 * stale + decay));
  }

  /** True when two note indices refer to the same physical piano key (including enharmonic black-key spellings). */
  private boolean samePhysicalKey(int a, int b) {
    return a == b || (noteCount == BLACK_NOTES && a / 2 == b / 2);
  }

  /**
   * The next thing to ask for.
   *
   * @param rightAllowed, leftAllowed which hands may be asked for.
   * @param fingerFrom, fingerTo the fingers that may be asked for, both included: 0 and 0 where none is named.
   * @param was what was asked for last, which is not asked for twice running, or null.
   */
  Pick pick(boolean rightAllowed, boolean leftAllowed, int fingerFrom, int fingerTo, Pick was, Random rng) {
    return pick(rightAllowed, leftAllowed, fingerFrom, fingerTo, was, -1, rng);
  }

  /**
   * Overload that also avoids repeating the physical key {@code avoidNote} (when {@code >= 0})
   * across interleaved drill switches, while falling back cleanly if no other key is allowed.
   */
  Pick pick(boolean rightAllowed, boolean leftAllowed, int fingerFrom, int fingerTo, Pick was, int avoidNote, Random rng) {
    for (int i = 0; i < back.size(); i++) {
      int[] due = back.get(i);
      if (due[3] > clock + 1) continue;
      boolean right = due[0] == 1;
      if (right ? !rightAllowed : !leftAllowed) continue;
      if (due[1] < fingerFrom || due[1] > fingerTo) continue;
      if (was != null && was.right == right && was.finger == due[1] && samePhysicalKey(was.note, due[2])) continue;
      if (avoidNote >= 0 && samePhysicalKey(avoidNote, due[2])) continue;
      back.remove(i);
      return new Pick(right, due[1], due[2], "back after a miss or a slow one");
    }
    List<int[]> cells = new ArrayList<>();
    for (int h = 0; h < 2; h++) {
      if (h == 1 ? !rightAllowed : !leftAllowed) continue;
      for (int f = fingerFrom; f <= fingerTo; f++) {
        for (int n = 0; n < noteCount; n++) {
          if (was != null && was.right == (h == 1) && was.finger == f && samePhysicalKey(was.note, n)) continue;
          if (avoidNote >= 0 && samePhysicalKey(avoidNote, n)) continue;
          // Do not steal a combo already queued for spaced retry during normal sampling.
          if (inBack(h, f, n)) continue;
          cells.add(new int[] {h, f, n});
        }
      }
    }
    if (cells.isEmpty()) {
      for (int h = 0; h < 2; h++) {
        if (h == 1 ? !rightAllowed : !leftAllowed) continue;
        for (int f = fingerFrom; f <= fingerTo; f++) {
          for (int n = 0; n < noteCount; n++) {
            if (was != null && was.right == (h == 1) && was.finger == f && was.note == n) continue;
            if (avoidNote >= 0 && samePhysicalKey(avoidNote, n)) continue;
            cells.add(new int[] {h, f, n});
          }
        }
      }
    }
    if (cells.isEmpty()) {
      for (int h = 0; h < 2; h++) {
        if (h == 1 ? !rightAllowed : !leftAllowed) continue;
        for (int f = fingerFrom; f <= fingerTo; f++) {
          for (int n = 0; n < noteCount; n++) {
            if (was != null && was.right == (h == 1) && was.finger == f && was.note == n) continue;
            cells.add(new int[] {h, f, n});
          }
        }
      }
    }
    if (cells.isEmpty()) return new Pick(rightAllowed, fingerFrom, rng.nextInt(noteCount), "nothing else to ask for");

    int handsAllowed = (rightAllowed ? 1 : 0) + (leftAllowed ? 1 : 0);
    int fingerChoices = handsAllowed * (fingerTo - fingerFrom + 1);
    int poolSize = fingerChoices * noteCount;
    int fingerCap = fingerChoices > 1 ? Math.max(3, (WINDOW + fingerChoices - 1) / fingerChoices + 1) : Integer.MAX_VALUE;
    int[][] fingerWindow = new int[2][FINGERS];
    int[] noteWindow = new int[noteCount];
    int win = Math.min(recentCount, WINDOW);
    for (int i = 0; i < win; i++) {
      fingerWindow[recentHand[i]][recentFinger[i]]++;
      noteWindow[recentNote[i]]++;
    }

    // Anti-starvation floor: reserve a share of draws for combinations unseen for a full pool cycle,
    // preferring the neediest among the most overdue so slow combos cannot fall off the radar.
    if (poolSize >= 14 && clock > 0) {
      int staleAt = Math.max(poolSize, 20);
      int rescueAt = staleAt * 3;
      List<int[]> staleCells = new ArrayList<>();
      int maxAge = 0;
      for (int[] c : cells) {
        int age = ageOf(c[0], c[1], c[2]);
        if (age > maxAge) maxAge = age;
        if (age >= staleAt) staleCells.add(c);
      }
      boolean hardRescue = maxAge >= rescueAt;
      if (!staleCells.isEmpty() && (hardRescue || rng.nextDouble() < REFRESH_SHARE)) {
        int[] best = pickStale(staleCells, hardRescue, fingerWindow, noteWindow, win >= 6 ? fingerCap : Integer.MAX_VALUE, win >= 6 ? NOTE_CAP : Integer.MAX_VALUE);
        return new Pick(best[0] == 1, best[1], best[2],
            String.format(Locale.US, "due for a refresh after %d prompts, usual pace %d ms", ageOf(best[0], best[1], best[2]), usual()));
      }
    }

    double[] raw = new double[cells.size()];
    double totalRaw = 0;
    for (int i = 0; i < cells.size(); i++) {
      int[] c = cells.get(i);
      double need = need(c[0] == 1, c[1], c[2]);
      // A reach along the keys with the same hand is practice the same key twice over is not,
      // centred so staying on the same hand is not favoured over switching hands.
      if (was != null && was.right == (c[0] == 1)) {
        double reach = noteCount == BLACK_NOTES
            ? Math.abs(c[2] / 2 - was.note / 2) - 1.6
            : Math.abs(c[2] - was.note) - 2.3;
        need += .05 * reach;
      }
      raw[i] = Math.exp(need / SHARPNESS);
      totalRaw += raw[i];
    }
    // What is quick and sure is still asked for now and then: a share of the prompts is dealt evenly,
    // then softly dampened when one finger or key starts dominating the rolling 20-prompt window.
    double even = 1.0 / cells.size();
    double[] probs = new double[cells.size()];
    double total = 0;
    for (int i = 0; i < cells.size(); i++) {
      int[] c = cells.get(i);
      double p = (1 - EVEN_SHARE) * raw[i] / totalRaw + EVEN_SHARE * even;
      if (was != null) {
        if (fingerChoices > 1 && was.right == (c[0] == 1) && was.finger == c[1]) p *= ADJ_FINGER_DECAY;
        if (samePhysicalKey(was.note, c[2])) p *= ADJ_NOTE_DECAY;
      }
      if (win >= 6) {
        int fc = fingerWindow[c[0]][c[1]];
        int nc = noteWindow[c[2]];
        if (fc >= fingerCap) p *= Math.pow(CAP_DECAY, fc - fingerCap + 1);
        if (nc >= NOTE_CAP) p *= Math.pow(CAP_DECAY, nc - NOTE_CAP + 1);
      }
      probs[i] = p;
      total += p;
    }
    double r = rng.nextDouble() * total, sum = 0;
    int chosen = cells.size() - 1;
    double share = even;
    for (int i = 0; i < cells.size(); i++) {
      sum += probs[i];
      if (r < sum) { chosen = i; share = probs[i] / total; break; }
    }
    int[] cell = cells.get(chosen);
    boolean chosenRight = cell[0] == 1;
    double days = elapsedDays(chosenRight, cell[1], cell[2]);
    double decay = retentionDecay(chosenRight, cell[1], cell[2]);
    String why = days >= STALE_DAYS_REFRESH && decay >= .25
        ? String.format(Locale.US, "due for a refresh after %d days (%.1f times an even share, usual pace %d ms)",
            Math.round(days), share / even, usual())
        : String.format(Locale.US, "%.1f times an even share, usual pace %d ms", share / even, usual());
    return new Pick(chosenRight, cell[1], cell[2], why);
  }

  private int[] pickStale(List<int[]> staleCells, boolean hardRescue, int[][] fingerWindow, int[] noteWindow, int fingerCap, int noteCap) {
    if (hardRescue) {
      int[] oldest = staleCells.get(0);
      int oldestAge = ageOf(oldest[0], oldest[1], oldest[2]);
      double oldestNeed = need(oldest[0] == 1, oldest[1], oldest[2]);
      for (int i = 1; i < staleCells.size(); i++) {
        int[] c = staleCells.get(i);
        int age = ageOf(c[0], c[1], c[2]);
        double nd = need(c[0] == 1, c[1], c[2]);
        if (age > oldestAge || (age == oldestAge && nd > oldestNeed)) {
          oldest = c;
          oldestAge = age;
          oldestNeed = nd;
        }
      }
      return oldest;
    }
    List<int[]> pool = new ArrayList<>();
    for (int[] c : staleCells) {
      if (fingerWindow[c[0]][c[1]] < fingerCap && noteWindow[c[2]] < noteCap) pool.add(c);
    }
    if (pool.isEmpty()) pool = staleCells;
    pool.sort((a, b) -> Integer.compare(ageOf(b[0], b[1], b[2]), ageOf(a[0], a[1], a[2])));
    int top = Math.min(5, pool.size());
    int[] best = pool.get(0);
    double bestNeed = need(best[0] == 1, best[1], best[2]);
    for (int i = 1; i < top; i++) {
      int[] c = pool.get(i);
      double nd = need(c[0] == 1, c[1], c[2]);
      if (nd > bestNeed) { best = c; bestNeed = nd; }
    }
    return best;
  }

  /**
   * Scale-invariant urgency of this drill for cross-drill Mixed review scheduling. Combines
   * relative slowness (using a neutral pace before {@link #PACE_FROM} reps so early drills are
   * not suppressed), miss rate, cross-session forgetting-curve decay, modest exploration for
   * unseen combinations, and any queued retries.
   */
  double drillUrgency(boolean rightAllowed, boolean leftAllowed, int fingerFrom, int fingerTo) {
    double aim = paced >= PACE_FROM ? AIM * usual() : 900.0;
    double top1 = Double.NEGATIVE_INFINITY, top2 = Double.NEGATIVE_INFINITY, top3 = Double.NEGATIVE_INFINITY;
    double sum = 0.0;
    int seenCount = 0;
    for (int h = 0; h < 2; h++) {
      if (h == 1 ? !rightAllowed : !leftAllowed) continue;
      for (int f = fingerFrom; f <= fingerTo; f++) {
        for (int n = 0; n < noteCount; n++) {
          double score;
          if (count[h][f][n] == 0) {
            // Unseen combination: mild exploration pull without exploding START_MS / usual().
            score = 0.35;
          } else {
            double slow = blended(time[h][f][n], fingerTime[h][f], noteTime[n], count[h][f][n]);
            double missed = blended(miss[h][f][n], fingerMiss[h][f], noteMiss[n], count[h][f][n]);
            double speedNeed = Math.max(-0.5, Math.min(1.2, (slow - aim) / aim));
            double decay = retentionDecay(h == 1, f, n);
            score = speedNeed + 2.0 * missed + decay;
          }
          sum += score;
          seenCount++;
          if (score >= top1) { top3 = top2; top2 = top1; top1 = score; }
          else if (score >= top2) { top3 = top2; top2 = score; }
          else if (score > top3) { top3 = score; }
        }
      }
    }
    if (seenCount == 0) return 0.0;
    double topMean = seenCount >= 3 ? (top1 + top2 + top3) / 3.0
        : seenCount == 2 ? (top1 + top2) / 2.0 : top1;
    double mean = sum / seenCount;
    return 0.6 * topMean + 0.4 * mean;
  }

  /** The chance of each combination being asked for next with nothing waiting to come back, for tests and the log. */
  double share(boolean right, int finger, int note, boolean rightAllowed, boolean leftAllowed, int fingerFrom, int fingerTo) {
    double total = 0, own = 0;
    int cells = 0;
    for (int h = 0; h < 2; h++) {
      if (h == 1 ? !rightAllowed : !leftAllowed) continue;
      for (int f = fingerFrom; f <= fingerTo; f++) {
        for (int n = 0; n < noteCount; n++) {
          double weight = Math.exp(need(h == 1, f, n) / SHARPNESS);
          total += weight;
          cells++;
          if ((h == 1) == right && f == finger && n == note) own = weight;
        }
      }
    }
    return cells == 0 ? 0 : (1 - EVEN_SHARE) * own / total + EVEN_SHARE / cells;
  }
}
