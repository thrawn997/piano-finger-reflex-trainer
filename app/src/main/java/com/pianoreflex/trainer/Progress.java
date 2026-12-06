package com.pianoreflex.trainer;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Progression rules. Everything is measured against the player's own history, never a fixed
 * pass mark, so feedback reads as "better or worse than your usual" rather than win or lose.
 */
final class Progress {
  /** How many of the latest presses on a key decide its level; small enough to move with every press. */
  static final int WINDOW = 10;
  /** Presses needed on a key before it gets a baseline or a level. */
  static final int MIN_SAMPLES = 3;
  /** Correct presses needed on a key before a faster one is announced as a personal best. */
  static final int MIN_FOR_BEST = 5;
  /** Correct presses that make a day count towards the streak. */
  static final int DAY_MIN_PRESSES = 10;
  static final int MOMENTUM_MAX = 8;

  static final int NEW = 0, LEARNING = 1, QUICK = 2, INSTANT = 3, REFLEX = 4;

  /** One distracted press shouldn't sink a key, so each time counts as at most this. */
  private static final int CAP_MS = 4000;
  /** A wrong key in the window costs this much on top of the average time. */
  private static final int MISS_PENALTY_MS = 150;
  /** BOUND[level - 1] is the slowest typical time for a level; BOUND[level] is where its ring is full. */
  private static final int[] BOUND = {3500, 2000, 1200, 800, 500};

  static final class Mastery {
    int level = NEW;
    /** 0 to 1: how far through the current level this key is. */
    float fill = 0f;
    int typicalMs = 0, bestMs = 0, correctCount = 0;
    /** How much faster the typical time must get to reach the next level; 0 at the top level. */
    int toNextMs = 0;
  }

  private Progress() {}

  /** Mean of the latest correct presses on a key, or 0 while there are too few to compare against. */
  static int baseline(List<Rep> modeReps, String note) {
    long sum = 0;
    int n = 0;
    for (int i = modeReps.size() - 1; i >= 0 && n < WINDOW; i--) {
      Rep r = modeReps.get(i);
      if (r.correct && r.note.equals(note)) { sum += Math.min(r.ms, CAP_MS); n++; }
    }
    return n < MIN_SAMPLES ? 0 : (int) (sum / n);
  }

  static Mastery mastery(List<Rep> modeReps, String note) {
    Mastery m = new Mastery();
    List<Rep> mine = new ArrayList<>();
    for (Rep r : modeReps) {
      if (!r.note.equals(note)) continue;
      mine.add(r);
      if (r.correct) {
        m.correctCount++;
        if (m.bestMs == 0 || r.ms < m.bestMs) m.bestMs = r.ms;
      }
    }
    if (m.correctCount < MIN_SAMPLES) {
      m.fill = m.correctCount / (float) MIN_SAMPLES;
      return m;
    }
    long sum = 0;
    int hits = 0, misses = 0;
    for (int i = Math.max(0, mine.size() - WINDOW); i < mine.size(); i++) {
      Rep r = mine.get(i);
      if (r.correct) { sum += Math.min(r.ms, CAP_MS); hits++; } else misses++;
    }
    m.typicalMs = hits == 0 ? BOUND[0] : (int) (sum / hits) + MISS_PENALTY_MS * misses;
    m.level = m.typicalMs > BOUND[1] ? LEARNING : (m.typicalMs > BOUND[2] ? QUICK : (m.typicalMs > BOUND[3] ? INSTANT : REFLEX));
    float span = BOUND[m.level - 1] - BOUND[m.level];
    m.fill = Math.max(0f, Math.min(1f, (BOUND[m.level - 1] - m.typicalMs) / span));
    m.toNextMs = m.level == REFLEX ? 0 : m.typicalMs - BOUND[m.level];
    return m;
  }

  /** Hands that land within this many milliseconds of each other count as together. */
  static final int TOGETHER_MS = 60;
  /** How many recent Hands together presses the typical gap is taken from. */
  static final int GAP_WINDOW = 20;

  /** True once every one of the seven keys has reached at least the given level in these reps. */
  static boolean allKeysAt(List<Rep> modeReps, int level) {
    for (String note : new String[]{"C", "D", "E", "F", "G", "A", "B"}) if (mastery(modeReps, note).level < level) return false;
    return true;
  }

  /** Letters only is in hand once every key is at least Getting quick: time to add fingers. */
  static boolean readyForFinger(List<Rep> all) {
    return allKeysAt(StatsStore.forMode(all, StatsStore.LETTERS), QUICK);
  }

  /** Each hand on its own is at least Getting quick on every key: time to put the hands together. */
  static boolean readyForBoth(List<Rep> all) {
    return allKeysAt(StatsStore.forHand(all, true), QUICK) && allKeysAt(StatsStore.forHand(all, false), QUICK);
  }

