package com.pianoreflex.trainer

import android.content.Context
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
import com.pianoreflex.trainer.TrainerAudioStore.Rep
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
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpatialDockTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

  /** [reached] has a bit for each step of the path that was reached before. */
  private class Studio(enter: Boolean = true, autoIdle: Boolean = false, reached: Int = 0) {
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
      if (reached != 0) {
        prefs.edit().putInt("pathReached", reached).commit()
        callInstanceMethod<Unit>(activity, "refreshPath", ClassParameter.from(Boolean::class.javaPrimitiveType, false))
      }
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

    fun lessons(open: Boolean = true) {
      pass(SpatialDock.TAP_GAP_MS)
      dock!!.open(if (open) Page.LESSONS else Page.HOME)
      clock.idle()
    }

    /** Opens one of the lessons, or with 0 the extras, once they are up. */
    fun lesson(number: Int) {
      pass(SpatialDock.TAP_GAP_MS)
      dock!!.openLesson(number)
      clock.idle()
    }

    fun step(number: Int) {
      pass(SpatialDock.TAP_GAP_MS)
      dock!!.pickStep(number)
      clock.idle()
    }

    fun extra(drill: Int) {
      pass(SpatialDock.TAP_GAP_MS)
      dock!!.pickDrill(text(drill))
      clock.idle()
    }

    /** The extra drill that is on the card, as the console names it. */
    fun chosen() = dock!!.face.extras.single { it.button.checked }.button.text

    fun log() = DiagLog.shared().text()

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
    assertEquals("Right hand · Play 40 prompts (0 done)", face.line)
    assertEquals("all requirements of the step are listed as pills", 4, face.checks.size)
    assertEquals("Step", face.play.name)
    assertEquals(s.text(R.string.home_play), face.play.text)
    assertFalse("there is nowhere to go back to", face.away)
    assertEquals("a piano is wanted before anything else", s.text(R.string.say_connect), face.notice)
    assertEquals(s.text(R.string.dock_align_short), face.guide.text)
    assertEquals(s.text(R.string.song_open), face.songs.text)
    assertEquals(s.text(R.string.dock_close), face.close.text)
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

  @Test fun theLessonsShowWhereThePlayerIsAndAnyStepCanBePutOnTheCard() {
    val s = Studio(reached = 0b111)
    s.click(R.id.studioInstrument)
    val dock = s.dock!!
    assertEquals("Lesson 1 · Step 4 of 10", dock.face.kicker)
    assertEquals(Place.OWN, dock.face.place)
    assertFalse(dock.face.away)

    // They open at the lesson that is on the card. Nothing on them can be taken for something else than what it is.
    s.lessons()
    var face = dock.face
    assertEquals(Page.LESSONS, face.page)
    assertEquals(1, face.lesson)
    assertEquals(listOf(1, 1, 1, 1, 2, 2, 3, 4, 4, 4), face.path.map { it.lesson })
    assertEquals(listOf("Letters only", "Finger + key", "Both hands", "Runs", "Staff notes"), face.path.take(5).map { it.name })
    assertEquals(listOf(true, true, true, false, false), face.path.take(5).map { it.done })
    assertNull("one's own lesson is not somewhere else", face.looked)
    s.lessons(open = false)
    assertEquals(Page.HOME, dock.face.page)

    // A step ahead goes on the card in the words and the colour of one, and nothing is begun.
    s.lessons()
    s.lesson(2)
    assertEquals(2, dock.face.lesson)
    assertEquals("the sky shows them too", 5..6, dock.face.looked)
    s.step(5)
    face = dock.face
    assertEquals(Page.HOME, face.page)
    assertEquals(Place.AHEAD, face.place)
    assertTrue(face.away)
    assertEquals("Looking ahead · Lesson 2", face.kicker)
    assertEquals("Staff notes", face.title)
    assertEquals("Step 5 · Play 60 prompts (0 done)", face.line)
    assertEquals("looking ahead shows that step's pass criteria too", 4, face.checks.size)
    assertEquals(5, face.on)
    assertEquals("the player is where they were", 4, face.step)
    assertEquals(5..5, face.looked)
    assertFalse(s.activity.studioHost().roundRunning())
    assertTrue(s.log().contains("console: looking ahead to step 5 (lesson 2) from step 4"))

    // Playing it does not make it the player's own, and it stays on the card until they go back.
    s.tap(face.play.name)
    assertTrue(s.activity.studioHost().roundRunning())
    assertEquals(StatsStore.STAFF, s.activity.activeHistoryMode())
    assertTrue("the strip has the same colour in the round", dock.face.away)
    s.tap("Start")
    assertEquals(Place.AHEAD, dock.face.place)
    s.lessons()
    assertEquals("they open where the card is", 2, dock.face.lesson)
    s.lessons(open = false)

    // One touch back.
    s.pass(SpatialDock.TAP_GAP_MS)
    dock.backToPath()
    face = dock.face
    assertEquals(Place.OWN, face.place)
    assertEquals("Runs", face.title)
    assertEquals("Lesson 1 · Step 4 of 10", face.kicker)
    assertNull(face.looked)
    assertTrue(s.log().contains("console: back to step 4"))
    s.tap(face.play.name)
    assertEquals(StatsStore.RUNS, s.activity.activeHistoryMode())
    s.tap("Start")

    // One that was done before says so, and asks for nothing. Picking the player's own is going back as well.
    s.lessons()
    s.step(1)
    face = dock.face
    assertEquals(Place.DONE, face.place)
    assertEquals("Done · Lesson 1", face.kicker)
    assertEquals("Step 1 · good for a warm-up", face.line)
    s.lessons()
    assertEquals(1, dock.face.lesson)
    s.step(4)
    assertEquals(Place.OWN, dock.face.place)

    // Gone to the songs or the games, or out of the app, they come back to their own step.
    s.lessons()
    s.lesson(4)
    s.step(9)
    assertEquals("Scale, right hand", dock.face.title)
    dock.show(false)
    dock.show(true)
    s.pass(300)
    assertEquals(Place.OWN, dock.face.place)
    assertEquals("Runs", dock.face.title)
    s.controller.pause().stop().destroy()
  }

  @Test fun afterARoundOfSomethingElseTheWayBackIsWhatIsBright() {
    val s = Studio(reached = 0b111)
    s.click(R.id.studioInstrument)
    val dock = s.dock!!
    s.lessons()
    s.lesson(2)
    s.step(5)
    assertFalse(dock.face.news)
    setField(s.activity, "roundResult", RoundResult(20, 92, 1900, -1, 0, 0, false, -1))
    s.pass(300)
    var face = dock.face
    assertEquals("Round done · Step 5", face.kicker)
    assertEquals(s.text(R.string.home_nice), face.title)
    assertTrue(face.away && face.news && face.again)
    assertEquals(s.text(R.string.home_again), face.play.text)
    s.pass(SpatialDock.TAP_GAP_MS)
    dock.backToPath()
    face = dock.face
    assertEquals("Runs", face.title)
    assertFalse("what was played elsewhere is not news here", face.news)

    // A step whose mark is reached ahead of its turn is told of, and what is next is still the player's own.
    val history = getField<MutableList<Rep>>(s.activity, "history")
    var at = System.currentTimeMillis() - 600_000
    for (i in 0 until LessonPath.STAFF_PROMPTS) {
      at += 3000
      history.add(Rep(at, StatsStore.STAFF, true, 1 + i % 5, StatsStore.WHITE_NOTES[i % 7], 1500, true, -1, -1, -1, false, StatsStore.WHITE_NOTES[i % 7], 1))
    }
    callInstanceMethod<Unit>(s.activity, "refreshPath", ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    assertEquals("Step done — next: Runs", getField<String>(s.activity, "pathDone"))
    val told = getField<Int>(s.activity, "pathReachedNow")
    assertEquals(5, told)
    s.lessons()
    s.lesson(2)
    s.step(5)
    assertEquals("Done · Lesson 2", dock.face.kicker)
    setField(s.activity, "roundResult", RoundResult(20, 100, 1500, -1, 0, told, false, -1))
    s.pass(300)
    face = dock.face
    assertEquals("Step 5 done", face.kicker)
    assertEquals("Next: Runs", face.line)
    assertEquals(4, face.step)
    assertEquals(listOf(true, false, true, false), face.path.subList(2, 6).map { it.done })
    assertTrue(face.won && face.away && face.news)
    s.controller.pause().stop().destroy()
  }

  @Test fun anAppLeftOpenShowsTheCountOfTheDayItComesBackOn() {
    val s = Studio(reached = 0b111)
    s.click(R.id.studioInstrument)
    val dock = s.dock!!
    val host = s.activity.studioHost()
    val now = System.currentTimeMillis()
    val before = now - 2 * 86_400_000L
    val history = getField<MutableList<Rep>>(s.activity, "history")
    repeat(60) { history.add(Rep(before - 60_000 + it, StatsStore.LETTERS, true, 0, "C", 900, true, -1, -1, -1, true)) }
    repeat(5) { history.add(Rep(now - 5 + it, StatsStore.LETTERS, true, 0, "C", 900, true, -1, -1, -1, true)) }
    fun played() {
      setField(s.activity, "roundResult", RoundResult(20, 92, 1900, -1, 0, 0, false, -1))
      setField(s.activity, "roundLine", arrayOf("92% right", "Again"))
      s.pass(300)
      assertTrue(dock.face.news)
    }
    /** The app shows the day that [at] is in. */
    fun shows(at: Long) {
      callInstanceMethod<Unit>(s.activity, "updateDaily", ClassParameter.from(Long::class.javaPrimitiveType, at))
      s.pass(300)
    }
    fun goneAndBack() {
      // Left any sooner, the app takes it that the device will not have its window put away.
      s.pass(11_000)
      s.controller.pause().stop()
      s.clock.idle()
      s.controller.start().resume()
      s.pass(300)
      assertTrue(dock.shown)
    }
    fun turned() {
      RuntimeEnvironment.getApplication().sendBroadcast(android.content.Intent(android.content.Intent.ACTION_DATE_CHANGED))
      s.pass(300)
    }

    // Back on the same day, the last round can still be read of.
    played()
    shows(now)
    goneAndBack()
    assertEquals(5, dock.face.today)
    assertNotNull(host.roundSummary())
    assertFalse(s.log().contains("a new day"))

    // Back on another day the count is that day's, and what was played the day before is not news.
    shows(before)
    assertEquals(60, dock.face.today)
    goneAndBack()
    assertEquals(5, dock.face.today)
    assertFalse(dock.face.news)
    assertNull(host.roundSummary())
    assertNull(host.roundResult())
    assertTrue(s.log(), s.log().contains("a new day: 5 of 50 played in it"))

    // The day turns while the player reads how the round went: they can go on reading.
    played()
    shows(before)
    turned()
    assertEquals(5, dock.face.today)
    assertTrue(dock.face.news)
    assertNotNull(host.roundSummary())

    // It turns in a round, and the round goes on.
    s.tap("Start")
    assertTrue(host.roundRunning())
    shows(before)
    assertEquals(60, dock.face.today)
    turned()
    assertEquals(5, dock.face.today)
    assertTrue(host.roundRunning())

    // Out of view it is not looked at until the app is back.
    s.controller.pause().stop()
    turned()
    s.controller.destroy()
  }

  @Test fun theCardAtTheKeysSaysWhatATouchOfItBegins() = with(AtThePiano {
    it.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE).edit().putInt("pathReached", 0b111).commit()
  }) {
    open()
    lineUp()
    pass(500)
    val host = activity.studioHost()
    val console = getField<SpatialDock>(studio, "dock")
    val card = getField<KeyboardPromptView>(getField<RealPianoGuide>(studio, "guide"), "cardView")
    fun ends(with: String) = card.contentDescription.toString().let { assertTrue("$it, and not $with", it.endsWith(with)) }
    fun played(drill: Int) {
      card.performClick()
      pass(100)
      assertTrue(host.roundRunning())
      assertEquals(drill, host.drillMode())
      pass(PanelTaps.GAP_MS)
      assertTrue(console.tap("Start"))
      setField(activity, "roundLine", arrayOf("1.92 s average", "20 notes · 90% right\nTap here to go again"))
      studio.updateCue()
      pass(PanelTaps.GAP_MS)
    }
    ends("Tips off? Hold both Cs")
    played(StatsStore.RUNS)
    ends("Tap here to go again")

    // Something else is put on the console, and the card at the keys goes there with it and back.
    console.open(Page.LESSONS)
    pass(PanelTaps.GAP_MS)
    console.openLesson(2)
    pass(PanelTaps.GAP_MS)
    ends("Tap here to go again")
    console.pickStep(5)
    ends("Tap here for Staff notes")
    assertTrue("how the round went is still there", "20 notes · 90% right" in card.contentDescription)
    pass(PanelTaps.GAP_MS)
    played(StatsStore.STAFF)
    ends("Tap here to go again")
    console.backToPath()
    ends("Tap here for Runs")
    pass(PanelTaps.GAP_MS)
    played(StatsStore.RUNS)
    ends("Tap here to go again")

    // With that step done it is the next one that is begun, as on the console.
    activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE).edit().putInt("pathReached", 0b1111).commit()
    callInstanceMethod<Unit>(activity, "refreshPath", ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    pass(500)
    assertEquals("Staff notes", console.face.title)
    ends("Tap here for Staff notes")

    // What is chosen in the app's own window is what is begun, and it is on the console once the window is folded.
    console.tap("Menu")
    pass(PanelTaps.GAP_MS)
    assertFalse(console.face.cardUp)
    click(R.id.modeBlack)
    pass(500)
    ends("Tap here for Black keys")
    console.tap("Menu")
    pass(PanelTaps.GAP_MS)
    assertTrue(console.face.cardUp)
    assertEquals(Place.EXTRA, console.face.place)
    assertEquals("Black keys", console.face.title)
    played(StatsStore.BLACK)
    close()
  }

  @Test fun theExtrasAreTheDrillsOnNoPathWithTheLengthTheHandAndTheVoice() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val dock = s.dock!!
    s.lessons()
    s.lesson(0)
    assertEquals(0, dock.face.lesson)
    assertNull("they are nowhere in the sky", dock.face.looked)
    assertEquals("Mixed waits until there is something to mix", listOf(s.text(R.string.mode_black), s.text(R.string.mode_hold_short)), dock.face.extras.map { it.button.text })
    assertTrue(dock.face.extras.none { it.button.checked })
    assertEquals(s.text(R.string.dock_length_keys, 20), dock.face.lengthLabel)
    assertEquals(s.text(R.string.hands_both), dock.face.handsLabel)

    s.extra(R.string.mode_black)
    var face = dock.face
    assertEquals(Page.HOME, face.page)
    assertEquals(Place.EXTRA, face.place)
    assertTrue(face.away)
    assertEquals(s.text(R.string.home_extra), face.kicker)
    assertEquals(s.text(R.string.mode_black), face.title)
    assertEquals("20 keys, both hands", face.line)
    assertEquals(Mark.BLACK, face.mark)
    assertEquals("Start", face.play.name)
    assertNull(face.looked)
    assertFalse(s.activity.studioHost().roundRunning())
    assertEquals(StatsStore.BLACK, callInstanceMethod<Int>(s.activity, "mode"))
    assertTrue(s.log().contains("console: Black keys is on the card, which is no step, and the player is on step 1"))

    s.lessons()
    assertEquals("they open where the card is", 0, dock.face.lesson)
    assertEquals(s.text(R.string.mode_black), s.chosen())
    assertTrue(dock.face.handsUsable)
    for (hand in listOf(R.string.hand_right_title, R.string.hand_left_title, R.string.hands_both)) {
      s.cycleHands()
      assertEquals(s.text(hand), dock.face.handsLabel)
    }
    for (length in listOf(s.text(R.string.dock_length_keys, 30), s.text(R.string.dock_length_sprint), s.text(R.string.dock_length_endless),
      s.text(R.string.dock_length_keys, 10))) {
      s.cycleLength()
      assertEquals(length, dock.face.lengthLabel)
    }
    // When a prompt is read out: from never to at once, then to the voice that waits, and round again. The setting is the app's own.
    val shown = s.activity.resources.getStringArray(R.array.voice_options_short)
    assertEquals(shown[MainActivity.VOICE_OFF], dock.face.voiceLabel)
    assertEquals(Mark.VOICE_OFF, dock.face.voiceMark)
    for ((which, mark) in listOf(MainActivity.VOICE_NOW to Mark.VOICE, MainActivity.VOICE_LATE to Mark.VOICE_LATE, MainActivity.VOICE_OFF to Mark.VOICE_OFF)) {
      s.cycleVoice()
      assertEquals(shown[which], dock.face.voiceLabel)
      assertEquals(mark, dock.face.voiceMark)
      assertEquals(which, s.activity.voiceWhen())
      assertEquals(s.activity.voiceChoices.getChildAt(which).id, s.activity.voiceChoices.checkedButtonId)
    }
    s.lessons(open = false)

    // Both hands asks for both, whatever was chosen, so there is no hand to choose.
    s.pass(SpatialDock.TAP_GAP_MS)
    dock.backToPath()
    assertEquals(Place.OWN, dock.face.place)
    s.lessons()
    s.step(3)
    s.tap(dock.face.play.name)
    s.tap("Start")
    assertFalse(dock.face.handsUsable)
    s.cycleHands()
    assertEquals(s.text(R.string.hands_both), dock.face.handsLabel)
    s.controller.pause().stop().destroy()
  }

  @Test fun whateverIsPlayedIsOnTheCardAndARoundFoldsItAway() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val host = s.activity.studioHost()
    // Another drill is chosen in the app's own window: there is only ever one to begin, wherever it is begun.
    s.click(R.id.modeRuns)
    s.pass(300)
    var face = s.dock!!.face
    assertEquals("Runs", face.title)
    assertEquals(4, face.on)
    assertEquals(Place.AHEAD, face.place)
    s.click(R.id.btnStart)
    assertTrue(host.roundRunning())
    s.click(R.id.btnStart)
    assertEquals("Runs", s.dock!!.face.title)
    host.startRound()
    s.clock.idle()
    assertEquals("and it is what is played again", StatsStore.RUNS, host.drillMode())
    s.tap("Start")

    // A drill that was left chosen somewhere else is not what the console opens with.
    s.dock!!.show(false)
    s.click(R.id.modeStaff)
    s.dock!!.show(true)
    s.pass(300)
    assertEquals("Letters only", s.dock!!.face.title)
    assertEquals(Place.OWN, s.dock!!.face.place)
    host.startRound()
    s.clock.idle()
    assertEquals(StatsStore.LETTERS, host.drillMode())
    s.tap("Start")

    // In a round the strip counts it, and nothing on the card can be reached: it is put away once it has folded.
    s.lessons()
    s.lesson(0)
    s.extra(R.string.mode_black)
    setField(s.activity, "todayCount", 49)
    s.tap("Start")
    assertTrue(host.roundRunning())
    face = s.dock!!.face
    assertTrue(face.running)
    assertFalse(face.cardUp)
    assertEquals(20, face.length)
    assertEquals(49, face.today)
    assertEquals(50, face.goal)
    s.pass(300)
    assertFalse(s.home.isEnabled(false))
    s.lessons()
    assertEquals(Page.HOME, s.dock!!.face.page)
    s.cycleLength()
    assertEquals(s.text(R.string.dock_length_keys, 20), s.dock!!.face.lengthLabel)
    setField(s.activity, "todayCount", 50)
    s.pass(300)
    assertEquals(50, s.dock!!.face.today)

    // Double-tap and cross-panel tap guard ignore rapid taps on the console's controls.
    val other = View(s.activity)
    PanelTaps.of(s.activity).taken(other)
    s.pass(100)
    s.dock!!.tap("Start") // Stopping within GAP_MS of another panel's tap is ignored.
    s.clock.idle()
    assertTrue(host.roundRunning())
    assertTrue(s.log().contains("taken for the same tap come twice, and ignored"))
    s.pass(PanelTaps.GAP_MS - 100)
    s.dock!!.tap("Start")
    s.clock.idle()
    assertFalse(host.roundRunning())
    assertTrue("the card is back as soon as the round is over", s.home.isEnabled())
    assertEquals("a drill picked by hand stays on it", Place.EXTRA, s.dock!!.face.place)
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
    assertTrue("what still needs work stays visible after a round", face.nextGoal.contains("Play 40 prompts"))
    assertEquals(4, face.checks.size)
    assertEquals(s.text(R.string.home_again), face.play.text)
    assertTrue(face.news && face.again && face.place == Place.OWN)
    assertFalse(face.won)
    // Gone somewhere else, it is not news any more.
    s.lessons()
    s.lessons(open = false)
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
    callInstanceMethod<Unit>(activity, "refreshPath", ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    finish(RoundResult(20, 95, 780, -1, 0, 1, true, -1))
    face = s.dock!!.face
    assertEquals("Step 1 done", face.kicker)
    assertEquals(s.text(R.string.home_step_done_title), face.title)
    assertEquals("Next: Finger + key", face.line)
    assertTrue("no stale requirement pills when the step was just finished", face.checks.isEmpty())
    assertEquals("", face.nextGoal)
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

    // The app's window has the way to the home space; destroy disposes Compose composition and unparents panels.
    s.click(R.id.studioSpace)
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
    s.tap("Step")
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
    assertEquals("a round begun from the path leaves the player on it", Place.OWN, s.dock!!.face.place)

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

    val none = ConsoleActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {})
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

    val home = card("the card", face, "dock_start", "dock_tutorial", "dock_songs", "dock_games", "dock_lessons")
    val start = home.single { it.tag == "dock_start" }
    for (other in home) assertTrue("Play is the largest thing on it", start.width >= other.width)
    val ahead = face.copy(step = 8, on = 10, place = Place.AHEAD, title = s.activity.stepLabel(9))
    val before = card("the card with a step that is not the player's own", ahead, "dock_start", "dock_tutorial", "dock_songs", "dock_games", "dock_lessons", "dock_path")
    assertEquals("Play stays where it is", start.left to start.width, before.single { it.tag == "dock_start" }.let { it.left to it.width })
    val after = card("the same after a round", ahead.copy(news = true), "dock_start", "dock_tutorial", "dock_songs", "dock_games", "dock_lessons", "dock_path")
    assertEquals("the way back has the place of Play now", start.left to start.width, after.single { it.tag == "dock_path" }.let { it.left to it.width })
    card("guide slide 1", face.copy(page = Page.GUIDE, guideState = GuideState(step = 5, slide = 0)), "guide_prev", "guide_lessons", "guide_play", "guide_next")
    card("guide last slide", face.copy(page = Page.GUIDE, guideState = GuideState(step = 5, slide = 3)), "guide_prev", "guide_replay", "guide_close", "guide_play")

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
    val tabs = listOf("dock_back") + (0..4).map { "dock_lesson_$it" }
    for (lesson in 1..4) card("lesson $lesson", ahead.copy(page = Page.LESSONS, lesson = lesson),
      *(tabs + listOf("dock_lesson_guide") + face.path.filter { it.lesson == lesson }.map { "dock_step_${it.number}" }).toTypedArray())
    val drills = face.extras.map { it.button.name } + s.text(R.string.mode_mixed_short)
    assertEquals(3, drills.distinct().size)
    card("the extras", face.copy(page = Page.LESSONS, lesson = 0, extras = drills.map { DrillTile(DockButton(it, it), Mark.LETTER) }),
      *(tabs + drills.map { "dock_mode_$it" } + listOf("dock_voice", "dock_length", "dock_hands")).toTypedArray())

    val longest = face.guide.copy(text = s.text(R.string.dock_remove_short))
    val resting = strip("the strip", face.copy(guide = longest, canDock = true, today = 49), "dock_menu", "dock_guide", "dock_home", "dock_close")
    val open = strip("the strip with the window open", face.copy(menuOpen = true, guide = longest, canDock = true, today = 49),
      "dock_menu", "dock_guide", "dock_home", "dock_close")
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

    // 3. Hands cycler arriving as two taps advances only one step and cannot also fire Length or Close.
    s.pass(SpatialDock.TAP_GAP_MS)
    dock.cycleHands()
    s.clock.idle()
    assertEquals(s.text(R.string.hand_right_title), dock.face.handsLabel)
    s.pass(100)
    dock.cycleHands()
    dock.cycleLength()
    assertFalse("bounce from Hands must not close the app", dock.tap("Close"))
    s.clock.idle()
    assertEquals(s.text(R.string.hand_right_title), dock.face.handsLabel)
    assertEquals(s.text(R.string.dock_length_keys, 30), dock.face.lengthLabel)
    assertTrue(s.inStudio)

    // 4. Lessons arriving as two taps opens once; a duplicate landing on a step or a lesson does not choose it.
    s.pass(SpatialDock.TAP_GAP_MS)
    dock.open(Page.LESSONS)
    s.clock.idle()
    assertEquals(Page.LESSONS, dock.face.page)
    s.pass(80)
    dock.open(Page.LESSONS)
    assertFalse(dock.pickStep(4))
    dock.openLesson(0)
    dock.open(Page.HOME)
    s.clock.idle()
    assertEquals("the page stays when a stray second tap lands on it", Page.LESSONS, dock.face.page)
    assertEquals(1, dock.face.lesson)
    assertEquals(Place.OWN, dock.face.place)

    // Choosing a drill arriving as two taps switches once, and ignores a stray Play or the way back.
    s.pass(SpatialDock.TAP_GAP_MS)
    dock.openLesson(0)
    s.pass(SpatialDock.TAP_GAP_MS)
    assertTrue(dock.pickDrill(s.text(R.string.mode_black)))
    s.clock.idle()
    assertEquals(Page.HOME, dock.face.page)
    assertEquals(s.text(R.string.mode_black), s.chosen())
    s.pass(80)
    assertFalse(dock.pickDrill(s.text(R.string.mode_hold_short)))
    assertFalse(dock.tap("Start"))
    dock.backToPath()
    s.clock.idle()
    assertEquals(s.text(R.string.mode_black), s.chosen())
    assertEquals(Place.EXTRA, dock.face.place)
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

    // 7. Cross-panel stray taps from another panel are rejected by cyclers, Lessons, and More alike.
    s.pass(SpatialDock.TAP_GAP_MS)
    val otherPanel = View(s.activity)
    PanelTaps.of(s.activity).taken(otherPanel)
    s.pass(80)
    dock.cycleLength()
    dock.cycleHands()
    dock.open(Page.LESSONS)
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
