package com.pianoreflex.trainer

import androidx.xr.runtime.math.Vector3
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

/** Finding the keys of a real piano from the playing, on rounds recorded on XR glasses. */
class KeyboardLearnerTest {
  private val letters = RecordedPress.read("/hand-at-key-presses.csv")
  private val fingers = RecordedPress.read("/finger-at-key-presses.csv")

  // The two Cs the guide was lined up on by hand in the Letters round.
  private val byHand = KeyboardSpan.measure(
    GuidePoint(48, Vector3(.3046f, -.9131f, 2.8344f)), GuidePoint(72, Vector3(.2435f, -.9122f, 3.1533f)))!!

  /** Plays a recording to a learner, saying after how many presses the keys were first known. */
  private fun learn(presses: List<RecordedPress>, learner: KeyboardLearner = KeyboardLearner(), move: Vector3 = Vector3.Zero): Int {
    var known = -1
    for ((number, press) in presses.withIndex()) {
      val (white, tip) = press.mark() ?: continue
      learner.saw(white, tip + move)
      if (known < 0 && learner.line != null) known = number + 1
    }
    return known
  }

  @Test fun theKeysAreFoundPartWayThroughARoundWithNothingLinedUp() {
    val learner = KeyboardLearner()
    assertEquals(9, learn(letters, learner))
    val line = learner.line!!
    // A full-sized white key is 23.5 mm; the glasses measure this keyboard's a little under.
    assertEquals(.0235f, line.pitch, .0008f)
    assertTrue("$line", line.count >= 12 && line.low <= 28 && line.high >= 44)

    val other = KeyboardLearner()
    assertEquals(7, learn(fingers, other))
    assertEquals(.0235f, other.line!!.pitch, .0010f)
  }

  @Test fun theKeysFoundAreWhereTheHandHeldCsWere() {
    val learner = KeyboardLearner()
    learn(letters, learner)
    val line = learner.line!!
    val (low, high) = byHand.ends
    for (c in listOf(low, high)) {
      val off = line.from(StudioKeys.whiteIndex(c.midi).toFloat(), c.tip)
      assertTrue("C ${c.midi}: ${off.toList()}", abs(off[0]) < .5f && abs(off[1]) < .008f && abs(off[2]) < .012f)
    }
    // The same two Cs come out of it, to draw the guide by.
    val span = line.span()!!
    assertEquals(28, span.first)
    assertEquals(42, span.last)
    assertEquals(1f, span.keyScale, .04f)
    for (midi in 40..84) assertEquals("note $midi", 0f, line.keysFrom(midi, span.lightPose(midi)!!.translation.x, span.lightPose(midi)!!.translation.z), .001f)
  }

  @Test fun fromThenOnTheHandOverEachKeyIsNamedAsWellAsWithKeysLinedUpByHand() {
    val learner = KeyboardLearner()
    var named = 0
    for ((number, press) in letters.withIndex()) {
      learner.line?.let { line ->
        val verdict = press.judge { midi, x, z -> line.keysFrom(midi, x, z) }!!
        assertTrue("press $number told by where the hand was", verdict.placed)
        // In this round the left hand stayed below middle C and the right hand above it.
        assertEquals("press $number of note ${press.midi}", press.midi >= 60, verdict.right)
        named++
      }
      press.mark()?.let { (white, tip) -> learner.saw(white, tip) }
    }
    assertEquals(15, named)
  }

  @Test fun aFingerSeenFallingSomewhereElseDoesNotBendTheLine() {
    val clean = KeyboardLearner()
    learn(letters, clean)
    val learner = KeyboardLearner()
    for ((number, press) in letters.withIndex()) {
      val (white, tip) = press.mark() ?: continue
      learner.saw(white, tip)
      // Every third press, the other hand is also "seen" falling on that key from two hand-widths away.
      if (number % 3 == 0) learner.saw(white, tip + Vector3(.21f, .01f, -.05f))
    }
    val line = learner.line!!
    assertFalse(line.differsFrom(clean.line!!))
    assertEquals(clean.line!!.count, line.count)
  }

