package com.pianoreflex.trainer

import android.content.res.Resources
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import java.util.Locale

/**
 * Turns raw saved practice history into a plain-English summary of what the player is doing well
 * and what specific habits or weak spots to work on next. Pure logic over [Rep] lists so it can be
 * tested directly against synthetic or real sessions.
 */
internal object CoachingSummary {
  private const val MIN_REPS = 5
  private const val HAND_GAP_DIFF_MS = 250
  private const val MIN_HAND_SAMPLES = 10
  private const val MIN_PACE_BUCKET = 5
  private const val CALM_GAIN_MIN_PCT = 6
  private const val FAST_RUN_CUTOFF_MS = 1500
  private const val CALM_RUN_MAX_MS = 2600
  private const val RECENT_WINDOW = 150

  data class Report(val strengths: List<String>, val weaknesses: List<String>) {
    val empty get() = strengths.isEmpty() && weaknesses.isEmpty()
  }

  @JvmStatic
  fun build(
    res: Resources,
    history: List<Rep>,
    reachedMask: Int,
    nextStepMode: Int = -1,
  ): Report {
    if (history.size < MIN_REPS) return Report(emptyList(), emptyList())
    val strengths = mutableListOf<String>()
    val weaknesses = mutableListOf<String>()

    // 1. Runs diagnosis: explain what "even" means, compare hands, point out finger pauses, and show whether slowing down helps.
    val allRuns = StatsStore.forMode(history, StatsStore.RUNS)
    val cleanRuns = allRuns.filter { it.correct && it.evenness >= 0 }
    if (cleanRuns.size >= LessonPath.RUN_SLOW_LEAST) {
      val right = LessonPath.runsLately(history, true)
      val left = LessonPath.runsLately(history, false)
      val rEven = right.even
      val lEven = left.even
      if (rEven >= LessonPath.RUN_EVENNESS && lEven >= LessonPath.RUN_EVENNESS) {
        strengths += res.getString(R.string.coaching_runs_steady, rEven, lEven)
      } else if ((rEven in 0 until LessonPath.RUN_EVENNESS) || (lEven in 0 until LessonPath.RUN_EVENNESS)) {
        val parts = mutableListOf<String>()
        parts += res.getString(R.string.coaching_runs_meaning)
        when {
          rEven >= 0 && lEven >= 0 ->
            parts += res.getString(R.string.coaching_runs_both_hands, lEven, rEven, LessonPath.RUN_EVENNESS)
          lEven >= 0 ->
            parts += res.getString(R.string.coaching_runs_one_hand, res.getString(R.string.hand_left_word), lEven, LessonPath.RUN_EVENNESS)
          rEven >= 0 ->
            parts += res.getString(R.string.coaching_runs_one_hand, res.getString(R.string.hand_right_word), rEven, LessonPath.RUN_EVENNESS)
        }
        // Highlight the weaker hand's recurring pause (or whichever hand has a dominant pause).
        val focusRight = when {
          rEven < 0 -> false
          lEven < 0 -> true
          else -> rEven < lEven
        }
        val focusRuns = if (focusRight) right else left
        val focusHand = res.getString(if (focusRight) R.string.hand_right_word else R.string.hand_left_word)
        if (focusRuns.slowGap >= 0) {
          val f = RunJudge.Way.WHOLE.finger
          parts += res.getString(
            R.string.coaching_runs_pause,
            f[focusRuns.slowGap],
            f[focusRuns.slowGap + 1],
            focusRuns.slowGapIn,
            focusRuns.slowGapOf,
            focusHand,
          )
        }
        // Check from the player's own runs whether calmer runs (1.5-2.6 s) actually score higher than rushed runs (<1.5 s).
        val handClean = cleanRuns.filter { it.rightHand == focusRight && it.runMs > 0 }
        val fastBucket = handClean.filter { it.runMs < FAST_RUN_CUTOFF_MS }.map { it.evenness }
        val calmBucket = handClean.filter { it.runMs in FAST_RUN_CUTOFF_MS..CALM_RUN_MAX_MS }.map { it.evenness }
        val fastMed = median(fastBucket)
        val calmMed = median(calmBucket)
        if (fastBucket.size >= MIN_PACE_BUCKET && calmBucket.size >= MIN_PACE_BUCKET && calmMed >= fastMed + CALM_GAIN_MIN_PCT) {
          parts += res.getString(R.string.coaching_runs_pace_proof, calmMed, fastMed)
        } else if (focusRuns.hurried()) {
          parts += res.getString(R.string.coaching_runs_slow_tip, Ui.secondsShort(focusRuns.pace()))
        }
        weaknesses += parts.joinToString(" ")
      }
    }

    // 3. Recent accuracy (strength if >=93%, weakness if <88%) on the most active recent drill.
    val primaryMode = mostRecentMode(history)
    val primaryReps = StatsStore.forMode(history, primaryMode).takeLast(RECENT_WINDOW)
    if (primaryReps.size >= 15) {
      val acc = primaryReps.count { it.correct } * 100 / primaryReps.size
      val name = modeName(res, primaryMode)
      if (acc >= 93) {
        strengths += res.getString(R.string.coaching_accuracy_strong, acc, name)
      } else if (acc < 88) {
        weaknesses += res.getString(R.string.coaching_accuracy_low, name, acc)
      }
    }

    // 4. Weekly speed improvement across core prompt drills.
    for (mode in intArrayOf(primaryMode, StatsStore.FINGER, StatsStore.LETTERS, StatsStore.BOTH, StatsStore.STAFF).distinct()) {
      val modeReps = StatsStore.forMode(history, mode)
      val weeks = Progress.weeklyMedians(modeReps, 6)
      val delta = Progress.weekDeltaMs(weeks)
      if (weeks.size >= 2 && delta >= 120) {
        strengths += res.getString(R.string.coaching_faster_weeks, modeName(res, mode), Ui.seconds(delta), weeks.size)
        break
      }
    }

    // 5. Hand balance + slowest & fastest keys/fingers on Finger+key or Letters (whichever has richer recent data).
    val detailMode = listOf(StatsStore.FINGER, StatsStore.LETTERS, StatsStore.STAFF)
      .maxByOrNull { StatsStore.forMode(history, it).takeLast(RECENT_WINDOW).size } ?: StatsStore.FINGER
    val detailRecent = StatsStore.forMode(history, detailMode).takeLast(RECENT_WINDOW)
    val detailCorrect = detailRecent.filter { it.correct }
    if (detailCorrect.size >= 15) {
      val rightMs = detailCorrect.filter { it.rightHand }.map { it.ms }
      val leftMs = detailCorrect.filter { !it.rightHand }.map { it.ms }
      if (rightMs.size >= MIN_HAND_SAMPLES && leftMs.size >= MIN_HAND_SAMPLES) {
        val rMed = median(rightMs)
        val lMed = median(leftMs)
        val diff = kotlin.math.abs(rMed - lMed)
        if (diff >= HAND_GAP_DIFF_MS) {
          val slowHand = res.getString(if (lMed > rMed) R.string.hand_left_word else R.string.hand_right_word)
          val fastHand = res.getString(if (lMed > rMed) R.string.hand_right_word else R.string.hand_left_word)
          weaknesses += res.getString(
            R.string.coaching_hand_imbalance,
            slowHand,
            fastHand,
            Ui.secondsShort(diff),
            modeName(res, detailMode),
            Ui.secondsShort(maxOf(rMed, lMed)),
            Ui.secondsShort(minOf(rMed, lMed)),
          )
        }
      }

      // Per-key medians (at least 3 correct presses each).
      val keyMeds = detailCorrect.groupBy { it.note }
        .mapNotNull { (note, reps) -> if (note != null && reps.size >= 3) note to median(reps.map { it.ms }) else null }
        .sortedByDescending { it.second }
      if (keyMeds.size >= 4) {
        val slowestKeys = keyMeds.take(2)
        val fastestKeys = keyMeds.takeLast(2).reversed()
        if (slowestKeys.first().second - fastestKeys.first().second >= 250) {
          val slowList = slowestKeys.joinToString(", ") { "${StatsStore.noteDisplay(it.first)} (${Ui.secondsShort(it.second)})" }
          val fastList = fastestKeys.joinToString(", ") { "${StatsStore.noteDisplay(it.first)} (${Ui.secondsShort(it.second)})" }
          strengths += res.getString(R.string.coaching_strong_keys, modeName(res, detailMode), fastList)
          // Also identify slowest fingers when Finger + key is the analyzed mode.
          if (detailMode == StatsStore.FINGER) {
            val fingerNames = res.getStringArray(R.array.finger_names)
            val fingerMeds = detailCorrect.filter { it.finger in 1..5 }
              .groupBy { it.rightHand to it.finger }
              .mapNotNull { (hf, reps) -> if (reps.size >= 4) hf to median(reps.map { it.ms }) else null }
              .sortedByDescending { it.second }
            if (fingerMeds.size >= 2 && fingerMeds.first().second >= slowestKeys.first().second - 100) {
              val slowFingers = fingerMeds.take(2).joinToString(", ") { (hf, ms) ->
                val hWord = res.getString(if (hf.first) R.string.hand_right_word else R.string.hand_left_word)
                "$hWord ${fingerNames[hf.second - 1].lowercase(Locale.getDefault())} (${Ui.secondsShort(ms)})"
              }
              weaknesses += res.getString(R.string.coaching_slow_keys_and_fingers, modeName(res, detailMode), slowList, slowFingers)
            } else {
              weaknesses += res.getString(R.string.coaching_slow_keys, modeName(res, detailMode), slowList)
            }
          } else {
            weaknesses += res.getString(R.string.coaching_slow_keys, modeName(res, detailMode), slowList)
          }
        }
      }
    }

    // 6. Both hands timing gap weakness (if played and > 100 ms apart).
    val bothReps = StatsStore.forMode(history, StatsStore.BOTH)
    val gap = Progress.typicalGap(bothReps, Progress.GAP_WINDOW)
    if (gap > LessonPath.BOTH_GAP_MS) {
      weaknesses += res.getString(R.string.coaching_both_gap, gap, LessonPath.BOTH_GAP_MS)
    }

    // 6. Path milestone progress (after concrete performance strengths so it never hides key/speed wins).
    val doneCount = (0 until LessonPath.STEPS).count { (reachedMask and (1 shl it)) != 0 }
    if (doneCount > 0) {
      strengths += res.getString(R.string.coaching_steps_done, doneCount, LessonPath.STEPS)
    }

    // 7. If no specific weakness surfaced yet, fall back to the current lesson step's next target if unfinished.
    if (weaknesses.isEmpty() && nextStepMode >= 0) {
      weaknesses += res.getString(R.string.coaching_keep_going, modeName(res, nextStepMode))
    }

    return Report(strengths.take(4), weaknesses.take(3))
  }

