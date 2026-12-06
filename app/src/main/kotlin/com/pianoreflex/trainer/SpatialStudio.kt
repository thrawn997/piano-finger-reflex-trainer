package com.pianoreflex.trainer

import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.Toast
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.FloatSize3d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.InputEvent
import androidx.xr.scenecore.InteractableComponent
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.SpatialCapability
import androidx.xr.scenecore.SpatialEnvironment
import androidx.xr.scenecore.scene
import java.nio.file.Paths
import java.util.function.Consumer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Full Space presentation of the existing practice round. The activity owns MIDI, scoring and hands. */
class SpatialStudio(private val activity: MainActivity) : DefaultLifecycleObserver {
  private val space = activity.findViewById<Button>(R.id.studioSpace)
  private val instrument = activity.findViewById<Button>(R.id.studioInstrument)
  private var session: Session? = null
  val statsHost = FrameLayout(activity)
  private var statsPanel: PanelEntity? = null
  private var piano: GltfModelEntity? = null
  private var alcove: GltfModelEntity? = null
  private var letters: GltfModelEntity? = null
  private val assets = mutableListOf<GltfModel>()
  private var practiceVisible = false
  private var realPiano = false
  private var labelsVisible = false
  private var inStudio = false
  private var closed = false
  private var loading = false

  private val capabilitiesChanged = Consumer<Set<SpatialCapability>> { if (!closed) refresh() }

  fun connect() {
    activity.findViewById<View>(R.id.studioActions).visibility = View.VISIBLE
    space.setOnClickListener {
      activity.lifecycleScope.launch {
        space.isEnabled = false
        try {
          val current = session ?: openSession()
          if (inStudio) current.scene.requestHomeSpace()
          else if (supportsStudio(current)) refresh()
          else current.scene.requestFullSpace()
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          unavailable(e)
        } finally {
          if (!loading) space.isEnabled = true
        }
      }
    }
    instrument.setOnClickListener {
      realPiano = !realPiano
      refresh()
    }
  }

  private suspend fun openSession(): Session {
    // The runtime returns the same session for the activity used by HandTracker.
    val result = Session.create(activity as Context)
    check(result is SessionCreateSuccess) { result.javaClass.simpleName }
    val current = result.session
    current.scene.addSpatialCapabilitiesChangedListener(capabilitiesChanged)
    session = current
    // Registered after the session, so our scene resources are released first on destroy.
    activity.lifecycle.addObserver(this)
    return current
  }

  private fun supportsStudio(current: Session): Boolean {
    val caps = current.scene.spatialCapabilities
    return SpatialCapability.SPATIAL_UI in caps && SpatialCapability.SPATIAL_3D_CONTENT in caps
  }

  fun setPracticeVisible(visible: Boolean) {
    practiceVisible = visible
    refresh()
  }

  fun setLabelsVisible(visible: Boolean) {
    labelsVisible = visible
    letters?.setEnabled(visible)
  }

  private fun refresh() {
    val current = session ?: return
    val fullSpace = supportsStudio(current)
    if (fullSpace && practiceVisible && piano == null && !loading) {
      loadStudio(current)
      return
    }
    inStudio = fullSpace && piano != null
    val practicing = inStudio && practiceVisible
    val virtual = practicing && !realPiano
    statsPanel?.setEnabled(practicing)
    piano?.setEnabled(virtual)
    alcove?.setEnabled(virtual)
    space.setText(if (inStudio) R.string.studio_leave else R.string.studio_enter)
    instrument.visibility = if (inStudio) View.VISIBLE else View.GONE
    instrument.setText(if (realPiano) R.string.studio_virtual_piano else R.string.studio_real_piano)
    activity.setStudioLayout(practicing)

    // In room mode the system can show the real keyboard and both hands through passthrough.
    val opacity = when {
      !practicing -> SpatialEnvironment.NO_PASSTHROUGH_OPACITY_PREFERENCE
      realPiano -> 1f
      else -> 0f
    }
    if (SpatialCapability.PASSTHROUGH_CONTROL in current.scene.spatialCapabilities || !practicing) {
      current.scene.spatialEnvironment.preferredPassthroughOpacity = opacity
    }
  }

