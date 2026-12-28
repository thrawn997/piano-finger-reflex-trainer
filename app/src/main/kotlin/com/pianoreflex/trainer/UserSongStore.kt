package com.pianoreflex.trainer

import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

/**
 * Local file-backed store for user-imported MIDI arrangements under a dedicated directory
 * (for example `File(filesDir, "user-songs")`).
 *
 * Each arrangement is stored as one human-readable UTF-8 key=value `.chart` file written via a
 * temporary sibling file and moved into place with [StandardCopyOption.REPLACE_EXISTING] so
 * overwrites are safe and portable across both Windows and Linux/Android.
 */
internal class UserSongStore(private val dir: File) {

  /**
   * The importer supplies the old file-and-title ID. A previous copy can keep that ID and its
   * records only if it is the same arrangement. Remember the selected track on that first match,
   * even when two tracks happen to produce identical notes. Never recycle an absent legacy ID:
   * there may still be stars for a deleted arrangement.
   */
  fun saveImport(chart: MidiImporter.ImportedChart): MidiImporter.ImportedChart? {
    val variant = when {
      chart.twoHands -> "both"
      chart.melodyTrack != null -> "track-${chart.melodyTrack}"
      else -> return null
    }
    val suffix = if (chart.originalBase != null) "$variant-range" else variant
    val old = load(chart.id)
    val same = old != null && old.copy(melodyTrack = old.melodyTrack ?: chart.melodyTrack) == chart
    val stored = if (same) chart else chart.copy(id = "${chart.id}-$suffix")
    return stored.takeIf { save(it) }
  }

  /** Saves or atomically overwrites [chart] on disk. Returns false if invalid or writing fails. */
  fun save(chart: MidiImporter.ImportedChart): Boolean {
    if (!VALID_ID.matches(chart.id) || chart.title.isBlank()) return false
    try {
      chart.toSongChart().notes
    } catch (_: IllegalArgumentException) {
      return false
    }
    if (dir.exists()) {
      if (!dir.isDirectory) return false
    } else if (!dir.mkdirs() && !dir.isDirectory) {
      return false
    }

    val target = chartFile(chart.id)
    val tmp = File(target.path + TMP_SUFFIX)
    val payload = serialize(chart).toByteArray(StandardCharsets.UTF_8)
    try {
      Files.write(tmp.toPath(), payload)
    } catch (_: IOException) {
      tmp.delete()
      return false
    }
    return moveIntoPlace(tmp, target)
  }

  /** Loads one arrangement by [id], or null if absent or unreadable/corrupt. */
  fun load(id: String): MidiImporter.ImportedChart? {
    if (!VALID_ID.matches(id)) return null
    val file = chartFile(id)
    if (!file.isFile) return null
    return readValidated(file, expectedId = id)
  }

  /**
   * Loads all valid arrangements in [dir], sorted stably by title (case-insensitive) then ID.
   * Any corrupt or unparseable file is silently skipped without throwing.
   */
  fun loadAll(): List<MidiImporter.ImportedChart> {
    if (!dir.isDirectory) return emptyList()
    val files = dir.listFiles { file -> file.isFile && file.name.endsWith(FILE_SUFFIX) } ?: return emptyList()
    val loaded = ArrayList<MidiImporter.ImportedChart>(files.size)
    for (file in files) {
      val stem = file.name.removeSuffix(FILE_SUFFIX)
      if (!VALID_ID.matches(stem)) continue
      val chart = readValidated(file, expectedId = stem)
      if (chart != null) loaded += chart
    }
    loaded.sortWith(compareBy<MidiImporter.ImportedChart>({ it.title.lowercase(Locale.ROOT) }, { it.id }))
    return loaded
  }

  /** Loads all valid arrangements and converts them to [SongChart] instances. */
  fun loadSongCharts(rangeLabel: String? = null, trackLabel: ((Int) -> String)? = null): List<SongChart> = loadAll().map { chart ->
    val title = if (chart.originalBase != null && rangeLabel != null) "${chart.title} · $rangeLabel" else chart.title
    val composer = if (chart.melodyTrack != null && trackLabel != null) trackLabel(chart.melodyTrack) else chart.composer
    chart.copy(title = title, composer = composer).toSongChart()
  }

  /** Updates the display title of the stored arrangement with [id], keeping its ID and notes intact. */
  fun rename(id: String, newTitle: String): Boolean {
    val cleanTitle = newTitle.trim()
    if (!VALID_ID.matches(id) || cleanTitle.isEmpty()) return false
    val existing = load(id) ?: return false
    return save(existing.copy(title = cleanTitle))
  }

  /** Deletes the stored arrangement with [id]. Returns true if a file was removed. */
  fun delete(id: String): Boolean {
    if (!VALID_ID.matches(id)) return false
    val file = chartFile(id)
    return try {
      Files.deleteIfExists(file.toPath())
    } catch (_: IOException) {
      false
    }
  }

  private fun chartFile(id: String): File = File(dir, "$id$FILE_SUFFIX")

