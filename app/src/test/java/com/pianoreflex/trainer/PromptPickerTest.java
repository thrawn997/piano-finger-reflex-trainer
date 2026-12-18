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

  @Test public void weightedSamplingDoesNotStealAComboAlreadyWaitingToComeBack() {
    Random rng = new Random(41);
    PromptPicker p = even(3, 2000);
    // Make left middle finger on A overwhelmingly weak so weighted sampling would pick it immediately if allowed.
    for (int i = 0; i < 6; i++) p.answered(false, 3, A, false, 5200, null);
    p.answered(false, 3, A, false, 5200, rng);
    assertEquals(1, p.waiting());
    PromptPicker.Pick was = new PromptPicker.Pick(false, 3, A, "");
    for (int step = 1; step < PromptPicker.BACK_AFTER; step++) {
      PromptPicker.Pick next = p.pick(true, true, 1, 5, was, rng);
      assertFalse("queued combo returned early at step " + step + " (" + next.why + ")",
          !next.right && next.finger == 3 && next.note == A);
      p.answered(next.right, next.finger, next.note, true, 2000, rng);
      was = next;
    }
  }

  @Test public void immediateRetryEchoDoesNotPrematurelyCoolDownAWeakCombo() {
    PromptPicker echo = even(3, 2500);
    PromptPicker cold = even(3, 2500);
    // Both miss left ring on G at 4500 ms.
    echo.answered(false, 4, G, false, 4500, null);
    cold.answered(false, 4, G, false, 4500, null);
    // Echo gets a fast clean hit only 6 prompts later (within ECHO_WINDOW); cold gets it 25 prompts later.
    for (int i = 0; i < 5; i++) echo.answered(true, 1, C, true, 2500, null);
    for (int i = 0; i < 25; i++) cold.answered(true, 1, C, true, 2500, null);
    echo.answered(false, 4, G, true, 1800, null);
    cold.answered(false, 4, G, true, 1800, null);
    // The discounted echo hit keeps higher need than a genuine cold hit, and does not lower usual pace artificially.
    assertTrue("echo need (" + echo.need(false, 4, G) + ") should stay above cold need (" + cold.need(false, 4, G) + ")",
        echo.need(false, 4, G) > cold.need(false, 4, G) + .12);
    // A subsequent clean cold hit clears the struggle flag and drops need at full rate.
    double afterEcho = echo.need(false, 4, G);
    for (int i = 0; i < PromptPicker.ECHO_WINDOW + 2; i++) echo.answered(true, 2, D, true, 2500, null);
    echo.answered(false, 4, G, true, 1800, null);
    assertTrue("cold confirmation lowers need sharply", echo.need(false, 4, G) < afterEcho - .15);
  }

  @Test public void syntheticHistoryReplaySpreadsCombosCapsClusteringAndKeepsRetryGapsAtLeastFive() {
    // Synthetic 560-prompt history matching the shape of real multi-session finger practice:
    // strong C/D/E anchors, slower G/A/B cluster on weaker fingers, and a few long-unseen combos.
    String[] notes = {"C", "D", "E", "F", "G", "A", "B"};
    Random histRng = new Random(101);
    List<Rep> synthetic = new ArrayList<>();
    long t = 10_000_000L;
    for (int i = 0; i < 560; i++) {
      boolean right = histRng.nextBoolean();
      int finger = 1 + histRng.nextInt(5);
      int note = histRng.nextInt(7);
      // Keep five combos absent from the tail 200 prompts (including slow L1->B) to test anti-starvation.
      boolean starved = (!right && finger == 1 && note == 6) || (!right && finger == 5 && (note == 3 || note == 4))
          || (right && finger == 3 && note == 0) || (right && finger == 4 && note == 4);
      if (i >= 360 && starved) continue;
      boolean weakNote = note >= 4; // G, A, B
      boolean weakFinger = finger >= 4 || (!right && finger == 1 && note == 6);
      int baseMs = 1900 + (weakNote ? 900 : 0) + (weakFinger ? 800 : 0);
      boolean firstTry = histRng.nextDouble() < (weakNote && weakFinger ? .74 : weakNote ? .86 : .95);
      int ms = Math.max(900, baseMs + histRng.nextInt(900) - 350);
      if (!firstTry) synthetic.add(new Rep(t += 2200, right, finger, notes[note], Math.min(ms, 2200), false));
      synthetic.add(new Rep(t += 2800, right, finger, notes[note], ms, true));
    }

    PromptPicker p = PromptPicker.from(synthetic);
    Random rng = new Random(77);
    int totalPrompts = 240;
    boolean[][] seen140 = new boolean[10][7], seen240 = new boolean[10][7];
    int[] pickedFinger = new int[totalPrompts], pickedNote = new int[totalPrompts];
    int[][] lastPickAt = new int[10][7];
    for (int[] row : lastPickAt) java.util.Arrays.fill(row, -1);
    int minRetryGap = Integer.MAX_VALUE, retryCount = 0, retryGapSum = 0;
    int weakCount = 0, strongCount = 0, l1bCount = 0, refreshCount = 0;
    PromptPicker.Pick was = null;

    for (int step = 0; step < totalPrompts; step++) {
      PromptPicker.Pick pick = p.pick(true, true, 1, 5, was, rng);
      int fIdx = (pick.right ? 5 : 0) + (pick.finger - 1);
      boolean isRetry = pick.why.startsWith("back");
      if (pick.why.startsWith("due for a refresh")) refreshCount++;
      if (isRetry && lastPickAt[fIdx][pick.note] >= 0) {
        int gap = step - lastPickAt[fIdx][pick.note];
        if (gap < minRetryGap) minRetryGap = gap;
        retryGapSum += gap;
        retryCount++;
      }
      lastPickAt[fIdx][pick.note] = step;
      if (step < 140) seen140[fIdx][pick.note] = true;
      seen240[fIdx][pick.note] = true;
      pickedFinger[step] = fIdx;
      pickedNote[step] = pick.note;
      if (!pick.right && pick.finger == 1 && pick.note == 6) l1bCount++;
      if (pick.note >= 4 && pick.finger >= 4) weakCount++;
      if (pick.note <= 2 && pick.finger <= 3) strongCount++;

      boolean weakNote = pick.note >= 4;
      boolean weakFinger = pick.finger >= 4 || (!pick.right && pick.finger == 1 && pick.note == 6);
      int baseMs = 1900 + (weakNote ? 900 : 0) + (weakFinger ? 800 : 0);
      if (isRetry) baseMs = (int) (baseMs * .65);
      boolean ok = rng.nextDouble() < (isRetry ? .88 : (weakNote && weakFinger ? .74 : weakNote ? .86 : .95));
      int ms = Math.max(900, baseMs + rng.nextInt(800) - 300);
      p.answered(pick.right, pick.finger, pick.note, ok, ms, rng);
      was = pick;
    }

    int unseen140 = 0, unseen240 = 0;
    for (int f = 0; f < 10; f++) {
      for (int n = 0; n < 7; n++) {
        if (!seen140[f][n]) unseen140++;
        if (!seen240[f][n]) unseen240++;
      }
    }
    int maxFingerIn20 = 0, maxNoteIn20 = 0;
    for (int start = 0; start + PromptPicker.WINDOW <= totalPrompts; start++) {
      int[] fc = new int[10], nc = new int[7];
      for (int k = start; k < start + PromptPicker.WINDOW; k++) {
        if (++fc[pickedFinger[k]] > maxFingerIn20) maxFingerIn20 = fc[pickedFinger[k]];
        if (++nc[pickedNote[k]] > maxNoteIn20) maxNoteIn20 = nc[pickedNote[k]];
      }
    }
    assertTrue("unseen combos in 140 prompts should be low, got " + unseen140, unseen140 <= 8);
    assertEquals("every one of the 70 combos should appear within 240 prompts", 0, unseen240);
    assertTrue("starved slow L1->B should be rescued", l1bCount >= 1);
    assertTrue("refresh draws should stay modest, got " + refreshCount, refreshCount > 0 && refreshCount <= 60);
    assertTrue("peak single finger in any 20-prompt window should stay <= 6, got " + maxFingerIn20, maxFingerIn20 <= 6);
    assertTrue("peak single note in any 20-prompt window should stay <= 7, got " + maxNoteIn20, maxNoteIn20 <= 7);
    assertTrue("expected retries to exercise spacing", retryCount >= 5);
    assertTrue("minimum retry gap should be >= " + PromptPicker.BACK_AFTER + ", got " + minRetryGap, minRetryGap >= PromptPicker.BACK_AFTER);
    double meanGap = retryGapSum / (double) retryCount;
    assertTrue("mean retry gap should be >= 5.0, got " + meanGap, meanGap >= 5.0);
    // Adaptive focus remains clear: weak combos (12 cells) still out-draw strong combos (18 cells) per cell.
    assertTrue("weak cells (" + (weakCount / 12.0) + "/cell) should out-draw strong cells (" + (strongCount / 18.0) + "/cell)",
        weakCount / 12.0 > strongCount / 18.0 * 1.25);
  }

  @Test public void blackKeysPickerCoversAllTenSpellingsPrioritizesWeakOnesAndAvoidsSamePhysicalKey() {
    List<Rep> saved = new ArrayList<>();
    long t = 5_000_000L;
    for (int round = 0; round < 3; round++) {
      for (String note : StatsStore.BLACK_NOTES) {
        saved.add(new Rep(t += 1500, StatsStore.BLACK, true, 0, note, 1100, true, -1, -1, -1, true));
        saved.add(new Rep(t += 1500, StatsStore.BLACK, false, 0, note, 1100, true, -1, -1, -1, true));
      }
    }
    // Left hand on Gb (index 5) is slow and frequently missed.
    for (int i = 0; i < 6; i++) {
      saved.add(new Rep(t += 1500, StatsStore.BLACK, false, 0, "Gb", 3200, i % 2 == 0, -1, -1, -1, true));
    }
    PromptPicker p = PromptPicker.from(saved, StatsStore.BLACK);
    assertEquals(PromptPicker.BLACK_NOTES, p.noteCount);
    double weak = p.share(false, 0, 5, true, true, 0, 0);
    double strong = p.share(true, 0, 0, true, true, 0, 0);
    assertTrue("weak Gb (" + weak + ") should out-draw quick C# (" + strong + ")", weak > strong * 2.0);

    Random rng = new Random(31);
    boolean[] seen = new boolean[PromptPicker.BLACK_NOTES];
    PromptPicker.Pick was = null;
    for (int i = 0; i < 200; i++) {
      PromptPicker.Pick next = p.pick(true, true, 0, 0, was, rng);
      assertEquals(0, next.finger);
      assertTrue(next.note >= 0 && next.note < PromptPicker.BLACK_NOTES);
      if (was != null && was.right == next.right) {
        assertFalse("same hand should not repeat the same physical black key back to back", was.note / 2 == next.note / 2);
      }
      seen[next.note] = true;
      p.answered(next.right, 0, next.note, true, 1200, rng);
      was = next;
    }
    for (int i = 0; i < seen.length; i++) assertTrue("spelling " + StatsStore.BLACK_NOTES[i] + " should appear", seen[i]);
  }

  @Test public void wallClockDecayBoostsOverdueCombinationsAfterOneDayAndResetsOncePractised() {
    long day = PromptPicker.DAY_MS;
    long now = 1_780_000_000_000L;
    List<Rep> reps = new ArrayList<>();
    // Every combo played twice cleanly at the same pace today, except right finger 2 on G played 12 days ago.
    for (int round = 0; round < 2; round++) {
      for (int h = 0; h < 2; h++) {
        for (int f = 1; f <= 5; f++) {
          for (int n = 0; n < 7; n++) {
            String name = PracticeRound.WHITE[n];
            boolean overdue = h == 1 && f == 2 && n == G;
            long ts = overdue ? now - 12 * day + round * 5_000L : now - 10_000L + round * 1_000L;
            reps.add(new Rep(ts, StatsStore.FINGER, h == 1, f, name, 1800, true, -1, -1, -1, true));
          }
        }
      }
    }
    PromptPicker p = PromptPicker.from(reps, StatsStore.FINGER, now);
    assertEquals("same-day combo has zero decay", 0.0, p.retentionDecay(true, 2, C), 1e-9);
    assertTrue("12-day-old combo has positive decay", p.retentionDecay(true, 2, G) > 0.25);
    assertTrue("overdue combo has strictly higher need", p.need(true, 2, G) > p.need(true, 2, C) + 0.25);
    assertTrue("overdue combo gets higher draw share", share(p, true, 2, G) > share(p, true, 2, C) * 1.5);

    // Within 24 hours, wall-clock decay remains zero.
    List<Rep> recentReps = new ArrayList<>();
    recentReps.add(new Rep(now - 20 * 3_600_000L, StatsStore.FINGER, true, 2, "G", 1800, true, -1, -1, -1, true));
    PromptPicker sameDay = PromptPicker.from(recentReps, StatsStore.FINGER, now);
    assertEquals(0.0, sameDay.retentionDecay(true, 2, G), 1e-9);

    // Answering the overdue combo today immediately clears its wall-clock decay.
    p.answered(true, 2, G, true, 1800, now, new Random(1));
    assertEquals(0.0, p.retentionDecay(true, 2, G), 1e-9);
  }

  @Test public void wellConsolidatedCombinationsDecayMoreSlowlyThanShakyOnes() {
    long day = PromptPicker.DAY_MS;
    long session = 1_780_000_000_000L;
    long weekLater = session + 7 * day;
    List<Rep> reps = new ArrayList<>();
    // Baseline pace across several combos.
    for (int i = 0; i < 10; i++) {
      reps.add(new Rep(session + i * 1_000L, StatsStore.FINGER, true, 1, "C", 1800, true, -1, -1, -1, true));
    }
    // Right finger 2 on D: 8 clean hits (well consolidated).
    for (int i = 0; i < 8; i++) {
      reps.add(new Rep(session + 20_000L + i * 1_000L, StatsStore.FINGER, true, 2, "D", 1800, true, -1, -1, -1, true));
    }
    // Right finger 3 on E: missed once then solved cleanly once (shaky / low stability).
    reps.add(new Rep(session + 40_000L, StatsStore.FINGER, true, 3, "E", 1800, false, -1, -1, -1, true));
    reps.add(new Rep(session + 41_000L, StatsStore.FINGER, true, 3, "E", 1800, true, -1, -1, -1, true));

    PromptPicker p = PromptPicker.from(reps, StatsStore.FINGER, weekLater);
    assertTrue("consolidated stability (" + p.stabilityDays(true, 2, D) + ") > shaky stability (" + p.stabilityDays(true, 3, 2) + ")",
        p.stabilityDays(true, 2, D) > p.stabilityDays(true, 3, 2) * 3.0);
    assertTrue("shaky combo decays faster after 7 days",
        p.retentionDecay(true, 3, 2) > p.retentionDecay(true, 2, D) + 0.15);
  }

  @Test public void wallClockDecayIsBoundedAndDoesNotOverrideAcuteMisses() {
    long day = PromptPicker.DAY_MS;
    long now = 1_780_000_000_000L;
    List<Rep> reps = new ArrayList<>();
    // Fast clean combo practised 60 days ago.
    for (int i = 0; i < 3; i++) {
      reps.add(new Rep(now - 60 * day + i * 1_000L, StatsStore.FINGER, true, 1, "C", 1200, true, -1, -1, -1, true));
    }
    // Other combos practised today to establish pace.
    for (int n = 1; n < 7; n++) {
      for (int i = 0; i < 2; i++) {
        reps.add(new Rep(now - 20_000L + (n * 2 + i) * 1_000L, StatsStore.FINGER, true, 1, PracticeRound.WHITE[n], 1800, true, -1, -1, -1, true));
      }
    }
    // Left ring on G acutely missed and slow today.
    for (int i = 0; i < 4; i++) {
      reps.add(new Rep(now - 5_000L + i * 500L, StatsStore.FINGER, false, 4, "G", 3800, false, -1, -1, -1, true));
      reps.add(new Rep(now - 4_800L + i * 500L, StatsStore.FINGER, false, 4, "G", 4200, true, -1, -1, -1, true));
    }
    PromptPicker p = PromptPicker.from(reps, StatsStore.FINGER, now);
    assertTrue("decay stays within MAX_DECAY_BOOST", p.retentionDecay(true, 1, C) <= PromptPicker.MAX_DECAY_BOOST + 1e-9);
    assertTrue("acute slow miss still ranks above a fast 60-day-old combo",
        p.need(false, 4, G) > p.need(true, 1, C) + 0.5);

    // Picking an overdue combo reports the days-based refresh reason in the log string.
    Random rng = new Random(13);
    boolean sawDayRefresh = false;
    for (int i = 0; i < 120; i++) {
      PromptPicker.Pick pick = p.pick(true, false, 1, 1, null, rng);
      if (pick.right && pick.finger == 1 && pick.note == C && pick.why.startsWith("due for a refresh after ")) {
        sawDayRefresh = true;
        break;
      }
    }
    assertTrue("expected days-based refresh diagnostic for 60-day-old combo", sawDayRefresh);
  }
}
