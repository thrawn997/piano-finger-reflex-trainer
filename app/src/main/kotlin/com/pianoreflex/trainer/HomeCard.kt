package com.pianoreflex.trainer

import android.content.res.Resources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** One control of the console, as it is to be drawn. */
internal data class DockButton(val name: String, val text: String, val shown: Boolean = true, val usable: Boolean = true,
  val checked: Boolean = false)

/** One drill to choose. */
internal data class DrillTile(val button: DockButton, val mark: Mark)

/** One step of the path, counted from 1: whether it has been reached before, how near it is to passing, and what it still needs. */
internal data class PathStep(
  val number: Int,
  val name: String,
  val done: Boolean,
  val near: Float,
  val lacks: String = "",
  val checks: List<StepCheck> = emptyList()
) {
  val lesson get() = LessonPath.LESSON[number - 1]
}

/** What the card has open. */
internal enum class Page { HOME, LESSONS, GUIDE }

/** Where the drill on the card is, seen from the step the player is on: that one, one further on, one done before, or on no path at all. */
internal enum class Place { OWN, AHEAD, DONE, EXTRA }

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
  /** The step of the path the player is on, counted from 1, or 0 when they are all done. */
  val step: Int = 0,
  /** The step Play will start, or 0 for a drill that is on no path; and where that is. */
  val on: Int = 0,
  val place: Place = Place.OWN,
  val path: List<PathStep> = emptyList(),
  /** Compact pass-criteria pills for the step on the card, shown so every target is visible at once. */
  val checks: List<StepCheck> = emptyList(),
  /** Active progressive stage tag for staff steps (e.g. "Stage 1/3 · C4–G4"), or empty. */
  val stageLabel: String = "",
  /** True when the step on the card has an interactive tutorial the player hasn't stepped through yet. */
  val guideUnseen: Boolean = false,
  /** Interactive multi-slide Lesson Guide state when [page] is [Page.GUIDE]. */
  val guideState: GuideState = GuideState(),
  /** Lesson numbers (1..4) that have at least one step whose guide hasn't been viewed yet. */
  val unseenLessons: Set<Int> = emptySet(),
  /** What still needs work to pass the step on the card, kept visible right after a round finishes. */
  val nextGoal: String = "",
  val play: DockButton = DockButton("Start", ""),
  /** The card tells how a round went; [again] where it can be played again, and the step has not just been reached. */
  val news: Boolean = false,
  val again: Boolean = false,
  val songs: DockButton = DockButton("Songs", ""),
  val games: DockButton = DockButton("Games", ""),
  val guide: DockButton = DockButton("Note guide", ""),
  val close: DockButton = DockButton("Close", ""),
  val mark: Mark = Mark.LETTER,
  /** The lesson that is open among the lessons, or 0 for the drills that are in none. */
  val lesson: Int = 1,
  val extras: List<DrillTile> = emptyList(),
  val lengthLabel: String = "",
  val handsLabel: String = "",
  val handsUsable: Boolean = true,
  val voiceLabel: String = "",
  val voiceMark: Mark = Mark.VOICE,
  /** How far into the round, and how long it is: 0 for one without an end. For one against the clock, [clock] is the seconds left. */
  val done: Int = 0,
  val length: Int = 0,
  val clock: Int = -1,
  /** While a drill is played that has no round to be counted: what its step still needs, and how near that is. */
  val need: String = "",
  val nearer: Float = 0f,
  val today: Int = 0,
  val goal: Int = 0
) {
  /** The card makes way for what is being played, and for the app's own window, which opens where it stands. */
  val cardUp get() = !running && !menuOpen
  /** The player has left their own step for something else. It shows on all of the console until they are back. */
  val away get() = step > 0 && place != Place.OWN
  val near get() = path.getOrNull(on - 1)?.near ?: 0f
  /** The steps the player looks at that are not their own, for the sky to show them as well. */
  val looked: IntRange? get() = when {
    page == Page.LESSONS -> path.filter { it.lesson == lesson }.takeIf { it.isNotEmpty() && it.none { s -> s.number == step } }?.let { it.first().number..it.last().number }
    on > 0 && place != Place.OWN -> on..on
    else -> null
  }
}

