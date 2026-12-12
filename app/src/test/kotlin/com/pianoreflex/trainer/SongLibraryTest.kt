package com.pianoreflex.trainer

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SongLibraryTest {
  private fun song(id: String) = SongChart.library.single { it.id == id }
  private fun keys(id: String, bar: Int) = song(id).let { chart ->
    val from = (bar - 1) * chart.meter.eighths
    chart.notes.filter { it.eighth in from until from + chart.meter.eighths }.map { it.semitone }
  }

  @Test fun everyArrangementParsesStaysInItsOctaveAndHasNoNoteWithoutLength() {
    assertEquals(25, expandedSongs().size)
    assertTrue("at least twenty two-hand songs must ship", twoHandSongs().size >= 20)
    for (chart in SongChart.library) {
      // Reading the notes parses the chart, which refuses an unknown key, a bar of the wrong length and a duration of nothing.
      assertTrue(chart.title, chart.notes.isNotEmpty())
      assertEquals(chart.title, 0, chart.eighths % chart.barUnits)
      if (chart.twoHands) {
        var leftFree = 0
        var leftOnset = -1
        var rightFree = 0
        var rightOnset = -1
        var hasLeft = false
        var hasRight = false
        for (note in chart.notes) {
          assertTrue("${chart.title}: a note of no length at tick ${note.eighth}", note.length >= 1)
          when (note.hand) {
            NoteHand.LEFT -> {
              hasLeft = true
              assertTrue("${chart.title}: left-hand key ${note.semitone}", note.semitone in 0..11)
              if (note.eighth != leftOnset) {
                assertTrue("${chart.title}: overlapping left-hand notes at tick ${note.eighth}", note.eighth >= leftFree)
                leftOnset = note.eighth
                leftFree = note.eighth + note.length
              } else {
                leftFree = maxOf(leftFree, note.eighth + note.length)
              }
            }
            NoteHand.RIGHT -> {
              hasRight = true
              assertTrue("${chart.title}: right-hand key ${note.semitone}", note.semitone in 12..23)
              if (note.eighth != rightOnset) {
                assertTrue("${chart.title}: overlapping right-hand notes at tick ${note.eighth}", note.eighth >= rightFree)
                rightOnset = note.eighth
                rightFree = note.eighth + note.length
              } else {
                rightFree = maxOf(rightFree, note.eighth + note.length)
              }
            }
            NoteHand.NONE -> fail("${chart.title}: two-hand note missing hand at tick ${note.eighth}")
          }
        }
        assertTrue("${chart.title}: needs both hands", hasLeft && hasRight)
        assertTrue(chart.title, leftFree <= chart.eighths && rightFree <= chart.eighths)
      } else {
        var free = 0
        var onset = -1
        val maxPitch = if (chart.twoOctaves) 23 else 12
        for (note in chart.notes) {
          assertEquals(chart.title, NoteHand.NONE, note.hand)
          assertTrue("${chart.title}: key ${note.semitone}", note.semitone in 0..maxPitch)
          assertTrue("${chart.title}: a note of no length at tick ${note.eighth}", note.length >= 1)
          if (note.eighth != onset) {
            assertTrue("${chart.title}: overlapping notes at tick ${note.eighth}", note.eighth >= free)
            onset = note.eighth
            free = note.eighth + note.length
          } else {
            free = maxOf(free, note.eighth + note.length)
          }
        }
        assertTrue(chart.title, free <= chart.eighths)
      }
      // Every part is a song of its own: it has notes, and they are the whole song's.
      assertEquals(chart.title, if (chart.parts.isEmpty()) 0 else chart.notes.size, chart.parts.sumOf { it.notes.size })
    }
  }

  @Test fun everyAddedArrangementIsCreditedByComposerOrTitle() {
    val credits = File("src/main/assets/song-credits.txt").readText()
    for (chart in expandedSongs()) {
      val name = chart.composer.substringAfterLast(' ')
      assertTrue("${chart.title} has no credit", credits.contains(chart.title) || credits.contains(name))
    }
    for (chart in twoHandSongs()) {
      assertTrue("${chart.title} has no two-hand credit", credits.contains(chart.title))
    }
    assertTrue(credits.contains("creativecommons.org/licenses/by-nc-sa/3.0"))
  }

  @Test fun theSlipsFoundAgainstTheScoresStayMended() {
    // The A natural in bars 6 and 14 of the Pathétique adagio, a B in this key.
    assertEquals(listOf(5, 11), keys("pathetique-adagio", 6))
    assertEquals(listOf(5, 11), keys("pathetique-adagio", 14))
    // The note on the beat, and not the grace note or the sixteenth before it.
    assertEquals(listOf(0, 0, 2, 0, 11), keys("moment-musical-no-3", 1))
    assertEquals(listOf(10, 7, 7), keys("march-of-the-wooden-soldiers", 4))
    assertEquals(listOf(5, 4, 4, 7, 10, 4), keys("eine-kleine-nachtmusik", 6))
    // The top voice where a lower one moves under it.
    assertEquals(listOf(5), keys("morning-prayer", 8))
    assertEquals(listOf(7, 2, 2, 7), keys("waltz-in-a-flat", 17))
    // The Air has one ending, and comes home to its keynote.
    assertEquals(18, song("air-on-the-g-string").bars.last)
    assertEquals(5, song("air-on-the-g-string").notes.last().semitone)
  }
}
