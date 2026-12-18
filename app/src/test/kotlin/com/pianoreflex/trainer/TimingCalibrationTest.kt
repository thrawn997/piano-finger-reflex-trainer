package com.pianoreflex.trainer

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimingCalibrationTest {
  @Test fun clampAndNudgeRespectOffsetBounds() {
    assertEquals(0, TimingCalibration.clamp(0))
    assertEquals(TimingCalibration.MAX_OFFSET_MS, TimingCalibration.clamp(500))
    assertEquals(TimingCalibration.MIN_OFFSET_MS, TimingCalibration.clamp(-400))
    assertEquals(5, TimingCalibration.nudge(0, 1))
    assertEquals(-10, TimingCalibration.nudge(0, -2))
    assertEquals(TimingCalibration.MAX_OFFSET_MS, TimingCalibration.nudge(TimingCalibration.MAX_OFFSET_MS, 1))
    assertEquals(TimingCalibration.MIN_OFFSET_MS, TimingCalibration.nudge(TimingCalibration.MIN_OFFSET_MS, -1))
  }

  @Test fun steadyTapsWithWarmupOutlierAndDoubleTapProduceMedianOffset() {
    val first = 10_000L
    val session = TimingCalibration.Session(first)
    // Warm-up beats (0 and 1) are accepted as warm-up (-1) and not counted toward measured taps.
    assertEquals(-1, session.recordTap(TimingCalibration.beatAt(first, 0) + 180))
    assertEquals(-1, session.recordTap(TimingCalibration.beatAt(first, 1) - 140))
    assertEquals(0, session.measuredCount)

    // Stray tap far outside any beat is ignored.
    assertNull(session.recordTap(first - 500))

    // Eight steady taps around +88 ms late; beat 3 also gets a noisier double tap that loses to the closer one.
    val offsets = intArrayOf(82, 90, 86, 94, 88, 84, 92, 88)
    for (i in offsets.indices) {
      val beatIdx = TimingCalibration.WARMUP_BEATS + i
      val at = TimingCalibration.beatAt(first, beatIdx) + offsets[i]
      assertEquals(beatIdx, session.recordTap(at))
    }
    // Farther duplicate tap on beat 3 does not replace the cleaner 90 ms tap.
    assertEquals(3, session.recordTap(TimingCalibration.beatAt(first, 3) + 210))
    assertEquals(8, session.measuredCount)

    val result = session.finish()
    assertNotNull(result)
    result!!
    assertEquals(88, result.offsetMs)
    assertTrue("steady spread expected <= 10 ms, was ${result.spreadMs}", result.spreadMs <= 10)
    assertEquals(8, result.samples)
    assertTrue(result.steady)
  }

  @Test fun tooFewTapsReturnsNullAndErraticTapsAreMarkedUnsteady() {
    val first = 5_000L
    val shortSession = TimingCalibration.Session(first)
    for (i in 0 until TimingCalibration.MIN_SAMPLES - 1) {
      shortSession.recordTap(TimingCalibration.beatAt(first, TimingCalibration.WARMUP_BEATS + i) + 40)
    }
    assertNull(shortSession.finish())

    val noisy = TimingCalibration.Session(first)
    val wild = intArrayOf(-200, 190, -170, 210, -150, 180)
    for (i in wild.indices) {
      noisy.recordTap(TimingCalibration.beatAt(first, TimingCalibration.WARMUP_BEATS + i) + wild[i])
    }
    val res = noisy.finish()!!
    assertFalse("wildly spread taps should be flagged unsteady (spread=${res.spreadMs})", res.steady)
    assertTrue(res.spreadMs > TimingCalibration.MAX_SPREAD_MS)
  }

  @Test fun extremeMeasuredLagIsClampedToMaxOffset() {
    val first = 20_000L
    val session = TimingCalibration.Session(first)
    for (i in 0 until 6) {
      session.recordTap(TimingCalibration.beatAt(first, TimingCalibration.WARMUP_BEATS + i) + 280)
    }
    val res = session.finish()!!
    assertEquals(TimingCalibration.MAX_OFFSET_MS, res.offsetMs)
    assertTrue(res.steady)
  }

  @Test fun audioRouteDetectsBluetoothOutputsAndLeavesWiredOrBuiltInClear() {
    assertTrue(AudioRoute.isBluetoothOutputType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
    assertTrue(AudioRoute.isBluetoothOutputType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
    assertTrue(AudioRoute.isBluetoothOutputType(23)) // TYPE_HEARING_AID
    assertTrue(AudioRoute.isBluetoothOutputType(26)) // TYPE_BLE_HEADSET
    assertTrue(AudioRoute.isBluetoothOutputType(27)) // TYPE_BLE_SPEAKER
    assertFalse(AudioRoute.isBluetoothOutputType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
    assertFalse(AudioRoute.isBluetoothOutputType(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))
    assertFalse(AudioRoute.isBluetoothOutputType(AudioDeviceInfo.TYPE_USB_HEADSET))

    val builtIn = AudioRoute.classify(listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER to "Phone"))
    assertFalse(builtIn.bluetoothActive)
    assertTrue(builtIn.bluetoothNames.isEmpty())
    assertTrue(builtIn.summary, builtIn.summary.contains("built-in speaker"))

    val bt = AudioRoute.classify(listOf(
      AudioDeviceInfo.TYPE_BUILTIN_SPEAKER to "Phone",
      AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to "Studio Buds",
      26 to "Studio Buds"
    ))
    assertTrue(bt.bluetoothActive)
    assertEquals(listOf("Studio Buds"), bt.bluetoothNames)
    assertEquals("Studio Buds", bt.bluetoothLabel)
    assertTrue(bt.summary, bt.summary.contains("Bluetooth A2DP (Studio Buds)") && bt.summary.contains("Bluetooth audio active"))

    val empty = AudioRoute.classify(emptyList())
    assertFalse(empty.bluetoothActive)
  }

  @Test fun rhythmMelodyAndSongRunCompensatePressTimingWithoutAlteringHeldLengthsOrWaitMode() {
    val start = 10_000L
    val lag = 160 // Beyond Rhythm's 120 ms, Melody's 150 ms, and SongRun's 150 ms in-time windows.

    // 1. Rhythm
    val phrase = Rhythm.Phrase(4, listOf(
      Rhythm.Note(0, 1), Rhythm.Note(1, 1), Rhythm.Note(2, 2),
      Rhythm.Note(4, 2), Rhythm.Note(6, 1), Rhythm.Note(7, 1),
      Rhythm.Note(8, 1), Rhythm.Note(9, 1), Rhythm.Note(10, 1), Rhythm.Note(11, 1),
      Rhythm.Note(12, 2), Rhythm.Note(14, 2)
    ))
    val rhythmPresses = phrase.notes.map { n ->
      Rhythm.Press(Rhythm.beatAt(start, 72, n.beat) + lag, 60, 80).apply {
        off = on + (n.beats * Rhythm.beatMs(72) * 0.9).toLong()
      }
    }
    val rawRhythm = Rhythm.judge(phrase, 72, start, rhythmPresses, 60_000L, offsetMs = 0)
    assertEquals(0, rawRhythm.nearShare)
    val compensatedRhythm = Rhythm.judge(phrase, 72, start, rhythmPresses, 60_000L, offsetMs = lag)
    assertEquals(100, compensatedRhythm.nearShare)
    assertEquals(0, compensatedRhythm.bias)
    assertEquals(100, compensatedRhythm.heldShare)
    assertTrue(compensatedRhythm.mark)

    // 2. Timed Melody
    val tune = Melody.parse(
      "title: Offset Tune\nmetre: 4\n" +
        "notes: C4:1:1 D4:1:2 E4:2:3 | E4:1:3 D4:1:2 C4:2:1 | C4:1:1 E4:1:3 G4:1:5 E4:1:3 | D4:2:2 C4:2:1"
    ).single()
    val melodyPresses = tune.notes.map { n ->
      Melody.Press(Rhythm.beatAt(start, 76, n.beat) + lag, n.midi, 80).apply {
        off = on + (n.beats * Rhythm.beatMs(76) * 0.9).toLong()
      }
    }
    val rawMelody = Melody.judgeTimed(tune, 76, start, melodyPresses, 60_000L, offsetMs = 0)
    assertEquals(0, rawMelody.timeShare)
    val compensatedMelody = Melody.judgeTimed(tune, 76, start, melodyPresses, 60_000L, offsetMs = lag)
    assertEquals(100, compensatedMelody.timeShare)
    assertEquals(100, compensatedMelody.heldShare)
    assertTrue(compensatedMelody.mark)

    // 3. Timed SongRun vs Wait SongRun
    val song = SongChart.library.single { it.id == "hot-cross-buns" }
    val rawSong = SongRun(song, 60, 100, start, waits = false, timingOffsetMs = 0)
    val compSong = SongRun(song, 60, 100, start, waits = false, timingOffsetMs = lag)
    for ((i, note) in song.notes.withIndex()) {
      val rawMark = rawSong.press(60 + note.semitone, rawSong.due[i] + lag)
      assertFalse("uncalibrated +$lag ms lag should never be PERFECT", rawMark == SongRun.Mark.PERFECT)
      // Expire should not drop the note while a lagged press is still within reach + lag.
      assertFalse(compSong.expire(compSong.due[i] + compSong.reach + lag - 5))
      assertEquals(SongRun.Mark.PERFECT, compSong.press(60 + note.semitone, compSong.due[i] + lag))
    }
    assertEquals(0, rawSong.perfect)
    assertTrue("uncalibrated lag loses 3-star rating", rawSong.stars < 3)
    assertEquals(song.notes.size, compSong.perfect)
    assertEquals(3, compSong.stars)

    // Step-by-step (waits = true) ignores timingOffsetMs.
    val stepSong = SongRun(song, 60, 100, start, waits = true, timingOffsetMs = lag)
    assertEquals(SongRun.Mark.PERFECT, stepSong.press(60 + song.notes[0].semitone, stepSong.due[0]))
  }
}
