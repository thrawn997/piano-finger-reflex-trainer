package com.pianoreflex.trainer

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.getStaticField
import org.robolectric.util.ReflectionHelpers.setField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StatsAutoSyncTest {
  @Test fun statsCsvAutoSyncsAcrossRoundsBackgroundAndErrors() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val clock = shadowOf(Looper.getMainLooper())
    val uri = Uri.parse("content://test.drive/document/piano-reflex-stats")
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
      getStaticField<ExecutorService>(MainActivity::class.java, "statsCopies").submit {}.get(5, TimeUnit.SECONDS)
      clock.idle()
    }
    fun status() = controller.get().findViewById<TextView>(R.id.tvStatsSync)
    fun syncNow() = controller.get().findViewById<Button>(R.id.btnStatsSyncNow)

    assertEquals(View.GONE, status().visibility)
    assertEquals(View.GONE, syncNow().visibility)

    // Link a persistent CSV file via Android SAF (e.g. Google Drive).
    click(R.id.btnStatsSync)
    val picker = shadowOf(controller.get()).nextStartedActivityForResult.intent
    assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.action)
    assertEquals("text/csv", picker.type)
    assertEquals("piano-reflex-stats.csv", picker.getStringExtra(Intent.EXTRA_TITLE))
    shadowOf(controller.get()).receiveResult(picker, Activity.RESULT_OK, Intent().setData(uri))
    finishWrites()

    assertEquals(1, copies.size)
    assertEquals(StatsStore.HEADER + "\n", copies.single())
    assertTrue(resolver.persistedUriPermissions.single().isWritePermission)
    assertEquals(View.VISIBLE, status().visibility)
    assertEquals(View.VISIBLE, syncNow().visibility)
    assertTrue(status().text.toString().contains("Last synced"))
    assertTrue(status().text.toString().contains("0 presses"))

    // Completing a round with a press automatically syncs the new CSV row.
    setField(controller.get(), "roundLength", 1)
    click(R.id.btnStart)
    click(R.id.btnPlayed)
    clock.idleFor(Duration.ofSeconds(1))
    finishWrites()

    assertEquals(2, copies.size)
    val lines = copies.last().trim().lines()
    assertEquals(2, lines.size)
    assertEquals(StatsStore.HEADER, lines[0])
    assertTrue(status().text.toString().contains("1 press"))

    // Leaving the app with no new presses skips redundant overwrites.
    controller.pause().stop()
    finishWrites()
    assertEquals(2, copies.size)
    controller.restart().start().resume()

    // Manual "Sync now" forces an immediate write even when unchanged.
    click(R.id.btnStatsSyncNow)
    finishWrites()
    assertEquals(3, copies.size)

    // Provider outage records failure, survives activity recreation, and retries once back online.
    offline = true
    setField(controller.get(), "roundLength", 1)
    click(R.id.btnStart)
    click(R.id.btnPlayed)
    clock.idleFor(Duration.ofSeconds(1))
    finishWrites()
    assertEquals(3, copies.size)
    assertTrue(status().text.toString().contains("last sync failed"))

    controller.recreate()
    assertTrue(status().text.toString().contains("last sync failed"))
    offline = false
    // Leaving the app retries the previously failed write automatically.
    controller.pause().stop()
    finishWrites()
    assertEquals(4, copies.size)
    assertEquals(3, copies.last().trim().lines().size)
    assertTrue(status().text.toString().contains("Last synced"))
    assertFalse(status().text.toString().contains("last sync failed"))
    controller.restart().start().resume()

    // Stopping auto-sync releases persisted permission, hides status/Sync now, and halts further writes.
    click(R.id.btnStatsSync)
    assertTrue(resolver.persistedUriPermissions.isEmpty())
    assertEquals(View.GONE, status().visibility)
    assertEquals(View.GONE, syncNow().visibility)
    setField(controller.get(), "roundLength", 1)
    click(R.id.btnStart)
    click(R.id.btnPlayed)
    clock.idleFor(Duration.ofSeconds(1))
    finishWrites()
    assertEquals(4, copies.size)

    controller.pause().stop().destroy()
  }

  @Test fun appStartAutomaticallyCatchesUpUnsyncedPressesAndFailedSyncs() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val clock = shadowOf(Looper.getMainLooper())
    val uri = Uri.parse("content://test.drive/document/piano-reflex-catchup")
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
      getStaticField<ExecutorService>(MainActivity::class.java, "statsCopies").submit {}.get(5, TimeUnit.SECONDS)
      clock.idle()
    }
    fun status() = controller.get().findViewById<TextView>(R.id.tvStatsSync).text.toString()

    // Link Drive file.
    click(R.id.btnStatsSync)
    val picker = shadowOf(controller.get()).nextStartedActivityForResult.intent
    shadowOf(controller.get()).receiveResult(picker, Activity.RESULT_OK, Intent().setData(uri))
    finishWrites()
    assertEquals(1, copies.size)

    // Finish a round and leave while offline so both round-end and onStop writes fail.
    offline = true
    setField(controller.get(), "roundLength", 1)
    click(R.id.btnStart)
    click(R.id.btnPlayed)
    clock.idleFor(Duration.ofSeconds(1))
    controller.pause().stop()
    finishWrites()
    assertEquals(1, copies.size)
    assertTrue(status().contains("last sync failed"))

    // Come back online and return to the app: onStart() automatically retries and succeeds without Sync now.
    offline = false
    controller.restart().start().resume()
    finishWrites()
    assertEquals(2, copies.size)
    assertEquals(2, copies.last().trim().lines().size)
    assertTrue(status().contains("Last synced"))
    assertFalse(status().contains("last sync failed"))
    assertTrue(DiagLog.shared().text().contains("auto-synced stats CSV (1 presses)"))

    // Simulate local history having an unsynced press (e.g. after an abrupt exit before Drive upload ran).
    val history = getField<MutableList<TrainerAudioStore.Rep>>(controller.get(), "history")
    history.add(TrainerAudioStore.Rep(System.currentTimeMillis() + 5000L, StatsStore.LETTERS, true, 0, "C", 650, true, -1, -1, -1, true))
    controller.restart().start().resume()
    finishWrites()
    assertEquals(3, copies.size)
    assertEquals(3, copies.last().trim().lines().size)

    // Returning again with nothing new does not rewrite Drive.
    controller.restart().start().resume()
    finishWrites()
    assertEquals(3, copies.size)

    controller.pause().stop().destroy()
  }

  @Test fun endlessRoundsAutoSyncPeriodicallyWithoutStopping() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val clock = shadowOf(Looper.getMainLooper())
    val uri = Uri.parse("content://test.drive/document/piano-reflex-endless")
    val copies = mutableListOf<String>()
    shadowOf(controller.get().contentResolver).registerOutputStreamSupplier(uri) {
      object : ByteArrayOutputStream() {
        override fun close() { copies.add(toString("UTF-8")) }
      }
    }
    fun click(id: Int) { controller.get().findViewById<Button>(id).performClick(); clock.idle() }
    fun finishWrites() {
      getStaticField<ExecutorService>(MainActivity::class.java, "statsCopies").submit {}.get(5, TimeUnit.SECONDS)
      clock.idle()
    }

    click(R.id.btnStatsSync)
    val picker = shadowOf(controller.get()).nextStartedActivityForResult.intent
    shadowOf(controller.get()).receiveResult(picker, Activity.RESULT_OK, Intent().setData(uri))
    finishWrites()
    assertEquals(1, copies.size)

    // Start an Endless round (roundLength == 0) and play 19 presses: no mid-round sync yet.
    setField(controller.get(), "roundLength", 0)
    click(R.id.btnStart)
    repeat(MainActivity.ENDLESS_SYNC_EVERY - 1) {
      click(R.id.btnPlayed)
      clock.idleFor(Duration.ofSeconds(1))
    }
    finishWrites()
    assertEquals(1, copies.size)
    assertTrue(controller.get().studioRoundRunning())

    // The 20th press triggers an automatic checkpoint sync while the Endless round keeps running.
    click(R.id.btnPlayed)
    clock.idleFor(Duration.ofSeconds(1))
    finishWrites()
    assertTrue(controller.get().studioRoundRunning())
    assertEquals(2, copies.size)
    assertEquals(MainActivity.ENDLESS_SYNC_EVERY + 1, copies.last().trim().lines().size)

    // Another 20 presses triggers a second automatic checkpoint sync.
    repeat(MainActivity.ENDLESS_SYNC_EVERY) {
      click(R.id.btnPlayed)
      clock.idleFor(Duration.ofSeconds(1))
    }
    finishWrites()
    assertEquals(3, copies.size)
    assertEquals(MainActivity.ENDLESS_SYNC_EVERY * 2 + 1, copies.last().trim().lines().size)

    // One more press followed by Stop syncs the final press cleanly.
    click(R.id.btnPlayed)
    clock.idleFor(Duration.ofSeconds(1))
    click(R.id.btnStart)
    finishWrites()
    assertFalse(controller.get().studioRoundRunning())
    assertEquals(4, copies.size)
    assertEquals(MainActivity.ENDLESS_SYNC_EVERY * 2 + 2, copies.last().trim().lines().size)

    controller.pause().stop().destroy()
  }

  @Test fun backToBackSyncTriggersDeduplicateAndShowInFlightStatus() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val clock = shadowOf(Looper.getMainLooper())
    val uri = Uri.parse("content://test.drive/document/piano-reflex-inflight")
    val copies = mutableListOf<String>()
    var holdFirstRoundWrite = false
    val writeStarted = CountDownLatch(1)
    val allowWriteToFinish = CountDownLatch(1)
    shadowOf(controller.get().contentResolver).registerOutputStreamSupplier(uri) {
      if (holdFirstRoundWrite) {
        holdFirstRoundWrite = false
        writeStarted.countDown()
        assertTrue(allowWriteToFinish.await(5, TimeUnit.SECONDS))
      }
      object : ByteArrayOutputStream() {
        override fun close() { copies.add(toString("UTF-8")) }
      }
    }
    fun click(id: Int) { controller.get().findViewById<Button>(id).performClick(); clock.idle() }
    fun finishWrites() {
      getStaticField<ExecutorService>(MainActivity::class.java, "statsCopies").submit {}.get(5, TimeUnit.SECONDS)
      clock.idle()
    }
    fun status() = controller.get().findViewById<TextView>(R.id.tvStatsSync).text.toString()

    click(R.id.btnStatsSync)
    val picker = shadowOf(controller.get()).nextStartedActivityForResult.intent
    shadowOf(controller.get()).receiveResult(picker, Activity.RESULT_OK, Intent().setData(uri))
    finishWrites()
    assertEquals(1, copies.size)

    // Finish a round while holding the Drive stream open so we can inspect in-flight status and queue a second trigger.
    holdFirstRoundWrite = true
    setField(controller.get(), "roundLength", 1)
    click(R.id.btnStart)
    click(R.id.btnPlayed)
    clock.idleFor(Duration.ofSeconds(1))
    assertTrue(writeStarted.await(5, TimeUnit.SECONDS))
    assertTrue("status indicates sync is in progress", status().contains(controller.get().getString(R.string.data_sync_in_progress)))

    // Leaving the app while that same snapshot is already being written must not write a duplicate copy once the first succeeds.
    controller.pause().stop()
    allowWriteToFinish.countDown()
    finishWrites()
    assertEquals(2, copies.size)
    assertFalse("in-flight indicator clears once sync finishes", status().contains(controller.get().getString(R.string.data_sync_in_progress)))
    assertTrue(status().contains("1 press"))

    // Calling syncStatsCopy() when already up to date is a no-op, and retries when dirty.
    controller.restart().start().resume()
    controller.get().syncStatsCopy()
    finishWrites()
    assertEquals(2, copies.size)

    val history = getField<MutableList<TrainerAudioStore.Rep>>(controller.get(), "history")
    history.add(TrainerAudioStore.Rep(System.currentTimeMillis() + 5000L, StatsStore.LETTERS, true, 0, "G", 540, true, -1, -1, -1, true))
    controller.get().syncStatsCopy()
    finishWrites()
    assertEquals(3, copies.size)
    assertEquals(3, copies.last().trim().lines().size)

    controller.pause().stop().destroy()
  }
}
