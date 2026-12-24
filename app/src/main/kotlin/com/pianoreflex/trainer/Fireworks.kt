package com.pianoreflex.trainer

/**
 * Fireworks over the far shore, apart from how they are drawn: a light climbs from behind the hills and opens into
 * a star of golden sparks, one for each star a song was played for. After all three, a few small round ones follow
 * in the colours of the studio.
 */
internal class Fireworks {
  /** For the shaders: metres right of the middle and up from the waterline, seconds since it opened, which is under 0 while it climbs, and how wide it opens. */
  val bursts = FloatArray(MOST * 4)
  val hues = FloatArray(MOST * 3)
  private val opens = LongArray(MOST) { NEVER }

  init {
    for (i in 0 until MOST) {
      PLACES.copyInto(bursts, i * 4, i * 3, i * 3 + 2)
      for (part in 0..2) hues[i * 3 + part] = (HUES[i] shr (16 - 8 * part) and 255) / 255f
    }
  }

  fun show(stars: Int, now: Long) {
    for (i in 0 until MOST) opens[i] = if (if (i < 3) i < stars else stars >= 3) now + opensAt(i) else NEVER
  }

  /** Brings all of them to [now], for the next picture. */
  fun settle(now: Long) {
    for (i in 0 until MOST) {
      val age = now - opens[i]
      bursts[i * 4 + 2] = age / 1000f
      bursts[i * 4 + 3] = if (age in -CLIMB_MS until GONE_MS) PLACES[i * 3 + 2] else 0f
    }
  }

  fun busy(now: Long) = opens.any { now - it < GONE_MS }

  companion object {
    /** As many as the shaders have room for. */
    const val MOST = 6
    const val CLIMB_MS = 750L
    const val GONE_MS = 2400L
    private const val NEVER = -1_000_000L

    /** When each opens, after a song is over. The stars on the card and the chimes come with them. */
    @JvmStatic fun opensAt(i: Int) = if (i < 3) CLIMB_MS + 420L * i else 2100L + 160L * (i - 3)

    /** Where each opens, clear of the moon and of the road's middle, and how wide. */
    private val PLACES = floatArrayOf(
      -.33f, .330f, .155f, .42f, .325f, .155f, 0f, .355f, .185f,
      -.18f, .270f, .080f, .29f, .250f, .080f, -.50f, .250f, .075f)
    private val HUES = intArrayOf(0xFFC445, 0xFFC445, 0xFFC445, 0x73E0FF, 0xFF7AB3, 0x59FFA8)
  }
}
