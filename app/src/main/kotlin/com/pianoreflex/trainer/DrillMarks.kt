package com.pianoreflex.trainer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

/** Small silhouettes read above a real keyboard, even when two accent colours wash out to white. */
internal enum class Mark { LETTER, FINGER, RIGHT, LEFT, BOTH, RUN, BLACK, HOLD, STAFF, MIXED, LENGTH, EXIT, DOCK, VOICE, VOICE_LATE, VOICE_OFF }

/** The mark for a drill, by its number in [StatsStore]. */
internal fun markOf(mode: Int): Mark = when (mode) {
  StatsStore.FINGER -> Mark.FINGER
  StatsStore.BOTH -> Mark.BOTH
  StatsStore.RUNS, StatsStore.SCALE -> Mark.RUN
  StatsStore.BLACK -> Mark.BLACK
  StatsStore.HOLD -> Mark.HOLD
  StatsStore.STAFF, StatsStore.STAFF_PAIR, StatsStore.STAFF_BASS -> Mark.STAFF
  StatsStore.RHYTHM -> Mark.LENGTH
  MIXED_DRILL -> Mark.MIXED
  else -> Mark.LETTER
}

/** Mixed review has no number of its own: what is played in it is kept under the drill it came from. */
internal const val MIXED_DRILL = -1

@Composable
internal fun DrillMark(mark: Mark, ink: Color, edge: Int = 22, under: Color = Hue.Raised) {
  Canvas(Modifier.size(edge.dp)) {
    scale(size.width / 24f, pivot = Offset.Zero) {
      fun line(x: Float, y: Float, ex: Float, ey: Float, width: Float = 2.4f) {
        drawLine(ink, Offset(x, y), Offset(ex, ey), width, StrokeCap.Round)
      }
      fun hand(x: Float, direction: Float, s: Float) {
        val height = if (s < 1f) .7f else 1f
        fun finger(u: Float, top: Float) = line(x + u * s * direction, 18f - top * height,
          x + u * s * direction, 16f, 2.9f * s)
        finger(-4f, 14f)
        finger(0f, 16f)
        finger(4f, 14f)
        finger(8f, 11f)
        line(x - 5f * direction * s, 18f, x - 10f * direction * s, 18f - 7f * height, 3.2f * s)
        drawRoundRect(ink, Offset(x + (direction * 2 - 7.5f) * s, 18f - 6f * height),
          Size(15f * s, 10f * height), CornerRadius(4f * s))
      }
      when (mark) {
        Mark.LETTER -> {
          line(4f, 20f, 11.5f, 4f, 3f)
          line(12.5f, 4f, 20f, 20f, 3f)
          line(7f, 14f, 17f, 14f, 3f)
        }
        // A fingertip tapping a key describes the drill without suggesting a particular hand.
        Mark.FINGER -> {
          drawCircle(ink, 5.8f, Offset(12f, 7f), style = Stroke(1.8f))
          line(12f, 7f, 12f, 15f, 5.6f)
          line(4f, 20f, 20f, 20f, 3.4f)
        }
        Mark.RIGHT -> hand(12f, 1f, 1f)
        Mark.LEFT -> hand(12f, -1f, 1f)
        Mark.BOTH -> {
          hand(5f, -1f, .5f)
          hand(19f, 1f, .5f)
        }
        Mark.RUN -> for (i in 0..3) {
          val x = 4.5f + 5f * i
          val y = 17f - 4f * i
          line(x, y, x, 20f, 3f)
        }
        Mark.BLACK -> {
          drawRoundRect(ink, Offset(1.5f, 3f), Size(21f, 18f), CornerRadius(2.5f))
          for (x in 8..16 step 8) {
            drawLine(under, Offset(x.toFloat(), 3f), Offset(x.toFloat(), 13f), 4f)
            drawLine(under, Offset(x.toFloat(), 13f), Offset(x.toFloat(), 21f), 1.5f)
          }
        }
        Mark.HOLD -> {
          // One finger pinned down on the key beside a second finger striking.
          drawCircle(ink, 3.4f, Offset(7f, 13.5f))
          line(7f, 5f, 7f, 13.5f, 3.2f)
          drawCircle(ink, 4.6f, Offset(17f, 7f), style = Stroke(1.8f))
          line(17f, 7f, 17f, 14.5f, 3.2f)
          line(3f, 20f, 21f, 20f, 3.2f)
        }
        Mark.STAFF -> {
          // Three lines of a staff with a note sitting on the middle one.
          line(2f, 6f, 22f, 6f, 1.6f)
          line(2f, 12f, 22f, 12f, 1.6f)
          line(2f, 18f, 22f, 18f, 1.6f)
          drawCircle(ink, 3.6f, Offset(13f, 12f))
        }
        Mark.MIXED -> {
          // Interleaved crossing arrows representing mixed review across learned drills.
          line(3f, 7f, 8f, 7f, 2.3f)
          line(8f, 7f, 16f, 17f, 2.3f)
          line(16f, 17f, 21f, 17f, 2.3f)
          line(17.5f, 13.5f, 21f, 17f, 2.2f)
          line(17.5f, 20.5f, 21f, 17f, 2.2f)
          line(3f, 17f, 8f, 17f, 2.3f)
          line(8f, 17f, 16f, 7f, 2.3f)
          line(16f, 7f, 21f, 7f, 2.3f)
          line(17.5f, 3.5f, 21f, 7f, 2.2f)
          line(17.5f, 10.5f, 21f, 7f, 2.2f)
        }
        Mark.LENGTH -> {
          drawCircle(ink, 8f, Offset(12f, 14f), style = Stroke(2.3f))
          line(10f, 2f, 14f, 2f)
          line(12f, 14f, 15f, 11f)
          line(18f, 8f, 20f, 6f)
        }
        Mark.EXIT -> {
          line(10f, 3f, 3f, 3f)
          line(3f, 3f, 3f, 21f)
          line(3f, 21f, 10f, 21f)
          line(10f, 12f, 21f, 12f)
          line(16f, 7f, 21f, 12f)
          line(16f, 17f, 21f, 12f)
        }
        Mark.VOICE, Mark.VOICE_LATE, Mark.VOICE_OFF -> {
          drawPath(Path().apply {
            moveTo(2f, 9f)
            lineTo(6f, 9f)
            lineTo(11.5f, 4f)
            lineTo(11.5f, 20f)
            lineTo(6f, 15f)
            lineTo(2f, 15f)
            close()
          }, ink)
          fun wave(r: Float) = drawArc(ink, -48f, 96f, false, Offset(11f - r, 12f - r), Size(2f * r, 2f * r), style = Stroke(2.2f, cap = StrokeCap.Round))
          when (mark) {
            Mark.VOICE -> {
              wave(5f)
              wave(9.6f)
            }
            Mark.VOICE_LATE -> {
              // A clock: it lets the player go first.
              drawCircle(ink, 4.6f, Offset(18.4f, 12f), style = Stroke(1.8f))
              line(18.4f, 12f, 18.4f, 9.6f, 1.5f)
              line(18.4f, 12f, 20f, 13f, 1.5f)
            }
            else -> {
              line(15.5f, 9f, 21.5f, 15f, 2.3f)
              line(21.5f, 9f, 15.5f, 15f, 2.3f)
            }
          }
        }
        Mark.DOCK -> {
          line(3f, 16f, 3f, 21f)
          line(3f, 21f, 21f, 21f)
          line(21f, 16f, 21f, 21f)
          line(12f, 3f, 12f, 15f)
          line(7f, 10f, 12f, 15f)
          line(17f, 10f, 12f, 15f)
        }
      }
    }
  }
}
