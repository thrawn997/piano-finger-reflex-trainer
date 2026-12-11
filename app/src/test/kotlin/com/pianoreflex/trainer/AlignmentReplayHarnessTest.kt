package com.pianoreflex.trainer

import android.os.Looper
import android.widget.Button
import androidx.xr.arcore.HandJointType
import androidx.xr.runtime.math.Vector3
import java.time.Duration
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/**
 * Alignment replay harness: replays the recorded XR fingertip sessions in [app/src/test/resources]
 * through the full tracking pipeline ([FingerJudge] -> [HandTracker] -> [KeyboardLearner] ->
 * [RealPianoGuide]), prints a per-recording error table in millimetres at 5, 12 and 30 presses, and
 * fails if any figure regresses past its stored baseline threshold.
 *
 * Run standalone with:
 * ```sh
 * gradle :app:testDebugUnitTest --tests "com.pianoreflex.trainer.AlignmentReplayHarnessTest" --info
 * ```
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlignmentReplayHarnessTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

  private data class Recording(
    val name: String,
    val resource: String,
    /** Hand-held two-C reference for this session when recorded, or null. */
    val byHand: KeyboardSpan?,
    /** Latest press index (1-based) by which the guide must appear automatically. */
    val maxFoundAtPress: Int,
    /** Maximum allowed 3D error (mm) across the measured C span at 5, 12, and 30 (or final) presses. */
    val maxErrorMmAt5: Double?,
    val maxErrorMmAt12: Double,
    val maxErrorMmAt30: Double,
    /** Maximum allowed lateral (along-keys) error (mm) at 30/final presses. */
    val maxLateralMmAt30: Double,
    /** Maximum allowed absolute deviation (mm/key) from full-size 23.5 mm key pitch at 30/final presses. */
    val maxPitchDiffMm: Double,
    /** Maximum allowed 3D error (mm) vs hand-held Cs at 30/final presses, when [byHand] is present. */
    val maxVsByHandMm: Double?,
    /** Maximum allowed 3D error (mm) after settling from a recalled guide offset by 10 mm along the keys. */
    val maxSettledMmAt30: Double,
  )

  private data class SampleError(val max3dMm: Double, val lateralMm: Double, val pitchMm: Double)

  private data class ReplayMetrics(
    val recording: Recording,
    val presses: Int,
    val foundAtPress: Int,
    val at5: SampleError?,
    val at12: SampleError?,
    val at30: SampleError?,
    val vsByHandAt30: SampleError?,
    val settledAt30: SampleError?,
  )

  private fun spanErrorMm(actual: KeyboardSpan, reference: KeyboardSpan): SampleError {
    val lowWhite = maxOf(actual.first, reference.first)
    val highWhite = minOf(actual.last, reference.last)
    val checkWhites = if (lowWhite <= highWhite) listOf(lowWhite, (lowWhite + highWhite) / 2, highWhite)
    else listOf(reference.first, (reference.first + reference.last) / 2, reference.last)
    var max3d = 0.0
    var maxLat = 0.0
    for (w in checkWhites) {
      val a = actual.at(w)
      val r = reference.at(w)
      val d = a - r
      val distMm = hypot(hypot(d.x.toDouble(), d.y.toDouble()), d.z.toDouble()) * 1000.0
      val latMm = abs(reference.keysFrom(StudioKeys.semitoneOfWhite(w), a.x, a.z).toDouble()) *
        reference.keyScale * KeyboardSpan.FULL_SIZE_PITCH * 1000.0
      if (distMm > max3d) max3d = distMm
      if (latMm > maxLat) maxLat = latMm
    }
    return SampleError(max3d, maxLat, actual.keyScale * KeyboardSpan.FULL_SIZE_PITCH * 1000.0)
  }

  /** Ground-truth keyboard span built from every valid mark in the full recording. */
  private fun sessionTruth(presses: List<RecordedPress>): KeyboardSpan {
    val learner = KeyboardLearner()
    for (press in presses) press.mark()?.let { (white, tip) -> learner.saw(white, tip) }
    return requireNotNull(learner.line?.span()) { "recording must yield a full-session reference line" }
  }

  /**
   * Replays [presses] in timestamp order through [HandTracker] and [RealPianoGuide], returning the
   * press number where the guide first appeared and snapshots of [RealPianoGuide.songSpan] at 5, 12,
   * and 30 (or final) presses.
   */
  private fun replayThroughGuide(
    presses: List<RecordedPress>,
    recalledStart: KeyboardSpan? = null,
  ): Pair<Int, Map<Int, KeyboardSpan?>> {
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    shadowOf(RuntimeEnvironment.getApplication().packageManager)
      .setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(RealPianoGuideTest.MidiActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val hands = getField<HandTracker>(activity, "hands")
    setField(hands, "job", kotlinx.coroutines.Job())
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")

    activity.findViewById<Button>(R.id.studioSpace).performClick()
    clock.idle()
    activity.findViewById<Button>(R.id.studioInstrument).performClick()
    clock.idle()
    midi.onDevicesChanged(listOf("Recorded piano"))
    clock.idle()

    val guide = getField<RealPianoGuide>(getField<SpatialStudio>(activity, "studio"), "guide")
    if (recalledStart != null) {
      val (first, second) = recalledStart.ends
      assertTrue("recalled start span must be accepted", guide.remembered(first, second, recalledStart.pitchDeg))
      clock.idle()
    }

    var foundAt = -1
    val checkpoints = listOf(5, 12, 30)
    val snapshots = mutableMapOf<Int, KeyboardSpan?>()

    for ((index, press) in presses.withIndex()) {
      clock.idleFor(Duration.ofMillis(2500))
      var now = press.moments.minOf { it.dt }
      var sounded = false
      fun sound() {
        sounded = true
        hands.press(
          if (press.askedFinger > 0) "finger" else "letter",
          if (press.askedRight) "R" else "L",
          press.askedFinger,
          "C",
          press.midi,
          press.rightKey,
          null
        )
      }
      for (moment in press.moments.sortedBy { it.dt }) {
        if (!sounded && moment.dt >= 0) {
          clock.idleFor(Duration.ofMillis((0 - now).toLong()))
          now = 0
          sound()
        }
        clock.idleFor(Duration.ofMillis((moment.dt - now).toLong()))
        now = moment.dt
        val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
        for (finger in 0..4) System.arraycopy(moment.xyz, finger * 3, joints, HandTracker.TIPS[finger] * 3, 3)
        hands.acceptFrame(moment.right, true, joints)
      }
      if (!sounded) sound()
      clock.idleFor(Duration.ofMillis(600))
      val step = index + 1
      val span = guide.songSpan()
      if (foundAt < 0 && span != null) foundAt = step
      if (step in checkpoints) snapshots[step] = span
    }
    // For recordings shorter than 30 presses, record the final aligned span under the 30-press column.
    if (30 !in snapshots) snapshots[30] = guide.songSpan()

    controller.pause().stop().destroy()
    return foundAt to snapshots
  }

  private fun offsetAlongKeys(span: KeyboardSpan, metres: Float): KeyboardSpan {
    val (low, high) = span.ends
    val across = high.tip - low.tip
    val len = hypot(across.x, across.z)
    val shift = Vector3(across.x / len * metres, 0f, across.z / len * metres)
    return KeyboardSpan.measure(GuidePoint(low.midi, low.tip + shift), GuidePoint(high.midi, high.tip + shift), span.cardAt, span.pitchDeg)!!
  }

  @Test fun alignmentReplayHarnessReportsMillimetreErrorsAndEnforcesThresholds() {
    val results = RECORDINGS.map { rec ->
      val presses = RecordedPress.read(rec.resource)
      val truth = sessionTruth(presses)
      val (foundAt, autoSnaps) = replayThroughGuide(presses)
      val (_, settledSnaps) = replayThroughGuide(presses, recalledStart = offsetAlongKeys(truth, .010f))
      ReplayMetrics(
        recording = rec,
        presses = presses.size,
        foundAtPress = foundAt,
        at5 = autoSnaps[5]?.let { spanErrorMm(it, truth) },
        at12 = autoSnaps[12]?.let { spanErrorMm(it, truth) },
        at30 = autoSnaps[30]?.let { spanErrorMm(it, truth) },
        vsByHandAt30 = if (rec.byHand != null) autoSnaps[30]?.let { spanErrorMm(it, rec.byHand) } else null,
        settledAt30 = settledSnaps[30]?.let { spanErrorMm(it, truth) },
      )
    }

    fun fmt(err: SampleError?): String = if (err == null) "—" else String.format(Locale.US, "%.1f (%.1f lat)", err.max3dMm, err.lateralMm)
    fun fmt3d(err: SampleError?): String = if (err == null) "—" else String.format(Locale.US, "%.1f", err.max3dMm)

    val report = buildString {
      appendLine("=== Alignment Replay Harness (max 3D mm across C span vs full-session truth) ===")
      appendLine(String.format(Locale.US, "%-24s %7s %7s %-14s %-15s %-15s %9s %12s %11s",
        "Recording", "Presses", "Found@", "@5mm", "@12mm", "@30mm", "Pitch", "Settled@30", "VsByHand"))
      for (m in results) {
        val pitch = m.at30?.let { String.format(Locale.US, "%.2f mm", it.pitchMm) } ?: "—"
        appendLine(String.format(Locale.US, "%-24s %7d %7d %-14s %-15s %-15s %9s %12s %11s",
          m.recording.name, m.presses, m.foundAtPress, fmt(m.at5), fmt(m.at12), fmt(m.at30),
          pitch, fmt3d(m.settledAt30), fmt3d(m.vsByHandAt30)))
      }
    }
    println(report)

    for (m in results) {
      val rec = m.recording
      assertTrue("${rec.name}: found at press ${m.foundAtPress}, expected <= ${rec.maxFoundAtPress}\n$report",
        m.foundAtPress in 1..rec.maxFoundAtPress)
      if (rec.maxErrorMmAt5 != null) {
        assertNotNull("${rec.name}: expected span by press 5\n$report", m.at5)
        assertTrue("${rec.name}: @5 error ${m.at5!!.max3dMm} mm > ${rec.maxErrorMmAt5} mm\n$report",
          m.at5.max3dMm <= rec.maxErrorMmAt5)
      }
      assertNotNull("${rec.name}: expected span by press 12\n$report", m.at12)
      assertTrue("${rec.name}: @12 error ${m.at12!!.max3dMm} mm > ${rec.maxErrorMmAt12} mm\n$report",
        m.at12.max3dMm <= rec.maxErrorMmAt12)
      assertNotNull("${rec.name}: expected span by press 30/final\n$report", m.at30)
      assertTrue("${rec.name}: @30 error ${m.at30!!.max3dMm} mm > ${rec.maxErrorMmAt30} mm\n$report",
        m.at30.max3dMm <= rec.maxErrorMmAt30)
      assertTrue("${rec.name}: @30 lateral error ${m.at30.lateralMm} mm > ${rec.maxLateralMmAt30} mm\n$report",
        m.at30.lateralMm <= rec.maxLateralMmAt30)
      val pitchDiff = abs(m.at30.pitchMm - KeyboardSpan.FULL_SIZE_PITCH * 1000.0)
      assertTrue("${rec.name}: pitch diff $pitchDiff mm/key > ${rec.maxPitchDiffMm} mm/key\n$report",
        pitchDiff <= rec.maxPitchDiffMm)
      if (rec.maxVsByHandMm != null) {
        assertNotNull("${rec.name}: expected vs-by-hand comparison\n$report", m.vsByHandAt30)
        assertTrue("${rec.name}: vs hand-held Cs ${m.vsByHandAt30!!.max3dMm} mm > ${rec.maxVsByHandMm} mm\n$report",
          m.vsByHandAt30.max3dMm <= rec.maxVsByHandMm)
      }
      assertNotNull("${rec.name}: expected settled span\n$report", m.settledAt30)
      assertTrue("${rec.name}: settled error ${m.settledAt30!!.max3dMm} mm > ${rec.maxSettledMmAt30} mm\n$report",
        m.settledAt30.max3dMm <= rec.maxSettledMmAt30)
    }
  }

  private companion object {
    // Two Cs measured by hand during the Letters recording (same coordinates as KeyboardLearnerTest).
    val LETTERS_BY_HAND = KeyboardSpan.measure(
      GuidePoint(48, Vector3(.3046f, -.9131f, 2.8344f)),
      GuidePoint(72, Vector3(.2435f, -.9122f, 3.1533f))
    )!!

    /**
     * Stored regression thresholds for every 3D fingertip recording in app/src/test/resources.
     * Calibrated directly from today's baseline on main (with <= 0.4 mm rounding headroom) so any
     * alignment regression fails loudly.
     */
    val RECORDINGS = listOf(
      Recording(
        name = "hand-at-key-presses",
        resource = "/hand-at-key-presses.csv",
        byHand = LETTERS_BY_HAND,
        maxFoundAtPress = 9,     // baseline: press 9
        maxErrorMmAt5 = null,    // baseline: not yet found at 5
        maxErrorMmAt12 = 5.5,    // baseline: 5.2 mm 3D (4.4 mm lateral)
        maxErrorMmAt30 = 2.0,    // baseline: 1.8 mm 3D at 24/final presses
        maxLateralMmAt30 = 0.6,  // baseline: 0.4 mm lateral
        maxPitchDiffMm = 0.25,   // baseline: 23.63 mm/key (+0.13 mm)
        maxVsByHandMm = 11.5,    // baseline: 11.2 mm 3D vs hand-held Cs
        maxSettledMmAt30 = 2.0,  // baseline: 1.5 mm after settling from +10 mm recalled offset
      ),
      Recording(
        name = "finger-at-key-presses",
        resource = "/finger-at-key-presses.csv",
        byHand = null,
        maxFoundAtPress = 7,     // baseline: press 7
        maxErrorMmAt5 = null,    // baseline: not yet found at 5
        maxErrorMmAt12 = 9.0,    // baseline: 8.6 mm 3D (1.6 mm lateral)
        maxErrorMmAt30 = 0.8,    // baseline: 0.5 mm 3D at 19/final presses
        maxLateralMmAt30 = 0.7,  // baseline: 0.5 mm lateral
        maxPitchDiffMm = 0.35,   // baseline: 23.25 mm/key (-0.25 mm)
        maxVsByHandMm = null,
        maxSettledMmAt30 = 10.2, // baseline: 10.0 mm (< SURE_MARKS non-thumb marks in 19 presses)
      ),
    )
  }
}
