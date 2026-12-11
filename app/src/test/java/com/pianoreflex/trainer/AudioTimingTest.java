package com.pianoreflex.trainer;

import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class AudioTimingTest {
  @Test public void queueWaitIsMeasuredEvenWhenTheDeviceClockIsUnavailable() {
    AudioTiming t = new AudioTiming(48000);
    t.record(0, 2_000_000L, 0, -1, 0);
    t.record(0, 4_000_000L, 100, 101, 1);
    t.record(0, 8_000_000L, 200, 0, 1);
    assertTrue(t.summary(), t.summary().contains("Queue wait median 4 ms, p95 8 ms (3 samples)"));
    assertTrue(t.summary().contains("playback unavailable (0 samples)"));
  }

  @Test public void estimatesIncludeQueueWaitAndFramesAheadForIsolatedAndRapidNotes() {
    for (int intervalMs : new int[] {1000, 50}) {
      AudioTiming t = new AudioTiming(48000);
      for (int i = 1; i <= 100; i++) {
        long mixed = i * intervalMs * 1_000_000L;
        long requested = mixed - (i <= 90 ? 2 : 6) * 1_000_000L;
        long frame = i * intervalMs * 48L;
        t.record(requested, mixed, frame + 480, frame, mixed);
      }
      assertTrue(t.summary(), t.summary().contains("Queue wait median 2 ms, p95 6 ms (100 samples)"));
      assertTrue(t.summary().contains("playback median 12 ms, p95 16 ms (100 samples)"));
    }
  }
}
