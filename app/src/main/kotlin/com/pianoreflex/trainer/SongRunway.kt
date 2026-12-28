package com.pianoreflex.trainer

import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import kotlin.math.atan2

/**
 * What a song needs at the keys: the road its notes come down, a sign beside that says how it is going, and the
 * card for when it is over. They stand on one [stage] that is kept where the keys were measured.
 *
 * Nothing in it is a model. The glasses' renderer has closed the app over models more than once; these are panels,
 * made when Songs is first opened and used again for every song.
 *
 * @param eyes where the player's head is, in the space the keys were measured in, or null while that is not known.
 * @param tapped told what was chosen on the card.
 */
internal class SongRunway(activity: MainActivity, private val session: Session, eyes: () -> Vector3?, tapped: (SongOffer) -> Unit, stop: () -> Unit) {
  /** The keys of a song, in plain metres: X to the right along them, Y up and -Z away from the player. */
  val stage = Entity.create(session, "Song stage").apply { setEnabled(false) }
  private val road = SongRoad(activity, session, stage, eyes)
  private val board = SongSign(activity, stop)
  private val sign = PanelEntity.create(session, board, FloatSize2d(SIGN_WIDTH, SIGN_WIDTH * SongSign.H / SongSign.W), "Song sign", parent = stage).apply {
    rounded(SIGN_WIDTH * SongSign.ROUND / SongSign.W)
    setEnabled(false)
  }
  private val result = SongResult(activity, tapped)
  private val card = PanelEntity.create(session, result, FloatSize2d(RESULT_WIDTH, RESULT_WIDTH * SongResult.H / SongResult.W), "Song result", parent = stage).apply {
    rounded(RESULT_WIDTH * SongResult.ROUND / SongResult.W)
    setEnabled(false)
  }
  private lateinit var placement: SongPlacement
  private var shown: SongChart? = null
  private var way = SongWay.AHEAD
  private var playing = false

  /** Puts it all on the keys, with nothing of any song there yet. */
  fun place(where: SongPlacement) {
    shown = null
    playing = false
    sign.setEnabled(false)
    card.setEnabled(false)
    road.clear()
    relocate(where)
    stage.setEnabled(true)
  }

  /** The keys have been found a little way from where they were: whatever is going on goes on there. */
  fun relocate(where: SongPlacement) {
    placement = where
    stage.parent = where.parent
    if (where.parent === session.scene.activitySpace) refreshPhysicalOrigin() else stage.setPose(where.origin)
    road.place(where)
    stand()
  }

  /** Where the sign and the card stand, both leaned back to the player. */
  private fun stand() {
    val at = placement
    if (shown != null) {
      val beside = road.beside(SIGN_WIDTH / 2 + SIGN_GAP, SIGN_OUT) + Vector3(0f, SIGN_UP, 0f)
      sign.setPose(Pose(beside, leaned(road.eye, beside)))
    }
    // How it went stands where the eyes are when the last note has landed: over the keys, just beyond the line.
    val extent = shown?.extent
    val center = when {
      extent != null && extent.last >= 24 -> (at.shape.tail(extent.first) + at.shape.tail(extent.last)) / 2
      shown?.spanTwoOctaves == true -> SongPlacement.TWO_OCTAVE_MIDDLE
      else -> SongPlacement.MIDDLE
    }
    val middle = at.top(at.base, center)
    card.setPose(Pose(middle + Vector3(0f, at.blackUp * at.scale + RESULT_UP, -RESULT_BACK), facing(at.adjustable)))
  }

  /** Marks the keys a song uses, with the name of each on it. */
  fun lanes(chart: SongChart) {
    if (chart === shown) return
    shown = chart
    road.lay(chart, way)
    // Round the black keys, on measured keys only: they show whether what is drawn lies on the keys.
    road.view.outlined = if (placement.adjustable && !playing) {
      val end = if (chart.spanTwoOctaves) maxOf(23, chart.extent.last) else 11
      maxOf(0, placement.midiRange.first - placement.base)..minOf(end, placement.midiRange.last - placement.base)
    } else null
    stand()
  }

