package com.pianoreflex.trainer;

/**
 * A small piano-like synthesizer: each note is a handful of decaying sine partials that ring out
 * until they are inaudible, so nothing is ever cut off mid-sound. Pure Java (no Android classes)
 * so it can be unit tested; {@link SynthEngine} feeds its output to the speaker.
 *
 * Not thread safe: call everything from the one audio thread.
 */
final class Synth {
  static final int VOICES = 8;

  /** Relative strength of harmonics 1-8; the upper ones also fade faster, as on a real string. */
  private static final double[] HARMONIC = {1.0, 0.55, 0.30, 0.20, 0.12, 0.07, 0.045, 0.03};
  /** How many of the lowest harmonics get a slightly detuned twin, which adds a gentle shimmer. */
  private static final int TWINS = 3;
  private static final int MAX_OSC = HARMONIC.length + TWINS;
  /** Once its slowest partial has fallen this far (-70 dB) a voice takes its last few ms to fade to zero. */
  private static final double SILENT = 3e-4;

  private final int sampleRate;
  private final Voice[] voices = new Voice[VOICES];
  private long clock;

  Synth(int sampleRate) {
    this.sampleRate = sampleRate;
    for (int i = 0; i < VOICES; i++) voices[i] = new Voice();
  }

  /**
   * Starts a note.
   * @param midi pitch as a MIDI note number (60 = middle C)
   * @param miss true for the soft low thud that marks a wrong key
   */
  void noteOn(int midi, boolean miss) {
    Voice free = null, oldest = null;
    for (Voice v : voices) {
      if (!v.active) { if (free == null) free = v; continue; }
      // The same key struck again: fade the old strike quickly rather than stacking the two.
      if (v.midi == midi && v.miss == miss) v.release();
      if (oldest == null || v.started < oldest.started) oldest = v;
    }
    if (free != null) free.start(midi, miss, clock);
    else oldest.restartAfterFade(midi, miss);
  }

  /** Fades everything out over a few milliseconds (used when the app goes to the background). */
  void allOff() {
    for (Voice v : voices) if (v.active) { v.pending = false; v.release(); }
  }

  boolean silent() {
    for (Voice v : voices) if (v.active) return false;
    return true;
  }

  /** Fills {@code out[0..frames)} with the next block of mono audio in the range -1..1. */
  void render(float[] out, int frames) {
    for (int i = 0; i < frames; i++) out[i] = 0f;
    for (Voice v : voices) if (v.active) v.render(out, frames);
    for (int i = 0; i < frames; i++) out[i] = limit(out[i]);
    clock += frames;
  }

  /** Leaves normal levels untouched and rounds off the top smoothly, so stacked notes can't crackle. */
  static float limit(float x) {
    float a = Math.abs(x);
    if (a <= 0.6f) return x;
    float u = Math.min(a - 0.6f, 0.8f);
    float y = 0.6f + u - u * u / 1.6f;
    return x < 0 ? -y : y;
  }

  private final class Voice {
    boolean active, miss, pending;
    int midi, pendingMidi;
    boolean pendingMiss;
    long started;

    // Each partial is a rotating, shrinking vector: one rotation step per sample, no sin() calls.
    private final double[] re = new double[MAX_OSC], im = new double[MAX_OSC];
    private final double[] stepRe = new double[MAX_OSC], stepIm = new double[MAX_OSC];
    private int oscCount;
    private double gain, env, envStep;
    private double attack, attackStep;
    private boolean releasing;
    private double fade, fadeStep;

    void start(int midi, boolean miss, long now) {
      this.midi = midi; this.miss = miss; started = now;
      active = true; pending = false; releasing = false; fade = 1;
      attack = 0;
      double f0 = 440.0 * Math.pow(2.0, (midi - 69) / 12.0);
      oscCount = 0;
      double total = 0, slowest;
      if (miss) {
        // A dull, short, low thud: clearly "not that one" without being a buzzer.
        slowest = 12;
        total += add(f0, 1.0, 12);
        total += add(f0 * 2, 0.22, 18);
        attackStep = 1.0 / (0.006 * sampleRate);
        gain = 0.34 / total;
      } else {
        // Higher notes die away sooner, as they do on a piano.
        double base = 1.6 * Math.pow(2.0, (midi - 60) / 24.0);
        slowest = base;
        for (int k = 1; k <= HARMONIC.length; k++) {
          // Real strings are slightly stiff, which stretches the upper harmonics a touch sharp.
          double f = k * f0 * Math.sqrt(1 + 0.0003 * k * k);
          if (f > sampleRate * 0.45) break;
          double rate = base * (1 + 0.6 * (k - 1));
          double amp = HARMONIC[k - 1];
          if (k <= TWINS) {
            // The twin is quieter and dies sooner: a bright start that settles into a plain tail.
            total += add(f, amp * 0.8, rate);
            total += add(f * Math.pow(2.0, 1.8 / 1200.0), amp * 0.2, rate * 2);
          } else {
            total += add(f, amp, rate);
          }
        }
        attackStep = 1.0 / (0.0025 * sampleRate);
        // The ear hears high notes as louder, so ease them back a little.
        gain = 0.42 / total * Math.pow(2.0, -(midi - 60) / 36.0);
      }
      env = 1;
      envStep = Math.exp(-slowest / sampleRate);
    }

    private double add(double freq, double amp, double decayPerSecond) {
      double w = 2 * Math.PI * freq / sampleRate, d = Math.exp(-decayPerSecond / sampleRate);
      re[oscCount] = amp; im[oscCount] = 0;
      stepRe[oscCount] = d * Math.cos(w); stepIm[oscCount] = d * Math.sin(w);
      oscCount++;
      return amp;
    }

    void release() {
      if (releasing) return;
      releasing = true;
      fadeStep = 1.0 / (0.006 * sampleRate);
    }

    /** Every voice is busy: fade this one out, then reuse it for the new note. */
    void restartAfterFade(int midi, boolean miss) {
      pending = true; pendingMidi = midi; pendingMiss = miss;
      release();
    }

    void render(float[] out, int frames) {
      for (int i = 0; i < frames; i++) {
        double s = 0;
        for (int k = 0; k < oscCount; k++) {
          double r = re[k] * stepRe[k] - im[k] * stepIm[k];
          im[k] = re[k] * stepIm[k] + im[k] * stepRe[k];
          re[k] = r;
          s += im[k];
        }
        double g = gain;
        if (attack < 1) {
          attack = Math.min(1, attack + attackStep);
          g *= 0.5 - 0.5 * Math.cos(Math.PI * attack);
        }
        if (releasing) {
          fade -= fadeStep;
          if (fade <= 0) { finish(); if (!active) return; continue; }
          g *= fade * fade;
        }
        out[i] += (float) (s * g);
        env *= envStep;
        if (env < SILENT) release();
      }
    }

    private void finish() {
      if (pending) start(pendingMidi, pendingMiss, clock);
      else active = false;
    }
  }
}
