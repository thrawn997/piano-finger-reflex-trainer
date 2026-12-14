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
}
