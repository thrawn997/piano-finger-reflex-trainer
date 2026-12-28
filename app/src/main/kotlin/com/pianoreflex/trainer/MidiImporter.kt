package com.pianoreflex.trainer

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin Standard MIDI File (`.mid`, Format 0 and Format 1) inspector and importer that converts
 * tracks into playable single-line or two-hand [SongChart] arrangements.
 */
internal object MidiImporter {
  const val DEFAULT_BPM = 100
  const val MIN_BPM = 40
  const val MAX_BPM = 200
  const val DEFAULT_SPLIT_MIDI = 60
  const val DEFAULT_MAX_BARS = 64

  private val SHARP_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B", "C+")
  private val FLAT_NAMES = arrayOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B", "C+")
  private val BLACK_SEMITONES = setOf(1, 3, 6, 8, 10)
  private val VALID_ID = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")
  private val COMBINING_MARKS = Regex("\\p{Mn}+")
  private val NON_SLUG = Regex("[^a-z0-9]+")
  private const val DRUM_CHANNEL = 9
  private const val SIMULTANEOUS_TOLERANCE = 0.15

  /** Metadata for one non-empty melodic track found in a MIDI file. */
  data class TrackInfo(
    val index: Int,
    val name: String,
    val noteCount: Int,
    val minMidi: Int,
    val maxMidi: Int,
  )

  /** Summary returned by [inspect] before importing a MIDI file. */
  data class MidiSummary(
    val format: Int,
    val ppq: Int,
    val bpm: Int,
    val meter: SongMeter,
    val tracks: List<TrackInfo>,
  )

  /** Serializable representation of an imported arrangement that decodes cleanly into a [SongChart]. */
  data class ImportedChart(
    val id: String,
    val title: String,
    val composer: String,
    val bpm: Int,
    val meter: SongMeter,
    val pickup: Int,
    val twoHands: Boolean,
    val bars: String = "",
    val leftBars: String = "",
    val rightBars: String = "",
    val subdivision: Int = 1,
    /** Original, zero-based MIDI track. Unknown for melodies saved before track selection was recorded. */
    val melodyTrack: Int? = null,
    val originalBase: Int? = null,
  ) {
    fun toSongChart(): SongChart = if (originalBase != null) {
      SongChart.original(this, originalBase)
    } else if (twoHands) {
      SongChart(id, title, composer, bpm, leftBars, rightBars, meter, pickup, subdivision = subdivision)
    } else {
      SongChart(id, title, composer, bpm, bars, meter, pickup, subdivision = subdivision)
    }
  }

  private data class RawNote(
    val startTick: Long,
    val durationTicks: Long,
    val pitch: Int,
    val velocity: Int,
    val channel: Int,
  )

  private data class TempoEvent(val tick: Long, val bpm: Double)
  private data class TimeSigEvent(val tick: Long, val numerator: Int, val denominator: Int)
  private data class ParsedTrack(val index: Int, val name: String, val notes: List<RawNote>) {
    val melodicNotes: List<RawNote> = notes.filter { it.channel != DRUM_CHANNEL }
  }

  private data class ParsedMidi(
    val format: Int,
    val ppq: Int,
    val tempos: List<TempoEvent>,
    val timeSigs: List<TimeSigEvent>,
    val tracks: List<ParsedTrack>,
  )

  private data class QuantizedNote(val pos: Int, val dur: Int, val pitch: Int)

  private data class SingleLineScore(
    val outOfRange: Int,
    val excessSum: Int,
    val keyShift: Int,
    val blackKeys: Int,
    val centerDist: Int,
    val distFromMiddleC: Int,
  ) : Comparable<SingleLineScore> {
    override fun compareTo(other: SingleLineScore): Int =
      compareValuesBy(
        this, other,
        { it.outOfRange },
        { it.excessSum },
        { it.keyShift },
        { it.blackKeys },
        { it.centerDist },
        { it.distFromMiddleC },
      )
  }

  private data class HandOctaveFit(
    val octaveOffset: Int,
    val outOfRange: Int,
    val excessSum: Int,
    val centerDist: Int,
  ) : Comparable<HandOctaveFit> {
    override fun compareTo(other: HandOctaveFit): Int =
      compareValuesBy(
        this, other,
        { it.outOfRange },
        { it.excessSum },
        { it.centerDist },
        { abs(it.octaveOffset) },
      )
  }

  private data class TwoHandScore(
    val outOfRange: Int,
    val excessSum: Int,
    val keyShift: Int,
    val blackKeys: Int,
    val octaveGap: Int,
    val centerDist: Int,
  ) : Comparable<TwoHandScore> {
    override fun compareTo(other: TwoHandScore): Int =
      compareValuesBy(
        this, other,
        { it.outOfRange },
        { it.excessSum },
        { it.keyShift },
        { it.blackKeys },
        { it.octaveGap },
        { it.centerDist },
      )
  }

  /** Produces a stable valid [SongChart] ID matching `[a-z0-9]+(?:-[a-z0-9]+)*`. */
  fun makeId(title: String, bytes: ByteArray): String {
    val normalized = Normalizer.normalize(title, Normalizer.Form.NFD)
    val ascii = COMBINING_MARKS.replace(normalized, "").lowercase(Locale.ROOT)
    val slug = NON_SLUG.replace(ascii, "-")
      .trim('-')
      .take(32)
      .trimEnd('-')
      .ifEmpty { "song" }
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    val hex = buildString(8) {
      for (i in 0 until 4) {
        val v = digest[i].toInt() and 0xFF
        append(HEX_CHARS[v ushr 4])
        append(HEX_CHARS[v and 0x0F])
      }
    }
    return "user-$slug-$hex"
  }

