package com.pianoreflex.trainer

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.MotionEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import java.text.Normalizer
import java.util.Locale
import kotlin.math.roundToInt

/** Browsing categories and moods shown as filter chips in [SongBrowser]. */
internal enum class SongCategory(val label: Int) {
  ALL(R.string.song_category_all),
  FAVORITES(R.string.song_category_favorites),
  MY_MIDI(R.string.song_category_my_midi),
  TWO_HANDS(R.string.song_two_hands),
  STARTER(R.string.song_category_starter),
  CALM(R.string.song_category_calm),
  GROOVE_FOLK(R.string.song_category_groove_folk),
  CLASSICAL(R.string.song_category_classical),
  ORIGINALS(R.string.song_category_originals),
  BEGINNER(R.string.song_beginner), INTERMEDIATE(R.string.song_intermediate), ADVANCED(R.string.song_advanced),
}

/** One metadata index serves the spatial and Android pickers. Results carry the original catalog index. */
internal class SongCatalog(val songs: List<SongChart>, val keys: IntRange? = null) {
  private val whitespace = Regex("\\s+")
  private val accents = Regex("\\p{M}+")
  private val wordBoundary = Regex("[^a-z0-9]+")
  private fun fold(s: String) = accents.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
  private fun tokens(s: String) = s.split(wordBoundary).filterTo(HashSet()) { it.isNotEmpty() }
  private val titles = songs.map { fold(it.title) }
  private val composers = songs.map { fold(it.composer) }
  private val searchable = songs.indices.map {
    titles[it] + " " + composers[it] + if (songs[it].twoHands) " two hands" else ""
  }
  // Show a piece's three versions in playing order when browsing alphabetically.
  private val alphabetical = songs.indices.sortedWith(compareBy(
    { if (songs[it].level == null) titles[it] else titles[it].substringBeforeLast(" · ") },
    { songs[it].level?.ordinal }, { searchable[it] }, { songs[it].id }))
  private val byId = songs.indices.associateBy { songs[it].id }
  // Lazily populated only if the player filters by Starter so opening the catalog never parses scores.
  private val fiveFinger = arrayOfNulls<Boolean>(songs.size)

  fun indexOf(id: String): Int? = byId[id]

  private fun isFiveFinger(index: Int): Boolean =
    fiveFinger[index] ?: runCatching { songs[index].fiveFinger }.getOrDefault(false).also { fiveFinger[index] = it }

  fun inCategory(index: Int, category: SongCategory, favoriteIds: Set<String> = emptySet()): Boolean {
    if (category == SongCategory.ALL) return true
    val song = songs[index]
    return when (category) {
      SongCategory.ALL -> true
      SongCategory.FAVORITES -> song.id in favoriteIds
      SongCategory.MY_MIDI -> isUserMidi(song, composers[index])
      SongCategory.TWO_HANDS -> song.twoHands
      SongCategory.BEGINNER -> song.level == StudyLevel.BEGINNER
      SongCategory.INTERMEDIATE -> song.level == StudyLevel.INTERMEDIATE
      SongCategory.ADVANCED -> song.level == StudyLevel.ADVANCED
      SongCategory.STARTER -> song.id in STARTER_IDS || isFiveFinger(index)
      SongCategory.CALM -> isCalm(song, titles[index], composers[index], song.id)
      SongCategory.GROOVE_FOLK -> isGrooveOrFolk(song, titles[index], composers[index], song.id)
      SongCategory.CLASSICAL -> isClassical(composers[index])
      SongCategory.ORIGINALS -> isOriginalOrModern(titles[index], composers[index])
    }
  }

  private fun isUserMidi(song: SongChart, composer: String): Boolean =
    song.id.startsWith("user-") || composer == "imported midi"

  private fun isCalm(song: SongChart, title: String, composer: String, id: String): Boolean {
    val words = tokens("$title $id")
    if (words.any { it in UPBEAT_WORDS }) return false
    val slow = if (song.meter == SongMeter.JIG) song.bpm <= 68 else song.bpm <= 84
    if (slow) return true
    val composerWords = tokens(composer)
    if (song.bpm <= 96 && (composerWords.any { it in CALM_COMPOSERS } || "nine inch nails" in composer)) return true
    return words.any { it in CALM_WORDS } || CALM_PHRASES.any { it in title }
  }

