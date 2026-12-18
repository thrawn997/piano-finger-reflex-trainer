package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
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
 * attribution across interleaved rounds, and XR SpatialDock mode-wing surfacing and 56dp sizing.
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

  @Test fun spatialDockSurfacesMixedWhenEligibleAndAll8ModeChipsMeet56dpTargets() {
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
    assertEquals("dock exposes 7 drills + Mixed when eligible", StatsStore.MODES + 1, dock.face.modes.size)
    assertTrue("Mixed chip present in mode wing", dock.face.modes.any { it.name == mixedLabel && it.shown })

    // Selecting Mixed from the dock mode wing activates Mixed review on the host.
    ShadowSystemClock.advanceBy(Duration.ofMillis(SpatialDock.TAP_GAP_MS))
    dock.toggleModes()
    clock.idle()
    ShadowSystemClock.advanceBy(Duration.ofMillis(SpatialDock.TAP_GAP_MS))
    assertTrue(dock.chooseMode(mixedLabel))
    clock.idle()
    assertTrue(activity.mixedReview)
    assertEquals(mixedLabel, dock.face.activeMode)

    // Measure all 8 ModeWingBar chips at real XR reading distance and verify 56dp size & >= 6mm separation.
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(0f, .80f, -.50f)), GuidePoint(72, Vector3(.329f, .80f, -.50f)))!!
    val eyes = Vector3(span.standPose.translation.x, .80f + .37f, -.50f + .30f)
    val wingEntity = getField<androidx.xr.scenecore.PanelEntity>(dock, "modeWing")
    val wingLocal = wingEntity.getPose()
    val wingWorldPose = Pose(
      span.standPose.translation + span.standPose.rotation * wingLocal.translation,
      span.standPose.rotation * wingLocal.rotation,
    )

    val scale = 2
    val widthPx = (SpatialDock.UNITS * scale).toInt()
    val heightPx = (SpatialDock.UNITS * (SpatialDock.WING_HEIGHT / SpatialDock.WIDTH) * scale).toInt()
    val paletteField = Class.forName("com.pianoreflex.trainer.SpatialDockKt").getDeclaredField("DockPalette").apply { isAccessible = true }
    val palette = paletteField.get(null) as ColorScheme
    val host = FrameLayout(activity).apply {
      setViewTreeLifecycleOwner(activity)
      setViewTreeViewModelStoreOwner(activity)
      setViewTreeSavedStateRegistryOwner(activity)
    }
    val face = dock.face.copy(modeOpen = true)
    val compose = ComposeView(activity).apply {
      setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
      setViewTreeLifecycleOwner(activity)
      setViewTreeViewModelStoreOwner(activity)
      setViewTreeSavedStateRegistryOwner(activity)
      setContent {
        BoxWithConstraints(Modifier.fillMaxSize()) {
          val density = (constraints.maxWidth.toFloat() / SpatialDock.UNITS).takeIf { it > 0f } ?: LocalDensity.current.density
          CompositionLocalProvider(LocalDensity provides Density(density, 1f)) {
            MaterialTheme(colorScheme = palette) { ModeWingBar(face) {} }
          }
        }
      }
    }
    host.addView(compose, FrameLayout.LayoutParams(widthPx, heightPx))
    val decor = activity.window.decorView as ViewGroup
    decor.addView(host, ViewGroup.LayoutParams(widthPx, heightPx))
    try {
      clock.idleFor(Duration.ofMillis(16))
      repeat(2) {
        host.measure(MeasureSpec.makeMeasureSpec(widthPx, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY))
        host.layout(0, 0, widthPx, heightPx)
        clock.idleFor(Duration.ofMillis(16))
      }
      val rootForTest = (0 until compose.childCount).map { compose.getChildAt(it) }.filterIsInstance<RootForTest>().single()
      val mmPerPxX = SpatialDock.WIDTH * 1000f / widthPx
      val mmPerPxY = SpatialDock.WING_HEIGHT * 1000f / heightPx
      val rects = mutableListOf<FloatArray>()
      fun walk(node: SemanticsNode) {
        if (node.config.getOrNull(SemanticsActions.OnClick) != null) {
          val b = node.boundsInRoot
          rects += floatArrayOf(b.left * mmPerPxX, b.top * mmPerPxY, b.right * mmPerPxX, b.bottom * mmPerPxY)
        }
        for (c in node.children) walk(c)
      }
      walk(rootForTest.semanticsOwner.rootSemanticsNode)
      assertEquals("all 8 mode chips rendered", StatsStore.MODES + 1, rects.size)
      val minMm = maxOf(
        SpatialDock.minTargetMm((wingWorldPose.translation - eyes).length),
        SpatialDock.MIN_TARGET_DP * SpatialDock.MM_PER_DP,
      )
      rects.sortBy { it[0] }
      for (i in rects.indices) {
        val w = rects[i][2] - rects[i][0]
        val h = rects[i][3] - rects[i][1]
        assertTrue("chip $i width $w mm >= $minMm mm", w >= minMm)
        assertTrue("chip $i height $h mm >= $minMm mm", h >= minMm)
        if (i + 1 < rects.size) {
          val gap = rects[i + 1][0] - rects[i][2]
          assertTrue("chip $i..${i + 1} gap $gap mm >= 6 mm", gap >= 6f)
        }
      }
    } finally {
      compose.disposeComposition()
      decor.removeView(host)
    }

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
