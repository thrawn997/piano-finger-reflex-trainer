package com.pianoreflex.trainer

import org.junit.Assert.*
import org.junit.Test

class PlayAlongTest {
  @Test fun eitherHandKeepsItsOctaveAndEveryPartnerOnsetIncludingTheOpeningRests() {
    val songs = twoHandSongs()
    assertTrue(songs.size >= 4)
    for (song in songs) for (score in listOf(song) + song.parts) {
      for (hand in listOf(NoteHand.LEFT, NoteHand.RIGHT)) {
        val line = score.forPlayer(hand)
        assertSame(score, line.forPlayer(NoteHand.NONE))
        assertEquals(score.bars, line.bars)
        assertEquals(score.parts.size, line.parts.size)
        assertEquals(score.notes.filter { it.hand == hand }, line.notes)
        assertEquals(score.eighths, line.eighths)
        assertEquals(score.id, line.id)
        val game = SongRun(line, 48, 72, 0)
        assertNull(game.partnerMidi(game.firstBeat - 1))
        assertTrue(game.partnerMidis(game.firstBeat - 1).isEmpty())
        for ((onset, chord) in score.notes.filter { it.hand != hand }.groupBy { it.eighth }) {
          val at = game.firstBeat + game.timeFor(onset)
          assertEquals("${score.title} onset $onset", chord.map { 48 + it.semitone }, game.partnerMidis(at))
          assertTrue(game.partnerMidis(at).isEmpty())
        }
        assertEquals(0, game.matched)
        assertNull(game.partnerMidi(game.end))
      }
    }
  }

  @Test fun stepWaitsForTheSharedDownbeatAndFollowsEachRestart() {
    val line = twoHandSongs().first().forPlayer(NoteHand.LEFT)
    val game = SongRun(line, 60, 88, 0, true)
    val late = game.firstBeat + 3000
    assertTrue(game.hold(late))
    assertNull(game.partnerMidi(late))
    assertEquals(SongRun.Mark.WAITED, game.press(60, late))
    assertEquals(76, game.partnerMidi(late))
    assertNull(game.partnerMidi(late))
    assertEquals(76, game.partnerMidi(late + game.timeFor(2)))
    assertEquals(1, game.matched)
    assertEquals(0, game.extra)
    val early = late + game.timeFor(3)
    game.press(67, early)
    assertEquals(77, game.partnerMidi(early))
    assertNull(game.partnerMidi(early))
  }

  @Test fun steppingHalfASecondEarlyNeverSkipsTheOtherHandsInterveningNotes() {
    for (score in SongChart.library.filter { it.twoHands }) for (hand in listOf(NoteHand.LEFT, NoteHand.RIGHT)) {
      val line = score.forPlayer(hand)
      val game = SongRun(line, score.originalBase ?: 48, SongPace.STEP.bpm(score), 0, waits = true)
      val label = "${score.id} playing $hand"
      val heard = mutableListOf<SongNote>()
      var now = game.started
      fun collect() {
        val group = game.partnerNotes(now)
        if (group.isEmpty()) return
        // A skipped passage must not be replayed as one big chord either.
        assertTrue(label, group.all { it.eighth == group.first().eighth })
        heard.addAll(group)
      }
      fun advanceTo(at: Long) {
        while (now < at) {
          now = minOf(at, now + 16)
          game.hold(now)
          collect()
        }
      }

      // Keep the renderer running normally. Only the player is rushing, including
      // over the longer gaps where the other hand has several notes to play.
      for (chord in line.notes.indices.groupBy { line.notes[it].eighth }.values) {
        advanceTo(maxOf(now + 180, game.due[chord.first()] - 500))
        for (index in chord.reversed()) {
          val note = line.notes[index]
          assertTrue(label, game.press(game.baseMidi + note.semitone, now)?.rightKey == true)
          assertSame(label, note, game.lastStrike)
          collect()
        }
      }
      advanceTo(game.end)
      assertEquals(label, line.notes.size, game.matched)
      assertEquals(label, score.notes.filter { it.hand != hand }, heard)
    }
  }

  @Test fun aLateFrameKeepsTheSustainedMelodyOverTheCurrentTriplet() {
    val song = SongChart.library.single { it.id == "moonlight-sonata-original-key" }
    val game = SongRun(song.forPlayer(NoteHand.LEFT), 24, song.bpm, 0)
    val barSix = song.barUnits * 5
    val at = game.firstBeat + game.timeFor(barSix + 8)
    val active = game.partnerNotes(at)
    assertEquals(listOf(barSix, barSix + 8), active.map { it.eighth })
    assertEquals(listOf(68, 66), active.map { game.baseMidi + it.semitone })
    assertTrue(game.partnerNotes(at).isEmpty())
  }

  @Test fun aLateFrameNeverReplaysAQueueAndAFullScoreNeverAccompaniesItself() {
    val song = twoHandSongs().first()
    val game = SongRun(song.forPlayer(NoteHand.LEFT), 60, 88, 0)
    val at = game.firstBeat + game.timeFor(6)
    assertEquals(79, game.partnerMidi(at))
    assertNull(game.partnerMidi(at))
    assertNull(SongRun(song, 60, 88, 0).partnerMidi(at))
  }
}

/** What the app plays for the other hand at [now], as the keys it is played with. */
internal fun SongRun.partnerMidis(now: Long): List<Int> = partnerNotes(now).map { baseMidi + it.semitone }

/** The highest of them. */
internal fun SongRun.partnerMidi(now: Long): Int? = partnerMidis(now).lastOrNull()