  private const val HEX_CHARS = "0123456789abcdef"

  /** Inspects a Standard MIDI File and reports its format, PPQ, BPM, meter, and melodic tracks. */
  fun inspect(bytes: ByteArray): MidiSummary {
    val parsed = parseMidi(bytes)
    val trackInfos = parsed.tracks.mapNotNull { track ->
      val melodic = track.melodicNotes
      if (melodic.isEmpty()) return@mapNotNull null
      var minMidi = melodic[0].pitch
      var maxMidi = melodic[0].pitch
      for (i in 1 until melodic.size) {
        val p = melodic[i].pitch
        if (p < minMidi) minMidi = p
        if (p > maxMidi) maxMidi = p
      }
      TrackInfo(
        index = track.index,
        name = track.name,
        noteCount = melodic.size,
        minMidi = minMidi,
        maxMidi = maxMidi,
      )
    }
    val meter = detectMeter(parsed.timeSigs)
    val threeEight = isThreeEight(parsed.timeSigs)
    return MidiSummary(
      format = parsed.format,
      ppq = parsed.ppq,
      bpm = detectBpm(parsed.tempos, meter, threeEight),
      meter = meter,
      tracks = trackInfos,
    )
  }

  /**
   * Imports a single-line melody arrangement from [bytes].
   *
   * Selects [trackIndex] (or the highest-scoring melody track when null), takes the highest note of
   * simultaneous chords, quantizes onto the eighth-note grid, transposes cleanly into `0..12`, and
   * validates the resulting bars through [SongChart].
   */
  fun importSingleLine(
    bytes: ByteArray,
    id: String,
    title: String,
    composer: String = "Imported MIDI",
    trackIndex: Int? = null,
    maxBars: Int = DEFAULT_MAX_BARS,
    keepRange: Boolean = false,
  ): ImportedChart {
    require(VALID_ID.matches(id)) { "Invalid arrangement ID: $id" }
    val cleanTitle = title.trim()
    require(cleanTitle.isNotEmpty()) { "Song title must not be blank" }
    require(maxBars > 0) { "maxBars must be positive, got $maxBars" }

    val parsed = parseMidi(bytes)
    val track = if (trackIndex != null) {
      parsed.tracks.firstOrNull { it.index == trackIndex }
        ?: throw IllegalArgumentException("Track index $trackIndex is out of range (0..${parsed.tracks.lastIndex})")
    } else {
      pickMelodyTrack(parsed.tracks)
    }
    val rawNotes = track.melodicNotes
    require(rawNotes.isNotEmpty()) { "Track ${track.index} contains no playable melodic notes" }

    val meter = detectMeter(parsed.timeSigs)
    val threeEight = isThreeEight(parsed.timeSigs)
    val bpm = detectBpm(parsed.tempos, meter, threeEight)
    val (subdivision, stepTicks) = detectGrid(rawNotes, parsed.ppq, meter, threeEight)
    val barUnits = meter.eighths * subdivision
    val quantized = extractMonophonic(rawNotes, stepTicks, pickHighest = true)
    require(quantized.isNotEmpty()) { "No playable notes extracted from track ${track.index}" }

    val firstPos = quantized.first().pos
    val pickup = computePickup(firstPos, barUnits)
    val maxUnits = maxBars.toLong() * barUnits
    val shiftedPos = quantized.map { QuantizedNote(it.pos - firstPos, it.dur, it.pitch) }
    val lastEnd = shiftedPos.maxOf { minOf(maxUnits, it.pos.toLong() + it.dur.toLong()) }.toInt()
    val barBounds = buildBarBounds(lastEnd, barUnits, pickup, maxBars)
    val totalUnits = barBounds.last().second

    val clipped = shiftedPos
      .filter { it.pos < totalUnits }
      .map { QuantizedNote(it.pos, minOf(it.dur, totalUnits - it.pos).coerceAtLeast(1), it.pitch) }
    require(clipped.isNotEmpty()) { "No notes fit within the first $maxBars bars" }

    val base = if (keepRange) clipped.minOf { it.pitch } / 12 * 12 else null
    val shift = if (base == null) chooseSingleLineShift(clipped) else 0
    val transposed = clipped.map {
      it.copy(pitch = if (base != null) it.pitch - base else foldToSingleLine(it.pitch + shift))
    }
    val pitchNames = if (preferFlats(transposed.map { it.pitch })) FLAT_NAMES else SHARP_NAMES
    val bars = formatBars(transposed, barBounds, pitchNames, defaultLen = 2 * subdivision)

    val result = ImportedChart(
      id = id,
      title = cleanTitle,
      composer = composer.trim(),
      bpm = bpm,
      meter = meter,
      pickup = pickup,
      twoHands = false,
      bars = bars,
      subdivision = subdivision,
      melodyTrack = track.index,
      originalBase = base,
    )
    // Eagerly verify that SongChart accepts the generated bars without error.
    result.toSongChart().notes
    return result
  }

