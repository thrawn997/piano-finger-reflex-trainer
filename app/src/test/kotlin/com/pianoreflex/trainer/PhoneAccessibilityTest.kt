package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.google.android.material.navigation.NavigationBarView
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneAccessibilityTest {
  private val dayMs = 86_400_000L

  @Test fun allPagesLayOutWithoutClippingAtMaxFontScaleShortPhone() {
    verifyAllPagesAtMaxFont("w360dp-h640dp-xxhdpi", 360, 640)
  }

  @Test fun allPagesLayOutWithoutClippingAtMaxFontScaleTallPhone() {
    verifyAllPagesAtMaxFont("w360dp-h840dp-xxhdpi", 360, 840)
  }

  private fun verifyAllPagesAtMaxFont(qualifiers: String, widthDp: Int, heightDp: Int) {
    RuntimeEnvironment.setQualifiers(qualifiers)
    RuntimeEnvironment.setFontScale(2.0f)

    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())

    val prefs = activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
    prefs.edit()
        .putString("statsCopy", "content://example/stats.csv")
        .putString("statsCopyName", "piano-reflex-stats.csv")
        .putLong("statsCopyUpdated", System.currentTimeMillis())
        .putInt("statsCopyCount", 42)
        .putString("logCopy", "content://example/log.txt")
        .putString("logCopyName", "piano-reflex-log.txt")
        .putLong("logCopyUpdated", System.currentTimeMillis())
        .commit()

    val history = getField<MutableList<Rep>>(activity, "history")
    populateRichHistory(history)

    val d = activity.resources.displayMetrics.density
    val widthPx = Math.round(widthDp * d)
    val heightPx = Math.round(heightDp * d)
    val root = activity.findViewById<View>(R.id.root)

    // 1. Practice page: Finger + key mode
    activity.findViewById<View>(R.id.modeFinger).performClick()
    clock.idle()
    layoutRoot(root, widthPx, heightPx, clock)
    assertNoClipping(activity.findViewById(R.id.pagePractice), "Practice (Finger+key @ $qualifiers)")
    assertSemantics(activity.findViewById(R.id.pagePractice), minTouchPx = Math.round(48 * d), label = "Practice")

    // 2. Practice page: Runs mode
    activity.findViewById<View>(R.id.modeRuns).performClick()
    clock.idle()
    layoutRoot(root, widthPx, heightPx, clock)
    assertNoClipping(activity.findViewById(R.id.pagePractice), "Practice (Runs @ $qualifiers)")

    // 2b. Running state with TierTextView tier icon, feedback, and visible finger check
    val timer = activity.findViewById<TierTextView>(R.id.tvTimer)
    timer.setTextColor(ContextCompat.getColor(activity, R.color.tier_slow))
    timer.text = Ui.seconds(3120)
    val fingerCheck = activity.findViewById<TextView>(R.id.tvFingerCheck)
    fingerCheck.visibility = View.VISIBLE
    fingerCheck.text = activity.getString(R.string.finger_check_wrong, 4, 2)
    layoutRoot(root, widthPx, heightPx, clock)
    assertNoClipping(activity.findViewById(R.id.pagePractice), "Practice (Active timer @ $qualifiers)")
    fingerCheck.visibility = View.GONE

    // 3. Practice page: Black keys + active MIDI name + round summary card
    activity.findViewById<View>(R.id.modeBlack).performClick()
    clock.idle()
    activity.findViewById<TextView>(R.id.tvKeyboard).text =
        activity.getString(R.string.keyboard_connected, "Roland GO:KEYS 3")
    val round = getField<RoundTally>(activity, "round")
    round.reset()
    round.answered(0, 920, 40, -1, -1)
    round.answered(1, 1450, 75, -1, -1)
    round.answered(2, 2650, -1, -1, -1)
    round.missed(1)
    round.wrongHand = 1
    round.wrongFinger = 2
    round.levelUps.add("C♯ · Getting quick")
    setField(activity, "roundResult", RoundResult(3, 75, 1670, -1, 0, 0, false, 2))
    callInstanceMethod<Unit>(activity, "showSummary")
    clock.idle()
    layoutRoot(root, widthPx, heightPx, clock)
    assertNoClipping(activity.findViewById(R.id.pagePractice), "Practice (Summary @ $qualifiers)")
    callInstanceMethod<Unit>(activity, "showPrompt")

    // 3b. Practice page: Hold & play cue pill + active round
    activity.findViewById<View>(R.id.modeHold).performClick()
    clock.idle()
    layoutRoot(root, widthPx, heightPx, clock)
    assertNoClipping(activity.findViewById(R.id.pagePractice), "Practice (Hold & play @ $qualifiers)")

    // 4. Progress page across Finger, Both hands, Runs, Black keys, and Hold & play tabs
    val nav = activity.findViewById<NavigationBarView>(R.id.nav)
    nav.selectedItemId = R.id.nav_progress
    clock.idle()
    for (btnId in intArrayOf(R.id.statsFinger, R.id.statsBoth, R.id.statsRuns, R.id.statsBlack, R.id.statsHold)) {
      activity.findViewById<View>(btnId).performClick()
      clock.idle()
      callInstanceMethod<Unit>(activity, "renderProgress")
      layoutRoot(root, widthPx, heightPx, clock)
      assertNoClipping(activity.findViewById(R.id.pageProgress), "Progress tab $btnId @ $qualifiers")
      assertSemantics(activity.findViewById(R.id.pageProgress), minTouchPx = Math.round(48 * d), label = "Progress")
    }

    // Verify TrendView draws at fontScale = 2.0f in both populated and empty states without throwing or 0-size.
    val trendWeekly = activity.findViewById<TrendView>(R.id.trendWeekly)
    assertTrue("trendWeekly height should expand cleanly", trendWeekly.height > 0 && trendWeekly.width > 0)
    val bmpPop = Bitmap.createBitmap(trendWeekly.width, trendWeekly.height, Bitmap.Config.ARGB_8888)
    trendWeekly.draw(Canvas(bmpPop))

    trendWeekly.setValues(emptyList(), StatsStore.LETTERS)
    trendWeekly.measure(
        MeasureSpec.makeMeasureSpec(trendWeekly.width, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    trendWeekly.layout(0, 0, trendWeekly.measuredWidth, trendWeekly.measuredHeight)
    val bmpEmpty = Bitmap.createBitmap(trendWeekly.width, trendWeekly.height, Bitmap.Config.ARGB_8888)
    trendWeekly.draw(Canvas(bmpEmpty))

    // 5. Settings page (including long sync/diag copy text)
    nav.selectedItemId = R.id.nav_settings
    clock.idle()
    val statsBackup = getField<StatsBackup>(activity, "statsBackup")
    statsBackup.show()
    val logBackup = getField<LogBackup>(activity, "logBackup")
    logBackup.show()
    layoutRoot(root, widthPx, heightPx, clock)
    assertNoClipping(activity.findViewById(R.id.pageSettings), "Settings (@ $qualifiers)")
    assertSemantics(activity.findViewById(R.id.pageSettings), minTouchPx = Math.round(48 * d), label = "Settings")

    // 6. Bluetooth MIDI dialog + rows at max font scale
    val dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_bluetooth, null)
    val btList = dialogView.findViewById<ListView>(R.id.btList)
    val rows = ArrayAdapter(activity, R.layout.row_bluetooth, listOf(
        "Roland GO:KEYS 3",
        activity.getString(R.string.bt_already_connected, "Casio PX-S3100")
    ))
    btList.adapter = rows
    val btBusy = dialogView.findViewById<View>(R.id.btBusy)
    assertTrue(!btBusy.contentDescription.isNullOrBlank())
    val dlgW = Math.round(312 * d)
    dialogView.measure(MeasureSpec.makeMeasureSpec(dlgW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    dialogView.layout(0, 0, dialogView.measuredWidth, dialogView.measuredHeight)
    assertNoClipping(dialogView, "dialog_bluetooth (@ $qualifiers)")

    controller.pause().stop().destroy()
    RuntimeEnvironment.setFontScale(1.0f)
  }

  @Test fun compactRowsStaySingleRowAtDefaultFontScale() {
    RuntimeEnvironment.setQualifiers("w360dp-h800dp-xxhdpi")
    RuntimeEnvironment.setFontScale(1.0f)

    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val history = getField<MutableList<Rep>>(activity, "history")
    populateRichHistory(history)

    val d = activity.resources.displayMetrics.density
    val root = activity.findViewById<View>(R.id.root)
    val w = Math.round(360 * d)
    val h = Math.round(800 * d)
    layoutRoot(root, w, h, clock)

    // Mode groups, tileStrip, buttonRow, and 5-cell rowFingers stay single horizontal rows on normal 360dp phone.
    val modeGroup = activity.findViewById<WrappingToggleGroup>(R.id.modeGroup)
    assertEquals(modeGroup.getChildAt(0).top, modeGroup.getChildAt(4).top)

    val tileStrip = activity.findViewById<AdaptiveRowLayout>(R.id.tileStrip)
    val tileToday = activity.findViewById<View>(R.id.tileToday)
    val tileStreak = activity.findViewById<View>(R.id.tileStreak)
    assertTrue("Tiles sit side by side at 1.0x", tileStreak.left > tileToday.right - 1)
    assertEquals(tileToday.top, tileStreak.top)

    val nav = activity.findViewById<NavigationBarView>(R.id.nav)
    nav.selectedItemId = R.id.nav_progress
    clock.idle()
    activity.findViewById<View>(R.id.statsFinger).performClick()
    clock.idle()
    callInstanceMethod<Unit>(activity, "renderProgress")
    layoutRoot(root, w, h, clock)

    val statsGroup = activity.findViewById<WrappingToggleGroup>(R.id.statsModeGroup)
    assertEquals(statsGroup.getChildAt(0).top, statsGroup.getChildAt(4).top)

    val rowFingers = activity.findViewById<AdaptiveRowLayout>(R.id.rowFingers)
    assertEquals(rowFingers.getChildAt(0).top, rowFingers.getChildAt(4).top)

    // Verify all tiles & rowFingers aren't clipped at 1.0x either.
    assertNoClipping(activity.findViewById(R.id.pagePractice), "Practice @ 1.0x")
    assertNoClipping(activity.findViewById(R.id.pageProgress), "Progress @ 1.0x")

    controller.pause().stop().destroy()
  }

  @Test fun pianoViewExposesAll24KeysToTalkBackAndFiresCorrectListeners() {
    RuntimeEnvironment.setQualifiers("w360dp-h640dp-xxhdpi")
    RuntimeEnvironment.setFontScale(1.0f)

    val app = RuntimeEnvironment.getApplication()
    val piano = PianoView(app).apply {
      measure(MeasureSpec.makeMeasureSpec(1050, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(336, MeasureSpec.EXACTLY))
      layout(0, 0, 1050, 336)
    }

    val playedWhite = mutableListOf<String>()
    val playedBlack = mutableListOf<Int>()
    piano.setListener(object : PianoView.Listener {
      override fun onWhiteKey(note: String) { playedWhite.add(note) }
      override fun onBlackKey(semitone: Int) { playedBlack.add(semitone) }
    })

    val helper = ViewCompat.getAccessibilityDelegate(piano)!!
    val provider = helper.getAccessibilityNodeProvider(piano)!!
    val rootNode = provider.createAccessibilityNodeInfo(View.NO_ID)!!
    assertEquals("All 24 two-octave keys exposed", 24, rootNode.childCount)

    val seenDescriptions = mutableSetOf<String>()
    for (semi in 0 until 24) {
      val info = provider.createAccessibilityNodeInfo(semi)!!
      assertEquals("android.widget.Button", info.className)
      assertTrue(info.isClickable)
      val desc = info.contentDescription.toString()
      assertTrue("Non-blank unique name for $semi", desc.isNotBlank() && seenDescriptions.add(desc))
      val rect = android.graphics.Rect()
      @Suppress("DEPRECATION")
      info.getBoundsInParent(rect)
      assertTrue("Key $semi bounds non-empty", !rect.isEmpty && rect.left >= 0 && rect.right <= 1050 && rect.top >= 0 && rect.bottom <= 336)
    }

    val middleCDesc = provider.createAccessibilityNodeInfo(0)!!.contentDescription.toString()
    assertTrue(middleCDesc, middleCDesc.contains("C") && middleCDesc.contains("lower octave"))
    val cSharpDesc = provider.createAccessibilityNodeInfo(1)!!.contentDescription.toString()
    assertTrue(cSharpDesc, cSharpDesc.contains("C sharp") && cSharpDesc.contains("D flat") && cSharpDesc.contains("lower octave"))
    val upperFDesc = provider.createAccessibilityNodeInfo(17)!!.contentDescription.toString()
    assertTrue(upperFDesc, upperFDesc.contains("F") && upperFDesc.contains("upper octave"))

    // Activating virtual key 0 plays C white key; virtual key 1 plays black semitone 1.
    assertTrue(provider.performAction(0, AccessibilityNodeInfoCompat.ACTION_CLICK, Bundle.EMPTY))
    assertEquals(listOf("C"), playedWhite)
    assertEquals(0, piano.consumeLastTouched())

    assertTrue(provider.performAction(1, AccessibilityNodeInfoCompat.ACTION_CLICK, Bundle.EMPTY))
    assertEquals(listOf(1), playedBlack)
  }

  @Test fun nonColourTierIndicatorsAndContrastGuardsWorkAcrossLightAndDark() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()

    val tvTimer = activity.findViewById<TierTextView>(R.id.tvTimer)
    val tvFeedback = activity.findViewById<ContrastTextView>(R.id.tvFeedback)

    // Idle timer receives low alpha (0x80), raised to MIN_VISIBLE_ALPHA for WCAG AA contrast and no tier icon.
    assertTrue("Idle timer alpha should be >= 0xE0", Color.alpha(tvTimer.currentTextColor) >= ContrastTextView.MIN_VISIBLE_ALPHA)
    assertEquals(null, tvTimer.compoundDrawablesRelative[0])
    assertEquals(null, ViewCompat.getStateDescription(tvTimer))

    // Applying tier_fast / tier_ok / tier_slow sets both shape icon and TalkBack state description.
    val fast = ContextCompat.getColor(activity, R.color.tier_fast)
    val ok = ContextCompat.getColor(activity, R.color.tier_ok)
    val slow = ContextCompat.getColor(activity, R.color.tier_slow)

    tvTimer.setTextColor(fast)
    assertNotNull(tvTimer.compoundDrawablesRelative[0])
    assertEquals(activity.getString(R.string.tier_fast), ViewCompat.getStateDescription(tvTimer))

    tvTimer.setTextColor(ok)
    assertNotNull(tvTimer.compoundDrawablesRelative[0])
    assertEquals(activity.getString(R.string.tier_ok), ViewCompat.getStateDescription(tvTimer))

    tvTimer.setTextColor(slow)
    assertNotNull(tvTimer.compoundDrawablesRelative[0])
    assertEquals(activity.getString(R.string.tier_slow), ViewCompat.getStateDescription(tvTimer))

    // ContrastTextView clamps muted run progress color alpha cleanly.
    tvFeedback.setTextColor(0x6649454F)
    assertEquals(ContrastTextView.MIN_VISIBLE_ALPHA, Color.alpha(tvFeedback.currentTextColor))

    // Light & dark tier colors vs surfaceBright pass WCAG AA 4.5:1
    val lightSurface = 0xFFFEF7FF.toInt()
    val darkSurface = 0xFF3B383E.toInt()
    assertTrue(ColorUtils.calculateContrast(0xFF1B6E3C.toInt(), lightSurface) >= 4.5)
    assertTrue(ColorUtils.calculateContrast(0xFF7A5900.toInt(), lightSurface) >= 4.5)
    assertTrue(ColorUtils.calculateContrast(0xFFBA1A1A.toInt(), lightSurface) >= 4.5)
    assertTrue(ColorUtils.calculateContrast(0xFF86D99B.toInt(), darkSurface) >= 4.5)
    assertTrue(ColorUtils.calculateContrast(0xFFF0BF48.toInt(), darkSurface) >= 4.5)
    assertTrue(ColorUtils.calculateContrast(0xFFFFB4AB.toInt(), darkSurface) >= 4.5)

    // Guarded idle color passes 4.5:1 on light surface too
    val compositeLight = ColorUtils.compositeColors(tvTimer.currentTextColor, lightSurface)
    assertTrue(ColorUtils.calculateContrast(compositeLight, lightSurface) >= 4.5)

    // Decorative views remain hidden from TalkBack
    assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, activity.findViewById<View>(R.id.roundBar).importantForAccessibility)
    assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, activity.findViewById<View>(R.id.promptArrow).importantForAccessibility)
    assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, activity.findViewById<View>(R.id.handsView).importantForAccessibility)
    assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, activity.findViewById<View>(R.id.burst).importantForAccessibility)

    // SpeedCellView sets tier icon, border, and full finger+speed+tier TalkBack description
    val cell = LayoutInflater.from(activity).inflate(R.layout.cell_speed, LinearLayout(activity), false) as SpeedCellView
    cell.findViewById<TextView>(R.id.cellName).text = "2"
    cell.findViewById<TextView>(R.id.cellValue).text = "0.9 s"
    val bg = android.graphics.drawable.GradientDrawable().apply {
      setColor(ContextCompat.getColor(activity, R.color.tier_fast_container))
    }
    cell.background = bg
    assertNotNull(cell.findViewById<TextView>(R.id.cellValue).compoundDrawablesRelative[0])
    val node = AccessibilityNodeInfoCompat.obtain().unwrap()
    cell.onInitializeAccessibilityNodeInfo(node)
    val cellDesc = node.contentDescription.toString()
    assertTrue(cellDesc, cellDesc.contains("Finger 2") && cellDesc.contains("Index") && cellDesc.contains("0.9 s") && cellDesc.contains("Instant"))

    controller.pause().stop().destroy()
  }

  private fun populateRichHistory(history: MutableList<Rep>) {
    history.clear()
    val now = System.currentTimeMillis()
    val notes = arrayOf("C", "D", "E", "F", "G", "A", "B")
    for (w in 3 downTo 0) {
      val base = now - w * 7 * dayMs
      for (i in 0 until 7) {
        val ms = 850 + i * 280 + w * 120
        history.add(Rep(base - i * 3600_000L, StatsStore.LETTERS, i % 2 == 0, 0, notes[i], ms, i != 5, -1, -1, -1, true))
        history.add(Rep(base - i * 3600_000L - 1000L, StatsStore.FINGER, i % 2 == 0, (i % 5) + 1, notes[i], ms + 200, true, -1, -1, -1, true))
      }
    }
    history.add(Rep(now - 3000, StatsStore.BOTH, true, 2, "C", 1100, true, 45, -1, -1, true))
    history.add(Rep(now - 2000, StatsStore.BOTH, true, 4, "G", 1900, true, 140, -1, -1, true))
    history.add(Rep(now - 1500, StatsStore.RUNS, true, 1, "C", 1300, true, -1, 4200, 86, true))
    history.add(Rep(now - 1000, StatsStore.BLACK, true, 0, "C#", 900, true, -1, -1, -1, true))
    history.add(Rep(now - 500, StatsStore.BLACK, false, 0, "Eb", 2700, true, -1, -1, -1, true))
    history.add(Rep(now - 350, StatsStore.HOLD, true, 2, "D", 1050, true, -1, -1, -1, true))
    history.add(Rep(now - 250, StatsStore.HOLD, false, 4, "G", 1450, false, -1, -1, -1, true))
  }

  private fun layoutRoot(root: View, widthPx: Int, heightPx: Int, clock: org.robolectric.shadows.ShadowLooper) {
    val visBackup = listOf(R.id.pagePractice, R.id.pageProgress, R.id.pageSettings).map {
      val v = root.findViewById<View>(it)
      v to v.visibility
    }
    for (pass in 0 until 3) {
      root.measure(MeasureSpec.makeMeasureSpec(widthPx, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY))
      root.layout(0, 0, widthPx, heightPx)
      clock.idle()
    }
    root.measure(MeasureSpec.makeMeasureSpec(widthPx, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY))
    root.layout(0, 0, widthPx, heightPx)
    for ((v, orig) in visBackup) assertEquals(orig, v.visibility)
  }

  private fun assertNoClipping(view: View, contextLabel: String) {
    if (view.visibility == View.GONE) return
    val emptyText = view is TextView && view.text.isNullOrEmpty() && view !is MaterialButton
    if (!emptyText) {
      assertTrue("$contextLabel: $view has non-positive size (${view.width}x${view.height})", view.width > 0 && view.height > 0)
    }

    if (view is TextView && !view.text.isNullOrEmpty() && view.visibility == View.VISIBLE) {
      val layout = view.layout
      assertNotNull("$contextLabel: missing TextView layout for '${view.text}'", layout)
      layout!!
      for (line in 0 until layout.lineCount) {
        assertEquals("$contextLabel: text ellipsized on '${view.text}'", 0, layout.getEllipsisCount(line))
        val availTextW = view.width - view.compoundPaddingLeft - view.compoundPaddingRight
        assertTrue(
            "$contextLabel: line $line of '${view.text}' (${layout.getLineWidth(line)}px) overflows width (${availTextW}px)",
            layout.getLineWidth(line) <= availTextW + 4f)
      }
      val availTextH = view.height - view.totalPaddingTop - view.totalPaddingBottom
      assertTrue(
          "$contextLabel: '${view.text}' layout height (${layout.height}px) exceeds view text height (${availTextH}px)",
          layout.height <= availTextH + 4)
    }

    if (view is ViewGroup && view.visibility != View.GONE) {
      val scrollsHoriz = view is HorizontalScrollView
      val scrollsVert = view is NestedScrollView || view is ScrollView || view is ListView
      for (i in 0 until view.childCount) {
        val child = view.getChildAt(i)
        if (child.visibility == View.GONE || child is android.widget.Space) continue
        if (!scrollsHoriz) {
          assertTrue(
              "$contextLabel: child $child [${child.left}..${child.right}] exceeds parent width ${view.width}",
              child.left >= -2 && child.right <= view.width + 2)
        }
        if (!scrollsVert) {
          assertTrue(
              "$contextLabel: child $child [${child.top}..${child.bottom}] exceeds parent height ${view.height}",
              child.top >= -2 && child.bottom <= view.height + 2)
        }
        assertNoClipping(child, contextLabel)
      }
    }
  }

  private fun assertSemantics(view: View, minTouchPx: Int, label: String) {
    if (view.visibility != View.VISIBLE) return
    if (view is MaterialButton && view.isClickable) {
      val hasName = !view.text.isNullOrBlank() || !view.contentDescription.isNullOrBlank()
      assertTrue("$label button ${view.id} must have a spoken name", hasName)
      assertTrue(
          "$label button ${view.id} touch height ${view.height}px < ${minTouchPx}px",
          view.height >= minTouchPx - 2)
    }
    if (view.isClickable && view !is ViewGroup && view !is MaterialButton) {
      val hasName = (view is TextView && !view.text.isNullOrBlank()) || !view.contentDescription.isNullOrBlank()
      assertTrue("$label clickable view $view must have a spoken name", hasName)
    }
    if (view is ViewGroup) {
      for (i in 0 until view.childCount) assertSemantics(view.getChildAt(i), minTouchPx, label)
    }
  }
}
