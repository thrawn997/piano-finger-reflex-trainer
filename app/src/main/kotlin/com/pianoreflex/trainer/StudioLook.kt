package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * One look for everything the studio puts in the room. The glasses add light to what is behind them: dark
 * is see-through and pale washes are lost, so edges and fills are solid and bright, and the thing to do
 * next is the brightest of all, with dark words on it.
 */
internal object Look {
  /** Words on a bright fill. */
  const val INK = 0xFF071026.toInt()
  /** Behind words. Nearly solid, so that the lake does not shine through them. */
  const val FIELD = 0xF20A1130.toInt()
  /** Things that can be pressed, other than the thing to do next. */
  const val RAISED = 0xFF1A2558.toInt()
  const val EDGE = 0xFF7F96FF.toInt()
  /** Words that are not the first to be read. */
  const val SOFT = 0xFFC9D3FF.toInt()
  const val SKY = 0xFF8FEFFF.toInt()
  const val MINT = 0xFF6DFFB4.toInt()
  const val AQUA = 0xFF6FF7FF.toInt()
  const val GOLD = 0xFFFFD56B.toInt()
  const val CORAL = 0xFFFF7D8F.toInt()
  const val LILAC = 0xFFC79BFF.toInt()

  private fun face(context: Context, font: Int, instead: String, style: Int): Typeface = try {
    context.resources.getFont(font)
  } catch (e: RuntimeException) {
    Typeface.create(instead, style)
  }

  fun medium(context: Context) = face(context, R.font.outfit_medium, "sans-serif-medium", Typeface.NORMAL)
  fun semibold(context: Context) = face(context, R.font.outfit_semibold, "sans-serif-medium", Typeface.BOLD)
  fun bold(context: Context) = face(context, R.font.outfit_bold, "sans-serif", Typeface.BOLD)
}

/** The same colours for Compose. */
internal object Hue {
  val Ink = Color(Look.INK)
  val Field = Color(Look.FIELD)
  val Raised = Color(Look.RAISED)
  val Edge = Color(Look.EDGE)
  val Soft = Color(Look.SOFT)
  val Sky = Color(Look.SKY)
  val Mint = Color(Look.MINT)
  val Aqua = Color(Look.AQUA)
  val Gold = Color(Look.GOLD)
  val Coral = Color(Look.CORAL)
  val Lilac = Color(Look.LILAC)
  /** Behind something that is chosen and has an edge of gold. */
  val Chosen = Color(CHOSEN_FILL)
  val Go = Brush.horizontalGradient(listOf(Mint, Aqua))
}

/** Numbers that change keep their width, so that nothing beside them moves. */
internal const val EVEN_FIGURES = "tnum"

private class Faces(context: Context) {
  val medium = FontFamily(Look.medium(context))
  val semibold = FontFamily(Look.semibold(context))
  val bold = FontFamily(Look.bold(context))
}

private val LocalFaces = androidx.compose.runtime.staticCompositionLocalOf<Faces?> { null }

@Composable
internal fun StudioTheme(content: @Composable () -> Unit) {
  val context = LocalContext.current
  val faces = remember(context) { Faces(context) }
  MaterialTheme(colorScheme = darkColorScheme(primary = Hue.Mint, onPrimary = Hue.Ink, secondary = Hue.Aqua, onSecondary = Hue.Ink,
    tertiary = Hue.Gold, surface = Hue.Field, onSurface = Color.White, outline = Hue.Edge)) {
    CompositionLocalProvider(LocalFaces provides faces, LocalContentColor provides Color.White,
      LocalTextStyle provides TextStyle(fontFamily = faces.medium, color = Color.White), content = content)
  }
}

/**
 * Words in the studio's typeface. Its weights are files of their own, so [weight] chooses among those. Where [least] is
 * given, words that do not fit get smaller down to that.
 */
@Composable
internal fun Words(text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color = Color.White, weight: FontWeight = FontWeight.Medium,
  lines: Int = 1, spacing: TextUnit = TextUnit.Unspecified, figures: Boolean = false, line: TextUnit = TextUnit.Unspecified,
  least: TextUnit = TextUnit.Unspecified) {
  val faces = LocalFaces.current
  val family = when {
    faces == null -> null
    weight >= FontWeight.Bold -> faces.bold
    weight >= FontWeight.SemiBold -> faces.semibold
    else -> faces.medium
  }
  val fitted = if (least.isSpecified) TextAutoSize.StepBased(least, size, .5.sp) else null
  Text(text, modifier, color = color, autoSize = fitted, fontSize = size, fontFamily = family, letterSpacing = spacing, lineHeight = line, maxLines = lines,
    softWrap = lines > 1, overflow = TextOverflow.Ellipsis, style = LocalTextStyle.current.let { if (figures) it.copy(fontFeatureSettings = EVEN_FIGURES) else it })
}

