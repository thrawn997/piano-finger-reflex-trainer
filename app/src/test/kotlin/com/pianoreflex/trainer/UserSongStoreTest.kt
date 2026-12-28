package com.pianoreflex.trainer

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UserSongStoreTest {
  @Rule @JvmField val temp = TemporaryFolder()

  private fun singleLineChart(
    id: String = "user-simple-melody-12345678",
    title: String = "Simple Melody",
    composer: String = "Imported MIDI",
    bpm: Int = 108,
    meter: SongMeter = SongMeter.COMMON,
    pickup: Int = 0,
    bars: String = "C D E F | G4 C4",
  ) = MidiImporter.ImportedChart(
    id = id,
    title = title,
    composer = composer,
    bpm = bpm,
    meter = meter,
    pickup = pickup,
    twoHands = false,
    bars = bars,
  )

  private fun twoHandChart(
    id: String = "user-simple-duet-abcdef01",
    title: String = "Simple Duet",
    composer: String = "Test Composer",
    bpm: Int = 92,
    meter: SongMeter = SongMeter.JIG,
    pickup: Int = 1,
    leftBars: String = "R1 | C3 G3 | C5",
    rightBars: String = "G1 | E3 D3 | C5",
  ) = MidiImporter.ImportedChart(
    id = id,
    title = title,
    composer = composer,
    bpm = bpm,
    meter = meter,
    pickup = pickup,
    twoHands = true,
    leftBars = leftBars,
    rightBars = rightBars,
  )

  @Test fun emptyOrMissingDirectoryLoadsCleanly() {
    val missing = File(temp.root, "does-not-exist")
    val store = UserSongStore(missing)
    assertTrue(store.loadAll().isEmpty())
    assertTrue(store.loadSongCharts().isEmpty())
    assertNull(store.load("user-anything-12345678"))
    assertFalse(missing.exists())
  }

  @Test fun saveAndReloadRoundTripsSingleLineAndTwoHandChartsWithSpecialCharacters() {
    val dir = File(temp.root, "user-songs")
    val store = UserSongStore(dir)

    val single = singleLineChart(
      id = "user-fur-elise-00112233",
      title = "Für Elise = Op. 59 \\ Demo",
      composer = "Beethoven\n(Arr. Test)",
      bpm = 116,
      meter = SongMeter.WALTZ,
      pickup = 2,
      bars = "E1 D#1 | E1 D#1 E1 B1 D1 C1 | A4",
    )
    val duet = twoHandChart()

    assertTrue(store.save(single))
    assertTrue(store.save(duet))

    val loaded = store.loadAll()
    assertEquals(2, loaded.size)
    // Sorted alphabetically by title (case-insensitive): "Für Elise..." before "Simple Duet".
    assertEquals(single, loaded[0])
    assertEquals(duet, loaded[1])

    val charts = store.loadSongCharts()
    assertEquals(2, charts.size)
    assertEquals(single.toSongChart().notes, charts[0].notes)
    assertEquals(duet.toSongChart().notes, charts[1].notes)
    assertFalse(charts[0].twoHands)
    assertTrue(charts[1].twoHands)

    // Verify reloaded charts play through SongRun cleanly.
    for (chart in charts) {
      val run = SongRun(chart, 48, chart.bpm, 0L)
      for ((i, note) in chart.notes.withIndex()) {
        assertEquals(SongRun.Mark.PERFECT, run.press(48 + note.semitone, run.due[i]))
      }
      assertEquals(chart.notes.size, run.perfect)
    }
  }

  @Test fun overwriteExistingChartLeavesNoTempFile() {
    val dir = File(temp.root, "user-songs")
    val store = UserSongStore(dir)

    val original = singleLineChart(bpm = 90, bars = "C D E F | G4 C4")
    val updated = original.copy(title = "Updated Melody", bpm = 124, bars = "G F E D | C8")

    assertTrue(store.save(original))
    assertTrue(store.save(updated))

    val reloaded = store.load(original.id)
    assertEquals(updated, reloaded)
    assertEquals(updated.toSongChart().notes, reloaded!!.toSongChart().notes)

    val files = dir.listFiles().orEmpty().map { it.name }
    assertEquals(listOf("${original.id}.chart"), files)
  }

  @Test fun eachImportModeAndTrackKeepsItsOwnIdEvenWhenTwoMelodiesSoundTheSame() {
    val store = UserSongStore(temp.root)
    val first = singleLineChart().copy(melodyTrack = 1)
    val second = first.copy(melodyTrack = 2)
    val both = twoHandChart(id = first.id, title = first.title)
    val imports = listOf(first, second, both)
    val saved = imports.map { store.saveImport(it)!! }
    assertEquals(3, saved.map { it.id }.distinct().size)
    assertNull(store.load(first.id))
    assertEquals(saved.toSet(), store.loadAll().toSet())
    assertEquals(saved, imports.map { store.saveImport(it) })
    assertTrue(store.delete(saved.first().id))
    assertEquals(saved.drop(1).toSet(), store.loadAll().toSet())
    assertEquals(saved.first(), store.saveImport(first))
  }

  @Test fun onlyTheMatchingArrangementCanKeepAnOldFileAndItsRecords() {
    val store = UserSongStore(temp.root)
    val legacy = singleLineChart()
    assertTrue(store.save(legacy))
    val otherHand = legacy.copy(melodyTrack = 1, bars = "G4 C4 | C8")
    val duet = twoHandChart(id = legacy.id, title = legacy.title)
    assertNotEquals(legacy.id, store.saveImport(otherHand)!!.id)
    assertNotEquals(legacy.id, store.saveImport(duet)!!.id)
    assertEquals(legacy, store.load(legacy.id))

    val match = legacy.copy(melodyTrack = 2)
    assertEquals(match, store.saveImport(match))
    assertEquals(match, store.load(legacy.id))
    assertNotEquals(legacy.id, store.saveImport(match.copy(melodyTrack = 3))!!.id)
    assertEquals(4, store.loadAll().size)
    assertEquals(match, store.load(legacy.id))
  }

  @Test fun renamePreservesIdAndNotesAndDeleteRemovesCleanly() {
    val dir = File(temp.root, "user-songs")
    val store = UserSongStore(dir)
    val chart = twoHandChart()
    val originalNotes = chart.toSongChart().notes

    assertTrue(store.save(chart))
    assertTrue(store.rename(chart.id, "  Renamed Duet  "))

    val renamed = store.load(chart.id)
    assertNotNull(renamed)
    assertEquals(chart.id, renamed!!.id)
    assertEquals("Renamed Duet", renamed.title)
    assertEquals(chart.composer, renamed.composer)
    assertEquals(chart.bpm, renamed.bpm)
    assertEquals(chart.meter, renamed.meter)
    assertEquals(chart.pickup, renamed.pickup)
    assertEquals(originalNotes, renamed.toSongChart().notes)

    assertFalse(store.rename(chart.id, "   "))
    assertFalse(store.rename("user-missing-12345678", "Nope"))

    assertTrue(store.delete(chart.id))
    assertFalse(store.delete(chart.id))
    assertTrue(store.loadAll().isEmpty())
    assertNull(store.load(chart.id))
  }

  @Test fun corruptFilesAreSkippedWithoutCrashingLoadAll() {
    val dir = File(temp.root, "user-songs")
    val store = UserSongStore(dir)
    val valid = singleLineChart()
    assertTrue(store.save(valid))

    // Write several kinds of corrupt/unparseable files into the same directory.
    Files.write(File(dir, "user-garbage-11111111.chart").toPath(), "not even key value".toByteArray(StandardCharsets.UTF_8))
    Files.write(
      File(dir, "user-bad-bars-22222222.chart").toPath(),
      (
        "version=1\n" +
          "id=user-bad-bars-22222222\n" +
          "title=Bad Bars\n" +
          "composer=Test\n" +
          "bpm=100\n" +
          "meter=COMMON\n" +
          "pickup=0\n" +
          "twoHands=false\n" +
          "bars=C D E\n" // only 6 eighths in COMMON -> fails SongChart validation
        ).toByteArray(StandardCharsets.UTF_8),
    )
    Files.write(
      File(dir, "user-wrong-id-33333333.chart").toPath(),
      UserSongStore.serialize(singleLineChart(id = "user-other-99999999")).toByteArray(StandardCharsets.UTF_8),
    )
    Files.write(File(dir, "stray-temp.chart.tmp").toPath(), "partial write".toByteArray(StandardCharsets.UTF_8))

    val loaded = store.loadAll()
    assertEquals(listOf(valid), loaded)
    assertEquals(1, store.loadSongCharts().size)
  }

  @Test fun invalidIdsAndInvalidChartsAreRejectedCleanly() {
    val dir = File(temp.root, "user-songs")
    val store = UserSongStore(dir)

    assertFalse(store.save(singleLineChart(id = "../escape")))
    assertFalse(store.save(singleLineChart(id = "UPPERCASE")))
    assertFalse(store.save(singleLineChart(title = "   ")))
    assertFalse(store.save(singleLineChart(bars = "C D E"))) // short bar
    assertFalse(store.delete("../escape"))
    assertFalse(store.rename("../escape", "New"))
    assertNull(store.load("../escape"))
    assertTrue(store.loadAll().isEmpty())
  }

  @Test fun endToEndMidiImportThroughStoreReloadAndRenameWorksCleanly() {
    // Minimal valid Format 0 MIDI with C4, E4, G4, C5 (quarters).
    val midi = byteArrayOf(
      'M'.code.toByte(), 'T'.code.toByte(), 'h'.code.toByte(), 'd'.code.toByte(),
      0, 0, 0, 6, 0, 0, 0, 1, 0x01, 0xE0.toByte(), // Format 0, 1 track, PPQ = 480
      'M'.code.toByte(), 'T'.code.toByte(), 'r'.code.toByte(), 'k'.code.toByte(),
      0, 0, 0, 36,
      0x00, 0x90.toByte(), 60, 90, 0x83.toByte(), 0x60, 0x80.toByte(), 60, 0,
      0x00, 0x90.toByte(), 64, 90, 0x83.toByte(), 0x60, 0x80.toByte(), 64, 0,
      0x00, 0x90.toByte(), 67, 90, 0x83.toByte(), 0x60, 0x80.toByte(), 67, 0,
      0x00, 0x90.toByte(), 72, 90, 0x83.toByte(), 0x60, 0x80.toByte(), 72, 0,
      0x00, 0xFF.toByte(), 0x2F, 0x00,
    )
    // Fix track chunk length byte (4 notes * 9 bytes + 4 bytes EOT = 40 bytes).
    midi[21] = 40

    val id = MidiImporter.makeId("Arpeggio", midi)
    val imported = MidiImporter.importSingleLine(midi, id = id, title = "Arpeggio")
    val store = UserSongStore(File(temp.root, "songs"))
    assertTrue(store.save(imported))

    val loadedChart = store.loadSongCharts().single()
    assertEquals(id, loadedChart.id)
    assertEquals(listOf(0, 4, 7, 12), loadedChart.notes.map { it.semitone })
    assertTrue(store.rename(id, "C Major Arpeggio"))
    assertEquals("C Major Arpeggio", store.loadSongCharts().single().title)
    assertEquals(loadedChart.notes, store.loadSongCharts().single().notes)
  }

  @Test fun subdivisionRoundTripsAndLegacyFilesDefaultToOne() {
    val dir = File(temp.root, "subdivision-songs")
    val store = UserSongStore(dir)

    val triplet = MidiImporter.ImportedChart(
      id = "user-triplet-roundtrip-12345678",
      title = "Triplet Study",
      composer = "Test",
      bpm = 54,
      meter = SongMeter.COMMON,
      pickup = 0,
      twoHands = false,
      bars = "G2 C2 Eb2 G2 C2 Eb2 G2 C2 Eb2 G2 C2 Eb2",
      subdivision = 3,
    )
    val sixteenth = MidiImporter.ImportedChart(
      id = "user-sixteenth-duet-12345678",
      title = "Sixteenth Duet",
      composer = "Test",
      bpm = 84,
      meter = SongMeter.COMMON,
      pickup = 0,
      twoHands = true,
      leftBars = "C4 F4 G4 C4",
      rightBars = "G4 Ab4 G3 F1 Eb4",
      subdivision = 2,
    )

    assertTrue(store.save(triplet))
    assertTrue(store.save(sixteenth))

    assertEquals(triplet, store.load(triplet.id))
    assertEquals(sixteenth, store.load(sixteenth.id))
    assertEquals(3, store.loadSongCharts().first { it.id == triplet.id }.subdivision)
    assertEquals(2, store.loadSongCharts().first { it.id == sixteenth.id }.subdivision)

    // Legacy v1 file omitting subdivision= loads cleanly with subdivision = 1.
    val legacyText =
      "version=1\n" +
        "id=user-legacy-12345678\n" +
        "title=Legacy\n" +
        "composer=Test\n" +
        "bpm=100\n" +
        "meter=COMMON\n" +
        "pickup=0\n" +
        "twoHands=false\n" +
        "bars=C D E F\n"
    val legacy = UserSongStore.deserialize(legacyText)
    assertNotNull(legacy)
    assertEquals(1, legacy!!.subdivision)

    // Out-of-range subdivision= is rejected.
    val badSubText =
      "version=1\n" +
        "id=user-bad-sub-12345678\n" +
        "title=Bad Sub\n" +
        "composer=Test\n" +
        "bpm=100\n" +
        "meter=COMMON\n" +
        "pickup=0\n" +
        "subdivision=9\n" +
        "twoHands=false\n" +
        "bars=C D E F\n"
    assertNull(UserSongStore.deserialize(badSubText))
  }
}
