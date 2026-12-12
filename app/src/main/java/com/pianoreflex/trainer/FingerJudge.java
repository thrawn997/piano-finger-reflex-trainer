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
 *
 * Where the keys were found from the playing, the height and the depth they are played at are known
 * as well as the way along, and that settles more. A finger held in front of the keys swings down as
 * its neighbour plays, further than the neighbour does, the key stopping the one and nothing the
 * other: so one fingertip alone at the key, down where a key is played, is the one that played it,
 * whichever fell furthest.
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
  /**
   * How much a distance towards the front or the back counts against one along the keys or up, in
   * telling how far a fingertip is from where a key is played: a key is long, and is played anywhere
   * along it.
   */
  static final float DEPTH_SHARE = .5f;
  /**
   * A finger that plays drags its neighbours down with it, the ring finger's most of all: they share
   * tendons and the muscles that move them. So where no finger went down plainly ahead of the others,
   * the guess goes, of those that went down together (SHARE as far as the furthest), to the one whose
   * own fall and this share of its neighbours' falls add up to most. Of two neighbours going down
   * alone together the one that fell further still wins. It is when a finger's neighbours on both
   * sides went down with it that the middle one is named, though one of them fell a little further.
   * The guess is only ever a guess: it is never told to the player as the finger, only written down.
   */
  static final float NEIGHBOUR_SHARE = .5f;

  /** One hand at one moment: when it was, relative to the note, and how high each fingertip was. */
  public static final class Sample {
    final int dtMs;
    final boolean right;
    /** Thumb to little finger, in metres, up being positive. */
    final float[] tipY;
    /** How far along the keyboard each fingertip is from the played key, in white keys; null where the keys are not lined up. */
    final float[] keys;
    /**
     * How far above where the played key is played each fingertip is, and how far behind it, in
     * white keys as well; null where only the way along the keys is known.
     */
    final float[] up, back;
    Sample(int dtMs, boolean right, float[] tipY) { this(dtMs, right, tipY, null); }
    Sample(int dtMs, boolean right, float[] tipY, float[] keys) { this(dtMs, right, tipY, keys, null, null); }
    Sample(int dtMs, boolean right, float[] tipY, float[] keys, float[] up, float[] back) {
      this.dtMs = dtMs; this.right = right; this.tipY = tipY; this.keys = keys; this.up = up; this.back = back;
    }
  }

  /** Where the fingertips of one hand were as the key went down. */
  private static final class Place {
    /** How far along the keys each was from the played key, in white keys, to the right being positive. */
    final float[] along = new float[5];
    /** How far each was from where the key is played, in white keys: along the keys only, or with the height and depth too. */
    final float[] far = new float[5];
    /** How far each was from the row of keys, in white keys: the height and depth without the way along. Nought where those are not known. */
    final float[] aside = new float[5];
    /** Whether the height and depth were known. */
    boolean whole;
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
    /**
     * How far each fingertip of the hand named was from where the key is played, thumb first, in
     * white keys; null where the keys are not lined up. Kept for the log.
     */
    final float[] farKeys;
    /**
     * True when the finger that fell furthest was passed over for another of the same hand, and was
     * not on the row of keys at all but in front of it, below it or above it: a finger held beside
     * the keys, whose fingertip says nothing of where they are. A finger that fell on the row, only
     * further along it than the key that sounded, is not passed off so: that is how keys that have
     * moved are noticed.
     */
    final boolean fellBeside;

    Verdict(boolean right, int finger, float fellMm, float nextMm) { this(right, finger, fellMm, nextMm, Float.NaN, Float.NaN, false); }
    Verdict(boolean right, int finger, float fellMm, float nextMm, float leftKeys, float rightKeys, boolean placed) {
      this(right, finger, fellMm, nextMm, leftKeys, rightKeys, placed, Float.NaN, false,
          // A finger seen falling somewhere else along the keyboard did not play this key, however far it fell.
          !(far(right ? rightKeys : leftKeys, AT_KEYS)) && ahead(fellMm, nextMm, SURE_MM, SURE_RATIO),
          ahead(fellMm, nextMm, PLAIN_MM, PLAIN_RATIO), right, finger, fellMm, ahead(fellMm, nextMm, SURE_MM, SURE_RATIO), null, false);
    }
    private Verdict(boolean right, int finger, float fellMm, float nextMm, float leftKeys, float rightKeys, boolean placed,
        float offKeys, boolean byPlace, boolean sure, boolean plain, boolean fallRight, int fallFinger, float fallMm, boolean fallSure,
        float[] farKeys, boolean fellBeside) {
      this.right = right; this.finger = finger; this.fellMm = fellMm; this.nextMm = nextMm;
      this.leftKeys = leftKeys; this.rightKeys = rightKeys; this.placed = placed;
      this.offKeys = offKeys; this.byPlace = byPlace;
      this.sure = sure;
      this.plain = sure && plain;
      this.handSure = placed || sure;
      this.fallRight = fallRight; this.fallFinger = fallFinger; this.fallMm = fallMm; this.fallSure = fallSure;
      this.farKeys = farKeys;
      this.fellBeside = fellBeside;
    }


    /**
     * The same press with nothing about it taken as sure: for when the keys it was judged by are
     * themselves in doubt. What the fall alone says is left as it was.
     */
    Verdict unsure() {
      return new Verdict(right, finger, fellMm, nextMm, leftKeys, rightKeys, false, offKeys, false, false, false, fallRight, fallFinger, fallMm, fallSure, farKeys, fellBeside);
    }
  }

  private static boolean ahead(float fellMm, float nextMm, float mm, float ratio) { return fellMm >= mm && fellMm >= nextMm * ratio; }

  private static boolean far(float keys, float limit) { return !Float.isNaN(keys) && Math.abs(keys) > limit; }

  private static boolean whole(float[] tips) {
    if (tips == null || tips.length != 5) return false;
    for (float tip : tips) if (Float.isNaN(tip) || Float.isInfinite(tip)) return false;
    return true;
  }

  private FingerJudge() {}

  /** The finger that pressed, or null if neither hand was followed well enough to say. */
  static Verdict judge(List<Sample> samples) {
    float[][] falls = new float[2][];
    Place[] places = new Place[2];
    float[] near = new float[2];
    for (int hand = 0; hand < 2; hand++) {
      places[hand] = place(samples, hand == 1);
      near[hand] = Float.NaN;
      if (places[hand] != null) {
        near[hand] = Float.MAX_VALUE;
        for (float off : places[hand].along) near[hand] = Math.min(near[hand], Math.abs(off));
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
    int[] top = placed >= 0 ? furthest(falls, placed) : fell;
    int hand = top[0], finger = top[1];
    Place at = places[hand];
    float[] fall = falls[hand];
    float nextMm = next(falls, placed, top) * 1000f;
    float mm = fall[finger] * 1000f;
    // Where the height and depth of the keys are known as well, a finger too far from where the key
    // is played to have played it takes no part, however far it fell: one held in front of the keys
    // swings down as its neighbour plays. Not so a finger that fell ahead of every other on the row
    // of keys itself. That one stands, to be believed or not by how far along it was: keys that have
    // moved since they were found look just like a finger playing the wrong one.
    boolean[] could = null;
    if (at != null && at.whole && placed >= 0 && !(ahead(mm, nextMm, SURE_MM, SURE_RATIO) && at.aside[finger] <= ON_KEYS)) {
      int best = -1;
      could = new boolean[5];
      for (int f = 0; f < 5; f++) {
        could[f] = at.far[f] <= OWN_KEYS;
        if (could[f] && (best < 0 || fall[f] > fall[best])) best = f;
      }
      if (best < 0) {
        could = null;
      } else {
        finger = best;
        mm = fall[finger] * 1000f;
        nextMm = 0f;
        for (int f = 0; f < 5; f++) if (could[f] && f != best) nextMm = Math.max(nextMm, fall[f] * 1000f);
      }
    }
    boolean sure, byPlace = false;
    // The one fingertip at the key, where the hand is known and so are the height and depth of the keys.
    int on = could != null ? alone(at.far, null) : -1;
    if (at == null) {
      sure = ahead(mm, nextMm, SURE_MM, SURE_RATIO);
    } else if (on >= 0 && on != finger) {
      // Another finger fell further, but beside the keys, or no further than the rest to speak of:
      // this one was at the key, alone.
      sure = byPlace = true;
      finger = on;
    } else if (ahead(mm, nextMm, SURE_MM, SURE_RATIO)) {
      // It fell ahead of every other. It still has to have been at the key to have played it.
      sure = at.far[finger] <= (placed >= 0 ? OWN_KEYS : AT_KEYS);
    } else if (on >= 0) {
      // It fell furthest, if not by much, and it alone was at the key.
      sure = byPlace = true;
    } else if (placed >= 0) {
      // Two or more went down together: of those, the one over the key, if only one was.
      boolean[] together = new boolean[5];
      for (int f = 0; f < 5; f++) together[f] = (could == null || could[f]) && fall[f] * 1000f >= SURE_MM && fall[f] * 1000f >= mm * SHARE;
      int over = alone(at.far, together);
      sure = byPlace = over >= 0;
      if (sure) finger = over;
    } else {
      sure = false;
    }
    // Left a guess, and no finger fell plainly ahead: the one its neighbours went down with.
    if (!sure && !ahead(mm, nextMm, SURE_MM, SURE_RATIO)) finger = dragging(fall, could);
    // Named though another finger of the hand fell further: by its place, then.
    if (sure && finger != top[1]) byPlace = true;
    mm = fall[finger] * 1000f;
    // What is told of the press counts every other finger again, those too far to have played as well.
    nextMm = finger != top[1] || byPlace ? others(fall, finger) : next(falls, placed, top) * 1000f;
    boolean plain;
    if (at == null) {
      plain = ahead(mm, nextMm, PLAIN_MM, PLAIN_RATIO);
    } else {
      // Not where it is named by its place without having been seen to go down with whichever fell
      // furthest, nor if another finger of the hand was the one over the key.
      plain = !byPlace || (mm >= SURE_MM && mm >= fall[top[1]] * 1000f * SHARE);
      for (int f = 0; f < 5; f++) plain &= f == finger || at.far[f] >= at.far[finger] - CLOSER_KEYS;
      if (placed < 0) plain &= ahead(mm, nextMm, PLAIN_MM, PLAIN_RATIO);
    }
    // The finger that fell furthest of all, passed over for another of its hand, and nowhere on the row of keys.
    boolean beside = sure && fallSure && could != null && fell[0] == hand && fell[1] != finger && at.aside[fell[1]] > ON_KEYS;
    return new Verdict(hand == 1, finger + 1, mm, Math.max(0f, nextMm), near[0], near[1], placed >= 0,
        at == null ? Float.NaN : at.along[finger], byPlace, sure, plain, fell[0] == 1, fell[1] + 1, fallMm, fallSure, at == null ? null : at.far, beside);
  }

  /**
   * The one finger at the key, of all five or of those marked: within ON_KEYS of it, and the next
   * nearest CLEAR_KEYS further off. -1 if none was, or more than one.
   */
  private static int alone(float[] far, boolean[] among) {
    int on = -1;
    float onFar = Float.MAX_VALUE, nextFar = Float.MAX_VALUE;
    for (int f = 0; f < 5; f++) {
      if (among != null && !among[f]) continue;
      if (far[f] < onFar) { nextFar = onFar; onFar = far[f]; on = f; } else if (far[f] < nextFar) nextFar = far[f];
    }
    return on >= 0 && onFar <= ON_KEYS && nextFar - onFar >= CLEAR_KEYS ? on : -1;
  }

  /** How far the finger of a hand that fell furthest fell, one finger left out, in millimetres. */
  private static float others(float[] falls, int but) {
    float most = 0f;
    for (int f = 0; f < 5; f++) if (f != but) most = Math.max(most, falls[f] * 1000f);
    return most;
  }

  /**
   * Of the fingers of a hand that went down together, and could have played where that is known, the
   * one whose fall with NEIGHBOUR_SHARE of the falls of its neighbours that went down too is the
   * most: the one that dragged the others down with it.
   */
  static int dragging(float[] falls, boolean[] could) {
    float most = 0f;
    for (int f = 0; f < 5; f++) if (could == null || could[f]) most = Math.max(most, falls[f]);
    boolean[] together = new boolean[5];
    for (int f = 0; f < 5; f++) together[f] = falls[f] >= most * SHARE;
    int best = -1;
    float bestScore = 0f;
    for (int f = 0; f < 5; f++) {
      if (!together[f] || (could != null && !could[f])) continue;
      float score = falls[f];
      if (f > 0 && together[f - 1]) score += NEIGHBOUR_SHARE * falls[f - 1];
      if (f < 4 && together[f + 1]) score += NEIGHBOUR_SHARE * falls[f + 1];
      if (best < 0 || score > bestScore) { best = f; bestScore = score; }
    }
    return best;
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

  /** Where each fingertip of a hand was from the played key as it went down, or null if that cannot be said. */
  private static Place place(List<Sample> samples, boolean right) {
    Place place = new Place();
    float[] up = new float[5], back = new float[5];
    int count = 0, deep = 0;
    for (Sample s : samples) {
      if (s.right != right || !whole(s.keys) || s.dtMs < AT_FROM_MS || s.dtMs > AT_TO_MS) continue;
      boolean all = whole(s.up) && whole(s.back);
      for (int f = 0; f < 5; f++) {
        place.along[f] += s.keys[f];
        if (all) { up[f] += s.up[f]; back[f] += s.back[f]; }
      }
      count++;
      if (all) deep++;
    }
    if (count < MIN_AT) return null;
    // The height and depth count only where every moment had them: a mean of some is a mean of another stretch of time.
    place.whole = deep == count;
    for (int f = 0; f < 5; f++) {
      place.along[f] /= count;
      float high = up[f] / count, behind = back[f] / count * DEPTH_SHARE;
      place.aside[f] = place.whole ? (float) Math.sqrt(high * high + behind * behind) : 0f;
      place.far[f] = (float) Math.sqrt(place.along[f] * place.along[f] + place.aside[f] * place.aside[f]);
    }
    return place;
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
