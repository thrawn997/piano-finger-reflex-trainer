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
  static final int[] BACK_GAPS = {3, 8, 18}, BACK_SPREADS = {3, 5, 7};
  static final int BACK_AFTER = BACK_GAPS[0], BACK_SPREAD = BACK_SPREADS[0];
  private static final double SHARPNESS = .55, EVEN_SHARE = .20, STALE_AFTER = 70;

  /** One thing to ask for. */
  static final class Pick {
    final boolean right;
    final int finger, note;
    /** Why it was chosen, for the diagnostic log. */
    final String why;

    Pick(boolean right, int finger, int note, String why) { this.right = right; this.finger = finger; this.note = note; this.why = why; }
  }

  private final double[][][] time = new double[2][FINGERS][NOTES], miss = new double[2][FINGERS][NOTES];
  private final int[][][] count = new int[2][FINGERS][NOTES], last = new int[2][FINGERS][NOTES], retries = new int[2][FINGERS][NOTES];
  private final double[][] fingerTime = new double[2][FINGERS], fingerMiss = new double[2][FINGERS];
  private final double[] noteTime = new double[NOTES], noteMiss = new double[NOTES];
  private final int[] pace = new int[PACE_OVER];
  private int paced, clock, warmAt;
  /** Combinations to come back to, and the prompt each is due at. */
  private final List<int[]> back = new ArrayList<>();

  PromptPicker() {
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
    PromptPicker picker = new PromptPicker();
    int i = 0;
    while (i < reps.size()) {
      Rep first = reps.get(i);
      int j = i;
      while (j + 1 < reps.size() && !reps.get(j).correct && same(first, reps.get(j + 1))) j++;
      Rep end = reps.get(j);
      int note = first.note == null || first.note.isEmpty() ? -1 : "CDEFGAB".indexOf(first.note.charAt(0));
      if (note >= 0 && first.finger >= 0 && first.finger < FINGERS) {
        picker.answered(first.rightHand, first.finger, note, first.correct, end.correct ? end.ms : -1, null);
      }
      i = j + 1;
    }
    picker.back.clear();
    if (picker.clock > 0) picker.warmAt = picker.clock + WARMUP_PROMPTS;
    return picker;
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
    int h = right ? 1 : 0;
    clock++;
    double missed = firstTry ? 0 : 1;
    miss[h][finger][note] += CELL * (missed - miss[h][finger][note]);
    fingerMiss[h][finger] += GROUP * (missed - fingerMiss[h][finger]);
    noteMiss[note] += NOTE * (missed - noteMiss[note]);
    count[h][finger][note]++;
    last[h][finger][note] = clock;
    boolean hunted = false;
    if (ms >= 0) {
      int took = Math.min(ms, LONGEST_MS);
      boolean distracted = ms > DISTRACTED_MS;
      hunted = !distracted && clock > warmAt && paced >= PACE_FROM && took > HUNTED * usual();
      time[h][finger][note] += CELL * (took - time[h][finger][note]);
      fingerTime[h][finger] += GROUP * (took - fingerTime[h][finger]);
      noteTime[note] += NOTE * (took - noteTime[note]);
      pace[paced++ % PACE_OVER] = took;
    }
    if (rng != null) {
      if (firstTry && !hunted) {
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

  private double blended(double own, double ofFinger, double ofNote, int times) {
    double trust = times / (times + 4.0);
    return trust * own + (1 - trust) * (ofFinger + ofNote) / 2;
  }

  /** How much a combination needs practice: nought is on the pace aimed for and sure. */
  double need(boolean right, int finger, int note) {
    int h = right ? 1 : 0;
    double aim = AIM * usual();
    double slow = blended(time[h][finger][note], fingerTime[h][finger], noteTime[note], count[h][finger][note]);
    double missed = blended(miss[h][finger][note], fingerMiss[h][finger], noteMiss[note], count[h][finger][note]);
    double stale = count[h][finger][note] == 0 ? 1 : Math.min(1, (clock - last[h][finger][note]) / STALE_AFTER);
    return Math.max(-1, Math.min(2.5, (slow - aim) / aim + 2 * missed + .3 * stale));
  }

  /**
   * The next thing to ask for.
   *
   * @param rightAllowed, leftAllowed which hands may be asked for.
   * @param fingerFrom, fingerTo the fingers that may be asked for, both included: 0 and 0 where none is named.
   * @param was what was asked for last, which is not asked for twice running, or null.
   */
  Pick pick(boolean rightAllowed, boolean leftAllowed, int fingerFrom, int fingerTo, Pick was, Random rng) {
    for (int i = 0; i < back.size(); i++) {
      int[] due = back.get(i);
      if (due[3] > clock + 1) continue;
      boolean right = due[0] == 1;
      if (right ? !rightAllowed : !leftAllowed) continue;
      if (due[1] < fingerFrom || due[1] > fingerTo) continue;
      if (was != null && was.right == right && was.finger == due[1] && was.note == due[2]) continue;
      back.remove(i);
      return new Pick(right, due[1], due[2], "back after a miss or a slow one");
    }
    List<int[]> cells = new ArrayList<>();
    List<Double> weights = new ArrayList<>();
    double total = 0;
    for (int h = 0; h < 2; h++) {
      if (h == 1 ? !rightAllowed : !leftAllowed) continue;
      for (int f = fingerFrom; f <= fingerTo; f++) {
        for (int n = 0; n < NOTES; n++) {
          if (was != null && was.right == (h == 1) && was.finger == f && was.note == n) continue;
          double need = need(h == 1, f, n);
          // A reach along the keys with the same hand is practice the same key twice over is not,
          // centred so staying on the same hand is not favoured over switching hands.
          if (was != null && was.right == (h == 1)) need += .05 * (Math.abs(n - was.note) - 2.3);
          double weight = Math.exp(need / SHARPNESS);
          cells.add(new int[] {h, f, n});
          weights.add(weight);
          total += weight;
        }
      }
    }
    if (cells.isEmpty()) return new Pick(rightAllowed, fingerFrom, rng.nextInt(NOTES), "nothing else to ask for");
    // What is quick and sure is still asked for now and then: a share of the prompts is dealt evenly.
    double even = 1.0 / cells.size();
    double r = rng.nextDouble(), sum = 0;
    int chosen = cells.size() - 1;
    double share = even;
    for (int i = 0; i < cells.size(); i++) {
      double p = (1 - EVEN_SHARE) * weights.get(i) / total + EVEN_SHARE * even;
      sum += p;
      if (r < sum) { chosen = i; share = p; break; }
    }
    int[] cell = cells.get(chosen);
    return new Pick(cell[0] == 1, cell[1], cell[2], String.format(Locale.US, "%.1f times an even share, usual pace %d ms", share / even, usual()));
  }

  /** The chance of each combination being asked for next with nothing waiting to come back, for tests and the log. */
  double share(boolean right, int finger, int note, boolean rightAllowed, boolean leftAllowed, int fingerFrom, int fingerTo) {
    double total = 0, own = 0;
    int cells = 0;
    for (int h = 0; h < 2; h++) {
      if (h == 1 ? !rightAllowed : !leftAllowed) continue;
      for (int f = fingerFrom; f <= fingerTo; f++) {
        for (int n = 0; n < NOTES; n++) {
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
