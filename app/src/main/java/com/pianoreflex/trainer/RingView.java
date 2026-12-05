package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import androidx.core.graphics.ColorUtils;

/** A progress ring with a short label in the middle, used for key mastery. */
public class RingView extends View {
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF arc = new RectF();
  private final int track, accent, ink;
  private float progress = 0f;
  private String label = "";

  public RingView(Context c) { this(c, null); }

  public RingView(Context c, AttributeSet a) {
    super(c, a);
    int card = Ui.attr(c, com.google.android.material.R.attr.colorSurfaceBright);
    ink = Ui.attr(c, com.google.android.material.R.attr.colorOnSurface);
    track = ColorUtils.blendARGB(card, ink, 0.12f);
    accent = Ui.attr(c, androidx.appcompat.R.attr.colorPrimary);
    p.setStrokeCap(Paint.Cap.ROUND);
    p.setTextAlign(Paint.Align.CENTER);
    p.setTypeface(Typeface.DEFAULT_BOLD);
  }

  public void set(String text, float fraction) {
    label = text;
    progress = Math.max(0f, Math.min(1f, fraction));
    invalidate();
  }

  @Override protected void onDraw(Canvas c) {
    float stroke = Ui.dp(getContext(), 5);
    float size = Math.min(getWidth(), getHeight());
    float cx = getWidth() / 2f, cy = getHeight() / 2f, r = size / 2f - stroke / 2f;
    arc.set(cx - r, cy - r, cx + r, cy + r);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(stroke);
    p.setColor(track);
    c.drawOval(arc, p);
    if (progress > 0f) {
      p.setColor(accent);
      c.drawArc(arc, -90f, Math.max(4f, 360f * progress), false, p);
    }
    p.setStyle(Paint.Style.FILL);
    p.setColor(ink);
    p.setTextSize(size * 0.36f);
    Paint.FontMetrics fm = p.getFontMetrics();
    c.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, p);
  }
}
