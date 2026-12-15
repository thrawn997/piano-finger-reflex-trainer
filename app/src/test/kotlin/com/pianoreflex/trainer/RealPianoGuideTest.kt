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
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RealPianoGuideTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

  private fun practice(activity: MainActivity) = getField<PracticeRound>(activity, "practice")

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
    expect(R.string.guide_third)
    says(R.string.guide_card_third)
    assertTrue(label.offersSkip)
    label.performClick()
    clock.idle()
    expect(R.string.guide_ready)
    says(R.string.guide_card_ready)

    val markers = getField<List<GltfModelEntity>>(guide, "markers").toList()
    assertSame(firstMarker, markers[0])
    val labelPose = panel.getPose()
    fun visibleMarkers() = markers.count { it.isEnabled() }
    fun effects() = session.scene.activitySpace.children.filterIsInstance<GltfModelEntity>()
      .filter { it !in markers && it.isEnabled() }
    // The fingertips that lined the guide up were .8 m high: a light lies just above that, a symbol stands well clear.
    fun strikes() = effects().filter { it.getPose().translation.y > .815f }
    fun lights() = effects().filter { it.getPose().translation.y < .815f }
    fun press(note: Int) { midi.onNoteOn(note, 90, "Test piano") }
    fun checkPrompt(note: String) {
      val cue = activity.studioHost().keyboardPrompt()!!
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
    assertTrue(activity.studioHost().roundRunning())
    assertFalse(label.offersStart)
    val target = activity.studioHost().guideCue() as GuideCue.Note
    val letters = "CDEFGAB"
    checkPrompt(letters[target.degree].toString())
    assertEquals(0, visibleMarkers())
    expect(R.string.guide_active)
    press(97) // Further past the lined-up Cs than they are apart: the line cannot be trusted there, so nothing is marked.
    assertTrue(effects().isEmpty())
    // A wrong key above the higher C is marked where it was played, never folded onto another octave.
    press(85)
    // A C sharp, which is not over the crack between C and D but a little nearer the C.
    assertEquals(.0235f * (21 + KeyShape.PIANO.tail(1)), strikes().single().getPose().translation.x, .0001f)
    assertEquals(.0235f * (21 + KeyShape.PIANO.tail(1)), lights().single().getPose().translation.x, .0001f)
    clock.idleFor(Duration.ofMillis(1100))
    assertTrue(effects().isEmpty())
    midi.onNoteOn(61, 90, "Test piano", android.os.SystemClock.elapsedRealtime() - 37) // A black key is still a retry and sits behind and between the two white keys.
    val miss = strikes().single()
    assertEquals(.0235f * (7 + KeyShape.PIANO.tail(1)), miss.getPose().translation.x, .0001f)
    assertEquals(.0235f * 7.403f, miss.getPose().translation.x, .0001f)
    assertTrue(miss.getPose().translation.z < -.5f)
    // The key itself lights up in the same moment, lying level on the line the keyboard was measured along.
    val lit = lights().single()
    assertEquals(.0235f * (7 + KeyShape.PIANO.tail(1)), lit.getPose().translation.x, .0001f)
    assertEquals(.805f, lit.getPose().translation.y, .0001f)
    assertEquals(-.5f, lit.getPose().translation.z, .0001f)
    assertEquals(1f, (lit.getPose().rotation * Vector3.Up).y, .0001f)
    assertEquals(1f, lit.getScale(), .001f)
    // How it blinks is PianoStrikeEffectsTest's to check: here the card's own shake moves this test's clock along.
    clock.idleFor(Duration.ofMillis(1100))
    assertTrue(effects().isEmpty())
    assertNull(getField<String?>(label, "last"))
    press(60 + StudioKeys.semitoneOfWhite((target.degree + 1) % 7))
    assertEquals(miss, strikes().single())
    assertEquals(1, lights().size)
    assertEquals(target, activity.studioHost().guideCue())
    assertEquals(0, visibleMarkers())
    assertTrue(label.isClickable)
    label.performClick()
    assertFalse(label.isClickable)
    assertTrue(visibleMarkers() in 2..3)
    press(60 + StudioKeys.semitoneOfWhite(target.degree))
    assertEquals(GuideCue.Clear, activity.studioHost().guideCue())
    assertEquals(0, visibleMarkers())
    assertEquals(2, strikes().size) // A different glyph from the miss, at the accepted physical pitch.
    assertEquals((7 + target.degree) * .0235f, strikes().single { it !== miss }.getPose().translation.x, .0001f)
    // The right key is lit as well as the wrong one beside it, each in its own colour.
    assertEquals(2, lights().size)
    assertTrue(lights().any { kotlin.math.abs(it.getPose().translation.x - (7 + target.degree) * .0235f) < .0001f })
    // The card keeps the time of the right answer in its corner, and counts it towards the round.
    assertTrue(getField<String?>(label, "last")!!.endsWith(" s"))
    assertEquals(1, getField<Int>(label, "done"))
    assertEquals(activity.studioHost().roundLength(), getField<Int>(label, "of"))
    clock.idleFor(Duration.ofMillis(1100))
    assertEquals(0, visibleMarkers())
    assertTrue(strikes().isEmpty())
    click(R.id.btnStart)
    val timing = Regex("""MIDI event to XR strike submitted: 4 notes, mean (\d+) ms, max (\d+) ms""")
      .find(DiagLog.shared().text()) ?: error("Missing timings for the four strikes within reach of the guide")
    assertTrue(timing.groupValues[2].toLong() >= 37)

    expect(R.string.guide_ready)
    assertTrue(label.offersStart)
    says(R.string.guide_card_ready)

    click(R.id.modeBoth)
    click(R.id.btnStart)
    val both = activity.studioHost().guideCue() as GuideCue.Note
    val lowNote = 48 + StudioKeys.semitoneOfWhite(both.degree)
    assertEquals(activity.getString(R.string.hand_both), activity.studioHost().keyboardPrompt()!!.hand)
    assertTrue(activity.studioHost().keyboardPrompt()!!.detail.isNotEmpty())
    label.performClick()
    press(lowNote)
    assertEquals(0, visibleMarkers())
    assertEquals(activity.getString(R.string.guide_other_hand), activity.studioHost().keyboardPrompt()!!.hand)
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
    val run = activity.studioHost().guideCue() as GuideCue.Note
    val start = (28..42).first { it % 7 == run.degree && it + run.roomForRun in 28..42 }
    val dir = run.roomForRun / 4
    press(StudioKeys.semitoneOfWhite(start))
    val nextWhite = start + dir
    // Right letter in the wrong octave. The run should restart and its miss effect uses that octave.
    val other = if (nextWhite + 7 <= 42) nextWhite + 7 else nextWhite - 7
    press(StudioKeys.semitoneOfWhite(other))
    assertEquals(run, activity.studioHost().guideCue())
    assertTrue(strikes().any { kotlin.math.abs(it.getPose().translation.x - (other - 28) * .0235f) < .0001f })
    // First a miss at the second key, then play that same physical key correctly within the burst.
    press(StudioKeys.semitoneOfWhite(nextWhite))
    val missX = (nextWhite - 28) * .0235f
    val oldMiss = strikes().single { kotlin.math.abs(it.getPose().translation.x - missX) < .0001f }
    for ((step, offset) in listOf(0, 1, 2, 3, 4, 3, 2, 1, 0).withIndex()) {
      val white = start + offset * dir
      checkPrompt(letters[white % 7].toString())
      assertTrue(activity.studioHost().keyboardPrompt()!!.detail.startsWith((offset + 1).toString()))
      assertEquals(0, visibleMarkers())
      label.performClick()
      if (activity.studioHost().guideCue() is GuideCue.Single) {
        val marker = markers.single { it.isEnabled() }
        assertEquals((white - 28) * .0235f, marker.getPose().translation.x, .0001f)
      }
      press(StudioKeys.semitoneOfWhite(white))
      if (step == 1) {
        assertFalse(oldMiss.isEnabled())
        assertEquals(1, strikes().count { kotlin.math.abs(it.getPose().translation.x - missX) < .0001f })
      }
    }
    assertEquals(GuideCue.Clear, activity.studioHost().guideCue())
    assertEquals(0, visibleMarkers())
    click(R.id.btnSkip)
    // Set a specific musical prompt so this edge case does not depend on the random note picker.
    practice(activity).curRight = true
    practice(activity).curNote = "C"
    guide.updateCue()
    press(72)
    assertTrue(label.contentDescription.toString().contains(activity.getString(R.string.guide_octave_lower)))
    assertEquals(GuideCue.Note(0, 4, -1), activity.studioHost().guideCue())
    // The top C leaves no room for a run upwards. Out of sight, the guide has no say in where a run may start.
    assertTrue(guide.runNeedsRoom(42, 1))
    guide.show(false)
    assertFalse(guide.runNeedsRoom(42, 1))
    guide.show(true)
    press(60)
    checkPrompt("D")
    assertEquals(GuideCue.Single(36), activity.studioHost().guideCue())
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

  @Test fun theRightNoteWithTheOtherHandIsTurnedDownAThirdOfASecondLaterAndAskedForAgain() {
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
    getField<KeyboardPromptView>(getField<RealPianoGuide>(getField<SpatialStudio>(activity, "studio"), "guide"), "cardView").performClick()
    clock.idle()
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
    fun strikes() = effects().filter { it.getPose().translation.y > .815f }
    fun lights() = effects().filter { it.getPose().translation.y < .815f }

    // The finger check is on, and the device has a voice.
    setField(hands, "job", kotlinx.coroutines.Job())
    callInstanceMethod<Unit>(activity, "ensureTts")
    activity.onInit(TextToSpeech.SUCCESS)
    val voice = shadowOf(getField<TextToSpeech>(activity, "tts"))
    val said = activity.findViewById<TextView>(R.id.tvFingerCheck)

    /** Plays the higher C with the right index finger, the left hand resting two octaves below, and waits for the hand to be judged. */
    fun playHighCWithTheRightHand(askedRight: Boolean) {
      practice(activity).curRight = askedRight
      practice(activity).curNote = "C"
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
    assertTrue(activity.studioHost().roundRunning())
    playHighCWithTheRightHand(askedRight = false)
    assertEquals(activity.getString(R.string.finger_check_wrong_hand, activity.getString(R.string.hand_right_word), 2), said.text.toString())
    // At the key: one light and at least the hand above it, where the green and the check were a moment ago.
    val amber = lights().single()
    assertEquals(.329f, amber.getPose().translation.x, .0001f)
    assertTrue(strikes().any { kotlin.math.abs(it.getPose().translation.x - .329f) < .0001f })
    // The right key was answered at once with the quiet tick. The flourish was never given, so there was none to take back.
    fun shown(kind: Strike) = getField<List<Any>>(getField<Any>(guide, "effects"), "glyphs")
      .count { getField<Strike>(it, "kind") == kind && getField<GltfModelEntity>(it, "entity").isEnabled() }
    assertEquals(0, shown(Strike.RIGHT))
    // On the card, along the bottom, without disturbing the prompt; and aloud.
    assertEquals(activity.getString(R.string.guide_card_wrong_hand_again), label.cautionShown)
    assertEquals(activity.getString(R.string.voice_wrong_hand), voice.lastSpokenText)
    // The right key, not played as asked: it counts as wrong, as a wrong key does, and like one it
    // leaves the same prompt up to be played again.
    assertEquals(0, activity.studioHost().roundDone())
    assertEquals(1, getField<Int>(getField<Any>(activity, "round"), "misses"))
    assertEquals(1, getField<Int>(getField<Any>(activity, "round"), "againHand"))
    assertEquals(0, getField<Int>(getField<Any>(activity, "round"), "wrongHand"))
    fun stillAskingForCWithTheLeftHand() {
      assertFalse(practice(activity).awaiting)
      assertEquals("C", practice(activity).curNote)
      assertFalse(practice(activity).curRight)
      assertEquals("C", activity.studioHost().keyboardPrompt()!!.note)
      assertEquals(KeyboardPrompt.LEFT, activity.studioHost().keyboardPrompt()!!.side)
    }
    stillAskingForCWithTheLeftHand()
    assertEquals(activity.getString(R.string.feedback_again_hand, "C", activity.getString(R.string.hand_left_word)),
      activity.findViewById<TextView>(R.id.tvFeedback).text.toString())
    assertFalse(getField<List<TrainerAudioStore.Rep>>(activity, "history").last().correct)
    // However long the player takes over it.
    clock.idleFor(Duration.ofMillis(KeyboardPromptView.CAUTION_MS + 400))
    assertNull(label.cautionShown)
    assertTrue(lights().isEmpty())
    stillAskingForCWithTheLeftHand()

    // The same key with the hand that was asked for is right, and the round moves on.
    playHighCWithTheRightHand(askedRight = true)
    assertEquals(1, activity.studioHost().roundDone())
    // Played as asked: the flourish, once the glasses had said so.
    assertEquals(1, shown(Strike.RIGHT))
    assertEquals(1, getField<Int>(getField<Any>(activity, "round"), "misses"))
    assertTrue(getField<List<TrainerAudioStore.Rep>>(activity, "history").last().correct)
    assertNull(label.cautionShown)
    assertEquals(1, getField<Int>(getField<Any>(activity, "round"), "againHand"))
    assertFalse(said.text.toString(), said.text.toString().contains(activity.getString(R.string.hand_left_word)))
    assertEquals(activity.getString(R.string.voice_wrong_hand), voice.lastSpokenText)
    // No later than it used to: 460 ms after the key, the next prompt is up.
    clock.idleFor(Duration.ofMillis(90))
    assertFalse(practice(activity).awaiting)

    // Switched off in Settings, beside the finger check, the wrong hand is told and the answer stands as it was scored: right.
    val group = activity.findViewById<android.widget.LinearLayout>(R.id.groupHands)
    val row = (0 until group.childCount).map { group.getChildAt(it) }
      .single { it.findViewById<TextView>(R.id.rowTitle)?.text?.toString() == activity.getString(R.string.pref_repeat_as_asked) }
    assertTrue(row.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.rowSwitch).isChecked)
    row.performClick()
    assertFalse(getField<Boolean>(activity, "repeatAsAsked"))
    assertFalse(getField<android.content.SharedPreferences>(activity, "prefs").getBoolean("repeatAsAsked", true))
    clock.idleFor(Duration.ofMillis(1500))
    playHighCWithTheRightHand(askedRight = false)
    assertEquals(2, activity.studioHost().roundDone())
    assertEquals(1, getField<Int>(getField<Any>(activity, "round"), "misses"))
    assertEquals(activity.getString(R.string.guide_card_wrong_hand), label.cautionShown)
    assertEquals(1, getField<Int>(getField<Any>(activity, "round"), "wrongHand"))
    assertEquals(1, getField<Int>(getField<Any>(activity, "round"), "againHand"))
    row.performClick()
    assertTrue(getField<Boolean>(activity, "repeatAsAsked"))
    assertTrue(getField<android.content.SharedPreferences>(activity, "prefs").getBoolean("repeatAsAsked", false))

    // Putting the guide away stops the hands being checked against keys that are no longer lined up.
    click(R.id.btnStart)
    click(R.id.studioGuide)
    assertNull(hands.keyLine)
    controller.pause().stop().destroy()
  }

  /** The studio's real piano with a keyboard connected and the hands being followed, and nothing lined up. */
  private inner class Played {
    val controller = Robolectric.buildActivity(MidiActivity::class.java).setup()
    val activity: MidiActivity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val hands = getField<HandTracker>(activity, "hands")
    val status: TextView = activity.findViewById(R.id.studioStatus)
    val button: Button = activity.findViewById(R.id.studioGuide)
    lateinit var session: Session
    lateinit var guide: RealPianoGuide

    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    fun expect(id: Int) = assertEquals(activity.getString(id), status.text.toString())

    fun open() {
      click(R.id.studioSpace)
      click(R.id.studioInstrument)
      midi.onDevicesChanged(listOf("Test piano"))
      setField(hands, "job", kotlinx.coroutines.Job())
      session = runBlocking { (Session.create(activity as Context) as SessionCreateSuccess).session }
      guide = getField(getField<SpatialStudio>(activity, "studio"), "guide")
    }

    /** Where a white key is on this piano: C below middle C at nought, each key 23.5 mm on, [moved] metres along. */
    var moved = 0f
    fun keyX(midi: Int) = (StudioKeys.whiteIndex(midi) - 28) * .0235f + moved

    /**
     * One hand: its index fingertip at [index], the other fingers a key apart from it, and one
     * [finger] (1 to 5) [drop] metres down, with another, [also], if two go down together.
     */
    fun hand(right: Boolean, index: Float, drop: Float = 0f, finger: Int = 2, also: Int = 0): FloatArray {
      val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
      for (tip in 0..4) {
        val i = HandTracker.TIPS[tip] * 3
        joints[i] = index + (tip - 1) * .0235f * (if (right) 1 else -1)
        joints[i + 1] = .8f - (if (tip == finger - 1 || tip == also - 1) drop else 0f)
        joints[i + 2] = -.5f
      }
      return joints
    }

    /**
     * Plays one note with one finger, the index unless told, the other hand resting an octave and a
     * half away, and waits for it to be looked at. [also] is a second finger going down with it;
     * [chord] a second note arriving in the same instant; [sound] what stands in for the keyboard.
     */
    fun play(note: Int, right: Boolean = true, finger: Int = 2, also: Int = 0, chord: Int = 0,
        sound: () -> Unit = { midi.onNoteOn(note, 90, "Test piano") }) {
      // The hand sits so that the finger that plays is the one on the key.
      val index = keyX(note) - (finger - 2) * .0235f * (if (right) 1 else -1)
      fun frame(drop: Float) {
        hands.acceptFrame(!right, true, hand(!right, keyX(note) + (if (right) -.26f else .26f)))
        hands.acceptFrame(right, true, hand(right, index, drop, finger, also))
        clock.idleFor(Duration.ofMillis(22))
      }
      repeat(5) { frame(0f) }
      sound()
      if (chord != 0) midi.onNoteOn(chord, 90, "Test piano")
      // The finger is seen going down a little after the keyboard reports the note.
      for (step in 0..16) frame(.012f * ((step * 22 - 40) / 100f).coerceIn(0f, 1f))
    }

    /**
     * The left hand's ring finger plays a note, hardly moving against its neighbours, while the little
     * finger, held 35 mm in front of the keys and below them, swings down 15 mm.
     */
    fun swing(note: Int) {
      fun frame(drop: Float) {
        hands.acceptFrame(true, true, hand(true, keyX(note) + .26f))
        val joints = hand(false, keyX(note) + 2 * .0235f, drop * .2f, finger = 4)
        val little = HandTracker.TIPS[4] * 3
        joints[little + 1] = .785f - drop
        joints[little + 2] = -.465f
        hands.acceptFrame(false, true, joints)
        clock.idleFor(Duration.ofMillis(22))
      }
      repeat(5) { frame(0f) }
      midi.onNoteOn(note, 90, "Test piano")
      for (step in 0..16) frame(.015f * ((step * 22 - 40) / 100f).coerceIn(0f, 1f))
    }

    /** The same, given straight to the finger check as a press of a round would be, for what the check makes of it. */
    fun judged(note: Int, right: Boolean = true, finger: Int = 2): FingerJudge.Verdict? {
      var verdict: FingerJudge.Verdict? = null
      play(note, right, finger) { hands.press("finger", if (right) "R" else "L", finger, "C", note, true) { verdict = it } }
      return verdict
    }

    val markers get() = getField<List<GltfModelEntity>>(guide, "markers").toList()
    val card get() = getField<PanelEntity?>(guide, "card")
    val label get() = getField<KeyboardPromptView?>(guide, "cardView")
    fun effects() = session.scene.activitySpace.children.filterIsInstance<GltfModelEntity>().filter { it !in markers && it.isEnabled() }
    fun lights() = effects().filter { it.getPose().translation.y < .815f }
  }

  private fun onGlasses() {
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    // Animations take their frames from the test's clock, so a wait is as long as it says.
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  @Test fun triadsUseTheAlignedOctaveAndLightAllThreeKeysBeforeReturningToPractice() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(48, 52, 55, 59, 62)) {
        play(note, right = note == 62)
        midi.onNoteOff(note, "Test piano", android.os.SystemClock.elapsedRealtime())
      }
      assertNotNull(guide.songSpan())
      click(R.id.studioTriads)
      val round = getField<TriadRound>(guide, "triads")
      assertEquals(3, markers.count { it.isEnabled() })
      assertTrue(label!!.contentDescription.toString().contains(round.chord.spelling))
      val chord = round.chord
      clock.idleFor(Duration.ofMillis(300))
      val now = android.os.SystemClock.elapsedRealtime()
      for (key in chord.keys) midi.onNoteOn(key, 80, "Test piano", now)
      for (key in chord.keys) midi.onNoteOff(key, "Test piano", now + 60)
      assertEquals(3, lights().size)
      assertTrue(label!!.contentDescription.toString().contains("Together"))
      clock.idleFor(Duration.ofMillis(800))
      assertEquals(1, round.done)
      assertEquals(3, markers.count { it.isEnabled() })
      assertNotEquals(chord, round.chord)
      click(R.id.studioTriads)
      assertTrue(label!!.offersStart)
      assertEquals(2, markers.count { it.isEnabled() })
      click(R.id.studioTriads)
      midi.onDevicesChanged(emptyList())
      assertNull(getField<TriadRound?>(guide, "triads"))
      controller.pause().stop().destroy()
    }
  }

  @Test fun theGuideLinesItselfUpFromAFewNotesAndIsThereForTheRound() {
    onGlasses()
    with(Played()) {
      open()
      expect(R.string.studio_status_real)
      assertEquals(activity.getString(R.string.guide_align), button.text.toString())
      // Four notes are not enough to go by.
      for (note in listOf(48, 52, 55, 59)) play(note, right = false)
      assertNull(hands.learner.line)
      assertNull(card)
      // The fifth is. The guide appears on the keys by itself, with nothing held and no button pressed.
      play(62)
      val found = hands.learner.line!!
      assertEquals(.0235f, found.pitch, .0002f)
      expect(R.string.guide_found)
      assertEquals(activity.getString(R.string.guide_hide), button.text.toString())
      assertTrue(card!!.isEnabled())
      assertTrue(label!!.offersStart)
      // The keys played so far are C to D an octave up: the guide is drawn on the one octave it can be sure of,
      // an amber tip above each of its Cs, and the card floats above the middle of the playing.
      assertEquals(listOf(keyX(48), keyX(60)), markers.filter { it.isEnabled() }.map { it.getPose().translation.x }.sorted().map { Math.round(it * 10000f) / 10000f })
      assertEquals(keyX(55), card!!.getPose().translation.x, .0005f)
      // The hands are checked against what was found; nothing was lined up by hand.
      assertNull(hands.keyLine)

      // More of the keyboard is played, and the guide grows to the two octaves it is drawn for. The card stays where it is.
      val cardAt = card!!.getPose()
      for (note in listOf(65, 69, 72)) play(note)
      // (A key played between rounds is pointed out for a moment; then the two Cs are marked again.)
      clock.idleFor(Duration.ofMillis(1100))
      assertEquals(listOf(keyX(48), keyX(72)), markers.filter { it.isEnabled() }.map { it.getPose().translation.x }.sorted().map { Math.round(it * 10000f) / 10000f })
      assertEquals(cardAt, card!!.getPose())

      // A round, started from the card. The right key with the hand that was not asked for is told
      // at the key, by what the playing found.
      activity.onInit(TextToSpeech.ERROR)
      label!!.performClick()
      clock.idle()
      assertTrue(activity.studioHost().roundRunning())
      practice(activity).curRight = false
      practice(activity).curNote = "E"
      guide.updateCue()
      play(64)
      assertEquals(0, activity.studioHost().roundDone())
      assertEquals(activity.getString(R.string.guide_card_wrong_hand_again), label!!.cautionShown)
      assertEquals(keyX(64), lights().single().getPose().translation.x, .0005f)
      assertEquals(1, getField<Int>(getField<Any>(activity, "round"), "againHand"))
      controller.pause().stop().destroy()
    }
  }

  @Test fun aGuideDrawnWhereTheKeysWereLastTimeIsAHeadStartThatGivesWayToThePlaying() {
    onGlasses()
    with(Played()) {
      open()
      // The device knows the room again, and has the two Cs a centimetre and a half from where they are: as near as it can tell.
      val off = .015f
      assertTrue(guide.remembered(GuidePoint(48, Vector3(keyX(48) + off, .8f, -.5f)), GuidePoint(72, Vector3(keyX(72) + off, .8f, -.5f))))
      expect(R.string.guide_remembered)
      assertTrue(card!!.isEnabled())
      assertEquals(activity.getString(R.string.guide_hide), button.text.toString())
      fun tips() = markers.filter { it.isEnabled() }.map { it.getPose().translation.x }.sorted().map { Math.round(it * 10000f) / 10000f }
      assertEquals(listOf(keyX(48) + off, keyX(72) + off).map { Math.round(it * 10000f) / 10000f }, tips())
      // The hands are not checked against keys that are only about there, and a guide that is there is not drawn over.
      assertNull(hands.keyLine)
      assertFalse(guide.remembered(GuidePoint(48, Vector3(0f, .8f, -.5f)), GuidePoint(60, Vector3(.1645f, .8f, -.5f))))
      // Four notes are not enough for the playing to say where the keys are: the guide stays where it was drawn.
      for (note in listOf(48, 52, 55, 59)) play(note, right = false)
      assertNull(hands.learner.line)
      assertTrue(getField<Boolean>(guide, "recalled"))
      // The fifth is, but five fingertips do not put the keys nearer than the device's memory of them did: it stays.
      play(62)
      assertNotNull(hands.learner.line)
      clock.idleFor(Duration.ofMillis(700))
      assertEquals(listOf(keyX(48) + off, keyX(72) + off).map { Math.round(it * 10000f) / 10000f }, tips())
      // A dozen that agree do. The same two Cs are on the keys, without a word: they were nearly there.
      val said = status.text.toString()
      for (note in listOf(64, 65, 67, 69, 71, 72, 60, 57, 53, 50)) play(note, right = note >= 60)
      assertTrue(hands.learner.line!!.count >= RealPianoGuide.SURE_MARKS)
      clock.idleFor(Duration.ofMillis(700))
      assertEquals(listOf(keyX(48), keyX(72)).map { Math.round(it * 1000f) / 1000f }, tips().map { Math.round(it * 1000f) / 1000f })
      assertEquals(said, status.text.toString())
      assertTrue(card!!.isEnabled())
      // Where they are now is what is kept for next time, and what a song is laid out on.
      val span = guide.songSpan()!!
      assertEquals(48 to 72, span.ends.first.midi to span.ends.second.midi)
      assertEquals(keyX(48), span.ends.first.tip.x, .001f)
      controller.pause().stop().destroy()
    }
  }

  @Test fun inASongARecalledGuideSettlesOntoTheKeysWithoutAppearingAndNotOnAFewFingertipsOrByAWholeKey() {
    onGlasses()
    with(Played()) {
      open()
      val off = -.012f
      assertTrue(guide.remembered(GuidePoint(48, Vector3(keyX(48) + off, .8f, -.5f)), GuidePoint(72, Vector3(keyX(72) + off, .8f, -.5f))))
      val before = guide.songSpan()!!
      // Songs are open: the guide is out of sight, and what the playing finds is not shown or said.
      guide.show(false)
      setField(hands, "onKeysChanged", null)
      for (note in listOf(48, 52, 55, 59, 62, 64, 65, 67)) play(note, right = note >= 60)
      // Eight fingertips: not yet.
      assertFalse(guide.keysSettled())
      assertSame(before, guide.songSpan())
      for (note in listOf(69, 71, 72, 60, 57, 53)) play(note, right = note >= 60)
      assertTrue(guide.keysSettled())
      val after = guide.songSpan()!!
      assertEquals(keyX(48), after.ends.first.tip.x, .001f)
      assertEquals(keyX(72), after.ends.second.tip.x, .001f)
      assertEquals(before.first to before.last, after.first to after.last)
      // Where it should be, it is left alone.
      assertFalse(guide.keysSettled())
      // The keys seen a key and a half away are not a matter of settling: that waits to be said outside the song.
      setField(guide, "span", KeyboardSpan.measure(GuidePoint(48, Vector3(keyX(48) + .036f, .8f, -.5f)), GuidePoint(72, Vector3(keyX(72) + .036f, .8f, -.5f))))
      assertFalse(guide.keysSettled())
      // Nor are fingertips believed that would make the keys a twentieth larger than they were measured.
      setField(guide, "span", KeyboardSpan.measure(GuidePoint(48, Vector3(keyX(48) + .010f, .8f, -.5f)), GuidePoint(72, Vector3(keyX(72) - .010f, .8f, -.5f))))
      assertFalse(guide.keysSettled())
      controller.pause().stop().destroy()
    }
  }

  @Test fun aGuideLinedUpByHandKeepsItsLateralPositionAndHeightWhenPlayingFingertipsSitToOneSide() {
    onGlasses()
    with(Played()) {
      open()
      // Manual 2-C alignment.
      click(R.id.studioGuide)
      for (note in listOf(48, 72)) {
        midi.onNoteOn(note, 90, "Test piano")
        hands.handListener!!.onHand(note == 72, true, hand(note == 72, keyX(note), .012f))
        clock.idleFor(Duration.ofMillis(500))
      }
      label!!.performClick()
      clock.idle()
      expect(R.string.guide_ready)
      val manual = guide.songSpan()!!

      // 14 normal presses whose fingertips sit 9 mm left and 6 mm higher than the manual alignment
      // (mirroring real-glasses outer-finger bias): manual lateral position and height stay locked,
      // and the observed fingertip offset is logged once.
      moved = -.009f
      for (note in listOf(48, 50, 52, 53, 55, 57, 59, 60, 62, 64, 65, 67, 69, 72)) {
        val index = keyX(note) - (2 - 2) * .0235f * (if (note >= 60) 1 else -1)
        fun frame(drop: Float) {
          val other = hand(note < 60, keyX(note) + (if (note >= 60) -.26f else .26f))
          val active = hand(note >= 60, index, drop)
          for (tip in 0..4) active[HandTracker.TIPS[tip] * 3 + 1] += .006f
          hands.acceptFrame(note < 60, true, other)
          hands.acceptFrame(note >= 60, true, active)
          clock.idleFor(Duration.ofMillis(22))
        }
        repeat(5) { frame(0f) }
        midi.onNoteOn(note, 90, "Test piano")
        for (step in 0..16) frame(.012f * ((step * 22 - 40) / 100f).coerceIn(0f, 1f))
      }
      assertTrue(hands.learner.line!!.count >= RealPianoGuide.SURE_MARKS)
      assertFalse(guide.keysSettled())
      val after = guide.songSpan()!!
      assertEquals(manual.ends.first.tip.x, after.ends.first.tip.x, .0001f)
      assertEquals(manual.ends.second.tip.x, after.ends.second.tip.x, .0001f)
      assertEquals(manual.ends.first.tip.y, after.ends.first.tip.y, .0001f)
      assertTrue(DiagLog.shared().text().contains("real key guide kept lateral alignment where lined up by hand"))
      controller.pause().stop().destroy()
    }
  }

  @Test fun whenTheKeysTurnUpSomewhereElseTheGuideIsPutAwayAndComesBackOnThem() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(48, 52, 55, 59, 62, 65, 69, 72)) play(note, right = note >= 60)
      expect(R.string.guide_found)
      val before = card!!.getPose().translation.x
      // The glasses lose their place: the same keys are now seen 30 cm to one side.
      moved = .30f
      play(60)
      play(64)
      assertTrue(card!!.isEnabled())
      play(67)
      // Three fingers in a row nowhere near their keys. Lights on the wrong keys would be worse than none.
      expect(R.string.guide_lost)
      assertNull(card)
      assertNull(hands.learner.line)
      assertEquals(activity.getString(R.string.guide_align), button.text.toString())
      // Two more notes and the keys are known again, where they are now.
      play(71)
      assertNull(card)
      play(74)
      expect(R.string.guide_found)
      assertEquals(keyX(60), markers.filter { it.isEnabled() }.minOf { it.getPose().translation.x }, .0005f)
      assertTrue(card!!.getPose().translation.x > before + .2f)
      controller.pause().stop().destroy()
    }
  }

  @Test fun aRemovedGuideComesBackOnceAGuideIsAskedForAgain() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(48, 52, 55, 59, 62)) play(note)
      expect(R.string.guide_found)
      click(R.id.studioGuide)
      expect(R.string.guide_removed)
      assertTrue(activity.studioHost().guideDismissed())
      assertNull(card)
      // The studio no longer promises a guide that lines itself up.
      assertEquals(R.string.studio_status_real_removed, activity.studioHost().statusReal())

      // Asked for again, then not lined up by hand after all: the keys found from the playing will do.
      click(R.id.studioGuide)
      expect(R.string.guide_first)
      assertFalse(activity.studioHost().guideDismissed())
      assertEquals(R.string.studio_status_real, activity.studioHost().statusReal())
      click(R.id.studioGuide)
      expect(R.string.guide_found)
      assertNotNull(card)
      assertNull(hands.keyLine)
      assertEquals(activity.getString(R.string.guide_hide), button.text.toString())

      // The same when lining up by hand is begun and then left alone until it gives up.
      click(R.id.studioGuide)
      expect(R.string.guide_removed)
      click(R.id.studioGuide)
      expect(R.string.guide_first)
      clock.idleFor(Duration.ofSeconds(46))
      expect(R.string.guide_found)
      assertNotNull(card)

      // And when the hands stop being followed half-way through it.
      click(R.id.studioGuide)
      click(R.id.studioGuide)
      expect(R.string.guide_first)
      guide.trackingStopped("stopped")
      expect(R.string.guide_tracking_unavailable)
      assertNotNull(card)
      assertNull(hands.keyLine)

      // And when a round is started instead: the guide is there for it.
      click(R.id.studioGuide)
      click(R.id.studioGuide)
      expect(R.string.guide_first)
      activity.studioHost().startRound()
      clock.idle()
      assertTrue(activity.studioHost().roundRunning())
      assertTrue(card!!.isEnabled())
      assertEquals(activity.getString(R.string.guide_hide), button.text.toString())
      controller.pause().stop().destroy()
    }
  }

  @Test fun aGuideThatLinedItselfUpDoesNotSayWhereARunMayStart() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(48, 52, 55, 59, 62, 65, 69, 72)) play(note)
      expect(R.string.guide_found)
      // Drawn between the Cs at white keys 28 and 42. A run up from the A below the top C goes past
      // them, but they are not Cs the player chose to stay between.
      assertFalse(guide.runNeedsRoom(40, 1))
      assertFalse(guide.runNeedsRoom(30, -1))

      // The same two Cs held by hand are: there, the run is asked to start an octave lower.
      click(R.id.studioGuide)
      click(R.id.studioGuide)
      expect(R.string.guide_first)
      for (note in listOf(48, 72)) {
        midi.onNoteOn(note, 90, "Test piano")
        hands.handListener!!.onHand(true, true, hand(true, keyX(note)))
        clock.idleFor(Duration.ofMillis(500))
      }
      label!!.performClick()
      clock.idle()
      expect(R.string.guide_ready)
      assertTrue(guide.runNeedsRoom(40, 1))
      controller.pause().stop().destroy()
    }
  }

  @Test fun aGuideThatCouldNotBeDrawnIsNotTriedAgainWithEveryNote() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(48, 52, 55, 59, 62)) play(note)
      expect(R.string.guide_found)
      // The glasses refuse to place it.
      callInstanceMethod<Unit>(guide, "failed", ClassParameter.from(RuntimeException::class.java, IllegalStateException("no room")))
      expect(R.string.guide_failed)
      assertNull(card)
      // Every note that follows adds to what is known of the keys. None of them tries the guide again.
      for (note in listOf(65, 69, 72, 48, 52)) play(note)
      assertNotNull(hands.learner.line)
      assertNull(card)
      expect(R.string.guide_failed)
      // Asked for again, it is.
      click(R.id.studioGuide)
      click(R.id.studioGuide)
      expect(R.string.guide_found)
      assertNotNull(card)
      controller.pause().stop().destroy()
    }
  }

  @Test fun aGuideThePlayerRemovedStaysAwayAndTwoCsHeldByHandStandUnlessTheKeysPlainlyMove() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(48, 52, 55, 59, 62)) play(note)
      expect(R.string.guide_found)
      // Removed on purpose: the playing does not bring it back.
      click(R.id.studioGuide)
      expect(R.string.guide_removed)
      assertNull(card)
      for (note in listOf(64, 67, 71)) play(note)
      assertNotNull(hands.learner.line)
      assertNull(card)
      assertEquals(activity.getString(R.string.guide_align), button.text.toString())

      // Lined up by hand instead, on two Cs. What the playing said before is put aside.
      click(R.id.studioGuide)
      expect(R.string.guide_first)
      for (note in listOf(48, 72)) {
        midi.onNoteOn(note, 90, "Test piano")
        hands.handListener!!.onHand(true, true, hand(true, keyX(note)))
        clock.idleFor(Duration.ofMillis(500))
      }
      label!!.performClick()
      clock.idle()
      expect(R.string.guide_ready)
      assertNotNull(hands.keyLine)
      assertNull(hands.learner.line)
      val byHand = card!!.getPose()

      // Playing that agrees with the two Cs (even deeper along the key bodies) keeps the manual front-edge depth and never overrides it.
      for (note in listOf(48, 52, 55, 59, 62, 65, 69, 72)) play(note)
      assertNotNull(hands.learner.line)
      assertNotNull(hands.keyLine)
      assertEquals(byHand, card!!.getPose())
      expect(R.string.guide_ready)

      // Noisy fingertips suggesting a >4% key-width distortion or deeper key depth without real displacement do not hijack the manual guide.
      hands.learner.forget()
      val frontZ = guide.songSpan()!!.ends.first.tip.z
      val distorted = listOf(48 to -.008f, 50 to -.005f, 52 to -.003f, 57 to .004f, 60 to .007f, 64 to .011f, 67 to .015f, 72 to .018f)
      for ((note, skew) in distorted) {
        val white = StudioKeys.whiteIndex(note)
        val x = (white - 28) * .0235f + skew
        fun frame(drop: Float) {
          hands.acceptFrame(false, true, hand(false, x - .26f))
          val joints = hand(true, x, drop, finger = 2)
          for (tip in 0..4) joints[HandTracker.TIPS[tip] * 3 + 2] = frontZ - .025f
          hands.acceptFrame(true, true, joints)
          clock.idleFor(Duration.ofMillis(22))
        }
        repeat(5) { frame(0f) }
        midi.onNoteOn(note, 90, "Test piano")
        for (step in 0..16) frame(.012f * ((step * 22 - 40) / 100f).coerceIn(0f, 1f))
      }
      assertNotNull(hands.keyLine)
      assertEquals(frontZ, guide.songSpan()!!.ends.first.tip.z, .001f)
      expect(R.string.guide_ready)

      // The keyboard is pushed 10 cm along. Once enough fingertips say so, the guide goes with it.
      hands.learner.forget()
      moved = .10f
      for (note in listOf(48, 52, 55)) play(note)
      assertNotNull(hands.keyLine)
      for (note in listOf(59, 62, 65, 69, 72)) play(note)
      expect(R.string.guide_moved)
      assertNull(hands.keyLine)
      clock.idleFor(Duration.ofMillis(1100))
      assertEquals(keyX(48), markers.filter { it.isEnabled() }.minOf { it.getPose().translation.x }, .0005f)
      controller.pause().stop().destroy()
    }
  }

  @Test fun theRightNoteWithAnotherFingerIsTurnedDownAndAskedForAgain() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(48, 52, 55, 59, 62, 65, 69, 72)) play(note, right = note >= 60)
      expect(R.string.guide_found)
      // A Finger + key round, and a device with a voice.
      setField(activity, "lettersOnly", false)
      callInstanceMethod<Unit>(activity, "ensureTts")
      activity.onInit(TextToSpeech.SUCCESS)
      val voice = shadowOf(getField<TextToSpeech>(activity, "tts"))
      val said = activity.findViewById<TextView>(R.id.tvFingerCheck)
      label!!.performClick()
      clock.idle()
      assertTrue(activity.studioHost().roundRunning())
      fun ask(note: String, finger: Int) {
        practice(activity).curRight = true
        practice(activity).curNote = note
        practice(activity).curFinger = finger
        guide.updateCue()
      }

      fun count(name: String) = getField<Int>(getField<Any>(activity, "round"), name)
      fun stillAskingForEWithTheMiddleFinger() {
        assertFalse(practice(activity).awaiting)
        assertEquals("E", practice(activity).curNote)
        assertEquals(3, practice(activity).curFinger)
        assertEquals(3, activity.studioHost().keyboardPrompt()!!.finger)
      }

      // E with the middle finger is asked for, and played with the index finger.
      ask("E", 3)
      play(64, finger = 2)
      assertEquals(activity.getString(R.string.finger_check_wrong, 2, 3), said.text.toString())
      assertEquals(activity.getString(R.string.guide_card_wrong_finger_again), label!!.cautionShown)
      assertEquals(activity.getString(R.string.voice_wrong_finger), voice.lastSpokenText)
      assertEquals(keyX(64), lights().single().getPose().translation.x, .0005f)
      // Above the key stands the right hand with its middle finger lit.
      val shown = getField<List<Any>>(getField<PianoStrikeEffects>(guide, "effects"), "glyphs")
        .filter { getField<GltfModelEntity>(it, "entity").isEnabled() }.map { getField<Strike>(it, "kind") }
      assertTrue(shown.toString(), Strike.FINGER_RIGHT_3 in shown)
      assertTrue(effects().any { kotlin.math.abs(it.getPose().translation.x - keyX(64)) < .0005f && it.getPose().translation.y > .815f })
      // The right key, not played as asked: wrong, as a wrong key is, and the same prompt stays up for it.
      assertEquals(0, activity.studioHost().roundDone())
      assertEquals(1, count("misses"))
      assertEquals(1, count("againFinger"))
      assertEquals(0, count("wrongFinger"))
      assertEquals(0, count("againHand") + count("wrongHand"))
      stillAskingForEWithTheMiddleFinger()
      assertEquals(activity.getString(R.string.feedback_again_finger, "E", 3), activity.findViewById<TextView>(R.id.tvFeedback).text.toString())
      assertFalse(getField<List<TrainerAudioStore.Rep>>(activity, "history").last().correct)
      clock.idleFor(Duration.ofMillis(KeyboardPromptView.CAUTION_MS + 400))
      assertNull(label!!.cautionShown)
      stillAskingForEWithTheMiddleFinger()

      // With prompts read aloud, the words about the finger are followed by the prompt, read out again.
      setField(activity, "voiceOn", true)
      play(64, finger = 2)
      assertEquals(TextToSpeech.QUEUE_ADD, voice.queueMode)
      assertEquals(activity.getString(R.string.voice_wrong_finger), voice.spokenTextList[voice.spokenTextList.size - 2])
      assertEquals(activity.getString(R.string.hand_right_title) + " 3, E", voice.lastSpokenText)
      setField(activity, "voiceOn", false)
      assertEquals(2, count("againFinger"))
      clock.idleFor(Duration.ofMillis(KeyboardPromptView.CAUTION_MS + 400))
      stillAskingForEWithTheMiddleFinger()

      // The same key with the finger that was asked for is right, and the round moves on.
      play(64, finger = 3)
      assertEquals(1, activity.studioHost().roundDone())
      assertEquals(2, count("misses"))
      assertEquals(activity.getString(R.string.finger_check_right, 3), said.text.toString())
      assertNull(label!!.cautionShown)
      assertTrue(getField<List<TrainerAudioStore.Rep>>(activity, "history").last().correct)

      // A check that turns the same note down three times running may be the glasses, not the player:
      // the fourth right key is taken as played, and the player is told what was seen as the round moves on.
      clock.idleFor(Duration.ofMillis(1500))
      ask("E", 3)
      repeat(MainActivity.TURN_DOWN_MAX) {
        play(64, finger = 2)
        assertEquals(1, activity.studioHost().roundDone())
        clock.idleFor(Duration.ofMillis(KeyboardPromptView.CAUTION_MS + 400))
        stillAskingForEWithTheMiddleFinger()
      }
      assertEquals(5, count("misses"))
      // With prompts read aloud, the next one waits for the words about the finger instead of cutting them off.
      setField(activity, "voiceOn", true)
      play(64, finger = 2)
      assertEquals(2, activity.studioHost().roundDone())
      assertEquals(5, count("misses"))
      assertEquals(activity.getString(R.string.guide_card_wrong_finger), label!!.cautionShown)
      assertEquals(1, count("wrongFinger"))
      assertEquals(5, count("againFinger"))
      assertEquals(activity.getString(R.string.voice_wrong_finger), voice.lastSpokenText)
      clock.idleFor(Duration.ofMillis(300))
      assertEquals(TextToSpeech.QUEUE_ADD, voice.queueMode)
      assertEquals(activity.getString(R.string.voice_wrong_finger), voice.spokenTextList[voice.spokenTextList.size - 2])
      assertNotEquals(activity.getString(R.string.voice_wrong_finger), voice.lastSpokenText)
      setField(activity, "voiceOn", false)

      // A Letters round asks for no finger, so none can be the wrong one.
      clock.idleFor(Duration.ofMillis(KeyboardPromptView.CAUTION_MS + 400))
      setField(activity, "lettersOnly", true)
      ask("G", 3)
      play(67, finger = 4)
      assertEquals(3, activity.studioHost().roundDone())
      assertNull(label!!.cautionShown)
      assertEquals(1, count("wrongFinger"))
      assertEquals(5, count("againFinger"))
      controller.pause().stop().destroy()
    }
  }

  @Test fun aRightKeyTheFingerCheckNeverAnswersForIsScoredAsPlayed() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(60, 64, 67, 71, 74)) play(note)
      expect(R.string.guide_found)
      clock.idleFor(Duration.ofMillis(700))
      setField(activity, "lettersOnly", false)
      label!!.performClick()
      clock.idle()
      assertTrue(activity.studioHost().roundRunning())
      val history = getField<List<TrainerAudioStore.Rep>>(activity, "history")
      /** The right key, marked to wait for a finger check that then never says anything. */
      fun keyWithNoWordOfTheHand() {
        practice(activity).holdNumber = 1000 + history.size
        callInstanceMethod<Unit>(activity, "onInput", ClassParameter.from(String::class.java, practice(activity).curNote),
          ClassParameter.from(Int::class.javaPrimitiveType, -1), ClassParameter.from(Boolean::class.javaPrimitiveType, false),
          ClassParameter.from(Int::class.javaPrimitiveType, 1035 + "CDEFGAB".indexOf(practice(activity).curNote)))
        practice(activity).holdNumber = 0
      }

      val before = history.size
      keyWithNoWordOfTheHand()
      // Answered at the key, not yet scored, and no other key is taken for it meanwhile.
      assertTrue(practice(activity).awaiting)
      assertEquals(0, activity.studioHost().roundDone())
      assertEquals(before, history.size)
      clock.idleFor(Duration.ofMillis(700))
      assertEquals(0, activity.studioHost().roundDone())
      // The check would have spoken long ago. The key stands as it was played, and the round goes on.
      clock.idleFor(Duration.ofMillis(150))
      assertEquals(1, activity.studioHost().roundDone())
      assertEquals(0, getField<Int>(getField<Any>(activity, "round"), "misses"))
      assertTrue(history.last().correct)
      clock.idleFor(Duration.ofMillis(50))
      assertFalse(practice(activity).awaiting)

      // A round stopped while a key is waiting: the key cannot be asked for again, so it stands as played.
      keyWithNoWordOfTheHand()
      assertEquals(before + 1, history.size)
      click(R.id.btnStart)
      assertFalse(activity.studioHost().roundRunning())
      assertEquals(before + 2, history.size)
      assertTrue(history.last().correct)
      click(R.id.btnStart)
      val firstPrompt = practice(activity).lastPick
      clock.idleFor(Duration.ofMillis(1500))
      assertTrue(activity.studioHost().roundRunning())
      assertSame(firstPrompt, practice(activity).lastPick)
      assertEquals(0, activity.studioHost().roundDone())
      assertEquals(before + 2, history.size)
      controller.pause().stop().destroy()
    }
  }

  @Test fun aLittleFingerSwingingDownInFrontOfTheKeysIsNeitherNamedNorTakenForWhereTheKeysAre() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(60, 64, 67, 71, 74)) play(note)
      expect(R.string.guide_found)
      clock.idleFor(Duration.ofMillis(700))
      val said = activity.findViewById<TextView>(R.id.tvFingerCheck)
      setField(activity, "lettersOnly", false)
      label!!.performClick()
      clock.idle()
      assertTrue(activity.studioHost().roundRunning())
      fun ask(note: String, right: Boolean, finger: Int) {
        practice(activity).curRight = right
        practice(activity).curNote = note
        practice(activity).curFinger = finger
        guide.updateCue()
      }
      val before = hands.learner.line!!.count

      for ((note, name) in listOf(62 to "D", 65 to "F", 69 to "A")) {
        clock.idleFor(Duration.ofMillis(1500))
        ask(name, false, 4)
        swing(note)
        // The finger at the key, not the one that fell furthest.
        assertEquals(name, activity.getString(R.string.finger_check_right, 4), said.text.toString())
        assertNull(name, label!!.cautionShown)
        // What swung down beside the keys is no fingertip to find them by, and no reason to doubt them.
        assertFalse(name, hands.learner.doubted)
        assertEquals(name, before, hands.learner.line!!.count)
      }
      assertEquals(0, getField<Int>(getField<Any>(activity, "round"), "wrongFinger"))

      // So the next press is judged as any other.
      clock.idleFor(Duration.ofMillis(1500))
      ask("E", true, 2)
      play(64)
      assertEquals(activity.getString(R.string.finger_check_right, 2), said.text.toString())
      controller.pause().stop().destroy()
    }
  }

  @Test fun withTheGuideLinedUpByHandTheFingerAtTheKeyIsToldFromOneSwingingDownInFrontOfTheKeys() {
    onGlasses()
    with(Played()) {
      open()
      // Lined up by hand before a note has been played: two Cs, each held down by the right index finger.
      click(R.id.studioGuide)
      expect(R.string.guide_first)
      for (note in listOf(48, 72)) {
        midi.onNoteOn(note, 90, "Test piano")
        hands.handListener!!.onHand(true, true, hand(true, keyX(note), .012f))
        clock.idleFor(Duration.ofMillis(500))
      }
      label!!.performClick()
      clock.idle()
      expect(R.string.guide_ready)
      assertNotNull(hands.keyLine)
      assertNull(hands.learner.line)
      val said = activity.findViewById<TextView>(R.id.tvFingerCheck)
      setField(activity, "lettersOnly", false)
      label!!.performClick()
      clock.idle()
      assertTrue(activity.studioHost().roundRunning())
      fun ask(note: String, right: Boolean, finger: Int) {
        clock.idleFor(Duration.ofMillis(1500))
        practice(activity).curRight = right
        practice(activity).curNote = note
        practice(activity).curFinger = finger
        guide.updateCue()
      }

      // From the first note on, the two fingertips that lined the keys up say how high and how far
      // back a key is played: the ring finger is at it, the little finger that fell further is not.
      for ((note, name) in listOf(62 to "D", 65 to "F", 69 to "A")) {
        ask(name, false, 4)
        swing(note)
        assertEquals(name, activity.getString(R.string.finger_check_right, 4), said.text.toString())
        assertNull(name, label!!.cautionShown)
      }
      // What swung down in front of the keys is no fingertip to find them by.
      assertNull(hands.learner.line)

      // Ordinary playing since finds the same keys. The two Cs stand, and the fingers are told as well as before.
      for ((note, name) in listOf(60 to "C", 64 to "E", 67 to "G", 71 to "B", 74 to "D", 77 to "F")) {
        ask(name, true, 2)
        play(note)
        assertEquals(name, activity.getString(R.string.finger_check_right, 2), said.text.toString())
      }
      assertNotNull(hands.learner.line)
      assertNotNull(hands.keyLine)
      val found = hands.learner.line!!.count
      for ((note, name) in listOf(62 to "D", 65 to "F", 69 to "A")) {
        ask(name, false, 4)
        swing(note)
        assertEquals(name, activity.getString(R.string.finger_check_right, 4), said.text.toString())
        assertNull(name, label!!.cautionShown)
        assertFalse(name, hands.learner.doubted)
        assertEquals(name, found, hands.learner.line!!.count)
      }
      // Another finger on the key is still told, as with keys found from the playing alone.
      ask("E", true, 3)
      play(64, finger = 2)
      assertEquals(activity.getString(R.string.finger_check_wrong, 2, 3), said.text.toString())
      assertEquals(1, getField<Int>(getField<Any>(activity, "round"), "againFinger"))
      assertEquals(0, getField<Int>(getField<Any>(activity, "round"), "againHand"))
      assertNotNull(hands.keyLine)
      controller.pause().stop().destroy()
    }
  }

  @Test fun keysMovedByOneKeyAreNoticedThoughAnotherFingerNowRestsWhereTheKeyWasFound() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(60, 64, 67, 71, 74)) play(note)
      expect(R.string.guide_found)
      clock.idleFor(Duration.ofMillis(700))
      val said = activity.findViewById<TextView>(R.id.tvFingerCheck)
      setField(activity, "lettersOnly", false)
      label!!.performClick()
      clock.idle()
      assertTrue(activity.studioHost().roundRunning())
      fun ask(note: String) {
        practice(activity).curRight = true
        practice(activity).curNote = note
        practice(activity).curFinger = 2
        guide.updateCue()
      }

      // The glasses lose their place by the width of one white key. Where each key was found the
      // thumb now rests, and the index finger that plays it is seen one key along.
      moved = .0235f
      val heard = mutableListOf<String>()
      for ((note, name) in listOf(64 to "E", 67 to "G", 62 to "D", 71 to "B", 65 to "F", 74 to "D", 60 to "C", 69 to "A", 72 to "C", 64 to "E", 67 to "G", 62 to "D")) {
        clock.idleFor(Duration.ofMillis(1500))
        ask(name)
        play(note)
        heard.add(said.text.toString())
        // Whatever is made of it meanwhile, the player is never told it was the wrong finger.
        assertNull(name, label!!.cautionShown)
        assertEquals(name, 0, getField<Int>(getField<Any>(activity, "round"), "wrongFinger"))
        assertEquals(name, 0, getField<Int>(getField<Any>(activity, "round"), "wrongHand"))
      }
      val asAsked = activity.getString(R.string.finger_check_right, 2)
      val unsure = activity.getString(R.string.finger_check_unsure)
      val handOnly = activity.getString(R.string.finger_check_hand_only, activity.getString(R.string.hand_right_word))
      // The finger that fell is taken at its word, then nothing is said while the keys are in doubt.
      assertEquals(listOf(asAsked, asAsked, unsure), heard.take(3))
      // No other finger is ever named for resting where the key used to be.
      assertTrue(heard.toString(), heard.all { it == asAsked || it == unsure || it == handOnly })
      // The keys are found again where they now are, and the check goes on as before.
      assertEquals(0f, hands.learner.line!!.keysFrom(64, keyX(64), -.5f), .2f)
      assertFalse(hands.learner.doubted)
      assertEquals(asAsked, heard.last())
      controller.pause().stop().destroy()
    }
  }

  @Test fun keysNoLongerWhereTheyWereFoundAreNoGroundForCallingAWrongHand() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(60, 64, 67, 71, 74)) play(note)
      expect(R.string.guide_found)
      clock.idleFor(Duration.ofMillis(700))
      val said = activity.findViewById<TextView>(R.id.tvFingerCheck)
      // A Finger + key round.
      setField(activity, "lettersOnly", false)
      label!!.performClick()
      clock.idle()
      assertTrue(activity.studioHost().roundRunning())
      fun ask(note: String, finger: Int) {
        practice(activity).curRight = true
        practice(activity).curNote = note
        practice(activity).curFinger = finger
        guide.updateCue()
      }
      fun wrongHands() = getField<Int>(getField<Any>(activity, "round"), "wrongHand")

      ask("E", 2)
      play(64)
      assertEquals(activity.getString(R.string.finger_check_right, 2), said.text.toString())

      // The glasses lose their place by 26 cm: where the keys were found is now under the resting
      // left hand. Going by that, every note would be the left hand's.
      moved = .26f
      clock.idleFor(Duration.ofMillis(1500))
      ask("G", 2)
      play(67)
      // The finger seen going down was nowhere near where this key was found: nothing is said.
      assertEquals(activity.getString(R.string.finger_check_unsure), said.text.toString())
      assertNull(label!!.cautionShown)
      assertEquals(0, wrongHands())
      assertTrue(hands.learner.doubted)

      // Two fingers down together, so no fingertip to go by this time. The doubt stands all the same.
      clock.idleFor(Duration.ofMillis(1500))
      ask("C", 2)
      play(72, also = 3)
      assertEquals(activity.getString(R.string.finger_check_unsure), said.text.toString())
      assertEquals(0, wrongHands())
      assertNotNull(card)

      // Two more fingertips in the new place and the keys are given up, to be found again.
      for ((letter, note) in listOf("F" to 65, "A" to 69)) {
        clock.idleFor(Duration.ofMillis(1500))
        ask(letter, 2)
        play(note)
        assertEquals(0, wrongHands())
      }
      assertNull(hands.learner.line)
      assertNull(card)
      expect(R.string.guide_lost)
      assertEquals(0, getField<Int>(getField<Any>(activity, "round"), "wrongFinger"))
      controller.pause().stop().destroy()
    }
  }

  @Test fun keysFoundUnderOneHandSayNothingOfKeysFarBeyondThem() {
    onGlasses()
    with(Played()) {
      open()
      // The right hand between middle C and the B above.
      for (note in listOf(60, 64, 67, 71, 62)) play(note)
      val line = hands.learner.line!!
      assertEquals(35 to 41, line.low to line.high)

      // Near those keys the hand is named by where it is.
      val near = judged(65)!!
      assertTrue(near.placed && near.right && near.sure)
      assertEquals(0f, near.offKeys, .1f)

      // Two octaves below, nothing has been seen yet: the left hand there is named by the finger that fell, as before.
      val far = judged(36, right = false)!!
      assertFalse(far.placed)
      assertTrue(far.leftKeys.isNaN() && far.offKeys.isNaN())
      assertTrue(!far.right && far.sure && far.finger == 2)
      // That press was itself a mark, and where it agrees the keys now reach down to it.
      assertEquals(21, hands.learner.line!!.low)
      assertTrue(judged(40, right = false)!!.placed)
      controller.pause().stop().destroy()
    }
  }

  @Test fun twoNotesArrivingInTheSameInstantSayNothingOfWhereEitherKeyIs() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(48, 52, 55, 59)) play(note)
      assertNull(hands.learner.line)
      // One finger seen going down, two notes at once: it cannot be said which key it was on.
      play(62, chord = 86)
      assertNull(hands.learner.line)
      play(62, chord = 50)
      assertNull(hands.learner.line)
      play(62)
      assertNotNull(hands.learner.line)
      assertEquals(5, hands.learner.line!!.count)
      controller.pause().stop().destroy()
    }
  }

  @Test fun withFindingTheKeysSwitchedOffInSettingsNothingLinesItselfUp() {
    onGlasses()
    with(Played()) {
      open()
      for (note in listOf(48, 52, 55, 59, 62)) play(note)
      expect(R.string.guide_found)
      // Switched off: the guide that lined itself up goes, and what was learnt with it.
      hands.learning = false
      clock.idle()
      assertNull(card)
      assertNull(hands.learner.line)
      expect(R.string.studio_status_real_by_hand)
      assertEquals(activity.getString(R.string.guide_align), button.text.toString())
      for (note in listOf(48, 52, 55, 59, 62, 65, 69)) play(note)
      assertNull(hands.learner.line)
      assertNull(card)
      // It was not the player who removed the guide, so switched back on it lines itself up again.
      hands.learning = true
      for (note in listOf(48, 52, 55, 59)) play(note)
      assertNull(card)
      play(62)
      expect(R.string.guide_found)
      assertTrue(card!!.isEnabled())
      controller.pause().stop().destroy()
    }
  }

  @Test fun threePointBlackKeyAlignmentLocksDepthTiltAndTiltsSongPlacement() {
    onGlasses()
    val controller = Robolectric.buildActivity(MidiActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val hands = getField<HandTracker>(activity, "hands")
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    fun holdAt(note: Int, x: Float, y: Float, z: Float) {
      midi.onNoteOn(note, 90, "Test piano")
      val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
      val i = HandTracker.TIPS[1] * 3
      joints[i] = x; joints[i + 1] = y; joints[i + 2] = z
      hands.handListener!!.onHand(true, true, joints)
      clock.idleFor(Duration.ofMillis(500))
    }

    click(R.id.studioSpace)
    click(R.id.studioInstrument)
    midi.onDevicesChanged(listOf("Test piano"))
    click(R.id.studioGuide)
    val guide = getField<RealPianoGuide>(getField<SpatialStudio>(activity, "studio"), "guide")
    val label = getField<KeyboardPromptView>(guide, "cardView")

    // Step 1 & 2: Two Cs held 25 mm too far in front (-0.475 instead of -0.500).
    holdAt(48, 0f, .800f, -.475f)
    holdAt(72, .329f, .800f, -.475f)
    assertEquals(activity.getString(R.string.guide_third), activity.findViewById<TextView>(R.id.studioStatus).text.toString())
    assertTrue(label.offersSkip)

    // White key during Step 3 is gently rejected while keeping Step 3 skippable.
    holdAt(53, .070f, .800f, -.475f)
    assertTrue(label.contentDescription.toString().contains(activity.getString(R.string.guide_card_not_black)))
    assertTrue(label.offersSkip)

    // Black key with impossible depth triggers Step 3 retry without losing the two Cs, and logs the raw offset.
    val fSharpX = KeyShape.PIANO.tail(6) * KeyboardSpan.FULL_SIZE_PITCH
    holdAt(54, fSharpX, .812f, -.480f)
    assertEquals(activity.getString(R.string.guide_black_spacing), activity.findViewById<TextView>(R.id.studioStatus).text.toString())
    assertTrue(label.offersSkip)
    assertTrue(DiagLog.shared().text().contains("3-point black key MIDI 54 rejected:"))

    // Valid F#3 front tip at true z = -0.554 (79 mm behind -0.475 -> +25 mm past 54 mm, soft-deadzone shifts +15 mm back to -0.490)
    // and y = 0.830 (+18.5 mm above expected 11.5 mm -> +6.5 mm past 12 mm deadzone -> positive upward plane pitch tilt).
    holdAt(54, fSharpX, .830f, -.554f)
    assertEquals(activity.getString(R.string.guide_ready), activity.findViewById<TextView>(R.id.studioStatus).text.toString())
    assertFalse(label.offersSkip)
    val measured = guide.songSpan()!!
    assertEquals(3, measured.calibratedPoints)
    assertEquals(-.490f, measured.ends.first.tip.z, .001f)
    assertTrue("tilted keyboard plane captured (${measured.pitchDeg})", measured.pitchDeg in 3.5f..KeyboardSpan.MAX_PITCH_DEG)

    // SongPlacement.physical inherits the calibrated 3-point plane orientation.
    val session = runBlocking { (Session.create(activity as Context) as SessionCreateSuccess).session }
    val placement = SongPlacement.physical(session, measured, SongHand.RIGHT)
    assertEquals(measured.plane, placement.origin.rotation)
    assertTrue(DiagLog.shared().text().contains("3-point with MIDI 54, black 79 mm back +30 mm up"))

    // The wheel of songs stands over the same key whichever octave, hand or width the song at the front is played in.
    fun wheelAt(at: SongPlacement) = at.origin.translation +
      at.origin.rotation * Vector3(at.wheelWhite!! * KeyboardSpan.FULL_SIZE_PITCH * at.scale, 0f, 0f)
    val right = wheelAt(placement)
    val left = SongPlacement.physical(session, measured, SongHand.LEFT)
    val wide = SongPlacement.physical(session, measured, SongHand.NONE, twoHands = true)
    assertNotEquals(placement.base, left.base)
    assertEquals(0f, (wheelAt(left) - right).length, .001f)
    assertEquals(0f, (wheelAt(wide) - right).length, .001f)
    assertEquals(0f, (wheelAt(wide.nudged(.05f, .01f)) - wheelAt(placement.nudged(.05f, .01f))).length, .001f)
    controller.pause().stop().destroy()
  }

  @Test fun eitherHandCalibrationEliminatesCrossBodyReachAndSettleStraightensYawKeepingDepth() {
    onGlasses()
    val controller = Robolectric.buildActivity(MidiActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val hands = getField<HandTracker>(activity, "hands")
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    fun jointsAt(x: Float, y: Float, z: Float) = FloatArray(HandJointType.values().size * 3) { Float.NaN }.also {
      val i = HandTracker.TIPS[1] * 3
      it[i] = x; it[i + 1] = y; it[i + 2] = z
    }

    click(R.id.studioSpace)
    click(R.id.studioInstrument)
    midi.onDevicesChanged(listOf("Test piano"))
    click(R.id.studioGuide)
    val guide = getField<RealPianoGuide>(getField<SpatialStudio>(activity, "studio"), "guide")

    // Step 1: Left index holds low C3 while right index hovers higher over C5 -> left index is picked cleanly.
    midi.onNoteOn(48, 90, "Test piano")
    hands.handListener!!.onHand(false, true, jointsAt(0f, .800f, -.494f))
    hands.handListener!!.onHand(true, true, jointsAt(.329f, .845f, -.506f))
    clock.idleFor(Duration.ofMillis(500))
    assertEquals(activity.getString(R.string.guide_second), activity.findViewById<TextView>(R.id.studioStatus).text.toString())

    // Step 2: Right index presses high C5 (intentionally skewed -12 mm in Z -> ~2.1 deg yaw error) while left still rests near C3.
    midi.onNoteOn(72, 90, "Test piano")
    hands.handListener!!.onHand(false, true, jointsAt(0f, .800f, -.494f))
    hands.handListener!!.onHand(true, true, jointsAt(.329f, .800f, -.506f))
    clock.idleFor(Duration.ofMillis(500))
    assertEquals(activity.getString(R.string.guide_third), activity.findViewById<TextView>(R.id.studioStatus).text.toString())

    // Step 3: Left index holds F#3 front tip while right hovers on C5 -> left index matches F#3 and locks midpoint depth at z = -0.500.
    val fSharpX = KeyShape.PIANO.tail(6) * KeyboardSpan.FULL_SIZE_PITCH
    midi.onNoteOn(54, 90, "Test piano")
    hands.handListener!!.onHand(false, true, jointsAt(fSharpX, .812f, -.547f))
    hands.handListener!!.onHand(true, true, jointsAt(.329f, .800f, -.506f))
    clock.idleFor(Duration.ofMillis(500))
    assertEquals(activity.getString(R.string.guide_ready), activity.findViewById<TextView>(R.id.studioStatus).text.toString())

    val skewed = guide.songSpan()!!
    val skewZ = skewed.ends.second.tip.z - skewed.ends.first.tip.z
    assertEquals(-.012f, skewZ, .0015f)
    val midZBefore = (skewed.ends.first.tip.z + skewed.ends.second.tip.z) / 2f

    // Now simulate playing 14 parallel notes 12 mm further up the keys (true horizontal keyboard along +X at z = -0.512).
    val step = Vector3(KeyboardSpan.FULL_SIZE_PITCH, 0f, 0f)
    val zero = Vector3(-28f * KeyboardSpan.FULL_SIZE_PITCH, .800f, -.512f)
    val playedLine = KeyboardLearner.Line(zero, step, 28, 42, RealPianoGuide.SURE_MARKS + 2)
    setField(hands.learner, "line", playedLine)
    assertTrue("settle() should fire to straighten yaw", guide.keysSettled())

    val straightened = guide.songSpan()!!
    val straightSkewZ = straightened.ends.second.tip.z - straightened.ends.first.tip.z
    assertEquals("yaw straightened dead-parallel to played keys", 0f, straightSkewZ, .001f)
    val midZAfter = (straightened.ends.first.tip.z + straightened.ends.second.tip.z) / 2f
    assertEquals("midpoint front-edge depth locked from 3-point calibration", midZBefore, midZAfter, .0015f)
    controller.pause().stop().destroy()
  }

  @Test fun blackKeysRoundAtRealPianoLightsAndStrikesBlackKeysAndWorksOnPhoneKeyboard() {
    onGlasses()
    val controller = Robolectric.buildActivity(MidiActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val hands = getField<HandTracker>(activity, "hands")
    fun hold(note: Int, x: Float) {
      midi.onNoteOn(note, 90, "Test piano")
      val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
      val i = HandTracker.TIPS[1] * 3
      joints[i] = x; joints[i + 1] = .8f; joints[i + 2] = -.5f
      hands.handListener!!.onHand(true, true, joints)
      clock.idleFor(Duration.ofMillis(500))
    }

    click(R.id.studioSpace)
    click(R.id.studioInstrument)
    midi.onDevicesChanged(listOf("Test piano"))
    click(R.id.studioGuide)
    val guide = getField<RealPianoGuide>(getField<SpatialStudio>(activity, "studio"), "guide")
    val label = getField<KeyboardPromptView>(guide, "cardView")
    val session = runBlocking { (Session.create(activity as Context) as SessionCreateSuccess).session }
    hold(48, 0f)
    hold(72, .329f)
    label.performClick()
    clock.idle()

    val markers = getField<List<GltfModelEntity>>(guide, "markers").toList()
    fun effects() = session.scene.activitySpace.children.filterIsInstance<GltfModelEntity>()
      .filter { it !in markers && it.isEnabled() }
    fun strikes() = effects().filter { it.getPose().translation.y > .815f }
    fun lights() = effects().filter { it.getPose().translation.y < .815f }

    // Switch to Black keys and start a round.
    click(R.id.modeBlack)
    assertEquals(StatsStore.BLACK, callInstanceMethod<Int>(activity, "mode"))
    label.performClick()
    clock.idle()
    assertTrue(activity.studioHost().roundRunning())

    val initialNote = practice(activity).curNote
    assertTrue("prompt must be a sharp or flat, got $initialNote", StatsStore.isBlackNote(initialNote))
    val initialPrompt = activity.studioHost().keyboardPrompt()!!
    assertEquals(StatsStore.noteDisplay(initialNote), initialPrompt.note)
    assertEquals(0, initialPrompt.finger)

    // Pin prompt to Gb (semitone 6 -> F#3/Gb3 = 54, F#4/Gb4 = 66) to verify exact black-key placement.
    practice(activity).curNote = "Gb"
    practice(activity).curRight = true
    guide.updateCue()
    assertEquals("G\u266D", activity.studioHost().keyboardPrompt()!!.note)
    assertEquals(GuideCue.Black(6), activity.studioHost().guideCue())

    // Tapping the card for a hint places amber pointers above both F#/Gb black keys between C3 and C5.
    label.performClick()
    val shownMarkers = markers.filter { it.isEnabled() }.map { it.getPose().translation }.sortedBy { it.x }
    assertEquals(2, shownMarkers.size)
    assertEquals(KeyShape.PIANO.tail(6) * KeyboardSpan.FULL_SIZE_PITCH, shownMarkers[0].x, .0002f)
    assertEquals((7f + KeyShape.PIANO.tail(6)) * KeyboardSpan.FULL_SIZE_PITCH, shownMarkers[1].x, .0002f)
    assertTrue(shownMarkers[0].z < -.5f)

    // A wrong white key (G4 = 67) is scored as a miss and marked on G4.
    midi.onNoteOn(67, 90, "Test piano")
    assertEquals(0, activity.studioHost().roundDone())
    assertEquals(1, getField<Int>(getField<Any>(activity, "round"), "misses"))
    assertEquals((7 + 4) * KeyboardSpan.FULL_SIZE_PITCH, strikes().single().getPose().translation.x, .0002f)
    assertEquals((7 + 4) * KeyboardSpan.FULL_SIZE_PITCH, lights().single().getPose().translation.x, .0002f)
    clock.idleFor(Duration.ofMillis(1100))

    // A wrong black key (Ab4 = 68) is scored as a miss and names the flat spelling to match Gb.
    midi.onNoteOn(68, 90, "Test piano")
    assertEquals(0, activity.studioHost().roundDone())
    assertEquals(2, getField<Int>(getField<Any>(activity, "round"), "misses"))
    val abX = (7f + KeyShape.PIANO.tail(8)) * KeyboardSpan.FULL_SIZE_PITCH
    assertEquals(abX, strikes().single().getPose().translation.x, .0002f)
    assertEquals(abX, lights().single().getPose().translation.x, .0002f)
    val missFeedback = activity.findViewById<TextView>(R.id.tvFeedback).text.toString()
    assertTrue(missFeedback, missFeedback.contains("A\u266D") && missFeedback.contains("G\u266D"))
    clock.idleFor(Duration.ofMillis(1100))

    // Playing Gb4 (MIDI 66) answers the prompt: green BLACK_OK light and Strike.RIGHT land on the black key.
    midi.onNoteOn(66, 90, "Test piano")
    assertEquals(1, activity.studioHost().roundDone())
    val gbX = (7f + KeyShape.PIANO.tail(6)) * KeyboardSpan.FULL_SIZE_PITCH
    assertEquals(gbX, strikes().single().getPose().translation.x, .0002f)
    assertEquals(gbX, lights().single().getPose().translation.x, .0002f)
    val shownLights = getField<List<Any>>(getField<PianoStrikeEffects>(guide, "effects"), "slabs")
      .filter { getField<GltfModelEntity>(it, "entity").isEnabled() }.map { getField<KeyLight>(it, "kind") }
    assertTrue(shownLights.toString(), KeyLight.BLACK_OK in shownLights)
    val history = getField<List<TrainerAudioStore.Rep>>(activity, "history")
    assertTrue(history.last().correct)
    assertEquals(StatsStore.BLACK, history.last().mode())
    assertEquals("Gb", history.last().note)

    // Phone PianoView also scores black keys cleanly (onBlackKey + onWhiteKey).
    clock.idleFor(Duration.ofMillis(600))
    practice(activity).curNote = "C#"
    practice(activity).awaiting = false
    val pianoListener = getField<PianoView.Listener>(activity.findViewById<PianoView>(R.id.piano), "listener")
    pianoListener.onWhiteKey("C")
    assertEquals(1, activity.studioHost().roundDone())
    pianoListener.onBlackKey(13) // C#5 on the 2-octave on-screen keyboard
    assertEquals(2, activity.studioHost().roundDone())
    assertEquals("C#", history.last().note)
    assertTrue(history.last().correct)

    click(R.id.btnStart)
    controller.pause().stop().destroy()
  }

  @Test fun singleOctavePlayingWithAgingEdgeMarksDoesNotSettleTwoOctaveGuideMidSong() {
    onGlasses()
    val controller = Robolectric.buildActivity(MidiActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val hands = getField<HandTracker>(activity, "hands")
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    fun jointsAt(x: Float, y: Float, z: Float) = FloatArray(HandJointType.values().size * 3) { Float.NaN }.also {
      val i = HandTracker.TIPS[1] * 3
      it[i] = x; it[i + 1] = y; it[i + 2] = z
    }

    click(R.id.studioSpace)
    click(R.id.studioInstrument)
    midi.onDevicesChanged(listOf("Test piano"))
    val guide = getField<RealPianoGuide>(getField<SpatialStudio>(activity, "studio"), "guide")

    // Recall a two-octave C3..C5 span (white 28..42) from room memory at full-size pitch.
    assertTrue(guide.remembered(
      GuidePoint(48, Vector3(0f, .800f, -.500f)),
      GuidePoint(72, Vector3(14 * KeyboardSpan.FULL_SIZE_PITCH, .800f, -.500f))
    ))
    clock.idle()

    val before = guide.songSpan()!!
    // Feed 2 aging marks on white 25..26 plus 26 right-hand marks in C4..C5 shifted 8 mm along the keys.
    // Core span trims the 2 edge marks to 35..42 so low endpoint 28 < 35 - REACH(4) refuses to settle.
    val step = Vector3(KeyboardSpan.FULL_SIZE_PITCH, 0f, 0f)
    val zero = Vector3(-28f * KeyboardSpan.FULL_SIZE_PITCH + .008f, .800f, -.500f)
    hands.learner.saw(25, zero + step * 25f)
    hands.learner.saw(26, zero + step * 26f)
    for (i in 0 until 26) {
      val w = 35 + (i % 8)
      hands.learner.saw(w, zero + step * w.toFloat())
    }
    assertTrue("raw low includes edge mark", hands.learner.line!!.low == 25)
    assertTrue("trimmed coreLow drops aging edge marks", hands.learner.line!!.coreLow >= 35)
    assertFalse("single-octave play must not settle two-octave calibration", guide.keysSettled())
    assertSame(before, guide.songSpan())

    // Balanced two-hand marks spanning both octaves still settle normally.
    val balanced = KeyboardLearner()
    for (w in listOf(26, 27, 28, 30, 31, 35, 37, 39, 41, 42, 43, 44)) {
      balanced.saw(w, zero + step * w.toFloat())
    }
    setField(hands.learner, "line", balanced.line!!)
    assertTrue("balanced two-octave marks still settle", guide.keysSettled())
    assertNotSame(before, guide.songSpan())
    controller.pause().stop().destroy()
  }
}

