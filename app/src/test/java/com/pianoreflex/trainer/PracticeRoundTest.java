package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.pianoreflex.trainer.PracticeRound.FeedbackKind;
import com.pianoreflex.trainer.PracticeRound.FingerCheckPlan;
import com.pianoreflex.trainer.PracticeRound.FingerResult;
import com.pianoreflex.trainer.PracticeRound.InputOutcome;
import com.pianoreflex.trainer.PracticeRound.OutcomeKind;
import com.pianoreflex.trainer.PracticeRound.Scored;
import com.pianoreflex.trainer.PracticeRound.Settings;
import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;

/** Pure unit tests for {@link PracticeRound}: no activity, views or Robolectric needed. */
public class PracticeRoundTest {
  private static final long WALL = 1_796_500_000_000L;

  private static Settings letters(int roundLength, int dailyGoal) {
    return new Settings(StatsStore.LETTERS, 0, roundLength, dailyGoal, false, true);
  }

  private static Settings finger(int roundLength, boolean repeatAsAsked) {
    return new Settings(StatsStore.FINGER, 0, roundLength, 50, false, repeatAsAsked);
  }

  private static Settings bothHands() {
    return new Settings(StatsStore.BOTH, 0, 20, 50, false, true);
  }

  private static Settings runs() {
    return new Settings(StatsStore.RUNS, 0, 20, 50, false, true);
  }

  @Test public void rightKeyScoresUpdatesTallyAndIgnoresFollowUpWhileAwaiting() {
    RoundTally tally = new RoundTally();
    PracticeRound practice = new PracticeRound(tally, new Random(1));
    List<Rep> history = new ArrayList<>();
    Settings cfg = letters(2, 50);

    // Free play when no round is running flashes without scoring or recording.
    InputOutcome idle = practice.onInput(cfg, history, "C", 0, true, 0, -1, 100L, 100L, WALL);
    assertEquals(OutcomeKind.FREE_PLAY, idle.kind);
    assertTrue(idle.flash && idle.flashOk && !idle.guideStrike);
    assertTrue(history.isEmpty());

    practice.start();
    practice.nextPrompt(cfg, history, 1_000L);
    practice.curNote = "E";
    practice.curRight = true;

    // Arrival time is 500 ms after prompt, main thread handled it 70 ms later: elapsed is 500 ms.
    InputOutcome out = practice.onInput(cfg, history, "E", -1, false, 1037, 64, 1_500L, 1_570L, WALL);
    assertEquals(OutcomeKind.SCORED, out.kind);
    assertTrue(out.flash && out.flashOk && !out.flashStep && out.guideStrike);
    assertTrue(out.answerGuide && out.answerOk && out.answerFast);
    assertTrue(out.buzz && out.buzzOk);
    assertNotNull(out.scored);
    assertTrue(out.scored.ok);
    assertEquals(500, out.scored.press.el);
    assertEquals(FeedbackKind.CORRECT_FIRST, out.scored.feedback);
    assertFalse(out.scored.roundOver);
    assertEquals(460L, out.scored.nextDelayMs);
    assertEquals(1, tally.done);
    assertEquals(0, tally.misses);
    assertEquals(1, history.size());
    assertTrue(history.get(0).correct);
    assertEquals("E", history.get(0).played);
    assertEquals(1, history.get(0).attempt);
    assertTrue(practice.awaiting);

    // Another key while awaiting the next prompt is ignored.
    InputOutcome ignored = practice.onInput(cfg, history, "F", -1, false, 1038, 65, 1_650L, 1_650L, WALL);
    assertEquals(OutcomeKind.IGNORED_AWAITING, ignored.kind);
    assertEquals(1, tally.done);
    assertEquals(1, history.size());

    // Final prompt of the round sets roundOver and uses the longer 900 ms pause.
    practice.nextPrompt(cfg, history, 2_100L);
    practice.curNote = "G";
    InputOutcome last = practice.onInput(cfg, history, "G", -1, false, 1039, 67, 2_500L, 2_500L, WALL + 1000);
    assertTrue(last.scored.roundOver);
    assertEquals(900L, last.scored.nextDelayMs);
  }

  @Test public void wrongKeyRecordsOnlyFirstMissAndTracksAttemptCount() {
    RoundTally tally = new RoundTally();
    PracticeRound practice = new PracticeRound(tally, new Random(2));
    List<Rep> history = new ArrayList<>();
    Settings cfg = finger(20, false);

    practice.start();
    practice.nextPrompt(cfg, history, 1_000L);
    practice.curNote = "C";
    practice.curRight = true;
    practice.curFinger = 3;

    InputOutcome firstMiss = practice.onInput(cfg, history, "D", -1, false, 1036, 62, 1_400L, 1_400L, WALL);
    assertEquals(OutcomeKind.SCORED, firstMiss.kind);
    assertTrue(firstMiss.playMiss && !firstMiss.playNote);
    assertFalse(firstMiss.scored.ok);
    assertEquals(FeedbackKind.WRONG_FINGER, firstMiss.scored.feedback);
    assertFalse(practice.awaiting);
    assertNotNull(firstMiss.scored.recorded);
    assertEquals(1, tally.misses);
    assertEquals(1, history.size());
    assertFalse(history.get(0).correct);
    assertEquals("D", history.get(0).played);
    assertEquals(1, history.get(0).attempt);

    // Second miss on the same prompt increments round misses without adding a second wrong row.
    InputOutcome secondMiss = practice.onInput(cfg, history, "E", -1, false, 1037, 64, 1_700L, 1_700L, WALL + 300);
    assertFalse(secondMiss.scored.ok);
    assertNull(secondMiss.scored.recorded);
    assertEquals(2, tally.misses);
    assertEquals(1, history.size());

    // Answering on the third try records attempt = 3.
    InputOutcome right = practice.onInput(cfg, history, "C", -1, false, 1035, 60, 2_000L, 2_000L, WALL + 600);
    assertTrue(right.scored.ok);
    assertNotNull(right.scored.recorded);
    assertEquals(1, tally.done);
    assertEquals(2, history.size());
    assertTrue(history.get(1).correct);
    assertEquals("C", history.get(1).played);
    assertEquals(3, history.get(1).attempt);
  }

