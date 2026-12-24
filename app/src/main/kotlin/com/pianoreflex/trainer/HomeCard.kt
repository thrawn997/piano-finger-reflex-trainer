package com.pianoreflex.trainer

import android.content.res.Resources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** One control of the console, as it is to be drawn. */
internal data class DockButton(val name: String, val text: String, val shown: Boolean = true, val usable: Boolean = true,
  val checked: Boolean = false)

/** One drill to choose. [next] says that it is the step of the path to be on. */
internal data class DrillTile(val button: DockButton, val mark: Mark, val next: Boolean = false)

/** What the card has open. */
internal enum class Page { HOME, DRILLS }

/** Everything the console says at one moment. */
internal data class DockFace(
  val page: Page = Page.HOME,
  val running: Boolean = false,
  val menuOpen: Boolean = false,
  val canDock: Boolean = false,
  /** Something to do or to know right now, in a few words. It takes the place of what is said less urgently. */
  val notice: String = "",
  /** Over the title: where on the path this is, or how the round went. */
  val kicker: String = "",
  /** What Play will start, or in a word how the round went. */
  val title: String = "",
  val line: String = "",
  /** Something was won: the words over the title are gold. */
  val won: Boolean = false,
  /** The step of the path being worked on, counted from 1, or 0 when they are all done; and how near it is to its mark. */
  val step: Int = 0,
  val steps: Int = LessonPath.STEPS,
  val near: Float = 0f,
  /** What Play starts is that step, and not a drill picked by hand. */
  val byPath: Boolean = false,
  val play: DockButton = DockButton("Start", ""),
  val again: Boolean = false,
  val songs: DockButton = DockButton("Songs", ""),
  val games: DockButton = DockButton("Games", ""),
  val guide: DockButton = DockButton("Note guide", ""),
  val leave: DockButton = DockButton("Leave", ""),
  /** The way back to the path, while a drill picked by hand is on the card. */
  val back: String = "",
  val mark: Mark = Mark.LETTER,
  val drills: List<DrillTile> = emptyList(),
  val lengthLabel: String = "",
  val handsLabel: String = "",
  val handsUsable: Boolean = true,
  val voiceLabel: String = "",
  val voiceMark: Mark = Mark.VOICE,
  /** How far into the round, and how long it is: 0 for one without an end. For one against the clock, [clock] is the seconds left. */
  val done: Int = 0,
  val length: Int = 0,
  val clock: Int = -1,
  val today: Int = 0,
  val goal: Int = 0
) {
  /** The card makes way for what is being played, and for the app's own window, which opens where it stands. */
  val cardUp get() = !running && !menuOpen
}

/** What the console can be asked for. */
internal class ConsoleActions(
  val tap: (String) -> Unit,
  val open: (Page) -> Unit,
  val chooseDrill: (String) -> Unit,
  val backToPath: () -> Unit,
  val cycleLength: () -> Unit,
  val cycleHands: () -> Unit,
  val cycleVoice: () -> Unit,
  val dockHome: () -> Unit
)

/** The words for a round that has just been played: over the title, the title, and the line under it. */
internal fun roundWords(res: Resources, round: RoundResult, next: String): Triple<String, String, String> {
  if (round.reached > 0) {
    return Triple(res.getString(R.string.home_step_done, round.reached), res.getString(R.string.home_step_done_title),
      if (next.isEmpty()) res.getString(R.string.path_all_done) else res.getString(R.string.home_next, next))
  }
  val title = when {
    round.best -> R.string.home_best
    round.accuracy == 100 -> R.string.home_flawless
    round.quicker >= NOTICED_MS -> R.string.home_quicker
    round.accuracy >= 90 -> R.string.home_nice
    else -> R.string.home_good
  }
  val figures = listOfNotNull(
    if (round.best) res.getString(R.string.sprint_summary_headline, round.done) else null,
    if (round.alone >= 0) res.getString(R.string.home_alone, round.alone, round.done) else null,
    if (round.even >= 0) res.getString(R.string.home_even, round.even) else Ui.seconds(round.averageMs),
    res.getString(R.string.card_recap_right, round.accuracy),
    if (round.even < 0 && round.alone < 0 && round.quicker >= NOTICED_MS) res.getString(R.string.card_recap_faster, Ui.seconds(round.quicker)) else null)
  return Triple(res.getString(R.string.home_round_done), res.getString(title), figures.joinToString(" · "))
}

