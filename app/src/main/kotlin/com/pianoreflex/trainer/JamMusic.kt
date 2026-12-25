package com.pianoreflex.trainer

import kotlin.math.abs
import kotlin.random.Random

/**
 * A chord of a jam, for so many [bars]: what is written on its lantern, the key the bass has, what it is made of, and what of it the others
 * play, both as semitones over C.
 */
internal class JamChord(val name: String, val bars: Int, val bass: Int, val tones: List<Int>, val colour: List<Int>)

/** A few notes for the player to play after the celesta: their keys, and the beats of the bar they come on. */
internal class JamCall(val keys: List<Int>, val at: List<Float>)

/** A bar of a jam, and how it came to be as it is: how [full] it is, and whether the celesta has something in it to be played back. */
internal class JamBar(val mood: JamMood, number: Int, val full: Int, val call: JamCall?, val last: Boolean, beats: Int, bpm: Int, notes: List<BandNote>) :
  BandBar(number, beats, bpm, notes) {
  val chord = mood.chordAt(if (last) 0 else number).first
}

/** What the band plays: how fast, in bars of how many beats, which keys fit, and the chords, round and round. */
internal enum class JamMood(val id: String, val bpm: Int, val beats: Int, scale: String, val chords: List<JamChord>) {
  STILL_WATER("still-water", 72, 4, "C D E G A", listOf(
    chord("C", "C E G", "D E G B"), chord("Am", "A C E", "C E G B"), chord("F", "F A C", "A C E G"), chord("G", "G D", "A C D F"),
    chord("C", "C E G", "D E G B"), chord("Am", "A C E", "C E G B"), chord("Dm", "D F A C", "F A C E"), chord("G", "G D", "A C D F"))),
  NIGHT_TRAIN("night-train", 96, 4, "A C D D# E G", listOf(
    chord("Am", "A C E G", "G B C E"), chord("Dm", "D F A C", "F A C E"), chord("Am", "A C E G", "G B C E", 2), chord("Dm", "D F A C", "F A C E", 2),
    chord("Am", "A C E G", "G B C E", 2), chord("F", "F A C E", "A C E G"), chord("E", "E G# B D", "F G# B D"), chord("Am", "A C E G", "G B C E"),
    chord("E", "E G# B D", "F G# B D"))),
  HARBOUR_LIGHTS("harbour-lights", 88, 4, "D E F G A B C", listOf(
    chord("Dm", "D F A", "F A C E"), chord("G", "G B D", "F A B E"), chord("Dm", "D F A", "F A C E"), chord("G", "G B D", "F A B E"),
    chord("F", "F A C", "A C E G"), chord("Em", "E G B", "G B D E"), chord("Dm", "D F A", "F A C E", 2))),
  PAPER_LANTERNS("paper-lanterns", 66, 4, "F# G# A# C# D#", listOf(
    chord("F\u266F", "F# A# C#", "G# A# C# D#"), chord("D\u266Fm", "D# F# A#", "F# G# A# C#"), chord("B", "B D# F#", "D# F# A# C#"),
    chord("C\u266F", "C# G#", "F# G# C# D#"))),
  FIRST_SNOW("first-snow", 96, 3, "F G A C D", listOf(
    chord("F", "F A C", "A C E G", 2), chord("Dm", "D F A", "F A C E", 2), chord("B\u266D", "Bb D F", "D F A C", 2), chord("C", "C G", "Bb D F G", 2),
    chord("F", "F A C", "A C E G", 2), chord("Am", "A C E", "C E G A", 2), chord("B\u266D", "Bb D F", "D F A C", 2), chord("C", "C G", "Bb D F G", 2)));

  /** The keys that fit, as semitones over C. */
  val scale = keys(scale)
  /** After so many bars it begins again. */
  val bars = chords.sumOf { it.bars }

  /** The chord of a bar, and which of its bars that is. */
  fun chordAt(bar: Int): Pair<JamChord, Int> {
    var left = bar.mod(bars)
    for (chord in chords) if (left < chord.bars) return chord to left else left -= chord.bars
    error("no bar $bar")
  }

  fun fits(midi: Int) = midi.mod(12) in scale

  /** The one that comes after it. */
  val next get() = entries[(ordinal + 1) % entries.size]

