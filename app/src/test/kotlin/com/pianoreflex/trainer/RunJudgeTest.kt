package com.pianoreflex.trainer

import com.pianoreflex.trainer.RunJudge.Verdict
import com.pianoreflex.trainer.RunJudge.Verdict.ADRIFT
import com.pianoreflex.trainer.RunJudge.Verdict.DONE
import com.pianoreflex.trainer.RunJudge.Verdict.SLIP
import com.pianoreflex.trainer.RunJudge.Verdict.STEP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs as they are played, well and badly. A key is its place from the one asked for, which stands at 35 as C4 does. */
class RunJudgeTest {
  private val run = RunJudge()
  private var now = 10_000L

  /** Plays keys one [gap] after the other, the first of them [after] a while. */
  private fun play(vararg places: Int, after: Long = 2000, gap: Long = 200, right: Boolean = true): List<Verdict> =
    places.mapIndexed { i, place ->
      now += if (i == 0) after else gap
      run.key(C4 + place, now, place % 7 == 0, right)
    }

  private fun slips(verdicts: List<Verdict>) = verdicts.count { it == SLIP }
  private fun begun(step: Int) { assertEquals(step, run.step); assertFalse(run.back) }
  private fun back() { assertEquals(0, run.step); assertTrue(run.back) }

  private val clean = intArrayOf(0, 1, 2, 3, 4, 3, 2, 1, 0)
  private val nine = List(8) { STEP } + DONE
  private val turn = intArrayOf(0, 1, 2, 1, 0)

  @Test fun aRunGoesUpForTheRightHandAndDownForTheLeft() {
    assertEquals(nine, play(*clean))
    assertEquals(1600, run.millis)
    assertEquals(100, run.evenness)
    assertEquals(List(8) { 200L }, run.gaps)
    run.reset()
    assertEquals(nine, play(0, -1, -2, -3, -4, -3, -2, -1, 0, right = false, gap = 300))
    assertEquals(2400, run.millis)
    run.reset()
    assertEquals(listOf(STEP, SLIP), play(0, 1, right = false))
  }

  @Test fun theTurnAloneIsFiveKeysAndOneSlipCountsOnceThereToo() {
    val five = List(4) { STEP } + DONE
    fun asked() = run.reset(RunJudge.Way.TURN)
    asked()
    assertEquals(five, play(*turn))
    assertEquals(800, run.millis)
    assertEquals(List(4) { 200L }, run.gaps)
    asked()
    assertEquals("the left hand goes down", five, play(0, -1, -2, -1, 0, right = false))
    for (from in listOf(1, -1, -2)) {
      asked()
      val played = play(*IntArray(5) { from + turn[it] })
      assertEquals("from $from", 1, slips(played))
      assertFalse(DONE in played)
      back()
      assertEquals("and then from the right one", five, play(*turn))
    }
    asked()
    val whole = play(-2, -1, 0, 1, 2, 1, 0)
    assertEquals("the whole run in its place has the turn in it, after one slip", listOf(1, DONE), listOf(slips(whole), whole.last()))
    run.reset()
    assertEquals("the next one is a whole run again", nine, play(*clean))
  }

  @Test fun aRunFromTheWrongKeyIsOneSlipHoweverFarItIsPlayed() {
    // C is asked for. From D, and from B, which passes C on its way up and once more on its way down.
    for (from in listOf(1, -1, 3, -4)) {
      run.reset()
      val played = play(*IntArray(9) { from + clean[it] })
      assertEquals("from $from", SLIP, played.first())
      assertEquals("from $from", 1, slips(played))
      assertFalse(DONE in played)
      back()
      assertEquals("and then from the right one", nine, play(*clean))
    }
  }

