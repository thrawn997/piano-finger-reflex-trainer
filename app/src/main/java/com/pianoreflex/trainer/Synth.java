package com.pianoreflex.trainer;

import java.util.Arrays;

/**
 * Everything the app plays: a grand piano and a celesta from recordings, laid out as they lie before the
 * player, and small sounds of its own making, a wooden tick for the metronome, a drop of glass for the
 * controls, a knock for the wrong hand and a dull thud for a wrong key. They are heard in a {@link Hall},
 * and over them a voice may speak. While there is no recording its notes are made of sines. A {@link Band}
 * is played from recordings too, and without them it is silent. Pure Java
 * (no Android classes) so it can be unit tested; {@link SynthEngine} feeds its output to the speaker.
 *
 * Not thread safe: call everything from the one audio thread.
 */
final class Synth {
  static final int VOICES = 40;
  /** Reference MIDI velocity for fire-and-forget piano notes (on-screen taps, previews, accompaniment). */
  static final int DEFAULT_VELOCITY = 96;
  /** The velocity that the recordings of the piano struck softly stand for, and up to which they are played. */
  private static final int SOFT_VELOCITY = 68, SOFT_UNTIL = 82;
  /** For how long a note is held, in place of a number of ms: until it is let go, or as one that nobody lets go. */
  static final int HELD = -1, ALONE = 0;
  /** A note nobody lets go rings this long, and then dies away in a second or so. */
  private static final int RINGS_MS = 550;
  /** How fast a damper hushes middle C, in powers of e a second, and how fast a note dies away that nobody lets go. */
  private static final double DAMPER = 28, HUSH = 5;
  /** How long strings take to come in, in seconds. */
  private static final double BOWED_S = .35;

  enum Kind {
    PIANO(.28f), MISS(0), WOODBLOCK(0), CHIME(.32f), UI_TICK(0), HAND_NUDGE(0),
    /** The band. The key of a drum says which it is, as in General MIDI. */
    BASS(.05f), TINES(.24f), HARP(.34f), STRINGS(.42f), KIT(.14f);

    /** How much of it goes into the hall. */
    final float hall;

    Kind(float hall) { this.hall = hall; }

    boolean band() { return ordinal() >= BASS.ordinal(); }
  }

  /** Relative strength of piano harmonics 1-8; the upper ones also fade faster, as on a real string. */
  private static final double[] HARMONIC = {1.0, 0.55, 0.30, 0.20, 0.12, 0.07, 0.045, 0.03};
  /** How many of the lowest piano harmonics get a slightly detuned twin, adding natural unison warmth. */
  private static final int TWINS = 3;
  /** Up to 8 harmonics + 3 unison twins + 2 short felt-hammer strike partials. */
  private static final int MAX_OSC = HARMONIC.length + TWINS + 2;
  /** Once its slowest partial has fallen this far (-70 dB) a voice takes its last few ms to fade to zero. */
  private static final double SILENT = 3e-4;
  private static final float REVERB_SILENT = 1.5e-4f;
  /** Louder than this it does not get. Then all of it steps back, stays there until it has been quieter for a moment, and takes its time to return. */
  private static final float LOUDEST = .68f, STAY_S = .03f, RETURN_S = .3f;

  /** Recorded words have fewer samples than what is played. For a place between two of them, one of PLACES, what NEAR of them on either side weigh. */
  private static final int NEAR = 12, PLACES = 64;
  private static final float[][] BETWEEN = new float[PLACES + 1][2 * NEAR];
  static {
    for (int p = 0; p <= PLACES; p++) {
      for (int k = 0; k < 2 * NEAR; k++) {
        double away = k + 1 - NEAR - p / (double) PLACES, fade = Math.cos(Math.PI * away / (2 * NEAR));
        BETWEEN[p][k] = (float) ((away == 0 ? 1 : Math.sin(Math.PI * away) / (Math.PI * away)) * fade * fade);
      }
    }
  }

  /** Words recorded beforehand, to be said one after another. The samples are shared and never written to. */
  static final class Line {
    /** What is said. */
    final String text;
    final short[] samples;
    final int rate;
    /** Which parts of the samples are said, one after another, and how long it is quiet before each, in ms. */
    final int[] from, until, restMs;
    /** From -1 at the player's left to 1 at the right. */
    final float pan;
    /** Told when it is heard, or null. */
    final Told told;