  /** A song is about to be played: its road rolls out over the water. */
  fun begin(chart: SongChart, hand: SongHand, way: SongWay, now: Long) {
    this.way = way
    playing = true
    shown = null
    lanes(chart)
    road.view.quiet()
    road.view.waitingFor = null
    road.view.fingers = if (hand == SongHand.NONE) emptyList() else chart.notes.indices.map { chart.finger(it, hand == SongHand.RIGHT) }
    road.roll(true, now)
    card.setEnabled(false)
    sign.setEnabled(true)
  }

  /** Back to choosing: the road is rolled up, and the keys of the song chosen stay marked. */
  fun browse(now: Long) {
    playing = false
    road.view.waitingFor = null
    road.view.quiet()
    road.roll(false, now)
    val current = shown
    shown = null
    current?.let { lanes(it) }
    sign.setEnabled(false)
    card.setEnabled(false)
  }

  /**
   * The song is over: shows how it went, with what can be done now to tap.
   *
   * @param stars the stars it was played for, or -1 where none are given.
   * @param offers what there is to tap, from left to right, with what it says, and the [best] of it.
   */
  fun finished(now: Long, headline: String, result: String, stars: Int, offers: List<Pair<SongOffer, String>>, best: SongOffer) {
    road.roll(false, now)
    sign.setEnabled(false)
    this.result.ask(shown?.id.orEmpty(), headline, result, stars, offers, best)
    card.setEnabled(true)
  }

  fun tell(title: String, played: Int, notes: Int, row: Int, heard: Boolean = false) = board.tell(title, played, notes, row, heard)

  /** Said across the road, where nothing moves until the player is ready. Null once the song goes. */
  fun waitFor(words: String?) { road.view.waitingFor = words }

  /** The next picture: of the run at the moment [at], which stands still until the player is ready, or with none, of what is left of the last one. */
  fun draw(run: SongRun?, now: Long, animate: Boolean, at: Long = now) {
    if (::placement.isInitialized) road.draw(run, now, animate, at)
  }

  /**
   * A key was played. [mark] is how it was judged, or null for a song that plays itself; [force] is from 0 to 1.
   * Returns the colour it was answered in, or null for a key that is not there.
   */
  fun feedback(midi: Int, good: Boolean, now: Long, mark: SongRun.Mark? = null, force: Float = .6f): Int? =
    road.played(midi, good, now, mark, force)

  /** A few words across the road, and a light that runs out over it. */
  fun cheer(words: String?, now: Long) {
    if (words != null) road.view.cheer(words, now)
    road.view.sweep(now)
  }

  /** How the drawing of the road went, for the log. */
  fun told() = road.told()

  /** The keys were measured in perception space. Moving the stage keeps the whole running song on them. */
  fun refreshPhysicalOrigin() {
    val scene = session.scene
    if (stage.parent !== scene.activitySpace || !::placement.isInitialized) return
    val at = scene.perceptionSpace.transformPoseTo(placement.origin, scene.activitySpace)
    if (stage.getPose() != at) stage.setPose(at)
  }

  fun hide() {
    road.view.quiet()
    stage.parent = null
  }

  companion object {
    const val SIGN_WIDTH = .180f
    /** The sign stands beside the road this far from its edge, this far out from the line, and with its middle this far up. */
    const val SIGN_GAP = .012f
    const val SIGN_OUT = .270f
    const val SIGN_UP = .062f
    const val RESULT_WIDTH = .220f
    const val RESULT_UP = .050f
    const val RESULT_BACK = .055f
    /** What is read over the keys is turned up to face a player who looks down on them: 48 degrees for a head in the usual place. */
    fun facing(adjustable: Boolean): Quaternion =
      Quaternion.fromEulerAngles(-((if (adjustable) PanelLean.degrees else KeyboardSpan.LEAN) + 3f), 0f, 0f)

    /** Leans something at [at] back to eyes at [eye], and leaves it square to the keys, as everything else there is. */
    fun leaned(eye: Vector3, at: Vector3): Quaternion =
      Quaternion.fromAxisAngle(Vector3.Right, -Math.toDegrees(atan2(eye.y - at.y, eye.z - at.z).toDouble()).toFloat())
  }
}
