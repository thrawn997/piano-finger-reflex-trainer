package com.pianoreflex.trainer

/**
 * Where the keys of a keyboard are across it, in white-key widths from the middle of a C.
 *
 * A white key is as wide as any other at its front, and they lie side by side there. Further up, where
 * the black keys are, what shows of a white key is its tail, which runs between two black keys or beside
 * one, and the tails are not in the middle of their keys: the tail of a C lies to the left of the
 * middle of the C, and the tail of an E to the right of the middle of the E. Nor is a black key over the
 * crack between its two white keys. The black keys are spread so that the tails between them are all as
 * wide as each other, which puts C sharp and F sharp to the left of their cracks and E flat and B flat
 * to the right.
 *
 * A mark that is to be seen on its key up there has to be drawn on the tail. Drawn over the middle of
 * the front of a white key, it lies as much as five millimetres to one side of the tail and half across
 * the black key next to it.
 *
 * @param blackWidth how wide a black key is.
 * @param blacks the middle of each of the five black keys of an octave, from the left edge of its C.
 */
internal class KeyShape private constructor(val blackWidth: Float, private val blacks: FloatArray) {
  // The two edges of the tail of each white key, from the left edge of the C.
  private val tails = Array(7) { white ->
    val left = BLACK_LEFT_OF[white]?.let { blacks[it] + blackWidth / 2 } ?: if (white < 3) 0f else 3f
    val right = BLACK_RIGHT_OF[white]?.let { blacks[it] - blackWidth / 2 } ?: if (white < 3) 3f else 7f
    left to right
  }

  /**
   * The middle of what shows of a key among the black keys: of a black key itself, and of the tail of
   * a white one. [semitone] is counted from a C, and may be below it or more than an octave above.
   */
  fun tail(semitone: Int): Float {
    val octave = Math.floorDiv(semitone, 12)
    val within = Math.floorMod(semitone, 12)
    val black = BLACK[within]
    val fromEdge = if (black >= 0) blacks[black] else tails[WHITE[within]].let { (it.first + it.second) / 2 }
    return octave * 7 + fromEdge - .5f
  }

  /** How wide that is: a black key, or the tail of a white one. */
  fun tailWidth(semitone: Int): Float {
    val within = Math.floorMod(semitone, 12)
    return if (BLACK[within] >= 0) blackWidth else tails[WHITE[within]].let { it.second - it.first }
  }

  /** The middle of a key where it is played at the front: a white key's own middle, a black key where it is. */
  fun front(semitone: Int): Float {
    val within = Math.floorMod(semitone, 12)
    return if (BLACK[within] >= 0) tail(semitone) else (Math.floorDiv(semitone, 12) * 7 + WHITE[within]).toFloat()
  }

  companion object {
    /** Which of the five black keys each of the twelve keys is, or -1, and which of the seven white ones. */
    private val BLACK = intArrayOf(-1, 0, -1, 1, -1, -1, 2, -1, 3, -1, 4, -1)
    private val WHITE = intArrayOf(0, -1, 1, -1, 2, 3, -1, 4, -1, 5, -1, 6)
    /** The black key on the left of each white key's tail, and on its right, where there is one. */
    private val BLACK_LEFT_OF = arrayOf<Int?>(null, 0, 1, null, 2, 3, 4)
    private val BLACK_RIGHT_OF = arrayOf<Int?>(0, 1, null, 2, 3, 4, null)
    /** The cracks between white keys that the black keys are near, from the left edge of the C. */
    private val CRACKS = floatArrayOf(1f, 2f, 4f, 5f, 6f)

    fun isBlack(semitone: Int) = BLACK[Math.floorMod(semitone, 12)] >= 0

    /**
     * A piano: three white keys share two black ones and four share three, and in each group every
     * tail is as wide as the others. Makers differ by a fraction of a millimetre.
     */
    fun evenTails(blackWidth: Float): KeyShape {
      val low = (3 - 2 * blackWidth) / 3
      val high = (4 - 3 * blackWidth) / 4
      return KeyShape(blackWidth, floatArrayOf(
        low + blackWidth / 2, 2 * low + 1.5f * blackWidth,
        3 + high + blackWidth / 2, 3 + 2 * high + 1.5f * blackWidth, 3 + 3 * high + 2.5f * blackWidth))
    }

    /** A keyboard drawn with each black key over the crack between its white keys, as the studio's own is. */
    fun onTheCracks(blackWidth: Float) = KeyShape(blackWidth, CRACKS.copyOf())

    /** A full-sized keyboard: white keys 23.6 mm wide and black keys 13.7 mm. */
    val PIANO = evenTails(13.7f / 23.6f)
    val STUDIO = onTheCracks(2 * StudioKeys.BLACK_HALF_WIDTH / StudioKeys.PITCH)
  }
}
