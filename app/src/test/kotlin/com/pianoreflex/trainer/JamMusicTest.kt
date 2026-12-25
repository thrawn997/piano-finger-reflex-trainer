package com.pianoreflex.trainer

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the band of a jam plays, looked at note by note. */
class JamMusicTest {
  private fun String.keys() = split(' ').map { name ->
    ("C D EF G A B".indexOf(name[0]) + when (name.drop(1)) { "#" -> 1; "b" -> 11; else -> 0 }).mod(12)
  }.toSet()

  private fun all(told: (JamMood, Int, Int, JamBar) -> Unit) {
    for (mood in JamMood.entries) for (full in 0..JamMusic.FULLEST) for (number in 0 until 2 * mood.bars) told(mood, number, full, JamMusic.bar(mood, number, full))
  }

  private fun JamBar.of(kind: Synth.Kind) = notes.filter { it.kind == kind }
  private fun name(mood: JamMood, number: Int, full: Int) = "${mood.id}, bar $number, $full full"

  @Test fun everyMoodHasItsKeysAndItsChords() {
    assertEquals("C D E G A".keys(), JamMood.STILL_WATER.scale.toSet())
    assertEquals("the blue note is one of them", "A C D D# E G".keys(), JamMood.NIGHT_TRAIN.scale.toSet())
    assertEquals("nothing but white keys", "C D E F G A B".keys(), JamMood.HARBOUR_LIGHTS.scale.toSet())
    assertEquals("nothing but black keys", "C# D# F# G# A#".keys(), JamMood.PAPER_LANTERNS.scale.toSet())
    assertEquals("F G A C D".keys(), JamMood.FIRST_SNOW.scale.toSet())
    val roots = mapOf("C" to 0, "D\u266Fm" to 3, "C\u266F" to 1, "F\u266F" to 6, "B\u266D" to 10, "Am" to 9, "Dm" to 2, "Em" to 4, "E" to 4, "F" to 5, "G" to 7, "B" to 11)
    for (mood in JamMood.entries) for (chord in mood.chords) {
      val root = roots.getValue(chord.name)
      assertEquals("${mood.id}: ${chord.name}", root, chord.bass.mod(12))
      assertEquals(chord.name, root, chord.tones[0])
      if (chord.name.endsWith("m")) assertTrue(chord.name, (root + 3) % 12 in chord.tones && (root + 4) % 12 !in chord.tones)
      assertTrue(chord.name, (root + 7) % 12 in chord.tones)
      assertTrue("some of the lit keys are those of ${chord.name}", chord.tones.any { it in mood.scale })
    }
    assertEquals("a blues has twelve bars", 12, JamMood.NIGHT_TRAIN.bars)
    assertEquals(JamMood.entries.toSet(), generateSequence(JamMood.STILL_WATER) { it.next }.take(5).toSet())
    assertSame(JamMood.FIRST_SNOW, JamMood.of("first-snow"))
  }

  @Test fun everyNoteBelongsToItsChordOrToTheKeysThatAreLit() = all { mood, number, full, bar ->
    val chord = mood.chordAt(number).first
    for (note in bar.notes) {
      assertTrue(name(mood, number, full), note.at >= 0f && note.at < bar.beats && note.velocity in 1..127)
      if (note.kind == Synth.Kind.KIT) continue
      val key = note.midi.mod(12)
      // A bass that walks steps into the next chord from beside it.
      if (note.kind == Synth.Kind.BASS && note.at == 3f && mood == JamMood.NIGHT_TRAIN && full > 0) {
        val to = JamMusic.bar(mood, number + 1, full).of(Synth.Kind.BASS).first().midi
        assertTrue("${name(mood, number, full)}: ${note.midi} to $to", abs(to - note.midi) in 1..2)
      } else assertTrue("${name(mood, number, full)}: ${note.midi} of the ${note.kind} with ${chord.name}", key in chord.tones || key in chord.colour || key in mood.scale)
    }
  }

  @Test fun theBassBeginsEveryBarOnItsChordAndNeverStrikesAKeyTwiceRunningWhereItWalks() = all { mood, number, full, bar ->
    val chord = mood.chordAt(number).first
    val bass = bar.of(Synth.Kind.BASS)
    assertEquals(name(mood, number, full), 0f, bass.first().at)
    assertTrue(name(mood, number, full), bass.first().midi.mod(12) in chord.tones)
    if (mood == JamMood.NIGHT_TRAIN && full > 0) assertTrue("${name(mood, number, full)}: ${bass.map { it.midi }}", bass.zipWithNext().all { (a, b) -> a.midi != b.midi })
    assertTrue("the glasses' speakers have no deeper keys", bass.all { it.midi >= 31 })
  }

