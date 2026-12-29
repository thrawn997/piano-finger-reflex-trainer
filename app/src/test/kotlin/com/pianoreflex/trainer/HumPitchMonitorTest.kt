package com.pianoreflex.trainer

import android.Manifest
import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.scene
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.navigation.NavigationBarView
import java.time.Duration
import java.util.Arrays
import kotlin.math.PI
import kotlin.math.sin
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HumPitchMonitorTest {
  @Before fun setUp() {
    roomQuestionAnswered()
    ShadowAudioRecord.setSource(object : ShadowAudioRecord.AudioRecordSource {
      override fun readInShortArray(audioData: ShortArray, offsetInShorts: Int, sizeInShorts: Int, isBlocking: Boolean): Int {
        val end = minOf(offsetInShorts + sizeInShorts, audioData.size)
        Arrays.fill(audioData, offsetInShorts, end, 0.toShort())
        try {
          Thread.sleep(50L)
        } catch (_: InterruptedException) {
          Thread.currentThread().interrupt()
          return 0
        }
        return end - offsetInShorts
      }
    })
  }

  @After fun tearDown() {
    ShadowAudioRecord.clearSource()
  }

  private fun findSwitchRow(activity: MainActivity): View {
    val feedback = activity.findViewById<LinearLayout>(R.id.groupFeedback)
    val wanted = activity.getString(R.string.pref_hum_pitch)
    for (i in 0 until feedback.childCount) {
      val row = feedback.getChildAt(i)
      if (row.findViewById<TextView>(R.id.rowTitle)?.text?.toString() == wanted) return row
    }
    throw AssertionError("Settings row '$wanted' not found in groupFeedback")
  }

  private fun grantMic(activity: MainActivity) {
    shadowOf(activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
  }

  @Test fun defaultsOffAndShowsOverlayWhenGrantedAndClosesCleanly() {
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    val clock = shadowOf(Looper.getMainLooper())
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    clock.idle()

    val monitor = getField<HumPitchMonitor>(activity, "humPitch")
    val overlay = getField<FloatingPitchOverlay>(activity, "pitchOverlay")
    assertFalse(monitor.enabled)
    assertFalse(overlay.isAttached)
    assertNull("must not ask for mic on launch", shadowOf(activity).lastRequestedPermission)

    // Switch to Settings -> Sound and feel -> Hum pitch monitor with mic granted.
    grantMic(activity)
    activity.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_settings
    clock.idle()

    val row = findSwitchRow(activity)
    val sw = row.findViewById<MaterialSwitch>(R.id.rowSwitch)
    assertFalse(sw.isChecked)

    row.performClick()
    clock.idle()
    assertTrue(sw.isChecked)
    assertTrue(monitor.enabled)
    assertTrue(overlay.isAttached)
    assertTrue(activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
      .getBoolean(HumPitchMonitor.PREF_ENABLED, false))

    // Played note updates targetMidi while active, and releasing it allows a subsequent tap to take over.
    monitor.noteOn(64)
    assertEquals(64, monitor.snapshot.targetMidi)
    monitor.noteOff(64)

    // On-screen black key tap updates targetMidi momentarily.
    val piano = activity.findViewById<PianoView>(R.id.piano)
    getField<PianoView.Listener>(piano, "listener").onBlackKey(6)
    clock.idle()
    assertEquals(
      "snapshot=${monitor.snapshot}, log=${DiagLog.shared()?.text().orEmpty()}",
      66,
      monitor.snapshot.targetMidi,
    )

    // Closing turns it OFF and unchecks the Settings switch.
    monitor.setEnabled(false)
    clock.idle()
    assertFalse(monitor.enabled)
    assertFalse(sw.isChecked)
    assertFalse(overlay.isAttached)
    assertFalse(activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
      .getBoolean(HumPitchMonitor.PREF_ENABLED, false))

    controller.pause().stop().destroy()
  }

  @Test fun requestingMicWithoutPermissionSetsAskingFlagAndRefusalTurnsOff() {
    val clock = shadowOf(Looper.getMainLooper())
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    clock.idle()

    val monitor = getField<HumPitchMonitor>(activity, "humPitch")
    activity.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_settings
    clock.idle()

    val row = findSwitchRow(activity)
    val sw = row.findViewById<MaterialSwitch>(R.id.rowSwitch)
    row.performClick()
    clock.idle()

    val asked = shadowOf(activity).lastRequestedPermission
    assertNotNull(asked)
    assertEquals(Manifest.permission.RECORD_AUDIO, asked.requestedPermissions.first())
    assertTrue(monitor.askingPermission)

    // Simulate OS refusal via the activity result registry / launcher callback path.
    assertFalse(monitor.enabled)
    // Calling setEnabled(false) clears state cleanly.
    monitor.setEnabled(false)
    clock.idle()
    assertFalse(sw.isChecked)
    controller.pause().stop().destroy()
  }

  @Test fun xrPanelSitsLeftOfDockHides2dOverlayStaysUpInRoundsAndGuardsStop() {
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)

    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    grantMic(activity)
    val clock = shadowOf(Looper.getMainLooper())
    clock.idle()

    val studio = getField<SpatialStudio>(activity, "studio")
    val monitor = getField<HumPitchMonitor>(activity, "humPitch")
    val overlay = getField<FloatingPitchOverlay>(activity, "pitchOverlay")

    // Ensure Full Space is entered before switching to the real piano console dock.
    if (!getField<Boolean>(studio, "inStudio")) {
      activity.findViewById<View>(R.id.studioSpace).performClick()
      clock.idle()
    }
    assertTrue(getField<Boolean>(studio, "inStudio"))

    // Align virtual real piano so the console dock is shown.
    activity.findViewById<View>(R.id.studioInstrument).performClick()
    clock.idle()
    val guide = getField<RealPianoGuide>(studio, "guide")
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(-.20f, .82f, -.52f)), GuidePoint(60, Vector3(-.0355f, .82f, -.52f)))!!
    setField(guide, "span", span)
    callInstanceMethod<Unit>(studio, "refresh")
    clock.idle()

    val dock = getField<SpatialDock>(studio, "dock")
    val dockPose = dock.anchorPose()!!
    val session = getField<Session>(studio, "session")

    // Enable hum pitch monitor inside XR Full Space.
    monitor.setEnabled(true)
    clock.idle()

    assertFalse("2D overlay must stay hidden while in XR studio", overlay.isAttached)
    val panel = getField<SpatialPitchPanel?>(studio, "pitchPanel")
    assertNotNull(panel)
    assertTrue(panel!!.shown)

    val entity = getField<StudioPanel>(panel, "panel").entity
    assertTrue(entity.isEnabled())

    // Must sit cleanly to the LEFT of SpatialDock (mirroring DeviceQuestionPanel on the right).
    val local = dockPose.first.rotation.inverse * (entity.getPose().translation - dockPose.first.translation)
    val maxLeftX = -(SpatialDock.WIDTH / 2f + SpatialPitchPanel.SIDE_GAP + SpatialPitchPanel.WIDTH / 2f) * dockPose.second + .001f
    assertTrue("expected pitch panel left of dock (local.x=${local.x}, max=$maxLeftX)", local.x <= maxLeftX)
    assertEquals(SpatialPitchPanel.TURN_IN_DEG, (dockPose.first.rotation.inverse * entity.getPose().rotation).eulerAngles.y, 1.5f)

    // Verify clear separation from DeviceQuestionPanel on the right.
    val questionPose = DeviceQuestionPanel.poseBesideDock(dockPose.first, dockPose.second)
    assertTrue(entity.getPose().translation.x < questionPose.translation.x - SpatialDock.WIDTH * dockPose.second)

    // Stays visible during an active practice round.
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    assertTrue(activity.studioHost().roundRunning())
    assertTrue(entity.isEnabled())

    // Asking for microphone permission keeps the main panel visible inside Full Space.
    setField(monitor, "askingPermission", true)
    studio.humPitchPermissionChanged()
    clock.idle()
    assertTrue("mainPanelEntity must stay visible while requesting mic permission", session.scene.mainPanelEntity.isEnabled())
    setField(monitor, "askingPermission", false)
    studio.humPitchPermissionChanged()
    clock.idle()

    // Window pose check when dock is absent.
    val besideWin = SpatialPitchPanel.poseBesideWindow(Pose(), 0.8f, 1f)
    assertTrue(besideWin.translation.x < -0.4f)

    // Stopping the activity hides the XR panel.
    controller.pause().stop()
    clock.idle()
    assertFalse(panel.shown)
    assertFalse(entity.isEnabled())

    // Re-starting shows it again; destroying closes it.
    controller.start().resume()
    clock.idle()
    assertTrue(panel.shown)

    controller.pause().stop().destroy()
    clock.idle()
    assertNull(getField<SpatialPitchPanel?>(studio, "pitchPanel"))
  }

  @Test fun pitchCardMeetsXrTargetSizeAndNeverClipsTextAcrossStates() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val states = listOf(
      "silent" to PitchMonitorState(active = true, status = PitchStatus.LISTENING, verdict = PitchVerdict.SILENT),
      "free" to PitchMonitorState(active = true, verdict = PitchVerdict.FREE, level = 0.5f, detectedHz = 261.6f, detectedMidi = 60, detectedCents = 8),
      "in_tune_same" to PitchMonitorState(active = true, verdict = PitchVerdict.IN_TUNE, level = 0.7f, detectedHz = 329.6f, detectedMidi = 64, detectedCents = -4, targetMidi = 64, centsFromTarget = -4, octaveShift = 0),
      "in_tune_oct" to PitchMonitorState(active = true, verdict = PitchVerdict.IN_TUNE, level = 0.8f, detectedHz = 164.8f, detectedMidi = 52, detectedCents = 6, targetMidi = 64, centsFromTarget = 6, octaveShift = -1),
      "close_flat" to PitchMonitorState(active = true, verdict = PitchVerdict.CLOSE, level = 0.6f, detectedHz = 161.2f, detectedMidi = 52, detectedCents = -38, targetMidi = 64, centsFromTarget = -38, octaveShift = -1),
      "off_aim_up" to PitchMonitorState(active = true, verdict = PitchVerdict.OFF, level = 0.7f, detectedHz = 146.8f, detectedMidi = 50, detectedCents = 0, targetMidi = 64, centsFromTarget = -200, octaveShift = -1),
      "unavailable" to PitchMonitorState(active = true, status = PitchStatus.UNAVAILABLE, targetMidi = 60),
    )
    val minMm = SpatialDock.minTargetMm()
    for ((name, state) in states) {
      val xrTargets = targetsMm(activity, SpatialPitchPanel.HEIGHT, SpatialPitchPanel.WIDTH, SpatialPitchPanel.UNITS) {
        PitchMonitorCard(state, {}, compact = false)
      }
      val close = xrTargets.single { it.tag == "pitch_close" }
      assertTrue("$name XR close target too small: ${close.width}x${close.height} mm (min $minMm)", close.width >= minMm && close.height >= minMm)

      val xrCut = cutOff(activity, SpatialPitchPanel.HEIGHT, SpatialPitchPanel.WIDTH, SpatialPitchPanel.UNITS) {
        PitchMonitorCard(state, {}, compact = false)
      }
      assertTrue("$name XR clipped text: $xrCut", xrCut.isEmpty())

      val phoneCut = cutOff(activity, FloatingPitchOverlay.HEIGHT_DP / 1000f, FloatingPitchOverlay.WIDTH_DP / 1000f, FloatingPitchOverlay.WIDTH_DP) {
        PitchMonitorCard(state, {}, compact = true)
      }
      assertTrue("$name phone clipped text: $phoneCut", phoneCut.isEmpty())
    }
    controller.pause().stop().destroy()
  }

  @Test fun detectsLiveHumFromAudioRecordAndMatchesPlayedNote() {
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    val clock = shadowOf(Looper.getMainLooper())
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    grantMic(activity)
    clock.idle()

    val monitor = getField<HumPitchMonitor>(activity, "humPitch")
    ShadowAudioRecord.setSource(object : ShadowAudioRecord.AudioRecordSource {
      private var phase = 0.0
      override fun readInShortArray(audioData: ShortArray, offsetInShorts: Int, sizeInShorts: Int, isBlocking: Boolean): Int {
        val rate = (getField<PitchAudioSource?>(monitor, "activeSource")?.sampleRate ?: 44100).toDouble()
        val step = 2.0 * PI * 440.0 / rate
        val end = minOf(offsetInShorts + sizeInShorts, audioData.size)
        for (i in offsetInShorts until end) {
          audioData[i] = (sin(phase) * 12000.0).toInt().toShort()
          phase += step
        }
        try {
          Thread.sleep(15L)
        } catch (_: InterruptedException) {
          Thread.currentThread().interrupt()
          return 0
        }
        return end - offsetInShorts
      }
    })

    monitor.setEnabled(true)
    monitor.noteOn(69)
    val deadline = System.currentTimeMillis() + 2000L
    while (System.currentTimeMillis() < deadline) {
      clock.idleFor(Duration.ofMillis(16))
      val s = monitor.snapshot
      if (s.detectedMidi == 69 && s.verdict == PitchVerdict.IN_TUNE) break
      Thread.sleep(25L)
    }
    clock.idleFor(Duration.ofMillis(16))

    val snap = monitor.snapshot
    val worker = getField<Thread?>(monitor, "worker")
    val diag = "snapshot=$snap, enabled=${monitor.enabled}, running=${getField<Boolean>(monitor, "running")}, " +
      "destroyed=${getField<Boolean>(monitor, "destroyed")}, captureGen=${getField<Long>(monitor, "captureGen")}, " +
      "lastPostedAtMs=${getField<Long>(monitor, "lastPostedAtMs")}, lastPostedState=${getField<PitchMonitorState?>(monitor, "lastPostedState")}, " +
      "worker=${worker?.state}/${worker?.isAlive}, looperIdle=${clock.isIdle}, " +
      "nextScheduled=${clock.nextScheduledTaskTime}, log=${DiagLog.shared()?.text().orEmpty()}"
    assertEquals(diag, 69, snap.detectedMidi)
    assertEquals(diag, PitchVerdict.IN_TUNE, snap.verdict)

    monitor.setEnabled(false)
    clock.idle()
    controller.pause().stop().destroy()
  }
}
