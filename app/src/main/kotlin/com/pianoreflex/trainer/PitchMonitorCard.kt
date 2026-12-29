package com.pianoreflex.trainer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Shared floating pitch readout rendered in both the XR Spatial Studio (`compact = false`,
 * sized for Android XR 56 dp minimum targets) and the 2D phone/tablet overlay (`compact = true`).
 *
 * Uses solid bright edges and high-contrast typography suited for additive see-through lenses.
 */
@Composable
internal fun PitchMonitorCard(
  state: PitchMonitorState,
  onClose: () -> Unit,
  compact: Boolean = false,
) {
  val accent = verdictColor(state)
  val borderColor = if (state.status == PitchStatus.UNAVAILABLE) Hue.Coral else accent
  val closeDescription = stringResource(R.string.pitch_close)
  val corner = if (compact) 20.dp else 26.dp
  val hPad = if (compact) 14.dp else 18.dp
  val vPad = if (compact) 10.dp else 14.dp
  val closeSize = if (compact) 36.dp else 56.dp

  val detectedLabel = if (state.detectedMidi >= 0) PitchNotes.noteName(state.detectedMidi) else "—"
  val hasTarget = state.targetMidi >= 0
  val targetLabel = if (hasTarget) PitchNotes.noteName(state.targetMidi) else ""
  val hzLabel = if (state.detectedHz > 0f) {
    stringResource(R.string.pitch_hz, state.detectedHz.roundToInt())
  } else ""
  val gaugeCents = when {
    state.status == PitchStatus.UNAVAILABLE -> 0
    state.verdict == PitchVerdict.SILENT -> 0
    hasTarget -> state.centsFromTarget.coerceIn(-50, 50)
    else -> state.detectedCents.coerceIn(-50, 50)
  }
  val gaugeActive = state.status != PitchStatus.UNAVAILABLE && state.verdict != PitchVerdict.SILENT
  val octaveLabel = when {
    !hasTarget || state.verdict == PitchVerdict.SILENT -> ""
    state.octaveShift == 0 -> stringResource(R.string.pitch_unison)
    state.octaveShift < 0 -> stringResource(R.string.pitch_oct_low, abs(state.octaveShift))
    else -> stringResource(R.string.pitch_oct_high, state.octaveShift)
  }
  val statusText = statusLine(state, targetLabel)

  Column(
    Modifier
      .fillMaxSize()
      .padding(if (compact) 0.dp else 2.dp)
      .studioCard(RoundedCornerShape(corner), borderColor)
      .padding(horizontal = hPad, vertical = vPad),
    verticalArrangement = Arrangement.SpaceBetween,
  ) {
    // Header: pitch icon, title, 3-bar live mic meter, and close button.
    Row(
      Modifier.fillMaxWidth().height(closeSize),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      MicWaveGlyph(accent, Modifier.size(if (compact) 18.dp else 24.dp))
      Spacer(Modifier.width(if (compact) 6.dp else 10.dp))
      Words(
        stringResource(R.string.pitch_title),
        if (compact) 12.sp else 16.sp,
        color = Hue.Soft,
        weight = FontWeight.SemiBold,
        spacing = 1.sp,
        least = 10.sp,
      )
      Spacer(Modifier.width(if (compact) 6.dp else 10.dp))
      LevelBars(state.level, accent, Modifier.size(if (compact) 18.dp else 24.dp, if (compact) 14.dp else 18.dp))
      Spacer(Modifier.weight(1f))
      Pressable(
        onClick = onClose,
        modifier = Modifier
          .size(closeSize)
          .testTag("pitch_close")
          .semantics { contentDescription = closeDescription },
        shape = CircleShape,
        fill = SolidColor(Hue.Raised),
        edge = Hue.Edge,
      ) {
        Icon(
          Icons.Filled.Close,
          contentDescription = null,
          modifier = Modifier.size(if (compact) 18.dp else 26.dp),
          tint = Color.White,
        )
      }
    }

    // Main readout: detected note & Hz on left; played note comparison pill on right.
    Row(
      Modifier.fillMaxWidth().weight(1f),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
        Words(
          detectedLabel,
          if (compact) 32.sp else 52.sp,
          color = if (state.detectedMidi >= 0) accent else Hue.Soft,
          weight = FontWeight.Bold,
          figures = true,
          least = 22.sp,
        )
        if (hzLabel.isNotEmpty()) {
          Words(
            hzLabel,
            if (compact) 11.sp else 15.sp,
            color = Hue.Soft,
            figures = true,
            least = 10.sp,
          )
        }
      }
      if (hasTarget) {
        Column(
          Modifier
            .background(Hue.Raised, RoundedCornerShape(if (compact) 12.dp else 16.dp))
            .border(1.5.dp, if (state.verdict == PitchVerdict.SILENT) Hue.Edge else accent, RoundedCornerShape(if (compact) 12.dp else 16.dp))
            .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 4.dp else 8.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
        ) {
          Words(
            stringResource(R.string.pitch_played_label),
            if (compact) 9.sp else 12.sp,
            color = Hue.Soft,
            weight = FontWeight.SemiBold,
            spacing = 0.8.sp,
            least = 8.sp,
          )
          Words(
            targetLabel,
            if (compact) 18.sp else 26.sp,
            color = Color.White,
            weight = FontWeight.Bold,
            figures = true,
            least = 14.sp,
          )
          if (octaveLabel.isNotEmpty()) {
            Words(
              octaveLabel,
              if (compact) 10.sp else 13.sp,
              color = accent,
              weight = FontWeight.SemiBold,
              figures = true,
              least = 9.sp,
            )
          }
        }
      } else if (state.verdict == PitchVerdict.FREE) {
        val centsText = if (state.detectedCents > 0) "+${state.detectedCents}¢" else "${state.detectedCents}¢"
        Box(
          Modifier
            .background(Hue.Raised, RoundedCornerShape(if (compact) 12.dp else 16.dp))
            .border(1.5.dp, Hue.Sky, RoundedCornerShape(if (compact) 12.dp else 16.dp))
            .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 6.dp else 10.dp),
          contentAlignment = Alignment.Center,
        ) {
          Words(
            centsText,
            if (compact) 16.sp else 24.sp,
            color = Hue.Sky,
            weight = FontWeight.Bold,
            figures = true,
            least = 12.sp,
          )
        }
      }
    }

    // Cents meter bar with ±30¢ in-tune target zone and moving solid needle.
    Row(
      Modifier.fillMaxWidth().height(if (compact) 22.dp else 32.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Words("♭", if (compact) 13.sp else 18.sp, color = Hue.Soft, weight = FontWeight.Bold)
      Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
      CentsGauge(
        cents = gaugeCents,
        active = gaugeActive,
        accent = accent,
        modifier = Modifier.weight(1f).height(if (compact) 14.dp else 22.dp),
      )
      Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
      Words("♯", if (compact) 13.sp else 18.sp, color = Hue.Soft, weight = FontWeight.Bold)
    }

    Spacer(Modifier.height(if (compact) 4.dp else 6.dp))

    // Bottom verdict line (auto-sizes down so nothing ever ellipsizes).
    Words(
      statusText,
      if (compact) 12.sp else 18.sp,
      color = if (state.status == PitchStatus.UNAVAILABLE) Hue.Coral else if (state.verdict == PitchVerdict.SILENT || state.verdict == PitchVerdict.FREE) Hue.Soft else accent,
      weight = FontWeight.SemiBold,
      figures = true,
      least = 10.sp,
    )
  }
}

