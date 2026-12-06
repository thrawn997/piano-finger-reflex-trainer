package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class StudioKeysTest {
  private static final float HOVER = StudioKeys.WHITE_TOP + .020f, DOWN = StudioKeys.WHITE_TOP - .008f;

  private final List<String> events = new ArrayList<>();
  private final StudioKeys.Listener listener = new StudioKeys.Listener() {
    @Override public void onKeyDown(int semitone, boolean right, int finger) {
      events.add("down " + semitone + (right ? " R" : " L") + finger);
    }
    @Override public void onKeyUp(int semitone) { events.add("up " + semitone); }
  };

  /** A right hand with every fingertip parked far above the board, except the index finger. */
  private static float[] index(float x, float y, float z) {
    float[] tips = new float[15];
    for (int f = 0; f < 5; f++) { tips[f * 3] = .30f; tips[f * 3 + 1] = .20f; tips[f * 3 + 2] = .05f; }
    tips[3] = x; tips[4] = y; tips[5] = z;
    return tips;
  }

  @Test public void keysAreWhereTheModelsPutThem() {
    assertEquals(-.299f, StudioKeys.whiteX(0), 1e-4f);
    assertEquals(.299f, StudioKeys.whiteX(13), 1e-4f);
    assertEquals(0, StudioKeys.keyAt(StudioKeys.whiteX(0), .05f));
    assertEquals(23, StudioKeys.keyAt(StudioKeys.whiteX(13), .05f));
    assertEquals(12, StudioKeys.keyAt(StudioKeys.whiteX(7), .05f));
    // Between C and D, behind the front of the black keys, is C sharp; in front of it is still C or D.
    float between = StudioKeys.whiteX(0) + StudioKeys.PITCH / 2;
    assertEquals(1, StudioKeys.keyAt(between, -.03f));
    assertEquals(0, StudioKeys.keyAt(between - .002f, .05f));
    assertEquals(2, StudioKeys.keyAt(between + .002f, .05f));
    // There is no black key between E and F, or between B and C.
    assertEquals(4, StudioKeys.keyAt(StudioKeys.whiteX(2) + StudioKeys.PITCH / 2 - .001f, -.03f));
    assertEquals(5, StudioKeys.keyAt(StudioKeys.whiteX(2) + StudioKeys.PITCH / 2 + .001f, -.03f));
    assertEquals(12, StudioKeys.keyAt(StudioKeys.whiteX(6) + StudioKeys.PITCH / 2 + .001f, -.03f));
    // Off the ends and off the front there is nothing.
    assertEquals(-1, StudioKeys.keyAt(.40f, 0f));
    assertEquals(-1, StudioKeys.keyAt(0f, .12f));
    assertEquals(-1, StudioKeys.keyAt(0f, -.12f));
  }

  @Test public void everyKeyHasAPlace() {
    int whites = 0;
    for (int s = 0; s < StudioKeys.KEY_COUNT; s++) {
      float z = StudioKeys.isWhite(s) ? .05f : -.03f;
      assertEquals(s, StudioKeys.keyAt(StudioKeys.keyX(s), z));
      if (StudioKeys.isWhite(s)) assertEquals(s, StudioKeys.semitoneOfWhite(StudioKeys.whiteIndex(s)));
      if (StudioKeys.isWhite(s)) whites++;
    }
    assertEquals(StudioKeys.WHITE_COUNT, whites);
  }

  @Test public void aTapPlaysTheKeyOnceAndLetsItGo() {
    StudioKeys keys = new StudioKeys();
    float x = StudioKeys.whiteX(2);
    keys.hand(true, true, index(x, HOVER, .05f), listener);
    assertTrue(events.isEmpty());
    keys.hand(true, true, index(x, DOWN, .05f), listener);
    keys.hand(true, true, index(x, DOWN - .002f, .05f), listener);
    assertEquals(Arrays.asList("down 4 R2"), events);
    assertEquals(1, keys.down());
    // Just above the surface is not yet a release, so a wobble does not play the key twice.
    keys.hand(true, true, index(x, StudioKeys.WHITE_TOP + .003f, .05f), listener);
    keys.hand(true, true, index(x, DOWN, .05f), listener);
    assertEquals(1, events.size());
    keys.hand(true, true, index(x, HOVER, .05f), listener);
    assertEquals(Arrays.asList("down 4 R2", "up 4"), events);
    keys.hand(true, true, index(x, DOWN, .05f), listener);
    assertEquals(3, events.size());
  }

  @Test public void aFingerAlreadyInTheKeysMustLiftFirst() {
    StudioKeys keys = new StudioKeys();
    // The board appears around a resting hand: nothing sounds until the finger has been lifted.
    keys.hand(true, true, index(0f, DOWN, .05f), listener);
    keys.hand(true, true, index(0f, DOWN, .05f), listener);
    assertTrue(events.isEmpty());
    keys.hand(true, true, index(0f, HOVER, .05f), listener);
    keys.hand(true, true, index(0f, DOWN, .05f), listener);
    assertEquals(1, events.size());
  }

  @Test public void slidingAlongTheKeysPlaysNoGlissando() {
    StudioKeys keys = new StudioKeys();
    keys.hand(true, true, index(StudioKeys.whiteX(3), HOVER, .05f), listener);
    for (int i = 0; i <= 20; i++) {
      keys.hand(true, true, index(StudioKeys.whiteX(3) + i * .01f, DOWN, .05f), listener);
    }
    assertEquals(Arrays.asList("down 5 R2", "up 5"), events);
  }

  @Test public void brushingSidewaysAgainstARaisedBlackKeyIsSilent() {
    StudioKeys keys = new StudioKeys();
    float between = StudioKeys.keyX(1);
    float y = StudioKeys.WHITE_TOP + .009f;
    keys.hand(false, true, index(between, y, .05f), listener);
    keys.hand(false, true, index(between, y, -.03f), listener);
    assertTrue(events.isEmpty());
    keys.hand(false, true, index(between, StudioKeys.BLACK_TOP + .01f, -.03f), listener);
    keys.hand(false, true, index(between, y, -.03f), listener);
    assertEquals(Arrays.asList("down 1 L2"), events);
  }

  @Test public void enteringFromUnderneathOrOffTheEdgeRequiresAnotherLift() {
    StudioKeys keys = new StudioKeys();
    float x = StudioKeys.whiteX(0);
    keys.hand(true, true, index(x, HOVER, .05f), listener);
    keys.hand(true, true, index(x, -.10f, .05f), listener);
    keys.hand(true, true, index(x, DOWN, .05f), listener);
    keys.hand(true, true, index(x, HOVER, .05f), listener);
    keys.hand(true, true, index(x, HOVER, .15f), listener);
    keys.hand(true, true, index(x, DOWN, .05f), listener);
    assertTrue(events.isEmpty());
  }

  @Test public void blackKeysPlayFromHigherUp() {
    StudioKeys keys = new StudioKeys();
    float x = StudioKeys.keyX(1);
    // A fingertip level with the white key tops is already well into a black key.
    keys.hand(false, true, index(x, StudioKeys.BLACK_TOP + .02f, -.03f), listener);
    keys.hand(false, true, index(x, StudioKeys.BLACK_TOP - .005f, -.03f), listener);
    assertEquals(Arrays.asList("down 1 L2"), events);
  }

  @Test public void aLostHandLetsGo() {
    StudioKeys keys = new StudioKeys();
    keys.hand(true, true, index(0f, HOVER, .05f), listener);
    keys.hand(true, true, index(0f, DOWN, .05f), listener);
    keys.hand(true, false, new float[15], listener);
    assertEquals(2, events.size());
    assertEquals(0, keys.down());
    // Seen again still pressed in: no second note until it lifts.
    keys.hand(true, true, index(0f, DOWN, .05f), listener);
    assertEquals(2, events.size());
  }

  @Test public void twoFingersOnOneKeySoundItOnce() {
    StudioKeys keys = new StudioKeys();
    float[] tips = index(0.01f, HOVER, .05f);
    tips[6] = 0.02f; tips[7] = HOVER; tips[8] = .05f;
    keys.hand(true, true, tips, listener);
    tips[4] = DOWN; tips[7] = DOWN;
    keys.hand(true, true, tips, listener);
    assertEquals(1, events.size());
    tips[4] = HOVER;
    keys.hand(true, true, tips, listener);
    assertEquals(1, events.size());
    tips[7] = HOVER;
    keys.hand(true, true, tips, listener);
    assertEquals(2, events.size());
  }

  @Test public void aHandUnderTheBoardPlaysNothing() {
    StudioKeys keys = new StudioKeys();
    keys.hand(true, true, index(0f, HOVER, .05f), listener);
    keys.hand(true, true, index(0f, -.20f, .05f), listener);
    assertTrue(events.isEmpty());
  }

  @Test public void aSmallerBoardKeepsTheSameTouchDistances() {
    StudioKeys keys = new StudioKeys();
    keys.setScale(.5f);
    // At half size the fourth white key is half as far from the middle and its top half as high.
    float x = StudioKeys.whiteX(10) * .5f, top = StudioKeys.WHITE_TOP * .5f;
    keys.hand(true, true, index(x, top + .010f, .02f), listener);
    keys.hand(true, true, index(x, top - .002f, .02f), listener);
    assertTrue(events.isEmpty());
    keys.hand(true, true, index(x, top - .004f, .02f), listener);
    assertEquals(Arrays.asList("down " + StudioKeys.semitoneOfWhite(10) + " R2"), events);
  }

  /** A hand as place() wants it: wrist, then five fingertips at one height, the four fingers centred on tipsX. */
  private static float[] hand(float wristX, float wristZ, float tipsX, float tipsZ, float y) {
    float[] h = new float[18];
    h[0] = wristX; h[1] = y; h[2] = wristZ;
    for (int f = 1; f <= 5; f++) { h[f * 3] = tipsX + (f - 3.5f) * .02f; h[f * 3 + 1] = y; h[f * 3 + 2] = tipsZ; }
    return h;
  }

  @Test public void theBoardGoesUnderTwoHands() {
    // Sitting facing -z, hands 30 cm apart at chest height, fingers pointing away.
    float[] at = StudioKeys.place(hand(-.15f, -.30f, -.15f, -.45f, 1.0f), hand(.15f, -.30f, .15f, -.45f, 1.0f), 1f);
    assertNotNull(at);
    assertEquals(0f, at[0], 1e-3f);
    // The fingertips land on the front part of the white keys, so the middle of the board is further away.
    assertEquals(-.45f - StudioKeys.PLAY_LINE, at[2], 1e-3f);
    assertEquals(1.0f + .008f - StudioKeys.WHITE_TOP, at[1], 1e-4f);
    assertEquals(0f, at[3], 1e-3f);
  }

  @Test public void theBoardTurnsWithThePlayer() {
    // The same pose turned a quarter turn to the left: now facing -x.
    float[] left = hand(-.30f, .15f, -.45f, .15f, 1.0f), right = hand(-.30f, -.15f, -.45f, -.15f, 1.0f);
    // hand() spreads fingers along x; for this pose they are all at one x, which is fine for the sum.
    float[] at = StudioKeys.place(left, right, 1f);
    assertNotNull(at);
    assertEquals(Math.PI / 2, at[3], .15);
    assertTrue(at[0] < -.45f);
  }

  @Test public void oneHandIsEnoughAndNoneIsNot() {
    assertNull(StudioKeys.place(null, null, 1f));
    float[] broken = hand(0f, 0f, 0f, -.15f, 1f);
    broken[7] = Float.NaN;
    assertNotNull(StudioKeys.place(broken, null, 1f));
    broken[0] = Float.NaN;
    assertNull(StudioKeys.place(broken, null, 1f));
    float[] at = StudioKeys.place(null, hand(.1f, -.30f, .1f, -.45f, .9f), .66f);
    assertNotNull(at);
    assertEquals(.1f, at[0], 1e-3f);
    assertEquals(0f, at[3], 1e-3f);
    assertFalse(Float.isNaN(at[1]));
  }

  @Test public void placedKeysSitJustAboveTheRestingFingers() {
    float scale = .66f;
    float[] left = hand(-.15f, -.30f, -.15f, -.45f, 1.0f), right = hand(.15f, -.30f, .15f, -.45f, 1.0f);
    float[] at = StudioKeys.place(left, right, scale);
    StudioKeys keys = new StudioKeys();
    keys.setScale(scale);
    // In the board's frame the resting fingertips are 8 mm under the white key tops, so nothing plays...
    float[] tips = new float[15];
    for (int f = 0; f < 5; f++) {
      tips[f * 3] = right[(f + 1) * 3] - at[0];
      tips[f * 3 + 1] = right[(f + 1) * 3 + 1] - at[1];
      tips[f * 3 + 2] = right[(f + 1) * 3 + 2] - at[2];
    }
    keys.hand(true, true, tips, listener);
    assertTrue(events.isEmpty());
    // ...until a finger lifts and comes back down.
    tips[4] += .03f;
    keys.hand(true, true, tips, listener);
    tips[4] -= .03f;
    keys.hand(true, true, tips, listener);
    assertEquals(1, events.size());
    assertTrue(events.get(0).startsWith("down "));
  }
}
