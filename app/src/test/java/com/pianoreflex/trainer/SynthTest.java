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
}