/** What the console can be asked for. */
internal class ConsoleActions(
  val tap: (String) -> Unit,
  val open: (Page) -> Unit,
  val openLesson: (Int) -> Unit,
  val pickStep: (Int) -> Unit,
  val pickDrill: (String) -> Unit,
  val backToPath: () -> Unit,
  val cycleLength: () -> Unit,
  val cycleHands: () -> Unit,
  val cycleVoice: () -> Unit,
  val dockHome: () -> Unit,
  val openGuide: () -> Unit = {},
  val openLessonGuide: (Int) -> Unit = {},
  val guidePrev: () -> Unit = {},
  val guideNext: () -> Unit = {},
  val guideReplay: () -> Unit = {},
  val guideStart: () -> Unit = {}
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
  val figures = if (round.figures != null) listOf(round.figures) else listOfNotNull(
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
    Box(Modifier.fillMaxSize().studioCard(edge = edgeOf(face))) {
      AnimatedContent(face.page, transitionSpec = {
        (fadeIn(tween(200, 60)) + scaleIn(tween(240, 60), .97f)) togetherWith fadeOut(tween(100))
      }, label = "page") { page ->
        when (page) {
          Page.HOME -> Home(face, act)
          Page.LESSONS -> Lessons(face, act)
          Page.GUIDE -> GuidePage(face, act)
        }
      }
    }
  }
}

/** The console has an edge of another colour while something else than the player's own step is on it. */
@Composable
private fun edgeOf(face: DockFace): Color {
  val edge by animateColorAsState(if (face.away) Hue.Lilac else Hue.Edge, tween(320), label = "edge")
  return edge
}

