package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.pianoreflex.trainer.FingerJudge.Sample;
import com.pianoreflex.trainer.FingerJudge.Verdict;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.Test;

public class FingerJudgeTest {
  /** Both hands resting, 45 times a second, from 0.3 s before the note to 0.5 s after. */
  private static List<Sample> still() {
    List<Sample> all = new ArrayList<>();
    for (int dt = -300; dt <= 500; dt += 22) {
      all.add(new Sample(dt, false, new float[]{-0.020f, -0.010f, -0.012f, -0.014f, -0.020f}));
      all.add(new Sample(dt, true, new float[]{-0.021f, -0.011f, -0.013f, -0.015f, -0.021f}));
    }
    return all;
  }

  /** Lowers one fingertip by {@code mm} over the 100 ms starting at {@code from}. */
  private static void press(List<Sample> all, boolean right, int finger, float mm, int from) {
    for (Sample s : all) {
      if (s.right != right) continue;
      float done = Math.max(0f, Math.min(1f, (s.dtMs - from) / 100f));
      s.tipY[finger - 1] -= done * mm / 1000f;
    }
  }

  @Test public void theFingerThatDropsIsNamed() {
    List<Sample> all = still();
    press(all, true, 2, 12f, 60);
    Verdict v = FingerJudge.judge(all);
    assertNotNull(v);
    assertTrue(v.right);
    assertEquals(2, v.finger);
    assertTrue(v.sure);
    assertEquals(12f, v.fellMm, 1f);
  }

  @Test public void theOtherHandIsFoundToo() {
    List<Sample> all = still();
    press(all, false, 5, 9f, 40);
    Verdict v = FingerJudge.judge(all);
    assertFalse(v.right);
    assertEquals(5, v.finger);
    assertTrue(v.sure);
  }

  @Test public void aWholeHandMovingIsNotAFinger() {
    List<Sample> all = still();
    for (int f = 1; f <= 5; f++) press(all, true, f, 15f, 50);
    Verdict v = FingerJudge.judge(all);
    assertNotNull(v);
    assertFalse(v.sure);
  }

  @Test public void twoFingersGoingDownTogetherIsAGuess() {
    List<Sample> all = still();
    press(all, false, 4, 8f, 60);
    press(all, false, 5, 7f, 60);
    Verdict v = FingerJudge.judge(all);
    assertEquals(4, v.finger);
    assertFalse(v.sure);
  }

  @Test public void ofThreeNeighboursGoingDownTogetherTheMiddleOneIsTheGuess() {
    List<Sample> all = still();
    // Against the other four fingertips these come to falls of 4.2, 3.1 and 3.6 mm: the middle finger
    // fell furthest, but the ring finger is the one both its neighbours went down with. So it was in a
    // recorded round, where the ring finger had been asked for.
    press(all, false, 3, 7.72f, 60);
    press(all, false, 4, 6.84f, 60);
    press(all, false, 5, 7.24f, 60);
    Verdict v = FingerJudge.judge(all);
    assertFalse(v.right);
    assertEquals(4, v.finger);
    assertEquals(3.1f, v.fellMm, .2f);
    assertEquals(4.2f, v.nextMm, .2f);
    // Still a guess, and never told to the player as the finger.
    assertFalse(v.sure);
    assertFalse(v.plain);
    // What the fall alone says, which the keys are found from, is left as it was.
    assertEquals(3, v.fallFinger);
  }

  @Test public void theGuessGoesToTheFingerItsNeighboursWentDownWith() {
    // Fingers counted from 0 for the thumb here. Two neighbours alone: the one that fell further.
    assertEquals(2, FingerJudge.dragging(new float[]{0f, 0f, 8f, 7f, 0f}, null));
    assertEquals(3, FingerJudge.dragging(new float[]{0f, 0f, .1f, 8f, 7.1f}, null));
    assertEquals(3, FingerJudge.dragging(new float[]{1.7f, .3f, 1f, 7.6f, 5.2f}, null));
    // Both neighbours went down with it, one of them a little further.
    assertEquals(3, FingerJudge.dragging(new float[]{.4f, .9f, 4.2f, 3.1f, 3.6f}, null));
    // A neighbour that went down well short of the rest drags nothing: the little finger fell furthest.
    assertEquals(4, FingerJudge.dragging(new float[]{0f, 0f, 4f, 6f, 8f}, null));
    // A finger that could not have played, being too far from the key, is not named, though it still
    // went down with its neighbour.
    assertEquals(4, FingerJudge.dragging(new float[]{.4f, .9f, 4.2f, 3.1f, 3.6f}, new boolean[]{false, false, false, false, true}));
    // A finger between two that went down, but hardly moving itself, is not named either.
    assertEquals(1, FingerJudge.dragging(new float[]{0f, 5f, 1f, 4.5f, 0f}, null));
  }

