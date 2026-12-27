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
}
