package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.TextView
import androidx.xr.arcore.HandJointType
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.Vector3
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
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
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
    val session = runBlocking { (Session.create(activity as Context) as SessionCreateSuccess).session }
    val guide = getField<RealPianoGuide>(getField<SpatialStudio>(activity, "studio"), "guide")
    // The steps are on a card too, which waits out of sight until there is a finger to put it beside.
    val label = getField<KeyboardPromptView>(guide, "cardView")
    val panel = getField<PanelEntity>(guide, "card")
    fun says(id: Int) = assertTrue(label.contentDescription.toString(), label.contentDescription.toString().contains(activity.getString(id)))
    says(R.string.guide_card_first)
    assertFalse(panel.isEnabled())
    // While lining up a tap on the card would do nothing, so it does not offer one.
    assertFalse(label.isClickable)
    hold(50, 0f)
    says(R.string.guide_card_not_c)
    hold(48, 0f)
    expect(R.string.guide_second)
    says(R.string.guide_card_second)
    // The first C is marked at once, and the card has joined the finger past the key.
    val firstMarker = getField<List<GltfModelEntity>>(guide, "markers").single()
    assertTrue(firstMarker.isEnabled())
    assertEquals(Vector3(0f, .818f, -.5f), firstMarker.getPose().translation)
    assertTrue(panel.isEnabled())
    assertEquals(-.575f, panel.getPose().translation.z, .0001f)
    hold(84, .4935f)
    expect(R.string.guide_too_wide)
    says(R.string.guide_card_too_wide)
    hold(72, .329f)
    expect(R.string.guide_ready)
    says(R.string.guide_card_ready)

    val markers = getField<List<GltfModelEntity>>(guide, "markers").toList()
    assertSame(firstMarker, markers[0])
    val labelPose = panel.getPose()
    fun visibleMarkers() = markers.count { it.isEnabled() }
    fun effects() = session.scene.activitySpace.children.filterIsInstance<GltfModelEntity>()
      .filter { it !in markers && it.isEnabled() }
    // The fingertips that lined the guide up were .8 m high: a light lies just above that, a symbol stands well clear.
    fun strikes() = effects().filter { it.getPose().translation.y > .82f }
    fun lights() = effects().filter { it.getPose().translation.y < .82f }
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
    // Between rounds the card is the way in: it stays up and a tap on it starts a round.
    assertTrue(panel.isEnabled())
    assertTrue(label.offersStart)
    assertEquals(.329f / 2, labelPose.translation.x, .0001f)
    assertEquals(2, visibleMarkers())
    press(60)
    assertEquals(1, visibleMarkers())
    clock.idleFor(Duration.ofMillis(700))
    assertEquals(2, visibleMarkers())

    // The alignment outlives a visit to the virtual piano, with everything out of sight meanwhile.
    click(R.id.studioInstrument)
    assertFalse(panel.isEnabled())
    assertEquals(0, visibleMarkers())
    press(60)
    assertEquals(0, visibleMarkers())
    click(R.id.studioInstrument)
    expect(R.string.guide_ready)
    assertTrue(panel.isEnabled())
    assertEquals(labelPose, panel.getPose())
    assertEquals(2, visibleMarkers())
    assertEquals(activity.getString(R.string.guide_hide), activity.findViewById<Button>(R.id.studioGuide).text.toString())
    // The studio rewrites its own status line now and then. While the guide is in use, its instruction goes back on top.
    status.text = activity.getString(R.string.studio_status_real)
    guide.show(true)
    expect(R.string.guide_ready)

    label.performClick()
    clock.idle()
    assertTrue(activity.studioRoundRunning())
    assertFalse(label.offersStart)
    val target = activity.studioGuideCue() as GuideCue.Note
    val letters = "CDEFGAB"
    checkPrompt(letters[target.degree].toString())
    assertEquals(0, visibleMarkers())
    expect(R.string.guide_active)
    press(97) // Further past the lined-up Cs than they are apart: the line cannot be trusted there, so nothing is marked.
    assertTrue(effects().isEmpty())
    // A wrong key above the higher C is marked where it was played, never folded onto another octave.
    press(85)
    assertEquals(.0235f * 21.5f, strikes().single().getPose().translation.x, .0001f)
    assertEquals(.0235f * 21.5f, lights().single().getPose().translation.x, .0001f)
    clock.idleFor(Duration.ofMillis(600))
    assertTrue(effects().isEmpty())
    press(61) // A black key is still a retry and sits behind and between the two white keys.
    val miss = strikes().single()
    assertEquals(.0235f * 7.5f, miss.getPose().translation.x, .0001f)
    assertTrue(miss.getPose().translation.z < -.5f)
    // The key itself lights up in the same moment, lying level on the line the keyboard was measured along.
    val lit = lights().single()
    assertEquals(.0235f * 7.5f, lit.getPose().translation.x, .0001f)
    assertEquals(.805f, lit.getPose().translation.y, .0001f)
    assertEquals(-.5f, lit.getPose().translation.z, .0001f)
    assertEquals(1f, (lit.getPose().rotation * Vector3.Up).y, .0001f)
    assertEquals(1f, lit.getScale(), .001f)
    // How it blinks is PianoStrikeEffectsTest's to check: here the card's own shake moves this test's clock along.
    clock.idleFor(Duration.ofMillis(600))
    assertTrue(effects().isEmpty())
    assertNull(getField<String?>(label, "last"))
    press(60 + StudioKeys.semitoneOfWhite((target.degree + 1) % 7))
    assertEquals(miss, strikes().single())
    assertEquals(1, lights().size)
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
    // The right key is lit as well as the wrong one beside it, each in its own colour.
    assertEquals(2, lights().size)
    assertTrue(lights().any { kotlin.math.abs(it.getPose().translation.x - (7 + target.degree) * .0235f) < .0001f })
    // The card keeps the time of the right answer in its corner, and counts it towards the round.
    assertTrue(getField<String?>(label, "last")!!.endsWith(" s"))
    assertEquals(1, getField<Int>(label, "done"))
    assertEquals(activity.studioRoundLength(), getField<Int>(label, "of"))
    clock.idleFor(Duration.ofMillis(750))
    assertEquals(0, visibleMarkers())
    assertTrue(strikes().isEmpty())
    click(R.id.btnStart)
    expect(R.string.guide_ready)
    assertTrue(label.offersStart)
    says(R.string.guide_card_ready)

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
    // The top C leaves no room for a run upwards. Out of sight, the guide has no say in where a run may start.
    assertTrue(guide.runNeedsRoom(42, 1))
    guide.show(false)
    assertFalse(guide.runNeedsRoom(42, 1))
    guide.show(true)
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

  @Test fun theRightNoteWithTheOtherHandIsSeenAThirdOfASecondLaterAndToldAtTheKeyOnTheCardAndAloud() {
    shadowOf(RuntimeEnvironment.getApplication().packageManager)
      .setSystemFeature("android.software.xr.api.spatial", true)
    // Animations take their frames from the test's clock here, so a wait is as long as it says:
    // what happens a third of a second after a note is the whole point of this test.
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    val controller = Robolectric.buildActivity(MidiActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val hands = getField<HandTracker>(activity, "hands")

    /** One hand: its index fingertip at [index], the other fingers a key apart from it, the index [drop] metres down. */
    fun hand(right: Boolean, index: Float, drop: Float = 0f): FloatArray {
      val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
      for (finger in 0..4) {
        val i = HandTracker.TIPS[finger] * 3
        joints[i] = index + (finger - 1) * .0235f * (if (right) 1 else -1)
        joints[i + 1] = .8f - (if (finger == 1) drop else 0f)
        joints[i + 2] = -.5f
      }
      return joints
    }
    // Line the guide up on two Cs, two octaves apart, with the right index finger.
    click(R.id.studioSpace)
    click(R.id.studioInstrument)
    midi.onDevicesChanged(listOf("Test piano"))
    click(R.id.studioGuide)
    assertNull(hands.keyLine)
    for ((note, x) in listOf(48 to 0f, 72 to .329f)) {
      midi.onNoteOn(note, 90, "Test piano")
      hands.handListener!!.onHand(true, true, hand(true, x))
      clock.idleFor(Duration.ofMillis(500))
    }
    assertEquals(activity.getString(R.string.guide_ready), activity.findViewById<TextView>(R.id.studioStatus).text.toString())
    // From now on the tracker knows where each key lies, in the space it follows the hands in.
    val line = hands.keyLine!!
    assertEquals(0f, line.keysFrom(48, 0f, -.5f), .001f)
    assertEquals(-14f, line.keysFrom(72, 0f, -.5f), .001f)

    val session = runBlocking { (Session.create(activity as Context) as SessionCreateSuccess).session }
    val guide = getField<RealPianoGuide>(getField<SpatialStudio>(activity, "studio"), "guide")
    val label = getField<KeyboardPromptView>(guide, "cardView")
    val markers = getField<List<GltfModelEntity>>(guide, "markers").toList()
    fun effects() = session.scene.activitySpace.children.filterIsInstance<GltfModelEntity>().filter { it !in markers && it.isEnabled() }
    fun strikes() = effects().filter { it.getPose().translation.y > .82f }
    fun lights() = effects().filter { it.getPose().translation.y < .82f }

    // The finger check is on, and the device has a voice.
    setField(hands, "job", kotlinx.coroutines.Job())
    callInstanceMethod<Unit>(activity, "ensureTts")
    activity.onInit(TextToSpeech.SUCCESS)
    val voice = shadowOf(getField<TextToSpeech>(activity, "tts"))
    val said = activity.findViewById<TextView>(R.id.tvFingerCheck)

    /** Plays the higher C with the right index finger, the left hand resting two octaves below, and waits for the hand to be judged. */
    fun playHighCWithTheRightHand(askedRight: Boolean) {
      setField(activity, "curRight", askedRight)
      setField(activity, "curNote", "C")
      guide.updateCue()
      fun frame(drop: Float) {
        hands.acceptFrame(false, true, hand(false, 0f))
        hands.acceptFrame(true, true, hand(true, .329f, drop))
        clock.idleFor(Duration.ofMillis(22))
      }
      repeat(5) { frame(0f) }
      midi.onNoteOn(72, 90, "Test piano")
      // The finger is seen going down a little after the keyboard reports the note.
      for (step in 0..16) frame(.012f * ((step * 22 - 40) / 100f).coerceIn(0f, 1f))
    }

    label.performClick()
    clock.idle()
    assertTrue(activity.studioRoundRunning())
    playHighCWithTheRightHand(askedRight = false)
    assertEquals(activity.getString(R.string.finger_check_wrong_hand, activity.getString(R.string.hand_right_word), 2), said.text.toString())
    // At the key: one light and at least the hand above it, where the green and the check were a moment ago.
    val amber = lights().single()
    assertEquals(.329f, amber.getPose().translation.x, .0001f)
    assertTrue(strikes().any { kotlin.math.abs(it.getPose().translation.x - .329f) < .0001f })
    // On the card, along the bottom, without disturbing the prompt; and aloud.
    assertEquals(activity.getString(R.string.guide_card_wrong_hand), label.cautionShown)
    assertEquals(activity.getString(R.string.voice_wrong_hand), voice.lastSpokenText)
    assertEquals(1, getField<Int>(activity, "roundWrongHand"))
    // The answer stands as it was scored: right.
    assertEquals(1, activity.studioRoundDone())
    clock.idleFor(Duration.ofMillis(KeyboardPromptView.CAUTION_MS + 400))
    assertNull(label.cautionShown)
    assertTrue(lights().isEmpty())

    // The same key with the hand that was asked for is simply right.
    playHighCWithTheRightHand(askedRight = true)
    assertEquals(2, activity.studioRoundDone())
    assertNull(label.cautionShown)
    assertEquals(1, getField<Int>(activity, "roundWrongHand"))
    assertFalse(said.text.toString(), said.text.toString().contains(activity.getString(R.string.hand_left_word)))
    assertEquals(activity.getString(R.string.voice_wrong_hand), voice.lastSpokenText)

    // Putting the guide away stops the hands being checked against keys that are no longer lined up.
    click(R.id.btnStart)
    click(R.id.studioGuide)
    assertNull(hands.keyLine)
    controller.pause().stop().destroy()
  }
}
