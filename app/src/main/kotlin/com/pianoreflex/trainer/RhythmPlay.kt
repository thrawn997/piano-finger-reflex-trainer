package com.pianoreflex.trainer

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * Phrases in rhythm, standing over the keys. Any key begins the count, and a light goes along the notes with the click. Afterwards what became
 * of each note is on them, and the next phrase takes its place.
 */
internal class RhythmPlay(host: StudioHost, stage: GameStage, world: GameWorld) :
  SheetDrill<PhraseView>(host, stage, world, "Phrase", ::PhraseView), RhythmDrill.Watcher {

  private val drill = host.rhythm()
  private var beat = Int.MIN_VALUE
  private var answered = BooleanArray(0)

  override val running get() = drill.running

  override fun watch(on: Boolean) { drill.watcher = if (on) this else null }

  override fun write(now: Long) {
    drill.next()
    answered = BooleanArray(drill.phrase.notes.size)
    beat = Int.MIN_VALUE
    sheet.write(drill.phrase, drill.bpm, now)
  }

  override fun press(midi: Int, velocity: Int, at: Long, now: Long) {
    if (phase != Phase.READY || now < quietUntil) return
    host.runDrill(step, true)
    begun(now)
  }

  override fun played(index: Int, press: Rhythm.Press, offsetMs: Int) = tell { now ->
    val first = index >= 0 && !answered[index]
    if (first) answered[index] = true
    sheet.played(index, press, offsetMs, now)
    strike(press.midi, if (first) sheet.at(index) else null, if (first && abs(offsetMs) <= Rhythm.NEAR_MS) Look.GOLD else Look.CORAL, now)
  }

  override fun over(result: Rhythm.Result) {
    judged()
    tell { now ->
      sheet.over(result, string(R.string.rhythm_share, result.nearShare), string(R.string.rhythm_in_time), words(result), now)
      over(result.nearShare >= Rhythm.MARK_SHARE, now)
    }
  }

  /** The one thing there is to say of how it went. */
  private fun words(result: Rhythm.Result): String {
    val bias = result.bias ?: 0
    val out = result.notes - result.played
    return when {
      reached -> string(R.string.rhythm_step_done)
      result.played == 0 -> string(R.string.rhythm_nothing)
      abs(bias) >= Rhythm.BIAS_MS -> string(if (bias < 0) R.string.rhythm_mostly_early else R.string.rhythm_mostly_late)
      out > 1 -> string(R.string.rhythm_left_out, out)
      result.longHeld < result.longNotes -> string(R.string.rhythm_hold_longer)
      result.nearShare >= Rhythm.MARK_SHARE -> string(R.string.rhythm_on_the_beat)
      else -> string(R.string.rhythm_listen)
    }
  }

  override fun picture(phase: Phase, there: Float, now: Long, animate: Boolean) {
    val at = when (phase) {
      Phase.READY -> 0f
      Phase.PLAYING -> ((now - drill.start) / Rhythm.beatMs(drill.bpm)).toFloat().also { land(floor(it).toInt()) }
      Phase.TOLD -> drill.phrase.beats.toFloat()
    }
    sheet.tell(at, there, now, animate)
  }

  /** The light comes down on a beat, and the water under it rings. */
  private fun land(whole: Int) {
    if (whole == beat || whole < -drill.metre || whole >= drill.phrase.beats) return
    beat = whole
    val x = PhraseShape.x(drill.phrase, max(0, whole).toFloat()) - SheetView.W / 2f
    world.splash(x / 1000f * stage.size, Glow.PLAIN)
    // As it goes on in time the water gets livelier.
    val due = drill.phrase.notes.count { it.beat < whole }
    if (due > 0) world.heat(sheet.inTime / due.toFloat() * due / drill.phrase.notes.size)
  }
}