@Composable
private fun Home(face: DockFace, act: ConsoleActions) {
  // Before a round of something else, that is what is best to do next: it was asked for. After it, going back is.
  val backFirst = face.away && face.news
  Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 16.dp)) {
    Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
      val done = face.place == Place.DONE
      val near by animateFloatAsState(if (done) 1f else face.near, tween(1100), label = "near")
      NearRing(near, Modifier.size(108.dp), color = if (face.place == Place.AHEAD) Hue.Lilac else Hue.Gold) {
        if (done) Icon(Icons.Filled.Star, null, Modifier.size(54.dp), tint = Hue.Gold)
        else if (face.on > 0) Percent(near, 34.sp, 18.sp, 4.dp, stringResource(R.string.home_ring_done), 13.5.sp)
        else DrillMark(face.mark, Hue.Gold, 56, Hue.Field)
      }
      Spacer(Modifier.width(20.dp))
      val urgent = face.notice.isNotEmpty()
      val showChecks = !urgent && face.checks.isNotEmpty()
      val journeySaid = if (face.step == 0) "" else stringResource(R.string.path_journey_description, face.step.toString(), face.path.size.toString(), face.line)
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Words(face.kicker.uppercase(), 14.sp, color = if (face.won) Hue.Gold else if (face.away) Hue.Lilac else Hue.Sky, weight = FontWeight.SemiBold,
            spacing = .08.em)
          if (!face.away && face.path.isNotEmpty()) {
            Spacer(Modifier.width(12.dp))
            StepDots(face.path, face.step, face.on, Modifier.semantics { contentDescription = journeySaid })
          }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Words(face.title, 32.sp, weight = FontWeight.SemiBold, line = 36.sp, modifier = Modifier.weight(1f, fill = false).testTag("home_title"), least = 20.sp)
          if (face.stageLabel.isNotEmpty() && !face.news) {
            Spacer(Modifier.width(8.dp))
            Box(
              Modifier.height(24.dp)
                .background(Color(0xFF152046), RoundedCornerShape(12.dp))
                .border(1.5.dp, Hue.Sky, RoundedCornerShape(12.dp))
                .padding(horizontal = 8.dp)
                .testTag("home_stage_pill"),
              contentAlignment = Alignment.Center,
            ) {
              Words(face.stageLabel, 12.sp, color = Hue.Sky, weight = FontWeight.SemiBold, figures = true, least = 10.sp)
            }
          }
        }
        if (urgent) {
          Words(face.notice, 18.sp, color = Hue.Gold, lines = 2, line = 22.sp, modifier = Modifier.testTag("home_line"), least = 14.sp)
        } else if (face.news && face.nextGoal.isNotEmpty() && !face.away) {
          Words(face.line, 16.5.sp, color = Hue.Sky, lines = 1, line = 20.sp, modifier = Modifier.testTag("home_line"), least = 13.sp)
          Words(stringResource(R.string.home_next_goal, face.nextGoal), 15.5.sp, color = Color.White.copy(alpha = .94f), lines = 1, line = 19.sp,
            modifier = Modifier.padding(top = 1.dp).testTag("home_next_goal"), least = 12.sp)
        } else {
          val lineColor = if (face.on > 0 && face.place != Place.DONE && !face.news) Color.White.copy(alpha = .94f) else Hue.Soft
          Words(face.line, if (showChecks) 16.5.sp else 17.5.sp, color = lineColor, lines = 2, line = if (showChecks) 19.5.sp else 21.sp,
            modifier = Modifier.testTag("home_line"), least = 12.sp)
        }
        if (showChecks) {
          CheckChips(face.checks, compact = face.away, modifier = Modifier.padding(top = 5.dp).testTag("home_checks"))
        } else if (face.away && !(urgent && face.notice.length > LONG / 2) && face.path.isNotEmpty()) {
          StepDots(face.path, face.step, face.on, Modifier.padding(top = 8.dp).semantics { contentDescription = journeySaid })
        }
      }
      if (face.away) {
        Spacer(Modifier.width(12.dp))
        val aside = Modifier.height(60.dp).width(196.dp)
        if (backFirst) DoorButton(face.play.text, { act.tap(face.play.name) }, aside.testTag("dock_start"), face.play.usable, size = 19.sp) {
          Icon(Icons.Filled.Refresh, null, Modifier.size(24.dp), tint = Hue.Lilac)
        } else DoorButton(stringResource(R.string.home_back_to_step, face.step), act.backToPath, aside.testTag("dock_path"), chosen = true, size = 19.sp) {
          Icon(Icons.Filled.Star, null, Modifier.size(23.dp), tint = Hue.Gold)
        }
      }
    }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      val first = Modifier.weight(1.75f).fillMaxHeight()
      if (backFirst) GoButton(stringResource(R.string.home_back_to_step, face.step), act.backToPath, first.testTag("dock_path"), icon = Icons.Filled.Star, iconSize = 24.dp)
      else GoButton(face.play.text, { act.tap(face.play.name) }, first.testTag("dock_start"), face.play.usable,
        if (face.again) Icons.Filled.Refresh else Icons.Filled.PlayArrow)
      if (face.on > 0) {
        DoorButton(stringResource(R.string.home_guide), act.openGuide, Modifier.weight(1f).fillMaxHeight().testTag("dock_tutorial"),
          chosen = face.guideUnseen, size = 17.sp, gap = 5.dp) {
          GuideBookMark(Modifier.size(20.dp), if (face.guideUnseen) Hue.Gold else Hue.Sky)
        }
      }
      if (face.songs.shown) DoorButton(face.songs.text, { act.tap(face.songs.name) }, Modifier.weight(1f).fillMaxHeight().testTag("dock_songs"),
        face.songs.usable, size = 17.sp, gap = 5.dp) {
        Icon(painterResource(R.drawable.ic_melody), null, Modifier.size(21.dp), tint = Hue.Aqua)
      }
      if (face.games.shown) DoorButton(face.games.text, { act.tap(face.games.name) }, Modifier.weight(1f).fillMaxHeight().testTag("dock_games"),
        face.games.usable, size = 17.sp, gap = 5.dp) { FallingStarMark(Modifier.size(22.dp)) }
      DoorButton(stringResource(R.string.home_lessons), { act.open(Page.LESSONS) }, Modifier.weight(1f).fillMaxHeight().testTag("dock_lessons"),
        size = 17.sp, gap = 5.dp) {
        PathMark(Modifier.size(22.dp))
      }
    }
  }
}