  @Test fun noTwoStringsRub() = all { mood, number, full, bar ->
    val strings = bar.of(Synth.Kind.STRINGS).map { it.midi }.sorted()
    assertTrue("${name(mood, number, full)}: $strings", strings.zipWithNext().all { (a, b) -> b - a >= 2 })
  }

  @Test fun theFullerItIsTheMoreIsPlayedAndTheSameBarIsAlwaysTheSame() {
    for (mood in JamMood.entries) {
      val round = (0..JamMusic.FULLEST).map { full -> (0 until 2 * mood.bars).sumOf { JamMusic.bar(mood, it, full).notes.size } }
      assertTrue("${mood.id}: $round", round.zipWithNext().all { (less, more) -> more > less })
      fun told(bar: BandBar) = bar.notes.map { listOf(it.kind, it.midi, it.at, it.beats, it.velocity) }
      assertEquals(told(JamMusic.bar(mood, 3, 2)), told(JamMusic.bar(mood, 3, 2)))
      // Not all can sound at once, and none may be cut off for want of a voice.
      assertTrue(mood.id, (0 until 2 * mood.bars).all { JamMusic.bar(mood, it, JamMusic.FULLEST).notes.size < 2 * Synth.VOICES })
    }
  }

  @Test fun theCelestasTunesAreOnLitKeysAndBeginAndEndOnTheChord() {
    for (mood in JamMood.entries) for (size in JamMusic.SHORTEST..JamMusic.LONGEST) for (number in 0 until mood.bars) for (seed in 0..9) for (reach in listOf(48..72, 60..72, 60..83)) {
      val tune = JamMusic.call(mood, number, size, reach, Random(seed))
      val chord = mood.chordAt(number).first
      val told = "${mood.id}, bar $number over ${chord.name}, in $reach: ${tune.keys}"
      assertEquals(told, size, tune.keys.size)
      assertEquals(told, size, tune.at.size)
      assertTrue(told, tune.keys.all { it in reach && mood.fits(it) })
      assertTrue(told, tune.keys.first().mod(12) in chord.tones && tune.keys.last().mod(12) in chord.tones)
      assertTrue("$told goes on with every note", tune.keys.zipWithNext().all { (a, b) -> a != b })
      assertTrue("$told in small steps", tune.keys.zipWithNext().all { (a, b) -> abs(a - b) <= 7 })
      assertTrue(told, tune.at.zipWithNext().all { (a, b) -> b > a } && tune.at.last() < mood.beats)
      val bar = JamMusic.bar(mood, number, 0, tune)
      assertEquals(told, tune.keys, bar.notes.filter { it.kind == Synth.Kind.CHIME }.map { it.midi })
    }
  }

  @Test fun itEndsWhereItBegan() {
    for (mood in JamMood.entries) {
      val end = JamMusic.end(mood, 17)
      assertTrue(end.last)
      assertSame(mood.chords[0], end.chord)
      assertEquals(mood.id, mood.chords[0].bass, end.of(Synth.Kind.BASS).single().midi)
      for (note in end.notes) if (note.kind != Synth.Kind.KIT) assertTrue("${mood.id}: ${note.midi}", note.midi.mod(12).let { it in end.chord.tones || it in end.chord.colour || it in mood.scale })
      assertNotNull(end.of(Synth.Kind.CHIME).single())
    }
  }

  @Test fun aChordIsKnownByItsBarAndGoesOnForAsManyAsItHas() {
    val snow = JamMood.FIRST_SNOW
    assertEquals(listOf("F", "F", "Dm", "Dm"), (0..3).map { snow.chordAt(it).first.name })
    assertEquals(listOf(0, 1, 0, 1), (0..3).map { snow.chordAt(it).second })
    assertSame("round and round", snow.chordAt(1).first, snow.chordAt(1 + snow.bars).first)
    assertEquals("B\u266D", snow.name(70))
    assertEquals("A\u266F", JamMood.PAPER_LANTERNS.name(70))
  }
}