private fun verdictColor(state: PitchMonitorState): Color = when {
  state.status == PitchStatus.UNAVAILABLE -> Hue.Coral
  state.verdict == PitchVerdict.IN_TUNE -> Hue.Mint
  state.verdict == PitchVerdict.CLOSE -> Hue.Gold
  state.verdict == PitchVerdict.OFF -> Hue.Coral
  state.verdict == PitchVerdict.FREE -> Hue.Sky
  else -> Hue.Edge
}

@Composable
private fun statusLine(state: PitchMonitorState, targetLabel: String): String = when {
  state.status == PitchStatus.UNAVAILABLE -> stringResource(R.string.pitch_mic_unavailable)
  state.verdict == PitchVerdict.SILENT -> stringResource(R.string.pitch_listening)
  state.verdict == PitchVerdict.FREE -> stringResource(R.string.pitch_play_to_compare)
  state.verdict == PitchVerdict.IN_TUNE -> when {
    state.octaveShift == 0 -> stringResource(R.string.pitch_in_tune)
    state.octaveShift < 0 -> stringResource(R.string.pitch_in_tune_oct_low, abs(state.octaveShift))
    else -> stringResource(R.string.pitch_in_tune_oct_high, state.octaveShift)
  }
  state.verdict == PitchVerdict.CLOSE -> if (state.centsFromTarget < 0) {
    stringResource(R.string.pitch_flat, state.centsFromTarget)
  } else {
    stringResource(R.string.pitch_sharp, state.centsFromTarget)
  }
  else -> if (state.centsFromTarget < 0) {
    stringResource(R.string.pitch_aim_up, targetLabel)
  } else {
    stringResource(R.string.pitch_aim_down, targetLabel)
  }
}

