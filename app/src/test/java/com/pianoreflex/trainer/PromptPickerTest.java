package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;

public class PromptPickerTest {
  private static final int C = 0, D = 1, G = 4, A = 5;

  /** Every combination of hand, finger and key played {@code times} over at one pace. */
  private static PromptPicker even(int times, int ms) {
    PromptPicker p = new PromptPicker();
    for (int t = 0; t < times; t++)
      for (int h = 0; h < 2; h++) for (int f = 1; f <= 5; f++) for (int n = 0; n < 7; n++) p.answered(h == 1, f, n, true, ms, null);
    return p;
  }

  private static double share(PromptPicker p, boolean right, int finger, int note) {
    return p.share(right, finger, note, true, true, 1, 5);
  }

  @Test public void withNothingToTellThemApartEverythingIsAskedForEquallyOften() {
    PromptPicker fresh = new PromptPicker();
    assertEquals(1 / 70.0, share(fresh, true, 1, C), 1e-9);
    assertEquals(1 / 70.0, share(fresh, false, 4, G), 1e-9);
    // And nearly so for a player who is as quick and as sure on everything, however quick that is: what was
    // asked for longest ago is a little more due than what was asked for last.
    PromptPicker level = even(3, 1200);
    assertTrue(share(level, false, 1, C) > share(level, true, 5, 6));
    assertTrue(share(level, false, 1, C) < 2 / 70.0 && share(level, true, 5, 6) > .5 / 70);
  }

  @Test public void whatIsSlowOrMissedIsAskedForMoreAndWhatIsSureLessButNeverNotAtAll() {
    PromptPicker p = even(4, 2000);
    // The left ring finger on G is hunted for and missed, time after time.
    for (int i = 0; i < 6; i++) p.answered(false, 4, G, i % 2 == 0, 4500, null);
    double weak = share(p, false, 4, G), sure = share(p, true, 3, C);
    assertTrue("a weak one is asked for several times as often: " + weak * 70, weak > 4 / 70.0);
    assertTrue(sure < 1 / 70.0);
    // A share of the prompts is dealt evenly, so what is sure is still asked for now and then.
    assertTrue(sure >= .15 / 70);
    // Its key and its finger are under some suspicion with it: G with another finger, and that finger on another key.
    assertTrue(share(p, false, 2, G) > sure);
    assertTrue(share(p, false, 4, D) > sure);
    assertTrue(weak > share(p, false, 4, D));
  }

  @Test public void slowIsMeasuredAgainstThePlayersOwnPaceLately() {
    // Three seconds for one key is slow for a player at two seconds, and quick for one at four.
    PromptPicker quick = even(3, 2000), unhurried = even(3, 4000);
    for (int i = 0; i < 5; i++) { quick.answered(true, 2, A, true, 3000, null); unhurried.answered(true, 2, A, true, 3000, null); }
    assertTrue(share(quick, true, 2, A) > 1.2 / 70);
    assertTrue(share(unhurried, true, 2, A) < 1 / 70.0);
    assertEquals(2000, quick.usual());
  }

  @Test public void aPromptLeftWhileThePlayerLookedAwayCountsForSixSecondsAndNoMore() {
    PromptPicker left = even(3, 2000), slow = even(3, 2000);
    left.answered(true, 1, C, true, 90000, null);
    slow.answered(true, 1, C, true, PromptPicker.LONGEST_MS, null);
    assertEquals(slow.need(true, 1, C), left.need(true, 1, C), 1e-9);
  }

  @Test public void aMissedPromptComesBackAFewPromptsLaterAndOnce() {
    Random rng = new Random(7);
    PromptPicker p = even(2, 2000);
    PromptPicker.Pick missed = new PromptPicker.Pick(false, 4, G, "");
    p.answered(false, 4, G, false, 2500, rng);
    assertEquals(1, p.waiting());
    PromptPicker.Pick was = missed;
    int cameBack = -1;
    for (int i = 1; i <= 8 && cameBack < 0; i++) {
      PromptPicker.Pick next = p.pick(true, true, 1, 5, was, rng);
      if (next.why.startsWith("back")) {
        assertTrue(!next.right && next.finger == 4 && next.note == G);
        cameBack = i;
      } else {
        // Something else in between: the hand has been off the key before it is asked for again.
        p.answered(next.right, next.finger, next.note, true, 2000, rng);
      }
      was = next;
    }
    assertTrue("came back at prompt " + cameBack, cameBack >= PromptPicker.BACK_AFTER && cameBack <= PromptPicker.BACK_AFTER + PromptPicker.BACK_SPREAD - 1);
    assertEquals(0, p.waiting());
  }

