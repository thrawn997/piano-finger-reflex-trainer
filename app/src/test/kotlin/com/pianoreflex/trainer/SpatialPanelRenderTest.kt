package com.pianoreflex.trainer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders every XR spatial panel (prompt card, mini dock, song cue, song card and song result)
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

  private fun dockPalette(): ColorScheme {
    val cls = Class.forName("com.pianoreflex.trainer.SpatialDockKt")
    val field = cls.getDeclaredField("DockPalette").apply { isAccessible = true }
    return field.get(null) as ColorScheme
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

  private fun renderCompose(
    activity: MainActivity,
    palette: ColorScheme,
    units: Float,
    width: Int,
    height: Int,
    content: @Composable () -> Unit,
  ): Bitmap {
    val host = FrameLayout(activity).apply {
      setBackgroundColor(Color.TRANSPARENT)
      setViewTreeLifecycleOwner(activity)
      setViewTreeViewModelStoreOwner(activity)
      setViewTreeSavedStateRegistryOwner(activity)
    }
    val compose = ComposeView(activity).apply {
      setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
      setViewTreeLifecycleOwner(activity)
      setViewTreeViewModelStoreOwner(activity)
      setViewTreeSavedStateRegistryOwner(activity)
      setContent {
        BoxWithConstraints(Modifier.fillMaxSize()) {
          val density = (constraints.maxWidth.toFloat() / units).takeIf { it > 0f } ?: LocalDensity.current.density
          CompositionLocalProvider(LocalDensity provides Density(density, 1f)) {
            MaterialTheme(colorScheme = palette, content = content)
          }
        }
      }
    }
    host.addView(compose, FrameLayout.LayoutParams(width, height))
    val decor = activity.window.decorView as ViewGroup
    decor.addView(host, ViewGroup.LayoutParams(width, height))
    try {
      host.measure(
        MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
      )
      host.layout(0, 0, width, height)
      shadowOf(Looper.getMainLooper()).idle()
      // Re-measure/layout after initial Compose frame settles.
      host.measure(
        MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
      )
      host.layout(0, 0, width, height)
      shadowOf(Looper.getMainLooper()).idle()
      val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
      compose.draw(Canvas(bmp))
      return bmp
    } finally {
      compose.disposeComposition()
      decor.removeView(host)
    }
  }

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

  private fun sampleDockFace(
    status: String,
    activeMode: String = "Letters",
    running: Boolean = false,
    modeOpen: Boolean = false,
    menuOpen: Boolean = false,
    canDock: Boolean = false,
    today: String = "",
    todayFraction: Float = 0f,
    goalMet: Boolean = false,
    path: String = "",
    journey: String = "",
    journeyStep: Int = 0,
    journeyNear: Float = 0f,
  ): DockFace {
    val modes = listOf("Letters", "Finger + key", "Both hands", "Runs", "Black keys", "Hold").map { label ->
      DockButton(
        name = label,
        text = label,
        look = DockControl.Look.MODE,
        shown = true,
        usable = !running,
        checked = label == activeMode,
        stopping = false,
      )
    }
    return DockFace(
      status = status,
      activeMode = activeMode,
      modes = modes,
      start = DockButton("Start", if (running) "Stop" else "Start", DockControl.Look.GO, shown = true, usable = true, checked = false, stopping = running),
      songs = DockButton("Songs", "Songs", DockControl.Look.BRIGHT, shown = !running, usable = !running, checked = false, stopping = false),
      guide = DockButton("Guide", if (running) "Remove guide" else "Align", DockControl.Look.QUIET, shown = true, usable = !running, checked = false, stopping = false),
      leave = DockButton("Leave", "Exit", DockControl.Look.QUIET, shown = true, usable = true, checked = false, stopping = false),
      today = today,
      todayFraction = todayFraction,
      goalMet = goalMet,
      menuOpen = menuOpen,
      modeOpen = modeOpen,
      canDock = canDock,
      lengthLabel = "20 keys",
      lengthUsable = !running,
      handsLabel = "Both hands",
      handsUsable = !running,
      path = DockButton("Path", path, DockControl.Look.BRIGHT, shown = path.isNotEmpty() && !running, usable = !running, checked = false, stopping = false),
      journey = journey,
      journeyStep = journeyStep,
      journeyNear = journeyNear,
    )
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
    val sheet = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
    val c = Canvas(sheet)
    c.drawColor(Color.rgb(24, 28, 34))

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
      c.drawBitmap(blackBmp, outer.toFloat(), top.toFloat(), null)
      c.drawBitmap(greyBmp, (outer + maxCellW + colGap).toFloat(), top.toFloat(), null)
      y = top + blackBmp.height + rowGap
    }
    return sheet
  }

  @Test fun renderSpatialPanelsToPngArtifacts() = withReducedMotion {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val palette = dockPalette()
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

      val runsPrompt = KeyboardPromptView(activity).apply {
        display(KeyboardPrompt("G", "Left hand", "1 · Thumb", KeyboardPrompt.LEFT, 1, "Thumb", step = 4, steps = 9))
        sprint(42, 60)
        result("0.51 s", quick = true)
        momentum(8, 8)
      }
      captures += Capture("prompt-runs-left", renderView(runsPrompt, promptW, promptH))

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

    // 2. Mini dock states (SpatialDock Compose Material 3 panels)
    run {
      val mainW = (SpatialDock.UNITS * scale).toInt()
      val mainH = (SpatialDock.PANEL_UNITS * scale).toInt()
      val underW = (SpatialDock.UNDER_UNITS * scale).toInt()
      val underH = (SpatialDock.UNDER_PANEL_UNITS * scale).toInt()
      val wingH = (SpatialDock.WING_PANEL_UNITS * scale).toInt()
      val gapPx = 16

      fun captureDock(name: String, face: DockFace) {
        val parts = mutableListOf<Bitmap>()
        if (face.modeOpen) {
          parts += renderCompose(activity, palette, SpatialDock.UNITS, mainW, wingH) {
            ModeWingBar(face) {}
          }
        }
        parts += renderCompose(activity, palette, SpatialDock.UNITS, mainW, mainH) {
          DockPanel(face, {}, {}, {})
        }
        parts += renderCompose(activity, palette, SpatialDock.UNDER_UNITS, underW, underH) {
          UnderPillBar(face, {}, {}, {})
        }
        captures += Capture(name, stackVertical(parts, gapPx))
      }

      captureDock(
        "dock-idle",
        sampleDockFace(
          status = activity.getString(R.string.guide_ready),
          activeMode = "Letters",
          canDock = true,
        ),
      )
      captureDock(
        "dock-path",
        sampleDockFace(
          status = activity.getString(R.string.guide_ready),
          activeMode = "Finger + key",
          canDock = true,
          path = "Lesson 1\nLetters",
          journey = "Speed 2.88 s → 2.50 s",
          journeyStep = 3,
          journeyNear = 2.5f / 2.88f,
        ),
      )
      // The longest words the row is asked to hold.
      captureDock(
        "dock-path-runs",
        sampleDockFace(
          status = activity.getString(R.string.guide_ready),
          activeMode = "Runs",
          canDock = true,
          path = "Lesson 1\nRuns",
          journey = activity.getString(R.string.path_lack_hand,
            activity.getString(R.string.path_short_even_at, 1, 2, 67, 80), activity.getString(R.string.hand_right_word)),
          journeyStep = 4,
          journeyNear = 67f / 80f,
        ),
      )
      captureDock(
        "dock-running",
        sampleDockFace(
          status = activity.getString(R.string.guide_active),
          activeMode = "Finger + key",
          running = true,
          today = "34 / 50 today",
          todayFraction = 34f / 50f,
        ),
      )
      captureDock(
        "dock-modes-open",
        sampleDockFace(
          status = "Choose a drill or tap Start.",
          activeMode = "Both hands",
          modeOpen = true,
          menuOpen = true,
        ),
      )
    }

    // 3. Song cue states (SongReadout — compact during play + expanded with key map)
    run {
      val solo = SongChart("single", "Sample", "Piano", 96, "F#2 C2 D2 E2")
      val duet = SongChart("duet", "Sample", "Piano", 96, "C2 D2 E2 F2", "E2 F2 G2 A2")
      val compactCue = SongReadout(activity) {}
      compactCue.show("In time · 12 streak", "Next F♯4 · right 3", solo, listOf(0), KeyboardPromptView.MINT, 0.45f)
      captures += Capture("song-cue-play", renderView(compactCue, 382 * scale, 104 * scale))

      val cue = SongReadout(activity) {}.apply { keyMap(true) }
      fun map() = renderView(cue, 520 * scale, 104 * scale)
      cue.show("A little early", "Next F♯4 · right 3", solo, listOf(0), KeyboardPromptView.AMBER, 0.72f)
      captures += Capture("song-cue-keymap", map())
      cue.show("On time · 8/46", "Play L C3 (5) + R E4 (3)", duet, listOf(0, 1), KeyboardPromptView.MINT, 0.35f)
      captures += Capture("song-cue-two-hands-keymap", map())

      val chord = SongChart("chord", "Sample", "Piano", 96, "(C E G)2 D2 E2 F2", "(E G)2 F2 G2 A2")
      val prompt = "Play L C3+E3+G3 + R E4+G4"
      cue.show("On time · 8/46", prompt, chord, (0..4).toList(), KeyboardPromptView.MINT, 0.35f)
      assertEquals("On time · 8/46. $prompt", cue.contentDescription)
      // Sample just below the black keys and above the target dots.
      fun Bitmap.key(white: Int) = getPixel(((17f + (white + .5f) * 122f / 14) * scale).toInt(), 65 * scale)
      val full = map()
      captures += Capture("song-cue-chord", full)
      for (white in listOf(0, 2, 4)) assertEquals(SongReadout.LEFT_AMBER, full.key(white))
      for (white in listOf(9, 11)) assertEquals(SongReadout.RIGHT_CYAN, full.key(white))
      val remaining = chord.notes.indexOfFirst { it.semitone == 19 }
      cue.show("On time · 8/46", "Play R G4", chord, listOf(remaining), KeyboardPromptView.MINT, 0.35f)
      val partial = map()
      for (white in listOf(0, 2, 4, 9)) assertEquals(full.key(1), partial.key(white))
      assertEquals(SongReadout.RIGHT_CYAN, partial.key(11))

      val wide = SongChart("wide", "Sample", "Piano", 96, "D+2 C+2 B2 A2", twoOctaves = true)
      cue.show("In time · 12 streak", "Next D5 · right 2", wide, listOf(0), KeyboardPromptView.MINT, 0.45f)
      val melody = map()
      assertEquals(SongReadout.GOLD, melody.key(8))
      assertEquals(full.key(1), melody.key(1))
      captures += Capture("song-cue-wide", melody)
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
      deck.onShow = { fingerLine, pathLine, speedLine, showMap, adjustable, repeat, playerLine ->
        visualsWing.show(fingerLine, pathLine, showMap, adjustable)
        playWing.show(speedLine, repeat, playerLine)
      }
      deck.show("Für Elise", "Beethoven", listOf("Step by step" to "waits for each note",
        "Practice" to "87 BPM · best 44/48", "Full tempo" to "116 BPM"), listOf(3, 2, 0),
        "Whole song", "Fingers: right hand", "Swoop from sides", "Practice speed: 75%", true,
        "Hit line 85 mm up the keys", SongRepeat.LOOP, "Both hands", favorited = true)
      captures += Capture("song-deck", renderView(deck, (SongDeck.W * scale).toInt(), (SongDeck.H * scale).toInt()))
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
      captures += Capture("song-visuals-wing", renderView(visualsWing, (SongVisualsWing.W * scale).toInt(), (SongVisualsWing.H * scale).toInt()))
      captures += Capture("song-play-wing", renderView(playWing, (SongPlayWing.W * scale).toInt(), (SongPlayWing.H * scale).toInt()))
    }

    // 5. Song result panel states (SongResult — clean 3-star & optional Part action visible)
    run {
      val resW = (440f * scale).toInt()
      val resH = (200f * scale).toInt()

      val cleanResult = SongResult(activity, {}, {}, {})
      cleanResult.ask(
        "fur-elise",
        "Für Elise · Full tempo",
        "100% in time · Best streak 32",
        3,
        activity.getString(R.string.song_next_song),
        null,
      )
      captures += Capture("song-result-clean", renderView(cleanResult, resW, resH))

      val partResult = SongResult(activity, {}, {}, {})
      partResult.ask(
        "moonlight-sonata-adagio",
        "Moonlight Sonata · Practice",
        "84% right · Part 2 had 4 slips",
        2,
        activity.getString(R.string.song_next_song),
        activity.getString(R.string.song_practice_part, 2, 108),
      )
      captures += Capture("song-result-part", renderView(partResult, resW, resH))

      val waiting = SongResult(activity, {}, {}, {})
      waiting.ask(
        "ode-to-joy",
        "Ode to Joy",
        "30/30 played · 18 in time",
        2,
        activity.getString(R.string.song_next_song),
        activity.getString(R.string.song_step_part, 1),
      )
      captures += Capture("song-result-step", renderView(waiting, resW, resH))

      partResult.ask(
        "gymnopedie-no-1-two-hands",
        "Gymnopédie No. 1 (Two Hands) · mostly late",
        "121/138 played · 108 in time · 12 wrong · 34 in a row",
        1,
        activity.getString(R.string.song_next_song),
        activity.getString(R.string.song_practice_part, 2, 108),
      )
      captures += Capture("song-result-long", renderView(partResult, resW, resH))
      partResult.ask("night-ferry", "Part 2 of 4", "48/48 played · 47 in time", -1, "Next part")
      captures += Capture("song-result-phrase", renderView(partResult, resW, resH))
    }

    // 6. Device question panel states (ordinary and important)
    run {
      val qPaletteField = Class.forName("com.pianoreflex.trainer.DeviceQuestionPanelKt")
        .getDeclaredField("QuestionPalette").apply { isAccessible = true }
      val qPalette = qPaletteField.get(null) as ColorScheme
      val qW = (DeviceQuestionPanel.UNITS * scale).toInt()
      val qH = (DeviceQuestionPanel.PANEL_UNITS * scale).toInt()

      captures += Capture(
        "device-question-important",
        renderCompose(activity, qPalette, DeviceQuestionPanel.UNITS, qW, qH) {
          DeviceQuestionCard(
            QuestionPanelFace(
              DeviceQuestion(86, "After a round, does the question panel appear to the right, readable, without covering the keys or the prompt?", important = true),
              remaining = 3,
            ),
          ) {}
        },
      )
      captures += Capture(
        "device-question-normal",
        renderCompose(activity, qPalette, DeviceQuestionPanel.UNITS, qW, qH) {
          DeviceQuestionCard(
            QuestionPanelFace(
              DeviceQuestion(42, "Do the two gold stars appear beside the check every ten right notes?", important = false),
              remaining = 1,
            ),
          ) {}
        },
      )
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
