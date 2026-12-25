package com.pianoreflex.trainer

import android.os.SystemClock
import android.view.Choreographer
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.scene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Something that has the keys to itself for a while and is played on a stage at them. The stage is made when it is first wanted and used
 * again after that. It stays where the keys are, and is drawn with every picture of the display.
 *
 * @param onActive the keys are taken, or given back.
 */
internal abstract class StageShow(protected val activity: MainActivity, protected val session: Session, private val eyes: () -> Vector3?,
  protected val onActive: (Boolean) -> Unit) : Choreographer.FrameCallback {
  protected val host: StudioHost = activity.studioHost()
  private val clock = Choreographer.getInstance()
  protected var stage: GameStage? = null
    private set
  private var where: SongPlacement? = null
  private var preparing: Job? = null
  private var checkedAt = 0L

  private var startedAt = 0L
  private var drawnAt = 0L
  private var pictures = 0
  private var late = 0

  /** Whether it has the keys. */
  abstract val active: Boolean
  /** It is being made ready, which takes a moment the first time. */
  protected val preparingIt get() = preparing?.isActive == true

  private val originChanged = Runnable { refresh() }

  init {
    try { session.scene.activitySpace.addOriginChangedListener(ContextCompat.getMainExecutor(activity), originChanged) }
    catch (e: RuntimeException) { DiagLog.log("game", "using periodic keyboard position checks: $e") }
  }

  /** The keys to play at, or null, having said why, while there are none. */
  protected abstract fun placement(): SongPlacement?

  /** Looks for the keys to play at. Returns whether there are any. */
  protected fun find(): Boolean {
    where = placement() ?: return false
    return true
  }

  protected fun stage(): GameStage = stage ?: GameStage(activity, session, eyes).also { stage = it }

  protected fun prepare(work: suspend () -> Unit) {
    preparing = activity.lifecycleScope.launch {
      try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) { failed(e) }
    }
  }

  /** Brings the stage to the keys. */
  protected fun lay() {
    val at = where ?: return
    lay(stage?.also { it.place(at) } ?: return, at)
  }

  /** The [stage] is [at] the keys: puts everything on it where it belongs. */
  protected abstract fun lay(stage: GameStage, at: SongPlacement)

  /** From here on it is drawn. */
  protected fun roll() {
    clock.removeFrameCallback(this)
    clock.postFrameCallback(this)
  }

  override fun doFrame(frameTimeNanos: Long) {
    if (!active) return
    clock.postFrameCallback(this)
    val now = SystemClock.elapsedRealtime()
    try {
      if (now - checkedAt >= CHECK_MS) {
        checkedAt = now
        refresh()
      }
      frame(now)
    } catch (e: RuntimeException) { failed(e) }
  }

  /** The next picture. */
  protected abstract fun frame(now: Long)

  /** From here on its pictures are counted. */
  protected fun counted(now: Long) {
    startedAt = now
    drawnAt = 0L
    pictures = 0
    late = 0
  }

  /** One of the pictures that are counted. */
  protected fun picture(now: Long) {
    if (drawnAt != 0L) {
      pictures++
      if (now - drawnAt > LATE_MS) late++
    }
    drawnAt = now
  }

  protected fun counts() = "${(SystemClock.elapsedRealtime() - startedAt) / 1000} s; $pictures pictures, $late of them late"

  /** The keys have been found a little way from where they were. */
  fun keysMoved() {
    if (active && stage != null && find()) lay()
  }

  private fun refresh() {
    try { stage?.refresh() }
    catch (e: RuntimeException) { DiagLog.log("game", "could not refresh the keyboard position: $e") }
  }

  protected fun failed(e: Exception) {
    DiagLog.log("game", "what was played at the keys could not go on: $e")
    stop()
  }

  /** The keys are given back, whatever is going on. */
  abstract fun stop()

  /** Nothing of it is drawn from here on. */
  protected fun halt() {
    preparing?.cancel()
    clock.removeFrameCallback(this)
  }

  open fun close() {
    stop()
    try { session.scene.activitySpace.removeOriginChangedListener(originChanged) } catch (_: RuntimeException) { }
    try { stage?.close() } catch (e: RuntimeException) { DiagLog.log("game", "the stage was already gone: $e") }
    stage = null
  }

  companion object {
    private const val CHECK_MS = 1000L
    private const val LATE_MS = 34L
  }
}
