package com.pianoreflex.trainer;

/**
 * The spatial studio's two-octave keyboard as plain numbers: where each key sits on the board, and
 * which keys a set of fingertips is holding down. It knows nothing of Android or XR, so the touch
 * rules can be checked with ordinary tests.
 *
 * <p>Positions are in the board's own frame, in metres at the size the models were drawn: x runs
 * to the right along the keys, y is up, z runs towards the player. Keys are named by semitone,
 * 0 for the lowest C up to 23 for the highest B.
 */
public final class StudioKeys {
  public static final int WHITE_COUNT = 14;
  public static final int KEY_COUNT = 24;
  /** Distance from one white key to the next. */
  public static final float PITCH = .046f;
  public static final float WHITE_HALF_WIDTH = .022f, WHITE_HALF_LENGTH = .0915f, WHITE_TOP = .011f;
  public static final float BLACK_HALF_WIDTH = .013f, BLACK_TOP = .032f;
  /** A black key sits this far right of, above and behind the white key on its left. */
  public static final float BLACK_DX = PITCH / 2, BLACK_DY = .019f, BLACK_DZ = -.034f;
  /** The black keys end here; in front of this line there are only white keys. */
  public static final float BLACK_FRONT = BLACK_DZ + .0575f;
  private static final int[] WHITE_SEMITONE = {0, 2, 4, 5, 7, 9, 11};

  /** How far, in real millimetres, a fingertip must sink below a key top to play it. */
  static final float PRESS_MM = 3f;
  /** A held key is let go once the fingertip is this far above the key top. */
  static final float RELEASE_MM = 6f;
  /** A fingertip must first be seen this far above the keys before it can play one. */
  static final float ARM_MM = 4f;
  /** A fingertip further below the key tops than this is under the board, not playing it. */
  static final float DEEP_MM = 45f;
  /** A held key forgives the fingertip wandering this far past its edge. */
  static final float SLACK_MM = 6f;

  /** Told when a key goes down under a fingertip and when the last fingertip leaves it. */
  public interface Listener {
    /** @param finger 1 for the thumb to 5 for the little finger. */
    void onKeyDown(int semitone, boolean right, int finger);
    void onKeyUp(int semitone);
  }

  private final int[] held = new int[10];
  private final int[] armedKey = new int[10];
  private final int[] holders = new int[KEY_COUNT];
  private float scale = 1f;

  public StudioKeys() {
    java.util.Arrays.fill(held, -1);
    java.util.Arrays.fill(armedKey, -1);
  }

  /** How much bigger than drawn the board is shown. Touch distances stay the same real size. */
  public void setScale(float scale) { this.scale = scale > 0 ? scale : 1f; }

  public static boolean isWhite(int semitone) { return whiteIndex(semitone) >= 0; }

  /** Which white key, counted from the left, a semitone is, or -1 for a black key. */
  public static int whiteIndex(int semitone) {
    int in = Math.floorMod(semitone, 12);
    for (int i = 0; i < 7; i++) if (WHITE_SEMITONE[i] == in) return Math.floorDiv(semitone, 12) * 7 + i;
    return -1;
  }

  public static int semitoneOfWhite(int whiteIndex) { return whiteIndex / 7 * 12 + WHITE_SEMITONE[whiteIndex % 7]; }

  /** Whether the white key at this index has a black key on its right. */
  public static boolean hasBlack(int whiteIndex) { int degree = whiteIndex % 7; return degree != 2 && degree != 6; }

  public static float whiteX(int whiteIndex) { return (whiteIndex - (WHITE_COUNT - 1) / 2f) * PITCH; }

  /** Middle of a key along the board. */
  public static float keyX(int semitone) {
    int white = whiteIndex(semitone);
    return white >= 0 ? whiteX(white) : whiteX(whiteIndex(semitone - 1)) + BLACK_DX;
  }

  public static float keyTop(int semitone) { return isWhite(semitone) ? WHITE_TOP : BLACK_TOP; }

