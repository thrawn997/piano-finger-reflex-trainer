package com.pianoreflex.trainer

/** Short piano reductions of public-domain scores. Pairs of 2/4 measures share a common-time bar. */
internal val stageStudies = listOf(
  Study("tchaikovsky-sugar-plum-fairy", "Dance of the Sugar Plum Fairy", "Pyotr Ilyich Tchaikovsky", 76, SongMeter.COMMON,
    melody = "G+1 E+1 G+2 F#+2 | D#+2 E+2 D+1 D+1 D+2 C#+1 C#+1 C#+2 C+1 C+1 C+2 | " +
      "B1 E+1 B1 E+1 B2 R2 R2 G1 E1 G2 F#2 | C+2 B2 G+1 G+1 G+2 F#+1 F#+1 F#+2 E+1 E+1 E+2 | " +
      "D#+1 E+1 D#+1 E+1 D#+2 R2 R2 G+1 E+1 G+2 F#+2 | " +
      "D#+2 E+2 D+1 D+1 D+2 C#+1 C#+1 C#+2 C+1 C+1 C+2 | B1 E+1 B1 E+1 B2 R2 R2 E+1 C#+1 E+2 D#+2 | " +
      "R2 D+1 B1 D+2 C#+2 R2 C+1 A1 C+2 B2 | R2 B1 D#+1 F#+1 B+1 E+2 E2",
    bass = "(G B)2 E2 (A C+)2 | E2 (G# C#+)2 E2 (F# B)2 E2 (F# C#+)2 E2 (F# D#+)2 | " +
      "E2 (G B)2 E2 D2 A#2 (E+ G+)2 A2 (D#+ G+)2 | " +
      "G2 (C+ E+)2 F#2 (D#+ F#+)2 E2 (C#+ G+)2 E2 (C#+ A#+)2 | " +
      "B2 (D#+ F#+)2 B2 F#2 E2 (G B)2 E2 (A C+)2 | " +
      "E2 (G# C#+)2 E2 (F# B)2 E2 (F# C#+)2 E2 (F# D#+)2 | E2 (G B)2 E2 D2 C#2 (E A)2 C#2 (E G)2 | " +
      "D2 (F# A)2 A2 (E G)2 C2 (E A)2 B2 (D#+ F#+)2 | B2 (D#+ F#+)2 A2 (E G B)4",
    source = "Nutcracker Suite, Op. 71a, IIb, p. 13. Piano solo, Jurgenson, 1892, Rahter reprint, 1898 (IMSLP 57454).",
    subdivision = 2, pickup = 6),
  Study("tchaikovsky-waltz-of-the-flowers", "Waltz of the Flowers", "Pyotr Ilyich Tchaikovsky", 116, SongMeter.WALTZ,
    melody = "F#+12 C#+6 | E+12 B6 | D+12 G6 | C#+2 D+2 C#+2 A#3 R3 A#3 R3 | G+12 D+6 | F#+12 C#+6 | " +
      "E+12 A6 | D+2 E+2 D+2 C#+3 R3 D+3 R3 | F#+12 C#+6 | E+12 B6 | D+12 G6 | " +
      "C#+2 D+2 C#+2 A#3 R3 A#3 R3 | G+12 D+6 | G+12 D+6 | G+12 E+6 | A+3 A3 B3 C#+3 D+3 E+3",
    bass = "D (F# A) (F# A) | A (C#+ E+) (C#+ E+) | B (D+ G+) (D+ G+) | A (C#+ G+) (C#+ G+) | " +
      "G (B D+) (B D+) | A (D+ F#+) (D+ F#+) | D (F# A) (F# A) | A (C#+ E+) (C#+ E+) | " +
      "D (F# A) (F# A) | A (C#+ E+) (C#+ E+) | B (D+ G+) (D+ G+) | A (C#+ G+) (C#+ G+) | " +
      "G# (B D+) (B D+) | A (C#+ E+) (C#+ E+) | A (C+ E+) (C+ E+) | A (C#+ E+) (A C#+ G+)",
    source = "Nutcracker Suite, Op. 71a, III, p. 31. Piano solo, Jurgenson, 1892, Rahter reprint, 1898 (IMSLP 57454).",
    subdivision = 3),
  Study("saint-saens-the-swan", "The Swan", "Camille Saint-Saëns", 74, SongMeter.WALTZ,
    melody = "G+ F#+ B | E+ D+ G | A4 A1 B1 | C+4 R | E4 F#1 G1 | A1 B1 C+1 D+1 E+1 F#+1 | B+6 | B+1 R5",
    bass = "G1 D+1 G+1 D+1 G1 D+1 | G+1 D+1 G1 D+1 G+1 D+1 | G1 E+1 A+1 E+1 G1 E+1 | " +
      "A+1 E+1 G1 E+1 A+1 E+1 | G1 E+1 A+1 E+1 G1 E+1 | C+1 E+1 A+1 E+1 C+1 E+1 | " +
      "G1 D+1 G+1 D+1 G1 D+1 | G+1 D+1 G1 D+1 (B D+ G+)",
    source = "Le Cygne, bars 2–5. Durand & Schoenewerk, 1887, D.S. 3891. Cello part, Carl Fischer, 1907 (IMSLP 925269)."),
  Study("saint-saens-danse-macabre", "Danse Macabre", "Camille Saint-Saëns", 112, SongMeter.WALTZ,
    melody = "G G1 Bb1 G1 A1 | Bb A1 Bb1 G1 Bb1 | A1 G1 G1 Bb1 G1 A1 | Bb A1 Bb1 G1 Bb1 | " +
      "Ab1 R1 Ab1 C+1 Ab1 Bb1 | C+ Bb1 C+1 Ab1 C+1 | Bb1 Ab1 Ab1 C+1 Ab1 Bb1 | C+ Ab1 C+1 Bb1 Ab1",
    bass = "G (Bb D+) (Bb D+) | G (Bb D+) (Bb D+) | G (Bb D+) (Bb D+) | G (Bb D+) (Bb D+) | " +
      "F (Ab C+ F+) (Ab C+ F+) | F (Ab C+ F+) (Ab C+ F+) | F (Ab C+ F+) (Ab C+ F+) | " +
      "F (Ab C+ F+) (Ab C+ F+)",
    source = "Danse macabre, Op. 40, p. 2. H. Cramer, Durand, Schoenewerk & Cie, 1876, plate 2288 (IMSLP 6041)."),
  Study("satie-gnossienne-2", "Gnossienne No. 2", "Erik Satie", 62, SongMeter.COMMON,
    melody = "D+2 E+10 C+2 D+2 C+2 D+2 C+2 D+2 | Bb2 C+10 A2 Bb2 A2 Bb2 A2 Bb2 | G2 B16 E6 | E24 | " +
      "D+2 E+10 C+2 D+2 C+2 D+2 C+2 D+2 | Bb2 C+10 A2 Bb2 A2 Bb2 A2 Bb2 | Ab2 F16 D6 | D24",
    bass = "G (Ab E+ G+) (G D+ F+) R | G (Ab E+ G+) (G D+ F+) R | E (G B E+) R (G B E+) | " +
      "E (F A D+) (G B E+) R | G (Ab E+ G+) (G D+ F+) R | G (Ab E+ G+) (G D+ F+) R | " +
      "D (F Ab D+) R (F Ab D+) | D (F A D+) (F Ab D+) R",
    source = "Trois Gnossiennes, No. 2, p. 3. Rouart, Lerolle & Cie, 1913, plates R.L. 9884–9886 (IMSLP 3007).",
    subdivision = 3),
  Study("grieg-march-of-the-trolls", "March of the Trolls", "Edvard Grieg", 76, SongMeter.COMMON,
    melody = "D1 E1 F1 G1 | A4 D+4 D+4 C#+4 C#+4 C+4 C+4 B4 | B4 Bb4 Bb4 A4 G#4 G#8 G1 A1 Bb1 C+1 | " +
      "D+4 G+4 G+4 F#+4 F#+4 F+4 F+4 E+4 | E+4 Eb+4 Eb+4 D+4 C#+4 C#+8 R4 | " +
      "D+1 E+1 F+1 G+1 A+4 G+1 F+1 E+1 D+1 C#+4 Bb1 C+1 D+1 E+1 F+4 E+1 D+1 C+1 Bb1 A4 | " +
      "G1 A1 Bb1 C+1 D+4 C+1 Bb1 A1 G1 F4 R4 E12 | D+1 C+1 Bb1 A1 G4 D+1 C+1 Bb1 A1 G4 R4 E12 | " +
      "D+1 C+1 Bb1 A1 G4 D+1 C+1 Bb1 A1 G4 R4 (A C#+)4 D+4",
    bass = "A4 | D4 (A D+)4 D4 (A D+)4 D4 (A D+)4 D4 (A D+)4 | D4 (A D+)4 D4 (A D+)4 D4 A4 D4 A4 | " +
      "D4 (Bb D+)4 D4 (Bb D+)4 D4 (Bb D+)4 D4 (Bb D+)4 | D4 (Bb D+)4 D4 (Bb D+)4 D4 A4 D4 A4 | " +
      "R4 (D+ A+)4 R4 (A E+)4 R4 (C+ F+)4 R4 (E C+)4 | R4 (Eb Bb)4 R4 (D A)4 A4 E+4 A4 E+4 | " +
      "Eb4 Bb4 Eb4 Bb4 A4 E+4 A4 E+4 | Eb4 Bb4 Eb4 Bb4 D4 (A C#+)4 (D A)4",
    source = "Lyric Pieces, Op. 54, No. 3, opening. Klavierwerke I, C.F. Peters, 1902, plate 8800 (IMSLP 183).",
    subdivision = 4, pickup = 4),
  Study("wagner-ride-of-the-valkyries", "Ride of the Valkyries", "Richard Wagner", 90, SongMeter.WALTZ,
    melody = "G2 | C+3 G1 C+2 E+6 C+6 | E+3 C+1 E+2 G+6 E+6 | G+3 E+1 G+2 B+6 B6 | E+3 B1 E+2 G#+10 E2 | " +
      "F3 D1 F2 A8 R2 E+2 | F+3 D+1 F+2 A+8 R2 E2 | F3 D1 F2 Bb6 E6 | E3 A1 C+2 E+10",
    bass = "G2 | C6 C3 C+1 G2 G3 C+1 G2 | C6 C3 C+1 G2 G3 C+1 G2 | C6 C3 C+1 G2 G3 C+1 G2 | " +
      "E6 E3 B1 G#2 (E G# B)6 | D6 D3 D+1 A2 A3 D+1 A2 | D6 D3 D+1 A2 A3 D+1 A2 | " +
      "Bb6 Bb3 F+1 D+2 (E G# B)6 | A6 E3 C+1 A2 (A C+ E+)4",
    source = "Der Ritt der Walküren, horn calls, pp. 7–10. B. Schott’s Söhne, ca. 1877, plate 22139 (IMSLP 1006817).",
    subdivision = 3, pickup = 2),
  Study("offenbach-can-can", "Can-Can", "Jacques Offenbach", 116, SongMeter.COMMON,
    melody = "D | G4 A1 C+1 B1 A1 | D+ D+ D+1 E+1 B1 C+1 | A A A1 C+1 B1 A1 | " +
      "G1 G+1 F#+1 E+1 D+1 C+1 B1 A1 | G4 A1 C+1 B1 A1 | D+ D+ D+1 E+1 B1 C+1 | A A A1 C+1 B1 A1 | " +
      "G1 D+1 A1 B1 G",
    bass = "D | G (B D+ G+) D (F# A C+) | G (B D+ G+) G (B D+ G+) | D (F# A C+) D (F# A C+) | " +
      "G (B D+ G+) D (F# A C+) | G (B D+ G+) D (F# A C+) | G (B D+ G+) G (B D+ G+) | " +
      "D (F# A C+) D (F# A C+) | G (D F# C+) (G B D+)",
    source = "Orphée aux enfers, Act II, No. 15b, Galop infernal, p. 123. Bote & Bock, ca. 1880, plate 10779 (IMSLP 26815).",
    pickup = 2),
  Study("rossini-william-tell-finale", "William Tell Overture – Finale", "Gioachino Rossini", 104, SongMeter.COMMON,
    melody = "G#1 G#1 | G#2 G#1 G#1 G#2 G#1 G#1 G#2 C#+2 G#2 C#+2 | G#2 C#+2 G#2 F#2 E2 D#2 C#2 G#1 G#1 | " +
      "G#2 G#1 G#1 G#2 G#1 G#1 G#2 C#+2 G#2 C#+2 | G#2 C#+2 B2 A#2 B2 A#2 B2 G#1 G#1 | " +
      "G#2 G#1 G#1 G#2 G#1 G#1 G#2 C#+2 G#2 C#+2 | G#2 C#+2 G#2 F#2 E2 D#2 C#2 G#1 G#1 | " +
      "G#2 G#1 G#1 G#2 G#1 G#1 G#2 C#+2 G#2 C#+2 | G#2 C#+2 B2 A#2 B6",
    bass = "G#2 | C#2 (E G#)2 C#2 (E G#)2 C#2 (E G#)2 G#2 (E G#)2 | C#2 (E G#)2 G#2 B2 C#2 G#2 C#+2 R2 | " +
      "C#2 (E G#)2 C#2 (E G#)2 C#2 (E G#)2 G#2 (E G#)2 | C#2 (E G#)2 F#2 A#2 B2 F#2 B2 R2 | " +
      "C#2 (E G#)2 C#2 (E G#)2 C#2 (E G#)2 G#2 (E G#)2 | C#2 (E G#)2 G#2 B2 C#2 G#2 C#+2 R2 | " +
      "C#2 (E G#)2 C#2 (E G#)2 C#2 (E G#)2 G#2 (E G#)2 | C#2 (E G#)2 F#2 A#2 (B D#+ F#+)6",
    source = "Guillaume Tell, overture, bars 259–275. Breitkopf & Härtel, 1899, pp. 30–31 (IMSLP 33461).",
    subdivision = 2, pickup = 2),
  Study("joplin-the-easy-winners", "The Easy Winners", "Scott Joplin", 76, SongMeter.COMMON,
    melody = "(F A)2 (F A)4 (A C+)2 (G# D+)1 (A C+)2 (G# D+)1 (A C+)1 (G# D+)1 (A C+)2 | " +
      "A+1 G+2 A+1 G+1 A+1 G+1 C+3 C1 D1 E1 F1 G1 G#1 | " +
      "(F A)2 (F A)4 (A C+)2 (G# D+)1 (A C+)2 (G# D+)1 (A C+)1 (A C+)1 (A C+)2 | " +
      "C+1 G2 C+1 B1 C+1 D+2 C+4 E1 C1 E1 Ab1 | " +
      "(F A)2 (F A)4 (A C+)2 (G# D+)1 (A C+)2 (G# D+)1 (A C+)1 (G# D+)1 (A C+)2 | " +
      "A+1 G+2 A+1 G+1 G+1 A+1 Bb+2 A1 C#+1 E+1 Bb+2 E+1 G+1 | " +
      "A+1 G+2 A+1 G+1 A+1 G+1 C+2 D+1 C+1 Bb1 A1 C+2 C+1 | " +
      "(G# C+)1 (G Bb)2 (G# C+)1 (G Bb)1 (D F A)1 (D F G)2 F6 R2",
    bass = "F2 (A C+ F+)2 C2 (A C+ F+)2 F2 (A C+ F+)2 C2 (A C+ F+)2 | " +
      "D2 (A D+ F+)2 D2 (A D+ F+)2 F2 (A C+ F+)2 C2 (A C+ F+)2 | " +
      "F2 (A C+ F+)2 C2 (A C+ F+)2 F2 (A C+ F+)2 F#2 (A D+ F#+)2 | " +
      "G2 (Bb D+ G+)2 G2 (D+ G+)2 A2 Ab2 G2 F2 | " +
      "F2 (A C+ F+)2 C2 (A C+ F+)2 F2 (A C+ F+)2 C2 (A C+ F+)2 | " +
      "D2 (A D+ F+)2 F2 (A D+ F+)2 A2 E2 A2 (C#+ G+)2 | " +
      "G2 (Bb D+ G+)2 G2 (Bb D+ G+)2 F2 (A C+ F+)2 C2 (A C+ F+)2 | " +
      "C2 (E G Bb)2 C2 (E G Bb)2 F2 C2 D2 E2",
    source = "The Easy Winners, first strain, pp. 1–2. Scott Joplin, St. Louis, 1901 (IMSLP 5448).",
    subdivision = 2),
)
