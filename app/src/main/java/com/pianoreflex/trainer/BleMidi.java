package com.pianoreflex.trainer;

/**
 * Reads the Bluetooth MIDI packet format: a header byte, then MIDI messages that are each
 * introduced by a timestamp byte. Messages of the same kind may follow one another without
 * repeating the status byte (running status), with or without a timestamp in between.
 */
final class BleMidi {
  interface NoteSink { void noteOn(int note, int velocity); }

  private BleMidi() {}

  /** Reports every note-on in one packet. A note-on with velocity 0 is a release and is skipped. */
  static void parse(byte[] packet, int length, NoteSink sink) {
    if (packet == null || length < 3 || (packet[0] & 0x80) == 0) return;
    int status = 0, need = 0, have = 0, first = 0;
    boolean afterTimestamp = false, sysex = false;
    for (int i = 1; i < length; i++) {
      int b = packet[i] & 0xFF;
      if (b >= 0x80) {
        // Between messages a byte with the top bit set is a timestamp; right after one, it is a status.
        if (!afterTimestamp) { afterTimestamp = true; continue; }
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
        if (need == 2 && have == 0) { first = b; have = 1; continue; }
        have = 0;
        if ((status & 0xF0) == 0x90 && need == 2 && b > 0) sink.noteOn(first, b);
      }
    }
  }
}
