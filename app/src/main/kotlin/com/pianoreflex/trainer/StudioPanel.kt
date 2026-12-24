package com.pianoreflex.trainer

import android.graphics.Color
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.PanelEntity

/**
 * A panel whose picture is made with Compose, in the studio's look. It is not up yet.
 *
 * @param size in metres. Whatever its size and however many pixels the device gives it, it is laid out [units] dp across.
 * @param corner how much the device rounds its corners, in metres.
 */
internal class StudioPanel(activity: MainActivity, session: Session, name: String, size: FloatSize2d, units: Float, pose: Pose, parent: Entity,
  corner: Float = 0f, content: @Composable () -> Unit) {
  private val view = ComposeView(activity)
  private val host = FrameLayout(activity)
  val entity: PanelEntity

  init {
    val match = ViewGroup.LayoutParams.MATCH_PARENT
    host.setBackgroundColor(Color.TRANSPARENT)
    host.layoutParams = ViewGroup.LayoutParams(match, match)
    // A panel has no window of the activity's round it to find these in.
    for (it in listOf(host, view)) {
      it.setViewTreeLifecycleOwner(activity)
      it.setViewTreeViewModelStoreOwner(activity)
      it.setViewTreeSavedStateRegistryOwner(activity)
    }
    view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(activity))
    view.setContent {
      BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = (constraints.maxWidth / units).takeIf { it > 0f } ?: LocalDensity.current.density
        CompositionLocalProvider(LocalDensity provides Density(density, 1f)) { StudioTheme(content) }
      }
    }
    host.addView(view, FrameLayout.LayoutParams(match, match))
    entity = PanelEntity.create(session, host, size, name, pose, parent)
    entity.rounded(corner)
    entity.setEnabled(false)
  }

  /** Takes it down for good. */
  fun close() {
    try {
      view.disposeComposition()
      host.removeView(view)
      for (it in listOf(host, view)) {
        it.setViewTreeLifecycleOwner(null)
        it.setViewTreeViewModelStoreOwner(null)
        it.setViewTreeSavedStateRegistryOwner(null)
      }
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "a panel's picture could not be let go of: $e")
    }
    try {
      entity.parent = null
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "a panel was already gone: $e")
    }
  }
}
