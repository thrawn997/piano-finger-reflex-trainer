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
import com.google.android.material.navigationrail.NavigationRailView;
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter;
import androidx.window.layout.DisplayFeature;
import androidx.window.layout.FoldingFeature;
import androidx.window.layout.WindowInfoTracker;
import androidx.window.layout.WindowLayoutInfo;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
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
  private static final String[] SEMI_NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
  /** How many of the latest presses feed the "current form" figures, so old slow presses stop dragging them down. */
  private static final int RECENT = 150;
  private static final String STATE_PAGE = "page";

  // Settings (persisted)
  private int metronome;
  private boolean lettersOnly, bothHands, runs, blackKeys, soundOn, voiceOn, weakSpots, showLabels, hapticsOn;
  private final SynthEngine audio = new SynthEngine();
  private int handFilter;
  /** Keys per round; 0 means practise until Stop, negative means a timed sprint of -roundLength seconds. */
  static final int SPRINT_60 = -60;
  private int roundLength;
  private int dailyGoal;

  // Practice state
  private boolean running = false, awaiting = false, curRight = true;
  private int curFinger = 2;
  private String curNote = "F";
  private long startMs = 0L;
  private long sprintEndMs = 0L;
  private int sprintShownSec = 0;
  private boolean sprintNewBest = false;
  /** Hands together: the first key of the pair that is down, and when it landed. */
  private static final int NO_KEY = Integer.MIN_VALUE;
  private int firstKey = NO_KEY;
  private long firstAt = 0L;
  /** Runs: five white keys out and back. How far each note is from the first, and the finger that plays it. */
  private static final int[] RUN_OFFSET = {0, 1, 2, 3, 4, 3, 2, 1, 0}, RUN_FINGER = {1, 2, 3, 4, 5, 4, 3, 2, 1};
  private int runStep = 0, runFirstKey = NO_KEY;
  private final long[] runTimes = new long[RUN_OFFSET.length];

  // Current round
  /** The figures of the round being played. */
  private final RoundTally round = new RoundTally();
  /** Whether the right key played with the hand or finger that was not asked for has to be played again. Settings. */
  private boolean repeatAsAsked = true;
  /** A right key not scored yet: the glasses say which hand and finger played it a third of a second after the note. */
  private Press held;
  /** Set while a note that is to wait for the finger check is being handled, to its number; 0 otherwise. */
  private int holdNumber, holds;
  /** How many right keys of the prompt showing were turned down for the hand or finger that played them. */
  private int turnedDown;
  private static final int AS_ASKED = 0, WRONG_HAND = 1, WRONG_FINGER = 2;
  /** After this many right keys turned down on one prompt, the next is taken as played: by then it may be the glasses. */
  static final int TURN_DOWN_MAX = 3;
  /** How long a right key waits for the finger check before it is scored without it. */
  private static final long HELD_MS = 800L;
  /** How starting the voice went, for the log; null until the device has answered. */
  private String ttsStatus;
  /** The last finished round as a headline and a line beneath, for the card above a real piano's keys. */
  private String[] roundLine;
  private boolean showingSummary = false;
  /** Where the average of the last round is kept, for each way of practising. */
  private static final String[] LAST_ROUND = {"lastRoundLetters", "lastRoundFinger", "lastRoundBoth", "lastRoundRuns", "lastRoundBlack"};

  private List<Rep> history = new ArrayList<>();
  private List<Rep> recent = new ArrayList<>();
  private int statsMode;
  private File historyFile;
  private SharedPreferences prefs;
  private static final String PREF_LOG_COPY = "logCopy", PREF_LOG_COPY_NAME = "logCopyName";
  private static final String PREF_LOG_UPDATED = "logCopyUpdated";
  private static final String PREF_STATS_COPY = "statsCopy", PREF_STATS_COPY_NAME = "statsCopyName";
  private static final String PREF_STATS_UPDATED = "statsCopyUpdated";
  private static final String PREF_STATS_SYNC_COUNT = "statsCopyCount", PREF_STATS_SYNC_TS = "statsCopyTs";
  // Keep provider writes ordered across activity recreation, away from the executor that saves practice history.
  private static final ExecutorService logCopies = Executors.newSingleThreadExecutor();
  private static final ExecutorService statsCopies = Executors.newSingleThreadExecutor();
  private static final int LOG_COPY_FLAGS = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
  private static final int LOG_CLIP_CHARS = 150000;
  private TextView tvDiag, tvFingerCheck, tvStatsSync;
  private boolean handsResumed;
  private MaterialButton btnDiagSave, btnStatsSync, btnStatsSyncNow;
  private String keyboardsLogged;

  private final Random rng = new Random();
  /** What the saved presses say of each hand, finger and key in the way of practising it was made for. */
  private PromptPicker picker;
  private int pickerMode = -1;
  private PromptPicker.Pick lastPick;
  /** The prompt that is up has already been missed once: it was not played right at the first try. */
  private boolean promptMissed;
  private long lastPressAt;
  /** A wrong key this soon after another key is a neighbour brushed in passing, and no answer to anything. */
  private static final long BRUSHED_MS = 200L;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  /** Practice results are written to their file here, one after another in the order they happened. */
  private final ExecutorService statsWriter = Executors.newSingleThreadExecutor();
  private NativeMidiController midi;
  /** Experimental finger recorder for XR glasses; does nothing until it is started from Settings. */
  private HandTracker hands;
  private SpatialStudio studio;
  /** The Settings switch for remembering the keyboard, which the studio switches off itself where the device will not have it. */
  private MaterialSwitch rememberKeysSwitch;
  private MaterialSwitch headLeanSwitch;
  private MaterialSwitch masteryGlowSwitch;
  private boolean studioActive, studioMidiConnected;
  private TextView tvHands;
  private com.google.android.material.button.MaterialButton btnHands;
  private TextToSpeech tts;
  private boolean ttsOk = false;

  private View root, pages, pagePractice, pageProgress, pageSettings;
  private BottomNavigationView nav;
  private NavigationRailView rail;
  private int currentPage;
  private boolean navSyncing;

  // Adaptive layout: which arrangement the Practice screen is in right now (see adapt()).
  private LinearLayout practiceContent, tileStrip, buttonRow, wideTop, wideSide;
  private View heroCard, pianoCard;
  private final java.util.Map<View, ViewGroup.LayoutParams> compactParams = new java.util.HashMap<>();
  private boolean wideNav, twoPane, tabletop, arranged;
  // The device's fold, if the window spans one: where it is (window coordinates) and how it is bent.
  private android.graphics.Rect fold;
  private boolean foldHorizontal, foldHalfOpen;
  /**
   * The system only reports "half opened" once the phone is folded a long way. The hinge sensor lets the
   * tabletop layout start with a gentler bend: it turns on at HINGE_BENT degrees and off again at HINGE_FLAT
   * (180 is fully open), with the gap between the two stopping it flickering at the edge.
   */
  private static final float HINGE_BENT = 160f, HINGE_FLAT = 168f, HINGE_SHUT = 20f;
  private boolean hingeBent;
  private final android.hardware.SensorEventListener hingeListener = new android.hardware.SensorEventListener() {
    @Override public void onSensorChanged(android.hardware.SensorEvent e) {
      float angle = e.values[0];
      boolean bent = hingeBent ? angle < HINGE_FLAT && angle > HINGE_SHUT : angle <= HINGE_BENT && angle > HINGE_SHUT;
      if (bent == hingeBent) return;
      hingeBent = bent;
      if (pages.getHeight() > 0) adapt(root.getWidth(), pages.getHeight() - pages.getPaddingTop() - pages.getPaddingBottom());
    }
    @Override public void onAccuracyChanged(android.hardware.Sensor sensor, int accuracy) {}
  };
  private int tabletopUpper, tabletopKeys;
  private WindowInfoTrackerCallbackAdapter windowInfo;
  private final androidx.core.util.Consumer<WindowLayoutInfo> onWindowLayout = this::onWindowLayout;
  /** How much the phone layout has been tightened to fit a short window: 0 not at all, 2 the most. */
  private int tight;
  private Insets bars = Insets.NONE;
  private MaterialButtonToggleGroup modeGroup, statsModeGroup, roundChoices, handsChoices;
  private TextView tvHand, tvTimer, tvFinNum, tvFinName, tvFeedback, tvKeyboard, tvMidi, tvMidiLog;
  private View fingerCol, promptArrow;
  private PromptBadgeView badge;
  private HandsView handsView;
  private PianoView piano;
  private MaterialButton btnStart, btnPlayed, btnSkip;
  private TextView tvRound, todayValue, streakValue;
  private View promptContent, summaryContent;
  private LinearProgressIndicator roundBar;
  private MomentumView momentumView;
  private BurstView burst;
  private TextView kpiStreak, kpiStreakNote, kpiToday, kpiTodayNote, kpiWeek, kpiWeekNote;
  private LinearLayout masteryRows;
  private TextView kpiGap, kpiGapNote, kpiGapLabel;
  private View handsCard;
  private TextView kpiAccuracy, tvByFinger, tvRecentNote, tvDaysSummary, tvNextPractice, tvWeeklySummary;
  private TrendView trendRecent, trendWeekly, trendDays;
  private LinearLayout rowFingers, dayRows;
  private final View[] masteryCells = new View[StatsStore.BLACK_NOTES.length], fingerCells = new View[5];
  private int colorPrimary, colorOnPrimary, colorTertiary, colorOnTertiary, colorOnSurfaceVariant;
  private SpringAnimation badgeScaleX, badgeScaleY, badgeShake;

  private final OnBackPressedCallback backToPractice = new OnBackPressedCallback(false) {
    @Override public void handleOnBackPressed() { nav.setSelectedItemId(R.id.nav_practice); }
  };

  private final ActivityResultLauncher<String> saveLauncher =
      registerForActivityResult(new ActivityResultContracts.CreateDocument("text/csv"), this::writeCopyTo);
  private final ActivityResultLauncher<String> statsSyncLauncher =
      registerForActivityResult(new ActivityResultContracts.CreateDocument("text/csv"), this::keepStatsIn);
  private final ActivityResultLauncher<String> logLauncher =
      registerForActivityResult(new ActivityResultContracts.CreateDocument("text/plain"), this::keepLogIn);
  private final ActivityResultLauncher<String[]> bluetoothPermission =
      registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), granted -> {
        log("Bluetooth permission " + (BluetoothMidi.granted(this) ? "given" : "refused"));
        if (BluetoothMidi.granted(this)) connectBluetooth();
        else snack(getString(Build.VERSION.SDK_INT >= 31 ? R.string.bt_denied : R.string.bt_denied_location));
      });
  private final ActivityResultLauncher<String[]> importLauncher =
      registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::importFrom);

  private final Runnable tick = new Runnable() {
    @Override public void run() {
      if (!running) return;
      if (isSprint()) {
        int left = studioSprintLeftSeconds();
        if (left != sprintShownSec) {
          sprintShownSec = left;
          updateRoundHeader();
          if (studio != null) studio.updateSprint(left, sprintTotalSec());
        }
        if (SystemClock.elapsedRealtime() >= sprintEndMs) {
          stop();
          return;
        }
      }
      if (!awaiting) {
        int el = (int) Math.max(0L, SystemClock.elapsedRealtime() - startMs);
        tvTimer.setText(Ui.seconds(el));
        tvTimer.setTextColor(Ui.tierColor(MainActivity.this, Progress.paced(el, mode())));
      }
      ui.postDelayed(this, 40L);
    }
  };

  @Override protected void onCreate(Bundle state) {
    EdgeToEdge.enable(this);
    super.onCreate(state);
    if (DiagLog.shared() == null) {
      // One record for the whole app, begun before anything that might be worth reading about later.
      DiagLog.use(new DiagLog(new File(getFilesDir(), "diagnostics.txt"), DiagLog.MAX_LINES));
      DiagLog.catchCrashes();
      logLastExit();
      log("==== app started, version " + versionText() + ", " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + " ====");
    } else {
      log("screen rebuilt");
    }
    hands = new HandTracker(this, msg -> {
      if (tvHands != null) tvHands.setText(msg);
      showHandsButton();
      if (studio != null) studio.onHandsStatus(msg, hands.getRunning());
    });
    if (Ui.hasGoogleSans()) getTheme().applyStyle(R.style.ThemeOverlay_App_GoogleSans, true);
    setContentView(R.layout.activity_main);

    prefs = getSharedPreferences("piano_reflex_prefs", MODE_PRIVATE);
    // Versions before 2.3 only stored whether Letters only was on.
    int savedMode = prefs.getInt("mode", prefs.getBoolean("lettersOnly", true) ? StatsStore.LETTERS : StatsStore.FINGER);
    if (savedMode < 0 || savedMode >= StatsStore.MODES) savedMode = StatsStore.LETTERS;
    setModeFlags(savedMode);
    if (blackKeys) curNote = "F#";
    soundOn = prefs.getBoolean("soundOn", true);
    metronome = prefs.getInt("songMetronome", 1);
    if (metronome < 0 || metronome > 2) metronome = 1;
    voiceOn = prefs.getBoolean("voiceOn", false);
    weakSpots = prefs.getBoolean("weakSpots", true);
    showLabels = prefs.getBoolean("showLabels", false);
    hapticsOn = prefs.getBoolean("hapticsOn", true);
    hands.setLearning(prefs.getBoolean("learnKeys", true));
    repeatAsAsked = prefs.getBoolean("repeatAsAsked", true);
    handFilter = prefs.getInt("handFilter", 0);
    roundLength = prefs.getInt("roundLength", 20);
    dailyGoal = prefs.getInt("dailyGoal", 50);
    statsMode = mode();
    curRight = bothHands || handFilter != 2;

    historyFile = new File(getFilesDir(), "history.csv");
    history = StatsStore.load(historyFile);
    // Hands together added a column; bring an older file up to date before new rows are appended to it.
    if (StatsStore.needsUpgrade(historyFile)) StatsStore.saveAll(historyFile, history);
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
    if (getPackageManager().hasSystemFeature("android.software.xr.api.spatial")) {
      studio = new SpatialStudio(this);
      studio.setLabelsVisible(showLabels);
      studio.connect();
      hands.setHandListener(studio::onHand);
      hands.setOnKeysChanged(() -> { if (studio != null) studio.onKeysChanged(); });
    }
    setUpProgress();
    setUpSettings();
    setUpNavigation(state == null ? R.id.nav_practice : state.getInt(STATE_PAGE, R.id.nav_practice));

    applyMode();
    showCard();
    showIdleTimer();
    setIdleHint();
    updateStats();
    updateRoundHeader();

    midi = new NativeMidiController(this, new NativeMidiController.Listener() {
      @Override public void onDevicesChanged(List<String> names) {
        boolean none = names.isEmpty();
        studioMidiConnected = !none;
        if (studio != null) studio.midiConnectionChanged(!none);
        String joined = String.join(", ", names);
        if (!joined.equals(keyboardsLogged)) { keyboardsLogged = joined; log("keyboards connected now: " + (none ? "none" : joined)); }
        tvMidi.setText(none ? getString(R.string.midi_none) : getString(R.string.keyboard_connected, joined));
        tvKeyboard.setText(none ? getString(R.string.keyboard_on_screen) : getString(R.string.keyboard_connected, joined));
        tvKeyboard.setTextColor(none ? colorOnSurfaceVariant : colorPrimary);
      }
      @Override public void onDetails(String lines) {
        tvMidiLog.setText(getString(R.string.midi_details, lines));
        tvMidiLog.setVisibility(View.VISIBLE);
      }
      @Override public void onNoteOn(int note, int vel, String dev, long at) {
        String name = SEMI_NAMES[((note % 12) + 12) % 12];
        if (studio != null) {
          if (studio.songPress(note, at)) {
            if (note >= 60 && note < 60 + StudioKeys.KEY_COUNT) studio.mirror(note);
            if (hands.getRunning()) hands.heard(note);
            return;
          }
          if (studio.captureGuideNote(note)) return;
          studio.mirror(note);
        }
        if (hands.getRunning() && !(running && !awaiting)) {
          // Not part of a round: nothing to check, but where the keys are can be learnt from it.
          hands.heard(note);
        }
        if (hands.getRunning() && running && !awaiting) {
          // What was being asked for when this key went down, so the hand positions can be judged against it.
          int finger = noFinger() ? 0 : runs ? RUN_FINGER[Math.min(runStep, RUN_FINGER.length - 1)] : curFinger;
          // Runs go by too fast for one finger's fall to be picked out, so they are recorded but not checked.
          final boolean checkHand = !bothHands, askedRight = curRight;
          final int askedFinger = noFinger() ? 0 : curFinger;
          final boolean rightKey = matchesCurNote(note);
          final boolean checked = !runs && rightKey;
          // The right key where one hand is asked for is not scored until the glasses have said which
          // hand and finger played it: played with another, it is wrong, and asked for again.
          boolean wait = checked && checkHand && repeatAsAsked;
          if (wait && turnedDown >= TURN_DOWN_MAX) {
            log("this note has been turned down " + turnedDown + " times for the hand or finger, so this press is taken as played whatever the finger check makes of it");
            wait = false;
          }
          final int number = wait ? ++holds : 0;
          hands.press(StatsStore.modeWord(mode()), bothHands ? "B" : curRight ? "R" : "L", finger, curNote, note, rightKey,
              !checked ? null : verdict -> fingerChecked(verdict, checkHand, askedRight, askedFinger, note, number));
          holdNumber = number;
        }
        if (name.contains("#") && !blackKeys) {
          holdNumber = 0;
          if (studio != null && running && !awaiting) {
            studio.showGuideStrike(note, Strike.WRONG, at);
            studio.flashSemitone(Math.floorMod(note - 60, StudioKeys.KEY_COUNT), false);
            studio.guideAnswered(false, null, false);
          }
          tvFeedback.setText(R.string.feedback_black_key);
          return;
        }
        try {
          if (name.contains("#")) {
            onInput(blackNameForPrompt(note), -1, false, 2000 + note, note, at);
          } else {
            // White keys are numbered left to right, so neighbours on the keyboard are neighbours here too.
            onInput(name, -1, false, 1000 + (note / 12) * 7 + idxOf(name), note, at);
          }
        } finally {
          holdNumber = 0;
        }
      }
    });
    midi.start();
    reconnectBluetooth();
    if (voiceOn) ensureTts();
  }

  private void bindViews() {
    root = findViewById(R.id.root);
    rail = findViewById(R.id.rail);
    practiceContent = findViewById(R.id.practiceContent);
    tileStrip = findViewById(R.id.tileStrip);
    buttonRow = findViewById(R.id.buttonRow);
    heroCard = findViewById(R.id.heroCard);
    pianoCard = findViewById(R.id.pianoCard);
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
    tvFingerCheck = findViewById(R.id.tvFingerCheck);
    tvKeyboard = findViewById(R.id.tvKeyboard);
    fingerCol = findViewById(R.id.fingerCol);
    promptArrow = findViewById(R.id.promptArrow);
    badge = findViewById(R.id.badge);
    handsView = findViewById(R.id.handsView);
    piano = findViewById(R.id.piano);
    btnStart = findViewById(R.id.btnStart);
    btnPlayed = findViewById(R.id.btnPlayed);
    btnSkip = findViewById(R.id.btnSkip);
    tvRound = findViewById(R.id.tvRound);
    roundBar = findViewById(R.id.roundBar);
    roundBar.setSaveEnabled(false); // a restored bar would show the old round against a fresh "0 / 20"
    promptContent = findViewById(R.id.promptContent);
    summaryContent = findViewById(R.id.summaryContent);
    burst = findViewById(R.id.burst);
    momentumView = findViewById(R.id.momentumView);
    todayValue = tile(R.id.tileToday, R.string.today);
    streakValue = tile(R.id.tileStreak, R.string.day_streak);
    kpiStreak = tile(R.id.kpiStreak, R.string.day_streak);
    kpiStreakNote = findViewById(R.id.kpiStreak).findViewById(R.id.tileNote);
    kpiToday = tile(R.id.kpiToday, R.string.today);
    kpiTodayNote = findViewById(R.id.kpiToday).findViewById(R.id.tileNote);
    kpiWeek = tile(R.id.kpiWeek, R.string.kpi_week);
    kpiWeekNote = findViewById(R.id.kpiWeek).findViewById(R.id.tileNote);
    masteryRows = findViewById(R.id.masteryRows);
    kpiAccuracy = tile(R.id.kpiAccuracy, R.string.kpi_accuracy);
    kpiGap = tile(R.id.kpiGap, R.string.kpi_gap);
    View gapTile = findViewById(R.id.kpiGap);
    kpiGapNote = gapTile.findViewById(R.id.tileNote);
    kpiGapLabel = gapTile.findViewById(R.id.tileLabel);
    handsCard = findViewById(R.id.handsCard);
    tvByFinger = findViewById(R.id.tvByFinger);
    tvRecentNote = findViewById(R.id.tvRecentNote);
    tvDaysSummary = findViewById(R.id.tvDaysSummary);
    tvNextPractice = findViewById(R.id.tvNextPractice);
    tvWeeklySummary = findViewById(R.id.tvWeeklySummary);
    trendRecent = findViewById(R.id.trendRecent);
    trendWeekly = findViewById(R.id.trendWeekly);
    trendDays = findViewById(R.id.trendDays);
    rowFingers = findViewById(R.id.rowFingers);
    dayRows = findViewById(R.id.dayRows);
  }

  private TextView tile(int id, int label) {
    View t = findViewById(id);
    ((TextView) t.findViewById(R.id.tileLabel)).setText(label);
    return t.findViewById(R.id.tileValue);
  }

  /** Draws behind the system bars and keeps content clear of them; re-fits the layout when the window changes size. */
  private void setUpInsets() {
    ViewCompat.setOnApplyWindowInsetsListener(root, (v, wi) -> {
      bars = wi.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
      applyInsets();
      return wi;
    });
    buttonRow.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      if (r - l != or - ol) v.post(this::styleStartButton);
    });
    for (int i = 0; i < practiceContent.getChildCount(); i++) remember(practiceContent.getChildAt(i));
    for (int i = 0; i < tileStrip.getChildCount(); i++) remember(tileStrip.getChildAt(i));
    wideTop = new LinearLayout(this);
    wideTop.setBaselineAligned(false);
    wideSide = new LinearLayout(this);
    wideSide.setOrientation(LinearLayout.VERTICAL);

    // First guess from the configuration so the first frame is already right, then follow the real size:
    // folding, unfolding, rotating and split-screen all arrive here without restarting the activity.
    float d = getResources().getDisplayMetrics().density;
    android.content.res.Configuration cfg = getResources().getConfiguration();
    adapt(Math.round(cfg.screenWidthDp * d), Math.round((cfg.screenHeightDp - (cfg.screenWidthDp >= WIDE_DP ? 0 : 64)) * d));
    View.OnLayoutChangeListener onResize = (v, l, t, r, b, ol, ot, or, ob) -> {
      if (r - l == or - ol && b - t == ob - ot) return;
      v.post(() -> adapt(root.getWidth(), pages.getHeight() - pages.getPaddingTop() - pages.getPaddingBottom()));
    };
    root.addOnLayoutChangeListener(onResize);
    pages.addOnLayoutChangeListener(onResize);
  }

  private void remember(View v) { compactParams.put(v, v.getLayoutParams()); }

  private void applyInsets() {
    // With the rail showing there is no bottom bar to sit on the gesture area, so the pages keep clear of it themselves.
    pages.setPadding(wideNav ? 0 : bars.left, bars.top, bars.right, wideNav ? bars.bottom : 0);
    rail.setPadding(bars.left, bars.top, 0, bars.bottom);
  }

  private static final int WIDE_DP = 600;

  /**
   * Fits the app to the window it has been given.
   * <ul>
   *   <li>600dp wide or more (an unfolded foldable, a tablet, a phone on its side): navigation moves to a side rail.</li>
   *   <li>Wide and tall enough (unfolded): Practice becomes two panes over a full-width keyboard, with the
   *       gap between the panes on the middle of the window, where a foldable's crease is.</li>
   *   <li>A short, narrow window (a foldable's cover screen, small phones): the prompt tightens up so
   *       the buttons stay on screen.</li>
   * </ul>
   */
  private void adapt(int windowWidth, int pageHeight) {
    if (windowWidth <= 0 || pageHeight <= 0) return;
    float d = getResources().getDisplayMetrics().density;
    boolean wide = windowWidth >= WIDE_DP * d;
    boolean table = !studioActive && measureTabletop();
    boolean two = !studioActive && wide && pageHeight >= 560 * d && !table;
    // The Finger + key prompt needs about 790dp of page at full size, 727dp tightened once, 664dp twice.
    int squeeze = two || table || pageHeight >= 790 * d ? 0 : pageHeight >= 727 * d ? 1 : 2;
    if (wide != wideNav || !arranged) {
      wideNav = wide;
      rail.setVisibility(wide ? View.VISIBLE : View.GONE);
      nav.setVisibility(wide ? View.GONE : View.VISIBLE);
      applyInsets();
    }
    if (two != twoPane || squeeze != tight || table != tabletop || !arranged) {
      twoPane = two; tight = squeeze; tabletop = table;
      arrangePractice();
    } else if (tabletop) {
      placeAtFold();
    }
    // The unfolded keyboard grows with the window, so it is re-sized even when the arrangement stays the same.
    if (twoPane) setHeight(piano, Math.max(128f, Math.min(190f, pageHeight / d * 0.25f)));
    arranged = true;

    // Side margins: Practice uses the whole width when it has two panes; reading pages stay a comfortable column.
    int margin = getResources().getDimensionPixelSize(wide ? R.dimen.screen_margin_wide : R.dimen.screen_margin);
    int maxWidth = getResources().getDimensionPixelSize(R.dimen.content_max_width);
    int inner = windowWidth - (wide ? rail.getWidth() : 0) - pages.getPaddingLeft() - pages.getPaddingRight();
    int column = Math.max(margin, (inner - maxWidth) / 2);
    for (View page : new View[]{pagePractice, pageProgress, pageSettings}) {
      View content = ((ViewGroup) page).getChildAt(0);
      int side = page == pagePractice && (twoPane || tabletop) ? margin : column;
      if (content.getPaddingLeft() != side || content.getPaddingRight() != side) {
        content.setPadding(side, content.getPaddingTop(), side, content.getPaddingBottom());
      }
    }
    if (twoPane) splitAtCentre(windowWidth, margin);
  }

  /** Moves the Practice blocks between the single phone column and the two-pane unfolded layout. */
  private void arrangePractice() {
    View[] blocks = {modeGroup, heroCard, pianoCard, tileStrip, buttonRow, wideTop, wideSide};
    for (View v : blocks) if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
    int gap = Math.round(Ui.dp(this, 12));
    if (twoPane || tabletop) {
      // Unfolded: prompt beside the controls, keyboard underneath. Half folded and standing like a laptop it is
      // the same picture pinned to the hinge: both panes on the upright half, and the flat half is all keyboard.
      wideSide.addView(modeGroup, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
      LinearLayout.LayoutParams strip = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
      strip.topMargin = gap;
      wideSide.addView(tileStrip, strip);
      LinearLayout.LayoutParams buttons = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      buttons.topMargin = gap;
      wideSide.addView(buttonRow, buttons);
      // The prompt needs the room more than the controls do when the panes are not being lined up with a fold.
      wideTop.addView(heroCard, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, tabletop ? 5f : 1f));
      LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, tabletop ? 4f : 1f);
      side.setMarginStart(gap);
      wideTop.addView(wideSide, side);
      practiceContent.addView(wideTop, tabletop
          ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, tabletopUpper)
          : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
      LinearLayout.LayoutParams keys = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      keys.topMargin = gap;
      practiceContent.addView(pianoCard, keys);
    } else {
      for (View v : new View[]{modeGroup, heroCard, pianoCard, tileStrip, buttonRow}) {
        if (studioActive && v == tileStrip && studio.hasStatsPanel()) {
          studio.getStatsHost().addView(v, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        } else {
          practiceContent.addView(v, compactParams.get(v));
        }
      }
    }

    // The three tiles sit in a row on a phone and stack to fill the side pane when unfolded.
    boolean panes = twoPane || tabletop;
    boolean stackTiles = panes || (studioActive && studio.hasStatsPanel());
    tileStrip.setOrientation(stackTiles ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
    for (int i = 0; i < tileStrip.getChildCount(); i++) {
      View c = tileStrip.getChildAt(i);
      if (!stackTiles) c.setLayoutParams(compactParams.get(c));
      else if (c instanceof android.widget.Space) c.setLayoutParams(new LinearLayout.LayoutParams(1, Math.round(Ui.dp(this, 8))));
      else c.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    // Sizes: big keys when there is room, a tighter prompt when the window is short.
    float pageDp = pages.getHeight() == 0 ? 0 : (pages.getHeight() - pages.getPaddingTop() - pages.getPaddingBottom()) / getResources().getDisplayMetrics().density;
    float keysDp = twoPane ? Math.max(128f, Math.min(190f, pageDp * 0.25f)) : new float[]{112f, 92f, 76f}[tight];
    setHeight(piano, keysDp);
    setHeight(handsView, new float[]{80f, 64f, 54f}[tight]);
    tvFinNum.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, new float[]{72f, 56f, 48f}[tight]);
    // Side by side the prompt pane is narrower than a phone, so the finger column gives up its spare width to the key badge.
    fingerCol.setMinimumWidth(Math.round(Ui.dp(this, panes ? 72 : 96)));
    // On the shortest screens the caption above the keys goes too; Settings still shows the keyboard status.
    tvKeyboard.setVisibility(tight == 2 || tabletop ? View.GONE : View.VISIBLE);
    ((ViewGroup.MarginLayoutParams) buttonRow.getLayoutParams()).topMargin = panes ? gap : Math.round(Ui.dp(this, tight > 0 ? 8 : 16));
    // Half folded, the middle of the rail is the hinge: its buttons go up onto the upright half with the other controls.
    rail.setMenuGravity(tabletop ? android.view.Gravity.TOP : android.view.Gravity.CENTER);
    if (tabletop) placeAtFold();
    applyMode();
  }

  private void setHeight(View v, float dp) {
    ViewGroup.LayoutParams lp = v.getLayoutParams();
    int px = Math.round(Ui.dp(this, dp));
    if (lp.height == px) return;
    lp.height = px;
    v.setLayoutParams(lp);
  }

  /** Listens for the fold: called when the device is folded, unfolded, or bent part of the way. */
  private void onWindowLayout(WindowLayoutInfo info) {
    FoldingFeature f = null;
    for (DisplayFeature feature : info.getDisplayFeatures()) if (feature instanceof FoldingFeature) f = (FoldingFeature) feature;
    fold = f == null ? null : new android.graphics.Rect(f.getBounds());
    foldHorizontal = f != null && f.getOrientation() == FoldingFeature.Orientation.HORIZONTAL;
    foldHalfOpen = f != null && f.getState() == FoldingFeature.State.HALF_OPENED;
    if (pages.getHeight() > 0) adapt(root.getWidth(), pages.getHeight() - pages.getPaddingTop() - pages.getPaddingBottom());
  }

  /**
   * Tabletop posture: half open with the hinge running across, so one half stands up and one lies flat.
   * Works out how much room there is above the hinge for the prompt and controls, and below it for the keys;
   * false if the window is too small to split that way, in which case the ordinary layout is used.
   */
  private boolean measureTabletop() {
    if (fold == null || !(foldHalfOpen || hingeBent) || !foldHorizontal || pages.getHeight() == 0) return false;
    int[] at = new int[2];
    pages.getLocationInWindow(at);
    float d = getResources().getDisplayMetrics().density;
    int edge = Math.round(8 * d);
    int top = at[1] + pages.getPaddingTop() + practiceContent.getPaddingTop();
    int bottom = at[1] + pages.getHeight() - pages.getPaddingBottom() - practiceContent.getPaddingBottom();
    int upper = fold.top - edge - top, lower = bottom - fold.bottom - edge;
    // The keyboard card has 12dp of padding above and below the keys.
    int keys = lower - Math.round(24 * d);
    if (upper < 350 * d || keys < 110 * d || pages.getWidth() < 520 * d) return false;
    tabletopUpper = upper;
    tabletopKeys = keys;
    return true;
  }

  /** Ends the upper panes just above the hinge and starts the keyboard just below it, filling the flat half. */
  private void placeAtFold() {
    ViewGroup.LayoutParams upper = wideTop.getLayoutParams();
    if (upper.height != tabletopUpper) { upper.height = tabletopUpper; wideTop.setLayoutParams(upper); }
    ViewGroup.MarginLayoutParams card = (ViewGroup.MarginLayoutParams) pianoCard.getLayoutParams();
    int across = fold.height() + Math.round(Ui.dp(this, 16));
    if (card.topMargin != across) { card.topMargin = across; pianoCard.setLayoutParams(card); }
    ViewGroup.LayoutParams keys = piano.getLayoutParams();
    if (keys.height != tabletopKeys) { keys.height = tabletopKeys; piano.setLayoutParams(keys); }
  }

  /** Puts the gap between the two panes on the fold (or the centre line of the window), clear of the crease. */
  private void splitAtCentre(int windowWidth, int margin) {
    int gap = Math.round(Ui.dp(this, 12));
    float centre = fold != null && !foldHorizontal ? fold.exactCenterX() : windowWidth / 2f;
    float left = centre - rail.getWidth() - pages.getPaddingLeft() - margin - gap / 2f;
    float right = windowWidth - centre - pages.getPaddingRight() - margin - gap / 2f;
    if (left < Ui.dp(this, 280) || right < Ui.dp(this, 280)) { left = 1; right = 1; }
    LinearLayout.LayoutParams a = (LinearLayout.LayoutParams) heroCard.getLayoutParams();
    LinearLayout.LayoutParams b = (LinearLayout.LayoutParams) wideSide.getLayoutParams();
    if (a.weight != left || b.weight != right) {
      a.weight = left; b.weight = right;
      heroCard.setLayoutParams(a); wideSide.setLayoutParams(b);
    }
  }

  private void setUpNavigation(int startPage) {
    getOnBackPressedDispatcher().addCallback(this, backToPractice);
    nav.setOnItemSelectedListener(item -> onNav(item.getItemId(), rail));
    rail.setOnItemSelectedListener(item -> onNav(item.getItemId(), nav));
    nav.setSelectedItemId(startPage);
    if (currentPage == 0) onNav(startPage, rail);
  }

  /** The bottom bar and the rail are two views of one choice: whichever was tapped, the other follows. */
  private boolean onNav(int id, com.google.android.material.navigation.NavigationBarView other) {
    if (!navSyncing) {
      navSyncing = true;
      other.setSelectedItemId(id);
      navSyncing = false;
    }
    if (id == currentPage) return true;
    currentPage = id;
    pagePractice.setVisibility(id == R.id.nav_practice ? View.VISIBLE : View.GONE);
    pageProgress.setVisibility(id == R.id.nav_progress ? View.VISIBLE : View.GONE);
    pageSettings.setVisibility(id == R.id.nav_settings ? View.VISIBLE : View.GONE);
    backToPractice.setEnabled(id != R.id.nav_practice);
    if (studio != null) studio.setPracticeVisible(id == R.id.nav_practice);
    if (id != R.id.nav_practice && running) stop();
    if (id == R.id.nav_progress) renderProgress();
    if (id == R.id.nav_settings) showLogCopy();
    return true;
  }

  @Override protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    out.putInt(STATE_PAGE, currentPage);
  }

  // ---------------------------------------------------------------- Practice

  private void setUpPractice() {
    modeGroup.check(MODE_BUTTON[mode()]);
    modeGroup.addOnButtonCheckedListener((g, id, checked) -> {
      int m = indexOf(MODE_BUTTON, id);
      if (checked && m != mode()) setMode(m);
    });
    modeGroup.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol) styleModeButtons(modeGroup, MODE_BUTTON); });
    statsModeGroup.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol) styleModeButtons(statsModeGroup, STATS_BUTTON); });
    btnStart.setOnClickListener(v -> { if (running) stop(); else start(); });
    btnPlayed.setOnClickListener(v -> onInput(curNote, -1, false, -1));
    btnSkip.setOnClickListener(v -> nextCard());
    piano.setShowLabels(showLabels);
    piano.setShowBlackLabels(blackKeys);
    piano.setListener(new PianoView.Listener() {
      @Override public void onWhiteKey(String note) {
        int key = piano.consumeLastTouched();
        onInput(note, key, true, key, -1, piano.touchedAt());
      }
      @Override public void onBlackKey(int semitone) {
        if (blackKeys) {
          onInput(blackNameForPrompt(semitone), semitone, true, semitone, -1, piano.touchedAt());
        } else {
          playBlackKey(semitone);
        }
      }
    });
    SpringForce bouncy = new SpringForce(1f).setDampingRatio(0.45f).setStiffness(380f);
    badgeScaleX = new SpringAnimation(badge, DynamicAnimation.SCALE_X).setSpring(bouncy);
    badgeScaleY = new SpringAnimation(badge, DynamicAnimation.SCALE_Y).setSpring(bouncy);
    badgeShake = new SpringAnimation(badge, DynamicAnimation.TRANSLATION_X)
        .setSpring(new SpringForce(0f).setDampingRatio(0.25f).setStiffness(900f));
    styleStartButton();
    summaryContent.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      if (showingSummary && (b - t != ob - ot || r - l != or - ol)) summaryContent.post(this::fitSummary);
    });
  }

  /** Lights the played key. @param step a right key that is only part of the answer: a note of a run, or the first hand of two. */
  private void flashKeys(String note, int keyIndex, int keyId, int midiNote, boolean ok, boolean step, long eventAt) {
    if (studio != null && running && !awaiting && keyId >= 1000 && !(bothHands && keyId == firstKey)) {
      int strikeMidi = midiNote >= 0 ? midiNote : StudioKeys.semitoneOfWhite(keyId - 1000);
      studio.showGuideStrike(strikeMidi, !ok ? Strike.WRONG : step ? Strike.STEP : Strike.RIGHT, eventAt);
    }
    boolean playedBlack = StatsStore.isBlackNote(note);
    if (playedBlack) {
      piano.flashBlack(keyIndex >= 0 ? keyIndex : 100 + StatsStore.noteSemitone(note), ok);
    } else {
      piano.flash(note, keyIndex, ok);
    }
    if (studio == null) return;
    if (playedBlack) {
      int semi = keyIndex >= 0 ? keyIndex
          : midiNote >= 0 ? Math.floorMod(midiNote - 60, StudioKeys.KEY_COUNT)
          : StatsStore.noteSemitone(note);
      studio.flashSemitone(semi, ok);
    } else {
      // A real keyboard's keys are numbered from far below the two octaves shown; fold them onto those.
      studio.flash(keyIndex >= 0 ? keyIndex : keyId >= 1000 ? Math.floorMod(keyId - 1035, 14) : idxOf(note), ok);
    }
  }

  boolean studioRoundRunning() { return running; }

  /** Right presses today and the day's goal, for the console at the piano. */
  kotlin.Pair<Integer, Integer> studioToday() {
    return new kotlin.Pair<>(todayCount, dailyGoal);
  }

  /** Counted when the day's figures are shown, which is after every press: the console asks many times a second. */
  private int todayCount;

  /** Whether a console in the room stands in for this window while a real piano is played in the spatial studio. */
  boolean studioConsole() { return prefs.getBoolean("spatialConsole", true); }

  /** Whether Android XR devices automatically open the spatial studio on launch. */
  boolean studioAutoEnter() { return prefs.getBoolean("autoEnterStudio", true); }

  int studioHandFilter() { return handFilter; }
  boolean studioBothHandsMode() { return bothHands; }

  void studioCycleRoundLength() {
    if (running) return;
    final int[] rounds = {10, 20, 30, SPRINT_60, 0};
    int next = (indexOf(rounds, roundLength, 1) + 1) % rounds.length;
    if (roundChoices != null && roundChoices.getChildCount() > next) {
      roundChoices.check(roundChoices.getChildAt(next).getId());
    } else {
      roundLength = rounds[next];
      prefs.edit().putInt("roundLength", roundLength).apply();
      updateRoundHeader();
    }
    if (studio != null) studio.updateCue();
  }

  void studioCycleHands() {
    if (running || bothHands) return;
    int next = (handFilter + 1) % 3;
    if (handsChoices != null && handsChoices.getChildCount() > next) {
      handsChoices.check(handsChoices.getChildAt(next).getId());
    } else {
      handFilter = next;
      prefs.edit().putInt("handFilter", handFilter).apply();
    }
    if (studio != null) studio.updateCue();
  }

  /** Something is about to be shown in this window: in the spatial studio it may have been put away. */
  void studioPanelNeeded(String why) { if (studio != null) studio.showPanel(why); }
  void studioReturnToPractice() { if (currentPage != R.id.nav_practice) nav.setSelectedItemId(R.id.nav_practice); }
  boolean studioMidiConnected() { return studioMidiConnected; }

  GuideCue studioGuideCue() {
    if (!running) return GuideCue.Endpoints.INSTANCE;
    if (awaiting) return GuideCue.Clear.INSTANCE;
    if (blackKeys) return new GuideCue.Black(StatsStore.noteSemitone(curNote));
    int direction = curRight ? 1 : -1;
    if (runs && runStep > 0) {
      if (runFirstKey < 1000) return GuideCue.Clear.INSTANCE;
      return new GuideCue.Single(runFirstKey - 1000 + direction * RUN_OFFSET[runStep]);
    }
    int played = bothHands && firstKey >= 1000 ? firstKey - 1000 : -1;
    return new GuideCue.Note(idxOf(curNote), runs ? 4 * direction : 0, played);
  }

  KeyboardPrompt studioKeyboardPrompt() {
    if (!running || awaiting) return null;
    String note = runs ? WHITE[Math.floorMod(idxOf(curNote) + (curRight ? 1 : -1) * RUN_OFFSET[runStep], 7)]
        : StatsStore.noteDisplay(curNote);
    String hand = getString(bothHands ? (firstKey == NO_KEY ? R.string.hand_both : R.string.guide_other_hand)
        : runs && runStep == 0 ? (curRight ? R.string.run_right : R.string.run_left)
        : curRight ? R.string.hand_right : R.string.hand_left);
    int finger = runs ? RUN_FINGER[runStep] : curFinger;
    String fingerName = getResources().getStringArray(R.array.finger_names)[finger - 1];
    String detail = noFinger() ? "" : getString(R.string.guide_finger, finger, fingerName);
    return new KeyboardPrompt(note, hand, detail, bothHands ? KeyboardPrompt.BOTH : curRight ? KeyboardPrompt.RIGHT : KeyboardPrompt.LEFT,
        noFinger() ? 0 : finger, noFinger() ? "" : fingerName, runs ? runStep : 0, runs ? RUN_OFFSET.length : 0);
  }

  int studioRoundDone() { return round.done; }
  /** How many prompts make up the round, 0 for endless, or negative (-60) for a timed sprint. */
  int studioRoundLength() { return roundLength; }
  private boolean isSprint() { return roundLength < 0; }
  private int sprintTotalSec() { return isSprint() ? -roundLength : 0; }

  int studioSprintLeftSeconds() {
    if (!isSprint() || !running) return 0;
    return Math.max(0, (int) ((sprintEndMs - SystemClock.elapsedRealtime() + 999L) / 1000L));
  }

  boolean studioMasteryGlow() { return prefs.getBoolean("masteryGlow", true); }

  int[] studioKeyMastery() {
    List<Rep> forMode = StatsStore.forMode(history, mode());
    int[] levels = new int[7];
    if (blackKeys) return levels;
    for (int i = 0; i < 7; i++) levels[i] = Progress.mastery(forMode, WHITE[i]).level;
    return levels;
  }

  /** The last finished round as a headline and a line beneath, or null when no round has finished since the last began. */
  String[] studioRoundSummary() { return roundLine; }
  void studioStartRound() { if (!running) btnStart.performClick(); }

  /** Says a step of lining up the guide aloud, for players who have spoken prompts switched on. */
  void studioSpeak(String text) {
    if (voiceOn && ttsOk && tts != null) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "guide");
  }

  /** A shimmering rising celesta chime: two notes when the first key is caught (step 1), the full three when lined up (step 2). */
  void studioChime(int step) {
    if (!soundOn) return;
    int[] rising = {84, 88, 91};
    for (int i = 0; i <= step && i < rising.length; i++) {
      final int pitch = rising[i];
      ui.postDelayed(() -> { if (soundOn) audio.chime(pitch); }, i * 85L);
    }
  }

  /** Tag delayed feedback so stopping a round can cancel just its own work, including a chime in flight. */
  private void afterAnswer(Runnable action, long delayMs) {
    ui.postAtTime(action, round, SystemClock.uptimeMillis() + delayMs);
  }

  /** Distinct celesta arpeggio per milestone: 0 momentum, 1 personal best, 2 key level-up, 3 daily goal. */
  void studioMilestoneChime(int kind) {
    if (!soundOn) return;
    final int[] notes;
    final long stepMs;
    switch (kind) {
      case 0: notes = new int[]{76, 80, 83}; stepMs = 70L; break;
      case 1: notes = new int[]{79, 83, 86}; stepMs = 75L; break;
      case 2: notes = new int[]{84, 88, 91, 96}; stepMs = 80L; break;
      default: notes = new int[]{84, 88, 91, 95, 96}; stepMs = 80L; break;
    }
    for (int i = 0; i < notes.length; i++) {
      final int pitch = notes[i];
      afterAnswer(() -> { if (soundOn) audio.chime(pitch); }, i * stepMs);
    }
  }

  boolean studioKeepBeat() { return soundOn && metronome == 2; }

  /** A woodblock for the count-in and, if requested, each beat of the song. */
  void studioCountTick(boolean accent) {
    if (soundOn && metronome != 0) audio.woodblock(accent ? 84 : 76);
  }

  /** Subtle spatial glass click for carousel turns and mini dock controls. */
  void studioUiTick(int step) {
    if (soundOn) audio.uiTick(82 + step);
  }

  /** Celebratory shimmering celesta fanfare matched to the stars earned on a song. */
  void studioSongFanfare(int stars) {
    if (!soundOn || stars <= 0) return;
    final int[] notes = stars >= 3 ? new int[]{72, 76, 79, 83, 84}
        : stars == 2 ? new int[]{72, 76, 79} : new int[]{72, 79};
    final long stepMs = stars >= 3 ? 105L : 115L;
    for (int i = 0; i < notes.length; i++) {
      final int pitch = notes[i];
      ui.postDelayed(() -> { if (soundOn) audio.chime(pitch); }, i * stepMs);
    }
  }

  boolean handsRunning() { return hands.getRunning(); }

  /** Whether the player took the note guide away, so that it does not come back by itself, this time or the next. */
  boolean studioGuideDismissed() { return prefs.getBoolean("guideDismissed", false); }

  /** Whether the place of the player's own keyboard is kept from one day to the next. */
  boolean studioRememberKeys() { return prefs.getBoolean("rememberKeys", true); }

  void studioRememberKeys(boolean on) {
    prefs.edit().putBoolean("rememberKeys", on).apply();
    if (rememberKeysSwitch != null) rememberKeysSwitch.setChecked(on);
  }

  /** Whether panels at the real piano lean toward the player's head. */
  boolean studioHeadLean() { return prefs.getBoolean("headLean", true); }

  void studioHeadLean(boolean on) {
    prefs.edit().putBoolean("headLean", on).apply();
    if (headLeanSwitch != null) headLeanSwitch.setChecked(on);
  }

  void studioGuideDismissed(boolean dismissed) { prefs.edit().putBoolean("guideDismissed", dismissed).apply(); }

  /** What the studio says of playing on a real piano: that the note guide lines itself up, unless that is switched off or the player took the guide away. */
  int studioStatusReal() {
    return !hands.getLearning() ? R.string.studio_status_real_by_hand
        : studioGuideDismissed() ? R.string.studio_status_real_removed : R.string.studio_status_real;
  }

  /** The hand tracker, for what it has found out about where the real piano's keys are. */
  HandTracker handTracker() { return hands; }

  /** Where the keys of the real piano are while its guide is lined up, or null once it no longer is. */
  void studioKeyLine(HandTracker.KeyLine line) {
    hands.setKeyLine(line);
    log(line == null ? "hands are no longer checked against keys lined up by hand" : "the hand over a played key can now be told from the keys lined up by hand");
  }

  /** Starts following the hands for the studio's fingertip keys, asking for permission if need be. */
  void startStudioHands() {
    hands.start();
    showHandsButton();
  }

  void studioSongTone(int midi) { if (soundOn) audio.note(midi); }

  /** Whether the trainer's own tones are on: a song that plays itself is only seen without them. */
  boolean studioSoundOn() { return soundOn; }

  void playStudioKey(int semitone, int whiteIndex) {
    if (currentPage != R.id.nav_practice || !studioActive) return;
    if (studio != null && studio.songPress(60 + semitone, SystemClock.elapsedRealtime())) {
      studioSongTone(60 + semitone);
      return;
    }
    if (whiteIndex < 0) {
      if (blackKeys) {
        onInput(blackNameForPrompt(semitone), semitone, true, semitone, -1, SystemClock.elapsedRealtime());
      } else {
        if (studio != null && running && !awaiting) studio.flashSemitone(semitone, false);
        playBlackKey(semitone);
      }
    } else onInput(WHITE[whiteIndex % 7], whiteIndex, true, whiteIndex, -1, SystemClock.elapsedRealtime());
  }

  private void playBlackKey(int semitone) {
    if (soundOn) audio.note(60 + semitone);
    if (!showingSummary) tvFeedback.setText(R.string.feedback_black_key);
  }

  void setStudioLayout(boolean active) {
    if (studioActive == active) return;
    studioActive = active;
    pianoCard.setVisibility(active ? View.GONE : View.VISIBLE);
    arranged = false;
    adapt(root.getWidth(), pages.getHeight() - pages.getPaddingTop() - pages.getPaddingBottom());
  }

  private static final int[] MODE_BUTTON = {R.id.modeLetters, R.id.modeFinger, R.id.modeBoth, R.id.modeRuns, R.id.modeBlack};
  private static final int[] STATS_BUTTON = {R.id.statsLetters, R.id.statsFinger, R.id.statsBoth, R.id.statsRuns, R.id.statsBlack};
  private static final int[] MODE_NAME = {R.string.mode_letters, R.string.mode_finger, R.string.mode_both, R.string.mode_runs, R.string.mode_black};
  private static final int[] MODE_SHORT = {R.string.mode_letters_short, R.string.mode_finger_short, R.string.mode_both_short, R.string.mode_runs, R.string.mode_black_short};

  private static int indexOf(int[] ids, int id) {
    for (int i = 0; i < ids.length; i++) if (ids[i] == id) return i;
    return 0;
  }

  /** StatsStore.LETTERS, FINGER, BOTH, RUNS or BLACK. */
  private int mode() {
    return lettersOnly ? StatsStore.LETTERS : bothHands ? StatsStore.BOTH : runs ? StatsStore.RUNS : blackKeys ? StatsStore.BLACK : StatsStore.FINGER;
  }

  private boolean noFinger() { return lettersOnly || blackKeys; }

  private boolean matchesCurNote(int midiNote) {
    int want = StatsStore.noteSemitone(curNote);
    return want >= 0 && Math.floorMod(midiNote, 12) == want;
  }

  private String blackNameForPrompt(int semitone) {
    return StatsStore.blackNameForSemitone(semitone, running && curNote != null && curNote.endsWith("b"));
  }

  private int curKeyIndex(String note) {
    return blackKeys ? Math.max(0, StatsStore.blackNoteIndex(note)) : idxOf(note);
  }

  private void setModeFlags(int m) {
    lettersOnly = m == StatsStore.LETTERS;
    bothHands = m == StatsStore.BOTH;
    runs = m == StatsStore.RUNS;
    blackKeys = m == StatsStore.BLACK;
  }

  /** Five full labels only fit side by side in a wide window, so they shorten everywhere else. */
  private void styleModeButtons(MaterialButtonToggleGroup group, int[] ids) {
    boolean narrow = group.getWidth() > 0 && group.getWidth() < Ui.dp(this, 540);
    for (int i = 0; i < ids.length; i++) {
      MaterialButton b = findViewById(ids[i]);
      b.setText(narrow ? MODE_SHORT[i] : MODE_NAME[i]);
      // In the narrowest panes even the short labels need the side padding trimmed to fit.
      int pad = Math.round(Ui.dp(this, group.getWidth() < Ui.dp(this, 360) ? 3 : 8));
      b.setMinWidth(0);
      b.setMinimumWidth(0);
      b.setPaddingRelative(pad, b.getPaddingTop(), pad, b.getPaddingBottom());
      b.setContentDescription(getString(MODE_NAME[i]));
    }
  }

  private void setMode(int m) {
    if (running) stop();
    setModeFlags(m);
    prefs.edit().putInt("mode", m).putBoolean("lettersOnly", lettersOnly).apply();
    if (bothHands) curRight = true;
    if (runs) curFinger = 1;
    if (blackKeys && !StatsStore.isBlackNote(curNote)) curNote = "F#";
    else if (!blackKeys && StatsStore.isBlackNote(curNote)) curNote = "F";
    lastPick = null;
    if (piano != null) piano.setShowBlackLabels(blackKeys);
    statsMode = m;
    statsModeGroup.check(STATS_BUTTON[m]);
    applyMode();
    updateStats();
    showPrompt();
    showCard();
    showIdleTimer();
    setIdleHint();
    resetRound();
  }

  private void applyMode() {
    int vis = noFinger() ? View.GONE : View.VISIBLE;
    fingerCol.setVisibility(vis);
    promptArrow.setVisibility(vis);
    handsView.setVisibility(vis);
    // The key badge is big when it is alone, smaller beside a finger number, and smaller again when space is short.
    float[] alone = {176f, 150f, 132f}, paired = {120f, 104f, 96f};
    int size = Math.round(Ui.dp(this, noFinger() ? alone[tight] : twoPane || tabletop ? 108f : paired[tight]));
    ViewGroup.LayoutParams lp = badge.getLayoutParams();
    lp.width = size; lp.height = size;
    badge.setLayoutParams(lp);
  }

  private void start() {
    running = true;
    roundLine = null;
    sprintNewBest = false;
    sprintShownSec = sprintTotalSec();
    sprintEndMs = isSprint() ? SystemClock.elapsedRealtime() + sprintTotalSec() * 1000L : 0L;
    if (studio != null) studio.roundStarted();
    log("round started, " + StatsStore.modeWord(mode()) + ", " + (handFilter == 1 ? "right hand only" : handFilter == 2 ? "left hand only" : "either hand") + ", length " + roundLength
        + ", finger recorder " + (hands.getRunning() ? "on" : "off"));
    // A recording only shows how well fingers can be told apart if each press says which finger it should have been.
    if (hands.getRunning() && noFinger()) snack(getString(blackKeys ? R.string.hands_need_fingers_black : R.string.hands_need_fingers));
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    resetRound();
    round.weekAvgAtStart = Progress.averageBetween(StatsStore.forMode(history, mode()), System.currentTimeMillis() - 7 * 86400000L, Long.MAX_VALUE);
    showPrompt();
    styleStartButton();
    say(getString(bothHands ? R.string.hint_round_start_both : runs ? R.string.hint_round_start_runs
        : blackKeys ? R.string.hint_round_start_black : R.string.hint_round_start), false);
    nextCard();
    if (studio != null) {
      studio.guideCoach(round.momentum, Progress.MOMENTUM_MAX, null);
      if (isSprint()) studio.updateSprint(sprintShownSec, sprintTotalSec());
    }
    ui.removeCallbacks(tick);
    ui.post(tick);
  }

  /** Ends practice. A round with enough presses to mean something finishes with its summary. */
  private void stop() { stop(true); }

  private void stop(boolean saveRoundLog) {
    if (!running) return;
    // A right key still waiting for the finger check cannot be asked for again once the round is over: it stands as played.
    Press waiting = held;
    held = null;
    ui.removeCallbacks(heldTooLong);
    if (waiting != null) score(waiting, AS_ASKED);
    // Scoring the held key above can itself schedule a new prompt or an end-of-round callback.
    ui.removeCallbacksAndMessages(round);
    running = false; awaiting = false;
    firstKey = NO_KEY; runStep = 0;
    ui.removeCallbacks(otherHandHint);
    ui.removeCallbacks(tick);
    sprintEndMs = 0L;
    sprintShownSec = 0;
    if (studio != null) {
      studio.updateSprint(0, 0);
      studio.roundEnded();
    }
    log(round.endedLine());
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if (round.done >= Progress.MIN_SAMPLES) {
      if (isSprint()) {
        String sbKey = "sprintBest" + mode();
        int prevBest = prefs.getInt(sbKey, 0);
        sprintNewBest = round.done > prevBest;
        if (sprintNewBest) prefs.edit().putInt(sbKey, round.done).apply();
      }
      roundLine = round.recap(getResources(), prefs.getInt(LAST_ROUND[mode()], 0), runs, isSprint(), sprintNewBest,
          blackKeys ? StatsStore.BLACK_DISPLAY : WHITE);
      showSummary();
    } else {
      showIdleTimer();
      setIdleHint();
      resetRound();
    }
    styleStartButton();
    if (saveRoundLog) {
      updateLogCopy();
      updateStatsCopy(false, STATS_REPORT_NONE);
    }
  }

  private void resetRound() {
    round.reset();
    updateRoundHeader();
  }

  private void showPrompt() {
    showingSummary = false;
    summaryContent.setVisibility(View.GONE);
    promptContent.setVisibility(View.VISIBLE);
  }

  private void styleStartButton() {
    int label = running ? R.string.stop : (showingSummary ? R.string.go_again : R.string.start);
    // In a narrow pane there isn't room for "Go again" beside the two round buttons, so the icon speaks for itself.
    boolean iconOnly = buttonRow.getWidth() > 0 && buttonRow.getWidth() < Ui.dp(this, 310);
    btnStart.setText(iconOnly ? "" : getString(label));
    btnStart.setContentDescription(getString(label));
    btnStart.setIconPadding(iconOnly ? 0 : Math.round(Ui.dp(this, 8)));
    btnStart.setIconResource(running ? R.drawable.ic_stop : R.drawable.ic_play);
    int bg = running ? Ui.attr(this, com.google.android.material.R.attr.colorSecondaryContainer) : colorPrimary;
    int fg = running ? Ui.attr(this, com.google.android.material.R.attr.colorOnSecondaryContainer) : colorOnPrimary;
    btnStart.setBackgroundTintList(ColorStateList.valueOf(bg));
    btnStart.setTextColor(fg);
    btnStart.setIconTint(ColorStateList.valueOf(fg));
    btnPlayed.setEnabled(running);
    btnSkip.setEnabled(running);
    if (studio != null) studio.updateCue();
  }

  private void showIdleTimer() {
    tvTimer.setText(Ui.seconds(0));
    tvTimer.setTextColor(Ui.withAlpha(colorOnSurfaceVariant, 0x80));
  }

  private void setIdleHint() {
    // Once a stage is in hand and the next one is still untouched, point at it.
    int next = nextStep();
    if (next == StatsStore.FINGER) say(getString(R.string.hint_next_finger), true);
    else if (next == StatsStore.BOTH) say(getString(R.string.hint_next_both), true);
    else if (next == StatsStore.RUNS) say(getString(R.string.hint_next_runs), true);
    else say(getString(lettersOnly ? R.string.hint_idle_letters : bothHands ? R.string.hint_idle_both : runs ? R.string.hint_idle_runs : blackKeys ? R.string.hint_idle_black : R.string.hint_idle_finger), false);
  }

  /** The mode to move on to, or -1 if this one still needs work or the next has already been started. */
  private int nextStep() {
    int m = mode();
    if (m == StatsStore.RUNS || m == StatsStore.BLACK) return -1;
    if (StatsStore.forMode(history, m + 1).size() >= NEXT_STEP_QUIET) return -1;
    boolean ready = m == StatsStore.LETTERS ? Progress.readyForFinger(history)
        : m == StatsStore.FINGER ? Progress.readyForBoth(history) : Progress.readyForRuns(history);
    return ready ? m + 1 : -1;
  }

  /** After this many presses in the next mode the player has clearly found it, so the pointer stops. */
  private static final int NEXT_STEP_QUIET = 20;

  /** Shown when one hand is down and the other hasn't followed. */
  private final Runnable otherHandHint = () -> {
    if (running && !awaiting && firstKey != NO_KEY) say(getString(R.string.hint_other_hand, curNote), false);
  };

  /** The line under the timer. Good news is tinted; everything else stays neutral, including slower presses. */
  private void say(String msg, boolean positive) {
    tvFeedback.setText(msg);
    tvFeedback.setTextColor(positive ? ContextCompat.getColor(this, R.color.tier_fast) : colorOnSurfaceVariant);
  }

  private void updateRoundHeader() {
    if (isSprint()) {
      int total = sprintTotalSec();
      int left = running ? sprintShownSec : total;
      tvRound.setText(getString(R.string.round_sprint_header, left, round.done));
      roundBar.setVisibility(View.VISIBLE);
      roundBar.setMax(total);
      roundBar.setProgressCompat(left, running);
    } else if (roundLength > 0) {
      tvRound.setText(getString(R.string.round_progress, round.done, roundLength));
      roundBar.setVisibility(View.VISIBLE);
      roundBar.setMax(roundLength);
      roundBar.setProgressCompat(round.done, running);
    } else {
      tvRound.setText(getResources().getQuantityString(R.plurals.round_endless, round.done, round.done));
      roundBar.setVisibility(View.INVISIBLE);
    }
    momentumView.setLevel(round.momentum);
    momentumView.setContentDescription(getString(R.string.momentum_description, round.momentum, Progress.MOMENTUM_MAX));
  }

  /** Today's count and the day streak, shown on both the Practice strip and the Progress tiles. */
  private void updateDaily() {
    long now = System.currentTimeMillis();
    int today = Progress.correctOn(history, Progress.dayKey(now));
    todayCount = today;
    int streak = Progress.dayStreak(history, now);
    boolean reached = today >= dailyGoal;
    int goalColor = reached ? ContextCompat.getColor(this, R.color.tier_fast) : Ui.attr(this, com.google.android.material.R.attr.colorOnSurface);
    String todayText = getString(R.string.today_value, today, dailyGoal);
    String streakText = getResources().getQuantityString(R.plurals.days, streak, streak);
    todayValue.setText(todayText);
    todayValue.setTextColor(goalColor);
    streakValue.setText(streakText);
    kpiToday.setText(todayText);
    kpiToday.setTextColor(goalColor);
    kpiTodayNote.setVisibility(View.VISIBLE);
    kpiTodayNote.setText(reached ? getString(R.string.today_note_done)
        : getResources().getQuantityString(R.plurals.today_note_left, dailyGoal - today, dailyGoal - today));
    kpiStreak.setText(streakText);
    kpiStreakNote.setVisibility(View.VISIBLE);
    kpiStreakNote.setText(R.string.streak_note);
  }

  private void nextCard() {
    awaiting = false;
    turnedDown = 0;
    firstKey = NO_KEY; runStep = 0;
    ui.removeCallbacks(otherHandHint);
    boolean right = bothHands || handFilter == 1 || (handFilter == 0 && rng.nextBoolean());
    // A run always starts on the thumb.
    int finger = runs ? 1 : 1 + rng.nextInt(5);
    String note;
    promptMissed = false;
    if (weakSpots) {
      // Where practice is needed: the hand, finger and key that are slow or missed lately, and whatever is due to come back.
      int only = noFinger() ? 0 : 1;
      PromptPicker.Pick pick = picker().pick(bothHands || handFilter != 2, !bothHands && handFilter != 1,
          only, noFinger() || runs ? only : 5, lastPick, rng);
      right = pick.right;
      if (!noFinger()) finger = pick.finger;
      note = blackKeys ? StatsStore.BLACK_NOTES[pick.note] : WHITE[pick.note];
      if (running) log("prompt chosen: " + (right ? "right" : "left") + (noFinger() ? "" : " " + finger) + " on " + note + ", " + pick.why
          + (picker().waiting() > 0 ? ", " + picker().waiting() + " waiting to come back" : ""));
    } else if (blackKeys) {
      String[] pool = StatsStore.BLACK_NOTES;
      note = pool[rng.nextInt(pool.length)];
      if (StatsStore.noteSemitone(note) == StatsStore.noteSemitone(curNote)) {
        // Step to one of the four other black keys (2 spellings each) so the same physical key is never repeated.
        int curPair = Math.max(0, StatsStore.blackNoteIndex(curNote)) / 2;
        int nextPair = (curPair + 1 + rng.nextInt(4)) % 5;
        note = pool[nextPair * 2 + rng.nextInt(2)];
      }
    } else {
      note = WHITE[rng.nextInt(7)];
      if ((lettersOnly || (right == curRight && finger == curFinger)) && note.equals(curNote)) {
        note = WHITE[(idxOf(note) + 1 + rng.nextInt(6)) % 7];
      }
    }
    lastPick = new PromptPicker.Pick(right, noFinger() ? 0 : finger, curKeyIndex(note), "");
    curRight = right; curFinger = finger; curNote = note;
    startMs = SystemClock.elapsedRealtime();
    showCard();
    if (running) {
      // The feedback line keeps showing how the last press went, so the new prompt is announced separately.
      badge.announceForAccessibility(badge.getContentDescription());
      ObjectAnimator turn = ObjectAnimator.ofFloat(badge, "shapeRotation", badge.getShapeRotation(), badge.getShapeRotation() + 40f);
      turn.setDuration(420L);
      turn.setInterpolator(new OvershootInterpolator(2.2f));
      turn.start();
      pop(0.86f);
    }
    speak();
  }

  /** What is known of each hand, finger and key in the way of practising that is chosen now. */
  private PromptPicker picker() {
    if (picker == null || pickerMode != mode()) {
      picker = PromptPicker.from(StatsStore.forMode(history, mode()), mode());
      pickerMode = mode();
    }
    return picker;
  }

  private void showCard() {
    int accent = curRight ? colorPrimary : colorTertiary;
    int onAccent = curRight ? colorOnPrimary : colorOnTertiary;
    badge.setLabel(StatsStore.noteDisplay(curNote));
    badge.setColors(accent, onAccent);
    String hand = getString(bothHands ? R.string.hand_both : curRight ? R.string.hand_right : R.string.hand_left);
    String spoken = StatsStore.noteSpoken(curNote);
    badge.setContentDescription(noFinger()
        ? getString(R.string.prompt_description_letters, hand, spoken)
        : runs ? getString(curRight ? R.string.prompt_description_run_up : R.string.prompt_description_run_down, hand, spoken)
        : getString(R.string.prompt_description_finger, hand, curFinger, spoken));
    tvHand.setText(runs ? getString(curRight ? R.string.run_right : R.string.run_left) : hand);
    tvHand.setTextColor(Ui.attr(this, bothHands ? com.google.android.material.R.attr.colorOnSecondaryContainer
        : curRight ? com.google.android.material.R.attr.colorOnPrimaryContainer
        : com.google.android.material.R.attr.colorOnTertiaryContainer));
    GradientDrawable pill = new GradientDrawable();
    pill.setCornerRadius(Ui.dp(this, 100));
    pill.setColor(Ui.attr(this, bothHands ? com.google.android.material.R.attr.colorSecondaryContainer
        : curRight ? com.google.android.material.R.attr.colorPrimaryContainer
        : com.google.android.material.R.attr.colorTertiaryContainer));
    tvHand.setBackground(pill);
    tvFinNum.setText(String.valueOf(curFinger));
    tvFinNum.setTextColor(accent);
    tvFinName.setText(getResources().getStringArray(R.array.finger_names)[curFinger - 1]);
    handsView.setActive(curRight, bothHands, curFinger);
    if (studio != null) studio.updateCue();
  }

  /**
   * @param keyIndex on-screen key that was tapped (white index 0..13 or black semitone 0..23), or -1 for a hardware keyboard or the "I played it" button.
   * @param keyId numbers physical keys so neighbours and distinct octaves can be told apart; -1 for the "I played it" button.
   */
  private void onInput(String note, int keyIndex, boolean synth, int keyId) {
    onInput(note, keyIndex, synth, keyId, SystemClock.elapsedRealtime());
  }

  /** @param at when the key was pressed as nearly as the device can say, on the {@link SystemClock#elapsedRealtime} clock. */
  private void onInput(String note, int keyIndex, boolean synth, int keyId, long at) {
    int midiNote = keyId >= 1000 && keyId < 2000 ? StudioKeys.semitoneOfWhite(keyId - 1000) : -1;
    onInput(note, keyIndex, synth, keyId, midiNote, at);
  }

  private void onInput(String note, int keyIndex, boolean synth, int keyId, int midiNote, long at) {
    handlePracticeInput(note, keyIndex, synth, keyId, midiNote, at);
    if (studio != null) studio.updateCue();
  }

  private void handlePracticeInput(String note, int keyIndex, boolean synth, int keyId, int midiNote, long at) {
    boolean playedBlack = StatsStore.isBlackNote(note);
    int semi = StatsStore.noteSemitone(note);
    if (semi < 0) semi = 0;
    // The right-hand half of the on-screen keyboard sounds an octave higher, like the real thing.
    int pitch = midiNote >= 0 ? midiNote
        : playedBlack ? (keyIndex >= 0 ? 60 + keyIndex : 60 + semi)
        : 60 + semi + (keyIndex >= 7 ? 12 : 0);
    String from = keyId >= 1000 ? "keyboard" : "screen";
    if (!running) {
      log(from + " key " + note + ", no round running");
      if (synth && soundOn) audio.note(pitch);
      flashKeys(note, keyIndex, keyId, midiNote, true, false, at);
      if (!showingSummary) {
        say(getString(R.string.feedback_free_play, playedBlack ? StatsStore.blackPairDisplay(semi) : note), false);
      }
      return;
    }
    if (awaiting) {
      // The prompt is already answered; a second finger of a chord still sounds, it just isn't scored.
      log(from + " key " + note + ", not scored, the prompt was already answered");
      if (synth && soundOn) audio.note(pitch);
      return;
    }
    // The press is timed from when it reached the device, not from when the main thread got round to it.
    long handledAt = SystemClock.elapsedRealtime();
    long pressedAt = Math.min(at, handledAt);
    boolean ok = blackKeys ? semi == StatsStore.noteSemitone(curNote) : note.equals(curNote);
    long sincePress = handledAt - lastPressAt;
    lastPressAt = handledAt;
    if (!ok && !runs && keyId >= 1000 && sincePress >= 0 && sincePress < BRUSHED_MS) {
      // Two keys at once: the one beside the one that was meant. It is not an answer, and is not scored as one.
      log(from + " key " + note + " " + sincePress + " ms after another key, taken as brushed in passing and not scored");
      return;
    }
    int gap = -1;
    boolean leftLed = false;
    if (bothHands && ok && keyId >= 0) {
      if (firstKey == NO_KEY || keyId == firstKey) {
        // One hand is down. The prompt is answered when the other hand plays the same letter on another key.
        if (synth && soundOn) audio.note(pitch);
        flashKeys(note, keyIndex, keyId, midiNote, true, true, at);
        if (firstKey == NO_KEY) {
          firstKey = keyId; firstAt = pressedAt;
          ui.postDelayed(otherHandHint, 900L);
        }
        return;
      }
      gap = (int) Math.min(60000L, pressedAt - firstAt);
      leftLed = firstKey < keyId;
      ui.removeCallbacks(otherHandHint);
    }
    int runMs = -1, even = -1, slowGap = 0;
    String runExpected = null;
    if (runs && keyId >= 0) {
      int dir = curRight ? 1 : -1;
      if (runStep == 0 && ok && keyId >= 1000 && studio != null && studio.guideRunNeedsRoom(keyId - 1000, dir)) {
        say(getString(R.string.feedback_run_no_room, curNote), false);
        return;
      }
      if (runStep == 0 && ok && keyIndex >= 0 && (keyIndex + 4 * dir > 13 || keyIndex + 4 * dir < 0)) {
        // The on-screen keyboard ends before the run would: not a mistake, just the wrong octave to start in.
        if (synth && soundOn) audio.note(pitch);
        flashKeys(note, keyIndex, keyId, midiNote, true, false, at);
        say(getString(R.string.feedback_run_no_room, curNote), false);
        return;
      }
      if (runStep > 0) {
        ok = keyId == runFirstKey + dir * RUN_OFFSET[runStep];
        runExpected = WHITE[((idxOf(curNote) + dir * RUN_OFFSET[runStep]) % 7 + 7) % 7];
      }
      if (ok) {
        if (runStep == 0) runFirstKey = keyId;
        runTimes[runStep++] = pressedAt;
        if (runStep < RUN_OFFSET.length) {
          if (synth && soundOn) audio.note(pitch);
          flashKeys(note, keyIndex, keyId, midiNote, true, true, at);
          showRunProgress();
          return;
        }
        runMs = (int) Math.min(600000L, runTimes[runStep - 1] - runTimes[0]);
        even = Progress.evenness(runTimes);
        slowGap = Progress.longestGap(runTimes);
        // The reaction time of a run is how long it took to find the starting key.
        pressedAt = runTimes[0];
      }
      // A wrong note ends the attempt: the run starts again from the first key.
      runStep = 0;
    }
    int el = (int) Math.max(80L, pressedAt - startMs);
    // Sound first: everything below (stats, saving, redrawing) would otherwise delay it.
    if (soundOn) {
      if (!ok) audio.miss(48 + semi);
      else if (synth) audio.note(pitch);
    }
    // A right key that is still to be checked for the hand and finger is answered at once, but quietly: the
    // flourish is for when the glasses have said it was played as asked, and is not given and then taken back.
    flashKeys(note, keyIndex, keyId, midiNote, ok, ok && holdNumber != 0, at);
    // The card at the keys answers in the same frame as the effect; the stats below can follow.
    if (studio != null) studio.guideAnswered(ok, ok ? Ui.seconds(runMs >= 0 ? runMs : el) : null, ok && runMs < 0 && Progress.paced(el, mode()) < Ui.FAST_MS);
    buzz(ok);
    log(from + " key " + note + ", asked for " + curNote + (noFinger() ? "" : " with finger " + curFinger)
        + (bothHands ? ", both hands" : curRight ? ", right hand" : ", left hand") + ", " + (ok ? "right" : "wrong") + ", " + el + " ms"
        + (gap >= 0 ? ", hands " + gap + " ms apart" : "") + (runMs >= 0 ? ", run " + runMs + " ms, evenness " + even : "")
        + ", handled " + (handledAt - Math.min(at, handledAt)) + " ms after it arrived");
    Press press = new Press(note, keyId, midiNote, ok, el, gap, runMs, even, slowGap, leftLed, runExpected, handledAt, holdNumber);
    if (ok && holdNumber != 0) {
      // The right key. Which hand and finger played it is seen a third of a second on, and it is scored
      // then: as right if they were the ones asked for or could not be told, as wrong if they plainly were not.
      awaiting = true;
      held = press;
      ui.removeCallbacks(heldTooLong);
      ui.postDelayed(heldTooLong, HELD_MS);
      return;
    }
    score(press, AS_ASKED);
  }

  /** A key press of a round as it was when the key went down, so that it can be scored a moment later. */
  private static final class Press {
    final String note, runExpected;
    final int keyId, midiNote, el, gap, runMs, even, slowGap, number;
    final boolean ok, leftLed;
    final long at;

    Press(String note, int keyId, int midiNote, boolean ok, int el, int gap, int runMs, int even, int slowGap, boolean leftLed, String runExpected, long at, int number) {
      this.note = note; this.keyId = keyId; this.midiNote = midiNote; this.ok = ok; this.el = el; this.gap = gap; this.runMs = runMs; this.even = even;
      this.slowGap = slowGap; this.leftLed = leftLed; this.runExpected = runExpected; this.at = at; this.number = number;
    }
  }

  /** No word came from the finger check about a right key that was waiting for it: the key is scored as it was played. */
  private final Runnable heldTooLong = () -> {
    Press press = held;
    if (press == null) return;
    held = null;
    log("no word from the finger check about the last key, scored as it was played");
    if (!running) return;
    score(press, AS_ASKED);
    if (studio != null) studio.updateCue();
  };

  /**
   * Scores a press: into the stats, the round and the feedback, and on to the next prompt after a right
   * one. {@code fault} is what the finger check had against a right key, the hand or the finger that played
   * it; such a press is wrong like a wrong note, and like one it leaves the prompt up to be played again.
   */
  private void score(Press press, int fault) {
    final String note = press.note;
    final int keyId = press.keyId, el = press.el, gap = press.gap, runMs = press.runMs, even = press.even, slowGap = press.slowGap;
    final int strikeMidi = press.midiNote >= 0 ? press.midiNote : keyId >= 1000 && keyId < 2000 ? StudioKeys.semitoneOfWhite(keyId - 1000) : -1;
    final boolean leftLed = press.leftLed;
    final String runExpected = press.runExpected;
    final boolean ok = press.ok && fault == AS_ASKED;
    if (ok && press.number != 0 && studio != null && running && strikeMidi >= 0) {
      // The key was right and so were the hand and finger: now it is celebrated.
      studio.showGuideStrike(strikeMidi, Strike.RIGHT, -1);
    }
    // Where this key stood before the press, so the feedback can say how the press compares.
    List<Rep> before = StatsStore.forMode(history, mode());
    int baseline = Progress.baseline(before, curNote);
    Progress.Mastery was = Progress.mastery(before, curNote);
    int todayBefore = Progress.correctOn(history, Progress.dayKey(System.currentTimeMillis()));
    // A prompt is missed once, however many more wrong keys are played for it: only its first miss is saved.
    PromptPicker learnt = picker();
    int key = curKeyIndex(curNote);
    if (ok || !promptMissed) record(ok, el, gap, runMs, even);
    if (ok) learnt.answered(curRight, noFinger() ? 0 : curFinger, key, !promptMissed, el, rng);
    else promptMissed = true;
    Progress.Mastery now = Progress.mastery(StatsStore.forMode(history, mode()), curNote);
    int momentumBefore = round.momentum;
    round.momentum = Progress.momentumAfter(round.momentum, ok, ok && Progress.isQuick(el, baseline, mode()));
    String shownCur = StatsStore.noteDisplay(curNote);
    String shownNote = StatsStore.noteDisplay(note);

    if (!ok) {
      round.missed(key);
      if (fault != AS_ASKED) {
        // The key was right and has been answered as right; the hand or the finger was not. The prompt is open again.
        if (fault == WRONG_HAND) round.againHand++; else round.againFinger++;
        turnedDown++;
        awaiting = false;
        buzz(false);
        say(fault == WRONG_HAND
            ? getString(R.string.feedback_again_hand, shownCur, getString(curRight ? R.string.hand_right_word : R.string.hand_left_word))
            : getString(R.string.feedback_again_finger, shownCur, curFinger), false);
      } else {
        say(noFinger()
            ? getString(R.string.feedback_wrong_letters, shownNote, shownCur)
            : bothHands ? getString(R.string.feedback_wrong_both, shownNote, shownCur, curFinger)
            : runExpected != null ? getString(R.string.feedback_run_wrong, shownNote, runExpected, shownCur)
            : runs ? getString(R.string.feedback_wrong_letters, shownNote, shownCur)
            : getString(R.string.feedback_wrong_finger, shownNote, shownCur, getString(curRight ? R.string.hand_right_word : R.string.hand_left_word), curFinger), false);
      }
      badgeShake.setStartValue(Ui.dp(this, 14)).start();
      updateRoundHeader();
      if (studio != null) studio.guideCoach(round.momentum, Progress.MOMENTUM_MAX, null);
      return;
    }

    awaiting = true;
    round.answered(key, el, gap, runMs, even);
    // After a run the clock shows how long the nine notes took; everywhere else, the reaction time.
    tvTimer.setText(Ui.seconds(runMs >= 0 ? runMs : el));
    tvTimer.setTextColor(runMs >= 0 ? Ui.attr(this, com.google.android.material.R.attr.colorOnSurface) : Ui.tierColor(this, Progress.paced(el, mode())));

    String[] levels = getResources().getStringArray(R.array.level_names);
    boolean celebrate = false;
    int milestoneKind = -1;
    // The same in a few words, for the card at the keys, where the line above the prompt is out of sight.
    String cheer = null;
    if (todayBefore + 1 == dailyGoal) {
      say(getString(R.string.feedback_goal, dailyGoal), true);
      cheer = getString(R.string.card_goal);
      celebrate = true;
      milestoneKind = 3;
    } else if (now.level > was.level && was.level != Progress.NEW) {
      say(getString(R.string.feedback_level_up, shownCur, levels[now.level]), true);
      round.levelUps.add(getString(R.string.summary_key_time, shownCur, levels[now.level]));
      cheer = getString(R.string.card_level, shownCur, levels[now.level]);
      celebrate = true;
      milestoneKind = 2;
    } else if (now.level > was.level) {
      say(getString(R.string.feedback_first_level, shownCur, levels[now.level]), true);
    } else if (was.correctCount >= Progress.MIN_FOR_BEST && el < was.bestMs) {
      say(getString(R.string.feedback_best, shownCur), true);
      cheer = getString(R.string.card_best, shownCur);
      celebrate = true;
      milestoneKind = 1;
    } else if (even >= Progress.EVEN_GOOD) {
      say(getString(R.string.feedback_run_even, even), true);
    } else if (runMs >= 0) {
      // Uneven: point at the place the hand hesitated.
      say(getString(R.string.feedback_run_uneven, even, RUN_FINGER[slowGap], RUN_FINGER[slowGap + 1]), false);
    } else if (gap > Progress.TOGETHER_MS) {
      // The hands were measurably apart: say which one to wait for.
      say(getString(leftLed ? R.string.feedback_left_led : R.string.feedback_right_led, gap), false);
    } else if (gap >= 0 && baseline > 0 && Math.abs(baseline - el) < 100) {
      say(getString(R.string.feedback_together), true);
    } else if (gap >= 0 && baseline > 0) {
      say(getString(baseline > el ? R.string.feedback_together_faster : R.string.feedback_together_slower, Ui.seconds(Math.abs(baseline - el))), baseline > el);
    } else if (gap >= 0) {
      say(getString(R.string.feedback_together_first, Ui.seconds(el)), true);
    } else if (baseline == 0) {
      int judged = Progress.paced(el, mode());
      say(getString(R.string.feedback_correct, getString(Ui.tierLabel(judged)), Ui.seconds(el)), judged < Ui.FAST_MS);
    } else if (baseline - el >= 100) {
      say(getString(R.string.feedback_faster, Ui.seconds(baseline - el), shownCur), true);
    } else if (el - baseline >= 100) {
      say(getString(R.string.feedback_slower, Ui.seconds(el - baseline), shownCur), false);
    } else {
      say(getString(R.string.feedback_usual, shownCur), true);
    }
    if (cheer == null && round.momentum == Progress.MOMENTUM_MAX && momentumBefore < Progress.MOMENTUM_MAX) {
      cheer = getString(R.string.card_momentum);
      milestoneKind = 0;
    }
    if (studio != null) studio.guideCoach(round.momentum, Progress.MOMENTUM_MAX, cheer);
    pop(celebrate ? 1.3f : 1.14f);
    if (celebrate) {
      celebrate();
    }
    if (milestoneKind >= 0 && soundOn) {
      final int chimeKind = milestoneKind;
      afterAnswer(() -> studioMilestoneChime(chimeKind), 100L);
    }
    updateRoundHeader();
    if (studio != null && celebrate && strikeMidi >= 0) studio.showGuideStrike(strikeMidi, Strike.MILESTONE);

    final boolean roundOver = roundLength > 0 && round.done >= roundLength;
    // Timed from the key, so that a press that waited for the finger check moves on no later than any other.
    long since = Math.max(0L, SystemClock.elapsedRealtime() - press.at);
    afterAnswer(() -> {
      if (!running) return;
      if (roundOver) stop(); else nextCard();
    }, Math.max(0L, (roundOver ? 900L : runs ? 800L : 460L) - since));
  }

  /** Confetti from the middle of the prompt badge. */
  private void celebrate() {
    int[] at = new int[2], origin = new int[2];
    badge.getLocationInWindow(at);
    burst.getLocationInWindow(origin);
    burst.burst(at[0] - origin[0] + badge.getWidth() / 2f, at[1] - origin[1] + badge.getHeight() / 2f);
  }

  private void showSummary() {
    showingSummary = true;
    int avg = round.average();
    String key = LAST_ROUND[mode()];
    int last = prefs.getInt(key, 0);
    // A round cut short after a few keys isn't a fair benchmark for the next one.
    if (round.done >= Math.min(10, roundLength <= 0 ? 10 : roundLength)) prefs.edit().putInt(key, avg).apply();

    ((TextView) findViewById(R.id.tvSummaryAvg)).setText(Ui.seconds(avg));
    ((TextView) findViewById(R.id.tvSummaryAvg)).setTextColor(Ui.tierColor(this, Progress.paced(avg, mode())));
    ((TextView) findViewById(R.id.tvSummaryCount)).setText(getResources().getQuantityString(runs ? R.plurals.round_count_runs : R.plurals.round_count, round.done, round.done));
    TextView verdict = findViewById(R.id.tvSummaryVerdict);
    boolean improved = last > 0 && last - avg >= 50;
    verdict.setText(last == 0 ? getString(R.string.round_first)
        : improved ? getString(R.string.round_faster, Ui.seconds(last - avg))
        : avg - last >= 50 ? getString(R.string.round_slower, Ui.seconds(avg - last))
        : getString(R.string.round_level));
    verdict.setTextColor(improved ? ContextCompat.getColor(this, R.color.tier_fast) : Ui.attr(this, com.google.android.material.R.attr.colorOnSurface));

    LinearLayout rows = findViewById(R.id.summaryRows);
    rows.removeAllViews();
    if (isSprint()) {
      int best = prefs.getInt("sprintBest" + mode(), round.done);
      summaryRow(rows, 95, R.string.summary_sprint_best, sprintNewBest
          ? getString(R.string.sprint_new_best)
          : getString(R.string.summary_sprint_best_value, best));
    }
    if (round.weekAvgAtStart > 0) {
      int d = round.weekAvgAtStart - avg;
      summaryRow(rows, 50, R.string.summary_week, Math.abs(d) < 50 ? Ui.seconds(round.weekAvgAtStart)
          : getString(d > 0 ? R.string.summary_week_faster : R.string.summary_week_slower, Ui.seconds(round.weekAvgAtStart), Ui.seconds(Math.abs(d))));
    }
    summaryRow(rows, 90, R.string.summary_accuracy, getString(R.string.percent, round.accuracy()));
    // Whether they stood as right or were asked for again, they were the right key played not as asked.
    int otherHand = round.wrongHand + round.againHand, otherFinger = round.wrongFinger + round.againFinger;
    if (otherHand > 0) {
      summaryRow(rows, 85, R.string.summary_wrong_hand, getResources().getQuantityString(R.plurals.summary_wrong_hand_value, otherHand, otherHand));
    }
    if (otherFinger > 0) {
      summaryRow(rows, 84, R.string.summary_wrong_finger, getResources().getQuantityString(R.plurals.summary_wrong_finger_value, otherFinger, otherFinger));
    }
    int fastest = round.fastest(), slowest = round.slowest();
    int typicalGap = Progress.median(round.gaps);
    if (typicalGap >= 0) {
      int together = 0;
      for (int g : round.gaps) if (g <= Progress.TOGETHER_MS) together++;
      summaryRow(rows, 80, R.string.summary_hands, getString(R.string.summary_hands_value, typicalGap, together, round.gaps.size()));
    }
    int typicalEven = Progress.median(round.even);
    if (typicalEven >= 0) {
      summaryRow(rows, 80, R.string.summary_even, getString(R.string.percent, typicalEven));
      summaryRow(rows, 60, R.string.summary_run_time, Ui.seconds(Progress.median(round.runMs)));
    }
    // Modes with rows of their own drop the fastest key (and Runs the slowest too) to keep the card the same height.
    boolean spread = fastest >= 0 && fastest != slowest && typicalEven < 0;
    String[] keyNames = blackKeys ? StatsStore.BLACK_DISPLAY : WHITE;
    if (spread && typicalGap < 0) {
      summaryRow(rows, 40, R.string.summary_fastest, getString(R.string.summary_key_time, keyNames[fastest], Ui.seconds(round.keyAverage(fastest))));
    }
    if (spread) {
      summaryRow(rows, 70, R.string.summary_work_on, getString(R.string.summary_key_time, keyNames[slowest], Ui.seconds(round.keyAverage(slowest))));
    }
    if (!round.levelUps.isEmpty()) summaryRow(rows, 30, R.string.summary_levels, String.join(", ", round.levelUps));
    // The pointer to the next mode leads the list and is the one row that is never dropped for space.
    int next = nextStep();
    if (next >= 0) {
      View row = summaryRow(rows, Integer.MAX_VALUE, R.string.summary_next, getString(MODE_NAME[next]));
      ((TextView) row.findViewById(R.id.summaryValue)).setTextColor(ContextCompat.getColor(this, R.color.tier_fast));
      rows.removeView(row);
      rows.addView(row, 0);
    }

    promptContent.setVisibility(View.GONE);
    summaryContent.setVisibility(View.VISIBLE);
    fitSummary();
    summaryContent.post(this::fitSummary);
    summaryContent.announceForAccessibility(getString(R.string.round_complete) + ". " + verdict.getText());
    if (improved) summaryContent.post(() -> burst.burst(burst.getWidth() / 2f, burst.getHeight() * 0.3f));
  }

  /** @param priority when the card is too short for every row, the lowest priority goes first. */
  private View summaryRow(LinearLayout rows, int priority, int label, String value) {
    View row = getLayoutInflater().inflate(R.layout.row_summary, rows, false);
    ((TextView) row.findViewById(R.id.summaryLabel)).setText(label);
    ((TextView) row.findViewById(R.id.summaryValue)).setText(value);
    row.setTag(priority);
    rows.addView(row);
    return row;
  }

  /** Drops the least important rows until the summary fits its card, so nothing is ever cut off at the bottom. */
  private void fitSummary() {
    int w = summaryContent.getWidth(), h = summaryContent.getHeight();
    if (!showingSummary || w == 0 || h == 0) return;
    // On a phone the card stretches to hold the summary and pushes the buttons off the screen instead; count that too.
    int viewport = pagePractice.getHeight() - pagePractice.getPaddingTop() - pagePractice.getPaddingBottom();
    h -= Math.max(0, practiceContent.getHeight() - viewport);
    LinearLayout rows = findViewById(R.id.summaryRows);
    while (true) {
      summaryContent.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
      if (summaryContent.getMeasuredHeight() <= h) break;
      View drop = null;
      for (int i = 0; i < rows.getChildCount(); i++) {
        View row = rows.getChildAt(i);
        int pr = (Integer) row.getTag();
        if (pr != Integer.MAX_VALUE && (drop == null || pr < (Integer) drop.getTag())) drop = row;
      }
      if (drop == null) break;
      rows.removeView(drop);
    }
    summaryContent.requestLayout();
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

  /** While a run is under way the feedback line shows its nine notes, with the ones already played picked out. */
  private void showRunProgress() {
    int dir = curRight ? 1 : -1, start = idxOf(curNote);
    android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
    for (int i = 0; i < RUN_OFFSET.length; i++) {
      if (i > 0) sb.append("  ");
      int from = sb.length();
      sb.append(WHITE[((start + dir * RUN_OFFSET[i]) % 7 + 7) % 7]);
      if (i < runStep) {
        sb.setSpan(new android.text.style.ForegroundColorSpan(curRight ? colorPrimary : colorTertiary), from, sb.length(), 0);
        sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), from, sb.length(), 0);
      }
    }
    tvFeedback.setTextColor(Ui.withAlpha(colorOnSurfaceVariant, 0x99));
    tvFeedback.setText(sb);
  }

  private void record(boolean ok, int el, int gap, int runMs, int even) {
    Rep r = new Rep(System.currentTimeMillis(), mode(), curRight, noFinger() ? 0 : curFinger, curNote, el, ok, gap, runMs, even, true);
    history.add(r);
    // Saved off the main thread: a slow moment on the storage must not hold up the next note or the next frame.
    final File file = historyFile;
    statsWriter.execute(() -> {
      if (!StatsStore.append(file, r)) ui.post(this::saveAllStats);
    });
    updateStats();
  }

  /** Writes the whole history out again, in turn behind any presses still being saved. */
  private void saveAllStats() {
    // A retry that comes back after the app has closed has nowhere to go; the next start reads what was saved.
    if (statsWriter.isShutdown()) return;
    final List<Rep> snapshot = new ArrayList<>(history);
    final File file = historyFile;
    statsWriter.execute(() -> StatsStore.saveAll(file, snapshot));
  }

  /** Waits a moment for presses still being saved, so leaving the app cannot lose the last one. */
  private void flushStats() {
    try {
      statsWriter.submit(() -> { }).get(800, java.util.concurrent.TimeUnit.MILLISECONDS);
    } catch (Exception e) {
      log("stats still being saved when the app left view: " + e);
    }
  }

  // ---------------------------------------------------------------- Progress

  private void setUpProgress() {
    statsModeGroup.check(STATS_BUTTON[statsMode]);
    statsModeGroup.addOnButtonCheckedListener((g, id, checked) -> {
      int m = indexOf(STATS_BUTTON, id);
      if (checked && m != statsMode) { statsMode = m; renderProgress(); }
    });
    trendRecent.setEmptyText(getString(R.string.recent_empty));
    trendWeekly.setEmptyText(getString(R.string.weekly_empty));
    trendDays.setEmptyText(getString(R.string.days_empty));
    LayoutInflater inf = getLayoutInflater();
    int gap = getResources().getDimensionPixelSize(R.dimen.space_xs);
    for (int i = 0; i < masteryCells.length; i++) {
      masteryCells[i] = inf.inflate(R.layout.row_mastery, masteryRows, false);
      masteryRows.addView(masteryCells[i]);
    }
    for (int i = 0; i < 5; i++) fingerCells[i] = addCell(inf, rowFingers, String.valueOf(i + 1), i == 4 ? 0 : gap);
    btnStatsSync = findViewById(R.id.btnStatsSync);
    btnStatsSyncNow = findViewById(R.id.btnStatsSyncNow);
    tvStatsSync = findViewById(R.id.tvStatsSync);
    btnStatsSync.setOnClickListener(v -> toggleStatsSync());
    btnStatsSyncNow.setOnClickListener(v -> updateStatsCopy(true, STATS_REPORT_SYNCED));
    showStatsCopy();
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
        : ContextCompat.getColor(this, Ui.tierContainer(Progress.paced(avgMs, statsMode))));
    cell.setBackground(bg);
    ((TextView) cell.findViewById(R.id.cellValue)).setText(avgMs == 0 ? getString(R.string.dash) : Ui.secondsShort(avgMs));
  }

  private void updateStats() {
    List<Rep> mine = StatsStore.forMode(history, mode());
    recent = new ArrayList<>(mine.subList(Math.max(0, mine.size() - RECENT), mine.size()));
    updateDaily();
    // The Progress screen is rebuilt when it is opened, so there is no need to redraw it on every press.
    if (pageProgress.getVisibility() == View.VISIBLE) renderProgress();
  }

  /** The lesson's five levels, measured across every mode, so the card reads the same whichever tab is open. */
  private void renderLesson() {
    LinearLayout rows = findViewById(R.id.lessonRows);
    rows.removeAllViews();
    String[] names = getResources().getStringArray(R.array.lesson_names);
    Progress.Step[] steps = Progress.lesson(history);
    for (int i = 0; i < steps.length; i++) {
      Progress.Step s = steps[i];
      String value = !s.started ? getString(R.string.lesson_not_started)
          : s.mastered() ? getString(R.string.lesson_mastered)
          : getResources().getQuantityString(i == 4 ? R.plurals.lesson_runs : R.plurals.lesson_keys, s.total, s.done, s.total);
      View row = getLayoutInflater().inflate(R.layout.row_summary, rows, false);
      ((TextView) row.findViewById(R.id.summaryLabel)).setText(names[i]);
      TextView v = row.findViewById(R.id.summaryValue);
      v.setText(value);
      v.setTextColor(!s.started ? colorOnSurfaceVariant : s.mastered() ? ContextCompat.getColor(this, R.color.tier_fast)
          : Ui.attr(this, com.google.android.material.R.attr.colorOnSurface));
      rows.addView(row);
    }
  }

  private void renderProgress() {
    renderLesson();
    List<Rep> mine = StatsStore.forMode(history, statsMode);
    List<Rep> latest = mine.subList(Math.max(0, mine.size() - RECENT), mine.size());
    List<Integer> ms = new ArrayList<>();
    for (Rep r : latest) if (r.correct) ms.add(r.ms);

    long now = System.currentTimeMillis(), week = 7 * 86400000L;
    int thisWeek = Progress.averageBetween(mine, now - week, Long.MAX_VALUE);
    int lastWeek = Progress.averageBetween(mine, now - 2 * week, now - week);
    kpiWeek.setText(thisWeek == 0 ? getString(R.string.dash) : Ui.seconds(thisWeek));
    kpiWeekNote.setVisibility(thisWeek > 0 && lastWeek > 0 ? View.VISIBLE : View.GONE);
    if (thisWeek > 0 && lastWeek > 0) {
      int d = lastWeek - thisWeek;
      kpiWeekNote.setText(Math.abs(d) < 30 ? getString(R.string.week_level)
          : getString(d > 0 ? R.string.week_faster : R.string.week_slower, Ui.seconds(Math.abs(d))));
      kpiWeekNote.setTextColor(d >= 30 ? ContextCompat.getColor(this, R.color.tier_fast) : colorOnSurfaceVariant);
    }
    kpiAccuracy.setText(latest.isEmpty() ? getString(R.string.dash) : getString(R.string.percent, ms.size() * 100 / latest.size()));
    tvNextPractice.setText(adviceSentence(Progress.recommend(history, statsMode)));
    renderWeeklyTrend(mine, now);
    trendRecent.setValues(new ArrayList<>(ms.subList(Math.max(0, ms.size() - 25), ms.size())), statsMode);

    String[] levels = getResources().getStringArray(R.array.level_names);
    String[] keys = statsMode == StatsStore.BLACK ? StatsStore.BLACK_NOTES : WHITE;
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
        detail.setText(getResources().getQuantityString(R.plurals.mastery_new, need, need));
        next.setText("");
      } else {
        detail.setText(getString(R.string.mastery_detail, Ui.seconds(m.typicalMs), Ui.seconds(m.bestMs)));
        next.setText(m.level == Progress.REFLEX ? getString(R.string.mastery_top)
            : getString(R.string.mastery_next, Ui.seconds(m.toNextMs), levels[m.level + 1]));
      }
      row.setContentDescription(StatsStore.noteSpoken(keyNote) + ", " + levels[m.level] + ". " + detail.getText());
    }
    for (int f = 1; f <= 5; f++) setCell(fingerCells[f - 1], TrainerAudioStore.avgFinger(latest, f));
    // Speed by finger means nothing where no finger is asked for, or where it is always the thumb.
    boolean statsNoFinger = statsMode == StatsStore.LETTERS || statsMode == StatsStore.RUNS || statsMode == StatsStore.BLACK;
    tvByFinger.setVisibility(statsNoFinger ? View.GONE : View.VISIBLE);
    rowFingers.setVisibility(statsNoFinger ? View.GONE : View.VISIBLE);
    tvRecentNote.setVisibility(statsNoFinger ? View.GONE : View.VISIBLE);
    tvRecentNote.setText(getString(R.string.recent_note, RECENT));

    // Both hands and Runs each have a second measure of their own.
    boolean statsBoth = statsMode == StatsStore.BOTH, statsRuns = statsMode == StatsStore.RUNS;
    handsCard.setVisibility(statsBoth || statsRuns ? View.VISIBLE : View.GONE);
    int good = ContextCompat.getColor(this, R.color.tier_fast), plain = Ui.attr(this, com.google.android.material.R.attr.colorOnSurface);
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
      kpiGap.setText(typical < 0 ? getString(R.string.dash) : getString(R.string.gap_ms, typical));
      kpiGap.setTextColor(typical >= 0 && typical <= Progress.TOGETHER_MS ? good : plain);
      kpiGapNote.setText(typical < 0 ? getString(R.string.gap_note_empty) : getString(R.string.gap_note, together, measured));
    } else if (statsRuns) {
      int typical = Progress.typical(mine, Progress.GAP_WINDOW, r -> r.evenness);
      int time = Progress.typical(mine, Progress.GAP_WINDOW, r -> r.runMs);
      kpiGapLabel.setText(R.string.kpi_even);
      kpiGap.setText(typical < 0 ? getString(R.string.dash) : getString(R.string.percent, typical));
      kpiGap.setTextColor(typical >= Progress.EVEN_GOOD ? good : plain);
      kpiGapNote.setText(typical < 0 ? getString(R.string.even_note_empty) : getString(R.string.even_note, Ui.seconds(time)));
    }

    List<StatsStore.Day> days = StatsStore.days(mine);
    tvDaysSummary.setText(days.isEmpty()
        ? getString(R.string.days_none)
        : getResources().getQuantityString(R.plurals.days_summary, days.size(), mine.size(), days.size()));
    List<Integer> dayAvg = new ArrayList<>();
    for (int i = Math.max(0, days.size() - 30); i < days.size(); i++) if (days.get(i).correct > 0) dayAvg.add(days.get(i).avgMs());
    trendDays.setValues(dayAvg, statsMode);

    dayRows.removeAllViews();
    LayoutInflater inf = getLayoutInflater();
    for (int i = days.size() - 1; i >= Math.max(0, days.size() - 7); i--) {
      StatsStore.Day d = days.get(i);
      View row = inf.inflate(R.layout.row_day, dayRows, false);
      ((TextView) row.findViewById(R.id.dayDate)).setText(dayLabel(d.date));
      ((TextView) row.findViewById(R.id.dayDetail)).setText(getResources().getQuantityString(R.plurals.day_row_detail, d.reps, d.reps, d.accuracy()));
      TextView avg = row.findViewById(R.id.dayAvg);
      if (d.correct == 0) { avg.setText(R.string.dash); avg.setTextColor(colorOnSurfaceVariant); }
      else { avg.setText(Ui.seconds(d.avgMs())); avg.setTextColor(Ui.tierColor(this, Progress.paced(d.avgMs(), statsMode))); }
      dayRows.addView(row);
    }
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
          ? getString(R.string.weekly_one_current, Ui.seconds(only.medianMs))
          : getString(R.string.weekly_one_past, weekLabel(only.startMs, -1), Ui.seconds(only.medianMs)));
      tvWeeklySummary.setTextColor(colorOnSurfaceVariant);
    } else {
      int delta = Progress.weekDeltaMs(weeks);
      Progress.Week first = weeks.get(0), last = weeks.get(weeks.size() - 1);
      if (Math.abs(delta) < 30) {
        tvWeeklySummary.setText(getString(R.string.weekly_steady, weeks.size(), Ui.seconds(last.medianMs)));
        tvWeeklySummary.setTextColor(colorOnSurfaceVariant);
      } else {
        tvWeeklySummary.setText(getString(delta > 0 ? R.string.weekly_faster : R.string.weekly_slower,
            weeks.size(), Ui.seconds(Math.abs(delta)), Ui.seconds(first.medianMs), Ui.seconds(last.medianMs)));
        tvWeeklySummary.setTextColor(delta > 0 ? ContextCompat.getColor(this, R.color.tier_fast) : colorOnSurfaceVariant);
      }
    }
  }

  private String weekLabel(long startMs, long currentWeekStart) {
    if (currentWeekStart > 0 && startMs == currentWeekStart) return getString(R.string.week_this_short);
    return new SimpleDateFormat("MMM d", Locale.getDefault()).format(new Date(startMs));
  }

  private String modeLabel(int mode) {
    if (mode == StatsStore.LETTERS) return getString(R.string.mode_letters);
    if (mode == StatsStore.FINGER) return getString(R.string.mode_finger);
    if (mode == StatsStore.BOTH) return getString(R.string.mode_both);
    if (mode == StatsStore.BLACK) return getString(R.string.mode_black);
    return getString(R.string.mode_runs);
  }

  private String adviceSentence(Progress.Advice a) {
    String hand = getString(a.rightHand ? R.string.hand_right_word : R.string.hand_left_word);
    String otherHand = getString(a.rightHand ? R.string.hand_left_word : R.string.hand_right_word);
    switch (a.kind) {
      case Progress.Advice.START:
        return getString(R.string.next_practice_start, modeLabel(a.mode));
      case Progress.Advice.NEXT_HAND:
        return getString(R.string.next_practice_next_hand, otherHand, modeLabel(a.mode), hand);
      case Progress.Advice.EVENNESS:
        return getString(R.string.next_practice_evenness, hand, a.metric, Progress.EVEN_GOOD);
      case Progress.Advice.HANDS_GAP:
        return getString(R.string.next_practice_hands_gap, a.metric);
      case Progress.Advice.ADVANCE:
        return getString(R.string.next_practice_advance, modeLabel(a.mode), modeLabel(a.nextMode));
      case Progress.Advice.KEEP_SHARP:
        return getString(a.mode == StatsStore.BLACK ? R.string.next_practice_black_keep_sharp : R.string.next_practice_keep_sharp);
      default:
        boolean hasTime = a.typicalMs > 0;
        boolean hasMiss = a.missPct >= 15;
        String shown = StatsStore.noteDisplay(a.note);
        if (a.mode == StatsStore.LETTERS || a.mode == StatsStore.BLACK) {
          if (a.hasHand) {
            if (hasTime && hasMiss) return getString(R.string.next_practice_letter_hand_miss, shown, hand, Ui.seconds(a.typicalMs), a.missPct);
            if (hasTime) return getString(R.string.next_practice_letter_hand, shown, hand, Ui.seconds(a.typicalMs));
            return getString(R.string.next_practice_letter_hand_plain, shown, hand);
          }
          if (hasTime && hasMiss) return getString(R.string.next_practice_letter_miss, shown, Ui.seconds(a.typicalMs), a.missPct);
          if (hasTime) return getString(R.string.next_practice_letter, shown, Ui.seconds(a.typicalMs));
          return getString(R.string.next_practice_letter_plain, shown);
        }
        if (a.mode == StatsStore.FINGER) {
          if (hasTime && hasMiss) return getString(R.string.next_practice_finger_miss, hand, a.finger, shown, Ui.seconds(a.typicalMs), a.missPct);
          if (hasTime) return getString(R.string.next_practice_finger, hand, a.finger, shown, Ui.seconds(a.typicalMs));
          return getString(R.string.next_practice_finger_plain, hand, a.finger, shown);
        }
        if (a.mode == StatsStore.BOTH) {
          if (hasTime && hasMiss) return getString(R.string.next_practice_both_miss, a.finger, shown, Ui.seconds(a.typicalMs), a.missPct);
          if (hasTime) return getString(R.string.next_practice_both, a.finger, shown, Ui.seconds(a.typicalMs));
          return getString(R.string.next_practice_both_plain, a.finger, shown);
        }
        if (hasTime) return getString(R.string.next_practice_run_start, hand, shown, Ui.seconds(a.typicalMs));
        return getString(R.string.next_practice_run_start_plain, hand, shown);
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

  /** Asks for the Bluetooth permission if needed, then lists nearby MIDI keyboards to choose from. */
  private void connectBluetooth() {
    if (midi == null) return;
    if (!BluetoothMidi.granted(this)) { bluetoothPermission.launch(BluetoothMidi.permissions()); return; }
    if (!BluetoothMidi.on(this)) { snack(getString(R.string.bt_off)); return; }
    BluetoothMidi.pick(this, (device, name) -> {
      prefs.edit().putString("bluetoothKeyboard", device.getAddress()).apply();
      snack(getString(R.string.bt_connecting, name));
      midi.openBluetooth(device, plainName(device, name), ok -> {
        log("connecting to " + name + (ok ? " worked" : " did not work"));
        snack(getString(ok ? R.string.bt_connected : R.string.bt_failed, name));
      });
    });
  }

  /** Quietly tries the Bluetooth keyboard used last time, so it only has to be chosen once. */
  private void reconnectBluetooth() {
    android.bluetooth.BluetoothDevice last = BluetoothMidi.remembered(this, prefs.getString("bluetoothKeyboard", null));
    log(last == null ? "no Bluetooth keyboard to go back to (none chosen yet, Bluetooth off, or no permission)" : "going back to the Bluetooth keyboard used last time");
    if (last != null && midi != null) midi.openBluetooth(last, plainName(last, null), ok -> {});
  }

  /** The keyboard's own name, without anything the picker added to it. */
  @android.annotation.SuppressLint("MissingPermission")
  private String plainName(android.bluetooth.BluetoothDevice device, String shown) {
    String name = null;
    try { name = device.getName(); } catch (SecurityException ignored) {}
    return name != null && !name.isEmpty() ? name : shown != null ? shown : getString(R.string.bt_keyboard);
  }

  private void snack(String msg) {
    Snackbar.make(pages, msg, Snackbar.LENGTH_LONG).show();
    // With the window put away in the spatial studio there is nowhere for that to be read: the console says it.
    if (studio != null) studio.heard(msg);
  }

  private static void log(String line) { DiagLog.log("app", line); }

  private String versionText() {
    try {
      android.content.pm.PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
      return info.versionName + " (" + androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info) + ")";
    } catch (Exception e) {
      return "unknown";
    }
  }

  /** The record with a description of this device on top, which is what makes it readable away from the device. */
  private String diagnosticHeader() {
    android.content.pm.PackageManager pm = getPackageManager();
    StringBuilder sb = new StringBuilder("Piano Finger Reflex Trainer diagnostic log\n");
    sb.append("Written ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date())).append('\n');
    sb.append("App ").append(versionText()).append('\n');
    sb.append("Device ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" (").append(Build.DEVICE)
        .append("), Android ").append(Build.VERSION.RELEASE).append(", API ").append(Build.VERSION.SDK_INT).append('\n');
    sb.append("XR: OpenXR ").append(yes(pm.hasSystemFeature("android.software.xr.api.openxr")))
        .append(", spatial ").append(yes(pm.hasSystemFeature("android.software.xr.api.spatial")))
        .append(", hand tracking ").append(yes(pm.hasSystemFeature("android.hardware.xr.input.hand_tracking")))
        .append(", permission to follow hands ").append(yes(ContextCompat.checkSelfPermission(this, HandTracker.PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED))
        .append(", permission to know the room again ").append(yes(ContextCompat.checkSelfPermission(this, KeyboardMemory.PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED))
        .append('\n');
    sb.append("Bluetooth: low energy ").append(yes(pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_BLUETOOTH_LE)))
        .append(", switched on ").append(yes(BluetoothMidi.on(this)))
        .append(", permission ").append(yes(BluetoothMidi.granted(this)))
        .append(", a keyboard remembered ").append(yes(prefs.getString("bluetoothKeyboard", null) != null)).append('\n');
    sb.append("MIDI: system service ").append(yes(pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_MIDI)))
        .append(", ").append(tvMidi == null ? "" : tvMidi.getText()).append('\n');
    if (tvMidiLog != null && tvMidiLog.length() > 0) sb.append(tvMidiLog.getText()).append('\n');
    sb.append("Practice: ").append(StatsStore.modeWord(mode())).append(", ").append(history.size()).append(" presses saved, round ")
        .append(running ? "running" : "not running").append(", finger recorder ").append(hands.getRunning() ? "on" : "off");
    File recording = hands.recording();
    if (recording != null) sb.append(", recording at checkpoint ").append(recording.length() / 1024).append(" KB");
    if (studio != null) sb.append("\nSpatial studio: ").append(studio.summary());
    sb.append("\n---- oldest first, newest last ----\n");
    return sb.toString();
  }

  private DiagnosticReport diagnosticReport() {
    return new DiagnosticReport(diagnosticHeader(), DiagLog.shared(), new ArrayList<>(history), hands.recordingForExport());
  }

  private static String yes(boolean b) { return b ? "yes" : "no"; }

  private void copyLog() {
    DiagLog record = DiagLog.shared();
    String top = DiagnosticReport.withUncleanExit(diagnosticHeader(), record == null ? null : record.uncleanExitReport());
    String text = top + (record == null ? "" : record.text());
    // The clipboard has a size limit. The newest part is the part that matters.
    if (text.length() > LOG_CLIP_CHARS) {
      int split = top.indexOf(DiagnosticReport.LOG_MARKER);
      String prefix = split >= 0 ? top.substring(0, split + 1) : text.substring(0, text.indexOf("----"));
      text = prefix + "---- the newest part only ----\n" + text.substring(text.length() - LOG_CLIP_CHARS);
    }
    ClipboardManager cm = getSystemService(ClipboardManager.class);
    if (cm == null) return;
    try {
      cm.setPrimaryClip(ClipData.newPlainText(getString(R.string.diag_title), text));
      // Android 13 and later show their own confirmation when something is copied.
      if (Build.VERSION.SDK_INT < 33) snack(getString(R.string.data_copied));
    } catch (RuntimeException e) {
      snack(getString(R.string.diag_copy_failed));
    }
    updateLogCopy();
  }

  private void shareLog() {
    DiagnosticReport report = diagnosticReport();
    io.execute(() -> {
      final File f;
      try {
        File dir = new File(getCacheDir(), "shared");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("share directory unavailable");
        String date = new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(new Date());
        f = File.createTempFile("piano-reflex-log-" + date + "-", ".txt", dir);
        try {
          report.writeTo(() -> new FileOutputStream(f));
        } catch (Exception e) {
          f.delete();
          throw e;
        }
      } catch (Exception e) {
        ui.post(() -> { if (!isFinishing() && !isDestroyed()) snack(getString(R.string.data_save_failed)); });
        return;
      }
      ui.post(() -> {
        if (isFinishing() || isDestroyed()) return;
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
        new ShareCompat.IntentBuilder(this)
            .setType("text/plain")
            .setStream(uri)
            .setSubject(getString(R.string.diag_title))
            .setChooserTitle(R.string.diag_share)
            .startChooser();
      });
    });
    updateLogCopy();
  }

  /** The first tap chooses a file, in Google Drive or anywhere else; after that the app keeps that file up to date. */
  private void saveLog() {
    String kept = prefs.getString(PREF_LOG_COPY, null);
    if (kept != null) {
      try { getContentResolver().releasePersistableUriPermission(Uri.parse(kept), LOG_COPY_FLAGS); } catch (RuntimeException ignored) {}
      prefs.edit().remove(PREF_LOG_COPY).remove(PREF_LOG_COPY_NAME).remove(PREF_LOG_UPDATED).apply();
      log("stopped keeping a copy of this record in a file");
      showLogCopy();
      return;
    }
    try { logLauncher.launch("piano-reflex-log.txt"); } catch (ActivityNotFoundException e) { snack(getString(R.string.data_no_app)); }
  }

  private void keepLogIn(Uri uri) {
    if (uri == null) return;
    boolean lasting = true;
    try { getContentResolver().takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION); } catch (RuntimeException e) { lasting = false; }
    String name = null;
    try (android.database.Cursor c = getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) name = c.getString(0);
    } catch (RuntimeException ignored) {
      // The file still works without a name to show.
    }
    log("this record is being saved to a file of the player's choosing" + (lasting ? ", and kept up to date" : ", once; that place does not allow later updates"));
    if (lasting) prefs.edit().putString(PREF_LOG_COPY, uri.toString()).putString(PREF_LOG_COPY_NAME, name).remove(PREF_LOG_UPDATED).apply();
    showLogCopy();
    writeLogTo(uri, lasting, true);
  }

  /** Brings the saved copy up to date, if the player asked for one. */
  void updateLogCopy() {
    String kept = prefs.getString(PREF_LOG_COPY, null);
    if (kept != null) writeLogTo(Uri.parse(kept), true, false);
  }

  private void writeLogTo(Uri uri, boolean keep, boolean report) {
    DiagnosticReport snapshot = diagnosticReport();
    logCopies.execute(() -> {
      if (keep && !uri.toString().equals(prefs.getString(PREF_LOG_COPY, null))) return;
      boolean ok = true;
      try {
        snapshot.writeTo(() -> {
          // The player may have stopped automatic copies while the final hand samples were arriving.
          if (keep && !uri.toString().equals(prefs.getString(PREF_LOG_COPY, null))) {
            throw new java.util.concurrent.CancellationException();
          }
          return getContentResolver().openOutputStream(uri, "wt");
        });
      } catch (java.util.concurrent.CancellationException e) {
        return;
      } catch (Exception e) {
        ok = false;
        log("could not update the saved diagnostic file (" + e.getClass().getSimpleName() + ")");
      }
      // The provider has accepted the file. Drive handles its own network sync.
      if (keep && uri.toString().equals(prefs.getString(PREF_LOG_COPY, null))) {
        prefs.edit().putLong(PREF_LOG_UPDATED, ok ? System.currentTimeMillis() : -1L).apply();
      }
      final boolean written = ok;
      ui.post(() -> {
        if (isFinishing() || isDestroyed()) return;
        showLogCopy();
        if (report) snack(getString(!written ? R.string.diag_save_failed : keep ? R.string.diag_saved : R.string.diag_saved_once));
      });
    });
  }

  private void showLogCopy() {
    if (btnDiagSave == null) return;
    boolean kept = prefs.getString(PREF_LOG_COPY, null) != null;
    btnDiagSave.setText(kept ? R.string.diag_save_stop : R.string.diag_save);
    tvDiag.setVisibility(kept ? View.VISIBLE : View.GONE);
    if (!kept) return;
    String name = prefs.getString(PREF_LOG_COPY_NAME, null);
    String status = getString(R.string.diag_saving, name != null && !name.isEmpty() ? name : getString(R.string.diag_file));
    long updated = prefs.getLong(PREF_LOG_UPDATED, 0L);
    if (updated < 0) status += "\n" + getString(R.string.diag_retry);
    if (updated > 0) {
      java.text.DateFormat format = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT);
      status += "\n" + getString(R.string.diag_updated, format.format(new Date(updated)));
    }
    tvDiag.setText(status);
  }

  private static final int STATS_REPORT_NONE = 0, STATS_REPORT_LINKED = 1, STATS_REPORT_SYNCED = 2;

  /** The first tap chooses a CSV file in Google Drive or Files; after that the app keeps it up to date automatically. */
  private void toggleStatsSync() {
    String kept = prefs.getString(PREF_STATS_COPY, null);
    if (kept != null) {
      try { getContentResolver().releasePersistableUriPermission(Uri.parse(kept), LOG_COPY_FLAGS); } catch (RuntimeException ignored) {}
      prefs.edit()
          .remove(PREF_STATS_COPY)
          .remove(PREF_STATS_COPY_NAME)
          .remove(PREF_STATS_UPDATED)
          .remove(PREF_STATS_SYNC_COUNT)
          .remove(PREF_STATS_SYNC_TS)
          .apply();
      log("stopped auto-syncing stats CSV");
      showStatsCopy();
      snack(getString(R.string.data_sync_stopped));
      return;
    }
    try { statsSyncLauncher.launch("piano-reflex-stats.csv"); } catch (ActivityNotFoundException e) { snack(getString(R.string.data_no_app)); }
  }

  private void keepStatsIn(Uri uri) {
    if (uri == null) return;
    boolean lasting = true;
    try { getContentResolver().takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION); }
    catch (RuntimeException e) { lasting = false; }
    String name = null;
    try (android.database.Cursor c = getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) name = c.getString(0);
    } catch (RuntimeException ignored) {}
    log("stats CSV saved to chosen file" + (lasting ? " with auto-sync" : " once; provider did not grant persistable access"));
    if (lasting) {
      prefs.edit()
          .putString(PREF_STATS_COPY, uri.toString())
          .putString(PREF_STATS_COPY_NAME, name)
          .remove(PREF_STATS_UPDATED)
          .remove(PREF_STATS_SYNC_COUNT)
          .remove(PREF_STATS_SYNC_TS)
          .apply();
    }
    showStatsCopy();
    writeStatsTo(uri, lasting, STATS_REPORT_LINKED);
  }

  private long latestRepTs() {
    return history.isEmpty() ? 0L : history.get(history.size() - 1).ts;
  }

  private boolean needsStatsSync() {
    long updated = prefs.getLong(PREF_STATS_UPDATED, 0L);
    if (updated <= 0L) return true;
    int syncedCount = prefs.getInt(PREF_STATS_SYNC_COUNT, -1);
    long syncedTs = prefs.getLong(PREF_STATS_SYNC_TS, -1L);
    return history.size() != syncedCount || latestRepTs() != syncedTs;
  }

  /** Updates the live Drive/Files stats CSV if linked and dirty (or forced). */
  void updateStatsCopy(boolean force, int reportKind) {
    String kept = prefs.getString(PREF_STATS_COPY, null);
    if (kept == null) return;
    if (!force && !needsStatsSync()) return;
    writeStatsTo(Uri.parse(kept), true, reportKind);
  }

  private void writeStatsTo(Uri uri, boolean keep, int reportKind) {
    final List<Rep> snapshot = new ArrayList<>(history);
    final long lastTs = latestRepTs();
    statsCopies.execute(() -> {
      if (keep && !uri.toString().equals(prefs.getString(PREF_STATS_COPY, null))) return;
      boolean ok = true;
      try {
        if (keep && !uri.toString().equals(prefs.getString(PREF_STATS_COPY, null))) return;
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
          if (out == null) throw new java.io.IOException("document provider unavailable");
          StatsStore.write(out, snapshot);
        }
      } catch (Exception e) {
        ok = false;
        log("could not update the auto-synced stats CSV (" + e.getClass().getSimpleName() + ")");
      }
      if (keep && uri.toString().equals(prefs.getString(PREF_STATS_COPY, null))) {
        SharedPreferences.Editor ed = prefs.edit().putLong(PREF_STATS_UPDATED, ok ? System.currentTimeMillis() : -1L);
        if (ok) ed.putInt(PREF_STATS_SYNC_COUNT, snapshot.size()).putLong(PREF_STATS_SYNC_TS, lastTs);
        ed.apply();
      }
      final boolean written = ok;
      ui.post(() -> {
        if (isFinishing() || isDestroyed()) return;
        showStatsCopy();
        if (reportKind == STATS_REPORT_NONE) return;
        if (!written) {
          snack(getString(R.string.data_sync_failed));
        } else if (!keep) {
          snack(getString(R.string.data_sync_saved_once));
        } else if (reportKind == STATS_REPORT_SYNCED) {
          snack(getResources().getQuantityString(R.plurals.data_saved, snapshot.size(), snapshot.size()));
        } else {
          snack(getString(R.string.data_sync_saved));
        }
      });
    });
  }

  private void showStatsCopy() {
    if (btnStatsSync == null || tvStatsSync == null) return;
    boolean kept = prefs.getString(PREF_STATS_COPY, null) != null;
    btnStatsSync.setText(kept ? R.string.data_sync_stop : R.string.data_sync_start);
    if (btnStatsSyncNow != null) btnStatsSyncNow.setVisibility(kept ? View.VISIBLE : View.GONE);
    tvStatsSync.setVisibility(kept ? View.VISIBLE : View.GONE);
    if (!kept) return;
    String name = prefs.getString(PREF_STATS_COPY_NAME, null);
    String status = getString(R.string.data_sync_active,
        name != null && !name.isEmpty() ? name : getString(R.string.data_sync_file));
    long updated = prefs.getLong(PREF_STATS_UPDATED, 0L);
    if (updated < 0L) status += "\n" + getString(R.string.data_sync_retry);
    if (updated > 0L) {
      int count = prefs.getInt(PREF_STATS_SYNC_COUNT, history.size());
      java.text.DateFormat format = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT);
      status += "\n" + getResources().getQuantityString(R.plurals.data_sync_updated, count, format.format(new Date(updated)), count);
    }
    tvStatsSync.setText(status);
  }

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
        picker = null;
        if (added > 0) {
          saveAllStats();
          updateStatsCopy(true, STATS_REPORT_NONE);
        }
        updateStats();
        snack(getResources().getQuantityString(R.plurals.data_imported, added, added, got.size() - added));
      });
    });
  }

  /** Shares the full history as a CSV attachment, so Drive, email and AI apps all receive a real file. */
  private void showHandsButton() {
    if (btnHands != null) btnHands.setText(hands.getRunning() ? R.string.hands_stop : R.string.hands_start);
    // A wrong hand is said aloud, whether or not prompts are read out.
    if (hands.getRunning() && soundOn) ensureTts();
    if (tvFingerCheck == null) return;
    boolean on = hands.getRunning();
    if (on && tvFingerCheck.getVisibility() != View.VISIBLE) {
      tvFingerCheck.setText(R.string.finger_check_ready);
      tvFingerCheck.setTextColor(colorOnSurfaceVariant);
    }
    tvFingerCheck.setVisibility(on ? View.VISIBLE : View.GONE);
  }

  /** What the finger check has against a right key: nothing, the hand that played it, or plainly the finger. */
  private static int fault(FingerJudge.Verdict v, boolean checkHand, boolean askedRight, int askedFinger) {
    if (v == null || !v.handSure || !checkHand) return AS_ASKED;
    if (v.right != askedRight) return WRONG_HAND;
    return v.sure && v.plain && askedFinger > 0 && v.finger != askedFinger ? WRONG_FINGER : AS_ASKED;
  }

  /**
   * The glasses have had their look at the hand that played a right key. A key that was waiting for
   * that is scored now: wrong, and asked for again, if the hand or plainly the finger was not the one
   * asked for; right otherwise, which includes every time the glasses could not tell.
   */
  private void fingerChecked(FingerJudge.Verdict v, boolean checkHand, boolean askedRight, int askedFinger, int note, int number) {
    Press press = number != 0 && held != null && held.number == number ? held : null;
    int fault = fault(v, checkHand, askedRight, askedFinger);
    if (press != null) {
      held = null;
      ui.removeCallbacks(heldTooLong);
      score(press, fault);
      if (studio != null) studio.updateCue();
    }
    showFingerCheck(v, checkHand, askedRight, askedFinger, note, press != null && fault != AS_ASKED);
  }

  /**
   * Says which hand and finger the glasses saw press the key, against what the prompt asked for. The
   * right key with the wrong hand, or plainly with the wrong finger, is also marked at the key and
   * said aloud. {@code again} is set where that press was scored as wrong and the prompt stays up.
   */
  private void showFingerCheck(FingerJudge.Verdict v, boolean checkHand, boolean askedRight, int askedFinger, int note, boolean again) {
    if (tvFingerCheck == null || !hands.getRunning()) return;
    String msg;
    boolean good = false, bad = false, wrongHand = false, wrongFinger = false;
    if (v == null) {
      msg = getString(R.string.finger_check_unseen);
    } else if (!v.handSure) {
      msg = getString(R.string.finger_check_unsure);
    } else {
      String hand = getString(v.right ? R.string.hand_right_word : R.string.hand_left_word);
      if (checkHand && v.right != askedRight) {
        msg = v.sure ? getString(R.string.finger_check_wrong_hand, hand, v.finger) : getString(R.string.finger_check_wrong_hand_only, hand);
        bad = true;
        wrongHand = true;
      } else if (!v.sure) {
        // The hand over the key is known even when two of its fingers went down together.
        msg = getString(R.string.finger_check_hand_only, hand);
      } else if (askedFinger > 0 && v.finger != askedFinger) {
        // Said outright only when it was plain; otherwise it is a doubt and worded as one. It is shown
        // at the key where one hand was asked for: with both hands playing at once, fingers are not told apart well enough.
        msg = getString(v.plain ? R.string.finger_check_wrong : R.string.finger_check_maybe_wrong, v.finger, askedFinger);
        bad = v.plain;
        wrongFinger = checkHand && v.plain;
      } else if (askedFinger > 0) {
        msg = getString(R.string.finger_check_right, v.finger);
        good = true;
      } else {
        msg = getString(R.string.finger_check_seen, hand, v.finger);
      }
    }
    tvFingerCheck.setText(msg);
    tvFingerCheck.setTextColor(good ? ContextCompat.getColor(this, R.color.tier_fast) : bad ? ContextCompat.getColor(this, R.color.tier_slow) : colorOnSurfaceVariant);
    log("finger check shown: " + msg);
    if (wrongHand) {
      if (running && !again) round.wrongHand++;
      if (studio != null) studio.guideWrongHand(note, askedRight, again);
      notAsAsked(again ? "wrong hand, asked for again" : "wrong hand", R.string.voice_wrong_hand, note);
    } else if (wrongFinger) {
      if (running && !again) round.wrongFinger++;
      if (studio != null) studio.guideWrongFinger(note, askedRight, askedFinger, again);
      notAsAsked(again ? "wrong finger, asked for again" : "wrong finger", R.string.voice_wrong_finger, note);
    }
  }

  /**
   * The right key, played with the hand or the finger that was not asked for. It is seen a third of a
   * second after the note. The player is told at the key and by ear, whether the press was scored as
   * wrong for it or stands as right.
   */
  private void notAsAsked(String what, int words, int note) {
    if (!soundOn) {
      log(what + " on note " + note + ", not sounded, key sounds are off");
      return;
    }
    if (ttsOk && tts != null) {
      audio.handNudge(60);
      tts.speak(getString(words), TextToSpeech.QUEUE_FLUSH, null, "hand");
      saidAt = SystemClock.uptimeMillis();
      // That cut off the next prompt if it was being read out; it follows on.
      if (voiceOn && running && !awaiting) speak(TextToSpeech.QUEUE_ADD);
      log(what + " on note " + note + ", said aloud");
    } else {
      // No voice on this device: two falling muted wood knocks instead, distinct from both piano notes and wrong-key thuds.
      audio.handNudge(62);
      ui.postDelayed(() -> { if (soundOn) audio.handNudge(57); }, 115L);
      log(what + " on note " + note + ", sounded as two falling notes, there is no voice to say it" + (ttsStatus == null ? " yet" : " (" + ttsStatus + ")"));
    }
  }

  /** Shares the finger recording. It is copied first, because only the cache folder is open to other apps. */
  private void shareHands() {
    File recording = hands.recording();
    if (recording == null) { snack(getString(R.string.hands_nothing)); return; }
    io.execute(() -> {
      File dir = new File(getCacheDir(), "shared");
      File f = new File(dir, "piano-reflex-hands-" + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(new Date()) + ".csv");
      boolean ok = dir.isDirectory() || dir.mkdirs();
      if (ok) {
        try { java.nio.file.Files.copy(recording.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); } catch (Exception e) { ok = false; }
      }
      final boolean written = ok;
      ui.post(() -> {
        if (!written || isFinishing() || isDestroyed()) { if (!written) snack(getString(R.string.data_save_failed)); return; }
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
        new ShareCompat.IntentBuilder(this)
            .setType("text/csv")
            .setStream(uri)
            .setSubject(getString(R.string.hands_share_subject))
            .setChooserTitle(R.string.hands_share)
            .startChooser();
      });
    });
  }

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
    studioPanelNeeded("to confirm deleting the history");
    new MaterialAlertDialogBuilder(this)
        .setTitle(R.string.delete_title)
        .setMessage(getResources().getQuantityString(R.plurals.delete_body, history.size(), history.size()))
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.delete_confirm, (d, w) -> {
          history.clear();
          picker = null;
          hands.clear();
          saveAllStats();
          updateLogCopy();
          updateStatsCopy(true, STATS_REPORT_NONE);
          updateStats();
          snack(getString(R.string.data_deleted));
        })
        .show();
  }

  // ---------------------------------------------------------------- Settings

  private void setUpSettings() {
    LayoutInflater inf = getLayoutInflater();
    LinearLayout practice = findViewById(R.id.groupPractice);
    final int[] rounds = {10, 20, 30, SPRINT_60, 0}, goals = {25, 50, 100};
    roundChoices = addChoice(inf, practice, R.string.pref_round, R.string.pref_round_summary,
        new String[]{"10", "20", "30", getString(R.string.round_sprint_choice), getString(R.string.round_endless_choice)},
        indexOf(rounds, roundLength, 1), i -> {
          roundLength = rounds[i];
          prefs.edit().putInt("roundLength", roundLength).apply();
          updateRoundHeader();
        });
    addChoice(inf, practice, R.string.pref_goal, R.string.pref_goal_summary,
        new String[]{"25", "50", "100"}, indexOf(goals, dailyGoal, 1), i -> {
          dailyGoal = goals[i];
          prefs.edit().putInt("dailyGoal", dailyGoal).apply();
          updateDaily();
        });
    handsChoices = addChoice(inf, practice, R.string.pref_hands, R.string.pref_hands_summary,
        new String[]{getString(R.string.hands_both), getString(R.string.hand_right_title), getString(R.string.hand_left_title)}, handFilter, i -> {
          handFilter = i;
          prefs.edit().putInt("handFilter", handFilter).apply();
        });
    addSwitch(inf, practice, R.string.pref_weak, R.string.pref_weak_summary, weakSpots, on -> { weakSpots = on; save("weakSpots", on); });
    addSwitch(inf, practice, R.string.pref_labels, R.string.pref_labels_summary, showLabels, on -> {
      showLabels = on; save("showLabels", on); piano.setShowLabels(on);
      if (studio != null) studio.setLabelsVisible(on);
    });
    if (studio != null) {
      addSwitch(inf, practice, R.string.pref_auto_enter, R.string.pref_auto_enter_summary, studioAutoEnter(), on -> {
        save("autoEnterStudio", on);
      });
      addSwitch(inf, practice, R.string.pref_console, R.string.pref_console_summary, studioConsole(), on -> {
        save("spatialConsole", on);
        studio.consoleChanged();
      });
      rememberKeysSwitch = addSwitch(inf, practice, R.string.pref_remember_keys, R.string.pref_remember_keys_summary, studioRememberKeys(), on -> {
        save("rememberKeys", on);
        studio.rememberKeysChanged(on);
      });
      headLeanSwitch = addSwitch(inf, practice, R.string.pref_head_lean, R.string.pref_head_lean_summary, studioHeadLean(), on -> {
        save("headLean", on);
        studio.headLeanChanged(on);
      });
      masteryGlowSwitch = addSwitch(inf, practice, R.string.pref_mastery_glow, R.string.pref_mastery_glow_summary, studioMasteryGlow(), on -> {
        save("masteryGlow", on);
        studio.masteryGlowChanged();
      });
    }
    shapeGroup(practice);

    LinearLayout feedback = findViewById(R.id.groupFeedback);
    addSwitch(inf, feedback, R.string.pref_sound, R.string.pref_sound_summary, soundOn, on -> {
      soundOn = on; save("soundOn", on);
      if (on) audio.start(this); else audio.stop();
    });
    if (studio != null) {
      addChoice(inf, feedback, R.string.pref_metronome, R.string.pref_metronome_summary,
          getResources().getStringArray(R.array.metronome_options), metronome, i -> {
            metronome = i;
            prefs.edit().putInt("songMetronome", i).apply();
          });
    }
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
    tvMidiLog = midiRow.findViewById(R.id.tvMidiLog);
    midiRow.findViewById(R.id.btnRescan).setOnClickListener(v -> {
      if (midi == null) return;
      midi.rescan();
      reconnectBluetooth();
    });
    midiRow.findViewById(R.id.btnBluetooth).setOnClickListener(v -> connectBluetooth());
    shapeGroup(keyboard);

    LinearLayout handsGroup = findViewById(R.id.groupHands);
    View handsRow = inf.inflate(R.layout.row_hands, handsGroup, false);
    handsGroup.addView(handsRow);
    tvHands = handsRow.findViewById(R.id.tvHands);
    btnHands = handsRow.findViewById(R.id.btnHands);
    btnHands.setOnClickListener(v -> {
      boolean start = !hands.getRunning();
      if (start) hands.start(); else hands.stop();
      // Remembered, so the check comes back on by itself the next time the app is opened.
      save("handsOn", start);
      showHandsButton();
    });
    handsRow.findViewById(R.id.btnHandsShare).setOnClickListener(v -> shareHands());
    // Beside the finger check, which is what uses the keys it finds. Off, everything about the keys is as it was before the app could find them.
    addSwitch(inf, handsGroup, R.string.pref_learn_keys, R.string.pref_learn_keys_summary, hands.getLearning(), on -> {
      save("learnKeys", on);
      hands.setLearning(on);
      log("finding the keys from the playing switched " + (on ? "on" : "off"));
    });
    addSwitch(inf, handsGroup, R.string.pref_repeat_as_asked, R.string.pref_repeat_as_asked_summary, repeatAsAsked, on -> {
      repeatAsAsked = on; save("repeatAsAsked", on);
      log("playing a note again after the wrong hand or finger switched " + (on ? "on" : "off"));
    });
    shapeGroup(handsGroup);

    LinearLayout diagGroup = findViewById(R.id.groupDiag);
    View diagRow = inf.inflate(R.layout.row_diag, diagGroup, false);
    diagGroup.addView(diagRow);
    tvDiag = diagRow.findViewById(R.id.tvDiag);
    btnDiagSave = diagRow.findViewById(R.id.btnDiagSave);
    btnDiagSave.setOnClickListener(v -> saveLog());
    diagRow.findViewById(R.id.btnDiagCopy).setOnClickListener(v -> copyLog());
    diagRow.findViewById(R.id.btnDiagShare).setOnClickListener(v -> shareLog());
    showLogCopy();
    shapeGroup(diagGroup);

    String version = "";
    try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) {}
    ((TextView) findViewById(R.id.tvVersion)).setText(getString(R.string.version_line, version));
  }

  private interface Toggle { void set(boolean on); }

  private interface Choice { void pick(int index); }

  private static int indexOf(int[] values, int value, int fallback) {
    for (int i = 0; i < values.length; i++) if (values[i] == value) return i;
    return fallback;
  }

  /** A settings row with a connected button group; the buttons are tagged with their index. */
  private MaterialButtonToggleGroup addChoice(LayoutInflater inf, LinearLayout group, int title, int summary, String[] labels, int selected, Choice onPick) {
    View row = inf.inflate(R.layout.row_choice, group, false);
    ((TextView) row.findViewById(R.id.rowTitle)).setText(title);
    ((TextView) row.findViewById(R.id.rowSummary)).setText(summary);
    MaterialButtonToggleGroup choices = row.findViewById(R.id.rowChoices);
    choices.setContentDescription(getString(title));
    for (int i = 0; i < labels.length; i++) {
      MaterialButton b = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle);
      b.setId(View.generateViewId());
      b.setText(labels[i]);
      b.setTag(i);
      // Ids are generated, so restoring saved state by id could tick the wrong button.
      b.setSaveEnabled(false);
      choices.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
      if (i == selected) choices.check(b.getId());
    }
    choices.addOnButtonCheckedListener((g, id, checked) -> {
      if (checked) onPick.pick((Integer) g.findViewById(id).getTag());
    });
    group.addView(row);
    return choices;
  }

  private void save(String key, boolean value) { prefs.edit().putBoolean(key, value).apply(); }

  private MaterialSwitch addSwitch(LayoutInflater inf, LinearLayout group, int title, int summary, boolean checked, Toggle onChange) {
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
    return sw;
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

  /** When the player was last told aloud of a wrong hand or finger, and how long those words are given before a prompt may cut them off. */
  private long saidAt = -10_000L;
  private static final long SAID_MS = 1200L;

  /** Reads the prompt out at once, unless that would cut off what the player is just being told of the note before: then it follows on. */
  private void speak() { speak(SystemClock.uptimeMillis() - saidAt < SAID_MS ? TextToSpeech.QUEUE_ADD : TextToSpeech.QUEUE_FLUSH); }

  private void speak(int queue) {
    if (!voiceOn || !ttsOk || tts == null) return;
    String spoken = StatsStore.noteSpoken(curNote);
    String text = runs ? badge.getContentDescription().toString()
        : noFinger() ? getString(curRight ? R.string.hand_right_title : R.string.hand_left_title) + ", " + spoken
        : getString(bothHands ? R.string.hand_both : curRight ? R.string.hand_right_title : R.string.hand_left_title) + " " + curFinger + ", " + spoken;
    tts.speak(text, queue, null, "prompt");
  }

  @Override public void onInit(int status) {
    if (status == TextToSpeech.SUCCESS && tts != null) {
      tts.setLanguage(Locale.US);
      tts.setSpeechRate(1.1f);
      ttsOk = true;
    }
    ttsStatus = status == TextToSpeech.SUCCESS ? "ready" : "the device has no voice to offer, code " + status;
    log("voice: " + ttsStatus);
  }

  @Override protected void onStart() {
    super.onStart();
    log("app in view");
    if (!handsResumed) {
      handsResumed = true;
      if (prefs.getBoolean("handsOn", false) && ContextCompat.checkSelfPermission(this, HandTracker.PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
        log("finger check was on last time, starting it again");
        hands.start();
        showHandsButton();
      }
    }
    // Open the audio stream before the first key press, so even that one sounds without delay.
    if (soundOn) audio.start(this);
    if (windowInfo == null) windowInfo = new WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(this));
    windowInfo.addWindowLayoutInfoListener(this, androidx.core.content.ContextCompat.getMainExecutor(this), onWindowLayout);
    if (Build.VERSION.SDK_INT >= 30) {
      android.hardware.SensorManager sensors = getSystemService(android.hardware.SensorManager.class);
      android.hardware.Sensor hinge = sensors == null ? null : sensors.getDefaultSensor(android.hardware.Sensor.TYPE_HINGE_ANGLE);
      if (hinge != null) sensors.registerListener(hingeListener, hinge, android.hardware.SensorManager.SENSOR_DELAY_NORMAL);
    }
  }

  @Override protected void onStop() {
    if (running) stop(false);
    flushStats();
    log("app out of view");
    updateLogCopy();
    updateStatsCopy(false, STATS_REPORT_NONE);
    audio.stop();
    if (windowInfo != null) windowInfo.removeWindowLayoutInfoListener(onWindowLayout);
    android.hardware.SensorManager sensors = getSystemService(android.hardware.SensorManager.class);
    if (sensors != null) sensors.unregisterListener(hingeListener);
    // The angle isn't reported again until it changes, so don't carry an old reading into the next start.
    hingeBent = false;
    super.onStop();
  }

  @Override protected void onDestroy() {
    ui.removeCallbacksAndMessages(null);
    if (midi != null) midi.close();
    if (tts != null) { tts.stop(); tts.shutdown(); }
    io.shutdown();
    statsWriter.shutdown();
    super.onDestroy();
  }

  private int idxOf(String n) {
    for (int i = 0; i < 7; i++) if (WHITE[i].equals(n)) return i;
    return 0;
  }

  /**
   * Writes down how the app last came to an end, as the device tells it. A crash in the app's own code is
   * already in the record; one in the device's libraries, or the device closing the app, leaves nothing
   * there, and this is the only word of it.
   */
  private void logLastExit() {
    DiagLog record = DiagLog.shared();
    if (record == null) return;
    if (android.os.Build.VERSION.SDK_INT < 30) {
      record.recordMissingCleanExit();
      return;
    }
    try {
      android.app.ActivityManager manager = getSystemService(android.app.ActivityManager.class);
      java.util.List<android.app.ApplicationExitInfo> exits = manager == null
          ? java.util.Collections.emptyList()
          : manager.getHistoricalProcessExitReasons(null, 0, 1);
      if (exits.isEmpty()) {
        record.recordMissingCleanExit();
        return;
      }
      android.app.ApplicationExitInfo exit = exits.get(0);
      record.recordLastExit(exit.getTimestamp(), exit.getReason(), exitName(exit.getReason()),
          exit.getStatus(), exit.getImportance(), exit.getDescription());
    } catch (RuntimeException e) {
      DiagLog.log("app", "how the app last ended could not be read: " + e);
      record.recordMissingCleanExit();
    }
  }

  private static String exitName(int reason) {
    switch (reason) {
      case 1: return " (the app closed itself)";
      case 2: return " (a signal)";
      case 3: return " (low memory)";
      case 4: return " (a crash in the app's code)";
      case 5: return " (a crash in native code)";
      case 6: return " (not responding)";
      case 7: return " (could not start)";
      case 8: return " (a permission changed)";
      case 9: return " (too much of something used)";
      case 10: return " (closed by the user)";
      case 11: return " (the user was stopped)";
      case 12: return " (something it depends on died)";
      case 13: return " (closed by the system)";
      case 14: return " (frozen)";
      case 15: return " (package state changed)";
      case 16: return " (app updated)";
      default: return "";
    }
  }
}
