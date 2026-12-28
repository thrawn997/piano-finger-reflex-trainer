package com.pianoreflex.trainer

import android.content.res.Resources
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Visual graphic paired with a guide slide on the XR console card. */
internal enum class GuideVisual {
  MARK,
  TREBLE_MAP,
  TREBLE_MNEMONICS,
  TREBLE_CHECK,
  TREBLE_PAIRS,
  BASS_MAP,
  BASS_MNEMONICS,
  BASS_CHECK
}

/** One anchor key the player can optionally press during an interactive staff check-in slide. */
internal data class GuideAnchor(val midi: Int, val label: String)

/** One instructional slide inside [Page.GUIDE]. */
internal data class GuideSlide(
  val title: String,
  val body: String,
  val tip: String = "",
  val visual: GuideVisual = GuideVisual.MARK,
  val mark: Mark = Mark.LETTER,
  val anchors: List<GuideAnchor> = emptyList()
) {
  val interactiveStaff: Boolean
    get() = visual != GuideVisual.MARK

  val bass: Boolean
    get() = visual == GuideVisual.BASS_MAP || visual == GuideVisual.BASS_MNEMONICS || visual == GuideVisual.BASS_CHECK

  /** Physical anchor MIDI keys to gently highlight on the player's piano while this slide is open. */
  fun pianoAnchors(): List<Int> = when (visual) {
    GuideVisual.TREBLE_MAP, GuideVisual.TREBLE_MNEMONICS -> listOf(Staff.MIDDLE_C, Staff.TREBLE_LANDMARK_MIDI)
    GuideVisual.TREBLE_CHECK -> listOf(Staff.MIDDLE_C, 64, Staff.TREBLE_LANDMARK_MIDI)
    GuideVisual.TREBLE_PAIRS -> listOf(60, 64)
    GuideVisual.BASS_MAP, GuideVisual.BASS_MNEMONICS -> listOf(Staff.BASS_LANDMARK_MIDI, Staff.MIDDLE_C)
    GuideVisual.BASS_CHECK -> listOf(48, Staff.BASS_LANDMARK_MIDI, Staff.MIDDLE_C)
    GuideVisual.MARK -> emptyList()
  }
}

/** State of the interactive tutorial currently open on [HomeCard]. */
internal data class GuideState(
  /** 1-based lesson step (1..10) this guide is teaching. */
  val step: Int = 1,
  /** 0-based index into [LessonGuide.slidesFor]. */
  val slide: Int = 0,
  /** Most recent MIDI note pressed on the player's piano while this guide is open, or -1. */
  val liveMidi: Int = -1,
  /** Anchor MIDI keys pressed so far during an interactive check-in slide. */
  val hitAnchors: Set<Int> = emptySet(),
  /** Whether the guide was opened from [Page.LESSONS] (so Back on slide 1 returns there). */
  val fromLessons: Boolean = false
)

/** Builds the step-by-step interactive lesson tutorials for all 10 path steps (Lessons 1–4). */
internal object LessonGuide {
  /** First step of [lesson] (1..4), preferring the player's current step if it belongs to that lesson. */
  fun defaultStepForLesson(lesson: Int, ownStep: Int, done: (Int) -> Boolean): Int {
    val steps = (1..LessonPath.STEPS).filter { LessonPath.LESSON[it - 1] == lesson }
    if (steps.isEmpty()) return ownStep.coerceIn(1, LessonPath.STEPS)
    if (ownStep in steps) return ownStep
    return steps.firstOrNull { !done(it) } ?: steps.first()
  }

