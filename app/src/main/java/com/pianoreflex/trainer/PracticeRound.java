package com.pianoreflex.trainer;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * The live state machine of a practice drill: choosing the next prompt, interpreting key presses
 * (single keys, brushed neighbours, two-hand pairs, nine-note runs, and presses held for the glasses'
 * finger check), and scoring each answer against the player's history. It knows nothing of views,
 * strings, timers or audio; the activity drives it and displays what it reports.
 */
final class PracticeRound {
  static final String[] WHITE = {"C", "D", "E", "F", "G", "A", "B"};
  /** Sentinel key id when no first hand or run start key has been pressed yet. */
  static final int NO_KEY = Integer.MIN_VALUE;
  /** What the finger check can find against a right key. */
  static final int AS_ASKED = 0, WRONG_HAND = 1, WRONG_FINGER = 2;
  /** After this many right keys turned down on one prompt, the next is taken as played: by then it may be the glasses. */
  static final int TURN_DOWN_MAX = 3;
  /** Runs that hang in the turn: after this many whole ones comes one that is only the turn. */
  static final int TURN_AFTER = 2;
  /** How long a right key waits for the finger check before it is scored without it. */
  static final long HELD_MS = 800L;
  /** A wrong key this soon after another key is a neighbour brushed in passing, and no answer to anything. */
  static final long BRUSHED_MS = 200L;
  /** How long to wait after the first hand lands in Both hands before hinting for the other hand. */
  static final long OTHER_HAND_HINT_MS = 900L;
  /** Distinct milestone awards: -1 none, 0 momentum full, 1 personal best, 2 key level-up, 3 daily goal. */
  static final int AWARD_NONE = -1, AWARD_MOMENTUM = 0, AWARD_PERSONAL_BEST = 1, AWARD_LEVEL_UP = 2, AWARD_DAILY_GOAL = 3;
  /** The awards by their number, as they are named in the diagnostic log. */
  static final String[] AWARD_NAMES = {"momentum full", "personal best", "key level-up", "daily goal"};
  private static final int FAST_MS = Ui.FAST_MS;

  /** Snapshot of the drill settings the activity passes into each decision. */
  static final class Settings {
    final int mode, handFilter, roundLength, dailyGoal;
    final boolean weakSpots, repeatAsAsked;
    /** Staff notes only: whether a finger number is printed with the note, and then checked. */
    final boolean staffFingers;
    /** Staff notes only: two stacked white-key notes played together instead of one note at a time. */
    final boolean staffPairs;
    /** Staff notes only: single notes on the bass staff for the left hand, and whether they reach down to the C below it. */
    final boolean staffBass, staffLow;
    /** Interleaved Mixed review: each prompt delegates to one of the player's learned single-prompt drills. */
    final boolean mixed;
    /** Staff notes progressive range stage (1 = 5 anchor notes, 2 = one octave, 3 = full staff). */
    final int staffStage;

    Settings(int mode, int handFilter, int roundLength, int dailyGoal, boolean weakSpots, boolean repeatAsAsked) {
      this(mode, handFilter, roundLength, dailyGoal, weakSpots, repeatAsAsked, false, false);
    }

    Settings(int mode, int handFilter, int roundLength, int dailyGoal, boolean weakSpots, boolean repeatAsAsked, boolean staffFingers) {
      this(mode, handFilter, roundLength, dailyGoal, weakSpots, repeatAsAsked, staffFingers, false);
    }

    Settings(int mode, int handFilter, int roundLength, int dailyGoal, boolean weakSpots, boolean repeatAsAsked, boolean staffFingers, boolean staffPairs) {
      this(mode, handFilter, roundLength, dailyGoal, weakSpots, repeatAsAsked, staffFingers, staffPairs, false, false, false);
    }

    Settings(int mode, int handFilter, int roundLength, int dailyGoal, boolean weakSpots, boolean repeatAsAsked, boolean staffFingers,
        boolean staffPairs, boolean staffBass, boolean staffLow) {
      this(mode, handFilter, roundLength, dailyGoal, weakSpots, repeatAsAsked, staffFingers, staffPairs, staffBass, staffLow, false);
    }

    Settings(int mode, int handFilter, int roundLength, int dailyGoal, boolean weakSpots, boolean repeatAsAsked, boolean staffFingers,
        boolean staffPairs, boolean staffBass, boolean staffLow, boolean mixed) {
      this(mode, handFilter, roundLength, dailyGoal, weakSpots, repeatAsAsked, staffFingers, staffPairs, staffBass, staffLow, mixed, StaffCoach.STAGE_FULL);
    }

    Settings(int mode, int handFilter, int roundLength, int dailyGoal, boolean weakSpots, boolean repeatAsAsked, boolean staffFingers,
        boolean staffPairs, boolean staffBass, boolean staffLow, boolean mixed, int staffStage) {
      this.staffFingers = staffFingers;
      this.staffPairs = staffPairs && !staffBass;
      this.staffBass = staffBass;
      this.staffLow = staffLow;
      this.mixed = mixed;
      this.staffStage = Math.max(StaffCoach.STAGE_ANCHOR, Math.min(StaffCoach.STAGE_FULL, staffStage));
      this.mode = mode;
      this.handFilter = handFilter;
      this.roundLength = roundLength;
      this.dailyGoal = dailyGoal;
      this.weakSpots = weakSpots;
      this.repeatAsAsked = repeatAsAsked;
    }

    boolean lettersOnly() { return mode == StatsStore.LETTERS; }
    boolean bothHands() { return mode == StatsStore.BOTH; }
    boolean runs() { return mode == StatsStore.RUNS; }
    boolean blackKeys() { return mode == StatsStore.BLACK; }
    boolean hold() { return mode == StatsStore.HOLD; }
    boolean staff() { return mode == StatsStore.STAFF; }
    boolean staffPairs() { return staff() && staffPairs; }
    boolean staffBass() { return staff() && staffBass; }
    int historyMode() { return staffPairs() ? StatsStore.STAFF_PAIR : staffBass() ? StatsStore.STAFF_BASS : mode; }
    boolean noFinger() { return PracticeRound.noFinger(mode) || (staff() && !staffFingers); }
  }

  /** The prompt just chosen to show next. */
  static final class PromptChosen {
    final boolean right;
    final int finger;
    final String note;
    /** Underlying {@link StatsStore} mode for this prompt (e.g. LETTERS, FINGER, BLACK, STAFF, STAFF_BASS). */
    final int mode;
    /** Diagnostic line for adaptive prompt choice during a running round, or null. */
    final String logLine;

    PromptChosen(boolean right, int finger, String note, String logLine) {
      this(right, finger, note, -1, logLine);
    }

    PromptChosen(boolean right, int finger, String note, int mode, String logLine) {
      this.right = right;
      this.finger = finger;
      this.note = note;
      this.mode = mode;
      this.logLine = logLine;
    }
  }

  /** What a MIDI press during a running round tells the hand tracker and whether scoring waits for its verdict. */
  static final class FingerCheckPlan {
    final String handCode, askedNote, logLine;
    final int recordedFinger, askedFinger, number;
    final boolean checkHand, askedRight, rightKey, checked, wait;

    FingerCheckPlan(String handCode, int recordedFinger, String askedNote, boolean checkHand, boolean askedRight,
        int askedFinger, boolean rightKey, boolean checked, boolean wait, int number, String logLine) {
      this.handCode = handCode;
      this.recordedFinger = recordedFinger;
      this.askedNote = askedNote;
      this.checkHand = checkHand;
      this.askedRight = askedRight;
      this.askedFinger = askedFinger;
      this.rightKey = rightKey;
      this.checked = checked;
      this.wait = wait;
      this.number = number;
      this.logLine = logLine;
    }
  }

  /** A key press of a round as it was when the key went down, so that it can be scored a moment later. */
  static final class Press {
    final String note, runExpected;
    final int keyId, midiNote, targetMidi, playedMidi, velocity, el, gap, runMs, even, slowGap, number, pairSecondMidi;
    final boolean ok, leftLed, holdLift;
    final long at;
    final StaffPairJudge.Verdict pairVerdict;
    final int[] pairPlayedNotes;

    Press(String note, int keyId, int midiNote, boolean ok, int el, int gap, int runMs, int even, int slowGap,
        boolean leftLed, String runExpected, long at, int number) {
      this(note, keyId, midiNote, -1, midiNote, 0, ok, el, gap, runMs, even, slowGap, leftLed, runExpected, at, number, false, null, null, -1);
    }

    Press(String note, int keyId, int midiNote, int targetMidi, int playedMidi, int velocity, boolean ok, int el, int gap, int runMs, int even, int slowGap,
        boolean leftLed, String runExpected, long at, int number, boolean holdLift) {
      this(note, keyId, midiNote, targetMidi, playedMidi, velocity, ok, el, gap, runMs, even, slowGap, leftLed, runExpected, at, number, holdLift, null, null, -1);
    }

