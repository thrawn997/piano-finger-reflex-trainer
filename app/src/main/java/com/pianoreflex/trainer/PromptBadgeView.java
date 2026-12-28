package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

/** Note on a cut-glass medallion. Only the facets and orbit turn when a new note arrives. */
public class PromptBadgeView extends View {
  private static final int LOBES = 9;
  private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint detail = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path(), bright = new Path(), shade = new Path(), spark = new Path();
  private int fillColor;
  private String label = "", letter = "", accidental = "";
  /** The key(s) to show as notes on the treble staff in place of the letter, or -1 for the letter. */
  private int staffMidi = -1;
  private int staffSecondMidi = -1;
  private boolean staffBass;
  private boolean staffLandmarks;
  private boolean staffAnchorLabels;
  private final int landmarkColor;
  private final int[] staffSingle = new int[1];
  private final int[] staffPair = new int[2];
  private float shapeRotation, radius, letterSize, letterX, letterY, accSize, accX, accY;

  public PromptBadgeView(Context c) { this(c, null); }

  public PromptBadgeView(Context c, AttributeSet a) {
    super(c, a);
    fillColor = Ui.attr(c, androidx.appcompat.R.attr.colorPrimary);
    landmarkColor = ContextCompat.getColor(c, R.color.staff_landmark);
    fill.setColor(fillColor);
    rim.setStyle(Paint.Style.STROKE);
    rim.setStrokeCap(Paint.Cap.ROUND);
    text.setColor(Ui.attr(c, com.google.android.material.R.attr.colorOnPrimary));
    text.setTextAlign(Paint.Align.CENTER);
    text.setTypeface(Ui.displayTypeface());
  }

  public void setLabel(String s) {
    label = s == null ? "" : s;
    boolean pair = label.length() == 2 && (label.charAt(1) == '\u266F' || label.charAt(1) == '\u266D');
    letter = pair ? label.substring(0, 1) : label;
    accidental = pair ? label.substring(1) : "";
    layoutText();
    invalidate();
  }

  /** Shows a single note on the treble staff in place of the letter; -1 goes back to the letter. */
  public void setStaff(int midi) { setStaff(midi, false); }

  /** As {@link #setStaff(int)}, on the bass staff when asked. */
  public void setStaff(int midi, boolean bass) {
    if (staffMidi == midi && staffSecondMidi == -1 && staffBass == bass) return;
    staffMidi = midi;
    staffBass = bass;
    staffSecondMidi = -1;
    invalidate();
  }

  /** Shows two stacked notes on the treble staff in place of the letter. */
  public void setStaffPair(int lowMidi, int highMidi) {
    if (staffMidi == lowMidi && staffSecondMidi == highMidi && !staffBass) return;
    staffBass = false;
    staffMidi = lowMidi;
    staffSecondMidi = highMidi;
    invalidate();
  }

  /** Emphasizes Treble G, Bass F, and Middle C landmark lines when drawing the staff. */
  public void setStaffLandmarks(boolean on) {
    if (staffLandmarks == on) return;
    staffLandmarks = on;
    if (staffMidi >= 0) invalidate();
  }

  /** Shows tiny gold C/G (or C/F) anchor letters beside the clef during Staff learning stages 1–2. */
  public void setStaffAnchorLabels(boolean on) {
    if (staffAnchorLabels == on) return;
    staffAnchorLabels = on;
    if (staffMidi >= 0) invalidate();
  }

  public void setColors(int fillColor, int textColor) {
    if (this.fillColor == fillColor && text.getColor() == textColor) return;
    this.fillColor = fillColor;
    fill.setColor(fillColor);
    text.setColor(textColor);
    rebuildShader();
    invalidate();
  }

  public float getShapeRotation() { return shapeRotation; }

  public void setShapeRotation(float degrees) { shapeRotation = degrees; invalidate(); }

