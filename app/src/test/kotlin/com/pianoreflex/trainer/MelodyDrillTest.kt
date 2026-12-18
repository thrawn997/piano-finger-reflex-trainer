package com.pianoreflex.trainer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.getField

/** A written tune in the app: chosen, played step by step and with the beat, drawn, logged and kept. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MelodyDrillTest {
  @Before
  fun setUp() {
    roomQuestionAnswered()
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  private fun keys(activity: MainActivity) =
    getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")

  private fun picture(view: View, name: String): Bitmap {
    val w = 720
    val h = 360
    view.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    view.layout(0, 0, w, h)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(Ui.attr(view.context, com.google.android.material.R.attr.colorSurfaceContainer))
    view.draw(c)
    val dir = File(if (File("src/main").isDirectory) "build/reports/melody" else "app/build/reports/melody")
    dir.mkdirs()
    FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return bmp
  }

  private fun differing(a: Bitmap, b: Bitmap): Int {
    var n = 0
    for (y in 0 until a.height step 2) for (x in 0 until a.width step 2) if (a.getPixel(x, y) != b.getPixel(x, y)) n++
    return n
  }

  @Test
  fun aTuneWaitsForEachRightKeyStepByStep() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    val card = activity.findViewById<View>(R.id.melodyContent)
    assertEquals(View.GONE, card.visibility)
    activity.findViewById<View>(R.id.btnMelody).performClick()
    clock.idle()
    assertEquals(View.VISIBLE, card.visibility)
    assertEquals(View.GONE, activity.findViewById<View>(R.id.promptContent).visibility)
    val drill = getField<MelodyDrill>(activity, "melody")
    assertTrue(drill.stepped)
    val title = activity.findViewById<TextView>(R.id.tvMelodyTitle).text.toString()
    assertTrue(title, title.startsWith("Hot Cross Buns · 4/4 · 1 of "))

    val view = activity.findViewById<MelodyView>(R.id.melodyView)
    val idle = picture(view, "step-idle")
    activity.findViewById<View>(R.id.btnMelodyStart).performClick()
    assertTrue(drill.running)
    assertEquals(0, view.litNote)
    assertTrue("the note to play is lit", differing(idle, picture(view, "step-first-note")) > 20)

    val tune = drill.melody
    val midi = keys(activity)
    val history = getField<MutableList<Rep>>(activity, "history")
    val before = history.size
    var at = drill.start
    for ((i, n) in tune.notes.withIndex()) {
      at += 700
      if (i == 2) {
        midi.onNoteOn(n.midi + 2, 70, "test", at)
        assertEquals("a wrong key moves nothing on", 2, drill.position)
        assertEquals(MelodyView.OFF, view.markOf(2))
        at += 300
      }
      midi.onNoteOn(n.midi, 80, "test", at)
      midi.onNoteOff(n.midi, "test", at + 400)
    }
    assertFalse(drill.running)
    assertEquals(MelodyView.GOOD, view.markOf(0))
    assertEquals("a note that took a wrong key first stays amber", MelodyView.OFF, view.markOf(2))
    assertEquals(NotationMarkers.Glyph.CHECK, view.glyphOf(0))
    assertEquals(NotationMarkers.Glyph.CROSS, view.glyphOf(2))
    val stepA11y = view.contentDescription.toString()
    assertTrue("step mode TalkBack summarizes right vs off: $stepA11y",
      stepA11y.contains("${tune.notes.size - 1} of ${tune.notes.size} notes right on first try, 1 off"))
    picture(view, "step-done")

    val share = Math.round((tune.notes.size - 1) * 100f / tune.notes.size)
    val log = DiagLog.shared().text().substringAfterLast("melody: started, Hot Cross Buns, 4/4, step by step")
    assertTrue(log, log.contains("melody: note 3 C4 (bar 1 beat 3, finger 1) after 1 wrong, struck 80"))
    assertTrue(log, log.contains("melody in the round: Hot Cross Buns, 4/4, step by step, ${tune.notes.size} notes, $share% right keys, " +
      "fingers not seen, no beat kept so time and held lengths not judged, striking 100% even"))
    val shown = activity.findViewById<TextView>(R.id.tvMelodyResult).text.toString()
    assertTrue(shown, shown.startsWith("$share% right keys · striking 100% even"))

    val rows = history.subList(before, history.size)
    assertEquals(tune.notes.size, rows.size)
    assertTrue(rows.all { it.mode() == StatsStore.MELODY && it.clef == "treble" && it.rightHand && it.bpm == 0 })
    assertEquals(60, rows[2].targetMidi)
    assertFalse("first try it was not", rows[2].correct)
    assertEquals(2, rows[2].attempt)
    assertEquals(1, rows[2].finger)
    assertTrue(rows[0].correct)
    assertEquals(StatsStore.MELODY, StatsStore.parseLine(StatsStore.toLine(rows[0], java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)))!!.mode())
  }

  @Test
  fun aTuneInThreeIsPlayedWithTheBeat() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    activity.findViewById<View>(R.id.btnMelody).performClick()
    val drill = getField<MelodyDrill>(activity, "melody")
    while (drill.melody.metre != 3) activity.findViewById<View>(R.id.melodyNext).performClick()
    activity.findViewById<View>(R.id.melodyBeat).performClick()
    repeat(8) { activity.findViewById<View>(R.id.melodyFaster).performClick() }
    activity.findViewById<View>(R.id.melodySlower).performClick()
    assertEquals("80 bpm", activity.findViewById<TextView>(R.id.tvMelodyTempo).text.toString())
    assertFalse(drill.stepped)
    val tune = drill.melody
    val view = activity.findViewById<MelodyView>(R.id.melodyView)

    activity.findViewById<View>(R.id.btnMelodyStart).performClick()
    assertFalse("the choices are held while it plays", activity.findViewById<View>(R.id.melodyNext).isEnabled)
    clock.idleFor(Duration.ofMillis(MelodyDrill.LEAD_MS + 10))
    assertEquals("Count in: 1", view.shownCaption)
    picture(view, "beat-count-in")

    val beat = Rhythm.beatMs(80)
    val midi = keys(activity)
    val history = getField<MutableList<Rep>>(activity, "history")
    val before = history.size
    for ((i, n) in tune.notes.withIndex()) {
      val on = Rhythm.beatAt(drill.start, 80, n.beat) + if (i == 1) 200L else 20L
      val key = if (i == 4) n.midi + 1 else n.midi
      midi.onNoteOn(key, 80, "test", on)
      midi.onNoteOff(key, "test", on + (n.beats * beat * 0.9).toLong())
    }
    clock.idleFor(Duration.ofMillis((beat * (tune.metre + 4.5)).toLong()))
    assertEquals("the bar being played is marked", 1, view.litBar)
    picture(view, "beat-second-bar")
    clock.idleFor(Duration.ofMillis((beat * (tune.beats + 2)).toLong()))
    assertFalse(drill.running)
    assertEquals(NotationMarkers.Glyph.CHECK, view.glyphOf(0))
    assertEquals("late right key shows late chevron", NotationMarkers.Glyph.LATE, view.glyphOf(1))
    assertEquals("wrong key shows cross", NotationMarkers.Glyph.CROSS, view.glyphOf(4))
    val timedA11y = view.contentDescription.toString()
    assertTrue("timed TalkBack summarizes in-time and late: $timedA11y",
      timedA11y.contains("${tune.notes.size - 2} of ${tune.notes.size} notes right and in time, 2 off (1 late)"))
    picture(view, "beat-done")

    val n = tune.notes.size
    val keys = Math.round((n - 1) * 100f / n)
    val time = Math.round((n - 1) * 100f / n)
    val longs = tune.notes.count { it.beats == 2 }
    val log = DiagLog.shared().text().substringAfterLast("melody: started, ${tune.title}, 3/4, with the beat at 80 bpm")
    assertTrue(log, log.contains("200 ms late, held "))
    assertTrue(log, log.contains(" answered with "))
    assertTrue(log, log.contains("melody in the round: ${tune.title}, 3/4, with the beat at 80 bpm, $n notes, $keys% right keys, fingers not seen, " +
      "$time% within 150 ms of the beat, $longs of $longs two-beat notes held long enough, striking 100% even, 0 extra presses, mark met for keys and time, fingers not judged"))
    assertTrue(activity.findViewById<TextView>(R.id.tvMelodyResult).text.toString().endsWith("That meets the mark for keys and time. Fingers were not checked."))
    val rows = history.subList(before, history.size)
    assertEquals(n, rows.size)
    assertTrue(rows.all { it.bpm == 80 && it.mode() == StatsStore.MELODY })
    assertEquals(200, rows[1].beatOffsetMs)
    assertFalse(rows[4].correct)

    // A practice round takes the card back.
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    assertEquals(View.GONE, activity.findViewById<View>(R.id.melodyContent).visibility)
    assertTrue(getField<PracticeRound>(activity, "practice").running)
  }

  @Test
  fun openingOneCardClosesTheOther() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    activity.findViewById<View>(R.id.btnRhythm).performClick()
    activity.findViewById<View>(R.id.btnMelody).performClick()
    assertEquals(View.GONE, activity.findViewById<View>(R.id.rhythmContent).visibility)
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.melodyContent).visibility)
    activity.findViewById<View>(R.id.btnRhythm).performClick()
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.rhythmContent).visibility)
    assertEquals(View.GONE, activity.findViewById<View>(R.id.melodyContent).visibility)
    assertEquals(View.GONE, activity.findViewById<View>(R.id.promptContent).visibility)
  }

  @Test
  fun lookAheadMasksActiveNoteAndCuesUpcomingInStepAndTimedModesWithoutChangingGrading() {
    val clock = shadowOf(Looper.getMainLooper())
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    clock.idle()

    activity.findViewById<View>(R.id.btnMelody).performClick()
    clock.idle()
    val drill = getField<MelodyDrill>(activity, "melody")
    val view = activity.findViewById<MelodyView>(R.id.melodyView)
    val toggle = activity.findViewById<com.google.android.material.button.MaterialButton>(R.id.melodyLookAhead)

    // Defaults off.
    assertFalse(drill.lookAhead)
    assertFalse(view.isLookAhead)
    assertFalse(toggle.isChecked)

    // Turn Look ahead on -> persists and updates hint.
    toggle.performClick()
    clock.idle()
    assertTrue(drill.lookAhead)
    assertTrue(view.isLookAhead)
    assertTrue(toggle.isChecked)
    assertTrue(activity.findViewById<TextView>(R.id.tvMelodyResult).text.toString().contains("Look ahead on"))

    // 1. Step mode: note 0 starts unmasked for a short glance while cueing note 1, masks after GLANCE_MS,
    //    unmasks on a wrong key for recovery, masks note 1 immediately upon advance, and clears at finish.
    val tune = drill.melody
    activity.findViewById<View>(R.id.btnMelodyStart).performClick()
    assertFalse("Look ahead toggle locked while tune is running", toggle.isEnabled)
    assertEquals(0, view.litNote)
    assertEquals("note 0 visible during opening glance", MelodyView.NONE, view.maskedNote)
    assertEquals("note 1 cued ahead from the start", 1, view.cueNote)
    val beforeMask = picture(view, "lookahead-step-glance")

    clock.idleFor(Duration.ofMillis(MelodyDrill.GLANCE_MS + 20))
    assertEquals("note 0 masked after glance", 0, view.maskedNote)
    assertEquals(1, view.cueNote)
    val afterMask = picture(view, "lookahead-step-masked")
    assertTrue("masking changes rendered pixels visibly", differing(beforeMask, afterMask) > 20)

    val midi = keys(activity)
    val history = getField<MutableList<Rep>>(activity, "history")
    val beforeHistory = history.size
    var at = drill.start + MelodyDrill.GLANCE_MS + 100

    // Wrong key on note 0 unmasks it for recovery without advancing.
    midi.onNoteOn(tune.notes[0].midi + 2, 80, "test", at)
    assertEquals(0, drill.position)
    assertEquals("wrong key unmasks stuck note", MelodyView.NONE, view.maskedNote)
    assertEquals(1, view.cueNote)

    // Right key on note 0 advances to note 1, which masks immediately while cueing note 2.
    at += 300
    midi.onNoteOn(tune.notes[0].midi, 85, "test", at)
    midi.onNoteOff(tune.notes[0].midi, "test", at + 200)
    assertEquals(1, drill.position)
    assertEquals(1, view.litNote)
    assertEquals("note 1 masked right on advance", 1, view.maskedNote)
    assertEquals("note 2 cued ahead", 2, view.cueNote)

    // Finish the rest of the tune: last note has cueNote == NONE, and finish clears mask/cue.
    for (i in 1 until tune.notes.size) {
      at += 400
      if (i == tune.notes.lastIndex) assertEquals(MelodyView.NONE, view.cueNote)
      midi.onNoteOn(tune.notes[i].midi, 85, "test", at)
      midi.onNoteOff(tune.notes[i].midi, "test", at + 200)
    }
    assertFalse(drill.running)
    assertEquals(MelodyView.NONE, view.maskedNote)
    assertEquals(MelodyView.NONE, view.cueNote)
    assertTrue(toggle.isEnabled)
    // Grading & history are completely unaffected by Look ahead.
    val stepRows = history.subList(beforeHistory, history.size)
    assertEquals(tune.notes.size, stepRows.size)
    assertFalse(stepRows[0].correct)
    assertTrue(stepRows.drop(1).all { it.correct && it.mode() == StatsStore.MELODY })
    assertTrue(DiagLog.shared().text().contains(", look ahead on"))

    // 2. Timed mode ("With the beat"): last beat of count-in cues note 0; beat 0 masks note 0 and cues note 1.
    activity.findViewById<View>(R.id.melodyBeat).performClick()
    clock.idle()
    assertFalse(drill.stepped)
    activity.findViewById<View>(R.id.btnMelodyStart).performClick()
    val beatMs = Rhythm.beatMs(drill.bpm).toLong()
    // Advance to the final count-in beat (beat = -1).
    clock.idleFor(Duration.ofMillis(MelodyDrill.LEAD_MS + (tune.metre - 1) * beatMs + 10))
    assertEquals("no active note during count-in", MelodyView.NONE, view.litNote)
    assertEquals("first note cued on final count-in beat", 0, view.cueNote)

    // Advance onto beat 0: note 0 is masked at onset while note 1 is cued ahead.
    clock.idleFor(Duration.ofMillis(beatMs + 10))
    assertEquals(0, view.litNote)
    assertEquals(0, view.maskedNote)
    assertEquals(1, view.cueNote)
    picture(view, "lookahead-beat-onset")

    // Cancelling clears mask and cue cleanly.
    activity.findViewById<View>(R.id.btnMelodyStart).performClick()
    assertEquals(MelodyView.NONE, view.maskedNote)
    assertEquals(MelodyView.NONE, view.cueNote)

    // Persisted preference restores across activity restart.
    controller.pause().stop().destroy()
    val second = Robolectric.buildActivity(MainActivity::class.java).setup()
    clock.idle()
    assertTrue(getField<MelodyDrill>(second.get(), "melody").lookAhead)
    assertTrue(second.get().findViewById<com.google.android.material.button.MaterialButton>(R.id.melodyLookAhead).isChecked)
    second.pause().stop().destroy()
  }
}