    Press(String note, int keyId, int midiNote, int targetMidi, int playedMidi, int velocity, boolean ok, int el, int gap, int runMs, int even, int slowGap,
        boolean leftLed, String runExpected, long at, int number, boolean holdLift,
        StaffPairJudge.Verdict pairVerdict, int[] pairPlayedNotes, int pairSecondMidi) {
      this.note = note; this.keyId = keyId; this.midiNote = midiNote;
      this.targetMidi = targetMidi; this.playedMidi = playedMidi; this.velocity = velocity;
      this.ok = ok; this.el = el; this.gap = gap;
      this.runMs = runMs; this.even = even; this.slowGap = slowGap; this.leftLed = leftLed; this.runExpected = runExpected;
      this.at = at; this.number = number; this.holdLift = holdLift;
      this.pairVerdict = pairVerdict; this.pairPlayedNotes = pairPlayedNotes; this.pairSecondMidi = pairSecondMidi;
    }
  }

  /** What a key press turned out to be. */
  enum OutcomeKind {
    FREE_PLAY,
    IGNORED_AWAITING,
    BRUSHED,
    BOTH_FIRST_KEY,
    RUN_NO_ROOM_SCREEN,
    RUN_STEP,
    RUN_ADRIFT,
    PAIR_STEP,
    HOLD_ENGAGED,
    HOLD_NEED_ANCHOR,
    HOLD_LIFTED_BETWEEN,
    HELD,
    SCORED
  }

  /** Everything the activity needs to sound, flash, log and update after one key press. */
  static final class InputOutcome {
    final OutcomeKind kind;
    final String note;
    final int keyIndex, keyId, midiNote, pitch, semi;
    final boolean synth, playedBlack;
    final long eventAt;
    final boolean playNote, playMiss;
    final boolean flash, flashOk, flashStep, guideStrike;
    final boolean scheduleOtherHandHint, cancelOtherHandHint;
    final boolean answerGuide, answerOk, answerFast;
    final int answerMs;
    final boolean buzz, buzzOk;
    final String logLine;
    final Press press;
    final Scored scored;

    private InputOutcome(OutcomeKind kind, String note, int keyIndex, int keyId, int midiNote, int pitch, int semi,
        boolean synth, boolean playedBlack, long eventAt, boolean playNote, boolean playMiss,
        boolean flash, boolean flashOk, boolean flashStep, boolean guideStrike,
        boolean scheduleOtherHandHint, boolean cancelOtherHandHint,
        boolean answerGuide, boolean answerOk, boolean answerFast, int answerMs,
        boolean buzz, boolean buzzOk, String logLine, Press press, Scored scored) {
      this.kind = kind; this.note = note; this.keyIndex = keyIndex; this.keyId = keyId; this.midiNote = midiNote;
      this.pitch = pitch; this.semi = semi; this.synth = synth; this.playedBlack = playedBlack; this.eventAt = eventAt;
      this.playNote = playNote; this.playMiss = playMiss;
      this.flash = flash; this.flashOk = flashOk; this.flashStep = flashStep; this.guideStrike = guideStrike;
      this.scheduleOtherHandHint = scheduleOtherHandHint; this.cancelOtherHandHint = cancelOtherHandHint;
      this.answerGuide = answerGuide; this.answerOk = answerOk; this.answerFast = answerFast; this.answerMs = answerMs;
      this.buzz = buzz; this.buzzOk = buzzOk; this.logLine = logLine; this.press = press; this.scored = scored;
    }
  }

  /** Which feedback message the activity should format for a scored press. */
  enum FeedbackKind {
    AGAIN_HAND,
    AGAIN_FINGER,
    WRONG_LETTERS,
    WRONG_BOTH,
    WRONG_RUN,
    WRONG_FINGER,
    STAFF_PAIR_ONE_KEY,
    STAFF_PAIR_APART,
    HOLD_LIFTED,
    GOAL,
    LEVEL_UP,
    FIRST_LEVEL,
    BEST,
    RUN_EVEN,
    RUN_UNEVEN,
    HANDS_APART,
    TOGETHER,
    TOGETHER_DELTA,
    TOGETHER_FIRST,
    CORRECT_FIRST,
    FASTER,
    SLOWER,
    USUAL
  }

  /** Everything decided when a press is scored, for the activity to persist, display and schedule. */
  static final class Scored {
    final Press press;
    final int fault, mode, strikeMidi;
    final boolean ok;
    final String askedNote;
    final boolean askedRight;
    final int askedFinger;
    final Rep recorded;
    final FeedbackKind feedback;
    final boolean positive;
    final int newLevel;
    final int baselineDeltaMs;
    final int award;
    final boolean celebrate;
    final boolean heldConfirmedStrike;
    final int roundDone;
    final boolean roundOver;
    final long nextDelayMs;

    Scored(Press press, int fault, int mode, int strikeMidi, boolean ok, String askedNote, boolean askedRight,
        int askedFinger, Rep recorded, FeedbackKind feedback, boolean positive, int newLevel, int baselineDeltaMs,
        int award, boolean celebrate, boolean heldConfirmedStrike, int roundDone, boolean roundOver, long nextDelayMs) {
      this.press = press; this.fault = fault; this.mode = mode; this.strikeMidi = strikeMidi; this.ok = ok;
      this.askedNote = askedNote; this.askedRight = askedRight; this.askedFinger = askedFinger;
      this.recorded = recorded; this.feedback = feedback; this.positive = positive; this.newLevel = newLevel;
      this.baselineDeltaMs = baselineDeltaMs; this.award = award; this.celebrate = celebrate;
      this.heldConfirmedStrike = heldConfirmedStrike; this.roundDone = roundDone; this.roundOver = roundOver;
      this.nextDelayMs = nextDelayMs;
    }

    /** Diagnostic line for a milestone award, or null when no award played. */
    String awardLogLine(boolean soundOn) {
      if (award == AWARD_NONE) return null;
      return String.format(Locale.US, "award %s after prompt %d of the round: %s in %d ms, %s",
          AWARD_NAMES[award], roundDone, StatsStore.normalizeNote(askedNote), press.el,
          soundOn ? "chime played" : "sound off");
    }
  }

  /** Outcome of a finger-check verdict arriving from the hand tracker. */
  static final class FingerResult {
    /** Non-null when a held press matched this verdict and was scored now. */
    final Scored scored;
    final int fault;
    /** True when the held press was turned down and the same prompt stays up to be played again. */
    final boolean again;

    FingerResult(Scored scored, int fault, boolean again) {
      this.scored = scored;
      this.fault = fault;
      this.again = again;
    }
  }

  final RoundTally round;
  private final Random rng;

  boolean running = false;
  boolean awaiting = false;
  boolean curRight = true;
  int curFinger = 2;
  String curNote = "F";
  /** Staff notes: the one key the note on the staff stands for, or -1 in the other drills. */
  int curMidi = -1;
  /** Staff notes: whether the note asked for is written on the bass staff. */
  boolean curBass;
  /** Staff pairs: two stacked treble notes played together, and their release-based judge. */
  StaffPair curPair = StaffPairs.preview();
  final StaffPairJudge pairJudge = new StaffPairJudge();
  /** Staff notes: whether the last key was the right letter in the wrong octave, and how many of those this round. */
  boolean lastOctaveMiss;
  int octaveMisses, pairOneKeyMisses, pairApartMisses;
  String lastPairPlayed = "";
  private int pairHoldToken, pairExpectedVerdicts, pairReceivedVerdicts, pairPendingFault, pairFaultAskedFinger;
  long startMs = 0L;

  /** Hands together: the first key of the pair that is down, and when it landed. */
  int firstKey = NO_KEY;
  long firstAt = 0L;

  /** Runs: how far the one that is asked for has come. */
  final RunJudge run = new RunJudge();
  /** Runs: how long a whole one is to take, in ms, as the latest of the hand that is asked for show it. */
  int runPaceMs = LessonPath.RUN_CALM_MS;
  /** How many whole runs there have been in the round since one that was only the turn. */
  private int wholeRuns;

  /** A right key not scored yet: the glasses say which hand and finger played it a third of a second after the note. */
  Press held;
  /** Set while a note that is to wait for the finger check is being handled, to its number; 0 otherwise. */
  int holdNumber, holds;
  /** How many right keys of the prompt showing were turned down for the hand or finger that played them. */
  int turnedDown;

  /** Hold & play state: which hand, 5-finger position (0..3), anchor finger (1..5), key name, and MIDI pitch. */
  boolean holdRight = true;
  int holdRoot = 0;
  int holdFinger = 3;
  String holdNote = "E";
  int holdMidi = NO_KEY;
  boolean holdDown = false;
  private boolean holdOnScreen;
  int holdDrops = 0;
  private boolean holdNeedAnchor = true;

