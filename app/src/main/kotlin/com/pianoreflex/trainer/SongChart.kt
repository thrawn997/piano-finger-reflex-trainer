package com.pianoreflex.trainer

import kotlin.math.abs

/** Which hand a note belongs to in a two-hand arrangement, or [NONE] in a single-line melody. */
internal enum class NoteHand { NONE, LEFT, RIGHT }

/** One note of an arrangement. Position and duration are in eighth notes, independent of tempo. */
internal data class SongNote(val semitone: Int, val eighth: Int, val length: Int, val hand: NoteHand = NoteHand.NONE,
  val innerVoice: Boolean = false)

internal enum class SongMeter(val beats: Int, val eighthsPerBeat: Int) {
  COMMON(4, 2), WALTZ(3, 2), JIG(2, 3);
  val eighths = beats * eighthsPerBeat
}

/**
 * A melody or two-hand arrangement, or a few bars of one. Only a whole song is written out: [parts]
 * cuts it into phrases to practise one at a time, each a chart of its own that begins at its own beginning.
 *
 * Grid positions and durations ([SongNote.eighth], [SongNote.length], [eighths], [pickup]) are in
 * grid ticks: eighth notes when [subdivision] is 1 (the default), or sixteenth notes when [subdivision] is 2.
 * [swing] in `0f..0.5f` delays off-beat eighths in duple/triple meters (e.g. `1f / 3f` for triplet swing).
 */
