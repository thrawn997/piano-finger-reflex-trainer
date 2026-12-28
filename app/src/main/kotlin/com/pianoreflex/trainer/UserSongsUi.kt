package com.pianoreflex.trainer

import android.content.ActivityNotFoundException
import android.content.DialogInterface
import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AlertDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutorService

/**
 * Phone Settings controller for importing, previewing and deleting custom Standard MIDI (`.mid`)
 * arrangements stored privately under `filesDir/user-songs/`.
 */
internal class UserSongsUi @JvmOverloads constructor(
  private val activity: MainActivity,
  private val io: ExecutorService,
  private val ui: Handler,
  private val store: UserSongStore = UserSongStore(File(activity.filesDir, STORE_DIR)),
) {
  private val host: StudioHost = activity.studioHost()
  private val previewToken = Any()
  private var groupSongs: LinearLayout? = null
  private var statusView: TextView? = null
  private var activeDialog: AlertDialog? = null

  /** Attaches the Custom MIDI songs card and imported-song rows to Settings' [group]. */
  fun bind(group: LinearLayout, launcher: ActivityResultLauncher<Array<String>>) {
    groupSongs = group
    group.removeAllViews()
    val header = LayoutInflater.from(activity).inflate(R.layout.row_custom_songs, group, false)
    group.addView(header)
    statusView = header.findViewById(R.id.tvMidiSongsStatus)
    header.findViewById<MaterialButton>(R.id.btnMidiImport).setOnClickListener {
      launchPicker(launcher)
    }
    refreshList()
  }

  /** Opens Android's document picker for `.mid` files. */
  fun launchPicker(launcher: ActivityResultLauncher<Array<String>>) {
    try {
      launcher.launch(MIDI_MIME_TYPES)
    } catch (_: ActivityNotFoundException) {
      activity.snack(activity.getString(R.string.data_no_app))
    }
  }

  /** Handles the document URI returned by Android's `OpenDocument` picker. */
  fun onDocumentPicked(uri: Uri?) {
    if (uri == null || io.isShutdown) return
    io.execute {
      try {
        val bytes = readUriBytes(uri)
        val summary = MidiImporter.inspect(bytes)
        if (summary.tracks.isEmpty()) {
          throw IllegalArgumentException("MIDI file contains no melodic tracks")
        }
        val title = extractDisplayTitle(uri)
        ui.post {
          if (activity.isFinishing || activity.isDestroyed) return@post
          showImportDialog(bytes, summary, title)
        }
      } catch (e: Exception) {
        DiagLog.log("midi", "MIDI import failed: ${e.message ?: e.javaClass.simpleName}")
        ui.post {
          if (activity.isFinishing || activity.isDestroyed) return@post
          activity.snack(activity.getString(R.string.midi_song_import_failed))
        }
      }
    }
  }

  /** Reloads imported songs from private storage and refreshes the Settings rows. */
  fun refreshList() {
    val group = groupSongs ?: return
    val items = store.loadAll()
    statusView?.text = if (items.isEmpty()) {
      activity.getString(R.string.midi_songs_empty)
    } else {
      activity.resources.getQuantityString(R.plurals.midi_songs_count, items.size, items.size)
    }
    while (group.childCount > 1) {
      group.removeViewAt(group.childCount - 1)
    }
    val inflater = LayoutInflater.from(activity)
    val titleCounts = items.groupingBy { it.title }.eachCount()
    for (chart in items) {
      val details = formatMeta(chart)
      val label = if (titleCounts[chart.title] == 1) chart.title else "${chart.title} · $details"
      val row = inflater.inflate(R.layout.row_custom_song_item, group, false)
      row.tag = chart.id
      row.findViewById<TextView>(R.id.tvMidiSongTitle).text = chart.title
      row.findViewById<TextView>(R.id.tvMidiSongMeta).text = details
      val preview = row.findViewById<MaterialButton>(R.id.btnMidiSongPreview)
      preview.contentDescription = activity.getString(R.string.midi_song_preview_desc, label)
      preview.setOnClickListener { previewChart(chart.toSongChart()) }
      val delete = row.findViewById<MaterialButton>(R.id.btnMidiSongDelete)
      delete.contentDescription = activity.getString(R.string.midi_song_delete_desc, label)
      delete.setOnClickListener { confirmDelete(chart, label) }
      group.addView(row)
    }
    SettingsRows.shapeGroup(group)
  }

  /** Plays the opening notes of [chart] through the app synth, stopping any earlier preview. */
  fun previewChart(chart: SongChart) {
    stopPreview()
    if (!host.soundOn()) {
      activity.snack(activity.getString(R.string.midi_song_preview_sound_off))
      return
    }
    val groups = groupPreviewNotes(chart.notes, PREVIEW_STEPS)
    if (groups.isEmpty()) return
    val baseMidi = chart.originalBase ?: if (chart.twoHands) 48 else 60
    val firstEighth = groups[0][0].eighth
    fun play(group: List<SongNote>) {
      for (note in group) host.songTone(baseMidi + note.semitone, chart.force(note), chart.rings(note))
    }
    play(groups[0])
    val now = SystemClock.uptimeMillis()
    for (i in 1 until groups.size) {
      val group = groups[i]
      val delayMs = chart.timeFor(group[0].eighth - firstEighth).coerceIn(1L, PREVIEW_MAX_MS)
      ui.postAtTime({
        if (!activity.isFinishing && !activity.isDestroyed) play(group)
      }, previewToken, now + delayMs)
    }
  }

  /** Cancels any scheduled preview tones immediately. */
  fun stopPreview() {
    ui.removeCallbacksAndMessages(previewToken)
  }

  /** Releases preview callbacks and dismisses any open import or delete dialog. */
  fun dispose() {
    stopPreview()
    activeDialog?.dismiss()
    activeDialog = null
  }

  private fun showImportDialog(bytes: ByteArray, summary: MidiImporter.MidiSummary, defaultTitle: String) {
    stopPreview()
    activeDialog?.dismiss()
    host.panelNeeded("to import a MIDI song")

    val content = LayoutInflater.from(activity).inflate(R.layout.dialog_midi_import, null)
    val tvInfo = content.findViewById<TextView>(R.id.tvMidiImportInfo)
    val etTitle = content.findViewById<EditText>(R.id.etMidiImportTitle)
    val rgMode = content.findViewById<RadioGroup>(R.id.rgMidiImportMode)
    val rbTwoHands = content.findViewById<RadioButton>(R.id.rbMidiTwoHands)
    val keepRange = content.findViewById<android.widget.CheckBox>(R.id.keepMidiRange)
    keepRange.setOnCheckedChangeListener { _, _ -> stopPreview() }
    val trackSection = content.findViewById<LinearLayout>(R.id.midiTrackSection)
    val rgTracks = content.findViewById<RadioGroup>(R.id.rgMidiImportTracks)

    tvInfo.text = activity.resources.getQuantityString(
      R.plurals.midi_import_info,
      summary.tracks.size,
      summary.bpm,
      meterLabel(summary.meter),
      summary.tracks.size,
    )
    etTitle.setText(defaultTitle)
    etTitle.setSelection(defaultTitle.length)

    val allowTwoHands = canImportTwoHands(summary)
    rbTwoHands.isEnabled = allowTwoHands
    val startTwoHands = allowTwoHands && defaultTwoHands(summary)
    rgMode.check(if (startTwoHands) R.id.rbMidiTwoHands else R.id.rbMidiSingleLine)

    val defaultTrack = defaultMelodyTrackIndex(summary.tracks)
    if (summary.tracks.size > 1) {
      val minH = Math.round(Ui.dp(activity, 48f))
      for (track in summary.tracks) {
        val labelName = track.name.ifBlank { activity.getString(R.string.midi_import_track_unnamed, track.index + 1) }
        val rb = RadioButton(activity).apply {
          id = View.generateViewId()
          tag = track.index
          minHeight = minH
          text = activity.resources.getQuantityString(
            R.plurals.midi_import_track_option,
            track.noteCount,
            labelName,
            track.noteCount,
          )
        }
        rgTracks.addView(rb, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (track.index == defaultTrack) rgTracks.check(rb.id)
      }
    }

    fun syncTrackVisibility() {
      val showTracks = summary.tracks.size > 1 && rgMode.checkedRadioButtonId == R.id.rbMidiSingleLine
      trackSection.visibility = if (showTracks) View.VISIBLE else View.GONE
    }
    syncTrackVisibility()
    rgMode.setOnCheckedChangeListener { _, _ ->
      stopPreview()
      syncTrackVisibility()
    }
    rgTracks.setOnCheckedChangeListener { _, _ -> stopPreview() }

    fun selectedTrackIndex(): Int? = if (summary.tracks.size <= 1) {
      summary.tracks.firstOrNull()?.index
    } else {
      rgTracks.findViewById<View>(rgTracks.checkedRadioButtonId)?.tag as? Int ?: defaultTrack
    }

    val dialog = MaterialAlertDialogBuilder(activity)
      .setTitle(R.string.midi_import_dialog_title)
      .setView(content)
      .setPositiveButton(R.string.midi_import_confirm, null)
      .setNeutralButton(R.string.midi_song_preview, null)
      .setNegativeButton(R.string.cancel, null)
      .create()

    dialog.setOnDismissListener {
      stopPreview()
      if (activeDialog === dialog) activeDialog = null
    }
    activeDialog = dialog
    dialog.show()

    dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
      val twoHands = rgMode.checkedRadioButtonId == R.id.rbMidiTwoHands
      val previewTitle = etTitle.text.toString().trim().ifEmpty { defaultTitle }
      val trackIdx = if (twoHands) null else selectedTrackIndex()
      try {
        val preview = buildArrangement(bytes, PREVIEW_ID, previewTitle, twoHands, trackIdx, keepRange.isChecked)
        previewChart(preview.toSongChart())
      } catch (e: IllegalArgumentException) {
        DiagLog.log("midi", "MIDI preview failed: ${e.message}")
        activity.snack(activity.getString(if (keepRange.isChecked) R.string.midi_range_failed else R.string.midi_song_import_failed))
      }
    }

    dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
      val chosenTitle = etTitle.text.toString().trim()
      if (chosenTitle.isEmpty()) {
        etTitle.error = activity.getString(R.string.midi_import_title_required)
        return@setOnClickListener
      }
      val twoHands = rgMode.checkedRadioButtonId == R.id.rbMidiTwoHands
      val trackIdx = if (twoHands) null else selectedTrackIndex()
      val imported = try {
        val id = MidiImporter.makeId(chosenTitle, bytes)
        buildArrangement(bytes, id, chosenTitle, twoHands, trackIdx, keepRange.isChecked)
      } catch (e: IllegalArgumentException) {
        DiagLog.log("midi", "MIDI import failed: ${e.message}")
        activity.snack(activity.getString(if (keepRange.isChecked) R.string.midi_range_failed else R.string.midi_song_import_failed))
        return@setOnClickListener
      }
      stopPreview()
      dialog.dismiss()
      saveImported(imported)
    }
  }

  private fun saveImported(chart: MidiImporter.ImportedChart) {
    if (io.isShutdown) return
    io.execute {
      val saved = store.saveImport(chart)
      if (saved != null) {
        val noteCount = saved.toSongChart().notes.size
        DiagLog.log(
          "midi",
          "imported MIDI song '${chart.title}' (${saved.id}, ${if (chart.twoHands) "two hands" else "single line"}, ${chart.bpm} BPM, $noteCount notes)",
        )
      } else {
        DiagLog.log("midi", "MIDI import failed: could not save ${chart.id}")
      }
      ui.post {
        if (activity.isFinishing || activity.isDestroyed) return@post
        if (saved != null) {
          refreshList()
          activity.snack(activity.getString(R.string.midi_song_imported, chart.title))
        } else {
          activity.snack(activity.getString(R.string.midi_song_import_failed))
        }
      }
    }
  }

  private fun confirmDelete(chart: MidiImporter.ImportedChart, label: String) {
    stopPreview()
    activeDialog?.dismiss()
    host.panelNeeded("to confirm deleting an imported song")
    val dialog = MaterialAlertDialogBuilder(activity)
      .setTitle(R.string.midi_song_delete_title)
      .setMessage(activity.getString(R.string.midi_song_delete_body, label))
      .setNegativeButton(R.string.cancel, null)
      .setPositiveButton(R.string.delete_confirm) { _, _ -> deleteChart(chart) }
      .create()
    dialog.setOnDismissListener {
      if (activeDialog === dialog) activeDialog = null
    }
    activeDialog = dialog
    dialog.show()
  }

  private fun deleteChart(chart: MidiImporter.ImportedChart) {
    stopPreview()
    val deleted = store.delete(chart.id)
    if (deleted) {
      DiagLog.log("midi", "deleted imported MIDI song '${chart.title}' (${chart.id})")
      refreshList()
      activity.snack(activity.getString(R.string.midi_song_deleted, chart.title))
    } else {
      refreshList()
    }
  }

  private fun readUriBytes(uri: Uri): ByteArray {
    val stream = activity.contentResolver.openInputStream(uri)
      ?: throw IOException("Could not open selected file")
    stream.use { input ->
      val out = ByteArrayOutputStream()
      val buf = ByteArray(8192)
      var total = 0
      while (true) {
        val n = input.read(buf)
        if (n < 0) break
        total += n
        if (total > MAX_MIDI_BYTES) {
          throw IllegalArgumentException("MIDI file exceeds ${MAX_MIDI_BYTES / 1024} KB limit")
        }
        out.write(buf, 0, n)
      }
      return out.toByteArray()
    }
  }

  private fun extractDisplayTitle(uri: Uri): String {
    var displayName: String? = null
    try {
      activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) displayName = cursor.getString(0)
      }
    } catch (_: RuntimeException) {
    }
    val raw = displayName?.takeIf { it.isNotBlank() }
      ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
    return titleFromFilename(raw, activity.getString(R.string.midi_song_default_title))
  }

  private fun formatMeta(chart: MidiImporter.ImportedChart): String {
    val details = activity.getString(
      if (chart.twoHands) R.string.midi_song_meta_two_hands else R.string.midi_song_meta_single,
      chart.bpm,
      meterLabel(chart.meter),
    )
    val label = chart.melodyTrack?.let { activity.getString(R.string.midi_import_track_unnamed, it + 1) + " · " + details }
      ?: details
    val base = chart.originalBase ?: return label
    val span = chart.toSongChart().extent
    return activity.getString(R.string.midi_range_details, label, base + span.first, base + span.last)
  }

  private fun meterLabel(meter: SongMeter): String = when (meter) {
    SongMeter.COMMON -> "4/4"
    SongMeter.WALTZ -> "3/4"
    SongMeter.JIG -> "6/8"
  }

  companion object {
    const val STORE_DIR = "user-songs"
    const val MAX_MIDI_BYTES = 2 * 1024 * 1024
    const val PREVIEW_STEPS = 8
    const val PREVIEW_MAX_MS = 10_000L
    private const val PREVIEW_ID = "user-preview"
    val MIDI_MIME_TYPES = arrayOf("audio/midi", "audio/x-midi", "application/octet-stream", "*/*")
    private val MIDI_EXTENSION = Regex("\\.midi?$", RegexOption.IGNORE_CASE)
    private val WHITESPACE = Regex("\\s+")

    internal fun titleFromFilename(raw: String?, fallback: String): String {
      if (raw.isNullOrBlank()) return fallback
      val stripped = MIDI_EXTENSION.replace(raw.trim(), "")
        .replace('_', ' ')
        .replace(WHITESPACE, " ")
        .trim()
      return stripped.ifEmpty { fallback }
    }

    internal fun canImportTwoHands(summary: MidiImporter.MidiSummary): Boolean {
      if (summary.tracks.size >= 2) return true
      val only = summary.tracks.singleOrNull() ?: return false
      return only.minMidi < only.maxMidi
    }

    internal fun defaultTwoHands(summary: MidiImporter.MidiSummary): Boolean {
      if (summary.tracks.size >= 2) return true
      val only = summary.tracks.singleOrNull() ?: return false
      return only.minMidi < MidiImporter.DEFAULT_SPLIT_MIDI && only.maxMidi >= MidiImporter.DEFAULT_SPLIT_MIDI
    }

    internal fun defaultMelodyTrackIndex(tracks: List<MidiImporter.TrackInfo>): Int? {
      if (tracks.isEmpty()) return null
      val maxCount = tracks.maxOf { it.noteCount }
      return tracks.maxBy { track ->
        val mid = (track.minMidi + track.maxMidi) / 2.0
        val density = minOf(1.0, track.noteCount / maxOf(1.0, maxCount * 0.25))
        mid + 12.0 * density
      }.index
    }

    internal fun buildArrangement(
      bytes: ByteArray,
      id: String,
      title: String,
      twoHands: Boolean,
      trackIndex: Int?,
      keepRange: Boolean = false,
    ): MidiImporter.ImportedChart = if (twoHands) {
      MidiImporter.importTwoHands(bytes, id = id, title = title, keepRange = keepRange)
    } else {
      MidiImporter.importSingleLine(bytes, id = id, title = title, trackIndex = trackIndex, keepRange = keepRange)
    }

    internal fun groupPreviewNotes(notes: List<SongNote>, maxSteps: Int): List<List<SongNote>> {
      if (notes.isEmpty() || maxSteps <= 0) return emptyList()
      val groups = ArrayList<MutableList<SongNote>>(minOf(notes.size, maxSteps))
      for (note in notes) {
        val last = groups.lastOrNull()
        if (last != null && last[0].eighth == note.eighth) {
          last += note
        } else {
          if (groups.size >= maxSteps) break
          groups += mutableListOf(note)
        }
      }
      return groups
    }
  }
}