  /** Both hands is in hand once every key is at least Getting quick there: time for five-finger runs. */
  static boolean readyForRuns(List<Rep> all) {
    return allKeysAt(StatsStore.forMode(all, StatsStore.BOTH), QUICK);
  }

  /** Middle value of the latest measured gaps between the hands, or -1 while there are fewer than three. */
  static int typicalGap(List<Rep> bothReps, int window) { return typical(bothReps, window, r -> r.gapMs); }

  /** Middle value of a measure over the latest correct reps that have it (the measure is -1 when missing). */
  static int typical(List<Rep> reps, int window, java.util.function.ToIntFunction<Rep> measure) {
    List<Integer> values = new ArrayList<>();
    for (int i = reps.size() - 1; i >= 0 && values.size() < window; i--) {
      Rep r = reps.get(i);
      int v = r.correct ? measure.applyAsInt(r) : -1;
      if (v >= 0) values.add(v);
    }
    return median(values);
  }

  /** A run this even or better counts as even. */
  static final int EVEN_GOOD = 85;

  /**
   * How evenly spaced the notes of a run were, 0 to 100: 100 minus the spread of the gaps between
   * notes as a percentage of their average. Steady at any speed scores 100.
   *
   * @param times when each note landed, in milliseconds, in order
   */
  static int evenness(long[] times) {
    int n = times.length - 1;
    if (n < 2) return -1;
    double mean = (times[n] - times[0]) / (double) n;
    if (mean <= 0) return 0;
    double var = 0;
    for (int i = 0; i < n; i++) { double d = times[i + 1] - times[i] - mean; var += d * d; }
    return (int) Math.max(0, Math.min(100, Math.round(100 - 100 * Math.sqrt(var / n) / mean)));
  }

  /** Index of the longest gap between notes: 0 is between the first and second note. */
  static int longestGap(long[] times) {
    int at = 0;
    for (int i = 1; i < times.length - 1; i++) if (times[i + 1] - times[i] > times[at + 1] - times[at]) at = i;
    return at;
  }

  static int median(List<Integer> values) {
    if (values.size() < MIN_SAMPLES) return -1;
    List<Integer> sorted = new ArrayList<>(values);
    java.util.Collections.sort(sorted);
    int n = sorted.size();
    return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2;
  }

  /** Momentum after a press: quick correct presses build it, a wrong key costs two notches, never a full reset. */
  static int momentumAfter(int momentum, boolean correct, boolean quick) {
    if (!correct) return Math.max(0, momentum - 2);
    return quick ? Math.min(MOMENTUM_MAX, momentum + 1) : momentum;
  }

  /** A press is "quick" if it at least matches the player's usual time for that key. */
  static boolean isQuick(int ms, int baselineMs) {
    return baselineMs > 0 ? ms <= baselineMs * 1.1f : ms < Ui.FAST_MS;
  }

  static String dayKey(long ts) {
    return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(ts));
  }

  static int correctOn(List<Rep> all, String day) {
    SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
    int n = 0;
    // History is in time order, so the day's presses are at the end.
    for (int i = all.size() - 1; i >= 0; i--) {
      Rep r = all.get(i);
      int cmp = fmt.format(new Date(r.ts)).compareTo(day);
      if (cmp < 0) break;
      if (cmp == 0 && r.correct) n++;
    }
    return n;
  }

  /**
   * Days practised in a row, ending today or at the latest practice day. A single missed day
   * between practice days doesn't break the run, and today only counts once it has been practised.
   */
  static int dayStreak(List<Rep> all, long now) {
    SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
    Map<String, Integer> perDay = new HashMap<>();
    for (Rep r : all) if (r.correct) perDay.merge(fmt.format(new Date(r.ts)), 1, Integer::sum);
    Calendar cal = Calendar.getInstance();
    cal.setTimeInMillis(now);
    int streak = 0, gap = 0;
    for (int i = 0; i < 3660; i++) {
      Integer n = perDay.get(fmt.format(cal.getTime()));
      if (n != null && n >= DAY_MIN_PRESSES) { streak++; gap = 0; }
      else if (i > 0 && ++gap > 1) break;
      cal.add(Calendar.DAY_OF_YEAR, -1);
    }
    return streak;
  }

  /** Average correct reaction time for presses with from <= time < to, or 0 if there are none. */
  static int averageBetween(List<Rep> modeReps, long from, long to) {
    long sum = 0;
    int n = 0;
    for (int i = modeReps.size() - 1; i >= 0; i--) {
      Rep r = modeReps.get(i);
      if (r.ts < from) break;
      if (r.ts < to && r.correct) { sum += r.ms; n++; }
    }
    return n == 0 ? 0 : (int) (sum / n);
  }
}
