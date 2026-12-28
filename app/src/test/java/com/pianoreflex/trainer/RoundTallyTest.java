package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.res.Resources;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class RoundTallyTest {
  private final Resources res = RuntimeEnvironment.getApplication().getResources();

  @Test public void theFiguresOfARoundAreWorkedOutFromItsAnswers() {
    RoundTally round = new RoundTally();
    // C twice at 800 and 1000 ms, G once at 700 ms after one wrong key, E once at 900 ms.
    round.answered(0, 800, -1, -1, 0);
    round.answered(0, 1000, -1, -1, 0);
    round.missed(4);
    round.answered(4, 700, -1, -1, 0);
    round.answered(2, 900, -1, -1, 0);
    assertEquals(4, round.done);
    assertEquals(1, round.misses);
    assertEquals(850, round.average());
    assertEquals(80, round.accuracy());
    assertEquals(900, round.keyAverage(0));
    // A wrong key counts as half a second lost on its key: G, the quickest to play, went worst.
    assertEquals(1200, round.keyScore(4));
    assertEquals(4, round.slowest());
    assertEquals(0, round.fastest()); // C and E both average 900 ms: the first found stands.
    assertEquals("round ended, 4 right, 1 wrong, average 850 ms", round.endedLine());
  }

  @Test public void bothHandsAndRunsKeepWhatTheyMeasure() {
    RoundTally round = new RoundTally();
    round.answered(0, 900, 40, -1, 0);
    round.answered(1, 2000, -1, 2400, 88);
    assertEquals(java.util.Arrays.asList(40), round.gaps);
    assertEquals(java.util.Arrays.asList(88), round.even);
    assertEquals(java.util.Arrays.asList(2400), round.runMs);
  }

  @Test public void aNewRoundStartsFromNothingButKeepsItsMomentum() {
    RoundTally round = new RoundTally();
    round.answered(3, 600, 30, -1, 0);
    round.missed(3);
    round.againFinger = 2;
    round.wrongHand = 1;
    round.levelUps.add("F");
    round.momentum = 5;
    round.reset();
    assertEquals(0, round.done + round.misses + round.againFinger + round.wrongHand + round.keyCount[3] + round.keyMiss[3] + round.keySum[3]);
    assertEquals(0L, round.sum);
    assertTrue(round.levelUps.isEmpty() && round.gaps.isEmpty());
    assertEquals(-1, round.slowest());
    assertEquals(5, round.momentum);
  }

  @Test public void theLogLineSaysWhichWrongOnesWereTheRightKey() {
    RoundTally round = new RoundTally();
    assertEquals("round ended, 0 right, 0 wrong", round.endedLine());
    round.answered(0, 500, -1, -1, 0);
    round.missed(0);
    round.againHand = 1;
    round.wrongFinger = 1;
    assertEquals("round ended, 1 right, 1 wrong, average 500 ms, 1 of the wrong ones the right key with the other hand, 1 of the right ones with another finger",
        round.endedLine());
  }

  @Test public void theCardAtTheKeysSaysHowTheRoundWent() {
    RoundTally round = new RoundTally();
    for (int i = 0; i < 9; i++) round.answered(i % 3, 900, -1, -1, 0);
    // Nothing missed and no key behind the rest, against a last round of 1.10 s.
    String[] clean = round.recap(res, 1100, false, false, false);
    assertEquals(res.getString(R.string.guide_card_summary, Ui.seconds(900)), clean[0]);
    assertEquals(res.getString(R.string.card_recap_faster, Ui.seconds(200)) + " · " + res.getString(R.string.card_recap_right, 100)
        + "\n" + res.getString(R.string.card_recap_clean), clean[1]);
    // One wrong key on E: that is the key to watch, and the round is no longer clean.
    round.missed(2);
    String[] watched = round.recap(res, 900, false, false, false);
    assertEquals(res.getString(R.string.card_recap_level) + " · " + res.getString(R.string.card_recap_right, 90)
        + "\n" + res.getString(R.string.card_recap_watch, "E"), watched[1]);
    // A first round has nothing to compare with, and says how many were played. Runs never name a key.
    String[] first = round.recap(res, 0, true, false, false);
    assertEquals(res.getQuantityString(R.plurals.card_recap_runs, 9, 9) + " · " + res.getString(R.string.card_recap_right, 90)
        + "\n" + res.getString(R.string.card_recap_again), first[1]);
    // A sprint leads with how many were answered, and says when that is more than ever.
    String[] sprint = round.recap(res, 900, false, true, true);
    assertEquals(res.getString(R.string.sprint_summary_headline, 9), sprint[0]);
    assertTrue(sprint[1], sprint[1].startsWith(res.getString(R.string.sprint_new_best) + " · "));
  }

  @Test public void blackKeysRoundTallyTracksAllTenSpellingsAndNamesWeakestInRecap() {
    RoundTally round = new RoundTally();
    round.answered(0, 700, -1, -1, 0); // C#
    round.answered(4, 800, -1, -1, 0); // F#
    round.missed(9);                   // Bb
    round.answered(9, 1500, -1, -1, 0);
    assertEquals(0, round.fastest());
    assertEquals(9, round.slowest());
    String[] recap = round.recap(res, 1000, false, false, false, StatsStore.BLACK_DISPLAY);
    assertTrue(recap[1], recap[1].contains("Watch B\u266D"));
  }

  @Test public void runsRecapLeadsWithEvenTimingAndNamesRecurringFingerPause() {
    RoundTally uneven = new RoundTally();
    for (int i = 0; i < 5; i++) {
      uneven.answered(i % 7, 1400, -1, 1350, 50);
      uneven.recordRunGap(4); // fingers 5 -> 4
    }
    String[] pauseRecap = uneven.recap(res, 1600, true, false, false);
    assertEquals("50% even timing", pauseRecap[0]);
    assertTrue(pauseRecap[1], pauseRecap[1].contains("100% right") && pauseRecap[1].contains("Pause on 5\u21924"));

    RoundTally scattered = new RoundTally();
    for (int i = 0; i < 6; i++) {
      scattered.answered(i % 7, 1400, -1, 1350, 62);
      scattered.recordRunGap(i);
    }
    String[] slowerRecap = scattered.recap(res, 1600, true, false, false);
    assertEquals("62% even timing", slowerRecap[0]);
    assertTrue(slowerRecap[1], slowerRecap[1].contains("Try slower & steadier"));

    RoundTally steady = new RoundTally();
    for (int i = 0; i < 5; i++) {
      steady.answered(i % 7, 1400, -1, 1900, 86);
      steady.recordRunGap(4);
    }
    String[] smoothRecap = steady.recap(res, 1600, true, false, false);
    assertEquals("86% even timing", smoothRecap[0]);
    assertTrue(smoothRecap[1], smoothRecap[1].contains("Smooth, even pace!"));
  }
}
