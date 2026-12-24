package com.pianoreflex.trainer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.navigation.NavigationBarView
import java.time.Duration
import java.util.Queue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
 * Verifies 3D key-pose placement via SceneCore [PointSourceParams], opt-in XR Settings wiring,
 * and automatic fallback to stereo [SynthEngine] whenever spatial audio is off, unaligned, or unsupported.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpatialKeyAudioTest {
  @Before
  fun setUp() {
    roomQuestionAnswered()
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  private fun enterXrStudio(): Pair<org.robolectric.android.controller.ActivityController<MainActivity>, MainActivity> {
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    clock.idle()
    activity.findViewById<View>(R.id.studioSpace).performClick()
    clock.idle()
    activity.findViewById<View>(R.id.studioInstrument).performClick()
    clock.idle()
    return controller to activity
  }

  private fun alignRealPiano(activity: MainActivity): KeyboardSpan {
    val studio = getField<SpatialStudio>(activity, "studio")
    val guide = getField<RealPianoGuide>(studio, "guide")
    val span = KeyboardSpan.measure(
      GuidePoint(48, Vector3(-.20f, .82f, -.52f)),
      GuidePoint(72, Vector3(.129f, .82f, -.52f)),
    )!!
    setField(guide, "span", span)
    return span
  }

  private fun captureStereoQueue(activity: MainActivity): Queue<*> {
    getField<SynthEngine>(activity, "audio").stop()
    val audio = SynthEngine()
    setField(activity, "audio", audio)
    return getField(audio, "queue")
  }

  @Test
  fun keyboardSpanAudioPoseOrdersLeftToRightAndClampsEndpoints() {
    val span = KeyboardSpan.measure(
      GuidePoint(48, Vector3(-.20f, .80f, -.50f)),
      GuidePoint(72, Vector3(.129f, .80f, -.50f)),
    )!!
    val c3 = span.audioPose(48)
    val fs3 = span.audioPose(54)
    val c4 = span.audioPose(60)
    val g4 = span.audioPose(67)
    val c5 = span.audioPose(72)

    assertTrue("keys progress monotonically left to right", c3.translation.x < fs3.translation.x &&
      fs3.translation.x < c4.translation.x && c4.translation.x < g4.translation.x && g4.translation.x < c5.translation.x)
    assertEquals("audio pose sits above key surface", .80f + KeyboardSpan.AUDIO_UP, c4.translation.y, .001f)
    assertTrue("black key sits slightly further back than white key", fs3.translation.z < c4.translation.z)

    // Out-of-range MIDI cues clamp cleanly to the aligned span endpoints instead of drifting meters away.
    assertEquals(c3.translation.x, span.audioPose(21).translation.x, .0001f)
    assertEquals(c5.translation.x, span.audioPose(108).translation.x, .0001f)

    // Negative MIDI anchors to the midpoint of the aligned keyboard.
    val center = span.audioPose(-1)
    assertEquals((c3.translation.x + c5.translation.x) / 2f, center.translation.x, .002f)
  }

  @Test
  fun keyPoseToEntityPlacementAndPointSourceParamsConfigureCleanlyInFullSpace() {
    val (controller, activity) = enterXrStudio()
    val clock = shadowOf(Looper.getMainLooper())
    val studio = getField<SpatialStudio>(activity, "studio")
    val guide = getField<RealPianoGuide>(studio, "guide")
    val session = getField<Session>(studio, "session")

    // Before alignment, keyAudioPose is null and spatial cues fall back to stereo.
    assertNull(guide.keyAudioPose(60))
    val stereoQueue = captureStereoQueue(activity)
    studio.setSpatialKeyAudioEnabled(true)
    activity.studioHost().songTone(60)
    assertEquals("unaligned real piano falls back cleanly to stereo SynthEngine", 1, stereoQueue.size)

    // Align the physical keyboard and verify RealPianoGuide produces 3D poses in activitySpace.
    alignRealPiano(activity)
    val lowPose = guide.keyAudioPose(48)
    val midPose = guide.keyAudioPose(60)
    val highPose = guide.keyAudioPose(72)
    assertNotNull(lowPose)
    assertNotNull(midPose)
    assertNotNull(highPose)
    assertTrue("activity-space key poses increase left to right",
      lowPose!!.translation.x < midPose!!.translation.x && midPose.translation.x < highPose!!.translation.x)

    // Wire a recording StreamHandle over the real SceneCore Entity + PointSourceParams builder configuration.
    val played = mutableListOf<Pair<Int, SpatialKeyAudio.Cue>>()
    val touched = mutableListOf<Pair<Int, Int>>()
    var createdAnchor: Entity? = null
    var configuredBuilder = false
    val recordingBackend = object : SpatialKeyAudio.Backend {
      override fun hasSpatialAudio(session: Session): Boolean = true
      override fun createAnchor(session: Session): Entity =
        SpatialKeyAudio.SceneCoreBackend.createAnchor(session).also { createdAnchor = it }
      override fun configureBuilder(session: Session, builder: AudioTrack.Builder, anchor: Entity) {
        SpatialKeyAudio.SceneCoreBackend.configureBuilder(session, builder, anchor)
        configuredBuilder = true
      }
      override fun sourceTypeLabel(session: Session, track: AudioTrack): String = "POINT_SOURCE"
      override fun startStream(context: Context, session: Session, anchor: Entity): SpatialKeyAudio.StreamHandle {
        val builder = AudioTrack.Builder()
          .setAudioAttributes(
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
              .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
              .build(),
          )
          .setAudioFormat(
            AudioFormat.Builder()
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setSampleRate(48000)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build(),
          )
          .setBufferSizeInBytes(4096)
          .setTransferMode(AudioTrack.MODE_STREAM)
        configureBuilder(session, builder, anchor)
        return object : SpatialKeyAudio.StreamHandle {
          override fun enqueue(pitch: Int, cue: SpatialKeyAudio.Cue, velocity: Int, ms: Int) {
            played += pitch to cue
            touched += velocity to ms
          }
          override fun stop() {}
        }
      }
    }
    studio.spatialAudio = SpatialKeyAudio(activity, { session }, { studio.spatialAudioPose(it) }, recordingBackend)

    stereoQueue.clear()
    activity.studioHost().songTone(48)
    assertTrue("SceneCore PointSourceParams configured on AudioTrack.Builder", configuredBuilder)
    assertNotNull("anchor entity created", createdAnchor)
    assertEquals("low C positioned on left", lowPose.translation.x, createdAnchor!!.getPose().translation.x, .001f)

    activity.studioHost().songTone(72, 80, 640)
    assertEquals("a key that is struck, and a note of a song", listOf(Synth.DEFAULT_VELOCITY to Synth.ALONE, 80 to 640), touched)
    assertEquals("high C repositions anchor entity right", highPose!!.translation.x, createdAnchor!!.getPose().translation.x, .001f)
    assertEquals("spatial cues do not double-sound on stereo SynthEngine", 0, stereoQueue.size)
    assertEquals(listOf(48 to SpatialKeyAudio.Cue.PIANO, 72 to SpatialKeyAudio.Cue.PIANO), played)
    assertEquals(2, studio.spatialAudio.placedCount)
    assertTrue(DiagLog.shared().text().contains("spatial key audio: first cue placed at aligned key C3"))

    // Stopping cleanly logs summary and detaches the anchor entity.
    studio.setSpatialKeyAudioEnabled(false)
    clock.idle()
    assertFalse(studio.spatialAudio.active)
    assertTrue(DiagLog.shared().text().contains("spatial key audio closed: 2 cues placed at keys"))
    controller.pause().stop().destroy()
  }

  @Test
  fun gracefulFallbackToStereoWhenUnsupportedOrThrowingAndOffByDefault() {
    val (controller, activity) = enterXrStudio()
    val studio = getField<SpatialStudio>(activity, "studio")
    val session = getField<Session>(studio, "session")
    alignRealPiano(activity)
    val stereoQueue = captureStereoQueue(activity)

    // 1. Default off: cues go straight to stereo SynthEngine.
    assertFalse("3D key audio cues opt-in (off by default)", studio.isSpatialKeyAudioEnabled())
    activity.studioHost().songTone(60)
    assertEquals(1, stereoQueue.size)

    // 2. Missing SPATIAL_AUDIO capability -> logs unavailability and falls back silently to stereo.
    val noCapabilityBackend = object : SpatialKeyAudio.Backend {
      override fun hasSpatialAudio(session: Session): Boolean = false
      override fun createAnchor(session: Session): Entity = throw AssertionError("should not create anchor without capability")
      override fun configureBuilder(session: Session, builder: AudioTrack.Builder, anchor: Entity) {}
      override fun sourceTypeLabel(session: Session, track: AudioTrack): String = "DEFAULT"
      override fun startStream(context: Context, session: Session, anchor: Entity): SpatialKeyAudio.StreamHandle =
        throw AssertionError("should not start stream without capability")
    }
    studio.spatialAudio = SpatialKeyAudio(activity, { session }, { studio.spatialAudioPose(it) }, noCapabilityBackend)
    studio.setSpatialKeyAudioEnabled(true)
    stereoQueue.clear()
    activity.studioHost().songTone(64)
    assertEquals("falls back silently to stereo when capability absent", 1, stereoQueue.size)
    assertTrue(DiagLog.shared().text().contains("does not report SPATIAL_AUDIO capability"))

    // 3. PointSourceParams / AudioTrack throws -> catches cleanly, cleans up anchor, falls back to stereo.
    var detached = false
    val throwingBackend = object : SpatialKeyAudio.Backend {
      override fun hasSpatialAudio(session: Session): Boolean = true
      override fun createAnchor(session: Session): Entity = SpatialKeyAudio.SceneCoreBackend.createAnchor(session)
      override fun configureBuilder(session: Session, builder: AudioTrack.Builder, anchor: Entity) {
        throw UnsupportedOperationException("simulated missing spatializer")
      }
      override fun sourceTypeLabel(session: Session, track: AudioTrack): String = "DEFAULT"
      override fun startStream(context: Context, session: Session, anchor: Entity): SpatialKeyAudio.StreamHandle {
        try {
          configureBuilder(session, AudioTrack.Builder(), anchor)
          throw AssertionError("expected exception")
        } finally {
          detached = true
        }
      }
    }
    studio.spatialAudio = SpatialKeyAudio(activity, { session }, { studio.spatialAudioPose(it) }, throwingBackend)
    stereoQueue.clear()
    activity.studioHost().songTone(67)
    assertTrue(detached)
    assertFalse(studio.spatialAudio.active)
    assertEquals("falls back silently to stereo on exception", 1, stereoQueue.size)
    assertTrue(DiagLog.shared().text().contains("UnsupportedOperationException: simulated missing spatializer"))

    controller.pause().stop().destroy()
  }

  @Test
  fun spatialAudioSwitchAppearsOnlyOnXrDevicesAndPersistsPreference() {
    // Non-XR phone: no 3D key audio cues switch in Settings -> Sound and feel.
    val phoneController = Robolectric.buildActivity(MainActivity::class.java).setup()
    val phone = phoneController.get()
    shadowOf(Looper.getMainLooper()).idle()
    val phoneFeedback = phone.findViewById<LinearLayout>(R.id.groupFeedback)
    val switchLabel = phone.getString(R.string.pref_spatial_audio)
    val phoneMatch = (0 until phoneFeedback.childCount).map { phoneFeedback.getChildAt(it) }
      .firstOrNull { it.findViewById<TextView>(R.id.rowTitle)?.text?.toString() == switchLabel }
    assertNull("phone should not display XR-only 3D key audio cues switch", phoneMatch)
    phoneController.pause().stop().destroy()

    // XR device: switch appears under Sound and feel, defaults unchecked, and persists across restarts.
    val (xrController, xr) = enterXrStudio()
    val clock = shadowOf(Looper.getMainLooper())
    xr.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_settings
    clock.idle()
    val feedback = xr.findViewById<LinearLayout>(R.id.groupFeedback)
    val row = (0 until feedback.childCount).map { feedback.getChildAt(it) }
      .first { it.findViewById<TextView>(R.id.rowTitle)?.text?.toString() == switchLabel }
    val sw = row.findViewById<MaterialSwitch>(R.id.rowSwitch)
    assertFalse(sw.isChecked)

    row.performClick()
    clock.idle()
    assertTrue(sw.isChecked)
    assertTrue(getField<SpatialStudio>(xr, "studio").isSpatialKeyAudioEnabled())
    val prefs = xr.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
    assertTrue(prefs.getBoolean(SpatialKeyAudio.PREF_KEY, false))

    xrController.pause().stop().destroy()
    val second = Robolectric.buildActivity(MainActivity::class.java).setup()
    clock.idle()
    assertTrue(getField<SpatialStudio>(second.get(), "studio").isSpatialKeyAudioEnabled())
    second.pause().stop().destroy()
  }
}
