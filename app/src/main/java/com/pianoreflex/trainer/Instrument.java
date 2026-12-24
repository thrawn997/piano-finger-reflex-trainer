package com.pianoreflex.trainer;

import java.io.IOException;
import java.util.List;

/**
 * A recorded instrument: which recording is played for a key, and how fast. {@code tools/make_sounds.py} makes the lists
 * and the packed recordings there are. Nothing here is changed once it has been read, so every thread may play it.
 */
final class Instrument {
  /** A recording of one key, played for the keys around it as well. */
  static final class Take {
    final short[] samples;
    /** How many of its samples make a second for its own key. */
    final double rate;
    final int key;
    /** What to make of its samples, which use all the room there is, for it to be as loud as the others. */
    final double gain;
    /** Where the part begins that is played over and over, or -1, and how fast that dies away: what is left after a second. */
    final int loop;
    final double left;

    Take(short[] samples, double rate, int key, double gain, int loop, double left) {
      this.samples = samples;
      this.rate = rate;
      this.key = key;
      this.gain = gain;
      this.loop = loop;
      this.left = left;
    }

    /** How many of its samples go by in one of {@code rate} a second, for the key {@code midi} to be heard. */
    double pace(int midi, int rate) { return this.rate / rate * Math.pow(2, (midi - key) / 12.0); }
  }

  private final Take[] takes = new Take[128];

  private Instrument() {}

  /** What to play for a key, or null where there is nothing. */
  Take take(int midi) { return midi >= 0 && midi < takes.length ? takes[midi] : null; }

  /** The {@code list} says what is what in what was {@code packed}: see tools/make_sounds.py. */
  static Instrument read(List<String> list, byte[] packed) throws IOException {
    Instrument made = new Instrument();
    int rate = 0;
    for (String line : list) {
      if (line.isEmpty()) continue;
      if (rate == 0) {
        rate = Integer.parseInt(line);
        continue;
      }
      String[] of = line.split("\t");
      if (of.length != 9) throw new IOException("not a recording: " + line);
      double higher = Double.parseDouble(of[3]), louder = Double.parseDouble(of[4]), dies = Double.parseDouble(of[7]);
      Take take = new Take(new Packed(packed, Integer.parseInt(of[8])).samples(Integer.parseInt(of[5])), rate * Math.pow(2, higher / 1200),
          Integer.parseInt(of[0]), Math.pow(10, louder / 20) / 32768, Integer.parseInt(of[6]), Math.pow(10, -dies / 20));
      for (int key = Integer.parseInt(of[1]); key <= Integer.parseInt(of[2]); key++) made.takes[key] = take;
    }
    return made;
  }

  /**
   * Samples in blocks. In each a sample is foretold from a few before it, and what is written down is what that missed, in
   * as few bits as it takes: as many noughts as a power of two goes into it, a one, and what is left over.
   */
  private static final class Packed {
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
}
