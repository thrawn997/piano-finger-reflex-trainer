package com.pianoreflex.trainer;

/** Fixed storage on the mixer thread. Reporting happens after the stream has closed. */
final class AudioTiming {
  private static final class Delays {
    // Nearest millisecond. The final bucket includes all longer waits.
    private final int[] ms = new int[1001];
    private int count;

    void add(long nanos) {
      ms[(int) Math.min(1000, (nanos + 500_000L) / 1_000_000L)]++;
      count++;
    }

    String percentile(int percent) {
      long target = (count * (long) percent + 99) / 100;
      for (int i = 0; i < ms.length; i++) {
        target -= ms[i];
        if (target <= 0) return i == 1000 ? "1000+" : Integer.toString(i);
      }
      return "unavailable";
    }

    String summary() {
      if (count == 0) return "unavailable (0 samples)";
      return "median " + percentile(50) + " ms, p95 " + percentile(95) + " ms (" + count + " samples)";
    }
  }

  private final Delays queue = new Delays();
  private final Delays playback = new Delays();
  private final int rate;
  int bufferFrames, underruns;

  AudioTiming(int rate) { this.rate = rate; }

  /** Frame numbers count stereo pairs. All times use the monotonic clock, including AudioTimestamp. */
  void record(long requested, long mixed, long firstFrame, long timestampFrame, long timestampNanos) {
    if (mixed < requested) return;
    queue.add(mixed - requested);
    long frames = firstFrame - timestampFrame;
    if (timestampFrame < 0 || timestampNanos <= 0 || frames < 0 || frames > 2L * rate
        || mixed - timestampNanos > 2_000_000_000L) return;
    long presented = timestampNanos + frames * 1_000_000_000L / rate;
    if (presented >= mixed && presented - mixed < 1_000_000_000L) playback.add(presented - requested);
  }

  String summary() {
    return "Synth at " + rate + " Hz, buffer " + bufferFrames + " frames, " + underruns
        + " underruns. Queue wait " + queue.summary() + ". Estimated request to playback " + playback.summary();
  }
}