  @Test public void wrongHardwareKeyJustAfterAnotherKeyIsBrushedInPassing() {
    RoundTally tally = new RoundTally();
    PracticeRound practice = new PracticeRound(tally, new Random(3));
    List<Rep> history = new ArrayList<>();
    Settings cfg = letters(20, 50);

    practice.start();
    practice.nextPrompt(cfg, history, 1_000L);
    practice.curNote = "C";

    // First wrong key sets lastPressAt and counts as a miss.
    InputOutcome realMiss = practice.onInput(cfg, history, "E", -1, false, 1037, 64, 1_400L, 1_400L, WALL);
    assertEquals(OutcomeKind.SCORED, realMiss.kind);
    assertEquals(1, tally.misses);

    // Wrong hardware key 60 ms later is treated as a neighbour brushed in passing and not scored.
    InputOutcome brushed = practice.onInput(cfg, history, "D", -1, false, 1036, 62, 1_460L, 1_460L, WALL + 60);
    assertEquals(OutcomeKind.BRUSHED, brushed.kind);
    assertFalse(brushed.flash || brushed.buzz || brushed.playMiss || brushed.playNote);
    assertNull(brushed.scored);
    assertTrue(brushed.logLine, brushed.logLine.contains("brushed in passing"));
    assertEquals(1, tally.misses);

    // An on-screen key (keyId < 1000) within 60 ms is intentional and still scored.
    InputOutcome screenMiss = practice.onInput(cfg, history, "D", 1, true, 1, -1, 1_510L, 1_510L, WALL + 110);
    assertEquals(OutcomeKind.SCORED, screenMiss.kind);
    assertEquals(2, tally.misses);
  }

  @Test public void bothHandsPairsTwoDistinctKeysAndMeasuresGapAndLeader() {
    RoundTally tally = new RoundTally();
    PracticeRound practice = new PracticeRound(tally, new Random(4));
    List<Rep> history = new ArrayList<>();
    Settings cfg = bothHands();

    practice.start();
    practice.nextPrompt(cfg, history, 1_000L);
    practice.curNote = "C";
    practice.curFinger = 2;

    // First hand down: waits for the other hand, flashes as a step, and asks to schedule the hint.
    InputOutcome first = practice.onInput(cfg, history, "C", -1, false, 1028, 48, 1_500L, 1_500L, WALL);
    assertEquals(OutcomeKind.BOTH_FIRST_KEY, first.kind);
    assertTrue(first.flash && first.flashOk && first.flashStep && first.guideStrike);
    assertTrue(first.scheduleOtherHandHint);
    assertEquals(0, tally.done);

    // Repeating the same key does not complete the pair, re-schedule the hint, or re-trigger guide strike.
    InputOutcome repeat = practice.onInput(cfg, history, "C", -1, false, 1028, 48, 1_540L, 1_540L, WALL + 40);
    assertEquals(OutcomeKind.BOTH_FIRST_KEY, repeat.kind);
    assertFalse(repeat.scheduleOtherHandHint);
    assertFalse(repeat.guideStrike);
    assertEquals(0, tally.done);

    // Second hand lands 140 ms later on a higher key: left hand led, gap exceeds TOGETHER_MS.
    InputOutcome second = practice.onInput(cfg, history, "C", -1, false, 1035, 60, 1_640L, 1_640L, WALL + 140);
    assertEquals(OutcomeKind.SCORED, second.kind);
    assertTrue(second.cancelOtherHandHint);
    assertTrue(second.scored.ok);
    assertEquals(140, second.scored.press.gap);
    assertTrue(second.scored.press.leftLed);
    assertEquals(FeedbackKind.HANDS_APART, second.scored.feedback);
    assertFalse(second.scored.positive);
    assertEquals(1, tally.done);
    assertEquals(Integer.valueOf(140), tally.gaps.get(0));
    assertEquals(140, history.get(0).gapMs);

    // Next pair: right hand lands 15 ms before left hand (within TOGETHER_MS).
    practice.nextPrompt(cfg, history, 3_000L);
    practice.curNote = "G";
    practice.onInput(cfg, history, "G", -1, false, 1039, 67, 3_400L, 3_400L, WALL + 2000);
    InputOutcome tight = practice.onInput(cfg, history, "G", -1, false, 1032, 55, 3_415L, 3_415L, WALL + 2015);
    assertEquals(OutcomeKind.SCORED, tight.kind);
    assertEquals(15, tight.scored.press.gap);
    assertFalse(tight.scored.press.leftLed);
    assertEquals(FeedbackKind.TOGETHER_FIRST, tight.scored.feedback);
    assertTrue(tight.scored.positive);
  }

  @Test public void aRunOnARealPianoMayStartInAnyOctave() {
    RoundTally tally = new RoundTally();
    PracticeRound practice = new PracticeRound(tally, new Random(5));
    List<Rep> history = new ArrayList<>();
    Settings cfg = runs();

    practice.start();
    practice.nextPrompt(cfg, history, 1_000L);
    practice.curNote = "C";
    practice.curRight = true;
    practice.curFinger = 1;
    // The lowest, the ones between, and the top one of the keys that were lined up, or beyond them.
    for (int octave = -2; octave <= 2; octave++) {
      int key = 1035 + 7 * octave;
      for (int i = 0; i < 9; i++) {
        int white = key + RunJudge.Way.WHOLE.offset[i];
        InputOutcome step = practice.onInput(cfg, history, "CDEFG".substring(RunJudge.Way.WHOLE.offset[i], RunJudge.Way.WHOLE.offset[i] + 1), -1, false,
            white, StudioKeys.semitoneOfWhite(white - 1000), 1_100L + 10 * i, 1_100L + 10 * i, WALL);
        assertEquals("octave " + octave + " step " + i, i < 8 ? OutcomeKind.RUN_STEP : OutcomeKind.SCORED, step.kind);
      }
      assertEquals(0, tally.misses);
      practice.nextPrompt(cfg, history, 1_000L);
      practice.curNote = "C";
      practice.curRight = true;
      practice.curFinger = 1;
    }
  }