internal class SongChart private constructor(val id: String, val title: String, val composer: String, val bpm: Int, val meter: SongMeter,
  val pickup: Int, private val opening: Pair<Int, Int>?, loadScore: () -> Pair<List<SongNote>, Int>,
  val whole: SongChart?, val part: Int, partBars: IntRange?, val twoHands: Boolean = false,
  val arrangement: SongChart? = null, val player: NoteHand = NoteHand.NONE,
  val subdivision: Int = 1, val swing: Float = 0f, val twoOctaves: Boolean = false,
  val level: StudyLevel? = null, val originalBase: Int? = null) {

  constructor(id: String, title: String, composer: String, bpm: Int, bars: String, meter: SongMeter = SongMeter.COMMON,
    pickup: Int = 0, opening: Pair<Int, Int>? = null, subdivision: Int = 1, swing: Float = 0f,
    twoOctaves: Boolean = false) : this(id, title, composer, bpm, meter, pickup, opening,
      { parse(title, bpm, bars, meter, pickup, subdivision, twoOctaves) }, null, 0, null,
      twoHands = false, subdivision = subdivision, swing = swing, twoOctaves = twoOctaves)

  /**
   * A two-hand arrangement: [leftBars] in the lower octave (C–B, semitones 0–11) and [rightBars]
   * an octave above (C–B, semitones 12–23). Both staves share [meter], [pickup], [subdivision] and [swing] and end together.
   */
  constructor(id: String, title: String, composer: String, bpm: Int, leftBars: String, rightBars: String,
    meter: SongMeter = SongMeter.COMMON, pickup: Int = 0, leftOpening: Int? = null, rightOpening: Int? = null,
    subdivision: Int = 1, swing: Float = 0f) :
    this(id, title, composer, bpm, meter, pickup,
      if (leftOpening != null && rightOpening != null) rightOpening to leftOpening else null,
      { parseTwoHands(title, bpm, leftBars, rightBars, meter, pickup, subdivision) }, null, 0, null,
      twoHands = true, subdivision = subdivision, swing = swing, twoOctaves = false)

  /** Grid ticks per beat (`meter.eighthsPerBeat * subdivision`) and per bar (`meter.eighths * subdivision`). */
  val beatUnits: Int get() = meter.eighthsPerBeat * subdivision
  val barUnits: Int get() = meter.eighths * subdivision
  /** Where the opening ends that is heard while songs are looked through: after two bars. */
  val openingEnd: Int get() = pickup + barUnits * 2
  /** True when the chart needs wide placement on the runway, either for two hands or a wide single-line melody. */
  val spanTwoOctaves: Boolean get() = twoHands || twoOctaves

  // Browsing the library needs only the metadata. Decode a score once when its notes are first needed.
  private val score by lazy(loadScore)
  val notes get() = score.first
  val eighths get() = score.second
  val bars by lazy { partBars ?: (1..eighths / barUnits) }
  val lanes by lazy { notes.map { it.semitone }.distinct().sorted() }
  /** Parts and one-hand practice keep the same register as the full arrangement. */
  val extent: IntRange by lazy {
    whole?.extent ?: arrangement?.extent ?: (lanes.first()..lanes.last())
  }
  val handSplit: Int by lazy {
    when {
      originalBase != null && twoHands -> (whole ?: arrangement ?: this).notes.filter { it.hand == NoteHand.RIGHT }.minOf { it.semitone }
      level == StudyLevel.ADVANCED -> 24
      else -> 12
    }
  }

  /** True when any single hand plays two or more simultaneous notes at the same onset. */
  val hasWithinHandChords by lazy {
    var prevEighth = -1
    var prevHand: NoteHand? = null
    notes.any { n ->
      val same = n.eighth == prevEighth && n.hand == prevHand
      prevEighth = n.eighth
      prevHand = n.hand
      same
    }
  }

  // Preserve both octaves, all rests (including a delayed entrance), and the original phrase boundaries.
  // Only the player's notes reach the scoring and rendering code. NONE means play the full score.
  fun forPlayer(hand: NoteHand): SongChart {
    if (hand == player || !twoHands) return this
    if (arrangement != null) return arrangement.forPlayer(hand)
    val line = notes.filter { it.hand == hand }
    if (line.isEmpty()) return this
    return SongChart(id, title, composer, bpm, meter, pickup, opening, { line to eighths },
      whole, part, bars, twoHands = true, arrangement = this, player = hand,
      subdivision = subdivision, swing = swing, twoOctaves = twoOctaves, level = level, originalBase = originalBase)
  }

  val accompaniment by lazy { arrangement?.notes?.filter { it.hand != player }.orEmpty() }

  /** Default lane side. When hands share a pitch, the individual note determines the playing hand. */
  fun laneHand(semitone: Int): NoteHand = when {
    !twoHands -> NoteHand.NONE
    player != NoteHand.NONE -> player
    semitone < handSplit -> NoteHand.LEFT
    else -> NoteHand.RIGHT
  }

  /**
   * The song in phrases of four bars, to be practised one at a time: none for a song no longer than one
   * phrase, or for what is itself a part. The cuts are four bars on from the song's first tick, so with
   * an upbeat each is as far ahead of its bar line as the song's own beginning. Fewer than two bars left
   * over at the end belong to the last phrase.
   *
   * A part begins at its first note, as a song does. What comes before that in its four bars is silence:
   * a rest, or the end of a note held over from the part before, which is that part's to play.
   */
  val parts: List<SongChart> by lazy {
    if (arrangement != null) return@lazy arrangement.parts.map { it.forPlayer(player) }
    val phrase = PHRASE_BARS * barUnits
    val count = eighths / phrase + if (eighths % phrase >= phrase / 2) 1 else 0
    val cuts = if (whole != null || count < 2) emptyList() else (0 until count).map { index ->
      val from = index * phrase
      from until if (index == count - 1) eighths else from + phrase
    }
    val inside = cuts.map { cut -> notes.filter { it.eighth in cut } }
    // A phrase of nothing but rests is no phrase to practise: such a song is played whole.
    if (inside.any { it.isEmpty() }) emptyList() else cuts.mapIndexed { index, cut ->
      val from = inside[index].first().eighth
      val to = cut.last + 1
      SongChart(id, title, composer, bpm, meter, (pickup - from).mod(barUnits), opening.takeIf { index == 0 },
        { inside[index].map { it.copy(eighth = it.eighth - from, length = minOf(it.length, to - it.eighth)) } to (to - from) }, this, index,
        index * PHRASE_BARS + 1..if (index == count - 1) bars.last else (index + 1) * PHRASE_BARS,
        twoHands = twoHands, subdivision = subdivision, swing = swing, twoOctaves = twoOctaves, level = level, originalBase = originalBase)
    }
  }

  /** Straight duration in milliseconds for [units] grid ticks, ignoring swing. */
  fun straightTimeFor(units: Int, tempo: Int = bpm): Long {
    val rate = tempo * beatUnits
    return (units * 60_000L + rate / 2) / rate
  }

  /** Score time in milliseconds at grid position [units], applying [swing] to off-beat positions when set. */
  fun timeFor(units: Int, tempo: Int = bpm): Long {
    if (swing == 0f || meter.eighthsPerBeat != 2) return straightTimeFor(units, tempo)
    val inBeat = (units - pickup).mod(beatUnits)
    if (inBeat == 0) return straightTimeFor(units, tempo)
    val shift = if (inBeat <= subdivision) swing.toDouble() * inBeat else swing.toDouble() * (beatUnits - inBeat)
    val rate = tempo * beatUnits
    return Math.round((units + shift) * 60_000.0 / rate)
  }

  /**
   * Where the app lets go of each note: as with a pianist's foot on the pedal, one for each hand, that comes up at every bar line and with
   * the beat where the hand goes on to another chord. What would still blur with a note that comes gives way to that.
   */
  private val letGo: Map<SongNote, Int> by lazy {
    val all = (arrangement ?: this).notes
    fun start(at: Int, of: Int) = at - (at - pickup).mod(of)
    val changes = all.groupBy { it.hand }.mapValues { (_, line) ->
      val found = mutableListOf(0)
      for (note in line) {
        val down = maxOf(found.last(), start(note.eighth, barUnits))
        val beat = start(note.eighth, beatUnits)
        if (line.any { it.eighth in down until beat && it.end <= note.eighth && it.semitone != note.semitone && note.blurs(it) }) found += beat
      }
      found
    }
    all.associateWith { note ->
      val line = minOf(start(note.end + barUnits - 1, barUnits), eighths)
      val change = changes.getValue(note.hand).firstOrNull { it >= note.end } ?: line
      all.firstOrNull { it.eighth in note.end until minOf(line, change) && it.blurs(note) }?.eighth ?: minOf(line, change)
    }
  }

  /**
   * How long [note] sounds where the app plays it, in ms: no shorter than it is written, and longer where it rings with others of its chord.
   * The last of a song die away by themselves.
   */
  fun rings(note: SongNote, tempo: Int = bpm): Int {
    val end = letGo[note] ?: note.end
    return (timeFor(end, tempo) - timeFor(note.eighth, tempo)).toInt() + if (end >= eighths) DIES_AWAY_MS else 0
  }

  private val SongNote.end get() = eighth + length

  /** Whether an [earlier] note would grate if it were still heard: the same key, one beside it, or one beside it but for an octave. */
  private fun SongNote.blurs(earlier: SongNote): Boolean {
    val apart = abs(semitone - earlier.semitone)
    return apart <= 2 || apart == 13 || apart == 11 && hand == earlier.hand
  }

  /**
   * How hard [note] is struck where the app plays it, as MIDI has it: the first of a bar a little harder than what is on the other
   * beats, what falls between them softer, and what the left hand has under the tune softer still.
   */
  fun force(note: SongNote): Int {
    val inBar = (note.eighth - pickup).mod(barUnits)
    val force = if (inBar == 0) 102 else if (inBar % beatUnits == 0) 94 else 86
    return if (note.hand == NoteHand.LEFT || note.innerVoice) force - 22 else force
  }

  /** Whether each playing hand stays on C–G throughout without moving: thumb or little finger on C, a finger to each key up to G. */
  val fiveFinger: Boolean by lazy {
    if (originalBase != null) false else whole?.fiveFinger ?: if (twoHands) {
      !hasWithinHandChords && notes.all { (it.semitone - if (it.hand == NoteHand.RIGHT) handSplit else 0) in FINGER_KEYS }
    } else {
      !twoOctaves && !hasWithinHandChords && lanes.all { it in FINGER_KEYS }
    }
  }

  /**
   * The finger for a note, 1 for the thumb. Every note has one in a five-finger arrangement. One that
   * uses keys outside C–G has the hand move along the way, and how is the player's choice: only the finger
   * each hand starts on is given, and none for a part that begins further in, where the hand has already moved.
   */
  fun finger(note: Int, right: Boolean): Int? {
    val item = notes[note]
    if (twoHands) {
      val isRight = item.hand == NoteHand.RIGHT
      val local = item.semitone - if (isRight) handSplit else 0
      if (fiveFinger) {
        val key = FINGER_KEYS.indexOf(local)
        return if (key < 0) null else if (isRight) key + 1 else 5 - key
      }
      if (part > 0) return null
      val firstOfHand = notes.indexOfFirst { it.hand == item.hand }
      if (note != firstOfHand) return null
      if (level != null) return openingFinger(item, isRight)
      if (opening != null) return if (isRight) opening.first else opening.second
      val key = FINGER_KEYS.indexOf(local)
      return if (key < 0) null else if (isRight) key + 1 else 5 - key
    }
    if (!fiveFinger && (note != 0 || part > 0)) return null
    if (level != null && !fiveFinger) return openingFinger(item, right)
    if (note == 0 && opening != null) return if (right) opening.first else opening.second
    val key = FINGER_KEYS.indexOf(item.semitone)
    return if (key < 0) null else if (right) key + 1 else 5 - key
  }

  /** Suggest a starting position with room for the line to move, avoiding thumbs on black keys. */
  private fun openingFinger(first: SongNote, right: Boolean): Int {
    val high = notes.asSequence().filter { it.hand == first.hand }.take(6).map { it.semitone }.max()
    val black = KeyShape.isBlack(first.semitone)
    val reach = (high - first.semitone).coerceAtMost(7)
    val finger = (5 - (reach * 4 + 3) / 7).coerceIn(if (black) 2 else 1, if (black) 4 else 5)
    return if (right) finger else 6 - finger
  }

  init {
    require(subdivision in 1..4 || subdivision == 6) { "Invalid subdivision: $subdivision" }
    require(swing in 0f..0.5f) { "Invalid swing: $swing" }
    require(bpm > 0 && pickup in 0 until barUnits)
    require(ID.matches(id)) { "Invalid arrangement ID: $id" }
  }

  companion object {
    /** How many bars make a part to practise by itself. */
    const val PHRASE_BARS = 4
    /** How long the last of a song goes on sounding after its end. */
    const val DIES_AWAY_MS = 1600

    /** Separately timed voices can share a hand and use the same keys at different times. */
    fun voiced(id: String, title: String, composer: String, bpm: Int, meter: SongMeter,
      pickup: Int, subdivision: Int, originalBase: Int?, opening: Pair<Int, Int>,
      voices: () -> List<Pair<List<SongNote>, Int>>): SongChart =
      SongChart(id, title, composer, bpm, meter, pickup, opening, {
        val lines = voices()
        val end = lines.map { it.second }.distinct().single()
        val notes = lines.flatMap { it.first }.sortedWith(compareBy({ it.eighth }, { it.semitone }))
        val range = if (originalBase == null) 0..23 else 0..(127 - originalBase)
        require(notes.all { it.semitone in range }) { "$title exceeds its keyboard range" }
        notes to end
      }, null, 0, null, twoHands = true, subdivision = subdivision, originalBase = originalBase)

    /** A MIDI import retaining the distances between pitches on the source keyboard. */
    fun original(chart: MidiImporter.ImportedChart, base: Int): SongChart {
      require(base in 0..120 && base % 12 == 0)
      fun read(bars: String, hand: NoteHand) = parseVoice(chart.title, chart.bpm, bars, chart.meter,
        chart.pickup, hand, 0, 127 - base, chart.subdivision).also { require(it.first.isNotEmpty()) }
      return SongChart(chart.id, chart.title, chart.composer, chart.bpm, chart.meter, chart.pickup, null, {
        if (!chart.twoHands) read(chart.bars, NoteHand.NONE) else {
          val (left, end) = read(chart.leftBars, NoteHand.LEFT)
          val (right, otherEnd) = read(chart.rightBars, NoteHand.RIGHT)
          require(end == otherEnd && left.maxOf { it.semitone } < right.minOf { it.semitone }) {
            "The two hands must have separate registers"
          }
          (left + right).sortedBy { it.eighth } to end
        }
      }, null, 0, null, twoHands = chart.twoHands, subdivision = chart.subdivision,
        twoOctaves = !chart.twoHands, originalBase = base)
    }

    private fun parse(title: String, bpm: Int, bars: String, meter: SongMeter, pickup: Int,
      subdivision: Int, twoOctaves: Boolean): Pair<List<SongNote>, Int> {
      val maxPitch = if (twoOctaves) 23 else 12
      val (found, position) = parseVoice(title, bpm, bars, meter, pickup, NoteHand.NONE, offset = 0, maxPitch = maxPitch, subdivision = subdivision)
      require(found.isNotEmpty()) { "$title has no notes" }
      return found to position
    }

    private fun parseTwoHands(title: String, bpm: Int, leftBars: String, rightBars: String, meter: SongMeter,
      pickup: Int, subdivision: Int): Pair<List<SongNote>, Int> {
      val (left, leftLen) = parseVoice("$title (left)", bpm, leftBars, meter, pickup, NoteHand.LEFT, offset = 0, maxPitch = 11, subdivision = subdivision)
      val (right, rightLen) = parseVoice("$title (right)", bpm, rightBars, meter, pickup, NoteHand.RIGHT, offset = 12, maxPitch = 11, subdivision = subdivision)
      require(leftLen == rightLen) { "$title: left hand ($leftLen ticks) and right hand ($rightLen ticks) must have the same length" }
      require(left.isNotEmpty() && right.isNotEmpty()) { "$title must have notes for both hands" }
      val merged = (left + right).sortedWith(compareBy<SongNote>({ it.eighth }, { it.semitone }))
      return merged to leftLen
    }

    /** Splits one bar into tokens while keeping parenthesized chords such as `(C E G)4` intact. */
    private fun tokenizeBar(title: String, measure: String): List<String> {
      val tokens = mutableListOf<String>()
      val s = measure.trim()
      var i = 0
      while (i < s.length) {
        while (i < s.length && s[i].isWhitespace()) i++
        if (i >= s.length) break
        if (s[i] == '(') {
          val start = i
          val close = s.indexOf(')', start + 1)
          require(close > start + 1) { "$title: unclosed or empty chord in '$measure'" }
          var end = close + 1
          while (end < s.length && !s[end].isWhitespace()) end++
          tokens += s.substring(start, end)
          i = end
        } else {
          val start = i
          while (i < s.length && !s[i].isWhitespace()) i++
          tokens += s.substring(start, i)
        }
      }
      return tokens
    }

    internal fun parseVoice(title: String, bpm: Int, bars: String, meter: SongMeter, pickup: Int,
      hand: NoteHand, offset: Int, maxPitch: Int, subdivision: Int): Pair<List<SongNote>, Int> {
      val barLen = meter.eighths * subdivision
      val defaultLen = 2 * subdivision
      require(bpm > 0 && pickup in 0 until barLen)
      var position = 0
      val found = mutableListOf<SongNote>()
      val measures = bars.split('|')
      for ((i, measure) in measures.withIndex()) {
        val start = position
        for (token in tokenizeBar(title, measure)) {
          if (token.startsWith("(")) {
            val close = token.indexOf(')')
            require(close > 1) { "$title: malformed chord $token" }
            val inside = token.substring(1, close).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            require(inside.size >= 2) { "$title: chord $token needs at least two notes" }
            val digits = token.substring(close + 1)
            val length = if (digits.isEmpty()) defaultLen else digits.toIntOrNull()
            require(length != null && length > 0) { "$title: invalid duration in $token" }
            val pitches = inside.map { sym ->
              val p = requireNotNull(PITCHES[sym]) { "$title: no key for $sym in $token" }
              require(p in 0..maxPitch) { "$title: $sym in $token is outside the playable range" }
              p
            }.sorted()
            require(pitches.distinct().size == pitches.size) { "$title: duplicate pitch in chord $token" }
            for (p in pitches) found += SongNote(p + offset, position, length, hand)
            position += length
          } else {
            val symbol = token.takeWhile { !it.isDigit() }
            val digits = token.drop(symbol.length)
            val length = if (digits.isEmpty()) defaultLen else digits.toIntOrNull()
            require(length != null && length > 0) { "$title: invalid duration in $token" }
            if (symbol != "R") {
              val pitch = requireNotNull(PITCHES[symbol]) { "$title: no key for $token" }
              require(pitch in 0..maxPitch) { "$title: $token is outside the playable range" }
              found += SongNote(pitch + offset, position, length, hand)
            }
            position += length
          }
        }
        val expected = when {
          pickup == 0 -> barLen
          i == 0 -> pickup
          i == measures.lastIndex -> barLen - pickup
          else -> barLen
        }
        require(position - start == expected) { "$title: the bar ending at eighth $position needs $expected eighths" }
      }
      return found to position
    }

    // Each trailing + raises the key by one octave. The caller sets the allowed register.
    private val PITCHES = mapOf(
      "C" to 0, "C#" to 1, "Db" to 1, "D" to 2, "D#" to 3, "Eb" to 3,
      "E" to 4, "F" to 5, "F#" to 6, "Gb" to 6, "G" to 7, "G#" to 8, "Ab" to 8,
      "A" to 9, "A#" to 10, "Bb" to 10, "B" to 11,
    ).let { pitches ->
      buildMap {
        for (octave in 0..10) for ((name, pitch) in pitches) put(name + "+".repeat(octave), pitch + octave * 12)
      }
    }
    private val ID = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")
    private val FINGER_KEYS = listOf(0, 2, 4, 5, 7)

    private fun studyCharts() = studies.flatMap { study ->
      StudyLevel.entries.map { level ->
        val duet = level != StudyLevel.BEGINNER
        SongChart("${study.id}-${level.name.lowercase()}", "${study.title} · ${level.label}", study.composer,
          (study.bpm * level.percent + 50) / 100, study.meter, study.pickup, null,
          { study.score(level) }, null, 0, null, twoHands = duet, subdivision = study.subdivision,
          twoOctaves = !duet, level = level)
      }
    }

    // Keep the eight starter tunes in their original wheel order. An unsuffixed note is a quarter.
    val library = listOf(
      SongChart("hot-cross-buns", "Hot Cross Buns", "Traditional", 100,
        "E D C4 | E D C4 | C1 C1 C1 C1 D1 D1 D1 D1 | E D C4"),
      SongChart("mary-had-a-little-lamb", "Mary Had a Little Lamb", "Traditional", 104,
        "E D C D | E E E4 | D D D4 | E G G4 | E D C D | E E E E | D D E D | C8"),
      SongChart("au-clair-de-la-lune", "Au clair de la lune", "Traditional", 104,
        "C C C D | E4 D4 | C E D D | C8 | C C C D | E4 D4 | C E D D | C8"),
      SongChart("ode-to-joy", "Ode to Joy", "Beethoven", 96,
        "E E F G | G F E D | C C D E | E3 D1 D4 | E E F G | G F E D | C C D E | D3 C1 C4"),
      // The German folk song, with its own endings on C. In English it is sung as Lightly Row.
      SongChart("hanschen-klein-lightly-row", "Hänschen klein (Lightly Row)", "Traditional", 108,
        "G E E4 | F D D4 | C D E F | G G G4 | G E E4 | F D D4 | C E G G | C8 | " +
        "D D D D | D E F4 | E E E E | E F G4 | G E E4 | F D D4 | C E G G | C8"),
      SongChart("jingle-bells", "Jingle Bells", "Pierpont", 112,
        "E E E4 | E E E4 | E G C3 D1 | E8 | F F F3 F1 | F E E E1 E1 | E D D E | D4 G4 | " +
        "E E E4 | E E E4 | E G C3 D1 | E8 | F F F3 F1 | F E E E1 E1 | G G F D | C8"),
      SongChart("largo-new-world-symphony", "Largo, New World Symphony", "Dvořák", 92,
        "E3 G1 G4 | E3 D1 C4 | D3 E1 G3 E1 | D8 | E3 G1 G4 | E3 D1 C4 | D3 E1 D3 C1 | C8"),
      SongChart("ah-vous-dirai-je-maman", "Ah, vous dirai-je, maman", "Mozart", 104,
        "C C G G | A A G4 | F F E E | D D C4 | G G F F | E E D4 | G G F F | E E D4 | C C G G | A A G4 | F F E E | D D C4")
    ).plus(concertSongs()).plus(twoHandSongs()).plus(studyCharts()).plus(expandedSongs()).also { songs -> require(songs.distinctBy { it.id }.size == songs.size) { "Duplicate arrangement ID" } }
  }
}