  /** What a key is called in it: in F there is a B flat, and no A sharp. */
  fun name(midi: Int) = if (this == FIRST_SNOW && midi.mod(12) == 10) "B\u266D" else FallingStar.name(midi)

  companion object {
    fun of(id: String?) = entries.firstOrNull { it.id == id }
  }
}

private fun keys(names: String) = names.split(' ').map { name ->
  ("C D EF G A B".indexOf(name[0]) + when (name.drop(1)) { "#" -> 1; "b" -> -1; else -> 0 }).mod(12)
}

private fun chord(name: String, tones: String, colour: String, bars: Int = 1) = keys(tones).let { JamChord(name, bars, LOWEST + (it[0] - LOWEST).mod(12), it, keys(colour)) }

/** The lowest key the bass has: what is under it is not heard from speakers as small as those of the glasses. */
private const val LOWEST = 31

/** Writes the bars of a jam. The same bar, as full, is always the same. */
internal object JamMusic {
  /** How full it can get. */
  const val FULLEST = 3
  /** The fewest and the most notes the celesta plays for the player. */
  const val SHORTEST = 3
  const val LONGEST = 6
  private const val CALLED = 88
  private const val TRIES = 60
  private val IN_FOUR = listOf(listOf(0f, 1f, 2f), listOf(0f, 1f, 1.5f, 2f), listOf(0f, 1f, 1.5f, 2f, 3f), listOf(0f, .5f, 1f, 1.5f, 2f, 3f))
  private val IN_THREE = listOf(listOf(0f, 1f, 2f), listOf(0f, 1f, 1.5f, 2f), listOf(0f, .5f, 1f, 1.5f, 2f), listOf(0f, .5f, 1f, 1.5f, 2f, 2.5f))
  /** Where the middle of a beat is where the time swings. */
  private const val SWUNG = 2f / 3f

  // The kit, as General MIDI has it.
  private const val KICK = 36
  private const val RIM = 37
  private const val BRUSH = 38
  private const val SLAP = 39
  private const val SWIRL = 40
  private const val TOM = 41
  private const val HAT_FOOT = 44
  private const val RIDE = 51
  private const val TUMBA = 64
  private const val TRIANGLE = 81
  private const val SHAKER = 82
  private const val BELLS = 83

  private class Sheet(val mood: JamMood, val number: Int, val full: Int) {
    val notes = ArrayList<BandNote>()
    val chance = Random(mood.ordinal * 1000 + number.mod(mood.bars * 4))
    val chord = mood.chordAt(number).first
    /** Which bar of its chord it is, and whether that goes on after it. */
    val inChord = mood.chordAt(number).second
    val goesOn = inChord + 1 < chord.bars
    val after = mood.chordAt(number + 1).first

    /** With a force that is never quite the same. */
    fun play(kind: Synth.Kind, midi: Int, at: Float, beats: Float, force: Int) {
      notes += BandNote(kind, midi, at, beats, (force + chance.nextInt(-4, 5)).coerceIn(1, 127))
    }

    fun drum(midi: Int, force: Int, vararg at: Float) { for (t in at) play(Synth.Kind.KIT, midi, t, 0f, force) }
    fun bass(midi: Int, at: Float, beats: Float, force: Int) = play(Synth.Kind.BASS, midi, at, beats, force)
    fun chord(kind: Synth.Kind, keys: List<Int>, at: Float, beats: Float, force: Int) { for (midi in keys) play(kind, midi, at, beats, force) }

    /** The keys of the chord the others have, from [low] on, each as near to it as there is one: from chord to chord they hardly move. */
    fun colour(low: Int) = chord.colour.map { low + (it - low).mod(12) }.sorted()

    /** The same for many players at once, with no two notes that rub: of these the one stays that is the chord's own. */
    fun pad(low: Int): List<Int> = colour(low).toMutableList().also { keys ->
      while (true) {
        val i = (1 until keys.size).firstOrNull { keys[it] - keys[it - 1] == 1 } ?: break
        keys.removeAt(if (keys[i - 1].mod(12) in chord.tones) i else i - 1)
      }
    }

    val fifth = chord.bass + 7

    /** Up the keys that fit, [count] of them from [low] on. */
    fun run(low: Int, count: Int) = generateSequence(low) { it + 1 }.filter { mood.fits(it) }.take(count).toList()
  }