  @Test public void aPromptThatWasHuntedForComesBackLikeAMissedOne() {
    Random rng = new Random(3);
    PromptPicker p = even(2, 2000);
    p.answered(true, 5, A, true, 2600, rng);
    assertEquals(0, p.waiting());
    p.answered(true, 5, A, true, (int) (2000 * PromptPicker.HUNTED) + 100, rng);
    assertEquals(1, p.waiting());
    // Missed again before it has come back, it is still waiting once.
    p.answered(true, 5, A, false, 2000, rng);
    assertEquals(1, p.waiting());
  }

  @Test public void onlyTheHandsAndFingersAllowedAreAskedForAndNothingTwiceRunning() {
    Random rng = new Random(11);
    PromptPicker p = even(2, 2000);
    for (int i = 0; i < 8; i++) p.answered(false, 4, G, false, 5000, null);
    PromptPicker.Pick was = null;
    for (int i = 0; i < 300; i++) {
      PromptPicker.Pick next = p.pick(false, true, 1, 5, was, rng);
      assertFalse(next.right);
      assertTrue(next.finger >= 1 && next.finger <= 5 && next.note >= 0 && next.note < 7);
      if (was != null) assertFalse(was.finger == next.finger && was.note == next.note);
      was = next;
    }
    // Something waiting for the other hand stays waiting while that hand is not asked for.
    p.answered(true, 2, C, false, 2000, rng);
    for (int i = 0; i < 10; i++) {
      PromptPicker.Pick next = p.pick(false, true, 1, 5, was, rng);
      assertFalse(next.right);
      p.answered(false, next.finger, next.note, true, 2000, rng);
      was = next;
    }
    // Where no finger is named there are the seven keys for each hand.
    PromptPicker letters = new PromptPicker();
    for (int i = 0; i < 50; i++) assertEquals(0, letters.pick(true, true, 0, 0, null, rng).finger);
    // A run starts on the thumb.
    for (int i = 0; i < 50; i++) assertEquals(1, p.pick(true, true, 1, 1, null, rng).finger);
  }

  @Test public void savedRowsForOnePromptAreOnePromptHoweverManyTimesItWasMissed() {
    List<Rep> saved = new ArrayList<>();
    long t = 1_000_000L;
    for (int round = 0; round < 3; round++)
      for (int f = 1; f <= 5; f++) for (String n : new String[] {"C", "D", "E", "F", "G", "A", "B"}) {
        saved.add(new Rep(t += 3000, true, f, n, 2000, true));
        saved.add(new Rep(t += 3000, false, f, n, 2000, true));
      }
    List<Rep> once = new ArrayList<>(saved), eleven = new ArrayList<>(saved);
    once.add(new Rep(t + 1000, false, 4, "G", 900, false));
    once.add(new Rep(t + 4000, false, 4, "G", 4000, true));
    for (int i = 0; i < 11; i++) eleven.add(new Rep(t + 1000 + i * 100, false, 4, "G", 900 + i * 100, false));
    eleven.add(new Rep(t + 4000, false, 4, "G", 4000, true));
    PromptPicker a = PromptPicker.from(once), b = PromptPicker.from(eleven);
    assertEquals(a.need(false, 4, G), b.need(false, 4, G), 1e-9);
    assertTrue(a.need(false, 4, G) > a.need(false, 5, G));
    // Nothing is waiting to come back from a day that is over.
    assertEquals(0, b.waiting());
  }

  private static int nextBackGap(PromptPicker p, Random rng, boolean right, int finger, int note) {
    PromptPicker.Pick was = new PromptPicker.Pick(right, finger, note, "");
    for (int i = 1; i <= 30; i++) {
      PromptPicker.Pick next = p.pick(true, true, 1, 5, was, rng);
      was = next;
      if (next.why.startsWith("back") && next.right == right && next.finger == finger && next.note == note) return i;
      boolean otherRight = (next.right == right && next.finger == finger && next.note == note) ? !right : next.right;
      p.answered(otherRight, next.finger, next.note, true, 2000, rng);
    }
    return -1;
  }