  /** Ordered instructional slides for 1-based path [step] (1..10). */
  fun slidesFor(res: Resources, step: Int): List<GuideSlide> {
    fun s(id: Int) = res.getString(id)
    return when (step) {
      1 -> listOf(
        GuideSlide(s(R.string.tutorial_s1_1_title), s(R.string.tutorial_s1_1_body), s(R.string.tutorial_s1_1_tip), GuideVisual.MARK, Mark.LETTER),
        GuideSlide(s(R.string.tutorial_s1_2_title), s(R.string.tutorial_s1_2_body), s(R.string.tutorial_s1_2_tip), GuideVisual.MARK, Mark.LETTER),
      )
      2 -> listOf(
        GuideSlide(s(R.string.tutorial_s2_1_title), s(R.string.tutorial_s2_1_body), s(R.string.tutorial_s2_1_tip), GuideVisual.MARK, Mark.FINGER),
        GuideSlide(s(R.string.tutorial_s2_2_title), s(R.string.tutorial_s2_2_body), s(R.string.tutorial_s2_2_tip), GuideVisual.MARK, Mark.FINGER),
      )
      3 -> listOf(
        GuideSlide(s(R.string.tutorial_s3_1_title), s(R.string.tutorial_s3_1_body), s(R.string.tutorial_s3_1_tip), GuideVisual.MARK, Mark.BOTH),
        GuideSlide(s(R.string.tutorial_s3_2_title), s(R.string.tutorial_s3_2_body), s(R.string.tutorial_s3_2_tip), GuideVisual.MARK, Mark.BOTH),
      )
      4 -> listOf(
        GuideSlide(s(R.string.tutorial_s4_1_title), s(R.string.tutorial_s4_1_body), s(R.string.tutorial_s4_1_tip), GuideVisual.MARK, Mark.RUN),
        GuideSlide(s(R.string.tutorial_s4_2_title), s(R.string.tutorial_s4_2_body), s(R.string.tutorial_s4_2_tip), GuideVisual.MARK, Mark.RUN),
      )
      5 -> listOf(
        GuideSlide(s(R.string.tutorial_s5_1_title), s(R.string.tutorial_s5_1_body), visual = GuideVisual.TREBLE_MAP, mark = Mark.STAFF),
        GuideSlide(s(R.string.tutorial_s5_2_title), s(R.string.tutorial_s5_2_body), visual = GuideVisual.TREBLE_MNEMONICS, mark = Mark.STAFF),
        GuideSlide(
          s(R.string.tutorial_s5_3_title), s(R.string.tutorial_s5_3_body),
          visual = GuideVisual.TREBLE_CHECK, mark = Mark.STAFF,
          anchors = listOf(GuideAnchor(60, "C4 · Middle C"), GuideAnchor(64, "E4 · 1st line"), GuideAnchor(67, "G4 · Clef swirl")),
        ),
        GuideSlide(s(R.string.tutorial_s5_4_title), s(R.string.tutorial_s5_4_body), s(R.string.tutorial_s5_4_tip), GuideVisual.MARK, Mark.STAFF),
      )
      6 -> listOf(
        GuideSlide(s(R.string.tutorial_s6_1_title), s(R.string.tutorial_s6_1_body), visual = GuideVisual.TREBLE_PAIRS, mark = Mark.STAFF),
        GuideSlide(s(R.string.tutorial_s6_2_title), s(R.string.tutorial_s6_2_body), s(R.string.tutorial_s6_2_tip), GuideVisual.MARK, Mark.STAFF),
      )
      7 -> listOf(
        GuideSlide(s(R.string.tutorial_s7_1_title), s(R.string.tutorial_s7_1_body), s(R.string.tutorial_s7_1_tip), GuideVisual.MARK, Mark.LENGTH),
        GuideSlide(s(R.string.tutorial_s7_2_title), s(R.string.tutorial_s7_2_body), s(R.string.tutorial_s7_2_tip), GuideVisual.MARK, Mark.LENGTH),
      )
      8 -> listOf(
        GuideSlide(s(R.string.tutorial_s8_1_title), s(R.string.tutorial_s8_1_body), visual = GuideVisual.BASS_MAP, mark = Mark.STAFF),
        GuideSlide(s(R.string.tutorial_s8_2_title), s(R.string.tutorial_s8_2_body), visual = GuideVisual.BASS_MNEMONICS, mark = Mark.STAFF),
        GuideSlide(
          s(R.string.tutorial_s8_3_title), s(R.string.tutorial_s8_3_body),
          visual = GuideVisual.BASS_CHECK, mark = Mark.STAFF,
          anchors = listOf(GuideAnchor(60, "C4 · Middle C"), GuideAnchor(53, "F3 · 4th line"), GuideAnchor(48, "C3 · 2nd space")),
        ),
        GuideSlide(s(R.string.tutorial_s8_4_title), s(R.string.tutorial_s8_4_body), s(R.string.tutorial_s8_4_tip), GuideVisual.MARK, Mark.STAFF),
      )
      9 -> listOf(
        GuideSlide(s(R.string.tutorial_s9_1_title), s(R.string.tutorial_s9_1_body), s(R.string.tutorial_s9_1_tip), GuideVisual.MARK, Mark.RUN),
        GuideSlide(s(R.string.tutorial_s9_2_title), s(R.string.tutorial_s9_2_body), s(R.string.tutorial_s9_2_tip), GuideVisual.MARK, Mark.RUN),
      )
      else -> listOf(
        GuideSlide(s(R.string.tutorial_s10_1_title), s(R.string.tutorial_s10_1_body), s(R.string.tutorial_s10_1_tip), GuideVisual.MARK, Mark.RUN),
        GuideSlide(s(R.string.tutorial_s10_2_title), s(R.string.tutorial_s10_2_body), s(R.string.tutorial_s10_2_tip), GuideVisual.MARK, Mark.RUN),
      )
    }
  }
}

