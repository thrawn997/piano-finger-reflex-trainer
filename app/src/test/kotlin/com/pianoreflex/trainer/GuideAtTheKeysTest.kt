package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.xr.arcore.HandJointType
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/** The note guide lined up again from the keys themselves, and kept on them when the device moves its space. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GuideAtTheKeysTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

  /** A device where the hands are not being followed until that is asked for. */
  class HandsOffActivity : MainActivity() {
    var following = false
    var asked = 0
    override fun handsRunning() = following
    override fun startStudioHands() { asked++ }
  }

  private lateinit var controller: ActivityController<out MainActivity>
  private lateinit var activity: MainActivity
  private lateinit var clock: ShadowLooper
  private lateinit var midi: NativeMidiController.Listener
  private lateinit var hands: HandTracker
  private lateinit var guide: RealPianoGuide

  /** On the glasses, in the studio, at a real piano that is connected, with the hands being followed and no guide yet. */
  private fun atThePiano(device: Class<out MainActivity> = RealPianoGuideTest.MidiActivity::class.java) {
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    // Animations take their frames from the test's clock, so a wait is as long as it says: how soon
    // one note follows another, and how long two keys are held, is what these tests are about.
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    controller = Robolectric.buildActivity(device).setup()
    activity = controller.get()
    clock = shadowOf(Looper.getMainLooper())
    midi = getField(getField<NativeMidiController>(activity, "midi"), "listener")
    hands = getField(activity, "hands")
    click(R.id.studioSpace)
    click(R.id.studioInstrument)
    midi.onDevicesChanged(listOf("Test piano"))
    guide = getField(getField<SpatialStudio>(activity, "studio"), "guide")
  }

  private fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
  private fun status() = activity.findViewById<TextView>(R.id.studioStatus).text.toString()
  private fun text(id: Int) = activity.getString(id)
  private fun pass(millis: Long) = clock.idleFor(Duration.ofMillis(millis))
  private fun span() = getField<KeyboardSpan?>(guide, "span")
  private fun card() = getField<KeyboardPromptView?>(guide, "cardView")
  private fun session() = runBlocking { (Session.create(activity as Context) as SessionCreateSuccess).session }
  private fun markers() = getField<List<GltfModelEntity>>(guide, "markers").filter { it.isEnabled() }.map { it.getPose().translation }.sortedBy { it.x }

  /** One hand as the glasses give it, with the index fingertip at [x] along the keys; null for a hand that is not seen. */
  private fun see(right: Boolean, x: Float?, y: Float = .8f, z: Float = -.5f) {
    val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
    if (x != null) {
      val i = HandTracker.TIPS[1] * 3
      joints[i] = x
      joints[i + 1] = y
      joints[i + 2] = z
    }
    hands.handListener!!.onHand(right, x != null, joints)
  }

  /** Two keys going down [gap] ms apart, with the index fingers where they are said to be as they go down and after, held for [held] ms. */
  private fun together(lower: Int, higher: Int, left: Float?, right: Float?, gap: Long = 60, held: Long = 700) {
    see(false, left)
    see(true, right)
    midi.onNoteOn(lower, 90, "Test piano")
    pass(gap)
    midi.onNoteOn(higher, 90, "Test piano")
    see(false, left)
    see(true, right)
    pass(held)
  }

  private fun near(expected: List<Vector3>, actual: List<Vector3>) {
    assertEquals(actual.toString(), expected.size, actual.size)
    for (i in expected.indices) near(expected[i], actual[i])
  }

  private fun near(expected: Vector3, actual: Vector3) {
    assertEquals(expected.x, actual.x, .0005f)
    assertEquals(expected.y, actual.y, .0005f)
    assertEquals(expected.z, actual.z, .0005f)
  }

  @Test fun twoCsHeldAtOnceLineTheGuideUpWithNoButtonPressed() {
    atThePiano()
    assertNull(span())
    assertNull(hands.keyLine)

    // Not two Cs, not together, or not an octave or two apart: just playing, and it sounds as such.
    together(48, 71, 0f, .306f)
    together(48, 72, 0f, .329f, gap = 400)
    together(36, 72, -.1645f, .329f)
    assertNull(span())

    // A C with the left index finger and the C two octaves up with the right, held: the guide is on them.
    together(48, 72, 0f, .329f)
    assertEquals(text(R.string.guide_ready), status())
    val first = span()!!
    assertEquals(28 to 42, first.first to first.last)
    near(listOf(Vector3(0f, .818f, -.5f), Vector3(.329f, .818f, -.5f)), markers())
    assertTrue(getField<PanelEntity>(guide, "card").isEnabled())
    assertTrue(card()!!.contentDescription.toString().contains(text(R.string.guide_card_ready)))
    assertTrue(card()!!.offersStart)
    // The hands are checked against these keys, as after lining up one C at a time.
    assertEquals(0f, hands.keyLine!!.keysFrom(48, 0f, -.5f), .001f)
    assertEquals(text(R.string.guide_hide), activity.findViewById<Button>(R.id.studioGuide).text.toString())

    // The piano was nudged a centimetre. The same again puts the guide right, with no menu and no removing it first.
    together(48, 72, .01f, .339f)
    assertNotSame(first, span())
    near(listOf(Vector3(.01f, .818f, -.5f), Vector3(.339f, .818f, -.5f)), markers())
    assertEquals(text(R.string.guide_ready), status())
    // One octave will do, and either C may go down first.
    together(72, 60, .1745f, .339f)
    assertEquals(35 to 42, span()!!.first to span()!!.last)
    near(Vector3(.1745f, .818f, -.5f), markers().first())

    // The left hand is out of view: nothing is measured, and the card says what to do before going back to the round.
    val kept = span()
    see(false, null)
    midi.onNoteOn(60, 90, "Test piano")
    midi.onNoteOn(72, 90, "Test piano")
    see(true, .339f)
    // While the two are held the card says to keep holding.
    assertTrue(card()!!.contentDescription.toString().contains(text(R.string.guide_card_hold)))
    pass(700)
    assertSame(kept, span())
    assertEquals(text(R.string.guide_together_retry), status())
    assertTrue(card()!!.contentDescription.toString().contains(text(R.string.guide_card_retry)))
    pass(2700L)
    assertEquals(text(R.string.guide_ready), status())
    assertTrue(card()!!.contentDescription.toString().contains(text(R.string.guide_card_ready)))
    assertTrue(card()!!.offersStart)

    // Fingertips that are not a whole octave apart are not two Cs, whatever was played.
    together(60, 72, .25f, .339f)
    assertSame(kept, span())
    assertEquals(text(R.string.guide_together_spacing), status())
    pass(2700L)

    // A third note straight after: that is playing, and it passes without a word.
    midi.onNoteOn(60, 90, "Test piano")
    midi.onNoteOn(72, 90, "Test piano")
    see(false, .1745f)
    see(true, .339f)
    pass(100)
    midi.onNoteOn(64, 90, "Test piano")
    pass(900)
    assertSame(kept, span())
    assertEquals(text(R.string.guide_ready), status())
    assertTrue(card()!!.contentDescription.toString().contains(text(R.string.guide_card_ready)))

    // In a round the two Cs are answers like any other notes.
    click(R.id.btnStart)
    assertTrue(getField<PracticeRound>(activity, "practice").running)
    together(60, 72, .1845f, .349f)
    assertSame(kept, span())
    assertTrue(getField<Int>(getField<Any>(activity, "round"), "done") + getField<Int>(getField<Any>(activity, "round"), "misses") >= 1)
    click(R.id.btnStart)
    assertFalse(getField<PracticeRound>(activity, "practice").running)

    // A guide the player removed comes back the same way: holding two Cs is asking for one.
    click(R.id.studioGuide)
    assertNull(span())
    assertTrue(activity.studioHost().guideDismissed())
    together(48, 72, 0f, .329f)
    assertEquals(28 to 42, span()!!.first to span()!!.last)
    assertFalse(activity.studioHost().guideDismissed())
    controller.pause().stop().destroy()
  }

  private fun songs() = getField<SpatialSongs>(getField<SpatialStudio>(activity, "studio"), "songs")
  private fun song() = getField<SongRun?>(songs(), "run")
  private fun lanes() = getField<SongRunway>(songs(), "runway").stage
  private fun wheel() = getField<SongCarousel>(songs(), "wheel")
  private fun ode() = SongChart.library.single { it.title == "Ode to Joy" }
  /** A song against the clock waits for a key before it counts in: any key, played here. */
  private fun countIn() {
    if (getField<Boolean>(songs(), "armed")) songs().press(62, android.os.SystemClock.elapsedRealtime())
  }
  /** The Songs button until Songs are closed: from a song it goes to the wheel of songs first. */
  private fun closeSongs() {
    click(R.id.studioSongs)
    if (songs().active) click(R.id.studioSongs)
    assertFalse(songs().active)
  }

  @Test fun twoCsHeldAgainAreAveragedAndTheCardSaysWhenThatIsEnough() {
    atThePiano()
    fun said() = card()!!.contentDescription.toString()
    fun holds(count: Int) = activity.getString(R.string.guide_card_holds, count).replace('\n', ' ')
    together(48, 72, 0f, .329f)
    pass(1500)
    // Nothing was moved, but the fingertips are seen a little off this time.
    together(48, 72, .006f, .335f)
    near(listOf(Vector3(.003f, .818f, -.5f), Vector3(.332f, .818f, -.5f)), markers())
    assertTrue(said(), text(R.string.guide_card_better) in said() && holds(2) in said())
    assertTrue(card()!!.offersStart)
    assertTrue("by the middle of 2 holds, this one 3 mm from it" in DiagLog.shared().text())
    pass(1500)
    together(48, 72, 0f, .329f)
    pass(1500)
    together(48, 72, .002f, .331f)
    near(listOf(Vector3(.002f, .818f, -.5f), Vector3(.331f, .818f, -.5f)), markers())
    assertTrue(said(), text(R.string.guide_card_best) in said() && holds(4) in said())
    // A round goes by, and the next hold is the first of its own.
    click(R.id.btnStart)
    pass(200)
    click(R.id.btnStart)
    pass(1500)
    together(48, 72, .006f, .335f)
    near(listOf(Vector3(.006f, .818f, -.5f), Vector3(.335f, .818f, -.5f)), markers())
    assertFalse(said(), holds(2) in said())
  }

  @Test fun twoCsHeldAgainWhileASongIsOpenAreAveragedToo() {
    atThePiano()
    together(48, 72, 0f, .329f)
    songs().start(ode(), SongPace.PRACTICE)
    clock.idle()
    countIn()
    // The lanes look a little off, and the fingertips are seen a little off in the other direction.
    for ((seen, middle) in listOf(.006f to .003f, .003f to .003f, -.005f to .001f)) {
      together(48, 72, seen, seen + .329f)
      clock.idle()
      near(Vector3(middle, .8f, -.5f), span()!!.ends.first.tip)
      countIn()
      assertTrue(songs().active)
      assertEquals(.1645f + middle, lanes().getPose().translation.x, .0005f)
    }
    assertTrue("by the middle of 4 holds, this one 6 mm from it" in DiagLog.shared().text())
  }

  @Test fun anOctaveInTheScoreIsPlayedEvenWhenBothIndexFingersHoldIt() {
    atThePiano()
    together(48, 72, 0f, .329f)
    val measured = span()
    val chart = SongChart("octaves", "Octaves", "Test", 80, leftBars = "C4 D4", rightBars = "C4 D4")
    songs().start(chart, SongPace.STEP)
    clock.idle()
    val run = song()!!
    pass(run.firstBeat - android.os.SystemClock.elapsedRealtime())
    together(run.baseMidi, run.baseMidi + 12, 0f, .1645f)
    assertSame(run, song())
    assertSame(measured, span())
    assertEquals(2, run.matched)
    assertEquals(0, run.extra)
    controller.pause().stop().destroy()
  }

  @Test fun twoCsHeldDuringASongLineTheKeysUpAgainAndTheSongStartsOverOnThem() {
    atThePiano()
    together(48, 72, 0f, .329f)
    val before = span()
    songs().start(SongTake(ode(), SongPace.PRACTICE.at(90)))
    clock.idle()
    countIn()
    val first = song()!!
    assertTrue(songs().active)
    // Two octaves were lined up: the melody is given the C in the middle, under the card.
    assertEquals(60, first.baseMidi)
    assertEquals(.1645f, lanes().getPose().translation.x, .0005f)
    assertFalse(getField<PanelEntity>(guide, "card").isEnabled())
    // Notes of the song are the song's, two Cs or not, when they do not come together.
    pass(first.firstBeat - android.os.SystemClock.elapsedRealtime())
    together(60, 72, .1645f, .329f, gap = 400)
    assertSame(first, song())
    assertSame(before, span())

    // The piano has been pushed two centimetres along, and the lanes are off the keys. Both Cs, held, in the middle of the song.
    together(48, 72, .02f, .349f)
    clock.idle()
    assertNotSame(before, span())
    near(Vector3(.02f, .8f, -.5f), span()!!.ends.first.tip)
    // The song has started over, as fast as it was being played, on the keys where they are now.
    countIn()
    val second = song()!!
    assertNotSame(first, second)
    assertTrue(songs().active)
    assertSame(first.chart, second.chart)
    assertEquals(86, first.bpm)
    assertEquals(86, second.bpm)
    assertEquals(0, second.matched)
    assertEquals(.1845f, lanes().getPose().translation.x, .0005f)
    assertSame(session().scene.activitySpace, lanes().parent)
    assertFalse(getField<PanelEntity>(guide, "card").isEnabled())
    assertTrue(DiagLog.shared().text().contains("two Cs held during Ode to Joy"))

    // The melody's own C with another C caught beside it, and no left index finger anywhere near: that is
    // playing. The song goes on, and the keys stay where they were measured.
    val measured = span()
    see(false, null)
    see(true, .349f)
    midi.onNoteOn(60, 90, "Test piano")
    midi.onNoteOn(72, 90, "Test piano")
    pass(700)
    assertSame(second, song())
    assertTrue(songs().active)
    assertSame(measured, span())
    assertTrue(DiagLog.shared().text().contains("two Cs during Ode to Joy taken as playing"))
    // The same with both index fingers in view, but a hand's width apart and not two octaves.
    together(48, 72, .02f, .12f)
    assertSame(second, song())
    assertSame(measured, span())

    // Losing a hand during a possible hold leaves the same playing session on the same keys.
    see(false, .02f)
    see(true, .349f)
    midi.onNoteOn(48, 90, "Test piano")
    midi.onNoteOn(72, 90, "Test piano")
    see(false, null)
    pass(700)
    assertTrue(songs().active)
    assertSame(second, song())
    assertSame(measured, span())
    assertEquals(.1845f, lanes().getPose().translation.x, .0005f)

    // Another key before the hold completes cancels the gesture. Scoring continues without a gap.
    pass((second.firstBeat - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
    see(false, .02f)
    see(true, .349f)
    midi.onNoteOn(48, 90, "Test piano")
    midi.onNoteOn(72, 90, "Test piano")
    pass(120)
    assertTrue(songs().active)
    val beforeThird = second.matched + second.extra
    midi.onNoteOn(64, 90, "Test piano")
    pass(700)
    assertTrue(songs().active)
    assertSame(second, song())
    assertEquals(beforeThird + 1, second.matched + second.extra)
    assertSame(measured, span())

    // Releasing either C cancels the gesture even if the tracked fingertips still look stationary.
    for (released in listOf(48, 72)) {
      together(48, 72, .02f, .349f, held = 120)
      midi.onNoteOff(released, "Test piano", android.os.SystemClock.elapsedRealtime())
      pass(700)
      assertSame(second, song())
      assertSame(measured, span())
    }

    // A subsequent intentional hold still works and starts the song only once.
    together(48, 72, .04f, .369f)
    clock.idle()
    assertTrue(songs().active)
    near(Vector3(.04f, .8f, -.5f), span()!!.ends.first.tip)
    val third = song()!!
    assertNotSame(second, third)
    assertEquals(.2045f, lanes().getPose().translation.x, .0005f)
    pass(RealPianoGuide.TOLD_MS)
    assertSame(third, song())

    // Stopped by the player, the song gives way to the wheel of songs, on the same keys. Two Cs held
    // there line the keys up just the same, and it is the wheel that comes back where they are now.
    click(R.id.studioSongs)
    assertTrue(songs().active && wheel().open)
    assertNull(song())
    assertEquals(.2045f, lanes().getPose().translation.x, .0005f)
    together(48, 72, 0f, .329f)
    clock.idle()
    near(Vector3(0f, .8f, -.5f), span()!!.ends.first.tip)
    assertTrue(songs().active && wheel().open)
    assertNull(song())
    assertEquals(.1645f, lanes().getPose().translation.x, .0005f)
    assertEquals(text(R.string.song_browse), status())
    assertTrue(DiagLog.shared().text().contains("two Cs held during the choosing of a song"))
    assertTrue(DiagLog.shared().text().contains("keys lined up: opening the songs"))
    // Two Cs tried over at the wheel with one finger, the other hand out of sight, are only being played.
    val chosen = span()
    see(false, null)
    see(true, .329f)
    midi.onNoteOn(60, 90, "Test piano")
    midi.onNoteOn(72, 90, "Test piano")
    pass(700)
    assertSame(chosen, span())
    assertTrue(songs().active && wheel().open)
    assertTrue(DiagLog.shared().text().contains("two Cs during the choosing of a song taken as playing"))

    // Closed by the player, Songs stay closed: lining up afterwards is only lining up.
    click(R.id.studioSongs)
    assertFalse(songs().active)
    together(48, 72, .02f, .349f)
    clock.idle()
    assertFalse(songs().active)
    assertEquals(text(R.string.guide_ready), status())
    controller.pause().stop().destroy()
  }

  @Test fun aSongChosenBeforeTheKeysAreLinedUpStartsByItselfOnceTheyAre() {
    atThePiano()
    assertNull(span())
    songs().start(ode(), SongPace.STEP)
    clock.idle()
    assertFalse(songs().active)
    assertEquals(text(R.string.song_align), status())
    together(48, 60, 0f, .1645f)
    clock.idle()
    assertTrue(songs().active)
    val playing = song()!!
    assertEquals(48, playing.baseMidi)
    assertTrue(playing.waits)
    assertEquals(0f, lanes().getPose().translation.x, .0005f)

    // The same for Songs opened with no song yet: the wheel opens by itself once the keys are found.
    closeSongs()
    click(R.id.studioGuide)
    assertNull(span())
    click(R.id.studioSongs)
    assertFalse(songs().active)
    assertEquals(text(R.string.song_align), status())
    together(48, 60, 0f, .1645f)
    clock.idle()
    assertTrue(songs().active && wheel().open)
    assertNull(song())
    assertEquals(text(R.string.song_browse), status())

    // Chosen, then a round started instead: the song has been passed over, and lining up later does not bring it back.
    closeSongs()
    click(R.id.studioGuide)
    assertNull(span())
    songs().start(ode(), SongPace.FULL)
    clock.idle()
    assertFalse(songs().active)
    click(R.id.btnStart)
    click(R.id.btnStart)
    together(48, 60, 0f, .1645f)
    clock.idle()
    assertNotNull(span())
    assertFalse(songs().active)
    controller.pause().stop().destroy()
  }

  @Test fun aSongChosenWithTheHandsNotFollowedHasThemFollowedAndSaysSoIfTheyCannotBe() {
    atThePiano(HandsOffActivity::class.java)
    val device = activity as HandsOffActivity
    val studio = getField<SpatialStudio>(activity, "studio")
    assertNull(span())
    // Two Cs can only be measured on fingertips. Choosing the song is what starts them being followed.
    val asked = device.asked
    songs().start(ode(), SongPace.STEP)
    clock.idle()
    assertEquals(asked + 1, device.asked)
    assertFalse(songs().active)
    assertEquals(text(R.string.song_align), status())
    // The tracker starting up says nothing against the song.
    studio.onHandsStatus(text(R.string.hands_starting), false)
    assertEquals(text(R.string.song_align), status())
    device.following = true
    together(48, 60, 0f, .1645f)
    clock.idle()
    assertTrue(songs().active)
    assertEquals(48, song()!!.baseMidi)

    // Chosen again with no guide and no hands, and this time they cannot be followed: the promise of
    // starting on two Cs is taken back, and the song is not left to start later out of nowhere.
    closeSongs()
    click(R.id.studioGuide)
    assertNull(span())
    device.following = false
    songs().start(ode(), SongPace.STEP)
    clock.idle()
    assertEquals(asked + 2, device.asked)
    assertEquals(text(R.string.song_align), status())
    studio.onHandsStatus(text(R.string.hands_denied), false)
    assertEquals(text(R.string.song_hands), status())
    device.following = true
    together(48, 60, 0f, .1645f)
    clock.idle()
    assertNotNull(span())
    assertFalse(songs().active)
    controller.pause().stop().destroy()
  }

  @Test fun twoCsTogetherWhileLiningUpOneAtATimeDoTheWholeJob() {
    atThePiano()
    click(R.id.studioGuide)
    assertEquals(text(R.string.guide_first), status())
    together(48, 72, 0f, .329f)
    assertEquals(text(R.string.guide_ready), status())
    assertEquals(28 to 42, span()!!.first to span()!!.last)
    near(listOf(Vector3(0f, .818f, -.5f), Vector3(.329f, .818f, -.5f)), markers())
    assertFalse(getField<Boolean>(guide, "aligning"))
    controller.pause().stop().destroy()
  }

  @Test fun theGuideIsDrawnOnTheKeysAgainWhenTheDeviceMovesItsSpace() {
    atThePiano()
    together(48, 72, 0f, .329f)
    val session = runBlocking { (Session.create(activity as Context) as SessionCreateSuccess).session }
    val panel = getField<PanelEntity>(guide, "card")
    val cardAt = panel.getPose().translation
    near(listOf(Vector3(0f, .818f, -.5f), Vector3(.329f, .818f, -.5f)), markers())

    // Where the space the hands are followed in lies in the one the guide is drawn in, as the device has it.
    val perception = callInstanceMethod<Any>(session.scene.perceptionSpace, "getRtScenePose\$scenecore")
    val drawing = callInstanceMethod<Any>(session.scene.activitySpace, "getRtEntity")
    fun move(to: Vector3) = callInstanceMethod<Unit>(perception, "setActivitySpacePose", ClassParameter.from(Pose::class.java, Pose(to, Quaternion.Identity)))
    fun logged() = DiagLog.shared().text().lines().count { "moved against the one the keys were measured in" in it }
    val before = logged()

    // The player walked off and came back, and the device has put its space 20 cm along and 10 cm back. It says so.
    move(Vector3(.2f, 0f, .1f))
    callInstanceMethod<Unit>(drawing, "onOriginChanged")
    // A moment has to pass for the word to arrive: with nothing else due in the looper, idling it at once does not bring it.
    pass(20)
    val moved = Vector3(.2f, 0f, .1f)
    near(listOf(Vector3(0f, .818f, -.5f) + moved, Vector3(.329f, .818f, -.5f) + moved), markers())
    near(cardAt + moved, panel.getPose().translation)
    assertEquals(before + 1, logged())

    // It moves again without a word from the device: the guide notices for itself within a second or so.
    val further = Vector3(.2f, .05f, .1f)
    move(further)
    pass(1100)
    near(Vector3(0f, .818f, -.5f) + further, markers().first())
    near(cardAt + further, panel.getPose().translation)
    assertEquals(before + 2, logged())

    // A millimetre is the device's own unsteadiness, and nothing is drawn again for it.
    move(further + Vector3(.001f, 0f, 0f))
    pass(1100)
    near(Vector3(0f, .818f, -.5f) + further, markers().first())
    assertEquals(before + 2, logged())

    // It moved while the guide was out of sight on the virtual piano: back in view, the guide is on the keys.
    click(R.id.studioInstrument)
    val away = Vector3(-.3f, 0f, 0f)
    move(away)
    pass(1100)
    click(R.id.studioInstrument)
    near(listOf(Vector3(0f, .818f, -.5f) + away, Vector3(.329f, .818f, -.5f) + away), markers())
    near(cardAt + away, panel.getPose().translation)
    assertEquals(before + 3, logged())

    // The keys themselves are still where the hands are followed: nothing about the finger check has moved.
    assertEquals(0f, hands.keyLine!!.keysFrom(48, 0f, -.5f), .001f)
    // And a key played now is lit where the keys are drawn.
    midi.onNoteOn(60, 90, "Test piano")
    clock.idle()
    val lit = session.scene.activitySpace.children.filterIsInstance<GltfModelEntity>().filter { it.isEnabled() }.map { it.getPose().translation }
    assertTrue(lit.toString(), lit.any { kotlin.math.abs(it.x - (.1645f + away.x)) < .0005f })
    controller.pause().stop().destroy()
  }

  @Test fun theCardAtTheKeysSaysHowTheRoundIsGoingAndHowItWent() {
    atThePiano()
    together(48, 72, 0f, .329f)
    assertNotNull(span())
    pass(1500)
    card()!!.performClick()
    clock.idle()
    assertTrue(activity.studioHost().roundRunning())
    // Whatever is asked for, its key an octave above the lower C is played. The gauge is there from the first answer.
    fun right() = 60 + listOf(0, 2, 4, 5, 7, 9, 11)["CDEFGAB".indexOf(getField<PracticeRound>(activity, "practice").curNote)]
    val studio = getField<SpatialStudio>(activity, "studio")
    repeat(4) {
      pass(700)
      midi.onNoteOn(right(), 90, "Test piano")
      pass(900)
    }
    assertTrue(card()!!.momentumShown >= 0)
    // Something won is said along the bottom, in the place of the bar, for long enough to read.
    studio.guideCoach(8, 8, "New best on G")
    assertEquals("New best on G", card()!!.cheerShown)
    assertEquals(8, card()!!.momentumShown)
    pass(KeyboardPromptView.CAUTION_MS + 100)
    assertNull(card()!!.cheerShown)
    // A wrong key costs two notches of what the round has really built, which is what the gauge then shows.
    val built = getField<Int>(getField<Any>(activity, "round"), "momentum")
    assertEquals(4, built)
    pass(700)
    // (The white key next to it.)
    midi.onNoteOn(right() + (if (getField<PracticeRound>(activity, "practice").curNote in listOf("E", "B")) 1 else 2), 90, "Test piano")
    pass(300)
    assertEquals(built - 2, card()!!.momentumShown)

    // Stopped, the card is the way back in and says how the round went: the average, how many were right, and what to do next.
    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    assertFalse(activity.studioHost().roundRunning())
    val recap = activity.studioHost().roundSummary()!!
    assertTrue(recap[0], recap[0].contains("average"))
    assertTrue(recap[1], recap[1].contains("% right"))
    assertTrue(recap[1], recap[1].contains("go again"))
    assertEquals(2, recap[1].split('\n').size)
    assertTrue(card()!!.contentDescription.toString(), card()!!.contentDescription.contains("% right"))
    assertEquals(-1, card()!!.momentumShown)
    controller.pause().stop().destroy()
  }

  @Test fun thePanelsAtThePianoLeanToFaceTheHeadButNotWhileARoundIsPlayed() {
    try {
      atThePiano()
      together(48, 72, 0f, .329f)
      val keys = span()!!
      pass(1500)
      val lean = getField<HeadLean>(getField<SpatialStudio>(activity, "studio"), "headLean")
      val stand = keys.standPose.translation
      val usual = keys.standPose.rotation
      val cardPanel = getField<PanelEntity>(guide, "card")
      val before = cardPanel.getPose().rotation
      // A head in the usual place, 45 degrees up from the console: nothing moves.
      var t = 10_000L
      repeat(80) { t += 40L; lean.head(stand + Vector3(0f, .40f, .40f), t) }
      assertEquals(KeyboardSpan.LEAN, PanelLean.degrees, 0f)
      // A player who stands is far higher. Once that has been seen for a while, what is at the keys leans further back.
      repeat(200) { t += 40L; lean.head(stand + Vector3(0f, .80f, .40f), t) }
      // (To within the step it is turned in: it is not moved for less.)
      assertEquals(63.4f, PanelLean.degrees, HeadLean.STEP)
      assertTrue(PanelLean.degrees > 55f)
      assertNotEquals(usual, span()!!.standPose.rotation)
      assertNotEquals(before, cardPanel.getPose().rotation)
      // The symbols above a played key stay as they were drawn.
      assertEquals(KeyboardSpan.facingAt(Vector3(1f, 0f, 0f), KeyboardSpan.LEAN), keys.strikePose(60)!!.rotation)

      // In a round nothing that is being read is turned, wherever the head goes.
      card()!!.performClick()
      clock.idle()
      assertTrue(activity.studioHost().roundRunning())
      val held = PanelLean.degrees
      repeat(300) { t += 40L; lean.head(stand + Vector3(0f, .30f, .60f), t) }
      assertEquals(held, PanelLean.degrees, 0f)
      activity.findViewById<Button>(R.id.btnStart).performClick()
      clock.idle()
      t += 40L
      lean.head(stand + Vector3(0f, .30f, .60f), t)
      assertEquals(26.6f, PanelLean.degrees, HeadLean.STEP)

      // Time-based smoothing converges similarly across 30 Hz and 90 Hz over the same duration.
      lean.stop()
      PanelLean.degrees = KeyboardSpan.LEAN
      t = 20_000L
      lean.head(stand + Vector3(0f, .40f, .40f), t)
      repeat(150) { t += 33L; lean.head(stand + Vector3(0f, .80f, .40f), t) }
      val avg30 = getField<Float>(lean, "average")
      lean.stop()
      PanelLean.degrees = KeyboardSpan.LEAN
      t = 30_000L
      lean.head(stand + Vector3(0f, .40f, .40f), t)
      repeat(450) { t += 11L; lean.head(stand + Vector3(0f, .80f, .40f), t) }
      val avg90 = getField<Float>(lean, "average")
      assertEquals(avg30, avg90, 0.5f)

      // Never past what can be read, and nothing at all from a head that is not in front of and above the keys.
      assertNull(PanelLean.toFace(stand + Vector3(0f, 0f, .4f), stand))
      assertNull(PanelLean.toFace(stand + Vector3(0f, .4f, -.4f), stand, keys.standBack))
      assertEquals(PanelLean.MOST, PanelLean.toFace(stand + Vector3(0f, 2f, .06f), stand)!!, 0f)
      controller.pause().stop().destroy()
    } finally {
      PanelLean.degrees = KeyboardSpan.LEAN
    }
  }

  @Test fun headLeanKeepsWindowVisibleWhilePermissionPromptIsUp() {
    RuntimeEnvironment.getApplication().getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
      .edit().remove("headAsked").commit()
    atThePiano()
    together(48, 72, 0f, .329f)
    val studio = getField<SpatialStudio>(activity, "studio")
    val lean = getField<HeadLean>(studio, "headLean")
    assertTrue(lean.asking)
    assertFalse(getField<Boolean>(studio, "panelHidden"))
    controller.pause().stop().destroy()
  }

  @Test fun headLeanFollowsWhenPermittedAndResetsWhenSwitchedOff() {
    try {
      shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(HeadLean.PERMISSION)
      atThePiano()
      together(48, 72, 0f, .329f)
      pass(100)
      val studio = getField<SpatialStudio>(activity, "studio")
      val lean = getField<HeadLean>(studio, "headLean")
      // Coming into the studio is busy enough: the device is asked for the head once that has settled.
      assertEquals("waiting while the studio settles", lean.state)
      pass(PianoStrikeEffects.QUIET_MS)
      assertEquals("following", lean.state)
      assertTrue(DiagLog.shared().text().contains("the head: asking the device to say where it is"))
      val stand = span()!!.standPose.translation
      var t = 10_000L
      repeat(200) { t += 40L; lean.head(stand + Vector3(0f, .80f, .40f), t) }
      assertTrue(PanelLean.degrees > 55f)

      val group = activity.findViewById<android.widget.LinearLayout>(R.id.groupPractice)
      val row = (0 until group.childCount).map { group.getChildAt(it) }
        .single { it.findViewById<TextView>(R.id.rowTitle)?.text?.toString() == activity.getString(R.string.pref_head_lean) }
      row.performClick()
      clock.idle()
      assertFalse(activity.studioHost().headLean())
      assertEquals("off", lean.state)
      assertEquals(KeyboardSpan.LEAN, PanelLean.degrees, 0f)
      controller.pause()
      clock.idle()
      val studioSession = getField<Session>(studio, "session")
      val device = callInstanceMethod<List<Any>>(studioSession, "getRuntimes")
        .filterIsInstance<androidx.xr.arcore.testing.FakePerceptionRuntime>().singleOrNull()
      if (device?.state == androidx.xr.arcore.testing.FakePerceptionRuntime.State.RESUMED) device.pause()
      controller.stop().destroy()
    } finally {
      PanelLean.degrees = KeyboardSpan.LEAN
    }
  }

  @Test fun cardCarriesMomentumBetweenRoundsClearsStaleCheerAndCompletesRunsTrail() {
    atThePiano()
    together(48, 72, 0f, .329f)
    click(R.id.btnStart)
    val note = getField<PracticeRound>(activity, "practice").curNote
    val semi = listOf("C", "D", "E", "F", "G", "A", "B").indexOf(note)
    pass(120)
    midi.onNoteOn(StudioKeys.semitoneOfWhite(semi), 90, "Test piano")
    clock.idle()
    assertEquals(1, card()!!.momentumShown)

    click(R.id.btnStart)
    assertFalse(activity.studioHost().roundRunning())
    assertEquals(-1, card()!!.momentumShown)

    click(R.id.btnStart)
    assertEquals(1, card()!!.momentumShown)

    card()!!.cheer("New best on C")
    assertEquals("New best on C", card()!!.cheerShown)
    click(R.id.btnStart)
    assertNull(card()!!.cheerShown)

    val view = card()!!
    view.display(KeyboardPrompt("C", "Right hand", "1 · Thumb", KeyboardPrompt.RIGHT, 1, "Thumb", 8, RunJudge.Way.WHOLE))
    assertFalse(getField<Boolean>(view, "stepComplete"))
    view.right()
    assertTrue(getField<Boolean>(view, "stepComplete"))
    view.display(KeyboardPrompt("D", "Right hand", "2 · Index", KeyboardPrompt.RIGHT, 2, "Index", 0, RunJudge.Way.WHOLE))
    assertFalse(getField<Boolean>(view, "stepComplete"))
    controller.pause().stop().destroy()
  }

  @Test fun afterASlipInARunTheKeyItGoesBackToIsShownAndTheCardSaysSo() {
    atThePiano()
    together(48, 72, 0f, .329f)
    setField(activity, "lettersOnly", false)
    setField(activity, "runs", true)
    click(R.id.btnStart)
    val round = getField<PracticeRound>(activity, "practice")
    fun ask(note: String, right: Boolean) {
      round.curNote = note
      round.curRight = right
      round.run.reset()
      getField<SpatialStudio>(activity, "studio").updateCue()
    }
    fun play(vararg notes: Int) = notes.forEach { midi.onNoteOn(it, 90, "Test piano"); pass(150) }
    fun said() = card()!!.contentDescription.toString()
    fun shown() = getField<WantedKey>(guide, "wanted").midi

    ask("C", true)
    pass(300)
    assertTrue(said(), said().startsWith(text(R.string.run_right)))
    assertEquals("where to begin is for the player to find", -1, shown())
    // From the D over middle C. The C beside it is lit.
    play(62, 64, 65)
    assertEquals(activity.getString(R.string.run_back, "C"), said().substringBefore(","))
    assertEquals(60, shown())
    assertEquals("and nothing else points at a key", emptyList<Vector3>(), markers())
    // Begun from there, the light is out and the card is on the way again.
    play(60)
    assertEquals(-1, shown())
    assertTrue(said(), said().startsWith(text(R.string.run_right)))

    // Wrong further on: back to the C it was begun on, wherever the hand is by now.
    play(62, 64, 67, 71, 74)
    assertEquals(60, shown())
    // The device moves its space, and the light goes where the keys are drawn now.
    val stage = getField<KeyStage>(getField(guide, "wanted"), "stage")
    val before = stage.entity.getPose().translation
    val moved = Vector3(.10f, .02f, -.05f)
    val perception = callInstanceMethod<Any>(session().scene.perceptionSpace, "getRtScenePose\$scenecore")
    callInstanceMethod<Unit>(perception, "setActivitySpacePose", ClassParameter.from(Pose::class.java, Pose(moved, Quaternion.Identity)))
    pass(1100)
    near(before + moved, stage.entity.getPose().translation)
    assertEquals(60, shown())

    // The left hand goes down from its key. There is room for that under the lowest C that was held, but none under the lowest of a piano.
    ask("C", false)
    pass(300)
    assertEquals(-1, shown())
    play(47)
    assertEquals(48, shown())
    ask("C", false)
    play(38)
    assertEquals(48, shown())
    // Out of sight, and back.
    getField<RealPianoGuide>(getField<SpatialStudio>(activity, "studio"), "guide").run {
      show(false)
      assertEquals(-1, shown())
      show(true)
      assertEquals(48, shown())
    }
    click(R.id.btnStart)
    assertEquals("the round is over", -1, shown())
    controller.pause().stop().destroy()
  }

  @Test fun masterySlabsLightAlignedKeysBetweenRoundsAndRespectSettingsToggle() {
    atThePiano()
    pass(1500)
    val mode = callInstanceMethod<Int>(activity, "mode")
    val history = getField<MutableList<TrainerAudioStore.Rep>>(activity, "history")
    val now = System.currentTimeMillis()
    listOf("C" to 2600, "D" to 1600, "E" to 1000, "F" to 700).forEach { (note, ms) ->
      repeat(Progress.MIN_SAMPLES) { history.add(TrainerAudioStore.Rep(now - it * 1000L, true, mode, note, ms, true)) }
    }
    together(48, 72, 0f, .329f)
    val shown = getField<List<GltfModelEntity>>(guide, "shownMastery")
    assertTrue(shown.size >= 8)
    assertTrue(shown.all { it.isEnabled() })

    click(R.id.btnStart)
    assertTrue(shown.isEmpty())
    click(R.id.btnStart)
    assertTrue(shown.size >= 8)

    val group = activity.findViewById<android.widget.LinearLayout>(R.id.groupPractice)
    val row = (0 until group.childCount).map { group.getChildAt(it) }
      .single { it.findViewById<TextView>(R.id.rowTitle)?.text?.toString() == activity.getString(R.string.pref_mastery_glow) }
    row.performClick()
    clock.idle()
    assertFalse(activity.studioHost().masteryGlow())
    assertTrue(shown.isEmpty())
    row.performClick()
    clock.idle()
    assertTrue(activity.studioHost().masteryGlow())
    assertTrue(shown.size >= 8)
    controller.pause().stop().destroy()
  }

  @Test fun sprintSixtyCountsDownAndSavesBestWhenExpired() {
    val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
    prefs.edit().putInt("roundLength", MainActivity.SPRINT_60).commit()
    atThePiano()
    together(48, 72, 0f, .329f)
    click(R.id.btnStart)
    assertEquals(MainActivity.SPRINT_60, activity.studioHost().roundLength())
    assertEquals(60, activity.studioHost().sprintLeftSeconds())
    assertEquals(60, getField<Int>(card()!!, "sprintTotal"))
    assertEquals(60, getField<Int>(card()!!, "sprintLeft"))

    val whites = listOf("C", "D", "E", "F", "G", "A", "B")
    repeat(Progress.MIN_SAMPLES) {
      val note = getField<PracticeRound>(activity, "practice").curNote
      val semi = StudioKeys.semitoneOfWhite(whites.indexOf(note))
      pass(150)
      midi.onNoteOn(semi, 90, "Test piano")
      pass(600)
    }
    pass(10_000L)
    assertTrue(activity.studioHost().roundRunning())
    val left = activity.studioHost().sprintLeftSeconds()
    assertTrue("expected sprint left <= 50, was $left", left in 1..50)
    assertEquals(left, getField<Int>(card()!!, "sprintLeft"))

    pass(52_000L)
    assertFalse(activity.studioHost().roundRunning())
    assertEquals(0, activity.studioHost().sprintLeftSeconds())
    assertTrue(prefs.getInt("sprintBest" + callInstanceMethod<Int>(activity, "mode"), 0) >= Progress.MIN_SAMPLES)
    val summary = activity.studioHost().roundSummary()!!
    assertTrue(summary[0], summary[0].contains("60s"))
    controller.pause().stop().destroy()
  }
}
