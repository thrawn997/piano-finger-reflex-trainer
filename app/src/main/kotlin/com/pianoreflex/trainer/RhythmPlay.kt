package com.pianoreflex.trainer

import androidx.xr.runtime.math.Vector3
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow

/**
 * Phrases in rhythm, standing over the keys like music on a stand. Any key begins the count, and a light goes along the notes with the
 * click. Afterwards the sheet goes up, with what became of each note still on it, and makes room for the next.
 */
internal class RhythmPlay(private val host: StudioHost, private val stage: GameStage, private val world: GameWorld) : StageDrill, RhythmDrill.Watcher {
  private enum class Phase { READY, PLAYING, TOLD }

  private val drill = host.rhythm()
  /** The sheet that is played from and the one before it, which change places. */
  private var sheets = emptyList<Picture<PhraseView>>()
  private var on = 0
  private val sheet get() = sheets[on]
  private val before get() = sheets[1 - on]

  private var step = 0
  private var phase = Phase.READY
  private var phaseAt = 0L
  private var quietUntil = 0L
  /** Since when the sheet before is on its way up, or going out, or 0. */
  private var risenAt = 0L
  private var fadedAt = 0L
  private var beat = Int.MIN_VALUE
  private var reached = false
  private var answered = BooleanArray(0)
  /** What the drill has told since the last picture. */
  private val told = ArrayDeque<(Long) -> Unit>()

  private fun string(id: Int, vararg with: Any) = stage.context.getString(id, *with)

  override fun make() {
    if (sheets.isEmpty()) sheets = List(2) { stage.picture(PhraseView(stage.context), PhraseShape.W / 1000f, PhraseShape.H / 1000f, PER_METRE, "Phrase ${it + 1}") }
  }

  override fun lay() {
    if (sheets.isEmpty()) return
    stage.stand(sheet, stage.at(0f, SHEET_UP, SHEET_BACK))
    rise(1f)
  }

  /** The sheet before is [way] up to its place over the other. */
  private fun rise(way: Float) {
    val from = stage.at(0f, SHEET_UP, SHEET_BACK)
    val to = stage.at(0f, BEFORE_UP, BEFORE_BACK)
    stage.stand(before, from + (to - from) * way, 1f + (BEFORE_SIZE - 1f) * way)
  }

  override fun open(step: Int, now: Long) {
    this.step = step
    drill.watcher = this
    told.clear()
    before.show(false)
    risenAt = 0L
    fadedAt = 0L
    ready(false, now)
  }

  /** The next phrase is there to be read through. */
  private fun ready(again: Boolean, now: Long) {
    host.setUpDrill(step, again)
    drill.next()
    answered = BooleanArray(drill.phrase.notes.size)
    phase = Phase.READY
    phaseAt = now
    quietUntil = now + GUARD_MS
    beat = Int.MIN_VALUE
    sheet.view.write(drill.phrase, drill.bpm, now)
    sheet.view.tell(0f, 0f, now, GameStage.animate)
    stage.stand(sheet, stage.at(0f, SHEET_UP, SHEET_BACK))
    sheet.show(true)
    world.heat(0f)
  }

  override fun press(midi: Int, now: Long) {
    if (phase != Phase.READY || now < quietUntil) return
    host.runDrill(step, true)
    phase = Phase.PLAYING
    phaseAt = now
    sheet.view.begin()
    if (risenAt != 0L) fadedAt = now
  }

  override fun played(index: Int, press: Rhythm.Press, offsetMs: Int) {
    told += { now ->
      val first = index >= 0 && !answered[index]
      if (first) answered[index] = true
      val hue = if (first && abs(offsetMs) <= Rhythm.NEAR_MS) Look.GOLD else Look.CORAL
      sheet.view.played(index, press, offsetMs, now)
      if (first) stage.ray(stage.placement.top(press.midi), place(index), hue, now)
      stage.keys.strike(press.midi, hue, now, LIT_MS)
      world.mark(press.midi, hue and 0xffffff)
    }
  }