/** How a song is played: against the clock, or one note at a time with the song waiting. */
internal enum class SongPace(val waits: Boolean, val full: Boolean) {
  STEP(true, false), PRACTICE(false, false), FULL(false, true);

  /**
   * Learning the notes and practising both go slower than the song: at three quarters of its tempo
   * unless the player has chosen another share of it, [practice] in hundredths.
   */
  fun bpm(chart: SongChart, practice: Int = PRACTICE_SPEED) = if (full) chart.bpm else (chart.bpm * practice / 100).coerceAtLeast(1)

  companion object {
    const val PRACTICE_SPEED = 75
    /** The shares of a song's tempo that practice can be set to. */
    val PRACTICE_SPEEDS = listOf(50, 60, 75, 90)
  }
}

/**
 * One playing of a song. All times are on the same elapsed-realtime clock as incoming MIDI,
 * including reconstructed BLE times.
 *
 * A right key is a right key whenever it comes: close to its time it is on time or slightly off,
 * further out it is early or late, and it still counts as played. Only a key the melody did not ask
 * for is a wrong key. Run with [waits], the song follows the player: time stands still while the next
 * note sits at its key, and a note played before it arrives brings the rest forward with it. Nothing
 * is ever missed, and the notes are taken one at a time, in order.
 */
