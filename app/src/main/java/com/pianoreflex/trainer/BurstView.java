package com.pianoreflex.trainer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import androidx.core.content.ContextCompat;
import java.util.Random;

/** A short burst of confetti for milestones: a level up, a personal best, the daily goal. */
public class BurstView extends View {
  private static final int COUNT = 28;
  private static final int SHAPE_STAR = 0;
  private static final int SHAPE_RIBBON = 1;
  private static final int SHAPE_DOT = 2;

  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path star = new Path();
  private final RectF ribbon = new RectF();
  private final Random rng = new Random();
  private final float[] angle = new float[COUNT], reach = new float[COUNT], size = new float[COUNT];
  private final float[] spin = new float[COUNT], phase = new float[COUNT];
  private final int[] color = new int[COUNT], shape = new int[COUNT];
  private final int[] palette;
  private ValueAnimator anim;
  private float t = 1f, ox, oy;

  public BurstView(Context c) { this(c, null); }

  public BurstView(Context c, AttributeSet a) {
    super(c, a);
    palette = new int[]{
        Ui.attr(c, androidx.appcompat.R.attr.colorPrimary),
        Ui.attr(c, com.google.android.material.R.attr.colorTertiary),
        Ui.attr(c, com.google.android.material.R.attr.colorSecondary),
        ContextCompat.getColor(c, R.color.tier_fast),
        0xFFF2D078};
    ring.setStyle(Paint.Style.STROKE);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  /** Fires from a point given in this view's coordinates. Does nothing when system animations are off. */
  public void burst(float x, float y) {
    if (!ValueAnimator.areAnimatorsEnabled()) return;
    ox = x; oy = y;
    for (int i = 0; i < COUNT; i++) {
      angle[i] = (float) (2 * Math.PI * (i + rng.nextFloat() * 0.8f) / COUNT);
      reach[i] = Ui.dp(getContext(), 84 + rng.nextInt(82));
      size[i] = Ui.dp(getContext(), 3.2f + rng.nextFloat() * 3.8f);
      spin[i] = (rng.nextBoolean() ? 1f : -1f) * (160f + rng.nextInt(260));
      phase[i] = rng.nextFloat() * 360f;
      shape[i] = i % 3;
      color[i] = palette[rng.nextInt(palette.length)];
    }
    if (anim != null) anim.cancel();
    anim = ValueAnimator.ofFloat(0f, 1f);
    anim.setDuration(820L);
    anim.setInterpolator(new DecelerateInterpolator(1.65f));
    anim.addUpdateListener(v -> { t = (float) v.getAnimatedValue(); invalidate(); });
    anim.start();
  }

  @Override protected void onDetachedFromWindow() {
    if (anim != null) anim.cancel();
    super.onDetachedFromWindow();
  }

  @Override protected void onDraw(Canvas c) {
    if (t >= 1f) return;
    Context ctx = getContext();
    // Subtle expanding shimmer ring that blooms immediately at the origin and dissolves early.
    if (t < 0.72f) {
      float rt = t / 0.72f;
      float rr = Ui.dp(ctx, 18) + Ui.dp(ctx, 92) * rt;
      ring.setStrokeWidth(Ui.dp(ctx, 3.2f) * (1f - 0.65f * rt));
      ring.setColor(Ui.withAlpha(palette[palette.length - 1], (int) (145 * (1f - rt) * (1f - rt))));
      c.drawCircle(ox, oy, rr, ring);
    }
    float drop = Ui.dp(ctx, 34) * t * t;
    for (int i = 0; i < COUNT; i++) {
      float d = reach[i] * t;
      float x = ox + (float) Math.cos(angle[i]) * d;
      float y = oy + (float) Math.sin(angle[i]) * d + drop;
      float r = size[i] * (1f - 0.38f * t);
      int alpha = (int) (255 * (1f - t * t));
      p.setColor(Ui.withAlpha(color[i], alpha));
      int s = shape[i];
      if (s == SHAPE_STAR) {
        c.save();
        c.translate(x, y);
        c.rotate(phase[i] + spin[i] * t);
        buildStar(r * 1.45f, r * 0.48f);
        c.drawPath(star, p);
        c.restore();
      } else if (s == SHAPE_RIBBON) {
        c.save();
        c.translate(x, y);
        c.rotate(phase[i] + spin[i] * t);
        float flutter = 0.45f + 0.55f * (float) Math.abs(Math.cos((phase[i] * 0.05f) + t * 9f));
        ribbon.set(-r * 1.35f, -r * 0.48f * flutter, r * 1.35f, r * 0.48f * flutter);
        c.drawRoundRect(ribbon, r * 0.35f, r * 0.35f, p);
        c.restore();
      } else {
        c.drawCircle(x, y, r, p);
      }
    }
  }

  private void buildStar(float outer, float inner) {
    star.reset();
    for (int k = 0; k < 8; k++) {
      float rad = (k & 1) == 0 ? outer : inner;
      double a = k * (Math.PI / 4.0);
      float px = (float) (Math.cos(a) * rad);
      float py = (float) (Math.sin(a) * rad);
      if (k == 0) star.moveTo(px, py); else star.lineTo(px, py);
    }
    star.close();
  }
}
