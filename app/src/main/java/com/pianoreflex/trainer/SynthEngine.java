package com.pianoreflex.trainer;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps one low-latency stereo audio stream open while the app is on screen and plays {@link Synth}
 * through it. Opening a stream per key press (what the app used to do) costs tens of milliseconds
 * before any sound comes out; with the stream already running a note starts on the next few
 * milliseconds of audio.
 */
final class SynthEngine implements PromptVoice.Mouth {
  enum Action { NOTE_ON, NOTE_OFF, SUSTAIN, SAY, HUSH, REST }

  private static final class Request {
    final Action action;
    final int midi;
    final Synth.Kind kind;
    final int velocity;
    /** How long the note is held, as {@link Synth#noteOn(int, Synth.Kind, int, int)} has it. */
    final int ms;
    final boolean sustainDown;
    final Synth.Line line;
    final boolean follows;
    final long at = System.nanoTime();

    Request(int midi, Synth.Kind kind, int velocity, int ms) {
      this.action = Action.NOTE_ON;
      this.midi = midi;
      this.kind = kind;
      this.velocity = velocity;
      this.ms = ms;
      this.sustainDown = false;
      this.line = null;
      this.follows = false;
    }

    Request(Action action, int midi, boolean sustainDown) {
      this.action = action;
      this.midi = midi;
      this.kind = null;
      this.velocity = 0;
      this.ms = 0;
      this.sustainDown = sustainDown;
      this.line = null;
      this.follows = false;
    }

    /** Something to be said, or null to be quiet. */
    Request(Synth.Line line, boolean follows) {
      this.action = line == null ? Action.HUSH : Action.SAY;
      this.midi = -1;
      this.kind = null;
      this.velocity = 0;
      this.ms = 0;
      this.sustainDown = false;
      this.line = line;
      this.follows = follows;
    }
  }

  private final ConcurrentLinkedQueue<Request> queue = new ConcurrentLinkedQueue<>();
  private AtomicBoolean alive;
  /** The stream ended without having been asked to. */
  private volatile boolean broken;
  /** Who plays along, or null. */
  private volatile Band band;

  /** Safe to call repeatedly; does nothing if already running. */
  void start(Context context) {
    if (alive != null && !broken) return;
    broken = false;
    final AtomicBoolean mine = alive = new AtomicBoolean(true);
    final AudioManager am = (AudioManager) context.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
    // The device's own rate and block size are what let Android route us down its fast audio path.
    final int rate = clamp(property(am, AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE, 48000), 22050, 96000);
    final int burst = clamp(property(am, AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER, 256), 64, 2048);
    queue.clear();
    Sounds.read(context);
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
    enqueue(midi, kind, Synth.DEFAULT_VELOCITY, Synth.ALONE);
  }

  private void enqueue(int midi, Synth.Kind kind, int velocity, int ms) {
    queue.add(new Request(midi, kind, clamp(velocity, 1, 127), ms));
  }

  /** Plays a fire-and-forget piano note at the default reference velocity. */
  void note(int midi) { enqueue(midi, Synth.Kind.PIANO); }

  /** Plays a piano note as hard as MIDI's {@code velocity} says and lets it go after {@code ms}. */
  void note(int midi, int velocity, int ms) { enqueue(midi, Synth.Kind.PIANO, velocity, ms); }

  /** Plays a velocity-sensitive piano note (MIDI velocity 1..127) that rings until {@link #noteOff}. */
  void noteOn(int midi, int velocity) { enqueue(midi, Synth.Kind.PIANO, velocity, Synth.HELD); }

  /** Smoothly damps an active piano note, or holds it if the sustain pedal is down. */
  void noteOff(int midi) { queue.add(new Request(Action.NOTE_OFF, midi, false)); }

  /** Updates the piano damper/sustain pedal state (MIDI CC 64). */
  void sustain(boolean down) { queue.add(new Request(Action.SUSTAIN, -1, down)); }

  /** {@code line} is told when it is heard, on the audio thread and on the clock of {@link SystemClock#elapsedRealtime}. */
  @Override public void say(Synth.Line line, boolean follows) { queue.add(new Request(line, follows)); }

  @Override public void hush() { queue.add(new Request(null, false)); }

  @Override public boolean canSpeak() { return alive != null && !broken; }

  /**
   * From now on {@code band} plays along, or nobody where that is null, and what is left of the notes of the one before dies away.
   * Returns whether there is a stream for it to be heard from.
   */
  boolean band(Band band) {
    if (band != this.band) {
      this.band = band;
      queue.add(new Request(Action.REST, -1, false));
    }
    return canSpeak();
  }

  void miss(int midi) { enqueue(midi, Synth.Kind.MISS); }

  void woodblock(int midi) { enqueue(midi, Synth.Kind.WOODBLOCK); }

