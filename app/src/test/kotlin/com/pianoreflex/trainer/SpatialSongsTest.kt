package com.pianoreflex.trainer

import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Button
import androidx.appcompat.app.AlertDialog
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
    s.pick(0)
    val game = s.run
    assertEquals(72, game.bpm)
    assertFalse(s.activity.studioRoundRunning())
    assertTrue(s.readout.contentDescription.contains("Count in"))
    assertSame(getField<GltfModelEntity>(s.studio, "piano"), s.root.parent)
    val chips = getField<Array<GltfModelEntity>>(s.view, "chips")
    s.advanceTo(game.firstBeat - 400)
    val chip = chips[0]
    assertTrue(chip.isEnabled())
    val far = chip.getPose().translation
    s.advanceTo(game.firstBeat - 35)
    val near = chip.getPose().translation
    assertTrue(near.z > far.z && near.y < far.y)
    assertEquals(2 * KeyboardSpan.FULL_SIZE_PITCH, near.x, .0001f)
    s.activity.playStudioKey(4, 2)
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
    assertEquals(.10f, s.root.getPose().translation.x, .0001f)
    assertEquals(-.50f, s.root.getPose().translation.z, .0001f)
    assertEquals(-1f, (s.root.getPose().rotation * Vector3.Right).z, .0001f)
    s.advanceTo(game.firstBeat + 250)
    s.midi.onNoteOn(60, 90, "MIDI piano", game.firstBeat)
    assertEquals(0, game.matched)
    s.midi.onNoteOn(48, 90, "MIDI piano", game.firstBeat + 5)
    assertEquals(1, game.perfect)
    assertEquals(1, game.extra)
    s.midi.onDevicesChanged(emptyList())
    assertFalse(s.songs.active)
    assertNull(s.root.parent)
    assertSame(span, guide.songSpan())
    s.controller.pause().stop().destroy()
  }
}
