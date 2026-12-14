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

    val card = activity.studioHost().keyboardPrompt()!!
    assertEquals("the card at the keys draws the note and prints no letter", asked, card.staff)
    assertEquals("", card.note)
    assertEquals(KeyboardPrompt.RIGHT, card.side)
    assertEquals(0, card.finger)
    assertEquals("no key is lit: that would read the staff for the player", GuideCue.Clear, activity.studioHost().guideCue())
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
    midi.onNoteOn(asked, 95, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    val history = activity.history()
    assertEquals(2, history.size)
    assertFalse(history[0].correct)
    assertEquals(asked, history[0].targetMidi)
    assertEquals(out, history[0].playedMidi)
    assertEquals(90, history[0].velocity)
    assertEquals("treble", history[0].clef)
    assertTrue(history[1].correct)
    assertEquals(StatsStore.STAFF, history[1].mode())
    assertEquals(asked, history[1].targetMidi)
    assertEquals(asked, history[1].playedMidi)
    assertEquals(95, history[1].velocity)
    assertEquals("treble", history[1].clef)

    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    val ended = DiagLog.shared().text().substringAfterLast("staff in the round: ")
    assertTrue(ended, ended.startsWith("1 notes, median ") && ended.contains("0% first try, 1 octave misses"))
  }

  @Test
  fun theBassRoundIsChosenBesideTheTrebleOneAndReadsWithTheLeftHand() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    setField(activity, "roundLength", 3)
    activity.findViewById<View>(R.id.modeStaff).performClick()
    clock.idle()
    assertTrue(activity.findViewById<View>(R.id.staffBass).isShown)
    activity.findViewById<View>(R.id.staffBass).performClick()
    clock.idle()
    val practice = getField<PracticeRound>(activity, "practice")
    assertTrue("the card between rounds is already on the bass staff", getField<Boolean>(activity.findViewById<View>(R.id.badge), "staffBass"))
    assertEquals("Left hand", activity.findViewById<TextView>(R.id.tvHand).text.toString())

    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    val asked = practice.curMidi
    assertTrue(asked in Staff.BASS_LOW..Staff.BASS_HIGH)
    val card = activity.studioHost().keyboardPrompt()!!
    assertEquals(asked, card.staff)
    assertTrue(card.staffBass)
    assertEquals("", card.note)
    assertEquals(KeyboardPrompt.LEFT, card.side)
    assertEquals(GuideCue.Clear, activity.studioHost().guideCue())
    val badge = activity.findViewById<View>(R.id.badge)
    assertTrue(getField<Boolean>(badge, "staffBass"))
    assertTrue(badge.contentDescription.toString(), badge.contentDescription.toString().endsWith("play the note on the bass staff"))

    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    // The same letter an octave up: a key the on-screen keyboard has, and still a miss.
    ShadowSystemClock.advanceBy(Duration.ofMillis(900))
    midi.onNoteOn(asked + 12, 90, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    assertTrue(activity.findViewById<TextView>(R.id.tvFeedback).text.toString().contains("another octave"))
    assertEquals(asked, practice.curMidi)
    // The exact key, well below the two octaves measured at the piano.
    ShadowSystemClock.advanceBy(Duration.ofMillis(900))
    midi.onNoteOn(asked, 95, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    val history = activity.history()
    assertEquals(2, history.size)
    assertFalse(history[0].correct)
    assertTrue(history[1].correct)
    assertTrue(history.all { it.mode() == StatsStore.STAFF_BASS && it.clef == "bass" && !it.rightHand && it.targetMidi == asked })

    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    val log = DiagLog.shared().text()
    assertTrue(log.contains("staff: round is now bass notes for the left hand"))
    val ended = log.substringAfterLast("bass staff in the round: ")
    assertTrue(ended, ended.startsWith("1 notes, median ") && ended.contains("0% first try, 1 octave misses"))

    // Back to the treble round: the right hand's again.
    activity.findViewById<View>(R.id.staffSingle).performClick()
    clock.idle()
    assertFalse(getField<Boolean>(activity.findViewById<View>(R.id.badge), "staffBass"))
    assertEquals("Right hand", activity.findViewById<TextView>(R.id.tvHand).text.toString())
  }

  @Test
  fun existingNonStaffDrillWritesPlayedMidiAndVelocityThroughMidiListener() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    setField(activity, "roundLength", 2)
    activity.findViewById<View>(R.id.modeFinger).performClick()
    clock.idle()
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()

    val practice = getField<PracticeRound>(activity, "practice")
    val targetMidi = 60 + StatsStore.noteSemitone(practice.curNote)
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    ShadowSystemClock.advanceBy(Duration.ofMillis(700))
    midi.onNoteOn(targetMidi, 83, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()

    val saved = activity.history().last()
    assertTrue(saved.correct)
    assertEquals(StatsStore.FINGER, saved.mode())
    assertEquals(-1, saved.targetMidi)
    assertEquals(targetMidi, saved.playedMidi)
    assertEquals(83, saved.velocity)
    assertEquals("", saved.clef)
  }
}
