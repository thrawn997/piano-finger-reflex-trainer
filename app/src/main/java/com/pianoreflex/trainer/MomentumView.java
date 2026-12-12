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
  private final int empty, emptyStroke, filled, full, onFull;
  private int level = 0;
  private float shown = 0f;
  private ValueAnimator anim;

  public MomentumView(Context c) { this(c, null); }

  public MomentumView(Context c, AttributeSet a) {
    super(c, a);
    int card = Ui.attr(c, com.google.android.material.R.attr.colorSurfaceBright);
    int onSurface = Ui.attr(c, com.google.android.material.R.attr.colorOnSurface);
    empty = ColorUtils.blendARGB(card, onSurface, 0.14f);
    emptyStroke = Ui.withAlpha(onSurface, 0x48);
    filled = Ui.attr(c, androidx.appcompat.R.attr.colorPrimary);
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
    super.onDetachedFromWindow();
  }

  @Override protected void onDraw(Canvas c) {
    int n = Progress.MOMENTUM_MAX;
    Context ctx = getContext();
    float gap = Ui.dp(ctx, 3.5f), barH = Math.min(getHeight(), Ui.dp(ctx, 12));
    float w = (getWidth() - gap * (n - 1)) / n, top = (getHeight() - barH) / 2f;
    float halo = Ui.dp(ctx, 2.2f);
    int lit = level >= n ? full : filled;
    for (int i = 0; i < n; i++) {
      float fillAmt = Math.max(0f, Math.min(1f, shown - i));
      float left = i * (w + gap), right = left + w;
      rf.set(left, top, right, top + barH);
      if (fillAmt > 0.01f && level >= n) {
        p.setColor(Ui.withAlpha(lit, (int) (72 * fillAmt)));
        c.drawRoundRect(left - halo, top - halo, right + halo, top + barH + halo,
            (barH + halo * 2f) / 2f, (barH + halo * 2f) / 2f, p);
      }
      p.setColor(ColorUtils.blendARGB(empty, lit, fillAmt));
      c.drawRoundRect(rf, barH / 2f, barH / 2f, p);
      if (fillAmt <= 0.05f) {
        stroke.setColor(emptyStroke);
        c.drawRoundRect(rf, barH / 2f, barH / 2f, stroke);
      } else if (fillAmt > 0.25f) {
        p.setColor(Ui.withAlpha(0xFFFFFFFF, (int) (68 * fillAmt)));
        float inset = Ui.dp(ctx, 1.5f);
        c.drawRoundRect(left + inset, top + Ui.dp(ctx, 1.2f), right - inset, top + barH * 0.42f,
            barH * 0.2f, barH * 0.2f, p);
        if (level >= n) {
          p.setColor(Ui.withAlpha(onFull, (int) (210 * fillAmt)));
          c.drawCircle((left + right) / 2f, top + barH / 2f, Math.min(barH * 0.16f, Ui.dp(ctx, 1.8f)), p);
        }
      }
    }
  }
}
