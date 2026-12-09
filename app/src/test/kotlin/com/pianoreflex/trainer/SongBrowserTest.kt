package com.pianoreflex.trainer

import android.content.Context
import android.view.View
import android.widget.GridView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SongBrowserTest {
  private val context get() = RuntimeEnvironment.getApplication()
  private fun settings() = context.getSharedPreferences("songs", Context.MODE_PRIVATE)
  private fun tap(grid: GridView, row: Int) = grid.performItemClick(null, row, grid.adapter.getItemId(row))

  @Test fun aThousandArrangementsCanBeSearchedSelectedAndBrowsedWithoutOpeningTheirScores() {
    // An invalid score makes accidental parsing while building or showing the index fail this test.
    val songs = (0 until 1000).map { i ->
      val title = when (i) { 90, 999 -> "Étude"; in 0..499 -> "Adagio $i"; else -> "Valse $i" }
      SongChart("piece-$i", title, if (i % 2 == 0) "Chopin" else "Dvořák", 90, "unparsed")
    }
    val catalog = SongCatalog(songs)
    val history = SongHistory(settings())
    history.remember("piece-90")
    history.remember("piece-999")
    val picked = mutableListOf<Int>()
    val browser = SongBrowser(context, catalog, history, { if (it.id == "piece-999") 2 else 0 }, false, picked::add) {}
    browser.show(999)
    val grid = browser.grid
    val exact = View.MeasureSpec.EXACTLY
    browser.measure(View.MeasureSpec.makeMeasureSpec(700, exact), View.MeasureSpec.makeMeasureSpec(440, exact))
    browser.layout(0, 0, 700, 440)
    assertEquals(1000, grid.count)
    assertTrue(grid.childCount in 1..20)
    browser.search.setText("DVORAK etude")
    assertEquals(1, grid.count)
    val rowView = grid.adapter.getView(0, null, grid)
    assertTrue(rowView.contentDescription.toString().contains("2 stars"))
    for (action in listOf(android.view.MotionEvent.ACTION_HOVER_ENTER, android.view.MotionEvent.ACTION_HOVER_EXIT)) {
      val event = android.view.MotionEvent.obtain(0, 0, action, 4f, 4f, 0)
      rowView.onHoverEvent(event)
      event.recycle()
      assertEquals(action == android.view.MotionEvent.ACTION_HOVER_ENTER, rowView.isHovered)
    }
    tap(grid, 0)
    assertEquals(listOf(999), picked)
    browser.search.setText("etude")
    assertEquals(2, grid.count)
    for (row in 0 until grid.count) tap(grid, row)
    assertEquals(listOf(999, 90, 999), picked)
    browser.search.setText("no such piece")
    assertEquals(0, grid.count)
    browser.recent.performClick()
    assertEquals(listOf(999, 90), (0 until grid.count).map { grid.adapter.getItemId(it).toInt() })
    browser.alphabet.performClick()
    assertEquals(listOf("All", "A", "E", "V"), (0 until grid.count).map { grid.getItemAtPosition(it) })
    tap(grid, 3)
    assertEquals(499, grid.count)
    grid.measure(View.MeasureSpec.makeMeasureSpec(680, exact), View.MeasureSpec.makeMeasureSpec(270, exact))
    grid.layout(0, 0, 680, 270)
    assertTrue((grid.getItemAtPosition(grid.firstVisiblePosition) as SongChart).title.startsWith("Valse"))
    browser.alphabet.performClick()
    tap(grid, 0)
    assertEquals(1000, grid.count)
    assertThrows(IllegalArgumentException::class.java) { songs.last().notes }
  }

  @Test fun anUpgradePreservesTitleBasedBestsStarsAndRecentAcrossRenamesAndDuplicateTitles() {
    val prefs = settings()
    prefs.edit()
      .putString("best/Für Elise/FULL", "17/16")
      .putString("best/Für Elise/PRACTICE@90", "16/15/t")
      .putInt("stars/Für Elise/STEP@50", 3)
      .putString("last", "Für Elise")
      .commit()
    val history = SongHistory(prefs)
    val originals = listOf(
      SongChart("fur-elise", "Bagatelle", "Beethoven", 90, "C8"),
      SongChart("bagatelle-2", "Bagatelle", "Beethoven", 90, "D8"))
    assertEquals(listOf(originals.first().id), history.recentIds)
    assertEquals("17/16", prefs.getString("best/fur-elise/FULL", null))
    assertEquals("16/15/t", prefs.getString("best/fur-elise/PRACTICE@90", null))
    assertEquals(3, prefs.getInt("stars/fur-elise/STEP@50", 0))
    assertEquals(0, prefs.getInt("stars/bagatelle-2/STEP@50", 0))
    prefs.edit().putString("best/fur-elise/FULL", "19/19/t").commit()
    history.remember(originals.last().id)
    history.remember(originals.first().id)
    val reopened = SongHistory(prefs)
    assertEquals(originals.map { it.id }, reopened.recentIds)
    assertEquals("19/19/t", prefs.getString("best/fur-elise/FULL", null))
    repeat(12) { reopened.remember("extra-$it") }
    assertEquals((11 downTo 4).map { "extra-$it" }, reopened.recentIds)
  }
}
