package com.pianoreflex.trainer;

import android.os.SystemClock;
import android.view.View;
import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.Collections;
import java.util.List;

/** Bridges {@link StudioHost} calls from the spatial studio back onto {@link MainActivity}. */
final class StudioBridge implements StudioHost {
  private final MainActivity a;
  /** C2 and C7, the ends of a piano with five octaves, in white keys. */
  private static final int LOW_WHITE = StudioKeys.whiteIndex(36), HIGH_WHITE = StudioKeys.whiteIndex(96);

  StudioBridge(MainActivity activity) { this.a = activity; }

  @Override public boolean roundRunning() { return a.practice.running; }

  @Override public kotlin.Pair<Integer, Integer> today() { return new kotlin.Pair<>(a.todayCount, a.dailyGoal); }

  @Override public boolean console() { return a.prefs.getBoolean("spatialConsole", true); }

  @Override public boolean autoEnter() { return a.prefs.getBoolean("autoEnterStudio", true); }

  @Override public boolean unsettled() { return a.prefs.getBoolean("studioUnsettled", false); }

  /** Saved at once, not in the background: what closes the app may do so before a background save is done. */
  @Override @android.annotation.SuppressLint("ApplySharedPref")
  public void unsettled(boolean unsettled) {
    if (unsettled() != unsettled) a.prefs.edit().putBoolean("studioUnsettled", unsettled).commit();
  }

  @Override public int handFilter() { return a.handFilter; }

  @Override public boolean bothHandsMode() { return !a.mixedReview && a.bothHands; }

  @Override public void cycleRoundLength() {
    if (a.practice.running) return;
    final int[] rounds = {10, 20, 30, MainActivity.SPRINT_60, 0};
    int next = (MainActivity.indexOf(rounds, a.roundLength, 1) + 1) % rounds.length;
    if (a.roundChoices != null && a.roundChoices.getChildCount() > next) {
      a.roundChoices.check(a.roundChoices.getChildAt(next).getId());
    } else {
      a.roundLength = rounds[next];
      a.prefs.edit().putInt("roundLength", a.roundLength).apply();
      a.updateRoundHeader();
    }
    if (a.studio != null) a.studio.updateCue();
  }

  @Override public void cycleHands() {
    if (a.practice.running || a.bothHands) return;
    int next = (a.handFilter + 1) % 3;
    if (a.handsChoices != null && a.handsChoices.getChildCount() > next) {
      a.handsChoices.check(a.handsChoices.getChildAt(next).getId());
    } else {
      a.handFilter = next;
      a.prefs.edit().putInt("handFilter", a.handFilter).apply();
    }
    if (a.studio != null) a.studio.updateCue();
  }

  @Override public int voiceWhen() { return a.voiceWhen(); }

  @Override public void cycleVoice() {
    if (a.practice.running) return;
    int next = (a.voiceWhen() + 1) % 3;
    if (a.voiceChoices != null && a.voiceChoices.getChildCount() > next) a.voiceChoices.check(a.voiceChoices.getChildAt(next).getId());
    else a.setVoiceWhen(next);
  }

  @Override public void panelNeeded(String why) { if (a.studio != null) a.studio.showPanel(why); }

  @Override public void returnToPractice() {
    if (a.currentPage != R.id.nav_practice) a.nav.setSelectedItemId(R.id.nav_practice);
  }

  @Override public boolean midiConnected() { return a.studioMidiConnected; }

  @Override public GuideCue guideCue() {
    if (!a.practice.running) return GuideCue.Endpoints.INSTANCE;
    if (a.practice.awaiting) return GuideCue.Clear.INSTANCE;
    // A light on the key would read the staff for the player.
    if (a.promptStaffNotes()) return GuideCue.Clear.INSTANCE;
    if (a.promptBlackKeys()) return new GuideCue.Black(StatsStore.noteSemitone(a.practice.curNote));
    if (!a.mixedReview && a.holdPlay && !a.practice.holdDown) return new GuideCue.Note(PracticeRound.idxOf(a.practice.holdNote), 0, -1);
    int degree = PracticeRound.idxOf(a.practice.curNote);
    if (!a.mixedReview && a.runs) {
      RunJudge run = a.practice.run;
      if (run.getStep() == 0) return new GuideCue.Note(degree, reach(run), -1);
      return run.getFirst() < 1000 ? GuideCue.Clear.INSTANCE : new GuideCue.Single(run.getFirst() - 1000 + run.getNext());
    }
    int played = !a.mixedReview && a.bothHands && a.practice.firstKey >= 1000 ? a.practice.firstKey - 1000 : -1;
    return new GuideCue.Note(degree, 0, played);
  }

