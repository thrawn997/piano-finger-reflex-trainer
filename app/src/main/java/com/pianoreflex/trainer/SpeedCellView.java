package com.pianoreflex.trainer;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;

/**
 * Finger speed cell in Progress: augments container tinting with a high-contrast tier border,
 * a compound tier shape icon on {@code cellValue}, and a combined TalkBack description
 * ("Finger 1, Thumb, 0.9 s, Instant").
 */
public class SpeedCellView extends LinearLayout {
  private static final int TIER_NONE = 0, TIER_FAST = 1, TIER_OK = 2, TIER_SLOW = 3;

  private final int fastBg, okBg, slowBg;
  private final int fastColor, okColor, slowColor;
  private int currentTier = TIER_NONE;

  public SpeedCellView(Context context) {
    this(context, null);
  }

  public SpeedCellView(Context context, @Nullable AttributeSet attrs) {
    this(context, attrs, 0);
  }

  public SpeedCellView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
    super(context, attrs, defStyleAttr);
    fastBg = ContextCompat.getColor(context, R.color.tier_fast_container);
    okBg = ContextCompat.getColor(context, R.color.tier_ok_container);
    slowBg = ContextCompat.getColor(context, R.color.tier_slow_container);
    fastColor = ContextCompat.getColor(context, R.color.tier_fast);
    okColor = ContextCompat.getColor(context, R.color.tier_ok);
    slowColor = ContextCompat.getColor(context, R.color.tier_slow);
    ViewCompat.setScreenReaderFocusable(this, true);
  }

  @Override public void setBackground(Drawable background) {
    currentTier = TIER_NONE;
    if (background instanceof GradientDrawable) {
      GradientDrawable gd = (GradientDrawable) background;
      ColorStateList fill = gd.getColor();
      int argb = fill != null ? fill.getDefaultColor() : 0;
      if (argb == fastBg) currentTier = TIER_FAST;
      else if (argb == okBg) currentTier = TIER_OK;
      else if (argb == slowBg) currentTier = TIER_SLOW;
      if (currentTier != TIER_NONE) {
        int strokeColor = currentTier == TIER_FAST ? fastColor : currentTier == TIER_OK ? okColor : slowColor;
        gd.mutate();
        gd.setStroke(Math.round(Ui.dp(getContext(), 1.5f)), strokeColor);
      }
    }
    super.setBackground(background);
    updateTierIcon();
  }

  private void updateTierIcon() {
    TextView tvValue = findViewById(R.id.cellValue);
    if (tvValue == null) return;
    if (currentTier == TIER_NONE) {
      tvValue.setCompoundDrawablesRelative(null, null, null, null);
      return;
    }
    int iconRes = currentTier == TIER_FAST ? R.drawable.ic_tier_fast : currentTier == TIER_OK ? R.drawable.ic_tier_ok : R.drawable.ic_tier_slow;
    int tint = currentTier == TIER_FAST ? fastColor : currentTier == TIER_OK ? okColor : slowColor;
    Drawable raw = ContextCompat.getDrawable(getContext(), iconRes);
    if (raw != null) {
      Drawable icon = DrawableCompat.wrap(raw.mutate());
      DrawableCompat.setTint(icon, tint);
      int size = Math.max(Math.round(Ui.dp(getContext(), 11)), Math.round(tvValue.getTextSize()));
      icon.setBounds(0, 0, size, size);
      tvValue.setCompoundDrawablesRelative(icon, null, null, null);
      tvValue.setCompoundDrawablePadding(Math.round(Ui.dp(getContext(), 2)));
    }
  }

  @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
    super.onInitializeAccessibilityNodeInfo(info);
    TextView tvName = findViewById(R.id.cellName);
    TextView tvValue = findViewById(R.id.cellValue);
    if (tvName == null || tvValue == null) return;
    int fingerNum = 0;
    try {
      fingerNum = Integer.parseInt(tvName.getText().toString().trim());
    } catch (NumberFormatException ignored) {}
    String[] fingerNames = getResources().getStringArray(R.array.finger_names);
    String fingerWord = (fingerNum >= 1 && fingerNum <= fingerNames.length) ? fingerNames[fingerNum - 1] : tvName.getText().toString();
    String valueStr = tvValue.getText() == null ? "" : tvValue.getText().toString().trim();
    String dash = getResources().getString(R.string.dash);
    if (valueStr.isEmpty() || dash.equals(valueStr) || currentTier == TIER_NONE) {
      info.setContentDescription(getResources().getString(R.string.speed_cell_empty, fingerNum, fingerWord));
    } else {
      int tierRes = currentTier == TIER_FAST ? R.string.tier_fast : currentTier == TIER_OK ? R.string.tier_ok : R.string.tier_slow;
      info.setContentDescription(getResources().getString(R.string.speed_cell_description, fingerNum, fingerWord, valueStr, getResources().getString(tierRes)));
    }
  }
}
