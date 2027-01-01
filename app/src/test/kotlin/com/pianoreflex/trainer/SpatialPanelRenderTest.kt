package com.pianoreflex.trainer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.widget.LinearLayout
import androidx.compose.runtime.Composable
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers

/**
 * Renders every XR spatial panel (prompt card, console, a song's road and sign, song card and song result)
 * in its main states to PNG files under `app/build/reports/spatial-panels/` using Robolectric's
 * native Skia graphics mode so text, icons, gradients and borders are genuinely drawn.
 *
 * Each panel is written twice:
 * - `black/<name>.png` on pure black (raw panel pixels / dark background), and
 * - `midgrey/<name>.png` additively composited (`min(255, 128 + rgb)`) over mid-grey `#808080`
 *   to approximate optical see-through glasses over a lit room.
 *
 * `overview.png` collects every panel side by side for quick visual review in CI artifacts.
 * Nothing is written inside the tracked source tree.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpatialPanelRenderTest {
  private val scale = 2
  private val pad = 16
  private val midGrey = 128

  private data class Capture(val name: String, val raw: Bitmap)

  private fun outputDir(): File {
    val dir = if (File("src/main").isDirectory) File("build/reports/spatial-panels")
    else File("app/build/reports/spatial-panels")
    dir.mkdirs()
    return dir
  }

  private fun renderView(view: View, width: Int, height: Int): Bitmap {
    view.measure(
      MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
      MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
    )
    view.layout(0, 0, width, height)
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    view.draw(Canvas(bmp))
    return bmp
  }

  /** A panel [units] wide and [high] high, once it has come to rest. */
  private fun renderPanel(activity: MainActivity, units: Float, high: Float, content: @Composable () -> Unit): Bitmap {
    val w = (units * scale).toInt()
    val h = (high * scale).toInt()
    return asPanel(activity, units, w, h, content) { panel ->
      Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { panel.draw(Canvas(it)) }
    }
  }

  /** A panel of the console, [height] metres high. */
  private fun renderConsole(activity: MainActivity, height: Float, content: @Composable () -> Unit): Bitmap =
    renderPanel(activity, SpatialDock.UNITS, SpatialDock.UNITS * height / SpatialDock.WIDTH, content)

  /** Stacks panel bitmaps vertically, centered horizontally, with [gap] px between them. */
  private fun stackVertical(bitmaps: List<Bitmap>, gap: Int): Bitmap {
    val w = bitmaps.maxOf { it.width }
    val h = bitmaps.sumOf { it.height } + gap * (bitmaps.size - 1)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    var y = 0
    for (bmp in bitmaps) {
      canvas.drawBitmap(bmp, ((w - bmp.width) / 2f), y.toFloat(), null)
      y += bmp.height + gap
    }
    return out
  }

  /** Composites [src] onto pure black with a [pad] px border. */
  private fun onBlack(src: Bitmap): Bitmap {
    val out = Bitmap.createBitmap(src.width + 2 * pad, src.height + 2 * pad, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    c.drawColor(Color.BLACK)
    c.drawBitmap(src, pad.toFloat(), pad.toFloat(), null)
    return out
  }

  /**
   * Simulates additive see-through optical display over a lit mid-grey `#808080` room:
   * each pixel's RGB contribution (weighted by alpha) is added onto `midGrey` and clamped at 255.
   */
  private fun onAdditiveMidGrey(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    val pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)
    for (i in pixels.indices) {
      val px = pixels[i]
      val a = Color.alpha(px)
      if (a == 0) {
        pixels[i] = Color.rgb(midGrey, midGrey, midGrey)
      } else {
        val r = (midGrey + (Color.red(px) * a + 127) / 255).coerceAtMost(255)
        val g = (midGrey + (Color.green(px) * a + 127) / 255).coerceAtMost(255)
        val b = (midGrey + (Color.blue(px) * a + 127) / 255).coerceAtMost(255)
        pixels[i] = Color.rgb(r, g, b)
      }
    }
    val added = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    added.setPixels(pixels, 0, w, 0, 0, w, h)
    val out = Bitmap.createBitmap(w + 2 * pad, h + 2 * pad, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    c.drawColor(Color.rgb(midGrey, midGrey, midGrey))
    c.drawBitmap(added, pad.toFloat(), pad.toFloat(), null)
    return out
  }

  private fun savePng(bitmap: Bitmap, file: File) {
    file.parentFile?.mkdirs()
    FileOutputStream(file).use { out ->
      assertTrue("failed to encode ${file.name}", bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
    }
    assertTrue("${file.name} should be non-empty", file.length() > 1000L)
  }

  /** Counts pixels above a bright luminance threshold (verifies native graphics actually drew text & edges). */
  private fun brightPixels(bmp: Bitmap, threshold: Int = 200): Int {
    val pixels = IntArray(bmp.width * bmp.height)
    bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
    var count = 0
    for (px in pixels) {
      if (Color.alpha(px) < 128) continue
      val lum = (Color.red(px) * 299 + Color.green(px) * 587 + Color.blue(px) * 114) / 1000
      if (lum >= threshold) count++
    }
    return count
  }

  /** The console on step 4 of the path, with realistic runs coaching and pass-criteria chips. */
  private fun sampleFace(activity: MainActivity): DockFace {
    fun text(id: Int, vararg args: Any) = activity.getString(id, *args)
    val extras = listOf(R.string.mode_black to Mark.BLACK, R.string.mode_hold_short to Mark.HOLD, R.string.mode_mixed_short to Mark.MIXED)
    val runLine = text(R.string.path_short_hand, text(R.string.hand_left), text(R.string.path_short_even_slower_at, "1.7 s", 5, 4))
    val runChecks = listOf(
      StepCheck(text(R.string.path_check_starts, 14, 14), met = true),
      StepCheck(text(R.string.path_check_even_now, text(R.string.path_hand_short_right), 61, 80), met = false),
      StepCheck(text(R.string.path_check_even_now, text(R.string.path_hand_short_left), 50, 80), met = false, focus = true),
    )
    return DockFace(
      kicker = text(R.string.home_step, 1, 4, 10), title = text(R.string.mode_runs),
      line = runLine,
      step = 4, on = 4,
      path = (1..LessonPath.STEPS).map {
        PathStep(it, activity.stepLabel(it - 1), it < 4, if (it == 4) .69f else 0f,
          lacks = when (it) {
            4 -> runLine
            5 -> text(R.string.path_short_prompts, 12, 60)
            7 -> text(R.string.path_short_rhythm_notes, "3/4", 0, 24)
            8 -> text(R.string.path_short_prompts, 0, 60)
            else -> ""
          },
          checks = if (it == 4) runChecks else emptyList())
      },
      checks = runChecks,
      play = DockButton("Step", text(R.string.home_play)),
      songs = DockButton("Songs", text(R.string.song_open)), games = DockButton("Games", text(R.string.games_open)), guide = DockButton("Note guide", text(R.string.dock_remove_short)),
      close = DockButton("Close", text(R.string.dock_close)), mark = Mark.RUN,
      extras = extras.map { (name, mark) -> DrillTile(DockButton(text(name), text(name), checked = mark == Mark.BLACK), mark) },
      lengthLabel = text(R.string.dock_length_keys, 20), handsLabel = text(R.string.hands_both),
      voiceLabel = activity.resources.getStringArray(R.array.voice_options_short)[MainActivity.VOICE_LATE], voiceMark = Mark.VOICE_LATE, today = 34, goal = 50)
  }

  private fun buildOverview(captures: List<Capture>): Bitmap {
    val titleH = 34
    val rowGap = 24
    val colGap = 24
    val outer = 28
    val pairs = captures.map { cap -> Triple(cap.name, onBlack(cap.raw), onAdditiveMidGrey(cap.raw)) }
    val maxCellW = pairs.maxOf { it.second.width }
    val totalW = outer * 2 + maxCellW * 2 + colGap
    val totalH = outer * 2 + 44 + pairs.sumOf { titleH + it.second.height + rowGap }
    // Keep the contact sheet well under Skia's 2 GiB bitmap allocation ceiling as panel count grows.
    val maxBytes = 128_000_000.0
    val bytes = totalW.toDouble() * totalH.toDouble() * 4.0
    val fit = if (bytes > maxBytes) kotlin.math.sqrt(maxBytes / bytes).toFloat() else 1f
    val sheet = Bitmap.createBitmap((totalW * fit).toInt().coerceAtLeast(1), (totalH * fit).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val c = Canvas(sheet)
    c.scale(fit, fit)
    c.drawColor(Color.rgb(24, 28, 34))
    val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
      color = Color.WHITE
      textSize = 24f
    }
    c.drawText("Black background (raw)", outer.toFloat(), (outer + 26).toFloat(), paint)
    c.drawText("Additive over mid-grey #808080 (see-through optics)", (outer + maxCellW + colGap).toFloat(), (outer + 26).toFloat(), paint)

    var y = outer + 44
    paint.textSize = 20f
    paint.color = Color.rgb(180, 224, 238)
    for ((name, blackBmp, greyBmp) in pairs) {
      c.drawText(name, outer.toFloat(), (y + 22).toFloat(), paint)
      val top = y + titleH
      c.drawBitmap(blackBmp, outer.toFloat(), top.toFloat(), bmpPaint)
      c.drawBitmap(greyBmp, (outer + maxCellW + colGap).toFloat(), top.toFloat(), bmpPaint)
      y = top + blackBmp.height + rowGap
    }
    return sheet
  }

  @Test fun theStarsOnTheCardLightUpOneByOneEachAsItsFireworkOpens() {
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val looper = shadowOf(Looper.getMainLooper())
    val card = SongResult(activity) {}
    fun lit(): Int {
      val picture = renderView(card, SongResult.W.toInt(), SongResult.H.toInt())
      return (0..2).count { star -> picture.getPixel(36 + 44 * star, 34).let { Color.red(it) > 200 && Color.blue(it) < 160 } }
    }
    fun gold() = renderView(card, SongResult.W.toInt(), SongResult.H.toInt()).getPixel(220, 1).let { Color.red(it) > Color.blue(it) }
    for (earned in 1..3) {
      card.ask("fur-elise", "Für Elise", "100% in time", earned, listOf(SongOffer.AGAIN to "Again", SongOffer.SONGS to "Songs"), SongOffer.AGAIN)
      // The stars are lit by an animation, which begins with the first picture.
      looper.idleFor(Duration.ofMillis(16))
      assertEquals(0, lit())
      var passed = 0L
      for (star in 0 until earned) {
        looper.idleFor(Duration.ofMillis(Fireworks.opensAt(star) - 60 - passed))
        assertEquals("star $star of $earned, just before its firework opens", star, lit())
        looper.idleFor(Duration.ofMillis(410))
        passed = Fireworks.opensAt(star) + 350L
        assertEquals("star $star of $earned, once it has", star + 1, lit())
        assertEquals("the edge turns gold with the third star", star == 2, gold())
      }
    }
    controller.pause().stop().destroy()
  }

  @Test fun renderSpatialPanelsToPngArtifacts() = withReducedMotion {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val captures = mutableListOf<Capture>()

    val promptW = (KeyboardPromptView.W * scale).toInt()
    val promptH = (KeyboardPromptView.H * scale).toInt()

    // 1. Prompt card states (KeyboardPromptView)
    run {
      // Verify native graphics really rasterizes text by comparing an empty prompt vs a populated prompt.
      val blank = KeyboardPromptView(activity)
      val blankBright = brightPixels(renderView(blank, promptW, promptH))

      val fingerPrompt = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("E", "Right hand", "3 · Middle", KeyboardPrompt.RIGHT, 3, "Middle"))
        offerHint(true)
        progress(8, 20)
        result("0.62 s", quick = true)
        momentum(5, 8)
      }
      val fingerBmp = renderView(fingerPrompt, promptW, promptH)
      assertTrue(
        "native graphics must draw text and borders on KeyboardPromptView (bright=$blankBright -> ${brightPixels(fingerBmp)})",
        brightPixels(fingerBmp) > blankBright + 4000,
      )
      captures += Capture("prompt-finger-right", fingerBmp)

      // A new note on its way in: the coin springs up, and a ring of light crosses the card.
      for ((name, arrived, landed) in listOf(Triple("prompt-arriving-1", .12f, .8f), Triple("prompt-arriving-2", .4f, 1.12f))) {
        val arriving = KeyboardPromptView(activity).apply {
          display(KeyboardPrompt("E", "Right hand", "3 \u00B7 Middle", KeyboardPrompt.RIGHT, 3, "Middle"))
          ReflectionHelpers.setField(this, "arrived", arrived)
          ReflectionHelpers.setField(this, "landed", landed)
        }
        captures += Capture(name, renderView(arriving, promptW, promptH))
      }

      val runsPrompt = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("G", "Left hand · down", "5 · Pinky", KeyboardPrompt.LEFT, 5, "Pinky", step = 4, run = RunJudge.Way.WHOLE))
        sprint(42, 60)
        result("0.51 s", quick = true)
        momentum(8, 8)
      }
      captures += Capture("prompt-runs-left", renderView(runsPrompt, promptW, promptH))
      val runAsked = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("C", "Right hand · up", "1 · Thumb", KeyboardPrompt.RIGHT, 1, "Thumb", run = RunJudge.Way.WHOLE))
        offerHint(true)
        progress(6, 20)
        momentum(3, 8)
      }
      captures += Capture("prompt-runs-right", renderView(runAsked, promptW, promptH))
      runAsked.display(KeyboardPrompt("C", "Back to C", "1 · Thumb", KeyboardPrompt.RIGHT, 1, "Thumb", run = RunJudge.Way.WHOLE, back = true))
      runAsked.offerHint(false)
      captures += Capture("prompt-runs-back", renderView(runAsked, promptW, promptH))
      for ((name, side, ahead) in listOf(Triple("prompt-turn-right", KeyboardPrompt.RIGHT, -1f), Triple("prompt-turn-left", KeyboardPrompt.LEFT, 1.2f))) {
        val right = side == KeyboardPrompt.RIGHT
        val turnAsked = KeyboardPromptView(activity).apply {
          display(KeyboardPrompt("E", if (right) "Right hand \u00B7 turn" else "Left hand \u00B7 turn", "3 \u00B7 Middle", side, 3, "Middle", run = RunJudge.Way.TURN))
          progress(6, 20)
          momentum(3, 8)
          ReflectionHelpers.setField(this, "ahead", ahead)
        }
        captures += Capture(name, renderView(turnAsked, promptW, promptH))
      }
      ReflectionHelpers.setField(runAsked.apply { display(KeyboardPrompt("D", "Right hand \u00B7 up", "1 \u00B7 Thumb", KeyboardPrompt.RIGHT, 1, "Thumb", run = RunJudge.Way.WHOLE)) }, "ahead", 3f)
      captures += Capture("prompt-runs-pace", renderView(runAsked, promptW, promptH))
      val runUneven = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("E", "Left hand \u00B7 down", "1 \u00B7 Thumb", KeyboardPrompt.LEFT, 1, "Thumb", run = RunJudge.Way.WHOLE))
        progress(12, 30)
        result(activity.getString(R.string.card_run_even_badge, 50), quick = false)
        wrongHand(activity.getString(R.string.card_run_uneven_slower_at, 5, 4), again = false)
      }
      captures += Capture("prompt-runs-uneven", renderView(runUneven, promptW, promptH))
      val runSteady = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("G", "Left hand \u00B7 down", "1 \u00B7 Thumb", KeyboardPrompt.LEFT, 1, "Thumb", run = RunJudge.Way.WHOLE))
        progress(13, 30)
        result(activity.getString(R.string.card_run_even_badge, 84), quick = true)
        cheer(activity.getString(R.string.card_run_steady, 84))
      }
      captures += Capture("prompt-runs-steady", renderView(runSteady, promptW, promptH))

      val holdPrompt = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("G", "Right hand", "5 · Pinky", KeyboardPrompt.RIGHT, 5, "Pinky", holdNote = "E", holdFinger = 3, holding = true))
        offerHint(true)
        progress(6, 20)
        result("0.71 s", quick = true)
        momentum(4, 8)
      }
      captures += Capture("prompt-hold-right", renderView(holdPrompt, promptW, promptH))

      for ((name, midi, finger) in listOf(Triple("prompt-staff-middle-c", 60, 0), Triple("prompt-staff-high-a", 81, 0), Triple("prompt-staff-finger", 67, 3))) {
        val staffPrompt = KeyboardPromptView(activity).apply {
          display(KeyboardPrompt("", "Right hand", if (finger > 0) "3 · Middle" else "", KeyboardPrompt.RIGHT, finger, if (finger > 0) "Middle" else "", staff = midi))
          progress(3, 20)
          result("1.82 s", quick = false)
          momentum(2, 8)
        }
        captures += Capture(name, renderView(staffPrompt, promptW, promptH))
      }
      val staffAnchorCard = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("", "Right hand", "", KeyboardPrompt.RIGHT, staff = 67, staffLandmarks = true, staffAnchorLabels = true))
        offerHint(true)
        progress(4, 20)
        result(StaffCoach.answeredBadge(64, 1420), quick = true)
        wrongHand(StaffCoach.missCue(activity.resources, 62, 67, octaveMiss = false), again = false)
      }
      captures += Capture("prompt-staff-stage1-anchors", renderView(staffAnchorCard, promptW, promptH))
      val staffHintCard = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("", "Right hand", "", KeyboardPrompt.RIGHT, staff = 67, staffLandmarks = true, staffAnchorLabels = true))
        progress(4, 20)
        wrongHand(StaffCoach.hook(activity.resources, 67, bass = false), again = false)
      }
      captures += Capture("prompt-staff-hint", renderView(staffHintCard, promptW, promptH))
      val staffPairStage1Card = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("", "Right hand", "3rd \u00B7 skip 1", KeyboardPrompt.RIGHT, staff = 60, staffSecond = 64, staffLandmarks = true, staffAnchorLabels = true))
        offerHint(true)
        progress(4, 20)
        result(StaffCoach.pairAnsweredBadge(activity.resources, 60, 64, 1850), quick = true)
        wrongHand(StaffCoach.pairMissCue(activity.resources, intArrayOf(60, 62), StaffPair(60, 64, 1, 3), octaveMiss = false), again = false)
      }
      captures += Capture("prompt-staff-pair-stage1", renderView(staffPairStage1Card, promptW, promptH))
      for ((name, midi) in listOf("prompt-bass-low-c" to 36, "prompt-bass-d3" to 50, "prompt-bass-middle-c" to 60)) {
        val bassPrompt = KeyboardPromptView(activity).apply {
          display(KeyboardPrompt("", "Left hand", "", KeyboardPrompt.LEFT, staff = midi, staffBass = true))
          progress(3, 20)
          result("1.82 s", quick = false)
          momentum(2, 8)
        }
        captures += Capture(name, renderView(bassPrompt, promptW, promptH))
      }

      val blackKeyPrompt = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("F\u266F", "Right hand", "", KeyboardPrompt.RIGHT, 0, ""))
        offerHint(true)
        progress(14, 20)
        result("0.74 s", quick = true)
        momentum(6, 8)
      }
      captures += Capture("prompt-black-key", renderView(blackKeyPrompt, promptW, promptH))

      val cautionPrompt = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("C", "Left hand", "2 · Index", KeyboardPrompt.LEFT, 2, "Index"))
        offerHint(true)
        momentum(2, 8)
        wrongHand(activity.getString(R.string.guide_card_wrong_hand_again), again = true)
      }
      captures += Capture("prompt-caution", renderView(cautionPrompt, promptW, promptH))

      val cheerPrompt = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("F", "Right hand", "4 · Ring", KeyboardPrompt.RIGHT, 4, "Ring"))
        momentum(6, 8)
        cheer("New best on F")
      }
      captures += Capture("prompt-cheer", renderView(cheerPrompt, promptW, promptH))

      val readyNotice = KeyboardPromptView(activity).apply {
        display(KeyboardNotice(
          KeyboardNotice.Badge.PLAY,
          "0.78 s average",
          "95% right · Watch F\nTap to go again",
          KeyboardNotice.Tone.GOOD,
        ))
        offerStart(true)
      }
      captures += Capture("prompt-notice-ready", renderView(readyNotice, promptW, promptH))
      val runsRecapNotice = KeyboardPromptView(activity).apply {
        display(KeyboardNotice(
          KeyboardNotice.Badge.PLAY,
          activity.getString(R.string.card_recap_run_headline, 50),
          activity.getString(R.string.card_recap_right, 97) + " \u00B7 " + activity.getString(R.string.card_recap_run_pause, 5, 4) + "\n" +
            activity.getString(R.string.card_recap_again),
          KeyboardNotice.Tone.GOOD,
        ))
        offerStart(true)
      }
      captures += Capture("prompt-notice-runs-recap", renderView(runsRecapNotice, promptW, promptH))

      // The most there can be to say after a round, with the longest name of a step.
      val otherNotice = KeyboardPromptView(activity).apply {
        display(KeyboardNotice(
          KeyboardNotice.Badge.PLAY,
          activity.getString(R.string.guide_card_summary, "1.92 s"),
          activity.getString(R.string.card_recap_faster, "0.24 s") + " · " + activity.getString(R.string.card_recap_right, 90) + "\n" +
            activity.getString(R.string.card_recap_other, activity.stepLabel(8)),
          KeyboardNotice.Tone.GOOD,
        ))
        offerStart(true)
      }
      captures += Capture("prompt-notice-other", renderView(otherNotice, promptW, promptH))

      val alignNotice = KeyboardPromptView(activity).apply {
        display(KeyboardNotice(
          KeyboardNotice.Badge.THREE,
          activity.getString(R.string.guide_card_third),
          activity.getString(R.string.guide_card_third_detail),
          KeyboardNotice.Tone.CALM,
        ))
        offerSkip(true)
      }
      captures += Capture("prompt-notice-align", renderView(alignNotice, promptW, promptH))
    }

    // 2. The console: its card over its strip, as they stand in the room.
    run {
      val none = ConsoleActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {})
      val res = activity.resources
      val face = sampleFace(activity)
      fun capture(name: String, face: DockFace) {
        if (face.cardUp) assertEquals("$name has room for all of its words", emptyList<String>(), cutOff(activity, SpatialDock.CARD_HEIGHT) { HomeCard(face, none) })
        val strip = renderConsole(activity, SpatialDock.STRIP_HEIGHT) { ConsoleStrip(face, none) }
        val gap = (SpatialDock.GAP / SpatialDock.WIDTH * strip.width).toInt()
        val parts = if (face.cardUp) listOf(renderConsole(activity, SpatialDock.CARD_HEIGHT) { HomeCard(face, none) }, strip) else listOf(strip)
        captures += Capture(name, stackVertical(parts, gap))
      }
      fun after(round: RoundResult, next: String = "") = roundWords(res, round, next).let { (kicker, title, line) ->
        face.copy(kicker = kicker, title = title, line = line, won = round.reached > 0 || round.best, news = true, again = round.reached == 0,
          checks = if (round.reached > 0) emptyList() else face.checks,
          nextGoal = if (round.reached > 0) "" else face.line,
          play = face.play.copy(text = res.getString(if (round.reached > 0) R.string.home_next_step else R.string.home_again)))
      }
      // The player has played a little of the step after their own, and is on step 4 as before.
      val further = face.path.map { if (it.number == 5) it.copy(near = .2f) else it }
      val staffChecks = listOf(
        StepCheck(res.getString(R.string.path_check_prompts, 12, 60), met = false, focus = true),
        StepCheck(res.getString(R.string.path_check_acc_met, 95), met = true),
        StepCheck(res.getString(R.string.path_check_speed_now, "2.4 s", "2.2 s"), met = false),
        StepCheck(res.getString(R.string.path_check_slowest_met, "3.5 s"), met = true),
      )
      val ahead = face.copy(on = 5, place = Place.AHEAD, path = further, kicker = res.getString(R.string.home_ahead, 2), title = res.getString(R.string.mode_staff),
        line = res.getString(R.string.home_ahead_line, 5, res.getString(R.string.path_short_prompts, 12, 60)),
        checks = staffChecks, stageLabel = StaffCoach.stageBadge(res, false, StaffCoach.STAGE_ANCHOR), guideUnseen = true, unseenLessons = setOf(2), nextGoal = "")

      capture("console-path", face)
      capture("console-find-keys", face.copy(notice = res.getString(R.string.say_find_keys), guide = face.guide.copy(text = res.getString(R.string.dock_align_short))))
      capture("console-long-notice", face.copy(notice = res.getString(R.string.say_room), canDock = true))
      capture("console-ahead", ahead)
      capture("console-ahead-round-done", ahead.copy(kicker = res.getString(R.string.home_round_of, res.getString(R.string.home_round_done), res.getString(R.string.home_place, 5)), title = res.getString(R.string.home_nice), line = "1.92 s · 90% right",
        news = true, again = true, play = face.play.copy(text = res.getString(R.string.home_again))))
      capture("console-ahead-long", ahead.copy(on = 9, kicker = res.getString(R.string.home_ahead, 4), title = activity.stepLabel(8),
        line = res.getString(R.string.home_ahead_line, 9, res.getString(R.string.path_short_scale_runs, 0, 3)),
        checks = listOf(StepCheck(res.getString(R.string.path_check_scale_runs, 0, 3), met = false, focus = true)),
        stageLabel = "", step = 7, path = face.path.map { it.copy(done = it.number < 7) }))
      capture("console-done-before", face.copy(on = 2, place = Place.DONE, kicker = res.getString(R.string.home_before, 1), title = activity.stepLabel(1),
        line = res.getString(R.string.home_before_line, 2), checks = emptyList()))
      capture("console-extra", face.copy(on = 0, place = Place.EXTRA, kicker = res.getString(R.string.home_extra), title = res.getString(R.string.mode_black),
        line = res.getString(R.string.home_extra_line, "20 keys", res.getString(R.string.home_hands_both)), checks = emptyList(), mark = Mark.BLACK))
      capture("console-round-done", after(RoundResult(20, 95, 780, 50, 0, 0, false, -1)).copy(today = 54))
      capture("console-step-done", after(RoundResult(20, 95, 780, 84, 0, 4, false, -1), res.getString(R.string.mode_staff)).copy(step = 5, on = 5,
        path = face.path.map { it.copy(done = it.number < 5, near = if (it.number == 5) .1f else 0f) }))
      capture("console-lessons", face.copy(page = Page.LESSONS))
      capture("console-lessons-ahead", ahead.copy(page = Page.LESSONS, lesson = 2))
      capture("console-lessons-done", ahead.copy(page = Page.LESSONS, lesson = 1, step = 6, on = 6, place = Place.OWN,
        path = face.path.map { it.copy(done = it.number < 6 || it.number == 8, near = if (it.number == 6) .4f else 0f) }))
      capture("console-lessons-own", ahead.copy(page = Page.LESSONS, lesson = 2, step = 6, on = 2, place = Place.DONE,
        path = face.path.map { it.copy(done = it.number < 6 || it.number == 8, near = if (it.number == 6) .4f else 0f) }))
      capture("console-lessons-one", face.copy(page = Page.LESSONS, lesson = 3))
      capture("console-lessons-last", face.copy(page = Page.LESSONS, lesson = 4))
      capture("console-guide-treble-map", ahead.copy(page = Page.GUIDE, guideState = GuideState(step = 5, slide = 0, liveMidi = 64)))
      capture("console-guide-treble-mnemonics", ahead.copy(page = Page.GUIDE, guideState = GuideState(step = 5, slide = 1)))
      capture("console-guide-treble-check", ahead.copy(page = Page.GUIDE, guideState = GuideState(step = 5, slide = 2, liveMidi = 67, hitAnchors = setOf(60, 64))))
      capture("console-guide-treble-stages", ahead.copy(page = Page.GUIDE, guideState = GuideState(step = 5, slide = 3)))
      capture("console-guide-bass-map", face.copy(page = Page.GUIDE, guideState = GuideState(step = 8, slide = 0, liveMidi = 53)))
      capture("console-guide-runs", face.copy(page = Page.GUIDE, guideState = GuideState(step = 4, slide = 1)))
      capture("console-extras", face.copy(page = Page.LESSONS, lesson = 0))
      capture("console-round-alone", after(RoundResult(20, 95, 1430, -1, 0, 0, false, 17)))
      capture("console-playing", face.copy(running = true, done = 12, length = 20))
      capture("console-playing-ahead", ahead.copy(running = true, done = 12, length = 20))
      capture("console-playing-sprint", face.copy(running = true, done = 12, clock = 42))
      capture("console-playing-drill", ahead.copy(running = true, need = res.getString(R.string.path_strip_rhythm_notes, "3/4", 14, 24), nearer = .29f))
      capture("console-drill-done", after(RoundResult(24, 92, 0, res.getString(R.string.rhythm_told, 92) + " · " + res.getQuantityString(R.plurals.rhythm_phrases, 3, 3))))
      capture("console-window-open", face.copy(menuOpen = true, canDock = true))
    }

    // 3. The road a song's notes come down, and the sign beside it.
    run {
      fun road(name: String, title: String, way: SongWay, before: Long, tune: DrawnRoad.() -> Unit = {}) {
        val road = DrawnRoad(activity, SongChart.library.single { it.title == title }, way, perMetre = 1600f)
        road.tune()
        captures += Capture(name, road.draw(road.run.due[0] - before))
      }
      road("song-road-waiting", "Ode to Joy", SongWay.AHEAD, 1500) { view.waitingFor = activity.getString(R.string.song_ready) }
      road("song-road-fingers", "Für Elise", SongWay.AHEAD, 300) { view.fingers = chart.notes.indices.map { it % 5 + 1 } }
      road("song-road-two-hands", "Greensleeves (Two Hands)", SongWay.SWOOP, 100) { view.heat = 1f }

      fun sign(name: String, played: Int, row: Int, heard: Boolean = false, title: String = "Ode to Joy") {
        val sign = SongSign(activity) {}
        sign.tell(title, played, 30, row, heard)
        captures += Capture(name, renderView(sign, (SongSign.W * scale).toInt(), (SongSign.H * scale).toInt()))
      }
      sign("song-sign-start", 0, 0)
      sign("song-sign-row", 12, 7)
      sign("song-sign-hot", 23, 21, title = "Variations on a Theme from the Magic Flute")
      sign("song-sign-listening", 4, 4, heard = true)
    }

    // 4. Song card states (SongCard — chosen front card, idle side card & two-hand card)
    run {
      val cardW = (SongCard.W * scale).toInt()
      val cardH = (SongCard.H * scale).toInt()
      val chosenChart = SongChart.library.firstOrNull { it.title.contains("Elise") } ?: SongChart.library.first()
      val waltzChart = SongChart.library.firstOrNull { it.meter == SongMeter.WALTZ } ?: SongChart.library.last()
      val twoHandChart = SongChart.library.first { it.twoHands }

      for (id in listOf("night-ferry", "blue-line-boogie", "sakura-sakura-two-hands", "moonlight-sonata-adagio")) {
        val chart = SongChart.library.first { it.id == id }
        val card = SongCard(activity, chart).apply { chosen = true; stars = 2 }
        captures += Capture("song-card-$id", renderView(card, cardW, cardH))
      }
      val chosenCard = SongCard(activity, chosenChart).apply {
        chosen = true
        stars = 3
      }
      captures += Capture("song-card-chosen", renderView(chosenCard, cardW, cardH))

      val idleCard = SongCard(activity, waltzChart).apply {
        chosen = false
        stars = 1
      }
      captures += Capture("song-card-idle", renderView(idleCard, cardW, cardH))

      val twoHandCard = SongCard(activity, twoHandChart).apply {
        chosen = true
        stars = 2
      }
      val before = renderView(twoHandCard, cardW, cardH)
      captures += Capture("song-card-two-hands", before)

      // Wheel panels are recycled. Changing songs and back must restore the entire illustration.
      val longName = SongChart("render-test", "Variations on a Theme from the Magic Flute", "Wolfgang Amadeus Mozart", 96, "C D E F")
      twoHandCard.chart = longName
      twoHandCard.favorite = true
      val longCard = renderView(twoHandCard, cardW, cardH)
      assertTrue(twoHandCard.contentDescription.contains(longName.title))
      assertTrue(!before.sameAs(longCard))
      captures += Capture("song-card-favorite", longCard)
      twoHandCard.chart = twoHandChart
      twoHandCard.favorite = false
      assertTrue(before.sameAs(renderView(twoHandCard, cardW, cardH)))
    }

    run {
      val listener = java.lang.reflect.Proxy.newProxyInstance(
        SongDeck.Listener::class.java.classLoader, arrayOf(SongDeck.Listener::class.java),
      ) { _, method, _ -> error("Unexpected tap on ${method.name}") } as SongDeck.Listener
      val deck = SongDeck(activity, listener)
      val visualsWing = SongVisualsWing(activity, listener) { deck.openAdjust() }
      val playWing = SongPlayWing(activity, listener)
      fun console(name: String, face: SongFace) {
        deck.show(face)
        visualsWing.show(face)
        playWing.show(face)
        captures += Capture("song-deck$name", renderView(deck, (SongDeck.W * scale).toInt(), (SongDeck.H * scale).toInt()))
        captures += Capture("song-visuals-wing$name", renderView(visualsWing, (SongVisualsWing.W * scale).toInt(), (SongVisualsWing.H * scale).toInt()))
        captures += Capture("song-play-wing$name", renderView(playWing, (SongPlayWing.W * scale).toInt(), (SongPlayWing.H * scale).toInt()))
      }
      val face = SongFace("Für Elise", "Beethoven", listOf("Step by step" to "waits for each note", "Practice" to "87 BPM · best 44/48",
        "Full tempo" to "116 BPM"), listOf(3, 2, 0), "Whole song", true, SongHand.RIGHT, SongWay.AHEAD, 75, SongRepeat.LOOP, NoteHand.NONE,
        "Hit line 85 mm up the keys · moved 0 mm")
      console("", face)
      console("-new", face.copy(stars = listOf(0, 0, 0), part = null, favorite = false, way = SongWay.FAN, repeat = SongRepeat.ONCE, player = null, adjust = null))
      console("-part", face.copy(stars = listOf(-1, -1, -1), part = "Part 2 of 4, bars 5–8", way = SongWay.SWOOP, repeat = SongRepeat.RAMP))
      val index = SongBrowser(activity, SongCatalog(SongChart.library), SongHistory(activity.getSharedPreferences("songs", 0)), { if (it.title.length % 3 == 0) 3 else it.title.length % 3 }, true, {}) {}
      index.show(SongChart.library.indexOfFirst { it.title == "Ode to Joy" })
      captures += Capture("song-list", renderView(index, (SongBrowser.W * scale).toInt(), (SongBrowser.H * scale).toInt()))
      deck.openAdjust()
      captures += Capture("song-deck-adjust", renderView(deck, (SongDeck.W * scale).toInt(), (SongDeck.H * scale).toInt()))
      // The cards of the ring of kinds, in use, waiting and empty, and the flanking live option wings.
      for ((name, kindOf, chosen) in listOf(
        Triple("song-kind-chosen", SongCategory.TWO_HANDS to 26, true),
        Triple("song-kind-waiting", SongCategory.GROOVE_FOLK to 54, false),
        Triple("song-kind-empty", SongCategory.MY_MIDI to 0, false),
      )) {
        val kindCard = SongKindCard(activity)
        kindCard.show(kindOf.first, kindOf.second, chosen)
        captures += Capture(name, renderView(kindCard, (SongKindCard.W * scale).toInt(), (SongKindCard.H * scale).toInt()))
      }
    }

    // 5. Song result panel states, each with what is offered after it
    run {
      val resW = (440f * scale).toInt()
      val resH = (200f * scale).toInt()
      val again = SongOffer.AGAIN to activity.getString(R.string.song_again)
      val next = SongOffer.NEXT to activity.getString(R.string.song_next_song)
      val songs = SongOffer.SONGS to activity.getString(R.string.song_done)
      fun at(offer: SongOffer, id: Int, bpm: Int) = offer to activity.getString(id, bpm)
      fun result(name: String, card: SongResult) {
        captures += Capture(name, renderView(card, resW, resH))
        // Whatever the buttons say can be read over the keys, and where one can no longer be tapped the next can.
        val ink = Paint().apply { typeface = Look.bold(activity) }
        for (button in card.buttons) for ((i, line) in button.words.split('\n').withIndex()) {
          val size = ink.apply { textSize = 100f }.let { 100f * (button.right - button.left - 2 * SongResult.PAD) / it.measureText(line) }
          assertTrue("$name: $line has room for $size", size >= if (i == 0) 21f else 17f)
        }
        for ((one, next) in card.buttons.map { card.target(it.offer) }.zipWithNext()) assertEquals(one.right.toFloat(), next.left.toFloat(), 1f)
      }

      val cleanResult = SongResult(activity) {}
      cleanResult.ask("fur-elise", "Für Elise", "59/59 played · 57 in time · 32 in a row", 3, listOf(again, next, songs), SongOffer.NEXT)
      result("song-result-clean", cleanResult)
      cleanResult.ask("fur-elise", "Best yet", "58/59 played · 53 in time · 1 wrong · 33 in a row", 3,
        listOf(again, at(SongOffer.TEMPO, R.string.song_faster, 104), next, songs), SongOffer.TEMPO)
      result("song-result-faster", cleanResult)

      val partResult = SongResult(activity) {}
      partResult.ask("moonlight-sonata-adagio", "Moonlight Sonata", "38/48 played · 31 in time · 12 in a row", 1,
        listOf(again, at(SongOffer.PART, R.string.song_hard_part, 108), at(SongOffer.TEMPO, R.string.song_slower, 126), songs), SongOffer.PART)
      result("song-result-part", partResult)
      partResult.ask("moonlight-sonata-adagio", "Part 2 of 3", "16/16 played · 16 in time · 16 in a row", -1,
        listOf(again, at(SongOffer.TEMPO, R.string.song_faster, 126), at(SongOffer.NEXT, R.string.song_whole_at, 144), songs), SongOffer.TEMPO)
      result("song-result-in-part", partResult)

      val waiting = SongResult(activity) {}
      waiting.ask("ode-to-joy", "Ode to Joy", "30/30 played · 18 in time", 2,
        listOf(again, SongOffer.PART to activity.getString(R.string.song_hard_part_waits), next, songs), SongOffer.PART)
      result("song-result-step", waiting)

      partResult.ask("gymnopedie-no-1-two-hands", "Gymnopédie No. 1 (Two Hands) · mostly late", "121/138 played · 108 in time · 12 wrong · 34 in a row", 1,
        listOf(again, at(SongOffer.PART, R.string.song_hard_part, 108), next, songs), SongOffer.PART)
      result("song-result-long", partResult)
      partResult.ask("night-ferry", "Part 2 of 4", "48/48 played · 47 in time", -1,
        listOf(again, at(SongOffer.TEMPO, R.string.song_then_practice, 108), SongOffer.NEXT to activity.getString(R.string.song_next_part), songs), SongOffer.NEXT)
      result("song-result-phrase", partResult)
    }

    // 6. Device question panel states (ordinary and important)
    run {
      fun question(question: DeviceQuestion, remaining: Int) = renderPanel(activity, DeviceQuestionPanel.UNITS, DeviceQuestionPanel.PANEL_UNITS) {
        StudioTheme { DeviceQuestionCard(QuestionPanelFace(question, remaining)) {} }
      }

      captures += Capture("device-question-important", question(DeviceQuestion(86,
        "After a round, does the question panel appear to the right, readable, without covering the keys or the prompt?", important = true), 3))
      captures += Capture("device-question-normal", question(DeviceQuestion(42,
        "Do the two gold stars appear beside the check every ten right notes?", important = false), 1))

      fun pitch(state: PitchMonitorState) = renderPanel(activity, SpatialPitchPanel.UNITS, SpatialPitchPanel.PANEL_UNITS) {
        StudioTheme { PitchMonitorCard(state, {}, compact = false) }
      }
      captures += Capture("pitch-listening", pitch(PitchMonitorState(active = true, status = PitchStatus.LISTENING, verdict = PitchVerdict.SILENT)))
      captures += Capture("pitch-in-tune", pitch(PitchMonitorState(active = true, verdict = PitchVerdict.IN_TUNE, level = 0.75f,
        detectedHz = 164.8f, detectedMidi = 52, detectedCents = 4, targetMidi = 64, centsFromTarget = 4, octaveShift = -1)))
      captures += Capture("pitch-off", pitch(PitchMonitorState(active = true, verdict = PitchVerdict.OFF, level = 0.7f,
        detectedHz = 146.8f, detectedMidi = 50, detectedCents = 0, targetMidi = 64, centsFromTarget = -200, octaveShift = -1)))
    }

    // 7. The games: their card, and everything that is seen of them at the keys.
    run {
      fun face(chosen: Int, stars: String?, echo: String?, end: GameEnd? = null, jam: String? = null) = GamesFace(listOf(
        GameOffer(GameMark.STAR, activity.getString(R.string.game_stars), activity.getString(R.string.game_stars_how), stars),
        GameOffer(GameMark.CONSTELLATION, activity.getString(R.string.echo_name), activity.getString(R.string.echo_how), echo),
        GameOffer(GameMark.NOTES, activity.getString(R.string.jam_name), activity.getString(R.string.jam_how), jam)), chosen, end)
      fun card(name: String, face: GamesFace) {
        assertEquals("$name has room for all of it", emptyList<String>(), cutOff(activity, SpatialDock.CARD_HEIGHT) { GameCard(face, {}, {}) {} })
        captures += Capture(name, renderConsole(activity, SpatialDock.CARD_HEIGHT) { GameCard(face, {}, {}) {} })
      }
      card("game-card-first", face(0, null, null))
      card("game-card", face(1, "12,340", "7 of 43"))
      card("game-over", face(0, "12,340", null, GameEnd("Wave 6", "8,460", null,
        listOf(GameLine("58 stars \u00B7 21 in a row"), GameLine("Look out for F sharp", GameLine.Of.WATCH), GameLine("Best 12,340", GameLine.Of.BEST)), false)))
      card("game-over-best", face(0, "18,920", null, GameEnd("New best", "18,920", null,
        listOf(GameLine("104 stars \u00B7 37 in a row"), GameLine("Look out for B", GameLine.Of.WATCH), GameLine("Wave 9", GameLine.Of.BEST)), true)))
      card("echo-over", face(1, null, "9 of 43", GameEnd("New best", "3", "constellations",
        listOf(GameLine("Longest: 10 notes"), GameLine("2 new to your sky", GameLine.Of.BEST), GameLine("9 of 43 in your sky")), true)))
      card("jam-card", face(2, "999,990", "43 of 43", null, activity.getString(R.string.jam_paper_lanterns)))
      card("jam-card-silent", GamesFace(listOf(GameOffer(GameMark.NOTES, activity.getString(R.string.jam_name), activity.getString(R.string.jam_silent), null)), 0))
      card("jam-over", face(2, "12,340", "7 of 43", GameEnd(activity.getString(R.string.jam_night_train), "3:24", null, listOf(
        GameLine(activity.resources.getQuantityString(R.plurals.jam_notes, 212, 212)),
        GameLine(activity.resources.getQuantityString(R.plurals.jam_answers, 4, 4), GameLine.Of.BEST)), false), activity.getString(R.string.jam_night_train)))
      captures += Capture("game-stop", renderPanel(activity, SpatialGames.STOP_UNITS, SpatialGames.STOP_UNITS * SpatialGames.STOP_HEIGHT / SpatialGames.STOP_WIDTH) { GameStop {} })

      val star = StarView(activity)
      fun star(name: String, midi: Int, clef: Staff.Clef? = null, lean: Float = 8f, tell: StarView.() -> Unit = {}) {
        star.show(FallingStar(midi, midi, clef, 0f, 0f, 0, 1000, false), lean)
        star.tell()
        captures += Capture("game-star-$name", renderView(star, StarView.W.toInt() * 2, StarView.H.toInt() * 2))
      }
      star("letter", 67)
      star("sharp", 66, lean = -14f)
      star("low", 71) { low(true) }
      star("treble", 74, Staff.Clef.TREBLE)
      star("bass", 53, Staff.Clef.BASS)
      star("middle-c", 60, Staff.Clef.TREBLE) { low(true) }
      for (at in listOf(5, 20, 45)) star("caught-$at", 67) { end(at / 100f, 340) }
      star("lost", 67) { end(.15f, 0) }

      val ray = RayView(activity)
      for (at in listOf(12, 30)) {
        ray.ray(.55f, at / 100f, Look.GOLD)
        captures += Capture("game-ray-$at", renderView(ray, RayView.W.toInt(), RayView.H.toInt()))
      }
      ray.thread(.55f, .4f, Look.MINT)
      captures += Capture("game-thread", renderView(ray, RayView.W.toInt() * 3, RayView.H.toInt() * 3))

      // Seven keys in a row, 23 mm wide, as they are lit when they sound, are played, are wrong and are asked for.
      val keys = KeyLightsView(activity).apply {
        wide = .20f
        before = .010f
        face = { midi -> ((midi - 63) * .012f).let { x -> KeyFace(floatArrayOf(x - .0098f, 0f, x + .0098f, 0f, x + .0098f, .1f, x - .0098f, .1f), KeyFace.Place(x, .022f, .0196f)) } }
      }
      keys.strike(57, Look.SKY, 1000, 500)
      keys.strike(59, Look.LILAC, 700, 500)
      keys.strike(61, Look.GOLD, 1000, 60)
      keys.strike(63, Look.CORAL, 900, 500)
      keys.ask(67, Look.MINT, 1000)
      keys.frame(1220, true)
      captures += Capture("game-keys", renderView(keys, 880, 528))

      val lanterns = LanternsView(activity)
      lanterns.tell(3, 1000, 9f, false)
      lanterns.tell(2, 1400, .35f, true)
      captures += Capture("game-lanterns", renderView(lanterns, LanternsView.wide(LanternsView.APART).toInt() * 2, LanternsView.H.toInt() * 2))
      // The lanterns of a jam: one that is being lit, one whose chord is heard, and one that goes out.
      val chords = LinearLayout(activity)
      for ((lit, over) in listOf(.3f to false, 1f to false, .3f to true, .12f to true))
        chords.addView(JamLanternView(activity).apply { tell("F\u266Fm", 1, lit, 0f, over, 1000) }, LinearLayout.LayoutParams(JamLanternView.W.toInt() * 2, JamLanternView.H.toInt() * 2))
      val lit = renderView(chords, JamLanternView.W.toInt() * 8, JamLanternView.H.toInt() * 2)
      captures += Capture("jam-lanterns", lit)
      fun smoke(i: Int) = (0 until lit.width / 4).sumOf { x -> (14 until 38).count { y -> Color.alpha(lit.getPixel(i * lit.width / 4 + x, y)) > 24 } }
      assertEquals("no smoke before it goes out", listOf(0, 0), listOf(smoke(0), smoke(1)))
      assertTrue("and some then: ${smoke(2)}", smoke(2) > 40)
      val score = StarScoreView(activity)
      score.tell(7, 12_480, 19, 0f)
      captures += Capture("game-score", renderView(score, StarScoreView.W.toInt() * 4, StarScoreView.H.toInt() * 4))
      score.tell(1, 0, 0, 0f)
      captures += Capture("game-score-start", renderView(score, StarScoreView.W.toInt() * 4, StarScoreView.H.toInt() * 4))
      val words = StarWordsView(activity)
      words.tell("", activity.getString(R.string.game_wave_number, 4))
      captures += Capture("game-words", renderView(words, StarWordsView.W.toInt() * 2, StarWordsView.H.toInt() * 2))
      words.tell(activity.getString(R.string.game_that_was), "Symphony No. 9, New World (Largo)")
      captures += Capture("game-words-song", renderView(words, StarWordsView.W.toInt() * 2, StarWordsView.H.toInt() * 2))

      val tunes = EchoGame.tunes(SongChart.library)
      val melody = ConstellationView(activity)
      fun melody(name: String, now: Long, help: Int = -1, away: Float = 0f) {
        melody.tell(now, help, away, true)
        captures += Capture("echo-$name", renderView(melody, EchoShape.W.toInt() * 2, EchoShape.H.toInt() * 2))
      }
      val notes = StarGame.phrase(tunes.first { it.title == "Ode to Joy" }, 10).map { EchoNote(60 + it.semitone, it.eighth * 220L, it.length * 220L) }
      melody.melody(notes, 1000)
      for (i in 0..5) melody.sound(i, i < 4, 2000L + 440 * i)
      melody("heard", 4260)
      melody.turn(5000)
      for (i in 0..2) melody.right(i, 5400L + 300 * i)
      melody("playing", 6080)
      melody("helped", 11_300, help = 3)
      melody.wrong(3, 12_000)
      melody("wrong", 12_120)
      for (i in notes.indices) melody.sound(i, true, 13_000)
      melody.turn(14_000)
      for (i in notes.indices) melody.right(i, 14_100)
      melody.found("Ode to Joy", 14_100)
      for (i in 0..6) melody.sound(i, true, 15_000L + 220 * i)
      melody("found", 16_400)
      melody("going", 18_000, away = .6f)
      val turn = EchoTurnView(activity)
      for (what in EchoTurnView.Turn.values().drop(1)) {
        turn.tell(what, 3, 7, 0f)
        captures += Capture("echo-turn-${what.name.lowercase()}", renderView(turn, EchoTurnView.W.toInt() * 7, EchoTurnView.H.toInt() * 7))
      }

      // A phrase in rhythm: before it, in the bar that is counted, in the middle of it, and after it.
      for (metre in listOf(4, 3)) {
        val written = Rhythm.phrase(metre, java.util.Random(5))
        val sheet = PhraseView(activity)
        fun at(beats: Float) = 10_000L + (beats * Rhythm.beatMs(72)).toLong()
        fun phrase(name: String, beat: Float, now: Float) {
          sheet.tell(beat, 1f, at(now), true)
          captures += Capture("phrase-$metre-$name", renderView(sheet, (SheetView.W * 2.4f).toInt(), (SheetView.H * 2.4f).toInt()))
        }
        // Every note but one is played, two of them off the beat, and the first of two beats is let go early.
        val presses = ArrayList<Rhythm.Press>()
        val long = written.notes.indexOfFirst { it.beats == 2 }
        var next = 0
        fun play(until: Float) {
          while (next < written.notes.size && written.notes[next].beat <= until) {
            val i = next++
            if (i == 7) continue
            val note = written.notes[i]
            val off = when (i) { 2 -> -190; 5 -> 210; else -> 12 * (i % 4) }
            val press = Rhythm.Press(at(note.beat.toFloat()) + off, 60 + i, 80)
            presses += press
            sheet.played(i, press, off, press.on)
          }
          for (press in presses) if (press.off < press.on) {
            val note = written.notes[press.midi - 60]
            val off = press.on + at(if (press.midi - 60 == long) 1f else note.beats * .9f) - at(0f)
            if (off <= at(until)) press.off = off
          }
        }
        sheet.write(written, 72, at(-8f))
        phrase("ready", 0f, -7.9f)
        sheet.begin()
        phrase("count-in", -1.9f, -1.9f)
        play(6.45f)
        phrase("playing", 6.45f, 6.45f)
        val end = written.beats.toFloat()
        play(end)
        val result = Rhythm.judge(written, 72, at(0f), presses, at(end))
        sheet.over(result, activity.getString(R.string.rhythm_share, result.nearShare), activity.getString(R.string.rhythm_in_time), activity.getString(R.string.rhythm_hold_longer), at(end))
        phrase("told", end, end + 2f)
      }

      // A run of the scale: before it, in the middle of it, ended by a wrong key, and as it was played.
      run {
        val sheet = HillView(activity)
        var now = 50_000L
        fun hill(name: String, after: Long) {
          now += after
          sheet.tell(1f, now, true)
          captures += Capture("scale-$name", renderView(sheet, (SheetView.W * 2.4f).toInt(), (SheetView.H * 2.4f).toInt()))
        }
        fun run(right: Boolean, ms: (Int) -> Int = { 400 }, loud: (Int) -> Int = { 78 + it * 5 % 7 }, held: (Int) -> Int = { ms(it) + 20 }, finger: Int = -1): Scale.Run {
          var on = 0L
          val presses = List(Scale.NOTES) { i ->
            if (i > 0) on += ms(i)
            Scale.Press(on, Scale.keys(right)[i], loud(i)).apply {
              off = on + if (i + 1 < Scale.NOTES) held(i + 1) else 300
              if (i == finger) this.finger = 4
            }
          }
          return Scale.Run(right, presses, on + 300)
        }
        fun told(name: String, run: Scale.Run, stars: Int, words: String) {
          sheet.write(run.right, 0, 480, now)
          sheet.begin()
          for (i in 0 until Scale.NOTES) sheet.played(i, now - 6000 + run.presses[i].on)
          sheet.over(run, stars, activity.getString(R.string.rhythm_share, run.timingEvenness), activity.getString(R.string.scale_even), words, now)
          hill(name, 2000)
        }
        sheet.write(true, 1, 480, now)
        hill("ready", 4000)
        sheet.write(false, 0, 480, now)
        hill("pace", 1100 + 480 * 5 + 200)
        hill("ready-left", 9000)
        sheet.write(true, 1, 480, now)
        sheet.begin()
        for (i in 0..8) sheet.played(i, now + i * 400)
        hill("playing", 8 * 400 + 120)
        sheet.slipped(9, activity.getString(R.string.scale_came_next, "A"), activity.getString(R.string.scale_back_to, "C"), now)
        hill("slip", 400)
        told("clean", run(true), 2, activity.getString(R.string.scale_clean))
        told("slow", run(true, { if (it == 3) 720 else 400 + it % 3 * 30 }), 0, activity.getString(R.string.scale_slow_into, "F"))
        told("loud", run(false, loud = { if (it in Scale.crossings(false)) 108 else 78 }), 0, activity.getString(R.string.scale_loud_crossing))
        told("apart", run(false, held = { if (it % 5 == 0) 390 else 330 }), 0, activity.getString(R.string.scale_join))
        told("finger", run(true, finger = 3), 0, activity.getString(R.string.scale_takes, "F", 1))
      }

      val atlas = AtlasView(activity, tunes)
      atlas.tell(tunes.associate { it.id to EchoGame.opening(it, 8).size })
      captures += Capture("echo-atlas", renderView(atlas, AtlasView.W.toInt(), AtlasView.H.toInt()))
    }

    // Write every PNG over black and additive mid-grey, plus a combined contact sheet.
    val outDir = outputDir()
    for (cap in captures) {
      val bright = brightPixels(cap.raw)
      assertTrue("${cap.name} must have substantial bright drawn content (got $bright px)", bright > 2500)
      savePng(onBlack(cap.raw), File(outDir, "black/${cap.name}.png"))
      savePng(onAdditiveMidGrey(cap.raw), File(outDir, "midgrey/${cap.name}.png"))
    }
    savePng(buildOverview(captures), File(outDir, "overview.png"))

    controller.pause().stop().destroy()
  }
}
