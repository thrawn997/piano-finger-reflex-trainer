package com.pianoreflex.trainer

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The band's time, which is counted in the frames of the sound itself. */
class BandTest {
  private val begun = ArrayList<Pair<BandBar, Long>>()
  private var played = 0L
  private val band = Band { bar, at -> begun += bar to at }

  private fun bar(number: Int, vararg notes: BandNote, beats: Int = 4, bpm: Int = 97) = BandBar(number, beats, bpm, notes.toList())
  private fun chime(at: Float) = BandNote(Synth.Kind.CHIME, 72, at, 0f, 96)

  /** So many blocks of sound, with a clock that shows how many frames there have been. */
  private fun blocks(count: Int, synth: Synth? = null, each: Int = BLOCK) = FloatArray(count * each).also { all ->
    val mix = FloatArray(2 * each)
    repeat(count) { block ->
      band.frames(synth, each, RATE) { played + it }
      synth?.renderStereo(mix, each)
      for (i in 0 until each) all[block * each + i] = mix[2 * i]
      played += each
    }
  }

  @Test fun barsFollowEachOtherWithoutAGap() {
    val long = 4 * 60.0 / 97 * RATE
    band.next(bar(0))
    var number = 0
    while (begun.size < 40) {
      val before = begun.size
      blocks(1)
      if (begun.size > before) band.next(bar(++number))
    }
    for ((i, told) in begun.withIndex()) {
      assertEquals(i, told.first.number)
      assertTrue("bar $i begins at ${told.second} and not ${i * long}", abs(told.second - i * long) <= i + 1)
    }
  }

  @Test fun itWaitsForABarThatIsNotThereYetAndTakesTheNewestThatIs() {
    blocks(10)
    assertTrue("nothing to play", begun.isEmpty())
    band.next(bar(0))
    band.next(bar(1))
    blocks(1)
    assertEquals(listOf(1), begun.map { it.first.number })
    assertEquals(10L * BLOCK, begun.single().second)
    blocks((5 * RATE) / BLOCK)
    assertEquals("nothing comes after it", 1, begun.size)
    val now = played
    band.next(bar(2, bpm = 60, beats = 3))
    band.frames(null, BLOCK, RATE) { played + it }
    assertEquals("and it goes on with the first block there is", now, begun.last().second)
  }

  @Test fun theLastBarBeginsWithTheNextBeatAndNothingComesAfterIt() {
    val beat = 60.0 / 97 * RATE
    band.next(bar(0))
    blocks(((1.4 * beat) / BLOCK).toInt())
    band.next(bar(1))
    band.last(bar(2))
    blocks((8 * beat / BLOCK).toInt())
    assertEquals(listOf(0, 2), begun.map { it.first.number })
    assertTrue("${begun[1].second}", abs(begun[1].second - 2 * beat) <= 1)
  }

  @Test fun aNoteIsHeardFromTheBlockItsBeatIsIn() {
    val synth = Synth(RATE, Sounds())
    band.next(bar(0, chime(1.5f)))
    val beat = 60.0 / 97 * RATE
    val sound = blocks((3 * beat / BLOCK).toInt(), synth)
    val first = sound.indexOfFirst { abs(it) > 1e-6f }
    assertTrue("$first for ${1.5 * beat}", first <= 1.5 * beat + BLOCK / 4 && first >= 1.5 * beat - BLOCK)
  }

  @Test fun theBandIsSilentWithoutItsRecordingsAndTheRestPlaysOn() {
    val synth = Synth(RATE, Sounds())
    band.next(bar(0, BandNote(Synth.Kind.BASS, 36, 0f, 4f, 96), BandNote(Synth.Kind.KIT, 38, 0f, 0f, 96), BandNote(Synth.Kind.STRINGS, 60, 0f, 4f, 96)))
    assertTrue(blocks(200, synth).all { it == 0f })
    synth.noteOn(60, Synth.Kind.PIANO)
    assertTrue(blocks(20, synth).any { abs(it) > .01f })
  }

  @Test fun withNothingToPlayItOnABarGoesByInMilliseconds() {
    val begun = ArrayList<Long>()
    val band = Band { _, at -> begun += at }
    band.next(bar(0, chime(0f), bpm = 60))
    var now = 1000L
    repeat(300) {
      band.frames(null, 16, 1000) { now + it }
      now += 16
      if (begun.size == 1) band.next(bar(1, bpm = 60))
    }
    assertEquals(listOf(1000L, 5000L), begun)
  }

  /** What is left of a block may be less than what can still be told apart from nothing, so far into a bar. */
  @Test(timeout = 20_000) fun itDoesNotStandStillWhenALongBarFollowsAShortOne() {
    for ((rate, each) in listOf(1000 to 16, RATE to BLOCK)) for (bpm in 60..130) {
      var number = 0
      val band = Band { _, _ -> number++ }
      band.next(bar(0, beats = 1, bpm = bpm))
      var gone = 0
      while (number < 6 && gone < 60 * rate) {
        val before = number
        band.frames(null, each, rate) { gone.toLong() + it }
        gone += each
        if (number > before) band.next(bar(number, beats = 1 + 3 * (number % 2), bpm = bpm - 7 * (number % 3)))
      }
      assertEquals("$bpm beats a minute", 6, number)
    }
  }

  companion object {
    private const val RATE = 48_000
    private const val BLOCK = 192
  }
}
