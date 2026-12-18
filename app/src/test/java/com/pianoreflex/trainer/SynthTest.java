package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SynthTest {
  private static final int RATE = 48000;

  private static float[] render(Synth s, double seconds) {
    int total = (int) (seconds * RATE), block = 192;
    float[] out = new float[total], buf = new float[block];
    for (int at = 0; at < total; at += block) {
      int n = Math.min(block, total - at);
      s.render(buf, n);
      System.arraycopy(buf, 0, out, at, n);
    }
    return out;
  }

  private static float peak(float[] a, int from, int to) {
    float p = 0;
    for (int i = from; i < to; i++) p = Math.max(p, Math.abs(a[i]));
    return p;
  }

  private static float biggestStep(float[] a) {
    float p = 0;
    for (int i = 1; i < a.length; i++) p = Math.max(p, Math.abs(a[i] - a[i - 1]));
    return p;
  }

  /** Strength of one frequency in a signal (Goertzel). */
  private static double strength(float[] a, double freq) {
    double w = 2 * Math.PI * freq / RATE, c = 2 * Math.cos(w), s1 = 0, s2 = 0;
    for (float x : a) { double s0 = x + c * s1 - s2; s2 = s1; s1 = s0; }
    return Math.sqrt(s1 * s1 + s2 * s2 - c * s1 * s2) / a.length;
  }

  @Test public void aNoteStartsFromSilenceWithoutAClick() {
    Synth s = new Synth(RATE);
    s.noteOn(60, false);
    float[] a = render(s, 0.05);
    assertEquals(0f, a[0], 0.002f);
    // The first millisecond is still ramping up, not jumping to full level.
    assertTrue(peak(a, 0, RATE / 1000) < 0.1f);
    assertTrue("audible", peak(a, 0, a.length) > 0.15f);
  }

  @Test public void aNoteRingsOutAndEndsInSilenceNotACutOff() {
    Synth s = new Synth(RATE);
    s.noteOn(60, false);
    float[] a = render(s, 8);
    assertTrue("still ringing after half a second", peak(a, RATE / 2, RATE / 2 + 2400) > 0.02f);
    assertTrue("voice finishes", s.silent());
    int last = a.length - 1;
    while (last > 0 && a[last] == 0f) last--;
    // By the time the voice is switched off it is far below anything you could hear.
    assertTrue(peak(a, last - 480, last + 1) < 0.0005f);
    assertTrue("rings for well over a second", last > RATE * 3 / 2);
  }

  @Test public void theWaveformNeverJumps() {
    Synth s = new Synth(RATE);
    s.noteOn(60, false);
    float[] a = render(s, 0.4);
    s.noteOn(60, false);       // same key again: old strike fades, new one starts
    float[] b = render(s, 0.4);
    s.allOff();                // app goes to the background mid-note
    float[] c = render(s, 0.1);
    float[] all = new float[a.length + b.length + c.length];
    System.arraycopy(a, 0, all, 0, a.length);
    System.arraycopy(b, 0, all, a.length, b.length);
    System.arraycopy(c, 0, all, a.length + b.length, c.length);
    // A click is a big jump between two neighbouring samples; a smooth middle C never moves this fast.
    assertTrue("step " + biggestStep(all), biggestStep(all) < 0.12f);
    assertTrue(s.silent());
    assertEquals(0f, c[c.length - 1], 0f);
  }

  @Test public void theNoteIsAtTheRightPitch() {
    Synth s = new Synth(RATE);
    s.noteOn(69, false); // A above middle C
    float[] a = render(s, 0.5);
    double at = strength(a, 440);
    assertTrue(at > 4 * strength(a, 415.3));
    assertTrue(at > 4 * strength(a, 466.2));
    assertTrue("has overtones, not a bare beep", strength(a, 880.5) > at * 0.1);
  }

  @Test public void manyNotesAtOnceStayInRange() {
    Synth s = new Synth(RATE);
    for (int n = 60; n < 60 + Synth.VOICES; n++) s.noteOn(n, false);
    float[] a = render(s, 0.5);
    assertTrue(peak(a, 0, a.length) <= 1f);
  }

  @Test public void mashingMoreKeysThanVoicesStaysSmooth() {
    Synth s = new Synth(RATE);
    float[] all = new float[0];
    for (int i = 0; i < 30; i++) {
      s.noteOn(60 + i % 14, false);
      float[] a = render(s, 0.03);
      float[] joined = new float[all.length + a.length];
      System.arraycopy(all, 0, joined, 0, all.length);
      System.arraycopy(a, 0, joined, all.length, a.length);
      all = joined;
    }
    assertTrue(peak(all, 0, all.length) <= 1f);
    assertTrue("step " + biggestStep(all), biggestStep(all) < 0.25f);
    assertFalse(s.silent());
  }

  @Test public void theMissSoundIsShortLowAndQuieterThanANote() {
    Synth s = new Synth(RATE);
    s.noteOn(48, true);
    float[] miss = render(s, 2);
    assertTrue("gone within a second", s.silent() && peak(miss, RATE, miss.length) == 0f);
    assertTrue(peak(miss, 0, miss.length) > 0.1f);
    Synth t = new Synth(RATE);
    t.noteOn(60, false);
    float[] note = render(t, 2);
    assertTrue(peak(miss, 0, miss.length) < peak(note, 0, note.length));
    assertTrue("step " + biggestStep(miss), biggestStep(miss) < 0.05f);
  }

  @Test public void theLimiterIsTransparentAtNormalLevelsAndBoundedAboveThem() {
    assertEquals(0.5f, Synth.limit(0.5f), 0f);
    assertEquals(-0.3f, Synth.limit(-0.3f), 0f);
    assertEquals(1f, Synth.limit(5f), 1e-6f);
    assertEquals(-1f, Synth.limit(-5f), 1e-6f);
    assertTrue(Synth.limit(0.9f) < 0.9f && Synth.limit(0.9f) > 0.6f);
  }

  private static float[][] renderStereo(Synth s, double seconds) {
    int total = (int) (seconds * RATE), block = 192;
    float[] left = new float[total], right = new float[total], buf = new float[block * 2];
    for (int at = 0; at < total; at += block) {
      int n = Math.min(block, total - at);
      s.renderStereo(buf, n);
      for (int i = 0; i < n; i++) {
        left[at + i] = buf[i * 2];
        right[at + i] = buf[i * 2 + 1];
      }
    }
    return new float[][]{left, right};
  }

  private static double energy(float[] a) {
    double sum = 0;
    for (float x : a) sum += (double) x * x;
    return sum;
  }

  @Test public void stereoPanningPlacesLowNotesLeftAndHighNotesRight() {
    Synth low = new Synth(RATE);
    low.noteOn(40, Synth.Kind.PIANO);
    float[][] lrLow = renderStereo(low, 0.25);
    assertTrue("low note leans left", energy(lrLow[0]) > energy(lrLow[1]) * 1.4);

    Synth high = new Synth(RATE);
    high.noteOn(84, Synth.Kind.PIANO);
    float[][] lrHigh = renderStereo(high, 0.25);
    assertTrue("high note leans right", energy(lrHigh[1]) > energy(lrHigh[0]) * 1.4);
  }

  @Test public void hallReverbAddsSubtleStereoDecorrelationAndDecaysToSilence() {
    Synth s = new Synth(RATE);
    s.noteOn(60, Synth.Kind.PIANO);
    float[][] lr = renderStereo(s, 9.0);
    double diff = 0;
    for (int i = 0; i < RATE; i++) {
      double d = lr[0][i] - lr[1][i];
      diff += d * d;
    }
    assertTrue("stereo channels differ from hall reflections", diff > 1e-3);
    assertTrue("reverb settles cleanly to silence", s.silent());
    assertEquals(0f, lr[0][lr[0].length - 1], 0f);
    assertEquals(0f, lr[1][lr[1].length - 1], 0f);
  }

  @Test public void repeatedChimesAndNotesDoNotBuildAnEndlessTail() {
    Synth synth = new Synth(RATE);
    float[] samples = new float[480 * 2];
    double middle = 0, finish = 0;
    for (int block = 0; block < 6000; block++) {
      if (block % 20 == 0) synth.noteOn(60 + (block / 20) % 8, Synth.Kind.PIANO);
      if (block % 100 == 0) synth.noteOn(84, Synth.Kind.CHIME);
      synth.renderStereo(samples, 480);
      for (float value : samples) {
        assertTrue(Math.abs(value) <= 1f);
        if (block >= 2000 && block < 3000) middle += value * value;
        if (block >= 5000) finish += value * value;
      }
    }
    assertTrue(middle > 0 && finish < middle * 1.15);
    for (int block = 0; block < 1000; block++) synth.renderStereo(samples, 480);
    assertTrue(synth.silent());
  }

  @Test public void expressiveTimbresAreClickFreeBoundedAndFinishCleanly() {
    Synth.Kind[] kinds = {
        Synth.Kind.WOODBLOCK, Synth.Kind.CHIME, Synth.Kind.UI_TICK, Synth.Kind.HAND_NUDGE
    };
    int[] pitches = {84, 72, 76, 52};
    double[] lengths = {1.0, 5.0, 1.0, 1.0};
    for (int i = 0; i < kinds.length; i++) {
      Synth s = new Synth(RATE);
      s.noteOn(pitches[i], kinds[i]);
      float[][] lr = renderStereo(s, lengths[i]);
      float pk = Math.max(peak(lr[0], 0, lr[0].length), peak(lr[1], 0, lr[1].length));
      float step = Math.max(biggestStep(lr[0]), biggestStep(lr[1]));
      assertTrue(kinds[i] + " is audible", pk > 0.03f);
      assertTrue(kinds[i] + " stays bounded", pk <= 1f);
      assertTrue(kinds[i] + " step " + step, step < 0.25f);
      assertTrue(kinds[i] + " finishes cleanly", s.silent());
    }
  }

  private static double rms(float[] a, int from, int to) {
    double sum = 0;
    for (int i = from; i < to; i++) sum += (double) a[i] * a[i];
    return Math.sqrt(sum / Math.max(1, to - from));
  }

  @Test public void velocityScalesLoudnessMonotonicallyWithoutClippingAtMax() {
    int[] velocities = {20, 64, 96, 127};
    float prevPeak = 0f;
    double prevRms = 0;
    float firstPeak = 0f, maxPeak = 0f;
    for (int vel : velocities) {
      Synth s = new Synth(RATE);
      s.noteOn(60, vel);
      float[][] lr = renderStereo(s, 0.25);
      float pk = Math.max(peak(lr[0], 0, lr[0].length), peak(lr[1], 0, lr[1].length));
      double r = rms(lr[0], 0, lr[0].length);
      float step = Math.max(biggestStep(lr[0]), biggestStep(lr[1]));
      assertTrue("vel " + vel + " audible", pk > 0.01f);
      assertTrue("vel " + vel + " louder than previous (" + pk + " vs " + prevPeak + ")", pk > prevPeak);
      assertTrue("vel " + vel + " higher RMS than previous (" + r + " vs " + prevRms + ")", r > prevRms);
      assertTrue("vel " + vel + " click-free onset (step " + step + ")", step < 0.15f);
      if (vel == 20) firstPeak = pk;
      if (vel == 127) {
        maxPeak = pk;
        // A single velocity-127 strike should stay cleanly below the soft limiter knee (0.6).
        assertTrue("vel 127 unclipped stereo peak " + pk, pk < 0.6f);
      }
      prevPeak = pk;
      prevRms = r;
    }
    assertTrue("wide dynamic range (" + maxPeak + " vs " + firstPeak + ")", maxPeak > firstPeak * 3.0f);

    // Even a full 12-voice fortissimo chord stays bounded and out-of-range velocities clamp safely.
    Synth chord = new Synth(RATE);
    for (int n = 48; n < 48 + Synth.VOICES; n++) chord.noteOn(n, 127);
    float[][] lrChord = renderStereo(chord, 0.2);
    assertTrue(peak(lrChord[0], 0, lrChord[0].length) <= 1f);
    assertTrue(peak(lrChord[1], 0, lrChord[1].length) <= 1f);

    Synth clamped = new Synth(RATE);
    clamped.noteOn(60, 0);
    clamped.noteOn(64, 200);
    float[] a = render(clamped, 0.1);
    assertTrue(peak(a, 0, a.length) > 0.01f && peak(a, 0, a.length) <= 1f);
  }

  @Test public void softStrikesAreWarmerWithLessUpperHarmonicEnergy() {
    Synth soft = new Synth(RATE);
    soft.noteOn(69, 25); // A4 = 440 Hz
    float[] softAudio = render(soft, 0.35);

    Synth loud = new Synth(RATE);
    loud.noteOn(69, 127);
    float[] loudAudio = render(loud, 0.35);

    // Account for string stiffness stretching f_k = k * f0 * sqrt(1 + 0.0003 * k^2).
    double f1 = 440.0 * Math.sqrt(1.0003);
    double f2 = 2 * 440.0 * Math.sqrt(1.0012);
    double f3 = 3 * 440.0 * Math.sqrt(1.0027);
    double f4 = 4 * 440.0 * Math.sqrt(1.0048);

    double softF1 = strength(softAudio, f1), loudF1 = strength(loudAudio, f1);
    double softH2 = strength(softAudio, f2) / softF1, loudH2 = strength(loudAudio, f2) / loudF1;
    double softH3 = strength(softAudio, f3) / softF1, loudH3 = strength(loudAudio, f3) / loudF1;
    double softH4 = strength(softAudio, f4) / softF1, loudH4 = strength(loudAudio, f4) / loudF1;

    assertTrue("2nd harmonic ratio brighter at ff (" + loudH2 + " vs " + softH2 + ")", loudH2 > softH2 * 2.0);
    assertTrue("3rd harmonic ratio much brighter at ff (" + loudH3 + " vs " + softH3 + ")", loudH3 > softH3 * 4.0);
    assertTrue("4th harmonic ratio dramatically brighter at ff (" + loudH4 + " vs " + softH4 + ")", loudH4 > softH4 * 8.0);
  }

  @Test public void keyReleaseDampsSmoothlyWithoutClicking() {
    Synth damped = new Synth(RATE);
    damped.noteOn(60, 100);
    float[] before = render(damped, 0.15);
    damped.noteOff(60);
    float[] after = render(damped, 1.5);

    Synth held = new Synth(RATE);
    held.noteOn(60, 100);
    render(held, 0.15);
    float[] heldAfter = render(held, 1.5);

    float[] joined = new float[before.length + after.length];
    System.arraycopy(before, 0, joined, 0, before.length);
    System.arraycopy(after, 0, joined, before.length, after.length);
    assertTrue("click-free release step " + biggestStep(joined), biggestStep(joined) < 0.12f);

    // 250..400 ms after release the damped note has died away while the held note is still singing.
    float dampedTail = peak(after, RATE / 4, RATE * 2 / 5);
    float heldTail = peak(heldAfter, RATE / 4, RATE * 2 / 5);
    assertTrue("held note still ringing (" + heldTail + ")", heldTail > 0.05f);
    assertTrue("damped note quieted (" + dampedTail + " vs " + heldTail + ")", dampedTail < heldTail * 0.15f);
    assertTrue("damped voice and reverb finish cleanly", damped.silent());
    assertFalse("held note is still ringing", held.silent());
  }

  @Test public void sustainPedalHoldsReleasedKeysAndDampsWhenLifted() {
    Synth s = new Synth(RATE);
    Synth ref = new Synth(RATE);
    s.sustain(true);
    s.noteOn(60, 100);
    ref.noteOn(60, 100);
    float[] a = render(s, 0.1);
    render(ref, 0.1);

    // Releasing C4 while sustain is down keeps it ringing identically to an unreleased note.
    s.noteOff(60);
    float[] sustained = render(s, 0.5);
    float[] unreleased = render(ref, 0.5);
    assertEquals("pedal holds released key at full natural sustain",
        energy(unreleased), energy(sustained), energy(unreleased) * 0.02);

    // Press and hold E4 while pedal is still down, then lift the pedal: C4 damps while held E4 keeps ringing.
    s.noteOn(64, 100);
    float[] both = render(s, 0.1);
    s.sustain(false);
    float[] afterPedalUp = render(s, 0.6);

    float[] tail = new float[RATE * 3 / 10];
    System.arraycopy(afterPedalUp, RATE / 4, tail, 0, tail.length);
    double c4 = strength(tail, 261.63);
    double e4 = strength(tail, 329.63);
    assertTrue("held E4 keeps ringing after pedal lifts (" + e4 + ")", e4 > 0.01);
    assertTrue("released C4 damped after pedal lifts (" + c4 + " vs " + e4 + ")", c4 < e4 * 0.15);

    // Finally release E4: everything damps smoothly to silence without clicks.
    s.noteOff(64);
    float[] finish = render(s, 1.5);
    assertTrue("all voices finish cleanly after final release", s.silent());

    int total = a.length + sustained.length + both.length + afterPedalUp.length + finish.length;
    float[] all = new float[total];
    int pos = 0;
    for (float[] chunk : new float[][]{a, sustained, both, afterPedalUp, finish}) {
      System.arraycopy(chunk, 0, all, pos, chunk.length);
      pos += chunk.length;
    }
    assertTrue("click-free across pedal hold and lift (step " + biggestStep(all) + ")", biggestStep(all) < 0.15f);
  }

  @Test public void restrikingASustainedKeyKeepsTheNewHeldVoiceWhenPedalLifts() {
    Synth s = new Synth(RATE);
    s.sustain(true);
    s.noteOn(60, 100);
    render(s, 0.1);
    s.noteOff(60);
    render(s, 0.1);
    // Re-strike C4 and hold the key down as the pedal lifts: the new strike must stay ringing.
    s.noteOn(60, 100);
    render(s, 0.1);
    s.sustain(false);
    float[] tail = render(s, 0.4);
    assertTrue("re-struck held key keeps ringing after pedal lift", peak(tail, RATE / 4, tail.length) > 0.04f);
  }

  @Test public void allOffClearsSustainPedalState() {
    Synth s = new Synth(RATE);
    s.sustain(true);
    assertTrue(s.isSustaining());
    s.noteOn(60, 100);
    s.noteOff(60);
    s.allOff();
    render(s, 0.1);
    assertFalse("allOff clears sustain pedal", s.isSustaining());
    assertTrue("allOff silences synth", s.silent());

    // Subsequent release damps normally instead of remaining stuck sustained.
    s.noteOn(60, 100);
    render(s, 0.1);
    s.noteOff(60);
    render(s, 1.5);
    assertTrue("subsequent noteOff damps cleanly", s.silent());
  }
}
