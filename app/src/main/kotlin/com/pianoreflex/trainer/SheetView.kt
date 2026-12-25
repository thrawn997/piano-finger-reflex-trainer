package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import androidx.core.graphics.withSave
import kotlin.math.pow

/**
 * One go of a drill as it stands over the keys, like music on a stand: it is read through, then played from, and in the end it says how it
 * went. Everything on it is in millimetres.
 */
internal abstract class SheetView(context: Context) : View(context) {
  protected enum class State { READY, PLAYING, OVER }

  protected val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  protected val text = Lettering(context)
  protected val path = Path()
  protected var state = State.READY
    private set
  protected var now = 0L
    private set
  protected var endedAt = 0L
    private set
  protected var animate = true
    private set
  /** How much of it is there, from 0 to 1. */
  protected var strength = 1f
    private set
  private var figure = ""
  private var unit = ""
  private var words = ""

  /** From where to where it may be written on, and how much of that the words may take that it ends with. */
  protected abstract val left: Float
  protected abstract val right: Float
  protected abstract val room: Float

  /** It is there to be read through, with nothing of it played. */
  protected fun fresh(description: String, now: Long) {
    figure = ""
    words = ""
    wait(description, now)
  }

  /** It waits to be begun, or begun again. */
  protected fun wait(description: String, now: Long) {
    state = State.READY
    this.now = now
    contentDescription = description
    invalidate()
  }

  open fun begin() { state = State.PLAYING }

  /** It is over: how it went as a [figure] of a [unit], and what there is to say of it in a few [words]. */
  protected fun over(figure: String, unit: String, words: String, now: Long) {
    state = State.OVER
    endedAt = now
    this.figure = figure
    this.unit = unit
    this.words = words
    contentDescription = "$figure $unit $words".trim()
    invalidate()
  }

  /** The next picture. */
  fun tell(strength: Float, now: Long, animate: Boolean) {
    // Read through and lying there, it does not change any more.
    val still = state == State.OVER && now - endedAt > SETTLED_MS && strength == this.strength
    this.now = now
    this.animate = animate
    this.strength = strength
    if (!still) invalidate()
  }

  protected fun since(at: Long, ms: Float) = if (animate) ((now - at) / ms).coerceIn(0f, 1f) else 1f

  protected fun line(color: Int, wide: Float, light: Float = 1f) {
    ink.style = Paint.Style.STROKE
    ink.strokeCap = Paint.Cap.ROUND
    ink.strokeWidth = wide
    ink.color = faded(color, light * strength)
  }

  protected fun solid(color: Int, light: Float = 1f) {
    ink.style = Paint.Style.FILL
    ink.color = faded(color, light * strength)
  }

  protected fun lit(color: Int, light: Float = 1f) = faded(color, light * strength)

  override fun onDraw(canvas: Canvas) {
    if (strength <= 0f) return
    canvas.withSave {
      scale(width / W, height / H)
      solid(Look.INK, .80f)
      drawRoundRect(1f, 1f, W - 1f, H - 1f, ROUND, ROUND, ink)
      line(Look.EDGE, 1.1f, .75f)
      drawRoundRect(1f, 1f, W - 1f, H - 1f, ROUND, ROUND, ink)
      draw(this, state)
      if (state == State.OVER) told(this)
    }
  }

  /** What stands on it. */
  protected abstract fun draw(c: Canvas, state: State)

  private fun told(c: Canvas) {
    val pop = 1f - (1f - since(endedAt, 300f)).pow(3)
    val wide = text.write(c, figure, left, 38f, 34f * (.7f + .3f * pop), lit(Color.WHITE), align = Paint.Align.LEFT)
    text.write(c, unit, left + wide + 7f, 38f, 17f, lit(Look.SOFT, pop), false, Paint.Align.LEFT)
    text.write(c, words, right, 36f, 17f, lit(Look.GOLD, pop), align = Paint.Align.RIGHT, room = room)
  }

  companion object {
    const val W = 500f
    const val H = 150f
    private const val ROUND = 12f
    private const val SETTLED_MS = 900L
  }
}
