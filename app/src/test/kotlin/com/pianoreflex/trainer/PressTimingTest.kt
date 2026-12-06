package com.pianoreflex.trainer

import android.os.Looper
import android.os.SystemClock
import android.widget.Button
import java.io.File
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
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers.getField

/** A press is timed from when it reached the device, and saving it never waits on the main thread. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PressTimingTest {
  /** When the prompt now showing went up. Idling the test's clock runs the prompt's own animation, so "now" is later. */
  private fun shownAt(activity: MainActivity) = getField<Long>(activity, "startMs")

  private fun target(activity: MainActivity) = 60 + StudioKeys.semitoneOfWhite("CDEFGAB".indexOf(getField<String>(activity, "curNote")))

  @Test fun aPressIsTimedFromWhenItArrivedNotFromWhenTheMainThreadGotToIt() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val history = getField<List<TrainerAudioStore.Rep>>(activity, "history")
    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()

    val arrived = shownAt(activity) + 500
    // The main thread was busy for 70 ms before it handled the note.
    ShadowSystemClock.advanceBy(Duration.ofMillis(arrived + 70 - SystemClock.elapsedRealtime()))
    midi.onNoteOn(target(activity), 90, "Test piano", arrived)
    assertEquals(500, history.last().ms)
    assertTrue(history.last().correct)

    // A time from the future is not believed: the press cannot be later than now.
    clock.idleFor(Duration.ofMillis(600))
    val before = history.size
    ShadowSystemClock.advanceBy(Duration.ofMillis(300))
    val handled = SystemClock.elapsedRealtime()
    midi.onNoteOn(target(activity), 90, "Test piano", handled + 5_000)
    assertEquals(before + 1, history.size)
    assertEquals((handled - shownAt(activity)).toInt(), history.last().ms)
    controller.pause().stop().destroy()
  }

  @Test fun twoHandsThatSharedARadioSlotKeepTheirTrueGap() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val history = getField<List<TrainerAudioStore.Rep>>(activity, "history")
    activity.findViewById<Button>(R.id.modeBoth).performClick()
    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    val now = shownAt(activity) + 900
    ShadowSystemClock.advanceBy(Duration.ofMillis(now - SystemClock.elapsedRealtime()))
    val note = target(activity)
    // Both notes are handled in the same instant, but the keyboard's clock put them 9 ms apart.
    midi.onNoteOn(note - 12, 90, "Test piano", now - 9)
    midi.onNoteOn(note, 90, "Test piano", now)
    assertEquals(9, history.last().gapMs)
    assertEquals(900, history.last().ms)
    controller.pause().stop().destroy()
  }

  @Test fun aPressIsOnDiskByTheTimeTheAppIsOutOfView() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val file = File(activity.filesDir, "history.csv")
    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    ShadowSystemClock.advanceBy(Duration.ofMillis(400))
    val took = (SystemClock.elapsedRealtime() - shownAt(activity)).toInt()
    midi.onNoteOn(target(activity), 90, "Test piano")
    // Leaving the app waits for the writer, so nothing is lost if the system then closes the app.
    controller.pause().stop()
    val saved = StatsStore.load(file)
    assertEquals(1, saved.size)
    assertEquals(took, saved[0].ms)

    // Back in the app, the results are written in the order they happened.
    controller.start().resume()
    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    repeat(3) {
      ShadowSystemClock.advanceBy(Duration.ofMillis(300L + it))
      midi.onNoteOn(target(activity), 90, "Test piano")
      clock.idleFor(Duration.ofMillis(600))
    }
    getField<ExecutorService>(activity, "statsWriter").submit {}.get(8, TimeUnit.SECONDS)
    assertEquals(4, StatsStore.load(file).size)
    assertEquals(getField<List<TrainerAudioStore.Rep>>(activity, "history").map { it.ts }, StatsStore.load(file).map { it.ts })
    controller.pause().stop().destroy()
  }
}
