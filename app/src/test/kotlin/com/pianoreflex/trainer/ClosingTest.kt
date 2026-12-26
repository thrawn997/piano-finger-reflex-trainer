package com.pianoreflex.trainer

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.Uri
import android.os.Looper
import android.os.Process
import androidx.xr.scenecore.testing.SceneCoreTestRule
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager
import org.robolectric.shadows.ShadowProcess
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.getStaticField

/** Close on the console ends the app for good, and neither a copy of the record nor the next start suffers for it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ClosingTest {
  @get:Rule val sceneTest = SceneCoreTestRule()

  private val app get() = RuntimeEnvironment.getApplication()
  private val clock get() = shadowOf(Looper.getMainLooper())
  private val prefs get() = app.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
  private val copies = mutableListOf<String>()
  private val uri = Uri.parse("content://test.drive/document/log")
  /** Where there is one, the player's file takes nothing more until it is let go. */
  @Volatile private var held: CountDownLatch? = null
  private val waits = MainActivity.closeWithin

  @Before fun aFreshStartWithACopyOfTheRecordKept() {
    DiagLog.use(null)
    ShadowProcess.clearKilledProcesses()
    shadowOf(app.packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    prefs.edit().putString("logCopy", uri.toString()).commit()
    shadowOf(app.contentResolver).registerOutputStreamSupplier(uri) {
      object : ByteArrayOutputStream() {
        override fun close() {
          held?.await(20, TimeUnit.SECONDS)
          copies.add(toString("UTF-8"))
        }
      }
    }
  }

  @After fun letGo() {
    held?.countDown()
    MainActivity.closeWithin = waits
    DiagLog.use(null)
  }

  private fun launch() = Robolectric.buildActivity(MainActivity::class.java).setup().also { clock.idle() }
  private fun studio(activity: MainActivity) = getField<SpatialStudio>(activity, "studio")
  private fun killed() = ShadowProcess.wasKilled(Process.myPid())

  /** At the player's own piano, with the console up, a moment after the app was opened. The next copy to be written is a slow one. */
  private fun atTheConsole(activity: MainActivity): SpatialDock {
    activity.findViewById<android.view.View>(R.id.studioInstrument).performClick()
    clock.idle()
    getStaticField<ExecutorService>(MainActivity::class.java, "logCopies").submit { }.get(10, TimeUnit.SECONDS)
    copies.clear()
    held = CountDownLatch(1)
    return getField<SpatialDock?>(studio(activity), "dock")!!.also { assertTrue(it.shown) }
  }

  private fun until(what: () -> Boolean) {
    val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
    while (!what() && System.nanoTime() < end) { Thread.sleep(10); clock.idle() }
    assertTrue(what())
  }

  @Test fun closeEndsTheAppOnceTheCopyIsWrittenAndTheNextStartIsAnOrdinaryOne() {
    val controller = launch()
    val activity = controller.get()
    val dock = atTheConsole(activity)
    // So soon after it was opened, an app that ended by itself would be taken to have died of its studio.
    assertTrue(prefs.getBoolean("studioUnsettled", false))
    assertEquals(activity.getString(R.string.dock_close), dock.face.close.text)

    assertTrue(dock.tap("Close"))
    clock.idle()
    assertEquals("it says that it heard", activity.getString(R.string.dock_closing), dock.face.close.text)
    Thread.sleep(100)
    clock.idle()
    assertFalse("a copy is being written", activity.isFinishing)
    activity.closeApp()

    held!!.countDown()
    until { activity.isFinishing }
    assertFalse("not while it is in view", killed())
    controller.pause().stop()
    assertTrue(killed())
    assertEquals("one copy, and a whole one", 1, copies.size)
    assertTrue(copies.single().contains("closing, asked for on the console\n"))
    assertTrue(copies.single().endsWith("---- end hands.csv ----\n"))
    assertTrue(File(app.filesDir, "diagnostics.txt").readText().contains("app out of view"))
    assertFalse(DiagLog.shared().text().contains("on this device the window stays"))
    assertFalse(prefs.getBoolean("studioUnsettled", false))
    assertFalse(prefs.getBoolean("lakeRising", false))

    // The device tells the next start that the app was ended by a signal, as it was. It is not taken for a crash.
    ended(ApplicationExitInfo.REASON_SIGNALED, 9, System.currentTimeMillis())
    DiagLog.use(null)
    val next = launch()
    val said = DiagLog.shared().text()
    assertTrue(said, Regex("the app was closed on the console last time, and ended \\d+ ms later: reason 2 ").containsMatchIn(said))
    assertNull(DiagLog.shared().uncleanExitReport())
    assertTrue("the studio opens by itself again", getField(studio(next.get()), "inStudio"))
    next.pause().stop().destroy()

    // A crash after that is told of as ever.
    ended(ApplicationExitInfo.REASON_CRASH_NATIVE, 6, System.currentTimeMillis())
    DiagLog.use(null)
    val last = launch()
    assertNotNull(DiagLog.shared().uncleanExitReport())
    last.pause().stop().destroy()
  }

  private fun ended(reason: Int, status: Int, at: Long) = shadowOf(app.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(
    ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder().setProcessName(app.packageName).setReason(reason).setStatus(status).setImportance(100)
      .setTimestamp(at).build())

  @Test fun aCopyThatTakesTooLongIsNotCutOff() {
    MainActivity.closeWithin = 150
    val controller = launch()
    val activity = controller.get()
    assertTrue(atTheConsole(activity).tap("Close"))
    until { activity.isFinishing }
    assertTrue(DiagLog.shared().text().contains("still writing after 150 ms"))
    controller.pause().stop()
    assertFalse("what is being written needs the process", killed())
    controller.destroy()
    held!!.countDown()
    until { copies.isNotEmpty() }
    assertFalse(killed())
  }

  @Test fun leftMeanwhileByOtherMeansItStillEnds() {
    val controller = launch()
    val activity = controller.get()
    assertTrue(atTheConsole(activity).tap("Close"))
    controller.pause().stop()
    assertFalse(killed())
    held!!.countDown()
    until { killed() }
    assertTrue(activity.isFinishing)
    controller.destroy()
  }
}
