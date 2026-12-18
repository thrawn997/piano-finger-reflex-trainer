package com.pianoreflex.trainer;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Interleaved Mixed review scheduling across the player's learned single-prompt drills:
 * Letters, Finger + key, Black keys, Treble staff, and Bass staff.
 *
 * <p>Each prompt chooses an eligible drill weighted toward the player's weakest and most overdue
 * combinations via {@link PromptPicker}, avoiding unnecessary back-to-back repeats of the same
 * drill or physical key while keeping every answered press attributed to its true underlying
 * {@link StatsStore} mode.
 */
final class MixedReview {
  /** Single-prompt drills that can participate in a Mixed review round, in canonical order. */
  static final int[] ELIGIBLE_MODES = {
      StatsStore.LETTERS,
      StatsStore.FINGER,
      StatsStore.BLACK,
      StatsStore.STAFF,
      StatsStore.STAFF_BASS
  };
  /** Minimum number of learned eligible drills required before Mixed review becomes available. */
  static final int MIN_DRILLS = 2;

  private static final double DRILL_SHARPNESS = 0.85;
  private static final double EVEN_SHARE = 0.28;
  /** When only two drills are eligible, strongly prefer switching while still letting a much weaker drill lead. */
  private static final double TWO_DRILL_REPEAT_PENALTY = 0.10;
  private static final double WAITING_RETRY_BOOST = 0.25;

  private MixedReview() {}

  static boolean isEligibleMode(int mode) {
    for (int m : ELIGIBLE_MODES) if (m == mode) return true;
    return false;
  }

  /** Returns the eligible single-prompt drills in which {@code history} has at least one saved press. */
  static List<Integer> eligibleDrills(List<Rep> history) {
    boolean[] seen = new boolean[StatsStore.ALL_MODES];
    if (history != null) {
      for (Rep r : history) {
        int m = r.mode();
        if (m >= 0 && m < seen.length) seen[m] = true;
      }
    }
    List<Integer> out = new ArrayList<>(ELIGIBLE_MODES.length);
    for (int m : ELIGIBLE_MODES) {
      if (seen[m]) out.add(m);
    }
    return out;
  }

  /** True once the player has history in at least two eligible single-prompt drills. */
  static boolean available(List<Rep> history) {
    return eligibleDrills(history).size() >= MIN_DRILLS;
  }

  /** Maps a previous prompt's pitch class (0..11) into {@code nextMode}'s note index, or -1 if opposite key color. */
  static int avoidNoteFor(int nextMode, int prevSemitone) {
    if (prevSemitone < 0) return -1;
    int semi = Math.floorMod(prevSemitone, 12);
    if (nextMode == StatsStore.BLACK) {
      String sharp = StatsStore.blackNameForSemitone(semi, false);
      return sharp == null ? -1 : StatsStore.blackNoteIndex(sharp);
    }
    for (int i = 0; i < StatsStore.WHITE_NOTES.length; i++) {
      if (StatsStore.noteSemitone(StatsStore.WHITE_NOTES[i]) == semi) return i;
    }
    return -1;
  }

  /**
   * Summarises how urgently an eligible drill needs practice from its {@link PromptPicker}.
   * Blends the top three neediest allowed combinations (so a few weak or overdue items in a
   * larger pool like Finger + key are not diluted) with the overall mean need and pending retries.
   */
  static double drillNeed(PromptPicker picker, int mode, int handFilter, boolean staffFingers) {
    if (picker == null) return 0.0;
    boolean bass = mode == StatsStore.STAFF_BASS;
    boolean treble = mode == StatsStore.STAFF;
    boolean rightAllowed = !bass && (treble || handFilter != 2);
    boolean leftAllowed = bass || (!treble && handFilter != 1);
    boolean noFinger = PracticeRound.noFinger(mode) || ((treble || bass) && !staffFingers);
    int fFrom = noFinger ? 0 : 1;
    int fTo = noFinger ? 0 : 5;
    double boost = picker.waiting() > 0 ? WAITING_RETRY_BOOST : 0.0;
    return picker.drillUrgency(rightAllowed, leftAllowed, fFrom, fTo) + boost;
  }

  /**
   * Chooses the next drill mode from {@code eligible}, weighted by weak/overdue need and
   * interleaving across drills to avoid unnecessary back-to-back repeats.
   */
  static int chooseDrill(List<Integer> eligible, PromptPicker[] pickers, int handFilter,
      boolean staffFingers, boolean weakSpots, int lastMode, int streak, Random rng) {
    if (eligible == null || eligible.isEmpty()) return StatsStore.LETTERS;
    if (eligible.size() == 1) return eligible.get(0);

    boolean forbidRepeat = !weakSpots || eligible.size() >= 3 || streak >= 2;
    List<Integer> candidates = new ArrayList<>(eligible.size());
    for (int m : eligible) {
      if (forbidRepeat && m == lastMode) continue;
      candidates.add(m);
    }
    if (candidates.isEmpty()) candidates.addAll(eligible);
    if (!weakSpots) return candidates.get(rng.nextInt(candidates.size()));

    double[] raw = new double[candidates.size()];
    double maxNeed = Double.NEGATIVE_INFINITY;
    double[] needs = new double[candidates.size()];
    for (int i = 0; i < candidates.size(); i++) {
      int m = candidates.get(i);
      PromptPicker p = pickers != null && m >= 0 && m < pickers.length ? pickers[m] : null;
      needs[i] = drillNeed(p, m, handFilter, staffFingers);
      if (needs[i] > maxNeed) maxNeed = needs[i];
    }
    double totalRaw = 0.0;
    for (int i = 0; i < candidates.size(); i++) {
      raw[i] = Math.exp((needs[i] - maxNeed) / DRILL_SHARPNESS);
      totalRaw += raw[i];
    }
    double even = 1.0 / candidates.size();
    double[] probs = new double[candidates.size()];
    double total = 0.0;
    for (int i = 0; i < candidates.size(); i++) {
      double p = (1.0 - EVEN_SHARE) * raw[i] / totalRaw + EVEN_SHARE * even;
      if (candidates.get(i) == lastMode) p *= TWO_DRILL_REPEAT_PENALTY;
      probs[i] = p;
      total += p;
    }
    double r = rng.nextDouble() * total, sum = 0.0;
    for (int i = 0; i < candidates.size(); i++) {
      sum += probs[i];
      if (r < sum) return candidates.get(i);
    }
    return candidates.get(candidates.size() - 1);
  }
}
