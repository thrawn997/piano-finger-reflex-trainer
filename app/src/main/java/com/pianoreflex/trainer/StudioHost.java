package com.pianoreflex.trainer;

import java.util.Collections;
import java.util.List;

/** What the spatial studio and its panels read from and command on the host activity. */
interface StudioHost {
  boolean roundRunning();
  kotlin.Pair<Integer, Integer> today();
  boolean console();
  boolean autoEnter();
  boolean unsettled();
  void unsettled(boolean unsettled);
  int handFilter();
  boolean bothHandsMode();
  void cycleRoundLength();
  void cycleHands();
  /** When the prompts are read out: {@link MainActivity#VOICE_NOW}, {@link MainActivity#VOICE_LATE} or {@link MainActivity#VOICE_OFF}. */
  int voiceWhen();
  void cycleVoice();
  void panelNeeded(String why);
  void returnToPractice();
  boolean midiConnected();
  GuideCue guideCue();
  /** Exact key(s) to light ONLY when the player explicitly taps for a hint or triggers 2-miss rescue. */
  default GuideCue hintCue() { return guideCue(); }
  /** Notifies the host when a hint is shown on the card at the keys (e.g. to mark Staff notes as assisted). */
  default void onHintShown() {}
  /** The key a run goes back to after a slip, as a MIDI note, or -1. */
  int wantedKey();
  KeyboardPrompt keyboardPrompt();
  int roundDone();
  int roundLength();
  int sprintLeftSeconds();
  boolean masteryGlow();
  /** Whether there is to be a lake behind the keys. */
  boolean lake();
  void lake(boolean on);
  int[] keyMastery();
  String[] roundSummary();
  /** How the last round went, or null before one has been played long enough to say, and while one is being played. */
  RoundResult roundResult();
  /** The drill that is chosen: its name, and its number in {@link StatsStore}, or -1 for Mixed review. */
  String drillName();
  int drillMode();
  /** Begins what is on the console's card, or while that is not up, the drill that is chosen. */
  void startRound();
  /** What {@link #startRound} begins, if that is something else than the last round, and otherwise null. */
  String otherRound();
  void speak(String text);
  void chime(int step);
  void milestoneChime(int kind);
  boolean keepBeat();
  void countTick(boolean accent);
  void uiTick(int step);
  void songFanfare(int stars);
  /** A falling star was caught with the key {@code midi}. {@code times} is how often its points now count, where that has just gone up, else 0. */
  void starCaught(int midi, int times);
  /** One went out in the water. */
  void starLost();
  boolean handsRunning();
  boolean guideDismissed();
  void guideDismissed(boolean dismissed);
  boolean rememberKeys();
  void rememberKeys(boolean on);
  boolean headLean();
  void headLean(boolean on);
  boolean deviceQuestions();
  int statusReal();
  HandTracker handTracker();
  void keyLine(HandTracker.KeyLine line);
  void startHands();
  /** Plays a note of a song: how hard, as MIDI has it, and for how many ms. */
  void songTone(int midi, int velocity, int ms);
  /** Plays the note of a key that is struck and not let go. */
  default void songTone(int midi) { songTone(midi, Synth.DEFAULT_VELOCITY, Synth.ALONE); }
  boolean soundOn();
  /** Has {@code band} play along, or nobody where that is null. Returns whether it is heard: where it is not, someone else has to keep its time. */
  boolean band(Band band);
  /** Calibrated audio/MIDI lag in ms for timed song playback (0 when off). */
  default int timingOffsetMs() { return 0; }
  void playKey(int semitone, int whiteIndex);
  void releaseKey(int semitone, int whiteIndex);
  void setLayout(boolean active);
  /** The step of the path the player is on, counted from 1 as all of these are, or 0 when every step is done. */
  int pathStepNumber();
  String stepName(int step);
  /** Whether it has been reached before, whatever has been played since. */
  boolean stepDone(int step);
  /** What is still needed to reach it, in plain coaching English for the console card. */
  String stepLacks(int step);
  /** Compact progress label for the narrow bottom strip while playing Rhythm or Scale drills. */
  default String stepStripNeed(int step) { return stepLacks(step); }
  /** Compact requirement pills showing every check needed to pass this step. */
  default List<StepCheck> stepChecks(int step) { return Collections.emptyList(); }
  /** Active progressive range badge for a staff step (e.g. "Stage 1/3 · C4–G4"), or empty. */
  default String staffStageLabel(int step) { return ""; }
  /** Whether the player has walked through the interactive guide for 1-based [step]. */
  default boolean guideSeen(int step) { return true; }
  /** Marks the interactive guide for 1-based [step] as completed/viewed. */
  default void markGuideSeen(int step) {}
  /** How near it is to its mark, from 0 to 1. */
  float stepNear(int step);
  /** Begins the drill of a step, whichever it is: nothing on the path is locked. */
  void playStep(int step);
  /** Phrases to be played in rhythm, and runs of a scale, for the stage at the keys. */
  RhythmDrill rhythm();
  ScaleDrill scale();
  /** The drill of a step has the keys from here on. */
  void drillOpened(int step);
  /** Has the drill of a step ask for what that is short of, the first time or {@code again}. */
  void setUpDrill(int step, boolean again);
  /** Starts the drill of a step. Or it is over with: what is being played of it is stopped, with nothing judged. */
  void runDrill(int step, boolean on);
  void updateLogCopy();
  void syncStatsCopy();
  /** Closes the app for good, once what it has to write is written; and whether it is at that. */
  void closeApp();
  boolean closing();
  /** Optional opt-in microphone hum pitch monitor. */
  default HumPitchMonitor humPitch() { return null; }
}
