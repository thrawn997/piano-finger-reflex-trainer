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
import java.util.Date;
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
  private static final int MAX_LINE_LENGTH = 400;

  private static volatile DiagLog shared;

  private final ArrayDeque<String> lines = new ArrayDeque<>();
  private final File file;
  private final int max;
  private final ExecutorService io;
  private final SimpleDateFormat stamp = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
  /** Lines added to the file since it was last written out whole; it is trimmed when this passes {@link #max}. */
  private int appended;

  /** Reads back whatever an earlier run left in {@code file}. With no file the record lives in memory only. */
  DiagLog(File file, int max) {
    this.file = file;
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

  /** Everything recorded, oldest first, one entry to a line. */
  synchronized String text() {
    StringBuilder sb = new StringBuilder();
    for (String l : lines) sb.append(l).append('\n');
    return sb.toString();
  }

  synchronized int size() { return lines.size(); }

  void clear() {
    synchronized (this) { lines.clear(); }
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
