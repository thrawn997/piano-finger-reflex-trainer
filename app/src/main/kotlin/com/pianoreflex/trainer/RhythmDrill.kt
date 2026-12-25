package com.pianoreflex.trainer

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.Random
import kotlin.math.abs

/**
 * Runs the Rhythm drill: a bar of count-in, a click on every beat of a four-bar phrase, and every key
 * press set against the beat it answers. All times are on the [SystemClock.elapsedRealtime] clock.
 */
class RhythmDrill(private val view: RhythmView, private val host: Host, private val rnd: Random = Random()) {
  interface Host {
    /** A beat is due: sound the click. */
    fun rhythmClick(accent: Boolean)
    /** The phrase has been played through. [start] is when its first beat fell and [end] when it was judged. */
    fun rhythmDone(result: Rhythm.Result, start: Long, end: Long)
    /** Calibrated audio/MIDI lag in ms (positive shifts presses earlier against the beat). */
    fun timingOffsetMs(): Int = 0
  }

  /** Whoever else shows the phrase while it is played, besides the card it has in the app's own window. */
  internal interface Watcher {
    /** A key was played for the note [index], so many ms after its beat, or with -1 where nothing is written. */
    fun played(index: Int, press: Rhythm.Press, offsetMs: Int)
    /** It has been played through, and [Host.rhythmDone] has been told. */
    fun over(result: Rhythm.Result)
  }
  internal var watcher: Watcher? = null

  var metre = 4
    private set
  var bpm = Rhythm.DEFAULT_BPM
    private set
  var running = false
    private set
  var phrase: Rhythm.Phrase = Rhythm.phrase(metre, rnd)
    private set
  /** When the first beat of the phrase falls. */
  var start = 0L
    private set

  private val handler = Handler(Looper.getMainLooper())
  private val token = Any()
  private val presses = ArrayList<Rhythm.Press>()
  private val down = HashMap<Int, Rhythm.Press>()
  private var played = false
  private var activeOffsetMs = 0

  init { view.show(phrase) }

  /** Sets the metre and tempo for the next phrase. Ignored while one is being played. */
  fun set(metre: Int, bpm: Int) {
    if (running) return
    val m = if (metre == 3) 3 else 4
    this.bpm = Rhythm.tempo(bpm)
    if (m != this.metre) { this.metre = m; fresh() }
  }

  private fun fresh() {
    phrase = Rhythm.phrase(metre, rnd)
    played = false
    view.show(phrase)
  }

  /** Has the next phrase written, to be read through before it begins. */
  fun next() {
    if (running) return
    if (played) fresh() else view.show(phrase)
  }

  fun begin() {
    if (running) return
    next()
    played = true
    running = true
    activeOffsetMs = TimingCalibration.clamp(host.timingOffsetMs())
    presses.clear()
    down.clear()
    val now = SystemClock.elapsedRealtime()
    start = now + LEAD_MS + (metre * Rhythm.beatMs(bpm)).toLong()
    val up = SystemClock.uptimeMillis()
    for (b in -metre..phrase.beats) {
      handler.postAtTime({ tick(b) }, token, up + (Rhythm.beatAt(start, bpm, b) - now))
    }
  }

  /** Stops without judging. */
  fun cancel() {
    handler.removeCallbacksAndMessages(token)
    if (!running) return
    running = false
    view.show(phrase)
  }

  private fun tick(beat: Int) {
    if (!running) return
    if (beat >= phrase.beats) { finish(); return }
    host.rhythmClick(Math.floorMod(beat, metre) == 0)
    view.beat(beat, if (beat < 0) view.context.getString(R.string.rhythm_count_in, beat + metre + 1) else "")
  }

  private fun finish() {
    running = false
    val end = SystemClock.elapsedRealtime()
    val result = Rhythm.judge(phrase, bpm, start, presses, end, activeOffsetMs)
    view.beat(RhythmView.NO_BEAT, "")
    var inTime = 0
    var offTime = 0
    var early = 0
    var late = 0
    var missed = 0
    for ((i, j) in result.judged.withIndex()) {
      when {
        j.press == null -> {
          missed++
          view.mark(i, RhythmView.UNPLAYED)
        }
        j.near -> {
          inTime++
          view.mark(i, RhythmView.IN_TIME)
        }
        else -> {
          offTime++
          val dir = if (j.offsetMs < 0) RhythmView.TIMING_EARLY else RhythmView.TIMING_LATE
          if (dir == RhythmView.TIMING_EARLY) early++ else late++
          view.mark(i, RhythmView.OFF_TIME, dir)
        }
      }
    }
    view.setResultSummary(buildSummary(result.notes, inTime, offTime, early, late, missed))
    host.rhythmDone(result, start, end)
    watcher?.over(result)
  }

  private fun buildSummary(total: Int, inTime: Int, offTime: Int, early: Int, late: Int, missed: Int): String {
    val ctx = view.context
    val parts = ArrayList<String>(3)
    parts += ctx.getString(R.string.rhythm_a11y_in_time, inTime, total)
    if (offTime > 0) {
      val dirs = ArrayList<String>(2)
      if (early > 0) dirs += ctx.getString(R.string.rhythm_a11y_early, early)
      if (late > 0) dirs += ctx.getString(R.string.rhythm_a11y_late, late)
      val offLabel = ctx.getString(R.string.rhythm_a11y_off_time, offTime)
      parts += if (dirs.isEmpty()) offLabel else "$offLabel (${dirs.joinToString(", ")})"
    }
    if (missed > 0) parts += ctx.getString(R.string.rhythm_a11y_missed, missed)
    return parts.joinToString(", ")
  }

  /** @return true when the press was the drill's, so nothing else should answer it. */
  fun noteOn(midi: Int, velocity: Int, at: Long): Boolean {
    if (!running) return false
    val press = Rhythm.Press(at, midi, velocity)
    presses += press
    down[midi] = press
    val i = Rhythm.nearest(phrase, bpm, start, at, activeOffsetMs)
    val offset = if (i < 0) 0L else at - activeOffsetMs - Rhythm.beatAt(start, bpm, phrase.notes[i].beat)
    if (i >= 0 && view.markOf(i) == RhythmView.UNPLAYED) {
      if (abs(offset) <= Rhythm.NEAR_MS) {
        view.mark(i, RhythmView.IN_TIME)
      } else {
        view.mark(i, RhythmView.OFF_TIME, if (offset < 0) RhythmView.TIMING_EARLY else RhythmView.TIMING_LATE)
      }
    }
    watcher?.played(i, press, offset.toInt())
    return true
  }

  fun noteOff(midi: Int, at: Long): Boolean {
    if (!running) return false
    down.remove(midi)?.off = at
    return true
  }

  companion object {
    /** A breath between the tap on Start and the first click of the count-in. */
    const val LEAD_MS = 400L
  }
}
