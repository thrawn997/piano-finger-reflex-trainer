package com.pianoreflex.trainer

/** Single-note keyboard arrangements. A suffix is a duration in eighths, R a rest and C+ the upper C. */
internal fun concertSongs() = listOf(
  SongChart("gymnopedie-no-1", "Gymnopédie No. 1", "Erik Satie", 76,
    "A C+ | Bb A E | D E F | C6 | A6 | R A C+ | Bb A E | D E F | C6 | E6 | A6 | G2",
    SongMeter.WALTZ, pickup = 4, opening = 3 to 2),

  SongChart("glasswater", "Glasswater", "Piano Reflex original", 76,
    "C1 G1 E G A | C+3 A1 G E | D1 A1 F A G | E4 R G | " +
    "C1 G1 E G A | C+3 B1 A G | F D E1 D1 C | G4 C4", opening = 1 to 5),

  SongChart("fur-elise", "Für Elise", "Beethoven", 116,
    "C+1 B1 | C+1 B1 C+1 G1 Bb1 Ab1 | F R C1 F1 | G R1 C1 E1 G1 | Ab R1 C1 C+1 B1 | " +
    "C+1 B1 C+1 G1 Bb1 Ab1 | F R C1 F1 | G R1 C1 Ab1 G1 | F4",
    SongMeter.WALTZ, pickup = 2, opening = 5 to 1),

  SongChart("the-entertainer", "The Entertainer", "Scott Joplin", 112,
    "D1 Eb1 | E1 C+2 E1 C+2 E1 C+1 | R5 C1 D1 Eb1 | E1 C1 D1 E2 B1 D2 | C6 D1 Eb1 | " +
    "E1 C+2 E1 C+2 E1 C+1 | R6 A1 G1 | F#1 A1 C+1 E2 D1 C1 A1 | D4 C2",
    pickup = 2, opening = 1 to 4),

  SongChart("in-the-hall-of-the-mountain-king", "In the Hall of the Mountain King", "Edvard Grieg", 108,
    "C1 D1 Eb1 F1 G1 Eb1 G | Gb1 D1 Gb F1 Db1 F | C1 D1 Eb1 F1 G1 Eb1 G1 C+1 | Bb1 G1 Eb1 G1 Bb4 | " +
    "C1 D1 Eb1 F1 G1 Eb1 G | Gb1 D1 Gb F1 Db1 F | C1 D1 Eb1 F1 G1 Eb1 G1 C+1 | Bb1 G1 Eb1 G1 C4",
    opening = 1 to 5),

  SongChart("night-ferry", "Night Ferry", "Piano Reflex original", 94,
    "D1 A1 R1 D1 F3 E1 | D1 A1 C+ A3 G1 | D1 A1 R1 D1 F3 G1 | A4 R E | " +
    "Eb1 Bb1 R1 Eb1 G3 F1 | D1 A1 C+1 A1 G F | E3 G1 A1 F1 E1 C1 | D6 R", opening = 1 to 5),

  SongChart("wiegenlied-lullaby", "Wiegenlied (Lullaby)", "Johannes Brahms", 84,
    "E1 E1 | G3 E1 E | G4 E1 G1 | C+ B3 A1 | A G D1 E1 | F D D1 E1 | F R D1 F1 | B1 A1 G B | C+4",
    SongMeter.WALTZ, pickup = 2, opening = 1 to 4),

  SongChart("frere-jacques", "Frère Jacques", "Traditional", 100,
    "C D E C | C D E C | E F G4 | E F G4 | G1 A1 G1 F1 E C | G1 A1 G1 F1 E C | C G C4 | C G C4"),

  SongChart("lantern-waltz", "Lantern Waltz", "Piano Reflex original", 104,
    "G1 A1 | C+3 A1 G | E4 G1 A1 | B3 G1 F | D4 F1 G1 | A3 F1 E | C E G | F1 E1 D G | C4",
    SongMeter.WALTZ, pickup = 2, opening = 2 to 3),

  SongChart("greensleeves", "Greensleeves", "Traditional", 66,
    "E1 | G A1 B1 C+1 B1 | A F#1 D1 E1 F#1 | G E1 E1 Eb1 E1 | F#3 R E1 | " +
    "G A1 B1 C+1 B1 | A F#1 D1 E1 F#1 | G1 F#1 E1 Eb1 Db1 Eb1 | E3 E",
    SongMeter.JIG, pickup = 1, opening = 1 to 4),

  SongChart("canon-in-d", "Canon in D", "Johann Pachelbel", 82,
    "A4 G4 | F4 E4 | D4 C4 | D4 E4 | F C D A | Bb F Bb C | A G F E | D C D E | F8",
    opening = 4 to 2),

  SongChart("when-the-saints-go-marching-in", "When the Saints Go Marching In", "Traditional", 112,
    "C E F | G8 | R C E F | G8 | R C E F | G4 E4 | C4 E4 | D8 | R E E D | " +
    "C4 C4 | E4 G4 | G G F4 | F4 R E | F G E C | D4 D4 | C2",
    pickup = 6),

  SongChart("switchback", "Switchback", "Piano Reflex original", 112,
    "C1 R1 Eb1 G2 F1 Eb1 C1 | Bb1 G1 R1 F1 G4 | C1 R1 Eb1 G2 Bb1 G1 F1 | Eb3 D1 C R | " +
    "F1 A1 R1 C+2 A1 G1 F1 | Eb1 G1 Bb1 G1 F3 D1 | C1 Eb1 G1 Bb2 G1 D1 Eb1 | C6 R",
    opening = 1 to 5),

  SongChart("amazing-grace", "Amazing Grace", "Traditional · New Britain", 84,
    "C | F4 A1 F1 | A4 G | F4 D | C4 C | F4 A1 F1 | A4 G1 A1 | C+6 | R4 A | " +
    "C+3 A1 C+1 A1 | F4 C | D3 F1 F1 D1 | C4 C | F4 A1 F1 | A4 G | F6 | R4",
    SongMeter.WALTZ, pickup = 2, opening = 1 to 5),

  SongChart("minuet-in-g", "Minuet in G", "Christian Petzold", 96,
    "G C1 D1 E1 F1 | G C C | A F1 G1 A1 B1 | C+ C C | F G1 F1 E1 D1 | E F1 E1 D1 C1 | D C1 D1 E1 C1 | D6 | " +
    "G C1 D1 E1 F1 | G C C | A F1 G1 A1 B1 | C+ C C | F G1 F1 E1 D1 | E F1 E1 D1 C1 | D E1 D1 C1 D1 | C6",
    SongMeter.WALTZ, opening = 5 to 1),

  // The octave refrain of K. 331, played as a single melodic line.
  SongChart("rondo-alla-turca-march", "Rondo alla turca", "Mozart", 128,
    "F G | A4 F G | A G F E | D E F G | E C F G | A4 F G | A G F E | D G E C | F4",
    pickup = 4, opening = 3 to 3),

  // Opening 16th-note turns of K. 331 in E minor across two full octaves (D#..G+), no octave folding.
  SongChart("rondo-alla-turca-two-octaves", "Rondo alla turca (Two Octaves)", "Mozart", 108,
    "F#1 E1 D#1 E1 | G2 R2 A1 G1 F#1 G1 B2 R2 C+1 B1 A#1 B1 | " +
    "F#+1 E+1 D#+1 E+1 F#+1 E+1 D#+1 E+1 G+4 E+2 G+2 | " +
    "F#+2 E+2 D+2 E+2 F#+2 E+2 D+2 E+2 | F#+2 E+2 D+2 C#+2 B4 F#1 E1 D#1 E1 | " +
    "G2 R2 A1 G1 F#1 G1 B2 R2 C+1 B1 A#1 B1 | " +
    "F#+1 E+1 D#+1 E+1 F#+1 E+1 D#+1 E+1 G+4 E+2 G+2 | " +
    "F#+2 E+2 D+2 E+2 F#+2 E+2 D+2 C#+2 | B4 G2 F#2 E4",
    pickup = 4, opening = 3 to 3, subdivision = 2, twoOctaves = true),

  SongChart("old-french-song", "Old French Song", "Pyotr Ilyich Tchaikovsky", 108,
    "C | E F# G A | B6 B | A B C+ A | B6 B | A B C+ A | B C+1 B1 A G | F#7 E1 | E6",
    pickup = 2, opening = 1 to 5)
)
