package com.pianoreflex.trainer

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class MidiImporterTest {

  private inner class TrackBuilder {
    private val out = ByteArrayOutputStream()

    fun vlq(value: Int) {
      require(value >= 0)
      var v = value
      val buf = IntArray(4)
      var count = 0
      buf[count++] = v and 0x7F
      v = v ushr 7
      while (v > 0) {
        buf[count++] = (v and 0x7F) or 0x80
        v = v ushr 7
      }
      for (i in count - 1 downTo 0) out.write(buf[i])
    }

    fun raw(vararg bytes: Int) {
      for (b in bytes) out.write(b and 0xFF)
    }

    fun meta(delta: Int, type: Int, data: ByteArray) {
      vlq(delta)
      out.write(0xFF)
      out.write(type and 0xFF)
      vlq(data.size)
      out.write(data)
    }

    fun trackName(name: String, delta: Int = 0) {
      meta(delta, 0x03, name.toByteArray(Charsets.UTF_8))
    }

    fun tempo(bpm: Int, delta: Int = 0) {
      val us = 60_000_000 / bpm
      meta(delta, 0x51, byteArrayOf(((us ushr 16) and 0xFF).toByte(), ((us ushr 8) and 0xFF).toByte(), (us and 0xFF).toByte()))
    }

    fun timeSig(num: Int, denPow: Int, delta: Int = 0) {
      meta(delta, 0x58, byteArrayOf(num.toByte(), denPow.toByte(), 24, 8))
    }

    fun sysex(delta: Int, payload: ByteArray) {
      vlq(delta)
      out.write(0xF0)
      vlq(payload.size)
      out.write(payload)
    }

    fun programChange(delta: Int, channel: Int, program: Int) {
      vlq(delta)
      out.write(0xC0 or (channel and 0x0F))
      out.write(program and 0x7F)
    }

    fun controlChange(delta: Int, channel: Int, controller: Int, value: Int) {
      vlq(delta)
      out.write(0xB0 or (channel and 0x0F))
      out.write(controller and 0x7F)
      out.write(value and 0x7F)
    }

    fun noteOn(delta: Int, pitch: Int, vel: Int = 90, channel: Int = 0) {
      vlq(delta)
      out.write(0x90 or (channel and 0x0F))
      out.write(pitch and 0x7F)
      out.write(vel and 0x7F)
    }

    fun noteOff(delta: Int, pitch: Int, channel: Int = 0, viaNoteOnZero: Boolean = false) {
      vlq(delta)
      out.write((if (viaNoteOnZero) 0x90 else 0x80) or (channel and 0x0F))
      out.write(pitch and 0x7F)
      out.write(0)
    }

    /** Appends (startTick, durTick, pitch, channel) events in sorted delta order. */
    fun notes(events: List<NoteSpec>, useNoteOnZero: Boolean = false) {
      data class MidiMsg(val tick: Int, val order: Int, val pitch: Int, val vel: Int, val ch: Int)
      val msgs = mutableListOf<MidiMsg>()
      for (n in events) {
        msgs += MidiMsg(n.startTick, 1, n.pitch, n.velocity, n.channel)
        msgs += MidiMsg(n.startTick + n.durTick, 0, n.pitch, 0, n.channel)
      }
      msgs.sortWith(compareBy<MidiMsg>({ it.tick }, { it.order }, { it.pitch }))
      var lastTick = 0
      for (m in msgs) {
        val delta = m.tick - lastTick
        lastTick = m.tick
        if (m.vel > 0) noteOn(delta, m.pitch, m.vel, m.ch)
        else noteOff(delta, m.pitch, m.ch, viaNoteOnZero = useNoteOnZero)
      }
    }

    fun endOfTrack(delta: Int = 0) {
      meta(delta, 0x2F, ByteArray(0))
    }

    fun buildChunk(): ByteArray {
      val body = out.toByteArray()
      val chunk = ByteArrayOutputStream(8 + body.size)
      chunk.write("MTrk".toByteArray(Charsets.US_ASCII))
      writeUInt32(chunk, body.size)
      chunk.write(body)
      return chunk.toByteArray()
    }
  }

  private data class NoteSpec(val startTick: Int, val durTick: Int, val pitch: Int, val channel: Int = 0, val velocity: Int = 90)

  private fun writeUInt16(out: ByteArrayOutputStream, v: Int) {
    out.write((v ushr 8) and 0xFF)
    out.write(v and 0xFF)
  }

  private fun writeUInt32(out: ByteArrayOutputStream, v: Int) {
    out.write((v ushr 24) and 0xFF)
    out.write((v ushr 16) and 0xFF)
    out.write((v ushr 8) and 0xFF)
    out.write(v and 0xFF)
  }

  private fun buildMidi(format: Int, ppq: Int, vararg tracks: TrackBuilder.() -> Unit): ByteArray {
    val out = ByteArrayOutputStream()
    out.write("MThd".toByteArray(Charsets.US_ASCII))
    writeUInt32(out, 6)
    writeUInt16(out, format)
    writeUInt16(out, tracks.size)
    writeUInt16(out, ppq)
    for (block in tracks) {
      val tb = TrackBuilder()
      tb.block()
      out.write(tb.buildChunk())
    }
    return out.toByteArray()
  }

  private fun assertPerfectRun(chart: SongChart, baseMidi: Int = 48) {
    for (pace in SongPace.values()) {
      val run = SongRun(chart, baseMidi, pace.bpm(chart), 1_000L, waits = pace.waits)
      for ((i, note) in chart.notes.withIndex()) {
        assertEquals(
          "${chart.title} ($pace) note $i",
          SongRun.Mark.PERFECT,
          run.press(baseMidi + note.semitone, run.due[i]),
        )
      }
      assertEquals(chart.notes.size, run.perfect)
      assertEquals(chart.notes.size, run.matched)
      assertEquals(0, run.extra)
      assertEquals(3, run.stars)
    }
  }

  @Test fun originalRangePreservesTheKeyboardExtremesAndTheHandSplitThroughStorage() {
    val midi = buildMidi(1, 480, {
      notes(listOf(NoteSpec(0, 480, 21), NoteSpec(480, 480, 52)))
      endOfTrack()
    }, {
      notes(listOf(NoteSpec(0, 480, 108), NoteSpec(480, 480, 64)))
      endOfTrack()
    })
    val saved = MidiImporter.importTwoHands(midi, "user-wide", "Wide", keepRange = true)
    val restored = UserSongStore.deserialize(UserSongStore.serialize(saved))!!
    assertEquals(saved, restored)
    val chart = restored.toSongChart()
    val base = chart.originalBase!!
    assertEquals(listOf(21, 108, 52, 64), chart.notes.map { base + it.semitone })
    assertTrue(chart.notes.all { it.hand == chart.laneHand(it.semitone) })
    assertPerfectRun(chart, base)
    assertTrue(SongKeyboard.fits(chart, 21..108))
    assertFalse(SongKeyboard.fits(chart, 22..109))
    assertFalse(SongKeyboard.fits(chart, 28..103))
    val single = MidiImporter.importSingleLine(midi, "user-high", "High", trackIndex = 1, keepRange = true).toSongChart()
    assertEquals(listOf(108, 64), single.notes.map { single.originalBase!! + it.semitone })
    assertFalse(SongKeyboard.fits(single, SongKeyboard.virtual))
  }

  @Test fun inspectReadsTempoTimeSignaturesTrackNamesAndRanges() {
    val ppq = 480
    val common = buildMidi(
      format = 1,
      ppq = ppq,
      {
        trackName("Tempo Map")
        tempo(128)
        timeSig(4, 2) // 4/4
        endOfTrack()
      },
      {
        trackName("Piano Right")
        programChange(0, 0, 0)
        sysex(0, byteArrayOf(0x7E, 0x7F, 0x09, 0x01, 0xF7.toByte()))
        notes(
          listOf(
            NoteSpec(0, ppq, 64),
            NoteSpec(ppq, ppq, 67),
            NoteSpec(2 * ppq, ppq, 72),
          )
        )
        endOfTrack()
      },
      {
        trackName("Piano Left")
        notes(
          listOf(
            NoteSpec(0, 2 * ppq, 48),
            NoteSpec(2 * ppq, 2 * ppq, 55),
          )
        )
        endOfTrack()
      },
      {
        trackName("Drums")
        notes(listOf(NoteSpec(0, ppq, 36, channel = 9), NoteSpec(ppq, ppq, 38, channel = 9)))
        endOfTrack()
      },
    )

    val summary = MidiImporter.inspect(common)
    assertEquals(1, summary.format)
    assertEquals(ppq, summary.ppq)
    assertEquals(128, summary.bpm)
    assertEquals(SongMeter.COMMON, summary.meter)
    assertEquals(2, summary.tracks.size)
    assertEquals(MidiImporter.TrackInfo(1, "Piano Right", 3, 64, 72), summary.tracks[0])
    assertEquals(MidiImporter.TrackInfo(2, "Piano Left", 2, 48, 55), summary.tracks[1])

    // 3/4 WALTZ with default BPM when no tempo meta event is present.
    val waltz = buildMidi(format = 0, ppq = 240, {
      trackName("Waltz")
      timeSig(3, 2)
      notes(listOf(NoteSpec(0, 240, 60), NoteSpec(240, 240, 64), NoteSpec(480, 240, 67)))
      endOfTrack()
    })
    val waltzSummary = MidiImporter.inspect(waltz)
    assertEquals(0, waltzSummary.format)
    assertEquals(MidiImporter.DEFAULT_BPM, waltzSummary.bpm)
    assertEquals(SongMeter.WALTZ, waltzSummary.meter)
    assertEquals(listOf(MidiImporter.TrackInfo(0, "Waltz", 3, 60, 67)), waltzSummary.tracks)

    // 6/8 JIG with tempo clamping at both extremes.
    val fastJig = buildMidi(format = 0, ppq = 480, {
      tempo(320)
      timeSig(6, 3) // 6/8
      notes(listOf(NoteSpec(0, 240, 62)))
      endOfTrack()
    })
    val fastSummary = MidiImporter.inspect(fastJig)
    assertEquals(MidiImporter.MAX_BPM, fastSummary.bpm)
    assertEquals(SongMeter.JIG, fastSummary.meter)

    val slowJig = buildMidi(format = 0, ppq = 480, {
      tempo(18)
      timeSig(6, 3)
      notes(listOf(NoteSpec(0, 240, 62)))
      endOfTrack()
    })
    assertEquals(MidiImporter.MIN_BPM, MidiImporter.inspect(slowJig).bpm)
  }

  @Test fun singleLineImportPlaysCleanlyThroughSongRunWithRunningStatusAndChordReduction() {
    val ppq = 480
    val eighth = ppq / 2
    // Format 0 with running status (0x90 vel > 0 and 0x90 vel == 0) + simultaneous triad on beat 1.
    // Melody: E4 (with C4 & G3 below it -> picks E4), D4, C4, D4 | E4, E4, E4(half)
    val bytes = buildMidi(format = 0, ppq = ppq, {
      trackName("Melody")
      tempo(104)
      timeSig(4, 2)
      controlChange(0, 0, 64, 127)
      // Beat 1 chord via running status: C4(60) + G3(55) + E4(64) simultaneously at tick 0.
      noteOn(0, 60, 80)
      raw(0, 55, 80) // running status Note On
      raw(0, 64, 95) // highest note = E4
      // End all three via running status Note On velocity 0 at tick = ppq.
      vlq(ppq); raw(60, 0)
      raw(0, 55, 0)
      raw(0, 64, 0)
      // D4 (quarter)
      raw(0, 62, 90); vlq(ppq); raw(62, 0)
      // C4 (quarter)
      raw(0, 60, 90); vlq(ppq); raw(60, 0)
      // D4 (quarter)
      raw(0, 62, 90); vlq(ppq); raw(62, 0)
      // Bar 2: E4 (quarter), E4 (quarter), E4 (half)
      raw(0, 64, 90); vlq(ppq); raw(64, 0)
      raw(0, 64, 90); vlq(ppq); raw(64, 0)
      raw(0, 64, 90); vlq(2 * ppq); raw(64, 0)
      endOfTrack()
    })

    val id = MidiImporter.makeId("Mary Demo", bytes)
    val imported = MidiImporter.importSingleLine(bytes, id = id, title = "Mary Demo", composer = "Traditional")
    assertFalse(imported.twoHands)
    assertEquals(104, imported.bpm)
    assertEquals(SongMeter.COMMON, imported.meter)
    assertEquals(0, imported.pickup)

    val chart = imported.toSongChart()
    assertEquals(0, chart.eighths % chart.meter.eighths)
    assertEquals(16, chart.eighths)
    assertEquals(listOf(4, 2, 0, 2, 4, 4, 4), chart.notes.map { it.semitone })
    assertEquals(listOf(0, 2, 4, 6, 8, 10, 12), chart.notes.map { it.eighth })
    assertEquals(listOf(2, 2, 2, 2, 2, 2, 4), chart.notes.map { it.length })
    assertTrue(chart.notes.all { it.semitone in 0..12 })
    assertEquals(eighth * 2, ppq)
    assertPerfectRun(chart, baseMidi = 60)
  }

  @Test fun singleLineImportTrimsLeadingBarsPreservesPickupAndRespectsMaxBars() {
    val ppq = 480
    val eighth = ppq / 2
    // 3/4 waltz (6 eighths/bar): 2 full silent bars (12 eighths) + beat 1-2 silent (4 eighths),
    // so first note starts at eighth 16 -> pickup = 6 - (16 % 6) = 2 eighths!
    // Followed by 5 more full bars so we can also test maxBars truncation.
    val specs = mutableListOf<NoteSpec>()
    specs += NoteSpec(16 * eighth, 2 * eighth, 67) // pickup G4
    for (bar in 0 until 6) {
      val barStart = (18 + bar * 6) * eighth
      specs += NoteSpec(barStart, 2 * eighth, 60)
      specs += NoteSpec(barStart + 2 * eighth, 2 * eighth, 64)
      specs += NoteSpec(barStart + 4 * eighth, 2 * eighth, 67)
    }
    val bytes = buildMidi(format = 0, ppq = ppq, {
      tempo(96)
      timeSig(3, 2) // 3/4 WALTZ
      notes(specs)
      endOfTrack()
    })

    val full = MidiImporter.importSingleLine(bytes, id = "user-waltz-12345678", title = "Waltz Pickup")
    assertEquals(SongMeter.WALTZ, full.meter)
    assertEquals(2, full.pickup)
    val fullChart = full.toSongChart()
    assertEquals(0, fullChart.notes.first().eighth)
    assertEquals(0, fullChart.eighths % fullChart.meter.eighths)
    assertPerfectRun(fullChart)

    // Capping to maxBars = 3 keeps total bars == 3 cleanly with valid pickup + complementary final bar.
    val capped = MidiImporter.importSingleLine(bytes, id = "user-waltz-cap-12345678", title = "Waltz Capped", maxBars = 3)
    val cappedChart = capped.toSongChart()
    assertEquals(3 * SongMeter.WALTZ.eighths, cappedChart.eighths)
    assertEquals(1..3, cappedChart.bars)
    assertPerfectRun(cappedChart)
  }

  @Test fun format1TwoTrackImportPreservesHarmonyMapsOctavesAndPlaysEitherHand() {
    val ppq = 480
    // Track 0: tempo/time sig, Track 1: Right hand (G major, G4..D5), Track 2: Left hand (G3..D4).
    // Notice G4..D5 crosses C5 so both hands transpose together cleanly while keeping exact harmony!
    val rhSpecs = listOf(
      NoteSpec(0, ppq, 71),       // B4
      NoteSpec(ppq, ppq, 71),     // B4
      NoteSpec(2 * ppq, ppq, 72), // C5
      NoteSpec(3 * ppq, ppq, 74), // D5
      NoteSpec(4 * ppq, ppq, 74), // D5
      NoteSpec(5 * ppq, ppq, 72), // C5
      NoteSpec(6 * ppq, ppq, 71), // B4
      NoteSpec(7 * ppq, ppq, 69), // A4
    )
    // Include bass chords (root + fifth) on beats 1 and 3 to verify LH picks the bass root.
    val lhSpecs = listOf(
      NoteSpec(0, 2 * ppq, 55),       // G3 (root)
      NoteSpec(0, 2 * ppq, 62),       // D4 (fifth, simultaneous)
      NoteSpec(2 * ppq, 2 * ppq, 62), // D4
      NoteSpec(4 * ppq, 2 * ppq, 55), // G3
      NoteSpec(6 * ppq, 2 * ppq, 62), // D4
    )
    val bytes = buildMidi(
      format = 1,
      ppq = ppq,
      {
        trackName("Meta")
        tempo(92)
        timeSig(4, 2)
        endOfTrack()
      },
      {
        trackName("Treble")
        notes(rhSpecs, useNoteOnZero = true)
        endOfTrack()
      },
      {
        trackName("Bass")
        notes(lhSpecs)
        endOfTrack()
      },
    )

    val imported = MidiImporter.importTwoHands(bytes, id = "user-duet-a1b2c3d4", title = "G Major Duet")
    assertTrue(imported.twoHands)
    assertEquals(92, imported.bpm)
    assertEquals(SongMeter.COMMON, imported.meter)
    assertTrue(imported.leftBars.isNotEmpty() && imported.rightBars.isNotEmpty())

    val chart = imported.toSongChart()
    assertTrue(chart.twoHands)
    assertEquals(16, chart.eighths)
    val leftNotes = chart.notes.filter { it.hand == NoteHand.LEFT }
    val rightNotes = chart.notes.filter { it.hand == NoteHand.RIGHT }
    assertEquals(4, leftNotes.size)
    assertEquals(8, rightNotes.size)
    assertTrue(leftNotes.all { it.semitone in 0..11 })
    assertTrue(rightNotes.all { it.semitone in 12..23 })

    // Verify relative harmony at every simultaneous onset matches the original MIDI intervals mod 12!
    // Beat 1 (eighth 0): B4(71) - G3(55) = 16 -> 4 mod 12 (major 3rd)
    assertEquals((71 - 55).mod(12), (rightNotes[0].semitone - leftNotes[0].semitone).mod(12))
    // Beat 3 (eighth 4): C5(72) - D4(62) = 10 -> 10 mod 12 (minor 7th)
    assertEquals((72 - 62).mod(12), (rightNotes[2].semitone - leftNotes[1].semitone).mod(12))
    // Bar 2 beat 1 (eighth 8): D5(74) - G3(55) = 19 -> 7 mod 12 (perfect 5th)
    assertEquals((74 - 55).mod(12), (rightNotes[4].semitone - leftNotes[2].semitone).mod(12))
    // Bar 2 beat 3 (eighth 12): B4(71) - D4(62) = 9 -> 9 mod 12 (major 6th)
    assertEquals((71 - 62).mod(12), (rightNotes[6].semitone - leftNotes[3].semitone).mod(12))

    // Plays cleanly hands-together AND left-only / right-only with partner accompaniment.
    assertPerfectRun(chart, baseMidi = 48)
    for (hand in listOf(NoteHand.LEFT, NoteHand.RIGHT)) {
      val singleHand = chart.forPlayer(hand)
      assertEquals(chart.eighths, singleHand.eighths)
      assertEquals(chart.notes.filter { it.hand == hand }, singleHand.notes)
      assertPerfectRun(singleHand, baseMidi = 48)
      val accompanyRun = SongRun(singleHand, 48, chart.bpm, 0L)
      for (partnerNote in chart.notes.filter { it.hand != hand }) {
        val at = accompanyRun.firstBeat + accompanyRun.timeFor(partnerNote.eighth)
        assertEquals(48 + partnerNote.semitone, accompanyRun.partnerMidi(at))
      }
    }
  }

  @Test fun format0SingleTrackAutoSplitsAroundMiddleCAndFallsBackToMedian() {
    val ppq = 480
    // Single-track Format 0 with LH below 60 (C3=48, G3=55) and RH >= 60 (C4=60, E4=64, G4=67).
    val mixed = buildMidi(format = 0, ppq = ppq, {
      trackName("Grand Piano")
      tempo(100)
      timeSig(4, 2)
      notes(
        listOf(
          NoteSpec(0, 2 * ppq, 48),       // LH C3
          NoteSpec(0, ppq, 64),           // RH E4
          NoteSpec(ppq, ppq, 67),         // RH G4
          NoteSpec(2 * ppq, 2 * ppq, 55), // LH G3
          NoteSpec(2 * ppq, ppq, 60),     // RH C4
          NoteSpec(3 * ppq, ppq, 64),     // RH E4
        )
      )
      endOfTrack()
    })

    val splitChart = MidiImporter.importTwoHands(mixed, id = "user-split-11223344", title = "Auto Split").toSongChart()
    assertTrue(splitChart.twoHands)
    val left = splitChart.notes.filter { it.hand == NoteHand.LEFT }
    val right = splitChart.notes.filter { it.hand == NoteHand.RIGHT }
    assertEquals(listOf(0, 7), left.map { it.semitone })
    assertEquals(listOf(16, 19, 12, 16), right.map { it.semitone })
    assertPerfectRun(splitChart)

    // All notes strictly above middle C (62..76): must fall back to median pitch cleanly.
    val allHigh = buildMidi(format = 0, ppq = ppq, {
      tempo(110)
      notes(
        listOf(
          NoteSpec(0, ppq, 62),
          NoteSpec(0, ppq, 74),
          NoteSpec(ppq, ppq, 65),
          NoteSpec(ppq, ppq, 76),
          NoteSpec(2 * ppq, 2 * ppq, 62),
          NoteSpec(2 * ppq, 2 * ppq, 74),
        )
      )
      endOfTrack()
    })
    val highChart = MidiImporter.importTwoHands(allHigh, id = "user-high-split-12345678", title = "High Split").toSongChart()
    assertTrue(highChart.notes.any { it.hand == NoteHand.LEFT })
    assertTrue(highChart.notes.any { it.hand == NoteHand.RIGHT })
    assertTrue(highChart.notes.filter { it.hand == NoteHand.LEFT }.all { it.semitone in 0..11 })
    assertTrue(highChart.notes.filter { it.hand == NoteHand.RIGHT }.all { it.semitone in 12..23 })
    assertPerfectRun(highChart)
  }

  @Test fun transpositionAndOctaveFoldingHandleOutOfRangeOutliersCleanly() {
    val ppq = 480
    // Single-line melody with 3-octave span (C2=36, E4=64, G4=67, C6=84, D#7=99).
    val wideSingle = buildMidi(format = 0, ppq = ppq, {
      tempo(100)
      notes(
        listOf(
          NoteSpec(0, ppq, 60),
          NoteSpec(ppq, ppq, 64),
          NoteSpec(2 * ppq, ppq, 67),
          NoteSpec(3 * ppq, ppq, 84),  // outlier high C
          NoteSpec(4 * ppq, ppq, 36),  // outlier low C
          NoteSpec(5 * ppq, ppq, 99),  // outlier D#7
          NoteSpec(6 * ppq, 2 * ppq, 60),
        )
      )
      endOfTrack()
    })
    val singleChart = MidiImporter.importSingleLine(wideSingle, id = "user-wide-12345678", title = "Wide Single").toSongChart()
    assertTrue(singleChart.notes.all { it.semitone in 0..12 })
    // C4..G4 anchors pure octave shift (-60); 84 folds to 12 (C+), 36 folds to 0 (C), 99 folds to 3 (Eb/D#).
    assertEquals(listOf(0, 4, 7, 12, 0, 3, 0), singleChart.notes.map { it.semitone })
    assertPerfectRun(singleChart)

    // Two-hand with wide outliers in both hands: LH (36, 55, 79) and RH (60, 64, 96).
    val wideTwo = buildMidi(
      format = 1,
      ppq = ppq,
      {
        notes(listOf(NoteSpec(0, ppq, 60), NoteSpec(ppq, ppq, 64), NoteSpec(2 * ppq, 2 * ppq, 96)))
        endOfTrack()
      },
      {
        notes(listOf(NoteSpec(0, ppq, 36), NoteSpec(ppq, ppq, 55), NoteSpec(2 * ppq, 2 * ppq, 79)))
        endOfTrack()
      },
    )
    val twoChart = MidiImporter.importTwoHands(wideTwo, id = "user-wide-two-12345678", title = "Wide Two Hands").toSongChart()
    val lh = twoChart.notes.filter { it.hand == NoteHand.LEFT }
    val rh = twoChart.notes.filter { it.hand == NoteHand.RIGHT }
    assertTrue(lh.all { it.semitone in 0..11 })
    assertTrue(rh.all { it.semitone in 12..23 })
    // Relative pitch-class intervals preserved at every beat despite extreme octave outliers!
    assertEquals((60 - 36).mod(12), (rh[0].semitone - lh[0].semitone).mod(12))
    assertEquals((64 - 55).mod(12), (rh[1].semitone - lh[1].semitone).mod(12))
    assertEquals((96 - 79).mod(12), (rh[2].semitone - lh[2].semitone).mod(12))
    assertPerfectRun(twoChart)
  }

  @Test fun explicitTrackIndicesAndDelayedLeftHandEntranceWorkCleanly() {
    val ppq = 480
    val bytes = buildMidi(
      format = 1,
      ppq = ppq,
      {
        trackName("Lead")
        notes(listOf(NoteSpec(0, ppq, 64), NoteSpec(ppq, ppq, 65), NoteSpec(2 * ppq, 2 * ppq, 67), NoteSpec(4 * ppq, 4 * ppq, 60)))
        endOfTrack()
      },
      {
        trackName("Delayed Bass")
        // Enters on bar 2 (4 quarter notes in).
        notes(listOf(NoteSpec(4 * ppq, 2 * ppq, 48), NoteSpec(6 * ppq, 2 * ppq, 55)))
        endOfTrack()
      },
    )

    // Explicit track selection in single-line mode picks track 1 (Delayed Bass).
    val bassOnly = MidiImporter.importSingleLine(bytes, id = "user-bass-12345678", title = "Bass", trackIndex = 1).toSongChart()
    assertEquals(listOf(0, 7), bassOnly.notes.map { it.semitone })
    assertEquals(0, bassOnly.notes.first().eighth) // leading silent bar trimmed!

    // Explicit left/right tracks in two-hand mode keep delayed LH entrance in bar 2.
    val duet = MidiImporter.importTwoHands(
      bytes,
      id = "user-canon-12345678",
      title = "Delayed Entry",
      leftTrackIndex = 1,
      rightTrackIndex = 0,
    ).toSongChart()
    assertEquals(16, duet.eighths)
    assertEquals(0, duet.notes.first().eighth)
    assertEquals(8, duet.notes.first { it.hand == NoteHand.LEFT }.eighth)
    assertPerfectRun(duet)
  }

  @Test fun makeIdProducesValidDeterministicIds() {
    val idPattern = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")
    val a = byteArrayOf(1, 2, 3, 4)
    val b = byteArrayOf(1, 2, 3, 5)

    val id1 = MidiImporter.makeId("Für Elise (Op. 59)!", a)
    val id2 = MidiImporter.makeId("Für Elise (Op. 59)!", a)
    val id3 = MidiImporter.makeId("Für Elise (Op. 59)!", b)
    val idEmoji = MidiImporter.makeId("🎹🎵 日本語", a)
    val idBlank = MidiImporter.makeId("   ---   ", a)

    assertEquals(id1, id2)
    assertNotEquals(id1, id3)
    assertTrue(id1, id1.startsWith("user-fur-elise-op-59-"))
    for (id in listOf(id1, id3, idEmoji, idBlank)) {
      assertTrue("Expected valid SongChart ID, got $id", idPattern.matches(id))
      assertTrue("Expected user- prefix, got $id", id.startsWith("user-"))
    }
  }

  @Test fun malformedEmptyTruncatedAndSmpteMidiFilesFailCleanly() {
    // Empty file
    assertThrows(IllegalArgumentException::class.java) { MidiImporter.inspect(ByteArray(0)) }

    // Too short
    assertThrows(IllegalArgumentException::class.java) { MidiImporter.inspect(byteArrayOf(0x4D, 0x54, 0x68, 0x64)) }

    // Bad magic header
    val badMagic = "RIFF\u0000\u0000\u0000\u0006\u0000\u0000\u0000\u0001\u0001\u00E0".toByteArray(Charsets.ISO_8859_1)
    assertThrows(IllegalArgumentException::class.java) { MidiImporter.inspect(badMagic) }

    // SMPTE negative time division (bit 15 set: 0xE728)
    val smpte = buildMidi(format = 0, ppq = 0xE728, { endOfTrack() })
    val smpteErr = assertThrows(IllegalArgumentException::class.java) { MidiImporter.inspect(smpte) }
    assertTrue(smpteErr.message, smpteErr.message!!.contains("SMPTE"))

    // Zero PPQ
    val zeroPpq = buildMidi(format = 0, ppq = 0, { endOfTrack() })
    assertThrows(IllegalArgumentException::class.java) { MidiImporter.inspect(zeroPpq) }

    // Unsupported Format 2
    val fmt2 = buildMidi(format = 2, ppq = 480, { endOfTrack() })
    assertThrows(IllegalArgumentException::class.java) { MidiImporter.inspect(fmt2) }

    // Truncated track payload
    val valid = buildMidi(format = 0, ppq = 480, {
      notes(listOf(NoteSpec(0, 480, 60), NoteSpec(480, 480, 64)))
      endOfTrack()
    })
    assertThrows(IllegalArgumentException::class.java) {
      MidiImporter.inspect(valid.copyOf(valid.size - 5))
    }

    // Corrupt MTrk header tag
    val badTrack = valid.copyOf()
    badTrack[14] = 'X'.code.toByte()
    assertThrows(IllegalArgumentException::class.java) { MidiImporter.inspect(badTrack) }

    // Valid MIDI with only drum notes fails cleanly on import
    val drumsOnly = buildMidi(format = 0, ppq = 480, {
      notes(listOf(NoteSpec(0, 480, 36, channel = 9)))
      endOfTrack()
    })
    assertTrue(MidiImporter.inspect(drumsOnly).tracks.isEmpty())
    assertThrows(IllegalArgumentException::class.java) {
      MidiImporter.importSingleLine(drumsOnly, id = "user-drums-12345678", title = "Drums")
    }

    // Single-pitch track cannot auto-split into two hands
    val onePitch = buildMidi(format = 0, ppq = 480, {
      notes(listOf(NoteSpec(0, 480, 60), NoteSpec(480, 480, 60)))
      endOfTrack()
    })
    assertThrows(IllegalArgumentException::class.java) {
      MidiImporter.importTwoHands(onePitch, id = "user-mono-12345678", title = "Monotone")
    }

    // Out-of-range track index
    assertThrows(IllegalArgumentException::class.java) {
      MidiImporter.importSingleLine(valid, id = "user-oob-12345678", title = "OOB", trackIndex = 9)
    }
  }

  @Test fun barlineCrossingOverlappingNotesUnclosedEndAndMultiPartSplitWorkCleanly() {
    val ppq = 480
    val eighth = ppq / 2
    // 8-bar piece with notes crossing barlines, overlapping consecutive notes, and an unclosed final note.
    val bytes = buildMidi(format = 0, ppq = ppq, {
      tempo(112)
      timeSig(4, 2)
      // Bar 1: C4 at 0 (overlaps into D4 at 2), D4 at 2, E4 at 6 held for 4 eighths (crosses barline into bar 2!).
      noteOn(0, 60)
      noteOn(2 * eighth, 62) // starts while C4 is still held
      noteOff(eighth, 60)
      noteOff(eighth, 62)
      noteOn(2 * eighth, 64) // tick = 6 * eighth
      noteOff(4 * eighth, 64) // crosses barline to 10 * eighth
      // Fill bars 2..8 so the song has 8 bars and splits into 2 four-bar parts.
      var cursor = 10 * eighth
      val targets = listOf(10, 12, 16, 20, 24, 28, 32, 36, 40, 44, 48, 52, 56, 60)
      for ((idx, posEighth) in targets.withIndex()) {
        val targetTick = posEighth * eighth
        val pitch = 60 + listOf(0, 2, 4, 5, 7)[idx % 5]
        noteOn(targetTick - cursor, pitch)
        cursor = targetTick
        if (idx < targets.lastIndex) {
          noteOff(2 * eighth, pitch)
          cursor += 2 * eighth
        }
        // Leave the very last note unclosed (no Note Off before End of Track)!
      }
      endOfTrack(2 * eighth)
    })

    val imported = MidiImporter.importSingleLine(bytes, id = "user-eight-bars-12345678", title = "Eight Bars")
    val chart = imported.toSongChart()
    assertEquals(1..8, chart.bars)
    assertEquals(2, chart.parts.size)
    // Verify no overlapping notes anywhere in the chart.
    for (i in 0 until chart.notes.lastIndex) {
      val cur = chart.notes[i]
      val next = chart.notes[i + 1]
      assertTrue("Notes $i and ${i + 1} overlap", cur.eighth + cur.length <= next.eighth)
    }
    assertPerfectRun(chart)
    for (part in chart.parts) assertPerfectRun(part)
  }

  @Test fun jigTwoHandWithPickupAndEndToEndStoreRoundTrip() {
    val ppq = 480
    val eighth = ppq / 2
    // 6/8 jig (6 eighths/bar): RH starts on eighth 5 (1-eighth pickup!), LH enters on downbeat (eighth 6).
    val bytes = buildMidi(
      format = 1,
      ppq = ppq,
      {
        tempo(84)
        timeSig(6, 3) // 6/8 JIG
        endOfTrack()
      },
      {
        trackName("RH")
        notes(
          listOf(
            NoteSpec(5 * eighth, eighth, 62),      // pickup D4
            NoteSpec(6 * eighth, 3 * eighth, 65),  // F4 dotted quarter
            NoteSpec(9 * eighth, 3 * eighth, 67),  // G4 dotted quarter
            NoteSpec(12 * eighth, 5 * eighth, 62), // D4 ending
          )
        )
        endOfTrack()
      },
      {
        trackName("LH")
        notes(
          listOf(
            NoteSpec(6 * eighth, 3 * eighth, 50),  // D3
            NoteSpec(9 * eighth, 3 * eighth, 57),  // A3
            NoteSpec(12 * eighth, 5 * eighth, 50), // D3
          )
        )
        endOfTrack()
      },
    )

    val id = MidiImporter.makeId("Jig Duet", bytes)
    val imported = MidiImporter.importTwoHands(bytes, id = id, title = "Jig Duet")
    assertEquals(SongMeter.JIG, imported.meter)
    assertEquals(1, imported.pickup)
    assertTrue(imported.twoHands)

    val chart = imported.toSongChart()
    assertEquals(12, chart.eighths)
    assertEquals(0, chart.notes.first().eighth)
    assertEquals(1, chart.notes.first { it.hand == NoteHand.LEFT }.eighth)
    assertPerfectRun(chart)
  }

  @Test fun jigBpmConvertsFromQuarterToDottedQuarterTempo() {
    val jig = buildMidi(format = 0, ppq = 480, {
      tempo(120)
      timeSig(6, 3) // 6/8
      notes(listOf(NoteSpec(0, 240, 60), NoteSpec(240, 240, 64), NoteSpec(480, 240, 67)))
      endOfTrack()
    })
    val summary = MidiImporter.inspect(jig)
    assertEquals(SongMeter.JIG, summary.meter)
    assertEquals(80, summary.bpm)
    val imported = MidiImporter.importSingleLine(jig, id = "user-jig-bpm-12345678", title = "Jig BPM")
    assertEquals(80, imported.bpm)
    assertPerfectRun(imported.toSongChart())
  }

  @Test fun autoDetectsTripletSixteenthAndThreeEightGrids() {
    val ppq = 480
    // 4/4 triplet eighths (Moonlight Sonata style: 3 notes per quarter beat at 0, 160, 320 ticks).
    val triplet = buildMidi(format = 0, ppq = ppq, {
      tempo(54)
      timeSig(4, 2)
      val specs = mutableListOf<NoteSpec>()
      for (beat in 0 until 4) {
        val base = beat * ppq
        specs += NoteSpec(base, 160, 56)           // G#3
        specs += NoteSpec(base + 160, 160, 61)     // C#4
        specs += NoteSpec(base + 320, 160, 64)     // E4
      }
      notes(specs)
      endOfTrack()
    })
    val tripletChart = MidiImporter.importSingleLine(triplet, id = "user-triplet-12345678", title = "Triplet Test")
    assertEquals(3, tripletChart.subdivision)
    val tripletSong = tripletChart.toSongChart()
    assertEquals(3, tripletSong.subdivision)
    assertEquals(12, tripletSong.notes.size)
    assertPerfectRun(tripletSong)

    // 4/4 sixteenth notes (step = ppq / 4 = 120 ticks).
    val sixteenths = buildMidi(format = 0, ppq = ppq, {
      tempo(92)
      timeSig(4, 2)
      val pitches = listOf(60, 62, 64, 65, 67, 65, 64, 62, 60, 64, 67, 72, 67, 64, 62, 60)
      notes(pitches.mapIndexed { i, p -> NoteSpec(i * 120, 120, p) })
      endOfTrack()
    })
    val sixteenthChart = MidiImporter.importSingleLine(sixteenths, id = "user-sixteenth-12345678", title = "Sixteenth Test")
    assertEquals(2, sixteenthChart.subdivision)
    val sixteenthSong = sixteenthChart.toSongChart()
    assertEquals(2, sixteenthSong.subdivision)
    assertEquals(16, sixteenthSong.notes.size)
    assertPerfectRun(sixteenthSong)

    // 3/8 (Für Elise style: 6 sixteenth notes per bar, tempo doubled to quarter-eighth WALTZ pulse).
    val threeEight = buildMidi(format = 0, ppq = ppq, {
      tempo(72)
      timeSig(3, 3) // 3/8
      val pitches = listOf(76, 75, 76, 75, 76, 71)
      notes(pitches.mapIndexed { i, p -> NoteSpec(i * 120, 120, p) })
      endOfTrack()
    })
    val threeEightChart = MidiImporter.importSingleLine(threeEight, id = "user-three-eight-12345678", title = "Three Eight Test")
    assertEquals(SongMeter.WALTZ, threeEightChart.meter)
    assertEquals(1, threeEightChart.subdivision)
    assertEquals(144, threeEightChart.bpm)
    val threeEightSong = threeEightChart.toSongChart()
    assertEquals(6, threeEightSong.notes.size)
    assertPerfectRun(threeEightSong)
  }

  @Test fun namedLeftAndRightTracksBeatDenserAccompanimentInAutoSelection() {
    val ppq = 480
    val bytes = buildMidi(
      format = 1,
      ppq = ppq,
      {
        trackName("Strings Pad")
        // More notes than either piano track so naive top-two-by-count would pick this wrong track.
        notes((0 until 16).map { i -> NoteSpec(i * (ppq / 2), ppq / 2, 65) })
        endOfTrack()
      },
      {
        trackName("Piano Right")
        notes(listOf(NoteSpec(0, ppq, 64), NoteSpec(ppq, ppq, 67), NoteSpec(2 * ppq, 2 * ppq, 72)))
        endOfTrack()
      },
      {
        trackName("Piano Left")
        notes(listOf(NoteSpec(0, 2 * ppq, 48), NoteSpec(2 * ppq, 2 * ppq, 55)))
        endOfTrack()
      },
    )
    val imported = MidiImporter.importTwoHands(bytes, id = "user-named-hands-12345678", title = "Named Hands")
    val chart = imported.toSongChart()
    assertEquals(2, chart.notes.count { it.hand == NoteHand.LEFT })
    assertEquals(3, chart.notes.count { it.hand == NoteHand.RIGHT })
    assertEquals(listOf(0, 7), chart.notes.filter { it.hand == NoteHand.LEFT }.map { it.semitone })
    assertEquals(listOf(16, 19, 12), chart.notes.filter { it.hand == NoteHand.RIGHT }.map { it.semitone })
    assertPerfectRun(chart)
  }
}
