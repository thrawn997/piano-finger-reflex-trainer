package com.pianoreflex.trainer

import com.pianoreflex.trainer.Staff.Clef
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

/** Where each key sits on the staff, and the staff drill's rows in the history file. */
class StaffTest {
  @Test
  fun everyTrebleNoteOfTheDrillSitsWhereItIsWritten() {
    val notes = Staff.whites(Staff.TREBLE_LOW, Staff.TREBLE_HIGH)
    assertEquals("C4 to A5 is thirteen white keys", 13, notes.size)
    assertEquals(listOf("C4", "D4", "E4", "F4", "G4", "A4", "B4", "C5", "D5", "E5", "F5", "G5", "A5"), notes.map { Staff.name(it) })
    assertEquals("each white key is one step above the last, from two below the bottom line",
      (-2..10).toList(), notes.map { Staff.step(Clef.TREBLE, it) })

    // The five lines, bottom to top, and the four spaces between them.
    assertEquals(listOf("E4", "G4", "B4", "D5", "F5"), notes.filter { Staff.step(Clef.TREBLE, it) in 0..8 && Staff.onLine(Staff.step(Clef.TREBLE, it)) }.map { Staff.name(it) })
    assertEquals(listOf("F4", "A4", "C5", "E5"), notes.filter { Staff.step(Clef.TREBLE, it) in 0..8 && !Staff.onLine(Staff.step(Clef.TREBLE, it)) }.map { Staff.name(it) })

    // Ledger lines: middle C on one below, D4 and G5 hanging off the staff with none, A5 on one above.
    assertArrayEquals(intArrayOf(-2), Staff.ledgers(Staff.step(Clef.TREBLE, 60)))
    assertArrayEquals(intArrayOf(), Staff.ledgers(Staff.step(Clef.TREBLE, 62)))
    assertArrayEquals(intArrayOf(), Staff.ledgers(Staff.step(Clef.TREBLE, 79)))
    assertArrayEquals(intArrayOf(10), Staff.ledgers(Staff.step(Clef.TREBLE, 81)))
    assertArrayEquals("a note further out carries every ledger line between it and the staff", intArrayOf(10, 12), Staff.ledgers(Staff.step(Clef.TREBLE, 84)))
    assertArrayEquals("B3 hangs under the one ledger line", intArrayOf(-2), Staff.ledgers(Staff.step(Clef.TREBLE, 59)))
  }

  @Test
  fun everyBassNoteOfTheDrillSitsWhereItIsWrittenWithLedgerLinesBelow() {
    val notes = Staff.whites(Staff.BASS_LOW, Staff.BASS_HIGH)
    assertEquals(listOf("G2", "A2", "B2", "C3", "D3", "E3", "F3", "G3", "A3", "B3", "C4"), notes.map { Staff.name(it) })
    assertEquals("G2 on the bottom line up to middle C on its ledger line", (0..10).toList(), notes.map { Staff.step(Clef.BASS, it) })
    for (midi in notes) {
      val step = Staff.step(Clef.BASS, midi)
      assertEquals(Staff.name(midi), if (midi == 60) 1 else 0, Staff.ledgers(step).size)
      assertEquals("lines and spaces alternate: " + Staff.name(midi), step % 2 == 0, Staff.onLine(step))
    }
    // Reaching down: F2 hangs under the bottom line, E2 sits on the first ledger line, D2 under it, C2 on the second.
    val low = Staff.whites(Staff.BASS_LOWEST, Staff.BASS_LOW - 1)
    assertEquals(listOf("C2", "D2", "E2", "F2"), low.map { Staff.name(it) })
    assertEquals(listOf(-4, -3, -2, -1), low.map { Staff.step(Clef.BASS, it) })
    assertArrayEquals(intArrayOf(), Staff.ledgers(Staff.step(Clef.BASS, 41)))
    assertArrayEquals(intArrayOf(-2), Staff.ledgers(Staff.step(Clef.BASS, 40)))
    assertArrayEquals(intArrayOf(-2), Staff.ledgers(Staff.step(Clef.BASS, 38)))
    assertArrayEquals(intArrayOf(-2, -4), Staff.ledgers(Staff.step(Clef.BASS, 36)))
    // The places one letter has: two Gs, As, Bs and Cs from G2 to C4, one of each other letter, and a third C when reaching down.
    assertArrayEquals(intArrayOf(43, 55), Staff.places(Staff.BASS_LOW, Staff.BASS_HIGH, 7))
    assertArrayEquals(intArrayOf(50), Staff.places(Staff.BASS_LOW, Staff.BASS_HIGH, 2))
    assertArrayEquals(intArrayOf(36, 48, 60), Staff.places(Staff.BASS_LOWEST, Staff.BASS_HIGH, 0))
  }

