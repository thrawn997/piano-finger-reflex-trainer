package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class DiagLogTest {
  @Rule public TemporaryFolder folder = new TemporaryFolder();

  private static List<String> fileLines(File f) throws Exception {
    return Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
  }

  @Test public void keepsLinesInOrderWithTheirTag() {
    DiagLog log = new DiagLog(null, 10);
    log.add("ble", "first");
    log.add("app", "second");
    String[] lines = log.text().split("\n");
    assertEquals(2, lines.length);
    assertTrue(lines[0].endsWith("  ble    first"));
    assertTrue(lines[1].endsWith("  app    second"));
    // Month-day, then the time to the millisecond.
    assertTrue(lines[0].matches("\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d\\d\\d  .*"));
  }

  @Test public void dropsTheOldestLinesPastTheLimit() {
    DiagLog log = new DiagLog(null, 3);
    for (int i = 1; i <= 5; i++) log.add("app", "line " + i);
    assertEquals(3, log.size());
    String text = log.text();
    assertFalse(text.contains("line 2"));
    assertTrue(text.contains("line 3"));
    assertTrue(text.contains("line 5"));
  }

  @Test public void aLineStaysOneLine() {
    DiagLog log = new DiagLog(null, 3);
    log.add("app", "one\ntwo\r\nthree");
    assertEquals(1, log.text().split("\n").length);
    StringBuilder longLine = new StringBuilder();
    for (int i = 0; i < 1000; i++) longLine.append('x');
    log.add("app", longLine.toString());
    assertTrue(log.text().split("\n")[1].length() < 500);
  }

  @Test public void survivesBeingClosedAndOpenedAgain() throws Exception {
    File f = folder.newFile("diagnostics.txt");
    DiagLog log = new DiagLog(f, 10);
    log.add("app", "before");
    log.flush();
    DiagLog again = new DiagLog(f, 10);
    again.add("app", "after");
    again.flush();
    assertEquals(2, again.size());
    assertTrue(again.text().indexOf("before") < again.text().indexOf("after"));
    assertEquals(2, fileLines(f).size());
  }

  @Test public void theFileDoesNotGrowWithoutLimit() throws Exception {
    File f = folder.newFile("diagnostics.txt");
    DiagLog log = new DiagLog(f, 5);
    for (int i = 1; i <= 40; i++) log.add("app", "line " + i);
    log.flush();
    List<String> saved = fileLines(f);
    // Trimmed back to the limit whenever a limit's worth has been added to it.
    assertTrue("file holds " + saved.size(), saved.size() <= 10);
    assertTrue(saved.get(saved.size() - 1).endsWith("line 40"));
    assertEquals(5, new DiagLog(f, 5).size());
  }

  @Test public void linesAboutKeysOnlyPushOutEachOther() throws Exception {
    File f = folder.newFile("diagnostics.txt");
    DiagLog log = new DiagLog(f, 4, 3);
    log.add("studio", "opened \u00b7 with a dot of its own");
    for (int i = 1; i <= 50; i++) log.addKey("hands", "press " + i);
    log.add("app", "round ended");
    log.flush();
    for (DiagLog read : new DiagLog[] {log, new DiagLog(f, 4, 3)}) {
      assertEquals(5, read.size());
      String[] lines = read.text().split("\n");
      assertTrue(lines[0].endsWith("opened \u00b7 with a dot of its own"));
      assertTrue(lines[1].endsWith("press 48"));
      assertTrue(lines[3].endsWith("press 50"));
      assertTrue(lines[4].endsWith("  app    round ended"));
    }
    // The other way about: the session's lines have a limit of their own, and leave the keys alone.
    for (int i = 1; i <= 50; i++) log.add("app", "line " + i);
    assertEquals(7, log.size());
    assertTrue(log.text().contains("press 48"));
    assertFalse(log.text().contains("line 46"));
    assertTrue(log.text().contains("line 47"));
    log.clear();
    for (int i = 1; i <= 5; i++) log.addKey("midi", "note " + i);
    assertEquals(3, log.size());
  }

  @Test public void aCrashIsInTheFileBeforeTheCallReturns() throws Exception {
    File f = folder.newFile("diagnostics.txt");
    DiagLog log = new DiagLog(f, 100);
    log.add("app", "about to fail");
    log.crash("main", new IllegalStateException("the reason"));
    String saved = String.join("\n", fileLines(f));
    assertTrue(saved.contains("about to fail"));
    assertTrue(saved.contains("The app crashed on thread main"));
    assertTrue(saved.contains("IllegalStateException: the reason"));
    assertTrue(saved.contains("DiagLogTest"));
  }

  @Test public void clearingEmptiesTheFileToo() throws Exception {
    File f = folder.newFile("diagnostics.txt");
    DiagLog log = new DiagLog(f, 10);
    log.add("app", "gone soon");
    log.clear();
    log.flush();
    assertEquals(0, log.size());
    assertEquals(0, fileLines(f).size());
  }

  @Test public void loggingBeforeTheRecordExistsIsHarmless() {
    DiagLog.use(null);
    DiagLog.log("app", "nobody is listening");
    DiagLog log = new DiagLog(null, 5);
    DiagLog.use(log);
    DiagLog.log("app", "heard");
    assertEquals(1, log.size());
    DiagLog.use(null);
  }

  @Test public void uncleanExitCapturesLastTwentyLinesOnceAndPlacesThemAtTopOfReport() throws Exception {
    File f = folder.newFile("diagnostics.txt");
    DiagLog firstSession = new DiagLog(f, 100);
    for (int i = 1; i <= 30; i++) firstSession.add("studio", "step " + i);
    firstSession.flush();

    // Next launch after a native renderer abort (reason 5 = REASON_CRASH_NATIVE).
    DiagLog secondSession = new DiagLog(f, 100);
    assertTrue(secondSession.recordLastExit(
        1_700_000_000_000L, 5, " (a crash in native code)", 6, 100, "SIGABRT in scenecore"));
    secondSession.add("app", "==== app started ====");
    secondSession.flush();

    String unclean = secondSession.uncleanExitReport();
    assertTrue(unclean != null && unclean.contains("---- last session ended without a clean exit ----"));
    assertTrue(unclean.contains("reason 5 (a crash in native code), status 6, importance 100, SIGABRT in scenecore"));
    assertTrue(unclean.contains("Last 20 log lines before it:"));
    assertFalse("must keep only the last 20 lines", unclean.contains("step 10\n"));
    assertTrue("must include line 11", unclean.contains("step 11\n"));
    assertTrue("must include line 30", unclean.contains("step 30\n"));
    assertFalse("must not include new-session lines in the prior tail", unclean.contains("==== app started ===="));

    // DiagnosticReport puts the unclean-exit block right at the top, before the chronological log.
    String header = "Piano Finger Reflex Trainer diagnostic log\nApp test\n---- oldest first, newest last ----\n";
    DiagnosticReport report = new DiagnosticReport(header, secondSession, java.util.Collections.emptyList(), () -> new byte[0]);
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    report.writeTo(() -> out);
    String rendered = out.toString("UTF-8");
    int uncleanAt = rendered.indexOf("---- last session ended without a clean exit ----");
    int fullLogAt = rendered.indexOf("---- oldest first, newest last ----");
    assertTrue("unclean block present", uncleanAt > 0);
    assertTrue("unclean block placed before full chronological log", uncleanAt < fullLogAt);

    // A later launch seeing the same exit timestamp must not report it a second time.
    DiagLog thirdSession = new DiagLog(f, 100);
    assertFalse(thirdSession.recordLastExit(
        1_700_000_000_000L, 5, " (a crash in native code)", 6, 100, "SIGABRT in scenecore"));
    assertEquals(null, thirdSession.uncleanExitReport());

    // A brand-new unclean exit with a newer timestamp IS reported once.
    DiagLog fourthSession = new DiagLog(f, 100);
    assertTrue(fourthSession.recordLastExit(
        1_700_000_060_000L, 2, " (a signal)", 11, 100, "SIGSEGV"));
    assertTrue(fourthSession.uncleanExitReport().contains("reason 2 (a signal)"));
  }

  @Test public void cleanExitsDoNotTriggerUncleanExitReport() throws Exception {
    File f = folder.newFile("diagnostics.txt");
    DiagLog firstSession = new DiagLog(f, 100);
    firstSession.add("app", "app in view");
    firstSession.add("app", "app out of view");
    firstSession.flush();

    for (int cleanReason : new int[] {1, 8, 10, 11, 13, 14, 15, 16}) {
      assertFalse("reason " + cleanReason + " should be clean", DiagLog.isUncleanExit(cleanReason));
    }
    DiagLog next = new DiagLog(f, 100);
    assertFalse(next.recordLastExit(1_700_000_010_000L, 10, " (closed by the user)", 0, 400, "remove task"));
    assertEquals(null, next.uncleanExitReport());
    assertTrue(next.text().contains("the app last ended"));

    DiagnosticReport report = new DiagnosticReport("Header\n---- oldest first, newest last ----\n",
        next, java.util.Collections.emptyList(), () -> new byte[0]);
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    report.writeTo(() -> out);
    assertFalse(out.toString("UTF-8").contains("without a clean exit"));
  }

  @Test public void missingCleanExitFallbackReportsOnceWhenPlatformHasNoExitHistory() throws Exception {
    File f = folder.newFile("diagnostics.txt");
    DiagLog crashed = new DiagLog(f, 100);
    crashed.add("app", "==== app started ====");
    crashed.add("app", "app in view");
    crashed.add("studio", "loading strike_ok");
    crashed.flush();

    DiagLog next = new DiagLog(f, 100);
    assertTrue(next.recordMissingCleanExit());
    assertTrue(next.uncleanExitReport().contains("loading strike_ok"));
    next.flush();

    // Subsequent launch without another unclosed session must not repeat the notice.
    DiagLog third = new DiagLog(f, 100);
    assertFalse(third.recordMissingCleanExit());
    assertEquals(null, third.uncleanExitReport());

    // A session that logged "app out of view" is clean.
    third.add("app", "app in view");
    third.add("app", "app out of view");
    third.flush();
    DiagLog fourth = new DiagLog(f, 100);
    assertFalse(fourth.recordMissingCleanExit());
    assertEquals(null, fourth.uncleanExitReport());
  }

  @Test public void roomMemorySummaryLineAppearsBeforeChronologicalLogAndAboveUncleanExit() throws Exception {
    File f = folder.newFile("diagnostics.txt");
    DiagLog log = new DiagLog(f, 100);
    log.add("keys", "step 1");
    log.flush();
    log.recordLastExit(1_700_000_000_000L, 5, " (a crash in native code)", 6, 100, "SIGABRT");
    log.add("app", "launched");

    String header = "Piano Finger Reflex Trainer diagnostic log\nApp test\n---- oldest first, newest last ----\n";
    String summary = "Room memory (last 2 sessions, 1 recalled): 12-10 not recalled (not found); 12-11 recalled, moved 15 mm by hand";
    DiagnosticReport.setRoomMemorySummary(summary);
    try {
      // Uses static summary via the 4-argument constructor, placing it before both unclean-exit block and log.
      java.io.ByteArrayOutputStream bothOut = new java.io.ByteArrayOutputStream();
      new DiagnosticReport(header, log, java.util.Collections.emptyList(), () -> new byte[0]).writeTo(() -> bothOut);
      String withBoth = bothOut.toString("UTF-8");
      int roomAt = withBoth.indexOf(summary);
      int uncleanAt = withBoth.indexOf("---- last session ended without a clean exit ----");
      int markerAt = withBoth.indexOf("---- oldest first, newest last ----");
      assertTrue("room memory summary missing:\n" + withBoth, roomAt > 0);
      assertTrue("room memory precedes unclean exit and log marker", roomAt < uncleanAt && uncleanAt < markerAt);
      assertTrue(withBoth.contains(summary + "\n---- last session ended without a clean exit ----\n"));

      // Omitted cleanly when null or empty.
      DiagnosticReport.setRoomMemorySummary(null);
      java.io.ByteArrayOutputStream cleanOut = new java.io.ByteArrayOutputStream();
      new DiagnosticReport(header, new DiagLog(null, 10), java.util.Collections.emptyList(), () -> new byte[0], "").writeTo(() -> cleanOut);
      String clean = cleanOut.toString("UTF-8");
      assertFalse(clean.contains("Room memory"));
      assertTrue(clean.startsWith(header + "\n---- history.csv ----\n"));
    } finally {
      DiagnosticReport.setRoomMemorySummary(null);
    }
  }
}
