package com.pianoreflex.trainer

import androidx.xr.runtime.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class KeyboardGuideTest {
  // A two-octave keyboard rotated in the room; the second C is slightly higher than the first.
  private val low = GuidePoint(48, Vector3(.3f, .75f, -.9f))
  private val high = GuidePoint(72, Vector3(.3f, .76f, -.571f))
  private val span = KeyboardSpan.measure(low, high)!!

  @Test fun endpointsAndWhiteKeyCentresFollowTheMeasuredKeyboard() {
    assertEquals(28, span.first)
    assertEquals(42, span.last)
    val middle = span.markerAt(35)
    assertEquals(.3f, middle.x, .00001f)
    assertEquals(.755f + .018f, middle.y, .00001f)
    assertEquals((low.tip.z + high.tip.z) / 2, middle.z, .00001f)
    assertEquals(low.tip.z + .0235f * 3, span.markerAt(31).z, .00001f)
    assertEquals(listOf(28, 42), GuideCue.Endpoints.keys(span))
  }

  @Test fun theAlignmentCardSitsPastTheFingerAndFacesBackAlongIt() {
    // A finger pointing away from the player, who looks along -Z: the card is further away, higher, and faces +Z and up.
    val tip = Vector3(.1f, .8f, -.5f)
    val straight = KeyboardSpan.cardFor(tip, Vector3(.1f, .82f, -.38f))
    assertEquals(.1f, straight.translation.x, .0001f)
    assertEquals(-.575f, straight.translation.z, .0001f)
    assertEquals(.885f, straight.translation.y, .0001f)
    val normal = straight.rotation * Vector3.Backward
    assertTrue(normal.z > .7f && normal.y > .5f && kotlin.math.abs(normal.x) < .001f)
    // A finger pointing along +X turns the card with it.
    val turned = KeyboardSpan.cardFor(tip, Vector3(-.02f, .82f, -.5f))
    assertEquals(.175f, turned.translation.x, .0001f)
    assertTrue((turned.rotation * Vector3.Backward).x < -.7f)
    // With no wrist in view the card assumes the player faces the usual way.
    assertEquals(straight.translation, KeyboardSpan.cardFor(tip, null).translation)
    assertEquals(straight.translation, KeyboardSpan.cardFor(tip, Vector3(Float.NaN, Float.NaN, Float.NaN)).translation)
  }

  @Test fun aSingleOctaveOrMiniKeyboardCanBeAligned() {
    assertNotNull(KeyboardSpan.measure(low, GuidePoint(60, low.tip + Vector3(.119f, 0f, 0f))))
  }

  @Test fun limitIsTwoOctavesEvenWhenTheLongerDistanceIsAccurate() {
    assertNull(KeyboardSpan.measure(low, GuidePoint(84, low.tip + Vector3(.4935f, 0f, 0f))))
  }

  @Test fun lowPromptAndStrikeLocationsFollowThePianoWhenItTurns() {
    val label = span.promptPose
    assertEquals(.395f, label.translation.x, .0001f) // Behind the keys at this piano's orientation.
    assertEquals(.829f, label.translation.y, .0001f)
    assertEquals((low.tip.z + high.tip.z) / 2, label.translation.z, .0001f)
    val normal = label.rotation * Vector3.Backward
    assertTrue(normal.y > .5f && normal.x < -.7f)
    val white = span.strikePose(60)!!.translation
    val black = span.strikePose(61)!!.translation
    assertEquals(white.z + .0235f / 2, black.z, .0001f)
    assertTrue(black.x > white.x && black.y > white.y)
    assertNull(span.strikePose(47))
    assertNull(span.strikePose(73))
  }

  @Test fun aRunCanMoveInFromEitherEdgeWithoutRevealingAKey() {
    assertTrue(span.needsOtherOctave(span.last, 1))
    assertTrue(span.needsOtherOctave(span.first, -1))
    assertFalse(span.needsOtherOctave(35, 1))
    assertFalse(span.needsOtherOctave(35, -1))
    assertFalse(span.needsOtherOctave(43, 1))
  }

  @Test fun invalidCalibrationCannotCreateAGuide() {
    for (bad in listOf(
      GuidePoint(72, low.tip), GuidePoint(73, high.tip), GuidePoint(36, high.tip),
      GuidePoint(72, high.tip + Vector3(0f, .2f, 0f)), GuidePoint(72, Vector3(Float.NaN, 0f, 0f)),
      GuidePoint(72, low.tip + Vector3(2f, 0f, 0f))
    )) assertNull(KeyboardSpan.measure(low, bad))
  }

  @Test fun bothHandsOnlySeeKeysTheyCanStillPlay() {
    assertEquals(listOf(30, 37), GuideCue.Note(2, 0, -1).keys(span))
    assertEquals(listOf(37), GuideCue.Note(2, 0, 30).keys(span))
    assertTrue(GuideCue.Clear.keys(span).isEmpty())
  }

  @Test fun runStartsHaveSpaceAndSubsequentNotesKeepTheirExactOctave() {
    assertEquals(listOf(28, 35), GuideCue.Note(0, 4, -1).keys(span))
    assertEquals(listOf(35, 42), GuideCue.Note(0, -4, -1).keys(span))
    assertEquals(listOf(36), GuideCue.Single(36).keys(span))
    assertTrue(GuideCue.Single(43).keys(span).isEmpty())
  }

  @Test fun stablePressUsesMeanOfSamplesAndAllowsAStationaryTrackedHand() {
    val hold = IndexHold(1000)
    repeat(5) { hold.sample(Vector3(it * .001f, 1f, 0f), 1010) }
    assertEquals(.002f, hold.center()!!.x, .00001f)
  }

  @Test fun staleLostOrMovingFingertipRequiresANewPress() {
    for ((point, at) in listOf(null to 1010L, Vector3.Zero to 800L, Vector3(.03f, 0f, 0f) to 1010L)) {
      val hold = IndexHold(1000)
      repeat(4) { hold.sample(Vector3.Zero, 1000) }
      hold.sample(point, at)
      assertNull(hold.center())
    }
  }
}
