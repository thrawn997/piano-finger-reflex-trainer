package com.pianoreflex.trainer

import android.graphics.Color as AndroidColor
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.scene

/** Immutable state rendered by the spatial device-question panel. */
internal data class QuestionPanelFace(
  val question: DeviceQuestion,
  val remaining: Int,
)

/**
 * Small bright spatial panel shown to the right of the mini dock (or app window) after a round ends
 * when bundled device questions remain. One question at a time, with **Fine**, **Not right**, and
 * **Later** buttons sized for comfortable XR tapping and guarded against duplicate taps.
 */
internal class DeviceQuestionPanel(
  private val activity: MainActivity,
  private val session: Session,
  private val onAnswer: (DeviceQuestion, QuestionAnswer) -> Unit,
) {
  private val host: StudioHost = activity.studioHost()
  private var panel: PanelEntity? = null
  private var composeView: ComposeView? = null
  private var face by mutableStateOf<QuestionPanelFace?>(null)
  private var tappedAt = -TAP_GAP_MS
  var shown = false
    private set

  val current: DeviceQuestion? get() = if (shown) face?.question else null

  private fun ensurePanel(): PanelEntity {
    panel?.let { return it }
    val host = FrameLayout(activity).apply {
      setBackgroundColor(AndroidColor.TRANSPARENT)
      layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
      setViewTreeLifecycleOwner(activity)
      setViewTreeViewModelStoreOwner(activity)
      setViewTreeSavedStateRegistryOwner(activity)
    }
    val compose = ComposeView(activity).apply {
      setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(activity))
      setViewTreeLifecycleOwner(activity)
      setViewTreeViewModelStoreOwner(activity)
      setViewTreeSavedStateRegistryOwner(activity)
      setContent {
        BoxWithConstraints(Modifier.fillMaxSize()) {
          val density = (constraints.maxWidth.toFloat() / UNITS).takeIf { it > 0f } ?: LocalDensity.current.density
          CompositionLocalProvider(LocalDensity provides Density(density, 1f)) {
            StudioTheme { face?.let { DeviceQuestionCard(it, ::choose) } }
          }
        }
      }
    }
    composeView = compose
    host.addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    return PanelEntity.create(session, host, FloatSize2d(WIDTH, HEIGHT), "Device question", Pose(), session.scene.activitySpace).apply {
      cornerRadius = CORNER_RADIUS
      setEnabled(false)
      panel = this
    }
  }

  /** Offers [question] to the right of the dock or window. */
  fun show(question: DeviceQuestion, remaining: Int, dockAnchor: Pair<Pose, Float>?, stand: PanelEntity, statsVisible: Boolean) {
    face = QuestionPanelFace(question, remaining)
    val entity = ensurePanel()
    place(entity, dockAnchor, stand, statsVisible)
    entity.setEnabled(true)
    shown = true
  }

  /** Keeps the visible question panel cleanly positioned to the right when the studio layout settles. */
  fun reposition(dockAnchor: Pair<Pose, Float>?, stand: PanelEntity, statsVisible: Boolean) {
    val entity = panel ?: return
    if (!shown) return
    place(entity, dockAnchor, stand, statsVisible)
  }

  private fun place(entity: PanelEntity, dockAnchor: Pair<Pose, Float>?, stand: PanelEntity, statsVisible: Boolean) {
    try {
      if (dockAnchor != null) {
        val (dockPose, dockScale) = dockAnchor
        entity.setPose(poseBesideDock(dockPose, dockScale))
        entity.setScale(dockScale)
      } else {
        val (standPose, standScale) = try {
          stand.getPose(Space.ACTIVITY) to stand.getScale(Space.ACTIVITY)
        } catch (_: IllegalStateException) {
          stand.getPose() to stand.getScale()
        }
        entity.setPose(poseBesideWindow(standPose, stand.size.width, standScale, statsVisible))
        entity.setScale(standScale)
      }
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "could not place the device question panel: $e")
    }
  }

  fun choose(answer: QuestionAnswer): Boolean {
    if (!shown) return false
    val q = face?.question ?: return false
    val now = SystemClock.elapsedRealtime()
    val taps = PanelTaps.of(activity)
    if (now - tappedAt in 0 until TAP_GAP_MS || taps.stray(this)) return false
    tappedAt = now
    taps.taken(this)
    hide()
    host.uiTick(when (answer) {
      QuestionAnswer.FINE -> 3
      QuestionAnswer.NOT_RIGHT -> 1
      QuestionAnswer.LATER -> 0
    })
    onAnswer(q, answer)
    return true
  }

  fun hide() {
    shown = false
    try {
      panel?.setEnabled(false)
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "could not hide the device question panel: $e")
    }
  }

  fun close() {
    shown = false
    face = null
    composeView?.let { view ->
      try {
        view.disposeComposition()
        view.setViewTreeLifecycleOwner(null)
        view.setViewTreeViewModelStoreOwner(null)
        view.setViewTreeSavedStateRegistryOwner(null)
        (view.parent as? ViewGroup)?.let { host ->
          host.removeView(view)
          host.setViewTreeLifecycleOwner(null)
          host.setViewTreeViewModelStoreOwner(null)
          host.setViewTreeSavedStateRegistryOwner(null)
        }
      } catch (_: Throwable) { }
    }
    composeView = null
    panel?.let { entity ->
      try { entity.parent = null } catch (e: RuntimeException) { DiagLog.log("studio", "device question panel already unavailable: $e") }
    }
    panel = null
  }

  companion object {
    const val UNITS = 520f
    const val PANEL_UNITS = 300f
    const val WIDTH = .260f
    const val HEIGHT = WIDTH * PANEL_UNITS / UNITS
    const val SIDE_GAP = .024f
    const val STATS_CLEAR_GAP = .024f
    const val STATS_HEIGHT = .31f
    const val TURN_IN_DEG = -14f
    const val WINDOW_TURN_IN_DEG = -18f
    const val CORNER_RADIUS = .011f
    const val TAP_GAP_MS = 350L

    /** Places the panel cleanly to the right of the console, whose strip is at [dockPose], angled gently toward the player. */
    fun poseBesideDock(dockPose: Pose, dockScale: Float): Pose {
      val rightOffset = (SpatialDock.WIDTH / 2f + SIDE_GAP + WIDTH / 2f) * dockScale
      val middle = (SpatialDock.HEIGHT - SpatialDock.STRIP_HEIGHT) / 2f
      val localOffset = Vector3(rightOffset, (middle + .012f) * dockScale, .025f * dockScale)
      val rot = dockPose.rotation * Quaternion.fromEulerAngles(0f, TURN_IN_DEG, 0f)
      return Pose(dockPose.translation + dockPose.rotation * localOffset, rot)
    }

    /** Places the panel to the right of the app window (above the numbers panel when shown), clear of the keys. */
    fun poseBesideWindow(standPose: Pose, standWidth: Float, standScale: Float, statsVisible: Boolean): Pose {
      val localOffset = if (statsVisible) {
        Vector3((standWidth / 2f + .16f) * standScale, (STATS_HEIGHT / 2f + STATS_CLEAR_GAP + HEIGHT / 2f) * standScale, .08f * standScale)
      } else {
        Vector3((standWidth / 2f + SIDE_GAP + WIDTH / 2f) * standScale, 0f, .08f * standScale)
      }
      val rot = standPose.rotation * Quaternion.fromEulerAngles(0f, WINDOW_TURN_IN_DEG, 0f)
      return Pose(standPose.translation + standPose.rotation * localOffset, rot)
    }
  }
}

