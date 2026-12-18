package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.Test;

public class MixedReviewTest {
  private static final long BASE_NOW = 1_797_000_000_000L;
  private static final long DAY = PromptPicker.DAY_MS;

  private static Rep rep(int mode, long ts, boolean right, int finger, String note, int ms, boolean correct) {
    String clef = mode == StatsStore.STAFF ? "treble" : mode == StatsStore.STAFF_BASS ? "bass" : "";
    int targetMidi = mode == StatsStore.STAFF ? 60 + Math.max(0, StatsStore.noteSemitone(note))
        : mode == StatsStore.STAFF_BASS ? 48 + Math.max(0, StatsStore.noteSemitone(note)) : -1;
    return new Rep(ts, mode, right, finger, note, ms, correct, -1, -1, -1, true, note, 1,
        targetMidi, targetMidi, 90, clef, 0, Rep.NO_TIMING, Float.NaN, Float.NaN, Rep.NO_TIMING);
  }

  private static PracticeRound.Settings mixedSettings(boolean weakSpots, boolean staffFingers, int roundLength) {
    return new PracticeRound.Settings(
        StatsStore.LETTERS, 0, roundLength, 50, weakSpots, true, staffFingers, false, false, false, true);
  }

  @Test public void eligibleDrillsRequiresAtLeastTwoLearnedSinglePromptDrills() {
    List<Rep> history = new ArrayList<>();
    assertFalse("empty history is not eligible", MixedReview.available(history));
    assertTrue(MixedReview.eligibleDrills(history).isEmpty());

    // Non-single-prompt drills (Both, Runs, Hold, Staff pairs, Rhythm, Melody, Scale) do not unlock Mixed review.
    history.add(rep(StatsStore.BOTH, BASE_NOW, true, 2, "C", 600, true));
    history.add(rep(StatsStore.RUNS, BASE_NOW, true, 1, "C", 1800, true));
    history.add(rep(StatsStore.HOLD, BASE_NOW, true, 2, "D", 700, true));
    history.add(rep(StatsStore.STAFF_PAIR, BASE_NOW, true, 1, "C", 900, true));
    history.add(rep(StatsStore.RHYTHM, BASE_NOW, true, 0, "C", 50, true));
    history.add(rep(StatsStore.MELODY, BASE_NOW, true, 1, "C", 40, true));
    history.add(rep(StatsStore.SCALE, BASE_NOW, true, 1, "C", 300, true));
    assertFalse("non-eligible modes alone do not unlock Mixed review", MixedReview.available(history));

    // One eligible drill is still not enough.
    history.add(rep(StatsStore.LETTERS, BASE_NOW, true, 0, "C", 500, true));
    assertEquals(Collections.singletonList(StatsStore.LETTERS), MixedReview.eligibleDrills(history));
    assertFalse("one eligible drill is not enough", MixedReview.available(history));

    // Adding a second eligible drill unlocks Mixed review.
    history.add(rep(StatsStore.STAFF_BASS, BASE_NOW, false, 0, "F", 900, true));
    assertEquals(Arrays.asList(StatsStore.LETTERS, StatsStore.STAFF_BASS), MixedReview.eligibleDrills(history));
    assertTrue("two eligible drills unlock Mixed review", MixedReview.available(history));

    // Adding all five returns them in canonical order.
    history.add(rep(StatsStore.FINGER, BASE_NOW, true, 3, "E", 700, true));
    history.add(rep(StatsStore.BLACK, BASE_NOW, true, 0, "F#", 750, true));
    history.add(rep(StatsStore.STAFF, BASE_NOW, true, 0, "G", 850, true));
    assertEquals(
        Arrays.asList(StatsStore.LETTERS, StatsStore.FINGER, StatsStore.BLACK, StatsStore.STAFF, StatsStore.STAFF_BASS),
        MixedReview.eligibleDrills(history));
  }