  /**
   * Imports a two-hand arrangement from [bytes].
   *
   * Uses [leftTrackIndex] and [rightTrackIndex] when given, auto-detects the two main piano tracks
   * (lower average pitch = left, higher = right) when multiple melodic tracks exist, or splits a
   * single track around [splitMidi] (falling back to median pitch if all notes lie on one side).
   * Both hands are transposed by the same semitone pitch-class shift to preserve harmony.
   */
  fun importTwoHands(
    bytes: ByteArray,
    id: String,
    title: String,
    composer: String = "Imported MIDI",
    leftTrackIndex: Int? = null,
    rightTrackIndex: Int? = null,
    splitMidi: Int = DEFAULT_SPLIT_MIDI,
    maxBars: Int = DEFAULT_MAX_BARS,
    keepRange: Boolean = false,
  ): ImportedChart {
    require(VALID_ID.matches(id)) { "Invalid arrangement ID: $id" }
    val cleanTitle = title.trim()
    require(cleanTitle.isNotEmpty()) { "Song title must not be blank" }
    require(maxBars > 0) { "maxBars must be positive, got $maxBars" }

    val parsed = parseMidi(bytes)
    val (rawLeft, rawRight) = selectTwoHandNotes(parsed.tracks, leftTrackIndex, rightTrackIndex, splitMidi)
    require(rawLeft.isNotEmpty()) { "Left hand contains no playable melodic notes" }
    require(rawRight.isNotEmpty()) { "Right hand contains no playable melodic notes" }

    val meter = detectMeter(parsed.timeSigs)
    val threeEight = isThreeEight(parsed.timeSigs)
    val bpm = detectBpm(parsed.tempos, meter, threeEight)
    val (subdivision, stepTicks) = detectGrid(rawLeft + rawRight, parsed.ppq, meter, threeEight)
    val barUnits = meter.eighths * subdivision
    val leftQuantized = extractMonophonic(rawLeft, stepTicks, pickHighest = false)
    val rightQuantized = extractMonophonic(rawRight, stepTicks, pickHighest = true)
    require(leftQuantized.isNotEmpty() && rightQuantized.isNotEmpty()) {
      "Both hands must contain playable notes"
    }

    val firstPos = minOf(leftQuantized.first().pos, rightQuantized.first().pos)
    val pickup = computePickup(firstPos, barUnits)
    val maxUnits = maxBars.toLong() * barUnits
    val leftRel = leftQuantized.map { QuantizedNote(it.pos - firstPos, it.dur, it.pitch) }
    val rightRel = rightQuantized.map { QuantizedNote(it.pos - firstPos, it.dur, it.pitch) }

    val lastEnd = maxOf(
      leftRel.maxOf { minOf(maxUnits, it.pos.toLong() + it.dur.toLong()) },
      rightRel.maxOf { minOf(maxUnits, it.pos.toLong() + it.dur.toLong()) },
    ).toInt()
    val barBounds = buildBarBounds(lastEnd, barUnits, pickup, maxBars)
    val totalUnits = barBounds.last().second

    val leftClipped = leftRel
      .filter { it.pos < totalUnits }
      .map { QuantizedNote(it.pos, minOf(it.dur, totalUnits - it.pos).coerceAtLeast(1), it.pitch) }
    val rightClipped = rightRel
      .filter { it.pos < totalUnits }
      .map { QuantizedNote(it.pos, minOf(it.dur, totalUnits - it.pos).coerceAtLeast(1), it.pitch) }

    require(leftClipped.isNotEmpty()) { "Left hand has no notes within the first $maxBars bars" }
    require(rightClipped.isNotEmpty()) { "Right hand has no notes within the first $maxBars bars" }

    val base = if (keepRange) leftClipped.minOf { it.pitch } / 12 * 12 else null
    val sharedShift = if (base == null) chooseTwoHandShift(leftClipped, rightClipped) else 0
    if (keepRange) require(leftClipped.maxOf { it.pitch } < rightClipped.minOf { it.pitch }) {
      "Overlapping hand ranges need a compact arrangement"
    }
    fun transpose(note: QuantizedNote) = note.copy(pitch = if (base != null) note.pitch - base else (note.pitch + sharedShift).mod(12))
    val leftTransposed = leftClipped.map(::transpose)
    val rightTransposed = rightClipped.map(::transpose)

    val allSemitones = leftTransposed.map { it.pitch } + rightTransposed.map { it.pitch }
    val pitchNames = if (preferFlats(allSemitones)) FLAT_NAMES else SHARP_NAMES

    val leftBars = formatBars(leftTransposed, barBounds, pitchNames, defaultLen = 2 * subdivision)
    val rightBars = formatBars(rightTransposed, barBounds, pitchNames, defaultLen = 2 * subdivision)

    val result = ImportedChart(
      id = id,
      title = cleanTitle,
      composer = composer.trim(),
      bpm = bpm,
      meter = meter,
      pickup = pickup,
      twoHands = true,
      leftBars = leftBars,
      rightBars = rightBars,
      originalBase = base,
      subdivision = subdivision,
    )
    // Eagerly verify that SongChart accepts both staves without error.
    result.toSongChart().notes
    return result
  }