/** Crisp solid-edge requirement chips for additive AR lenses: mint for passed, gold for current focus, soft for remaining. */
@Composable
private fun CheckChips(checks: List<StepCheck>, compact: Boolean, modifier: Modifier = Modifier) {
  val shown = if (!compact || checks.size <= 3) checks else {
    val unmet = checks.filter { !it.met }
    val met = checks.filter { it.met }
    when {
      met.size >= 2 -> unmet.take(2) + StepCheck(stringResource(R.string.path_check_more_met, met.size), met = true)
      else -> checks.take(3)
    }
  }
  Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
    for (check in shown) {
      val fill = when {
        check.met -> CHECK_MET_FILL
        check.focus -> CHECK_FOCUS_FILL
        else -> Hue.Raised
      }
      val edge = when {
        check.met -> Hue.Mint
        check.focus -> Hue.Gold
        else -> Hue.Edge.copy(alpha = .75f)
      }
      val ink = when {
        check.met -> Hue.Mint
        check.focus -> Hue.Gold
        else -> Hue.Soft
      }
      val label = if (check.met) "✓ ${check.text}" else check.text
      Box(Modifier.height(25.dp)
        .background(fill, RoundedCornerShape(13.dp))
        .border(1.5.dp, edge, RoundedCornerShape(13.dp))
        .padding(horizontal = if (compact) 7.dp else 9.dp),
        contentAlignment = Alignment.Center) {
        Words(label, if (compact) 12.5.sp else 13.5.sp, color = ink,
          weight = if (check.met || check.focus) FontWeight.SemiBold else FontWeight.Medium,
          figures = true, least = 10.5.sp)
      }
    }
  }
}

private val CHECK_MET_FILL = Color(0xFF0C2A25)
private val CHECK_FOCUS_FILL = Color(0xFF2B2110)

/** How near a step is to passing, in per cent, with an optional caption so the ring number is never a mystery. */
@Composable
private fun Percent(near: Float, size: TextUnit, sign: TextUnit, up: Dp, caption: String = "", captionSize: TextUnit = 12.sp) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Row(verticalAlignment = Alignment.Bottom) {
      Words("${(near * 100).roundToInt()}", size, weight = FontWeight.SemiBold, figures = true, line = size)
      Words("%", sign, Modifier.padding(bottom = up), Hue.Soft)
    }
    if (caption.isNotEmpty()) {
      Words(caption, captionSize, color = Hue.Soft, weight = FontWeight.Medium, line = captionSize)
    }
  }
}

/** Three stars on a way that climbs, as the path is drawn in the sky. */
@Composable
private fun PathMark(modifier: Modifier) {
  Canvas(modifier) {
    val u = size.width / 28f
    val stars = listOf(Offset(4.5f * u, 21f * u), Offset(14f * u, 15.5f * u), Offset(23.5f * u, 6.5f * u))
    drawLine(Hue.Gold, stars[0], stars[1], 1.8f * u, StrokeCap.Round)
    drawLine(Hue.Gold.copy(alpha = .6f), stars[1], stars[2], 1.8f * u, StrokeCap.Round)
    drawCircle(Hue.Gold, 3.4f * u, stars[0])
    drawCircle(Hue.Raised, 5.8f * u, stars[1])
    drawCircle(Hue.Mint, 4.8f * u, stars[1], style = Stroke(2f * u))
    drawCircle(Color.White, 2f * u, stars[1])
    drawCircle(Hue.Raised, 4f * u, stars[2])
    drawCircle(Hue.Gold, 3f * u, stars[2], style = Stroke(1.7f * u))
  }
}

/**
 * The path, a lesson at a time: the steps done, the player's own as the one bright place, and the ones ahead. Touching one
 * puts it on the card, where Play is a touch away. The last of the tabs has the drills that are on no path, and what holds for every round.
 */
@Composable
private fun Lessons(face: DockFace, act: ConsoleActions) {
  val back = stringResource(R.string.home_back)
  Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(Modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
      DoorButton("", { act.open(Page.HOME) }, Modifier.size(60.dp).testTag("dock_back").semantics { contentDescription = back }, gap = 0.dp) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(28.dp), tint = Color.White)
      }
      for ((lesson, steps) in face.path.groupBy { it.lesson }) {
        Tab(stringResource(R.string.home_lesson, lesson), face.lesson == lesson, steps.any { it.number == face.step }, { act.openLesson(lesson) }, "dock_lesson_$lesson") {
          StepDots(steps, face.step, face.on)
        }
      }
      Tab(stringResource(R.string.home_extras), face.lesson == 0, false, { act.openLesson(0) }, "dock_lesson_0")
    }
    AnimatedContent(face.lesson, Modifier.fillMaxWidth().weight(1f), transitionSpec = {
      // The path is walked along: what comes next comes from the right. The extras stand after its end.
      val on = (if (targetState == 0) Int.MAX_VALUE else targetState) > (if (initialState == 0) Int.MAX_VALUE else initialState)
      (fadeIn(tween(200, 40)) + slideInHorizontally(tween(260)) { if (on) it / 5 else -it / 5 }) togetherWith
        (fadeOut(tween(110)) + slideOutHorizontally(tween(260)) { if (on) -it / 5 else it / 5 })
    }, label = "lesson") { lesson ->
      if (lesson == 0) Extras(face, act) else StepsOf(face, lesson, act)
    }
  }
}

