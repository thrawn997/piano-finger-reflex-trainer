package com.pianoreflex.trainer

import android.os.SystemClock
import android.view.WindowManager
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Vector3
import kotlinx.coroutines.yield

/**
 * A drill of the path as it is seen on the stage at the keys. The app runs it, judges it and keeps what was played, exactly as it does for
 * the card that the drill has in the app's own window.
 */
internal interface StageDrill {
  /** Makes its pictures, the first time it is wanted. */
  fun make()
  /** The keys are where the stage is now. */
  fun lay()
  /** What is to be played for a [step], counted from 1, is there to be looked at. */
  fun open(step: Int, now: Long)
  /** A key was played [at] some time that the drill itself did not take. */
  fun press(midi: Int, velocity: Int, at: Long, now: Long)
  /** The next picture. Returns false once the step has been reached, and that has been seen. */
  fun frame(now: Long): Boolean
  /** It is left, whatever is going on. */
  fun leave()
}

/**
 * The drills of the path that are played on a stage at the keys, where the others have a prompt: a phrase in rhythm, a scale. One go follows
 * another, without a hand leaving the keys, until the step is reached or the player stops. The console says what it is before and how it
 * went after, and meanwhile its strip is there to stop it.
 */
internal class SpatialDrills(activity: MainActivity, session: Session, eyes: () -> Vector3?, private val keys: (Int) -> SongPlacement?, onActive: (Boolean) -> Unit,
  private val world: GameWorld) : StageShow(activity, session, eyes, onActive) {
  /** The step whose drill has the keys, counted from 1, or 0. */
  var step = 0
    private set
  override val active get() = step > 0
  private val drills = HashMap<Int, StageDrill>()
  private var drill: StageDrill? = null

  override fun placement() = keys(step)

  /** Whether a step has a drill that is played here. */
  fun has(step: Int) = LessonPath.MODE[step - 1].let { it == StatsStore.RHYTHM || it == StatsStore.SCALE }

  /** Opens the drill of a [step]. Returns whether it could be: there have to be keys to play it at. */
  fun open(step: Int): Boolean {
    if (active || !has(step)) return false
    this.step = step
    if (!find()) {
      this.step = 0
      return false
    }
    host.drillOpened(step)
    onActive(true)
    prepare {
      val stage = stage()
      lay()
      stage.entity.setEnabled(true)
      // The picture in hand goes out before the next panels are made.
      yield()
      val mode = LessonPath.MODE[step - 1]
      val drill = drills.getOrPut(mode) { if (mode == StatsStore.SCALE) ScalePlay(host, stage, world) else RhythmPlay(host, stage, world) }
      drill.make()
      drill.lay()
      this.drill = drill
      val now = SystemClock.elapsedRealtime()
      drill.open(step, now)
      counted(now)
      keepOn(true)
      roll()
      DiagLog.log("game", "step $step is played on the stage at the keys")
    }
    return true
  }

  /** A key that the drill did not take is played while it has the keys. Returns whether that is so. */
  fun press(midi: Int, velocity: Int, at: Long): Boolean {
    if (!active) return false
    drill?.press(midi, velocity, at, SystemClock.elapsedRealtime())
    return true
  }

  override fun lay(stage: GameStage, at: SongPlacement) { drill?.lay() }

  override fun frame(now: Long) {
    picture(now)
    if (drill?.frame(now) == false) stop()
  }

  /** Nobody touches the screen while playing. */
  private fun keepOn(on: Boolean) {
    if (on) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
  }

  override fun stop() {
    if (!active) return
    halt()
    keepOn(false)
    if (drill != null) DiagLog.log("game", "step $step leaves the stage after ${counts()}")
    step = 0
    try {
      drill?.leave()
      stage?.clear()
      stage?.entity?.setEnabled(false)
    } catch (e: RuntimeException) {
      DiagLog.log("game", "the drill could not be put away: $e")
    }
    drill = null
    world.heat(0f)
    onActive(false)
    if (host.roundResult() == null) return
    host.updateLogCopy()
    host.syncStatsCopy()
  }

  override fun close() {
    super.close()
    drills.clear()
  }
}
