package com.pianoreflex.trainer

import android.content.SharedPreferences
import android.os.Looper
import android.view.View
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import com.google.android.material.navigation.NavigationBarView
import java.time.Duration
import kotlin.math.cos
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
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpatialDockTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

  private class Studio(enter: Boolean = true, autoIdle: Boolean = false) {
    val controller = kotlin.run {
      ShadowChoreographer.setPaused(true)
      ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
      shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
      Robolectric.buildActivity(MainActivity::class.java).setup()
    }
    val activity: MainActivity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val studio = getField<SpatialStudio>(activity, "studio")
    val prefs = getField<SharedPreferences>(activity, "prefs")
    val session get() = getField<Session?>(studio, "session")
    val window get() = session!!.scene.mainPanelEntity
    val statsPanel get() = getField<PanelEntity?>(studio, "statsPanel")
    val studioWindow get() = getField<StudioWindow?>(studio, "window")
    val dock get() = getField<SpatialDock?>(studio, "dock")
    val guide get() = getField<RealPianoGuide?>(studio, "guide")
    val console get() = getField<PanelEntity>(dock!!, "panel")
    val home get() = getField<PanelEntity>(dock!!, "cardPanel")
    val prompt get() = getField<PanelEntity>(dock!!, "prompt")
    val card get() = dock!!.card
    val songs get() = getField<SpatialSongs>(studio, "songs")
    val inStudio get() = getField<Boolean>(studio, "inStudio")

    init {
      if (enter) click(R.id.studioSpace)
      if (autoIdle) clock.idle()
    }

    fun click(id: Int) {
      activity.findViewById<View>(id).performClick()
      clock.idle()
    }

    fun tap(name: String) {
      pass(SpatialDock.TAP_GAP_MS)
      dock!!.tap(name)
      clock.idle()
    }

    fun drills(open: Boolean = true) {
      pass(SpatialDock.TAP_GAP_MS)
      dock!!.open(if (open) Page.DRILLS else Page.HOME)
      clock.idle()
    }

    fun choose(drill: Int) {
      drills()
      pass(SpatialDock.TAP_GAP_MS)
      dock!!.chooseDrill(text(drill))
      clock.idle()
    }

    /** The drill the app will start, as the console names it. */
    fun chosen() = dock!!.face.drills.single { it.button.checked }.button.text

    fun layBare(low: GuidePoint = GuidePoint(48, Vector3(-.20f, .82f, -.52f)), high: GuidePoint = GuidePoint(60, Vector3(-.0355f, .82f, -.52f))): KeyboardSpan {
      val span = KeyboardSpan.measure(low, high)!!
      setField(guide!!, "span", span)
      callInstanceMethod<Unit>(studio, "refresh")
      return span
    }

    fun cycleLength() {
      pass(SpatialDock.TAP_GAP_MS)
      dock!!.cycleLength()
      clock.idle()
    }

    fun cycleHands() {
      pass(SpatialDock.TAP_GAP_MS)
      dock!!.cycleHands()
      clock.idle()
    }

    fun cycleVoice() {
      pass(SpatialDock.TAP_GAP_MS)
      dock!!.cycleVoice()
      clock.idle()
    }

    fun pass(ms: Long) {
      ShadowSystemClock.advanceBy(Duration.ofMillis(ms))
      clock.idle()
    }

    fun animate(ms: Long) {
      // A frame at a time: an animation is only moved on when the looper is idled, and nothing else
      // is sure to be waiting in it to bring that about.
      var left = ms
      while (left > 0) {
        val step = minOf(left, 16L)
        clock.idleFor(Duration.ofMillis(step))
        left -= step
      }
    }

    fun text(id: Int, vararg args: Any) = activity.getString(id, *args)

    fun control(name: String) = dock!!.controls.single { it.name == name }

    fun midi(): NativeMidiController.Listener =
      getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
  }

  @Test fun opensSpatialStudioOnLaunchWhenAutoEnterIsEnabledAndRespectsManualExit() {
    val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("piano_reflex_prefs", 0)
    prefs.edit().remove("autoEnterStudio").commit()
    val s = Studio(enter = false, autoIdle = true)
    assertTrue(s.activity.studioHost().autoEnter())
    assertTrue(s.inStudio)
    assertNotNull(s.session)
    assertTrue(DiagLog.shared().text().contains("opening the spatial studio on launch"))

    // Exit switches back to Home Space and marks leftByHand so we do not immediately bounce back.
    s.click(R.id.studioSpace)
    assertTrue(getField<Boolean>(s.studio, "leftByHand"))
    assertTrue(DiagLog.shared().text().takeLast(600).contains("leaving, asking for the home space"))
    s.controller.pause().stop().destroy()

    // Turning the setting off keeps launch in Home Space until the player asks to enter.
    prefs.edit().putBoolean("autoEnterStudio", false).commit()
    val manual = Studio(enter = false, autoIdle = true)
    assertFalse(manual.activity.studioHost().autoEnter())
    assertFalse(manual.inStudio)
    assertNull(manual.session)
    manual.controller.pause().stop().destroy()
  }

  @Test fun autoEnterPrefToggleAppearsInSettingsAndSavesChoice() {
    val s = Studio()
    val pages = s.activity.findViewById<NavigationBarView>(R.id.nav)
    pages.selectedItemId = R.id.nav_settings
    s.clock.idle()
    val label = findViews<android.widget.TextView>(
      s.activity.findViewById(R.id.pageSettings)
    ).single { it.text.toString() == s.text(R.string.pref_auto_enter) }
    val row = generateSequence(label as View) { it.parent as? View }.first { it.isClickable }
    val autoEnter = row.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.rowSwitch)
    assertFalse(autoEnter.isChecked)
    row.performClick()
    s.clock.idle()
    assertTrue(s.activity.studioHost().autoEnter())
    s.controller.pause().stop().destroy()
  }

  @Test fun aRealPianoPutsTheConsoleUpInPlaceOfTheWindowBeforeAnyKeyIsFound() {
    val s = Studio()
    // On the virtual piano the app's window stays, and there is no console yet.
    assertTrue(s.window.isEnabled())
    assertNull(s.dock)

    s.click(R.id.studioInstrument)
    assertFalse(s.window.isEnabled())
    assertFalse(s.statsPanel?.isEnabled() == true)
    assertTrue(s.dock!!.shown)
    assertTrue(s.console.isEnabled())
    // The card stands on the strip and is carried by it, with a sliver of the room between them.
    assertSame(s.console, s.home.parent)
    assertTrue(s.home.isEnabled())
    val up = s.home.getPose().translation.y - s.home.size.height / 2 - s.console.size.height / 2
    assertEquals(SpatialDock.GAP, up, .0001f)
    assertFalse("the note to play has its place only while there is one", s.prompt.isEnabled(false))

    val face = s.dock!!.face
    assertEquals(Page.HOME, face.page)
    assertEquals("Lesson 1 · Step 1 of 10", face.kicker)
    assertEquals("the step to be on is what the card is called", "Letters only", face.title)
    assertEquals("0 of 40 prompts, right hand", face.line)
    assertEquals("Path", face.play.name)
    assertEquals(s.text(R.string.home_play), face.play.text)
    assertEquals("nothing else to say about where the path is", "", face.back)
    assertEquals("a piano is wanted before anything else", s.text(R.string.say_connect), face.notice)
    assertEquals(s.text(R.string.dock_align_short), face.guide.text)
    assertEquals(s.text(R.string.song_open), face.songs.text)
    assertEquals(s.text(R.string.dock_leave), face.leave.text)
    assertFalse(face.menuOpen)
    assertFalse(face.canDock)

    // With a piano to play, what is wanted is its keys; and with those found there is nothing left to ask for.
    s.midi().onDevicesChanged(listOf("MIDI piano"))
    s.pass(300)
    assertEquals(s.text(R.string.say_find_keys), s.dock!!.face.notice)
    s.layBare()
    s.pass(300)
    assertEquals("", s.dock!!.face.notice)
    s.controller.pause().stop().destroy()
  }

  @Test fun dockWithNoKeysLinedUpLeavesTheConsoleWhereThePlayerPutIt() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val dock = s.dock!!
    // The player has pulled the console near: with no keys lined up there is no piano to dock it over.
    val near = Pose(Vector3(-.08f, .01f, 1f), s.console.getPose().rotation)
    s.console.setPose(near)
    org.robolectric.util.ReflectionHelpers.setField(dock, "byHand", true)
    s.pass(SpatialDock.TAP_GAP_MS)
    org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(dock, "dockHome")
    s.clock.idle()
    assertEquals(near.translation, s.console.getPose().translation)
    assertEquals(s.text(R.string.dock_needs_keys), dock.face.notice)
    assertTrue(dock.face.canDock)
    assertTrue(DiagLog.shared().text().contains("Dock tapped with no keys lined up: the console stays where it was put"))
    s.controller.pause().stop().destroy()
  }

  @Test fun moreUnfoldsTheWindowOverTheStripInTheCardsPlaceAndFoldPutsItAway() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    assertFalse(s.window.isEnabled())
    val homeScale = s.window.getScale()
    val homePose = s.window.getPose()

    // More unfolds the app's window directly above the strip, even with no keys lined up yet. The card makes way for it.
    s.tap("Menu")
    assertTrue(s.window.isEnabled() && s.console.isEnabled())
    assertTrue(s.statsPanel?.isEnabled() == true)
    assertTrue(s.dock!!.face.menuOpen)
    assertFalse(s.dock!!.face.cardUp)
    assertTrue(s.studioWindow!!.atKeys)
    // Frame 0 already starts compactly at the dock hinge (never flashing giant at homeScale).
    assertTrue(s.window.getScale() < homeScale)
    s.animate(StudioWindow.UNFURL_MS + 50)
    val dockPose = s.console.getPose()
    val dockScale = s.console.getScale()
    assertEquals(StudioWindow.WIDTH * dockScale, s.window.size.width * s.window.getScale(), .002f)
    val hinge = dockPose.translation + dockPose.rotation * Vector3(0f, (SpatialDock.STRIP_HEIGHT / 2 + StudioWindow.GAP) * dockScale, 0f)
    val expectedRot = dockPose.rotation * Quaternion.fromAxisAngle(Vector3.Right, StudioWindow.UNFURL_TILT_DEG)
    val expected = hinge + expectedRot * Vector3(0f, s.window.size.height * s.window.getScale() / 2f, 0f)
    assertEquals(expected.x, s.window.getPose().translation.x, .002f)
    assertEquals(expected.y, s.window.getPose().translation.y, .002f)
    assertEquals(expected.z, s.window.getPose().translation.z, .002f)
    assertTrue(expectedRot.dot(s.window.getPose().rotation).let { it * it } > .9999f)
    assertFalse("nothing unseen is left in front of the window", s.home.isEnabled(false))

    // Fold hides the window again and restores its scale/pose on release, and the card comes back.
    s.tap("Menu")
    assertFalse(s.window.isEnabled())
    assertTrue(s.home.isEnabled())
    assertFalse(s.statsPanel?.isEnabled() == true)
    assertFalse(s.studioWindow!!.atKeys)
    assertEquals(homeScale, s.window.getScale(), .001f)
    assertEquals(homePose.translation.x, s.window.getPose().translation.x, .001f)
    assertFalse(s.dock!!.face.menuOpen)

    // Anything needing the window unfurls it too, and Fold hides it again.
    s.activity.studioHost().panelNeeded("a test")
    s.animate(StudioWindow.UNFURL_MS + 50)
    assertTrue(s.window.isEnabled() && s.console.isEnabled())
    assertTrue(s.studioWindow!!.atKeys)
    s.tap("Menu")
    assertFalse(s.window.isEnabled())

    // Switching away from Practice while More is closed hides the dock and shows the normal full-size window.
    val pages = s.activity.findViewById<NavigationBarView>(R.id.nav)
    pages.selectedItemId = R.id.nav_settings
    s.clock.idle()
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled())
    assertFalse(s.studioWindow!!.atKeys)
    pages.selectedItemId = R.id.nav_practice
    s.clock.idle()
    assertFalse(s.window.isEnabled())
    assertTrue(s.console.isEnabled())
    s.controller.pause().stop().destroy()
  }

  @Test fun theDrillsPageChoosesADrillALengthAndAHandAndARoundFoldsTheCardAway() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    s.drills()
    assertEquals(Page.DRILLS, s.dock!!.face.page)
    assertEquals(StatsStore.MODES, s.dock!!.face.drills.size)
    assertEquals(s.text(R.string.mode_letters_short), s.chosen())
    assertEquals("the step of the path carries the star", listOf(s.text(R.string.mode_letters_short)),
      s.dock!!.face.drills.filter { it.next }.map { it.button.text })
    assertEquals(s.text(R.string.dock_length_keys, 20), s.dock!!.face.lengthLabel)
    assertEquals(s.text(R.string.hands_both), s.dock!!.face.handsLabel)
    s.drills(open = false)
    assertEquals(Page.HOME, s.dock!!.face.page)

    // A drill picked by hand goes on the card, and nothing is begun. Both hands leaves no hand to choose.
    s.choose(R.string.mode_both)
    var face = s.dock!!.face
    assertEquals(Page.HOME, face.page)
    assertEquals(s.text(R.string.home_free), face.kicker)
    assertEquals(s.text(R.string.mode_both), face.title)
    assertEquals("20 keys, both hands", face.line)
    assertEquals("Start", face.play.name)
    assertFalse(face.byPath)
    assertFalse(s.activity.studioHost().roundRunning())
    assertFalse(face.handsUsable)
    s.cycleHands()
    assertEquals(s.text(R.string.hands_both), s.dock!!.face.handsLabel)

    s.choose(R.string.mode_black)
    assertEquals(StatsStore.BLACK, callInstanceMethod<Int>(s.activity, "mode"))
    assertTrue(s.dock!!.face.handsUsable)
    s.choose(R.string.mode_runs)
    assertEquals(s.text(R.string.mode_runs), s.chosen())

    for (hand in listOf(R.string.hand_right_title, R.string.hand_left_title, R.string.hands_both)) {
      s.cycleHands()
      assertEquals(s.text(hand), s.dock!!.face.handsLabel)
    }
    for (length in listOf(s.text(R.string.dock_length_keys, 30), s.text(R.string.dock_length_sprint), s.text(R.string.dock_length_endless),
      s.text(R.string.dock_length_keys, 10))) {
      s.cycleLength()
      assertEquals(length, s.dock!!.face.lengthLabel)
    }
    // When a prompt is read out: from never to at once, then to the voice that waits, and round again. The setting is the app's own.
    val shown = s.activity.resources.getStringArray(R.array.voice_options_short)
    assertEquals(shown[MainActivity.VOICE_OFF], s.dock!!.face.voiceLabel)
    assertEquals(Mark.VOICE_OFF, s.dock!!.face.voiceMark)
    for ((which, mark) in listOf(MainActivity.VOICE_NOW to Mark.VOICE, MainActivity.VOICE_LATE to Mark.VOICE_LATE, MainActivity.VOICE_OFF to Mark.VOICE_OFF)) {
      s.cycleVoice()
      assertEquals(shown[which], s.dock!!.face.voiceLabel)
      assertEquals(mark, s.dock!!.face.voiceMark)
      assertEquals(which, s.activity.voiceWhen())
      assertEquals(s.activity.voiceChoices.getChildAt(which).id, s.activity.voiceChoices.checkedButtonId)
    }

    // One touch goes back to the path; so does choosing its drill among the others.
    assertEquals("Step 1", s.dock!!.face.back)
    s.pass(SpatialDock.TAP_GAP_MS)
    s.dock!!.backToPath()
    assertTrue(s.dock!!.face.byPath)
    assertEquals("Path", s.dock!!.face.play.name)
    s.choose(R.string.mode_runs)
    assertFalse(s.dock!!.face.byPath)
    s.choose(R.string.mode_letters_short)
    face = s.dock!!.face
    assertTrue(face.byPath)
    assertEquals("Letters only", face.title)

    // In a round the strip counts it, and nothing on the card can be reached: it is put away once it has folded.
    s.choose(R.string.mode_runs)
    setField(s.activity, "todayCount", 49)
    s.tap("Start")
    assertTrue(s.activity.studioHost().roundRunning())
    face = s.dock!!.face
    assertTrue(face.running)
    assertFalse(face.cardUp)
    assertEquals(10, face.length)
    assertEquals(49, face.today)
    assertEquals(50, face.goal)
    s.pass(300)
    assertFalse(s.home.isEnabled(false))
    s.drills()
    assertEquals(Page.HOME, s.dock!!.face.page)
    s.cycleLength()
    assertEquals(s.text(R.string.dock_length_keys, 10), s.dock!!.face.lengthLabel)
    setField(s.activity, "todayCount", 50)
    s.pass(300)
    assertEquals(50, s.dock!!.face.today)

    // Double-tap and cross-panel tap guard ignore rapid taps on the console's controls.
    val other = View(s.activity)
    PanelTaps.of(s.activity).taken(other)
    s.pass(100)
    s.dock!!.tap("Start") // Stopping within GAP_MS of another panel's tap is ignored.
    s.clock.idle()
    assertTrue(s.activity.studioHost().roundRunning())
    assertTrue(DiagLog.shared().text().contains("taken for the same tap come twice, and ignored"))
    s.pass(PanelTaps.GAP_MS - 100)
    s.dock!!.tap("Start")
    s.clock.idle()
    assertFalse(s.activity.studioHost().roundRunning())
    assertTrue("the card is back as soon as the round is over", s.home.isEnabled())
    assertFalse("a drill picked by hand stays on it", s.dock!!.face.byPath)
    assertTrue(PanelTaps.of(s.activity).stray(other))
    assertFalse(PanelTaps.of(s.activity).stray(s.dock!!))
    s.pass(PanelTaps.GAP_MS)
    assertFalse(PanelTaps.of(s.activity).stray(other))
    s.controller.pause().stop().destroy()
  }

  @Test fun theCardSaysHowARoundWentAndWhenAStepIsDone() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val activity = s.activity
    fun finish(result: RoundResult?) {
      setField(activity, "roundResult", result)
      s.pass(300)
    }

    // A round just played is news: its words, and Again. The step it was played for is still there in the ring and the dots.
    finish(RoundResult(20, 95, 780, -1, 120, 0, false, -1))
    var face = s.dock!!.face
    assertEquals(s.text(R.string.home_round_done), face.kicker)
    assertEquals(s.text(R.string.home_quicker), face.title)
    assertEquals("0.78 s · 95% right · 0.12 s faster", face.line)
    assertEquals(s.text(R.string.home_again), face.play.text)
    assertTrue(face.again && face.byPath)
    assertFalse(face.won)
    // Gone somewhere else, it is not news any more.
    s.drills()
    s.drills(open = false)
    assertEquals("Letters only", s.dock!!.face.title)
    assertEquals(s.text(R.string.home_play), s.dock!!.face.play.text)

    // Every right answer, an even run, and a best each have their own word.
    finish(RoundResult(20, 100, 900, -1, 0, 0, false, -1))
    assertEquals(s.text(R.string.home_flawless), s.dock!!.face.title)
    finish(RoundResult(10, 92, 900, 84, 0, 0, false, -1))
    assertEquals(s.text(R.string.home_nice), s.dock!!.face.title)
    assertEquals("84% even · 92% right", s.dock!!.face.line)
    finish(RoundResult(41, 96, 900, -1, 0, 0, true, -1))
    assertEquals(s.text(R.string.home_best), s.dock!!.face.title)
    assertTrue(s.dock!!.face.won)

    // And a step done is told above everything else, with the next one to press.
    s.prefs.edit().putInt("pathReached", 1).commit()
    callInstanceMethod<Unit>(activity, "refreshPath", org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    finish(RoundResult(20, 95, 780, -1, 0, 1, true, -1))
    face = s.dock!!.face
    assertEquals("Step 1 done", face.kicker)
    assertEquals(s.text(R.string.home_step_done_title), face.title)
    assertEquals("Next: Finger + key", face.line)
    assertEquals(s.text(R.string.home_next_step), face.play.text)
    assertEquals(2, face.step)
    assertTrue(face.won && !face.again)
    s.controller.pause().stop().destroy()
  }

  @Test fun everythingTheConsoleIsToldIsSaidInAFewWords() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val short = getField<Lazy<Map<String, String>>>(s.studio, "short\$delegate").value
    assertTrue(short.size > 20)
    for ((long, said) in short) assertTrue("\"$said\" is a line, not \"$long\"", said.length <= 66)
    // Whatever the note guide can say is among them: none of its sentences reaches the console as it was written for the window.
    val strings = R.string::class.java.fields.filter { it.name.startsWith("guide_") }.associate { it.name to s.activity.getString(it.getInt(null)) }
    val sentences = strings.filter { (name, text) -> text.length > 66 && !name.startsWith("guide_card") }
    assertEquals(emptyList<String>(), sentences.filter { it.value !in short }.keys.toList())
    s.controller.pause().stop().destroy()
  }

  @Test fun theConsoleStandsOverTheKeysAndTheWindowFollowsItWhenItIsDraggedAndDockedAgain() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val low = GuidePoint(48, Vector3(-.20f, .82f, -.52f))
    val high = GuidePoint(60, Vector3(-.0355f, .82f, -.52f))
    val span = KeyboardSpan.measure(low, high)!!
    setField(s.guide!!, "span", span)
    callInstanceMethod<Unit>(s.guide!!, "cardView")
    callInstanceMethod<Unit>(s.guide!!, "updateButton")
    s.guide!!.show(true)
    callInstanceMethod<Unit>(s.studio, "refresh")
    s.pass(300)
    assertEquals(s.text(R.string.dock_remove_short), s.dock!!.face.guide.text)
    // Lined-up keys place the console above the piano at scale 1, its middle where a console belongs.
    assertEquals(1f, s.console.getScale(), .001f)
    assertEquals(span.standPose.translation.x, s.console.getPose().translation.x, .001f)
    val foot = s.console.getPose() .let { it.translation - it.rotation * Vector3(0f, SpatialDock.STRIP_HEIGHT / 2, 0f) }
    assertEquals(0f, (foot + span.standPose.rotation * Vector3(0f, SpatialDock.HEIGHT / 2, 0f) - span.standPose.translation).length, .0005f)
    assertFalse(s.prompt.isEnabled(false))
    val guideCard = getField<PanelEntity>(s.guide!!, "card")
    assertTrue("idle Play card visible between rounds while menu is closed", guideCard.isEnabled())
    // Window stays released while hidden so stale poses never lock out a later More tap.
    assertFalse(s.studioWindow!!.atKeys)

    // Simulate dragging the mini dock aside by hand: Dock pill appears, and tapping More anchors StudioWindow above the new spot.
    val moved = Pose(Vector3(.35f, 1.05f, -.40f), KeyboardSpan.leaning(Quaternion.Identity))
    s.console.setPose(moved)
    setField(s.dock!!, "byHand", true)
    callInstanceMethod<Boolean>(s.dock!!, "sync")
    assertTrue(s.dock!!.face.canDock)

    s.tap("Menu")
    s.animate(StudioWindow.UNFURL_MS + 50)
    assertTrue(s.window.isEnabled())
    // Opening More suppresses the floating idle Play card so it never sits in front of the menu.
    assertFalse("idle Play card hides while More menu is open", guideCard.isEnabled())
    val hinge = moved.translation + moved.rotation * Vector3(0f, SpatialDock.STRIP_HEIGHT / 2 + StudioWindow.GAP, 0f)
    val expectedRot = moved.rotation * Quaternion.fromAxisAngle(Vector3.Right, StudioWindow.UNFURL_TILT_DEG)
    val expected = hinge + expectedRot * Vector3(0f, s.window.size.height * s.window.getScale() / 2f, 0f)
    assertEquals(expected.x, s.window.getPose().translation.x, .002f)
    assertEquals(expected.y, s.window.getPose().translation.y, .002f)
    assertEquals(expected.z, s.window.getPose().translation.z, .002f)

    // Snapping Dock home clears byHand, puts console back over the piano keys, and brings the unfurled window back automatically.
    s.pass(SpatialDock.TAP_GAP_MS)
    callInstanceMethod<Unit>(s.dock!!, "dockHome")
    s.clock.idle()
    assertFalse(s.dock!!.face.canDock)
    assertEquals(span.standPose.translation.x, s.console.getPose().translation.x, .002f)
    assertEquals(span.standPose.translation.x, s.window.getPose().translation.x, .002f)

    // Folding the menu hides the window and brings the idle Play card cleanly back over the keys.
    s.tap("Menu")
    assertFalse(s.window.isEnabled())
    assertTrue("idle Play card returns once menu folds", guideCard.isEnabled())
    s.controller.pause().stop().destroy()
  }

  @Test fun moreRecoversFromCompositorResetAndStaysHingedAcrossSettingsUntilFold() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(-.20f, .82f, -.52f)), GuidePoint(60, Vector3(-.0355f, .82f, -.52f)))!!
    setField(s.guide!!, "span", span)
    callInstanceMethod<Unit>(s.guide!!, "cardView")
    callInstanceMethod<Unit>(s.guide!!, "updateButton")
    s.guide!!.show(true)
    callInstanceMethod<Unit>(s.studio, "refresh")
    s.pass(300)

    // Tap More to unfurl compactly above the mini dock.
    s.tap("Menu")
    s.animate(StudioWindow.UNFURL_MS + 50)
    val targetPose = s.window.getPose()
    val targetScale = s.window.getScale()

    // Simulate SceneCore snapping mainPanelEntity back to full-size background origin (0,0,0) scale 1.75.
    s.window.setPose(Pose())
    s.window.setScale(1.75f)
    s.pass(600)
    // StudioWindow does NOT treat the compositor snap as a user drag and re-pins the window to the dock hinge.
    assertEquals(targetScale, s.window.getScale(), .002f)
    assertEquals(targetPose.translation.x, s.window.getPose().translation.x, .003f)
    assertEquals(targetPose.translation.y, s.window.getPose().translation.y, .003f)
    assertEquals(targetPose.translation.z, s.window.getPose().translation.z, .003f)

    // Switching to Settings inside More keeps the mini dock underneath and keeps the window hinged above it.
    val pages = s.activity.findViewById<NavigationBarView>(R.id.nav)
    pages.selectedItemId = R.id.nav_settings
    s.clock.idle()
    assertTrue(s.console.isEnabled())
    assertTrue(s.window.isEnabled())
    assertTrue(s.studioWindow!!.atKeys)
    assertEquals(targetScale, s.window.getScale(), .002f)

    // Tapping Fold while on Settings folds the window away and returns cleanly to Practice.
    s.tap("Menu")
    assertEquals(R.id.nav_practice, pages.selectedItemId)
    assertFalse(s.window.isEnabled())
    assertTrue(s.console.isEnabled())
    s.controller.pause().stop().destroy()
  }

  @Test fun virtualPianoPreferenceAndLifecycleBringTheFullWindowBack() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    assertFalse(s.window.isEnabled())

    // Opening More and switching to Virtual Piano inside it resets menuOpen and restores the normal window.
    s.tap("Menu")
    assertTrue(s.window.isEnabled() && s.console.isEnabled())
    s.click(R.id.studioInstrument)
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled())
    assertFalse(getField<Boolean>(s.studio, "menuOpen"))
    assertFalse(s.studioWindow!!.atKeys)
    s.click(R.id.studioInstrument)
    assertFalse(s.window.isEnabled())
    assertTrue(s.console.isEnabled())

    // Disabling spatialConsole in Settings puts the dock away and keeps the window.
    s.prefs.edit().putBoolean("spatialConsole", false).commit()
    s.studio.consoleChanged()
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled())
    s.prefs.edit().putBoolean("spatialConsole", true).commit()
    s.studio.consoleChanged()
    assertFalse(s.window.isEnabled())

    // Stopping restores the full window so Android never sees an activity without a window; resuming brings back the dock.
    s.pass(2000)
    s.controller.pause().stop()
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled() || s.dock!!.shown)
    s.controller.restart().resume()
    s.clock.idle()
    assertFalse(s.window.isEnabled())
    assertTrue(s.console.isEnabled() && s.dock!!.shown)

    // Exit closes out of Spatial Studio cleanly; destroy disposes Compose composition and unparents panels.
    s.tap("Leave")
    assertTrue(DiagLog.shared().text().takeLast(600).contains("leaving, asking for the home space"))
    s.controller.pause().stop().destroy()
    assertNull(s.dock)
  }

  @Test fun aDeviceThatStopsTheAppWhenItsWindowIsPutAwayKeepsTheWindow() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    assertFalse(s.window.isEnabled())
    s.pass(200)
    s.controller.pause().stop()
    assertTrue(s.window.isEnabled())
    assertTrue(DiagLog.shared().text().contains("ms after its window was put away: on this device the window stays"))
    s.controller.restart().resume()
    s.clock.idle()
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled())
    s.click(R.id.studioInstrument)
    s.click(R.id.studioInstrument)
    assertTrue(s.window.isEnabled())
    assertFalse(s.console.isEnabled())
    s.studio.consoleChanged()
    assertFalse(s.window.isEnabled())
    assertTrue(s.console.isEnabled())
    assertTrue(DiagLog.shared().text().contains("the console is asked for again: it is tried again"))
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
    s.pass(12_000)
    s.tap("Menu")
    assertTrue(s.window.isEnabled())
    assertTrue(DiagLog.shared().text().contains("with the app left running: this device does not mind"))
    s.tap("Menu")
    assertFalse(s.window.isEnabled())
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

  @Test fun theNoteToPlayTakesTheCardsPlaceWhileThereIsNoneAtTheKeysAndSongsPutTheConsoleAway() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    assertSame(s.console, s.prompt.parent)
    assertFalse(s.prompt.isEnabled(false))

    // No keys are lined up, so nothing can be shown at them: the note to play stands where the card was.
    s.tap("Path")
    assertTrue(s.activity.studioHost().roundRunning())
    assertTrue(s.prompt.isEnabled(false))
    assertTrue(s.card.contentDescription.toString().isNotEmpty())
    s.dock!!.answered(true, "240 ms", true)
    s.dock!!.coach(3, 4, "3 in a row!")
    s.dock!!.notAsAsked("Right hand", false)
    s.dock!!.sprint(42, 60)
    s.tap("Start")
    assertFalse(s.activity.studioHost().roundRunning())
    assertFalse(s.prompt.isEnabled(false))
    assertTrue("a round begun from the path leaves the player on it", s.dock!!.face.byPath)

    // Songs, once there is a piano and its keys are lined up, take the console's place until they are closed.
    s.midi().onDevicesChanged(listOf("MIDI piano"))
    s.layBare()
    callInstanceMethod<Unit>(s.guide!!, "updateButton")
    s.tap("Songs")
    assertTrue(s.songs.showing)
    assertFalse(s.dock!!.shown)
    assertFalse(s.console.isEnabled())
    s.controller.pause().stop().destroy()
  }

  @Test fun everythingOnTheConsoleIsLargeEnoughToPressAndClearOfItsNeighbours() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    // From the eyes of a seated player, 30 cm in front of the keys and 37 cm above them, to the console over a real keyboard.
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(0f, .80f, -.50f)), GuidePoint(72, Vector3(.329f, .80f, -.50f)))!!
    val eyes = Vector3(span.standPose.translation.x, .80f + .37f, -.50f + .30f)
    assertEquals(SpatialDock.READING_DISTANCE_M, (span.standPose.translation - eyes).length, .001f)
    assertTrue("read from about half a metre", SpatialDock.READING_DISTANCE_M in .50f.. .65f)
    val stand = Pose(span.standPose.translation - span.standPose.rotation * Vector3(0f, (SpatialDock.HEIGHT - SpatialDock.STRIP_HEIGHT) / 2, 0f), span.standPose.rotation)
    val card = Pose(stand.translation + stand.rotation * s.home.getPose().translation, stand.rotation)

    fun check(name: String, panel: Pose, height: Float, targets: List<TargetMm>, clear: Float, width: Float = SpatialDock.WIDTH) {
      val wide = width * 1000f
      val high = height * 1000f
      assertTrue(name, targets.isNotEmpty())
      for (t in targets) {
        val at = Vector3(((t.left + t.right) / 2 - wide / 2) / 1000f, (high / 2 - (t.top + t.bottom) / 2) / 1000f, 0f)
        val away = (panel.translation + panel.rotation * at - eyes).length
        val least = maxOf(SpatialDock.minTargetMm(away), SpatialDock.MIN_TARGET_DP * SpatialDock.MM_PER_DP) - .01f
        assertTrue("$name/${t.tag}: ${t.width} by ${t.height} mm at $away m, and it takes $least", t.width >= least && t.height >= least)
        assertTrue("$name/${t.tag} is on the panel", t.left >= 0 && t.top >= 0 && t.right <= wide + .05f && t.bottom <= high + .05f)
      }
      for (i in targets.indices) for (j in i + 1 until targets.size) {
        val gap = targets[i].gapTo(targets[j])
        assertTrue("$name: ${targets[i].tag} and ${targets[j].tag} are $gap mm apart, and $clear is wanted", gap >= clear)
      }
    }

    val none = ConsoleActions({}, {}, {}, {}, {}, {}, {}, {})
    val face = s.dock!!.face
    fun card(name: String, face: DockFace, vararg tags: String): List<TargetMm> {
      val found = targetsMm(s.activity, SpatialDock.CARD_HEIGHT) { HomeCard(face, none) }
      assertEquals(name, tags.toSet(), found.map { it.tag }.toSet())
      check(name, card, SpatialDock.CARD_HEIGHT, found, 5.9f)
      return found
    }
    fun strip(name: String, face: DockFace, vararg tags: String): List<TargetMm> {
      val found = targetsMm(s.activity, SpatialDock.STRIP_HEIGHT) { ConsoleStrip(face, none) }
      assertEquals(name, tags.toSet(), found.map { it.tag }.toSet())
      check(name, stand, SpatialDock.STRIP_HEIGHT, found, 5.9f)
      return found
    }

    val home = card("the card", face, "dock_start", "dock_songs", "dock_games", "dock_drills")
    val start = home.single { it.tag == "dock_start" }
    for (other in home) assertTrue("Play is the largest thing on it", start.width >= other.width)
    card("the card with a drill picked by hand", face.copy(byPath = false, back = s.text(R.string.home_back_to_step, 10), title = s.text(R.string.mode_staff_bass)),
      "dock_start", "dock_songs", "dock_games", "dock_drills", "dock_path")

    // The card of a game stands where this one did, and its Stop behind the right end of the keys.
    val offers = listOf(GameOffer(GameMark.STAR, "Falling stars", "", "99,990"), GameOffer(GameMark.CONSTELLATION, "Echo", "", "43 of 43"),
      GameOffer(GameMark.NOTES, "Jam", "", "Paper lanterns"))
    for ((name, end) in listOf("before a game" to null, "after one" to GameEnd("Wave 12", "12,340", null, listOf(GameLine("148 stars")), false))) {
      val found = targetsMm(s.activity, SpatialDock.CARD_HEIGHT) { GameCard(GamesFace(offers, 0, end), {}, {}) {} }
      assertEquals(name, setOf("game_start", "game_leave") + if (end == null) setOf("game_0", "game_1", "game_2") else emptySet(), found.map { it.tag }.toSet())
      check(name, card, SpatialDock.CARD_HEIGHT, found, 5.9f)
    }
    val aside = eyes + Vector3(SpatialGames.STOP_ASIDE, SpatialGames.STOP_UP - .37f, -.30f - SpatialGames.STOP_BACK)
    check("in a game", Pose(aside), SpatialGames.STOP_HEIGHT, targetsMm(s.activity, SpatialGames.STOP_HEIGHT, SpatialGames.STOP_WIDTH, SpatialGames.STOP_UNITS) { GameStop {} },
      5.9f, SpatialGames.STOP_WIDTH)
    val eight = face.drills.map { it.button.name } + s.text(R.string.mode_mixed_short)
    assertEquals(StatsStore.MODES + 1, eight.distinct().size)
    card("the drills", face.copy(page = Page.DRILLS, drills = eight.map { DrillTile(DockButton(it, it), Mark.LETTER) }),
      *(eight.map { "dock_mode_$it" } + listOf("dock_back", "dock_voice", "dock_length", "dock_hands")).toTypedArray())

    val longest = face.guide.copy(text = s.text(R.string.dock_remove_short))
    val resting = strip("the strip", face.copy(guide = longest, canDock = true, today = 49), "dock_menu", "dock_guide", "dock_home", "dock_leave")
    val open = strip("the strip with the window open", face.copy(menuOpen = true, guide = longest, canDock = true, today = 49),
      "dock_menu", "dock_guide", "dock_home", "dock_leave")
    for (t in resting) assertEquals("${t.tag} stays where it is", t.left, open.single { it.tag == t.tag }.left, .01f)
    strip("the strip in a round", face.copy(running = true, done = 12, length = 20), "dock_start")

    // Between the card's lowest button and the strip's there is more than a slip of the hand.
    val between = SpatialDock.CARD_HEIGHT * 1000f - start.bottom + SpatialDock.GAP * 1000f + resting.minOf { it.top }
    assertTrue("$between mm between the card's buttons and the strip's", between >= 20f)

    // And the whole console clears the card at the keys, seen from the player's seat.
    val cardTopUp = (span.promptPose.translation.y - .80f) + RealPianoGuide.CARD_HEIGHT / 2f
    val foot = (span.standPose.translation.y - .80f) - SpatialDock.HEIGHT / 2f * cos(Math.toRadians(26.0)).toFloat()
    assertTrue("the strip's foot ($foot m) clears the card at the keys ($cardTopUp m)", foot > cardTopUp)
    s.controller.pause().stop().destroy()
  }

  @Test fun oneTapArrivingAsTwoStillDoesOneThingAcrossTheConsole() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val dock = s.dock!!

    // 1. More arriving as two taps opens once and does NOT immediately hit Fold;
    //    a stray bounce onto Length or Hands is ignored too.
    s.pass(SpatialDock.TAP_GAP_MS)
    assertTrue(dock.tap("Menu"))
    s.clock.idle()
    assertTrue(dock.face.menuOpen)
    s.pass(80)
    assertFalse("duplicate tap must not fold the just-opened menu", dock.tap("Menu"))
    dock.cycleLength()
    dock.cycleHands()
    s.clock.idle()
    assertTrue(dock.face.menuOpen)
    assertEquals(s.text(R.string.dock_length_keys, 20), dock.face.lengthLabel)
    assertEquals(s.text(R.string.hands_both), dock.face.handsLabel)

    // Fold arriving as two taps closes once and does NOT immediately reopen More.
    s.pass(SpatialDock.TAP_GAP_MS)
    assertTrue(dock.tap("Menu"))
    s.clock.idle()
    assertFalse(dock.face.menuOpen)
    s.pass(SpatialDock.TAP_GAP_MS - 1)
    assertFalse("duplicate tap just under TAP_GAP_MS must not reopen More", dock.tap("Menu"))
    s.clock.idle()
    assertFalse(dock.face.menuOpen)

    // 2. Length cycler arriving as two taps advances only one step and cannot also fire Hands or Menu.
    s.pass(SpatialDock.TAP_GAP_MS)
    dock.cycleLength()
    s.clock.idle()
    assertEquals(s.text(R.string.dock_length_keys, 30), dock.face.lengthLabel)
    s.pass(100)
    dock.cycleLength()
    dock.cycleHands()
    assertFalse(dock.tap("Menu"))
    s.clock.idle()
    assertEquals(s.text(R.string.dock_length_keys, 30), dock.face.lengthLabel)
    assertEquals(s.text(R.string.hands_both), dock.face.handsLabel)
    assertFalse(dock.face.menuOpen)

    // 3. Hands cycler arriving as two taps advances only one step and cannot also fire Length or Exit.
    s.pass(SpatialDock.TAP_GAP_MS)
    dock.cycleHands()
    s.clock.idle()
    assertEquals(s.text(R.string.hand_right_title), dock.face.handsLabel)
    s.pass(100)
    dock.cycleHands()
    dock.cycleLength()
    assertFalse("bounce from Hands must not trigger Exit", dock.tap("Leave"))
    s.clock.idle()
    assertEquals(s.text(R.string.hand_right_title), dock.face.handsLabel)
    assertEquals(s.text(R.string.dock_length_keys, 30), dock.face.lengthLabel)
    assertTrue(s.inStudio)

    // 4. Drills arriving as two taps opens once; a duplicate landing on a drill does not choose it.
    s.pass(SpatialDock.TAP_GAP_MS)
    dock.open(Page.DRILLS)
    s.clock.idle()
    assertEquals(Page.DRILLS, dock.face.page)
    s.pass(80)
    dock.open(Page.DRILLS)
    assertFalse(dock.chooseDrill(s.text(R.string.mode_runs)))
    dock.open(Page.HOME)
    s.clock.idle()
    assertEquals("the page stays when a stray second tap lands on it", Page.DRILLS, dock.face.page)
    assertEquals(s.text(R.string.mode_letters_short), s.chosen())

    // Choosing a drill arriving as two taps switches once, and ignores a stray Play or second drill.
    s.pass(SpatialDock.TAP_GAP_MS)
    assertTrue(dock.chooseDrill(s.text(R.string.mode_runs)))
    s.clock.idle()
    assertEquals(Page.HOME, dock.face.page)
    assertEquals(s.text(R.string.mode_runs), s.chosen())
    s.pass(80)
    assertFalse(dock.chooseDrill(s.text(R.string.mode_black)))
    assertFalse(dock.tap("Start"))
    dock.backToPath()
    s.clock.idle()
    assertEquals(s.text(R.string.mode_runs), s.chosen())
    assertFalse(dock.face.byPath)
    assertFalse(s.activity.studioHost().roundRunning())

    // 5. Start and Stop arriving as two taps each toggle only once.
    s.pass(SpatialDock.TAP_GAP_MS)
    assertTrue(dock.tap("Start"))
    s.clock.idle()
    assertTrue(s.activity.studioHost().roundRunning())
    s.pass(100)
    assertFalse("duplicate tap on Start must not immediately Stop", dock.tap("Start"))
    s.clock.idle()
    assertTrue(s.activity.studioHost().roundRunning())

    s.pass(SpatialDock.TAP_GAP_MS)
    assertTrue(dock.tap("Start"))
    s.clock.idle()
    assertFalse(s.activity.studioHost().roundRunning())
    s.pass(100)
    assertFalse("duplicate tap on Stop must not immediately restart", dock.tap("Start"))
    s.clock.idle()
    assertFalse(s.activity.studioHost().roundRunning())

    // 6. Dock arriving as two taps snaps home once and blocks a stray tap onto another dock control.
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(-.20f, .82f, -.52f)), GuidePoint(60, Vector3(-.0355f, .82f, -.52f)))!!
    setField(s.guide!!, "span", span)
    callInstanceMethod<Unit>(s.studio, "refresh")
    s.pass(SpatialDock.TAP_GAP_MS)
    s.console.setPose(Pose(Vector3(.35f, 1.05f, -.40f), KeyboardSpan.leaning(Quaternion.Identity)))
    setField(dock, "byHand", true)
    callInstanceMethod<Boolean>(dock, "sync")
    assertTrue(dock.face.canDock)
    callInstanceMethod<Unit>(dock, "dockHome")
    s.clock.idle()
    assertFalse(dock.face.canDock)
    assertEquals(span.standPose.translation.x, s.console.getPose().translation.x, .002f)
    s.pass(80)
    callInstanceMethod<Unit>(dock, "dockHome")
    assertFalse("bounce after Dock reset must not start a round", dock.tap("Start"))
    s.clock.idle()
    assertFalse(s.activity.studioHost().roundRunning())

    // 7. Cross-panel stray taps from another panel are rejected by cyclers, Drills, and More alike.
    s.pass(SpatialDock.TAP_GAP_MS)
    val otherPanel = View(s.activity)
    PanelTaps.of(s.activity).taken(otherPanel)
    s.pass(80)
    dock.cycleLength()
    dock.cycleHands()
    dock.open(Page.DRILLS)
    assertFalse(dock.tap("Menu"))
    s.clock.idle()
    assertEquals(s.text(R.string.dock_length_keys, 30), dock.face.lengthLabel)
    assertEquals(s.text(R.string.hand_right_title), dock.face.handsLabel)
    assertEquals(Page.HOME, dock.face.page)
    assertFalse(dock.face.menuOpen)

    // Once PanelTaps.GAP_MS has elapsed, every control responds normally again.
    s.pass(PanelTaps.GAP_MS)
    dock.cycleLength()
    s.clock.idle()
    assertEquals(s.text(R.string.dock_length_sprint), dock.face.lengthLabel)
    s.controller.pause().stop().destroy()
  }

  private fun collectViews(v: View, out: MutableList<View>) {
    out += v
    if (v is android.view.ViewGroup) for (i in 0 until v.childCount) collectViews(v.getChildAt(i), out)
  }

  private inline fun <reified T : View> findViews(root: View): List<T> =
    mutableListOf<View>().apply { collectViews(root, this) }.filterIsInstance<T>()
}