  /** [call]: what the celesta plays in it. [cheer]: a harp runs up through it. */
  fun bar(mood: JamMood, number: Int, full: Int, call: JamCall? = null, cheer: Boolean = false): JamBar {
    val sheet = Sheet(mood, number, full.coerceIn(0, FULLEST))
    when (mood) {
      JamMood.STILL_WATER -> sheet.water()
      JamMood.NIGHT_TRAIN -> sheet.train()
      JamMood.HARBOUR_LIGHTS -> sheet.harbour()
      JamMood.PAPER_LANTERNS -> sheet.lanterns()
      JamMood.FIRST_SNOW -> sheet.snow()
    }
    call?.let { for ((midi, at) in it.keys zip it.at) sheet.play(Synth.Kind.CHIME, midi, at, 0f, CALLED) }
    if (cheer) with(sheet) {
      drum(TRIANGLE, 78, 0f)
      for ((i, midi) in run(67, 10).withIndex()) play(Synth.Kind.HARP, midi, i / 8f, 0f, 76 + 3 * i)
    }
    return JamBar(mood, number, sheet.full, call, false, mood.beats, mood.bpm, sheet.notes)
  }

  /**
   * A tune of [size] notes for the bar [number], on keys of [reach] about its middle: it begins and ends on the chord, and goes from each note
   * to one that is near.
   */
  fun call(mood: JamMood, number: Int, size: Int, reach: IntRange, chance: Random): JamCall {
    val middle = (reach.first + reach.last) / 2
    val fitting = reach.filter { mood.fits(it) }
    val keys = fitting.filter { it in middle - 7..middle + 9 }.ifEmpty { fitting }
    val tones = mood.chordAt(number).first.tones
    val rhythm = (if (mood.beats == 3) IN_THREE else IN_FOUR).let { it[size.coerceIn(SHORTEST, LONGEST) - SHORTEST] }
      .map { if (mood == JamMood.NIGHT_TRAIN && it % 1f == .5f) it - .5f + SWUNG else it }
    fun tune(): List<Int> {
      var at = keys.indices.filter { keys[it].mod(12) in tones }.randomOrNull(chance) ?: 0
      var way = if (chance.nextBoolean()) 1 else -1
      return rhythm.indices.map { i ->
        if (i > 0) {
          if (chance.nextFloat() < .35f) way = -way
          val step = if (chance.nextFloat() < .7f) 1 else 2
          if (at + way * step !in keys.indices) way = -way
          at = (at + way * step).coerceIn(keys.indices)
        }
        keys[at]
      }
    }
    fun good(tune: List<Int>) = tune.last().mod(12) in tones && tune.zipWithNext().all { (a, b) -> a != b } && tune.toSet().size > tune.size / 2
    return JamCall(generateSequence { tune() }.take(TRIES).let { all -> all.firstOrNull(::good) ?: all.first() }, rhythm)
  }

  /** The last bar: the chord it all began with, and a harp that runs up to the top of it. */
  fun end(mood: JamMood, number: Int): JamBar {
    val sheet = Sheet(mood, 0, FULLEST)
    with(sheet) {
      bass(chord.bass, 0f, 3.6f, 92)
      chord(Synth.Kind.STRINGS, pad(55), 0f, 2.6f, 66)
      for ((i, midi) in colour(57).withIndex()) play(Synth.Kind.TINES, midi, .06f * i, 3.4f, 72)
      drum(SWIRL, 80, 0f)
      drum(TRIANGLE, 78, 0f)
      val run = run(62, 11)
      for ((i, midi) in run.withIndex()) play(Synth.Kind.HARP, midi, .3f + 1.1f * i / run.size, 0f, 62 + 2 * i)
      play(Synth.Kind.CHIME, 84 + mood.scale[0].let { if (it > 6) it - 12 else it }, 1.6f, 0f, 90)
    }
    return JamBar(mood, number, FULLEST, null, true, 4, mood.bpm.coerceIn(66, 88), sheet.notes)
  }

