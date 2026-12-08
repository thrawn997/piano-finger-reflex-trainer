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
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.scenecore.scene
import androidx.xr.scenecore.GltfModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.nio.file.Paths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Owns song input, clock and scene only while the player is in Songs: first at the wheel of songs that
 * goes round the hub behind the keys, then playing the one chosen there, and back at the wheel after.
 */
internal class SpatialSongs(
  private val activity: MainActivity,
  private val session: Session,
  /**
   * Where the keys are for this hand, or null with the reason said when songs cannot be put anywhere
   * yet. It is told which song was asked for, if one was, so that it can be started when they can.
   */
  private val placement: (SongHand, Pair<SongChart, SongPace>?) -> SongPlacement?,
  private val onActive: (Boolean) -> Unit,
  private val status: (Int) -> Unit,
) : Choreographer.FrameCallback {
  private val button = activity.findViewById<Button>(R.id.studioSongs)
  private val clock = Choreographer.getInstance()
  private val settings = activity.getSharedPreferences("songs", Context.MODE_PRIVATE)
  private val library = SongChart.library
  private val models = mutableMapOf<String, GltfModel>()
  private var runway: SongRunway? = null
  private var wheel: SongCarousel? = null
  /** The wheel could not be made on this device: the plain list of songs stands in for it. */
  private var noWheel = false
  /** The keys as they were found, and as the player has since moved the hit line on them. */
  private var found: SongPlacement? = null
  private var where: SongPlacement? = null
  private var preparing: Job? = null
  private var dialog: Dialog? = null
  private var run: SongRun? = null
  private var pace = SongPace.PRACTICE
  private var shownHand = SongHand.NONE
  private var finished = false
  /** Whether Songs has the keys: at the wheel, or playing. */
  var active = false
    private set
  private var available = false
  private var front = 0
  private var shownBeat = -1
  private var lastMark: SongRun.Mark? = null
  private var markUntil = 0L
  private var displayedNext = -1
  private var displayedWaiting = false
  private var displayedMark: SongRun.Mark? = null
  private var displayedCount = -1
  /** When a key was last played in this song, or when it began. */
  private var lastPress = 0L
  /** When the next note of the tune at the front of the wheel is to sound, or 0 when none is. */
  private var tuneAt = 0L
  private var tuneNote = 0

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
    button.setOnClickListener {
      when {
        !active -> if (noWheel) pickSong() else open()
        run != null && !finished -> toWheel()
        else -> stop()
      }
    }
    // The plain list the wheel replaced, kept for a device on which the wheel will not show.
    button.setOnLongClickListener { if (active) false else { pickSong(); true } }
  }

  fun available(show: Boolean) {
    available = show
    button.visibility = if (show) View.VISIBLE else View.GONE
    if (!show) stop()
  }

  private fun pickSong(fromWheel: Boolean = false) {
    tuneAt = 0
    dialog = MaterialAlertDialogBuilder(activity)
      .setTitle(R.string.song_choose)
      .setItems(library.map { "${it.title} · ${it.composer}" }.toTypedArray()) { _, index ->
        if (fromWheel && browsing) {
          wheel?.choose(index)
          chosen(true)
        } else if (!fromWheel) pickTempo(library[index])
      }
      .setNegativeButton(android.R.string.cancel, null).show()
  }

  /** Whose finger numbers to show. An earlier version kept only whether to show the right hand's first one. */
  private fun hand(): SongHand {
    val stored = settings.getString("fingers", null) ?: return if (settings.getBoolean("openingRightFinger", false)) SongHand.RIGHT else SongHand.NONE
    return SongHand.values().firstOrNull { it.name == stored } ?: SongHand.NONE
  }

  private var parallel
    get() = settings.getBoolean("parallelLanes", false)
    set(value) = settings.edit().putBoolean("parallelLanes", value).apply()

  /** How far up the keys the hit line is, and how far the runway has been moved along them, in millimetres. */
  private var gate
    get() = settings.getInt("gate", Math.round(SongPlacement.GATE * 1000))
    set(value) = settings.edit().putInt("gate", value).apply()
  private var slide
    get() = settings.getInt("slide", 0)
    set(value) = settings.edit().putInt("slide", value).apply()

  /** The most notes played in a song at this pace, and how many of them on time, or null before the first time through. */
  internal fun best(chart: SongChart, pace: SongPace): Pair<Int, Int>? {
    val parts = settings.getString("best/${chart.title}/${pace.name}", null)?.split('/') ?: return null
    val played = parts.getOrNull(0)?.toIntOrNull() ?: return null
    return played to (parts.getOrNull(1)?.toIntOrNull() ?: 0)
  }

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
    val path = CheckBox(activity).apply { setText(R.string.song_parallel); isChecked = parallel }
    val options = LinearLayout(activity).apply {
      orientation = LinearLayout.VERTICAL
      addView(fingers)
      addView(path)
    }
    val paces = SongPace.values()
    val labels = paces.map { pace ->
      val label = when (pace) {
        SongPace.STEP -> activity.getString(R.string.song_step)
        SongPace.PRACTICE -> activity.getString(R.string.song_practice_tempo, pace.bpm(chart))
        SongPace.FULL -> activity.getString(R.string.song_full_tempo, pace.bpm(chart))
      }
      best(chart, pace)?.let { activity.getString(R.string.song_best, label, it.first, chart.notes.size) } ?: label
    }
    dialog = MaterialAlertDialogBuilder(activity).setTitle(chart.title).setView(options)
      .setItems(labels.toTypedArray()) { _, index ->
        val chosen = fingers.findViewById<View>(fingers.checkedRadioButtonId)?.tag as? SongHand ?: SongHand.NONE
        settings.edit().putString("fingers", chosen.name).apply()
        parallel = path.isChecked
        start(chart, paces[index])
      }.setNegativeButton(android.R.string.cancel, null).show()
  }

  /** The song being played or just finished, for starting it again where it has to stop for a moment. */
  fun playing(): Pair<SongChart, SongPace>? = if (active) run?.let { it.chart to pace } else null

  /** Opens Songs at the wheel, or goes back to it from a song. */
  fun open() {
    if (active && runway != null && preparing?.isActive != true) toWheel() else enter(null)
  }

  /** Plays a song straight away, opening Songs for it if need be. */
  fun start(chart: SongChart, pace: SongPace) = enter(chart to pace)

  private fun enter(song: Pair<SongChart, SongPace>?) {
    if (!available) return
    found = placement(hand(), song) ?: return
    clock.removeFrameCallback(this)
    preparing?.cancel()
    run = null
    finished = false
    tuneAt = 0
    active = true
    onActive(true)
    button.setText(if (song == null) R.string.song_close else R.string.song_stop)
    status(R.string.song_loading)
    preparing = activity.lifecycleScope.launch {
      try {
        if (runway == null) {
          for (asset in ASSETS) {
            if (asset !in models) models[asset] = GltfModel.create(session, Paths.get("studio/$asset.glb"))
          }
          val board = SongRunway(activity, session, models, {
            val previous = run
            if (finished && previous != null) play(previous.chart, pace)
          }, { if (finished) toWheel() }, { if (run != null && !finished) toWheel() })
          runway = board
        }
        if (wheel == null && !noWheel) {
          // A song asked for by name can be played without the wheel, so the wheel is not allowed to stop it.
          try {
            wheel = SongCarousel(activity, session, runway!!.stage, library, sign) { pick(it) }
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
    wheel?.place(board.hubOnStage)
    button.removeCallbacks(checkOrigin)
    if (at.parent === session.scene.activitySpace) button.postDelayed(checkOrigin, 1000L)
  }

  private fun play(chart: SongChart, pace: SongPace) {
    val board = runway ?: return
    val at = where ?: return
    val hand = hand()
    val bpm = pace.bpm(chart)
    this.pace = pace
    shownHand = hand
    finished = false
    tuneAt = 0
    front = library.indexOf(chart).coerceAtLeast(0)
    wheel?.fold()
    board.begin(chart, hand, parallel)
    val now = SystemClock.elapsedRealtime()
    run = SongRun(chart, at.base, bpm, now, pace.waits)
    shownBeat = -1
    lastMark = null
    displayedNext = -1
    displayedMark = null
    displayedCount = -1
    displayedWaiting = false
    lastPress = now
    button.keepScreenOn = true
    button.setText(R.string.song_stop)
    status(if (pace.waits) R.string.song_instructions_step else R.string.song_instructions)
    DiagLog.log("song", "${chart.title}, ${if (pace.waits) "step by step" else "$bpm BPM"}, base MIDI ${at.base}, " +
      "${chart.notes.size} notes, fingers ${hand.name.lowercase()}, hit line ${Math.round(at.gate * at.scale * 1000)} mm up the keys, ${if (parallel) "parallel lanes" else "hub path"}" +
      if (at.adjustable && slide != 0) ", moved $slide mm along them" else "")
    // The count-in is on the readout from the first, and not what was last there.
    run?.let { step(it, board, now, ValueAnimator.areAnimatorsEnabled()) }
  }

  /** To the wheel: on opening Songs, and from a song that is over or has been stopped, with that song still at the front. */
  private fun toWheel() {
    val board = runway ?: return
    // With no wheel to go back to, the song is put away as it was before there was one.
    val ring = wheel ?: return stop()
    if (!finished) run?.let { DiagLog.log("song", "${it.chart.title} stopped: ${it.matched}/${it.due.size} played") }
    run = null
    finished = false
    button.keepScreenOn = false
    button.setText(R.string.song_close)
    board.browse()
    ring.show(front)
    chosen(false)
    status(R.string.song_browse)
    DiagLog.log("song", "at the wheel of songs, ${library[front].title} at the front")
  }

  /** A different song is at the front of the wheel, or something said about it has changed. */
  private fun chosen(tune: Boolean) {
    val board = runway ?: return
    val ring = wheel ?: return
    front = ring.chosen
    val chart = library[front]
    if (parallel) board.prepareParallel()
    board.lanes(chart)
    val paces = SongPace.values().map { pace ->
      val record = best(chart, pace)
      when {
        pace.waits -> activity.getString(R.string.song_pace_step) to activity.getString(R.string.song_pace_step_detail)
        else -> activity.getString(if (pace.full) R.string.song_pace_full else R.string.song_pace_practice) to
          if (record == null) activity.getString(R.string.song_pace_bpm, pace.bpm(chart))
          else activity.getString(R.string.song_pace_bpm_best, pace.bpm(chart), record.first, chart.notes.size)
      }
    }
    val fingers = activity.getString(when (hand()) {
      SongHand.NONE -> R.string.song_fingers_off
      SongHand.RIGHT -> R.string.song_fingers_right_hand
      SongHand.LEFT -> R.string.song_fingers_left_hand
    })
    ring.deck.show(chart.title, activity.getString(R.string.song_card_detail, chart.composer, front + 1, library.size), paces, fingers,
      where?.takeIf { it.adjustable }?.let { activity.getString(R.string.song_adjust_line, Math.round(it.gate * 1000), slide) }, parallel)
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
      if (browsing) play(library[wheel?.chosen ?: return], pace)
    }
    override fun choose() {
      if (browsing && dialog?.isShowing != true) pickSong(fromWheel = true)
    }
    override fun path() {
      if (browsing) {
        parallel = !parallel
        chosen(false)
      }
    }
    override fun fingers() = nextFingers()
    override fun close() = stop()
    override fun nudge(line: Int, slide: Int) = this@SpatialSongs.nudge(line, slide)
  }

  private fun turn(by: Int) {
    if (!browsing) return
    wheel?.turn(by)
    runway?.hurry(SystemClock.elapsedRealtime())
    chosen(true)
  }

  /** A card on the wheel was tapped: it comes round to the front. Only the buttons on the sign start a song. */
  private fun pick(index: Int) {
    if (!browsing || index == wheel?.chosen) return
    wheel?.choose(index)
    runway?.hurry(SystemClock.elapsedRealtime())
    chosen(true)
  }

  private fun nextFingers() {
    if (!browsing) return
    val next = SongHand.values().let { it[(hand().ordinal + 1) % it.size] }
    settings.edit().putString("fingers", next.name).apply()
    // With two octaves lined up each hand has its own: the runway goes where that hand plays.
    placement(next, null)?.let {
      found = it
      lay()
    }
    chosen(false)
  }

  private fun nudge(line: Int, slide: Int) {
    if (!browsing || where?.adjustable != true) return
    gate = (gate + line * LINE_STEP).coerceIn(Math.round(SongPlacement.GATE_MIN * 1000), Math.round(SongPlacement.GATE_MAX * 1000))
    this.slide = (this.slide + slide * SLIDE_STEP).coerceIn(-SLIDE_MOST, SLIDE_MOST)
    lay()
    chosen(false)
    DiagLog.log("song", "adjusted by hand: hit line $gate mm up the keys, moved ${this.slide} mm along them")
  }

  fun press(midi: Int, eventAt: Long): Boolean {
    if (!active) return false
    val playing = run ?: return true
    if (finished) return true
    val now = SystemClock.elapsedRealtime()
    lastPress = now
    if (!button.keepScreenOn) button.keepScreenOn = true
    val mark = playing.press(midi, eventAt) ?: return true
    try {
      runway?.feedback(midi, mark.rightKey, now)
      showMark(mark, now)
      updateCue(playing, now, force = true)
      runway?.draw(playing, now, ValueAnimator.areAnimatorsEnabled())
    } catch (e: RuntimeException) { failed(e) }
    return true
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
    if (playing != null && !finished) step(playing, board, now, animate)
    // Last, so that the hub swells in the same frame as the note that leaves it.
    board.spin(now, animate && !finished && playing?.waiting != true && dialog?.isShowing != true)
    clock.postFrameCallback(this)
  }

  /** The opening two bars of the song at the front of the wheel, a note at a time, the hub swelling with each. */
  private fun tune(now: Long) {
    if (tuneAt == 0L || now < tuneAt) return
    val ring = wheel
    if (ring == null || !browsing) { tuneAt = 0; return }
    if (ring.turning) { tuneAt = now + TUNE_WAIT_MS; return }
    val chart = library[ring.chosen]
    val previewEnd = chart.pickup + chart.meter.eighths * 2
    val note = chart.notes.getOrNull(tuneNote)?.takeIf { it.eighth < previewEnd }
    if (note == null) { tuneAt = 0; return }
    activity.studioSongTone((where?.base ?: 60) + note.semitone)
    runway?.swell(now)
    tuneNote++
    val after = chart.notes.getOrNull(tuneNote)?.takeIf { it.eighth < previewEnd }
    tuneAt = if (after == null) 0 else now + chart.timeFor(after.eighth - note.eighth)
  }

  private fun step(playing: SongRun, board: SongRunway, now: Long, animate: Boolean) {
    val waiting = playing.hold(now)
    if (waiting && button.keepScreenOn && now - lastPress > IDLE_MS) {
      // A song that waits would otherwise hold the display on for ever. The display may rest now; the song
      // waits on for as long as the device keeps the app in view, and ends with it if it is put away.
      button.keepScreenOn = false
      DiagLog.log("song", "${playing.chart.title} has waited ${IDLE_MS / 1000} s for a key: no longer keeping the display on")
    }
    val missed = playing.expire(now)
    board.draw(playing, now, animate)
    if (now >= playing.end) {
      finished = true
      button.keepScreenOn = false
      button.setText(R.string.song_close)
      val result = if (playing.extra == 0) activity.getString(R.string.song_result, playing.matched, playing.due.size, playing.perfect)
        else activity.getString(R.string.song_result_wrong, playing.matched, playing.due.size, playing.perfect, playing.extra)
      val before = best(playing.chart, pace)
      // A song that waits is always played through: there is nothing to beat in that.
      val better = !pace.waits && playing.matched > 0 &&
        (before == null || playing.matched > before.first || (playing.matched == before.first && playing.perfect > before.second))
      if (better) settings.edit().putString("best/${playing.chart.title}/${pace.name}", "${playing.matched}/${playing.perfect}").apply()
      board.finished(if (better && before != null) activity.getString(R.string.song_best_yet, result) else result)
      status(R.string.song_over)
      DiagLog.log("song", "${playing.chart.title} finished${if (pace.waits) " step by step" else " at ${playing.bpm} BPM"}: " +
        "${playing.matched}/${playing.due.size} played, ${playing.perfect} on time, ${playing.extra} wrong keys" + if (better) ", the best yet" else "")
      activity.updateLogCopy()
      return
    }
    val count = playing.countdown(now)
    if (count > 0 && count != shownBeat) {
      shownBeat = count
      activity.studioSongTone(if (count == 1) 84 else 79)
    }
    if (missed) showMark(SongRun.Mark.MISSED, now)
    updateCue(playing, now)
  }

  /** A verdict belongs to the previous strike. The large line always tells the player what comes next. */
  private fun updateCue(playing: SongRun, now: Long, force: Boolean = false) {
    if (now >= markUntil) lastMark = null
    val mark = lastMark
    val count = playing.countdown(now)
    var next = playing.nextExpired
    while (next < playing.due.size && playing.hit(next)) next++
    if (!force && next == displayedNext && playing.waiting == displayedWaiting && count == displayedCount && mark == displayedMark) return
    displayedNext = next
    displayedWaiting = playing.waiting
    displayedCount = count
    displayedMark = mark
    val status = when {
      mark != null -> activity.getString(markText(mark), playing.matched, playing.due.size)
      count > 0 -> activity.getString(R.string.song_count, count)
      else -> activity.getString(R.string.song_progress, playing.chart.title, playing.matched, playing.due.size)
    }
    val note = playing.chart.notes.getOrNull(next)
    val cue = if (note == null) activity.getString(R.string.song_phrase_end) else {
      val name = noteName(playing.baseMidi + note.semitone)
      val finger = playing.chart.finger(next, shownHand == SongHand.RIGHT)
      val what = when {
        shownHand == SongHand.NONE -> name
        finger == null -> activity.getString(if (shownHand == SongHand.RIGHT) R.string.song_right_hand else R.string.song_left_hand, name)
        else -> activity.getString(if (shownHand == SongHand.RIGHT) R.string.song_note_right else R.string.song_note_left, name, finger)
      }
      activity.getString(if (playing.waiting) R.string.song_waiting else R.string.song_next, what)
    }
    runway?.label(status, cue)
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
    if (!finished) run?.let { DiagLog.log("song", "${it.chart.title} stopped: ${it.matched}/${it.due.size} played") }
    run = null
    finished = false
    active = false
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
    /** The hit line moves this many millimetres at a tap, and the runway this many along the keys. */
    const val LINE_STEP = 5
    const val SLIDE_STEP = 2
    const val SLIDE_MOST = 24
    /** How long the wheel rests on a song before its tune is heard, and how much of the tune. */
    const val TUNE_WAIT_MS = 450L
    private val PITCH_NAMES = listOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")
    val ASSETS = listOf("song_pad", "song_pad_narrow", "song_ray", "song_ribbon", "song_release", "song_hub", "song_note", "song_hit", "song_retry", "song_brackets") + (1..5).map { "song_finger_$it" }
  }
}