  @Test
  fun theBassStaffAndTheBracedPairShareMiddleC() {
    assertEquals(listOf("G2", "B2", "D3", "F3", "A3"), listOf(0, 2, 4, 6, 8).map { step -> Staff.name(Staff.whites(36, 72).first { Staff.step(Clef.BASS, it) == step }) })
    assertEquals("middle C is one ledger line above the bass staff", 10, Staff.step(Clef.BASS, 60))
    assertArrayEquals(intArrayOf(10), Staff.ledgers(Staff.step(Clef.BASS, 60)))
    assertEquals("and one below the treble", -2, Staff.step(Clef.TREBLE, 60))
    assertArrayEquals("low C needs two ledger lines below the bass staff", intArrayOf(-2, -4), Staff.ledgers(Staff.step(Clef.BASS, 36)))

    // Braced, a note from middle C up is the treble staff's and a lower one the bass staff's, with no ledger lines from G2 to F5 but middle C's.
    assertEquals(Clef.TREBLE, Staff.staffOf(Clef.GRAND, 60))
    assertEquals(Clef.BASS, Staff.staffOf(Clef.GRAND, 59))
    assertEquals(Clef.BASS, Staff.staffOf(Clef.BASS, 72))
    for (midi in Staff.whites(43, 77)) {
      val ledgers = Staff.ledgers(Staff.step(Staff.staffOf(Clef.GRAND, midi), midi))
      assertEquals(Staff.name(midi), if (midi == 60) 1 else 0, ledgers.size)
    }
    assertFalse(Staff.isWhite(61))
  }

  @Test
  fun aStaffRowKeepsItsDrillThroughTheHistoryFileWithAndWithoutAFinger() {
    val rows = listOf(
      Rep(1_700_000_000_000, StatsStore.STAFF, true, 0, "C", 2100, true, -1, -1, -1, true, "C", 1),
      Rep(1_700_000_003_000, StatsStore.STAFF, true, 3, "G", 2400, false, -1, -1, -1, true, "A", 1))
    assertEquals("no finger printed does not make it a Letters only row", StatsStore.STAFF, rows[0].mode())
    val out = ByteArrayOutputStream()
    StatsStore.write(out, rows)
    assertTrue(out.toString("UTF-8"), out.toString("UTF-8").contains(",staff,R,0,C,2100,1,"))
    val back = StatsStore.read(ByteArrayInputStream(out.toByteArray()))
    assertEquals(2, back.size)
    assertEquals(listOf(StatsStore.STAFF, StatsStore.STAFF), back.map { it.mode() })
    assertEquals(listOf(0, 3), back.map { it.finger })
    assertEquals("staff rows are not counted with any other drill", 0, StatsStore.forMode(back, StatsStore.LETTERS).size + StatsStore.forMode(back, StatsStore.FINGER).size)
  }

  @Test
  fun staffLandmarkGeometryIdentifiesTrebleGBassFAndMiddleC() {
    // Treble G4 is line 1 (second line from bottom, step 2); Bass F3 is line 3 (fourth line from bottom, step 6).
    assertEquals(1, Staff.landmarkLine(Clef.TREBLE))
    assertEquals(2, Staff.landmarkStep(Clef.TREBLE))
    assertEquals(Staff.step(Clef.TREBLE, Staff.TREBLE_LANDMARK_MIDI), Staff.landmarkStep(Clef.TREBLE))
    assertEquals("G4", Staff.name(Staff.TREBLE_LANDMARK_MIDI))

    assertEquals(3, Staff.landmarkLine(Clef.BASS))
    assertEquals(6, Staff.landmarkStep(Clef.BASS))
    assertEquals(Staff.step(Clef.BASS, Staff.BASS_LANDMARK_MIDI), Staff.landmarkStep(Clef.BASS))
    assertEquals("F3", Staff.name(Staff.BASS_LANDMARK_MIDI))

    // Middle C (MIDI 60) sits one ledger line below treble (step -2) and one ledger line above bass (step 10).
    assertEquals(-2, Staff.middleCStep(Clef.TREBLE))
    assertEquals(10, Staff.middleCStep(Clef.BASS))
    assertTrue(Staff.isMiddleCLedger(Clef.TREBLE, -2))
    assertFalse(Staff.isMiddleCLedger(Clef.TREBLE, 10))
    assertTrue(Staff.isMiddleCLedger(Clef.BASS, 10))
    assertFalse(Staff.isMiddleCLedger(Clef.BASS, -2))
    assertFalse(Staff.isMiddleCLedger(Clef.BASS, -4))

    assertArrayEquals(intArrayOf(60, 67), Staff.landmarkMidis(Clef.TREBLE))
    assertArrayEquals(intArrayOf(53, 60), Staff.landmarkMidis(Clef.BASS))
    assertArrayEquals(intArrayOf(53, 60, 67), Staff.landmarkMidis(Clef.GRAND))

    // Middle C reference cue stays between the clef sign and the notehead column without overlapping either.
    val cx = 200f
    val width = 110f
    val span = Staff.middleCReferenceSpan(cx, width)
    val left = cx - width / 2f
    val noteX = cx + width * 0.14f
    assertTrue("reference starts right of the clef", span[0] > left + width * 0.25f)
    assertTrue("reference has positive width", span[1] > span[0])
    assertTrue("reference stops clear of the notehead", span[1] < noteX)
  }
}