internal class SongRun(val chart: SongChart, val baseMidi: Int, val bpm: Int, val started: Long, val waits: Boolean = false,
  val timingOffsetMs: Int = 0) {
  enum class Mark {
    PERFECT, EARLY, LATE,
    /** The right key, further from its time than [WINDOW]: played, but not on time. */
    AHEAD, BEHIND,
    /** The right key in a song that waits, played after the note had to wait for it or well before it arrived. */
    WAITED, WRONG, MISSED;
    val rightKey get() = this != WRONG && this != MISSED
  }

  val firstBeat = started + straightTimeFor(chart.barUnits)
  /** How far from its time a right key still belongs to its note: an eighth, within reason. */
  val reach = straightTimeFor(chart.subdivision).coerceIn(WINDOW, FAR_MS)
  /** How long before the first note keys begin to count. A song that waits can be hurried along while its first note is still coming. */
  private val ahead = if (waits) straightTimeFor(5 * chart.subdivision) else reach
  /** Later than first reckoned by however long a waiting song has stood still. */
  var end = firstBeat + straightTimeFor(chart.eighths)
    private set
  val due = LongArray(chart.notes.size) { firstBeat + timeFor(chart.notes[it].eighth) }
  private val pressedAt = LongArray(due.size) { Long.MIN_VALUE }
  private val inTime = BooleanArray(due.size)
  /** Exact note selected by the scoring window, including an out-of-order chord member. */
  var lastStrike: SongNote? = null
    private set
  var matched = 0
    private set
  var perfect = 0
    private set
  // Count by written phrase, including every member of a chord. A miss stays outstanding
  // until a timestamped late delivery earns it. A wrong note invalidates just its phrase.
  private val phraseLength = SongChart.PHRASE_BARS * chart.barUnits
  private fun phrase(index: Int) = (chart.notes[index].eighth / phraseLength).coerceAtMost(phraseLeft.lastIndex)
  private val phraseLeft: IntArray = IntArray(chart.parts.size.coerceAtLeast(1))
  init { for (i in due.indices) phraseLeft[phrase(i)]++ }
  var cleanPhrase = false
    private set

  var extra = 0
    private set
  /**
   * Notes played in time: within [WINDOW] of their time, which is on time or slightly early or late. In a
   * song that waits, a note played ahead of its arrival is in time too. There the song follows the player,
   * and only a note it had to wait for is not.
   */
  var close = 0
    private set
  /** Right keys in a row with no wrong key and no note missed between them, and the most there have been. */
  // A frame can expire a note before its MIDI event arrives. Keep the length at both ends of
  // each uninterrupted stretch so a late event can join its neighbours without replaying the score.
  // A wrong key separates stretches permanently, even when the pitches are adjacent.
  private val stretch = IntArray(due.size)
  private val errorsAtHit = IntArray(due.size)
  var streak = 0
    private set
  var longest = 0
    private set
  /** How far from its time each right key was, where that was near enough to be an attempt at it. */
  private val offsets = mutableListOf<Long>()
  private var passed = 0
  /** The first note that has neither been played nor gone by for good. */
  val nextExpired get() = passed
  /** How long the note at the front has been kept waiting, in a song that waits. */
  private var held = 0L
  /** Whether the song is standing still for a note, as of the last [hold]. */
  var waiting = false
    private set
  // The input callback can be delivered after a frame has already drawn this note as missed.
  fun hit(i: Int) = pressedAt[i] != Long.MIN_VALUE

  /** Early input brings the ribbon to the gate immediately. A step held at the gate starts on the press. */
  fun ribbonStart(i: Int): Long = when {
    !hit(i) -> due[i]
    waits -> pressedAt[i]
    else -> minOf(due[i], pressedAt[i])
  }

  /** The release stays on score in timed play, or follows the player when a step waits or starts early. */
  fun ribbonEnd(i: Int): Long {
    val note = chart.notes[i]
    val lengthMs = timeFor(note.eighth + note.length) - timeFor(note.eighth)
    val release = (if (waits) ribbonStart(i) else due[i]) + lengthMs
    val hand = note.hand
    var next = i + 1
    // Another voice may enter on the same hand under a sustained melody.
    while (next < due.size && (chart.notes[next].hand != hand || chart.notes[next].eighth < note.eighth + note.length)) next++
    return if (next == due.size) release else minOf(release, ribbonStart(next))
  }

  /** All unhit note indices sharing the earliest unhit onset from [nextExpired], in score order. */
  fun upcomingGroup(): List<Int> {
    var first = passed
    while (first < due.size && hit(first)) first++
    if (first >= due.size) return emptyList()
    val eighth = chart.notes[first].eighth
    val group = mutableListOf(first)
    var j = first + 1
    while (j < due.size && chart.notes[j].eighth == eighth) {
      if (!hit(j)) group += j
      j++
    }
    return group
  }
  private var partnerIndex = 0

  /**
   * Consume each partner onset once, on the same moving clock as the beat lines. A late frame
   * skips expired notes while keeping any sustained voice above the current chord. In Step
   * a shared onset belongs to the player until they strike.
   */
  fun partnerNotes(now: Long): List<SongNote> {
    val line = chart.accompaniment
    if (partnerIndex >= line.size || now >= end) return emptyList()
    val elapsed = elapsedAt(now)
    val through = if (waits && passed < due.size)
      minOf(elapsed, timeFor(chart.notes[passed].eighth) - 1) else elapsed
    val before = partnerIndex
    while (partnerIndex < line.size && timeFor(line[partnerIndex].eighth) <= through) partnerIndex++
    if (partnerIndex == before) return emptyList()
    return line.subList(before, partnerIndex).filter { elapsed < timeFor(it.eighth + it.length) }
  }

  fun elapsedAt(now: Long) = now - (end - straightTimeFor(chart.eighths))
  fun straightTimeFor(units: Int) = chart.straightTimeFor(units, bpm)
  fun timeFor(eighths: Int) = chart.timeFor(eighths, bpm)
  /** The beat of the count-in, down to 1, and 0 once the song is under way: at its first beat, or at the first note played in a song that waits. */
  fun countdown(now: Long): Int = if (now >= firstBeat || (waits && matched > 0)) 0 else
    ((firstBeat - now) * bpm + 59_999).div(60_000).toInt().coerceIn(1, chart.meter.beats)

  fun press(midi: Int, at: Long): Mark? {
    lastStrike = null
    cleanPhrase = false
    val effectiveAt = if (waits) at else at - timingOffsetMs
    if (chart.arrangement != null && effectiveAt < due.first() - ahead) return null
    if (effectiveAt < firstBeat - ahead || (!waits && effectiveAt > due.last() + reach)) return null
    var best = -1
    var offset = 0L
    if (waits) {
      while (passed < due.size && hit(passed)) passed++
      if (passed == due.size) return null
      val groupEighth = chart.notes[passed].eighth
      // A press can arrive before the first frame after a pause. Account for the wait here too,
      // keeping small timing variations on the beat when the song has not stopped.
      if (at > due[passed] && (waiting || at - due[passed] > WINDOW)) hold(at)
      // The next onset's key is right whenever it comes: in a two-hand chord either hand may land first.
      var j = passed
      while (j < due.size && chart.notes[j].eighth == groupEighth) {
        if (!hit(j) && midi == baseMidi + chart.notes[j].semitone) {
          best = j
          break
        }
        j++
      }
      if (best >= 0) {
        // The note has been moved back by as long as it has waited; its own time was that much sooner.
        offset = at - due[best] + held
        // An early key may bring a shared downbeat forward, but never jump over the
        // partner's intervening notes. Keep the written pulse until that passage has sounded.
        val partner = chart.accompaniment.getOrNull(partnerIndex)
        if (offset < -WINDOW && (partner == null || partner.eighth >= groupEighth)) {
          val saved = due[best] - at
          for (i in passed until due.size) if (i != best && !hit(i)) due[i] -= saved
          end -= saved
        }
      }
    } else {
      // The same key twice in a row has two notes within reach of one press. They are played in
      // order, so it is the first of them not yet played that the press is for: the one it is on time
      // for if there is one, else one it is late for, and only then one still to come.
      var late = -1
      var coming = -1
      // From the start, not from the cursor: a key press can be delivered after a frame has moved on.
      for (i in due.indices) {
        val from = effectiveAt - due[i]
        if (from < -reach) break
        if (from > reach || hit(i) || midi != baseMidi + chart.notes[i].semitone) continue
        if (abs(from) <= WINDOW) { best = i; break }
        if (from > 0) { if (late < 0) late = i } else if (coming < 0) coming = i
      }
      if (best < 0) best = if (late >= 0) late else coming
      if (best >= 0) offset = effectiveAt - due[best]
    }
    if (best < 0) {
      phraseLeft[phrase(passed.coerceAtMost(due.lastIndex))] = -1
      extra++
      streak = 0
      return Mark.WRONG
    }
    lastStrike = chart.notes[best]
    pressedAt[best] = effectiveAt
    matched++
    errorsAtHit[best] = extra
    val before = if (best > 0 && errorsAtHit[best - 1] == extra) stretch[best - 1] else 0
    val after = if (best < due.lastIndex && errorsAtHit[best + 1] == extra) stretch[best + 1] else 0
    streak = before + 1 + after
    stretch[best - before] = streak
    stretch[best + after] = streak
    if (streak > longest) longest = streak
    val timely = if (waits) offset <= WINDOW else abs(offset) <= WINDOW
    if (timely) {
      close++
      inTime[best] = true
      val section = phrase(best)
      phraseLeft[section]--
      cleanPhrase = phraseLeft[section] == 0
    }
    if (abs(offset) <= FAR_MS) offsets += offset
    if (waits) {
      val groupEighth = chart.notes[passed].eighth
      var remaining = false
      var j = passed
      while (j < due.size && chart.notes[j].eighth == groupEighth) {
        if (!hit(j)) { remaining = true; break }
        j++
      }
      while (passed < due.size && hit(passed)) passed++
      if (!remaining) { held = 0; waiting = false }
    }
    return when {
      abs(offset) <= PERFECT_MS -> { perfect++; Mark.PERFECT }
      abs(offset) <= WINDOW -> if (offset < 0) Mark.EARLY else Mark.LATE
      waits -> Mark.WAITED
      offset < 0 -> Mark.AHEAD
      else -> Mark.BEHIND
    }
  }

  /**
   * For a song that waits: holds time still while the next note is at its key and not yet played,
   * by moving it and everything after it back. Returns whether the song is waiting.
   */
  fun hold(now: Long): Boolean {
    if (!waits) return false
    while (passed < due.size && hit(passed)) passed++
    waiting = passed < due.size && now >= due[passed]
    if (waiting) {
      val late = now - due[passed]
      for (i in passed until due.size) if (!hit(i)) due[i] += late
      end += late
      held += late
    }
    return waiting
  }

  /** Advance the visual cursor without throwing away timestamped events still in the UI queue. */
  fun expire(now: Long): Boolean {
    var missed = false
    if (waits) {
      while (passed < due.size && hit(passed)) passed++
      return false
    }
    val grace = timingOffsetMs.coerceAtLeast(0)
    while (passed < due.size && now > due[passed] + reach + grace) {
      if (!hit(passed)) { missed = true; streak = 0 }
      passed++
    }
    return missed
  }

  /**
   * How it went, in stars. One for a song mostly played, whatever the timing; two for nearly all of it
   * with half the notes in time; three for all of it in time, give or take a note, with hardly a wrong key.
   * A song that waits is always played through, so there the first star is for finishing it.
   */
  val stars: Int get() {
    val notes = due.size
    return when {
      matched * 100 >= notes * 95 && close * 100 >= notes * 80 && extra * 10 <= notes -> 3
      matched * 100 >= notes * 85 && close * 100 >= notes * 50 -> 2
      matched * 100 >= notes * 60 -> 1
      else -> 0
    }
  }

  /**
   * The phrase with the most missed or off-time notes in a multi-part song that fell short of three
   * stars, or null when the whole song went cleanly or has no separate parts.
   */
  fun worstPart(): SongChart? {
    val parts = chart.parts
    if (chart.whole != null || parts.isEmpty() || stars >= 3) return null
    val phraseEighths = SongChart.PHRASE_BARS * chart.barUnits
    val scores = IntArray(parts.size)
    for (i in chart.notes.indices) {
      val p = (chart.notes[i].eighth / phraseEighths).coerceAtMost(parts.lastIndex)
      if (!hit(i)) scores[p] += 2 else if (!inTime[i]) scores[p]++
    }
    var worst = 0
    for (p in 1 until scores.size) if (scores[p] > scores[worst]) worst = p
    return if (scores[worst] > 0) parts[worst] else null
  }

  /**
   * How far from its time a right key typically was, in milliseconds, negative for early: the middle
   * one of them all. Null with too few played to say.
   */
  val bias: Long? get() = if (offsets.size < BIAS_NOTES) null else offsets.sorted()[offsets.size / 2]

  /** Half of the right keys were within this many milliseconds of [bias]. */
  val spread: Long? get() {
    val middle = bias ?: return null
    return offsets.map { abs(it - middle) }.sorted()[offsets.size / 2]
  }

  companion object {
    /** A right key this close to its time is slightly early or late at worst. */
    const val WINDOW = 150L
    const val PERFECT_MS = 65L
    /** A right key further than this from any note of its own is not that note played late. */
    const val FAR_MS = 350L
    /** This many right keys say something about whether the player is early or late as a rule. */
    const val BIAS_NOTES = 6
    /** Typically this far from the beat, one way, is worth telling the player. */
    const val BIAS_MS = 70L
  }
}
