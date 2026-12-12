package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;

/**
 * Displays a speed figure with a shape cue ({@code ic_tier_fast}, {@code ic_tier_ok},
 * {@code ic_tier_slow}) and TalkBack state description whenever it is tinted with a speed tier,
 * so colour is never the sole indicator.
 */
public class TierTextView extends ContrastTextView {
  private static final int TIER_NONE = 0, TIER_FAST = 1, TIER_OK = 2, TIER_SLOW = 3;

  private final int fastColor, okColor, slowColor;
  private int lastTier = -1;

  public TierTextView(Context context) {
    this(context, null);
  }

  public TierTextView(Context context, @Nullable AttributeSet attrs) {
    this(context, attrs, android.R.attr.textViewStyle);
  }

  public TierTextView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
    super(context, attrs, defStyleAttr);
    fastColor = ContextCompat.getColor(context, R.color.tier_fast);
    okColor = ContextCompat.getColor(context, R.color.tier_ok);
    slowColor = ContextCompat.getColor(context, R.color.tier_slow);
  }

  @Override public void setTextColor(int color) {
    super.setTextColor(color);
    int tier = color == fastColor ? TIER_FAST : color == okColor ? TIER_OK : color == slowColor ? TIER_SLOW : TIER_NONE;
    if (tier == lastTier) return;
    lastTier = tier;
    if (tier == TIER_NONE) {
      setCompoundDrawablesRelative(null, null, null, null);
      ViewCompat.setStateDescription(this, null);
      return;
    }
    int iconRes = tier == TIER_FAST ? R.drawable.ic_tier_fast : tier == TIER_OK ? R.drawable.ic_tier_ok : R.drawable.ic_tier_slow;
    int labelRes = tier == TIER_FAST ? R.string.tier_fast : tier == TIER_OK ? R.string.tier_ok : R.string.tier_slow;
    Drawable raw = ContextCompat.getDrawable(getContext(), iconRes);
    if (raw != null) {
      Drawable icon = DrawableCompat.wrap(raw.mutate());
      DrawableCompat.setTint(icon, color);
      int size = Math.max(Math.round(Ui.dp(getContext(), 16)), Math.min(Math.round(Ui.dp(getContext(), 26)), Math.round(getTextSize() * 0.72f)));
      icon.setBounds(0, 0, size, size);
      setCompoundDrawablesRelative(icon, null, null, null);
      setCompoundDrawablePadding(Math.round(Ui.dp(getContext(), 6)));
    }
    ViewCompat.setStateDescription(this, getResources().getString(labelRes));
  }
}