  @Override public GuideCue hintCue() {
    if (!a.practice.running || a.practice.awaiting) return GuideCue.Clear.INSTANCE;
    if (a.promptStaffNotes()) {
      if (!a.mixedReview && a.staffNotes && a.staffPairs && a.practice.curPair != null) {
        return new GuideCue.PairMidi(a.practice.curPair.lowMidi, a.practice.curPair.highMidi);
      }
      if (a.practice.curMidi >= 0) {
        return new GuideCue.Anchors(Collections.singletonList(a.practice.curMidi));
      }
      return GuideCue.Clear.INSTANCE;
    }
    return guideCue();
  }

  @Override public void onHintShown() { a.onStaffHintShown(); }

  /** How far a run goes from its first key, up being positive. */
  private int reach(RunJudge run) { return a.practice.curRight ? run.getWay().getReach() : -run.getWay().getReach(); }

  @Override public int wantedKey() {
    RunJudge run = a.practice.run;
    if (!a.practice.running || a.practice.awaiting || a.mixedReview || !a.runs || !run.getBack()) return -1;
    if (run.getFirst() >= 1000) return StudioKeys.semitoneOfWhite(run.getFirst() - 1000);
    // It never was begun: the nearest place where it could be, on the five octaves that a piano for a table has.
    int stray = run.getStray(), degree = PracticeRound.idxOf(a.practice.curNote), over = reach(run);
    if (stray < 1000) return -1;
    int near = stray < 2000 ? stray - 1000 : StudioKeys.whiteIndex(stray - 2001);
    int wanted = -1;
    for (int white = LOW_WHITE + degree; white <= HIGH_WHITE; white += 7) {
      if (white + over < LOW_WHITE || white + over > HIGH_WHITE) continue;
      if (wanted < 0 || Math.abs(white - near) < Math.abs(wanted - near)) wanted = white;
    }
    return wanted < 0 ? -1 : StudioKeys.semitoneOfWhite(wanted);
  }

  @Override public KeyboardPrompt keyboardPrompt() {
    if (!a.practice.running || a.practice.awaiting) return null;
    boolean curStaff = a.promptStaffNotes();
    boolean curNoFinger = a.promptNoFinger();
    boolean curRuns = !a.mixedReview && a.runs;
    boolean curBoth = !a.mixedReview && a.bothHands;
    boolean curHold = !a.mixedReview && a.holdPlay;
    boolean curPairs = !a.mixedReview && a.staffNotes && a.staffPairs && a.practice.curPair != null;
    boolean back = curRuns && a.practice.run.getBack();
    int step = curRuns ? a.practice.run.getStep() : 0;
    // On the staff the note is drawn, and its letter is what the player is working out.
    String note = curStaff ? "" : StatsStore.noteDisplay(a.practice.curNote);
    String hand = back ? a.getString(R.string.run_back, note)
        : a.getString(curBoth ? (a.practice.firstKey == PracticeRound.NO_KEY ? R.string.hand_both : R.string.guide_other_hand)
        : curRuns ? a.runName()
        : a.practice.curRight ? R.string.hand_right : R.string.hand_left);
    String[] fingerNames = a.getResources().getStringArray(R.array.finger_names);
    if (curPairs) {
      StaffPair p = a.practice.curPair;
      int pairStage = a.staffPairStage();
      boolean pairAnchors = a.staffLandmarks && pairStage < StaffCoach.STAGE_FULL;
      if (curNoFinger) {
        String cue = pairStage == StaffCoach.STAGE_ANCHOR
            ? StaffPairs.intervalCue(a.getResources(), p.lowMidi, p.highMidi) : "";
        return new KeyboardPrompt("", hand, cue, KeyboardPrompt.RIGHT, 0, "",
            0, null, "", 0, false, p.lowMidi, p.highMidi, 0, false, a.staffLandmarks, pairAnchors, false, 0);
      }
      String pairName = fingerNames[p.highFinger - 1] + " \u00B7 " + fingerNames[p.lowFinger - 1];
      String detail = a.getString(R.string.guide_finger, p.lowFinger, pairName);
      return new KeyboardPrompt("", hand, detail, KeyboardPrompt.RIGHT, p.lowFinger, pairName,
          0, null, "", 0, false, p.lowMidi, p.highMidi, p.highFinger, false, a.staffLandmarks, pairAnchors, false, 0);
    }
    RunJudge.Way way = curRuns ? a.practice.run.getWay() : null;
    int finger = curRuns ? way.finger[step] : a.practice.curFinger;
    String fingerName = fingerNames[finger - 1];
    String detail = curNoFinger ? (a.mixedReview ? a.mixedDrillLabel(a.practice.activeMode) : "")
        : a.getString(R.string.guide_finger, finger, fingerName);
    boolean staffAnchors = curStaff && a.staffLandmarks && a.staffStage(a.practice.curBass) < StaffCoach.STAGE_FULL;
    return new KeyboardPrompt(note, hand, detail, curBoth ? KeyboardPrompt.BOTH : a.practice.curRight ? KeyboardPrompt.RIGHT : KeyboardPrompt.LEFT,
        curNoFinger ? 0 : finger, curNoFinger ? "" : fingerName, step, way,
        curHold ? StatsStore.noteDisplay(a.practice.holdNote) : "", curHold ? a.practice.holdFinger : 0, curHold && a.practice.holdDown,
        curStaff ? a.practice.curMidi : -1, -1, 0, curStaff && a.practice.curBass, a.staffLandmarks, staffAnchors, back,
        curRuns ? a.practice.runPaceMs / (RunJudge.Way.WHOLE.getKeys() - 1) : 0);
  }