    Line(String text, short[] samples, int rate, int[] from, int[] until, int[] restMs, float pan, Told told) {
      this.text = text;
      this.samples = samples;
      this.rate = rate;
      this.from = from;
      this.until = until;
      this.restMs = restMs;
      this.pan = Math.max(-1f, Math.min(1f, pan));
      this.told = told;
    }

    /** How long it takes to say, in ms. */
    int ms() {
      long ms = 0;
      for (int i = 0; i < from.length; i++) ms += (i == 0 ? 0 : restMs[i]) + (until[i] - from[i]) * 1000L / rate;
      return (int) ms;
    }
  }

  /** Someone who wants to know when a line is heard. The times are what the caller of the synthesizer makes of the frame it happens in. */
  interface Told {
    void began(long at);
    /** {@code whole} is false where something else was said in the middle of it. */
    void ended(long at, boolean whole);
  }

  /** What the synthesizer reports of a line, with the number of the frame since it was made. */
  interface Heard {
    void began(Line line, long frame);
    void ended(Line line, long frame, boolean whole);
  }

  Heard heard;
  private final int sampleRate;
  private final Voice[] voices = new Voice[VOICES];
  private final Sounds sounds;
  private final Speech speech;
  private final Hall hall;
  private long clock;
  private boolean sustainPedal;
  private boolean reverbActive;
  private boolean reverbReleasing;
  private float reverbFade = 1f;
  private final float reverbFadeStep;
  private int quietReverbSamples;
  private float[] wetL = new float[0];
  private float[] wetR = new float[0];
  private float[] monoStereo = new float[0];
  /** What is left of the sound at the moment, and for how many more frames at least. */
  private float room = 1f;
  private int stay;

  Synth(int sampleRate) { this(sampleRate, new Sounds()); }

  Synth(int sampleRate, Sounds sounds) {
    this.sampleRate = sampleRate;
    this.sounds = sounds;
    for (int i = 0; i < VOICES; i++) voices[i] = new Voice();
    this.speech = new Speech();
    this.hall = new Hall(sampleRate);
    this.reverbFadeStep = 1f / (0.012f * sampleRate);
  }

  /**
   * Starts a piano note or a soft low miss thud.
   * @param midi pitch as a MIDI note number (60 = middle C)
   * @param miss true for the soft low thud that marks a wrong key
   */
  void noteOn(int midi, boolean miss) {
    noteOn(midi, miss ? Kind.MISS : Kind.PIANO);
  }

  /** Starts a velocity-sensitive piano note (MIDI velocity 1..127), to be let go with {@link #noteOff}. */
  void noteOn(int midi, int velocity) {
    noteOn(midi, Kind.PIANO, velocity, HELD);
  }

  /** Starts a synthesized sound of the given timbre at the requested MIDI pitch. */
  void noteOn(int midi, Kind kind) {
    noteOn(midi, kind, DEFAULT_VELOCITY);
  }

  /** Starts a sound of the given timbre and MIDI velocity (1..127 for {@link Kind#PIANO}). */
  void noteOn(int midi, Kind kind, int velocity) {
    noteOn(midi, kind, velocity, ALONE);
  }

  /** The same, and lets it go after {@code ms}, unless that is {@link #HELD} or {@link #ALONE}. */
  void noteOn(int midi, Kind kind, int velocity, int ms) {
    if (kind.band() && (sounds.of(kind) == null || sounds.of(kind).take(midi) == null)) return;
    int vel = clampVelocity(velocity);
    Voice free = null, oldestReleasing = null, oldest = null;
    for (Voice v : voices) {
      if (!v.active) { if (free == null) free = v; continue; }
      // The same key/kind struck again: fade the old strike quickly rather than stacking the two.
      if (v.midi == midi && v.kind == kind) v.again();
      if (v.releasing || v.damping) {
        if (oldestReleasing == null || v.started < oldestReleasing.started) oldestReleasing = v;
      }
      if (oldest == null || v.started < oldest.started) oldest = v;
    }
    if (free != null) free.start(midi, kind, vel, ms, clock);
    else (oldestReleasing != null ? oldestReleasing : oldest).restartAfterFade(midi, kind, vel, ms);
    if (kind.hall > 0f) {
      if (reverbReleasing) {
        hall.clear();
        reverbReleasing = false;
      }
      reverbActive = true;
      reverbFade = 1f;
      quietReverbSamples = 0;
    }
  }

