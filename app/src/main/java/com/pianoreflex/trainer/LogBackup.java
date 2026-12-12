package com.pianoreflex.trainer;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.view.View;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.core.app.ShareCompat;
import androidx.core.content.FileProvider;
import com.google.android.material.button.MaterialButton;
import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/** The diagnostic record on its way out of the app: copied, shared, or kept up to date in a file of the player's choosing. */
final class LogBackup {
  private static final String PREF_COPY = "logCopy", PREF_NAME = "logCopyName", PREF_UPDATED = "logCopyUpdated";
  private static final int CLIP_CHARS = 150000;

  private final Activity activity;
  private final BackupHost host;
  private final SharedPreferences prefs;
  private final ExecutorService io, copies;
  private final Handler ui;
  private MaterialButton button;
  private TextView line;

  LogBackup(Activity activity, BackupHost host, SharedPreferences prefs, ExecutorService io, ExecutorService copies, Handler ui) {
    this.activity = activity;
    this.host = host;
    this.prefs = prefs;
    this.io = io;
    this.copies = copies;
    this.ui = ui;
  }

  /** The Settings button that starts and stops the saved copy, and the line under it that says how it is going. */
  void bind(MaterialButton button, TextView line) {
    this.button = button;
    this.line = line;
  }

  void copy() {
    DiagLog record = DiagLog.shared();
    String top = DiagnosticReport.withUncleanExit(host.diagnosticHeader(), record == null ? null : record.uncleanExitReport());
    String text = top + (record == null ? "" : record.text());
    // The clipboard has a size limit. The newest part is the part that matters.
    if (text.length() > CLIP_CHARS) {
      int split = top.indexOf(DiagnosticReport.LOG_MARKER);
      String prefix = split >= 0 ? top.substring(0, split + 1) : text.substring(0, text.indexOf("----"));
      text = prefix + "---- the newest part only ----\n" + text.substring(text.length() - CLIP_CHARS);
    }
    ClipboardManager cm = activity.getSystemService(ClipboardManager.class);
    if (cm == null) return;
    try {
      cm.setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.diag_title), text));
      // Android 13 and later show their own confirmation when something is copied.
      if (Build.VERSION.SDK_INT < 33) host.snack(activity.getString(R.string.data_copied));
    } catch (RuntimeException e) {
      host.snack(activity.getString(R.string.diag_copy_failed));
    }
    update();
  }

  void share() {
    DiagnosticReport report = host.diagnosticReport();
    io.execute(() -> {
      final File f;
      try {
        File dir = new File(activity.getCacheDir(), "shared");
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
        ui.post(() -> { if (!activity.isFinishing() && !activity.isDestroyed()) host.snack(activity.getString(R.string.data_save_failed)); });
        return;
      }
      ui.post(() -> {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".files", f);
        new ShareCompat.IntentBuilder(activity)
            .setType("text/plain")
            .setStream(uri)
            .setSubject(activity.getString(R.string.diag_title))
            .setChooserTitle(R.string.diag_share)
            .startChooser();
      });
    });
    update();
  }

  /** The first tap chooses a file, in Google Drive or anywhere else; after that the app keeps that file up to date. */
  void toggle(ActivityResultLauncher<String> launcher) {
    String kept = prefs.getString(PREF_COPY, null);
    if (kept != null) {
      try { activity.getContentResolver().releasePersistableUriPermission(Uri.parse(kept), MainActivity.COPY_FLAGS); } catch (RuntimeException ignored) {}
      prefs.edit().remove(PREF_COPY).remove(PREF_NAME).remove(PREF_UPDATED).apply();
      DiagLog.log("app", "stopped keeping a copy of this record in a file");
      show();
      return;
    }
    try { launcher.launch("piano-reflex-log.txt"); } catch (ActivityNotFoundException e) { host.snack(activity.getString(R.string.data_no_app)); }
  }

  void keepIn(Uri uri) {
    if (uri == null) return;
    boolean lasting = true;
    try { activity.getContentResolver().takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION); } catch (RuntimeException e) { lasting = false; }
    String name = null;
    try (android.database.Cursor c = activity.getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) name = c.getString(0);
    } catch (RuntimeException ignored) {
      // The file still works without a name to show.
    }
    DiagLog.log("app", "this record is being saved to a file of the player's choosing" + (lasting ? ", and kept up to date" : ", once; that place does not allow later updates"));
    if (lasting) prefs.edit().putString(PREF_COPY, uri.toString()).putString(PREF_NAME, name).remove(PREF_UPDATED).apply();
    show();
    writeTo(uri, lasting, true);
  }

  /** Brings the saved copy up to date, if the player asked for one. */
  void update() {
    String kept = prefs.getString(PREF_COPY, null);
    if (kept != null) writeTo(Uri.parse(kept), true, false);
  }

  private void writeTo(Uri uri, boolean keep, boolean report) {
    DiagnosticReport snapshot = host.diagnosticReport();
    copies.execute(() -> {
      if (keep && !uri.toString().equals(prefs.getString(PREF_COPY, null))) return;
      boolean ok = true;
      try {
        snapshot.writeTo(() -> {
          // The player may have stopped automatic copies while the final hand samples were arriving.
          if (keep && !uri.toString().equals(prefs.getString(PREF_COPY, null))) {
            throw new java.util.concurrent.CancellationException();
          }
          return activity.getContentResolver().openOutputStream(uri, "wt");
        });
      } catch (java.util.concurrent.CancellationException e) {
        return;
      } catch (Exception e) {
        ok = false;
        DiagLog.log("app", "could not update the saved diagnostic file (" + e.getClass().getSimpleName() + ")");
      }
      // The provider has accepted the file. Drive handles its own network sync.
      if (keep && uri.toString().equals(prefs.getString(PREF_COPY, null))) {
        prefs.edit().putLong(PREF_UPDATED, ok ? System.currentTimeMillis() : -1L).apply();
      }
      final boolean written = ok;
      ui.post(() -> {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        show();
        if (report) host.snack(activity.getString(!written ? R.string.diag_save_failed : keep ? R.string.diag_saved : R.string.diag_saved_once));
      });
    });
  }

  void show() {
    if (button == null) return;
    boolean kept = prefs.getString(PREF_COPY, null) != null;
    button.setText(kept ? R.string.diag_save_stop : R.string.diag_save);
    line.setVisibility(kept ? View.VISIBLE : View.GONE);
    if (!kept) return;
    String name = prefs.getString(PREF_NAME, null);
    String status = activity.getString(R.string.diag_saving, name != null && !name.isEmpty() ? name : activity.getString(R.string.diag_file));
    long updated = prefs.getLong(PREF_UPDATED, 0L);
    if (updated < 0) status += "\n" + activity.getString(R.string.diag_retry);
    if (updated > 0) {
      java.text.DateFormat format = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT);
      status += "\n" + activity.getString(R.string.diag_updated, format.format(new Date(updated)));
    }
    line.setText(status);
  }
}