  /** What the saved presses say of each hand, finger and key in the way of practising it was made for. */
  PromptPicker picker;
  int pickerMode = -1;
  /** Underlying {@link StatsStore} mode for the active prompt (used during Mixed review). */
  int activeMode = StatsStore.LETTERS;
  private final PromptPicker[] mixedPickers = new PromptPicker[StatsStore.ALL_MODES];
  private int mixedLastMode = -1;
  private int mixedModeStreak = 0;
  PromptPicker.Pick lastPick;
  /** The prompt that is up has already been missed once: it was not played right at the first try. */
  boolean promptMissed;
  /** How many wrong keys have been played for the prompt that is up. */
  int promptTries;
  private long lastPressAt = -BRUSHED_MS;

  PracticeRound(RoundTally round, Random rng) {
    this.round = round;
    this.rng = rng;
  }

  /** Staff notes has no finger either unless its finger numbers are switched on: ask {@link Settings#noFinger()} where the settings are to hand. */
  static boolean noFinger(int mode) { return mode == StatsStore.LETTERS || mode == StatsStore.BLACK; }

  static String holdNoteFor(boolean right, int root, int finger) {
    int offset = right ? (finger - 1) : (5 - finger);
    return WHITE[Math.floorMod(root + offset, WHITE.length)];
  }

  static int idxOf(String note) {
    for (int i = 0; i < WHITE.length; i++) if (WHITE[i].equals(note)) return i;
    return 0;
  }

  static int keyIndex(int mode, String note) {
    return mode == StatsStore.BLACK ? Math.max(0, StatsStore.blackNoteIndex(note)) : idxOf(note);
  }

  /** What the finger check has against a right key: nothing, the hand that played it, or plainly the finger. */
  static int fault(FingerJudge.Verdict v, boolean checkHand, boolean askedRight, int askedFinger) {
    if (v == null || !v.handSure || !checkHand) return AS_ASKED;
    if (v.right != askedRight) return WRONG_HAND;
    return v.sure && v.plain && askedFinger > 0 && v.finger != askedFinger ? WRONG_FINGER : AS_ASKED;
  }

  void initForMode(int mode, int handFilter) {
    if (mode == StatsStore.BLACK) curNote = "F#";
    curRight = mode == StatsStore.BOTH || handFilter != 2;
    if (mode == StatsStore.HOLD) resetHoldPreview(curRight);
  }

  /** Staff notes between rounds: a C on the staff the next round reads from, so the card shows the right clef and hand. */
  void previewStaff(boolean bass) {
    curBass = bass;
    curRight = !bass;
    curNote = "C";
    curMidi = bass ? 48 : 60;
    lastPick = null;
  }

  void onModeChanged(int mode) {
    if (mode == StatsStore.BOTH) curRight = true;
    if (mode == StatsStore.RUNS) curFinger = 1;
    if (mode == StatsStore.BLACK && !StatsStore.isBlackNote(curNote)) curNote = "F#";
    else if (mode != StatsStore.BLACK && StatsStore.isBlackNote(curNote)) curNote = "F";
    if (mode == StatsStore.HOLD) resetHoldPreview(curRight);
    lastPick = null;
  }

  private void resetHoldPreview(boolean right) {
    holdRight = right;
    holdRoot = 0;
    holdFinger = 3;
    holdNote = holdNoteFor(holdRight, holdRoot, holdFinger);
    curRight = holdRight;
    curFinger = holdRight ? 2 : 4;
    curNote = holdNoteFor(holdRight, holdRoot, curFinger);
    clearHoldDown();
    holdDrops = 0;
    holdNeedAnchor = true;
  }

  boolean holdingMidiAnchor() { return holdDown && !holdOnScreen; }

  void clearHoldDown() {
    holdDown = false;
    holdMidi = NO_KEY;
  }

  void invalidatePicker() {
    picker = null;
    Arrays.fill(mixedPickers, null);
    mixedLastMode = -1;
    mixedModeStreak = 0;
  }

  /** Whether what is asked for is the turn of a run by itself. */
  private boolean onlyTheTurn(Settings eff) { return eff.runs() && run.getWay() == RunJudge.Way.TURN; }

  /** Effective single-drill settings for the prompt currently showing (delegates Mixed review to its active drill). */
  private Settings activeSettings(Settings cfg) {
    if (!cfg.mixed) return cfg;
    int m = MixedReview.isEligibleMode(activeMode) ? activeMode : StatsStore.LETTERS;
    if (m == StatsStore.STAFF_BASS) {
      return new Settings(StatsStore.STAFF, cfg.handFilter, cfg.roundLength, cfg.dailyGoal,
          cfg.weakSpots, cfg.repeatAsAsked, cfg.staffFingers, false, true, cfg.staffLow, false, cfg.staffStage);
    }
    if (m == StatsStore.STAFF) {
      return new Settings(StatsStore.STAFF, cfg.handFilter, cfg.roundLength, cfg.dailyGoal,
          cfg.weakSpots, cfg.repeatAsAsked, cfg.staffFingers, false, false, cfg.staffLow, false, cfg.staffStage);
    }
    return new Settings(m, cfg.handFilter, cfg.roundLength, cfg.dailyGoal,
        cfg.weakSpots, cfg.repeatAsAsked, cfg.staffFingers, false, false, cfg.staffLow, false);
  }

  /** Prepares an initial card preview for Mixed review before a round starts. */
  void prepareMixedPreview(Settings cfg, List<Rep> history, long nowWallMs) {
    Arrays.fill(mixedPickers, null);
    mixedLastMode = -1;
    mixedModeStreak = 0;
    lastPick = null;
    nextPrompt(cfg, history, 0L, nowWallMs);
    mixedLastMode = -1;
    mixedModeStreak = 0;
  }

  boolean matchesCurNote(int midiNote) {
    int want = StatsStore.noteSemitone(curNote);
    return want >= 0 && Math.floorMod(midiNote, 12) == want;
  }

  String blackNameForPrompt(int semitone) {
    return StatsStore.blackNameForSemitone(semitone, running && curNote != null && curNote.endsWith("b"));
  }

  boolean hasHeld() { return held != null; }

  private void resetPairVerdicts() {
    pairHoldToken = 0;
    pairExpectedVerdicts = 0;
    pairReceivedVerdicts = 0;
    pairPendingFault = AS_ASKED;
    pairFaultAskedFinger = 0;
  }

  void start() {
    running = true;
    wholeRuns = 0;
    holdNeedAnchor = true;
    clearHoldDown();
    holdDrops = 0;
    octaveMisses = 0;
    pairOneKeyMisses = 0;
    pairApartMisses = 0;
    lastOctaveMiss = false;
    lastPairPlayed = "";
    pairJudge.reset(null, 0L);
    resetPairVerdicts();
    Arrays.fill(mixedPickers, null);
    mixedLastMode = -1;
    mixedModeStreak = 0;
    round.reset();
  }

  /**
   * Scores a right key still waiting for the finger check when a round stops: it cannot be asked for
   * again once the round is over, so it stands as played. Returns null if no key was waiting.
   */
  Scored flushHeld(Settings cfg, List<Rep> history, long nowElapsedMs, long nowWallMs) {
    Press waiting = held;
    held = null;
    if (waiting == null) return null;
    Settings eff = activeSettings(cfg);
    int f = eff.staffPairs() ? pairPendingFault : AS_ASKED;
    int faultFinger = eff.staffPairs() && pairFaultAskedFinger > 0 ? pairFaultAskedFinger : curFinger;
    resetPairVerdicts();
    return score(cfg, history, waiting, f, nowElapsedMs, nowWallMs, faultFinger);
  }

  void stop() {
    running = false;
    awaiting = false;
    firstKey = NO_KEY;
    run.reset();
    pairJudge.reset(null, 0L);
    resetPairVerdicts();
    clearHoldDown();
  }

  /** Chooses the next prompt and resets per-prompt tracking. */
  PromptChosen nextPrompt(Settings cfg, List<Rep> history, long nowElapsedMs) {
    return nextPrompt(cfg, history, nowElapsedMs, System.currentTimeMillis());
  }

  /** Overload taking an explicit wall-clock timestamp for deterministic cross-session retention decay. */
  PromptChosen nextPrompt(Settings cfg, List<Rep> history, long nowElapsedMs, long nowWallMs) {
    return nextPrompt(cfg, history, nowElapsedMs, nowWallMs, null);
  }

