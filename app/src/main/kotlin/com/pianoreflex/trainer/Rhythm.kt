package com.pianoreflex.trainer

import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The Rhythm drill's written phrase and how a playing of it is judged. Any key answers: only when it
 * went down, against the click, and how long it stayed down are looked at.
 */
object Rhythm {
  const val BARS = 4
  /** A press this near its beat, in ms, is in time. */
  const val NEAR_MS = 120
  /** A two-beat note held at least this many beats was given its length. */
  const val HELD_BEATS = 1.5f
  const val MIN_BPM = 60
  const val MAX_BPM = 84
  const val STEP_BPM = 4
  const val DEFAULT_BPM = 72
  /** The mark: this share of the phrase in time, at a tempo within these bounds. */
  const val MARK_SHARE = 90
  const val MARK_LOW_BPM = 72
  const val MARK_HIGH_BPM = 80
  /** As in Songs: a typical offset is only spoken of from this many notes, and only when this far out. */
  const val BIAS_NOTES = 6
  const val BIAS_MS = 70

  /** A written note: the beat it starts on, counted from 0 through the whole phrase, and its length in beats. */
  data class Note(val beat: Int, val beats: Int)

  class Phrase(val metre: Int, val notes: List<Note>) {
    val beats: Int get() = metre * BARS
  }

  fun tempo(bpm: Int): Int = bpm.coerceIn(MIN_BPM, MAX_BPM)

  fun beatMs(bpm: Int): Double = 60000.0 / bpm

  /** The phrase and the lesson show the same percentage for the same notes. */
  @JvmStatic fun share(n: Int, of: Int) = if (of <= 0) 0 else (n * 100f / of).roundToInt()

  /** When a beat of the phrase falls, given when its first beat does. Beats before the first are the count-in. */
  fun beatAt(start: Long, bpm: Int, beat: Int): Long = start + (beat * beatMs(bpm)).roundToLong()

  /**
   * Four bars of one-beat and two-beat notes with no rests. A two-beat note never crosses a bar line,
   * and every phrase has between two and four of them, so both lengths are always practised.
   */
  fun phrase(metre: Int, rnd: Random): Phrase {
    require(metre == 3 || metre == 4) { "metre $metre" }
    while (true) {
      val notes = ArrayList<Note>()
      for (bar in 0 until BARS) {
        var at = 0
        while (at < metre) {
          val long = metre - at >= 2 && rnd.nextInt(10) < 3
          notes += Note(bar * metre + at, if (long) 2 else 1)
          at += if (long) 2 else 1
        }
      }
      if (notes.count { it.beats == 2 } in 2..4) return Phrase(metre, notes)
    }
  }

  class Press(val on: Long, val midi: Int, val velocity: Int) {
    /** When the key came up, or -1 while it is still down. */
    var off: Long = -1L
  }

  /** A written note and the press that answered it, if one did. */
  class Judged(val note: Note, val press: Press?, val offsetMs: Int, val heldBeats: Float) {
    val near: Boolean get() = press != null && abs(offsetMs) <= NEAR_MS
    val heldEnough: Boolean get() = press != null && heldBeats >= HELD_BEATS
  }

  class Result(val metre: Int, val bpm: Int, val judged: List<Judged>, val extras: List<Press>) {
    val notes: Int get() = judged.size
    val played: Int get() = judged.count { it.press != null }
    val near: Int get() = judged.count { it.near }
    /** In time, as a share of everything written and everything pressed: a note left out and a press where nothing is written both count against. */
    val nearShare: Int get() = share(near, notes + extras.size)
    val longNotes: Int get() = judged.count { it.note.beats == 2 }
    val longHeld: Int get() = judged.count { it.note.beats == 2 && it.heldEnough }
    val heldShare: Int get() = share(longHeld, longNotes)
    val mark: Boolean get() = nearShare >= MARK_SHARE && bpm in MARK_LOW_BPM..MARK_HIGH_BPM

    /** The typical offset from the beat (early is negative), or null with too few notes to say. */
    val bias: Int? get() {
      val offsets = judged.filter { it.press != null }.map { it.offsetMs }.sorted()
      return if (offsets.size < BIAS_NOTES) null else offsets[offsets.size / 2]
    }

    /** Half the notes fell within this many ms of the typical offset. */
    val spread: Int get() {
      val b = bias ?: return 0
      val off = judged.filter { it.press != null }.map { abs(it.offsetMs - b) }.sorted()
      return off[off.size / 2]
    }

    /** In time once the typical offset is taken off: what the timing would be without a constant lag in the sound or the keyboard. */
    val nearShareAboutTypical: Int get() {
      val b = bias ?: return nearShare
      return share(judged.count { it.press != null && abs(it.offsetMs - b) <= NEAR_MS }, notes + extras.size)
    }

    /**
     * Only a played note has a history row. Keep each omission and extra press with the nearest
     * played note so it leaves the lesson's rolling window along with that part of the phrase.
     * A phrase with no matched presses leaves no history.
     */
    fun penaltiesByNote(): IntArray {
      val penalties = IntArray(notes)
      val hits = judged.indices.filter { judged[it].press != null }
      if (hits.isEmpty()) return penalties
      for (j in judged) {
        if (j.press == null) penalties[hits.minBy { abs(judged[it].note.beat - j.note.beat) }]++
      }
      for (extra in extras) {
        penalties[hits.minBy { abs(judged[it].press!!.on - extra.on) }]++
      }
      return penalties
    }
  }

  /** The note a press at this time answers, or -1 when it is more than half a beat from every note's start. */
  fun nearest(phrase: Phrase, bpm: Int, start: Long, on: Long, offsetMs: Int = 0): Int {
    val adjusted = on - offsetMs
    var best = -1
    var bestGap = beatMs(bpm) / 2
    for ((i, n) in phrase.notes.withIndex()) {
      val gap = abs(adjusted - beatAt(start, bpm, n.beat)).toDouble()
      if (gap <= bestGap) { best = i; bestGap = gap }
    }
    return best
  }

  /**
   * Sets each press against the note it answers. Of two presses for one note the nearer stands and the
   * other is an extra. A key still down at the end is held until then. [offsetMs] shifts press arrival
   * times earlier (positive when audio or Bluetooth lags) without changing held note lengths.
   */
  fun judge(phrase: Phrase, bpm: Int, start: Long, presses: List<Press>, end: Long, offsetMs: Int = 0): Result {
    val beat = beatMs(bpm)
    val taken = arrayOfNulls<Press>(phrase.notes.size)
    val extras = ArrayList<Press>()
    for (p in presses.sortedBy { it.on }) {
      val adjusted = p.on - offsetMs
      val i = nearest(phrase, bpm, start, p.on, offsetMs)
      if (i < 0) { extras += p; continue }
      val at = beatAt(start, bpm, phrase.notes[i].beat)
      val had = taken[i]
      if (had == null) taken[i] = p
      else if (abs(adjusted - at) < abs(had.on - offsetMs - at)) { extras += had; taken[i] = p }
      else extras += p
    }
    val judged = phrase.notes.mapIndexed { i, n ->
      val p = taken[i]
      if (p == null) Judged(n, null, 0, 0f)
      else {
        val up = if (p.off >= p.on) p.off else maxOf(end, p.on)
        Judged(n, p, (p.on - offsetMs - beatAt(start, bpm, n.beat)).toInt(), ((up - p.on) / beat).toFloat())
      }
    }
    return Result(phrase.metre, bpm, judged, extras)
  }
}
