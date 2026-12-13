package com.pianoreflex.trainer

import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.xr.arcore.HandJointType
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModelEntity
import java.time.Duration
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers.getField

/**
 * How far the picture sits from the keys, measured by pressing a key where its line is seen: from the
 * hands as the device follows them and the notes the keyboard sends. Nothing drawn is moved by it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PictureCheckTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

  private lateinit var activity: MainActivity
  private lateinit var clock: ShadowLooper
  private lateinit var midi: NativeMidiController.Listener
  private lateinit var hands: HandTracker
  private lateinit var guide: RealPianoGuide

  /** On the glasses, in the studio, at a real piano that is connected, with the hands being followed. */
  private fun atThePiano() {
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    activity = Robolectric.buildActivity(RealPianoGuideTest.MidiActivity::class.java).setup().get()
    clock = shadowOf(Looper.getMainLooper())
    midi = getField(getField<NativeMidiController>(activity, "midi"), "listener")
    hands = getField(activity, "hands")
    click(R.id.studioSpace)
    click(R.id.studioInstrument)
    midi.onDevicesChanged(listOf("Test piano"))
    guide = getField(getField<SpatialStudio>(activity, "studio"), "guide")
  }

  private fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
  private fun button() = activity.findViewById<Button>(R.id.studioPicture).text.toString()
  private fun status() = activity.findViewById<TextView>(R.id.studioStatus).text.toString()
  private fun text(id: Int) = activity.getString(id)
  private fun pass(millis: Long) = clock.idleFor(Duration.ofMillis(millis))
  private fun span() = getField<KeyboardSpan?>(guide, "span")
  private fun card() = getField<KeyboardPromptView?>(guide, "cardView")!!.contentDescription.toString()
  private fun line() = getField<GltfModelEntity?>(guide, "pictureLine")
  private fun markers() = getField<List<GltfModelEntity>>(guide, "markers").filter { it.isEnabled() }.map { it.getPose().translation }.sortedBy { it.x }
  /** What this check has written in the log: the log is shared with every other test. */
  private fun logged() = DiagLog.shared().text().substringAfterLast("picture check: started")

  /** The right hand as the glasses give it, every fingertip in view, with the index fingertip at [x], [y], [z]. */
  private fun hand(x: Float, y: Float, z: Float = -.5f) {
    val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
    for ((finger, tip) in HandTracker.TIPS.withIndex()) {
      joints[tip * 3] = x + (finger - 1) * .02f
      joints[tip * 3 + 1] = if (finger == 1) y else .83f
      joints[tip * 3 + 2] = z
    }
    hands.acceptFrame(true, true, joints)
  }

  /** Two Cs two octaves apart held at once with an index finger each: the guide is lined up on them by hand. */
  private fun linedUp(low: Float = 0f, high: Float = .329f) {
    fun index(right: Boolean, x: Float) {
      val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
      val i = HandTracker.TIPS[1] * 3
      joints[i] = x
      joints[i + 1] = .8f
      joints[i + 2] = -.5f
      hands.handListener!!.onHand(right, true, joints)
    }
    index(false, low)
    index(true, high)
    midi.onNoteOn(48, 90, "Test piano")
    pass(60)
    midi.onNoteOn(72, 90, "Test piano")
    index(false, low)
    index(true, high)
    pass(700)
    assertEquals(28 to 42, span()!!.first to span()!!.last)
    // Long enough after the two Cs for the next note to be a note of its own.
    pass(1000)
  }

  /** A key pressed with the right index finger, its tip at [x] along the keys and [z] in depth, going down a centimetre with the key. */
  private fun press(note: Int, x: Float, z: Float = -.5f) {
    for (i in 0 until 3) { hand(x, .812f, z); pass(20) }
    midi.onNoteOn(note, 90, "Test piano")
    for (i in 0 until 5) { pass(20); hand(x, if (i == 0) .806f else .8f, z) }
    pass(400)
  }

  /** A key going down under a right hand all of whose fingertips go down together, the index fingertip at [x] along the keys. */
  private fun wholeHand(note: Int, x: Float, thumbFalls: Boolean = false) {
    for (i in 0 until 8) {
      val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
      for ((finger, tip) in HandTracker.TIPS.withIndex()) {
        joints[tip * 3] = x + (finger - 1) * .02f
        joints[tip * 3 + 1] = if (i < 3) .812f else if (thumbFalls && finger == 0) .790f else .8f
        joints[tip * 3 + 2] = -.5f
      }
      hands.acceptFrame(true, true, joints)
      if (i == 2) midi.onNoteOn(note, 90, "Test piano")
      pass(20)
    }
    pass(400)
  }

  @Test fun eachKeyPressedOnItsLineSaysHowFarTheFingertipWasFromItAndWhatIsDrawnMovesToMatch() {
    atThePiano()
    // Nothing lined up yet: there is no picture to check.
    click(R.id.studioPicture)
    assertEquals(text(R.string.picture_align), status())
    assertNull(line())

    linedUp()
    val keys = span()
    val pointers = markers()
    click(R.id.studioPicture)
    assertEquals(text(R.string.picture_stop), button())
    assertEquals(text(R.string.picture_tip), status())
    assertTrue(card(), card().contains(text(R.string.picture_card)))
    // Two octaves from C3: the E above the low C first, 47 mm along, where that key's light would lie.
    val first = line()!!
    assertTrue(first.isEnabled())
    assertEquals(.047f, first.getPose().translation.x, .0005f)
    assertEquals(.805f, first.getPose().translation.y, .0005f)

    // Some other key: it is not measured, and the card says which is meant.
    press(55, .1175f)
    assertTrue(card(), card().contains(text(R.string.picture_other_key)))
    assertFalse(logged().contains("picture check: key 55"))

    // The fingertip is followed 6 mm to the right of the line as that key goes down.
    press(52, .053f)
    assertTrue(logged(), logged().contains("picture check: key 52, fingertip +6.0 mm along the keys from the line, +0.0 mm back, right finger 2"))
    assertEquals(.1645f, first.getPose().translation.x, .0005f)
    assertTrue(card(), card().contains(text(R.string.picture_card)))
    // The middle C, 4 mm to the right and 2 mm further up the key; then the A below the high C, 8 mm to the right.
    press(60, .1685f, -.502f)
    assertTrue(logged(), logged().contains("picture check: key 60, fingertip +4.0 mm along the keys from the line, +2.0 mm back"))
    assertEquals(.282f, first.getPose().translation.x, .0005f)
    press(69, .290f)
    assertTrue(logged(), logged().contains("picture check: key 69, fingertip +8.0 mm along the keys from the line"))

    // All three together, in the log, on the card and kept with the keys.
    assertTrue(logged(), logged().contains("picture check: 3 keys, fingertip on average +6.0 mm along the keys from the line (spread 4.0 mm), +0.7 mm back (spread 2.0 mm)"))
    assertTrue(card(), card().contains(text(R.string.picture_moved)))
    assertTrue(card(), card().contains(activity.getString(R.string.picture_result_right, 6, 4)))
    assertTrue(logged(), logged().contains("picture check: everything at the keys is now drawn +6.0 mm along them from where they were lined up (it was +0.0 mm)"))
    assertEquals(.006f, guide.pictureShift, .00005f)
    assertEquals(6f, guide.pictureOff!!.alongMm, .05f)
    assertFalse(first.isEnabled())
    assertFalse(logged().contains("abandoned"))

    // Then the card of the round comes back, and what is drawn at the keys is 6 mm further along them:
    // the pointers at the two Cs here, and with them the lights, the symbols and the lanes of a song.
    pass(PictureCheck.TOLD_MS + 100)
    assertEquals(text(R.string.picture_open), button())
    assertEquals(text(R.string.guide_ready), status())
    assertTrue(card(), card().contains(text(R.string.guide_card_ready)))
    val moved = markers()
    assertEquals(pointers.size, moved.size)
    for (i in pointers.indices) {
      assertEquals(pointers[i].x + .006f, moved[i].x, .0002f)
      assertEquals(pointers[i].y, moved[i].y, .0002f)
      assertEquals(pointers[i].z, moved[i].z, .0002f)
    }
    assertEquals(.006f, guide.songSpan()!!.at(28).x, .0002f)
    // The keys themselves are where they were lined up, and the hands are still checked against those.
    assertSame(keys, span())
    assertEquals(0f, hands.keyLine!!.keysFrom(48, 0f, -.5f), .001f)

    // A second check, the fingertips where they were: its lines are drawn where the fingertips are now,
    // so it finds next to nothing left over and adds that.
    pass(2500)
    click(R.id.studioPicture)
    assertEquals(.053f, line()!!.getPose().translation.x, .0005f)
    press(52, .053f)
    press(60, .1705f)
    press(69, .288f)
    assertEquals(0f, guide.pictureOff!!.alongMm, .1f)
    assertEquals(.006f, guide.pictureShift, .0002f)
    pass(PictureCheck.TOLD_MS + 100)

    // Lined up anew, what was measured against the old keys is not kept.
    getField<Button>(guide, "button").performClick()
    assertNull(guide.pictureOff)
    assertEquals(0f, guide.pictureShift, 0f)
    assertTrue(logged(), logged().contains("picture check: the keys are lined up anew, so nothing is drawn moved any more (it was +6.0 mm along the keys)"))
  }

  /** Two fingertips held 3% short of two octaves of full-sized keys: the guide is drawn on full-sized keys about the same middle. */
  @Test fun twoCsHeldALittleShortOfFullSizeGiveFullSizedKeys() {
    atThePiano()
    linedUp(.005f, .324f)
    assertEquals(1f, span()!!.keyScale, .0001f)
    assertEquals(0f, span()!!.ends.first.tip.x, .0002f)
    assertEquals(.329f, span()!!.ends.second.tip.x, .0002f)
    val said = DiagLog.shared().text().substringAfterLast("real key guide aligned between MIDI 48 and 72")
    assertTrue(said, said.lineSequence().first().contains("keys at 1.00 of full size, measured at 0.970 of full size and taken as full size"))
    // The hands are checked against the keys as taken, and the line of the check is drawn on them.
    assertEquals(0f, hands.keyLine!!.keysFrom(60, .1645f, -.5f), .01f)
    click(R.id.studioPicture)
    assertEquals(.047f, line()!!.getPose().translation.x, .0005f)
  }

  @Test fun pressesTooFarApartAreNotDrawnBy() {
    atThePiano()
    linedUp()
    val pointers = markers()
    click(R.id.studioPicture)
    // On the line, 8 mm to the right of it, on it again: the three do not agree on where the picture is.
    press(52, .047f)
    press(60, .1725f)
    press(69, .282f)
    assertTrue(logged(), logged().contains("picture check: the presses were 8.0 mm apart along the keys, too far to draw by; nothing is moved"))
    assertTrue(card(), card().contains(text(R.string.picture_unsteady)))
    assertEquals(0f, guide.pictureShift, 0f)
    pass(PictureCheck.TOLD_MS + 100)
    assertEquals(pointers, markers())
  }

  @Test fun aPressWithNoHandSeenIsAskedForAgainAndNotMeasured() {
    atThePiano()
    linedUp()
    click(R.id.studioPicture)
    // The key goes down with no hand in view at all.
    midi.onNoteOn(52, 90, "Test piano")
    pass(500)
    assertTrue(logged(), logged().contains("picture check: key 52 pressed, fingertip not read: hands not in view"))
    assertTrue(card(), card().contains(text(R.string.picture_unread)))
    assertEquals(.047f, line()!!.getPose().translation.x, .0005f)
    assertFalse(logged().contains("fingertip +"))

    // The whole hand coming down with the key, no one finger ahead of the rest and none of them on that
    // key: the index fingertip is a key along from the line. Nothing says which fingertip to read.
    pass(2500)
    wholeHand(52, .047f + .0235f)
    assertTrue(logged(), logged().contains("fingertip not read: no one finger plainly seen going down (0.0 mm, the next 0.0 mm), and no index fingertip on the key"))
    assertEquals(.047f, line()!!.getPose().translation.x, .0005f)

    // A finger plainly going down a hand's breadth from the lit key as it sounds is some other finger, not the press.
    pass(2500)
    press(52, .047f + .30f)
    assertTrue(logged(), logged().contains("fingertip not read: the finger seen going down was not at the key (+12.8 keys along)"))
    assertEquals(.047f, line()!!.getPose().translation.x, .0005f)

    // Pressed again in view with one finger, it is measured and the next key is asked for.
    pass(2500)
    press(52, .045f)
    assertTrue(logged(), logged().contains("picture check: key 52, fingertip -2.0 mm along the keys from the line"))
    assertEquals(.1645f, line()!!.getPose().translation.x, .0005f)
  }

  /**
   * As on the glasses: a key pressed slowly with the fingertip resting on it took the whole hand down,
   * and the fall named no finger (falls of 2 to 5 mm with the next finger within a millimetre), or
   * named the thumb. The index fingertip on the key is the one that was asked for, and is read.
   */
  @Test fun aSlowPressThatTakesTheWholeHandDownIsReadFromTheIndexFingertipOnTheKey() {
    atThePiano()
    linedUp()
    click(R.id.studioPicture)
    wholeHand(52, .050f)
    assertTrue(logged(), logged().contains("picture check: key 52, fingertip +3.0 mm along the keys from the line, +0.0 mm back, right finger 2, taken as the index fingertip on the key"))
    assertEquals(.1645f, line()!!.getPose().translation.x, .0005f)

    // The thumb seeming to go down furthest, with the index fingertip on the key.
    pass(2500)
    wholeHand(60, .1625f, thumbFalls = true)
    val second = logged().lines().single { "picture check: key 60, fingertip -2.0 mm along the keys from the line" in it }
    assertTrue(second, second.endsWith("right finger 2, taken as the index fingertip on the key"))

    // A finger that plainly goes down by itself is still read as that finger, by its fall.
    pass(2500)
    press(69, .288f)
    val third = logged().lines().single { "picture check: key 69, fingertip +6.0 mm along the keys from the line" in it }
    assertTrue(third, third.endsWith("right finger 2"))
  }

  @Test fun theCheckCanBeGivenUpAndThenNothingIsKept() {
    atThePiano()
    linedUp()
    val keys = span()
    click(R.id.studioPicture)
    press(52, .053f)
    click(R.id.studioPicture)
    assertTrue(logged(), logged().contains("picture check: abandoned after 1 of 3 keys, stopped by the player"))
    assertEquals(text(R.string.picture_open), button())
    assertEquals(text(R.string.picture_stopped), status())
    assertFalse(line()!!.isEnabled())
    assertNull(guide.pictureOff)
    assertSame(keys, span())
    // A note played now is a note again, not a press of the check.
    midi.onNoteOn(52, 90, "Test piano")
    pass(500)
    assertFalse(logged().contains("fingertip not read"))

    // A round begun in the middle of it gives it up too.
    click(R.id.studioPicture)
    assertTrue(line()!!.isEnabled())
    click(R.id.btnStart)
    assertTrue(logged(), logged().contains("picture check: abandoned after 0 of 3 keys, a round was begun"))
    assertFalse(line()!!.isEnabled())
    assertEquals(text(R.string.picture_open), button())
    click(R.id.btnStart)

    // And so does a minute with no key pressed.
    click(R.id.studioPicture)
    assertTrue(line()!!.isEnabled())
    pass(PictureCheck.IDLE_MS + 100)
    assertTrue(logged(), logged().contains("picture check: abandoned after 0 of 3 keys, no key was pressed for a minute"))
    assertFalse(line()!!.isEnabled())
  }
}
