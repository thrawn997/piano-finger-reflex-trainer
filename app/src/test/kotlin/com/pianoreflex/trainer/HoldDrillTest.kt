package com.pianoreflex.trainer

import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import com.google.android.material.navigation.NavigationBarView
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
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
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HoldDrillTest {
  @Before
  fun setUp() {
    roomQuestionAnswered()
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  private fun baseWhiteMidi(note: String): Int = when (note) {
    "C" -> 60
    "D" -> 62
    "E" -> 64
    "F" -> 65
    "G" -> 67
    "A" -> 69
    "B" -> 71
    else -> throw IllegalArgumentException("Unexpected note $note")
  }

  private fun nearestWhiteMidi(anchorMidi: Int, note: String): Int {
    val pitchClass = baseWhiteMidi(note) % 12
    return (anchorMidi - 11..anchorMidi + 11).first { Math.floorMod(it, 12) == pitchClass }
  }

  private fun collectTexts(view: View, out: MutableList<String>) {
    if (view.visibility != View.VISIBLE) return
    if (view is TextView) {
      val s = view.text?.toString().orEmpty()
      if (s.isNotEmpty()) out.add(s)
    }
    if (view is ViewGroup) {
      for (i in 0 until view.childCount) collectTexts(view.getChildAt(i), out)
    }
  }

  @Test
  fun selectingHoldModeShowsAnchorCueAndPromptFields() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()

    activity.findViewById<View>(R.id.modeHold).performClick()
    clock.idle()

    assertEquals(StatsStore.HOLD, callInstanceMethod<Int>(activity, "mode"))
    val practice = getField<PracticeRound>(activity, "practice")
    val holdCue = activity.findViewById<TextView>(R.id.tvHoldCue)
    assertEquals(View.VISIBLE, holdCue.visibility)
    val cueText = holdCue.text.toString()
    assertTrue(cueText, cueText.contains(practice.holdNote) && cueText.contains(practice.holdFinger.toString()))

    val hintText = activity.findViewById<TextView>(R.id.tvFeedback).text.toString()
    assertTrue(hintText, hintText.contains("anchor key"))
    assertNull(activity.studioHost().keyboardPrompt())

    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    val studioPrompt = activity.studioHost().keyboardPrompt()!!
    assertEquals(practice.holdNote, studioPrompt.holdNote)
    assertEquals(practice.holdFinger, studioPrompt.holdFinger)
    assertFalse(studioPrompt.holding)
  }

  @Test
  fun midiOnlyFlowLocksAnchorAdvancesRoundAndIgnoresPostRoundLift() {
    org.robolectric.RuntimeEnvironment.setQualifiers("w411dp-h891dp-xxhdpi")
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()

    val hands = getField<HandTracker>(activity, "hands")
    assertFalse("Hold & play must work with hand tracking off", hands.running)

    setField(activity, "roundLength", Progress.MIN_SAMPLES)
    activity.findViewById<View>(R.id.modeHold).performClick()
    clock.idle()

    val practice = getField<PracticeRound>(activity, "practice")
    val round = getField<RoundTally>(activity, "round")
    val feedback = activity.findViewById<TextView>(R.id.tvFeedback)
    val holdCue = activity.findViewById<TextView>(R.id.tvHoldCue)
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")

    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    assertTrue(practice.running)
    assertTrue(activity.studioHost().roundRunning())

    val anchorNote = practice.holdNote
    val initialAnchorMidi = if (practice.holdMidi > 0) practice.holdMidi else baseWhiteMidi(anchorNote)

    // 1. Pressing another white key before holding anchor stays unscored and reminds about anchor.
    val unanchoredMidi = nearestWhiteMidi(initialAnchorMidi, listOf("C", "D", "E", "F", "G", "A", "B").first { it != anchorNote })
    midi.onNoteOn(unanchoredMidi, 90, "Test Piano")
    clock.idle()
    midi.onNoteOff(unanchoredMidi, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    assertEquals(0, round.done)
    assertEquals(0, round.misses)
    assertFalse(practice.holdDown)
    assertTrue(feedback.text.toString(), feedback.text.toString().contains(anchorNote))

    // 2. Pressing anchor locks holdDown and logs it.
    midi.onNoteOn(initialAnchorMidi, 90, "Test Piano")
    clock.idle()
    val heldMidi = if (practice.holdMidi > 0) practice.holdMidi else initialAnchorMidi
    assertTrue(practice.holdDown)
    assertTrue(activity.studioHost().keyboardPrompt().holding)
    assertTrue(holdCue.text.toString(), holdCue.text.toString().startsWith("Holding"))
    assertTrue(DiagLog.shared().text().contains("held anchor key"))

    // 3. Playing prompted key while holding advances round, and lifting target key does NOT count as a lift.
    val targetMidi1 = nearestWhiteMidi(heldMidi, practice.curNote)
    midi.onNoteOn(targetMidi1, 90, "Test Piano")
    clock.idle()
    midi.onNoteOff(targetMidi1, "Test Piano", SystemClock.elapsedRealtime())
    clock.idleFor(Duration.ofMillis(1000))
    assertEquals(1, round.done)
    assertEquals(0, round.misses)
    assertEquals(0, practice.holdDrops)
    assertTrue(practice.holdDown)
    assertFalse("next prompt should be active before testing mid-prompt anchor lift", practice.awaiting)

    // 4. Lifting anchor mid-prompt counts as a miss, increments holdDrops, resets cue, and logs cleanly.
    midi.onNoteOff(heldMidi, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    assertFalse(practice.holdDown)
    assertFalse(activity.studioHost().keyboardPrompt().holding)
    assertEquals(1, practice.holdDrops)
    assertEquals(1, round.misses)
    assertTrue(holdCue.text.toString(), holdCue.text.toString().startsWith("Hold "))
    assertTrue(feedback.text.toString(), feedback.text.toString().contains("Lifted"))
    val logAfterLift = DiagLog.shared().text()
    assertTrue(logAfterLift.contains("lifted held key") && logAfterLift.contains("counted as a miss"))

    // 5. Re-anchoring and playing remaining prompts completes round cleanly (at >= Progress.MIN_SAMPLES).
    midi.onNoteOn(heldMidi, 90, "Test Piano")
    clock.idle()
    assertTrue(practice.holdDown)
    val targetMidi2 = nearestWhiteMidi(heldMidi, practice.curNote)
    midi.onNoteOn(targetMidi2, 90, "Test Piano")
    clock.idle()
    midi.onNoteOff(targetMidi2, "Test Piano", SystemClock.elapsedRealtime())
    clock.idleFor(Duration.ofMillis(1000))
    assertEquals(2, round.done)
    assertTrue(practice.running)

    val targetMidi3 = nearestWhiteMidi(heldMidi, practice.curNote)
    midi.onNoteOn(targetMidi3, 90, "Test Piano")
    clock.idle()
    midi.onNoteOff(targetMidi3, "Test Piano", SystemClock.elapsedRealtime())
    clock.idleFor(Duration.ofMillis(1000))
    assertFalse(practice.running)
    assertEquals(3, round.done)
    assertTrue(DiagLog.shared().text().contains("round ended"))

    // 6. Lifting anchor AFTER final prompt finishes is NOT counted as a miss.
    midi.onNoteOff(heldMidi, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    assertEquals(1, practice.holdDrops)
    assertEquals(1, round.misses)

    val history = getField<List<Rep>>(activity, "history")
    assertTrue(StatsStore.forMode(history, StatsStore.HOLD).isNotEmpty())
    val visibleTexts = mutableListOf<String>()
    collectTexts(activity.findViewById(android.R.id.content), visibleTexts)
    assertTrue(visibleTexts.toString(), visibleTexts.any { it.contains("Held key lifts") })
    assertTrue(visibleTexts.toString(), visibleTexts.any { it.contains("1 lift") })
  }

  @Test
  fun statsStoreCsvRoundTripAndProgressHoldModeAndTab() {
    val t0 = 1_764_504_000_000L
    val reps = listOf(
      Rep(t0, StatsStore.HOLD, true, 2, "D", 1450, false, -1, -1, -1, true),
      Rep(t0 + 1000, StatsStore.HOLD, true, 2, "D", 2300, true, -1, -1, -1, true),
      Rep(t0 + 2000, StatsStore.HOLD, true, 2, "D", 2100, true, -1, -1, -1, true),
      Rep(t0 + 3000, StatsStore.HOLD, true, 3, "E", 900, true, -1, -1, -1, true),
    )

    val out = ByteArrayOutputStream()
    StatsStore.write(out, reps)
    val csv = out.toString("UTF-8")
    assertTrue(csv, csv.contains(",hold,R,2,D,"))

    val parsed = StatsStore.read(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)))
    assertEquals(4, parsed.size)
    assertTrue(parsed.all { it.mode() == StatsStore.HOLD })
    assertEquals(4, StatsStore.forMode(parsed, StatsStore.HOLD).size)

    val advice = Progress.recommend(parsed, StatsStore.HOLD)
    assertNotNull(advice)
    assertEquals(StatsStore.HOLD, advice.mode)
    assertEquals("D", advice.note)

    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    val history = getField<MutableList<Rep>>(activity, "history")
    history.addAll(parsed)

    activity.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_progress
    clock.idle()
    activity.findViewById<View>(R.id.statsHold).performClick()
    clock.idle()
    callInstanceMethod<Unit>(activity, "renderProgress")

    val nextText = activity.findViewById<TextView>(R.id.tvNextPractice).text.toString()
    assertTrue(nextText, nextText.contains("right hand") && nextText.contains("finger 2") && nextText.contains("D"))
  }
}
