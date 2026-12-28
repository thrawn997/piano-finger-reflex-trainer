package com.pianoreflex.trainer

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of echoes, played by a player with a perfect memory. */
class EchoGameTest {
  private inner class Play(found: Set<String> = emptySet(), seed: Int = 1, silent: Boolean = false) {
    val game = EchoGame(SongChart.library, found, silent, Random(seed))
    val told = ArrayList<Pair<EchoEvent, Long>>()
    var now = 1000L

    init { game.start(now) }

    fun step(ms: Long = 16) {
      now += ms
      told += game.frame(now).map { it to now }
    }
    fun pass(ms: Long) { val until = now + ms; while (now < until) step() }
    fun until(most: Long = 120_000, done: () -> Boolean) {
      val end = now + most
      while (!done()) { assertTrue("never came", now < end); step() }
    }
    /** Plays back what has been heard, a note every [every] ms, and returns what the last key did. */
    fun answer(every: Long = 300): EchoAnswer {
      until { game.turn }
      var last: EchoAnswer = EchoAnswer.Idle
      while (game.turn && game.played < game.asked) {
        pass(every)
        last = game.press(game.notes[game.played].midi, now)
      }
      return last
    }
    /** Plays the melody through to its end, and returns what is said of it. */
    fun find(): EchoFound {
      while (true) {
        answer()
        game.finished(now)?.let { return it }
      }
    }
    fun wrong(): EchoAnswer {
      until { game.turn }
      return game.press(game.notes[game.played].midi + 1, now)
    }
  }

  private val Play.sounds get() = told.mapNotNull { (event, at) -> (event as? EchoEvent.Sound)?.let { it to at } }
  private val Play.melodies get() = told.mapNotNull { it.first as? EchoEvent.Melody }
  private val Play.turns get() = told.mapNotNull { (it.first as? EchoEvent.Turn)?.notes }

  @Test fun aMelodyIsHeardALittleMoreOfEveryTimeUntilAllOfItHasBeenPlayedBack() {
    val play = Play()
    play.pass(EchoGame.FIRST_MS - 100)
    assertTrue("nothing yet", play.told.isEmpty())
    val end = play.find()
    val melody = play.melodies.single()
    assertEquals(1, melody.number)
    assertEquals(play.game.song, end.song)
    assertEquals(EchoGame.opening(end.song, 1).map { it.semitone + 60 }, melody.notes.map { it.midi })
    val all = melody.notes.size
    assertEquals("the last two come together", (EchoGame.firstOf(1)..all).toList() - (all - 1), play.turns)
    assertEquals("always from its beginning", play.turns.flatMap { (0 until it).toList() }, play.sounds.map { it.first.index })
    assertTrue("with its keys", play.sounds.all { it.first.shown })
    assertEquals(all, play.game.longest)
    assertEquals(listOf(end.song), play.game.constellations)
    assertFalse("there was none to be lit", end.lit)
    assertEquals(EchoGame.LANTERNS, play.game.lanterns)
  }

  @Test fun itIsHeardInItsOwnRhythm() {
    val play = Play()
    play.until { play.turns.isNotEmpty() }
    val notes = play.game.notes
    val heard = play.sounds.map { it.second }
    for (i in heard.indices) assertEquals((notes[i].at - notes[0].at).toDouble(), (heard[i] - heard[0]).toDouble(), 17.0)
    val whole = EchoGame.opening(play.game.song!!, 1)
    val eighths = whole.map { it.eighth - whole[0].eighth }
    for (i in 1 until notes.size) assertEquals("note $i", eighths[i].toDouble() / eighths.last(), notes[i].at.toDouble() / notes.last().at, .002)
    assertEquals("as fast as the first melody is", EchoGame.gapOf(1), notes.last().at / (notes.size - 1.0), 1.0)
  }

