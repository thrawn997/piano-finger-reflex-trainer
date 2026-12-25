package com.pianoreflex.trainer

import java.io.File
import java.io.IOException
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The recorded piano and celesta that come with the app, heard through the sound engine that plays them. */
class RecordedSoundTest {
  private companion object {
    const val RATE = 48000
    const val BURST = 144
    val sounds = Sounds().apply {
      piano = instrument("piano")
      soft = instrument("piano-soft")
      celesta = instrument("celesta")
    }

    fun file(name: String) = File("src/main/assets/sound/$name")

    fun instrument(name: String): Instrument = Instrument.read(file("$name.txt").readLines(), file("$name.bin").readBytes())
  }

  private fun synth() = Synth(RATE, sounds)

  private fun Synth.mono(seconds: Double): FloatArray {
    val out = FloatArray((seconds * RATE / BURST).toInt() * BURST)
    val part = FloatArray(BURST)
    for (at in out.indices step BURST) {
      render(part, BURST)
      part.copyInto(out, at)
    }
    return out
  }

  private fun note(midi: Int, kind: Synth.Kind = Synth.Kind.PIANO, velocity: Int = Synth.DEFAULT_VELOCITY, ms: Int = Synth.HELD, seconds: Double = 1.5) =
    synth().apply { noteOn(midi, kind, velocity, ms) }.mono(seconds)

  /** The first half second of the recording there is of [key], as it is played but without the hall. */
  private fun alone(piano: Instrument, key: Int): FloatArray {
    val take = piano.take(key)!!
    val pace = take.pace(key, RATE)
    return FloatArray(RATE / 2) {
      val at = (it * pace).toInt()
      val on = it * pace - at
      (take.gain * (take.samples[at] * (1 - on) + take.samples[at + 1] * on)).toFloat()
    }
  }

  private fun level(x: FloatArray, from: Double, until: Double): Double {
    var sum = 0.0
    val a = (from * RATE).toInt()
    val b = (until * RATE).toInt()
    for (i in a until b) sum += x[i].toDouble() * x[i]
    return 10 * log10(sum / (b - a) + 1e-14)
  }

  private fun peak(x: FloatArray) = x.maxOf { abs(it) }

  private fun step(x: FloatArray) = (1 until x.size).maxOf { abs(x[it] - x[it - 1]) }

