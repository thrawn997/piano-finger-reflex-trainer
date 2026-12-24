package com.pianoreflex.trainer

import org.junit.Assert.*
import org.junit.Test

/** What the console advises, and how the wheel moves. */
class SongWheelTest {
  @Test fun theBrightWayToPlayIsTheOneAfterTheLastPlayedForTwoStars() {
    fun best(vararg stars: Int) = SongPace.entries[SongFace(stars = stars.toList()).bestPace]
    assertEquals(SongPace.STEP, best(0, 0, 0))
    assertEquals("one star is not yet a reason to go on", SongPace.STEP, best(1, 0, 0))
    assertEquals(SongPace.PRACTICE, best(2, 0, 0))
    assertEquals(SongPace.PRACTICE, best(3, 1, 0))
    assertEquals(SongPace.FULL, best(3, 2, 1))
    assertEquals("who plays it in time need not go back to the start", SongPace.FULL, best(0, 3, 0))
    assertEquals("there is nothing after full tempo", SongPace.FULL, best(3, 3, 3))
    assertEquals("no stars are kept for a part of a song", SongPace.STEP, best(-1, -1, -1))
  }

  /** Where it is every [ms] milliseconds on its way from 0 to [to]. */
  private fun way(to: Float, ms: Long) = Swing().let { swing ->
    generateSequence { if (swing.go(to, ms, true)) swing.value else null }.take(1000).toList()
  }

  @Test fun theWheelSetsOffGentlyAndIsThereInHalfASecondWithoutSwingingPast() {
    val way = way(1f, 8)
    assertEquals(1f, way.last(), 0f)
    assertTrue("it took ${way.size * 8} ms", way.size * 8 in 250..500)
    assertTrue("it swung on to ${way.max()}", way.max() < 1.01f)
    val steps = (listOf(0f) + way).zipWithNext { a, b -> b - a }
    val fastest = steps.indexOf(steps.max())
    assertTrue(fastest in 3..14)
    assertTrue(steps.first() < steps.max() / 3)
  }

  @Test fun aPictureThatComesLateLeavesTheWheelWhereItShouldBe() {
    val even = Swing()
    repeat(20) { even.go(3f, 8, true) }
    val late = Swing()
    for (ms in listOf(8L, 48L, 8L, 96L)) late.go(3f, ms, true)
    assertEquals(even.value, late.value, .002f)
  }

  @Test fun sentElsewhereOnItsWayItTurnsRoundWithoutAJerk() {
    val swing = Swing()
    repeat(10) { swing.go(1f, 8, true) }
    var before = swing.value
    swing.go(1f, 8, true)
    val going = swing.value - before
    before = swing.value
    swing.go(-1f, 8, true)
    assertTrue("it stopped dead", swing.value > before)
    assertTrue(swing.value - before < going)
    while (swing.go(-1f, 8, true)) assertTrue(swing.value < 1f)
    assertTrue(swing.at(-1))
  }

  @Test fun withNothingAnimatedItIsThereAtOnce() {
    val swing = Swing()
    assertTrue(swing.go(4f, 0, false))
    assertTrue(swing.at(4))
    assertFalse(swing.go(4f, 8, false))
  }
}
