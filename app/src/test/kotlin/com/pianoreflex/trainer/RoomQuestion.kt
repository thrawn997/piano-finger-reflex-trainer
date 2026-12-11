package com.pianoreflex.trainer

import android.content.Context
import org.robolectric.RuntimeEnvironment

/**
 * The question about knowing the room again was asked on an earlier day, and the answer was no. For tests
 * of everything else at the player's own piano, where the question would otherwise be up in the middle of
 * what the test is about. What the question does is KeyboardMemoryTest's to say.
 */
internal fun roomQuestionAnswered() {
  val app = RuntimeEnvironment.getApplication()
  app.getSharedPreferences("keys", Context.MODE_PRIVATE).edit().putBoolean("asked", true).commit()
  app.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE).edit()
    .putBoolean("headAsked", true)
    .putBoolean("autoEnterStudio", false)
    .commit()
}
