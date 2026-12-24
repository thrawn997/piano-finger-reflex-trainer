package com.pianoreflex.trainer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HallTest {
  private val rate = 48000

  /** What is heard of a burst of [hz], or of a clap, in tenths of a second, in dB. */
  private fun tail(hz: Double?): List<Double> {
    val hall = Hall(rate)
    val burst = rate / 20
    return (0 until 30).map { tenth ->
      var sum = 0.0
      for (i in 0 until rate / 10) {
        val n = tenth * rate / 10 + i
        val x = if (hz == null) { if (n == 0) 1f else 0f } else if (n < burst) (sin(2 * PI * hz * n / rate) * sin(PI * n / burst)).toFloat() else 0f
        hall.next(x, x)
        sum += (hall.l * hall.l + hall.r * hall.r).toDouble()
      }
      10 * log10(sum + 1e-20)
    }
  }

  @Test
  fun itDiesAwayEvenlyAndTheTrebleSooner() {
    fun seconds(hz: Double): Double {
      val of = tail(hz)
      // By as much from each tenth of a second to the next, give or take what single echoes make of it.
      val fall = (of[2] - of[10]) / 8
      for (i in 2 until 10) assertEquals("$hz Hz: $of", of[2] - fall * (i - 2), of[i], 4.0)
      return 60 / fall / 10
    }
    assertEquals(Hall.LOW_S, seconds(220.0), .3)
    assertEquals(Hall.LOW_S, seconds(440.0), .3)
    val treble = seconds(6000.0)
    assertTrue("$treble", treble < Hall.LOW_S * .6 && treble > Hall.HIGH_S * .7)
  }

  @Test
  fun bothEarsHearAsMuchAndNotTheSame() {
    val hall = Hall(rate)
    var l = 0.0
    var r = 0.0
    var both = 0.0
    for (i in 0 until rate * 3) {
      val x = if (i == 0) 1f else 0f
      hall.next(x, x)
      l += hall.l * hall.l
      r += hall.r * hall.r
      both += hall.l * hall.r
    }
    assertTrue("$l $r", abs(10 * log10(l / r)) < 1.5)
    assertTrue("alike by ${both / sqrt(l * r)}", abs(both / sqrt(l * r)) < .2)
  }

  @Test
  fun asMuchComesOutAsWentIn() {
    // Of notes in the middle of the keyboard, one after another, on the left and on the right.
    var into = 0.0
    var out = 0.0
    for (key in 48..72) {
      val hall = Hall(rate)
      val step = 2 * PI * 440 * 2.0.pow((key - 69) / 12.0) / rate
      for (i in 0 until rate * 2) {
        val x = if (i < rate / 4) (sin(step * i) * sin(PI * 4 * i / rate)).toFloat() else 0f
        hall.next(if (key % 2 == 0) x else 0f, if (key % 2 == 0) 0f else x)
        into += x * x
        out += hall.l * hall.l + hall.r * hall.r
      }
    }
    assertEquals("$out of $into", 0.0, 10 * log10(out / into), 1.5)
  }

  @Test
  fun aSoundOnOneSideIsHeardOnBoth() {
    val hall = Hall(rate)
    var l = 0.0
    var r = 0.0
    for (i in 0 until rate) {
      hall.next(if (i == 0) 1f else 0f, 0f)
      l += hall.l * hall.l
      r += hall.r * hall.r
    }
    assertTrue("$l $r", l > r && r > l / 6)
  }

  @Test
  fun afterItIsClearedNothingIsLeft() {
    val hall = Hall(rate)
    repeat(rate / 4) { hall.next(sin(it * .05f), 0f) }
    assertTrue(hall.l != 0f || hall.r != 0f)
    hall.clear()
    repeat(rate / 4) {
      hall.next(0f, 0f)
      assertEquals(0f, hall.l, 0f)
      assertEquals(0f, hall.r, 0f)
    }
  }
}
