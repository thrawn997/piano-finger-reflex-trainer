package com.pianoreflex.trainer;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A running record of what the app did and what the device answered, kept so that a problem on a
 * device nobody else can reach can be read afterwards. The newest lines are kept, in memory and in a
 * small file, so the record survives the app being closed or crashing. It never holds a Bluetooth
 * address or anything about the player beyond their practice.
 */
final class DiagLog {
  static final int MAX_LINES = 1500;
  static final int UNCLEAN_EXIT_TAIL_LINES = 20;
  private static final int MAX_LINE_LENGTH = 400;

  private static volatile DiagLog shared;

  private final ArrayDeque<String> lines = new ArrayDeque<>();
  private final File file;
  private final File exitMarkFile;
  private final int max;
  private final ExecutorService io;
  private final SimpleDateFormat stamp = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
  /** Lines added to the file since it was last written out whole; it is trimmed when this passes {@link #max}. */
  private int appended;
  /** Report block for an unclean previous exit, populated once on the next launch and shown at the top of diagnostic exports. */
  private volatile String uncleanExit;
  /** Last unclean-exit marker recorded in this process, to avoid repeating a report if queried again. */
  private String reportedExitMarker;

  /** Reads back whatever an earlier run left in {@code file}. With no file the record lives in memory only. */
  DiagLog(File file, int max) {
    this.file = file;
    this.exitMarkFile = file == null ? null : new File(file.getParentFile(), file.getName() + ".last-exit");
    this.max = Math.max(1, max);
    this.io = file == null ? null : Executors.newSingleThreadExecutor(r -> {
      Thread t = new Thread(r, "diagnostics");
      t.setDaemon(true);
      return t;
    });
    if (file == null || !file.isFile()) return;
    try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
      String line;
      while ((line = in.readLine()) != null) {
        lines.addLast(line);
        if (lines.size() > this.max) lines.removeFirst();
      }
    } catch (Exception ignored) {
      // An unreadable record is simply started again.
    }
  }

  /** Makes this the record that {@link #log} writes to. */
  static void use(DiagLog log) { shared = log; }

  static DiagLog shared() { return shared; }

  /** Adds a line to the shared record. Safe from any thread, and harmless before the record exists. */
  static void log(String tag, String line) {
    DiagLog log = shared;
    if (log != null) log.add(tag, line);
  }

  /** Has every crash written into the record before the app closes, so the next start can show it. */
  static void catchCrashes() {
    Thread.UncaughtExceptionHandler next = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
      try {
        DiagLog log = shared;
        if (log != null) log.crash(thread.getName(), error);
      } catch (Throwable ignored) {
        // Nothing may get in the way of the crash being reported as usual.
      }
      if (next != null) next.uncaughtException(thread, error);
    });
  }

  void add(String tag, String line) {
    String text = line == null ? "" : line.replace('\r', ' ').replace('\n', ' ');
    if (text.length() > MAX_LINE_LENGTH) text = text.substring(0, MAX_LINE_LENGTH) + "…";
    final String entry;
    synchronized (this) {
      entry = stamp.format(new Date()) + "  " + pad(tag) + "  " + text;
      lines.addLast(entry);
      while (lines.size() > max) lines.removeFirst();
    }
    if (io != null) io.execute(() -> append(entry));
  }

  private static String pad(String tag) {
    StringBuilder sb = new StringBuilder(tag == null ? "" : tag);
    while (sb.length() < 5) sb.append(' ');
    return sb.toString();
  }

  /** Records a crash and writes the whole record out before returning, because the app is about to close. */
  void crash(String thread, Throwable error) {
    StringWriter trace = new StringWriter();
    error.printStackTrace(new PrintWriter(trace));
    String[] rows = trace.toString().split("\n");
    synchronized (this) {
      String at = stamp.format(new Date()) + "  " + pad("crash") + "  ";
      lines.addLast(at + "The app crashed on thread " + thread);
      // The top of the trace names the fault; the rest is the same framework code every time.
      for (int i = 0; i < Math.min(rows.length, 16); i++) lines.addLast(at + rows[i].replace('\r', ' ').replace('\t', ' ').trim());
      while (lines.size() > max) lines.removeFirst();
    }
    writeAll();
  }

  /** Returns true for Android ApplicationExitInfo reasons that indicate an abort, crash, signal, ANR, or kill. */
  static boolean isUncleanExit(int reason) {
    switch (reason) {
      case 2:  // REASON_SIGNALED (e.g. SIGABRT, SIGSEGV, SIGKILL)
      case 3:  // REASON_LOW_MEMORY
      case 4:  // REASON_CRASH
      case 5:  // REASON_CRASH_NATIVE (native renderer / library abort)
      case 6:  // REASON_ANR
      case 7:  // REASON_INITIALIZATION_FAILURE
      case 9:  // REASON_EXCESSIVE_RESOURCE_USAGE
      case 12: // REASON_DEPENDENCY_DIED
        return true;
      default:
        return false;
    }
  }

  /**
   * Records how the previous process ended. When the reason is unclean and has not been reported on
   * a prior launch, captures the last {@link #UNCLEAN_EXIT_TAIL_LINES} log lines before the exit so
   * {@link DiagnosticReport} can put them at the top of the report once.
   */
  boolean recordLastExit(long timestamp, int reason, String reasonDetail, int status, int importance, String description) {
    String when = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(timestamp));
    String cleanDesc = description == null ? "" : description.replace('\r', ' ').replace('\n', ' ').trim();
    String detail = "reason " + reason + (reasonDetail == null ? "" : reasonDetail)
        + ", status " + status + ", importance " + importance
        + (cleanDesc.isEmpty() ? "" : ", " + cleanDesc);
    String marker = "exit:" + timestamp + ":" + reason + ":" + status;
    if (isUncleanExit(reason) && !isExitReported(marker)) {
      List<String> before = lastLines(UNCLEAN_EXIT_TAIL_LINES);
      markExitReported(marker);
      uncleanExit = formatUncleanExit("Ended " + when + ": " + detail, before);
      add("app", "last session ended without a clean exit (" + when + "): " + detail);
      return true;
    }
    add("app", "the app last ended " + when + ": " + detail);
    return false;
  }

  /**
   * Fallback when the platform provides no process exit history: checks whether the previous log
   * went into view without ever logging a matching "app out of view", reporting that session once.
   */
  boolean recordMissingCleanExit() {
    List<String> snapshot;
    synchronized (this) { snapshot = new ArrayList<>(lines); }
    int lastInView = -1;
    int lastOutOfView = -1;
    for (int i = 0; i < snapshot.size(); i++) {
      String entry = snapshot.get(i);
      if (entry.endsWith("  app    app in view")) lastInView = i;
      else if (entry.endsWith("  app    app out of view")) lastOutOfView = i;
    }
    if (lastInView < 0 || lastOutOfView > lastInView) return false;
    String marker = "missing:" + snapshot.get(lastInView);
    if (isExitReported(marker)) return false;
    List<String> before = lastLines(UNCLEAN_EXIT_TAIL_LINES);
    markExitReported(marker);
    uncleanExit = formatUncleanExit("Previous session stopped while in view without a clean exit (no system exit reason available).", before);
    add("app", "last session ended without a clean exit (no system exit reason available)");
    return true;
  }

  /** Formatted block describing an unclean previous exit for this launch, or null if the last exit was clean. */
  String uncleanExitReport() { return uncleanExit; }

  private synchronized List<String> lastLines(int count) {
    int n = lines.size();
    int skip = Math.max(0, n - count);
    List<String> tail = new ArrayList<>(n - skip);
    int i = 0;
    for (String l : lines) {
      if (i++ >= skip) tail.add(l);
    }
    return tail;
  }

  private static String formatUncleanExit(String summary, List<String> before) {
    StringBuilder sb = new StringBuilder();
    sb.append("---- last session ended without a clean exit ----\n");
    sb.append(summary).append('\n');
    if (before.isEmpty()) {
      sb.append("No prior log lines were recorded.\n");
    } else {
      sb.append("Last ").append(before.size()).append(before.size() == 1 ? " log line before it:\n" : " log lines before it:\n");
      for (String l : before) sb.append(l).append('\n');
    }
    sb.append("---- end unclean exit ----\n");
    return sb.toString();
  }

  private synchronized boolean isExitReported(String marker) {
    if (marker.equals(reportedExitMarker)) return true;
    if (exitMarkFile == null || !exitMarkFile.isFile()) return false;
    try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(exitMarkFile), StandardCharsets.UTF_8))) {
      String saved = in.readLine();
      if (saved != null) reportedExitMarker = saved.trim();
      return marker.equals(reportedExitMarker);
    } catch (Exception ignored) {
      return false;
    }
  }

  private synchronized void markExitReported(String marker) {
    reportedExitMarker = marker;
    if (exitMarkFile == null) return;
    try (Writer out = new OutputStreamWriter(new FileOutputStream(exitMarkFile, false), StandardCharsets.UTF_8)) {
      out.write(marker);
      out.write('\n');
    } catch (Exception ignored) {
    }
  }

  /** Everything recorded, oldest first, one entry to a line. */
  synchronized String text() {
    StringBuilder sb = new StringBuilder();
    for (String l : lines) sb.append(l).append('\n');
    return sb.toString();
  }

  synchronized int size() { return lines.size(); }

  void clear() {
    synchronized (this) {
      lines.clear();
      uncleanExit = null;
    }
    if (io != null) io.execute(this::writeAll);
  }

  /** Waits until everything added so far is in the file. For tests, and before the file is handed to another app. */
  void flush() {
    if (io == null) return;
    try { io.submit(() -> {}).get(); } catch (Exception ignored) {}
  }

  private void append(String entry) {
    synchronized (file) {
      if (appended >= max) { writeAllLocked(); return; }
      try (Writer out = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
        out.write(entry);
        out.write('\n');
        appended++;
      } catch (Exception ignored) {
        // A full disk loses lines from the file; they are still in memory for copying.
      }
    }
  }

  private void writeAll() {
    if (file == null) return;
    synchronized (file) { writeAllLocked(); }
  }

  private void writeAllLocked() {
    String all = text();
    try (Writer out = new OutputStreamWriter(new FileOutputStream(file, false), StandardCharsets.UTF_8)) {
      out.write(all);
      appended = 0;
    } catch (Exception ignored) {
    }
  }
}
