package com.pianoreflex.trainer;

import android.content.res.Resources;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What has happened in the round being played: how many prompts were answered and missed, how long the
 * answers took, on which keys, and what that comes to when the round is over. It holds figures and works
 * things out from them; what is shown, said or saved is the activity's business.
 */
final class RoundTally {
  private static final String[] WHITE = {"C", "D", "E", "F", "G", "A", "B"};
  /** Enough slots for white keys (7), sharp/flat black-key names (10), or all 12 pitch classes in Mixed review. */
  private static final int MAX_KEYS = 12;

  /** Prompts answered rightly, and wrong keys counted against the round. */
  int done, misses;
  /** Quick right answers lately, from 0 to {@link Progress#MOMENTUM_MAX}. Carried from one round into the next. */
  int momentum;
  /** The average over the week before the round began, to compare it with; 0 when there is none. */
  int weekAvgAtStart;
  /** Right notes that the finger check saw played with the other hand, or another finger, and that stood as right. */
  int wrongHand, wrongFinger;
  /** Right keys turned down for the hand, or the finger, that played them: counted among the wrong, and asked for again. */
  int againHand, againFinger;
  /** The times of the right answers added up, in milliseconds. */
  long sum;
  /** Per key in the active drill: total right-answer ms, count of right answers, and misses. */
  final int[] keySum = new int[MAX_KEYS], keyCount = new int[MAX_KEYS], keyMiss = new int[MAX_KEYS];
  /** Right answers per underlying {@link StatsStore} mode in this round (used by Mixed review summary). */
  final int[] modeDone = new int[StatsStore.ALL_MODES];
  /** Keys that went up a level in this round, as they are to be listed. */
  final List<String> levelUps = new ArrayList<>();
  /** Both hands: the time between the two. Runs: how even each was, how long it took, and which gap was slowest. */
  final List<Integer> gaps = new ArrayList<>(), even = new ArrayList<>(), runMs = new ArrayList<>();
  final int[] runSlowGap = new int[8];
  int runGapSamples;

  /** A new round. Momentum is kept: it belongs to the playing, not to the round. */
  void reset() {
    done = 0; misses = 0; sum = 0L; wrongHand = 0; wrongFinger = 0; againHand = 0; againFinger = 0;
    Arrays.fill(keySum, 0);
    Arrays.fill(keyCount, 0);
    Arrays.fill(keyMiss, 0);
    Arrays.fill(modeDone, 0);
    Arrays.fill(runSlowGap, 0);
    runGapSamples = 0;
    levelUps.clear();
    gaps.clear(); even.clear(); runMs.clear();
  }

  /** Records which finger-to-finger gap was longest in a finished whole run. */
  void recordRunGap(int gap) {
    if (gap >= 0 && gap < runSlowGap.length) {
      runSlowGap[gap]++;
      runGapSamples++;
    }
  }

  /** Returns the gap index that was longest in at least 40% of runs (min 2), or -1 if no clear habit. */
  int dominantRunGap() {
    if (runGapSamples < 2) return -1;
    int best = -1, bestCount = 0;
    for (int i = 0; i < runSlowGap.length; i++) {
      if (runSlowGap[i] > bestCount) { bestCount = runSlowGap[i]; best = i; }
    }
    return bestCount * 5 >= runGapSamples * 2 ? best : -1;
  }

  /** Records one right answer under its underlying {@link StatsStore} mode. */
  void recordMode(int mode) {
    if (mode >= 0 && mode < modeDone.length) modeDone[mode]++;
  }

  /** A wrong key while [key] was asked for. */
  void missed(int key) {
    misses++;
    keyMiss[key]++;
  }

  /**
   * A right answer on [key] after [el] ms.
   *
   * @param gap the time between the hands, or negative when one hand played.
   * @param run how long a run took, or negative when it was not a run.
   * @param evenness how even the run was.
   */
  void answered(int key, int el, int gap, int run, int evenness) {
    if (gap >= 0) gaps.add(gap);
    if (run >= 0) { even.add(evenness); runMs.add(run); }
    done++; sum += el; keySum[key] += el; keyCount[key]++;
  }

  /** The average time of the right answers. Only once there is one. */
  int average() { return (int) (sum / done); }

  /** Of every hundred keys counted, how many were right. */
  int accuracy() { return done * 100 / (done + misses); }

  /** How even the runs were on average, in per cent. Only once there is one. */
  int evenness() {
    int all = 0;
    for (int e : even) all += e;
    return even.isEmpty() ? 0 : all / even.size();
  }

