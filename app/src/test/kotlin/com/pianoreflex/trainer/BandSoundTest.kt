package com.pianoreflex.trainer

import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The recordings of the band, in all that it can be asked to play. */
class BandSoundTest {
  private companion object {
    const val RATE = 48000
    const val BURST = 144
    val sounds = Sounds().apply {
      piano = instrument("piano")
      soft = instrument("piano-soft")
      celesta = instrument("celesta")
      bass = instrument("bass")
      tines = instrument("tines")
      harp = instrument("harp")
      strings = instrument("strings")
      kit = instrument("kit")
    }

    fun instrument(name: String): Instrument =
      Instrument.read(File("src/main/assets/sound/$name.txt").readLines(), File("src/main/assets/sound/$name.bin").readBytes())

    val PITCHED = listOf(Synth.Kind.BASS, Synth.Kind.TINES, Synth.Kind.HARP, Synth.Kind.STRINGS)

    /** Every bar there is, as empty and as full as it gets, and every ending. */
    val bars = JamMood.entries.flatMap { mood ->
      (0..JamMusic.FULLEST).flatMap { full -> (0 until 4 * mood.bars).map { JamMusic.bar(mood, it, full, null, it % 5 == 0) } } + JamMusic.end(mood, 9)
    }

    /** The keys each instrument is asked for, and how hard at least and at most. */
    val asked: Map<Synth.Kind, Map<Int, IntRange>> = bars.flatMap { it.notes }.groupBy { it.kind }
      .mapValues { (_, notes) -> notes.groupBy { it.midi }.mapValues { (_, same) -> same.minOf { it.velocity }..same.maxOf { it.velocity } } }
  }

  private fun heard(kind: Synth.Kind, midi: Int, velocity: Int, seconds: Double) = Synth(RATE, sounds).run {
    noteOn(midi, kind, velocity, Synth.ALONE)
    render(seconds)
  }

  private fun Synth.render(seconds: Double) = FloatArray((seconds * RATE / BURST).toInt() * BURST).also { out ->
    val part = FloatArray(BURST)
    for (at in out.indices step BURST) {
      render(part, BURST)
      part.copyInto(out, at)
    }
  }

  private fun level(x: FloatArray, from: Double = 0.0, until: Double = x.size / RATE.toDouble()): Double {
    val part = (from * RATE).toInt() until (until * RATE).toInt()
    return 10 * log10(part.sumOf { x[it].toDouble() * x[it] } / part.count() + 1e-14)
  }

  /** By how many hundredths of a semitone partial [number] of [midi] is off in [x]. */
  private fun off(x: FloatArray, midi: Int, number: Int): Double {
    val from = (.15 * RATE).toInt()
    val n = minOf(x.size - from, RATE)
    val window = DoubleArray(n) { x[from + it] * (.5 - .5 * cos(2 * PI * it / n)) }
    fun strength(cents: Double): Double {
      val c = 2 * cos(2 * PI * 440 * 2.0.pow((midi - 69) / 12.0 + cents / 1200) * number / RATE)
      var s1 = 0.0
      var s2 = 0.0
      for (v in window) { val s0 = v + c * s1 - s2; s2 = s1; s1 = s0 }
      return ln(s1 * s1 + s2 * s2 - c * s1 * s2)
    }
    val grid = (-40..40 step 4).map { strength(it.toDouble()) }
    val best = grid.indices.maxBy { grid[it] }.coerceIn(1, grid.size - 2)
    val (l, m, r) = grid.subList(best - 1, best + 2)
    return -40 + 4 * (best + (l - r) / (2 * (l - 2 * m + r)))
  }

  @Test fun everythingItPlaysHasARecordingOfAKeyThatIsNear() {
    assertEquals(PITCHED + Synth.Kind.KIT, asked.keys.filter { it != Synth.Kind.CHIME }.sorted())
    for (kind in PITCHED) for (midi in asked.getValue(kind).keys) {
      val take = sounds.of(kind).take(midi)
      assertNotNull("$kind $midi", take)
      assertTrue("$kind $midi is played with ${take!!.key}", abs(take.key - midi) <= 7)
    }
    // No drum stands in for another.
    for (drum in asked.getValue(Synth.Kind.KIT).keys) assertEquals(drum, sounds.kit!!.take(drum)?.key)
  }

  @Test fun itIsInTuneWithThePiano() {
    // Little of the lowest partial of a bass is left for small speakers, and the strings are many, each a little off.
    val off = PITCHED.flatMap { kind -> asked.getValue(kind).keys.sorted().map { kind to off(heard(kind, it, 80, 1.3), it, if (kind == Synth.Kind.BASS) 2 else 1) to it } }
    val wrong = off.filter { (of, _) -> abs(of.second) >= if (of.first == Synth.Kind.STRINGS) 9 else 5 }
    assertTrue("$wrong", wrong.isEmpty())
  }

  @Test fun itIsHeardOnTheBeatAndWithoutAClick() {
    for ((kind, keys) in asked) for ((midi, velocity) in keys) {
      val x = heard(kind, midi, velocity.last, .30)
      assertTrue("$kind $midi begins with ${x[0]}", abs(x[0]) < .01f)
      if (kind == Synth.Kind.STRINGS) continue
      val levels = (0 until 90).map { level(x, it / 1000.0, it / 1000.0 + .002) }
      val soon = levels.indexOfFirst { it > levels.max() - 12 }
      // A brush that goes round on the skin has no beginning to speak of.
      assertTrue("$kind $midi is there after $soon ms", soon <= if (kind == Synth.Kind.KIT) 60 else 12)
    }
  }

  @Test fun theFullestBandLeavesThePlayerOnTopAndRoomForThem() {
    val player = level(heard(Synth.Kind.PIANO, 67, Synth.DEFAULT_VELOCITY, .5))
    val all = StringBuilder("the player ${player} dB")
    var good = true
    for (mood in JamMood.entries) for (full in intArrayOf(0, JamMusic.FULLEST)) {
      val synth = Synth(RATE, sounds)
      var number = 0
      val band = Band { _, _ -> }.apply { next(JamMusic.bar(mood, number++, full)) }
      val seconds = 8 * mood.beats * 60.0 / mood.bpm
      val x = FloatArray((seconds * RATE / BURST).toInt() * BURST)
      val part = FloatArray(BURST)
      for (at in x.indices step BURST) {
        band.frames(synth, BURST, RATE) { band.next(JamMusic.bar(mood, number++, full)); 0L }
        synth.render(part, BURST)
        part.copyInto(x, at)
      }
      all.append("\n${mood.id} as full as $full: ${level(x)} dB, peak ${x.maxOf { abs(it) }}")
      good = good && level(x) < player - 2 && level(x) > player - 20 && x.maxOf { abs(it) } < .8f
    }
    assertTrue("$all", good)
  }
}
