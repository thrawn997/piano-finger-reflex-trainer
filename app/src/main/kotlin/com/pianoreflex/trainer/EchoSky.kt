package com.pianoreflex.trainer

import androidx.xr.runtime.math.Vector3

/**
 * The game of echoes where it is seen. The melody stands over the water like music on a stand, near enough to the keys for both to be
 * seen at once. Once all of it has been played back it flies off as a constellation, to its own place in the sky over the mountains.
 */
internal class EchoSky(private val stage: GameStage, songs: List<SongChart>) {
  private val context = stage.context
  private val melody = stage.picture(ConstellationView(context), EchoShape.W / 1000f, EchoShape.H / 1000f, 2200f, "Constellation")
  private val turn = stage.picture(EchoTurnView(context), EchoTurnView.WIDTH, EchoTurnView.HEIGHT, 2200f, "Whose turn")
  private val lanterns = stage.picture(LanternsView(context, LANTERNS_APART), LanternsView.wide(LANTERNS_APART) / 1000f, LanternsView.HEIGHT, 1100f,
    "Lanterns at the keys")
  private val thread = stage.picture(RayView(context), RayView.WIDTH, RayView.HEIGHT, 800f, "Thread to the note")
  private val atlas = stage.picture(AtlasView(context, songs), AtlasView.WIDTH, AtlasView.HEIGHT, 1200f, "Constellations found")

  private var lanternsAt = 0L
  private var lightingAt = 0L
  private var burning = 0
  private var turnAt = 0L
  /** The song whose constellation is on its way, and how many stars there are to it. */
  private var going: String? = null
  private var stars = 0
  private var goneAt = 0L

  /** Puts what stays where it is at the keys, once the stage is there. */
  fun lay() {
    stage.stand(turn, stage.at(0f, StarField.SCORE_UP, StarField.SCORE_BACK))
    stage.stand(atlas, stage.at(0f, ATLAS_UP, ATLAS_BACK))
    val floats = WaterLevel.at(LANTERNS_BACK) + (LanternsView.FLOAT_Y / 1000f - LanternsView.HEIGHT / 2f) * LANTERNS_SIZE
    stage.stand(lanterns, stage.at(LANTERNS_ASIDE, floats, LANTERNS_BACK), LANTERNS_SIZE)
    stand(0f)
  }

  /** The constellations that have been found before, for the card of the game. */
  fun show(found: Map<String, Int>) {
    clear()
    atlas.view.tell(found)
    atlas.show(true)
  }

  fun begin(found: Map<String, Int>, now: Long) {
    show(found)
    burning = 0
    lightingAt = now
    lanternsAt = now
    lanterns.view.out()
    lanterns.show(true)
    turn.view.tell(EchoTurnView.Turn.NONE, 0, 0, 0f)
    turn.show(true)
  }

  fun clear() {
    going = null
    stage.clear()
  }

  fun melody(notes: List<EchoNote>, now: Long) {
    going = null
    stars = notes.size
    melody.view.melody(notes, now)
    stand(0f)
    melody.show(true)
  }

  /** What has been heard is about to be heard again. */
  fun dim(now: Long) = melody.view.dim(now)

  /** The note [index] sounds, and its star comes up. With a [key], light in the colour [hue] goes down from it to that. */
  fun sound(index: Int, key: Int?, note: EchoNote, hue: Int, now: Long) {
    melody.view.sound(index, key != null, now)
    if (key != null) stage.ray(place(index), stage.placement.top(key), hue, now, note.length.toFloat().coerceIn(420f, 800f), lands = true)
  }

  fun turn(now: Long) {
    melody.view.turn(now)
    turnAt = now
  }

  /** The right [key] for the star [index]: light goes up to it, and it burns. */
  fun right(index: Int, key: Int, hue: Int, now: Long) {
    melody.view.right(index, now)
    stage.ray(stage.placement.top(key), place(index), hue, now)
    turnAt = now
  }

  fun wrong(index: Int, now: Long) {
    melody.view.wrong(index, now)
    turnAt = now
  }

  fun found(title: String, now: Long) = melody.view.found(title, now)

  /** The constellation of the song [id] sets out for its place in the sky. */
  fun fly(id: String, now: Long) {
    going = id
    goneAt = now
  }