  @Test public void repeatedRetriesExpandTheirSpacingAndStopLoopingForever() {
    Random rng = new Random(19);
    PromptPicker p = even(2, 2000);
    for (int stage = 0; stage < PromptPicker.BACK_GAPS.length; stage++) {
      p.answered(false, 4, G, false, 2500, rng);
      assertEquals(1, p.waiting());
      int gap = nextBackGap(p, rng, false, 4, G);
      int min = PromptPicker.BACK_GAPS[stage], max = min + PromptPicker.BACK_SPREADS[stage] - 1;
      assertTrue("stage " + stage + " came back at " + gap, gap >= min && gap <= max);
    }
    // A fourth consecutive miss does not immediately re-queue into a tight hammering loop.
    p.answered(false, 4, G, false, 2500, rng);
    assertEquals(0, p.waiting());
    // A clean on-pace solve resets the retry ladder for future misses.
    p.answered(false, 4, G, true, 2000, rng);
    p.answered(false, 4, G, false, 2500, rng);
    assertEquals(1, p.waiting());
    int resetGap = nextBackGap(p, rng, false, 4, G);
    assertTrue("reset gap " + resetGap, resetGap >= PromptPicker.BACK_GAPS[0] && resetGap < PromptPicker.BACK_GAPS[0] + PromptPicker.BACK_SPREADS[0]);
  }

  @Test public void aNewSessionWarmsUpBeforeRequeuingSlowSolves() {
    List<Rep> saved = new ArrayList<>();
    long t = 2_000_000L;
    for (int round = 0; round < 2; round++)
      for (int f = 1; f <= 5; f++) for (String n : new String[] {"C", "D", "E", "F", "G", "A", "B"}) {
        saved.add(new Rep(t += 2000, true, f, n, 2000, true));
        saved.add(new Rep(t += 2000, false, f, n, 2000, true));
      }
    PromptPicker p = PromptPicker.from(saved);
    Random rng = new Random(5);
    // Slow clean solves during the warm-up grace do not trigger re-queues.
    p.answered(true, 2, A, true, 4000, rng);
    assertEquals(0, p.waiting());
    // Outright misses still come back during warm-up.
    p.answered(false, 3, D, false, 4000, rng);
    assertEquals(1, p.waiting());
    nextBackGap(p, rng, false, 3, D);
    for (int i = 0; i < PromptPicker.WARMUP_PROMPTS; i++) p.answered(true, 1, C, true, 2000, rng);
    // After warm-up has finished, slow solves re-queue normally.
    p.answered(true, 2, A, true, 4000, rng);
    assertEquals(1, p.waiting());
  }

  @Test public void aLongPauseDoesNotTriggerAHuntedRequeue() {
    PromptPicker p = even(2, 2000);
    Random rng = new Random(13);
    p.answered(true, 5, A, true, PromptPicker.DISTRACTED_MS + 3000, rng);
    assertEquals(0, p.waiting());
    // A miss after a distraction pause still queues, and a normal hunted solve still queues.
    p.answered(true, 5, A, true, 4000, rng);
    assertEquals(1, p.waiting());
    nextBackGap(p, rng, true, 5, A);
    p.answered(false, 4, G, false, PromptPicker.DISTRACTED_MS + 3000, rng);
    assertEquals(1, p.waiting());
  }

  @Test public void sameHandReachBonusDoesNotBiasAgainstSwitchingHands() {
    PromptPicker p = even(3, 2000);
    Random rng = new Random(29);
    PromptPicker.Pick was = p.pick(true, true, 1, 5, null, rng);
    int switches = 0, total = 2000;
    for (int i = 0; i < total; i++) {
      PromptPicker.Pick next = p.pick(true, true, 1, 5, was, rng);
      if (next.right != was.right) switches++;
      was = next;
    }
    double ratio = switches / (double) total;
    assertTrue("expected balanced hand switching around 50%, got " + ratio, ratio >= 0.46 && ratio <= 0.54);
  }
}