  PromptChosen nextPrompt(Settings cfg, List<Rep> history, long nowElapsedMs, long nowWallMs, FingerFocus.Target target) {
    awaiting = false;
    turnedDown = 0;
    firstKey = NO_KEY;
    run.reset();
    promptMissed = false;
    promptTries = 0;
    resetPairVerdicts();

    int prevSemitone = StatsStore.noteSemitone(curNote);
    int prevMixedMode = mixedLastMode;
    Settings eff = cfg;
    int avoidNote = -1;
    if (cfg.mixed) {
      List<Integer> eligible = MixedReview.eligibleDrills(history);
      if (cfg.weakSpots) {
        for (int m : eligible) mixedPicker(m, history, nowWallMs);
      }
      int chosenMode = MixedReview.chooseDrill(eligible, mixedPickers, cfg.handFilter, cfg.staffFingers,
          cfg.weakSpots, mixedLastMode, mixedModeStreak, rng);
      mixedModeStreak = chosenMode == mixedLastMode ? mixedModeStreak + 1 : 1;
      mixedLastMode = chosenMode;
      activeMode = chosenMode;
      eff = activeSettings(cfg);
      if (running || prevMixedMode >= 0) avoidNote = MixedReview.avoidNoteFor(chosenMode, prevSemitone);
    } else {
      activeMode = cfg.historyMode();
    }

    if (eff.staffPairs()) {
      curPair = StaffPairs.pick(running ? curPair : null, rng, eff.staffStage);
      curRight = true;
      curFinger = curPair.lowFinger;
      curNote = curPair.getLowLetter();
      curMidi = curPair.lowMidi;
      startMs = nowElapsedMs;
      pairJudge.reset(curPair, startMs);
      lastPick = new PromptPicker.Pick(true, eff.noFinger() ? 0 : curPair.lowFinger, idxOf(curNote), "");
      String logLine = running
          ? "prompt chosen: right " + (eff.noFinger() ? "pair" : curPair.getFingersLabel()) + " on " + curPair.getLabel()
          : null;
      return new PromptChosen(true, eff.noFinger() ? 0 : curPair.lowFinger, curNote, activeMode, logLine);
    }
    pairJudge.reset(null, nowElapsedMs);

    if (eff.hold()) {
      boolean freshAnchor = holdNeedAnchor || !running;
      if (freshAnchor) {
        holdRight = eff.handFilter == 1 || (eff.handFilter != 2 && rng.nextBoolean());
        holdRoot = rng.nextInt(4);
        holdFinger = 1 + rng.nextInt(5);
        holdNote = holdNoteFor(holdRight, holdRoot, holdFinger);
        holdNeedAnchor = false;
      }
      List<Integer> candidates = new ArrayList<>(4);
      for (int f = 1; f <= 5; f++) {
        if (f == holdFinger) continue;
        if (!freshAnchor && f == curFinger) continue;
        candidates.add(f);
      }
      if (candidates.isEmpty()) {
        for (int f = 1; f <= 5; f++) if (f != holdFinger) candidates.add(f);
      }
      int chosen;
      if (eff.weakSpots) {
        PromptPicker p = picker(eff.historyMode(), history, nowWallMs);
        double[] weights = new double[candidates.size()];
        double totalWeight = 0;
        for (int i = 0; i < candidates.size(); i++) {
          int f = candidates.get(i);
          int ni = idxOf(holdNoteFor(holdRight, holdRoot, f));
          double w = Math.exp(p.need(holdRight, f, ni) / .55) + .16;
          weights[i] = w;
          totalWeight += w;
        }
        double r = rng.nextDouble() * totalWeight;
        int pickIdx = candidates.size() - 1;
        for (int i = 0; i < candidates.size(); i++) {
          r -= weights[i];
          if (r <= 0) { pickIdx = i; break; }
        }
        chosen = candidates.get(pickIdx);
      } else {
        chosen = candidates.get(rng.nextInt(candidates.size()));
      }
      String note = holdNoteFor(holdRight, holdRoot, chosen);
      String logLine = running
          ? "prompt chosen: " + (holdRight ? "right" : "left") + " " + chosen + " on " + note
              + " while holding " + holdNote + " (finger " + holdFinger + ")"
              + (holdDown ? ", anchor held" : ", waiting for anchor")
          : null;
      lastPick = new PromptPicker.Pick(holdRight, chosen, idxOf(note), "");
      curRight = holdRight;
      curFinger = chosen;
      curNote = note;
      startMs = nowElapsedMs;
      return new PromptChosen(holdRight, chosen, note, activeMode, logLine);
    }

    boolean bothHands = eff.bothHands(), runs = eff.runs(), blackKeys = eff.blackKeys(), lettersOnly = eff.lettersOnly();
    boolean noFinger = eff.noFinger(), staff = eff.staff();
    // The treble staff is the right hand's and the bass staff the left's, whichever hands are chosen for the other drills.
    boolean bass = eff.staffBass();
    boolean right = !bass && (bothHands || staff || eff.handFilter == 1 || (eff.handFilter == 0 && rng.nextBoolean()));
    // A run always starts on the thumb.
    int finger = runs ? 1 : 1 + rng.nextInt(5);
    boolean focused = target != null && !cfg.mixed && eff.mode == StatsStore.FINGER && FingerFocus.focused(round.done);
    if (focused) {
      right = target.right;
      finger = target.finger;
    }
    String note;
    String logLine = null;

    if (eff.weakSpots) {
      // Where practice is needed: the hand, finger and key that are slow or missed lately, and whatever is due to come back.
      PromptPicker p = cfg.mixed ? mixedPicker(activeMode, history, nowWallMs) : picker(eff.historyMode(), history, nowWallMs);
      int only = noFinger ? 0 : 1;
      PromptPicker.Pick prevPick = !cfg.mixed || prevMixedMode == activeMode ? lastPick : null;
      PromptPicker.Pick pick = focused
          ? p.pick(right, !right, finger, finger, prevPick, rng)
          : p.pick(!bass && (bothHands || staff || eff.handFilter != 2), bass || (!bothHands && !staff && eff.handFilter != 1),
              only, noFinger || runs ? only : 5, prevPick, avoidNote, rng);
      right = pick.right;
      if (!noFinger) finger = pick.finger;
      note = blackKeys ? StatsStore.BLACK_NOTES[pick.note] : WHITE[pick.note];
      if (running) {
        logLine = (cfg.mixed ? "mixed (" + StatsStore.modeWord(activeMode) + ") " : "")
            + "prompt chosen: " + (right ? "right" : "left") + (noFinger ? "" : " " + finger) + " on " + note + ", " + pick.why
            + (p.waiting() > 0 ? ", " + p.waiting() + " waiting to come back" : "");
      }
    } else if (blackKeys) {
      String[] pool = StatsStore.BLACK_NOTES;
      note = pool[rng.nextInt(pool.length)];
      if (StatsStore.noteSemitone(note) == prevSemitone) {
        // Step to one of the four other black keys (2 spellings each) so the same physical key is never repeated.
        int curPair = Math.max(0, StatsStore.blackNoteIndex(curNote)) / 2;
        int nextPair = (curPair + 1 + rng.nextInt(4)) % 5;
        note = pool[nextPair * 2 + rng.nextInt(2)];
      }
    } else {
      note = WHITE[rng.nextInt(WHITE.length)];
      boolean avoidSameWhite = (cfg.mixed && avoidNote >= 0 && StatsStore.noteSemitone(note) == prevSemitone)
          || (!cfg.mixed && !staff && (lettersOnly || (right == curRight && finger == curFinger)) && note.equals(curNote));
      if (avoidSameWhite) {
        note = WHITE[(idxOf(note) + 1 + rng.nextInt(6)) % WHITE.length];
      }
    }

    lastPick = new PromptPicker.Pick(right, noFinger ? 0 : finger, keyIndex(eff.mode, note), "");
    if (runs) {
      LessonPath.Runs lately = LessonPath.runsLately(history, right);
      runPaceMs = lately.pace();
      // Where most runs hang as the hand turns round, some prompts are that turn alone, with the hand where the run would have had it.
      if (running && lately.even < LessonPath.RUN_EVENNESS && lately.lateInTheTurn && ++wholeRuns > TURN_AFTER) {
        wholeRuns = 0;
        run.reset(RunJudge.Way.TURN);
        finger = run.getWay().finger[0];
        note = WHITE[Math.floorMod(idxOf(note) + (right ? finger - 1 : 1 - finger), WHITE.length)];
        if (logLine != null) logLine += ", only the turn: " + finger + " on " + note;
      }
    }
    curBass = bass;
    if (staff) {
      // Progressive staff range (Stage 1: 5 anchor notes -> Stage 2: one octave -> Stage 3: full staff).
      StaffCoach.Range range = StaffCoach.range(bass, eff.staffStage, eff.staffLow);
      int[] candidates = range.whites();
      int[] places = Staff.places(range.getLowMidi(), range.getHighMidi(), StatsStore.noteSemitone(note));
      int chosenMidi;
      if (places.length > 0 && !(places.length == 1 && places[0] == curMidi)) {
        int at = rng.nextInt(places.length);
        if (places[at] == curMidi) at = (at + 1 + rng.nextInt(places.length - 1)) % places.length;
        chosenMidi = places[at];
      } else {
        // Selected letter is outside the current progressive stage (or only has curMidi): pick within the active stage.
        List<Integer> pool = new ArrayList<>(candidates.length);
        for (int m : candidates) {
          if (m != curMidi) pool.add(m);
        }
        if (pool.isEmpty()) pool.add(candidates[0]);
        if (eff.weakSpots) {
          PromptPicker p = cfg.mixed ? mixedPicker(activeMode, history, nowWallMs) : picker(eff.historyMode(), history, nowWallMs);
          double[] weights = new double[pool.size()];
          double totalW = 0;
          for (int i = 0; i < pool.size(); i++) {
            int ni = idxOf(Staff.letter(pool.get(i)));
            double w = Math.exp(p.need(right, noFinger ? 0 : finger, ni) / .55) + .16;
            weights[i] = w;
            totalW += w;
          }
          double r = rng.nextDouble() * totalW;
          chosenMidi = pool.get(pool.size() - 1);
          for (int i = 0; i < pool.size(); i++) {
            r -= weights[i];
            if (r <= 0) { chosenMidi = pool.get(i); break; }
          }
        } else {
          chosenMidi = pool.get(rng.nextInt(pool.size()));
        }
        note = Staff.letter(chosenMidi);
        lastPick = new PromptPicker.Pick(right, noFinger ? 0 : finger, keyIndex(eff.mode, note), "");
      }
      curMidi = chosenMidi;
      if (logLine != null) {
        logLine += ", written as " + Staff.name(curMidi) + (bass ? " on the bass staff" : "")
            + (eff.staffStage < StaffCoach.STAGE_FULL ? " (stage " + eff.staffStage + "/3)" : "");
      }
    } else {
      curMidi = -1;
    }
    curRight = right;
    curFinger = finger;
    curNote = note;
    startMs = nowElapsedMs;
    return new PromptChosen(right, finger, note, activeMode, logLine);
  }