  private fun moveIntoPlace(tmp: File, target: File): Boolean {
    return try {
      Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
      true
    } catch (_: IOException) {
      try {
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        true
      } catch (_: IOException) {
        if (tmp.renameTo(target)) {
          true
        } else {
          tmp.delete()
          false
        }
      }
    }
  }

  private fun readValidated(file: File, expectedId: String): MidiImporter.ImportedChart? {
    val text = try {
      String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
    } catch (_: IOException) {
      return null
    }
    val chart = deserialize(text) ?: return null
    if (chart.id != expectedId || chart.title.isBlank()) return null
    return try {
      chart.toSongChart().notes
      chart
    } catch (_: IllegalArgumentException) {
      null
    }
  }

  companion object {
    private const val FORMAT_VERSION = "1"
    private const val FILE_SUFFIX = ".chart"
    private const val TMP_SUFFIX = ".tmp"
    private val VALID_ID = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")

    internal fun serialize(chart: MidiImporter.ImportedChart): String = buildString {
      append("version=").append(FORMAT_VERSION).append('\n')
      append("id=").append(escape(chart.id)).append('\n')
      append("title=").append(escape(chart.title)).append('\n')
      append("composer=").append(escape(chart.composer)).append('\n')
      append("bpm=").append(chart.bpm).append('\n')
      append("meter=").append(chart.meter.name).append('\n')
      append("pickup=").append(chart.pickup).append('\n')
      chart.originalBase?.let { append("originalBase=").append(it).append('\n') }
      if (chart.subdivision != 1) {
        append("subdivision=").append(chart.subdivision).append('\n')
      }
      append("twoHands=").append(chart.twoHands).append('\n')
      if (chart.twoHands) {
        append("leftBars=").append(escape(chart.leftBars)).append('\n')
        append("rightBars=").append(escape(chart.rightBars)).append('\n')
      } else {
        chart.melodyTrack?.let { append("melodyTrack=").append(it).append('\n') }
        append("bars=").append(escape(chart.bars)).append('\n')
      }
    }

    internal fun deserialize(text: String): MidiImporter.ImportedChart? {
      if (text.isEmpty()) return null
      val fields = HashMap<String, String>()
      for (rawLine in text.split('\n')) {
        val line = rawLine.removeSuffix("\r")
        if (line.isEmpty() || line.startsWith('#')) continue
        val eq = line.indexOf('=')
        if (eq <= 0) return null
        val key = line.substring(0, eq)
        val value = unescape(line.substring(eq + 1)) ?: return null
        fields[key] = value
      }
      if (fields["version"] != FORMAT_VERSION) return null
      val id = fields["id"] ?: return null
      val title = fields["title"] ?: return null
      val composer = fields["composer"] ?: ""
      val bpm = fields["bpm"]?.toIntOrNull() ?: return null
      val meterName = fields["meter"] ?: return null
      val meter = try {
        SongMeter.valueOf(meterName)
      } catch (_: IllegalArgumentException) {
        return null
      }
      val pickup = fields["pickup"]?.toIntOrNull() ?: return null
      val subdivision = fields["subdivision"]?.let { raw ->
        raw.toIntOrNull()?.takeIf { it in 1..4 } ?: return null
      } ?: 1
      val base = fields["originalBase"]?.let { it.toIntOrNull()?.takeIf { n -> n in 0..120 && n % 12 == 0 } ?: return null }
      val twoHands = when (fields["twoHands"]) {
        "true" -> true
        "false" -> false
        else -> return null
      }
      return if (twoHands) {
        val leftBars = fields["leftBars"] ?: return null
        val rightBars = fields["rightBars"] ?: return null
        MidiImporter.ImportedChart(
          id = id,
          title = title,
          composer = composer,
          bpm = bpm,
          meter = meter,
          pickup = pickup,
          twoHands = true,
          leftBars = leftBars,
          rightBars = rightBars,
          subdivision = subdivision,
          originalBase = base,
        )
      } else {
        val bars = fields["bars"] ?: return null
        val track = fields["melodyTrack"]?.let { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: return null }
        MidiImporter.ImportedChart(
          id = id,
          title = title,
          composer = composer,
          bpm = bpm,
          meter = meter,
          pickup = pickup,
          twoHands = false,
          bars = bars,
          subdivision = subdivision,
          originalBase = base,
          melodyTrack = track,
        )
      }
    }

    private fun escape(value: String): String = buildString(value.length) {
      for (ch in value) {
        when (ch) {
          '\\' -> append("\\\\")
          '\n' -> append("\\n")
          '\r' -> append("\\r")
          else -> append(ch)
        }
      }
    }

    private fun unescape(value: String): String? = buildString(value.length) {
      var i = 0
      while (i < value.length) {
        val ch = value[i++]
        if (ch != '\\') {
          append(ch)
        } else {
          if (i >= value.length) return null
          when (value[i++]) {
            '\\' -> append('\\')
            'n' -> append('\n')
            'r' -> append('\r')
            else -> return null
          }
        }
      }
    }
  }
}