  private fun parseMidi(bytes: ByteArray): ParsedMidi {
    if (bytes.isEmpty()) throw IllegalArgumentException("MIDI file is empty")
    if (bytes.size < 14) {
      throw IllegalArgumentException("MIDI file is too short (expected at least 14 bytes, got ${bytes.size})")
    }
    if (!matchesTag(bytes, 0, 'M', 'T', 'h', 'd')) {
      throw IllegalArgumentException("Not a Standard MIDI file (missing MThd header)")
    }
    val headerLen = readUInt32BE(bytes, 4)
    if (headerLen < 6L || 8L + headerLen > bytes.size.toLong()) {
      throw IllegalArgumentException("Corrupt MIDI header length: $headerLen")
    }
    val format = readUInt16BE(bytes, 8)
    if (format != 0 && format != 1) {
      throw IllegalArgumentException("Unsupported MIDI format $format (only Format 0 and Format 1 are supported)")
    }
    val numTracks = readUInt16BE(bytes, 10)
    if (numTracks <= 0) {
      throw IllegalArgumentException("MIDI header declares 0 tracks")
    }
    val division = readUInt16BE(bytes, 12)
    if ((division and 0x8000) != 0) {
      throw IllegalArgumentException("SMPTE time division is not supported")
    }
    if (division == 0) {
      throw IllegalArgumentException("MIDI time division (PPQ) must be positive")
    }

    var pos = (8L + headerLen).toInt()
    val tempos = mutableListOf<TempoEvent>()
    val timeSigs = mutableListOf<TimeSigEvent>()
    val tracks = ArrayList<ParsedTrack>(numTracks)

    for (trackIndex in 0 until numTracks) {
      if (pos + 8 > bytes.size) {
        throw IllegalArgumentException("Truncated MIDI file before track $trackIndex")
      }
      if (!matchesTag(bytes, pos, 'M', 'T', 'r', 'k')) {
        throw IllegalArgumentException("Expected MTrk chunk at track $trackIndex")
      }
      val trackLen = readUInt32BE(bytes, pos + 4)
      val trackEndLong = pos.toLong() + 8L + trackLen
      if (trackEndLong > bytes.size.toLong()) {
        throw IllegalArgumentException("Truncated MTrk chunk at track $trackIndex")
      }
      val trackEnd = trackEndLong.toInt()
      val parsedTrack = parseTrack(bytes, pos + 8, trackEnd, trackIndex, tempos, timeSigs)
      tracks += parsedTrack
      pos = trackEnd
    }

    tempos.sortBy { it.tick }
    timeSigs.sortBy { it.tick }
    return ParsedMidi(format, division, tempos, timeSigs, tracks)
  }

  private fun parseTrack(
    bytes: ByteArray,
    start: Int,
    end: Int,
    trackIndex: Int,
    tempos: MutableList<TempoEvent>,
    timeSigs: MutableList<TimeSigEvent>,
  ): ParsedTrack {
    var p = start
    var tick = 0L
    var runningStatus = 0
    var name = ""
    val active = LinkedHashMap<Int, Pair<Long, Int>>()
    val notes = mutableListOf<RawNote>()

    while (p < end) {
      val (delta, afterDelta) = readVlq(bytes, p, end)
      p = afterDelta
      tick += delta
      if (p >= end) {
        throw IllegalArgumentException("Truncated MIDI event after delta time in track $trackIndex")
      }

      val firstByte = bytes[p].toInt() and 0xFF
      val status = if ((firstByte and 0x80) != 0) {
        p++
        if (firstByte < 0xF0) {
          runningStatus = firstByte
        }
        firstByte
      } else {
        if (runningStatus == 0) {
          throw IllegalArgumentException("MIDI data byte without running status in track $trackIndex")
        }
        runningStatus
      }

      when {
        status == 0xFF -> {
          if (p >= end) throw IllegalArgumentException("Truncated MIDI meta event in track $trackIndex")
          val metaType = bytes[p++].toInt() and 0xFF
          val (metaLen, afterLen) = readVlq(bytes, p, end)
          p = afterLen
          if (p.toLong() + metaLen.toLong() > end.toLong()) {
            throw IllegalArgumentException("Truncated MIDI meta payload in track $trackIndex")
          }
          val dataStart = p
          p += metaLen
          when (metaType) {
            0x03 -> if (name.isEmpty() && metaLen > 0) {
              name = String(bytes, dataStart, metaLen, Charsets.UTF_8)
                .replace("\u0000", "")
                .trim()
            }
            0x51 -> if (metaLen == 3) {
              val usPerQuarter =
                ((bytes[dataStart].toInt() and 0xFF) shl 16) or
                  ((bytes[dataStart + 1].toInt() and 0xFF) shl 8) or
                  (bytes[dataStart + 2].toInt() and 0xFF)
              if (usPerQuarter > 0) {
                tempos += TempoEvent(tick, 60_000_000.0 / usPerQuarter)
              }
            }
            0x58 -> if (metaLen >= 2) {
              val num = bytes[dataStart].toInt() and 0xFF
              val denPow = bytes[dataStart + 1].toInt() and 0xFF
              if (num > 0 && denPow in 0..7) {
                timeSigs += TimeSigEvent(tick, num, 1 shl denPow)
              }
            }
            0x2F -> break
          }
        }
        status == 0xF0 || status == 0xF7 -> {
          val (sysexLen, afterLen) = readVlq(bytes, p, end)
          p = afterLen
          if (p.toLong() + sysexLen.toLong() > end.toLong()) {
            throw IllegalArgumentException("Truncated MIDI SysEx payload in track $trackIndex")
          }
          p += sysexLen
        }
        status in 0x80..0xEF -> {
          val cmd = status and 0xF0
          val ch = status and 0x0F
          if (p >= end) throw IllegalArgumentException("Truncated MIDI channel event in track $trackIndex")
          val d1 = bytes[p++].toInt() and 0xFF
          if ((d1 and 0x80) != 0) {
            throw IllegalArgumentException("Unexpected status byte 0x${d1.toString(16)} in data position of track $trackIndex")
          }
          val d2 = if (cmd == 0xC0 || cmd == 0xD0) {
            0
          } else {
            if (p >= end) throw IllegalArgumentException("Truncated MIDI channel event in track $trackIndex")
            val b = bytes[p++].toInt() and 0xFF
            if ((b and 0x80) != 0) {
              throw IllegalArgumentException("Unexpected status byte 0x${b.toString(16)} in data position of track $trackIndex")
            }
            b
          }

          if (cmd == 0x90 && d2 > 0) {
            val key = (ch shl 8) or d1
            active.remove(key)?.let { (sTick, sVel) ->
              if (tick > sTick) {
                notes += RawNote(sTick, tick - sTick, d1, sVel, ch)
              }
            }
            active[key] = tick to d2
          } else if (cmd == 0x80 || (cmd == 0x90 && d2 == 0)) {
            val key = (ch shl 8) or d1
            active.remove(key)?.let { (sTick, sVel) ->
              if (tick > sTick) {
                notes += RawNote(sTick, tick - sTick, d1, sVel, ch)
              }
            }
          }
        }
        else -> {
          throw IllegalArgumentException("Unsupported MIDI status byte 0x${status.toString(16)} in track $trackIndex")
        }
      }
    }

    for ((key, startInfo) in active) {
      val ch = key ushr 8
      val pitch = key and 0xFF
      val (sTick, sVel) = startInfo
      notes += RawNote(sTick, maxOf(1L, tick - sTick), pitch, sVel, ch)
    }

    notes.sortWith(compareBy<RawNote>({ it.startTick }, { -it.pitch }))
    return ParsedTrack(trackIndex, name, notes)
  }

