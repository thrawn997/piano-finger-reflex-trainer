package com.pianoreflex.trainer

import org.junit.Assert.*
import org.junit.Test

class SongKeyboardTest {
  @Test fun eachStudyHasThreeProgressiveScoresAndAllMelodiesFitTheVirtualPiano() {
    assertEquals(30, studies.map { it.id }.distinct().size)
    assertEquals(30, studies.map { it.title }.distinct().size)
    val charts = SongChart.library.filter { it.level != null }
    assertEquals(90, charts.size)
    for (study in studies) {
      val variations = charts.filter { it.id.startsWith(study.id + "-") }
      assertEquals(StudyLevel.entries, variations.map { it.level })
      val (melody, duet, full) = variations
      assertTrue(study.title, melody.bpm < duet.bpm && duet.bpm < full.bpm)
      assertTrue(study.title, !melody.twoHands && !melody.hasWithinHandChords)
      assertTrue(study.title, duet.twoHands && full.twoHands)
      assertTrue(study.title, duet.notes.size < full.notes.size)
      assertTrue(study.title, SongKeyboard.fits(melody, SongKeyboard.virtual))
      for (song in variations) {
        assertEquals(study.title, melody.eighths, song.eighths)
        assertEquals(study.title, melody.meter, song.meter)
        assertTrue(song.notes.all { it.hand == song.laneHand(it.semitone) })
        for (part in song.parts) assertEquals(song.extent, part.extent)
        for (hand in NoteHand.entries) assertEquals(song.extent, song.forPlayer(hand).extent)
        assertTrue(SongKeyboard.fits(song, 36..84))
      }
    }
  }

  @Test fun octavePlacementMatchesAnIndependentSearchAcrossAllStartingNotes() {
    for (span in listOf(0..4, 0..23, 0..24, 4..43, 9..96, 0..127)) {
      for (low in 0..112) for (high in low + 15..127) {
        val keys = low..high
        val expected = (0..120 step 12).filter { it + span.first in keys && it + span.last in keys }
        val base = SongKeyboard.base(span, keys, 60)
        assertEquals(expected.minByOrNull { kotlin.math.abs(it - 60) }, base)
      }
    }
    assertTrue(SongKeyboard.presets.all(SongKeyboard::valid))
    assertFalse(SongKeyboard.valid(60..60))
    assertFalse(SongKeyboard.valid(90..20))
    assertFalse(SongKeyboard.valid(0..128))
    assertFalse(SongKeyboard.valid(-1..127))
  }

  @Test fun difficultySearchAndHistoryOnlyOfferPlayableVersions() {
    val full = SongChart.library
    val compact = SongCatalog(full.filter { SongKeyboard.fits(it, SongKeyboard.virtual) })
    val advanced = full.filter { it.level == StudyLevel.ADVANCED }.map { it.id }
    assertEquals(30, compact.matches("", category = SongCategory.BEGINNER).size)
    assertEquals(30, SongCatalog(full).matches("", category = SongCategory.ADVANCED).size)
    assertTrue(compact.matches("", recent = advanced).isEmpty())
    assertTrue(compact.matches("", category = SongCategory.FAVORITES, favorites = advanced).isEmpty())
    assertTrue(compact.matches("advanced").isEmpty())
  }
}
