package com.pianoreflex.trainer

import androidx.xr.runtime.math.Vector3
import org.junit.Assert.*
import org.junit.Test

/**
 * Which hand played a key, read from a round recorded on XR glasses with a real piano. In that round
 * the left hand stayed below middle C and the right hand above it, so the note itself says which hand
 * played; three right notes were played with the hand that was not asked for, on purpose.
 */
class HandAtKeyTest {
  private class Press(val askedRight: Boolean, val midi: Int, val rightKey: Boolean) {
    /** dt, right hand, then x y z of the five fingertips. */
    val moments = mutableListOf<Triple<Int, Boolean, FloatArray>>()
  }

  private val presses: List<Press> = run {
    val all = sortedMapOf<Int, Press>()
    javaClass.getResourceAsStream("/hand-at-key-presses.csv")!!.bufferedReader().useLines { lines ->
      for (line in lines) {
        if (line.startsWith("#") || line.startsWith("press")) continue
        val p = line.split(",")
        all.getOrPut(p[0].toInt()) { Press(p[1] == "R", p[2].toInt(), p[3] == "1") }
          .moments.add(Triple(p[4].toInt(), p[5] == "R", FloatArray(15) { p[6 + it].toFloat() }))
      }
    }
    all.values.toList()
  }

  // The two Cs the guide was lined up on, on the line through the fingertips that played in this recording.
  private val span = KeyboardSpan.measure(
    GuidePoint(48, Vector3(.3046f, -.9131f, 2.8344f)), GuidePoint(72, Vector3(.2435f, -.9122f, 3.1533f)))!!

  private fun judge(press: Press, linedUp: Boolean) = FingerJudge.judge(press.moments.map { (dt, right, xyz) ->
    FingerJudge.Sample(dt, right, FloatArray(5) { xyz[it * 3 + 1] },
      if (linedUp) FloatArray(5) { span.keysFrom(press.midi, xyz[it * 3], xyz[it * 3 + 2]) } else null)
  })

  @Test fun theHandOverTheKeyIsNamedAtEveryPressOfTheRound() {
    assertEquals(24, presses.size)
    for ((number, press) in presses.withIndex()) {
      val verdict = judge(press, linedUp = true)!!
      assertTrue("press $number told by where the hand was", verdict.placed && verdict.handSure)
      assertEquals("press $number of note ${press.midi}", press.midi >= 60, verdict.right)
      // The hand that played had a fingertip within a key of it; the other hand was most of an octave away or more.
      val mine = if (verdict.right) verdict.rightKeys else verdict.leftKeys
      val other = if (verdict.right) verdict.leftKeys else verdict.rightKeys
      assertTrue("press $number: $mine keys", mine < 1f)
      assertTrue("press $number: other hand $other keys", other > 6f)
    }
  }

  @Test fun theThreeNotesPlayedWithTheOtherHandAreCaughtAndNoOtherRightNoteIsBlamed() {
    val blamed = presses.withIndex().filter { (_, press) ->
      val verdict = judge(press, linedUp = true)!!
      press.rightKey && verdict.handSure && verdict.right != press.askedRight
    }.map { it.index }
    // C with the right hand when the left was asked, twice, and A with the left when the right was asked.
    assertEquals(listOf(4, 5, 7), blamed)
    assertEquals(listOf(72, 45, 72), blamed.map { presses[it].midi })
  }

  @Test fun aHandMovingElsewhereNoLongerPassesForTheOneThatPlayed() {
    // B above middle C, played by the right hand as asked while the left hand was on the move an octave and a half away.
    val press = presses[10]
    assertEquals(71, press.midi)
    assertTrue(press.askedRight)
    // Going by the fall of a finger alone, the left hand fell furthest. It was only a guess, and a wrong one.
    val byFall = judge(press, linedUp = false)!!
    assertFalse(byFall.right)
    assertFalse(byFall.placed)
    assertFalse(byFall.handSure)
    assertTrue(byFall.leftKeys.isNaN() && byFall.rightKeys.isNaN())
    // With the keys lined up the right hand is seen on the key, and the finger is chosen from that hand.
    val byPlace = judge(press, linedUp = true)!!
    assertTrue(byPlace.right)
    assertTrue(byPlace.placed && byPlace.handSure)
    assertTrue(byPlace.rightKeys < .5f && byPlace.leftKeys > 9f)
    assertTrue(byPlace.fellMm < byFall.fellMm)
  }

  @Test fun theHandIsKnownMoreOftenThanTheFinger() {
    val verdicts = presses.map { judge(it, linedUp = true)!! }
    val before = presses.map { judge(it, linedUp = false)!! }
    assertEquals(24, verdicts.count { it.handSure })
    // Without the keys lined up, the hand is only as sure as the finger: sixteen presses of the twenty-four.
    assertEquals(16, before.count { it.handSure })
    assertTrue(before.filter { it.handSure }.zip(presses.filterIndexed { i, _ -> before[i].handSure }).all { (v, p) -> v.right == (p.midi >= 60) })
    // Being sure of the finger asks more, as it did before.
    assertEquals(21, verdicts.count { it.sure })
  }

  @Test fun whereTheFingersWereSettlesWhatTheirFallCouldNot() {
    val verdicts = presses.map { judge(it, linedUp = true)!! }
    val before = presses.map { judge(it, linedUp = false)!! }
    // Five times two fingers of the hand went down together, and one of them was the one over the key.
    val settled = verdicts.withIndex().filter { it.value.byPlace }.map { it.index }
    assertEquals(listOf(2, 6, 15, 20, 22), settled)
    for (press in settled) {
      assertFalse("press $press", before[press].sure)
      assertTrue("press $press", verdicts[press].sure && kotlin.math.abs(verdicts[press].offKeys) < .5f)
    }
    // A thumb that fell ahead of every other finger while four keys from the one that sounded was
    // named with confidence before. It did not play that key.
    assertTrue(before[5].sure)
    assertEquals(1, verdicts[5].finger)
    assertTrue(verdicts[5].offKeys > 4f)
    assertFalse(verdicts[5].sure)
    assertTrue(verdicts[5].handSure)
    // Whenever the finger is believed, it was within a key of the key.
    assertTrue(verdicts.filter { it.sure }.all { kotlin.math.abs(it.offKeys) < 1f })
    // Telling a player they used the wrong finger asks for more still.
    assertEquals(20, verdicts.count { it.plain })
    assertTrue(verdicts.filter { it.plain }.all { it.sure })
  }
}
