package com.pianoreflex.trainer

import android.content.Context
import android.content.DialogInterface
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.widget.Button
import android.widget.CheckBox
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
  private val placement: (SongChart) -> SongPlacement?,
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
  private var finished = false
  var active = false
    private set
  private var available = false
  private var shownBeat = -1
  private var lastMark: SongRun.Mark? = null
  private var markUntil = 0L
  private var displayedNext = -1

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

  private fun pickTempo(chart: SongChart) {
    val slow = chart.bpm * 3 / 4
    val finger = CheckBox(activity).apply {
      id = R.id.songFingerHint
      setText(R.string.song_opening_finger)
      isChecked = settings.getBoolean("openingRightFinger", false)
    }
    dialog = MaterialAlertDialogBuilder(activity).setTitle(chart.title).setView(finger)
      .setItems(arrayOf(activity.getString(R.string.song_practice_tempo, slow),
        activity.getString(R.string.song_full_tempo, chart.bpm))) { _, index ->
        settings.edit().putBoolean("openingRightFinger", finger.isChecked).apply()
        start(chart, if (index == 0) slow else chart.bpm)
      }.setNegativeButton(android.R.string.cancel, null).show()
  }

  fun start(chart: SongChart, bpm: Int) {
    if (!available) return
    val where = placement(chart) ?: return
    finished = false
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
          runway = SongRunway(activity, session, models) {
            val previous = run
            if (finished && previous != null) start(previous.chart, previous.bpm)
          }
        }
        runway!!.place(where, chart, settings.getBoolean("openingRightFinger", false))
        button.removeCallbacks(checkOrigin)
        if (where.parent === session.scene.activitySpace) button.postDelayed(checkOrigin, 1000L)
        val now = SystemClock.elapsedRealtime()
        run = SongRun(chart, where.base, bpm, now)
        shownBeat = -1
        lastMark = null
        displayedNext = -1
        button.keepScreenOn = true
        status(R.string.song_instructions)
        DiagLog.log("song", "${chart.title}, $bpm BPM, base MIDI ${where.base}, ${chart.notes.size} notes")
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
    val mark = playing.press(midi, eventAt) ?: return true
    val now = SystemClock.elapsedRealtime()
    try {
      runway?.feedback(midi, mark != SongRun.Mark.WRONG, now)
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
    val missed = playing.expire(now)
    board.draw(playing, now)
    if (now >= playing.end) {
      finished = true
      button.keepScreenOn = false
      button.setText(R.string.song_close)
      board.label(activity.getString(R.string.song_result, playing.matched, playing.due.size, playing.perfect),
        activity.getString(R.string.song_replay, playing.due.size - playing.matched, playing.extra), true)
      DiagLog.log("song", "${playing.chart.title} finished: ${playing.matched}/${playing.due.size} hit, ${playing.perfect} perfect, ${playing.extra} extra")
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
        if (next != displayedNext || lastMark != null) {
          displayedNext = next
          lastMark = null
          val detail = if (next == playing.due.size) activity.getString(R.string.song_phrase_end)
            else activity.getString(R.string.song_next, noteName(playing.baseMidi + playing.chart.notes[next].semitone),
              playing.matched, playing.due.size)
          board.label(playing.chart.title, detail)
        }
      }
    }
    clock.postFrameCallback(this)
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
    if (!finished) run?.let { DiagLog.log("song", "${it.chart.title} stopped: ${it.matched}/${it.due.size} hit") }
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
    val ASSETS = listOf("song_lane", "song_note", "song_hit", "song_retry", "song_brackets", "song_finger_1", "song_finger_3")
  }
}
