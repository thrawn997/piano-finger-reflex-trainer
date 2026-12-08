package com.pianoreflex.trainer

import kotlin.math.abs

/** A monophonic arrangement. Position and duration are in eighth notes, independent of tempo. */
internal data class SongNote(val semitone: Int, val eighth: Int, val length: Int)

internal class SongChart(val title: String, val composer: String, val bpm: Int, val openingFinger: Int, bars: String) {
  val notes: List<SongNote>
  val lanes: List<Int>
  val eighths: Int

  init {
    val pitches = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9)
    var position = 0
    notes = bars.trim().split(Regex("\\s+")).filter { it != "|" }.map { token ->
      val pitch = pitches.getValue(token.first())
      val length = if (token.length == 1) 2 else token.substring(1).toInt()
      require(length > 0)
      SongNote(pitch, position, length).also { position += length }
    }
    eighths = position
    lanes = notes.map { it.semitone }.distinct().sorted()
  }

  companion object {
    // Single-line arrangements of the public-domain themes. An unsuffixed note is a quarter.
    val library = listOf(
      SongChart("Ode to Joy", "Beethoven", 96, 3,
        "E E F G | G F E D | C C D E | E3 D1 D4 | E E F G | G F E D | C C D E | D3 C1 C4"),
      SongChart("Ah, vous dirai-je, maman", "Mozart", 104, 1,
        "C C G G | A A G4 | F F E E | D D C4 | G G F F | E E D4 | G G F F | E E D4 | C C G G | A A G4 | F F E E | D D C4")
    )
  }
}

/** All times are on the same elapsed-realtime clock as incoming MIDI, including reconstructed BLE times. */
internal class SongRun(val chart: SongChart, val baseMidi: Int, val bpm: Int, val started: Long) {
  enum class Mark { PERFECT, EARLY, LATE, WRONG, MISSED }
  val firstBeat = started + timeFor(8)
  val approachMs = timeFor(5)
  val end = firstBeat + timeFor(chart.eighths)
  val due = LongArray(chart.notes.size) { firstBeat + timeFor(chart.notes[it].eighth) }
  private val hits = BooleanArray(due.size)
  var matched = 0
    private set
  var perfect = 0
    private set
  var extra = 0
    private set
  private var passed = 0
  val nextExpired get() = passed
  // The input callback can be delivered after a frame has already drawn this note as missed.
  fun hit(i: Int) = hits[i]
  fun timeFor(eighths: Int) = (eighths * 30_000L + bpm / 2) / bpm
  fun countdown(now: Long): Int = if (now >= firstBeat) 0 else
    ((firstBeat - now) * bpm + 59_999).div(60_000).toInt().coerceIn(1, 4)

  fun press(midi: Int, at: Long): Mark? {
    if (at < firstBeat - WINDOW || at > due.last() + WINDOW) return null
    var best = -1
    var nearest = WINDOW + 1
    for (i in due.indices) {
      val offset = at - due[i]
      if (offset < -WINDOW) break
      if (!hits[i] && midi == baseMidi + chart.notes[i].semitone && abs(offset) < nearest) {
        best = i
        nearest = abs(offset)
      }
    }
    if (best < 0) { extra++; return Mark.WRONG }
    hits[best] = true
    matched++
    if (nearest <= PERFECT_MS) { perfect++; return Mark.PERFECT }
    return if (at < due[best]) Mark.EARLY else Mark.LATE
  }

  /** Advance the visual cursor without throwing away timestamped events still in the UI queue. */
  fun expire(now: Long): Boolean {
    var missed = false
    while (passed < due.size && now > due[passed] + WINDOW) {
      if (!hits[passed]) missed = true
      passed++
    }
    return missed
  }

  companion object {
    const val WINDOW = 150L
    const val PERFECT_MS = 65L
  }
}