  @Test public void interleavedSchedulingAvoidsBackToBackDrillAndPhysicalKeyRepeats() {
    List<Rep> history = new ArrayList<>();
    for (String n : StatsStore.WHITE_NOTES) {
      history.add(rep(StatsStore.LETTERS, BASE_NOW, true, 0, n, 600, true));
      history.add(rep(StatsStore.FINGER, BASE_NOW, true, 2, n, 700, true));
      history.add(rep(StatsStore.STAFF, BASE_NOW, true, 0, n, 800, true));
      history.add(rep(StatsStore.STAFF_BASS, BASE_NOW, false, 0, n, 850, true));
    }
    for (String n : StatsStore.BLACK_NOTES) {
      history.add(rep(StatsStore.BLACK, BASE_NOW, true, 0, n, 750, true));
    }

    for (boolean weakSpots : new boolean[]{true, false}) {
      PracticeRound pr = new PracticeRound(new RoundTally(), new Random(42));
      PracticeRound.Settings cfg = mixedSettings(weakSpots, false, 60);
      pr.start();
      int prevMode = -1;
      int prevSemi = -1;
      Map<Integer, Integer> counts = new HashMap<>();
      for (int i = 0; i < 60; i++) {
        PracticeRound.PromptChosen chosen = pr.nextPrompt(cfg, history, 1000L * (i + 1), BASE_NOW + 1000L * i);
        assertTrue("chosen mode is eligible: " + chosen.mode, MixedReview.isEligibleMode(chosen.mode));
        int semi = StatsStore.noteSemitone(chosen.note);
        if (i > 0) {
          assertNotEquals("weakSpots=" + weakSpots + " should not repeat the same drill back-to-back with 5 eligible drills",
              prevMode, chosen.mode);
          assertNotEquals("weakSpots=" + weakSpots + " should not repeat the exact same physical key back-to-back",
              prevSemi, semi);
        }
        counts.merge(chosen.mode, 1, Integer::sum);
        prevMode = chosen.mode;
        prevSemi = semi;
      }
      assertEquals("all 5 eligible drills appear over 60 prompts (weakSpots=" + weakSpots + "): " + counts,
          5, counts.size());
    }
  }

  @Test public void weakAndOverdueDrillIsWeightedHigherThanStrongFreshDrills() {
    List<Rep> history = new ArrayList<>();
    long twoWeeksAgo = BASE_NOW - 14 * DAY;

    // Letters and Black keys: fast, accurate, practised right now.
    for (int i = 0; i < 6; i++) {
      for (String n : StatsStore.WHITE_NOTES) {
        history.add(rep(StatsStore.LETTERS, BASE_NOW - 60_000L + i * 1000L, true, 0, n, 380, true));
        history.add(rep(StatsStore.LETTERS, BASE_NOW - 60_000L + i * 1000L, false, 0, n, 390, true));
      }
      for (String b : StatsStore.BLACK_NOTES) {
        history.add(rep(StatsStore.BLACK, BASE_NOW - 60_000L + i * 1000L, true, 0, b, 420, true));
        history.add(rep(StatsStore.BLACK, BASE_NOW - 60_000L + i * 1000L, false, 0, b, 430, true));
      }
    }
    // Treble staff: slow, missed repeatedly, and overdue by 14 days.
    for (int i = 0; i < 4; i++) {
      for (String n : StatsStore.WHITE_NOTES) {
        history.add(rep(StatsStore.STAFF, twoWeeksAgo + i * 2000L, true, 0, n, 2400, false));
        history.add(rep(StatsStore.STAFF, twoWeeksAgo + i * 2000L + 500L, true, 0, n, 2900, true));
      }
    }

    // Verify drillNeed ranks overdue/weak Treble staff clearly above fresh/strong Letters and Black keys.
    PromptPicker[] pickers = new PromptPicker[StatsStore.ALL_MODES];
    for (int m : Arrays.asList(StatsStore.LETTERS, StatsStore.BLACK, StatsStore.STAFF)) {
      pickers[m] = PromptPicker.from(StatsStore.forMode(history, m), m, BASE_NOW);
    }
    double staffNeed = MixedReview.drillNeed(pickers[StatsStore.STAFF], StatsStore.STAFF, 0, false);
    double lettersNeed = MixedReview.drillNeed(pickers[StatsStore.LETTERS], StatsStore.LETTERS, 0, false);
    double blackNeed = MixedReview.drillNeed(pickers[StatsStore.BLACK], StatsStore.BLACK, 0, false);
    assertTrue("weak/overdue staff need (" + staffNeed + ") > fresh letters (" + lettersNeed + ")",
        staffNeed > lettersNeed + 0.5);
    assertTrue("weak/overdue staff need (" + staffNeed + ") > fresh black (" + blackNeed + ")",
        staffNeed > blackNeed + 0.5);

    // Over 200 draws across the 3 drills, Treble staff should lead significantly while never repeating back-to-back.
    List<Integer> eligible = Arrays.asList(StatsStore.LETTERS, StatsStore.BLACK, StatsStore.STAFF);
    Random rng = new Random(7);
    int last = -1, streak = 0;
    Map<Integer, Integer> picks = new HashMap<>();
    for (int i = 0; i < 200; i++) {
      int m = MixedReview.chooseDrill(eligible, pickers, 0, false, true, last, streak, rng);
      assertNotEquals("no back-to-back drill repeat with 3 drills", last, m);
      streak = (m == last) ? streak + 1 : 1;
      last = m;
      picks.merge(m, 1, Integer::sum);
    }
    int staffCount = picks.getOrDefault(StatsStore.STAFF, 0);
    int lettersCount = picks.getOrDefault(StatsStore.LETTERS, 0);
    int blackCount = picks.getOrDefault(StatsStore.BLACK, 0);
    assertTrue("staff (" + staffCount + ") chosen much more often than letters (" + lettersCount + ") and black (" + blackCount + ")",
        staffCount > lettersCount && staffCount > blackCount && staffCount >= 75);
  }

