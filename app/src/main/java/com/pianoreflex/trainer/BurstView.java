package com.pianoreflex.trainer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;
import androidx.core.graphics.ColorUtils;
import java.util.Random;

/** A short spray of shooting stars around the note for a level up, personal best or daily goal. */
public class BurstView extends View {
  private static final int COUNT = 28;
  private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint trail = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path star = new Path();
  private final Random rng = new Random();
  private final float[] dx = new float[COUNT], dy = new float[COUNT], reach = new float[COUNT];
  private final float[] size = new float[COUNT], delay = new float[COUNT];
  private final int[] color = new int[COUNT];
  private final int[] palette;
  private final float start, gravity;
  private ValueAnimator anim;
  private float t = 1f, ox, oy;

  public BurstView(Context c) { this(c, null); }

  public BurstView(Context c, AttributeSet a) {
    super(c, a);
    int surface = Ui.attr(c, com.google.android.material.R.attr.colorSurfaceBright);
    palette = ColorUtils.calculateLuminance(surface) < 0.45
        ? new int[]{0xFF7CF0E4, 0xFFBADFFF, 0xFFFFA4D0, 0xFFFFDD86}
        : new int[]{0xFF077C87, 0xFF4356AD, 0xFFB74883, 0xFFE79823};
    start = Ui.dp(c, 40);
    gravity = Ui.dp(c, 48);
    trail.setStyle(Paint.Style.STROKE);
    trail.setStrokeCap(Paint.Cap.ROUND);
    star.moveTo(0f, -1f);
    star.quadTo(0f, 0f, 0.8f, 0f);
    star.quadTo(0f, 0f, 0f, 1f);
    star.quadTo(0f, 0f, -0.8f, 0f);
    star.quadTo(0f, 0f, 0f, -1f);
    star.close();
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  /** Fires from a point given in this view's coordinates. Does nothing when system animations are off. */
  public void burst(float x, float y) {
    if (!ValueAnimator.areAnimatorsEnabled()) return;
    ox = x; oy = y;
    for (int i = 0; i < COUNT; i++) {
      double angle = 2 * Math.PI * (i + rng.nextFloat() * 0.8) / COUNT;
      dx[i] = (float) Math.cos(angle);
      dy[i] = (float) Math.sin(angle);
      reach[i] = Ui.dp(getContext(), 48 + rng.nextInt(80));
      size[i] = Ui.dp(getContext(), 5f + rng.nextFloat() * 4f);
      delay[i] = rng.nextFloat() * 0.14f;
      color[i] = palette[rng.nextInt(palette.length)];
    }
    if (anim != null) anim.cancel();
    anim = ValueAnimator.ofFloat(0f, 1f);
    anim.setDuration(820L);
    anim.setInterpolator(new LinearInterpolator());
    anim.addUpdateListener(v -> { t = (float) v.getAnimatedValue(); invalidate(); });
    anim.start();
  }

  @Override protected void onDetachedFromWindow() {
    if (anim != null) anim.cancel();
    t = 1f;
    super.onDetachedFromWindow();
  }

  @Override protected void onDraw(Canvas c) {
    if (t >= 1f) return;
    for (int i = 0; i < COUNT; i++) {
      float age = (t - delay[i]) / (1f - delay[i]);
      if (age <= 0) continue;
      float life = 1f - age;
      float distance = start + reach[i] * (1f - life * life);
      float x = ox + dx[i] * distance;
      float y = oy + dy[i] * distance + gravity * age * age;
      float brightness = Math.min(1f, age * 8f) * (1f - age * age);
      float radius = size[i] * (1f - 0.55f * age);
      int alpha = (int) (255 * brightness);
      ink.setColor(Ui.withAlpha(color[i], alpha));
      if (i % 2 != 0) {
        c.drawCircle(x, y, radius * 0.34f, ink);
        continue;
      }
      // Trace a short segment of the same decelerating trajectory behind the spark.
      float past = Math.max(0f, age - 0.12f);
      float tail = start + reach[i] * past * (2f - past);
      trail.setStrokeWidth(radius * 0.2f);
      trail.setColor(Ui.withAlpha(color[i], alpha / 2));
      c.drawLine(ox + dx[i] * tail, oy + dy[i] * tail + gravity * past * past, x, y, trail);
      c.save();
      c.translate(x, y);
      c.scale(radius, radius);
      c.drawPath(star, ink);
      ink.setColor(Ui.withAlpha(0xFFFFFFFF, alpha));
      c.drawCircle(0f, 0f, 0.14f, ink);
      c.restore();
    }
  }
}
