package com.pianoreflex.trainer

/**
 * One requirement shown on the lesson card (and in Progress) so the player can see every target
 * needed to pass a step at a glance.
 *
 * @param text concise status label, e.g. "14/14 keys" or "L 50/80% even"
 * @param met whether this requirement is currently met
 * @param focus whether this is the primary requirement holding the step back right now
 */
internal data class StepCheck(val text: String, val met: Boolean, val focus: Boolean = false)