  @Test public void twoDrillMixedReviewWeightsWeakerDrillWhileCappingStreaks() {
    List<Rep> history = new ArrayList<>();
    long tenDaysAgo = BASE_NOW - 10 * DAY;
    for (int i = 0; i < 5; i++) {
      for (String n : StatsStore.WHITE_NOTES) {
        history.add(rep(StatsStore.LETTERS, BASE_NOW - 30_000L + i * 1000L, true, 0, n, 350, true));
        history.add(rep(StatsStore.LETTERS, BASE_NOW - 30_000L + i * 1000L, false, 0, n, 350, true));
        history.add(rep(StatsStore.STAFF_BASS, tenDaysAgo + i * 2000L, false, 0, n, 2600, false));
        history.add(rep(StatsStore.STAFF_BASS, tenDaysAgo + i * 2000L + 500L, false, 0, n, 2800, true));
      }
    }
    PromptPicker[] pickers = new PromptPicker[StatsStore.ALL_MODES];
    pickers[StatsStore.LETTERS] = PromptPicker.from(StatsStore.forMode(history, StatsStore.LETTERS), StatsStore.LETTERS, BASE_NOW);
    pickers[StatsStore.STAFF_BASS] = PromptPicker.from(StatsStore.forMode(history, StatsStore.STAFF_BASS), StatsStore.STAFF_BASS, BASE_NOW);

    List<Integer> eligible = Arrays.asList(StatsStore.LETTERS, StatsStore.STAFF_BASS);
    Random rng = new Random(13);
    int last = -1, streak = 0, maxStreak = 0, bassCount = 0, lettersCount = 0;
    for (int i = 0; i < 160; i++) {
      int m = MixedReview.chooseDrill(eligible, pickers, 0, false, true, last, streak, rng);
      streak = (m == last) ? streak + 1 : 1;
      maxStreak = Math.max(maxStreak, streak);
      last = m;
      if (m == StatsStore.STAFF_BASS) bassCount++; else lettersCount++;
    }
    assertTrue("weaker overdue drill favoured in 2-drill mix (" + bassCount + " vs " + lettersCount + ")", bassCount > lettersCount);
    assertTrue("streak capped at <= 2 so drills keep interleaving (got " + maxStreak + ")", maxStreak <= 2);
  }

