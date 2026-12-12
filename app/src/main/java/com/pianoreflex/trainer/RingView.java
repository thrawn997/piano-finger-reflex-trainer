package com.pianoreflex.trainer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import androidx.core.graphics.ColorUtils;

/** A progress ring with a short label in the middle, used for key mastery. */
public class RingView extends View {
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF arc = new RectF();
  private final int track, accent, ink, tipGlow, mint;
  private LinearGradient sweepInk;
  private float progress = 0f, shown = 0f;
  private String label = "";
  private ValueAnimator anim;

  public RingView(Context c) { this(c, null); }

  public RingView(Context c, AttributeSet a) {
    super(c, a);
    int card = Ui.attr(c, com.google.android.material.R.attr.colorSurfaceBright);
    ink = Ui.attr(c, com.google.android.material.R.attr.colorOnSurface);
    track = ColorUtils.blendARGB(card, ink, 0.22f);
    accent = Ui.attr(c, androidx.appcompat.R.attr.colorPrimary);
    mint = ColorUtils.calculateLuminance(card) < .45 ? 0xFF61E4CE : 0xFF00746A;
    tipGlow = card;
    p.setStrokeCap(Paint.Cap.ROUND);
    p.setTextAlign(Paint.Align.CENTER);
    p.setTypeface(Typeface.DEFAULT_BOLD);
  }

  public void set(String text, float fraction) {
    label = text;
    float target = Math.max(0f, Math.min(1f, fraction));
    boolean changed = Math.abs(target - progress) > 0.002f;
    progress = target;
    if (changed && ValueAnimator.areAnimatorsEnabled() && getWidth() > 0) {
      if (anim != null) anim.cancel();
      anim = ValueAnimator.ofFloat(shown, target);
      anim.setDuration(280L);
      anim.setInterpolator(new DecelerateInterpolator(1.6f));
      anim.addUpdateListener(v -> { shown = (float) v.getAnimatedValue(); invalidate(); });
      anim.start();
    } else {
      if (anim != null) { anim.cancel(); anim = null; }
      shown = target;
      invalidate();
    }
  }

  @Override protected void onDetachedFromWindow() {
    if (anim != null) { anim.cancel(); anim = null; }
    super.onDetachedFromWindow();
  }

  @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    super.onSizeChanged(w, h, oldW, oldH);
    sweepInk = new LinearGradient(0, h * .85f, Math.max(1, w), h * .15f, accent, mint, Shader.TileMode.CLAMP);
  }

  @Override protected void onDraw(Canvas c) {
    float stroke = Ui.dp(getContext(), 5);
    float size = Math.min(getWidth(), getHeight());
    float cx = getWidth() / 2f, cy = getHeight() / 2f, r = size / 2f - stroke * 0.85f;
    arc.set(cx - r, cy - r, cx + r, cy + r);
    p.setStyle(Paint.Style.FILL);
    p.setColor(Ui.withAlpha(accent, 18));
    c.drawCircle(cx, cy, r, p);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(stroke);
    p.setColor(track);
    c.drawOval(arc, p);
    if (shown > 0.002f) {
      float sweep = Math.max(4f, 360f * shown);
      // Soft ambient halo beneath the active sweep.
      p.setStrokeWidth(stroke * 1.65f);
      p.setColor(Ui.withAlpha(accent, 52));
      c.drawArc(arc, -90f, sweep, false, p);
      // Crisp primary sweep.
      p.setStrokeWidth(stroke);
      p.setColor(accent);
      p.setShader(sweepInk);
      c.drawArc(arc, -90f, sweep, false, p);
      p.setShader(null);
      // A contrasting bead marks the end of the sweep.
      double rad = Math.toRadians(-90.0 + sweep);
      float tx = cx + (float) (Math.cos(rad) * r);
      float ty = cy + (float) (Math.sin(rad) * r);
      p.setStyle(Paint.Style.FILL);
      p.setColor(tipGlow);
      c.drawCircle(tx, ty, stroke * 0.34f, p);
    }
    p.setStyle(Paint.Style.FILL);
    p.setColor(ink);
    float base = size * (label.length() > 1 ? 0.28f : 0.36f);
    p.setTextSize(base);
    float wide = p.measureText(label);
    float maxW = r * 1.40f;
    if (wide > maxW && wide > 0f) p.setTextSize(base * maxW / wide);
    Paint.FontMetrics fm = p.getFontMetrics();
    c.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, p);
  }
}
