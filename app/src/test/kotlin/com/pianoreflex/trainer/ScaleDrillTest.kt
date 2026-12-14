package com.pianoreflex.trainer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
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

/** The scale in the app: opened, played with each hand, ended by a wrong key, measured, logged and kept. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScaleDrillTest {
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
    val h = 200
    view.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    view.layout(0, 0, w, h)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(Ui.attr(view.context, com.google.android.material.R.attr.colorSurfaceContainer))
    view.draw(c)
    val dir = File(if (File("src/main").isDirectory) "build/reports/scale" else "app/build/reports/scale")
    dir.mkdirs()
    FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return bmp
  }

  private fun differing(a: Bitmap, b: Bitmap): Int {
    var n = 0
    for (y in 0 until a.height step 2) for (x in 0 until a.width step 2) if (a.getPixel(x, y) != b.getPixel(x, y)) n++
    return n
  }

  /** Plays the whole scale: [interval] ms into each step, each key held [held] ms and struck at [strength]. */
  private fun play(
    activity: MainActivity,
    right: Boolean,
    interval: (Int) -> Long = { 500L },
    held: Long = 480L,
    strength: (Int) -> Int = { 70 },
  ) {
    val midi = keys(activity)
    var at = SystemClock.elapsedRealtime() + 1000
    for ((i, key) in Scale.keys(right).withIndex()) {
      if (i > 0) at += interval(i)
      midi.onNoteOn(key, strength(i), "test", at)
      midi.onNoteOff(key, "test", at + held)
    }
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ScaleDrill.RELEASE_WAIT_MS + 50))
  }

  private fun start(activity: MainActivity) = activity.findViewById<View>(R.id.btnScaleStart).performClick()
  private fun shown(activity: MainActivity) = activity.findViewById<TextView>(R.id.tvScaleResult).text.toString()
  private fun lastRound() = DiagLog.shared().text().substringAfterLast("scale in the round: ").substringBefore("\n")

  @Test
  fun threeEvenRunsWithTheRightHandMeetTheMarkAndAreKept() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    val card = activity.findViewById<View>(R.id.scaleContent)
    assertEquals(View.GONE, card.visibility)
    activity.findViewById<View>(R.id.btnScale).performClick()
    clock.idle()
    assertEquals(View.VISIBLE, card.visibility)
    assertEquals(View.GONE, activity.findViewById<View>(R.id.promptContent).visibility)
    assertEquals("No click", activity.findViewById<TextView>(R.id.tvScaleTempo).text.toString())
    val drill = getField<ScaleDrill>(activity, "scale")
    assertTrue(drill.right)
    val view = activity.findViewById<ScaleView>(R.id.scaleView)
    val idle = picture(view, "right-idle")
    val history = getField<MutableList<Rep>>(activity, "history")
    val before = history.size

    start(activity)
    assertTrue(drill.running)
    assertEquals(0, view.litStep)
    assertTrue("the first key is lit", differing(idle, picture(view, "right-first")) > 20)
    play(activity, right = true)
    assertFalse(drill.running)
    assertEquals(ScaleView.GOOD, view.markOf(14))
    picture(view, "right-done")
    assertEquals(
      "right hand, no click, 7000 ms, timing 100% even, striking 100% even, median gap 20 ms, " +
        "crossing notes reached in the same time as the rest and struck as hard as the run's mean, fingers not seen, meets the mark, 1 in a row",
      lastRound())
    assertEquals(
      "Timing 100% even · striking 100% even · 20 ms between keys · the crossings in time and as strong as the rest\n1 of 3 clean runs in a row.",
      shown(activity))

    val rows = history.subList(before, history.size).toList()
    assertEquals(15, rows.size)
    assertTrue(rows.all { it.mode() == StatsStore.SCALE && it.rightHand && it.clef == "treble" && it.correct && it.velocity == 70 })
    assertEquals(listOf(1, 2, 3, 1, 2, 3, 4, 5, 4, 3, 2, 1, 3, 2, 1), rows.map { it.finger })
    assertEquals(72, rows[7].targetMidi)
    assertEquals(500, rows[3].ms)
    assertEquals(20, rows[3].legatoGapMs)
    assertEquals(Rep.NO_TIMING, rows[0].legatoGapMs)
    val line = StatsStore.toLine(rows[3], java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US))
    assertTrue(line, line.contains(",scale,"))
    val back = StatsStore.parseLine(line)!!
    assertEquals(StatsStore.SCALE, back.mode())
    assertEquals(20, back.legatoGapMs)

    start(activity)
    play(activity, right = true)
    assertTrue(shown(activity), shown(activity).endsWith("2 of 3 clean runs in a row."))
    start(activity)
    play(activity, right = true, held = 540L)
    assertEquals(3, drill.streak)
    assertTrue(shown(activity), shown(activity).contains("keys overlap by 40 ms"))
    assertTrue(shown(activity), shown(activity).endsWith("3 clean runs in a row: that meets the mark for this hand."))
    assertTrue(lastRound(), lastRound().contains("median overlap 40 ms") && lastRound().endsWith("meets the mark, 3 in a row"))
  }

  @Test
  fun aWrongKeyEndsTheRunAndNamesTheStep() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    activity.findViewById<View>(R.id.btnScale).performClick()
    val drill = getField<ScaleDrill>(activity, "scale")
    val view = activity.findViewById<ScaleView>(R.id.scaleView)
    val history = getField<MutableList<Rep>>(activity, "history")
    start(activity)
    play(activity, right = true)
    assertEquals(1, drill.streak)
    val before = history.size

    start(activity)
    val midi = keys(activity)
    var at = SystemClock.elapsedRealtime()
    for (key in intArrayOf(60, 62, 64)) { at += 500; midi.onNoteOn(key, 70, "test", at); midi.onNoteOff(key, "test", at + 480) }
    // The hand did not move: G where the thumb should have passed under to F.
    midi.onNoteOn(67, 70, "test", at + 500)
    assertFalse(drill.running)
    assertEquals(0, drill.streak)
    assertEquals(ScaleView.OFF, view.markOf(3))
    picture(view, "right-wrong-key")
    assertEquals("Step 4 is F with finger 1: G4 was played. Start again.", shown(activity))
    assertEquals("right hand, no click, ended at step 4 of 15: F4 with finger 1 was wanted, G4 was played. Not a clean run", lastRound())
    assertEquals("an unfinished run is not kept", before, history.size)
    assertEquals("Start the scale", activity.findViewById<TextView>(R.id.btnScaleStart).text.toString())
  }

  @Test
  fun theLeftHandIsMeasuredForAHesitantThumpedCrossingAndDetachedKeys() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    activity.findViewById<View>(R.id.btnScale).performClick()
    activity.findViewById<View>(R.id.scaleLeft).performClick()
    val drill = getField<ScaleDrill>(activity, "scale")
    assertFalse(drill.right)
    val view = activity.findViewById<ScaleView>(R.id.scaleView)
    assertTrue(view.contentDescription.toString(), view.contentDescription.toString().endsWith("Left hand, fingers 5 4 3 2 1 3 2 1 2 3 1 2 3 4 5"))
    picture(view, "left-idle")
    val history = getField<MutableList<Rep>>(activity, "history")
    val before = history.size

    // A key of the right hand's octave is not the left hand's first key.
    start(activity)
    keys(activity).onNoteOn(60, 70, "test", SystemClock.elapsedRealtime())
    assertEquals("Step 1 is C with finger 5: C4 was played. Start again.", shown(activity))

    start(activity)
    play(activity, right = false, interval = { if (it == 5 || it == 10) 900L else 500L })
    assertTrue(shown(activity), shown(activity).contains("the crossings 80% slower"))
    assertTrue(shown(activity), shown(activity).endsWith("Even it out: the mark is 85% even timing."))
    assertTrue(lastRound(), lastRound().startsWith("left hand, no click, 7800 ms, timing "))
    assertTrue(lastRound(), lastRound().contains("crossing notes reached 80% slower than the rest and struck as hard as the run's mean"))
    assertTrue(lastRound(), lastRound().endsWith("short of the mark: timing"))
    val rows = history.subList(before, history.size).toList()
    assertEquals(15, rows.size)
    assertTrue(rows.all { it.mode() == StatsStore.SCALE && !it.rightHand && it.clef == "bass" })
    assertEquals(48, rows[0].targetMidi)
    assertEquals(900, rows[5].ms)

    start(activity)
    play(activity, right = false, strength = { if (it == 5 || it == 10) 100 else 70 })
    assertTrue(shown(activity), shown(activity).contains("the crossings in time and 35% louder"))
    assertTrue(shown(activity), shown(activity).endsWith("Play the note after each crossing no harder or softer than the rest: the mark is within 15%."))
    assertTrue(lastRound(), lastRound().contains("struck 35% harder than the run's mean") && lastRound().endsWith("short of the mark: crossing"))

    start(activity)
    play(activity, right = false, held = 300L)
    assertTrue(shown(activity), shown(activity).contains("200 ms between keys"))
    assertTrue(shown(activity), shown(activity).endsWith("Hold each key until the next goes down: the mark is 40 ms or less between keys."))
    assertTrue(lastRound(), lastRound().contains("median gap 200 ms") && lastRound().endsWith("short of the mark: detached"))
    assertEquals(0, drill.streak)
  }

  @Test
  fun aClickCanBeHadAtSixtyToEightyAndTheScaleGivesWayToTheDrills() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    activity.findViewById<View>(R.id.btnScale).performClick()
    val drill = getField<ScaleDrill>(activity, "scale")
    val tempo = activity.findViewById<TextView>(R.id.tvScaleTempo)
    activity.findViewById<View>(R.id.scaleFaster).performClick()
    assertEquals("60 bpm", tempo.text.toString())
    repeat(9) { activity.findViewById<View>(R.id.scaleFaster).performClick() }
    assertEquals("80 bpm", tempo.text.toString())
    start(activity)
    val log = DiagLog.shared().text().substringAfterLast("scale: started")
    assertTrue(log, log.startsWith(", C major one octave, right hand, click at 80 bpm, fingers not checked"))
    activity.findViewById<View>(R.id.scaleSlower).performClick()
    assertEquals("the choices are held while a run is on", 80, drill.bpm)
    clock.idleFor(Duration.ofSeconds(3))
    assertTrue(drill.running)
    // The on-screen keys play it too, though they give no strength.
    activity.findViewById<View>(R.id.btnScale).performClick()
    assertFalse(drill.running)
    assertEquals(View.GONE, activity.findViewById<View>(R.id.scaleContent).visibility)
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.promptContent).visibility)
    activity.findViewById<View>(R.id.btnScale).performClick()
    repeat(6) { activity.findViewById<View>(R.id.scaleSlower).performClick() }
    assertEquals("No click", tempo.text.toString())
    activity.findViewById<View>(R.id.btnRhythm).performClick()
    assertEquals(View.GONE, activity.findViewById<View>(R.id.scaleContent).visibility)
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.rhythmContent).visibility)
  }
}
