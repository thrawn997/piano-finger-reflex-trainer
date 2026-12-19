package com.pianoreflex.trainer

import android.content.SharedPreferences
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import com.google.android.material.navigation.NavigationBarView
import java.time.Duration
import kotlin.math.cos
import kotlin.math.hypot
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
    assertEquals(s.text(R.string.dock_needs_keys), dock.face.status)
    assertTrue(dock.face.canDock)
    assertTrue(DiagLog.shared().text().contains("Dock tapped with no keys lined up: the console stays where it was put"))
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
    assertTrue(s.activity.studioHost().roundRunning())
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
    assertTrue(s.activity.studioHost().roundRunning())
    assertTrue(DiagLog.shared().text().contains("taken for the same tap come twice, and ignored"))
    s.pass(PanelTaps.GAP_MS - 100)
    s.dock!!.tap("Start")
    s.clock.idle()
    assertFalse(s.activity.studioHost().roundRunning())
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
    assertTrue(s.activity.studioHost().roundRunning())
    s.dock!!.answered(true, "240 ms", true)
    s.dock!!.coach(3, 4, "3 in a row!")
    s.dock!!.notAsAsked("Right hand", false)
    s.dock!!.sprint(42, 60)
    s.tap("Start")
    assertFalse(s.activity.studioHost().roundRunning())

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

  private data class TargetRectMm(val tag: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
  }

  private fun dockPalette(): ColorScheme {
    val field = Class.forName("com.pianoreflex.trainer.SpatialDockKt").getDeclaredField("DockPalette").apply { isAccessible = true }
    return field.get(null) as ColorScheme
  }

  private fun measurePanelTargetsMm(
    activity: MainActivity,
    widthMeters: Float,
    heightMeters: Float,
    units: Float,
    content: @Composable () -> Unit,
  ): List<TargetRectMm> {
    val scale = 2
    val widthPx = (units * scale).toInt()
    val heightPx = (units * (heightMeters / widthMeters) * scale).toInt()
    val palette = dockPalette()
    val host = FrameLayout(activity).apply {
      setViewTreeLifecycleOwner(activity)
      setViewTreeViewModelStoreOwner(activity)
      setViewTreeSavedStateRegistryOwner(activity)
    }
    val compose = ComposeView(activity).apply {
      setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
      setViewTreeLifecycleOwner(activity)
      setViewTreeViewModelStoreOwner(activity)
      setViewTreeSavedStateRegistryOwner(activity)
      setContent {
        BoxWithConstraints(Modifier.fillMaxSize()) {
          val density = (constraints.maxWidth.toFloat() / units).takeIf { it > 0f } ?: LocalDensity.current.density
          CompositionLocalProvider(LocalDensity provides Density(density, 1f)) {
            MaterialTheme(colorScheme = palette, content = content)
          }
        }
      }
    }
    host.addView(compose, FrameLayout.LayoutParams(widthPx, heightPx))
    val decor = activity.window.decorView as ViewGroup
    decor.addView(host, ViewGroup.LayoutParams(widthPx, heightPx))
    try {
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
      repeat(2) {
        host.measure(MeasureSpec.makeMeasureSpec(widthPx, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY))
        host.layout(0, 0, widthPx, heightPx)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
      }
      val rootForTest = (0 until compose.childCount).map { compose.getChildAt(it) }.filterIsInstance<RootForTest>().single()
      val mmPerPxX = widthMeters * 1000f / widthPx
      val mmPerPxY = heightMeters * 1000f / heightPx
      val out = mutableListOf<TargetRectMm>()
      fun walk(node: SemanticsNode) {
        if (node.config.getOrNull(SemanticsActions.OnClick) != null) {
          val b = node.boundsInRoot
          val tag = node.config.getOrNull(SemanticsProperties.TestTag)
            ?: node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
            ?: "node#${node.id}"
          out += TargetRectMm(tag, b.left * mmPerPxX, b.top * mmPerPxY, b.right * mmPerPxX, b.bottom * mmPerPxY)
        }
        for (child in node.children) walk(child)
      }
      walk(rootForTest.semanticsOwner.rootSemanticsNode)
      return out
    } finally {
      compose.disposeComposition()
      decor.removeView(host)
    }
  }

  private fun assertTargetsMeetSizeAndStayInsidePanel(
    targets: List<TargetRectMm>,
    panelWidthMm: Float,
    panelHeightMm: Float,
    panelWorldPose: Pose,
    eyes: Vector3,
    label: String,
  ) {
    assertTrue("$label: expected at least one interactive target", targets.isNotEmpty())
    val dockDpMinMm = SpatialDock.MIN_TARGET_DP * SpatialDock.MM_PER_DP
    for (t in targets) {
      val localX = ((t.left + t.right) / 2f - panelWidthMm / 2f) / 1000f
      val localY = (panelHeightMm / 2f - (t.top + t.bottom) / 2f) / 1000f
      val targetWorld = panelWorldPose.translation + panelWorldPose.rotation * Vector3(localX, localY, 0f)
      val targetDistanceM = (targetWorld - eyes).length
      val minMm = maxOf(SpatialDock.minTargetMm(targetDistanceM), dockDpMinMm)
      assertTrue("$label/${t.tag}: width ${t.width} mm must be >= $minMm mm (56 dp at %.3f m)".format(targetDistanceM), t.width >= minMm)
      assertTrue("$label/${t.tag}: height ${t.height} mm must be >= $minMm mm (56 dp at %.3f m)".format(targetDistanceM), t.height >= minMm)
      assertTrue("$label/${t.tag}: inside horizontal panel bounds [0, $panelWidthMm] (got ${t.left}..${t.right})",
        t.left >= 0f && t.right <= panelWidthMm + .05f)
      assertTrue("$label/${t.tag}: inside vertical panel bounds [0, $panelHeightMm] (got ${t.top}..${t.bottom})",
        t.top >= 0f && t.bottom <= panelHeightMm + .05f)
    }
    for (i in targets.indices) {
      for (j in i + 1 until targets.size) {
        val a = targets[i]
        val b = targets[j]
        val separated = a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top
        assertTrue("$label: ${a.tag} and ${b.tag} must not overlap", separated)
      }
    }
  }

  @Test fun everyMiniDockTargetMeets56dpAtReadingDistanceAndSeparatesNeighbourControls() {
    val s = Studio()
    s.click(R.id.studioInstrument)

    // Measure actual seated reading distance from the player's eyes (30 cm in front, 37 cm above the keys)
    // to each mini-dock panel and each control's exact 3D center over a real two-octave keyboard span.
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(0f, .80f, -.50f)), GuidePoint(72, Vector3(.329f, .80f, -.50f)))!!
    val eyes = Vector3(span.standPose.translation.x, .80f + .37f, -.50f + .30f)
    val panelWorldPose = span.standPose
    val panelDistanceM = (panelWorldPose.translation - eyes).length
    assertEquals(SpatialDock.READING_DISTANCE_M, panelDistanceM, .001f)
    val underLocal = s.under.getPose()
    val underWorldPose = Pose(panelWorldPose.translation + panelWorldPose.rotation * underLocal.translation, panelWorldPose.rotation * underLocal.rotation)
    val wingLocal = s.modeWing.getPose()
    val wingWorldPose = Pose(panelWorldPose.translation + panelWorldPose.rotation * wingLocal.translation, panelWorldPose.rotation * wingLocal.rotation)
    val promptLocal = s.prompt.getPose()
    val promptWorldPose = Pose(panelWorldPose.translation + panelWorldPose.rotation * promptLocal.translation, panelWorldPose.rotation * promptLocal.rotation)

    // 1. Main DockPanel: shortest drill name ("Runs") with Dock pill visible, longest drill name ("Finger + key")
    //    with longest guide label ("Remove guide"), and active round ("Stop").
    val baseFace = s.dock!!.face.copy(canDock = true)
    assertEquals("the pill names the lesson over the drill", "Lesson 1\nLetters", baseFace.path.text)
    assertEquals("the first step is the one being worked on", 1, baseFace.journeyStep)
    assertEquals("a few words, not a sentence", "0 of 40 prompts, right hand", baseFace.journey)
    assertEquals("nothing played: the bar is empty", 0f, baseFace.journeyNear, 0f)
    val panelCases = listOf(
      "Runs" to baseFace.copy(activeMode = s.text(R.string.mode_runs)),
      "Finger+Remove" to baseFace.copy(activeMode = s.text(R.string.mode_finger),
        guide = baseFace.guide.copy(text = s.text(R.string.dock_remove_short))),
    )
    for ((name, faceCase) in panelCases) {
      val targets = measurePanelTargetsMm(s.activity, SpatialDock.WIDTH, SpatialDock.HEIGHT, SpatialDock.UNITS) {
        DockPanel(faceCase, {}, {}, {})
      }
      assertTargetsMeetSizeAndStayInsidePanel(targets, SpatialDock.WIDTH * 1000f, SpatialDock.HEIGHT * 1000f, panelWorldPose, eyes, "DockPanel($name)")
      val byTag = targets.associateBy { it.tag }
      assertEquals(setOf("dock_mode_toggle", "dock_path", "dock_home", "dock_start", "dock_songs", "dock_guide"), byTag.keys)
      assertTrue("the step to go to stands clear of the drill pill, with the grab handle between them",
        byTag.getValue("dock_path").left - byTag.getValue("dock_mode_toggle").right >= 30f)
      assertTrue("the step to go to and Dock do not touch",
        byTag.getValue("dock_home").left - byTag.getValue("dock_path").right >= 3f)
      assertTrue("drill pill and Dock stay far apart across the grab handle",
        byTag.getValue("dock_home").left - byTag.getValue("dock_mode_toggle").right >= 100f)
      assertTrue("Start and Songs have clear horizontal separation",
        byTag.getValue("dock_songs").left - byTag.getValue("dock_start").right >= 7.5f)
      assertTrue("Songs and Align have clear horizontal separation",
        byTag.getValue("dock_guide").left - byTag.getValue("dock_songs").right >= 7.5f)
      assertTrue("top row and CTA row have generous vertical separation",
        byTag.getValue("dock_start").top - byTag.getValue("dock_mode_toggle").bottom >= 30f)
    }

    val runningFace = baseFace.copy(
      start = baseFace.start.copy(text = s.text(R.string.stop), stopping = true),
      songs = baseFace.songs.copy(shown = false),
      guide = baseFace.guide.copy(text = s.text(R.string.dock_remove_short), usable = false),
      today = "34/50 " + s.text(R.string.dock_today),
      todayFraction = 34f / 50f,
      lengthUsable = false,
      handsUsable = false,
      canDock = false,
    )
    val runningTargets = measurePanelTargetsMm(s.activity, SpatialDock.WIDTH, SpatialDock.HEIGHT, SpatialDock.UNITS) {
      DockPanel(runningFace, {}, {}, {})
    }
    assertTargetsMeetSizeAndStayInsidePanel(runningTargets, SpatialDock.WIDTH * 1000f, SpatialDock.HEIGHT * 1000f, panelWorldPose, eyes, "DockPanel(running)")

    // 2. UnderPillBar: both More and Fold states, checking 56dp size and wide non-clickable dead zones
    // separating More/Fold, Length, Hands, and Exit so neighbours cannot be hit by accident.
    val moreTargets = measurePanelTargetsMm(s.activity, SpatialDock.UNDER_WIDTH, SpatialDock.UNDER_HEIGHT, SpatialDock.UNDER_UNITS) {
      UnderPillBar(baseFace.copy(menuOpen = false, lengthLabel = s.text(R.string.dock_length_endless), handsLabel = s.text(R.string.hands_both)), {}, {}, {})
    }
    val foldTargets = measurePanelTargetsMm(s.activity, SpatialDock.UNDER_WIDTH, SpatialDock.UNDER_HEIGHT, SpatialDock.UNDER_UNITS) {
      UnderPillBar(baseFace.copy(menuOpen = true, lengthLabel = s.text(R.string.dock_length_keys, 20), handsLabel = s.text(R.string.hand_right_title)), {}, {}, {})
    }
    for ((state, targets) in listOf("More" to moreTargets, "Fold" to foldTargets)) {
      assertTargetsMeetSizeAndStayInsidePanel(targets, SpatialDock.UNDER_WIDTH * 1000f, SpatialDock.UNDER_HEIGHT * 1000f, underWorldPose, eyes, "UnderPillBar($state)")
      val byTag = targets.associateBy { it.tag }
      assertEquals(setOf("dock_menu", "dock_length", "dock_hands", "dock_leave"), byTag.keys)
      val menu = byTag.getValue("dock_menu")
      val length = byTag.getValue("dock_length")
      val hands = byTag.getValue("dock_hands")
      val leave = byTag.getValue("dock_leave")
      assertTrue("$state: More/Fold and Length separated by >= 14 mm dead zone (got ${length.left - menu.right} mm)",
        length.left - menu.right >= 14f)
      assertTrue("$state: Length and Hands separated by >= 12 mm dead zone (got ${hands.left - length.right} mm)",
        hands.left - length.right >= 12f)
      assertTrue("$state: Hands and Exit separated by >= 14 mm dead zone (got ${leave.left - hands.right} mm)",
        leave.left - hands.right >= 14f)
    }
    // Toggling between More and Fold keeps button positions steady so Length never shifts under a tap.
    val moreByTag = moreTargets.associateBy { it.tag }
    val foldByTag = foldTargets.associateBy { it.tag }
    for (tag in moreByTag.keys) {
      assertEquals("$tag left steady across More/Fold", moreByTag.getValue(tag).left, foldByTag.getValue(tag).left, .5f)
      assertEquals("$tag right steady across More/Fold", moreByTag.getValue(tag).right, foldByTag.getValue(tag).right, .5f)
    }

    // 3. ModeWingBar: all 5 drill chips meet 56dp at the wing's reading distance and stay cleanly separated.
    val wingTargets = measurePanelTargetsMm(s.activity, SpatialDock.WIDTH, SpatialDock.WING_HEIGHT, SpatialDock.UNITS) {
      ModeWingBar(baseFace.copy(modeOpen = true)) {}
    }
    assertTargetsMeetSizeAndStayInsidePanel(wingTargets, SpatialDock.WIDTH * 1000f, SpatialDock.WING_HEIGHT * 1000f, wingWorldPose, eyes, "ModeWingBar")
    assertEquals(StatsStore.MODES, wingTargets.size)
    val sortedWing = wingTargets.sortedBy { it.left }
    for (i in 0 until sortedWing.lastIndex) {
      val gap = sortedWing[i + 1].left - sortedWing[i].right
      assertTrue("mode chips ${sortedWing[i].tag} and ${sortedWing[i + 1].tag} separated by >= 6 mm (got $gap mm)", gap >= 6f)
    }

    // 4. Ready prompt card above the dock and inter-panel vertical gaps between buttons.
    val promptMinMm = maxOf(SpatialDock.minTargetMm((promptWorldPose.translation - eyes).length), SpatialDock.MIN_TARGET_DP * SpatialDock.MM_PER_DP)
    assertTrue("prompt card width meets 56dp at reading distance", SpatialDock.CARD_WIDTH * 1000f >= promptMinMm)
    assertTrue("prompt card height meets 56dp at reading distance", SpatialDock.CARD_HEIGHT * 1000f >= promptMinMm)
    val panelMain = measurePanelTargetsMm(s.activity, SpatialDock.WIDTH, SpatialDock.HEIGHT, SpatialDock.UNITS) {
      DockPanel(baseFace, {}, {}, {})
    }.associateBy { it.tag }
    val panelToUnderGapMm = (SpatialDock.HEIGHT * 1000f - panelMain.getValue("dock_start").bottom) +
      SpatialDock.ORBITER_GAP * 1000f + moreByTag.getValue("dock_length").top
    assertTrue("vertical dead space between CTA row and Under pill buttons >= 20 mm (got $panelToUnderGapMm mm)", panelToUnderGapMm >= 20f)
    val panelToWingGapMm = panelMain.getValue("dock_mode_toggle").top + SpatialDock.WING_GAP * 1000f +
      (SpatialDock.WING_HEIGHT * 1000f - sortedWing.first().bottom)
    assertTrue("vertical dead space between top row and Mode wing chips >= 20 mm (got $panelToWingGapMm mm)", panelToWingGapMm >= 20f)

    // Sightline check: dock still clears the idle Play card over the keys at the shallowest 26 deg lean.
    val cardTopUp = (span.promptPose.translation.y - .80f) + RealPianoGuide.CARD_HEIGHT / 2f
    val underOffset = SpatialDock.HEIGHT / 2f + SpatialDock.ORBITER_GAP + SpatialDock.UNDER_HEIGHT
    val dockBottomUp = (span.standPose.translation.y - .80f) - underOffset * cos(Math.toRadians(26.0)).toFloat()
    assertTrue("mini dock bottom ($dockBottomUp m) still clears Play card top ($cardTopUp m)", dockBottomUp > cardTopUp)
    assertTrue("panel reading distance matches seated geometry (~0.57 m)", hypot(.30f + KeyboardSpan.STAND_BACK, .37f - KeyboardSpan.STAND_UP) in .50f.. .65f)

    s.controller.pause().stop().destroy()
  }

  @Test fun oneTapArrivingAsTwoStillDoesOneThingAcrossEveryMiniDockControl() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    val dock = s.dock!!

    // 1. More arriving as two taps opens once and does NOT immediately hit Fold;
    //    a stray bounce onto Length or Hands is ignored too.
    s.pass(SpatialDock.TAP_GAP_MS)
    assertTrue(dock.tap("Menu"))
    s.clock.idle()
    assertTrue(dock.face.menuOpen)
    assertEquals(s.text(R.string.dock_fold), s.control("Menu").text)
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

    // 4. Drill toggle arriving as two taps opens the wing once; a duplicate landing on a mode chip
    //    must neither change the drill nor slam the wing shut.
    s.pass(SpatialDock.TAP_GAP_MS)
    dock.toggleModes()
    s.clock.idle()
    assertTrue(dock.face.modeOpen)
    s.pass(80)
    dock.toggleModes()
    assertFalse(dock.chooseMode(s.text(R.string.mode_runs)))
    s.clock.idle()
    assertTrue("mode wing stays open when stray second tap lands on a chip", dock.face.modeOpen)
    assertEquals(s.text(R.string.mode_letters_short), dock.face.activeMode)

    // Choosing a drill arriving as two taps switches once, closes the wing, and ignores a stray Start or second drill.
    s.pass(SpatialDock.TAP_GAP_MS)
    assertTrue(dock.chooseMode(s.text(R.string.mode_runs)))
    s.clock.idle()
    assertFalse(dock.face.modeOpen)
    assertEquals(s.text(R.string.mode_runs), dock.face.activeMode)
    s.pass(80)
    assertFalse(dock.chooseMode(s.text(R.string.mode_black)))
    assertFalse(dock.tap("Start"))
    s.clock.idle()
    assertEquals(s.text(R.string.mode_runs), dock.face.activeMode)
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

    // 6. Ready prompt card arriving as two taps starts once and blocks an immediate Stop on the dock.
    s.pass(SpatialDock.TAP_GAP_MS)
    s.card.performClick()
    s.clock.idle()
    assertTrue(s.activity.studioHost().roundRunning())
    s.pass(80)
    s.card.performClick()
    assertFalse("bounce after tapping ready card must not hit Stop on the dock", dock.tap("Start"))
    s.clock.idle()
    assertTrue(s.activity.studioHost().roundRunning())
    s.tap("Start")
    assertFalse(s.activity.studioHost().roundRunning())

    // 7. Dock reset arriving as two taps snaps home once and blocks a stray tap onto another dock control.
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

    // 8. Cross-panel stray taps from another panel are rejected by cyclers, mode toggle, and More alike.
    s.pass(SpatialDock.TAP_GAP_MS)
    val otherPanel = View(s.activity)
    PanelTaps.of(s.activity).taken(otherPanel)
    s.pass(80)
    dock.cycleLength()
    dock.cycleHands()
    dock.toggleModes()
    assertFalse(dock.tap("Menu"))
    s.clock.idle()
    assertEquals(s.text(R.string.dock_length_keys, 30), dock.face.lengthLabel)
    assertEquals(s.text(R.string.hand_right_title), dock.face.handsLabel)
    assertFalse(dock.face.modeOpen)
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
