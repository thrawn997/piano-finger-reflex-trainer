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
 *
 * The place helps with the finger as well. Neighbouring fingers sit about a key apart, so when two
 * fingers of the hand went down together, the one over the key is the one that played it; and a
 * finger more than a key away did not, however far it fell.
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
  /**
   * In white keys, for the finger once the hand is known: a finger further from the key than
   * OWN_KEYS did not play it; of fingers that went down together, the one within ON_KEYS of the key
   * played it if the next is CLEAR_KEYS further off. A finger counts as having gone down with the
   * one that fell furthest when it fell at least SHARE as far.
   */
  static final float OWN_KEYS = 1.25f, ON_KEYS = .6f, CLEAR_KEYS = .5f, SHARE = .6f;
  /**
   * What it takes to tell a player they used the wrong finger: no other finger of the hand may be
   * more than CLOSER_KEYS nearer the key, and where the keys are not lined up the fall has to be
   * plainer than for merely naming the finger.
   */
  static final float CLOSER_KEYS = .25f, PLAIN_MM = 4f, PLAIN_RATIO = 2f;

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
    /** How far the named fingertip was from the played key, in white keys, to the right being positive; NaN where the keys are not lined up. */
    final float offKeys;
    /** True when the finger was settled by which one was over the key, two having gone down together. */
    final boolean byPlace;
    /** Whether the finger is plain enough to tell the player it was the wrong one. */
    final boolean plain;
    /**
     * What the fall alone says, both hands taken together and no heed paid to where the keys are:
     * the hand, the finger (1 to 5), how far it fell and whether that was ahead of every other. This
     * is what the keys are found from, so it must not lean on where they are thought to be.
     */
    final boolean fallRight, fallSure;
    final int fallFinger;
    final float fallMm;

    Verdict(boolean right, int finger, float fellMm, float nextMm) { this(right, finger, fellMm, nextMm, Float.NaN, Float.NaN, false); }
    Verdict(boolean right, int finger, float fellMm, float nextMm, float leftKeys, float rightKeys, boolean placed) {
      this(right, finger, fellMm, nextMm, leftKeys, rightKeys, placed, Float.NaN, false,
          // A finger seen falling somewhere else along the keyboard did not play this key, however far it fell.
          !(far(right ? rightKeys : leftKeys, AT_KEYS)) && ahead(fellMm, nextMm, SURE_MM, SURE_RATIO),
          ahead(fellMm, nextMm, PLAIN_MM, PLAIN_RATIO), right, finger, fellMm, ahead(fellMm, nextMm, SURE_MM, SURE_RATIO));
    }
    private Verdict(boolean right, int finger, float fellMm, float nextMm, float leftKeys, float rightKeys, boolean placed,
        float offKeys, boolean byPlace, boolean sure, boolean plain, boolean fallRight, int fallFinger, float fallMm, boolean fallSure) {
      this.right = right; this.finger = finger; this.fellMm = fellMm; this.nextMm = nextMm;
      this.leftKeys = leftKeys; this.rightKeys = rightKeys; this.placed = placed;
      this.offKeys = offKeys; this.byPlace = byPlace;
      this.sure = sure;
      this.plain = sure && plain;
      this.handSure = placed || sure;
      this.fallRight = fallRight; this.fallFinger = fallFinger; this.fallMm = fallMm; this.fallSure = fallSure;
    }

    /**
     * The same press with nothing about it taken as sure: for when the keys it was judged by are
     * themselves in doubt. What the fall alone says is left as it was.
     */
    Verdict unsure() {
      return new Verdict(right, finger, fellMm, nextMm, leftKeys, rightKeys, false, offKeys, false, false, false, fallRight, fallFinger, fallMm, fallSure);
    }
  }

  private static boolean ahead(float fellMm, float nextMm, float mm, float ratio) { return fellMm >= mm && fellMm >= nextMm * ratio; }

  private static boolean far(float keys, float limit) { return !Float.isNaN(keys) && Math.abs(keys) > limit; }

  private static boolean whole(float[] tips) {
    if (tips.length != 5) return false;
    for (float tip : tips) if (Float.isNaN(tip) || Float.isInfinite(tip)) return false;
    return true;
  }

  private FingerJudge() {}

  /** The finger that pressed, or null if neither hand was followed well enough to say. */
  static Verdict judge(List<Sample> samples) {
    float[][] falls = new float[2][];
    float[][] offs = new float[2][];
    float[] near = new float[2];
    for (int hand = 0; hand < 2; hand++) {
      offs[hand] = offsets(samples, hand == 1);
      near[hand] = Float.NaN;
      if (offs[hand] != null) {
        near[hand] = Float.MAX_VALUE;
        for (float off : offs[hand]) near[hand] = Math.min(near[hand], Math.abs(off));
      }
      List<Sample> mine = new ArrayList<>();
      // A moment with a fingertip missing says nothing of how any finger lay against the others.
      for (Sample s : samples) if (s.right == (hand == 1) && s.dtMs >= FROM_MS && s.dtMs <= TO_MS && whole(s.tipY)) mine.add(s);
      if (mine.size() < MIN_SAMPLES) continue;
      mine.sort((a, b) -> Integer.compare(a.dtMs, b.dtMs));
      falls[hand] = new float[5];
      for (int finger = 0; finger < 5; finger++) falls[hand][finger] = fall(mine, finger);
    }
    // By the fall alone, both hands together.
    int[] fell = furthest(falls, -1);
    if (fell == null) return null;
    float fallMm = falls[fell[0]][fell[1]] * 1000f;
    boolean fallSure = ahead(fallMm, next(falls, -1, fell) * 1000f, SURE_MM, SURE_RATIO);

    int placed = handAtKey(near);
    if (placed >= 0 && falls[placed] == null) placed = -1;
    // Once the place has named the hand, whatever the other hand did is beside the point.
    int[] pick = placed >= 0 ? furthest(falls, placed) : fell;
    int hand = pick[0], finger = pick[1];
    float[] off = offs[hand];
    float mm = falls[hand][finger] * 1000f, nextMm = next(falls, placed, pick) * 1000f;
    boolean sure, byPlace = false;
    if (off == null) {
      sure = ahead(mm, nextMm, SURE_MM, SURE_RATIO);
    } else if (ahead(mm, nextMm, SURE_MM, SURE_RATIO)) {
      // It fell ahead of every other. It still has to have been at the key to have played it.
      sure = Math.abs(off[finger]) <= (placed >= 0 ? OWN_KEYS : AT_KEYS);
    } else if (placed >= 0) {
      // Two or more went down together: of those, the one over the key, if only one was.
      int on = -1;
      float onOff = Float.MAX_VALUE, nextOff = Float.MAX_VALUE;
      for (int f = 0; f < 5; f++) {
        float went = falls[hand][f] * 1000f;
        if (went < SURE_MM || went < mm * SHARE) continue;
        float away = Math.abs(off[f]);
        if (away < onOff) { nextOff = onOff; onOff = away; on = f; } else if (away < nextOff) nextOff = away;
      }
      sure = on >= 0 && onOff <= ON_KEYS && nextOff - onOff >= CLEAR_KEYS;
      if (sure) {
        byPlace = true;
        finger = on;
        mm = falls[hand][on] * 1000f;
        nextMm = 0f;
        for (int f = 0; f < 5; f++) if (f != on) nextMm = Math.max(nextMm, falls[hand][f] * 1000f);
      }
    } else {
      sure = false;
    }
    boolean plain;
    if (off == null) {
      plain = ahead(mm, nextMm, PLAIN_MM, PLAIN_RATIO);
    } else {
      // Not if another finger of the hand was the one over the key.
      plain = true;
      for (int f = 0; f < 5; f++) plain &= f == finger || Math.abs(off[f]) >= Math.abs(off[finger]) - CLOSER_KEYS;
      if (placed < 0) plain &= ahead(mm, nextMm, PLAIN_MM, PLAIN_RATIO);
    }
    return new Verdict(hand == 1, finger + 1, mm, Math.max(0f, nextMm), near[0], near[1], placed >= 0,
        off == null ? Float.NaN : off[finger], byPlace, sure, plain, fell[0] == 1, fell[1] + 1, fallMm, fallSure);
  }

  /** The hand and finger that fell furthest, in one hand or (with -1) in either; null if no hand was followed. */
  private static int[] furthest(float[][] falls, int only) {
    int[] best = null;
    for (int hand = 0; hand < 2; hand++) {
      if (falls[hand] == null || (only >= 0 && hand != only)) continue;
      for (int finger = 0; finger < 5; finger++) {
        if (best == null || falls[hand][finger] > falls[best[0]][best[1]]) best = new int[]{hand, finger};
      }
    }
    return best;
  }

  /** How far the next finger fell after the one that fell furthest, in the same hands. */
  private static float next(float[][] falls, int only, int[] first) {
    float next = 0f;
    for (int hand = 0; hand < 2; hand++) {
      if (falls[hand] == null || (only >= 0 && hand != only)) continue;
      for (int finger = 0; finger < 5; finger++) {
        if (hand != first[0] || finger != first[1]) next = Math.max(next, falls[hand][finger]);
      }
    }
    return next;
  }

  /** How far along the keys each fingertip of a hand was from the played key as it went down, in white keys, or null if that cannot be said. */
  private static float[] offsets(List<Sample> samples, boolean right) {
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
    if (count < MIN_AT) return null;
    for (int f = 0; f < 5; f++) sum[f] /= count;
    return sum;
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
