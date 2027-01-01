package com.pianoreflex.trainer

import android.content.res.Resources
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import java.util.Locale

/**
 * Curriculum scaffolding and live coaching for reading music on the treble and bass staves,
 * modelled on Bill Hilton's beginner progression:
 *
 * - **3-stage progressive range** derived monotonically from saved practice history so beginners
 *   start with 5 anchor notes (C4-G4 treble, F3-C4 bass), expand to one octave, then unlock the
 *   full staff once accuracy reaches 85% over 15 prompts per stage.
 * - **Plain-English memory hooks** naming each line/space and its mnemonic (Every Green Bus Drives
 *   Fast / FACE for treble; Good Boys Deserve Fine Apples / All Cows Eat Grass for bass).
 * - **Directional wrong-key coaching** (higher / lower and octave-miss guidance) so every miss
 *   teaches relative reading rather than silent guessing.
 */
internal object StaffCoach {
  const val STAGE_ANCHOR = 1
  const val STAGE_OCTAVE = 2
  const val STAGE_FULL = 3

  /** Prompts in a stage window required to unlock the next range stage (13/15 = 87% >= 85%). */
  const val UNLOCK_WINDOW = 15
  const val UNLOCK_RIGHT = 13

  /** Maximum median response time (ms) among first-try correct pairs to unlock the next pair stage. */
  const val PAIR_UNLOCK_MEDIAN_MS = 4000

  /** Treble stages: C4-G4 (5 notes) -> C4-C5 (8 notes) -> C4-A5 (13 notes). */
  const val TREBLE_STAGE1_HIGH = 67 // G4
  const val TREBLE_STAGE2_HIGH = 72 // C5

  /** Bass stages: F3-C4 (5 notes) -> C3-C4 (8 notes) -> G2/C2-C4 (full). */
  const val BASS_STAGE1_LOW = 53 // F3
  const val BASS_STAGE2_LOW = 48 // C3

  data class Range(val stage: Int, val lowMidi: Int, val highMidi: Int) {
    fun contains(midi: Int) = midi in lowMidi..highMidi
    fun whites(): IntArray = Staff.whites(lowMidi, highMidi)
    fun letters(): List<String> = whites().map { Staff.letter(it) }.distinct()
  }

  /**
   * Computes the current unlocked stage (1, 2, or 3) monotonically from saved history.
   * Once a stage unlocks (13+ of 15 prompts right on first try, or legacy prompts already beyond
   * that stage's range), it stays unlocked even if later notes cause temporary dips.
   */
  @JvmStatic
  fun stageFor(history: List<Rep>, bass: Boolean, allNotesOverride: Boolean): Int {
    if (allNotesOverride) return STAGE_FULL
    val mode = if (bass) StatsStore.STAFF_BASS else StatsStore.STAFF
    val rows = StatsStore.forMode(history, mode)
    if (rows.isEmpty()) return STAGE_ANCHOR

    // Collapse retries on the same prompt into single prompt outcomes (matching LessonPath.prompts).
    val outcomes = ArrayList<Pair<Boolean, Int>>() // (firstTryCorrect, targetMidi)
    var i = 0
    while (i < rows.size) {
      val first = rows[i]
      if (first.correct) {
        outcomes += true to first.targetMidi
        i++
      } else {
        val target = first.targetMidi
        var j = i + 1
        while (j < rows.size && !rows[j].correct && rows[j].note == first.note && rows[j].rightHand == first.rightHand) j++
        if (j < rows.size && rows[j].correct && rows[j].note == first.note && rows[j].rightHand == first.rightHand) j++
        outcomes += false to target
        i = j
      }
    }

    var stage = STAGE_ANCHOR
    val recent = ArrayDeque<Boolean>(UNLOCK_WINDOW)
    var rightInWindow = 0
    for ((firstTry, target) in outcomes) {
      // Legacy history or players who used "All notes" before keep the highest range they've already practiced.
      if (target >= 0) {
        if (!bass) {
          if (target > TREBLE_STAGE2_HIGH && stage < STAGE_FULL) {
            stage = STAGE_FULL
            recent.clear()
            rightInWindow = 0
          } else if (target > TREBLE_STAGE1_HIGH && stage < STAGE_OCTAVE) {
            stage = STAGE_OCTAVE
            recent.clear()
            rightInWindow = 0
          }
        } else {
          if (target < BASS_STAGE2_LOW && stage < STAGE_FULL) {
            stage = STAGE_FULL
            recent.clear()
            rightInWindow = 0
          } else if (target < BASS_STAGE1_LOW && stage < STAGE_OCTAVE) {
            stage = STAGE_OCTAVE
            recent.clear()
            rightInWindow = 0
          }
        }
      }
      if (stage >= STAGE_FULL) break
      recent.addLast(firstTry)
      if (firstTry) rightInWindow++
      if (recent.size > UNLOCK_WINDOW) {
        if (recent.removeFirst()) rightInWindow--
      }
      if (recent.size == UNLOCK_WINDOW && rightInWindow >= UNLOCK_RIGHT) {
        stage++
        recent.clear()
        rightInWindow = 0
      }
    }
    return stage
  }

