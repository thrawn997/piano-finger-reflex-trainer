package com.pianoreflex.trainer

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.PanelEntity
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Dragging [view] sideways turns the wheel by one: pulled to the left, the next song comes round from the
 * right. A third of the view's width is far enough. One drag is one song and no more: a card moves with the
 * wheel, so how far a finger has come along it says nothing once it has turned. A touch that turns nothing is a tap.
 */
@SuppressLint("ClickableViewAccessibility")
internal fun turnByDragging(view: View, turn: (Int) -> Unit) {
  var from = 0f
  var turned = false
  view.setOnTouchListener { _, event ->
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> { from = event.x; turned = false }
      MotionEvent.ACTION_MOVE -> if (!turned) {
        val step = view.width.coerceAtLeast(1) / 3f
        if (event.x - from <= -step) { turned = true; turn(1) }
        else if (event.x - from >= step) { turned = true; turn(-1) }
      }
      MotionEvent.ACTION_UP -> if (!turned) view.performClick()
    }
    true
  }
}

/**
 * The songs, on a wheel of cards that opens towards the player: every card faces the eyes, and the further to the side
 * it stands, the further back and the smaller. Five are seen at a time. The one at the front is the song chosen, and
 * the console right under it is about that one. Tap an arrow at an end of the console or a card at the side, or drag a
 * card sideways, and the wheel turns. The kinds of song stand on the wheel as a ring of their own. All of it is in one
 * part of the view, just beyond the keys: cards, console and keys are seen together.
 *
 * @param pick a card was tapped.
 * @param listed a song was chosen from the list of them all.
 */