  /**
   * Releases a piano key: damps its string smoothly if the sustain pedal is up, or holds it ringing
   * until the pedal is lifted. Fire-and-forget notes that never receive {@code noteOff} ring out naturally.
   */
  void noteOff(int midi) {
    for (Voice v : voices) {
      if (!v.active) continue;
      if (v.kind == Kind.PIANO && v.midi == midi && !v.releasing && !v.damping) {
        if (sustainPedal) v.sustained = true;
        else v.damp();
      }
      if (v.pending && v.pendingKind == Kind.PIANO && v.pendingMidi == midi) {
        if (sustainPedal) v.pendingSustained = true;
        else v.pendingDamp = true;
      }
    }
  }

  /** Sets the damper/sustain pedal state (MIDI CC 64: down at >= 64, up at < 64). */
  void sustain(boolean down) {
    if (sustainPedal == down) return;
    sustainPedal = down;
    if (!down) {
      for (Voice v : voices) {
        if (!v.active) continue;
        if (v.sustained && !v.releasing && !v.damping) {
          v.sustained = false;
          v.damp();
        }
        if (v.pending && v.pendingSustained) {
          v.pendingSustained = false;
          v.pendingDamp = true;
        }
      }
    }
  }

  boolean isSustaining() { return sustainPedal; }

  /**
   * Says {@code line}: at once, in place of what is being said, or as soon as that is over where it
   * {@code follows}. Only one can wait: a second takes the place of the first.
   */
  void say(Line line, boolean follows) { speech.say(line, follows); }

  /** The band lets go of what it is playing. */
  void rest() { for (Voice v : voices) if (v.active && v.kind.band()) v.damp(); }

  /** Breaks off what is being said. */
  void hush() { speech.hush(); }

  /** Fades everything out over a few milliseconds (used when the app goes to the background). */
  void allOff() {
    sustainPedal = false;
    for (Voice v : voices) {
      if (v.active) {
        v.pending = false;
        v.pendingSustained = false;
        v.pendingDamp = false;
        v.sustained = false;
        v.release();
      }
    }
    if (reverbActive) reverbReleasing = true;
    speech.hush();
  }

  private static int clampVelocity(int velocity) {
    return Math.max(1, Math.min(127, velocity));
  }

  boolean silent() {
    for (Voice v : voices) if (v.active) return false;
    return !reverbActive && speech.silent();
  }

  /** Fills {@code out[0..frames)} with the next block of mono audio in the range -1..1. */
  void render(float[] out, int frames) {
    if (monoStereo.length < frames * 2) monoStereo = new float[frames * 2];
    mix(monoStereo, frames);
    for (int i = 0; i < frames; i++) out[i] = 0.5f * (monoStereo[i * 2] + monoStereo[i * 2 + 1]) * 1.38f;
    fit(out, frames, 1);
  }

  /**
   * Fills {@code interleaved[0..frames*2)} with stereo L/R audio in the range -1..1, placing notes
   * across the piano keyboard perspective and blending a gentle concert-hall tail.
   */
  void renderStereo(float[] interleaved, int frames) {
    mix(interleaved, frames);
    fit(interleaved, frames, 2);
  }

  /**
   * Many notes at once would be too loud. They are turned down together, before the first moment that is, and so
   * stay as clean as one. To cut off peaks, as {@link #limit} does, is only for what little is left over then.
   */
  private void fit(float[] mix, int frames, int channels) {
    int count = frames * channels, first = -1;
    float most = 0f, before = room;
    for (int i = 0; i < count; i++) {
      float a = Math.abs(mix[i]);
      if (a > most) most = a;
      if (first < 0 && a * before > LOUDEST) first = i / channels;
    }
    float fits = most > LOUDEST ? LOUDEST / most : 1f;
    if (fits < before) room = fits;
    else if (stay <= 0) room = Math.min(1f, before + (fits - before) * frames / (RETURN_S * sampleRate) + 1e-5f);
    stay = most > LOUDEST && fits < before * 1.03f ? (int) (STAY_S * sampleRate) : Math.max(0, stay - frames);
    int turning = first < 0 ? frames : Math.max(Math.min(32, frames), first);
    for (int i = 0; i < count; i++) {
      float along = Math.min(1f, (i / channels + 1f) / turning);
      mix[i] = limit(mix[i] * (before + (room - before) * along));
    }
  }

