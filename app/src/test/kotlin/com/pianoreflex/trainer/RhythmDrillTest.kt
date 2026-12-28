package com.pianoreflex.trainer

import android.os.Looper
import android.view.View
import android.widget.TextView
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import java.text.SimpleDateFormat
import java.time.Duration
import java.util.Locale
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.getField

/** The Rhythm drill in the app: opening it, a phrase played against the click, and what is logged and kept. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RhythmDrillTest {
  @Before
  fun setUp() {
    roomQuestionAnswered()
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  private fun keys(activity: MainActivity) =
    getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")

  @Test
  fun aPhraseInThreeFourIsCountedInJudgedLoggedAndKept() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    val card = activity.findViewById<View>(R.id.rhythmContent)
    assertEquals(View.GONE, card.visibility)

    activity.findViewById<View>(R.id.btnRhythm).performClick()
    clock.idle()
    assertEquals(View.VISIBLE, card.visibility)
    assertEquals(View.GONE, activity.findViewById<View>(R.id.promptContent).visibility)
    activity.findViewById<View>(R.id.rhythmThree).performClick()
    activity.findViewById<View>(R.id.rhythmFaster).performClick()
    activity.findViewById<View>(R.id.rhythmSlower).performClick()
    assertEquals("72 bpm", activity.findViewById<TextView>(R.id.tvRhythmTempo).text.toString())

    val drill = getField<RhythmDrill>(activity, "rhythm")
    assertEquals(3, drill.metre)
    assertFalse("a key before the click starts is not the drill's", drill.noteOn(60, 80, 0L))
    activity.findViewById<View>(R.id.btnRhythmStart).performClick()
    assertTrue(drill.running)
    assertFalse("the choices are held while the click runs", activity.findViewById<View>(R.id.rhythmFaster).isEnabled)
    val view = activity.findViewById<RhythmView>(R.id.rhythmView)

    // The count-in: one bar of beats before the first note.
    clock.idleFor(Duration.ofMillis(RhythmDrill.LEAD_MS + 10))
    assertEquals(-3, view.litBeat)
    assertEquals("Count in: 1", view.shownCaption)

    val phrase = drill.phrase
    val beat = Rhythm.beatMs(72)
    val firstLong = phrase.notes.indexOfFirst { it.beats == 2 }
    // One note is left out: a one-beat note that is none of the ones played early, late or short.
    val skip = phrase.notes.indices.last { phrase.notes[it].beats == 1 && it != 0 && it != 2 }
    val midi = keys(activity)
    val history = getField<MutableList<Rep>>(activity, "history")
    val before = history.size
    for ((i, n) in phrase.notes.withIndex()) {
      if (i == skip) continue
      val late = when (i) { 0 -> -40L; 2 -> 200L; else -> 30L }
      val on = Rhythm.beatAt(drill.start, 72, n.beat) + late
      val held = if (i == firstLong) beat else n.beats * beat * 0.9
      midi.onNoteOn(if (i == 0) 61 else 60 + i, 90, "test", on)
      midi.onNoteOff(if (i == 0) 61 else 60 + i, "test", on + held.toLong())
    }
    assertEquals("a note lights as soon as it is played", RhythmView.IN_TIME, view.markOf(0))
    assertEquals(RhythmView.OFF_TIME, view.markOf(2))
    assertEquals("late note carries late timing direction", RhythmView.TIMING_LATE, view.timingOf(2))
    assertEquals(NotationMarkers.Glyph.CHECK, view.glyphOf(0))
    assertEquals(NotationMarkers.Glyph.LATE, view.glyphOf(2))
    assertFalse("the round is not a practice round", getField<PracticeRound>(activity, "practice").running)

    clock.idleFor(Duration.ofMillis((beat * (phrase.beats + 4)).toLong()))
    assertFalse(drill.running)
    assertTrue(activity.findViewById<View>(R.id.rhythmFaster).isEnabled)
    assertEquals(NotationMarkers.Glyph.NONE, view.glyphOf(skip))
    val a11y = view.contentDescription.toString()
    assertTrue("TalkBack summary includes in-time count: $a11y", a11y.contains("${phrase.notes.size - 2} of ${phrase.notes.size} notes in time"))
    assertTrue("TalkBack summary includes off-time and late count: $a11y", a11y.contains("1 off time (1 late)"))
    assertTrue("TalkBack summary includes unplayed count: $a11y", a11y.contains("1 not played"))

    val log = DiagLog.shared().text().substringAfterLast("rhythm: started, 3/4 at 72 bpm")
    val played = phrase.notes.size - 1
    val near = played - 1
    val share = Math.round(near * 100f / phrase.notes.size)
    val longs = phrase.notes.count { it.beats == 2 }
    assertTrue(log, log.contains("rhythm: note 1 (bar 1 beat 1, ${phrase.notes[0].beats} beat"))
    assertTrue(log, log.contains(" 40 ms early, held "))
    val left = phrase.notes[skip]
    assertTrue(log, log.contains("rhythm: note ${skip + 1} (bar ${left.beat / 3 + 1} beat ${left.beat % 3 + 1}, 1 beat) not played"))
    assertTrue(log, log.contains(" 200 ms late, held "))
    assertTrue(log, log.contains("held 1.00 beats, let go short"))
    assertTrue(log, log.contains("rhythm in the round: 3/4 at 72 bpm, ${phrase.notes.size} notes, $played played, " +
      "$share% within 120 ms of the beat, ${longs - 1} of $longs two-beat notes held 1.5 beats or more, 0 extra presses, typically 30 ms late"))
    assertTrue(log, log.contains("mark not met"))

    val shown = activity.findViewById<TextView>(R.id.tvRhythmResult).text.toString()
    assertTrue(shown, shown.startsWith("$share% within 120 ms of the beat · ${longs - 1} of $longs two-beat notes held"))

    val rows = history.subList(before, history.size)
    assertEquals(played, rows.size)
    assertEquals("the skipped note lowers lesson accuracy", 1, rows.sumOf { it.rhythmPenalties })
    assertTrue(rows.all { it.mode() == StatsStore.RHYTHM && it.bpm == 72 })
    assertEquals(-40, rows[0].beatOffsetMs)
    assertEquals("C#", rows[0].note)
    assertEquals(61, rows[0].playedMidi)
    assertEquals(90, rows[0].velocity)
    assertTrue(rows[0].correct)
    assertFalse("200 ms late is not in time", rows.first { it.beatOffsetMs == 200 }.correct)
    val longRow = rows.first { it.expectedBeats == 2f }
    assertEquals(1f, longRow.heldBeats, 0.01f)
    val line = StatsStore.toLine(rows[0], SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US))
    assertTrue(line, line.contains(",rhythm,"))
    val back = StatsStore.parseLine(line)!!
    assertEquals(StatsStore.RHYTHM, back.mode())
    assertEquals("C#", back.note)
    assertEquals(-40, back.beatOffsetMs)

    // A practice round takes the card back.
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    assertEquals(View.GONE, card.visibility)
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.promptContent).visibility)
    assertTrue(getField<PracticeRound>(activity, "practice").running)
  }

  @Test
  fun playingOnlyTheDownbeatsDoesNotCompleteTheLesson() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    activity.findViewById<View>(R.id.btnRhythm).performClick()
    val drill = getField<RhythmDrill>(activity, "rhythm")
    val history = getField<MutableList<Rep>>(activity, "history")
    val before = history.size
    for (metre in listOf(R.id.rhythmThree, R.id.rhythmFour)) {
      activity.findViewById<View>(metre).performClick()
      repeat(6) {
        activity.findViewById<View>(R.id.btnRhythmStart).performClick()
        for (bar in 0 until Rhythm.BARS) {
          val on = Rhythm.beatAt(drill.start, drill.bpm, bar * drill.metre)
          drill.noteOn(60, 90, on)
          drill.noteOff(60, on + 300)
        }
        clock.idleFor(Duration.ofSeconds(20))
        assertFalse(drill.running)
      }
    }
    val rows = history.drop(before)
    assertEquals("only actual hits count as activity", 48, rows.size)
    assertTrue(rows.all { it.correct })
    val step = LessonPath.standing(rows)[6]
    assertFalse(step.met())
    assertTrue(step.checks.all { it.kind == LessonPath.Lack.RHYTHM_IN_TIME && it.have <= 50 })
    assertFalse("no permanent credit either", activity.stepDone(6))
  }

  @Test
  fun stoppingEarlyJudgesNothingAndClosingStopsTheClick() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    val history = getField<MutableList<Rep>>(activity, "history")
    val before = history.size
    activity.findViewById<View>(R.id.btnRhythm).performClick()
    activity.findViewById<View>(R.id.btnRhythmStart).performClick()
    val drill = getField<RhythmDrill>(activity, "rhythm")
    clock.idleFor(Duration.ofMillis(2000))
    keys(activity).onNoteOn(60, 80, "test", drill.start)
    activity.findViewById<View>(R.id.btnRhythmStart).performClick()
    assertFalse(drill.running)
    clock.idleFor(Duration.ofMillis(30_000))
    assertEquals(before, history.size)
    assertTrue(DiagLog.shared().text().substringAfterLast("rhythm: started").contains("rhythm: stopped before the end, nothing judged"))

    activity.findViewById<View>(R.id.btnRhythmStart).performClick()
    assertTrue(drill.running)
    activity.findViewById<View>(R.id.btnRhythm).performClick()
    assertFalse(drill.running)
    assertEquals(View.GONE, activity.findViewById<View>(R.id.rhythmContent).visibility)
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.promptContent).visibility)
  }
}