  @Test public void runTracksNineStepsChecksRoomOnScreenAndResetsAfterAMistake() {
    RoundTally tally = new RoundTally();
    PracticeRound practice = new PracticeRound(tally, new Random(5));
    List<Rep> history = new ArrayList<>();
    Settings cfg = runs();

    practice.start();
    practice.nextPrompt(cfg, history, 1_000L);
    practice.curNote = "C";
    practice.curRight = true;
    practice.curFinger = 1;

    // On-screen keyboard ends at index 13, so starting at index 11 upwards has no room.
    InputOutcome noRoomScreen = practice.onInput(cfg, history, "G", 11, true, 11, -1, 1_350L, 1_350L, WALL + 50);
    // (Not matching curNote C -> scored wrong; try with curNote G.)
    assertEquals(OutcomeKind.SCORED, noRoomScreen.kind);
    practice.nextPrompt(cfg, history, 1_500L);
    practice.curNote = "G";
    practice.curRight = true;
    practice.curFinger = 1;
    InputOutcome screenEdge = practice.onInput(cfg, history, "G", 11, true, 11, -1, 1_700L, 1_700L, WALL + 200);
    assertEquals(OutcomeKind.RUN_NO_ROOM_SCREEN, screenEdge.kind);
    assertTrue(screenEdge.flash && screenEdge.flashOk && !screenEdge.flashStep);
    assertEquals(0, practice.run.getStep());

    // Start a run from C4 (keyId 1035), play C-D-E, then miss F by playing G -> resets runStep to 0.
    practice.nextPrompt(cfg, history, 2_000L);
    practice.curNote = "C";
    practice.curRight = true;
    practice.curFinger = 1;
    assertEquals(OutcomeKind.RUN_STEP, practice.onInput(cfg, history, "C", -1, false, 1035, 60, 2_500L, 2_500L, WALL + 500).kind);
    assertEquals(OutcomeKind.RUN_STEP, practice.onInput(cfg, history, "D", -1, false, 1036, 62, 2_700L, 2_700L, WALL + 700).kind);
    assertEquals(OutcomeKind.RUN_STEP, practice.onInput(cfg, history, "E", -1, false, 1037, 64, 2_900L, 2_900L, WALL + 900).kind);
    assertEquals(3, practice.run.getStep());

    InputOutcome wrongMid = practice.onInput(cfg, history, "G", -1, false, 1039, 67, 3_100L, 3_100L, WALL + 1100);
    assertEquals(OutcomeKind.SCORED, wrongMid.kind);
    assertFalse(wrongMid.scored.ok);
    assertEquals(FeedbackKind.WRONG_RUN, wrongMid.scored.feedback);
    assertEquals("F", wrongMid.scored.press.runExpected);
    assertEquals(0, practice.run.getStep());

    // Complete all nine notes evenly spaced by 200 ms: reaction time is to the first note, evenness is 100%.
    String[] notes = {"C", "D", "E", "F", "G", "F", "E", "D", "C"};
    int[] keys = {1035, 1036, 1037, 1038, 1039, 1038, 1037, 1036, 1035};
    long t = 4_000L;
    InputOutcome last = null;
    for (int i = 0; i < notes.length; i++) {
      long at = t + i * 200L;
      last = practice.onInput(cfg, history, notes[i], -1, false, keys[i], StudioKeys.semitoneOfWhite(keys[i] - 1000),
          at, at, WALL + 2000 + i * 200L);
      if (i < notes.length - 1) {
        assertEquals(OutcomeKind.RUN_STEP, last.kind);
        assertEquals(i + 1, practice.run.getStep());
      }
    }
    assertNotNull(last);
    assertEquals(OutcomeKind.SCORED, last.kind);
    assertTrue(last.scored.ok);
    assertEquals(0, practice.run.getStep());
    assertEquals(2000, last.scored.press.el);     // 4000 - 2000 (time to the first note)
    assertEquals(1600, last.scored.press.runMs);  // 8 gaps * 200 ms
    assertEquals(100, last.scored.press.even);
    assertEquals(FeedbackKind.RUN_EVEN, last.scored.feedback);
    assertEquals(800L, last.scored.nextDelayMs);
    assertEquals(1, tally.done);
    assertEquals(Integer.valueOf(1600), tally.runMs.get(0));
    assertEquals(Integer.valueOf(100), tally.even.get(0));
  }

  /** Plays keys of a run from C4 upwards, by their place from it, each at its time. Returns what came of the last. */
  private static InputOutcome sweep(PracticeRound practice, Settings cfg, List<Rep> history, int[] places, long[] times) {
    String letters = "CDEFGAB";
    InputOutcome last = null;
    for (int i = 0; i < places.length; i++) {
      int key = 1035 + places[i];
      last = practice.onInput(cfg, history, letters.substring(places[i], places[i] + 1), -1, false, key, StudioKeys.semitoneOfWhite(key - 1000),
          times[i], times[i], WALL + times[i]);
    }
    return last;
  }

  private static PracticeRound slippedRun(List<Rep> history, Settings cfg) {
    PracticeRound practice = new PracticeRound(new RoundTally(), new Random(5));
    practice.start();
    practice.nextPrompt(cfg, history, 1_000L);
    practice.curNote = "C";
    practice.curRight = true;
    practice.curFinger = 1;
    // C D E, F left out, G, and on back down to C as if nothing had happened.
    sweep(practice, cfg, history, new int[] {0, 1, 2, 4, 3, 2, 1, 0}, new long[] {2000, 2200, 2400, 2600, 2800, 3000, 3200, 3400});
    assertTrue("the player is told to go back to C", practice.run.getBack());
    return practice;
  }

  @Test public void aRunTakenUpFromTheKeyASlipEndedOnIsNotJudgedOnThePause() {
    List<Rep> history = new ArrayList<>();
    Settings cfg = runs();
    PracticeRound practice = slippedRun(history, cfg);
    // Two seconds to think, then on from D: even but for the turn.
    InputOutcome end = sweep(practice, cfg, history, new int[] {1, 2, 3, 4, 3, 2, 1, 0}, new long[] {5400, 5600, 5800, 6000, 6260, 6460, 6660, 6860});
    assertTrue(end.scored.ok);
    assertEquals("seven gaps played and one like them", 1460 + 208, end.scored.press.runMs);
    assertEquals(90, end.scored.press.even);
    assertEquals("the turn, not the pause", 4, end.scored.press.slowGap);
    assertEquals(4, end.scored.recorded.slowGap);
  }

  @Test public void theStartingKeyPlayedAgainAfterASlipIsTheStartAndNoMistake() {
    List<Rep> history = new ArrayList<>();
    Settings cfg = runs();
    PracticeRound practice = slippedRun(history, cfg);
    int rows = history.size();
    InputOutcome end = sweep(practice, cfg, history, new int[] {0, 1, 2, 3, 4, 3, 2, 1, 0}, new long[] {5400, 5600, 5800, 6000, 6200, 6400, 6600, 6800, 7000});
    assertTrue(end.scored.ok);
    assertEquals(1600, end.scored.press.runMs);
    assertEquals(100, end.scored.press.even);
    assertEquals("only the finished run is a new row", rows + 1, history.size());
  }

