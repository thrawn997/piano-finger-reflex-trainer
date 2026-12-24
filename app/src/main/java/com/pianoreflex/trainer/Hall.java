package com.pianoreflex.trainer;

import java.util.Arrays;

/**
 * The hall everything is heard in. What goes in is first spread out in time, and then goes round twelve delays of different
 * lengths that feed each other, losing a little every time and the treble soonest: so many echoes, so close together, that
 * they are heard as one even tail. The left ear hears half of the delays and the right ear the others.
 *
 * What comes out has as much energy as what went in. Nothing is allocated here once it is made.
 */
final class Hall {
  /** How long until a thousandth is left, in seconds: of the bass and the middle, and of the treble. */
  static final double LOW_S = 1.9, HIGH_S = .75;
  /** From here on up it is the treble that goes sooner. */
  private static final double TREBLE_HZ = 3200;
  private static final double[] LONG_MS = {19.3, 23.9, 28.1, 31.7, 36.1, 41.3, 45.7, 50.9, 56.3, 61.9, 67.1, 73.7};
  private static final double[] SPREAD_MS = {4.77, 3.59, 12.73, 9.31};
  private static final float SPREAD = .62f, NEAR = .87f, FAR = .49f;
  /** So quiet that it is nothing. Left alone, such numbers would slow the processor down a hundred times. */
  private static final float NOTHING = 1e-15f;

  private final float[][] lines = new float[LONG_MS.length][];
  private final int[] at = new int[LONG_MS.length];
  private final float[] keep = new float[LONG_MS.length], dull = new float[LONG_MS.length], kept = new float[LONG_MS.length];
  private final float[] out = new float[LONG_MS.length];
  private final Spread[] left = new Spread[SPREAD_MS.length], right = new Spread[SPREAD_MS.length];
  private final float level;
  /** What is heard, of the last thing that was put in. */
  float l, r;

  Hall(int rate) {
    double energy = 0;
    for (int i = 0; i < lines.length; i++) {
      // Lengths with no common measure: no echo falls on another.
      int length = prime((int) Math.round(LONG_MS[i] / 1000 * rate));
      lines[i] = new float[length];
      double seconds = length / (double) rate, low = Math.pow(10, -3 * seconds / LOW_S), high = Math.pow(10, -3 * seconds / HIGH_S);
      // A filter that lets the bass by and passes high / low of what is well above the edge.
      double ratio = high / low, edge = Math.cos(2 * Math.PI * Math.min(.45, TREBLE_HZ * 2 / rate));
      double a = (1 - ratio * ratio * edge) / Math.max(1e-9, 1 - ratio * ratio);
      dull[i] = (float) Math.max(0, Math.min(.95, a - Math.sqrt(Math.max(0, a * a - 1))));
      keep[i] = (float) low;
      energy += low * low / (1 - low * low) / lines.length;
    }
    level = (float) (1 / Math.sqrt(energy * lines.length / 2));
    for (int i = 0; i < SPREAD_MS.length; i++) {
      left[i] = new Spread(prime((int) Math.round(SPREAD_MS[i] / 1000 * rate)));
      right[i] = new Spread(prime((int) Math.round(SPREAD_MS[i] * 1.09 / 1000 * rate)));
    }
  }

  /** Puts in the next of both ears, and has what is heard of it all in {@link #l} and {@link #r}. */
  void next(float inL, float inR) {
    for (int i = 0; i < left.length; i++) {
      inL = left[i].next(inL);
      inR = right[i].next(inR);
    }
    // In a hall no sound stays on the side it came from.
    float near = NEAR * inL + FAR * inR, far = FAR * inL + NEAR * inR, sum = 0;
    for (int i = 0; i < lines.length; i++) {
      float x = lines[i][at[i]];
      x = kept[i] = x + (kept[i] - x) * dull[i];
      x *= keep[i];
      out[i] = x;
      sum += x;
    }
    sum *= 2f / lines.length;
    float toL = 0, toR = 0;
    for (int i = 0; i < lines.length; i++) {
      // Every delay is fed by all the others: a mirror, which loses nothing.
      float x = out[i] - sum + ((i & 1) == 0 ? near : far);
      lines[i][at[i]] = x < NOTHING && x > -NOTHING ? 0f : x;
      if (++at[i] == lines[i].length) at[i] = 0;
      float heard = (i & 2) == 0 ? out[i] : -out[i];
      if ((i & 1) == 0) toL += heard; else toR += heard;
    }
    l = toL * level;
    r = toR * level;
  }

  void clear() {
    for (float[] line : lines) Arrays.fill(line, 0f);
    Arrays.fill(kept, 0f);
    for (Spread s : left) Arrays.fill(s.line, 0f);
    for (Spread s : right) Arrays.fill(s.line, 0f);
  }

  private static int prime(int from) {
    for (int n = Math.max(3, from | 1); ; n += 2) {
      boolean is = true;
      for (int d = 3; is && d * d <= n; d += 2) is = n % d != 0;
      if (is) return n;
    }
  }

  /** Spreads a click out in time and leaves every pitch as loud as it was. */
  private static final class Spread {
    final float[] line;
    private int at;

    Spread(int length) { line = new float[length]; }

    float next(float x) {
      float late = line[at], in = x + late * SPREAD;
      line[at] = in < NOTHING && in > -NOTHING ? 0f : in;
      if (++at == line.length) at = 0;
      return late - in * SPREAD;
    }
  }
}
