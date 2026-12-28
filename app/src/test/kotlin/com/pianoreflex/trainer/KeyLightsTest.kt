package com.pianoreflex.trainer

import android.os.SystemClock
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.PanelEntity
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
import org.robolectric.util.ReflectionHelpers.setField

/** The keys that are lit in the games: which, for how long, and whether the light lies on them for whoever looks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeyLightsTest {
  private val piano = AtThePiano()
  private val games get() = getField<SpatialGames>(piano.studio, "games")
  private val stage get() = getField<GameStage>(games, "stage")
  private val lights get() = getField<KeyLightsView>(stage.keys, "view")
  private val shown get() = piano.panel("Key lights")?.isEnabled() == true

  @After fun leave() = piano.close()

  /** At keys that have been lined up, with the card of the game [index]. */
  private fun ready(index: Int = 0, lined: Boolean = true) {
    piano.open()
    if (lined) piano.lineUp()
    piano.pass(3500)
    piano.click(R.id.studioGames)
    piano.pass(900)
    if (index == 0) return
    callInstanceMethod<Unit>(games, "choose", ClassParameter.from(Int::class.javaPrimitiveType, index))
    piano.pass(900)
  }

  private fun until(done: () -> Boolean) {
    val end = SystemClock.elapsedRealtime() + 90_000
    while (!done()) { assertTrue("never came", SystemClock.elapsedRealtime() < end); piano.pass(16) }
  }

  @Test fun aKeyIsLitWholeWhereItIsSeenFrom() {
    ready()
    val at = stage.placement
    assertTrue(at.adjustable)
    // Where in its picture something is, on the stage.
    fun check(eye: Vector3) {
      setField(stage, "eye", eye)
      stage.keys.look()
      val plane = RoadPlane.at(at, stage.middle)
      fun onKeys(midi: Int, x: Float, y: Float): Pair<Float, Float> {
        // On from the eye through the light, to the height of the top of the key.
        val light = plane.point(x, y)
        val up = at.top(midi).y
        val met = eye + (light - eye) * ((up - eye.y) / (light.y - eye.y))
        return met.x / (KeyboardSpan.FULL_SIZE_PITCH * at.scale) to -met.z / at.scale
      }
      for (midi in at.midiRange) {
        val key = midi - at.base
        val face = lights.face(midi)!!
        val black = KeyShape.isBlack(key)
        val corners = face.corners.toList().chunked(2).map { (x, y) -> onKeys(midi, x, y) }
        assertEquals(if (black) 4 else 8, corners.size)
        for ((across, up) in corners) {
          val name = "$midi at $across, $up"
          if (up > .040f) {
            // Up there only the tail of a white key shows, and the light keeps off the black keys beside it.
            assertTrue(name, abs(across - at.shape.tail(key)) <= at.shape.tailWidth(key) / 2f + .002f)
            assertTrue(name, up < .115f)
          } else {
            assertFalse(name, black)
            assertTrue(name, abs(across - at.shape.front(key)) <= .5f)
            assertTrue(name, up > -.012f)
          }
        }
        // Nearly all of the front of a white key, and from there most of the way to its end.
        val ups = corners.map { it.second }
        assertTrue(ups.max() - ups.min() > if (black) .060f else .110f)
        val (across, up) = onKeys(midi, face.name.x, face.name.y)
        assertEquals("its name is in the middle of what can be seen best", at.shape.front(key), across, .03f)
        assertTrue(up in if (black) 0.045f..0.065f else 0.005f..0.025f)
        // Or else further up than the fingers reach, between the black keys.
        val (aside, far) = onKeys(midi, face.past.x, face.past.y)
        assertEquals("$midi", at.shape.tail(key), aside, .03f)
        assertTrue("$midi at $far", far in .085f..0.100f)
        assertTrue(face.past.wide in .009f..at.shape.tailWidth(key) * KeyboardSpan.FULL_SIZE_PITCH * at.scale)
      }
    }
    check(at.eye(null))
    check(at.eye(null) + Vector3(-.16f, -.05f, -.08f))
  }

  @Test fun inEchoTheKeyThatSoundsIsLitAndSoIsTheOneThatIsPlayed() = checkEchoLights(high = false)

  @Test fun inEchoAnOpeningAboveTheAlignedKeysLightsTheLowerOctave() = checkEchoLights(high = true)

  private fun checkEchoLights(high: Boolean) {
    ready(1)
    assertFalse(shown)
    piano.press(60)
    val game = getField<EchoGame>(getField<EchoPlay>(games, "game"), "game")
    val range = stage.placement.midiRange
    // Exercise both placements deterministically. The game chooses a white-key opening first.
    val tune = EchoGame.tunes(SongChart.library).first { song ->
      val opening = EchoGame.opening(song, 1)
      opening.isNotEmpty() && opening.none { KeyShape.isBlack(it.semitone) } &&
        opening.any { 60 + it.semitone > range.last } == high
    }
    setField(game, "songs", listOf(tune))
    until { game.sounded == 1 }
    val keys = game.notes.map { it.midi - if (high) 12 else 0 }
    assertTrue(keys.all { it in range })
    assertTrue(shown)
    assertEquals(listOf(keys[0]), lights.lit)
    // It is out, or fading, before the next begins.
    until { game.sounded == 2 }
    assertEquals(keys[1], lights.lit.last())
    until { game.turn }
    piano.pass(1500)
    assertEquals(emptyList<Int>(), lights.lit)
    assertEquals(-1, lights.asked)

    // A player who does not find it has it shown.
    until { game.helped(SystemClock.elapsedRealtime()) != null }
    piano.pass(32)
    assertEquals(keys[0], lights.asked)
    piano.press(keys[0])
    piano.pass(32)
    assertEquals(-1, lights.asked)
    assertEquals(listOf(keys[0]), lights.lit)

    // The wrong key, and beside it the one that was wanted.
    piano.pass(600)
    val wanted = keys[1]
    val wrong = if (wanted == range.last) wanted - 1 else wanted + 1
    piano.press(wrong)
    piano.pass(32)
    assertEquals(listOf(wanted, wrong), lights.lit)
    piano.pass(900)
    repeat(2) {
      until { game.turn }
      piano.press(if (keys[0] == range.last) keys[0] - 1 else keys[0] + 1)
      piano.pass(50)
    }
    until { getField<Any>(games, "phase").toString() == "OVER" }
    assertEquals(emptyList<Int>(), lights.lit)
    assertFalse("it is dark once the game is over", shown || lights.burning)
  }

  @Test fun underFallingStarsTheKeyOfAStarIsLitAndTheOnesThatArePlayed() {
    ready()
    piano.press(60)
    val play = getField<StarPlay>(games, "game")
    val game = getField<StarGame>(play, "game")
    until { game.helped(SystemClock.elapsedRealtime()) != null }
    piano.pass(32)
    val star = game.stars.first()
    assertTrue(star.answers(lights.asked))
    val stray = (72..83).first { key -> !star.answers(key) }
    piano.press(stray)
    piano.pass(32)
    assertEquals(listOf(stray), lights.lit)
    piano.press(star.midi)
    piano.pass(32)
    assertEquals(star.midi, lights.lit.last())
    piano.click(R.id.studioGames)
    piano.pass(300)
    assertFalse(shown || lights.burning)
  }

  @Test fun overTheStudiosOwnKeysTheyStandBehindThemOutOfThePointersWay() {
    piano.open()
    piano.pass(3500)
    val board = SongPlacement.virtual(piano.panel("Piano trainer")!!)
    val stage = GameStage(piano.activity, piano.session) { null }
    stage.place(board)
    val view = getField<KeyLightsView>(stage.keys, "view")
    assertNull(view.face(59))
    assertNull(view.face(60 + StudioKeys.KEY_COUNT))
    var last = -1f
    for (midi in board.midiRange) {
      val face = view.face(midi)!!
      val (from, to) = face.corners[0] to face.corners[2]
      assertTrue("one beside the other", from >= last)
      assertTrue(to < view.wide / 2f && from > -view.wide / 2f)
      last = from
    }
    val far = -(board.gate + SongPlacement.BLACK_BACK) * board.scale
    val panel = getField<PanelEntity>(getField(stage.keys, "picture"), "panel")
    assertTrue("behind the keys", panel.getPose().translation.z < far)
    stage.close()
  }
}
