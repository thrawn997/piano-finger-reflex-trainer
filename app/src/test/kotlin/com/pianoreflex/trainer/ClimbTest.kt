package com.pianoreflex.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The path in the sky, which goes from what it was to what it is and never jumps ahead. */
class ClimbTest {
  private fun Climb.pass(seconds: Float, look: (Climb) -> Unit = {}) = repeat((seconds / .016f).toInt()) { settle(.016f); look(this) }

  @Test fun onOpeningItIsDrawnUpToWhereThePlayerIs() {
    val climb = Climb()
    climb.pass(1f)
    assertFalse("nothing is known yet, and nothing asks to be drawn", climb.moving)
    climb.goal = 1f
    climb.tell(3, .5f)
    var last = 0f
    val lit = mutableListOf<Float>()
    climb.pass(3f) {
      assertTrue("it only goes up", it.at >= last)
      if (it.at.toInt() > last.toInt()) lit += it.at
      last = it.at
    }
    assertEquals("star by star", listOf(1f, 2f, 3f), lit)
    climb.pass(4f)
    assertEquals(3f, climb.at, 0f)
    assertEquals(.5f, climb.near, 0f)
    assertEquals(1f, climb.shown, 0f)
    assertTrue(climb.settled)
    assertFalse("at rest there is nothing new to draw", climb.moving)
  }

  @Test fun aStepReachedFillsItsRingThenLightsItsStarThenDrawsTheWayOn() {
    val climb = Climb().apply { goal = 1f; tell(3, .6f); pass(8f) }
    climb.tell(4, .1f)
    assertTrue(climb.moving)
    // First the ring, with the star still to come.
    var full = 0f
    climb.pass(.9f) { if (it.at == 3f) full = maxOf(full, it.near) }
    assertEquals(1f, full, 0f)
    var flash = 0f
    climb.pass(1.6f) { flash = maxOf(flash, it.flash) }
    assertEquals("the star is lit", 1f, flash, .05f)
    assertEquals(4f, climb.at, 0f)
    climb.pass(5f)
    assertEquals(.1f, climb.near, 0f)
    assertFalse(climb.moving)
  }

  @Test fun onlyAStepReachedWhileItIsLookedAtIsToldOf() {
    fun Climb.told(seconds: Float) = (0 until (seconds / .016f).toInt()).count { settle(.016f) }
    val climb = Climb().apply { goal = 1f; tell(3, .6f) }
    assertEquals("those done before are not news", 0, climb.told(8f))
    climb.tell(4, .1f)
    assertEquals(1, climb.told(6f))
    climb.tell(6, 0f)
    assertEquals(2, climb.told(9f))
    climb.tell(0, 0f)
    assertEquals(0, climb.told(4f))
  }

  @Test fun aStepReachedAheadOfItsTurnIsLitAndToldOfOnceAndTheClimbStaysWhereItIs() {
    fun Climb.told(seconds: Float) = (0 until (seconds / .016f).toInt()).count { settle(.016f) }
    fun Climb.lit() = (0 until LessonPath.STEPS).filter { marks[2 * it] == 1f }
    val climb = Climb().apply { goal = 1f; tell(3, .6f, listOf(7)) }
    assertEquals(listOf(7), climb.lit())
    assertEquals("the one from before is not news", 0, climb.told(8f))
    climb.tell(3, .6f, listOf(4, 7))
    assertEquals(1, climb.told(3f))
    assertEquals(listOf(4, 7), climb.lit())
    assertEquals("the player's own step is the same", 3f, climb.at, 0f)
    // With step 4 done the climb goes over the star that is lit already, which is not told of again.
    climb.tell(5, 0f, listOf(7))
    var dark = false
    assertEquals(1, (0 until 560).count { climb.settle(.016f).also { dark = dark || 4 !in climb.lit() } })
    assertFalse(dark)
    assertEquals(5f, climb.at, 0f)
    climb.tell(0, 0f)
    assertEquals("cleared with the history", emptyList<Int>(), climb.lit())
  }

  @Test fun whatIsLookedAtOnTheConsoleIsMarkedAndTheMarkFades() {
    fun Climb.marked() = (0 until LessonPath.STEPS).filter { marks[2 * it + 1] > 0f }
    val climb = Climb().apply { goal = 1f; tell(3, .6f); pass(8f) }
    assertFalse(climb.moving)
    climb.look(4..5)
    assertTrue(climb.moving)
    climb.pass(.1f)
    assertEquals(listOf(4, 5), climb.marked())
    assertTrue("it comes up, and is not there at once", climb.marks[2 * 4 + 1] < .6f)
    climb.pass(1f)
    assertEquals(1f, climb.marks[2 * 4 + 1], 0f)
    assertFalse(climb.moving)
    climb.look(null)
    climb.pass(1f)
    assertEquals(emptyList<Int>(), climb.marked())
    assertFalse(climb.moving)
    assertEquals(3f, climb.at, 0f)
  }

  @Test fun aHistoryThatWasClearedIsNotAClimbAndTheLastStepIsTheLast() {
    val climb = Climb().apply { goal = 1f; tell(6, .4f); pass(8f) }
    climb.tell(0, 0f)
    assertEquals(0f, climb.at, 0f)
    climb.pass(4f)
    assertTrue(climb.settled)
    climb.tell(99, 7f)
    climb.pass(26f)
    assertEquals(LessonPath.STEPS.toFloat(), climb.at, 0f)
    assertEquals(1f, climb.near, 0f)
  }

  @Test fun theStarsClimbToTheRightWithinTheSky() {
    val xs = Climb.STARS.filterIndexed { i, _ -> i % 2 == 0 }
    val ys = Climb.STARS.filterIndexed { i, _ -> i % 2 == 1 }
    assertEquals(LessonPath.STEPS, xs.size)
    for (i in 1 until xs.size) assertTrue("as far apart as each other", xs[i] - xs[i - 1] > .06f)
    assertTrue(ys.last() > ys.first() + .1f)
    assertTrue(xs.all { it in -.6f..(LakeStage.SKY_WIDTH / 2 - .1f) })
    assertTrue("over the hills, with room for a name above", ys.all { it in .15f..(LakeStage.SKY_HEIGHT - LakeStage.NAME_HEIGHT - .05f) })
  }
}
