package com.pianoreflex.trainer

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of a jam, with a band that goes by and makes no sound. */
class JamGameTest {
  /** A jam and the clock it goes by. What the player does is asked before every picture. */
  private class Session(mood: JamMood, seed: Int = 1, reach: IntRange = 48..72) {
    val game = JamGame(mood, reach, Random(seed))
    var now = 10_000L
    val heard = ArrayList<Pair<JamBar, Long>>()
    private val band = Band { bar, at -> heard += bar as JamBar to at }
    private var told = 0

    init { band.next(game.first()) }

    fun pass(ms: Int) = repeat((ms + 7) / 8) {
      band.frames(null, 8, 1000) { now + it }
      now += 8
      while (told < heard.size && heard[told].second <= now) heard[told++].let { (bar, at) -> game.heard(bar, at)?.let(band::next) }
      game.settle(now)?.let(band::next)
    }

    /** On to just after the bar [number] has begun, in the order they were heard in. */
    fun bar(number: Int) { while (told <= number) pass(8) }
    fun change(to: JamMood) { game.change(to)?.let(band::next) }
    fun stop() = band.last(game.stop(now))

    /** Plays [count] keys that fit, one after another, in what is left of a bar. */
    fun play(count: Int) = repeat(count) { game.press(game.mood.scale[it % 5] + 60); pass(40) }
  }

  @Test fun theBandGetsFullerWithWhatIsPlayedAndThinnerWithoutIt() {
    val jam = Session(JamMood.HARBOUR_LIGHTS)
    for (bar in 0..5) { jam.bar(bar); jam.play(8) }
    for (bar in 6..11) jam.bar(bar)
    assertEquals("a step with every bar, up and down", listOf(0, 1, 2, 3, 3, 3, 3, 2, 1, 0, 0), jam.heard.take(11).map { it.first.full })
    assertEquals(48, jam.game.notes)
    assertEquals(3, jam.game.fullest)
  }

  @Test fun aLittleIsAnsweredWithALittle() {
    fun full(count: Int) = Session(JamMood.STILL_WATER).let { jam -> for (bar in 0..6) { jam.bar(bar); jam.play(count) }; jam.heard.last().first.full }
    assertEquals(listOf(1, 2, 3), listOf(1, 4, 6).map(::full))
  }

  @Test fun afterTwoQuietBarsThereIsATuneWhichIsHeardOnceMoreAndThenThereIsAnother() {
    val jam = Session(JamMood.STILL_WATER)
    jam.bar(9)
    val tunes = jam.heard.map { it.first.call }
    assertEquals("two bars to play it in after each", listOf(2, 5, 8), tunes.indices.filter { tunes[it] != null })
    assertSame(tunes[2], tunes[5])
    assertNotEquals(tunes[5]!!.keys, tunes[8]!!.keys)
    assertEquals(JamMusic.SHORTEST, tunes[2]!!.keys.size)
    assertTrue("among the keys that can be shown", tunes.filterNotNull().all { tune -> tune.keys.all { it in 48..72 } })
  }

  @Test fun whoeverPlaysIsNotInterrupted() {
    val jam = Session(JamMood.FIRST_SNOW)
    for (bar in 0..12) { jam.bar(bar); if (bar % 2 == 0) jam.play(1) }
    assertTrue(jam.heard.all { it.first.call == null })
  }

  @Test fun aTuneIsPlayedBackOnAnyOctaveAndTheNextIsLonger() {
    val jam = Session(JamMood.STILL_WATER)
    jam.bar(2)
    val tune = jam.game.asked!!
    assertSame(jam.heard[2].first.call, tune)
    jam.pass(3000)
    val notes = tune.keys.map { jam.game.press(it - 12) }
    assertEquals(tune.keys.indices.toList(), notes.map { it.answers })
    assertEquals(listOf(false, false, true), notes.map { it.whole })
    assertNull(jam.game.asked)
    assertEquals(1, jam.game.answers)
    assertEquals(3, jam.game.longest)
    jam.bar(3)
    val harp = jam.heard[3].first.notes.count { it.kind == Synth.Kind.HARP }
    assertTrue("a harp says that it was right: $harp notes", harp >= 10)
    jam.bar(5)
    assertEquals("after two quiet bars", 4, jam.heard[5].first.call!!.keys.size)
  }

  @Test fun anotherKeyBeginsItAgainAndNothingIsWrong() {
    val jam = Session(JamMood.STILL_WATER)
    jam.bar(2)
    val (a, b, c) = jam.game.asked!!.keys
    val other = (60..71).first { key -> listOf(a, b, c).none { it.mod(12) == key.mod(12) } }
    jam.pass(3000)
    assertEquals(0, jam.game.press(a).answers)
    assertEquals(-1, jam.game.press(other).answers)
    assertEquals(0, jam.game.answered)
    assertEquals(0, jam.game.press(a).answers)
    assertEquals("the first of them again", 0, jam.game.press(a).answers)
    assertEquals(1, jam.game.press(b).answers)
    assertTrue(jam.game.press(c).whole)
    assertEquals(6, jam.game.notes)
  }

