package com.pianoreflex.trainer

import android.bluetooth.BluetoothGattCharacteristic
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.navigation.NavigationBarView
import java.time.Duration
import java.util.Queue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/**
 * Verifies USB/system MIDI {@link NativeMidiController.StreamParser} CC 64 sustain parsing and the
 * opt-in "Play app piano for MIDI keyboard" monitor routing across free play, drills, and songs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NativeMidiControllerTest {
  @Before
  fun setUp() {
    roomQuestionAnswered()
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  private data class AudioReq(
    val action: SynthEngine.Action,
    val midi: Int,
    val kind: Synth.Kind?,
    val velocity: Int,
    val sustainDown: Boolean,
  )

  private fun captureAudio(activity: MainActivity): () -> List<AudioReq> {
    getField<SynthEngine>(activity, "audio").stop()
    val audio = SynthEngine()
    setField(activity, "audio", audio)
    val queue = getField<Queue<*>>(audio, "queue")
    return {
      val list = queue.map {
        AudioReq(
          action = getField(it, "action"),
          midi = getField(it, "midi"),
          kind = getField(it, "kind"),
          velocity = getField(it, "velocity"),
          sustainDown = getField(it, "sustainDown"),
        )
      }
      queue.clear()
      list
    }
  }

  private fun audioRunning(activity: MainActivity): Boolean =
    getField<Any?>(getField<SynthEngine>(activity, "audio"), "alive") != null

  private fun midiListener(activity: MainActivity): NativeMidiController.Listener =
    getField(getField<NativeMidiController>(activity, "midi"), "listener")

  private fun findSwitchRow(activity: MainActivity, titleRes: Int): View {
    val wanted = activity.getString(titleRes)
    val group = activity.findViewById<LinearLayout>(R.id.groupFeedback)
    for (i in 0 until group.childCount) {
      val row = group.getChildAt(i)
      val title = row.findViewById<TextView>(R.id.rowTitle)
      if (title != null && title.text.toString() == wanted) return row
    }
    throw AssertionError("Settings row '$wanted' not found in groupFeedback")
  }

  private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

  // ---------------------------------------------------------------- NativeMidiController.StreamParser

  @Test fun streamParserParsesNotesAndSustainCc64AcrossChannels() {
    val heard = mutableListOf<String>()
    val controller = NativeMidiController(
      RuntimeEnvironment.getApplication(),
      object : NativeMidiController.Listener {
        override fun onDevicesChanged(names: List<String>) {}
        override fun onDetails(lines: String) {}
        override fun onNoteOn(midiNote: Int, velocity: Int, deviceName: String, at: Long) {
          heard.add("on:$midiNote/$velocity:$deviceName")
        }
        override fun onNoteOff(midiNote: Int, deviceName: String, at: Long) {
          heard.add("off:$midiNote:$deviceName")
        }
        override fun onSustain(down: Boolean, deviceName: String, at: Long) {
          heard.add("sus:${if (down) "down" else "up"}:$deviceName")
        }
      },
    )
    val parser = controller.createTestParser("USB Piano")

    val payload = bytes(
      0x90, 60, 88,        // Note On C4 vel 88
      0xB0, 64, 127,       // Sustain down (ch 0)
      0xB0, 1, 127,        // Mod wheel (ignored)
      0xB0, 7, 100,        // Volume (ignored)
      0x80, 60, 64,        // Note Off C4
      0xB3, 64, 64,        // Sustain down at exact threshold (ch 3)
      0xB3, 64, 63,        // Sustain up just below threshold (ch 3)
      0xC0, 5,             // Program change (1 data byte)
      0xF0, 1, 2, 3, 0xF7, // SysEx (ignored)
      0xB0, 64, 0xF8, 0,   // Sustain up with interleaved realtime clock
      0x91, 64, 0,         // Note On velocity 0 -> Note Off E4
    )
    parser.onSend(payload, 0, payload.size, 0L)
    shadowOf(Looper.getMainLooper()).idle()

    assertEquals(
      listOf(
        "on:60/88:USB Piano",
        "sus:down:USB Piano",
        "off:60:USB Piano",
        "sus:down:USB Piano",
        "sus:up:USB Piano",
        "sus:up:USB Piano",
        "off:64:USB Piano",
      ),
      heard,
    )
    controller.close()
  }

  @Test fun streamParserHandlesSplitChunksRunningStatusAndClose() {
    val heard = mutableListOf<String>()
    val controller = NativeMidiController(
      RuntimeEnvironment.getApplication(),
      object : NativeMidiController.Listener {
        override fun onDevicesChanged(names: List<String>) {}
        override fun onDetails(lines: String) {}
        override fun onNoteOn(midiNote: Int, velocity: Int, deviceName: String, at: Long) {
          heard.add("on:$midiNote/$velocity")
        }
        override fun onNoteOff(midiNote: Int, deviceName: String, at: Long) {
          heard.add("off:$midiNote")
        }
        override fun onSustain(down: Boolean, deviceName: String, at: Long) {
          heard.add("sus:${if (down) "down" else "up"}")
        }
      },
    )
    val parser = controller.createTestParser("Split USB")

    // Split a single CC 64 message across 3 chunks, then send running status sustain off + note on.
    for (chunk in listOf(bytes(0xB0), bytes(64), bytes(127), bytes(64, 0), bytes(0x90, 62), bytes(72))) {
      parser.onSend(chunk, 0, chunk.size, 0L)
    }
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals(listOf("sus:down", "sus:up", "on:62/72"), heard)

    // After close, no further note or sustain callbacks are delivered.
    heard.clear()
    controller.close()
    val afterClose = bytes(0xB0, 64, 127, 0x90, 60, 100, 0x80, 60, 0)
    parser.onSend(afterClose, 0, afterClose.size, 0L)
    shadowOf(Looper.getMainLooper()).idle()
    assertTrue("no callbacks after close: $heard", heard.isEmpty())
  }

  @Test fun bleMidiLinkForwardsNotesAndSustainInPacketOrder() {
    val heard = mutableListOf<String>()
    val link = BleMidiLink(
      RuntimeEnvironment.getApplication(),
      null,
      "BLE Piano",
      object : BleMidiLink.Events {
        override fun onReady(link: BleMidiLink) {}
        override fun onFailed(link: BleMidiLink, why: String, reached: Boolean) {}
        override fun onLost(link: BleMidiLink) {}
        override fun onNoteOn(link: BleMidiLink, note: Int, velocity: Int, at: Long) {
          heard.add("on:$note/$velocity")
        }
        override fun onNoteOff(link: BleMidiLink, note: Int, at: Long) {
          heard.add("off:$note")
        }
        override fun onSustain(link: BleMidiLink, down: Boolean, at: Long) {
          heard.add("sus:${if (down) "down" else "up"}")
        }
        override fun onDetail(line: String) {}
      },
    )
    val io = BluetoothGattCharacteristic(BleMidiLink.MIDI_IO, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0)
    val packetMethod = BleMidiLink::class.java.getDeclaredMethod(
      "packet",
      BluetoothGattCharacteristic::class.java,
      ByteArray::class.java,
    ).apply { isAccessible = true }

    val pkt = bytes(0x80, 0x85, 0xB0, 64, 127, 0x88, 0x90, 60, 92, 0x8C, 0x80, 60, 0, 0x8F, 0xB0, 64, 0)
    packetMethod.invoke(link, io, pkt)
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals(listOf("sus:down", "on:60/92", "off:60", "sus:up"), heard)
    link.close()
  }

  // ---------------------------------------------------------------- Settings & MIDI monitor routing

  @Test fun midiMonitorSwitchDefaultsOffPersistsAndSilencesMidiWhenOff() {
    val clock = shadowOf(Looper.getMainLooper())
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    clock.idle()
    val drain = captureAudio(activity)

    assertFalse("Play app piano for MIDI keyboard defaults off", activity.midiSoundOn)

    // While off, hardware MIDI presses/releases/sustain do not sound app piano in free play.
    val midi = midiListener(activity)
    midi.onSustain(true, "Speaker Piano", SystemClock.elapsedRealtime())
    midi.onNoteOn(60, 95, "Speaker Piano")
    midi.onNoteOff(60, "Speaker Piano", SystemClock.elapsedRealtime())
    midi.onSustain(false, "Speaker Piano", SystemClock.elapsedRealtime())
    assertTrue("no synth output when MIDI monitor is off", drain().isEmpty())

    // Open Settings -> Sound and feel and toggle the switch on.
    activity.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_settings
    clock.idle()
    val row = findSwitchRow(activity, R.string.pref_midi_sound)
    val sw = row.findViewById<MaterialSwitch>(R.id.rowSwitch)
    assertFalse(sw.isChecked)

    row.performClick()
    assertTrue(sw.isChecked)
    assertTrue(activity.midiSoundOn)
    val prefs = activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
    assertTrue(prefs.getBoolean("midiSoundOn", false))

    // Restarting the activity restores the persisted preference.
    controller.pause().stop().destroy()
    val second = Robolectric.buildActivity(MainActivity::class.java).setup()
    clock.idle()
    assertTrue(second.get().midiSoundOn)
    val restoredSwitch = findSwitchRow(second.get(), R.string.pref_midi_sound).findViewById<MaterialSwitch>(R.id.rowSwitch)
    assertTrue(restoredSwitch.isChecked)
    second.pause().stop().destroy()
  }

  @Test fun midiMonitorSoundsVelocityNoteOffAndSustainAcrossFreePlayAndDrills() {
    val clock = shadowOf(Looper.getMainLooper())
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    clock.idle()
    val midi = midiListener(activity)

    // Enable "Play app piano for MIDI keyboard", then replace audio with a passive SynthEngine to inspect queued requests.
    findSwitchRow(activity, R.string.pref_midi_sound).performClick()
    var drain = captureAudio(activity)

    // 1. Free play: white key + black key + sustain pedal + release.
    midi.onSustain(true, "KeyStep", SystemClock.elapsedRealtime())
    midi.onNoteOn(60, 42, "KeyStep")
    midi.onNoteOff(60, "KeyStep", SystemClock.elapsedRealtime())
    midi.onNoteOn(61, 118, "KeyStep")
    midi.onSustain(false, "KeyStep", SystemClock.elapsedRealtime())
    midi.onNoteOff(61, "KeyStep", SystemClock.elapsedRealtime())
    assertEquals(
      listOf(
        AudioReq(SynthEngine.Action.SUSTAIN, -1, null, 0, true),
        AudioReq(SynthEngine.Action.NOTE_ON, 60, Synth.Kind.PIANO, 42, false),
        AudioReq(SynthEngine.Action.NOTE_OFF, 60, null, 0, false),
        AudioReq(SynthEngine.Action.NOTE_ON, 61, Synth.Kind.PIANO, 118, false),
        AudioReq(SynthEngine.Action.SUSTAIN, -1, null, 0, false),
        AudioReq(SynthEngine.Action.NOTE_OFF, 61, null, 0, false),
      ),
      drain(),
    )

    // 2. Letters drill: right key plays exactly once with MIDI velocity (no duplicate fire-and-forget note).
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    val target = 60 + StudioKeys.semitoneOfWhite("CDEFGAB".indexOf(getField<PracticeRound>(activity, "practice").curNote))
    drain()
    midi.onNoteOn(target, 77, "KeyStep")
    midi.onNoteOff(target, "KeyStep", SystemClock.elapsedRealtime())
    val drillReqs = drain()
    val pianoOns = drillReqs.filter { it.action == SynthEngine.Action.NOTE_ON && it.kind == Synth.Kind.PIANO }
    assertEquals(listOf(AudioReq(SynthEngine.Action.NOTE_ON, target, Synth.Kind.PIANO, 77, false)), pianoOns)
    assertTrue(drillReqs.any { it.action == SynthEngine.Action.NOTE_OFF && it.midi == target })
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()

    // 3. Scale drill (Louder up): velocities are forwarded faithfully for dynamic shaping.
    activity.findViewById<View>(R.id.btnScale).performClick()
    activity.findViewById<View>(R.id.btnScaleStart).performClick()
    clock.idle()
    drain()
    midi.onNoteOn(60, 35, "KeyStep")
    midi.onNoteOff(60, "KeyStep", SystemClock.elapsedRealtime())
    midi.onNoteOn(62, 80, "KeyStep")
    midi.onNoteOff(62, "KeyStep", SystemClock.elapsedRealtime())
    midi.onNoteOn(64, 120, "KeyStep")
    midi.onNoteOff(64, "KeyStep", SystemClock.elapsedRealtime())
    assertEquals(
      listOf(
        AudioReq(SynthEngine.Action.NOTE_ON, 60, Synth.Kind.PIANO, 35, false),
        AudioReq(SynthEngine.Action.NOTE_OFF, 60, null, 0, false),
        AudioReq(SynthEngine.Action.NOTE_ON, 62, Synth.Kind.PIANO, 80, false),
        AudioReq(SynthEngine.Action.NOTE_OFF, 62, null, 0, false),
        AudioReq(SynthEngine.Action.NOTE_ON, 64, Synth.Kind.PIANO, 120, false),
        AudioReq(SynthEngine.Action.NOTE_OFF, 64, null, 0, false),
      ),
      drain(),
    )
    activity.findViewById<View>(R.id.btnScale).performClick()
    clock.idle()

    // 4. Rhythm drill: MIDI keys sound with velocity and damp on release.
    activity.findViewById<View>(R.id.btnRhythm).performClick()
    activity.findViewById<View>(R.id.btnRhythmStart).performClick()
    clock.idle()
    drain()
    midi.onNoteOn(60, 91, "KeyStep")
    midi.onNoteOff(60, "KeyStep", SystemClock.elapsedRealtime())
    assertEquals(
      listOf(
        AudioReq(SynthEngine.Action.NOTE_ON, 60, Synth.Kind.PIANO, 91, false),
        AudioReq(SynthEngine.Action.NOTE_OFF, 60, null, 0, false),
      ),
      drain(),
    )
    activity.findViewById<View>(R.id.btnRhythm).performClick()
    clock.idle()

    // 5. Tune (Melody) drill: MIDI keys sound with velocity and damp on release.
    activity.findViewById<View>(R.id.btnMelody).performClick()
    activity.findViewById<View>(R.id.btnMelodyStart).performClick()
    clock.idle()
    drain()
    midi.onNoteOn(64, 68, "KeyStep")
    midi.onNoteOff(64, "KeyStep", SystemClock.elapsedRealtime())
    assertEquals(
      listOf(
        AudioReq(SynthEngine.Action.NOTE_ON, 64, Synth.Kind.PIANO, 68, false),
        AudioReq(SynthEngine.Action.NOTE_OFF, 64, null, 0, false),
      ),
      drain(),
    )
    activity.findViewById<View>(R.id.btnMelody).performClick()
    clock.idle()

    // 6. Disconnecting all MIDI devices while pedal is down releases sustain cleanly.
    midi.onSustain(true, "KeyStep", SystemClock.elapsedRealtime())
    drain()
    midi.onDevicesChanged(emptyList())
    assertEquals(
      listOf(AudioReq(SynthEngine.Action.SUSTAIN, -1, null, 0, false)),
      drain(),
    )

    // 7. Turning the switch off releases sustain cleanly.
    midi.onSustain(true, "KeyStep", SystemClock.elapsedRealtime())
    drain()
    // Keep soundOn off so toggling midiSoundOn off stops audio instead of starting a live thread over queue.
    setField(activity, "soundOn", false)
    findSwitchRow(activity, R.string.pref_midi_sound).performClick()
    assertFalse(activity.midiSoundOn)
    assertFalse("audio stops when both Key sounds and MIDI monitor are off", audioRunning(activity))
    assertEquals(
      listOf(AudioReq(SynthEngine.Action.SUSTAIN, -1, null, 0, false)),
      drain(),
    )

    controller.pause().stop().destroy()
  }

  @Test fun midiMonitorSuppressedDuringTimingCalibrationAndWorksIndependentlyOfKeySounds() {
    val clock = shadowOf(Looper.getMainLooper())
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    clock.idle()
    val midi = midiListener(activity)

    findSwitchRow(activity, R.string.pref_midi_sound).performClick()
    var drain = captureAudio(activity)

    // During timing offset calibration, MIDI taps measure latency against the woodblock without firing piano notes.
    activity.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_settings
    clock.idle()
    activity.findViewById<View>(R.id.btnTimingCalibrate).performClick()
    clock.idle()
    val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
    assertNotNull(dialog)
    dialog.findViewById<View>(R.id.btnCalibTap)!!.performClick()
    drain()
    midi.onNoteOn(60, 88, "KeyStep", SystemClock.elapsedRealtime())
    assertTrue(
      "no piano note during timing calibration",
      drain().none { it.action == SynthEngine.Action.NOTE_ON && it.kind == Synth.Kind.PIANO },
    )
    dialog.dismiss()
    clock.idleFor(Duration.ofMillis(100))
    org.junit.Assert.assertNull("dismissing calibration dialog clears calibSession", getField<Any?>(activity, "calibSession"))

    // Turning off Key sounds while Play app piano for MIDI keyboard is on keeps SynthEngine running and sounding MIDI.
    findSwitchRow(activity, R.string.pref_sound).performClick()
    assertFalse(activity.soundOn)
    assertTrue(activity.midiSoundOn)
    assertTrue("audio stays active while MIDI monitor is on", audioRunning(activity))
    drain = captureAudio(activity)
    midi.onNoteOn(67, 105, "KeyStep")
    midi.onNoteOff(67, "KeyStep", SystemClock.elapsedRealtime())
    assertEquals(
      listOf(
        AudioReq(SynthEngine.Action.NOTE_ON, 67, Synth.Kind.PIANO, 105, false),
        AudioReq(SynthEngine.Action.NOTE_OFF, 67, null, 0, false),
      ),
      drain(),
    )

    controller.pause().stop().destroy()
  }
}