  @Test public void aRunFromTheWrongKeyIsOneMissHoweverLongItIsPlayedOn() {
    List<Rep> history = new ArrayList<>();
    Settings cfg = runs();
    RoundTally tally = new RoundTally();
    PracticeRound practice = new PracticeRound(tally, new Random(5));
    practice.start();
    practice.nextPrompt(cfg, history, 1_000L);
    practice.curNote = "C";
    practice.curRight = true;
    practice.curFinger = 1;
    tally.momentum = 5;
    InputOutcome first = sweep(practice, cfg, history, new int[] {1}, new long[] {2000});
    assertEquals(OutcomeKind.SCORED, first.kind);
    assertEquals(FeedbackKind.WRONG_LETTERS, first.scored.feedback);
    // D is not C. The rest of the run from D makes a sound on the on-screen piano, and nothing else.
    for (int i = 1; i < 9; i++) {
      InputOutcome next = sweep(practice, cfg, history, new int[] {1 + RunJudge.Way.WHOLE.offset[i]}, new long[] {2000 + 200 * i});
      assertEquals(OutcomeKind.RUN_ADRIFT, next.kind);
      assertNull(next.scored);
      assertFalse(next.playMiss || next.flash || next.buzz || next.guideStrike);
      assertTrue(next.logLine, next.logLine.endsWith("the run begins again from C"));
    }
    assertEquals(1, tally.misses);
    assertEquals(3, tally.momentum);
    assertEquals(1, history.size());
    assertFalse(history.get(0).correct);
    assertEquals("D", history.get(0).played);

    InputOutcome begun = sweep(practice, cfg, history, new int[] {0}, new long[] {6000});
    assertEquals(OutcomeKind.RUN_STEP, begun.kind);
    assertEquals("keyboard key C, the run is begun again", begun.logLine);
    InputOutcome end = sweep(practice, cfg, history, new int[] {1, 2, 3, 4, 3, 2, 1, 0}, new long[] {6200, 6400, 6600, 6800, 7000, 7200, 7400, 7600});
    assertTrue(end.scored.ok);
    assertTrue(end.logLine, end.logLine.contains(", run 1600 ms, evenness 100, steps of [200, 200, 200, 200, 200, 200, 200, 200] ms"));
    assertEquals(5000, end.scored.press.el);
    assertEquals("the second try", 2, end.scored.recorded.attempt);
    assertEquals(1, tally.misses);
    assertEquals(1, tally.done);
  }

  /** The latest runs of one hand, all alike. */
  private static void ranLately(List<Rep> history, boolean right, int evenness, int slowGap) {
    for (int i = 0; i < 14; i++) {
      Rep r = new Rep(WALL - 200_000L + i * 5_000L, StatsStore.RUNS, right, 1, "CDEFGAB".substring(i % 7, i % 7 + 1), 900, true, -1, 1200, evenness, true);
      r.slowGap = slowGap;
      history.add(r);
    }
  }

  /** The first prompts of a round: W for a whole run and t for its turn alone. */
  private static String askedFor(PracticeRound practice, Settings cfg, List<Rep> history, int prompts) {
    StringBuilder asked = new StringBuilder();
    for (int i = 0; i < prompts; i++) {
      PracticeRound.PromptChosen next = practice.nextPrompt(cfg, history, 1_000L, WALL);
      boolean turn = practice.run.getWay() == RunJudge.Way.TURN;
      asked.append(turn ? 't' : 'W');
      assertEquals(turn ? 3 : 1, next.finger);
      assertEquals(next.finger, practice.curFinger);
      assertEquals(next.note, practice.curNote);
      if (next.logLine != null) assertEquals(next.logLine, turn, next.logLine.contains("only the turn: 3 on " + next.note));
    }
    return asked.toString();
  }

  @Test public void whereRunsHangInTheTurnSomePromptsAreTheTurnAlone() {
    for (boolean weakSpots : new boolean[] {false, true}) {
      Settings cfg = new Settings(StatsStore.RUNS, 0, 20, 50, weakSpots, true);
      List<Rep> history = new ArrayList<>();
      PracticeRound practice = new PracticeRound(new RoundTally(), new Random(5));
      // On the way to the little finger with one hand, and on the way back from it with the other.
      ranLately(history, true, 60, 3);
      ranLately(history, false, 60, 4);
      assertEquals("what is shown before a round is a run", "WWWW", askedFor(practice, cfg, history, 4));
      practice.start();
      assertEquals("WWtWWtWWt", askedFor(practice, cfg, history, 9));
      practice.start();
      assertEquals("and each round begins with whole ones", "WWt", askedFor(practice, cfg, history, 3));
      // Once they are even there is nothing to work on, wherever the longest gap is.
      ranLately(history, true, 85, 3);
      ranLately(history, false, 85, 4);
      practice.start();
      assertEquals("WWWWWWWWW", askedFor(practice, cfg, history, 9));
      // Nor does it help runs that hang somewhere else.
      ranLately(history, true, 60, 1);
      ranLately(history, false, 60, 6);
      practice.start();
      assertEquals("WWWWWWWWW", askedFor(practice, cfg, history, 9));
    }
  }

  @Test public void theTurnAloneCountsInTheRoundAndNowhereElse() {
    for (boolean right : new boolean[] {true, false}) {
      Settings cfg = new Settings(StatsStore.RUNS, right ? 1 : 2, 20, 50, false, true);
      List<Rep> history = new ArrayList<>();
      ranLately(history, right, 60, 4);
      // The next right answer would be the day's goal, and any time under a second and a half the best on its key.
      Settings goal = new Settings(StatsStore.RUNS, right ? 1 : 2, 20, history.size() + 1, false, true);
      List<Rep> before = new ArrayList<>(history);
      RoundTally tally = new RoundTally();
      PracticeRound practice = new PracticeRound(tally, new Random(5));
      practice.start();
      assertEquals("WWt", askedFor(practice, cfg, history, 3));
      practice.curNote = right ? "E" : "A";
      int[] keys = right ? new int[] {2, 3, 4, 3, 2} : new int[] {5, 4, 3, 4, 5};
      InputOutcome slip = sweep(practice, goal, history, new int[] {keys[0], keys[2]}, new long[] {1_800L, 2_000L});
      assertFalse(slip.scored.ok);
      assertEquals(FeedbackKind.WRONG_RUN, slip.scored.feedback);
      assertNull(slip.scored.recorded);
      InputOutcome end = sweep(practice, goal, history, keys, new long[] {3_600L, 3_800L, 4_000L, 4_200L, 4_400L});
      assertTrue(end.scored.ok);
      assertNull("not saved", end.scored.recorded);
      assertEquals("neither as a slip nor as a run", before, history);
      assertEquals(FeedbackKind.RUN_EVEN, end.scored.feedback);
      assertEquals(PracticeRound.AWARD_NONE, end.scored.award);
      assertTrue(end.logLine, end.logLine.contains(", only the turn, 800 ms, evenness 100, steps of [200, 200, 200, 200] ms"));
      assertEquals(1, tally.done);
      assertEquals(1, tally.misses);
      assertTrue("the round's own figures are of whole runs", tally.runMs.isEmpty() && tally.even.isEmpty());
      // A whole one is saved as ever.
      practice.nextPrompt(cfg, history, 6_000L, WALL);
      assertEquals(RunJudge.Way.WHOLE, practice.run.getWay());
      practice.curNote = right ? "C" : "G";
      end = sweep(practice, cfg, history, right ? new int[] {0, 1, 2, 3, 4, 3, 2, 1, 0} : new int[] {4, 3, 2, 1, 0, 1, 2, 3, 4},
          new long[] {7000, 7200, 7400, 7600, 7800, 8000, 8200, 8400, 8600});
      assertEquals(before.size() + 1, history.size());
      assertEquals(1600, end.scored.recorded.runMs);
      assertEquals(1, tally.runMs.size());
    }
  }

