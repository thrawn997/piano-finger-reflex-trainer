package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class BleMidiTest {
  /** The notes in a packet as "note/velocity" pairs. */
  private static String notes(int... bytes) {
    byte[] packet = new byte[bytes.length];
    for (int i = 0; i < bytes.length; i++) packet[i] = (byte) bytes[i];
    List<String> out = new ArrayList<>();
    BleMidi.parse(packet, packet.length, (note, velocity) -> out.add(note + "/" + velocity));
    return String.join(" ", out);
  }

  private static final int HEADER = 0x80, TIME = 0x85;

  /** The notes in a packet as "note@reading" pairs, then the reading of the packet's last message. */
  private static String timed(int... bytes) {
    byte[] packet = new byte[bytes.length];
    for (int i = 0; i < bytes.length; i++) packet[i] = (byte) bytes[i];
    List<String> out = new ArrayList<>();
    int last = BleMidi.parseTimed(packet, packet.length, (note, velocity, stamp) -> out.add(note + "@" + stamp));
    out.add("last " + last);
    return String.join(" ", out);
  }

  @Test public void eachNoteCarriesTheKeyboardsClockReading() {
    assertEquals("upper bits from the header, lower from the message", "60@133 last 133", timed(0x81, 0x85, 0x90, 60, 100));
    assertEquals("two notes 7 ms apart, then a release 2 ms later", "60@5 64@12 last 14",
        timed(HEADER, 0x85, 0x90, 60, 100, 0x8C, 0x90, 64, 90, 0x8E, 0x80, 60, 0));
    assertEquals("running status without a timestamp shares the last reading", "60@5 64@5 last 5", timed(HEADER, 0x85, 0x90, 60, 100, 64, 90));
    assertEquals("lower bits going backwards mean the upper part moved on", "60@126 64@130 last 130",
        timed(HEADER, 0xFE, 0x90, 60, 100, 0x82, 0x90, 64, 90));
    assertEquals("a clock tick in the middle keeps the note's own reading", "60@5 last 9", timed(HEADER, 0x85, 0x90, 60, 0x89, 0xF8, 100));
    assertEquals("nothing to read", "last -1", timed(HEADER));
  }

  @Test public void howLongBeforeTheEndOfItsPacketANoteWasPlayed() {
    assertEquals(7, BleMidi.earlier(5, 12));
    assertEquals(0, BleMidi.earlier(12, 12));
    assertEquals("the clock counts to 8192 and starts again", 6, BleMidi.earlier(8190, 4));
    assertEquals("too far apart to have shared a radio slot", 0, BleMidi.earlier(5, 5 + BleMidi.MAX_SPREAD_MS + 1));
    assertEquals("a later reading than the last message makes no sense", 0, BleMidi.earlier(12, 5));
    assertEquals("no reading", 0, BleMidi.earlier(-1, 12));
    assertEquals(0, BleMidi.earlier(5, -1));
  }

  @Test public void oneNoteOn() {
    assertEquals("60/100", notes(HEADER, TIME, 0x90, 60, 100));
    assertEquals("any channel counts", "72/1", notes(HEADER, TIME, 0x93, 72, 1));
  }

  @Test public void releasesAreNotPresses() {
    assertEquals("", notes(HEADER, TIME, 0x80, 60, 64));
    assertEquals("a note-on at velocity 0 is a release", "", notes(HEADER, TIME, 0x90, 60, 0));
  }

  @Test public void severalMessagesInOnePacket() {
    assertEquals("60/100 64/90", notes(HEADER, TIME, 0x90, 60, 100, TIME, 0x90, 64, 90));
    assertEquals("a release in between", "60/100 62/80", notes(HEADER, TIME, 0x90, 60, 100, TIME, 0x80, 60, 0, TIME, 0x90, 62, 80));
  }

  @Test public void runningStatusWithAndWithoutATimestamp() {
    assertEquals("60/100 64/90", notes(HEADER, TIME, 0x90, 60, 100, 64, 90));
    assertEquals("60/100 64/90", notes(HEADER, TIME, 0x90, 60, 100, TIME, 64, 90));
    assertEquals("a chord, the last key released", "60/100 64/90", notes(HEADER, TIME, 0x90, 60, 100, 64, 90, 67, 0));
  }

  @Test public void aTimestampThatLooksLikeANoteOnIsStillATimestamp() {
    assertEquals("60/100", notes(HEADER, 0x90, 0x90, 60, 100));
    assertEquals("60/100 61/99", notes(0xBF, 0x90, 0x90, 60, 100, 0x91, 61, 99));
  }

  @Test public void otherMessagesAreSteppedOver() {
    assertEquals("program change has one data byte", "60/100", notes(HEADER, TIME, 0xC0, 5, TIME, 0x90, 60, 100));
    assertEquals("controller, then a note", "60/100", notes(HEADER, TIME, 0xB0, 64, 127, TIME, 0x90, 60, 100));
    assertEquals("pitch bend data is not a note", "", notes(HEADER, TIME, 0xE0, 60, 100));
    assertEquals("sysex", "60/100", notes(HEADER, TIME, 0xF0, 1, 2, 3, TIME, 0xF7, TIME, 0x90, 60, 100));
  }

  @Test public void aClockTickInsideANoteDoesNotBreakIt() {
    assertEquals("60/100", notes(HEADER, TIME, 0x90, 60, TIME, 0xF8, 100));
    assertEquals("60/100 64/90", notes(HEADER, TIME, 0x90, 60, 100, TIME, 0xFE, 64, 90));
  }

  @Test public void brokenPacketsAreIgnored() {
    assertEquals("", notes());
    assertEquals("", notes(HEADER, TIME));
    assertEquals("no header", "", notes(0x10, TIME, 0x90, 60, 100));
    assertEquals("cut off mid-note", "", notes(HEADER, TIME, 0x90, 60));
    assertEquals("data with no status", "", notes(HEADER, TIME, 60, 100));
  }

  /** All key and sustain events in one packet in exact arrival order. */
  private static String events(int... bytes) {
    byte[] packet = new byte[bytes.length];
    for (int i = 0; i < bytes.length; i++) packet[i] = (byte) bytes[i];
    List<String> out = new ArrayList<>();
    int last = BleMidi.parseKeys(packet, packet.length,
        (note, velocity, stamp) -> out.add((velocity == 0 ? "off:" : "on:") + note + "/" + velocity + "@" + stamp),
        (down, stamp) -> out.add("sus:" + (down ? "down" : "up") + "@" + stamp));
    out.add("last " + last);
    return String.join(" ", out);
  }

  @Test public void sustainPedalControlChangeParsesThresholdAndAnyChannel() {
    assertEquals("CC 64 at 127 is sustain down", "sus:down@5 last 5",
        events(HEADER, TIME, 0xB0, 64, 127));
    assertEquals("CC 64 at exact threshold 64 is sustain down", "sus:down@5 last 5",
        events(HEADER, TIME, 0xB4, 64, 64));
    assertEquals("CC 64 at 63 is sustain up", "sus:up@5 last 5",
        events(HEADER, TIME, 0xBF, 64, 63));
    assertEquals("CC 64 at 0 is sustain up", "sus:up@5 last 5",
        events(HEADER, TIME, 0xB0, 64, 0));
    assertEquals("other CCs are ignored", "last 5",
        events(HEADER, TIME, 0xB0, 1, 127, TIME, 0xB0, 7, 100, TIME, 0xB0, 67, 127));
  }

  @Test public void sustainPedalAndNotesPreservePacketOrderAndRunningStatus() {
    assertEquals("interleaved pedal and notes keep exact order",
        "sus:down@5 on:60/95@8 off:60/0@12 sus:up@15 last 15",
        events(HEADER, 0x85, 0xB0, 64, 127, 0x88, 0x90, 60, 95, 0x8C, 0x80, 60, 64, 0x8F, 0xB0, 64, 0));
    assertEquals("running status on CC without repeated timestamp",
        "sus:down@5 sus:up@5 last 5",
        events(HEADER, TIME, 0xB0, 64, 127, 64, 0));
    assertEquals("running status on CC with timestamp and non-64 CC in between",
        "sus:down@5 sus:up@14 last 14",
        events(HEADER, 0x85, 0xB0, 64, 127, 0x89, 1, 80, 0x8E, 64, 0));
    assertEquals("clock tick inside CC 64 keeps its timestamp",
        "sus:down@5 last 9",
        events(HEADER, 0x85, 0xB0, 64, 0x89, 0xF8, 127));
  }
}
