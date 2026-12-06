package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.xr.arcore.HandJointType
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.PanelEntity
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
import org.robolectric.util.ReflectionHelpers.setField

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
    hold(84, .4935f)
    expect(R.string.guide_too_wide)
    hold(72, .329f)
    expect(R.string.guide_ready)

    val session = runBlocking { (Session.create(activity as Context) as SessionCreateSuccess).session }
    val guide = getField<RealPianoGuide>(getField<SpatialStudio>(activity, "studio"), "guide")
    val markers = getField<List<GltfModelEntity>>(guide, "markers").toList()
    val label = getField<KeyboardPromptView>(guide, "promptView")
    val panel = getField<PanelEntity>(guide, "promptPanel")
    val labelPose = panel.getPose()
    fun visibleMarkers() = markers.count { it.isEnabled() }
    fun strikes() = session.scene.activitySpace.children.filterIsInstance<GltfModelEntity>()
      .filter { it !in markers && it.isEnabled() }
    fun press(note: Int) { midi.onNoteOn(note, 90, "Test piano") }
    fun checkPrompt(note: String) {
      val cue = activity.studioKeyboardPrompt()!!
      assertEquals(note, cue.note)
      assertTrue(label.contentDescription.toString().contains(cue.hand))
      assertTrue(label.contentDescription.toString().contains(cue.note))
      assertTrue(label.contentDescription.toString().contains(cue.detail))
      assertTrue(panel.isEnabled())
      assertEquals(labelPose, panel.getPose())
    }
    assertFalse(panel.isEnabled())
    assertEquals(.329f / 2, labelPose.translation.x, .0001f)
    assertEquals(2, visibleMarkers())
    press(60)
    assertEquals(1, visibleMarkers())
    clock.idleFor(Duration.ofMillis(700))
    assertEquals(2, visibleMarkers())

    click(R.id.btnStart)
    val target = activity.studioGuideCue() as GuideCue.Note
    val letters = "CDEFGAB"
    checkPrompt(letters[target.degree].toString())
    assertEquals(0, visibleMarkers())
    expect(R.string.guide_active)
    press(85) // Outside the aligned span. Never fold a strike onto a different octave.
    assertTrue(strikes().isEmpty())
    press(61) // A black key is still a retry and sits behind and between the two white keys.
    val miss = strikes().single()
    assertEquals(.0235f * 7.5f, miss.getPose().translation.x, .0001f)
    assertTrue(miss.getPose().translation.z < -.5f)
    clock.idleFor(Duration.ofMillis(450))
    assertTrue(strikes().isEmpty())
    press(60 + StudioKeys.semitoneOfWhite((target.degree + 1) % 7))
    assertEquals(miss, strikes().single())
    assertEquals(target, activity.studioGuideCue())
    assertEquals(0, visibleMarkers())
    assertTrue(label.isClickable)
    label.performClick()
    assertFalse(label.isClickable)
    assertTrue(visibleMarkers() in 2..3)
    press(60 + StudioKeys.semitoneOfWhite(target.degree))
    assertEquals(GuideCue.Clear, activity.studioGuideCue())
    assertEquals(0, visibleMarkers())
    assertEquals(2, strikes().size) // A different glyph from the miss, at the accepted physical pitch.
    assertEquals((7 + target.degree) * .0235f, strikes().single { it !== miss }.getPose().translation.x, .0001f)
    clock.idleFor(Duration.ofMillis(500))
    assertEquals(0, visibleMarkers())
    assertTrue(strikes().isEmpty())
    click(R.id.btnStart)
    expect(R.string.guide_ready)

    click(R.id.modeBoth)
    click(R.id.btnStart)
    val both = activity.studioGuideCue() as GuideCue.Note
    val lowNote = 48 + StudioKeys.semitoneOfWhite(both.degree)
    assertEquals(activity.getString(R.string.hand_both), activity.studioKeyboardPrompt()!!.hand)
    assertTrue(activity.studioKeyboardPrompt()!!.detail.isNotEmpty())
    label.performClick()
    press(lowNote)
    assertEquals(0, visibleMarkers())
    assertEquals(activity.getString(R.string.guide_other_hand), activity.studioKeyboardPrompt()!!.hand)
    press(lowNote)
    assertEquals(1, strikes().size)
    label.performClick()
    assertFalse(markers.any { it.isEnabled() && kotlin.math.abs(it.getPose().translation.x - both.degree * .0235f) < .0001f })
    press(lowNote + 12)
    assertEquals(2, strikes().size)
    assertEquals(0, visibleMarkers())
    click(R.id.btnStart)
    assertTrue(strikes().isEmpty())

    click(R.id.modeRuns)
    click(R.id.btnStart)
    val run = activity.studioGuideCue() as GuideCue.Note
    val start = (28..42).first { it % 7 == run.degree && it + run.roomForRun in 28..42 }
    val dir = run.roomForRun / 4
    press(StudioKeys.semitoneOfWhite(start))
    val nextWhite = start + dir
    // Right letter in the wrong octave. The run should restart and its miss effect uses that octave.
    val other = if (nextWhite + 7 <= 42) nextWhite + 7 else nextWhite - 7
    press(StudioKeys.semitoneOfWhite(other))
    assertEquals(run, activity.studioGuideCue())
    assertTrue(strikes().any { kotlin.math.abs(it.getPose().translation.x - (other - 28) * .0235f) < .0001f })
    // First a miss at the second key, then play that same physical key correctly within the burst.
    press(StudioKeys.semitoneOfWhite(nextWhite))
    val missX = (nextWhite - 28) * .0235f
    val oldMiss = strikes().single { kotlin.math.abs(it.getPose().translation.x - missX) < .0001f }
    for ((step, offset) in listOf(0, 1, 2, 3, 4, 3, 2, 1, 0).withIndex()) {
      val white = start + offset * dir
      checkPrompt(letters[white % 7].toString())
      assertTrue(activity.studioKeyboardPrompt()!!.detail.startsWith((offset + 1).toString()))
      assertEquals(0, visibleMarkers())
      label.performClick()
      if (activity.studioGuideCue() is GuideCue.Single) {
        val marker = markers.single { it.isEnabled() }
        assertEquals((white - 28) * .0235f, marker.getPose().translation.x, .0001f)
      }
      press(StudioKeys.semitoneOfWhite(white))
      if (step == 1) {
        assertFalse(oldMiss.isEnabled())
        assertEquals(1, strikes().count { kotlin.math.abs(it.getPose().translation.x - missX) < .0001f })
      }
    }
    assertEquals(GuideCue.Clear, activity.studioGuideCue())
    assertEquals(0, visibleMarkers())
    click(R.id.btnSkip)
    // Set a specific musical prompt so this edge case does not depend on the random note picker.
    setField(activity, "curRight", true)
    setField(activity, "curNote", "C")
    guide.updateCue()
    press(72)
    assertTrue(label.contentDescription.toString().contains(activity.getString(R.string.guide_octave_lower)))
    assertEquals(GuideCue.Note(0, 4, -1), activity.studioGuideCue())
    press(60)
    checkPrompt("D")
    assertEquals(GuideCue.Single(36), activity.studioGuideCue())
    click(R.id.btnStart)
    click(R.id.studioGuide)
    assertNull(panel.parent)
    assertTrue(markers.none { it.parent != null })
    assertTrue(strikes().isEmpty())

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
