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
    assertTrue(line, line.endsWith(",run,L,1,A,800,1,,2400,88,,"));
  }

  @Test public void rowsKeepTheKeyPlayedAndWhichTryItWas() throws Exception {
    File f = new File(tmp.getRoot(), "history.csv");
    // A wrong key first, then the right one on the second try.
    assertTrue(StatsStore.append(f, new Rep(T0, StatsStore.FINGER, true, 2, "C", 700, false, -1, -1, -1, true, "D", 1)));
    assertTrue(StatsStore.append(f, new Rep(T0 + 500, StatsStore.FINGER, true, 2, "C", 1200, true, -1, -1, -1, true, "C", 2)));
    java.util.List<String> lines = java.nio.file.Files.readAllLines(f.toPath());
    assertTrue(lines.get(0), lines.get(0).endsWith(",evenness_pct,played,attempt"));
    assertTrue(lines.get(1), lines.get(1).endsWith(",finger,R,2,C,700,0,,,,D,1"));
    assertTrue(lines.get(2), lines.get(2).endsWith(",finger,R,2,C,1200,1,,,,C,2"));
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
}
