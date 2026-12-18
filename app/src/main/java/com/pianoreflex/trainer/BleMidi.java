package com.pianoreflex.trainer;

/**
 * Reads the Bluetooth MIDI packet format: a header byte, then MIDI messages that are each
 * introduced by a timestamp byte. Messages of the same kind may follow one another without
 * repeating the status byte (running status), with or without a timestamp in between.
 */
final class BleMidi {
  /** Standard MIDI damper / sustain pedal controller number. */
  static final int CC_SUSTAIN = 64;

  interface NoteSink { void noteOn(int note, int velocity); }

  /** As {@link NoteSink}, with the keyboard's clock reading for the note: milliseconds, counting to 8192 and round again. */
  interface TimedNoteSink { void noteOn(int note, int velocity, int stamp); }

  /** Receives sustain pedal changes (CC 64: down at >= 64, up at < 64) with the keyboard's clock reading. */
  interface ControlSink { void sustain(boolean down, int stamp); }

  /** Notes further apart than this cannot have waited for the same radio slot, so such a reading is not believed. */
  static final int MAX_SPREAD_MS = 200;

  private BleMidi() {}

  /** Reports every note-on in one packet. A note-on with velocity 0 is a release and is skipped. */
  static void parse(byte[] packet, int length, NoteSink sink) {
    parseTimed(packet, length, (note, velocity, stamp) -> sink.noteOn(note, velocity));
  }

  /**
   * Reports every note-on in one packet with the keyboard's clock reading for it, and returns the
   * reading of the packet's last message, or -1 if it held none. A packet is sent at the next radio
   * slot after its last message, so the readings say how long before that each note was played.
   */
  static int parseTimed(byte[] packet, int length, TimedNoteSink sink) {
    return parseKeys(packet, length, (note, velocity, stamp) -> {
      if (velocity > 0) sink.noteOn(note, velocity, stamp);
    });
  }

  /** The triad drill needs releases too. Both encodings of a release have zero strength here. */
  static int parseKeys(byte[] packet, int length, TimedNoteSink sink) {
    return parseKeys(packet, length, sink, null);
  }

  /**
   * Parses key presses, key releases (velocity 0), and sustain pedal control changes (CC 64) in
   * packet order, returning the keyboard's clock reading of the packet's last message, or -1.
   */
  static int parseKeys(byte[] packet, int length, TimedNoteSink sink, ControlSink control) {
    if (packet == null || length < 3 || (packet[0] & 0x80) == 0) return -1;
    int status = 0, need = 0, have = 0, first = 0;
    // The header carries the upper six bits of the clock once; each message brings the lower seven.
    int high = packet[0] & 0x3F, low = -1, stamp = -1, noteStamp = -1;
    boolean afterTimestamp = false, sysex = false;
    for (int i = 1; i < length; i++) {
      int b = packet[i] & 0xFF;
      if (b >= 0x80) {
        // Between messages a byte with the top bit set is a timestamp; right after one, it is a status.
        if (!afterTimestamp) {
          afterTimestamp = true;
          int lower = b & 0x7F;
          // Lower bits that go backwards mean the upper part has moved on by one since the header.
          if (low >= 0 && lower < low) high = (high + 1) & 0x3F;
          low = lower;
          stamp = (high << 7) | low;
          continue;
        }
        afterTimestamp = false;
        if (b >= 0xF8) continue;                      // real-time: passes through without ending anything
        if (b == 0xF0) { sysex = true; status = 0; continue; }
        sysex = false;
        if (b > 0xF0) { status = 0; continue; }      // end of sysex or system common: nothing we need
        status = b;
        have = 0;
        int kind = b & 0xF0;
        need = kind == 0xC0 || kind == 0xD0 ? 1 : 2;
      } else {
        afterTimestamp = false;
        if (sysex || status == 0) continue;
        if (need == 2 && have == 0) { first = b; have = 1; noteStamp = stamp; continue; }
        have = 0;
        int kind = status & 0xF0;
        if (kind == 0x90 || kind == 0x80) {
          if (sink != null) sink.noteOn(first, kind == 0x80 ? 0 : b, noteStamp);
        } else if (kind == 0xB0 && first == CC_SUSTAIN) {
          if (control != null) control.sustain(b >= 64, noteStamp);
        }
      }
    }
    return stamp;
  }

  /**
   * How many milliseconds before the last message of its packet a note was played, going by the
   * keyboard's clock, or 0 where the readings are missing or cannot be believed.
   */
  static int earlier(int stamp, int last) {
    if (stamp < 0 || last < 0) return 0;
    int ms = (last - stamp) & 0x1FFF;
    return ms <= MAX_SPREAD_MS ? ms : 0;
  }
}
