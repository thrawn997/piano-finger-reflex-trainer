package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.core.content.ContextCompat;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Progress screen controller: mode selector, lesson & mastery breakdown, weekly/daily trends, and history actions. */
final class ProgressPage {
  static final int[] STATS_BUTTON = {
      R.id.statsLetters, R.id.statsFinger, R.id.statsBoth, R.id.statsRuns, R.id.statsBlack, R.id.statsHold, R.id.statsStaff
  };
  private static final int RECENT = 150;

  interface Host {
    List<Rep> history();
    boolean staffFingers();
    int pathReached();
    LessonPath.Standing[] pathStanding();
    void renderPath();
    void styleModeButtons(MaterialButtonToggleGroup group, int[] ids);
    void onImportRequested();
    void onDeleteRequested();
  }

  private final MainActivity activity;
  private final FingerFocusCard focusCard;
  private final Host host;
  private final StatsBackup statsBackup;
  private final int colorOnSurfaceVariant;
  private int statsMode;

  private final MaterialButtonToggleGroup statsModeGroup;
  private final TextView kpiWeek, kpiWeekNote, kpiAccuracy, kpiGap, kpiGapNote, kpiGapLabel;
  private final View handsCard;
  private final TextView tvByFinger, tvRecentNote, tvDaysSummary, tvNextPractice, tvWeeklySummary;
  private final TextView tvCoachingEmpty, tvCoachingStrengthsLabel, tvCoachingStrengths, tvCoachingWeaknessesLabel, tvCoachingWeaknesses;
  private final TrendView trendRecent, trendWeekly, trendDays;
  private final LinearLayout masteryRows, rowFingers, dayRows;
  private final View[] masteryCells = new View[StatsStore.BLACK_NOTES.length], fingerCells = new View[5];

