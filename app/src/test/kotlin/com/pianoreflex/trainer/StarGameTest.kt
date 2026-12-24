package com.pianoreflex.trainer

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of falling stars, played by a player who knows every note. */
class StarGameTest {
  private val piano = 36..96
  private val letters = StarNotes(Reading.LEARNING, Reading.NOT_YET, Reading.NOT_YET)
  private val everything = StarNotes(Reading.KNOWN, Reading.KNOWN, Reading.KNOWN)

  private inner class Play(notes: StarNotes, seed: Int = 1, keys: IntRange = piano) {
    val game = StarGame(SongChart.library, notes, keys, Random(seed))
    val told = ArrayList<StarEvent>()
    /** Every star there has been, and the wave it was in. */
    val stars = ArrayList<Pair<FallingStar, Int>>()
    var now = 1000L

    init { game.start(now) }

    fun step(ms: Long = 16) {
      now += ms
      val events = game.frame(now)
      told += events
      for (it in events) if (it is StarEvent.Born) stars += it.star to game.wave
    }
    fun pass(ms: Long) { val until = now + ms; while (now < until) step() }
    fun until(most: Long = 120_000, done: () -> Boolean) {
      val end = now + most
      while (!done()) { assertTrue("never came", now < end); step() }
    }
    /** Catches every star once it is [at] of the way down, until [done]. */
    fun play(at: Float = .3f, done: () -> Boolean) = until(1_800_000) {
      game.stars.firstOrNull()?.takeIf { it.down(now) >= at }?.let { game.press(it.midi, now) }
      done()
    }
    /** A key that no star in the air has. */
    fun stray() = (60..71).first { key -> game.stars.none { it.answers(key) } }
  }

  private val Play.waves get() = told.filterIsInstance<StarEvent.Wave>()
  private val Play.cleared get() = told.filterIsInstance<StarEvent.Cleared>()

  @Test fun aWaveIsNamedAndThenItsStarsFallInTheOrderOfItsSong() {
    val play = Play(letters)
    play.pass(StarGame.FIRST_MS - StarGame.NAMED_MS - 100)
    assertTrue("the sky is empty at first", play.told.isEmpty())
    play.pass(200)
    val wave = play.told.single() as StarEvent.Wave
    assertEquals(1, wave.number)
    play.play { play.cleared.isNotEmpty() }
    assertEquals(StarGame.phrase(wave.song, StarGame.sizeOf(1)).map { it.semitone + 60 }, play.stars.map { it.first.midi })
    assertTrue(play.stars.all { it.first.fall == StarGame.fallOf(1) && it.first.clef == null })
    assertEquals(wave.song, play.cleared.single().song)
    assertTrue("nothing lost and no other key", play.cleared.single().clean)
    play.until { play.waves.size == 2 }
    assertTrue("another song", play.waves[1].song.id != wave.song.id)
  }

  @Test fun aLetterIsCaughtInAnyOctaveAndANoteOnTheStaffWithItsOwnKeyOnly() {
    val letter = FallingStar(1, 64, null, 0f, 0f, 0, 1000, false)
    assertTrue(letter.answers(40) && letter.answers(64) && letter.answers(88))
    assertFalse(letter.answers(65))
    val written = FallingStar(2, 64, Staff.Clef.TREBLE, 0f, 0f, 0, 1000, false)
    assertTrue(written.answers(64))
    assertFalse(written.answers(76) || written.answers(52))
    assertEquals("F♯", FallingStar(3, 66, null, 0f, 0f, 0, 1000, false).name)
  }

  @Test fun theLowestStarWithTheNoteIsTheOneCaughtAndHighCountsForMore() {
    val play = Play(letters)
    play.until { play.game.stars.isNotEmpty() }
    val first = play.game.stars.first()
    val high = play.game.press(first.midi + 12, play.now) as StarAnswer.Caught
    assertEquals(first, high.star)
    assertEquals(200, high.points)
    play.until { play.game.stars.firstOrNull()?.let { it.down(play.now) >= .8f } == true }
    val low = play.game.press(play.game.stars.first().midi, play.now) as StarAnswer.Caught
    assertEquals("a fifth of the way from the water", 120, low.points)
    assertEquals(320, play.game.score)
    assertEquals(2, play.game.caught)
  }

  @Test fun manyInARowCountForMoreUntilAnotherKeyIsPlayed() {
    val play = Play(letters)
    play.play(0f) { play.game.row == 6 }
    assertEquals(2, play.game.times)
    play.play(0f) { play.game.row == 15 }
    assertEquals(3, play.game.times)
    play.until { play.game.stars.isNotEmpty() }
    val score = play.game.score
    assertEquals(StarAnswer.Stray, play.game.press(play.stray(), play.now))
    assertEquals(0, play.game.row)
    assertEquals(1, play.game.times)
    assertEquals("a wrong key costs no points", score, play.game.score)
    assertEquals("and no lantern", StarGame.LANTERNS, play.game.lanterns)
    assertEquals(15, play.game.longest)
  }

