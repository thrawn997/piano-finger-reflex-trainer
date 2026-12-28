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

  @Test fun everyArrangementParsesStaysInItsRegisterAndHasNoNoteWithoutLength() {
    assertEquals(49, expandedSongs().size)
    assertTrue("at least thirty two-hand songs must ship", twoHandSongs().size >= 30)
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
              assertTrue("${chart.title}: left-hand key ${note.semitone}", note.semitone in 0 until chart.handSplit)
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
              assertTrue("${chart.title}: right-hand key ${note.semitone}", note.semitone in chart.handSplit until chart.handSplit + if (chart.level == null) 12 else 24)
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
    for (study in studies) {
      assertTrue(study.title, credits.contains(study.title) && credits.contains(study.source))
    }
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

  @Test fun expandedClassicalAndWorldRepertoireKeepsValidMetersRangesAndCarouselOrder() {
    val expanded = expandedSongs()
    assertEquals(listOf("13-ghosts-ii", "2-ghosts-i", "1-ghosts-i"), expanded.takeLast(3).map { it.id })

    val clair = song("clair-de-lune")
    assertEquals(SongMeter.JIG, clair.meter)
    assertEquals(1..16, clair.bars)
    // Corrected to Debussy's true minor-third top voice (transposed to F major: C+ -> A, ending on tonic F).
    assertEquals(listOf(12, 9), keys("clair-de-lune", 1))
    assertEquals(5, clair.notes.last().semitone)

    val nocturne = song("nocturne-op-9-no-2")
    assertEquals(SongMeter.JIG, nocturne.meter)
    assertEquals(1, nocturne.pickup)
    assertEquals(1..16, nocturne.bars)
    assertEquals(0..12, nocturne.lanes.first()..nocturne.lanes.last())
    assertEquals(5, nocturne.notes.last().semitone)

    val morning = song("morning-mood")
    assertEquals(SongMeter.JIG, morning.meter)
    assertEquals(1..16, morning.bars)
    assertEquals(listOf(7, 4, 2, 0, 2, 4), keys("morning-mood", 1))

    val swan = song("swan-lake-theme")
    assertEquals(SongMeter.COMMON, swan.meter)
    assertEquals(1..16, swan.bars)
    assertEquals(listOf(11, 4, 6, 7, 9), keys("swan-lake-theme", 1))
    assertEquals(4, swan.notes.last().semitone)

    val habanera = song("habanera-carmen")
    assertEquals(SongMeter.COMMON, habanera.meter)
    assertEquals(1..16, habanera.bars)
    assertEquals(listOf(12, 11, 10, 9, 8, 7), keys("habanera-carmen", 1))

    val kesh = song("the-kesh-jig")
    assertEquals(SongMeter.JIG, kesh.meter)
    assertEquals(1..16, kesh.bars)
    assertTrue("The Kesh Jig stays on white keys", kesh.lanes.all { !KeyShape.isBlack(it) })
    assertEquals(0, kesh.notes.last().semitone)

    val danny = song("danny-boy")
    assertEquals(SongMeter.COMMON, danny.meter)
    assertEquals(3, danny.pickup)
    assertEquals(1..16, danny.bars)
    assertEquals(0..12, danny.lanes.first()..danny.lanes.last())
    assertEquals(3, danny.notes.last().semitone)

    val cielito = song("cielito-lindo")
    assertEquals(SongMeter.WALTZ, cielito.meter)
    assertEquals(1..24, cielito.bars)
    assertEquals(0, cielito.notes.last().semitone)

    val folia = song("la-folia")
    assertEquals(SongMeter.WALTZ, folia.meter)
    assertEquals(1..16, folia.bars)
    assertEquals(2, folia.notes.last().semitone)

    val condor = song("el-condor-pasa")
    assertEquals(SongMeter.COMMON, condor.meter)
    assertEquals(1..16, condor.bars)
    assertEquals(2, condor.notes.last().semitone)
  }

  @Test fun auditedMoonlightAndExpandedCatalogMeetMusicalAndPlayAlongInvariants() {
    val moonlight2h = song("moonlight-sonata-two-hands")
    assertEquals(SongMeter.COMMON, moonlight2h.meter)
    assertEquals(3, moonlight2h.subdivision)
    assertEquals(1..20, moonlight2h.bars)
    assertEquals(
      listOf(7, 0, 3),
      moonlight2h.notes.filter { it.hand == NoteHand.LEFT }.take(3).map { it.semitone },
    )
    val firstRh = moonlight2h.notes.filter { it.hand == NoteHand.RIGHT }.take(2)
    assertEquals(listOf(19, 19), firstRh.map { it.semitone })
    assertEquals(42, firstRh.first().eighth)
    assertEquals(5, moonlight2h.parts.size)
    for (part in moonlight2h.parts) {
      assertTrue("${part.title} must contain left-hand notes", part.notes.any { it.hand == NoteHand.LEFT })
      assertTrue("${part.title} must contain right-hand notes", part.notes.any { it.hand == NoteHand.RIGHT })
    }

    val moonlight1o = song("moonlight-sonata-adagio")
    assertEquals(SongMeter.COMMON, moonlight1o.meter)
    assertEquals(2, moonlight1o.subdivision)
    assertEquals(4, moonlight1o.pickup)
    assertEquals(54, moonlight1o.bpm)

    val oldFrench2h = song("old-french-song-two-hands")
    assertEquals(2, oldFrench2h.pickup)
    assertEquals(1..24, oldFrench2h.bars)
    assertEquals(19, oldFrench2h.notes.first { it.hand == NoteHand.RIGHT }.semitone)

    val blueDanube2h = song("blue-danube-two-hands")
    assertEquals(SongMeter.WALTZ, blueDanube2h.meter)
    assertEquals(2, blueDanube2h.pickup)
    val firstLh = blueDanube2h.notes.first { it.hand == NoteHand.LEFT }
    assertEquals(8, firstLh.eighth) // bar 2 beat 1 (pickup=2 + 6-tick rest bar)
    assertEquals(2, firstLh.semitone) // D bass on beat 1

    assertEquals(2, song("prelude-in-a-major-two-hands").subdivision)
    assertEquals(2, song("prelude-in-c-minor-two-hands").subdivision)

    val k545 = song("sonata-k545-two-octaves")
    assertTrue(k545.twoOctaves)
    assertEquals(2, k545.subdivision)
    assertTrue(k545.notes.any { it.semitone in 0..11 })
    assertTrue(k545.notes.any { it.semitone in 12..23 })

    val expectedNewIds = listOf(
      "gnossienne-no-1-two-hands",
      "prelude-in-a-major-two-hands",
      "prelude-in-c-minor-two-hands",
      "blue-danube-two-hands",
      "happy-farmer-two-hands",
      "wiegenlied-two-hands",
      "minuet-in-g-two-hands",
      "minuet-in-g-minor-two-hands",
      "little-prelude-bwv-939-two-hands",
      "arabesque-op-100-two-hands",
      "gnossienne-no-1",
      "little-prelude-bwv-939",
      "happy-farmer",
      "blue-danube",
      "sonata-k545-two-octaves",
      "promenade-pictures",
      "auld-lang-syne",
      "shenandoah",
      "swing-low-sweet-chariot",
      "wellerman",
    )
    val allIds = SongChart.library.map { it.id }.toSet()
    for (id in expectedNewIds) {
      assertTrue("Expected song '$id' in SongChart.library", id in allIds)
    }
  }
}
