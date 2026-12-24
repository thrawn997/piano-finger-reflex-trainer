package com.pianoreflex.trainer

import android.graphics.Color as AndroidColor
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
            MaterialTheme(colorScheme = QuestionPalette) {
              face?.let { DeviceQuestionCard(it, ::choose) }
            }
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

private val Q_BRIGHT = Color(104, 229, 238)
private val Q_QUIET = Color(178, 210, 220)
private val Q_GO = Color(96, 232, 176)
private val Q_GOLD = Color(255, 201, 71)
private val Q_CORAL = Color(255, 118, 128)
private val Q_DARK = Color(SongLandscape.INK)

/** Solid dark interior with bright borders so every edge reads cleanly on additive see-through glasses. */
private val QuestionPalette = darkColorScheme(
  primary = Q_GO, onPrimary = Color(0, 40, 30), primaryContainer = Color(8, 42, 34), onPrimaryContainer = Color.White,
  secondary = Q_BRIGHT, onSecondary = Color(0, 40, 46), secondaryContainer = Color(56, 46, 20), onSecondaryContainer = Color.White,
  tertiary = Q_GOLD, surface = Q_DARK, onSurface = Color.White, surfaceVariant = Color(13, 30, 38), onSurfaceVariant = Q_QUIET,
  surfaceContainer = Q_DARK, surfaceContainerHigh = Color(10, 31, 40), outline = Q_QUIET, outlineVariant = Color(90, 194, 212),
)

@Composable
internal fun DeviceQuestionCard(face: QuestionPanelFace, choose: (QuestionAnswer) -> Unit) {
  val accent = if (face.question.important) Q_GOLD else Q_BRIGHT
  Surface(
    Modifier.fillMaxSize().semantics { contentDescription = face.question.text },
    color = Color.Transparent,
    border = BorderStroke(2.5.dp, accent),
    shape = RoundedCornerShape(22.dp),
  ) {
    Box(Modifier.fillMaxSize().background(Q_DARK, RoundedCornerShape(22.dp))) {
      Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Surface(
            color = if (face.question.important) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.8.dp, accent),
            shape = RoundedCornerShape(16.dp),
          ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
              Spectacles(accent)
              Spacer(Modifier.width(7.dp))
              Text(
                stringResource(
                  if (face.question.important) R.string.device_question_badge_important else R.string.device_question_badge,
                  face.question.pr,
                ),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
              )
            }
          }
          Staff(Modifier.weight(1f).padding(horizontal = 14.dp).height(42.dp), accent)
          if (face.remaining > 1) {
            Text(
              pluralStringResource(R.plurals.device_question_remaining, face.remaining, face.remaining),
              color = Q_QUIET,
              fontSize = 14.sp,
              fontWeight = FontWeight.Medium,
              maxLines = 1,
            )
          }
        }
        Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
          Text(
            face.question.text,
            color = Color.White,
            fontSize = 19.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Row(
          Modifier.fillMaxWidth().height(64.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Button(
            onClick = { choose(QuestionAnswer.FINE) },
            modifier = Modifier.weight(1f).height(64.dp).testTag("question_fine"),
            contentPadding = PaddingValues(horizontal = 10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = Color.White),
            border = BorderStroke(2.5.dp, Q_GO),
          ) {
            ResponseSymbol(QuestionAnswer.FINE)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.device_question_fine), fontSize = 17.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
          }
          OutlinedButton(
            onClick = { choose(QuestionAnswer.NOT_RIGHT) },
            modifier = Modifier.weight(1.15f).height(64.dp).testTag("question_not_right"),
            contentPadding = PaddingValues(horizontal = 10.dp),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(56, 20, 28), contentColor = Color.White),
            border = BorderStroke(2.5.dp, Q_CORAL),
          ) {
            ResponseSymbol(QuestionAnswer.NOT_RIGHT)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.device_question_not_right), fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
          }
          OutlinedButton(
            onClick = { choose(QuestionAnswer.LATER) },
            modifier = Modifier.weight(.85f).height(64.dp).testTag("question_later"),
            contentPadding = PaddingValues(horizontal = 10.dp),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = Color.White),
            border = BorderStroke(2.dp, Q_QUIET),
          ) {
            ResponseSymbol(QuestionAnswer.LATER)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.device_question_later), fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1)
          }
        }
      }
    }
  }
}

@Composable
private fun Spectacles(color: Color) {
  Canvas(Modifier.width(26.dp).height(18.dp)) {
    scale(size.width / 26f, size.height / 18f, Offset.Zero) {
      drawCircle(color, 4.8f, Offset(6.4f, 10.5f), style = Stroke(2f))
      drawCircle(color, 4.8f, Offset(19.6f, 10.5f), style = Stroke(2f))
      drawLine(color, Offset(11f, 9f), Offset(15f, 9f), 2f)
      drawLine(color, Offset(2f, 8f), Offset(5f, 2f), 2f, StrokeCap.Round)
      drawLine(color, Offset(24f, 8f), Offset(21f, 2f), 2f, StrokeCap.Round)
    }
  }
}

/** A short phrase fills the space between the title and the remaining count. */
@Composable
private fun Staff(modifier: Modifier, color: Color) {
  val stave = remember {
    Path().apply {
      for (line in 0..4) {
        val y = 10f + line * 4
        moveTo(0f, y)
        cubicTo(48f, y + 23f, 109f, y - 14f, 160f, y + 5f)
      }
    }
  }
  Canvas(modifier) {
    if (size.width < size.height * 2) return@Canvas
    scale(size.width / 160f, size.height / 42f, Offset.Zero) {
      drawPath(stave, color.copy(alpha = .32f), style = Stroke(.85f))
      fun note(x: Float, y: Float, tone: Color) {
        drawCircle(tone, 3.2f, Offset(x, y))
        drawLine(tone, Offset(x + 2.4f, y), Offset(x + 2.4f, y - 13f), 1.6f, StrokeCap.Round)
      }
      note(28f, 29f, color)
      note(65f, 25f, Color.White)
      note(94f, 19f, color)
      note(128f, 22f, Q_GOLD)
    }
  }
}

@Composable
private fun ResponseSymbol(answer: QuestionAnswer) {
  Canvas(Modifier.size(21.dp)) {
    scale(size.width / 20f, size.height / 20f, Offset.Zero) {
      fun line(color: Color, x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(color, Offset(x1, y1), Offset(x2, y2), 2.5f, StrokeCap.Round)
      when (answer) {
        QuestionAnswer.FINE -> {
          line(Q_GO, 2f, 10f, 7f, 15f)
          line(Q_GO, 7f, 15f, 18f, 4f)
        }
        QuestionAnswer.NOT_RIGHT -> {
          line(Q_CORAL, 4f, 4f, 16f, 16f)
          line(Q_CORAL, 4f, 16f, 16f, 4f)
        }
        QuestionAnswer.LATER -> {
          drawCircle(Q_QUIET, 8.7f, Offset(10f, 10f), style = Stroke(2f))
          line(Q_QUIET, 10f, 5f, 10f, 10f)
          line(Q_QUIET, 10f, 10f, 14f, 12f)
        }
      }
    }
  }
}
