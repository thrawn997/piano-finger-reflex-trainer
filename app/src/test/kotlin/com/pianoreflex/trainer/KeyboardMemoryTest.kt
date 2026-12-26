package com.pianoreflex.trainer

import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.xr.arcore.Anchor
import androidx.xr.arcore.runtime.TrackingState
import androidx.xr.arcore.testing.FakePerceptionRuntime
import androidx.xr.arcore.testing.FakeRuntimeAnchor
import androidx.xr.runtime.AnchorPersistenceMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.scene
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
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
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter.from
import org.robolectric.util.ReflectionHelpers.getField

/** The player's own keyboard, found again the next time by a place the device keeps in the room; and whose piano the studio opens on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeyboardMemoryTest {
  private class Studio(connected: Boolean = true) {
    val controller = kotlin.run {
      ShadowChoreographer.setPaused(true)
      ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
      shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
      Robolectric.buildActivity(MainActivity::class.java).setup()
    }
    val activity: MainActivity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val studio = getField<SpatialStudio>(activity, "studio")
    val session get() = getField<Session>(studio, "session")
    val memory get() = getField<KeyboardMemory>(studio, "memory")
    val guide get() = getField<RealPianoGuide>(studio, "guide")
    val own get() = getField<Boolean>(studio, "realPiano")
    val window get() = session.scene.mainPanelEntity
    val kept: android.content.SharedPreferences get() = activity.getSharedPreferences("keys", Context.MODE_PRIVATE)
    val settings get() = getField<android.content.SharedPreferences>(activity, "prefs")
    val status get() = activity.findViewById<TextView>(R.id.studioStatus).text.toString()
    val piano get() = activity.findViewById<Button>(R.id.studioInstrument).text.toString()
    fun text(id: Int) = activity.getString(id)
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    /** The device's own view of the room, which in these tests looks again only when it is told to. */
    val device get() = ReflectionHelpers.callInstanceMethod<List<Any>>(session, "getRuntimes").filterIsInstance<FakePerceptionRuntime>().single()
    /** The places the device has in hand, as the device has them. */
    val places get() = device.perceptionManager.anchors.filterIsInstance<FakeRuntimeAnchor>()
    val log get() = DiagLog.shared().text()
    fun refresh() { ReflectionHelpers.callInstanceMethod<Unit>(studio, "refresh"); clock.idle() }
    /** Time passes with the device not looking at the room. */
    fun rest(ms: Long) {
      ShadowSystemClock.advanceBy(Duration.ofMillis(ms))
      clock.idle()
    }
    private val looking get() = getField<Boolean>(session, "isConfigured") && device.state == FakePerceptionRuntime.State.RESUMED
    private fun await(what: String, done: () -> Boolean) {
      val until = System.nanoTime() + 10_000_000_000L
      while (!done()) {
        if (System.nanoTime() > until) fail("waited ten seconds for $what")
        Thread.sleep(2)
        clock.idle()
      }
    }
    /** The device looks at the room once more, and whatever was waiting on what it sees hears of it. */
    fun look() {
      if (!looking) return
      val before = session.state.value.timeMark
      device.timeSource += 20.milliseconds
      device.allowOneMoreCallToUpdate()
      await("the device to look at the room") { session.state.value.timeMark != before }
      clock.idle()
    }
    fun pass(ms: Long) {
      rest(ms)
      look()
    }
    /**
     * The app is closed. These fakes do not finish pausing a device that was in the middle of a look at
     * the room, and then refuse to be closed: so the pause they left undone is done for them.
     */
    fun close() {
      controller.pause()
      clock.idle()
      if (device.state == FakePerceptionRuntime.State.RESUMED) device.pause()
      controller.stop().destroy()
    }
    fun connect(vararg names: String) { midi.onDevicesChanged(names.toList()); clock.idle() }
    /** Two Cs held down and measured, as the note guide has them when it is lined up by hand. */
    fun lineUp(low: GuidePoint, high: GuidePoint) {
      ReflectionHelpers.callInstanceMethod<Unit>(guide, "aligned", from(GuidePoint::class.java, low), from(GuidePoint::class.java, high),
        from(KeyboardSpan::class.java, KeyboardSpan.measure(low, high)!!), from(String::class.java, ""))
      clock.idle()
    }
    init {
      if (connected) connect("MIDI piano")
      click(R.id.studioSpace)
    }
  }

  private fun allowed() = shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(KeyboardMemory.PERMISSION)
  /** These fakes count the places ever made, in every test together, and refuse more after a few. */
  @Before fun theDeviceHasRoomForPlaces() {
    DiagnosticReport.setRoomMemorySummary(null)
    FakeRuntimeAnchor.anchorsCreatedCount = 0
    RuntimeEnvironment.getApplication().getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
      .edit().putBoolean("autoEnterStudio", false).commit()
  }
  @After fun clearRoomMemorySummary() = DiagnosticReport.setRoomMemorySummary(null)
  private val low = GuidePoint(48, Vector3(.10f, .80f, -.50f))
  private val high = GuidePoint(60, Vector3(.2645f, .80f, -.50f))
  private fun near(expected: Vector3, actual: Vector3) = assertTrue("$expected and $actual", (expected - actual).length < .0005f)

  @Test fun theKeysLinedUpAreKeptAndTheGuideComesBackWhereTheyWereFromThePlaceTheDeviceKeeps() {
    allowed()
    val s = Studio()
    assertTrue(s.own)
    assertFalse(s.memory.asking)
    assertTrue(DiagLog.shared().text().contains("no keys kept from before"))
    s.lineUp(low, high)
    // Written down a few seconds later, by which time a guide that is settling has settled.
    assertNull(s.kept.getString("anchor", null))
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    val id = java.util.UUID.fromString(s.kept.getString("anchor", null))
    assertEquals(listOf(id), Anchor.getPersistedAnchorUuids(s.session))
    // The place is at the middle of the keys, and the two Cs are written down by where they are from it.
    val written = s.kept.getString("span", null)!!.split(',').map { it.toFloat() }
    assertEquals(48f, written[0], 0f)
    assertEquals(60f, written[4], 0f)
    near(Vector3(-.08225f, 0f, 0f), Vector3(written[1], written[2], written[3]))
    near(Vector3(.08225f, 0f, 0f), Vector3(written[5], written[6], written[7]))
    assertTrue(DiagLog.shared().text().contains("the keys are kept for next time: MIDI 48 and 60, 16 cm apart, 0 cm from the place the device keeps"))
    assertNull(s.kept.getString("trying", null))

    // The keys settle a centimetre along as they are played. The same place does: only what is written changes.
    s.lineUp(GuidePoint(48, low.tip + Vector3(.01f, 0f, 0f)), GuidePoint(60, high.tip + Vector3(.01f, 0f, 0f)))
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    assertEquals(id.toString(), s.kept.getString("anchor", null))
    assertEquals(-.07225f, s.kept.getString("span", null)!!.split(',')[1].toFloat(), .0005f)

    // Next time. Nothing is lined up, and the device knows the room again: wherever its space starts this
    // time, the place is somewhere in it, and the two Cs are where they were from the place.
    s.guide.clear()
    s.memory.close()
    ReflectionHelpers.callInstanceMethod<Unit>(s.studio, "refresh")
    s.pass(500)
    val place = getField<Anchor>(s.memory, "anchor").state.value.pose
    val again = s.guide.songSpan()!!.ends
    assertEquals(48 to 60, again.first.midi to again.second.midi)
    near(place.transformPoint(Vector3(-.07225f, 0f, 0f)), again.first.tip)
    near(place.transformPoint(Vector3(.09225f, 0f, 0f)), again.second.tip)
    assertEquals(s.text(R.string.guide_remembered), s.status)
    assertTrue(getField<Boolean>(s.guide, "recalled"))
    // A head start, and no more: the hands are not checked against keys the device says are about here.
    assertNull(getField<HandTracker>(s.activity, "hands").keyLine)
    assertTrue(DiagLog.shared().text().contains("and the guide is drawn there"))

    // Taken away by the player, the guide is not for next time to bring back.
    s.click(R.id.studioGuide)
    assertNull(s.guide.songSpan())
    assertNull(s.kept.getString("anchor", null))
    assertNull(s.kept.getString("span", null))
    assertEquals(emptyList<java.util.UUID>(), Anchor.getPersistedAnchorUuids(s.session))
    s.close()
  }

  @Test fun thePlayerIsAskedOnceToLetTheRoomBeKnownAndNothingIsKeptIfTheySayNo() {
    val s = Studio()
    // The device's own question, with the app's window there to answer it in.
    assertTrue(s.memory.asking)
    val asked = shadowOf(s.activity).lastRequestedPermission
    assertArrayEquals(arrayOf(KeyboardMemory.PERMISSION), asked.requestedPermissions)
    assertEquals(s.text(R.string.keys_memory_ask), s.status)
    assertTrue(s.window.isEnabled())
    // Whatever the device does with the app while its question is up is not taken for what putting the window away does,
    // and the question stays said for as long as the device's own is up.
    s.pass(2000)
    s.controller.pause().stop()
    s.controller.restart().resume()
    s.clock.idle()
    assertFalse(getField<Boolean>(s.studio, "keepPanel"))
    assertEquals(s.text(R.string.keys_memory_ask), s.status)
    s.activity.onRequestPermissionsResult(asked.requestCode, arrayOf(KeyboardMemory.PERMISSION), intArrayOf(PackageManager.PERMISSION_DENIED))
    s.clock.idle()
    assertFalse(s.memory.asking)
    assertEquals(s.text(R.string.keys_memory_denied), s.status)
    // The setting says what is so: off, where switching it on asks again.
    assertFalse(s.activity.studioHost().rememberKeys())
    assertTrue(DiagLog.shared().text().contains("permission to know the room again refused\n"))
    // Answered, the console stands in for the window as it does.
    assertFalse(s.window.isEnabled())
    // Nothing is asked of the device, and nothing kept.
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    assertNull(s.kept.getString("anchor", null))
    assertEquals(AnchorPersistenceMode.DISABLED, s.session.config.anchorPersistence)
    // Said no, the player is not asked again by itself: not on coming back to the app, and not the next day.
    s.controller.pause().stop()
    s.controller.restart().resume()
    s.clock.idle()
    assertFalse(s.memory.asking)
    s.close()
    val next = Studio()
    assertFalse(next.memory.asking)
    assertTrue(next.studio.summary().contains("keys not remembered (switched off)"))
    // Asked for in Settings, it is tried from the start.
    next.settings.edit().putBoolean("rememberKeys", true).commit()
    next.studio.rememberKeysChanged(true)
    next.clock.idle()
    assertTrue(next.memory.asking)
    // Refused before the player could have read the question, the device never asked: it was refused before, and
    // the place to allow it now is the device's own settings.
    val again = shadowOf(next.activity).lastRequestedPermission
    next.activity.onRequestPermissionsResult(again.requestCode, arrayOf(KeyboardMemory.PERMISSION), intArrayOf(PackageManager.PERMISSION_DENIED))
    next.clock.idle()
    assertEquals(next.text(R.string.keys_memory_blocked), next.status)
    assertFalse(next.activity.studioHost().rememberKeys())
    assertTrue(DiagLog.shared().text().contains("refused without the device asking"))
    // And switched off, nothing is asked at all.
    next.close()
    next.settings.edit().putBoolean("rememberKeys", false).commit()
    RuntimeEnvironment.getApplication().getSharedPreferences("keys", Context.MODE_PRIVATE).edit().clear().commit()
    val off = Studio()
    assertFalse(off.memory.asking)
    assertTrue(off.studio.summary().contains("keys not remembered (switched off)"))
    off.close()
  }

  @Test fun anAppThatClosedWhileTheDeviceWasBeingAskedDoesNotAskItAgain() {
    allowed()
    RuntimeEnvironment.getApplication().getSharedPreferences("keys", Context.MODE_PRIVATE).edit().putString("trying", "asking the device to keep places").commit()
    val s = Studio()
    assertFalse(s.activity.studioHost().rememberKeys())
    assertNull(s.kept.getString("trying", null))
    assertTrue(DiagLog.shared().text().contains("the app closed while asking the device to keep places last time: remembering the keyboard is switched off"))
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    assertNull(s.kept.getString("anchor", null))
    assertEquals(emptyList<java.util.UUID>(), try { Anchor.getPersistedAnchorUuids(s.session) } catch (e: IllegalStateException) { emptyList() })
    // The player switches it on again in Settings, and it is tried again.
    s.settings.edit().putBoolean("rememberKeys", true).commit()
    s.studio.rememberKeysChanged(true)
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    assertNotNull(s.kept.getString("anchor", null))
    s.close()
  }

  @Test fun anAppThatClosedWhileTheDeviceWasAtWhatItWasAskedDoesNotAskItAgainAndSaysSo() {
    allowed()
    RuntimeEnvironment.getApplication().getSharedPreferences("keys", Context.MODE_PRIVATE).edit()
      .putString("waiting", "the device was looking for the place kept for the keys").commit()
    val s = Studio()
    assertFalse(s.activity.studioHost().rememberKeys())
    assertNull(s.kept.getString("waiting", null))
    assertTrue(s.log.contains("the app closed while the device was looking for the place kept for the keys last time: remembering the keyboard is switched off"))
    // Said where the player is looking, and still said after the studio has said its piece again.
    assertEquals(s.text(R.string.keys_memory_stopped), s.status)
    s.refresh()
    assertEquals(s.text(R.string.keys_memory_stopped), s.status)
    assertEquals(AnchorPersistenceMode.DISABLED, s.session.config.anchorPersistence)
    // For long enough to read, and no longer.
    s.rest(KeyboardMemory.NOTICE_MS + 1000)
    s.refresh()
    assertNotEquals(s.text(R.string.keys_memory_stopped), s.status)
    s.close()
  }

  @Test fun aNewPlaceTheDeviceHasSomewhereElseOrIsNotFollowingIsNotWrittenDownFrom() {
    allowed()
    val s = Studio()
    s.lineUp(low, high)
    // The place is asked for, and the device has yet to say that it keeps it. An app that closed now closed in the middle of that.
    s.rest(KeyboardMemory.SAVE_AFTER_MS + 500)
    assertEquals("the device was keeping a place at the keys", s.kept.getString("waiting", null))
    // Asked for at the middle of the keys, the device has it a third of a metre along: the hands and the place are not in one space.
    s.places.single().pose = Pose(Vector3(.5f, .80f, -.50f))
    s.look()
    assertNull(s.kept.getString("anchor", null))
    assertNull(s.kept.getString("span", null))
    assertNull(s.kept.getString("waiting", null))
    assertEquals(emptyList<UUID>(), Anchor.getPersistedAnchorUuids(s.session))
    assertTrue(s.log.contains("the device has the place it kept 32 cm from the keys it was asked for at: nothing is kept of them this time"))
    // Let go of, which the device hears of at its next look at the room.
    s.look()
    assertEquals(emptyList<FakeRuntimeAnchor>(), s.places)

    // Kept, but not followed: where it is, is not known.
    s.lineUp(GuidePoint(48, low.tip + Vector3(.03f, 0f, 0f)), GuidePoint(60, high.tip + Vector3(.03f, 0f, 0f)))
    s.rest(KeyboardMemory.SAVE_AFTER_MS + 500)
    s.places.single().trackingState = TrackingState.PAUSED
    s.look()
    assertNotNull(s.kept.getString("waiting", null))
    s.pass(KeyboardMemory.MADE_MS + 500)
    assertNull(s.kept.getString("anchor", null))
    assertNull(s.kept.getString("waiting", null))
    assertEquals(emptyList<UUID>(), Anchor.getPersistedAnchorUuids(s.session))
    assertTrue(s.log.contains("the device kept a place at the keys but was not following it 5 s later"))
    s.look()
    assertEquals(emptyList<FakeRuntimeAnchor>(), s.places)

    // Nothing of that stops the next one, where the device has it where it was asked for.
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    assertNotNull(s.kept.getString("anchor", null))
    assertTrue(s.activity.studioHost().rememberKeys())
    s.close()
  }

  @Test fun placesTheDeviceKeepsThatTheTrainerHasLostTrackOfAreGivenUp() {
    allowed()
    val s = Studio(connected = false)
    // Kept by the device for an app that closed before it heard the place's name, or that could not give it up at the time.
    getField<MutableList<UUID>>(s.device.perceptionManager, "anchorUuids").add(UUID.randomUUID())
    s.connect("MIDI piano")
    assertTrue(s.own)
    assertEquals(emptyList<UUID>(), Anchor.getPersistedAnchorUuids(s.session))
    assertTrue(s.log.contains("the device kept 1 more than the trainer uses: given up"))
    // The one the keys are written down from is not one of those.
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    val id = UUID.fromString(s.kept.getString("anchor", null))
    s.guide.clear()
    s.memory.close()
    ReflectionHelpers.setField(s.memory, "tidied", false)
    getField<MutableList<UUID>>(s.device.perceptionManager, "anchorUuids").add(UUID.randomUUID())
    s.refresh()
    assertEquals(listOf(id), Anchor.getPersistedAnchorUuids(s.session))
    assertNotNull(s.guide.songSpan())
    s.close()
  }

  @Test fun anAppPutAwayWhileTheDeviceIsAtSomethingHasNotClosedInTheMiddleOfItAndItIsTakenUpAgainWhenTheAppIsBack() {
    allowed()
    val s = Studio()
    s.lineUp(low, high)
    // The place is asked for, and the device has yet to say that it keeps it. The glasses come off.
    s.rest(KeyboardMemory.SAVE_AFTER_MS + 500)
    assertEquals("the device was keeping a place at the keys", s.kept.getString("waiting", null))
    s.memory.pause()
    s.clock.idle()
    assertNull(s.kept.getString("waiting", null))
    assertNull(s.kept.getString("anchor", null))
    s.look()
    assertEquals(emptyList<FakeRuntimeAnchor>(), s.places)
    // Back on, the keys that were waiting are written down after all.
    s.refresh()
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    val id = s.kept.getString("anchor", null)
    assertNotNull(id)
    assertNull(s.kept.getString("waiting", null))

    // Keys that settle as the app is put away are written down there and then, from the place already kept.
    val before = s.kept.getString("span", null)
    s.lineUp(GuidePoint(48, low.tip + Vector3(.01f, 0f, 0f)), GuidePoint(60, high.tip + Vector3(.01f, 0f, 0f)))
    s.memory.pause()
    assertNotEquals(before, s.kept.getString("span", null))
    assertEquals(id, s.kept.getString("anchor", null))
    s.refresh()

    // Put away while the device is still looking for a place kept before (which these fakes find at once, so the
    // search is one put there by hand): the search is called off, and begun again when the app is back.
    s.guide.clear()
    s.memory.close()
    val search = kotlinx.coroutines.Job()
    ReflectionHelpers.setField(s.memory, "finding", search)
    ReflectionHelpers.setField(s.memory, "opened", true)
    s.memory.pause()
    assertTrue(search.isCancelled)
    assertFalse(getField<Boolean>(s.memory, "opened"))
    assertNull(s.guide.songSpan())
    s.refresh()
    assertNotNull(s.guide.songSpan())
    assertTrue(getField<Boolean>(s.guide, "recalled"))
    s.close()
  }

  /** The glasses are taken off and put on again: the app is out of view for a while. */
  private fun Studio.away(before: () -> Unit) {
    controller.pause()
    clock.idle()
    if (device.state == FakePerceptionRuntime.State.RESUMED) device.pause()
    controller.stop()
    rest(60_000)
    before()
    controller.restart().resume()
    clock.idle()
  }

  /** So much time in view, with the device looking at the room all along. */
  private fun Studio.watch(ms: Long) = repeat((ms / KeyboardMemory.LOOK_MS).toInt()) { pass(KeyboardMemory.LOOK_MS) }

  @Test fun afterTheGlassesWereOffTheKeysAreWhereTheirPlaceSaysTheyAreInTheNewSpace() {
    allowed()
    val s = Studio()
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    val hands = getField<HandTracker>(s.activity, "hands")
    assertNotNull(hands.keyLine)
    val written = s.kept.getString("span", null)
    // What a point of the old space is called in one that begins elsewhere, facing another way.
    val afresh = Pose(Vector3(.40f, -.28f, .35f), Quaternion.fromEulerAngles(0f, 67f, 0f))
    val place = s.places.single()
    val was = place.pose
    s.away { }
    // For a moment the device tells of the place as it was before.
    s.watch(1000)
    near(low.tip, s.guide.keys!!.ends.first.tip)
    place.pose = afresh.compose(was)
    s.watch(1000)
    val (first, second) = s.guide.keys!!.ends
    near(afresh.transformPoint(low.tip), first.tip)
    near(afresh.transformPoint(high.tip), second.tip)
    assertEquals(48 to 60, first.midi to second.midi)
    assertTrue(s.log, s.log.contains("has begun afresh: by the place kept for them, seen after 1750 ms, they are 64 cm from where they were in it, turned +67 degrees"))
    // As keys remembered from last time are: a head start, against which the hands are not checked.
    assertTrue(s.guide.isRecalled)
    assertNull(hands.keyLine)
    assertEquals(s.text(R.string.guide_remembered), s.status)
    assertEquals("they are where they were from their place", written, s.kept.getString("span", null))

    // Lined up by hand after that, they are told apart from where the place had them, and kept from it anew.
    fun off(by: Float, at: GuidePoint) = GuidePoint(at.midi, at.tip + Vector3(0f, by, 0f))
    s.lineUp(off(.012f, first), off(.012f, second))
    assertTrue(s.log, s.log.contains("the remembered keys were 12 mm out when corrected by hand"))
    assertFalse(s.guide.isRecalled)
    s.watch(4000)
    assertNotEquals(written, s.kept.getString("span", null))

    // And off and on once more, back to the first space.
    s.away { place.pose = was }
    s.watch(1000)
    near(low.tip + Vector3(0f, .012f, 0f), s.guide.keys!!.ends.first.tip)
    s.close()
  }

  @Test fun inASpaceThatIsStillTheSameTheKeysStayAsTheyWereLinedUp() {
    allowed()
    val s = Studio()
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    val lined = s.guide.keys
    val place = s.places.single()
    val was = place.pose
    // The device has the place nearly a centimetre from where it had it, as it does.
    s.away { place.pose = Pose(was.translation + Vector3(.006f, .006f, 0f)) }
    s.watch(KeyboardMemory.SAME_MS + 1000)
    assertSame(lined, s.guide.keys)
    assertFalse(s.guide.isRecalled)
    assertNotNull(getField<HandTracker>(s.activity, "hands").keyLine)
    assertTrue(s.log, s.log.contains("the space the keys were measured in is still the same: the place kept for them is within 8 mm"))

    // Away twice more, each time before it is clear, and then the space is another. What counts is where the place was when the keys were lined up.
    s.away { }
    s.watch(1000)
    s.away { place.trackingState = TrackingState.PAUSED }
    s.watch(2000)
    assertSame(lined, s.guide.keys)
    s.away {
      place.trackingState = TrackingState.TRACKING
      place.pose = Pose(was.translation + Vector3(0f, .30f, 0f))
    }
    s.watch(1000)
    near(low.tip + Vector3(0f, .30f, 0f), s.guide.keys!!.ends.first.tip)
    s.close()
  }

  @Test fun aPlaceTheDeviceHasWrongAtFirstIsFollowedToWhereItComesToRest() {
    allowed()
    val s = Studio()
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    val place = s.places.single()
    val was = place.pose
    fun up(by: Float) = Vector3(0f, by, 0f)
    s.away { place.pose = Pose(was.translation + up(.50f)) }
    s.watch(1000)
    near(low.tip + up(.50f), s.guide.keys!!.ends.first.tip)
    place.pose = Pose(was.translation + up(.30f))
    s.watch(1000)
    near(low.tip + up(.30f), s.guide.keys!!.ends.first.tip)
    s.watch(KeyboardMemory.SAME_MS)
    assertTrue(s.log, s.log.contains("the place kept for the keys has stayed where it was seen, within 0 mm"))
    // After that it is for the playing and the player to say where the keys are.
    place.pose = Pose(was.translation + up(.10f))
    s.watch(2000)
    near(low.tip + up(.30f), s.guide.keys!!.ends.first.tip)
    s.close()
  }

  @Test fun keysThatWereNotYetWrittenDownAreWrittenDownFromWhereTheyAreFound() {
    allowed()
    val s = Studio()
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    val place = s.places.single()
    val was = place.pose
    fun along(at: GuidePoint) = GuidePoint(at.midi, at.tip + Vector3(.06f, 0f, 0f))
    val before = s.kept.getString("span", null)
    s.lineUp(along(low), along(high))
    // The glasses come off at once, and the device no longer follows the place.
    place.trackingState = TrackingState.PAUSED
    s.look()
    s.away { }
    s.watch(6000)
    assertEquals("not from a place that may be in another space", before, s.kept.getString("span", null))
    place.trackingState = TrackingState.TRACKING
    place.pose = Pose(was.translation + Vector3(0f, .30f, 0f))
    s.watch(4000)
    near(along(low).tip + Vector3(0f, .30f, 0f), s.guide.keys!!.ends.first.tip)
    val written = s.kept.getString("span", null)!!.split(",").map { it.toFloat() }
    near(was.inverse.transformPoint(along(low).tip), Vector3(written[1], written[2], written[3]))
    near(was.inverse.transformPoint(along(high).tip), Vector3(written[5], written[6], written[7]))
    s.close()
  }

  @Test fun aPlayerWhoLinesTheKeysUpBeforeTheirPlaceIsSeenHasTheLastWord() {
    allowed()
    val s = Studio()
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    s.guide.clear()
    s.memory.close()
    s.refresh()
    s.pass(500)
    assertTrue(s.guide.isRecalled)
    val place = getField<FakeRuntimeAnchor>(getField<Anchor>(s.memory, "anchor"), "runtimeAnchor")
    s.away { place.trackingState = TrackingState.PAUSED }
    s.watch(1000)
    fun there(at: GuidePoint) = GuidePoint(at.midi, at.tip + Vector3(0f, -.25f, .40f))
    val said = s.log.length
    s.lineUp(there(low), there(high))
    val lined = s.guide.keys
    place.trackingState = TrackingState.TRACKING
    place.pose = Pose(place.pose.translation + Vector3(0f, -.22f, .40f))
    s.watch(KeyboardMemory.SAME_MS)
    assertSame(lined, s.guide.keys)
    assertFalse("it is not known how far out they were", s.log.drop(said).contains("the remembered keys were"))
    s.close()
  }

  @Test fun aRoundThatWasBegunMeanwhileGoesOnAtTheKeysWhereTheyAreFound() {
    allowed()
    val s = Studio()
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    val place = s.places.single()
    s.away { place.trackingState = TrackingState.PAUSED }
    s.click(R.id.btnStart)
    assertTrue(s.activity.studioHost().roundRunning())
    s.watch(500)
    place.trackingState = TrackingState.TRACKING
    place.pose = Pose(place.pose.translation + Vector3(0f, .30f, 0f))
    s.watch(1000)
    near(low.tip + Vector3(0f, .30f, 0f), s.guide.keys!!.ends.first.tip)
    assertTrue(s.activity.studioHost().roundRunning())
    s.close()
  }

  @Test fun aNewPlaceIsNotAskedOfTheDeviceInTheMiddleOfARound() {
    allowed()
    val s = Studio()
    s.lineUp(low, high)
    s.click(R.id.btnStart)
    assertTrue(s.activity.studioHost().roundRunning())
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    s.pass(KeyboardMemory.BUSY_MS + 500)
    assertEquals(emptyList<FakeRuntimeAnchor>(), s.places)
    assertNull(s.kept.getString("anchor", null))
    // The round over, it is.
    s.click(R.id.btnStart)
    assertFalse(s.activity.studioHost().roundRunning())
    s.pass(KeyboardMemory.BUSY_MS + 500)
    assertNotNull(s.kept.getString("anchor", null))
    s.close()
  }

  @Test fun withAKeyboardConnectedTheStudioOpensOnThePlayersOwnPiano() {
    allowed()
    val s = Studio()
    // No virtual keyboard to put away first: the player's own is connected, and is the one they are at.
    assertTrue(s.own)
    assertEquals(s.text(R.string.studio_virtual_piano), s.piano)
    assertFalse(getField<Boolean>(s.studio, "virtualVisible"))
    assertTrue(DiagLog.shared().text().contains("own piano chosen without being asked, on coming into the studio"))
    // Asked for, the studio's own keyboard is there, and stays whatever the keyboard's connection is heard to do.
    s.click(R.id.studioInstrument)
    assertFalse(s.own)
    assertTrue(getField<Boolean>(s.studio, "virtualVisible"))
    s.connect("MIDI piano")
    s.connect("MIDI piano", "Another")
    assertFalse(s.own)
    // A connection that drops and comes back is not the player changing their mind.
    s.connect()
    assertFalse(s.own)
    s.connect("MIDI piano")
    assertFalse(s.own)
    assertTrue(getField<Boolean>(s.studio, "virtualVisible"))
    // Their own piano is one tap away, as it always was.
    s.click(R.id.studioInstrument)
    assertTrue(s.own)
    assertFalse(getField<Boolean>(s.studio, "virtualVisible"))
    s.close()
  }

  @Test fun withNoKeyboardConnectedTheStudioOpensOnItsOwnAndGivesWayWhenOneIsExceptInARound() {
    allowed()
    val s = Studio(connected = false)
    assertFalse(s.own)
    assertTrue(getField<Boolean>(s.studio, "virtualVisible"))
    assertEquals(s.text(R.string.studio_real_piano), s.piano)
    // A look at the other piano and back, with no keyboard to play, is not asking for the studio's over their own.
    s.click(R.id.studioInstrument)
    assertTrue(s.own)
    s.click(R.id.studioInstrument)
    assertFalse(s.own)
    // A round on the studio's keyboard is the player's to finish.
    s.click(R.id.btnStart)
    assertTrue(s.activity.studioHost().roundRunning())
    s.connect("MIDI piano")
    assertFalse(s.own)
    s.click(R.id.btnStart)
    assertFalse(s.activity.studioHost().roundRunning())
    // Out of a round, a keyboard that connects is the one to play.
    s.connect()
    s.connect("MIDI piano")
    assertTrue(s.own)
    assertFalse(getField<Boolean>(s.studio, "virtualVisible"))
    s.close()
  }

  @Test fun threePointPlanePitchPersistsAndRecallsAcrossSessions() {
    allowed()
    val s = Studio()
    val c3 = GuidePoint(48, Vector3(0f, .80f, -.500f))
    val c5 = GuidePoint(72, Vector3(.329f, .80f, -.500f))
    val fSharp = GuidePoint(54, Vector3(KeyShape.PIANO.tail(6) * KeyboardSpan.FULL_SIZE_PITCH, .829f, -.554f))
    val tilted = KeyboardSpan.measure(c3, c5, fSharp)!!
    assertTrue(tilted.pitchDeg > 4f)
    s.memory.keep(tilted)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    val saved = s.kept.getString("span", null)!!
    // The two Cs, the tilt of the plane, and how the keys rose from one C to the other.
    assertEquals(10, saved.split(',').size)
    assertEquals(0f, saved.split(',')[9].toFloat(), 1e-6f)

    s.guide.clear()
    s.memory.close()
    s.refresh()
    val recalled = s.guide.songSpan()!!
    assertEquals(tilted.pitchDeg, recalled.pitchDeg, .01f)
    assertEquals(tilted.plane, recalled.plane)
    s.close()
  }

  @Test fun rememberedGuideLogsCorrectionByHandAndPlayingInDiagnosticReport() {
    allowed()
    val s = Studio()
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    val id = UUID.fromString(s.kept.getString("anchor", null)!!)
    assertNull(s.memory.reportLine())

    fun reopen(tracking: Boolean = true) {
      s.guide.clear()
      s.memory.close()
      val uuids = getField<MutableList<UUID>>(s.device.perceptionManager, "anchorUuids")
      if (id !in uuids) uuids.add(id)
      s.device.perceptionManager.isTrackingAvailable = tracking
      s.refresh()
    }

    // Session 2: recalled guide comes back, then the player lines up by hand 15 mm along from where it landed.
    reopen()
    s.pass(500)
    val secondRecalled = s.guide.songSpan()!!.ends
    s.lineUp(
      GuidePoint(secondRecalled.first.midi, secondRecalled.first.tip + Vector3(.015f, 0f, 0f)),
      GuidePoint(secondRecalled.second.midi, secondRecalled.second.tip + Vector3(.015f, 0f, 0f))
    )
    assertTrue(s.log, s.log.contains("the remembered keys were 15 mm out when corrected by hand (along +15 mm, up +0 mm, back +0 mm at centre)"))
    val afterHand = s.memory.reportLine()!!
    assertTrue(afterHand, afterHand.startsWith("Room memory (1 session, 1 recalled): "))
    assertTrue(afterHand, afterHand.contains("recalled, moved 15 mm by hand"))

    val report1Out = ByteArrayOutputStream()
    ReflectionHelpers.callInstanceMethod<DiagnosticReport>(s.activity, "diagnosticReport").writeTo { report1Out }
    val report1 = report1Out.toString("UTF-8")
    assertTrue(report1, report1.contains("$afterHand\n---- oldest first, newest last ----\n"))

    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)

    // Session 3: recalled again, then settled 12 mm by the player's playing (RealPianoGuide.settle).
    reopen()
    s.pass(500)
    val thirdRecalled = s.guide.songSpan()!!
    val learner = s.activity.studioHost().handTracker().learner
    learner.forget()
    val whites = intArrayOf(thirdRecalled.first, thirdRecalled.first + 2, thirdRecalled.first + 4, thirdRecalled.last)
    repeat(3) {
      for (w in whites) learner.saw(w, thirdRecalled.at(w) + Vector3(.012f, 0f, 0f))
    }
    s.guide.keysChanged()
    s.clock.idle()

    assertTrue(s.log, s.log.contains("the remembered keys were 12 mm out when corrected by playing"))
    val afterPlaying = s.memory.reportLine()!!
    assertTrue(afterPlaying, afterPlaying.startsWith("Room memory (last 2 sessions, 2 recalled): "))
    assertTrue(afterPlaying, afterPlaying.contains("recalled, moved 15 mm by hand"))
    assertTrue(afterPlaying, afterPlaying.contains("recalled, moved 12 mm by playing"))

    val report2Out = ByteArrayOutputStream()
    ReflectionHelpers.callInstanceMethod<DiagnosticReport>(s.activity, "diagnosticReport").writeTo { report2Out }
    val report2 = report2Out.toString("UTF-8")
    assertTrue(report2, report2.contains("$afterPlaying\n---- oldest first, newest last ----\n"))
    s.close()
  }

  @Test fun failedRecallsDuplicateCorrectionsSessionCapForgetAndPauseAreTrackedAccurately() {
    // Pure drift & formatting helpers.
    val c2 = GuidePoint(36, Vector3(-7 * KeyboardSpan.FULL_SIZE_PITCH, .80f, -.50f))
    val c3 = GuidePoint(48, Vector3(0f, .80f, -.50f))
    val c4 = GuidePoint(60, Vector3(7 * KeyboardSpan.FULL_SIZE_PITCH, .80f, -.50f))
    val c5 = GuidePoint(72, Vector3(14 * KeyboardSpan.FULL_SIZE_PITCH, .80f, -.50f))
    val spanA = KeyboardSpan.measure(c3, c4)!!
    val spanB = KeyboardSpan.measure(
      GuidePoint(c3.midi, c3.tip + Vector3(.010f, .004f, -.003f)),
      GuidePoint(c4.midi, c4.tip + Vector3(.010f, .004f, -.003f))
    )!!
    val measured = KeyboardMemory.drift(spanA, spanB)!!
    assertEquals(11, measured.totalMm)
    assertEquals(10, measured.alongMm)
    assertEquals(4, measured.upMm)
    assertEquals(3, measured.backMm)

    // Overlapping spans (C2-C4 vs C3-C5 share C3-C4) compare shared keys, not differences in octave endpoints.
    val spanC2C4 = KeyboardSpan.measure(c2, c4)!!
    val spanWide = KeyboardSpan.measure(
      GuidePoint(c3.midi, c3.tip + Vector3(.006f, 0f, 0f)),
      GuidePoint(c5.midi, c5.tip + Vector3(.006f, 0f, 0f))
    )!!
    assertEquals(6, KeyboardMemory.drift(spanC2C4, spanWide)!!.alongMm)
    assertEquals(6, KeyboardMemory.drift(spanC2C4, spanWide)!!.totalMm)

    assertNull(KeyboardMemory.formatReport(emptyList()))
    val rolling = (1..10).map { KeyboardMemory.SessionRecord(1_700_000_000_000L + it * 86_400_000L, if (it == 2) "bad_pose" else "recalled", it, "playing") }
    val reparsed = KeyboardMemory.parseSessions(KeyboardMemory.serializeSessions(rolling))
    assertEquals(KeyboardMemory.MAX_SESSIONS, reparsed.size)
    assertEquals(rolling.drop(2), reparsed)
    val formatted = KeyboardMemory.formatReport(listOf(
      KeyboardMemory.SessionRecord(1_700_000_000_000L, "recalled"),
      KeyboardMemory.SessionRecord(1_700_086_400_000L, "not_found"),
      KeyboardMemory.SessionRecord(1_700_172_800_000L, "load_failed"),
      KeyboardMemory.SessionRecord(1_700_259_200_000L, "bad_pose"),
      KeyboardMemory.SessionRecord(1_700_345_600_000L, "not_used"),
      KeyboardMemory.SessionRecord(1_700_432_000_000L, "other")
    ))!!
    assertTrue(formatted, formatted.contains("1 recalled): "))
    assertTrue(formatted, formatted.contains("recalled, not moved"))
    assertTrue(formatted, formatted.contains("not recalled (not found)"))
    assertTrue(formatted, formatted.contains("not recalled (load failed)"))
    assertTrue(formatted, formatted.contains("not recalled (bad pose)"))
    assertTrue(formatted, formatted.contains("not recalled (not used)"))

    // Live lifecycle: duplicate/sub-mm corrections update one session in place, not_used/load_failed/gone record failures, pause skips, forget keeps history.
    allowed()
    val s = Studio()
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    val id = UUID.fromString(s.kept.getString("anchor", null)!!)

    fun reopen(clearGuide: Boolean = true) {
      if (clearGuide) s.guide.clear()
      s.memory.close()
      val uuids = getField<MutableList<UUID>>(s.device.perceptionManager, "anchorUuids")
      if (id !in uuids) uuids.add(id)
      s.refresh()
    }

    // Recall + initial 10 mm correction by hand.
    reopen()
    s.pass(500)
    val r1 = s.guide.songSpan()!!.ends
    s.lineUp(
      GuidePoint(r1.first.midi, r1.first.tip + Vector3(.010f, 0f, 0f)),
      GuidePoint(r1.second.midi, r1.second.tip + Vector3(.010f, 0f, 0f))
    )
    // Sub-1 mm tweak should not emit a second correction log or session entry.
    val logCountBeforeMicro = s.log.split("the remembered keys were ").size - 1
    s.memory.keep(KeyboardSpan.measure(
      GuidePoint(r1.first.midi, r1.first.tip + Vector3(.0104f, 0f, 0f)),
      GuidePoint(r1.second.midi, r1.second.tip + Vector3(.0104f, 0f, 0f))
    )!!)
    assertEquals(logCountBeforeMicro, s.log.split("the remembered keys were ").size - 1)
    assertEquals(1, KeyboardMemory.parseSessions(s.kept.getString("sessions", null)).size)

    // A further correction in the same session updates the same session against the original recalled span (now 18 mm).
    s.lineUp(
      GuidePoint(r1.first.midi, r1.first.tip + Vector3(.018f, 0f, 0f)),
      GuidePoint(r1.second.midi, r1.second.tip + Vector3(.018f, 0f, 0f))
    )
    assertEquals(1, KeyboardMemory.parseSessions(s.kept.getString("sessions", null)).size)
    assertTrue(s.memory.reportLine()!!.contains("moved 18 mm by hand"))
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)

    // If a guide is already drawn, recalling the kept place records "not recalled (not used)".
    reopen(clearGuide = false)
    assertEquals(2, KeyboardMemory.parseSessions(s.kept.getString("sessions", null)).size)
    assertTrue(s.memory.reportLine()!!, s.memory.reportLine()!!.contains("not recalled (not used)"))

    // Pausing while a recall search is in flight cancels it without recording a failed session.
    s.guide.clear()
    s.memory.close()
    val inFlight = kotlinx.coroutines.Job()
    ReflectionHelpers.setField(s.memory, "finding", inFlight)
    ReflectionHelpers.setField(s.memory, "opened", true)
    s.memory.pause()
    assertEquals(2, KeyboardMemory.parseSessions(s.kept.getString("sessions", null)).size)

    // Exhausted anchor resources cause Anchor.load to fail, recording "not recalled (load failed)".
    FakeRuntimeAnchor.anchorsCreatedCount = FakeRuntimeAnchor.anchorResourceLimit
    try {
      reopen()
    } finally {
      FakeRuntimeAnchor.anchorsCreatedCount = 0
      ReflectionHelpers.setField(s.memory, "failed", null)
    }
    assertEquals(3, KeyboardMemory.parseSessions(s.kept.getString("sessions", null)).size)
    assertTrue(s.memory.reportLine()!!, s.memory.reportLine()!!.contains("not recalled (load failed)"))

    // Anchor missing from the device records "not recalled (anchor gone)".
    s.guide.clear()
    s.memory.close()
    getField<MutableList<UUID>>(s.device.perceptionManager, "anchorUuids").clear()
    s.refresh()
    assertEquals(4, KeyboardMemory.parseSessions(s.kept.getString("sessions", null)).size)
    assertTrue(s.memory.reportLine()!!, s.memory.reportLine()!!.contains("not recalled (anchor gone)"))

    // Forgetting clears active anchor/span while keeping session report history intact.
    s.memory.forget("test")
    assertEquals(4, KeyboardMemory.parseSessions(s.kept.getString("sessions", null)).size)
    assertNull(getField<KeyboardSpan?>(s.memory, "recalledSpan"))
    assertTrue(s.memory.reportLine()!!.startsWith("Room memory (last 4 sessions, 1 recalled): "))
    s.close()
  }

  @Test fun keysBroughtBackTiltedAreLaidAsTheyWereKeptAboutTheirMiddle() {
    // As a log from the glasses had them: two Cs a third of a metre apart, the higher 34 mm above the lower.
    val low = GuidePoint(48, Vector3(2.076f, -.697f, 1.693f))
    val high = GuidePoint(72, Vector3(2.259f, -.663f, 1.965f))
    val length = (high.tip - low.tip).length
    // Kept before the rise was written down: they slope more than a keyboard does, and are laid level.
    val (a, b) = KeyboardMemory.levelled(low, high, Float.NaN)
    assertEquals(a.tip.y, b.tip.y, 1e-5f)
    assertEquals("no further apart", length, (b.tip - a.tip).length, 1e-4f)
    assertEquals("about their middle", 0f, ((a.tip + b.tip) * .5f - (low.tip + high.tip) * .5f).length, 1e-5f)
    assertEquals("not turned", 0f, KeyboardMemory.turn(low.tip, high.tip, a.tip, b.tip), .01f)
    // Kept rising 6 mm, as a keyboard on a stand may: back to that, not to level.
    val (c, d) = KeyboardMemory.levelled(low, high, .006f)
    assertEquals(.006f, d.tip.y - c.tip.y, 1e-5f)
    assertEquals(length, (d.tip - c.tip).length, 1e-4f)
    // A slope a keyboard can have, with nothing written down, is left alone; so is a rise within a few millimetres of the one kept.
    val gentle = GuidePoint(72, Vector3(2.259f, -.690f, 1.965f))
    assertEquals(low to gentle, KeyboardMemory.levelled(low, gentle, Float.NaN))
    assertEquals(low to gentle, KeyboardMemory.levelled(low, gentle, .006f))
    // A line turned a quarter of the way round the upright is 90 degrees off, whichever way it rises.
    assertEquals(90f, kotlin.math.abs(KeyboardMemory.turn(Vector3(0f, 0f, 0f), Vector3(0f, .1f, 1f), Vector3(0f, 0f, 0f), Vector3(1f, 0f, 0f))), .01f)
  }
}
