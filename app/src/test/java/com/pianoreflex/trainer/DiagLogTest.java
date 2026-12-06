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
}