  @Test fun aTuneIsThereForThreeBars() {
    val jam = Session(JamMood.NIGHT_TRAIN)
    jam.bar(2)
    jam.pass(200)
    jam.bar(4)
    assertNotNull(jam.game.asked)
    jam.pass(200)
    // Something else, so that there is not another in its place.
    jam.game.press(61)
    jam.bar(5)
    jam.pass(50)
    assertNull(jam.game.asked)
    assertEquals(-1, jam.game.press(60).answers)
  }

  @Test fun anotherMoodBeginsWithTheNextBarAndItsChordsAreAlreadyOnTheirWay() {
    val jam = Session(JamMood.FIRST_SNOW)
    jam.bar(2)
    jam.play(3)
    jam.change(JamMood.STILL_WATER)
    assertSame("until then it is the old one", JamMood.FIRST_SNOW, jam.game.mood)
    assertSame(JamMood.STILL_WATER, jam.game.wanted)
    val coming = jam.game.coming(jam.now + 7000)
    assertEquals(listOf("Dm", "C", "Am"), coming.map { it.chord.name })
    val at = jam.heard[2].second + 3 * 625
    assertTrue("${coming[1].at} for $at", abs(coming[1].at - at) <= 1)
    jam.bar(3)
    assertSame(JamMood.STILL_WATER, jam.game.mood)
    assertNull(jam.game.wanted)
    assertEquals(0, jam.heard[3].first.number)
    assertTrue(abs(jam.heard[3].second - at) <= 1)
    assertEquals("as full as it was", 1, jam.heard[3].first.full)
    jam.bar(4)
    assertTrue("in its own time", abs(jam.heard[4].second - jam.heard[3].second - 4 * 60_000 / 72) <= 2)
  }

  @Test fun aTuneOfTheMoodThatIsLeftIsNotAskedForAnyMore() {
    val jam = Session(JamMood.HARBOUR_LIGHTS)
    jam.bar(2)
    assertNotNull(jam.game.asked)
    jam.change(JamMood.PAPER_LANTERNS)
    assertNull(jam.game.asked)
    jam.bar(9)
    val black = jam.heard.map { it.first }.filter { it.mood == JamMood.PAPER_LANTERNS && it.call != null }
    assertTrue(black.isNotEmpty() && black.all { bar -> bar.call!!.keys.none(Staff::isWhite) })
  }

  @Test fun theChordsThatComeAreTheOnesThatAreHeardWhenTheyWereSaidToBe() {
    for (mood in JamMood.entries) {
      val jam = Session(mood)
      jam.bar(1)
      val said = jam.game.coming(jam.now + 20_000)
      assertTrue("the first is the one that is heard", said[0].at <= jam.now && said[1].at > jam.now)
      jam.bar(said.last().number)
      for (chord in said) {
        val (bar, at) = jam.heard.first { it.first.number == chord.number }
        assertSame(mood.id, bar.chord, chord.chord)
        assertTrue("${mood.id}: ${chord.chord.name} at $at and not ${chord.at}", abs(at - chord.at) <= chord.number + 2)
      }
      assertTrue("each chord once", said.zipWithNext().all { (a, b) -> b.number - a.number == a.chord.bars })
    }
  }

  @Test fun itEndsWithTheFirstChordOnTheNextBeat() {
    val jam = Session(JamMood.NIGHT_TRAIN)
    jam.bar(6)
    jam.play(5)
    jam.pass(400)
    val stopped = jam.now
    assertFalse(jam.game.over(jam.now))
    jam.stop()
    assertEquals("nothing else is on its way", 1, jam.game.coming(jam.now + 7000).size)
    assertEquals("and nothing counts any more", 5, jam.game.also { it.press(60) }.notes)
    jam.bar(7)
    val (last, at) = jam.heard.last()
    assertTrue(last.last)
    assertTrue("${at - stopped} ms", at - stopped in 0..625)
    assertEquals(listOf("Am"), jam.game.coming(jam.now + 7000).map { it.chord.name })
    assertFalse(jam.game.over(jam.now))
    jam.pass(6000)
    assertTrue(jam.game.over(jam.now))
    assertEquals("nothing after it", 8, jam.heard.size)
    assertEquals(stopped - jam.heard[0].second, jam.game.ms)
    jam.change(JamMood.FIRST_SNOW)
    assertSame(JamMood.NIGHT_TRAIN, jam.game.mood)
  }

  @Test fun aBandThatDoesNotAnswerIsNotWaitedFor() {
    val game = JamGame(JamMood.STILL_WATER, 48..72, Random(1))
    game.heard(game.first(), 1000)
    game.stop(2000)
    assertFalse(game.over(4000))
    assertTrue(game.over(4600))
  }
}
