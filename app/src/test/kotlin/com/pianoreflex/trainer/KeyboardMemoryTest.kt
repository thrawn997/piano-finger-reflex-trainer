package com.pianoreflex.trainer

import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.xr.arcore.Anchor
import androidx.xr.arcore.testing.FakePerceptionRuntime
import androidx.xr.arcore.testing.FakeRuntimeAnchor
import androidx.xr.runtime.AnchorPersistenceMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.scene
import java.time.Duration
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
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
    FakeRuntimeAnchor.anchorsCreatedCount = 0
    RuntimeEnvironment.getApplication().getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
      .edit().putBoolean("autoEnterStudio", false).commit()
  }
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
    assertFalse(s.activity.studioRememberKeys())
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
    assertFalse(next.activity.studioRememberKeys())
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
    assertFalse(s.activity.studioRememberKeys())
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
    assertFalse(s.activity.studioRememberKeys())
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
    s.places.single().trackingState = androidx.xr.arcore.runtime.TrackingState.PAUSED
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
    assertTrue(s.activity.studioRememberKeys())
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

  @Test fun aNewPlaceIsNotAskedOfTheDeviceInTheMiddleOfARound() {
    allowed()
    val s = Studio()
    s.lineUp(low, high)
    s.click(R.id.btnStart)
    assertTrue(s.activity.studioRoundRunning())
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
    s.pass(KeyboardMemory.BUSY_MS + 500)
    assertEquals(emptyList<FakeRuntimeAnchor>(), s.places)
    assertNull(s.kept.getString("anchor", null))
    // The round over, it is.
    s.click(R.id.btnStart)
    assertFalse(s.activity.studioRoundRunning())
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
    assertTrue(s.activity.studioRoundRunning())
    s.connect("MIDI piano")
    assertFalse(s.own)
    s.click(R.id.btnStart)
    assertFalse(s.activity.studioRoundRunning())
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
    assertEquals(9, saved.split(',').size)

    s.guide.clear()
    s.memory.close()
    s.refresh()
    val recalled = s.guide.songSpan()!!
    assertEquals(tilted.pitchDeg, recalled.pitchDeg, .01f)
    assertEquals(tilted.plane, recalled.plane)
    s.close()
  }
}