/** One lesson to look into, or the extras. The player's own has its name in the colour of their step. */
@Composable
private fun RowScope.Tab(text: String, open: Boolean, own: Boolean, onClick: () -> Unit, tag: String, dots: (@Composable () -> Unit)? = null) {
  Pressable(onClick, Modifier.weight(1f).fillMaxHeight().testTag(tag), shape = RoundedCornerShape(22.dp), fill = SolidColor(if (open) Hue.Raised else Color.Transparent),
    edge = if (open) Color.White else Hue.Edge.copy(alpha = .55f)) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Words(text, 18.sp, color = if (own) Hue.Mint else if (open) Color.White else Hue.Soft, weight = FontWeight.SemiBold, line = 22.sp)
      if (dots != null) {
        Spacer(Modifier.height(3.dp))
        dots()
      }
    }
  }
}

/** The steps of one lesson along the way through it, with a clear bottom bar explaining what moves the player on. */
@Composable
private fun StepsOf(face: DockFace, lesson: Int, act: ConsoleActions) {
  val steps = face.path.filter { it.lesson == lesson }
  val ownHere = steps.firstOrNull { it.number == face.step }
  val firstOpen = steps.firstOrNull { !it.done }
  val banner = when {
    ownHere != null && ownHere.lacks.isNotEmpty() -> stringResource(R.string.home_lesson_to_move_on, ownHere.name, ownHere.lacks)
    steps.all { it.done } -> stringResource(R.string.home_lesson_done, lesson)
    firstOpen != null && firstOpen.lacks.isNotEmpty() -> stringResource(R.string.home_lesson_ahead, firstOpen.name, firstOpen.lacks)
    else -> ""
  }
  val bannerEdge = when {
    ownHere != null -> Hue.Mint
    steps.all { it.done } -> Hue.Gold
    else -> Hue.Edge
  }
  val placeWidth = if (steps.size >= PLACES) PLACE_WIDTH_TIGHT else PLACE_WIDTH
  val guideHighlight = lesson in face.unseenLessons
  Column(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
      LessonGuideTile(lesson, guideHighlight, { act.openLessonGuide(lesson) })
      Spacer(Modifier.width(GUIDE_TILE_GAP))
      Box(Modifier.weight(1f).fillMaxHeight()) {
        Canvas(Modifier.matchParentSize()) {
          val wide = placeWidth.toPx()
          val full = steps.size == PLACES
          val gap = (size.width - steps.size * wide) / (if (full) PLACES - 1 else steps.size + 1)
          val y = RING_TOP.toPx() + RING_OWN.toPx() / 2
          fun middle(i: Int) = (if (full) 0f else gap) + i * (wide + gap) + wide / 2
          fun rim(i: Int) = steps[i].let { if (it.number == face.step) RING_OWN else if (it.number == face.on) RING_LOOKED else RING }.toPx() / 2 + 8.dp.toPx()
          for (i in 0 until steps.size) {
            val number = steps[0].number + i
            if (number == LessonPath.STEPS) continue
            val from = middle(i) + rim(i)
            val to = if (i == steps.size - 1) size.width else middle(i + 1) - rim(i + 1)
            if (to <= from) continue
            if (face.path[number - 1].done) drawLine(Hue.Gold, Offset(from, y), Offset(to, y), 3.dp.toPx(), StrokeCap.Round)
            else drawLine(Hue.Edge, Offset(from + 2.dp.toPx(), y), Offset(to, y), 3.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(.1f, 9.dp.toPx())))
          }
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = if (steps.size == PLACES) Arrangement.SpaceBetween else Arrangement.SpaceEvenly) {
          for (step in steps) StepPlace(step, step.number == face.step, step.number == face.on && face.place != Place.OWN, placeWidth, act)
        }
      }
    }
    if (banner.isNotEmpty()) {
      Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(28.dp)
        .background(Hue.Raised, RoundedCornerShape(14.dp))
        .border(1.5.dp, bannerEdge, RoundedCornerShape(14.dp))
        .padding(horizontal = 12.dp)
        .testTag("lesson_goal_banner"),
        contentAlignment = Alignment.Center) {
        Words(banner, 14.5.sp, color = Color.White, weight = FontWeight.Medium, figures = true, least = 11.5.sp)
      }
    }
  }
}

