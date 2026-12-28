package com.pianoreflex.trainer

/**
 * Full-length single-note keyboard arrangements added to the concert library.
 * Same notation as [concertSongs]: an unsuffixed note is a quarter (2 eighths),
 * a numeric suffix is duration in eighths, R is a rest, and C+ is the upper C.
 */
internal fun expandedSongs() = listOf(
  // Erik Satie — Gymnopédie No. 2 (Public Domain, Mutopia). Complete melody in original key, fitting C–C+.
  SongChart("gymnopedie-no-2", "Gymnopédie No. 2", "Erik Satie", 72,
    "G6 | A G F | E F G | D6 | " +
    "G6 | A G F | E F G | D C4 | " +
    "R6 | C+6 | F G A | G6 | " +
    "C6 | F6 | R Eb D | F6 | " +
    "R G Bb | A G F | G6 | F6 | " +
    "R6 | C+6 | Ab G F | G6 | " +
    "F6 | R Eb D | F6 | D6 | " +
    "R Eb Ab | Bb6 | F6 | R6 | " +
    "G6 | F G A | E F G | D6 | " +
    "G6 | F G A | E F G | F C4 | " +
    "R6 | C+6 | F G A | G6 | " +
    "C6 | F6 | G6 | D6 | " +
    "D4 F | Bb6 | A F4",
    SongMeter.WALTZ, opening = 3 to 3),

  // Erik Satie — Gymnopédie No. 3 (Public Domain, Mutopia). Complete melody transposed +3 st to C minor (C–C+).
  SongChart("gymnopedie-no-3", "Gymnopédie No. 3", "Erik Satie", 72,
    "C+6 | Bb Ab G | F G Ab | G F Eb | " +
    "G6 | Bb4 Bb | F6 | F6 | " +
    "R Eb Ab | Bb4 C+ | F G Ab | D C Bb | " +
    "C+6 | F6 | G6 | Ab Bb Ab | " +
    "G F G | G6 | R F Eb | D Eb D | " +
    "C6 | R6 | C+6 | Bb Ab G | " +
    "F G Ab | G F Eb | G6 | Bb4 Bb | " +
    "Eb D C | D4 Eb | F6 | G6 | " +
    "Bb4 C+ | F G Ab | D C Bb | C+6 | " +
    "F6 | G6 | Ab Bb Ab | G F G | " +
    "G6 | R F Eb | D Eb D | C6",
    SongMeter.WALTZ, opening = 5 to 1),

  // Frédéric Chopin — Prelude in E minor, Op. 28 No. 4 (Public Domain, Mutopia). Complete 25-bar melody, in C minor.
  SongChart("prelude-in-e-minor", "Prelude in E minor, Op. 28 No. 4", "Frédéric Chopin", 66,
    "G | G6 Ab | G6 Ab | G6 Ab | G6 Gb | " +
    "F6 G | F6 G | F6 G1 F1 | F6 E | " +
    "E F1 G1 Bb1 Ab1 C1 F1 | D6 F | D6 F | Eb1 D1 Ab1 G1 B1 D1 Bb1 Ab1 | " +
    "G6 Ab | G6 Ab | G6 Ab | G Gb F D | " +
    "C+1 B1 Ab1 B1 B1 C+1 Eb1 G1 | Bb1 Ab1 C+1 F1 D3 F1 | D6 F | D7 C1 | " +
    "C6 D | C6 D | C4 R4 | C4 B4 | C6",
    pickup = 2, opening = 3 to 3),

  // Frédéric Chopin — Prelude in A major, Op. 28 No. 7 (Public Domain, Mutopia). Complete 16-bar piece, in G major.
  SongChart("prelude-in-a-major", "Prelude in A major, Op. 28 No. 7", "Frédéric Chopin", 84,
    "D | B1 C+1 A A | A4 E | C#1 D1 G G | G4 B | " +
    "G#1 A1 C+ C+ | C+4 F# | F#1 G1 B B | B4 D | " +
    "B1 C+1 A A | A4 E | C#1 D1 B B | B4 B | " +
    "B1 C+1 E E | E4 F# | A1 G1 G G | G4",
    SongMeter.WALTZ, pickup = 2, opening = 1 to 5),

  // Frédéric Chopin — Prelude in C minor, Op. 28 No. 20 (Public Domain, Mutopia). Complete 13-bar piece, in A minor.
  SongChart("prelude-in-c-minor", "Prelude in C minor, Op. 28 No. 20", "Frédéric Chopin", 56,
    "E F E1 D1 C | C D C1 Bb1 A | B C# E1 D1 C | B E G#1 F#1 E | " +
    "C+ C+ B B | A B G#1 F#1 E | A F E1 D1 C | C D C1 B1 A | " +
    "C+ C+ B B | A B G#1 F#1 E | A F E1 D1 C | C D C1 B1 A | " +
    "A8",
    opening = 3 to 3),

  // Ludwig van Beethoven — Pathétique Sonata, Op. 13, Adagio cantabile (Public Domain, Mutopia). Complete opening theme, in Bb major.
  SongChart("pathetique-adagio", "Pathétique Sonata, Adagio", "Beethoven", 68,
    "D4 C4 | F6 Eb | D F Bb C+ | F6 F# | " +
    "G4 C3 Eb1 | F4 B4 | Eb4 D1 C1 Bb1 A1 | C4 Bb4 | " +
    "D4 C4 | F6 Eb | D F Bb C+ | F6 F# | " +
    "G4 C3 Eb1 | F4 B4 | Eb4 D1 C1 Bb1 A1 | C4 Bb4",
    opening = 2 to 4),

  // Ludwig van Beethoven — Moonlight Sonata, Op. 27 No. 2, 1st mvt (Public Domain). Singing theme (m.5–23) in C minor with authentic dotted rhythm.
  SongChart("moonlight-sonata-adagio", "Moonlight Sonata, 1st mvt", "Beethoven", 54,
    "G3 G1 | G12 G3 G1 | G8 Ab8 | G8 F4 Bb4 | Eb16 | " +
    "R12 Gb3 Gb1 | Gb12 Gb3 Gb1 | Gb12 F4 | F8 Gb4 Eb4 | F8 F8 | " +
    "Bb12 Bb4 | B12 A4 | Bb12 Bb4 | B12 A4 | Bb8 Bb8 | " +
    "Bb8 Ab8 | Gb8 F8 | C8 C4 C4 | F12",
    pickup = 4, opening = 3 to 3, subdivision = 2),

  // Robert Schumann — Träumerei, Op. 15 No. 7 (Public Domain, Mutopia). Complete 24-bar melody, transposed to C major.
  SongChart("traumerei", "Träumerei, Op. 15 No. 7", "Robert Schumann", 64,
    "G | C5 B1 C1 E1 | G1 C+1 C+4 B1 A1 | G1 C+1 D1 E1 F1 A1 C1 D1 | E1 G1 D4 G | " +
    "C5 B1 C1 E1 | G1 E1 E3 D1 C+1 B1 | C+1 E1 A1 C+1 B3 Bb1 | A B G R1 G1 | " +
    "C5 B1 C1 E1 | G1 Bb1 Bb4 A1 G1 | F1 A1 D1 E1 F3 E1 | D3 A1 A R1 C1 | " +
    "F5 E1 F1 A1 | C+1 F1 F4 E1 D1 | C+1 E1 A1 B1 C+3 B1 | A3 E1 E D | " +
    "C5 B1 C1 E1 | G1 C+1 C+4 B1 A1 | G1 C+1 D1 E1 F1 A1 C1 D1 | E1 G1 D4 G | " +
    "C5 B1 C1 E1 | G1 E1 E3 D1 C+1 A1 | G1 C+1 D1 E1 F1 A1 D1 E1 | F1 A1 A1 B1 C",
    pickup = 2, opening = 5 to 1),

  // Johannes Brahms — Waltz in A-flat major, Op. 39 No. 15 (Public Domain, Mutopia). Complete A–B–A' waltz, in C major.
  SongChart("waltz-in-a-flat", "Waltz, Op. 39 No. 15", "Johannes Brahms", 104,
    "E3 C1 C1 E1 | E3 C1 C1 E1 | F1 G1 E D | E3 C1 C1 G1 | " +
    "A3 E1 E1 G1 | A3 E1 E1 G1 | B1 A1 G F# | G3 B1 B1 E1 | " +
    "E3 C1 C1 E1 | E3 C1 C1 E1 | F1 G1 E D | E3 C1 C1 G1 | " +
    "A3 E1 E1 G1 | A3 E1 E1 G1 | B1 A1 G F# | G3 E1 E1 G1 | " +
    "G3 D1 D1 G1 | G3 E1 E1 G1 | C+3 G1 G1 C+1 | C+3 A1 A1 C+1 | " +
    "D3 A1 A1 C+1 | C+1 B1 A G | E3 C1 C1 E1 | E3 C1 C1 E1 | " +
    "F1 G1 E D | E3 C1 C1 G1 | A3 E1 E1 G1 | A3 E1 E1 G1 | " +
    "C+1 G1 F D | C4 R | C+1 G1 F D | C6",
    SongMeter.WALTZ, opening = 3 to 3),

  // Edvard Grieg — Åse's Death, Op. 46 No. 2 (Public Domain, Mutopia). Complete melody in F minor (C–Bb).
  SongChart("ases-death", "Åse’s Death, Op. 46 No. 2", "Edvard Grieg", 60,
    "C F G4 | C F G4 | Ab G F G1 Ab1 | Bb Ab G3 R1 | " +
    "C F G4 | C F G4 | Bb Ab G Ab1 Bb1 | E F4 R | " +
    "G C+ D4 | G C+ D4 | Eb D C D1 Eb1 | F Eb D3 R1 | " +
    "G C+ D4 | G C+ D4 | F Eb D Eb1 F1 | B C+4 R | " +
    "C F G4 | C F G4 | Ab G F G1 Ab1 | Bb Ab G3 R1 | " +
    "C F G4 | C F G4 | Bb Ab G Ab1 Bb1 | E F4 R",
    opening = 1 to 5),

  // Christian Petzold — Minuet in G minor, BWV Anh. 115 (Public Domain, Mutopia). Complete 32-bar companion to Minuet in G, in C minor.
  SongChart("minuet-in-g-minor", "Minuet in G minor", "Christian Petzold", 96,
    "Eb D C | D G G | C+ C1 D1 Eb1 F1 | G6 | " +
    "Ab Bb1 Ab1 G1 F1 | G Ab1 G1 F1 Eb1 | F G1 F1 Eb1 F1 | D6 | " +
    "Eb D C | D G G | C+ C1 D1 Eb1 F1 | G6 | " +
    "Bb C+1 Bb1 Ab1 G1 | Ab Bb1 Ab1 G1 F1 | G C+ F | Eb6 | " +
    "G Eb1 F1 G1 A1 | Bb C+ D | Eb C+1 D1 Eb1 C+1 | D C+1 D1 Bb | " +
    "Bb1 C1 D1 Eb1 F1 G1 | Ab G F | Bb Eb D | Eb6 | " +
    "C G1 F1 G | C Ab1 G1 Ab | C1 G1 B1 F1 C1 Eb1 | D4 R | " +
    "G1 A1 B1 C1 D1 Eb1 | F Eb D | Eb1 F1 C B | C6",
    SongMeter.WALTZ, opening = 3 to 3),

  // J. S. Bach — Musette in D, BWV Anh. 126 (Public Domain, Mutopia). Complete piece, transposed to C major.
  SongChart("musette-in-d", "Musette in D", "J. S. Bach", 104,
    "G4 F1 E1 D1 C1 | G4 F1 E1 D1 C1 | E1 F1 G F E | D G E C | " +
    "G4 F1 E1 D1 C1 | G4 F1 E1 D1 C1 | E1 F1 G F E | D G C4 | " +
    "B1 C+1 D B1 C+1 D | G D D4 | G D G D | C+1 B1 A1 G1 A D | " +
    "D C# D C | R B G F# | D C# D C | R B G F# | " +
    "D1 C#1 B1 C#1 D1 C#1 B1 C#1 | D F# G C | B1 C+1 D G C | B1 C+1 D G4",
    opening = 5 to 1),

  // J. S. Bach — Bist du bei mir, BWV 508 (Public Domain, Mutopia). The aria melody without its closing phrase, in G major.
  SongChart("bist-du-bei-mir", "Bist du bei mir", "J. S. Bach", 92,
    "D G3 A1 | F#4 R | G C C | C4 B | " +
    "R1 D1 F#1 D1 C#1 D1 | A1 D1 F#1 D1 C#1 D1 | G E3 F#1 | F# D A | " +
    "D4 R | G B1 G1 F1 E1 | E6 | C+ A3 G1 | " +
    "F# F#1 E1 G | R1 G1 B1 G1 F#1 G1 | D1 G1 B1 G1 F#1 G1 | C A3 B1 | " +
    "B G D | G4 R | B G3 F#1 | E4 R | " +
    "A D3 E1 | C# B1 C#1 A | R1 E1 G1 E1 D#1 E1 | B1 E1 G1 E1 D#1 E1 | " +
    "A F#3 G1 | G E B | E4 R | D G3 A1 | " +
    "F#4 R | G C C | C4 B | G6",
    SongMeter.WALTZ, opening = 1 to 5),

  // J. S. Bach — Air on the G String, BWV 1068 (Public Domain, Mutopia). The melody with one ending, in F major: the note on each eighth, without its ornaments.
  SongChart("air-on-the-g-string", "Air on the G String", "J. S. Bach", 68,
    "A8 | R1 D1 G1 E1 E C | C+4 A1 Eb1 G1 C+1 | Bb4 G1 D1 F1 Bb1 | " +
    "A3 B1 F1 A1 G1 F1 | E1 D1 F1 E1 C4 | E F1 E1 C+3 Eb1 | D1 D1 C+1 Bb1 Bb A1 E1 | " +
    "D1 E1 F1 G1 A1 Bb A1 | G1 E1 E1 F1 D4 | F A1 G1 D3 C+1 | A1 C1 D E1 D1 C | " +
    "F3 A1 G3 Bb1 | A3 C+1 Bb4 | C E1 G1 Bb1 A3 | F A1 Eb1 D3 F1 | " +
    "E1 Bb D1 C1 G1 Bb1 A1 | F1 D1 F1 E1 F4",
    opening = 4 to 2),

  // Pyotr Ilyich Tchaikovsky — Morning Prayer, Op. 39 No. 1 (Public Domain, Mutopia). Complete 24-bar chorale, in Eb major.
  SongChart("morning-prayer", "Morning Prayer, Op. 39 No. 1", "Pyotr Ilyich Tchaikovsky", 72,
    "G G3 F1 | Ab G4 | F Eb F | G6 | " +
    "G C3 F1 | F Bb3 D1 | Eb Eb C+ | F6 | " +
    "G G3 F1 | Ab G3 G1 | Ab Bb C+ | D4 D | " +
    "B C+3 A1 | Bb G Ab | G F D | Eb R Eb | " +
    "D Ab G1 F1 | G R Eb | D Ab G1 F1 | G C Bb | " +
    "C4 D | Eb4 R | R Eb G | Bb6",
    SongMeter.WALTZ, opening = 3 to 3),

  // Pyotr Ilyich Tchaikovsky — March of the Wooden Soldiers, Op. 39 No. 5 (Public Domain, Mutopia). Complete 24-bar march, 0 folded notes.
  SongChart("march-of-the-wooden-soldiers", "March of the Wooden Soldiers", "Pyotr Ilyich Tchaikovsky", 116,
    "F1 R1 F1 R1 D D1 R1 | F1 R1 F1 R1 D D1 R1 | F1 R1 G1 R1 A1 R1 A1 R1 | Bb1 R1 G1 R1 G1 R3 | " +
    "F1 R1 F1 R1 D D1 R1 | F1 R1 F1 R1 D D1 R1 | F1 R1 G1 R1 A1 R1 A1 R1 | G1 R1 E1 R1 C1 R3 | " +
    "C1 R1 C1 R1 Db Db1 R1 | C1 R1 C1 R1 Db Db1 R1 | C1 R1 D1 R1 E1 R1 E1 R1 | F1 R1 D1 R1 B1 R3 | " +
    "C1 R1 C1 R1 Db Db1 R1 | C1 R1 C1 R1 Db Db1 R1 | C1 R1 D1 R1 E1 R1 E1 R1 | F1 R1 D1 R1 C1 R3 | " +
    "F1 R1 F1 R1 D D1 R1 | F1 R1 F1 R1 D D1 R1 | F1 R1 G1 R1 A1 R1 A1 R1 | Bb1 R1 G1 R1 G1 R3 | " +
    "F1 R1 F1 R1 D D1 R1 | F1 R1 F1 R1 D D1 R1 | F1 R1 G1 R1 A1 R1 A1 R1 | G1 R1 G1 R1 F4",
    opening = 3 to 3),

  // Franz Schubert — Moment Musical No. 3 in F minor, D. 780 (Public Domain, Mutopia). Complete A–B melody, in A minor.
  SongChart("moment-musical-no-3", "Moment Musical No. 3", "Franz Schubert", 96,
    "C C1 D1 C B | E4 E4 | C C1 D1 C E | A4 A4 | " +
    "A A1 Bb1 A A | A D1 R1 A4 | E1 D1 C1 D1 E1 F1 E1 Ab1 | A4 A4 | " +
    "C C1 D1 C B | E4 E4 | C C1 D1 C E | A4 A4 | " +
    "A A1 Bb1 A A | A D1 R1 A4 | E1 D1 C1 D1 E1 F1 E1 Ab1 | A4 A4 | " +
    "E4 E4 | E1 F1 G1 F1 F3 E1 | D D E1 D1 C1 D1 | D4 E4 | " +
    "C+4 C+4 | B1 A1 Ab1 A1 A4 | A1 G1 G4 G | G4 G4",
    opening = 2 to 4),

  // W. A. Mozart — Eine kleine Nachtmusik, K. 525, 1st mvt (Public Domain, Mutopia). Complete opening exposition in F major.
  SongChart("eine-kleine-nachtmusik", "Eine kleine Nachtmusik", "Mozart", 124,
    "F R1 C1 F R1 C1 | F1 C1 F1 A1 C+ R | Bb R1 G1 Bb R1 G1 | Bb1 G1 E1 G1 C R | " +
    "F1 R1 F3 A1 G1 F1 | F1 E1 E3 G1 Bb1 E1 | G1 F1 F3 A1 G1 F1 | F1 E1 E3 G1 Bb1 E1 | " +
    "F1 F1 E1 D1 F1 F1 G1 F1 | A1 A1 Bb1 A1 C+ R | C4 D4 | Bb Bb A A | " +
    "G G F1 E1 D1 E1 | F1 R1 G1 R1 A1 R3 | C4 D4 | C1 Bb1 Bb1 Bb1 Bb1 A1 A1 A1 | " +
    "A1 G1 G1 G1 F1 E1 D1 E1 | F5 F1 G1 E1 | A5 A1 Bb1 G1 | C1 C1 C1 C1 D1 D1 E1 E1 | " +
    "F1 F1 G1 G1 A1 A1 B1 B1 | C+3 G1 B B | C+3 G1 B B | C+4 C+4",
    opening = 3 to 3),

  // Friedrich Burgmüller — Arabesque, Op. 100 No. 2 (Public Domain, Mutopia). Complete 24-bar piece, in C minor.
  SongChart("arabesque-op-100", "Arabesque, Op. 100 No. 2", "Friedrich Burgmüller", 116,
    "C1 D1 Eb1 D1 C R | C1 D1 Eb1 F1 G R | F1 G1 Ab1 Bb1 C+ R | C+1 D1 Eb1 F1 G R | " +
    "R G G Ab | F R F4 | R Bb F G | Eb R G4 | " +
    "Eb4 Eb R | G6 D | Eb6 C | G6 D | " +
    "Eb6 C | C+6 G | Ab6 G | F Eb D C | " +
    "B4 G4 | C1 D1 Eb1 D1 C R | C1 D1 Eb1 F1 G R | F1 G1 Ab1 Bb1 C+ R | " +
    "C+1 D1 Eb1 F1 G R | R D D Eb | C4 G4 | C4 R4",
    opening = 1 to 5),

  // Scott Joplin — Maple Leaf Rag (Public Domain, Mutopia). Complete 16-bar A strain, in C major (0 folded notes).
  SongChart("maple-leaf-rag", "Maple Leaf Rag", "Scott Joplin", 104,
    "C1 G1 C1 E1 G B1 | G1 B1 D1 G5 | R1 C1 G1 C1 E1 G B1 | G1 B1 D1 G3 R1 G1 | " +
    "R1 C1 Eb1 Ab1 R1 G1 R1 G1 | R1 C1 Eb1 Ab1 R1 G1 R | R1 C1 Eb1 C+1 R1 C1 Eb1 C+1 | R1 C1 Eb1 C+1 R1 C1 Eb1 C+1 | " +
    "C+ C+ C+ C+1 C+1 | R1 G1 A1 E1 G1 A Ab1 | R1 D1 Eb1 C1 D1 E C1 | E1 C1 D C R1 C+1 | " +
    "C+ C+ C+ C+1 C+1 | R1 G1 A1 E1 G1 A Ab1 | R1 D1 Eb1 C1 D1 E C1 | E1 C1 D C4 | R1",
    pickup = 7, opening = 1 to 5),

  // Traditional — The First Noel (Public Domain, Mutopia). Complete 24-bar melody in C major (0 folded notes).
  SongChart("the-first-noel", "The First Noel", "Traditional", 92,
    "E1 D1 | C3 D1 E1 F1 | G4 A1 B1 | C+ B A | G4 A1 B1 | " +
    "C+ B A | G A B | C+ G F | E4 E1 D1 | " +
    "C3 D1 E1 F1 | G4 A1 B1 | C+ B A | G4 A1 B1 | " +
    "C+ B A | G A B | C+ G F | E4 E1 D1 | " +
    "C3 D1 E1 F1 | G4 C+1 B1 | A4 A | G4 G | " +
    "C+ B A | G A B | C+ G F | E4",
    SongMeter.WALTZ, pickup = 2, opening = 3 to 3),

  // Traditional — Good King Wenceslas (Public Domain, Mutopia). Complete 17-bar melody in F major (0 folded notes).
  SongChart("good-king-wenceslas", "Good King Wenceslas", "Traditional", 108,
    "F F F G | F F C4 | D C D E | F4 F4 | " +
    "F F F G | F F C4 | D C D E | F4 F4 | " +
    "C+ Bb A G | A G F4 | D C D E | F4 F4 | " +
    "C C D E | F F G4 | C+ Bb A G | F4 Bb4 | " +
    "F8",
    opening = 4 to 2),

  // Claude Debussy — Clair de Lune, Suite bergamasque III (Public Domain, Mutopia). Serene opening top melody in F major (C–C+).
  SongChart("clair-de-lune", "Clair de Lune", "Claude Debussy", 52,
    "C+3 A3 | A1 G1 A1 G3 | G1 F1 G1 A1 F2 | F1 E1 F1 E3 | " +
    "E1 D1 E1 G1 D1 C1 | D1 E1 D1 C3 | D3 E3 | G3 F3 | " +
    "C+3 A3 | A1 G1 A1 G3 | G1 F1 G1 C+2 A1 | A1 G1 A1 G2 F1 | " +
    "F1 G1 A1 G2 F1 | E1 F1 G1 F2 E1 | D1 E1 F1 G1 A1 G1 | F6",
    SongMeter.JIG, opening = 5 to 1),

  // Frédéric Chopin — Nocturne in E-flat major, Op. 9 No. 2 (Public Domain). Singing opening theme in F major (C–C+).
  SongChart("nocturne-op-9-no-2", "Nocturne, Op. 9 No. 2", "Frédéric Chopin", 54,
    "C1 | A3 G A1 | G3 F C1 | A3 D C+1 | Bb1 A1 G1 F E1 | " +
    "G3 F E1 | F3 D C1 | D1 E1 F1 G1 A1 Bb1 | A3 G C1 | " +
    "A3 G1 A1 G1 | F1 G1 F1 E1 F1 C1 | A3 D C+1 | Bb1 A1 G1 F G1 | " +
    "A3 G F1 | E1 F1 G1 A G1 | F1 G1 A1 Bb1 A1 G1 | F5",
    SongMeter.JIG, pickup = 1, opening = 1 to 5),

  // Edvard Grieg — Morning Mood, Peer Gynt Suite No. 1, Op. 46 No. 1 (Public Domain). Iconic dawn motif in C major with Eb major answer.
  SongChart("morning-mood", "Morning Mood, Op. 46 No. 1", "Edvard Grieg", 62,
    "G1 E1 D1 C1 D1 E1 | G1 E1 D1 C1 D1 E1 | G1 E1 G1 A1 E1 A1 | G1 E1 D1 C3 | " +
    "Bb1 G1 F1 Eb1 F1 G1 | Bb1 G1 F1 Eb1 F1 G1 | Bb1 G1 Bb1 C+1 G1 C+1 | Bb1 G1 F1 Eb3 | " +
    "C+1 A1 G1 E1 G1 A1 | C+1 A1 G1 E1 G1 A1 | B1 G1 F1 D1 F1 G1 | A1 G1 F1 E1 D1 E1 | " +
    "G1 E1 D1 C1 D1 E1 | G1 E1 D1 C1 D1 E1 | G1 E1 G1 A1 E1 A1 | G1 E1 D1 C3",
    SongMeter.JIG, opening = 5 to 1),

  // Pyotr Ilyich Tchaikovsky — Swan Lake Theme, Op. 20 (Public Domain). Act II scene melody in E minor (C–C+, 0 folded notes).
  SongChart("swan-lake-theme", "Swan Lake Theme", "Pyotr Ilyich Tchaikovsky", 84,
    "B4 E1 F#1 G1 A1 | B3 G1 B3 G1 | B3 E1 G E | C G F#4 | " +
    "B4 E1 F#1 G1 A1 | B3 G1 B3 G1 | B3 E1 G E | C G E4 | " +
    "G3 A1 B C+ | B3 A1 G A | B3 C+1 B A | G4 F#4 | " +
    "B4 E1 F#1 G1 A1 | B3 G1 B3 G1 | B3 E1 G E | C G E4",
    opening = 4 to 2),

  // Gabriel Fauré — Pavane, Op. 50 (Public Domain). Flowing flute melody transposed to F minor (C–C+).
  SongChart("pavane-op-50", "Pavane, Op. 50", "Gabriel Fauré", 64,
    "F3 G1 Ab3 Bb1 | Ab1 G1 Ab1 F1 G3 Ab1 | G1 F1 G1 Eb1 F3 E1 | C8 | " +
    "C3 Db1 Eb3 F1 | Eb1 Db1 Eb1 C1 Db3 Eb1 | Db1 C1 Db1 Bb1 C3 Bb1 | C6 R2 | " +
    "F3 G1 Ab3 Bb1 | Ab1 G1 Ab1 F1 G3 Ab1 | G1 F1 G1 Eb1 F3 E1 | C8 | " +
    "Ab3 Bb1 C+3 Bb1 | Ab1 G1 Ab1 F1 G3 F1 | Eb1 F1 G1 F1 E3 F1 | F8",
    opening = 2 to 4),

  // Johannes Brahms — Hungarian Dance No. 5 (Public Domain). Dramatic minor theme and Vivace in F minor (C–C+).
  SongChart("hungarian-dance-no-5", "Hungarian Dance No. 5", "Johannes Brahms", 112,
    "C3 F1 Ab3 F1 | E1 F1 G1 E1 F4 | Db3 F1 C3 F1 | E1 F1 G1 E1 C4 | " +
    "C3 F1 Ab3 F1 | Bb1 Ab1 G1 F1 G4 | Ab3 G1 F3 E1 | F1 G1 Ab1 G1 F4 | " +
    "C+ Bb1 Ab1 Bb Ab1 G1 | Ab G1 F1 G4 | C+ Bb1 Ab1 Bb Ab1 G1 | Ab G1 F1 C4 | " +
    "C3 F1 Ab3 F1 | E1 F1 G1 E1 F4 | Db3 F1 E1 F1 G1 E1 | F4 F4",
    opening = 1 to 5),

  // Georges Bizet — Habanera from Carmen (Public Domain). Chromatic verse in C minor and refrain in C major (C–C+).
  SongChart("habanera-carmen", "Habanera (Carmen)", "Georges Bizet", 96,
    "C+ B1 Bb1 A Ab1 G1 | Gb F1 E1 F G1 F1 | Eb D1 C1 D Eb1 D1 | C4 R4 | " +
    "C+ B1 Bb1 A Ab1 G1 | Gb F1 E1 F G1 F1 | Eb D1 C1 D Eb1 D1 | C4 R G | " +
    "E3 G1 C+3 G1 | A3 G1 F E | D3 F1 B3 A1 | G4 R G | " +
    "E3 G1 C+3 B1 | A3 G1 F E | D1 E1 F1 G1 A1 B1 C+1 B1 | C+4 C4",
    opening = 5 to 1),

  // Traditional — Tarantella Napoletana (Public Domain). Authentic fast 6/8 Neapolitan dance tune in D minor (C#–Bb).
  SongChart("tarantella-napoletana", "Tarantella Napoletana", "Traditional · Italian", 120,
    "A1 A1 A1 A1 G1 F1 | E1 F1 G1 F1 E1 D1 | A1 A1 A1 A1 G1 F1 | E1 F1 G1 A3 | " +
    "A1 A1 A1 A1 G1 F1 | E1 F1 G1 F1 E1 D1 | E1 F1 G1 F1 E1 C#1 | D3 D3 | " +
    "F1 G1 A1 Bb1 A1 G1 | F1 G1 A1 G1 F1 E1 | F1 G1 A1 Bb1 A1 G1 | A3 A3 | " +
    "A1 A1 A1 A1 G1 F1 | E1 F1 G1 F1 E1 D1 | E1 F1 G1 F1 E1 C#1 | D3 D3",
    SongMeter.JIG, opening = 4 to 2),

  // Traditional (Irish) — Danny Boy / Londonderry Air (Public Domain). Lyrical ballad in Eb major (C–C+).
  SongChart("danny-boy", "Danny Boy (Londonderry Air)", "Traditional · Irish", 64,
    "D1 Eb1 F1 | G3 F1 G1 C+1 Bb1 G1 | F1 Eb1 C3 Eb1 G1 Ab1 | Bb3 C+1 Bb1 G1 Eb1 G1 | F5 D1 Eb1 F1 | " +
    "G3 F1 G1 C+1 Bb1 G1 | F1 Eb1 C3 D1 Eb1 F1 | G3 Ab1 G1 F1 Eb1 F1 | Eb5 G1 Ab1 Bb1 | " +
    "C+3 Bb1 Bb1 G1 F1 G1 | F1 Eb1 C3 G1 Ab1 Bb1 | C+3 Bb1 Bb1 G1 Eb1 G1 | F5 G1 Ab1 Bb1 | " +
    "C+3 Bb1 Ab1 G1 F1 G1 | F1 Eb1 C3 D1 Eb1 F1 | G3 C+1 Bb1 G1 F1 D1 | Eb5",
    pickup = 3, opening = 2 to 4),

  // Traditional (Irish) — The Kesh Jig (Public Domain). Complete A and B strains in C major (C–C+, 0 folded notes).
  SongChart("the-kesh-jig", "The Kesh Jig", "Traditional · Irish", 112,
    "C1 D1 C1 C1 D1 E1 | D1 E1 D1 D1 E1 G1 | A1 G1 G1 C+1 G1 G1 | A1 G1 E1 G1 E1 D1 | " +
    "C1 D1 C1 C1 D1 E1 | D1 E1 D1 D1 E1 G1 | A1 G1 G1 C+1 G1 E1 | D1 C1 C1 C3 | " +
    "E E1 G1 E1 E1 | A1 E1 E1 G1 E1 E1 | E E1 G1 E1 D1 | C1 D1 E1 G1 E1 D1 | " +
    "E E1 G1 E1 E1 | A1 E1 E1 G1 E1 D1 | C+1 B1 A1 G1 E1 D1 | E1 C1 C1 C3",
    SongMeter.JIG, opening = 1 to 5),

  // Traditional (Sea Shanty) — Drunken Sailor (Public Domain). Complete verse and chorus in D Dorian (C–C+, 0 folded notes).
  SongChart("drunken-sailor", "Drunken Sailor", "Traditional · Sea Shanty", 120,
    "A A1 A1 A A1 A1 | A D F A | G G1 G1 G G1 G1 | G C E G | " +
    "A A1 A1 A A1 A1 | A B C+ A | G3 E1 C E | D4 D4 | " +
    "A4 A3 A1 | A D F A | G4 G3 G1 | G C E G | " +
    "A4 A3 A1 | A B C+ A | G3 E1 C E | D4 D4",
    opening = 3 to 3),

  // Quirino Mendoza y Cortés — Cielito Lindo (1882, Public Domain). Bright Mexican waltz verse and chorus in C major (C–C+).
  SongChart("cielito-lindo", "Cielito Lindo", "Traditional · Quirino Mendoza y Cortés", 132,
    "C+4 C+ | A B G | C+4 C+ | A B G | " +
    "C+4 C+ | A B G | F4 D | D4 R | " +
    "B4 B | B A G | B4 B | B A G | " +
    "F4 D | G F E | D4 C | C4 R | " +
    "C+4 A | G4 F | G4 A | G F E | " +
    "D F A | G4 F | E4 D | C6",
    SongMeter.WALTZ, opening = 5 to 1),

  // Traditional (Baroque / Iberian) — La Folia (Public Domain). Complete 16-bar sarabande ground theme in D minor (C#–Bb).
  SongChart("la-folia", "La Folia", "Traditional · Baroque", 76,
    "F F3 E1 | E E3 F1 | F F3 G1 | G G3 A1 | " +
    "A A3 G1 | G G3 F1 | F E3 D1 | E6 | " +
    "F F3 E1 | E E3 F1 | F F3 G1 | G G3 A1 | " +
    "A A3 Bb1 | G G3 F1 | F E3 C#1 | D6",
    SongMeter.WALTZ, opening = 3 to 3),

  // Daniel Alomía Robles — El Cóndor Pasa (1913, Public Domain). Haunting Andean melody in D minor (C–C+, 0 folded notes).
  SongChart("el-condor-pasa", "El Cóndor Pasa", "Traditional · Daniel Alomía Robles", 90,
    "D1 C#1 D1 E1 F E1 F1 | G A6 | C+4 A4 | G1 F1 D6 | " +
    "D1 C#1 D1 E1 F E1 F1 | G A6 | C+4 A1 G1 F1 G1 | D8 | " +
    "C+4 C+ A | G3 F1 G A | F4 D4 | F4 G A | " +
    "C+4 C+ A | G3 F1 E D | F3 E1 D C | D8",
    opening = 2 to 4),

  // Erik Satie — Gnossienne No. 1 (Public Domain). Hypnotic melody in C minor (C–C+).
  SongChart("gnossienne-no-1", "Gnossienne No. 1", "Erik Satie", 80,
    "G1 Bb1 A2 G2 | F#4 F#4 | R2 G1 Bb1 A2 G2 | C+4 C+4 | " +
    "R2 G1 Bb1 A2 G2 | F#4 D4 | D2 D6 | D2 C6 | " +
    "F4 D4 | F4 D4 | D2 C6 | C8 | " +
    "R2 G1 Bb1 A2 G2 | F#4 D4 | D2 D6 | D2 C6 | C2",
    pickup = 6, opening = 3 to 3),

  // J. S. Bach — Little Prelude in C major, BWV 939 (Public Domain). Crisp Baroque broken-chord study (C–C+).
  SongChart("little-prelude-bwv-939", "Little Prelude, BWV 939", "J. S. Bach", 96,
    "C1 E1 G1 E1 C1 Bb1 G1 A1 | C1 F1 A1 F1 C1 C+1 A1 B1 | G1 B1 D1 B1 G1 F1 D1 E1 | E4 R2 E2 | " +
    "D4 R2 D2 | D1 G1 B1 D1 B2 E2 | C4 R2 C2 | C1 D1 F#1 A1 F#1 D1 C+1 A1 | " +
    "B1 G1 B1 D1 B1 G1 F1 D1 | E1 G1 C1 E1 C1 G1 G1 E1 | F#1 A1 C1 F#1 C1 A1 A1 F#1 | G4 R2 B2 | " +
    "C1 E1 G1 C+1 G1 E1 Bb1 G1 | A1 F1 D1 B1 G1 B1 D1 F1 | G2 C4 B2 | C8",
    opening = 1 to 5),

  // Robert Schumann — The Happy Farmer, Op. 68 No. 10 (Public Domain). Cheerful melody in original F major (C–C+).
  SongChart("happy-farmer", "The Happy Farmer", "Robert Schumann", 96,
    "C1 | F3 A1 C+3 F1 | Bb1 D1 F1 D1 C+3 A1 | Bb1 G1 E1 Bb1 A1 F1 C1 A1 | E2 D2 C2 R1 C1 | " +
    "F3 A1 C+3 F1 | Bb1 D1 F1 D1 C+3 A1 | Bb1 G1 E1 Bb1 A1 F1 C1 A1 | E2 D2 C2 R1 C1 | " +
    "G3 F1 E3 C1 | G1 F1 E1 D1 E3 C1 | F3 A1 C+3 F1 | Bb1 D1 F1 D1 C+3 A1 | " +
    "Bb1 G1 E1 Bb1 A1 F1 C1 A1 | G2 E2 F2 R1 C1 | G3 F1 E3 C1 | G1 F1 E1 D1 E3 C1 | " +
    "F3 A1 C+3 F1 | Bb1 D1 F1 D1 C+3 A1 | Bb1 G1 E1 Bb1 A1 F1 C1 A1 | G2 E2 F3",
    pickup = 1, opening = 1 to 5),

  // Johann Strauss II — The Blue Danube, Op. 314 (Public Domain). Classic Viennese waltz theme in original D major.
  SongChart("blue-danube", "The Blue Danube", "Johann Strauss II", 136,
    "D2 | D2 F#2 A2 | A4 A2 | A4 F#2 | F#4 D2 | " +
    "D2 F#2 A2 | A4 A2 | A4 G2 | G4 C#2 | " +
    "C#2 E2 B2 | B4 B2 | B4 G2 | G4 C#2 | " +
    "C#2 E2 B2 | B4 B2 | B4 F#2 | D4",
    SongMeter.WALTZ, pickup = 2, opening = 1 to 5),

  // W. A. Mozart — Piano Sonata No. 16 in C major, K. 545, 1st mvt (Public Domain). Sparkling opening across two octaves.
  SongChart("sonata-k545-two-octaves", "Sonata in C, K. 545 (Two Octaves)", "Mozart", 116,
    "C+8 E+4 G+4 | B6 C+1 D+1 C+4 R4 | A+8 G+4 C+4 | G+4 F+2 E+1 F+1 E+4 R4 | " +
    "A2 B1 C+1 D+1 E+1 F+1 G+1 A+1 G+1 F+1 E+1 D+1 C+1 B1 A1 | " +
    "G2 A1 B1 C+1 D+1 E+1 F+1 G+1 F+1 E+1 D+1 C+1 B1 A1 G1 | " +
    "F2 G1 A1 B1 C+1 D+1 E+1 F+1 E+1 D+1 C+1 B1 A1 G1 F1 | " +
    "E2 F1 G1 A1 B1 C+1 D+1 E+1 D+1 C+1 B1 A1 G1 F1 E1 | " +
    "D2 E1 F1 G1 A1 B1 C#+1 D+1 A1 B1 C#+1 D+1 E+1 F+1 G+1 | " +
    "A+1 B+1 A+1 G+1 F+1 E+1 F+1 G+1 A+1 G+1 F+1 E+1 D+1 C+1 B1 A1 | " +
    "B2 G+2 E+2 C+2 D+2 G+2 E+2 C+2 | D+4 G+4 G4 R4",
    opening = 1 to 5, subdivision = 2, twoOctaves = true),

  // Modest Mussorgsky — Promenade from Pictures at an Exhibition (Public Domain, Mutopia promenade-1). Opening theme in C–C+.
  SongChart("promenade-pictures", "Promenade (Pictures at an Exhibition)", "Modest Mussorgsky", 96,
    "D2 C2 F2 G1 C+1 | A2 G1 C+1 A2 F2 | G2 D2 C4 | " +
    "D2 C2 F2 G1 C+1 | A2 G1 C+1 A2 F2 | G2 D2 C4 | " +
    "C2 D2 A2 C1 D1 | G4 D1 E1 C2 | C+2 A2 G1 F1 C2 | " +
    "D2 C2 F2 G1 C+1 | A2 G1 C+1 A2 F2 | G2 D2 C4",
    opening = 2 to 4),

  // Traditional (Scottish) — Auld Lang Syne (Public Domain). Complete verse and chorus in Eb major (C–C+).
  SongChart("auld-lang-syne", "Auld Lang Syne", "Traditional · Scottish", 84,
    "Bb2 | Eb3 Eb1 Eb2 G2 | F3 Eb1 F2 G1 F1 | Eb3 Eb1 G2 Bb2 | C+2 R4 C+2 | " +
    "Bb3 G1 G2 Eb2 | F3 Eb1 F2 G1 F1 | Eb3 C1 C2 Bb2 | Eb4 R2 Bb2 | " +
    "Bb3 G1 G2 Eb2 | F3 Eb1 F2 Bb2 | Bb3 G1 G2 Bb2 | C+2 R4 C+2 | " +
    "Bb3 G1 G2 Eb2 | F3 Eb1 F2 G1 F1 | Eb3 C1 C2 Bb2 | Eb6",
    pickup = 2, opening = 4 to 2),

  // Traditional (American) — Shenandoah (Public Domain). Lyrical river ballad in F major (C–C+).
  SongChart("shenandoah", "Shenandoah", "Traditional · American", 72,
    "C2 | F3 F1 F2 G1 A1 | Bb2 A2 G2 R1 A1 | G2 F2 A3 G1 | F4 R2 A2 | " +
    "C+3 C+1 C+2 A1 F1 | G2 A2 G2 R1 F1 | G3 A1 G2 F2 | D4 R2 C2 | " +
    "F3 F1 F2 G1 A1 | Bb2 A2 G2 R1 A1 | G2 F2 A3 G1 | F6",
    pickup = 2, opening = 1 to 5),

  // Traditional (Spiritual) — Swing Low, Sweet Chariot (Public Domain). Complete refrain and verse in F major (C–C+).
  SongChart("swing-low-sweet-chariot", "Swing Low, Sweet Chariot", "Traditional · Spiritual", 80,
    "A2 | F4 A2 F2 | F2 D2 C2 C1 C1 | F2 F2 F2 F2 | A4 C+4 | " +
    "C+4 A2 F2 | F2 D2 C2 C1 C1 | F2 F2 G2 G2 | F6 A2 | " +
    "A2 F2 A2 F2 | F2 D2 C2 C1 C1 | F2 F2 F2 F2 | A4 C+4 | " +
    "C+2 A2 A2 F2 | F2 D2 C2 C1 C1 | F2 F2 G2 G2 | F6",
    pickup = 2, opening = 3 to 3),

  // Traditional (Sea Shanty) — Wellerman (Public Domain). Driving verse and chorus in C minor (C–C+).
  SongChart("wellerman", "Wellerman", "Traditional · Sea Shanty", 108,
    "C2 | C2 C1 C1 C2 Eb2 | G2 G2 G2 G2 | Ab2 F2 F2 Ab2 | G4 R2 C2 | " +
    "C2 C1 C1 C2 Eb2 | G2 G2 G2 F2 | Eb2 D2 C2 D2 | C4 R2 C+2 | " +
    "C+3 Ab1 Ab2 Ab2 | G2 Eb2 Eb2 G2 | Ab2 F2 F2 Ab2 | G4 R2 C+2 | " +
    "C+3 Ab1 Ab2 Ab2 | G2 Eb2 Eb2 G2 | Ab2 G2 F2 D2 | C6",
    pickup = 2, opening = 1 to 5),

  // Nine Inch Nails — Ghosts I–IV (CC BY-NC-SA 3.0), transcribed from the official isolated piano stems.
  // Ordered at the end of the library so 1 Ghosts I and 2 Ghosts I appear immediately on the left arc of the initial carousel.
  // Complete piano theme from Piano 13.wav, transposed a whole step from G major to F major (C–Bb).
  SongChart("13-ghosts-ii", "13 Ghosts II", "Nine Inch Nails", 59,
    "F3 D5 | A3 D5 | E F1 Bb5 | G F1 C5 | " +
    "F3 D5 | A3 D5 | E F1 Bb5 | G1 F2 F5 | " +
    "F3 D5 | A3 D5 | E F1 Bb5 | G F1 C5 | " +
    "F3 D5 | A3 D5 | E F1 Bb5 | G1 F2 F5",
    opening = 3 to 3),

  // Complete solo piano melody from Piano 2.wav, transposed from G minor to C minor (C–Ab) with 1-bar breaths.
  SongChart("2-ghosts-i", "2 Ghosts I", "Nine Inch Nails", 63,
    "G Ab | D4 Eb | R G Ab | D4 Eb | " +
    "R G F | C4 Db | R G Ab | D4 Eb | " +
    "R G Ab | D4 Eb | R G Ab | D4 Eb | " +
    "R G F | C4 Db | R Db C | G4 Ab | R",
    SongMeter.WALTZ, pickup = 4, opening = 4 to 2),

  // Complete A theme and B ostinato in original A minor (white keys D–B).
  SongChart("1-ghosts-i", "1 Ghosts I", "Nine Inch Nails", 60,
    "E A3 B1 | F4 F | E6 | E6 | " +
    "E A3 B1 | A G F | E6 | E6 | " +
    "A A3 B1 | A G F | E D3 F1 | E D D1 E1 | " +
    "A A4 | F G4 | F6 | D6 | " +
    "R D4 | F D4 | R F4 | D E4 | " +
    "E D4 | F D4 | R E4 | D6",
    SongMeter.WALTZ, opening = 2 to 4)
)