  /** The key under a point on the board, or -1 off the keys. Black keys win where they cover a white one. */
  public static int keyAt(float x, float z) { return keyAt(x, z, 0f); }

  private static int keyAt(float x, float z, float slack) {
    if (z < -WHITE_HALF_LENGTH - slack || z > WHITE_HALF_LENGTH + slack) return -1;
    float across = x / PITCH + WHITE_COUNT / 2f;
    if (across < -slack / PITCH || across > WHITE_COUNT + slack / PITCH) return -1;
    int white = Math.max(0, Math.min(WHITE_COUNT - 1, (int) Math.floor(across)));
    if (z <= BLACK_FRONT) {
      // The black key on either side of this white key may reach over the point.
      for (int left = white - 1; left <= white; left++) {
        if (left < 0 || !hasBlack(left)) continue;
        if (Math.abs(x - (whiteX(left) + BLACK_DX)) <= BLACK_HALF_WIDTH) return semitoneOfWhite(left) + 1;
      }
    }
    return semitoneOfWhite(white);
  }

  private static boolean within(int semitone, float x, float z, float slack) {
    boolean white = isWhite(semitone);
    if (Math.abs(x - keyX(semitone)) > (white ? PITCH / 2 : BLACK_HALF_WIDTH) + slack) return false;
    return z >= -WHITE_HALF_LENGTH - slack && z <= (white ? WHITE_HALF_LENGTH : BLACK_FRONT) + slack;
  }

  /**
   * Takes one hand's five fingertips, thumb first, as x, y, z triples in the board's frame at its
   * shown size (real metres), and reports the keys that went down or came up because of them.
   * A fingertip that could not be seen is NaN. Pass {@code tracked} false when the hand is lost.
   */
  public void hand(boolean right, boolean tracked, float[] tips, Listener listener) {
    float press = PRESS_MM / 1000f, release = RELEASE_MM / 1000f, arm = ARM_MM / 1000f;
    float deep = DEEP_MM / 1000f, slack = SLACK_MM / 1000f / scale;
    for (int f = 0; f < 5; f++) {
      int tip = (right ? 5 : 0) + f;
      float x = tracked ? tips[f * 3] / scale : Float.NaN, y = tracked ? tips[f * 3 + 1] : Float.NaN;
      float z = tracked ? tips[f * 3 + 2] / scale : Float.NaN;
      if (Float.isNaN(x) || Float.isNaN(y) || Float.isNaN(z)) {
        // An unseen finger lets go, and has to be seen above the keys again before it plays.
        let(tip, listener);
        armedKey[tip] = -1;
        continue;
      }
      int now = held[tip];
      if (now >= 0) {
        float depth = keyTop(now) * scale - y;
        if (!within(now, x, z, slack)) {
          // Slid off sideways: no glissando, the finger has to lift before it plays again.
          let(tip, listener);
          armedKey[tip] = -1;
        } else if (depth < -release) {
          let(tip, listener);
          armedKey[tip] = keyAt(x, z);
        } else if (depth > deep) {
          let(tip, listener);
          armedKey[tip] = -1;
        }
        continue;
      }
      int under = keyAt(x, z);
      float depth = (under < 0 ? WHITE_TOP : keyTop(under)) * scale - y;
      // The lift belongs to the surface beneath the finger. Sliding sideways from a white
      // key onto a higher black one, or coming up through the board, is not a tap.
      if (under < 0 || under != armedKey[tip] || depth >= deep) armedKey[tip] = -1;
      if (under >= 0 && depth < -arm) {
        armedKey[tip] = under;
      } else if (under >= 0 && armedKey[tip] == under && depth > press && depth < deep) {
        armedKey[tip] = -1;
        held[tip] = under;
        if (holders[under]++ == 0) listener.onKeyDown(under, right, f + 1);
      }
    }
  }

  private void let(int tip, Listener listener) {
    int key = held[tip];
    if (key < 0) return;
    held[tip] = -1;
    if (--holders[key] == 0) listener.onKeyUp(key);
  }

