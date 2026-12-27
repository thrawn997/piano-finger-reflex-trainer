package com.pianoreflex.trainer

import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The recorded words, and how the app's own sound says them. */
class SpeechTest {
  private val rate = 48000

  /** What was reported of the lines, with the frame it was reported for. */
  private class Heard : Synth.Heard {
    val all = ArrayList<String>()
    val at = ArrayList<Long>()
    override fun began(line: Synth.Line, frame: Long) { all += "${line.text} began"; at += frame }
    override fun ended(line: Synth.Line, frame: Long, whole: Boolean) { all += "${line.text} ${if (whole) "ended" else "was cut off"}"; at += frame }
  }

  private val nobody = object : Synth.Told {
    override fun began(at: Long) = Unit
    override fun ended(at: Long, whole: Boolean) = Unit
  }

  /** A hum of one pitch, [ms] long, that swells and fades as a word does. */
  private fun hum(name: String, hertz: Double, ms: Int = 300, pan: Float = 0f): Synth.Line {
    val n = 24 * ms
    val samples = ShortArray(n) { (sin(2 * PI * hertz * it / 24000) * sin(PI * it / n) * 12000).toInt().toShort() }
    return Synth.Line(name, samples, 24000, intArrayOf(0), intArrayOf(n), intArrayOf(0), pan, nobody)
  }

  /** The next [ms] of it: left and right. */
  private fun Synth.play(ms: Int): Pair<FloatArray, FloatArray> {
    val frames = rate / 1000 * ms
    val left = FloatArray(frames)
    val right = FloatArray(frames)
    val block = FloatArray(384)
    for (from in 0 until frames step 192) {
      val count = minOf(192, frames - from)
      renderStereo(block, count)
      for (i in 0 until count) {
        left[from + i] = block[i * 2]
        right[from + i] = block[i * 2 + 1]
      }
    }
    return left to right
  }

  private fun loudness(a: FloatArray, from: Int = 0, until: Int = a.size) = sqrt((from until until).sumOf { (a[it] * a[it]).toDouble() } / (until - from))

  /** How much of [hertz] there is in a part of it. */
  private fun strength(a: FloatArray, hertz: Double, from: Int, until: Int): Double {
    var c = 0.0
    var s = 0.0
    for (i in from until until) {
      c += a[i] * cos(2 * PI * hertz * i / rate)
      s += a[i] * sin(2 * PI * hertz * i / rate)
    }
    return 2 * sqrt(c * c + s * s) / (until - from)
  }

  private fun ms(count: Int) = rate / 1000 * count

  @Test fun aHandIsCalledFromItsOwnSide() {
    val (left, right) = Synth(rate).run { say(hum("right", 500.0, pan = PromptVoice.SIDE), false); play(400) }
    val louder = 20 * log10(loudness(right) / loudness(left))
    assertTrue("$louder dB louder on the right", louder in 8.0..12.0)
    // It reaches the far ear a moment later, as it does in a room.
    fun match(late: Int) = (100 until right.size - 100).sumOf { (right[it] * left[it + late]).toDouble() }
    val late = (-40..40).maxBy { match(it) }
    assertTrue("$late samples later on the left", late in 8..20)
    // The left hand's is the same the other way round, and one for both hands comes from the middle.
    val (l, r) = Synth(rate).run { say(hum("left", 500.0, pan = -PromptVoice.SIDE), false); play(400) }
    assertEquals(loudness(right), loudness(l), 1e-4)
    assertEquals(loudness(left), loudness(r), 1e-4)
    val (a, b) = Synth(rate).run { say(hum("both", 500.0), false); play(400) }
    assertEquals(loudness(a), loudness(b), 1e-6)
  }

  @Test fun whenItIsHeardIsReportedToTheFrame() {
    val heard = Heard()
    val synth = Synth(rate).apply { this.heard = heard }
    synth.play(50)
    val began = synth.run { say(hum("one", 440.0), false); play(400) }.first
    assertEquals(listOf("one began", "one ended"), heard.all)
    val first = began.indexOfFirst { abs(it) > 1e-4f }
    assertEquals(ms(50).toLong(), heard.at[0])
    assertTrue("the sound begins at frame $first", first < 200)
    // It lasts as long as the recording does, at whatever rate that was made.
    assertEquals(ms(300).toLong(), heard.at[1] - heard.at[0])
    assertTrue(synth.silent())
  }

