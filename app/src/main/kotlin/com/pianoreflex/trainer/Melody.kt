package com.pianoreflex.trainer

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A short written tune for the right hand and how a playing of it is judged. Tunes are kept as text,
 * one to a block:
 *
 * ```
 * title: Stepping up
 * metre: 4
 * notes: C4:1:1 D4:1:2 E4:2:3 | ...
 * ```
 *
 * A note is its key, its length in beats (1 or 2) and the finger to play it with; `|` is a bar line.
 */
class Melody(val title: String, val metre: Int, val notes: List<Note>) {
  /** A written note: its key, the beat it starts on counted from 0, its length in beats, and its finger. */
  data class Note(val midi: Int, val beat: Int, val beats: Int, val finger: Int)

  val beats: Int get() = notes.last().let { it.beat + it.beats }
  val bars: Int get() = beats / metre

  class Press(val on: Long, val midi: Int, val velocity: Int) {
    /** When the key came up, or -1 while it is still down. */
    var off: Long = -1L
    /** The finger the glasses saw, or 0 when they did not see it surely. */
    var finger: Int = 0
  }

  /** A written note and what answered it. */
  class Judged(val note: Note, val press: Press?, val offsetMs: Int, val heldBeats: Float, val wrongFirst: Int) {
    /** The right key with no wrong key before it. */
    val rightKey: Boolean get() = press != null && press.midi == note.midi && wrongFirst == 0
    val inTime: Boolean get() = press != null && abs(offsetMs) <= NEAR_MS
    val heldEnough: Boolean get() = press != null && heldBeats >= HELD_SHARE * note.beats
    val fingerSeen: Boolean get() = press != null && press.finger > 0
    val rightFinger: Boolean get() = fingerSeen && press!!.finger == note.finger
  }

  /** How a playing went. [bpm] is 0 for one that waited for each note, and then nothing is said about time. */
  class Result(val melody: Melody, val bpm: Int, val judged: List<Judged>, val extras: Int) {
    val timed: Boolean get() = bpm > 0
    val notes: Int get() = judged.size
    val rightKeys: Int get() = judged.count { it.rightKey }
    val keyShare: Int get() = share(rightKeys, notes + if (timed) extras else 0)
    val fingersSeen: Int get() = judged.count { it.fingerSeen }
    val rightFingers: Int get() = judged.count { it.rightFinger }
    /** Of the notes whose finger was seen; -1 when none was. */
    val fingerShare: Int get() = if (fingersSeen == 0) -1 else share(rightFingers, fingersSeen)
    val inTime: Int get() = judged.count { it.inTime }
    val timeShare: Int get() = if (timed) share(inTime, notes + extras) else -1
    val longNotes: Int get() = judged.count { it.note.beats == 2 }
    val longHeld: Int get() = judged.count { it.note.beats == 2 && it.heldEnough }
    val heldShare: Int get() = if (timed) share(longHeld, longNotes) else -1

    /** How even the striking was: 100 when every key was struck as hard as the rest, or -1 when strength was not given. */
    val strikeEvenness: Int get() {
      val v = judged.mapNotNull { it.press?.velocity?.takeIf { s -> s > 0 } }
      if (v.size < 3) return -1
      val mean = v.average()
      val dev = sqrt(v.sumOf { (it - mean) * (it - mean) } / v.size)
      return (100 - 100 * dev / mean).roundToInt().coerceIn(0, 100)
    }

    val mark: Boolean get() = timed && bpm in MARK_LOW_BPM..MARK_HIGH_BPM && keyShare >= MARK_KEYS && timeShare >= MARK_TIME &&
      (fingerShare < 0 || fingerShare >= MARK_FINGERS)

    private fun share(n: Int, of: Int) = if (of <= 0) 0 else (n * 100f / of).roundToInt()
  }

  companion object {
    /** A press this near its beat, in ms, is in time. */
    const val NEAR_MS = 150
    /** A two-beat note is held long enough at this share of its length. */
    const val HELD_SHARE = 0.75f
    const val MIN_BPM = 50
    const val MAX_BPM = 84
    const val STEP_BPM = 4
    const val DEFAULT_BPM = 60
    const val MARK_LOW_BPM = 72
    const val MARK_HIGH_BPM = 80
    const val MARK_KEYS = 95
    const val MARK_FINGERS = 90
    const val MARK_TIME = 85
    const val LOW = Staff.TREBLE_LOW
    const val HIGH = Staff.TREBLE_HIGH

    fun tempo(bpm: Int): Int = bpm.coerceIn(MIN_BPM, MAX_BPM)

    /** Reads every tune in [text]. A tune that breaks a rule is an error naming the tune and the rule, so a bad file is found when it is written and not when it is played. */
    @JvmStatic
    fun parse(text: String): List<Melody> {
      val tunes = ArrayList<Melody>()
      var title: String? = null
      var metre = 0
      for (raw in text.lines()) {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) continue
        val colon = line.indexOf(':')
        require(colon > 0) { "not a 'name: value' line: $line" }
        val value = line.substring(colon + 1).trim()
        when (line.substring(0, colon).trim()) {
          "title" -> { title = value; metre = 0 }
          "metre" -> metre = value.toIntOrNull() ?: throw IllegalArgumentException("$title: metre $value")
          "notes" -> {
            val name = requireNotNull(title) { "notes before a title" }
            require(metre == 3 || metre == 4) { "$name: metre must be 3 or 4" }
            tunes += Melody(name, metre, notes(name, metre, value))
            title = null
          }
          else -> throw IllegalArgumentException("unknown line: $line")
        }
      }
      return tunes
    }

