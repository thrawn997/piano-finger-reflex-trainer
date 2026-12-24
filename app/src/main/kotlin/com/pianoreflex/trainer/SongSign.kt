package com.pianoreflex.trainer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import androidx.core.graphics.withScale

/**
 * Beside the road while a song is played: how far it has come, how many right keys there have been in a row,
 * and the way to stop. It is for a glance and says nothing that has to be read to go on playing.
 */
internal class SongSign(context: Context, stop: () -> Unit) : ViewGroup(context) {
  private val bold = Look.bold(context)
  private val semibold = Look.semibold(context)
  private val medium = Look.medium(context)
  private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG)
  private val box = RectF()
  private val go = LinearGradient(LEFT, 0f, W - LEFT, 0f, Look.MINT, Look.AQUA, Shader.TileMode.CLAMP)

  private var title = ""
  private var shown = ""
  private var played = 0
  private var notes = 0
  private var row = 0
  private var heard = false
  /** The number gives a little jump when it goes up. */
  private var jump = 0f
  private var jumping: ValueAnimator? = null

  val stop = HoverTarget(context, this).also {
    it.contentDescription = context.getString(R.string.song_stop)
    it.isFocusable = true
    it.setOnClickListener {
      val taps = PanelTaps.of(context)
      if (!taps.stray(this)) {
        taps.taken(this)
        stop()
      }
    }
    addView(it)
  }

  init { setWillNotDraw(false) }

  /**
   * @param title the song, or which time round a loop this is.
   * @param row right keys in a row, the last of them just now.
   * @param heard the song plays itself, and nothing is counted.
   */
  fun tell(title: String, played: Int, notes: Int, row: Int, heard: Boolean = false) {
    if (title == this.title && played == this.played && notes == this.notes && row == this.row && heard == this.heard) return
    if (title != this.title) shown = ""
    val higher = row > this.row && row >= SpatialSongs.STREAK_SHOWN
    this.title = title
    this.played = played
    this.notes = notes
    this.row = row
    this.heard = heard
    contentDescription = if (heard) title + ". " + context.getString(R.string.song_heard) else
      title + ". " + context.getString(R.string.song_sign_played, played, notes) +
        if (row >= SpatialSongs.STREAK_SHOWN) ". " + context.getString(R.string.song_sign_row_desc, row) else ""
    jumping?.cancel()
    jump = 0f
    if (higher && ValueAnimator.areAnimatorsEnabled()) jumping = ValueAnimator.ofFloat(1f, 0f).apply {
      duration = 200L
      interpolator = DecelerateInterpolator()
      addUpdateListener { jump = it.animatedValue as Float; invalidate() }
      start()
    }
    invalidate()
  }

  override fun onDetachedFromWindow() {
    jumping?.cancel()
    super.onDetachedFromWindow()
  }

  override fun onMeasure(widthSpec: Int, heightSpec: Int) = setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec))

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val sx = (r - l) / W
    val sy = (b - t) / H
    stop.layout(Math.round((STOP_X - 46f) * sx), Math.round((STOP_Y - 44f) * sy), Math.round((STOP_X + 46f) * sx), Math.round((STOP_Y + 44f) * sy))
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    canvas.withScale(width / W, height / H) {
      val hot = row >= SpatialSongs.CHEER_EVERY
      box.set(1.5f, 1.5f, W - 1.5f, H - 1.5f)
      fill(Look.FIELD)
      drawRoundRect(box, ROUND, ROUND, ink)
      edge(if (hot) Look.GOLD else Look.EDGE, 3f)
      drawRoundRect(box, ROUND - 1.5f, ROUND - 1.5f, ink)

      fill(Color.WHITE)
      ink.typeface = semibold
      ink.textSize = 24f
      if (shown.isEmpty()) shown = TextUtils.ellipsize(title, ink, W - 2 * LEFT, TextUtils.TruncateAt.END).toString()
      drawText(shown, LEFT, 40f, ink)

      box.set(LEFT, 57f, W - LEFT, 67f)
      fill(ColorUtils.setAlphaComponent(Look.EDGE, 90))
      drawRoundRect(box, 5f, 5f, ink)
      val far = if (notes == 0) 0f else played.toFloat() / notes
      if (far > 0f) {
        box.right = LEFT + (W - 2 * LEFT) * far.coerceAtLeast(.035f)
        fill(Color.WHITE)
        ink.shader = go
        drawRoundRect(box, 5f, 5f, ink)
        ink.shader = null
      }
      count(this, hot)
      halt(this)
    }
  }

  /** The largest thing on it: right keys in a row, once there are a few, and until then how many have been played. */
  private fun count(c: Canvas, hot: Boolean) {
    if (heard) {
      fill(Look.SKY)
      ink.typeface = semibold
      ink.textSize = 34f
      c.drawText(context.getString(R.string.song_heard), LEFT, 137f, ink)
      return
    }
    val streak = row >= SpatialSongs.STREAK_SHOWN
    val number = (if (streak) row else played).toString()
    fill(if (hot) Look.GOLD else if (streak) Look.MINT else Color.WHITE)
    ink.typeface = bold
    ink.fontFeatureSettings = EVEN_FIGURES
    ink.textSize = 66f
    val wide = ink.measureText(number)
    val big = 1f + .16f * jump
    c.withSave {
      scale(big, big, LEFT + wide / 2, 124f)
      drawText(number, LEFT, 147f, ink)
    }
    ink.fontFeatureSettings = null
    fill(Look.SOFT)
    ink.typeface = medium
    ink.textSize = 23f
    c.drawText(if (streak) context.getString(R.string.song_sign_row) else context.getString(R.string.song_sign_of, notes), LEFT + wide + 12f, 147f, ink)
  }

  private fun halt(c: Canvas) {
    val over = stop.isHovered
    val down = stop.isPressed
    fill(if (down) ColorUtils.blendARGB(Look.RAISED, Color.WHITE, .3f) else Look.RAISED)
    c.drawCircle(STOP_X, STOP_Y, STOP_R, ink)
    edge(if (over || down) Color.WHITE else Look.EDGE, if (over || down) 4f else 3f)
    c.drawCircle(STOP_X, STOP_Y, STOP_R - 1.5f, ink)
    fill(Color.WHITE)
    box.set(STOP_X - 12f, STOP_Y - 12f, STOP_X + 12f, STOP_Y + 12f)
    c.drawRoundRect(box, 4f, 4f, ink)
  }

  private fun fill(color: Int) {
    ink.style = Paint.Style.FILL
    ink.color = color
  }

  private fun edge(color: Int, width: Float) {
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = width
    ink.color = color
  }

  companion object {
    const val W = 360f
    const val H = 176f
    const val ROUND = 34f
    private const val LEFT = 24f
    private const val STOP_R = 38f
    private const val STOP_X = W - 24f - STOP_R
    private const val STOP_Y = 122f
  }
}