internal class SongCarousel(context: Context, session: Session, stage: Entity, private var catalog: SongCatalog, private val history: SongHistory,
  listener: SongDeck.Listener, private val stars: (SongChart) -> Int, pick: (Int) -> Unit, listed: (Int) -> Unit) {
  private val songs get() = catalog.songs
  private var order = songs.indices.toList()
  /** The kind of song the wheel turns through: every song, or only those of one kind. */
  var kind = SongCategory.ALL
    private set

  /** Every song in the order of the wheel: those played lately first. */
  private fun everySong() = (history.recentIds.mapNotNull(catalog::indexOf) + songs.indices).distinct()

  private fun ofKind(which: SongCategory): List<Int> {
    if (which == SongCategory.ALL) return everySong()
    val favorites = history.favoriteIds.toSet()
    return everySong().filter { catalog.inCategory(it, which, favorites) }
  }

  /** The wheel's songs afresh: of the kind it is narrowed to, or of every kind where [keep] is not of that kind or none are. */
  private fun reorder(keep: Int?) {
    order = ofKind(kind)
    if (order.isEmpty() || keep != null && keep !in order) {
      kind = SongCategory.ALL
      order = everySong()
    }
    turnKinds()
  }

  /**
   * The kind of song the wheel was turning through last time. Returns the song to open with: [front] if
   * it is of that kind, or else the first song of the kind; and [front] with every song on the wheel when
   * there are none of the kind any more.
   */
  fun remember(which: SongCategory, front: Int): Int {
    val list = ofKind(which)
    if (list.isEmpty()) return front
    kind = which
    return if (front in list) front else list.first()
  }

  /**
   * Narrows the wheel to songs of one kind, or widens it to all of them. The song at the front stays there
   * if it is of that kind, and otherwise the first of them comes to the front. Returns how many songs the
   * wheel now holds, or 0 with nothing changed when there are none of that kind.
   */
  fun narrow(to: SongCategory): Int {
    val list = ofKind(to)
    if (list.isEmpty()) return 0
    val front = chosen
    kind = to
    order = list
    turnKinds()
    rest(order.indexOf(front).coerceAtLeast(0))
    if (open && !listing) {
      lay()
      mark()
    }
    return order.size
  }
  // No more than five cards are seen. Reuse these surfaces even as the library grows.
  private val cards = List(5) { SongCard(context, songs.first()) }
  private val panels = cards.mapIndexed { i, card ->
    card.isFocusable = true
    card.setOnClickListener {
      // Each card is a panel of its own, and the wheel turns them under a tap.
      val taps = PanelTaps.of(context)
      if (!taps.stray(card)) {
        taps.taken(card)
        catalog.indexOf(card.chart.id)?.let(pick)
      }
    }
    turnByDragging(card) { listener.turn(it) }
    PanelEntity.create(session, card, FloatSize2d(CARD_WIDTH, CARD_WIDTH * SongCard.H / SongCard.W), "Song card ${i + 1}", parent = stage)
      .apply { rounded(CARD_WIDTH * SongCard.ROUND / SongCard.W); setEnabled(false) }
  }
  val deck = SongDeck(context, listener)
  // The kinds of song stand on the wheel as a ring of their own: five small cards that curve round with the song cards.
  private val kindCards = List(5) { SongKindCard(context) }
  private val kindPanels = kindCards.mapIndexed { i, card ->
    card.isFocusable = true
    card.setOnClickListener {
      val taps = PanelTaps.of(context)
      if (!taps.stray(card)) {
        taps.taken(card)
        if (card.count > 0 && card.category != kind) listener.kind(card.category)
      }
    }
    turnByDragging(card) { by -> kindBeside(by)?.let(listener::kind) }
    PanelEntity.create(session, card, FloatSize2d(KIND_WIDTH, KIND_WIDTH * SongKindCard.H / SongKindCard.W), "Song kind ${i + 1}", parent = stage)
      .apply { rounded(KIND_WIDTH * SongKindCard.H / SongKindCard.W / 2f); setEnabled(false) }
  }
  private var kindCounts = emptyMap<SongCategory, Int>()
  /** Which kind is at the front of the ring, counted on round and round as the song wheel's cards are. */
  private var kindTarget = 0
  private val kindTurn = Swing()
  val visualsWing = SongVisualsWing(context, listener) { deck.openAdjust() }
  val playWing = SongPlayWing(context, listener)
  init {
    visualsWing.tapGroup = deck
    playWing.tapGroup = deck
  }
  private val sign = PanelEntity.create(session, deck, FloatSize2d(DECK_WIDTH, DECK_WIDTH * SongDeck.H / SongDeck.W), "Songs", parent = stage)
    .apply { rounded(DECK_WIDTH * SongPanelSurface.ROUND / SongDeck.W); setEnabled(false) }
  private val leftWingPanel = PanelEntity.create(session, visualsWing, FloatSize2d(WING_WIDTH, WING_WIDTH * SongVisualsWing.H / SongVisualsWing.W), "Song visuals", parent = stage)
    .apply { rounded(WING_WIDTH * SongPanelSurface.ROUND / SongVisualsWing.W); setEnabled(false) }
  private val rightWingPanel = PanelEntity.create(session, playWing, FloatSize2d(WING_WIDTH, WING_WIDTH * SongPlayWing.H / SongPlayWing.W), "Song playback", parent = stage)
    .apply { rounded(WING_WIDTH * SongPanelSurface.ROUND / SongPlayWing.W); setEnabled(false) }
  /** Every song at once. It takes the place of the wheel and its console while it is up. */
  val index = SongBrowser(context, catalog, history, stars, true, listed) { unlist() }
  private val list = PanelEntity.create(session, index, FloatSize2d(INDEX_WIDTH, INDEX_WIDTH * SongBrowser.H / SongBrowser.W), "All songs", parent = stage)
    .apply { rounded(INDEX_WIDTH * SongBrowser.ROUND / SongBrowser.W); setEnabled(false) }
  var listing = false
    private set
  private var hub = Vector3.Zero
  private var adjustable = true
  /** Which card is at the front, counted on round and round: the wheel turns the short way to it. */
  private var target = 0
  private val wheel = Swing()
  /** How far the cards have come out from behind the one at the front, where they are when the wheel is opened. */
  private val fan = Swing(1f)
  /** When it was last moved on, or 0 before the first picture of a wheel that has just been opened. */
  private var movedAt = 0L
  /** How many pictures there were of it turning since it was opened, and how many of those came late: for the log. */
  private var pictures = 0
  private var late = 0
  var open = false
    private set

  /** The song at the front, or the one coming to it. */
  val chosen get() = order[Math.floorMod(target, order.size)]
  val turning get() = !wheel.at(target)

  /** Puts a card at the front with no turning to it. */
  private fun rest(place: Int) {
    target = place
    wheel.rest(place.toFloat())
  }

  /** What there is to say about the song at the front. */
  fun tell(face: SongFace) {
    deck.show(face)
    visualsWing.show(face)
    playWing.show(face)
  }

  /** The opening of the song at the front is being heard, as far as its first [notes] notes. */
  fun hear(notes: Int) = cards.indices.filter { panels[it].isEnabled() && cards[it].chosen }.forEach { cards[it].hear(notes) }
  fun hush() = cards.forEach(SongCard::hush)

  /** Sets the wheel about the hub, given where that is on the stage. */
  fun place(hub: Vector3, adjustable: Boolean = this.adjustable) {
    this.hub = hub
    this.adjustable = adjustable
    val leaning = SongRunway.facing(adjustable)
    val middle = hub + Vector3(0f, DECK_UP, FRONT_AT.z)
    sign.setPose(Pose(middle, leaning))
    // The wings lie in the slope of the console, each turned in it a little towards the player.
    for ((side, wing) in listOf(-1f to leftWingPanel, 1f to rightWingPanel)) {
      val turned = Math.toRadians(WING_TURN.toDouble()).toFloat()
      val out = DECK_WIDTH / 2f + WING_GAP + WING_WIDTH / 2f * cos(turned)
      wing.setPose(Pose(middle + leaning * Vector3(side * out, 0f, WING_WIDTH / 2f * sin(turned)),
        leaning * Quaternion.fromAxisAngle(Vector3.Up, -side * WING_TURN)))
    }
    list.setPose(Pose(hub + Vector3(0f, INDEX_UP, INDEX_FRONT), Quaternion.fromEulerAngles(-(INDEX_TILT + leaningMore), 0f, 0f)))
    if (open) {
      lay()
      layKinds()
    }
  }

  private val leaningMore get() = if (adjustable) PanelLean.offset else 0f

  /**
   * Stands a card [steps] round from the front, [up] over the song cards' own places. The arc lies in the slope that
   * faces the eyes, so that what is at the side is seen no higher and no lower than what is at the front.
   */
  private fun stand(panel: PanelEntity, steps: Float, up: Float = 0f, behind: Float = 0f) {
    val slope = Quaternion.fromAxisAngle(Vector3.Right, -(CARD_TILT + leaningMore))
    val out = steps * fan.value
    val across = out * (SPREAD - CLOSER * abs(out))
    val back = DEEPER * out * out + behind
    val size = size(abs(steps))
    panel.setPose(Pose(hub + FRONT_AT + slope * Vector3(across, up * size, -back),
      slope * Quaternion.fromAxisAngle(Vector3.Up, -Math.toDegrees(atan2(across, SEEN_FROM + back).toDouble()).toFloat())))
    panel.setScale(size)
  }

  /** Opens the wheel with a song at the front. */
  fun show(index: Int) {
    DiagLog.log("song", "studio artwork on ${cards.size} reusable song cards with a ring of ${kindCards.size} kind cards stacked on them and flanking option wings")
    reorder(index)
    kindTurn.rest(kindTarget.toFloat())
    rest(order.indexOf(index).coerceAtLeast(0))
    if (!open) {
      fan.rest(FOLDED)
      movedAt = 0L
    }
    open = true
    listing = false
    list.setEnabled(false)
    deck.home()
    sign.setEnabled(true)
    leftWingPanel.setEnabled(true)
    rightWingPanel.setEnabled(true)
    mark()
    lay()
    layKinds()
  }

  /** Replaces the library catalog when custom MIDI songs are imported or deleted. */
  fun updateCatalog(updated: SongCatalog, focusIndex: Int? = null) {
    if (catalog === updated) return
    val currentId = songs.getOrNull(chosen)?.id
    catalog = updated
    val nextIdx = focusIndex?.takeIf { it in songs.indices }
      ?: currentId?.let(catalog::indexOf)
      ?: 0
    reorder(nextIdx)
    rest(order.indexOf(nextIdx).coerceAtLeast(0))
    index.updateCatalog(updated)
    if (open) {
      lay()
      mark()
    }
  }

  /** Folds the wheel away while a song is played. */
  fun fold() {
    if (listing) {
      index.onPreviewStop?.invoke()
      index.setPreviewing(null)
      index.hideKeyboard()
    }
    if (pictures > 0) DiagLog.log("song", "the wheel: $pictures pictures while it turned, $late of them late")
    pictures = 0
    late = 0
    open = false
    listing = false
    panels.forEach { it.setEnabled(false) }
    sign.setEnabled(false)
    kindPanels.forEach { it.setEnabled(false) }
    leftWingPanel.setEnabled(false)
    rightWingPanel.setEnabled(false)
    list.setEnabled(false)
  }

  /** Puts up every song at once, in place of the wheel. */
  fun list() {
    if (!open || listing) return
    listing = true
    // Where the wheel was going is where it is: nothing turns behind the list.
    rest(target)
    panels.forEach { it.setEnabled(false) }
    sign.setEnabled(false)
    kindPanels.forEach { it.setEnabled(false) }
    leftWingPanel.setEnabled(false)
    rightWingPanel.setEnabled(false)
    index.show(chosen)
    list.setEnabled(true)
  }

  /** Back from the list to the wheel as it was. */
  fun unlist() {
    if (!listing) return
    index.onPreviewStop?.invoke()
    index.setPreviewing(null)
    index.hideKeyboard()
    listing = false
    list.setEnabled(false)
    if (!open) return
    turnKinds()
    sign.setEnabled(true)
    leftWingPanel.setEnabled(true)
    rightWingPanel.setEnabled(true)
    lay()
    mark()
  }

  /** The nearest kind with songs in it, [by] places round the ring from the one in use: none when it is the only one. */
  private fun kindBeside(by: Int): SongCategory? {
    val kinds = SongDeck.KIND_ORDER
    val from = kinds.indexOf(kind)
    for (step in 1 until kinds.size) {
      val there = kinds[Math.floorMod(from + by * step, kinds.size)]
      if ((kindCounts[there] ?: 0) > 0) return there
    }
    return null
  }

  /** Counts the songs of each kind afresh and sets the ring turning, the short way, to the kind in use. */
  private fun turnKinds() {
    kindCounts = SongCategory.values().associateWith { ofKind(it).size }
    val n = SongDeck.KIND_ORDER.size
    val by = Math.floorMod(SongDeck.KIND_ORDER.indexOf(kind) - kindTarget, n)
    kindTarget += if (by > n / 2) by - n else by
    if (open && !listing) layKinds()
  }

  private fun layKinds() {
    val kinds = SongDeck.KIND_ORDER
    val center = kindTurn.value.roundToInt()
    for (place in center - 2..center + 2) {
      val slot = Math.floorMod(place, kindCards.size)
      val panel = kindPanels[slot]
      val seen = open && !listing
      if (seen) {
        val category = kinds[Math.floorMod(place, kinds.size)]
        kindCards[slot].show(category, kindCounts[category] ?: 0, category == kind)
        // Each over the song card at the same place, and a little behind it.
        stand(panel, place - kindTurn.value, KIND_UP, KIND_BEHIND)
      }
      if (panel.isEnabled() != seen) panel.setEnabled(seen)
    }
  }

  fun turn(by: Int) {
    target += by
    mark()
  }

  /** Brings a song round to the front, the short way. */
  fun choose(index: Int) {
    if (index !in songs.indices) return
    if (index !in order) {
      // A song of another kind was asked for, from the list or by what comes next: the wheel holds every song again.
      val front = chosen
      kind = SongCategory.ALL
      order = everySong()
      turnKinds()
      rest(order.indexOf(front).coerceAtLeast(0))
    }
    val slot = order.indexOf(index)
    turn(offset(slot.toFloat(), Math.floorMod(target, order.size).toFloat()).roundToInt())
  }

  fun refreshFavorites() {
    if (kind == SongCategory.FAVORITES) {
      // The favourites are what the wheel is turning through: one fewer, or one more, and it is laid afresh.
      val front = chosen
      val slot = Math.floorMod(target, order.size)
      reorder(null)
      rest(order.indexOf(front).takeIf { it >= 0 } ?: slot.coerceAtMost(order.lastIndex))
      if (open && !listing) lay()
    } else {
      turnKinds()
    }
    cards.forEachIndexed { slot, card ->
      if (panels[slot].isEnabled()) card.favorite = history.isFavorite(card.chart.id)
    }
  }

  private fun mark() = cards.forEachIndexed { slot, card ->
    val active = panels[slot].isEnabled()
    card.chosen = active && card.chart === songs[chosen]
    if (active) card.favorite = history.isFavorite(card.chart.id)
  }

  /** How many cards round from [from] a card is, the short way: negative to the left. */
  private fun offset(card: Float, from: Float): Float {
    val n = order.size
    return ((card - from) % n + n * 1.5f) % n - n * .5f
  }

  /** Moves the wheel on towards the chosen song. Returns whether it is still turning. */
  fun frame(now: Long, animate: Boolean): Boolean {
    val since = if (movedAt == 0L) 0L else now - movedAt
    val passed = since.coerceIn(0, 100)
    movedAt = now
    if (!open || listing) return false
    if (turning || !kindTurn.at(kindTarget) || !fan.at(1)) {
      pictures++
      if (since > SongRoad.LATE_MS) late++
    }
    val fanned = fan.go(1f, passed, animate)
    if (kindTurn.go(kindTarget.toFloat(), passed, animate) || fanned) layKinds()
    if (wheel.go(target.toFloat(), passed, animate) || fanned) lay()
    return turning
  }

  private fun lay() {
    val center = wheel.value.roundToInt()
    for (place in center - 2..center + 2) {
      val slot = Math.floorMod(place, cards.size)
      val panel = panels[slot]
      // With fewer songs than places on the arc, each is there once: none comes round to stand at both sides.
      val seen = !listing && shownOnce(place - center, order.size)
      if (seen) {
        val index = order[Math.floorMod(place, order.size)]
        cards[slot].chart = songs[index]
        cards[slot].stars = stars(songs[index])
        cards[slot].favorite = history.isFavorite(songs[index].id)
        cards[slot].chosen = index == chosen
        stand(panel, place - wheel.value)
      }
      if (panel.isEnabled() != seen) panel.setEnabled(seen)
    }
  }

  companion object {
    /** Whether the place [steps] round from the front has a card of its own on a wheel of [songs] songs. */
    fun shownOnce(steps: Int, songs: Int) = steps >= -((songs - 1) / 2) && steps <= songs / 2

    /** How large a card is [out] steps from the front, against the one there. It comes in at the end of the arc from almost nothing. */
    fun size(out: Float) = when {
      out <= 1f -> 1f - (1f - SIDE) * out
      out <= 2f -> SIDE - (SIDE - FAR) * (out - 1f)
      else -> FAR - (FAR - EDGE) * ((out - 2f) * 2f).coerceAtMost(1f)
    }

    const val CARD_WIDTH = .130f
    const val KIND_WIDTH = .096f
    const val DECK_WIDTH = .280f
    const val WING_WIDTH = .140f
    const val WING_GAP = .010f
    /** How far a wing is turned in towards the player. */
    const val WING_TURN = 24f
    const val INDEX_WIDTH = .360f
    /** Where the card at the front stands, from the middle of the wheel, and how far it leans back to the eyes of a player at the keys. */
    val FRONT_AT = Vector3(0f, .032f, .148f)
    const val CARD_TILT = 34f
    /** The eyes are about this far from it. */
    private const val SEEN_FROM = .51f
    /** From one card to the next along the arc: a little less with each step, and further back with the square of them. */
    private const val SPREAD = .1285f
    private const val CLOSER = .001f
    private const val DEEPER = .016f
    const val SIDE = .78f
    const val FAR = .64f
    private const val EDGE = .25f
    /** The kinds stand this far up the slope from the song cards, just clear of them, and this far behind. */
    const val KIND_UP = .0465f
    private const val KIND_BEHIND = .006f
    /** The console is under the card at the front, this far below the middle of the wheel. */
    const val DECK_UP = -.054f
    /** The cards come out from here when the wheel is opened. */
    private const val FOLDED = .35f
    /** The list of every song stands where the wheel does. */
    const val INDEX_UP = .010f
    const val INDEX_FRONT = .085f
    const val INDEX_TILT = 46f
  }
}

/**
 * Something that moves to where it is wanted as a thing with weight does: it sets off gently, may be sent on somewhere
 * else on its way, and comes to rest without a jerk.
 */
internal class Swing(at: Float = 0f) {
  var value = at
    private set
  private var speed = 0f

  fun at(place: Int) = value == place.toFloat()

  fun rest(at: Float) {
    value = at
    speed = 0f
  }

  /** Moves on for [ms] towards [to], or all the way there at once where nothing is to be animated. Returns whether it moved. */
  fun go(to: Float, ms: Long, animate: Boolean): Boolean {
    if (value == to) return false
    if (!animate) {
      rest(to)
      return true
    }
    // In small steps, so that a late frame does not throw it further than an early one.
    var left = ms
    while (left > 0) {
      val dt = minOf(left, 4L) / 1000f
      speed += ((to - value) * STIFF - speed * DAMP) * dt
      value += speed * dt
      left -= 4L
    }
    if (abs(to - value) < .002f && abs(speed) < .04f) rest(to)
    return true
  }

  private companion object {
    /** As stiff as brings it there in about a third of a second, and damped so that it all but does not overshoot. */
    const val STIFF = 340f
    const val DAMP = 32f
  }
}