/** Letters in a notice from which it wants a second line. */
private const val LONG = 46

/** A change in the average smaller than this is not one. */
private const val NOTICED_MS = 50

/** The card over the strip: where the player is, and the one thing to press. */
@Composable
internal fun HomeCard(face: DockFace, act: ConsoleActions) {
  AnimatedVisibility(face.cardUp, enter = fadeIn(tween(220)) + slideInVertically(tween(320)) { it / 5 } + scaleIn(tween(320), .94f),
    exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it / 6 } + scaleOut(tween(180), .95f)) {
    Box(Modifier.fillMaxSize().studioCard()) {
      AnimatedContent(face.page, transitionSpec = {
        (fadeIn(tween(200, 60)) + scaleIn(tween(240, 60), .97f)) togetherWith fadeOut(tween(100))
      }, label = "page") { page ->
        when (page) {
          Page.HOME -> Home(face, act)
          Page.DRILLS -> Drills(face, act)
        }
      }
    }
  }
}

@Composable
private fun Home(face: DockFace, act: ConsoleActions) {
  Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp)) {
    Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
      val near by animateFloatAsState(if (face.byPath) face.near else 0f, tween(1100), label = "near")
      NearRing(near, Modifier.size(110.dp)) {
        if (face.byPath) {
          Row(verticalAlignment = Alignment.Bottom) {
            Words("${(near * 100).roundToInt()}", 38.sp, weight = FontWeight.SemiBold, figures = true)
            Words("%", 20.sp, Modifier.padding(bottom = 5.dp), Hue.Soft)
          }
        } else DrillMark(face.mark, Hue.Gold, 58, Hue.Field)
      }
      Spacer(Modifier.width(22.dp))
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
        Words(face.kicker.uppercase(), 15.sp, color = if (face.won) Hue.Gold else Hue.Sky, weight = FontWeight.SemiBold, spacing = .09.em)
        Words(face.title, 37.sp, weight = FontWeight.SemiBold, line = 44.sp, modifier = Modifier.testTag("home_title"))
        val urgent = face.notice.isNotEmpty()
        Words(if (urgent) face.notice else face.line, 19.5.sp, color = if (urgent) Hue.Gold else Hue.Soft, lines = if (urgent) 2 else 1,
          line = 24.sp, modifier = Modifier.testTag("home_line"))
        if (face.byPath && face.step > 0 && !(urgent && face.notice.length > LONG)) {
          val said = stringResource(R.string.path_journey_description, face.step.toString(), face.steps.toString(), face.line)
          StepDots(face.step, face.steps, Modifier.padding(top = 11.dp).semantics { contentDescription = said })
        }
      }
      if (face.back.isNotEmpty()) {
        Spacer(Modifier.width(12.dp))
        DoorButton(face.back, act.backToPath, Modifier.height(60.dp).width(134.dp).testTag("dock_path"), size = 18.sp) {
          Icon(Icons.Filled.Star, null, Modifier.size(22.dp), tint = Hue.Gold)
        }
      }
    }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth().height(68.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      GoButton(face.play.text, { act.tap(face.play.name) }, Modifier.weight(1.5f).fillMaxHeight().testTag("dock_start"), face.play.usable,
        if (face.again) Icons.Filled.Refresh else Icons.Filled.PlayArrow)
      if (face.songs.shown) DoorButton(face.songs.text, { act.tap(face.songs.name) }, Modifier.weight(1f).fillMaxHeight().testTag("dock_songs"),
        face.songs.usable) {
        Icon(painterResource(R.drawable.ic_melody), null, Modifier.size(27.dp), tint = Hue.Aqua)
      }
      if (face.games.shown) DoorButton(face.games.text, { act.tap(face.games.name) }, Modifier.weight(1f).fillMaxHeight().testTag("dock_games"),
        face.games.usable) { FallingStarMark(Modifier.size(28.dp)) }
      DoorButton(stringResource(R.string.home_drills), { act.open(Page.DRILLS) }, Modifier.weight(1f).fillMaxHeight().testTag("dock_drills")) {
        DrillMark(Mark.FINGER, Hue.Lilac, 26)
      }
    }
  }
}

