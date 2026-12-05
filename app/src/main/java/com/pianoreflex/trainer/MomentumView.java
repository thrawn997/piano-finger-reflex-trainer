package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import androidx.core.graphics.ColorUtils;

/** Segmented meter that fills as quick, correct presses build momentum. */
public class MomentumView extends View {
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF rf = new RectF();
  private final int empty, filled, full;
  private int level = 0;

  public MomentumView(Context c) { this(c, null); }

  public MomentumView(Context c, AttributeSet a) {
    super(c, a);
    int card = Ui.attr(c, com.google.android.material.R.attr.colorSurfaceBright);
    empty = ColorUtils.blendARGB(card, Ui.attr(c, com.google.android.material.R.attr.colorOnSurface), 0.12f);
    filled = Ui.attr(c, androidx.appcompat.R.attr.colorPrimary);
    full = Ui.attr(c, com.google.android.material.R.attr.colorTertiary);
  }

  public void setLevel(int value) { level = value; invalidate(); }

  @Override protected void onDraw(Canvas c) {
    int n = Progress.MOMENTUM_MAX;
    float gap = Ui.dp(getContext(), 3), barH = Math.min(getHeight(), Ui.dp(getContext(), 12));
    float w = (getWidth() - gap * (n - 1)) / n, top = (getHeight() - barH) / 2f;
    for (int i = 0; i < n; i++) {
      p.setColor(i < level ? (level >= n ? full : filled) : empty);
      rf.set(i * (w + gap), top, i * (w + gap) + w, top + barH);
      c.drawRoundRect(rf, barH / 2f, barH / 2f, p);
    }
  }
}
