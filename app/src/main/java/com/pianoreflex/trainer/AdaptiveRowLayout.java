package com.pianoreflex.trainer;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Space;
import android.widget.TextView;
import androidx.annotation.Nullable;
import com.google.android.material.button.MaterialButton;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A horizontal {@link LinearLayout} that adapts cleanly when large text or narrow screens
 * would squeeze or truncate its children. Keeps {@link LinearLayout} type compatibility so
 * callers that cast to {@link LinearLayout} or call {@link #setOrientation(int)} work unchanged.
 */
public class AdaptiveRowLayout extends LinearLayout {
  static final int MODE_STACK = 0;
  static final int MODE_WRAP = 1;
  static final int MODE_STACK_TRAILING = 2;

  private int adaptiveMode = MODE_STACK;
  private int minColumnWidthPx = 0;
  private int rowSpacingPx = 0;
  private int itemSpacingPx = 0;
  private boolean stackStartGravity = false;

  private boolean customLayout = false;
  // Flat preallocated layout buffers to avoid allocations inside onMeasure.
  private final List<View> content = new ArrayList<>(8);
  private final int[] natW = new int[32];
  private final int[] itemRow = new int[32];
  private final int[] colWidths = new int[32];
  private final int[] rowHeights = new int[32];
  private final int[] rowStarts = new int[32];
  private final int[] rowCounts = new int[32];
  private int rowCount = 0;
  private final Map<View, Integer> savedGravities = new HashMap<>(4);

  public AdaptiveRowLayout(Context context) {
    this(context, null);
  }

  public AdaptiveRowLayout(Context context, @Nullable AttributeSet attrs) {
    this(context, attrs, 0);
  }

  public AdaptiveRowLayout(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
    super(context, attrs, defStyleAttr);
    int defaultGap = Math.round(Ui.dp(context, 8));
    rowSpacingPx = defaultGap;
    itemSpacingPx = defaultGap;
    if (attrs != null) {
      TypedArray ta = context.obtainStyledAttributes(attrs, R.styleable.AdaptiveRowLayout, defStyleAttr, 0);
      try {
        adaptiveMode = ta.getInt(R.styleable.AdaptiveRowLayout_adaptiveLayout, MODE_STACK);
        minColumnWidthPx = ta.getDimensionPixelSize(R.styleable.AdaptiveRowLayout_minColumnWidth, 0);
        rowSpacingPx = ta.getDimensionPixelSize(R.styleable.AdaptiveRowLayout_rowSpacing, defaultGap);
        itemSpacingPx = ta.getDimensionPixelSize(R.styleable.AdaptiveRowLayout_itemSpacing, defaultGap);
        stackStartGravity = ta.getBoolean(R.styleable.AdaptiveRowLayout_stackStartGravity, false);
      } finally {
        ta.recycle();
      }
    }
  }

  @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
    clearAdaptingVisuals();
    customLayout = false;
    content.clear();
    rowCount = 0;

    if (getOrientation() != HORIZONTAL || MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
      super.onMeasure(widthMeasureSpec, heightMeasureSpec);
      return;
    }

    int availW = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
    if (availW <= 0) {
      super.onMeasure(widthMeasureSpec, heightMeasureSpec);
      return;
    }

    int spaceGap = 0;
    for (int i = 0; i < getChildCount(); i++) {
      View child = getChildAt(i);
      if (child.getVisibility() == GONE) continue;
      if (child instanceof Space) {
        if (child.getLayoutParams() != null && child.getLayoutParams().width > 0) {
          spaceGap = Math.max(spaceGap, child.getLayoutParams().width);
        }
        continue;
      }
      if (content.size() < natW.length) content.add(child);
    }

    int count = content.size();
    if (count <= 1) {
      super.onMeasure(widthMeasureSpec, heightMeasureSpec);
      return;
    }

    int gap = Math.max(itemSpacingPx, spaceGap);

    if (adaptiveMode == MODE_WRAP && minColumnWidthPx > 0) {
      int cols = Math.max(1, (availW + gap) / Math.max(1, minColumnWidthPx + gap));
      if (cols >= count) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        return;
      }
      measureGrid(count, availW, cols, gap, widthMeasureSpec, heightMeasureSpec);
      return;
    }

    if (adaptiveMode == MODE_STACK_TRAILING && count == 2) {
      View leading = content.get(0);
      View trailing = content.get(1);
      if (trailing instanceof TextView && (((TextView) trailing).getText() == null || ((TextView) trailing).getText().length() == 0)) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        return;
      }
      int trailW = naturalWidth(trailing);
      int trailMargins = horizontalMargins(trailing);
      int leadMargins = horizontalMargins(leading);
      int remaining = availW - trailW - trailMargins - leadMargins - gap;
      int minLead = minColumnWidthPx > 0 ? minColumnWidthPx : availW / 3;
      if (remaining >= minLead) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        return;
      }
      measureStacked(count, availW, widthMeasureSpec, heightMeasureSpec);
      return;
    }

    if (adaptiveMode == MODE_STACK && minColumnWidthPx > 0) {
      int needed = count * minColumnWidthPx + (count - 1) * gap;
      if (needed <= availW) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        return;
      }
      measureStacked(count, availW, widthMeasureSpec, heightMeasureSpec);
      return;
    }

    int totalNaturalW = 0;
    for (int i = 0; i < count; i++) {
      View c = content.get(i);
      natW[i] = naturalWidth(c);
      totalNaturalW += natW[i];
      if (adaptiveMode == MODE_STACK) {
        totalNaturalW += horizontalMargins(c);
      }
    }
    int totalNeeded = totalNaturalW + Math.max(0, count - 1) * gap;
    if (totalNeeded <= availW) {
      super.onMeasure(widthMeasureSpec, heightMeasureSpec);
      return;
    }

    if (adaptiveMode == MODE_WRAP) {
      measureWrappedFlow(count, availW, gap, widthMeasureSpec, heightMeasureSpec);
    } else {
      measureStacked(count, availW, widthMeasureSpec, heightMeasureSpec);
    }
  }

  private void measureStacked(int count, int availW, int widthMeasureSpec, int heightMeasureSpec) {
    customLayout = true;
    rowCount = count;
    int totalH = getPaddingTop() + getPaddingBottom();
    boolean centerChildren = (getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.CENTER_HORIZONTAL;

    for (int i = 0; i < count; i++) {
      View c = content.get(i);
      applyStackedVisuals(c, i > 0);
      LayoutParams lp = (LayoutParams) c.getLayoutParams();
      boolean keepCompact = !(c instanceof MaterialButton && !centerChildren)
          && lp.width == LayoutParams.WRAP_CONTENT;
      int targetW = keepCompact
          ? MeasureSpec.makeMeasureSpec(availW, MeasureSpec.AT_MOST)
          : MeasureSpec.makeMeasureSpec(availW, MeasureSpec.EXACTLY);
      c.measure(targetW, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
      rowStarts[i] = i;
      rowCounts[i] = 1;
      colWidths[i] = c.getMeasuredWidth();
      int ch = c.getMeasuredHeight();
      rowHeights[i] = ch;
      totalH += ch;
      if (i > 0) totalH += rowSpacingPx;
    }

    int measuredW = resolveSize(availW + getPaddingLeft() + getPaddingRight(), widthMeasureSpec);
    int measuredH = resolveSize(totalH, heightMeasureSpec);
    setMeasuredDimension(measuredW, measuredH);
  }

  private void measureGrid(int count, int availW, int cols, int gap, int widthMeasureSpec, int heightMeasureSpec) {
    customLayout = true;
    int totalH = getPaddingTop() + getPaddingBottom();
    for (int start = 0; start < count; start += cols) {
      int end = Math.min(count, start + cols);
      int nInRow = end - start;
      int cellW = Math.max(1, (availW - Math.max(0, nInRow - 1) * gap) / nInRow);
      int maxH = 0;
      for (int i = start; i < end; i++) {
        View c = content.get(i);
        c.measure(MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        colWidths[i] = cellW;
        maxH = Math.max(maxH, c.getMeasuredHeight());
      }
      for (int i = start; i < end; i++) {
        content.get(i).measure(MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.EXACTLY));
      }
      rowStarts[rowCount] = start;
      rowCounts[rowCount] = nInRow;
      rowHeights[rowCount] = maxH;
      if (rowCount > 0) totalH += rowSpacingPx;
      totalH += maxH;
      rowCount++;
    }
    int measuredW = resolveSize(availW + getPaddingLeft() + getPaddingRight(), widthMeasureSpec);
    int measuredH = resolveSize(totalH, heightMeasureSpec);
    setMeasuredDimension(measuredW, measuredH);
  }

  private void measureWrappedFlow(int count, int availW, int gap, int widthMeasureSpec, int heightMeasureSpec) {
    customLayout = true;
    int curRow = 0;
    int curW = 0;
    rowStarts[0] = 0;
    rowCounts[0] = 0;
    for (int i = 0; i < count; i++) {
      int itemW = Math.min(availW, Math.max(1, natW[i]));
      int extra = rowCounts[curRow] == 0 ? itemW : gap + itemW;
      if (rowCounts[curRow] > 0 && curW + extra > availW) {
        curRow++;
        rowStarts[curRow] = i;
        rowCounts[curRow] = 0;
        curW = itemW;
      } else {
        curW += extra;
      }
      itemRow[i] = curRow;
      rowCounts[curRow]++;
    }
    rowCount = curRow + 1;

    int totalH = getPaddingTop() + getPaddingBottom();
    for (int r = 0; r < rowCount; r++) {
      int start = rowStarts[r];
      int nInRow = rowCounts[r];
      int sumNat = 0;
      float sumWeight = 0f;
      for (int i = start; i < start + nInRow; i++) {
        sumNat += Math.min(availW, Math.max(1, natW[i]));
        LayoutParams lp = (LayoutParams) content.get(i).getLayoutParams();
        if (lp.weight > 0) sumWeight += lp.weight;
      }
      int gaps = Math.max(0, nInRow - 1) * gap;
      int leftover = Math.max(0, availW - gaps - sumNat);
      int rowMaxH = 0;
      for (int i = start; i < start + nInRow; i++) {
        View c = content.get(i);
        LayoutParams lp = (LayoutParams) c.getLayoutParams();
        int w = Math.min(availW, Math.max(1, natW[i]));
        if (sumWeight > 0 && lp.weight > 0) {
          w = Math.min(availW, w + Math.round(leftover * (lp.weight / sumWeight)));
        }
        c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        colWidths[i] = w;
        rowMaxH = Math.max(rowMaxH, c.getMeasuredHeight());
      }
      for (int i = start; i < start + nInRow; i++) {
        content.get(i).measure(
            MeasureSpec.makeMeasureSpec(colWidths[i], MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(rowMaxH, MeasureSpec.EXACTLY));
      }
      rowHeights[r] = rowMaxH;
      totalH += rowMaxH;
      if (r > 0) totalH += rowSpacingPx;
    }

    int measuredW = resolveSize(availW + getPaddingLeft() + getPaddingRight(), widthMeasureSpec);
    int measuredH = resolveSize(totalH, heightMeasureSpec);
    setMeasuredDimension(measuredW, measuredH);
  }

  @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
    if (!customLayout) {
      super.onLayout(changed, l, t, r, b);
      return;
    }
    int width = r - l;
    int availW = Math.max(0, width - getPaddingLeft() - getPaddingRight());
    boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
    boolean centerChildren = (getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.CENTER_HORIZONTAL;
    int gap = itemSpacingPx;
    int y = getPaddingTop();

    for (int ri = 0; ri < rowCount; ri++) {
      int start = rowStarts[ri];
      int nInRow = rowCounts[ri];
      int rowH = rowHeights[ri];
      if (nInRow == 1) {
        View c = content.get(start);
        int cw = c.getMeasuredWidth();
        int ch = c.getMeasuredHeight();
        int left = centerChildren
            ? getPaddingLeft() + Math.max(0, (availW - cw) / 2)
            : (rtl ? getPaddingLeft() + Math.max(0, availW - cw) : getPaddingLeft());
        int top = y + Math.max(0, (rowH - ch) / 2);
        c.layout(left, top, left + cw, top + ch);
      } else {
        int xStart = getPaddingLeft();
        int xEnd = width - getPaddingRight();
        int cursor = rtl ? xEnd : xStart;
        for (int i = start; i < start + nInRow; i++) {
          View c = content.get(i);
          int cw = colWidths[i];
          int ch = c.getMeasuredHeight();
          int top = y + Math.max(0, (rowH - ch) / 2);
          int left = rtl ? cursor - cw : cursor;
          c.layout(left, top, left + cw, top + ch);
          if (rtl) cursor -= cw + gap;
          else cursor += cw + gap;
        }
      }
      y += rowH + rowSpacingPx;
    }
  }

  private int naturalWidth(View child) {
    child.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    int w = child.getMeasuredWidth();
    if (child instanceof TextView) {
      TextView tv = (TextView) child;
      CharSequence text = tv.getText();
      if (text != null && text.length() > 0) {
        Paint paint = tv.getPaint();
        if (paint != null) {
          float longestLine = 0f;
          int start = 0;
          int len = text.length();
          for (int i = 0; i <= len; i++) {
            if (i == len || text.charAt(i) == '\n') {
              longestLine = Math.max(longestLine, paint.measureText(text, start, i));
              start = i + 1;
            }
          }
          int textW = (int) Math.ceil(longestLine) + tv.getCompoundPaddingLeft() + tv.getCompoundPaddingRight();
          w = Math.max(w, textW);
        }
      }
    }
    return w;
  }

  private int horizontalMargins(View child) {
    MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
    return lp == null ? 0 : Math.max(0, lp.leftMargin) + Math.max(0, lp.rightMargin);
  }

  private void applyStackedVisuals(View child, boolean trailingItem) {
    if (child.getId() == R.id.promptArrow) {
      child.setRotation(90f);
    }
    if (stackStartGravity && trailingItem && child instanceof TextView) {
      TextView tv = (TextView) child;
      if (!savedGravities.containsKey(tv)) {
        savedGravities.put(tv, tv.getGravity());
      }
      int vert = tv.getGravity() & Gravity.VERTICAL_GRAVITY_MASK;
      tv.setGravity(Gravity.START | vert);
    }
  }

  private void clearAdaptingVisuals() {
    View arrow = findViewById(R.id.promptArrow);
    if (arrow != null && arrow.getParent() == this) {
      arrow.setRotation(0f);
    }
    if (!savedGravities.isEmpty()) {
      for (Map.Entry<View, Integer> entry : savedGravities.entrySet()) {
        if (entry.getKey() instanceof TextView) {
          ((TextView) entry.getKey()).setGravity(entry.getValue());
        }
      }
      savedGravities.clear();
    }
  }
}
