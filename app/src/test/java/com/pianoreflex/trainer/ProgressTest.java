package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.ArrayList;
import java.util.GregorianCalendar;
import java.util.List;
import org.junit.Test;

public class ProgressTest {
  private static final long DAY = 86400000L;
  // Local noon, so whole-day offsets never cross a date boundary in any time zone.
  private static final long NOON = new GregorianCalendar(2026, 5, 15, 12, 0, 0).getTimeInMillis();

  private static List<Rep> presses(String note, int... ms) {
    List<Rep> reps = new ArrayList<>();
    for (int i = 0; i < ms.length; i++) reps.add(new Rep(NOON + i * 1000L, true, 0, note, Math.abs(ms[i]), ms[i] > 0));
    return reps;
  }

  private static void addDay(List<Rep> reps, int daysAgo, int count) {
    for (int i = 0; i < count; i++) reps.add(new Rep(NOON - daysAgo * DAY + i * 1000L, true, 0, "C", 1000, true));
  }

  @Test public void noBaselineUntilThreePresses() {
    assertEquals(0, Progress.baseline(presses("F", 1000, 1200), "F"));
    assertEquals(1100, Progress.baseline(presses("F", 1000, 1200, 1100), "F"));
  }

  @Test public void baselineIgnoresOtherKeysAndMisses() {
    List<Rep> reps = presses("F", 1000, 1000, 1000, -5000);
    reps.addAll(presses("G", 3000, 3000, 3000));
    assertEquals(1000, Progress.baseline(reps, "F"));
  }

  @Test public void baselineUsesOnlyTheLatestWindow() {
    int[] ms = new int[20];
    for (int i = 0; i < 20; i++) ms[i] = i < 10 ? 3000 : 1000;
    assertEquals(1000, Progress.baseline(presses("F", ms), "F"));
  }

  @Test public void newKeyFillsTowardsItsFirstLevel() {
    Progress.Mastery m = Progress.mastery(presses("F", 900, 900), "F");
    assertEquals(Progress.NEW, m.level);
    assertEquals(2f / 3f, m.fill, 0.001f);
  }

  @Test public void levelsFollowTypicalTime() {
    assertEquals(Progress.LEARNING, Progress.mastery(presses("F", 2600, 2600, 2600), "F").level);
    assertEquals(Progress.QUICK, Progress.mastery(presses("F", 1600, 1600, 1600), "F").level);
    assertEquals(Progress.INSTANT, Progress.mastery(presses("F", 1000, 1000, 1000), "F").level);
    assertEquals(Progress.REFLEX, Progress.mastery(presses("F", 700, 700, 700), "F").level);
  }

  @Test public void fillAndDistanceToNextLevel() {
    Progress.Mastery m = Progress.mastery(presses("F", 1600, 1600, 1600), "F");
    assertEquals(0.5f, m.fill, 0.001f);
    assertEquals(400, m.toNextMs);
    assertEquals(1600, m.bestMs);
    assertEquals(0, Progress.mastery(presses("F", 600, 600, 600), "F").toNextMs);
  }

  @Test public void oneSlowPressDrainsTheRingWithoutDroppingALevel() {
    Progress.Mastery before = Progress.mastery(presses("F", 1000, 1000, 1000, 1000, 1000, 1000, 1000, 1000, 1000, 1000), "F");
    Progress.Mastery after = Progress.mastery(presses("F", 1000, 1000, 1000, 1000, 1000, 1000, 1000, 1000, 1000, 1000, 1900), "F");
    assertEquals(Progress.INSTANT, after.level);
    assertTrue(after.fill < before.fill);
  }

  @Test public void missesCostALittle() {
    int clean = Progress.mastery(presses("F", 1000, 1000, 1000), "F").typicalMs;
    int withMiss = Progress.mastery(presses("F", 1000, 1000, 1000, -1000), "F").typicalMs;
    assertEquals(clean + 150, withMiss);
  }

  @Test public void momentumBuildsAndSoftensOnAMiss() {
    assertEquals(4, Progress.momentumAfter(3, true, true));
    assertEquals(3, Progress.momentumAfter(3, true, false));
    assertEquals(1, Progress.momentumAfter(3, false, false));
    assertEquals(0, Progress.momentumAfter(1, false, false));
    assertEquals(Progress.MOMENTUM_MAX, Progress.momentumAfter(Progress.MOMENTUM_MAX, true, true));
  }

  @Test public void quickMeansAtLeastYourUsual() {
    assertTrue(Progress.isQuick(1050, 1000, StatsStore.LETTERS));
    assertFalse(Progress.isQuick(1200, 1000, StatsStore.LETTERS));
    assertTrue(Progress.isQuick(1100, 0, StatsStore.LETTERS));
    assertFalse(Progress.isQuick(1300, 0, StatsStore.LETTERS));
    // With a finger to find as well, the first presses on a key get half as long again.
    assertTrue(Progress.isQuick(1700, 0, StatsStore.FINGER));
    assertFalse(Progress.isQuick(1900, 0, StatsStore.FINGER));
  }

