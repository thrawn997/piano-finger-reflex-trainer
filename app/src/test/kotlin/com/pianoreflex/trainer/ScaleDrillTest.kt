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
    assertEquals(Scale.Pattern.RIGHT, drill.pattern)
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
    assertEquals(NotationMarkers.Glyph.CHECK, view.glyphOf(0))
    assertEquals(NotationMarkers.Glyph.CHECK, view.glyphOf(14))
    assertTrue("TalkBack summary reports completed scale: ${view.contentDescription}",
      view.contentDescription.toString().contains("15 of 15 steps right"))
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
    assertTrue(shown(activity), shown(activity).endsWith("3 clean runs in a row: that meets the mark for this hand.\nStep done — next: Letters only"))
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
    assertEquals(NotationMarkers.Glyph.CHECK, view.glyphOf(2))
    assertEquals(NotationMarkers.Glyph.CROSS, view.glyphOf(3))
    assertEquals(NotationMarkers.Glyph.NONE, view.glyphOf(4))
    assertTrue("TalkBack summary reports wrong key step: ${view.contentDescription}",
      view.contentDescription.toString().contains("3 of 15 steps right, wrong key at step 4"))
    picture(view, "right-wrong-key")
    assertEquals("Step 4 is F with finger 1: G4 was played. Start again.", shown(activity))
    assertEquals("right hand, no click, ended at step 4 of 15: F4 with finger 1 was wanted, G4 was played. Not a clean run", lastRound())
    assertEquals("an unfinished run is not kept", before, history.size)
    assertEquals("Start the scale", activity.findViewById<TextView>(R.id.btnScaleStart).text.toString())
  }

  @Test
  fun shownAtTheKeysItsFirstKeyIsTheFirstBeatAndTheNextRunNeedNotWaitForTheEndOfTheLast() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    // In small steps, for the app's own pictures to be drawn on the way: until they are, they hold up everything else.
    fun pass(ms: Long) = repeat((ms / 10).toInt()) { clock.idleFor(Duration.ofMillis(10)) }
    pass(1000)
    val start = SystemClock.elapsedRealtime()
    val clicks = ArrayList<Long>()
    val told = ArrayList<String>()
    val drill = ScaleDrill(ScaleView(activity), object : ScaleDrill.Host {
      override fun scaleClick() { clicks += SystemClock.elapsedRealtime() - start }
      override fun scaleFinger(press: Scale.Press, right: Boolean, finger: Int) = Unit
      override fun scaleFingersChecked() = true
      override fun scaleDone(run: Scale.Run, streak: Int) { told += "done in ${run.durationMs} ms, $streak in a row" }
      override fun scaleTogetherDone(run: Scale.Together, streak: Int) = Unit
      override fun scaleWrongKey(step: Int, played: Int) { told += "wrong at $step" }
    })
    drill.watcher = object : ScaleDrill.Watcher {
      override fun played(step: Int, press: Scale.Press) { told += "$step" }
      override fun slipped(step: Int, press: Scale.Press) { told += "slip at $step on ${press.midi}" }
      override fun over(run: Scale.Run, streak: Int) { told += "over" }
    }
    fun key(midi: Int, after: Long): Boolean {
      pass(after)
      return drill.noteOn(midi, 70, SystemClock.elapsedRealtime())
    }
    drill.set(Scale.Pattern.RIGHT, 60)
    drill.begin()
    assertTrue(key(60, 0))
    pass(990)
    assertEquals("the first key was the first beat", emptyList<Long>(), clicks)
    pass(40)
    assertEquals(1000.0, clicks.single().toDouble(), 20.0)

    // The first key once more only begins it anew, and is no wrong key.
    assertTrue(key(60, 100))
    assertEquals(1, drill.position)
    for (step in 1 until Scale.NOTES) assertTrue(key(Scale.keys(true)[step], 1000))
    assertEquals(listOf("0", "0") + (1..14).map { "$it" }, told)
    told.clear()

    // Its last key is waited for, to be looked at, and bounces. But then the first one begins the next run, and does not belong to this one.
    assertTrue(key(60, 100))
    assertTrue(drill.running && told.isEmpty())
    assertFalse(key(60, ScaleDrill.RELEASE_WAIT_MS))
    assertEquals(listOf("done in 14000 ms, 1 in a row", "over"), told)
    told.clear()
    pass(3000)
    assertTrue("and it is over only once", told.isEmpty() && !drill.running)

    drill.begin()
    key(60, 0)
    key(64, 500)
    assertEquals(listOf("0", "wrong at 1", "slip at 1 on 64"), told)
    assertFalse(drill.running)
  }

  @Test
  fun theLeftHandIsMeasuredForAHesitantThumpedCrossingAndDetachedKeys() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    activity.findViewById<View>(R.id.btnScale).performClick()
    activity.findViewById<View>(R.id.scaleLeft).performClick()
    val drill = getField<ScaleDrill>(activity, "scale")
    assertEquals(Scale.Pattern.LEFT, drill.pattern)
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

  /** Plays a run with the hands together: [interval] ms a step, the right hand [gap] ms after the left. */
  private fun playTogether(activity: MainActivity, pattern: Scale.Pattern, interval: Long = 1000L, gap: Long = 30L) {
    val midi = keys(activity)
    val left = Scale.leftKeys(pattern)
    val right = Scale.rightKeys()
    var at = SystemClock.elapsedRealtime() + 1000
    for (i in left.indices) {
      if (i > 0) at += interval
      val first = if (gap >= 0) left[i] else right[i]
      val second = if (gap >= 0) right[i] else left[i]
      midi.onNoteOn(first, 70, "test", at)
      if (second != first) midi.onNoteOn(second, 72, "test", at + Math.abs(gap))
      midi.onNoteOff(first, "test", at + 700)
      if (second != first) midi.onNoteOff(second, "test", at + 700)
    }
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ScaleDrill.RELEASE_WAIT_MS + 50))
  }

  @Test
  fun outwardTheHandsShareMiddleCAndTwoCloseRunsMeetTheMark() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    activity.findViewById<View>(R.id.btnScale).performClick()
    activity.findViewById<View>(R.id.scaleOutward).performClick()
    val drill = getField<ScaleDrill>(activity, "scale")
    assertEquals(Scale.Pattern.OUTWARD, drill.pattern)
    val view = activity.findViewById<ScaleView>(R.id.scaleView)
    assertTrue(view.contentDescription.toString(), view.contentDescription.toString().contains("Hands together, moving apart"))
    val idle = picture(view, "outward-idle")
    val history = getField<MutableList<Rep>>(activity, "history")
    val before = history.size

    start(activity)
    assertTrue("the first step is lit", differing(idle, picture(view, "outward-first")) > 20)
    // One press of middle C is both thumbs, then each step waits for its second hand.
    val midi = keys(activity)
    midi.onNoteOn(60, 70, "test", SystemClock.elapsedRealtime())
    assertEquals(1, drill.position)
    midi.onNoteOn(59, 70, "test", SystemClock.elapsedRealtime() + 900)
    assertEquals("the left hand alone does not finish the step", 1, drill.position)
    midi.onNoteOn(62, 70, "test", SystemClock.elapsedRealtime() + 930)
    assertEquals(2, drill.position)
    picture(view, "outward-two-played")
    activity.findViewById<View>(R.id.btnScaleStart).performClick()
    assertFalse(drill.running)

    start(activity)
    playTogether(activity, Scale.Pattern.OUTWARD)
    assertFalse(drill.running)
    // The shared middle C at each end has no second hand to wait for, so the first and last steps are 30 ms off the rest.
    val log = DiagLog.shared().text()
    assertTrue(log.substringAfterLast("scale: right hand after the left"), log.contains("scale: right hand after the left at each step, ms: - 30 30 30 30 30 30 30 30 30 30 30 30 30 -"))
    assertEquals(
      "hands together outward, no click, 14000 ms, 60 steps a minute, timing 99% even, median gap between the hands 30 ms, left hand first, " +
        "fingers not seen, meets the mark, 1 in a row",
      lastRound())
    assertEquals("30 ms between the hands, left first · timing 99% even · 60 steps a minute\n1 of 2 clean runs in a row.", shown(activity))

    val rows = history.subList(before, history.size).toList()
    assertEquals("two rows a step, and one for each shared middle C", 28, rows.size)
    assertTrue(rows.all { it.mode() == StatsStore.SCALE_OUT && it.correct })
    assertEquals(-1, rows[0].gapMs)
    assertEquals(60, rows[0].targetMidi)
    assertFalse(rows[1].rightHand)
    assertEquals(59, rows[1].targetMidi)
    assertEquals("bass", rows[1].clef)
    assertEquals(2, rows[1].finger)
    assertTrue(rows[2].rightHand)
    assertEquals(62, rows[2].targetMidi)
    assertEquals(30, rows[2].gapMs)
    assertEquals("from the shared C to the second hand of the next step", 1030, rows[2].ms)
    val back = StatsStore.parseLine(StatsStore.toLine(rows[2], java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)))!!
    assertEquals(30, back.gapMs)

    start(activity)
    playTogether(activity, Scale.Pattern.OUTWARD, gap = -45L)
    assertTrue(lastRound(), lastRound().contains("median gap between the hands 45 ms, right hand first") && lastRound().endsWith("meets the mark, 2 in a row"))
    assertTrue(shown(activity), shown(activity).startsWith("45 ms between the hands, right first"))
    assertTrue(shown(activity), shown(activity).endsWith("2 clean runs in a row: that meets the mark for this hand."))
  }

  @Test
  fun inParallelHandsTooFarApartATooSlowRunAndAWrongKeyAreEachSaid() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    activity.findViewById<View>(R.id.btnScale).performClick()
    activity.findViewById<View>(R.id.scaleParallel).performClick()
    val drill = getField<ScaleDrill>(activity, "scale")
    val view = activity.findViewById<ScaleView>(R.id.scaleView)
    picture(view, "parallel-idle")
    val tempo = activity.findViewById<TextView>(R.id.tvScaleTempo)
    activity.findViewById<View>(R.id.scaleFaster).performClick()
    assertEquals("50 bpm", tempo.text.toString())
    activity.findViewById<View>(R.id.scaleFaster).performClick()
    assertEquals("55 bpm", tempo.text.toString())
    repeat(2) { activity.findViewById<View>(R.id.scaleSlower).performClick() }
    assertEquals("No click", tempo.text.toString())

    start(activity)
    playTogether(activity, Scale.Pattern.PARALLEL, gap = 90L)
    assertTrue(lastRound(), lastRound().startsWith("hands together in parallel, no click, 14000 ms, 60 steps a minute"))
    assertTrue(lastRound(), lastRound().contains("median gap between the hands 90 ms, left hand first") && lastRound().endsWith("short of the mark: apart"))
    assertTrue(shown(activity), shown(activity).endsWith("Land the two hands together: the mark is 60 ms or less between them."))
    assertEquals(0, drill.streak)

    start(activity)
    playTogether(activity, Scale.Pattern.PARALLEL, interval = 1500L)
    assertTrue(lastRound(), lastRound().contains("40 steps a minute") && lastRound().endsWith("short of the mark: slow"))
    assertTrue(shown(activity), shown(activity).endsWith("Clean. The mark is at 50 steps a minute or quicker."))

    start(activity)
    val midi = keys(activity)
    val at = SystemClock.elapsedRealtime()
    midi.onNoteOn(48, 70, "test", at)
    midi.onNoteOn(60, 70, "test", at + 20)
    midi.onNoteOn(50, 70, "test", at + 1000)
    // The right hand skipped D and went to E.
    midi.onNoteOn(64, 70, "test", at + 1020)
    assertFalse(drill.running)
    assertEquals(ScaleView.OFF, view.markOf(1))
    assertEquals("Step 2 is D3 in the left hand and D4 in the right: E4 was played. Start again.", shown(activity))
    assertEquals("hands together in parallel, no click, ended at step 2 of 15: D3 with D4 was wanted, E4 was played. Not a clean run", lastRound())

    // On the screen there is one octave: a key stands for both hands.
    start(activity)
    for (step in listOf(0, 1, 2, 3, 4, 5, 6, 7, 6, 5, 4, 3, 2, 1, 0)) {
      val t = SystemClock.elapsedRealtime()
      drill.screenKey(step, true, t)
      drill.screenKey(step, false, t + 100)
      clock.idleFor(Duration.ofMillis(1000))
    }
    assertFalse(drill.running)
    assertTrue(lastRound(), lastRound().contains("median gap between the hands 0 ms, neither hand first") && lastRound().endsWith("meets the mark, 1 in a row"))
  }

  @Test
  fun aRunCanBeAskedToGetLouderGoingUpOrSofter() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    activity.findViewById<View>(R.id.btnScale).performClick()
    val drill = getField<ScaleDrill>(activity, "scale")
    val shape = activity.findViewById<TextView>(R.id.scaleShape)
    assertEquals("Even", shape.text.toString())
    shape.performClick()
    assertEquals("Louder up", shape.text.toString())
    assertEquals(Scale.Shape.SWELL, drill.shape)
    assertTrue(shown(activity), shown(activity).startsWith("Start softly, get louder"))
    val history = getField<MutableList<Rep>>(activity, "history")
    val before = history.size
    val swell: (Int) -> Int = { 50 + 4 * (if (it < 8) it else 14 - it) }

    start(activity)
    play(activity, right = true, strength = swell)
    val log = DiagLog.shared().text()
    assertTrue(log.contains("scale: struck at each step: 50 54 58 62 66 70 74 78 74 70 66 62 58 54 50"))
    assertEquals(
      "right hand, louder going up, no click, 7000 ms, timing 100% even, going up strength rose by 28, coming back fell by 28, fingers not seen, meets the mark",
      lastRound())
    assertEquals(
      "Going up, strength rose by 28 · coming back, fell by 28 · timing 100% even\nThat meets the mark: 20 or more each way with timing still 80% even.",
      shown(activity))
    assertEquals("the keys are kept as for any finished run", 15, history.size - before)
    assertTrue("under their own word, so the path does not judge them as even runs", history.subList(before, history.size).all { it.mode() == StatsStore.SCALE_SHAPED })
    assertEquals(78, history[before + 7].velocity)

    start(activity)
    play(activity, right = true)
    assertTrue(lastRound(), lastRound().contains("going up strength stayed level (0), coming back stayed level (0)") && lastRound().endsWith("short of the mark: shape"))
    assertTrue(shown(activity), shown(activity).startsWith("Going up, strength stayed level · coming back, stayed level"))
    assertTrue(shown(activity), shown(activity).endsWith("The mark is a rise of 20 or more going up and a fall of 20 or more coming back."))

    start(activity)
    play(activity, right = true, strength = swell, interval = { if (it % 4 == 0) 950L else 500L })
    assertTrue(lastRound(), lastRound().contains("rose by 28") && lastRound().endsWith("short of the mark: timing"))
    assertTrue(shown(activity), shown(activity).endsWith("The loud and soft are there. Keep the timing 80% even while you shape it."))

    // The other way round, and the on-screen keys, which give no strength.
    shape.performClick()
    assertEquals("Softer up", shape.text.toString())
    start(activity)
    play(activity, right = true, strength = swell)
    assertTrue(lastRound(), lastRound().startsWith("right hand, softer going up,") && lastRound().endsWith("short of the mark: shape"))
    assertTrue(shown(activity), shown(activity).endsWith("The mark is a fall of 20 or more going up and a rise of 20 or more coming back."))
    start(activity)
    for (step in listOf(0, 1, 2, 3, 4, 5, 6, 7, 6, 5, 4, 3, 2, 1, 0)) {
      val t = SystemClock.elapsedRealtime()
      drill.screenKey(step, true, t)
      drill.screenKey(step, false, t + 100)
      clock.idleFor(Duration.ofMillis(500))
    }
    assertTrue(lastRound(), lastRound().contains("strike strength not given so loud and soft not measured"))
    assertEquals("The keys gave no strike strength, so loud and soft could not be measured. This round needs a MIDI keyboard.", shown(activity))

    // With the hands together the choice is put away and the run is judged as before.
    activity.findViewById<View>(R.id.scaleParallel).performClick()
    assertEquals(View.GONE, shape.visibility)
    assertEquals(Scale.Shape.EVEN, drill.shape)
    activity.findViewById<View>(R.id.scaleLeft).performClick()
    assertEquals(View.VISIBLE, shape.visibility)
    assertEquals("Even", shape.text.toString())
  }

  @Test
  fun unevenStrikingKeepsARunFromTheMark() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    activity.findViewById<View>(R.id.btnScale).performClick()
    start(activity)
    // Loud and soft by turns, with the crossing notes at the run's mean.
    play(activity, right = true, strength = { if (it == 3 || it == 12) 70 else if (it % 2 == 0) 95 else 45 })
    assertTrue(lastRound(), lastRound().endsWith("short of the mark: striking"))
    assertTrue(shown(activity), shown(activity).endsWith("Strike the keys more alike: the mark is 80% even striking."))
  }
}
