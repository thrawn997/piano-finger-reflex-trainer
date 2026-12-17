package com.pianoreflex.trainer

import android.os.Looper
import android.view.View
import android.widget.TextView
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField

/** The first minute on a phone with nothing saved, no MIDI keyboard and no glasses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FirstRunTest {
  @Test
  fun aNewInstallReachesAScoredPressInTwoTapsWithNothingToDismiss() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    assertNull("nothing to dismiss", ShadowDialog.getLatestDialog())
    assertNull("no permission is asked for", shadowOf(activity).lastRequestedPermission)
    assertNull("nothing else is opened", shadowOf(activity).nextStartedActivity)
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pagePractice).visibility)
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pianoCard).visibility)
    assertEquals("the first drill is the first step", StatsStore.LETTERS, callInstanceMethod<Int>(activity, "mode"))
    val hint = activity.findViewById<TextView>(R.id.tvFeedback)
    assertEquals("No piano needed to begin. Tap Start, then tap the key you see on the keyboard below.", hint.text.toString())
    assertTrue("the path names where to begin", activity.findViewById<TextView>(R.id.tvPath).text.startsWith("Lesson 1, step 1 of 10 · Letters only"))
    for (id in intArrayOf(R.id.modeLetters, R.id.modeFinger, R.id.modeBoth, R.id.modeRuns)) {
      assertTrue("the drills are on the first page", activity.findViewById<View>(id).isShown)
    }
    val history = getField<MutableList<Rep>>(activity, "history")
    assertEquals(0, history.size)

    // Tap one: Start.
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    val practice = getField<PracticeRound>(activity, "practice")
    assertTrue(practice.running)
    assertTrue(hint.text.toString(), hint.text.startsWith("Tap the key named on the card."))
    assertNull(ShadowDialog.getLatestDialog())

    // Tap two: the key asked for, on the on-screen keyboard.
    val piano = activity.findViewById<PianoView>(R.id.piano)
    val listener = getField<PianoView.Listener>(piano, "listener")
    listener.onWhiteKey(practice.curNote)
    clock.idle()
    assertEquals("the second tap is a scored press", 1, history.size)
    assertTrue(history[0].correct)
    assertEquals(StatsStore.LETTERS, history[0].mode())
    assertNull(ShadowDialog.getLatestDialog())

    // Once something has been played the hints are the ordinary ones.
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    assertFalse(practice.running)
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    assertEquals("Play each key as it appears.", hint.text.toString())
  }
}
