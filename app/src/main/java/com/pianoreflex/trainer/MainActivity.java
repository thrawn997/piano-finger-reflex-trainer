package com.pianoreflex.trainer;

import android.animation.ObjectAnimator;
import android.content.ActivityNotFoundException;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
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
import static com.pianoreflex.trainer.SettingsRows.addChoice;
import static com.pianoreflex.trainer.SettingsRows.addSwitch;
import static com.pianoreflex.trainer.SettingsRows.shapeGroup;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.io.File;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity implements TextToSpeech.OnInitListener, BackupHost {
  private static final String[] WHITE = PracticeRound.WHITE;
  private static final String[] SEMI_NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
  /** How many of the latest presses feed the "current form" figures, so old slow presses stop dragging them down. */
  private static final int RECENT = 150;
  private static final String STATE_PAGE = "page";

  // Settings (persisted)
  private int metronome;
  private boolean lettersOnly, bothHands, runs, blackKeys, holdPlay, staffNotes, staffFingers, staffPairs, staffBass, staffLow, soundOn, voiceOn, weakSpots, showLabels, hapticsOn;
  private final SynthEngine audio = new SynthEngine();
  private int handFilter;
  /** Keys per round; 0 means practise until Stop, negative means a timed sprint of -roundLength seconds. */
  static final int SPRINT_60 = -60;
  private int roundLength;
  private int dailyGoal;

  // Practice state
  /** The figures of the round being played. */
  private final RoundTally round = new RoundTally();
  /** How much of each reaction time was the prompt being read out: for the log only, and only with the voice on. */
  private final VoiceTiming voice = new VoiceTiming();
  /** Where in the history the round being played began, for the staff drill's line in the log. */
  private int staffFrom;
  private TextView tvPath;
  private MaterialButton btnPath;
  private LessonPath.Standing[] pathStanding;
  /** What to tell the player when the round that just ended finished the step they were on; else null. */
  private String pathDone;
  /** Prompt choice, input rules and scoring for the drill being played. */
  private final PracticeRound practice = new PracticeRound(round, new Random());
  private long sprintEndMs = 0L;
  private int sprintShownSec = 0;
  private boolean sprintNewBest = false;
  /** Whether the right key played with the hand or finger that was not asked for has to be played again. Settings. */
  private boolean repeatAsAsked = true;
  /** After this many right keys turned down on one prompt, the next is taken as played: by then it may be the glasses. */
  static final int TURN_DOWN_MAX = PracticeRound.TURN_DOWN_MAX;
  /** How starting the voice went, for the log; null until the device has answered. */
  private String ttsStatus;
  /** Whether a prompt was asked to be spoken before TextToSpeech finished initializing. */
  private boolean pendingSpeak;
  /** The last finished round as a headline and a line beneath, for the card above a real piano's keys. */
  private String[] roundLine;
  private boolean showingSummary = false;
  /** Where the average of the last round is kept, for each way of practising. */
  private static final String[] LAST_ROUND = {"lastRoundLetters", "lastRoundFinger", "lastRoundBoth", "lastRoundRuns", "lastRoundBlack", "lastRoundHold", "lastRoundStaff", "lastRoundStaffPairs"};

  private List<Rep> history = new ArrayList<>();
  private List<Rep> recent = new ArrayList<>();
  private int statsMode;
  private File historyFile;
  private SharedPreferences prefs;
  private LogBackup logBackup;
  private StatsBackup statsBackup;
  private UserSongsUi userSongsUi;
  // Keep provider writes ordered across activity recreation, away from the executor that saves practice history.
  private static final ExecutorService logCopies = Executors.newSingleThreadExecutor();
  private static final ExecutorService statsCopies = Executors.newSingleThreadExecutor();
  static final int ENDLESS_SYNC_EVERY = 20;
  static final int COPY_FLAGS = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
  private int endlessUnsynced = 0;
  private TextView tvDiag, tvFingerCheck, tvStatsSync;
  private boolean handsResumed;
  private MaterialButton btnDiagSave, btnStatsSync, btnStatsSyncNow;
  private String keyboardsLogged;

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
  private MaterialButtonToggleGroup modeGroup, statsModeGroup, staffRoundGroup, roundChoices, handsChoices;
  private TextView tvHand, tvHoldCue, tvTimer, tvFinNum, tvFinName, tvFeedback, tvKeyboard, tvMidi, tvMidiLog;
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
      registerForActivityResult(new ActivityResultContracts.CreateDocument("text/csv"), uri -> statsBackup.writeCopyTo(uri));
  private final ActivityResultLauncher<String> statsSyncLauncher =
      registerForActivityResult(new ActivityResultContracts.CreateDocument("text/csv"), uri -> statsBackup.keepIn(uri));
  private final ActivityResultLauncher<String> logLauncher =
      registerForActivityResult(new ActivityResultContracts.CreateDocument("text/plain"), uri -> logBackup.keepIn(uri));
  private final ActivityResultLauncher<String[]> bluetoothPermission =
      registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), granted -> {
        log("Bluetooth permission " + (BluetoothMidi.granted(this) ? "given" : "refused"));
        if (BluetoothMidi.granted(this)) connectBluetooth();
        else snack(getString(Build.VERSION.SDK_INT >= 31 ? R.string.bt_denied : R.string.bt_denied_location));
      });
  private final ActivityResultLauncher<String[]> importLauncher =
      registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> statsBackup.importFrom(uri));
  private final ActivityResultLauncher<String[]> midiImportLauncher =
      registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
        if (userSongsUi != null) userSongsUi.onDocumentPicked(uri);
      });

  private final Runnable tick = new Runnable() {
    @Override public void run() {
      if (!practice.running) return;
      if (isSprint()) {
        int left = studioSprintLeftSeconds();
        if (left != sprintShownSec) {
          sprintShownSec = left;
          updateRoundHeader();
          if (studio != null) studio.updateSprint(left, sprintTotalSec());
        }
        if (SystemClock.elapsedRealtime() >= sprintEndMs) {
          stop(true, true);
          return;
        }
      }
      if (!practice.awaiting) {
        int el = (int) Math.max(0L, SystemClock.elapsedRealtime() - practice.startMs);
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
    logBackup = new LogBackup(this, this, prefs, io, logCopies, ui);
    statsBackup = new StatsBackup(this, this, prefs, io, statsCopies, ui);
    // Versions before 2.3 only stored whether Letters only was on.
    int savedMode = prefs.getInt("mode", prefs.getBoolean("lettersOnly", true) ? StatsStore.LETTERS : StatsStore.FINGER);
    if (savedMode < 0 || savedMode >= StatsStore.MODES) savedMode = StatsStore.LETTERS;
    setModeFlags(savedMode);
    soundOn = prefs.getBoolean("soundOn", true);
    metronome = prefs.getInt("songMetronome", 1);
    if (metronome < 0 || metronome > 2) metronome = 1;
    voiceOn = prefs.getBoolean("voiceOn", false);
    weakSpots = prefs.getBoolean("weakSpots", true);
    showLabels = prefs.getBoolean("showLabels", false);
    hapticsOn = prefs.getBoolean("hapticsOn", true);
    hands.setLearning(prefs.getBoolean("learnKeys", true));
    repeatAsAsked = prefs.getBoolean("repeatAsAsked", true);
    staffFingers = prefs.getBoolean("staffFingers", false);
    staffPairs = prefs.getBoolean("staffPairs", false);
    staffBass = prefs.getBoolean("staffBass", false) && !staffPairs;
    staffLow = prefs.getBoolean("staffLow", false);
    handFilter = prefs.getInt("handFilter", 0);
    roundLength = prefs.getInt("roundLength", 20);
    dailyGoal = prefs.getInt("dailyGoal", 50);
    statsMode = mode();
    practice.initForMode(mode(), handFilter);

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
        boolean hadKeyboard = studioMidiConnected;
        studioMidiConnected = !none;
        if (none && practice.holdDown) {
          practice.clearHoldDown();
          showCard();
        }
        if (studio != null) studio.midiConnectionChanged(!none);
        if (hadKeyboard == none && !practice.running && !rhythmOpen && !melodyOpen && !scaleOpen && tvFeedback != null) setIdleHint();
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
      @Override public void onNoteOff(int note, String dev, long at) {
        if (rhythm != null && rhythm.noteOff(note, at)) return;
        if (melody != null && melody.noteOff(note, at)) return;
        if (scale != null && scale.noteOff(note, at)) return;
        if (studio != null) studio.triadKey(note, false, at);
        onMidiNoteOff(note, at);
      }
      @Override public void onNoteOn(int note, int vel, String dev, long at) {
        // The Rhythm drill takes every key while its click runs: any key answers, and none belongs to anything else.
        if (rhythm != null && rhythm.noteOn(note, vel, at)) return;
        if (melody != null && melody.noteOn(note, vel, at)) {
          if (hands.getRunning()) hands.heard(note);
          return;
        }
        if (scale != null && scale.noteOn(note, vel, at)) {
          if (hands.getRunning()) hands.heard(note);
          return;
        }
        if (studio != null && studio.triadKey(note, true, at)) return;
        String name = SEMI_NAMES[((note % 12) + 12) % 12];
        if (studio != null) {
          if (studio.songPress(note, at, vel)) {
            if (note >= 60 && note < 60 + StudioKeys.KEY_COUNT) studio.mirror(note);
            if (hands.getRunning()) hands.heard(note);
            return;
          }
          if (studio.captureGuideNote(note)) return;
          studio.mirror(note);
        }
        if (hands.getRunning() && !(practice.running && !practice.awaiting)) {
          // Not part of a round: nothing to check, but where the keys are can be learnt from it.
          hands.heard(note);
        }
        if (hands.getRunning() && practice.running && !practice.awaiting) {
          PracticeRound.FingerCheckPlan plan = practice.prepareFingerCheck(practiceSettings(), note);
          if (plan.logLine != null) log(plan.logLine);
          hands.press(StatsStore.modeWord(activeHistoryMode()), plan.handCode, plan.recordedFinger, plan.askedNote, note, plan.rightKey,
              !plan.checked ? null : verdict -> fingerChecked(verdict, plan.checkHand, plan.askedRight, plan.askedFinger, note, plan.number));
        }
        if (name.contains("#") && !blackKeys) {
          practice.holdNumber = 0;
          if (studio != null && practice.running && !practice.awaiting) {
            studio.showGuideStrike(note, Strike.WRONG, at);
            studio.flashSemitone(Math.floorMod(note - 60, StudioKeys.KEY_COUNT), false);
            studio.guideAnswered(false, null, false);
          }
          tvFeedback.setText(R.string.feedback_black_key);
          return;
        }
        try {
          if (name.contains("#")) {
            onInput(practice.blackNameForPrompt(note), -1, false, 2000 + note, note, vel, at);
          } else {
            // White keys are numbered left to right, so neighbours on the keyboard are neighbours here too.
            onInput(name, -1, false, 1000 + (note / 12) * 7 + PracticeRound.idxOf(name), note, vel, at);
          }
        } finally {
          practice.holdNumber = 0;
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
    staffRoundGroup = findViewById(R.id.staffRoundGroup);
    statsModeGroup = findViewById(R.id.statsModeGroup);
    tvHand = findViewById(R.id.tvHand);
    tvHoldCue = findViewById(R.id.tvHoldCue);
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
    if (id != R.id.nav_practice && practice.running) stop();
    if (id == R.id.nav_progress) renderProgress();
    if (id == R.id.nav_settings) {
      logBackup.show();
      if (userSongsUi != null) userSongsUi.refreshList();
    }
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
    staffRoundGroup.check(staffRoundButton());
    staffRoundGroup.addOnButtonCheckedListener((g, id, checked) -> {
      if (checked) setStaffRound(id == R.id.staffPairs, id == R.id.staffBass);
    });
    modeGroup.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol) styleModeButtons(modeGroup, MODE_BUTTON); });
    statsModeGroup.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol) styleModeButtons(statsModeGroup, STATS_BUTTON); });
    btnStart.setOnClickListener(v -> { if (practice.running) stop(); else start(); });
    tvPath = findViewById(R.id.tvPath);
    btnPath = findViewById(R.id.btnPath);
    btnPath.setOnClickListener(v -> goToPathStep());
    setUpRhythm();
    setUpMelody();
    setUpScale();
    refreshPath(false);
    btnPlayed.setOnClickListener(v -> onInput(practice.curNote, -1, false, -1));
    btnSkip.setOnClickListener(v -> nextCard());
    piano.setShowLabels(showLabels);
    piano.setShowBlackLabels(blackKeys);
    piano.setListener(new PianoView.Listener() {
      @Override public void onWhiteKey(String note) {
        int key = piano.consumeLastTouched();
        if (rhythmScreenKey(key, true, piano.touchedAt()) || melodyScreenKey(key, true, piano.touchedAt())
            || scaleScreenKey(key, true, piano.touchedAt())) return;
        onInput(note, key, true, key, -1, piano.touchedAt());
      }
      @Override public void onWhiteKeyUp(int keyIndex) {
        onScreenWhiteKeyUp(keyIndex, piano.touchedAt());
      }
      @Override public void onBlackKey(int semitone) {
        if (blackKeys) {
          onInput(practice.blackNameForPrompt(semitone), semitone, true, semitone, -1, piano.touchedAt());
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
  private void flashKeys(String note, int keyIndex, int keyId, int midiNote, boolean ok, boolean step, boolean guideStrike, long eventAt) {
    if (studio != null && guideStrike) {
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
      studio.flash(keyIndex >= 0 ? keyIndex : keyId >= 1000 ? Math.floorMod(keyId - 1035, 14) : PracticeRound.idxOf(note), ok);
    }
  }

  boolean studioRoundRunning() { return practice.running; }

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

  /** Whether the studio was opened and the app has not yet seen it stay open: true at launch if the studio closed the app. */
  boolean studioUnsettled() { return prefs.getBoolean("studioUnsettled", false); }

  /** Saved at once, not in the background: what closes the app may do so before a background save is done. */
  @android.annotation.SuppressLint("ApplySharedPref")
  void studioUnsettled(boolean unsettled) {
    if (studioUnsettled() != unsettled) prefs.edit().putBoolean("studioUnsettled", unsettled).commit();
  }

  int studioHandFilter() { return handFilter; }
  boolean studioBothHandsMode() { return bothHands; }

  void studioCycleRoundLength() {
    if (practice.running) return;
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
    if (practice.running || bothHands) return;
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
    if (!practice.running) return GuideCue.Endpoints.INSTANCE;
    if (practice.awaiting) return GuideCue.Clear.INSTANCE;
    // A light on the key would read the staff for the player.
    if (staffNotes) return GuideCue.Clear.INSTANCE;
    if (blackKeys) return new GuideCue.Black(StatsStore.noteSemitone(practice.curNote));
    if (holdPlay && !practice.holdDown) return new GuideCue.Note(PracticeRound.idxOf(practice.holdNote), 0, -1);
    int direction = practice.curRight ? 1 : -1;
    if (runs && practice.runStep > 0) {
      if (practice.runFirstKey < 1000) return GuideCue.Clear.INSTANCE;
      return new GuideCue.Single(practice.runFirstKey - 1000 + direction * PracticeRound.RUN_OFFSET[practice.runStep]);
    }
    int played = bothHands && practice.firstKey >= 1000 ? practice.firstKey - 1000 : -1;
    return new GuideCue.Note(PracticeRound.idxOf(practice.curNote), runs ? 4 * direction : 0, played);
  }

  KeyboardPrompt studioKeyboardPrompt() {
    if (!practice.running || practice.awaiting) return null;
    // On the staff the note is drawn, and its letter is what the player is working out.
    String note = staffNotes ? "" : runs ? WHITE[Math.floorMod(PracticeRound.idxOf(practice.curNote) + (practice.curRight ? 1 : -1) * PracticeRound.RUN_OFFSET[practice.runStep], 7)]
        : StatsStore.noteDisplay(practice.curNote);
    String hand = getString(bothHands ? (practice.firstKey == PracticeRound.NO_KEY ? R.string.hand_both : R.string.guide_other_hand)
        : runs && practice.runStep == 0 ? (practice.curRight ? R.string.run_right : R.string.run_left)
        : practice.curRight ? R.string.hand_right : R.string.hand_left);
    String[] fingerNames = getResources().getStringArray(R.array.finger_names);
    if (staffNotes && staffPairs && practice.curPair != null) {
      StaffPair p = practice.curPair;
      String pairName = fingerNames[p.highFinger - 1] + " \u00B7 " + fingerNames[p.lowFinger - 1];
      String detail = getString(R.string.guide_finger, p.lowFinger, pairName);
      return new KeyboardPrompt("", hand, detail, KeyboardPrompt.RIGHT, p.lowFinger, pairName,
          0, 0, "", 0, false, p.lowMidi, p.highMidi, p.highFinger, false);
    }
    int finger = runs ? PracticeRound.RUN_FINGER[practice.runStep] : practice.curFinger;
    String fingerName = fingerNames[finger - 1];
    String detail = noFinger() ? "" : getString(R.string.guide_finger, finger, fingerName);
    return new KeyboardPrompt(note, hand, detail, bothHands ? KeyboardPrompt.BOTH : practice.curRight ? KeyboardPrompt.RIGHT : KeyboardPrompt.LEFT,
        noFinger() ? 0 : finger, noFinger() ? "" : fingerName, runs ? practice.runStep : 0, runs ? PracticeRound.RUN_OFFSET.length : 0,
        holdPlay ? StatsStore.noteDisplay(practice.holdNote) : "", holdPlay ? practice.holdFinger : 0, holdPlay && practice.holdDown,
        staffNotes ? practice.curMidi : -1, -1, 0, staffNotes && practice.curBass);
  }

  int studioRoundDone() { return round.done; }
  /** How many prompts make up the round, 0 for endless, or negative (-60) for a timed sprint. */
  int studioRoundLength() { return roundLength; }
  private boolean isSprint() { return roundLength < 0; }
  private int sprintTotalSec() { return isSprint() ? -roundLength : 0; }

  int studioSprintLeftSeconds() {
    if (!isSprint() || !practice.running) return 0;
    return Math.max(0, (int) ((sprintEndMs - SystemClock.elapsedRealtime() + 999L) / 1000L));
  }

  boolean studioMasteryGlow() { return prefs.getBoolean("masteryGlow", true); }

  int[] studioKeyMastery() {
    List<Rep> forMode = StatsStore.forMode(history, mode());
    int[] levels = new int[7];
    if (blackKeys || staffNotes) return levels;
    for (int i = 0; i < 7; i++) levels[i] = Progress.mastery(forMode, WHITE[i]).level;
    return levels;
  }

  /** The last finished round as a headline and a line beneath, or null when no round has finished since the last began. */
  String[] studioRoundSummary() { return roundLine; }
  void studioStartRound() { if (!practice.running) btnStart.performClick(); }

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

  /** The awards by their number, as they are named in the diagnostic log. */
  static final String[] AWARD_NAMES = PracticeRound.AWARD_NAMES;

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

  /** Whether bundled glasses-check questions are offered after a round in the spatial studio. */
  boolean studioDeviceQuestions() { return prefs.getBoolean(DeviceQuestions.PREF_ENABLED, true); }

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
        onInput(practice.blackNameForPrompt(semitone), semitone, true, semitone, -1, SystemClock.elapsedRealtime());
      } else {
        if (studio != null && practice.running && !practice.awaiting) studio.flashSemitone(semitone, false);
        playBlackKey(semitone);
      }
    } else onInput(WHITE[whiteIndex % 7], whiteIndex, true, whiteIndex, -1, SystemClock.elapsedRealtime());
  }

  void releaseStudioKey(int semitone, int whiteIndex) {
    if (currentPage != R.id.nav_practice || !studioActive || whiteIndex < 0) return;
    onMidiNoteOff(60 + semitone, SystemClock.elapsedRealtime());
  }

  private void playBlackKey(int semitone) {
    if (soundOn) audio.note(60 + semitone);
    if (!showingSummary) tvFeedback.setText(R.string.feedback_black_key);
  }

  void setStudioLayout(boolean active) {
    if (studioActive == active) return;
    studioActive = active;
    // Read from the glasses' log before a spoken memo is built: what the device has to record and transcribe with.
    if (active) log(VoiceMemoProbe.describe(this));
    pianoCard.setVisibility(active ? View.GONE : View.VISIBLE);
    arranged = false;
    adapt(root.getWidth(), pages.getHeight() - pages.getPaddingTop() - pages.getPaddingBottom());
  }

  private static final int[] MODE_BUTTON = {R.id.modeLetters, R.id.modeFinger, R.id.modeBoth, R.id.modeRuns, R.id.modeBlack, R.id.modeHold, R.id.modeStaff};
  private static final int[] STATS_BUTTON = {R.id.statsLetters, R.id.statsFinger, R.id.statsBoth, R.id.statsRuns, R.id.statsBlack, R.id.statsHold, R.id.statsStaff};
  private static final int[] MODE_NAME = {R.string.mode_letters, R.string.mode_finger, R.string.mode_both, R.string.mode_runs, R.string.mode_black, R.string.mode_hold, R.string.mode_staff};
  private static final int[] MODE_SHORT = {R.string.mode_letters_short, R.string.mode_finger_short, R.string.mode_both_short, R.string.mode_runs, R.string.mode_black_short, R.string.mode_hold_short, R.string.mode_staff_short};

  private static int indexOf(int[] ids, int id) {
    for (int i = 0; i < ids.length; i++) if (ids[i] == id) return i;
    return 0;
  }

  /** StatsStore.LETTERS, FINGER, BOTH, RUNS, BLACK, HOLD or STAFF. */
  private int mode() {
    return lettersOnly ? StatsStore.LETTERS : bothHands ? StatsStore.BOTH : runs ? StatsStore.RUNS : blackKeys ? StatsStore.BLACK : holdPlay ? StatsStore.HOLD : staffNotes ? StatsStore.STAFF : StatsStore.FINGER;
  }

  /** History mode word index for the currently selected drill (distinguishing Staff pairs from single Staff notes). */
  private int activeHistoryMode() {
    return staffNotes && staffPairs ? StatsStore.STAFF_PAIR : staffNotes && staffBass ? StatsStore.STAFF_BASS : mode();
  }

  private boolean noFinger() { return practiceSettings().noFinger(); }

  private PracticeRound.Settings practiceSettings() {
    return new PracticeRound.Settings(mode(), handFilter, roundLength, dailyGoal, weakSpots, repeatAsAsked, staffFingers, staffPairs, staffBass, staffLow);
  }

  private void setModeFlags(int m) {
    lettersOnly = m == StatsStore.LETTERS;
    bothHands = m == StatsStore.BOTH;
    runs = m == StatsStore.RUNS;
    blackKeys = m == StatsStore.BLACK;
    holdPlay = m == StatsStore.HOLD;
    staffNotes = m == StatsStore.STAFF;
  }

  /** Six full labels only fit side by side in a wide window, so they shorten everywhere else. */
  private void styleModeButtons(MaterialButtonToggleGroup group, int[] ids) {
    boolean narrow = group.getWidth() > 0 && group.getWidth() < Ui.dp(this, 600);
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
    if (practice.running) stop();
    setModeFlags(m);
    prefs.edit().putInt("mode", m).putBoolean("lettersOnly", lettersOnly).apply();
    practice.onModeChanged(m);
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

  private int staffRoundButton() { return staffPairs ? R.id.staffPairs : staffBass ? R.id.staffBass : R.id.staffSingle; }

  private void setStaffPairs(boolean pairs) { setStaffRound(pairs, false); }

  /** Which round Staff notes gives: single treble notes, treble pairs, or single bass notes for the left hand. */
  private void setStaffRound(boolean pairs, boolean bass) {
    bass = bass && !pairs;
    if (staffPairs == pairs && staffBass == bass) return;
    if (practice.running && staffNotes) stop();
    staffPairs = pairs;
    staffBass = bass;
    save("staffPairs", pairs);
    save("staffBass", bass);
    if (staffRoundGroup != null) staffRoundGroup.check(staffRoundButton());
    if (!pairs) practice.previewStaff(bass);
    if (staffNotes) {
      log("staff: round is now " + (pairs ? "treble pairs" : bass ? "bass notes for the left hand" + (staffLow ? ", down to C2" : "") : "treble notes"));
      applyMode();
      showPrompt();
      showCard();
      showIdleTimer();
      setIdleHint();
      resetRound();
    }
  }

  private void applyMode() {
    if (staffRoundGroup != null) staffRoundGroup.setVisibility(staffNotes ? View.VISIBLE : View.GONE);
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
    practice.start();
    staffFrom = history.size();
    endlessUnsynced = 0;
    roundLine = null;
    sprintNewBest = false;
    sprintShownSec = sprintTotalSec();
    sprintEndMs = isSprint() ? SystemClock.elapsedRealtime() + sprintTotalSec() * 1000L : 0L;
    if (studio != null) studio.roundStarted();
    log("round started, " + StatsStore.modeWord(activeHistoryMode()) + ", " + (handFilter == 1 ? "right hand only" : handFilter == 2 ? "left hand only" : "either hand") + ", length " + roundLength
        + ", finger recorder " + (hands.getRunning() ? "on" : "off"));
    // A recording only shows how well fingers can be told apart if each press says which finger it should have been.
    if (hands.getRunning() && noFinger()) snack(getString(blackKeys ? R.string.hands_need_fingers_black : R.string.hands_need_fingers));
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    updateRoundHeader();
    round.weekAvgAtStart = Progress.averageBetween(StatsStore.forMode(history, activeHistoryMode()), System.currentTimeMillis() - 7 * 86400000L, Long.MAX_VALUE);
    showPrompt();
    styleStartButton();
    say(getString(bothHands ? R.string.hint_round_start_both : runs ? R.string.hint_round_start_runs
        : blackKeys ? R.string.hint_round_start_black : holdPlay ? R.string.hint_round_start_hold
        : staffNotes ? (staffPairs ? R.string.hint_round_start_staff_pairs : staffBass ? R.string.hint_round_start_staff_bass : R.string.hint_round_start_staff)
        : newcomer() ? R.string.hint_round_start_first : R.string.hint_round_start), false);
    nextCard();
    if (studio != null) {
      studio.guideCoach(round.momentum, Progress.MOMENTUM_MAX, null);
      if (isSprint()) studio.updateSprint(sprintShownSec, sprintTotalSec());
    }
    ui.removeCallbacks(tick);
    ui.post(tick);
  }

  /** Ends practice. A round with enough presses to mean something finishes with its summary. */
  private void stop() { stop(true, false); }

  private void stop(boolean saveRoundLog) { stop(saveRoundLog, false); }

  private void stop(boolean saveRoundLog, boolean speakDone) {
    if (!practice.running) return;
    pendingSpeak = false;
    // A right key still waiting for the finger check cannot be asked for again once the round is over: it stands as played.
    ui.removeCallbacks(heldTooLong);
    PracticeRound.Scored flushed = practice.flushHeld(practiceSettings(), history, SystemClock.elapsedRealtime(), System.currentTimeMillis());
    if (flushed != null) applyScored(flushed, false);
    // Any delayed callback from this round (next prompt, end of round, or milestone chime) ends with the round.
    ui.removeCallbacksAndMessages(round);
    practice.stop();
    endlessUnsynced = 0;
    ui.removeCallbacks(otherHandHint);
    ui.removeCallbacks(tick);
    sprintEndMs = 0L;
    sprintShownSec = 0;
    if (studio != null) {
      studio.updateSprint(0, 0);
      studio.roundEnded(saveRoundLog);
    }
    log(round.endedLine());
    if (staffNotes) log(staffEndedLine());
    String heard = voice.endedLine();
    if (heard != null && voiceOn) log(heard);
    refreshPath(true);
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if (round.done >= Progress.MIN_SAMPLES) {
      if (isSprint()) {
        String sbKey = "sprintBest" + activeHistoryMode();
        int prevBest = prefs.getInt(sbKey, 0);
        sprintNewBest = round.done > prevBest;
        if (sprintNewBest) prefs.edit().putInt(sbKey, round.done).apply();
      }
      roundLine = round.recap(getResources(), prefs.getInt(LAST_ROUND[activeHistoryMode()], 0), runs, isSprint(), sprintNewBest,
          blackKeys ? StatsStore.BLACK_DISPLAY : WHITE);
      showSummary();
    } else {
      showIdleTimer();
      setIdleHint();
      resetRound();
    }
    styleStartButton();
    if (speakDone && voiceOn && ttsOk && tts != null) {
      int queue = SystemClock.uptimeMillis() - saidAt < SAID_MS ? TextToSpeech.QUEUE_ADD : TextToSpeech.QUEUE_FLUSH;
      tts.speak(getString(R.string.voice_round_done), queue, null, "done");
    }
    if (pathDone == null && studio != null && pathStep() < LessonPath.STEPS && activeHistoryMode() == LessonPath.MODE[pathStep()] && round.done >= Progress.MIN_SAMPLES) {
      // A round on the step that did not finish it: the console says what is still short.
      studio.heard(tvPath.getText().toString());
    }
    if (pathDone != null) {
      if (studio != null) studio.heard(pathDone);
      if (voiceOn && ttsOk && tts != null) {
        int next = pathStep();
        tts.speak(next >= LessonPath.STEPS ? getString(R.string.path_voice_all) : getString(R.string.path_voice_next, modeLabel(LessonPath.MODE[next])),
            TextToSpeech.QUEUE_ADD, null, "path");
      }
    }
    if (saveRoundLog) {
      updateLogCopy();
      statsBackup.update(false, StatsBackup.REPORT_NONE);
    }
  }

  // ---------------------------------------------------------------- The path through the drills

  /** The step the player is on, or {@link LessonPath#STEPS} when every step is done. A step once reached stays reached. */
  private int pathStep() { return LessonPath.current(prefs.getInt("pathReached", 0)); }

  /**
   * Works out where each step stands against its mark and shows the one to be on. A step reached since
   * the last look is kept and logged; when it was the step the player was on and {@code tell} is set,
   * the round's summary, the console and the voice say so.
   */
  private void refreshPath(boolean tell) {
    pathStanding = LessonPath.standing(history);
    int before = prefs.getInt("pathReached", 0), now = before | LessonPath.reached(pathStanding);
    pathDone = null;
    if (now != before) {
      prefs.edit().putInt("pathReached", now).apply();
      for (int i = 0; i < LessonPath.STEPS; i++) {
        if ((now & ~before & 1 << i) != 0) log("path: step reached, lesson " + LessonPath.LESSON[i] + " " + StatsStore.modeWord(LessonPath.MODE[i]));
      }
      int next = LessonPath.current(now);
      if (tell && next != LessonPath.current(before)) {
        pathDone = next >= LessonPath.STEPS ? getString(R.string.path_done_all) : getString(R.string.path_done_next, modeLabel(LessonPath.MODE[next]));
      }
    }
    int step = LessonPath.current(now);
    log(step >= LessonPath.STEPS ? "path: every step is done"
        : "path: now at lesson " + LessonPath.LESSON[step] + " " + StatsStore.modeWord(LessonPath.MODE[step]) + ", " + lackText(pathStanding[step]));
    showPath();
  }

  private void showPath() {
    if (tvPath == null || pathStanding == null) return;
    int step = pathStep();
    boolean done = step >= LessonPath.STEPS;
    tvPath.setText(done ? getString(R.string.path_all_done)
        : getString(R.string.path_line, LessonPath.LESSON[step], modeLabel(LessonPath.MODE[step]), lackText(pathStanding[step])));
    btnPath.setVisibility(done || practice.running ? View.GONE : View.VISIBLE);
    if (!done) btnPath.setContentDescription(getString(R.string.path_go_description, modeLabel(LessonPath.MODE[step])));
  }

  /** What the console's button for the path says, or empty when there is no step to go to. */
  String studioPathLabel() {
    int step = pathStep();
    if (step >= LessonPath.STEPS) return "";
    int m = LessonPath.MODE[step];
    int label = m == StatsStore.STAFF_PAIR ? R.string.mode_staff_pairs_short : m == StatsStore.STAFF_BASS ? R.string.mode_staff_bass_short
        : m == StatsStore.RHYTHM ? R.string.rhythm_open : MODE_SHORT[m];
    return getString(R.string.path_next, getString(label));
  }

  /** What a step is still short of, in words. A time is from the prompt appearing, so with the voice on it says so. */
  private String lackText(LessonPath.Standing s) {
    String text;
    boolean timed = false;
    switch (s.lack) {
      case PROMPTS: text = getResources().getQuantityString(R.plurals.path_lack_prompts, s.want, s.have, s.want); break;
      case FIRST_TRY: text = getString(R.string.path_lack_first_try, s.have, s.want); break;
      case MEDIAN: text = getString(R.string.path_lack_median, Ui.seconds(s.have), Ui.seconds(s.want)); timed = true; break;
      case SLOWEST: text = getString(R.string.path_lack_slowest, Ui.seconds(s.have), Ui.seconds(s.want)); timed = true; break;
      case SLOW_NOTE: text = getString(R.string.path_lack_note, s.part, Ui.seconds(s.have), Ui.seconds(s.want)); timed = true; break;
      case SLOW_FINGER: text = getString(R.string.path_lack_finger, s.part, Ui.seconds(s.have), Ui.seconds(s.want)); timed = true; break;
      case GAP: text = getString(R.string.path_lack_gap, s.have, s.want); break;
      case CLEAN_STARTS: text = getResources().getQuantityString(R.plurals.path_lack_starts, s.want, s.have, s.want); break;
      case EVENNESS: text = getString(R.string.path_lack_even, s.have, s.want); break;
      case RHYTHM_NOTES:
        text = getString(R.string.path_lack_rhythm_notes, s.part, s.have, s.want, Rhythm.MARK_LOW_BPM, Rhythm.MARK_HIGH_BPM);
        break;
      case RHYTHM_IN_TIME: text = getString(R.string.path_lack_rhythm_time, s.part, s.have, s.want); break;
      default: return getString(R.string.path_state_done);
    }
    if (s.hand != 0) text = getString(R.string.path_lack_hand, text, getString(s.hand == 1 ? R.string.hand_right_word : R.string.hand_left_word));
    return timed && voiceOn ? getString(R.string.path_clock_voice, text) : text;
  }

  /** One touch from anywhere: the drill of the step to be on, the hand it is short on, and a round begun. */
  private void goToPathStep() {
    int step = pathStep();
    if (step >= LessonPath.STEPS || practice.running || pathStanding == null) return;
    int m = LessonPath.MODE[step], hand = pathStanding[step].hand;
    log("path: going to lesson " + LessonPath.LESSON[step] + " " + StatsStore.modeWord(m));
    studioReturnToPractice();
    if (m == StatsStore.RHYTHM) {
      // Rhythm has its own card: open it on the metre that is short, at a tempo the mark counts.
      openRhythm();
      int metre = pathStanding[step].metre == 0 ? rhythm.getMetre() : pathStanding[step].metre;
      int bpm = rhythm.getBpm() < Rhythm.MARK_LOW_BPM || rhythm.getBpm() > Rhythm.MARK_HIGH_BPM ? Rhythm.MARK_LOW_BPM : rhythm.getBpm();
      setRhythm(metre, bpm);
      log("path: rhythm card opened in " + rhythm.getMetre() + "/4 at " + rhythm.getBpm() + " bpm");
      return;
    }
    int uiMode = m == StatsStore.STAFF_PAIR || m == StatsStore.STAFF_BASS ? StatsStore.STAFF : m;
    if (uiMode != mode()) modeGroup.check(MODE_BUTTON[uiMode]);
    if (uiMode == StatsStore.STAFF) setStaffRound(m == StatsStore.STAFF_PAIR, m == StatsStore.STAFF_BASS);
    if (m != StatsStore.BOTH && hand != handFilter) {
      if (handsChoices != null && handsChoices.getChildCount() > hand) {
        handsChoices.check(handsChoices.getChildAt(hand).getId());
      } else {
        handFilter = hand;
        prefs.edit().putInt("handFilter", handFilter).apply();
        practice.initForMode(mode(), handFilter);
      }
    }
    start();
  }

  private void renderPath() {
    LinearLayout rows = findViewById(R.id.pathRows);
    rows.removeAllViews();
    if (pathStanding == null) return;
    int reached = prefs.getInt("pathReached", 0), now = LessonPath.current(reached);
    for (int i = 0; i < LessonPath.STEPS; i++) {
      boolean done = (reached & 1 << i) != 0;
      View row = getLayoutInflater().inflate(R.layout.row_summary, rows, false);
      ((TextView) row.findViewById(R.id.summaryLabel)).setText(getString(R.string.path_step, LessonPath.LESSON[i], modeLabel(LessonPath.MODE[i])));
      TextView v = row.findViewById(R.id.summaryValue);
      v.setText(done ? getString(R.string.path_state_done) : lackText(pathStanding[i]));
      v.setTextColor(done ? ContextCompat.getColor(this, R.color.tier_fast)
          : i == now ? Ui.attr(this, com.google.android.material.R.attr.colorOnSurface) : colorOnSurfaceVariant);
      rows.addView(row);
    }
  }

  /** Staff notes or Staff pairs at the end of a round, for the log: the figures its mark is judged on. */
  private String staffEndedLine() {
    int targetMode = activeHistoryMode();
    List<Integer> times = new ArrayList<>();
    List<Integer> gaps = new ArrayList<>();
    int prompts = 0, firstTry = 0;
    for (int i = Math.min(staffFrom, history.size()); i < history.size(); i++) {
      Rep r = history.get(i);
      if (r.mode() != targetMode) continue;
      if (r.attempt <= 1) prompts++;
      if (r.correct) {
        times.add(r.ms);
        if (r.gapMs >= 0) gaps.add(r.gapMs);
        if (r.attempt <= 1) firstTry++;
      }
    }
    Collections.sort(times);
    Collections.sort(gaps);
    if (targetMode == StatsStore.STAFF_PAIR) {
      if (times.isEmpty()) {
        return "staff pairs in the round: no pair read, " + practice.pairOneKeyMisses + " one-key misses, "
            + practice.pairApartMisses + " apart misses";
      }
      int median = times.get(times.size() / 2);
      String gapPart = gaps.isEmpty() ? "" : ", median gap " + gaps.get(gaps.size() / 2) + " ms";
      return "staff pairs in the round: " + prompts + " pairs, median " + median + " ms, "
          + (prompts == 0 ? 0 : firstTry * 100 / prompts) + "% first try" + gapPart
          + ", " + practice.pairOneKeyMisses + " one-key misses, " + practice.pairApartMisses + " apart misses";
    }
    String staffWord = targetMode == StatsStore.STAFF_BASS ? "bass staff in the round: " : "staff in the round: ";
    if (times.isEmpty()) return staffWord + "no note read, " + practice.octaveMisses + " octave misses";
    int median = times.get(times.size() / 2), slowest = times.get(Math.max(0, (int) Math.ceil(.9 * times.size()) - 1));
    return staffWord + prompts + " notes, median " + median + " ms, slowest tenth " + slowest + " ms, "
        + (prompts == 0 ? 0 : firstTry * 100 / prompts) + "% first try, " + practice.octaveMisses + " octave misses"
        + (staffFingers ? ", finger numbers on" : "") + (targetMode == StatsStore.STAFF_BASS && staffLow ? ", down to C2" : "");
  }

  private void resetRound() {
    round.reset();
    updateRoundHeader();
  }

  // ---------------------------------------------------------------- A written tune

  private MelodyDrill melody;
  private View melodyContent;
  private MaterialButton btnMelody, btnMelodyStart;
  private TextView tvMelodyTitle, tvMelodyTempo, tvMelodyResult;
  private View[] melodyChoices;
  private int melodyCount;
  private boolean melodyOpen;

  private void setUpMelody() {
    melodyContent = findViewById(R.id.melodyContent);
    btnMelody = findViewById(R.id.btnMelody);
    btnMelodyStart = findViewById(R.id.btnMelodyStart);
    tvMelodyTitle = findViewById(R.id.tvMelodyTitle);
    tvMelodyTempo = findViewById(R.id.tvMelodyTempo);
    tvMelodyResult = findViewById(R.id.tvMelodyResult);
    List<Melody> tunes;
    try (java.io.BufferedReader in = new java.io.BufferedReader(
        new java.io.InputStreamReader(getAssets().open("melodies.txt"), java.nio.charset.StandardCharsets.UTF_8))) {
      StringBuilder text = new StringBuilder();
      for (String line = in.readLine(); line != null; line = in.readLine()) text.append(line).append('\n');
      tunes = Melody.parse(text.toString());
    } catch (java.io.IOException | IllegalArgumentException e) {
      log("melody: the tunes could not be read: " + e.getMessage());
      btnMelody.setVisibility(View.GONE);
      return;
    }
    if (tunes.isEmpty()) { btnMelody.setVisibility(View.GONE); return; }
    melodyCount = tunes.size();
    melody = new MelodyDrill(findViewById(R.id.melodyView), tunes, new MelodyDrill.Host() {
      @Override public void melodyClick(boolean accent) { if (soundOn) audio.woodblock(accent ? 84 : 76); }
      @Override public void melodyFinger(Melody.Press press, Melody.Note note) {
        if (!hands.getRunning()) return;
        hands.press(StatsStore.modeWord(StatsStore.MELODY), "R", note.getFinger(), Staff.letter(note.getMidi()), press.getMidi(), true,
            verdict -> { if (verdict != null && verdict.sure) press.setFinger(verdict.finger); });
      }
      @Override public boolean melodyFingersChecked() { return hands.getRunning(); }
      @Override public void melodyDone(Melody.Result result, long start, long end) { melodyFinished(result, start); }
    });
    melody.set(prefs.getInt("melodyTune", 0), prefs.getBoolean("melodyStepped", true), prefs.getInt("melodyBpm", Melody.DEFAULT_BPM));
    MaterialButtonToggleGroup way = findViewById(R.id.melodyWay);
    way.check(melody.getStepped() ? R.id.melodyStep : R.id.melodyBeat);
    way.addOnButtonCheckedListener((g, id, checked) -> { if (checked) setMelody(melody.getIndex(), id == R.id.melodyStep, melody.getBpm()); });
    View prev = findViewById(R.id.melodyPrev), next = findViewById(R.id.melodyNext);
    View slower = findViewById(R.id.melodySlower), faster = findViewById(R.id.melodyFaster);
    prev.setOnClickListener(v -> setMelody(melody.getIndex() - 1, melody.getStepped(), melody.getBpm()));
    next.setOnClickListener(v -> setMelody(melody.getIndex() + 1, melody.getStepped(), melody.getBpm()));
    slower.setOnClickListener(v -> setMelody(melody.getIndex(), melody.getStepped(), melody.getBpm() - Melody.STEP_BPM));
    faster.setOnClickListener(v -> setMelody(melody.getIndex(), melody.getStepped(), melody.getBpm() + Melody.STEP_BPM));
    melodyChoices = new View[]{prev, next, slower, faster, findViewById(R.id.melodyStep), findViewById(R.id.melodyBeat)};
    btnMelody.setOnClickListener(v -> { if (melodyOpen) closeMelody(); else openMelody(); });
    btnMelodyStart.setOnClickListener(v -> { if (melody.getRunning()) stopMelody(); else startMelody(); });
    showMelodyChoices();
  }

  private void setMelody(int index, boolean stepped, int bpm) {
    if (melody.getRunning()) return;
    melody.set(index, stepped, bpm);
    prefs.edit().putInt("melodyTune", melody.getIndex()).putBoolean("melodyStepped", melody.getStepped()).putInt("melodyBpm", melody.getBpm()).apply();
    showMelodyChoices();
    tvMelodyResult.setText(melody.getStepped() ? R.string.melody_hint_step : R.string.melody_hint_beat);
  }

  private void showMelodyChoices() {
    Melody m = melody.getMelody();
    tvMelodyTitle.setText(getString(R.string.melody_title, m.getTitle(), m.getMetre(), melody.getIndex() + 1, melodyCount));
    tvMelodyTempo.setText(getString(R.string.rhythm_tempo, melody.getBpm()));
    tvMelodyTempo.setAlpha(melody.getStepped() ? 0.4f : 1f);
    findViewById(R.id.melodyView).setContentDescription(getString(R.string.melody_view_description, m.getTitle(), m.getBars(), m.getMetre()));
  }

  private void openMelody() {
    if (melodyOpen || melody == null) return;
    if (practice.running) stop();
    if (rhythmOpen) closeRhythm();
    if (scaleOpen) closeScale();
    melodyOpen = true;
    showingSummary = false;
    promptContent.setVisibility(View.GONE);
    summaryContent.setVisibility(View.GONE);
    melodyContent.setVisibility(View.VISIBLE);
    btnMelody.setText(R.string.rhythm_close);
    tvMelodyResult.setText(melody.getStepped() ? R.string.melody_hint_step : R.string.melody_hint_beat);
    log("melody: opened, " + melody.getMelody().getTitle());
  }

  private void closeMelody() {
    if (!melodyOpen) return;
    if (melody.getRunning()) stopMelody();
    melodyOpen = false;
    melodyContent.setVisibility(View.GONE);
    btnMelody.setText(R.string.melody_open);
    showPrompt();
  }

  private String melodyWay() {
    return melody.getStepped() ? "step by step" : "with the beat at " + melody.getBpm() + " bpm";
  }

  private void startMelody() {
    Melody m = melody.getMelody();
    melody.begin();
    log("melody: started, " + m.getTitle() + ", " + m.getMetre() + "/4, " + melodyWay() + ", " + m.getNotes().size() + " notes"
        + (hands.getRunning() ? ", fingers looked at" : ", fingers not looked at"));
    showMelodyRunning(true);
    tvMelodyResult.setText(melody.getStepped() ? R.string.melody_hint_step : R.string.melody_hint_beat);
  }

  private void stopMelody() {
    melody.cancel();
    log("melody: stopped before the end, nothing judged");
    showMelodyRunning(false);
  }

  private void showMelodyRunning(boolean running) {
    btnMelodyStart.setText(running ? R.string.rhythm_stop : R.string.melody_start);
    for (View v : melodyChoices) v.setEnabled(!running);
  }

  private void melodyFinished(Melody.Result r, long start) {
    showMelodyRunning(false);
    Melody m = r.getMelody();
    long wall = System.currentTimeMillis(), now = SystemClock.elapsedRealtime();
    long before = start;
    int number = 0;
    for (Melody.Judged j : r.getJudged()) {
      number++;
      Melody.Note n = j.getNote();
      Melody.Press press = j.getPress();
      String where = "melody: note " + number + " " + Staff.name(n.getMidi()) + " (bar " + (n.getBeat() / m.getMetre() + 1) + " beat "
          + (n.getBeat() % m.getMetre() + 1) + ", finger " + n.getFinger() + ")";
      if (press == null) { log(where + " not played"); continue; }
      int off = j.getOffsetMs();
      String played = SEMI_NAMES[Math.floorMod(press.getMidi(), 12)];
      log(where + (press.getMidi() == n.getMidi() ? "" : " answered with " + played)
          + (j.getWrongFirst() > 0 && press.getMidi() == n.getMidi() ? " after " + j.getWrongFirst() + " wrong" : "")
          + (r.getTimed() ? (off == 0 ? ", on the beat" : ", " + Math.abs(off) + " ms " + (off < 0 ? "early" : "late"))
              + ", held " + String.format(Locale.US, "%.2f", j.getHeldBeats()) + " beats" : "")
          + (press.getFinger() > 0 ? ", finger " + press.getFinger() + " seen" : "")
          + (press.getVelocity() > 0 ? ", struck " + press.getVelocity() : ""));
      int ms = r.getTimed() ? Math.abs(off) : (int) Math.max(0, Math.min(3600000L, press.getOn() - before));
      before = press.getOn();
      Rep rep = new Rep(wall - (now - press.getOn()), StatsStore.MELODY, true, n.getFinger(), Staff.letter(n.getMidi()), ms, j.getRightKey(),
          -1, -1, -1, true, played, j.getWrongFirst() + 1, n.getMidi(), press.getMidi(), press.getVelocity(), "treble",
          r.getBpm(), r.getTimed() ? off : Rep.NO_TIMING, n.getBeats(), r.getTimed() ? j.getHeldBeats() : Float.NaN, Rep.NO_TIMING);
      history.add(rep);
      persistRecorded(rep);
    }
    int even = r.getStrikeEvenness(), fingers = r.getFingerShare();
    log("melody in the round: " + m.getTitle() + ", " + m.getMetre() + "/4, " + melodyWay() + ", " + r.getNotes() + " notes, "
        + r.getKeyShare() + "% right keys, "
        + (fingers < 0 ? "fingers not seen" : fingers + "% right fingers of " + r.getFingersSeen() + " seen") + ", "
        + (r.getTimed() ? r.getTimeShare() + "% within " + Melody.NEAR_MS + " ms of the beat, " + r.getLongHeld() + " of " + r.getLongNotes()
            + " two-beat notes held long enough" : "no beat kept so time and held lengths not judged") + ", "
        + (even < 0 ? "striking not measured" : "striking " + even + "% even")
        + (r.getTimed() ? ", " + r.getExtras() + " extra presses" + (r.getMark() ? (fingers < 0 ? ", mark met for keys and time, fingers not judged" : ", mark met") : ", mark not met") : ""));
    StringBuilder text = new StringBuilder(getString(R.string.melody_keys, r.getKeyShare()));
    if (fingers >= 0) text.append(" · ").append(getString(R.string.melody_fingers, fingers));
    if (r.getTimed()) {
      text.append(" · ").append(getString(R.string.melody_time, r.getTimeShare(), Melody.NEAR_MS));
      text.append(" · ").append(getString(R.string.melody_held, r.getLongHeld(), r.getLongNotes()));
    }
    if (even >= 0) text.append(" · ").append(getString(R.string.melody_even, even));
    text.append("\n").append(r.getMark() ? getString(fingers < 0 ? R.string.melody_mark_met_unseen : R.string.melody_mark_met)
        : getString(R.string.melody_mark, Melody.MARK_KEYS, Melody.MARK_FINGERS, Melody.MARK_TIME, Melody.MARK_LOW_BPM, Melody.MARK_HIGH_BPM));
    tvMelodyResult.setText(text);
    if (studio != null) studio.heard(getString(R.string.melody_heard, r.getKeyShare()));
  }

  /** A key of the on-screen piano while a tune is being played. */
  private boolean melodyScreenKey(int keyIndex, boolean down, long at) {
    if (melody == null || !melody.getRunning() || keyIndex < 0) return false;
    int pitch = 60 + StatsStore.noteSemitone(WHITE[keyIndex % 7]) + (keyIndex >= 7 ? 12 : 0);
    if (down) {
      melody.noteOn(pitch, 0, at);
      if (soundOn) audio.note(pitch);
    } else {
      melody.noteOff(pitch, at);
    }
    return true;
  }

  // ---------------------------------------------------------------- The scale

  private ScaleDrill scale;
  private View scaleContent;
  private MaterialButton btnScale, btnScaleStart, btnScaleShape;
  private TextView tvScaleTempo, tvScaleResult;
  private View[] scaleChoices;
  private boolean scaleOpen;

  private void setUpScale() {
    scaleContent = findViewById(R.id.scaleContent);
    btnScale = findViewById(R.id.btnScale);
    btnScaleStart = findViewById(R.id.btnScaleStart);
    tvScaleTempo = findViewById(R.id.tvScaleTempo);
    tvScaleResult = findViewById(R.id.tvScaleResult);
    scale = new ScaleDrill(findViewById(R.id.scaleView), new ScaleDrill.Host() {
      @Override public void scaleClick() { if (soundOn) audio.woodblock(76); }
      @Override public void scaleFinger(Scale.Press press, boolean right, int finger) {
        if (!hands.getRunning()) return;
        hands.press(StatsStore.modeWord(StatsStore.SCALE), right ? "R" : "L", finger, Staff.letter(press.getMidi()), press.getMidi(), true,
            verdict -> { if (verdict != null && verdict.sure) press.setFinger(verdict.finger); });
      }
      @Override public boolean scaleFingersChecked() { return hands.getRunning(); }
      @Override public void scaleDone(Scale.Run run, int streak) { scaleFinished(run, streak); }
      @Override public void scaleTogetherDone(Scale.Together run, int streak) { scaleTogetherFinished(run, streak); }
      @Override public void scaleWrongKey(int step, int played) { scaleEndedOnWrongKey(step, played); }
    });
    Scale.Pattern[] patterns = Scale.Pattern.values();
    int[] picks = {R.id.scaleRight, R.id.scaleLeft, R.id.scaleOutward, R.id.scaleParallel};
    Scale.Shape[] shapes = Scale.Shape.values();
    scale.set(patterns[Math.floorMod(prefs.getInt("scalePattern", 0), patterns.length)], prefs.getInt("scaleBpm", 0),
        shapes[Math.floorMod(prefs.getInt("scaleShape", 0), shapes.length)]);
    btnScaleShape = findViewById(R.id.scaleShape);
    btnScaleShape.setOnClickListener(v -> {
      if (scale.getRunning()) return;
      scale.set(scale.getPattern(), scale.getBpm(), shapes[(scale.getShape().ordinal() + 1) % shapes.length]);
      setScale(scale.getPattern(), scale.getBpm());
    });
    MaterialButtonToggleGroup hand = findViewById(R.id.scaleHand);
    hand.check(picks[scale.getPattern().ordinal()]);
    hand.addOnButtonCheckedListener((g, id, checked) -> {
      if (!checked) return;
      for (int i = 0; i < picks.length; i++) if (picks[i] == id) setScale(patterns[i], scale.getBpm());
    });
    View slower = findViewById(R.id.scaleSlower), faster = findViewById(R.id.scaleFaster);
    // Below the slowest click there is none, and from none the next step up is the slowest.
    slower.setOnClickListener(v -> setScale(scale.getPattern(), scale.getPattern().slower(scale.getBpm())));
    faster.setOnClickListener(v -> setScale(scale.getPattern(), scale.getPattern().faster(scale.getBpm())));
    scaleChoices = new View[]{slower, faster, btnScaleShape, findViewById(R.id.scaleRight), findViewById(R.id.scaleLeft),
        findViewById(R.id.scaleOutward), findViewById(R.id.scaleParallel)};
    btnScale.setOnClickListener(v -> { if (scaleOpen) closeScale(); else openScale(); });
    btnScaleStart.setOnClickListener(v -> { if (scale.getRunning()) stopScale(); else startScale(); });
    showScaleChoices();
  }

  private void setScale(Scale.Pattern pattern, int bpm) {
    if (scale.getRunning()) return;
    scale.set(pattern, bpm, scale.getShape());
    prefs.edit().putInt("scalePattern", scale.getPattern().ordinal()).putInt("scaleBpm", scale.getBpm())
        .putInt("scaleShape", scale.getShape().ordinal()).apply();
    showScaleChoices();
    tvScaleResult.setText(scaleHint());
  }

  private int scaleHint() {
    if (scale.getShape() == Scale.Shape.SWELL) return R.string.scale_hint_swell;
    if (scale.getShape() == Scale.Shape.FADE) return R.string.scale_hint_fade;
    switch (scale.getPattern()) {
      case LEFT: return R.string.scale_hint_left;
      case OUTWARD: return R.string.scale_hint_outward;
      case PARALLEL: return R.string.scale_hint_parallel;
      default: return R.string.scale_hint_right;
    }
  }

  private static String spaced(int[] numbers) {
    StringBuilder sb = new StringBuilder();
    for (int n : numbers) sb.append(sb.length() == 0 ? "" : " ").append(n);
    return sb.toString();
  }

  private void showScaleChoices() {
    Scale.Pattern pattern = scale.getPattern();
    boolean right = pattern == Scale.Pattern.RIGHT;
    tvScaleTempo.setText(scale.getBpm() == 0 ? getString(R.string.scale_no_click) : getString(R.string.rhythm_tempo, scale.getBpm()));
    Scale.Shape shape = scale.getShape();
    String shapeName = getString(shape == Scale.Shape.SWELL ? R.string.scale_shape_swell : shape == Scale.Shape.FADE ? R.string.scale_shape_fade
        : R.string.scale_shape_even);
    btnScaleShape.setText(shapeName);
    btnScaleShape.setContentDescription(getString(R.string.scale_shape_description, shapeName));
    // Loud and soft are shaped by one hand at a time.
    btnScaleShape.setVisibility(pattern.getTogether() ? View.GONE : View.VISIBLE);
    findViewById(R.id.scaleView).setContentDescription(pattern.getTogether()
        ? getString(R.string.scale_view_description_together,
            getString(pattern == Scale.Pattern.OUTWARD ? R.string.scale_outward : R.string.scale_parallel),
            spaced(Scale.fingers(true)), spaced(Scale.leftFingers(pattern)))
        : getString(R.string.scale_view_description, getString(right ? R.string.scale_right : R.string.scale_left), spaced(Scale.fingers(right))));
  }

  private void openScale() {
    if (scaleOpen) return;
    if (practice.running) stop();
    if (rhythmOpen) closeRhythm();
    if (melodyOpen) closeMelody();
    scaleOpen = true;
    showingSummary = false;
    promptContent.setVisibility(View.GONE);
    summaryContent.setVisibility(View.GONE);
    scaleContent.setVisibility(View.VISIBLE);
    btnScale.setText(R.string.rhythm_close);
    tvScaleResult.setText(scaleHint());
    log("scale: opened");
  }

  private void closeScale() {
    if (!scaleOpen) return;
    if (scale.getRunning()) stopScale();
    scaleOpen = false;
    scaleContent.setVisibility(View.GONE);
    btnScale.setText(R.string.scale_open);
    showPrompt();
  }

  private String scaleWay() {
    String[] names = {"right hand", "left hand", "hands together outward", "hands together in parallel"};
    Scale.Shape shape = scale.getShape();
    return names[scale.getPattern().ordinal()] + (shape == Scale.Shape.SWELL ? ", louder going up" : shape == Scale.Shape.FADE ? ", softer going up" : "")
        + ", " + (scale.getBpm() == 0 ? "no click" : "click at " + scale.getBpm() + " bpm");
  }

  private void startScale() {
    scale.begin();
    log("scale: started, C major one octave, " + scaleWay() + (hands.getRunning() ? ", fingers checked" : ", fingers not checked"));
    showScaleRunning(true);
    tvScaleResult.setText(scaleHint());
  }

  private void stopScale() {
    scale.cancel();
    log("scale: stopped before the end, nothing measured");
    showScaleRunning(false);
  }

  private void showScaleRunning(boolean running) {
    btnScaleStart.setText(running ? R.string.rhythm_stop : R.string.scale_start);
    for (View v : scaleChoices) v.setEnabled(!running);
  }

  private void scaleEndedOnWrongKey(int step, int played) {
    showScaleRunning(false);
    if (scale.getPattern().getTogether()) {
      int l = Scale.leftKeys(scale.getPattern())[step], r = Scale.rightKeys()[step];
      log("scale in the round: " + scaleWay() + ", ended at step " + (step + 1) + " of " + Scale.NOTES + ": " + Staff.name(l)
          + (l == r ? "" : " with " + Staff.name(r)) + " was wanted, " + Staff.name(played) + " was played. Not a clean run");
      tvScaleResult.setText(getString(R.string.scale_wrong_keys, step + 1, Staff.name(l), Staff.name(r), Staff.name(played)));
      if (studio != null) studio.heard(getString(R.string.scale_heard_wrong, step + 1));
      return;
    }
    boolean right = scale.getPattern() == Scale.Pattern.RIGHT;
    int asked = Scale.keys(right)[step], finger = Scale.fingers(right)[step];
    log("scale in the round: " + scaleWay() + ", ended at step " + (step + 1) + " of " + Scale.NOTES + ": " + Staff.name(asked) + " with finger "
        + finger + " was wanted, " + Staff.name(played) + " was played. Not a clean run");
    tvScaleResult.setText(getString(R.string.scale_wrong_key, step + 1, Staff.letter(asked), finger, Staff.name(played)));
    if (studio != null) studio.heard(getString(R.string.scale_heard_wrong, step + 1));
  }

  private void scaleFinished(Scale.Run r, int streak) {
    showScaleRunning(false);
    boolean right = r.getRight();
    int[] fingers = Scale.fingers(right);
    List<Integer> gaps = r.getGaps();
    Integer gap = r.getMedianGap(), crossStrength = r.getCrossingStrength();
    int timing = r.getTimingEvenness(), striking = r.getStrikeEvenness(), crossTime = r.getCrossingTime(), wrong = r.getWrongFingerStep();
    long wall = System.currentTimeMillis(), now = SystemClock.elapsedRealtime();
    List<Scale.Press> presses = r.getPresses();
    for (int i = 0; i < presses.size(); i++) {
      Scale.Press press = presses.get(i);
      boolean ok = press.getFinger() == 0 || press.getFinger() == fingers[i];
      boolean last = i == presses.size() - 1;
      int ms = i == 0 ? 0 : (int) Math.max(0, Math.min(3600000L, press.getOn() - presses.get(i - 1).getOn()));
      // A gap is only known where the key before was heard coming up.
      int into = i > 0 && presses.get(i - 1).getOff() >= 0 ? gaps.get(i - 1) : Rep.NO_TIMING;
      Rep rep = new Rep(wall - (now - press.getOn()), StatsStore.SCALE, right, fingers[i], Staff.letter(press.getMidi()), ms, ok,
          -1, last ? r.getDurationMs() : -1, last ? timing : -1, true, SEMI_NAMES[Math.floorMod(press.getMidi(), 12)], 1,
          press.getMidi(), press.getMidi(), press.getVelocity(), right ? "treble" : "bass",
          scale.getBpm(), Rep.NO_TIMING, 1f, Float.NaN, into);
      history.add(rep);
      persistRecorded(rep);
    }
    if (scale.getShape() != Scale.Shape.EVEN) { scaleShapeFinished(r, streak); return; }
    Scale.Lack lack = r.getLack();
    String crossings = (crossTime == 0 ? "crossing notes reached in the same time as the rest"
            : "crossing notes reached " + Math.abs(crossTime) + "% " + (crossTime > 0 ? "slower" : "quicker") + " than the rest")
        + (crossStrength == null ? "" : crossStrength == 0 ? " and struck as hard as the run's mean"
            : " and struck " + Math.abs(crossStrength) + "% " + (crossStrength > 0 ? "harder" : "softer") + " than the run's mean");
    log("scale in the round: " + scaleWay() + ", " + r.getDurationMs() + " ms, timing " + timing + "% even, "
        + (striking < 0 ? "striking not measured" : "striking " + striking + "% even") + ", "
        + (gap == null ? "key releases not heard" : gap < 0 ? "median overlap " + (-gap) + " ms" : "median gap " + gap + " ms") + ", " + crossings + ", "
        + (r.getFingersSeen() == 0 ? "fingers not seen"
            : wrong < 0 ? "right fingers on all " + r.getFingersSeen() + " seen"
            : "wrong finger at step " + (wrong + 1) + " (" + Staff.name(presses.get(wrong).getMidi()) + " takes " + fingers[wrong] + ", "
                + presses.get(wrong).getFinger() + " seen)")
        + ", " + (lack == null ? "meets the mark, " + streak + " in a row" : "short of the mark: " + lack.name().toLowerCase(Locale.US)));
    StringBuilder text = new StringBuilder();
    if (wrong >= 0) {
      text.append(getString(R.string.scale_wrong_finger, wrong + 1, Staff.letter(presses.get(wrong).getMidi()), fingers[wrong], presses.get(wrong).getFinger())).append("\n");
    }
    text.append(capitalised(getString(R.string.scale_timing, timing)));
    if (striking >= 0) text.append(" · ").append(getString(R.string.scale_striking, striking));
    if (gap != null) text.append(" · ").append(gap < 0 ? getString(R.string.scale_overlap, -gap) : getString(R.string.scale_gap, gap));
    text.append(" · ").append(crossTime == 0 ? getString(R.string.scale_crossing_time_even)
        : getString(crossTime > 0 ? R.string.scale_crossing_slow : R.string.scale_crossing_quick, Math.abs(crossTime)));
    if (crossStrength != null) {
      text.append(' ').append(crossStrength == 0 ? getString(R.string.scale_crossing_same)
          : getString(crossStrength > 0 ? R.string.scale_crossing_loud : R.string.scale_crossing_soft, Math.abs(crossStrength)));
    }
    text.append("\n").append(lack == Scale.Lack.FINGER ? getString(R.string.scale_work_finger)
        : lack == Scale.Lack.TIMING ? getString(R.string.scale_work_timing, Scale.MARK_EVENNESS)
        : lack == Scale.Lack.CROSSING ? getString(R.string.scale_work_crossing, Scale.MARK_CROSSING_STRENGTH)
        : lack == Scale.Lack.DETACHED ? getString(R.string.scale_work_detached, Scale.MARK_GAP_MS)
        : streak >= Scale.MARK_RUNS ? getString(R.string.scale_mark_met, streak)
        : getString(R.string.scale_streak, streak, Scale.MARK_RUNS));
    tvScaleResult.setText(text);
    if (studio != null) studio.heard(getString(lack == null ? R.string.scale_heard_clean : R.string.scale_heard, timing));
  }

  private String scaleChange(int change, boolean forLog) {
    if (Math.abs(change) < Scale.LEVEL) return forLog ? "stayed level (" + (change > 0 ? "+" : "") + change + ")" : getString(R.string.scale_level);
    return forLog ? (change > 0 ? "rose by " : "fell by ") + Math.abs(change) : getString(change > 0 ? R.string.scale_rose : R.string.scale_fell, Math.abs(change));
  }

  /** The result of a run that was asked to get louder and softer: the rise and fall over each half, with the timing. */
  private void scaleShapeFinished(Scale.Run r, int streak) {
    Scale.Shape shape = scale.getShape();
    Integer up = r.change(true), back = r.change(false);
    int timing = r.getTimingEvenness(), wrong = r.getWrongFingerStep();
    Scale.Lack lack = r.lack(shape);
    int[] fingers = Scale.fingers(r.getRight());
    List<Scale.Press> presses = r.getPresses();
    StringBuilder struck = new StringBuilder();
    for (Scale.Press p : presses) struck.append(struck.length() == 0 ? "" : " ").append(p.getVelocity());
    log("scale: struck at each step: " + struck);
    log("scale in the round: " + scaleWay() + ", " + r.getDurationMs() + " ms, timing " + timing + "% even, "
        + (up == null ? "strike strength not given so loud and soft not measured"
            : "going up strength " + scaleChange(up, true) + ", coming back " + scaleChange(back, true)) + ", "
        + (r.getFingersSeen() == 0 ? "fingers not seen"
            : wrong < 0 ? "right fingers on all " + r.getFingersSeen() + " seen"
            : "wrong finger at step " + (wrong + 1) + " (" + Staff.name(presses.get(wrong).getMidi()) + " takes " + fingers[wrong] + ", "
                + presses.get(wrong).getFinger() + " seen)")
        + ", " + (lack == null ? "meets the mark" : "short of the mark: " + lack.name().toLowerCase(Locale.US)));
    StringBuilder text = new StringBuilder();
    if (wrong >= 0) {
      text.append(getString(R.string.scale_wrong_finger, wrong + 1, Staff.letter(presses.get(wrong).getMidi()), fingers[wrong], presses.get(wrong).getFinger())).append("\n");
    }
    if (up == null) {
      text.append(getString(R.string.scale_shape_unheard));
    } else {
      text.append(getString(R.string.scale_shape_result, scaleChange(up, false), scaleChange(back, false), timing));
      text.append("\n").append(lack == Scale.Lack.FINGER ? getString(R.string.scale_work_finger)
          : lack == Scale.Lack.SHAPE ? getString(shape == Scale.Shape.SWELL ? R.string.scale_work_shape_swell : R.string.scale_work_shape_fade, Scale.MARK_SPAN)
          : lack == Scale.Lack.TIMING ? getString(R.string.scale_work_shape_timing, Scale.MARK_EVENNESS_SHAPED)
          : getString(R.string.scale_shape_met, Scale.MARK_SPAN, Scale.MARK_EVENNESS_SHAPED));
    }
    tvScaleResult.setText(text);
    if (studio != null && up != null) studio.heard(getString(R.string.scale_heard_shape, scaleChange(up, false), scaleChange(back, false)));
  }

  private void scaleTogetherFinished(Scale.Together r, int streak) {
    showScaleRunning(false);
    Scale.Pattern pattern = r.getPattern();
    int[] leftFingers = Scale.leftFingers(pattern), rightFingers = Scale.fingers(true);
    int timing = r.getTimingEvenness(), gap = r.getMedianGap(), lead = r.getLead(), pace = r.getPace(), wrong = r.getWrongFingerStep();
    long wall = System.currentTimeMillis(), now = SystemClock.elapsedRealtime();
    List<Scale.Both> steps = r.getSteps();
    StringBuilder each = new StringBuilder();
    for (int i = 0; i < steps.size(); i++) {
      Scale.Both step = steps.get(i);
      each.append(i == 0 ? "" : " ").append(step.getShared() ? "-" : String.valueOf(step.getGap()));
      int ms = i == 0 ? 0 : (int) Math.max(0, Math.min(3600000L, step.getAt() - steps.get(i - 1).getAt()));
      // One row a hand, with the distance between the hands where Hands Together keeps it. The shared middle C is one row.
      for (int hand = 0; hand < (step.getShared() ? 1 : 2); hand++) {
        boolean right = hand == 1 || step.getShared();
        Scale.Press press = right ? step.getRight() : step.getLeft();
        int finger = (right ? rightFingers : leftFingers)[i];
        Rep rep = new Rep(wall - (now - press.getOn()), StatsStore.SCALE, right, finger, Staff.letter(press.getMidi()), ms,
            press.getFinger() == 0 || press.getFinger() == finger,
            step.getShared() ? -1 : Math.abs(step.getGap()), -1, -1, true, SEMI_NAMES[Math.floorMod(press.getMidi(), 12)], 1,
            press.getMidi(), press.getMidi(), press.getVelocity(), press.getMidi() < 60 ? "bass" : "treble",
            scale.getBpm(), Rep.NO_TIMING, 1f, Float.NaN, Rep.NO_TIMING);
        history.add(rep);
        persistRecorded(rep);
      }
    }
    Scale.Lack lack = r.getLack();
    log("scale: right hand after the left at each step, ms: " + each);
    String wrongHand = r.getWrongFingerRight() ? "right hand" : "left hand";
    Scale.Press wrongPress = wrong < 0 ? null : r.getWrongFingerRight() ? steps.get(wrong).getRight() : steps.get(wrong).getLeft();
    int wrongWanted = wrong < 0 ? 0 : (r.getWrongFingerRight() ? rightFingers : leftFingers)[wrong];
    log("scale in the round: " + scaleWay() + ", " + r.getDurationMs() + " ms, " + pace + " steps a minute, timing " + timing + "% even, "
        + "median gap between the hands " + gap + " ms, " + (lead == 0 ? "neither hand first" : lead > 0 ? "left hand first" : "right hand first") + ", "
        + (r.getFingersSeen() == 0 ? "fingers not seen"
            : wrong < 0 ? "right fingers on all " + r.getFingersSeen() + " seen"
            : "wrong finger at step " + (wrong + 1) + " in the " + wrongHand + " (" + Staff.name(wrongPress.getMidi()) + " takes " + wrongWanted + ", "
                + wrongPress.getFinger() + " seen)")
        + ", " + (lack == null ? "meets the mark, " + streak + " in a row" : "short of the mark: " + lack.name().toLowerCase(Locale.US)));
    StringBuilder text = new StringBuilder();
    if (wrong >= 0) {
      text.append(getString(R.string.scale_wrong_finger_hand, wrong + 1, Staff.letter(wrongPress.getMidi()),
          getString(r.getWrongFingerRight() ? R.string.scale_hand_right : R.string.scale_hand_left), wrongWanted, wrongPress.getFinger())).append("\n");
    }
    text.append(capitalised(getString(R.string.scale_hands_gap, gap)));
    if (lead != 0) text.append(", ").append(getString(lead > 0 ? R.string.scale_hands_left_first : R.string.scale_hands_right_first));
    text.append(" · ").append(getString(R.string.scale_timing, timing)).append(" · ").append(getString(R.string.scale_pace, pace));
    text.append("\n").append(lack == Scale.Lack.FINGER ? getString(R.string.scale_work_finger)
        : lack == Scale.Lack.APART ? getString(R.string.scale_work_apart, Scale.MARK_HANDS_GAP_MS)
        : lack == Scale.Lack.TIMING ? getString(R.string.scale_work_timing_together, Scale.MARK_EVENNESS_TOGETHER)
        : lack == Scale.Lack.SLOW ? getString(R.string.scale_work_slow, Scale.MARK_PACE)
        : streak >= pattern.getMarkRuns() ? getString(R.string.scale_mark_met, streak)
        : getString(R.string.scale_streak, streak, pattern.getMarkRuns()));
    tvScaleResult.setText(text);
    if (studio != null) studio.heard(getString(R.string.scale_heard_together, gap));
  }

  private static String capitalised(String s) {
    return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }

  /** A key of the on-screen piano while the scale is being played: its octave stands for whichever the hand uses, and for both hands together. */
  private boolean scaleScreenKey(int keyIndex, boolean down, long at) {
    if (scale == null || !scale.getRunning() || keyIndex < 0) return false;
    int pitch = scale.screenKey(keyIndex, down, at);
    if (down && soundOn) audio.note(pitch);
    return true;
  }

  // ---------------------------------------------------------------- Rhythm drill

  private RhythmDrill rhythm;
  private View rhythmContent;
  private MaterialButton btnRhythm, btnRhythmStart;
  private TextView tvRhythmTempo, tvRhythmResult;
  private View[] rhythmChoices;
  private boolean rhythmOpen;

  private void setUpRhythm() {
    rhythmContent = findViewById(R.id.rhythmContent);
    btnRhythm = findViewById(R.id.btnRhythm);
    btnRhythmStart = findViewById(R.id.btnRhythmStart);
    tvRhythmTempo = findViewById(R.id.tvRhythmTempo);
    tvRhythmResult = findViewById(R.id.tvRhythmResult);
    RhythmView view = findViewById(R.id.rhythmView);
    rhythm = new RhythmDrill(view, new RhythmDrill.Host() {
      @Override public void rhythmClick(boolean accent) { if (soundOn) audio.woodblock(accent ? 84 : 76); }
      @Override public void rhythmDone(Rhythm.Result result, long start, long end) { rhythmFinished(result, start); }
    }, new Random());
    rhythm.set(prefs.getInt("rhythmMetre", 4), prefs.getInt("rhythmBpm", Rhythm.DEFAULT_BPM));
    MaterialButtonToggleGroup metre = findViewById(R.id.rhythmMetre);
    metre.check(rhythm.getMetre() == 3 ? R.id.rhythmThree : R.id.rhythmFour);
    metre.addOnButtonCheckedListener((g, id, checked) -> { if (checked) setRhythm(id == R.id.rhythmThree ? 3 : 4, rhythm.getBpm()); });
    View slower = findViewById(R.id.rhythmSlower), faster = findViewById(R.id.rhythmFaster);
    slower.setOnClickListener(v -> setRhythm(rhythm.getMetre(), rhythm.getBpm() - Rhythm.STEP_BPM));
    faster.setOnClickListener(v -> setRhythm(rhythm.getMetre(), rhythm.getBpm() + Rhythm.STEP_BPM));
    rhythmChoices = new View[]{findViewById(R.id.rhythmThree), findViewById(R.id.rhythmFour), slower, faster};
    btnRhythm.setOnClickListener(v -> { if (rhythmOpen) closeRhythm(); else openRhythm(); });
    btnRhythmStart.setOnClickListener(v -> { if (rhythm.getRunning()) stopRhythm(); else startRhythm(); });
    showRhythmChoices();
  }

  private void setRhythm(int metre, int bpm) {
    if (rhythm.getRunning()) return;
    rhythm.set(metre, bpm);
    prefs.edit().putInt("rhythmMetre", rhythm.getMetre()).putInt("rhythmBpm", rhythm.getBpm()).apply();
    showRhythmChoices();
  }

  private void showRhythmChoices() {
    tvRhythmTempo.setText(getString(R.string.rhythm_tempo, rhythm.getBpm()));
    Rhythm.Phrase p = rhythm.getPhrase();
    StringBuilder lengths = new StringBuilder();
    for (Rhythm.Note n : p.getNotes()) lengths.append(lengths.length() == 0 ? "" : " ").append(n.getBeats());
    findViewById(R.id.rhythmView).setContentDescription(getString(R.string.rhythm_view_description, p.getMetre(), lengths));
  }

  private void openRhythm() {
    if (rhythmOpen) return;
    if (practice.running) stop();
    if (melodyOpen) closeMelody();
    if (scaleOpen) closeScale();
    rhythmOpen = true;
    showingSummary = false;
    promptContent.setVisibility(View.GONE);
    summaryContent.setVisibility(View.GONE);
    rhythmContent.setVisibility(View.VISIBLE);
    btnRhythm.setText(R.string.rhythm_close);
    tvRhythmResult.setText(R.string.rhythm_hint);
    log("rhythm: opened, " + rhythm.getMetre() + "/4 at " + rhythm.getBpm() + " bpm");
  }

  private void closeRhythm() {
    if (!rhythmOpen) return;
    if (rhythm.getRunning()) stopRhythm();
    rhythmOpen = false;
    rhythmContent.setVisibility(View.GONE);
    btnRhythm.setText(R.string.rhythm_open);
    showPrompt();
  }

  private void startRhythm() {
    rhythm.begin();
    Rhythm.Phrase p = rhythm.getPhrase();
    int twos = 0;
    for (Rhythm.Note n : p.getNotes()) if (n.getBeats() == 2) twos++;
    log("rhythm: started, " + p.getMetre() + "/4 at " + rhythm.getBpm() + " bpm, " + p.getNotes().size() + " notes, "
        + twos + " of two beats" + (soundOn ? "" : ", sound off so no click"));
    showRhythmChoices();
    showRhythmRunning(true);
    tvRhythmResult.setText(R.string.rhythm_playing);
  }

  private void stopRhythm() {
    rhythm.cancel();
    log("rhythm: stopped before the end, nothing judged");
    showRhythmRunning(false);
    tvRhythmResult.setText(R.string.rhythm_hint);
  }

  private void showRhythmRunning(boolean running) {
    btnRhythmStart.setText(running ? R.string.rhythm_stop : R.string.rhythm_start);
    for (View v : rhythmChoices) v.setEnabled(!running);
  }

  /** A key of the on-screen piano while the click runs: it answers as any key does. Its length is as good as the touch. */
  private boolean rhythmScreenKey(int keyIndex, boolean down, long at) {
    if (rhythm == null || !rhythm.getRunning() || keyIndex < 0) return false;
    int pitch = 60 + StatsStore.noteSemitone(WHITE[keyIndex % 7]) + (keyIndex >= 7 ? 12 : 0);
    if (down) {
      rhythm.noteOn(pitch, 0, at);
      if (soundOn) audio.note(pitch);
    } else {
      rhythm.noteOff(pitch, at);
    }
    return true;
  }

  private void rhythmFinished(Rhythm.Result r, long start) {
    showRhythmRunning(false);
    int bpm = r.getBpm(), metre = r.getMetre();
    long wall = System.currentTimeMillis(), now = SystemClock.elapsedRealtime();
    int number = 0;
    for (Rhythm.Judged j : r.getJudged()) {
      number++;
      Rhythm.Note n = j.getNote();
      String where = "rhythm: note " + number + " (bar " + (n.getBeat() / metre + 1) + " beat " + (n.getBeat() % metre + 1)
          + ", " + n.getBeats() + (n.getBeats() == 1 ? " beat)" : " beats)");
      Rhythm.Press press = j.getPress();
      if (press == null) { log(where + " not played"); continue; }
      int off = j.getOffsetMs();
      log(where + (off == 0 ? " on the beat" : " " + Math.abs(off) + " ms " + (off < 0 ? "early" : "late"))
          + ", held " + String.format(Locale.US, "%.2f", j.getHeldBeats()) + " beats"
          + (n.getBeats() == 2 && !j.getHeldEnough() ? ", let go short" : ""));
      String name = SEMI_NAMES[Math.floorMod(press.getMidi(), 12)];
      Rep rep = new Rep(wall - (now - press.getOn()), StatsStore.RHYTHM, true, 0, name, Math.abs(off), j.getNear(),
          -1, -1, -1, false, name, 1, -1, press.getMidi(), press.getVelocity(), "",
          bpm, off, n.getBeats(), j.getHeldBeats(), Rep.NO_TIMING);
      rep.metre = metre;
      history.add(rep);
      persistRecorded(rep);
    }
    for (Rhythm.Press extra : r.getExtras()) {
      log("rhythm: a press where no note is written, " + (extra.getOn() - start) + " ms from the first beat");
    }
    Integer bias = r.getBias();
    log("rhythm in the round: " + metre + "/4 at " + bpm + " bpm, " + r.getNotes() + " notes, " + r.getPlayed() + " played, "
        + r.getNearShare() + "% within " + Rhythm.NEAR_MS + " ms of the beat, "
        + r.getLongHeld() + " of " + r.getLongNotes() + " two-beat notes held " + Rhythm.HELD_BEATS + " beats or more, "
        + r.getExtras().size() + " extra presses"
        + (bias == null ? "" : ", typically " + Math.abs(bias) + " ms " + (bias < 0 ? "early" : "late")
            + " (half within " + r.getSpread() + " ms of that), " + r.getNearShareAboutTypical() + "% in time once that is taken off")
        + (r.getMark() ? ", mark met" : ", mark not met"));
    String text;
    if (r.getPlayed() == 0) {
      text = getString(R.string.rhythm_none_played);
    } else {
      text = getString(R.string.rhythm_result, r.getNearShare(), Rhythm.NEAR_MS,
          getString(R.string.rhythm_held, r.getLongHeld(), r.getLongNotes()));
      if (bias != null && Math.abs(bias) >= Rhythm.BIAS_MS) {
        text += " · " + getString(bias > 0 ? R.string.rhythm_typical_late : R.string.rhythm_typical_early, Math.abs(bias));
      }
      text += "\n" + getString(r.getMark() ? R.string.rhythm_mark_met : R.string.rhythm_mark_tempo,
          Rhythm.MARK_SHARE, Rhythm.MARK_LOW_BPM, Rhythm.MARK_HIGH_BPM);
    }
    tvRhythmResult.setText(text);
    if (studio != null && r.getPlayed() > 0) studio.heard(getString(R.string.rhythm_heard, r.getNearShare()));
    // Rhythm is a step on the path: a round may have finished it, or changed what it is short of.
    boolean onStep = pathStep() < LessonPath.STEPS && LessonPath.MODE[pathStep()] == StatsStore.RHYTHM;
    refreshPath(onStep);
    if (pathDone != null) {
      tvRhythmResult.append("\n" + pathDone);
      if (studio != null) studio.heard(pathDone);
    }
  }

  private void showPrompt() {
    if (rhythmOpen) { closeRhythm(); return; }
    if (melodyOpen) { closeMelody(); return; }
    if (scaleOpen) { closeScale(); return; }
    showingSummary = false;
    summaryContent.setVisibility(View.GONE);
    promptContent.setVisibility(View.VISIBLE);
  }

  private void styleStartButton() {
    boolean running = practice.running;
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
    showPath();
    if (studio != null) studio.updateCue();
  }

  private void showIdleTimer() {
    tvTimer.setText(Ui.seconds(0));
    tvTimer.setTextColor(Ui.withAlpha(colorOnSurfaceVariant, 0x80));
  }

  /** Nothing ever played and no keyboard to play it on: the hints point at the on-screen keys. */
  private boolean newcomer() { return history.isEmpty() && !studioMidiConnected && studio == null; }

  private void setIdleHint() {
    if (newcomer() && lettersOnly) { say(getString(R.string.hint_idle_first), false); return; }
    // Once a stage is in hand and the next one is still untouched, point at it.
    int next = nextStep();
    if (next == StatsStore.FINGER) say(getString(R.string.hint_next_finger), true);
    else if (next == StatsStore.BOTH) say(getString(R.string.hint_next_both), true);
    else if (next == StatsStore.RUNS) say(getString(R.string.hint_next_runs), true);
    else say(getString(lettersOnly ? R.string.hint_idle_letters : bothHands ? R.string.hint_idle_both : runs ? R.string.hint_idle_runs : blackKeys ? R.string.hint_idle_black : holdPlay ? R.string.hint_idle_hold : staffNotes ? (staffPairs ? R.string.hint_idle_staff_pairs : staffBass ? R.string.hint_idle_staff_bass : R.string.hint_idle_staff) : R.string.hint_idle_finger), false);
  }

  /** The mode to move on to, or -1 if this one still needs work or the next has already been started. */
  private int nextStep() {
    int m = mode();
    if (m == StatsStore.RUNS || m == StatsStore.BLACK || m == StatsStore.HOLD || m == StatsStore.STAFF) return -1;
    if (StatsStore.forMode(history, m + 1).size() >= NEXT_STEP_QUIET) return -1;
    boolean ready = m == StatsStore.LETTERS ? Progress.readyForFinger(history)
        : m == StatsStore.FINGER ? Progress.readyForBoth(history) : Progress.readyForRuns(history);
    return ready ? m + 1 : -1;
  }

  /** After this many presses in the next mode the player has clearly found it, so the pointer stops. */
  private static final int NEXT_STEP_QUIET = 20;

  /** Shown when one hand is down and the other hasn't followed. */
  private final Runnable otherHandHint = () -> {
    if (practice.running && !practice.awaiting && practice.firstKey != PracticeRound.NO_KEY) {
      say(getString(R.string.hint_other_hand, practice.curNote), false);
    }
  };

  /** The line under the timer. Good news is tinted; everything else stays neutral, including slower presses. */
  private void say(String msg, boolean positive) {
    tvFeedback.setText(msg);
    tvFeedback.setTextColor(positive ? ContextCompat.getColor(this, R.color.tier_fast) : colorOnSurfaceVariant);
  }

  private void updateRoundHeader() {
    boolean running = practice.running;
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
    ui.removeCallbacks(otherHandHint);
    PracticeRound.PromptChosen chosen = practice.nextPrompt(practiceSettings(), history, SystemClock.elapsedRealtime());
    if (chosen.logLine != null) log(chosen.logLine);
    voice.prompted(practice.startMs);
    showCard();
    if (practice.running) {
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

  private void showCard() {
    boolean curRight = practice.curRight;
    String curNote = practice.curNote;
    int curFinger = practice.curFinger;
    int accent = curRight ? colorPrimary : colorTertiary;
    int onAccent = curRight ? colorOnPrimary : colorOnTertiary;
    boolean pairMode = staffNotes && staffPairs && practice.curPair != null;
    StaffPair pair = pairMode ? practice.curPair : null;
    badge.setLabel(StatsStore.noteDisplay(curNote));
    if (pair != null) badge.setStaffPair(pair.lowMidi, pair.highMidi);
    else badge.setStaff(staffNotes ? practice.curMidi : -1, practice.curBass);
    badge.setColors(accent, onAccent);
    String hand = getString(bothHands ? R.string.hand_both : curRight ? R.string.hand_right : R.string.hand_left);
    String spoken = StatsStore.noteSpoken(curNote);
    badge.setContentDescription(pair != null
        ? getString(R.string.prompt_description_staff_pairs, hand, pair.lowFinger, pair.highFinger)
        : staffNotes
        ? (noFinger() ? getString(practice.curBass ? R.string.prompt_description_staff_bass : R.string.prompt_description_staff, hand)
            : getString(practice.curBass ? R.string.prompt_description_staff_bass_finger : R.string.prompt_description_staff_finger, hand, curFinger))
        : noFinger()
        ? getString(R.string.prompt_description_letters, hand, spoken)
        : runs ? getString(curRight ? R.string.prompt_description_run_up : R.string.prompt_description_run_down, hand, spoken)
        : holdPlay ? getString(R.string.prompt_description_hold, hand, StatsStore.noteSpoken(practice.holdNote), practice.holdFinger, spoken, curFinger)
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
    if (holdPlay) {
      boolean engaged = practice.running && practice.holdDown;
      String anchorShown = StatsStore.noteDisplay(practice.holdNote);
      tvHoldCue.setVisibility(View.VISIBLE);
      tvHoldCue.setText(getString(engaged ? R.string.hold_cue_holding : R.string.hold_cue_press, anchorShown, practice.holdFinger));
      tvHoldCue.setTextColor(Ui.attr(this, engaged
          ? com.google.android.material.R.attr.colorOnPrimaryContainer
          : com.google.android.material.R.attr.colorOnSecondaryContainer));
      GradientDrawable holdPill = new GradientDrawable();
      holdPill.setCornerRadius(Ui.dp(this, 100));
      holdPill.setColor(Ui.attr(this, engaged
          ? com.google.android.material.R.attr.colorPrimaryContainer
          : com.google.android.material.R.attr.colorSecondaryContainer));
      tvHoldCue.setBackground(holdPill);
    } else {
      tvHoldCue.setVisibility(View.GONE);
    }
    String[] fingerNames = getResources().getStringArray(R.array.finger_names);
    if (pair != null) {
      tvFinNum.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 40f);
      tvFinNum.setText(getString(R.string.staff_pair_fingers_stack, pair.highFinger, pair.lowFinger));
      tvFinNum.setTextColor(accent);
      tvFinName.setText(getString(R.string.staff_pair_finger_names, fingerNames[pair.highFinger - 1], fingerNames[pair.lowFinger - 1]));
      handsView.setActive(true, false, pair.lowFinger, 0, pair.highFinger);
    } else {
      tvFinNum.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 72f);
      tvFinNum.setText(String.valueOf(curFinger));
      tvFinNum.setTextColor(accent);
      tvFinName.setText(fingerNames[curFinger - 1]);
      handsView.setActive(curRight, bothHands, curFinger, holdPlay ? practice.holdFinger : 0, 0);
    }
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

  private void onScreenWhiteKeyUp(int keyIndex, long at) {
    if (keyIndex < 0) return;
    if (rhythmScreenKey(keyIndex, false, at) || melodyScreenKey(keyIndex, false, at) || scaleScreenKey(keyIndex, false, at)) return;
    int semi = StatsStore.noteSemitone(WHITE[keyIndex % 7]);
    int pitch = 60 + semi + (keyIndex >= 7 ? 12 : 0);
    onMidiNoteOff(pitch, at);
  }

  private void onMidiNoteOff(int midiNote, long at) {
    PracticeRound.InputOutcome out = practice.onNoteOff(practiceSettings(), history, midiNote,
        at, SystemClock.elapsedRealtime(), System.currentTimeMillis());
    if (out == null) return;
    applyOutcome(out);
    if (studio != null) studio.updateCue();
  }

  private void onInput(String note, int keyIndex, boolean synth, int keyId, int midiNote, long at) {
    onInput(note, keyIndex, synth, keyId, midiNote, 0, at);
  }

  private void onInput(String note, int keyIndex, boolean synth, int keyId, int midiNote, int velocity, long at) {
    PracticeRound.InputOutcome out = practice.onInput(practiceSettings(), history, note, keyIndex, synth, keyId, midiNote, velocity,
        at, SystemClock.elapsedRealtime(), System.currentTimeMillis(),
        studio == null ? null : studio::guideRunNeedsRoom);
    applyOutcome(out);
    if (studio != null) studio.updateCue();
  }

  private void applyOutcome(PracticeRound.InputOutcome out) {
    if (out.cancelOtherHandHint) ui.removeCallbacks(otherHandHint);
    // Sound first: everything below (stats, saving, redrawing) would otherwise delay it.
    if (soundOn) {
      if (out.playMiss) audio.miss(48 + out.semi);
      else if (out.playNote) audio.note(out.pitch);
    }
    if (out.flash) flashKeys(out.note, out.keyIndex, out.keyId, out.midiNote, out.flashOk, out.flashStep, out.guideStrike, out.eventAt);
    if (out.answerGuide && studio != null) {
      studio.guideAnswered(out.answerOk, out.answerOk ? Ui.seconds(out.answerMs) : null, out.answerFast);
    }
    if (out.buzz) buzz(out.buzzOk);
    if (out.logLine != null) log(out.logLine);
    if (practice.lastOctaveMiss && !staffPairs) log("staff: " + Staff.name(out.pitch) + " played for " + Staff.name(practice.curMidi) + ", the right letter in the wrong octave");
    if (voiceOn && out.press != null && out.logLine != null) {
      // The key went down this long after the prompt's clock started: the same clock the voice is timed on.
      String heard = voice.pressed(practice.startMs + out.press.el, out.press.ok);
      if (heard != null) log(heard);
    }
    switch (out.kind) {
      case FREE_PLAY:
        if (!showingSummary) {
          say(getString(R.string.feedback_free_play, out.playedBlack ? StatsStore.blackPairDisplay(out.semi) : out.note), false);
        }
        break;
      case BOTH_FIRST_KEY:
        if (out.scheduleOtherHandHint) ui.postDelayed(otherHandHint, PracticeRound.OTHER_HAND_HINT_MS);
        break;
      case RUN_NO_ROOM_GUIDE:
      case RUN_NO_ROOM_SCREEN:
        say(getString(R.string.feedback_run_no_room, practice.curNote), false);
        break;
      case RUN_STEP:
        showRunProgress();
        break;
      case PAIR_STEP:
        break;
      case HOLD_ENGAGED:
        say(getString(R.string.feedback_hold_engaged, StatsStore.noteDisplay(practice.holdNote), practice.holdFinger,
            StatsStore.noteDisplay(practice.curNote), practice.curFinger), true);
        showCard();
        break;
      case HOLD_NEED_ANCHOR:
        say(getString(R.string.feedback_hold_need_anchor, StatsStore.noteDisplay(practice.holdNote), practice.holdFinger,
            StatsStore.noteDisplay(practice.curNote)), false);
        badgeShake.setStartValue(Ui.dp(this, 14)).start();
        showCard();
        break;
      case HOLD_LIFTED_BETWEEN:
        say(getString(R.string.feedback_hold_lifted, StatsStore.noteDisplay(practice.holdNote), practice.holdFinger), false);
        updateRoundHeader();
        if (studio != null) studio.guideCoach(round.momentum, Progress.MOMENTUM_MAX, null);
        showCard();
        break;
      case HELD:
        ui.removeCallbacks(heldTooLong);
        ui.postDelayed(heldTooLong, PracticeRound.HELD_MS);
        break;
      case SCORED:
        applyScored(out.scored, true);
        break;
      case IGNORED_AWAITING:
      case BRUSHED:
        break;
    }
  }

  /** No word came from the finger check about a right key that was waiting for it: the key is scored as it was played. */
  private final Runnable heldTooLong = () -> {
    if (!practice.hasHeld()) return;
    log("no word from the finger check about the last key, scored as it was played");
    PracticeRound.Scored scored = practice.onHoldTimedOut(practiceSettings(), history, SystemClock.elapsedRealtime(), System.currentTimeMillis());
    if (scored == null) return;
    applyScored(scored, true);
    if (studio != null) studio.updateCue();
  };

  /** Applies a scored press to storage, views, audio chimes, studio effects and the next-prompt timer. */
  private void applyScored(PracticeRound.Scored scored, boolean scheduleAdvance) {
    if (studio != null && scored.ok && scored.press.pairSecondMidi >= 0) {
      if (scored.heldConfirmedStrike) {
        studio.showGuideStrike(scored.press.targetMidi, Strike.RIGHT, -1);
        studio.showGuideStrike(scored.press.pairSecondMidi, Strike.RIGHT, -1);
      } else if (scored.press.midiNote >= 0) {
        int other = scored.press.midiNote == scored.press.targetMidi ? scored.press.pairSecondMidi : scored.press.targetMidi;
        if (other >= 0) studio.showGuideStrike(other, Strike.RIGHT, -1);
      }
    } else if (scored.heldConfirmedStrike && studio != null) {
      // The key was right and so were the hand and finger: now it is celebrated.
      studio.showGuideStrike(scored.strikeMidi, Strike.RIGHT, -1);
    }
    if (scored.recorded != null) persistRecorded(scored.recorded);

    String shownCur = StatsStore.noteDisplay(scored.askedNote);
    String shownNote = StatsStore.noteDisplay(scored.press.note);
    if (!scored.ok) {
      if (scored.fault != PracticeRound.AS_ASKED) buzz(false);
      say(feedbackMessage(scored, shownCur, shownNote, null), false);
      badgeShake.setStartValue(Ui.dp(this, 14)).start();
      updateRoundHeader();
      if (studio != null) {
        studio.guideCoach(round.momentum, Progress.MOMENTUM_MAX, null);
        if (scored.feedback == PracticeRound.FeedbackKind.STAFF_PAIR_ONE_KEY) {
          studio.guideCaution(getString(R.string.guide_card_pair_one_key));
        } else if (scored.feedback == PracticeRound.FeedbackKind.STAFF_PAIR_APART) {
          studio.guideCaution(getString(R.string.guide_card_pair_apart, scored.press.gap));
        }
      }
      if (scored.feedback == PracticeRound.FeedbackKind.HOLD_LIFTED) showCard();
      // Re-speak the active prompt after a wrong key so an eyes-on-keys player can recover if they misheard it.
      if (scored.fault == PracticeRound.AS_ASKED && voiceOn && practice.running && !practice.awaiting) speak();
      return;
    }

    int runMs = scored.press.runMs, el = scored.press.el;
    // After a run the clock shows how long the nine notes took; everywhere else, the reaction time.
    tvTimer.setText(Ui.seconds(runMs >= 0 ? runMs : el));
    tvTimer.setTextColor(runMs >= 0 ? Ui.attr(this, com.google.android.material.R.attr.colorOnSurface) : Ui.tierColor(this, Progress.paced(el, scored.mode)));

    String[] levels = getResources().getStringArray(R.array.level_names);
    say(feedbackMessage(scored, shownCur, shownNote, levels), scored.positive);
    if (scored.feedback == PracticeRound.FeedbackKind.LEVEL_UP) {
      round.levelUps.add(getString(R.string.summary_key_time, shownCur, levels[scored.newLevel]));
    }
    String cheer = cheerMessage(scored, shownCur, levels);
    String awardLog = scored.awardLogLine(soundOn);
    if (awardLog != null) {
      // Written down so what an award does to the answer after it can be measured against the practice file.
      log(awardLog);
    }
    if (studio != null) studio.guideCoach(round.momentum, Progress.MOMENTUM_MAX, cheer);
    pop(scored.celebrate ? 1.3f : 1.14f);
    if (scored.celebrate) celebrate();
    if (scored.award >= 0 && soundOn) {
      final int chimeKind = scored.award;
      afterAnswer(() -> studioMilestoneChime(chimeKind), 100L);
    }
    updateRoundHeader();
    if (studio != null && scored.celebrate && scored.strikeMidi >= 0) studio.showGuideStrike(scored.strikeMidi, Strike.MILESTONE);

    if (scheduleAdvance) {
      final boolean roundOver = scored.roundOver;
      afterAnswer(() -> {
        if (!practice.running) return;
        if (roundOver) stop(true, true); else nextCard();
      }, scored.nextDelayMs);
    }
  }

  private String feedbackMessage(PracticeRound.Scored s, String shownCur, String shownNote, String[] levels) {
    PracticeRound.Press p = s.press;
    if (staffNotes && staffPairs && !s.ok && practice.lastOctaveMiss) return getString(R.string.staff_pairs_octave_miss, practice.lastPairPlayed);
    if (staffNotes && !s.ok && practice.lastOctaveMiss) return getString(R.string.staff_octave_miss, shownNote);
    switch (s.feedback) {
      case AGAIN_HAND:
        return getString(R.string.feedback_again_hand, shownCur, getString(s.askedRight ? R.string.hand_right_word : R.string.hand_left_word));
      case AGAIN_FINGER:
        return getString(R.string.feedback_again_finger, shownCur, s.askedFinger);
      case STAFF_PAIR_ONE_KEY:
        return getString(R.string.staff_pairs_one_key, practice.lastPairPlayed);
      case STAFF_PAIR_APART:
        return getString(R.string.staff_pairs_apart, p.gap);
      case WRONG_LETTERS:
        // The answer is not given away: the note is still there to be read.
        if (staffNotes) return getString(staffPairs ? R.string.staff_pairs_wrong : R.string.staff_wrong, staffPairs ? practice.lastPairPlayed : shownNote);
        return getString(R.string.feedback_wrong_letters, shownNote, shownCur);
      case WRONG_BOTH:
        return getString(R.string.feedback_wrong_both, shownNote, shownCur, s.askedFinger);
      case WRONG_RUN:
        return getString(R.string.feedback_run_wrong, shownNote, p.runExpected, shownCur);
      case WRONG_FINGER:
        if (staffNotes) return getString(staffPairs ? R.string.staff_pairs_wrong : R.string.staff_wrong, staffPairs ? practice.lastPairPlayed : shownNote);
        return getString(R.string.feedback_wrong_finger, shownNote, shownCur, getString(s.askedRight ? R.string.hand_right_word : R.string.hand_left_word), s.askedFinger);
      case HOLD_LIFTED:
        return getString(R.string.feedback_hold_lifted, StatsStore.noteDisplay(practice.holdNote), practice.holdFinger);
      case GOAL:
        return getString(R.string.feedback_goal, dailyGoal);
      case LEVEL_UP:
        return getString(R.string.feedback_level_up, shownCur, levels[s.newLevel]);
      case FIRST_LEVEL:
        return getString(R.string.feedback_first_level, shownCur, levels[s.newLevel]);
      case BEST:
        return getString(R.string.feedback_best, shownCur);
      case RUN_EVEN:
        return getString(R.string.feedback_run_even, p.even);
      case RUN_UNEVEN:
        // Uneven: point at the place the hand hesitated.
        return getString(R.string.feedback_run_uneven, p.even, PracticeRound.RUN_FINGER[p.slowGap], PracticeRound.RUN_FINGER[p.slowGap + 1]);
      case HANDS_APART:
        // The hands were measurably apart: say which one to wait for.
        return getString(p.leftLed ? R.string.feedback_left_led : R.string.feedback_right_led, p.gap);
      case TOGETHER:
        return getString(R.string.feedback_together);
      case TOGETHER_DELTA:
        return getString(s.baselineDeltaMs > 0 ? R.string.feedback_together_faster : R.string.feedback_together_slower, Ui.seconds(Math.abs(s.baselineDeltaMs)));
      case TOGETHER_FIRST:
        return getString(R.string.feedback_together_first, Ui.seconds(p.el));
      case CORRECT_FIRST:
        return getString(R.string.feedback_correct, getString(Ui.tierLabel(Progress.paced(p.el, s.mode))), Ui.seconds(p.el));
      case FASTER:
        return getString(R.string.feedback_faster, Ui.seconds(s.baselineDeltaMs), shownCur);
      case SLOWER:
        return getString(R.string.feedback_slower, Ui.seconds(-s.baselineDeltaMs), shownCur);
      default:
        return getString(R.string.feedback_usual, shownCur);
    }
  }

  /** Short cheer for the card at the keys, where the line above the prompt is out of sight. */
  private String cheerMessage(PracticeRound.Scored s, String shownCur, String[] levels) {
    switch (s.award) {
      case PracticeRound.AWARD_DAILY_GOAL: return getString(R.string.card_goal);
      case PracticeRound.AWARD_LEVEL_UP: return getString(R.string.card_level, shownCur, levels[s.newLevel]);
      case PracticeRound.AWARD_PERSONAL_BEST: return getString(R.string.card_best, shownCur);
      case PracticeRound.AWARD_MOMENTUM: return getString(R.string.card_momentum);
      default: return null;
    }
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
    String key = LAST_ROUND[activeHistoryMode()];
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
    if (pathDone != null) summaryRow(rows, 99, R.string.path_title, pathDone);
    summaryRow(rows, 90, R.string.summary_accuracy, getString(R.string.percent, round.accuracy()));
    // Whether they stood as right or were asked for again, they were the right key played not as asked.
    int otherHand = round.wrongHand + round.againHand, otherFinger = round.wrongFinger + round.againFinger;
    if (otherHand > 0) {
      summaryRow(rows, 85, R.string.summary_wrong_hand, getResources().getQuantityString(R.plurals.summary_wrong_hand_value, otherHand, otherHand));
    }
    if (otherFinger > 0) {
      summaryRow(rows, 84, R.string.summary_wrong_finger, getResources().getQuantityString(R.plurals.summary_wrong_finger_value, otherFinger, otherFinger));
    }
    if (holdPlay) {
      summaryRow(rows, 75, R.string.summary_hold_drops, practice.holdDrops == 0
          ? getString(R.string.summary_hold_drops_none)
          : getResources().getQuantityString(R.plurals.summary_hold_drops_value, practice.holdDrops, practice.holdDrops));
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
    boolean curRight = practice.curRight;
    int dir = curRight ? 1 : -1, start = PracticeRound.idxOf(practice.curNote);
    android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
    for (int i = 0; i < PracticeRound.RUN_OFFSET.length; i++) {
      if (i > 0) sb.append("  ");
      int from = sb.length();
      sb.append(WHITE[((start + dir * PracticeRound.RUN_OFFSET[i]) % 7 + 7) % 7]);
      if (i < practice.runStep) {
        sb.setSpan(new android.text.style.ForegroundColorSpan(curRight ? colorPrimary : colorTertiary), from, sb.length(), 0);
        sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), from, sb.length(), 0);
      }
    }
    tvFeedback.setTextColor(Ui.withAlpha(colorOnSurfaceVariant, 0x99));
    tvFeedback.setText(sb);
  }

  private void persistRecorded(Rep r) {
    // Saved off the main thread: a slow moment on the storage must not hold up the next note or the next frame.
    final File file = historyFile;
    statsWriter.execute(() -> {
      if (!StatsStore.append(file, r)) ui.post(this::saveAllStats);
    });
    if (roundLength == 0 && ++endlessUnsynced >= ENDLESS_SYNC_EVERY) {
      endlessUnsynced = 0;
      statsBackup.update(false, StatsBackup.REPORT_NONE);
    }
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
    statsBackup.bind(btnStatsSync, btnStatsSyncNow, tvStatsSync);
    btnStatsSync.setOnClickListener(v -> statsBackup.toggle(statsSyncLauncher));
    btnStatsSyncNow.setOnClickListener(v -> statsBackup.update(true, StatsBackup.REPORT_SYNCED));
    statsBackup.show();
    findViewById(R.id.btnSave).setOnClickListener(v -> statsBackup.saveCopy(saveLauncher));
    findViewById(R.id.btnShare).setOnClickListener(v -> statsBackup.shareFile());
    findViewById(R.id.btnImport).setOnClickListener(v -> {
      try { importLauncher.launch(new String[]{"*/*"}); } catch (ActivityNotFoundException e) { snack(getString(R.string.data_no_app)); }
    });
    findViewById(R.id.btnCopy).setOnClickListener(v -> statsBackup.copySummary());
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
    renderPath();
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
    boolean statsNoFinger = statsMode == StatsStore.LETTERS || statsMode == StatsStore.RUNS || statsMode == StatsStore.BLACK
        || (statsMode == StatsStore.STAFF && !staffFingers);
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
    if (mode == StatsStore.HOLD) return getString(R.string.mode_hold);
    if (mode == StatsStore.STAFF) return getString(R.string.mode_staff);
    if (mode == StatsStore.STAFF_PAIR) return getString(R.string.mode_staff_pairs);
    if (mode == StatsStore.STAFF_BASS) return getString(R.string.mode_staff_bass);
    if (mode == StatsStore.RHYTHM) return getString(R.string.rhythm_open);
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
        if (a.mode == StatsStore.FINGER || a.mode == StatsStore.HOLD) {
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

  /** Brings the saved copy of the diagnostic record up to date, if the player asked for one. */
  void updateLogCopy() { logBackup.update(); }

  /** Brings the live copy of the practice history up to date if anything changed or a previous sync failed. */
  void syncStatsCopy() { statsBackup.update(false, StatsBackup.REPORT_NONE); }

  @Override public List<Rep> history() { return history; }

  /** Presses read from a file are in the history now. */
  @Override public void imported(int added) {
    practice.invalidatePicker();
    if (added > 0) {
      saveAllStats();
      statsBackup.update(true, StatsBackup.REPORT_NONE);
    }
    refreshPath(false);
    updateStats();
  }

  @Override public void snack(String msg) {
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
  @Override public String diagnosticHeader() {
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
        .append(practice.running ? "running" : "not running").append(", finger recorder ").append(hands.getRunning() ? "on" : "off");
    File recording = hands.recording();
    if (recording != null) sb.append(", recording at checkpoint ").append(recording.length() / 1024).append(" KB");
    if (studio != null) sb.append("\nSpatial studio: ").append(studio.summary());
    // Found once as the studio opened: said here so that a long session's log still has them.
    if (studio != null) for (String fact : studio.standingFacts()) sb.append('\n').append(fact);
    sb.append("\n---- oldest first, newest last ----\n");
    return sb.toString();
  }

  @Override public DiagnosticReport diagnosticReport() {
    return new DiagnosticReport(diagnosticHeader(), DiagLog.shared(), new ArrayList<>(history), hands.recordingForExport());
  }

  private static String yes(boolean b) { return b ? "yes" : "no"; }

  private void showHandsButton() {
    if (btnHands != null) btnHands.setText(hands.getRunning() ? R.string.hands_stop : R.string.hands_start);
    // A wrong hand is said aloud when key sounds or spoken prompts are on.
    if (hands.getRunning() && (soundOn || voiceOn)) ensureTts();
    if (tvFingerCheck == null) return;
    boolean on = hands.getRunning();
    if (on && tvFingerCheck.getVisibility() != View.VISIBLE) {
      tvFingerCheck.setText(R.string.finger_check_ready);
      tvFingerCheck.setTextColor(colorOnSurfaceVariant);
    }
    tvFingerCheck.setVisibility(on ? View.VISIBLE : View.GONE);
  }

  /**
   * The glasses have had their look at the hand that played a right key. A key that was waiting for
   * that is scored now: wrong, and asked for again, if the hand or plainly the finger was not the one
   * asked for; right otherwise, which includes every time the glasses could not tell.
   */
  private void fingerChecked(FingerJudge.Verdict v, boolean checkHand, boolean askedRight, int askedFinger, int note, int number) {
    PracticeRound.FingerResult result = practice.onFingerVerdict(practiceSettings(), history, v, checkHand, askedRight,
        askedFinger, number, SystemClock.elapsedRealtime(), System.currentTimeMillis());
    if (result.scored != null) {
      ui.removeCallbacks(heldTooLong);
      applyScored(result.scored, true);
      if (studio != null) studio.updateCue();
    }
    showFingerCheck(v, checkHand, askedRight, askedFinger, note, result.again);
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
      if (practice.running && !again) round.wrongHand++;
      if (studio != null) studio.guideWrongHand(note, askedRight, again);
      notAsAsked(again ? "wrong hand, asked for again" : "wrong hand", R.string.voice_wrong_hand, note);
    } else if (wrongFinger) {
      if (practice.running && !again) round.wrongFinger++;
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
    if (!soundOn && !voiceOn) {
      log(what + " on note " + note + ", not sounded, key sounds and spoken prompts are off");
      return;
    }
    if (ttsOk && tts != null) {
      if (soundOn) audio.handNudge(60);
      tts.speak(getString(words), TextToSpeech.QUEUE_FLUSH, null, "hand");
      saidAt = SystemClock.uptimeMillis();
      // That cut off the next prompt if it was being read out; it follows on.
      if (voiceOn && practice.running && !practice.awaiting) speak(TextToSpeech.QUEUE_ADD);
      log(what + " on note " + note + ", said aloud");
    } else if (soundOn) {
      // No voice on this device: two falling muted wood knocks instead, distinct from both piano notes and wrong-key thuds.
      audio.handNudge(62);
      ui.postDelayed(() -> { if (soundOn) audio.handNudge(57); }, 115L);
      log(what + " on note " + note + ", sounded as two falling notes, there is no voice to say it" + (ttsStatus == null ? " yet" : " (" + ttsStatus + ")"));
    } else {
      ensureTts();
      log(what + " on note " + note + ", not said aloud, there is no voice" + (ttsStatus == null ? " yet" : " (" + ttsStatus + ")"));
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

  private void confirmDelete() {
    if (history.isEmpty()) { snack(getString(R.string.data_nothing)); return; }
    studioPanelNeeded("to confirm deleting the history");
    new MaterialAlertDialogBuilder(this)
        .setTitle(R.string.delete_title)
        .setMessage(getResources().getQuantityString(R.plurals.delete_body, history.size(), history.size()))
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.delete_confirm, (d, w) -> {
          history.clear();
          practice.invalidatePicker();
          hands.clear();
          prefs.edit().remove("pathReached").apply();
          refreshPath(false);
          saveAllStats();
          updateLogCopy();
          statsBackup.update(true, StatsBackup.REPORT_NONE);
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
          if (!MainActivity.this.practice.running && holdPlay) {
            MainActivity.this.practice.initForMode(StatsStore.HOLD, handFilter);
            showCard();
          }
        });
    addSwitch(inf, practice, R.string.pref_weak, R.string.pref_weak_summary, weakSpots, on -> { weakSpots = on; save("weakSpots", on); });
    addSwitch(inf, practice, R.string.pref_staff_low, R.string.pref_staff_low_summary, staffLow, on -> {
      if (MainActivity.this.practice.running && staffNotes && staffBass) stop();
      staffLow = on; save("staffLow", on);
    });
    addSwitch(inf, practice, R.string.pref_staff_fingers, R.string.pref_staff_fingers_summary, staffFingers, on -> {
      if (MainActivity.this.practice.running && staffNotes) stop();
      staffFingers = on; save("staffFingers", on);
      log("finger numbers on staff notes switched " + (on ? "on" : "off"));
      if (staffNotes) { applyMode(); showCard(); }
    });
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

    LinearLayout songsGroup = findViewById(R.id.groupSongs);
    userSongsUi = new UserSongsUi(this, io, ui);
    userSongsUi.bind(songsGroup, midiImportLauncher);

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
    logBackup.bind(btnDiagSave, tvDiag);
    btnDiagSave.setOnClickListener(v -> logBackup.toggle(logLauncher));
    diagRow.findViewById(R.id.btnDiagCopy).setOnClickListener(v -> logBackup.copy());
    diagRow.findViewById(R.id.btnDiagShare).setOnClickListener(v -> logBackup.share());
    logBackup.show();
    if (studio != null) {
      addSwitch(inf, diagGroup, R.string.pref_device_questions, R.string.pref_device_questions_summary, studioDeviceQuestions(), on -> {
        save(DeviceQuestions.PREF_ENABLED, on);
        studio.deviceQuestionsChanged(on);
      });
    }
    shapeGroup(diagGroup);

    String version = "";
    try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) {}
    ((TextView) findViewById(R.id.tvVersion)).setText(getString(R.string.version_line, version));
  }

  private static int indexOf(int[] values, int value, int fallback) {
    for (int i = 0; i < values.length; i++) if (values[i] == value) return i;
    return fallback;
  }

  private void save(String key, boolean value) { prefs.edit().putBoolean(key, value).apply(); }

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
    if (!voiceOn) return;
    if (!ttsOk || tts == null) {
      pendingSpeak = true;
      ensureTts();
      return;
    }
    pendingSpeak = false;
    String spoken = StatsStore.noteSpoken(practice.curNote);
    // The voice names the hand, and the finger(s) where printed, but never the note: that is what is being read.
    String text = staffNotes && staffPairs && practice.curPair != null
        ? getString(R.string.voice_staff_pairs, getString(R.string.hand_right_title), practice.curPair.lowFinger, practice.curPair.highFinger)
        : staffNotes ? getString(R.string.hand_right_title) + (noFinger() ? "" : " " + practice.curFinger)
        : runs ? badge.getContentDescription().toString()
        : holdPlay ? getString(practice.curRight ? R.string.hand_right_title : R.string.hand_left_title) + ", " + getString(R.string.hold_cue_press, StatsStore.noteSpoken(practice.holdNote), practice.holdFinger) + ", " + practice.curFinger + ", " + spoken
        : noFinger() ? getString(practice.curRight ? R.string.hand_right_title : R.string.hand_left_title) + ", " + spoken
        : getString(bothHands ? R.string.hand_both : practice.curRight ? R.string.hand_right_title : R.string.hand_left_title) + " " + practice.curFinger + ", " + spoken;
    tts.speak(text, queue, null, "prompt");
  }

  @Override public void onInit(int status) {
    Runnable finish = () -> {
      if (isDestroyed()) return;
      if (status == TextToSpeech.SUCCESS && tts != null) {
        tts.setLanguage(Locale.US);
        tts.setSpeechRate(1.1f);
        // When each prompt begins and finishes being read out, on the clock the round is timed by.
        tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
          @Override public void onStart(String id) { if ("prompt".equals(id)) voice.began(SystemClock.elapsedRealtime()); }
          @Override public void onDone(String id) { if ("prompt".equals(id)) voice.finished(SystemClock.elapsedRealtime()); }
          @Override public void onError(String id) { if ("prompt".equals(id)) voice.lost(); }
          @Override public void onStop(String id, boolean interrupted) { if ("prompt".equals(id)) voice.lost(); }
        });
        ttsOk = true;
      }
      ttsStatus = status == TextToSpeech.SUCCESS ? "ready" : "the device has no voice to offer, code " + status;
      log("voice: " + ttsStatus);
      if (ttsOk && pendingSpeak && voiceOn && !practice.awaiting) {
        pendingSpeak = false;
        speak(TextToSpeech.QUEUE_FLUSH);
      }
    };
    if (Looper.myLooper() == Looper.getMainLooper()) finish.run(); else ui.post(finish);
  }

  @Override protected void onStart() {
    super.onStart();
    log("app in view");
    // Catch up any unsynced presses or a prior offline failure without waiting for the player to tap Sync now.
    statsBackup.update(false, StatsBackup.REPORT_NONE);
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
    if (practice.running) stop(false);
    flushStats();
    log("app out of view");
    updateLogCopy();
    statsBackup.onStop();
    if (userSongsUi != null) userSongsUi.stopPreview();
    pendingSpeak = false;
    if (tts != null) tts.stop();
    if (rhythm != null && rhythm.getRunning()) stopRhythm();
    if (melody != null && melody.getRunning()) stopMelody();
    if (scale != null && scale.getRunning()) stopScale();
    audio.stop();
    if (windowInfo != null) windowInfo.removeWindowLayoutInfoListener(onWindowLayout);
    android.hardware.SensorManager sensors = getSystemService(android.hardware.SensorManager.class);
    if (sensors != null) sensors.unregisterListener(hingeListener);
    // The angle isn't reported again until it changes, so don't carry an old reading into the next start.
    hingeBent = false;
    super.onStop();
  }

  @Override protected void onDestroy() {
    if (userSongsUi != null) userSongsUi.dispose();
    ui.removeCallbacksAndMessages(null);
    if (midi != null) midi.close();
    if (tts != null) { tts.stop(); tts.shutdown(); }
    io.shutdown();
    statsWriter.shutdown();
    super.onDestroy();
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
