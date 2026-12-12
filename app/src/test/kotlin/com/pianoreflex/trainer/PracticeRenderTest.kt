package com.pianoreflex.trainer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.graphics.drawable.GradientDrawable
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.google.android.material.button.MaterialButton
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers.getField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PracticeRenderTest {
  @Test @Config(qualifiers = "w390dp-h844dp-notnight-xhdpi")
  fun day() = capture("day")

  @Test @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
  fun night() = capture("night")

  @Test fun quickPressOvertakesThePreviousFlash() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      val piano = controller.get().findViewById<PianoView>(R.id.piano)
      piano.flash("C", 0, true)
      piano.flashBlack(3, false)
      assertEquals(3, getField<Int>(piano, "flashBlackSemi"))
      piano.flash("E", 2, true)
      assertEquals("E", getField<String>(piano, "flashNote"))
      assertTrue(getField<Float>(piano, "flashLevel") > 0f)
    } finally {
      controller.pause().stop().destroy()
    }
  }

  private fun capture(theme: String) = withReducedMotion {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      val activity = controller.get()
      val root = activity.findViewById<View>(R.id.root)
      val dir = File("build/reports/practice").apply { mkdirs() }
      fun render(name: String) {
        repeat(2) {
          shadowOf(Looper.getMainLooper()).idle()
          root.measure(MeasureSpec.makeMeasureSpec(780, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(1688, MeasureSpec.EXACTLY))
          root.layout(0, 0, 780, 1688)
        }
        val hand = activity.findViewById<TextView>(R.id.tvHand)
        val handColor = (hand.background as GradientDrawable).color!!.defaultColor
        assertTrue("Hand label contrast", ColorUtils.calculateContrast(hand.currentTextColor, handColor) >= 4.5)
        for (id in listOf(R.id.modeLetters, R.id.modeFinger, R.id.modeBoth, R.id.modeRuns, R.id.modeBlack, R.id.btnStart)) {
          val button = activity.findViewById<MaterialButton>(id)
          val tint = button.backgroundTintList!!
          val background = tint.getColorForState(button.drawableState, tint.defaultColor)
          val ratio = ColorUtils.calculateContrast(button.currentTextColor, background)
          assertTrue("${button.text} contrast $ratio", ratio >= 4.5)
        }
        val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawColor(Ui.attr(activity, com.google.android.material.R.attr.colorSurfaceContainer))
        root.draw(canvas)
        File(dir, "$theme-$name.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
      }
      render("idle")
      activity.findViewById<View>(R.id.modeFinger).performClick()
      activity.findViewById<View>(R.id.btnStart).performClick()
      render("finger")
      val piano = activity.findViewById<PianoView>(R.id.piano)
      piano.setShowLabels(true)
      piano.setShowBlackLabels(true)
      piano.flash("E", 2, true)
      render("hit")
      piano.flashBlack(15, false)
      render("slip")
    } finally {
      controller.pause().stop().destroy()
    }
  }
}
