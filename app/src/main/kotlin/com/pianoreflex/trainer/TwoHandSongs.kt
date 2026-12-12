package com.pianoreflex.trainer

/**
 * Two-hand keyboard arrangements: a left-hand line in the lower octave (C–B, semitones 0–11)
 * paired with a right-hand line an octave higher (C–B, semitones 12–23). Same bar notation as
 * [concertSongs]: an unsuffixed note is a quarter (2 eighths), a numeric suffix is duration in
 * eighths, and R is a rest.
 */
internal fun twoHandSongs() = listOf(
  // Ludwig van Beethoven — Ode to Joy, Symphony No. 9, Op. 125 (Public Domain).
  // Both hands stay in C–G five-finger position so every note carries its finger number.
  SongChart(
    id = "ode-to-joy-two-hands",
    title = "Ode to Joy (Two Hands)",
    composer = "Beethoven",
    bpm = 88,
    leftBars = "C4 G4 | G4 C2 G2 | C4 G2 C2 | C4 G4 | " +
      "C4 G4 | G4 C2 G2 | C4 F2 E2 | G4 C4",
    rightBars = "E E F G | G F E D | C C D E | E3 D1 D4 | " +
      "E E F G | G F E D | C C D E | D3 C1 C4",
    leftOpening = 5,
    rightOpening = 3,
  ),

  // W. A. Mozart — Twelve Variations on "Ah, vous dirai-je, maman", K. 265 (Public Domain).
  // Original key of C major with classical half-note counterpoint and cadences in the left hand.
  SongChart(
    id = "ah-vous-dirai-je-maman-two-hands",
    title = "Ah, vous dirai-je, maman (Two Hands)",
    composer = "Mozart",
    bpm = 96,
    leftBars = "C4 E4 | F4 E4 | D4 C4 | F2 G2 C4 | " +
      "E4 D4 | C4 G4 | E4 D4 | C4 G4 | " +
      "C4 E4 | F4 E4 | D4 C4 | F2 G2 C4",
    rightBars = "C C G G | A A G4 | F F E E | D D C4 | " +
      "G G F F | E E D4 | G G F F | E E D4 | " +
      "C C G G | A A G4 | F F E E | D D C4",
    leftOpening = 5,
    rightOpening = 1,
  ),

  // Traditional — Frère Jacques (Public Domain).
  // Two-voice round: the right hand leads and the left hand enters two bars later in canon.
  SongChart(
    id = "frere-jacques-two-hands",
    title = "Frère Jacques (Two-Hand Round)",
    composer = "Traditional",
    bpm = 96,
    leftBars = "R8 | R8 | C D E C | C D E C | " +
      "E F G4 | E F G4 | G1 A1 G1 F1 E C | G1 A1 G1 F1 E C | " +
      "C G C4 | C G C4",
    rightBars = "C D E C | C D E C | E F G4 | E F G4 | " +
      "G1 A1 G1 F1 E C | G1 A1 G1 F1 E C | C G C4 | C G C4 | " +
      "E4 G4 | C8",
    leftOpening = 5,
    rightOpening = 1,
  ),

  // Traditional — Greensleeves (Public Domain).
  // Compound 6/8 jig in D minor with a Romanesca bass and black keys in both hands.
  SongChart(
    id = "greensleeves-two-hands",
    title = "Greensleeves (Two Hands)",
    composer = "Traditional",
    bpm = 60,
    leftBars = "R1 | D3 A3 | C3 G3 | D3 F3 | A3 E3 | " +
      "D3 A3 | C3 G3 | Bb3 A3 | D5",
    rightBars = "D1 | F G1 A1 Bb1 A1 | G E1 C1 D1 E1 | F D1 D1 C#1 D1 | E3 R D1 | " +
      "F G1 A1 Bb1 A1 | G E1 C1 D1 E1 | F1 E1 D1 C#3 | D5",
    meter = SongMeter.JIG,
    pickup = 1,
    leftOpening = 4,
    rightOpening = 1,
  ),
)