  /** Prepares the finger check for a MIDI note arriving while a round is actively awaiting an answer. */
  FingerCheckPlan prepareFingerCheck(Settings cfg, int midiNote) {
    Settings eff = activeSettings(cfg);
    if (eff.staffPairs()) {
      boolean rightKey = curPair != null && curPair.contains(midiNote);
      int askedFinger = eff.noFinger() || curPair == null ? 0 : curPair.fingerFor(midiNote);
      boolean checked = rightKey;
      boolean wait = checked && eff.repeatAsAsked && turnedDown < TURN_DOWN_MAX;
      String logLine = null;
      if (checked && eff.repeatAsAsked && turnedDown >= TURN_DOWN_MAX) {
        logLine = "this note has been turned down " + turnedDown + " times for the hand or finger, so this press is taken as played whatever the finger check makes of it";
      }
      int number = 0;
      if (wait) {
        if (pairExpectedVerdicts == 0) pairHoldToken = ++holds;
        pairExpectedVerdicts++;
        number = pairHoldToken;
      }
      holdNumber = number;
      String askedNote = Staff.isWhite(midiNote) ? Staff.letter(midiNote) : curNote;
      return new FingerCheckPlan("R", askedFinger, askedNote, true, true, askedFinger, rightKey, checked, wait, number, logLine);
    }
    boolean bothHands = eff.bothHands(), runs = eff.runs(), noFinger = eff.noFinger();
    int finger = noFinger ? 0 : runs ? run.getWay().finger[run.getStep()] : curFinger;
    // Runs go by too fast for one finger's fall to be picked out, so they are recorded but not checked.
    boolean checkHand = !bothHands;
    boolean askedRight = curRight;
    int askedFinger = noFinger ? 0 : curFinger;
    boolean rightKey = matchesCurNote(midiNote) && (!eff.staff() || midiNote == curMidi);
    // Hold & play works from MIDI note-off events with no hand tracking required.
    boolean checked = !runs && !eff.hold() && rightKey;
    // The right key where one hand is asked for is not scored until the glasses have said which
    // hand and finger played it: played with another, it is wrong, and asked for again.
    boolean wait = checked && checkHand && eff.repeatAsAsked;
    String logLine = null;
    if (wait && turnedDown >= TURN_DOWN_MAX) {
      logLine = "this note has been turned down " + turnedDown + " times for the hand or finger, so this press is taken as played whatever the finger check makes of it";
      wait = false;
    }
    int number = wait ? ++holds : 0;
    holdNumber = number;
    return new FingerCheckPlan(bothHands ? "B" : curRight ? "R" : "L", finger, curNote, checkHand, askedRight,
        askedFinger, rightKey, checked, wait, number, logLine);
  }

  /**
   * Handles one key press (from hardware MIDI, on-screen piano, spatial studio, or the "I played it" button)
   * and returns everything the activity should show, sound, log and schedule.
   */
  InputOutcome onInput(Settings cfg, List<Rep> history, String note, int keyIndex, boolean synth, int keyId,
      int midiNote, long eventAt, long handledAt, long nowWallMs) {
    return onInput(cfg, history, note, keyIndex, synth, keyId, midiNote, 0, eventAt, handledAt, nowWallMs);
  }

