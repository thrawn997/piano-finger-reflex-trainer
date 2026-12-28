package com.pianoreflex.trainer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View.MeasureSpec
import android.widget.TextView
import com.google.android.material.navigation.NavigationBarView
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProgressPageTest {
  private val dayMs = 86_400_000L

  @Test fun progressPageShowsWeeklyTrendAndRecommendationAcrossEmptyOneDayAndMultiWeekHistory() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val nav = activity.findViewById<NavigationBarView>(R.id.nav)
    nav.selectedItemId = R.id.nav_progress
    clock.idle()

    val nextText = activity.findViewById<TextView>(R.id.tvNextPractice)
    val weeklySummary = activity.findViewById<TextView>(R.id.tvWeeklySummary)
    val trendWeekly = activity.findViewById<TrendView>(R.id.trendWeekly)

    // 1. Empty history
    assertTrue(nextText.text.toString(), nextText.text.toString().contains("Play a round"))
    assertTrue(weeklySummary.text.toString(), weeklySummary.text.toString().contains("No weekly history"))
    assertEquals(android.view.View.VISIBLE, activity.findViewById<android.view.View>(R.id.tvCoachingEmpty).visibility)

    // 2. One day of Finger + key history
    val history = getField<MutableList<Rep>>(activity, "history")
    val now = System.currentTimeMillis()
    history.add(Rep(now - 5000, StatsStore.FINGER, true, 2, "C", 950, true, -1, -1, -1, true))
    history.add(Rep(now - 4000, StatsStore.FINGER, true, 3, "D", 1000, true, -1, -1, -1, true))
    history.add(Rep(now - 3000, StatsStore.FINGER, false, 4, "G", 1200, false, -1, -1, -1, true))
    history.add(Rep(now - 2000, StatsStore.FINGER, false, 4, "G", 2800, true, -1, -1, -1, true))
    history.add(Rep(now - 1000, StatsStore.FINGER, false, 4, "G", 2600, true, -1, -1, -1, true))
    activity.findViewById<android.view.View>(R.id.statsFinger).performClick()
    clock.idle()
    callInstanceMethod<Unit>(activity, "renderProgress")

    val fingerAdvice = nextText.text.toString()
    assertTrue(fingerAdvice, fingerAdvice.contains("left hand") && fingerAdvice.contains("finger 4") && fingerAdvice.contains("G"))
    assertTrue(weeklySummary.text.toString(), weeklySummary.text.toString().contains("median"))

    // 3. Multi-week improving Letters history + uneven Runs history -> coaching summary surfaces both strengths and weaknesses.
    for (i in 0 until 10) {
      val run = Rep(now - 120_000L + i * 4000L, StatsStore.RUNS, false, 1, StatsStore.WHITE_NOTES[i % 7], 1300, true, -1, 1300, 52, true, "", 1)
      run.slowGap = 4
      history.add(run)
    }
    for (weeksAgo in listOf(3, 2, 1, 0)) {
      val ms = 1100 + weeksAgo * 200
      val base = now - weeksAgo * 7 * dayMs
      history.add(Rep(base - 2000, StatsStore.LETTERS, true, 0, "C", ms, true, -1, -1, -1, true))
      history.add(Rep(base - 1000, StatsStore.LETTERS, false, 0, "F", ms + 50, true, -1, -1, -1, true))
    }
    activity.findViewById<android.view.View>(R.id.statsLetters).performClick()
    clock.idle()
    callInstanceMethod<Unit>(activity, "renderProgress")

    val summary = weeklySummary.text.toString()
    assertTrue(summary, summary.contains("4 weeks") && summary.contains("faster"))
    assertTrue(trendWeekly.contentDescription.toString(), trendWeekly.contentDescription.toString().contains("This wk"))
    assertEquals(android.view.View.GONE, activity.findViewById<android.view.View>(R.id.tvCoachingEmpty).visibility)
    val weaknesses = activity.findViewById<TextView>(R.id.tvCoachingWeaknesses).text.toString()
    assertTrue(weaknesses, weaknesses.contains("equal time between every note") && weaknesses.contains("fingers 5 and 4"))

    // Verify TrendView lays out and draws with weekly X-axis labels cleanly.
    trendWeekly.measure(
      MeasureSpec.makeMeasureSpec(640, MeasureSpec.EXACTLY),
      MeasureSpec.makeMeasureSpec(296, MeasureSpec.EXACTLY),
    )
    trendWeekly.layout(0, 0, 640, 296)
    val bmp = Bitmap.createBitmap(640, 296, Bitmap.Config.ARGB_8888)
    trendWeekly.draw(Canvas(bmp))

    controller.pause().stop().destroy()
  }

  @Test fun blackKeysTabShowsTenSharpAndFlatMasteryRingsAndHidesFingerBreakdown() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val nav = activity.findViewById<NavigationBarView>(R.id.nav)
    nav.selectedItemId = R.id.nav_progress
    clock.idle()

    val history = getField<MutableList<Rep>>(activity, "history")
    val now = System.currentTimeMillis()
    history.add(Rep(now - 5000, StatsStore.BLACK, true, 0, "C#", 900, true, -1, -1, -1, true))
    history.add(Rep(now - 4000, StatsStore.BLACK, true, 0, "C#", 880, true, -1, -1, -1, true))
    history.add(Rep(now - 3000, StatsStore.BLACK, true, 0, "C#", 860, true, -1, -1, -1, true))
    history.add(Rep(now - 2000, StatsStore.BLACK, false, 0, "Eb", 1400, false, -1, -1, -1, true))
    history.add(Rep(now - 1000, StatsStore.BLACK, false, 0, "Eb", 2600, true, -1, -1, -1, true))

    activity.findViewById<android.view.View>(R.id.statsBlack).performClick()
    clock.idle()
    callInstanceMethod<Unit>(activity, "renderProgress")

    val masteryRows = activity.findViewById<android.widget.LinearLayout>(R.id.masteryRows)
    val visibleMastery = (0 until masteryRows.childCount).map { masteryRows.getChildAt(it) }
      .filter { it.visibility == android.view.View.VISIBLE }
    org.junit.Assert.assertEquals(StatsStore.BLACK_NOTES.size, visibleMastery.size)
    assertTrue(visibleMastery[0].contentDescription.toString().startsWith("C sharp, Instant"))
    assertTrue(visibleMastery[9].contentDescription.toString().startsWith("B flat, New"))
    org.junit.Assert.assertEquals(android.view.View.GONE, activity.findViewById<android.view.View>(R.id.tvByFinger).visibility)
    org.junit.Assert.assertEquals(android.view.View.GONE, activity.findViewById<android.view.View>(R.id.rowFingers).visibility)
    val advice = activity.findViewById<TextView>(R.id.tvNextPractice).text.toString()
    assertTrue(advice, advice.contains("E\u266D") && advice.contains("left hand"))

    // Switching back to Letters shows the seven white keys again.
    activity.findViewById<android.view.View>(R.id.statsLetters).performClick()
    clock.idle()
    callInstanceMethod<Unit>(activity, "renderProgress")
    val whiteVisible = (0 until masteryRows.childCount).map { masteryRows.getChildAt(it) }
      .filter { it.visibility == android.view.View.VISIBLE }
    org.junit.Assert.assertEquals(7, whiteVisible.size)

    controller.pause().stop().destroy()
  }
}