  private fun mostRecentMode(history: List<Rep>): Int {
    val tail = history.takeLast(80)
    return tail.groupingBy { it.mode() }.eachCount().maxByOrNull { it.value }?.key ?: history.last().mode()
  }

  private fun median(values: List<Int>): Int {
    if (values.isEmpty()) return -1
    val sorted = values.sorted()
    val n = sorted.size
    return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2
  }

  private fun modeName(res: Resources, mode: Int): String = when (mode) {
    StatsStore.LETTERS -> res.getString(R.string.mode_letters)
    StatsStore.FINGER -> res.getString(R.string.mode_finger)
    StatsStore.BOTH -> res.getString(R.string.mode_both)
    StatsStore.BLACK -> res.getString(R.string.mode_black)
    StatsStore.HOLD -> res.getString(R.string.mode_hold)
    StatsStore.STAFF -> res.getString(R.string.mode_staff)
    StatsStore.STAFF_PAIR -> res.getString(R.string.mode_staff_pairs)
    StatsStore.STAFF_BASS -> res.getString(R.string.mode_staff_bass)
    StatsStore.RHYTHM -> res.getString(R.string.rhythm_open)
    StatsStore.SCALE -> res.getString(R.string.scale_open)
    else -> res.getString(R.string.mode_runs)
  }
}
