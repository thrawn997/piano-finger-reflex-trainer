package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.pianoreflex.trainer.LessonPath.Lack;
import com.pianoreflex.trainer.LessonPath.Standing;
import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** The marks that say a step of the path is done, each just short and just met. */
public class LessonPathTest {
  private static final String[] NOTES = StatsStore.WHITE_NOTES;
  private final List<Rep> all = new ArrayList<>();
  private long at = 1_000;

  private void letter(boolean right, int i, int ms, boolean ok) {
    all.add(new Rep(at += 3000, StatsStore.LETTERS, right, 0, NOTES[i % 7], ms, ok, -1, -1, -1, true, ok ? NOTES[i % 7] : "X", 1));
  }

  private void finger(int i, int ms, boolean ok) {
    all.add(new Rep(at += 3000, StatsStore.FINGER, i % 2 == 0, 1 + i % 5, NOTES[i % 7], ms, ok, -1, -1, -1, true, "", 1));
  }

  private void staff(int i, int ms, boolean ok) {
    all.add(new Rep(at += 3000, StatsStore.STAFF, true, 0, NOTES[i % 7], ms, ok, -1, -1, -1, true, "", 1));
  }

  private void staffBass(int i, int ms, boolean ok) {
    all.add(new Rep(at += 3000, StatsStore.STAFF_BASS, false, 0, NOTES[i % 7], ms, ok, -1, -1, -1, true, "", 1));
  }

  private void staffPair(int i, int ms, boolean ok, int gap) {
    all.add(new Rep(at += 3000, StatsStore.STAFF_PAIR, true, 1, NOTES[i % 7], ms, ok, gap, -1, -1, true, "", 1));
  }

  private void both(int i, int ms, int gap) {
    all.add(new Rep(at += 3000, StatsStore.BOTH, true, 1 + i % 5, NOTES[i % 7], ms, true, gap, -1, -1, true, "", 1));
  }

  private void run(boolean right, String note, boolean clean, int evenness) {
    all.add(new Rep(at += 9000, StatsStore.RUNS, right, 1, note, 1500, clean, -1, 4000, evenness, true, "", 1));
  }

  /** One note of a rhythm round: in time or not, in a metre (0 for a row from before the metre was kept) at a tempo. */
  private Rep rhythm(int metre, int bpm, boolean inTime) {
    Rep r = new Rep(at += 800, StatsStore.RHYTHM, true, 0, "C", inTime ? 40 : 200, inTime, -1, -1, -1, false, "C", 1,
        -1, 60, 70, "", bpm, inTime ? 40 : 200, 1f, 1f, Rep.NO_TIMING);
    r.metre = metre;
    all.add(r);
    return r;
  }

  /** A finished run of the scale as the drill saves it: one row a key, half a second apart, each key let go [gap] ms before the next. */
  private void scaleRun(boolean right, int mode, int gap, int crossingStrength, int wrongFingerAt) {
    int[] keys = Scale.keys(right), fingers = Scale.fingers(right), cross = Scale.crossings(right);
    for (int i = 0; i < keys.length; i++) {
      boolean crossing = i == cross[0] || i == cross[1];
      all.add(new Rep(at += 500, mode, right, fingers[i], StatsStore.WHITE_NOTES[(keys[i] % 12 * 7 + 6) / 12], i == 0 ? 0 : 500, i != wrongFingerAt,
          -1, -1, -1, true, "", 1, keys[i], keys[i], crossing ? crossingStrength : 70, right ? "treble" : "bass",
          0, Rep.NO_TIMING, 1f, Float.NaN, i == 0 ? Rep.NO_TIMING : gap));
    }
    at += 5000;
  }

  private void scaleRun(boolean right) { scaleRun(right, StatsStore.SCALE, 20, 70, -1); }

  private Standing step(int i) { return LessonPath.standing(all)[i]; }

  @Test public void aFreshStartPointsAtTheFirstStep() {
    Standing[] s = LessonPath.standing(all);
    assertEquals(Lack.PROMPTS, s[0].lack);
    assertEquals(0, s[0].have);
    assertEquals(40, s[0].want);
    assertEquals("the right hand is asked for first", 1, s[0].hand);
    assertEquals(0, LessonPath.current(LessonPath.reached(s)));
  }