  @Test public void movementLongBeforeOrAfterThePressIsIgnored() {
    List<Sample> all = still();
    press(all, true, 3, 15f, -290);
    press(all, false, 1, 15f, 380);
    Verdict v = FingerJudge.judge(all);
    assertFalse(v.sure);
    assertTrue(v.fellMm < 3f);
  }

  @Test public void nothingIsSaidWithoutEnoughToGoOn() {
    assertNull(FingerJudge.judge(new ArrayList<>()));
    List<Sample> few = new ArrayList<>();
    for (int dt = 0; dt < 60; dt += 22) few.add(new Sample(dt, true, new float[5]));
    assertNull(FingerJudge.judge(few));
  }

  /** Puts each hand somewhere along the keyboard: how far its thumb is from the played key, the other fingers a key further each. */
  @Test public void aHandWithAFingertipMissingDoesNotHideWhatTheOtherHandDid() {
    // The left hand is followed, but its little fingertip is never given.
    List<Sample> all = still();
    for (Sample s : all) if (!s.right) s.tipY[4] = Float.NaN;
    press(all, true, 3, 10f, 60);
    Verdict v = FingerJudge.judge(all);
    assertNotNull(v);
    assertTrue(v.right);
    assertEquals(3, v.finger);
    assertTrue(v.sure);
    assertEquals(10f, v.fellMm, 1f);
    assertEquals(0f, v.nextMm, .5f);
    assertTrue(v.fallSure);

    // A fingertip missing for a moment only: the hand is still judged, from the moments that are whole.
    List<Sample> blink = still();
    press(blink, false, 2, 9f, 60);
    int dropped = 0;
    for (Sample s : blink) if (!s.right && s.dtMs > 100 && dropped++ < 2) s.tipY[0] = Float.NaN;
    Verdict w = FingerJudge.judge(blink);
    assertNotNull(w);
    assertFalse(w.right);
    assertEquals(2, w.finger);
    assertTrue(w.sure);
  }

  @Test public void aVerdictCanBeLeftOpenWithoutLosingWhatTheFallSaid() {
    // The right index finger on the key, the left hand an octave below.
    List<Sample> all = placed(still(), -8f, -1f);
    press(all, true, 2, 12f, 60);
    Verdict v = FingerJudge.judge(all);
    assertTrue(v.sure && v.handSure && v.placed && v.plain);
    Verdict open = v.unsure();
    assertFalse(open.sure || open.handSure || open.placed || open.plain || open.byPlace);
    assertEquals(v.right, open.right);
    assertEquals(v.finger, open.finger);
    assertEquals(v.fellMm, open.fellMm, 0f);
    assertEquals(v.offKeys, open.offKeys, 0f);
    assertTrue(open.fallSure && open.fallRight);
    assertEquals(2, open.fallFinger);
    assertEquals(v.fallMm, open.fallMm, 0f);
  }

  private static List<Sample> placed(List<Sample> all, float leftThumb, float rightThumb) {
    List<Sample> out = new ArrayList<>();
    for (Sample s : all) {
      float[] keys = new float[5];
      for (int f = 0; f < 5; f++) keys[f] = s.right ? rightThumb + f : leftThumb - f;
      out.add(new Sample(s.dtMs, s.right, s.tipY, keys));
    }
    return out;
  }

  @Test public void theHandOverTheKeyPlayedItWhateverTheOtherHandDid() {
    List<Sample> all = still();
    press(all, true, 2, 4f, 60);
    // The left hand drops a finger much further, an octave away, on its way somewhere else.
    press(all, false, 3, 20f, 60);
    Verdict v = FingerJudge.judge(placed(all, -8f, -1f));
    assertTrue(v.right);
    assertTrue(v.placed);
    assertTrue(v.handSure);
    assertEquals(2, v.finger);
    assertTrue(v.sure);
    assertEquals(0f, v.rightKeys, .01f);
    assertEquals(8f, v.leftKeys, .01f);
  }

  @Test public void theHandIsKnownEvenWhenItsFingerIsNot() {
    List<Sample> all = still();
    press(all, false, 4, 8f, 60);
    press(all, false, 5, 7f, 60);
    // The key lies between the two fingers that went down, so neither is the one over it.
    Verdict v = FingerJudge.judge(placed(all, 3.5f, 12f));
    assertFalse(v.right);
    assertFalse(v.sure);
    assertFalse(v.plain);
    assertTrue(v.handSure);
  }

