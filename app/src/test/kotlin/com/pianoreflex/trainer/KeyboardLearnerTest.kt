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
}