  @Test public void lettersNeedsEachHandQuickAndRightOnItsLatestForty() {
    for (int i = 0; i < 40; i++) letter(true, i, 1900, true);
    assertEquals("the right hand is there, so the left is what is short", 2, step(0).hand);
    assertEquals(Lack.PROMPTS, step(0).lack);

    for (int i = 0; i < 39; i++) letter(false, i, 1900, true);
    assertEquals(39, step(0).have);
    letter(false, 39, 1900, true);
    assertTrue(step(0).met());
    assertEquals(1, LessonPath.current(LessonPath.reached(LessonPath.standing(all))));

    // Three misses in the latest forty is 92%: short of 95.
    for (int i = 0; i < 3; i++) { letter(false, i, 1900, false); letter(false, i, 1900, true); }
    assertEquals(Lack.FIRST_TRY, step(0).lack);
    assertEquals(2, step(0).hand);
  }

  @Test public void oldSlowRoundsDoNotHoldAStepShut() {
    for (int i = 0; i < 200; i++) { letter(true, i, 4500, i % 3 != 0); letter(false, i, 4500, i % 3 != 0); }
    assertFalse(step(0).met());
    for (int i = 0; i < 40; i++) { letter(true, i, 1800, true); letter(false, i, 1800, true); }
    assertTrue(step(0).met());
  }

  @Test public void lettersJustOverTheTimeIsShortByTheMedian() {
    for (int i = 0; i < 40; i++) { letter(true, i, 2050, true); letter(false, i, 1900, true); }
    assertEquals(Lack.MEDIAN, step(0).lack);
    assertEquals(2050, step(0).have);
    assertEquals(2000, step(0).want);
    assertEquals(1, step(0).hand);
  }

  @Test public void fingerIsHeldToItsCountMedianSlowestTenthAndEveryNoteAndFinger() {
    for (int i = 0; i < 89; i++) finger(i, 2400, true);
    assertEquals(Lack.PROMPTS, step(1).lack);
    assertEquals(89, step(1).have);
    finger(89, 2400, true);
    assertTrue(step(1).met());

    // Ten of the latest ninety well over four seconds: the slowest tenth is now too slow, the median is not.
    for (int i = 0; i < 10; i++) finger(i, 4200, true);
    assertEquals(Lack.SLOWEST, step(1).lack);
    assertEquals(4200, step(1).have);
  }

  @Test public void oneSlowNoteOrFingerHoldsFingerBack() {
    // Thirty-five prompts on each walk the notes and fingers evenly; G is slow whichever finger plays it.
    for (int i = 0; i < 105; i++) finger(i, NOTES[i % 7].equals("G") ? 3200 : 2000, true);
    Standing s = step(1);
    assertEquals(Lack.SLOW_NOTE, s.lack);
    assertEquals("G", s.part);
    assertEquals(3200, s.have);

    all.clear();
    for (int i = 0; i < 105; i++) finger(i, 1 + i % 5 == 5 ? 3300 : 2000, true);
    s = step(1);
    assertEquals(Lack.SLOW_FINGER, s.lack);
    assertEquals("5", s.part);
  }

  @Test public void aWrongKeyBeforeTheRightOneIsNotFirstTry() {
    // Eighty prompts right at once and ten that took a wrong key first: ninety prompts from a hundred rows, 88% first time.
    for (int i = 0; i < 80; i++) finger(i, 2000, true);
    for (int i = 0; i < 10; i++) { finger(i, 2000, false); finger(i, 2000, true); }
    Standing s = step(1);
    assertEquals("a wrong key and the right key after it are one prompt, so the count is met", Lack.FIRST_TRY, s.lack);
    assertEquals(88, s.have);
    assertEquals(90, s.want);
  }

