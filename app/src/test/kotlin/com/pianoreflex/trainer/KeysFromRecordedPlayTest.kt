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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/**
 * A round recorded on XR glasses, played back to the hand tracker itself: every hand position at the
 * moment it arrived and every note when it sounded. What the app finds of the keys this way has to be
 * what the recording says when read directly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeysFromRecordedPlayTest {
  private fun replay(resource: String, inRound: Boolean): Pair<HandTracker, List<String>> {
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val hands = getField<HandTracker>(activity, "hands")
    setField(hands, "job", kotlinx.coroutines.Job())
    val changes = mutableListOf<String>()
    hands.onKeysChanged = Runnable { changes.add(hands.learner.line?.let { "keys known" } ?: "keys not known") }
    for (press in RecordedPress.read(resource)) {
      // Presses in a round are seconds apart: nothing of the one before is left by the time of the next.
      clock.idleFor(Duration.ofMillis(2500))
      var now = press.moments.minOf { it.dt }
      var sounded = false
      fun sound() {
        sounded = true
        if (inRound) hands.press("letter", if (press.askedRight) "R" else "L", press.askedFinger, "C", press.midi, press.rightKey, null)
        else hands.heard(press.midi)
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
    controller.pause().stop().destroy()
    return hands to changes
  }

  private fun read(resource: String) = KeyboardLearner().also { learner ->
    for (press in RecordedPress.read(resource)) press.mark()?.let { (white, tip) -> learner.saw(white, tip) }
  }.line!!

  @Test fun theTrackerFindsTheSameKeysFromARoundAsTheRecordingHolds() {
    for (resource in listOf("/hand-at-key-presses.csv", "/finger-at-key-presses.csv")) {
      val (hands, changes) = replay(resource, inRound = true)
      val found = hands.learner.line
      assertNotNull(resource, found)
      val direct = read(resource)
      assertEquals(resource, direct.count, found!!.count)
      assertEquals(resource, direct.low to direct.high, found.low to found.high)
      assertFalse(resource, found.differsFrom(direct))
      // Found once and never lost.
      assertEquals(resource, "keys known", changes.first())
      assertFalse(resource, "keys not known" in changes)
    }
  }

  @Test fun notesPlayedOutsideARoundFindTheKeysJustTheSame() {
    val (hands, _) = replay("/hand-at-key-presses.csv", inRound = false)
    assertFalse(hands.learner.line!!.differsFrom(read("/hand-at-key-presses.csv")))
  }
}
