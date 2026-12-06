package com.pianoreflex.trainer

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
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
}