  @Test public void aSlowFirstNoteStillCountsWhenTheRunWasStartedAfresh() {
    List<Rep> history = new ArrayList<>();
    Settings cfg = runs();
    PracticeRound practice = new PracticeRound(new RoundTally(), new Random(5));
    practice.start();
    practice.nextPrompt(cfg, history, 1_000L);
    practice.curNote = "C";
    practice.curRight = true;
    practice.curFinger = 1;
    // A slip on the way up, then straight back to C: that is a start like any other.
    sweep(practice, cfg, history, new int[] {0, 1, 3}, new long[] {2000, 2200, 2400});
    InputOutcome end = sweep(practice, cfg, history, new int[] {0, 1, 2, 3, 4, 3, 2, 1, 0}, new long[] {3000, 4000, 4200, 4400, 4600, 4800, 5000, 5200, 5400});
    assertEquals(2400, end.scored.press.runMs);
    assertEquals(0, end.scored.press.slowGap);
    assertTrue(end.scored.press.even < 20);
  }

  @Test public void heldPressTurnedDownByFingerCheckReopensPromptUntilTurnDownLimit() {
    RoundTally tally = new RoundTally();
    PracticeRound practice = new PracticeRound(tally, new Random(6));
    List<Rep> history = new ArrayList<>();
    Settings cfg = finger(20, true);

    practice.start();
    practice.nextPrompt(cfg, history, 1_000L);
    practice.curNote = "E";
    practice.curRight = true;
    practice.curFinger = 3;

    // 1) Right key played with the wrong hand -> held, then turned down and prompt reopened.
    FingerCheckPlan plan1 = practice.prepareFingerCheck(cfg, 64);
    assertTrue(plan1.checked && plan1.wait && plan1.number > 0);
    InputOutcome held1 = practice.onInput(cfg, history, "E", -1, false, 1037, 64, 1_400L, 1_400L, WALL);
    practice.holdNumber = 0;
    assertEquals(OutcomeKind.HELD, held1.kind);
    assertTrue(practice.awaiting && practice.hasHeld());
    assertTrue(held1.flash && held1.flashOk && held1.flashStep);
    assertEquals(0, tally.done);
    assertTrue(history.isEmpty());

    FingerJudge.Verdict wrongHand = new FingerJudge.Verdict(false, 2, 10f, 1f);
    FingerResult res1 = practice.onFingerVerdict(cfg, history, wrongHand, plan1.checkHand, plan1.askedRight,
        plan1.askedFinger, plan1.number, 1_750L, WALL + 350);
    assertTrue(res1.again);
    assertEquals(PracticeRound.WRONG_HAND, res1.fault);
    assertNotNull(res1.scored);
    assertFalse(res1.scored.ok);
    assertEquals(FeedbackKind.AGAIN_HAND, res1.scored.feedback);
    assertFalse(practice.awaiting);
    assertFalse(practice.hasHeld());
    assertEquals(1, tally.misses);
    assertEquals(1, tally.againHand);
    assertEquals(1, practice.turnedDown);
    assertEquals(1, history.size());
    assertFalse(history.get(0).correct);

    // 2) & 3) Two more turn-downs for plain wrong finger reach TURN_DOWN_MAX.
    FingerJudge.Verdict wrongFinger = new FingerJudge.Verdict(true, 2, 10f, 1f);
    for (int n = 2; n <= PracticeRound.TURN_DOWN_MAX; n++) {
      FingerCheckPlan plan = practice.prepareFingerCheck(cfg, 64);
      assertTrue(plan.wait);
      assertEquals(OutcomeKind.HELD, practice.onInput(cfg, history, "E", -1, false, 1037, 64,
          1_800L + n * 500L, 1_800L + n * 500L, WALL + n * 500L).kind);
      practice.holdNumber = 0;
      FingerResult res = practice.onFingerVerdict(cfg, history, wrongFinger, plan.checkHand, plan.askedRight,
          plan.askedFinger, plan.number, 2_150L + n * 500L, WALL + n * 500L + 350L);
      assertTrue(res.again);
      assertEquals(PracticeRound.WRONG_FINGER, res.fault);
      assertEquals(FeedbackKind.AGAIN_FINGER, res.scored.feedback);
      assertFalse(practice.awaiting);
    }
    assertEquals(PracticeRound.TURN_DOWN_MAX, practice.turnedDown);
    assertEquals(2, tally.againFinger);

    // 4) Fourth right key is NOT held: accepted immediately whatever the finger check later says.
    FingerCheckPlan plan4 = practice.prepareFingerCheck(cfg, 64);
    assertFalse(plan4.wait);
    assertEquals(0, plan4.number);
    assertNotNull(plan4.logLine);
    InputOutcome accepted = practice.onInput(cfg, history, "E", -1, false, 1037, 64, 4_000L, 4_000L, WALL + 3000);
    practice.holdNumber = 0;
    assertEquals(OutcomeKind.SCORED, accepted.kind);
    assertTrue(accepted.scored.ok);
    assertEquals(1, tally.done);
    // Late verdict for an unheld press returns no scored result and again = false.
    FingerResult late = practice.onFingerVerdict(cfg, history, wrongFinger, plan4.checkHand, plan4.askedRight,
        plan4.askedFinger, plan4.number, 4_350L, WALL + 3350);
    assertNull(late.scored);
    assertFalse(late.again);

    // Next prompt: confirmed held key gets heldConfirmedStrike and subtracts the hold wait from nextDelayMs.
    practice.nextPrompt(cfg, history, 5_000L);
    practice.curNote = "G";
    practice.curRight = true;
    practice.curFinger = 4;
    FingerCheckPlan plan5 = practice.prepareFingerCheck(cfg, 67);
    practice.onInput(cfg, history, "G", -1, false, 1039, 67, 5_400L, 5_400L, WALL + 4000);
    practice.holdNumber = 0;
    FingerJudge.Verdict good = new FingerJudge.Verdict(true, 4, 10f, 1f);
    FingerResult confirmed = practice.onFingerVerdict(cfg, history, good, plan5.checkHand, plan5.askedRight,
        plan5.askedFinger, plan5.number, 5_750L, WALL + 4350);
    assertFalse(confirmed.again);
    assertTrue(confirmed.scored.ok);
    assertTrue(confirmed.scored.heldConfirmedStrike);
    assertEquals(110L, confirmed.scored.nextDelayMs); // 460 - (5750 - 5400)

    // Timed-out held key is scored as played.
    practice.nextPrompt(cfg, history, 6_000L);
    practice.curNote = "C";
    practice.curRight = true;
    practice.curFinger = 1;
    practice.prepareFingerCheck(cfg, 60);
    practice.onInput(cfg, history, "C", -1, false, 1035, 60, 6_300L, 6_300L, WALL + 5000);
    practice.holdNumber = 0;
    Scored timedOut = practice.onHoldTimedOut(cfg, history, 7_100L, WALL + 5800);
    assertNotNull(timedOut);
    assertTrue(timedOut.ok);
    assertEquals(0L, timedOut.nextDelayMs);
    assertFalse(practice.hasHeld());

    // Held key flushed on stop stands as played.
    practice.nextPrompt(cfg, history, 7_500L);
    practice.curNote = "D";
    practice.curRight = true;
    practice.curFinger = 2;
    practice.prepareFingerCheck(cfg, 62);
    practice.onInput(cfg, history, "D", -1, false, 1036, 62, 7_800L, 7_800L, WALL + 6500);
    practice.holdNumber = 0;
    Scored flushed = practice.flushHeld(cfg, history, 7_900L, WALL + 6600);
    practice.stop();
    assertNotNull(flushed);
    assertTrue(flushed.ok);
    assertFalse(practice.running);
    assertFalse(practice.hasHeld());
    assertEquals(4, tally.done);
  }

