package com.pianoreflex.trainer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {
  private static final String[] WHITE = {"C", "D", "E", "F", "G", "A", "B"};
  private static final int[] SEMI = {0, 2, 4, 5, 7, 9, 11};
  private static final String[] SEMI_NAMES = {"C","C#","D","D#","E","F","F#","G","G#","A","A#","B"};
  private static final String[] FINGERS = {"", "Thumb", "Pointer (Index)", "Middle", "Ring", "Pinky"};

  private static final int REQ_EXPORT = 41, REQ_IMPORT = 42;
  /** How many of the latest reps feed the "current form" tiles, so old slow reps stop dragging them down. */
  private static final int RECENT = 150;

  private boolean running = false, awaiting = false, soundOn = true, voiceOn = false, weakSpots = false;
  private boolean lettersOnly = false;
  private int handFilter = 0, curFinger = 2;
  private boolean curRight = true;
  private String curNote = "F";
  private long startMs = 0L;

  private List<Rep> history = new ArrayList<>();
  private List<Rep> recent = new ArrayList<>();
  private File historyFile;
  private final Random rng = new Random();
  private final Handler ui = new Handler(Looper.getMainLooper());
  private NativeMidiController midi;
  private TextToSpeech tts;
  private boolean ttsOk = false;
  private SharedPreferences prefs;

  private TextView tvMidi, tvHand, tvTimer, tvFinNum, tvFinName, tvNote, tvToast;
  private TextView tvLast, tvAvg, tvHunt, tvAcc, tvBreakdown, tvDaysTitle, tvDays;
  private View fingerCol, arrowLbl, fingerRow;
  private final TextView[] keyCells = new TextView[7];
  private final TextView[] finCells = new TextView[5];
  private Button btnStart, btnSound, btnVoice, btnLabels, btnWeak, btnHand, btnMode;
  private TrainerViews.HandsView handsView;
  private TrainerViews.PianoView pianoView;
  private TrainerViews.TrendView trendView, dayTrendView;

  private final Runnable tick = new Runnable() {
    @Override public void run() {
      if (!running) return;
      if (!awaiting) {
        long el = Math.max(0L, SystemClock.elapsedRealtime() - startMs);
        tvTimer.setText(String.format(Locale.US, "%.2fs", el / 1000.0));
        tvTimer.setTextColor(TrainerViews.tierColor((int) el));
      }
      ui.postDelayed(this, 40L);
    }
  };

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().setStatusBarColor(0xFF0F1117);
    getWindow().setNavigationBarColor(0xFF0F1117);
    prefs = getSharedPreferences("piano_reflex_prefs", MODE_PRIVATE);
    lettersOnly = prefs.getBoolean("lettersOnly", false);
    historyFile = new File(getFilesDir(), "history.csv");
    history = StatsStore.load(historyFile);
    if (prefs.contains("reps")) {
      StatsStore.merge(history, TrainerAudioStore.loadLegacy(prefs));
      if (StatsStore.saveAll(historyFile, history)) prefs.edit().remove("reps").apply();
    }
    tts = new TextToSpeech(this, this);

    ScrollView sc = new ScrollView(this);
    sc.setBackgroundColor(0xFF0F1117); sc.setFillViewport(true);
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(14), dp(12), dp(14), dp(28));
    sc.addView(root);

    LinearLayout hdr = card();
    hdr.addView(lbl("Finger & Key Reflex Trainer", 18, 0xFFF3F5F9, true));
    hdr.addView(lbl("Hand + Finger (1-5) to White Key (A-G) Speed Tracker", 12, 0xFF9AA4B8, false));
    LinearLayout bar = new LinearLayout(this); bar.setPadding(0, dp(10), 0, 0);
    btnStart = btn("Start Practice", 0xFF6366F1, 0xFFFFFFFF);
    btnStart.setOnClickListener(v -> { if (running) stop(); else start(); });
    btnSound = btn("Sound: On", 0xFF212736, 0xFFC7D2FE);
    btnSound.setOnClickListener(v -> { soundOn = !soundOn; btnSound.setText(soundOn ? "Sound: On" : "Sound: Off"); });
    btnVoice = btn("Voice: Off", 0xFF212736, 0xFF9AA4B8);
    btnVoice.setOnClickListener(v -> { voiceOn = !voiceOn; btnVoice.setText(voiceOn ? "Voice: On" : "Voice: Off"); if (voiceOn) speak(); });
    btnLabels = btn("Letters: Off", 0xFF212736, 0xFF9AA4B8);
    btnLabels.setOnClickListener(v -> {
      pianoView.showLabels = !pianoView.showLabels;
      btnLabels.setText(pianoView.showLabels ? "Letters: On" : "Letters: Off");
      pianoView.invalidate();
    });
    gap(bar, btnStart); gap(bar, btnSound); gap(bar, btnVoice); bar.addView(btnLabels);
    hdr.addView(bar);
    btnMode = btn("", 0xFF2B3347, 0xFFE0E7FF);
    btnMode.setOnClickListener(v -> {
      lettersOnly = !lettersOnly;
      prefs.edit().putBoolean("lettersOnly", lettersOnly).apply();
      applyMode(); updateStats(); nextCard();
    });
    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2); mlp.topMargin = dp(8);
    hdr.addView(btnMode, mlp); sec(root, hdr);

    LinearLayout mc = card();
    LinearLayout mr = new LinearLayout(this); mr.setGravity(Gravity.CENTER_VERTICAL);
    tvMidi = lbl("Checking USB/BLE MIDI...", 13, 0xFF38BDF8, true);
    mr.addView(tvMidi, new LinearLayout.LayoutParams(0, -2, 1f));
    Button bScan = btn("Re-Scan", 0xFF212736, 0xFFE2E8F0);
    bScan.setOnClickListener(v -> { if (midi != null) midi.rescan(); });
    Button bTap = btn("Tap Clock", 0xFF2B3347, 0xFFE0E7FF);
    bTap.setOnClickListener(v -> { if (!running) start(); else onInput(curNote, true); });
    gap(mr, bScan); mr.addView(bTap); mc.addView(mr); sec(root, mc);

    LinearLayout pc = card();
    LinearLayout pt = new LinearLayout(this); pt.setGravity(Gravity.CENTER_VERTICAL);
    tvHand = lbl("RIGHT HAND", 13, 0xFFFB923C, true);
    tvHand.setPadding(dp(12), dp(5), dp(12), dp(5));
    pt.addView(tvHand);
    pt.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
    btnHand = btn("Hands: Both", 0xFF212736, 0xFFCBD5E1);
    btnHand.setOnClickListener(v -> {
      handFilter = (handFilter + 1) % 3;
      btnHand.setText(handFilter == 0 ? "Hands: Both" : (handFilter == 1 ? "Right Only" : "Left Only"));
      nextCard();
    });
    gap(pt, btnHand);
    tvTimer = lbl("Ready", 16, 0xFFF3F5F9, true); pt.addView(tvTimer);
    pc.addView(pt);

    LinearLayout mid = new LinearLayout(this); mid.setGravity(Gravity.CENTER); mid.setPadding(0, dp(10), 0, dp(10));
    LinearLayout fc = new LinearLayout(this); fc.setOrientation(LinearLayout.VERTICAL); fc.setGravity(Gravity.CENTER);
    fc.addView(lbl("FINGER", 11, 0xFF9AA4B8, true));
    tvFinNum = lbl("2", 52, 0xFFFB923C, true); fc.addView(tvFinNum);
    tvFinName = lbl("Pointer (Index)", 13, 0xFFCBD5E1, false); fc.addView(tvFinName);

    LinearLayout nc = new LinearLayout(this); nc.setOrientation(LinearLayout.VERTICAL); nc.setGravity(Gravity.CENTER);
    nc.addView(lbl("WHITE KEY", 11, 0xFF9AA4B8, true));
    tvNote = lbl("F", 52, 0xFFF8FAFC, true);
    tvNote.setBackground(bg(0xFF212736, 0x33FFFFFF, dp(16)));
    tvNote.setPadding(dp(24), dp(4), dp(24), dp(4));
    nc.addView(tvNote); nc.addView(lbl("Any Octave", 12, 0xFF9AA4B8, false));

    fingerCol = fc; arrowLbl = lbl("   ->   ", 24, 0xFF64748B, true);
    mid.addView(fc); mid.addView(arrowLbl); mid.addView(nc);
    pc.addView(mid);

    handsView = new TrainerViews.HandsView(this);
    pc.addView(handsView, new LinearLayout.LayoutParams(-1, dp(134)));

    LinearLayout pb = new LinearLayout(this); pb.setGravity(Gravity.CENTER_VERTICAL); pb.setPadding(0, dp(8), 0, 0);
    tvToast = lbl("Plug in GO:KEYS 3 via USB-C or tap Start Practice!", 13, 0xFFE2E8F0, false);
    pb.addView(tvToast, new LinearLayout.LayoutParams(0, -2, 1f));
    btnWeak = btn("Slow Focus: Off", 0xFF212736, 0xFF9AA4B8);
    btnWeak.setOnClickListener(v -> { weakSpots = !weakSpots; btnWeak.setText(weakSpots ? "Slow Focus: On" : "Slow Focus: Off"); });
    gap(pb, btnWeak);
    Button bNext = btn("Next", 0xFF212736, 0xFFE2E8F0); bNext.setOnClickListener(v -> nextCard());
    pb.addView(bNext); pc.addView(pb); sec(root, pc);

    LinearLayout pk = card();
    pk.addView(lbl("2-Octave Landmark Keyboard (C left of 2 black | F left of 3 black)", 12, 0xFF9AA4B8, true));
    pianoView = new TrainerViews.PianoView(this, new TrainerViews.KeyTapListener() {
      @Override public void onWhiteKey(String n) { onInput(n, true); }
      @Override public void onBlackLandmark() { tvToast.setText("Black keys are landmarks — target white keys A-G!"); }
    });
    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(158)); plp.topMargin = dp(8);
    pk.addView(pianoView, plp); sec(root, pk);

    LinearLayout st = card();
    LinearLayout kr = new LinearLayout(this);
    tvLast = kpi(kr, "Last Time"); tvAvg = kpi(kr, "Avg (Last 10)");
    tvHunt = kpi(kr, "Hunting >2.5s"); tvAcc = kpi(kr, "Accuracy");
    st.addView(kr);

    trendView = new TrainerViews.TrendView(this);
    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, dp(114)); tlp.topMargin = dp(10);
    st.addView(trendView, tlp);

    tvBreakdown = lbl("", 12, 0xFF9AA4B8, true);
    st.addView(tvBreakdown);
    LinearLayout nr = new LinearLayout(this); nr.setPadding(0, dp(6), 0, dp(6));
    for (int i = 0; i < 7; i++) {
      keyCells[i] = cell(WHITE[i] + (char) 10 + "-");
      LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
      if (i < 6) clp.rightMargin = dp(4);
      nr.addView(keyCells[i], clp);
    }
    st.addView(nr);

    LinearLayout fr = new LinearLayout(this);
    for (int i = 0; i < 5; i++) {
      finCells[i] = cell("F" + (i + 1) + (char) 10 + "-");
      LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
      if (i < 4) clp.rightMargin = dp(4);
      fr.addView(finCells[i], clp);
    }
    fingerRow = fr; st.addView(fr);

    tvDaysTitle = lbl("", 12, 0xFF9AA4B8, true); tvDaysTitle.setPadding(0, dp(12), 0, 0);
    st.addView(tvDaysTitle);
    dayTrendView = new TrainerViews.TrendView(this);
    dayTrendView.emptyText = "Your daily average appears here after your first session";
    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, dp(104)); dlp.topMargin = dp(6);
    st.addView(dayTrendView, dlp);
    tvDays = lbl("", 11, 0xFFCBD5E1, false); tvDays.setPadding(0, dp(6), 0, 0);
    tvDays.setTypeface(Typeface.MONOSPACE);
    st.addView(tvDays);

    LinearLayout sr = new LinearLayout(this); sr.setPadding(0, dp(10), 0, 0);
    Button bSave = btn("Save File", 0xFF6366F1, 0xFFFFFFFF); bSave.setOnClickListener(v -> exportFile());
    Button bImp = btn("Import", 0xFF212736, 0xFFE2E8F0); bImp.setOnClickListener(v -> importFile());
    Button bShare = btn("Share", 0xFF212736, 0xFFE2E8F0); bShare.setOnClickListener(v -> shareStats());
    Button bRst = btn("Reset", 0xFF212736, 0xFFFB7185); bRst.setOnClickListener(v -> confirmReset());
    gap(sr, bSave); gap(sr, bImp); gap(sr, bShare); sr.addView(bRst);
    st.addView(sr); sec(root, st);

    setContentView(sc);
    applyMode();
    showCard(); updateStats();

    midi = new NativeMidiController(this, new NativeMidiController.Listener() {
      @Override public void onDevicesChanged(List<String> names) {
        if (names.isEmpty()) {
          tvMidi.setText("USB/BLE MIDI Ready — plug GO:KEYS 3 via USB-C (set USB mode to MIDI)");
          tvMidi.setTextColor(0xFF9AA4B8);
        } else {
          tvMidi.setText("MIDI Connected: " + String.join(", ", names));
          tvMidi.setTextColor(0xFF34D399);
        }
      }
      @Override public void onNoteOn(int note, int vel, String dev) {
        String p = SEMI_NAMES[((note % 12) + 12) % 12];
        if (p.contains("#")) { tvToast.setText("MIDI saw " + p + " — target white keys A-G!"); return; }
        onInput(p, false);
      }
    });
    midi.start();
  }

  private void start() {
    running = true; btnStart.setText("Stop Practice"); btnStart.setBackground(bg(0xFFE11D48, 0, dp(99)));
    nextCard(); ui.removeCallbacks(tick); ui.post(tick);
  }

  private void stop() {
    running = false; awaiting = false; ui.removeCallbacks(tick);
    btnStart.setText("Start Practice"); btnStart.setBackground(bg(0xFF6366F1, 0, dp(99)));
    tvTimer.setText("Paused"); tvTimer.setTextColor(0xFF9AA4B8);
  }

  private void nextCard() {
    awaiting = false;
    boolean nr = handFilter == 1 || (handFilter == 0 && rng.nextBoolean());
    if (handFilter == 2) nr = false;
    int nf = 1 + rng.nextInt(5);
    String nn = pickNote();
    if ((lettersOnly || (nr == curRight && nf == curFinger)) && nn.equals(curNote)) nn = WHITE[(idxOf(nn) + 1 + rng.nextInt(6)) % 7];
    curRight = nr; curFinger = nf; curNote = nn;
    startMs = SystemClock.elapsedRealtime();
    showCard(); speak();
  }

  private String pickNote() {
    if (!weakSpots || recent.isEmpty()) return WHITE[rng.nextInt(7)];
    double[] w = new double[7]; double tot = 0;
    for (int i = 0; i < 7; i++) { int a = TrainerAudioStore.avgNote(recent, WHITE[i]); w[i] = (a == 0 || a > 2200) ? 3.2 : 1.0; tot += w[i]; }
    double r = rng.nextDouble() * tot;
    for (int i = 0; i < 7; i++) { r -= w[i]; if (r <= 0) return WHITE[i]; }
    return WHITE[0];
  }

  private void applyMode() {
    int vis = lettersOnly ? View.GONE : View.VISIBLE;
    btnMode.setText(lettersOnly ? "Mode: Letters Only (tap for Finger + Key)" : "Mode: Finger + Key (tap for Letters Only)");
    tvHand.setVisibility(vis); btnHand.setVisibility(vis); fingerCol.setVisibility(vis); arrowLbl.setVisibility(vis);
    handsView.setVisibility(vis); fingerRow.setVisibility(vis);
    tvBreakdown.setText(lettersOnly ? "Avg Speed by White Key (recent)" : "Avg Speed by White Key & Finger (recent)");
  }

  private void record(boolean ok, int el) {
    Rep r = new Rep(System.currentTimeMillis(), curRight, lettersOnly ? 0 : curFinger, curNote, el, ok);
    history.add(r);
    if (!StatsStore.append(historyFile, r)) StatsStore.saveAll(historyFile, history);
    updateStats();
  }

  private void showCard() {
    tvHand.setText(curRight ? "RIGHT HAND" : "LEFT HAND");
    int c = curRight ? 0xFFFB923C : 0xFF38BDF8;
    tvHand.setTextColor(c); tvHand.setBackground(bg(curRight ? 0x28FB923C : 0x2838BDF8, c, dp(99)));
    tvFinNum.setText(String.valueOf(curFinger)); tvFinNum.setTextColor(c);
    tvFinName.setText(FINGERS[curFinger]); tvNote.setText(curNote);
    handsView.curRight = curRight; handsView.curFinger = curFinger; handsView.invalidate();
  }

  private void onInput(String note, boolean synth) {
    int semi = SEMI[Math.max(0, idxOf(note))];
    if (!running) {
      if (synth && soundOn) TrainerAudioStore.playTone(60 + semi, false);
      pianoView.flashKey(note, true);
      tvToast.setText("Played " + note + " — tap Start Practice to time your speed!");
      return;
    }
    if (awaiting) return;
    int el = (int) Math.max(80L, SystemClock.elapsedRealtime() - startMs);
    boolean ok = note.equals(curNote);
    pianoView.flashKey(note, ok);
    if (ok) {
      if (synth && soundOn) TrainerAudioStore.playTone(60 + semi, false);
      awaiting = true;
      record(true, el);
      String tier = el < 1200 ? "Instant!" : (el <= 2500 ? "Getting Quick" : "Still Hunting");
      tvTimer.setText(String.format(Locale.US, "%.2fs", el / 1000.0));
      tvTimer.setTextColor(TrainerViews.tierColor(el));
      tvToast.setText(lettersOnly
          ? String.format(Locale.US, "%s in %.2fs (%s)", curNote, el / 1000.0, tier)
          : String.format(Locale.US, "%s %d -> %s in %.2fs (%s)", curRight ? "RH" : "LH", curFinger, curNote, el / 1000.0, tier));
      ui.postDelayed(() -> { if (running) nextCard(); }, 460L);
    } else {
      if (soundOn) TrainerAudioStore.playTone(48 + semi, true);
      record(false, el);
      tvToast.setText("That was " + note + " — find " + curNote + (lettersOnly ? "!" : " with " + (curRight ? "Right " : "Left ") + "Finger " + curFinger + "!"));
    }
  }

  private void updateStats() {
    List<Rep> mine = StatsStore.forMode(history, lettersOnly);
    recent = new ArrayList<>(mine.subList(Math.max(0, mine.size() - RECENT), mine.size()));
    List<Rep> ok = new ArrayList<>(); List<Integer> ms = new ArrayList<>();
    for (Rep r : recent) if (r.correct) { ok.add(r); ms.add(r.ms); }
    if (ok.isEmpty()) { tvLast.setText("-"); tvAvg.setText("-"); tvHunt.setText("-"); }
    else {
      Rep last = ok.get(ok.size() - 1);
      tvLast.setText(String.format(Locale.US, "%.2fs", last.ms / 1000.0));
      tvLast.setTextColor(TrainerViews.tierColor(last.ms));
      int n10 = Math.min(10, ok.size()); long s10 = 0;
      for (int i = ok.size() - n10; i < ok.size(); i++) s10 += ok.get(i).ms;
      tvAvg.setText(String.format(Locale.US, "%.2fs", (s10 / n10) / 1000.0));
      int n20 = Math.min(20, ok.size()), h = 0;
      for (int i = ok.size() - n20; i < ok.size(); i++) if (ok.get(i).ms > 2500) h++;
      tvHunt.setText((h * 100 / n20) + "%");
    }
    tvAcc.setText(recent.isEmpty() ? "-" : (ok.size() * 100 / recent.size()) + "%");
    for (int i = 0; i < 7; i++) {
      int a = TrainerAudioStore.avgNote(recent, WHITE[i]);
      keyCells[i].setText(a == 0 ? WHITE[i] + (char) 10 + "-" : String.format(Locale.US, "%s%c%.1fs", WHITE[i], (char) 10, a / 1000.0));
      keyCells[i].setBackground(bg(a == 0 ? 0xFF212736 : tierBg(a), 0x22FFFFFF, dp(8)));
    }
    for (int f = 1; f <= 5; f++) {
      int a = TrainerAudioStore.avgFinger(recent, f);
      finCells[f - 1].setText(a == 0 ? "F" + f + (char) 10 + "-" : String.format(Locale.US, "F%d%c%.1fs", f, (char) 10, a / 1000.0));
      finCells[f - 1].setBackground(bg(a == 0 ? 0xFF212736 : tierBg(a), 0x22FFFFFF, dp(8)));
    }
    trendView.setRecentMs(new ArrayList<>(ms.subList(Math.max(0, ms.size() - 25), ms.size())));

    List<StatsStore.Day> days = StatsStore.days(mine);
    tvDaysTitle.setText(String.format(Locale.US, "Progress Over Time — %s (%d presses, %d days)",
        lettersOnly ? "Letters Only" : "Finger + Key", mine.size(), days.size()));
    List<Integer> dayAvg = new ArrayList<>();
    for (int i = Math.max(0, days.size() - 30); i < days.size(); i++) if (days.get(i).correct > 0) dayAvg.add(days.get(i).avgMs());
    dayTrendView.setRecentMs(dayAvg);
    StringBuilder sb = new StringBuilder();
    for (int i = days.size() - 1; i >= Math.max(0, days.size() - 7); i--) {
      StatsStore.Day d = days.get(i);
      if (sb.length() > 0) sb.append((char) 10);
      sb.append(String.format(Locale.US, "%s  %4d presses  avg %s  %3d%%", d.date, d.reps,
          d.correct == 0 ? "  -  " : String.format(Locale.US, "%.2fs", d.avgMs() / 1000.0), d.accuracy()));
    }
    tvDays.setText(sb.length() == 0 ? "No saved practice in this mode yet." : sb.toString());
  }

  private void exportFile() {
    if (history.isEmpty()) { tvToast.setText("Nothing to save yet — play a few keys first."); return; }
    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
    i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("text/csv");
    i.putExtra(Intent.EXTRA_TITLE, "piano-reflex-stats-" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()) + ".csv");
    try { startActivityForResult(i, REQ_EXPORT); } catch (Exception e) { tvToast.setText("No file picker available on this device."); }
  }

  private void importFile() {
    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("*/*");
    try { startActivityForResult(i, REQ_IMPORT); } catch (Exception e) { tvToast.setText("No file picker available on this device."); }
  }

  private void shareStats() {
    if (history.isEmpty()) { tvToast.setText("Nothing to share yet — play a few keys first."); return; }
    Intent i = new Intent(Intent.ACTION_SEND); i.setType("text/plain");
    i.putExtra(Intent.EXTRA_SUBJECT, "Piano Finger Reflex Trainer stats");
    i.putExtra(Intent.EXTRA_TEXT, StatsStore.shareText(history, 2000));
    startActivity(Intent.createChooser(i, "Share stats"));
  }

  private void confirmReset() {
    if (history.isEmpty()) { tvToast.setText("No stats to clear."); return; }
    new AlertDialog.Builder(this)
        .setTitle("Delete all saved stats?")
        .setMessage("This removes all " + history.size() + " saved presses from both modes. Use Save File first if you want a copy.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Delete", (d, w) -> {
          history.clear(); StatsStore.saveAll(historyFile, history); updateStats(); tvToast.setText("Stats cleared.");
        })
        .show();
  }

  @Override protected void onActivityResult(int req, int res, Intent data) {
    super.onActivityResult(req, res, data);
    if (res != RESULT_OK || data == null || data.getData() == null) return;
    final Uri uri = data.getData();
    if (req == REQ_EXPORT) {
      final List<Rep> snap = new ArrayList<>(history);
      new Thread(() -> {
        String msg;
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
          StatsStore.write(out, snap);
          msg = "Saved " + snap.size() + " presses to file.";
        } catch (Exception e) { msg = "Could not save the file."; }
        final String m = msg;
        ui.post(() -> tvToast.setText(m));
      }).start();
    } else if (req == REQ_IMPORT) {
      new Thread(() -> {
        List<Rep> in = null;
        try (InputStream is = getContentResolver().openInputStream(uri)) { in = StatsStore.read(is); } catch (Exception ignored) {}
        final List<Rep> got = in;
        ui.post(() -> {
          if (got == null) { tvToast.setText("Could not read that file."); return; }
          if (got.isEmpty()) { tvToast.setText("No stats found in that file — pick a CSV saved by this app."); return; }
          int added = StatsStore.merge(history, got);
          if (added > 0) StatsStore.saveAll(historyFile, history);
          updateStats();
          tvToast.setText("Imported " + added + " new presses (" + (got.size() - added) + " already here).");
        });
      }).start();
    }
  }


  private void speak() {
    if (voiceOn && ttsOk && tts != null) tts.speak(lettersOnly ? curNote : (curRight ? "Right " : "Left ") + curFinger + ", " + curNote, TextToSpeech.QUEUE_FLUSH, null, "p");
  }

  @Override public void onInit(int s) {
    if (s == TextToSpeech.SUCCESS && tts != null) { tts.setLanguage(Locale.US); tts.setSpeechRate(1.1f); ttsOk = true; }
  }

  @Override protected void onDestroy() {
    ui.removeCallbacks(tick); if (midi != null) midi.close();
    if (tts != null) { tts.stop(); tts.shutdown(); }
    super.onDestroy();
  }

  private int idxOf(String n) { for (int i = 0; i < 7; i++) if (WHITE[i].equals(n)) return i; return 0; }
  private int tierBg(int m) { return m < 1200 ? 0x2634D399 : (m <= 2500 ? 0x26FBBF24 : 0x28FB7185); }
  private int dp(float v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics())); }
  private GradientDrawable bg(int fill, int strk, int rad) {
    GradientDrawable d = new GradientDrawable(); d.setColor(fill); d.setCornerRadius(rad);
    if (strk != 0) d.setStroke(dp(1), strk);
    return d;
  }
  private LinearLayout card() {
    LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL);
    l.setBackground(bg(0xFF181C26, 0x18FFFFFF, dp(14))); int p = dp(12); l.setPadding(p, p, p, p); return l;
  }
  private void sec(LinearLayout r, View c) {
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(10); r.addView(c, lp);
  }
  private void gap(LinearLayout r, View v) {
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(6); r.addView(v, lp);
  }
  private TextView lbl(String t, float sp, int c, boolean b) {
    TextView tv = new TextView(this); tv.setText(t); tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); tv.setTextColor(c);
    if (b) tv.setTypeface(Typeface.DEFAULT_BOLD);
    return tv;
  }
  private Button btn(String t, int fill, int fg) {
    Button b = new Button(this); b.setAllCaps(false); b.setText(t); b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    b.setTextColor(fg); b.setBackground(bg(fill, 0x22FFFFFF, dp(99)));
    b.setMinimumHeight(0); b.setMinHeight(0); b.setMinimumWidth(0); b.setMinWidth(0);
    b.setPadding(dp(11), dp(6), dp(11), dp(6)); return b;
  }
  private TextView kpi(LinearLayout r, String name) {
    LinearLayout bx = new LinearLayout(this); bx.setOrientation(LinearLayout.VERTICAL);
    bx.setBackground(bg(0xFF212736, 0x18FFFFFF, dp(10))); bx.setPadding(dp(8), dp(8), dp(8), dp(8));
    bx.addView(lbl(name, 10, 0xFF9AA4B8, true)); TextView v = lbl("-", 16, 0xFFF3F5F9, true); bx.addView(v);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f); lp.rightMargin = dp(4); r.addView(bx, lp); return v;
  }
  private TextView cell(String t) {
    TextView tv = lbl(t, 11, 0xFFF3F5F9, true); tv.setGravity(Gravity.CENTER);
    tv.setBackground(bg(0xFF212736, 0x22FFFFFF, dp(8))); tv.setPadding(dp(2), dp(5), dp(2), dp(5)); return tv;
  }
}
