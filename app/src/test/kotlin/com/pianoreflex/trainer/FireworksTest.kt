package com.pianoreflex.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FireworksTest {
  private val fireworks = Fireworks()
  private fun lit() = (0 until Fireworks.MOST).filter { fireworks.bursts[it * 4 + 3] > 0f }
  private fun age(i: Int) = fireworks.bursts[i * 4 + 2]

  /** When each that goes up opens, in ms after a song that was played for so many stars. */
  private fun openings(stars: Int): Map<Int, Long> {
    fireworks.show(stars, 50_000L)
    val opened = sortedMapOf<Int, Long>()
    for (ms in 0L..6_000L step 10) {
      fireworks.settle(50_000L + ms)
      lit().filter { age(it) >= 0f }.forEach { opened.putIfAbsent(it, ms) }
    }
    return opened
  }

  @Test fun oneOpensForEachStarInTurnAndAFewMoreAfterAllThree() {
    fireworks.settle(1_000L)
    assertEquals("a quiet sky", emptyList<Int>(), lit())
    assertFalse(fireworks.busy(1_000L))
    assertEquals(emptyMap<Int, Long>(), openings(0))
    for (stars in 1..2) assertEquals((0 until stars).associateWith(Fireworks::opensAt), openings(stars))
    val all = openings(3)
    assertEquals((0 until Fireworks.MOST).associateWith(Fireworks::opensAt), all)
    assertEquals("one after another", all.values.sorted(), all.values.toList())
    assertTrue("each is seen for itself", all.values.zipWithNext { a, b -> b - a }.min() >= 150)
  }

  @Test fun eachClimbsBeforeItOpensAndIsGoneInTime() {
    fireworks.show(1, 50_000L)
    fireworks.settle(50_001L)
    assertEquals("on its way at once", listOf(0), lit())
    assertEquals(-Fireworks.CLIMB_MS / 1000f, age(0), .01f)
    val opens = 50_000L + Fireworks.opensAt(0)
    fireworks.settle(opens + 500)
    assertEquals(.5f, age(0), 1e-4f)
    assertTrue(fireworks.busy(opens + Fireworks.GONE_MS - 1))
    fireworks.settle(opens + Fireworks.GONE_MS)
    assertEquals(emptyList<Int>(), lit())
    assertFalse(fireworks.busy(opens + Fireworks.GONE_MS))
  }

  @Test fun theyOpenWithinTheSkyAndClearOfTheMoon() {
    for (i in 0 until Fireworks.MOST) {
      val (x, y) = fireworks.bursts.slice(i * 4..i * 4 + 1)
      fireworks.show(3, 0L)
      fireworks.settle(Fireworks.opensAt(i))
      val wide = fireworks.bursts[i * 4 + 3]
      assertTrue("$i at $x", x - wide > -LakeStage.SKY_WIDTH / 2 && x + wide < LakeStage.SKY_WIDTH / 2)
      assertTrue("$i at $y", y + wide < LakeStage.SKY_HEIGHT)
      assertTrue("$i shows whole beside the moon", kotlin.math.abs(x - LakeStage.MOON) > .08f)
    }
  }
}
