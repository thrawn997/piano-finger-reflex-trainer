package com.pianoreflex.trainer

import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import kotlin.math.min
import kotlin.math.pow

/**
 * A jam where it is seen: the keys that fit are lit where they lie, the chords come over the water on lanterns, one after the other from the
 * right, each to be at the keys when it is heard, and what is played is written over the water behind them.
 */
internal class JamSky(private val stage: GameStage) {
  private inner class Boat(val picture: Picture<JamLanternView>) {
    var chord: JamArrival? = null
    var bornAt = 0L
    /** Since when its chord is heard, and since when it is not any more, or 0. */
    var arrivedAt = 0L
    var leftAt = 0L
    /** Where it was when it was told to go. */
    var from = Vector3.Zero
    var lit = -1f
    var drawnAt = 0L
    fun carries(other: JamArrival) = leftAt == 0L && chord?.let { it.mood == other.mood && it.number == other.number } == true
  }

  private val context = stage.context
  private val line = stage.picture(JamLineView(context), JamLineView.WIDTH, JamLineView.HEIGHT, 1600f, "What is played")
  private val boats = List(BOATS) { Boat(stage.picture(JamLanternView(context), JamLanternView.WIDTH, JamLanternView.HEIGHT, 1500f, "Chord ${it + 1}")) }

  private var mood = JamMood.STILL_WATER
  /** How the picture of what is played is turned to the player. */
  private var facing = Quaternion.Identity

  init { stage.rays(RAYS) }

  /** Puts what stays where it is at the keys, once the stage is there. */
  fun lay() {
    val at = stage.at(0f, LINE_UP, LINE_BACK)
    stage.stand(line, at, LINE_SIZE)
    facing = stage.facing(at)
  }

  /** The keys of a [mood], for the card of the game. */
  fun rest(mood: JamMood) {
    clear()
    fit(mood)
  }

  private fun fit(mood: JamMood) {
    this.mood = mood
    stage.keys.fit(stage.placement.midiRange.filter(mood::fits), mood::name)
  }

  fun begin(mood: JamMood, now: Long) {
    rest(mood)
    line.view.begin(now)
    line.view.mood(mood, "", now)
    line.show(true)
  }

  fun clear() {
    for (boat in boats) boat.chord = null
    stage.clear()
  }

  /** Another mood is heard, or the first. */
  fun mood(mood: JamMood, name: String, now: Long) {
    if (mood != this.mood) fit(mood)
    line.view.mood(mood, name, now)
  }

  fun bar() = line.view.bar()

  fun chord(chord: JamChord, now: Long) = stage.keys.best(stage.placement.midiRange.filter { it.mod(12) in chord.tones }.toSet(), now)

  /** The player has played [midi], and light goes up from there to where it is written. */
  fun played(midi: Int, now: Long) {
    val hue = if (Staff.isWhite(midi)) Look.GOLD else Look.LILAC
    stage.keys.strike(midi, hue, now, PLAYED_MS)
    stage.ray(stage.placement.top(midi), place(line.view.note(midi, true, now)), hue, now)
  }

  /** The celesta plays [midi], and light goes down from where it is written to its key. */
  fun called(midi: Int, now: Long) {
    stage.ray(place(line.view.note(midi, false, now)), stage.placement.top(midi), Look.SKY, now)
    stage.keys.strike(midi, Look.SKY, now, CALLED_MS)
  }

  /** The key to play next of the tune, or -1; and whether it is all still to be played. */
  fun ask(midi: Int, turn: Boolean, now: Long) {
    stage.keys.ask(midi.takeIf { it >= 0 }, Look.MINT, now)
    line.view.turn(turn, now)
  }

  fun answered(index: Int, of: Int, now: Long) = line.view.answered(index, of, now)

  /** Where a place in the picture of what is played is on the stage. */
  private fun place(at: Spot) = stage.at(0f, LINE_UP, LINE_BACK) + facing * Vector3(at.x, at.y, 0f) * (LINE_SIZE * stage.size)

