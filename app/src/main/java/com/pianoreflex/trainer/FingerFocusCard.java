package com.pianoreflex.trainer;

import android.content.res.ColorStateList;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import com.google.android.material.button.MaterialButton;
import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.List;

/** Keeps the selected hand and finger local to this visit to Progress. */
final class FingerFocusCard {
  private final MainActivity activity;
  private final TextView summary;
  private final MaterialButton[] buttons = new MaterialButton[10];
  private final String[] names;
  private FingerFocus.Target selected;

  FingerFocusCard(MainActivity activity) {
    this.activity = activity;
    names = activity.getResources().getStringArray(R.array.finger_names);
    summary = activity.findViewById(R.id.focusSummary);
    activity.findViewById(R.id.btnFocus).setOnClickListener(v -> activity.startFocus(selected));
    for (int i = 0; i < buttons.length; i++) {
      LinearLayout row = activity.findViewById(i < 5 ? R.id.focusRight : R.id.focusLeft);
      MaterialButton b = (MaterialButton) activity.getLayoutInflater().inflate(R.layout.cell_finger_focus, row, false);
      buttons[i] = b;
      b.setStrokeColor(ColorStateList.valueOf(Ui.attr(activity, com.google.android.material.R.attr.colorOnSurface)));
      row.addView(b);
    }
  }

  void render(List<Rep> history) {
    int hands = activity.handFilter;
    FingerFocus plan = new FingerFocus(history, hands);
    for (int id : new int[]{R.id.focusLeft, R.id.focusLeftLabel}) activity.findViewById(id).setVisibility(hands == 1 ? View.GONE : View.VISIBLE);
    for (int id : new int[]{R.id.focusRight, R.id.focusRightLabel}) activity.findViewById(id).setVisibility(hands == 2 ? View.GONE : View.VISIBLE);
    for (int i = 0; i < buttons.length; i++) {
      MaterialButton b = buttons[i];
      FingerFocus.Target t = plan.cell(i < 5, i % 5 + 1);
      int pct = t.percent();
      int tint = !t.ready() ? Ui.attr(activity, com.google.android.material.R.attr.colorSurfaceContainer)
          : ContextCompat.getColor(activity, pct >= 90 ? R.color.tier_fast_container
              : pct >= 75 ? R.color.tier_ok_container : R.color.tier_slow_container);
      b.setBackgroundTintList(ColorStateList.valueOf(tint));
      b.setTextColor(Ui.attr(activity, com.google.android.material.R.attr.colorOnSurface));
      b.setText(activity.getString(R.string.focus_cell, t.finger,
          t.ready() ? activity.getString(R.string.percent, pct) : activity.getString(R.string.dash)));
      b.setContentDescription(description(t));
      b.setOnClickListener(v -> select(t));
    }
    select(plan.suggested);
  }

  private String description(FingerFocus.Target t) {
    String name = activity.getString(R.string.focus_name, activity.getString(t.right ? R.string.hand_right : R.string.hand_left),
        names[t.finger - 1], t.finger);
    return t.ready() ? activity.getString(R.string.focus_rate, name, t.percent(), t.tries())
        : activity.getString(R.string.focus_new, name);
  }

  private void select(FingerFocus.Target t) {
    selected = t;
    summary.setText(description(t));
    for (int i = 0; i < buttons.length; i++) {
      boolean active = i == (t.right ? 0 : 5) + t.finger - 1;
      buttons[i].setChecked(active);
      buttons[i].setStrokeWidth(active ? Math.round(Ui.dp(activity, 2)) : 0);
    }
  }
}
