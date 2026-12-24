package com.pianoreflex.trainer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.View.MeasureSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** The sign beside the road: how far the song has come, the right keys in a row, and Stop. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SongSignTest {
  private var stops = 0
  private val sign by lazy { SongSign(RuntimeEnvironment.getApplication()) { stops++ } }

  private fun draw(): Bitmap {
    val w = SongSign.W.toInt()
    val h = SongSign.H.toInt()
    sign.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    sign.layout(0, 0, w, h)
    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { sign.draw(Canvas(it)) }
  }

  @Test fun itSaysHowFarTheSongHasComeAndCountsRightKeysOnceThereAreAFew() {
    sign.tell("Ode to Joy", 0, 30, 0)
    assertEquals("Ode to Joy. 0 of 30 played", sign.contentDescription)
    val start = draw()
    sign.tell("Ode to Joy", 4, 30, 4)
    assertEquals("Ode to Joy. 4 of 30 played", sign.contentDescription)
    sign.tell("Ode to Joy", 5, 30, 5)
    assertEquals("Ode to Joy. 5 of 30 played. 5 in a row", sign.contentDescription)
    // The line fills from the left.
    fun filled(picture: Bitmap) = (24 until 336).count { x -> picture.getPixel(x, 62).let { Color.green(it) > 230 && Color.alpha(it) > 240 } } / 312f
    assertEquals(0f, filled(start), 0f)
    assertEquals(5 / 30f, filled(draw()), .02f)
    sign.tell("Ode to Joy", 15, 30, 10)
    val hot = draw()
    assertEquals(.5f, filled(hot), .02f)
    // Ten in a row, and its rim is gold.
    val rim = hot.getPixel(180, 1)
    assertTrue(Integer.toHexString(rim), Color.red(rim) > 200 && Color.blue(rim) < 150)
    assertTrue(start.getPixel(180, 1).let { Color.blue(it) > 200 && Color.red(it) < 180 })
    // A song that plays itself counts nothing.
    sign.tell("Ode to Joy", 15, 30, 15, heard = true)
    assertEquals("Ode to Joy. Listening", sign.contentDescription)
  }

  @Test fun stopIsTappedOnceAndNotByTheSecondHalfOfATapElsewhere() {
    draw()
    assertEquals("Stop song", sign.stop.contentDescription)
    // Two centimetres and a half across, at the size the sign has at the keys.
    val metres = SongRunway.SIGN_WIDTH / SongSign.W
    assertTrue(sign.stop.width * metres > .040f && sign.stop.height * metres > .040f)
    PanelTaps.of(sign.context).taken(Any())
    sign.stop.performClick()
    assertEquals(0, stops)
    ShadowSystemClock.advanceBy(Duration.ofMillis(PanelTaps.GAP_MS))
    sign.stop.performClick()
    assertEquals(1, stops)
    assertTrue(PanelTaps.of(sign.context).stray(Any()))
    assertFalse(PanelTaps.of(sign.context).stray(sign))
    assertTrue(SystemClock.elapsedRealtime() > 0)
  }
}
