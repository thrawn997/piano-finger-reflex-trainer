package com.pianoreflex.trainer;

import java.io.IOException;

/**
 * Samples in blocks. In each a sample is foretold from a few before it, and what is written down is what that missed, in
 * as few bits as it takes: as many noughts as a power of two goes into it, a one, and what is left over.
 */
final class Packed {
  private static final int BLOCK = 1024, PART = 256, WORD = 14;
  private final byte[] bytes;
  private int next;
  /** The bits in hand, the first of them the highest. */
  private long bits;
  private int have;

  Packed(byte[] bytes, int from) {
    this.bytes = bytes;
    next = from;
  }

  private void fetch() {
    while (have <= 56) {
      // Past the end there are only ones, which say nothing and end.
      bits |= (next < bytes.length ? bytes[next] & 0xffL : 0xffL) << 56 - have;
      next++;
      have += 8;
    }
  }

  private int take(int count) {
    if (count == 0) return 0;
    fetch();
    int got = (int) (bits >>> 64 - count);
    bits <<= count;
    have -= count;
    return got;
  }

  private int noughts() {
    int all = 0;
    while (true) {
      fetch();
      int here = Long.numberOfLeadingZeros(bits);
      if (here < have) {
        bits <<= here + 1;
        have -= here + 1;
        return all + here;
      }
      all += have;
      bits = 0;
      have = 0;
    }
  }

  short[] samples(int count) throws IOException {
    if (next < 0 || next >= bytes.length || count < 0) throw new IOException("a recording is missing");
    short[] out = new short[count];
    int[] of = new int[32];
    for (int from = 0; from < count; from += BLOCK) {
      int shift = take(4), order = take(5), scale = take(4), spare = 0;
      for (int j = 0; j < order; j++) of[j] = take(WORD) << 32 - WORD >> 32 - WORD;
      long half = 1L << scale + shift >> 1;
      for (int i = from; i < Math.min(count, from + BLOCK); i++) {
        if ((i - from) % PART == 0) spare = take(4);
        long said = half;
        for (int j = 0; j < order && j < i; j++) said += (long) of[j] * out[i - 1 - j];
        int missed = noughts() << spare | take(spare);
        out[i] = (short) ((missed >>> 1 ^ -(missed & 1)) + (int) (said >> scale + shift) << shift);
      }
    }
    return out;
  }
}