  @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
    radius = Math.max(0, Math.min(w, h) / 2f - Ui.dp(getContext(), 1));
    path.rewind();
    bright.rewind();
    shade.rewind();
    spark.rewind();
    // All geometry is relative to the centre. Each scallop has a light and a shaded bevel.
    int steps = LOBES * 24;
    for (int i = 0; i <= steps; i++) {
      double a = 2 * Math.PI * i / steps;
      double rad = radius * (.97 + .03 * Math.cos(LOBES * a));
      float x = (float) (rad * Math.cos(a)), y = (float) (rad * Math.sin(a));
      if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
    }
    path.close();
    for (int i = 0; i < LOBES; i++) {
      double a = 2 * Math.PI * i / LOBES;
      float x = radius * (float) Math.cos(a), y = radius * (float) Math.sin(a);
      for (int side = -1; side <= 1; side += 2) {
        double b = a + side * Math.PI / LOBES;
        float u = radius * (float) Math.cos(b), v = radius * (float) Math.sin(b);
        Path facet = side < 0 ? bright : shade;
        facet.moveTo(x, y);
        facet.lineTo(.94f * u, .94f * v);
        facet.lineTo(.77f * x, .77f * y);
        facet.close();
      }
    }
    float r = radius * .084f;
    spark.moveTo(0, -r);
    spark.quadTo(.09f * r, -.10f * r, .8f * r, 0);
    spark.quadTo(.09f * r, .10f * r, 0, r);
    spark.quadTo(-.09f * r, .10f * r, -.8f * r, 0);
    spark.quadTo(-.09f * r, -.10f * r, 0, -r);
    spark.close();
    rebuildShader();
    layoutText();
  }

  private void rebuildShader() {
    if (radius <= 1f) { fill.setShader(null); return; }
    int hi = ColorUtils.blendARGB(fillColor, Color.WHITE, .17f);
    int lo = ColorUtils.blendARGB(fillColor, Color.BLACK, .22f);
    fill.setShader(new RadialGradient(-radius * .22f, -radius * .38f, radius * 1.28f,
        new int[]{hi, fillColor, lo}, new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP));
  }

  /** Fit the letter and raised accidental as one group, outside the animation loop. */
  private void layoutText() {
    float d = Math.min(getWidth(), getHeight());
    if (d <= 0f) return;
    boolean pair = !accidental.isEmpty();
    letterSize = d * (pair ? .44f : label.length() > 1 ? .40f : .56f);
    accSize = d * .30f;
    text.setTextSize(letterSize);
    float lw = text.measureText(letter);
    text.setTextSize(accSize);
    float aw = text.measureText(accidental);
    float limit = d * (pair ? .72f : .68f);
    float scale = Math.min(1f, limit / Math.max(lw + aw, 1f));
    letterSize *= scale;
    accSize *= scale;
    letterX = -aw * scale * .5f;
    accX = lw * scale * .5f;
    text.setTextSize(letterSize);
    letterY = -(text.ascent() + text.descent()) * .5f;
    text.setTextSize(accSize);
    accY = -(text.ascent() + text.descent()) * .5f - d * .06f;
  }

  @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
    super.onInitializeAccessibilityNodeInfo(info);
    if ((getContentDescription() == null || getContentDescription().length() == 0) && !label.isEmpty()) {
      String norm = StatsStore.normalizeNote(label);
      info.setContentDescription(norm != null ? StatsStore.noteSpoken(norm) : label);
    }
  }

  @Override protected void onDraw(Canvas c) {
    if (radius <= 1f) return;
    if (staffMidi >= 0) {
      float gap = getHeight() / 10f;
      int[] notes;
      if (staffSecondMidi >= 0) {
        staffPair[0] = staffMidi;
        staffPair[1] = staffSecondMidi;
        notes = staffPair;
      } else {
        staffSingle[0] = staffMidi;
        notes = staffSingle;
      }
      Staff.draw(c, staffBass ? Staff.Clef.BASS : Staff.Clef.TREBLE, notes, getWidth() / 2f, getHeight() / 2f, gap, Math.min(getWidth(), gap * 11f), fillColor, fillColor, staffLandmarks, landmarkColor, 1f, staffAnchorLabels);
      return;
    }
    c.save();
    c.translate(getWidth() / 2f, getHeight() / 2f);
    c.save();
    c.rotate(shapeRotation);
    c.drawPath(path, fill);
    detail.setColor(0x49FFFFFF);
    c.drawPath(bright, detail);
    detail.setColor(0x38061132);
    c.drawPath(shade, detail);
    rim.setStrokeWidth(Math.max(1f, radius * .013f));
    rim.setColor(0x88FFFFFF);
    c.drawPath(path, rim);
    float r = radius * .81f;
    rim.setColor(Ui.withAlpha(text.getColor(), 80));
    c.drawCircle(0, 0, r, rim);
    // The two stars and the trailing arcs stay clear of the printed note.
    for (int i = 0; i < 2; i++) {
      rim.setColor(Ui.withAlpha(text.getColor(), 192));
      c.drawArc(-r, -r, r, r, 236f, 75f, false, rim);
      detail.setColor(text.getColor());
      c.save();
      c.translate(.62f * radius, -.52f * radius);
      c.drawPath(spark, detail);
      c.restore();
      c.rotate(180f);
    }
    c.restore();
    text.setTextSize(letterSize);
    c.drawText(letter, letterX, letterY, text);
    if (!accidental.isEmpty()) {
      text.setTextSize(accSize);
      c.drawText(accidental, accX, accY, text);
    }
    c.restore();
  }
}