  override fun over(result: Rhythm.Result) {
    reached = (host.roundResult()?.reached ?: 0) > 0
    told += { now ->
      phase = Phase.TOLD
      phaseAt = now
      sheet.view.over(result, string(R.string.rhythm_share, result.nearShare), string(R.string.rhythm_in_time), words(result), now)
      if (result.nearShare >= Rhythm.MARK_SHARE) world.cleared()
      if (reached) {
        world.best()
        host.songFanfare(3)
      } else if (result.nearShare >= Rhythm.MARK_SHARE) host.milestoneChime(1)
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

  /** Where the note [index] stands, on the stage. */
  private fun place(index: Int): Vector3 {
    val middle = stage.at(0f, SHEET_UP, SHEET_BACK)
    val at = sheet.view.at(index)
    return middle + stage.facing(middle) * Vector3(at.x, at.y, 0f) * stage.size
  }

  override fun frame(now: Long): Boolean {
    while (told.isNotEmpty()) told.removeFirst()(now)
    val animate = GameStage.animate
    fun since(at: Long, ms: Float) = if (animate) ((now - at) / ms).coerceIn(0f, 1f) else 1f
    when (phase) {
      Phase.READY -> sheet.view.tell(0f, since(phaseAt + if (risenAt == phaseAt) COMES_AFTER_MS else 0L, FADE_MS), now, animate)
      Phase.PLAYING -> {
        // Stopped from somewhere else, it can be begun again.
        if (!drill.running) ready(false, now)
        val at = ((now - drill.start) / Rhythm.beatMs(drill.bpm)).toFloat()
        if (phase == Phase.PLAYING) {
          land(floor(at).toInt())
          sheet.view.tell(at, 1f, now, animate)
        }
      }
      Phase.TOLD -> {
        sheet.view.tell(drill.phrase.beats.toFloat(), 1f, now, animate)
        if (now - phaseAt >= if (reached) DONE_MS else READ_MS) {
          if (reached) return false
          on = 1 - on
          risenAt = now
          fadedAt = 0L
          ready(true, now)
        }
      }
    }
    if (risenAt != 0L) {
      val way = 1f - (1f - since(risenAt, RISE_MS)).pow(3)
      rise(way)
      // Up there it is still to be read, but the next one is what to look at.
      val left = (1f - (1f - BEFORE_LIGHT) * way) * if (fadedAt == 0L) 1f else 1f - since(fadedAt, FADE_MS)
      before.view.tell(drill.phrase.beats.toFloat(), left, now, animate)
      if (left == 0f) {
        before.show(false)
        risenAt = 0L
      }
    }
    stage.frame(now, animate)
    return true
  }

  /** The light comes down on a beat, and the water under it rings. */
  private fun land(whole: Int) {
    if (whole == beat || whole < -drill.metre || whole >= drill.phrase.beats) return
    beat = whole
    val x = PhraseShape.x(drill.phrase, max(0, whole).toFloat()) - PhraseShape.W / 2f
    world.splash(x / 1000f * stage.size, Glow.PLAIN)
    // As it goes on in time the water gets livelier.
    val due = drill.phrase.notes.count { it.beat < whole }
    if (due > 0) world.heat(sheet.view.inTime / due.toFloat() * due / drill.phrase.notes.size)
  }

  override fun leave() {
    drill.watcher = null
    told.clear()
    if (drill.running) host.runDrill(step, false)
    risenAt = 0L
  }

  companion object {
    /** Where the card of the console stands, and is folded away: over its strip. */
    const val SHEET_UP = .250f
    const val SHEET_BACK = .262f
    /** The one before stands over that, smaller. */
    const val BEFORE_UP = .386f
    const val BEFORE_BACK = .300f
    private const val BEFORE_SIZE = .72f
    private const val BEFORE_LIGHT = .70f
    private const val PER_METRE = 2400f
    private const val LIT_MS = 260L
    /** The keys are still being let go as a phrase ends: none of them begins the next. */
    const val GUARD_MS = 700L
    private const val READ_MS = 1600L
    const val DONE_MS = 3400L
    private const val RISE_MS = 620f
    private const val COMES_AFTER_MS = 260L
    private const val FADE_MS = 320f
  }
}