  void chime(int midi) { enqueue(midi, Synth.Kind.CHIME); }

  void uiTick(int midi) { enqueue(midi, Synth.Kind.UI_TICK); }

  void handNudge(int midi) { enqueue(midi, Synth.Kind.HAND_NUDGE); }

  private void run(AtomicBoolean mine, int rate, int burst) {
    AudioTrack track = null;
    AudioTiming timing = new AudioTiming(rate);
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

      Synth synth = new Synth(rate, Sounds.shared());
      AudioTimestamp stamp = new AudioTimestamp();
      long written = 0, nextStamp = 0;
      boolean stamped = false;
      Clock clock = new Clock(rate, stamp);
      synth.heard = clock;
      timing.bufferFrames = track.getBufferSizeInFrames();
      float[] mix = new float[burst * 2];
      short[] pcm = new short[burst * 2];
      int underruns = track.getUnderrunCount(), blocks = 0;
      boolean closing = false;
      while (true) {
        if (!closing && !mine.get()) { closing = true; synth.allOff(); }
        if (closing && synth.silent()) break;
        Request request;
        while (!closing && (request = queue.poll()) != null) {
          if (request.action == Action.NOTE_ON) {
            timing.record(request.at, System.nanoTime(), written, stamped ? stamp.framePosition : -1, stamp.nanoTime);
            synth.noteOn(request.midi, request.kind, request.velocity, request.ms);
          } else if (request.action == Action.NOTE_OFF) {
            synth.noteOff(request.midi);
          } else if (request.action == Action.SUSTAIN) {
            synth.sustain(request.sustainDown);
          } else if (request.action == Action.SAY) {
            synth.say(request.line, request.follows);
          } else if (request.action == Action.HUSH) {
            synth.hush();
          } else if (request.action == Action.REST) {
            synth.rest();
          }
        }
        clock.written = written;
        clock.stamped = stamped;
        clock.ahead = timing.bufferFrames;
        Band playing = band;
        if (playing != null && !closing) playing.frames(synth, burst, rate, clock);
        synth.renderStereo(mix, burst);
        for (int i = 0; i < mix.length; i++) pcm[i] = (short) (mix[i] * 32767f);
        for (int offset = 0; offset < pcm.length;) {
          int sent = track.write(pcm, offset, pcm.length - offset);
          if (sent <= 0) return;
          offset += sent;
        }
        written += burst;
        // Sample the device clock occasionally, never once per key. Some routes offer no timestamp.
        if (written >= nextStamp) {
          try { stamped = track.getTimestamp(stamp); }
          catch (RuntimeException unavailable) { stamped = false; }
          nextStamp = written + (stamped ? rate : rate / 4);
        }
        // If the device ran dry (a crackle), queue one more block ahead from now on.
        if (++blocks % 64 == 0) {
          int u = track.getUnderrunCount();
          if (u > underruns && target < capacity) {
            target = Math.min(capacity, target + burst);
            track.setBufferSizeInFrames(target);
            timing.bufferFrames = track.getBufferSizeInFrames();
          }
          if (u > underruns) {
            stamped = false;
            nextStamp = written + burst;
          }
          underruns = u;
          timing.underruns = u;
        }
      }
      timing.underruns = track.getUnderrunCount();
      track.stop();
    } catch (Exception ignored) {
      // No sound is better than a crash: the trainer works fine silently.
    } finally {
      if (track != null) track.release();
      if (mine.get()) broken = true;
      new Handler(Looper.getMainLooper()).post(() -> DiagLog.log("audio", timing.summary()));
    }
  }

  /** Tells when the frames of the stream are heard, which is a little after they are made. */
  private static final class Clock implements Synth.Heard, Band.Clock {
    private final int rate;
    private final AudioTimestamp stamp;
    long written;
    boolean stamped;
    int ahead;

    Clock(int rate, AudioTimestamp stamp) {
      this.rate = rate;
      this.stamp = stamp;
    }

    /** By the device's own account of what it has played, and without one by how much is queued before it. */
    private long heardAt(long frame) {
      long now = System.nanoTime();
      long at = now + (ahead + frame - written) * 1_000_000_000L / rate;
      if (stamped && stamp.nanoTime > 0) {
        long told = stamp.nanoTime + (frame - stamp.framePosition) * 1_000_000_000L / rate;
        if (told > now - 50_000_000L && told < now + 1_000_000_000L) at = told;
      }
      return SystemClock.elapsedRealtime() + (at - now) / 1_000_000L;
    }

    @Override public long heardAt(int ahead) { return heardAt(written + ahead); }
    @Override public void began(Synth.Line line, long frame) { line.told.began(heardAt(frame)); }
    @Override public void ended(Synth.Line line, long frame, boolean whole) { line.told.ended(heardAt(frame), whole); }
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