  @Test fun whenTheKeysTurnUpSomewhereElseTheLineIsDroppedAndFoundAgain() {
    val learner = KeyboardLearner()
    learn(letters, learner)
    val before = learner.line!!
    // The glasses lose their place: everything is now 40 cm to one side and a little lower.
    val moved = Vector3(.40f, -.03f, .10f)
    val changes = letters.mapNotNull { it.mark() }.map { (white, tip) -> learner.saw(white, tip + moved) }
    assertEquals(listOf(KeyboardLearner.Change.NONE, KeyboardLearner.Change.NONE, KeyboardLearner.Change.LOST), changes.take(3))
    assertEquals(1, changes.count { it == KeyboardLearner.Change.FOUND })
    assertTrue(changes.indexOf(KeyboardLearner.Change.FOUND) <= 8)
    val after = learner.line!!
    assertTrue(after.differsFrom(before))
    val off = after.from(35f, before.at(35f) + moved)
    assertTrue(off.toList().toString(), abs(off[0]) < .3f && abs(off[1]) < .006f && abs(off[2]) < .010f)
  }

  @Test fun oneOctaveDownAtTheKeyboardIsNoticedTheSameWay() {
    val learner = KeyboardLearner()
    learn(letters, learner)
    val before = learner.line!!
    // The keyboard's octave switch: the same keys now send notes an octave lower.
    for ((white, tip) in letters.mapNotNull { it.mark() }) learner.saw(white - 7, tip)
    val after = learner.line!!
    assertEquals(-7f, after.from(35f, before.at(35f))[0], .3f)
  }

  @Test fun aStrayFingertipAmongTheFirstFewDoesNoHarm() {
    val step = Vector3(.0232f, 0f, 0f)
    // A real press, then a finger of the other hand seen falling in the air, five centimetres higher:
    // two marks that agree with no line, not even the one through themselves.
    val learner = KeyboardLearner()
    assertEquals(KeyboardLearner.Change.NONE, learner.saw(30, step * 30f))
    assertEquals(KeyboardLearner.Change.NONE, learner.saw(37, step * 37f + Vector3(0f, .05f, 0f)))
    assertNull(learner.line)

    // Three true marks on neighbouring keys, then the same stray.
    val other = KeyboardLearner()
    for (white in 30..32) other.saw(white, step * white.toFloat())
    assertEquals(KeyboardLearner.Change.NONE, other.saw(38, step * 38f + Vector3(0f, .05f, 0f)))
    assertNull(other.line)
    // The keys are still found from the true ones that follow.
    other.saw(34, step * 34f)
    assertEquals(KeyboardLearner.Change.FOUND, other.saw(36, step * 36f))
    assertEquals(5, other.line!!.count)
  }

  @Test fun keysThatMoveALittleAreFollowedWithinAFewNotes() {
    // One white key along; three centimetres up; seven and a half centimetres front to back.
    // None of these is far enough to be somewhere else altogether.
    for (nudge in listOf("along", "up", "back")) {
      val learner = KeyboardLearner()
      // Long enough at the old place that every mark kept is from there.
      repeat(3) { learn(letters, learner) }
      val before = learner.line!!
      val along = before.at(1f) - before.at(0f)
      val moved = when (nudge) {
        "along" -> along
        "up" -> Vector3(0f, .030f, 0f)
        else -> Vector3(along.z, 0f, -along.x) * (.075f / before.pitch)
      }
      val changes = mutableListOf<KeyboardLearner.Change>()
      var followedAfter = -1
      for ((white, tip) in letters.mapNotNull { it.mark() }) {
        changes.add(learner.saw(white, tip + moved))
        val off = learner.line!!.from(35f, before.at(35f) + moved)
        if (followedAfter < 0 && abs(off[0]) < .3f && abs(off[1]) < .008f && abs(off[2]) < .020f) followedAfter = changes.size
      }
      assertFalse("$nudge: $changes", KeyboardLearner.Change.LOST in changes)
      assertTrue("$nudge: followed after $followedAfter", followedAfter in 5..8)
      assertFalse(learner.doubted)
    }
  }