  @Test fun onceFoundItIsHeardAllThroughAndThenComesTheNext() {
    val play = Play()
    val end = play.find()
    val before = play.sounds.size
    assertNull("said once", play.game.finished(play.now))
    assertTrue(play.game.found)
    play.until { play.told.any { it.first is EchoEvent.Sung } }
    assertEquals(play.game.notes.indices.toList(), play.sounds.drop(before).map { it.first.index })
    assertEquals(EchoAnswer.Idle, play.game.press(60, play.now))
    play.until { play.melodies.size == 2 }
    assertEquals(2, play.melodies.last().number)
    assertFalse("another", play.game.song == end.song)
    assertEquals(1, play.told.count { it.first is EchoEvent.Sung })
  }

  @Test fun aWrongKeyPutsOutALanternAndWhatWasHeardIsHeardAgainWithItsKeys() {
    val play = Play(seed = 3)
    // Far enough on for most keys to be told by ear.
    repeat(5) { play.find() }
    play.until { play.melodies.size == 6 }
    play.until { play.game.turn }
    val asked = play.game.asked
    val first = play.sounds.takeLast(asked)
    assertTrue("where it begins", first[0].first.shown)
    assertFalse(first.all { it.first.shown })
    play.pass(300)
    play.game.press(play.game.notes[0].midi, play.now)
    play.pass(300)
    val wrong = play.game.press(play.game.notes[1].midi + 1, play.now) as EchoAnswer.Wrong
    assertEquals(1, wrong.index)
    assertEquals(EchoGame.LANTERNS - 1, play.game.lanterns)
    assertFalse(play.game.turn)
    assertEquals("nobody's turn", EchoAnswer.Idle, play.game.press(play.game.notes[1].midi, play.now))
    val sounds = play.sounds.size
    play.pass(EchoGame.AGAIN_MS - 50)
    assertEquals(sounds, play.sounds.size)
    play.until { play.game.turn }
    assertEquals("no more of it than before", asked, play.game.asked)
    assertEquals(0, play.game.played)
    val again = play.sounds.drop(sounds)
    assertEquals((0 until asked).toList(), again.map { it.first.index })
    assertTrue(again.all { it.first.shown })
    assertFalse("a melody with a mistake in it lights none", play.find().lit)
  }

  @Test fun theThirdWrongKeyEndsIt() {
    val play = Play()
    for (left in 2 downTo 0) {
      assertTrue(play.wrong() is EchoAnswer.Wrong)
      assertEquals(left, play.game.lanterns)
    }
    assertTrue(play.game.over)
    play.pass(10_000)
    assertEquals(EchoAnswer.Idle, play.game.press(60, play.now))
    assertEquals(0, play.game.longest)
    assertTrue(play.game.constellations.isEmpty())
    assertNull(play.game.finished(play.now))
  }

  @Test fun aMelodyWithoutAMistakeLightsALanternAgain() {
    val play = Play()
    play.wrong()
    assertFalse(play.find().lit)
    assertEquals(2, play.game.lanterns)
    play.until { play.melodies.size == 2 }
    assertTrue(play.find().lit)
    assertEquals(3, play.game.lanterns)
  }

  @Test fun anyKeyOfTheNameWillDoAndOneThatTellsTwiceOfItselfIsNotWrong() {
    val play = Play()
    play.until { play.game.turn }
    val key = play.game.notes[0].midi - 24
    play.pass(200)
    assertEquals(0, (play.game.press(key, play.now) as EchoAnswer.Right).index)
    play.pass(60)
    if ((play.game.notes[1].midi - key).mod(12) != 0) assertEquals(EchoAnswer.Idle, play.game.press(key, play.now))
    assertEquals(EchoGame.LANTERNS, play.game.lanterns)
    assertEquals(1, play.game.played)
    play.pass(300)
    val other = (0..11).first { (play.game.notes[1].midi - it).mod(12) != 0 }
    assertTrue(play.game.press(other, play.now) is EchoAnswer.Wrong)
  }

