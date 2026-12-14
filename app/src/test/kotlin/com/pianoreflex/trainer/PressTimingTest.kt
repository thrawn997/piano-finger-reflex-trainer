package com.pianoreflex.trainer

import android.os.Handler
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
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/** A press is timed from when it reached the device, and saving it never waits on the main thread. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PressTimingTest {
  private fun practice(activity: MainActivity) = getField<PracticeRound>(activity, "practice")

  /** When the prompt now showing went up. Idling the test's clock runs the prompt's own animation, so "now" is later. */
  private fun shownAt(activity: MainActivity) = practice(activity).startMs

  private fun target(activity: MainActivity) = 60 + StudioKeys.semitoneOfWhite("CDEFGAB".indexOf(practice(activity).curNote))

  @Test fun quickRestartOwnsItsPromptAndClockEvenAfterTheLastAnswer() {
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val start = activity.findViewById<Button>(R.id.btnStart)
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val ui = getField<Handler>(activity, "ui")
    // Observe the actual chime requests without a live audio thread draining them.
    getField<SynthEngine>(activity, "audio").stop()
    val audio = SynthEngine()
    setField(activity, "audio", audio)
    val notes = getField<java.util.Queue<*>>(audio, "queue")
    for (length in listOf(20, 1)) {
      setField(activity, "roundLength", length)
      start.performClick()
      clock.idleFor(Duration.ofMillis(300))
      midi.onNoteOn(target(activity), 90, "Test piano")
      assertEquals(1, activity.studioHost().roundDone())
      notes.clear()
      activity.studioHost().milestoneChime(2)
      clock.idleFor(Duration.ofMillis(90)) // The chime has begun, with more notes on the way.
      assertEquals(2, notes.size)
      var unrelated = false
      ui.postDelayed({ unrelated = true }, 150)
      start.performClick()
      notes.clear()
      start.performClick()
      val began = shownAt(activity)
      val pick = practice(activity).lastPick
      clock.idleFor(Duration.ofMillis(1200))
      assertTrue(unrelated)
      assertTrue(notes.isEmpty())
      assertTrue(activity.studioHost().roundRunning())
      assertSame(pick, practice(activity).lastPick)
      assertEquals(began, shownAt(activity))
      assertEquals(0, activity.studioHost().roundDone())
      start.performClick()
    }
    controller.pause().stop().destroy()
  }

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

  @Test fun aWrongKeyIsSavedAsTheKeyPlayedAndTheRightOneAsTheSecondTry() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    val asked = practice(activity).curNote
    val right = target(activity)
    // Two wrong keys, then the right one: only the first miss is kept, and the right key is the third try.
    val wrong = if (asked == "D") "E" else "D"
    val wrongKey = 60 + StudioKeys.semitoneOfWhite("CDEFGAB".indexOf(wrong))
    ShadowSystemClock.advanceBy(Duration.ofMillis(400))
    midi.onNoteOn(wrongKey, 90, "Test piano")
    clock.idleFor(Duration.ofMillis(200))
    midi.onNoteOn(wrongKey, 90, "Test piano")
    clock.idleFor(Duration.ofMillis(200))
    midi.onNoteOn(right, 90, "Test piano")
    controller.pause().stop()
    val saved = StatsStore.load(File(activity.filesDir, "history.csv"))
    assertEquals(2, saved.size)
    assertFalse(saved[0].correct)
    assertEquals(asked, saved[0].note)
    assertEquals(wrong, saved[0].played)
    assertEquals(1, saved[0].attempt)
    assertTrue(saved[1].correct)
    assertEquals(asked, saved[1].played)
    assertEquals(3, saved[1].attempt)
  }

  @Test fun anAwardIsWrittenToTheLogAndAnAnswerWithoutOneIsNot() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    fun awards() = DiagLog.shared().text().lines().filter { " award " in it }
    val before = awards().size
    // A daily goal of one right answer: the first answer of the round reaches it, the second does not.
    setField(activity, "dailyGoal", 1)
    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    val asked = practice(activity).curNote
    ShadowSystemClock.advanceBy(Duration.ofMillis(400))
    val took = (SystemClock.elapsedRealtime() - shownAt(activity)).toInt()
    midi.onNoteOn(target(activity), 90, "Test piano")
    clock.idleFor(Duration.ofMillis(600))
    val written = awards().drop(before)
    assertEquals(written.toString(), 1, written.size)
    assertTrue(written[0], written[0].endsWith("award daily goal after prompt 1 of the round: $asked in $took ms, chime played"))

    ShadowSystemClock.advanceBy(Duration.ofMillis(400))
    midi.onNoteOn(target(activity), 90, "Test piano")
    clock.idleFor(Duration.ofMillis(600))
    assertEquals(2, activity.studioHost().roundDone())
    assertEquals(1, awards().drop(before).size)
    controller.pause().stop()
  }
}