  /** Overload that also carries hardware MIDI velocity (1..127, or 0 when not from MIDI). */
  InputOutcome onInput(Settings cfg, List<Rep> history, String note, int keyIndex, boolean synth, int keyId,
      int midiNote, int velocity, long eventAt, long handledAt, long nowWallMs) {
    Settings eff = activeSettings(cfg);
    lastOctaveMiss = false;
    boolean playedBlack = StatsStore.isBlackNote(note);
    int semi = StatsStore.noteSemitone(note);
    if (semi < 0) semi = 0;
    // The right-hand half of the on-screen keyboard sounds an octave higher, like the real thing.
    int pitch = midiNote >= 0 ? midiNote
        : playedBlack ? (keyIndex >= 0 ? 60 + keyIndex : 60 + semi)
        : 60 + semi + (keyIndex >= 7 ? 12 : 0);
    String from = keyId >= 1000 ? "keyboard" : "screen";

    if (!running) {
      return new InputOutcome(OutcomeKind.FREE_PLAY, note, keyIndex, keyId, midiNote, pitch, semi, synth, playedBlack,
          eventAt, synth, false, true, true, false, false, false, false, false, false, false, 0, false, false,
          from + " key " + note + ", no round running", null, null);
    }
    if (awaiting) {
      // The prompt is already answered; a second finger of a chord still sounds, it just isn't scored.
      return new InputOutcome(OutcomeKind.IGNORED_AWAITING, note, keyIndex, keyId, midiNote, pitch, semi, synth, playedBlack,
          eventAt, synth, false, false, false, false, false, false, false, false, false, false, 0, false, false,
          from + " key " + note + ", not scored, the prompt was already answered", null, null);
    }

    // The press is timed from when it reached the device, not from when the main thread got round to it.
    long pressedAt = Math.min(eventAt, handledAt);
    long arrivalDelay = handledAt - pressedAt;
    if (eff.staffPairs()) {
      // "I played it" has no key at all and is taken at its word.
      if (midiNote < 0 && keyIndex < 0) {
        int el = (int) Math.max(80L, pressedAt - startMs);
        String fingerPart = eff.noFinger() ? "" : " (" + curPair.getFingersLabel() + ")";
        String logLine = "staff pair: " + curPair.getLabel() + fingerPart + ", marked played, " + el + " ms";
        Press press = new Press(curPair.getLowLetter(), -1, -1, curPair.lowMidi, -1, 0, true, el, -1, -1, -1, 0,
            false, null, handledAt, 0, false, StaffPairJudge.Verdict.RIGHT, null, curPair.highMidi);
        Scored scored = score(cfg, history, press, AS_ASKED, handledAt, nowWallMs, eff.noFinger() ? 0 : curPair.lowFinger);
        return new InputOutcome(OutcomeKind.SCORED, curPair.getLowLetter(), -1, -1, -1, curPair.lowMidi, semi, false, false,
            eventAt, false, false, false, true, false, false, false, false, true, true,
            Progress.paced(el, StatsStore.STAFF_PAIR) < FAST_MS, el, true, true, logLine, press, scored);
      }
      int keyMidi = midiNote >= 0 ? midiNote : pitch;
      int vel = midiNote >= 0 && velocity >= 1 && velocity <= 127 ? velocity : 0;
      pairJudge.key(keyMidi, vel, true, pressedAt);
      return new InputOutcome(OutcomeKind.PAIR_STEP, note, keyIndex, keyId, midiNote, pitch, semi, synth, playedBlack,
          eventAt, synth, false, true, true, true, keyId >= 1000, false, false, false, false, false, 0,
          false, false, null, null, null);
    }
    if (eff.hold()) {
      // Both virtual keyboards send a white-key index on press and its pitch on release.
      // The self-report button provides neither, so it cannot establish an anchor.
      boolean screen = midiNote < 0;
      if (screen && keyIndex < 0) {
        return new InputOutcome(OutcomeKind.HOLD_NEED_ANCHOR, note, keyIndex, keyId, midiNote, pitch, semi, synth, playedBlack,
            eventAt, false, false, false, false, false, false, false, false, false, false, false, 0,
            false, false, null, null, null);
      }
      if (!holdDown) {
        if (note.equals(holdNote)) {
          holdDown = true;
          holdMidi = pitch;
          holdOnScreen = screen;
          startMs = pressedAt;
          return new InputOutcome(OutcomeKind.HOLD_ENGAGED, note, keyIndex, keyId, midiNote, pitch, semi, synth, false,
              eventAt, synth, false, true, true, true, keyId >= 1000, false, false, false, false, false, 0,
              true, true, "held anchor key " + holdNote + " (MIDI " + pitch + ") with finger " + holdFinger, null, null);
        }
        return new InputOutcome(OutcomeKind.HOLD_NEED_ANCHOR, note, keyIndex, keyId, midiNote, pitch, semi, synth, playedBlack,
            eventAt, false, true, true, false, false, keyId >= 1000, false, false, true, false, false, 0,
            true, false, from + " key " + note + " pressed while anchor key " + holdNote + " (finger " + holdFinger + ") was not held",
            null, null);
      } else if (pitch == holdMidi) {
        return new InputOutcome(OutcomeKind.IGNORED_AWAITING, note, keyIndex, keyId, midiNote, pitch, semi, synth, false,
            eventAt, synth, false, false, false, false, false, false, false, false, false, false, 0, false, false,
            from + " key " + note + ", not scored, anchor key already held", null, null);
      }
    }

    boolean blackKeys = eff.blackKeys(), bothHands = eff.bothHands(), runs = eff.runs(), noFinger = eff.noFinger();
    boolean ok = blackKeys ? semi == StatsStore.noteSemitone(curNote) : note.equals(curNote);
    // On the staff a note is one key, not a letter: the right letter in another octave is a miss of its own kind.
    // The "I played it" button names no key at all, and is taken at its word.
    lastOctaveMiss = eff.staff() && ok && pitch != curMidi && (midiNote >= 0 || keyIndex >= 0);
    if (lastOctaveMiss) ok = false;
    long sincePress = handledAt - lastPressAt;
    lastPressAt = handledAt;
    if (!ok && !runs && keyId >= 1000 && sincePress >= 0 && sincePress < BRUSHED_MS) {
      // Two keys at once: the one beside the one that was meant. It is not an answer, and is not scored as one.
      return new InputOutcome(OutcomeKind.BRUSHED, note, keyIndex, keyId, midiNote, pitch, semi, synth, playedBlack,
          eventAt, false, false, false, false, false, false, false, false, false, false, false, 0, false, false,
          from + " key " + note + " " + sincePress + " ms after another key, taken as brushed in passing and not scored",
          null, null);
    }
    if (lastOctaveMiss) octaveMisses++;

    int gap = -1;
    boolean leftLed = false;
    boolean cancelOtherHandHint = false;
    if (bothHands && ok && keyId >= 0) {
      if (firstKey == NO_KEY || keyId == firstKey) {
        // One hand is down. The prompt is answered when the other hand plays the same letter on another key.
        boolean isFirst = firstKey == NO_KEY;
        if (isFirst) {
          firstKey = keyId;
          firstAt = pressedAt;
        }
        return new InputOutcome(OutcomeKind.BOTH_FIRST_KEY, note, keyIndex, keyId, midiNote, pitch, semi, synth, playedBlack,
            eventAt, synth, false, true, true, true, isFirst && keyId >= 1000, isFirst, false, false, false, false, 0,
            false, false, null, null, null);
      }
      gap = (int) Math.min(60000L, pressedAt - firstAt);
      leftLed = firstKey < keyId;
      cancelOtherHandHint = true;
    }

    int runMs = -1, even = -1, slowGap = 0;
    String runExpected = null, runSteps = "";
    if (runs && keyId >= 0) {
      int dir = curRight ? 1 : -1;
      boolean underWay = run.getStep() > 0;
      int far = keyIndex + run.getWay().getReach() * dir;
      boolean room = keyIndex < 0 || far >= 0 && far <= 13;
      if (!underWay && ok && !room) {
        // The on-screen keyboard ends before the run would: not a mistake, just the wrong octave to start in.
        return new InputOutcome(OutcomeKind.RUN_NO_ROOM_SCREEN, note, keyIndex, keyId, midiNote, pitch, semi, synth, playedBlack,
            eventAt, synth, false, true, true, false, false, false, cancelOtherHandHint, false, false, false, 0,
            false, false, null, null, null);
      }
      String next = WHITE[Math.floorMod(idxOf(curNote) + run.getNext(), 7)];
      int step = run.getStep();
      RunJudge.Verdict verdict = run.key(keyId, pressedAt, ok && room, curRight);
      if (verdict == RunJudge.Verdict.STEP) {
        return new InputOutcome(OutcomeKind.RUN_STEP, note, keyIndex, keyId, midiNote, pitch, semi, synth, playedBlack,
            eventAt, synth, false, true, true, true, keyId >= 1000, false, cancelOtherHandHint, false, false, false, 0,
            false, false, promptMissed && run.getStep() == 1 ? from + " key " + note + ", the run is begun again" : null, null, null);
      }
      if (verdict == RunJudge.Verdict.ADRIFT) {
        return new InputOutcome(OutcomeKind.RUN_ADRIFT, note, keyIndex, keyId, midiNote, pitch, semi, synth, playedBlack,
            eventAt, synth, false, false, false, false, false, false, cancelOtherHandHint, false, false, false, 0,
            false, false, from + " key " + note + ", not counted: after the slip the run begins again from " + curNote, null, null);
      }
      ok = verdict == RunJudge.Verdict.DONE;
      if (ok) {
        runMs = run.getMillis();
        even = run.getEvenness();
        slowGap = run.getSlowest();
        runSteps = ", steps of " + run.getGaps() + " ms";
        // The reaction time of a run is how long it took to find the starting key.
        pressedAt = run.getFoundAt();
      } else if (underWay) {
        runExpected = next;
        runSteps = ", key " + (step + 1) + " of the run was " + next;
      }
    }

    int el = (int) Math.max(80L, pressedAt - startMs);
    String logLine = from + " key " + note + ", asked for " + curNote + (noFinger ? "" : " with finger " + curFinger)
        + (bothHands ? ", both hands" : curRight ? ", right hand" : ", left hand") + ", " + (ok ? "right" : "wrong") + ", " + el + " ms"
        + (gap >= 0 ? ", hands " + gap + " ms apart" : "") + (runMs >= 0 ? (onlyTheTurn(eff) ? ", only the turn, " : ", run ") + runMs + " ms, evenness " + even : "") + runSteps
        + ", handled " + arrivalDelay + " ms after it arrived";
    int targetMidi = eff.staff() ? curMidi : -1;
    int playedMidi = midiNote >= 0 ? midiNote : (eff.staff() && keyIndex >= 0 ? pitch : -1);
    int vel = midiNote >= 0 && velocity >= 1 && velocity <= 127 ? velocity : 0;
    Press press = new Press(note, keyId, midiNote, targetMidi, playedMidi, vel, ok, el, gap, runMs, even, slowGap, leftLed, runExpected, handledAt, holdNumber, false);
    boolean answerFast = ok && runMs < 0 && Progress.paced(el, eff.historyMode()) < FAST_MS;
    int answerMs = runMs >= 0 ? runMs : el;

    if (ok && holdNumber != 0) {
      // The right key. Which hand and finger played it is seen a third of a second on, and it is scored
      // then: as right if they were the ones asked for or could not be told, as wrong if they plainly were not.
      awaiting = true;
      held = press;
      return new InputOutcome(OutcomeKind.HELD, note, keyIndex, keyId, midiNote, pitch, semi, synth, playedBlack,
          eventAt, synth, false, true, true, true, keyId >= 1000, false, cancelOtherHandHint,
          true, true, answerFast, answerMs, true, true, logLine, press, null);
    }

    Scored scored = score(cfg, history, press, AS_ASKED, handledAt, nowWallMs);
    return new InputOutcome(OutcomeKind.SCORED, note, keyIndex, keyId, midiNote, pitch, semi, synth, playedBlack,
        eventAt, ok && synth, !ok, true, ok, false, keyId >= 1000, false, cancelOtherHandHint,
        true, ok, answerFast, answerMs, true, ok, logLine, press, scored);
  }

  /** Detects key release for Staff pairs (judged on release like Triads) and Hold & play anchor lifts. */
  InputOutcome onNoteOff(Settings cfg, List<Rep> history, int midiNote, long eventAt, long handledAt, long nowWallMs) {
    return onNoteOff(cfg, history, midiNote, eventAt, handledAt, nowWallMs, false);
  }

