package com.pianoreflex.trainer

/** Teaching arrangements from the printed editions cited below. Each hand uses its own C–B+ range. */
internal val firstStudies = listOf(
  // First statement, through the cadence in C. Keep the chromatic step in the bass in bar 8.
  Study("schumann-melody", "Melody", "Robert Schumann", 88, SongMeter.COMMON,
    melody = "E+ D+ C+ B | A1 C+1 B1 D+1 C+ G | G+ F+ E+ C+ | B (F# A) G R | " +
      "D+ C+ B R | F+ E+ D+ R | A+ G+ F+ E+ | D+1 F+1 E+1 G+1 (A F+)1 C+1 B1 D+1 | " +
      "(C+ E+) D+ C+ B | A1 C+1 B1 D+1 C+ G | A+ G+ (B F+) (C+ E+) | D+1 F+1 B1 D+1 C+ R",
    bass = "C1 G1 F1 G1 E1 G1 C1 E1 | F1 D1 G1 F1 E1 F1 E1 D1 | " +
      "E1 G1 D1 G1 C1 G1 E1 G1 | D1 G1 C1 D1 G1 B1 G | F1 G1 E1 G1 D1 G1 F#1 G1 | " +
      "D1 G1 C1 G1 B1 G1 F#1 G1 | F1 G1 E1 G1 D1 G1 C1 G1 | B1 G1 C1 C#1 D G | " +
      "C1 G1 F1 G1 E1 G1 C1 E1 | F1 D1 G1 F1 E1 F1 E1 C1 | " +
      "F1 C+1 E1 A1 D1 G1 C1 G1 | F1 A1 G1 F1 E1 G1 C",
    source = "Album für die Jugend, Op. 68 No. 1, Melodie. Clara Schumann edition, Breitkopf & Härtel, 1887, p. 2 (IMSLP 51556)."),
  // A single repeated G ties together the moving lower voice.
  Study("schumann-humming-song", "Humming Song", "Robert Schumann", 84, SongMeter.COMMON,
    melody = "E D C D | E F G4 | F G E F | D F C D | E D C D | E F G4 | F G E F | D4 C R",
    bass = "C+1 G+1 B1 G+1 A1 G+1 B1 G+1 | C+1 G+1 D+1 G+1 E+1 G+1 E+1 G+1 | " +
      "D+1 G+1 B1 G+1 C+1 G+1 A1 G+1 | B1 G+1 D+1 G+1 A1 G+1 B1 G+1 | " +
      "C+1 G+1 B1 G+1 A1 G+1 B1 G+1 | C+1 G+1 D+1 G+1 E+1 G+1 E+1 G+1 | " +
      "D+1 G+1 B1 G+1 C+1 G+1 A1 G+1 | B1 G+1 B1 F+1 (C+ E+) R",
    source = "Album für die Jugend, Op. 68 No. 3, Trällerliedchen. Clara Schumann edition, Breitkopf & Härtel, 1887, p. 3 (IMSLP 51556)."),
  // Transpose the opening strain to F so the highest and lowest notes both fit.
  Study("burgmuller-la-candeur", "La Candeur", "Friedrich Burgmüller", 108, SongMeter.COMMON,
    melody = "C+1 A1 G1 F1 C+1 A1 G1 F1 | F+1 D+1 C+1 Bb1 F+1 D+1 C+1 Bb1 | " +
      "C+1 A1 G1 F1 E1 F1 A1 Bb1 | C+1 A1 G1 F1 E1 F1 G1 A1 | " +
      "C+1 Bb1 A1 G1 C+1 Bb1 A1 G1 | Bb1 A1 G1 F1 Bb1 A1 G1 F1 | " +
      "E1 D1 F1 E1 G1 F1 E1 D1 | C1 E1 F1 G1 C R",
    bass = "F (A C+) C+ (F A) | F (Bb D+) D+ (F Bb) | F (A C+) A (F C+) | F A C+ F | " +
      "C (E Bb) G (E Bb) | F (A C+) C+ (F A) | G (B D+) F (B D+) | (C G)4 (C E G) R",
    source = "25 Easy and Progressive Studies, Op. 100 No. 1. Louis Oesterle edition, G. Schirmer, 1903, p. 2, plate 14104 (Sibley 1802/25365)."),
  Study("burgmuller-innocence", "Innocence", "Friedrich Burgmüller", 72, SongMeter.WALTZ,
    melody = "E+1 D+1 C+1 B1 C+1 B1 A1 G1 A1 G1 F1 E1 | G2 F2 F R | " +
      "D+1 C+1 B1 A1 G1 A1 B1 C+1 D+1 E+1 F+1 G+1 | G+2 F+2 F+ R | " +
      "F+1 E+1 D+1 C+1 D+1 C+1 B1 A#1 B | D+1 C+1 B1 A1 B1 A1 G1 F#1 G1 F#1 E1 D1 | " +
      "Eb2 D2 E2 D2 B2 A2 | G R8",
    bass = "C E G | D (F A) (F A) | G D+ (B F+) | C+ (E+ G+) (E+ G#+) | " +
      "A (C+ E+) A | D (F# A) (F# A) | G (B F+) (B F+) | C+2 G2 F#2 G2 F2 E2",
    source = "25 Easy and Progressive Studies, Op. 100 No. 5. Louis Oesterle edition, G. Schirmer, 1903, p. 6, plate 14104 (Sibley 1802/25365).",
    subdivision = 2),
  // Pair the 2/4 bars. Start on the first answering note and resolve the repeat back to G.
  Study("tchaikovsky-sick-doll", "The Sick Doll", "Pyotr Ilyich Tchaikovsky", 60, SongMeter.COMMON,
    melody = "G+ | R F#+ R D+ | R D+ R G+ | R F#+ R D+ | R D+ (Bb D+)4 | " +
      "A4 (Bb D+)4 | A4 Eb4 | D4 G4 | F#4 G",
    bass = "(G Bb) | A1 (C+ D+)3 Bb1 (D+ G+)3 | A1 (C+ D+)3 G1 (Bb D+)3 | " +
      "A1 (C+ D+)3 Bb1 (D+ G+)3 | A1 (C+ D+)3 G1 D+1 (G Bb) | " +
      "D1 A1 F# G1 D+1 (G Bb) | D1 A1 (D F#) Eb1 Bb1 G | D1 A1 (D F#) G1 D+1 Bb | D1 A1 (D F#) (G Bb D+)",
    source = "Album for the Young, Op. 39 No. 6. Adolf Ruthardt edition, G. Schirmer, 1904, p. 8, plate 17224 (Internet Archive albumforyoungtwe00tcha).",
    pickup = 2),
  // Two light 3/8 measures per bar. Leave the third eighth free for the melody.
  Study("tchaikovsky-new-doll", "The New Doll", "Pyotr Ilyich Tchaikovsky", 68, SongMeter.JIG,
    melody = "F1 | Bb A1 C+ Bb1 | D+ C+1 Eb+ D+1 | (D+ G+) C+1 C+ Bb1 | (Bb F+) A1 Bb1 R1 F1 | " +
      "Bb A1 C+ Bb1 | D+ C+1 Eb+ D+1 | (D+ G+) C+1 C+ Bb1 | (Bb F+) A1 Bb",
    bass = "R1 | Bb1 (D+ F+)1 R1 C+1 (Eb+ G+)1 R1 | D+1 (Bb F+)1 R1 Eb+1 (Bb G+)1 R1 | " +
      "F1 (Ab C+)1 R1 Eb1 (G C+)1 R1 | D1 (F Bb)1 R1 Bb1 (D+ F+)1 R1 | " +
      "Bb1 (D+ F+)1 R1 C+1 (Eb+ G+)1 R1 | D+1 (Bb F+)1 R1 Eb+1 (Bb G+)1 R1 | " +
      "F1 (Ab C+)1 R1 Eb1 (G C+)1 R1 | D1 (F Bb)1 R1 (Bb D+ F+)",
    source = "Album for the Young, Op. 39 No. 9. Adolf Ruthardt edition, G. Schirmer, 1904, p. 12, plate 17224 (Internet Archive albumforyoungtwe00tcha).",
    pickup = 1),
  Study("london-bridge", "London Bridge", "Traditional English", 108, SongMeter.COMMON,
    melody = "G A G F | E F G4 | D E F4 | D E F4 | G A G F | E F G4 | C E D4 | C8",
    bass = "C G (C E) G | C E G E | G D (F B) D | G D (F B) D | " +
      "C G (C E) G | C E G E | F A G (F B) | C G (C E)4",
    source = "Wrotham, Kent tune collected by D. Kimball. A. B. Gomme, The Traditional Games of England, Scotland, and Ireland, vol. I, David Nutt, 1894, p. 333."),
  Study("silent-night", "Silent Night", "Franz Xaver Gruber", 52, SongMeter.JIG,
    melody = "G3 A1 G2 E6 | G3 A1 G2 E6 | D+ D+2 B6 | C+ C+2 G6 | " +
      "A A2 C+3 B1 A2 | G3 A1 G2 E6 | A A2 C+3 B1 A2 | G3 A1 G2 E6 | " +
      "D+ D+2 F+3 D+1 B2 | C+6 E+6 | C+2 G2 E2 G3 F1 D2 | C12",
    bass = "C2 E2 G2 C+2 G2 E2 | C2 E2 G2 C+2 G2 E2 | G2 B2 D+2 F+2 D+2 B2 | C+2 G2 E2 C2 E2 G2 | " +
      "F2 A2 C+2 F+2 C+2 A2 | C+2 G2 E2 C2 E2 G2 | F2 A2 C+2 F+2 C+2 A2 | C+2 G2 E2 C2 E2 G2 | " +
      "G2 B2 D+2 F+2 D+2 B2 | C+2 G2 E2 (C E)6 | C2 E2 G2 G2 D+2 B2 | C+2 G2 E2 (C G)6",
    source = "Silent Night! Holy Night! Praise and Worship Hymns, selected by Homer A. Rodeheaver, The Rodeheaver Company, 1927, No. 83.",
    subdivision = 2),
  Study("joy-to-the-world", "Joy to the World", "Lowell Mason", 88, SongMeter.COMMON,
    melody = "C+ B3 A1 G6 F2 | E D C6 G2 | A6 A2 B6 B2 | C+12 R2 C+2 | " +
      "C+2 B2 A2 G2 G3 F1 E2 C+2 | C+2 B2 A2 G2 G3 F1 E2 E2 | " +
      "E2 E2 E2 E1 F1 G6 F1 E1 | D2 D2 D2 D1 E1 F6 E1 D1 | " +
      "C2 C+4 A2 G3 F1 E2 F2 | E D C8",
    bass = "C G C+ (G B) | C G (C E) G | F (A C+) G (B D+) | C+ G (C E) R | " +
      "C G E G | C G E G | C E (G C+) E | G B (D+ F+) B | C+ G F (G B) | C (G B) (C E G)8",
    source = "Antioch, printed as Joy to the World. Praise and Worship Hymns, selected by Homer A. Rodeheaver, The Rodeheaver Company, 1927, No. 129.",
    subdivision = 2),
  Study("la-cucaracha", "La Cucaracha", "Traditional Mexican", 108, SongMeter.WALTZ,
    melody = "C2 C2 C2 | F A3 C1 C3 C1 | F A8 | F2 E2 F2 E2 F2 F#2 | G6 C2 C2 C2 | " +
      "E G3 C1 C3 C1 | E G8 | C+2 D+2 C+2 Bb2 A2 G2 | F6",
    bass = "R6 | F (A C+) C+ | F (A C+) C+ | F2 E2 F2 E2 F2 F#2 | G (Bb E+) C+ | " +
      "C+ (E Bb) G | C+ (E Bb) G | C+ (E Bb) (E G) | (F A C+)6",
    source = "Chorus from the A. G. Wathall setting in Carl Sandburg, The American Songbag, Harcourt, Brace & Company, 1927, p. 290.",
    subdivision = 2, pickup = 6),
)