  /** Slow and even: a chord that opens note by note, over a bass that moves twice in a bar. */
  private fun Sheet.water() {
    chord(Synth.Kind.STRINGS, pad(55), 0f, 4.1f, 54 + 3 * full)
    bass(chord.bass, 0f, if (full > 0) 2.9f else 3.9f, 90)
    if (full > 0) bass(fifth, 3f, .95f, 74)
    val up = colour(57).let { it + (it[0] + 12) }
    val way = if (number % 2 == 0) listOf(0, 1, 2, 3, 4, 3, 2, 1) else listOf(1, 2, 3, 4, 2, 3, 1, 2)
    for (i in 0 until if (full > 0) 8 else 4) play(Synth.Kind.TINES, up[way[i]], i / 2f, 4f - i / 2f, if (i == 0) 74 else if (i % 2 == 0) 66 else 60)
    if (full >= 1) drum(SWIRL, 74, 1f, 3f)
    if (full >= 2) {
      drum(KICK, 66, 0f, 2.5f)
      for (i in 0..7) drum(SHAKER, if (i % 2 == 0) 50 else 66, i / 2f)
      if (number % 2 == 1) for ((i, midi) in run(67, 7).withIndex()) play(Synth.Kind.HARP, midi, 2.25f + i / 4f, 0f, 66 + 3 * i)
    }
    if (full >= 3) {
      drum(RIDE, 66, 0f, 1f, 2f, 3f)
      drum(BRUSH, 66, 1f, 3f)
    }
  }

  /** A slow blues that swings, with a bass that walks. */
  private fun Sheet.train() {
    fun off(beat: Int) = beat + SWUNG
    if (full == 0) {
      bass(chord.bass, 0f, 1.9f, 92)
      bass(fifth, 2f, 1.9f, 84)
      chord(Synth.Kind.TINES, colour(53), 0f, 3f, 62)
    } else {
      val third = chord.bass + (chord.tones[1] - chord.bass).mod(12)
      val octave = chord.bass + 12
      val steps = if (inChord == 0) listOf(chord.bass, third, fifth) else listOf(octave, fifth, third)
      for ((i, midi) in steps.withIndex()) bass(midi, i.toFloat(), .92f, if (i == 0) 94 else 86)
      bass(lead(steps.last(), if (goesOn) octave else after.bass), 3f, .92f, 88)
      val hits = when (number % 4) { 0 -> listOf(0f to .5f, off(1) to .7f); 1 -> listOf(off(0) to .5f, off(2) to .4f); 2 -> listOf(0f to .4f, off(2) to .8f); else -> listOf(off(1) to .5f, off(3) to .3f) }
      for ((at, beats) in hits) chord(Synth.Kind.TINES, colour(53), at, beats, if (at % 1f == 0f) 76 else 70)
      drum(RIDE, 66, 0f, 2f)
      drum(RIDE, 82, 1f, 3f)
      drum(RIDE, 60, off(1), off(3))
    }
    drum(HAT_FOOT, 82, 1f, 3f)
    drum(SWIRL, 66, 0f, 2f)
    if (full >= 2) {
      drum(KICK, 56, 0f, 1f, 2f, 3f)
      for (beat in 0..3) if (chance.nextFloat() < .4f) drum(BRUSH, 52, off(beat))
      if (number % 4 == 3) drum(SLAP, 80, off(2), 3f, off(3))
    }
    if (full >= 3) {
      chord(Synth.Kind.STRINGS, pad(60), 0f, 4.1f, 56)
      drum(BRUSH, 80, 1f, 3f)
    }
  }

  /** One step short of [to], on the side that is nearer to [from], among the keys of A minor. */
  private fun lead(from: Int, to: Int) = listOf(1, -1).map { way -> generateSequence(to + way) { it + way }.first { it.mod(12) in JamMood.HARBOUR_LIGHTS.scale } }
    .filter { it != from }.minBy { abs(it - from) }

