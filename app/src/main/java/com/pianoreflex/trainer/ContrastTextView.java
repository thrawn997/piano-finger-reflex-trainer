package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Color;
import android.util.AttributeSet;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;

/**
 * {@link AppCompatTextView} that guards against washed-out low-alpha text colours so muted idle
 * prompts and status copy keep WCAG AA contrast in both light and dark themes.
 */
public class ContrastTextView extends AppCompatTextView {
  static final int MIN_VISIBLE_ALPHA = 0xE0;

  public ContrastTextView(Context context) {
    super(context);
  }

  public ContrastTextView(Context context, @Nullable AttributeSet attrs) {
    super(context, attrs);
  }

  public ContrastTextView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
    super(context, attrs, defStyleAttr);
  }

  @Override public void setTextColor(int color) {
    int alpha = Color.alpha(color);
    if (alpha > 0 && alpha < MIN_VISIBLE_ALPHA) {
      color = (color & 0x00FFFFFF) | (MIN_VISIBLE_ALPHA << 24);
    }
    super.setTextColor(color);
  }
}
