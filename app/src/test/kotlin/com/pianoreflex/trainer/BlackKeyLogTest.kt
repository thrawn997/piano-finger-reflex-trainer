package com.pianoreflex.trainer

import android.os.Looper
import androidx.xr.arcore.HandJointType
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/**
 * Where a fingertip on a black key was is written to the log against whichever keys are known: those
 * lined up by hand, or those found from the playing. The fingers here are the recorded ones of a round
 * on white keys, each told to the tracker as the black key just above the one it played, so the
 * fingertip is half a key to the left of the key named and level with the white keys.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BlackKeyLogTest {
  private class Studio(val controller: ActivityController<MainActivity>, val hands: HandTracker) {
    private val from = DiagLog.shared().text().lines().count { " black key " in it }
    /** The black-key lines written since this studio was opened. */
    fun lines() = DiagLog.shared().text().lines().filter { " black key " in it }.drop(from)
  }

  private fun open(): Studio {
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val hands = getField<HandTracker>(controller.get(), "hands")
    setField(hands, "job", kotlinx.coroutines.Job())
    return Studio(controller, hands)
  }

  /** The recorded presses on a white key with a black key just above it. */
  private fun underABlackKey() = RecordedPress.read(RESOURCE).filter { StudioKeys.whiteIndex(it.midi) >= 0 && Math.floorMod(it.midi, 12) in listOf(0, 2, 5, 7, 9) }

  /** Plays the recorded hands back, sounding what [notes] says for each press at the moment its own note sounded. */
  private fun replay(hands: HandTracker, presses: List<RecordedPress>, notes: (RecordedPress) -> List<Int>) {
    val clock = shadowOf(Looper.getMainLooper())
    for (press in presses) {
      clock.idleFor(Duration.ofMillis(2500))
      var now = press.moments.minOf { it.dt }
      var sounded = false
      fun sound() {
        sounded = true
        for (note in notes(press)) hands.heard(note)
      }
      for (moment in press.moments.sortedBy { it.dt }) {
        if (!sounded && moment.dt >= 0) {
          clock.idleFor(Duration.ofMillis((0 - now).toLong()))
          now = 0
          sound()
        }
        clock.idleFor(Duration.ofMillis((moment.dt - now).toLong()))
        now = moment.dt
        val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
        for (finger in 0..4) System.arraycopy(moment.xyz, finger * 3, joints, HandTracker.TIPS[finger] * 3, 3)
        hands.acceptFrame(moment.right, true, joints)
      }
      if (!sounded) sound()
      clock.idleFor(Duration.ofMillis(600))
    }
  }

  /** The keys of the recording, as a line would give them had they been lined up by hand. */
  private fun byHand(): HandTracker.KeyLine {
    val keys = KeyboardLearner().also { learner ->
      for (press in RecordedPress.read(RESOURCE)) press.mark()?.let { (white, tip) -> learner.saw(white, tip) }
    }.line!!
    return object : HandTracker.KeyLine {
      override fun keysFrom(midi: Int, x: Float, z: Float) = keys.keysFrom(midi, x, z)
      override fun aside(white: Int, x: Float, y: Float, z: Float) =
        keys.from(white.toFloat(), androidx.xr.runtime.math.Vector3(x, y, z)).let { floatArrayOf(it[1] / keys.pitch, it[2] / keys.pitch) }
    }
  }

  /** The three distances of a line, in millimetres: along, above, further up. */
  private fun mm(line: String) = Regex("(-?\\d+) mm").findAll(line).map { it.groupValues[1].toInt() }.toList()

  /** Most of the fingers were on the white key below: about half a white key to the left of the black key, and level with the white keys. */
  private fun assertMostAreWhereAWhiteKeyIsPlayed(lines: List<String>) {
    val there = lines.count { line ->
      val (along, above, further) = mm(line)
      along in -20..-4 && above in -12..12 && further in -45..45
    }
    assertTrue("$there of ${lines.size}: $lines", there * 3 >= lines.size * 2)
  }

  private fun linedUpByHand(): List<String> {
    val studio = open()
    studio.hands.learning = false
    studio.hands.keyLine = byHand()
    replay(studio.hands, underABlackKey()) { listOf(it.midi + 1) }
    assertNull(studio.hands.learner.line)
    return studio.lines().also { studio.controller.pause().stop().destroy() }
  }

  private fun foundFromThePlaying(): List<String> {
    val studio = open()
    // The round as it was played finds the keys; then the same hands are heard as black keys.
    replay(studio.hands, RecordedPress.read(RESOURCE)) { listOf(it.midi) }
    assertNotNull(studio.hands.learner.line)
    assertTrue(studio.lines().isEmpty())
    replay(studio.hands, underABlackKey()) { listOf(it.midi + 1) }
    return studio.lines().also { studio.controller.pause().stop().destroy() }
  }

  @Test fun blackKeysAreMeasuredAgainstKeysLinedUpByHandWithTheLearningOff() {
    val lines = linedUpByHand()
    assertTrue("only ${lines.size} lines", lines.size >= 5)
    for (line in lines) assertTrue(line, "against keys lined up by hand" in line)
    assertMostAreWhereAWhiteKeyIsPlayed(lines)
  }

  @Test fun blackKeysAreMeasuredAgainstKeysFoundFromThePlayingWhenNoneAreLinedUp() {
    val lines = foundFromThePlaying()
    assertTrue("only ${lines.size} lines", lines.size >= 5)
    for (line in lines) assertTrue(line, "against keys found from the playing" in line)
    assertMostAreWhereAWhiteKeyIsPlayed(lines)
  }

  @Test fun theSameKeysGiveTheSameDistancesWhicheverWayTheyAreKnown() {
    // The keys lined up by hand here are the very ones the playing finds, so the two measures must agree to the millimetre.
    val byHand = linedUpByHand().associate { Regex("black key (\\d+)").find(it)!!.groupValues[1] + " f" + Regex("finger (\\d)").find(it)!!.groupValues[1] to mm(it) }
    val found = foundFromThePlaying().associate { Regex("black key (\\d+)").find(it)!!.groupValues[1] + " f" + Regex("finger (\\d)").find(it)!!.groupValues[1] to mm(it) }
    val both = byHand.keys intersect found.keys
    assertTrue("only $both in both", both.size >= 4)
    for (key in both) for (i in 0..2) assertEquals("$key: ${byHand[key]} against ${found[key]}", byHand[key]!![i].toFloat(), found[key]!![i].toFloat(), 1f)
  }

  @Test fun aLineThatCannotSayHowHighAFingerIsFallsBackOnThePlayingOrSaysNothing() {
    val studio = open()
    val whole = byHand()
    studio.hands.learning = false
    studio.hands.keyLine = HandTracker.KeyLine { midi, x, z -> whole.keysFrom(midi, x, z) }
    replay(studio.hands, underABlackKey()) { listOf(it.midi + 1) }
    assertTrue(studio.lines().isEmpty())
    studio.controller.pause().stop().destroy()
  }

  @Test fun aBlackKeyInAChordIsNotWrittenDown() {
    val studio = open()
    studio.hands.learning = false
    studio.hands.keyLine = byHand()
    replay(studio.hands, underABlackKey()) { listOf(it.midi + 1, it.midi + 5) }
    assertTrue(studio.lines().toString(), studio.lines().isEmpty())
    studio.controller.pause().stop().destroy()
  }

  @Test fun noMoreThanFortyAreWrittenDownInOneRun() {
    val studio = open()
    studio.hands.learning = false
    studio.hands.keyLine = byHand()
    val presses = underABlackKey()
    var passes = 0
    while (passes * presses.size < 60 || passes < 2) {
      replay(studio.hands, presses) { listOf(it.midi + 1) }
      passes++
      if (passes > 20) break
    }
    assertEquals(40, studio.lines().size)
    studio.controller.pause().stop().destroy()
  }

  private companion object {
    const val RESOURCE = "/hand-at-key-presses.csv"
  }
}
