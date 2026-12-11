package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.widget.Button
import androidx.xr.runtime.Session
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.scene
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
import org.robolectric.util.ReflectionHelpers.getField

/** The trial console: Material components placed by Compose for XR, asked for in Settings, with the usual console to fall back on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MaterialDockTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

  private val settings get() = RuntimeEnvironment.getApplication().getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)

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
    /** The app's window is there to be seen: on, and not made clear. */
    val seen get() = window.isEnabled() && window.getAlpha() > .5f
    val dock get() = getField<StudioConsole?>(studio, "dock")
    val material get() = dock as MaterialDock
    val log get() = DiagLog.shared().text()
    /** The panels Compose has put in the room: not the app's window, nor anything hung from it, nor the studio's own. */
    fun panels(before: Set<PanelEntity>) = session.scene.getEntitiesOfType(PanelEntity::class.java).filter { it !in before && it !== window }
    /** Whether a panel is still somewhere in the room: what Compose takes out of it is cut loose, and its orbiters with it. */
    fun inRoom(panel: PanelEntity) = generateSequence<androidx.xr.scenecore.Entity>(panel) { it.parent }.any { it === session.scene.activitySpace }
    val all get() = session.scene.getEntitiesOfType(PanelEntity::class.java).toSet()
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    fun pass(ms: Long) {
      // Compose draws on the frames of the display, of which a few have to go by.
      var left = ms
      while (left > 0) { ShadowSystemClock.advanceBy(Duration.ofMillis(50)); clock.idle(); left -= 50 }
    }
    fun tap(name: String) { pass(DockView.TAP_GAP_MS); material.tap(name); clock.idle() }
    fun close() = controller.pause().stop().destroy()
    init { click(R.id.studioSpace) }
  }

  @Test fun unlessItIsAskedForTheConsoleIsTheOneDrawnByHand() {
    val s = Studio()
    assertTrue(s.dock is SpatialDock)
    s.close()
  }

  // One test for everything the Material console does: Compose keeps its clock for the whole run of tests, and
  // under Robolectric a second activity's composition is never drawn again after the first has gone.
  @Test fun askedForItStandsWhereTheOtherDoesWithItsButtonsOnAPanelAndAnOrbiterUnderIt() {
    settings.edit().putBoolean("materialConsole", true).commit()
    val s = Studio()
    assertTrue(s.dock is MaterialDock)
    assertTrue(s.log.contains("the Material console is made: Compose for XR, 5 buttons on the panel and 5 in the orbiter under it"))
    // With the studio's own keyboard there is no console, and the app's window is there: Compose taking it away is undone.
    s.pass(300)
    assertFalse(s.dock!!.shown)
    assertTrue(s.seen)
    val before = s.all
    s.click(R.id.studioInstrument)
    s.pass(300)
    assertTrue(s.dock!!.shown)
    assertFalse(s.seen)
    // Beside this console the window is left on and made clear, not switched off: switched off, the glasses closed the app.
    assertTrue(s.window.isEnabled() && s.window.getAlpha() == 0f)
    val statsPanel = getField<PanelEntity?>(s.studio, "statsPanel")!!
    assertFalse(statsPanel.isEnabled())
    assertTrue(s.window.getComponentsOfType(androidx.xr.scenecore.MovableComponent::class.java).isEmpty())
    val touch = android.view.MotionEvent.obtain(0L, 0L, android.view.MotionEvent.ACTION_DOWN, 10f, 10f, 0)
    try {
      assertTrue(s.activity.dispatchTouchEvent(touch))
    } finally {
      touch.recycle()
    }
    s.tap("Start")
    s.pass(300)
    assertTrue(s.activity.studioRoundRunning())
    assertTrue(s.material.face.today.contains("/"))
    s.tap("Start")
    s.pass(300)
    assertFalse(s.activity.studioRoundRunning())
    assertEquals("", s.material.face.today)
    s.tap("Menu")
    s.pass(300)
    assertTrue(s.seen)
    assertTrue(statsPanel.isEnabled())
    assertFalse(s.window.getComponentsOfType(androidx.xr.scenecore.MovableComponent::class.java).isEmpty())
    s.tap("Menu")
    s.pass(300)
    assertFalse(s.seen)
    assertFalse(statsPanel.isEnabled())
    // A panel of its own in the room, the size the other console's upper part is, under where the window is.
    val made = s.panels(before)
    val panel = made.single { kotlin.math.abs(it.size.width - MaterialDock.WIDTH * s.window.getScale()) < .002f }
    assertEquals(MaterialDock.HEIGHT * s.window.getScale(), panel.size.height, .002f)
    val window = s.window.getPose(Space.ACTIVITY)
    val scale = s.window.getScale(Space.ACTIVITY)
    val at = panel.getPose(Space.ACTIVITY).translation - window.translation
    assertEquals(0f, at.x, .002f)
    assertEquals((-(s.window.size.height / 2 + SpatialDock.STAND_GAP + SpatialDock.HEIGHT / 2) + MaterialDock.RAISED) * scale, at.y, .002f)
    assertEquals(SpatialDock.STAND_NEARER * scale, at.z, .002f)
    // The orbiter under it and the card above it are panels of their own, hung from it.
    val hung = made.filter { it.parent === panel }
    assertEquals(2, hung.size)
    assertTrue(hung.any { it.getPose(Space.ACTIVITY).translation.y < panel.getPose(Space.ACTIVITY).translation.y })
    assertTrue(hung.any { it.getPose(Space.ACTIVITY).translation.y > panel.getPose(Space.ACTIVITY).translation.y })
    // What it says and what its buttons say are the app's own.
    val face = s.material.face
    assertEquals(s.activity.getString(R.string.dock_status_real), face.status)
    assertEquals(listOf("Start", "Songs", "Note guide", "Piano", "Menu", "Leave"), (face.upper + face.lower).map { it.name }.takeLast(6))
    assertTrue(face.upper.single { it.checked }.look == DockControl.Look.MODE)

    // A tap is a tap on the app's button: Start starts a round, and the button then says Stop.
    s.tap("Start")
    assertTrue(s.activity.studioRoundRunning())
    assertTrue(s.material.face.upper.last().stopping)
    // And one tap that comes twice is one tap.
    s.material.tap("Start")
    assertTrue(s.activity.studioRoundRunning())
    s.tap("Start")
    assertFalse(s.activity.studioRoundRunning())

    // Menu brings the app's window back beside it, and puts it away again.
    s.tap("Menu")
    s.pass(300)
    assertTrue(s.seen)
    s.tap("Menu")
    s.pass(300)
    assertFalse(s.seen)

    // Back on the studio's own keyboard nothing of it is left in the room, and the window is back.
    s.tap("Piano")
    s.pass(300)
    assertFalse(s.dock!!.shown)
    assertTrue(s.seen)
    assertTrue((hung + panel).none { s.inRoom(it) })
    // Up for long enough, the app has lived through it.
    s.pass(9000L)
    assertFalse(s.activity.studioConsoleTrying())

    // Switched in Settings, the one console goes and the other is made, there and then.
    settings.edit().putBoolean("materialConsole", false).commit()
    s.studio.consoleKindChanged()
    s.click(R.id.studioInstrument)
    s.pass(300)
    assertTrue(s.dock is SpatialDock && s.dock!!.shown)
    assertFalse(s.seen)
    // Beside the console drawn by hand it is switched off, as it always was.
    assertTrue(!s.window.isEnabled() && s.window.getAlpha() == 1f)
    val usual = s.all
    settings.edit().putBoolean("materialConsole", true).commit()
    s.studio.consoleKindChanged()
    s.pass(300)
    assertTrue(s.dock is MaterialDock && s.dock!!.shown)
    val again = s.panels(usual)
    assertTrue(again.any { kotlin.math.abs(it.size.height / it.size.width - MaterialDock.PANEL_UNITS / MaterialDock.UNITS) < .01f && s.inRoom(it) })
    assertFalse(s.seen)
    assertTrue(s.window.isEnabled() && s.window.getAlpha() == 0f)
    settings.edit().putBoolean("materialConsole", false).commit()
    s.studio.consoleKindChanged()
    s.pass(300)
    assertTrue(s.dock is SpatialDock && s.dock!!.shown)
    assertFalse(s.seen)
    assertTrue(!s.window.isEnabled() && s.window.getAlpha() == 1f)
    assertTrue(again.none { s.inRoom(it) })
    s.close()
  }

  @Test fun anAppThatClosedWhileItWasComingUpGoesBackToTheUsualConsoleAndSaysSo() {
    settings.edit().putBoolean("materialConsole", true).putBoolean("materialConsoleTrying", true).commit()
    val s = Studio()
    assertTrue(s.dock is SpatialDock)
    assertFalse(s.activity.studioMaterialConsole())
    assertFalse(s.activity.studioConsoleTrying())
    assertTrue(s.log.contains("the app closed while the Material console was coming up last time: it is switched off"))
    s.close()
  }
}