  /** The next picture. [coming]: the chord that is heard, and those that come after it. Returns whether one has just come to the keys. */
  fun frame(coming: List<JamArrival>, now: Long): Boolean {
    val animate = GameStage.animate
    var came = false
    for (boat in boats) if (boat.chord != null && boat.leftAt == 0L && coming.none(boat::carries)) boat.leftAt = now
    for (chord in coming) if (boats.none { it.carries(chord) }) {
      val boat = boats.firstOrNull { it.chord == null } ?: boats.filter { it.leftAt != 0L }.minByOrNull { it.leftAt } ?: continue
      boat.chord = chord
      boat.bornAt = now
      boat.arrivedAt = 0L
      boat.leftAt = 0L
    }
    for (boat in boats) {
      val last = boat.chord ?: continue
      // When it is heard is known the better the nearer it is.
      val chord = coming.firstOrNull(boat::carries) ?: last
      boat.chord = chord
      if (boat.arrivedAt == 0L && boat.leftAt == 0L && now >= chord.at) {
        boat.arrivedAt = now
        came = true
      }
      show(boat, chord, now, animate)
    }
    line.view.frame(now, animate)
    stage.frame(now, animate)
    return came
  }

  private fun show(boat: Boat, chord: JamArrival, now: Long, animate: Boolean) {
    val gone = if (boat.leftAt == 0L) 0f else (now - boat.leftAt) / LEAVES_MS
    if (gone >= 1f) {
      boat.chord = null
      boat.picture.show(false)
      return
    }
    if (boat.leftAt == 0L) boat.from = room(chord, now)
    val at = if (gone == 0f || boat.arrivedAt == 0L) boat.from else boat.from - Vector3(ASIDE * stage.size * (1f - (1f - gone).pow(2)), 0f, 0f)
    val since = if (boat.arrivedAt == 0L) 1f else ((now - boat.arrivedAt) / FLASH_MS).coerceIn(0f, 1f)
    val flash = if (animate && boat.arrivedAt != 0L && boat.leftAt == 0L) (1f - since).pow(2) else 0f
    val lit = (if (boat.arrivedAt != 0L) 1f else COMING) * (1f - gone).pow(.7f) * ((now - boat.bornAt) / LIT_MS).coerceIn(0f, 1f)
    if (lit != boat.lit || flash > 0f || now - boat.drawnAt >= FLICKER_MS) {
      boat.picture.view.tell(chord.chord.name, chord.number, lit, flash, boat.leftAt != 0L, now)
      boat.lit = lit
      boat.drawnAt = now
    }
    val large = SIZE * (1f + .16f * flash) * if (animate) (.4f + .6f * ((now - boat.bornAt) / LIT_MS).coerceIn(0f, 1f)) else 1f
    stage.stand(boat.picture, at + Vector3(0f, (JamLanternView.FLOAT_Y / 1000f - JamLanternView.HEIGHT / 2f) * large * stage.size, 0f), large)
    boat.picture.show(true)
  }

  /** Where a lantern is: on its way, or as far to the left of that as the one after it needs for its name to be read. */
  private fun room(chord: JamArrival, now: Long): Vector3 {
    val at = way(chord, now)
    val next = boats.mapNotNull { boat -> boat.chord?.takeIf { boat.leftAt == 0L && it.at > chord.at } }.minOfOrNull { way(it, now).x } ?: return at
    return Vector3(min(at.x, next - APART * stage.size), at.y, at.z)
  }

  /** Where on the water a lantern would be by itself, whose chord is heard so soon. */
  private fun way(chord: JamArrival, now: Long): Vector3 {
    val left = ((chord.at - now) / lead(chord.mood).toFloat()).coerceIn(0f, 1f)
    val back = NEAR + (FAR - NEAR) * left
    return stage.at(FROM * left, WaterLevel.at(back), back)
  }

  companion object {
    /** The staffs stand low over the water, to be seen together with the keys. */
    private const val LINE_UP = .140f
    private const val LINE_BACK = .500f
    private const val LINE_SIZE = .75f
    private const val BOATS = 6
    private const val RAYS = 4
    private const val NEAR = .190f
    private const val FAR = .360f
    /** How far to the right of the middle they set out, how far they stay apart, and how much further to the left they go once they are over. */
    private const val FROM = .270f
    private const val APART = .066f
    private const val ASIDE = .069f
    private const val SIZE = 1.05f
    /** How brightly one burns whose chord is still to come. */
    private const val COMING = .72f
    private const val LIT_MS = 500f
    private const val FLICKER_MS = 60L
    private const val FLASH_MS = 620f
    private const val LEAVES_MS = 700f
    private const val PLAYED_MS = 300L
    private const val CALLED_MS = 420L

    /** So long before it is heard a chord sets out: two bars, so that they come at the same distance in every mood. */
    fun lead(mood: JamMood) = 2 * mood.beats * 60_000L / mood.bpm
  }
}
