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
  fun theConsoleIsGivenPlainCoachingChecklistAndMonotonicProgress() {
    val activity = open()
    // Every letter right, but slower than the mark: what is short is the speed.
    val history = getField<MutableList<Rep>>(activity, "history")
    var at = System.currentTimeMillis() - 600_000
    for (i in 0 until 80) {
      at += 3000
      history.add(Rep(at, StatsStore.LETTERS, i % 2 == 0, 0, StatsStore.WHITE_NOTES[i % 7], 2500, true, -1, -1, -1, true, "", 1))
    }
    callInstanceMethod<Unit>(activity, "refreshPath", ClassParameter.from(Boolean::class.javaPrimitiveType, false))
    val host = activity.studioHost()
    assertEquals(1, host.pathStepNumber())
    val coaching = host.stepLacks(1)
    assertTrue(coaching, coaching.contains("Get faster") && coaching.contains("2.50 s") && coaching.contains("2.00 s"))
    assertEquals("four fifths of the way: the mark over the time now", .8f, host.stepNear(1), .001f)
    val checks = host.stepChecks(1)
    assertEquals(4, checks.size)
    assertTrue("prompts and accuracy checks are already met", checks[0].met && checks[1].met)
    assertTrue("speed check is highlighted as focus", !checks[2].met && checks[2].focus)

    // Hurried uneven runs with a recurring pause on fingers 5->4 explain to slow down and name the pause.
    for (i in 0 until 14) {
      at += 9000
      history.add(Rep(at, StatsStore.RUNS, true, 1, StatsStore.WHITE_NOTES[i % 7], 1200, true, -1, 1700, 61, true, "", 1))
      at += 9000
      val l = Rep(at, StatsStore.RUNS, false, 1, StatsStore.WHITE_NOTES[i % 7], 1200, true, -1, 1300, 50, true, "", 1)
      l.slowGap = 4
      history.add(l)
    }
    callInstanceMethod<Unit>(activity, "refreshPath", ClassParameter.from(Boolean::class.javaPrimitiveType, false))
    val runCoaching = host.stepLacks(4)
    assertTrue(runCoaching, runCoaching.contains("Left hand") && runCoaching.contains("Slow down") && runCoaching.contains("even timing") && runCoaching.contains("5→4"))
    val runChecks = host.stepChecks(4)
    assertEquals(3, runChecks.size)
    assertTrue(runChecks[0].met && runChecks[0].text.contains("14/14"))
    assertFalse(runChecks[1].met)
    assertTrue(!runChecks[2].met && runChecks[2].focus && runChecks[2].text.contains("50/80%"))
  }

  @Test
  fun theSummaryOfARoundIsGoneOnAnotherDay() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    clock.idle()
    fun shown(id: Int) = activity.findViewById<View>(id).visibility == View.VISIBLE
    fun start() = activity.findViewById<View>(R.id.btnStart).contentDescription
    activity.findViewById<View>(R.id.btnStart).performClick()
    repeat(Progress.MIN_SAMPLES) {
      clock.idleFor(Duration.ofMillis(900))
      activity.findViewById<View>(R.id.btnPlayed).performClick()
    }
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    assertTrue(shown(R.id.summaryContent))
    assertEquals(activity.getString(R.string.go_again), start())

    // Gone and back on the same day, it is still there.
    controller.pause().stop().start().resume()
    clock.idle()
    assertTrue(shown(R.id.summaryContent))

    callInstanceMethod<Unit>(activity, "updateDaily", ClassParameter.from(Long::class.javaPrimitiveType, System.currentTimeMillis() - 2 * 86_400_000L))
    controller.pause().stop().start().resume()
    clock.idle()
    assertFalse(shown(R.id.summaryContent))
    assertTrue(shown(R.id.promptContent))
    assertEquals(activity.getString(R.string.start), start())
    assertEquals(activity.getString(R.string.today_value, Progress.MIN_SAMPLES, 50),
      activity.findViewById<View>(R.id.tileToday).findViewById<TextView>(R.id.tileValue).text.toString())
  }

  @Test
  fun oneTouchGoesToTheStepToBeOnFromAnotherDrillAndTheStepIsKept() {
    val clock = shadowOf(Looper.getMainLooper())
    var activity = open()
    val go = activity.findViewById<View>(R.id.btnPath)
    assertEquals("Lesson 1, step 1 of 10 · Letters only — play 40 prompts (0 done), right hand", activity.pathText())
    assertEquals(View.VISIBLE, go.visibility)
    val host = activity.studioHost()
    assertEquals(1, host.pathStepNumber())
    assertEquals("Letters only", host.stepName(1))
    assertEquals("Right hand · Play 40 prompts (0 done)", host.stepLacks(1))
    assertEquals(0f, host.stepNear(1), 0f)
    assertFalse(host.stepDone(1))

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
    assertTrue(activity.pathText(), activity.pathText().startsWith("Lesson 1, step 2 of 10 · Finger + key — "))
    assertEquals("Step done — next: Finger + key", getField<String>(activity, "pathDone"))
    assertTrue(DiagLog.shared().text().contains("path: step reached, lesson 1 letter"))

    // It stays moved when the app is opened again, even before the saved presses say so.
    activity = open()
    assertTrue(activity.pathText(), activity.pathText().startsWith("Lesson 1, step 2 of 10 · Finger + key — "))
    assertEquals(2, activity.studioHost().pathStepNumber())
    assertTrue(activity.studioHost().stepDone(1))
    assertEquals("Finger + key", activity.studioHost().stepName(2))
  }

  @Test
  fun rhythmIsAStepThatGoOpensOnTheMetreStillShort() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = open()
    // The six steps before Rhythm are reached; its own history has three in a bar done and four not begun.
    getField<android.content.SharedPreferences>(activity, "prefs").edit().putInt("pathReached", 0b111111).apply()
    val history = getField<MutableList<Rep>>(activity, "history")
    var at = System.currentTimeMillis() - 600_000
    for (i in 0 until 24) {
      at += 800
      history.add(Rep(at, StatsStore.RHYTHM, true, 0, "C", 30, true, -1, -1, -1, false, "C", 1, -1, 60, 70, "", 76, 30, 1f, 1f, Rep.NO_TIMING).apply { metre = 3 })
    }
    callInstanceMethod<Unit>(activity, "refreshPath", ClassParameter.from(Boolean::class.javaPrimitiveType, false))
    assertEquals("Lesson 3, step 7 of 10 · Rhythm — 4/4: play 24 notes with click at 72–80 bpm (0 done)", activity.pathText())
    assertEquals("Rhythm", activity.studioHost().stepName(7))
    assertEquals("4/4: 0 of 24 notes", activity.studioHost().stepStripNeed(7))

    val drill = getField<RhythmDrill>(activity, "rhythm")
    callInstanceMethod<Unit>(activity, "setRhythm", ClassParameter.from(Int::class.javaPrimitiveType, 3), ClassParameter.from(Int::class.javaPrimitiveType, 60))
    activity.findViewById<View>(R.id.btnPath).performClick()
    clock.idle()
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.rhythmContent).visibility)
    assertEquals("the metre still short", 4, drill.metre)
    assertEquals("a tempo the mark counts", 72, drill.bpm)
    assertFalse("the click waits to be started", drill.running)
    assertTrue(DiagLog.shared().text().contains("path: rhythm card opened in 4/4 at 72 bpm"))

    // Rounds in four that meet the mark finish the step and the path moves on to the bass staff.
    for (i in 0 until 24) {
      at += 800
      history.add(Rep(at, StatsStore.RHYTHM, true, 0, "C", 30, true, -1, -1, -1, false, "C", 1, -1, 60, 70, "", 72, 30, 1f, 1f, Rep.NO_TIMING).apply { metre = 4 })
    }
    callInstanceMethod<Unit>(activity, "refreshPath", ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    assertTrue(activity.pathText(), activity.pathText().startsWith("Lesson 4, step "))
    assertTrue(DiagLog.shared().text().contains("path: step reached, lesson 3 rhythm"))
  }

  @Test
  fun theScaleIsAStepForEachHandThatGoOpensOnThatHand() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = open()
    getField<android.content.SharedPreferences>(activity, "prefs").edit().putInt("pathReached", 0b11111111).apply()
    callInstanceMethod<Unit>(activity, "refreshPath", ClassParameter.from(Boolean::class.javaPrimitiveType, false))
    assertEquals("Lesson 4, step 9 of 10 · Scale, right hand — play 3 clean runs in a row (0 done) — even timing, volume & connected keys", activity.pathText())
    assertEquals("Scale, right hand", activity.studioHost().stepName(9))
    assertEquals("0 of 3 clean runs in a row", activity.studioHost().stepStripNeed(9))

    val drill = getField<ScaleDrill>(activity, "scale")
    activity.findViewById<View>(R.id.btnPath).performClick()
    clock.idle()
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.scaleContent).visibility)
    assertEquals(Scale.Pattern.RIGHT, drill.pattern)
    assertTrue(DiagLog.shared().text().contains("path: scale card opened for the right hand"))

    // Three even runs played in the drill finish the right hand's step, and the path asks for the left.
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    repeat(3) {
      activity.findViewById<View>(R.id.btnScaleStart).performClick()
      var at = android.os.SystemClock.elapsedRealtime() + 1000
      for (key in Scale.keys(true)) {
        at += 500
        midi.onNoteOn(key, 70, "test", at)
        midi.onNoteOff(key, "test", at + 480)
      }
      clock.idleFor(Duration.ofMillis(ScaleDrill.RELEASE_WAIT_MS + 50))
      // The rows are stamped from the clock, which a test must move on between runs.
      clock.idleFor(Duration.ofSeconds(10))
    }
    assertEquals("Lesson 4, step 10 of 10 · Scale, left hand — play 3 clean runs in a row (0 done) — even timing, volume & connected keys", activity.pathText())
    assertTrue(DiagLog.shared().text().contains("path: step reached, lesson 4 scale"))
    val result = activity.findViewById<TextView>(R.id.tvScaleResult).text.toString()
    assertTrue(result, result.endsWith("Step done — next: Scale, left hand"))
    activity.findViewById<View>(R.id.btnPath).performClick()
    clock.idle()
    assertEquals(Scale.Pattern.LEFT, drill.pattern)
  }
}
