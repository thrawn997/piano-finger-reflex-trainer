package com.pianoreflex.trainer

import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import androidx.xr.scenecore.testing.MovableComponentTester
import java.time.Duration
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
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/** The console that stands in for the app's own window in the spatial studio, while a real piano is played. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpatialDockTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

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
    val session get() = getField<Session>(studio, "session")
    val window get() = session.scene.mainPanelEntity
    val dock get() = getField<SpatialDock?>(studio, "dock")
    val console get() = getField<PanelEntity>(dock!!, "panel")
    val view get() = dock!!.view
    val controls get() = getField<List<DockControl>>(dock!!, "controls")
    fun control(name: String) = controls.single { it.name == name }
    fun target(name: String) = view.targets.getValue(control(name))
    fun text(id: Int) = activity.getString(id)
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    fun pass(ms: Long) {
      ShadowSystemClock.advanceBy(Duration.ofMillis(ms))
      clock.idle()
    }
    /** A tap on the console that is one tap, and not the second half of the one before. */
    fun tap(name: String) {
      pass(DockView.TAP_GAP_MS)
      target(name).performClick()
      clock.idle()
    }
    init { click(R.id.studioSpace) }
  }

  @Test fun withTheVirtualPianoTheAppsWindowStaysAndThereIsNoConsoleToBeSeen() {
    val s = Studio()
    // The studio's own keyboard hangs from the app's window: there the window stays.
    assertNotNull(s.dock)
    assertFalse(s.dock!!.shown)
    assertFalse(s.console.isEnabled())
    assertTrue(s.window.isEnabled())
    s.controller.pause().stop().destroy()
  }

  @Test fun withTheRealPianoAConsoleInTheRoomStandsInForTheAppsWindow() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    // The window is put away, and the console is there instead: a panel of its own in the room, not a child of the window.
    assertTrue(s.dock!!.shown && s.console.isEnabled())
    assertFalse(s.window.isEnabled())
    assertSame(s.session.scene.activitySpace, s.console.parent)
    assertTrue(DiagLog.shared().text().contains("the app's window is put away: the console stands in for it"))
    // It starts under where the window is and a little nearer, and as much larger than drawn as the window is.
    val window = s.window.getPose()
    val scale = s.window.getScale()
    val at = s.console.getPose().translation - window.translation
    assertEquals(0f, at.x, .001f)
    assertEquals(-(s.window.size.height / 2 + SpatialDock.STAND_GAP + SpatialDock.HEIGHT / 2) * scale, at.y, .001f)
    assertEquals(SpatialDock.STAND_NEARER * scale, at.z, .001f)
    assertEquals(scale, s.console.getScale(), .001f)
    // It says what the trainer has to say, in words that fit: the window's own were written with room to spare.
    assertEquals(s.text(R.string.dock_status_real), s.view.status)
    assertEquals(s.text(R.string.studio_status_real), s.activity.findViewById<TextView>(R.id.studioStatus).text.toString())
    assertEquals(s.view.status, s.view.contentDescription.toString())
    // What it offers: the four drills, Start, Songs, the note guide, the other piano, the window and the way out.
    assertEquals(listOf("Letters", "Finger + key", "Both hands", "Runs", "Start", "Songs", "Align note guide", "Use virtual piano", "Menu", "Exit"),
      s.controls.map { it.text })
    assertTrue(s.controls.all { it.usable })
    // Its places to tap are apart, inside it, and big enough to point at: two centimetres high on a console 32 cm across.
    for (control in s.controls) {
      val at = control.at
      assertTrue(control.name, at.left >= 0f && at.top >= DockView.STATUS_ROOM && at.right <= DockView.W && at.bottom <= DockView.H)
      assertTrue(control.name, at.width() >= 60f && at.height() >= 40f)
      for (other in s.controls) if (other !== control) assertFalse(android.graphics.RectF.intersects(at, other.at))
      assertEquals(View.VISIBLE, s.view.targets.getValue(control).visibility)
      assertEquals(control.text, s.view.targets.getValue(control).contentDescription.toString())
    }
    s.controller.pause().stop().destroy()
  }

  @Test fun aTapOnTheConsoleIsATapOnTheAppsButtonAndTheConsoleShowsWhatTheButtonThenSays() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    // The drill that is chosen is the one marked, and another is chosen by a tap.
    val chosen = s.controls.filter { it.checked }.map { it.name }
    assertEquals(1, chosen.size)
    val other = if (chosen.single() == "Runs") "Letters" else "Runs"
    s.tap(other)
    assertEquals(listOf(other), s.controls.filter { it.checked }.map { it.name })
    // Start starts a round, and is then Stop: the console reads the app's button, and cannot disagree with it.
    assertEquals("Start", s.control("Start").text)
    s.tap("Start")
    assertTrue(s.activity.studioRoundRunning())
    assertEquals(s.text(R.string.stop), s.control("Start").text)
    assertTrue(DiagLog.shared().text().contains("console: Start tapped"))
    // One tap that arrives as two does not stop it again.
    s.pass(DockView.TAP_GAP_MS)
    s.target("Start").performClick()
    assertFalse(s.activity.studioRoundRunning())
    s.target("Start").performClick()
    s.pass(100)
    s.target("Start").performClick()
    assertFalse(s.activity.studioRoundRunning())
    // What changes under its own steam is seen within a quarter of a second, with nothing tapped.
    val guide = s.activity.findViewById<Button>(R.id.studioGuide)
    guide.text = "Something else"
    assertNotEquals("Something else", s.view.targets.getValue(s.control("Note guide")).contentDescription.toString())
    s.pass(300)
    assertEquals("Something else", s.view.targets.getValue(s.control("Note guide")).contentDescription.toString())
    // A button the app has put away is not on the console either, and cannot be tapped there.
    guide.visibility = View.GONE
    s.pass(300)
    assertFalse(s.control("Note guide").shown)
    assertEquals(View.GONE, s.target("Note guide").visibility)
    // What the system does with the frame of a window that is put away is not the app putting its buttons away.
    s.activity.window.decorView.visibility = View.INVISIBLE
    s.pass(300)
    assertTrue(s.control("Start").shown)
    assertEquals(View.VISIBLE, s.target("Start").visibility)
    s.controller.pause().stop().destroy()
  }

  @Test fun duringARoundTheDaysGoalIsWhereSongsWas() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    assertTrue(s.control("Songs").shown)
    s.tap("Start")
    s.pass(600)
    // Songs cannot be opened in a round, and its place is not left empty: the day's count against its goal is there.
    assertFalse(s.control("Songs").shown)
    val goal = s.activity.getSharedPreferences("piano_reflex_prefs", 0).getInt("dailyGoal", 50)
    assertEquals(s.activity.studioToday(), s.view.today)
    assertEquals(goal, s.view.today.second)
    // And it can be drawn.
    val picture = android.graphics.Bitmap.createBitmap(640, 180, android.graphics.Bitmap.Config.ARGB_8888)
    s.view.draw(android.graphics.Canvas(picture))
  }

  @Test fun aTapThatAnotherPanelHasJustTakenIsNotTakenAgainByTheConsole() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    s.pass(DockView.TAP_GAP_MS)
    // One tap in the room can come as two. The first half changed what is there, and the second finds the console.
    val other = Any()
    PanelTaps.of(s.activity).taken(other)
    s.pass(100)
    s.target("Start").performClick()
    s.clock.idle()
    assertFalse(s.activity.studioRoundRunning())
    assertTrue(DiagLog.shared().text().contains("a tap 100 ms after one on another panel: taken for the same tap come twice, and ignored"))
    // A third of a second on it is a tap of its own.
    s.pass(PanelTaps.GAP_MS - 100)
    s.target("Start").performClick()
    s.clock.idle()
    assertTrue(s.activity.studioRoundRunning())
    // And the console's own taps hold the others off in the same way, but not itself.
    assertTrue(PanelTaps.of(s.activity).stray(other))
    assertFalse(PanelTaps.of(s.activity).stray(s.view))
    s.pass(PanelTaps.GAP_MS)
    assertFalse(PanelTaps.of(s.activity).stray(other))
    s.controller.pause().stop().destroy()
  }

  @Test fun menuBringsTheAppsWindowBackAndPutsItAwayAgain() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    assertFalse(s.window.isEnabled())
    s.tap("Menu")
    // Both are there: the window for what is in it, and the console to put it away again.
    assertTrue(s.window.isEnabled() && s.console.isEnabled())
    assertEquals(s.text(R.string.dock_menu_hide), s.control("Menu").text)
    s.tap("Menu")
    assertFalse(s.window.isEnabled())
    assertEquals(s.text(R.string.dock_menu), s.control("Menu").text)
    // Anything that has to be shown in the window brings it back by itself.
    s.activity.studioPanelNeeded("a test")
    assertTrue(s.window.isEnabled() && s.console.isEnabled())
    s.tap("Menu")
    assertFalse(s.window.isEnabled())
    // Away from practice the window is what the player is using: it is there, and the console is not.
    val pages = s.activity.findViewById<com.google.android.material.navigation.NavigationBarView>(R.id.nav)
    pages.selectedItemId = R.id.nav_settings
    s.clock.idle()
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled())
    // Back at practice the console is back, and the window is away again.
    pages.selectedItemId = R.id.nav_practice
    s.clock.idle()
    assertFalse(s.window.isEnabled())
    assertTrue(s.console.isEnabled())
    s.controller.pause().stop().destroy()
  }

  @Test fun theVirtualPianoTheSettingAndLeavingAllBringTheWindowBack() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    assertFalse(s.window.isEnabled())
    // The other piano is the studio's own keyboard, which hangs from the window.
    s.tap("Piano")
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled())
    s.click(R.id.studioInstrument)
    assertFalse(s.window.isEnabled())
    assertTrue(s.console.isEnabled())
    // A player who would sooner have the window says so in Settings.
    getField<android.content.SharedPreferences>(s.activity, "prefs").edit().putBoolean("spatialConsole", false).commit()
    s.studio.consoleChanged()
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled())
    getField<android.content.SharedPreferences>(s.activity, "prefs").edit().putBoolean("spatialConsole", true).commit()
    s.studio.consoleChanged()
    assertFalse(s.window.isEnabled())
    // The app is never left without its window: not when it goes out of view, and not when it is closed.
    s.pass(2000)
    s.controller.pause().stop()
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled())
    s.controller.restart().resume()
    s.clock.idle()
    assertFalse(s.window.isEnabled())
    assertTrue(s.console.isEnabled())
    // With the window asked for beside the console, the two are there. Out of view, nothing of the console is kept going.
    s.tap("Menu")
    assertTrue(s.window.isEnabled() && s.console.isEnabled())
    s.controller.pause().stop()
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled() || s.dock!!.shown)
    s.controller.restart().resume()
    s.clock.idle()
    assertTrue(s.window.isEnabled() && s.console.isEnabled())
    // Exit on the console is the app's own way out of the studio. What the device then does is not played here:
    // the studio's end, below, is what brings the window back and takes the console out of the room.
    s.tap("Menu")
    assertFalse(s.window.isEnabled())
    s.tap("Leave")
    assertTrue(DiagLog.shared().text().takeLast(600).contains("leaving, asking for the home space"))
    s.controller.pause().stop()
    assertTrue(s.window.isEnabled())
    s.controller.destroy()
    assertNull(s.dock)
  }

  @Test fun aDeviceThatStopsTheAppWhenItsWindowIsPutAwayKeepsTheWindow() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    assertFalse(s.window.isEnabled())
    // Stopped within a second and a half of the window going: that was why.
    s.pass(200)
    s.controller.pause().stop()
    assertTrue(s.window.isEnabled())
    assertTrue(DiagLog.shared().text().contains("ms after its window was put away: on this device the window stays"))
    s.controller.restart().resume()
    s.clock.idle()
    // As it was before there was a console: the window, and nothing that says the same things beside it.
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled())
    s.click(R.id.studioInstrument)
    s.click(R.id.studioInstrument)
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled())
    // The player can ask for it again: the switch in Settings turned off and on tries it once more.
    s.studio.consoleChanged()
    assertFalse(s.window.isEnabled())
    assertTrue(s.console.isEnabled())
    assertTrue(DiagLog.shared().text().contains("the console is asked for again: it is tried again"))
    // Twice running within ten seconds is taken the same way as once at once.
    s.pass(3000)
    s.controller.pause().stop()
    s.controller.restart().resume()
    s.clock.idle()
    assertFalse(s.window.isEnabled())
    s.pass(3000)
    s.controller.pause().stop()
    s.controller.restart().resume()
    s.clock.idle()
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled())
    s.controller.pause().stop().destroy()
  }

  @Test fun aPlayerWhoLeavesTheAppAMomentAfterClosingTheMenuIsNotTakenForSuchADevice() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    assertFalse(s.window.isEnabled())
    // The window has been away a good while and the app went on running: this device does not mind.
    s.pass(12_000)
    s.tap("Menu")
    assertTrue(s.window.isEnabled())
    assertTrue(DiagLog.shared().text().contains("with the app left running: this device does not mind"))
    s.tap("Menu")
    assertFalse(s.window.isEnabled())
    // So leaving the app a moment after the window went, and again, is only that.
    for (time in 1..3) {
      s.pass(200)
      s.controller.pause().stop()
      assertTrue(s.window.isEnabled())
      s.controller.restart().resume()
      s.clock.idle()
      assertFalse(s.window.isEnabled())
      assertTrue(s.console.isEnabled())
    }
    assertFalse(getField<Boolean>(s.studio, "keepPanel"))
    s.controller.pause().stop().destroy()
  }

  @Test fun untilThereIsACardAtTheKeysTheNoteToPlayIsOnACardAboveTheConsole() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val prompt = getField<PanelEntity>(s.dock!!, "prompt")
    val card = s.dock!!.card
    // Part of the console, above it: taken hold of, the two go together.
    assertSame(s.console, prompt.parent)
    assertTrue(prompt.isEnabled(false))
    assertEquals(0f, prompt.getPose().translation.x, 0f)
    assertEquals(SpatialDock.HEIGHT / 2 + SpatialDock.CARD_GAP + SpatialDock.CARD_HEIGHT / 2, prompt.getPose().translation.y, .0001f)
    // Between rounds it is the way into one.
    assertEquals(s.text(R.string.dock_card_ready) + ". " + s.text(R.string.dock_card_ready_detail).replace('\n', ' '), card.contentDescription.toString())
    assertTrue(card.offersStart && card.isClickable)
    card.performClick()
    s.clock.idle()
    assertTrue(s.activity.studioRoundRunning())
    // In a round it says what the app's window would have said: the hand, the note and the finger.
    val asked = s.activity.studioKeyboardPrompt()!!
    assertEquals(listOf(asked.hand, asked.note, asked.detail).filter { it.isNotEmpty() }.joinToString(", "), card.contentDescription.toString())
    assertFalse(card.offersStart || card.isClickable)
    // With the window asked for, the note is read there, as it always was.
    s.tap("Menu")
    assertFalse(prompt.isEnabled(false))
    s.tap("Menu")
    assertTrue(prompt.isEnabled(false))
    // Once the keys are lined up the card at the keys says it, and this one is not wanted.
    s.tap("Start")
    assertFalse(s.activity.studioRoundRunning())
    val guide = getField<RealPianoGuide>(s.studio, "guide")
    setField(guide, "span", KeyboardSpan.measure(GuidePoint(48, Vector3(.10f, .80f, -.50f)), GuidePoint(60, Vector3(.10f, .80f, -.6645f)))!!)
    s.pass(300)
    assertTrue(guide.cardUp)
    assertFalse(prompt.isEnabled(false))
    assertTrue(s.console.isEnabled())
    s.controller.pause().stop().destroy()
  }

  @Test fun onceTheKeysAreLinedUpTheConsoleStandsOverTheBackOfThePianoUnlessThePlayerMovedIt() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val before = s.console.getPose()
    val guide = getField<RealPianoGuide>(s.studio, "guide")
    // Two Cs an octave apart, the keys running away along -Z and the player at +X.
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(.10f, .80f, -.50f)), GuidePoint(60, Vector3(.10f, .80f, -.6645f)))!!
    setField(guide, "span", span)
    s.pass(300)
    val scene = s.session.scene
    val there = scene.perceptionSpace.transformPoseTo(span.standPose, scene.activitySpace)
    assertEquals(there, s.console.getPose())
    assertNotEquals(before, s.console.getPose())
    assertEquals(1f, s.console.getScale(), 0f)
    // Over the middle of the keys that were lined up, beyond them from the player, and above them: where a music stand is.
    val at = span.standPose.translation
    assertEquals(-.50f - .1645f / 2, at.z, .001f)
    assertEquals(.10f - KeyboardSpan.STAND_BACK, at.x, .001f)
    assertEquals(.80f + KeyboardSpan.STAND_UP, at.y, .001f)
    assertEquals(span.promptPose.rotation, span.standPose.rotation)
    assertTrue(DiagLog.shared().text().contains("console over the back of the piano"))
    // Taken hold of and put somewhere else, it is left there, whatever becomes of the keys.
    val mine = Pose(Vector3(.5f, 1f, -.4f), there.rotation)
    s.console.setPose(mine)
    val shifted = KeyboardSpan.measure(GuidePoint(48, Vector3(.20f, .80f, -.50f)), GuidePoint(60, Vector3(.20f, .80f, -.6645f)))!!
    setField(guide, "span", shifted)
    s.pass(600)
    assertEquals(mine, s.console.getPose())
    // It is not lost for good wherever it was left: when the app comes back into view it is back at the keys.
    s.pass(2000)
    s.controller.pause().stop()
    s.controller.restart().resume()
    s.clock.idle()
    val back = scene.perceptionSpace.transformPoseTo(shifted.standPose, scene.activitySpace)
    assertEquals(back, s.console.getPose())
    assertTrue(DiagLog.shared().text().contains("console back in its own place"))
    // The keys forgotten, it stays over the piano, which has not moved: under where the window was is nowhere the player is looking.
    setField(guide, "span", null)
    s.pass(600)
    assertEquals(back, s.console.getPose())
    assertTrue(s.console.isEnabled())
    s.controller.pause().stop().destroy()
  }

  @Test fun atTheLinedUpPianoTheAppsWindowStandsOverTheConsoleAndCanBeMovedByHand() {
    val s = Studio()
    val scene = s.session.scene
    val own = s.window.getPose()
    val ownScale = s.window.getScale()
    // It can be taken hold of, wherever it is.
    assertEquals(1, s.window.getComponentsOfType(MovableComponent::class.java).size)
    s.click(R.id.studioInstrument)
    // Until the keys are lined up there is nowhere at the piano to put it: it is where the device had it.
    s.pass(600)
    assertEquals(own, s.window.getPose())
    val guide = getField<RealPianoGuide>(s.studio, "guide")
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(.10f, .80f, -.50f)), GuidePoint(60, Vector3(.10f, .80f, -.6645f)))!!
    setField(guide, "span", span)
    s.pass(600)
    s.tap("Menu")
    assertTrue(s.window.isEnabled() && s.console.isEnabled())
    // Just over the console, leaning as it leans, and a little wider than it: not the size of something across the room.
    val console = s.console.getPose()
    val scale = StudioWindow.WIDTH / s.window.size.width
    val up = SpatialDock.HEIGHT / 2 + StudioWindow.GAP + s.window.size.height * scale / 2
    val there = s.window.getPose()
    assertEquals(0f, (there.translation - (console.translation + console.rotation * Vector3(0f, up, 0f))).length, .001f)
    assertEquals(console.rotation, there.rotation)
    assertEquals(scale, s.window.getScale(), .001f)
    assertTrue(DiagLog.shared().text().contains("the app's window over the console at the piano"))
    // On another page it is still there: what was asked for from the console is read where the console is.
    val pages = s.activity.findViewById<com.google.android.material.navigation.NavigationBarView>(R.id.nav)
    pages.selectedItemId = R.id.nav_settings
    s.pass(600)
    assertEquals(there, s.window.getPose())
    pages.selectedItemId = R.id.nav_practice
    s.pass(600)
    // Taken hold of and put somewhere else, it is left there.
    val mine = Pose(Vector3(.4f, 1.1f, -.3f), there.rotation)
    s.window.setPose(mine)
    s.pass(1200)
    assertEquals(mine, s.window.getPose())
    // When the app comes back into view it is back over the console.
    s.pass(2000)
    s.controller.pause().stop()
    s.controller.restart().resume()
    s.clock.idle()
    s.pass(600)
    assertEquals(0f, (s.window.getPose().translation - there.translation).length, .001f)
    assertTrue(DiagLog.shared().text().contains("the app's window back in its own place"))
    // With the studio's own keyboard, which hangs from it, it is back where the device had it and as large.
    s.click(R.id.studioInstrument)
    s.pass(600)
    assertEquals(own, s.window.getPose())
    assertEquals(ownScale, s.window.getScale(), 0f)
    assertTrue(s.window.isEnabled())
    s.controller.pause().stop().destroy()
  }

  @Test fun aConsoleThePlayerHasHoldOfIsLeftWhereTheyPutIt() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val guide = getField<RealPianoGuide>(s.studio, "guide")
    val grip = s.console.getComponentsOfType(MovableComponent::class.java).single()
    // The library makes these for its own tests, and offers no other way to say that a panel was taken hold of.
    val maker = MovableComponentTester::class.java.getField("Companion").get(null)!!
    val tester = maker.javaClass.getMethod("create\$scenecore_testing", MovableComponent::class.java).invoke(maker, grip) as MovableComponentTester
    val start = s.console.getPose()
    val ray = Ray(Vector3.Zero, Vector3.Forward)
    // The device says when it is taken hold of and let go. In between it is not put anywhere by the app.
    tester.triggerOnMoveStart(ray, start, Vector3.One, s.session.scene.activitySpace)
    s.clock.idle()
    setField(guide, "span", KeyboardSpan.measure(GuidePoint(48, Vector3(.10f, .80f, -.50f)), GuidePoint(60, Vector3(.10f, .80f, -.6645f)))!!)
    s.pass(600)
    assertEquals(start, s.console.getPose())
    // Let go a centimetre from where it was, which is too little to tell by looking: it is still the player's place for it.
    val mine = Pose(start.translation + Vector3(.01f, 0f, 0f), start.rotation)
    s.console.setPose(mine)
    tester.triggerOnMoveEnd(ray, mine, Vector3.One, s.session.scene.activitySpace)
    s.clock.idle()
    s.pass(600)
    assertEquals(mine, s.console.getPose())
    assertTrue(DiagLog.shared().text().contains("console moved by hand to"))
    s.controller.pause().stop().destroy()
  }

  @Test fun whileSongsAreOpenTheirOwnConsoleIsAtTheKeysAndTheTrainersMakesWay() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(s.activity, "midi"), "listener")
    midi.onDevicesChanged(listOf("MIDI piano"))
    setField(getField<RealPianoGuide>(s.studio, "guide"), "span",
      KeyboardSpan.measure(GuidePoint(48, Vector3(.10f, .80f, -.50f)), GuidePoint(60, Vector3(.10f, .80f, -.6645f)))!!)
    s.pass(300)
    s.tap("Songs")
    val songs = getField<SpatialSongs>(s.studio, "songs")
    assertTrue(songs.active && songs.showing)
    // Neither the trainer's console nor the app's window: the room has the wheel of songs and nothing else.
    assertFalse(s.console.isEnabled())
    assertFalse(s.window.isEnabled())
    // The second half of the tap that opened them, on the songs' console where the trainer's was, closes nothing.
    val close = getField<SongCarousel>(songs, "wheel").deck.close
    s.pass(100)
    close.performClick()
    s.clock.idle()
    assertTrue(songs.active)
    // Closed from the songs' own console, the trainer's is back.
    s.pass(DockView.TAP_GAP_MS)
    close.performClick()
    s.clock.idle()
    assertFalse(songs.active || songs.showing)
    assertTrue(s.console.isEnabled())
    assertFalse(s.window.isEnabled())
    // And the second half of that tap, on the trainer's console where the songs' was, does not open them again.
    s.pass(100)
    s.target("Songs").performClick()
    s.clock.idle()
    assertFalse(songs.active)
    s.controller.pause().stop().destroy()
  }

  @Test fun whileSongsAreBeingOpenedTheConsoleStaysAndSaysSo() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val songs = getField<SpatialSongs>(s.studio, "songs")
    // Opening them takes a moment the first time: asked for, and nothing of theirs up yet.
    setField(songs, "active", true)
    ReflectionHelpers.callInstanceMethod<Unit>(s.studio, "say", ReflectionHelpers.ClassParameter.from(String::class.java, s.text(R.string.song_loading)))
    ReflectionHelpers.callInstanceMethod<Unit>(s.studio, "home")
    assertTrue(s.console.isEnabled())
    assertFalse(s.window.isEnabled())
    assertEquals(s.text(R.string.song_loading), s.view.status)
    // No note to play is offered meanwhile: the keys are the songs' now.
    assertFalse(getField<PanelEntity>(s.dock!!, "prompt").isEnabled(false))
    // Once they are up, their own console is at the keys and this one makes way.
    setField(songs, "showing", true)
    ReflectionHelpers.callInstanceMethod<Unit>(s.studio, "home")
    assertFalse(s.console.isEnabled())
    assertFalse(s.window.isEnabled())
    setField(songs, "showing", false)
    setField(songs, "active", false)
    s.controller.pause().stop().destroy()
  }
}
