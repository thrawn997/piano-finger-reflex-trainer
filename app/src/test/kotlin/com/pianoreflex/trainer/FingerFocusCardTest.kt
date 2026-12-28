package com.pianoreflex.trainer

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FingerFocusCardTest {
  @Test fun selectsAFingerAndLeavesNormalRoundLengthAlone() {
    roomQuestionAnswered()
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val a = controller.get()
    a.roundLength = -60
    a.nav.selectedItemId = R.id.nav_progress
    a.findViewById<ViewGroup>(R.id.focusLeft).getChildAt(3).performClick()
    val summary = a.findViewById<TextView>(R.id.focusSummary).text.toString()
    assertTrue(summary, summary.contains("Left") && summary.contains("Ring"))
    a.findViewById<View>(R.id.btnFocus).performClick()
    assertEquals(R.id.nav_practice, a.currentPage)
    assertEquals(20, a.activeLength())
    assertFalse(a.isSprint())
    assertTrue(a.practice.running)
    assertEquals(StatsStore.FINGER, a.mode())
    a.findViewById<View>(R.id.btnStart).performClick()
    assertEquals(-60, a.activeLength())
    assertTrue(a.isSprint())
    controller.pause().stop().destroy()
  }
}
