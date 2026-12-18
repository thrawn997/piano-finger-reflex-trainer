package com.pianoreflex.trainer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View.MeasureSpec
import java.io.File
import java.io.FileOutputStream
import java.util.Random
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The written rhythm is really drawn, and what is lit or marked changes the picture. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RhythmViewTest {
  private fun render(view: RhythmView, name: String): Bitmap {
    val w = 720
    val h = 280
    view.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    view.layout(0, 0, w, h)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(Ui.attr(view.context, com.google.android.material.R.attr.colorSurfaceContainer))
    view.draw(c)
    val dir = File(if (File("src/main").isDirectory) "build/reports/rhythm" else "app/build/reports/rhythm")
    dir.mkdirs()
    FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return bmp
  }

  private fun differing(a: Bitmap, b: Bitmap): Int {
    var n = 0
    for (y in 0 until a.height step 2) for (x in 0 until a.width step 2) if (a.getPixel(x, y) != b.getPixel(x, y)) n++
    return n
  }

  @Test
  fun thePhraseIsDrawnAndTheBeatAndMarksShow() {
    roomQuestionAnswered()
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    shadowOf(Looper.getMainLooper()).idle()
    val view = RhythmView(activity)
    val blank = render(view, "blank")
    view.show(Rhythm.phrase(4, Random(3)))
    val plain = render(view, "four-four")
    assertTrue("the phrase is drawn", differing(blank, plain) > 1500)

    view.beat(5, "")
    val lit = render(view, "four-four-beat")
    assertTrue("the beat being clicked is lit", differing(plain, lit) > 20)
    view.mark(0, RhythmView.IN_TIME)
    view.mark(2, RhythmView.OFF_TIME)
    val marked = render(view, "four-four-marked")
    assertTrue("a played note changes colour", differing(lit, marked) > 20)
    var amber = 0
    for (y in 0 until marked.height) for (x in 0 until marked.width) {
      val p = marked.getPixel(x, y)
      if (Color.red(p) > 230 && Color.green(p) in 150..200 && Color.blue(p) < 120) amber++
    }
    assertTrue("an off-time note is amber", amber > 20)

    val three = RhythmView(activity)
    three.show(Rhythm.phrase(3, Random(5)))
    three.beat(-2, "Count in: 2")
    assertTrue("the count-in is written over the phrase", differing(render(three, "three-four-count-in"), blank) > 1500)
  }

  /** Converts every non-background pixel to pure black-and-white mask so tests prove geometric (hue-free) distinction. */
  private fun grayscaleSilhouetteDiff(a: Bitmap, b: Bitmap, bgColor: Int): Int {
    var diff = 0
    for (y in 0 until a.height) {
      for (x in 0 until a.width) {
        val ia = a.getPixel(x, y) != bgColor
        val ib = b.getPixel(x, y) != bgColor
        if (ia != ib) diff++
      }
    }
    return diff
  }

  @Test
  fun nonColorMarkersAreGeometricallyDistinctInGrayscaleAcrossAllStates() {
    roomQuestionAnswered()
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    shadowOf(Looper.getMainLooper()).idle()
    val bg = Ui.attr(activity, com.google.android.material.R.attr.colorSurfaceContainer)
    val phrase = Rhythm.phrase(4, Random(3))

    fun drawState(state: Int, timing: Int = RhythmView.TIMING_NONE, name: String): Bitmap {
      val v = RhythmView(activity)
      v.show(phrase)
      if (state != RhythmView.UNPLAYED) v.mark(0, state, timing)
      return render(v, name)
    }

    val unplayed = drawState(RhythmView.UNPLAYED, name = "marker-unplayed")
    val check = drawState(RhythmView.IN_TIME, name = "marker-check")
    val early = drawState(RhythmView.OFF_TIME, RhythmView.TIMING_EARLY, name = "marker-early")
    val late = drawState(RhythmView.OFF_TIME, RhythmView.TIMING_LATE, name = "marker-late")
    val cross = drawState(RhythmView.OFF_TIME, RhythmView.TIMING_NONE, name = "marker-cross")

    assertTrue("checkmark adds visible geometry over unplayed", grayscaleSilhouetteDiff(unplayed, check, bg) > 25)
    assertTrue("early chevron differs in shape from checkmark", grayscaleSilhouetteDiff(check, early, bg) > 15)
    assertTrue("late chevron differs in shape from checkmark", grayscaleSilhouetteDiff(check, late, bg) > 15)
    assertTrue("early and late chevrons mirror distinctly", grayscaleSilhouetteDiff(early, late, bg) > 15)
    assertTrue("generic cross differs in shape from checkmark", grayscaleSilhouetteDiff(check, cross, bg) > 15)

    // Verify MelodyView and ScaleView markers are also geometrically distinct in grayscale.
    val sampleMelody = Melody.parse("title: Test\nmetre: 4\nnotes: C4:1:1 D4:1:2 E4:2:3 | C4:1:1 D4:1:2 E4:2:3 | C4:1:1 D4:1:2 E4:2:3 | C4:2:1 D4:2:2").first()
    fun drawMelody(state: Int, timing: Int = MelodyView.TIMING_NONE): Bitmap {
      val mv = MelodyView(activity)
      mv.show(sampleMelody)
      if (state != MelodyView.UNPLAYED) mv.mark(0, state, timing)
      mv.measure(MeasureSpec.makeMeasureSpec(720, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(360, MeasureSpec.EXACTLY))
      mv.layout(0, 0, 720, 360)
      val bmp = Bitmap.createBitmap(720, 360, Bitmap.Config.ARGB_8888)
      Canvas(bmp).apply { drawColor(bg); mv.draw(this) }
      return bmp
    }
    val mUnplayed = drawMelody(MelodyView.UNPLAYED)
    val mGood = drawMelody(MelodyView.GOOD)
    val mEarly = drawMelody(MelodyView.OFF, MelodyView.TIMING_EARLY)
    val mLate = drawMelody(MelodyView.OFF, MelodyView.TIMING_LATE)
    val mWrong = drawMelody(MelodyView.OFF, MelodyView.TIMING_NONE)
    assertTrue("MelodyView checkmark adds non-color geometry", grayscaleSilhouetteDiff(mUnplayed, mGood, bg) > 15)
    assertTrue("MelodyView early vs late distinct in grayscale", grayscaleSilhouetteDiff(mEarly, mLate, bg) > 10)
    assertTrue("MelodyView wrong cross vs checkmark distinct in grayscale", grayscaleSilhouetteDiff(mGood, mWrong, bg) > 10)

    fun drawScale(state: Int): Bitmap {
      val sv = ScaleView(activity)
      sv.show(Scale.Pattern.RIGHT)
      if (state != ScaleView.UNPLAYED) sv.mark(0, state)
      sv.measure(MeasureSpec.makeMeasureSpec(720, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY))
      sv.layout(0, 0, 720, 200)
      val bmp = Bitmap.createBitmap(720, 200, Bitmap.Config.ARGB_8888)
      Canvas(bmp).apply { drawColor(bg); sv.draw(this) }
      return bmp
    }
    val sUnplayed = drawScale(ScaleView.UNPLAYED)
    val sGood = drawScale(ScaleView.GOOD)
    val sOff = drawScale(ScaleView.OFF)
    assertTrue("ScaleView checkmark adds non-color geometry", grayscaleSilhouetteDiff(sUnplayed, sGood, bg) > 12)
    assertTrue("ScaleView cross differs from checkmark in grayscale", grayscaleSilhouetteDiff(sGood, sOff, bg) > 8)
  }
}
