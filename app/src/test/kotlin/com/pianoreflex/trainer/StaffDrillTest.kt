package com.pianoreflex.trainer

import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.TextView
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
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/** Staff notes as a drill in the app: what is shown, what is kept back, and what the log says. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StaffDrillTest {
  @Before
  fun setUp() {
    roomQuestionAnswered()
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  @Test
  fun theNoteIsShownOnTheStaffAndNeverAsALetterOrALightAndAnOctaveMissIsSaid() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    setField(activity, "roundLength", 3)
    activity.findViewById<View>(R.id.modeStaff).performClick()
    clock.idle()
    assertEquals(StatsStore.STAFF, callInstanceMethod<Int>(activity, "mode"))
    assertEquals(View.GONE, activity.findViewById<View>(R.id.fingerCol).visibility)

    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    val practice = getField<PracticeRound>(activity, "practice")
    assertTrue(practice.running)
    val asked = practice.curMidi
    assertTrue(asked in Staff.TREBLE_LOW..Staff.TREBLE_HIGH)

    val card = activity.studioKeyboardPrompt()!!
    assertEquals("the card at the keys draws the note and prints no letter", asked, card.staff)
    assertEquals("", card.note)
    assertEquals(KeyboardPrompt.RIGHT, card.side)
    assertEquals(0, card.finger)
    assertEquals("no key is lit: that would read the staff for the player", GuideCue.Clear, activity.studioGuideCue())
    assertEquals(asked, getField<Int>(activity.findViewById<View>(R.id.badge), "staffMidi"))
    val described = activity.findViewById<View>(R.id.badge).contentDescription.toString()
    assertFalse("the description does not name the note: $described", Regex("\\b${practice.curNote}\\b").containsMatchIn(described.removePrefix("Right hand")))

    // The same letter in the other octave, or for B the octave above it.
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val out = if (asked + 12 <= 83) asked + 12 else asked - 12
    ShadowSystemClock.advanceBy(Duration.ofMillis(900))
    midi.onNoteOn(out, 90, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    val feedback = activity.findViewById<TextView>(R.id.tvFeedback).text.toString()
    assertTrue(feedback, feedback.contains("another octave"))
    val log = DiagLog.shared().text()
    assertTrue(log.contains("staff: ${Staff.name(out)} played for ${Staff.name(asked)}, the right letter in the wrong octave"))
    assertEquals("the same note is still asked for", asked, practice.curMidi)

    ShadowSystemClock.advanceBy(Duration.ofMillis(900))
    midi.onNoteOn(asked, 90, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    val history = activity.history()
    assertTrue(history.last().correct)
    assertEquals(StatsStore.STAFF, history.last().mode())

    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    val ended = DiagLog.shared().text().substringAfterLast("staff in the round: ")
    assertTrue(ended, ended.startsWith("1 notes, median ") && ended.contains("0% first try, 1 octave misses"))
  }
}
