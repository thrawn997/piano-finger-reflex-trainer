package com.pianoreflex.trainer

import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Button
import androidx.appcompat.app.AlertDialog
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.scenecore.scene
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.PanelEntity
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpatialSongsTest {
  private class Studio {
    val controller = kotlin.run {
      ShadowChoreographer.setPaused(true)
      ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
      shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
      Robolectric.buildActivity(MainActivity::class.java).setup()
    }
    val activity: MainActivity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val studio = getField<SpatialStudio>(activity, "studio")
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val songs get() = getField<SpatialSongs>(studio, "songs")
    val run get() = getField<SongRun>(songs, "run")
    val view get() = getField<SongRunway>(songs, "runway")
    val root get() = getField<Entity>(view, "root")
    val panel get() = getField<PanelEntity>(view, "panel")
    val readout get() = getField<View>(view, "readout")
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    fun advanceTo(at: Long) {
      ShadowSystemClock.advanceBy(Duration.ofMillis((at - SystemClock.elapsedRealtime()).coerceAtLeast(0)))
      clock.idle()
    }
    fun pick(index: Int) {
      val list = (ShadowDialog.getLatestDialog() as AlertDialog).listView
      list.performItemClick(null, index, list.adapter.getItemId(index))
      clock.idle()
    }
    init { click(R.id.studioSpace) }
  }

  @Test fun theVisibleSongPickerStartsFlyingNotesAndVirtualPressesScoreAtTheGate() {
    val s = Studio()
    s.click(R.id.studioSongs)
    s.pick(0)
    val tempo = ShadowDialog.getLatestDialog() as AlertDialog
    val cue = tempo.findViewById<android.widget.CheckBox>(R.id.songFingerHint)!!
    assertFalse(cue.isChecked)
    cue.performClick()
    s.pick(0)
    val game = s.run
    assertEquals(72, game.bpm)
    assertFalse(s.activity.studioRoundRunning())
    assertTrue(s.readout.contentDescription.contains("Count in"))
    assertSame(getField<GltfModelEntity>(s.studio, "piano"), s.root.parent)
    val badge = getField<GltfModelEntity>(s.view, "openingBadge")
    assertTrue(badge.isEnabled())
    assertEquals(3, game.chart.openingFinger)
    val brackets = getField<GltfModelEntity>(s.view, "brackets")
    assertFalse(brackets.isEnabled())
    val chips = getField<Array<GltfModelEntity>>(s.view, "chips")
    s.advanceTo(game.firstBeat - 400)
    val chip = chips[0]
    assertTrue(chip.isEnabled())
    val far = chip.getPose().translation
    assertTrue(brackets.isEnabled())
    val open = brackets.getScale()
    s.advanceTo(game.firstBeat - 35)
    val near = chip.getPose().translation
    assertTrue(near.z > far.z && near.y < far.y)
    assertEquals(2 * KeyboardSpan.FULL_SIZE_PITCH, near.x, .0001f)
    assertTrue(brackets.getScale() < open)
    assertEquals(near.x, brackets.getPose().translation.x, .0001f)
    s.activity.playStudioKey(1, -1) // The actual C-sharp, even though the melody uses only white keys.
    val cross = getField<GltfModelEntity>(s.view, "retry")
    assertTrue(cross.isEnabled())
    assertEquals(KeyboardSpan.FULL_SIZE_PITCH / 2f, cross.getPose().translation.x, .0001f)
    assertTrue(cross.getPose().translation.z < 0 && cross.getPose().translation.y > .01f)
    s.activity.playStudioKey(4, 2)
    assertFalse(cross.isEnabled())
    assertFalse(badge.isEnabled())
    assertFalse(chip.isEnabled())
    assertEquals(1, game.matched)
    assertTrue(s.readout.contentDescription.contains("On time"))
    s.advanceTo(game.end + 40)
    assertTrue(s.readout.contentDescription.contains("1/30"))
    assertTrue(s.readout.performClick())
    assertNotSame(game, s.run)
    assertEquals(0, s.run.matched)
    s.click(R.id.btnStart)
    assertFalse(s.songs.active)
    assertNull(s.root.parent)
    assertTrue(s.activity.studioRoundRunning())
    s.controller.pause().stop().destroy()
  }

  @Test fun aRealSongUsesItsCalibratedOctaveAndDeviceEventTimeAndRestoresTheGuide() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    s.midi.onDevicesChanged(listOf("MIDI piano"))
    val guide = getField<RealPianoGuide>(s.studio, "guide")
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(.10f, .80f, -.50f)),
      GuidePoint(60, Vector3(.10f, .81f, -.6645f)))!!
    setField(guide, "span", span)
    s.songs.start(SongChart.library[1], 104)
    s.clock.idle()
    val game = s.run
    assertEquals(48, game.baseMidi)
    assertNull(getField<GltfModelEntity?>(s.view, "openingBadge"))
    assertEquals(.10f, s.root.getPose().translation.x, .0001f)
    assertEquals(-.50f, s.root.getPose().translation.z, .0001f)
    assertEquals(-1f, (s.root.getPose().rotation * Vector3.Right).z, .0001f)
    val scene = getField<Session>(s.songs, "session").scene
    val perception = callInstanceMethod<Any>(scene.perceptionSpace, "getRtScenePose\$scenecore")
    val drawing = callInstanceMethod<Any>(scene.activitySpace, "getRtEntity")
    fun move(x: Float) = callInstanceMethod<Unit>(perception, "setActivitySpacePose",
      ClassParameter.from(Pose::class.java, Pose(Vector3(x, 0f, 0f))))
    move(.20f)
    assertSame(scene.activitySpace, s.root.parent)
    callInstanceMethod<Unit>(drawing, "onOriginChanged")
    s.clock.idleFor(Duration.ofMillis(32))
    assertEquals(.30f, s.root.getPose().translation.x, .0001f)
    move(.25f) // Some glasses update the reference space silently.
    s.advanceTo(game.firstBeat + 250)
    assertEquals(.35f, s.root.getPose().translation.x, .0001f)
    assertSame(game, s.run)
    val cross = getField<GltfModelEntity>(s.view, "retry")
    assertFalse(cross.isEnabled()) // A missed onset is not a wrong keypress.
    s.midi.onNoteOn(72, 90, "MIDI piano", game.firstBeat)
    assertFalse(cross.isEnabled()) // Outside the measured range. Never fold it down to C3.
    s.midi.onNoteOn(60, 90, "MIDI piano", game.firstBeat)
    assertTrue(cross.isEnabled())
    assertEquals(7 * KeyboardSpan.FULL_SIZE_PITCH, cross.getPose().translation.x, .0001f)
    assertEquals(0, game.matched)
    s.midi.onNoteOn(48, 90, "MIDI piano", game.firstBeat + 5)
    assertEquals(1, game.perfect)
    assertEquals(2, game.extra)
    s.midi.onDevicesChanged(emptyList())
    assertFalse(s.songs.active)
    assertNull(s.root.parent)
    assertSame(span, guide.songSpan())
    s.controller.pause().stop().destroy()
  }
}