  /** Where the star [index] stands, on the stage. */
  private fun place(index: Int): Vector3 {
    val middle = stage.at(0f, MELODY_UP, MELODY_BACK)
    val at = melody.view.at(index)
    return middle + stage.facing(middle) * Vector3(at.x, at.y, 0f) * stage.size
  }

  /** Puts the melody so far on its way from the keys to its place in the sky. */
  private fun stand(way: Float, id: String? = null) {
    val from = stage.at(0f, MELODY_UP, MELODY_BACK)
    if (id == null || way == 0f) return stage.stand(melody, from)
    val place = atlas.view.place(id)
    // The middle of its stars is not the middle of its picture.
    val off = Spot((EchoShape.W / 2f - (EchoShape.LEFT + EchoShape.RIGHT) / 2f) / 1000f * AtlasView.SMALL,
      (AtlasView.MIDDLE_Y - EchoShape.H / 2f) / 1000f * AtlasView.SMALL)
    val sky = stage.at(0f, ATLAS_UP, ATLAS_BACK)
    val to = sky + stage.facing(sky) * Vector3(place.x + off.x, place.y + off.y, .004f) * stage.size
    // Up first, and then away.
    val up = 1f - (1f - way) * (1f - way)
    val away = way * way * (3f - 2f * way)
    val at = Vector3(from.x + (to.x - from.x) * away, from.y + (to.y - from.y) * up, from.z + (to.z - from.z) * away)
    stage.stand(melody, at, 1f + (AtlasView.SMALL - 1f) * away)
  }

  /**
   * The next picture. [done] of [notes] have been heard, or played, by whoever's [whose] turn it is. [key]: the one to be played for the
   * star [help], while that is being shown. Returns the song whose constellation has just arrived.
   */
  fun frame(lit: Int, whose: EchoTurnView.Turn, done: Int, notes: Int, help: Int?, key: Int?, now: Long): String? {
    val animate = GameStage.animate
    // At the beginning they are lit one after another.
    val burn = minOf(lit, if (animate) ((now - lightingAt) / LIGHTING_MS).toInt() else lit)
    if (burn != burning || lanterns.view.changing || now - lanternsAt >= FLICKER_MS) {
      lanterns.view.tell(burn, now, ((now - lanternsAt) / 1000f).coerceAtMost(.1f), animate)
      burning = burn
      lanternsAt = now
    }
    val fresh = if (animate) 1f - ((now - turnAt) / FRESH_MS).coerceIn(0f, 1f) else 0f
    turn.view.tell(whose, done, notes, fresh)
    var arrived: String? = null
    val id = going
    if (id != null) {
      val way = if (animate) ((now - goneAt) / FLIGHT_MS).coerceIn(0f, 1f) else 1f
      stand(way, id)
      melody.view.tell(now, -1, way.coerceAtLeast(.001f), animate)
      if (way >= 1f) {
        melody.show(false)
        atlas.view.arrived(id, stars, now)
        going = null
        arrived = id
      }
    } else melody.view.tell(now, help ?: -1, 0f, animate)
    atlas.view.tell(now, animate)
    if (help != null && key != null) {
      thread.view.thread(stage.aim(thread, stage.placement.top(key), place(help)), if (animate) now % THREAD_MS / THREAD_MS.toFloat() else 0f, Look.MINT)
      thread.show(true)
    } else thread.show(false)
    stage.frame(now, animate)
    return arrived
  }

  companion object {
    /** Where the card of the console stands too: from there up it is over the keys in the glasses' picture, and not in the hands' way. */
    const val MELODY_UP = .190f
    const val MELODY_BACK = .300f
    /** Over the mountains, just this side of the sky. */
    const val ATLAS_UP = .390f
    const val ATLAS_BACK = .850f
    private const val LANTERNS_APART = 84f
    private const val LANTERNS_SIZE = .46f
    private const val LANTERNS_ASIDE = -.225f
    private const val LANTERNS_BACK = .170f
    private const val LIGHTING_MS = 260L
    private const val FLICKER_MS = 60L
    private const val FRESH_MS = 260f
    private const val THREAD_MS = 520L
    const val FLIGHT_MS = 1500f
  }
}
