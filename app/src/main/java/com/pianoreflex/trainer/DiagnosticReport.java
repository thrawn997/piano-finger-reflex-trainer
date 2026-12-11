package com.pianoreflex.trainer;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Callable;

/** One text file for troubleshooting, followed by the app's two CSV datasets in their native formats. */
final class DiagnosticReport {
  static final String LOG_MARKER = "\n---- oldest first, newest last ----\n";

  private final String header;
  private final DiagLog events;
  private final List<Rep> history;
  private final Callable<byte[]> recording;

  DiagnosticReport(String header, DiagLog events, List<Rep> history, Callable<byte[]> recording) {
    this.header = header;
    this.events = events;
    this.history = history;
    this.recording = recording;
  }

  /** Inserts an unclean-exit summary and its preceding log tail right above the chronological log section. */
  static String withUncleanExit(String header, String uncleanExit) {
    if (uncleanExit == null || uncleanExit.isEmpty()) return header;
    int marker = header.indexOf(LOG_MARKER);
    if (marker >= 0) {
      return header.substring(0, marker + 1) + uncleanExit + header.substring(marker + 1);
    }
    String sep = header.isEmpty() || header.endsWith("\n") ? "" : "\n";
    return header + sep + uncleanExit;
  }

  /** Run on an export worker. Finish reading local inputs before opening the destination for replacement. */
  void writeTo(Callable<OutputStream> destination) throws Exception {
    byte[] hands = recording.call();
    String unclean = events == null ? null : events.uncleanExitReport();
    String lines = events == null ? "" : events.text();
    OutputStream target = destination.call();
    if (target == null) throw new IOException("document provider unavailable");
    try (OutputStream out = new BufferedOutputStream(target)) {
      text(out, withUncleanExit(header, unclean));
      text(out, lines);
      text(out, "\n---- history.csv ----\n");
      StatsStore.write(out, history);
      text(out, "---- end history.csv ----\n\n---- hands.csv ----\n");
      if (hands.length == 0) {
        text(out, HandTracker.Companion.header());
      } else {
        out.write(hands);
        if (hands[hands.length - 1] != '\n') out.write('\n');
      }
      text(out, "---- end hands.csv ----\n");
    }
  }

  private static void text(OutputStream out, String value) throws IOException {
    out.write(value.getBytes(StandardCharsets.UTF_8));
  }
}