  /** Active MIDI bounds for [stage] (1..3) on the treble or bass staff. */
  @JvmStatic
  fun range(bass: Boolean, stage: Int, bassLow: Boolean = false): Range {
    val clamped = stage.coerceIn(STAGE_ANCHOR, STAGE_FULL)
    return if (!bass) {
      when (clamped) {
        STAGE_ANCHOR -> Range(STAGE_ANCHOR, Staff.TREBLE_LOW, TREBLE_STAGE1_HIGH)
        STAGE_OCTAVE -> Range(STAGE_OCTAVE, Staff.TREBLE_LOW, TREBLE_STAGE2_HIGH)
        else -> Range(STAGE_FULL, Staff.TREBLE_LOW, Staff.TREBLE_HIGH)
      }
    } else {
      when (clamped) {
        STAGE_ANCHOR -> Range(STAGE_ANCHOR, BASS_STAGE1_LOW, Staff.BASS_HIGH)
        STAGE_OCTAVE -> Range(STAGE_OCTAVE, BASS_STAGE2_LOW, Staff.BASS_HIGH)
        else -> Range(STAGE_FULL, if (bassLow) Staff.BASS_LOWEST else Staff.BASS_LOW, Staff.BASS_HIGH)
      }
    }
  }

  /** Short badge label for the active range stage, e.g. "Stage 1/3 · C4–G4" or "Full range · C4–A5". */
  @JvmStatic
  fun stageBadge(res: Resources, bass: Boolean, stage: Int, bassLow: Boolean = false): String {
    val r = range(bass, stage, bassLow)
    val span = "${Staff.name(r.lowMidi)}\u2013${Staff.name(r.highMidi)}"
    return if (r.stage >= STAGE_FULL) {
      res.getString(R.string.staff_stage_full, span)
    } else {
      res.getString(R.string.staff_stage_part, r.stage, STAGE_FULL, span)
    }
  }

  /** Cheer banner shown when a player's accuracy unlocks Stage 2 or Stage 3 mid-round. */
  @JvmStatic
  fun unlockCheer(res: Resources, bass: Boolean, newStage: Int, bassLow: Boolean = false): String {
    val r = range(bass, newStage, bassLow)
    val span = "${Staff.name(r.lowMidi)}\u2013${Staff.name(r.highMidi)}"
    return if (newStage >= STAGE_FULL) {
      res.getString(R.string.staff_stage_unlocked_full, span)
    } else {
      res.getString(R.string.staff_stage_unlocked, newStage, span)
    }
  }

  /**
   * Concise Bill Hilton memory hook naming a white key and where it sits on the staff, suitable
   * for both the XR prompt card banner and the interactive Learn the Staff guide.
   */
  @JvmStatic
  fun hook(res: Resources, midi: Int, bass: Boolean): String {
    if (!Staff.isWhite(midi)) {
      val semi = Math.floorMod(midi, 12)
      return res.getString(R.string.staff_hook_black, StatsStore.blackPairDisplay(semi))
    }
    val name = Staff.name(midi)
    val clef = if (bass) Staff.Clef.BASS else Staff.Clef.TREBLE
    val step = Staff.step(clef, midi)
    val detail = if (!bass) {
      when (step) {
        -2 -> res.getString(R.string.staff_pos_middle_c_below)
        -1 -> res.getString(R.string.staff_pos_space_below)
        0 -> res.getString(R.string.staff_pos_treble_line, 1)
        1 -> res.getString(R.string.staff_pos_treble_space, 1)
        2 -> res.getString(R.string.staff_pos_treble_g)
        3 -> res.getString(R.string.staff_pos_treble_space, 2)
        4 -> res.getString(R.string.staff_pos_treble_line, 3)
        5 -> res.getString(R.string.staff_pos_treble_space, 3)
        6 -> res.getString(R.string.staff_pos_treble_line, 4)
        7 -> res.getString(R.string.staff_pos_treble_space, 4)
        8 -> res.getString(R.string.staff_pos_treble_top_line)
        9 -> res.getString(R.string.staff_pos_space_above)
        10 -> res.getString(R.string.staff_pos_line_above)
        else -> if (step < -2) res.getString(R.string.staff_pos_below_staff) else res.getString(R.string.staff_pos_above_staff)
      }
    } else {
      when (step) {
        10 -> res.getString(R.string.staff_pos_middle_c_above)
        9 -> res.getString(R.string.staff_pos_space_above)
        8 -> res.getString(R.string.staff_pos_bass_top_line)
        7 -> res.getString(R.string.staff_pos_bass_space, 4)
        6 -> res.getString(R.string.staff_pos_bass_f)
        5 -> res.getString(R.string.staff_pos_bass_space, 3)
        4 -> res.getString(R.string.staff_pos_bass_line, 3)
        3 -> res.getString(R.string.staff_pos_bass_space, 2)
        2 -> res.getString(R.string.staff_pos_bass_line, 2)
        1 -> res.getString(R.string.staff_pos_bass_space, 1)
        0 -> res.getString(R.string.staff_pos_bass_line, 1)
        -1 -> res.getString(R.string.staff_pos_space_below)
        -2 -> res.getString(R.string.staff_pos_line_below)
        -3 -> res.getString(R.string.staff_pos_below_staff)
        -4 -> res.getString(R.string.staff_pos_bass_low_c)
        else -> if (step < -4) res.getString(R.string.staff_pos_below_staff) else res.getString(R.string.staff_pos_above_staff)
      }
    }
    return res.getString(R.string.staff_hook_format, name, detail)
  }

