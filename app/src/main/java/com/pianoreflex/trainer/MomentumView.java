package com.pianoreflex.trainer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import androidx.core.graphics.ColorUtils;

/** Segmented meter that fills as quick, correct presses build momentum. */
public class MomentumView extends View {
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF rf = new RectF();
  private final int empty, emptyStroke, filled, onFilled, full, onFull;
  private int level = 0;
  private float shown = 0f;
  private ValueAnimator anim;

  public MomentumView(Context c) { this(c, null); }

  public MomentumView(Context c, AttributeSet a) {
    super(c, a);
    int card = Ui.attr(c, com.google.android.material.R.attr.colorSurfaceBright);
    int onSurface = Ui.attr(c, com.google.android.material.R.attr.colorOnSurface);
    empty = ColorUtils.blendARGB(card, onSurface, 0.09f);
    emptyStroke = Ui.withAlpha(onSurface, 0x48);
    filled = Ui.attr(c, androidx.appcompat.R.attr.colorPrimary);
    onFilled = Ui.attr(c, com.google.android.material.R.attr.colorOnPrimary);
    full = Ui.attr(c, com.google.android.material.R.attr.colorTertiary);
    onFull = Ui.attr(c, com.google.android.material.R.attr.colorOnTertiary);
    stroke.setStyle(Paint.Style.STROKE);
    stroke.setStrokeWidth(Ui.dp(c, 1));
    setContentDescription(c.getString(R.string.momentum_description, 0, Progress.MOMENTUM_MAX));
  }

  public void setLevel(int value) {
    int clamped = Math.max(0, Math.min(Progress.MOMENTUM_MAX, value));
    setContentDescription(getContext().getString(R.string.momentum_description, clamped, Progress.MOMENTUM_MAX));
    if (clamped == level && Math.abs(shown - clamped) < 0.01f) return;
    level = clamped;
    if (anim != null) { anim.cancel(); anim = null; }
    if (ValueAnimator.areAnimatorsEnabled() && getWidth() > 0) {
      anim = ValueAnimator.ofFloat(shown, clamped);
      anim.setDuration(190L);
      anim.setInterpolator(new DecelerateInterpolator(1.5f));
      anim.addUpdateListener(v -> { shown = (float) v.getAnimatedValue(); invalidate(); });
      anim.start();
    } else {
      shown = clamped;
      invalidate();
    }
  }

  @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
    int minH = Math.max(getSuggestedMinimumHeight(), Math.round(Ui.dp(getContext(), 24)));
    setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthMeasureSpec),
        resolveSize(minH, heightMeasureSpec));
  }

  @Override protected void onDetachedFromWindow() {
    if (anim != null) { anim.cancel(); anim = null; }
    shown = level;
    super.onDetachedFromWindow();
  }

  @Override protected void onDraw(Canvas c) {
    int n = Progress.MOMENTUM_MAX;
    Context ctx = getContext();
    if (getWidth() < n * 2 || getHeight() < 2) return;
    // Ascending beat levels. Small accents follow the short fill animation.
    float slot = getWidth() / (float) n;
    float gap = Math.min(slot * .35f, Ui.dp(ctx, 4f));
    float width = slot - gap;
    float maxH = Math.min(getHeight() * .82f, Ui.dp(ctx, 23));
    float base = (getHeight() + maxH) * .5f;
    float halo = gap * .48f;
    float radius = Math.min(width * .5f, maxH * .2f);
    for (int i = 0; i < n; i++) {
      float fillAmt = Math.max(0f, Math.min(1f, shown - i));
      float position = i / (float) (n - 1);
      float x = (i + .5f) * slot;
      float top = base - maxH * (.38f + .62f * position);
      int lit = level >= n ? full : ColorUtils.blendARGB(filled, full, .65f * position);
      rf.set(x - width * .5f, top, x + width * .5f, base);
      if (fillAmt > 0.01f && level >= n) {
        p.setColor(Ui.withAlpha(lit, (int) (65 * fillAmt)));
        c.drawRoundRect(rf.left - halo, top - halo, rf.right + halo, base + halo,
            radius + halo, radius + halo, p);
      }
      p.setColor(ColorUtils.blendARGB(empty, lit, fillAmt));
      c.drawRoundRect(rf, radius, radius, p);
      if (fillAmt <= .05f) {
        stroke.setColor(emptyStroke);
        c.drawRoundRect(rf, radius, radius, stroke);
      } else {
        float dot = Math.min(width * .22f, maxH * .065f);
        p.setColor(Ui.withAlpha(level >= n ? onFull : onFilled, (int) (140 * fillAmt)));
        c.drawCircle(x, top + radius, dot, p);
      }
    }
  }
}