/** Every drill, with how long a round is and for which hand. Choosing one puts it on the card; Play is a touch away. */
@Composable
private fun Drills(face: DockFace, act: ConsoleActions) {
  val back = stringResource(R.string.home_back)
  val voice = stringResource(R.string.dock_voice, face.voiceLabel)
  Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(Modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
      DoorButton("", { act.open(Page.HOME) }, Modifier.size(60.dp).testTag("dock_back").semantics { contentDescription = back }, gap = 0.dp) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(28.dp), tint = Color.White)
      }
      Words(stringResource(R.string.home_drills), 29.sp, Modifier.weight(1f).padding(start = 6.dp), weight = FontWeight.SemiBold)
      DoorButton(face.voiceLabel, act.cycleVoice, Modifier.width(150.dp).fillMaxHeight().testTag("dock_voice").semantics { contentDescription = voice }, size = 18.sp) {
        DrillMark(face.voiceMark, Hue.Sky, 26)
      }
      DoorButton(face.lengthLabel, act.cycleLength, Modifier.width(158.dp).fillMaxHeight().testTag("dock_length"), size = 18.sp) {
        DrillMark(Mark.LENGTH, Hue.Sky, 24)
      }
      DoorButton(face.handsLabel, act.cycleHands, Modifier.width(146.dp).fillMaxHeight().testTag("dock_hands"), face.handsUsable, size = 18.sp) {
        DrillMark(when (face.handsLabel) {
          stringResource(R.string.hand_left_title) -> Mark.LEFT
          stringResource(R.string.hand_right_title) -> Mark.RIGHT
          else -> Mark.BOTH
        }, Hue.Sky, 26)
      }
    }
    for (row in face.drills.chunked(PER_ROW)) {
      Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (tile in row) DrillButton(tile, act)
        repeat(PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
      }
    }
  }
}

private const val PER_ROW = 4

@Composable
private fun RowScope.DrillButton(tile: DrillTile, act: ConsoleActions) {
  val chosen = tile.button.checked
  DoorButton(tile.button.text, { act.chooseDrill(tile.button.name) }, Modifier.weight(1f).fillMaxHeight().testTag("dock_mode_${tile.button.name}"),
    tile.button.usable, chosen, 17.5.sp, 8.dp, RoundedCornerShape(24.dp)) {
    if (tile.next) Icon(Icons.Filled.Star, null, Modifier.size(24.dp), tint = Hue.Gold)
    else DrillMark(tile.mark, if (chosen) Hue.Gold else Hue.Sky, 25)
  }
}

/** The strip under the card: what is always there. During a round it is all there is of the console. */
@Composable
internal fun ConsoleStrip(face: DockFace, act: ConsoleActions) {
  Box(Modifier.fillMaxSize().studioCard(CircleShape).padding(horizontal = 7.dp, vertical = 7.dp)) {
    AnimatedContent(face.running, transitionSpec = { fadeIn(tween(220, 80)) togetherWith fadeOut(tween(100)) }, label = "strip") { running ->
      Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        if (running) Playing(face, act) else Resting(face, act)
      }
    }
  }
}