/** Something to press: it gives a little under the finger and lights its edge under the pointer. */
@Composable
internal fun Pressable(onClick: () -> Unit, modifier: Modifier, enabled: Boolean = true, shape: Shape = CircleShape, fill: Brush, edge: Color?,
  content: @Composable RowScope.() -> Unit) {
  val source = remember { MutableInteractionSource() }
  val down by source.collectIsPressedAsState()
  val over by source.collectIsHoveredAsState()
  val scale by animateFloatAsState(if (down) .95f else if (over) 1.02f else 1f, spring(.55f, 900f), label = "press")
  Row(modifier.graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else .45f }
    .clip(shape).background(fill, shape)
    .let { if (edge == null && !over) it else it.border(BorderStroke(if (over) 3.dp else 2.dp, if (over) Color.White else edge!!), shape) }
    .hoverable(source, enabled)
    .clickable(source, ripple(color = Color.White), enabled, role = Role.Button, onClick = onClick),
    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, content = content)
}

/** The thing to do next. There is one of these at a time. */
@Composable
internal fun GoButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector = Icons.Filled.PlayArrow,
  iconSize: Dp = 32.dp) {
  Pressable(onClick, modifier, enabled, CircleShape, Hue.Go, null) {
    Spacer(Modifier.width(10.dp))
    Icon(icon, null, Modifier.size(iconSize), tint = Hue.Ink)
    Spacer(Modifier.width(6.dp))
    Words(text, 25.sp, Modifier.weight(1f, fill = false), color = Hue.Ink, weight = FontWeight.Bold, least = 15.5.sp)
    Spacer(Modifier.width(14.dp))
  }
}

/** Somewhere else to go: solid, with an edge, and quieter than the thing to do next. */
@Composable
internal fun DoorButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, chosen: Boolean = false,
  size: TextUnit = 20.sp, gap: Dp = 9.dp, shape: Shape = CircleShape, icon: (@Composable () -> Unit)? = null) {
  Pressable(onClick, modifier, enabled, shape, SolidColor(if (chosen) Hue.Chosen else Hue.Raised), if (chosen) Hue.Gold else Hue.Edge) {
    if (icon != null) {
      icon()
      Spacer(Modifier.width(gap))
    }
    Words(text, size, weight = FontWeight.SemiBold, least = 13.sp)
  }
}

/** Always there and seldom wanted: words and a mark, with an edge only under the pointer. */
@Composable
internal fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = Hue.Soft,
  icon: (@Composable () -> Unit)? = null) {
  Pressable(onClick, modifier, enabled, CircleShape, SolidColor(Color.Transparent), null) {
    if (icon != null) {
      icon()
      Spacer(Modifier.width(8.dp))
    }
    Words(text, 17.sp, color = tint)
  }
}

/** A ring that fills as something nears its mark. */
@Composable
internal fun NearRing(near: Float, modifier: Modifier, width: Dp = 9.dp, color: Color = Hue.Gold, content: @Composable () -> Unit) {
  Box(modifier, contentAlignment = Alignment.Center) {
    Canvas(Modifier.matchParentSize()) {
      val w = width.toPx()
      val box = Size(size.width - w, size.height - w)
      val corner = Offset(w / 2, w / 2)
      drawArc(Hue.Edge.copy(alpha = .38f), 0f, 360f, false, corner, box, style = Stroke(w * .72f))
      if (near > 0f) drawArc(color, -90f, 360f * near.coerceIn(0f, 1f), false, corner, box, style = Stroke(w, cap = StrokeCap.Round))
    }
    content()
  }
}

/**
 * Steps of the path in a row, with a wider gap between two lessons: the ones done, the player's [own], the ones ahead,
 * and a ring round the one that is [looked] at if that is another.
 */
@Composable
internal fun StepDots(steps: List<PathStep>, own: Int, looked: Int, modifier: Modifier = Modifier) {
  Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    steps.forEachIndexed { i, step ->
      if (i > 0) Spacer(Modifier.width(if (step.lesson == steps[i - 1].lesson) 2.dp else 12.dp))
      val here = step.number == own
      val seen = step.number == looked && !here
      Canvas(Modifier.size(16.dp)) {
        val r = if (here || seen) 3.4.dp.toPx() else 5.dp.toPx()
        if (here || seen) drawCircle(if (here) Hue.Mint else Hue.Lilac, 6.8.dp.toPx(), style = Stroke(2.4.dp.toPx()))
        when {
          here -> drawCircle(Color.White, r)
          step.done -> drawCircle(Hue.Gold, r)
          !seen -> drawCircle(Hue.Edge, r - .9.dp.toPx(), style = Stroke(1.8.dp.toPx()))
        }
      }
    }
  }
}

internal val CardShape = RoundedCornerShape(38.dp)

/** What every panel in the studio stands on: a dark field with one bright edge. */
internal fun Modifier.studioCard(shape: Shape = CardShape, edge: Color = Hue.Edge) = this.background(Hue.Field, shape).border(2.dp, edge, shape)