  @Test public void promptChoiceAvoidsRepeatsAndReportsAwards() {
    RoundTally tally = new RoundTally();
    PracticeRound practice = new PracticeRound(tally, new Random(7));
    List<Rep> history = new ArrayList<>();

    // Black keys without weakSpots never repeats the same physical black key (including enharmonic spellings).
    Settings black = new Settings(StatsStore.BLACK, 0, 20, 50, false, true);
    practice.initForMode(StatsStore.BLACK, 0);
    practice.start();
    int prevSemi = StatsStore.noteSemitone(practice.curNote);
    for (int i = 0; i < 40; i++) {
      PracticeRound.PromptChosen chosen = practice.nextPrompt(black, history, i * 1000L);
      assertTrue(StatsStore.isBlackNote(chosen.note));
      int semi = StatsStore.noteSemitone(chosen.note);
      assertTrue("repeated physical black key " + chosen.note, semi != prevSemi);
      prevSemi = semi;
    }

    // Daily goal award and momentum-full award both produce diagnostic log lines.
    Settings goalCfg = letters(20, 1);
    practice.onModeChanged(StatsStore.LETTERS);
    practice.start();
    PracticeRound.PromptChosen adaptive = practice.nextPrompt(
        new Settings(StatsStore.LETTERS, 0, 20, 1, true, true), history, 1_000L);
    assertNotNull(adaptive.logLine);
    assertTrue(adaptive.logLine, adaptive.logLine.startsWith("prompt chosen: "));

    practice.curNote = "F";
    InputOutcome goal = practice.onInput(goalCfg, history, "F", -1, false, 1038, 65, 1_400L, 1_400L, WALL);
    assertEquals(FeedbackKind.GOAL, goal.scored.feedback);
    assertEquals(PracticeRound.AWARD_DAILY_GOAL, goal.scored.award);
    assertTrue(goal.scored.celebrate);
    assertEquals("award daily goal after prompt 1 of the round: F in 400 ms, chime played", goal.scored.awardLogLine(true));

    // Filling momentum to MOMENTUM_MAX without another award triggers AWARD_MOMENTUM (no confetti).
    Settings momentumCfg = letters(20, 50);
    tally.momentum = Progress.MOMENTUM_MAX - 1;
    practice.nextPrompt(momentumCfg, history, 2_000L);
    practice.curNote = "A";
    InputOutcome full = practice.onInput(momentumCfg, history, "A", -1, false, 1040, 69, 2_300L, 2_300L, WALL + 1000);
    assertEquals(PracticeRound.AWARD_MOMENTUM, full.scored.award);
    assertFalse(full.scored.celebrate);
    assertEquals("award momentum full after prompt 2 of the round: A in 300 ms, sound off", full.scored.awardLogLine(false));
  }