  @Test fun aSlipOnTheWayIsOneSlipAndTheRestOfTheRunIsNotCounted() {
    // Every key of the run left out once, the hand going on as if nothing had happened.
    for (missing in 1..7) {
      run.reset()
      val played = play(*clean.filterIndexed { i, _ -> i != missing }.toIntArray())
      assertEquals("without key $missing", 1, slips(played))
      assertEquals(missing, played.indexOf(SLIP))
      // It ended on the first key, and the player is told to go back to it all the same.
      back()
      assertEquals(C4, run.first)
      // Whether it is played once more or taken as played, the run goes on from there.
      if (missing % 2 == 0) assertEquals(nine, play(*clean))
      else {
        assertEquals(nine.drop(1), play(*clean.drop(1).toIntArray()))
        assertEquals("the pause is no part of it", 1600, run.millis)
        assertEquals(100, run.evenness)
      }
    }
  }

  @Test fun lookingForTheFirstKeyCostsNothing() {
    assertEquals(listOf(SLIP, ADRIFT, ADRIFT, ADRIFT), play(5, 4, 3, 2, gap = 1500))
    back()
    assertEquals("nothing has been begun yet", RunJudge.NONE, run.first)
    assertEquals("the key that went wrong", C4 + 5, run.stray)
    assertEquals(nine, play(*clean))
    assertEquals(now - 1600, run.foundAt)
  }

  @Test fun eachNewTryThatGoesWrongIsASlipOfItsOwn() {
    assertEquals(listOf(STEP, STEP, STEP, SLIP), play(0, 1, 2, 4))
    back()
    // Straight back to C, and wrong once more.
    assertEquals(listOf(STEP, STEP, STEP, SLIP), play(0, 1, 2, 4, after = 500))
    assertEquals("nobody has begun yet", listOf(ADRIFT), play(4))
    assertEquals(nine, play(*clean, after = 500))
  }

  @Test fun aNeighbourHitByMistakeAndPutRightAtOnceIsOneSlip() {
    // D for C, and then the run, all in one breath. The hand is where it should be, and is told so.
    assertEquals(listOf(SLIP, STEP), play(1, 0))
    begun(1)
    assertEquals(nine.drop(1), play(*clean.drop(1).toIntArray(), after = 200))
  }

  @Test fun theFirstKeyPlayedAgainOnlyBeginsTheRunAnew() {
    // Nothing tells a new player that more keys are wanted, so the one that is asked for is played again.
    assertEquals(listOf(STEP, STEP, STEP), play(0, 0, 0, gap = 1200))
    begun(1)
    assertEquals(nine.drop(1), play(*clean.drop(1).toIntArray(), after = 200))
    assertEquals(1600, run.millis)
    assertEquals("the key was found at the first touch", now - 1600 - 2 * 1200, run.foundAt)
  }

  @Test fun goingBackOfOnesOwnAccordIsASlipAndTheNewStart() {
    assertEquals(listOf(STEP, STEP, STEP, SLIP), play(0, 1, 2, 0))
    begun(1)
    assertEquals(nine.drop(1), play(*clean.drop(1).toIntArray(), after = 200))
    // After a pause as well.
    run.reset()
    play(0, 1, 2, 3)
    assertEquals(listOf(SLIP), play(0))
    begun(1)
    assertEquals("and from there a wrong key counts again", listOf(STEP, SLIP), play(1, 5))
  }

  @Test fun aRunThatCannotBeByChanceIsOneAgain() {
    // Down to C after a slip and straight up again without a rest. The end of it goes wrong, and that is a second one.
    val played = play(0, 1, 3, 2, 1, 0, 1, 2, 3, 4, 3, 1)
    assertEquals(2, slips(played))
    assertEquals(SLIP, played.last())
    back()
  }

  @Test fun aBlackKeyIsASlipToo() {
    play(0, 1, 2)
    now += 200
    assertEquals(SLIP, run.key(2066, now, false, true))
    back()
    assertEquals(nine, play(*clean, after = 400))
  }

  private companion object {
    const val C4 = 1035
  }
}
