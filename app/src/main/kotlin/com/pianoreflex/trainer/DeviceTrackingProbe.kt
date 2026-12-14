package com.pianoreflex.trainer

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import androidx.xr.runtime.Config
import androidx.xr.runtime.PlaneTrackingMode
import androidx.xr.runtime.QrCodeTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureResult
import androidx.xr.runtime.SessionConfigureSuccess
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** The slice of [Session] that [DeviceTrackingProbe] configures; lets tests exercise both a real session and fakes. */
internal interface TrackingTarget {
  val config: Config
  fun configure(config: Config): SessionConfigureResult
}

internal fun Session.asTrackingTarget(): TrackingTarget = object : TrackingTarget {
  override val config: Config get() = this@asTrackingTarget.config
  override fun configure(config: Config): SessionConfigureResult = this@asTrackingTarget.configure(config)
}

/**
 * Asks an XR device, only when the player presses the button in Settings, whether its session will
 * follow a printed QR code and flat surfaces, putting the previous session configuration back after
 * each check and writing every answer to the diagnostic log.
 *
 * Why this runs off the main thread with a time limit:
 * [Session.configure] blocks its caller with `runBlocking` over `configurationMutex`. Once a
 * resumed session has been configured once, `Session.updateLoop` holds `configurationMutex` across
 * every `runtime.update()` call. In the test runtime (`FakePerceptionRuntime`), `update()` parks on
 * a one-permit semaphore after its first pass, so any second `configure` call deadlocks on the
 * mutex; on real glasses (`OpenXrRuntime`), `update()` yields every 20 ms, but a hung or crashing
 * native `configure` call would otherwise freeze the UI or close the app on every launch.
 *
 * Before asking anything, the current app version is written synchronously to [prefs]; if the
 * process never comes back, the button is not offered again until a newer version is installed.
 */