  @Test fun nothingIsHeardAboveWhatWasRecorded() {
    // An "s" is loudest up here. Were the samples between the recorded ones guessed too simply, the same would be heard once more, mirrored at 12 kHz.
    for (hertz in listOf(7000.0, 9000.0)) {
      val said = Synth(rate).run { say(hum("s", hertz), false); play(400) }.first
      val tone = strength(said, hertz, ms(100), ms(200))
      val mirrored = strength(said, 24000 - hertz, ms(100), ms(200))
      assertTrue("${20 * log10(mirrored / tone)} dB at ${24000 - hertz} Hz", mirrored < tone * .01)
    }
  }

  @Test fun aNewPromptTakesThePlaceOfTheOldOneWithoutAClick() {
    val heard = Heard()
    val synth = Synth(rate).apply { this.heard = heard }
    synth.say(hum("old", 300.0), false)
    val before = synth.play(150).first
    synth.say(hum("new", 700.0), false)
    val after = synth.play(400).first
    assertEquals(listOf("old began", "old was cut off", "new began", "new ended"), heard.all)
    // Nothing is left of the old one by the time the new one begins, a moment of quiet later.
    val from = (heard.at[2] - ms(150)).toInt()
    assertTrue("the new one begins ${from / 48} ms later", from in ms(15)..ms(40))
    assertEquals(0.0, loudness(after, ms(12), from), 1e-6)
    assertTrue(strength(after, 300.0, from, from + ms(250)) < .002)
    assertTrue(strength(after, 700.0, from, from + ms(250)) > .1)
    // The old one is taken away, not snapped off.
    val joined = before + after
    val step = (1 until joined.size).maxOf { abs(joined[it] - joined[it - 1]) }
    assertTrue("biggest step $step", step < .04f)
  }

  @Test fun aPromptWaitsForWhatIsSaidOfTheLastKeyAndOnlyTheNewestPromptWaits() {
    val heard = Heard()
    val synth = Synth(rate).apply { this.heard = heard }
    synth.say(hum("prompt", 400.0), false)
    synth.play(100)
    synth.say(hum("wrong hand", 500.0), false)
    synth.say(hum("prompt again", 600.0), true)
    synth.play(100)
    // The key is played right meanwhile, and the next prompt comes while the words about the last are still being said.
    synth.say(hum("next prompt", 700.0), true)
    synth.play(1000)
    assertEquals(listOf("prompt began", "prompt was cut off", "wrong hand began", "prompt again was cut off", "wrong hand ended", "next prompt began", "next prompt ended"), heard.all)
    // There is a breath between the two.
    val breath = heard.at[5] - heard.at[4]
    assertTrue("$breath frames", breath in ms(60)..ms(120))
  }

  @Test fun theRestOfTheSoundStepsBackForItAndReturns() {
    fun ring(speaks: Boolean): FloatArray = Synth(rate).run {
      noteOn(60, false)
      play(100)
      if (speaks) say(hum("prompt", 1500.0, 500), false)
      play(1200).first
    }
    val alone = ring(false)
    val under = ring(true)
    val c = 440.0 * Math.pow(2.0, -9 / 12.0)
    fun left(from: Int, until: Int) = strength(under, c, ms(from), ms(until)) / strength(alone, c, ms(from), ms(until))
    assertEquals(.5, left(100, 450), .03)
    assertEquals(1.0, left(900, 1150), .03)
  }

  @Test fun quietMeansQuiet() {
    val heard = Heard()
    val synth = Synth(rate).apply { this.heard = heard }
    synth.say(hum("one", 400.0), false)
    synth.say(hum("two", 400.0), true)
    synth.play(100)
    synth.hush()
    val rest = synth.play(200).first
    assertEquals(0.0, loudness(rest, ms(12), rest.size), 0.0)
    assertEquals(listOf("one began", "two was cut off", "one was cut off"), heard.all)
    assertTrue(synth.silent())
    synth.say(hum("three", 400.0), false)
    synth.allOff()
    synth.play(20)
    assertTrue(synth.silent())
  }

