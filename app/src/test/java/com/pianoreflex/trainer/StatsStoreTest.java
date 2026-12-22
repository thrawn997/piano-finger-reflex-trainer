package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class StatsStoreTest {
  private static final long DAY = 86400000L;
  // Local noon, so adding whole days never crosses a date boundary in any time zone.
  private static final long T0 = new java.util.GregorianCalendar(2026, 10, 30, 12, 0, 0).getTimeInMillis();

  @Rule public TemporaryFolder tmp = new TemporaryFolder();

  private static List<Rep> sample() {
    List<Rep> reps = new ArrayList<>();
    reps.add(new Rep(T0, true, 0, "C", 900, true));
    reps.add(new Rep(T0 + 1000, true, 0, "D", 1100, false));
    reps.add(new Rep(T0 + DAY, false, 4, "E", 1300, true));
    reps.add(new Rep(T0 + DAY + 1000, true, 2, "F", 1500, true));
    return reps;
  }

  @Test public void appendThenLoadKeepsEveryField() throws Exception {
    File f = new File(tmp.getRoot(), "history.csv");
    for (Rep r : sample()) assertTrue(StatsStore.append(f, r));
    List<Rep> back = StatsStore.load(f);
    assertEquals(4, back.size());
    Rep r = back.get(2);
    assertEquals(T0 + DAY, r.ts);
    assertFalse(r.rightHand);
    assertEquals(4, r.finger);
    assertEquals("E", r.note);
    assertEquals(1300, r.ms);
    assertTrue(r.correct);
    assertFalse(back.get(1).correct);
  }

  @Test public void writtenFileStartsWithHeader() throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    StatsStore.write(out, sample());
    String[] lines = out.toString("UTF-8").split("\n");
    assertEquals(StatsStore.HEADER, lines[0]);
    assertEquals(5, lines.length);
  }

  @Test public void importingTheSameFileTwiceAddsNothing() throws Exception {
    List<Rep> history = sample();
    assertEquals(0, StatsStore.merge(history, sample()));
    assertEquals(4, history.size());
  }

  @Test public void mergeAddsNewRepsInTimeOrder() {
    List<Rep> history = sample();
    List<Rep> incoming = new ArrayList<>();
    incoming.add(new Rep(T0 - 5000, true, 0, "G", 700, true));
    assertEquals(1, StatsStore.merge(history, incoming));
    assertEquals("G", history.get(0).note);
  }

  @Test public void unreadableLinesAreSkipped() throws Exception {
    String junk = "hello,world\n\n1,2,3\ntime,x,letter,,0,H,5,1\n2026-01-01 00:00:00,-4,letter,,0,C,5,1\n";
    assertTrue(StatsStore.read(new ByteArrayInputStream(junk.getBytes(StandardCharsets.UTF_8))).isEmpty());
  }

  @Test public void modesAndDaysAreSeparated() {
    List<Rep> history = sample();
    assertEquals(2, StatsStore.forMode(history, StatsStore.LETTERS).size());
    assertEquals(2, StatsStore.forMode(history, StatsStore.FINGER).size());
    List<StatsStore.Day> days = StatsStore.days(history);
    assertEquals(2, days.size());
    assertEquals(2, days.get(0).reps);
    assertEquals(50, days.get(0).accuracy());
    assertEquals(900, days.get(0).avgMs());
    assertEquals(1400, days.get(1).avgMs());
  }

  @Test public void handsTogetherRepsKeepTheirModeAndGap() throws Exception {
    File f = new File(tmp.getRoot(), "history.csv");
    assertTrue(StatsStore.append(f, new Rep(T0, true, 3, "C", 1400, true, true, 45)));
    assertTrue(StatsStore.append(f, new Rep(T0 + 1000, true, 3, "D", 1500, true, true, -1)));
    assertTrue(StatsStore.append(f, new Rep(T0 + 2000, false, 3, "D", 900, true)));
    List<Rep> back = StatsStore.load(f);
    assertEquals(3, back.size());
    assertTrue(back.get(0).both);
    assertEquals(45, back.get(0).gapMs);
    assertEquals(-1, back.get(1).gapMs);
    assertEquals(StatsStore.BOTH, back.get(0).mode());
    assertEquals(StatsStore.FINGER, back.get(2).mode());
    assertEquals(2, StatsStore.forMode(back, StatsStore.BOTH).size());
    assertEquals(1, StatsStore.forHand(back, false).size());
    assertEquals(0, StatsStore.forHand(back, true).size());
  }

  @Test public void aBothHandsRepIsNotMistakenForAOneHandRepOnImport() {
    List<Rep> history = new ArrayList<>();
    history.add(new Rep(T0, true, 3, "C", 1400, true));
    List<Rep> incoming = new ArrayList<>();
    incoming.add(new Rep(T0, true, 3, "C", 1400, true, true, 30));
    assertEquals(1, StatsStore.merge(history, incoming));
  }

  @Test public void filesFromEarlierVersionsStillLoadAndAreFlaggedForUpgrade() throws Exception {
    File f = new File(tmp.getRoot(), "old.csv");
    String old = "time,epoch_ms,mode,hand,finger,note,reaction_ms,correct\n"
        + "2026-11-30 12:00:00," + T0 + ",letter,,0,C,900,1\n"
        + "2026-11-30 12:00:01," + (T0 + 1000) + ",finger,L,4,E,1300,1\n";
    java.nio.file.Files.write(f.toPath(), old.getBytes(StandardCharsets.UTF_8));
    assertTrue(StatsStore.needsUpgrade(f));
    List<Rep> back = StatsStore.load(f);
    assertEquals(2, back.size());
    assertFalse(back.get(1).both);
    assertFalse(back.get(1).rightHand);
    assertTrue(StatsStore.saveAll(f, back));
    assertFalse(StatsStore.needsUpgrade(f));
    assertEquals(2, StatsStore.load(f).size());
    assertFalse(StatsStore.needsUpgrade(new File(tmp.getRoot(), "missing.csv")));
  }

  @Test public void shareTextListsHandsTogetherSeparately() {
    List<Rep> history = sample();
    history.add(new Rep(T0 + 2 * DAY, true, 2, "G", 1600, true, true, 80));
    String text = StatsStore.shareText(history, 100);
    assertTrue(text.contains("Hands Together mode - by day"));
    assertTrue(text.contains(",both,B,2,G,1600,1,80"));
  }

  @Test public void runsKeepTheirTimeAndEvenness() throws Exception {
    File f = new File(tmp.getRoot(), "history.csv");
    assertTrue(StatsStore.append(f, new Rep(T0, StatsStore.RUNS, false, 1, "A", 800, true, -1, 2400, 88, true)));
    assertTrue(StatsStore.append(f, new Rep(T0 + 1000, StatsStore.RUNS, true, 1, "E", 900, false, -1, -1, -1, true)));
    List<Rep> back = StatsStore.load(f);
    assertEquals(2, back.size());
    Rep r = back.get(0);
    assertEquals(StatsStore.RUNS, r.mode());
    assertFalse(r.rightHand);
    assertEquals(2400, r.runMs);
    assertEquals(88, r.evenness);
    assertEquals(-1, r.gapMs);
    assertEquals(-1, back.get(1).runMs);
    assertEquals(2, StatsStore.forMode(back, StatsStore.RUNS).size());
    assertEquals("a run is not a Finger + key rep", 0, StatsStore.forMode(back, StatsStore.FINGER).size());
    String line = java.nio.file.Files.readAllLines(f.toPath()).get(1);
    assertTrue(line, line.endsWith(",run,L,1,A,800,1,,2400,88,,,,,,,,,,,,,,"));
  }

  @Test public void rowsKeepTheKeyPlayedAndWhichTryItWas() throws Exception {
    File f = new File(tmp.getRoot(), "history.csv");
    // A wrong key first, then the right one on the second try.
    assertTrue(StatsStore.append(f, new Rep(T0, StatsStore.FINGER, true, 2, "C", 700, false, -1, -1, -1, true, "D", 1)));
    assertTrue(StatsStore.append(f, new Rep(T0 + 500, StatsStore.FINGER, true, 2, "C", 1200, true, -1, -1, -1, true, "C", 2)));
    java.util.List<String> lines = java.nio.file.Files.readAllLines(f.toPath());
    assertTrue(lines.get(0), lines.get(0).contains(",evenness_pct,played,attempt,target_midi,"));
    assertTrue(lines.get(1), lines.get(1).endsWith(",finger,R,2,C,700,0,,,,D,1,,,,,,,,,,,,"));
    assertTrue(lines.get(2), lines.get(2).endsWith(",finger,R,2,C,1200,1,,,,C,2,,,,,,,,,,,,"));
    List<Rep> back = StatsStore.load(f);
    assertEquals("D", back.get(0).played);
    assertEquals(1, back.get(0).attempt);
    assertEquals("C", back.get(1).played);
    assertEquals(2, back.get(1).attempt);
  }

  @Test public void rowsSavedBeforeThePlayedKeyWasKeptStillImport() throws Exception {
    String old = "time,epoch_ms,mode,hand,finger,note,reaction_ms,correct,hands_gap_ms,run_ms,evenness_pct\n"
        + "2026-12-05 09:14:05,1796462045000,finger,R,2,C,1310,0,,,\n"
        + "2026-12-06 09:25:40,1796549140000,run,L,1,A,980,1,,2310,91\n";
    List<Rep> reps = StatsStore.read(new java.io.ByteArrayInputStream(old.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    assertEquals(2, reps.size());
    for (Rep r : reps) {
      assertEquals("", r.played);
      assertEquals(0, r.attempt);
    }
    assertEquals(1310, reps.get(0).ms);
    assertEquals(91, reps.get(1).evenness);
  }

  @Test public void lettersRowsRecordTheHandOnlyWhenOneWasShown() throws Exception {
    File f = new File(tmp.getRoot(), "history.csv");
    // Saved by an earlier version: no hand. Saved now: the hand the prompt named.
    assertTrue(StatsStore.append(f, new Rep(T0, true, 0, "C", 900, true)));
    assertTrue(StatsStore.append(f, new Rep(T0 + 1000, StatsStore.LETTERS, false, 0, "D", 950, true, -1, -1, -1, true)));
    List<String> lines = java.nio.file.Files.readAllLines(f.toPath());
    assertTrue(lines.get(1), lines.get(1).contains(",letter,,0,C,900,1"));
    assertTrue(lines.get(2), lines.get(2).contains(",letter,L,0,D,950,1"));
    List<Rep> back = StatsStore.load(f);
    assertFalse(back.get(0).handKnown);
    assertTrue(back.get(1).handKnown);
    assertFalse(back.get(1).rightHand);
    assertEquals(2, StatsStore.forMode(back, StatsStore.LETTERS).size());
    // Saving again must not invent a hand for the old row.
    assertTrue(StatsStore.saveAll(f, back));
    assertTrue(java.nio.file.Files.readAllLines(f.toPath()).get(1).contains(",letter,,0,C,900,1"));
  }

  @Test public void blackKeysRowsRoundTripThroughExportAndImportWithoutTouchingOtherModes() throws Exception {
    List<Rep> mixed = sample();
    for (int i = 0; i < StatsStore.BLACK_NOTES.length; i++) {
      boolean right = i % 2 == 0;
      mixed.add(new Rep(T0 + 2 * DAY + i * 1000L, StatsStore.BLACK, right, 0, StatsStore.BLACK_NOTES[i], 900 + i * 30, i != 3, -1, -1, -1, true));
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    StatsStore.write(out, mixed);
    String csv = out.toString("UTF-8");
    assertTrue(csv, csv.contains(",black,R,0,C#,900,1,,,"));
    assertTrue(csv, csv.contains(",black,L,0,Eb,990,0,,,"));
    assertTrue(csv, csv.contains(",black,L,0,Bb,1170,1,,,"));

    List<Rep> back = StatsStore.read(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
    assertEquals(mixed.size(), back.size());
    List<Rep> blacks = StatsStore.forMode(back, StatsStore.BLACK);
    assertEquals(10, blacks.size());
    assertEquals("C#", blacks.get(0).note);
    assertTrue(blacks.get(0).rightHand && blacks.get(0).handKnown && blacks.get(0).correct);
    assertEquals(0, blacks.get(0).finger);
    assertEquals("Eb", blacks.get(3).note);
    assertFalse(blacks.get(3).rightHand);
    assertFalse(blacks.get(3).correct);
    assertEquals("Bb", blacks.get(9).note);
    // Existing four modes are untouched by black-key rows.
    assertEquals(2, StatsStore.forMode(back, StatsStore.LETTERS).size());
    assertEquals(2, StatsStore.forMode(back, StatsStore.FINGER).size());
    assertEquals(0, StatsStore.forMode(back, StatsStore.BOTH).size());
    assertEquals(0, StatsStore.forMode(back, StatsStore.RUNS).size());
    assertEquals(1, StatsStore.forHand(back, true).size());
    assertEquals(2, StatsStore.lettersForHand(back, true).size());
    // Re-importing the exported file adds nothing.
    assertEquals(0, StatsStore.merge(mixed, back));

    // Unicode accidentals normalize cleanly, while invalid or mismatched rows are skipped.
    String extra = StatsStore.HEADER + "\n"
        + "2026-12-02 12:00:00," + (T0 + 3 * DAY) + ",black,R,0,F\u266F,850,1,,,\n"
        + "2026-12-02 12:00:01," + (T0 + 3 * DAY + 1000) + ",black,L,0,b\u266D,920,1,,,\n"
        + "2026-12-02 12:00:02," + (T0 + 3 * DAY + 2000) + ",black,R,0,E#,800,1,,,\n"
        + "2026-12-02 12:00:03," + (T0 + 3 * DAY + 3000) + ",black,R,0,C,800,1,,,\n"
        + "2026-12-02 12:00:04," + (T0 + 3 * DAY + 4000) + ",letter,R,0,F#,800,1,,,\n";
    List<Rep> parsed = StatsStore.read(new ByteArrayInputStream(extra.getBytes(StandardCharsets.UTF_8)));
    assertEquals(2, parsed.size());
    assertEquals("F#", parsed.get(0).note);
    assertEquals("Bb", parsed.get(1).note);
    assertEquals(StatsStore.BLACK, parsed.get(0).mode());

    String shared = StatsStore.shareText(back, 100);
    assertTrue(shared, shared.contains("Black Keys mode - by day"));
    assertTrue(shared, shared.contains(",black,R,0,C#,900,1"));
  }

  @Test public void saveAllOverwritesExistingFileWithoutLeavingATempFile() throws Exception {
    File f = new File(tmp.getRoot(), "history.csv");
    File temp = new File(f.getPath() + ".tmp");
    assertTrue(StatsStore.saveAll(f, sample()));
    assertEquals(4, StatsStore.load(f).size());
    assertFalse(temp.exists());

    List<Rep> replacement = new ArrayList<>();
    replacement.add(new Rep(T0 + 2 * DAY, true, 3, "G", 780, true));
    assertTrue(StatsStore.saveAll(f, replacement));
    List<Rep> back = StatsStore.load(f);
    assertEquals(1, back.size());
    assertEquals("G", back.get(0).note);
    assertEquals(780, back.get(0).ms);
    assertFalse(temp.exists());

    // Replacing a non-empty directory fails cleanly without leaving a temp file behind.
    File blocked = tmp.newFolder("blocked");
    assertTrue(new File(blocked, "keep.txt").createNewFile());
    assertFalse(StatsStore.saveAll(blocked, replacement));
    assertFalse(new File(blocked.getPath() + ".tmp").exists());
    assertTrue(new File(blocked, "keep.txt").exists());
  }

  @Test public void thirteenColumnFileFromCurrentVersionImportsUnchangedAndUpgradesCleanly() throws Exception {
    File f = new File(tmp.getRoot(), "current.csv");
    String prev = "time,epoch_ms,mode,hand,finger,note,reaction_ms,correct,hands_gap_ms,run_ms,evenness_pct,played,attempt\n"
        + "2026-12-05 09:14:02," + T0 + ",letter,R,0,F,840,1,,,,F,1\n"
        + "2026-12-05 09:14:05," + (T0 + 3000) + ",finger,R,2,C,1310,0,,,,D,1\n"
        + "2026-12-06 09:20:11," + (T0 + DAY) + ",both,B,3,G,1420,1,45,,,G,1\n"
        + "2026-12-06 09:25:40," + (T0 + DAY + 3000) + ",run,L,1,A,980,1,,2310,91,A,2\n"
        + "2026-12-06 09:30:12," + (T0 + DAY + 6000) + ",black,R,0,F#,1040,1,,,,F#,1\n"
        + "2026-12-06 09:32:00," + (T0 + DAY + 9000) + ",hold,L,4,E,1120,1,,,,E,1\n"
        + "2026-12-06 09:35:00," + (T0 + DAY + 12000) + ",staff,R,0,G,1500,1,,,,G,1\n";
    java.nio.file.Files.write(f.toPath(), prev.getBytes(StandardCharsets.UTF_8));
    assertTrue(StatsStore.needsUpgrade(f));

    List<Rep> back = StatsStore.load(f);
    assertEquals(7, back.size());
    for (Rep r : back) {
      assertEquals(-1, r.targetMidi);
      assertEquals(-1, r.playedMidi);
      assertEquals(0, r.velocity);
      assertEquals("", r.clef);
      assertEquals(0, r.bpm);
      assertEquals(Rep.NO_TIMING, r.beatOffsetMs);
      assertTrue(Float.isNaN(r.expectedBeats));
      assertTrue(Float.isNaN(r.heldBeats));
      assertEquals(Rep.NO_TIMING, r.legatoGapMs);
    }
    assertEquals(StatsStore.STAFF, back.get(6).mode());
    assertEquals("G", back.get(6).note);
    assertEquals(1500, back.get(6).ms);

    assertTrue(StatsStore.saveAll(f, back));
    assertFalse(StatsStore.needsUpgrade(f));
    List<Rep> upgraded = StatsStore.load(f);
    assertEquals(7, upgraded.size());
    // Re-importing the old file into the upgraded history adds no duplicates.
    List<Rep> fromOld = StatsStore.read(new ByteArrayInputStream(prev.getBytes(StandardCharsets.UTF_8)));
    assertEquals(0, StatsStore.merge(upgraded, fromOld));
    assertEquals(7, upgraded.size());
  }

  @Test public void newColumnsRoundTripLosslesslyAndImportIntoSelfWithoutLoss() throws Exception {
    List<Rep> rows = new ArrayList<>();
    // Treble staff octave miss with negative beat offset (early) and overlap (negative legato gap).
    rows.add(new Rep(T0, StatsStore.STAFF, true, 0, "E", 1150, false, -1, -1, -1, true, "E", 1,
        76, 64, 82, "treble", 72, -35, 1.5f, 1.85f, -1));
    // Bass clef with zero beat offset, zero held beats, zero legato gap, MIDI 0 and velocity 1.
    rows.add(new Rep(T0 + 2000, StatsStore.STAFF, false, 3, "C", 980, true, -1, -1, -1, true, "C", 1,
        48, 48, 1, "BASS", 84, 0, 2f, 0f, 0));
    // Grand clef with late beat offset (+48 ms), positive legato gap (+24 ms), MIDI 127 and velocity 127.
    rows.add(new Rep(T0 + 4000, StatsStore.FINGER, true, 5, "G", 760, true, -1, -1, -1, true, "G", 1,
        0, 127, 127, "grand", 60, 48, 0.5f, 2f, 24));
    // Regular drill with only played_midi and velocity set; all other new columns empty.
    rows.add(new Rep(T0 + 6000, StatsStore.LETTERS, true, 0, "F", 840, true, -1, -1, -1, true, "F", 1,
        -1, 65, 91, "", 0, Rep.NO_TIMING, Float.NaN, Float.NaN, Rep.NO_TIMING));

    java.util.Locale prevLocale = java.util.Locale.getDefault();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try {
      // Comma-decimal locales must still emit dot decimals so CSV column count never shifts.
      java.util.Locale.setDefault(java.util.Locale.FRANCE);
      StatsStore.write(out, rows);
    } finally {
      java.util.Locale.setDefault(prevLocale);
    }

    String csv = out.toString("UTF-8");
    String[] lines = csv.split("\n");
    assertEquals(StatsStore.HEADER, lines[0]);
    assertEquals("22 columns, the metre of a rhythm row, the time after the voice and the slow place of a run", 25, lines[0].split(",", -1).length);
    for (int i = 1; i < lines.length; i++) {
      assertEquals("row " + i + " should have 25 columns: " + lines[i], 25, lines[i].split(",", -1).length);
    }
    assertTrue(lines[1], lines[1].endsWith(",staff,R,0,E,1150,0,,,,E,1,76,64,82,treble,72,-35,1.5,1.85,-1,,,"));
    assertTrue(lines[2], lines[2].endsWith(",staff,L,3,C,980,1,,,,C,1,48,48,1,bass,84,0,2,0,0,,,"));
    assertTrue(lines[3], lines[3].endsWith(",finger,R,5,G,760,1,,,,G,1,0,127,127,grand,60,48,0.5,2,24,,,"));
    assertTrue(lines[4], lines[4].endsWith(",letter,R,0,F,840,1,,,,F,1,,65,91,,,,,,,,,"));

    List<Rep> back = StatsStore.read(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
    assertEquals(4, back.size());

    Rep r0 = back.get(0);
    assertEquals(76, r0.targetMidi);
    assertEquals(64, r0.playedMidi);
    assertEquals(82, r0.velocity);
    assertEquals("treble", r0.clef);
    assertEquals(72, r0.bpm);
    assertEquals(-35, r0.beatOffsetMs);
    assertEquals(1.5f, r0.expectedBeats, 0.001f);
    assertEquals(1.85f, r0.heldBeats, 0.001f);
    assertEquals(-1, r0.legatoGapMs);

    Rep r1 = back.get(1);
    assertEquals(48, r1.targetMidi);
    assertEquals(48, r1.playedMidi);
    assertEquals(1, r1.velocity);
    assertEquals("bass", r1.clef);
    assertEquals(84, r1.bpm);
    assertEquals(0, r1.beatOffsetMs);
    assertEquals(2f, r1.expectedBeats, 0.001f);
    assertEquals(0f, r1.heldBeats, 0.001f);
    assertEquals(0, r1.legatoGapMs);

    Rep r2 = back.get(2);
    assertEquals(0, r2.targetMidi);
    assertEquals(127, r2.playedMidi);
    assertEquals(127, r2.velocity);
    assertEquals("grand", r2.clef);
    assertEquals(60, r2.bpm);
    assertEquals(48, r2.beatOffsetMs);
    assertEquals(0.5f, r2.expectedBeats, 0.001f);
    assertEquals(2f, r2.heldBeats, 0.001f);
    assertEquals(24, r2.legatoGapMs);

    Rep r3 = back.get(3);
    assertEquals(-1, r3.targetMidi);
    assertEquals(65, r3.playedMidi);
    assertEquals(91, r3.velocity);
    assertEquals("", r3.clef);
    assertEquals(0, r3.bpm);
    assertEquals(Rep.NO_TIMING, r3.beatOffsetMs);
    assertTrue(Float.isNaN(r3.expectedBeats));
    assertTrue(Float.isNaN(r3.heldBeats));
    assertEquals(Rep.NO_TIMING, r3.legatoGapMs);

    // Importing the new file into itself adds nothing and writing again yields the exact same CSV.
    assertEquals(0, StatsStore.merge(rows, back));
    ByteArrayOutputStream again = new ByteArrayOutputStream();
    StatsStore.write(again, back);
    assertEquals(csv, again.toString("UTF-8"));
  }

  @Test public void outOfRangeOrMalformedNewColumnsDefaultToEmptyWithoutDroppingTheRow() throws Exception {
    String csv = StatsStore.HEADER + "\n"
        + "2026-12-14 10:00:00," + T0 + ",finger,R,2,C,900,1,,,,C,1,128,-5,0,alto,999,bad,-1,-0.5,nope\n";
    List<Rep> parsed = StatsStore.read(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
    assertEquals(1, parsed.size());
    Rep r = parsed.get(0);
    assertEquals("C", r.note);
    assertEquals(900, r.ms);
    assertEquals(-1, r.targetMidi);
    assertEquals(-1, r.playedMidi);
    assertEquals(0, r.velocity);
    assertEquals("", r.clef);
    assertEquals(0, r.bpm);
    assertEquals(Rep.NO_TIMING, r.beatOffsetMs);
    assertTrue(Float.isNaN(r.expectedBeats));
    assertTrue(Float.isNaN(r.heldBeats));
    assertEquals(Rep.NO_TIMING, r.legatoGapMs);
  }

  @Test public void theTimeAfterTheVoiceIsSavedAndReadBackAndOlderRowsHaveNone() throws Exception {
    TrainerAudioStore.Rep heard = new TrainerAudioStore.Rep(1_700_000_000_000L, StatsStore.BOTH, true, 2, "D", 2900, true, 30, -1, -1, true, "D", 1);
    heard.afterVoiceMs = 1100;
    TrainerAudioStore.Rep early = new TrainerAudioStore.Rep(1_700_000_003_000L, StatsStore.BOTH, true, 3, "E", 1500, true, 30, -1, -1, true, "E", 1);
    early.afterVoiceMs = 0;
    TrainerAudioStore.Rep silent = new TrainerAudioStore.Rep(1_700_000_006_000L, StatsStore.BOTH, true, 4, "F", 2000, true, 30, -1, -1, true, "F", 1);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    StatsStore.write(out, java.util.Arrays.asList(heard, early, silent));
    String[] lines = out.toString("UTF-8").split("\n");
    assertTrue(lines[0].endsWith(",metre,after_voice_ms,slow_gap"));
    assertTrue(lines[1], lines[1].endsWith(",1100,"));
    assertTrue(lines[2], lines[2].endsWith(",0,"));
    assertTrue("not measured: left empty", lines[3].endsWith(",,"));
    java.util.List<TrainerAudioStore.Rep> back = StatsStore.read(new java.io.ByteArrayInputStream(out.toByteArray()));
    assertEquals(1100, back.get(0).afterVoiceMs);
    assertEquals(1100, back.get(0).pathMs());
    assertEquals(2900, back.get(0).ms);
    assertEquals(0, back.get(1).pathMs());
    assertEquals(-1, back.get(2).afterVoiceMs);
    assertEquals("no voice: the whole time", 2000, back.get(2).pathMs());
    // A row from before the column was there, or the one after it.
    String old = lines[3].substring(0, lines[3].length() - 2);
    assertEquals(2000, StatsStore.parseLine(old).pathMs());
  }
}