  @Test public void scoringDelegationPreservesPerModeRulesOctaveChecksAndUnderlyingStatsAttribution() {
    List<Rep> history = new ArrayList<>();
    for (String n : StatsStore.WHITE_NOTES) {
      history.add(rep(StatsStore.LETTERS, BASE_NOW - 10_000L, true, 0, n, 700, true));
      history.add(rep(StatsStore.FINGER, BASE_NOW - 10_000L, true, 3, n, 800, true));
      history.add(rep(StatsStore.STAFF, BASE_NOW - 10_000L, true, 0, n, 900, true));
      history.add(rep(StatsStore.STAFF_BASS, BASE_NOW - 10_000L, false, 0, n, 950, true));
    }
    for (String b : StatsStore.BLACK_NOTES) {
      history.add(rep(StatsStore.BLACK, BASE_NOW - 10_000L, true, 0, b, 850, true));
    }
    int initialSize = history.size();

    RoundTally tally = new RoundTally();
    PracticeRound pr = new PracticeRound(tally, new Random(99));
    PracticeRound.Settings cfg = mixedSettings(true, false, 40);
    pr.start();

    boolean sawLetters = false, sawFinger = false, sawBlack = false, sawTreble = false, sawBass = false;
    long t = 10_000L;
    for (int step = 0; step < 30; step++) {
      PracticeRound.PromptChosen chosen = pr.nextPrompt(cfg, history, t, BASE_NOW + t);
      int m = chosen.mode;
      t += 550L;

      if (m == StatsStore.STAFF || m == StatsStore.STAFF_BASS) {
        assertTrue("staff prompt sets exact MIDI pitch", pr.curMidi > 0);
        assertEquals("bass flag matches mode", m == StatsStore.STAFF_BASS, pr.curBass);
        assertEquals("treble is right hand, bass is left hand", m == StatsStore.STAFF, pr.curRight);

        // Wrong octave of the same letter must be rejected as an octave miss and recorded under the true staff mode.
        int wrongOctave = pr.curMidi + (pr.curMidi >= 60 ? -12 : 12);
        PracticeRound.InputOutcome missOut = pr.onInput(cfg, history, pr.curNote, -1, false,
            1000 + (wrongOctave / 12) * 7 + PracticeRound.idxOf(pr.curNote), wrongOctave, 90, t, t, BASE_NOW + t, null);
        assertTrue("staff octave miss detected in Mixed review", pr.lastOctaveMiss);
        assertNotNull(missOut.scored);
        assertFalse(missOut.scored.ok);
        assertEquals(m, missOut.scored.mode);
        assertNotNull(missOut.scored.recorded);
        assertEquals(m, missOut.scored.recorded.mode());
        assertEquals(m == StatsStore.STAFF_BASS ? "bass" : "treble", missOut.scored.recorded.clef);
        assertEquals(pr.curMidi, missOut.scored.recorded.targetMidi);

        // Exact MIDI pitch succeeds and saves under the true staff mode with exact clef/targetMidi.
        t += 400L;
        PracticeRound.FingerCheckPlan plan = pr.prepareFingerCheck(cfg, pr.curMidi);
        assertTrue(plan.rightKey);
        assertEquals(0, plan.askedFinger); // staffFingers is false
        assertTrue("hand is checked on staff prompt", plan.checkHand);
        assertEquals("treble is right hand, bass is left hand", m == StatsStore.STAFF, plan.askedRight);
        pr.holdNumber = 0;
        PracticeRound.InputOutcome okOut = pr.onInput(cfg, history, pr.curNote, -1, false,
            1000 + (pr.curMidi / 12) * 7 + PracticeRound.idxOf(pr.curNote), pr.curMidi, 92, t, t, BASE_NOW + t, null);
        assertNotNull(okOut.scored);
        assertTrue(okOut.scored.ok);
        assertEquals(m, okOut.scored.recorded.mode());
        assertEquals(m == StatsStore.STAFF_BASS ? "bass" : "treble", okOut.scored.recorded.clef);
        if (m == StatsStore.STAFF) sawTreble = true; else sawBass = true;
      } else if (m == StatsStore.BLACK) {
        int semi = StatsStore.noteSemitone(pr.curNote);
        int midi = 60 + semi;
        // Enharmonic spelling of the same physical black key is accepted and saved under StatsStore.BLACK.
        String enharmonic = StatsStore.blackNameForSemitone(semi, !pr.curNote.endsWith("b"));
        PracticeRound.FingerCheckPlan plan = pr.prepareFingerCheck(cfg, midi);
        assertTrue(plan.rightKey);
        assertEquals(0, plan.askedFinger);
        pr.holdNumber = 0;
        PracticeRound.InputOutcome okOut = pr.onInput(cfg, history, enharmonic, -1, false,
            2000 + midi, midi, 85, t, t, BASE_NOW + t, null);
        assertNotNull(okOut.scored);
        assertTrue(okOut.scored.ok);
        assertEquals(StatsStore.BLACK, okOut.scored.recorded.mode());
        assertEquals("", okOut.scored.recorded.clef);
        sawBlack = true;
      } else if (m == StatsStore.FINGER) {
        int midi = 60 + StatsStore.noteSemitone(pr.curNote);
        PracticeRound.FingerCheckPlan plan = pr.prepareFingerCheck(cfg, midi);
        assertTrue(plan.rightKey);
        assertTrue("finger drill checks finger 1..5", plan.askedFinger >= 1 && plan.askedFinger <= 5);
        assertTrue("finger drill waits for verdict when repeatAsAsked is on", plan.wait && plan.number > 0);
        // Exercise the full held-for-finger-check flow in Mixed review: right key + right finger scores under FINGER.
        PracticeRound.InputOutcome heldOut = pr.onInput(cfg, history, pr.curNote, -1, false,
            1000 + (midi / 12) * 7 + PracticeRound.idxOf(pr.curNote), midi, 88, t, t, BASE_NOW + t, null);
        pr.holdNumber = 0;
        assertEquals(PracticeRound.OutcomeKind.HELD, heldOut.kind);
        FingerJudge.Verdict good = new FingerJudge.Verdict(pr.curRight, pr.curFinger, 10f, 1f);
        PracticeRound.FingerResult fr = pr.onFingerVerdict(cfg, history, good, plan.checkHand, plan.askedRight,
            plan.askedFinger, plan.number, t + 100L, BASE_NOW + t + 100L);
        assertNotNull(fr.scored);
        assertTrue(fr.scored.ok);
        assertEquals(StatsStore.FINGER, fr.scored.recorded.mode());
        assertEquals(pr.curFinger, fr.scored.recorded.finger);
        sawFinger = true;
      } else {
        assertEquals(StatsStore.LETTERS, m);
        int midi = 60 + StatsStore.noteSemitone(pr.curNote);
        PracticeRound.FingerCheckPlan plan = pr.prepareFingerCheck(cfg, midi);
        assertTrue(plan.rightKey);
        assertEquals(0, plan.askedFinger);
        pr.holdNumber = 0;
        PracticeRound.InputOutcome okOut = pr.onInput(cfg, history, pr.curNote, -1, false,
            1000 + (midi / 12) * 7 + PracticeRound.idxOf(pr.curNote), midi, 84, t, t, BASE_NOW + t, null);
        assertNotNull(okOut.scored);
        assertTrue(okOut.scored.ok);
        assertEquals(StatsStore.LETTERS, okOut.scored.recorded.mode());
        assertEquals(0, okOut.scored.recorded.finger);
        sawLetters = true;
      }
      t += 500L;
    }

    assertTrue("interleaved all 5 drills: L=" + sawLetters + " F=" + sawFinger + " B=" + sawBlack + " T=" + sawTreble + " Bs=" + sawBass,
        sawLetters && sawFinger && sawBlack && sawTreble && sawBass);
    assertEquals(30, tally.done);
    int modeSum = 0;
    for (int m : MixedReview.ELIGIBLE_MODES) {
      assertTrue("tally recorded answers for mode " + m, tally.modeDone[m] > 0);
      modeSum += tally.modeDone[m];
    }
    assertEquals(30, modeSum);

    // Every newly recorded Rep serializes and parses back under its exact underlying StatsStore mode.
    java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US);
    for (int i = initialSize; i < history.size(); i++) {
      Rep r = history.get(i);
      assertTrue("attributed to underlying eligible mode", MixedReview.isEligibleMode(r.mode()));
      Rep roundTripped = StatsStore.parseLine(StatsStore.toLine(r, fmt));
      assertNotNull(roundTripped);
      assertEquals(r.mode(), roundTripped.mode());
      assertEquals(r.clef, roundTripped.clef);
      assertEquals(r.targetMidi, roundTripped.targetMidi);
    }
  }
}
