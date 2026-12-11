package com.pianoreflex.trainer

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager
import org.robolectric.util.ReflectionHelpers.getStaticField
import org.robolectric.util.ReflectionHelpers.setField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoundLogCopyTest {
  @Test fun roundWritesPersistAcrossRebuildsAndRecoverFromProviderErrors() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val clock = shadowOf(Looper.getMainLooper())
    val uri = Uri.parse("content://test.drive/document/piano-log")
    val copies = mutableListOf<String>()
    var offline = false
    val resolver = controller.get().contentResolver
    shadowOf(resolver).registerOutputStreamSupplier(uri) {
      if (offline) throw java.io.IOException("provider unavailable")
      object : ByteArrayOutputStream() {
        override fun close() { copies.add(toString("UTF-8")) }
      }
    }
    fun click(id: Int) { controller.get().findViewById<Button>(id).performClick(); clock.idle() }
    fun finishWrites() {
      getStaticField<ExecutorService>(MainActivity::class.java, "logCopies").submit {}.get(5, TimeUnit.SECONDS)
      clock.idle()
    }
    fun round() { click(R.id.btnStart); click(R.id.btnStart); finishWrites() }
    fun status() = controller.get().findViewById<TextView>(R.id.tvDiag).text.toString()

    round()
    assertTrue(copies.isEmpty())
    click(R.id.btnDiagSave)
    val picker = shadowOf(controller.get()).nextStartedActivityForResult.intent
    assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.action)
    shadowOf(controller.get()).receiveResult(picker, Activity.RESULT_OK, Intent().setData(uri))
    finishWrites()
    assertEquals(1, copies.size)
    assertTrue(copies.single().contains("---- hands.csv ----\n" + HandTracker.header() + "---- end hands.csv ----"))
    assertTrue(copies.single().contains("---- history.csv ----\n" + StatsStore.HEADER + "\n---- end history.csv ----"))
    assertTrue(resolver.persistedUriPermissions.single().isWritePermission)

    round()
    assertEquals(2, copies.size)
    assertTrue(copies.last().contains("round ended, 0 right, 0 wrong"))
    assertTrue(status().contains("Last file update"))

    setField(controller.get(), "roundLength", 1)
    click(R.id.btnStart)
    click(R.id.btnPlayed)
    clock.idleFor(Duration.ofSeconds(1))
    finishWrites()
    assertEquals(3, copies.size)
    assertTrue(copies.last().contains("round ended, 1 right"))

    offline = true
    round()
    assertEquals(3, copies.size)
    assertTrue(status().contains("last write failed"))
    controller.recreate()
    offline = false
    round()
    assertTrue(status().contains("Last file update"))
    assertFalse(status().contains("last write failed"))
    val beforeExit = copies.size
    click(R.id.btnStart)
    controller.pause().stop()
    finishWrites()
    assertEquals(beforeExit + 1, copies.size)
    assertTrue(copies.last().contains("app out of view"))
    controller.restart().start().resume()
    click(R.id.btnDiagSave)
    round()
    assertEquals(beforeExit + 1, copies.size)
    assertTrue(resolver.persistedUriPermissions.isEmpty())
    controller.pause().stop().destroy()
  }

  @Test fun nativeAbortExitAppearsOnceAtTopOfDiagnosticReportOnNextLaunch() {
    val app = RuntimeEnvironment.getApplication()
    val logFile = File(app.filesDir, "diagnostics.txt")
    val prior = DiagLog(logFile, 100)
    for (i in 1..25) prior.add("studio", "before crash $i")
    prior.flush()

    val am = app.getSystemService(ActivityManager::class.java)
    val crash = ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
      .setProcessName(app.packageName)
      .setReason(ApplicationExitInfo.REASON_CRASH_NATIVE)
      .setStatus(6)
      .setImportance(100)
      .setDescription("SIGABRT in scenecore")
      .setTimestamp(1_700_000_000_000L)
      .build()
    shadowOf(am).addApplicationExitInfo(crash)

    val uri = Uri.parse("content://test.drive/document/unclean-log")
    val copies = mutableListOf<String>()
    shadowOf(app.contentResolver).registerOutputStreamSupplier(uri) {
      object : ByteArrayOutputStream() {
        override fun close() { copies.add(toString("UTF-8")) }
      }
    }
    fun finishWrites() {
      getStaticField<ExecutorService>(MainActivity::class.java, "logCopies").submit {}.get(5, TimeUnit.SECONDS)
      shadowOf(Looper.getMainLooper()).idle()
    }

    // First launch after the native abort: unclean exit + last 20 lines sit at the top of the report.
    DiagLog.use(null)
    val first = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      first.get().findViewById<Button>(R.id.btnDiagSave).performClick()
      shadowOf(Looper.getMainLooper()).idle()
      val picker = shadowOf(first.get()).nextStartedActivityForResult.intent
      shadowOf(first.get()).receiveResult(picker, Activity.RESULT_OK, Intent().setData(uri))
      finishWrites()
      val report = copies.last()
      val uncleanAt = report.indexOf("---- last session ended without a clean exit ----")
      val logAt = report.indexOf("---- oldest first, newest last ----")
      assertTrue("unclean block missing:\n$report", uncleanAt > 0 && uncleanAt < logAt)
      assertTrue(report.contains("reason 5 (a crash in native code), status 6, importance 100, SIGABRT in scenecore"))
      assertTrue(report.contains("Last 20 log lines before it:"))
      val block = report.substring(uncleanAt, logAt)
      assertFalse("should exclude line 5", block.contains("before crash 5\n"))
      assertTrue("should include line 6", block.contains("before crash 6\n"))
      assertTrue("should include line 25", block.contains("before crash 25\n"))
    } finally {
      first.pause().stop().destroy()
    }

    // Second launch seeing the same exit record must NOT report that abort a second time.
    DiagLog.use(null)
    val second = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      assertNull(DiagLog.shared().uncleanExitReport())
      second.get().findViewById<Button>(R.id.btnStart).performClick()
      second.get().findViewById<Button>(R.id.btnStart).performClick()
      shadowOf(Looper.getMainLooper()).idle()
      finishWrites()
      assertFalse(copies.last().contains("---- last session ended without a clean exit ----"))
    } finally {
      second.pause().stop().destroy()
      DiagLog.use(null)
    }
  }
}