  @Override public int roundDone() { return a.round.done; }

  @Override public int roundLength() { return a.activeLength(); }

  @Override public int sprintLeftSeconds() {
    if (!a.isSprint() || !a.practice.running) return 0;
    return Math.max(0, (int) ((a.sprintEndMs - SystemClock.elapsedRealtime() + 999L) / 1000L));
  }

  @Override public boolean lake() { return a.prefs.getBoolean("lake", true); }

  @Override public void lake(boolean on) { a.prefs.edit().putBoolean("lake", on).apply(); }

  @Override public boolean masteryGlow() { return a.prefs.getBoolean("masteryGlow", true); }

  @Override public int[] keyMastery() {
    List<Rep> forMode = StatsStore.forMode(a.history, a.mode());
    int[] levels = new int[7];
    if (a.mixedReview || a.blackKeys || a.staffNotes) return levels;
    for (int i = 0; i < 7; i++) levels[i] = Progress.mastery(forMode, PracticeRound.WHITE[i]).level;
    return levels;
  }

  @Override public String[] roundSummary() { return a.roundLine; }

  @Override public RoundResult roundResult() { return a.roundResult; }

  @Override public String drillName() { return a.drillName(); }

  @Override public int drillMode() { return a.mixedReview ? -1 : a.activeHistoryMode(); }

  @Override public void startRound() { if (!a.practice.running && (a.studio == null || !a.studio.play())) a.btnStart.performClick(); }

  @Override public String otherRound() {
    String offered = a.studio == null ? null : a.studio.offered();
    if (offered == null) offered = a.drillName();
    return a.roundDrill == null || offered.equals(a.roundDrill) ? null : offered;
  }

  @Override public void speak(String text) {
    if (a.voiceOn) a.voice.tell(text, false);
  }

  @Override public void chime(int step) {
    if (!a.soundOn) return;
    int[] rising = {84, 88, 91};
    for (int i = 0; i <= step && i < rising.length; i++) {
      final int pitch = rising[i];
      a.ui.postDelayed(() -> {
        if (!a.soundOn) return;
        if (a.studio == null || !a.studio.playSpatialCue(-1, pitch, SpatialKeyAudio.Cue.CHIME)) a.audio.chime(pitch);
      }, i * 85L);
    }
  }

