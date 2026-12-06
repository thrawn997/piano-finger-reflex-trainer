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
}
