package com.pianoreflex.trainer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WaterTest {
  private val water = Water()
  private fun lit(now: Long): List<Int> { water.settle(now, .016f, .7f); return (0 until Water.HITS).filter { water.hits[it * 4 + 2] > 0f } }
  private fun hue(slot: Int) = (0..2).fold(0) { rgb, part -> rgb shl 8 or Math.round(water.hues[slot * 3 + part] * 255) }

  @Test fun aKeyLightsTheWaterForAWhileAndThenIsGone() {
    assertEquals(emptyList<Int>(), lit(1_000L))
    water.play(60, .12f, Glow.PLAIN, 1f, 1_000L)
    val slot = lit(1_500L).single()
    assertArrayEquals(floatArrayOf(.12f, .5f, 1f, .7f), water.hits.copyOfRange(slot * 4, slot * 4 + 4), 1e-4f)
    assertTrue(water.busy(1_500L))
    assertEquals(emptyList<Int>(), lit(1_000L + Water.GONE_MS))
    assertFalse(water.busy(1_000L + Water.GONE_MS))
  }

  @Test fun moreKeysThanThereIsRoomForTakeOverTheOldest() {
    for (i in 0..Water.HITS) water.play(48 + i, i * .01f, Glow.PLAIN, 1f, 1_000L + i)
    assertEquals(Water.HITS, lit(1_100L).size)
    val places = (0 until Water.HITS).map { water.hits[it * 4] }.sorted()
    assertEquals("the first is gone, the last is there", listOf(.01f, .12f), listOf(places.first(), places.last()))
  }

  @Test fun aVerdictColoursTheKeyThatWasJustPlayedAndNoOther() {
    water.play(60, 0f, Glow.PLAIN, 1f, 1_000L)
    water.play(64, .1f, Glow.PLAIN, 1f, 1_050L)
    water.play(60, 0f, Glow.PLAIN, 1f, 1_400L)
    assertTrue(water.judge(60, Glow.RIGHT, 1_410L))
    val slots = lit(1_420L)
    assertEquals(listOf(Glow.PLAIN, Glow.PLAIN, Glow.RIGHT), slots.sortedByDescending { water.hits[it * 4 + 1] }.map(::hue))
    assertFalse("no such key", water.judge(61, Glow.WRONG, 1_420L))
    assertFalse("too long ago", water.judge(64, Glow.WRONG, 1_050L + Water.JUDGED_MS))
  }

  @Test fun aSweepRunsFromOneEndToTheOther() {
    water.sweep(-.2f, .2f, Glow.GOLD, 1_000L)
    assertTrue("the last of it is still to come", water.busy(1_000L))
    assertEquals(1, lit(1_001L).size)
    val all = lit(1_000L + Water.SWEEP * Water.SWEEP_STEP_MS)
    assertEquals(Water.SWEEP, all.size)
    val byAge = all.sortedByDescending { water.hits[it * 4 + 1] }.map { water.hits[it * 4] }
    assertEquals(byAge.sorted(), byAge)
    assertEquals(-.2f, byAge.first(), 1e-4f)
    assertEquals(.2f, byAge.last(), 1e-4f)
  }

  @Test fun itLivensQuicklyAndCalmsSlowly() {
    fun after(goal: Float, seconds: Int): Float { water.goal = goal; repeat(seconds * 60) { water.settle(0L, 1f / 60, .7f) }; return water.energy }
    assertEquals(Water.CALM, water.energy, 0f)
    assertTrue(after(1f, 2) > .95f)
    assertTrue("still lively a second after a streak ends", after(Water.CALM, 1) > .5f)
    assertEquals(Water.CALM, after(Water.CALM, 8), .01f)
  }

  @Test fun onlyAsManyNotesShineAsThereIsRoomFor() {
    repeat(Water.NOTES + 5) { water.note(it * .01f, .1f, .2f, .005f, Glow.LEFT_HAND) }
    water.settle(0L, .016f, .7f)
    assertEquals(Water.NOTES, (0 until Water.NOTES).count { water.notes[it * 4 + 3] > 0f })
    water.clearNotes()
    water.note(0f, .1f, .2f, .005f, Glow.LEFT_HAND)
    water.settle(0L, .016f, .7f)
    assertEquals(1, (0 until Water.NOTES).count { water.notes[it * 4 + 3] > 0f })
  }
}
