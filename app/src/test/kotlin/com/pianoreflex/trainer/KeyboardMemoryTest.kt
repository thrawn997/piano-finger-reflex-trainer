package com.pianoreflex.trainer

import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.xr.arcore.Anchor
import androidx.xr.arcore.testing.FakePerceptionRuntime
import androidx.xr.runtime.AnchorPersistenceMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.scene
import java.time.Duration
import kotlin.time.Duration.Companion.milliseconds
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
    val status get() = activity.findViewById<TextView>(R.id.studioStatus).text.toString()
    val piano get() = activity.findViewById<Button>(R.id.studioInstrument).text.toString()
    fun text(id: Int) = activity.getString(id)
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    /** The device's own view of the room, which in these tests looks again only when it is told to. */
    private val device get() = ReflectionHelpers.callInstanceMethod<List<Any>>(session, "getRuntimes").filterIsInstance<FakePerceptionRuntime>().single()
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
      ShadowSystemClock.advanceBy(Duration.ofMillis(ms))
      clock.idle()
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
    // Whatever the device does with the app while its question is up is not taken for what putting the window away does.
    s.pass(200)
    s.controller.pause().stop()
    s.controller.restart().resume()
    s.clock.idle()
    assertFalse(getField<Boolean>(s.studio, "keepPanel"))
    s.activity.onRequestPermissionsResult(asked.requestCode, arrayOf(KeyboardMemory.PERMISSION), intArrayOf(PackageManager.PERMISSION_DENIED))
    s.clock.idle()
    assertFalse(s.memory.asking)
    assertEquals(s.text(R.string.keys_memory_denied), s.status)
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
    // Asked for in Settings, it is tried from the start.
    next.studio.rememberKeysChanged(true)
    next.clock.idle()
    assertTrue(next.memory.asking)
    // And switched off, nothing is asked at all.
    next.close()
    getField<android.content.SharedPreferences>(next.activity, "prefs").edit().putBoolean("rememberKeys", false).commit()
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
    getField<android.content.SharedPreferences>(s.activity, "prefs").edit().putBoolean("rememberKeys", true).commit()
    s.studio.rememberKeysChanged(true)
    s.lineUp(low, high)
    s.pass(KeyboardMemory.SAVE_AFTER_MS + 500)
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
}