  @Test fun aStarInTheWaterPutsOutALanternAndTheThirdEndsTheGame() {
    val play = Play(letters)
    play.until { play.told.any { it is StarEvent.Lost } }
    val lost = play.told.filterIsInstance<StarEvent.Lost>().single().star
    assertEquals(2, play.game.lanterns)
    assertFalse(lost in play.game.stars)
    // The key for it a moment too late is nobody's mistake.
    if (play.game.stars.none { it.answers(lost.midi) }) assertEquals(StarAnswer.Late, play.game.press(lost.midi, play.now + 100))
    play.until { play.game.over }
    assertEquals(0, play.game.lanterns)
    assertEquals(3, play.told.count { it is StarEvent.Lost })
    assertEquals(StarEvent.Over, play.told.last())
    assertTrue(play.game.stars.isEmpty())
    assertEquals(StarAnswer.Idle, play.game.press(60, play.now))
    assertTrue(play.game.frame(play.now + 60_000).isEmpty())
  }

  @Test fun aWaveWithNothingLostLightsALanternAgain() {
    val play = Play(letters)
    play.until { play.told.any { it is StarEvent.Lost } }
    play.play { play.cleared.isNotEmpty() }
    assertFalse("one was lost in it", play.cleared[0].clean || play.cleared[0].lit)
    assertEquals(2, play.game.lanterns)
    play.play { play.cleared.size == 2 }
    assertTrue(play.cleared[1].clean && play.cleared[1].lit)
    assertEquals(3, play.game.lanterns)
    play.play { play.cleared.size == 3 }
    assertTrue(play.cleared[2].clean)
    assertFalse("they all burn", play.cleared[2].lit)
  }

  @Test fun nobodyWaitsForASlowWave() {
    val quick = Play(letters)
    quick.play(0f) { quick.cleared.isNotEmpty() }
    val slow = Play(letters)
    slow.play(.9f) { slow.cleared.isNotEmpty() }
    assertTrue("quick ${quick.now} slow ${slow.now}", quick.now < slow.now - 5000)
  }

  @Test fun everyWaveIsFasterAndLongerThanTheOneBefore() {
    for (w in 1..11) {
      assertTrue(StarGame.fallOf(w + 1) <= StarGame.fallOf(w))
      assertTrue(StarGame.gapOf(w + 1) <= StarGame.gapOf(w))
      assertTrue(StarGame.sizeOf(w + 1) >= StarGame.sizeOf(w))
    }
    assertTrue(StarGame.fallOf(2) < StarGame.fallOf(1))
    // However far someone gets, a star is in the air long enough to be read and played.
    assertTrue(StarGame.fallOf(60) >= 3000)
    assertTrue(StarGame.gapOf(60) >= 800)
  }

  @Test fun blackKeysComeLaterAndTheFirstOfEachHasItsKeyLit() {
    for (seed in 1..6) {
      val play = Play(letters, seed)
      play.play { play.cleared.size == 9 }
      assertTrue(play.stars.none { (star, wave) -> star.sharp && wave < StarGame.BLACK_FROM })
      for ((name, all) in play.stars.map { it.first }.groupBy { it.name }) {
        assertTrue("the first $name", all.first().taught)
        assertTrue("$name again", all.drop(1).none { it.taught })
      }
    }
    assertTrue((1..6).any { seed -> Play(letters, seed).run { play { cleared.size == 9 }; stars.any { it.first.sharp } } })
  }

  @Test fun aStarThatIsNearlyInTheWaterHasItsKeyLit() {
    val play = Play(everything)
    play.until { play.game.stars.isNotEmpty() }
    assertNull("it is known", play.game.helped(play.now))
    play.until { play.game.stars.first().down(play.now) > StarGame.LOW }
    assertEquals(play.game.stars.first(), play.game.helped(play.now))
  }