  @Test public void streakCountsPracticeDaysAndForgivesOneGap() {
    List<Rep> reps = new ArrayList<>();
    addDay(reps, 5, 10);
    addDay(reps, 4, 10);
    addDay(reps, 2, 10);
    addDay(reps, 0, 10);
    assertEquals(4, Progress.dayStreak(reps, NOON));
  }

  @Test public void streakEndsAfterTwoMissedDays() {
    List<Rep> reps = new ArrayList<>();
    addDay(reps, 6, 10);
    addDay(reps, 3, 10);
    addDay(reps, 0, 10);
    assertEquals(1, Progress.dayStreak(reps, NOON));
  }

  @Test public void streakSurvivesUntilTodayIsPractised() {
    List<Rep> reps = new ArrayList<>();
    addDay(reps, 2, 10);
    addDay(reps, 1, 10);
    assertEquals(2, Progress.dayStreak(reps, NOON));
    addDay(reps, 0, 9);
    assertEquals(2, Progress.dayStreak(reps, NOON));
  }

  @Test public void shortDaysDoNotCount() {
    List<Rep> reps = new ArrayList<>();
    addDay(reps, 0, 9);
    assertEquals(0, Progress.dayStreak(reps, NOON));
    assertEquals(9, Progress.correctOn(reps, Progress.dayKey(NOON)));
  }

  @Test public void averageBetweenRespectsTheRange() {
    List<Rep> reps = new ArrayList<>();
    reps.add(new Rep(NOON - 8 * DAY, true, 0, "C", 2000, true));
    reps.add(new Rep(NOON - 2 * DAY, true, 0, "C", 1000, true));
    reps.add(new Rep(NOON - DAY, true, 0, "C", 1400, true));
    assertEquals(1200, Progress.averageBetween(reps, NOON - 7 * DAY, NOON));
    assertEquals(2000, Progress.averageBetween(reps, NOON - 14 * DAY, NOON - 7 * DAY));
    assertEquals(0, Progress.averageBetween(reps, NOON, NOON + DAY));
  }

  private static final String[] KEYS = {"C", "D", "E", "F", "G", "A", "B"};

  /** Three correct presses on every key, as one hand in Finger + key or as Letters only (finger 0). */
  private static void addAllKeys(List<Rep> reps, boolean right, int finger, int ms) {
    for (String k : KEYS) for (int i = 0; i < 3; i++) reps.add(new Rep(NOON + reps.size() * 1000L, right, finger, k, ms, true));
  }

  /** Three correct Letters only presses on every key with the hand recorded, as the app saves them now. */
  private static void addLetters(List<Rep> reps, boolean right, int ms) {
    for (String k : KEYS) for (int i = 0; i < 3; i++) {
      reps.add(new Rep(NOON + reps.size() * 1000L, StatsStore.LETTERS, right, 0, k, ms, true, -1, -1, -1, true));
    }
  }

  @Test public void fingerModeIsSuggestedOnceEveryLetterIsInstantInEachHand() {
    List<Rep> reps = new ArrayList<>();
    assertFalse(Progress.readyForFinger(reps));
    addLetters(reps, true, 1000);
    assertFalse("left hand not practised yet", Progress.readyForFinger(reps));
    addLetters(reps, false, 1500);
    assertFalse("left hand only Getting quick", Progress.readyForFinger(reps));
    for (int i = 0; i < 4; i++) addLetters(reps, false, 1000);
    assertTrue(Progress.readyForFinger(reps));
  }

  @Test public void gettingQuickIsNotYetReadyToMoveOn() {
    // A first session: every key found in about a second and a half, which still means looking for it.
    List<Rep> reps = new ArrayList<>();
    for (int i = 0; i < 4; i++) { addLetters(reps, true, 1500); addLetters(reps, false, 1400); }
    assertEquals(Progress.QUICK, Progress.mastery(StatsStore.forMode(reps, StatsStore.LETTERS), "F").level);
    assertFalse(Progress.readyForFinger(reps));
  }

  @Test public void lettersSavedBeforeTheHandWasRecordedCountForBothHands() {
    List<Rep> reps = new ArrayList<>();
    addAllKeys(reps, true, 0, 1000);
    assertFalse(reps.get(0).handKnown);
    assertTrue(Progress.readyForFinger(reps));
    // Once the hand is known, a slow left hand holds the step back on its own.
    for (int i = 0; i < 4; i++) addLetters(reps, false, 1900);
    assertFalse(Progress.readyForFinger(reps));
    assertEquals(7, Progress.lesson(reps)[0].done);
    assertEquals(0, Progress.lesson(reps)[1].done);
  }

