package com.pianoreflex.trainer;

import android.animation.ObjectAnimator;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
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
import androidx.lifecycle.Lifecycle;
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
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class MainActivity extends AppCompatActivity implements BackupHost {
  private static final String[] WHITE = PracticeRound.WHITE;
  private static final String[] SEMI_NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
  /** How many of the latest presses feed the "current form" figures, so old slow presses stop dragging them down. */
  private static final int RECENT = 150;
  private static final String STATE_PAGE = "page";

  // Settings (persisted)
  int metronome;
  int timingOffsetMs;
  boolean lettersOnly, bothHands, runs, blackKeys, holdPlay, staffNotes, mixedReview, staffFingers, staffPairs, staffBass, staffLow, staffLandmarks, staffAllNotes, soundOn, midiSoundOn, voiceOn, weakSpots, showLabels, hapticsOn;
  /** Bitmask of 1-based lesson steps (bit i = step i+1) whose interactive guide has been viewed. */
  private int guideSeenMask;
  /** Active progressive Staff stages captured at round start so mid-round unlocks fire a celebration once. */
  private int roundStaffStageTreble = StaffCoach.STAGE_ANCHOR, roundStaffStageBass = StaffCoach.STAGE_ANCHOR, roundStaffStagePairs = StaffCoach.STAGE_ANCHOR;
  private View staffToolsRow;
  private MaterialButton btnStaffGuide, btnStaffHint;
  /** With the voice on: whether it waits, to see if the player needs it, or reads each prompt out at once. */
  boolean voiceLate;
  private boolean midiSustainDown;
  private MaterialButton modeMixed;
  final SynthEngine audio = new SynthEngine();
  int handFilter;
  /** Keys per round; 0 means practise until Stop, negative means a timed sprint of -roundLength seconds. */
  static final int SPRINT_60 = -60;
  int roundLength;
  int dailyGoal;

  // Practice state
  /** The figures of the round being played. */
  final RoundTally round = new RoundTally();
  /** How much of each reaction time was the prompt being read out: for the log only, and only with the voice on. */
  private final VoiceTiming voiceClock = new VoiceTiming();
  /** Says the prompts, and whatever else there is to hear. */
  final PromptVoice voice = new PromptVoice(this, audio, voiceClock);
  /** How long after the voice the last right key came, for the row it is saved as; -1 where that was not measured. */
  private int afterVoice = -1;
  /** Where in the history the round being played began, for the staff drill's line in the log. */
  private int staffFrom;
  private TextView tvPath;
  private MaterialButton btnPath;
  private LessonPath.Standing[] pathStanding;
  /** What to tell the player when the round that just ended finished the step they were on; else null. */
  private String pathDone;
  /** The same step, counted from 1, or 0. */
  private int pathReachedNow;
  /** Prompt choice, input rules and scoring for the drill being played. */
  final PracticeRound practice = new PracticeRound(round, new Random());
  long sprintEndMs = 0L;
  private int sprintShownSec = 0;
  private boolean sprintNewBest = false;
  /** Whether the right key played with the hand or finger that was not asked for has to be played again. Settings. */
  private boolean repeatAsAsked = true;
  /** After this many right keys turned down on one prompt, the next is taken as played: by then it may be the glasses. */
  static final int TURN_DOWN_MAX = PracticeRound.TURN_DOWN_MAX;
  /** The last finished round as a headline and a line beneath, for the card above a real piano's keys. */
  String[] roundLine;
  /** What the last round was of, by name. */
  String roundDrill;
  /** The same round in figures, for the console at the piano. */
  RoundResult roundResult;
  boolean showingSummary = false;
  /** Where the average of the last round is kept, for each way of practising. */
  private static final String[] LAST_ROUND = {"lastRoundLetters", "lastRoundFinger", "lastRoundBoth", "lastRoundRuns", "lastRoundBlack", "lastRoundHold", "lastRoundStaff", "lastRoundStaffPairs"};
  /** Display names for the twelve semitones used when summarising a Mixed review round. */
  private static final String[] MIXED_KEY_DISPLAY = {"C", "C\u266F", "D", "E\u266D", "E", "F", "F\u266F", "G", "A\u266D", "A", "B\u266D", "B"};

  List<Rep> history = new ArrayList<>();
  private ProgressPage progressPage;
  private final StudioBridge studioHost = new StudioBridge(this);
  private File historyFile;
  SharedPreferences prefs;
  private LogBackup logBackup;
  private StatsBackup statsBackup;
  private UserSongsUi userSongsUi;
  KeyboardRangeUi keyboardRange;

  void songKeyboardChanged() {
    if (studio != null) studio.songKeyboardChanged();
  }
  // Keep provider writes ordered across activity recreation, away from the executor that saves practice history.
  private static final ExecutorService logCopies = Executors.newSingleThreadExecutor();
  private static final ExecutorService statsCopies = Executors.newSingleThreadExecutor();
  static final int ENDLESS_SYNC_EVERY = 20;
  static final int COPY_FLAGS = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
  private int endlessUnsynced = 0;
  private TextView tvDiag, tvFingerCheck;
  private boolean handsResumed;
  private MaterialButton btnDiagSave;
  private String keyboardsLogged;

  final Handler ui = new Handler(Looper.getMainLooper());
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  /** Practice results are written to their file here, one after another in the order they happened. */
  private final ExecutorService statsWriter = Executors.newSingleThreadExecutor();
  private NativeMidiController midi;
  /** Experimental finger recorder for XR glasses; does nothing until it is started from Settings. */
  HandTracker hands;
  SpatialStudio studio;
  /** The Settings switch for remembering the keyboard, which the studio switches off itself where the device will not have it. */
  MaterialSwitch rememberKeysSwitch;
  MaterialSwitch headLeanSwitch;
  MaterialSwitch humPitchSwitch;
  HumPitchMonitor humPitch;
  private FloatingPitchOverlay pitchOverlay;
  boolean studioActive, studioMidiConnected;
  private TextView tvHands;
  private com.google.android.material.button.MaterialButton btnHands;

  View root, pages;
  private View pagePractice, pageProgress, pageSettings;
  BottomNavigationView nav;
  private NavigationRailView rail;
  int currentPage;
  private boolean navSyncing;

  // Adaptive layout: which arrangement the Practice screen is in right now (see adapt()).
  private LinearLayout practiceContent, tileStrip, buttonRow, wideTop, wideSide;
  View heroCard, pianoCard;
  private final java.util.Map<View, ViewGroup.LayoutParams> compactParams = new java.util.HashMap<>();
  boolean wideNav, twoPane, tabletop, arranged;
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
  MaterialButtonToggleGroup modeGroup, staffRoundGroup, roundChoices, handsChoices, voiceChoices;
  TextView tvHand, tvHoldCue, tvTimer, tvFinNum, tvFinName, tvFeedback, tvKeyboard, tvMidi, tvMidiLog, tvTimingSummary, tvAudioRouteWarn;
  private View btnTimingReset;
  private String audioRouteLogged = "";
  private TimingCalibration.Session calibSession;
  private TextView tvCalibStatus;
  private MaterialButton btnCalibTap;
  private android.widget.Button btnCalibApply;
  private androidx.appcompat.app.AlertDialog calibDialog;
  private TimingCalibration.Result calibResult;
  private final Object calibToken = new Object();
  private View fingerCol, promptArrow;
  private PromptBadgeView badge;
  private HandsView handsView;
  private PianoView piano;
  MaterialButton btnStart, btnPlayed, btnSkip;
  private TextView tvRound, todayValue, streakValue;
  private View promptContent, summaryContent;
  private LinearProgressIndicator roundBar;
  private MomentumView momentumView;
  private BurstView burst;
  private TextView kpiStreak, kpiStreakNote, kpiToday, kpiTodayNote;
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
        int left = studioHost.sprintLeftSeconds();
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
        tvTimer.setTextColor(Ui.tierColor(MainActivity.this, Progress.paced(el, activePromptMode())));
      }
      ui.postDelayed(this, 40L);
    }
  };

  @Override protected void onCreate(Bundle state) {
    EdgeToEdge.enable(this);
    super.onCreate(state);
    prefs = getSharedPreferences("piano_reflex_prefs", MODE_PRIVATE);
    if (DiagLog.shared() == null) {
      // One record for the whole app, begun before anything that might be worth reading about later.
      DiagLog.use(new DiagLog(new File(getFilesDir(), "diagnostics.txt"), DiagLog.MAX_LINES, DiagLog.MAX_KEY_LINES));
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

    logBackup = new LogBackup(this, this, prefs, io, logCopies, ui);
    statsBackup = new StatsBackup(this, this, prefs, io, statsCopies, ui);
    // Versions before 2.3 only stored whether Letters only was on.
    int savedMode = prefs.getInt("mode", prefs.getBoolean("lettersOnly", true) ? StatsStore.LETTERS : StatsStore.FINGER);
    if (savedMode < 0 || savedMode >= StatsStore.MODES) savedMode = StatsStore.LETTERS;
    setModeFlags(savedMode);
    soundOn = prefs.getBoolean("soundOn", true);
    midiSoundOn = prefs.getBoolean("midiSoundOn", false);
    metronome = prefs.getInt("songMetronome", 1);
    if (metronome < 0 || metronome > 2) metronome = 1;
    timingOffsetMs = TimingCalibration.clamp(prefs.getInt(TimingCalibration.PREF_KEY, 0));
    voiceOn = prefs.getBoolean("voiceOn", false);
    voiceLate = prefs.getBoolean("voiceLate", false);
    voice.setSpeaker(prefs.getBoolean("voiceMale", false) ? RecordedWords.MALE : RecordedWords.FEMALE);
    weakSpots = prefs.getBoolean("weakSpots", true);
    showLabels = prefs.getBoolean("showLabels", false);
    hapticsOn = prefs.getBoolean("hapticsOn", true);
    hands.setLearning(prefs.getBoolean("learnKeys", true));
    repeatAsAsked = prefs.getBoolean("repeatAsAsked", true);
    staffFingers = prefs.getBoolean("staffFingers", false);
    staffPairs = prefs.getBoolean("staffPairs", false);
    staffBass = prefs.getBoolean("staffBass", false) && !staffPairs;
    staffLow = prefs.getBoolean("staffLow", false);
    staffLandmarks = prefs.getBoolean("staffLandmarks", true);
    staffAllNotes = prefs.getBoolean("staffAllNotes", false);
    guideSeenMask = prefs.getInt("guideSeen", 0);
    handFilter = prefs.getInt("handFilter", 0);
    roundLength = prefs.getInt("roundLength", 20);
    dailyGoal = prefs.getInt("dailyGoal", 50);
    practice.initForMode(mode(), handFilter);

    historyFile = new File(getFilesDir(), "history.csv");
    history = StatsStore.load(historyFile);
    // Hands together added a column; bring an older file up to date before new rows are appended to it.
    if (StatsStore.needsUpgrade(historyFile)) StatsStore.saveAll(historyFile, history);
    if (prefs.contains("reps")) {
      StatsStore.merge(history, TrainerAudioStore.loadLegacy(prefs));
      if (StatsStore.saveAll(historyFile, history)) prefs.edit().remove("reps").apply();
    }
    mixedReview = prefs.getBoolean("mixedReview", false) && MixedReview.available(history);
    if (mixedReview) practice.prepareMixedPreview(practiceSettings(), history, System.currentTimeMillis());

    colorPrimary = Ui.attr(this, androidx.appcompat.R.attr.colorPrimary);
    colorOnPrimary = Ui.attr(this, com.google.android.material.R.attr.colorOnPrimary);
    colorTertiary = Ui.attr(this, com.google.android.material.R.attr.colorTertiary);
    colorOnTertiary = Ui.attr(this, com.google.android.material.R.attr.colorOnTertiary);
    colorOnSurfaceVariant = Ui.attr(this, com.google.android.material.R.attr.colorOnSurfaceVariant);

    bindViews();
    humPitch = new HumPitchMonitor(this, on -> {
      if (humPitchSwitch != null && humPitchSwitch.isChecked() != on) humPitchSwitch.setChecked(on);
      updateFloatingPitchOverlay();
      if (studio != null) studio.humPitchChanged();
      return kotlin.Unit.INSTANCE;
    }, () -> {
      if (studio != null) studio.humPitchPermissionChanged();
      return kotlin.Unit.INSTANCE;
    });
    pitchOverlay = new FloatingPitchOverlay(this, (FrameLayout) pages, humPitch, () -> {
      humPitch.setEnabled(false);
      return kotlin.Unit.INSTANCE;
    });
    setUpInsets();
    setUpPractice();
    if (getPackageManager().hasSystemFeature("android.software.xr.api.spatial")) {
      studio = new SpatialStudio(this);
      studio.setLabelsVisible(showLabels);
      studio.connect();
      hands.setHandListener(studio::onHand);
      hands.setOnKeysChanged(() -> { if (studio != null) studio.onKeysChanged(); });
    }
    progressPage = new ProgressPage(this, new ProgressPage.Host() {
      @Override public List<Rep> history() { return history; }
      @Override public boolean staffFingers() { return staffFingers; }
      @Override public int pathReached() { return prefs.getInt("pathReached", 0); }
      @Override public LessonPath.Standing[] pathStanding() { return pathStanding; }
      @Override public void renderPath() { MainActivity.this.renderPath(); }
      @Override public void styleModeButtons(MaterialButtonToggleGroup group, int[] ids) {
        MainActivity.this.styleModeButtons(group, ids);
      }
      @Override public void onImportRequested() {
        try { importLauncher.launch(new String[]{"*/*"}); } catch (ActivityNotFoundException e) { snack(getString(R.string.data_no_app)); }
      }
      @Override public void onDeleteRequested() { confirmDelete(); }
    }, statsBackup, statsSyncLauncher, saveLauncher, colorOnSurfaceVariant, mode());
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
        kotlin.ranges.IntRange before = keyboardRange.getKeys();
        keyboardRange.connected(names);
        if (!java.util.Objects.equals(before, keyboardRange.getKeys())) songKeyboardChanged();
        if (none) {
          midiSustainDown = false;
          if (midiSoundOn) audio.sustain(false);
          if (hadKeyboard && humPitch != null) humPitch.clearNotes();
        }
        if (none && practice.holdingMidiAnchor()) {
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
      @Override public void onSustain(boolean down, String dev, long at) {
        midiSustainDown = down;
        if (midiSoundOn) audio.sustain(down);
      }
      @Override public void onNoteOff(int note, String dev, long at) {
        if (keyboardRange.noteOff(dev, note)) return;
        if (humPitch != null) humPitch.noteOff(note, at);
        if (midiSoundOn) audio.noteOff(note);
        if (studio != null) studio.songRelease(note);
        if (rhythm != null && rhythm.noteOff(note, at)) return;
        if (melody != null && melody.noteOff(note, at)) return;
        if (scale != null && scale.noteOff(note, at)) return;
        if (studio != null) studio.triadKey(note, false, at);
        onMidiNoteOff(note, at);
      }
      @Override public void onNoteOn(int note, int vel, String dev, long at) {
        if (keyboardRange.noteOn(dev, note)) return;
        if (calibSession != null) {
          onCalibrationTap(at);
          return;
        }
        if (humPitch != null) humPitch.noteOn(note, at);
        if (midiSoundOn) audio.noteOn(note, vel);
        if (studio != null) studio.played(note, vel);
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
            speakBackToFirst();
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
          hands.press(StatsStore.modeWord(activePromptMode()), plan.handCode, plan.recordedFinger, plan.askedNote, note, plan.rightKey,
              !plan.checked ? null : verdict -> fingerChecked(verdict, plan.checkHand, plan.askedRight, plan.askedFinger, note, plan.number));
        }
        if (name.contains("#") && !promptBlackKeys()) {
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
    if (voiceOn) voice.prepare();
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
  void adapt(int windowWidth, int pageHeight) {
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
      refreshAudioRoute();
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
    modeMixed = findViewById(R.id.modeMixed);
    refreshMixedAvailability();
    modeGroup.check(mixedReview ? R.id.modeMixed : MODE_BUTTON[mode()]);
    modeGroup.addOnButtonCheckedListener((g, id, checked) -> {
      if (!checked) return;
      if (id == R.id.modeMixed) {
        if (!mixedReview) setMixedReview();
      } else {
        int m = indexOf(MODE_BUTTON, id);
        if (mixedReview || m != mode()) setMode(m);
      }
    });
    staffRoundGroup.check(staffRoundButton());
    staffRoundGroup.addOnButtonCheckedListener((g, id, checked) -> {
      if (checked) setStaffRound(id == R.id.staffPairs, id == R.id.staffBass);
    });
    staffToolsRow = findViewById(R.id.staffToolsRow);
    btnStaffGuide = findViewById(R.id.btnStaffGuide);
    btnStaffHint = findViewById(R.id.btnStaffHint);
    if (btnStaffGuide != null) btnStaffGuide.setOnClickListener(v -> showPhoneStaffGuide());
    if (btnStaffHint != null) btnStaffHint.setOnClickListener(v -> onStaffHintShown());
    modeGroup.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol) styleModeButtons(modeGroup, MODE_BUTTON); });
    btnStart.setOnClickListener(v -> { if (practice.running) stop(); else start(); });
    tvPath = findViewById(R.id.tvPath);
    btnPath = findViewById(R.id.btnPath);
    btnPath.setOnClickListener(v -> goToStep(pathStep()));
    setUpRhythm();
    setUpMelody();
    setUpScale();
    refreshPath(false);
    btnPlayed.setOnClickListener(v -> onInput(practice.curNote, -1, false, -1));
    btnSkip.setOnClickListener(v -> nextCard());
    badge.setStaffLandmarks(staffLandmarks);
    piano.setShowLabels(showLabels);
    piano.setShowBlackLabels(promptBlackKeys());
    piano.setListener(new PianoView.Listener() {
      @Override public void onWhiteKey(String note) {
        int key = piano.consumeLastTouched();
        if (humPitch != null && key >= 0) {
          int pitch = 60 + StatsStore.noteSemitone(WHITE[key % 7]) + (key >= 7 ? 12 : 0);
          humPitch.noteOn(pitch, piano.touchedAt());
        }
        if (rhythmScreenKey(key, true, piano.touchedAt()) || melodyScreenKey(key, true, piano.touchedAt())
            || scaleScreenKey(key, true, piano.touchedAt())) return;
        onInput(note, key, true, key, -1, piano.touchedAt());
      }
      @Override public void onWhiteKeyUp(int keyIndex) {
        onScreenWhiteKeyUp(keyIndex, piano.touchedAt());
      }
      @Override public void onBlackKey(int semitone) {
        if (humPitch != null) humPitch.noteTap(60 + semitone, piano.touchedAt());
        if (promptBlackKeys()) {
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

  StudioHost studioHost() { return studioHost; }

  /** Counted when the day's figures are shown, which is after every press: the console asks many times a second. */
  int todayCount;

  private FingerFocus.Target focusTarget;

  int activeLength() { return focusTarget == null ? roundLength : FingerFocus.LENGTH; }
  boolean isSprint() { return activeLength() < 0; }
  private int sprintTotalSec() { return isSprint() ? -roundLength : 0; }

  /** Tag delayed feedback so stopping a round can cancel just its own work, including a chime in flight. */
  void afterAnswer(Runnable action, long delayMs) {
    ui.postAtTime(action, round, SystemClock.uptimeMillis() + delayMs);
  }

  boolean handsRunning() { return hands.getRunning(); }

  /** Starts following the hands for the studio's fingertip keys, asking for permission if need be. */
  void startStudioHands() {
    hands.start();
    showHandsButton();
  }

  void playStudioKey(int semitone, int whiteIndex) { studioHost.dispatchKey(semitone, whiteIndex); }

  void playBlackKey(int semitone) {
    if (soundOn) audio.note(60 + semitone);
    if (!showingSummary) tvFeedback.setText(R.string.feedback_black_key);
  }

  private static final int[] MODE_BUTTON = {R.id.modeLetters, R.id.modeFinger, R.id.modeBoth, R.id.modeRuns, R.id.modeBlack, R.id.modeHold, R.id.modeStaff, R.id.modeMixed};
  private static final int[] MODE_NAME = {R.string.mode_letters, R.string.mode_finger, R.string.mode_both, R.string.mode_runs, R.string.mode_black, R.string.mode_hold, R.string.mode_staff, R.string.mode_mixed};
  static final int[] MODE_SHORT = {R.string.mode_letters_short, R.string.mode_finger_short, R.string.mode_both_short, R.string.mode_runs, R.string.mode_black_short, R.string.mode_hold_short, R.string.mode_staff_short, R.string.mode_mixed_short};

  private static int indexOf(int[] ids, int id) {
    for (int i = 0; i < ids.length; i++) if (ids[i] == id) return i;
    return 0;
  }

  /** StatsStore.LETTERS, FINGER, BOTH, RUNS, BLACK, HOLD or STAFF. */
  int mode() {
    return lettersOnly ? StatsStore.LETTERS : bothHands ? StatsStore.BOTH : runs ? StatsStore.RUNS : blackKeys ? StatsStore.BLACK : holdPlay ? StatsStore.HOLD : staffNotes ? StatsStore.STAFF : StatsStore.FINGER;
  }

  /** History mode word index for the currently selected drill (distinguishing Staff pairs and Bass staff). */
  int activeHistoryMode() {
    return staffNotes && staffPairs ? StatsStore.STAFF_PAIR : staffNotes && staffBass ? StatsStore.STAFF_BASS : mode();
  }

  String drillName() { return mixedReview ? getString(R.string.mode_mixed) : modeLabel(activeHistoryMode()); }

  /** Underlying {@link StatsStore} mode for the prompt currently showing (tracks each interleaved drill in Mixed review). */
  int activePromptMode() {
    return mixedReview ? practice.activeMode : activeHistoryMode();
  }

  boolean promptBlackKeys() { return mixedReview ? practice.activeMode == StatsStore.BLACK : blackKeys; }

  boolean promptStaffNotes() {
    return mixedReview ? (practice.activeMode == StatsStore.STAFF || practice.activeMode == StatsStore.STAFF_BASS) : staffNotes;
  }

  boolean promptNoFinger() {
    if (!mixedReview) return practiceSettings().noFinger();
    int m = practice.activeMode;
    return PracticeRound.noFinger(m) || ((m == StatsStore.STAFF || m == StatsStore.STAFF_BASS) && !staffFingers);
  }

  String mixedDrillLabel(int mode) {
    switch (mode) {
      case StatsStore.LETTERS: return getString(R.string.mode_letters_short);
      case StatsStore.FINGER: return getString(R.string.mode_finger);
      case StatsStore.BLACK: return getString(R.string.mode_black);
      case StatsStore.STAFF: return getString(R.string.mixed_drill_treble);
      case StatsStore.STAFF_BASS: return getString(R.string.mixed_drill_bass);
      default: return modeLabel(mode);
    }
  }

  private String lastRoundPrefKey() {
    if (focusTarget != null) return "lastRoundFocus";
    if (mixedReview) return "lastRoundMixed";
    int m = activeHistoryMode();
    if (m == StatsStore.STAFF_BASS) return "lastRoundStaffBass";
    return LAST_ROUND[m];
  }

  private String sprintBestKey() {
    return mixedReview ? "sprintBestMixed" : "sprintBest" + activeHistoryMode();
  }

  boolean noFinger() { return promptNoFinger(); }

  int staffStage(boolean bass) {
    return StaffCoach.stageFor(history, bass, staffAllNotes);
  }

  int staffPairStage() {
    return StaffCoach.pairStageFor(history, staffAllNotes);
  }

  boolean guideSeen(int step) {
    if (step < 1 || step > LessonPath.STEPS) return true;
    return stepDone(step - 1) || (guideSeenMask & (1 << (step - 1))) != 0;
  }

  void markGuideSeen(int step) {
    if (step < 1 || step > LessonPath.STEPS) return;
    int bit = 1 << (step - 1);
    if ((guideSeenMask & bit) != 0) return;
    guideSeenMask |= bit;
    prefs.edit().putInt("guideSeen", guideSeenMask).apply();
  }

  private void showPhoneStaffGuide() {
    int titleMode = staffPairs ? R.string.mode_staff_pairs : staffBass ? R.string.mode_staff_bass : R.string.mode_staff;
    int bodyRes = staffPairs ? R.string.staff_phone_guide_pairs : staffBass ? R.string.staff_phone_guide_bass : R.string.staff_phone_guide_treble;
    markGuideSeen(staffPairs ? 6 : staffBass ? 8 : 5);
    new MaterialAlertDialogBuilder(this)
        .setTitle(getString(R.string.staff_phone_guide_title, getString(titleMode)))
        .setMessage(bodyRes)
        .setPositiveButton(android.R.string.ok, null)
        .show();
  }

  void onStaffHintShown() {
    if (!practice.running || practice.awaiting || !promptStaffNotes()) return;
    Rep recorded = practice.markHintUsed(practiceSettings(), history, System.currentTimeMillis());
    if (recorded != null) persistRecorded(recorded);
    boolean pairMode = !mixedReview && staffNotes && staffPairs && practice.curPair != null;
    String hook = pairMode
        ? StaffCoach.pairHook(getResources(), practice.curPair.lowMidi, practice.curPair.highMidi)
        : StaffCoach.hook(getResources(), practice.curMidi, practice.curBass);
    log("staff hint shown: " + hook);
    say(hook, false);
    if (studio != null) studio.guideCaution(hook);
  }

  private PracticeRound.Settings practiceSettings() {
    return new PracticeRound.Settings(mode(), handFilter, activeLength(), dailyGoal, weakSpots, repeatAsAsked,
        staffFingers, staffPairs, staffBass, staffLow, mixedReview, staffPairs ? staffPairStage() : staffStage(staffBass));
  }

  void refreshMixedAvailability() {
    if (modeMixed == null) return;
    boolean avail = MixedReview.available(history);
    modeMixed.setVisibility(avail ? View.VISIBLE : View.GONE);
    if (!avail && mixedReview) {
      mixedReview = false;
      save("mixedReview", false);
      if (practice.running) stop();
      if (modeGroup != null) modeGroup.check(MODE_BUTTON[mode()]);
      practice.onModeChanged(mode());
      if (piano != null) piano.setShowBlackLabels(blackKeys);
      applyMode();
      showPrompt();
      showCard();
      setIdleHint();
    }
  }

  private void setMixedReview() {
    if (!MixedReview.available(history)) {
      if (modeGroup != null) modeGroup.check(MODE_BUTTON[mode()]);
      return;
    }
    if (practice.running) stop();
    mixedReview = true;
    save("mixedReview", true);
    practice.prepareMixedPreview(practiceSettings(), history, System.currentTimeMillis());
    if (piano != null) piano.setShowBlackLabels(promptBlackKeys());
    applyMode();
    updateStats();
    showPrompt();
    showCard();
    showIdleTimer();
    setIdleHint();
    resetRound();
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
  void styleModeButtons(MaterialButtonToggleGroup group, int[] ids) {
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
    mixedReview = false;
    setModeFlags(m);
    prefs.edit().putInt("mode", m).putBoolean("lettersOnly", lettersOnly).putBoolean("mixedReview", false).apply();
    practice.onModeChanged(m);
    if (piano != null) piano.setShowBlackLabels(blackKeys);
    progressPage.selectMode(m);
    applyMode();
    updateStats();
    showPrompt();
    showCard();
    showIdleTimer();
    setIdleHint();
    resetRound();
  }

  private int staffRoundButton() { return staffPairs ? R.id.staffPairs : staffBass ? R.id.staffBass : R.id.staffSingle; }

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
    boolean showStaffControls = !mixedReview && staffNotes;
    if (staffRoundGroup != null) staffRoundGroup.setVisibility(showStaffControls ? View.VISIBLE : View.GONE);
    if (staffToolsRow != null) staffToolsRow.setVisibility(showStaffControls ? View.VISIBLE : View.GONE);
    if (btnStaffHint != null) btnStaffHint.setEnabled(showStaffControls && practice.running);
    boolean hideFinger = promptNoFinger();
    int vis = hideFinger ? View.GONE : View.VISIBLE;
    fingerCol.setVisibility(vis);
    promptArrow.setVisibility(vis);
    handsView.setVisibility(vis);
    // The key badge is big when it is alone, smaller beside a finger number, and smaller again when space is short.
    float[] alone = {176f, 150f, 132f}, paired = {120f, 104f, 96f};
    int size = Math.round(Ui.dp(this, hideFinger ? alone[tight] : twoPane || tabletop ? 108f : paired[tight]));
    ViewGroup.LayoutParams lp = badge.getLayoutParams();
    lp.width = size; lp.height = size;
    badge.setLayoutParams(lp);
  }

  void startFocus(FingerFocus.Target target) {
    if (practice.running || atKeys() || target == null || !target.allowed(handFilter)) return;
    studioHost.returnToPractice();
    if (rhythmOpen) closeRhythm();
    if (melodyOpen) closeMelody();
    if (scaleOpen) closeScale();
    modeGroup.check(MODE_BUTTON[StatsStore.FINGER]);
    focusTarget = target;
    start();
  }

  private void start() {
    practice.start();
    roundStaffStageTreble = staffStage(false);
    roundStaffStageBass = staffStage(true);
    roundStaffStagePairs = staffPairStage();
    if (btnStaffHint != null) btnStaffHint.setEnabled(!mixedReview && staffNotes);
    staffFrom = history.size();
    endlessUnsynced = 0;
    roundLine = null;
    roundResult = null;
    roundDrill = drillName();
    sprintNewBest = false;
    sprintShownSec = sprintTotalSec();
    sprintEndMs = isSprint() ? SystemClock.elapsedRealtime() + sprintTotalSec() * 1000L : 0L;
    if (studio != null) studio.roundStarted();
    String modeDesc = mixedReview ? "mixed" : StatsStore.modeWord(activeHistoryMode());
    log("round started, " + modeDesc + ", " + (handFilter == 1 ? "right hand only" : handFilter == 2 ? "left hand only" : "either hand") + ", length " + activeLength()
        + ", finger recorder " + (hands.getRunning() ? "on" : "off")
        + (staffLandmarks && (staffNotes || mixedReview) ? ", staff landmarks on" : ""));
    // A recording only shows how well fingers can be told apart if each press says which finger it should have been.
    if (hands.getRunning() && !mixedReview && noFinger()) snack(getString(blackKeys ? R.string.hands_need_fingers_black : R.string.hands_need_fingers));
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    updateRoundHeader();
    round.weekAvgAtStart = mixedReview ? 0
        : Progress.averageBetween(StatsStore.forMode(history, activeHistoryMode()), System.currentTimeMillis() - 7 * 86400000L, Long.MAX_VALUE);
    showPrompt();
    styleStartButton();
    say(getString(mixedReview ? R.string.hint_round_start_mixed : bothHands ? R.string.hint_round_start_both : runs ? R.string.hint_round_start_runs
        : blackKeys ? R.string.hint_round_start_black : holdPlay ? R.string.hint_round_start_hold
        : staffNotes ? (staffPairs ? (staffFingers ? R.string.hint_round_start_staff_pairs : R.string.hint_round_start_staff_pairs_free) : staffBass ? R.string.hint_round_start_staff_bass : R.string.hint_round_start_staff)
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
    // A right key still waiting for the finger check cannot be asked for again once the round is over: it stands as played.
    ui.removeCallbacks(heldTooLong);
    PracticeRound.Scored flushed = practice.flushHeld(practiceSettings(), history, SystemClock.elapsedRealtime(), System.currentTimeMillis());
    if (flushed != null) applyScored(flushed, false);
    // Any delayed callback from this round (next prompt, end of round, or milestone chime) ends with the round.
    ui.removeCallbacksAndMessages(round);
    practice.stop();
    if (btnStaffHint != null) btnStaffHint.setEnabled(false);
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
    if (!mixedReview && staffNotes) log(staffEndedLine());
    if (mixedReview) log(mixedEndedLine());
    String heard = voiceClock.endedLine();
    if (heard != null && voiceOn) log(heard);
    int helped = voice.roundOver();
    int alone = voiceOn && voiceLate ? Math.max(0, round.done - helped) : -1;
    if (alone >= 0) log("voice: waited in the round, and had to help with " + helped + " prompts, " + round.done + " played");
    refreshPath(true);
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if (round.done >= Progress.MIN_SAMPLES) {
      if (isSprint()) {
        String sbKey = sprintBestKey();
        int prevBest = prefs.getInt(sbKey, 0);
        sprintNewBest = round.done > prevBest;
        if (sprintNewBest) prefs.edit().putInt(sbKey, round.done).apply();
      }
      roundLine = round.recap(getResources(), prefs.getInt(lastRoundPrefKey(), 0), !mixedReview && runs, isSprint(), sprintNewBest,
          mixedReview ? MIXED_KEY_DISPLAY : blackKeys ? StatsStore.BLACK_DISPLAY : WHITE);
      int last = prefs.getInt(lastRoundPrefKey(), 0);
      roundResult = new RoundResult(round.done, round.accuracy(), round.average(), !mixedReview && runs ? round.evenness() : -1,
          last == 0 ? 0 : last - round.average(), pathReachedNow, sprintNewBest, alone);
      showSummary();
    } else {
      showIdleTimer();
      setIdleHint();
      resetRound();
    }
    if (focusTarget != null) {
      focusTarget = null;
      tvHoldCue.setVisibility(View.GONE);
      if (!showingSummary) updateRoundHeader();
    }
    styleStartButton();
    if (pathDone != null && studio != null) studio.heard(pathDone);
    if (voiceOn && (speakDone || pathDone != null)) {
      int next = pathStep();
      String path = pathDone == null ? null : next >= LessonPath.STEPS ? getString(R.string.path_voice_all) : getString(R.string.path_voice_next, stepLabel(next));
      String done = speakDone ? getString(R.string.voice_round_done) : null;
      voice.tell(done == null ? path : path == null ? done : getString(R.string.voice_round_and_path, done, path), true);
    } else {
      voice.quiet();
    }
    if (saveRoundLog) {
      updateLogCopy();
      statsBackup.update(false, StatsBackup.REPORT_NONE);
    }
  }

  // ---------------------------------------------------------------- The path through the drills

  /** The step the player is on, or {@link LessonPath#STEPS} when every step is done. A step once reached stays reached. */
  int pathStep() { return LessonPath.current(prefs.getInt("pathReached", 0)); }

  /** Whether a step has been reached before. */
  boolean stepDone(int step) { return (prefs.getInt("pathReached", 0) & 1 << step) != 0; }

  /**
   * Works out where each step stands against its mark and shows the one to be on. A step reached since
   * the last look is kept and logged. Where {@code tell} is set the round's summary, the console and the
   * voice say so, and name the step to be on now: the next one, or still the same if this one was ahead of it.
   */
  private void refreshPath(boolean tell) {
    pathStanding = LessonPath.standing(history);
    int before = prefs.getInt("pathReached", 0), now = before | LessonPath.reached(pathStanding);
    pathDone = null;
    pathReachedNow = 0;
    if (now != before) {
      prefs.edit().putInt("pathReached", now).apply();
      for (int i = 0; i < LessonPath.STEPS; i++) {
        if ((now & ~before & 1 << i) != 0) log("path: step reached, lesson " + LessonPath.LESSON[i] + " " + StatsStore.modeWord(LessonPath.MODE[i]));
      }
      int next = LessonPath.current(now), was = LessonPath.current(before);
      if (tell) {
        pathReachedNow = 1 + (next != was ? was : Integer.numberOfTrailingZeros(now & ~before));
        pathDone = next >= LessonPath.STEPS ? getString(R.string.path_done_all) : getString(R.string.path_done_next, stepLabel(next));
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
        : getString(R.string.path_line, String.valueOf(LessonPath.LESSON[step]), stepLabel(step), lackText(pathStanding[step]),
            String.valueOf(step + 1), String.valueOf(LessonPath.STEPS)));
    btnPath.setVisibility(done || practice.running ? View.GONE : View.VISIBLE);
    if (!done) btnPath.setContentDescription(getString(R.string.path_go_description, stepLabel(step)));
    if (studio != null) studio.showJourney();
  }

  /** What a step is still short of in plain coaching English, for the console at the piano. */
  String stepLacks(int step) { return pathStanding == null ? "" : lackShort(pathStanding[step]); }

  /** Compact progress label for the narrow bottom strip while playing Rhythm or Scale drills. */
  String stepStripNeed(int step) {
    if (pathStanding == null) return "";
    LessonPath.Standing s = pathStanding[step];
    switch (s.lack) {
      case RHYTHM_NOTES: return getString(R.string.path_strip_rhythm_notes, s.part, s.have, s.want);
      case RHYTHM_IN_TIME: return getString(R.string.path_strip_rhythm_time, s.part, s.have, s.want);
      case SCALE_RUNS: return getString(R.string.path_strip_scale_runs, s.have, s.want);
      default: return lackShort(s);
    }
  }

  /** Compact requirement pills showing every check needed to pass a step. */
  List<StepCheck> stepChecks(int step) {
    if (pathStanding == null) return Collections.emptyList();
    LessonPath.Standing s = pathStanding[step];
    List<StepCheck> out = new ArrayList<>(s.checks.size());
    for (LessonPath.Check c : s.checks) {
      boolean focus = !c.met && c.kind == s.lack && (c.hand == 0 || s.hand == 0 || c.hand == s.hand)
          && (c.part.isEmpty() || s.part.isEmpty() || c.part.equals(s.part));
      out.add(new StepCheck(checkLabel(c), c.met, focus));
    }
    return out;
  }

  private String checkLabel(LessonPath.Check c) {
    String handShort = c.hand == 1 ? getString(R.string.path_hand_short_right)
        : c.hand == 2 ? getString(R.string.path_hand_short_left) : "";
    String handWord = c.hand == 1 ? getString(R.string.hand_right_title)
        : c.hand == 2 ? getString(R.string.hand_left_title) : "";
    switch (c.kind) {
      case NOTHING:
        return getString(R.string.path_check_hand_done, handWord);
      case PROMPTS:
        return c.hand != 0 ? getString(R.string.path_check_hand_prompts, handShort, c.have, c.want)
            : getString(R.string.path_check_prompts, c.have, c.want);
      case FIRST_TRY:
        return c.have < 0 ? getString(R.string.path_check_acc_goal, c.want)
            : c.met ? getString(R.string.path_check_acc_met, c.have)
            : getString(R.string.path_check_acc_now, c.have, c.want);
      case MEDIAN:
        return c.have < 0 ? getString(R.string.path_check_speed_goal, Ui.secondsShort(c.want))
            : c.met ? getString(R.string.path_check_speed_met, Ui.secondsShort(c.have))
            : getString(R.string.path_check_speed_now, Ui.secondsShort(c.have), Ui.secondsShort(c.want));
      case SLOWEST:
        return c.have < 0 ? getString(R.string.path_check_slowest_goal, Ui.secondsShort(c.want))
            : c.met ? getString(R.string.path_check_slowest_met, Ui.secondsShort(c.want))
            : getString(R.string.path_check_slowest_now, Ui.secondsShort(c.have), Ui.secondsShort(c.want));
      case SLOW_NOTE:
        return getString(R.string.path_check_key_now, c.part, Ui.secondsShort(c.have), Ui.secondsShort(c.want));
      case SLOW_FINGER:
        return getString(R.string.path_check_finger_now, c.part, Ui.secondsShort(c.have), Ui.secondsShort(c.want));
      case GAP:
        return c.have < 0 ? getString(R.string.path_check_gap_goal, c.want)
            : c.met ? getString(R.string.path_check_gap_met, c.have)
            : getString(R.string.path_check_gap_now, c.have, c.want);
      case CLEAN_STARTS:
        return getString(R.string.path_check_starts, c.have, c.want);
      case EVENNESS:
        return c.have < 0 ? getString(R.string.path_check_even_goal, handShort, c.want)
            : c.met ? getString(R.string.path_check_even_met, handShort, c.have)
            : getString(R.string.path_check_even_now, handShort, c.have, c.want);
      case RHYTHM_NOTES:
        return getString(R.string.path_check_rhythm_notes, c.part, c.have, c.want);
      case RHYTHM_IN_TIME:
        return c.met ? getString(R.string.path_check_rhythm_met, c.part, c.have)
            : getString(R.string.path_check_rhythm_time, c.part, c.have, c.want);
      case SCALE_RUNS:
        return getString(R.string.path_check_scale_runs, c.have, c.want);
      default:
        return "";
    }
  }

  /** Monotonic overall progress toward passing a step, from 0 to 1, for its ring on the console. */
  float stepNear(int step) {
    return pathStanding == null ? 0f : pathStanding[step].progress;
  }

  /** What a step needs in plain, action-first coaching English for the console card. */
  private String lackShort(LessonPath.Standing s) {
    String text;
    switch (s.lack) {
      case PROMPTS: text = getString(R.string.path_short_prompts, s.have, s.want); break;
      case CLEAN_STARTS: text = getString(R.string.path_short_starts, s.have, s.want); break;
      case FIRST_TRY: text = getString(R.string.path_short_first_try, s.have, s.want); break;
      case MEDIAN: text = getString(R.string.path_short_median, Ui.seconds(s.have), Ui.seconds(s.want)); break;
      case SLOWEST: text = getString(R.string.path_short_slowest, Ui.seconds(s.have), Ui.seconds(s.want)); break;
      case SLOW_NOTE: text = getString(R.string.path_short_part, s.part, Ui.seconds(s.have), Ui.seconds(s.want)); break;
      case SLOW_FINGER: text = getString(R.string.path_short_finger, s.part, Ui.seconds(s.have), Ui.seconds(s.want)); break;
      case GAP: text = getString(R.string.path_short_gap, s.have + " ms", s.want + " ms"); break;
      case EVENNESS: {
        // Hurried runs are uneven: guide the player to slow down, and point straight at any recurring pause.
        int[] fingers = RunJudge.Way.WHOLE.finger;
        if (s.slowerMs > 0) {
          text = s.slowGap >= 0
              ? getString(R.string.path_short_even_slower_at, Ui.secondsShort(s.slowerMs), fingers[s.slowGap], fingers[s.slowGap + 1])
              : getString(R.string.path_short_even_slower, Ui.secondsShort(s.slowerMs), s.have, s.want);
        } else {
          text = s.slowGap >= 0
              ? getString(R.string.path_short_even_at, s.have, s.want, fingers[s.slowGap], fingers[s.slowGap + 1])
              : getString(R.string.path_short_even, s.have, s.want);
        }
        break;
      }
      case RHYTHM_NOTES: text = getString(R.string.path_short_rhythm_notes, s.part, s.have, s.want); break;
      case RHYTHM_IN_TIME: text = getString(R.string.path_short_in_time, s.part, s.have, s.want); break;
      case SCALE_RUNS: text = getString(R.string.path_short_scale_runs, s.have, s.want); break;
      default: return getString(R.string.path_state_done);
    }
    return s.hand == 0 ? text : getString(R.string.path_short_hand,
        getString(s.hand == 1 ? R.string.hand_right : R.string.hand_left), text);
  }

  /** The name of a step: its drill, and the hand where the same drill is a step for each. */
  String stepLabel(int step) {
    int hand = LessonPath.HAND[step];
    return hand == 0 ? modeLabel(LessonPath.MODE[step]) : getString(hand == 1 ? R.string.path_scale_right : R.string.path_scale_left);
  }

  /** What a step is still short of, in words. A time is from the prompt appearing, or from the end of a voice that reads it out at once: then it says so. */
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
      case EVENNESS:
        text = getString(R.string.path_lack_even, s.have, s.want);
        if (s.slowGap >= 0) {
          int[] fingers = RunJudge.Way.WHOLE.finger;
          text = getString(R.string.path_lack_even_at, text, fingers[s.slowGap], fingers[s.slowGap + 1], s.slowGapIn, s.slowGapOf);
        }
        if (s.slowerMs > 0) text = getString(R.string.path_lack_even_slower, text, Ui.secondsShort(s.slowerMs));
        break;
      case SCALE_RUNS: text = getString(R.string.path_lack_scale_runs, s.have, s.want); break;
      case RHYTHM_NOTES:
        text = getString(R.string.path_lack_rhythm_notes, s.part, s.have, s.want, Rhythm.MARK_LOW_BPM, Rhythm.MARK_HIGH_BPM);
        break;
      case RHYTHM_IN_TIME: text = getString(R.string.path_lack_rhythm_time, s.part, s.have, s.want); break;
      default: return getString(R.string.path_state_done);
    }
    if (s.hand != 0) text = getString(R.string.path_lack_hand, text, getString(s.hand == 1 ? R.string.hand_right_word : R.string.hand_left_word));
    return timed && voiceOn && !voiceLate ? getString(R.string.path_clock_voice, text) : text;
  }

  /** One touch from anywhere: the drill of a step, the hand it is short on, and a round begun. Any step can be played at any time. */
  void goToStep(int step) {
    if (step >= LessonPath.STEPS || practice.running || atKeys() || pathStanding == null) return;
    int m = LessonPath.MODE[step], hand = LessonPath.HAND[step] != 0 ? LessonPath.HAND[step] : pathStanding[step].hand, own = pathStep();
    log("path: going to lesson " + LessonPath.LESSON[step] + " " + StatsStore.modeWord(m)
        + (step == own ? "" : ", step " + (step + 1) + (stepDone(step) ? ", done before" : ", ahead of the player's own")));
    studioHost.returnToPractice();
    // At a real piano, a drill that has no prompt to answer has a stage of its own over the keys.
    if (studio != null && studio.openDrill(step + 1)) return;
    if (m == StatsStore.RHYTHM) {
      // Anywhere else Rhythm has its own card, in the app's own window: open it on the metre that is short, at a tempo the mark counts.
      studioHost.panelNeeded("for the rhythm card");
      openRhythm();
      setRhythmFor(step);
      log("path: rhythm card opened in " + rhythm.getMetre() + "/4 at " + rhythm.getBpm() + " bpm");
      return;
    }
    if (m == StatsStore.SCALE) {
      // So has the scale: open it on the hand the step is for, asked to be played evenly.
      studioHost.panelNeeded("for the scale card");
      openScale();
      setScaleFor(step);
      log("path: scale card opened for the " + (hand == 2 ? "left" : "right") + " hand");
      return;
    }
    int uiMode = m == StatsStore.STAFF_PAIR || m == StatsStore.STAFF_BASS ? StatsStore.STAFF : m;
    if (mixedReview || uiMode != mode()) modeGroup.check(MODE_BUTTON[uiMode]);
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

  // ---------------------------------------------------------------- Steps that are played on a stage at the keys

  /** What was played since the drill was opened there: how many times it was gone through, the notes, how many of these were in time, and the most even run. */
  private int drillGoes, drillNotes, drillNear, drillBest;
  /** A run of the scale went wrong there, and has not been begun again. */
  private boolean scaleAstray;

  /** Whether the drill of a step has the keys, on a stage of its own. */
  private boolean atKeys() { return studio != null && studio.drilling(); }

  void drillOpened(int step) {
    if (rhythmOpen || melodyOpen || scaleOpen) showPrompt();
    drillGoes = drillNotes = drillNear = drillBest = 0;
    scaleAstray = false;
    roundLine = null;
    roundResult = null;
    roundDrill = stepLabel(step);
  }

  void setUpDrill(int step, boolean again) {
    if (LessonPath.MODE[step] == StatsStore.SCALE) {
      setScaleFor(step);
      if (!again && voiceOn) voice.ask(scalePrompt(false), voiceLate);
    }
    // What the step is short of comes first. Once it has been done, the metres take turns, at the tempo that was chosen.
    else if (!stepDone(step)) setRhythmFor(step);
    else if (again) setRhythm(rhythm.getMetre() == 3 ? 4 : 3, rhythm.getBpm());
  }

  void runDrill(int step, boolean on) {
    if (on) voice.played(); else voice.roundOver();
    scaleAstray = false;
    if (LessonPath.MODE[step] == StatsStore.SCALE) {
      if (on) startScale(); else if (scale.getRunning()) stopScale();
    } else if (on) startRhythm();
    else if (rhythm.getRunning()) stopRhythm();
  }

  /** The hand that plays the scale, and the key it begins on. */
  private SpokenPrompt scalePrompt(boolean back) {
    boolean right = scale.getPattern() == Scale.Pattern.RIGHT;
    return new SpokenPrompt(right ? 1 : -1, 0, Staff.letter(Scale.keys(right)[0]), 0, "", 0, back);
  }

  /** Once the hand has come to rest after a slip in the scale it is told where to go back to. */
  private void speakBackToFirst() {
    if (scaleAstray && voiceOn) voice.again(scalePrompt(true), false, PromptVoice.REST_MS);
  }

  /** It has been gone through once more: what all of it comes to as a [share], and how often that was, for the card at the piano. */
  private void drillTold(int share, int told, int goes) {
    drillGoes++;
    String how = getString(told, share), often = getResources().getQuantityString(goes, drillGoes, drillGoes);
    roundLine = new String[]{how, often + "\n" + getString(R.string.card_recap_again)};
    roundResult = new RoundResult(drillNotes, share, pathReachedNow, how + " · " + often);
    if (pathDone != null && voiceOn) {
      int next = pathStep();
      voice.tell(next >= LessonPath.STEPS ? getString(R.string.path_voice_all) : getString(R.string.path_voice_next, stepLabel(next)), true);
    }
  }

  void renderPath() {
    LinearLayout rows = findViewById(R.id.pathRows);
    rows.removeAllViews();
    if (pathStanding == null) return;
    int reached = prefs.getInt("pathReached", 0), now = LessonPath.current(reached);
    for (int i = 0; i < LessonPath.STEPS; i++) {
      boolean done = (reached & 1 << i) != 0;
      View row = getLayoutInflater().inflate(R.layout.row_summary, rows, false);
      ((TextView) row.findViewById(R.id.summaryLabel)).setText(getString(R.string.path_step, LessonPath.LESSON[i], stepLabel(i)));
      TextView v = row.findViewById(R.id.summaryValue);
      if (done) {
        v.setText(getString(R.string.path_state_done));
      } else {
        int pct = Math.round(pathStanding[i].progress * 100f);
        String detail = pct > 0 ? getString(R.string.path_row_progress, pct, lackText(pathStanding[i])) : lackText(pathStanding[i]);
        if (i == now) {
          List<StepCheck> checks = stepChecks(i);
          if (checks.size() > 1) {
            StringBuilder summary = new StringBuilder(detail).append('\n');
            for (int c = 0; c < checks.size(); c++) {
              if (c > 0) summary.append(" · ");
              StepCheck ch = checks.get(c);
              if (ch.getMet()) summary.append("✓ ");
              summary.append(ch.getText());
            }
            detail = summary.toString();
          }
        }
        v.setText(detail);
      }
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
        + (staffFingers ? ", finger numbers on" : "") + (targetMode == StatsStore.STAFF_BASS && staffLow ? ", down to C2" : "")
        + (staffLandmarks ? ", landmark lines on" : "");
  }

  /** Diagnostic breakdown of answered prompts per underlying drill in a Mixed review round. */
  private String mixedEndedLine() {
    StringBuilder sb = new StringBuilder("mixed review in the round: ");
    boolean any = false;
    for (int m : MixedReview.ELIGIBLE_MODES) {
      int n = round.modeDone[m];
      if (n <= 0) continue;
      if (any) sb.append(", ");
      sb.append(StatsStore.modeWord(m)).append(' ').append(n);
      any = true;
    }
    if (!any) sb.append("no prompts answered");
    return sb.toString();
  }

  /** Compact player-facing summary of the drills practised in a Mixed review round. */
  private String mixedDrillsSummary() {
    List<String> parts = new ArrayList<>();
    for (int m : MixedReview.ELIGIBLE_MODES) {
      int n = round.modeDone[m];
      if (n > 0) parts.add(mixedDrillLabel(m) + " (" + n + ")");
    }
    return String.join(" · ", parts);
  }

  private void resetRound() {
    round.reset();
    updateRoundHeader();
  }

  // ---------------------------------------------------------------- A written tune

  private MelodyDrill melody;
  private View melodyContent;
  private MaterialButton btnMelody, btnMelodyStart, btnMelodyLookAhead;
  private TextView tvMelodyTitle, tvMelodyTempo, tvMelodyResult;
  private View[] melodyChoices;
  private int melodyCount;
  private boolean melodyOpen;

  private void setUpMelody() {
    melodyContent = findViewById(R.id.melodyContent);
    btnMelody = findViewById(R.id.btnMelody);
    btnMelodyStart = findViewById(R.id.btnMelodyStart);
    btnMelodyLookAhead = findViewById(R.id.melodyLookAhead);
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
      @Override public int timingOffsetMs() { return timingOffsetMs; }
    });
    melody.set(prefs.getInt("melodyTune", 0), prefs.getBoolean("melodyStepped", true), prefs.getInt("melodyBpm", Melody.DEFAULT_BPM));
    melody.setLookAhead(prefs.getBoolean("melodyLookAhead", false));
    melody.setStaffLandmarks(staffLandmarks);
    MaterialButtonToggleGroup way = findViewById(R.id.melodyWay);
    way.check(melody.getStepped() ? R.id.melodyStep : R.id.melodyBeat);
    way.addOnButtonCheckedListener((g, id, checked) -> { if (checked) setMelody(melody.getIndex(), id == R.id.melodyStep, melody.getBpm()); });
    View prev = findViewById(R.id.melodyPrev), next = findViewById(R.id.melodyNext);
    View slower = findViewById(R.id.melodySlower), faster = findViewById(R.id.melodyFaster);
    prev.setOnClickListener(v -> setMelody(melody.getIndex() - 1, melody.getStepped(), melody.getBpm()));
    next.setOnClickListener(v -> setMelody(melody.getIndex() + 1, melody.getStepped(), melody.getBpm()));
    slower.setOnClickListener(v -> setMelody(melody.getIndex(), melody.getStepped(), melody.getBpm() - Melody.STEP_BPM));
    faster.setOnClickListener(v -> setMelody(melody.getIndex(), melody.getStepped(), melody.getBpm() + Melody.STEP_BPM));
    btnMelodyLookAhead.setChecked(melody.getLookAhead());
    btnMelodyLookAhead.setOnClickListener(v -> setMelodyLookAhead(btnMelodyLookAhead.isChecked()));
    melodyChoices = new View[]{prev, next, slower, faster, btnMelodyLookAhead, findViewById(R.id.melodyStep), findViewById(R.id.melodyBeat)};
    btnMelody.setOnClickListener(v -> { if (melodyOpen) closeMelody(); else openMelody(); });
    btnMelodyStart.setOnClickListener(v -> { if (melody.getRunning()) stopMelody(); else startMelody(); });
    showMelodyChoices();
  }

  private void setMelody(int index, boolean stepped, int bpm) {
    if (melody.getRunning()) return;
    melody.set(index, stepped, bpm);
    prefs.edit().putInt("melodyTune", melody.getIndex()).putBoolean("melodyStepped", melody.getStepped()).putInt("melodyBpm", melody.getBpm()).apply();
    showMelodyChoices();
    tvMelodyResult.setText(melodyHint());
  }

  private void setMelodyLookAhead(boolean on) {
    if (melody.getRunning()) {
      btnMelodyLookAhead.setChecked(melody.getLookAhead());
      return;
    }
    melody.setLookAhead(on);
    save("melodyLookAhead", on);
    log("melody: look ahead switched " + (on ? "on" : "off"));
    showMelodyChoices();
    tvMelodyResult.setText(melodyHint());
  }

  private int melodyHint() {
    if (melody.getLookAhead()) {
      return melody.getStepped() ? R.string.melody_hint_look_ahead_step : R.string.melody_hint_look_ahead_beat;
    }
    return melody.getStepped() ? R.string.melody_hint_step : R.string.melody_hint_beat;
  }

  private void showMelodyChoices() {
    Melody m = melody.getMelody();
    tvMelodyTitle.setText(getString(R.string.melody_title, m.getTitle(), m.getMetre(), melody.getIndex() + 1, melodyCount));
    tvMelodyTempo.setText(getString(R.string.rhythm_tempo, melody.getBpm()));
    tvMelodyTempo.setAlpha(melody.getStepped() ? 0.4f : 1f);
    btnMelodyLookAhead.setChecked(melody.getLookAhead());
    btnMelodyLookAhead.setContentDescription(getString(R.string.melody_look_ahead_description,
        getString(melody.getLookAhead() ? R.string.yes : R.string.no)));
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
    tvMelodyResult.setText(melodyHint());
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
        + (hands.getRunning() ? ", fingers looked at" : ", fingers not looked at")
        + (melody.getLookAhead() ? ", look ahead on" : "")
        + (staffLandmarks ? ", staff landmarks on" : "")
        + (!melody.getStepped() && timingOffsetMs != 0 ? ", timing offset " + formatSignedMs(timingOffsetMs) : ""));
    showMelodyRunning(true);
    tvMelodyResult.setText(melodyHint());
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
        + (melody.getLookAhead() ? ", look ahead on" : "")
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

  ScaleDrill scale;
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

  /** The hand a step of the path is for, asked to play evenly. */
  private void setScaleFor(int step) {
    scale.set(LessonPath.HAND[step] == 2 ? Scale.Pattern.LEFT : Scale.Pattern.RIGHT, scale.getBpm(), Scale.Shape.EVEN);
    setScale(scale.getPattern(), scale.getBpm());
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
    scaleAstray = atKeys();
    speakBackToFirst();
    if (studio != null && !scaleAstray) studio.heard(getString(R.string.scale_heard_wrong, step + 1));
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
      Rep rep = new Rep(wall - (now - press.getOn()), scale.getShape() == Scale.Shape.EVEN ? StatsStore.SCALE : StatsStore.SCALE_SHAPED,
          right, fingers[i], Staff.letter(press.getMidi()), ms, ok,
          -1, last ? r.getDurationMs() : -1, last ? timing : -1, true, SEMI_NAMES[Math.floorMod(press.getMidi(), 12)], 1,
          press.getMidi(), press.getMidi(), press.getVelocity(), right ? "treble" : "bass",
          scale.getBpm(), Rep.NO_TIMING, 1f, Float.NaN, into);
      history.add(rep);
      persistRecorded(rep);
    }
    if (scale.getShape() != Scale.Shape.EVEN) { scaleShapeFinished(r); return; }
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
        : lack == Scale.Lack.STRIKING ? getString(R.string.scale_work_striking, Scale.MARK_STRIKING)
        : lack == Scale.Lack.CROSSING ? getString(R.string.scale_work_crossing, Scale.MARK_CROSSING_STRENGTH)
        : lack == Scale.Lack.DETACHED ? getString(R.string.scale_work_detached, Scale.MARK_GAP_MS)
        : streak >= Scale.MARK_RUNS ? getString(R.string.scale_mark_met, streak)
        : getString(R.string.scale_streak, streak, Scale.MARK_RUNS));
    tvScaleResult.setText(text);
    if (studio != null && !atKeys()) studio.heard(getString(lack == null ? R.string.scale_heard_clean : R.string.scale_heard, timing));
    // The scale is a step on the path for each hand: a run may have finished it, or changed what it is short of.
    refreshPath(true);
    if (atKeys()) {
      drillNotes += Scale.NOTES;
      drillBest = Math.max(drillBest, timing);
      drillTold(drillBest, R.string.scale_told, R.plurals.scale_runs);
    } else if (pathDone != null) {
      tvScaleResult.append("\n" + pathDone);
      if (studio != null) studio.heard(pathDone);
    }
  }

  private String scaleChange(int change, boolean forLog) {
    if (Math.abs(change) < Scale.LEVEL) return forLog ? "stayed level (" + (change > 0 ? "+" : "") + change + ")" : getString(R.string.scale_level);
    return forLog ? (change > 0 ? "rose by " : "fell by ") + Math.abs(change) : getString(change > 0 ? R.string.scale_rose : R.string.scale_fell, Math.abs(change));
  }

  /** The result of a run that was asked to get louder and softer: the rise and fall over each half, with the timing. */
  private void scaleShapeFinished(Scale.Run r) {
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
        Rep rep = new Rep(wall - (now - press.getOn()), pattern == Scale.Pattern.OUTWARD ? StatsStore.SCALE_OUT : StatsStore.SCALE_PAR,
            right, finger, Staff.letter(press.getMidi()), ms,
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

  RhythmDrill rhythm;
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
      @Override public int timingOffsetMs() { return timingOffsetMs; }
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

  /** The metre a step of the path is short of, at a tempo its mark counts. */
  private void setRhythmFor(int step) {
    int metre = pathStanding[step].metre == 0 ? rhythm.getMetre() : pathStanding[step].metre, bpm = rhythm.getBpm();
    setRhythm(metre, bpm < Rhythm.MARK_LOW_BPM || bpm > Rhythm.MARK_HIGH_BPM ? Rhythm.MARK_LOW_BPM : bpm);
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
        + twos + " of two beats" + (soundOn ? "" : ", sound off so no click")
        + (timingOffsetMs != 0 ? ", timing offset " + formatSignedMs(timingOffsetMs) : ""));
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
    int[] penalties = r.penaltiesByNote();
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
      rep.rhythmPenalties = penalties[number - 1];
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
    if (studio != null && r.getPlayed() > 0 && !atKeys()) studio.heard(getString(R.string.rhythm_heard, r.getNearShare()));
    // Rhythm is a step on the path: a round may have finished it, or changed what it is short of.
    refreshPath(true);
    if (atKeys()) {
      drillNotes += r.getNotes() + r.getExtras().size();
      drillNear += r.getNear();
      drillTold(Math.round(drillNear * 100f / drillNotes), R.string.rhythm_told, R.plurals.rhythm_phrases);
    } else if (pathDone != null) {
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
    btnPlayed.setEnabled(running && (mixedReview || !holdPlay));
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
    if (mixedReview) { say(getString(R.string.hint_idle_mixed), false); return; }
    if (newcomer() && lettersOnly) { say(getString(R.string.hint_idle_first), false); return; }
    say(getString(lettersOnly ? R.string.hint_idle_letters : bothHands ? R.string.hint_idle_both : runs ? R.string.hint_idle_runs : blackKeys ? R.string.hint_idle_black : holdPlay ? R.string.hint_idle_hold : staffNotes ? (staffPairs ? (staffFingers ? R.string.hint_idle_staff_pairs : R.string.hint_idle_staff_pairs_free) : staffBass ? R.string.hint_idle_staff_bass : R.string.hint_idle_staff) : R.string.hint_idle_finger), false);
  }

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

  void updateRoundHeader() {
    boolean running = practice.running;
    if (isSprint()) {
      int total = sprintTotalSec();
      int left = running ? sprintShownSec : total;
      tvRound.setText(getString(R.string.round_sprint_header, left, round.done));
      roundBar.setVisibility(View.VISIBLE);
      roundBar.setMax(total);
      roundBar.setProgressCompat(left, running);
    } else if (activeLength() > 0) {
      tvRound.setText(getString(R.string.round_progress, round.done, activeLength()));
      roundBar.setVisibility(View.VISIBLE);
      roundBar.setMax(activeLength());
      roundBar.setProgressCompat(round.done, running);
    } else {
      tvRound.setText(getResources().getQuantityString(R.plurals.round_endless, round.done, round.done));
      roundBar.setVisibility(View.INVISIBLE);
    }
    momentumView.setLevel(round.momentum);
    momentumView.setContentDescription(getString(R.string.momentum_description, round.momentum, Progress.MOMENTUM_MAX));
  }

  /** The day the count and the streak are shown for, as {@link Progress#dayKey} names it. */
  private String dayShown;
  /** The date, the clock or the time zone changed while the app is in view. */
  private final BroadcastReceiver dayTurns = new BroadcastReceiver() {
    @Override public void onReceive(Context context, Intent intent) { lookAtDay(false); }
  };

  /**
   * An app that is left open is still running the next day. The count and the streak are that day's then, as in an
   * app that is opened; and where the app comes {@code back} into view, how the last round went the day before is no longer news.
   */
  private void lookAtDay(boolean back) {
    if (Progress.dayKey(System.currentTimeMillis()).equals(dayShown)) return;
    updateStats();
    log("a new day: " + todayCount + " of " + dailyGoal + " played in it");
    if (!back) return;
    roundLine = null;
    roundResult = null;
    if (showingSummary) {
      showPrompt();
      showIdleTimer();
      setIdleHint();
      resetRound();
    }
    styleStartButton();
  }

  /** The day's count and the day streak, shown on both the Practice strip and the Progress tiles. */
  private void updateDaily(long now) {
    dayShown = Progress.dayKey(now);
    int today = Progress.correctOn(history, dayShown);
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
    PracticeRound.PromptChosen chosen = practice.nextPrompt(practiceSettings(), history, SystemClock.elapsedRealtime(),
        System.currentTimeMillis(), focusTarget);
    if (chosen.logLine != null) log(chosen.logLine);
    voiceClock.prompted(practice.startMs);
    if (mixedReview) {
      applyMode();
      if (piano != null) piano.setShowBlackLabels(promptBlackKeys());
    }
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
    if (voiceOn) voice.ask(spokenPrompt(), voiceLate);
  }

  private void showCard() {
    boolean curRight = practice.curRight;
    String curNote = practice.curNote;
    int curFinger = practice.curFinger;
    int accent = curRight ? colorPrimary : colorTertiary;
    int onAccent = curRight ? colorOnPrimary : colorOnTertiary;
    boolean curStaff = promptStaffNotes();
    boolean curNoFinger = promptNoFinger();
    boolean curBoth = !mixedReview && bothHands;
    boolean curRuns = !mixedReview && runs;
    boolean curHold = !mixedReview && holdPlay;
    boolean pairMode = !mixedReview && staffNotes && staffPairs && practice.curPair != null;
    StaffPair pair = pairMode ? practice.curPair : null;
    badge.setLabel(StatsStore.noteDisplay(curNote));
    if (pair != null) badge.setStaffPair(pair.lowMidi, pair.highMidi);
    else badge.setStaff(curStaff ? practice.curMidi : -1, curStaff && practice.curBass);
    badge.setStaffAnchorLabels(curStaff && staffLandmarks && (pair != null ? staffPairStage() < StaffCoach.STAGE_FULL : staffStage(practice.curBass) < StaffCoach.STAGE_FULL));
    badge.setColors(accent, onAccent);
    String hand = getString(curBoth ? R.string.hand_both : curRight ? R.string.hand_right : R.string.hand_left);
    String spoken = StatsStore.noteSpoken(curNote);
    badge.setContentDescription(pair != null
        ? (curNoFinger ? getString(R.string.prompt_description_staff_pairs_no_finger, hand)
            : getString(R.string.prompt_description_staff_pairs, hand, pair.lowFinger, pair.highFinger))
        : curStaff
        ? (curNoFinger ? getString(practice.curBass ? R.string.prompt_description_staff_bass : R.string.prompt_description_staff, hand)
            : getString(practice.curBass ? R.string.prompt_description_staff_bass_finger : R.string.prompt_description_staff_finger, hand, curFinger))
        : curNoFinger
        ? getString(R.string.prompt_description_letters, hand, spoken)
        : curRuns ? getString(practice.run.getWay() == RunJudge.Way.TURN ? R.string.prompt_description_run_turn
            : curRight ? R.string.prompt_description_run_up : R.string.prompt_description_run_down, hand, spoken)
        : curHold ? getString(R.string.prompt_description_hold, hand, StatsStore.noteSpoken(practice.holdNote), practice.holdFinger, spoken, curFinger)
        : getString(R.string.prompt_description_finger, hand, curFinger, spoken));
    tvHand.setText(curRuns ? getString(runName()) : hand);
    tvHand.setTextColor(Ui.attr(this, curBoth ? com.google.android.material.R.attr.colorOnSecondaryContainer
        : curRight ? com.google.android.material.R.attr.colorOnPrimaryContainer
        : com.google.android.material.R.attr.colorOnTertiaryContainer));
    GradientDrawable pill = new GradientDrawable();
    pill.setCornerRadius(Ui.dp(this, 100));
    pill.setColor(Ui.attr(this, curBoth ? com.google.android.material.R.attr.colorSecondaryContainer
        : curRight ? com.google.android.material.R.attr.colorPrimaryContainer
        : com.google.android.material.R.attr.colorTertiaryContainer));
    tvHand.setBackground(pill);
    if (curHold) {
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
    } else if (mixedReview || (focusTarget != null && practice.running)) {
      tvHoldCue.setVisibility(View.VISIBLE);
      if (mixedReview) tvHoldCue.setText(getString(R.string.mixed_cue_drill, mixedDrillLabel(practice.activeMode)));
      else tvHoldCue.setText(round.done < FingerFocus.WARM_UP ? R.string.focus_warm_up
          : FingerFocus.focused(round.done) ? R.string.focus_middle : R.string.focus_review);
      tvHoldCue.setTextColor(Ui.attr(this, com.google.android.material.R.attr.colorOnSecondaryContainer));
      GradientDrawable mixedPill = new GradientDrawable();
      mixedPill.setCornerRadius(Ui.dp(this, 100));
      mixedPill.setColor(Ui.attr(this, com.google.android.material.R.attr.colorSecondaryContainer));
      tvHoldCue.setBackground(mixedPill);
    } else if (pair != null && !mixedReview && staffPairStage() < StaffCoach.STAGE_FULL) {
      int pairStage = staffPairStage();
      tvHoldCue.setVisibility(View.VISIBLE);
      tvHoldCue.setText(pairStage == StaffCoach.STAGE_ANCHOR
          ? getString(R.string.staff_pair_stage_1_cue, StaffPairs.intervalCue(getResources(), pair.lowMidi, pair.highMidi))
          : StaffCoach.pairStageBadge(getResources(), pairStage));
      tvHoldCue.setTextColor(Ui.attr(this, com.google.android.material.R.attr.colorOnSecondaryContainer));
      GradientDrawable stagePill = new GradientDrawable();
      stagePill.setCornerRadius(Ui.dp(this, 100));
      stagePill.setColor(Ui.attr(this, com.google.android.material.R.attr.colorSecondaryContainer));
      tvHoldCue.setBackground(stagePill);
    } else if (curStaff && pair == null && !mixedReview && staffStage(practice.curBass) < StaffCoach.STAGE_FULL) {
      tvHoldCue.setVisibility(View.VISIBLE);
      tvHoldCue.setText(StaffCoach.stageBadge(getResources(), practice.curBass, staffStage(practice.curBass), staffLow));
      tvHoldCue.setTextColor(Ui.attr(this, com.google.android.material.R.attr.colorOnSecondaryContainer));
      GradientDrawable stagePill = new GradientDrawable();
      stagePill.setCornerRadius(Ui.dp(this, 100));
      stagePill.setColor(Ui.attr(this, com.google.android.material.R.attr.colorSecondaryContainer));
      tvHoldCue.setBackground(stagePill);
    } else {
      tvHoldCue.setVisibility(View.GONE);
    }
    String[] fingerNames = getResources().getStringArray(R.array.finger_names);
    if (pair != null && !curNoFinger) {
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
      handsView.setActive(curRight, curBoth, curFinger, curHold ? practice.holdFinger : 0, 0);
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
    int semi = StatsStore.noteSemitone(WHITE[keyIndex % 7]);
    int pitch = 60 + semi + (keyIndex >= 7 ? 12 : 0);
    if (humPitch != null) humPitch.noteOff(pitch, at);
    onKeyReleased(pitch, at, true);
  }

  void onMidiNoteOff(int midiNote, long at) {
    onKeyReleased(midiNote, at, false);
  }

  void onKeyReleased(int midiNote, long at, boolean screen) {
    PracticeRound.InputOutcome out = practice.onNoteOff(practiceSettings(), history, midiNote,
        at, SystemClock.elapsedRealtime(), System.currentTimeMillis(), screen);
    if (out == null) return;
    applyOutcome(out);
    if (studio != null) studio.updateCue();
  }

  void onInput(String note, int keyIndex, boolean synth, int keyId, int midiNote, long at) {
    onInput(note, keyIndex, synth, keyId, midiNote, 0, at);
  }

  private void onInput(String note, int keyIndex, boolean synth, int keyId, int midiNote, int velocity, long at) {
    PracticeRound.InputOutcome out = practice.onInput(practiceSettings(), history, note, keyIndex, synth, keyId, midiNote, velocity,
        at, SystemClock.elapsedRealtime(), System.currentTimeMillis());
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
      if (out.answerOk && out.scored != null && out.scored.press.runMs >= 0 && out.scored.press.even >= 0) {
        int even = out.scored.press.even;
        studio.guideAnswered(true, getString(R.string.card_run_even_badge, even), even >= Progress.EVEN_GOOD);
      } else if (out.answerOk && out.scored != null
          && (out.scored.mode == StatsStore.STAFF || out.scored.mode == StatsStore.STAFF_BASS)
          && out.scored.press.targetMidi >= 0) {
        studio.guideAnswered(true, StaffCoach.answeredBadge(out.scored.press.targetMidi, out.answerMs), out.answerFast);
      } else if (out.answerOk && out.scored != null
          && out.scored.mode == StatsStore.STAFF_PAIR
          && out.scored.press.targetMidi >= 0 && out.scored.press.pairSecondMidi >= 0) {
        studio.guideAnswered(true, StaffCoach.pairAnsweredBadge(getResources(), out.scored.press.targetMidi, out.scored.press.pairSecondMidi, out.answerMs), out.answerFast);
      } else {
        studio.guideAnswered(out.answerOk, out.answerOk ? Ui.seconds(out.answerMs) : null, out.answerFast);
      }
    }
    if (out.buzz) buzz(out.buzzOk);
    if (out.logLine != null) log(out.logLine);
    if (practice.lastOctaveMiss && !(staffNotes && staffPairs && !mixedReview)) log("staff: " + Staff.name(out.pitch) + " played for " + Staff.name(practice.curMidi) + ", the right letter in the wrong octave");
    if (voiceOn && out.press != null && out.logLine != null) {
      // The key went down this long after the prompt's clock started: the same clock the voice is timed on.
      // Before pressed(), which counts it: the time after the voice is kept for the row this press is saved as.
      // A voice that waited to see whether it was needed is no head start: the whole time counts.
      afterVoice = out.press.ok && !voiceLate ? voiceClock.after(practice.startMs + out.press.el) : -1;
      String heard = voiceClock.pressed(practice.startMs + out.press.el, out.press.ok);
      if (heard != null) log(heard);
    } else if (out.press != null) {
      afterVoice = -1;
    }
    if (out.kind != PracticeRound.OutcomeKind.BRUSHED && out.kind != PracticeRound.OutcomeKind.IGNORED_AWAITING) voice.answered();
    switch (out.kind) {
      case FREE_PLAY:
        if (!showingSummary) {
          say(getString(R.string.feedback_free_play, out.playedBlack ? StatsStore.blackPairDisplay(out.semi) : out.note), false);
        }
        break;
      case BOTH_FIRST_KEY:
        if (out.scheduleOtherHandHint) ui.postDelayed(otherHandHint, PracticeRound.OTHER_HAND_HINT_MS);
        break;
      case RUN_NO_ROOM_SCREEN:
        say(getString(R.string.feedback_run_no_room, practice.curNote), false);
        break;
      case RUN_STEP:
        voice.played();
        showRunProgress();
        break;
      case RUN_ADRIFT:
        // The slip has been answered already.
        speakAfterSlip();
        break;
      case PAIR_STEP:
        break;
      case HOLD_ENGAGED:
        say(getString(R.string.feedback_hold_engaged, StatsStore.noteDisplay(practice.holdNote), practice.holdFinger,
            StatsStore.noteDisplay(practice.curNote), practice.curFinger), true);
        showCard();
        // What comes next has been said already, unless the voice was waiting.
        if (voiceLate) speakAgain();
        break;
      case HOLD_NEED_ANCHOR:
        say(getString(R.string.feedback_hold_need_anchor, StatsStore.noteDisplay(practice.holdNote), practice.holdFinger,
            StatsStore.noteDisplay(practice.curNote)), false);
        badgeShake.setStartValue(Ui.dp(this, 14)).start();
        showCard();
        speakAgain();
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
    if (scored.recorded != null) {
      if (scored.recorded.correct && voiceOn) scored.recorded.afterVoiceMs = afterVoice;
      afterVoice = -1;
      persistRecorded(scored.recorded);
    }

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
        } else if (scored.fault == PracticeRound.AS_ASKED
            && (scored.mode == StatsStore.STAFF || scored.mode == StatsStore.STAFF_BASS)) {
          if (practice.promptTries >= 2) {
            String hook = StaffCoach.hook(getResources(), practice.curMidi, practice.curBass);
            log("staff auto-rescue after " + practice.promptTries + " misses: " + hook);
            studio.guideCaution(hook);
            studio.revealHint();
          } else {
            studio.guideCaution(StaffCoach.missCue(getResources(), scored.press.playedMidi, practice.curMidi, practice.lastOctaveMiss));
          }
        } else if (scored.fault == PracticeRound.AS_ASKED && scored.mode == StatsStore.STAFF_PAIR && practice.curPair != null) {
          if (practice.promptTries >= 2) {
            String hook = StaffCoach.pairHook(getResources(), practice.curPair.lowMidi, practice.curPair.highMidi);
            log("staff pair auto-rescue after " + practice.promptTries + " misses: " + hook);
            studio.guideCaution(hook);
            studio.revealHint();
          } else {
            studio.guideCaution(StaffCoach.pairMissCue(getResources(), scored.press.pairPlayedNotes, practice.curPair, practice.lastOctaveMiss));
          }
        }
      }
      if (scored.fault == PracticeRound.AS_ASKED && practice.promptTries >= 2
          && (scored.mode == StatsStore.STAFF || scored.mode == StatsStore.STAFF_BASS)) {
        say(StaffCoach.hook(getResources(), practice.curMidi, practice.curBass), false);
      } else if (scored.fault == PracticeRound.AS_ASKED && practice.promptTries >= 2
          && scored.mode == StatsStore.STAFF_PAIR && practice.curPair != null
          && scored.feedback != PracticeRound.FeedbackKind.STAFF_PAIR_ONE_KEY
          && scored.feedback != PracticeRound.FeedbackKind.STAFF_PAIR_APART) {
        say(StaffCoach.pairHook(getResources(), practice.curPair.lowMidi, practice.curPair.highMidi), false);
      }
      if (scored.feedback == PracticeRound.FeedbackKind.HOLD_LIFTED) showCard();
      // Re-speak the active prompt after a wrong key so an eyes-on-keys player can recover if they misheard it.
      if (scored.fault == PracticeRound.AS_ASKED) {
        if (!mixedReview && runs) speakAfterSlip(); else speakAgain();
      }
      return;
    }

    voice.played();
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
    if (cheer == null && scored.feedback == PracticeRound.FeedbackKind.RUN_EVEN && scored.press.even >= 0) {
      cheer = getString(R.string.card_run_steady, scored.press.even);
    }
    if (scored.mode == StatsStore.STAFF || scored.mode == StatsStore.STAFF_BASS) {
      boolean isBass = scored.mode == StatsStore.STAFF_BASS;
      int newStage = staffStage(isBass);
      int wasStage = isBass ? roundStaffStageBass : roundStaffStageTreble;
      if (newStage > wasStage) {
        if (isBass) roundStaffStageBass = newStage; else roundStaffStageTreble = newStage;
        String unlocked = StaffCoach.unlockCheer(getResources(), isBass, newStage, staffLow);
        log("staff progressive stage unlocked (" + (isBass ? "bass" : "treble") + "): " + newStage + "/3");
        cheer = unlocked;
        say(unlocked, true);
        if (soundOn) afterAnswer(() -> studioHost.milestoneChime(PracticeRound.AWARD_LEVEL_UP), 100L);
      }
    } else if (scored.mode == StatsStore.STAFF_PAIR) {
      int newStage = staffPairStage();
      if (newStage > roundStaffStagePairs) {
        roundStaffStagePairs = newStage;
        String unlocked = StaffCoach.pairUnlockCheer(getResources(), newStage);
        log("staff pairs progressive stage unlocked: " + newStage + "/3");
        cheer = unlocked;
        say(unlocked, true);
        if (soundOn) afterAnswer(() -> studioHost.milestoneChime(PracticeRound.AWARD_LEVEL_UP), 100L);
      }
    }
    String awardLog = scored.awardLogLine(soundOn);
    if (awardLog != null) {
      // Written down so what an award does to the answer after it can be measured against the practice file.
      log(awardLog);
    }
    if (studio != null) {
      studio.guideCoach(round.momentum, Progress.MOMENTUM_MAX, cheer);
      if (scored.feedback == PracticeRound.FeedbackKind.RUN_UNEVEN) {
        studio.guideCaution(runUnevenCue(scored.press));
      }
    }
    pop(scored.celebrate ? 1.3f : 1.14f);
    if (scored.celebrate) celebrate();
    if (scored.award >= 0 && soundOn) {
      final int chimeKind = scored.award;
      afterAnswer(() -> studioHost.milestoneChime(chimeKind), 100L);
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
    boolean curStaff = s.mode == StatsStore.STAFF || s.mode == StatsStore.STAFF_BASS || s.mode == StatsStore.STAFF_PAIR;
    boolean curPairs = s.mode == StatsStore.STAFF_PAIR;
    if (curPairs && !s.ok && practice.curPair != null && s.fault == PracticeRound.AS_ASKED
        && s.feedback != PracticeRound.FeedbackKind.STAFF_PAIR_ONE_KEY
        && s.feedback != PracticeRound.FeedbackKind.STAFF_PAIR_APART) {
      return StaffCoach.pairMissCue(getResources(), p.pairPlayedNotes, practice.curPair, practice.lastOctaveMiss);
    }
    if (curPairs && !s.ok && practice.lastOctaveMiss) return getString(R.string.staff_pairs_octave_miss, practice.lastPairPlayed);
    if (curStaff && !s.ok && practice.lastOctaveMiss) return getString(R.string.staff_octave_miss, shownNote);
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
        if (curStaff) return getString(curPairs ? R.string.staff_pairs_wrong : R.string.staff_wrong, curPairs ? practice.lastPairPlayed : shownNote);
        return getString(R.string.feedback_wrong_letters, shownNote, shownCur);
      case WRONG_BOTH:
        return getString(R.string.feedback_wrong_both, shownNote, shownCur, s.askedFinger);
      case WRONG_RUN:
        return getString(R.string.feedback_run_wrong, shownNote, p.runExpected, shownCur);
      case WRONG_FINGER:
        if (curStaff) return getString(curPairs ? R.string.staff_pairs_wrong : R.string.staff_wrong, curPairs ? practice.lastPairPlayed : shownNote);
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
        int[] fingers = practice.run.getWay().finger;
        return getString(R.string.feedback_run_uneven, p.even, fingers[p.slowGap], fingers[p.slowGap + 1]);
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

  /** Short live coaching cue shown on the card at the keys right after an uneven run. */
  private String runUnevenCue(PracticeRound.Press p) {
    int[] fingers = practice.run.getWay().finger;
    boolean hasGap = p.slowGap >= 0 && p.slowGap + 1 < fingers.length;
    int expectedRunMs = practice.run.getWay() == RunJudge.Way.TURN
        ? practice.runPaceMs * (RunJudge.Way.TURN.getKeys() - 1) / (RunJudge.Way.WHOLE.getKeys() - 1)
        : practice.runPaceMs;
    boolean hurried = expectedRunMs > 0 && p.runMs > 0 && p.runMs < expectedRunMs * 85 / 100;
    if (hurried) {
      return hasGap ? getString(R.string.card_run_uneven_slower_at, fingers[p.slowGap], fingers[p.slowGap + 1])
          : getString(R.string.card_run_uneven_slower);
    }
    return hasGap ? getString(R.string.card_run_uneven_at, fingers[p.slowGap], fingers[p.slowGap + 1])
        : getString(R.string.card_run_uneven);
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
    String key = lastRoundPrefKey();
    int last = prefs.getInt(key, 0);
    // A round cut short after a few keys isn't a fair benchmark for the next one.
    if (round.done >= Math.min(10, activeLength() <= 0 ? 10 : activeLength())) prefs.edit().putInt(key, avg).apply();

    ((TextView) findViewById(R.id.tvSummaryAvg)).setText(Ui.seconds(avg));
    ((TextView) findViewById(R.id.tvSummaryAvg)).setTextColor(Ui.tierColor(this, Progress.paced(avg, mixedReview ? StatsStore.FINGER : mode())));
    ((TextView) findViewById(R.id.tvSummaryCount)).setText(getResources().getQuantityString(!mixedReview && runs ? R.plurals.round_count_runs : R.plurals.round_count, round.done, round.done));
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
      int best = prefs.getInt(sprintBestKey(), round.done);
      summaryRow(rows, 95, R.string.summary_sprint_best, sprintNewBest
          ? getString(R.string.sprint_new_best)
          : getString(R.string.summary_sprint_best_value, best));
    }
    if (mixedReview) {
      String drills = mixedDrillsSummary();
      if (!drills.isEmpty()) summaryRow(rows, 88, R.string.summary_mixed_drills, drills);
    }
    if (round.weekAvgAtStart > 0) {
      int d = round.weekAvgAtStart - avg;
      summaryRow(rows, 50, R.string.summary_week, Math.abs(d) < 50 ? Ui.seconds(round.weekAvgAtStart)
          : getString(d > 0 ? R.string.summary_week_faster : R.string.summary_week_slower, Ui.seconds(round.weekAvgAtStart), Ui.seconds(Math.abs(d))));
    }
    if (pathDone != null) summaryRow(rows, 99, R.string.path_title, pathDone);
    if (roundResult != null && roundResult.alone >= 0) summaryRow(rows, 87, R.string.summary_alone, getString(R.string.summary_alone_value, roundResult.alone, round.done));
    summaryRow(rows, 90, R.string.summary_accuracy, getString(R.string.percent, round.accuracy()));
    // Whether they stood as right or were asked for again, they were the right key played not as asked.
    int otherHand = round.wrongHand + round.againHand, otherFinger = round.wrongFinger + round.againFinger;
    if (otherHand > 0) {
      summaryRow(rows, 85, R.string.summary_wrong_hand, getResources().getQuantityString(R.plurals.summary_wrong_hand_value, otherHand, otherHand));
    }
    if (otherFinger > 0) {
      summaryRow(rows, 84, R.string.summary_wrong_finger, getResources().getQuantityString(R.plurals.summary_wrong_finger_value, otherFinger, otherFinger));
    }
    if (!mixedReview && holdPlay) {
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
      int pause = round.dominantRunGap();
      String tip = typicalEven >= Progress.EVEN_GOOD ? getString(R.string.summary_runs_tip_steady)
          : pause >= 0 ? getString(R.string.summary_runs_tip_pause, RunJudge.Way.WHOLE.finger[pause], RunJudge.Way.WHOLE.finger[pause + 1])
          : getString(R.string.summary_runs_tip_uneven);
      summaryRow(rows, 78, R.string.summary_runs_tip, tip);
    }
    // Modes with rows of their own drop the fastest key (and Runs the slowest too) to keep the card the same height.
    boolean spread = fastest >= 0 && fastest != slowest && typicalEven < 0;
    String[] keyNames = mixedReview ? MIXED_KEY_DISPLAY : blackKeys ? StatsStore.BLACK_DISPLAY : WHITE;
    if (spread && typicalGap < 0) {
      summaryRow(rows, 40, R.string.summary_fastest, getString(R.string.summary_key_time, keyNames[fastest], Ui.seconds(round.keyAverage(fastest))));
    }
    if (spread) {
      summaryRow(rows, 70, R.string.summary_work_on, getString(R.string.summary_key_time, keyNames[slowest], Ui.seconds(round.keyAverage(slowest))));
    }
    if (!round.levelUps.isEmpty()) summaryRow(rows, 30, R.string.summary_levels, String.join(", ", round.levelUps));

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

  /** What run is asked for: the hand, and which way it goes or that it is only the turn. */
  int runName() {
    boolean right = practice.curRight;
    return practice.run.getWay() == RunJudge.Way.TURN ? (right ? R.string.run_right_turn : R.string.run_left_turn)
        : right ? R.string.run_right : R.string.run_left;
  }

  /** While a run is under way the feedback line shows its notes, with the ones already played picked out. */
  private void showRunProgress() {
    boolean curRight = practice.curRight;
    int dir = curRight ? 1 : -1, start = PracticeRound.idxOf(practice.curNote);
    android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
    int[] offsets = practice.run.getWay().offset;
    for (int i = 0; i < offsets.length; i++) {
      if (i > 0) sb.append("  ");
      int from = sb.length();
      sb.append(WHITE[Math.floorMod(start + dir * offsets[i], 7)]);
      if (i < practice.run.getStep()) {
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
      statsWriter.submit(() -> { }).get(800, TimeUnit.MILLISECONDS);
    } catch (Exception e) {
      log("stats still being saved when the app left view: " + e);
    }
  }

  // ---------------------------------------------------------------- Progress

  private void updateStats() {
    updateDaily(System.currentTimeMillis());
    refreshMixedAvailability();
    // The Progress screen is rebuilt when it is opened, so there is no need to redraw it on every press.
    if (pageProgress.getVisibility() == View.VISIBLE) renderProgress();
  }

  private void renderProgress() { progressPage.render(); }

  private String modeLabel(int mode) { return ProgressPage.modeLabel(this, mode); }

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

  static void log(String line) { DiagLog.log("app", line); }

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
    sb.append("Practice: ").append(mixedReview ? "mixed" : StatsStore.modeWord(mode())).append(", ").append(history.size()).append(" presses saved, round ")
        .append(practice.running ? "running" : "not running").append(", finger recorder ").append(hands.getRunning() ? "on" : "off");
    File recording = hands.recording();
    if (recording != null) sb.append(", recording at checkpoint ").append(recording.length() / 1024).append(" KB");
    if (studio != null) sb.append("\nSpatial studio: ").append(studio.summary());
    sb.append("\n---- oldest first, newest last ----\n");
    return sb.toString();
  }

  @Override public DiagnosticReport diagnosticReport() {
    return new DiagnosticReport(diagnosticHeader(), DiagLog.shared(), new ArrayList<>(history), hands.recordingForExport());
  }

  private static String yes(boolean b) { return b ? "yes" : "no"; }

  void showHandsButton() {
    if (btnHands != null) btnHands.setText(hands.getRunning() ? R.string.hands_stop : R.string.hands_start);
    // A wrong hand is said aloud when key sounds or spoken prompts are on.
    if (hands.getRunning() && (soundOn || voiceOn)) voice.prepare();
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
    if (soundOn) studioHost.handNudge(60, note);
    voice.tell(getString(words), false);
    // That cut off the next prompt if it was being read out; it follows on.
    speakAgain();
    log(what + " on note " + note + ", said aloud");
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
    studioHost.panelNeeded("to confirm deleting the history");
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
          updateDaily(System.currentTimeMillis());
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
      if (MainActivity.this.practice.running && (staffNotes || mixedReview)) stop();
      staffFingers = on; save("staffFingers", on);
      log("finger numbers on staff notes switched " + (on ? "on" : "off"));
      if (staffNotes || mixedReview) { applyMode(); showCard(); setIdleHint(); }
    });
    addSwitch(inf, practice, R.string.pref_staff_landmarks, R.string.pref_staff_landmarks_summary, staffLandmarks, on -> {
      staffLandmarks = on; save("staffLandmarks", on);
      log("staff landmark lines switched " + (on ? "on" : "off"));
      if (badge != null) badge.setStaffLandmarks(on);
      if (melody != null) melody.setStaffLandmarks(on);
      if (studio != null) studio.updateCue();
    });
    addSwitch(inf, practice, R.string.pref_staff_all_notes, R.string.pref_staff_all_notes_summary, staffAllNotes, on -> {
      staffAllNotes = on; save("staffAllNotes", on);
      log("staff full range from start switched " + (on ? "on" : "off"));
      if (staffNotes || mixedReview) showCard();
      if (studio != null) studio.updateCue();
    });
    addSwitch(inf, practice, R.string.pref_labels, R.string.pref_labels_summary, showLabels, on -> {
      showLabels = on; save("showLabels", on); piano.setShowLabels(on);
      if (studio != null) studio.setLabelsVisible(on);
    });
    if (studio != null) {
      addSwitch(inf, practice, R.string.pref_auto_enter, R.string.pref_auto_enter_summary, studioHost.autoEnter(), on -> {
        save("autoEnterStudio", on);
      });
      addSwitch(inf, practice, R.string.pref_console, R.string.pref_console_summary, studioHost.console(), on -> {
        save("spatialConsole", on);
        studio.consoleChanged();
      });
      rememberKeysSwitch = addSwitch(inf, practice, R.string.pref_remember_keys, R.string.pref_remember_keys_summary, studioHost.rememberKeys(), on -> {
        save("rememberKeys", on);
        studio.rememberKeysChanged(on);
      });
      headLeanSwitch = addSwitch(inf, practice, R.string.pref_head_lean, R.string.pref_head_lean_summary, studioHost.headLean(), on -> {
        save("headLean", on);
        studio.headLeanChanged(on);
      });
      addSwitch(inf, practice, R.string.pref_mastery_glow, R.string.pref_mastery_glow_summary, studioHost.masteryGlow(), on -> {
        save("masteryGlow", on);
        studio.masteryGlowChanged();
      });
      addSwitch(inf, practice, R.string.pref_lake, R.string.pref_lake_summary, studioHost.lake(), on -> {
        studioHost.lake(on);
        studio.lakeChanged();
      });
    }
    shapeGroup(practice);

    LinearLayout feedback = findViewById(R.id.groupFeedback);
    addSwitch(inf, feedback, R.string.pref_sound, R.string.pref_sound_summary, soundOn, on -> {
      soundOn = on; save("soundOn", on);
      openSound();
    });
    addSwitch(inf, feedback, R.string.pref_midi_sound, R.string.pref_midi_sound_summary, midiSoundOn, on -> {
      midiSoundOn = on; save("midiSoundOn", on);
      openSound();
      if (on) {
        if (midiSustainDown) audio.sustain(true);
      } else {
        audio.sustain(false);
      }
      log("MIDI keyboard app piano switched " + (on ? "on" : "off"));
    });
    if (studio != null) {
      addChoice(inf, feedback, R.string.pref_metronome, R.string.pref_metronome_summary,
          getResources().getStringArray(R.array.metronome_options), metronome, i -> {
            metronome = i;
            prefs.edit().putInt("songMetronome", i).apply();
          });
    }
    voiceChoices = addChoice(inf, feedback, R.string.pref_voice, R.string.pref_voice_summary,
        getResources().getStringArray(R.array.voice_options), voiceWhen(), this::setVoiceWhen);
    addChoice(inf, feedback, R.string.pref_speaker, R.string.pref_speaker_summary, getResources().getStringArray(R.array.speaker_options),
        voice.getSpeaker().equals(RecordedWords.MALE) ? 1 : 0, this::setSpeaker);
    addSwitch(inf, feedback, R.string.pref_haptics, R.string.pref_haptics_summary, hapticsOn, on -> {
      hapticsOn = on; save("hapticsOn", on);
      if (on) buzz(true);
    });
    humPitchSwitch = addSwitch(inf, feedback, R.string.pref_hum_pitch, R.string.pref_hum_pitch_summary,
        humPitch != null && humPitch.getEnabled(), on -> {
          if (humPitch != null) humPitch.setEnabled(on);
        });
    View timingRow = inf.inflate(R.layout.row_timing, feedback, false);
    feedback.addView(timingRow);
    tvTimingSummary = timingRow.findViewById(R.id.tvTimingSummary);
    tvAudioRouteWarn = timingRow.findViewById(R.id.tvAudioRouteWarn);
    btnTimingReset = timingRow.findViewById(R.id.btnTimingReset);
    timingRow.findViewById(R.id.btnTimingCalibrate).setOnClickListener(v -> openTimingCalibration());
    timingRow.findViewById(R.id.btnTimingMinus).setOnClickListener(v -> setTimingOffset(TimingCalibration.nudge(timingOffsetMs, -1), false));
    timingRow.findViewById(R.id.btnTimingPlus).setOnClickListener(v -> setTimingOffset(TimingCalibration.nudge(timingOffsetMs, 1), false));
    btnTimingReset.setOnClickListener(v -> setTimingOffset(0, false));
    showTimingOffset();
    refreshAudioRoute();
    shapeGroup(feedback);

    LinearLayout keyboard = findViewById(R.id.groupKeyboard);
    View midiRow = inf.inflate(R.layout.row_midi, keyboard, false);
    keyboard.addView(midiRow);
    keyboardRange = new KeyboardRangeUi(this, midiRow);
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
      addSwitch(inf, diagGroup, R.string.pref_device_questions, R.string.pref_device_questions_summary, studioHost.deviceQuestions(), on -> {
        save(DeviceQuestions.PREF_ENABLED, on);
        studio.deviceQuestionsChanged(on);
      });
    }
    shapeGroup(diagGroup);

    String version = "";
    try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) {}
    ((TextView) findViewById(R.id.tvVersion)).setText(getString(R.string.version_line, version));
  }

  private static String formatSignedMs(int ms) {
    return ms > 0 ? "+" + ms + " ms" : ms + " ms";
  }

  private void showTimingOffset() {
    if (tvTimingSummary == null) return;
    if (timingOffsetMs == 0) {
      tvTimingSummary.setText(R.string.timing_summary_off);
    } else if (timingOffsetMs > 0) {
      tvTimingSummary.setText(getString(R.string.timing_summary_late, timingOffsetMs));
    } else {
      tvTimingSummary.setText(getString(R.string.timing_summary_early, -timingOffsetMs));
    }
    if (btnTimingReset != null) btnTimingReset.setEnabled(timingOffsetMs != 0);
  }

  private void setTimingOffset(int ms, boolean fromCalibration) {
    int clamped = TimingCalibration.clamp(ms);
    timingOffsetMs = clamped;
    prefs.edit().putInt(TimingCalibration.PREF_KEY, clamped).apply();
    showTimingOffset();
    if (!fromCalibration) {
      DiagLog.log("audio", clamped == 0 ? "timing offset reset to 0 ms" : "timing offset set to " + formatSignedMs(clamped));
    }
  }

  void refreshAudioRoute() {
    AudioRoute.Snapshot route = AudioRoute.inspect(this);
    if (!route.getSummary().equals(audioRouteLogged)) {
      audioRouteLogged = route.getSummary();
      DiagLog.log("audio", route.getSummary());
    }
    if (tvAudioRouteWarn == null) return;
    if (route.getBluetoothActive()) {
      String label = route.getBluetoothLabel();
      tvAudioRouteWarn.setText(label.isEmpty()
          ? getString(R.string.timing_bt_warn)
          : getString(R.string.timing_bt_warn_named, label));
      tvAudioRouteWarn.setVisibility(View.VISIBLE);
    } else {
      tvAudioRouteWarn.setVisibility(View.GONE);
    }
  }

  private void openTimingCalibration() {
    cancelTimingCalibration(true);
    View content = getLayoutInflater().inflate(R.layout.dialog_timing_calibration, null);
    TextView tvHint = content.findViewById(R.id.tvCalibHint);
    tvCalibStatus = content.findViewById(R.id.tvCalibStatus);
    btnCalibTap = content.findViewById(R.id.btnCalibTap);
    tvHint.setText(soundOn ? R.string.timing_calib_hint : R.string.timing_calib_sound_off);
    tvCalibStatus.setText(R.string.timing_calib_ready);
    btnCalibTap.setText(R.string.timing_calib_start);
    calibResult = null;

    androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
        .setTitle(R.string.timing_calib_title)
        .setView(content)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.timing_calib_apply, null)
        .create();
    calibDialog = dialog;
    dialog.setOnDismissListener(d -> cancelTimingCalibration(false));
    dialog.show();
    btnCalibApply = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE);
    if (btnCalibApply != null) {
      btnCalibApply.setEnabled(false);
      btnCalibApply.setOnClickListener(v -> {
        TimingCalibration.Result res = calibResult;
        if (res != null && res.getSteady()) {
          setTimingOffset(res.getOffsetMs(), true);
          DiagLog.log("audio", "timing offset calibrated to " + formatSignedMs(res.getOffsetMs())
              + " (±" + res.getSpreadMs() + " ms spread across " + res.getSamples() + " taps)");
          dialog.dismiss();
        }
      });
    }
    btnCalibTap.setOnClickListener(v -> {
      if (calibSession != null) onCalibrationTap(SystemClock.elapsedRealtime());
      else startTimingCalibrationPass();
    });
  }

  private void startTimingCalibrationPass() {
    ui.removeCallbacksAndMessages(calibToken);
    calibResult = null;
    if (btnCalibApply != null) btnCalibApply.setEnabled(false);
    long now = SystemClock.elapsedRealtime();
    long up = SystemClock.uptimeMillis();
    long firstBeat = now + TimingCalibration.LEAD_MS;
    TimingCalibration.Session session = new TimingCalibration.Session(firstBeat);
    calibSession = session;
    if (btnCalibTap != null) btnCalibTap.setText(R.string.timing_calib_tap);
    if (tvCalibStatus != null) {
      tvCalibStatus.setText(getString(R.string.timing_calib_warmup, 1, TimingCalibration.WARMUP_BEATS));
    }
    for (int b = 0; b < TimingCalibration.TOTAL_BEATS; b++) {
      final int beat = b;
      long delay = TimingCalibration.beatAt(firstBeat, beat) - now;
      ui.postAtTime(() -> {
        if (calibSession != session) return;
        if (soundOn) audio.woodblock(beat % 4 == 0 ? 84 : 76);
        if (tvCalibStatus != null) {
          if (beat < TimingCalibration.WARMUP_BEATS) {
            tvCalibStatus.setText(getString(R.string.timing_calib_warmup, beat + 1, TimingCalibration.WARMUP_BEATS));
          } else {
            tvCalibStatus.setText(getString(R.string.timing_calib_progress, session.getMeasuredCount(), session.getTargetCount()));
          }
        }
      }, calibToken, up + delay);
    }
    long finishDelay = TimingCalibration.beatAt(firstBeat, TimingCalibration.TOTAL_BEATS) - now;
    ui.postAtTime(() -> finishTimingCalibrationPass(session), calibToken, up + finishDelay);
  }

  private void onCalibrationTap(long at) {
    TimingCalibration.Session session = calibSession;
    if (session == null) return;
    Integer beat = session.recordTap(at);
    if (beat != null && beat >= 0 && tvCalibStatus != null) {
      tvCalibStatus.setText(getString(R.string.timing_calib_progress, session.getMeasuredCount(), session.getTargetCount()));
    }
  }

  private void finishTimingCalibrationPass(TimingCalibration.Session session) {
    if (calibSession != session) return;
    calibSession = null;
    TimingCalibration.Result res = session.finish();
    calibResult = res;
    if (btnCalibTap != null) btnCalibTap.setText(R.string.timing_calib_retry);
    if (res == null) {
      if (tvCalibStatus != null) {
        tvCalibStatus.setText(getString(R.string.timing_calib_too_few, session.getMeasuredCount()));
      }
      if (btnCalibApply != null) btnCalibApply.setEnabled(false);
    } else if (!res.getSteady()) {
      if (tvCalibStatus != null) {
        tvCalibStatus.setText(getString(R.string.timing_calib_unsteady, formatSignedMs(res.getOffsetMs()), res.getSpreadMs()));
      }
      if (btnCalibApply != null) btnCalibApply.setEnabled(false);
    } else {
      if (tvCalibStatus != null) {
        tvCalibStatus.setText(getString(R.string.timing_calib_done, formatSignedMs(res.getOffsetMs()), res.getSpreadMs(), res.getSamples()));
      }
      if (btnCalibApply != null) btnCalibApply.setEnabled(true);
    }
  }

  private void cancelTimingCalibration(boolean dismissDialog) {
    ui.removeCallbacksAndMessages(calibToken);
    calibSession = null;
    calibResult = null;
    if (dismissDialog && calibDialog != null && calibDialog.isShowing()) {
      androidx.appcompat.app.AlertDialog d = calibDialog;
      calibDialog = null;
      d.dismiss();
    } else if (!dismissDialog) {
      calibDialog = null;
      tvCalibStatus = null;
      btnCalibTap = null;
      btnCalibApply = null;
    }
  }

  static int indexOf(int[] values, int value, int fallback) {
    for (int i = 0; i < values.length; i++) if (values[i] == value) return i;
    return fallback;
  }

  private void save(String key, boolean value) { prefs.edit().putBoolean(key, value).apply(); }

  // ---------------------------------------------------------------- Voice

  static final int VOICE_NOW = 0, VOICE_LATE = 1, VOICE_OFF = 2;

  /** When the prompts are read out, as the choice in Settings and on the console has it. */
  int voiceWhen() { return !voiceOn ? VOICE_OFF : voiceLate ? VOICE_LATE : VOICE_NOW; }

  void setVoiceWhen(int when) {
    voiceOn = when != VOICE_OFF;
    voiceLate = when == VOICE_LATE;
    prefs.edit().putBoolean("voiceOn", voiceOn).putBoolean("voiceLate", voiceLate).apply();
    log("voice: " + new String[]{"reads each prompt out at once", "waits to see whether it is needed", "off"}[when]);
    openSound();
    hearVoice();
    showPath();
  }

  private void setSpeaker(int which) {
    prefs.edit().putBoolean("voiceMale", which == 1).apply();
    voice.setSpeaker(which == 1 ? RecordedWords.MALE : RecordedWords.FEMALE);
    log("voice: the " + voice.getSpeaker() + " one from here on");
    hearVoice();
  }

  /** What the voice sounds like is heard at once, whatever it will wait for. */
  private void hearVoice() {
    voice.quiet();
    if (voiceOn) voice.again(spokenPrompt(), false);
  }

  /** The sound of the app runs as long as there is anything to hear of it. */
  private void openSound() {
    if (soundOn || midiSoundOn || voiceOn) audio.start(this); else audio.stop();
  }

  /** The prompt is still to be played: it is read out again, unless it is just making way for the next. */
  private void speakAgain() { speakAgain(0); }

  private void speakAgain(long rest) {
    if (voiceOn && practice.running && !practice.awaiting) voice.again(spokenPrompt(), voiceLate, rest);
  }

  /** A run went wrong: once the hand has come to rest it is told where to go back to, unless it has begun again already. */
  private void speakAfterSlip() {
    if (practice.run.getBack()) speakAgain(PromptVoice.REST_MS);
  }

  private SpokenPrompt spokenPrompt() {
    boolean pair = !mixedReview && staffNotes && staffPairs && practice.curPair != null;
    boolean both = !mixedReview && bothHands;
    boolean hold = !mixedReview && holdPlay && !practice.holdDown;
    // A run begins with the thumb. Where it is only the turn, it is told which finger does.
    boolean noFinger = promptNoFinger() || !mixedReview && runs && practice.run.getWay() == RunJudge.Way.WHOLE;
    // The voice names the hand, and the finger where one is asked for, but never a note on the staff: that is what is being read.
    return new SpokenPrompt(both ? 0 : pair || practice.curRight ? 1 : -1,
        pair && !noFinger ? practice.curPair.lowFinger : noFinger ? 0 : practice.curFinger,
        promptStaffNotes() ? "" : StatsStore.noteSpoken(practice.curNote),
        pair && !noFinger ? practice.curPair.highFinger : 0,
        hold ? StatsStore.noteSpoken(practice.holdNote) : "", hold ? practice.holdFinger : 0,
        !mixedReview && runs && practice.run.getBack());
  }

  @Override protected void onStart() {
    super.onStart();
    log("app in view");
    lookAtDay(true);
    IntentFilter turns = new IntentFilter(Intent.ACTION_DATE_CHANGED);
    turns.addAction(Intent.ACTION_TIME_CHANGED);
    turns.addAction(Intent.ACTION_TIMEZONE_CHANGED);
    ContextCompat.registerReceiver(this, dayTurns, turns, ContextCompat.RECEIVER_NOT_EXPORTED);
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
    openSound();
    refreshAudioRoute();
    if (humPitch != null) humPitch.onStart();
    updateFloatingPitchOverlay();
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
    unregisterReceiver(dayTurns);
    if (!closing) {
      updateLogCopy();
      statsBackup.onStop();
    }
    if (userSongsUi != null) userSongsUi.stopPreview();
    if (keyboardRange != null) keyboardRange.dismiss();
    if (humPitch != null) humPitch.onStop();
    if (pitchOverlay != null) pitchOverlay.setVisible(false);
    voice.quiet();
    if (rhythm != null && rhythm.getRunning()) stopRhythm();
    if (melody != null && melody.getRunning()) stopMelody();
    if (scale != null && scale.getRunning()) stopScale();
    cancelTimingCalibration(true);
    midiSustainDown = false;
    audio.stop();
    if (windowInfo != null) windowInfo.removeWindowLayoutInfoListener(onWindowLayout);
    android.hardware.SensorManager sensors = getSystemService(android.hardware.SensorManager.class);
    if (sensors != null) sensors.unregisterListener(hingeListener);
    // The angle isn't reported again until it changes, so don't carry an old reading into the next start.
    hingeBent = false;
    super.onStop();
    if (closing && written) endProcess();
  }

  /** The player has closed the app from the console: it goes as soon as what it has to write is written. */
  private boolean closing, written;
  /** When that was, for the next start, in ms since 1970. */
  private static final String CLOSED_AT = "closedAt";
  /** How long the writing is waited for, in ms. It mostly takes a fraction of a second. */
  static long closeWithin = 6000;

  boolean closing() { return closing; }

  void updateFloatingPitchOverlay() {
    if (pitchOverlay == null) return;
    boolean show = humPitch != null && humPitch.getEnabled() && !studioActive
        && getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED);
    pitchOverlay.setVisible(show);
  }

  /**
   * Closes the app for good: its task goes from Recents and its process ends, so that the next opening is a fresh start.
   * A full space has no close button of its own. The copies in the player's own files come first, as one that is cut
   * off is worse than an old one.
   */
  void closeApp() {
    if (closing || isFinishing()) return;
    closing = true;
    log("closing, asked for on the console");
    prefs.edit().putLong(CLOSED_AT, System.currentTimeMillis()).apply();
    if (studio != null) studio.closing();
    updateLogCopy();
    statsBackup.update(false, StatsBackup.REPORT_NONE);
    long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(closeWithin);
    new Thread(() -> {
      boolean all = true;
      for (ExecutorService writer : new ExecutorService[]{statsWriter, io, statsCopies, logCopies}) {
        // Each does one thing after another, so what is added now is done once all before it is.
        try { writer.submit(() -> { }).get(Math.max(0, until - System.nanoTime()), TimeUnit.NANOSECONDS); } catch (Exception e) { all = false; }
      }
      final boolean done = all;
      ui.post(() -> {
        written = done;
        if (!done) log("still writing after " + closeWithin + " ms: the app closes, and its process is left to finish that");
        finishAndRemoveTask();
        // It had been left by other means meanwhile.
        if (done && !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) endProcess();
      });
    }, "closing").start();
  }

  /**
   * Out of view, with everything written. The process goes at once, as it does when an app is closed in Recents. Taking the
   * studio down piece by piece in the device's libraries first would be of no use to a process that ends, and on the
   * glasses that has never been done.
   */
  @android.annotation.SuppressLint("ApplySharedPref")
  private void endProcess() {
    for (String store : new String[]{"piano_reflex_prefs", "keys", "songs", "games"}) getSharedPreferences(store, MODE_PRIVATE).edit().commit();
    if (DiagLog.shared() != null) DiagLog.shared().flush();
    android.os.Process.killProcess(android.os.Process.myPid());
  }

  @Override protected void onDestroy() {
    if (pitchOverlay != null) pitchOverlay.detach();
    if (humPitch != null) humPitch.onDestroy();
    if (userSongsUi != null) userSongsUi.dispose();
    ui.removeCallbacksAndMessages(null);
    if (midi != null) midi.close();
    voice.close();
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
    long closedAt = prefs.getLong(CLOSED_AT, 0L);
    if (closedAt > 0) prefs.edit().remove(CLOSED_AT).apply();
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
      if (closedAt > 0 && exit.getTimestamp() >= closedAt) {
        // Whatever became of it after that, it was over because the player said so.
        log("the app was closed on the console last time, and ended " + (exit.getTimestamp() - closedAt) + " ms later: reason "
            + exit.getReason() + exitName(exit.getReason()));
        return;
      }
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