/**
 * Step-by-step interactive tutorial page rendered inside [HomeCard] (`680 × 240 dp`).
 * Designed for optical see-through glasses: solid high-contrast lines/chips, `>= 60 dp` targets
 * spaced `12 dp` apart, live MIDI piano-to-staff mirroring, and easy Back / Next / Replay controls.
 */
@Composable
internal fun GuidePage(face: DockFace, act: ConsoleActions) {
  val res = LocalResources.current
  val state = face.guideState
  val slides = remember(state.step) { LessonGuide.slidesFor(res, state.step) }
  val index = state.slide.coerceIn(0, slides.lastIndex)
  val slide = slides[index]
  val last = index == slides.lastIndex
  val lessonNumber = LessonPath.LESSON[(state.step - 1).coerceIn(0, LessonPath.STEPS - 1)]

  Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp)) {
    Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
      if (slide.interactiveStaff) {
        InteractiveStaffVisual(slide, state.liveMidi, Modifier.width(244.dp).fillMaxHeight())
        Spacer(Modifier.width(16.dp))
      } else {
        Box(
          Modifier.size(112.dp)
            .background(Hue.Raised, RoundedCornerShape(24.dp))
            .border(2.dp, Hue.Gold.copy(alpha = .85f), RoundedCornerShape(24.dp)),
          contentAlignment = Alignment.Center,
        ) {
          DrillMark(slide.mark, Hue.Gold, 62, Hue.Raised)
        }
        Spacer(Modifier.width(18.dp))
      }

      Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Words(
            stringResource(R.string.tutorial_kicker, lessonNumber, index + 1, slides.size).uppercase(),
            13.sp,
            color = Hue.Gold,
            weight = FontWeight.SemiBold,
            spacing = .07.em,
          )
          Spacer(Modifier.width(10.dp))
          SlideDots(slides.size, index)
        }
        Spacer(Modifier.height(2.dp))
        Words(slide.title, 22.sp, weight = FontWeight.SemiBold, line = 25.sp, least = 17.sp, modifier = Modifier.testTag("guide_title"))
        Spacer(Modifier.height(3.dp))
        Words(
          slide.body,
          if (slide.interactiveStaff) 14.5.sp else 15.5.sp,
          color = Color.White.copy(alpha = .94f),
          lines = 3,
          line = if (slide.interactiveStaff) 18.sp else 19.5.sp,
          least = 11.5.sp,
          modifier = Modifier.testTag("guide_body"),
        )
        Spacer(Modifier.height(6.dp))
        when {
          slide.anchors.isNotEmpty() -> AnchorRow(slide.anchors, state.hitAnchors)
          slide.interactiveStaff -> {
            val played = state.liveMidi >= 0
            val label = if (played) {
              stringResource(R.string.tutorial_live_played, StaffCoach.hook(res, state.liveMidi, slide.bass))
            } else {
              stringResource(R.string.tutorial_live_prompt)
            }
            GuideCalloutPill(label, accent = if (played) Hue.Mint else Hue.Sky, tag = "guide_live_pill")
          }
          slide.tip.isNotEmpty() -> GuideCalloutPill(slide.tip, accent = Hue.Gold, tag = "guide_tip_pill")
        }
      }
    }

    Spacer(Modifier.height(10.dp))

    Row(Modifier.fillMaxWidth().height(62.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      DoorButton(
        stringResource(if (index == 0) R.string.home_back else R.string.home_back),
        act.guidePrev,
        Modifier.width(126.dp).fillMaxHeight().testTag("guide_prev"),
        size = 18.sp,
        gap = 6.dp,
      ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(22.dp), tint = Color.White)
      }

      if (!last) {
        DoorButton(
          stringResource(R.string.home_lessons),
          { act.open(Page.LESSONS) },
          Modifier.width(138.dp).fillMaxHeight().testTag("guide_lessons"),
          size = 17.5.sp,
          gap = 6.dp,
        ) {
          GuideBookMark(Modifier.size(22.dp), Hue.Sky)
        }
        DoorButton(
          stringResource(R.string.home_play),
          act.guideStart,
          Modifier.width(142.dp).fillMaxHeight().testTag("guide_play"),
          size = 18.sp,
          gap = 6.dp,
        ) {
          Icon(Icons.Filled.PlayArrow, null, Modifier.size(24.dp), tint = Hue.Mint)
        }
        GoButton(
          stringResource(R.string.tutorial_next),
          act.guideNext,
          Modifier.weight(1f).fillMaxHeight().testTag("guide_next"),
          icon = Icons.AutoMirrored.Filled.ArrowForward,
          iconSize = 26.dp,
        )
      } else {
        DoorButton(
          stringResource(R.string.home_replay),
          act.guideReplay,
          Modifier.width(138.dp).fillMaxHeight().testTag("guide_replay"),
          size = 17.5.sp,
          gap = 6.dp,
        ) {
          Icon(Icons.Filled.Refresh, null, Modifier.size(22.dp), tint = Hue.Gold)
        }
        DoorButton(
          stringResource(R.string.home_home),
          { act.open(Page.HOME) },
          Modifier.width(132.dp).fillMaxHeight().testTag("guide_close"),
          size = 17.5.sp,
          gap = 0.dp,
        )
        GoButton(
          stringResource(R.string.home_start_practice),
          act.guideStart,
          Modifier.weight(1f).fillMaxHeight().testTag("guide_play"),
          icon = Icons.Filled.PlayArrow,
          iconSize = 26.dp,
        )
      }
    }
  }
}

