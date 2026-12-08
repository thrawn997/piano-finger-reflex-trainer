package com.pianoreflex.trainer

import android.content.Context
import android.content.DialogInterface
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.widget.Button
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

/** Owns song input, clock and scene only while the player is in Songs. */
internal class SpatialSongs(
  private val activity: MainActivity,
  private val session: Session,
  /** Where the lanes go, or null with the reason said when they cannot be put anywhere yet. */
  private val placement: (SongChart, SongPace, SongHand) -> SongPlacement?,
  private val onActive: (Boolean) -> Unit,
  private val status: (Int) -> Unit,
) : Choreographer.FrameCallback {
  private val button = activity.findViewById<Button>(R.id.studioSongs)
  private val clock = Choreographer.getInstance()
  private val settings = activity.getSharedPreferences("songs", Context.MODE_PRIVATE)
  private val models = mutableMapOf<String, GltfModel>()
  private var runway: SongRunway? = null
  private var preparing: Job? = null
  private var dialog: DialogInterface? = null
  private var run: SongRun? = null
  private var pace = SongPace.PRACTICE
  private var shownHand = SongHand.NONE
  private var finished = false
  var active = false
    private set
  private var available = false
  private var shownBeat = -1
  private var lastMark: SongRun.Mark? = null
  private var markUntil = 0L
  private var displayedNext = -1
  private var displayedWaiting = false
  /** When a key was last played in this song, or when it began. */
  private var lastPress = 0L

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
    button.setOnClickListener { if (active) stop() else pickSong() }
  }

  fun available(show: Boolean) {
    available = show
    button.visibility = if (show) View.VISIBLE else View.GONE
    if (!show) stop()
  }

  private fun pickSong() {
    val library = SongChart.library
    dialog = MaterialAlertDialogBuilder(activity)
      .setTitle(R.string.song_choose)
      .setItems(library.map { "${it.title} · ${it.composer}" }.toTypedArray()) { _, index -> pickTempo(library[index]) }
      .setNegativeButton(android.R.string.cancel, null).show()
  }

  /** Whose finger numbers to show. An earlier version kept only whether to show the right hand's first one. */
  private fun hand(): SongHand {
    val stored = settings.getString("fingers", null) ?: return if (settings.getBoolean("openingRightFinger", false)) SongHand.RIGHT else SongHand.NONE
    return SongHand.values().firstOrNull { it.name == stored } ?: SongHand.NONE
  }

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
    val paces = SongPace.values()
    val labels = paces.map { pace ->
      val label = when (pace) {
        SongPace.STEP -> activity.getString(R.string.song_step)
        SongPace.PRACTICE -> activity.getString(R.string.song_practice_tempo, pace.bpm(chart))
        SongPace.FULL -> activity.getString(R.string.song_full_tempo, pace.bpm(chart))
      }
      best(chart, pace)?.let { activity.getString(R.string.song_best, label, it.first, chart.notes.size) } ?: label
    }
    dialog = MaterialAlertDialogBuilder(activity).setTitle(chart.title).setView(fingers)
      .setItems(labels.toTypedArray()) { _, index ->
        val chosen = fingers.findViewById<View>(fingers.checkedRadioButtonId)?.tag as? SongHand ?: SongHand.NONE
        settings.edit().putString("fingers", chosen.name).apply()
        start(chart, paces[index])
      }.setNegativeButton(android.R.string.cancel, null).show()
  }

  /** The song being played or just finished, for starting it again where it has to stop for a moment. */
  fun playing(): Pair<SongChart, SongPace>? = if (active) run?.let { it.chart to pace } else null

  fun start(chart: SongChart, pace: SongPace) {
    if (!available) return
    val hand = hand()
    val where = placement(chart, pace, hand) ?: return
    val bpm = pace.bpm(chart)
    clock.removeFrameCallback(this)
    preparing?.cancel()
    run = null
    finished = false
    this.pace = pace
    shownHand = hand
    active = true
    onActive(true)
    button.setText(R.string.song_stop)
    status(R.string.song_loading)
    preparing = activity.lifecycleScope.launch {
      try {
        if (runway == null) {
          for (asset in ASSETS) {
            if (asset !in models) models[asset] = GltfModel.create(session, Paths.get("studio/$asset.glb"))
          }
          runway = SongRunway(activity, session, models, {
            val previous = run
            if (finished && previous != null) start(previous.chart, this@SpatialSongs.pace)
          }, { stop() })
        }
        runway!!.place(where, chart, hand)
        button.removeCallbacks(checkOrigin)
        if (where.parent === session.scene.activitySpace) button.postDelayed(checkOrigin, 1000L)
        val now = SystemClock.elapsedRealtime()
        run = SongRun(chart, where.base, bpm, now, pace.waits)
        shownBeat = -1
        lastMark = null
        displayedNext = -1
        displayedWaiting = false
        lastPress = now
        button.keepScreenOn = true
        status(if (pace.waits) R.string.song_instructions_step else R.string.song_instructions)
        DiagLog.log("song", "${chart.title}, ${if (pace.waits) "step by step" else "$bpm BPM"}, base MIDI ${where.base}, " +
          "${chart.notes.size} notes, fingers ${hand.name.lowercase()}")
        frame(now)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        failed(e)
      }
    }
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
      runway?.draw(playing, now)
      showMark(playing, mark, now)
    } catch (e: RuntimeException) { failed(e) }
    return true
  }

  private fun showMark(playing: SongRun, mark: SongRun.Mark, now: Long) {
    lastMark = mark
    markUntil = now + 450
    val message = when (mark) {
      SongRun.Mark.PERFECT -> R.string.song_perfect
      SongRun.Mark.EARLY -> R.string.song_early
      SongRun.Mark.LATE -> R.string.song_late
      SongRun.Mark.AHEAD -> R.string.song_ahead
      SongRun.Mark.BEHIND -> R.string.song_behind
      SongRun.Mark.WAITED -> R.string.song_waited
      SongRun.Mark.WRONG -> R.string.song_wrong
      SongRun.Mark.MISSED -> R.string.song_missed
    }
    runway?.label(playing.chart.title, activity.getString(message, playing.matched, playing.due.size))
  }

  override fun doFrame(frameTimeNanos: Long) {
    try { frame(SystemClock.elapsedRealtime()) } catch (e: RuntimeException) { failed(e) }
  }

  private fun frame(now: Long) {
    val playing = run ?: return
    val board = runway ?: return
    val waiting = playing.hold(now)
    if (waiting && button.keepScreenOn && now - lastPress > IDLE_MS) {
      // A song that waits would otherwise hold the display on for ever. The display may rest now; the song
      // waits on for as long as the device keeps the app in view, and ends with it if it is put away.
      button.keepScreenOn = false
      DiagLog.log("song", "${playing.chart.title} has waited ${IDLE_MS / 1000} s for a key: no longer keeping the display on")
    }
    val missed = playing.expire(now)
    board.draw(playing, now)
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
      board.label(playing.chart.title, activity.getString(R.string.song_count, count))
      activity.studioSongTone(if (count == 1) 84 else 79)
    } else if (count == 0) {
      if (missed) showMark(playing, SongRun.Mark.MISSED, now)
      if (lastMark == null || now >= markUntil) {
        var next = playing.nextExpired
        while (next < playing.due.size && playing.hit(next)) next++
        if (next != displayedNext || waiting != displayedWaiting || lastMark != null) {
          displayedNext = next
          displayedWaiting = waiting
          lastMark = null
          board.label(playing.chart.title, if (next == playing.due.size) activity.getString(R.string.song_phrase_end)
            else nextNote(playing, next, waiting))
        }
      }
    }
    clock.postFrameCallback(this)
  }

  /** What to play next, with its finger where one is shown: "Next E4 · finger 3 · 2/30". */
  private fun nextNote(playing: SongRun, next: Int, waiting: Boolean): String {
    val name = noteName(playing.baseMidi + playing.chart.notes[next].semitone)
    val finger = if (shownHand == SongHand.NONE) null else playing.chart.finger(next, shownHand == SongHand.RIGHT)
    val what = if (finger == null) name else activity.getString(R.string.song_note_finger, name, finger)
    return activity.getString(if (waiting) R.string.song_waiting else R.string.song_next, what, playing.matched, playing.due.size)
  }

  private fun noteName(midi: Int): String {
    val letter = "CDEFGAB"[StudioKeys.whiteIndex(midi) % 7]
    return "$letter${midi / 12 - 1}"
  }

  private fun failed(e: Exception) {
    DiagLog.log("song", "song runway unavailable: $e")
    stop()
    status(R.string.song_unavailable)
  }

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
    button.keepScreenOn = false
    button.setText(R.string.song_open)
    try { runway?.hide() } catch (ignored: IllegalStateException) { }
    onActive(false)
  }

  fun close() {
    available(false)
    try { session.scene.activitySpace.removeOriginChangedListener(originChanged) } catch (_: RuntimeException) { }
    button.setOnClickListener(null)
    runway = null
    for (model in models.values) {
      try { model.close() } catch (e: IllegalStateException) { DiagLog.log("song", "song model already unavailable: $e") }
    }
    models.clear()
  }

  companion object {
    /** How long a song that waits keeps the display on with no key played. */
    const val IDLE_MS = 120_000L
    val ASSETS = listOf("song_lane", "song_note", "song_hit", "song_retry", "song_brackets") + (1..5).map { "song_finger_$it" }
  }
}