  @Test fun theStaffComesWithThePathAndLettersStayInBetween() {
    val step = { mode: Int -> LessonPath.MODE.indexOf(mode) + 1 }
    fun of(step: Int) = StarNotes.at(step).run { listOf(letters, treble, bass) }
    assertEquals(listOf(Reading.LEARNING, Reading.NOT_YET, Reading.NOT_YET), of(1))
    assertEquals(listOf(Reading.KNOWN, Reading.NOT_YET, Reading.NOT_YET), of(step(StatsStore.RUNS)))
    assertEquals(listOf(Reading.KNOWN, Reading.LEARNING, Reading.NOT_YET), of(step(StatsStore.STAFF)))
    assertEquals(listOf(Reading.KNOWN, Reading.LEARNING, Reading.NOT_YET), of(step(StatsStore.STAFF_PAIR)))
    assertEquals(listOf(Reading.KNOWN, Reading.KNOWN, Reading.NOT_YET), of(step(StatsStore.RHYTHM)))
    assertEquals(listOf(Reading.KNOWN, Reading.KNOWN, Reading.LEARNING), of(step(StatsStore.STAFF_BASS)))
    assertEquals("all of the path is done", List(3) { Reading.KNOWN }, of(0))

    val play = Play(everything)
    play.play { play.cleared.size == 6 }
    val clefs = (1..6).map { wave -> play.stars.filter { it.second == wave }.map { it.first.clef }.distinct().single() }
    assertEquals(listOf(null, Staff.Clef.TREBLE, Staff.Clef.BASS, null, Staff.Clef.BASS, Staff.Clef.TREBLE), clefs)
    val treble = Play(StarNotes(Reading.KNOWN, Reading.LEARNING, Reading.NOT_YET))
    treble.play { treble.cleared.size == 6 }
    assertTrue(treble.stars.none { it.first.clef == Staff.Clef.BASS } && treble.stars.any { it.first.clef == Staff.Clef.TREBLE })
  }

  @Test fun whatIsWrittenIsOnTheStaffAndAmongTheKeys() {
    // The studio's own keyboard has two octaves from middle C, and no key for a note in the bass.
    val small = 60 until 60 + StudioKeys.KEY_COUNT
    for (keys in listOf(piano, small)) for (seed in 1..8) {
      val play = Play(everything, seed, keys)
      play.play { play.cleared.size == 8 }
      for ((star, wave) in play.stars) {
        if (star.clef == null) continue
        assertTrue("${star.midi} in wave $wave", star.midi in keys && !star.sharp)
        assertTrue("${star.midi} on ${star.clef}", star.midi in if (star.clef == Staff.Clef.BASS) Staff.BASS_LOW..Staff.BASS_HIGH else Staff.TREBLE_LOW..Staff.TREBLE_HIGH)
      }
      assertTrue(play.stars.any { it.first.clef != null })
      if (keys == small) assertTrue(play.stars.none { it.first.clef == Staff.Clef.BASS })
    }
  }

  @Test fun everyWaveHasSomethingToReadAndNoMoreStarsThanItSays() {
    for (seed in 1..8) {
      val play = Play(letters, seed)
      play.play { play.cleared.size == 12 }
      for ((wave, all) in play.stars.groupBy({ it.second }, { it.first })) {
        assertTrue("wave $wave: ${all.size}", all.size in 6..StarGame.sizeOf(wave))
        assertTrue("wave $wave: ${all.map { it.name }}", all.distinctBy { it.name }.size >= 3)
      }
      assertEquals("a song comes once", 12, play.waves.distinctBy { it.song.id }.size)
    }
  }

  @Test fun starsKeepClearOfOneAnotherAndInSight() {
    val play = Play(letters)
    play.play(.95f) { play.cleared.size == 5 }
    val stars = play.stars.map { it.first }
    for (star in stars) assertTrue(star.from in -1f..1f && star.to in -1f..1f)
    for ((a, b) in stars.zipWithNext()) assertTrue("${a.from} and ${b.from}", kotlin.math.abs(a.from - b.from) >= .4f)
    assertTrue(stars.size > 30)
  }

  @Test fun theNoteThatWasLostMostIsNamedAtTheEnd() {
    val play = Play(letters, seed = 3)
    val watch = play.run { until { game.stars.isNotEmpty() }; game.stars.first().name }
    // Everything but that note is caught, and after three of it the game is over.
    play.until(3_600_000) {
      play.game.stars.firstOrNull { it.name != watch && it.down(play.now) > .2f }?.let { play.game.press(it.midi, play.now) }
      play.game.over
    }
    assertEquals(watch, play.game.hardest)
    assertNotNull(play.game.longest.takeIf { it > 0 })
    assertNull("nothing has been lost yet", Play(letters).game.hardest)
  }

  @Test fun aPhraseIsWholeBars() {
    for (song in SongChart.library.filter { !it.twoHands }) for (wave in 1..6) {
      val most = StarGame.sizeOf(wave)
      val phrase = StarGame.phrase(song, most)
      assertTrue(song.title, phrase.isNotEmpty() && phrase.size <= most)
      assertEquals(song.title, song.notes.take(phrase.size).map { it.semitone }, phrase.map { it.semitone })
    }
  }
}
