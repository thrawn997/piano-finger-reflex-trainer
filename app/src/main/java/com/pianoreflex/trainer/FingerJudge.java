package com.pianoreflex.trainer;

import java.util.ArrayList;
import java.util.List;

/**
 * Works out which finger pressed a key from where the fingertips were around the moment the note arrived.
 *
 * The finger that plays drops while its neighbours stay put, so each fingertip's height is measured
 * against the average of the other four on the same hand; that cancels the whole hand moving. Hand
 * tracking reports the movement a little after the keyboard reports the note, which is why the
 * window reaches well past the press. The numbers come from recordings made on XR glasses.
 */
public final class FingerJudge {
  /** The stretch of time around the note, in milliseconds, in which the playing finger is seen to fall. */
  static final int FROM_MS = -50, TO_MS = 300;
  /** A key goes down in less time than this. */
  static final int STRIKE_MS = 160;
  /** How far a fingertip has to fall, and how far ahead of every other it has to be, to be believed. */
  static final float SURE_MM = 3f, SURE_RATIO = 1.5f;
  private static final int MIN_SAMPLES = 6;

  /** One hand at one moment: when it was, relative to the note, and how high each fingertip was. */
  public static final class Sample {
    final int dtMs;
    final boolean right;
    /** Thumb to little finger, in metres, up being positive. */
    final float[] tipY;
    Sample(int dtMs, boolean right, float[] tipY) { this.dtMs = dtMs; this.right = right; this.tipY = tipY; }
  }

  public static final class Verdict {
    final boolean right;
    /** 1 for the thumb to 5 for the little finger. */
    final int finger;
    /** How far that fingertip fell, and how far the next most likely one did. */
    final float fellMm, nextMm;
    /** False when another finger moved nearly as much, so the answer is a guess. */
    final boolean sure;
    Verdict(boolean right, int finger, float fellMm, float nextMm) {
      this.right = right; this.finger = finger; this.fellMm = fellMm; this.nextMm = nextMm;
      this.sure = fellMm >= SURE_MM && fellMm >= nextMm * SURE_RATIO;
    }
  }

  private FingerJudge() {}

  /** The finger that pressed, or null if neither hand was followed well enough to say. */
  static Verdict judge(List<Sample> samples) {
    float best = -1f, next = 0f;
    boolean bestRight = false;
    int bestFinger = 0;
    for (int hand = 0; hand < 2; hand++) {
      List<Sample> mine = new ArrayList<>();
      for (Sample s : samples) if (s.right == (hand == 1) && s.dtMs >= FROM_MS && s.dtMs <= TO_MS && s.tipY.length == 5) mine.add(s);
      if (mine.size() < MIN_SAMPLES) continue;
      mine.sort((a, b) -> Integer.compare(a.dtMs, b.dtMs));
      for (int finger = 0; finger < 5; finger++) {
        float fell = fall(mine, finger);
        if (fell > best) { next = Math.max(next, best); best = fell; bestRight = hand == 1; bestFinger = finger + 1; }
        else if (fell > next) next = fell;
      }
    }
    return bestFinger == 0 ? null : new Verdict(bestRight, bestFinger, best * 1000f, Math.max(0f, next) * 1000f);
  }

  /** The largest drop of one fingertip, against the other four, within the time a key takes to go down. */
  private static float fall(List<Sample> hand, int finger) {
    float[] height = new float[hand.size()];
    for (int i = 0; i < height.length; i++) {
      float[] y = hand.get(i).tipY;
      float others = 0f;
      for (int f = 0; f < 5; f++) if (f != finger) others += y[f];
      height[i] = y[finger] - others / 4f;
    }
    float most = 0f;
    for (int a = 0; a < height.length; a++) {
      for (int b = a + 1; b < height.length && hand.get(b).dtMs - hand.get(a).dtMs <= STRIKE_MS; b++) {
        most = Math.max(most, height[a] - height[b]);
      }
    }
    return most;
  }
}