  InputOutcome onNoteOff(Settings cfg, List<Rep> history, int midiNote, long eventAt, long handledAt, long nowWallMs,
      boolean screen) {
    Settings eff = activeSettings(cfg);
    if (eff.staffPairs()) {
      if (!running || awaiting || curPair == null) return null;
      long releasedAt = Math.min(eventAt, handledAt);
      StaffPairJudge.Answer answer = pairJudge.key(midiNote, 0, false, releasedAt);
      if (answer == null) return null;
      lastOctaveMiss = answer.verdict == StaffPairJudge.Verdict.WRONG_OCTAVE;
      if (lastOctaveMiss) octaveMisses++;
      if (answer.verdict == StaffPairJudge.Verdict.ONE_KEY) pairOneKeyMisses++;
      if (answer.verdict == StaffPairJudge.Verdict.APART) pairApartMisses++;
      lastPairPlayed = StaffPairs.describeKeys(answer.notes);
      String verdictWord = answer.verdict == StaffPairJudge.Verdict.RIGHT ? "right"
          : answer.verdict == StaffPairJudge.Verdict.ONE_KEY ? "one key alone"
          : answer.verdict == StaffPairJudge.Verdict.APART ? "too far apart"
          : answer.verdict == StaffPairJudge.Verdict.WRONG_OCTAVE ? "wrong octave"
          : "wrong key";
      String fingerPart = eff.noFinger() ? "" : " (" + curPair.getFingersLabel() + ")";
      String logLine = "staff pair: " + curPair.getLabel() + fingerPart + ", played "
          + lastPairPlayed + ", " + verdictWord + ", " + answer.reactionMs + " ms"
          + (answer.gapMs >= 0 ? ", gap " + answer.gapMs + " ms" : "");
      int el = (int) Math.min(3600000L, answer.reactionMs);
      int lastMidi = answer.lastMidi;
      String lastLetter = Staff.isWhite(lastMidi) ? Staff.letter(lastMidi) : curPair.getLowLetter();
      int semi = Math.max(0, StatsStore.noteSemitone(lastLetter));
      int keyId = answer.lastVelocity > 0 ? 1000 + (lastMidi / 12) * 7 + idxOf(lastLetter) : -1;
      boolean fromMidi = answer.lastVelocity > 0;
      int token = answer.getOk() && pairExpectedVerdicts > 0 ? pairHoldToken : 0;
      Press press = new Press(lastLetter, keyId, fromMidi ? lastMidi : -1, curPair.lowMidi, lastMidi, answer.lastVelocity,
          answer.getOk(), el, answer.gapMs, -1, -1, 0, false, null, handledAt, token, false,
          answer.verdict, answer.notes, curPair.highMidi);
      boolean answerFast = answer.getOk() && Progress.paced(el, StatsStore.STAFF_PAIR) < FAST_MS;
      if (answer.getOk() && pairExpectedVerdicts > 0) {
        if (pairPendingFault != AS_ASKED || pairReceivedVerdicts >= pairExpectedVerdicts) {
          int f = pairPendingFault;
          int faultFinger = pairFaultAskedFinger > 0 ? pairFaultAskedFinger : (eff.noFinger() ? 0 : curPair.lowFinger);
          resetPairVerdicts();
          Scored scored = score(cfg, history, press, f, handledAt, nowWallMs, faultFinger);
          boolean ok = scored.ok;
          return new InputOutcome(OutcomeKind.SCORED, lastLetter, -1, keyId, fromMidi ? lastMidi : -1, lastMidi, semi,
              false, false, eventAt, false, !ok, true, ok, false, fromMidi, false, false,
              true, ok, ok && answerFast, el, true, ok, logLine, press, scored);
        }
        awaiting = true;
        held = press;
        return new InputOutcome(OutcomeKind.HELD, lastLetter, -1, keyId, fromMidi ? lastMidi : -1, lastMidi, semi,
            false, false, eventAt, false, false, true, true, true, fromMidi, false, false,
            true, true, answerFast, el, true, true, logLine, press, null);
      }
      resetPairVerdicts();
      Scored scored = score(cfg, history, press, AS_ASKED, handledAt, nowWallMs, eff.noFinger() ? 0 : curPair.lowFinger);
      return new InputOutcome(OutcomeKind.SCORED, lastLetter, -1, keyId, fromMidi ? lastMidi : -1, lastMidi, semi,
          false, false, eventAt, false, !answer.getOk(), true, answer.getOk(), false, fromMidi, false, false,
          true, answer.getOk(), answerFast, el, true, answer.getOk(), logLine, press, scored);
    }
    if (!running || !eff.hold() || !holdDown || screen != holdOnScreen || midiNote != holdMidi) return null;
    if (eff.roundLength > 0 && round.done >= eff.roundLength) {
      clearHoldDown();
      return null;
    }
    clearHoldDown();
    holdDrops++;
    int semi = Math.max(0, StatsStore.noteSemitone(holdNote));
    int keyId = 1000 + (midiNote / 12) * 7 + idxOf(holdNote);
    if (awaiting) {
      round.momentum = 0;
      return new InputOutcome(OutcomeKind.HOLD_LIFTED_BETWEEN, holdNote, -1, keyId, midiNote, midiNote, semi, false, false,
          eventAt, false, true, true, false, false, true, false, false, true, false, false, 0,
          true, false, "lifted held key " + holdNote + " (MIDI " + midiNote + ") between prompts", null, null);
    }
    int el = (int) Math.max(80L, Math.min(eventAt, handledAt) - startMs);
    Press press = new Press(holdNote, keyId, midiNote, -1, midiNote, 0, false, el, -1, -1, -1, 0, false, null, handledAt, 0, true);
    Scored scored = score(cfg, history, press, AS_ASKED, handledAt, nowWallMs);
    return new InputOutcome(OutcomeKind.SCORED, holdNote, -1, keyId, midiNote, midiNote, semi, false, false,
        eventAt, false, true, true, false, false, true, false, false, true, false, false, 0,
        true, false, "lifted held key " + holdNote + " (MIDI " + midiNote + ") during Hold & play, counted as a miss",
        press, scored);
  }

  /**
   * The glasses have had their look at the hand that played a right key. A key that was waiting for
   * that is scored now: wrong, and asked for again, if the hand or plainly the finger was not the one
   * asked for; right otherwise, which includes every time the glasses could not tell.
   */
  FingerResult onFingerVerdict(Settings cfg, List<Rep> history, FingerJudge.Verdict v, boolean checkHand,
      boolean askedRight, int askedFinger, int number, long nowElapsedMs, long nowWallMs) {
    Settings eff = activeSettings(cfg);
    int f = fault(v, checkHand, askedRight, askedFinger);
    if (eff.staffPairs() && number != 0 && number == pairHoldToken) {
      pairReceivedVerdicts++;
      if (f != AS_ASKED && (pairPendingFault == AS_ASKED || f == WRONG_HAND)) {
        pairPendingFault = f;
        pairFaultAskedFinger = askedFinger;
      }
      if (held != null && held.number == number) {
        if (f != AS_ASKED || pairReceivedVerdicts >= pairExpectedVerdicts) {
          Press press = held;
          held = null;
          int finalFault = pairPendingFault;
          int faultFinger = pairFaultAskedFinger > 0 ? pairFaultAskedFinger : askedFinger;
          resetPairVerdicts();
          Scored scored = score(cfg, history, press, finalFault, nowElapsedMs, nowWallMs, faultFinger);
          return new FingerResult(scored, finalFault, finalFault != AS_ASKED);
        }
      }
      return new FingerResult(null, f, false);
    }
    Press press = number != 0 && held != null && held.number == number ? held : null;
    if (press == null) return new FingerResult(null, f, false);
    held = null;
    Scored scored = score(cfg, history, press, f, nowElapsedMs, nowWallMs, curFinger);
    return new FingerResult(scored, f, f != AS_ASKED);
  }

  /**
   * Marks the current prompt as assisted after a Staff hint is shown: ensures the prompt does not
   * count as an unaided first-try pass and schedules it for review via {@link PromptPicker}.
   * Returns a recorded miss {@link Rep} to persist if this prompt was not already missed, else null.
   */
  Rep markHintUsed(Settings cfg, List<Rep> history, long nowWallMs) {
    if (!running || awaiting) return null;
    Settings eff = activeSettings(cfg);
    if (!eff.staff()) return null;
    if (promptMissed) return null;
    promptMissed = true;
    promptTries++;
    int recMode = eff.historyMode();
    boolean noFinger = eff.noFinger();
    String clef = curBass ? "bass" : "treble";
    int target = eff.staffPairs() && curPair != null ? curPair.lowMidi : curMidi;
    Rep recorded = new Rep(nowWallMs, recMode, curRight, noFinger ? 0 : curFinger, curNote, 0, false, -1, -1, -1,
        true, "", promptTries, target, -1, 0, clef, 0, Rep.NO_TIMING, Float.NaN, Float.NaN, Rep.NO_TIMING);
    history.add(recorded);
    return recorded;
  }

  /** No word came from the finger check about a right key that was waiting for it: scored as played. */
  Scored onHoldTimedOut(Settings cfg, List<Rep> history, long nowElapsedMs, long nowWallMs) {
    Press press = held;
    if (press == null) return null;
    held = null;
    Settings eff = activeSettings(cfg);
    int f = eff.staffPairs() ? pairPendingFault : AS_ASKED;
    int faultFinger = eff.staffPairs() && pairFaultAskedFinger > 0 ? pairFaultAskedFinger : curFinger;
    resetPairVerdicts();
    if (!running) return null;
    return score(cfg, history, press, f, nowElapsedMs, nowWallMs, faultFinger);
  }

  private Scored score(Settings cfg, List<Rep> history, Press press, int fault, long nowElapsedMs, long nowWallMs) {
    return score(cfg, history, press, fault, nowElapsedMs, nowWallMs, curFinger);
  }