  // ---------------------------------------------------------------- The recordings

  private val voices = listOf(RecordedWords.FEMALE, RecordedWords.MALE).associateWith { voice ->
    RecordedWords.read(File("src/main/assets/voice/$voice.txt").readLines(), File("src/main/assets/voice/$voice.bin").readBytes())
  }
  private val words = voices.getValue(RecordedWords.FEMALE)

  @Test fun aTextIsSaidWithTheLongestRecordingsThereAre() {
    fun said(text: String) = words.pieces(text)?.joinToString(" | ") { "${it.words} ${it.restMs}" }
    val comma = RecordedWords.COMMA_MS
    val word = RecordedWords.WORD_MS
    val stop = RecordedWords.STOP_MS
    assertEquals("right, b $word", said("Right, B"))
    assertEquals("right 1, c $word", said("Right 1, C"))
    assertEquals("left, hold e with 5 $comma | then 2, b $word", said("Left, hold E with 5, then 2, B"))
    assertEquals("round complete $stop | step done. next: scale, right hand $stop", said("Round complete. Step done. Next: Scale, right hand."))
    assertEquals("didn't catch that $word", said("Didn\u2019t catch that"))
    assertEquals("right, 1 and 2 $word", said("Right, 1 and 2"))
    // No drill asks for this so far. It is put together from what there is.
    assertEquals("right 1 $comma | c sharp $word", said("Right 1, C sharp"))
    // There is no making do: what has a word in it that was never recorded is left to someone else.
    assertNull(said("Right 6, B"))
    assertNull(said("Right, H"))
    assertNull(words.line("Bravo", 0f))
  }

  @Test fun theQuietBetweenTwoRecordingsIsWhereTheMarkIs() {
    val line = words.line("Right, hold C with 1, then 3, E", .6f, nobody)!!
    assertEquals(2, line.from.size)
    assertEquals(listOf(0, RecordedWords.COMMA_MS), line.restMs.toList())
    // Each is all there, one after the other.
    val halves = listOf("Right, hold C with 1", "then 3, E").map { words.line(it, 0f)!!.samples.toList() }
    assertEquals(halves[0] + halves[1], line.samples.toList())
    assertEquals(listOf(0, halves[0].size), line.from.toList())
    assertEquals(listOf(halves[0].size, line.samples.size), line.until.toList())
    val heard = Heard()
    val synth = Synth(rate).apply { this.heard = heard }
    synth.say(line, false)
    val right = synth.play(line.ms() + 50).second
    assertEquals(line.ms().toDouble(), (heard.at[1] - heard.at[0]) / 48.0, 1.5)
    // After the first it is quiet for as long as the comma says, and the breath the recordings end and begin with.
    val end = ms(((line.until[0] - line.from[0]) / 24))
    assertTrue(loudness(right, end, end + ms(RecordedWords.COMMA_MS)) < .0005)
  }

  @Test fun aPromptIsShort() {
    // A player who listens cannot play before the last word of it.
    for ((voice, words) in voices) {
      fun usual(prompts: List<String>) = prompts.map { words.line(it, 0f)!!.ms() }.sorted().let { it[it.size / 2] }
      val white = StatsStore.WHITE_NOTES.toList()
      val letters = usual(listOf("Right", "Left").flatMap { hand -> white.map { "$hand, $it" } })
      val fingers = usual(listOf("Right", "Left", "Both").flatMap { hand -> (1..5).flatMap { finger -> white.map { "$hand $finger, $it" } } })
      assertTrue("$voice: a hand and a key take $letters ms", letters < 850)
      assertTrue("$voice: a hand, a finger and a key take $fingers ms", fingers < 1100)
    }
  }