  @Test fun fingersOfTheOtherHandSeenFallingSeveralTimesRunningDoNotLoseTheKeys() {
    val step = Vector3(.0232f, 0f, 0f)
    val learner = KeyboardLearner()
    for (white in listOf(35, 37, 39, 41, 43, 36, 38, 40, 42, 44)) learner.saw(white, step * white.toFloat())
    val line = learner.line!!
    assertFalse(learner.doubted)

    // The left hand rests around the C below while the right hand plays: each time its finger is
    // seen falling, it lies a different way from the key that sounded.
    val resting = step * 29f
    assertEquals(KeyboardLearner.Change.NONE, learner.saw(40, resting))
    // The line stands, but nothing is told a player by it until a fingertip agrees again.
    assertTrue(learner.doubted)
    for (white in listOf(37, 43, 38, 41)) assertEquals(KeyboardLearner.Change.NONE, learner.saw(white, resting))
    assertFalse(learner.line!!.differsFrom(line))
    assertEquals(line.count, learner.line!!.count)
    assertTrue(learner.doubted)
    learner.saw(39, step * 39f)
    assertFalse(learner.doubted)
    assertNotNull(learner.line)

    // A fingertip only a key out is no cause for doubt by itself; a second one running is.
    learner.saw(40, step * 41f)
    assertFalse(learner.doubted)
    learner.saw(42, step * 43f)
    assertTrue(learner.doubted)
    learner.saw(39, step * 39f)
    assertFalse(learner.doubted)

    // Six in a row is past believing in the keys, however the marks lie.
    val changes = listOf(40, 37, 43, 38, 41, 36).map { learner.saw(it, resting) }
    assertEquals(KeyboardLearner.Change.LOST, changes.last())
    assertEquals(1, changes.count { it != KeyboardLearner.Change.NONE })
    assertNull(learner.line)
    assertFalse(learner.doubted)
  }

  @Test fun aLineSaysWhereAKeyIsOnlyNearTheKeysItWasFoundOn() {
    val step = Vector3(.0232f, 0f, 0f)
    val learner = KeyboardLearner()
    // White keys 35 to 41: middle C to the B above.
    for (white in listOf(35, 37, 39, 41, 36)) learner.saw(white, step * white.toFloat())
    val line = learner.line!!
    assertEquals(35 to 41, line.low to line.high)
    // Four white keys further each way and no more: F below (53) to F above (77), black keys by the white key below them.
    assertTrue(line.reaches(53) && line.reaches(60) && line.reaches(77) && line.reaches(78))
    assertFalse(line.reaches(52))
    assertFalse(line.reaches(79))
  }

  @Test fun tooFewKeysOrKeysTooCloseTogetherAreNotEnoughToGoBy() {
    val line = Vector3(.0232f, 0f, 0f)
    val few = KeyboardLearner()
    for (white in listOf(30, 33, 36, 39)) assertEquals(KeyboardLearner.Change.NONE, few.saw(white, line * white.toFloat()))
    assertNull(few.line)
    assertEquals(KeyboardLearner.Change.FOUND, few.saw(42, line * 42f))

    val close = KeyboardLearner()
    repeat(4) { for (white in listOf(35, 36, 37, 38)) close.saw(white, line * white.toFloat()) }
    assertNull(close.line)

    val oneKey = KeyboardLearner()
    repeat(12) { oneKey.saw(35, line * 35f) }
    assertNull(oneKey.line)
  }

  @Test fun spacingNoKeyboardHasIsNotALine() {
    val learner = KeyboardLearner()
    for (white in 28..44 step 2) learner.saw(white, Vector3(.040f, 0f, 0f) * white.toFloat())
    assertNull(learner.line)
    for (white in 28..44 step 2) learner.saw(white, Vector3(.010f, 0f, 0f) * white.toFloat())
    assertNull(learner.line)
    learner.forget()
    for (white in 28..44 step 2) learner.saw(white, Vector3(.0195f, 0f, 0f) * white.toFloat())
    assertEquals(.0195f, learner.line!!.pitch, .0001f)
  }

  @Test fun theGuideIsDrawnOnTwoOctavesWhereTheKeysSeenAllowAndOneWhereTheyDoNot() {
    val step = Vector3(.0232f, 0f, 0f)
    fun found(whites: List<Int>) = KeyboardLearner().also { for (white in whites) it.saw(white, step * white.toFloat()) }.line!!

    val wide = found(listOf(26, 30, 33, 37, 41, 45)).span()!!
    assertEquals(28 to 42, wide.first to wide.last)
    // The card goes above the middle of the keys that were played, not of the two Cs.
    assertEquals(35.5f, wide.cardAt, .001f)

    val right = found(listOf(37, 39, 41, 43, 45, 47)).span()!!
    assertEquals(35 to 49, right.first to right.last)
    assertEquals(42f, right.cardAt, .001f)

    val narrow = found(listOf(30, 31, 33, 35, 36))
    val one = narrow.span()!!
    assertEquals(28 to 35, one.first to one.last)
    assertTrue(one.reaches(40) && one.reaches(64) && !one.reaches(77))
    assertEquals(34f, narrow.span(cardAt = 34f)!!.cardAt, .001f)
  }

