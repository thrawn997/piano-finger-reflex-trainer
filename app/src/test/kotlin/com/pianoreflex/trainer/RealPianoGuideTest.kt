package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.xr.arcore.HandJointType
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.scene
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers.getField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RealPianoGuideTest {
  class MidiActivity : MainActivity() {
    override fun handsRunning() = true
  }

  @Test fun calibrateCheckAndPracticeOnThePhysicalKeyboard() {
    shadowOf(RuntimeEnvironment.getApplication().packageManager)
      .setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(MidiActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    val status = activity.findViewById<TextView>(R.id.studioStatus)
    fun expect(id: Int) { assertEquals(activity.getString(id), status.text.toString()) }

    // Drive the same two callbacks as the physical keyboard and tracked hand.
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val hands = getField<HandTracker>(activity, "hands")
    fun hold(note: Int, x: Float) {
      midi.onNoteOn(note, 90, "Test piano")
      val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
      val i = HandTracker.TIPS[1] * 3
      joints[i] = x
      joints[i + 1] = .8f
      joints[i + 2] = -.5f
      hands.handListener!!.onHand(true, true, joints)
      clock.idleFor(Duration.ofMillis(500))
    }

    click(R.id.studioSpace)
    click(R.id.studioInstrument)
    click(R.id.studioGuide)
    expect(R.string.guide_connect)
    midi.onDevicesChanged(listOf("Test piano"))
    click(R.id.studioGuide)
    expect(R.string.guide_first)
    hold(48, 0f)
    expect(R.string.guide_second)
    hold(72, .329f)
    expect(R.string.guide_ready)

    val session = runBlocking { (Session.create(activity as Context) as SessionCreateSuccess).session }
    fun visibleMarkers() = session.scene.activitySpace.children.filterIsInstance<GltfModelEntity>().count { it.isEnabled() }
    assertEquals(2, visibleMarkers())
    midi.onNoteOn(60, 90, "Test piano")
    assertEquals(1, visibleMarkers())
    clock.idleFor(Duration.ofMillis(700))
    assertEquals(2, visibleMarkers())

    click(R.id.btnStart)
    assertTrue(visibleMarkers() in 2..3)
    expect(R.string.guide_active)
    val target = activity.studioGuideCue() as GuideCue.Note
    midi.onNoteOn(60 + StudioKeys.semitoneOfWhite(target.degree), 90, "Test piano")
    assertEquals(GuideCue.Clear, activity.studioGuideCue())
    assertEquals(0, visibleMarkers())
    clock.idleFor(Duration.ofMillis(500))
    assertTrue(visibleMarkers() in 2..3)
    click(R.id.btnStart)
    expect(R.string.guide_ready)
    click(R.id.modeBoth)
    click(R.id.btnStart)
    val both = activity.studioGuideCue() as GuideCue.Note
    val count = visibleMarkers()
    val lowNote = 48 + StudioKeys.semitoneOfWhite(both.degree)
    midi.onNoteOn(lowNote, 90, "Test piano")
    assertEquals(count - 1, visibleMarkers())
    midi.onNoteOn(lowNote + 12, 90, "Test piano")
    assertEquals(0, visibleMarkers())
    click(R.id.btnStart)

    click(R.id.modeRuns)
    click(R.id.btnStart)
    val run = activity.studioGuideCue() as GuideCue.Note
    val start = (28..42).first { it % 7 == run.degree && it + run.roomForRun in 28..42 }
    for (offset in listOf(0, 1, 2, 3, 4, 3, 2, 1, 0)) {
      val white = start + offset * run.roomForRun / 4
      midi.onNoteOn(StudioKeys.semitoneOfWhite(white), 90, "Test piano")
      val next = activity.studioGuideCue()
      if (next is GuideCue.Single) {
        val marker = session.scene.activitySpace.children.filterIsInstance<GltfModelEntity>().single { it.isEnabled() }
        assertEquals((next.white - 28) * .0235f, marker.getPose().translation.x, .0001f)
      }
    }
    assertEquals(GuideCue.Clear, activity.studioGuideCue())
    assertEquals(0, visibleMarkers())
    click(R.id.btnStart)
    click(R.id.studioGuide)
    assertEquals(0, visibleMarkers())

    // Leaving halfway through setup must never accept a delayed capture on the next visit.
    click(R.id.studioGuide)
    midi.onNoteOn(48, 90, "Test piano")
    click(R.id.studioInstrument)
    clock.idleFor(Duration.ofMillis(600))
    click(R.id.studioInstrument)
    expect(R.string.studio_status_real)
    click(R.id.studioGuide)
    expect(R.string.guide_first)
    controller.pause().stop().destroy()
  }
}
