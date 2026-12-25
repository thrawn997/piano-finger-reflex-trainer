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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What the card of the games says: which there are and which of them is chosen, or how that one went. */
internal data class GamesFace(val offers: List<GameOffer>, val chosen: Int, val end: GameEnd? = null)

/** The card before a game and after it. It has the size of the card over the piano that it was opened from, and stands in its place. */
@Composable
internal fun GameCard(face: GamesFace, choose: (Int) -> Unit, start: () -> Unit, leave: () -> Unit) {
  Box(Modifier.fillMaxSize().studioCard()) {
    AnimatedContent(face.end, transitionSpec = { (fadeIn(tween(240, 60)) + scaleIn(tween(280, 60), .95f)) togetherWith fadeOut(tween(100)) }, label = "game") { end ->
      Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp)) {
        if (end == null) Offers(face, choose, Modifier.weight(1f))
        else Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) { Went(end) }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(66.dp), verticalAlignment = Alignment.CenterVertically) {
          GoButton(stringResource(if (end == null) R.string.game_start else R.string.game_again), start,
            Modifier.width(220.dp).fillMaxHeight().testTag("game_start"), icon = if (end == null) Icons.Filled.PlayArrow else Icons.Filled.Refresh)
          Words(stringResource(if (end == null) R.string.game_any_key else R.string.game_play_c), 21.sp, Modifier.weight(1f).padding(start = 18.dp),
            Hue.Soft)
          DoorButton(stringResource(if (end == null) R.string.game_back else R.string.game_done), leave,
            Modifier.width(140.dp).fillMaxHeight().testTag("game_leave"))
        }
      }
    }
  }
}

/** The games side by side, and under them what there is to do in the one that is chosen. */
@Composable
private fun Offers(face: GamesFace, choose: (Int) -> Unit, modifier: Modifier) {
  Column(modifier.fillMaxWidth()) {
    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      for ((i, offer) in face.offers.withIndex()) {
        val chosen = i == face.chosen
        Pressable({ choose(i) }, Modifier.weight(1f).fillMaxHeight().testTag("game_$i"), shape = RoundedCornerShape(24.dp),
          fill = SolidColor(if (chosen) Color(0xFF3A3110) else Hue.Raised), edge = if (chosen) Hue.Gold else Hue.Edge) {
          GameSign(offer.mark, Modifier.padding(start = 11.dp, end = 10.dp).size(44.dp))
          Column(Modifier.weight(1f).padding(end = 6.dp), verticalArrangement = Arrangement.Center) {
            Words(offer.name, 22.sp, weight = FontWeight.SemiBold, line = 27.sp)
            if (offer.best != null) Words(offer.best, 18.sp, color = Hue.Gold, weight = FontWeight.SemiBold, line = 22.sp, figures = true)
          }
        }
      }
    }
    Spacer(Modifier.height(9.dp))
    Words(face.offers.getOrNull(face.chosen)?.how.orEmpty(), 21.sp, Modifier.padding(start = 6.dp).testTag("game_how"), Hue.Soft, line = 26.sp)
  }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Went(end: GameEnd) {
  Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
    Words(end.heading.uppercase(), 17.sp, color = if (end.won) Hue.Gold else Hue.Sky, weight = FontWeight.SemiBold, spacing = .09.em)
    Row {
      Words(end.figure, 62.sp, Modifier.alignByBaseline().testTag("game_score"), weight = FontWeight.Bold, line = 68.sp, figures = true)
      if (end.unit != null) Words(end.unit, 25.sp, Modifier.alignByBaseline().padding(start = 12.dp), weight = FontWeight.SemiBold)
    }
  }
  Column(Modifier.width(250.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
    for (line in end.lines) when (line.of) {
      GameLine.Of.PLAIN -> Words(line.text, 21.sp, color = Hue.Soft, figures = true)
      GameLine.Of.WATCH -> Words(line.text, 24.sp, color = Hue.Coral, weight = FontWeight.SemiBold)
      GameLine.Of.BEST -> Words(line.text, 21.sp, color = Hue.Gold, figures = true)
    }
  }
}

