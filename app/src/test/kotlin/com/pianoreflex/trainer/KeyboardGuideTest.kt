package com.pianoreflex.trainer

import androidx.xr.runtime.math.Quaternion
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

  @Test fun aPanelStoodUprightByTheDeviceIsLeantBackTheWayItWasTurned() {
    // Upright and turned 30 degrees, as the device leaves what has been moved by hand.
    val upright = Quaternion.fromEulerAngles(0f, 30f, 0f)
    val leant = KeyboardSpan.leaning(upright)
    val before = upright * Vector3.Backward
    val after = leant * Vector3.Backward
    // It faces up at the player by the same lean as everything else at the piano, turned as it was.
    assertEquals(kotlin.math.sin(Math.toRadians(KeyboardSpan.LEAN.toDouble())).toFloat(), after.y, .001f)
    assertEquals(kotlin.math.atan2(before.x, before.z), kotlin.math.atan2(after.x, after.z), .001f)
    // Already leant, it stays as it is; and so does what is turned like the panel at the keys.
    assertTrue(leant.dot(KeyboardSpan.leaning(leant)).let { it * it } > .99999f)
    val across = Vector3(.3f, 0f, -.2f)
    assertTrue(KeyboardSpan.facing(across).dot(KeyboardSpan.leaning(KeyboardSpan.level(across))).let { it * it } > .99999f)
    // Lying flat it has no way it is turned to keep, and is left alone.
    val flat = Quaternion.fromEulerAngles(-90f, 0f, 0f)
    assertEquals(flat, KeyboardSpan.leaning(flat))
  }

  @Test fun aSingleOctaveOrMiniKeyboardCanBeAligned() {
    assertNotNull(KeyboardSpan.measure(low, GuidePoint(60, low.tip + Vector3(.119f, 0f, 0f))))
  }

  @Test fun limitIsTwoOctavesEvenWhenTheLongerDistanceIsAccurate() {
    assertNull(KeyboardSpan.measure(low, GuidePoint(84, low.tip + Vector3(.4935f, 0f, 0f))))
  }

  @Test fun lowPromptAndStrikeLocationsFollowThePianoWhenItTurns() {
    val label = span.promptPose
    assertEquals(.415f, label.translation.x, .0001f) // Behind the keys at this piano's orientation.
    assertEquals(.829f, label.translation.y, .0001f)
    assertEquals((low.tip.z + high.tip.z) / 2, label.translation.z, .0001f)
    val normal = label.rotation * Vector3.Backward
    assertTrue(normal.y > .5f && normal.x < -.7f)
    val white = span.strikePose(60)!!.translation
    val black = span.strikePose(61)!!.translation
    // Where C sharp is, which is not over the crack between C and D but 2.3 mm to the left of it.
    assertEquals(white.z + .0235f * KeyShape.PIANO.tail(1), black.z, .0001f)
    assertEquals(.0235f / 2 - .0023f, black.z - white.z, .0001f)
    assertTrue(black.x > white.x && black.y > white.y)
    // F sharp is to the left of its crack too, by 3.4 mm, G sharp is over its own, and B flat to the right.
    val f = span.strikePose(65)!!.translation.z
    assertEquals(.0235f / 2 - .0034f, span.strikePose(66)!!.translation.z - f, .0001f)
    assertEquals(.0235f * 1.5f, span.strikePose(68)!!.translation.z - f, .0001f)
    assertEquals(.0235f * 2.5f + .0034f, span.strikePose(70)!!.translation.z - f, .0001f)
  }

  @Test fun aPlayedKeyIsMarkedPastTheTwoCsButOnlyAsFarAgainAsTheyAreApart() {
    // The keys carry on in the same line: a wrong note an octave above the higher C still shows where it was played.
    assertEquals(low.tip.z - .0235f, span.strikePose(47)!!.translation.z, .0001f)
    assertEquals(high.tip.z + .0235f * 7, span.strikePose(84)!!.translation.z, .0001f)
    assertEquals(high.tip.z + .0235f * 14, span.lightPose(96)!!.translation.z, .0001f)
    assertEquals(low.tip.z - .0235f * 14, span.lightPose(24)!!.translation.z, .0001f)
    // Further than that the two fingertips are too short a ruler, and a mark on the wrong key would mislead.
    for (far in listOf(23, 97, 127, 128, -1)) {
      assertFalse(span.reaches(far))
      assertNull(span.strikePose(far))
      assertNull(span.lightPose(far))
    }
    val octave = KeyboardSpan.measure(GuidePoint(60, low.tip), GuidePoint(72, low.tip + Vector3(.1645f, 0f, 0f)))!!
    assertTrue(octave.reaches(48) && octave.reaches(84))
    assertFalse(octave.reaches(47) || octave.reaches(85))
    // The pointers to keys still keep between the two Cs.
    assertTrue(GuideCue.Single(27).keys(span).isEmpty())
  }

  @Test fun theLightForAPlayedKeyLiesLevelOnTheMeasuredLineAtTheSizeOfTheKeys() {
    val white = span.lightPose(60)!!
    assertEquals(.3f, white.translation.x, .0001f)
    assertEquals(.755f + .005f, white.translation.y, .0001f)
    assertEquals((low.tip.z + high.tip.z) / 2, white.translation.z, .0001f)
    // Flat on the keys, running along them, with its far end away from the player (+X at this piano).
    val up = white.rotation * Vector3.Up
    val along = white.rotation * Vector3.Right
    val away = white.rotation * Vector3.Forward
    assertEquals(1f, up.y, .0001f)
    assertEquals(1f, along.z, .0001f)
    assertEquals(1f, away.x, .0001f)
    // A black key's light is placed where the key is between its neighbours; its model carries the step back and up.
    val black = span.lightPose(61)!!
    assertEquals(white.translation.z + .0235f * KeyShape.PIANO.tail(1), black.translation.z, .0001f)
    assertEquals(white.translation.x, black.translation.x, .0001f)
    assertEquals(white.rotation, black.rotation)
    // Full-sized keys take the lights as drawn; mini keys shrink them to fit.
    assertEquals(1f, span.keyScale, .001f)
    val mini = KeyboardSpan.measure(low, GuidePoint(60, low.tip + Vector3(.119f, 0f, 0f)))!!
    assertEquals(.017f / .0235f, mini.keyScale, .001f)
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

  @Test fun aPointIsMeasuredAlongTheKeyboardInWhiteKeysFromTheKeyThatWasPlayed() {
    // On the first C itself, then one key and three keys to its right; height and depth make no difference.
    assertEquals(0f, span.keysFrom(48, low.tip.x, low.tip.z), .001f)
    assertEquals(-1f, span.keysFrom(50, low.tip.x, low.tip.z), .001f)
    assertEquals(3f, span.keysFrom(48, low.tip.x + .2f, low.tip.z + .0235f * 3), .001f)
    // A black key lies between its white neighbours, C sharp a little nearer the C, and the line carries on past the two Cs.
    assertEquals(-KeyShape.PIANO.tail(1), span.keysFrom(49, low.tip.x, low.tip.z), .001f)
    assertEquals(-.403f, span.keysFrom(49, low.tip.x, low.tip.z), .001f)
    assertEquals(14f + 7f, span.keysFrom(36, high.tip.x, high.tip.z), .001f)
  }

  @Test fun aPointIsMeasuredAboveAndBehindTheKeysAsTheyAreHeldDown() {
    // On the first C itself, where the fingertip that measured it held the key down.
    assertArrayEquals(floatArrayOf(0f, 0f), span.aside(28, low.tip), .001f)
    // Half a key above it and two keys further from the player; below and in front count the other way.
    assertArrayEquals(floatArrayOf(.5f, 2f), span.aside(28, low.tip + Vector3(.047f, .01175f, 0f)), .001f)
    assertArrayEquals(floatArrayOf(-1f, -1f), span.aside(28, low.tip + Vector3(-.0235f, -.0235f, 0f)), .001f)
    // Along the keys it is the same everywhere: the line rises with them, here a centimetre in two octaves.
    assertArrayEquals(floatArrayOf(0f, 0f), span.aside(28, high.tip), .001f)
    assertArrayEquals(floatArrayOf(0f, 0f), span.aside(42, low.tip), .001f)
    // The same measure as keys found from the playing give, so a fingertip can be judged by either.
    val step = (high.tip - low.tip) / 14f
    val found = KeyboardLearner.Line(low.tip - step * 28f, step, 28, 42, 8)
    val tip = Vector3(.318f, .741f, -.77f)
    val off = found.from(33f, tip)
    assertArrayEquals(floatArrayOf(off[1] / found.pitch, off[2] / found.pitch), span.aside(33, tip), .001f)
    assertEquals(off[0], span.keysFrom(57, tip.x, tip.z), .001f)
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
    // The one furthest from the middle of them is left out, and the rest are averaged.
    repeat(5) { hold.sample(Vector3(it * .001f, 1f, 0f), 1010) }
    assertEquals(.0015f, hold.center()!!.x, .00001f)
  }

  @Test fun oneFrameWithTheFingertipSomewhereElseDoesNotSpoilAHold() {
    val hold = IndexHold(1000)
    repeat(2) { hold.sample(Vector3(.001f, 1f, 0f), 1010) }
    hold.sample(Vector3(.04f, 1.02f, 0f), 1010)
    repeat(2) { hold.sample(Vector3(.001f, 1f, 0f), 1010) }
    assertEquals(Vector3(.001f, 1f, 0f), hold.center())
  }

  @Test fun staleLostOrMovingFingertipRequiresANewPress() {
    for ((point, at) in listOf(null to 1010L, Vector3.Zero to 800L)) {
      val hold = IndexHold(1000)
      repeat(4) { hold.sample(Vector3.Zero, 1000) }
      hold.sample(point, at)
      assertNull(hold.center())
    }
    // A finger on its way somewhere is not one frame out: no four of its samples are together.
    val moving = IndexHold(1000)
    repeat(5) { moving.sample(Vector3(it * .004f, 0f, 0f), 1010) }
    assertNull(moving.center())
    // Nor are two frames out of five somewhere else.
    val twice = IndexHold(1000)
    repeat(3) { twice.sample(Vector3.Zero, 1010) }
    repeat(2) { twice.sample(Vector3(.03f, 0f, 0f), 1010) }
    assertNull(twice.center())
  }

  @Test fun threePointBlackKeyCalibrationCancelsFrontEdgeDepthOffsetAndCentersLaterally() {
    // Standard horizontal piano along +X, keys facing +Z (back = -Z).
    // Suppose the user's two C holds landed 15 mm too far in front (+Z) and 6 mm too far left (-X).
    val c3 = GuidePoint(48, Vector3(-.006f, .80f, -.485f))
    val c5 = GuidePoint(72, Vector3(.329f - .006f, .80f, -.485f))
    // True F#3 (MIDI 54) front tip sits 48 mm behind the true z = -0.500 line (so at z = -0.548),
    // laterally at KeyShape.PIANO.tail(6) * 0.0235, and 12 mm higher at y = 0.812.
    val fSharpX = KeyShape.PIANO.tail(6) * KeyboardSpan.FULL_SIZE_PITCH
    val fSharp = GuidePoint(54, Vector3(fSharpX, .812f, -.548f))
    val refined = KeyboardSpan.measure(c3, c5, fSharp)!!
    assertEquals(3, refined.calibratedPoints)
    assertEquals(0f, refined.pitchDeg, .001f)
    // Depth error (+15 mm too far forward) is cancelled: origin shifts back from -0.485 to -0.500!
    assertEquals(-.500f, refined.ends.first.tip.z, .0005f)
    assertEquals(-.500f, refined.ends.second.tip.z, .0005f)
    // Lateral error (+6 mm on black key) shifts the line by +2 mm (1/3 weighted 3-point average).
    assertEquals(-.004f, refined.ends.first.tip.x, .0005f)

    // Opposite case: two Cs held 15 mm too far back (-0.515) -> origin shifts forward to -0.500!
    val backC3 = GuidePoint(48, Vector3(0f, .80f, -.515f))
    val backC5 = GuidePoint(72, Vector3(.329f, .80f, -.515f))
    val shiftedForward = KeyboardSpan.measure(backC3, backC5, fSharp)!!
    assertEquals(-.500f, shiftedForward.ends.first.tip.z, .0005f)
  }

  @Test fun threePointCalibrationIgnoresFlatNoiseAndAppliesBoundedPlanePitchTilt() {
    val c3 = GuidePoint(48, Vector3(0f, .80f, -.500f))
    val c5 = GuidePoint(72, Vector3(.329f, .80f, -.500f))
    val fSharpX = KeyShape.PIANO.tail(6) * KeyboardSpan.FULL_SIZE_PITCH

    // Small single-point height noise (+4 mm above expected 12 mm) stays inside the 5 mm deadzone -> strictly level!
    val noisyFlat = KeyboardSpan.measure(c3, c5, GuidePoint(54, Vector3(fSharpX, .816f, -.548f)))!!
    assertEquals(0f, noisyFlat.pitchDeg, .0001f)
    assertEquals(1f, (noisyFlat.plane * Vector3.Up).y, .0001f)

    // Genuinely tilted keyboard (+10 mm extra rise over 52 mm depth -> ~5 mm past deadzone -> ~5.5 deg pitch).
    val tilted = KeyboardSpan.measure(c3, c5, GuidePoint(54, Vector3(fSharpX, .822f, -.552f)))!!
    assertTrue("positive upward back pitch", tilted.pitchDeg in 4.5f..6f)
    val backVec = tilted.plane * Vector3.Forward
    assertTrue("back vector rises with keyboard tilt", backVec.y > .07f && backVec.z < -.99f)
    // Light pose inherits the tilted keyboard plane.
    assertEquals(tilted.plane, tilted.lightPose(60)!!.rotation)

    // Extreme rise still clamps safely at MAX_PITCH_DEG (6 deg).
    val extreme = KeyboardSpan.measure(c3, c5, GuidePoint(54, Vector3(fSharpX, .840f, -.548f)))!!
    assertEquals(KeyboardSpan.MAX_PITCH_DEG, extreme.pitchDeg, .001f)
  }

  @Test fun threePointCalibrationRejectsInvalidBlackKeysOrOutOfRangePositions() {
    val c3 = GuidePoint(48, Vector3(0f, .80f, -.500f))
    val c5 = GuidePoint(72, Vector3(.329f, .80f, -.500f))
    val fSharpX = KeyShape.PIANO.tail(6) * KeyboardSpan.FULL_SIZE_PITCH
    // White key, black key outside span, in front of white line, too deep, laterally far, or NaN all fail cleanly.
    for (bad in listOf(
      GuidePoint(53, Vector3(fSharpX, .812f, -.548f)),
      GuidePoint(46, Vector3(-KeyboardSpan.FULL_SIZE_PITCH, .812f, -.548f)),
      GuidePoint(73, Vector3(.340f, .812f, -.548f)),
      GuidePoint(54, Vector3(fSharpX, .812f, -.505f)),
      GuidePoint(54, Vector3(fSharpX, .812f, -.660f)),
      GuidePoint(54, Vector3(fSharpX + .035f, .812f, -.548f)),
      GuidePoint(54, Vector3(fSharpX, .900f, -.548f)),
      GuidePoint(54, Vector3(Float.NaN, .812f, -.548f)),
    )) assertNull("should reject $bad", KeyboardSpan.measure(c3, c5, bad))
  }

  @Test fun rotatedKeyboardPlaneTiltHasZeroRollAndStandClearsPromptCardSightline() {
    // Use the rotated (-90 deg yaw) keyboard from class fixtures and tilt it upward toward the back (+X).
    val tilted = KeyboardSpan.measure(low, high, pitchDeg = 5f)!!
    val along = tilted.plane * Vector3.Right
    val away = tilted.plane * Vector3.Forward
    val normal = tilted.plane * Vector3.Up
    assertEquals("no roll along the keys", 0f, along.y, .0001f)
    assertEquals(1f, along.z, .0001f)
    assertTrue("away rises cleanly along +X and +Y", away.x > .99f && away.y > .08f && kotlin.math.abs(away.z) < .001f)
    assertTrue("surface normal tilts toward player (-X)", normal.x < -.08f && normal.y > .99f)

    // Seated player sightline (eyes 37 cm above keys, 30 cm in front): Mini Dock lower pill bar clears the Play card top.
    val flat = KeyboardSpan.measure(GuidePoint(48, Vector3(0f, .80f, -.50f)), GuidePoint(72, Vector3(.329f, .80f, -.50f)))!!
    val cardTopUp = (flat.promptPose.translation.y - .80f) + RealPianoGuide.CARD_HEIGHT / 2f
    val underOffset = SpatialDock.HEIGHT / 2f + SpatialDock.ORBITER_GAP + SpatialDock.UNDER_HEIGHT
    val dockBottomUp = (flat.standPose.translation.y - .80f) - underOffset * kotlin.math.cos(Math.toRadians(26.0)).toFloat()
    assertTrue("mini dock bottom ($dockBottomUp m) clears Play card top ($cardTopUp m)", dockBottomUp > cardTopUp)
  }
}
