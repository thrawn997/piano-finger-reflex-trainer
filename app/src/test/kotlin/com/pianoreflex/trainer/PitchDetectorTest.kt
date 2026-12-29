package com.pianoreflex.trainer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class PitchDetectorTest {
  private fun sineFrame(hz: Float, sampleRate: Int, length: Int, amplitude: Float = 0.35f, harmonic: Boolean = false): ShortArray {
    val out = ShortArray(length)
    for (i in 0 until length) {
      val t = i.toDouble() / sampleRate
      val w = 2.0 * PI * hz * t
      val v = if (harmonic) {
        (sin(w) + 0.35 * sin(2.0 * w) + 0.12 * sin(3.0 * w)) / 1.47
      } else {
        sin(w)
      }
      out[i] = (v * amplitude * 32767.0).roundToInt().coerceIn(-32768, 32767).toShort()
    }
    return out
  }

  private fun assertCentsNear(expectedHz: Float, reading: PitchReading?, tolCents: Float = 6f, label: String = "") {
    assertNotNull("expected pitch reading for $label ($expectedHz Hz)", reading)
    val r = reading!!
    val diffCents = 1200.0 * kotlin.math.ln(r.hz.toDouble() / expectedHz) / kotlin.math.ln(2.0)
    assertTrue("$label expected ~${expectedHz} Hz, got ${r.hz} Hz (${diffCents}¢)", abs(diffCents) <= tolCents)
  }

  @Test fun detectsPureAndHarmonicHummingAcrossRatesAndRange() {
    val midis = intArrayOf(40, 45, 48, 57, 60, 64, 67, 72) // E2..C5
    for (rate in intArrayOf(44100, 48000, 16000)) {
      val detector = PitchDetector(rate)
      for (midi in midis) {
        val hz = PitchNotes.midiToHz(midi)
        val pure = detector.detect(sineFrame(hz, rate, detector.frameSize, harmonic = false))
        assertCentsNear(hz, pure, 6f, "pure ${PitchNotes.noteName(midi)} @$rate")
        assertEquals("pure midi @$rate", midi, pure!!.midi)

        val hum = detector.detect(sineFrame(hz, rate, detector.frameSize, harmonic = true))
        assertCentsNear(hz, hum, 6f, "hum ${PitchNotes.noteName(midi)} @$rate")
        assertEquals("hum midi @$rate", midi, hum!!.midi)
      }
    }
  }

  @Test fun reportsAccurateSignedCentsWhenDetuned() {
    val rate = 44100
    val detector = PitchDetector(rate)
    val base = PitchNotes.midiToHz(69) // A4 = 440 Hz
    val sharpHz = (base * 2.0.pow(20.0 / 1200.0)).toFloat()
    val flatHz = (base * 2.0.pow(-35.0 / 1200.0)).toFloat()

    val sharp = detector.detect(sineFrame(sharpHz, rate, detector.frameSize, harmonic = true))!!
    assertEquals(69, sharp.midi)
    assertTrue("expected ~+20¢, got ${sharp.cents}", sharp.cents in 14..26)

    val flat = detector.detect(sineFrame(flatHz, rate, detector.frameSize, harmonic = true))!!
    assertEquals(69, flat.midi)
    assertTrue("expected ~-35¢, got ${flat.cents}", flat.cents in -41..-29)
  }

  @Test fun rejectsSilenceAndBroadbandNoise() {
    val rate = 44100
    val detector = PitchDetector(rate)
    assertNull(detector.detect(ShortArray(detector.frameSize)))

    val rng = Random(42)
    val noise = ShortArray(detector.frameSize) { ((rng.nextDouble() * 2.0 - 1.0) * 8000.0).toInt().toShort() }
    assertNull(detector.detect(noise))
  }

  @Test fun trackerRejectsSingleTransientLocksOnTwoFramesAndHoldsShortGaps() {
    val tracker = PitchTracker()
    val c4 = PitchReading(261.63f, 60f, 60, 0, 0.95f, 0.1f)

    // Single voiced frame must not trigger lock-on.
    val first = tracker.evaluate(c4, 0.1f, 100L)
    assertEquals(PitchVerdict.SILENT, first.verdict)

    // Silence breaks the candidate; next single frame still silent.
    assertEquals(PitchVerdict.SILENT, tracker.evaluate(null, 0f, 140L).verdict)
    assertEquals(PitchVerdict.SILENT, tracker.evaluate(c4, 0.1f, 180L).verdict)

    // Second consecutive voiced frame locks on cleanly.
    val locked = tracker.evaluate(c4, 0.1f, 220L)
    assertEquals(PitchVerdict.FREE, locked.verdict)
    assertEquals(60, locked.detectedMidi)

    // 150 ms micro-dropout holds the note.
    val held = tracker.evaluate(null, 0f, 370L)
    assertEquals(PitchVerdict.FREE, held.verdict)
    assertEquals(60, held.detectedMidi)

    // Past 220 ms hold returns to SILENT.
    val dropped = tracker.evaluate(null, 0f, 460L)
    assertEquals(PitchVerdict.SILENT, dropped.verdict)
    assertEquals(-1, dropped.detectedMidi)
  }

  @Test fun matchesOctaveFlexiblyChordsCloseAndOffNotesAndExpiresRecent() {
    val tracker = PitchTracker()
    fun lockOn(midiFloat: Float, nowMs: Long): PitchMonitorState {
      val r = PitchReading(PitchNotes.midiToHz(midiFloat), midiFloat, midiFloat.roundToInt(), 0, 0.95f, 0.12f)
      tracker.evaluate(r, 0.12f, nowMs)
      return tracker.evaluate(r, 0.12f, nowMs + 25L)
    }

    // Play C4 (60), hum C3 (48) -> IN_TUNE, -1 octave.
    tracker.notes.noteOn(60, 1000L)
    val octMatch = lockOn(48f, 1020L)
    assertEquals(PitchVerdict.IN_TUNE, octMatch.verdict)
    assertEquals(60, octMatch.targetMidi)
    assertEquals(-1, octMatch.octaveShift)
    assertEquals(0, octMatch.centsFromTarget)

    // Hold C4+E4+G4 chord (60, 64, 67), hum E3 (52) -> selects E4 (64).
    tracker.notes.noteOn(64, 1050L)
    tracker.notes.noteOn(67, 1060L)
    val chordMatch = lockOn(52f, 1100L)
    assertEquals(PitchVerdict.IN_TUNE, chordMatch.verdict)
    assertEquals(64, chordMatch.targetMidi)
    assertEquals(-1, chordMatch.octaveShift)

    // Clear chord, play E4 (64), hum 40¢ flat -> CLOSE.
    tracker.notes.clear()
    tracker.notes.noteOn(64, 2000L)
    val flat = lockOn(63.60f, 2020L)
    assertEquals(PitchVerdict.CLOSE, flat.verdict)
    assertTrue("expected negative centsFromTarget, got ${flat.centsFromTarget}", flat.centsFromTarget in -45..-35)

    // Hum D3 (50) against E4 (64) -> OFF, negative cents (aim up).
    val off = lockOn(50f, 2100L)
    assertEquals(PitchVerdict.OFF, off.verdict)
    assertEquals(64, off.targetMidi)
    assertTrue(off.centsFromTarget < -150)

    // Release E4 at 2200 ms: still matches at 4000 ms (1800 ms later), expires at 4800 ms (2600 ms later).
    tracker.notes.noteOff(64, 2200L)
    val lingering = lockOn(52f, 4000L)
    assertEquals(PitchVerdict.IN_TUNE, lingering.verdict)
    assertEquals(64, lingering.targetMidi)

    val expired = lockOn(52f, 4800L)
    assertEquals(PitchVerdict.FREE, expired.verdict)
    assertEquals(-1, expired.targetMidi)

    // Momentary tap (black key) matches briefly and expires without sticking.
    tracker.notes.noteTap(66, 5000L)
    val tapped = lockOn(54f, 5100L)
    assertEquals(PitchVerdict.IN_TUNE, tapped.verdict)
    assertEquals(66, tapped.targetMidi)
    val tapExpired = lockOn(54f, 7600L)
    assertEquals(PitchVerdict.FREE, tapExpired.verdict)
  }
}
