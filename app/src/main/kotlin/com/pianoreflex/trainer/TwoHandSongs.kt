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

  // J. S. Bach — Prelude in C major, BWV 846, Well-Tempered Clavier Book I (Public Domain).
  // Transposed to F major so the iconic stepwise bass descent and ascending broken chords fit cleanly across two octaves.
  SongChart(
    id = "prelude-in-c-major-two-hands",
    title = "Prelude in C major, BWV 846 (Two Hands)",
    composer = "J. S. Bach",
    bpm = 84,
    leftBars = "F1 A1 R2 F1 A1 R2 | F1 G1 R2 F1 G1 R2 | E1 G1 R2 E1 G1 R2 | F1 A1 R2 F1 A1 R2 | " +
      "F1 A1 R2 F1 A1 R2 | F1 G1 R2 F1 G1 R2 | E1 G1 R2 E1 G1 R2 | E1 A1 R2 E1 A1 R2 | " +
      "D1 A1 R2 D1 A1 R2 | D1 F1 R2 D1 F1 R2 | C1 G1 R2 C1 G1 R2 | C1 Bb1 R2 C1 Bb1 R2 | " +
      "C1 A1 R2 C1 A1 R2 | C1 G1 R2 C1 G1 R2 | C1 G1 R2 C1 G1 R2 | F8",
    rightBars = "R2 C1 F1 R2 C1 F1 | R2 D1 G1 R2 D1 G1 | R2 C1 G1 R2 C1 G1 | R2 C1 F1 R2 C1 F1 | " +
      "R2 D1 A1 R2 D1 A1 | R2 D1 B1 R2 D1 B1 | R2 C1 G1 R2 C1 G1 | R2 C1 F1 R2 C1 F1 | " +
      "R2 C1 F1 R2 C1 F1 | R2 G1 B1 R2 G1 B1 | R2 E1 G1 R2 E1 G1 | R2 E1 G1 R2 E1 G1 | " +
      "R2 D1 F1 R2 D1 F1 | R2 D1 Bb1 R2 D1 Bb1 | R2 E1 Bb1 R2 E1 Bb1 | C1 F1 A1 F1 F4",
    leftOpening = 4,
    rightOpening = 1,
  ),

  // J. S. Bach — Two-Part Invention No. 1 in C major, BWV 772 (Public Domain).
  // Opening two-voice imitation in C major over a tonic pedal downbeat, staying naturally within C–B in each hand.
  SongChart(
    id = "invention-no-1-two-hands",
    title = "Invention No. 1, BWV 772 (Two Hands)",
    composer = "J. S. Bach",
    bpm = 82,
    leftBars = "C2 R3 C1 D1 E1 | F1 D1 E1 C1 G F1 E1 | D1 C1 D1 E1 F1 D1 E1 C1 | G1 A1 B1 G1 A1 F#1 G1 D1 | " +
      "E1 G1 F#1 A1 G1 B1 A1 F#1 | G1 D1 E1 C1 D1 B1 C1 A1 | B1 G1 A1 F1 G1 E1 F1 D1 | E1 G1 D1 G1 C4",
    rightBars = "R1 C1 D1 E1 F1 D1 E1 C1 | G C B1 C1 D1 G1 | R1 G1 A1 B1 C1 A1 B1 G1 | D G F#1 G1 A1 D1 | " +
      "G1 B1 A1 C1 B1 G1 A1 F#1 | G2 R1 E1 F1 D1 E1 C1 | D1 B1 C1 A1 B1 G1 A1 F1 | G1 E1 F1 D1 C4",
    leftOpening = 5,
    rightOpening = 1,
  ),

  // J. S. Bach — Two-Part Invention No. 4 in D minor, BWV 775 (Public Domain).
  // Opening canonical phrases in 3/8 (notated in waltz eighths), all inside C#–Bb in both hands.
  SongChart(
    id = "invention-no-4-two-hands",
    title = "Invention No. 4, BWV 775 (Two Hands)",
    composer = "J. S. Bach",
    bpm = 96,
    leftBars = "R6 | R6 | D1 E1 F1 G1 A1 Bb1 | C#1 Bb1 A1 G1 F1 E1 | " +
      "F1 R1 A1 R1 D1 R1 | E1 F1 G1 A1 Bb1 G1 | A1 G1 F1 E1 D1 C#1 | D1 F1 E1 G1 F1 D1 | " +
      "G1 F1 E1 D1 C1 Bb1 | A1 G1 F1 E1 D1 C#1 | D1 F1 A1 G1 E1 C#1 | D6",
    rightBars = "D1 E1 F1 G1 A1 Bb1 | C#1 Bb1 A1 G1 F1 E1 | F1 R1 A1 R1 D1 R1 | E1 G1 F1 E1 D1 C#1 | " +
      "D1 E1 F1 G1 A1 F1 | G1 A1 Bb1 G1 E1 G1 | F1 E1 D1 C#1 D1 E1 | F1 D1 G1 E1 A1 F1 | " +
      "Bb1 A1 G1 F1 E1 G1 | F1 E1 D1 F1 E1 G1 | F1 D1 F1 E1 G1 E1 | D6",
    meter = SongMeter.WALTZ,
    leftOpening = 5,
    rightOpening = 1,
  ),

  // J. S. Bach — Musette in D, BWV Anh. 126 (Public Domain).
  // Transposed to C major with the drone bass in the left hand and lively dance tune in the right.
  SongChart(
    id = "musette-in-d-two-hands",
    title = "Musette in D (Two Hands)",
    composer = "J. S. Bach",
    bpm = 100,
    leftBars = "C G C G | C G C G | C G C G | G D C G | " +
      "C G C G | C G C G | C G C G | G D C4 | " +
      "D A D A | D A D A | D A D A | G D A D | " +
      "C G C G | C G C G | C G C G | G D C4",
    rightBars = "G4 F1 E1 D1 C1 | G4 F1 E1 D1 C1 | E1 F1 G F E | D G E C | " +
      "G4 F1 E1 D1 C1 | G4 F1 E1 D1 C1 | E1 F1 G F E | D G C4 | " +
      "F#1 G1 A F#1 G1 A | D A A4 | D A D A | G1 F#1 E1 D1 E A | " +
      "G4 F1 E1 D1 C1 | G4 F1 E1 D1 C1 | E1 F1 G F E | D G C4",
    leftOpening = 5,
    rightOpening = 5,
  ),

  // Johann Pachelbel — Canon in D (Public Domain, melody over the famous ground bass).
  // Transposed to F major so both the descending bass and flowing upper melody stay cleanly inside C–Bb.
  SongChart(
    id = "canon-in-d-two-hands",
    title = "Canon in D (Two Hands)",
    composer = "Johann Pachelbel",
    bpm = 80,
    leftBars = "F4 C4 | D4 A4 | Bb4 F4 | Bb4 C4 | " +
      "F4 C4 | D4 A4 | Bb4 F4 | Bb4 C4 | " +
      "F2 A2 C2 G2 | D2 F2 A2 E2 | Bb2 D2 F2 A2 | Bb2 D2 C2 G2 | " +
      "F4 C4 | D4 A4 | Bb4 C4 | F8",
    rightBars = "A4 G4 | F4 E4 | D4 C4 | D4 E4 | " +
      "F C D A | Bb F Bb C | A G F E | D C D E | " +
      "F1 A1 G1 F1 E1 G1 F1 E1 | D1 F1 E1 D1 C1 E1 D1 C1 | D1 F1 E1 D1 C1 A1 Bb1 C1 | D1 F1 G1 F1 E1 G1 F1 E1 | " +
      "F4 E4 | D4 C4 | D4 E4 | F8",
    leftOpening = 3,
    rightOpening = 4,
  ),

  // Ludwig van Beethoven — Für Elise, WoO 59 (Public Domain).
  // Transposed to C minor so both the famous A section and Eb-major B section fit cleanly across two octaves.
  SongChart(
    id = "fur-elise-two-hands",
    title = "Für Elise (Two Hands)",
    composer = "Beethoven",
    bpm = 108,
    leftBars = "R2 | R6 | C1 G1 R1 Eb1 G1 R1 | G1 B1 R1 G1 B1 R1 | C1 G1 R4 | " +
      "R6 | C1 G1 R1 Eb1 G1 R1 | G1 B1 R4 | C1 G1 C4 | " +
      "Eb1 Bb1 R4 | Bb1 F1 R4 | C1 G1 R4 | G1 D1 G2 R2 | " +
      "R6 | C1 G1 R1 Eb1 G1 R1 | G1 B1 R4 | C4",
    rightBars = "G1 F#1 | G1 F#1 G1 D1 F1 Eb1 | C2 R3 C1 | D2 R3 D1 | Eb2 R2 G1 F#1 | " +
      "G1 F#1 G1 D1 F1 Eb1 | C2 R3 C1 | D2 R1 Eb1 D1 R1 | C4 D1 Eb1 | " +
      "F2 G1 Ab1 G1 F1 | Eb2 F1 G1 F1 Eb1 | D2 Eb1 F1 Eb1 D1 | G2 R2 G1 F#1 | " +
      "G1 F#1 G1 D1 F1 Eb1 | C2 R3 C1 | D2 R1 Eb1 D1 R1 | C4",
    meter = SongMeter.WALTZ,
    pickup = 2,
    leftOpening = 5,
    rightOpening = 4,
  ),

  // Ludwig van Beethoven — Moonlight Sonata, Op. 27 No. 2, 1st mvt (Public Domain).
  // Transposed to C minor in 6/8 jig pulse so the left hand plays rolling triplets beneath the singing melody.
  SongChart(
    id = "moonlight-sonata-two-hands",
    title = "Moonlight Sonata, 1st mvt (Two Hands)",
    composer = "Beethoven",
    bpm = 58,
    leftBars = "C1 Eb1 G1 C1 Eb1 G1 | Bb1 Eb1 G1 Bb1 Eb1 G1 | Ab1 C1 Eb1 F1 Ab1 D1 | G1 C1 Eb1 G1 B1 F1 | " +
      "C1 Eb1 G1 C1 Eb1 G1 | C1 Gb1 A1 C1 Gb1 A1 | D1 Gb1 A1 D1 Gb1 A1 | G1 Bb1 D1 G1 Bb1 D1 | " +
      "Eb1 G1 Bb1 Eb1 G1 Bb1 | F1 Ab1 C1 F1 Ab1 C1 | G1 B1 D1 G1 B1 D1 | C1 Eb1 G1 C1 Eb1 G1 | " +
      "Ab1 C1 Eb1 Ab1 C1 Eb1 | F1 Ab1 D1 F1 Ab1 D1 | G1 C1 Eb1 G1 B1 D1 | C6",
    rightBars = "R4 G1 G1 | G4 G1 G1 | G3 Ab3 | G3 F2 G1 | " +
      "Eb6 | R4 Gb1 Gb1 | Gb4 Gb1 Gb1 | Gb3 G3 | " +
      "Bb4 Bb2 | B4 A2 | Bb4 Bb2 | G6 | " +
      "Ab4 G2 | F4 Eb2 | D4 D2 | C6",
    meter = SongMeter.JIG,
    leftOpening = 5,
    rightOpening = 3,
  ),

  // Frédéric Chopin — Prelude in E minor, Op. 28 No. 4 (Public Domain).
  // Transposed to C minor with Chopin's pulsing descending bass in the left hand and lyrical melody in the right.
  SongChart(
    id = "prelude-in-e-minor-two-hands",
    title = "Prelude in E minor, Op. 28 No. 4 (Two Hands)",
    composer = "Frédéric Chopin",
    bpm = 64,
    leftBars = "R2 | C1 G1 C1 G1 C1 G1 C1 G1 | B1 G1 B1 G1 B1 G1 B1 G1 | Bb1 G1 Bb1 G1 Bb1 G1 Bb1 G1 | A1 G1 A1 G1 A1 Gb1 A1 Gb1 | " +
      "Ab1 F1 Ab1 F1 Ab1 F1 Ab1 F1 | G1 F1 G1 F1 G1 F1 G1 F1 | G1 E1 G1 E1 G1 E1 G1 E1 | F1 D1 F1 D1 F1 D1 F1 D1 | " +
      "C1 G1 C1 G1 C1 G1 C1 G1 | B1 G1 B1 G1 B1 G1 B1 G1 | Bb1 G1 Bb1 G1 Bb1 G1 Bb1 G1 | A1 F1 A1 F1 Ab1 F1 Ab1 F1 | " +
      "G1 Eb1 G1 Eb1 G1 D1 G1 D1 | G1 C1 G1 C1 G1 B1 G1 B1 | C4 G4 | C6",
    rightBars = "G2 | G6 Ab2 | G6 Ab2 | G6 Ab2 | G6 Gb2 | " +
      "F6 G2 | F6 G2 | F6 E2 | D6 F2 | " +
      "G6 Ab2 | G6 Ab2 | G6 Ab2 | G2 Gb2 F2 D2 | " +
      "Eb6 F2 | Eb4 D4 | C4 B4 | C6",
    pickup = 2,
    leftOpening = 5,
    rightOpening = 3,
  ),

  // Pyotr Ilyich Tchaikovsky — Old French Song, Op. 39 No. 16 (Public Domain).
  // Transposed to D minor with a steady fifth-drone accompaniment in the left hand.
  SongChart(
    id = "old-french-song-two-hands",
    title = "Old French Song (Two Hands)",
    composer = "Pyotr Ilyich Tchaikovsky",
    bpm = 96,
    leftBars = "R2 | D2 A2 D2 A2 | D2 A2 D2 A2 | G2 D2 G2 D2 | D2 A2 D2 A2 | " +
      "G2 D2 G2 D2 | D2 A2 D2 A2 | A2 E2 A2 E2 | D2 A2 D2 R2 | " +
      "F2 C2 F2 C2 | G2 D2 G2 D2 | A2 E2 A2 E2 | D2 A2 D2 A2 | " +
      "G2 D2 G2 D2 | D2 A2 D2 A2 | A2 E2 A2 E2 | D6",
    rightBars = "D2 | F2 G2 A2 Bb2 | A6 A2 | G2 A2 Bb2 G2 | A6 A2 | " +
      "G2 A2 Bb2 G2 | A2 Bb1 A1 G2 F2 | E6 D2 | D4 R2 F2 | " +
      "A2 A2 G2 F2 | G6 G2 | A2 G2 F2 E2 | F6 D2 | " +
      "G2 A2 Bb2 G2 | A2 Bb1 A1 G2 F2 | E6 C#2 | D6",
    pickup = 2,
    leftOpening = 5,
    rightOpening = 1,
  ),

  // Traditional — House of the Rising Sun (Public Domain).
  // Classic 6/8 folk ballad in D minor with a rolling arpeggio accompaniment in the left hand.
  SongChart(
    id = "house-of-the-rising-sun-two-hands",
    title = "House of the Rising Sun (Two Hands)",
    composer = "Traditional",
    bpm = 64,
    leftBars = "R1 | D1 F1 A1 D1 F1 A1 | F1 A1 C1 F1 A1 C1 | G1 B1 D1 G1 B1 D1 | Bb1 D1 F1 Bb1 D1 F1 | " +
      "D1 F1 A1 D1 F1 A1 | F1 A1 C1 F1 A1 C1 | A1 C#1 E1 A1 C#1 E1 | A1 C#1 E1 A1 C#1 E1 | " +
      "D1 F1 A1 D1 F1 A1 | F1 A1 C1 F1 A1 C1 | G1 B1 D1 G1 B1 D1 | Bb1 D1 F1 Bb1 D1 F1 | " +
      "D1 F1 A1 D1 F1 A1 | A1 C#1 E1 A1 C#1 E1 | D1 F1 A1 D1 F1 A1 | D5",
    rightBars = "D1 | D3 F1 G1 A1 | A4 G1 F1 | G4 G1 F1 | D4 R1 F1 | " +
      "A4 A1 Bb1 | A4 G1 F1 | E6 | E4 R1 A1 | " +
      "Bb4 A1 G1 | A4 G1 F1 | G4 F1 E1 | D4 R1 D1 | " +
      "F4 E1 D1 | E4 C#1 E1 | D6 | D5",
    meter = SongMeter.JIG,
    pickup = 1,
    leftOpening = 5,
    rightOpening = 1,
  ),

  // Traditional (Russian Folk, 1861) — Korobeiniki (Public Domain).
  // Energetic D-minor dance over a driving oom-pah bass line, fitting D–Bb without octave folding.
  SongChart(
    id = "korobeiniki-two-hands",
    title = "Korobeiniki (Two Hands)",
    composer = "Traditional · Russian",
    bpm = 124,
    leftBars = "D2 A2 D2 A2 | D2 A2 D2 A2 | A2 E2 A2 E2 | D2 A2 D2 A2 | " +
      "G2 D2 G2 D2 | D2 A2 D2 A2 | A2 E2 A2 E2 | D2 A2 D4 | " +
      "D2 A2 D2 A2 | D2 A2 D2 A2 | A2 E2 A2 E2 | D2 A2 D2 A2 | " +
      "G2 D2 G2 D2 | D2 A2 D2 A2 | A2 E2 A2 E2 | D2 A2 D4",
    rightBars = "A2 E1 F1 G2 F1 E1 | D2 D1 F1 A2 G1 F1 | E3 F1 G2 A2 | F2 D2 D4 | " +
      "R2 G3 Bb1 A2 | G1 F1 E3 F1 G2 | A2 F2 D2 D2 | R4 A2 G2 | " +
      "A2 E1 F1 G2 F1 E1 | D2 D1 F1 A2 G1 F1 | E3 F1 G2 A2 | F2 D2 D4 | " +
      "R2 G3 Bb1 A2 | G1 F1 E3 F1 G2 | A2 F2 D2 C#2 | D8",
    leftOpening = 5,
    rightOpening = 4,
  ),

  // Traditional (Japanese Folk) — Sakura Sakura (Public Domain).
  // Pentatonic In-sen scale in D (D, Eb, G, A, Bb) with gentle koto resonance in the left hand.
  SongChart(
    id = "sakura-sakura-two-hands",
    title = "Sakura Sakura (Two Hands)",
    composer = "Traditional · Japanese",
    bpm = 72,
    leftBars = "D4 A4 | D4 A4 | D4 Eb4 | D4 A4 | " +
      "D4 Bb4 | D4 A4 | D4 A4 | D4 A4 | " +
      "D4 Eb4 | D4 A4 | D4 Bb4 | D4 A4 | " +
      "G4 Eb4 | D8",
    rightBars = "G2 G2 A4 | G2 G2 A4 | G2 A2 Bb2 A2 | G2 A1 G1 Eb4 | " +
      "D2 Eb2 D2 Eb2 | D2 G2 A4 | G2 G2 A4 | G2 G2 A4 | " +
      "G2 A2 Bb2 A2 | G2 A1 G1 Eb4 | D2 Eb2 G2 Eb2 | D2 Eb1 D1 A4 | " +
      "G2 A2 Bb1 A1 Eb2 | D8",
    leftOpening = 5,
    rightOpening = 3,
  ),

  // Traditional (English Folk) — Scarborough Fair (Public Domain).
  // Dorian waltz transposed to C Dorian (C, D, Eb, F, G, A, Bb) over a flowing three-beat bass.
  SongChart(
    id = "scarborough-fair-two-hands",
    title = "Scarborough Fair (Two Hands)",
    composer = "Traditional · English",
    bpm = 96,
    leftBars = "C2 G2 C2 | C2 G2 C2 | Bb2 F2 Bb2 | C2 G2 C2 | " +
      "C2 G2 C2 | Eb2 Bb2 Eb2 | F2 C2 F2 | G2 D2 G2 | " +
      "Eb2 Bb2 Eb2 | Eb2 Bb2 Eb2 | Bb2 F2 Bb2 | C2 G2 C2 | " +
      "F2 C2 F2 | C2 G2 C2 | Bb2 F2 G2 | C6",
    rightBars = "C4 C2 | G4 G2 | D3 Eb1 D2 | C6 | " +
      "R4 G2 | Bb4 Bb2 | A2 G2 F2 | G6 | " +
      "R4 Bb2 | Bb4 Bb2 | Bb2 A2 G2 | F2 D2 C2 | " +
      "C6 | C4 G2 | F3 Eb1 D2 | C6",
    meter = SongMeter.WALTZ,
    leftOpening = 5,
    rightOpening = 1,
  ),

  // Piano Reflex original — Midnight Twelve-Bar (12-bar blues in C with walking bass and blues riffs).
  SongChart(
    id = "midnight-twelve-bar",
    title = "Midnight Twelve-Bar (Two Hands)",
    composer = "Piano Reflex original",
    bpm = 96,
    leftBars = "C2 E2 G2 A2 | Bb2 A2 G2 E2 | C2 E2 G2 A2 | Bb2 A2 G2 E2 | " +
      "F2 A2 C2 A2 | F2 A2 Bb2 A2 | C2 E2 G2 A2 | Bb2 A2 G2 E2 | " +
      "G2 B2 D2 F2 | F2 A2 C2 Eb2 | C2 E2 G2 A2 | G2 F2 D2 G2",
    rightBars = "R2 Eb1 E1 G2 E2 | C2 Eb1 E1 G4 | R2 G2 Bb2 G2 | F#1 F1 Eb2 C4 | " +
      "R2 F2 Ab2 F2 | C2 Eb2 F4 | R2 Eb1 E1 G2 Bb2 | G2 F1 Eb1 C4 | " +
      "R2 G2 B2 G2 | F2 Ab2 F2 Eb2 | C2 Eb1 E1 G2 E2 | G2 F2 D2 C2",
    leftOpening = 5,
    rightOpening = 2,
  ),

  // Piano Reflex original — Blue Line Boogie (driving eight-to-the-bar boogie-woogie in C).
  SongChart(
    id = "blue-line-boogie",
    title = "Blue Line Boogie (Two Hands)",
    composer = "Piano Reflex original",
    bpm = 114,
    leftBars = "C1 G1 E1 G1 A1 G1 Bb1 A1 | C1 G1 E1 G1 A1 G1 E1 G1 | C1 G1 E1 G1 A1 G1 Bb1 A1 | C1 G1 E1 G1 A1 G1 E1 G1 | " +
      "F1 A1 F1 A1 Bb1 A1 G1 F1 | F1 A1 F1 A1 Bb1 A1 G1 F1 | C1 G1 E1 G1 A1 G1 Bb1 A1 | C1 G1 E1 G1 A1 G1 E1 G1 | " +
      "G1 B1 G1 B1 A1 G1 F1 D1 | F1 A1 F1 A1 G1 F1 Eb1 C1 | C1 G1 E1 G1 A1 G1 Bb1 A1 | G1 B1 D1 F1 G2 C2",
    rightBars = "Eb1 E1 G2 Eb1 E1 G2 | Bb2 G2 E2 C2 | R2 G1 F#1 F1 Eb1 C2 | G2 F1 Eb1 C4 | " +
      "Ab1 A1 F2 Ab1 A1 F2 | C2 Eb2 F2 Ab2 | Eb1 E1 G2 Bb2 G2 | F#1 F1 Eb2 C4 | " +
      "B2 G2 F2 D2 | A2 F2 Eb2 C2 | Eb1 E1 G2 Bb1 A1 G2 | G2 F1 Eb1 C4",
    leftOpening = 5,
    rightOpening = 2,
  ),

  // Piano Reflex original — Velvet Bossa (syncopated bossa-nova bassline with cool major-7th melody).
  SongChart(
    id = "velvet-bossa",
    title = "Velvet Bossa (Two Hands)",
    composer = "Piano Reflex original",
    bpm = 104,
    leftBars = "C3 G1 G3 C1 | A3 E1 E3 A1 | D3 A1 A3 D1 | G3 D1 D3 G1 | " +
      "C3 G1 G3 C1 | A3 E1 E3 A1 | D3 A1 A3 D1 | G3 D1 G4 | " +
      "F3 C1 C3 F1 | E3 B1 B3 E1 | D3 A1 A3 D1 | G3 D1 D3 G1 | " +
      "C3 G1 G3 C1 | A3 E1 E3 A1 | D3 A1 G3 D1 | C8",
    rightBars = "R2 E3 G1 B2 | A2 G1 E1 E4 | R2 F3 A1 G2 | F2 E1 D1 D4 | " +
      "R2 E3 G1 B2 | A2 G1 F1 E4 | R2 F3 A1 B2 | A2 G1 F1 G4 | " +
      "R2 A3 G1 F2 | G2 F1 E1 E4 | R2 F3 E1 D2 | G2 A1 B1 G4 | " +
      "R2 E3 G1 B2 | A2 G1 E1 C4 | R2 F3 E1 D2 | E8",
    leftOpening = 5,
    rightOpening = 2,
  ),

  // Piano Reflex original — Rain on Glass (16-bar modern minimalist arpeggio study in A minor / C major).
  SongChart(
    id = "rain-on-glass",
    title = "Rain on Glass (Two Hands)",
    composer = "Piano Reflex original",
    bpm = 84,
    leftBars = "A1 E1 A1 E1 A1 E1 A1 E1 | F1 C1 F1 C1 F1 C1 F1 C1 | C1 G1 C1 G1 C1 G1 C1 G1 | G1 D1 G1 D1 G1 D1 G1 D1 | " +
      "A1 E1 A1 E1 A1 E1 A1 E1 | F1 C1 F1 C1 F1 C1 F1 C1 | D1 A1 D1 A1 D1 A1 D1 A1 | E1 B1 E1 B1 E1 B1 E1 B1 | " +
      "A1 E1 A1 E1 A1 E1 A1 E1 | F1 C1 F1 C1 F1 C1 F1 C1 | C1 G1 C1 G1 C1 G1 C1 G1 | G1 D1 G1 D1 G1 D1 G1 D1 | " +
      "D1 A1 D1 A1 D1 A1 D1 A1 | F1 C1 F1 C1 F1 C1 F1 C1 | E1 B1 E1 B1 E1 G#1 B1 E1 | A8",
    rightBars = "E4 C4 | A4 F4 | G4 E4 | D4 B4 | " +
      "E2 A2 C2 B2 | A2 F2 C2 A2 | F2 A2 D2 F2 | E2 G#2 B4 | " +
      "E1 A1 C1 B1 A1 E1 C1 E1 | F1 A1 C1 A1 F1 C1 A1 F1 | G1 E1 C1 E1 G1 E1 C1 G1 | B1 G1 D1 G1 B1 G1 D1 G1 | " +
      "A1 F1 D1 F1 A1 F1 D1 A1 | A1 F1 C1 F1 A1 F1 C1 A1 | B1 G#1 E1 G#1 B1 G#1 E1 B1 | A8",
    leftOpening = 1,
    rightOpening = 3,
  ),

  // Piano Reflex original — Dusk Engine (16-bar atmospheric minor-key waltz ostinato).
  SongChart(
    id = "dusk-engine",
    title = "Dusk Engine (Two Hands)",
    composer = "Piano Reflex original",
    bpm = 68,
    leftBars = "C2 G2 C2 | Ab2 Eb2 Ab2 | F2 C2 F2 | G2 D2 G2 | " +
      "C2 G2 C2 | Ab2 Eb2 Ab2 | Eb2 Bb2 Eb2 | G2 D2 G2 | " +
      "F2 C2 F2 | Ab2 Eb2 Ab2 | Bb2 F2 Bb2 | G2 D2 G2 | " +
      "C2 G2 C2 | Ab2 Eb2 Ab2 | F2 C2 G2 | C6",
    rightBars = "G4 Eb2 | Ab4 Eb2 | F4 C2 | D6 | " +
      "G4 Eb2 | Ab4 G2 | Bb4 G2 | D6 | " +
      "A4 F2 | Ab4 Eb2 | Bb4 F2 | G4 D2 | " +
      "G2 F2 Eb2 | Ab2 G2 F2 | Eb4 D2 | C6",
    meter = SongMeter.WALTZ,
    leftOpening = 5,
    rightOpening = 4,
  ),

  // Erik Satie — Gymnopédie No. 1 (Public Domain).
  // Transposed to E major with authentic three-note waltz chords in the left hand.
  SongChart(
    id = "gymnopedie-no-1-two-hands",
    title = "Gymnopédie No. 1 (Two Hands)",
    composer = "Erik Satie",
    bpm = 74,
    leftBars = "A2 (C# E G#)4 | E2 (G# B D#)4 | A2 (C# E G#)4 | E2 (G# B D#)4 | " +
      "A2 (C# E G#)4 | E2 (G# B D#)4 | A2 (C# E G#)4 | E2 (G# B D#)4 | " +
      "A2 (C# E G#)4 | E2 (G# B D#)4 | A2 (C# E G#)4 | E2 (G# B D#)4 | " +
      "F#2 (A C# E)4 | B2 (D# F# A)4 | E2 (G# B D#)4 | E2 (G# B)4",
    rightBars = "R6 | R6 | R2 G#2 B2 | A2 G#2 D#2 | " +
      "C#2 D#2 E2 | C#6 | G#6 | E6 | " +
      "R2 G#2 B2 | A2 G#2 D#2 | C#2 D#2 E2 | C#6 | " +
      "E6 | A6 | G#4 F#2 | E6",
    meter = SongMeter.WALTZ,
    leftOpening = 5,
    rightOpening = 2,
  ),

  // Piano Reflex original — Swingtime Blues (12-bar swung blues with left-hand shuffle dyads).
  SongChart(
    id = "swingtime-blues-two-hands",
    title = "Swingtime Blues (Two Hands)",
    composer = "Piano Reflex original",
    bpm = 104,
    leftBars = "(C G)1 (C G)1 (C A)1 (C A)1 (C G)1 (C G)1 (C A)1 (C G)1 | " +
      "(C G)1 (C G)1 (C A)1 (C A)1 (C G)1 (C G)1 (C A)1 (C G)1 | " +
      "(C G)1 (C G)1 (C A)1 (C A)1 (C G)1 (C G)1 (C A)1 (C G)1 | " +
      "(C G)1 (C G)1 (C A)1 (C Bb)1 (C A)1 (C G)1 (C E)1 (C G)1 | " +
      "(F A)1 (F A)1 (F Bb)1 (F Bb)1 (F A)1 (F A)1 (F Bb)1 (F A)1 | " +
      "(F A)1 (F A)1 (F Bb)1 (F Bb)1 (F A)1 (F A)1 (F Bb)1 (F A)1 | " +
      "(C G)1 (C G)1 (C A)1 (C A)1 (C G)1 (C G)1 (C A)1 (C G)1 | " +
      "(C G)1 (C G)1 (C A)1 (C A)1 (C G)1 (C G)1 (C A)1 (C G)1 | " +
      "(D G)1 (D G)1 (E G)1 (E G)1 (F G)1 (F G)1 (E G)1 (D G)1 | " +
      "(C F)1 (C F)1 (D F)1 (D F)1 (Eb F)1 (Eb F)1 (D F)1 (C F)1 | " +
      "(C G)1 (C G)1 (C A)1 (C A)1 (C G)1 (C G)1 (C A)1 (C G)1 | " +
      "(D G)2 (F G)2 (C G)4",
    rightBars = "R2 Eb1 E1 G2 E2 | C2 Eb1 E1 G4 | R2 G1 Bb1 (E G)2 E2 | F#1 F1 Eb2 C4 | " +
      "R2 F1 Ab1 (F A)2 F2 | C2 Eb1 F1 Ab4 | R2 Eb1 E1 G2 Bb2 | G2 F1 Eb1 C4 | " +
      "R2 G1 B1 (G B)2 G2 | F2 Ab1 F1 Eb2 C2 | C2 Eb1 E1 G2 E2 | G2 F1 D1 (C E)4",
    leftOpening = 5,
    rightOpening = 2,
    swing = 1f / 3f,
  ),
)