  @Test fun everyRecordingIsAsLoudAsTheOthersAndBeginsAndEndsInQuiet() {
    assertEquals("both have recorded the same", words.known, voices.getValue(RecordedWords.MALE).known)
    assertTrue("${words.known.size} recordings", words.known.size > 250)
    for ((voice, words) in voices) for (name in words.known) {
      val line = words.line(name, 0f)!!
      val all = FloatArray(line.samples.size) { line.samples[it] / 32768f }
      // The loud part of it, in steps of 20 ms.
      val steps = (0..all.size - 480 step 480).map { 20 * log10(loudness(all, it, it + 480) + 1e-9) }
      val loud = steps.filter { it > steps.max() - 15 }.map { Math.pow(10.0, it / 10) }.average().let { 10 * log10(it) }
      assertEquals("$voice: $name is $loud dB", -17.0, loud, 1.5)
      assertTrue("$voice: $name", all.maxOf { abs(it) } < .95f)
      assertEquals("$voice: $name", 0f, all.first(), .002f)
      assertEquals("$voice: $name", 0f, all.last(), .002f)
      assertTrue("$voice: $name is ${line.ms()} ms long", line.ms() in 250..3200)
    }
  }

  @Test fun theVoicesDoNotCreak() {
    // People creak a little, a deep voice more than a high one: this is what the best takes have at most, and on the whole.
    for ((voice, most, usual) in listOf(Triple(RecordedWords.FEMALE, 6.0, 1.5), Triple(RecordedWords.MALE, 10.0, 4.0))) {
      val words = voices.getValue(voice)
      val rough = words.known.associateWith { name ->
        val line = words.line(name, 0f)!!
        creak(DoubleArray(line.samples.size) { line.samples[it] / 32768.0 }) / line.ms() * 100
      }
      assertEquals("$voice: per cent of a phrase that creak", emptyMap<String, Double>(), rough.filter { it.value > most })
      val mean = rough.values.average()
      assertTrue("$voice: on the whole $mean per cent creak", mean < usual)
    }
  }

  /**
   * For how many ms a word creaks, each of them counted by how loud it is. A voice that creaks, as many do where a sentence
   * ends, has periods that are not alike, or all at once far longer ones. On small speakers that is a rattle.
   */
  private fun creak(word: DoubleArray): Double {
    fun mean(a: DoubleArray, over: Int): DoubleArray {
      val sums = DoubleArray(a.size + 1)
      for (i in a.indices) sums[i + 1] = sums[i] + a[i]
      return DoubleArray(a.size) { (sums[minOf(a.size, it + (over + 1) / 2)] - sums[maxOf(0, it - over / 2)]) / over }
    }
    // Only the pitch and its first overtones, in 8 kHz.
    val low = mean(mean(word, 8), 8).let { all -> DoubleArray(all.size / 3) { all[it * 3] } }
    val slow = mean(low, 134)
    val longest = 160
    val x = DoubleArray(low.size + 2 * longest).also { for (i in low.indices) it[i + longest] = low[i] - slow[i] }
    val steps = low.size / 40
    val loud = DoubleArray(steps)
    val alike = DoubleArray(steps)
    val period = IntArray(steps)
    val breath = BooleanArray(steps)
    for (s in 0 until steps) {
      val at = longest + 40 * s
      loud[s] = 10 * log10((at - 40 until at + 40).sumOf { x[it] * x[it] } / 80 + 1e-12)
      // How much what comes before this moment is like what comes after it, for every length a period can have.
      val like = DoubleArray(longest + 1) { p ->
        var both = 0.0
        var before = 0.0
        var after = 0.0
        if (p >= 19) for (i in at - p until at) {
          both += x[i] * x[i + p]
          before += x[i] * x[i]
          after += x[i + p] * x[i + p]
        }
        if (before * after > 1e-18) both / sqrt(before * after) else 0.0
      }
      alike[s] = like.max()
      period[s] = like.indexOfFirst { it >= .97 * alike[s] }
      val around = maxOf(1, 120 * s - 120) until minOf(word.size, 120 * s + 120)
      breath[s] = around.sumOf { (word[it] - word[it - 1]).let { d -> d * d } } > .5 * around.sumOf { word[it] * word[it] }
    }
    val most = loud.max()
    val usual = period.filterIndexed { s, _ -> alike[s] > .9 && loud[s] > most - 12 }.sorted().let { it[it.size / 2] }
    val under = loud.indexOfFirst { it > most - 6 }
    return (under until steps).sumOf { s ->
      val even = alike[s] >= .86 && period[s] < 1.5 * usual && period[s] > usual / 1.6
      if (even || breath[s] || alike[s] < .55 || loud[s] < most - 26) 0.0 else 5 * Math.pow(10.0, (loud[s] - most) / 20)
    }
  }
}