  @Test public void aBassNoteIsTheLeftHandsAndOneKeyFromG2ToMiddleCOrFromLowC() {
    RoundTally tally = new RoundTally();
    PracticeRound practice = new PracticeRound(tally, new Random(9));
    List<Rep> history = new ArrayList<>();
    // Right hand only is chosen for the other drills: the bass staff is still the left hand's.
    Settings cfg = new Settings(StatsStore.STAFF, 1, 20, 50, false, true, false, false, true, false);
    assertEquals(StatsStore.STAFF_BASS, cfg.historyMode());
    assertFalse("pairs and bass are different rounds", new Settings(StatsStore.STAFF, 0, 20, 50, false, true, false, true, true, false).staffPairs());
    assertEquals("bass is a round of Staff notes only", StatsStore.FINGER, new Settings(StatsStore.FINGER, 0, 20, 50, false, true, false, false, true, false).historyMode());

    practice.start();
    java.util.Set<Integer> seen = new java.util.TreeSet<>();
    for (int i = 0; i < 300; i++) {
      int before = practice.curMidi;
      PracticeRound.PromptChosen chosen = practice.nextPrompt(cfg, history, 1_000L);
      assertFalse(chosen.right);
      assertTrue(practice.curBass);
      assertTrue("G2 to C4 only: " + practice.curMidi, practice.curMidi >= 43 && practice.curMidi <= 60 && Staff.isWhite(practice.curMidi));
      assertEquals(practice.curNote, Staff.letter(practice.curMidi));
      assertTrue("never the same place twice running", practice.curMidi != before);
      seen.add(practice.curMidi);
    }
    assertEquals("all eleven white keys come up", 11, seen.size());

    Settings weak = new Settings(StatsStore.STAFF, 1, 20, 50, true, true, false, false, true, true);
    seen.clear();
    for (int i = 0; i < 400; i++) {
      PracticeRound.PromptChosen chosen = practice.nextPrompt(weak, history, 1_000L);
      assertFalse("the weak-spot picker keeps to the left hand too", chosen.right);
      assertTrue("C2 to C4 when reaching down: " + practice.curMidi, practice.curMidi >= 36 && practice.curMidi <= 60);
      seen.add(practice.curMidi);
    }
    assertTrue("the low C is reached", seen.contains(36));

    practice.curNote = "D";
    practice.curMidi = 50;
    practice.curRight = false;
    // D4 for D3: the right letter, the wrong key, and above anything the keys at the piano need to show.
    InputOutcome high = practice.onInput(cfg, history, "D", -1, false, 1036, 62, 70, 2_000L, 2_000L, WALL);
    assertEquals(OutcomeKind.SCORED, high.kind);
    assertTrue(practice.lastOctaveMiss);
    assertEquals(1, practice.octaveMisses);
    Rep miss = history.get(history.size() - 1);
    assertFalse(miss.correct);
    assertEquals(StatsStore.STAFF_BASS, miss.mode());
    assertEquals("bass", miss.clef);
    assertEquals(50, miss.targetMidi);
    assertEquals(62, miss.playedMidi);
    assertFalse(miss.rightHand);

    InputOutcome hit = practice.onInput(cfg, history, "D", -1, false, 1029, 50, 72, 2_600L, 2_600L, WALL + 600);
    assertEquals(OutcomeKind.SCORED, hit.kind);
    Rep right = history.get(history.size() - 1);
    assertTrue(right.correct);
    assertEquals(StatsStore.STAFF_BASS, right.mode());
    assertEquals("bass", right.clef);
    assertEquals(50, right.playedMidi);
    Rep back = StatsStore.parseLine(StatsStore.toLine(right, new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)));
    assertEquals(StatsStore.STAFF_BASS, back.mode());
    assertEquals("bass", back.clef);
  }

  @Test public void aNoteOnTheStaffIsOneKeyAndTheSameLetterAnOctaveOutIsAnOctaveMiss() {
    RoundTally tally = new RoundTally();
    PracticeRound practice = new PracticeRound(tally, new Random(5));
    List<Rep> history = new ArrayList<>();
    // Left hand only is chosen for the other drills: the treble staff is still the right hand's.
    Settings cfg = new Settings(StatsStore.STAFF, 2, 20, 50, false, true, false);
    assertTrue("no finger is asked for unless the numbers are switched on", cfg.noFinger());
    assertFalse(new Settings(StatsStore.STAFF, 0, 20, 50, false, true, true).noFinger());

    practice.start();
    for (int i = 0; i < 200; i++) {
      int before = practice.curMidi;
      PracticeRound.PromptChosen chosen = practice.nextPrompt(cfg, history, 1_000L);
      assertTrue(chosen.right);
      assertTrue("C4 to A5 only: " + practice.curMidi, practice.curMidi >= 60 && practice.curMidi <= 81 && Staff.isWhite(practice.curMidi));
      assertEquals("the letter kept is the letter of the key", practice.curNote, Staff.letter(practice.curMidi));
      assertTrue("never the same place twice running", practice.curMidi != before);
    }

    practice.curNote = "E";
    practice.curMidi = 76;
    // E4 for E5: the right letter, the wrong key.
    InputOutcome low = practice.onInput(cfg, history, "E", -1, false, 1037, 64, 2_000L, 2_000L, WALL);
    assertEquals(OutcomeKind.SCORED, low.kind);
    assertFalse(low.flashOk);
    assertTrue(practice.lastOctaveMiss);
    assertEquals(1, practice.octaveMisses);
    assertFalse("it is saved as a miss", history.get(history.size() - 1).correct);
    assertEquals(StatsStore.STAFF, history.get(history.size() - 1).mode());

    // A different letter is a plain miss, not an octave miss.
    InputOutcome other = practice.onInput(cfg, history, "G", -1, false, 1046, 79, 2_600L, 2_600L, WALL + 600);
    assertFalse(other.flashOk);
    assertFalse(practice.lastOctaveMiss);
    assertEquals(1, practice.octaveMisses);

    InputOutcome right = practice.onInput(cfg, history, "E", -1, false, 1044, 76, 3_400L, 3_400L, WALL + 1400);
    assertTrue(right.flashOk);
    assertFalse(practice.lastOctaveMiss);
    Rep saved = history.get(history.size() - 1);
    assertTrue(saved.correct);
    assertEquals("the third try at the prompt", 3, saved.attempt);
    assertEquals(0, saved.finger);

    // The finger check is told the key was right only for the very key, so that a wrong octave is never held for it.
    practice.nextPrompt(cfg, history, 4_000L);
    practice.curNote = "C";
    practice.curMidi = 60;
    assertFalse(practice.prepareFingerCheck(cfg, 72).rightKey);
    assertTrue(practice.prepareFingerCheck(cfg, 60).rightKey);

    // The screen's keys run C4 to B5, and stand for those keys.
    practice.nextPrompt(cfg, history, 5_000L);
    practice.curNote = "A";
    practice.curMidi = 81;
    assertFalse(practice.onInput(cfg, history, "A", 5, true, 5, -1, 5_500L, 5_500L, WALL + 3000).flashOk);
    assertTrue(practice.lastOctaveMiss);
    assertTrue(practice.onInput(cfg, history, "A", 12, true, 12, -1, 6_200L, 6_200L, WALL + 3700).flashOk);

    // "I played it" names no key, so it cannot be in the wrong octave.
    practice.nextPrompt(cfg, history, 7_000L);
    practice.curNote = "D";
    practice.curMidi = 74;
    assertTrue(practice.onInput(cfg, history, "D", -1, false, -1, -1, 7_900L, 7_900L, WALL + 5000).flashOk);
    assertFalse(practice.lastOctaveMiss);
  }

  @Test public void existingDrillsRecordExactKeysAndVelocityFromMidi() {
    PracticeRound practice = new PracticeRound(new RoundTally(), new Random(1));
    List<Rep> history = new ArrayList<>();

    // Finger + key via MIDI: records playedMidi and velocity, leaves targetMidi and clef empty.
    Settings fingerCfg = finger(20, true);
    practice.start();
    practice.curRight = true; practice.curFinger = 3; practice.curNote = "E"; practice.curMidi = -1; practice.startMs = 1_000L;
    practice.onInput(fingerCfg, history, "E", -1, false, 1037, 64, 93, 1_600L, 1_600L, WALL);
    Rep fingerRep = history.get(history.size() - 1);
    assertEquals(-1, fingerRep.targetMidi);
    assertEquals(64, fingerRep.playedMidi);
    assertEquals(93, fingerRep.velocity);
    assertEquals("", fingerRep.clef);

    // Held for finger check: playedMidi and velocity survive until the verdict arrives.
    practice.nextPrompt(fingerCfg, history, 2_000L);
    practice.curRight = true; practice.curFinger = 2; practice.curNote = "D"; practice.curMidi = -1;
    FingerCheckPlan plan = practice.prepareFingerCheck(fingerCfg, 62);
    InputOutcome held = practice.onInput(fingerCfg, history, "D", -1, false, 1036, 62, 77, 2_500L, 2_500L, WALL + 1000);
    practice.holdNumber = 0;
    assertEquals(OutcomeKind.HELD, held.kind);
    practice.onFingerVerdict(fingerCfg, history, new FingerJudge.Verdict(true, 2, 10f, 1f),
        plan.checkHand, plan.askedRight, plan.askedFinger, plan.number, 2_800L, WALL + 1300);
    Rep heldRep = history.get(history.size() - 1);
    assertEquals(62, heldRep.playedMidi);
    assertEquals(77, heldRep.velocity);

    // On-screen tap in a non-staff drill leaves playedMidi and velocity empty.
    practice.nextPrompt(fingerCfg, history, 3_000L);
    practice.curRight = true; practice.curFinger = 1; practice.curNote = "C"; practice.curMidi = -1;
    practice.onInput(fingerCfg, history, "C", 0, true, 0, -1, 0, 3_500L, 3_500L, WALL + 2000);
    Rep screenRep = history.get(history.size() - 1);
    assertEquals(-1, screenRep.targetMidi);
    assertEquals(-1, screenRep.playedMidi);
    assertEquals(0, screenRep.velocity);

    // Black keys via MIDI: records exact MIDI key and velocity.
    Settings blackCfg = new Settings(StatsStore.BLACK, 0, 20, 50, false, true);
    practice.stop();
    practice.start();
    practice.nextPrompt(blackCfg, history, 4_000L);
    practice.curRight = true; practice.curFinger = 0; practice.curNote = "F#"; practice.curMidi = -1;
    practice.onInput(blackCfg, history, "F#", -1, false, 2066, 66, 104, 4_700L, 4_700L, WALL + 3000);
    Rep blackRep = history.get(history.size() - 1);
    assertEquals(StatsStore.BLACK, blackRep.mode());
    assertEquals(-1, blackRep.targetMidi);
    assertEquals(66, blackRep.playedMidi);
    assertEquals(104, blackRep.velocity);

    // Staff notes via MIDI: records targetMidi, playedMidi, velocity and treble clef for both octave miss and hit.
    Settings staffCfg = new Settings(StatsStore.STAFF, 0, 20, 50, false, false, false);
    practice.stop();
    practice.start();
    practice.nextPrompt(staffCfg, history, 5_000L);
    practice.curRight = true; practice.curFinger = 0; practice.curNote = "E"; practice.curMidi = 76;
    practice.onInput(staffCfg, history, "E", -1, false, 1037, 64, 81, 5_800L, 5_800L, WALL + 4000);
    Rep staffMiss = history.get(history.size() - 1);
    assertFalse(staffMiss.correct);
    assertEquals(76, staffMiss.targetMidi);
    assertEquals(64, staffMiss.playedMidi);
    assertEquals(81, staffMiss.velocity);
    assertEquals("treble", staffMiss.clef);

    practice.onInput(staffCfg, history, "E", -1, false, 1044, 76, 88, 6_400L, 6_400L, WALL + 4600);
    Rep staffHit = history.get(history.size() - 1);
    assertTrue(staffHit.correct);
    assertEquals(76, staffHit.targetMidi);
    assertEquals(76, staffHit.playedMidi);
    assertEquals(88, staffHit.velocity);
    assertEquals("treble", staffHit.clef);

    // Staff notes on the phone's two-octave keyboard records exact target and played MIDI with empty velocity.
    practice.nextPrompt(staffCfg, history, 7_000L);
    practice.curNote = "A"; practice.curMidi = 81;
    practice.onInput(staffCfg, history, "A", 12, true, 12, -1, 0, 7_600L, 7_600L, WALL + 5600);
    Rep staffScreen = history.get(history.size() - 1);
    assertTrue(staffScreen.correct);
    assertEquals(81, staffScreen.targetMidi);
    assertEquals(81, staffScreen.playedMidi);
    assertEquals(0, staffScreen.velocity);
    assertEquals("treble", staffScreen.clef);
  }

  @Test public void adaptiveRoundRespectsCrossSessionWallClockDecayAndResetsOnAnswer() {
    long day = PromptPicker.DAY_MS;
    long now = WALL + 15 * day;
    List<Rep> history = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      history.add(new Rep(now - 14 * day + i * 1000L, StatsStore.LETTERS, true, 0, "F", 1100, true, -1, -1, -1, true));
    }
    for (String k : new String[]{"C", "D", "E", "G", "A", "B"}) {
      for (int i = 0; i < 3; i++) {
        history.add(new Rep(now - 60_000L + i * 1000L, StatsStore.LETTERS, true, 0, k, 1100, true, -1, -1, -1, true));
      }
    }
    RoundTally tally = new RoundTally();
    PracticeRound practice = new PracticeRound(tally, new Random(19));
    Settings cfg = new Settings(StatsStore.LETTERS, 1, 20, 50, true, true);
    practice.start();
    PracticeRound.PromptChosen chosen = practice.nextPrompt(cfg, history, 1_000L, now);
    assertNotNull(chosen.logLine);
    assertTrue("stale F has positive retention decay in live picker",
        practice.picker.retentionDecay(true, 0, PracticeRound.idxOf("F")) > 0.25);

    // Answering F in the live round immediately updates the picker's wall-clock timestamp for F.
    practice.curRight = true;
    practice.curNote = "F";
    practice.onInput(cfg, history, "F", 3, true, 3, -1, 0, 1_900L, 1_900L, now);
    assertEquals(0.0, practice.picker.retentionDecay(true, 0, PracticeRound.idxOf("F")), 1e-9);
  }
}