  @Override public void milestoneChime(int kind) {
    if (!a.soundOn) return;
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
      a.afterAnswer(() -> {
        if (!a.soundOn) return;
        if (a.studio == null || !a.studio.playSpatialCue(-1, pitch, SpatialKeyAudio.Cue.CHIME)) a.audio.chime(pitch);
      }, i * stepMs);
    }
  }

  void handNudge(int pitch, int anchorMidi) {
    if (!a.soundOn) return;
    if (a.studio == null || !a.studio.playSpatialCue(anchorMidi, pitch, SpatialKeyAudio.Cue.HAND_NUDGE)) {
      a.audio.handNudge(pitch);
    }
  }

  @Override public boolean keepBeat() { return a.soundOn && a.metronome == 2; }

  @Override public void countTick(boolean accent) {
    if (a.soundOn && a.metronome != 0) a.audio.woodblock(accent ? 84 : 76);
  }

  @Override public void uiTick(int step) {
    if (a.soundOn) a.audio.uiTick(82 + step);
  }

  /** A chime and its octave for each star, as it lights up on the card and its firework opens, and a last one after all three. */
  @Override public void songFanfare(int stars) {
    if (!a.soundOn) return;
    final int[] chord = {72, 76, 79};
    for (int i = 0; i < Math.min(stars, chord.length); i++) {
      chimeIn(chord[i], Fireworks.opensAt(i));
      chimeIn(chord[i] + 12, Fireworks.opensAt(i) + 90L);
    }
    if (stars >= chord.length) chimeIn(96, Fireworks.opensAt(2) + 180L);
  }

  /** The note that was played, up where bells are, so that it rings with the piano; and over it the next step of a rising chord. */
  @Override public void starCaught(int midi, int times) {
    if (!a.soundOn) return;
    final int bell = 84 + Math.floorMod(midi, 12);
    a.audio.chime(bell);
    if (times > 0) {
      chimeIn(bell + 12, 90L);
      chimeIn(bell + 19, 180L);
    }
  }

  @Override public void starLost() {
    if (!a.soundOn) return;
    a.audio.miss(43);
    a.ui.postDelayed(() -> { if (a.soundOn) a.audio.miss(36); }, 130L);
  }

  private void chimeIn(int pitch, long ms) {
    a.ui.postDelayed(() -> {
      if (!a.soundOn) return;
      if (a.studio == null || !a.studio.playSpatialCue(pitch, pitch, SpatialKeyAudio.Cue.CHIME)) a.audio.chime(pitch);
    }, ms);
  }

  @Override public boolean handsRunning() { return a.handsRunning(); }

  @Override public boolean guideDismissed() { return a.prefs.getBoolean("guideDismissed", false); }

  @Override public void guideDismissed(boolean dismissed) { a.prefs.edit().putBoolean("guideDismissed", dismissed).apply(); }

  @Override public boolean rememberKeys() { return a.prefs.getBoolean("rememberKeys", true); }

  @Override public void rememberKeys(boolean on) {
    a.prefs.edit().putBoolean("rememberKeys", on).apply();
    if (a.rememberKeysSwitch != null) a.rememberKeysSwitch.setChecked(on);
  }

  @Override public boolean headLean() { return a.prefs.getBoolean("headLean", true); }

  @Override public void headLean(boolean on) {
    a.prefs.edit().putBoolean("headLean", on).apply();
    if (a.headLeanSwitch != null) a.headLeanSwitch.setChecked(on);
  }

  @Override public boolean deviceQuestions() { return a.prefs.getBoolean(DeviceQuestions.PREF_ENABLED, true); }

  @Override public int statusReal() {
    return !a.hands.getLearning() ? R.string.studio_status_real_by_hand
        : guideDismissed() ? R.string.studio_status_real_removed : R.string.studio_status_real;
  }

  @Override public HandTracker handTracker() { return a.hands; }

  @Override public void closeApp() { a.closeApp(); }

  @Override public boolean closing() { return a.closing(); }

  @Override public void keyLine(HandTracker.KeyLine line) {
    a.hands.setKeyLine(line);
    MainActivity.log(line == null ? "hands are no longer checked against keys lined up by hand"
        : "the hand over a played key can now be told from the keys lined up by hand");
  }

  @Override public void startHands() { a.startStudioHands(); }

  @Override public void songTone(int midi, int velocity, int ms) {
    if (!a.soundOn) return;
    if (a.studio == null || !a.studio.playSpatialCue(midi, midi, SpatialKeyAudio.Cue.PIANO, velocity, ms)) a.audio.note(midi, velocity, ms);
  }

  @Override public boolean soundOn() { return a.soundOn; }

  @Override public boolean band(Band band) { return a.audio.band(a.soundOn ? band : null) && a.soundOn && band != null; }

  @Override public int timingOffsetMs() { return a.timingOffsetMs; }

  @Override public void playKey(int semitone, int whiteIndex) { a.playStudioKey(semitone, whiteIndex); }

  void dispatchKey(int semitone, int whiteIndex) {
    if (a.currentPage != R.id.nav_practice || !a.studioActive) return;
    if (a.humPitch != null) a.humPitch.noteOn(60 + semitone);
    if (a.studio != null && a.studio.virtualPress(60 + semitone, SystemClock.elapsedRealtime())) return;
    if (whiteIndex < 0) {
      if (a.promptBlackKeys()) {
        a.onInput(a.practice.blackNameForPrompt(semitone), semitone, true, semitone, -1, SystemClock.elapsedRealtime());
      } else {
        if (a.studio != null && a.practice.running && !a.practice.awaiting) a.studio.flashSemitone(semitone, false);
        a.playBlackKey(semitone);
      }
    } else a.onInput(PracticeRound.WHITE[whiteIndex % 7], whiteIndex, true, whiteIndex, -1, SystemClock.elapsedRealtime());
  }

  @Override public void releaseKey(int semitone, int whiteIndex) {
    if (a.currentPage != R.id.nav_practice || !a.studioActive) return;
    if (a.humPitch != null) a.humPitch.noteOff(60 + semitone);
    if (whiteIndex < 0) return;
    a.onKeyReleased(60 + semitone, SystemClock.elapsedRealtime(), true);
  }

  @Override public void setLayout(boolean active) {
    if (a.studioActive == active) return;
    a.studioActive = active;
    a.pianoCard.setVisibility(active ? View.GONE : View.VISIBLE);
    a.arranged = false;
    a.adapt(a.root.getWidth(), a.pages.getHeight() - a.pages.getPaddingTop() - a.pages.getPaddingBottom());
    a.updateFloatingPitchOverlay();
  }

  @Override public int pathStepNumber() { int step = a.pathStep(); return step >= LessonPath.STEPS ? 0 : step + 1; }

  @Override public String stepName(int step) { return a.stepLabel(step - 1); }

  @Override public boolean stepDone(int step) { return a.stepDone(step - 1); }

  @Override public String stepLacks(int step) { return a.stepLacks(step - 1); }

  @Override public String stepStripNeed(int step) { return a.stepStripNeed(step - 1); }

  @Override public List<StepCheck> stepChecks(int step) { return a.stepChecks(step - 1); }

  @Override public String staffStageLabel(int step) {
    if (step == 5) {
      int stage = a.staffStage(false);
      return stage < StaffCoach.STAGE_FULL ? StaffCoach.stageBadge(a.getResources(), false, stage, false) : "";
    }
    if (step == 6) {
      int stage = a.staffPairStage();
      return stage < StaffCoach.STAGE_FULL ? StaffCoach.pairStageBadge(a.getResources(), stage) : "";
    }
    if (step == 8) {
      int stage = a.staffStage(true);
      return stage < StaffCoach.STAGE_FULL ? StaffCoach.stageBadge(a.getResources(), true, stage, a.staffLow) : "";
    }
    return "";
  }

  @Override public boolean guideSeen(int step) { return a.guideSeen(step); }

  @Override public void markGuideSeen(int step) { a.markGuideSeen(step); }

  @Override public float stepNear(int step) { return a.stepNear(step - 1); }

  @Override public void playStep(int step) { a.goToStep(step - 1); }

  @Override public RhythmDrill rhythm() { return a.rhythm; }

  @Override public ScaleDrill scale() { return a.scale; }

  @Override public void drillOpened(int step) { a.drillOpened(step - 1); }

  @Override public void setUpDrill(int step, boolean again) { a.setUpDrill(step - 1, again); }

  @Override public void runDrill(int step, boolean on) { a.runDrill(step - 1, on); }

  @Override public void updateLogCopy() { a.updateLogCopy(); }

  @Override public void syncStatsCopy() { a.syncStatsCopy(); }

  @Override public HumPitchMonitor humPitch() { return a.humPitch; }
}
