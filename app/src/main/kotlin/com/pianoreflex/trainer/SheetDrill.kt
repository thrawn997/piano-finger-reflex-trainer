package com.pianoreflex.trainer

import android.content.Context
import androidx.xr.runtime.math.Vector3
import kotlin.math.pow

/**
 * A drill that is played from a sheet over the keys. Afterwards the sheet goes up, with what became of it still on it, and makes room for the
 * next. What is played and judged is the app's: it tells of it, and that is seen with the next picture.
 */
internal abstract class SheetDrill<V : SheetView>(protected val host: StudioHost, protected val stage: GameStage, protected val world: GameWorld,
  private val name: String, private val blank: (Context) -> V) : StageDrill {
  protected enum class Phase { READY, PLAYING, TOLD }

  /** The sheet that is played from and the one before it, which change places. */
  private var sheets = emptyList<Picture<V>>()
  private var on = 0
  protected val sheet get() = sheets[on].view
  private val before get() = sheets[1 - on]

  protected var step = 0
    private set
  protected var phase = Phase.READY
    private set
  private var phaseAt = 0L
  /** Until when no key begins anything. */
  protected var quietUntil = 0L
  /** Since when the sheet that is to be played from is there. */
  private var shownAt = 0L
  /** Since when the sheet before is on its way up, or going out, or 0. */
  private var risenAt = 0L
  private var fadedAt = 0L
  /** The step of the path has been reached with what was played last. */
  protected var reached = false
    private set
  /** What the drill has told since the last picture. */
  private val told = ArrayDeque<(Long) -> Unit>()

  /** How much of the sheet before is still there while the next is played. */
  protected open val behind = 0f
  /** The drill is being played. */
  protected abstract val running: Boolean

  /** From here on the drill tells this of what is played, or no longer. */
  protected abstract fun watch(on: Boolean)
  /** What is to be played next is written on the sheet. */
  protected abstract fun write(now: Long)
  /** The next picture of the sheet, of which so much is there, before it is begun, while it is [running] and once it is over. */
  protected abstract fun picture(phase: Phase, there: Float, now: Long, animate: Boolean)

  protected fun string(id: Int, vararg with: Any) = stage.context.getString(id, *with)

  override fun make() {
    // The hands are on the keys all the while.
    stage.keys.past = true
    if (sheets.isEmpty()) sheets = List(2) { stage.picture(blank(stage.context), SheetView.W / 1000f, SheetView.H / 1000f, PER_METRE, "$name ${it + 1}") }
  }

  override fun lay() {
    if (sheets.isEmpty()) return
    stage.stand(sheets[on], stage.at(0f, UP, BACK))
    rise(1f)
  }

  /** The sheet before is [way] up to its place over the other. */
  private fun rise(way: Float) {
    val from = stage.at(0f, UP, BACK)
    val to = stage.at(0f, BEFORE_UP, BEFORE_BACK)
    stage.stand(before, from + (to - from) * way, 1f + (BEFORE_SIZE - 1f) * way)
  }

  override fun open(step: Int, now: Long) {
    this.step = step
    watch(true)
    told.clear()
    before.show(false)
    risenAt = 0L
    fadedAt = 0L
    host.setUpDrill(step, false)
    ready(now)
  }

  /** What comes next is there to be read through. */
  private fun ready(now: Long) {
    phase = Phase.READY
    phaseAt = now
    shownAt = if (risenAt == now) now + COMES_AFTER_MS else now
    quietUntil = now + GUARD_MS
    reached = false
    write(now)
    sheet.tell(0f, now, GameStage.animate)
    stage.stand(sheets[on], stage.at(0f, UP, BACK))
    sheets[on].show(true)
    world.heat(0f)
  }

  /** The sheet that was played goes up, and the other takes its place. */
  protected fun next(now: Long) {
    on = 1 - on
    risenAt = now
    fadedAt = 0L
    host.setUpDrill(step, true)
    ready(now)
  }

  /** It is begun. */
  protected fun begun(now: Long) {
    phase = Phase.PLAYING
    phaseAt = now
    sheet.begin()
    if (risenAt != 0L) fadedAt = now
  }

  /** It is to be begun again, from the same sheet. */
  protected fun back(now: Long) {
    phase = Phase.READY
    phaseAt = now
    world.heat(0f)
  }

  /** It has been played to the end: [well], or not so well. */
  protected fun over(well: Boolean, now: Long) {
    phase = Phase.TOLD
    phaseAt = now
    if (well) world.cleared()
    if (reached) {
      world.best()
      host.songFanfare(3)
    } else if (well) host.milestoneChime(1)
  }

  /** The app has judged what was played, and knows whether the step has been reached with it. */
  protected fun judged() { reached = (host.roundResult()?.reached ?: 0) > 0 }

  protected fun tell(what: (Long) -> Unit) { told += what }

  /** What has been told is seen. */
  protected fun settle(now: Long) { while (told.isNotEmpty()) told.removeFirst()(now) }

  /** Where something on the sheet is, on the stage: [at] is how far it is from the middle of the sheet. */
  protected fun place(at: Spot) = stage.at(0f, UP, BACK).let { it + stage.facing(it) * Vector3(at.x, at.y, 0f) * stage.size }

  /** Light goes from a key to its place on the sheet, and burns in the key and on the water. */
  protected fun strike(midi: Int, to: Spot?, hue: Int, now: Long, ms: Long = LIT_MS) {
    if (to != null) stage.ray(stage.placement.top(midi), place(to), hue, now)
    stage.keys.strike(midi, hue, now, ms)
    world.mark(midi, hue and 0xffffff)
  }

  override fun frame(now: Long): Boolean {
    settle(now)
    val animate = GameStage.animate
    fun since(at: Long, ms: Float) = if (animate) ((now - at) / ms).coerceIn(0f, 1f) else 1f
    // Stopped from somewhere else, it can be begun again.
    if (phase == Phase.PLAYING && !running) ready(now)
    if (phase == Phase.TOLD && now - phaseAt >= if (reached) DONE_MS else READ_MS) {
      if (reached) return false
      next(now)
    }
    picture(phase, since(shownAt, FADE_MS), now, animate)
    if (risenAt != 0L) {
      val way = 1f - (1f - since(risenAt, RISE_MS)).pow(3)
      rise(way)
      // Up there it is still to be read, but the next one is what to look at.
      val high = 1f - (1f - BEFORE_LIGHT) * way
      val left = if (fadedAt == 0L) high else high + (behind - high) * since(fadedAt, FADE_MS)
      before.view.tell(left, now, animate)
      if (left == 0f) {
        before.show(false)
        risenAt = 0L
      }
    }
    stage.frame(now, animate)
    return true
  }

  override fun leave() {
    watch(false)
    told.clear()
    host.runDrill(step, false)
    risenAt = 0L
  }

  companion object {
    /** Where the card of the console stands, and is folded away: over its strip, as near to that as it can be, so that eyes see it and the keys at once. */
    const val UP = .242f
    const val BACK = .262f
    /** The one before stands over that, smaller. */
    private const val BEFORE_UP = .380f
    private const val BEFORE_BACK = .300f
    private const val BEFORE_SIZE = .72f
    private const val BEFORE_LIGHT = .70f
    private const val PER_METRE = 2400f
    private const val LIT_MS = 260L
    /** Keys are still being let go as it opens, and at the end of a phrase: none of them begins the next. */
    const val GUARD_MS = 700L
    private const val READ_MS = 1600L
    const val DONE_MS = 3400L
    private const val RISE_MS = 620f
    private const val COMES_AFTER_MS = 260L
    private const val FADE_MS = 320f
  }
}
