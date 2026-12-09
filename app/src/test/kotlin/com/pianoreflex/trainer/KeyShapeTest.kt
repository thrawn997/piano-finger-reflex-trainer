package com.pianoreflex.trainer

import org.junit.Assert.*
import org.junit.Test

/** Where the keys are up among the black keys, which is where the notes of a song land on them. */
class KeyShapeTest {
  private val mm = 23.6f

  @Test fun onAPianoTheTailsOfTheWhiteKeysAreAsWideAsEachOtherAndNotInTheMiddleOfTheirKeys() {
    val piano = KeyShape.PIANO
    // In white-key widths from the middle of C: every key of the octave, C to B.
    val expected = floatArrayOf(-.1934f, .4034f, 1f, 1.5966f, 2.1934f, 2.7823f, 3.3549f, 3.9274f, 4.5f, 5.0726f, 5.6451f, 6.2177f)
    for (semitone in 0..11) assertEquals("key $semitone", expected[semitone], piano.tail(semitone), .0002f)
    // From left to right, and no two nearer than half a black key: every key has a place of its own.
    for (semitone in 1..11) assertTrue(piano.tail(semitone) - piano.tail(semitone - 1) > piano.blackWidth * .95f)
    // C, D and E share two black keys and their tails are as wide as each other; so are those of F, G, A and B.
    for (white in listOf(0, 2, 4)) assertEquals(14.47f, piano.tailWidth(white) * mm, .02f)
    for (white in listOf(5, 7, 9, 11)) assertEquals(13.33f, piano.tailWidth(white) * mm, .02f)
    for (black in listOf(1, 3, 6, 8, 10)) assertEquals(13.7f, piano.tailWidth(black) * mm, .01f)
    // The tail of a C is four and a half millimetres to the left of the middle of the C, and that of a B five to the right.
    assertEquals(-4.56f, (piano.tail(0) - piano.front(0)) * mm, .02f)
    assertEquals(0f, piano.tail(2) - piano.front(2), .0001f)
    assertEquals(4.56f, (piano.tail(4) - piano.front(4)) * mm, .02f)
    assertEquals(-5.14f, (piano.tail(5) - piano.front(5)) * mm, .02f)
    assertEquals(5.14f, (piano.tail(11) - piano.front(11)) * mm, .02f)
    // A black key is not over the crack between its white keys, except A flat.
    assertEquals(-2.28f, (piano.tail(1) - .5f) * mm, .02f)
    assertEquals(2.28f, (piano.tail(3) - 1.5f) * mm, .02f)
    assertEquals(-3.42f, (piano.tail(6) - 3.5f) * mm, .02f)
    assertEquals(4.5f, piano.tail(8), .0001f)
    assertEquals(3.42f, (piano.tail(10) - 5.5f) * mm, .02f)
    // Nothing that shows of one key lies over another: tails and black keys tile the octave without a gap.
    var edge = -.5f
    for (semitone in 0..11) {
      assertEquals("left edge of key $semitone", edge, piano.tail(semitone) - piano.tailWidth(semitone) / 2, .0002f)
      edge = piano.tail(semitone) + piano.tailWidth(semitone) / 2
    }
    assertEquals(6.5f, edge, .0002f)
  }

  @Test fun everyOctaveIsLikeTheOneItWasMeasuredIn() {
    val piano = KeyShape.PIANO
    for (semitone in 0..11) {
      assertEquals(piano.tail(semitone) + 7f, piano.tail(semitone + 12), .0001f)
      assertEquals(piano.tail(semitone) - 14f, piano.tail(semitone - 24), .0001f)
      assertEquals(piano.tailWidth(semitone), piano.tailWidth(semitone - 12), 0f)
      assertEquals(KeyShape.isBlack(semitone), KeyShape.isBlack(semitone + 12))
      assertEquals(KeyShape.isBlack(semitone), KeyShape.isBlack(semitone - 12))
    }
    assertEquals(listOf(1, 3, 6, 8, 10), (0..11).filter { KeyShape.isBlack(it) })
    assertEquals(7f, piano.front(12), 0f)
    assertEquals(-1f, piano.front(-1), 0f)
  }

  @Test fun theStudiosOwnKeysHaveTheirBlackKeysOverTheCracks() {
    val studio = KeyShape.STUDIO
    for ((black, crack) in listOf(1 to .5f, 3 to 1.5f, 6 to 3.5f, 8 to 4.5f, 10 to 5.5f)) {
      assertEquals(crack, studio.tail(black), .0001f)
      // Where the board itself has the key.
      assertEquals(StudioKeys.keyX(black) - StudioKeys.keyX(0), studio.tail(black) * StudioKeys.PITCH, .0001f)
    }
    assertEquals(2 * StudioKeys.BLACK_HALF_WIDTH, studio.blackWidth * StudioKeys.PITCH, .0001f)
    // The tail of a D is in the middle of the D there too; that of an E is what is left to the right of E flat.
    assertEquals(1f, studio.tail(2), .0001f)
    assertEquals(2.1413f, studio.tail(4), .0002f)
    assertEquals(-.1413f, studio.tail(0), .0002f)
  }
}
