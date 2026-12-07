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
    assertTrue("right " + right, right >= 18);
    // Whenever it claims to be sure it has to be right; being unsure now and then is the price.
    assertEquals(sure, sureAndRight);
    assertTrue("sure " + sure, sure >= 15);
  }
}