  /** Lets every key go, for when the keyboard is hidden or moved. Fingers must lift before playing again. */
  public void releaseAll(Listener listener) {
    for (int tip = 0; tip < held.length; tip++) {
      let(tip, listener);
      armedKey[tip] = -1;
    }
  }

  /** Where the fingertips should land on the white keys, measured from the middle of the board towards the player. */
  static final float PLAY_LINE = .045f;
  /** The key tops are put this far above the lowest fingertip, so tapping down from a hover plays them. */
  static final float REST_ABOVE_MM = 8f;

  /**
   * Works out where to put the board so the keys lie under the player's hands. Each hand is its
   * wrist followed by its five fingertips, thumb first, as x, y, z triples with y up, or null if
   * that hand is not in view. Gives the board's middle and the angle to turn it about the upright
   * axis, as {x, y, z, radians}, or null when no hand is usable.
   *
   * <p>With both hands in view the keyboard runs along the line from the left hand to the right;
   * with one, it lies square to the way the fingers point.
   */
  public static float[] place(float[] left, float[] right, float scale) {
    float[] l = canPlace(left) ? left : null, r = canPlace(right) ? right : null;
    if (l == null && r == null) return null;
    float cx = 0, cz = 0, fx = 0, fz = 0, low = Float.MAX_VALUE;
    int hands = 0;
    float[][] centres = new float[2][];
    for (float[] h : new float[][]{l, r}) {
      if (h == null) { hands++; continue; }
      float mx = 0, mz = 0;
      int count = 0;
      for (int f = 1; f <= 5; f++) {
        if (!jointVisible(h, f)) continue;
        low = Math.min(low, h[f * 3 + 1]);
        if (f > 1) { mx += h[f * 3]; mz += h[f * 3 + 2]; count++; }
      }
      mx /= count;
      mz /= count;
      float dx = mx - h[0], dz = mz - h[2], len = (float) Math.hypot(dx, dz);
      if (len > 1e-4f) { fx += dx / len; fz += dz / len; }
      centres[hands++] = new float[]{mx, mz};
    }
    int seen = (l == null ? 0 : 1) + (r == null ? 0 : 1);
    for (float[] c : centres) if (c != null) { cx += c[0] / seen; cz += c[1] / seen; }
    if (seen == 2) {
      float rx = centres[1][0] - centres[0][0], rz = centres[1][1] - centres[0][1], apart = (float) Math.hypot(rx, rz);
      if (apart >= .10f) {
        // Square to the line between the hands, on the side the fingers point to.
        float px = rz / apart, pz = -rx / apart;
        if (px * fx + pz * fz < 0) { px = -px; pz = -pz; }
        fx = px; fz = pz;
      }
    }
    float flen = (float) Math.hypot(fx, fz);
    if (flen < 1e-4f) { fx = 0; fz = -1; } else { fx /= flen; fz /= flen; }
    float yaw = (float) Math.atan2(-fx, -fz);
    return new float[]{
        cx + fx * PLAY_LINE * scale, low + REST_ABOVE_MM / 1000f - WHITE_TOP * scale, cz + fz * PLAY_LINE * scale, yaw};
  }

  /** A wrist and one forward fingertip establish position and direction even when other fingers are hidden. */
  static boolean canPlace(float[] hand) {
    if (hand == null || hand.length < 18 || !jointVisible(hand, 0)) return false;
    for (int finger = 2; finger <= 5; finger++) if (jointVisible(hand, finger)) return true;
    return false;
  }

  private static boolean jointVisible(float[] hand, int joint) {
    int i = joint * 3;
    return Float.isFinite(hand[i]) && Float.isFinite(hand[i + 1]) && Float.isFinite(hand[i + 2]);
  }

  /** How many keys are down right now. */
  public int down() {
    int n = 0;
    for (int h : holders) if (h > 0) n++;
    return n;
  }
}