  @Test public void ofTwoFingersGoingDownTogetherTheOneOverTheKeyPlayedIt() {
    List<Sample> all = still();
    press(all, false, 4, 8f, 60);
    press(all, false, 5, 7f, 60);
    // By the fall alone this is a guess, and the guess is the ring finger.
    Verdict byFall = FingerJudge.judge(all);
    assertEquals(4, byFall.finger);
    assertFalse(byFall.sure);
    // The little finger was on the key and the ring finger one key along.
    Verdict v = FingerJudge.judge(placed(all, 4f, 12f));
    assertFalse(v.right);
    assertEquals(5, v.finger);
    assertTrue(v.sure);
    assertTrue(v.byPlace);
    assertEquals(0f, v.offKeys, .01f);
    // Each fall is measured against the other four fingertips, one of which went down too.
    assertEquals(5f, v.fellMm, .3f);
    assertEquals(6.25f, v.nextMm, .3f);
    // What the fall alone said is kept as it was, for finding the keys by.
    assertEquals(4, v.fallFinger);
    assertFalse(v.fallRight);
    assertFalse(v.fallSure);
  }

  @Test public void aFingerThatBarelyMovedIsNotChosenForBeingOverTheKey() {
    List<Sample> all = still();
    press(all, false, 3, 9f, 60);
    press(all, false, 4, 8f, 60);
    press(all, false, 5, 2f, 60);
    // The little finger is on the key but hardly went down; the two that did are one and two keys off.
    Verdict v = FingerJudge.judge(placed(all, 4f, 12f));
    assertFalse(v.sure);
    assertFalse(v.byPlace);
    assertTrue(v.handSure);
  }

  @Test public void aFingerOfTheRightHandButNotOverTheKeyDidNotPlayIt() {
    List<Sample> all = still();
    // The left thumb falls ahead of every other finger, three keys from the key the little finger rests on.
    press(all, false, 1, 9f, 60);
    Verdict v = FingerJudge.judge(placed(all, 4f, 12f));
    assertFalse(v.right);
    assertTrue(v.placed);
    assertEquals(1, v.finger);
    assertEquals(4f, v.offKeys, .01f);
    assertFalse(v.sure);
    assertTrue(v.handSure);
    // The fall alone was sure of it, which is all it takes to be offered as a mark of where the keys are.
    assertTrue(v.fallSure);
    assertEquals(1, v.fallFinger);
  }

  @Test public void theWrongFingerIsOnlyCalledWhenNoOtherFingerWasNearerTheKey() {
    List<Sample> all = still();
    press(all, true, 3, 10f, 60);
    // Middle finger on the key: plain.
    Verdict on = FingerJudge.judge(placed(all, -8f, -2f));
    assertEquals(3, on.finger);
    assertTrue(on.sure && on.plain);
    // The middle finger fell, but the index finger was the one nearer the key: named, yet not held against the player.
    Verdict beside = FingerJudge.judge(placed(all, -8f, -1.2f));
    assertEquals(3, beside.finger);
    assertTrue(beside.sure);
    assertFalse(beside.plain);
    // With no keys lined up, the fall has to be plainer than it has to be for naming the finger.
    assertTrue(FingerJudge.judge(all).plain);
    List<Sample> close = still();
    press(close, true, 3, 10f, 60);
    press(close, true, 4, 7f, 60);
    Verdict v = FingerJudge.judge(close);
    assertTrue(v.sure);
    assertFalse(v.plain);
  }

  @Test public void handsSideBySideAreToldApartByTheFingerThatFell() {
    List<Sample> all = still();
    press(all, true, 1, 10f, 60);
    // Thumbs on neighbouring keys: the place cannot say which hand, the fall can.
    Verdict v = FingerJudge.judge(placed(all, -1f, 0f));
    assertFalse(v.placed);
    assertTrue(v.right);
    assertTrue(v.sure);
    assertTrue(v.handSure);
  }

  @Test public void aFingerFallingFarFromTheKeyDidNotPlayIt() {
    List<Sample> all = still();
    // Neither hand is anywhere near the key that sounded, so nobody is blamed for it.
    press(all, false, 2, 12f, 60);
    Verdict v = FingerJudge.judge(placed(all, -9f, 6f));
    assertFalse(v.placed);
    assertFalse(v.sure);
    assertFalse(v.handSure);
  }

