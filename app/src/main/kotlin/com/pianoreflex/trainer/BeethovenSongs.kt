package com.pianoreflex.trainer

/**
 * Für Elise, WoO 59. Ludwig Nohl, Neue Briefe Beethovens (Cotta, 1867), pp. 28–29.
 * A short reprise after the contrasting phrase. The compact C minor version omits
 * octave doublings and hands the lower notes of the responses to the left hand.
 */
internal fun eliseDuet(wide: Boolean): SongChart {
  if (!wide) return SongChart(
    "fur-elise-two-hands", "Für Elise (Two Hands)", "Beethoven", 108,
    leftBars = "R2 | R6 | C1 G1 R1 Eb1 G1 R1 | G1 B1 R1 G1 B1 R1 | C1 G1 R1 G1 R2 | " +
      "R6 | C1 G1 R1 Eb1 G1 R1 | G1 B1 R1 G1 R2 | C1 G1 R4 | " +
      "Eb1 Bb1 R1 Bb1 R2 | Bb1 F1 R1 Ab1 R2 | C1 G1 R1 G1 R2 | G1 B1 R1 G1 R2 | " +
      "R6 | C1 G1 R1 Eb1 G1 R1 | G1 B1 R1 G1 R2 | C4",
    rightBars = "G1 F#1 | G1 F#1 G1 D1 F1 Eb1 | C2 R3 C1 | D2 R3 D1 | Eb2 R2 G1 F#1 | " +
      "G1 F#1 G1 D1 F1 Eb1 | C2 R3 C1 | D2 R2 Eb1 D1 | C2 R1 D1 Eb1 F1 | " +
      "G3 R1 Ab1 G1 | F3 R1 G1 F1 | Eb3 R1 F1 Eb1 | D2 R2 G1 F#1 | " +
      "G1 F#1 G1 D1 F1 Eb1 | C2 R3 C1 | D2 R2 Eb1 D1 | C4",
    meter = SongMeter.WALTZ, pickup = 2, leftOpening = 5, rightOpening = 4)

  // E2–F5. Written sixteenths are one grid tick, just as in the compact study.
  val title = "Für Elise · A minor (Two Hands)"
  return SongChart.voiced("fur-elise-original-key", title, "Beethoven", 108, SongMeter.WALTZ,
    pickup = 2, subdivision = 1, originalBase = 36, opening = 5 to 5) {
    val left = "R2 | R6 | A1 E+1 A+1 R3 | E1 E+1 G#+1 R3 | A1 E+1 A+1 R3 | " +
      "R6 | A1 E+1 A+1 R3 | E1 E+1 G#+1 R3 | A1 E+1 A+1 R3 | " +
      "C+1 G+1 C++1 R3 | G1 G+1 B+1 R3 | A1 E+1 A+1 R3 | E1 E+1 E++1 R3 | " +
      "R6 | A1 E+1 A+1 R3 | E1 E+1 G#+1 R3 | A1 E+1 A+2"
    val right = "E+1 D#+1 | E+1 D#+1 E+1 B1 D+1 C+1 | A2 R1 C1 E1 A1 | B2 R1 E1 G#1 B1 | C+2 R1 E1 E+1 D#+1 | " +
      "E+1 D#+1 E+1 B1 D+1 C+1 | A2 R1 C1 E1 A1 | B2 R1 E1 C+1 B1 | A2 R1 B1 C+1 D+1 | " +
      "E+3 G1 F+1 E+1 | D+3 F1 E+1 D+1 | C+3 E1 D+1 C+1 | B2 R2 E+1 D#+1 | " +
      "E+1 D#+1 E+1 B1 D+1 C+1 | A2 R1 C1 E1 A1 | B2 R1 E1 C+1 B1 | A4"
    listOf(
      SongChart.parseVoice(title, 108, left, SongMeter.WALTZ, 2, NoteHand.LEFT, 0, 28, 1),
      SongChart.parseVoice(title, 108, right, SongMeter.WALTZ, 2, NoteHand.RIGHT, 24, 17, 1))
  }
}

/**
 * Sonata quasi una fantasia, Op. 27 No. 2. Cappi, Vienna, 1802, plate 879, p. 2, mm. 1–23.
 * Twelve ticks per quarter keep the dotted melody (9 + 3) independent of the triplets
 * (4 + 4 + 4). Release E4 for its re-strike in m. 9 and end before the pickup to m. 24.
 */
internal fun moonlightDuet(wide: Boolean): SongChart {
  val id = if (wide) "moonlight-sonata-original-key" else "moonlight-sonata-two-hands"
  val title = if (wide) "Moonlight Sonata · C♯ minor (Two Hands)" else "Moonlight Sonata, 1st mvt (Two Hands)"
  return SongChart.voiced(id, title, "Beethoven", 54, SongMeter.COMMON, pickup = 0,
    subdivision = 6, originalBase = if (wide) 24 else null, opening = if (wide) 2 to 5 else 3 to 5) {
    // The compact study transposes both upper voices together to C minor. The hands
    // share the opening triplets until the right hand takes the melody in bar 5.
    val offset = if (wide) 24 else -1
    fun read(bars: String, hand: NoteHand, shift: Int = offset) =
      SongChart.parseVoice(title, 54, bars, SongMeter.COMMON, 0, hand, shift, 36, 6)
    val (rolling, end) = read(triplets, NoteHand.RIGHT)
    val top = read(melody, NoteHand.RIGHT)
    val attacks = top.first.associateBy { it.eighth }
    val inner = rolling.map { note ->
      // In the wide score, take the lower note of a ninth with the free left
      // hand under pedal (mm. 8, 16 and 18). The bass has no new attack there.
      val right = if (wide) {
        val upper = attacks[note.eighth]
        upper == null || upper.semitone - note.semitone <= 12
      } else note.eighth < 4 * 48 && note.eighth % 12 == 8
      note.copy(hand = if (right) NoteHand.RIGHT else NoteHand.LEFT, innerVoice = true)
    }
    if (!wide) listOf(inner to end, top) else {
      val (low, finish) = read(bass, NoteHand.LEFT, 0)
      // The B octaves in mm. 15 and 17 tie through beat one of the following bar.
      val tied = low.map {
        if (it.eighth == 14 * 48 || it.eighth == 16 * 48) it.copy(length = it.length + 12) else it
      }
      listOf(tied to finish, inner to end, top)
    }
  }
}

