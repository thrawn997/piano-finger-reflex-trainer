package com.pianoreflex.trainer

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Runs of a scale at the keys. The key to be played next is lit with its finger on it, and the lights of the run burn over the keys as it goes
 * on. The first key begins it, as often as the player likes: after a run, after a slip, or once more before the second.
 */
internal class ScalePlay(host: StudioHost, stage: GameStage, world: GameWorld) :
  SheetDrill<HillView>(host, stage, world, "Run", ::HillView), ScaleDrill.Watcher {

  private val drill = host.scale()
  private var right = true
  private var keys = Scale.keys(true)
  private var fingers = Scale.fingers(true)
  /** How fast the player goes, in ms from key to key. */
  private var pace = PACE_MS
  /** A slip ended the last run, and the hand may still be playing on. */
  private var adrift = false
  /** The key it was, or -1. */
  private var slip = -1
  /** The last key that was heard, when, and which way the hand was going. */
  private var last = -1
  private var lastAt = 0L
  private var heading = 0

  override val running get() = drill.running
  /** The hands know this run: how the last one went can stay to be looked at. */
  override val behind = .45f

  override fun watch(on: Boolean) { drill.watcher = if (on) this else null }

  override fun open(step: Int, now: Long) {
    last = -1
    super.open(step, now)
  }

  override fun write(now: Long) {
    right = drill.pattern == Scale.Pattern.RIGHT
    keys = Scale.keys(right)
    fingers = Scale.fingers(right)
    adrift = false
    // Only as it opens may a key still be on its way down from something else.
    if (last >= 0) quietUntil = now
    sheet.write(right, stars(), if (drill.bpm > 0) Rhythm.beatMs(drill.bpm).roundToInt() else pace, now)
    ask(0, now)
  }

  /** So many runs in a row were as good as the step asks for. What was played before today counts, for as long as the step is not done. */
  private fun stars() = if (reached) Scale.MARK_RUNS else
    maxOf(drill.streak, if (host.stepDone(step)) 0 else (host.stepNear(step) * Scale.MARK_RUNS).roundToInt()).coerceAtMost(Scale.MARK_RUNS)

  /** The key of a [step] is lit with its finger on it, and the one after it faintly. On a wrong key is which it was. */
  private fun ask(step: Int, now: Long) {
    stage.keys.fit(listOfNotNull(keys.getOrNull(step + 1))) { midi ->
      if (midi == slip || midi !in keys) FallingStar.name(midi) else "${fingers[keys.indexOf(midi)]}"
    }
    stage.keys.ask(keys.getOrNull(step), Look.MINT, now)
  }

  override fun press(midi: Int, velocity: Int, at: Long, now: Long) {
    settle(now)
    val again = at - lastAt
    val passing = heard(midi, at) && adrift
    if (phase == Phase.PLAYING || now < quietUntil || midi != keys[0] || passing) return
    if (phase == Phase.TOLD) {
      if (reached || again < BOUNCE_MS) return
      next(now)
    }
    begin(midi, velocity, at, now)
  }

  /** The first key begins the run, and is the first of it. */
  private fun begin(midi: Int, velocity: Int, at: Long, now: Long) {
    adrift = false
    host.runDrill(step, true)
    begun(now)
    drill.noteOn(midi, velocity, at)
  }

  /** A key was heard. Returns whether the hand only came past it, playing on. */
  private fun heard(midi: Int, at: Long): Boolean {
    val move = midi - last
    val beside = last >= 0 && at - lastAt <= PLAYED_ON_MS && abs(move) in 1..4
    val passing = beside && move.sign == heading
    if (move != 0) heading = move.sign
    last = midi
    lastAt = at
    return passing
  }

  override fun played(step: Int, press: Scale.Press) {
    heard(press.midi, press.on)
    tell { now ->
      slip = -1
      sheet.played(step, now)
      strike(press.midi, sheet.at(step), Look.GOLD, now)
      ask(step + 1, now)
      world.heat((step + 1f) / Scale.NOTES)
    }
  }

  override fun slipped(step: Int, press: Scale.Press) {
    val passing = heard(press.midi, press.on)
    adrift = true
    tell { now ->
      slip = press.midi
      strike(slip, null, Look.CORAL, now, SLIP_MS)
      sheet.slipped(step, string(R.string.scale_came_next, Staff.letter(keys[step])), string(R.string.scale_back_to, Staff.letter(keys[0])), now)
      back(now)
      ask(0, now)
      // Whoever goes back to the first key without being told has begun anew with that.
      if (press.midi == keys[0] && !passing) begin(press.midi, press.velocity, press.on, now)
    }
  }

  override fun over(run: Scale.Run, streak: Int) {
    judged()
    // Whoever hurries is given more time.
    pace = (run.paceMs * if (run.lack == Scale.Lack.TIMING) 1.1f else 1f).roundToInt().coerceIn(QUICKEST_MS, SLOWEST_MS)
    tell { now ->
      sheet.over(run, stars(), string(R.string.rhythm_share, run.timingEvenness), string(R.string.scale_even), words(run), now)
      over(run.lack == null, now)
    }
  }

  /** The one thing there is to say of how it went. */
  private fun words(run: Scale.Run): String {
    fun at(step: Int) = Staff.letter(keys[step])
    return when (run.lack) {
      null -> string(if (reached) R.string.rhythm_step_done else R.string.scale_clean)
      Scale.Lack.FINGER -> run.wrongFingerStep.let { string(R.string.scale_takes, at(it), fingers[it]) }
      Scale.Lack.TIMING -> run.timedOff.let { (step, late) -> string(if (late > 0) R.string.scale_slow_into else R.string.scale_quick_into, at(step)) }
      Scale.Lack.STRIKING -> run.struckOff.let { (step, loud) -> string(if (loud > 0) R.string.scale_loud_on else R.string.scale_soft_on, at(step)) }
      Scale.Lack.CROSSING -> string(if ((run.crossingStrength ?: 0) > 0) R.string.scale_loud_crossing else R.string.scale_soft_crossing)
      else -> string(R.string.scale_join)
    }
  }

  override fun picture(phase: Phase, there: Float, now: Long, animate: Boolean) = sheet.tell(there, now, animate)

  companion object {
    /** Until the player has shown how fast they go. */
    private const val PACE_MS = 480
    private const val QUICKEST_MS = 220
    private const val SLOWEST_MS = 900
    /** A key this soon after the one beside it is the same sweep of the hand going on, as in Runs. */
    private const val PLAYED_ON_MS = 1000L
    /** So long a wrong key stays lit. */
    private const val SLIP_MS = 900L
    /** The last key of a run is its first as well: sooner than this it only bounced. */
    private const val BOUNCE_MS = 250L
  }
}
