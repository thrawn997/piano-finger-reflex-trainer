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

  /** The level a key has to reach before it counts as mastered, which is the lesson's "strike it without searching". */
  static final int MASTERED = INSTANT;
  /** A wrong key in the window costs this much on top of the average time. */
  private static final int MISS_PENALTY_MS = 150;
  /**
   * BOUND[level - 1] is the slowest typical time for a level; BOUND[level] is where its ring is full.
   * A prompt that only names a key is read at a glance. One that also names a finger takes about half
   * as long again to read and place, so those modes are paced half as slow again rather than held to
   * the same clock.
   */
  private static final int[] BOUND = {3500, 2000, 1200, 800, 500};
  private static final int[] BOUND_FINGER = {5250, 3000, 1800, 1200, 750};

  /** True for the modes whose prompt names a finger as well as a key, and for a note read from the staff, which takes as long to place. */
  static boolean fingerPaced(int mode) {
    return mode == StatsStore.FINGER || mode == StatsStore.BOTH || mode == StatsStore.HOLD
        || mode == StatsStore.STAFF || mode == StatsStore.STAFF_PAIR || mode == StatsStore.STAFF_BASS;
  }

  /** A time as it should be judged on the Letters only clock: two thirds of itself in a finger mode. */
  static int paced(int ms, int mode) { return fingerPaced(mode) ? ms * 2 / 3 : ms; }

  private static int[] bounds(List<Rep> modeReps) {
    return !modeReps.isEmpty() && fingerPaced(modeReps.get(0).mode()) ? BOUND_FINGER : BOUND;
  }

  /** One distracted press shouldn't sink a key, so each time counts as at most this (4 s, or 6 s with a finger). */
  private static int cap(int[] bound) { return bound[0] + bound[0] / 7; }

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
    int n = 0, cap = cap(bounds(modeReps));
    for (int i = modeReps.size() - 1; i >= 0 && n < WINDOW; i--) {
      Rep r = modeReps.get(i);
      if (r.correct && r.note.equals(note)) { sum += Math.min(r.ms, cap); n++; }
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
    int[] bound = bounds(modeReps);
    int cap = cap(bound);
    for (int i = Math.max(0, mine.size() - WINDOW); i < mine.size(); i++) {
      Rep r = mine.get(i);
      if (r.correct) { sum += Math.min(r.ms, cap); hits++; } else misses++;
    }
    m.typicalMs = hits == 0 ? bound[0] : (int) (sum / hits) + MISS_PENALTY_MS * misses;
    m.level = m.typicalMs > bound[1] ? LEARNING : (m.typicalMs > bound[2] ? QUICK : (m.typicalMs > bound[3] ? INSTANT : REFLEX));
    float span = bound[m.level - 1] - bound[m.level];
    m.fill = Math.max(0f, Math.min(1f, (bound[m.level - 1] - m.typicalMs) / span));
    m.toNextMs = m.level == REFLEX ? 0 : m.typicalMs - bound[m.level];
    return m;
  }

  /** Hands that land within this many milliseconds of each other count as together. */
  static final int TOGETHER_MS = 60;
  /** How many recent Hands together presses the typical gap is taken from. */
  static final int GAP_WINDOW = 20;

  private static final String[] KEYS = {"C", "D", "E", "F", "G", "A", "B"};

  /** How many of the seven white keys have reached at least the given level in these reps. */
  static int keysAt(List<Rep> modeReps, int level) { return keysAt(modeReps, level, KEYS); }

  /** How many of [keys] have reached at least the given level in these reps. */
  static int keysAt(List<Rep> modeReps, int level, String[] keys) {
    int n = 0;
    for (String note : keys) if (mastery(modeReps, note).level >= level) n++;
    return n;
  }

  /** Where the player stands on one level of the lesson: how many of its parts are mastered. */
  static final class Step {
    final int done, total;
    /** False until the level has been practised at all. */
    final boolean started;
    Step(int done, int total, boolean started) { this.done = done; this.total = total; this.started = started; }
    boolean mastered() { return done == total; }
  }

  static final int LESSON_LEVELS = 5;

  /**
   * The lesson's five levels measured from the saved presses: right-hand notes, left-hand notes,
   * finger and note in each hand, both hands together, and five-finger runs. A key counts once it
   * is Instant, and a hand's runs count once they are typically even.
   */
  static Step[] lesson(List<Rep> all) {
    List<Rep> lettersR = StatsStore.lettersForHand(all, true), lettersL = StatsStore.lettersForHand(all, false);
    List<Rep> fingerR = StatsStore.forHand(all, true), fingerL = StatsStore.forHand(all, false);
    List<Rep> both = StatsStore.forMode(all, StatsStore.BOTH);
    List<Rep> runsR = new ArrayList<>(), runsL = new ArrayList<>();
    for (Rep r : StatsStore.forMode(all, StatsStore.RUNS)) (r.rightHand ? runsR : runsL).add(r);
    int even = (typical(runsR, GAP_WINDOW, r -> r.evenness) >= EVEN_GOOD ? 1 : 0)
        + (typical(runsL, GAP_WINDOW, r -> r.evenness) >= EVEN_GOOD ? 1 : 0);
    return new Step[]{
        new Step(keysAt(lettersR, MASTERED), 7, !lettersR.isEmpty()),
        new Step(keysAt(lettersL, MASTERED), 7, !lettersL.isEmpty()),
        new Step(keysAt(fingerR, MASTERED) + keysAt(fingerL, MASTERED), 14, !fingerR.isEmpty() || !fingerL.isEmpty()),
        new Step(keysAt(both, MASTERED), 7, !both.isEmpty()),
        new Step(even, 2, !runsR.isEmpty() || !runsL.isEmpty())};
  }

  /** Every key is Instant with each hand on its own in Letters only: time to add fingers. */
  static boolean readyForFinger(List<Rep> all) {
    Step[] s = lesson(all);
    return s[0].mastered() && s[1].mastered();
  }

  /** Each hand on its own is Instant on every key with a named finger: time to put the hands together. */
  static boolean readyForBoth(List<Rep> all) { return lesson(all)[2].mastered(); }

  /** Both hands is Instant on every key: time for five-finger runs. */
  static boolean readyForRuns(List<Rep> all) { return lesson(all)[3].mastered(); }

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
  static boolean isQuick(int ms, int baselineMs, int mode) {
    return baselineMs > 0 ? ms <= baselineMs * 1.1f : paced(ms, mode) < Ui.FAST_MS;
  }

  /** The names of the days already asked about, by the day's number in the device's own time zone. */
  private static final Map<Long, String> DAY_NAMES = new HashMap<>();
  private static java.util.TimeZone dayZone;

  /**
   * The day a moment falls on, as yyyy-MM-dd in the device's time zone. Asked for every saved press each
   * time a key is played, so the name of a day is worked out once and not once a press.
   */
  static synchronized String dayKey(long ts) {
    java.util.TimeZone zone = java.util.TimeZone.getDefault();
    if (!zone.equals(dayZone)) {
      DAY_NAMES.clear();
      dayZone = zone;
    }
    long day = Math.floorDiv(ts + zone.getOffset(ts), 86400000L);
    String name = DAY_NAMES.get(day);
    if (name == null) {
      if (DAY_NAMES.size() > 4000) DAY_NAMES.clear();
      name = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(ts));
      DAY_NAMES.put(day, name);
    }
    return name;
  }

  static int correctOn(List<Rep> all, String day) {
    int n = 0;
    // History is in time order, so the day's presses are at the end.
    for (int i = all.size() - 1; i >= 0; i--) {
      Rep r = all.get(i);
      int cmp = dayKey(r.ts).compareTo(day);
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
    Map<String, Integer> perDay = new HashMap<>();
    for (Rep r : all) if (r.correct) perDay.merge(dayKey(r.ts), 1, Integer::sum);
    Calendar cal = Calendar.getInstance();
    cal.setTimeInMillis(now);
    int streak = 0, gap = 0;
    for (int i = 0; i < 3660; i++) {
      Integer n = perDay.get(dayKey(cal.getTimeInMillis()));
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

  /** One calendar week (Monday to Sunday, local time) of saved practice in a single drill. */
  static final class Week {
    /** Monday of this week as yyyy-MM-dd in the device's time zone. */
    final String startDay;
    /** Local epoch milliseconds of Monday 00:00 for this week. */
    final long startMs;
    /** Median correct reaction time for this week, in milliseconds. */
    final int medianMs;
    /** Total saved presses and correct presses in this week. */
    final int reps, correct;

    Week(String startDay, long startMs, int medianMs, int reps, int correct) {
      this.startDay = startDay; this.startMs = startMs;
      this.medianMs = medianMs; this.reps = reps; this.correct = correct;
    }
  }

  /** Local epoch milliseconds of the Monday 00:00 that starts the calendar week containing [ts]. */
  static long weekStartMs(long ts) {
    Calendar cal = Calendar.getInstance();
    cal.setTimeInMillis(ts);
    cal.setFirstDayOfWeek(Calendar.MONDAY);
    cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY);
    cal.set(Calendar.HOUR_OF_DAY, 0);
    cal.set(Calendar.MINUTE, 0);
    cal.set(Calendar.SECOND, 0);
    cal.set(Calendar.MILLISECOND, 0);
    return cal.getTimeInMillis();
  }

  /** Exact median of one or more values, or -1 if empty. */
  static int medianAny(List<Integer> values) {
    if (values.isEmpty()) return -1;
    List<Integer> sorted = new ArrayList<>(values);
    java.util.Collections.sort(sorted);
    int n = sorted.size();
    return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2;
  }

  /**
   * Per-week median correct reaction time for one drill, in chronological order, keeping up to the
   * latest [maxWeeks] weeks (or all weeks when maxWeeks <= 0). Weeks with no correct presses are
   * omitted. Works with empty history and single-day history.
   */
  static List<Week> weeklyMedians(List<Rep> modeReps, int maxWeeks) {
    if (modeReps.isEmpty()) return new ArrayList<>();
    java.util.TreeMap<String, List<Integer>> timesByWeek = new java.util.TreeMap<>();
    Map<String, Long> startByWeek = new HashMap<>();
    Map<String, Integer> repsByWeek = new HashMap<>();
    for (Rep r : modeReps) {
      long start = weekStartMs(r.ts);
      String key = dayKey(start);
      startByWeek.putIfAbsent(key, start);
      repsByWeek.merge(key, 1, Integer::sum);
      if (r.correct) {
        List<Integer> list = timesByWeek.get(key);
        if (list == null) { list = new ArrayList<>(); timesByWeek.put(key, list); }
        list.add(r.ms);
      }
    }
    List<Week> all = new ArrayList<>(timesByWeek.size());
    for (Map.Entry<String, List<Integer>> e : timesByWeek.entrySet()) {
      String key = e.getKey();
      List<Integer> times = e.getValue();
      int med = medianAny(times);
      if (med >= 0) {
        all.add(new Week(key, startByWeek.get(key), med, repsByWeek.get(key), times.size()));
      }
    }
    if (maxWeeks > 0 && all.size() > maxWeeks) {
      return new ArrayList<>(all.subList(all.size() - maxWeeks, all.size()));
    }
    return all;
  }

  /**
   * Overall change across [weeks], in milliseconds: earliest median minus latest median (positive
   * means the player got faster). Returns 0 when fewer than two weeks are present.
   */
  static int weekDeltaMs(List<Week> weeks) {
    if (weeks.size() < 2) return 0;
    return weeks.get(0).medianMs - weeks.get(weeks.size() - 1).medianMs;
  }

  /** Whole days without practising a mastered drill or key before recommending a spaced refresher. */
  static final int REFRESH_DAYS = 7;

  /** One plain recommendation of what to practise next, derived purely from saved history. */
  static final class Advice {
    static final int START = 0;
    static final int FOCUS = 1;
    static final int NEXT_HAND = 2;
    static final int EVENNESS = 3;
    static final int HANDS_GAP = 4;
    static final int ADVANCE = 5;
    static final int KEEP_SHARP = 6;
    static final int REFRESH = 7;

    final int kind;
    final int mode;
    final int nextMode;
    final boolean rightHand;
    final boolean hasHand;
    final int finger;
    final String note;
    final int typicalMs;
    final int missPct;
    final int metric;

    Advice(int kind, int mode, int nextMode, boolean rightHand, boolean hasHand,
        int finger, String note, int typicalMs, int missPct, int metric) {
      this.kind = kind; this.mode = mode; this.nextMode = nextMode;
      this.rightHand = rightHand; this.hasHand = hasHand;
      this.finger = finger; this.note = note;
      this.typicalMs = typicalMs; this.missPct = missPct; this.metric = metric;
    }

    static Advice start(int mode) { return new Advice(START, mode, -1, true, false, 0, null, 0, 0, 0); }
    static Advice focus(int mode, boolean right, boolean hasHand, int finger, String note, int typicalMs, int missPct) {
      return new Advice(FOCUS, mode, -1, right, hasHand, finger, note, typicalMs, missPct, 0);
    }
    static Advice nextHand(int mode, boolean nextRight) {
      return new Advice(NEXT_HAND, mode, -1, nextRight, true, 0, null, 0, 0, 0);
    }
    static Advice evenness(boolean right, int evenPct) {
      return new Advice(EVENNESS, StatsStore.RUNS, -1, right, true, 1, null, 0, 0, evenPct);
    }
    static Advice handsGap(int gapMs) {
      return new Advice(HANDS_GAP, StatsStore.BOTH, -1, true, false, 0, null, 0, 0, gapMs);
    }
    static Advice advance(int mode, int nextMode) {
      return new Advice(ADVANCE, mode, nextMode, true, false, 0, null, 0, 0, 0);
    }
    static Advice keepSharp(int mode) {
      return new Advice(KEEP_SHARP, mode, -1, true, false, 0, null, 0, 0, 0);
    }
    /** A mastered drill that has gone unpractised for {@code days} days. */
    static Advice refresh(int mode, int days) {
      return new Advice(REFRESH, mode, -1, true, false, 0, null, 0, 0, days);
    }
    /** A specific key or finger-key combination that has gone unpractised for {@code days} days. */
    static Advice refreshKey(int mode, boolean right, boolean hasHand, int finger, String note, int days) {
      return new Advice(REFRESH, mode, -1, right, hasHand, finger, note, 0, 0, days);
    }
  }

  /** Whole wall-clock days since the latest saved press in {@code reps}, or -1 when unavailable. */
  static int daysSinceLastPractice(List<Rep> reps, long nowMs) {
    if (reps == null || reps.isEmpty() || nowMs <= 0L) return -1;
    long latest = 0L;
    for (Rep r : reps) if (r.ts > latest) latest = r.ts;
    if (latest <= 0L) return -1;
    return latest >= nowMs ? 0 : (int) ((nowMs - latest) / PromptPicker.DAY_MS);
  }

  /**
   * Pure function recommending what to practise next across the whole history, following the lesson
   * order and delegating to [PromptPicker]'s per-(hand, finger, key) model for the active drill.
   */
  static Advice recommend(List<Rep> all) {
    return recommend(all, 0L);
  }

  /**
   * Pure function recommending what to practise next across the whole history at wall-clock time
   * {@code nowMs}. When all lesson levels are mastered and one has gone unpractised for at least
   * {@link #REFRESH_DAYS} days, surfaces the stalest mastered drill for a spaced refresh.
   */
  static Advice recommend(List<Rep> all, long nowMs) {
    if (all.isEmpty()) return Advice.start(StatsStore.LETTERS);
    Step[] steps = lesson(all);
    if (!steps[0].mastered() || !steps[1].mastered()) return recommend(all, StatsStore.LETTERS, nowMs);
    if (!steps[2].mastered()) return recommend(all, StatsStore.FINGER, nowMs);
    if (!steps[3].mastered()) return recommend(all, StatsStore.BOTH, nowMs);
    if (!steps[4].mastered()) return recommend(all, StatsStore.RUNS, nowMs);
    if (nowMs > 0L) {
      int[] coreModes = {StatsStore.LETTERS, StatsStore.FINGER, StatsStore.BOTH, StatsStore.RUNS};
      int stalestMode = -1, stalestDays = REFRESH_DAYS - 1;
      for (int m : coreModes) {
        int days = daysSinceLastPractice(StatsStore.forMode(all, m), nowMs);
        if (days > stalestDays) {
          stalestDays = days;
          stalestMode = m;
        }
      }
      if (stalestMode >= 0) return Advice.refresh(stalestMode, stalestDays);
    }
    return recommend(all, StatsStore.RUNS, nowMs);
  }

  /**
   * Pure function recommending what to practise next for a given drill [mode], using the same
   * prompt-grouping and [PromptPicker.need] model that schedules practice prompts.
   */
  static Advice recommend(List<Rep> all, int mode) {
    return recommend(all, mode, 0L);
  }

  /**
   * Pure function recommending what to practise next for a given drill [mode] at wall-clock time
   * {@code nowMs}, incorporating cross-session retention decay and spaced refresh cues.
   */
  static Advice recommend(List<Rep> all, int mode, long nowMs) {
    List<Rep> modeReps = StatsStore.forMode(all, mode);
    if (modeReps.isEmpty()) return Advice.start(mode);
    Step[] steps = lesson(all);
    int modeDays = daysSinceLastPractice(modeReps, nowMs);
    if (mode == StatsStore.LETTERS) {
      if (steps[0].mastered() && steps[1].mastered()) {
        if (modeDays >= REFRESH_DAYS && !StatsStore.forMode(all, StatsStore.FINGER).isEmpty()) {
          return Advice.refresh(mode, modeDays);
        }
        return Advice.advance(mode, StatsStore.FINGER);
      }
      if (steps[0].mastered() && !steps[1].started) return Advice.nextHand(mode, false);
      if (steps[1].mastered() && !steps[0].started) return Advice.nextHand(mode, true);
    } else if (mode == StatsStore.FINGER) {
      if (steps[2].mastered()) {
        if (modeDays >= REFRESH_DAYS && !StatsStore.forMode(all, StatsStore.BOTH).isEmpty()) {
          return Advice.refresh(mode, modeDays);
        }
        return Advice.advance(mode, StatsStore.BOTH);
      }
      List<Rep> r = StatsStore.forHand(all, true), l = StatsStore.forHand(all, false);
      if (keysAt(r, MASTERED) == KEYS.length && l.isEmpty()) return Advice.nextHand(mode, false);
      if (keysAt(l, MASTERED) == KEYS.length && r.isEmpty()) return Advice.nextHand(mode, true);
    } else if (mode == StatsStore.BOTH) {
      if (steps[3].mastered()) {
        int gap = typicalGap(modeReps, GAP_WINDOW);
        if (gap > TOGETHER_MS) return Advice.handsGap(gap);
        if (modeDays >= REFRESH_DAYS && !StatsStore.forMode(all, StatsStore.RUNS).isEmpty()) {
          return Advice.refresh(mode, modeDays);
        }
        return Advice.advance(mode, StatsStore.RUNS);
      }
    } else if (mode == StatsStore.RUNS) {
      if (steps[4].mastered()) {
        return modeDays >= REFRESH_DAYS ? Advice.refresh(mode, modeDays) : Advice.keepSharp(mode);
      }
      List<Rep> runsR = new ArrayList<>(), runsL = new ArrayList<>();
      for (Rep r : modeReps) (r.rightHand ? runsR : runsL).add(r);
      int evenR = typical(runsR, GAP_WINDOW, r -> r.evenness);
      int evenL = typical(runsL, GAP_WINDOW, r -> r.evenness);
      if (evenR >= EVEN_GOOD && runsL.isEmpty()) return Advice.nextHand(mode, false);
      if (evenL >= EVEN_GOOD && runsR.isEmpty()) return Advice.nextHand(mode, true);
      boolean rLow = evenR >= 0 && evenR < EVEN_GOOD;
      boolean lLow = evenL >= 0 && evenL < EVEN_GOOD;
      if (rLow && lLow) return Advice.evenness(evenR <= evenL, Math.min(evenR, evenL));
      if (rLow) return Advice.evenness(true, evenR);
      if (lLow) return Advice.evenness(false, evenL);
    } else if (mode == StatsStore.BLACK) {
      List<Rep> blackR = StatsStore.blackForHand(all, true), blackL = StatsStore.blackForHand(all, false);
      int total = StatsStore.BLACK_NOTES.length;
      int doneR = keysAt(blackR, MASTERED, StatsStore.BLACK_NOTES);
      int doneL = keysAt(blackL, MASTERED, StatsStore.BLACK_NOTES);
      if (doneR == total && doneL == total) {
        return modeDays >= REFRESH_DAYS ? Advice.refresh(mode, modeDays) : Advice.keepSharp(mode);
      }
      if (doneR == total && blackL.isEmpty()) return Advice.nextHand(mode, false);
      if (doneL == total && blackR.isEmpty()) return Advice.nextHand(mode, true);
    } else if (mode == StatsStore.HOLD) {
      List<Rep> holdR = new ArrayList<>(), holdL = new ArrayList<>();
      for (Rep rep : modeReps) (rep.rightHand ? holdR : holdL).add(rep);
      int doneR = keysAt(holdR, MASTERED), doneL = keysAt(holdL, MASTERED);
      if (doneR == KEYS.length && doneL == KEYS.length) {
        return modeDays >= REFRESH_DAYS ? Advice.refresh(mode, modeDays) : Advice.keepSharp(mode);
      }
      if (doneR == KEYS.length && holdL.isEmpty()) return Advice.nextHand(mode, false);
      if (doneL == KEYS.length && holdR.isEmpty()) return Advice.nextHand(mode, true);
    }

    boolean black = mode == StatsStore.BLACK;
    String[] noteNames = black ? StatsStore.BLACK_NOTES : KEYS;
    int noteCount = noteNames.length;
    PromptPicker picker = PromptPicker.from(modeReps, mode, nowMs);
    int[][][] prompts = new int[2][PromptPicker.FINGERS][noteCount];
    int[][][] misses = new int[2][PromptPicker.FINGERS][noteCount];
    boolean[][][] knownHand = new boolean[2][PromptPicker.FINGERS][noteCount];
    @SuppressWarnings("unchecked")
    List<Integer>[][][] times = new List[2][PromptPicker.FINGERS][noteCount];
    int i = 0;
    while (i < modeReps.size()) {
      Rep first = modeReps.get(i);
      int j = i;
      while (j + 1 < modeReps.size() && !modeReps.get(j).correct && samePrompt(first, modeReps.get(j + 1))) j++;
      Rep end = modeReps.get(j);
      int note = black ? StatsStore.blackNoteIndex(first.note)
          : first.note == null || first.note.isEmpty() ? -1 : "CDEFGAB".indexOf(first.note.charAt(0));
      if (note >= 0 && first.finger >= 0 && first.finger < PromptPicker.FINGERS) {
        int h = first.rightHand ? 1 : 0;
        int f = first.finger;
        prompts[h][f][note]++;
        if (!first.correct) misses[h][f][note]++;
        if (first.handKnown) knownHand[h][f][note] = true;
        if (end.correct) {
          if (times[h][f][note] == null) times[h][f][note] = new ArrayList<>();
          times[h][f][note].add(Math.min(end.ms, PromptPicker.LONGEST_MS));
        }
      }
      i = j + 1;
    }

    boolean noFinger = mode == StatsStore.LETTERS || mode == StatsStore.BLACK;
    int fingerFrom = noFinger ? 0 : (mode == StatsStore.STAFF ? 0 : 1);
    int fingerTo = noFinger ? 0 : (mode == StatsStore.RUNS ? 1 : 5);
    int bestH = -1, bestF = -1, bestN = -1;
    double bestNeed = Double.NEGATIVE_INFINITY;
    int bestPrompts = -1, bestMissPct = -1, bestMs = -1;
    for (int h = 0; h < 2; h++) {
      for (int f = fingerFrom; f <= fingerTo; f++) {
        for (int n = 0; n < noteCount; n++) {
          int pc = prompts[h][f][n];
          if (pc == 0) continue;
          double nd = picker.need(h == 1, f, n);
          int mp = misses[h][f][n] * 100 / pc;
          int tms = recentMedian(times[h][f][n]);
          boolean better = bestH < 0
              || nd > bestNeed + 1e-6
              || (Math.abs(nd - bestNeed) <= 1e-6 && (pc > bestPrompts
                  || (pc == bestPrompts && (mp > bestMissPct || (mp == bestMissPct && tms > bestMs)))));
          if (better) {
            bestH = h; bestF = f; bestN = n;
            bestNeed = nd; bestPrompts = pc; bestMissPct = mp; bestMs = tms;
          }
        }
      }
    }
    if (bestH < 0) return Advice.start(mode);
    boolean hasHand = mode != StatsStore.BOTH && (!noFinger || knownHand[bestH][bestF][bestN]);
    int staleDays = (int) Math.floor(picker.elapsedDays(bestH == 1, bestF, bestN));
    if (nowMs > 0L && staleDays >= REFRESH_DAYS && bestMissPct == 0 && bestMs > 0 && bestMs <= picker.usual()) {
      return Advice.refreshKey(mode, bestH == 1, hasHand, bestF, noteNames[bestN], staleDays);
    }
    return Advice.focus(mode, bestH == 1, hasHand, bestF, noteNames[bestN], bestMs, bestMissPct);
  }

  private static boolean samePrompt(Rep a, Rep b) {
    return a.rightHand == b.rightHand && a.finger == b.finger && a.note != null && a.note.equals(b.note);
  }

  private static int recentMedian(List<Integer> list) {
    if (list == null || list.isEmpty()) return 0;
    List<Integer> tail = list.size() > WINDOW ? list.subList(list.size() - WINDOW, list.size()) : list;
    return medianAny(tail);
  }
}
