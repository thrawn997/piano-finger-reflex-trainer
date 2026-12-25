package com.pianoreflex.trainer

import android.os.Looper
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.time.Duration
import org.robolectric.Shadows.shadowOf

/** Lays [content] out as a panel of the console is, [units] across, and hands it to [then] once it has come to rest. */
internal fun <T> asPanel(activity: MainActivity, units: Float, width: Int, height: Int, content: @Composable () -> Unit, then: (ComposeView) -> T): T {
  val host = FrameLayout(activity).apply {
    setViewTreeLifecycleOwner(activity)
    setViewTreeViewModelStoreOwner(activity)
    setViewTreeSavedStateRegistryOwner(activity)
  }
  val compose = ComposeView(activity).apply {
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
    setViewTreeLifecycleOwner(activity)
    setViewTreeViewModelStoreOwner(activity)
    setViewTreeSavedStateRegistryOwner(activity)
    setContent {
      BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = (constraints.maxWidth / units).takeIf { it > 0f } ?: LocalDensity.current.density
        CompositionLocalProvider(LocalDensity provides Density(density, 1f)) { StudioTheme(content) }
      }
    }
  }
  host.addView(compose, FrameLayout.LayoutParams(width, height))
  val decor = activity.window.decorView as ViewGroup
  decor.addView(host, ViewGroup.LayoutParams(width, height))
  val clock = shadowOf(Looper.getMainLooper())
  try {
    clock.idleFor(Duration.ofMillis(16))
    repeat(3) {
      host.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
      host.layout(0, 0, width, height)
      clock.idleFor(Duration.ofMillis(16))
    }
    // Rings and rows come up over a second: what is looked at is what stays.
    repeat(80) { clock.idleFor(Duration.ofMillis(16)) }
    return then(compose)
  } finally {
    compose.disposeComposition()
    decor.removeView(host)
  }
}

/** Something that can be pressed, in millimetres from the panel's top left corner. */
internal data class TargetMm(val tag: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
  val width get() = right - left
  val height get() = bottom - top

  /** The clear space to [other], beside or above or below it; below nothing where they overlap. */
  fun gapTo(other: TargetMm): Float {
    val across = maxOf(other.left - right, left - other.right)
    val down = maxOf(other.top - bottom, top - other.bottom)
    return maxOf(across, down)
  }
}

/** Everything that can be pressed on a panel [height] metres high, as wide as the console unless [width] says otherwise. */
internal fun targetsMm(activity: MainActivity, height: Float, width: Float = SpatialDock.WIDTH, units: Float = SpatialDock.UNITS,
  content: @Composable () -> Unit): List<TargetMm> {
  val scale = 2
  val wide = (units * scale).toInt()
  val high = (units * height / width * scale).toInt()
  return asPanel(activity, units, wide, high, content) { compose ->
    val root = (0 until compose.childCount).map { compose.getChildAt(it) }.filterIsInstance<RootForTest>().single()
    val mm = width * 1000f / wide
    val found = mutableListOf<TargetMm>()
    fun walk(node: SemanticsNode) {
      if (node.config.getOrNull(SemanticsActions.OnClick) != null) {
        val b = node.boundsInRoot
        val tag = node.config.getOrNull(SemanticsProperties.TestTag) ?: "node#${node.id}"
        found += TargetMm(tag, b.left * mm, b.top * mm, b.right * mm, b.bottom * mm)
      }
      node.children.forEach(::walk)
    }
    walk(root.semanticsOwner.rootSemanticsNode)
    found
  }
}

/** The words on a panel, as [targetsMm] has it, that there is not enough room for. */
internal fun cutOff(activity: MainActivity, height: Float, width: Float = SpatialDock.WIDTH, units: Float = SpatialDock.UNITS,
  content: @Composable () -> Unit): List<String> {
  val scale = 2
  return asPanel(activity, units, (units * scale).toInt(), (units * height / width * scale).toInt(), content) { compose ->
    val root = (0 until compose.childCount).map { compose.getChildAt(it) }.filterIsInstance<RootForTest>().single()
    val found = mutableListOf<String>()
    fun walk(node: SemanticsNode) {
      val laid = mutableListOf<TextLayoutResult>()
      node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid)
      for (text in laid) if ((0 until text.lineCount).any(text::isLineEllipsized)) found += text.layoutInput.text.text
      node.children.forEach(::walk)
    }
    walk(root.semanticsOwner.unmergedRootSemanticsNode)
    found
  }
}
