package com.pianoreflex.trainer

import android.content.Context
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** MIDI reports the notes being played, but does not generally advertise the two end keys. */
internal class KeyboardRangeUi(private val activity: MainActivity, row: View) {
  private val prefs = activity.getSharedPreferences("songKeyboard", Context.MODE_PRIVATE)
  private val summary = row.findViewById<TextView>(R.id.songRangeSummary)
  private val detect = row.findViewById<Button>(R.id.detectSongRange)
  private var devices = emptyList<String>()
  private var dialog: AlertDialog? = null
  private var capture: ((Int) -> Unit)? = null
  private val swallowed = mutableSetOf<Pair<String, Int>>()
  // With no instrument attached, a preset is the default for as-yet unknown instruments.
  private val profile get() = devices.singleOrNull()?.let { "device/$it" } ?: "default"
  val keys: IntRange? get() {
    val packed = prefs.getInt(profile, prefs.getInt("default", -1))
    return (packed / 128..packed % 128).takeIf(SongKeyboard::valid)
  }

  init {
    row.findViewById<Button>(R.id.setSongRange).setOnClickListener { choose() }
    detect.setOnClickListener { listen() }
    refresh()
  }

  fun connected(names: List<String>) {
    if (devices == names) return
    dismiss()
    swallowed.clear()
    devices = names.toList()
    refresh()
  }

  private fun refresh() {
    detect.isEnabled = devices.size == 1
    val info = keys?.let { describe(it) } ?: activity.getString(R.string.song_range_auto)
    summary.text = activity.getString(if (devices.size == 1) R.string.song_range_current else R.string.song_range_default, info)
  }

  private fun describe(range: IntRange): String {
    fun pitch(n: Int) = RoadView.name(n) + (n / 12 - 1)
    return activity.getString(R.string.song_range_label, range.last - range.first + 1,
      pitch(range.first), pitch(range.last), range.first, range.last)
  }

  private fun save(range: IntRange?) {
    prefs.edit {
      if (range == null) remove(profile) else putInt(profile, range.first * 128 + range.last)
    }
    refresh()
    DiagLog.log("song", "keyboard range ${keys ?: "automatic"}")
    activity.songKeyboardChanged()
  }

  private fun choose() {
    val options = SongKeyboard.presets.map(::describe) + activity.getString(R.string.song_range_custom) +
      activity.getString(R.string.song_range_reset)
    dialog = MaterialAlertDialogBuilder(activity).setTitle(R.string.song_range_set)
      .setItems(options.toTypedArray()) { _, which ->
        when (which) {
          SongKeyboard.presets.size -> custom()
          options.lastIndex -> save(null)
          else -> save(SongKeyboard.presets[which])
        }
      }.setNegativeButton(android.R.string.cancel, null).show()
  }

  private fun custom() {
    fun field(label: Int, value: Int?) = EditText(activity).apply {
      setHint(label)
      inputType = InputType.TYPE_CLASS_NUMBER
      value?.let { setText(String.format(java.util.Locale.ROOT, "%d", it)) }
    }
    val low = field(R.string.song_range_low, keys?.first)
    val high = field(R.string.song_range_high, keys?.last)
    val form = LinearLayout(activity).apply {
      orientation = LinearLayout.VERTICAL
      val pad = (resources.displayMetrics.density * 24).toInt()
      setPadding(pad, 0, pad, 0)
      addView(low)
      addView(high)
    }
    val entry = MaterialAlertDialogBuilder(activity).setTitle(R.string.song_range_custom)
      .setMessage(R.string.song_range_help).setView(form)
      .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).show()
    dialog = entry
    entry.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
      val range = (low.text.toString().toIntOrNull() ?: -1)..(high.text.toString().toIntOrNull() ?: -1)
      if (SongKeyboard.valid(range)) {
        save(range)
        entry.dismiss()
      } else high.error = activity.getString(R.string.song_range_invalid)
    }
  }

  private fun listen() {
    var low: Int? = null
    var result: IntRange? = null
    val listener = MaterialAlertDialogBuilder(activity).setTitle(R.string.song_range_detect)
      .setMessage(R.string.song_range_first)
      .setNegativeButton(android.R.string.cancel, null).setNeutralButton(R.string.song_range_retry, null)
      .setPositiveButton(android.R.string.ok, null).show()
    dialog = listener
    val confirm = listener.getButton(AlertDialog.BUTTON_POSITIVE)
    confirm.isEnabled = false
    confirm.setOnClickListener {
      val range = result ?: return@setOnClickListener
      if (dialog === listener) {
        save(range)
        dismiss()
      }
    }
    listener.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
      low = null
      result = null
      confirm.isEnabled = false
      listener.setMessage(activity.getString(R.string.song_range_first))
    }
    listener.setOnDismissListener { if (dialog === listener) capture = null }
    capture = { note ->
      val first = low
      if (first == null) {
        low = note
        listener.setMessage(activity.getString(R.string.song_range_last, note))
      } else if (result == null) {
        val range = first..note
        if (SongKeyboard.valid(range)) {
          result = range
          listener.setMessage(describe(range))
          confirm.isEnabled = true
        } else listener.setMessage(activity.getString(R.string.song_range_invalid))
      }
    }
  }

  fun noteOn(device: String, note: Int): Boolean {
    val hear = capture ?: return false
    if (dialog?.isShowing != true) return false
    swallowed.add(device to note)
    hear(note)
    return true
  }

  fun noteOff(device: String, note: Int) = swallowed.remove(device to note)

  fun dismiss() {
    capture = null
    dialog?.dismiss()
    dialog = null
  }
}
