package com.pianoreflex.trainer

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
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
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import java.text.Normalizer
import java.util.Locale
import kotlin.math.roundToInt

/** One metadata index serves the spatial and Android pickers. Results carry the original catalog index. */
internal class SongCatalog(val songs: List<SongChart>) {
  private val whitespace = Regex("\\s+")
  private val accents = Regex("\\p{M}+")
  private fun fold(s: String) = accents.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
  private val titles = songs.map { fold(it.title) }
  private val searchable = songs.indices.map {
    titles[it] + " " + fold(songs[it].composer) + if (songs[it].twoHands) " two hands" else ""
  }
  private val alphabetical = songs.indices.sortedWith(compareBy({ titles[it] }, { searchable[it] }, { songs[it].id }))
  private val byId = songs.indices.associateBy { songs[it].id }

  fun indexOf(id: String): Int? = byId[id]

  fun matches(query: String, recent: List<String>?): List<Int> {
    val order = recent?.mapNotNull(byId::get) ?: alphabetical
    val terms = fold(query).trim().split(whitespace).filter { it.isNotEmpty() }
    return if (terms.isEmpty()) order else order.filter { i -> terms.all { it in searchable[i] } }
  }

  fun initial(index: Int) = titles[index].firstOrNull()?.takeIf { it.isLetter() }?.uppercase() ?: "#"
}

