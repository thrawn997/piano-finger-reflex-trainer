package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import java.io.File
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField

/**
 * Verifies Mixed review availability in Practice, per-prompt card presentation & underlying stats
 * attribution across interleaved rounds, and its place among the drills on the console in the room.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class MixedReviewUiTest {
  @Before
  fun setUp() {
    roomQuestionAnswered()
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  private fun seedHistory(vararg modes: Int): List<Rep> {
    val now = System.currentTimeMillis()
    val reps = mutableListOf<Rep>()
    for (m in modes) {
      val notes = if (m == StatsStore.BLACK) StatsStore.BLACK_NOTES else StatsStore.WHITE_NOTES
      for (i in notes.indices) {
        val n = notes[i]
        val right = m != StatsStore.STAFF_BASS
        val finger = if (m == StatsStore.FINGER) (i % 5) + 1 else 0
        val clef = if (m == StatsStore.STAFF) "treble" else if (m == StatsStore.STAFF_BASS) "bass" else ""
        val midi = if (m == StatsStore.STAFF) 60 + StatsStore.noteSemitone(n)
        else if (m == StatsStore.STAFF_BASS) 48 + StatsStore.noteSemitone(n) else -1
        reps.add(
          Rep(
            now - 30_000L + i * 500L, m, right, finger, n, 700, true,
            -1, -1, -1, true, n, 1, midi, midi, 90, clef, 0, Rep.NO_TIMING, Float.NaN, Float.NaN, Rep.NO_TIMING,
          ),
        )
      }
    }
    return reps
  }

  private fun writeSeededHistory(vararg modes: Int) {
    val file = File(RuntimeEnvironment.getApplication().filesDir, "history.csv")
    StatsStore.saveAll(file, seedHistory(*modes))
  }

  private fun midiListener(activity: MainActivity): NativeMidiController.Listener =
    getField(getField<NativeMidiController>(activity, "midi"), "listener")

  @Test fun mixedButtonHiddenUntilTwoEligibleDrillsAndUnlocksAutomatically() {
    val clock = shadowOf(Looper.getMainLooper())
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    clock.idle()

    val btnMixed = activity.findViewById<MaterialButton>(R.id.modeMixed)
    assertEquals("hidden with empty history", View.GONE, btnMixed.visibility)

    val midi = midiListener(activity)
    // Play one prompt in Letters: still only 1 eligible drill -> Mixed stays hidden.
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    val pr = getField<PracticeRound>(activity, "practice")
    val letterMidi = 60 + StatsStore.noteSemitone(pr.curNote)
    midi.onNoteOn(letterMidi, 90, "Test piano")
    clock.idle()
    assertEquals("still hidden with 1 eligible drill", View.GONE, btnMixed.visibility)
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()

    // Switch to Black keys and answer one prompt: now 2 eligible drills -> Mixed unlocks immediately!
    activity.findViewById<View>(R.id.modeBlack).performClick()
    clock.idle()
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    val blackMidi = 60 + StatsStore.noteSemitone(pr.curNote)
    midi.onNoteOn(blackMidi, 90, "Test piano")
    clock.idle()
    assertEquals("visible once 2 eligible drills have history", View.VISIBLE, btnMixed.visibility)

    controller.pause().stop().destroy()
  }

  @Test fun mixedReviewRoundInterleavesCardsAndSavesToUnderlyingDrillsAndShowsSummary() {
    writeSeededHistory(StatsStore.LETTERS, StatsStore.FINGER, StatsStore.BLACK, StatsStore.STAFF, StatsStore.STAFF_BASS)
    val clock = shadowOf(Looper.getMainLooper())
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    clock.idle()

    val btnMixed = activity.findViewById<MaterialButton>(R.id.modeMixed)
    assertEquals(View.VISIBLE, btnMixed.visibility)

    // Select Mixed review, verify persistence, and start a 12-prompt round.
    btnMixed.performClick()
    clock.idle()
    assertTrue(activity.mixedReview)
    val prefs = activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
    assertTrue(prefs.getBoolean("mixedReview", false))

    val cue = activity.findViewById<TextView>(R.id.tvHoldCue)
    assertEquals(View.VISIBLE, cue.visibility)
    assertTrue("cue identifies Mixed drill", cue.text.toString().startsWith("Mixed · "))

    activity.roundLength = 12
    val history = getField<MutableList<Rep>>(activity, "history")
    val beforeSize = history.size
    val pr = getField<PracticeRound>(activity, "practice")
    val badge = activity.findViewById<PromptBadgeView>(R.id.badge)
    val fingerCol = activity.findViewById<View>(R.id.fingerCol)
    val midi = midiListener(activity)

    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()

    val seenModes = mutableSetOf<Int>()
    for (step in 0 until 12) {
      assertTrue("round should still be running at step $step", pr.running)
      val active = pr.activeMode
      seenModes.add(active)
      assertEquals(View.VISIBLE, cue.visibility)
      assertTrue(cue.text.toString(), cue.text.toString().contains(activity.mixedDrillLabel(active)))

      // Check card presentation matches the active underlying drill.
      val staffMidi = getField<Int>(badge, "staffMidi")
      val staffBass = getField<Boolean>(badge, "staffBass")
      when (active) {
        StatsStore.LETTERS, StatsStore.BLACK -> {
          assertEquals(View.GONE, fingerCol.visibility)
          assertEquals(-1, staffMidi)
        }
        StatsStore.FINGER -> {
          assertEquals(View.VISIBLE, fingerCol.visibility)
          assertEquals(-1, staffMidi)
        }
        StatsStore.STAFF -> {
          assertEquals(View.GONE, fingerCol.visibility)
          assertEquals(pr.curMidi, staffMidi)
          assertFalse(staffBass)
        }
        StatsStore.STAFF_BASS -> {
          assertEquals(View.GONE, fingerCol.visibility)
          assertEquals(pr.curMidi, staffMidi)
          assertTrue(staffBass)
        }
      }

      // Answer the prompt with its correct MIDI pitch.
      val answerMidi = if (active == StatsStore.STAFF || active == StatsStore.STAFF_BASS) {
        pr.curMidi
      } else {
        60 + StatsStore.noteSemitone(pr.curNote)
      }
      ShadowSystemClock.advanceBy(Duration.ofMillis(350))
      midi.onNoteOn(answerMidi, 95, "Test piano")
      clock.idleFor(Duration.ofMillis(1000))
    }

    assertFalse("round finishes after 12 prompts", pr.running)
    assertTrue("interleaved multiple drills: $seenModes", seenModes.size >= 3)
    assertEquals("every press appended to history", beforeSize + 12, history.size)
    val added = history.subList(beforeSize, history.size)
    assertEquals("recorded modes match active prompts", seenModes, added.map { it.mode() }.toSet())
    assertTrue("round summary shown", activity.showingSummary)
    val summaryRows = activity.findViewById<ViewGroup>(R.id.summaryRows)
    val summaryTexts = (0 until summaryRows.childCount).map {
      summaryRows.getChildAt(it).findViewById<TextView>(R.id.summaryLabel).text.toString()
    }
    assertTrue("summary includes Drills mixed row: $summaryTexts",
      summaryTexts.contains(activity.getString(R.string.summary_mixed_drills)))

    controller.pause().stop().destroy()
  }

  @Test fun theConsoleHasMixedAmongTheExtrasWhenThereIsEnoughToReview() {
    writeSeededHistory(StatsStore.LETTERS, StatsStore.FINGER, StatsStore.STAFF)
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    clock.idle()

    // Enter Spatial Studio and switch to real piano so SpatialDock is active.
    activity.findViewById<View>(R.id.studioSpace).performClick()
    clock.idle()
    activity.findViewById<View>(R.id.studioInstrument).performClick()
    clock.idle()

    val studio = getField<SpatialStudio>(activity, "studio")
    val dock = getField<SpatialDock>(studio, "dock")
    val mixedLabel = activity.getString(R.string.mode_mixed_short)
    assertEquals("Mixed is among the extras when there is enough to review", 3, dock.face.extras.size)
    assertTrue(dock.face.extras.any { it.button.name == mixedLabel && it.mark == Mark.MIXED })

    // Choosing it puts Mixed review on the card, ready to be played. (SpatialDockTest measures them all.)
    ShadowSystemClock.advanceBy(Duration.ofMillis(SpatialDock.TAP_GAP_MS))
    dock.open(Page.LESSONS)
    clock.idle()
    ShadowSystemClock.advanceBy(Duration.ofMillis(SpatialDock.TAP_GAP_MS))
    dock.openLesson(0)
    clock.idle()
    ShadowSystemClock.advanceBy(Duration.ofMillis(SpatialDock.TAP_GAP_MS))
    assertTrue(dock.pickDrill(mixedLabel))
    clock.idle()
    assertTrue(activity.mixedReview)
    assertEquals(mixedLabel, dock.face.extras.single { it.button.checked }.button.text)
    assertEquals(activity.getString(R.string.mode_mixed), dock.face.title)
    assertEquals(Mark.MIXED, dock.face.mark)

    // Starting Mixed review on the XR dock feeds accurate prompt & guide cues per active drill.
    ShadowSystemClock.advanceBy(Duration.ofMillis(SpatialDock.TAP_GAP_MS))
    dock.tap("Start")
    clock.idle()
    assertTrue(activity.studioHost().roundRunning())
    val pr = getField<PracticeRound>(activity, "practice")
    val cue = activity.studioHost().guideCue()
    val kp = activity.studioHost().keyboardPrompt()!!
    if (pr.activeMode == StatsStore.STAFF || pr.activeMode == StatsStore.STAFF_BASS) {
      assertEquals(GuideCue.Clear, cue)
      assertEquals(pr.curMidi, kp.staff)
    } else if (pr.activeMode == StatsStore.BLACK) {
      assertTrue(cue is GuideCue.Black)
    } else {
      assertTrue(cue is GuideCue.Note)
    }
    callInstanceMethod<Unit>(activity, "stop")
    controller.pause().stop().destroy()
  }
}
