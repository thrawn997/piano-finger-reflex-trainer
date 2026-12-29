package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.abs

/**
 * Draggable in-app floating pitch window for phones and tablets (mounted lazily inside `R.id.pages`
 * only while enabled and outside XR Full Space). Requires no system overlay permission.
 */
internal class FloatingPitchOverlay(
  private val activity: MainActivity,
  private val container: FrameLayout,
  private val monitor: HumPitchMonitor,
  private val onClose: () -> Unit,
) {
  private var wrapper: DraggableFrame? = null
  private var compose: ComposeView? = null
  private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> clamp() }

  val isAttached: Boolean get() = wrapper?.parent === container

  fun setVisible(visible: Boolean) {
    if (!visible) {
      detach()
      return
    }
    if (isAttached) return
    val frame = DraggableFrame(activity, container)
    val density = activity.resources.displayMetrics.density
    val widthPx = Math.round(WIDTH_DP * density)
    val heightPx = Math.round(HEIGHT_DP * density)
    val marginPx = Math.round(MARGIN_DP * density)

    val view = ComposeView(activity).apply {
      setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
      setViewTreeLifecycleOwner(activity)
      setViewTreeViewModelStoreOwner(activity)
      setViewTreeSavedStateRegistryOwner(activity)
      setContent {
        BoxWithConstraints(Modifier.fillMaxSize()) {
          val scaledDensity = (constraints.maxWidth / WIDTH_DP).takeIf { it > 0f } ?: LocalDensity.current.density
          CompositionLocalProvider(LocalDensity provides Density(scaledDensity, 1f)) {
            StudioTheme {
              PitchMonitorCard(monitor.snapshot, onClose, compact = true)
            }
          }
        }
      }
    }
    frame.setBackgroundColor(Color.TRANSPARENT)
    frame.elevation = 10f * density
    frame.setViewTreeLifecycleOwner(activity)
    frame.setViewTreeViewModelStoreOwner(activity)
    frame.setViewTreeSavedStateRegistryOwner(activity)
    frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

    val params = FrameLayout.LayoutParams(widthPx, heightPx, Gravity.TOP or Gravity.END).apply {
      topMargin = marginPx
      marginEnd = marginPx
    }
    container.addView(frame, params)
    container.addOnLayoutChangeListener(layoutListener)
    wrapper = frame
    compose = view
  }

  fun detach() {
    container.removeOnLayoutChangeListener(layoutListener)
    val frame = wrapper
    val view = compose
    wrapper = null
    compose = null
    if (view != null) {
      try { view.disposeComposition() } catch (_: RuntimeException) {}
    }
    if (frame != null) {
      container.removeView(frame)
    }
  }

  private fun clamp() {
    wrapper?.clampToBounds()
  }

  private class DraggableFrame(context: Context, private val host: FrameLayout) : FrameLayout(context) {
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var startTransX = 0f
    private var startTransY = 0f
    private var dragging = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
      when (ev.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          downRawX = ev.rawX
          downRawY = ev.rawY
          startTransX = translationX
          startTransY = translationY
          dragging = false
        }
        MotionEvent.ACTION_MOVE -> {
          if (abs(ev.rawX - downRawX) > touchSlop || abs(ev.rawY - downRawY) > touchSlop) {
            dragging = true
            return true
          }
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
          dragging = false
        }
      }
      return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
      when (ev.actionMasked) {
        MotionEvent.ACTION_MOVE -> {
          if (dragging) {
            translationX = startTransX + (ev.rawX - downRawX)
            translationY = startTransY + (ev.rawY - downRawY)
            clampToBounds()
            return true
          }
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
          if (dragging) {
            dragging = false
            clampToBounds()
            return true
          }
        }
      }
      return super.onTouchEvent(ev)
    }

    fun clampToBounds() {
      val hostW = host.width
      val hostH = host.height
      if (hostW <= 0 || hostH <= 0 || width <= 0 || height <= 0) return
      val minLeft = host.paddingLeft
      val minTop = host.paddingTop
      val maxRight = hostW - host.paddingRight
      val maxBottom = hostH - host.paddingBottom
      val curLeft = left + translationX
      val curTop = top + translationY
      val clampedLeft = curLeft.coerceIn(minLeft.toFloat(), (maxRight - width).coerceAtLeast(minLeft).toFloat())
      val clampedTop = curTop.coerceIn(minTop.toFloat(), (maxBottom - height).coerceAtLeast(minTop).toFloat())
      translationX = clampedLeft - left
      translationY = clampedTop - top
    }
  }

  companion object {
    const val WIDTH_DP = 236f
    const val HEIGHT_DP = 156f
    private const val MARGIN_DP = 12f
  }
}