  private void mix(float[] interleaved, int frames) {
    Arrays.fill(interleaved, 0, frames * 2, 0f);
    boolean anyVoice = false;
    if (reverbActive) {
      if (wetL.length < frames) {
        wetL = new float[frames];
        wetR = new float[frames];
      } else {
        Arrays.fill(wetL, 0, frames, 0f);
        Arrays.fill(wetR, 0, frames, 0f);
      }
    }
    for (Voice v : voices) {
      if (v.active) {
        anyVoice = true;
        v.renderStereo(interleaved, reverbActive ? wetL : null, reverbActive ? wetR : null, frames);
      }
    }
    if (reverbActive) {
      float tailPeak = 0f;
      for (int i = 0; i < frames; i++) {
        hall.next(wetL[i], wetR[i]);
        float rl = hall.l, rr = hall.r;
        if (reverbReleasing) {
          reverbFade -= reverbFadeStep;
          if (reverbFade <= 0f) {
            reverbFade = 0f;
            hall.clear();
            reverbActive = false;
            reverbReleasing = false;
            break;
          }
          float g = reverbFade * reverbFade;
          rl *= g;
          rr *= g;
        }
        interleaved[i * 2] += rl;
        interleaved[i * 2 + 1] += rr;
        float abs = Math.max(Math.abs(rl), Math.abs(rr));
        if (abs > tailPeak) tailPeak = abs;
      }
      if (reverbActive && !anyVoice) {
        if (tailPeak < REVERB_SILENT) {
          quietReverbSamples += frames;
          if (quietReverbSamples >= sampleRate / 40) reverbReleasing = true;
        } else {
          quietReverbSamples = 0;
        }
      }
    }
    speech.renderStereo(interleaved, frames);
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

  /** Where it is heard, from -1 at the left to +1 at the right: the keys as they lie before the player, and the band round them. */
  private static double panFor(int midi, Kind kind) {
    switch (kind) {
      case PIANO: case CHIME: return within(.55, (midi - 60) / 36.0);
      case UI_TICK: return within(.25, (midi - 84) / 12.0);
      case BASS: return -.1;
      case TINES: return within(.6, (midi - 60) / 40.0 - .3);
      case HARP: return within(.6, (midi - 70) / 40.0 + .3);
      case STRINGS: return within(.7, (midi - 62) / 14.0);
      case KIT: return DRUMS_LEFT.indexOf(midi) >= 0 ? -.4 : DRUMS_RIGHT.indexOf(midi) >= 0 ? .45 : 0;
      default: return 0;
    }
  }

  /** The hi-hat, the stick on the rim, the floor drum and the bells, and the cymbal, the small drum, the triangle and the shaker. */
  private static final java.util.List<Integer> DRUMS_LEFT = Arrays.asList(37, 41, 42, 44, 83), DRUMS_RIGHT = Arrays.asList(51, 64, 81, 82);

  private static double within(double most, double x) { return Math.max(-most, Math.min(most, x)); }

  private final class Voice {
    boolean active, pending;
    boolean sustained, damping;
    boolean pendingSustained, pendingDamp;
    int midi, pendingMidi;
    int pendingVelocity = DEFAULT_VELOCITY;
    Kind kind = Kind.PIANO, pendingKind = Kind.PIANO;
    long started;

    // Each partial is a rotating, shrinking vector: one rotation step per sample, no sin() calls.
    private final double[] re = new double[MAX_OSC], im = new double[MAX_OSC];
    private final double[] stepRe = new double[MAX_OSC], stepIm = new double[MAX_OSC];
    private int oscCount;
    private double gain, env, envStep;
    private double panL, panR;
    private float reverbSend;
    private double attack, attackStep;
    private boolean releasing;
    private double fade, fadeStep;

    /** What it plays, where that is a recording: how far it has got in it, and how far each frame takes it. */
    private Instrument.Take take;
    private double at, pace;
    /**
     * How hard a key is struck is heard in the treble most of all. {@code open} is how much of the way to the next sample each of
     * two filters goes that take the treble away, or 1 for none, and {@code bright} how much of it is given back: more than all
     * of it for a key that was struck harder than the one in the recording.
     */
    private double open, bright, once, twice;
    /** So many frames until the note is let go, or -1, and whether nobody does. */
    private int hold, pendingHold;
    private boolean alone;

    void start(int midi, Kind kind, int velocity, int ms, long now) {
      this.midi = midi; this.kind = kind; started = now;
      active = true; pending = false; releasing = false; fade = 1;
      sustained = false; damping = false;
      alone = ms == ALONE;
      hold = ms > 0 ? (int) (ms / 1000.0 * sampleRate) : -1;
      pendingSustained = false; pendingDamp = false;
      attack = 0;
      double pan = panFor(midi, kind);
      double angle = (pan + 1.0) * (Math.PI / 4.0);
      panL = Math.cos(angle);
      panR = Math.sin(angle);
      reverbSend = kind.hall;

      boolean soft = kind == Kind.PIANO && velocity <= SOFT_UNTIL && sounds.soft != null;
      Instrument of = soft ? sounds.soft : sounds.of(kind);
      take = of == null ? null : of.take(midi);
      if (take != null) {
        play(velocity, soft ? SOFT_VELOCITY : DEFAULT_VELOCITY);
        return;
      }

      double f0 = 440.0 * Math.pow(2.0, (midi - 69) / 12.0);
      oscCount = 0;
      double total = 0, slowest;

      switch (kind) {
        case MISS:
          // A dull, short, low thud: clearly "not that one" without being a buzzer.
          slowest = 12;
          total += add(f0, 1.0, 12);
          total += add(f0 * 2, 0.22, 18);
          attackStep = 1.0 / (0.006 * sampleRate);
          gain = 0.25 / total;
          break;

        case WOODBLOCK:
          // Crisp resonant studio woodblock metronome tick for song count-ins.
          slowest = 36;
          total += add(f0, 1.0, 36);
          total += add(f0 * 2.756, 0.38, 62);
          total += add(f0 * 1.52, 0.18, 48);
          attackStep = 1.0 / (0.0018 * sampleRate);
          gain = 0.20 / total;
          break;

        case CHIME:
          // Shimmering celesta / glass bell harmonic chime that sits cleanly above an acoustic piano.
          slowest = 2.6;
          total += add(f0, 0.90, 2.6);
          total += add(f0 * Math.pow(2.0, 3.0 / 1200.0), 0.25, 3.4);
          total += add(f0 * 2.0, 0.42, 4.8);
          total += add(f0 * 3.0, 0.22, 8.2);
          if (f0 * 4.18 < sampleRate * 0.45) total += add(f0 * 4.18, 0.14, 13.0);
          if (f0 * 6.02 < sampleRate * 0.45) total += add(f0 * 6.02, 0.06, 22.0);
          attackStep = 1.0 / (0.0022 * sampleRate);
          gain = 0.23 / total * Math.pow(2.0, -(midi - 72) / 48.0);
          break;

        case UI_TICK:
          // Ultra-light spatial glass droplet click for carousel turns and dock taps.
          slowest = 78;
          total += add(f0, 0.85, 78);
          total += add(f0 * 1.498, 0.35, 110);
          attackStep = 1.0 / (0.0015 * sampleRate);
          gain = 0.11 / total;
          break;

        case HAND_NUDGE:
          // Warm muted hollow wood knock: distinct amber cue for wrong hand or wrong finger.
          slowest = 20;
          total += add(f0, 1.0, 20);
          total += add(f0 * 1.5, 0.45, 32);
          total += add(f0 * 2.4, 0.18, 48);
          attackStep = 1.0 / (0.004 * sampleRate);
          gain = 0.28 / total;
          break;

        case PIANO:
        default: {
          double v = clampVelocity(velocity) / 127.0;
          // Higher notes die away sooner, as they do on a piano.
          double base = 1.6 * Math.pow(2.0, (midi - 60) / 24.0);
          slowest = base;
          // Soft strikes excite mostly the fundamental (warm felt contact); hard strikes brighten upper partials.
          double rolloff = 0.22 + 0.80 * Math.pow(v, 1.1);
          double tilt = 1.0;
          for (int k = 1; k <= HARMONIC.length; k++) {
            // Real strings are slightly stiff, which stretches the upper harmonics a touch sharp.
            double f = k * f0 * Math.sqrt(1 + 0.0003 * k * k);
            if (f > sampleRate * 0.45) break;
            double rate = base * (1 + 0.6 * (k - 1));
            double amp = HARMONIC[k - 1] * tilt;
            tilt *= rolloff;
            if (k <= TWINS) {
              // The twin is quieter and dies sooner: a bright start that settles into a plain tail.
              total += add(f, amp * 0.8, rate);
              total += add(f * Math.pow(2.0, 1.8 / 1200.0), amp * 0.2, rate * 2);
            } else {
              total += add(f, amp, rate);
            }
          }
          // Felt-hammer strike transient scales strongly with velocity: pillowy at pp, crisp at ff.
          double hammer = 0.15 + 1.35 * v * v;
          if (f0 * 2.45 < sampleRate * 0.42) add(f0 * 2.45, 0.07 * hammer, 135.0);
          if (f0 * 3.72 < sampleRate * 0.42) add(f0 * 3.72, 0.04 * hammer, 180.0);
          double attackSec = 0.006 - 0.004 * v;
          attackStep = 1.0 / (attackSec * sampleRate);
          // The ear hears high notes as louder, so ease them back a little.
          gain = 0.62 * strength(velocity) / total * Math.pow(2.0, -(midi - 60) / 36.0);
          break;
        }
      }
      env = 1;
      envStep = Math.exp(-slowest / sampleRate);
    }

    /** Perceptual velocity curve (~24 dB range) so soft notes stay clear on small speakers without clipping at 127. */
    private double strength(int velocity) { return 0.06 + 0.94 * Math.pow(clampVelocity(velocity) / 127.0, 1.75); }

    /** Plays the recording there is of it, of a key struck with a velocity of {@code recorded}. */
    private void play(int velocity, int recorded) {
      at = 0;
      pace = take.pace(midi, sampleRate);
      once = twice = 0;
      open = 1;
      gain = take.gain * strength(velocity) / strength(DEFAULT_VELOCITY);
      int harder = velocity - recorded;
      if (harder != 0 && kind != Kind.BASS && kind != Kind.KIT) {
        // As in recordings of the same piano played more softly: 28 less take away half of what is at 2300 Hz, and more above.
        double edge = harder > 0 ? 2300 : Math.max(3 * 440 * Math.pow(2, (midi - 69) / 12.0), 500 + 15500 * Math.pow(2, harder / 9.0));
        open = 1 - Math.exp(-2 * Math.PI * Math.min(edge, sampleRate * .45) / sampleRate);
        bright = harder > 0 ? 1 + .8 * harder / (127 - DEFAULT_VELOCITY) : 0;
      }
      if (alone && kind == Kind.PIANO) hold = (int) (RINGS_MS / 1000.0 * sampleRate);
      attack = kind == Kind.STRINGS ? 0 : 1;
      attackStep = 1 / (BOWED_S * sampleRate);
      env = 1;
      envStep = Math.pow(take.left, 1.0 / sampleRate);
    }

    /** The next of the recording, on a smooth curve through the four samples around it. */
    private double next() {
      int i = (int) at;
      if (i >= take.samples.length) {
        release();
        return 0;
      }
      double t = at - i, p0 = i > 0 ? take.samples[i - 1] : 0, p1 = take.samples[i], p2 = ahead(i + 1), p3 = ahead(i + 2);
      double c1 = .5 * (p2 - p0), c2 = p0 - 2.5 * p1 + 2 * p2 - .5 * p3, c3 = .5 * (p3 - p0) + 1.5 * (p1 - p2);
      double s = ((c3 * t + c2) * t + c1) * t + p1;
      at += pace;
      if (take.loop >= 0 && at >= take.samples.length) at -= take.samples.length - take.loop;
      if (open < 1) {
        once += (s - once) * open;
        twice += (once - twice) * open;
        s = twice + (s - twice) * bright;
      }
      return s * env;
    }

    private double ahead(int i) {
      int past = i - take.samples.length;
      return past < 0 ? take.samples[i] : take.loop < 0 ? 0 : take.samples[take.loop + past];
    }

    private double add(double freq, double amp, double decayPerSecond) {
      double w = 2 * Math.PI * freq / sampleRate, d = Math.exp(-decayPerSecond / sampleRate);
      re[oscCount] = amp; im[oscCount] = 0;
      stepRe[oscCount] = d * Math.cos(w); stepIm[oscCount] = d * Math.sin(w);
      oscCount++;
      return amp;
    }

    /** Smooth acoustic felt-damper release: accelerates string decay continuously without clicks. */
    void damp() {
      if (damping || releasing) return;
      damping = true;
      sustained = false;
      double rate = Math.max(18.0, Math.min(50.0, DAMPER * Math.pow(2.0, (midi - 60) / 36.0)));
      if (take != null && (alone || kind == Kind.STRINGS)) rate = HUSH;
      for (int k = 0; take == null && k < oscCount; k++) {
        // Felt dampers hush upper partials slightly faster than the fundamental, warming the release.
        double extra = Math.exp(-rate * (1.0 + 0.12 * k) / sampleRate);
        stepRe[k] *= extra;
        stepIm[k] *= extra;
      }
      envStep *= Math.exp(-rate / sampleRate);
    }

    /** The same is struck once more. A string or a bar of metal is silenced by it, and what rings on in the band is not. */
    void again() { if (kind == Kind.KIT || kind == Kind.STRINGS || kind == Kind.HARP) damp(); else release(); }

    void release() {
      if (releasing) return;
      releasing = true;
      sustained = false;
      fadeStep = 1.0 / (0.006 * sampleRate);
    }

    /** Every voice is busy: fade this one out, then reuse it for the new note. */
    void restartAfterFade(int midi, Kind kind, int velocity, int ms) {
      pending = true; pendingMidi = midi; pendingKind = kind; pendingVelocity = velocity; pendingHold = ms;
      pendingSustained = false; pendingDamp = false;
      release();
    }

    void renderStereo(float[] interleaved, float[] wetL, float[] wetR, int frames) {
      if (hold >= 0 && (hold -= frames) < 0) damp();
      for (int i = 0; i < frames; i++) {
        double s = take != null ? next() : 0;
        for (int k = 0; take == null && k < oscCount; k++) {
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
        float dry = (float) (s * g);
        float l = (float) (dry * panL);
        float r = (float) (dry * panR);
        interleaved[i * 2] += l;
        interleaved[i * 2 + 1] += r;
        if (reverbSend > 0f && wetL != null) {
          wetL[i] += l * reverbSend;
          wetR[i] += r * reverbSend;
        }
        env *= envStep;
        if (env < SILENT) release();
      }
    }

    private void finish() {
      if (pending) {
        boolean dampNow = pendingDamp;
        boolean susNow = pendingSustained;
        start(pendingMidi, pendingKind, pendingVelocity, pendingHold, clock);
        if (dampNow) damp();
        else if (susNow) sustained = true;
      } else {
        active = false;
      }
    }
  }

  /**
   * Says one line at a time over everything else, which steps back a little meanwhile. One more can wait
   * its turn. Heard with two ears, a voice at one side is louder in the near one and reaches the other a
   * moment later.
   */
  private final class Speech {
    /** What is left of everything else meanwhile, and how many seconds it takes to step back and to return. */
    private static final float BACK = .5f, BACK_S = .030f, FORTH_S = .280f;
    /** How long it is quiet before a line that cuts another off, and between two that follow each other. */
    private static final float CUT_S = .025f, BREATH_S = .090f;
    private Take now = new Take(), cut = new Take();
    private Line next;
    private float others = 1f;

    boolean silent() { return now.line == null && cut.line == null; }

    void say(Line line, boolean follows) {
      if (follows && now.line != null) {
        drop();
        next = line;
        return;
      }
      boolean talking = now.line != null;
      hush();
      now.begin(line, talking ? CUT_S : 0f);
    }

    void hush() {
      drop();
      if (now.line == null) return;
      Take leaving = now;
      now = cut;
      cut = leaving;
      cut.leaving = true;
      now.line = null;
      ended(cut.line, clock, false);
    }

    /** Whatever was waiting is not going to be said. */
    private void drop() {
      if (next != null) ended(next, clock, false);
      next = null;
    }

    private void ended(Line line, long frame, boolean whole) {
      if (heard != null && line.told != null) heard.ended(line, frame, whole);
    }

    void renderStereo(float[] interleaved, int frames) {
      if (silent() && others >= 1f) return;
      for (int i = 0; i < frames; i++) {
        others = now.line != null ? Math.max(BACK, others - (1f - BACK) / (BACK_S * sampleRate))
            : Math.min(1f, others + (1f - BACK) / (FORTH_S * sampleRate));
        interleaved[i * 2] *= others;
        interleaved[i * 2 + 1] *= others;
        if (cut.line != null && !cut.add(interleaved, i)) cut.line = null;
        if (now.line != null && !now.add(interleaved, i)) {
          ended(now.line, clock + i, true);
          now.line = null;
          if (next != null) now.begin(next, BREATH_S);
          next = null;
        }
      }
    }
  }

  /** A line on its way out. */
  private final class Take {
    /** The way round the head, for a voice right beside the player, and how long one that is cut off takes to fade. */
    private static final double AROUND_S = .00045, FADE_S = .010;
    private final float[] late = new float[(int) Math.ceil(AROUND_S * sampleRate) + 1];
    Line line;
    boolean leaving;
    private int part, rest, around, lateAt;
    private double at, step;
    private float near, far, fade;
    private boolean begun;

    void begin(Line line, float quietSeconds) {
      this.line = line;
      leaving = begun = false;
      part = 0;
      at = 0;
      rest = Math.round(quietSeconds * sampleRate);
      step = line.rate / (double) sampleRate;
      fade = 1f;
      double angle = (Math.abs(line.pan) + 1.0) * (Math.PI / 4.0);
      near = (float) Math.sin(angle);
      far = (float) Math.cos(angle);
      around = (int) Math.round(AROUND_S * Math.abs(line.pan) * sampleRate);
      Arrays.fill(late, 0f);
    }

    /** The sample at {@code at} of the part that is being said. Nothing is added above what was recorded: with an "s" that would be a hiss. */
    private float sample() {
      int from = line.from[part], until = line.until[part], i = (int) at;
      float place = (float) (at - i) * PLACES, sum = 0f;
      int p = (int) place;
      float[] weights = BETWEEN[p], more = BETWEEN[Math.min(p + 1, PLACES)];
      int first = from + i + 1 - NEAR;
      for (int k = Math.max(0, from - first), end = Math.min(2 * NEAR, until - first); k < end; k++) {
        sum += line.samples[first + k] * (weights[k] + (place - p) * (more[k] - weights[k]));
      }
      return sum / 32768f;
    }

    /** Adds its next frame to the {@code i}th of {@code interleaved}, or says that there is no more. */
    boolean add(float[] interleaved, int i) {
      if (part >= line.from.length) return false;
      float s = 0f;
      if (rest > 0) {
        rest--;
      } else {
        if (!begun && !leaving && heard != null && line.told != null) heard.began(line, clock + i);
        begun = true;
        s = sample();
        at += step;
        if (at >= line.until[part] - line.from[part]) {
          at = 0;
          if (++part < line.from.length) rest = Math.round(line.restMs[part] / 1000f * sampleRate);
        }
      }
      if (leaving) {
        fade -= 1f / (float) (FADE_S * sampleRate);
        if (fade <= 0f) return false;
        s *= fade;
      }
      late[lateAt] = s;
      float behind = late[Math.floorMod(lateAt - around, late.length)];
      lateAt = (lateAt + 1) % late.length;
      boolean right = line.pan >= 0f;
      interleaved[i * 2] += right ? behind * far : s * near;
      interleaved[i * 2 + 1] += right ? s * near : behind * far;
      return true;
    }
  }
}