/** Dedicated Guide tile at the start of every Lesson tab so tutorials are always one tap away. */
@Composable
private fun LessonGuideTile(lesson: Int, highlight: Boolean, onClick: () -> Unit) {
  Pressable(
    onClick,
    Modifier.width(GUIDE_TILE_WIDTH).fillMaxHeight().testTag("dock_lesson_guide"),
    shape = RoundedCornerShape(22.dp),
    fill = SolidColor(if (highlight) Hue.Chosen else Hue.Raised),
    edge = if (highlight) Hue.Gold else Hue.Sky,
  ) {
    Column(Modifier.fillMaxSize().padding(vertical = 6.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
      Box(
        Modifier.size(44.dp).background(if (highlight) Hue.Gold.copy(alpha = .18f) else Hue.Field, CircleShape)
          .border(2.dp, if (highlight) Hue.Gold else Hue.Sky, CircleShape),
        contentAlignment = Alignment.Center,
      ) {
        GuideBookMark(Modifier.size(24.dp), if (highlight) Hue.Gold else Hue.Sky)
      }
      Spacer(Modifier.height(4.dp))
      Words(stringResource(R.string.home_guide), 17.sp, color = Color.White, weight = FontWeight.SemiBold, line = 19.sp, least = 13.5.sp)
      Words(stringResource(R.string.home_guide_lesson, lesson), 13.sp, color = if (highlight) Hue.Gold else Hue.Sky, weight = FontWeight.Medium, line = 15.sp, least = 11.sp)
    }
  }
}

/** A row has room for this many steps, each this wide, with the least gap between two things to press. */
private const val PLACES = 4
private val GUIDE_TILE_WIDTH = 110.dp
private val GUIDE_TILE_GAP = 12.dp
private val PLACE_WIDTH = 142.dp
private val PLACE_WIDTH_TIGHT = 116.dp
private val RING_TOP = 1.dp
private val RING = 48.dp
/** Round the player's own step goes a ring in its colour, and round the one on the card, if that is another, a ring in the other colour. */
private val RING_LOOKED = 60.dp
private val RING_OWN = 68.dp

/** One step on the path. All of its place can be pressed. */
@Composable
private fun StepPlace(step: PathStep, own: Boolean, looked: Boolean, width: Dp, act: ConsoleActions) {
  Pressable({ act.pickStep(step.number) }, Modifier.width(width).fillMaxHeight().testTag("dock_step_${step.number}"), shape = RoundedCornerShape(22.dp),
    fill = SolidColor(Color.Transparent), edge = null) {
    Column(Modifier.fillMaxSize().padding(top = RING_TOP), horizontalAlignment = Alignment.CenterHorizontally) {
      Box(Modifier.size(RING_OWN), contentAlignment = Alignment.Center) {
        when {
          own -> NearRing(step.near, Modifier.size(56.dp), 5.dp) {
            Percent(step.near, 18.sp, 10.sp, 2.dp, stringResource(R.string.home_ring_done), 9.5.sp)
          }
          step.done -> Box(Modifier.size(RING).background(Hue.Gold, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Star, null, Modifier.size(30.dp), tint = Hue.Ink)
          }
          else -> NearRing(step.near, Modifier.size(RING), 4.5.dp, Hue.Lilac) { Words("${step.number}", 21.sp, color = Hue.Soft, weight = FontWeight.SemiBold, figures = true) }
        }
        if (own) Box(Modifier.size(RING_OWN).border(3.dp, Hue.Mint, CircleShape))
        else if (looked) Box(Modifier.size(RING_LOOKED).border(3.dp, Hue.Lilac, CircleShape))
      }
      Spacer(Modifier.height(2.dp))
      Words(step.name, 17.5.sp, Modifier.padding(horizontal = 4.dp), if (own || step.done) Color.White else Hue.Soft, FontWeight.SemiBold, line = 20.sp, least = 13.5.sp)
      Words(stringResource(if (own) R.string.home_here else if (step.done) R.string.home_place_done else R.string.home_place, step.number), 14.sp,
        color = if (own) Hue.Mint else if (looked) Hue.Lilac else if (step.done) Hue.Gold else Hue.Soft, weight = if (own) FontWeight.SemiBold else FontWeight.Medium, line = 17.sp)
    }
  }
}

/** The drills that are on no path, and how long a round is, which hand it is for, and whether a voice reads it out. */
@Composable
private fun Extras(face: DockFace, act: ConsoleActions) {
  val voice = stringResource(R.string.dock_voice, face.voiceLabel)
  Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    ExtraRow(stringResource(R.string.home_extra_drills)) {
      for (tile in face.extras) DoorButton(tile.button.text, { act.pickDrill(tile.button.name) }, Modifier.weight(1f).fillMaxHeight().testTag("dock_mode_${tile.button.name}"),
        tile.button.usable, tile.button.checked, 18.sp) { DrillMark(tile.mark, if (tile.button.checked) Hue.Gold else Hue.Sky, 26) }
      repeat(EXTRAS - face.extras.size) { Spacer(Modifier.weight(1f)) }
    }
    ExtraRow(stringResource(R.string.home_each_round)) {
      DoorButton(face.lengthLabel, act.cycleLength, Modifier.weight(1f).fillMaxHeight().testTag("dock_length"), size = 18.sp) { DrillMark(Mark.LENGTH, Hue.Sky, 24) }
      DoorButton(face.handsLabel, act.cycleHands, Modifier.weight(1f).fillMaxHeight().testTag("dock_hands"), face.handsUsable, size = 18.sp) {
        DrillMark(when (face.handsLabel) {
          stringResource(R.string.hand_left_title) -> Mark.LEFT
          stringResource(R.string.hand_right_title) -> Mark.RIGHT
          else -> Mark.BOTH
        }, Hue.Sky, 26)
      }
      DoorButton(face.voiceLabel, act.cycleVoice, Modifier.weight(1f).fillMaxHeight().testTag("dock_voice").semantics { contentDescription = voice }, size = 18.sp) {
        DrillMark(face.voiceMark, Hue.Sky, 26)
      }
    }
  }
}

