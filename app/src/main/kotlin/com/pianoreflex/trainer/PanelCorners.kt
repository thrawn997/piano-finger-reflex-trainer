package com.pianoreflex.trainer

import androidx.xr.scenecore.PanelEntity

/**
 * A panel's corners, rounded as the panel is drawn.
 *
 * Left to itself the device rounds every panel by 32dp, which is its size for an app's window a couple
 * of metres off: about 28 mm, or half the panel's height where that is less. On a card at the keys
 * that cuts across the corners drawn on it and the buttons that sit in them, and makes a pill of the
 * smaller ones. A device that will not be told is left with its own rounding.
 */
internal fun PanelEntity.rounded(metres: Float) {
  try {
    cornerRadius = metres
  } catch (e: RuntimeException) {
    DiagLog.log("studio", "a panel keeps the device's own corners: $e")
  }
}
