package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.widget.Button
import androidx.xr.arcore.HandJointType
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField

/** The whole app on glasses in front of a real piano, for a test to play: middle C is an octave right of the space's origin. */
internal class AtThePiano(before: (Context) -> Unit = {}) : AutoCloseable {
  private val controller = run {
    roomQuestionAnswered()
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    // A picture is drawn when the clock comes to it, not as fast as the test can ask for the next.
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    before(RuntimeEnvironment.getApplication())
    Robolectric.buildActivity(RealPianoGuideTest.MidiActivity::class.java).setup()
  }
  val activity: MainActivity = controller.get()
  private val clock = shadowOf(Looper.getMainLooper())
  private val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
  val studio: SpatialStudio get() = getField(activity, "studio")
  val songs: SpatialSongs get() = getField(studio, "songs")
  val session = runBlocking { (Session.create(activity as Context) as SessionCreateSuccess).session }

  fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
  /** In small steps: a clock with nothing waiting for it goes straight to the end, past every picture on the way. */
  fun pass(ms: Long) {
    var left = ms
    while (left > 0) {
      val step = minOf(left, 50L)
      clock.idleFor(Duration.ofMillis(step))
      left -= step
    }
  }
  fun press(note: Int, velocity: Int = 88) = midi.onNoteOn(note, velocity, "Test piano")
  fun release(note: Int) = midi.onNoteOff(note, "Test piano", SystemClock.elapsedRealtime())
  fun connect(on: Boolean = true) = midi.onDevicesChanged(if (on) listOf("Test piano") else emptyList())

  fun fingertip(right: Boolean, x: Float) {
    val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
    floatArrayOf(x, KEYS_UP, KEYS_BACK).copyInto(joints, HandTracker.TIPS[1] * 3)
    getField<HandTracker>(activity, "hands").handListener!!.onHand(right, true, joints)
  }

  /** Opens the studio with the piano connected. */
  fun open() {
    click(R.id.studioSpace)
    connect()
    pass(100)
    if (!getField<Boolean>(studio, "realPiano")) click(R.id.studioInstrument)
  }

  /** Holds the C an octave below middle C and the C an octave above it, which lines the keys up. */
  fun lineUp() {
    fun hold() { fingertip(false, 0f); fingertip(true, 14 * PITCH) }
    hold()
    press(48)
    pass(60)
    press(72)
    hold()
    pass(700)
  }

  /** The panel called [name], if the app has put one up, shown or not. */
  fun panel(name: String): PanelEntity? {
    fun find(e: Entity): PanelEntity? = e.children.firstNotNullOfOrNull { child ->
      (child as? PanelEntity)?.takeIf { !it.isMainPanelEntity && callInstanceMethod<String>(it.rtEntity, "getName") == name } ?: find(child)
    }
    return find(session.scene.activitySpace)
  }

  override fun close() {
    controller.pause().stop().destroy()
    ShadowChoreographer.reset()
  }

  companion object {
    /** Where the keys are: half a metre in front of the space's origin. */
    const val KEYS_UP = .74f
    const val KEYS_BACK = -.5f
    const val PITCH = KeyboardSpan.FULL_SIZE_PITCH
  }
}