/** A question in the studio's look: its number, what is asked, and the three answers. */
@Composable
internal fun DeviceQuestionCard(face: QuestionPanelFace, choose: (QuestionAnswer) -> Unit) {
  val tint = if (face.question.important) Hue.Gold else Hue.Sky
  Column(
    Modifier.fillMaxSize().padding(2.dp).studioCard(RoundedCornerShape(26.dp)).semantics { contentDescription = face.question.text }
      .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 18.dp),
  ) {
    Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
      Spectacles(tint)
      Spacer(Modifier.width(10.dp))
      Words(
        stringResource(if (face.question.important) R.string.device_question_badge_important else R.string.device_question_badge, face.question.pr),
        17.sp, Modifier.weight(1f), color = tint, weight = FontWeight.SemiBold,
      )
      if (face.remaining > 1) Words(pluralStringResource(R.plurals.device_question_remaining, face.remaining, face.remaining), 16.sp, color = Hue.Soft)
    }
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterStart) {
      Words(face.question.text, 22.sp, weight = FontWeight.SemiBold, lines = 5, line = 28.sp)
    }
    Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      for (answer in QuestionAnswer.entries) Answer(answer) { choose(answer) }
    }
  }
}

/** The answers differ in their marks as well as in their colours. */
@Composable
private fun RowScope.Answer(answer: QuestionAnswer, choose: () -> Unit) {
  val (words, tag, tint) = when (answer) {
    QuestionAnswer.FINE -> Triple(R.string.device_question_fine, "question_fine", Hue.Mint)
    QuestionAnswer.NOT_RIGHT -> Triple(R.string.device_question_not_right, "question_not_right", Hue.Coral)
    QuestionAnswer.LATER -> Triple(R.string.device_question_later, "question_later", Hue.Soft)
  }
  Pressable(choose, Modifier.weight(if (answer == QuestionAnswer.NOT_RIGHT) 1.2f else 1f).fillMaxHeight().testTag(tag), fill = SolidColor(Hue.Raised),
    edge = if (answer == QuestionAnswer.LATER) Hue.Edge else tint) {
    Canvas(Modifier.size(24.dp)) {
      val u = size.width / 20f
      fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(tint, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), 2.8f * u, StrokeCap.Round)
      when (answer) {
        QuestionAnswer.FINE -> {
          line(2.5f, 10.5f, 7.5f, 15.5f)
          line(7.5f, 15.5f, 17.5f, 5f)
        }
        QuestionAnswer.NOT_RIGHT -> {
          line(4f, 4f, 16f, 16f)
          line(4f, 16f, 16f, 4f)
        }
        QuestionAnswer.LATER -> {
          drawCircle(tint, 8.4f * u, center, style = Stroke(2.2f * u))
          line(10f, 5.4f, 10f, 10f)
          line(10f, 10f, 13.4f, 12f)
        }
      }
    }
    Spacer(Modifier.width(9.dp))
    Words(stringResource(words), 20.sp, weight = FontWeight.SemiBold)
  }
}

/** The glasses that the question is about. */
@Composable
private fun Spectacles(color: Color) = Canvas(Modifier.size(28.dp, 19.dp)) {
  val u = size.width / 26f
  drawCircle(color, 4.8f * u, Offset(6.4f * u, 10.5f * u), style = Stroke(2.2f * u))
  drawCircle(color, 4.8f * u, Offset(19.6f * u, 10.5f * u), style = Stroke(2.2f * u))
  drawLine(color, Offset(11f * u, 9f * u), Offset(15f * u, 9f * u), 2.2f * u)
  drawLine(color, Offset(2f * u, 8f * u), Offset(5f * u, 2f * u), 2.2f * u, StrokeCap.Round)
  drawLine(color, Offset(24f * u, 8f * u), Offset(21f * u, 2f * u), 2.2f * u, StrokeCap.Round)
}
