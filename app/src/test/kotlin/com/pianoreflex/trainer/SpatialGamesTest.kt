package com.pianoreflex.trainer

import android.content.Context
import android.os.SystemClock
import android.view.View
import androidx.compose.runtime.MutableState
import androidx.xr.runtime.math.Vector3
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField

/** The games from the card over the piano to their result and round again, played on keys. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpatialGamesTest {
  private val piano = AtThePiano()
  private val games get() = getField<SpatialGames>(piano.studio, "games")
  private val chosen get() = getField<Game?>(games, "game")
  private val game get() = getField<StarGame?>(chosen as StarPlay, "game")
  private val echo get() = getField<EchoGame?>(chosen as EchoPlay, "game")
  private val face get() = getField<MutableState<GamesFace>>(games, "face\$delegate").value
  private val phase get() = getField<Any>(games, "phase").toString()
  private val prefs get() = piano.activity.getSharedPreferences("games", Context.MODE_PRIVATE)
  private val log get() = DiagLog.shared().text()

  @After fun leave() = piano.close()

  private fun shown(name: String) = piano.panel(name)?.isEnabled() == true
  private fun history() = piano.activity.history.size
  private fun stars() = (1..StarGame.MOST + 1).count { shown("Star $it") }

  /** Up to the card of the game, at keys that have been lined up. */
  private fun ready() {
    piano.open()
    piano.lineUp()
    piano.pass(3500)
    piano.click(R.id.studioGames)
    piano.pass(900)
  }

  /** As long as a game goes on, time passes a picture at a time. */
  private fun play(ms: Long) = repeat((ms / 16).toInt()) { piano.pass(16) }

  private fun until(most: Long = 90_000, done: () -> Boolean) {
    val end = SystemClock.elapsedRealtime() + most
    while (!done()) { assertTrue("never came", SystemClock.elapsedRealtime() < end); piano.pass(16) }
  }

  @Test fun fromTheCardToTheResultAndRoundAgain() {
    ready()
    assertTrue(games.active && games.showing)
    assertTrue("the card of the game", shown("Game card"))
    assertFalse("makes way", shown("Piano trainer"))
    assertFalse("nothing to stop yet", shown("Stop the game"))
    val history = history()

    piano.press(64)
    play(200)
    assertEquals("any key starts it", "PLAYING", phase)
    assertFalse(shown("Game card"))
    assertTrue(shown("Stop the game") && shown("Lanterns"))
    until { stars() == 1 }
    val first = game!!.stars.single()
    piano.press(first.midi)
    assertEquals(1, game!!.caught)
    play(64)
    assertTrue("light goes up to it", shown("Ray 1") || shown("Ray 2"))
    play(1200)
    assertFalse("and it is gone", shown("Ray 1") || shown("Ray 2"))
    val score = game!!.score
    assertTrue(score > 0)

    until(200_000) { phase == "OVER" }
    assertEquals(score, prefs.getInt(StarPlay.BEST, 0))
    assertTrue(shown("Game card"))
    assertFalse(shown("Stop the game") || shown("Lanterns"))
    assertEquals(0, stars())
    val told = log.lines().last { "stars over" in it }
    assertTrue(told, "wave 1, 1 stars, $score points, 1 in a row" in told && told.endsWith("pictures, 0 of them late"))

    // Whoever is still playing as it ends does not start another: that takes a C, once the card can have been read.
    piano.press(60)
    assertEquals("OVER", phase)
    piano.pass(SpatialGames.RESULT_GUARD_MS)
    piano.press(62)
    assertEquals("OVER", phase)
    piano.press(72)
    piano.pass(50)
    assertEquals("PLAYING", phase)
    assertEquals(0, game!!.score)

    assertEquals("nothing of it is in the player's history", history, history())
  }

  @Test fun itIsStoppedAndTheTrainerComesBack() {
    ready()
    piano.press(60)
    until { stars() == 2 }
    piano.click(R.id.studioGames)
    piano.pass(300)
    assertFalse(games.active || games.showing)
    assertEquals(0, stars())
    for (name in listOf("Game card", "Stop the game", "Lanterns", "Star words", "Star score", "Thread to the key")) assertFalse(name, shown(name))
    assertTrue("the console is back", shown("Piano trainer"))
    assertFalse(piano.activity.findViewById<View>(R.id.studioGames).keepScreenOn)
    assertTrue(log, "stars left: wave 1" in log)
    // The keys are the trainer's again.
    piano.press(60)
    assertNull(game)
    // Its panels are used again, not made again.
    val star = piano.panel("Star 1")
    piano.click(R.id.studioGames)
    piano.pass(900)
    piano.press(60)
    until { stars() == 1 }
    assertTrue(star === piano.panel("Star 1"))
  }

  @Test fun aStarComesFromTheSkyToTheWaterBehindTheKeysAndItsThreadLeadsToItsKey() {
    ready()
    piano.press(60)
    until { stars() == 1 }
    val star = game!!.stars.single()
    assertTrue("the first of its kind has its key lit", star.taught)
    piano.pass(100)
    val panel = piano.panel("Star 1")!!
    val words = piano.panel("Star words")!!
    // On the stage: X along the keys from the C a song starts on, Z towards the player.
    val from = panel.getPose().translation
    assertTrue("${from.z}", from.z < -.7f && from.z > words.getPose().translation.z)
    until { star.down(SystemClock.elapsedRealtime()) > .95f }
    val near = panel.getPose().translation
    assertTrue("nearer: ${near.z}", near.z in -.30f..-.16f)
    assertTrue("lower: ${near.y}", near.y < from.y - .15f)
    assertTrue("$near", abs(near.x - getField<Float>(getField(games, "stage"), "middle")) < .30f)
    assertTrue(shown("Thread to the key"))
    val where = getField<SongPlacement>(games, "where")
    val thread = piano.panel("Thread to the key")!!.getPose()
    // The left end of the picture, where the key is.
    val key = thread.translation - thread.rotation * Vector3((RayView.WIDTH / 2f - RayView.START / 1000f) * where.scale, 0f, 0f)
    assertTrue("$key", (key - where.top(star.midi)).length < .002f)
  }

  @Test fun aBestScoreIsKeptAndALowerOneLeavesItAlone() {
    ready()
    prefs.edit().putInt(StarPlay.BEST, 100_000).commit()
    piano.press(60)
    until { stars() == 1 }
    piano.press(game!!.stars.single().midi)
    until(200_000) { phase == "OVER" }
    assertEquals(100_000, prefs.getInt(StarPlay.BEST, 0))
    assertFalse(face.end!!.won)
  }

  @Test fun aRoundOrALostPianoEndsItAndSongsAndGamesKeepOutOfEachOthersWay() {
    ready()
    piano.press(60)
    until { stars() == 1 }
    piano.connect(false)
    piano.pass(200)
    assertFalse("nothing to play on", games.active)
    piano.connect()
    piano.pass(400)
    piano.click(R.id.studioGames)
    piano.pass(900)
    assertTrue(games.active)
    piano.click(R.id.studioGames)
    piano.pass(300)
    piano.click(R.id.studioSongs)
    piano.pass(900)
    assertTrue(piano.songs.active)
    assertFalse(games.active)
  }

  @Test fun itWaitsForKeysThatHaveYetToBeLinedUp() {
    piano.open()
    piano.pass(3500)
    piano.click(R.id.studioGames)
    piano.pass(600)
    assertFalse(games.active)
    piano.lineUp()
    piano.pass(1500)
    assertTrue("it opens by itself once they are", games.active && shown("Game card"))
  }

  /** The tile of a game was tapped. */
  private fun choose(index: Int) {
    callInstanceMethod<Unit>(games, "choose", ClassParameter.from(Int::class.javaPrimitiveType, index))
    piano.pass(900)
  }

  /** Plays back what has been heard, each note where the melody is written. */
  private fun answer() {
    until { echo!!.turn }
    while (echo!!.turn) {
      piano.press(echo!!.notes[echo!!.played].midi)
      piano.pass(150)
    }
  }

  @Test fun theOtherGameIsChosenFromTheCardAndIsTheOneItOpensWithFromThenOn() {
    ready()
    assertEquals("stars", chosen!!.id)
    assertEquals(listOf(activity(R.string.game_stars), activity(R.string.echo_name)), face.offers.map { it.name })
    assertFalse("made when it is wanted", shown("Constellations found"))
    choose(1)
    assertEquals("echo", chosen!!.id)
    assertEquals(1, face.chosen)
    assertTrue("the sky with what has been found", shown("Constellations found"))
    assertEquals("READY", phase)
    piano.click(R.id.studioGames)
    piano.pass(300)
    assertFalse(games.active || shown("Constellations found"))
    piano.click(R.id.studioGames)
    piano.pass(900)
    assertEquals(1, face.chosen)
    choose(0)
    assertEquals("stars", chosen!!.id)
    assertFalse(shown("Constellations found"))
    piano.press(60)
    until { stars() == 1 }
  }

  @Test fun aMelodyIsHeardPlayedBackAndKeptInTheSky() {
    ready()
    choose(1)
    val history = history()
    piano.press(64)
    until { echo!!.turn }
    for (name in listOf("Constellation", "Whose turn", "Lanterns at the keys", "Stop the game")) assertTrue(name, shown(name))
    assertTrue(log, "echo begins" in log)
    while (!echo!!.found) answer()
    val song = echo!!.song!!
    assertEquals("${song.id}=${EchoGame.opening(song, 1).size}", prefs.getString(EchoPlay.FOUND, null))
    assertTrue(log, "melody 1 found for the first time, ${echo!!.notes.size} notes: ${song.title}" in log)
    val melody = piano.panel("Constellation")!!
    val stand = melody.getPose().translation
    until { !shown("Constellation") }
    assertTrue("it went off over the water: ${melody.getPose().translation}", melody.getPose().translation.let { it.z < stand.z - .4f && it.y > stand.y })
    until { echo!!.melody == 2 && shown("Constellation") }
    assertTrue("and the next stands where it stood", (melody.getPose().translation - stand).length < .001f)

    repeat(3) {
      until { echo!!.turn }
      piano.press(echo!!.notes[0].midi + 1)
      piano.pass(100)
    }
    until { phase == "OVER" }
    assertTrue(shown("Game card"))
    assertFalse(shown("Constellation") || shown("Whose turn"))
    assertTrue("what has been found is still there", shown("Constellations found"))
    assertEquals(1, prefs.getInt(EchoPlay.BEST, 0))
    assertTrue(face.end!!.won)
    assertEquals("1", face.end!!.figure)
    assertTrue(log, "echo over: melody 2, 1 constellations, 1 of them new, " in log)
    assertEquals("nothing of it is in the player's history", history, history())
  }

  @Test fun theLightOfANoteThatIsShownComesDownOnItsKey() {
    ready()
    choose(1)
    piano.press(60)
    until { echo!!.sounded == 1 }
    piano.pass(200)
    val ray = listOf("Ray 1", "Ray 2").single { shown(it) }.let { piano.panel(it)!!.getPose() }
    val where = getField<SongPlacement>(games, "where")
    // The left end of the picture is where it comes from, and its other end looks from there towards the key.
    val star = ray.translation - ray.rotation * Vector3((RayView.WIDTH / 2f - RayView.START / 1000f) * where.scale, 0f, 0f)
    val key = where.top(echo!!.notes[0].midi)
    assertEquals(1f, (ray.rotation * Vector3.Right).dot((key - star).toNormalized()), .0005f)
    val melody = piano.panel("Constellation")!!.getPose().translation
    assertTrue("$star is on the picture of the melody, $melody", (star - melody).length < EchoShape.W / 2000f * where.scale)
  }

  private fun activity(id: Int) = piano.activity.getString(id)
}
