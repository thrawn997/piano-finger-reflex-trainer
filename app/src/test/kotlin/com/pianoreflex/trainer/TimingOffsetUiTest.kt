package com.pianoreflex.trainer

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.navigation.NavigationBarView
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.getField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TimingOffsetUiTest {
  @Before
  fun setUp() {
    roomQuestionAnswered()
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  private fun keys(activity: MainActivity) =
    getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")

  @Test fun manualNudgeAndResetPersistAndUpdateSummary() {
    val clock = shadowOf(Looper.getMainLooper())
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    clock.idle()

    val nav = activity.findViewById<NavigationBarView>(R.id.nav)
    nav.selectedItemId = R.id.nav_settings
    clock.idle()

    val summary = activity.findViewById<TextView>(R.id.tvTimingSummary)
    val reset = activity.findViewById<View>(R.id.btnTimingReset)
    val plus = activity.findViewById<View>(R.id.btnTimingPlus)
    val minus = activity.findViewById<View>(R.id.btnTimingMinus)

    assertEquals(0, activity.timingOffsetMs)
    assertFalse(reset.isEnabled)
    assertTrue(summary.text.toString(), summary.text.toString().contains("0 ms"))

    plus.performClick()
    plus.performClick()
    plus.performClick()
    assertEquals(15, activity.timingOffsetMs)
    assertTrue(reset.isEnabled)
    assertTrue(summary.text.toString(), summary.text.toString().contains("+15 ms"))

    minus.performClick()
    assertEquals(10, activity.timingOffsetMs)
    val prefs = activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
    assertEquals(10, prefs.getInt(TimingCalibration.PREF_KEY, 0))

    // Recreated activity restores the persisted offset.
    controller.pause().stop().destroy()
    val second = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    assertEquals(10, second.timingOffsetMs)
    assertTrue(second.findViewById<TextView>(R.id.tvTimingSummary).text.toString().contains("+10 ms"))

    second.findViewById<View>(R.id.btnTimingReset).performClick()
    assertEquals(0, second.timingOffsetMs)
    assertEquals(0, prefs.getInt(TimingCalibration.PREF_KEY, -1))
    assertFalse(second.findViewById<View>(R.id.btnTimingReset).isEnabled)
  }

  @Test fun calibrationDialogAcceptsMidiTapsAndAppliesMeasuredOffsetToRhythmDrill() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()

    activity.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_settings
    clock.idle()
    activity.findViewById<View>(R.id.btnTimingCalibrate).performClick()
    clock.idle()

    val dialog = ShadowAlertDialog.getLatestDialog() as? AlertDialog
    assertNotNull("calibration dialog should open", dialog)
    dialog!!
    val applyBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    assertFalse("apply disabled before measuring", applyBtn.isEnabled)

    val tapBtn = dialog.findViewById<View>(R.id.btnCalibTap)!!
    tapBtn.performClick()
    val session = getField<TimingCalibration.Session>(activity, "calibSession")
    assertNotNull(session)

    // Deliver eight steady MIDI key taps 95 ms after each measured click.
    val midi = keys(activity)
    for (i in 0 until TimingCalibration.MEASURED_BEATS) {
      val beat = TimingCalibration.WARMUP_BEATS + i
      midi.onNoteOn(60, 80, "test-ble", TimingCalibration.beatAt(session.firstBeatAt, beat) + 95L)
    }

    // Advance clock past the final beat so calibration finishes.
    clock.idleFor(Duration.ofMillis(10_000))
    assertTrue("steady calibration enables Apply", applyBtn.isEnabled)
    val status = dialog.findViewById<TextView>(R.id.tvCalibStatus)!!.text.toString()
    assertTrue(status, status.contains("+95 ms"))

    applyBtn.performClick()
    clock.idle()
    assertEquals(95, activity.timingOffsetMs)

    // Switch back to Practice and play a Rhythm phrase 95 ms late: calibrated offset makes every note in time.
    activity.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_practice
    clock.idle()
    activity.findViewById<View>(R.id.btnRhythm).performClick()
    activity.findViewById<View>(R.id.btnRhythmStart).performClick()
    val drill = getField<RhythmDrill>(activity, "rhythm")
    val phrase = drill.phrase
    val beat = Rhythm.beatMs(drill.bpm)
    for (n in phrase.notes) {
      val on = Rhythm.beatAt(drill.start, drill.bpm, n.beat) + 95L
      midi.onNoteOn(60, 80, "test-ble", on)
      midi.onNoteOff(60, "test-ble", on + (n.beats * beat * 0.9).toLong())
    }
    clock.idleFor(Duration.ofMillis((beat * (phrase.beats + 6)).toLong()))
    val resultText = activity.findViewById<TextView>(R.id.tvRhythmResult).text.toString()
    assertTrue("expected 100% in time with +95 ms calibration, got: $resultText", resultText.startsWith("100% within 120 ms"))
    assertTrue(DiagLog.shared().text().contains("timing offset +95 ms"))
  }

  @Test fun bluetoothAudioOutputShowsNoticeInSettingsAndLogsRoute() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()

    val warn = activity.findViewById<TextView>(R.id.tvAudioRouteWarn)
    assertEquals(View.GONE, warn.visibility)

    val am = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val a2dp = AudioDeviceInfoBuilder.newBuilder()
      .setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
      .build()
    shadowOf(am).setOutputDevices(listOf(a2dp))

    activity.refreshAudioRoute()
    assertEquals(View.VISIBLE, warn.visibility)
    assertTrue(warn.text.toString(), warn.text.toString().contains("Bluetooth audio active"))
    assertTrue(DiagLog.shared().text().contains("Bluetooth A2DP"))

    // Disconnecting Bluetooth clears the banner.
    shadowOf(am).setOutputDevices(emptyList())
    activity.refreshAudioRoute()
    assertEquals(View.GONE, warn.visibility)
  }
}
