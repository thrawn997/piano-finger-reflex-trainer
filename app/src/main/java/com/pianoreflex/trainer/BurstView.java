package com.pianoreflex.trainer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import androidx.core.content.ContextCompat;
import java.util.Random;

/** A short burst of confetti for milestones: a level up, a personal best, the daily goal. */
public class BurstView extends View {
  private static final int COUNT = 22;

  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Random rng = new Random();
  private final float[] angle = new float[COUNT], reach = new float[COUNT], size = new float[COUNT];
  private final int[] color = new int[COUNT];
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
        ContextCompat.getColor(c, R.color.tier_fast)};
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  /** Fires from a point given in this view's coordinates. Does nothing when system animations are off. */
  public void burst(float x, float y) {
    if (!ValueAnimator.areAnimatorsEnabled()) return;
    ox = x; oy = y;
    for (int i = 0; i < COUNT; i++) {
      angle[i] = (float) (2 * Math.PI * (i + rng.nextFloat() * 0.8f) / COUNT);
      reach[i] = Ui.dp(getContext(), 90 + rng.nextInt(70));
      size[i] = Ui.dp(getContext(), 3 + rng.nextInt(4));
      color[i] = palette[rng.nextInt(palette.length)];
    }
    if (anim != null) anim.cancel();
    anim = ValueAnimator.ofFloat(0f, 1f);
    anim.setDuration(750L);
    anim.setInterpolator(new DecelerateInterpolator(1.6f));
    anim.addUpdateListener(v -> { t = (float) v.getAnimatedValue(); invalidate(); });
    anim.start();
  }

  @Override protected void onDetachedFromWindow() {
    if (anim != null) anim.cancel();
    super.onDetachedFromWindow();
  }

  @Override protected void onDraw(Canvas c) {
    if (t >= 1f) return;
    for (int i = 0; i < COUNT; i++) {
      float d = reach[i] * t;
      p.setColor(Ui.withAlpha(color[i], (int) (255 * (1f - t * t))));
      c.drawCircle(ox + (float) Math.cos(angle[i]) * d, oy + (float) Math.sin(angle[i]) * d + Ui.dp(getContext(), 30) * t * t, size[i] * (1f - 0.4f * t), p);
    }
  }
}
