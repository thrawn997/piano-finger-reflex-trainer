package com.pianoreflex.trainer;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Process;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps one low-latency stereo audio stream open while the app is on screen and plays {@link Synth}
 * through it. Opening a stream per key press (what the app used to do) costs tens of milliseconds
 * before any sound comes out; with the stream already running a note starts on the next few
 * milliseconds of audio.
 */
final class SynthEngine {
  /** Packed events waiting for the audio thread: (kind.ordinal() << 8) | (midi & 0xFF). */
  private final ConcurrentLinkedQueue<Integer> queue = new ConcurrentLinkedQueue<>();
  private AtomicBoolean alive;

  /** Safe to call repeatedly; does nothing if already running. */
  void start(Context context) {
    if (alive != null) return;
    final AtomicBoolean mine = alive = new AtomicBoolean(true);
    final AudioManager am = (AudioManager) context.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
    // The device's own rate and block size are what let Android route us down its fast audio path.
    final int rate = clamp(property(am, AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE, 48000), 22050, 96000);
    final int burst = clamp(property(am, AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER, 256), 64, 2048);
    queue.clear();
    Thread t = new Thread(() -> run(mine, rate, burst), "synth");
    t.setDaemon(true);
    t.start();
  }

  /** Lets the current notes fade for a few milliseconds, then closes the stream. */
  void stop() {
    if (alive == null) return;
    alive.set(false);
    alive = null;
  }

  private void enqueue(int midi, Synth.Kind kind) {
    queue.add((kind.ordinal() << 8) | (midi & 0xFF));
  }

  void note(int midi) { enqueue(midi, Synth.Kind.PIANO); }

  void miss(int midi) { enqueue(midi, Synth.Kind.MISS); }

  void woodblock(int midi) { enqueue(midi, Synth.Kind.WOODBLOCK); }

  void chime(int midi) { enqueue(midi, Synth.Kind.CHIME); }

  void uiTick(int midi) { enqueue(midi, Synth.Kind.UI_TICK); }

  void handNudge(int midi) { enqueue(midi, Synth.Kind.HAND_NUDGE); }

  private void run(AtomicBoolean mine, int rate, int burst) {
    AudioTrack track = null;
    try {
      Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
      int minBytes = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
      track = new AudioTrack.Builder()
          .setAudioAttributes(new AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_GAME)
              .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
          .setAudioFormat(new AudioFormat.Builder()
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setSampleRate(rate)
              .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
          .setBufferSizeInBytes(Math.max(minBytes, burst * 4 * 8))
          .setTransferMode(AudioTrack.MODE_STREAM)
          .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
          .build();
      // Queue as little audio ahead as the device copes with: every queued block is added delay.
      int capacity = track.getBufferCapacityInFrames();
      int target = Math.min(capacity, Math.max(burst * 3, rate / 100));
      track.setBufferSizeInFrames(target);
      track.play();

      Synth synth = new Synth(rate);
      Synth.Kind[] kinds = Synth.Kind.values();
      float[] mix = new float[burst * 2];
      short[] pcm = new short[burst * 2];
      int underruns = track.getUnderrunCount(), blocks = 0;
      boolean closing = false;
      while (true) {
        if (!closing && !mine.get()) { closing = true; synth.allOff(); }
        if (closing && synth.silent()) break;
        Integer packed;
        while (!closing && (packed = queue.poll()) != null) {
          int v = packed;
          int ordinal = v >>> 8;
          int midi = v & 0xFF;
          synth.noteOn(midi, ordinal < kinds.length ? kinds[ordinal] : Synth.Kind.PIANO);
        }
        synth.renderStereo(mix, burst);
        for (int i = 0; i < mix.length; i++) pcm[i] = (short) (mix[i] * 32767f);
        if (track.write(pcm, 0, pcm.length) <= 0) break;
        // If the device ran dry (a crackle), queue one more block ahead from now on.
        if (++blocks % 64 == 0) {
          int u = track.getUnderrunCount();
          if (u > underruns && target < capacity) {
            target = Math.min(capacity, target + burst);
            track.setBufferSizeInFrames(target);
          }
          underruns = u;
        }
      }
      track.stop();
    } catch (Exception ignored) {
      // No sound is better than a crash: the trainer works fine silently.
    } finally {
      if (track != null) track.release();
    }
  }

  private static int property(AudioManager am, String key, int fallback) {
    try {
      String v = am == null ? null : am.getProperty(key);
      return v == null ? fallback : Integer.parseInt(v.trim());
    } catch (RuntimeException e) {
      return fallback;
    }
  }

  private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}