  @Test public void bothHandsIsHeldToTheGapBetweenTheHands() {
    for (int i = 0; i < 35; i++) both(i, 2300, 130);
    assertEquals(Lack.GAP, step(2).lack);
    assertEquals(130, step(2).have);
    assertEquals(100, step(2).want);
    for (int i = 0; i < 35; i++) both(i, 2300, 90);
    assertTrue(step(2).met());
  }

  @Test public void runsNeedACleanLatestRunFromEveryKeyWithEachHandAndEvenPlaying() {
    for (String note : NOTES) run(true, note, true, 85);
    assertEquals(Lack.CLEAN_STARTS, step(3).lack);
    assertEquals(7, step(3).have);
    assertEquals(14, step(3).want);

    for (String note : NOTES) run(false, note, true, 70);
    Standing s = step(3);
    assertEquals(Lack.EVENNESS, s.lack);
    assertEquals(70, s.have);
    assertEquals("the left hand is the uneven one", 2, s.hand);

    for (String note : NOTES) run(false, note, true, 86);
    for (String note : NOTES) run(false, note, true, 86);
    assertTrue(step(3).met());

    // A stumble on the latest run from D takes that start back.
    run(true, "D", false, 40);
    assertEquals(Lack.CLEAN_STARTS, step(3).lack);
    assertEquals(13, step(3).have);
  }

  @Test public void withBothHandsUnevenTheOneFurtherBehindIsNamed() {
    for (int i = 0; i < 14; i++) { run(true, NOTES[i % 7], true, 76); all.get(all.size() - 1).slowGap = 3; }
    for (int i = 0; i < 14; i++) { run(false, NOTES[i % 7], true, 60); all.get(all.size() - 1).slowGap = 4; }
    Standing s = step(3);
    assertEquals(Lack.EVENNESS, s.lack);
    assertEquals("the left hand is further from the mark", 2, s.hand);
    assertEquals(60, s.have);
    assertEquals("with its own slow place", 4, s.slowGap);
    // Once it has passed the other, the right hand is the one to work on, and level hands start with the right.
    for (int i = 0; i < 14; i++) run(false, NOTES[i % 7], true, 78);
    assertEquals(1, step(3).hand);
    assertEquals(76, step(3).have);
    for (int i = 0; i < 14; i++) run(false, NOTES[i % 7], true, 76);
    assertEquals(1, step(3).hand);
    for (int i = 0; i < 14; i++) { run(true, NOTES[i % 7], true, 84); run(false, NOTES[i % 7], true, 84); }
    assertTrue(step(3).met());
  }

  @Test public void hurriedUnevenRunsAreToBeSlowerUntilThereIsTimeForEveryKey() {
    // How long runs took lately, how even they were, and how long the next is to take: 0 where that is no advice.
    int[][] cases = {{900, 55, 1600}, {1200, 60, 1600}, {1500, 60, 1875}, {1800, 70, 2200}, {2100, 70, 0}, {3000, 70, 0}};
    for (int[] c : cases) {
      for (String note : NOTES) for (boolean right : new boolean[] {true, false}) {
        all.add(new Rep(at += 9000, StatsStore.RUNS, right, 1, note, 900, true, -1, c[0], c[1], true, "", 1));
        all.add(new Rep(at += 9000, StatsStore.RUNS, right, 1, note, 900, true, -1, c[0], c[1], true, "", 1));
      }
      Standing s = step(3);
      assertEquals(Lack.EVENNESS, s.lack);
      assertEquals(c[0] + " ms", c[2], s.slowerMs);
      assertEquals("never quicker while they are uneven", Math.max(c[0], c[2]), LessonPath.runsLately(all, true).pace(), 100);
    }
  }

  @Test public void evenRunsMayGoALittleQuicker() {
    assertEquals("before the first there is time", 2200, LessonPath.runsLately(all, true).pace());
    for (int ms : new int[] {2000, 1000, 4000}) {
      for (int i = 0; i < 14; i++) all.add(new Rep(at += 9000, StatsStore.RUNS, true, 1, "C", 900, true, -1, ms, 88, true, "", 1));
      LessonPath.Runs lately = LessonPath.runsLately(all, true);
      assertFalse(lately.hurried());
      assertEquals(ms == 2000 ? 1800 : ms == 1000 ? 1000 : 2200, lately.pace());
    }
    assertEquals("the other hand has its own", 2200, LessonPath.runsLately(all, false).pace());
  }

