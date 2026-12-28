package com.pianoreflex.trainer

internal enum class StudyLevel(val label: String, val percent: Int) {
  BEGINNER("Beginner", 70), INTERMEDIATE("Intermediate", 85), ADVANCED("Advanced", 100)
}

/**
 * One teaching excerpt with two independent staves. Each staff has two octaves of its own.
 * Keeping one source for all three levels lets a player learn the same phrases in stages.
 */
internal class Study(
  val id: String, val title: String, val composer: String, val bpm: Int, val meter: SongMeter,
  private val melody: String, private val bass: String, val source: String,
  val subdivision: Int = 1, val pickup: Int = 0,
) {
  private val right by lazy { staff(melody, NoteHand.RIGHT) }
  private val left by lazy { staff(bass, NoteHand.LEFT) }
  private fun staff(bars: String, hand: NoteHand) =
    SongChart.parseVoice("$title ($hand)", bpm, bars, meter, pickup, hand, 0, 23, subdivision)

  fun score(level: StudyLevel): Pair<List<SongNote>, Int> {
    val (treble, length) = right
    val (bottom, end) = left
    require(length == end && treble.isNotEmpty() && bottom.isNotEmpty()) { "$title: check both staves" }
    val bar = meter.eighths * subdivision
    // Simpler levels use the highest note of each chord. Only the first attack of a fast
    // subdivision is needed for the first pass, without moving a pickup or filling rests.
    val tune = treble.groupBy { it.eighth }.values.map { it.last() }
    val notes = when (level) {
      StudyLevel.BEGINNER -> tune.distinctBy { Math.floorDiv(it.eighth - pickup, subdivision) }
        .map { it.copy(hand = NoteHand.NONE) }
      StudyLevel.INTERMEDIATE -> {
        val bassLine = bottom.distinctBy { Math.floorDiv(it.eighth - pickup, bar) }.map {
          val remaining = bar - (it.eighth - pickup).mod(bar)
          it.copy(semitone = it.semitone.mod(12), length = minOf(remaining, length - it.eighth))
        }
        bassLine + tune.map { it.copy(semitone = it.semitone + 12) }
      }
      StudyLevel.ADVANCED -> bottom + treble.map { it.copy(semitone = it.semitone + 24) }
    }
    return notes.sortedWith(compareBy({ it.eighth }, { it.semitone })) to length
  }
}

internal val studies by lazy { firstStudies + classicStudies + stageStudies }