// C3 is the reference pitch for the upper voices. Each + adds an octave.
private const val triplets =
  "G#4 C#+4 E+4 G#4 C#+4 E+4 G#4 C#+4 E+4 G#4 C#+4 E+4 | " +
  "G#4 C#+4 E+4 G#4 C#+4 E+4 G#4 C#+4 E+4 G#4 C#+4 E+4 | " +
  "A4 C#+4 E+4 A4 C#+4 E+4 A4 D+4 F#+4 A4 D+4 F#+4 | " +
  "G#4 C+4 F#+4 G#4 C#+4 E+4 G#4 C#+4 D#+4 F#4 C+4 D#+4 | " +
  "E4 G#4 C#+4 G#4 C#+4 E+4 G#4 C#+4 E+4 G#4 C#+4 E+4 | " +
  "G#4 D#+4 F#+4 G#4 D#+4 F#+4 G#4 D#+4 F#+4 G#4 D#+4 F#+4 | " +
  "G#4 C#+4 E+4 G#4 C#+4 E+4 A4 C#+4 F#+4 A4 C#+4 F#+4 | " +
  "G#4 B4 E+4 G#4 B4 E+4 A4 B4 D#+4 A4 B4 D#+4 | " +
  "G#4 B4 E+4 G#4 B4 E+4 G#4 B4 E+4 G#4 B4 E+4 | " +
  "G4 B4 E+4 G4 B4 E+4 G4 B4 E+4 G4 B4 E+4 | " +
  "G4 B4 F+4 G4 B4 F+4 G4 B4 F+4 G4 B4 F+4 | " +
  "G4 C+4 E+4 G4 B4 E+4 G4 C#+4 E+4 F#4 C#+4 E+4 | " +
  "F#4 B4 D+4 F#4 B4 D+4 G4 B4 C#+4 E4 B4 C#+4 | " +
  "F#4 B4 D+4 F#4 B4 D+4 F#4 A#4 C#+4 F#4 A#4 C#+4 | " +
  "B4 D+4 F#+4 B4 D+4 F#+4 B4 D#+4 F#+4 B4 D#+4 F#+4 | " +
  "B4 E+4 G+4 B4 E+4 G+4 B4 E+4 G+4 B4 E+4 G+4 | " +
  "B4 D#+4 F#+4 B4 D#+4 F#+4 B4 D#+4 F#+4 B4 D#+4 F#+4 | " +
  "B4 E+4 G+4 B4 E+4 G+4 B4 E+4 G+4 B4 E+4 G+4 | " +
  "B4 D#+4 F#+4 B4 D#+4 F#+4 B4 D+4 F+4 B4 D+4 F+4 | " +
  "B4 C#+4 G#+4 B4 C#+4 G#+4 A4 C#+4 F#+4 A4 C#+4 F#+4 | " +
  "G4 B4 D+4 G4 B4 D+4 F#4 A4 D#+4 F#4 A4 D#+4 | " +
  "C#4 F#4 A4 C#4 F#4 A4 C#4 F#4 G#4 C#4 F4 G#4 | " +
  "F#4 A4 C#+4 A4 C#+4 F#+4 C#+4 F#+4 A+4 C#+4 F#+4 A+4"

private const val melody =
  "R48 | R48 | R48 | R48 | " +
  "R36 G#+9 G#+3 | G#+36 G#+9 G#+3 | G#+24 A+24 | G#+24 F#+12 B+12 | " +
  "E+8 R40 | R36 G+9 G+3 | G+36 G+9 G+3 | G+36 F#+12 | " +
  "F#+24 G+12 E+12 | F#+24 F#+24 | R36 B+12 | C++36 A#+12 | " +
  "B+36 B+12 | C++36 A#+12 | B+24 B+24 | B+24 A+24 | " +
  "G+24 F#+24 | C#+24 C#+12 C#+12 | R48"

// Bass from C1. In m. 20 we read the low accidental as E♯1, doubling E♯2.
private const val bass =
  "(C#+ C#++)48 | (B B+)48 | (A A+)24 (F# F#+)24 | " +
  "(G# G#+)24 (G# G#+)24 | R12 (C#+ G#+ C#++)36 | (C+ G#+ C++)48 | " +
  "(C#+ C#++)24 (F# F#+)24 | (B B+)24 (B B+)24 | (E+ E++)48 | " +
  "(E+ E++)48 | (D#+ D#++)48 | (C+ C++)12 (B B+)12 (A# A#+)24 | " +
  "(B B+)24 E+12 G+12 | F#+24 (F# F#+)24 | (B B+)48 | " +
  "R12 (E+ E++)12 (G+ G++)12 (E+ E++)12 | (B B+)48 | R12 (E+ E++)12 (G+ G++)12 (E+ E++)12 | " +
  "(B B+)24 (G# G#+)24 | (F F+)24 (F# F#+)24 | (B B+)24 (C+ C++)24 | " +
  "C#+24 C#+24 | (F# C#+ F#+)48"