internal class SongBrowser(
  context: Context, private val catalog: SongCatalog, private val history: SongHistory,
  private val stars: (SongChart) -> Int, private val spatial: Boolean,
  private val pick: (Int) -> Unit, private val back: () -> Unit
) : LinearLayout(context) {
  private var unit = resources.displayMetrics.density
  private var selected = -1
  private var recentOnly = false
  private var jumping = false
  private var section: String? = null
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
    setTextColor(Color.WHITE)
    setHintTextColor(PALE)
  }
  private val toolbar = LinearLayout(context)
  val recent = action(R.string.song_recent) {
    if (spatial) shownAt = SystemClock.elapsedRealtime()
    recentOnly = !recentOnly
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
  val close = action(R.string.song_list_back) { hideKeyboard(); back() }
  val grid = GridView(context).apply {
    isVerticalScrollBarEnabled = true
    stretchMode = GridView.STRETCH_COLUMN_WIDTH
    setDrawSelectorOnTop(true)
    selector = StateListDrawable().apply {
      addState(intArrayOf(android.R.attr.state_hovered), outline(WHITE, Color.TRANSPARENT))
      addState(intArrayOf(android.R.attr.state_pressed), outline(WHITE, Color.TRANSPARENT))
      addState(intArrayOf(android.R.attr.state_focused), outline(WHITE, Color.TRANSPARENT))
      addState(intArrayOf(), android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
    }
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
          hideKeyboard()
          results.getOrNull(position)?.let(pick)
        }
      }
    }
  }
  private val empty = TextView(context).apply {
    setTextColor(PALE)
    gravity = Gravity.CENTER
    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
  }

  init {
    id = R.id.songBrowser
    orientation = VERTICAL
    isFocusableInTouchMode = true
    background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(18, 40, 52), Color.rgb(8, 19, 25))).apply {
      cornerRadius = px(18).toFloat()
      setStroke(px(2).coerceAtLeast(1), Color.rgb(52, 134, 158))
    }
    search.background = outline(Color.rgb(66, 160, 186), Color.rgb(14, 34, 44))
    search.setPadding(px(12), px(4), px(12), px(4))
    addView(search, LayoutParams(-1, -2).apply { bottomMargin = px(6) })
    addView(toolbar, LayoutParams(-1, -2))
    for (button in listOf(recent, alphabet, close)) toolbar.addView(button, LayoutParams(0, -2, 1f))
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

  fun show(chosen: Int) {
    selected = chosen
    recentOnly = false
    jumping = false
    section = null
    search.setText("")
    refresh()
    grid.setSelection(results.indexOf(chosen).coerceAtLeast(0))
    requestFocus()
    shownAt = if (spatial) SystemClock.elapsedRealtime() else -SongDeck.PAGE_GUARD_MS
  }

  fun hideKeyboard() {
    if (search.hasFocus()) {
      context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
      requestFocus()
    }
  }

  private fun refresh() {
    val matches = catalog.matches(search.text.toString(), if (recentOnly) history.recentIds else null)
    val letter = section
    results = if (letter == null || jumping) matches else matches.filter { catalog.initial(it) == letter }
    letters = if (jumping) listOf(context.getString(R.string.song_all_letters)) + matches.map(catalog::initial).distinct() else emptyList()
    grid.numColumns = if (jumping) 5 else 1
    recent.isEnabled = history.recentIds.isNotEmpty()
    recent.isSelected = recentOnly
    recent.setText(if (recentOnly) R.string.song_all else R.string.song_recent)
    alphabet.isSelected = jumping || letter != null
    alphabet.text = if (letter == null) context.getString(R.string.song_alphabet) else context.getString(R.string.song_letter, letter)
    empty.setText(R.string.song_no_results)
    entries.notifyDataSetChanged()
    grid.setSelection(0)
  }

  private fun action(label: Int, click: () -> Unit) = Button(context).apply {
    setText(label)
    isAllCaps = false
    setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(MUTED, WHITE)))
    background = states()
    setOnClickListener { if (takeTap()) click() }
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
      setPadding(px(8), px(4), px(8), px(5))
      val gap = px(if (spatial) 8 else 6)
      grid.verticalSpacing = gap
      grid.horizontalSpacing = gap
      search.minHeight = px(if (spatial) 60 else 48)
      type(search, if (spatial) 23 else 18)
      type(empty, if (spatial) 22 else 17)
      toolbar.setPadding(0, 0, 0, gap)
      for (button in listOf(recent, alphabet, close)) {
        type(button, if (spatial) 20 else 16)
        button.minHeight = px(if (spatial) 60 else 48)
        button.minimumHeight = button.minHeight
        button.setPadding(px(4), 0, px(4), 0)
        val params = button.layoutParams as LayoutParams
        params.marginEnd = if (button === close) 0 else gap
      }
    }
    val height = if (!spatial && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) {
      val limit = MeasureSpec.getSize(heightMeasureSpec)
      val desired = px(420)
      MeasureSpec.makeMeasureSpec(if (limit > 0) minOf(desired, limit) else desired, MeasureSpec.EXACTLY)
    } else heightMeasureSpec
    super.onMeasure(widthMeasureSpec, height)
  }

  private fun outline(edge: Int, fill: Int) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = px(8).toFloat()
    setStroke(px(2).coerceAtLeast(1), edge)
  }
  private fun states() = StateListDrawable().apply {
    addState(intArrayOf(android.R.attr.state_pressed), outline(WHITE, TEAL))
    addState(intArrayOf(android.R.attr.state_hovered), outline(WHITE, TEAL))
    addState(intArrayOf(android.R.attr.state_focused), outline(WHITE, TEAL))
    addState(intArrayOf(android.R.attr.state_activated), outline(GOLD, DARK))
    addState(intArrayOf(android.R.attr.state_selected), outline(GOLD, DARK))
    addState(intArrayOf(), outline(MUTED, DARK))
  }

  private inner class Entry : LinearLayout(context) {
    private val title = TextView(context).apply { setTextColor(WHITE); setTypeface(Typeface.DEFAULT, Typeface.BOLD); maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    private val detail = TextView(context).apply { setTextColor(PALE) }
    init {
      orientation = VERTICAL
      background = states()
      addView(title)
      addView(detail)
      importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
      title.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
      detail.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    // The GridView owns clicks. Its non-clickable rows still need to light up under an XR pointer.
    override fun onHoverEvent(event: MotionEvent): Boolean {
      super.onHoverEvent(event)
      isHovered = event.actionMasked != MotionEvent.ACTION_HOVER_EXIT
      return true
    }

    private fun metrics() {
      minimumHeight = px(if (spatial) 64 else 56)
      setPadding(px(12), px(3), px(12), px(3))
      type(title, if (spatial) 23 else 18)
      type(detail, if (spatial) 18 else 15)
    }
    fun bindLetter(letter: String) {
      metrics()
      gravity = Gravity.CENTER
      title.gravity = Gravity.CENTER
      isActivated = false
      title.text = letter
      detail.visibility = View.GONE
      contentDescription = letter
    }
    fun bindSong(index: Int) {
      metrics()
      val song = catalog.songs[index]
      val count = stars(song)
      gravity = Gravity.CENTER_VERTICAL
      title.gravity = Gravity.START
      isActivated = index == selected
      title.text = song.title
      detail.visibility = View.VISIBLE
      val subtitle = if (song.twoHands) "${song.composer} · ${context.getString(R.string.song_two_hands)}" else song.composer
      detail.text = if (count > 0) android.text.SpannableString("$subtitle   ${"★".repeat(count)}").apply {
        setSpan(android.text.style.ForegroundColorSpan(GOLD), length - count, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
      } else subtitle
      val earned = resources.getQuantityString(R.plurals.song_stars, count, count)
      contentDescription = listOfNotNull(song.title, song.composer,
        context.getString(R.string.song_two_hands).takeIf { song.twoHands },
        earned, context.getString(R.string.song_selected).takeIf { isActivated }).joinToString(", ")
    }
  }

  companion object {
    const val W = 720f
    const val H = 440f
    private const val WHITE = Color.WHITE
    private val GOLD = Color.rgb(255, 203, 92)
    private val TEAL = Color.rgb(32, 86, 99)
    private val PALE = Color.rgb(189, 235, 242)
    private val MUTED = Color.rgb(100, 150, 163)
    private val DARK = Color.rgb(25, 46, 55)
  }
}