  /**
   * Computes the current unlocked Staff pairs stage (1, 2, or 3) monotonically from saved history.
   * Requires 13+ first-try correct pairs AND median first-try response <= 4.0 s over a 15-prompt
   * window. Never jumps ahead based on legacy high MIDI notes so prior Stage 3 attempts do not lock
   * players out of the beginner ramp.
   */
  @JvmStatic
  fun pairStageFor(history: List<Rep>, allNotesOverride: Boolean): Int {
    if (allNotesOverride) return STAGE_FULL
    val rows = StatsStore.forMode(history, StatsStore.STAFF_PAIR)
    if (rows.isEmpty()) return STAGE_ANCHOR

    val outcomes = ArrayList<Pair<Boolean, Int>>() // (firstTryCorrect, pathMs)
    var i = 0
    while (i < rows.size) {
      val first = rows[i]
      var j = i
      while (!rows[j].correct && j + 1 < rows.size && rows[j + 1].rightHand == first.rightHand &&
        rows[j + 1].finger == first.finger && rows[j + 1].note == first.note
      ) {
        j++
      }
      val last = rows[j]
      val firstTry = first.correct && first.attempt <= 1
      val pathMs = if (last.correct) last.pathMs() else -1
      outcomes += firstTry to pathMs
      i = j + 1
    }

    var stage = STAGE_ANCHOR
    val recent = ArrayDeque<Pair<Boolean, Int>>(UNLOCK_WINDOW)
    var rightInWindow = 0
    for (outcome in outcomes) {
      if (stage >= STAGE_FULL) break
      recent.addLast(outcome)
      if (outcome.first) rightInWindow++
      if (recent.size > UNLOCK_WINDOW) {
        if (recent.removeFirst().first) rightInWindow--
      }
      if (recent.size == UNLOCK_WINDOW && rightInWindow >= UNLOCK_RIGHT) {
        val times = recent.mapNotNull { (ok, ms) -> ms.takeIf { ok && it > 0 } }.sorted()
        val medianMs = if (times.isEmpty()) Int.MAX_VALUE else {
          val mid = times.size / 2
          if (times.size % 2 == 1) times[mid] else (times[mid - 1] + times[mid]) / 2
        }
        if (medianMs <= PAIR_UNLOCK_MEDIAN_MS) {
          stage++
          recent.clear()
          rightInWindow = 0
        }
      }
    }
    return stage
  }

  /** Short badge label for the active Staff pairs stage, or empty on Stage 3. */
  @JvmStatic
  fun pairStageBadge(res: Resources, stage: Int): String = when {
    stage <= STAGE_ANCHOR -> res.getString(R.string.staff_pair_stage_1)
    stage == STAGE_OCTAVE -> res.getString(R.string.staff_pair_stage_2)
    else -> ""
  }

  /** Cheer banner shown when Staff pairs unlocks Stage 2 or Stage 3 mid-round. */
  @JvmStatic
  fun pairUnlockCheer(res: Resources, newStage: Int): String = if (newStage >= STAGE_FULL) {
    res.getString(R.string.staff_pair_stage_unlocked_full)
  } else {
    res.getString(R.string.staff_pair_stage_unlocked_2)
  }

  /** Memory hook for a stacked Staff pair (names both notes and the interval shape). */
  @JvmStatic
  fun pairHook(res: Resources, lowMidi: Int, highMidi: Int): String =
    res.getString(R.string.staff_pair_hook, Staff.name(lowMidi), Staff.name(highMidi), StaffPairs.intervalCue(res, lowMidi, highMidi))

