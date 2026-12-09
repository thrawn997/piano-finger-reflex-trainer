package com.pianoreflex.trainer

import android.content.SharedPreferences

/** Persistent identities belong to arrangements. The same title can occur more than once. */
internal class SongHistory(private val settings: SharedPreferences) {
  init {
    if (!settings.getBoolean("arrangementIds", false)) migrate()
  }

  val recentIds: List<String>
    get() = settings.getString("recentIds", null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()

  fun remember(id: String) {
    val ids = (listOf(id) + recentIds.filter { it != id }).take(8)
    settings.edit().putString("recentIds", ids.joinToString(",")).apply()
  }

  /** Copy the original keys in a single preferences transaction, including all tempo suffixes. */
  private fun migrate() {
    val edit = settings.edit()
    for ((key, value) in settings.all) {
      val kind = key.substringBefore('/')
      if (kind != "best" && kind != "stars") continue
      val tail = key.substringAfter('/')
      val id = ORIGINAL_IDS[tail.substringBeforeLast('/')] ?: continue
      val destination = "$kind/$id/${tail.substringAfterLast('/')}"
      if (settings.contains(destination)) continue
      if (kind == "best" && value is String) edit.putString(destination, value)
      if (kind == "stars" && value is Int) edit.putInt(destination, value)
    }
    ORIGINAL_IDS[settings.getString("last", null)]?.let { if (!settings.contains("recentIds")) edit.putString("recentIds", it) }
    edit.putBoolean("arrangementIds", true).apply()
  }

  companion object {
    // Exact v2.13/v2.14 English preference keys. Renaming a display title leaves this migration intact.
    private val ORIGINAL_IDS = mapOf(
      "Hot Cross Buns" to "hot-cross-buns",
      "Mary Had a Little Lamb" to "mary-had-a-little-lamb",
      "Au clair de la lune" to "au-clair-de-la-lune",
      "Ode to Joy" to "ode-to-joy",
      "Hänschen klein (Lightly Row)" to "hanschen-klein-lightly-row",
      "Jingle Bells" to "jingle-bells",
      "Largo, New World Symphony" to "largo-new-world-symphony",
      "Ah, vous dirai-je, maman" to "ah-vous-dirai-je-maman",
      "Gymnopédie No. 1" to "gymnopedie-no-1",
      "Glasswater" to "glasswater",
      "Für Elise" to "fur-elise",
      "The Entertainer" to "the-entertainer",
      "In the Hall of the Mountain King" to "in-the-hall-of-the-mountain-king",
      "Night Ferry" to "night-ferry",
      "Wiegenlied (Lullaby)" to "wiegenlied-lullaby",
      "Frère Jacques" to "frere-jacques",
      "Lantern Waltz" to "lantern-waltz",
      "Greensleeves" to "greensleeves",
      "Canon in D" to "canon-in-d",
      "When the Saints Go Marching In" to "when-the-saints-go-marching-in",
      "Switchback" to "switchback",
      "Amazing Grace" to "amazing-grace",
    )
  }
}