  private fun isGrooveOrFolk(song: SongChart, title: String, composer: String, id: String): Boolean {
    if (song.meter == SongMeter.JIG) return true
    val composerWords = tokens(composer)
    if (composerWords.any { it in GROOVE_FOLK_COMPOSERS }) return true
    val words = tokens("$title $id")
    return words.any { it in GROOVE_FOLK_WORDS } || GROOVE_FOLK_PHRASES.any { it in title }
  }

  private fun isClassical(composer: String): Boolean {
    val composerWords = tokens(composer)
    return composerWords.any { it in CLASSICAL_COMPOSERS }
  }

  private fun isOriginalOrModern(title: String, composer: String): Boolean {
    if ("piano reflex" in composer || "nine inch nails" in composer || "cc by" in composer) return true
    val composerWords = tokens(composer)
    if ("original" in composerWords || "reznor" in composerWords) return true
    return "ghosts" in tokens(title)
  }

  fun matches(
    query: String,
    recent: List<String>? = null,
    category: SongCategory = SongCategory.ALL,
    favorites: List<String> = emptyList(),
  ): List<Int> {
    val order = when {
      recent != null -> recent.mapNotNull(byId::get)
      category == SongCategory.FAVORITES -> favorites.mapNotNull(byId::get)
      else -> alphabetical
    }
    val favoriteSet = if (category == SongCategory.FAVORITES && recent != null) favorites.toHashSet() else emptySet()
    val filtered = when {
      category == SongCategory.ALL -> order
      category == SongCategory.FAVORITES && recent == null -> order
      else -> order.filter { inCategory(it, category, favoriteSet) }
    }
    val terms = fold(query).trim().split(whitespace).filter { it.isNotEmpty() }
    return if (terms.isEmpty()) filtered else filtered.filter { i -> terms.all { it in searchable[i] } }
  }

  fun initial(index: Int) = titles[index].firstOrNull()?.takeIf { it.isLetter() }?.uppercase() ?: "#"

  companion object {
    private val STARTER_IDS = setOf(
      "hot-cross-buns", "mary-had-a-little-lamb", "au-clair-de-la-lune", "ode-to-joy",
      "hanschen-klein-lightly-row", "jingle-bells", "largo-new-world-symphony", "ah-vous-dirai-je-maman",
      "frere-jacques", "when-the-saints-go-marching-in",
      "ode-to-joy-two-hands", "ah-vous-dirai-je-maman-two-hands", "frere-jacques-two-hands",
    )
    private val UPBEAT_WORDS = setOf(
      "rag", "boogie", "march", "jig", "reel", "hornpipe", "polka", "tarantella",
      "blues", "shanty", "cancan", "galop", "gallop", "toccata", "scherzo",
      "allegro", "presto", "vivace", "swing", "bossa", "samba", "tango",
      "habanera", "switchback", "entertainer",
    )
    private val CALM_COMPOSERS = setOf("satie", "debussy", "faure")
    private val CALM_WORDS = setOf(
      "adagio", "largo", "lento", "andante", "nocturne", "lullaby", "wiegenlied",
      "berceuse", "moonlight", "traumerei", "reverie", "gymnopedie", "gnossienne",
      "pavane", "sicilienne", "prayer", "elegy", "elegie", "consolation",
      "barcarolle", "glasswater", "ghosts", "serenade", "sakura", "scarborough",
    )
    private val CALM_PHRASES = setOf(
      "clair de lune", "rain on glass", "canon in d", "air on the g",
      "bist du bei mir", "old french song", "amazing grace", "ave maria",
    )
    private val GROOVE_FOLK_COMPOSERS = setOf(
      "traditional", "folk", "joplin", "pierpont", "spiritual", "foster",
      "shanty", "celtic", "irish", "scottish", "japanese", "english",
      "american", "carol", "hymn", "ragtime", "jazz", "blues",
    )
    private val GROOVE_FOLK_WORDS = setOf(
      "rag", "blues", "boogie", "bossa", "samba", "swing", "jazz", "groove",
      "funk", "stride", "shanty", "folk", "jig", "reel", "ballad", "sakura",
      "scarborough", "greensleeves", "saints", "noel", "wenceslas", "jingle",
      "entertainer", "carol", "hymn", "spiritual",
    )
    private val GROOVE_FOLK_PHRASES = setOf(
      "amazing grace", "auld lang", "danny boy", "house of the rising",
      "la bamba", "shenandoah", "oh susanna",
    )
    private val CLASSICAL_COMPOSERS = setOf(
      "bach", "petzold", "mozart", "beethoven", "chopin", "satie", "brahms",
      "schumann", "tchaikovsky", "grieg", "schubert", "burgmuller", "pachelbel",
      "debussy", "faure", "bizet", "dvorak", "vivaldi", "handel", "haydn",
      "liszt", "mendelssohn", "rachmaninoff", "rachmaninov", "ravel", "scarlatti",
      "saens", "verdi", "rossini", "offenbach", "strauss", "elgar", "holst",
      "sibelius", "purcell", "clementi", "diabelli", "czerny", "kuhlau",
      "mussorgsky", "rimsky", "prokofiev", "shostakovich", "bartok", "albeniz",
      "granados", "tarrega", "paganini", "boccherini", "telemann", "couperin",
      "rameau", "gluck", "wagner", "mahler", "bruckner", "franck", "massenet",
      "puccini", "borodin", "scriabin", "kabalevsky", "khachaturian",
    )
  }
}