    private fun notes(name: String, metre: Int, text: String): List<Note> {
      val notes = ArrayList<Note>()
      val bars = text.split('|').map { it.trim() }
      require(bars.size in 4..8) { "$name: ${bars.size} bars, not four to eight" }
      for ((bar, written) in bars.withIndex()) {
        var at = 0
        for (token in written.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
          val part = token.split(':')
          require(part.size == 3) { "$name: '$token' is not key:beats:finger" }
          val midi = key(part[0]) ?: throw IllegalArgumentException("$name: no such key ${part[0]}")
          require(midi in LOW..HIGH) { "$name: ${part[0]} is off the treble notes read so far" }
          val beats = part[1].toIntOrNull() ?: 0
          require(beats == 1 || beats == 2) { "$name: '$token' is not one or two beats" }
          val finger = part[2].toIntOrNull() ?: 0
          require(finger in 1..5) { "$name: '$token' has no finger from 1 to 5" }
          notes += Note(midi, bar * metre + at, beats, finger)
          at += beats
        }
        require(at == metre) { "$name: bar ${bar + 1} has $at beats, not $metre" }
      }
      return notes
    }

    /** C4 is middle C. White keys only. */
    private fun key(name: String): Int? {
      if (name.length != 2) return null
      val letter = StatsStore.whiteNoteIndex(name.substring(0, 1))
      val octave = name[1].digitToIntOrNull() ?: return null
      if (letter < 0) return null
      return 12 * (octave + 1) + StatsStore.noteSemitone(StatsStore.WHITE_NOTES[letter])
    }

    /** The note a press at this time answers, or -1 when it is more than half a beat from every note's start. */
    fun nearest(melody: Melody, bpm: Int, start: Long, on: Long, offsetMs: Int = 0): Int {
      val adjusted = on - offsetMs
      var best = -1
      var bestGap = Rhythm.beatMs(bpm) / 2
      for ((i, n) in melody.notes.withIndex()) {
        val gap = abs(adjusted - Rhythm.beatAt(start, bpm, n.beat)).toDouble()
        if (gap <= bestGap) { best = i; bestGap = gap }
      }
      return best
    }

    /**
     * A playing with the beat: each press is set against the note whose start it is nearest. Of two
     * presses for one note the right key stands over a wrong one, and then the nearer in time.
     * [offsetMs] shifts press arrival times earlier without changing held note lengths.
     */
    fun judgeTimed(melody: Melody, bpm: Int, start: Long, presses: List<Press>, end: Long, offsetMs: Int = 0): Result {
      val beat = Rhythm.beatMs(bpm)
      val taken = arrayOfNulls<Press>(melody.notes.size)
      var extras = 0
      for (p in presses.sortedBy { it.on }) {
        val adjusted = p.on - offsetMs
        val i = nearest(melody, bpm, start, p.on, offsetMs)
        if (i < 0) { extras++; continue }
        val note = melody.notes[i]
        val at = Rhythm.beatAt(start, bpm, note.beat)
        val had = taken[i]
        if (had == null) { taken[i] = p; continue }
        extras++
        val better = if ((p.midi == note.midi) != (had.midi == note.midi)) p.midi == note.midi
          else abs(adjusted - at) < abs(had.on - offsetMs - at)
        if (better) taken[i] = p
      }
      val judged = melody.notes.mapIndexed { i, n ->
        val p = taken[i]
        if (p == null) Judged(n, null, 0, 0f, 0)
        else {
          val up = if (p.off >= p.on) p.off else maxOf(end, p.on)
          Judged(n, p, (p.on - offsetMs - Rhythm.beatAt(start, bpm, n.beat)).toInt(), ((up - p.on) / beat).toFloat(), if (p.midi == n.midi) 0 else 1)
        }
      }
      return Result(melody, bpm, judged, extras)
    }

    /** A playing that waited: [right] holds the press that answered each note and [wrong] how many wrong keys came before it. */
    fun judgeStepped(melody: Melody, right: List<Press>, wrong: IntArray): Result =
      Result(melody, 0, melody.notes.mapIndexed { i, n -> Judged(n, right.getOrNull(i), 0, 0f, wrong.getOrElse(i) { 0 }) }, 0)
  }
}
