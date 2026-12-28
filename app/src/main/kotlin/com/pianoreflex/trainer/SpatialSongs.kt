package com.pianoreflex.trainer

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import androidx.core.content.edit
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.scene
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlin.math.abs

/**
 * Owns song input, clock and scene only while the player is in Songs: first at the wheel of songs that
 * stands behind the keys, then playing the one chosen there, and back at the wheel after.
 */
internal class SpatialSongs(
  private val activity: MainActivity,
  private val session: Session,
  /** Where the player's head is, in the space the keys were measured in, or null while that is not known. */
  private val eyes: () -> Vector3?,
  /**
   * Where the keys are for this hand (or both octaves for a two-hand song), or null with the reason
   * said when songs cannot be put anywhere yet. It is told which song was asked for, if one was, so
   * that it can be started when they can.
   */
  private val placement: (SongHand, SongTake?, Boolean) -> SongPlacement?,
  private val onActive: (Boolean) -> Unit,
  private val status: (Int) -> Unit,
  private val keyboard: () -> IntRange?,
) : Choreographer.FrameCallback {
  private val host: StudioHost = activity.studioHost()
  private val button = activity.findViewById<Button>(R.id.studioSongs)
  private val clock = Choreographer.getInstance()
  private val settings = activity.getSharedPreferences("songs", Context.MODE_PRIVATE)
  private val history = SongHistory(settings)
  private val userStore = UserSongStore(File(activity.filesDir, UserSongsUi.STORE_DIR))
  private var library: List<SongChart> = buildLibrary()
  private var catalogCache: SongCatalog? = null
  private val catalog: SongCatalog get() = catalogCache ?: SongCatalog(library, keyboard() ?: SongKeyboard.virtual).also { catalogCache = it }
  private var runway: SongRunway? = null
  private var wheel: SongCarousel? = null
  /** The wheel could not be made on this device: the plain list of songs stands in for it. */
  private var noWheel = false
  /** The keys as they were found, and as the player has since moved the hit line on them. */
  private var found: SongPlacement? = null
  private var where: SongPlacement? = null
  private var placedId: String? = null
  private var preparing: Job? = null
  private var dialog: Dialog? = null
  private var run: SongRun? = null
  private val strikeTimes = SongStrikeTimes()
  /** What is being played, or was just now, and how fast. */
  private var take: SongTake? = null
  private val pace get() = take?.tempo?.pace ?: SongPace.PRACTICE
  private var repeatMode = SongRepeat.ONCE
  private var loop: SongLoop? = null
  private var finished = false
  /** Whether Songs has the keys: at the wheel, or playing. */
  var active = false
    private set
  /**
   * Songs have something of their own up at the keys: the wheel, or a song. Not yet while they are
   * being opened, which takes a moment the first time, and until then whatever was there stays.
   */
  var showing = false
    private set
  private var available = false
  /** The song at the front of the wheel: the one last played, from one day to the next. */
  private var front = history.recentIds.firstNotNullOfOrNull { id -> library.indexOfFirst { it.id == id }.takeIf { it >= 0 } } ?: 0
  /** Which part of that song is chosen to practise by itself, or -1 for the whole of it. */
  private var part = -1
  /** The song is playing itself, to be heard and watched: nothing played is judged. */
  private var listening = false
  /** A song against the clock is laid out and waits for the player to be ready: it counts in from the first key played. */
  private var armed = false
  /** When a key was last played, whatever came of it: long ago, before the first. */
  private var lastKey = -TAP_GUARD_MS
  /**
   * Until when the panel at the keys takes no tap, having just changed under the player's hands: a song
   * laid out as they go to the keys, or its result put up as they lift them from its last note.
   */
  private var quietUntil = 0L
  private var ignoredTaps = 0
  private var shownBeat = -1
  private var lastTick = -1
  /** What the sign beside the road calls the song, or this time round it. */
  private var title = ""
  /** Wrong keys of the run they were counted in, by where they lay from the key wanted: next down, next up, further off. */
  private var strayFor: SongRun? = null
  private val stray = IntArray(3)
  /** When a key was last played in this song, or when it began. */
  private var lastPress = 0L
  /** When the next note of the tune at the front of the wheel or list preview is to sound, or 0 when none is. */
  private var tuneAt = 0L
  private var tuneNote = 0
  private var listPreview: SongChart? = null
  private var dialogPreview: Runnable? = null

  private val originChanged = Runnable {
    try { runway?.refreshPhysicalOrigin() }
    catch (e: RuntimeException) { DiagLog.log("song", "could not refresh the keyboard position: $e") }
  }
  private val checkOrigin = object : Runnable {
    override fun run() {
      originChanged.run()
      button.postDelayed(this, 1000L)
    }
  }

  init {
    try { session.scene.activitySpace.addOriginChangedListener(ContextCompat.getMainExecutor(activity), originChanged) }
    catch (e: RuntimeException) { DiagLog.log("song", "using periodic keyboard position checks: $e") }
    if (settings.getInt("gateCoord", 1) < GATE_COORD_VERSION && (settings.contains("gate") || settings.contains("slide"))) {
      settings.edit().remove("gate").remove("slide").putInt("gateCoord", GATE_COORD_VERSION).apply()
      DiagLog.log("song", "cleared pre-v2.24 song adjustment offsets for front-edge alignment")
    }
    button.setOnClickListener {
      when {
        !active -> if (noWheel) pickSong() else open()
        run != null && !finished -> toWheel()
        else -> stop()
      }
    }
    // The plain list the wheel replaced, kept for a device on which the wheel will not show.
    button.setOnLongClickListener { if (active) false else { pickSong(); true } }
    val userCount = library.count { it.id.startsWith("user-") }
    if (userCount > 0) DiagLog.log("song", "loaded $userCount imported MIDI song(s) from user store")
  }

  /** Reloads imported MIDI arrangements from app-private storage and refreshes the carousel if changed. */
  internal fun reloadUserSongs(): Boolean {
    val updated = buildLibrary()
    val keys = keyboard() ?: SongKeyboard.virtual
    if ((catalogCache == null || catalogCache?.keys == keys) && sameLibrary(library, updated)) return false
    val currentId = library.getOrNull(front)?.id
    library = updated
    val rebuilt = SongCatalog(updated, keys)
    catalogCache = rebuilt
    most.clear()
    val keptIndex = currentId?.let { id -> updated.indexOfFirst { it.id == id } }?.takeIf { it >= 0 }
    front = keptIndex
      ?: history.recentIds.firstNotNullOfOrNull { id -> updated.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
      ?: 0
    if (keptIndex == null) part = -1
    wheel?.updateCatalog(rebuilt, front)
    if (browsing) chosen(false)
    val userCount = updated.count { it.id.startsWith("user-") }
    DiagLog.log("song", "reloaded song library: ${updated.size - userCount} built-in, $userCount imported MIDI")
    return true
  }

  private fun buildLibrary(): List<SongChart> {
    val userSongs = userStore.loadSongCharts(activity.getString(R.string.midi_range_short)) { activity.getString(R.string.midi_import_track_unnamed, it + 1) }
    val builtInIds = if (userSongs.isEmpty()) emptySet() else SongChart.library.mapTo(HashSet()) { it.id }
    val uniqueUser = userSongs.filter { it.id !in builtInIds }
    val keys = keyboard() ?: SongKeyboard.virtual
    return (SongChart.library + uniqueUser).filter { SongKeyboard.fits(it, keys) }
  }

  private fun sameLibrary(a: List<SongChart>, b: List<SongChart>): Boolean {
    if (a === b) return true
    if (a.size != b.size) return false
    for (i in a.indices) {
      val x = a[i]
      val y = b[i]
      if (x === y) continue
      if (x.originalBase != y.originalBase || x.id != y.id || x.title != y.title || x.composer != y.composer ||
        x.bpm != y.bpm || x.meter != y.meter || x.pickup != y.pickup ||
        x.twoHands != y.twoHands || x.notes != y.notes) return false
    }
    return true
  }

  fun available(show: Boolean) {
    available = show
    button.visibility = if (show) View.VISIBLE else View.GONE
    if (!show) stop()
  }

  private fun pickSong() {
    reloadUserSongs()
    stopListPreview()
    host.panelNeeded("for the plain list of songs")
    var pickerRef: SongBrowser? = null
    val picker = SongBrowser(activity, catalog, history, ::mostStars, false, { index ->
      stopListPreview(pickerRef)
      dialog?.dismiss()
      front = index
      part = -1
      pickTempo(library[index])
    }) {
      stopListPreview(pickerRef)
      dialog?.dismiss()
    }.apply {
      onFavorite = { song, added -> DiagLog.log("song", "${song.title} ${if (added) "added to" else "removed from"} favorites") }
      onPreview = { song, immediate -> previewFromList(song, immediate, this) }
      onPreviewHoverExit = { song -> cancelPendingListPreview(song, this) }
      onPreviewStop = { stopListPreview(this) }
    }
    pickerRef = picker
    dialog = MaterialAlertDialogBuilder(activity).setTitle(R.string.song_choose).setView(picker).create().also {
      it.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
        android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
      it.setOnDismissListener { stopListPreview(picker) }
      it.show()
      picker.show(front)
    }
  }

  /** Whose finger numbers to show. An earlier version kept only whether to show the right hand's first one. */
  private fun hand(): SongHand {
    val stored = settings.getString("fingers", null) ?: return if (settings.getBoolean("openingRightFinger", false)) SongHand.RIGHT else SongHand.NONE
    return SongHand.values().firstOrNull { it.name == stored } ?: SongHand.NONE
  }

  private var player = NoteHand.values().firstOrNull { it.name == settings.getString("player", null) } ?: NoteHand.NONE
    set(value) {
      field = value
      settings.edit().putString("player", value.name).apply()
    }

  private fun playerName(hand: NoteHand) = activity.getString(hand.label)

  private fun partnerInstructions(chart: SongChart) = when {
    !host.soundOn() -> R.string.song_accompaniment_off
    chart.player == NoteHand.LEFT -> R.string.song_accompany_right
    else -> R.string.song_accompany_left
  }

  private fun nextPlayer(hand: NoteHand) = when (hand) {
    NoteHand.NONE -> NoteHand.RIGHT
    NoteHand.RIGHT -> NoteHand.LEFT
    NoteHand.LEFT -> NoteHand.NONE
  }

  /** How the notes come to their keys. Up to v2.47 this was two settings, which are gone by until the player chooses again. */
  private var way: SongWay
    get() = settings.getString("road", null)?.let { name -> SongWay.entries.firstOrNull { it.name == name } } ?: when {
      settings.getBoolean("parallelLanes", true) -> SongWay.AHEAD
      settings.getString("way", null) == SongWay.FAN.name -> SongWay.FAN
      else -> SongWay.SWOOP
    }
    set(value) = settings.edit { putString("road", value.name) }

  /** How far up the keys the hit line is, and how far the runway has been moved along them, in millimetres. */
  private var gate
    get() = settings.getInt("gate", Math.round(SongPlacement.GATE * 1000))
      .coerceIn(Math.round(SongPlacement.GATE_MIN * 1000), Math.round(SongPlacement.GATE_MAX * 1000))
    set(value) = settings.edit().putInt("gate", value).putInt("gateCoord", GATE_COORD_VERSION).apply()
  private var slide
    get() = settings.getInt("slide", 0)
    set(value) = settings.edit().putInt("slide", value).putInt("gateCoord", GATE_COORD_VERSION).apply()

  /** How fast practice and step by step go, in hundredths of the song's own tempo. */
  private var speed
    get() = settings.getInt("practiceSpeed", SongPace.PRACTICE_SPEED).let { if (it in SongPace.PRACTICE_SPEEDS) it else SongPace.PRACTICE_SPEED }
    set(value) = settings.edit().putInt("practiceSpeed", value).apply()

  /**
   * Under which name what a song has been played for is kept: one for each pace, and for practice and step
   * by step one for each speed they can be set to, so that stars at half the tempo are not stars at nine
   * tenths of it. Three quarters is the speed there used to be, and has the name there always was.
   */
  private fun slot(chart: SongChart, tempo: SongTempo) =
    "${chart.id}/${tempo.pace.name}" + (if (chart.arrangement == null) "" else "/${chart.player.name}") +
      if (tempo.pace.full || tempo.share == SongPace.PRACTICE_SPEED) "" else "@${tempo.share}"

  /** The most stars a song has been played for at this pace, at the practice speed that is set. A part of a song keeps none: -1. */
  internal fun stars(chart: SongChart, pace: SongPace): Int = stars(chart, pace.at(speed))
  internal fun stars(chart: SongChart, tempo: SongTempo): Int =
    if (chart.whole != null) -1 else settings.getInt("stars/" + slot(chart, tempo), 0)

  /** The most stars a song has at any pace and speed, for its card. Kept, since the cards ask at every frame of a turn. */
  private val most = HashMap<SongChart, Int>()
  private fun mostStars(chart: SongChart) = most.getOrPut(chart) {
    SongTempo.ALL.maxOf { settings.getInt("stars/" + slot(chart, it), 0) }
  }

  /** What is at the front of the wheel to be played: the song there, or the part of it that has been chosen. */
  private fun chosenChart(): SongChart = library[front.coerceIn(0, library.lastIndex)].let { if (part < 0) it else it.parts.getOrNull(part) ?: it }

  /** A song by name, and which part of it where it is one. */
  private fun named(chart: SongChart) = chart.whole?.let { "${chart.title}, part ${chart.part + 1} of ${it.parts.size}" } ?: chart.title

  /**
   * The best time through a song: how many notes were played, and how many of them [timed]. That is those
   * [inTime], or as an earlier version kept it, only those exactly on time.
   */
  private class Record(val played: Int, val timed: Int, val inTime: Boolean)

  private fun record(chart: SongChart, tempo: SongTempo): Record? {
    val parts = settings.getString("best/" + slot(chart, tempo), null)?.split('/') ?: return null
    val played = parts.getOrNull(0)?.toIntOrNull() ?: return null
    return Record(played, parts.getOrNull(1)?.toIntOrNull() ?: 0, parts.getOrNull(2) == IN_TIME)
  }

  /**
   * The most notes played in a song at this pace and the practice speed that is set, and how many of them
   * in time, or null before the first time through.
   */
  internal fun best(chart: SongChart, pace: SongPace): Pair<Int, Int>? = record(chart, pace.at(speed))?.let { it.played to it.timed }

  private fun pickTempo(chart: SongChart) {
    val shown = hand()
    val fingers = RadioGroup(activity).apply {
      id = R.id.songFingerHint
      val pad = (20 * resources.displayMetrics.density).toInt()
      setPadding(pad, 0, pad, 0)
      for ((choice, label) in listOf(SongHand.NONE to R.string.song_fingers_none, SongHand.RIGHT to R.string.song_fingers_right,
        SongHand.LEFT to R.string.song_fingers_left)) {
        addView(RadioButton(activity).apply {
          id = View.generateViewId()
          tag = choice
          setText(label)
        })
      }
      check(findViewWithTag<View>(shown).id)
    }
    var selectedWay = way
    val path = Button(activity).apply {
      id = R.id.songNotePath
      fun refresh() { text = activity.getString(R.string.song_path) + ": " + activity.getString(selectedWay.label) }
      refresh()
      setOnClickListener { selectedWay = selectedWay.next(); refresh() }
    }
    var selected = player
    val options = LinearLayout(activity).apply {
      orientation = LinearLayout.VERTICAL
      if (chart.twoHands) addView(Button(activity).apply {
        fun refresh() { text = activity.getString(R.string.song_you_play) + " " + playerName(selected) }
        refresh()
        setOnClickListener { selected = nextPlayer(selected); refresh() }
      })
      addView(fingers)
      addView(path)
    }
    host.panelNeeded("to choose how a song is played")
    val paces = SongPace.values()
    val labels = paces.map { pace ->
      val label = when (pace) {
        SongPace.STEP -> activity.getString(R.string.song_step)
        SongPace.PRACTICE -> activity.getString(R.string.song_practice_tempo, pace.bpm(chart, speed))
        SongPace.FULL -> activity.getString(R.string.song_full_tempo, pace.bpm(chart, speed))
      }
      if (chart.twoHands) label else best(chart, pace)?.let { activity.getString(R.string.song_best, label, it.first, chart.notes.size) } ?: label
    }
    dialog = MaterialAlertDialogBuilder(activity).setTitle(chart.title).setView(options)
      .setItems(labels.toTypedArray()) { _, index ->
        val chosen = fingers.findViewById<View>(fingers.checkedRadioButtonId)?.tag as? SongHand ?: SongHand.NONE
        settings.edit().putString("fingers", chosen.name).apply()
        way = selectedWay
        if (chart.twoHands) player = selected
        start(chart, paces[index])
      }.setNegativeButton(android.R.string.cancel, null).show()
  }

  /** The song being played or just finished, for starting it again where it has to stop for a moment. */
  fun playing(): SongTake? = take.takeIf { active && !listening && run != null }

  /** Two Cs used by the score are always playable, even when held with both index fingers. */
  fun canAlign(lower: Int, higher: Int): Boolean {
    val playing = run ?: return browsing
    if (!active || listening || finished) return false
    return lower - playing.baseMidi !in playing.chart.lanes || higher - playing.baseMidi !in playing.chart.lanes
  }

  /** Opens Songs at the wheel, or goes back to it from a song. */
  fun open() {
    reloadUserSongs()
    if (active && runway != null && preparing?.isActive != true) toWheel() else enter(null)
  }

  /** What the card offers now that a song is over. */
  private var offers: SongOffers? = null

  /** Plays a song straight away, opening Songs for it if need be. */
  fun start(chart: SongChart, pace: SongPace) = start(SongTake(chart, pace.at(speed)))
  fun start(song: SongTake) = enter(song)

  private fun enter(song: SongTake?) {
    if (!available) return
    reloadUserSongs()
    val chart = song?.chart ?: library[front]
    if (!placeChart(chart, song)) return
    clock.removeFrameCallback(this)
    preparing?.cancel()
    run = null
    loop = null
    repeatMode = SongRepeat.ONCE
    offers = null
    finished = false
    armed = false
    listening = false
    stopListPreview()
    active = true
    onActive(true)
    button.setText(if (song == null) R.string.song_close else R.string.song_stop)
    status(R.string.song_loading)
    preparing = activity.lifecycleScope.launch {
      try {
        if (runway == null) {
          // What these are tapped on is over the keys, where the hands are.
          val board = SongRunway(activity, session, eyes, ::tapped) {
            if (run != null && !finished && meant("Stop")) {
              DiagLog.log("song", "Stop tapped on the sign beside the road")
              toWheel()
            }
          }
          runway = board
          // The wheel is as many panels again: the picture in hand goes out before they are made.
          yield()
        }
        if (wheel == null && !noWheel) {
          // A song asked for by name can be played without the wheel, so the wheel is not allowed to stop it.
          try {
            wheel = SongCarousel(activity, session, runway!!.stage, catalog, history, sign, { mostStars(it) }, { pick(it) }) { listed(it) }.apply {
              index.onFavorite = { song, added -> favoriteChanged(song, added) }
              index.onPreview = { song, immediate -> previewFromList(song, immediate, index) }
              index.onPreviewHoverExit = { song -> cancelPendingListPreview(song, index) }
              index.onPreviewStop = { stopListPreview(index) }
              // The kind of song the wheel was turning through last time, if there are still songs of it.
              settings.getString("kind", null)?.let { name -> SongCategory.values().firstOrNull { it.name == name } }?.let { front = remember(it, front) }
            }
            DiagLog.log("song", "the wheel of ${library.size} songs and its sign are made")
          } catch (e: RuntimeException) {
            noWheel = true
            DiagLog.log("song", "no wheel of songs on this device, the plain list instead: $e")
          }
        }
        lay()
        when {
          song != null -> play(song)
          wheel != null -> toWheel()
          else -> {
            stop()
            pickSong()
            return@launch
          }
        }
        showing = true
        onActive(true)
        frame(SystemClock.elapsedRealtime())
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        failed(e)
      }
    }
  }

  /** Always fit from the original alignment, even when two successive songs both use both hands. */
  private fun placeChart(chart: SongChart, request: SongTake? = null): Boolean {
    val original = placement(hand(), request, chart.spanTwoOctaves) ?: return false
    val fitted = original.fitted(chart, keyboard())
    if (fitted == null) {
      stop()
      status(R.string.song_range_mismatch)
      return false
    }
    placedId = chart.id
    found = fitted
    return true
  }

  /** Puts the runway and the wheel where the keys are, with the hit line where the player has it. */
  private fun lay() {
    val board = runway ?: return
    val at = (found ?: return).nudged(gate / 1000f, slide / 1000f)
    where = at
    board.place(at)
    wheel?.place(at.wheel, at.adjustable)
    button.removeCallbacks(checkOrigin)
    if (at.parent === session.scene.activitySpace) button.postDelayed(checkOrigin, 1000L)
  }

  /**
   * A tap on the panel at the keys this soon after a key was played is taken for the hand that played it,
   * brushing the panel on its way, and not for a tap that was meant.
   */
  private fun meant(what: String): Boolean {
    val now = SystemClock.elapsedRealtime()
    val since = now - lastKey
    if (since >= TAP_GUARD_MS && now >= quietUntil) return true
    if (ignoredTaps++ < 5) DiagLog.log("song", if (since < TAP_GUARD_MS) "$what tapped $since ms after a key was played: taken for the playing hand and ignored"
      else "$what tapped ${quietUntil - now} ms before the panel had been there long enough to be read: taken for a hand on its way and ignored")
    return false
  }

  /** A button on the card of a song that is over was tapped. */
  private fun tapped(offer: SongOffer) {
    val to = offers?.takes?.get(offer)
    if (!finished || (to == null && offer != SongOffer.SONGS) || !meant(offer.told)) return
    DiagLog.log("song", "${offer.told} tapped")
    if (to == null) toWheel() else play(to)
  }

  /** What comes after a song: the next one round the wheel. After a part, the next part, and after the last of them the whole song. */
  private fun following(chart: SongChart): SongChart {
    val target = chart.arrangement ?: chart
    val song = chart.whole ?: return library[(library.indexOfFirst { it.id == target.id }.coerceAtLeast(0) + 1).mod(library.size)]
    return song.parts.getOrNull(chart.part + 1) ?: song
  }

  private fun play(what: SongTake, listen: Boolean = false, cycle: SongLoop? = null) {
    val chart = what.chart.forPlayer(if (listen) NoteHand.NONE else player)
    val board = runway ?: return
    val hand = hand()
    if (placedId != chart.id) {
      if (!placeChart(chart)) return
      lay()
    }
    val at = where ?: return
    loop = cycle
    val repeated = cycle != null && cycle.pass > 1
    val bpm = what.tempo.bpm(chart)
    val song = chart.whole ?: chart.arrangement ?: chart
    take = SongTake(chart, what.tempo, what.from)
    listening = listen
    offers = null
    finished = false
    stopListPreview()
    front = library.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
    // A part that was gone into from the card was never chosen on the wheel, which has the whole song at the front as before.
    part = if (chart.whole != null && what.from == null) chart.part else -1
    if (!repeated) {
      history.remember(song.id)
      wheel?.fold()
    }
    val now = SystemClock.elapsedRealtime()
    board.begin(chart, hand, way, now)
    strikeTimes.reset()
    val offset = if (pace.waits || listen) 0 else TimingCalibration.clamp(host.timingOffsetMs())
    run = SongRun(chart, at.base, bpm, now, pace.waits, offset)
    onSong?.invoke()
    // A song that waits waits at its first note anyway, and one that plays itself needs no hands.
    armed = !pace.waits && !listen && !repeated
    shownBeat = -1
    lastTick = -1
    title = when {
      cycle != null -> activity.getString(R.string.song_pass, cycle.pass, bpm)
      chart.whole != null -> activity.getString(R.string.song_title_part, chart.title, chart.part + 1)
      else -> chart.title
    }
    if (!repeated) lastPress = now
    ignoredTaps = 0
    // Stop stays available during the next count-in. The usual playing-hand guard still applies.
    quietUntil = if (repeated) now else now + LAID_OUT_GUARD_MS
    button.keepScreenOn = now - lastPress < IDLE_MS
    button.setText(R.string.song_stop)
    status(when {
      listen && !host.soundOn() -> R.string.song_instructions_listen_silent
      listen -> R.string.song_instructions_listen
      armed -> R.string.song_instructions_ready
      chart.arrangement != null -> partnerInstructions(chart)
      pace.waits -> if (chart.twoHands) R.string.song_instructions_two_hands_step else R.string.song_instructions_step
      else -> if (chart.twoHands) R.string.song_instructions_two_hands else R.string.song_instructions
    })
    DiagLog.log("song", "${named(chart)}, ${if (listen) "listening at $bpm BPM" else if (pace.waits) "step by step" else "$bpm BPM"}, base MIDI ${at.base}, " +
      "${chart.notes.size} notes, fingers ${hand.name.lowercase()}, hit line ${Math.round(at.gate * at.scale * 1000)} mm up the keys, " +
      "the notes ${when (way) { SongWay.AHEAD -> "straight ahead"; SongWay.FAN -> "straight in from the sides"; SongWay.SWOOP -> "swooping in from the sides" }} " +
      "and ${run?.let { SongTraffic.travelMs(it) }} ms on their way" +
      (if (at.adjustable && slide != 0) ", moved $slide mm along them" else "") +
      if (offset != 0) ", timing offset ${if (offset > 0) "+" else ""}$offset ms" else "")
    if (chart.arrangement != null) DiagLog.log("song", "player ${chart.player}, ${chart.notes.size} notes, " +
      "accompaniment ${chart.accompaniment.size} notes, sound ${host.soundOn()}")
    // Laid out, with its first notes on their way and nothing moving until the player is there.
    board.waitFor(if (armed) activity.getString(R.string.song_ready) else null)
    run?.let {
      board.tell(title, 0, it.due.size, 0, listen)
      if (!armed) step(it, board, now, ValueAnimator.areAnimatorsEnabled())
    }
  }

  /** To the wheel: on opening Songs, and from a song that is over or has been stopped, with that song still at the front. */
  private fun toWheel() {
    reloadUserSongs()
    val board = runway ?: return
    // With no wheel to go back to, the song is put away as it was before there was one.
    val ring = wheel ?: return stop()
    if (!finished) run?.let { left(it) }
    run = null
    loop = null
    repeatMode = SongRepeat.ONCE
    offers = null
    finished = false
    armed = false
    listening = false
    button.keepScreenOn = false
    button.setText(R.string.song_close)
    board.browse(SystemClock.elapsedRealtime())
    ring.show(front)
    chosen(false)
    status(R.string.song_browse)
    DiagLog.log("song", "at the wheel of songs, ${library[front].title} at the front" + wheelPlace())
  }

  /** Where along the keys the wheel stands, for the log: the same whatever song is at the front. */
  private fun wheelPlace(): String {
    val at = where?.takeIf { it.adjustable } ?: return ""
    return String.format(java.util.Locale.US, ", the wheel %.1f white keys up from the lowest C of the keyboard", StudioKeys.whiteIndex(at.base) + at.wheelWhite)
  }

  /** A song left before its end. */
  private fun left(it: SongRun) = DiagLog.log("song", when {
    listening -> "${named(it.chart)} stopped while listening"
    armed -> "${named(it.chart)} put away before a key was played"
    else -> "${named(it.chart)} stopped: ${it.matched}/${it.due.size} played, $strikeTimes; ${runway?.told()}"
  })

  /** A different song is at the front of the wheel, or something said about it has changed. */
  private fun chosen(tune: Boolean) {
    val board = runway ?: return
    val ring = wheel ?: return
    // A part is a part of one song: another song at the front is there whole.
    if (ring.chosen != front) part = -1
    front = ring.chosen
    val song = library[front]
    val chart = chosenChart().forPlayer(player)
    if (placedId != song.id) {
      if (!placeChart(song)) return
      lay()
    }
    board.lanes(chart)
    val paces = SongPace.values().map { pace ->
      val record = if (chart.whole == null) best(chart, pace) else null
      when {
        repeatMode == SongRepeat.RAMP && pace == SongPace.PRACTICE ->
          activity.getString(R.string.song_ramp) to activity.getString(R.string.song_ramp_start, pace.bpm(chart, speed))
        pace.waits -> activity.getString(R.string.song_pace_step) to activity.getString(R.string.song_pace_step_detail)
        else -> activity.getString(if (pace.full) R.string.song_pace_full else R.string.song_pace_practice) to
          if (record == null) activity.getString(R.string.song_pace_bpm, pace.bpm(chart, speed))
          else activity.getString(R.string.song_pace_bpm_best, pace.bpm(chart, speed), record.first, chart.notes.size)
      }
    }
    val detail = when {
      chart.arrangement != null -> if (host.soundOn())
        activity.getString(R.string.song_partner, playerName(player), playerName(if (player == NoteHand.RIGHT) NoteHand.LEFT else NoteHand.RIGHT))
        else activity.getString(R.string.song_partner_off, playerName(player))
      chart.whole != null -> activity.getString(R.string.song_part_detail, chart.part + 1, song.parts.size, chart.bars.first, chart.bars.last)
      song.twoHands -> activity.getString(R.string.song_card_detail_two_hands, song.composer, front + 1, library.size)
      else -> activity.getString(R.string.song_card_detail, song.composer, front + 1, library.size)
    }
    val chosenPart = when {
      song.parts.isEmpty() -> null
      chart.whole == null -> activity.getString(R.string.song_whole)
      else -> activity.getString(R.string.song_part_bars, chart.part + 1, song.parts.size, chart.bars.first, chart.bars.last)
    }
    ring.tell(SongFace(song.title, detail, paces, SongPace.entries.map { stars(chart, it) }, chosenPart, history.isFavorite(song.id),
      hand(), way, speed, repeatMode, player.takeIf { song.twoHands },
      where?.takeIf { it.adjustable }?.let { activity.getString(R.string.song_adjust_line, Math.round(it.gate * 1000), slide) }))
    onSong?.invoke()
    if (tune) {
      ring.hush()
      // Its opening bars, once the wheel has come to rest on it.
      tuneAt = SystemClock.elapsedRealtime() + TUNE_WAIT_MS
      tuneNote = 0
    }
  }

  private val browsing get() = active && run == null && wheel?.open == true

  /** What the sign above the wheel asks for. */
  private val sign = object : SongDeck.Listener {
    override fun turn(by: Int) = this@SpatialSongs.turn(by)
    override fun play(pace: SongPace) {
      if (!browsing) return
      val cycle = when (repeatMode) {
        SongRepeat.ONCE -> null
        SongRepeat.LOOP -> SongLoop(speed, ramp = false)
        SongRepeat.RAMP -> if (pace == SongPace.PRACTICE) SongLoop(speed, ramp = true) else null
      }
      play(SongTake(chosenChart(), pace.at(speed)), cycle = cycle)
    }
    override fun cyclePlayer() {
      if (!browsing || !chosenChart().twoHands) return
      player = nextPlayer(player)
      chosen(false)
    }
    override fun cycleRepeat() {
      if (!browsing) return
      repeatMode = SongRepeat.entries[(repeatMode.ordinal + 1) % SongRepeat.entries.size]
      chosen(false)
    }
    override fun listen() {
      if (browsing) play(SongTake(chosenChart(), SongPace.PRACTICE.at(speed)), listen = true)
    }
    override fun part() {
      val parts = library[front].parts
      if (!browsing || parts.isEmpty()) return
      part = if (part + 1 >= parts.size) -1 else part + 1
      chosen(true)
    }
    override fun speed() {
      if (!browsing) return
      speed = SongPace.PRACTICE_SPEEDS.let { it[(it.indexOf(speed) + 1) % it.size] }
      chosen(false)
    }
    override fun choose() {
      if (!browsing) return
      stopListPreview()
      wheel?.list()
      DiagLog.log("song", "every song listed in place of the wheel")
    }
    override fun kind(category: SongCategory) {
      if (!browsing) return
      val ring = wheel ?: return
      val held = ring.narrow(category)
      if (held == 0) return
      settings.edit { putString("kind", category.name) }
      host.uiTick(2)
      tuneAt = 0
      chosen(true)
      DiagLog.log("song", "the wheel turns through ${activity.getString(category.label)}: $held songs, ${library[front].title} at the front")
    }
    override fun toggleFavorite() {
      if (!browsing) return
      val song = library[front]
      val added = history.toggleFavorite(song.id)
      favoriteChanged(song, added)
    }
    override fun path() {
      if (!browsing) return
      way = way.next()
      chosen(false)
    }
    override fun fingers() = nextFingers()
    override fun close() = stop()
    override fun nudge(line: Int, slide: Int) = this@SpatialSongs.nudge(line, slide)
    override fun resetAdjust() {
      if (browsing && where?.adjustable == true) resetAdjustment()
    }
  }

  private fun turn(by: Int) {
    if (!browsing) return
    wheel?.turn(by)
    host.uiTick(if (by > 0) 2 else 0)
    chosen(true)
  }

  /** A song was chosen from the list of them all: the wheel is back, with that song at the front. Nothing starts. */
  private fun listed(index: Int) {
    val ring = wheel ?: return
    if (!browsing || !ring.listing) return
    stopListPreview(ring.index)
    val filter = ring.index.category
    ring.show(index)
    host.uiTick(3)
    chosen(true)
    val suffix = if (filter == SongCategory.ALL) "" else " (${filter.name.lowercase(java.util.Locale.ROOT)})"
    DiagLog.log("song", "${library[index].title} chosen from the list$suffix")
  }

  private fun favoriteChanged(song: SongChart, added: Boolean) {
    host.uiTick(if (added) 3 else 1)
    wheel?.refreshFavorites()
    if (browsing && library[front].id == song.id) chosen(false)
    DiagLog.log("song", "${song.title} ${if (added) "added to" else "removed from"} favorites")
  }

  /** A card on the wheel was tapped: it comes round to the front. Only the buttons on the console start a song. */
  private fun pick(index: Int) {
    if (!browsing || index == wheel?.chosen) return
    wheel?.choose(index)
    host.uiTick(1)
    chosen(true)
  }

  private fun nextFingers() {
    if (!browsing) return
    val next = SongHand.values().let { it[(hand().ordinal + 1) % it.size] }
    settings.edit().putString("fingers", next.name).apply()
    if (!placeChart(chosenChart())) return
    lay()
    chosen(false)
  }

  /** Told of each key played in a song, the colour the road answered it in, and whether it made a run of right keys worth a cheer. */
  var onMark: ((midi: Int, hue: Int, cheered: Boolean) -> Unit)? = null

  /** Told how many stars a song was played for, as its card comes up. */
  var onFinishStars: ((Int) -> Unit)? = null

  /** Told when another song is at the front of the wheel or is played: see [song]. */
  var onSong: (() -> Unit)? = null

  /** The song that is being played, or else the one the wheel has at its front. */
  val song: SongChart? get() = if (active) library.getOrNull(front) else null

  /** Told of every right key and every slip, with how many right ones there have been in a row. */
  var onStreak: ((Int) -> Unit)? = null

  /** The keys have been found a little way from where they were: everything at them goes where they are. */
  fun keysMoved() {
    val board = runway ?: return
    if (!active) return
    if (!placeChart(run?.chart ?: chosenChart())) return
    found?.let {
      val at = it.nudged(gate / 1000f, slide / 1000f)
      where = at
      if (run != null) {
        board.relocate(at)
      } else {
        lay()
        if (browsing) board.lanes(chosenChart())
      }
      DiagLog.log("song", "the lanes moved with the keys as the playing found them")
    }
  }

  /** Returns the hit line and sideways offset to the alignment defaults. */
  fun resetAdjustment() {
    val defaultGate = Math.round(SongPlacement.GATE * 1000)
    if (gate == defaultGate && slide == 0) return
    gate = defaultGate
    slide = 0
    DiagLog.log("song", "song adjustment reset to default: hit line $gate mm up the keys, moved 0 mm")
    if (active && runway != null) {
      lay()
      if (browsing) chosen(false)
    }
  }

  private fun nudge(line: Int, slide: Int) {
    if (!browsing || where?.adjustable != true) return
    gate = (gate + line * LINE_STEP).coerceIn(Math.round(SongPlacement.GATE_MIN * 1000), Math.round(SongPlacement.GATE_MAX * 1000))
    this.slide = (this.slide + slide * SLIDE_STEP).coerceIn(-SLIDE_MOST, SLIDE_MOST)
    lay()
    chosen(false)
    DiagLog.log("song", "adjusted by hand: hit line $gate mm up the keys, moved ${this.slide} mm along them")
  }

  fun press(midi: Int, eventAt: Long, velocity: Int = 0, virtual: Boolean = false): Boolean {
    if (!active) return false
    val playing = run
    val now = SystemClock.elapsedRealtime()
    // A hand leaving a key can still brush the result panel after the song ends.
    if (playing != null) lastKey = now
    if (playing == null || finished) {
      if (virtual) host.songTone(midi)
      return true
    }
    lastPress = now
    if (!button.keepScreenOn) button.keepScreenOn = true
    if (armed) {
      // The player is at the keys: the song counts in from here. This key is the signal, and no note of it.
      armed = false
      val counted = SongRun(playing.chart, playing.baseMidi, playing.bpm, now, false, playing.timingOffsetMs)
      run = counted
      status(when {
        playing.chart.arrangement != null -> partnerInstructions(playing.chart)
        playing.chart.twoHands -> R.string.song_instructions_two_hands
        else -> R.string.song_instructions
      })
      DiagLog.log("song", "${named(playing.chart)} counted in at a key played")
      runway?.waitFor(null)
      try { runway?.let { step(counted, it, now, ValueAnimator.areAnimatorsEnabled()) } } catch (e: RuntimeException) { failed(e) }
      return true
    }
    // A song that plays itself is only to be heard: playing along with it is neither right nor wrong.
    if (listening) return true
    val mark = playing.press(midi, eventAt)
    if (virtual) {
      val struck = playing.lastStrike
      if (struck != null) sound(playing, struck) else host.songTone(midi)
    }
    if (mark == null) return true
    if (mark == SongRun.Mark.WRONG) strayed(playing, midi)
    try {
      if (playing.waits && mark.rightKey) accompany(playing, now)
      val cheered = mark.rightKey && playing.streak % CHEER_EVERY == 0
      val hue = runway?.feedback(midi, mark.rightKey, now, mark, if (velocity > 0) velocity.coerceAtMost(127) / 127f else UNKNOWN_FORCE)
      if (cheered) {
        runway?.cheer(activity.getString(R.string.song_row, playing.streak), now)
        host.uiTick(5)
      } else if (playing.cleanPhrase) runway?.cheer(null, now)
      if (hue != null) onMark?.invoke(midi, if (cheered) Look.GOLD else hue, cheered)
      onStreak?.invoke(playing.streak)
      runway?.tell(title, playing.matched, playing.due.size, playing.streak)
      runway?.draw(playing, now, ValueAnimator.areAnimatorsEnabled())
      strikeTimes.record(SystemClock.elapsedRealtime() - eventAt, velocity.coerceIn(0, 127))
    } catch (e: RuntimeException) { failed(e) }
    return true
  }

  /**
   * Counts which way a wrong key lay from the key that was wanted. A wrong key now and then says
   * nothing; the next key down nearly every time says the marks are not sitting on the keys, which
   * only the log of a session on the glasses can show.
   */
  private fun strayed(playing: SongRun, midi: Int) {
    if (strayFor !== playing) {
      strayFor = playing
      stray.fill(0)
    }
    val group = playing.upcomingGroup()
    if (group.isEmpty()) return
    val from = group.map { midi - (playing.baseMidi + playing.chart.notes[it].semitone) }.minBy { abs(it) }
    stray[if (from in -2..-1) 0 else if (from in 1..2) 1 else 2]++
  }

  override fun doFrame(frameTimeNanos: Long) {
    try { frame(SystemClock.elapsedRealtime()) } catch (e: RuntimeException) { failed(e) }
  }

  private fun frame(now: Long) {
    if (!active) return
    val board = runway ?: return
    val animate = ValueAnimator.areAnimatorsEnabled()
    wheel?.frame(now, animate)
    tune(now)
    val playing = run
    if (playing == null || finished) board.draw(null, now, animate)
    else if (!armed) step(playing, board, now, animate)
    else {
      board.draw(playing, now, animate, at = playing.started)
      if (button.keepScreenOn && now - lastPress > IDLE_MS) {
        // Left laid out with nobody at the keys, it does not hold the display on for ever either.
        button.keepScreenOn = false
        DiagLog.log("song", "${named(playing.chart)} has waited ${IDLE_MS / 1000} s to be started: no longer keeping the display on")
      }
    }
    clock.postFrameCallback(this)
  }

  private fun stopListPreview(browser: SongBrowser? = wheel?.index) {
    dialogPreview?.let { button.removeCallbacks(it) }
    dialogPreview = null
    listPreview = null
    tuneAt = 0L
    tuneNote = 0
    browser?.setPreviewing(null)
  }

  private fun cancelPendingListPreview(song: SongChart, browser: SongBrowser? = wheel?.index) {
    if (listPreview?.id == song.id && tuneNote == 0) stopListPreview(browser)
  }

  private fun previewFromList(chart: SongChart, immediate: Boolean, browser: SongBrowser) {
    val activeNow = listPreview?.id == chart.id && (tuneAt != 0L || dialogPreview != null)
    if (immediate && activeNow && tuneNote > 0) {
      stopListPreview(browser)
      return
    }
    if (!immediate && activeNow) return
    stopListPreview(browser)
    listPreview = chart
    tuneNote = 0
    if (active && wheel?.listing == true) {
      val now = SystemClock.elapsedRealtime()
      tuneAt = if (immediate) now else now + TUNE_WAIT_MS
      if (immediate) {
        browser.setPreviewing(chart.id)
        tune(now)
      }
      return
    }
    val delay = if (immediate) 0L else TUNE_WAIT_MS
    if (immediate) browser.setPreviewing(chart.id)
    val task = object : Runnable {
      override fun run() {
        if (dialog?.isShowing != true || listPreview !== chart) {
          stopListPreview(browser)
          return
        }
        if (tuneNote == 0) {
          browser.setPreviewing(chart.id)
          DiagLog.log("song", "previewing ${chart.title} from the list")
        }
        val nextDelay = previewListStep(chart)
        if (nextDelay == 0L) stopListPreview(browser) else button.postDelayed(this, nextDelay)
      }
    }
    dialogPreview = task
    if (delay == 0L) task.run() else button.postDelayed(task, delay)
  }

  private fun previewListStep(chart: SongChart): Long {
    val preferred = chart.originalBase ?: if (chart.twoHands) 48 else 60
    val base = SongKeyboard.base(chart.extent, keyboard() ?: SongKeyboard.virtual, preferred) ?: return 0L
    return playPreviewStep(chart, base)
  }

  /**
   * Sounds the next chord or note group of [chart] at [tuneNote] from [base], returning the delay in ms
   * until the following group within its opening two bars, or 0 when the preview has ended.
   */
  private fun playPreviewStep(chart: SongChart, base: Int): Long {
    val previewEnd = chart.openingEnd
    val note = chart.notes.getOrNull(tuneNote)?.takeIf { it.eighth < previewEnd } ?: return 0L
    val eighth = note.eighth
    while (true) {
      val current = chart.notes.getOrNull(tuneNote)?.takeIf { it.eighth == eighth } ?: break
      host.songTone(base + current.semitone, chart.force(current), chart.rings(current))
      tuneNote++
    }
    val after = chart.notes.getOrNull(tuneNote)?.takeIf { it.eighth < previewEnd } ?: return 0L
    return (chart.timeFor(after.eighth) - chart.timeFor(eighth)).coerceAtLeast(1L)
  }

  /** The opening two bars of the song at the front of the wheel or hovered/selected in the list. */
  private fun tune(now: Long) {
    if (tuneAt == 0L || now < tuneAt) return
    val ring = wheel
    if (ring == null || !browsing) {
      stopListPreview(ring?.index)
      return
    }
    val queued = listPreview
    if (queued != null) {
      if (!ring.listing) {
        stopListPreview(ring.index)
        return
      }
      if (tuneNote == 0) {
        ring.index.setPreviewing(queued.id)
        DiagLog.log("song", "previewing ${queued.title} from the list")
      }
      val delay = previewListStep(queued)
      if (delay == 0L) stopListPreview(ring.index) else tuneAt = now + delay
      return
    }
    if (ring.listing) {
      tuneAt = 0
      return
    }
    if (ring.turning) {
      tuneAt = now + TUNE_WAIT_MS
      return
    }
    val delay = playPreviewStep(chosenChart(), where?.base ?: 60)
    // The card has the opening of the whole song on it.
    if (part < 0) ring.hear(tuneNote)
    tuneAt = if (delay == 0L) 0 else now + delay
  }

  /** Listening: each note is sounded for the player as it lands, and its key marked. */
  private fun sound(playing: SongRun, board: SongRunway, now: Long) {
    for (i in playing.nextExpired until playing.due.size) {
      if (playing.due[i] > now) break
      if (playing.hit(i)) continue
      val note = playing.chart.notes[i]
      val midi = playing.baseMidi + note.semitone
      playing.press(midi, playing.due[i])
      // A late frame can cross several attacks. Expired notes must not pile up into a chord.
      if (soundOnTime(playing, note, now)) board.feedback(midi, true, now)
    }
  }

  private fun sound(playing: SongRun, note: SongNote, lateMs: Int = 0) {
    val duration = (playing.chart.rings(note, playing.bpm) - lateMs).coerceAtLeast(1)
    host.songTone(playing.baseMidi + note.semitone, playing.chart.force(note), duration)
  }

  private fun soundOnTime(playing: SongRun, note: SongNote, now: Long): Boolean {
    val elapsed = playing.elapsedAt(now)
    if (elapsed >= playing.timeFor(note.eighth + note.length)) return false
    sound(playing, note, (elapsed - playing.timeFor(note.eighth)).coerceAtLeast(0).toInt())
    return true
  }

  /** What the other hand has at this moment, which the app plays. */
  private fun accompany(playing: SongRun, now: Long) {
    for (note in playing.partnerNotes(now)) soundOnTime(playing, note, now)
  }

  private fun step(playing: SongRun, board: SongRunway, now: Long, animate: Boolean) {
    if (listening) sound(playing, board, now)
    val waiting = playing.hold(now)
    accompany(playing, now)
    if (waiting && button.keepScreenOn && now - lastPress > IDLE_MS) {
      // A song that waits would otherwise hold the display on for ever. The display may rest now; the song
      // waits on for as long as the device keeps the app in view, and ends with it if it is put away.
      button.keepScreenOn = false
      DiagLog.log("song", "${playing.chart.title} has waited ${IDLE_MS / 1000} s for a key: no longer keeping the display on")
    }
    val missed = playing.expire(now)
    board.draw(playing, now, animate)
    if (now >= playing.end) {
      if (listening) {
        // Heard through: back at the wheel, with the song still at the front to be played.
        DiagLog.log("song", "${named(playing.chart)} heard through")
        finished = true
        toWheel()
      } else finish(playing, board)
      return
    }
    val count = playing.countdown(now)
    if (count > 0 && count != shownBeat) {
      shownBeat = count
      host.countTick(count == 1)
    } else if (count == 0 && host.keepBeat() && !waiting) {
      val beat = playing.metronomeBeat(now)
      if (beat > lastTick) {
        lastTick = beat
        host.countTick((beat - playing.chart.pickup).mod(playing.chart.barUnits) == 0)
      }
    }
    if (missed) onStreak?.invoke(playing.streak)
    if (missed || listening) board.tell(title, playing.matched, playing.due.size, playing.streak, listening)
  }

  private fun repeatSong(playing: SongRun, cycle: SongLoop) {
    val next = cycle.advance(playing, pace)
    play(SongTake(playing.chart, next.at(cycle.speed), take?.from), cycle = cycle)
  }

  /** The song is over: what it was played for is kept where it is the best yet, and said at the keys. */
  private fun finish(playing: SongRun, board: SongRunway) {
    val take = take ?: return
    val chart = playing.chart
    val song = chart.whole
    val cycle = loop
    DiagLog.log("song", "$strikeTimes; ${board.told()}")
    // Only a whole piece at full tempo passes through the ordinary record bookkeeping.
    if (cycle != null && (song != null || !pace.full)) return repeatSong(playing, cycle)
    // In time is on time or slightly early or late: what the stars go by.
    var result = if (playing.extra == 0) activity.getString(R.string.song_result, playing.matched, playing.due.size, playing.close)
      else activity.getString(R.string.song_result_wrong, playing.matched, playing.due.size, playing.close, playing.extra)
    if (playing.longest >= STREAK_SHOWN) result = activity.getString(R.string.song_streak, result, playing.longest)
    quietUntil = SystemClock.elapsedRealtime() + RESULT_GUARD_MS
    ignoredTaps = 0
    val before = record(chart, take.tempo)
    // A song that waits is always played through: there the stars are what there is to beat. A part is not kept at all.
    // A best kept by an earlier version is beaten by more notes exactly on time, which is what it counted.
    val better = song == null && !pace.waits && playing.matched > 0 && (before == null || playing.matched > before.played ||
      (playing.matched == before.played && (if (before.inTime) playing.close else playing.perfect) > before.timed))
    val starsKey = "stars/" + slot(chart, take.tempo)
    val starred = settings.contains(starsKey)
    val playedBefore = before != null || starred
    val earned = if (song == null) playing.stars else -1
    val more = song == null && earned > stars(chart, take.tempo)
    if (better || (song == null && (more || !starred))) settings.edit().apply {
      if (better) putString("best/" + slot(chart, take.tempo), "${playing.matched}/${playing.close}/$IN_TIME")
      if (more || !starred) putInt(starsKey, earned)
    }.apply()
    most.remove(chart)
    if (cycle != null) return repeatSong(playing, cycle)
    finished = true
    button.keepScreenOn = false
    button.setText(R.string.song_close)
    // Stars were not kept before there were any: the first earned for a song played before then are not more than it had.
    val beaten = playedBefore && (better || (more && starred))
    // Told only for a song against the clock: one that waits is late by its nature.
    val bias = playing.bias?.takeIf { !pace.waits && abs(it) >= SongRun.BIAS_MS }
    val headline = listOfNotNull(when {
      song != null -> activity.getString(R.string.song_part_of, chart.part + 1, song.parts.size)
      beaten -> activity.getString(R.string.song_best_yet)
      else -> chart.title
    }, bias?.let { activity.getString(if (it > 0) R.string.song_mostly_late else R.string.song_mostly_early) }).joinToString(" · ")
    val offers = SongOffers(take, playing.stars, playing.worstPart(), speed,
      SongTake(following(chart), if (song == null) pace.at(speed) else take.tempo)).also { offers = it }
    val words = offers.takes.map { (offer, to) -> offer to words(offer, take, to) }
    board.finished(SystemClock.elapsedRealtime(), headline, result, earned, words + (SongOffer.SONGS to activity.getString(R.string.song_done)), offers.best)
    status(R.string.song_over)
    // A chime and a firework for each star, as it lights up on the card.
    if (earned > 0) {
      host.songFanfare(earned)
      onFinishStars?.invoke(earned)
    }
    DiagLog.log("song", "${named(chart)} finished${if (pace.waits) " step by step" else " at ${playing.bpm} BPM"}: " +
      "${playing.matched}/${playing.due.size} played, ${playing.perfect} on time, ${playing.close} in time, ${playing.extra} wrong keys" +
      (if (strayFor === playing && playing.extra > 0) " (${stray[0]} the next key down from the one wanted, ${stray[1]} the next key up, ${stray[2]} further off)" else "") +
      ", longest run ${playing.longest}" +
      (if (earned >= 0) ", $earned stars" else "") + (if (beaten) ", the best yet" else "") +
      (playing.bias?.let { ", typically ${abs(it)} ms ${if (it < 0) "early" else "late"} (half within ${playing.spread} ms of that)" } ?: "") +
      "; offered: " + words.joinToString { (_, said) -> said.replace("\n", " ") })
    host.updateLogCopy()
    host.syncStatsCopy()
  }

  /** What the button says that goes on [to] this after [take]: what it does, and under that how fast. */
  private fun words(offer: SongOffer, take: SongTake, to: SongTake): String {
    fun at(id: Int) = activity.getString(id, to.bpm)
    return when (offer) {
      SongOffer.AGAIN -> activity.getString(R.string.song_again)
      SongOffer.PART -> if (to.tempo.pace.waits) activity.getString(R.string.song_hard_part_waits) else at(R.string.song_hard_part)
      SongOffer.TEMPO -> at(if (take.tempo.pace.waits) R.string.song_then_practice else if (to.tempo > take.tempo) R.string.song_faster else R.string.song_slower)
      SongOffer.NEXT -> when {
        take.chart.whole == null -> activity.getString(R.string.song_next_song)
        to.chart.whole != null -> activity.getString(R.string.song_next_part)
        take.from == null || to.tempo.pace.waits -> activity.getString(R.string.song_whole)
        else -> at(R.string.song_whole_at)
      }
      SongOffer.SONGS -> activity.getString(R.string.song_done)
    }
  }

  private fun failed(e: Exception) {
    DiagLog.log("song", "song runway unavailable: $e")
    stop()
    status(R.string.song_unavailable)
  }

  /** Leaves Songs altogether: the wheel and the runway are put away, and the keys are the drills' again. */
  fun stop() {
    dialog?.dismiss()
    dialog = null
    if (!active) return
    button.removeCallbacks(checkOrigin)
    clock.removeFrameCallback(this)
    preparing?.cancel()
    if (!finished) run?.let { left(it) }
    run = null
    loop = null
    repeatMode = SongRepeat.ONCE
    offers = null
    finished = false
    armed = false
    listening = false
    active = false
    showing = false
    stopListPreview()
    tuneAt = 0
    button.keepScreenOn = false
    button.setText(R.string.song_open)
    try {
      wheel?.fold()
      runway?.hide()
    } catch (ignored: IllegalStateException) { }
    onActive(false)
  }

  fun close() {
    available(false)
    try { session.scene.activitySpace.removeOriginChangedListener(originChanged) } catch (_: RuntimeException) { }
    button.setOnClickListener(null)
    button.setOnLongClickListener(null)
    runway = null
    wheel = null
  }

  companion object {
    /** How long a song that waits keeps the display on with no key played. */
    const val IDLE_MS = 120_000L
    private const val GATE_COORD_VERSION = 2
    /** The hit line moves this many millimetres at a tap, and the runway this many along the keys. */
    const val LINE_STEP = 5
    const val SLIDE_STEP = 2
    const val SLIDE_MOST = 24
    /** A tap on the panel at the keys within this long of a key played is the playing hand, not a tap. */
    const val TAP_GUARD_MS = 400L
    /** Nor is one this soon after a song is laid out, while the hands are on their way to the keys, */
    const val LAID_OUT_GUARD_MS = 1500L
    /** or this soon after its result is put up, as they are lifted from its last note. */
    const val RESULT_GUARD_MS = 700L
    /** Marks a best time through as counting the notes in time. */
    private const val IN_TIME = "t"
    /** A run of right keys is counted aloud from this many on, and cheered at every so many more. */
    const val STREAK_SHOWN = 5
    const val CHEER_EVERY = 10
    /** How long the wheel rests on a song before its tune is heard, and how much of the tune. */
    const val TUNE_WAIT_MS = 450L
    /** How hard a key is taken to have been played on a keyboard that does not say. */
    private const val UNKNOWN_FORCE = .6f
  }
}

/** Score position in grid ticks. A late frame skips stale clicks instead of playing a burst. */
internal fun SongRun.metronomeBeat(now: Long): Int {
  val elapsed = now - (end - straightTimeFor(chart.eighths))
  if (elapsed < 0 || now >= end || waiting) return -1
  val spacing = chart.beatUnits
  // Invert straightTimeFor's nearest-ms rounding to find the latest tick already due.
  val rate = bpm * spacing
  val position = ((elapsed * rate + (rate - 1) / 2) / 60_000L).toInt()
  val beat = position - (position - chart.pickup).mod(spacing)
  return if (beat >= 0 && elapsed - straightTimeFor(beat) in 0..90) beat else -1
}

internal enum class SongRepeat(val label: Int) {
  ONCE(R.string.song_once), LOOP(R.string.song_loop), RAMP(R.string.song_ramp)
}

/** The tempo belongs to this loop. It never changes the player's preferred practice speed. */
internal class SongLoop(startSpeed: Int, private val ramp: Boolean) {
  var speed = startSpeed
    private set
  var pass = 1
    private set

  fun advance(run: SongRun, pace: SongPace): SongPace {
    pass++
    if (!ramp || pace != SongPace.PRACTICE) return pace
    // A clean pass has every note in the timing window and no extra key.
    if (run.close == run.due.size && run.extra == 0) {
      speed = SongPace.PRACTICE_SPEEDS.firstOrNull { it > speed } ?: 100
    }
    return if (speed == 100) SongPace.FULL else pace
  }
}