  @Test fun whoeverLooksForANoteForAWhileIsShownItsKey() {
    val play = Play()
    play.until { play.game.turn }
    play.pass(EchoGame.HELP_MS - 100)
    assertNull(play.game.helped(play.now))
    play.pass(200)
    assertEquals(0, play.game.helped(play.now))
    play.game.press(play.game.notes[0].midi, play.now)
    assertNull(play.game.helped(play.now))
    assertEquals("and loses nothing by it", EchoGame.LANTERNS, play.game.lanterns)
  }

  @Test fun fewerKeysAreShownFromMelodyToMelodyAndAllOfThemWithTheSoundOff() {
    // The fraction of black keys depends on which pieces happen to be in the catalog.
    // Check each cue against the actual first occurrence of that pitch class instead.
    for (silent in listOf(false, true)) {
      val play = Play(seed = 7, silent = silent)
      for (number in 1..7) {
        play.until { play.melodies.size == number }
        val notes = play.game.notes
        val from = play.sounds.size
        play.find()
        val cues = play.sounds.drop(from)
        assertTrue(cues.isNotEmpty())
        for ((sound, _) in cues) {
          val pitch = sound.note.midi.mod(12)
          val first = notes.indexOfFirst { it.midi.mod(12) == pitch } == sound.index
          val expected = silent || sound.index == 0 || number <= 2 ||
            first && (number <= 4 || KeyShape.isBlack(pitch))
          assertEquals("melody $number, note ${sound.index}, silent=$silent", expected, sound.shown)
        }
      }
    }
  }

  @Test fun songsThatHaveNotBeenFoundComeFirstAndNoneTwice() {
    val tunes = EchoGame.tunes(SongChart.library)
    val left = tunes.filter { song -> EchoGame.opening(song, 1).let { it.isNotEmpty() && it.none { note -> KeyShape.isBlack(note.semitone.mod(12)) } } }
      .takeLast(3).map { it.id }
    val play = Play(found = tunes.map { it.id }.toSet() - left.toSet())
    repeat(3) { play.find() }
    assertEquals(left.toSet(), play.game.constellations.map { it.id }.toSet())
    repeat(4) { play.find() }
    assertEquals(7, play.game.constellations.distinct().size)
  }

  @Test fun thereIsAConstellationInMostSongsAndEveryOneOfThemCanBeWritten() {
    val tunes = EchoGame.tunes(SongChart.library)
    println("echo: ${SongChart.library.size} songs, ${SongChart.library.count { it.twoHands }} for two hands, ${tunes.size} tunes")
    assertTrue("${tunes.size}", tunes.size >= 60)
    assertTrue("a well-known one", tunes.any { it.id == "ode-to-joy" })
    for (melody in 1..12) assertTrue("melody $melody", tunes.count { EchoGame.opening(it, melody).isNotEmpty() } > 40)
    assertEquals(tunes.size, tunes.map { it.id }.distinct().size)
    for (song in tunes) for (melody in 1..12) {
      val tune = EchoGame.opening(song, melody).ifEmpty { continue }
      assertTrue("${song.title}: ${tune.size}", tune.size in EchoGame.LEAST..EchoGame.sizeOf(melody))
      val stars = EchoShape.of(tune.map { EchoNote(60 + it.semitone, it.eighth * 200L, it.length * 200L) })
      for ((i, at) in stars.withIndex()) {
        assertTrue("${song.title} $i: $at", at.x in EchoShape.LEFT..EchoShape.RIGHT + .1f && at.y in 14f..EchoShape.H - 50f)
        if (i > 0) assertTrue("${song.title}: ${at.x - stars[i - 1].x} apart", at.x - stars[i - 1].x > 14f)
      }
    }
  }

  @Test fun itGetsLongerAndQuickerButNotWithoutEnd() {
    for (melody in 1..30) {
      assertTrue(EchoGame.sizeOf(melody + 1) >= EchoGame.sizeOf(melody) && EchoGame.sizeOf(melody) <= 14)
      assertTrue(EchoGame.gapOf(melody + 1) <= EchoGame.gapOf(melody) && EchoGame.gapOf(melody) >= 330.0)
      assertTrue(EchoGame.firstOf(melody) < EchoGame.sizeOf(melody))
    }
  }
}