internal class DeviceTrackingProbe(
  private val prefs: SharedPreferences,
  private val version: String,
  private val log: (String) -> Unit = { DiagLog.log("studio", it) },
  private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
  private val scenePermissionHeld: () -> Boolean = { false },
) {
  sealed class Outcome {
    data class Answered(val lines: List<String>, val summary: String) : Outcome()
    data class TimedOut(val lines: List<String>) : Outcome()
    data object Skipped : Outcome()
  }

  /** True when an earlier run of this same app version never came back from asking. */
  val blocked: Boolean

  /** True when a check in this launch timed out and its worker thread may still be wedged on the session lock. */
  var timedOut: Boolean = false
    private set

  private var running = false
  private var blockedLogged = false

  /** Latest log lines from this probe, kept for the head of the diagnostic log as well. */
  var facts: List<String> = emptyList()
    private set

  init {
    val previous = prefs.getString(PREF_ASKING_VERSION, null)
    if (previous == version) {
      blocked = true
    } else {
      blocked = false
      if (previous != null) prefs.edit { remove(PREF_ASKING_VERSION) }
    }
  }

  /** Writes one diagnostic line when an earlier run of this version never came back from asking. */
  fun recordBlockedIfNeeded() {
    if (!blocked || blockedLogged) return
    blockedLogged = true
    log(DID_NOT_RETURN_LOG)
    facts = listOf(DID_NOT_RETURN_LOG)
  }

  /**
   * Asks for QR code tracking (static, 5 cm) and then flat surfaces, restoring the session's prior
   * configuration after each. Must be called from a coroutine on the main thread; every blocking
   * [TrackingTarget.configure] call runs on a dedicated daemon worker thread with a [timeoutMs] limit.
   */
  suspend fun ask(openTarget: suspend () -> TrackingTarget): Outcome {
    if (blocked || running || timedOut) return Outcome.Skipped
    running = true
    markAsking()
    var workerInFlight = false
    val recorded = mutableListOf<String>()
    try {
      val target = openWithTimeout(openTarget, recorded)
      if (target == null) {
        facts = recorded.toList()
        return if (recorded.any { "did not answer in time" in it }) Outcome.TimedOut(recorded.toList())
        else Outcome.Answered(recorded.toList(), recorded.firstOrNull()?.removePrefix("sight: ").orEmpty())
      }

      // Pass a concrete printed size (5 cm) so OpenXrRuntime does not reject size 0f on devices
      // that support fixed-size QR tracking without automatic size estimation.
      workerInFlight = true
      val qr = askOne(target, QR_LABEL) { before ->
        Config.Builder(before)
          .setQrCodeTracking(QrCodeTrackingMode.STATIC)
          .setQrCodeSizeMeters(QR_CODE_SIZE_M)
          .build()
      }
      recorded += qr.line
      if (qr.timedOut) {
        timedOut = true
        facts = recorded.toList()
        return Outcome.TimedOut(recorded.toList())
      }

      val planes = askOne(target, PLANES_LABEL) { before ->
        Config.Builder(before)
          .setPlaneTracking(PlaneTrackingMode.HORIZONTAL_AND_VERTICAL)
          .build()
      }
      recorded += planes.line
      if (planes.timedOut) {
        timedOut = true
        facts = recorded.toList()
        return Outcome.TimedOut(recorded.toList())
      }

      workerInFlight = false
      facts = recorded.toList()
      val summary = "QR code: ${qr.answer}; flat surfaces: ${planes.answer}"
      return Outcome.Answered(recorded.toList(), summary)
    } catch (e: CancellationException) {
      throw e
    } finally {
      running = false
      // Only clear when no worker thread is still inside configure(); a timed-out or cancelled
      // worker clears it in onLateReturn if it ever finishes, or leaves it set if it crashes.
      if (!workerInFlight) clearAsking()
    }
  }

  private suspend fun openWithTimeout(
    openTarget: suspend () -> TrackingTarget,
    recorded: MutableList<String>,
  ): TrackingTarget? {
    return try {
      val opened = withTimeoutOrNull(timeoutMs) { openTarget() }
      if (opened == null) {
        val line = "sight: opening the session did not answer in time (${formatTimeout(timeoutMs)})"
        log(line)
        recorded += line
      }
      opened
    } catch (e: CancellationException) {
      throw e
    } catch (t: Throwable) {
      val line = "sight: opening the session answered ${describeError(t)}"
      log(line)
      recorded += line
      null
    }
  }

  private data class Step(val answer: String, val line: String, val timedOut: Boolean)

  private suspend fun askOne(
    target: TrackingTarget,
    label: String,
    wantedFor: (Config) -> Config,
  ): Step {
    val before = target.config
    val wanted = wantedFor(before)
    val asked = runTimed(
      work = { target.configure(wanted) },
      onLateReturn = { res ->
        if (res is SessionConfigureSuccess || target.config != before) {
          try { target.configure(before) } catch (_: Throwable) {}
        }
        clearAsking()
      },
    )
    return when (asked) {
      is Timed.Timeout -> {
        val line = "sight: $label did not answer in time (${formatTimeout(timeoutMs)})"
        log(line)
        Step("did not answer in time", line, timedOut = true)
      }
      is Timed.Done -> {
        val name = asked.value.javaClass.simpleName
        val needsRestore = asked.value is SessionConfigureSuccess || target.config != before
        if (!needsRestore) {
          val line = "sight: $label answered $name"
          log(line)
          Step(name, line, timedOut = false)
        } else {
          finishWithRestore(target, before, label, name)
        }
      }
      is Timed.Failed -> {
        val name = describeError(asked.error)
        if (target.config != before) {
          finishWithRestore(target, before, label, name)
        } else {
          val line = "sight: $label answered $name"
          log(line)
          Step(name, line, timedOut = false)
        }
      }
    }
  }

  private suspend fun finishWithRestore(
    target: TrackingTarget,
    before: Config,
    label: String,
    answerName: String,
  ): Step {
    val restored = runTimed(
      work = { target.configure(before) },
      onLateReturn = { clearAsking() },
    )
    return when (restored) {
      is Timed.Done -> {
        val suffix = if (restored.value is SessionConfigureSuccess) ", put back"
        else ", putting back answered ${restored.value.javaClass.simpleName}"
        val line = "sight: $label answered $answerName$suffix"
        log(line)
        Step(answerName, line, timedOut = false)
      }
      is Timed.Failed -> {
        val line = "sight: $label answered $answerName, putting back failed (${describeError(restored.error)})"
        log(line)
        Step(answerName, line, timedOut = false)
      }
      is Timed.Timeout -> {
        val line = "sight: $label answered $answerName, putting back did not answer in time (${formatTimeout(timeoutMs)})"
        log(line)
        Step(answerName, line, timedOut = true)
      }
    }
  }

  private sealed class Timed<out T> {
    data class Done<T>(val value: T) : Timed<T>()
    data class Failed(val error: Throwable) : Timed<Nothing>()
    data object Timeout : Timed<Nothing>()
  }

  /**
   * Runs a blocking [work] call on a daemon thread and waits up to [timeoutMs] without blocking the
   * caller's thread. Unlike `withContext(Dispatchers.IO)`, this returns immediately when the time
   * limit passes even if [work] is stuck on a non-cancellable mutex or native call.
   *
   * An atomic handoff guarantees either the caller owns the result or [onLateReturn] runs on the
   * worker if [work] ever finishes after the timeout or cancellation.
   */
  private suspend fun <T> runTimed(
    work: () -> T,
    onLateReturn: (T?) -> Unit,
  ): Timed<T> {
    val done = CompletableDeferred<Result<T>>()
    val claimed = AtomicBoolean(false)
    val worker = Thread({
      var value: T? = null
      val outcome = try {
        Result.success(work().also { value = it })
      } catch (t: Throwable) {
        Result.failure(t)
      }
      if (claimed.compareAndSet(false, true)) {
        done.complete(outcome)
      } else {
        try { onLateReturn(value) } catch (_: Throwable) {}
      }
    }, "sight-probe").apply { isDaemon = true }
    worker.start()
    val got = try {
      withTimeoutOrNull(timeoutMs) { done.await() }
    } catch (e: CancellationException) {
      if (claimed.compareAndSet(false, true)) worker.interrupt()
      throw e
    }
    if (got == null) {
      if (claimed.compareAndSet(false, true)) {
        worker.interrupt()
        return Timed.Timeout
      }
      // The worker won the race right as the timeout fired; read its result immediately.
      val raced = done.await()
      return raced.fold(onSuccess = { Timed.Done(it) }, onFailure = { Timed.Failed(it) })
    }
    return got.fold(onSuccess = { Timed.Done(it) }, onFailure = { Timed.Failed(it) })
  }

  private fun describeError(t: Throwable): String {
    val name = t.javaClass.simpleName.ifEmpty { t.javaClass.name }
    val detail = when (t) {
      is SecurityException -> {
        val msg = t.message?.trim().orEmpty()
        val perm = if (scenePermissionHeld()) "SCENE_UNDERSTANDING_COARSE held" else "SCENE_UNDERSTANDING_COARSE not held"
        if (msg.isEmpty()) perm else "$msg; $perm"
      }
      else -> t.message?.trim().orEmpty()
    }
    return if (detail.isEmpty()) name else "$name ($detail)"
  }

  private fun markAsking() {
    prefs.edit(commit = true) { putString(PREF_ASKING_VERSION, version) }
  }

  private fun clearAsking() {
    prefs.edit(commit = true) { remove(PREF_ASKING_VERSION) }
  }

  companion object {
    const val PREF_ASKING_VERSION = "sightProbeAskingVersion"
    const val DEFAULT_TIMEOUT_MS = 5000L
    const val QR_CODE_SIZE_M = 0.05f
    const val QR_LABEL = "QR code tracking (static, 5 cm)"
    const val PLANES_LABEL = "flat surfaces"
    const val DID_NOT_RETURN_LOG =
      "sight: the app did not come back last time the glasses were asked what they can follow: not offered again in this version"

    fun appVersion(context: Context): String = try {
      val info = context.packageManager.getPackageInfo(context.packageName, 0)
      "${info.versionName ?: ""} (${PackageInfoCompat.getLongVersionCode(info)})"
    } catch (_: Exception) {
      "unknown"
    }

    internal fun formatTimeout(ms: Long): String =
      if (ms >= 1000L && ms % 1000L == 0L) "${ms / 1000L} s" else "$ms ms"
  }
}
