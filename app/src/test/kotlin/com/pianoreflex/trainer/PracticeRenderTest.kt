package com.pianoreflex.trainer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.core.graphics.ColorUtils
import com.google.android.material.R.attr
import com.google.android.material.button.MaterialButton
import com.google.android.material.navigation.NavigationBarView
import com.pianoreflex.trainer.TrainerAudioStore.Rep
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
      val card = Ui.attr(activity, attr.colorSurfaceBright)
      fun readable(foreground: Int, background: Int) {
        val contrast = ColorUtils.calculateContrast(foreground, background)
        assertTrue("$theme text contrast $contrast", contrast >= 4.5)
      }
      readable(Ui.attr(activity, attr.colorOnSurface), card)
      readable(Ui.attr(activity, attr.colorOnSurfaceVariant), card)
      readable(Ui.attr(activity, attr.colorOnPrimary), Ui.attr(activity, androidx.appcompat.R.attr.colorPrimary))
      readable(Ui.attr(activity, attr.colorOnTertiary), Ui.attr(activity, attr.colorTertiary))
      for (tier in listOf(R.color.tier_fast, R.color.tier_ok, R.color.tier_slow)) {
        readable(activity.getColor(tier), card)
      }
      val dir = File("build/reports/practice").apply { mkdirs() }
      fun save(name: String, image: Bitmap) {
        File(dir, "$theme-$name.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
      }
      fun render(name: String) {
        repeat(2) {
          shadowOf(Looper.getMainLooper()).idle()
          root.measure(MeasureSpec.makeMeasureSpec(780, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(1688, MeasureSpec.EXACTLY))
          root.layout(0, 0, 780, 1688)
        }
        val hand = activity.findViewById<TextView>(R.id.tvHand)
        val handColor = (hand.background as GradientDrawable).color!!.defaultColor
        assertTrue("Hand label contrast", ColorUtils.calculateContrast(hand.currentTextColor, handColor) >= 4.5)
        for (id in listOf(R.id.modeLetters, R.id.modeFinger, R.id.modeBoth, R.id.modeRuns, R.id.modeBlack, R.id.modeHold, R.id.btnStart)) {
          val button = activity.findViewById<MaterialButton>(id)
          val tint = button.backgroundTintList!!
          val background = tint.getColorForState(button.drawableState, tint.defaultColor)
          val ratio = ColorUtils.calculateContrast(button.currentTextColor, background)
          assertTrue("${button.text} contrast $ratio", ratio >= 4.5)
        }
        val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawColor(Ui.attr(activity, attr.colorSurfaceContainer))
        root.draw(canvas)
        if (name == "settings" || name == "progress") {
          // Exercise the right-hand skyline in a full-window canvas. A missing scene leaves solid navy.
          val heading = activity.findViewById<View>(if (name == "settings") R.id.settingsTitle else R.id.progressTitle)
          val frame = Rect()
          assertTrue(heading.getGlobalVisibleRect(frame))
          val bright = (frame.centerX() until frame.right step 4).sumOf { x ->
            (frame.top until frame.bottom step 4).count { y -> ColorUtils.calculateLuminance(image.getPixel(x, y)) > .25 }
          }
          assertTrue("Visible $name illustration", bright > 100)
        }
        save(name, image)
      }
      render("idle")
      activity.findViewById<View>(R.id.modeFinger).performClick()
      activity.findViewById<View>(R.id.btnStart).performClick()
      render("finger")
      val piano = activity.findViewById<PianoView>(R.id.piano)
      piano.setShowLabels(true)
      piano.setShowBlackLabels(true)
      activity.findViewById<MomentumView>(R.id.momentumView).setLevel(Progress.MOMENTUM_MAX)
      piano.flash("E", 2, true)
      render("hit")
      piano.flashBlack(15, false)
      render("slip")
      activity.findViewById<View>(R.id.btnStart).performClick()

      val nav = activity.findViewById<NavigationBarView>(R.id.nav)
      nav.selectedItemId = R.id.nav_settings
      render("settings")
      val history = getField<MutableList<Rep>>(activity, "history")
      val now = System.currentTimeMillis()
      for (day in 27 downTo 0) repeat(24) { i ->
        val millis = 625 + day * 46 + (i * 97 + day * 71) % 570
        history.add(Rep(now - day * 86_400_000L - (24 - i) * 1200L, i % 2 == 0, i % 5 + 1,
          StatsStore.WHITE_NOTES[i % 7], millis, i != 4))
      }
      nav.selectedItemId = R.id.nav_progress
      activity.findViewById<View>(R.id.statsFinger).performClick()
      render("progress")
      val scroll = activity.findViewById<NestedScrollView>(R.id.pageProgress)
      val weekly = activity.findViewById<TrendView>(R.id.trendWeekly)
      val bounds = Rect(0, 0, weekly.width, weekly.height)
      scroll.offsetDescendantRectToMyCoords(weekly, bounds)
      scroll.scrollTo(0, bounds.top - 230)
      render("trends")
      assertTrue(weekly.getGlobalVisibleRect(bounds))
      val icon = requireNotNull(activity.getDrawable(R.mipmap.ic_launcher))
      val tile = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
      icon.setBounds(0, 0, tile.width, tile.height)
      icon.draw(Canvas(tile))
      save("icon", tile)
    } finally {
      controller.pause().stop().destroy()
    }
  }
}
