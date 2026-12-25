package com.pianoreflex.trainer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScaleTest {
  /** A run with [interval] ms between notes, each key held for [held] ms and struck at [strength]. */
  private fun run(
    right: Boolean = true,
    interval: (Int) -> Long = { 500L },
    held: Long = 480L,
    strength: (Int) -> Int = { 70 },
  ): Scale.Run {
    val keys = Scale.keys(right)
    var at = 10_000L
    val presses = keys.indices.map { i ->
      if (i > 0) at += interval(i)
      Scale.Press(at, keys[i], strength(i)).apply { off = on + held }
    }
    return Scale.Run(right, presses, at + 2000L)
  }

  @Test fun theRightHandGoesUpFromMiddleCAndBackWithTheThumbUnderAndTheThirdOver() {
    assertEquals(listOf("C4", "D4", "E4", "F4", "G4", "A4", "B4", "C5", "B4", "A4", "G4", "F4", "E4", "D4", "C4"), Scale.keys(true).map { Staff.name(it) })
    assertArrayEquals(intArrayOf(1, 2, 3, 1, 2, 3, 4, 5, 4, 3, 2, 1, 3, 2, 1), Scale.fingers(true))
    assertArrayEquals("the thumb under onto F, and the third finger over onto E", intArrayOf(3, 12), Scale.crossings(true))
    assertEquals("F4", Staff.name(Scale.keys(true)[3]))
    assertEquals("E4", Staff.name(Scale.keys(true)[12]))
  }

  @Test fun theLeftHandGoesUpFromTheCBelowWithTheThirdOverAndTheThumbUnder() {
    assertEquals(listOf("C3", "D3", "E3", "F3", "G3", "A3", "B3", "C4", "B3", "A3", "G3", "F3", "E3", "D3", "C3"), Scale.keys(false).map { Staff.name(it) })
    assertArrayEquals(intArrayOf(5, 4, 3, 2, 1, 3, 2, 1, 2, 3, 1, 2, 3, 4, 5), Scale.fingers(false))
    assertArrayEquals("the third finger over onto A, and the thumb under onto G", intArrayOf(5, 10), Scale.crossings(false))
    assertEquals("A3", Staff.name(Scale.keys(false)[5]))
    assertEquals("G3", Staff.name(Scale.keys(false)[10]))
  }

  @Test fun anEvenRunMeetsTheMark() {
    val r = run()
    assertEquals(7000, r.durationMs)
    assertEquals(100, r.timingEvenness)
    assertEquals(100, r.strikeEvenness)
    assertEquals(20, r.medianGap)
    assertEquals(0, r.crossingTime)
    assertEquals(0, r.crossingStrength)
    assertTrue(r.clean)
    assertNull(r.lack)
    assertNull(run(right = false).lack)
  }

  @Test fun theKeyThatWasLeastLikeTheRestIsFound() {
    val late = run(interval = { if (it == 3) 800L else 500L })
    assertEquals(3, late.timedOff.first)
    assertTrue("late by most of 300 ms: ${late.timedOff.second}", late.timedOff.second in 250f..300f)
    val quick = run(interval = { if (it == 9) 200L else 500L })
    assertEquals(9, quick.timedOff.first)
    assertTrue("${quick.timedOff.second}", quick.timedOff.second in -300f..-250f)
    val loud = run(strength = { if (it == 7) 110 else 70 })
    assertEquals(7, loud.struckOff.first)
    assertTrue(loud.struckOff.second > 30f)
    val soft = run(strength = { if (it == 6) 30 else 70 })
    assertEquals(6, soft.struckOff.first)
    assertTrue(soft.struckOff.second < -30f)
  }

  @Test fun aHesitationAtTheCrossingShowsInTheTimingAndInTheCrossingFigure() {
    val r = run(interval = { if (it == 3 || it == 12) 900L else 500L })
    assertEquals("the two crossing notes took 80% longer to reach", 80, r.crossingTime)
    assertTrue("and the run is no longer even: " + r.timingEvenness, r.timingEvenness < Scale.MARK_EVENNESS)
    assertEquals(Scale.Lack.TIMING, r.lack)
    // The same hitch somewhere else is uneven too, but is not put down to the crossing.
    val elsewhere = run(interval = { if (it == 6 || it == 9) 900L else 500L })
    assertTrue(elsewhere.crossingTime < 0)
  }

  @Test fun aThumpedThumbShowsInTheCrossingStrength() {
    val r = run(strength = { if (it == 3 || it == 12) 100 else 70 })
    assertEquals("crossing notes 100 against a mean of 74", 35, r.crossingStrength)
    assertTrue("striking is less even too: " + r.strikeEvenness, r.strikeEvenness in 80..90)
    assertEquals(100, r.timingEvenness)
    assertEquals(Scale.Lack.CROSSING, r.lack)
    assertNull("14% over is inside the mark", run(strength = { if (it == 3 || it == 12) 82 else 70 }).lack)
  }

  @Test fun aDetachedRunShowsInTheGapAndAnOverlappingOneIsNegative() {
    val detached = run(held = 300L)
    assertEquals(200, detached.medianGap)
    assertEquals(Scale.Lack.DETACHED, detached.lack)
    val overlapping = run(held = 560L)
    assertEquals(-60, overlapping.medianGap)
    assertNull(overlapping.lack)
    assertEquals("40 ms is the mark itself", null, run(held = 460L).lack)
    assertEquals(Scale.Lack.DETACHED, run(held = 459L).lack)
  }

  @Test fun withNoReleasesOrStrengthsThoseFiguresAreNotGiven() {
    val keys = Scale.keys(true)
    val presses = keys.indices.map { Scale.Press(1000L + it * 500L, keys[it], 0) }
    val r = Scale.Run(true, presses, 9000L)
    assertNull(r.medianGap)
    assertNull(r.crossingStrength)
    assertEquals(-1, r.strikeEvenness)
    assertEquals(100, r.timingEvenness)
    assertNull("what could not be heard is not held against the run", r.lack)
  }

  @Test fun aWrongFingerIsNamedByItsStep() {
    val r = run()
    for ((i, p) in r.presses.withIndex()) p.finger = Scale.fingers(true)[i]
    assertTrue(r.clean)
    assertEquals(15, r.fingersSeen)
    // The fourth finger on F where the thumb should have passed under.
    r.presses[3].finger = 4
    assertFalse(r.clean)
    assertEquals(3, r.wrongFingerStep)
    assertEquals(Scale.Lack.FINGER, r.lack)
  }

  /** A run together: [interval] ms a step, the right hand landing [gap] ms after the left at each step. */
  private fun together(pattern: Scale.Pattern, interval: (Int) -> Long = { 1000L }, gap: (Int) -> Long = { 0L }): Scale.Together {
    val left = Scale.leftKeys(pattern)
    val right = Scale.rightKeys()
    var at = 10_000L
    val steps = left.indices.map { i ->
      if (i > 0) at += interval(i)
      if (left[i] == right[i]) Scale.Press(at, left[i], 70).let { Scale.Both(it, it) }
      else Scale.Both(Scale.Press(at, left[i], 70), Scale.Press(at + gap(i), right[i], 70))
    }
    return Scale.Together(pattern, steps)
  }

  @Test fun outwardBothThumbsStartOnMiddleCAndTheHandsMirrorEachOther() {
    val left = Scale.leftKeys(Scale.Pattern.OUTWARD)
    assertEquals(listOf("C4", "B3", "A3", "G3", "F3", "E3", "D3", "C3", "D3", "E3", "F3", "G3", "A3", "B3", "C4"), left.map { Staff.name(it) })
    assertArrayEquals("the left hand takes the right hand's fingering", Scale.fingers(true), Scale.leftFingers(Scale.Pattern.OUTWARD))
    assertEquals("middle C is shared at each end and nowhere else", listOf(0, 14), left.indices.filter { left[it] == Scale.rightKeys()[it] })
    assertEquals(72, Scale.rightKeys()[7])
  }

  @Test fun inParallelTheHandsAreAnOctaveApartWithTheirOwnFingerings() {
    val left = Scale.leftKeys(Scale.Pattern.PARALLEL)
    assertArrayEquals(Scale.keys(false), left)
    assertTrue(left.indices.all { Scale.rightKeys()[it] - left[it] == 12 })
    assertArrayEquals(Scale.fingers(false), Scale.leftFingers(Scale.Pattern.PARALLEL))
  }

  @Test fun theGapBetweenTheHandsIsMeasuredAtEachStepAndSaysWhichLeads() {
    val r = together(Scale.Pattern.PARALLEL, gap = { if (it % 2 == 0) 40L else 30L })
    assertEquals(15, r.gaps.filterNotNull().size)
    assertEquals(40, r.gaps[0])
    assertEquals(40, r.medianGap)
    assertTrue("the left hand lands first", r.lead > 0)
    assertTrue("the second hand's 10 ms of wobble barely shows: " + r.timingEvenness, r.timingEvenness >= 98)
    assertEquals(60, r.pace)
    assertNull(r.lack)

    val rightFirst = together(Scale.Pattern.OUTWARD, gap = { -90L })
    assertNull("the shared middle C has no gap", rightFirst.gaps[0])
    assertNull(rightFirst.gaps[14])
    assertEquals(13, rightFirst.gaps.filterNotNull().size)
    assertEquals(90, rightFirst.medianGap)
    assertEquals(-90, rightFirst.lead)
    assertEquals(Scale.Lack.APART, rightFirst.lack)
    assertNull("60 ms is the mark itself", together(Scale.Pattern.OUTWARD, gap = { 60L }).lack)
  }

  @Test fun aRunTogetherCanBeUnevenOrTooSlowForTheMark() {
    val uneven = together(Scale.Pattern.PARALLEL, interval = { if (it % 3 == 0) 1700L else 900L })
    assertTrue("" + uneven.timingEvenness, uneven.timingEvenness < Scale.MARK_EVENNESS_TOGETHER)
    assertEquals(Scale.Lack.TIMING, uneven.lack)
    val slow = together(Scale.Pattern.PARALLEL, interval = { 1500L })
    assertEquals(40, slow.pace)
    assertEquals(Scale.Lack.SLOW, slow.lack)
    assertNull("50 a minute is the mark itself", together(Scale.Pattern.OUTWARD, interval = { 1200L }).lack)
  }

  @Test fun aWrongFingerTogetherIsNamedByItsStepAndHand() {
    val r = together(Scale.Pattern.PARALLEL)
    r.steps[5].left.finger = 3
    r.steps[5].right.finger = 3
    assertEquals(-1, r.wrongFingerStep)
    assertEquals(2, r.fingersSeen)
    r.steps[3].left.finger = 1
    assertEquals(3, r.wrongFingerStep)
    assertFalse(r.wrongFingerRight)
    assertEquals(Scale.Lack.FINGER, r.lack)
  }

  @Test fun theClickForTheHandsTogetherStartsAtFifty() {
    val p = Scale.Pattern.OUTWARD
    assertEquals(50, p.faster(0))
    assertEquals(55, p.faster(50))
    assertEquals(0, p.slower(50))
    assertEquals(80, p.faster(80))
    assertEquals("a solo click of 64 becomes the nearest offered", 65, p.tempo(64))
    assertEquals(60, Scale.Pattern.RIGHT.tempo(50))
    assertEquals(60, Scale.Pattern.LEFT.faster(0))
    assertEquals(64, Scale.Pattern.LEFT.faster(60))
    assertEquals(2, p.markRuns)
    assertEquals(3, Scale.Pattern.RIGHT.markRuns)
  }

  /** Strengths that climb by [step] a key to the top C and come down again from [low]. */
  private fun swell(low: Int, step: Int): (Int) -> Int = { low + step * (if (it < 8) it else 14 - it) }

  @Test fun aRunThatRisesAndFallsIsMeasuredOverEachHalf() {
    val r = run(strength = swell(50, 4))
    assertEquals("C4 at 50 to C5 at 78", 28, r.change(true))
    assertEquals(-28, r.change(false))
    assertTrue(r.shaped(Scale.Shape.SWELL))
    assertFalse("it was asked the other way round", r.shaped(Scale.Shape.FADE))
    assertNull(r.lack(Scale.Shape.SWELL))
    assertEquals(Scale.Lack.SHAPE, r.lack(Scale.Shape.FADE))
    assertEquals("played for evenness the same run is marked on its striking and crossings as before", r.lack, r.lack(Scale.Shape.EVEN))

    val fade = run(right = false, strength = { 90 - 3 * (if (it < 8) it else 14 - it) })
    assertEquals(-21, fade.change(true))
    assertEquals(21, fade.change(false))
    assertNull(fade.lack(Scale.Shape.FADE))
    assertEquals("19 each way is just short", Scale.Lack.SHAPE, run(strength = { 50 + 19 * (if (it < 8) it else 14 - it) / 7 }).lack(Scale.Shape.SWELL))
  }

  @Test fun aFlatRunAndARunWithOneAccentAreNotARise() {
    val flat = run()
    assertEquals(0, flat.change(true))
    assertEquals(0, flat.change(false))
    assertEquals(Scale.Lack.SHAPE, flat.lack(Scale.Shape.SWELL))
    // Only the top C is thumped: the two ends differ by 40, but no other note is louder than the one before.
    val accent = run(strength = { if (it == 7) 110 else 70 })
    assertEquals(0, accent.change(true))
    assertEquals(0, accent.change(false))
    assertEquals(Scale.Lack.SHAPE, accent.lack(Scale.Shape.SWELL))
  }

  @Test fun aRunThatRisesButLosesItsTimingIsShortOnTiming() {
    val r = run(strength = swell(50, 4), interval = { if (it % 4 == 0) 950L else 500L })
    assertTrue(r.shaped(Scale.Shape.SWELL))
    assertTrue("" + r.timingEvenness, r.timingEvenness < Scale.MARK_EVENNESS_SHAPED)
    assertEquals(Scale.Lack.TIMING, r.lack(Scale.Shape.SWELL))
    // Detached keys and a strong crossing note are not held against a shaped run.
    assertNull(run(strength = swell(50, 4), held = 200L).lack(Scale.Shape.SWELL))
  }

  @Test fun withoutStrengthsAShapedRunCannotBeMeasured() {
    val keys = Scale.keys(true)
    val r = Scale.Run(true, keys.indices.map { Scale.Press(1000L + it * 500L, keys[it], 0) }, 9000L)
    assertNull(r.change(true))
    assertFalse(r.shaped(Scale.Shape.SWELL))
    assertEquals(Scale.Lack.SHAPE, r.lack(Scale.Shape.SWELL))
  }
}