  private fun loadStudio(current: Session) {
    loading = true
    space.isEnabled = false
    activity.lifecycleScope.launch {
      try {
        val models = listOf("case", "ivory", "ebony", "letters", "alcove").associateWith { name ->
          GltfModel.create(current, Paths.get("studio/$name.glb")).also { assets.add(it) }
        }
        if (closed) return@launch
        if (!practiceVisible || !supportsStudio(current)) {
          clearModels()
          return@launch
        }
        val stand = current.scene.mainPanelEntity
        val boardPose = Pose(Vector3(0f, -stand.size.height / 2f - .04f, .48f), Quaternion.fromEulerAngles(14f, 0f, 0f))
        val board = GltfModelEntity.create(current, models.getValue("case"), boardPose)
        // Keep the instrument detached until all keys are ready for input.
        piano = board
        val move = MovableComponent.createSystemMovable(current, scaleInZ = false)
        move.size = FloatSize3d(.70f, .08f, .25f)
        board.addComponent(move)
        for (index in 0 until 14) {
          val degree = index % 7
          val semitone = index / 7 * 12 + WHITE_SEMITONES[degree]
          val x = (index - 6.5f) * WHITE_SPACING
          addKey(current, models.getValue("ivory"), board, Vector3(x, 0f, 0f), semitone, index)
          if (degree != 2 && degree != 6) {
            addKey(current, models.getValue("ebony"), board,
              Vector3(x + WHITE_SPACING / 2, .019f, -.034f), semitone + 1, -1)
          }
        }
        letters = GltfModelEntity.create(current, models.getValue("letters"), parent = board)
        letters?.setEnabled(labelsVisible)
        alcove = GltfModelEntity.create(current, models.getValue("alcove"), parent = stand)
        val sidePose = Pose(Vector3(stand.size.width / 2f + .16f, 0f, .08f), Quaternion.fromEulerAngles(0f, -18f, 0f))
        statsPanel = PanelEntity.create(current, statsHost, FloatSize2d(.25f, .31f), "Practice statistics", sidePose, stand)
        statsPanel?.addComponent(MovableComponent.createSystemMovable(current, scaleInZ = false))
        board.parent = stand
        refresh()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        clearModels()
        activity.setStudioLayout(false)
        inStudio = false
        unavailable(e)
        if (supportsStudio(current)) current.scene.requestHomeSpace()
      } finally {
        loading = false
        space.isEnabled = true
      }
    }
  }

  private fun addKey(
    current: Session, model: GltfModel, board: GltfModelEntity, at: Vector3, semitone: Int, whiteIndex: Int,
  ) {
    val rest = Pose(at)
    val down = Pose(at + Vector3(0f, -.006f, 0f))
    val key = GltfModelEntity.create(current, model, rest, board)
    key.contentDescription = NOTE_NAMES[semitone % 12] + (4 + semitone / 12)
    check(key.addComponent(InteractableComponent.create(current) { event ->
      when (event.action) {
        InputEvent.Action.DOWN -> if (inStudio && practiceVisible && !realPiano) {
          key.setPose(down)
          activity.playStudioKey(semitone, whiteIndex)
        }
        InputEvent.Action.UP, InputEvent.Action.CANCEL -> key.setPose(rest)
      }
    }))
  }

  private fun unavailable(e: Exception) {
    DiagLog.log("studio", "Could not open spatial studio: $e")
    Toast.makeText(activity, R.string.studio_unavailable, Toast.LENGTH_LONG).show()
  }

  private fun clearModels() {
    // Detaching lets SceneCore reclaim the entities. The session is shared with the hand recorder.
    statsPanel?.parent = null
    statsPanel = null
    piano?.parent = null
    alcove?.parent = null
    piano = null
    alcove = null
    letters = null
    assets.forEach { it.close() }
    assets.clear()
  }

  override fun onDestroy(owner: LifecycleOwner) {
    closed = true
    val current = session ?: return
    current.scene.removeSpatialCapabilitiesChangedListener(capabilitiesChanged)
    clearModels()
  }

  private companion object {
    const val WHITE_SPACING = .046f
    val WHITE_SEMITONES = intArrayOf(0, 2, 4, 5, 7, 9, 11)
    val NOTE_NAMES = arrayOf("C", "C sharp", "D", "D sharp", "E", "F", "F sharp", "G", "G sharp", "A", "A sharp", "B")
  }
}