  int keyAverage(int i) { return keySum[i] / keyCount[i]; }

  /** Average time on a key this round, with each wrong key counted as half a second lost. */
  int keyScore(int i) { return keyAverage(i) + 500 * keyMiss[i]; }

  /** The key that went worst, or -1 when none was answered. */
  int slowest() {
    int slowest = -1;
    for (int i = 0; i < MAX_KEYS; i++) {
      if (keyCount[i] == 0) continue;
      if (slowest < 0 || keyScore(i) > keyScore(slowest)) slowest = i;
    }
    return slowest;
  }

  /** The key that went best, or -1 when none was answered. */
  int fastest() {
    int fastest = -1;
    for (int i = 0; i < MAX_KEYS; i++) {
      if (keyCount[i] == 0) continue;
      if (fastest < 0 || keyScore(i) < keyScore(fastest)) fastest = i;
    }
    return fastest;
  }

  private int keysPlayed() {
    int played = 0;
    for (int count : keyCount) if (count > 0) played++;
    return played;
  }

  /** The round as one line for the diagnostic log. */
  String endedLine() {
    return "round ended, " + done + " right, " + misses + " wrong" + (done > 0 ? ", average " + sum / done + " ms" : "")
        + (againHand > 0 ? ", " + againHand + " of the wrong ones the right key with the other hand" : "")
        + (againFinger > 0 ? ", " + againFinger + " of the wrong ones the right key with another finger" : "")
        + (wrongHand > 0 ? ", " + wrongHand + " of the right ones with the other hand" : "")
        + (wrongFinger > 0 ? ", " + wrongFinger + " of the right ones with another finger" : "");
  }

  /**
   * The round in three short lines for the card at the keys, where the summary in the app's window is out of
   * sight: the average, how that and the accuracy compare, and the key to watch with the way back in.
   *
   * @param last the average of the last round played this way, or 0 when there was none.
   * @param runs the round was of runs.
   * @param sprint the round was against the clock, and [sprintNewBest] whether more were answered than ever before.
   */
  String[] recap(Resources res, int last, boolean runs, boolean sprint, boolean sprintNewBest) {
    return recap(res, last, runs, sprint, sprintNewBest, WHITE);
  }

  String[] recap(Resources res, int last, boolean runs, boolean sprint, boolean sprintNewBest, String[] keyNames) {
    int avg = average();
    String right = res.getString(R.string.card_recap_right, accuracy());
    int slowest = slowest();
    boolean needsWatch = !runs && keysPlayed() > 1 && (keyMiss[slowest] > 0 || keyAverage(slowest) > avg + 150);
    String again = needsWatch ? res.getString(R.string.card_recap_watch, keyNames[slowest])
        : res.getString(misses == 0 ? R.string.card_recap_clean : R.string.card_recap_again);
    if (sprint) {
      String headline = res.getString(R.string.sprint_summary_headline, done);
      String prefix = sprintNewBest ? res.getString(R.string.sprint_new_best) + " · " : "";
      String avgStr = res.getString(R.string.guide_card_summary, Ui.seconds(avg));
      return new String[]{headline, prefix + avgStr + " · " + right + "\n" + again};
    }
    if (runs && !even.isEmpty()) {
      int ev = evenness();
      int pause = dominantRunGap();
      String tip;
      if (ev >= Progress.EVEN_GOOD) {
        tip = res.getString(R.string.card_recap_run_smooth);
      } else if (pause >= 0) {
        int[] f = RunJudge.Way.WHOLE.finger;
        tip = res.getString(R.string.card_recap_run_pause, f[pause], f[pause + 1]);
      } else {
        tip = res.getString(R.string.card_recap_run_slower);
      }
      return new String[]{
          res.getString(R.string.card_recap_run_headline, ev),
          right + " · " + tip + "\n" + res.getString(R.string.card_recap_again)
      };
    }
    String against = last == 0 ? res.getQuantityString(runs ? R.plurals.card_recap_runs : R.plurals.card_recap_notes, done, done)
        : last - avg >= 50 ? res.getString(R.string.card_recap_faster, Ui.seconds(last - avg))
        : avg - last >= 50 ? res.getString(R.string.card_recap_slower, Ui.seconds(avg - last))
        : res.getString(R.string.card_recap_level);
    return new String[]{res.getString(R.string.guide_card_summary, Ui.seconds(avg)), against + " · " + right + "\n" + again};
  }
}
