package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.xr.arcore.testing.FakePerceptionRuntime
import androidx.xr.runtime.Config
import androidx.xr.runtime.HandTrackingMode
import androidx.xr.runtime.PlaneTrackingMode
import androidx.xr.runtime.QrCodeTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureResult
import androidx.xr.runtime.SessionConfigureSuccess
import androidx.xr.scenecore.testing.SceneCoreTestRule
import com.google.android.material.navigation.NavigationBarView
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config as RoboConfig
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.getField

/**
 * The Settings button that asks an XR device whether it can follow a QR code and flat surfaces:
 * never run unprompted, runs off the main thread with a time limit, puts the session back after
 * each check, and is not offered again in the same version if the app did not come back.
 */
@RunWith(RobolectricTestRunner::class)
@RoboConfig(sdk = [35])
class DeviceTrackingProbeTest {
  @get:Rule val sceneTest = SceneCoreTestRule()

  private val app get() = RuntimeEnvironment.getApplication()
  private val prefs get() = app.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
  private val clock get() = shadowOf(Looper.getMainLooper())

  private fun since(mark: String) = DiagLog.shared().text().substringAfterLast(mark)
  private fun mark() = ("tracking probe test " + System.nanoTime()).also { DiagLog.log("test", it) }

  private fun await(what: String, done: () -> Boolean) {
    val until = System.nanoTime() + 5_000_000_000L
    while (!done()) {
      if (System.nanoTime() > until) fail("waited five seconds for $what")
      Thread.sleep(2)
      clock.idle()
    }
  }