  @Test public void bothHandsNeedsEachHandInstantOnItsOwn() {
    List<Rep> reps = new ArrayList<>();
    addAllKeys(reps, true, 2, 1500);
    assertFalse("left hand not practised yet", Progress.readyForBoth(reps));
    addAllKeys(reps, false, 2, 2800);
    assertFalse("left hand only Getting quick", Progress.readyForBoth(reps));
    for (int i = 0; i < 4; i++) addAllKeys(reps, false, 4, 1500);
    assertTrue(Progress.readyForBoth(reps));
    // Letters only practice says nothing about the hands.
    List<Rep> letters = new ArrayList<>();
    addAllKeys(letters, true, 0, 600);
    assertFalse(Progress.readyForBoth(letters));
  }

  @Test public void oneSlowKeyHoldsBackTheNextStep() {
    List<Rep> reps = new ArrayList<>();
    addAllKeys(reps, true, 0, 900);
    for (int i = 0; i < 10; i++) reps.add(new Rep(NOON + 500000L + i * 1000L, true, 0, "B", 1500, true));
    assertFalse(Progress.readyForFinger(reps));
  }

  @Test public void aNamedFingerIsGivenHalfAsLongAgain() {
    List<Rep> letters = new ArrayList<>(), finger = new ArrayList<>(), both = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      letters.add(new Rep(NOON + i, true, 0, "F", 1600, true));
      finger.add(new Rep(NOON + i, true, 3, "F", 1600, true));
      both.add(new Rep(NOON + i, true, 3, "F", 2500, true, true, 30));
    }
    assertEquals(Progress.QUICK, Progress.mastery(letters, "F").level);
    assertEquals(Progress.INSTANT, Progress.mastery(finger, "F").level);
    assertEquals(400, Progress.mastery(finger, "F").toNextMs);
    assertEquals(Progress.QUICK, Progress.mastery(both, "F").level);
    assertEquals(700, Progress.mastery(both, "F").toNextMs);
    assertEquals(1000, Progress.paced(1500, StatsStore.FINGER));
    assertEquals(1500, Progress.paced(1500, StatsStore.RUNS));
  }

  @Test public void aLongHesitationCountsForMoreWhereMoreTimeIsAllowed() {
    List<Rep> letters = new ArrayList<>(), finger = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      letters.add(new Rep(NOON + i, true, 0, "G", 9000, true));
      finger.add(new Rep(NOON + i, true, 5, "G", 9000, true));
    }
    assertEquals(4000, Progress.mastery(letters, "G").typicalMs);
    assertEquals(6000, Progress.mastery(finger, "G").typicalMs);
    assertEquals(4000, Progress.baseline(letters, "G"));
    assertEquals(6000, Progress.baseline(finger, "G"));
  }

  @Test public void theLessonIsMeasuredLevelByLevel() {
    List<Rep> reps = new ArrayList<>();
    Progress.Step[] s = Progress.lesson(reps);
    assertEquals(Progress.LESSON_LEVELS, s.length);
    for (Progress.Step step : s) { assertFalse(step.started); assertFalse(step.mastered()); }

    addLetters(reps, true, 1000);                                   // level 1 done
    for (int i = 0; i < 3; i++) reps.add(new Rep(NOON + reps.size() * 1000L, StatsStore.LETTERS, false, 0, "C", 1100, true, -1, -1, -1, true));
    addAllKeys(reps, true, 2, 1700);                                // level 3: right hand done, left untouched
    for (int i = 0; i < 3; i++) reps.add(new Rep(NOON + reps.size() * 1000L, true, 2, "D", 1700, true, true, 30));
    s = Progress.lesson(reps);
    assertTrue(s[0].mastered());
    assertEquals(1, s[1].done);
    assertEquals(7, s[1].total);
    assertEquals(7, s[2].done);
    assertEquals(14, s[2].total);
    assertEquals(1, s[3].done);
    assertFalse(s[4].started);

    // Level 5 is about evenness, one hand at a time.
    for (int i = 0; i < 3; i++) {
      reps.add(new Rep(NOON + reps.size() * 1000L, StatsStore.RUNS, true, 1, "C", 900, true, -1, 2400, 92, true));
      reps.add(new Rep(NOON + reps.size() * 1000L, StatsStore.RUNS, false, 1, "C", 900, true, -1, 3400, 70, true));
    }
    s = Progress.lesson(reps);
    assertTrue(s[4].started);
    assertEquals(1, s[4].done);
    assertEquals(2, s[4].total);
  }

  @Test public void typicalGapIsTheMedianOfRecentMeasuredPresses() {
    List<Rep> reps = new ArrayList<>();
    assertEquals(-1, Progress.typicalGap(reps, 20));
    int[] gaps = {400, 30, 50, -1, 40, 900};
    for (int i = 0; i < gaps.length; i++) reps.add(new Rep(NOON + i * 1000L, true, 2, "C", 1200, true, true, gaps[i]));
    // A wrong key never has a gap worth counting.
    reps.add(new Rep(NOON + 9000L, true, 2, "C", 1200, false, true, 5));
    assertEquals(50, Progress.typicalGap(reps, 20));
    assertEquals("latest four are 900, 40, 50 and 30", 45, Progress.typicalGap(reps, 4));
  }

  @Test public void medianNeedsThreeValues() {
    List<Integer> v = new ArrayList<>();
    v.add(10); v.add(90);
    assertEquals(-1, Progress.median(v));
    v.add(20); v.add(40);
    assertEquals(30, Progress.median(v));
  }

  @Test public void aSteadyRunIsFullyEvenAtAnySpeed() {
    assertEquals(100, Progress.evenness(new long[]{0, 300, 600, 900, 1200, 1500, 1800, 2100, 2400}));
    assertEquals(100, Progress.evenness(new long[]{5000, 5080, 5160, 5240, 5320}));
  }

  @Test public void aHesitationLowersEvennessAndIsLocated() {
    // Steady 250 ms steps with a 750 ms pause before the fifth note (finger 4 to 5).
    long[] t = {0, 250, 500, 750, 1500, 1750, 2000, 2250, 2500};
    int even = Progress.evenness(t);
    assertTrue("was " + even, even > 30 && even < Progress.EVEN_GOOD);
    assertEquals(3, Progress.longestGap(t));
    // Small wobbles still count as even.
    assertTrue(Progress.evenness(new long[]{0, 240, 500, 745, 1010, 1250, 1490, 1760, 2000}) >= Progress.EVEN_GOOD);
  }

  @Test public void evennessNeverLeavesItsRange() {
    assertEquals(0, Progress.evenness(new long[]{0, 10, 20, 30, 5000}));
    assertEquals(0, Progress.evenness(new long[]{7, 7, 7}));
    assertEquals(-1, Progress.evenness(new long[]{0, 100}));
  }

  @Test public void runsAreSuggestedOnceBothHandsIsInstantOnEveryKey() {
    List<Rep> reps = new ArrayList<>();
    for (String k : KEYS) for (int i = 0; i < 3; i++) reps.add(new Rep(NOON + reps.size() * 1000L, true, 2, k, 1500, true));
    assertFalse("one-hand practice does not count", Progress.readyForRuns(reps));
    for (String k : KEYS) for (int i = 0; i < 3; i++) reps.add(new Rep(NOON + reps.size() * 1000L, true, 2, k, 1500, true, true, 40));
    assertTrue(Progress.readyForRuns(reps));
  }

  @Test public void typicalRunMeasuresIgnoreRunsThatWereNotTimed() {
    List<Rep> reps = new ArrayList<>();
    int[] even = {90, -1, 70, 80};
    for (int i = 0; i < even.length; i++) reps.add(new Rep(NOON + i * 1000L, StatsStore.RUNS, true, 1, "C", 900, true, -1, even[i] < 0 ? -1 : 2000 + i * 100, even[i], true));
    assertEquals(80, Progress.typical(reps, 20, r -> r.evenness));
    assertEquals(2200, Progress.typical(reps, 20, r -> r.runMs));
  }

  @Test public void weeklyMediansHandleEmptyAndOneDayHistory() {
    assertTrue(Progress.weeklyMedians(new ArrayList<>(), 12).isEmpty());
    assertEquals(0, Progress.weekDeltaMs(new ArrayList<>()));

    // Single day with just one correct press still produces a weekly point.
    List<Rep> onePress = new ArrayList<>();
    onePress.add(new Rep(NOON, StatsStore.LETTERS, true, 0, "C", 1320, true, -1, -1, -1, true));
    List<Progress.Week> single = Progress.weeklyMedians(onePress, 12);
    assertEquals(1, single.size());
    assertEquals(1320, single.get(0).medianMs);
    assertEquals(1, single.get(0).reps);
    assertEquals(1, single.get(0).correct);
    assertEquals(0, Progress.weekDeltaMs(single));

    // Only wrong presses produce no weekly reaction-time point.
    List<Rep> onlyWrong = new ArrayList<>();
    onlyWrong.add(new Rep(NOON, StatsStore.LETTERS, true, 0, "C", 1500, false, -1, -1, -1, true));
    assertTrue(Progress.weeklyMedians(onlyWrong, 12).isEmpty());
  }

  @Test public void weeklyMediansGroupByCalendarWeekResistOutliersAndCapCount() {
    // NOON is Monday 2026-06-15 12:00 local time.
    List<Rep> reps = new ArrayList<>();
    // 3 weeks ago: median of {1800, 1900, 12000} = 1900 (outlier ignored by median), plus 1 miss.
    reps.add(new Rep(NOON - 21 * DAY, StatsStore.LETTERS, true, 0, "C", 1800, true, -1, -1, -1, true));
    reps.add(new Rep(NOON - 20 * DAY, StatsStore.LETTERS, true, 0, "D", 1900, true, -1, -1, -1, true));
    reps.add(new Rep(NOON - 19 * DAY, StatsStore.LETTERS, true, 0, "E", 12000, true, -1, -1, -1, true));
    reps.add(new Rep(NOON - 19 * DAY + 500, StatsStore.LETTERS, true, 0, "E", 500, false, -1, -1, -1, true));
    // 2 weeks ago: skipped (no practice).
    // 1 week ago: median of {1400, 1600} = 1500.
    reps.add(new Rep(NOON - 7 * DAY, StatsStore.LETTERS, true, 0, "F", 1400, true, -1, -1, -1, true));
    reps.add(new Rep(NOON - 6 * DAY, StatsStore.LETTERS, true, 0, "G", 1600, true, -1, -1, -1, true));
    // This week: median of {1000, 1100, 1200} = 1100.
    reps.add(new Rep(NOON, StatsStore.LETTERS, true, 0, "A", 1000, true, -1, -1, -1, true));
    reps.add(new Rep(NOON + 1000, StatsStore.LETTERS, true, 0, "B", 1100, true, -1, -1, -1, true));
    reps.add(new Rep(NOON + 2000, StatsStore.LETTERS, true, 0, "C", 1200, true, -1, -1, -1, true));

    List<Progress.Week> weeks = Progress.weeklyMedians(reps, 12);
    assertEquals(3, weeks.size());
    assertEquals(1900, weeks.get(0).medianMs);
    assertEquals(4, weeks.get(0).reps);
    assertEquals(3, weeks.get(0).correct);
    assertEquals(1500, weeks.get(1).medianMs);
    assertEquals(1100, weeks.get(2).medianMs);
    assertEquals(800, Progress.weekDeltaMs(weeks));

    // Capping to latest 2 weeks drops the oldest week.
    List<Progress.Week> capped = Progress.weeklyMedians(reps, 2);
    assertEquals(2, capped.size());
    assertEquals(1500, capped.get(0).medianMs);
    assertEquals(1100, capped.get(1).medianMs);
    assertEquals(400, Progress.weekDeltaMs(capped));
  }

  @Test public void recommendationIsPureAndWorksWithEmptyAndOneDayHistory() {
    List<Rep> empty = java.util.Collections.unmodifiableList(new ArrayList<>());
    Progress.Advice a0 = Progress.recommend(empty);
    assertEquals(Progress.Advice.START, a0.kind);
    assertEquals(StatsStore.LETTERS, a0.mode);
    assertEquals(Progress.Advice.START, Progress.recommend(empty, StatsStore.FINGER).kind);

    // One day of Finger + key history: several quick prompts plus one slow, missed target (left finger 4 on G).
    List<Rep> oneDay = new ArrayList<>();
    oneDay.add(new Rep(NOON, StatsStore.FINGER, true, 2, "C", 900, true, -1, -1, -1, true));
    oneDay.add(new Rep(NOON + 1000, StatsStore.FINGER, true, 3, "D", 950, true, -1, -1, -1, true));
    oneDay.add(new Rep(NOON + 2000, StatsStore.FINGER, false, 2, "E", 1000, true, -1, -1, -1, true));
    // Left finger 4 on G: missed once, then solved slowly; repeated once more slowly.
    oneDay.add(new Rep(NOON + 3000, StatsStore.FINGER, false, 4, "G", 1100, false, -1, -1, -1, true));
    oneDay.add(new Rep(NOON + 4000, StatsStore.FINGER, false, 4, "G", 2900, true, -1, -1, -1, true));
    oneDay.add(new Rep(NOON + 5000, StatsStore.FINGER, false, 4, "G", 2700, true, -1, -1, -1, true));
    List<Rep> frozen = java.util.Collections.unmodifiableList(oneDay);

    Progress.Advice first = Progress.recommend(frozen, StatsStore.FINGER);
    Progress.Advice second = Progress.recommend(frozen, StatsStore.FINGER);
    assertEquals(Progress.Advice.FOCUS, first.kind);
    assertEquals(first.kind, second.kind);
    assertFalse("left hand", first.rightHand);
    assertTrue(first.hasHand);
    assertEquals(4, first.finger);
    assertEquals("G", first.note);
    assertEquals(2800, first.typicalMs);
    assertEquals(50, first.missPct);
  }

  @Test public void recommendationFollowsPromptPickerAndLessonProgression() {
    // Legacy Letters rows without handRecorded keep hasHand = false.
    List<Rep> legacy = new ArrayList<>();
    legacy.add(new Rep(NOON, true, 0, "C", 900, true));
    legacy.add(new Rep(NOON + 1000, true, 0, "B", 2400, true));
    legacy.add(new Rep(NOON + 2000, true, 0, "B", 2600, true));
    Progress.Advice leg = Progress.recommend(legacy, StatsStore.LETTERS);
    assertEquals(Progress.Advice.FOCUS, leg.kind);
    assertFalse(leg.hasHand);
    assertEquals("B", leg.note);

    // Right-hand Letters mastered, left-hand not started -> recommends left hand.
    List<Rep> reps = new ArrayList<>();
    addLetters(reps, true, 900);
    Progress.Advice nextHand = Progress.recommend(reps, StatsStore.LETTERS);
    assertEquals(Progress.Advice.NEXT_HAND, nextHand.kind);
    assertFalse(nextHand.rightHand);

    // Both hands Letters mastered -> recommends advancing to Finger + key.
    addLetters(reps, false, 950);
    Progress.Advice advFinger = Progress.recommend(reps, StatsStore.LETTERS);
    assertEquals(Progress.Advice.ADVANCE, advFinger.kind);
    assertEquals(StatsStore.FINGER, advFinger.nextMode);
    // Whole-history recommendation now points at Finger + key (START since unplayed).
    assertEquals(StatsStore.FINGER, Progress.recommend(reps).mode);

    // Both hands mastered on speed, but hands land 110 ms apart -> recommends landing together.
    List<Rep> bothWide = new ArrayList<>();
    for (String k : KEYS) for (int i = 0; i < 3; i++) {
      bothWide.add(new Rep(NOON + bothWide.size() * 1000L, true, 2, k, 1300, true, true, 110));
    }
    Progress.Advice gapAdv = Progress.recommend(bothWide, StatsStore.BOTH);
    assertEquals(Progress.Advice.HANDS_GAP, gapAdv.kind);
    assertEquals(110, gapAdv.metric);

    // Runs with uneven left hand (70% < 85%) -> recommends evenness for left hand.
    List<Rep> runs = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      runs.add(new Rep(NOON + i * 1000L, StatsStore.RUNS, true, 1, "C", 900, true, -1, 2200, 91, true));
      runs.add(new Rep(NOON + (i + 3) * 1000L, StatsStore.RUNS, false, 1, "G", 950, true, -1, 3100, 70, true));
    }
    Progress.Advice runAdv = Progress.recommend(runs, StatsStore.RUNS);
    assertEquals(Progress.Advice.EVENNESS, runAdv.kind);
    assertFalse(runAdv.rightHand);
    assertEquals(70, runAdv.metric);

    // All 5 lesson levels mastered -> KEEP_SHARP.
    List<Rep> allMastered = new ArrayList<>();
    addLetters(allMastered, true, 900);
    addLetters(allMastered, false, 900);
    addAllKeys(allMastered, true, 2, 1400);
    addAllKeys(allMastered, false, 2, 1400);
    for (String k : KEYS) for (int i = 0; i < 3; i++) {
      allMastered.add(new Rep(NOON + allMastered.size() * 1000L, true, 3, k, 1400, true, true, 35));
    }
    for (int i = 0; i < 3; i++) {
      allMastered.add(new Rep(NOON + allMastered.size() * 1000L, StatsStore.RUNS, true, 1, "C", 900, true, -1, 2200, 92, true));
      allMastered.add(new Rep(NOON + allMastered.size() * 1000L, StatsStore.RUNS, false, 1, "C", 900, true, -1, 2200, 90, true));
    }
    assertEquals(Progress.Advice.KEEP_SHARP, Progress.recommend(allMastered).kind);
  }

  private static void addBlackKeys(List<Rep> reps, boolean right, int ms) {
    for (String k : StatsStore.BLACK_NOTES) {
      for (int i = 0; i < 3; i++) {
        reps.add(new Rep(NOON + reps.size() * 1000L, StatsStore.BLACK, right, 0, k, ms, true, -1, -1, -1, true));
      }
    }
  }

  @Test public void blackKeysProgressIsTrackedSeparatelyAndLeavesExistingFourDrillsUntouched() {
    // Baseline history across all four existing drills.
    List<Rep> base = new ArrayList<>();
    addLetters(base, true, 1000);
    addAllKeys(base, true, 2, 1600);
    for (int i = 0; i < 3; i++) {
      base.add(new Rep(NOON + base.size() * 1000L, true, 3, "G", 1500, true, true, 40));
      base.add(new Rep(NOON + base.size() * 1000L, StatsStore.RUNS, true, 1, "D", 950, true, -1, 2300, 90, true));
    }
    Progress.Step[] lessonBefore = Progress.lesson(base);
    Progress.Advice overallBefore = Progress.recommend(base);
    Progress.Advice lettersBefore = Progress.recommend(base, StatsStore.LETTERS);
    Progress.Advice fingerBefore = Progress.recommend(base, StatsStore.FINGER);
    Progress.Advice bothBefore = Progress.recommend(base, StatsStore.BOTH);
    Progress.Advice runsBefore = Progress.recommend(base, StatsStore.RUNS);

    // Add substantial Black keys practice — slow, fast and missed — and verify existing four drills are untouched.
    List<Rep> withBlack = new ArrayList<>(base);
    withBlack.add(new Rep(NOON - 7 * DAY, StatsStore.BLACK, true, 0, "F#", 1900, true, -1, -1, -1, true));
    withBlack.add(new Rep(NOON - 7 * DAY + 1000, StatsStore.BLACK, true, 0, "F#", 1800, true, -1, -1, -1, true));
    withBlack.add(new Rep(NOON - 7 * DAY + 2000, StatsStore.BLACK, true, 0, "F#", 1700, true, -1, -1, -1, true));
    withBlack.add(new Rep(NOON + 10000, StatsStore.BLACK, false, 0, "Gb", 1200, false, -1, -1, -1, true));
    withBlack.add(new Rep(NOON + 11000, StatsStore.BLACK, false, 0, "Gb", 2900, true, -1, -1, -1, true));
    withBlack.add(new Rep(NOON + 12000, StatsStore.BLACK, false, 0, "Gb", 2700, true, -1, -1, -1, true));

    Progress.Step[] lessonAfter = Progress.lesson(withBlack);
    assertEquals(lessonBefore.length, lessonAfter.length);
    for (int i = 0; i < lessonBefore.length; i++) {
      assertEquals(lessonBefore[i].done, lessonAfter[i].done);
      assertEquals(lessonBefore[i].total, lessonAfter[i].total);
      assertEquals(lessonBefore[i].started, lessonAfter[i].started);
    }
    assertEquals(overallBefore.kind, Progress.recommend(withBlack).kind);
    assertEquals(overallBefore.mode, Progress.recommend(withBlack).mode);
    assertEquals(lettersBefore.kind, Progress.recommend(withBlack, StatsStore.LETTERS).kind);
    assertEquals(fingerBefore.note, Progress.recommend(withBlack, StatsStore.FINGER).note);
    assertEquals(bothBefore.note, Progress.recommend(withBlack, StatsStore.BOTH).note);
    assertEquals(runsBefore.kind, Progress.recommend(withBlack, StatsStore.RUNS).kind);

    // Enharmonic spellings F# and Gb keep their own mastery in Black keys mode.
    List<Rep> blackOnly = StatsStore.forMode(withBlack, StatsStore.BLACK);
    assertEquals(Progress.QUICK, Progress.mastery(blackOnly, "F#").level);
    assertEquals(Progress.NEW, Progress.mastery(blackOnly, "Gb").level);
    assertEquals(2, Progress.weeklyMedians(blackOnly, 12).size());

    // Recommendation for Black keys: empty -> START, weak spelling -> FOCUS, one hand done -> NEXT_HAND, both done -> KEEP_SHARP.
    assertEquals(Progress.Advice.START, Progress.recommend(base, StatsStore.BLACK).kind);
    Progress.Advice focus = Progress.recommend(withBlack, StatsStore.BLACK);
    assertEquals(Progress.Advice.FOCUS, focus.kind);
    assertEquals(StatsStore.BLACK, focus.mode);
    assertEquals("Gb", focus.note);
    assertFalse(focus.rightHand);
    assertTrue(focus.hasHand);

    List<Rep> rightDone = new ArrayList<>();
    addBlackKeys(rightDone, true, 900);
    Progress.Advice nextHand = Progress.recommend(rightDone, StatsStore.BLACK);
    assertEquals(Progress.Advice.NEXT_HAND, nextHand.kind);
    assertFalse(nextHand.rightHand);

    addBlackKeys(rightDone, false, 900);
    Progress.Advice sharp = Progress.recommend(rightDone, StatsStore.BLACK);
    assertEquals(Progress.Advice.KEEP_SHARP, sharp.kind);
    assertEquals(StatsStore.BLACK, sharp.mode);
  }

  @Test public void staleMasteredDrillsSurfaceRefreshAdviceWithoutRevokingMastery() {
    List<Rep> all = new ArrayList<>();
    long now = NOON + 14 * DAY;
    // Letters mastered 12 days ago; Finger, Both, Runs mastered within the last 2 days.
    for (String k : KEYS) for (int i = 0; i < 3; i++) {
      all.add(new Rep(now - 12 * DAY - (10_000L - i * 1000L), StatsStore.LETTERS, true, 0, k, 900, true, -1, -1, -1, true));
      all.add(new Rep(now - 12 * DAY - (5_000L - i * 1000L), StatsStore.LETTERS, false, 0, k, 900, true, -1, -1, -1, true));
      all.add(new Rep(now - 2 * DAY - (10_000L - i * 1000L), StatsStore.FINGER, true, 2, k, 1400, true, -1, -1, -1, true));
      all.add(new Rep(now - 2 * DAY - (5_000L - i * 1000L), StatsStore.FINGER, false, 2, k, 1400, true, -1, -1, -1, true));
      all.add(new Rep(now - DAY - (5_000L - i * 1000L), true, 3, k, 1400, true, true, 35));
    }
    for (int i = 0; i < 3; i++) {
      all.add(new Rep(now - 3600_000L + i * 1000L, StatsStore.RUNS, true, 1, "C", 900, true, -1, 2200, 92, true));
      all.add(new Rep(now - 3600_000L + 5000L + i * 1000L, StatsStore.RUNS, false, 1, "C", 900, true, -1, 2200, 90, true));
    }
    assertEquals(12, Progress.daysSinceLastPractice(StatsStore.forMode(all, StatsStore.LETTERS), now));
    assertEquals(0, Progress.daysSinceLastPractice(StatsStore.forMode(all, StatsStore.RUNS), now));

    // Whole-history recommendation surfaces the stalest mastered drill (Letters, 12 days ago).
    Progress.Advice overall = Progress.recommend(all, now);
    assertEquals(Progress.Advice.REFRESH, overall.kind);
    assertEquals(StatsStore.LETTERS, overall.mode);
    assertEquals(12, overall.metric);
    assertEquals(null, overall.note);

    // Viewing Letters tab specifically also suggests refreshing Letters (since Finger is already started).
    Progress.Advice lettersTab = Progress.recommend(all, StatsStore.LETTERS, now);
    assertEquals(Progress.Advice.REFRESH, lettersTab.kind);
    assertEquals(12, lettersTab.metric);

    // Runs practised today stays KEEP_SHARP.
    assertEquals(Progress.Advice.KEEP_SHARP, Progress.recommend(all, StatsStore.RUNS, now).kind);

    // When Letters is mastered 12 days ago but Finger has NOT been started yet, ADVANCE still wins.
    List<Rep> onlyLetters = new ArrayList<>();
    for (String k : KEYS) for (int i = 0; i < 3; i++) {
      onlyLetters.add(new Rep(now - 12 * DAY + i * 1000L, StatsStore.LETTERS, true, 0, k, 900, true, -1, -1, -1, true));
      onlyLetters.add(new Rep(now - 12 * DAY + 5000L + i * 1000L, StatsStore.LETTERS, false, 0, k, 900, true, -1, -1, -1, true));
    }
    assertEquals(Progress.Advice.ADVANCE, Progress.recommend(onlyLetters, StatsStore.LETTERS, now).kind);

    // Mastered Black keys untouched for 9 days surfaces REFRESH.
    List<Rep> blackOld = new ArrayList<>();
    for (String k : StatsStore.BLACK_NOTES) for (int i = 0; i < 3; i++) {
      blackOld.add(new Rep(now - 9 * DAY - (10_000L - i * 1000L), StatsStore.BLACK, true, 0, k, 900, true, -1, -1, -1, true));
      blackOld.add(new Rep(now - 9 * DAY - (5_000L - i * 1000L), StatsStore.BLACK, false, 0, k, 900, true, -1, -1, -1, true));
    }
    Progress.Advice blackRef = Progress.recommend(blackOld, StatsStore.BLACK, now);
    assertEquals(Progress.Advice.REFRESH, blackRef.kind);
    assertEquals(9, blackRef.metric);
  }

  @Test public void staleQuickKeyInActiveDrillSuggestsRefreshWhileAcuteWeakKeyStaysFocus() {
    long now = NOON + 20 * DAY;
    List<Rep> reps = new ArrayList<>();
    // Unmastered Finger drill (right hand only, moderate speed ~2100 ms so not yet Instant).
    // Right finger 2 on C was clean and on pace 14 days ago; all other keys played today at the same pace.
    for (int i = 0; i < 3; i++) {
      reps.add(new Rep(now - 14 * DAY - (5_000L - i * 1000L), StatsStore.FINGER, true, 2, "C", 2000, true, -1, -1, -1, true));
    }
    for (String k : new String[]{"D", "E", "F", "G", "A", "B"}) {
      for (int i = 0; i < 3; i++) {
        reps.add(new Rep(now - 60_000L + i * 1000L, StatsStore.FINGER, true, 2, k, 2000, true, -1, -1, -1, true));
      }
    }
    Progress.Advice refresh = Progress.recommend(reps, StatsStore.FINGER, now);
    assertEquals(Progress.Advice.REFRESH, refresh.kind);
    assertEquals("C", refresh.note);
    assertEquals(2, refresh.finger);
    assertTrue(refresh.rightHand);
    assertEquals(14, refresh.metric);

    // Adding an acutely missed, slow key today switches the recommendation back to FOCUS on that key.
    reps.add(new Rep(now - 5_000L, StatsStore.FINGER, true, 4, "G", 1200, false, -1, -1, -1, true));
    reps.add(new Rep(now - 4_000L, StatsStore.FINGER, true, 4, "G", 3800, true, -1, -1, -1, true));
    reps.add(new Rep(now - 3_000L, StatsStore.FINGER, true, 4, "G", 3700, true, -1, -1, -1, true));
    Progress.Advice focus = Progress.recommend(reps, StatsStore.FINGER, now);
    assertEquals(Progress.Advice.FOCUS, focus.kind);
    assertEquals("G", focus.note);
    assertEquals(4, focus.finger);
  }
}
