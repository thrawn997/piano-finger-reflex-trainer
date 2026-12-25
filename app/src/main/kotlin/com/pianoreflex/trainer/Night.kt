package com.pianoreflex.trainer

import kotlin.random.Random

/** What comes down over the lake, or goes up from it, in the order the shaders are told of it. */
internal enum class Weather { SNOW, PETALS, RAIN, LANTERNS }

/** The night the lake lies in: the sky at its top, the far mountains, the dusk behind them, the light, and what is in the air. */
internal class Night private constructor(val night: Int, val ridge: Int, val dusk: Int, val light: Int, val air: FloatArray) {
  constructor(night: Long, ridge: Long, dusk: Long, light: Long, weather: Weather? = null) :
    this(night.toInt(), ridge.toInt(), dusk.toInt(), light.toInt(), FloatArray(4) { if (weather?.ordinal == it) 1f else 0f })

  /** The light the moon and the dusk lay on the water. */
  val warm = mix(dusk, light, .45f)

  val weather get() = Weather.values().firstOrNull { air[it.ordinal] == 1f }

  /** Part of the way from this night to [other]. */
  fun towards(other: Night, t: Float) = Night(mix(night, other.night, t), mix(ridge, other.ridge, t), mix(dusk, other.dusk, t),
    mix(light, other.light, t), FloatArray(4) { air[it] + (other.air[it] - air[it]) * t })

  companion object {
    /** The lake's own, where the lessons are. */
    val LAKE = Night(0xFF18235B, 0xFF525CCC, 0xFFFF91A5, 0xFFFFEFC1)
    private val songs = listOf(
      LAKE,
      Night(0xFF0C3053, 0xFF076D87, 0xFF67F5C4, 0xFFF7FFE2),
      Night(0xFF451E52, 0xFFA54071, 0xFFFFAE66, 0xFFFFF6CA),
      Night(0xFF231557, 0xFF703BBE, 0xFFE8A3FF, 0xFFFFE4EC),
      Night(0xFF10244F, 0xFF2262BE, 0xFF65DAFA, 0xFFEEFFFF),
    )
    private val snow = Night(0xFF10244F, 0xFF2E62B8, 0xFF8FDCFF, 0xFFF4FBFF, Weather.SNOW)
    private val blossom = Night(0xFF2B1657, 0xFF7D45B4, 0xFFFF9FC6, 0xFFFFE9F0, Weather.PETALS)
    private val rain = Night(0xFF0C2747, 0xFF1F5F8F, 0xFF6FC9E8, 0xFFE4F6FF, Weather.RAIN)
    private val lanterns = Night(0xFF2E1A55, 0xFF8A3F72, 0xFFFFA45E, 0xFFFFF0C4, Weather.LANTERNS)

    /**
     * The night of a song, always the same one, on its card and over the lake. [random] is started from its [id], and
     * used once.
     */
    fun of(id: String, random: Random = Random(id.hashCode())): Night {
      val any = songs.random(random)
      return when (id.removeSuffix("-two-hands")) {
        "jingle-bells", "good-king-wenceslas", "the-first-noel" -> snow
        "sakura-sakura" -> blossom
        "rain-on-glass" -> rain
        "lantern-waltz" -> lanterns
        else -> any
      }
    }

    /** The night a jam in this mood is played in. */
    fun of(mood: JamMood) = when (mood) {
      JamMood.STILL_WATER -> songs[1]
      JamMood.NIGHT_TRAIN -> rain
      JamMood.HARBOUR_LIGHTS -> songs[2]
      JamMood.PAPER_LANTERNS -> lanterns
      JamMood.FIRST_SNOW -> snow
    }

    fun mix(a: Int, b: Int, t: Float): Int {
      fun part(shift: Int) = ((a shr shift and 255) + ((b shr shift and 255) - (a shr shift and 255)) * t).toInt() shl shift
      return part(24) or part(16) or part(8) or part(0)
    }
  }
}
