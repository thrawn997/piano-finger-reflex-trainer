package com.pianoreflex.trainer;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.view.View;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.core.app.ShareCompat;
import androidx.core.content.FileProvider;
import com.google.android.material.button.MaterialButton;
import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.channels.ClosedByInterruptException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

/** The practice history on its way in and out of the app: saved, shared, copied, read back, or kept up to date in a file of the player's choosing. */
final class StatsBackup {
  private static final String PREF_COPY = "statsCopy", PREF_NAME = "statsCopyName", PREF_UPDATED = "statsCopyUpdated";
  private static final String PREF_COUNT = "statsCopyCount", PREF_TS = "statsCopyTs";
  static final String PREF_ERROR = "statsCopyError", PREF_WRITING = "statsCopyWriting";
  static final String ERR_PERMISSION = "permission", ERR_MISSING = "missing", ERR_OFFLINE = "offline", ERR_INTERRUPTED = "interrupted", ERR_OTHER = "other";

  private static final AtomicInteger ACTIVE_WRITES = new AtomicInteger();

  private final Activity activity;
  private final BackupHost host;
  private final SharedPreferences prefs;
  private final ExecutorService io, copies;
  private final Handler ui;
  private final AtomicInteger inFlight = new AtomicInteger();
  private MaterialButton button, now;
  private TextView line;

  StatsBackup(Activity activity, BackupHost host, SharedPreferences prefs, ExecutorService io, ExecutorService copies, Handler ui) {
    this.activity = activity;
    this.host = host;
    this.prefs = prefs;
    this.io = io;
    this.copies = copies;
    this.ui = ui;
  }

  /** The Progress buttons that start, stop and force the saved copy, and the line that says how it is going. */
  void bind(MaterialButton button, MaterialButton now, TextView line) {
    this.button = button;
    this.now = now;
    this.line = line;
    reconcileInterrupted();
  }

  private void reconcileInterrupted() {
    if (ACTIVE_WRITES.get() > 0) return;
    if (prefs.getString(PREF_COPY, null) == null) {
      if (prefs.contains(PREF_WRITING)) prefs.edit().remove(PREF_WRITING).apply();
      return;
    }
    if (prefs.getBoolean(PREF_WRITING, false)) {
      prefs.edit()
          .remove(PREF_WRITING)
          .putLong(PREF_UPDATED, -1L)
          .putString(PREF_ERROR, ERR_INTERRUPTED)
          .apply();
      DiagLog.log("app", "previous stats CSV sync was interrupted before finishing; will retry");
    }
  }

