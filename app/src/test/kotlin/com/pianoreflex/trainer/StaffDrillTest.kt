package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.View.MeasureSpec
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.navigation.NavigationBarView
import java.time.Duration
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/** Staff notes as a drill in the app: what is shown, what is kept back, and what the log says. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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
    assertEquals("hint cue points to the exact target key when asked", GuideCue.Anchors(listOf(asked)), activity.studioHost().hintCue())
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

  @Test
  fun staffLandmarkLinesSettingPersistsLogsAndRendersSolidCuesOnPhoneAndXrPanels() {
    val clock = shadowOf(Looper.getMainLooper())
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    clock.idle()

    // Defaults on so beginners immediately get gold Treble G, Bass F, and Middle C anchors.
    assertTrue(activity.staffLandmarks)
    val badge = activity.findViewById<PromptBadgeView>(R.id.badge)
    assertTrue(getField<Boolean>(badge, "staffLandmarks"))

    // Toggle off and back on in Settings -> Practice.
    activity.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_settings
    clock.idle()
    val group = activity.findViewById<LinearLayout>(R.id.groupPractice)
    val label = activity.getString(R.string.pref_staff_landmarks)
    val row = (0 until group.childCount).map { group.getChildAt(it) }
      .first { it.findViewById<TextView>(R.id.rowTitle)?.text?.toString() == label }
    val sw = row.findViewById<MaterialSwitch>(R.id.rowSwitch)
    assertTrue(sw.isChecked)

    row.performClick()
    clock.idle()
    assertFalse(sw.isChecked)
    assertFalse(activity.staffLandmarks)
    assertFalse(getField<Boolean>(badge, "staffLandmarks"))
    assertFalse(activity.findViewById<MelodyView>(R.id.melodyView).hasStaffLandmarks)

    row.performClick()
    clock.idle()
    assertTrue(sw.isChecked)
    assertTrue(activity.staffLandmarks)
    assertTrue(getField<Boolean>(badge, "staffLandmarks"))
    assertTrue(activity.findViewById<MelodyView>(R.id.melodyView).hasStaffLandmarks)
    val prefs = activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
    assertTrue(prefs.getBoolean("staffLandmarks", false))

    // Start a Staff round: logs landmarks enabled and passes staffLandmarks through StudioHost to XR KeyboardPrompt.
    activity.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_practice
    clock.idle()
    activity.findViewById<View>(R.id.modeStaff).performClick()
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    assertTrue(activity.studioHost().keyboardPrompt()!!.staffLandmarks)
    assertTrue(DiagLog.shared().text().contains("staff landmarks on"))
    val asked = getField<PracticeRound>(activity, "practice").curMidi
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    ShadowSystemClock.advanceBy(Duration.ofMillis(700))
    midi.onNoteOn(asked, 90, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    assertTrue(DiagLog.shared().text().contains("landmark lines on"))

    // Verify Staff.draw paints crisp solid landmark pixels (no gradients) for Treble, Bass, and Middle C.
    for ((clef, midi) in listOf(Staff.Clef.TREBLE to 60, Staff.Clef.TREBLE to 69, Staff.Clef.BASS to 60, Staff.Clef.BASS to 50)) {
      val plain = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
      val withMarks = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
      Canvas(plain).let {
        it.drawColor(Color.BLACK)
        Staff.draw(it, clef, intArrayOf(midi), 120f, 120f, 18f, 160f, Color.WHITE, Color.WHITE, false, Staff.LANDMARK_COLOR_XR)
      }
      Canvas(withMarks).let {
        it.drawColor(Color.BLACK)
        Staff.draw(it, clef, intArrayOf(midi), 120f, 120f, 18f, 160f, Color.WHITE, Color.WHITE, true, Staff.LANDMARK_COLOR_XR)
      }
      var goldPixels = 0
      for (y in 0 until withMarks.height) {
        for (x in 0 until withMarks.width) {
          if (withMarks.getPixel(x, y) == Staff.LANDMARK_COLOR_XR) goldPixels++
        }
      }
      assertTrue("$clef midi=$midi draws solid XR landmark pixels (got $goldPixels)", goldPixels > 200)
    }

    // Verify KeyboardPromptView renders the XR badge differently with staffLandmarks enabled.
    fun renderCard(landmarks: Boolean): Bitmap {
      val kv = KeyboardPromptView(activity)
      kv.display(KeyboardPrompt("", "Right hand", "", KeyboardPrompt.RIGHT, 0, "", 0, null, "", 0, false, 64, -1, 0, false, landmarks))
      kv.measure(MeasureSpec.makeMeasureSpec(KeyboardPromptView.W.toInt(), MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(KeyboardPromptView.H.toInt(), MeasureSpec.EXACTLY))
      kv.layout(0, 0, KeyboardPromptView.W.toInt(), KeyboardPromptView.H.toInt())
      val bmp = Bitmap.createBitmap(KeyboardPromptView.W.toInt(), KeyboardPromptView.H.toInt(), Bitmap.Config.ARGB_8888)
      kv.draw(Canvas(bmp))
      return bmp
    }
    val xrPlain = renderCard(false)
    val xrMarked = renderCard(true)
    var xrDiff = 0
    for (y in 0 until xrMarked.height) {
      for (x in 0 until xrMarked.width) {
        if (xrPlain.getPixel(x, y) != xrMarked.getPixel(x, y)) xrDiff++
      }
    }
    assertTrue("XR KeyboardPromptView draws visible staff landmarks (diff=$xrDiff)", xrDiff > 100)

    // Persisted preference restores across activity recreation.
    controller.pause().stop().destroy()
    val second = Robolectric.buildActivity(MainActivity::class.java).setup()
    clock.idle()
    assertTrue(second.get().staffLandmarks)
    assertTrue(getField<Boolean>(second.get().findViewById<PromptBadgeView>(R.id.badge), "staffLandmarks"))
    second.pause().stop().destroy()
  }

  @Test
  fun staffHintAndTwoMissAutoRescueRevealMemoryHookAndMarkPromptAssisted() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    setField(activity, "roundLength", 5)
    activity.findViewById<View>(R.id.modeStaff).performClick()
    clock.idle()
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.staffToolsRow).visibility)
    assertFalse(activity.findViewById<View>(R.id.btnStaffHint).isEnabled)

    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    assertTrue(activity.findViewById<View>(R.id.btnStaffHint).isEnabled)
    val practice = getField<PracticeRound>(activity, "practice")
    val asked = practice.curMidi
    assertTrue("Stage 1 begins inside C4..G4 (got $asked)", asked in Staff.TREBLE_LOW..StaffCoach.TREBLE_STAGE1_HIGH)

    // 1. Tapping Hint reveals the Bill Hilton line/space hook and records one assisted miss.
    activity.findViewById<View>(R.id.btnStaffHint).performClick()
    clock.idle()
    val hintText = activity.findViewById<TextView>(R.id.tvFeedback).text.toString()
    assertTrue("shows Bill Hilton hook ($hintText)", hintText.contains(Staff.name(asked)))
    assertTrue(practice.promptMissed)

    // Answer correctly -> advances to next prompt.
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    ShadowSystemClock.advanceBy(Duration.ofMillis(900))
    midi.onNoteOn(asked, 90, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    ShadowSystemClock.advanceBy(Duration.ofMillis(900))
    clock.idle()

    // 2. Two wrong keys on the next prompt auto-rescue with the exact memory hook!
    val nextAsked = practice.curMidi
    val wrong = if (nextAsked == 60) 64 else 60
    midi.onNoteOn(wrong, 90, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    ShadowSystemClock.advanceBy(Duration.ofMillis(500))
    midi.onNoteOn(wrong, 90, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    val rescue = activity.findViewById<TextView>(R.id.tvFeedback).text.toString()
    assertTrue("2nd miss rescues with memory hook ($rescue)", rescue.contains(Staff.name(nextAsked)))
  }
}
