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
}
