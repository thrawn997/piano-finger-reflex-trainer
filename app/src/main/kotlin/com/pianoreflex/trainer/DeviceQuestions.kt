package com.pianoreflex.trainer

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONObject

/** One yes/no device check bundled from a merged `needs-glasses` pull request's `Ask:` line. */
internal data class DeviceQuestion(val pr: Int, val text: String, val important: Boolean = false)

/** The three answers offered to the player after a round. */
internal enum class QuestionAnswer(val logWord: String) {
  FINE("Fine"),
  NOT_RIGHT("Not right"),
  LATER("Later"),
}

/** Parsed contents of `assets/device-questions.json`, already ordered and capped. */
internal data class DeviceQuestionBundle(val release: String, val questions: List<DeviceQuestion>)

/**
 * Tracks the device questions bundled into a release: important ones first, at most [MAX_QUESTIONS]
 * per release. Answering [QuestionAnswer.FINE] or [QuestionAnswer.NOT_RIGHT] records the answer in
 * preferences so it is never asked again; [QuestionAnswer.LATER] defers it for a later round.
 */
internal class DeviceQuestions(
  private val prefs: SharedPreferences,
  bundle: DeviceQuestionBundle,
) {
  val release: String = bundle.release
  val all: List<DeviceQuestion> = normalize(bundle.questions)
  private val queue = ArrayDeque<DeviceQuestion>()

  init {
    val answered = answeredKeys()
    for (q in all) {
      if (key(q) !in answered) queue.addLast(q)
    }
  }

  val remainingCount: Int get() = queue.size

  /** The next question to offer after a round ends, or null when none remain. */
  fun next(): DeviceQuestion? = queue.firstOrNull()

  /**
   * Records [answer] for [question], writes one diagnostic log line naming the pull request number,
   * answer and question, and updates the remaining queue.
   */
  fun record(question: DeviceQuestion, answer: QuestionAnswer): String {
    queue.removeAll { it.pr == question.pr }
    if (answer == QuestionAnswer.LATER) {
      if (all.any { it.pr == question.pr } && key(question) !in answeredKeys()) {
        queue.addLast(question)
      }
    } else {
      val updated = HashSet(answeredKeys())
      updated.add(key(question))
      prefs.edit { putStringSet(PREF_ANSWERED, updated) }
    }
    val line = formatLogLine(question, answer)
    DiagLog.log("studio", line)
    return line
  }

  private fun key(question: DeviceQuestion): String =
    if (release.isEmpty()) question.pr.toString() else "$release:${question.pr}"

  private fun answeredKeys(): Set<String> = prefs.getStringSet(PREF_ANSWERED, emptySet()) ?: emptySet()

  companion object {
    const val ASSET_NAME = "device-questions.json"
    const val MAX_QUESTIONS = 5
    const val PREF_ENABLED = "deviceQuestions"
    const val PREF_ANSWERED = "deviceQuestionsAnswered"

    /** Deduplicates by PR number, puts important questions first (preserving order within each group), and caps at [MAX_QUESTIONS]. */
    fun normalize(raw: List<DeviceQuestion>): List<DeviceQuestion> {
      val seen = HashSet<Int>()
      val clean = mutableListOf<DeviceQuestion>()
      for (q in raw) {
        val text = q.text.replace(Regex("\\s+"), " ").trim()
        if (q.pr <= 0 || text.isEmpty() || !seen.add(q.pr)) continue
        clean += DeviceQuestion(q.pr, text, q.important)
      }
      val important = clean.filter { it.important }
      val ordinary = clean.filterNot { it.important }
      return (important + ordinary).take(MAX_QUESTIONS)
    }

    fun formatLogLine(question: DeviceQuestion, answer: QuestionAnswer): String {
      val text = question.text.replace(Regex("\\s+"), " ").trim()
      return "device question PR #${question.pr} (${answer.logWord}): $text"
    }

    fun parse(jsonText: String): DeviceQuestionBundle {
      if (jsonText.isBlank()) return DeviceQuestionBundle("", emptyList())
      return try {
        val root = JSONObject(jsonText)
        val release = root.optString("release", "").trim()
        val array = root.optJSONArray("questions") ?: return DeviceQuestionBundle(release, emptyList())
        val raw = mutableListOf<DeviceQuestion>()
        for (i in 0 until array.length()) {
          val item = array.optJSONObject(i) ?: continue
          val pr = item.optInt("pr", -1)
          val text = item.optString("question", "")
          val important = item.optBoolean("important", false)
          raw += DeviceQuestion(pr, text, important)
        }
        DeviceQuestionBundle(release, normalize(raw))
      } catch (_: Exception) {
        DeviceQuestionBundle("", emptyList())
      }
    }

    fun fromAssets(context: Context, assetName: String = ASSET_NAME): DeviceQuestionBundle = try {
      context.assets.open(assetName).bufferedReader(Charsets.UTF_8).use { parse(it.readText()) }
    } catch (_: Exception) {
      DeviceQuestionBundle("", emptyList())
    }
  }
}
