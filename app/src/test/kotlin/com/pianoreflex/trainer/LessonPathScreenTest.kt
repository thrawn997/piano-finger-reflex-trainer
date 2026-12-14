package com.pianoreflex.trainer

import android.os.Looper
import android.view.View
import android.widget.TextView
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import java.time.Duration
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.robolectric.util.ReflectionHelpers.getField

/** The step to be on, shown on Practice with one touch to go to it, and kept when the app is opened again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LessonPathScreenTest {
  @Before
  fun setUp() {
    roomQuestionAnswered()
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  private fun open(): MainActivity {
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    shadowOf(Looper.getMainLooper()).idle()
    return activity
  }

  private fun MainActivity.pathText() = findViewById<TextView>(R.id.tvPath).text.toString()

  @Test
  fun oneTouchGoesToTheStepToBeOnFromAnotherDrillAndTheStepIsKept() {
    val clock = shadowOf(Looper.getMainLooper())
    var activity = open()
    val go = activity.findViewById<View>(R.id.btnPath)
    assertEquals("Lesson 1 · Letters only — 0 of 40 prompts, right hand", activity.pathText())
    assertEquals(View.VISIBLE, go.visibility)
    assertEquals("Next: Letters", activity.studioPathLabel())

    // Wander off to another drill, then come back with one touch.
    activity.findViewById<View>(R.id.modeRuns).performClick()
    clock.idle()
    assertEquals(StatsStore.RUNS, callInstanceMethod<Int>(activity, "mode"))
    go.performClick()
    clock.idle()
    assertEquals(StatsStore.LETTERS, callInstanceMethod<Int>(activity, "mode"))
    assertTrue("a round is begun", getField<PracticeRound>(activity, "practice").running)
    assertEquals("the hand that is short is the one asked for", 1, getField<Int>(activity, "handFilter"))
    assertEquals("nothing to go to while a round runs", View.GONE, go.visibility)
    assertTrue(DiagLog.shared().text().substringAfterLast("path: now at").isNotEmpty())
    assertTrue(DiagLog.shared().text().contains("path: going to lesson 1 letter"))
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()

    // History that meets the mark moves the pointer on.
    val history = getField<MutableList<Rep>>(activity, "history")
    var at = System.currentTimeMillis() - 600_000
    for (i in 0 until 80) {
      at += 3000
      history.add(Rep(at, StatsStore.LETTERS, i % 2 == 0, 0, StatsStore.WHITE_NOTES[i % 7], 1700, true, -1, -1, -1, true, "", 1))
    }
    callInstanceMethod<Unit>(activity, "refreshPath", ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    assertTrue(activity.pathText(), activity.pathText().startsWith("Lesson 1 · Finger + key — "))
    assertEquals("Step done — next: Finger + key", getField<String>(activity, "pathDone"))
    assertTrue(DiagLog.shared().text().contains("path: step reached, lesson 1 letter"))

    // It stays moved when the app is opened again, even before the saved presses say so.
    activity = open()
    assertTrue(activity.pathText(), activity.pathText().startsWith("Lesson 1 · Finger + key — "))
    assertEquals("Next: Finger", activity.studioPathLabel())
  }
}
