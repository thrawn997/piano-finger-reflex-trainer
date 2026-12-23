package com.pianoreflex.trainer

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import androidx.core.content.edit
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.scenecore.scene
import androidx.xr.scenecore.GltfModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.nio.file.Paths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Owns song input, clock and scene only while the player is in Songs: first at the wheel of songs that
 * goes round the hub behind the keys, then playing the one chosen there, and back at the wheel after.
 */
internal class SpatialSongs(
  private val activity: MainActivity,
  private val session: Session,
  /**
   * Where the keys are for this hand (or both octaves for a two-hand song), or null with the reason
   * said when songs cannot be put anywhere yet. It is told which song was asked for, if one was, so
   * that it can be started when they can.
   */
  private val placement: (SongHand, Pair<SongChart, SongPace>?, Boolean) -> SongPlacement?,
  private val onActive: (Boolean) -> Unit,
  private val status: (Int) -> Unit,
) : Choreographer.FrameCallback {
  private val host: StudioHost = activity.studioHost()
  private val button = activity.findViewById<Button>(R.id.studioSongs)
  private val clock = Choreographer.getInstance()
  private val settings = activity.getSharedPreferences("songs", Context.MODE_PRIVATE)
  private val history = SongHistory(settings)
  private val userStore = UserSongStore(File(activity.filesDir, UserSongsUi.STORE_DIR))
  private var library: List<SongChart> = buildLibrary(userStore.loadSongCharts())
  private var catalogCache: SongCatalog? = null
  private val catalog: SongCatalog get() = catalogCache ?: SongCatalog(library).also { catalogCache = it }
  private val models = mutableMapOf<String, GltfModel>()
  private var runway: SongRunway? = null
  private var wheel: SongCarousel? = null
  /** The wheel could not be made on this device: the plain list of songs stands in for it. */
  private var noWheel = false
  /** The keys as they were found, and as the player has since moved the hit line on them. */
  private var found: SongPlacement? = null
  private var where: SongPlacement? = null
  private var placedTwoHands = false
  private var preparing: Job? = null
  private var dialog: Dialog? = null
  private var run: SongRun? = null
  private val strikeTimes = SongStrikeTimes()
  private var pace = SongPace.PRACTICE
  private var repeatMode = SongRepeat.ONCE
  private var loop: SongLoop? = null
  private var shownHand = SongHand.NONE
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
  private var lastMark: SongRun.Mark? = null
  /** Wrong keys of the run they were counted in, by where they lay from the key wanted: next down, next up, further off. */
  private var strayFor: SongRun? = null
  private val stray = IntArray(3)
  private var markUntil = 0L
  private var displayedNext = -1
  private var displayedMatched = -1
  private var displayedWaiting = false
  private var displayedMark: SongRun.Mark? = null
  private var displayedCount = -1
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
    val userCount = library.size - SongChart.library.size
    if (userCount > 0) DiagLog.log("song", "loaded $userCount imported MIDI song(s) from user store")
  }

  /** Reloads imported MIDI arrangements from app-private storage and refreshes the carousel if changed. */
  internal fun reloadUserSongs(): Boolean {
    val updated = buildLibrary(userStore.loadSongCharts())
    if (sameLibrary(library, updated)) return false
    val currentId = library.getOrNull(front)?.id
    library = updated
    val rebuilt = SongCatalog(updated)
    catalogCache = rebuilt
    most.clear()
    val keptIndex = currentId?.let { id -> updated.indexOfFirst { it.id == id } }?.takeIf { it >= 0 }
    front = keptIndex
      ?: history.recentIds.firstNotNullOfOrNull { id -> updated.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
      ?: 0
    if (keptIndex == null) part = -1
    wheel?.updateCatalog(rebuilt, front)
    if (browsing) chosen(false)
    val userCount = updated.size - SongChart.library.size
    DiagLog.log("song", "reloaded song library: ${SongChart.library.size} built-in, $userCount imported MIDI")
    return true
  }

  private fun buildLibrary(userSongs: List<SongChart>): List<SongChart> {
    if (userSongs.isEmpty()) return SongChart.library
    val builtInIds = SongChart.library.mapTo(HashSet()) { it.id }
    val uniqueUser = userSongs.filter { it.id !in builtInIds }
    return if (uniqueUser.isEmpty()) SongChart.library else SongChart.library + uniqueUser
  }

  private fun sameLibrary(a: List<SongChart>, b: List<SongChart>): Boolean {
    if (a === b) return true
    if (a.size != b.size) return false
    for (i in a.indices) {
      val x = a[i]
      val y = b[i]
      if (x === y) continue
      if (x.id != y.id || x.title != y.title || x.composer != y.composer ||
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

  private fun playerName(hand: NoteHand) = activity.getString(when (hand) {
    NoteHand.NONE -> R.string.song_play_both
    NoteHand.RIGHT -> R.string.song_play_right
    NoteHand.LEFT -> R.string.song_play_left
  })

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

  private var showMap
    get() = settings.getBoolean("keyMap", false)
    set(value) = settings.edit().putBoolean("keyMap", value).apply()

  private var parallel
    get() = settings.getBoolean("parallelLanes", true)
    set(value) = settings.edit().putBoolean("parallelLanes", value).apply()

  /** How the notes come when not down parallel lanes. A player who had chosen the hub gets the swoop until they choose again. */
  private var way: SongWay
    get() = try { SongWay.valueOf(settings.getString("way", null) ?: SongWay.SWOOP.name) } catch (e: IllegalArgumentException) { SongWay.SWOOP }
    set(value) = settings.edit { putString("way", value.name) }

  private fun pathName(isParallel: Boolean = parallel, songWay: SongWay = way) = activity.getString(when {
    isParallel -> R.string.song_parallel
    songWay == SongWay.SWOOP -> R.string.song_swoop
    songWay == SongWay.FAN -> R.string.song_fan
    else -> R.string.song_hub_path
  })

  private fun nextPath(isParallel: Boolean, songWay: SongWay): Pair<Boolean, SongWay> = when {
    isParallel -> false to SongWay.SWOOP
    songWay == SongWay.SWOOP -> false to SongWay.FAN
    songWay == SongWay.FAN -> false to SongWay.HUB
    else -> true to songWay
  }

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
  private fun slot(chart: SongChart, pace: SongPace, at: Int = speed) =
    "${chart.id}/${pace.name}" + (if (chart.arrangement == null) "" else "/${chart.player.name}") +
      if (pace.full || at == SongPace.PRACTICE_SPEED) "" else "@$at"

  /** The most stars a song has been played for at this pace, at the practice speed that is set. A part of a song keeps none: -1. */
  internal fun stars(chart: SongChart, pace: SongPace): Int =
    if (chart.whole != null) -1 else settings.getInt("stars/" + slot(chart, pace), 0)

  /** The most stars a song has at any pace and speed, for its card. Kept, since the cards ask at every frame of a turn. */
  private val most = HashMap<SongChart, Int>()
  private fun mostStars(chart: SongChart) = most.getOrPut(chart) {
    SongPace.values().maxOf { pace -> SongPace.PRACTICE_SPEEDS.maxOf { settings.getInt("stars/" + slot(chart, pace, it), 0) } }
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

  private fun record(chart: SongChart, pace: SongPace): Record? {
    val parts = settings.getString("best/" + slot(chart, pace), null)?.split('/') ?: return null
    val played = parts.getOrNull(0)?.toIntOrNull() ?: return null
    return Record(played, parts.getOrNull(1)?.toIntOrNull() ?: 0, parts.getOrNull(2) == IN_TIME)
  }

  /**
   * The most notes played in a song at this pace and the practice speed that is set, and how many of them
   * in time, or null before the first time through.
   */
  internal fun best(chart: SongChart, pace: SongPace): Pair<Int, Int>? = record(chart, pace)?.let { it.played to it.timed }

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
    var selectedParallel = parallel
    var selectedWay = way
    val path = Button(activity).apply {
      id = R.id.songNotePath
      fun refresh() { text = activity.getString(R.string.song_path) + ": " + pathName(selectedParallel, selectedWay) }
      refresh()
      setOnClickListener {
        val (p, w) = nextPath(selectedParallel, selectedWay)
        selectedParallel = p
        selectedWay = w
        refresh()
      }
    }
    val map = CheckBox(activity).apply { setText(R.string.song_key_map); isChecked = showMap }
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
      addView(map)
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
        parallel = selectedParallel
        way = selectedWay
        showMap = map.isChecked
        if (chart.twoHands) player = selected
        start(chart, paces[index])
      }.setNegativeButton(android.R.string.cancel, null).show()
  }

  /** The song being played or just finished, for starting it again where it has to stop for a moment. */
  fun playing(): Pair<SongChart, SongPace>? = if (active && !listening) run?.let { it.chart to pace } else null

  /** Opens Songs at the wheel, or goes back to it from a song. */
  fun open() {
    reloadUserSongs()
    if (active && runway != null && preparing?.isActive != true) toWheel() else enter(null)
  }

  private var weakPart: SongChart? = null
  // A part offers help at the keys. Keep waiting for a learner who chose Step by step.
  private val retryPace get() = if (pace.waits) SongPace.STEP else SongPace.PRACTICE

  /** Plays a song straight away, opening Songs for it if need be. */
  fun start(chart: SongChart, pace: SongPace) = enter(chart to pace)

  private fun enter(song: Pair<SongChart, SongPace>?) {
    if (!available) return
    reloadUserSongs()
    val wide = song?.first?.spanTwoOctaves ?: library[front].spanTwoOctaves
    found = placement(hand(), song, wide) ?: return
    placedTwoHands = wide
    clock.removeFrameCallback(this)
    preparing?.cancel()
    run = null
    loop = null
    repeatMode = SongRepeat.ONCE
    weakPart = null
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
          for (asset in ASSETS) {
            if (asset in models) continue
            try {
              models[asset] = GltfModel.create(session, Paths.get("studio/$asset.glb"))
            } catch (e: Exception) {
              if (e is CancellationException || (asset != STREAK_STAR && asset !in ACCENTS)) throw e
              DiagLog.log("song", "playing without $asset: $e")
            }
          }
          DiagLog.log("song", "runway accents ${ACCENTS.count { it in models }}/${ACCENTS.size}")
          // What these are tapped on is over the keys, where the hands are.
          val board = SongRunway(activity, session, models, {
            val previous = run
            if (finished && previous != null && meant("Again")) play(previous.chart, pace)
          }, {
            val previous = run
            if (finished && previous != null && meant("Next")) play(following(previous.chart), pace)
          }, { if (finished && meant("Songs")) toWheel() }, {
            if (run != null && !finished && meant("Stop")) {
              DiagLog.log("song", "Stop tapped on the panel at the keys")
              toWheel()
            }
          }, {
            val target = weakPart
            if (finished && target != null && meant("Part")) play(target, retryPace)
          })
          runway = board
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
          song != null -> play(song.first, song.second)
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

  /** Puts the runway and the wheel where the keys are, with the hit line where the player has it. */
  private fun lay() {
    val board = runway ?: return
    val at = (found ?: return).nudged(gate / 1000f, slide / 1000f)
    where = at
    board.place(at)
    wheel?.place(board.hubOnStage, at.adjustable)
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

  /** What comes after a song: the next one round the wheel. After a part, the next part, and after the last of them the whole song. */
  private fun following(chart: SongChart): SongChart {
    val target = chart.arrangement ?: chart
    val song = chart.whole ?: return library[(library.indexOfFirst { it.id == target.id }.coerceAtLeast(0) + 1).mod(library.size)]
    return song.parts.getOrNull(chart.part + 1) ?: song
  }

  private fun play(score: SongChart, pace: SongPace, listen: Boolean = false, cycle: SongLoop? = null) {
    val chart = score.forPlayer(if (listen) NoteHand.NONE else player)
    val board = runway ?: return
    val hand = hand()
    if (placedTwoHands != chart.spanTwoOctaves) {
      placement(hand, null, chart.spanTwoOctaves)?.let {
        found = it
        placedTwoHands = chart.spanTwoOctaves
        lay()
      }
    }
    val at = where ?: return
    loop = cycle
    val repeated = cycle != null && cycle.pass > 1
    val bpm = pace.bpm(chart, cycle?.speed ?: speed)
    val song = chart.whole ?: chart.arrangement ?: chart
    this.pace = pace
    listening = listen
    shownHand = hand
    weakPart = null
    finished = false
    stopListPreview()
    front = library.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
    part = if (chart.whole != null) chart.part else -1
    if (!repeated) {
      history.remember(song.id)
      wheel?.fold()
    }
    board.begin(chart, hand, parallel, showMap, way)
    val now = SystemClock.elapsedRealtime()
    strikeTimes.reset()
    val offset = if (pace.waits || listen) 0 else TimingCalibration.clamp(host.timingOffsetMs())
    run = SongRun(chart, at.base, bpm, now, pace.waits, offset)
    // A song that waits waits at its first note anyway, and one that plays itself needs no hands.
    armed = !pace.waits && !listen && !repeated
    shownBeat = -1
    lastTick = -1
    lastMark = null
    displayedNext = -1
    displayedMatched = -1
    displayedMark = null
    displayedCount = -1
    displayedWaiting = false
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
      "${chart.notes.size} notes, fingers ${hand.name.lowercase()}, hit line ${Math.round(at.gate * at.scale * 1000)} mm up the keys, ${if (parallel) "parallel lanes" else when (way) { SongWay.SWOOP -> "swooping in from the sides"; SongWay.FAN -> "straight in from the sides"; SongWay.HUB -> "hub path" }}" +
      (if (parallel || way == SongWay.HUB) "" else ", from ${Math.round(SongLane.FAR_BACK * at.scale * 100)} cm behind it and ${run?.farApproachMs} ms on their way") +
      (if (at.adjustable && slide != 0) ", moved $slide mm along them" else "") +
      if (offset != 0) ", timing offset ${if (offset > 0) "+" else ""}$offset ms" else "")
    if (chart.arrangement != null) DiagLog.log("song", "player ${chart.player}, ${chart.notes.size} notes, " +
      "accompaniment ${chart.accompaniment.size} notes, sound ${host.soundOn()}")
    if (armed) {
      // Laid out, its first key(s) marked, and nothing moving until the player is there.
      board.ready(chart)
      val readyTitle = activity.getString(R.string.song_ready_title, song.title, bpm)
      val readyDetail = activity.getString(R.string.song_ready)
      val firstEighth = chart.notes[0].eighth
      val opening = chart.notes.indices.takeWhile { chart.notes[it].eighth == firstEighth }
      board.label(readyTitle, readyDetail, chart, opening)
    } else {
      // The count-in is on the readout from the first, and not what was last there.
      run?.let { step(it, board, now, ValueAnimator.areAnimatorsEnabled()) }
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
    weakPart = null
    finished = false
    armed = false
    listening = false
    button.keepScreenOn = false
    button.setText(R.string.song_close)
    board.browse()
    // The hub went to the song's own keys while it was played: the wheel is back at its one place.
    ring.place(board.hubOnStage)
    ring.show(front)
    chosen(false)
    status(R.string.song_browse)
    DiagLog.log("song", "at the wheel of songs, ${library[front].title} at the front" + wheelPlace())
  }

  /** Where along the keys the wheel stands, for the log: the same whatever song is at the front. */
  private fun wheelPlace(): String {
    val at = where ?: return ""
    val along = at.wheelWhite ?: return ""
    return String.format(java.util.Locale.US, ", the wheel %.1f white keys up from the lowest C of the keyboard", StudioKeys.whiteIndex(at.base) + along)
  }

  /** A song left before its end. */
  private fun left(it: SongRun) = DiagLog.log("song", when {
    listening -> "${named(it.chart)} stopped while listening"
    armed -> "${named(it.chart)} put away before a key was played"
    else -> "${named(it.chart)} stopped: ${it.matched}/${it.due.size} played, $strikeTimes"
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
    if (where?.adjustable == true && placedTwoHands != song.spanTwoOctaves) {
      placement(hand(), null, song.spanTwoOctaves)?.let {
        found = it
        placedTwoHands = song.spanTwoOctaves
        lay()
      }
    }
    if (parallel) board.prepareParallel()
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
    val partLine = when {
      song.parts.isEmpty() -> null
      chart.whole == null -> activity.getString(R.string.song_whole)
      else -> activity.getString(R.string.song_part_bars, chart.part + 1, song.parts.size, chart.bars.first, chart.bars.last)
    }
    val fingers = activity.getString(when (hand()) {
      SongHand.NONE -> R.string.song_fingers_off
      SongHand.RIGHT -> R.string.song_fingers_right_hand
      SongHand.LEFT -> R.string.song_fingers_left_hand
    })
    ring.deck.show(song.title, detail, paces, SongPace.values().map { stars(chart, it) }, partLine, fingers,
      pathName(), activity.getString(R.string.song_speed_value, speed), showMap,
      where?.takeIf { it.adjustable }?.let { activity.getString(R.string.song_adjust_line, Math.round(it.gate * 1000), slide) }, repeatMode,
      if (song.twoHands) playerName(player) else null, favorited = history.isFavorite(song.id))
    if (tune) {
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
      play(chosenChart(), pace, cycle = cycle)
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
      if (browsing) play(chosenChart(), SongPace.PRACTICE, listen = true)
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
      if (browsing) {
        // Round the four ways: parallel lanes, swooping in from the sides, straight in from the sides, the hub.
        val (p, w) = nextPath(parallel, way)
        parallel = p
        way = w
        chosen(false)
      }
    }
    override fun keyMap() {
      if (!browsing) return
      showMap = !showMap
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
    runway?.hurry(SystemClock.elapsedRealtime())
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
    runway?.hurry(SystemClock.elapsedRealtime())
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
    runway?.hurry(SystemClock.elapsedRealtime())
    host.uiTick(1)
    chosen(true)
  }

  private fun nextFingers() {
    if (!browsing) return
    val next = SongHand.values().let { it[(hand().ordinal + 1) % it.size] }
    settings.edit().putString("fingers", next.name).apply()
    val wide = chosenChart().spanTwoOctaves
    // With two octaves lined up each hand has its own: the runway goes where that hand plays.
    placement(next, null, wide)?.let {
      found = it
      placedTwoHands = wide
      lay()
    }
    chosen(false)
  }

  /** Told of each key played in a song and how it was judged, and whether it made a run of right keys worth a cheer. */
  var onMark: ((Int, SongRun.Mark, Boolean) -> Unit)? = null

  /** Told when a song finishes with stars earned and its base MIDI C, for celebratory keyboard fireworks. */
  var onFinishStars: ((Int, Int) -> Unit)? = null

  /** The keys have been found a little way from where they were: everything at them goes where they are. */
  fun keysMoved() {
    val board = runway ?: return
    if (!active) return
    val wide = run?.chart?.spanTwoOctaves ?: chosenChart().spanTwoOctaves
    placement(hand(), null, wide)?.let {
      found = it
      placedTwoHands = wide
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

  fun press(midi: Int, eventAt: Long, velocity: Int = 0): Boolean {
    if (!active) return false
    val playing = run ?: return true
    val now = SystemClock.elapsedRealtime()
    lastKey = now
    if (finished) return true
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
      try { runway?.let { step(counted, it, now, ValueAnimator.areAnimatorsEnabled()) } } catch (e: RuntimeException) { failed(e) }
      return true
    }
    // A song that plays itself is only to be heard: playing along with it is neither right nor wrong.
    if (listening) return true
    val mark = playing.press(midi, eventAt) ?: return true
    if (mark == SongRun.Mark.WRONG) strayed(playing, midi)
    try {
      if (playing.waits && mark.rightKey) for (tone in playing.partnerMidis(now)) host.songTone(tone)
      val cheered = mark.rightKey && playing.streak % CHEER_EVERY == 0
      val touch = velocity.coerceIn(0, 127)
      runway?.feedback(midi, mark.rightKey, now, mark, playing.cleanPhrase && !cheered, if (cheered) 0 else touch)
      if (cheered) {
        runway?.cheer(now, midi, playing.straightTimeFor(playing.chart.beatUnits))
        host.uiTick(5)
      }
      onMark?.invoke(midi, mark, cheered)
      showMark(mark, now)
      updateCue(playing, now, force = true)
      runway?.draw(playing, now, ValueAnimator.areAnimatorsEnabled())
      strikeTimes.record(SystemClock.elapsedRealtime() - eventAt, touch)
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

  private fun showMark(mark: SongRun.Mark, now: Long) {
    lastMark = mark
    markUntil = now + 450
  }

  private fun markText(mark: SongRun.Mark) = when (mark) {
    SongRun.Mark.PERFECT -> R.string.song_perfect
    SongRun.Mark.EARLY -> R.string.song_early
    SongRun.Mark.LATE -> R.string.song_late
    SongRun.Mark.AHEAD -> R.string.song_ahead
    SongRun.Mark.BEHIND -> R.string.song_behind
    SongRun.Mark.WAITED -> R.string.song_waited
    SongRun.Mark.WRONG -> R.string.song_wrong
    SongRun.Mark.MISSED -> R.string.song_missed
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
    if (playing != null && !finished) {
      if (!armed) step(playing, board, now, animate)
      else if (button.keepScreenOn && now - lastPress > IDLE_MS) {
        // Left laid out with nobody at the keys, it does not hold the display on for ever either.
        button.keepScreenOn = false
        DiagLog.log("song", "${named(playing.chart)} has waited ${IDLE_MS / 1000} s to be started: no longer keeping the display on")
      }
    }
    // Last, so that the hub swells in the same frame as the note that leaves it. It rests while the song waits for the player.
    board.spin(now, animate && !finished && !armed && run?.waiting != true && dialog?.isShowing != true,
      hot = (playing?.streak ?: 0) >= CHEER_EVERY)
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
        val nextDelay = playPreviewStep(chart, if (chart.twoHands) 48 else 60)
        if (nextDelay == 0L) stopListPreview(browser) else button.postDelayed(this, nextDelay)
      }
    }
    dialogPreview = task
    if (delay == 0L) task.run() else button.postDelayed(task, delay)
  }

  /**
   * Sounds the next chord or note group of [chart] at [tuneNote] from [base], returning the delay in ms
   * until the following group within its opening two bars, or 0 when the preview has ended.
   */
  private fun playPreviewStep(chart: SongChart, base: Int): Long {
    val previewEnd = chart.pickup + chart.barUnits * 2
    val note = chart.notes.getOrNull(tuneNote)?.takeIf { it.eighth < previewEnd } ?: return 0L
    val eighth = note.eighth
    while (true) {
      val current = chart.notes.getOrNull(tuneNote)?.takeIf { it.eighth == eighth } ?: break
      host.songTone(base + current.semitone)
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
      val base = if (queued.twoHands) 48 else where?.base ?: 60
      val delay = playPreviewStep(queued, base)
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
    val prevNote = tuneNote
    val delay = playPreviewStep(chosenChart(), where?.base ?: 60)
    if (tuneNote > prevNote) runway?.swell(now)
    tuneAt = if (delay == 0L) 0 else now + delay
  }

  /** Listening: each note is sounded for the player as it lands, and its key marked. */
  private fun sound(playing: SongRun, board: SongRunway, now: Long) {
    for (i in playing.nextExpired until playing.due.size) {
      if (playing.due[i] > now) break
      if (playing.hit(i)) continue
      val midi = playing.baseMidi + playing.chart.notes[i].semitone
      playing.press(midi, playing.due[i])
      host.songTone(midi)
      board.feedback(midi, true, now)
    }
  }

  private fun step(playing: SongRun, board: SongRunway, now: Long, animate: Boolean) {
    if (listening) sound(playing, board, now)
    val waiting = playing.hold(now)
    for (tone in playing.partnerMidis(now)) host.songTone(tone)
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
    if (missed) showMark(SongRun.Mark.MISSED, now)
    updateCue(playing, now)
  }

  private fun repeatSong(playing: SongRun, cycle: SongLoop) {
    val nextPace = cycle.advance(playing, pace)
    play(playing.chart, nextPace, cycle = cycle)
  }

  /** The song is over: what it was played for is kept where it is the best yet, and said at the keys. */
  private fun finish(playing: SongRun, board: SongRunway) {
    val chart = playing.chart
    val song = chart.whole
    val cycle = loop
    DiagLog.log("song", strikeTimes.toString())
    // Only a whole piece at full tempo passes through the ordinary record bookkeeping.
    if (cycle != null && (song != null || !pace.full)) return repeatSong(playing, cycle)
    // In time is on time or slightly early or late: what the stars go by.
    var result = if (playing.extra == 0) activity.getString(R.string.song_result, playing.matched, playing.due.size, playing.close)
      else activity.getString(R.string.song_result_wrong, playing.matched, playing.due.size, playing.close, playing.extra)
    if (playing.longest >= STREAK_SHOWN) result = activity.getString(R.string.song_streak, result, playing.longest)
    quietUntil = SystemClock.elapsedRealtime() + RESULT_GUARD_MS
    ignoredTaps = 0
    val before = record(chart, pace)
    // A song that waits is always played through: there the stars are what there is to beat. A part is not kept at all.
    // A best kept by an earlier version is beaten by more notes exactly on time, which is what it counted.
    val better = song == null && !pace.waits && playing.matched > 0 && (before == null || playing.matched > before.played ||
      (playing.matched == before.played && (if (before.inTime) playing.close else playing.perfect) > before.timed))
    val starsKey = "stars/" + slot(chart, pace)
    val starred = settings.contains(starsKey)
    val playedBefore = before != null || starred
    val earned = if (song == null) playing.stars else -1
    val more = song == null && earned > stars(chart, pace)
    if (better || (song == null && (more || !starred))) settings.edit().apply {
      if (better) putString("best/" + slot(chart, pace), "${playing.matched}/${playing.close}/$IN_TIME")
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
    weakPart = playing.worstPart()
    board.finished(headline, result, earned, activity.getString(when {
      song == null -> R.string.song_next_song
      chart.part + 1 < song.parts.size -> R.string.song_next_part
      else -> R.string.song_whole
    }), weakPart?.let {
      if (retryPace.waits) activity.getString(R.string.song_step_part, it.part + 1)
      else activity.getString(R.string.song_practice_part, it.part + 1, retryPace.bpm(it, speed))
    })
    status(R.string.song_over)
    // Shimmering celesta fanfare matched to stars earned, plus golden fireworks sweeping across aligned keys for 3 stars.
    if (earned > 0) {
      host.songFanfare(earned)
      onFinishStars?.invoke(earned, playing.baseMidi)
    }
    DiagLog.log("song", "${named(chart)} finished${if (pace.waits) " step by step" else " at ${playing.bpm} BPM"}: " +
      "${playing.matched}/${playing.due.size} played, ${playing.perfect} on time, ${playing.close} in time, ${playing.extra} wrong keys" +
      (if (strayFor === playing && playing.extra > 0) " (${stray[0]} the next key down from the one wanted, ${stray[1]} the next key up, ${stray[2]} further off)" else "") +
      ", longest run ${playing.longest}" +
      (if (earned >= 0) ", $earned stars" else "") + (if (beaten) ", the best yet" else "") +
      (playing.bias?.let { ", typically ${abs(it)} ms ${if (it < 0) "early" else "late"} (half within ${playing.spread} ms of that)" } ?: ""))
    host.updateLogCopy()
    host.syncStatsCopy()
  }

  /** A verdict belongs to the previous strike. The large line always tells the player what comes next. */
  private fun updateCue(playing: SongRun, now: Long, force: Boolean = false) {
    if (now >= markUntil) lastMark = null
    val mark = lastMark
    val count = playing.countdown(now)
    val group = playing.upcomingGroup()
    val next = group.firstOrNull() ?: playing.due.size
    if (!force && next == displayedNext && playing.matched == displayedMatched && playing.waiting == displayedWaiting &&
      count == displayedCount && mark == displayedMark) return
    displayedNext = next
    displayedMatched = playing.matched
    displayedWaiting = playing.waiting
    displayedCount = count
    displayedMark = mark
    val status = when {
      listening -> activity.getString(R.string.song_listening, playing.chart.title)
      mark != null -> activity.getString(markText(mark), playing.matched, playing.due.size).let {
        if (mark.rightKey && playing.streak >= STREAK_SHOWN) activity.getString(R.string.song_streak, it, playing.streak) else it
      }
      count > 0 && loop != null -> activity.getString(R.string.song_pass_count, loop!!.pass, playing.bpm, count)
      count > 0 -> activity.getString(R.string.song_count, count)
      else -> activity.getString(R.string.song_progress, playing.chart.title, playing.matched, playing.due.size)
    }
    val progress = playing.matched.toFloat() / playing.due.size.coerceAtLeast(1)
    if (playing.chart.twoHands) {
      val leftGroup = group.filter { playing.chart.notes[it].hand == NoteHand.LEFT }
      val rightGroup = group.filter { playing.chart.notes[it].hand == NoteHand.RIGHT }
      val leftIdx = leftGroup.firstOrNull()
      val rightIdx = rightGroup.firstOrNull()
      val cue = when {
        leftIdx != null && rightIdx != null -> {
          val lName = leftGroup.joinToString("+") { noteName(playing.baseMidi + playing.chart.notes[it].semitone) }
          val rName = rightGroup.joinToString("+") { noteName(playing.baseMidi + playing.chart.notes[it].semitone) }
          val lFinger = if (shownHand == SongHand.NONE || leftGroup.size > 1) null else playing.chart.finger(leftIdx, false)
          val rFinger = if (shownHand == SongHand.NONE || rightGroup.size > 1) null else playing.chart.finger(rightIdx, true)
          val what = if (lFinger != null && rFinger != null) {
            activity.getString(R.string.song_both_hands_fingers, lName, lFinger, rName, rFinger)
          } else {
            activity.getString(R.string.song_both_hands, lName, rName)
          }
          activity.getString(if (playing.waiting) R.string.song_waiting else R.string.song_next, what)
        }
        leftIdx != null -> {
          val name = leftGroup.joinToString("+") { noteName(playing.baseMidi + playing.chart.notes[it].semitone) }
          val finger = if (shownHand == SongHand.NONE || leftGroup.size > 1) null else playing.chart.finger(leftIdx, false)
          val what = if (finger == null) activity.getString(R.string.song_left_hand, name)
            else activity.getString(R.string.song_note_left, name, finger)
          activity.getString(if (playing.waiting) R.string.song_waiting else R.string.song_next, what)
        }
        rightIdx != null -> {
          val name = rightGroup.joinToString("+") { noteName(playing.baseMidi + playing.chart.notes[it].semitone) }
          val finger = if (shownHand == SongHand.NONE || rightGroup.size > 1) null else playing.chart.finger(rightIdx, true)
          val what = if (finger == null) activity.getString(R.string.song_right_hand, name)
            else activity.getString(R.string.song_note_right, name, finger)
          activity.getString(if (playing.waiting) R.string.song_waiting else R.string.song_next, what)
        }
        else -> activity.getString(R.string.song_phrase_end)
      }
      runway?.label(status, cue, playing.chart, group, mark.takeIf { !listening }, progress)
      return
    }
    val note = playing.chart.notes.getOrNull(next)
    val cue = if (note == null) activity.getString(R.string.song_phrase_end) else {
      val name = group.joinToString("+") { noteName(playing.baseMidi + playing.chart.notes[it].semitone) }
      val finger = if (group.size > 1) null else playing.chart.finger(next, shownHand == SongHand.RIGHT)
      val what = when {
        shownHand == SongHand.NONE -> name
        finger == null -> activity.getString(if (shownHand == SongHand.RIGHT) R.string.song_right_hand else R.string.song_left_hand, name)
        else -> activity.getString(if (shownHand == SongHand.RIGHT) R.string.song_note_right else R.string.song_note_left, name, finger)
      }
      activity.getString(if (playing.waiting) R.string.song_waiting else R.string.song_next, what)
    }
    runway?.label(status, cue, playing.chart, group, mark.takeIf { !listening }, progress)
  }

  private fun noteName(midi: Int): String {
    val letter = PITCH_NAMES[midi % 12]
    return "$letter${midi / 12 - 1}"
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
    weakPart = null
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
    for (model in models.values) {
      try { model.close() } catch (e: IllegalStateException) { DiagLog.log("song", "song model already unavailable: $e") }
    }
    models.clear()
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
    /** A run of right keys is worth a word from this many on, and the hub leaps at every so many more. */
    const val STREAK_SHOWN = 5
    const val CHEER_EVERY = 10
    /** How long the wheel rests on a song before its tune is heard, and how much of the tune. */
    const val TUNE_WAIT_MS = 450L
    private val PITCH_NAMES = listOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")
    val ACCENTS = listOf("song_perfect", "song_early", "song_late", "song_phrase", "song_hold")
    val STREAK_STAR = Strike.MILESTONE.asset + "_still"
    val ASSETS = listOf("song_pad", "song_ray", "song_ribbon", "song_release", "song_note").flatMap { listOf(it, it + "_black", it + "_left", it + "_left_black") } +
      listOf("song_pad_right", "song_black", "song_hub", "song_hit", "song_retry",
        "song_brackets", "song_brackets_black", "song_brackets_right", "song_brackets_left_black",
        "song_barline", "song_beatline", "song_barline_two", "song_beatline_two", STREAK_STAR) +
      listOf("song_key", "song_key_left", "song_key_ok", "song_key_bad").flatMap { listOf(it, it + "_black") } + (1..5).map { "song_finger_$it" } + ACCENTS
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