  /** Compact post-answer confirmation badge for a Staff pair, e.g. "C4+E4 · 3rd · 1.85 s". */
  @JvmStatic
  fun pairAnsweredBadge(res: Resources, lowMidi: Int, highMidi: Int, ms: Int): String {
    val interval = StaffPairs.intervalShort(res, lowMidi, highMidi)
    return if (lowMidi >= 0 && highMidi >= 0 && Staff.isWhite(lowMidi) && Staff.isWhite(highMidi) && interval.isNotEmpty()) {
      String.format(Locale.US, "%s+%s \u00B7 %s \u00B7 %s", Staff.name(lowMidi), Staff.name(highMidi), interval, Ui.seconds(ms))
    } else {
      Ui.seconds(ms)
    }
  }

  /** Per-note directional coaching for a wrong Staff pair press so players adjust just the missed note or gap. */
  @JvmStatic
  fun pairMissCue(res: Resources, playedNotes: IntArray?, pair: StaffPair, octaveMiss: Boolean): String {
    if (playedNotes == null || playedNotes.isEmpty()) return res.getString(R.string.staff_card_pair_look_again)
    if (playedNotes.size > 2) return res.getString(R.string.staff_card_pair_extra_key)
    if (octaveMiss) {
      val avgPlayed = playedNotes.average()
      val avgTarget = (pair.lowMidi + pair.highMidi) / 2.0
      return when {
        avgPlayed < avgTarget -> res.getString(R.string.staff_card_pair_octave_higher)
        avgPlayed > avgTarget -> res.getString(R.string.staff_card_pair_octave_lower)
        else -> res.getString(R.string.staff_card_octave_other, StaffPairs.describeKeys(playedNotes))
      }
    }
    if (playedNotes.size == 2) {
      val a = minOf(playedNotes[0], playedNotes[1])
      val b = maxOf(playedNotes[0], playedNotes[1])
      if (a == pair.lowMidi || b == pair.lowMidi) {
        val other = if (a == pair.lowMidi) b else a
        return res.getString(
          if (other < pair.highMidi) R.string.staff_card_pair_top_higher else R.string.staff_card_pair_top_lower,
          Staff.name(pair.lowMidi),
        )
      }
      if (a == pair.highMidi || b == pair.highMidi) {
        val other = if (a == pair.highMidi) b else a
        return res.getString(
          if (other < pair.lowMidi) R.string.staff_card_pair_bottom_higher else R.string.staff_card_pair_bottom_lower,
          Staff.name(pair.highMidi),
        )
      }
      if (a < pair.lowMidi && b < pair.highMidi) return res.getString(R.string.staff_card_pair_both_higher)
      if (a > pair.lowMidi && b > pair.highMidi) return res.getString(R.string.staff_card_pair_both_lower)
      return res.getString(
        if (b - a < pair.highMidi - pair.lowMidi) R.string.staff_card_pair_wider else R.string.staff_card_pair_closer,
      )
    }
    return res.getString(R.string.staff_card_pair_look_again)
  }

  /**
   * Directional coaching banner for a wrong press on the staff so the player immediately learns
   * whether to move higher or lower (or shift octaves) instead of guessing blindly.
   */
  @JvmStatic
  fun missCue(res: Resources, playedMidi: Int, targetMidi: Int, octaveMiss: Boolean): String {
    val playedLabel = if (playedMidi >= 0 && Staff.isWhite(playedMidi)) {
      Staff.letter(playedMidi)
    } else if (playedMidi >= 0) {
      StatsStore.blackPairDisplay(Math.floorMod(playedMidi, 12))
    } else {
      ""
    }
    if (octaveMiss) {
      return when {
        playedMidi in 0 until targetMidi -> res.getString(R.string.staff_card_octave_higher, playedLabel)
        playedMidi > targetMidi -> res.getString(R.string.staff_card_octave_lower, playedLabel)
        else -> res.getString(R.string.staff_card_octave_other, playedLabel)
      }
    }
    return when {
      playedMidi in 0 until targetMidi -> res.getString(R.string.staff_card_try_higher, playedLabel)
      playedMidi > targetMidi -> res.getString(R.string.staff_card_try_lower, playedLabel)
      else -> res.getString(R.string.staff_card_look_again)
    }
  }

  /** Compact post-answer confirmation badge for the XR card footer, e.g. "G4 · 1.42 s". */
  @JvmStatic
  fun answeredBadge(midi: Int, ms: Int): String =
    if (midi >= 0 && Staff.isWhite(midi)) {
      String.format(Locale.US, "%s \u00B7 %s", Staff.name(midi), Ui.seconds(ms))
    } else {
      Ui.seconds(ms)
    }
}