  @Test public void unevenRunsSayWhereTheyAreSlowWhenItIsMostlyOnePlace() {
    for (String note : NOTES) run(true, note, true, 90);
    for (String note : NOTES) run(false, note, true, 65);
    assertEquals("rows from before the place was kept say nothing", -1, step(3).slowGap);
    int[] places = {4, 4, 0, 4, 4, 1, 4};
    for (int i = 0; i < 5; i++) { run(false, NOTES[i], true, 65); all.get(all.size() - 1).slowGap = 4; }
    assertEquals("five runs are not yet a habit", -1, step(3).slowGap);
    for (int i = 0; i < 7; i++) { run(false, NOTES[i], true, 65); all.get(all.size() - 1).slowGap = places[i]; }
    for (int i = 0; i < 7; i++) { run(false, NOTES[i], true, 65); all.get(all.size() - 1).slowGap = places[i]; }
    Standing s = step(3);
    assertEquals(Lack.EVENNESS, s.lack);
    assertEquals(2, s.hand);
    assertEquals(4, s.slowGap);
    assertEquals(10, s.slowGapIn);
    assertEquals(14, s.slowGapOf);
    // Slow here one time and there the next: nothing to point at.
    for (int i = 0; i < 14; i++) { run(false, NOTES[i % 7], true, 65); all.get(all.size() - 1).slowGap = i % 8; }
    assertEquals(-1, step(3).slowGap);
    // It is kept in the file.
    java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US);
    assertEquals(5, StatsStore.parseLine(StatsStore.toLine(all.get(all.size() - 1), fmt)).slowGap);
  }

  @Test public void aStepOnceReachedStaysReachedAndThePointerIsTheFirstNotReached() {
    assertEquals(0, LessonPath.current(0));
    assertEquals("finger passed while letters has not: letters is still the step to be on", 0, LessonPath.current(0b0010));
    assertEquals(2, LessonPath.current(0b0011));
    assertEquals("reading the staff follows the four drills of the first lesson", 4, LessonPath.current(0b1111));
    assertEquals(2, LessonPath.LESSON[4]);
    assertEquals(StatsStore.STAFF, LessonPath.MODE[4]);
    assertEquals("stacked staff pairs follow single staff notes", 5, LessonPath.current(0b11111));
    assertEquals(2, LessonPath.LESSON[5]);
    assertEquals(StatsStore.STAFF_PAIR, LessonPath.MODE[5]);
    assertEquals("rhythm follows, in the third lesson", 6, LessonPath.current(0b111111));
    assertEquals(3, LessonPath.LESSON[6]);
    assertEquals(StatsStore.RHYTHM, LessonPath.MODE[6]);
    assertEquals("the bass staff follows, in the fourth lesson", 7, LessonPath.current(0b1111111));
    assertEquals(4, LessonPath.LESSON[7]);
    assertEquals(StatsStore.STAFF_BASS, LessonPath.MODE[7]);
    assertEquals("then the scale with each hand, also in the fourth lesson", 8, LessonPath.current(0b11111111));
    assertEquals(StatsStore.SCALE, LessonPath.MODE[8]);
    assertEquals(1, LessonPath.HAND[8]);
    assertEquals(2, LessonPath.HAND[9]);
    assertEquals(4, LessonPath.LESSON[9]);
    assertEquals(LessonPath.STEPS, LessonPath.current(0b1111111111));
  }

  @Test public void bassStaffNotesAreHeldToSixtyNotesNinetyPercentAndTheirOwnTimes() {
    for (int i = 0; i < 59; i++) staffBass(i, 2300, true);
    assertEquals(Lack.PROMPTS, step(7).lack);
    assertEquals(59, step(7).have);
    staffBass(59, 2300, true);
    assertTrue("60 notes typically 2.3 s is inside the 2.5 s mark", step(7).met());
    assertFalse("bass notes say nothing about the treble step", step(4).met());

    for (int i = 0; i < 60; i++) staffBass(i, i % 10 < 2 ? 4200 : 2300, true);
    assertEquals(Lack.SLOWEST, step(7).lack);
    assertEquals(LessonPath.STAFF_BASS_SLOWEST_MS, step(7).want);

    for (int i = 0; i < 60; i++) staffBass(i, 2300, i % 5 != 0);
    assertEquals("a wrong octave is a miss and counts against first try", Lack.FIRST_TRY, step(7).lack);
  }

  @Test public void staffPairsIsHeldToThirtyPairsEightyFivePercentAndThreeSeconds() {
    for (int i = 0; i < 29; i++) staffPair(i, 2800, true, 45);
    assertEquals(Lack.PROMPTS, step(5).lack);
    assertEquals(29, step(5).have);
    assertEquals(30, step(5).want);
    staffPair(29, 2800, true, 45);
    assertTrue(step(5).met());

    // Five misses out of the latest 30 is 83% (short of 85%).
    for (int i = 0; i < 30; i++) {
      if (i < 5) staffPair(i, 2500, false, 180);
      staffPair(i, 2500, true, 40);
    }
    assertEquals(Lack.FIRST_TRY, step(5).lack);
    assertEquals(85, step(5).want);

    // Median above 3.0 s holds the step back even at 100% first try.
    all.clear();
    for (int i = 0; i < 30; i++) staffPair(i, 3100, true, 50);
    assertEquals(Lack.MEDIAN, step(5).lack);
    assertEquals(3000, step(5).want);
  }

  @Test public void staffNotesIsHeldToItsCountFirstTryMedianAndSlowestTenth() {
    for (int i = 0; i < 59; i++) staff(i, 2100, true);
    assertEquals(Lack.PROMPTS, step(4).lack);
    assertEquals(59, step(4).have);
    staff(59, 2100, true);
    assertTrue(step(4).met());

    for (int i = 0; i < 7; i++) staff(i, 3600, true);
    assertEquals(Lack.SLOWEST, step(4).lack);

    // A key in the wrong octave is saved as a miss: seven of the latest sixty prompts is under nine in ten.
    for (int i = 0; i < 60; i++) { if (i < 7) staff(i, 2000, false); staff(i, 2000, true); }
    assertEquals(Lack.FIRST_TRY, step(4).lack);
  }

  @Test public void rhythmNeedsBothMetresInTimeAtTheMarksTempo() {
    assertEquals(Lack.RHYTHM_NOTES, step(6).lack);
    assertEquals("three in a bar is asked for first", 3, step(6).metre);
    assertEquals("3/4", step(6).part);
    assertEquals(0, step(6).have);
    assertEquals(LessonPath.RHYTHM_NOTES, step(6).want);

    for (int i = 0; i < 24; i++) rhythm(3, 60, true);
    assertEquals("a click slower than the mark's tempo does not count", 0, step(6).have);
    for (int i = 0; i < 24; i++) rhythm(0, 76, true);
    assertEquals("rows from before the metre was kept count for neither", 0, step(6).have);
    for (int i = 0; i < 23; i++) rhythm(3, 72, true);
    assertEquals(23, step(6).have);
    rhythm(3, 80, true);
    assertEquals("3/4 is done, so 4/4 is what is short", 4, step(6).metre);
    assertEquals(Lack.RHYTHM_NOTES, step(6).lack);

    for (int i = 0; i < 24; i++) rhythm(4, 76, i % 8 != 0);
    assertEquals(Lack.RHYTHM_IN_TIME, step(6).lack);
    assertEquals("21 of 24 rounds as on the phrase card", 88, step(6).have);
    assertEquals(90, step(6).want);
    assertEquals("4/4", step(6).part);
    assertFalse(step(6).met());

    for (int i = 0; i < 24; i++) rhythm(4, 76, i != 0 && i != 12);
    assertTrue("22 of 24 is 92%", step(6).met());
    assertFalse("rhythm says nothing about the bass step", step(7).met());

    // The latest notes decide: a later ragged round in three opens the step's standing again.
    for (int i = 0; i < 24; i++) rhythm(3, 72, i % 2 == 0);
    assertEquals(Lack.RHYTHM_IN_TIME, step(6).lack);
    assertEquals(3, step(6).metre);
  }

  @Test public void rhythmPenaltiesLowerAccuracyWithoutAddingPlayedNotesAndLeaveWithTheirNotes() {
    for (int i = 0; i < 24; i++) rhythm(4, 76, true);
    rhythm(3, 76, true).rhythmPenalties = 3;
    for (int i = 0; i < 22; i++) rhythm(3, 76, true);
    assertEquals(Lack.RHYTHM_NOTES, step(6).lack);
    assertEquals(23, step(6).have);
    rhythm(3, 76, true);
    assertEquals(Lack.RHYTHM_IN_TIME, step(6).lack);
    assertEquals("24 of 27", 89, step(6).have);
    rhythm(3, 76, true);
    assertTrue("the oldest note and its penalties are outside the window", step(6).met());
  }

  @Test public void rhythmMetreAndPenaltiesAreKeptInTheFile() {
    rhythm(3, 72, true).rhythmPenalties = 2;
    java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US);
    String line = StatsStore.toLine(all.get(0), fmt);
    assertTrue(line, line.endsWith(",3,,,2"));
    assertEquals(3, StatsStore.parseLine(line).metre);
    assertEquals(2, StatsStore.parseLine(line).rhythmPenalties);
    assertTrue(StatsStore.HEADER.endsWith(",legato_gap_ms,metre,after_voice_ms,slow_gap,rhythm_penalties"));
    String previous = line.substring(0, line.lastIndexOf(','));
    assertEquals(3, StatsStore.parseLine(previous).metre);
    assertEquals(0, StatsStore.parseLine(previous).rhythmPenalties);
    assertEquals(0, StatsStore.parseLine(previous + ",-1").rhythmPenalties);
    assertEquals(0, StatsStore.parseLine(previous + ",invalid").rhythmPenalties);
    String old = line.substring(0, line.lastIndexOf(",3,,,2"));
    assertEquals("a row written before the column was there", 0, StatsStore.parseLine(old).metre);
    letter(true, 0, 900, true);
    assertTrue("other drills leave it empty", StatsStore.toLine(all.get(1), fmt).endsWith(",,,,"));
  }

  @Test public void theScaleNeedsThreeRunsInARowAtTheMarkWithEachHand() {
    assertEquals(Lack.SCALE_RUNS, step(8).lack);
    assertEquals(0, step(8).have);
    assertEquals(3, step(8).want);
    scaleRun(true);
    scaleRun(true);
    assertEquals(2, step(8).have);
    assertEquals("the right hand's runs say nothing for the left", 0, step(9).have);
    scaleRun(true);
    assertTrue(step(8).met());

    // The latest runs decide, and each fault the drill marks breaks the row of good ones.
    scaleRun(true, StatsStore.SCALE, 200, 70, -1);
    assertEquals("a detached run", 0, step(8).have);
    scaleRun(true);
    assertEquals(1, step(8).have);
    scaleRun(true, StatsStore.SCALE, 20, 100, -1);
    assertEquals("a thumped crossing note", 0, step(8).have);
    scaleRun(true);
    scaleRun(true, StatsStore.SCALE, 20, 70, 3);
    assertEquals("a wrong finger", 0, step(8).have);
    scaleRun(true);
    scaleRun(true);
    scaleRun(true);
    assertTrue(step(8).met());

    // Runs asked to get louder and softer are saved under their own word and are not judged here.
    scaleRun(true, StatsStore.SCALE_SHAPED, 200, 100, -1);
    assertTrue(step(8).met());

    for (int i = 0; i < 3; i++) scaleRun(false);
    assertTrue(step(9).met());
    assertTrue(step(8).met());
  }

  @Test public void theRoundsOfTheScaleAreSavedUnderTheirOwnWords() {
    java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US);
    int[] modes = {StatsStore.SCALE, StatsStore.SCALE_OUT, StatsStore.SCALE_PAR, StatsStore.SCALE_SHAPED};
    String[] words = {"scale", "scale_out", "scale_par", "scale_shaped"};
    for (int i = 0; i < modes.length; i++) {
      Rep r = new Rep(at += 500, modes[i], true, 1, "C", 500, true, 30, -1, -1, true, "C", 1, 60, 60, 70, "treble", 0, Rep.NO_TIMING, 1f, Float.NaN, 20);
      String line = StatsStore.toLine(r, fmt);
      assertTrue(line, line.contains("," + words[i] + ","));
      assertEquals(modes[i], StatsStore.parseLine(line).mode());
    }
  }

  @Test public void withTheVoiceOnTheSpeedMarksGoByTheTimeAfterTheVoice() {
    // Both hands, every answer right, 2.9 s from the prompt: too slow for the mark by the whole time.
    for (int i = 0; i < LessonPath.BOTH_PROMPTS; i++) both(i, 2900, 30);
    Standing whole = LessonPath.standing(all)[2];
    assertEquals(Lack.MEDIAN, whole.lack);
    assertEquals(2900, whole.have);
    // The same answers with the voice heard: 1.8 s of that was the prompt being said, and the key came 1.1 s after.
    for (Rep r : all) r.afterVoiceMs = 1100;
    assertEquals(Lack.NOTHING, LessonPath.standing(all)[2].lack);
    // Slow after the voice is still slow, and it is the time after the voice that is shown.
    for (Rep r : all) r.afterVoiceMs = LessonPath.BOTH_MEDIAN_MS + 200;
    Standing slow = LessonPath.standing(all)[2];
    assertEquals(Lack.MEDIAN, slow.lack);
    assertEquals(LessonPath.BOTH_MEDIAN_MS + 200, slow.have);
    // A key before the voice had finished waited for nothing.
    for (Rep r : all) r.afterVoiceMs = 0;
    assertEquals(Lack.NOTHING, LessonPath.standing(all)[2].lack);
  }

  @Test public void stepProgressIsMonotonicAndNeverJumpsUpOnASlip() {
    // Runs: 14/14 clean starts, right hand 61% even, left hand 50% even — mirrors a real glasses session.
    for (int i = 0; i < 14; i++) run(true, NOTES[i % 7], true, 61);
    for (int i = 0; i < 14; i++) run(false, NOTES[i % 7], true, 50);
    Standing before = step(3);
    assertEquals(Lack.EVENNESS, before.lack);
    assertEquals(3, before.checks.size());
    assertTrue("clean starts check is met", before.checks.get(0).met);
    assertFalse("right evenness is not yet met", before.checks.get(1).met);
    assertFalse("left evenness is not yet met", before.checks.get(2).met);
    assertEquals("average of both hands toward 80%", (61 / 80f + 50 / 80f) / 2f, before.progress, .001f);

    // Slipping on one key must lower overall progress — never jump up to 13/14 = 92%.
    run(true, "D", false, 40);
    Standing slipped = step(3);
    assertEquals(Lack.CLEAN_STARTS, slipped.lack);
    assertTrue("a slip lowers progress (" + slipped.progress + " vs " + before.progress + ")", slipped.progress < before.progress);
    assertFalse("clean starts check drops to unmet", slipped.checks.get(0).met);

    // Finishing the right hand on Letters puts progress smoothly at 50%, not 0%.
    all.clear();
    for (int i = 0; i < LessonPath.LETTERS_PROMPTS; i++) letter(true, i, 1500, true);
    Standing halfLetters = step(0);
    assertEquals(Lack.PROMPTS, halfLetters.lack);
    assertEquals(2, halfLetters.hand);
    assertEquals(.5f, halfLetters.progress, .001f);
    assertTrue("right hand summary check is met", halfLetters.checks.get(0).met);

    // Unfinished steps never report 100% progress.
    for (int i = 0; i < LessonPath.LETTERS_PROMPTS; i++) letter(false, i, 2001, true);
    Standing almost = step(0);
    assertFalse(almost.met());
    assertTrue("capped below 1.0 until met", almost.progress <= .99f);
  }
}
