package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.GridView
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers.getField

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

  @Test fun theListOpensAtTheSongInFrontEveryTimeAndASearchBeginsAtItsFirstSong() {
    val catalog = SongCatalog(SongChart.library)
    val heard = mutableListOf<String>()
    val browser = SongBrowser(context, catalog, SongHistory(settings()), { 0 }, true, {}) {}
    browser.onPreview = { song, _ -> heard += song.title }
    val exact = View.MeasureSpec.EXACTLY
    fun lay(width: Int = 720, height: Int = 440) {
      browser.measure(View.MeasureSpec.makeMeasureSpec(width, exact), View.MeasureSpec.makeMeasureSpec(height, exact))
      browser.layout(0, 0, width, height)
      shadowOf(Looper.getMainLooper()).idle()
    }
    fun first() = catalog.songs.indexOf(browser.grid.getItemAtPosition(browser.grid.firstVisiblePosition) as SongChart)
    val ofTitle = catalog.matches("")
    lay()
    for (place in listOf(30, 12, 55, 0)) {
      browser.show(ofTitle[place])
      lay()
      assertEquals(ofTitle[place], first())
      assertTrue(browser.grid.getChildAt(0).isActivated)
      // Nor does it lose its place when it is drawn at another size.
      lay(1080, 660)
      assertEquals(ofTitle[place], first())
      lay()
      assertEquals(ofTitle[place], first())
    }
    browser.show(ofTitle[55])
    lay()
    browser.search.setText("a")
    lay()
    assertTrue(browser.grid.count > 20)
    assertEquals(catalog.matches("a").first(), first())
    // None of that is the player pointing at a song to hear it.
    assertEquals(emptyList<String>(), heard)
    // Whatever stands beside something else in the list is apart from it.
    for (row in listOf(browser.close.parent as ViewGroup, browser.categories.values.first().parent as ViewGroup)) {
      val beside = (0 until row.childCount).map(row::getChildAt)
      for ((one, next) in beside.zipWithNext()) assertTrue(next.left - one.right >= 6)
    }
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

  @Test fun favoritesToggleOrderAndPersistAcrossSongHistoryInstances() {
    val prefs = settings()
    val history = SongHistory(prefs)
    assertTrue(history.favoriteIds.isEmpty())
    assertFalse(history.isFavorite("fur-elise"))

    assertTrue(history.toggleFavorite("fur-elise"))
    assertTrue(history.isFavorite("fur-elise"))
    assertEquals(listOf("fur-elise"), history.favoriteIds)

    assertTrue(history.toggleFavorite("1-ghosts-i"))
    assertEquals(listOf("1-ghosts-i", "fur-elise"), history.favoriteIds)

    val reopened = SongHistory(prefs)
    assertEquals(listOf("1-ghosts-i", "fur-elise"), reopened.favoriteIds)
    assertTrue(reopened.isFavorite("fur-elise"))
    assertTrue(reopened.isFavorite("1-ghosts-i"))

    assertFalse(reopened.toggleFavorite("fur-elise"))
    assertFalse(reopened.isFavorite("fur-elise"))
    assertEquals(listOf("1-ghosts-i"), reopened.favoriteIds)

    val afterRemove = SongHistory(prefs)
    assertEquals(listOf("1-ghosts-i"), afterRemove.favoriteIds)
    assertFalse(afterRemove.toggleFavorite("1-ghosts-i"))
    assertTrue(afterRemove.favoriteIds.isEmpty())
  }

  @Test fun categoryFilterChipsClassifyLibraryCombineWithSearchAndGeneralizeToNewSongs() {
    val catalog = SongCatalog(SongChart.library)
    val history = SongHistory(settings())
    val browser = SongBrowser(context, catalog, history, { 0 }, false, {}) {}
    browser.show(0)
    val grid = browser.grid
    val exact = View.MeasureSpec.EXACTLY
    browser.measure(View.MeasureSpec.makeMeasureSpec(700, exact), View.MeasureSpec.makeMeasureSpec(440, exact))
    browser.layout(0, 0, 700, 440)

    fun shownIds() = (0 until grid.count).map { (grid.getItemAtPosition(it) as SongChart).id }

    // Every piece in the library belongs to at least one discovery category beyond All/Favorites.
    val discovery = SongCategory.entries.filter { it != SongCategory.ALL && it != SongCategory.FAVORITES }
    for (i in SongChart.library.indices) {
      assertTrue("${SongChart.library[i].id} should match at least one category",
        discovery.any { catalog.inCategory(i, it) })
    }

    assertEquals(SongChart.library.size, grid.count)

    browser.categories.getValue(SongCategory.TWO_HANDS).performClick()
    assertEquals(SongCategory.TWO_HANDS, browser.category)
    assertEquals(SongChart.library.filter { it.twoHands }.map { it.id }.toSet(), shownIds().toSet())
    assertTrue("ode-to-joy-two-hands" in shownIds())
    assertTrue("greensleeves-two-hands" in shownIds())

    browser.categories.getValue(SongCategory.STARTER).performClick()
    assertTrue(shownIds().containsAll(listOf("hot-cross-buns", "ode-to-joy", "ode-to-joy-two-hands", "ah-vous-dirai-je-maman", "frere-jacques")))
    assertFalse("fur-elise" in shownIds())
    assertFalse("maple-leaf-rag" in shownIds())

    browser.categories.getValue(SongCategory.CALM).performClick()
    assertTrue(shownIds().containsAll(listOf(
      "gymnopedie-no-1", "wiegenlied-lullaby", "prelude-in-e-minor", "moonlight-sonata-adagio",
      "traumerei", "glasswater", "1-ghosts-i", "morning-prayer", "ases-death", "canon-in-d",
    )))
    assertFalse("fur-elise" in shownIds())
    assertFalse("maple-leaf-rag" in shownIds())
    assertFalse("rondo-alla-turca-march" in shownIds())
    assertFalse("march-of-the-wooden-soldiers" in shownIds())

    browser.categories.getValue(SongCategory.GROOVE_FOLK).performClick()
    assertTrue(shownIds().containsAll(listOf(
      "the-entertainer", "maple-leaf-rag", "greensleeves", "greensleeves-two-hands",
      "jingle-bells", "when-the-saints-go-marching-in", "amazing-grace",
    )))
    assertFalse("fur-elise" in shownIds())
    assertFalse("gymnopedie-no-1" in shownIds())

    browser.categories.getValue(SongCategory.CLASSICAL).performClick()
    assertTrue(shownIds().containsAll(listOf(
      "fur-elise", "ode-to-joy", "ode-to-joy-two-hands", "minuet-in-g",
      "air-on-the-g-string", "prelude-in-e-minor", "gymnopedie-no-1", "canon-in-d",
    )))
    assertFalse("the-entertainer" in shownIds())
    assertFalse("glasswater" in shownIds())
    assertFalse("1-ghosts-i" in shownIds())
    assertFalse("hot-cross-buns" in shownIds())

    browser.categories.getValue(SongCategory.ORIGINALS).performClick()
    assertTrue(shownIds().containsAll(listOf(
      "glasswater", "night-ferry", "lantern-waltz", "switchback",
      "midnight-twelve-bar", "blue-line-boogie", "velvet-bossa", "rain-on-glass", "dusk-engine",
      "13-ghosts-ii", "2-ghosts-i", "1-ghosts-i",
    )))
    assertFalse("fur-elise" in shownIds())

    // Category filter and text search combine cleanly in either order.
    browser.categories.getValue(SongCategory.TWO_HANDS).performClick()
    browser.search.setText("ode")
    assertEquals(listOf("ode-to-joy-two-hands"), shownIds())

    browser.search.setText("chopin")
    browser.categories.getValue(SongCategory.CALM).performClick()
    assertTrue(shownIds().containsAll(listOf(
      "prelude-in-e-minor", "prelude-in-e-minor-two-hands", "prelude-in-a-major", "prelude-in-c-minor",
    )))

    browser.search.setText("ghosts")
    browser.categories.getValue(SongCategory.ORIGINALS).performClick()
    assertEquals(3, grid.count)
    browser.categories.getValue(SongCategory.CLASSICAL).performClick()
    assertEquals(0, grid.count)

    // Future songs added without touching SongChart constructors are classified gracefully.
    val future = listOf(
      SongChart("clair-de-lune", "Clair de Lune", "Claude Debussy", 66, "E D C4"),
      SongChart("rain-on-glass", "Rain on Glass", "Piano Reflex original", 72, "C E G4"),
      SongChart("sakura-sakura", "Sakura", "Traditional", 76, "E E F4"),
      SongChart("midnight-blues", "Midnight Blues", "Piano Reflex original", 80, "C Eb F G"),
      SongChart("bossa-breeze", "Bossa Breeze", "Piano Reflex original", 112, "C E G A"),
      SongChart("wellerman", "Wellerman Shanty", "Traditional", 116, "C D E G"),
      SongChart("habanera", "Habanera", "Georges Bizet", 104, "D C# C B"),
      SongChart("pavane", "Pavane", "Gabriel Fauré", 78, "E F# G A"),
    )
    val futureCatalog = SongCatalog(future)
    assertTrue(futureCatalog.inCategory(0, SongCategory.CALM) && futureCatalog.inCategory(0, SongCategory.CLASSICAL))
    assertTrue(futureCatalog.inCategory(1, SongCategory.CALM) && futureCatalog.inCategory(1, SongCategory.ORIGINALS))
    assertTrue(futureCatalog.inCategory(2, SongCategory.CALM) && futureCatalog.inCategory(2, SongCategory.GROOVE_FOLK))
    assertTrue(futureCatalog.inCategory(3, SongCategory.GROOVE_FOLK) && futureCatalog.inCategory(3, SongCategory.ORIGINALS) && !futureCatalog.inCategory(3, SongCategory.CALM))
    assertTrue(futureCatalog.inCategory(4, SongCategory.GROOVE_FOLK) && futureCatalog.inCategory(4, SongCategory.ORIGINALS))
    assertTrue(futureCatalog.inCategory(5, SongCategory.GROOVE_FOLK) && futureCatalog.inCategory(5, SongCategory.STARTER))
    assertTrue(futureCatalog.inCategory(6, SongCategory.CLASSICAL) && !futureCatalog.inCategory(6, SongCategory.CALM))
    assertTrue(futureCatalog.inCategory(7, SongCategory.CLASSICAL) && futureCatalog.inCategory(7, SongCategory.CALM))
  }

  @Test fun rowFavoriteButtonTogglesWithoutPickingAndSyncsFavoritesFilter() {
    val catalog = SongCatalog(SongChart.library)
    val history = SongHistory(settings())
    val picked = mutableListOf<Int>()
    val browser = SongBrowser(context, catalog, history, { 0 }, false, picked::add) {}
    browser.show(0)
    val grid = browser.grid
    val exact = View.MeasureSpec.EXACTLY
    browser.measure(View.MeasureSpec.makeMeasureSpec(700, exact), View.MeasureSpec.makeMeasureSpec(440, exact))
    browser.layout(0, 0, 700, 440)

    val favChip = browser.categories.getValue(SongCategory.FAVORITES)
    favChip.performClick()
    assertEquals(0, grid.count)
    assertEquals(context.getString(R.string.song_no_favorites), (grid.emptyView as TextView).text.toString())

    browser.categories.getValue(SongCategory.ALL).performClick()
    browser.search.setText("fur elise")
    assertEquals(SongChart.library.count { it.title.startsWith("Für Elise") }, grid.count)
    val eliseRow = grid.adapter.getView(0, null, grid)
    val eliseStar = eliseRow.findViewById<TextView>(R.id.songFavorite)
    assertEquals("\u2606", eliseStar.text.toString())
    assertEquals("Add Für Elise to favorites", eliseStar.contentDescription.toString())

    eliseStar.performClick()
    assertTrue("starring a row must not pick or close the browser", picked.isEmpty())
    assertTrue(history.isFavorite("fur-elise"))
    assertEquals("★ Favorites (1)", favChip.text.toString())

    val eliseRowAfter = grid.adapter.getView(0, null, grid)
    val eliseStarAfter = eliseRowAfter.findViewById<TextView>(R.id.songFavorite)
    assertEquals("\u2605", eliseStarAfter.text.toString())
    assertEquals("Remove Für Elise from favorites", eliseStarAfter.contentDescription.toString())
    assertTrue(eliseRowAfter.contentDescription.toString().contains("Favorite"))

    browser.search.setText("2 ghosts")
    assertEquals(1, grid.count)
    grid.adapter.getView(0, null, grid).findViewById<View>(R.id.songFavorite).performClick()
    assertTrue(picked.isEmpty())
    assertEquals("★ Favorites (2)", favChip.text.toString())

    browser.search.setText("")
    favChip.performClick()
    assertEquals(listOf("2-ghosts-i", "fur-elise"), (0 until grid.count).map { (grid.getItemAtPosition(it) as SongChart).id })

    // Unstarring inside Favorites removes the entry immediately without picking it.
    grid.adapter.getView(0, null, grid).findViewById<View>(R.id.songFavorite).performClick()
    assertTrue(picked.isEmpty())
    assertEquals(listOf("fur-elise"), (0 until grid.count).map { (grid.getItemAtPosition(it) as SongChart).id })

    // Tapping the row itself picks the remaining favorite.
    tap(grid, 0)
    assertEquals(listOf(catalog.indexOf("fur-elise")!!), picked)
  }

  @Test fun myMidiCategoryFiltersImportedSongsAndShowsEmptyHintWhenNoneImported() {
    val builtInCatalog = SongCatalog(SongChart.library)
    val history = SongHistory(settings())
    val browser = SongBrowser(context, builtInCatalog, history, { 0 }, false, {}) {}
    browser.show(0)
    val grid = browser.grid
    val exact = View.MeasureSpec.EXACTLY
    browser.measure(View.MeasureSpec.makeMeasureSpec(700, exact), View.MeasureSpec.makeMeasureSpec(440, exact))
    browser.layout(0, 0, 700, 440)

    val myMidiChip = browser.categories.getValue(SongCategory.MY_MIDI)
    assertEquals(context.getString(R.string.song_category_my_midi), myMidiChip.text.toString())
    myMidiChip.performClick()
    assertEquals(0, grid.count)
    assertEquals(context.getString(R.string.song_no_my_midi), (grid.emptyView as TextView).text.toString())

    val importedSingle = SongChart("user-my-melody-12345678", "My Melody", "Imported MIDI", 104, "C D E F | G4 C4")
    val importedDuet = SongChart("user-my-duet-abcdef01", "My Duet", "Imported MIDI", 96, "C4 G4", "E4 G4")
    val updated = SongCatalog(SongChart.library + listOf(importedSingle, importedDuet))
    browser.updateCatalog(updated)

    assertEquals(context.getString(R.string.song_category_my_midi_count, 2), myMidiChip.text.toString())
    assertEquals(listOf("user-my-duet-abcdef01", "user-my-melody-12345678"),
      (0 until grid.count).map { (grid.getItemAtPosition(it) as SongChart).id })

    // Combines cleanly with search and Two hands category.
    browser.search.setText("duet")
    assertEquals(listOf("user-my-duet-abcdef01"),
      (0 until grid.count).map { (grid.getItemAtPosition(it) as SongChart).id })
    browser.search.setText("")
    browser.categories.getValue(SongCategory.TWO_HANDS).performClick()
    val twoHandIds = (0 until grid.count).map { (grid.getItemAtPosition(it) as SongChart).id }
    assertTrue("user-my-duet-abcdef01" in twoHandIds)
    assertFalse("user-my-melody-12345678" in twoHandIds)
  }

  @Test fun rowPreviewActionHoverSelectionAndScrollNotifyCallbacksWithoutPicking() {
    val songs = (0 until 1000).map { i ->
      SongChart("piece-$i", "Adagio %04d".format(i), "Chopin", 90, "unparsed")
    }
    val catalog = SongCatalog(songs)
    val history = SongHistory(settings())
    val picked = mutableListOf<Int>()
    val previews = mutableListOf<Pair<String, Boolean>>()
    val hoverExits = mutableListOf<String>()
    var stops = 0
    val browser = SongBrowser(context, catalog, history, { 0 }, false, picked::add) { stops++ }.apply {
      onPreview = { song, immediate -> previews += song.id to immediate }
      onPreviewHoverExit = { song -> hoverExits += song.id }
      onPreviewStop = { stops++ }
    }
    browser.show(0)
    val exact = View.MeasureSpec.EXACTLY
    browser.measure(View.MeasureSpec.makeMeasureSpec(700, exact), View.MeasureSpec.makeMeasureSpec(440, exact))
    browser.layout(0, 0, 700, 440)
    shadowOf(Looper.getMainLooper()).idle()

    val grid = browser.grid
    assertTrue(picked.isEmpty())
    assertTrue(previews.isEmpty())
    assertEquals(0, stops)

    val row0 = grid.adapter.getView(0, null, grid)
    val hearBtn = row0.findViewById<TextView>(R.id.songPreview)
    assertEquals(context.getString(R.string.song_preview), hearBtn.text.toString())
    assertEquals(context.getString(R.string.song_preview_desc, "Adagio 0000"), hearBtn.contentDescription.toString())

    hearBtn.performClick()
    assertTrue(picked.isEmpty())
    assertEquals(listOf("piece-0" to true), previews)

    browser.setPreviewing("piece-0")
    val row0Active = grid.adapter.getView(0, null, grid)
    val stopBtn = row0Active.findViewById<TextView>(R.id.songPreview)
    assertTrue(stopBtn.isSelected)
    assertEquals(context.getString(R.string.song_stop_short), stopBtn.text.toString())
    assertEquals(context.getString(R.string.song_preview_stop, "Adagio 0000"), stopBtn.contentDescription.toString())

    browser.setPreviewing(null)
    val row0Cleared = grid.adapter.getView(0, null, grid)
    assertFalse(row0Cleared.findViewById<View>(R.id.songPreview).isSelected)
    assertEquals(context.getString(R.string.song_preview), row0Cleared.findViewById<TextView>(R.id.songPreview).text.toString())

    val row1 = grid.adapter.getView(1, null, grid)
    val enter = MotionEvent.obtain(0, 0, MotionEvent.ACTION_HOVER_ENTER, 8f, 8f, 0)
    row1.onHoverEvent(enter)
    enter.recycle()
    val exit = MotionEvent.obtain(0, 0, MotionEvent.ACTION_HOVER_EXIT, 8f, 8f, 0)
    row1.onHoverEvent(exit)
    exit.recycle()
    assertEquals(listOf("piece-0" to true, "piece-1" to false), previews)
    assertEquals(listOf("piece-1"), hoverExits)

    val row2 = grid.adapter.getView(2, null, grid)
    grid.onItemSelectedListener!!.onItemSelected(grid, row2, 2, 2L)
    assertEquals(listOf("piece-0" to true, "piece-1" to false, "piece-2" to false), previews)
    // Android AdapterView fires onNothingSelected during touch-mode layout passes; it must not cancel a preview.
    grid.onItemSelectedListener!!.onNothingSelected(grid)
    assertEquals(0, stops)

    val scroller = getField<AbsListView.OnScrollListener>(grid, "mOnScrollListener")
    scroller.onScrollStateChanged(grid, AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL)
    assertEquals(1, stops)
    // Hover while scrolling is ignored until scroll goes idle.
    val row3 = grid.adapter.getView(3, null, grid)
    val enterWhileScrolling = MotionEvent.obtain(0, 0, MotionEvent.ACTION_HOVER_ENTER, 8f, 8f, 0)
    row3.onHoverEvent(enterWhileScrolling)
    enterWhileScrolling.recycle()
    assertEquals(3, previews.size)

    scroller.onScrollStateChanged(grid, AbsListView.OnScrollListener.SCROLL_STATE_IDLE)
    scroller.onScroll(grid, 0, 5, 1000)
    assertEquals(1, stops)
    scroller.onScroll(grid, 1, 5, 1000)
    assertEquals(2, stops)

    browser.search.setText("Adagio 0001")
    assertEquals(3, stops)

    assertThrows(IllegalArgumentException::class.java) { songs.last().notes }
  }
}
