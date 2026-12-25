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

  /**
   * On the glasses, four alignments of one full-sized keyboard by two fingertips came out at 0.97 to
   * 1.00 of full size. Keys that near full size are full-sized keys, and are taken so about their middle.
   */
  @Test fun keysMeasuredNearlyFullSizeAreTakenAsFullSizeAboutTheirMiddle() {
    val narrow = KeyboardSpan.measure(GuidePoint(48, Vector3(.005f, .8f, -.5f)), GuidePoint(72, Vector3(.324f, .81f, -.5f)))!!
    assertEquals(.97f, narrow.keyScale, .001f)
    val taken = narrow.fullSized()
    assertEquals(1f, taken.keyScale, .0001f)
    // The middle C is where it was, and the Cs are an octave of full-sized keys either side of it.
    assertEquals(narrow.at(35).x, taken.at(35).x, .00001f)
    assertEquals(.1645f - .1645f, taken.ends.first.tip.x, .00001f)
    assertEquals(.329f, taken.ends.second.tip.x, .00001f)
    assertEquals(.8f, taken.ends.first.tip.y, .00001f)
    assertEquals(.81f, taken.ends.second.tip.y, .00001f)
    assertEquals(narrow.first to narrow.last, taken.first to taken.last)

    // Full-sized already, or plainly smaller keys: left as measured.
    assertSame(span, span.fullSized())
    val mini = KeyboardSpan.measure(GuidePoint(48, Vector3(0f, .8f, -.5f)), GuidePoint(72, Vector3(.28f, .8f, -.5f)))!!
    assertEquals(.851f, mini.keyScale, .001f)
    assertSame(mini, mini.fullSized())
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

  @Test fun everyFurtherHoldOfTheTwoCsBringsThemNearerToTheKeys() {
    val chance = java.util.Random(7)
    fun off(point: GuidePoint, along: Float, across: Float) =
      GuidePoint(point.midi, point.tip + Vector3((chance.nextGaussian() * across).toFloat(), (chance.nextGaussian() * across).toFloat(), (chance.nextGaussian() * along).toFloat()))
    // How far the lower C is out along the keys after so many holds, over many rows of them. These keys run along Z.
    val out = FloatArray(6)
    var whole = 0
    while (whole < 300) {
      val held = HeldCs()
      val row = List(out.size) { held.add(off(low, .002f, .004f), off(high, .002f, .004f), 5_000L * it).first.tip.z - low.tip.z }
      if (held.count < out.size) continue
      whole++
      for ((i, z) in row.withIndex()) out[i] += kotlin.math.abs(z) / 300
    }
    assertTrue(out.joinToString(), out[1] < .8f * out[0] && out[3] < .6f * out[0] && out[5] < .5f * out[0])
  }

  @Test fun aRowOfHoldsEndsWhereTheKeyboardWasMovedOrSomeTimeWentBy() {
    fun moved(by: Vector3) = GuidePoint(low.midi, low.tip + by) to GuidePoint(high.midi, high.tip + by)
    val held = HeldCs()
    held.add(low, high, 0)
    moved(Vector3(.012f, .004f, .006f)).let { (l, h) -> held.add(l, h, 8_000) }
    assertEquals("a fingertip further up the key, and a little beside it, is the same keyboard", 2, held.count)
    // A centimetre along the keys is a keyboard that was moved. The hold stands alone.
    val aside = moved(Vector3(0f, 0f, .014f))
    val alone = held.add(aside.first, aside.second, 12_000)
    assertEquals(1, held.count)
    assertEquals(aside.first.tip, alone.first.tip)
    assertEquals(aside.second.tip, alone.second.tip)
    held.add(aside.first, aside.second, 12_000 + HeldCs.ROW_MS)
    assertEquals(2, held.count)
    held.add(aside.first, aside.second, 12_001 + 2 * HeldCs.ROW_MS)
    assertEquals("much later", 1, held.count)
    held.add(GuidePoint(60, aside.first.tip), GuidePoint(84, aside.second.tip), 13_000 + 2 * HeldCs.ROW_MS)
    assertEquals("other keys", 1, held.count)
    held.clear()
    assertEquals(0, held.count)
  }

  @Test fun threePointBlackKeyCalibrationCancelsLargeDepthOffsetPreservesGoodTwoCsAndCentersLaterally() {
    // Standard horizontal piano along +X, keys facing +Z (back = -Z), true Z = -0.500.
    // Across published keyboards (DIN 8995, Fatar TP/8O & TP/9S, Roland GO:KEYS 3, Fatar TP/40GH),
    // the black-key front fingertip lands 49-59 mm behind Z = 0 (midpoint BLACK_FRONT_DEPTH = 54 mm).
    val fSharpX = KeyShape.PIANO.tail(6) * KeyboardSpan.FULL_SIZE_PITCH
    val fSharp = GuidePoint(54, Vector3(fSharpX, .80f + KeyboardSpan.BLACK_STEP_UP, -.554f))

    // Good two Cs (already at z = -0.500, or within +-DEPTH_DEADZONE = +-10 mm across keyboard geometries)
    // keep their two-point front-edge depth undisturbed while still refining lateral centering.
    for (kbdDepth in listOf(.049f, .053f, .059f)) {
      val goodC3 = GuidePoint(48, Vector3(-.006f, .80f, -.500f))
      val goodC5 = GuidePoint(72, Vector3(.329f - .006f, .80f, -.500f))
      val black = GuidePoint(54, Vector3(fSharpX, .80f + KeyboardSpan.BLACK_STEP_UP, -.500f - kbdDepth))
      val kept = KeyboardSpan.measure(goodC3, goodC5, black)!!
      assertEquals(3, kept.calibratedPoints)
      assertEquals(0f, kept.pitchDeg, .001f)
      assertEquals("depth ${kbdDepth * 1000} mm stays inside deadzone", -.500f, kept.ends.first.tip.z, .0005f)
      // Lateral error (+6 mm on black key) shifts the line by +2 mm (1/3 weighted 3-point average).
      assertEquals(-.004f, kept.ends.first.tip.x, .0005f)
    }

    // Large forward offset: two Cs landed 25 mm too far in front (-0.475) -> depth = 79 mm (+25 mm past 54 mm),
    // soft-deadzone shifts back by 25 - 10 = 15 mm from -0.475 to -0.490.
    val fwdC3 = GuidePoint(48, Vector3(-.006f, .80f, -.475f))
    val fwdC5 = GuidePoint(72, Vector3(.329f - .006f, .80f, -.475f))
    val refined = KeyboardSpan.measure(fwdC3, fwdC5, fSharp)!!
    assertEquals(3, refined.calibratedPoints)
    assertEquals(0f, refined.pitchDeg, .001f)
    assertEquals(-.490f, refined.ends.first.tip.z, .0005f)
    assertEquals(-.490f, refined.ends.second.tip.z, .0005f)
    assertEquals(-.004f, refined.ends.first.tip.x, .0005f)

    // Opposite case: two Cs held 25 mm too far back (-0.525) -> depth = 29 mm (-25 mm from 54 mm),
    // soft-deadzone shifts forward by 15 mm from -0.525 to -0.510.
    val backC3 = GuidePoint(48, Vector3(0f, .80f, -.525f))
    val backC5 = GuidePoint(72, Vector3(.329f, .80f, -.525f))
    val shiftedForward = KeyboardSpan.measure(backC3, backC5, fSharp)!!
    assertEquals(-.510f, shiftedForward.ends.first.tip.z, .0005f)
  }

  @Test fun threePointCalibrationIgnoresRealisticFlatHeightNoiseAndAppliesBoundedPlanePitchTilt() {
    val c3 = GuidePoint(48, Vector3(0f, .80f, -.500f))
    val c5 = GuidePoint(72, Vector3(.329f, .80f, -.500f))
    val fSharpX = KeyShape.PIANO.tail(6) * KeyboardSpan.FULL_SIZE_PITCH

    // Realistic single-point height noise (+10 mm above expected 11.5 mm, matching the recorded XREAL
    // sessions' +-10 mm vertical spread) stays inside the 12 mm deadzone -> strictly level!
    val noisyFlat = KeyboardSpan.measure(c3, c5, GuidePoint(54, Vector3(fSharpX, .8215f, -.554f)))!!
    assertEquals(0f, noisyFlat.pitchDeg, .0001f)
    assertEquals(1f, (noisyFlat.plane * Vector3.Up).y, .0001f)

    // Pronounced keyboard tilt (+17 mm extra rise above expected 11.5 mm -> 5 mm past 12 mm deadzone -> ~5.3 deg pitch).
    val tilted = KeyboardSpan.measure(c3, c5, GuidePoint(54, Vector3(fSharpX, .8285f, -.554f)))!!
    assertTrue("positive upward back pitch (${tilted.pitchDeg})", tilted.pitchDeg in 4.5f..6f)
    val backVec = tilted.plane * Vector3.Forward
    assertTrue("back vector rises with keyboard tilt", backVec.y > .07f && backVec.z < -.99f)
    // Light pose inherits the tilted keyboard plane.
    assertEquals(tilted.plane, tilted.lightPose(60)!!.rotation)

    // Short measured depth (white Cs held far back) floors the lever arm at BLACK_FRONT_DEPTH so it
    // never amplifies vertical noise into a steeper angle than normal depth.
    val shortDepth = KeyboardSpan.measure(c3, c5, GuidePoint(54, Vector3(fSharpX, .8285f, -.524f)))!!
    assertEquals(tilted.pitchDeg, shortDepth.pitchDeg, .01f)

    // Extreme rise still clamps safely at MAX_PITCH_DEG (6 deg).
    val extreme = KeyboardSpan.measure(c3, c5, GuidePoint(54, Vector3(fSharpX, .840f, -.554f)))!!
    assertEquals(KeyboardSpan.MAX_PITCH_DEG, extreme.pitchDeg, .001f)
  }

  @Test fun threePointCalibrationWithRealisticRecordedNoiseDoesNotMakeTheGuideWorseThanTwoPoints() {
    // Extract empirical (along, height, depth) fingertip residuals in metres directly from the two
    // recorded XREAL sessions in src/test/resources, via the same KeyboardLearner pipeline the app uses.
    val empiricalNoise = mutableListOf<FloatArray>()
    for (resource in listOf("/hand-at-key-presses.csv", "/finger-at-key-presses.csv")) {
      val marks = RecordedPress.read(resource).mapNotNull { it.mark() }
      val learner = KeyboardLearner()
      for ((white, tip) in marks) learner.saw(white, tip)
      val line = learner.line!!
      for ((white, tip) in marks) {
        val off = line.from(white.toFloat(), tip)
        if (kotlin.math.abs(off[0]) <= .6f && kotlin.math.abs(off[1]) <= .020f && kotlin.math.abs(off[2]) <= .050f) {
          empiricalNoise.add(floatArrayOf(off[0] * line.pitch, off[1], off[2]))
        }
      }
    }
    assertTrue("expected real recorded fingertip residuals, got ${empiricalNoise.size}", empiricalNoise.size >= 25)

    // Four published keyboard profiles: (name, true black-key tip depth from Z=0 in m, true vertical step in m).
    // DIN 8995 acoustic, Fatar TP/8O & TP/9S, Roland GO:KEYS 3, Fatar TP/40GH hammer action.
    data class KeyboardProfile(val name: String, val blackDepth: Float, val blackStep: Float, val keyScale: Float = 1f)
    val profiles = listOf(
      KeyboardProfile("DIN 8995", .049f, .0125f),
      KeyboardProfile("Fatar TP/8O & TP/9S", .052f, .0105f),
      KeyboardProfile("Roland GO:KEYS 3", .053f, .0110f),
      KeyboardProfile("Fatar TP/40GH", .059f, .0120f),
      KeyboardProfile("Mini 17 mm keys", .054f * (.017f / .0235f), .0115f * (.017f / .0235f), .017f / .0235f),
    )
    val blackMidis = intArrayOf(49, 51, 54, 56, 58, 61, 63, 66, 68, 70)

    fun evaluate(profile: KeyboardProfile, whiteDepthBias: Float, trials: Int = 600): Triple<Float, Float, Float> {
      val rng = java.util.Random(13_2026L)
      val pitch = KeyboardSpan.FULL_SIZE_PITCH * profile.keyScale
      val spanWidth = 14f * pitch
      val midX = spanWidth / 2f
      val gateBack = .100f * profile.keyScale
      var sum2Front = 0.0; var sum3Front = 0.0
      var sum2Gate = 0.0; var sum3Gate = 0.0
      var sumAbsTilt = 0.0
      repeat(trials) {
        val n1 = empiricalNoise[rng.nextInt(empiricalNoise.size)]
        val n2 = empiricalNoise[rng.nextInt(empiricalNoise.size)]
        val nb = empiricalNoise[rng.nextInt(empiricalNoise.size)]
        val midi = blackMidis[rng.nextInt(blackMidis.size)]
        val blackX = (Math.floorDiv(midi - 48, 12) * 7 + KeyShape.PIANO.tail(Math.floorMod(midi, 12))) * pitch
        // True horizontal keyboard along +X at y = 0.80, z = -0.50 (back is -Z).
        val c3 = GuidePoint(48, Vector3(n1[0], .80f + n1[1], -.50f - whiteDepthBias - n1[2]))
        val c5 = GuidePoint(72, Vector3(spanWidth + n2[0], .80f + n2[1], -.50f - whiteDepthBias - n2[2]))
        val black = GuidePoint(midi, Vector3(blackX + nb[0], .80f + profile.blackStep + nb[1], -.50f - profile.blackDepth - nb[2]))
        val two = KeyboardSpan.measure(c3, c5) ?: return@repeat
        val three = KeyboardSpan.measure(c3, c5, black) ?: two

        fun errSq(span: KeyboardSpan, backDist: Float): Double {
          val mid = span.at(35) + span.standBack * backDist
          val dx = (mid.x - midX).toDouble()
          val dy = (mid.y - .80f).toDouble()
          val dz = (mid.z - (-.50f - backDist)).toDouble()
          return dx * dx + dy * dy + dz * dz
        }
        sum2Front += errSq(two, 0f); sum3Front += errSq(three, 0f)
        sum2Gate += errSq(two, gateBack); sum3Gate += errSq(three, gateBack)
        sumAbsTilt += kotlin.math.abs(three.pitchDeg)
      }
      val rms2F = kotlin.math.sqrt(sum2Front / trials).toFloat() * 1000f
      val rms3F = kotlin.math.sqrt(sum3Front / trials).toFloat() * 1000f
      val rms2G = kotlin.math.sqrt(sum2Gate / trials).toFloat() * 1000f
      val rms3G = kotlin.math.sqrt(sum3Gate / trials).toFloat() * 1000f
      val meanTilt = (sumAbsTilt / trials).toFloat()
      assertTrue("${profile.name} (bias ${whiteDepthBias * 1000} mm): 3-pt front RMS ($rms3F mm) should not exceed 2-pt ($rms2F mm)",
        rms3F <= rms2F)
      assertTrue("${profile.name} (bias ${whiteDepthBias * 1000} mm): 3-pt gate RMS ($rms3G mm) should not exceed 2-pt ($rms2G mm)",
        rms3G <= rms2G)
      return Triple(rms2F - rms3F, rms2G - rms3G, meanTilt)
    }

    for (profile in profiles) {
      // Well-placed two Cs: 3-point never degrades front or black-key/gate accuracy, and stays level.
      val (_, _, meanTilt) = evaluate(profile, whiteDepthBias = 0f)
      assertTrue("${profile.name}: mean false tilt ($meanTilt deg) should stay under 0.5 deg", meanTilt < .5f)
      // Large front/back offset on the two Cs (only on full-size profiles): 3-point clearly improves over 2-point.
      if (profile.keyScale == 1f) {
        val (fwdGainF, fwdGainG, _) = evaluate(profile, whiteDepthBias = -.018f)
        assertTrue("${profile.name} 18 mm forward bias: expected >= 4 mm improvement (got front $fwdGainF, gate $fwdGainG)",
          fwdGainF >= 4f && fwdGainG >= 4f)
        val (backGainF, backGainG, _) = evaluate(profile, whiteDepthBias = .020f)
        assertTrue("${profile.name} 20 mm back bias: expected >= 4 mm improvement (got front $backGainF, gate $backGainG)",
          backGainF >= 4f && backGainG >= 4f)
      }
    }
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

    // Seated player sightline (eyes 37 cm above keys, 30 cm in front): the foot of the console clears the top of the card at the keys.
    val flat = KeyboardSpan.measure(GuidePoint(48, Vector3(0f, .80f, -.50f)), GuidePoint(72, Vector3(.329f, .80f, -.50f)))!!
    val cardTopUp = (flat.promptPose.translation.y - .80f) + RealPianoGuide.CARD_HEIGHT / 2f
    val dockBottomUp = (flat.standPose.translation.y - .80f) - SpatialDock.HEIGHT / 2f * kotlin.math.cos(Math.toRadians(26.0)).toFloat()
    assertTrue("the foot of the console ($dockBottomUp m) clears the card at the keys ($cardTopUp m)", dockBottomUp > cardTopUp)
  }

  @Test fun blackKeyGuideCueAndMarkerLandOnMatchingBlackKeysBetweenTheTwoCs() {
    val flat = KeyboardSpan.measure(GuidePoint(48, Vector3(0f, .80f, -.50f)), GuidePoint(72, Vector3(.329f, .80f, -.50f)))!!
    assertEquals(listOf(54, 66), GuideCue.Black(6).midis(flat))
    assertEquals(listOf(49, 61), GuideCue.Black(1).midis(flat))
    assertEquals(listOf(66), GuideCue.SingleMidi(66).midis(flat))
    assertTrue(GuideCue.SingleMidi(73).midis(flat).isEmpty())

    val fSharpMarker = flat.markerAtMidi(54)
    assertEquals(KeyShape.PIANO.tail(6) * KeyboardSpan.FULL_SIZE_PITCH, fSharpMarker.x, .0002f)
    assertEquals(.80f + KeyboardSpan.BLACK_STEP_UP + .018f, fSharpMarker.y, .0002f)
    assertEquals(-.50f - KeyboardSpan.BLACK_FRONT_DEPTH, fSharpMarker.z, .0002f)
  }

  @Test fun aHandAtRestInViewIsNotTakenForTheOneOnTheFirstC() {
    val pitch = KeyboardSpan.FULL_SIZE_PITCH
    // The right index finger holds each C in turn; the left hand rests in the lap, lower and nearer.
    val onC3 = GuidePoint(48, Vector3(0f, .80f, -.50f))
    val lap = GuidePoint(48, Vector3(-.20f, .62f, -.30f))
    val onC5 = GuidePoint(72, Vector3(14 * pitch, .80f, -.50f))
    val lapLater = GuidePoint(72, Vector3(-.20f, .62f, -.30f))
    // The lower hand was guessed for the first C: the second C puts that right.
    val pair = KeyboardSpan.pair(listOf(lap, onC3), listOf(lapLater, onC5))!!
    assertSame(onC3, pair.first)
    assertSame(onC5, pair.second)
    assertEquals(1f, pair.third.keyScale, .001f)
    // Left on the lower C and right on the higher, each hand staying where it was: still those two.
    val stayed = KeyboardSpan.pair(listOf(onC3), listOf(GuidePoint(72, onC3.tip), onC5))!!
    assertSame(onC5, stayed.second)
    // Nothing that measures as keys: no pair, and the log says how far apart they were.
    assertNull(KeyboardSpan.pair(listOf(lap), listOf(lapLater)))
    assertTrue(KeyboardSpan.spacing(listOf(lap), listOf(onC5)).contains("mm a key"))
  }
}
