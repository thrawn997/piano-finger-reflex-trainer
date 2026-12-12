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
    val dock get() = getField<StudioConsole?>(studio, "dock") as? SpatialDock
    val guide get() = getField<RealPianoGuide?>(studio, "guide")
    val console get() = getField<PanelEntity>(dock!!, "panel")
    val under get() = getField<PanelEntity>(dock!!, "under")
    val modeWing get() = getField<PanelEntity>(dock!!, "modeWing")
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

    fun toggleModes() {
      pass(SpatialDock.TAP_GAP_MS)
      dock!!.toggleModes()
      clock.idle()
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

    fun pass(ms: Long) {
      ShadowSystemClock.advanceBy(Duration.ofMillis(ms))
      clock.idle()
    }

    fun animate(ms: Long) {
      clock.idleFor(Duration.ofMillis(ms))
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
    assertTrue(s.activity.studioAutoEnter())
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
    assertFalse(manual.activity.studioAutoEnter())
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
    assertTrue(s.activity.studioAutoEnter())
    s.controller.pause().stop().destroy()
  }

  @Test fun virtualPianoKeepsWindowAndRealPianoPutsUnifiedMaterialMiniDockUpBeforeAlignment() {
    val s = Studio()
    // Virtual studio: full window remains visible, and lazy mini dock is not allocated until real-piano mode.
    assertTrue(s.window.isEnabled())
    assertNull(s.dock)

    // Real piano: mini dock & depth-offset floating pill bar replace the window and sidebar stats.
    s.click(R.id.studioInstrument)
    assertFalse(s.window.isEnabled())
    assertFalse(s.statsPanel?.isEnabled() == true)
    assertNotNull(s.dock)
    assertTrue(s.dock!!.shown)
    assertTrue(s.console.isEnabled())
    assertTrue(s.under.isEnabled())
    assertSame(s.console, s.under.parent)
    assertEquals(SpatialDock.ORBITER_FORWARD, s.under.getPose().translation.z, .0001f)
    assertTrue(s.under.getPose().translation.y < 0f)
    assertFalse(s.modeWing.isEnabled(false))

    val face = s.dock!!.face
    assertTrue(face.status.contains("Play your own keyboard"))
    assertEquals(s.text(R.string.dock_align_short), face.guide.text)
    assertEquals(s.text(R.string.song_open), face.songs.text)
    assertEquals(s.text(R.string.dock_leave), face.leave.text)
    assertEquals(s.text(R.string.dock_more), s.control("Menu").text)
    assertFalse(face.menuOpen)
    assertFalse(face.modeOpen)
    assertFalse(face.canDock)
    s.controller.pause().stop().destroy()
  }

  @Test fun moreUnfurlsCompactWindowAboveMiniDockEvenBeforeAlignmentAndFoldPutsItAway() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    assertFalse(s.window.isEnabled())
    val homeScale = s.window.getScale()
    val homePose = s.window.getPose()

    // Tapping More unfurls the app window compactly directly above the mini dock, even with no aligned keys yet.
    s.tap("Menu")
    assertTrue(s.window.isEnabled() && s.console.isEnabled())
    assertTrue(s.statsPanel?.isEnabled() == true)
    assertEquals(s.text(R.string.dock_fold), s.control("Menu").text)
    assertTrue(s.dock!!.face.menuOpen)
    assertTrue(s.studioWindow!!.atKeys)
    // Frame 0 already starts compactly at the dock hinge (never flashing giant at homeScale).
    assertTrue(s.window.getScale() < homeScale)
    s.animate(StudioWindow.UNFURL_MS + 50)
    val dockPose = s.console.getPose()
    val dockScale = s.console.getScale()
    assertEquals(StudioWindow.WIDTH * dockScale, s.window.size.width * s.window.getScale(), .002f)
    val hinge = dockPose.translation + dockPose.rotation * Vector3(0f, (SpatialDock.HEIGHT / 2 + StudioWindow.GAP) * dockScale, 0f)
    val expectedRot = dockPose.rotation * Quaternion.fromAxisAngle(Vector3.Right, StudioWindow.UNFURL_TILT_DEG)
    val expected = hinge + expectedRot * Vector3(0f, s.window.size.height * s.window.getScale() / 2f, 0f)
    assertEquals(expected.x, s.window.getPose().translation.x, .002f)
    assertEquals(expected.y, s.window.getPose().translation.y, .002f)
    assertEquals(expected.z, s.window.getPose().translation.z, .002f)
    assertTrue(expectedRot.dot(s.window.getPose().rotation).let { it * it } > .9999f)

    // Fold hides the window again and restores its scale/pose on release.
    s.tap("Menu")
    assertFalse(s.window.isEnabled())
    assertFalse(s.statsPanel?.isEnabled() == true)
    assertFalse(s.studioWindow!!.atKeys)
    assertEquals(homeScale, s.window.getScale(), .001f)
    assertEquals(homePose.translation.x, s.window.getPose().translation.x, .001f)
    assertEquals(s.text(R.string.dock_more), s.control("Menu").text)

    // Anything needing the window unfurls it too, and Fold hides it again.
    s.activity.studioPanelNeeded("a test")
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

  @Test fun modeWingAndQuickPillsControlPracticeAndHideDuringActiveRound() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    assertEquals(s.text(R.string.mode_letters_short), s.dock!!.face.activeMode)
    assertEquals(s.text(R.string.dock_length_keys, 20), s.dock!!.face.lengthLabel)
    assertEquals(s.text(R.string.hands_both), s.dock!!.face.handsLabel)
    assertTrue(s.dock!!.face.lengthUsable && s.dock!!.face.handsUsable)

    // Opening the mode wing places it above the dock and hides the prompt card so they do not overlap.
    assertTrue(s.prompt.isEnabled(false))
    s.toggleModes()
    assertTrue(s.dock!!.face.modeOpen)
    assertTrue(s.modeWing.isEnabled(false))
    assertSame(s.console, s.modeWing.parent)
    assertFalse(s.prompt.isEnabled(false))

    // Choosing Both hands checks R.id.modeBoth, locks Hands to Both, and lets cue() return when wing closes.
    s.tap(s.text(R.string.mode_both))
    setField(s.dock!!, "modeOpen", false)
    callInstanceMethod<Boolean>(s.dock!!, "sync")
    s.dock!!.cue()
    assertEquals(s.text(R.string.mode_both), s.dock!!.face.activeMode)
    assertFalse(s.dock!!.face.handsUsable)
    s.cycleHands()
    assertEquals(s.text(R.string.hands_both), s.dock!!.face.handsLabel)

    // Switching to Runs re-enables hand filtering and cycling hands + round length updates prefs.
    s.toggleModes()
    s.tap(s.text(R.string.mode_runs))
    setField(s.dock!!, "modeOpen", false)
    callInstanceMethod<Boolean>(s.dock!!, "sync")
    s.dock!!.cue()
    assertEquals(s.text(R.string.mode_runs), s.dock!!.face.activeMode)
    assertTrue(s.dock!!.face.handsUsable)

    // Black keys drill is selectable from the spatial dock mode wing and keeps hand filtering enabled.
    s.toggleModes()
    assertEquals(StatsStore.MODES, s.dock!!.face.modes.size)
    s.tap(s.text(R.string.mode_black))
    setField(s.dock!!, "modeOpen", false)
    callInstanceMethod<Boolean>(s.dock!!, "sync")
    s.dock!!.cue()
    assertEquals(s.text(R.string.mode_black), s.dock!!.face.activeMode)
    assertEquals(StatsStore.BLACK, callInstanceMethod<Int>(s.activity, "mode"))
    assertTrue(s.dock!!.face.handsUsable)

    // Return to Runs before checking hand and length cyclers below.
    s.toggleModes()
    s.tap(s.text(R.string.mode_runs))
    setField(s.dock!!, "modeOpen", false)
    callInstanceMethod<Boolean>(s.dock!!, "sync")
    s.dock!!.cue()
    assertEquals(s.text(R.string.mode_runs), s.dock!!.face.activeMode)

    s.cycleHands()
    assertEquals(s.text(R.string.hand_right_title), s.dock!!.face.handsLabel)
    s.cycleHands()
    assertEquals(s.text(R.string.hand_left_title), s.dock!!.face.handsLabel)
    s.cycleHands()
    assertEquals(s.text(R.string.hands_both), s.dock!!.face.handsLabel)

    s.cycleLength()
    assertEquals(s.text(R.string.dock_length_keys, 30), s.dock!!.face.lengthLabel)
    s.cycleLength()
    assertEquals(s.text(R.string.dock_length_sprint), s.dock!!.face.lengthLabel)
    s.cycleLength()
    assertEquals(s.text(R.string.dock_length_endless), s.dock!!.face.lengthLabel)
    s.cycleLength()
    assertEquals(s.text(R.string.dock_length_keys, 10), s.dock!!.face.lengthLabel)

    // Starting a round shows today/goal progress (lighting gold once the daily goal is reached) and locks pills & mode wing.
    setField(s.activity, "todayCount", 49)
    s.tap("Start")
    assertTrue(s.activity.studioRoundRunning())
    assertFalse(s.dock!!.face.lengthUsable)
    assertFalse(s.dock!!.face.handsUsable)
    assertFalse(s.dock!!.face.modeOpen)
    assertEquals("49/50 " + s.text(R.string.dock_today), s.dock!!.face.today)
    assertFalse(s.dock!!.face.goalMet)
    s.toggleModes()
    assertFalse(s.dock!!.face.modeOpen)
    s.cycleLength()
    assertEquals(s.text(R.string.dock_length_keys, 10), s.dock!!.face.lengthLabel)

    setField(s.activity, "todayCount", 50)
    s.pass(300)
    assertEquals("50/50 " + s.text(R.string.dock_today), s.dock!!.face.today)
    assertTrue(s.dock!!.face.goalMet)

    // Double-tap and cross-panel tap guard ignore rapid taps on dock controls.
    val other = View(s.activity)
    PanelTaps.of(s.activity).taken(other)
    s.pass(100)
    s.dock!!.tap("Start") // Stopping within GAP_MS of another panel's tap is ignored.
    s.clock.idle()
    assertTrue(s.activity.studioRoundRunning())
    assertTrue(DiagLog.shared().text().contains("taken for the same tap come twice, and ignored"))
    s.pass(PanelTaps.GAP_MS - 100)
    s.dock!!.tap("Start")
    s.clock.idle()
    assertFalse(s.activity.studioRoundRunning())
    assertTrue(PanelTaps.of(s.activity).stray(other))
    assertFalse(PanelTaps.of(s.activity).stray(s.dock!!))
    s.pass(PanelTaps.GAP_MS)
    assertFalse(PanelTaps.of(s.activity).stray(other))
    s.controller.pause().stop().destroy()
  }

  @Test fun alignedKeysAndDraggedDockAnchorUnfurledWindowAndDockBringsBothBack() {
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
    // Aligned keys place the dock above the piano at scale 1 and hide the prompt card above the dock (guide card takes over).
    assertEquals(1f, s.console.getScale(), .001f)
    assertEquals(span.standPose.translation.x, s.console.getPose().translation.x, .001f)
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
    val hinge = moved.translation + moved.rotation * Vector3(0f, SpatialDock.HEIGHT / 2 + StudioWindow.GAP, 0f)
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

  @Test fun promptCardAboveConsoleStartsRoundsCoachesAndHidesWhenSongsOpen() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    assertSame(s.console, s.prompt.parent)
    assertTrue(s.prompt.isEnabled(false))
    assertEquals(s.text(R.string.dock_card_ready), s.card.contentDescription.toString().substringBefore('.'))

    // Tapping the ready card starts a round and delivers coach/answer/sprint/wrong-hand feedback to the card.
    s.card.performClick()
    s.clock.idle()
    assertTrue(s.activity.studioRoundRunning())
    s.dock!!.answered(true, "240 ms", true)
    s.dock!!.coach(3, 4, "3 in a row!")
    s.dock!!.notAsAsked("Right hand", false)
    s.dock!!.sprint(42, 60)
    s.tap("Start")
    assertFalse(s.activity.studioRoundRunning())

    // Opening Songs (once MIDI and key alignment exist) replaces the mini dock with the Songs carousel until closed.
    s.midi().onDevicesChanged(listOf("MIDI piano"))
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(-.20f, .82f, -.52f)), GuidePoint(60, Vector3(-.0355f, .82f, -.52f)))!!
    setField(s.guide!!, "span", span)
    callInstanceMethod<Unit>(s.guide!!, "updateButton")
    s.tap("Songs")
    assertTrue(s.songs.showing)
    assertFalse(s.dock!!.shown)
    assertFalse(s.console.isEnabled())
    s.controller.pause().stop().destroy()
  }

  private fun collectViews(v: View, out: MutableList<View>) {
    out += v
    if (v is android.view.ViewGroup) for (i in 0 until v.childCount) collectViews(v.getChildAt(i), out)
  }

  private inline fun <reified T : View> findViews(root: View): List<T> =
    mutableListOf<View>().apply { collectViews(root, this) }.filterIsInstance<T>()
}
