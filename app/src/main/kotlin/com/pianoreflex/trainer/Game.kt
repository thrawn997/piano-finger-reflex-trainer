package com.pianoreflex.trainer

/** What a game is called on its card, what there is to do in it, and the best there has been, or where it goes on: null before the first. */
internal data class GameOffer(val mark: GameMark, val name: String, val how: String, val best: String?)

/** The sign of a game. */
internal enum class GameMark { STAR, CONSTELLATION, NOTES }

/** A line of what there is to say of a game that is over. */
internal data class GameLine(val text: String, val of: Of = Of.PLAIN) {
  enum class Of { PLAIN, WATCH, BEST }
}

/** How a game went: [figure] is what it was all about, [unit] what that counts, if it has to be said. */
internal data class GameEnd(val heading: String, val figure: String, val unit: String?, val lines: List<GameLine>, val won: Boolean)

/** What the lake does as a game goes on: nothing, where there is none. */
internal interface GameWorld {
  /** A key was played, in the colour that says how. */
  fun mark(midi: Int, hue: Int) {}
  /** How well it is going, from 0 to 1. */
  fun heat(of: Float) {}
  /** The night over the water is another, or its own again. */
  fun night(of: Night?) {}
  /** Something came down on the water, so far to the right of its middle. */
  fun splash(x: Float, hue: Int) {}
  /** Something has been got through. */
  fun cleared() {}
  /** There has never been a better game. */
  fun best() {}
}

/**
 * One of the games at the keys: its rules, together with how they look and sound. [SpatialGames] opens it, and gives it the keys and
 * the time for its pictures. Nothing played in a game goes into the player's history, and no level or step of the path depends on it.
 */
internal interface Game {
  /** Its name in the log and in what is kept of it. */
  val id: String
  fun offer(): GameOffer
  /** Makes its pictures, the first time it is wanted. */
  fun make()
  /** The keys are where the stage is now. */
  fun lay()
  /** What there is to see of it behind its card. */
  fun rest()
  fun begin(now: Long)
  fun press(midi: Int, now: Long)
  /** The next picture. Returns whether it goes on. */
  fun frame(now: Long): Boolean
  /** The player wants to stop. Returns whether it comes to an end of its own, with something to say of it, or is simply left. */
  fun stop(now: Long) = false
  /** What the button at the left of the keys says while it is played, or null where there is none, and what that does. */
  val aside: String? get() = null
  fun aside(now: Long) {}
  /** It is over: what there is to say of it. What is to be kept of it is kept. */
  fun end(): GameEnd
  /** How it stands, for the log. */
  fun told(): String
  /** Nothing of it is to be seen. */
  fun clear()
}
