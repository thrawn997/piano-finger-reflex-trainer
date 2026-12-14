package com.pianoreflex.trainer

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MelodyTest {
  private fun shipped(): List<Melody> {
    val file = listOf("src/main/assets/melodies.txt", "app/src/main/assets/melodies.txt").map { File(it) }.first { it.isFile }
    return Melody.parse(file.readText())
  }

  private val tune = Melody.parse(
    """
    # a comment
    title: Test Tune
    metre: 4
    notes: C4:1:1 D4:1:2 E4:2:3 | E4:1:3 D4:1:2 C4:2:1 | C4:1:1 E4:1:3 G4:1:5 E4:1:3 | D4:2:2 C4:2:1
    """.trimIndent(),
  ).single()

  private fun played(late: Long = 0, velocity: (Int) -> Int = { 80 }): MutableList<Melody.Press> =
    tune.notes.mapIndexed { i, n ->
      Melody.Press(Rhythm.beatAt(0L, 60, n.beat) + late, n.midi, velocity(i)).apply { off = on + n.beats * 900L }
    }.toMutableList()

  @Test fun aTuneIsReadWithItsBeatsBarsAndFingers() {
    assertEquals("Test Tune", tune.title)
    assertEquals(4, tune.metre)
    assertEquals(4, tune.bars)
    assertEquals(16, tune.beats)
    assertEquals(12, tune.notes.size)
    assertEquals(Melody.Note(60, 0, 1, 1), tune.notes[0])
    assertEquals(Melody.Note(64, 2, 2, 3), tune.notes[2])
    assertEquals("the second bar starts on beat 4", Melody.Note(64, 4, 1, 3), tune.notes[3])
    assertEquals(Melody.Note(67, 10, 1, 5), tune.notes[8])
  }

  @Test fun aTuneThatBreaksARuleIsRefusedByName() {
    fun bad(notes: String, metre: String = "4") = assertThrows(IllegalArgumentException::class.java) {
      Melody.parse("title: Bad\nmetre: $metre\nnotes: $notes")
    }.message!!
    val bar = "C4:1:1 D4:1:2 E4:2:3"
    assertTrue(bad("$bar | $bar | $bar").contains("3 bars"))
    assertTrue(bad("$bar | $bar | $bar | C4:1:1 D4:1:2 E4:1:3").contains("bar 4 has 3 beats"))
    assertTrue(bad("$bar | $bar | $bar | C4:1:1 D4:1:2 E4:3:3").contains("not one or two beats"))
    assertTrue(bad("$bar | $bar | $bar | C4:1:1 D4:1:2 E4:2:6").contains("no finger"))
    assertTrue(bad("$bar | $bar | $bar | C4:1:1 D4:1:2 B3:2:1").contains("off the treble notes"))
    assertTrue(bad("$bar | $bar | $bar | C4:1:1 D4:1:2 H4:2:1").contains("no such key"))
    assertTrue(bad("$bar | $bar | $bar | $bar", metre = "5").contains("metre must be 3 or 4"))
  }

  @Test fun theTunesThatShipAreAllReadableAndPlayable() {
    val tunes = shipped()
    assertTrue("at least six", tunes.size >= 6)
    assertTrue("both metres", tunes.any { it.metre == 3 } && tunes.any { it.metre == 4 })
    assertEquals("no two share a name", tunes.size, tunes.map { it.title }.toSet().size)
    for (t in tunes) {
      assertTrue(t.title, t.bars in 4..8)
      assertEquals(t.title, t.bars * t.metre, t.notes.sumOf { it.beats })
      assertTrue(t.title, t.notes.all { it.midi in 60..81 && Staff.isWhite(it.midi) })
      // One finger for one key through the tune: the hand stays in one place.
      val fingers = t.notes.groupBy { it.midi }.mapValues { (_, n) -> n.map { it.finger }.toSet() }
      assertTrue(t.title + " " + fingers, fingers.values.all { it.size == 1 })
      // And a higher key always has a higher finger.
      val byKey = fingers.toSortedMap().values.map { it.single() }
      assertEquals(t.title, byKey.sorted(), byKey)
    }
  }

  @Test fun aCleanPlayingWithTheBeatIsAllRight() {
    val r = Melody.judgeTimed(tune, 60, 0L, played(), 60_000L)
    assertTrue(r.timed)
    assertEquals(100, r.keyShare)
    assertEquals(100, r.timeShare)
    assertEquals(4, r.longNotes)
    assertEquals(100, r.heldShare)
    assertEquals(100, r.strikeEvenness)
    assertEquals("no finger was seen", -1, r.fingerShare)
    assertFalse("60 bpm is under the tempo of the mark", r.mark)
    val quick = tune.notes.map { n -> Melody.Press(Rhythm.beatAt(0L, 76, n.beat), n.midi, 80).apply { off = on + (n.beats * 700L) } }
    assertTrue(Melody.judgeTimed(tune, 76, 0L, quick, 60_000L).mark)
  }

  @Test fun wrongKeysLateNotesShortNotesAndUnevenStrikingAreEachCounted() {
    val presses = played(velocity = { if (it == 4) 127 else 60 })
    presses[1] = Melody.Press(1000L, 65, 60).apply { off = 1800L }            // F for D
    presses[3] = Melody.Press(4000L + 151L, 64, 60).apply { off = 4900L }     // late by a hair too much
    presses[2].off = presses[2].on + 1400L                                    // a two-beat note let go at 1.4 beats
    presses.removeAt(11)                                                      // the last note left out
    presses += Melody.Press(3000L, 60, 60).apply { off = 3100L }              // a press on the second beat of a held note
    val r = Melody.judgeTimed(tune, 60, 0L, presses, 60_000L)
    assertFalse(r.judged[1].rightKey)
    assertEquals(65, r.judged[1].press!!.midi)
    assertTrue("the wrong key was still in time", r.judged[1].inTime)
    assertEquals(151, r.judged[3].offsetMs)
    assertFalse(r.judged[3].inTime)
    assertFalse(r.judged[2].heldEnough)
    assertEquals(1, r.extras)
    assertEquals("10 right of 12 written and 1 extra", 77, r.keyShare)
    assertEquals("10 in time of 13", 77, r.timeShare)
    assertEquals("2 of 4 long notes held: one short, one not played", 50, r.heldShare)
    assertTrue("one thumped note pulls the evenness down: " + r.strikeEvenness, r.strikeEvenness in 60..80)
    assertFalse(r.mark)
  }

  @Test fun ofTwoPressesForOneNoteTheRightKeyStands() {
    val presses = played()
    presses += Melody.Press(-20L, 62, 60).apply { off = 100L }   // D just before the first C, nearer the beat than nothing
    val r = Melody.judgeTimed(tune, 60, 0L, presses, 60_000L)
    assertTrue(r.judged[0].rightKey)
    assertEquals(1, r.extras)
  }

  @Test fun fingersAreSharedOutOnlyOverThoseSeen() {
    val presses = played()
    presses[0].finger = 1
    presses[1].finger = 2
    presses[2].finger = 4   // the ring finger where the middle was written
    val r = Melody.judgeTimed(tune, 60, 0L, presses, 60_000L)
    assertEquals(3, r.fingersSeen)
    assertEquals(67, r.fingerShare)
  }

  @Test fun aPlayingThatWaitsCountsFirstTryKeysAndSaysNothingOfTime() {
    val right = played()
    val wrong = IntArray(tune.notes.size).also { it[5] = 2; it[9] = 1 }
    val r = Melody.judgeStepped(tune, right, wrong)
    assertFalse(r.timed)
    assertEquals(83, r.keyShare)
    assertEquals(-1, r.timeShare)
    assertEquals(-1, r.heldShare)
    assertFalse(r.judged[5].rightKey)
    assertEquals(2, r.judged[5].wrongFirst)
    assertFalse("the mark is for playing with the beat", r.mark)
  }
}