  /** By how many hundredths of a semitone partial [number] of [midi] is off in [x]. */
  private fun off(x: FloatArray, midi: Int, number: Int): Double {
    val from = (.12 * RATE).toInt()
    val n = minOf(x.size - from, RATE * 6 / 5)
    val window = DoubleArray(n) { x[from + it] * (.5 - .5 * cos(2 * PI * it / n)) }
    val f0 = 440 * 2.0.pow((midi - 69) / 12.0) * number
    fun strength(cents: Double): Double {
      val w = 2 * PI * f0 * 2.0.pow(cents / 1200) / RATE
      val c = 2 * cos(w)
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

  /** How loud it is to the ear, by the filter broadcasters use (ITU-R BS.1770), in dB. */
  private fun loudness(x: FloatArray, seconds: Double): Double {
    fun filter(x: DoubleArray, b: DoubleArray, a: DoubleArray): DoubleArray {
      var x1 = 0.0
      var x2 = 0.0
      var y1 = 0.0
      var y2 = 0.0
      return DoubleArray(x.size) {
        val y = b[0] * x[it] + b[1] * x1 + b[2] * x2 - a[0] * y1 - a[1] * y2
        x2 = x1; x1 = x[it]; y2 = y1; y1 = y
        y
      }
    }
    // The filter's numbers for 48000 samples a second, as the recommendation gives them.
    val head = filter(DoubleArray((seconds * RATE).toInt()) { x[it].toDouble() },
      doubleArrayOf(1.53512485958697, -2.69169618940638, 1.19839281085285), doubleArrayOf(-1.69065929318241, .73248077421585))
    val ear = filter(head, doubleArrayOf(1.0, -2.0, 1.0), doubleArrayOf(-1.99004745483398, .99007225036621))
    return 10 * log10(ear.sumOf { it * it } / ear.size + 1e-14)
  }

  @Test
  fun everyKeyIsInTuneAndNoneStandsOut() {
    val loud = (36..96).associateWith { key ->
      val x = note(key)
      // What the ear goes by: the string itself in the treble, and in the bass what it has in common with the others.
      val off = off(x, key, if (key >= 66) 1 else if (key >= 48) 2 else 3)
      // A piano is tuned a little wide, the more so towards its ends.
      assertTrue("key $key is $off off", abs(off) < if (key in 41..84) 6.0 else 13.0)
      loudness(x, .5)
    }
    for (key in 37..96) assertTrue("$key by ${loud.getValue(key) - loud.getValue(key - 1)} dB", abs(loud.getValue(key) - loud.getValue(key - 1)) < 2)
    // Some of that is the hall, which makes more of one tone than of the next. The recordings by themselves are closer.
    for (piano in listOf(sounds.piano!!, sounds.soft!!)) (36..96).map { it to loudness(alone(piano, it), .5) }.zipWithNext { (_, last), (key, next) ->
      assertTrue("$key by ${next - last} dB, without the hall", abs(next - last) < 1.3)
    }
    assertTrue("$loud", loud.values.max() - loud.values.min() < 11)
    for (key in 72..100) assertTrue("bell $key", abs(off(note(key, Synth.Kind.CHIME), key, 1)) < 2)
  }

  @Test
  fun itIsAsLoudAsTheSinesItStandsInFor() {
    for (key in listOf(48, 55, 60, 64, 72)) {
      val sines = Synth(RATE).apply { noteOn(key, Synth.DEFAULT_VELOCITY) }.mono(.6)
      assertEquals("key $key", loudness(sines, .5), loudness(note(key), .5), 3.5)
    }
  }

  @Test
  fun aKeyIsHeardAtOnceAndWithoutAClick() {
    for ((kind, keys) in listOf(Synth.Kind.PIANO to (36..96), Synth.Kind.CHIME to (72..100))) for (key in keys) {
      val x = note(key, kind, seconds = .08)
      val levels = (0 until 60).map { level(x, it / 1000.0, it / 1000.0 + .0015) }
      val soon = levels.indexOfFirst { it > levels.max() - 12 }
      assertTrue("$kind $key is there after $soon ms", soon <= 5)
      assertTrue("$kind $key begins with ${x[0]}", abs(x[0]) < .01f)
    }
  }

  @Test
  fun tenFingersAndThePedalStayClean() {
    val ten = intArrayOf(36, 48, 52, 55, 60, 64, 67, 72, 76, 79)
    for (velocity in listOf(Synth.DEFAULT_VELOCITY, 110)) {
      // Added up from notes that were played one by one it would be far too loud.
      val sum = FloatArray(RATE / BURST * BURST)
      for (key in ten) note(key, velocity = velocity, seconds = 1.0).forEachIndexed { i, v -> sum[i] += v }
      assertTrue("${peak(sum)}", peak(sum) > 1.2f)
      val chord = synth().apply { for (key in ten) noteOn(key, velocity) }.mono(1.0)
      assertTrue("${peak(chord)}", peak(chord) < .85f)
      // It is the same sound, only turned down: in every hundredth of a second there is next to nothing in it that is not in the notes.
      val part = RATE / 100
      for (at in part until sum.size - part step part) {
        var both = 0.0
        var alone = 0.0
        var all = 0.0
        for (i in at until at + part) { both += sum[i].toDouble() * chord[i]; alone += sum[i].toDouble() * sum[i]; all += chord[i].toDouble() * chord[i] }
        val strange = 1 - both * both / (alone * all)
        assertTrue("velocity $velocity after ${at * 1000 / RATE} ms: $strange", strange < if (at < 3 * part) .03 else .001)
      }
    }

    val synth = synth()
    synth.sustain(true)
    for (chord in 0 until 6) {
      for (key in ten) synth.noteOn(key + chord % 3, 120)
      val x = synth.mono(.4)
      assertTrue(peak(x) <= 1f)
      for (key in ten) synth.noteOff(key + chord % 3)
    }
    synth.sustain(false)
    synth.mono(5.0)
    assertTrue(synth.silent())
  }

  @Test
  fun aNoteOfASongEndsWhenItIsWritten() {
    val short = note(60, ms = 300, seconds = 2.0)
    val long = note(60, ms = 1200, seconds = 2.0)
    assertEquals(level(long, .1, .28), level(short, .1, .28), .01)
    assertTrue("still there", level(long, .5, .6) > level(long, .1, .2) - 15)
    assertTrue("gone but for the hall", level(short, .5, .6) < level(long, .5, .6) - 14)
    assertTrue(step(short) < .12f)
  }

  @Test
  fun aNoteNobodyLetsGoDiesAwayByItself() {
    val x = note(60, ms = Synth.ALONE, seconds = 5.0)
    assertTrue("rings", level(x, .4, .5) > level(x, .05, .15) - 12)
    assertTrue("dies away", level(x, 1.6, 1.7) < level(x, .4, .5) - 30)
    assertTrue("slowly", level(x, .75, .85) > level(x, .4, .5) - 24)
    assertEquals(0f, x.last(), 0f)
  }

  @Test
  fun aKeyThatIsHeldRingsOnAndEndsInSilence() {
    val x = note(48, seconds = 9.0)
    assertTrue("rings for seconds", level(x, 2.5, 2.7) > level(x, .1, .3) - 32)
    assertEquals(0f, x.last(), 0f)
    assertTrue(step(x) < .12f)
  }

  @Test
  fun aSoftKeyIsQuieterAndDarker() {
    for (key in listOf(48, 60, 76)) {
      // Every time it is taken from its neighbour, an octave higher counts for twice as much.
      fun treble(x: FloatArray): Double {
        var high = x
        repeat(3) { high = FloatArray(x.size) { if (it == 0) 0f else high[it] - high[it - 1] } }
        return level(high, 0.0, .5) - level(x, 0.0, .5)
      }
      var last: FloatArray? = null
      for (velocity in listOf(20, 50, 80, 110)) {
        val x = note(key, velocity = velocity, seconds = .6)
        last?.let {
          assertTrue("$key at $velocity", level(x, 0.0, .5) > level(it, 0.0, .5) + 2)
          assertTrue("$key at $velocity: ${treble(x)} after ${treble(it)}", treble(x) > treble(it) + if (velocity == 50) -.1 else 1.5)
        }
        last = x
      }
    }
  }

  @Test
  fun aKeyStruckALittleHarderIsNeverHeardAsMuchSofterOrDarker() {
    // From one velocity to the next the recordings change, somewhere in between.
    for (key in 36..96 step 3) {
      val steps = (70..94).map { velocity ->
        val x = note(key, velocity = velocity, seconds = .6)
        val high = FloatArray(x.size) { if (it == 0) 0f else x[it] - x[it - 1] }
        loudness(x, .5) to level(high, 0.0, .5) - level(x, 0.0, .5)
      }
      for ((last, next) in steps.zipWithNext()) {
        assertTrue("$key: ${last.first} to ${next.first} dB", next.first - last.first in -1.2..1.0)
        assertTrue("$key: ${last.second} to ${next.second} dB", abs(next.second - last.second) < 1.5)
      }
      assertTrue("$key", steps.last().first > steps.first().first + 3)
    }
  }

  @Test
  fun theHammerIsHeard() {
    for ((name, piano) in listOf("piano" to sounds.piano!!, "soft" to sounds.soft!!)) {
      val strikes = (48..84 step 3).map { key ->
        // What is above 1 kHz: in the first hundredth of a second, and a little later, when only the string is left.
        val take = piano.take(key)!!
        val hold = exp(-2 * PI * 1000 / take.rate)
        var high = DoubleArray(take.samples.size) { take.samples[it].toDouble() }
        repeat(2) {
          val from = high
          high = DoubleArray(from.size)
          for (i in 1 until from.size) high[i] = hold * (high[i - 1] + from[i] - from[i - 1])
        }
        fun level(from: Double, until: Double) = 10 * log10(high.slice((from * take.rate).toInt() until (until * take.rate).toInt()).sumOf { it * it } / (until - from))
        level(0.0, .01) - level(.1, .3)
      }
      assertTrue("$name: $strikes", strikes.average() > 2 && strikes.min() > -5)
    }
  }

  @Test
  fun aBellRingsOnWithoutASeamWhereItsRecordingIsPlayedOverAndOver() {
    for (key in 54..100) {
      val take = sounds.celesta!!.take(key)!!
      val x = take.samples
      val most = x.maxOf { abs(it.toInt()) }
      assertTrue("$key", take.loop in 1 until x.size && take.left < 1)
      // What comes before the part is what it ends with.
      for (back in 1..4) assertEquals("bell $key", x[take.loop - back].toDouble(), x[x.size - back].toDouble(), most * .012)
    }
    for (key in listOf(72, 79, 84, 88, 91, 96)) {
      val x = note(key, Synth.Kind.CHIME, ms = Synth.ALONE, seconds = 6.0)
      assertTrue("rings", level(x, .9, 1.0) > level(x, .0, .1) - 45)
      assertEquals("bell $key", 0f, x.last(), 0f)
    }
  }

  @Test
  fun untilARecordingIsReadItsNotesAreMadeOfSines() {
    val none = Sounds()
    assertNull(none.piano)
    assertTrue(peak(Synth(RATE, none).apply { noteOn(60, 96) }.mono(.2)) > .1f)
    // From the next note on it is the recording that is played, by the synthesizer that is running.
    val synth = Synth(RATE, none)
    synth.noteOn(60, 96)
    val before = synth.mono(.3)
    none.piano = sounds.piano
    synth.noteOn(72, 96)
    val after = synth.mono(.3)
    assertTrue(peak(before) > .1f && peak(after) > .1f)
    assertTrue(maxOf(step(before), step(after)) < .2f)
  }

  @Test
  fun everyKeyThereIsHasARecording() {
    for (key in 0..127) {
      assertNotNull("piano $key", sounds.piano!!.take(key))
      assertNotNull("soft $key", sounds.soft!!.take(key))
      assertNotNull("celesta $key", sounds.celesta!!.take(key))
    }
    assertNull(sounds.piano!!.take(-1))
    assertNull(sounds.piano!!.take(128))
    // Within reach of its own key, so that none sounds like a voice that is played too fast.
    for (key in 34..96) assertTrue("$key", abs(sounds.piano!!.take(key)!!.key - key) <= 3)
  }

  @Test
  fun whatIsNotARecordingIsRefused() {
    val list = file("celesta.txt").readLines()
    assertThrows(IOException::class.java) { Instrument.read(listOf("32000", "60\t0\t127"), ByteArray(10)) }
    assertThrows(IOException::class.java) { Instrument.read(list, ByteArray(100)) }
    // Cut short it is still read, and what is missing is only noise: nothing waits for more.
    val short = file("celesta.bin").readBytes().copyOf(41000)
    assertNotNull(Instrument.read(list, short).take(96))
  }
}