  @Test public void oneHandOutOfViewLeavesTheOtherToBeRightOnTheKey() {
    List<Sample> all = still();
    press(all, false, 1, 9f, 60);
    List<Sample> leftOnly = new ArrayList<>();
    for (Sample s : all) if (!s.right) leftOnly.add(s);
    // A thumb a key away could be resting beside the unseen hand that played; then only the fall speaks.
    Verdict beside = FingerJudge.judge(placed(leftOnly, -1f, 0f));
    assertFalse(beside.placed);
    assertTrue(Float.isNaN(beside.rightKeys));
    assertTrue(beside.handSure);
    Verdict on = FingerJudge.judge(placed(leftOnly, -.3f, 0f));
    assertTrue(on.placed);
    assertFalse(on.right);
  }

  /**
   * One hand placed by keys found from the playing, which say how high and how far back a key is
   * played as well as where it is along the keyboard: how far each fingertip is from the played key
   * along, up and back, in white keys. Without {@code up} only the way along is known. The other hand
   * is more than an octave off.
   */
  private static List<Sample> found(List<Sample> all, boolean right, float[] along, float[] up, float[] back) {
    List<Sample> out = new ArrayList<>();
    for (Sample s : all) {
      if (s.right == right) out.add(new Sample(s.dtMs, s.right, s.tipY, along, up, back));
      else out.add(new Sample(s.dtMs, s.right, s.tipY, new float[]{9f, 10f, 11f, 12f, 13f}, up == null ? null : new float[5], up == null ? null : new float[5]));
    }
    return out;
  }

  @Test public void aFingerSwingingDownInFrontOfTheKeysIsNotTakenForTheOneThatPlayed() {
    List<Sample> all = still();
    // The ring finger plays; the little finger, held in front of the keys, swings down three times as far.
    press(all, false, 4, 5f, 60);
    press(all, false, 5, 15f, 60);
    float[] along = {3f, 2f, 1f, 0f, -1f};
    // With only the way along the keys to go by, the little finger is a key off and fell ahead of every other: it is named.
    Verdict flat = FingerJudge.judge(found(all, false, along, null, null));
    assertEquals(5, flat.finger);
    assertTrue(flat.sure);
    assertFalse(flat.plain);
    assertFalse(flat.fellBeside);
    // It was below the keys and well in front of where they are played: too far off to have played one.
    Verdict v = FingerJudge.judge(found(all, false, along, new float[]{0f, .5f, .5f, 0f, -.6f}, new float[]{0f, 0f, 0f, 0f, 1.5f}));
    assertFalse(v.right);
    assertEquals(4, v.finger);
    assertTrue(v.sure);
    assertTrue(v.byPlace);
    assertEquals(0f, v.offKeys, .01f);
    // Named for being at the key, having hardly been seen to go down: nothing to hold against a player.
    assertFalse(v.plain);
    assertEquals(1.25f, v.fellMm, .3f);
    assertEquals(13.75f, v.nextMm, .3f);
    // What fell is known to have been beside the keys, so it is no mark of where they are.
    assertTrue(v.fallSure);
    assertEquals(5, v.fallFinger);
    assertTrue(v.fellBeside);
    assertEquals(1.39f, v.farKeys[4], .02f);
  }

  @Test public void theFingerAtTheKeyIsHeldAgainstThePlayerOnlyIfItWentDownToo() {
    List<Sample> all = still();
    press(all, false, 4, 9f, 60);
    press(all, false, 5, 10f, 60);
    Verdict v = FingerJudge.judge(found(all, false, new float[]{3f, 2f, 1f, 0f, -1f}, new float[]{0f, .5f, .5f, 0f, -.6f}, new float[]{0f, 0f, 0f, 0f, 1.5f}));
    assertEquals(4, v.finger);
    assertTrue(v.sure);
    assertTrue(v.byPlace);
    // It went down nearly as far as the finger in front of the keys: plainly the one that played.
    assertTrue(v.plain);
  }

  @Test public void aFingerThatFellAheadOnTheRowOfKeysIsNotPassedOverForOneRestingAtTheKey() {
    List<Sample> all = still();
    press(all, false, 5, 10f, 60);
    // The little finger fell ahead of every other, a key and a half from the key that sounded; the
    // ring finger rests at that key. Every fingertip is down on the row of keys.
    float[] along = {3f, 2.1f, 1.1f, .1f, -1.5f};
    for (float[] up : new float[][]{null, new float[5]}) {
      Verdict v = FingerJudge.judge(found(all, false, along, up, up));
      // Keys that have moved by one or two since they were found look just like this, so the finger
      // at where the key was is not named for it. The one that fell was too far along: nothing is sure.
      assertEquals(5, v.finger);
      assertFalse(v.sure);
      assertFalse(v.plain);
      assertTrue(v.handSure);
      // And its fingertip is still one to find the keys by.
      assertTrue(v.fallSure);
      assertFalse(v.fellBeside);
    }
  }

