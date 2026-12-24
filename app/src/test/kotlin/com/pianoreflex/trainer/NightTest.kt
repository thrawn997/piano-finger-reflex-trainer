package com.pianoreflex.trainer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NightTest {
  private fun Night.colours() = listOf(night, ridge, dusk, light)
  private fun Night.weather() = Weather.values().filter { air[it.ordinal] > 0f }

  @Test fun everySongHasItsNightAndItIsAlwaysTheSame() {
    val nights = SongChart.library.map { Night.of(it.id) }
    for ((song, night) in SongChart.library.zip(nights)) assertSame(song.id, night, Night.of(song.id))
    assertTrue("they are not all alike", nights.distinct().size >= 8)
    assertTrue("a colour is never see-through", nights.all { it.colours().all { colour -> colour ushr 24 == 255 } })
  }

  @Test fun fewSongsHaveWeatherAndThoseAskForIt() {
    val with = SongChart.library.associate { it.title to Night.of(it.id).weather() }.filterValues { it.isNotEmpty() }
    assertEquals(mapOf(
      "Jingle Bells" to Weather.SNOW, "Good King Wenceslas" to Weather.SNOW, "The First Noel" to Weather.SNOW,
      "Sakura Sakura (Two Hands)" to Weather.PETALS, "Rain on Glass (Two Hands)" to Weather.RAIN, "Lantern Waltz" to Weather.LANTERNS,
    ).mapValues { listOf(it.value) }, with)
  }

  @Test fun oneNightTurnsIntoAnotherByDegrees() {
    val snow = Night.of("jingle-bells")
    assertEquals(Night.LAKE.colours(), Night.LAKE.towards(snow, 0f).colours())
    assertEquals(snow.colours(), Night.LAKE.towards(snow, 1f).colours())
    val between = Night.LAKE.towards(snow, .5f)
    assertArrayEquals(floatArrayOf(.5f, 0f, 0f, 0f), between.air, 0f)
    fun red(rgb: Int) = rgb shr 16 and 255
    assertEquals((red(Night.LAKE.dusk) + red(snow.dusk)) / 2f, red(between.dusk).toFloat(), 1f)
  }
}