internal class SongBrowser(
  context: Context, private var catalog: SongCatalog, private val history: SongHistory,
  private val stars: (SongChart) -> Int, private val spatial: Boolean,
  private val pick: (Int) -> Unit, private val back: () -> Unit
) : LinearLayout(context) {
  /** Called after a row's favorite star toggles so host UIs can refresh and log the change. */
  var onFavorite: ((SongChart, Boolean) -> Unit)? = null
  /** Called when a row is hovered, selected, or has Hear tapped (`immediate = true`). */
  var onPreview: ((SongChart, Boolean) -> Unit)? = null
  /** Called when a pointer leaves a row before a hover preview has begun. */
  var onPreviewHoverExit: ((SongChart) -> Unit)? = null
  /** Called when scrolling, choosing, closing, or filtering should stop any row preview. */
  var onPreviewStop: (() -> Unit)? = null
  private var previewingId: String? = null
  private var scrollTop = -1
  private var scrolling = false
  private var ignoredSelection = -1
  private var unit = resources.displayMetrics.density
  private val medium = Look.medium(context)
  private val semibold = Look.semibold(context)
  private var selected = -1
  private var recentOnly = false
  private var jumping = false
  private var section: String? = null
  var category = SongCategory.ALL
    private set
  private var shownAt = -SongDeck.PAGE_GUARD_MS
  private var results = emptyList<Int>()
  private var letters = emptyList<String>()
  private val entries = object : BaseAdapter() {
    override fun getCount() = if (jumping) letters.size else results.size
    override fun getItem(position: Int): Any = if (jumping) letters[position] else catalog.songs[results[position]]
    override fun getItemId(position: Int) = if (jumping) position.toLong() else results[position].toLong()
    override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
      val row = recycled as? Entry ?: Entry()
      if (jumping) row.bindLetter(letters[position]) else row.bindSong(results[position])
      return row
    }
  }

  val search = EditText(context).apply {
    setSingleLine(true)
    inputType = InputType.TYPE_CLASS_TEXT
    imeOptions = EditorInfo.IME_ACTION_SEARCH
    setHint(R.string.song_search)
    typeface = medium
    setTextColor(Color.WHITE)
    setHintTextColor(Look.SOFT)
  }
  private val toolbar = LinearLayout(context)
  val recent = action(R.string.song_recent) {
    if (spatial) shownAt = SystemClock.elapsedRealtime()
    recentOnly = !recentOnly
    if (recentOnly) category = SongCategory.ALL
    jumping = false
    section = null
    search.setText("")
    refresh()
  }
  val alphabet = action(R.string.song_alphabet) {
    hideKeyboard()
    if (spatial) shownAt = SystemClock.elapsedRealtime()
    val open = !jumping
    recentOnly = false
    search.setText("")
    jumping = open
    refresh()
  }
  val close = action(R.string.song_list_back) { onPreviewStop?.invoke(); hideKeyboard(); back() }
  private val filterRow = LinearLayout(context).apply { orientation = HORIZONTAL }
  private val filterBar = HorizontalScrollView(context).apply {
    // The last kind that fits is cut off by the edge, which says that there are more.
    isHorizontalScrollBarEnabled = false
    addView(filterRow, FrameLayout.LayoutParams(-2, -2))
  }
  val categories: Map<SongCategory, Button> = SongCategory.entries.associateWith { chip(it) }
  val grid = GridView(context).apply {
    isVerticalScrollBarEnabled = true
    stretchMode = GridView.STRETCH_COLUMN_WIDTH
    setDrawSelectorOnTop(true)
    adapter = entries
    setOnItemClickListener { _, _, position, _ ->
      if (takeTap()) {
        if (jumping) {
          val choice = letters.getOrNull(position) ?: return@setOnItemClickListener
          section = choice.takeUnless { position == 0 }
          jumping = false
          if (spatial) shownAt = SystemClock.elapsedRealtime()
          refresh()
        } else {
          onPreviewStop?.invoke()
          hideKeyboard()
          results.getOrNull(position)?.let(pick)
        }
      }
    }
    setOnScrollListener(object : AbsListView.OnScrollListener {
      override fun onScrollStateChanged(view: AbsListView?, scrollState: Int) {
        scrolling = scrollState != AbsListView.OnScrollListener.SCROLL_STATE_IDLE
        if (scrolling) onPreviewStop?.invoke()
      }
      override fun onScroll(view: AbsListView?, firstVisibleItem: Int, visibleItemCount: Int, totalItemCount: Int) {
        val moved = scrollTop >= 0 && firstVisibleItem != scrollTop
        scrollTop = firstVisibleItem
        if (moved) onPreviewStop?.invoke()
      }
    })
    onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
      override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
        if (position == ignoredSelection) {
          ignoredSelection = -1
          return
        }
        if (!jumping && !scrolling) {
          results.getOrNull(position)?.let { onPreview?.invoke(catalog.songs[it], false) }
        }
      }
      override fun onNothingSelected(parent: AdapterView<*>?) {}
    }
  }
  private val empty = TextView(context).apply {
    typeface = medium
    setTextColor(Look.SOFT)
    gravity = Gravity.CENTER
    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
  }

  init {
    id = R.id.songBrowser
    orientation = VERTICAL
    isFocusableInTouchMode = true
    // Over the piano there is room for all of the upper row, and the songs get what is left.
    if (spatial) toolbar.addView(search, LayoutParams(0, -2, 2.9f)) else addView(search, LayoutParams(-1, -2))
    addView(toolbar, LayoutParams(-1, -2))
    for (button in listOf(recent, alphabet, close)) toolbar.addView(button, LayoutParams(0, -2, 1f))
    addView(filterBar, LayoutParams(-1, -2))
    for (cat in SongCategory.entries) filterRow.addView(categories.getValue(cat), LayoutParams(-2, -2))
    addView(FrameLayout(context).apply {
      addView(grid, FrameLayout.LayoutParams(-1, -1))
      addView(empty, FrameLayout.LayoutParams(-1, -1))
    }, LayoutParams(-1, 0, 1f))
    grid.emptyView = empty
    search.doAfterTextChanged {
      jumping = false
      section = null
      if (!it.isNullOrBlank()) recentOnly = false
      refresh()
    }
    search.setOnEditorActionListener { _, id, _ ->
      if (id == EditorInfo.IME_ACTION_SEARCH) { hideKeyboard(); grid.requestFocus(); true } else false
    }
    requestFocus()
  }

  fun setPreviewing(songId: String?) {
    if (previewingId == songId) return
    previewingId = songId
    entries.notifyDataSetChanged()
  }

  /** Shows the songs from [position] on, without that song being heard. */
  private fun selectQuietly(position: Int) {
    // A grid that is told of other songs while it shows some stays at the place it was at, whatever it is told to select.
    // So it starts over, for which it selects the first by itself.
    ignoredSelection = 0
    grid.adapter = entries
    ignoredSelection = position
    grid.setSelection(position)
    grid.post { if (ignoredSelection == position) ignoredSelection = -1 }
  }

  fun show(chosen: Int) {
    selected = chosen
    recentOnly = false
    jumping = false
    section = null
    category = SongCategory.ALL
    previewingId = null
    scrollTop = -1
    if (search.text.isNullOrEmpty()) refresh(resetScroll = false) else search.setText("")
    selectQuietly(results.indexOf(chosen).coerceAtLeast(0))
    filterBar.scrollTo(0, 0)
    requestFocus()
    shownAt = if (spatial) SystemClock.elapsedRealtime() else -SongDeck.PAGE_GUARD_MS
  }

  fun updateCatalog(updated: SongCatalog) {
    if (catalog === updated) return
    catalog = updated
    if (selected !in catalog.songs.indices) selected = 0
    refresh(resetScroll = false)
  }

  fun selectCategory(choice: SongCategory) {
    hideKeyboard()
    recentOnly = false
    jumping = false
    section = null
    category = choice
    refresh()
  }

  fun hideKeyboard() {
    if (search.hasFocus()) {
      context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
      requestFocus()
    }
  }

  private fun refresh(resetScroll: Boolean = true) {
    if (resetScroll) {
      onPreviewStop?.invoke()
      scrollTop = -1
    }
    val favoriteIds = history.favoriteIds
    val activeCategory = if (recentOnly) SongCategory.ALL else category
    val matches = catalog.matches(
      query = search.text.toString(),
      recent = if (recentOnly) history.recentIds else null,
      category = activeCategory,
      favorites = favoriteIds,
    )
    val letter = section
    results = if (letter == null || jumping) matches else matches.filter { catalog.initial(it) == letter }
    letters = if (jumping) listOf(context.getString(R.string.song_all_letters)) + matches.map(catalog::initial).distinct() else emptyList()
    grid.numColumns = if (jumping) 5 else 1
    recent.isEnabled = history.recentIds.any { catalog.indexOf(it) != null }
    recent.isSelected = recentOnly
    recent.setText(if (recentOnly) R.string.song_all else R.string.song_recent)
    alphabet.isSelected = jumping || letter != null
    alphabet.text = if (letter == null) context.getString(R.string.song_alphabet) else context.getString(R.string.song_letter, letter)
    val favCount = favoriteIds.count { catalog.indexOf(it) != null }
    val midiCount = catalog.songs.indices.count { catalog.inCategory(it, SongCategory.MY_MIDI) }
    for ((cat, button) in categories) {
      val active = !recentOnly && cat == category
      button.isSelected = active
      if (cat == SongCategory.ALL) {
        button.text = catalog.keys?.let { context.getString(R.string.song_category_fitting, it.last - it.first + 1) }
          ?: context.getString(R.string.song_category_all)
      } else if (cat == SongCategory.FAVORITES) {
        button.text = if (favCount > 0) context.getString(R.string.song_category_favorites_count, favCount)
        else context.getString(R.string.song_category_favorites)
      } else if (cat == SongCategory.MY_MIDI) {
        button.text = if (midiCount > 0) context.getString(R.string.song_category_my_midi_count, midiCount)
        else context.getString(R.string.song_category_my_midi)
      }
    }
    empty.setText(when {
      activeCategory == SongCategory.FAVORITES && favCount == 0 && search.text.isNullOrBlank() -> R.string.song_no_favorites
      activeCategory == SongCategory.MY_MIDI && midiCount == 0 && search.text.isNullOrBlank() -> R.string.song_no_my_midi
      else -> R.string.song_no_results
    })
    if (!resetScroll && previewingId != null && (jumping || results.none { catalog.songs[it].id == previewingId })) {
      onPreviewStop?.invoke()
    }
    entries.notifyDataSetChanged()
    if (resetScroll) selectQuietly(0)
  }

  private fun action(label: Int, click: () -> Unit) = Button(context).apply {
    setText(label)
    isAllCaps = false
    typeface = semibold
    stateListAnimator = null
    setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(OUT_OF_USE, Color.WHITE)))
    setOnClickListener { if (takeTap()) click() }
  }

  private fun chip(cat: SongCategory) = Button(context).apply {
    setText(cat.label)
    isAllCaps = false
    typeface = semibold
    stateListAnimator = null
    maxLines = 1
    setTextColor(Color.WHITE)
    setOnClickListener { if (takeTap()) selectCategory(cat) }
  }

  private fun takeTap(): Boolean {
    if (!spatial) return true
    val taps = PanelTaps.of(context)
    if (SystemClock.elapsedRealtime() - shownAt < SongDeck.PAGE_GUARD_MS || taps.stray(this)) return false
    taps.taken(this)
    return true
  }

  private fun px(n: Int) = (n * unit).roundToInt()
  private fun type(view: TextView, size: Int) =
    view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * unit * resources.configuration.fontScale)

  private var measuredUnit = -1f
  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val width = MeasureSpec.getSize(widthMeasureSpec)
    unit = if (spatial && width > 0) width / W else resources.displayMetrics.density
    if (measuredUnit != unit) {
      measuredUnit = unit
      // What is drawn is as large as the panel it is on, and is drawn anew when that is another size.
      background = outline(Look.EDGE, Look.FIELD, ROUND)
      search.background = states(BUTTON_ROUND)
      for (button in listOf(recent, alphabet, close) + categories.values) button.background = states(BUTTON_ROUND)
      val side = px(if (spatial) 12 else 10)
      setPadding(side, side, side, px(if (spatial) 10 else 8))
      val gap = px(7)
      // A grid whose spacing changes goes back to its top.
      val first = if (grid.childCount > 0) grid.firstVisiblePosition else 0
      grid.verticalSpacing = gap
      grid.horizontalSpacing = gap
      if (first > 0) selectQuietly(first)
      grid.selector = StateListDrawable().apply {
        for (state in TOUCHED) addState(intArrayOf(state), outline(Color.WHITE, Color.TRANSPARENT, ROW_ROUND, 3))
        addState(intArrayOf(), android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
      }
      search.minHeight = px(if (spatial) 54 else 46)
      search.setPadding(px(20), 0, px(12), 0)
      type(search, if (spatial) 21 else 17)
      (search.layoutParams as LayoutParams).let { if (spatial) it.rightMargin = gap else it.bottomMargin = gap }
      type(empty, if (spatial) 21 else 16)
      toolbar.setPadding(0, 0, 0, gap)
      for (button in listOf(recent, alphabet, close)) {
        type(button, if (spatial) 20 else 16)
        button.minHeight = px(if (spatial) 54 else 46)
        button.minimumHeight = button.minHeight
        button.setPadding(px(4), 0, px(4), 0)
        val params = button.layoutParams as LayoutParams
        params.rightMargin = if (button === close) 0 else gap
      }
      filterBar.setPadding(0, 0, 0, gap)
      val cats = SongCategory.entries
      for ((idx, cat) in cats.withIndex()) {
        val button = categories.getValue(cat)
        type(button, if (spatial) 18 else 14)
        button.minHeight = px(if (spatial) 48 else 40)
        button.minimumHeight = button.minHeight
        button.minWidth = px(if (spatial) 64 else 52)
        button.minimumWidth = button.minWidth
        button.setPadding(px(if (spatial) 17 else 14), 0, px(if (spatial) 17 else 14), 0)
        val params = button.layoutParams as LayoutParams
        params.rightMargin = if (idx == cats.lastIndex) 0 else gap
      }
    }
    val height = if (!spatial && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) {
      val limit = MeasureSpec.getSize(heightMeasureSpec)
      val desired = px(420)
      MeasureSpec.makeMeasureSpec(if (limit > 0) minOf(desired, limit) else desired, MeasureSpec.EXACTLY)
    } else heightMeasureSpec
    super.onMeasure(widthMeasureSpec, height)
  }

  private fun outline(edge: Int, fill: Int, radius: Int, width: Int = 2) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = px(radius).toFloat()
    setStroke(px(width).coerceAtLeast(1), edge)
  }

  /** Something to press, as it is everywhere in the studio: its edge turns white under the pointer, and gold when it is chosen. */
  private fun states(radius: Int) = StateListDrawable().apply {
    addState(intArrayOf(-android.R.attr.state_enabled), outline(OUT_OF_USE, Look.FIELD, radius))
    for (state in TOUCHED) addState(intArrayOf(state), outline(Color.WHITE, TOUCHED_FILL, radius, 3))
    addState(intArrayOf(android.R.attr.state_activated), outline(Look.GOLD, CHOSEN_FILL, radius, 3))
    addState(intArrayOf(android.R.attr.state_selected), outline(Look.GOLD, CHOSEN_FILL, radius))
    addState(intArrayOf(), outline(Look.EDGE, Look.RAISED, radius))
  }

  /** The lake of a song, small, at the left end of its row. */
  private class Cover(context: Context) : View(context) {
    private val shape = Path()
    var song: String? = null
      set(value) {
        if (field == value) return
        field = value
        invalidate()
      }

    override fun onDraw(canvas: Canvas) {
      val picture = SongLandscape.of(song ?: return)
      val scale = maxOf(width / SongLandscape.W, height / SongLandscape.H)
      val round = height * .2f
      shape.rewind()
      shape.addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), round, round, Path.Direction.CW)
      canvas.clipPath(shape)
      // The water at its foot, and what is on the right of it: the left of the picture is dark, for words to stand on.
      canvas.translate(width - SongLandscape.W * scale, height - SongLandscape.H * scale)
      canvas.scale(scale, scale)
      picture.draw(canvas)
    }
  }

  private inner class Entry : LinearLayout(context) {
    private var boundSong: SongChart? = null
    private val cover = Cover(context)
    private val title = TextView(context).apply { setTextColor(Color.WHITE); typeface = semibold; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    private val detail = TextView(context).apply { setTextColor(Look.SOFT); typeface = medium }
    private val textBox = LinearLayout(context).apply {
      orientation = VERTICAL
      addView(title)
      addView(detail)
    }
    private fun handleHover(event: MotionEvent, stillHoveredElsewhere: Boolean): Boolean {
      val hovered = event.actionMasked != MotionEvent.ACTION_HOVER_EXIT
      val song = boundSong
      if (song != null) {
        if (event.actionMasked == MotionEvent.ACTION_HOVER_ENTER && !scrolling) {
          onPreview?.invoke(song, false)
        } else if (!hovered && !stillHoveredElsewhere) {
          onPreviewHoverExit?.invoke(song)
        }
      }
      return hovered
    }

    private fun wireButtonHover(target: View, otherHovered: () -> Boolean) {
      target.setOnHoverListener { view, event ->
        view.isHovered = handleHover(event, this@Entry.isHovered || otherHovered())
        true
      }
    }

    private val preview = TextView(context).apply {
      id = R.id.songPreview
      typeface = semibold
      gravity = Gravity.CENTER
      isFocusable = false
      isFocusableInTouchMode = false
      isClickable = true
      importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
      setOnClickListener {
        val song = boundSong ?: return@setOnClickListener
        if (!takeTap()) return@setOnClickListener
        onPreview?.invoke(song, true)
      }
    }
    private val favorite = TextView(context).apply {
      id = R.id.songFavorite
      gravity = Gravity.CENTER
      isFocusable = false
      isFocusableInTouchMode = false
      isClickable = true
      importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
      setOnClickListener {
        val song = boundSong ?: return@setOnClickListener
        if (!takeTap()) return@setOnClickListener
        val added = history.toggleFavorite(song.id)
        onFavorite?.invoke(song, added)
        refresh(resetScroll = false)
      }
    }
    init {
      orientation = HORIZONTAL
      gravity = Gravity.CENTER_VERTICAL
      descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
      wireButtonHover(preview) { favorite.isHovered }
      wireButtonHover(favorite) { preview.isHovered }
      addView(cover, LayoutParams(0, 0))
      addView(textBox, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
      addView(preview, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
      addView(favorite, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
      importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
      textBox.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
      title.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
      detail.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    // The GridView owns clicks. Its non-clickable rows still need to light up under an XR pointer.
    override fun onHoverEvent(event: MotionEvent): Boolean {
      super.onHoverEvent(event)
      isHovered = handleHover(event, preview.isHovered || favorite.isHovered)
      return true
    }

    private var drawnAt = -1f
    private fun metrics() {
      if (drawnAt == unit) return
      drawnAt = unit
      background = states(ROW_ROUND)
      preview.background = states(BUTTON_ROUND)
      favorite.background = states(BUTTON_ROUND)
      minimumHeight = px(if (spatial) 72 else 60)
      setPadding(px(5), px(4), px(9), px(4))
      (cover.layoutParams as LayoutParams).let {
        it.width = px(if (spatial) 86 else 66)
        it.height = px(if (spatial) 62 else 50)
        it.rightMargin = px(14)
      }
      type(title, if (spatial) 23 else 18)
      type(detail, if (spatial) 17 else 14)
      type(preview, if (spatial) 18 else 14)
      preview.minWidth = px(if (spatial) 74 else 60)
      preview.minimumWidth = preview.minWidth
      preview.minHeight = px(if (spatial) 52 else 44)
      preview.minimumHeight = preview.minHeight
      preview.setPadding(px(14), 0, px(14), 0)
      (preview.layoutParams as LayoutParams).leftMargin = px(8)
      type(favorite, if (spatial) 26 else 22)
      favorite.minWidth = px(if (spatial) 56 else 48)
      favorite.minimumWidth = favorite.minWidth
      favorite.minHeight = px(if (spatial) 52 else 44)
      favorite.minimumHeight = favorite.minHeight
      (favorite.layoutParams as LayoutParams).leftMargin = px(8)
    }
    fun bindLetter(letter: String) {
      metrics()
      boundSong = null
      gravity = Gravity.CENTER
      textBox.gravity = Gravity.CENTER
      title.gravity = Gravity.CENTER
      isActivated = false
      title.text = letter
      cover.visibility = View.GONE
      detail.visibility = View.GONE
      preview.visibility = View.GONE
      favorite.visibility = View.GONE
      contentDescription = letter
    }
    fun bindSong(index: Int) {
      metrics()
      val song = catalog.songs[index]
      boundSong = song
      val count = stars(song)
      val isFav = history.isFavorite(song.id)
      val isPreviewing = song.id == previewingId
      gravity = Gravity.CENTER_VERTICAL
      textBox.gravity = Gravity.START
      title.gravity = Gravity.START
      isActivated = index == selected
      title.text = song.title
      cover.visibility = View.VISIBLE
      cover.song = song.id
      detail.visibility = View.VISIBLE
      preview.visibility = View.VISIBLE
      preview.isSelected = isPreviewing
      preview.setText(if (isPreviewing) R.string.song_stop_short else R.string.song_preview)
      preview.setTextColor(if (isPreviewing) Look.GOLD else Color.WHITE)
      preview.contentDescription = context.getString(
        if (isPreviewing) R.string.song_preview_stop else R.string.song_preview_desc,
        song.title,
      )
      favorite.visibility = View.VISIBLE
      favorite.isSelected = isFav
      favorite.text = if (isFav) STAR_FILLED else STAR_HOLLOW
      favorite.setTextColor(if (isFav) Look.GOLD else Look.SOFT)
      favorite.contentDescription = context.getString(
        if (isFav) R.string.song_favorite_remove else R.string.song_favorite_add,
        song.title,
      )
      val subtitle = if (song.twoHands) "${song.composer} · ${context.getString(R.string.song_two_hands)}" else song.composer
      detail.text = if (count > 0) android.text.SpannableString("$subtitle   ${STAR_FILLED.repeat(count)}").apply {
        setSpan(android.text.style.ForegroundColorSpan(Look.GOLD), length - count, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
      } else subtitle
      val earned = resources.getQuantityString(R.plurals.song_stars, count, count)
      contentDescription = listOfNotNull(song.title, song.composer,
        context.getString(R.string.song_two_hands).takeIf { song.twoHands },
        context.getString(R.string.song_favorite).takeIf { isFav },
        earned, context.getString(R.string.song_selected).takeIf { isActivated }).joinToString(", ")
    }
  }

  companion object {
    const val W = 720f
    const val H = 440f
    /** How far the corners are rounded, which the panel the list is on is told as well. */
    const val ROUND = 30
    private const val ROW_ROUND = 18
    private const val BUTTON_ROUND = 27
    private const val STAR_FILLED = "\u2605"
    private const val STAR_HOLLOW = "\u2606"
    private val TOUCHED = intArrayOf(android.R.attr.state_pressed, android.R.attr.state_hovered, android.R.attr.state_focused)
    private const val TOUCHED_FILL = 0xFF2A377A.toInt()
    private const val OUT_OF_USE = 0xFF4A5798.toInt()
  }
}