@Composable
private fun SlideDots(total: Int, active: Int) {
  Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
    for (i in 0 until total) {
      val current = i == active
      val passed = i < active
      Box(
        Modifier.size(if (current) 9.dp else 7.dp)
          .background(if (current) Hue.Mint else if (passed) Hue.Gold else Hue.Edge.copy(alpha = .5f), CircleShape),
      )
    }
  }
}

@Composable
private fun GuideCalloutPill(text: String, accent: Color, tag: String) {
  val fill = if (accent == Hue.Mint) Color(0xFF0C2A25) else Color(0xFF152046)
  Box(
    Modifier.fillMaxWidth().height(26.dp)
      .background(fill, RoundedCornerShape(13.dp))
      .border(1.5.dp, accent, RoundedCornerShape(13.dp))
      .padding(horizontal = 10.dp)
      .testTag(tag),
    contentAlignment = Alignment.CenterStart,
  ) {
    Words(text, 13.sp, color = accent, weight = FontWeight.SemiBold, figures = true, least = 10.5.sp)
  }
}

@Composable
private fun AnchorRow(anchors: List<GuideAnchor>, hit: Set<Int>) {
  Row(Modifier.fillMaxWidth().testTag("guide_anchors"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    for (anchor in anchors) {
      val done = anchor.midi in hit
      Box(
        Modifier.weight(1f).height(26.dp)
          .background(if (done) Color(0xFF0C2A25) else Color(0xFF2B2110), RoundedCornerShape(13.dp))
          .border(1.5.dp, if (done) Hue.Mint else Hue.Gold, RoundedCornerShape(13.dp))
          .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
      ) {
        Words(if (done) "\u2713 ${anchor.label}" else anchor.label, 12.sp, color = if (done) Hue.Mint else Hue.Gold,
          weight = FontWeight.SemiBold, least = 9.5.sp)
      }
    }
  }
}

/**
 * Interactive Bill Hilton labelled staff diagram drawn in crisp additive-XR lines.
 * Displays the five staff lines, gold landmarks (Middle C + Treble G / Bass F), right-edge
 * line & space labels (E-G-B-D-F / F-A-C-E or G-B-D-F-A / A-C-E-G), and live-draws any white
 * key played on the player's piano in real time.
 */
@Composable
private fun InteractiveStaffVisual(slide: GuideSlide, liveMidi: Int, modifier: Modifier) {
  val context = LocalContext.current
  val bold = remember(context) { Look.bold(context) }
  val clef = if (slide.bass) Staff.Clef.BASS else Staff.Clef.TREBLE
  val notesToDraw = when {
    liveMidi >= 0 && Staff.isWhite(liveMidi) -> intArrayOf(liveMidi)
    slide.visual == GuideVisual.TREBLE_PAIRS -> intArrayOf(60, 64)
    slide.visual == GuideVisual.BASS_MAP -> intArrayOf(Staff.BASS_LANDMARK_MIDI, Staff.MIDDLE_C)
    slide.visual == GuideVisual.TREBLE_MAP -> intArrayOf(Staff.MIDDLE_C, Staff.TREBLE_LANDMARK_MIDI)
    slide.visual == GuideVisual.TREBLE_CHECK -> intArrayOf(60)
    slide.visual == GuideVisual.BASS_CHECK -> intArrayOf(53)
    else -> intArrayOf()
  }
  val noteColor = when {
    liveMidi >= 0 && Staff.isWhite(liveMidi) -> Look.MINT
    slide.bass -> Look.CORAL
    else -> Look.SKY
  }
  val lines = if (slide.bass) arrayOf("G", "B", "D", "F", "A") else arrayOf("E", "G", "B", "D", "F")
  val spaces = if (slide.bass) arrayOf("A", "C", "E", "G") else arrayOf("F", "A", "C", "E")

  Box(
    modifier
      .background(Hue.Raised, RoundedCornerShape(20.dp))
      .border(2.dp, if (liveMidi >= 0) Hue.Mint else Hue.Edge, RoundedCornerShape(20.dp))
      .padding(horizontal = 8.dp, vertical = 6.dp)
      .testTag("guide_staff_canvas"),
  ) {
    Canvas(Modifier.fillMaxSize()) {
      val gap = size.height / 9.2f
      val middleY = size.height * .52f
      val staffWidth = size.width * .76f
      val cx = staffWidth / 2f + 4.dp.toPx()
      val rightEdge = cx + staffWidth / 2f
      val bottom = middleY + 2f * gap

      drawIntoCanvas { canvas ->
        val nc = canvas.nativeCanvas
        Staff.draw(
          nc, clef, notesToDraw, cx, middleY, gap, staffWidth,
          Color.White.toArgb(), noteColor,
          landmarks = true, landmarkColor = Staff.LANDMARK_COLOR_XR,
          anchorLabels = false,
        )

        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          typeface = bold
          textAlign = Paint.Align.LEFT
        }
        val metricOffset = { sz: Float ->
          p.textSize = sz
          -(p.ascent() + p.descent()) / 2f
        }
        val labelSz = gap * .95f
        val dy = metricOffset(labelSz)

        // Right-edge Bill Hilton line letters (E-G-B-D-F or G-B-D-F-A) and space letters (F-A-C-E or A-C-E-G).
        val lineX = rightEdge + gap * .55f
        val spaceX = rightEdge + gap * 1.55f
        val anchorLine = Staff.landmarkLine(clef)
        for (i in 0..4) {
          p.color = if (i == anchorLine) Staff.LANDMARK_COLOR_XR else Look.SKY
          nc.drawText(lines[i], lineX, bottom - i * gap + dy, p)
        }
        for (i in 0..3) {
          p.color = if (slide.visual == GuideVisual.TREBLE_MNEMONICS || slide.visual == GuideVisual.BASS_MNEMONICS) Look.GOLD else Look.SOFT
          nc.drawText(spaces[i], spaceX, bottom - (i + .5f) * gap + dy, p)
        }

        // Middle C label beside its gold ledger line reference.
        val midCStep = Staff.middleCStep(clef)
        val midCY = bottom - midCStep * gap / 2f
        p.color = Staff.LANDMARK_COLOR_XR
        p.textSize = gap * .88f
        val midDy = -(p.ascent() + p.descent()) / 2f
        nc.drawText("C", lineX, midCY + midDy, p)

        // Stacked finger numbers (3 over 1) for the Staff pairs illustration.
        if (slide.visual == GuideVisual.TREBLE_PAIRS && liveMidi < 0) {
          val noteX = cx + staffWidth * .14f
          p.color = Color.White.toArgb()
          p.textAlign = Paint.Align.CENTER
          p.textSize = gap * 1.1f
          nc.drawText("3", noteX, bottom - 4f * gap - gap * .6f, p)
          nc.drawText("1", noteX, bottom - 4f * gap + gap * .55f, p)
        }
      }
    }
  }
}

/** Crisp open-book icon for the Guide buttons (drawn cleanly on additive XR lenses). */
@Composable
internal fun GuideBookMark(modifier: Modifier, tint: Color = Hue.Gold) {
  Canvas(modifier) {
    val w = size.width
    val h = size.height
    val stroke = w * .095f
    val mid = w / 2f
    val top = h * .22f
    val bot = h * .82f
    val dip = h * .08f
    // Left page
    drawLine(tint, Offset(w * .14f, top), Offset(mid, top + dip), stroke)
    drawLine(tint, Offset(w * .14f, bot), Offset(mid, bot + dip), stroke)
    drawLine(tint, Offset(w * .14f, top), Offset(w * .14f, bot), stroke)
    // Right page
    drawLine(tint, Offset(w * .86f, top), Offset(mid, top + dip), stroke)
    drawLine(tint, Offset(w * .86f, bot), Offset(mid, bot + dip), stroke)
    drawLine(tint, Offset(w * .86f, top), Offset(w * .86f, bot), stroke)
    // Spine
    drawLine(tint, Offset(mid, top + dip), Offset(mid, bot + dip), stroke)
  }
}