/** The one thing to press while a game is played. */
@Composable
internal fun GameStop(stop: () -> Unit) {
  DoorButton(stringResource(R.string.game_stop), stop, Modifier.fillMaxSize().padding(2.dp).testTag("game_stop"), size = 24.sp, gap = 11.dp) {
    Box(Modifier.size(18.dp).background(Color.White, RoundedCornerShape(4.dp)))
  }
}

/** Something else there is to press, on the other side. */
@Composable
internal fun GameAside(text: String, press: () -> Unit) {
  DoorButton(text, press, Modifier.fillMaxSize().padding(2.dp).testTag("game_aside"), size = 22.sp, gap = 9.dp) {
    Canvas(Modifier.size(20.dp)) {
      val u = size.minDimension / 20f
      val point = Path().apply {
        moveTo(2.5f * u, 3f * u)
        lineTo(13f * u, 10f * u)
        lineTo(2.5f * u, 17f * u)
        close()
      }
      drawPath(point, Color.White)
      drawPath(point, Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(2.4f * u, join = androidx.compose.ui.graphics.StrokeJoin.Round))
      drawLine(Color.White, androidx.compose.ui.geometry.Offset(17.4f * u, 3f * u), androidx.compose.ui.geometry.Offset(17.4f * u, 17f * u), 3f * u,
        androidx.compose.ui.graphics.StrokeCap.Round)
    }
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

/** Five stars and the lines between them. */
@Composable
internal fun ConstellationMark(modifier: Modifier, star: Color = Hue.Gold, line: Color = Hue.Sky) = Canvas(modifier) {
  val u = size.minDimension / 24f
  val at = listOf(2.8f to 18.5f, 7.6f to 8.6f, 13f to 13.6f, 17.4f to 4.6f, 21.4f to 15.6f).map { (x, y) -> androidx.compose.ui.geometry.Offset(x * u, y * u) }
  for ((a, b) in at.zipWithNext()) drawLine(line, a, b, 1.5f * u, androidx.compose.ui.graphics.StrokeCap.Round)
  for ((i, middle) in at.withIndex()) drawCircle(star, (if (i % 2 == 0) 2.5f else 3.3f) * u, middle)
}

/** Two notes under one beam. */
@Composable
internal fun NotesMark(modifier: Modifier, note: Color = Hue.Gold, beam: Color = Hue.Sky) = Canvas(modifier) {
  val u = size.minDimension / 24f
  fun at(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x * u, y * u)
  val flag = Path().apply {
    moveTo(8.4f * u, 4.6f * u)
    lineTo(20.4f * u, 2.2f * u)
    lineTo(20.4f * u, 7.4f * u)
    lineTo(8.4f * u, 9.8f * u)
    close()
  }
  drawPath(flag, beam)
  drawPath(flag, beam, style = androidx.compose.ui.graphics.drawscope.Stroke(1.4f * u, join = androidx.compose.ui.graphics.StrokeJoin.Round))
  drawLine(beam, at(8.6f, 6f), at(8.6f, 18.4f), 2.1f * u, androidx.compose.ui.graphics.StrokeCap.Round)
  drawLine(beam, at(20.2f, 4f), at(20.2f, 15.8f), 2.1f * u, androidx.compose.ui.graphics.StrokeCap.Round)
  drawCircle(note, 4.1f * u, at(5.4f, 18.6f))
  drawCircle(note, 4.1f * u, at(17f, 16.2f))
}

@Composable
internal fun GameSign(mark: GameMark, modifier: Modifier) = when (mark) {
  GameMark.STAR -> FallingStarMark(modifier)
  GameMark.CONSTELLATION -> ConstellationMark(modifier)
  GameMark.NOTES -> NotesMark(modifier)
}