  /**
   * Scores a press into history, round figures and adaptive picker, and reports what feedback, awards
   * and timing follow. {@code fault} is what the finger check had against a right key; such a press is
   * wrong like a wrong note, and leaves the prompt up to be played again.
   */
  private Scored score(Settings cfg, List<Rep> history, Press press, int fault, long nowElapsedMs, long nowWallMs, int faultFinger) {
    Settings eff = activeSettings(cfg);
    String note = press.note;
    int keyId = press.keyId, el = press.el, gap = press.gap, runMs = press.runMs, even = press.even;
    int recMode = eff.historyMode();
    int strikeMidi = press.midiNote >= 0 ? press.midiNote
        : keyId >= 1000 && keyId < 2000 ? StudioKeys.semitoneOfWhite(keyId - 1000) : -1;
    boolean ok = press.ok && fault == AS_ASKED;
    boolean heldConfirmedStrike = ok && press.number != 0 && running && strikeMidi >= 0;
    // The turn of a run by itself is for practice: the round counts it, and nothing else does.
    boolean turn = onlyTheTurn(eff);

    // Where this key stood before the press, so the feedback can say how the press compares.
    List<Rep> before = StatsStore.forMode(history, recMode);
    int baseline = Progress.baseline(before, curNote);
    Progress.Mastery was = Progress.mastery(before, curNote);
    int todayBefore = Progress.correctOn(history, Progress.dayKey(nowWallMs));

    // A prompt is missed once, however many more wrong keys are played for it: only its first miss is saved.
    PromptPicker learnt = cfg.mixed ? mixedPicker(recMode, history, nowWallMs) : picker(recMode, history, nowWallMs);
    int key = keyIndex(eff.mode, curNote);
    int tallyKey = cfg.mixed ? Math.max(0, StatsStore.noteSemitone(curNote)) : key;
    boolean noFinger = eff.noFinger();
    Rep recorded = null;
    if (!turn && (ok || !promptMissed)) {
      String clef = !eff.staff() ? "" : curBass ? "bass" : "treble";
      recorded = new Rep(nowWallMs, recMode, curRight, noFinger ? 0 : curFinger, curNote, el, ok, gap, runMs, even,
          true, StatsStore.normalizeNote(note), promptTries + 1,
          press.targetMidi, press.playedMidi, press.velocity, clef,
          0, Rep.NO_TIMING, Float.NaN, Float.NaN, Rep.NO_TIMING);
      if (ok && runMs >= 0) recorded.slowGap = press.slowGap;
      history.add(recorded);
    }
    if (ok && !turn) {
      learnt.answered(curRight, noFinger ? 0 : curFinger, key, !promptMissed, el, nowWallMs, rng);
    } else if (!ok) {
      promptMissed = true;
      promptTries++;
    }
    Progress.Mastery now = Progress.mastery(StatsStore.forMode(history, recMode), curNote);
    int momentumBefore = round.momentum;
    round.momentum = Progress.momentumAfter(round.momentum, ok, ok && Progress.isQuick(el, baseline, recMode));

    if (!ok) {
      round.missed(tallyKey);
      FeedbackKind feedback;
      if (fault != AS_ASKED) {
        // The key was right and has been answered as right; the hand or the finger was not. The prompt is open again.
        if (fault == WRONG_HAND) round.againHand++; else round.againFinger++;
        turnedDown++;
        awaiting = false;
        feedback = fault == WRONG_HAND ? FeedbackKind.AGAIN_HAND : FeedbackKind.AGAIN_FINGER;
      } else if (press.pairVerdict == StaffPairJudge.Verdict.ONE_KEY) {
        feedback = FeedbackKind.STAFF_PAIR_ONE_KEY;
      } else if (press.pairVerdict == StaffPairJudge.Verdict.APART) {
        feedback = FeedbackKind.STAFF_PAIR_APART;
      } else if (press.holdLift) {
        feedback = FeedbackKind.HOLD_LIFTED;
      } else if (noFinger) {
        feedback = FeedbackKind.WRONG_LETTERS;
      } else if (eff.bothHands()) {
        feedback = FeedbackKind.WRONG_BOTH;
      } else if (press.runExpected != null) {
        feedback = FeedbackKind.WRONG_RUN;
      } else if (eff.runs()) {
        feedback = FeedbackKind.WRONG_LETTERS;
      } else {
        feedback = FeedbackKind.WRONG_FINGER;
      }
      return new Scored(press, fault, recMode, strikeMidi, false, curNote, curRight, faultFinger, recorded,
          feedback, false, Progress.NEW, 0, AWARD_NONE, false, false, round.done, false, 0L);
    }

    awaiting = true;
    round.answered(tallyKey, el, gap, turn ? -1 : runMs, even);
    if (!turn && runMs >= 0) round.recordRunGap(press.slowGap);
    round.recordMode(recMode);

    FeedbackKind feedback;
    boolean positive;
    int newLevel = Progress.NEW;
    int baselineDelta = baseline - el;
    boolean celebrate = false;
    int award = AWARD_NONE;

    if (turn) {
      positive = even >= Progress.EVEN_GOOD;
      feedback = positive ? FeedbackKind.RUN_EVEN : FeedbackKind.RUN_UNEVEN;
    } else if (todayBefore + 1 == eff.dailyGoal) {
      feedback = FeedbackKind.GOAL;
      positive = true;
      celebrate = true;
      award = AWARD_DAILY_GOAL;
    } else if (now.level > was.level && was.level != Progress.NEW) {
      feedback = FeedbackKind.LEVEL_UP;
      positive = true;
      newLevel = now.level;
      celebrate = true;
      award = AWARD_LEVEL_UP;
    } else if (now.level > was.level) {
      feedback = FeedbackKind.FIRST_LEVEL;
      positive = true;
      newLevel = now.level;
    } else if (was.correctCount >= Progress.MIN_FOR_BEST && el < was.bestMs && (runMs < 0 || even >= Progress.EVEN_GOOD)) {
      feedback = FeedbackKind.BEST;
      positive = true;
      celebrate = true;
      award = AWARD_PERSONAL_BEST;
    } else if (even >= Progress.EVEN_GOOD) {
      feedback = FeedbackKind.RUN_EVEN;
      positive = true;
    } else if (runMs >= 0) {
      feedback = FeedbackKind.RUN_UNEVEN;
      positive = false;
    } else if (!eff.staffPairs() && gap > Progress.TOGETHER_MS) {
      feedback = FeedbackKind.HANDS_APART;
      positive = false;
    } else if (gap >= 0 && baseline > 0 && Math.abs(baseline - el) < 100) {
      feedback = FeedbackKind.TOGETHER;
      positive = true;
    } else if (gap >= 0 && baseline > 0) {
      feedback = FeedbackKind.TOGETHER_DELTA;
      positive = baseline > el;
    } else if (gap >= 0) {
      feedback = FeedbackKind.TOGETHER_FIRST;
      positive = true;
    } else if (baseline == 0) {
      feedback = FeedbackKind.CORRECT_FIRST;
      positive = Progress.paced(el, recMode) < FAST_MS;
    } else if (baseline - el >= 100) {
      feedback = FeedbackKind.FASTER;
      positive = true;
    } else if (el - baseline >= 100) {
      feedback = FeedbackKind.SLOWER;
      positive = false;
    } else {
      feedback = FeedbackKind.USUAL;
      positive = true;
    }

    if (award == AWARD_NONE && round.momentum == Progress.MOMENTUM_MAX && momentumBefore < Progress.MOMENTUM_MAX) {
      award = AWARD_MOMENTUM;
    }

    boolean roundOver = eff.roundLength > 0 && round.done >= eff.roundLength;
    // Timed from the key, so that a press that waited for the finger check moves on no later than any other.
    long since = Math.max(0L, nowElapsedMs - press.at);
    long nextDelayMs = Math.max(0L, (roundOver ? 900L : eff.runs() ? 800L : 460L) - since);

    return new Scored(press, fault, recMode, strikeMidi, true, curNote, curRight, curFinger, recorded,
        feedback, positive, newLevel, baselineDelta, award, celebrate, heldConfirmedStrike, round.done, roundOver, nextDelayMs);
  }

  /** What is known of each hand, finger and key in the way of practising that is chosen now. */
  private PromptPicker picker(int mode, List<Rep> history, long nowWallMs) {
    if (picker == null || pickerMode != mode) {
      picker = PromptPicker.from(StatsStore.forMode(history, mode), mode, nowWallMs);
      pickerMode = mode;
    } else if (nowWallMs > 0L) {
      picker.setReferenceNow(nowWallMs);
    }
    return picker;
  }

  /** Per-drill {@link PromptPicker} kept across interleaved prompts during a Mixed review round. */
  private PromptPicker mixedPicker(int mode, List<Rep> history, long nowWallMs) {
    PromptPicker p = mixedPickers[mode];
    if (p == null) {
      p = PromptPicker.from(StatsStore.forMode(history, mode), mode, nowWallMs);
      mixedPickers[mode] = p;
    } else if (nowWallMs > 0L) {
      p.setReferenceNow(nowWallMs);
    }
    return p;
  }
}
