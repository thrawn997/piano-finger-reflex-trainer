package com.pianoreflex.trainer;

import android.animation.ObjectAnimator;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.OvershootInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ShareCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;
import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity implements TextToSpeech.OnInitListener {
  private static final String[] WHITE = {"C", "D", "E", "F", "G", "A", "B"};
  private static final int[] SEMI = {0, 2, 4, 5, 7, 9, 11};
  private static final String[] SEMI_NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
  /** How many of the latest presses feed the "current form" figures, so old slow presses stop dragging them down. */
  private static final int RECENT = 150;
  private static final String STATE_PAGE = "page";

  // Settings (persisted)
  private boolean lettersOnly, soundOn, voiceOn, weakSpots, showLabels, hapticsOn;
  private int handFilter;

  // Practice state
  private boolean running = false, awaiting = false, curRight = true;
  private int curFinger = 2;
  private String curNote = "F";
  private long startMs = 0L;
  private int sessCount = 0, sessStreak = 0, sessLast = -1;
  private long sessSum = 0L;

  private List<Rep> history = new ArrayList<>();
  private List<Rep> recent = new ArrayList<>();
  private boolean statsLetters;
  private File historyFile;
  private SharedPreferences prefs;

  private final Random rng = new Random();
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private NativeMidiController midi;
  private TextToSpeech tts;
  private boolean ttsOk = false;

  private View pages, pagePractice, pageProgress, pageSettings;
  private BottomNavigationView nav;
  private MaterialButtonToggleGroup modeGroup, statsModeGroup;
  private TextView tvHand, tvTimer, tvFinNum, tvFinName, tvFeedback, tvKeyboard, tvMidi;
  private View fingerCol, promptArrow;
  private PromptBadgeView badge;
  private HandsView handsView;
  private PianoView piano;
  private MaterialButton btnStart, btnPlayed, btnSkip;
  private TextView sessLastValue, sessAvgValue, sessStreakValue;
  private TextView kpiLast, kpiAvg, kpiHunting, kpiAccuracy, tvByFinger, tvRecentNote, tvDaysSummary;
  private TrendView trendRecent, trendDays;
  private LinearLayout rowKeys, rowFingers, dayRows;
  private final View[] keyCells = new View[7], fingerCells = new View[5];
  private int colorPrimary, colorOnPrimary, colorTertiary, colorOnTertiary, colorOnSurfaceVariant;
  private SpringAnimation badgeScaleX, badgeScaleY, badgeShake;

  private final OnBackPressedCallback backToPractice = new OnBackPressedCallback(false) {
    @Override public void handleOnBackPressed() { nav.setSelectedItemId(R.id.nav_practice); }
  };

  private final ActivityResultLauncher<String> saveLauncher =
      registerForActivityResult(new ActivityResultContracts.CreateDocument("text/csv"), this::writeCopyTo);
  private final ActivityResultLauncher<String[]> importLauncher =
      registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::importFrom);

  private final Runnable tick = new Runnable() {
    @Override public void run() {
      if (!running) return;
      if (!awaiting) {
        int el = (int) Math.max(0L, SystemClock.elapsedRealtime() - startMs);
        tvTimer.setText(Ui.seconds(el));
        tvTimer.setTextColor(Ui.tierColor(MainActivity.this, el));
      }
      ui.postDelayed(this, 40L);
    }
  };

  @Override protected void onCreate(Bundle state) {
    EdgeToEdge.enable(this);
    super.onCreate(state);
    if (Ui.hasGoogleSans()) getTheme().applyStyle(R.style.ThemeOverlay_App_GoogleSans, true);
    setContentView(R.layout.activity_main);

    prefs = getSharedPreferences("piano_reflex_prefs", MODE_PRIVATE);
    lettersOnly = prefs.getBoolean("lettersOnly", true);
    soundOn = prefs.getBoolean("soundOn", true);
    voiceOn = prefs.getBoolean("voiceOn", false);
    weakSpots = prefs.getBoolean("weakSpots", false);
    showLabels = prefs.getBoolean("showLabels", false);
    hapticsOn = prefs.getBoolean("hapticsOn", true);
    handFilter = prefs.getInt("handFilter", 0);
    statsLetters = lettersOnly;
    curRight = handFilter != 2;

    historyFile = new File(getFilesDir(), "history.csv");
    history = StatsStore.load(historyFile);
    if (prefs.contains("reps")) {
      StatsStore.merge(history, TrainerAudioStore.loadLegacy(prefs));
      if (StatsStore.saveAll(historyFile, history)) prefs.edit().remove("reps").apply();
    }

    colorPrimary = Ui.attr(this, androidx.appcompat.R.attr.colorPrimary);
    colorOnPrimary = Ui.attr(this, com.google.android.material.R.attr.colorOnPrimary);
    colorTertiary = Ui.attr(this, com.google.android.material.R.attr.colorTertiary);
    colorOnTertiary = Ui.attr(this, com.google.android.material.R.attr.colorOnTertiary);
    colorOnSurfaceVariant = Ui.attr(this, com.google.android.material.R.attr.colorOnSurfaceVariant);

    bindViews();
    setUpInsets();
    setUpPractice();
    setUpProgress();
    setUpSettings();
    setUpNavigation(state == null ? R.id.nav_practice : state.getInt(STATE_PAGE, R.id.nav_practice));

    applyMode();
    showCard();
    showIdleTimer();
    setIdleHint();
    updateStats();
    updateSession();

    midi = new NativeMidiController(this, new NativeMidiController.Listener() {
      @Override public void onDevicesChanged(List<String> names) {
        boolean none = names.isEmpty();
        String joined = String.join(", ", names);
        tvMidi.setText(none ? getString(R.string.midi_none) : getString(R.string.keyboard_connected, joined));
        tvKeyboard.setText(none ? getString(R.string.keyboard_on_screen) : getString(R.string.keyboard_connected, joined));
        tvKeyboard.setTextColor(none ? colorOnSurfaceVariant : colorPrimary);
      }
      @Override public void onNoteOn(int note, int vel, String dev) {
        String name = SEMI_NAMES[((note % 12) + 12) % 12];
        if (name.contains("#")) { tvFeedback.setText(R.string.feedback_black_key); return; }
        onInput(name, -1, false);
      }
    });
    midi.start();
    if (voiceOn) ensureTts();
  }

  private void bindViews() {
    pages = findViewById(R.id.pages);
    pagePractice = findViewById(R.id.pagePractice);
    pageProgress = findViewById(R.id.pageProgress);
    pageSettings = findViewById(R.id.pageSettings);
    nav = findViewById(R.id.nav);
    modeGroup = findViewById(R.id.modeGroup);
    statsModeGroup = findViewById(R.id.statsModeGroup);
    tvHand = findViewById(R.id.tvHand);
    tvTimer = findViewById(R.id.tvTimer);
    tvFinNum = findViewById(R.id.tvFinNum);
    tvFinName = findViewById(R.id.tvFinName);
    tvFeedback = findViewById(R.id.tvFeedback);
    tvKeyboard = findViewById(R.id.tvKeyboard);
    fingerCol = findViewById(R.id.fingerCol);
    promptArrow = findViewById(R.id.promptArrow);
    badge = findViewById(R.id.badge);
    handsView = findViewById(R.id.handsView);
    piano = findViewById(R.id.piano);
    btnStart = findViewById(R.id.btnStart);
    btnPlayed = findViewById(R.id.btnPlayed);
    btnSkip = findViewById(R.id.btnSkip);
    sessLastValue = tile(R.id.sessLast, R.string.session_last);
    sessAvgValue = tile(R.id.sessAvg, R.string.session_avg);
    sessStreakValue = tile(R.id.sessStreak, R.string.session_streak);
    kpiLast = tile(R.id.kpiLast, R.string.kpi_last);
    kpiAvg = tile(R.id.kpiAvg, R.string.kpi_avg);
    kpiHunting = tile(R.id.kpiHunting, R.string.kpi_hunting);
    kpiAccuracy = tile(R.id.kpiAccuracy, R.string.kpi_accuracy);
    tvByFinger = findViewById(R.id.tvByFinger);
    tvRecentNote = findViewById(R.id.tvRecentNote);
    tvDaysSummary = findViewById(R.id.tvDaysSummary);
    trendRecent = findViewById(R.id.trendRecent);
    trendDays = findViewById(R.id.trendDays);
    rowKeys = findViewById(R.id.rowKeys);
    rowFingers = findViewById(R.id.rowFingers);
    dayRows = findViewById(R.id.dayRows);
  }

  private TextView tile(int id, int label) {
    View t = findViewById(id);
    ((TextView) t.findViewById(R.id.tileLabel)).setText(label);
    return t.findViewById(R.id.tileValue);
  }

  /** Draws behind the system bars, keeps content clear of them, and centres it on wide screens. */
  private void setUpInsets() {
    ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root), (v, wi) -> {
      Insets in = wi.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
      pages.setPadding(in.left, in.top, in.right, 0);
      return wi;
    });
    final int margin = getResources().getDimensionPixelSize(R.dimen.screen_margin);
    final int maxWidth = getResources().getDimensionPixelSize(R.dimen.content_max_width);
    pages.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      if (r - l == or - ol) return;
      int inner = r - l - v.getPaddingLeft() - v.getPaddingRight();
      int side = Math.max(margin, (inner - maxWidth) / 2);
      v.post(() -> {
        for (View page : new View[]{pagePractice, pageProgress, pageSettings}) {
          View content = ((ViewGroup) page).getChildAt(0);
          content.setPadding(side, content.getPaddingTop(), side, content.getPaddingBottom());
        }
      });
    });
  }

  private void setUpNavigation(int startPage) {
    getOnBackPressedDispatcher().addCallback(this, backToPractice);
    nav.setOnItemSelectedListener(item -> {
      int id = item.getItemId();
      pagePractice.setVisibility(id == R.id.nav_practice ? View.VISIBLE : View.GONE);
      pageProgress.setVisibility(id == R.id.nav_progress ? View.VISIBLE : View.GONE);
      pageSettings.setVisibility(id == R.id.nav_settings ? View.VISIBLE : View.GONE);
      backToPractice.setEnabled(id != R.id.nav_practice);
      if (id != R.id.nav_practice && running) stop();
      return true;
    });
    nav.setSelectedItemId(startPage);
  }

  @Override protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    out.putInt(STATE_PAGE, nav.getSelectedItemId());
  }

  // ---------------------------------------------------------------- Practice

  private void setUpPractice() {
    modeGroup.check(lettersOnly ? R.id.modeLetters : R.id.modeFinger);
    modeGroup.addOnButtonCheckedListener((g, id, checked) -> {
      if (checked && (id == R.id.modeLetters) != lettersOnly) setMode(id == R.id.modeLetters);
    });
    btnStart.setOnClickListener(v -> { if (running) stop(); else start(); });
    btnPlayed.setOnClickListener(v -> onInput(curNote, -1, false));
    btnSkip.setOnClickListener(v -> nextCard());
    piano.setShowLabels(showLabels);
    piano.setListener(new PianoView.Listener() {
      @Override public void onWhiteKey(String note) { onInput(note, piano.consumeLastTouched(), true); }
      @Override public void onBlackKey() { tvFeedback.setText(R.string.feedback_black_key); }
    });
    SpringForce bouncy = new SpringForce(1f).setDampingRatio(0.45f).setStiffness(380f);
    badgeScaleX = new SpringAnimation(badge, DynamicAnimation.SCALE_X).setSpring(bouncy);
    badgeScaleY = new SpringAnimation(badge, DynamicAnimation.SCALE_Y).setSpring(bouncy);
    badgeShake = new SpringAnimation(badge, DynamicAnimation.TRANSLATION_X)
        .setSpring(new SpringForce(0f).setDampingRatio(0.25f).setStiffness(900f));
    styleStartButton();
  }

  private void setMode(boolean letters) {
    lettersOnly = letters;
    prefs.edit().putBoolean("lettersOnly", letters).apply();
    statsLetters = letters;
    statsModeGroup.check(letters ? R.id.statsLetters : R.id.statsFinger);
    applyMode();
    updateStats();
    if (running) nextCard(); else { showCard(); setIdleHint(); }
  }

  private void applyMode() {
    int vis = lettersOnly ? View.GONE : View.VISIBLE;
    tvHand.setVisibility(vis);
    fingerCol.setVisibility(vis);
    promptArrow.setVisibility(vis);
    handsView.setVisibility(vis);
    int size = Math.round(Ui.dp(this, lettersOnly ? 184 : 124));
    ViewGroup.LayoutParams lp = badge.getLayoutParams();
    lp.width = size; lp.height = size;
    badge.setLayoutParams(lp);
  }

  private void start() {
    running = true;
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    styleStartButton();
    nextCard();
    ui.removeCallbacks(tick);
    ui.post(tick);
  }

  private void stop() {
    running = false; awaiting = false;
    ui.removeCallbacks(tick);
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    styleStartButton();
    showIdleTimer();
    setIdleHint();
  }

  private void styleStartButton() {
    btnStart.setText(running ? R.string.stop : R.string.start);
    btnStart.setIconResource(running ? R.drawable.ic_stop : R.drawable.ic_play);
    int bg = running ? Ui.attr(this, com.google.android.material.R.attr.colorSecondaryContainer) : colorPrimary;
    int fg = running ? Ui.attr(this, com.google.android.material.R.attr.colorOnSecondaryContainer) : colorOnPrimary;
    btnStart.setBackgroundTintList(ColorStateList.valueOf(bg));
    btnStart.setTextColor(fg);
    btnStart.setIconTint(ColorStateList.valueOf(fg));
    btnPlayed.setEnabled(running);
    btnSkip.setEnabled(running);
  }

  private void showIdleTimer() {
    tvTimer.setText(Ui.seconds(0));
    tvTimer.setTextColor(Ui.withAlpha(colorOnSurfaceVariant, 0x80));
  }

  private void setIdleHint() {
    tvFeedback.setText(lettersOnly ? R.string.hint_idle_letters : R.string.hint_idle_finger);
  }

  private void nextCard() {
    awaiting = false;
    boolean right = handFilter == 1 || (handFilter == 0 && rng.nextBoolean());
    int finger = 1 + rng.nextInt(5);
    String note = pickNote();
    if ((lettersOnly || (right == curRight && finger == curFinger)) && note.equals(curNote)) {
      note = WHITE[(idxOf(note) + 1 + rng.nextInt(6)) % 7];
    }
    curRight = right; curFinger = finger; curNote = note;
    startMs = SystemClock.elapsedRealtime();
    showCard();
    if (running) {
      tvFeedback.setText(lettersOnly
          ? getString(R.string.hint_running_letters, curNote)
          : getString(R.string.hint_running_finger, getString(curRight ? R.string.hand_right_title : R.string.hand_left_title), curFinger, curNote));
      ObjectAnimator turn = ObjectAnimator.ofFloat(badge, "shapeRotation", badge.getShapeRotation(), badge.getShapeRotation() + 40f);
      turn.setDuration(420L);
      turn.setInterpolator(new OvershootInterpolator(2.2f));
      turn.start();
      pop(0.86f);
    }
    speak();
  }

  private String pickNote() {
    if (!weakSpots || recent.isEmpty()) return WHITE[rng.nextInt(7)];
    double[] w = new double[7];
    double total = 0;
    for (int i = 0; i < 7; i++) {
      int avg = TrainerAudioStore.avgNote(recent, WHITE[i]);
      w[i] = (avg == 0 || avg > 2200) ? 3.2 : 1.0;
      total += w[i];
    }
    double r = rng.nextDouble() * total;
    for (int i = 0; i < 7; i++) { r -= w[i]; if (r <= 0) return WHITE[i]; }
    return WHITE[0];
  }

  private void showCard() {
    int accent = lettersOnly || curRight ? colorPrimary : colorTertiary;
    int onAccent = lettersOnly || curRight ? colorOnPrimary : colorOnTertiary;
    badge.setLabel(curNote);
    badge.setColors(accent, onAccent);
    String hand = getString(curRight ? R.string.hand_right : R.string.hand_left);
    badge.setContentDescription(lettersOnly
        ? getString(R.string.prompt_description_letters, curNote)
        : getString(R.string.prompt_description_finger, hand, curFinger, curNote));
    tvHand.setText(hand);
    tvHand.setTextColor(Ui.attr(this, curRight
        ? com.google.android.material.R.attr.colorOnPrimaryContainer
        : com.google.android.material.R.attr.colorOnTertiaryContainer));
    GradientDrawable pill = new GradientDrawable();
    pill.setCornerRadius(Ui.dp(this, 100));
    pill.setColor(Ui.attr(this, curRight
        ? com.google.android.material.R.attr.colorPrimaryContainer
        : com.google.android.material.R.attr.colorTertiaryContainer));
    tvHand.setBackground(pill);
    tvFinNum.setText(String.valueOf(curFinger));
    tvFinNum.setTextColor(accent);
    tvFinName.setText(getResources().getStringArray(R.array.finger_names)[curFinger - 1]);
    handsView.setActive(curRight, curFinger);
  }

  /** @param keyIndex on-screen key that was tapped, or -1 for a hardware keyboard or the "I played it" button. */
  private void onInput(String note, int keyIndex, boolean synth) {
    int semi = SEMI[idxOf(note)];
    if (!running) {
      if (synth && soundOn) TrainerAudioStore.playTone(60 + semi, false);
      piano.flash(note, keyIndex, true);
      tvFeedback.setText(getString(R.string.feedback_free_play, note));
      return;
    }
    if (awaiting) return;
    int el = (int) Math.max(80L, SystemClock.elapsedRealtime() - startMs);
    boolean ok = note.equals(curNote);
    piano.flash(note, keyIndex, ok);
    record(ok, el);
    buzz(ok);
    if (ok) {
      if (synth && soundOn) TrainerAudioStore.playTone(60 + semi, false);
      awaiting = true;
      sessCount++; sessSum += el; sessStreak++; sessLast = el;
      tvTimer.setText(Ui.seconds(el));
      tvTimer.setTextColor(Ui.tierColor(this, el));
      tvFeedback.setText(getString(R.string.feedback_correct, getString(Ui.tierLabel(el)), Ui.seconds(el)));
      pop(1.14f);
      ui.postDelayed(() -> { if (running) nextCard(); }, 460L);
    } else {
      if (soundOn) TrainerAudioStore.playTone(48 + semi, true);
      sessStreak = 0;
      tvFeedback.setText(lettersOnly
          ? getString(R.string.feedback_wrong_letters, note, curNote)
          : getString(R.string.feedback_wrong_finger, note, curNote, getString(curRight ? R.string.hand_right_word : R.string.hand_left_word), curFinger));
      badgeShake.setStartValue(Ui.dp(this, 14)).start();
    }
    updateSession();
  }

  private void pop(float from) {
    badgeScaleX.setStartValue(from).start();
    badgeScaleY.setStartValue(from).start();
  }

  private void buzz(boolean ok) {
    if (!hapticsOn) return;
    int effect = Build.VERSION.SDK_INT >= 30
        ? (ok ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.REJECT)
        : (ok ? HapticFeedbackConstants.KEYBOARD_TAP : HapticFeedbackConstants.LONG_PRESS);
    badge.performHapticFeedback(effect);
  }

  private void record(boolean ok, int el) {
    Rep r = new Rep(System.currentTimeMillis(), curRight, lettersOnly ? 0 : curFinger, curNote, el, ok);
    history.add(r);
    if (!StatsStore.append(historyFile, r)) StatsStore.saveAll(historyFile, history);
    updateStats();
  }

  private void updateSession() {
    if (sessLast < 0) {
      sessLastValue.setText(R.string.dash);
      sessAvgValue.setText(R.string.dash);
    } else {
      sessLastValue.setText(Ui.seconds(sessLast));
      sessLastValue.setTextColor(Ui.tierColor(this, sessLast));
      sessAvgValue.setText(Ui.seconds((int) (sessSum / sessCount)));
    }
    sessStreakValue.setText(String.format(Locale.getDefault(), "%d", sessStreak));
  }

  // ---------------------------------------------------------------- Progress

  private void setUpProgress() {
    statsModeGroup.check(statsLetters ? R.id.statsLetters : R.id.statsFinger);
    statsModeGroup.addOnButtonCheckedListener((g, id, checked) -> {
      if (checked && (id == R.id.statsLetters) != statsLetters) { statsLetters = id == R.id.statsLetters; renderProgress(); }
    });
    trendRecent.setEmptyText(getString(R.string.recent_empty));
    trendDays.setEmptyText(getString(R.string.days_empty));
    LayoutInflater inf = getLayoutInflater();
    int gap = getResources().getDimensionPixelSize(R.dimen.space_xs);
    for (int i = 0; i < 7; i++) keyCells[i] = addCell(inf, rowKeys, WHITE[i], i == 6 ? 0 : gap);
    for (int i = 0; i < 5; i++) fingerCells[i] = addCell(inf, rowFingers, String.valueOf(i + 1), i == 4 ? 0 : gap);
    findViewById(R.id.btnSave).setOnClickListener(v -> saveCopy());
    findViewById(R.id.btnShare).setOnClickListener(v -> shareFile());
    findViewById(R.id.btnImport).setOnClickListener(v -> {
      try { importLauncher.launch(new String[]{"*/*"}); } catch (ActivityNotFoundException e) { snack(getString(R.string.data_no_app)); }
    });
    findViewById(R.id.btnCopy).setOnClickListener(v -> copySummary());
    findViewById(R.id.btnDelete).setOnClickListener(v -> confirmDelete());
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
    bg.setCornerRadius(Ui.dp(this, 14));
    bg.setColor(avgMs == 0
        ? Ui.attr(this, com.google.android.material.R.attr.colorSurfaceContainer)
        : ContextCompat.getColor(this, Ui.tierContainer(avgMs)));
    cell.setBackground(bg);
    ((TextView) cell.findViewById(R.id.cellValue)).setText(avgMs == 0 ? getString(R.string.dash) : Ui.secondsShort(avgMs));
  }

  private void updateStats() {
    List<Rep> mine = StatsStore.forMode(history, lettersOnly);
    recent = new ArrayList<>(mine.subList(Math.max(0, mine.size() - RECENT), mine.size()));
    renderProgress();
  }

  private void renderProgress() {
    List<Rep> mine = StatsStore.forMode(history, statsLetters);
    List<Rep> latest = mine.subList(Math.max(0, mine.size() - RECENT), mine.size());
    List<Integer> ms = new ArrayList<>();
    for (Rep r : latest) if (r.correct) ms.add(r.ms);

    int onSurface = Ui.attr(this, com.google.android.material.R.attr.colorOnSurface);
    if (ms.isEmpty()) {
      kpiLast.setText(R.string.dash); kpiLast.setTextColor(onSurface);
      kpiAvg.setText(R.string.dash);
      kpiHunting.setText(R.string.dash);
    } else {
      int last = ms.get(ms.size() - 1);
      kpiLast.setText(Ui.seconds(last));
      kpiLast.setTextColor(Ui.tierColor(this, last));
      int n10 = Math.min(10, ms.size()), n20 = Math.min(20, ms.size()), hunting = 0;
      long sum = 0;
      for (int i = ms.size() - n10; i < ms.size(); i++) sum += ms.get(i);
      for (int i = ms.size() - n20; i < ms.size(); i++) if (ms.get(i) > Ui.SLOW_MS) hunting++;
      kpiAvg.setText(Ui.seconds((int) (sum / n10)));
      kpiHunting.setText(String.format(Locale.getDefault(), "%d%%", hunting * 100 / n20));
    }
    kpiAccuracy.setText(latest.isEmpty() ? getString(R.string.dash) : String.format(Locale.getDefault(), "%d%%", ms.size() * 100 / latest.size()));
    trendRecent.setValues(new ArrayList<>(ms.subList(Math.max(0, ms.size() - 25), ms.size())));

    for (int i = 0; i < 7; i++) setCell(keyCells[i], TrainerAudioStore.avgNote(latest, WHITE[i]));
    for (int f = 1; f <= 5; f++) setCell(fingerCells[f - 1], TrainerAudioStore.avgFinger(latest, f));
    tvByFinger.setVisibility(statsLetters ? View.GONE : View.VISIBLE);
    rowFingers.setVisibility(statsLetters ? View.GONE : View.VISIBLE);
    tvRecentNote.setText(getString(R.string.recent_note, RECENT));

    List<StatsStore.Day> days = StatsStore.days(mine);
    tvDaysSummary.setText(days.isEmpty()
        ? getString(R.string.days_none)
        : getResources().getQuantityString(R.plurals.days_summary, days.size(), mine.size(), days.size()));
    List<Integer> dayAvg = new ArrayList<>();
    for (int i = Math.max(0, days.size() - 30); i < days.size(); i++) if (days.get(i).correct > 0) dayAvg.add(days.get(i).avgMs());
    trendDays.setValues(dayAvg);

    dayRows.removeAllViews();
    LayoutInflater inf = getLayoutInflater();
    for (int i = days.size() - 1; i >= Math.max(0, days.size() - 7); i--) {
      StatsStore.Day d = days.get(i);
      View row = inf.inflate(R.layout.row_day, dayRows, false);
      ((TextView) row.findViewById(R.id.dayDate)).setText(dayLabel(d.date));
      ((TextView) row.findViewById(R.id.dayDetail)).setText(getResources().getQuantityString(R.plurals.day_row_detail, d.reps, d.reps, d.accuracy()));
      TextView avg = row.findViewById(R.id.dayAvg);
      if (d.correct == 0) { avg.setText(R.string.dash); avg.setTextColor(colorOnSurfaceVariant); }
      else { avg.setText(Ui.seconds(d.avgMs())); avg.setTextColor(Ui.tierColor(this, d.avgMs())); }
      dayRows.addView(row);
    }
  }

  private String dayLabel(String isoDay) {
    SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
    long now = System.currentTimeMillis();
    if (isoDay.equals(iso.format(new Date(now)))) return getString(R.string.day_today);
    if (isoDay.equals(iso.format(new Date(now - 86400000L)))) return getString(R.string.day_yesterday);
    try {
      Date d = iso.parse(isoDay);
      return d == null ? isoDay : new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(d);
    } catch (ParseException e) {
      return isoDay;
    }
  }

  // ---------------------------------------------------------------- Back up and share

  private String exportName() {
    return "piano-reflex-stats-" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()) + ".csv";
  }

  private void snack(String msg) { Snackbar.make(pages, msg, Snackbar.LENGTH_LONG).show(); }

  private void saveCopy() {
    if (history.isEmpty()) { snack(getString(R.string.data_nothing)); return; }
    try { saveLauncher.launch(exportName()); } catch (ActivityNotFoundException e) { snack(getString(R.string.data_no_app)); }
  }

  private void writeCopyTo(Uri uri) {
    if (uri == null) return;
    final List<Rep> snapshot = new ArrayList<>(history);
    io.execute(() -> {
      String msg;
      try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
        StatsStore.write(out, snapshot);
        msg = getResources().getQuantityString(R.plurals.data_saved, snapshot.size(), snapshot.size());
      } catch (Exception e) {
        msg = getString(R.string.data_save_failed);
      }
      final String m = msg;
      ui.post(() -> snack(m));
    });
  }

  private void importFrom(Uri uri) {
    if (uri == null) return;
    io.execute(() -> {
      List<Rep> read = null;
      try (InputStream in = getContentResolver().openInputStream(uri)) { read = StatsStore.read(in); } catch (Exception ignored) {}
      final List<Rep> got = read;
      ui.post(() -> {
        if (got == null) { snack(getString(R.string.data_read_failed)); return; }
        if (got.isEmpty()) { snack(getString(R.string.data_import_empty)); return; }
        int added = StatsStore.merge(history, got);
        if (added > 0) StatsStore.saveAll(historyFile, history);
        updateStats();
        snack(getResources().getQuantityString(R.plurals.data_imported, added, added, got.size() - added));
      });
    });
  }

  /** Shares the full history as a CSV attachment, so Drive, email and AI apps all receive a real file. */
  private void shareFile() {
    if (history.isEmpty()) { snack(getString(R.string.data_nothing)); return; }
    final List<Rep> snapshot = new ArrayList<>(history);
    io.execute(() -> {
      File dir = new File(getCacheDir(), "shared");
      File f = new File(dir, exportName());
      boolean ok = dir.isDirectory() || dir.mkdirs();
      if (ok) {
        try (OutputStream out = new FileOutputStream(f)) { StatsStore.write(out, snapshot); } catch (Exception e) { ok = false; }
      }
      final boolean written = ok;
      ui.post(() -> {
        if (!written || isFinishing() || isDestroyed()) { if (!written) snack(getString(R.string.data_save_failed)); return; }
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
        new ShareCompat.IntentBuilder(this)
            .setType("text/csv")
            .setStream(uri)
            .setSubject(getString(R.string.share_subject))
            .setChooserTitle(R.string.data_share)
            .startChooser();
      });
    });
  }

  private void copySummary() {
    if (history.isEmpty()) { snack(getString(R.string.data_nothing)); return; }
    ClipboardManager cm = getSystemService(ClipboardManager.class);
    if (cm == null) return;
    cm.setPrimaryClip(ClipData.newPlainText(getString(R.string.share_subject), StatsStore.shareText(history, 500)));
    // Android 13 and later show their own confirmation when something is copied.
    if (Build.VERSION.SDK_INT < 33) snack(getString(R.string.data_copied));
  }

  private void confirmDelete() {
    if (history.isEmpty()) { snack(getString(R.string.data_nothing)); return; }
    new MaterialAlertDialogBuilder(this)
        .setTitle(R.string.delete_title)
        .setMessage(getResources().getQuantityString(R.plurals.delete_body, history.size(), history.size()))
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.delete_confirm, (d, w) -> {
          history.clear();
          StatsStore.saveAll(historyFile, history);
          updateStats();
          snack(getString(R.string.data_deleted));
        })
        .show();
  }

  // ---------------------------------------------------------------- Settings

  private void setUpSettings() {
    LayoutInflater inf = getLayoutInflater();
    LinearLayout practice = findViewById(R.id.groupPractice);
    View hands = inf.inflate(R.layout.row_hands, practice, false);
    practice.addView(hands);
    MaterialButtonToggleGroup handsGroup = hands.findViewById(R.id.handsGroup);
    handsGroup.check(handFilter == 1 ? R.id.handsRight : (handFilter == 2 ? R.id.handsLeft : R.id.handsBoth));
    handsGroup.addOnButtonCheckedListener((g, id, checked) -> {
      if (!checked) return;
      handFilter = id == R.id.handsRight ? 1 : (id == R.id.handsLeft ? 2 : 0);
      prefs.edit().putInt("handFilter", handFilter).apply();
    });
    addSwitch(inf, practice, R.string.pref_weak, R.string.pref_weak_summary, weakSpots, on -> { weakSpots = on; save("weakSpots", on); });
    addSwitch(inf, practice, R.string.pref_labels, R.string.pref_labels_summary, showLabels, on -> {
      showLabels = on; save("showLabels", on); piano.setShowLabels(on);
    });
    shapeGroup(practice);

    LinearLayout feedback = findViewById(R.id.groupFeedback);
    addSwitch(inf, feedback, R.string.pref_sound, R.string.pref_sound_summary, soundOn, on -> { soundOn = on; save("soundOn", on); });
    addSwitch(inf, feedback, R.string.pref_voice, R.string.pref_voice_summary, voiceOn, on -> {
      voiceOn = on; save("voiceOn", on);
      if (on) { ensureTts(); speak(); }
    });
    addSwitch(inf, feedback, R.string.pref_haptics, R.string.pref_haptics_summary, hapticsOn, on -> {
      hapticsOn = on; save("hapticsOn", on);
      if (on) buzz(true);
    });
    shapeGroup(feedback);

    LinearLayout keyboard = findViewById(R.id.groupKeyboard);
    View midiRow = inf.inflate(R.layout.row_midi, keyboard, false);
    keyboard.addView(midiRow);
    tvMidi = midiRow.findViewById(R.id.tvMidi);
    midiRow.findViewById(R.id.btnRescan).setOnClickListener(v -> { if (midi != null) midi.rescan(); });
    shapeGroup(keyboard);

    String version = "";
    try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) {}
    ((TextView) findViewById(R.id.tvVersion)).setText(getString(R.string.version_line, version));
  }

  private interface Toggle { void set(boolean on); }

  private void save(String key, boolean value) { prefs.edit().putBoolean(key, value).apply(); }

  private void addSwitch(LayoutInflater inf, LinearLayout group, int title, int summary, boolean checked, Toggle onChange) {
    View row = inf.inflate(R.layout.row_switch, group, false);
    ((TextView) row.findViewById(R.id.rowTitle)).setText(title);
    ((TextView) row.findViewById(R.id.rowSummary)).setText(summary);
    MaterialSwitch sw = row.findViewById(R.id.rowSwitch);
    sw.setChecked(checked);
    row.setClickable(true);
    row.setFocusable(true);
    row.setOnClickListener(v -> { sw.toggle(); onChange.set(sw.isChecked()); });
    // The whole row is the control, so it reports itself to TalkBack as the switch.
    row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
      @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(host, info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(sw.isChecked());
      }
    });
    group.addView(row);
  }

  /** Gives a settings group the segmented look: large outer corners, small inner ones, hairline gaps. */
  private void shapeGroup(LinearLayout group) {
    float outer = getResources().getDimension(R.dimen.group_corner_outer), inner = getResources().getDimension(R.dimen.group_corner_inner);
    int gap = getResources().getDimensionPixelSize(R.dimen.group_gap);
    int fill = Ui.attr(this, com.google.android.material.R.attr.colorSurfaceBright);
    ColorStateList ripple = ColorStateList.valueOf(Ui.withAlpha(Ui.attr(this, com.google.android.material.R.attr.colorOnSurface), 0x1F));
    int n = group.getChildCount();
    for (int i = 0; i < n; i++) {
      View row = group.getChildAt(i);
      float top = i == 0 ? outer : inner, bottom = i == n - 1 ? outer : inner;
      float[] radii = {top, top, top, top, bottom, bottom, bottom, bottom};
      GradientDrawable shape = new GradientDrawable();
      shape.setColor(fill);
      shape.setCornerRadii(radii);
      GradientDrawable mask = new GradientDrawable();
      mask.setColor(0xFFFFFFFF);
      mask.setCornerRadii(radii);
      row.setBackground(new RippleDrawable(ripple, shape, mask));
      if (i > 0) ((LinearLayout.LayoutParams) row.getLayoutParams()).topMargin = gap;
    }
  }

  // ---------------------------------------------------------------- Voice

  private void ensureTts() {
    if (tts == null) tts = new TextToSpeech(getApplicationContext(), this);
  }

  private void speak() {
    if (!voiceOn || !ttsOk || tts == null) return;
    String text = lettersOnly ? curNote : getString(curRight ? R.string.hand_right_title : R.string.hand_left_title) + " " + curFinger + ", " + curNote;
    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "prompt");
  }

  @Override public void onInit(int status) {
    if (status == TextToSpeech.SUCCESS && tts != null) {
      tts.setLanguage(Locale.US);
      tts.setSpeechRate(1.1f);
      ttsOk = true;
    }
  }

  @Override protected void onStop() {
    if (running) stop();
    super.onStop();
  }

  @Override protected void onDestroy() {
    ui.removeCallbacksAndMessages(null);
    if (midi != null) midi.close();
    if (tts != null) { tts.stop(); tts.shutdown(); }
    io.shutdown();
    super.onDestroy();
  }

  private int idxOf(String n) {
    for (int i = 0; i < 7; i++) if (WHITE[i].equals(n)) return i;
    return 0;
  }
}
