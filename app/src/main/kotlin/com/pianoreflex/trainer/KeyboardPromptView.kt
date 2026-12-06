package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.graphics.withScale
import kotlin.math.min

internal data class KeyboardPrompt(val note: String, val hand: String, val detail: String)

/** A compact music-stand label. Size all lettering relative to the physical panel on the piano. */
internal class KeyboardPromptView(context: Context) : View(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
  private var prompt: KeyboardPrompt? = null

  override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
    super.onInitializeAccessibilityNodeInfo(info)
    if (isClickable) info.addAction(AccessibilityNodeInfo.AccessibilityAction(
      AccessibilityNodeInfo.ACTION_CLICK, context.getString(R.string.guide_show_hint)))
  }

  fun offerHint(available: Boolean) {
    if (isClickable == available) return
    isClickable = available
    isFocusable = available
    invalidate()
  }

  fun display(value: KeyboardPrompt) {
    if (prompt == value) return
    prompt = value
    contentDescription = listOf(value.hand, value.note, value.detail).filter { it.isNotEmpty() }.joinToString(", ")
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    val cue = prompt ?: return
    canvas.withScale(width / 300f, height / 96f) {
      ink.color = Color.rgb(17, 29, 39)
      drawRoundRect(1f, 1f, 299f, 95f, 18f, 18f, ink)
      ink.color = Color.rgb(163, 224, 245)
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = 2f
      drawRoundRect(2f, 2f, 298f, 94f, 17f, 17f, ink)
      ink.style = Paint.Style.FILL
      ink.textAlign = Paint.Align.CENTER
      ink.textSize = 72f
      ink.color = Color.WHITE
      drawText(cue.note, 48f, 48f - (ink.ascent() + ink.descent()) / 2f, ink)
      ink.textAlign = Paint.Align.LEFT
      fun line(text: String, baseline: Float, size: Float, color: Int) {
        ink.textSize = size
        ink.textSize *= min(1f, 158f / ink.measureText(text))
        ink.color = color
        drawText(text, 94f, baseline, ink)
      }
      line(cue.hand, if (cue.detail.isEmpty()) 60f else 45f, 32f, Color.WHITE)
      if (cue.detail.isNotEmpty()) line(cue.detail, 75f, 24f, Color.rgb(181, 235, 255))
      if (isClickable) {
        ink.color = Color.rgb(163, 224, 245)
        ink.style = Paint.Style.STROKE
        drawCircle(274f, 48f, 14f, ink)
        ink.style = Paint.Style.FILL
        ink.textAlign = Paint.Align.CENTER
        ink.textSize = 21f
        drawText("?", 274f, 48f - (ink.ascent() + ink.descent()) / 2f, ink)
      }
    }
  }
}