@Composable
private fun RowScope.Playing(face: DockFace, act: ConsoleActions) {
  DoorButton(stringResource(R.string.stop), { act.tap("Start") }, Modifier.width(148.dp).fillMaxHeight().testTag("dock_start")) {
    Box(Modifier.size(18.dp).background(Color.White, RoundedCornerShape(4.dp)))
  }
  Spacer(Modifier.width(20.dp))
  Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
    if (face.notice.isNotEmpty()) Words(face.notice, 18.sp, color = Hue.Gold, lines = 2, line = 21.sp)
    else Row(verticalAlignment = Alignment.CenterVertically) {
      val count = when {
        face.clock >= 0 -> "${face.clock} s"
        face.length > 0 -> "${face.done}/${face.length}"
        else -> "${face.done}"
      }
      Words(count, 25.sp, weight = FontWeight.SemiBold, figures = true)
      if (face.length > 0) {
        Spacer(Modifier.width(16.dp))
        val gone by animateFloatAsState((face.done / face.length.toFloat()).coerceIn(0f, 1f), tween(260), label = "gone")
        Canvas(Modifier.weight(1f).height(10.dp)) {
          val r = size.height / 2
          drawLine(Hue.Edge.copy(alpha = .4f), Offset(r, r), Offset(size.width - r, r), size.height * .7f, StrokeCap.Round)
          if (gone > 0f) drawLine(Hue.Mint, Offset(r, r), Offset(r + (size.width - 2 * r) * gone, r), size.height, StrokeCap.Round)
        }
      }
    }
  }
  Today(face, Modifier.padding(start = 20.dp, end = 18.dp))
}

@Composable
private fun RowScope.Resting(face: DockFace, act: ConsoleActions) {
  QuietButton(stringResource(if (face.menuOpen) R.string.dock_fold else R.string.dock_more), { act.tap("Menu") },
    Modifier.width(118.dp).fillMaxHeight().testTag("dock_menu"), tint = if (face.menuOpen) Hue.Gold else Hue.Soft) {
    Icon(if (face.menuOpen) Icons.Filled.KeyboardArrowDown else Icons.Filled.Menu, null, Modifier.size(23.dp),
      tint = if (face.menuOpen) Hue.Gold else Hue.Soft)
  }
  if (face.guide.shown) {
    Spacer(Modifier.width(12.dp))
    QuietButton(face.guide.text, { act.tap(face.guide.name) }, Modifier.width(138.dp).fillMaxHeight().testTag("dock_guide"), face.guide.usable) {
      Icon(painterResource(R.drawable.ic_piano), null, Modifier.size(24.dp), tint = Hue.Soft)
    }
  }
  Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { Today(face, Modifier) }
  if (face.canDock) {
    QuietButton(stringResource(R.string.dock_back_to_keys), act.dockHome, Modifier.width(112.dp).fillMaxHeight().testTag("dock_home"), tint = Hue.Sky) {
      DrillMark(Mark.DOCK, Hue.Sky, 21)
    }
    Spacer(Modifier.width(12.dp))
  }
  QuietButton(face.leave.text, { act.tap(face.leave.name) }, Modifier.width(106.dp).fillMaxHeight().testTag("dock_leave"), face.leave.usable) {
    DrillMark(Mark.EXIT, Hue.Soft, 21)
  }
}

/** What has been played today against what was meant to be. */
@Composable
private fun Today(face: DockFace, modifier: Modifier) {
  if (face.goal <= 0) return
  val met = face.today >= face.goal
  Row(modifier.testTag("dock_today"), verticalAlignment = Alignment.CenterVertically) {
    NearRing(face.today / face.goal.toFloat(), Modifier.size(30.dp), 4.dp, if (met) Hue.Gold else Hue.Mint) {
      if (met) Icon(Icons.Filled.Star, null, Modifier.size(15.dp), tint = Hue.Gold)
    }
    Spacer(Modifier.width(9.dp))
    Words(stringResource(R.string.home_today, face.today, face.goal), 16.5.sp, color = if (met) Hue.Gold else Hue.Soft, figures = true)
  }
}