  private static String exportName() {
    return "piano-reflex-stats-" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()) + ".csv";
  }

  static final int REPORT_NONE = 0, REPORT_LINKED = 1, REPORT_SYNCED = 2;

  /** The first tap chooses a CSV file in Google Drive or Files; after that the app keeps it up to date automatically. */
  void toggle(ActivityResultLauncher<String> launcher) {
    String kept = prefs.getString(PREF_COPY, null);
    if (kept != null) {
      try { activity.getContentResolver().releasePersistableUriPermission(Uri.parse(kept), MainActivity.COPY_FLAGS); } catch (RuntimeException ignored) {}
      prefs.edit()
          .remove(PREF_COPY)
          .remove(PREF_NAME)
          .remove(PREF_UPDATED)
          .remove(PREF_COUNT)
          .remove(PREF_TS)
          .remove(PREF_ERROR)
          .remove(PREF_WRITING)
          .apply();
      DiagLog.log("app", "stopped auto-syncing stats CSV");
      show();
      host.snack(activity.getString(R.string.data_sync_stopped));
      return;
    }
    try { launcher.launch("piano-reflex-stats.csv"); } catch (ActivityNotFoundException e) { host.snack(activity.getString(R.string.data_no_app)); }
  }

  void keepIn(Uri uri) {
    if (uri == null) return;
    boolean lasting = true;
    try { activity.getContentResolver().takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION); }
    catch (RuntimeException e) { lasting = false; }
    String name = null;
    try (android.database.Cursor c = activity.getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) name = c.getString(0);
    } catch (RuntimeException ignored) {}
    DiagLog.log("app", "stats CSV saved to chosen file" + (lasting ? " with auto-sync" : " once; provider did not grant persistable access"));
    if (lasting) {
      prefs.edit()
          .putString(PREF_COPY, uri.toString())
          .putString(PREF_NAME, name)
          .remove(PREF_UPDATED)
          .remove(PREF_COUNT)
          .remove(PREF_TS)
          .remove(PREF_ERROR)
          .remove(PREF_WRITING)
          .apply();
    }
    show();
    writeTo(uri, lasting, true, REPORT_LINKED);
  }

  private long latestRepTs() {
    return host.history().isEmpty() ? 0L : host.history().get(host.history().size() - 1).ts;
  }

  private boolean snapshotAlreadySynced(int count, long lastTs) {
    long updated = prefs.getLong(PREF_UPDATED, 0L);
    if (updated <= 0L) return false;
    return prefs.getInt(PREF_COUNT, -1) == count && prefs.getLong(PREF_TS, -1L) == lastTs;
  }

  private boolean needsStatsSync() {
    return !snapshotAlreadySynced(host.history().size(), latestRepTs());
  }

  /** Updates the live Drive/Files stats CSV if linked and dirty (or forced). */
  void update(boolean force, int reportKind) {
    String kept = prefs.getString(PREF_COPY, null);
    if (kept == null) return;
    if (!force && !needsStatsSync()) return;
    writeTo(Uri.parse(kept), true, force, reportKind);
  }

  void onStop() {
    if (inFlight.get() > 0) DiagLog.log("app", "app stopped while stats CSV sync was in flight");
    update(false, REPORT_NONE);
  }

  private boolean hasPersistedWritePermission(Uri uri) {
    try {
      for (UriPermission p : activity.getContentResolver().getPersistedUriPermissions()) {
        if (uri.equals(p.getUri()) && p.isWritePermission()) return true;
      }
      return false;
    } catch (RuntimeException e) {
      return true;
    }
  }

  static String classifyError(Throwable e) {
    for (Throwable cur = e; cur != null; cur = cur.getCause()) {
      if (cur instanceof SecurityException) return ERR_PERMISSION;
      if (cur instanceof FileNotFoundException) return ERR_MISSING;
      if (cur instanceof UnknownHostException || cur instanceof SocketTimeoutException
          || cur instanceof ConnectException || cur instanceof SocketException
          || cur instanceof NoRouteToHostException) {
        return ERR_OFFLINE;
      }
      if (cur instanceof InterruptedIOException || cur instanceof ClosedByInterruptException
          || cur instanceof InterruptedException) {
        return ERR_INTERRUPTED;
      }
    }
    for (Throwable cur = e; cur != null; cur = cur.getCause()) {
      String msg = cur.getMessage();
      if (msg == null) continue;
      String m = msg.toLowerCase(Locale.US);
      if (m.contains("permission") || m.contains("denied") || m.contains("revoked")) return ERR_PERMISSION;
      if (m.contains("not found") || m.contains("no such file") || m.contains("deleted") || m.contains("does not exist")) return ERR_MISSING;
      if (m.contains("offline") || m.contains("network") || m.contains("internet") || m.contains("unreachable")
          || m.contains("timed out") || m.contains("timeout") || m.contains("no connection")) {
        return ERR_OFFLINE;
      }
      if (m.contains("interrupt") || m.contains("cancel") || m.contains("aborted")) return ERR_INTERRUPTED;
    }
    return ERR_OTHER;
  }

  private String errorStatusMessage(String err) {
    if (ERR_PERMISSION.equals(err)) return activity.getString(R.string.data_sync_error_permission);
    if (ERR_MISSING.equals(err)) return activity.getString(R.string.data_sync_error_missing);
    if (ERR_OFFLINE.equals(err)) return activity.getString(R.string.data_sync_error_offline);
    if (ERR_INTERRUPTED.equals(err)) return activity.getString(R.string.data_sync_error_interrupted);
    return activity.getString(R.string.data_sync_retry);
  }

  private String errorSnackMessage(String err) {
    if (ERR_PERMISSION.equals(err)) return activity.getString(R.string.data_sync_failed_permission);
    if (ERR_MISSING.equals(err)) return activity.getString(R.string.data_sync_failed_missing);
    if (ERR_OFFLINE.equals(err)) return activity.getString(R.string.data_sync_failed_offline);
    if (ERR_INTERRUPTED.equals(err)) return activity.getString(R.string.data_sync_failed_interrupted);
    return activity.getString(R.string.data_sync_failed);
  }

  private void writeTo(Uri uri, boolean keep, boolean force, int reportKind) {
    final List<Rep> snapshot = new ArrayList<>(host.history());
    final long lastTs = latestRepTs();
    inFlight.incrementAndGet();
    ACTIVE_WRITES.incrementAndGet();
    show();
    copies.execute(() -> {
      boolean skipped = false;
      boolean ok = true;
      String errorKind = null;
      try {
        if (keep && !uri.toString().equals(prefs.getString(PREF_COPY, null))) {
          skipped = true;
          return;
        }
        // If an earlier queued sync already succeeded for this exact snapshot, skip the redundant overwrite.
        if (!force && keep && snapshotAlreadySynced(snapshot.size(), lastTs)) {
          skipped = true;
          return;
        }
        if (keep && !hasPersistedWritePermission(uri)) {
          throw new SecurityException("persisted write permission revoked");
        }
        if (keep) prefs.edit().putBoolean(PREF_WRITING, true).commit();
        try (OutputStream out = activity.getContentResolver().openOutputStream(uri, "wt")) {
          if (out == null) throw new java.io.IOException("document provider unavailable");
          StatsStore.write(out, snapshot);
        }
      } catch (Exception e) {
        ok = false;
        errorKind = classifyError(e);
        DiagLog.log("app", "could not update the auto-synced stats CSV (" + errorKind + ": " + e.getClass().getSimpleName() + ")");
      } finally {
        if (!skipped) {
          if (ok) DiagLog.log("app", "auto-synced stats CSV (" + snapshot.size() + " presses)");
          if (keep && uri.toString().equals(prefs.getString(PREF_COPY, null))) {
            SharedPreferences.Editor ed = prefs.edit()
                .remove(PREF_WRITING)
                .putLong(PREF_UPDATED, ok ? System.currentTimeMillis() : -1L);
            if (ok) {
              ed.putInt(PREF_COUNT, snapshot.size()).putLong(PREF_TS, lastTs).remove(PREF_ERROR);
            } else {
              ed.putString(PREF_ERROR, errorKind != null ? errorKind : ERR_OTHER);
            }
            ed.apply();
          }
        }
        inFlight.decrementAndGet();
        ACTIVE_WRITES.decrementAndGet();
        final boolean written = ok;
        final boolean wasSkipped = skipped;
        final String failedKind = errorKind;
        ui.post(() -> {
          if (activity.isFinishing() || activity.isDestroyed()) return;
          show();
          if (wasSkipped || reportKind == REPORT_NONE) return;
          if (!written) {
            host.snack(errorSnackMessage(failedKind));
          } else if (!keep) {
            host.snack(activity.getString(R.string.data_sync_saved_once));
          } else if (reportKind == REPORT_SYNCED) {
            host.snack(activity.getResources().getQuantityString(R.plurals.data_saved, snapshot.size(), snapshot.size()));
          } else {
            host.snack(activity.getString(R.string.data_sync_saved));
          }
        });
      }
    });
  }

  void show() {
    if (button == null || line == null) return;
    boolean kept = prefs.getString(PREF_COPY, null) != null;
    button.setText(kept ? R.string.data_sync_stop : R.string.data_sync_start);
    if (now != null) now.setVisibility(kept ? View.VISIBLE : View.GONE);
    line.setVisibility(kept ? View.VISIBLE : View.GONE);
    if (!kept) return;
    String name = prefs.getString(PREF_NAME, null);
    String status = activity.getString(R.string.data_sync_active,
        name != null && !name.isEmpty() ? name : activity.getString(R.string.data_sync_file));
    long updated = prefs.getLong(PREF_UPDATED, 0L);
    if (updated < 0L) status += "\n" + errorStatusMessage(prefs.getString(PREF_ERROR, null));
    if (updated > 0L) {
      int count = prefs.getInt(PREF_COUNT, host.history().size());
      java.text.DateFormat format = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT);
      status += "\n" + activity.getResources().getQuantityString(R.plurals.data_sync_updated, count, format.format(new Date(updated)), count);
    }
    if (inFlight.get() > 0) status += "\n" + activity.getString(R.string.data_sync_in_progress);
    line.setText(status);
  }

  void saveCopy(ActivityResultLauncher<String> launcher) {
    if (host.history().isEmpty()) { host.snack(activity.getString(R.string.data_nothing)); return; }
    try { launcher.launch(exportName()); } catch (ActivityNotFoundException e) { host.snack(activity.getString(R.string.data_no_app)); }
  }

  void writeCopyTo(Uri uri) {
    if (uri == null) return;
    final List<Rep> snapshot = new ArrayList<>(host.history());
    io.execute(() -> {
      String msg;
      try (OutputStream out = activity.getContentResolver().openOutputStream(uri, "wt")) {
        StatsStore.write(out, snapshot);
        msg = activity.getResources().getQuantityString(R.plurals.data_saved, snapshot.size(), snapshot.size());
      } catch (Exception e) {
        msg = activity.getString(R.string.data_save_failed);
      }
      final String m = msg;
      ui.post(() -> host.snack(m));
    });
  }

  void importFrom(Uri uri) {
    if (uri == null) return;
    io.execute(() -> {
      List<Rep> read = null;
      try (InputStream in = activity.getContentResolver().openInputStream(uri)) { read = StatsStore.read(in); } catch (Exception ignored) {}
      final List<Rep> got = read;
      ui.post(() -> {
        if (got == null) { host.snack(activity.getString(R.string.data_read_failed)); return; }
        if (got.isEmpty()) { host.snack(activity.getString(R.string.data_import_empty)); return; }
        int added = StatsStore.merge(host.history(), got);
        host.imported(added);
        host.snack(activity.getResources().getQuantityString(R.plurals.data_imported, added, added, got.size() - added));
      });
    });
  }

  /** Shares the full history as a CSV attachment, so Drive, email and AI apps all receive a real file. */
  void shareFile() {
    if (host.history().isEmpty()) { host.snack(activity.getString(R.string.data_nothing)); return; }
    final List<Rep> snapshot = new ArrayList<>(host.history());
    io.execute(() -> {
      File dir = new File(activity.getCacheDir(), "shared");
      File f = new File(dir, exportName());
      boolean ok = dir.isDirectory() || dir.mkdirs();
      if (ok) {
        try (OutputStream out = new FileOutputStream(f)) { StatsStore.write(out, snapshot); } catch (Exception e) { ok = false; }
      }
      final boolean written = ok;
      ui.post(() -> {
        if (!written || activity.isFinishing() || activity.isDestroyed()) { if (!written) host.snack(activity.getString(R.string.data_save_failed)); return; }
        Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".files", f);
        new ShareCompat.IntentBuilder(activity)
            .setType("text/csv")
            .setStream(uri)
            .setSubject(activity.getString(R.string.share_subject))
            .setChooserTitle(R.string.data_share)
            .startChooser();
      });
    });
  }

  void copySummary() {
    if (host.history().isEmpty()) { host.snack(activity.getString(R.string.data_nothing)); return; }
    ClipboardManager cm = activity.getSystemService(ClipboardManager.class);
    if (cm == null) return;
    cm.setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.share_subject), StatsStore.shareText(host.history(), 500)));
    // Android 13 and later show their own confirmation when something is copied.
    if (Build.VERSION.SDK_INT < 33) host.snack(activity.getString(R.string.data_copied));
  }
}
