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
import org.robolectric.util.ReflectionHelpers.getField

/** Falling stars from the card over the piano to its result and round again, played on keys. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpatialGamesTest {
  private val piano = AtThePiano()
  private val games get() = getField<SpatialGames>(piano.studio, "games")
  private val game get() = getField<StarGame?>(games, "game")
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
    piano.pass(200)
    assertEquals("any key starts it", "PLAYING", phase)
    assertFalse(shown("Game card"))
    assertTrue(shown("Stop the game") && shown("Lanterns"))
    until { stars() == 1 }
    val first = game!!.stars.single()
    piano.press(first.midi)
    assertEquals(1, game!!.caught)
    piano.pass(60)
    assertTrue("light goes up to it", shown("Ray 1") || shown("Ray 2"))
    piano.pass(1200)
    assertFalse("and it is gone", shown("Ray 1") || shown("Ray 2"))
    val score = game!!.score
    assertTrue(score > 0)

    until(200_000) { phase == "OVER" }
    assertEquals(score, prefs.getInt(SpatialGames.BEST, 0))
    assertTrue(shown("Game card"))
    assertFalse(shown("Stop the game") || shown("Lanterns"))
    assertEquals(0, stars())
    assertTrue(log, "falling stars over: wave 1, 1 stars, $score points, 1 in a row" in log && "pictures, 0 of them late" in log)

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
    assertTrue(log, "falling stars left: wave 1" in log)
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
    assertTrue("$near", abs(near.x - getField<Float>(getField(games, "field"), "middle")) < .30f)
    assertTrue(shown("Thread to the key"))
    val where = getField<SongPlacement>(games, "where")
    val thread = piano.panel("Thread to the key")!!.getPose()
    // The left end of the picture, where the key is.
    val key = thread.translation - thread.rotation * Vector3((RayView.WIDTH / 2f - RayView.START / 1000f) * where.scale, 0f, 0f)
    assertTrue("$key", (key - where.top(star.midi)).length < .002f)
  }

  @Test fun aBestScoreIsKeptAndALowerOneLeavesItAlone() {
    ready()
    prefs.edit().putInt(SpatialGames.BEST, 100_000).commit()
    piano.press(60)
    until { stars() == 1 }
    piano.press(game!!.stars.single().midi)
    until(200_000) { phase == "OVER" }
    assertEquals(100_000, prefs.getInt(SpatialGames.BEST, 0))
    assertFalse(getField<MutableState<GameFace>>(games, "face\$delegate").value.end!!.won)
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
}
