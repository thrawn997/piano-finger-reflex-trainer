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
    assertEquals(2, StatsStore.forMode(history, true).size());
    assertEquals(2, StatsStore.forMode(history, false).size());
    List<StatsStore.Day> days = StatsStore.days(history);
    assertEquals(2, days.size());
    assertEquals(2, days.get(0).reps);
    assertEquals(50, days.get(0).accuracy());
    assertEquals(900, days.get(0).avgMs());
    assertEquals(1400, days.get(1).avgMs());
  }
}