  private fun launchXr(): org.robolectric.android.controller.ActivityController<MainActivity> {
    shadowOf(app.packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    clock.idle()
    return controller
  }

  private fun openSettings(activity: MainActivity) {
    activity.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_settings
    clock.idle()
  }

  private fun studioOf(activity: MainActivity): SpatialStudio = getField(activity, "studio")

  @Suppress("DEPRECATION")
  private fun closeCleanly(controller: org.robolectric.android.controller.ActivityController<MainActivity>) {
    val studio = getField<SpatialStudio?>(controller.get(), "studio")
    val session = studio?.let { getField<Session?>(it, "session") }
    val device = session?.let {
      ReflectionHelpers.callInstanceMethod<List<Any>>(it, "getRuntimes")
        .filterIsInstance<FakePerceptionRuntime>()
        .singleOrNull()
    }
    controller.pause()
    clock.idle()
    if (device != null && device.state == FakePerceptionRuntime.State.RESUMED) device.pause()
    controller.stop().destroy()
  }

  @Before fun clearState() {
    prefs.edit().clear().commit()
  }

  @Test fun nothingIsAskedUntilTheButtonIsPressed() {
    val from = mark()
    val controller = launchXr()
    val activity = controller.get()
    val asked = CopyOnWriteArrayList<Config>()
    studioOf(activity).trackingTargetProvider = {
      object : TrackingTarget {
        override var config: Config = Config.Builder().build()
        override fun configure(config: Config): SessionConfigureResult {
          asked += config
          this.config = config
          return SessionConfigureSuccess()
        }
      }
    }

    // Wait past the studio's settling time: cameras and features are logged, but tracking is never asked.
    clock.idleFor(Duration.ofMillis(8100))
    val log = since(from)
    assertTrue(log, log.contains("sight: cameras"))
    assertTrue(log, log.contains("sight: device features"))
    assertFalse(log, log.contains("QR code tracking"))
    assertFalse(log, log.contains("flat surfaces"))
    assertTrue("no session configure call may happen before the button is pressed", asked.isEmpty())

    openSettings(activity)
    val button = activity.findViewById<Button>(R.id.btnSightProbe)
    assertNotNull(button)
    assertEquals(View.VISIBLE, button.visibility)
    assertTrue(button.isEnabled)
    assertEquals("Ask the glasses what they can follow", button.text.toString())
    closeCleanly(controller)
  }

  @Test fun pressingTheButtonAsksOffTheMainThreadLogsAnswersAndPutsConfigBack() {
    val from = mark()
    val controller = launchXr()
    val activity = controller.get()
    val mainThread = Looper.getMainLooper().thread
    val currentVersion = DeviceTrackingProbe.appVersion(app)

    val initial = Config.Builder().setHandTracking(HandTrackingMode.BOTH).build()
    val calls = CopyOnWriteArrayList<Config>()
    val threads = CopyOnWriteArrayList<Thread>()
    val prefDuringFirstCall = CopyOnWriteArrayList<String?>()

    val fakeTarget = object : TrackingTarget {
      @Volatile override var config: Config = initial
      override fun configure(config: Config): SessionConfigureResult {
        if (calls.isEmpty()) prefDuringFirstCall += prefs.getString(DeviceTrackingProbe.PREF_ASKING_VERSION, null)
        threads += Thread.currentThread()
        calls += config
        this.config = config
        return SessionConfigureSuccess()
      }
    }
    studioOf(activity).trackingTargetProvider = { fakeTarget }

    openSettings(activity)
    val button = activity.findViewById<Button>(R.id.btnSightProbe)
    val status = activity.findViewById<TextView>(R.id.tvSightProbe)
    button.performClick()
    await("the tracking probe to finish") { button.isEnabled }

    // Every configure call ran off the main thread, and the crash guard was persisted before the first ask.
    assertEquals(listOf(currentVersion), prefDuringFirstCall)
    assertEquals(4, calls.size)
    assertTrue("configure must run off the main thread", threads.none { it === mainThread })

    // 1) QR code tracking (static, 5 cm) while preserving existing hand tracking.
    assertEquals(QrCodeTrackingMode.STATIC, calls[0].qrCodeTracking)
    assertEquals(DeviceTrackingProbe.QR_CODE_SIZE_M, calls[0].qrCodeSizeMeters, 1e-4f)
    assertEquals(HandTrackingMode.BOTH, calls[0].handTracking)
    assertEquals(PlaneTrackingMode.DISABLED, calls[0].planeTracking)
    // 2) Put back what was asked for before.
    assertEquals(initial, calls[1])
    // 3) Flat surfaces while preserving existing hand tracking.
    assertEquals(PlaneTrackingMode.HORIZONTAL_AND_VERTICAL, calls[2].planeTracking)
    assertEquals(QrCodeTrackingMode.DISABLED, calls[2].qrCodeTracking)
    assertEquals(HandTrackingMode.BOTH, calls[2].handTracking)
    // 4) Put back what was asked for before.
    assertEquals(initial, calls[3])
    assertEquals(initial, fakeTarget.config)

    // Both answers are written by name to the log and kept in the diagnostic header.
    val log = since(from)
    assertTrue(log, log.contains("sight: QR code tracking (static, 5 cm) answered SessionConfigureSuccess, put back"))
    assertTrue(log, log.contains("sight: flat surfaces answered SessionConfigureSuccess, put back"))
    val head = activity.diagnosticHeader()
    assertTrue(head, head.contains("sight: QR code tracking (static, 5 cm) answered SessionConfigureSuccess, put back"))
    assertTrue(head, head.contains("sight: flat surfaces answered SessionConfigureSuccess, put back"))

    // Status reflects completion, and the crash guard is cleared after returning cleanly.
    assertEquals(View.VISIBLE, status.visibility)
    assertTrue(status.text.toString(), status.text.toString().contains("SessionConfigureSuccess"))
    assertNull(prefs.getString(DeviceTrackingProbe.PREF_ASKING_VERSION, null))
    closeCleanly(controller)
  }

  @Test fun unsupportedAndPermissionErrorsAreLoggedByNameWithoutChangingConfig() {
    val from = mark()
    val controller = launchXr()
    val activity = controller.get()
    val initial = Config.Builder().build()

    val fakeTarget = object : TrackingTarget {
      override val config: Config = initial
      override fun configure(config: Config): SessionConfigureResult {
        if (config.qrCodeTracking != QrCodeTrackingMode.DISABLED) {
          throw UnsupportedOperationException("Feature not supported.")
        }
        if (config.planeTracking != PlaneTrackingMode.DISABLED) {
          throw SecurityException()
        }
        return SessionConfigureSuccess()
      }
    }
    studioOf(activity).trackingTargetProvider = { fakeTarget }

    openSettings(activity)
    val button = activity.findViewById<Button>(R.id.btnSightProbe)
    button.performClick()
    await("the tracking probe to log errors") { button.isEnabled }

    val log = since(from)
    assertTrue(log, log.contains("sight: QR code tracking (static, 5 cm) answered UnsupportedOperationException (Feature not supported.)"))
    assertTrue(log, log.contains("sight: flat surfaces answered SecurityException (SCENE_UNDERSTANDING_COARSE not held)"))
    assertNull(prefs.getString(DeviceTrackingProbe.PREF_ASKING_VERSION, null))
    closeCleanly(controller)
  }

  @Test fun aHangingConfigureTimesOutWithoutBlockingTheMainThreadAndLogsIt() {
    val from = mark()
    val controller = launchXr()
    val activity = controller.get()
    val initial = Config.Builder().build()

    val entered = CountDownLatch(1)
    val release = CountDownLatch(1)
    val restoredAfterLateReturn = CountDownLatch(1)
    val askedPlanes = java.util.concurrent.atomic.AtomicBoolean(false)

    val hangingTarget = object : TrackingTarget {
      @Volatile override var config: Config = initial
      override fun configure(config: Config): SessionConfigureResult {
        if (config.planeTracking != PlaneTrackingMode.DISABLED) askedPlanes.set(true)
        if (config.qrCodeTracking != QrCodeTrackingMode.DISABLED) {
          entered.countDown()
          try {
            release.await(5, TimeUnit.SECONDS)
          } catch (_: InterruptedException) {
            // Even if interrupted, pretend a stubborn native call kept waiting until released.
            release.await(5, TimeUnit.SECONDS)
          }
          this.config = config
          return SessionConfigureSuccess()
        }
        this.config = config
        restoredAfterLateReturn.countDown()
        return SessionConfigureSuccess()
      }
    }
    studioOf(activity).trackingTargetProvider = { hangingTarget }

    try {
      openSettings(activity)
      val button = activity.findViewById<Button>(R.id.btnSightProbe)
      val status = activity.findViewById<TextView>(R.id.tvSightProbe)
      button.performClick()
      clock.idle()

      // Main thread returned immediately while the worker is blocked inside configure().
      assertTrue("worker thread should enter configure()", entered.await(2, TimeUnit.SECONDS))
      assertFalse(button.isEnabled)
      assertEquals(activity.getString(R.string.sight_probe_asking), status.text.toString())
      assertEquals(DeviceTrackingProbe.appVersion(app), prefs.getString(DeviceTrackingProbe.PREF_ASKING_VERSION, null))

      // Advance past the time limit: the probe times out, logs it, and does not attempt flat surfaces.
      clock.idleFor(Duration.ofMillis(DeviceTrackingProbe.DEFAULT_TIMEOUT_MS + 100))
      val log = since(from)
      assertTrue(log, log.contains("sight: QR code tracking (static, 5 cm) did not answer in time (5 s)"))
      assertFalse("must not ask for flat surfaces after QR tracking timed out", askedPlanes.get())
      assertEquals(activity.getString(R.string.sight_probe_timed_out), status.text.toString())
      assertFalse("button stays disabled after a timeout while the worker is still wedged", button.isEnabled)
      assertTrue(activity.diagnosticHeader().contains("did not answer in time"))
    } finally {
      release.countDown()
    }

    // When the late worker finally unblocks, it quietly puts the prior config back and clears the guard.
    assertTrue("late worker should restore the previous config", restoredAfterLateReturn.await(2, TimeUnit.SECONDS))
    await("late worker to clear the asking flag") { prefs.getString(DeviceTrackingProbe.PREF_ASKING_VERSION, null) == null }
    assertEquals(initial, hangingTarget.config)
    closeCleanly(controller)
  }

  /**
   * Exercises the real XR test Session directly: its FakePerceptionRuntime parks on a semaphore
   * while holding Session.configurationMutex after the first configure, reproducing the #140 block.
   * Running off the main thread with a time limit catches it cleanly without hanging the main thread.
   */
  @Test fun realTestRuntimeSessionBlockIsCaughtByTimeoutOffTheMainThread() {
    val from = mark()
    val controller = launchXr()
    val activity = controller.get()

    openSettings(activity)
    val button = activity.findViewById<Button>(R.id.btnSightProbe)
    val status = activity.findViewById<TextView>(R.id.tvSightProbe)
    button.performClick()

    // Wait for worker #1 to finish configure(qrConfig) and for the blocked restore call to hit its
    // 5 s timeout on Robolectric's virtual clock (advancing 1 s per tick avoids racing thread wake-up).
    await("the real session probe to hit its timeout") {
      clock.idleFor(Duration.ofSeconds(1))
      studioOf(activity).trackingProbe.timedOut
    }
    clock.idle()

    val log = since(from)
    assertTrue(log, log.contains("sight: QR code tracking (static, 5 cm) answered SessionConfigureSuccess"))
    assertTrue(log, log.contains("did not answer in time (5 s)"))
    assertEquals(activity.getString(R.string.sight_probe_timed_out), status.text.toString())
    closeCleanly(controller)
  }

  /** Exercises the real XR test Session when both capabilities are reported unsupported (no update loop started). */
  @Suppress("DEPRECATION")
  @Test fun realTestRuntimeSessionLogsUnsupportedAnswersEndToEnd() {
    val from = mark()
    val controller = launchXr()
    val activity = controller.get()

    val session = getField<Session>(studioOf(activity), "session")
    val device = ReflectionHelpers.callInstanceMethod<List<Any>>(session, "getRuntimes")
      .filterIsInstance<FakePerceptionRuntime>()
      .single()
    device.shouldSupportQrCodeTracking = false
    device.shouldSupportPlaneTracking = false

    openSettings(activity)
    val button = activity.findViewById<Button>(R.id.btnSightProbe)
    button.performClick()
    await("the real session probe to finish") { button.isEnabled }

    val log = since(from)
    assertTrue(log, log.contains("sight: QR code tracking (static, 5 cm) answered UnsupportedOperationException"))
    assertTrue(log, log.contains("sight: flat surfaces answered UnsupportedOperationException"))
    assertEquals(QrCodeTrackingMode.DISABLED, session.config.qrCodeTracking)
    assertEquals(PlaneTrackingMode.DISABLED, session.config.planeTracking)
    assertNull(prefs.getString(DeviceTrackingProbe.PREF_ASKING_VERSION, null))
    closeCleanly(controller)
  }

  @Test fun anAppThatDidNotComeBackDoesNotOfferTheButtonAgainInThatVersion() {
    val currentVersion = DeviceTrackingProbe.appVersion(app)
    // Simulate a previous launch that died inside Session.configure before clearing the persisted mark.
    prefs.edit().putString(DeviceTrackingProbe.PREF_ASKING_VERSION, currentVersion).commit()

    val from = mark()
    val controller = launchXr()
    val activity = controller.get()
    openSettings(activity)

    val button = activity.findViewById<Button>(R.id.btnSightProbe)
    val status = activity.findViewById<TextView>(R.id.tvSightProbe)
    assertEquals(View.GONE, button.visibility)
    assertEquals(View.VISIBLE, status.visibility)
    assertEquals(activity.getString(R.string.sight_probe_did_not_return), status.text.toString())
    assertTrue(since(from).contains(DeviceTrackingProbe.DID_NOT_RETURN_LOG))
    assertTrue(activity.diagnosticHeader().contains(DeviceTrackingProbe.DID_NOT_RETURN_LOG))
    // The mark stays persisted so a further launch of the same version still does not offer it.
    assertEquals(currentVersion, prefs.getString(DeviceTrackingProbe.PREF_ASKING_VERSION, null))
    closeCleanly(controller)

    val second = launchXr()
    openSettings(second.get())
    assertEquals(View.GONE, second.get().findViewById<Button>(R.id.btnSightProbe).visibility)
    closeCleanly(second)
  }

  @Test fun aNewerVersionOffersTheButtonAgainAfterAnEarlierCrash() {
    prefs.edit().putString(DeviceTrackingProbe.PREF_ASKING_VERSION, "2.0.0 (1)").commit()

    val controller = launchXr()
    val activity = controller.get()
    openSettings(activity)

    val button = activity.findViewById<Button>(R.id.btnSightProbe)
    val status = activity.findViewById<TextView>(R.id.tvSightProbe)
    assertEquals(View.VISIBLE, button.visibility)
    assertTrue(button.isEnabled)
    assertEquals(View.GONE, status.visibility)
    assertNull(prefs.getString(DeviceTrackingProbe.PREF_ASKING_VERSION, null))
    closeCleanly(controller)
  }

  @Test fun pressingTheButtonWorksWhenStudioHasNotBeenOpenedYet() {
    prefs.edit().putBoolean("autoEnterStudio", false).commit()
    val from = mark()
    val controller = launchXr()
    val activity = controller.get()
    assertNull("studio should not have opened a session yet", getField<Session?>(studioOf(activity), "session"))

    openSettings(activity)
    val button = activity.findViewById<Button>(R.id.btnSightProbe)
    button.performClick()

    await("the probe to open a session on demand and finish or time out") {
      clock.idleFor(Duration.ofSeconds(1))
      studioOf(activity).trackingProbe.timedOut || button.isEnabled
    }
    clock.idle()
    assertNotNull("pressing the button opened a session on demand", getField<Session?>(studioOf(activity), "session"))
    assertTrue(since(from), since(from).contains("sight: QR code tracking (static, 5 cm)"))
    closeCleanly(controller)
  }

  @Test fun nonXrPhoneDoesNotShowTheButtonInSettings() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    clock.idle()
    openSettings(controller.get())
    assertNull(controller.get().findViewById<View>(R.id.btnSightProbe))
    controller.pause().stop().destroy()
  }
}
