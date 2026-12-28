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
    leftBars = "R1 | D3 F3 | C3 G3 | D3 F3 | A3 E3 | " +
      "D3 F3 | C3 G3 | Bb3 A3 | D5",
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
      "F1 A1 R2 F1 A1 R2 | F1 G1 R2 F1 G1 R2 | E1 G1 R2 E1 G1 R2 | E1 F1 R2 E1 F1 R2 | " +
      "D1 F1 R2 D1 F1 R2 | G1 D1 R2 G1 D1 R2 | C1 E1 R2 C1 E1 R2 | C1 Eb1 R2 C1 Eb1 R2 | " +
      "Bb1 D1 R2 Bb1 D1 R2 | Bb1 C#1 R2 Bb1 C#1 R2 | A1 C1 R2 A1 C1 R2 | F8",
    rightBars = "R2 C1 F1 R2 C1 F1 | R2 D1 G1 R2 D1 G1 | R2 C1 G1 R2 C1 G1 | R2 C1 F1 R2 C1 F1 | " +
      "R2 D1 A1 R2 D1 A1 | R2 B1 D1 R2 B1 D1 | R2 C1 G1 R2 C1 G1 | R2 A1 C1 R2 A1 C1 | " +
      "R2 A1 C1 R2 A1 C1 | R2 G1 B1 R2 G1 B1 | R2 G1 C1 R2 G1 C1 | R2 A1 C1 R2 A1 C1 | " +
      "R2 G1 D1 R2 G1 D1 | R2 G1 Bb1 R2 G1 Bb1 | R2 F1 C1 R2 F1 C1 | C1 F1 A1 F1 F4",
    leftOpening = 4,
    rightOpening = 1,
  ),

  // J. S. Bach — Two-Part Invention No. 1 in C major, BWV 772 (Public Domain).
  // Opening two-voice imitation in C major from the Mutopia score.
  SongChart(
    id = "invention-no-1-two-hands",
    title = "Invention No. 1, BWV 772 (Two Hands)",
    composer = "J. S. Bach",
    bpm = 82,
    leftBars = "C2 R3 C1 D1 E1 | F1 D1 E1 C1 G F1 E1 | D1 C1 D1 E1 F1 D1 E1 C1 | G1 A1 B1 G1 A1 F#1 G1 D1 | " +
      "E1 G1 F#1 A1 G1 B1 A1 F#1 | G1 D1 E1 C1 D1 B1 C1 A1 | B1 G1 A1 F1 G1 E1 F1 D1 | E1 G1 D1 G1 C4",
    rightBars = "R1 C1 D1 E1 F1 D1 E1 C1 | G C B1 C1 D1 G1 | R1 G1 A1 B1 C1 A1 B1 G1 | D G F#1 G1 A1 G1 | " +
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
      "F4 C4 | D4 A4 | Bb4 F4 | Bb4 C4 | " +
      "F4 C4 | D4 A4 | Bb4 C4 | F8",
    rightBars = "A4 G4 | F4 E4 | D4 C4 | D4 E4 | " +
      "F4 E4 | D4 C4 | Bb4 A4 | Bb4 G4 | " +
      "F1 G1 A1 G1 F1 D1 F1 E1 | D1 C1 D1 A1 G1 Bb1 A1 G1 | F1 D1 E1 G1 F1 G1 A1 G1 | Bb1 G1 A1 F1 D1 F1 G1 E1 | " +
      "F4 E4 | D4 C4 | D4 E4 | F8",
    leftOpening = 3,
    rightOpening = 4,
  ),

  // Ludwig van Beethoven — Für Elise, WoO 59 (Public Domain, Mutopia).
  // Transposed to C minor with authentic LH arpeggios and the Eb-major B section.
  SongChart(
    id = "fur-elise-two-hands",
    title = "Für Elise (Two Hands)",
    composer = "Beethoven",
    bpm = 108,
    leftBars = "R2 | R6 | C1 G1 C1 Eb1 G1 R1 | G1 G1 B1 G1 B1 R1 | C1 G1 C1 G1 R2 | " +
      "R6 | C1 G1 C1 Eb1 G1 R1 | G1 G1 B1 G1 R2 | C1 G1 C1 R3 | " +
      "Eb1 Bb1 Eb1 Bb1 R2 | Bb1 Bb1 D1 Ab1 R2 | C1 G1 C1 G1 R2 | G1 G1 B1 R3 | " +
      "R6 | C1 G1 C1 Eb1 G1 R1 | G1 G1 B1 G1 R2 | C4",
    rightBars = "G1 F#1 | G1 F#1 G1 D1 F1 Eb1 | C2 R3 C1 | D2 R3 D1 | Eb2 R2 G1 F#1 | " +
      "G1 F#1 G1 D1 F1 Eb1 | C2 R3 C1 | D2 R2 Eb1 D1 | C2 R1 D1 Eb1 F1 | " +
      "G3 R1 Ab1 G1 | F3 R1 G1 F1 | Eb3 R1 F1 Eb1 | D2 R2 G1 F#1 | " +
      "G1 F#1 G1 D1 F1 Eb1 | C2 R3 C1 | D2 R2 Eb1 D1 | C4",
    meter = SongMeter.WALTZ,
    pickup = 2,
    leftOpening = 5,
    rightOpening = 4,
  ),

  // Ludwig van Beethoven — Moonlight Sonata, Op. 27 No. 2, 1st mvt (Public Domain, Mutopia moonlight1-a4.ly).
  // Authentic 4/4 (alla breve) with rolling triplet eighths (subdivision = 3, 24 ticks/bar), transposed -1 st from C# minor to C minor.
  // Opens on m.1's iconic C-minor triplets and flows continuously through m.5–23 (all 19 bars of the exposition).
  SongChart(
    id = "moonlight-sonata-two-hands",
    title = "Moonlight Sonata, 1st mvt (Two Hands)",
    composer = "Beethoven",
    bpm = 54,
    leftBars = "G2 C2 Eb2 G2 C2 Eb2 G2 C2 Eb2 G2 C2 Eb2 | Eb2 G2 C2 G2 C2 Eb2 G2 C2 Eb2 G2 C2 Eb2 | G2 D2 F2 G2 D2 F2 G2 D2 F2 G2 D2 F2 | G2 C2 Eb2 G2 C2 Eb2 Ab2 C2 F2 Ab2 C2 F2 | " +
      "G2 Bb2 Eb2 G2 Bb2 Eb2 Ab2 Bb2 D2 Ab2 Bb2 D2 | G2 Bb2 Eb2 G2 Bb2 Eb2 G2 Bb2 Eb2 G2 Bb2 Eb2 | Gb2 Bb2 Eb2 Gb2 Bb2 Eb2 Gb2 Bb2 Eb2 Gb2 Bb2 Eb2 | Gb2 Bb2 E2 Gb2 Bb2 E2 Gb2 Bb2 E2 Gb2 Bb2 E2 | " +
      "Gb2 B2 Eb2 Gb2 Bb2 Eb2 Gb2 C2 Eb2 F2 C2 Eb2 | F2 Bb2 Db2 F2 Bb2 Db2 Gb2 Bb2 C2 Eb2 Bb2 C2 | F2 Bb2 Db2 F2 Bb2 Db2 F2 A2 C2 F2 A2 C2 | Bb2 Db2 F2 Bb2 Db2 F2 Bb2 D2 F2 Bb2 D2 F2 | " +
      "Bb2 Eb2 Gb2 Bb2 Eb2 Gb2 Bb2 Eb2 Gb2 Bb2 Eb2 Gb2 | Bb2 D2 F2 Bb2 D2 F2 Bb2 D2 F2 Bb2 D2 F2 | Bb2 Eb2 Gb2 Bb2 Eb2 Gb2 Bb2 Eb2 Gb2 Bb2 Eb2 Gb2 | Bb2 D2 F2 Bb2 D2 F2 Bb2 Db2 E2 Bb2 Db2 E2 | " +
      "Bb2 C2 G2 Bb2 C2 G2 Ab2 C2 F2 Ab2 C2 F2 | Gb2 Bb2 Db2 Gb2 Bb2 Db2 F2 Ab2 D2 F2 Ab2 D2 | C2 F2 Ab2 C2 F2 Ab2 C2 F2 G2 C2 E2 G2 | F2 Ab2 C2 F2 Ab2 C2 F12",
    rightBars = "R24 | R18 G4 G2 | G18 G4 G2 | G12 Ab12 | " +
      "G12 F6 Bb6 | Eb24 | R18 Gb4 Gb2 | Gb18 Gb4 Gb2 | " +
      "Gb18 F6 | F12 Gb6 Eb6 | F12 F12 | Bb18 Bb6 | " +
      "B18 A6 | Bb18 Bb6 | B18 A6 | Bb12 Bb12 | " +
      "Bb12 Ab12 | Gb12 F12 | C12 C6 C6 | F24",
    subdivision = 3,
    leftOpening = 3,
    rightOpening = 3,
  ),

  // Frédéric Chopin — Prelude in E minor, Op. 28 No. 4 (Public Domain, Mutopia Chop-28-4.mid).
  // Transposed -2 st to D minor with Chopin's authentic repeating left-hand chords and sighing melody.
  SongChart(
    id = "prelude-in-e-minor-two-hands",
    title = "Prelude in E minor, Op. 28 No. 4 (Two Hands)",
    composer = "Frédéric Chopin",
    bpm = 62,
    leftBars = "R2 | (D F A)1 (D F A)1 (D F A)1 (D F A)1 (D F A)1 (D F A)1 (D F A)1 (D F A)1 | (D F A)1 (D F A)1 (D E G)1 (D E G)1 (D E G)1 (D E G)1 (D E G)1 (D E G)1 | (C# E G)1 (C# E G)1 (C# Eb G)1 (C# Eb G)1 (C# Eb G)1 (C# Eb G)1 (C# Eb G)1 (C# Eb G)1 | (C Eb F#)1 (C Eb F#)1 (C D F#)1 (C D F#)1 (C D F#)1 (C D F#)1 (C D F#)1 (C D F#)1 | " +
      "(B D F)1 (B D F)1 (Bb D F)1 (Bb D F)1 (Bb D F)1 (Bb D F)1 (Bb D F)1 (Bb D F)1 | (Bb D E)1 (Bb D E)1 (Bb D E)1 (Bb D E)1 (Bb D E)1 (Bb D E)1 (Bb D E)1 (Bb D E)1 | (Bb C# E)1 (Bb C# E)1 (Bb C E)1 (Bb C E)1 (Bb C E)1 (Bb C E)1 (Bb C E)1 (Bb C E)1 | (Bb C E)1 (Bb C E)1 (Bb C Eb)1 (Bb C Eb)1 (Bb C Eb)1 (Bb C Eb)1 (Bb C Eb)1 (Bb C Eb)1 | " +
      "(A C Eb)1 (A C Eb)1 (A Bb D)1 (A Bb D)1 (G Bb D)1 (G Bb D)1 (G Bb D)1 (G Bb D)1 | (G Bb D)1 (G Bb D)1 (G A D)1 (G A D)1 (G A C#)1 (G A C#)1 (G A C#)1 (G A C#)1 | (G Bb D)1 (G Bb D)1 (G A C#)1 (G A C#)1 (G A C#)1 (G A C#)1 (G A C#)1 (G A C#)1 | (G Bb D)1 (G Bb D)1 (G A C#)1 (G A C#)1 (G A C#)1 (G A C#)1 (G A C#)1 (G A C#)1 | " +
      "(D F A)1 (D F A)1 (D F A)1 (D F A)1 (D F A)1 (D F A)1 (D F A)1 (D F A)1 | (D F A)1 (D F A)1 (D E G)1 (D E G)1 (D E G)1 (D E G)1 (D E G)1 (D E G)1 | (C# Eb G)1 (C# Eb G)1 (C Eb F#)1 (C Eb F#)1 (C D F#)1 (C D F#)1 (C D F#)1 (C D F#)1 | (D F A)6",
    rightBars = "A2 | A6 Bb2 | A6 Bb2 | A6 Bb2 | A6 Ab2 | " +
      "G6 A2 | G6 A2 | G6 A2 | G6 Gb2 | " +
      "F#4 G1 A1 C1 Bb1 | D2 G2 E4 | G2 E6 | A2 F1 E1 Bb1 A1 C#1 E1 | " +
      "A6 Bb2 | A6 Bb2 | A6 Ab2 | D6",
    pickup = 2,
    leftOpening = 5,
    rightOpening = 4,
  ),

  // Pyotr Ilyich Tchaikovsky — Old French Song, Op. 39 No. 16 (Public Domain, Mutopia 16OldFrenchSong.ly).
  // Complete 24-bar A–B–A transposed -7 st from G minor to C minor with quarter-note pulse and fifth-drone bass.
  SongChart(
    id = "old-french-song-two-hands",
    title = "Old French Song (Two Hands)",
    composer = "Pyotr Ilyich Tchaikovsky",
    bpm = 104,
    leftBars = "R2 | C4 G4 | C4 G4 | F4 C4 | C4 G4 | " +
      "F4 C4 | C4 G4 | F4 G4 | C4 G4 | " +
      "Eb4 Bb4 | Eb4 Bb4 | F4 C4 | G4 D4 | " +
      "G4 D4 | F4 C4 | C4 G4 | G4 D4 | " +
      "C4 G4 | C4 G4 | F4 C4 | C4 G4 | " +
      "F4 C4 | C4 G4 | F4 G4 | C6",
    rightBars = "G2 | C2 D2 Eb2 F2 | G6 G2 | F2 G2 Ab2 F2 | G6 G2 | " +
      "F2 G2 Ab2 F2 | G2 Ab1 G1 F2 Eb2 | D7 C1 | C6 R2 | " +
      "C4 C2 D2 | Eb6 Eb2 | F4 F4 | D6 D2 | " +
      "G6 G2 | Ab2 Bb1 Ab1 G2 F2 | Eb4 D2 C2 | D6 G2 | " +
      "C2 D2 Eb2 F2 | G6 G2 | F2 G2 Ab2 F2 | G6 G2 | " +
      "F2 G2 Ab2 F2 | G2 Ab1 G1 F2 Eb2 | D7 C1 | C6",
    pickup = 2,
    leftOpening = 5,
    rightOpening = 4,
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
      "A4 A1 G1 | A4 G1 F1 | E6 | E4 R1 A1 | " +
      "G4 A1 G1 | A4 G1 F1 | G4 F1 E1 | D4 R1 D1 | " +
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
    rightBars = "A2 E1 F1 G2 F1 E1 | D2 D1 F1 A2 G1 F1 | E3 G1 A2 G2 | F2 D2 D4 | " +
      "R2 G3 Bb1 A2 | G1 F1 E3 G1 A2 | G2 F2 D2 D2 | R4 A2 G2 | " +
      "A2 E1 F1 G2 F1 E1 | D2 D1 F1 A2 G1 F1 | E3 G1 A2 G2 | F2 D2 D4 | " +
      "R2 G3 Bb1 A2 | G1 F1 E3 G1 A2 | G2 F2 D2 C#2 | D8",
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

  // Erik Satie — Gymnopédie No. 1 (Public Domain, Mutopia gymnopedie_1.ly).
  // Transposed +2 st to E major with authentic three-note waltz chords in the left hand.
  SongChart(
    id = "gymnopedie-no-1-two-hands",
    title = "Gymnopédie No. 1 (Two Hands)",
    composer = "Erik Satie",
    bpm = 74,
    leftBars = "A2 (C# E G#)4 | E2 (G# B D#)4 | A2 (C# E G#)4 | E2 (G# B D#)4 | " +
      "A2 (C# E G#)4 | E2 (G# B D#)4 | A2 (C# E G#)4 | E2 (G# B D#)4 | " +
      "A2 (C# E G#)4 | E2 (G# B D#)4 | A2 (C# E G#)4 | E2 (G# B D#)4 | " +
      "G#2 (B D# G#)4 | C#2 (E G# B)4 | F#2 (A C# E)4 | E2 (G# B)4",
    rightBars = "R6 | R6 | R2 G#2 B2 | A2 G#2 D#2 | " +
      "C#2 D#2 E2 | B6 | G#6 | G#6 | " +
      "R2 G#2 B2 | A2 G#2 D#2 | C#2 D#2 E2 | B6 | " +
      "D#6 | G#6 | F#4 D#2 | E6",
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

  // Erik Satie — Gnossienne No. 1 (Public Domain, Mutopia Gnossienne/no_1).
  // Transposed to C minor with hypnotic bass-and-chord pulse and held melody, zero clashes and zero leaps.
  SongChart(
    id = "gnossienne-no-1-two-hands",
    title = "Gnossienne No. 1 (Two Hands)",
    composer = "Erik Satie",
    bpm = 80,
    leftBars = "C2 (Eb G)4 (Eb G)2 | C2 (Eb G)4 (Eb G)2 | C2 (Eb G)4 (Eb G)2 | C2 (Eb G)4 (Eb G)2 | " +
      "C2 (Eb G)4 (Eb G)2 | C2 (Eb G)4 (Eb G)2 | G2 (Bb D)4 (Bb D)2 | C2 (Eb G)4 (Eb G)2 | " +
      "F2 (Ab C)4 (Ab C)2 | F2 (Ab C)4 (Ab C)2 | C2 (Eb G)4 (Eb G)2 | C2 (Eb G)4 (Eb G)2 | " +
      "C2 (Eb G)4 (Eb G)2 | C2 (Eb G)4 (Eb G)2 | G2 (Bb D)4 (Bb D)2 | C2 (Eb G)4 C2",
    rightBars = "R2 G1 Bb1 A2 G2 | F#4 F#4 | R2 G1 Bb1 A2 G2 | C4 C4 | " +
      "R2 G1 Bb1 A2 G2 | F#4 D4 | D2 D6 | D2 C6 | " +
      "F4 D4 | F4 D4 | D2 C6 | C8 | " +
      "R2 G1 Bb1 A2 G2 | F#4 D4 | D2 D6 | D2 C6",
    leftOpening = 5,
    rightOpening = 3,
  ),

  // Frédéric Chopin — Prelude in A major, Op. 28 No. 7 (Public Domain, Mutopia Chop-28-7).
  // Complete 16-bar piece in original A major with authentic dotted-eighth + sixteenth rhythm (subdivision = 2).
  SongChart(
    id = "prelude-in-a-major-two-hands",
    title = "Prelude in A major, Op. 28 No. 7 (Two Hands)",
    composer = "Frédéric Chopin",
    bpm = 84,
    leftBars = "R4 | E4 (E G#)4 (E G#)4 | (E G#)8 R4 | A4 (A E)4 (A E)4 | (A E)8 R4 | " +
      "E4 (B E)4 (B E)4 | (B E)8 R4 | A4 (A E)4 (A E)4 | (A E)8 R4 | " +
      "E4 (E G#)4 (E G#)4 | (E G#)8 R4 | A4 (A E)4 (A E)4 | (C# E F#)8 R4 | " +
      "B4 (D F#)4 (B D F#)4 | (B D E)8 R4 | A4 (A E)4 (A E)4 | (A E)8",
    rightBars = "E4 | C#3 D1 B4 B4 | B8 F#4 | D#3 E1 A4 A4 | A8 C#4 | " +
      "A#3 B1 D4 D4 | D8 G#4 | G#3 A1 C#4 C#4 | C#8 E4 | " +
      "C#3 D1 B4 B4 | B8 F#4 | D#3 E1 C#4 C#4 | C#8 C#4 | " +
      "C#3 D1 F#4 F#4 | F#8 G#4 | B3 A1 A4 A4 | A8",
    meter = SongMeter.WALTZ,
    pickup = 4,
    leftOpening = 5,
    rightOpening = 2,
    subdivision = 2,
  ),

  // Frédéric Chopin — Prelude in C minor, Op. 28 No. 20 (Public Domain, Mutopia Chop-28-20).
  // Complete 13-bar solemn chordal prelude in original C minor with dotted-eighth + sixteenth rhythm (subdivision = 2).
  SongChart(
    id = "prelude-in-c-minor-two-hands",
    title = "Prelude in C minor, Op. 28 No. 20 (Two Hands)",
    composer = "Frédéric Chopin",
    bpm = 48,
    leftBars = "C4 F4 G4 (C G)4 | Ab4 Db4 Eb4 Ab4 | G4 C4 F4 C4 | (D A)4 G4 D4 G4 | " +
      "C4 C4 B4 Bb4 | A4 Ab4 G4 F4 | Eb4 F4 B4 C4 | Ab4 Db4 G4 C4 | " +
      "C4 C4 B4 Bb4 | A4 Ab4 G4 F4 | Eb4 F4 B4 C4 | Ab4 Db4 G4 C4 | (C G)16",
    rightBars = "G4 Ab4 G3 F1 Eb4 | Eb4 F4 Eb3 Db1 C4 | D4 E4 G3 F1 Eb4 | D4 G4 B3 A1 G4 | " +
      "Eb4 Eb4 D4 D4 | C4 D4 B3 A1 G4 | C4 Ab4 G3 F1 Eb4 | Eb4 F4 Eb3 D1 C4 | " +
      "Eb4 Eb4 D4 D4 | C4 D4 B3 A1 G4 | C4 Ab4 G3 F1 Eb4 | Eb4 F4 Eb3 D1 C4 | C16",
    leftOpening = 5,
    rightOpening = 4,
    subdivision = 2,
  ),

  // Johann Strauss II — The Blue Danube, Op. 314 (Public Domain, Mutopia StraussJJ/O314).
  // Classic Viennese waltz opening in original D major with beat-1 bass and oom-pah-pah chords: zero clashes, zero leaps.
  SongChart(
    id = "blue-danube-two-hands",
    title = "The Blue Danube (Two Hands)",
    composer = "Johann Strauss II",
    bpm = 136,
    leftBars = "R2 | R6 | D2 (F# A)2 (F# A)2 | D2 (F# A)2 (F# A)2 | D2 (F# A)2 (F# A)2 | " +
      "D2 (F# A)2 (F# A)2 | E2 (G A)2 (G A)2 | E2 (G A)2 (G A)2 | E2 (G A)2 (G A)2 | " +
      "E2 (G A)2 (G A)2 | E2 (G A)2 (G A)2 | E2 (G A)2 (G A)2 | E2 (G A)2 (G A)2 | " +
      "E2 (G A)2 (G A)2 | D2 (F# A)2 (F# A)2 | D2 (F# A)2 (F# A)2 | D4",
    rightBars = "D2 | D2 F#2 A2 | A4 A2 | A4 F#2 | F#4 D2 | " +
      "D2 F#2 A2 | A4 A2 | A4 G2 | G4 C#2 | " +
      "C#2 E2 B2 | B4 B2 | B4 G2 | G4 C#2 | " +
      "C#2 E2 B2 | B4 B2 | B4 F#2 | D4",
    meter = SongMeter.WALTZ,
    pickup = 2,
    leftOpening = 5,
    rightOpening = 1,
  ),

  // Robert Schumann — The Happy Farmer, Op. 68 No. 10 (Public Domain, Mutopia schumann-op68-10-gai-laboureur).
  // Original key of F major with upbeat pickup: left hand carries the cheerful melody under crisp right-hand chords.
  SongChart(
    id = "happy-farmer-two-hands",
    title = "The Happy Farmer (Two Hands)",
    composer = "Robert Schumann",
    bpm = 96,
    leftBars = "C1 | F3 A1 C3 F1 | Bb1 D1 F1 D1 C3 A1 | Bb1 G1 E1 Bb1 A1 F1 C1 A1 | E2 D2 C2 R1 C1 | " +
      "F3 A1 C3 F1 | Bb1 D1 F1 D1 C3 A1 | Bb1 G1 E1 Bb1 A1 F1 C1 A1 | E2 D2 C2 R1 C1 | " +
      "G3 F1 E3 C1 | G1 F1 E1 D1 E3 C1 | F3 A1 C3 F1 | Bb1 D1 F1 D1 C3 A1 | " +
      "Bb1 G1 E1 Bb1 A1 F1 C1 A1 | G2 E2 F2 R1 C1 | G3 F1 E3 C1 | G1 F1 E1 D1 E3 C1 | " +
      "F3 A1 C3 F1 | Bb1 D1 F1 D1 C3 A1 | Bb1 G1 E1 Bb1 A1 F1 C1 A1 | G2 E2 F3",
    rightBars = "R1 | R1 (C F A)1 (C F A)1 R2 (C F A)1 (C F A)1 R1 | R1 (D F Bb)1 (D F Bb)1 R2 (C F A)1 (C F A)1 R1 | " +
      "R1 (C E Bb)1 (C E Bb)2 R1 (C F A)1 (C F A)2 | R1 (C G)1 R1 (F G B)1 R1 (C E G)1 (C E G)2 | " +
      "R1 (C F A)1 (C F A)1 R2 (C F A)1 (C F A)1 R1 | R1 (D F Bb)1 (D F Bb)1 R2 (C F A)1 (C F A)1 R1 | " +
      "R1 (C E Bb)1 (C E Bb)2 R1 (C F A)1 (C F A)2 | R1 (C G)1 R1 (F G B)1 R1 (C E G)1 (C E G)1 C1 | " +
      "Bb3 A1 G3 C1 | Bb1 A1 G1 F1 G3 C1 | F3 A1 C3 F1 | Bb1 D1 F1 D1 C3 R1 | " +
      "R1 (C E Bb)1 (C E Bb)2 R1 (C F A)1 (C F A)2 | R1 (D G)1 R1 (C E Bb)1 R1 (C F A)1 (C F A)1 C1 | " +
      "Bb3 A1 G3 C1 | Bb1 A1 G1 F1 G3 C1 | F3 A1 C3 F1 | Bb1 D1 F1 D1 C3 R1 | " +
      "R1 (C E Bb)1 (C E Bb)2 R1 (C F A)1 (C F A)2 | R1 (D G)1 R1 (C E Bb)1 R1 (C F A)2",
    pickup = 1,
    leftOpening = 5,
    rightOpening = 1,
  ),

  // Johannes Brahms — Wiegenlied (Lullaby), Op. 49 No. 4 (Public Domain, Mutopia LullabyBrahms-C).
  // Complete 16-bar lullaby in Bb major with gentle swaying left-hand waltz accompaniment: zero clashes.
  SongChart(
    id = "wiegenlied-two-hands",
    title = "Wiegenlied (Lullaby) (Two Hands)",
    composer = "Johannes Brahms",
    bpm = 84,
    leftBars = "R2 | Bb2 (D F)4 | Bb2 (D F)4 | Bb2 (D F)4 | C2 (Eb F)4 | " +
      "C2 (Eb F)4 | C2 (Eb F)4 | F2 (Eb A)4 | Bb4 Bb2 | " +
      "Eb2 (G Bb)4 | Bb2 (D F)4 | C2 (Eb F)4 | Bb4 Bb2 | " +
      "Eb2 (G Bb)4 | Bb2 (D F)4 | C2 F4 | Bb4",
    rightBars = "D1 D1 | F3 D1 D2 | F4 D1 F1 | Bb2 A3 G1 | G2 F2 C1 D1 | " +
      "Eb2 C2 C1 D1 | Eb2 R2 C1 Eb1 | A1 G1 F2 A2 | Bb2 R2 Bb1 Bb1 | " +
      "Bb4 G1 Eb1 | F4 D1 Bb1 | Eb2 F2 G2 | D1 F3 Bb1 Bb1 | " +
      "Bb4 G1 Eb1 | F4 D1 Bb1 | Eb1 F1 D2 C2 | Bb4",
    meter = SongMeter.WALTZ,
    pickup = 2,
    leftOpening = 5,
    rightOpening = 2,
  ),

  // Christian Petzold — Minuet in G, BWV Anh. 114 (Public Domain, Mutopia anna-magdalena-04).
  // Complete opening strain in D major with clean two-voice counterpoint: zero clashes.
  SongChart(
    id = "minuet-in-g-two-hands",
    title = "Minuet in G (Two Hands)",
    composer = "Christian Petzold",
    bpm = 100,
    leftBars = "D4 E | F#6 | G6 | F#6 | " +
      "E6 | D6 | A F# D | A A1 G1 F#1 E1 | " +
      "F#4 E | D F# D | G6 | F# G1 F#1 E1 D1 | " +
      "E4 C# | D4 F# | G A A | D4 D",
    rightBars = "A D1 E1 F#1 G1 | A D D | B G1 A1 B1 C#1 | D D D | " +
      "G A1 G1 F#1 E1 | F# G1 F#1 E1 D1 | C# D1 E1 F#1 D1 | E6 | " +
      "A D1 E1 F#1 G1 | A D D | B G1 A1 B1 C#1 | D D D | " +
      "G A1 G1 F#1 E1 | F# G1 F#1 E1 D1 | E F#1 E1 D1 C#1 | D6",
    meter = SongMeter.WALTZ,
    leftOpening = 5,
    rightOpening = 4,
  ),

  // Christian Petzold — Minuet in G minor, BWV Anh. 115 (Public Domain, Mutopia anna-magdalena-05).
  // Opening strain in C minor with authentic Bach-Gesellschaft bass line.
  SongChart(
    id = "minuet-in-g-minor-two-hands",
    title = "Minuet in G minor (Two Hands)",
    composer = "Christian Petzold",
    bpm = 96,
    leftBars = "C6 | Bb6 | Ab6 | G G1 F1 Eb1 D1 | " +
      "C4 D | Eb4 C | D B C | G G1 F1 Eb1 D1 | " +
      "C6 | Bb6 | Ab6 | G G1 F1 E1 D1 | " +
      "E4 C | F D Bb | Eb Ab Bb | Eb Eb4",
    rightBars = "Eb D C | D G G | C C1 D1 Eb1 F1 | G6 | " +
      "Ab Bb1 Ab1 G1 F1 | G Ab1 G1 F1 Eb1 | F G1 F1 Eb1 F1 | D6 | " +
      "Eb D C | D G G | C C1 D1 Eb1 F1 | G6 | " +
      "Bb C1 Bb1 Ab1 G1 | Ab Bb1 Ab1 G1 F1 | G C F | Eb6",
    meter = SongMeter.WALTZ,
    leftOpening = 5,
    rightOpening = 2,
  ),

  // J. S. Bach — Little Prelude in C major, BWV 939 (Public Domain, Mutopia bwv-939).
  // Complete 16-bar keyboard prelude transposed to G major with crisp Baroque imitation.
  SongChart(
    id = "little-prelude-bwv-939-two-hands",
    title = "Little Prelude, BWV 939 (Two Hands)",
    composer = "J. S. Bach",
    bpm = 96,
    leftBars = "G8 | R8 | R8 | R1 G1 B1 D1 B1 G1 G1 B1 | " +
      "C#1 A1 C#1 E1 C#1 A1 A1 C#1 | D4 R D | E1 E1 G1 B1 G1 E1 D1 B1 | C#4 R A | " +
      "D D D D | D D D D | D D D D | D1 D1 F#1 A1 F#1 D1 C1 A1 | " +
      "B1 G1 B1 D1 B1 G1 G1 B1 | C8 | R1 A1 B1 G1 D D | G8",
    rightBars = "R1 G1 B1 D1 B1 G1 F1 D1 | E1 G1 C1 E1 C1 G1 G1 E1 | F#1 D1 F#1 A1 F#1 D1 C1 A1 | B4 R B | " +
      "A4 R A | A1 D1 F#1 A1 F# B | G4 R G | R1 A1 C#1 E1 C#1 A1 G1 E1 | " +
      "F#1 D1 F#1 A1 F#1 D1 C1 A1 | B1 D1 G1 B1 G1 D1 D1 B1 | C#1 E1 G1 C#1 G1 E1 E1 C#1 | D4 R F# | " +
      "G1 B1 D1 G1 D1 B1 F1 D1 | E1 C1 A1 F#1 F#1 E1 G1 B1 | D G4 F# | G8",
    leftOpening = 3,
    rightOpening = 3,
  ),

  // Friedrich Burgmüller — Arabesque, Op. 100 No. 2 (Public Domain, Mutopia 25EF-02).
  // Transposed to C minor with pulsing minor chords in the left hand and sparkling runs in the right.
  SongChart(
    id = "arabesque-op-100-two-hands",
    title = "Arabesque, Op. 100 No. 2 (Two Hands)",
    composer = "Friedrich Burgmüller",
    bpm = 112,
    leftBars = "(C Eb G)2 (C Eb G)2 (C Eb G)2 (C Eb G)2 | (C Eb G)2 (C Eb G)2 (C Eb G)2 (C Eb G)2 | " +
      "(C F Ab)2 (C F Ab)2 (C Eb G)2 (C Eb G)2 | (C Eb G)2 (C Eb G)2 (C Eb G)2 (C Eb G)2 | " +
      "(C Eb G)2 (C Eb G)2 (C F Ab)2 (C F Ab)2 | (D F Ab)2 (D F Ab)2 (D F Ab)2 (D F Ab)2 | " +
      "(Eb G Bb)2 (Eb G Bb)2 (D F Ab)2 (D F Ab)2 | (Eb G Bb)2 (Eb G Bb)2 (Eb G)4 | " +
      "(C Eb G)2 (C Eb G)2 (C Eb G)2 (C Eb G)2 | (C Eb G)2 (C Eb G)2 (C Eb G)2 (C Eb G)2 | " +
      "(C F Ab)2 (C F Ab)2 (C Eb G)2 (C Eb G)2 | (C Eb G)2 (C Eb G)2 (C Eb G)2 (C Eb G)2 | " +
      "(D F Ab)2 (D F Ab)2 (C Eb G)2 (C Eb G)2 | (C F Ab)2 (C F Ab)2 (C F Ab)2 (C F Ab)2 | " +
      "(D G B)2 (D G B)2 (D G B)2 (D G B)2 | (C Eb G)4 C4",
    rightBars = "C1 D1 Eb1 D1 C2 R2 | C1 D1 Eb1 F1 G2 R2 | F1 G1 Ab1 Bb1 G2 R2 | Eb1 F1 G1 F1 Eb2 R2 | " +
      "R2 G2 G2 Ab2 | F2 R2 F4 | R2 Bb2 F2 G2 | Eb2 R2 G4 | " +
      "C1 D1 Eb1 D1 C2 R2 | C1 D1 Eb1 F1 G2 R2 | F1 G1 Ab1 Bb1 G2 R2 | Eb1 F1 G1 F1 Eb2 R2 | " +
      "R2 D2 D2 Eb2 | C2 R2 Ab4 | G2 F2 D2 G2 | C4 C4",
    leftOpening = 5,
    rightOpening = 1,
  ),
)
