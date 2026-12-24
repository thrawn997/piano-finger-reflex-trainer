package com.pianoreflex.trainer

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** How a game went: null on the card that offers one. */
internal data class GameEnd(val score: Int, val wave: Int, val caught: Int, val row: Int, val hardest: String?, val won: Boolean)

/** What the card of a game says. [best] is the most points there have been, or 0 before the first game. */
internal data class GameFace(val best: Int, val end: GameEnd? = null)

/** The card before a game and after it. It has the size of the card over the piano that it was opened from, and stands in its place. */
@Composable
internal fun GameCard(face: GameFace, start: () -> Unit, leave: () -> Unit) {
  Box(Modifier.fillMaxSize().studioCard()) {
    AnimatedContent(face, transitionSpec = { (fadeIn(tween(240, 60)) + scaleIn(tween(280, 60), .95f)) togetherWith fadeOut(tween(100)) }, label = "game") { now ->
      Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp)) {
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
          if (now.end == null) Offer(now.best) else Went(now.end, now.best)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().height(68.dp), verticalAlignment = Alignment.CenterVertically) {
          GoButton(stringResource(if (now.end == null) R.string.game_start else R.string.game_again), start,
            Modifier.width(220.dp).fillMaxHeight().testTag("game_start"), icon = if (now.end == null) Icons.Filled.PlayArrow else Icons.Filled.Refresh)
          Words(stringResource(if (now.end == null) R.string.game_any_key else R.string.game_play_c), 21.sp, Modifier.weight(1f).padding(start = 18.dp),
            Hue.Soft)
          DoorButton(stringResource(if (now.end == null) R.string.game_back else R.string.game_done), leave,
            Modifier.width(140.dp).fillMaxHeight().testTag("game_leave"))
        }
      }
    }
  }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Offer(best: Int) {
  FallingStarMark(Modifier.size(96.dp))
  Spacer(Modifier.width(18.dp))
  Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
    Words(stringResource(R.string.game_stars), 40.sp, weight = FontWeight.SemiBold, line = 46.sp)
    Words(stringResource(R.string.game_stars_how), 21.sp, color = Hue.Soft, lines = 2, line = 26.sp)
  }
  if (best > 0) {
    Spacer(Modifier.width(14.dp))
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Words(stringResource(R.string.game_best).uppercase(), 15.sp, color = Hue.Sky, weight = FontWeight.SemiBold, spacing = .09.em)
      Words(StarScoreView.points(best), 30.sp, color = Hue.Gold, weight = FontWeight.SemiBold, figures = true)
    }
  }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Went(end: GameEnd, best: Int) {
  Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
    val over = if (end.won) stringResource(R.string.game_new_best) else stringResource(R.string.game_wave_number, end.wave)
    Words(over.uppercase(), 17.sp, color = if (end.won) Hue.Gold else Hue.Sky, weight = FontWeight.SemiBold, spacing = .09.em)
    Words(StarScoreView.points(end.score), 62.sp, Modifier.testTag("game_score"), weight = FontWeight.Bold, line = 68.sp, figures = true)
  }
  Column(Modifier.width(250.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
    Words(pluralStringResource(R.plurals.game_stars_caught, end.caught, end.caught) + " · " + stringResource(R.string.game_row, end.row), 21.sp,
      color = Hue.Soft, figures = true)
    if (end.hardest != null) Words(stringResource(R.string.game_watch, end.hardest), 24.sp, color = Hue.Coral, weight = FontWeight.SemiBold)
    Words(if (end.won) stringResource(R.string.game_wave_number, end.wave) else stringResource(R.string.game_best) + " " + StarScoreView.points(best), 21.sp,
      color = Hue.Gold, figures = true)
  }
}

/** The one thing to press while a game is played. */
@Composable
internal fun GameStop(stop: () -> Unit) {
  DoorButton(stringResource(R.string.game_stop), stop, Modifier.fillMaxSize().padding(2.dp).testTag("game_stop"), size = 24.sp, gap = 11.dp) {
    Box(Modifier.size(18.dp).background(Color.White, RoundedCornerShape(4.dp)))
  }
}

/** A star with its tail, in two colours. */
@Composable
internal fun FallingStarMark(modifier: Modifier, star: Color = Hue.Gold, tail: Color = Hue.Sky) = Canvas(modifier) {
  val u = size.minDimension / 24f
  fun streak(x1: Float, y1: Float, x2: Float, y2: Float, wide: Float) = drawLine(tail, androidx.compose.ui.geometry.Offset(x1 * u, y1 * u),
    androidx.compose.ui.geometry.Offset(x2 * u, y2 * u), wide * u, androidx.compose.ui.graphics.StrokeCap.Round)
  streak(14f, 9.5f, 21.5f, 2f, 2.2f)
  streak(10.5f, 7.5f, 15.5f, 2.5f, 1.7f)
  streak(16.5f, 13f, 21.5f, 8f, 1.7f)
  val points = Path()
  for (i in 0 until 10) {
    val a = (-90f + 36f * i) * PI.toFloat() / 180f
    val r = (if (i % 2 == 0) 7.4f else 3.9f) * u
    val x = 8.8f * u + cos(a) * r
    val y = 15f * u + sin(a) * r
    if (i == 0) points.moveTo(x, y) else points.lineTo(x, y)
  }
  points.close()
  drawPath(points, star)
  drawPath(points, star, style = androidx.compose.ui.graphics.drawscope.Stroke(2f * u, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}