  @Test fun fingertipsFollowedAtDifferentHeightsDoNotTiltTheKeyboard() {
    val learner = KeyboardLearner()
    // The left hand's fingertips come out a centimetre higher than the right hand's.
    for (white in 28..34) learner.saw(white, Vector3(.0232f * white, .010f, 0f))
    for (white in 36..42) learner.saw(white, Vector3(.0232f * white, 0f, 0f))
    val line = learner.line!!
    assertEquals(14, line.count)
    assertTrue(abs(line.at(42f).y - line.at(28f).y) < .005f)
  }

  @Test fun aFewFingertipsCloseTogetherDoNotMakeTheKeysAnotherSizeButPlainlyOtherKeysAreBelieved() {
    // Six fingertips over six keys, each a few millimetres out in a way that stretches them: by themselves
    // they say a key every 25.5 mm, as six did on the glasses, which is a key out two octaves on.
    val out = floatArrayOf(-.006f, -.003f, -.002f, .002f, .003f, .006f)
    val few = KeyboardLearner()
    for (i in 0..5) few.saw(28 + i, Vector3(i * .0235f + out[i], .8f, -.5f))
    val line = few.line!!
    assertEquals(.0235f, line.pitch, .0006f)
    // The middle of them is where they said it was.
    assertEquals(2.5f * .0235f, line.at(30.5f).x, .001f)
    // Fingertips on keys of another size, far enough apart to say so, are taken at their word: mini keys.
    val mini = KeyboardLearner()
    for (i in 0..9) mini.saw(28 + i, Vector3(i * .0190f, .8f, -.5f))
    assertEquals(.0190f, mini.line!!.pitch, .0003f)
    // And many fingertips over many keys say how wide a full-sized key is on this keyboard themselves.
    val many = KeyboardLearner()
    for (round in 0..1) for (i in 0..14) many.saw(28 + i, Vector3(i * .0231f, .8f, -.5f))
    assertEquals(.0231f, many.line!!.pitch, .0002f)

    // Even when 6 noisy marks span two octaves (e.g. left pinky skewed left and right pinky skewed right),
    // key width stays faithful to full size instead of stretching to 1.05x-1.06x (24.8 mm).
    val skewed = KeyboardLearner()
    skewed.saw(28, Vector3(0 * .0235f - .010f, .8f, -.5f))
    skewed.saw(31, Vector3(3 * .0235f - .006f, .8f, -.5f))
    skewed.saw(35, Vector3(7 * .0235f - .001f, .8f, -.5f))
    skewed.saw(42, Vector3(14 * .0235f + .004f, .8f, -.5f))
    skewed.saw(44, Vector3(16 * .0235f + .006f, .8f, -.5f))
    skewed.saw(47, Vector3(19 * .0235f + .012f, .8f, -.5f))
    assertEquals(.0235f, skewed.line!!.pitch, .0005f)
  }

  @Test fun singleOctavePostureSkewDoesNotStretchFullSizeKeysAndTrimsEdgeOutliers() {
    // 30 presses clustered inside one right-hand octave (C4..C5, white 35..42) whose finger-reach
    // geometry suggests 26.0 mm/key must remain near full-size 23.5 mm rather than stretching.
    val singleOctave = KeyboardLearner()
    val cycle = intArrayOf(35, 36, 37, 38, 39, 40, 41, 42)
    for (i in 0 until 30) {
      val white = cycle[i % cycle.size]
      singleOctave.saw(white, Vector3((white - 35) * .0260f, .8f, -.5f))
    }
    val pure = singleOctave.line!!
    assertEquals(.0235f, pure.pitch, .0005f)
    assertTrue("coreLow ${pure.coreLow}", pure.coreLow >= 35)

    // With 2 aging left-hand marks at white 25..26 still in the 32-mark buffer alongside 28 single-octave
    // marks, the trimmed core still reflects the active octave and stays near 23.5 mm/key.
    val trailing = KeyboardLearner()
    trailing.saw(25, Vector3((25 - 35) * .0235f, .8f, -.5f))
    trailing.saw(26, Vector3((26 - 35) * .0235f, .8f, -.5f))
    for (i in 0 until 28) {
      val white = cycle[i % cycle.size]
      trailing.saw(white, Vector3((white - 35) * .0245f, .8f, -.5f))
    }
    val mixed = trailing.line!!
    assertEquals(25, mixed.low)
    assertTrue("coreLow should trim isolated edge marks: ${mixed.coreLow}", mixed.coreLow >= 35)
    assertTrue("coreHigh ${mixed.coreHigh}", mixed.coreHigh <= 42)
    assertEquals(.0235f, mixed.pitch, .0005f)
  }
}
