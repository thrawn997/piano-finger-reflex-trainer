package com.pianoreflex.trainer

import org.junit.Assert.*
import org.junit.Test

class SongAccentsTest {
  @Test fun onlyTheLastMemberOfACleanPhraseEarnsGold() {
    val song = twoHandSongs().first()
    val run = SongRun(song, 60, song.bpm, 0)
    val boundary = song.parts.first().notes.size
    for (i in run.due.indices) {
      run.press(60 + song.notes[i].semitone, run.due[i])
      assertEquals(i == boundary - 1 || i == run.due.lastIndex, run.cleanPhrase)
    }
    val retry = SongRun(song, 60, song.bpm, 0)
    retry.press(66, retry.firstBeat)
    for (i in retry.due.indices) {
      retry.press(60 + song.notes[i].semitone, retry.due[i])
      retry.expire(retry.due[i])
      assertEquals(i == retry.due.lastIndex, retry.cleanPhrase)
    }
    val missed = SongRun(song, 60, song.bpm, 0)
    for (i in 1 until boundary) missed.press(60 + song.notes[i].semitone, missed.due[i])
    assertFalse(missed.cleanPhrase)
  }

  @Test fun timingsAreBoundedAndResetBetweenRuns() {
    val times = SongStrikeTimes()
    times.record(-2)
    repeat(10) { times.record(it.toLong()) }
    times.record(501)
    assertEquals("input to scene (11 strikes) median 5 ms, p95 250+ ms, max 501 ms", times.toString())
    times.reset()
    assertEquals("no timed strikes", times.toString())
  }
}
