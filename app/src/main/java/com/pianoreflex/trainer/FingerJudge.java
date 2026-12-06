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
 *
 * Which hand it was is a different question with a better answer once the keys have been lined up:
 * the hand that played is the one with a fingertip over the key. A hand on its way somewhere else
 * can drop further than the finger that plays, so where the keys are known, the place decides the
 * hand and the fall only picks the finger of that hand.
 */
public final class FingerJudge {
  /** The stretch of time around the note, in milliseconds, in which the playing finger is seen to fall. */
  static final int FROM_MS = -50, TO_MS = 300;
  /** A key goes down in less time than this. */
  static final int STRIKE_MS = 160;
  /** How far a fingertip has to fall, and how far ahead of every other it has to be, to be believed. */
  static final float SURE_MM = 3f, SURE_RATIO = 1.5f;
  private static final int MIN_SAMPLES = 6;
  /** The stretch of time around the note in which a hand is taken to be where it played. */
  static final int AT_FROM_MS = 0, AT_TO_MS = 200;
  /**
   * In white keys along the keyboard: how near the played key a fingertip has to be for its hand to
   * be the one that played, how much further off the other hand has to be, and how near the key when
   * the other hand is not in view at all.
   */
  static final float AT_KEYS = 1.5f, APART_KEYS = 2f, ALONE_KEYS = .75f;
  private static final int MIN_AT = 3;

  /** One hand at one moment: when it was, relative to the note, and how high each fingertip was. */
  public static final class Sample {
    final int dtMs;
    final boolean right;
    /** Thumb to little finger, in metres, up being positive. */
    final float[] tipY;
    /** How far along the keyboard each fingertip is from the played key, in white keys; null where the keys are not lined up. */
    final float[] keys;
    Sample(int dtMs, boolean right, float[] tipY) { this(dtMs, right, tipY, null); }
    Sample(int dtMs, boolean right, float[] tipY, float[] keys) { this.dtMs = dtMs; this.right = right; this.tipY = tipY; this.keys = keys; }
  }

  public static final class Verdict {
    final boolean right;
    /** 1 for the thumb to 5 for the little finger. */
    final int finger;
    /** How far that fingertip fell, and how far the next most likely one did. */
    final float fellMm, nextMm;
    /** False when another finger moved nearly as much, so the finger is a guess. */
    final boolean sure;
    /** How far each hand's nearest fingertip was from the played key, in white keys; NaN for a hand out of view or keys not lined up. */
    final float leftKeys, rightKeys;
    /** True when the hand was told by where it was over the lined-up keys, not by which finger fell. */
    final boolean placed;
    /** Whether the hand can be believed. It can be when the finger cannot: the hand over the key played it. */
    final boolean handSure;
    Verdict(boolean right, int finger, float fellMm, float nextMm) { this(right, finger, fellMm, nextMm, Float.NaN, Float.NaN, false); }
    Verdict(boolean right, int finger, float fellMm, float nextMm, float leftKeys, float rightKeys, boolean placed) {
      this.right = right; this.finger = finger; this.fellMm = fellMm; this.nextMm = nextMm;
      this.leftKeys = leftKeys; this.rightKeys = rightKeys; this.placed = placed;
      // A finger seen falling somewhere else along the keyboard did not play this key, however far it fell.
      float mine = right ? rightKeys : leftKeys;
      boolean elsewhere = !Float.isNaN(mine) && mine > AT_KEYS;
      this.sure = !elsewhere && fellMm >= SURE_MM && fellMm >= nextMm * SURE_RATIO;
      this.handSure = placed || sure;
    }
  }

  private FingerJudge() {}

  /** The finger that pressed, or null if neither hand was followed well enough to say. */
  static Verdict judge(List<Sample> samples) {
    float[][] falls = new float[2][];
    float[] near = new float[2];
    for (int hand = 0; hand < 2; hand++) {
      near[hand] = nearest(samples, hand == 1);
      List<Sample> mine = new ArrayList<>();
      for (Sample s : samples) if (s.right == (hand == 1) && s.dtMs >= FROM_MS && s.dtMs <= TO_MS && s.tipY.length == 5) mine.add(s);
      if (mine.size() < MIN_SAMPLES) continue;
      mine.sort((a, b) -> Integer.compare(a.dtMs, b.dtMs));
      falls[hand] = new float[5];
      for (int finger = 0; finger < 5; finger++) falls[hand][finger] = fall(mine, finger);
    }
    int placed = handAtKey(near);
    if (placed >= 0 && falls[placed] == null) placed = -1;
    float best = -1f, next = 0f;
    boolean bestRight = false;
    int bestFinger = 0;
    for (int hand = 0; hand < 2; hand++) {
      // Once the place has named the hand, whatever the other hand did is beside the point.
      if (falls[hand] == null || (placed >= 0 && hand != placed)) continue;
      for (int finger = 0; finger < 5; finger++) {
        float fell = falls[hand][finger];
        if (fell > best) { next = Math.max(next, best); best = fell; bestRight = hand == 1; bestFinger = finger + 1; }
        else if (fell > next) next = fell;
      }
    }
    return bestFinger == 0 ? null
        : new Verdict(bestRight, bestFinger, best * 1000f, Math.max(0f, next) * 1000f, near[0], near[1], placed >= 0);
  }

  /** How far a hand's nearest fingertip was from the played key as it went down, in white keys, or NaN if that cannot be said. */
  private static float nearest(List<Sample> samples, boolean right) {
    float[] sum = new float[5];
    int count = 0;
    for (Sample s : samples) {
      if (s.right != right || s.keys == null || s.keys.length != 5 || s.dtMs < AT_FROM_MS || s.dtMs > AT_TO_MS) continue;
      boolean whole = true;
      for (float k : s.keys) whole &= !Float.isNaN(k) && !Float.isInfinite(k);
      if (!whole) continue;
      for (int f = 0; f < 5; f++) sum[f] += s.keys[f];
      count++;
    }
    if (count < MIN_AT) return Float.NaN;
    float near = Float.MAX_VALUE;
    for (int f = 0; f < 5; f++) near = Math.min(near, Math.abs(sum[f] / count));
    return near;
  }

  /** 0 for the left hand, 1 for the right, or -1 where the place of the hands does not settle it. */
  private static int handAtKey(float[] near) {
    boolean left = !Float.isNaN(near[0]), right = !Float.isNaN(near[1]);
    if (!left && !right) return -1;
    int hand = !right || (left && near[0] <= near[1]) ? 0 : 1;
    float mine = near[hand], other = near[1 - hand];
    if (mine > AT_KEYS) return -1;
    // With the other hand out of view it might be the one playing, right beside this one.
    if (Float.isNaN(other)) return mine <= ALONE_KEYS ? hand : -1;
    return other - mine >= APART_KEYS ? hand : -1;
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