  ProgressPage(MainActivity activity, Host host, StatsBackup statsBackup,
      ActivityResultLauncher<String> statsSyncLauncher, ActivityResultLauncher<String> saveLauncher,
      int colorOnSurfaceVariant, int initialMode) {
    this.activity = activity;
    focusCard = new FingerFocusCard(activity);
    this.host = host;
    this.statsBackup = statsBackup;
    this.colorOnSurfaceVariant = colorOnSurfaceVariant;
    this.statsMode = initialMode;

    statsModeGroup = activity.findViewById(R.id.statsModeGroup);
    kpiWeek = tile(R.id.kpiWeek, R.string.kpi_week);
    kpiWeekNote = activity.findViewById(R.id.kpiWeek).findViewById(R.id.tileNote);
    masteryRows = activity.findViewById(R.id.masteryRows);
    kpiAccuracy = tile(R.id.kpiAccuracy, R.string.kpi_accuracy);
    kpiGap = tile(R.id.kpiGap, R.string.kpi_gap);
    View gapTile = activity.findViewById(R.id.kpiGap);
    kpiGapNote = gapTile.findViewById(R.id.tileNote);
    kpiGapLabel = gapTile.findViewById(R.id.tileLabel);
    handsCard = activity.findViewById(R.id.handsCard);
    tvByFinger = activity.findViewById(R.id.tvByFinger);
    tvRecentNote = activity.findViewById(R.id.tvRecentNote);
    tvDaysSummary = activity.findViewById(R.id.tvDaysSummary);
    tvNextPractice = activity.findViewById(R.id.tvNextPractice);
    tvCoachingEmpty = activity.findViewById(R.id.tvCoachingEmpty);
    tvCoachingStrengthsLabel = activity.findViewById(R.id.tvCoachingStrengthsLabel);
    tvCoachingStrengths = activity.findViewById(R.id.tvCoachingStrengths);
    tvCoachingWeaknessesLabel = activity.findViewById(R.id.tvCoachingWeaknessesLabel);
    tvCoachingWeaknesses = activity.findViewById(R.id.tvCoachingWeaknesses);
    tvWeeklySummary = activity.findViewById(R.id.tvWeeklySummary);
    trendRecent = activity.findViewById(R.id.trendRecent);
    trendWeekly = activity.findViewById(R.id.trendWeekly);
    trendDays = activity.findViewById(R.id.trendDays);
    rowFingers = activity.findViewById(R.id.rowFingers);
    dayRows = activity.findViewById(R.id.dayRows);

    statsModeGroup.check(STATS_BUTTON[statsMode]);
    statsModeGroup.addOnButtonCheckedListener((g, id, checked) -> {
      int m = indexOf(STATS_BUTTON, id);
      if (checked && m != statsMode) { statsMode = m; render(); }
    });
    statsModeGroup.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      if (r - l != or - ol) host.styleModeButtons(statsModeGroup, STATS_BUTTON);
    });
    trendRecent.setEmptyText(activity.getString(R.string.recent_empty));
    trendWeekly.setEmptyText(activity.getString(R.string.weekly_empty));
    trendDays.setEmptyText(activity.getString(R.string.days_empty));
    LayoutInflater inf = activity.getLayoutInflater();
    int gap = activity.getResources().getDimensionPixelSize(R.dimen.space_xs);
    for (int i = 0; i < masteryCells.length; i++) {
      masteryCells[i] = inf.inflate(R.layout.row_mastery, masteryRows, false);
      masteryRows.addView(masteryCells[i]);
    }
    for (int i = 0; i < 5; i++) fingerCells[i] = addCell(inf, rowFingers, String.valueOf(i + 1), i == 4 ? 0 : gap);
    MaterialButton btnStatsSync = activity.findViewById(R.id.btnStatsSync);
    MaterialButton btnStatsSyncNow = activity.findViewById(R.id.btnStatsSyncNow);
    TextView tvStatsSync = activity.findViewById(R.id.tvStatsSync);
    this.statsBackup.bind(btnStatsSync, btnStatsSyncNow, tvStatsSync);
    btnStatsSync.setOnClickListener(v -> this.statsBackup.toggle(statsSyncLauncher));
    btnStatsSyncNow.setOnClickListener(v -> this.statsBackup.update(true, StatsBackup.REPORT_SYNCED));
    this.statsBackup.show();
    activity.findViewById(R.id.btnSave).setOnClickListener(v -> this.statsBackup.saveCopy(saveLauncher));
    activity.findViewById(R.id.btnShare).setOnClickListener(v -> this.statsBackup.shareFile());
    activity.findViewById(R.id.btnImport).setOnClickListener(v -> host.onImportRequested());
    activity.findViewById(R.id.btnCopy).setOnClickListener(v -> this.statsBackup.copySummary());
    activity.findViewById(R.id.btnDelete).setOnClickListener(v -> host.onDeleteRequested());
  }

  private static int indexOf(int[] ids, int id) {
    for (int i = 0; i < ids.length; i++) if (ids[i] == id) return i;
    return 0;
  }

  private TextView tile(int id, int label) {
    View t = activity.findViewById(id);
    ((TextView) t.findViewById(R.id.tileLabel)).setText(label);
    return t.findViewById(R.id.tileValue);
  }

  int mode() { return statsMode; }

  void selectMode(int m) {
    statsMode = m;
    statsModeGroup.check(STATS_BUTTON[m]);
  }

  private View addCell(LayoutInflater inf, LinearLayout row, String name, int endGap) {
    View cell = inf.inflate(R.layout.cell_speed, row, false);
    ((TextView) cell.findViewById(R.id.cellName)).setText(name);
    ((LinearLayout.LayoutParams) cell.getLayoutParams()).setMarginEnd(endGap);
    row.addView(cell);
    return cell;
  }

  private void setCell(View cell, int avgMs) {
    GradientDrawable bg = new GradientDrawable();
    bg.setCornerRadius(Ui.dp(activity, 14));
    bg.setColor(avgMs == 0
        ? Ui.attr(activity, com.google.android.material.R.attr.colorSurfaceContainer)
        : ContextCompat.getColor(activity, Ui.tierContainer(Progress.paced(avgMs, statsMode))));
    cell.setBackground(bg);
    ((TextView) cell.findViewById(R.id.cellValue)).setText(avgMs == 0 ? activity.getString(R.string.dash) : Ui.secondsShort(avgMs));
  }

  /** The lesson's five levels, measured across every mode, so the card reads the same whichever tab is open. */
  private void renderLesson(List<Rep> history) {
    LinearLayout rows = activity.findViewById(R.id.lessonRows);
    rows.removeAllViews();
    String[] names = activity.getResources().getStringArray(R.array.lesson_names);
    Progress.Step[] steps = Progress.lesson(history);
    for (int i = 0; i < steps.length; i++) {
      Progress.Step s = steps[i];
      String value = !s.started ? activity.getString(R.string.lesson_not_started)
          : s.mastered() ? activity.getString(R.string.lesson_mastered)
          : activity.getResources().getQuantityString(i == 4 ? R.plurals.lesson_runs : R.plurals.lesson_keys, s.total, s.done, s.total);
      View row = activity.getLayoutInflater().inflate(R.layout.row_summary, rows, false);
      ((TextView) row.findViewById(R.id.summaryLabel)).setText(names[i]);
      TextView v = row.findViewById(R.id.summaryValue);
      v.setText(value);
      v.setTextColor(!s.started ? colorOnSurfaceVariant : s.mastered() ? ContextCompat.getColor(activity, R.color.tier_fast)
          : Ui.attr(activity, com.google.android.material.R.attr.colorOnSurface));
      rows.addView(row);
    }
  }

  void render() {
    List<Rep> history = host.history();
    focusCard.render(history);
    renderLesson(history);
    host.renderPath();
    List<Rep> mine = StatsStore.forMode(history, statsMode);
    List<Rep> latest = mine.subList(Math.max(0, mine.size() - RECENT), mine.size());
    List<Integer> ms = new ArrayList<>();
    for (Rep r : latest) if (r.correct) ms.add(r.ms);

    long now = System.currentTimeMillis(), week = 7 * 86400000L;
    int thisWeek = Progress.averageBetween(mine, now - week, Long.MAX_VALUE);
    int lastWeek = Progress.averageBetween(mine, now - 2 * week, now - week);
    kpiWeek.setText(thisWeek == 0 ? activity.getString(R.string.dash) : Ui.seconds(thisWeek));
    kpiWeekNote.setVisibility(thisWeek > 0 && lastWeek > 0 ? View.VISIBLE : View.GONE);
    if (thisWeek > 0 && lastWeek > 0) {
      int d = lastWeek - thisWeek;
      kpiWeekNote.setText(Math.abs(d) < 30 ? activity.getString(R.string.week_level)
          : activity.getString(d > 0 ? R.string.week_faster : R.string.week_slower, Ui.seconds(Math.abs(d))));
      kpiWeekNote.setTextColor(d >= 30 ? ContextCompat.getColor(activity, R.color.tier_fast) : colorOnSurfaceVariant);
    }
    kpiAccuracy.setText(latest.isEmpty() ? activity.getString(R.string.dash) : activity.getString(R.string.percent, ms.size() * 100 / latest.size()));
    renderCoaching(history);
    tvNextPractice.setText(adviceSentence(Progress.recommend(history, statsMode, now)));
    renderWeeklyTrend(mine, now);
    trendRecent.setValues(new ArrayList<>(ms.subList(Math.max(0, ms.size() - 25), ms.size())), statsMode);

    String[] levels = activity.getResources().getStringArray(R.array.level_names);
    String[] keys = statsMode == StatsStore.BLACK ? StatsStore.BLACK_NOTES : PracticeRound.WHITE;
    for (int i = 0; i < masteryCells.length; i++) {
      View row = masteryCells[i];
      if (i >= keys.length) {
        row.setVisibility(View.GONE);
        continue;
      }
      row.setVisibility(View.VISIBLE);
      String keyNote = keys[i];
      Progress.Mastery m = Progress.mastery(mine, keyNote);
      ((RingView) row.findViewById(R.id.masteryRing)).set(StatsStore.noteDisplay(keyNote), m.fill);
      ((TextView) row.findViewById(R.id.masteryLevel)).setText(levels[m.level]);
      TextView detail = row.findViewById(R.id.masteryDetail), next = row.findViewById(R.id.masteryNext);
      if (m.level == Progress.NEW) {
        int need = Progress.MIN_SAMPLES - m.correctCount;
        detail.setText(activity.getResources().getQuantityString(R.plurals.mastery_new, need, need));
        next.setText("");
      } else {
        detail.setText(activity.getString(R.string.mastery_detail, Ui.seconds(m.typicalMs), Ui.seconds(m.bestMs)));
        next.setText(m.level == Progress.REFLEX ? activity.getString(R.string.mastery_top)
            : activity.getString(R.string.mastery_next, Ui.seconds(m.toNextMs), levels[m.level + 1]));
      }
      row.setContentDescription(StatsStore.noteSpoken(keyNote) + ", " + levels[m.level] + ". " + detail.getText());
    }
    for (int f = 1; f <= 5; f++) setCell(fingerCells[f - 1], TrainerAudioStore.avgFinger(latest, f));
    // Speed by finger means nothing where no finger is asked for, or where it is always the thumb.
    boolean statsNoFinger = statsMode == StatsStore.LETTERS || statsMode == StatsStore.RUNS || statsMode == StatsStore.BLACK
        || (statsMode == StatsStore.STAFF && !host.staffFingers());
    tvByFinger.setVisibility(statsNoFinger ? View.GONE : View.VISIBLE);
    rowFingers.setVisibility(statsNoFinger ? View.GONE : View.VISIBLE);
    tvRecentNote.setVisibility(statsNoFinger ? View.GONE : View.VISIBLE);
    tvRecentNote.setText(activity.getString(R.string.recent_note, RECENT));

    // Both hands and Runs each have a second measure of their own.
    boolean statsBoth = statsMode == StatsStore.BOTH, statsRuns = statsMode == StatsStore.RUNS;
    handsCard.setVisibility(statsBoth || statsRuns ? View.VISIBLE : View.GONE);
    int good = ContextCompat.getColor(activity, R.color.tier_fast), plain = Ui.attr(activity, com.google.android.material.R.attr.colorOnSurface);
    kpiGapNote.setVisibility(View.VISIBLE);
    if (statsBoth) {
      int typical = Progress.typicalGap(mine, Progress.GAP_WINDOW), measured = 0, together = 0;
      for (int i = mine.size() - 1; i >= 0 && measured < Progress.GAP_WINDOW; i--) {
        Rep r = mine.get(i);
        if (!r.correct || r.gapMs < 0) continue;
        measured++;
        if (r.gapMs <= Progress.TOGETHER_MS) together++;
      }
      kpiGapLabel.setText(R.string.kpi_gap);
      kpiGap.setText(typical < 0 ? activity.getString(R.string.dash) : activity.getString(R.string.gap_ms, typical));
      kpiGap.setTextColor(typical >= 0 && typical <= Progress.TOGETHER_MS ? good : plain);
      kpiGapNote.setText(typical < 0 ? activity.getString(R.string.gap_note_empty) : activity.getString(R.string.gap_note, together, measured));
    } else if (statsRuns) {
      int typical = Progress.typical(mine, Progress.GAP_WINDOW, r -> r.evenness);
      int time = Progress.typical(mine, Progress.GAP_WINDOW, r -> r.runMs);
      kpiGapLabel.setText(R.string.kpi_even);
      kpiGap.setText(typical < 0 ? activity.getString(R.string.dash) : activity.getString(R.string.percent, typical));
      kpiGap.setTextColor(typical >= Progress.EVEN_GOOD ? good : plain);
      kpiGapNote.setText(typical < 0 ? activity.getString(R.string.even_note_empty) : activity.getString(R.string.even_note, Ui.seconds(time)));
    }

    List<StatsStore.Day> days = StatsStore.days(mine);
    tvDaysSummary.setText(days.isEmpty()
        ? activity.getString(R.string.days_none)
        : activity.getResources().getQuantityString(R.plurals.days_summary, days.size(), mine.size(), days.size()));
    List<Integer> dayAvg = new ArrayList<>();
    for (int i = Math.max(0, days.size() - 30); i < days.size(); i++) if (days.get(i).correct > 0) dayAvg.add(days.get(i).avgMs());
    trendDays.setValues(dayAvg, statsMode);

    dayRows.removeAllViews();
    LayoutInflater inf = activity.getLayoutInflater();
    for (int i = days.size() - 1; i >= Math.max(0, days.size() - 7); i--) {
      StatsStore.Day d = days.get(i);
      View row = inf.inflate(R.layout.row_day, dayRows, false);
      ((TextView) row.findViewById(R.id.dayDate)).setText(dayLabel(d.date));
      ((TextView) row.findViewById(R.id.dayDetail)).setText(activity.getResources().getQuantityString(R.plurals.day_row_detail, d.reps, d.reps, d.accuracy()));
      TextView avg = row.findViewById(R.id.dayAvg);
      if (d.correct == 0) { avg.setText(R.string.dash); avg.setTextColor(colorOnSurfaceVariant); }
      else { avg.setText(Ui.seconds(d.avgMs())); avg.setTextColor(Ui.tierColor(activity, Progress.paced(d.avgMs(), statsMode))); }
      dayRows.addView(row);
    }
  }

  private void renderCoaching(List<Rep> history) {
    int reached = host.pathReached();
    LessonPath.Standing[] standing = host.pathStanding();
    int current = LessonPath.current(reached);
    int nextMode = standing != null && current < LessonPath.STEPS && !standing[current].met()
        ? LessonPath.MODE[current] : -1;
    CoachingSummary.Report report = CoachingSummary.build(
        activity.getResources(), history, reached, nextMode);
    boolean empty = report.getEmpty();
    tvCoachingEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
    boolean hasStrengths = !report.getStrengths().isEmpty();
    tvCoachingStrengthsLabel.setVisibility(hasStrengths ? View.VISIBLE : View.GONE);
    tvCoachingStrengths.setVisibility(hasStrengths ? View.VISIBLE : View.GONE);
    if (hasStrengths) tvCoachingStrengths.setText(bullets(report.getStrengths()));
    boolean hasWeaknesses = !report.getWeaknesses().isEmpty();
    tvCoachingWeaknessesLabel.setVisibility(hasWeaknesses ? View.VISIBLE : View.GONE);
    tvCoachingWeaknesses.setVisibility(hasWeaknesses ? View.VISIBLE : View.GONE);
    if (hasWeaknesses) tvCoachingWeaknesses.setText(bullets(report.getWeaknesses()));
  }

  private static String bullets(List<String> items) {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < items.size(); i++) {
      if (i > 0) sb.append("\n\n");
      sb.append("• ").append(items.get(i));
    }
    return sb.toString();
  }

  private void renderWeeklyTrend(List<Rep> modeReps, long now) {
    List<Progress.Week> weeks = Progress.weeklyMedians(modeReps, 12);
    long thisWeekStart = Progress.weekStartMs(now);
    List<Integer> values = new ArrayList<>(weeks.size());
    List<String> labels = new ArrayList<>(weeks.size());
    for (Progress.Week w : weeks) {
      values.add(w.medianMs);
      labels.add(weekLabel(w.startMs, thisWeekStart));
    }
    trendWeekly.setValues(values, labels, statsMode);
    if (weeks.isEmpty()) {
      tvWeeklySummary.setText(R.string.weekly_none);
      tvWeeklySummary.setTextColor(colorOnSurfaceVariant);
    } else if (weeks.size() == 1) {
      Progress.Week only = weeks.get(0);
      tvWeeklySummary.setText(only.startMs == thisWeekStart
          ? activity.getString(R.string.weekly_one_current, Ui.seconds(only.medianMs))
          : activity.getString(R.string.weekly_one_past, weekLabel(only.startMs, -1), Ui.seconds(only.medianMs)));
      tvWeeklySummary.setTextColor(colorOnSurfaceVariant);
    } else {
      int delta = Progress.weekDeltaMs(weeks);
      Progress.Week first = weeks.get(0), last = weeks.get(weeks.size() - 1);
      if (Math.abs(delta) < 30) {
        tvWeeklySummary.setText(activity.getString(R.string.weekly_steady, weeks.size(), Ui.seconds(last.medianMs)));
        tvWeeklySummary.setTextColor(colorOnSurfaceVariant);
      } else {
        tvWeeklySummary.setText(activity.getString(delta > 0 ? R.string.weekly_faster : R.string.weekly_slower,
            weeks.size(), Ui.seconds(Math.abs(delta)), Ui.seconds(first.medianMs), Ui.seconds(last.medianMs)));
        tvWeeklySummary.setTextColor(delta > 0 ? ContextCompat.getColor(activity, R.color.tier_fast) : colorOnSurfaceVariant);
      }
    }
  }

  private String weekLabel(long startMs, long currentWeekStart) {
    if (currentWeekStart > 0 && startMs == currentWeekStart) return activity.getString(R.string.week_this_short);
    return new SimpleDateFormat("MMM d", Locale.getDefault()).format(new Date(startMs));
  }

  static String modeLabel(Context ctx, int mode) {
    if (mode == StatsStore.LETTERS) return ctx.getString(R.string.mode_letters);
    if (mode == StatsStore.FINGER) return ctx.getString(R.string.mode_finger);
    if (mode == StatsStore.BOTH) return ctx.getString(R.string.mode_both);
    if (mode == StatsStore.BLACK) return ctx.getString(R.string.mode_black);
    if (mode == StatsStore.HOLD) return ctx.getString(R.string.mode_hold);
    if (mode == StatsStore.STAFF) return ctx.getString(R.string.mode_staff);
    if (mode == StatsStore.STAFF_PAIR) return ctx.getString(R.string.mode_staff_pairs);
    if (mode == StatsStore.STAFF_BASS) return ctx.getString(R.string.mode_staff_bass);
    if (mode == StatsStore.RHYTHM) return ctx.getString(R.string.rhythm_open);
    if (mode == StatsStore.SCALE) return ctx.getString(R.string.scale_open);
    return ctx.getString(R.string.mode_runs);
  }

  private String adviceSentence(Progress.Advice a) {
    String hand = activity.getString(a.rightHand ? R.string.hand_right_word : R.string.hand_left_word);
    String otherHand = activity.getString(a.rightHand ? R.string.hand_left_word : R.string.hand_right_word);
    switch (a.kind) {
      case Progress.Advice.START:
        return activity.getString(R.string.next_practice_start, modeLabel(activity, a.mode));
      case Progress.Advice.NEXT_HAND:
        return activity.getString(R.string.next_practice_next_hand, otherHand, modeLabel(activity, a.mode), hand);
      case Progress.Advice.EVENNESS:
        return activity.getString(R.string.next_practice_evenness, hand, a.metric, Progress.EVEN_GOOD);
      case Progress.Advice.HANDS_GAP:
        return activity.getString(R.string.next_practice_hands_gap, a.metric);
      case Progress.Advice.ADVANCE:
        return activity.getString(R.string.next_practice_advance, modeLabel(activity, a.mode), modeLabel(activity, a.nextMode));
      case Progress.Advice.KEEP_SHARP:
        return activity.getString(a.mode == StatsStore.BLACK ? R.string.next_practice_black_keep_sharp : R.string.next_practice_keep_sharp);
      case Progress.Advice.REFRESH: {
        int days = Math.max(1, a.metric);
        if (a.note == null) {
          return activity.getResources().getQuantityString(R.plurals.next_practice_refresh_drill, days, modeLabel(activity, a.mode), days);
        }
        String shown = StatsStore.noteDisplay(a.note);
        if (a.finger == 0 || a.mode == StatsStore.LETTERS || a.mode == StatsStore.BLACK) {
          if (a.hasHand) {
            return activity.getResources().getQuantityString(R.plurals.next_practice_refresh_letter_hand, days, shown, hand, days);
          }
          return activity.getResources().getQuantityString(R.plurals.next_practice_refresh_letter, days, shown, days);
        }
        if (a.mode == StatsStore.BOTH) {
          return activity.getResources().getQuantityString(R.plurals.next_practice_refresh_both, days, a.finger, shown, days);
        }
        if (a.mode == StatsStore.RUNS) {
          return activity.getResources().getQuantityString(R.plurals.next_practice_refresh_run_start, days, hand, shown, days);
        }
        return activity.getResources().getQuantityString(R.plurals.next_practice_refresh_finger, days, hand, a.finger, shown, days);
      }
      default:
        boolean hasTime = a.typicalMs > 0;
        boolean hasMiss = a.missPct >= 15;
        String shown = StatsStore.noteDisplay(a.note);
        if (a.mode == StatsStore.LETTERS || a.mode == StatsStore.BLACK) {
          if (a.hasHand) {
            if (hasTime && hasMiss) return activity.getString(R.string.next_practice_letter_hand_miss, shown, hand, Ui.seconds(a.typicalMs), a.missPct);
            if (hasTime) return activity.getString(R.string.next_practice_letter_hand, shown, hand, Ui.seconds(a.typicalMs));
            return activity.getString(R.string.next_practice_letter_hand_plain, shown, hand);
          }
          if (hasTime && hasMiss) return activity.getString(R.string.next_practice_letter_miss, shown, Ui.seconds(a.typicalMs), a.missPct);
          if (hasTime) return activity.getString(R.string.next_practice_letter, shown, Ui.seconds(a.typicalMs));
          return activity.getString(R.string.next_practice_letter_plain, shown);
        }
        if (a.mode == StatsStore.FINGER || a.mode == StatsStore.HOLD) {
          if (hasTime && hasMiss) return activity.getString(R.string.next_practice_finger_miss, hand, a.finger, shown, Ui.seconds(a.typicalMs), a.missPct);
          if (hasTime) return activity.getString(R.string.next_practice_finger, hand, a.finger, shown, Ui.seconds(a.typicalMs));
          return activity.getString(R.string.next_practice_finger_plain, hand, a.finger, shown);
        }
        if (a.mode == StatsStore.BOTH) {
          if (hasTime && hasMiss) return activity.getString(R.string.next_practice_both_miss, a.finger, shown, Ui.seconds(a.typicalMs), a.missPct);
          if (hasTime) return activity.getString(R.string.next_practice_both, a.finger, shown, Ui.seconds(a.typicalMs));
          return activity.getString(R.string.next_practice_both_plain, a.finger, shown);
        }
        if (hasTime) return activity.getString(R.string.next_practice_run_start, hand, shown, Ui.seconds(a.typicalMs));
        return activity.getString(R.string.next_practice_run_start_plain, hand, shown);
    }
  }

  private String dayLabel(String isoDay) {
    SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
    long now = System.currentTimeMillis();
    if (isoDay.equals(iso.format(new Date(now)))) return activity.getString(R.string.day_today);
    if (isoDay.equals(iso.format(new Date(now - 86400000L)))) return activity.getString(R.string.day_yesterday);
    try {
      Date d = iso.parse(isoDay);
      return d == null ? isoDay : new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(d);
    } catch (ParseException e) {
      return isoDay;
    }
  }
}