  private fun readVlq(bytes: ByteArray, start: Int, end: Int): Pair<Int, Int> {
    var pos = start
    var value = 0
    for (count in 0 until 4) {
      if (pos >= end) throw IllegalArgumentException("Truncated VLQ in MIDI stream")
      val b = bytes[pos++].toInt() and 0xFF
      value = (value shl 7) or (b and 0x7F)
      if ((b and 0x80) == 0) return value to pos
    }
    throw IllegalArgumentException("Invalid VLQ (exceeds 4 bytes) in MIDI stream")
  }

  private fun matchesTag(bytes: ByteArray, offset: Int, c0: Char, c1: Char, c2: Char, c3: Char): Boolean =
    bytes[offset].toInt() == c0.code &&
      bytes[offset + 1].toInt() == c1.code &&
      bytes[offset + 2].toInt() == c2.code &&
      bytes[offset + 3].toInt() == c3.code

  private fun readUInt16BE(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

  private fun readUInt32BE(bytes: ByteArray, offset: Int): Long =
    ((bytes[offset].toLong() and 0xFFL) shl 24) or
      ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
      ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
      (bytes[offset + 3].toLong() and 0xFFL)

  private fun isThreeEight(timeSigs: List<TimeSigEvent>): Boolean =
    timeSigs.firstOrNull()?.let { it.numerator == 3 && it.denominator == 8 } ?: false

  private fun detectBpm(tempos: List<TempoEvent>, meter: SongMeter, threeEight: Boolean): Int {
    val first = tempos.firstOrNull() ?: return DEFAULT_BPM
    val scaled = when {
      meter == SongMeter.JIG -> first.bpm * 2.0 / 3.0
      threeEight -> first.bpm * 2.0
      else -> first.bpm
    }
    return scaled.roundToInt().coerceIn(MIN_BPM, MAX_BPM)
  }

  private fun detectGrid(
    allNotes: List<RawNote>,
    ppq: Int,
    meter: SongMeter,
    threeEight: Boolean,
  ): Pair<Int, Double> {
    if (threeEight) return 1 to (ppq / 4.0)
    val mergeGap = ppq * 0.02
    val sortedTicks = allNotes.asSequence()
      .filter { it.channel != DRUM_CHANNEL }
      .map { it.startTick }
      .sorted()
      .toList()
    if (sortedTicks.isEmpty()) return 1 to (ppq / 2.0)

    val onsets = ArrayList<Long>()
    for (t in sortedTicks) {
      if (onsets.isEmpty() || (t - onsets.last()) > mergeGap) {
        onsets += t
      }
    }
    val total = onsets.size
    val eighth = ppq / 2.0
    val sixteenth = ppq / 4.0
    val triplet = ppq / 3.0
    val offEighthThreshold = ppq * 0.075

    val offEighth = onsets.count { t ->
      val nearest = (t / eighth).roundToInt() * eighth
      abs(t - nearest) > offEighthThreshold
    }
    if (offEighth * 10 < total) return 1 to eighth

    val tol = ppq * 0.04
    var fit2 = 0
    var fit3 = 0
    for (t in onsets) {
      val near16 = abs(t - (t / sixteenth).roundToInt() * sixteenth) <= tol
      val nearTriplet = abs(t - (t / triplet).roundToInt() * triplet) <= tol
      val near8 = abs(t - (t / eighth).roundToInt() * eighth) <= tol
      if (near16) fit2++
      if (nearTriplet || near8) fit3++
    }
    return when {
      meter != SongMeter.JIG && fit3 > fit2 && fit3 * 10 >= total * 8 -> 3 to (ppq / 6.0)
      fit2 * 10 >= total * 7 -> 2 to sixteenth
      else -> 1 to eighth
    }
  }

  private fun detectMeter(timeSigs: List<TimeSigEvent>): SongMeter {
    val first = timeSigs.firstOrNull() ?: return SongMeter.COMMON
    return when (first.numerator to first.denominator) {
      3 to 4, 3 to 8 -> SongMeter.WALTZ
      6 to 8, 12 to 8 -> SongMeter.JIG
      else -> SongMeter.COMMON
    }
  }

  private fun pickMelodyTrack(tracks: List<ParsedTrack>): ParsedTrack {
    val candidates = tracks.filter { it.melodicNotes.isNotEmpty() }
    if (candidates.isEmpty()) {
      throw IllegalArgumentException("MIDI contains no playable melodic notes")
    }
    val maxCount = candidates.maxOf { it.melodicNotes.size }
    return candidates.maxBy { track ->
      val pitches = track.melodicNotes.map { it.pitch }.sorted()
      val median = pitches[pitches.size / 2]
      val density = minOf(1.0, pitches.size / maxOf(1.0, maxCount * 0.25))
      median + 12.0 * density
    }
  }

  private fun selectTwoHandNotes(
    tracks: List<ParsedTrack>,
    leftTrackIndex: Int?,
    rightTrackIndex: Int?,
    splitMidi: Int,
  ): Pair<List<RawNote>, List<RawNote>> {
    fun trackAt(idx: Int): ParsedTrack =
      tracks.firstOrNull { it.index == idx }
        ?: throw IllegalArgumentException("Track index $idx is out of range (0..${tracks.lastIndex})")

    if (leftTrackIndex != null && rightTrackIndex != null) {
      val leftTrack = trackAt(leftTrackIndex)
      val rightTrack = trackAt(rightTrackIndex)
      return if (leftTrackIndex == rightTrackIndex) {
        splitSingleTrack(leftTrack.melodicNotes, splitMidi)
      } else {
        leftTrack.melodicNotes to rightTrack.melodicNotes
      }
    }

    val candidates = tracks.filter { it.melodicNotes.isNotEmpty() }
    if (candidates.isEmpty()) {
      throw IllegalArgumentException("MIDI contains no playable melodic notes")
    }

    if (leftTrackIndex != null) {
      val leftTrack = trackAt(leftTrackIndex)
      require(leftTrack.melodicNotes.isNotEmpty()) { "Track $leftTrackIndex contains no playable melodic notes" }
      val others = candidates.filter { it.index != leftTrackIndex }
      return if (others.isNotEmpty()) {
        leftTrack.melodicNotes to pickMelodyTrack(others).melodicNotes
      } else {
        splitSingleTrack(leftTrack.melodicNotes, splitMidi)
      }
    }

    if (rightTrackIndex != null) {
      val rightTrack = trackAt(rightTrackIndex)
      require(rightTrack.melodicNotes.isNotEmpty()) { "Track $rightTrackIndex contains no playable melodic notes" }
      val others = candidates.filter { it.index != rightTrackIndex }
      return if (others.isNotEmpty()) {
        val maxOther = others.maxOf { it.melodicNotes.size }
        val leftTrack = others.minBy { track ->
          val avg = track.melodicNotes.map { it.pitch }.average()
          val densityPenalty = if (track.melodicNotes.size * 4 < maxOther) 24.0 else 0.0
          avg + densityPenalty
        }
        leftTrack.melodicNotes to rightTrack.melodicNotes
      } else {
        splitSingleTrack(rightTrack.melodicNotes, splitMidi)
      }
    }

    if (candidates.size == 1) {
      return splitSingleTrack(candidates.single().melodicNotes, splitMidi)
    }

    val namedRight = candidates.filter { track ->
      val words = nameTokens(track.name)
      words.any { it in RIGHT_HAND_TOKENS } && words.none { it in LEFT_HAND_TOKENS }
    }
    val namedLeft = candidates.filter { track ->
      val words = nameTokens(track.name)
      words.any { it in LEFT_HAND_TOKENS } && words.none { it in RIGHT_HAND_TOKENS }
    }
    if (namedLeft.isNotEmpty() && namedRight.isNotEmpty()) {
      val leftTrack = namedLeft.maxBy { it.melodicNotes.size }
      val rightTrack = namedRight.maxBy { it.melodicNotes.size }
      if (leftTrack.index != rightTrack.index) {
        return leftTrack.melodicNotes to rightTrack.melodicNotes
      }
    }

    val topTwo = candidates
      .sortedWith(compareByDescending<ParsedTrack> { it.melodicNotes.size }.thenBy { it.index })
      .take(2)
    val a = topTwo[0]
    val b = topTwo[1]
    val avgA = a.melodicNotes.map { it.pitch }.average()
    val avgB = b.melodicNotes.map { it.pitch }.average()
    return if (avgA < avgB || (avgA == avgB && a.index > b.index)) {
      a.melodicNotes to b.melodicNotes
    } else {
      b.melodicNotes to a.melodicNotes
    }
  }

  private fun splitSingleTrack(notes: List<RawNote>, splitMidi: Int): Pair<List<RawNote>, List<RawNote>> {
    require(notes.isNotEmpty()) { "Track contains no playable melodic notes" }
    val left = notes.filter { it.pitch < splitMidi }
    val right = notes.filter { it.pitch >= splitMidi }
    if (left.isNotEmpty() && right.isNotEmpty()) {
      return left to right
    }
    val sortedPitches = notes.map { it.pitch }.sorted()
    val minPitch = sortedPitches.first()
    val maxPitch = sortedPitches.last()
    if (minPitch == maxPitch) {
      throw IllegalArgumentException("Cannot split single-pitch track into two hands")
    }
    val median = sortedPitches[sortedPitches.size / 2]
    val medLeft = notes.filter { it.pitch < median }
    val medRight = notes.filter { it.pitch >= median }
    return if (medLeft.isNotEmpty() && medRight.isNotEmpty()) {
      medLeft to medRight
    } else {
      notes.filter { it.pitch <= median } to notes.filter { it.pitch > median }
    }
  }

  private fun nameTokens(name: String): Set<String> =
    NON_SLUG.split(name.lowercase(Locale.ROOT)).filterTo(HashSet()) { it.isNotEmpty() }

  private val RIGHT_HAND_TOKENS = setOf("right", "rh", "treble", "upper", "soprano", "melody")
  private val LEFT_HAND_TOKENS = setOf("left", "lh", "bass", "lower", "accomp", "accompaniment")

  private fun extractMonophonic(notes: List<RawNote>, stepTicks: Double, pickHighest: Boolean): List<QuantizedNote> {
    val nearGrid = stepTicks * SIMULTANEOUS_TOLERANCE
    // Map each grid position to (pitch, dur, gridOffset)
    val byPos = HashMap<Int, Triple<Int, Int, Double>>()
    for (note in notes) {
      if (note.channel == DRUM_CHANNEL) continue
      val pos = (note.startTick / stepTicks).roundToInt().coerceAtLeast(0)
      val dur = (note.durationTicks / stepTicks).roundToInt().coerceAtLeast(1)
      val off = abs(note.startTick - pos * stepTicks)
      val existing = byPos[pos]
      val replace = if (existing == null) {
        true
      } else {
        val (curPitch, _, curOff) = existing
        val bothSimultaneous = off <= nearGrid && curOff <= nearGrid
        when {
          bothSimultaneous -> if (pickHighest) note.pitch > curPitch else note.pitch < curPitch
          off < curOff -> true
          off > curOff -> false
          else -> if (pickHighest) note.pitch > curPitch else note.pitch < curPitch
        }
      }
      if (replace) {
        byPos[pos] = Triple(note.pitch, dur, off)
      }
    }

    val ordered = byPos.entries.sortedBy { it.key }
    val result = ArrayList<QuantizedNote>(ordered.size)
    for (i in ordered.indices) {
      val pos = ordered[i].key
      val (pitch, rawDur, _) = ordered[i].value
      val dur = if (i + 1 < ordered.size) {
        minOf(rawDur, ordered[i + 1].key - pos).coerceAtLeast(1)
      } else {
        rawDur
      }
      result += QuantizedNote(pos, dur, pitch)
    }
    return result
  }

  private fun computePickup(firstPos: Int, barEighths: Int): Int {
    val rem = firstPos % barEighths
    return if (rem == 0) 0 else barEighths - rem
  }

  private fun buildBarBounds(lastEnd: Int, barEighths: Int, pickup: Int, maxBars: Int): List<Pair<Int, Int>> {
    val rawBars = ((lastEnd + barEighths - 1) / barEighths).coerceAtLeast(1)
    val totalBars = rawBars.coerceAtMost(maxBars)
    if (pickup == 0) {
      return List(totalBars) { b -> (b * barEighths) to ((b + 1) * barEighths) }
    }
    val bounds = ArrayList<Pair<Int, Int>>(totalBars + 1)
    bounds += 0 to pickup
    var cur = pickup
    repeat(totalBars - 1) {
      bounds += cur to (cur + barEighths)
      cur += barEighths
    }
    bounds += cur to (cur + barEighths - pickup)
    return bounds
  }

  private fun chooseSingleLineShift(notes: List<QuantizedNote>): Int {
    val pitches = notes.map { it.pitch }
    val minP = pitches.min()
    val maxP = pitches.max()
    var bestShift = -minP
    var bestScore: SingleLineScore? = null

    for (shift in -maxP..(12 - minP)) {
      var outOfRange = 0
      var excessSum = 0
      var blackKeys = 0
      var low = Int.MAX_VALUE
      var high = Int.MIN_VALUE
      for (p in pitches) {
        val q = p + shift
        if (q < 0) {
          outOfRange++
          excessSum += -q
        } else if (q > 12) {
          outOfRange++
          excessSum += q - 12
        }
        if (foldToSingleLine(q) in BLACK_SEMITONES) blackKeys++
        if (q < low) low = q
        if (q > high) high = q
      }
      val modShift = shift.mod(12)
      val keyShift = minOf(modShift, 12 - modShift)
      val score = SingleLineScore(
        outOfRange = outOfRange,
        excessSum = excessSum,
        keyShift = keyShift,
        blackKeys = blackKeys,
        centerDist = abs((low + high) - 12),
        distFromMiddleC = abs(shift + 60),
      )
      if (bestScore == null || score < bestScore) {
        bestScore = score
        bestShift = shift
      }
    }
    return bestShift
  }

  private fun foldToSingleLine(semitone: Int): Int {
    var s = semitone
    while (s > 12) s -= 12
    while (s < 0) s += 12
    return s
  }

  private fun chooseTwoHandShift(leftNotes: List<QuantizedNote>, rightNotes: List<QuantizedNote>): Int {
    val leftPitches = leftNotes.map { it.pitch }
    val rightPitches = rightNotes.map { it.pitch }
    var bestShift = 0
    var bestScore: TwoHandScore? = null

    for (t in 0 until 12) {
      val leftFit = bestOctaveFit(leftPitches, t, targetMin = 0, targetMax = 11)
      val rightFit = bestOctaveFit(rightPitches, t, targetMin = 12, targetMax = 23)
      var blackKeys = 0
      for (p in leftPitches) if ((p + t).mod(12) in BLACK_SEMITONES) blackKeys++
      for (p in rightPitches) if ((p + t).mod(12) in BLACK_SEMITONES) blackKeys++
      val score = TwoHandScore(
        outOfRange = leftFit.outOfRange + rightFit.outOfRange,
        excessSum = leftFit.excessSum + rightFit.excessSum,
        keyShift = minOf(t, 12 - t),
        blackKeys = blackKeys,
        octaveGap = abs(rightFit.octaveOffset - leftFit.octaveOffset),
        centerDist = leftFit.centerDist + rightFit.centerDist,
      )
      if (bestScore == null || score < bestScore) {
        bestScore = score
        bestShift = t
      }
    }
    return bestShift
  }

  private fun bestOctaveFit(pitches: List<Int>, pitchClassShift: Int, targetMin: Int, targetMax: Int): HandOctaveFit {
    val minP = pitches.min() + pitchClassShift
    val maxP = pitches.max() + pitchClassShift
    val minK = Math.floorDiv(targetMin - maxP, 12) - 1
    val maxK = Math.floorDiv(targetMax - minP, 12) + 1
    val doubleCenter = targetMin + targetMax
    var best: HandOctaveFit? = null

    for (k in minK..maxK) {
      val delta = pitchClassShift + 12 * k
      var outOfRange = 0
      var excessSum = 0
      var low = Int.MAX_VALUE
      var high = Int.MIN_VALUE
      for (p in pitches) {
        val q = p + delta
        if (q < targetMin) {
          outOfRange++
          excessSum += targetMin - q
        } else if (q > targetMax) {
          outOfRange++
          excessSum += q - targetMax
        }
        if (q < low) low = q
        if (q > high) high = q
      }
      val fit = HandOctaveFit(
        octaveOffset = k,
        outOfRange = outOfRange,
        excessSum = excessSum,
        centerDist = abs((low + high) - doubleCenter),
      )
      if (best == null || fit < best) {
        best = fit
      }
    }
    return best!!
  }

  private fun preferFlats(semitones: List<Int>): Boolean {
    var flats = 0
    var sharps = 0
    for (s in semitones) {
      when (s) {
        1 -> { flats++; sharps++ }
        3, 8, 10 -> flats++
        6 -> sharps++
      }
    }
    return flats >= sharps
  }

  private fun formatToken(symbol: String, length: Int, defaultLen: Int): String =
    if (length == defaultLen) symbol else "$symbol$length"

  private fun formatBars(
    events: List<QuantizedNote>,
    barBounds: List<Pair<Int, Int>>,
    pitchNames: Array<String>,
    defaultLen: Int = 2,
  ): String {
    val barStrings = ArrayList<String>(barBounds.size)
    var evIdx = 0
    for ((bStart, bEnd) in barBounds) {
      val tokens = mutableListOf<String>()
      var cursor = bStart
      while (evIdx < events.size && events[evIdx].pos < bStart) evIdx++
      while (evIdx < events.size && events[evIdx].pos < bEnd) {
        val ev = events[evIdx]
        if (ev.pos > cursor) {
          tokens += formatToken("R", ev.pos - cursor, defaultLen)
          cursor = ev.pos
        }
        var dur = ev.dur
        if (evIdx + 1 < events.size) {
          dur = minOf(dur, events[evIdx + 1].pos - ev.pos)
        }
        val segDur = minOf(dur, bEnd - cursor).coerceAtLeast(1)
        tokens += formatToken(pitchNames[ev.pitch % 12] + "+".repeat(ev.pitch / 12), segDur, defaultLen)
        cursor += segDur
        evIdx++
      }
      if (cursor < bEnd) {
        tokens += formatToken("R", bEnd - cursor, defaultLen)
      }
      barStrings += tokens.joinToString(" ")
    }
    return barStrings.joinToString(" | ")
  }
}
