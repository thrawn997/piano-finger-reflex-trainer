package com.pianoreflex.trainer

import org.junit.Assert.*
import org.junit.Test

/**
 * Which finger played a key, read from a Finger + key round recorded on XR glasses with a real piano
 * and nothing lined up by hand: the keys are found from the playing as the round goes on, and from
 * then on where the fingertips were helps to say which finger it was. The finger the prompt asked
 * for at each press is taken to be the one that was used.
 */
class FingerAtKeyTest {
  private val presses = RecordedPress.read("/finger-at-key-presses.csv")

  private class Seen(val number: Int, val press: RecordedPress, val verdict: FingerJudge.Verdict, val linedUp: Boolean) {
    val asIsAsked get() = verdict.right == press.askedRight && verdict.finger == press.askedFinger
    override fun toString() = "$number: asked " + (if (press.askedRight) "R" else "L") + press.askedFinger + " saw " + (if (verdict.right) "R" else "L") + verdict.finger +
      (if (verdict.sure) "" else "?") + (if (verdict.byPlace) " by place" else "") + (if (linedUp) " @%.1f".format(verdict.offKeys) else " not lined up")
  }

  /**
   * The round as the app meets it: each press judged with the keys as far as they are known by then,
   * then learnt from. With [asApp], the height and depth of the fingertips against the keys found are
   * used too, as HandTracker does; otherwise only the way along them.
   */
  private fun played(learn: Boolean, asApp: Boolean = false): List<Seen> {
    val learner = KeyboardLearner()
    val seen = mutableListOf<Seen>()
    for ((number, press) in presses.withIndex()) {
      val line = learner.line?.takeIf { !asApp || it.reaches(press.midi) }
      val verdict = if (asApp && line != null) press.judgeAsApp(line)
        else press.judge(line?.let { found -> HandTracker.KeyLine { midi, x, z -> found.keysFrom(midi, x, z) } })
      verdict?.let { seen.add(Seen(number, press, it, line != null)) }
      if (learn) press.mark()?.let { (white, tip) -> learner.saw(white, tip) }
    }
    return seen
  }

  @Test fun everyFingerNamedWithConfidenceIsTheOneThatWasAskedFor() {
    val seen = played(learn = true)
    // Twenty presses were played. At one neither hand was in view, and it is left out of the file.
    assertEquals(19, presses.size)
    assertEquals(19, seen.size)
    val sure = seen.filter { it.verdict.sure }
    assertTrue(sure.filterNot { it.asIsAsked }.toString(), sure.all { it.asIsAsked })
    assertEquals(seen.joinToString("\n"), 17, sure.size)
  }

  @Test fun whereTheFingertipsWereSettlesFingersTheirFallLeftInDoubt() {
    val byFall = played(learn = false)
    val withKeys = played(learn = true)
    // By the fall alone, three presses of the ring finger were guesses.
    val doubtful = byFall.filterNot { it.verdict.sure }
    assertEquals(listOf(2, 7, 17), doubtful.map { it.number })
    assertTrue(doubtful.all { it.press.askedFinger == 4 })
    // The first came before the keys were found. Of the other two, one is settled by the finger that
    // was over the key. At the last, three fingers went down together and the one nearest the key was
    // not near enough ahead of the next, so it stays a guess, and is said to be one.
    val settled = withKeys.filter { it.verdict.byPlace }
    assertEquals(withKeys.joinToString("\n"), listOf(7), settled.map { it.number })
    assertTrue(settled.all { it.asIsAsked && it.verdict.sure })
    assertEquals(listOf(2, 17), withKeys.filterNot { it.verdict.sure }.map { it.number })
  }

  /**
   * How often the finger named, guesses included, is not the one asked for, three ways: by the fall
   * alone, with the keys found along the keyboard, and as the app does it, with their height and depth
   * too. Before guesses went by which finger the others went down with, press 17 was named the middle
   * finger by the first two: 1 in 19 each. The ring finger was asked for, and fell 3.1 mm against the
   * middle finger's 4.2 and the little finger's 3.6. As the app does it, the height and depth of the
   * keys had already settled it by place: 0 in 19.
   */
  @Test fun theFingerNamedAtEveryPressIsTheOneAskedFor() {
    val ways = mapOf("by the fall alone" to played(learn = false), "with the keys along" to played(learn = true),
      "as the app does it" to played(learn = true, asApp = true))
    for ((way, seen) in ways) {
      val wrong = seen.filterNot { it.asIsAsked }
      println("FINGER CHECK $way: ${wrong.size} of ${seen.size} named wrong, guesses ${seen.count { !it.verdict.sure }}" +
        wrong.joinToString("") { "\n  $it" })
      assertEquals(19, seen.size)
      assertTrue("$way:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }
    // Press 17 by the fall alone: still a guess, now the right one.
    val press17 = ways.getValue("by the fall alone").single { it.number == 17 }
    assertFalse(press17.verdict.sure)
    assertEquals(4, press17.verdict.finger)
    assertEquals(3, press17.verdict.fallFinger)
  }

  @Test fun noPressOfTheRoundWouldHaveBeenCalledTheWrongFinger() {
    for (learn in listOf(false, true)) {
      val seen = played(learn)
      val plain = seen.filter { it.verdict.plain }
      assertTrue(plain.filterNot { it.asIsAsked }.toString(), plain.all { it.asIsAsked })
      // And most presses are plain enough that a wrong finger would have been called.
      assertTrue("plain ${plain.size} of ${seen.size}", plain.size >= 14)
    }
  }
}