  @Test public void aFingerHoveringOverTheKeyIsNotAtIt() {
    List<Sample> all = still();
    // The whole hand goes down on the key, no finger more than another.
    for (int finger = 1; finger <= 5; finger++) press(all, false, finger, 8f, 60);
    // The ring and middle fingertips are as near the key as each other, going by the way along.
    float[] along = {3f, 1.5f, .35f, -.35f, -1.4f};
    Verdict flat = FingerJudge.judge(found(all, false, along, null, null));
    assertFalse(flat.sure);
    assertTrue(flat.handSure);
    // The middle finger is a key's width above where the key is played, the ring finger down at it.
    Verdict v = FingerJudge.judge(found(all, false, along, new float[]{0f, .9f, .9f, 0f, .9f}, new float[5]));
    assertEquals(4, v.finger);
    assertTrue(v.sure);
    assertTrue(v.byPlace);
    assertFalse(v.plain);
    assertFalse(v.fellBeside);
  }

  @Test public void theFingerThatFellAndWasAtTheKeyIsStillThePlainOne() {
    List<Sample> all = still();
    press(all, true, 3, 10f, 60);
    // The middle finger on the key, down where it is played; its neighbours a key off, resting higher.
    Verdict v = FingerJudge.judge(found(all, true, new float[]{-2f, -1f, 0f, 1f, 2f}, new float[]{.4f, .4f, 0f, .4f, .4f}, new float[5]));
    assertTrue(v.right);
    assertEquals(3, v.finger);
    assertTrue(v.sure && v.plain);
    assertFalse(v.byPlace);
    assertFalse(v.fellBeside);
    assertEquals(10f, v.fellMm, .5f);
  }

  /** A real round played on XR glasses, with the finger the prompt asked for at every press. */
  @Test public void aRecordedRoundIsReadCorrectly() throws Exception {
    Map<Integer, List<Sample>> presses = new TreeMap<>();
    Map<Integer, String> asked = new TreeMap<>();
    try (BufferedReader in = new BufferedReader(new InputStreamReader(
        getClass().getResourceAsStream("/finger-key-presses.csv"), StandardCharsets.UTF_8))) {
      String line;
      while ((line = in.readLine()) != null) {
        if (line.startsWith("#") || line.startsWith("press")) continue;
        String[] p = line.split(",");
        int press = Integer.parseInt(p[0]);
        float[] y = new float[5];
        for (int i = 0; i < 5; i++) y[i] = Float.parseFloat(p[5 + i]) / 1000f;
        presses.computeIfAbsent(press, k -> new ArrayList<>()).add(new Sample(Integer.parseInt(p[3]), p[4].equals("R"), y));
        asked.put(press, p[1] + p[2]);
      }
    }
    int judged = 0, right = 0, sure = 0, sureAndRight = 0;
    StringBuilder misses = new StringBuilder();
    for (Map.Entry<Integer, List<Sample>> e : presses.entrySet()) {
      Verdict v = FingerJudge.judge(e.getValue());
      if (v == null) continue;
      judged++;
      boolean ok = ((v.right ? "R" : "L") + v.finger).equals(asked.get(e.getKey()));
      if (ok) right++; else misses.append(" press ").append(e.getKey()).append(" asked ").append(asked.get(e.getKey())).append(" saw ").append(v.right ? "R" : "L").append(v.finger);
      if (v.sure) { sure++; if (ok) sureAndRight++; }
    }
    System.out.println("FINGER judged " + judged + ", right " + right + ", sure " + sure + ", sure and right " + sureAndRight + "," + misses);
    // Nineteen presses had the hands in view (one did not, and is left out of the file).
    assertEquals(19, judged);
    // Every one is named right, guesses included. Press 18, the ring finger with both its neighbours
    // going down too, was named the middle finger before guesses went by the neighbours.
    assertEquals(misses.toString(), 19, right);
    // Whenever it claims to be sure it has to be right; being unsure now and then is the price.
    assertEquals(sure, sureAndRight);
    assertTrue("sure " + sure, sure >= 15);
  }
}