@Composable
private fun CentsGauge(cents: Int, active: Boolean, accent: Color, modifier: Modifier) {
  Canvas(modifier) {
    val w = size.width
    val h = size.height
    val r = h / 2f
    drawRoundRect(Hue.Raised, Offset.Zero, size, CornerRadius(r, r))
    // ±30¢ target window centered on the 0¢ mark.
    val zoneHalf = w * (PitchTracker.IN_TUNE_CENTS / 100f)
    val zoneLeft = w / 2f - zoneHalf
    drawRect(Hue.Mint.copy(alpha = 0.28f), Offset(zoneLeft, 2f), Size(zoneHalf * 2f, (h - 4f).coerceAtLeast(2f)))
    // Crisp solid border & center tick.
    drawRoundRect(Hue.Edge, Offset(1f, 1f), Size(w - 2f, h - 2f), CornerRadius(r, r), style = Stroke(2.dp.toPx()))
    drawLine(Color.White.copy(alpha = 0.85f), Offset(w / 2f, 2f), Offset(w / 2f, h - 2f), 2.dp.toPx(), StrokeCap.Round)
    // Solid indicator needle when voiced.
    if (active) {
      val norm = (cents.coerceIn(-50, 50) / 50f)
      val knobW = (h * 0.55f).coerceAtLeast(8f)
      val travel = (w - knobW - 6f) / 2f
      val cx = w / 2f + norm * travel
      drawRoundRect(
        accent,
        Offset(cx - knobW / 2f, 2f),
        Size(knobW, (h - 4f).coerceAtLeast(4f)),
        CornerRadius(knobW / 2f, knobW / 2f),
      )
    }
  }
}

@Composable
private fun MicWaveGlyph(tint: Color, modifier: Modifier) {
  Canvas(modifier) {
    val u = size.width / 24f
    val color = if (tint == Hue.Edge) Hue.Sky else tint
    drawLine(color, Offset(4f * u, 13f * u), Offset(4f * u, 11f * u), 2.8f * u, StrokeCap.Round)
    drawLine(color, Offset(9f * u, 18f * u), Offset(9f * u, 6f * u), 2.8f * u, StrokeCap.Round)
    drawLine(color, Offset(14.5f * u, 20f * u), Offset(14.5f * u, 4f * u), 2.8f * u, StrokeCap.Round)
    drawLine(color, Offset(20f * u, 16f * u), Offset(20f * u, 8f * u), 2.8f * u, StrokeCap.Round)
  }
}

@Composable
private fun LevelBars(level: Float, accent: Color, modifier: Modifier) {
  val litColor = if (accent == Hue.Edge) Hue.Sky else accent
  Canvas(modifier) {
    val count = 3
    val gap = size.width * 0.16f
    val barW = (size.width - gap * (count - 1)) / count
    val thresholds = floatArrayOf(0.08f, 0.35f, 0.65f)
    val heights = floatArrayOf(0.42f, 0.70f, 1.0f)
    for (i in 0 until count) {
      val bh = size.height * heights[i]
      val x = i * (barW + gap)
      val y = size.height - bh
      val on = level >= thresholds[i]
      drawRoundRect(
        if (on) litColor else Hue.Edge.copy(alpha = 0.45f),
        Offset(x, y),
        Size(barW, bh),
        CornerRadius(barW / 2f, barW / 2f),
      )
    }
  }
}
