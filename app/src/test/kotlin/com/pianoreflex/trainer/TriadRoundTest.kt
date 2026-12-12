package com.pianoreflex.trainer

import org.junit.Assert.*
import org.junit.Test

class TriadRoundTest {
  @Test fun bothMidiReleaseEncodingsAndRunningStatusReachTheDrillOnly() {
    val packet = byteArrayOf(0x80.toByte(), 0x80.toByte(), 0x90.toByte(), 60, 90, 64, 70, 60, 0,
      0x86.toByte(), 0x80.toByte(), 64, 35)
    val events = mutableListOf<Pair<Int, Int>>()
    BleMidi.parseKeys(packet, packet.size) { n, v, _ -> events.add(n to v) }
    assertEquals(listOf(60 to 90, 64 to 70, 60 to 0, 64 to 0), events)
    events.clear()
    BleMidi.parse(packet, packet.size) { n, v -> events.add(n to v) }
    assertEquals(listOf(60 to 90, 64 to 70), events)
  }

  @Test fun sixRootPositionChordsAndTheLastStrikeSetsTheReactionTime() {
    val round = TriadRound(60, 100)
    val seen = mutableSetOf<TriadRound.Chord>()
    repeat(6) { index ->
      val chord = round.chord
      assertTrue(seen.add(chord))
      assertTrue(chord.keys.all { it in 60..72 })
      assertEquals(if (chord.minor) 3 else 4, chord.keys[1] - chord.root)
      assertEquals(7, chord.keys.last() - chord.root)
      val start = index * 2000L
      val (a, b, c) = chord.keys
      round.key(c, true, start + 300)
      round.key(a, true, start + 320)
      round.key(b, true, start + 300 + TriadRound.WINDOW_MS)
      assertNull(round.key(b, false, start + 1400))
      assertNull(round.key(a, false, start + 1420))
      val answer = round.key(c, false, start + 1450)!!
      assertEquals(TriadRound.Verdict.RIGHT, answer.verdict)
      assertEquals(200 + TriadRound.WINDOW_MS, answer.reactionMs)
      round.advance(answer, start + 2100)
    }
    assertTrue(round.finished)
    assertEquals(6, round.firstTry)
  }

  @Test fun aFourthKeyASeparatedArpeggioAndASlowRollAllRetryTheSameChord() {
    val r = TriadRound(48, 0)
    val chord = r.chord
    val (a, b, c) = chord.keys
    fun attempt(extra: Boolean, apart: Boolean, gap: Long): TriadRound.Answer {
      r.key(a, true, 200)
      r.key(b, true, 210)
      if (apart) r.key(a, false, 215)
      r.key(c, true, 200 + gap)
      if (extra) r.key(80, true, 201 + gap)
      if (!apart) r.key(a, false, 600)
      if (extra) r.key(80, false, 601)
      r.key(c, false, 603)
      return r.key(b, false, 605)!!.also { r.advance(it, 0) }
    }
    assertEquals(TriadRound.Verdict.EXTRA, attempt(true, false, 20).verdict)
    assertEquals(TriadRound.Verdict.APART, attempt(false, true, 20).verdict)
    assertEquals(TriadRound.Verdict.APART, attempt(false, false, TriadRound.WINDOW_MS + 1).verdict)
    assertEquals(chord, r.chord)
    assertEquals(TriadRound.Verdict.RIGHT, attempt(false, false, 20).verdict)
    assertEquals(1, r.done)
    assertEquals(0, r.firstTry)
  }
}