  /** A bossa nova: the stick on the rim has its pattern over two bars, and the bass leans into every other beat. */
  private fun Sheet.harbour() {
    val first = number % 2 == 0
    if (full == 0) {
      bass(chord.bass, 0f, 1.9f, 90)
      bass(fifth, 2f, 1.9f, 82)
      chord(Synth.Kind.TINES, colour(53), 0f, 3.2f, 62)
      drum(SHAKER, 60, 0f, 1f, 2f, 3f)
      return
    }
    bass(chord.bass, 0f, 1.4f, 92)
    bass(fifth, 1.5f, .45f, 76)
    bass(fifth, 2f, 1.4f, 86)
    bass(if (goesOn) chord.bass else chord.bass + 12, 3.5f, .45f, 76)
    for (at in if (first) floatArrayOf(0f, 1f, 2.5f) else floatArrayOf(.5f, 2f, 3.5f)) chord(Synth.Kind.TINES, colour(53), at, .6f, if (at == 0f) 76 else 70)
    drum(RIM, 74, *if (first) floatArrayOf(0f, 1.5f, 3f) else floatArrayOf(1f, 2.5f))
    if (full >= 2) {
      for (i in 0..15) drum(SHAKER, if (i % 4 == 0) 74 else if (i % 2 == 0) 60 else 46, i / 4f)
      drum(KICK, 66, 0f, 1.5f, 2f, 3.5f)
      drum(TUMBA, 66, 3f, 3.5f)
    } else for (i in 0..7) drum(SHAKER, if (i % 2 == 0) 66 else 54, i / 2f)
    if (full >= 3) {
      chord(Synth.Kind.STRINGS, pad(60), 0f, 4.1f, 58)
      if (!first) for ((i, midi) in run(72, 8).withIndex()) play(Synth.Kind.HARP, midi, 2f + i / 4f, 0f, 66 + 3 * i)
      drum(TUMBA, 58, 1.75f)
    }
  }

  /** Nothing but black keys: a harp, long notes under it, and a drum far away. */
  private fun Sheet.lanterns() {
    chord(Synth.Kind.STRINGS, colour(56), 0f, 4.1f, 54 + 3 * full)
    bass(chord.bass, 0f, if (full >= 2) 2.4f else 3.9f, 88)
    if (full >= 2) bass(fifth, 2.5f, 1.4f, 74)
    val all = (colour(61) + colour(73)).sorted()
    val way = when { full == 0 -> listOf(0, 2, 4, 5); number % 2 == 0 -> listOf(0, 1, 2, 3, 4, 5, 6, 4); else -> listOf(1, 3, 5, 7, 6, 4, 3, 2) }
    for ((i, k) in way.withIndex()) play(Synth.Kind.HARP, all[k], i * 4f / way.size, 0f, if (i == 0) 84 else 70)
    if (number % 2 == 0) drum(TRIANGLE, 70, 0f)
    if (full >= 1) drum(TOM, 72, 0f, 2.5f)
    if (full >= 2) for ((i, midi) in colour(57).withIndex()) play(Synth.Kind.TINES, midi, 2f + .05f * i, 1.8f, 62)
    if (full >= 3) {
      for (i in 0..7) drum(SHAKER, if (i % 2 == 0) 56 else 66, i / 2f)
      drum(SWIRL, 72, 1f, 3f)
      val high = run(85, 5)
      for (beat in 0..3) if (chance.nextFloat() < .6f) play(Synth.Kind.CHIME, high[chance.nextInt(high.size)], beat + .5f, 0f, 70)
    }
  }

  /** A waltz in the snow, with sleigh bells. A chord lasts two bars. */
  private fun Sheet.snow() {
    if (inChord == 0) chord(Synth.Kind.STRINGS, pad(57), 0f, 6.1f, 54 + 3 * full)
    bass(if (inChord == 0) chord.bass else fifth, 0f, 1.4f, 90)
    val hand = colour(62)
    for (beat in 1..2) {
      play(Synth.Kind.HARP, hand[if (beat == 1) 0 else 1], beat.toFloat(), 0f, 70)
      play(Synth.Kind.HARP, hand[if (beat == 1) 2 else 3], beat.toFloat(), 0f, 74)
    }
    if (number % 4 == 0) drum(TRIANGLE, 74, 0f)
    if (full >= 1) {
      drum(BELLS, 74, 0f)
      drum(BELLS, 58, 1f, 2f)
    }
    if (full >= 2) {
      drum(TOM, 60, 0f)
      drum(BRUSH, 58, 1f, 2f)
      if (inChord == 1) for ((i, midi) in (colour(72) + colour(84).take(2)).withIndex()) play(Synth.Kind.CHIME, midi, i / 2f, 0f, 74)
    }
    if (full >= 3) {
      drum(BELLS, 50, .5f, 1.5f, 2.5f)
      drum(RIDE, 58, 0f, 1f, 2f)
      if (inChord == 0) for ((i, midi) in colour(60).withIndex()) play(Synth.Kind.TINES, midi, .05f * i, 2.6f, 66)
    }
  }
}