/** As many drills as are on no path. */
private const val EXTRAS = 3

@Composable
private fun ColumnScope.ExtraRow(name: String, content: @Composable RowScope.() -> Unit) {
  Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    Words(name, 18.sp, Modifier.width(102.dp).padding(start = 6.dp), Hue.Soft)
    content()
  }
}

/** The strip under the card: what is always there. During a round it is all there is of the console. */
@Composable
internal fun ConsoleStrip(face: DockFace, act: ConsoleActions) {
  Box(Modifier.fillMaxSize().studioCard(CircleShape, edgeOf(face)).padding(horizontal = 7.dp, vertical = 7.dp)) {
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
      val drill = face.need.isNotEmpty()
      val count = when {
        drill -> face.need
        face.clock >= 0 -> "${face.clock} s"
        face.length > 0 -> "${face.done}/${face.length}"
        else -> "${face.done}"
      }
      Words(count, if (drill) 19.5.sp else 25.sp, weight = FontWeight.SemiBold, figures = true)
      if (drill || face.length > 0) {
        Spacer(Modifier.width(16.dp))
        val gone by animateFloatAsState(if (drill) face.nearer else (face.done / face.length.toFloat()).coerceIn(0f, 1f), tween(260), label = "gone")
        Canvas(Modifier.weight(1f).height(10.dp)) {
          val r = size.height / 2
          drawLine(Hue.Edge.copy(alpha = .4f), Offset(r, r), Offset(size.width - r, r), size.height * .7f, StrokeCap.Round)
          if (gone > 0f) drawLine(if (face.away) Hue.Lilac else Hue.Mint, Offset(r, r), Offset(r + (size.width - 2 * r) * gone, r), size.height, StrokeCap.Round)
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
  QuietButton(face.close.text, { act.tap(face.close.name) }, Modifier.width(106.dp).fillMaxHeight().testTag("dock_close"), face.close.usable) {
    Icon(Icons.Filled.Close, null, Modifier.size(23.dp), tint = Hue.Soft)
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
