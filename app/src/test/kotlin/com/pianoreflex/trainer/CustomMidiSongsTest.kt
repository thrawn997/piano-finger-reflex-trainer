package com.pianoreflex.trainer

import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.google.android.material.navigation.NavigationBarView
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import java.util.Queue
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CustomMidiSongsTest {

  @Before fun setUp() {
    roomQuestionAnswered()
    val app = RuntimeEnvironment.getApplication()
    File(app.filesDir, UserSongsUi.STORE_DIR).deleteRecursively()
  }

  @After fun tearDown() {
    val app = RuntimeEnvironment.getApplication()
    File(app.filesDir, UserSongsUi.STORE_DIR).deleteRecursively()
    RuntimeEnvironment.setFontScale(1.0f)
    ShadowChoreographer.setPaused(false)
  }

  private fun writeUInt16(out: ByteArrayOutputStream, v: Int) {
    out.write((v ushr 8) and 0xFF)
    out.write(v and 0xFF)
  }

  private fun writeUInt32(out: ByteArrayOutputStream, v: Int) {
    out.write((v ushr 24) and 0xFF)
    out.write((v ushr 16) and 0xFF)
    out.write((v ushr 8) and 0xFF)
    out.write(v and 0xFF)
  }

  private fun writeVlq(out: ByteArrayOutputStream, value: Int) {
    var v = value
    val buf = IntArray(4)
    var count = 0
    buf[count++] = v and 0x7F
    v = v ushr 7
    while (v > 0) {
      buf[count++] = (v and 0x7F) or 0x80
      v = v ushr 7
    }
    for (i in count - 1 downTo 0) out.write(buf[i])
  }

  private fun trackChunk(
    name: String? = null,
    bpm: Int? = null,
    timeSig: Pair<Int, Int>? = null,
    notes: List<Triple<Int, Int, Int>> = emptyList(), // (startTick, durTick, pitch)
    channel: Int = 0,
  ): ByteArray {
    val body = ByteArrayOutputStream()
    if (name != null) {
      val raw = name.toByteArray(Charsets.UTF_8)
      writeVlq(body, 0)
      body.write(0xFF)
      body.write(0x03)
      writeVlq(body, raw.size)
      body.write(raw)
    }
    if (bpm != null) {
      val us = 60_000_000 / bpm
      writeVlq(body, 0)
      body.write(0xFF)
      body.write(0x51)
      body.write(3)
      body.write((us ushr 16) and 0xFF)
      body.write((us ushr 8) and 0xFF)
      body.write(us and 0xFF)
    }
    if (timeSig != null) {
      writeVlq(body, 0)
      body.write(0xFF)
      body.write(0x58)
      body.write(4)
      body.write(timeSig.first)
      body.write(timeSig.second)
      body.write(24)
      body.write(8)
    }
    data class Ev(val tick: Int, val order: Int, val pitch: Int, val on: Boolean)
    val evs = mutableListOf<Ev>()
    for ((start, dur, pitch) in notes) {
      evs += Ev(start, 1, pitch, true)
      evs += Ev(start + dur, 0, pitch, false)
    }
    evs.sortWith(compareBy<Ev>({ it.tick }, { it.order }, { it.pitch }))
    var last = 0
    for (ev in evs) {
      writeVlq(body, ev.tick - last)
      last = ev.tick
      body.write((if (ev.on) 0x90 else 0x80) or (channel and 0x0F))
      body.write(ev.pitch and 0x7F)
      body.write(if (ev.on) 90 else 0)
    }
    writeVlq(body, 0)
    body.write(0xFF)
    body.write(0x2F)
    body.write(0)
    val data = body.toByteArray()
    val chunk = ByteArrayOutputStream(8 + data.size)
    chunk.write("MTrk".toByteArray(Charsets.US_ASCII))
    writeUInt32(chunk, data.size)
    chunk.write(data)
    return chunk.toByteArray()
  }

  private fun buildMidi(format: Int, ppq: Int, vararg chunks: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    out.write("MThd".toByteArray(Charsets.US_ASCII))
    writeUInt32(out, 6)
    writeUInt16(out, format)
    writeUInt16(out, chunks.size)
    writeUInt16(out, ppq)
    for (c in chunks) out.write(c)
    return out.toByteArray()
  }

  private fun twoTrackDuetMidi(ppq: Int = 480): ByteArray = buildMidi(
    format = 1,
    ppq = ppq,
    trackChunk(name = "Tempo", bpm = 104, timeSig = 4 to 2),
    trackChunk(
      name = "Right Hand",
      notes = listOf(
        Triple(0, ppq, 64),
        Triple(ppq, ppq, 67),
        Triple(2 * ppq, ppq, 69),
        Triple(3 * ppq, ppq, 67),
        Triple(4 * ppq, ppq, 64),
        Triple(5 * ppq, ppq, 62),
        Triple(6 * ppq, 2 * ppq, 60),
      ),
    ),
    trackChunk(
      name = "Left Hand",
      notes = listOf(
        Triple(0, 2 * ppq, 48),
        Triple(2 * ppq, 2 * ppq, 55),
        Triple(4 * ppq, 2 * ppq, 53),
        Triple(6 * ppq, 2 * ppq, 48),
      ),
    ),
  )

  private fun singleMelodyMidi(ppq: Int = 480): ByteArray = buildMidi(
    format = 0,
    ppq = ppq,
    trackChunk(
      name = "Melody",
      bpm = 112,
      timeSig = 4 to 2,
      notes = listOf(
        Triple(0, ppq, 60),
        Triple(ppq, ppq, 62),
        Triple(2 * ppq, ppq, 64),
        Triple(3 * ppq, ppq, 65),
        Triple(4 * ppq, 2 * ppq, 67),
        Triple(6 * ppq, 2 * ppq, 60),
      ),
    ),
  )

  private fun drainIo(activity: MainActivity) {
    getField<ExecutorService>(activity, "io").submit {}.get(5, TimeUnit.SECONDS)
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
  }

  @Test fun documentPickerImportsPersistsPlaysInSpatialSongsFiltersMyMidiAndDeletesCleanly() {
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    shadowOf(RuntimeEnvironment.getApplication().packageManager)
      .setSystemFeature("android.software.xr.api.spatial", true)

    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val synth = SynthEngine()
    getField<SynthEngine>(activity, "audio").stop()
    setField(activity, "audio", synth)
    val toneQueue = getField<Queue<*>>(synth, "queue")

    // Navigate to Settings and verify empty Custom MIDI songs state.
    activity.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_settings
    clock.idle()
    val groupSongs = activity.findViewById<LinearLayout>(R.id.groupSongs)
    assertEquals(1, groupSongs.childCount)
    assertEquals(
      activity.getString(R.string.midi_songs_empty),
      activity.findViewById<TextView>(R.id.tvMidiSongsStatus).text.toString(),
    )

    // Launch document picker from Settings -> Import MIDI song.
    val duetBytes = twoTrackDuetMidi()
    val uri = Uri.parse("content://test.provider/document/My_Moonlight_Demo.mid")
    shadowOf(activity.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(duetBytes) }

    activity.findViewById<MaterialButton>(R.id.btnMidiImport).performClick()
    clock.idle()
    val started = shadowOf(activity).nextStartedActivityForResult
    val picker = started.intent
    assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.action)
    val mimeTypes = picker.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList().orEmpty()
    assertTrue("Expected audio/midi in MIME types: $mimeTypes", "audio/midi" in mimeTypes)

    // Deliver the picked MIDI document.
    shadowOf(activity).receiveResult(picker, Activity.RESULT_OK, Intent().setData(uri))
    drainIo(activity)

    // Import dialog opens with cleaned title, Two hands selected by default, track section hidden.
    val dialog = ShadowDialog.getLatestDialog() as AlertDialog
    assertTrue(dialog.isShowing)
    val etTitle = dialog.findViewById<EditText>(R.id.etMidiImportTitle)!!
    val rgMode = dialog.findViewById<RadioGroup>(R.id.rgMidiImportMode)!!
    val trackSection = dialog.findViewById<View>(R.id.midiTrackSection)!!
    val rgTracks = dialog.findViewById<RadioGroup>(R.id.rgMidiImportTracks)!!
    assertEquals("My Moonlight Demo", etTitle.text.toString())
    assertEquals(R.id.rbMidiTwoHands, rgMode.checkedRadioButtonId)
    assertEquals(View.GONE, trackSection.visibility)
    assertEquals(2, rgTracks.childCount)

    // Switching to Single melody reveals track picker with track names and note counts.
    rgMode.check(R.id.rbMidiSingleLine)
    clock.idle()
    assertEquals(View.VISIBLE, trackSection.visibility)
    val firstTrackText = (rgTracks.getChildAt(0) as RadioButton).text.toString()
    val secondTrackText = (rgTracks.getChildAt(1) as RadioButton).text.toString()
    assertTrue(firstTrackText, firstTrackText.contains("Right Hand") && firstTrackText.contains("7"))
    assertTrue(secondTrackText, secondTrackText.contains("Left Hand") && secondTrackText.contains("4"))

    // Switch back to Two hands, tap Preview -> dialog stays open and synth queues tones.
    rgMode.check(R.id.rbMidiTwoHands)
    clock.idle()
    assertEquals(View.GONE, trackSection.visibility)
    val beforePreview = toneQueue.size
    dialog.getButton(DialogInterface.BUTTON_NEUTRAL).performClick()
    clock.idle()
    assertTrue("Preview must keep dialog open", dialog.isShowing)
    assertTrue("Preview must trigger immediate opening tone(s)", toneQueue.size > beforePreview)

    // Blank title keeps dialog open with validation error.
    etTitle.setText("   ")
    dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
    clock.idle()
    assertTrue("Blank title must keep dialog open", dialog.isShowing)
    assertNotNull(etTitle.error)

    // Edit title and tap Import.
    etTitle.setText("My Custom Duet")
    dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
    drainIo(activity)
    assertFalse(dialog.isShowing)

    // Verify private storage file under filesDir/user-songs/ and updated Settings list.
    val storeDir = File(activity.filesDir, UserSongsUi.STORE_DIR)
    val savedFiles = storeDir.listFiles().orEmpty().filter { it.name.endsWith(".chart") }
    assertEquals(1, savedFiles.size)
    val importedId = savedFiles.single().name.removeSuffix(".chart")
    assertTrue(importedId.startsWith("user-my-custom-duet-"))
    assertEquals(2, groupSongs.childCount)
    assertEquals("1 imported song", activity.findViewById<TextView>(R.id.tvMidiSongsStatus).text.toString())
    val songRow = groupSongs.getChildAt(1)
    assertEquals("My Custom Duet", songRow.findViewById<TextView>(R.id.tvMidiSongTitle).text.toString())
    assertTrue(songRow.findViewById<TextView>(R.id.tvMidiSongMeta).text.toString().contains("Two hands"))
    assertEquals("Preview My Custom Duet", songRow.findViewById<View>(R.id.btnMidiSongPreview).contentDescription.toString())
    assertEquals("Delete My Custom Duet", songRow.findViewById<View>(R.id.btnMidiSongDelete).contentDescription.toString())
    val beforeRowPreview = toneQueue.size
    songRow.findViewById<MaterialButton>(R.id.btnMidiSongPreview).performClick()
    clock.idle()
    assertTrue("Row preview must play opening tone(s)", toneQueue.size > beforeRowPreview)
    assertTrue(DiagLog.shared().text().contains("imported MIDI song 'My Custom Duet'"))

    // Verify diagnostic export never includes the private user-songs chart payload.
    val exported = ByteArrayOutputStream()
    activity.diagnosticReport().writeTo { exported }
    val exportText = exported.toString("UTF-8")
    assertFalse("Diagnostic export must not contain chart bars", exportText.contains("leftBars="))
    assertFalse("Diagnostic export must not contain chart bars", exportText.contains("rightBars="))

    // Tear down and restart activity to verify persistence and XR SpatialSongs integration.
    controller.pause().stop().destroy()

    val reopenedController = Robolectric.buildActivity(MainActivity::class.java).setup()
    val reopened = reopenedController.get()
    val studio = getField<SpatialStudio>(reopened, "studio")
    reopened.findViewById<Button>(R.id.studioSpace).performClick()
    clock.idle()
    val songs = getField<SpatialSongs>(studio, "songs")

    // Earn 3 stars on a built-in song first so we can verify deleting a user song keeps built-in stars intact.
    val builtInSong = SongChart.library.first()
    songs.start(builtInSong, SongPace.FULL)
    clock.idle()
    val builtInRun = getField<SongRun>(songs, "run")
    if (getField<Boolean>(songs, "armed")) {
      songs.press(builtInRun.baseMidi, SystemClock.elapsedRealtime())
      clock.idle()
    }
    val activeBuiltIn = getField<SongRun>(songs, "run")
    for ((i, note) in activeBuiltIn.chart.notes.withIndex()) {
      val advance = (activeBuiltIn.due[i] - SystemClock.elapsedRealtime()).coerceAtLeast(0)
      ShadowSystemClock.advanceBy(Duration.ofMillis(advance))
      clock.idle()
      reopened.playStudioKey(note.semitone, StudioKeys.whiteIndex(note.semitone))
    }
    ShadowSystemClock.advanceBy(Duration.ofMillis((activeBuiltIn.end + 40 - SystemClock.elapsedRealtime()).coerceAtLeast(0)))
    clock.idle()
    assertEquals(3, songs.stars(builtInSong, SongPace.FULL))

    // Open wheel, open All songs browser, filter by My MIDI, select our imported song, and play it!
    songs.open()
    clock.idle()
    val wheel = getField<SongCarousel>(songs, "wheel")
    assertTrue(wheel.open)
    val browser = wheel.index
    ShadowSystemClock.advanceBy(Duration.ofMillis(PanelTaps.GAP_MS + SongDeck.PAGE_GUARD_MS))
    clock.idle()
    wheel.deck.all.performClick()
    ShadowSystemClock.advanceBy(Duration.ofMillis(SongDeck.PAGE_GUARD_MS + PanelTaps.GAP_MS))
    clock.idle()
    assertTrue(wheel.listing)

    val myMidiChip = browser.categories.getValue(SongCategory.MY_MIDI)
    assertEquals("My MIDI (1)", myMidiChip.text.toString())
    myMidiChip.performClick()
    clock.idle()
    assertEquals(1, browser.grid.count)
    val listedChart = browser.grid.getItemAtPosition(0) as SongChart
    assertEquals(importedId, listedChart.id)
    assertEquals("My Custom Duet", listedChart.title)
    assertTrue(listedChart.twoHands)

    // Pick the imported song from the list and play it step-by-step to completion.
    ShadowSystemClock.advanceBy(Duration.ofMillis(SongDeck.PAGE_GUARD_MS + PanelTaps.GAP_MS))
    clock.idle()
    browser.grid.performItemClick(null, 0, browser.grid.adapter.getItemId(0))
    clock.idle()
    assertFalse(wheel.listing)
    assertEquals("My Custom Duet", getField<List<SongChart>>(songs, "library")[wheel.chosen].title)

    ShadowSystemClock.advanceBy(Duration.ofMillis(PanelTaps.GAP_MS + SongDeck.PAGE_GUARD_MS))
    clock.idle()
    wheel.deck.paces[SongPace.STEP.ordinal].performClick()
    clock.idle()
    val importedRun = getField<SongRun>(songs, "run")
    assertEquals(importedId, importedRun.chart.id)
    assertTrue(importedRun.chart.twoHands)
    for ((i, note) in importedRun.chart.notes.withIndex()) {
      val advance = (importedRun.due[i] - SystemClock.elapsedRealtime()).coerceAtLeast(0)
      ShadowSystemClock.advanceBy(Duration.ofMillis(advance))
      clock.idle()
      songs.press(importedRun.baseMidi + note.semitone, SystemClock.elapsedRealtime())
    }
    ShadowSystemClock.advanceBy(Duration.ofMillis((importedRun.end + 40 - SystemClock.elapsedRealtime()).coerceAtLeast(0)))
    clock.idle()
    assertEquals(3, songs.stars(listedChart, SongPace.STEP))
    assertTrue(DiagLog.shared().text().contains("My Custom Duet finished step by step"))

    // Play-along (right hand only) also works on the imported two-hand arrangement.
    songs.open()
    clock.idleFor(Duration.ofMillis(32))
    ShadowSystemClock.advanceBy(Duration.ofMillis(PanelTaps.GAP_MS + SongDeck.PAGE_GUARD_MS))
    clock.idle()
    assertEquals(View.VISIBLE, wheel.playWing.player.visibility)
    wheel.playWing.player.performClick()
    ShadowSystemClock.advanceBy(Duration.ofMillis(SongDeck.PAGE_GUARD_MS + PanelTaps.GAP_MS))
    clock.idle()
    wheel.deck.paces[SongPace.STEP.ordinal].performClick()
    clock.idle()
    val rightOnlyRun = getField<SongRun>(songs, "run")
    assertEquals(NoteHand.RIGHT, rightOnlyRun.chart.player)
    assertTrue(rightOnlyRun.chart.accompaniment.isNotEmpty())
    assertTrue(rightOnlyRun.chart.notes.all { it.hand == NoteHand.RIGHT })

    // Switch to Settings and delete the imported song.
    reopened.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_settings
    clock.idle()
    val reopenedSongsGroup = reopened.findViewById<LinearLayout>(R.id.groupSongs)
    assertEquals(2, reopenedSongsGroup.childCount)
    reopenedSongsGroup.getChildAt(1).findViewById<MaterialButton>(R.id.btnMidiSongDelete).performClick()
    clock.idle()
    val confirmDelete = ShadowDialog.getLatestDialog() as AlertDialog
    assertTrue(confirmDelete.isShowing)
    confirmDelete.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
    clock.idleFor(Duration.ofMillis(32))

    // File deleted, Settings empty again, built-in stars untouched, SpatialSongs reloads cleanly.
    assertTrue(storeDir.listFiles().orEmpty().none { it.name.endsWith(".chart") })
    assertEquals(1, reopenedSongsGroup.childCount)
    assertEquals(
      reopened.getString(R.string.midi_songs_empty),
      reopened.findViewById<TextView>(R.id.tvMidiSongsStatus).text.toString(),
    )
    assertEquals(3, songs.stars(builtInSong, SongPace.FULL))

    // Returning to Practice and opening Songs reloads library cleanly without crashing on deleted recent ID.
    reopened.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_practice
    clock.idleFor(Duration.ofMillis(32))
    songs.open()
    clock.idleFor(Duration.ofMillis(32))
    assertEquals(SongChart.library.count { it.extent.last < StudioKeys.KEY_COUNT }, getField<List<SongChart>>(songs, "library").size)
    assertTrue(wheel.open)

    // Hot reload: importing a new song after the wheel already exists makes it appear immediately on next open.
    val hotStore = UserSongStore(storeDir)
    val hotImport = MidiImporter.importSingleLine(
      singleMelodyMidi(),
      id = MidiImporter.makeId("Hot Reload Melody", singleMelodyMidi()),
      title = "Hot Reload Melody",
    )
    assertTrue(hotStore.save(hotImport))
    songs.stop()
    clock.idleFor(Duration.ofMillis(32))
    songs.open()
    clock.idleFor(Duration.ofMillis(32))
    assertEquals(SongChart.library.count { it.extent.last < StudioKeys.KEY_COUNT } + 1, getField<List<SongChart>>(songs, "library").size)
    ShadowSystemClock.advanceBy(Duration.ofMillis(PanelTaps.GAP_MS + SongDeck.PAGE_GUARD_MS))
    clock.idle()
    wheel.deck.all.performClick()
    ShadowSystemClock.advanceBy(Duration.ofMillis(SongDeck.PAGE_GUARD_MS + PanelTaps.GAP_MS))
    clock.idle()
    wheel.index.categories.getValue(SongCategory.MY_MIDI).performClick()
    clock.idle()
    assertEquals(1, wheel.index.grid.count)
    assertEquals("Hot Reload Melody", (wheel.index.grid.getItemAtPosition(0) as SongChart).title)

    reopenedController.pause().stop().destroy()
  }

  @Test fun titleFromFilenameStripsExtensionsAndHandlesFallbacks() {
    assertEquals("My Song", UserSongsUi.titleFromFilename("My_Song.mid", "Fallback"))
    assertEquals("Chopin Nocturne", UserSongsUi.titleFromFilename("  Chopin__Nocturne.MIDI  ", "Fallback"))
    assertEquals("Fallback", UserSongsUi.titleFromFilename(".mid", "Fallback"))
    assertEquals("Fallback", UserSongsUi.titleFromFilename("   ", "Fallback"))
    assertEquals("Fallback", UserSongsUi.titleFromFilename(null, "Fallback"))
  }

  @Test fun singleMelodyImportWithExplicitTrackChoiceAndSmartDefaultsWorksCleanly() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val ui = getField<UserSongsUi>(activity, "userSongsUi")

    // 1. Multi-track MIDI imported as Single melody using the second track ("Left Hand").
    val duetBytes = twoTrackDuetMidi()
    val uriMulti = Uri.parse("content://test.provider/document/bass_line.midi")
    shadowOf(activity.contentResolver).registerInputStreamSupplier(uriMulti) { ByteArrayInputStream(duetBytes) }
    ui.onDocumentPicked(uriMulti)
    drainIo(activity)

    val dialog = ShadowDialog.getLatestDialog() as AlertDialog
    val rgMode = dialog.findViewById<RadioGroup>(R.id.rgMidiImportMode)!!
    val rgTracks = dialog.findViewById<RadioGroup>(R.id.rgMidiImportTracks)!!
    assertEquals(R.id.rbMidiTwoHands, rgMode.checkedRadioButtonId)
    rgMode.check(R.id.rbMidiSingleLine)
    clock.idle()
    // Select track index 2 ("Left Hand", second radio button).
    val bassRadio = rgTracks.getChildAt(1) as RadioButton
    rgTracks.check(bassRadio.id)
    clock.idle()
    dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
    drainIo(activity)

    val store = UserSongStore(File(activity.filesDir, UserSongsUi.STORE_DIR))
    val saved = store.loadAll().single()
    assertEquals("bass line", saved.title)
    assertFalse(saved.twoHands)
    assertEquals(bassRadio.tag, saved.melodyTrack)
    val chart = saved.toSongChart()
    assertEquals(4, chart.notes.size)
    // Plays cleanly through SongRun.
    val run = SongRun(chart, 60, chart.bpm, 0L)
    for ((i, note) in chart.notes.withIndex()) {
      assertEquals(SongRun.Mark.PERFECT, run.press(60 + note.semitone, run.due[i]))
    }

    // Same source and title, now as both hands, the other track, and that track again.
    for (twoHands in listOf(true, false, false)) {
      ui.onDocumentPicked(uriMulti)
      drainIo(activity)
      val next = ShadowDialog.getLatestDialog() as AlertDialog
      if (!twoHands) {
        next.findViewById<RadioGroup>(R.id.rgMidiImportMode)!!.check(R.id.rbMidiSingleLine)
        val tracks = next.findViewById<RadioGroup>(R.id.rgMidiImportTracks)!!
        tracks.check(tracks.getChildAt(0).id)
      }
      next.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
      drainIo(activity)
    }
    assertEquals(saved, store.load(saved.id))
    assertEquals(3, store.loadAll().size)
    assertEquals(1, store.loadAll().count { it.twoHands })
    assertEquals(2, store.loadAll().mapNotNull { it.melodyTrack }.distinct().size)
    val rows = activity.findViewById<LinearLayout>(R.id.groupSongs)
    val labels = (1 until rows.childCount).map { rows.getChildAt(it).findViewById<View>(R.id.btnMidiSongDelete).contentDescription }
    assertEquals(3, labels.distinct().size)

    // 2. Single-track melody wholly above middle C defaults to Single melody.
    val singleBytes = singleMelodyMidi()
    val uriSingle = Uri.parse("content://test.provider/document/Simple_Tune.mid")
    shadowOf(activity.contentResolver).registerInputStreamSupplier(uriSingle) { ByteArrayInputStream(singleBytes) }
    ui.onDocumentPicked(uriSingle)
    drainIo(activity)
    val singleDialog = ShadowDialog.getLatestDialog() as AlertDialog
    assertEquals(
      R.id.rbMidiSingleLine,
      singleDialog.findViewById<RadioGroup>(R.id.rgMidiImportMode)!!.checkedRadioButtonId,
    )
    assertEquals(View.GONE, singleDialog.findViewById<View>(R.id.midiTrackSection)!!.visibility)
    singleDialog.dismiss()

    // 3. Monotone single-pitch track disables Two hands radio button cleanly.
    val monotone = buildMidi(
      format = 0,
      ppq = 480,
      trackChunk(notes = listOf(Triple(0, 480, 60), Triple(480, 480, 60))),
    )
    val uriMono = Uri.parse("content://test.provider/document/mono.mid")
    shadowOf(activity.contentResolver).registerInputStreamSupplier(uriMono) { ByteArrayInputStream(monotone) }
    ui.onDocumentPicked(uriMono)
    drainIo(activity)
    val monoDialog = ShadowDialog.getLatestDialog() as AlertDialog
    assertFalse(monoDialog.findViewById<RadioButton>(R.id.rbMidiTwoHands)!!.isEnabled)
    assertEquals(
      R.id.rbMidiSingleLine,
      monoDialog.findViewById<RadioGroup>(R.id.rgMidiImportMode)!!.checkedRadioButtonId,
    )
    monoDialog.dismiss()

    controller.pause().stop().destroy()
  }

  @Test fun malformedEmptyDrumOnlyAndOversizedMidiFailCleanlyWithoutCrashing() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val ui = getField<UserSongsUi>(activity, "userSongsUi")
    val storeDir = File(activity.filesDir, UserSongsUi.STORE_DIR)

    val badCases = listOf(
      Uri.parse("content://test.provider/document/garbage.mid") to "not a midi file".toByteArray(),
      Uri.parse("content://test.provider/document/empty.mid") to ByteArray(0),
      Uri.parse("content://test.provider/document/drums.mid") to buildMidi(
        format = 0,
        ppq = 480,
        trackChunk(notes = listOf(Triple(0, 480, 36)), channel = 9),
      ),
      Uri.parse("content://test.provider/document/huge.mid") to ByteArray(UserSongsUi.MAX_MIDI_BYTES + 64),
    )

    for ((uri, bytes) in badCases) {
      shadowOf(activity.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
      ui.onDocumentPicked(uri)
      drainIo(activity)
      val latest = ShadowDialog.getLatestDialog()
      assertTrue("Malformed URI $uri must not open import dialog", latest == null || !latest.isShowing)
    }

    // Unregistered URI (throws FileNotFoundException) also fails cleanly.
    ui.onDocumentPicked(Uri.parse("content://test.provider/document/missing.mid"))
    drainIo(activity)
    assertTrue(DiagLog.shared().text().contains("MIDI import failed"))
    assertTrue(storeDir.listFiles().orEmpty().none { it.name.endsWith(".chart") })

    controller.pause().stop().destroy()
  }

  @Test fun previewCancelsScheduledTonesOnDismissAndRespectsSoundOff() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val synth = SynthEngine()
    getField<SynthEngine>(activity, "audio").stop()
    setField(activity, "audio", synth)
    val toneQueue = getField<Queue<*>>(synth, "queue")
    val ui = getField<UserSongsUi>(activity, "userSongsUi")

    val bytes = singleMelodyMidi()
    val uri = Uri.parse("content://test.provider/document/preview_test.mid")
    shadowOf(activity.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
    ui.onDocumentPicked(uri)
    drainIo(activity)

    val dialog = ShadowDialog.getLatestDialog() as AlertDialog
    toneQueue.clear()
    dialog.getButton(DialogInterface.BUTTON_NEUTRAL).performClick()
    // First note plays right away; later notes are scheduled on ui handler.
    val immediateCount = toneQueue.size
    assertEquals(1, immediateCount)

    // Dismissing cancels all remaining scheduled notes cleanly.
    dialog.dismiss()
    clock.idleFor(Duration.ofSeconds(5))
    assertEquals("No tones should fire after dialog dismiss", immediateCount, toneQueue.size)

    // Turning Key sounds off prevents preview tones cleanly.
    setField(activity, "soundOn", false)
    val chart = MidiImporter.importSingleLine(bytes, id = "user-silent-12345678", title = "Silent Test").toSongChart()
    toneQueue.clear()
    ui.previewChart(chart)
    clock.idleFor(Duration.ofSeconds(5))
    assertEquals(0, toneQueue.size)

    controller.pause().stop().destroy()
  }

  @Test fun populatedCustomSongsAndImportDialogLayOutWithoutClippingAtMaxFontScale() {
    RuntimeEnvironment.setQualifiers("w360dp-h640dp-xxhdpi")
    RuntimeEnvironment.setFontScale(2.0f)

    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())

    val store = UserSongStore(File(activity.filesDir, UserSongsUi.STORE_DIR))
    assertTrue(
      store.save(
        MidiImporter.importTwoHands(
          twoTrackDuetMidi(),
          id = "user-long-title-11111111",
          title = "Moonlight Sonata Movement One Custom Arrangement",
        ),
      ),
    )
    assertTrue(
      store.save(
        MidiImporter.importSingleLine(
          singleMelodyMidi(),
          id = "user-simple-22222222",
          title = "Simple Melody",
        ),
      ),
    )

    activity.findViewById<NavigationBarView>(R.id.nav).selectedItemId = R.id.nav_settings
    clock.idle()

    val d = activity.resources.displayMetrics.density
    val widthPx = Math.round(360 * d)
    val heightPx = Math.round(640 * d)
    val root = activity.findViewById<View>(R.id.root)
    repeat(3) {
      root.measure(MeasureSpec.makeMeasureSpec(widthPx, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY))
      root.layout(0, 0, widthPx, heightPx)
      clock.idle()
    }
    val groupSongs = activity.findViewById<LinearLayout>(R.id.groupSongs)
    assertEquals(3, groupSongs.childCount)
    assertNoClipping(groupSongs, "Settings Custom MIDI songs @ 2.0x")
    assertSemantics(groupSongs, Math.round(48 * d), "Settings Custom MIDI songs")

    // Also verify dialog_midi_import layout with track list visible at 2.0x font scale.
    val dlgView = LayoutInflater.from(activity).inflate(R.layout.dialog_midi_import, null)
    dlgView.findViewById<TextView>(R.id.tvMidiImportInfo).text = "104 BPM · 4/4 · 2 melodic tracks"
    dlgView.findViewById<EditText>(R.id.etMidiImportTitle).setText("My Long Custom Piano Song")
    dlgView.findViewById<View>(R.id.midiTrackSection).visibility = View.VISIBLE
    val rgTracks = dlgView.findViewById<RadioGroup>(R.id.rgMidiImportTracks)
    for (label in listOf("Piano Right Hand Melody · 48 notes", "Piano Left Hand Accompaniment · 32 notes")) {
      rgTracks.addView(
        RadioButton(activity).apply {
          minHeight = Math.round(48 * d)
          text = label
        },
        ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
      )
    }
    val dlgW = Math.round(312 * d)
    dlgView.measure(MeasureSpec.makeMeasureSpec(dlgW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    dlgView.layout(0, 0, dlgView.measuredWidth, dlgView.measuredHeight)
    assertNoClipping(dlgView, "dialog_midi_import @ 2.0x")

    controller.pause().stop().destroy()
    RuntimeEnvironment.setFontScale(1.0f)
  }

  private fun assertNoClipping(view: View, contextLabel: String) {
    if (view.visibility == View.GONE) return
    val emptyText = view is TextView && view.text.isNullOrEmpty() && view !is MaterialButton
    if (!emptyText) {
      assertTrue("$contextLabel: $view has non-positive size (${view.width}x${view.height})", view.width > 0 && view.height > 0)
    }
    if (view is TextView && !view.text.isNullOrEmpty() && view.visibility == View.VISIBLE) {
      val layout = view.layout
      assertNotNull("$contextLabel: missing TextView layout for '${view.text}'", layout)
      layout!!
      for (line in 0 until layout.lineCount) {
        assertEquals("$contextLabel: text ellipsized on '${view.text}'", 0, layout.getEllipsisCount(line))
        val availTextW = view.width - view.compoundPaddingLeft - view.compoundPaddingRight
        assertTrue(
          "$contextLabel: line $line of '${view.text}' (${layout.getLineWidth(line)}px) overflows width (${availTextW}px)",
          layout.getLineWidth(line) <= availTextW + 4f,
        )
      }
      val availTextH = view.height - view.totalPaddingTop - view.totalPaddingBottom
      assertTrue(
        "$contextLabel: '${view.text}' layout height (${layout.height}px) exceeds view text height (${availTextH}px)",
        layout.height <= availTextH + 4,
      )
    }
    if (view is ViewGroup && view.visibility != View.GONE) {
      val scrollsHoriz = view is HorizontalScrollView
      val scrollsVert = view is NestedScrollView || view is ScrollView || view is ListView
      for (i in 0 until view.childCount) {
        val child = view.getChildAt(i)
        if (child.visibility == View.GONE || child is android.widget.Space) continue
        if (!scrollsHoriz) {
          assertTrue(
            "$contextLabel: child $child [${child.left}..${child.right}] exceeds parent width ${view.width}",
            child.left >= -2 && child.right <= view.width + 2,
          )
        }
        if (!scrollsVert) {
          assertTrue(
            "$contextLabel: child $child [${child.top}..${child.bottom}] exceeds parent height ${view.height}",
            child.top >= -2 && child.bottom <= view.height + 2,
          )
        }
        assertNoClipping(child, contextLabel)
      }
    }
  }

  private fun assertSemantics(view: View, minTouchPx: Int, label: String) {
    if (view.visibility != View.VISIBLE) return
    if (view is MaterialButton && view.isClickable) {
      val hasName = !view.text.isNullOrBlank() || !view.contentDescription.isNullOrBlank()
      assertTrue("$label button ${view.id} must have a spoken name", hasName)
      assertTrue("$label button ${view.id} touch height ${view.height}px < ${minTouchPx}px", view.height >= minTouchPx - 2)
    }
    if (view is ViewGroup) {
      for (i in 0 until view.childCount) assertSemantics(view.getChildAt(i), minTouchPx, label)
    }
  }
}
