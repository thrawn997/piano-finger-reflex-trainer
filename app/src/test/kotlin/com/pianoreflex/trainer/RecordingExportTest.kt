package com.pianoreflex.trainer

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.widget.Button
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.xr.arcore.HandJointType
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Resetter
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.getStaticField
import org.robolectric.util.ReflectionHelpers.setField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [RecordingExportTest.WindowsFileProviderShadow::class])
class RecordingExportTest {
  /**
   * AndroidX `FileProvider.SimplePathStrategy.belongsToRoot` checks `rootPath + '/'`, which never
   * matches Windows backslash paths under Robolectric. On POSIX this delegates straight through to
   * `FileProvider.getUriForFile`; on Windows it falls back to the same configured `mRoots` using
   * `java.nio.file.Path` so `@xml/file_paths` is still enforced.
   */
  @Implements(FileProvider::class)
  class WindowsFileProviderShadow {
    companion object {
      @JvmStatic
      @Implementation
      fun getUriForFile(context: Context, authority: String, file: File): Uri {
        try {
          return Shadow.directlyOn(
            FileProvider::class.java,
            "getUriForFile",
            ClassParameter.from(Context::class.java, context),
            ClassParameter.from(String::class.java, authority),
            ClassParameter.from(File::class.java, file),
          )
        } catch (e: IllegalArgumentException) {
          if (File.separatorChar == '/') throw e
          return uriForFileOnWindows(authority, file, e)
        }
      }

      @JvmStatic
      @Resetter
      fun reset() {
        val cache = getStaticField<MutableMap<*, *>>(FileProvider::class.java, "sCache")
        synchronized(cache) { cache.clear() }
      }

      private fun uriForFileOnWindows(
        authority: String,
        file: File,
        original: IllegalArgumentException,
      ): Uri {
        val cache = getStaticField<Map<String, Any>>(FileProvider::class.java, "sCache")
        val strategy = synchronized(cache) { cache[authority] } ?: throw original
        val roots = getField<Map<String, File>>(strategy, "mRoots")
        val target = file.canonicalFile.toPath()
        var mostSpecific: Map.Entry<String, File>? = null
        var bestRoot: Path? = null
        for (entry in roots.entries) {
          val root = entry.value.canonicalFile.toPath()
          if (target.startsWith(root) && target != root) {
            if (bestRoot == null || root.toString().length > bestRoot.toString().length) {
              mostSpecific = entry
              bestRoot = root
            }
          }
        }
        if (mostSpecific == null || bestRoot == null) throw original
        val relative = bestRoot.relativize(target).joinToString("/") { it.toString() }
        val encodedPath = "${Uri.encode(mostSpecific.key)}/${Uri.encode(relative, "/")}"
        return Uri.Builder().scheme("content").authority(authority).encodedPath(encodedPath).build()
      }
    }
  }
  @Test fun existingDriveFileGetsOldAndPendingCapturesWithTheirMIDIResults() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val uri = Uri.parse("content://test.drive/document/existing-preview-5-log")
    val copies = mutableListOf<String>()
    shadowOf(activity.contentResolver).registerOutputStreamSupplier(uri) {
      object : ByteArrayOutputStream() {
        override fun close() { copies.add(toString("UTF-8")) }
      }
    }
    // An upgrade keeps the same document and the CSV already recorded on the glasses.
    activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE).edit().putString("logCopy", uri.toString()).apply()
    val local = File(activity.filesDir, HandTracker.FILE_NAME)
    val oldRow = "123,letter,L,0,C,60,1,0,L,0" + ",".repeat(HandJointType.values().size * 3) + "\n"
    val old = HandTracker.header() + oldRow
    local.writeText(old)
    val hands = getField<HandTracker>(activity, "hands")
    setField(hands, "job", Job())
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val exports = getStaticField<ExecutorService>(MainActivity::class.java, "logCopies")
    fun flush() { exports.submit {}.get(8, TimeUnit.SECONDS); clock.idle() }
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    fun frame(right: Boolean, value: Float) {
      hands.acceptFrame(right, true, FloatArray(HandJointType.values().size * 3) { value })
    }
    fun section(report: String, name: String): String {
      val start = "---- $name ----\n"
      val end = "---- end $name ----\n"
      assertTrue(report.contains(start) && report.contains(end))
      return report.substringAfter(start).substringBefore(end)
    }

    click(R.id.btnStart)
    frame(false, .1234f)
    ShadowSystemClock.advanceBy(Duration.ofMillis(60))
    val target = "CDEFGAB".indexOf(getField<PracticeRound>(activity, "practice").curNote)
    val wrong = 60 + StudioKeys.semitoneOfWhite((target + 1) % 7)
    val correct = 60 + StudioKeys.semitoneOfWhite(target)
    midi.onNoteOn(wrong, 90, "Test piano")
    ShadowSystemClock.advanceBy(Duration.ofMillis(40))
    midi.onNoteOn(correct, 90, "Test piano")
    activity.findViewById<Button>(R.id.btnStart).performClick() // Both recording windows are still open.
    assertTrue(copies.isEmpty())
    ShadowSystemClock.advanceBy(Duration.ofMillis(100))
    frame(true, .5678f)
    clock.idleFor(Duration.ofMillis(550))
    flush()
    val report = copies.single()
    val handCsv = section(report, "hands.csv")
    assertEquals(local.readText(), handCsv)
    assertTrue(handCsv.startsWith(old))
    val frames = handCsv.removePrefix(old).trimEnd().lines().map { it.split(',') }
    assertEquals(listOf(wrong, wrong, correct, correct), frames.map { it[5].toInt() })
    assertEquals(listOf("0", "0", "1", "1"), frames.map { it[6] })
    assertTrue(frames.filter { it[8] == "L" }.all { it[7].toInt() < 0 && it[10] == "0.1234" })
    assertTrue(frames.filter { it[8] == "R" }.all { it[7].toInt() > 0 && it[10] == "0.5678" })
    assertTrue(report.contains("round ended, 1 right, 1 wrong"))
    assertTrue(report.contains("saved with 2 hand positions"))
    val results = StatsStore.read(section(report, "history.csv").byteInputStream())
    assertEquals(listOf(false, true), results.map { it.correct })

    click(R.id.btnDiagShare)
    getField<ExecutorService>(activity, "io").submit {}.get(8, TimeUnit.SECONDS)
    flush()
    val sharedFile = File(activity.cacheDir, "shared").listFiles()!!.single { it.extension == "txt" }
    val shared = sharedFile.readText()
    assertEquals(handCsv, section(shared, "hands.csv"))
    assertEquals(section(report, "history.csv"), section(shared, "history.csv"))
    val chooser = shadowOf(activity).nextStartedActivity
    assertEquals(Intent.ACTION_CHOOSER, chooser.action)
    val shareIntent = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)!!
    val sharedUri = IntentCompat.getParcelableExtra(shareIntent, Intent.EXTRA_STREAM, Uri::class.java)
    assertEquals(Uri.parse("content://${activity.packageName}.files/shared/${sharedFile.name}"), sharedUri)
    assertThrows(IllegalArgumentException::class.java) {
      FileProvider.getUriForFile(activity, "${activity.packageName}.files", File(activity.filesDir, "outside.txt"))
    }
    click(R.id.btnDiagCopy)
    flush()
    val clipboard = activity.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
    assertTrue(clipboard.contains("round ended"))
    assertFalse(clipboard.contains(HandTracker.header()))

    // Stopping automatic copies during the final half-second must also stop an already queued save.
    val before = copies.size
    click(R.id.btnStart)
    frame(false, .3333f)
    midi.onNoteOn(60, 90, "Test piano")
    click(R.id.btnStart)
    click(R.id.btnDiagSave)
    clock.idleFor(Duration.ofMillis(600))
    flush()
    assertEquals(before, copies.size)
    hands.stop()
    controller.pause().stop().destroy()
  }

  @Test fun closingDuringTheCaptureExportsTheSamplesAlreadySeen() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val uri = Uri.parse("content://test.drive/document/last-press")
    val saved = ByteArrayOutputStream()
    shadowOf(activity.contentResolver).registerOutputStream(uri, saved)
    activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE).edit().putString("logCopy", uri.toString()).apply()
    val hands = getField<HandTracker>(activity, "hands")
    val running = Job()
    setField(hands, "job", running)
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    activity.findViewById<Button>(R.id.btnStart).performClick()
    hands.acceptFrame(true, true, FloatArray(HandJointType.values().size * 3) { .4391f })
    midi.onNoteOn(61, 90, "Test piano")
    controller.pause().stop().destroy()
    clock.idleFor(Duration.ofSeconds(1))
    getStaticField<ExecutorService>(MainActivity::class.java, "logCopies").submit {}.get(8, TimeUnit.SECONDS)
    val report = saved.toString("UTF-8")
    assertTrue(report.contains("app out of view"))
    assertTrue(report.contains(",61,0,"))
    assertTrue(report.substringAfter("---- hands.csv ----").contains("0.4391"))
    assertEquals(1, report.lineSequence().count { it == "---- end hands.csv ----" })
    running.cancel()
  }
}
