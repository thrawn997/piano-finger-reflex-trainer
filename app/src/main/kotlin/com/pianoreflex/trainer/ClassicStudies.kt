package com.pianoreflex.trainer

/** Piano reductions. Each source identifies the historical score used for the excerpt. */
internal val classicStudies = listOf(
  Study("raindrop-prelude", "Raindrop Prelude", "Chopin", 60, SongMeter.COMMON,
    // Fit the seven-note turn to one beat, lingering on its final G flat.
    melody = "F+6 Eb+2 Ab16 Bb8 | C+24 Db+8 | Eb+6 F+2 Gb+16 F+8 | " +
      "F+12 Eb+4 Db+8 Eb+1 F+1 Eb+1 D+1 Eb+1 F+1 Gb+2 | " +
      "F+6 Eb+2 Ab16 Bb8 | C+24 Db+8 | Eb+6 F+2 Gb+16 F+8 | F+12 Eb+4 Db+16",
    bass = "Db4 Ab4 (Db+ F+)4 Ab4 Ab4 Ab4 (Db+ F+)4 Ab4 | " +
      "(Eb Ab C+)4 Ab4 Ab4 Ab4 Ab4 Ab4 (Db Ab)4 Ab4 | " +
      "(C Ab)4 Ab4 (C Ab)4 Ab4 Ab4 Ab4 (Db Ab)4 Ab4 | " +
      "(C Ab)4 Ab4 Ab4 Ab4 (C Ab)8 Ab8 | " +
      "Db4 Ab4 (Db+ F+)4 Ab4 Ab4 Ab4 Ab4 Ab4 | " +
      "(Eb Ab C+)4 Ab4 Ab4 Ab4 Ab4 Bb4 (Db Ab)4 Ab4 | " +
      "(C Ab)4 Ab4 (C Ab)4 Ab4 Ab4 Ab4 (Db Ab)4 Ab4 | " +
      "(C Ab)4 Ab4 Ab4 Ab4 (Db+ F+)4 Ab4 (Db+ F+)4 Ab4",
    source = "Op. 28 No. 15, p. 20. Breitkopf & Härtel, Leipzig, c. 1839, plate 6088 (IMSLP #85374).",
    subdivision = 4),
  Study("waltz-a-minor", "Waltz in A minor", "Chopin", 116, SongMeter.WALTZ,
    melody = "E2 | A1 B1 C+2 C+2 | D+1 E+1 F+4 | B1 C+1 D+1 A+1 G+1 F+1 | E+1 D#+1 E+4 | " +
      "A1 B1 C+2 C+2 | D+1 E+1 F+4 | B1 C+1 D+1 A+1 G+1 B1 | C+2 R2",
    bass = "R2 | A2 (A C+ E+)2 (A C+ E+)2 | D2 (A D+ F+)2 (A D+ F+)2 | " +
      "G2 (G B F+)2 (G B F+)2 | C2 (G C+ E+)2 (G C+ E+)2 | " +
      "A2 (A C+ E+)2 (A C+ E+)2 | D2 (A D+ F+)2 (A D+ F+)2 | " +
      "G2 (G B F+)2 (G B F+)2 | C2 (G C+ E+)2",
    source = "B. 150, printed as Valse No. 3 in Charlotte de Rothschild’s 4 Pièces pour piano, p. 10. J. Maho, Paris, 1860 (IMSLP #368779).",
    pickup = 2),
  Study("minuet-g-beethoven", "Minuet in G", "Beethoven", 96, SongMeter.WALTZ,
    melody = "B3 C+1 | D+3 C#+1 D+3 C+1 D+3 C+1 | D+8 E+3 B1 | C+8 D+3 A1 | B4 R4 A3 A1 | " +
      "B3 A1 B3 A1 B3 A1 | B8 A2 G2 | G2 F#2 F#2 A2 G2 E2 | D4 R4",
    bass = "R4 | G4 (B D+)4 (D+ F#+)4 | G+4 (G B)4 (E G#)4 | " +
      "(D+ F#+)4 D4 (D F#)4 | G4 D4 (B D+)4 | G4 (B D+)4 (D#+ F#+)4 | " +
      "E4 F#4 (G C+)4 | (D F#)4 A4 (A C#+)4 | D4 (A D+)4",
    source = "WoO 10 No. 2. Beethovens Werke, series 18, No. 194, p. 106. Breitkopf & Härtel, Leipzig, 1862–90 (IMSLP #58214).",
    subdivision = 2, pickup = 4),
  Study("jesu-joy", "Jesu, Joy of Man’s Desiring", "J. S. Bach", 84, SongMeter.WALTZ,
    // The violin's nine eighths against the continuo's three quarter notes.
    melody = "G4 A2 B2 D+2 C+2 C+2 E+2 D+2 | D+2 G+2 F#+2 G+2 D+2 B2 G2 A2 B2 | " +
      "C+2 D+2 E+2 D+2 C+2 B2 A2 B2 G2 | F#2 G2 A2 D2 F#2 A2 C+2 B2 A2 | " +
      "B2 G2 A2 B2 D+2 C+2 C+2 E+2 D+2 | D+2 G+2 F#+2 G+2 D+2 B2 G2 A2 B2 | " +
      "E2 D+2 C+2 B2 A2 G2 D2 G2 F#2 | G2 B2 D+2 G+2 D+2 B2 G2 B2 D+2 | G+18",
    bass = "G6 (G B)6 (E B)6 | B6 (E G)6 E6 | (A C+)6 B6 (C G)6 | " +
      "D6 (F# A)6 D6 | G6 (E G)6 (C G)6 | B6 (E G)6 (D F#)6 | " +
      "C6 C#6 (D A)6 | G6 D+6 B6 | (G B D+)18",
    source = "BWV 147, No. 10, p. 229. Bach-Gesellschaft, ed. Paul Waldersee, Breitkopf & Härtel, Leipzig, 1884 (IMSLP #1405).",
    subdivision = 3),
  Study("prelude-c-minor", "Prelude in C minor", "J. S. Bach", 88, SongMeter.COMMON,
    melody = "C+1 Eb1 D1 Eb1 C1 Eb1 D1 Eb1 C+1 Eb1 D1 Eb1 C1 Eb1 D1 Eb1 | " +
      "Ab1 F1 E1 F1 C1 F1 E1 F1 Ab1 F1 E1 F1 C1 F1 E1 F1 | " +
      "B1 F1 Eb1 F1 D1 F1 Eb1 F1 B1 F1 Eb1 F1 D1 F1 Eb1 F1 | " +
      "C+1 G1 F1 G1 Eb1 G1 F1 G1 C+1 G1 F1 G1 Eb1 G1 F1 G1 | " +
      "Eb+1 Ab1 G1 Ab1 Eb1 Ab1 G1 Ab1 Eb+1 Ab1 G1 Ab1 Eb1 Ab1 G1 Ab1 | " +
      "D+1 F#1 E1 F#1 D1 F#1 E1 F#1 D+1 F#1 E1 F#1 D1 F#1 E1 F#1 | " +
      "D+1 G1 F#1 G1 D1 G1 F#1 G1 D+1 G1 F#1 G1 D1 G1 F#1 G1 | " +
      "C+1 E1 D1 E1 C1 E1 D1 E1 C+1 E1 D1 E1 C1 E1 D1 E1 | " +
      "C+1 F1 E1 F1 C1 F1 E1 F1 C+1 F1 E1 F1 C1 F1 E1 F1 | " +
      "Bb1 F1 Eb1 F1 D1 F1 Eb1 F1 Bb1 F1 Eb1 F1 D1 F1 Eb1 F1 | " +
      "Bb1 G1 F1 G1 Eb1 G1 F1 G1 Bb1 G1 F1 G1 Eb1 G1 F1 G1 | " +
      "Ab1 G1 F1 G1 Eb1 G1 F1 G1 C+8",
    bass = "C2 G2 Eb2 G2 C2 G2 Eb2 G2 | C2 Ab2 F2 Ab2 C2 Ab2 F2 Ab2 | " +
      "C2 Ab2 F2 Ab2 C2 Ab2 F2 Ab2 | C2 Eb2 G2 Eb2 C2 Eb2 G2 Eb2 | " +
      "C2 C+2 Ab2 C+2 C2 C+2 Ab2 C+2 | C2 A2 F#2 A2 C2 A2 F#2 A2 | " +
      "Bb2 Bb+2 G+2 Bb+2 Bb2 Bb+2 G+2 Bb+2 | Bb2 G+2 E+2 G+2 Bb2 G+2 E+2 G+2 | " +
      "Ab2 Ab+2 F+2 Ab+2 Ab2 Ab+2 F+2 Ab+2 | Ab2 D+2 F+2 D+2 Ab2 D+2 F+2 D+2 | " +
      "G2 Eb+2 G+2 Eb+2 G2 Eb+2 G+2 G2 | C2 Eb2 Ab2 Eb2 (C Eb G)8",
    source = "BWV 847, WTC I, p. 6. Bach-Gesellschaft, ed. Franz Kroll, Breitkopf & Härtel, Leipzig, 1866 (IMSLP #173661).",
    subdivision = 2),
  Study("lacrimosa", "Lacrimosa", "Mozart", 50, SongMeter.JIG,
    // Split each 12/8 measure at its midpoint, beginning at the soprano entrance.
    melody = "A4 F+1 D+1 | D+3 C#+1 R2 | A4 F+1 D+1 | D+3 C#+1 R2 | " +
      "D1 R2 E1 R2 | F1 R2 G1 R2 | A1 R2 B1 R2 | C+1 R2 D+1 R2 | " +
      "Eb+3 E+3 | F+3 F#+3 | G+3 G#+3 | A+3 A1 R2",
    bass = "D1 (F A)2 F1 (A D+)2 | E1 (G Bb)2 A1 (C#+ E+)2 | " +
      "D1 (F A)2 F1 (A D+)2 | E1 (G Bb)2 A1 (C#+ E+)2 | " +
      "D1 F1 D1 A1 C#+1 A1 | D1 A1 F1 C1 E1 C1 | " +
      "F1 C+1 A1 E1 G#1 E1 | A1 E+1 C+1 G1 B1 G1 | " +
      "C1 (Eb G)2 Bb1 (C+ E+)2 | A1 (C+ F+)2 D1 (F# C+)2 | " +
      "B1 (D+ G+)2 Bb1 (D+ F+)2 | A1 (C#+ E+)2 A1 R2",
    source = "Requiem, K. 626, pp. 51–52. Mozarts Werke, series XXIV, supplement 1. Breitkopf & Härtel, Leipzig, 1877 (IMSLP #89746)."),
  Study("little-night-music-romance", "A Little Night Music – Romance", "Mozart", 76, SongMeter.COMMON,
    melody = "E2 R2 E2 R2 | E6 G2 F2 D2 F2 A2 | G3 E1 G2 R2 C+2 C+4 B2 | " +
      "A2 A4 G2 G2 F1 R1 F2 E1 R1 | G3 E1 D2 R2 E2 R2 E2 R2 | " +
      "E6 G2 F2 D2 F2 A2 | G3 E1 G2 R2 C+2 G1 R1 G2 E1 R1 | " +
      "D2 A2 F2 E1 D1 C4 E1 D1 C1 D1 | C4 R4",
    bass = "C+2 R2 C+2 R2 | C2 G2 C+2 E+2 D+2 B2 D+2 F+2 | " +
      "C+2 G2 E+2 R2 (F A)2 (F A)4 (G D+)2 | " +
      "F4 (C G)4 (B D+)4 (C G)4 | G2 C+2 B2 R2 C+2 G2 C+2 G2 | " +
      "C2 G2 C+2 E+2 D+2 B2 D+2 F+2 | C+2 G2 E+2 R2 G2 C+2 E+2 G2 | " +
      "G2 D+2 F+2 D+2 C+2 G2 B2 G2 | (C G C+)4 R4",
    source = "Eine kleine Nachtmusik, K. 525, II. Romanze. Mozarts Werke, series XIII, No. 9. Breitkopf & Härtel, Leipzig, 1883 (IMSLP #1776).",
    subdivision = 2, pickup = 8),
  Study("arabesque-no-1", "Arabesque No. 1", "Debussy", 76, SongMeter.COMMON,
    // Keep the triplets against straight eighths. The first bar begins on the second beat.
    melody = "G+2 A+2 E+2 G+2 D+2 E+2 B2 D+2 A2 | B2 G2 B2 F#12 E6 | " +
      "D3 R3 G+2 A+2 E+2 G+2 D+2 E+2 B2 D+2 A2 | B2 G2 B2 F#12 E6 | " +
      "D2 C2 D2 E9 G3 F#3 G3 | E6 B12 G6 | " +
      "F#2 E2 F#2 G9 B3 A3 B3 | G6 E+12 C#+2 E+2 C#+2 | " +
      "B6 G+12 E+2 G+2 E+2 | G+6",
    bass = "G3 D+3 B3 D+3 B3 G3 | G3 A3 E+3 A+3 C+3 A+3 E+3 A3 | " +
      "G3 D+3 G+3 B+3 G+3 D+3 B3 D+3 | G3 A3 E+3 A+3 C+3 A+3 E+3 A3 | " +
      "A3 E+3 G+3 B+3 G+3 E+3 C+3 E+3 | B3 E+3 G+3 B+3 G+3 E+3 D+3 B3 | " +
      "C3 G3 B3 D+3 E+3 D+3 B3 G3 | C#3 G3 B3 E+3 D+3 A3 C#+3 G+3 | " +
      "G3 C#+3 E+3 A+3 A3 E+3 G+3 B+3 | (G+ B+)6",
    source = "Deux Arabesques, No. 1, bars 6–15, transposed to G. Second edition, Durand & Fils, Paris, 1904, plate 4395 (IMSLP #255354).",
    subdivision = 3, pickup = 18),
  Study("flaxen-hair", "The Girl with the Flaxen Hair", "Debussy", 66, SongMeter.WALTZ,
    melody = "Db+6 Bb1 Gb1 Eb2 Gb1 Bb1 | Db+2 Bb1 Gb1 Eb2 Gb1 Bb1 Gb2 Gb1 Eb1 | " +
      "Gb2 F1 Eb1 Db8 | Db8 Eb2 Gb2 | Ab6 Db+2 Bb2 Gb1 Bb1 | Ab2 Db+2 Bb4 Eb+4 | " +
      "Eb+4 Bb6 B2 | Db+6 Bb1 Gb1 Eb2 Gb1 Bb1 | Db+2 Bb1 Gb1 Eb2 Gb1 Bb1 Gb2 Gb1 Eb1 | " +
      "Gb2 F1 Eb1 Db8 | Db12",
    bass = "(Eb Bb)8 R4 | Gb4 Db+4 R2 (Bb Db+)2 | Gb4 (Db+ Bb+)8 | " +
      "(Gb Bb Db+)8 R4 | (Db Ab)6 (Bb F+)2 (Eb Bb)2 (Gb Bb)2 | " +
      "(Db Ab)4 (Bb F+)4 (Eb G Bb)4 | (Eb G Bb)4 R8 | " +
      "(Gb Bb)4 Db+4 (Ab C+)4 | (Gb Bb)4 (Ab C+)4 (Db F)2 (C Eb)2 | " +
      "Gb4 Db+4 (Gb Bb)4 | Gb2 F1 Eb1 Db4 (Gb Bb Db+)4",
    source = "La fille aux cheveux de lin, Préludes I, No. 8, p. 2. A. Durand, Paris, 1910, plate 7687 (Internet Archive, lafilleauxcheveu00debu).",
    subdivision = 2),
  Study("liebestraum-no-3", "Liebestraum No. 3", "Liszt", 104, SongMeter.WALTZ,
    // The cantabile line passes between staves. Keep it in one hand over broken chords.
    melody = "Eb2 | C+6 | C+6 | C+6 | C+4 C+2 | C+4 C+2 | Db+4 C+2 | " +
      "C+6 | F4 F2 | F2 G2 Ab2 | C+4 Bb2 | Bb6 | Ab4",
    bass = "R2 | Ab1 C+1 Eb+1 Ab+1 Eb+1 C+1 | C+1 Eb+1 Ab+1 Eb+1 C+1 Eb+1 | " +
      "G1 C+1 E+1 Bb+1 E+1 C+1 | G1 E1 G1 Bb1 G1 E1 | " +
      "F1 A1 C+1 Eb+1 C+1 A1 | F1 C+1 Eb+1 A+1 Eb+1 C+1 | " +
      "Bb1 D+1 F+1 Ab+1 F+1 D+1 | Bb1 D+1 Ab+1 F+1 D+1 Bb1 | " +
      "Eb1 Bb1 Db+1 Bb+1 Db+1 Bb1 | Eb1 Bb1 Db+1 Gb+1 Db+1 Bb1 | " +
      "Ab1 C+1 Eb+1 Ab+1 Eb+1 C+1 | (Ab C+ Eb+)4",
    source = "Liebesträume, S. 541 No. 3, p. 17. First edition, Fr. Kistner, Leipzig, 1850, plate 1751 (IMSLP #13549).",
    pickup = 2),
)
