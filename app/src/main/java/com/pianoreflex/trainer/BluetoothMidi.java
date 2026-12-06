package com.pianoreflex.trainer;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Finds Bluetooth MIDI keyboards nearby and lets the player pick one to connect to. */
final class BluetoothMidi {
  /** Every Bluetooth MIDI device advertises this service. */
  static final UUID MIDI_SERVICE = UUID.fromString("03B80E5A-EDE8-4B33-A751-6CE34EC4C700");
  private static final long SCAN_MS = 20000L;

  interface Picked { void onPicked(BluetoothDevice device, String name); }

  private BluetoothMidi() {}

  /** What the system must grant before scanning: Nearby devices on Android 12 and later, location before that. */
  static String[] permissions() {
    return Build.VERSION.SDK_INT >= 31
        ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
        : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
  }

  static boolean granted(Context c) {
    for (String p : permissions()) {
      if (ContextCompat.checkSelfPermission(c, p) != PackageManager.PERMISSION_GRANTED) return false;
    }
    return true;
  }

  static BluetoothAdapter adapter(Context c) {
    BluetoothManager m = c.getSystemService(BluetoothManager.class);
    return m == null ? null : m.getAdapter();
  }

  static boolean on(Context c) {
    BluetoothAdapter a = adapter(c);
    return a != null && a.isEnabled();
  }

  /** The keyboard with this address, or null if Bluetooth can't be used right now. */
  static BluetoothDevice remembered(Context c, String address) {
    if (address == null || !BluetoothAdapter.checkBluetoothAddress(address) || !granted(c) || !on(c)) return null;
    return adapter(c).getRemoteDevice(address);
  }

  @SuppressLint("MissingPermission")
  private static String nameOf(BluetoothDevice d, ScanResult from) {
    String name = null;
    try {
      if (from != null && from.getScanRecord() != null) name = from.getScanRecord().getDeviceName();
      if (name == null || name.isEmpty()) name = d.getName();
    } catch (SecurityException ignored) {
      // Fall through to the address.
    }
    return name == null || name.isEmpty() ? d.getAddress() : name;
  }

  /**
   * Shows a list that fills in as keyboards are found. Call only when {@link #granted} and {@link #on} are true.
   * A keyboard another app is already connected to doesn't advertise, so those are listed from the
   * phone's current Bluetooth connections instead.
   */
  @SuppressLint("MissingPermission")
  static void pick(Activity activity, Picked picked) {
    BluetoothAdapter adapter = adapter(activity);
    BluetoothLeScanner scanner = adapter == null ? null : adapter.getBluetoothLeScanner();
    View content = activity.getLayoutInflater().inflate(R.layout.dialog_bluetooth, null);
    TextView hint = content.findViewById(R.id.btHint);
    View busy = content.findViewById(R.id.btBusy);
    ListView list = content.findViewById(R.id.btList);
    List<BluetoothDevice> devices = new ArrayList<>();
    List<String> names = new ArrayList<>();
    ArrayAdapter<String> rows = new ArrayAdapter<>(activity, R.layout.row_bluetooth, names);
    list.setAdapter(rows);

    Handler ui = new Handler(Looper.getMainLooper());
    ScanCallback found = new ScanCallback() {
      @Override public void onScanResult(int type, ScanResult result) {
        BluetoothDevice d = result.getDevice();
        if (d == null || devices.contains(d)) return;
        devices.add(d);
        names.add(nameOf(d, result));
        DiagLog.log("scan", "found " + nameOf(d, result) + ", signal " + result.getRssi());
        rows.notifyDataSetChanged();
      }
      @Override public void onScanFailed(int errorCode) {
        DiagLog.log("scan", "the search failed, code " + errorCode);
        busy.setVisibility(View.GONE);
        hint.setText(R.string.bt_scan_failed);
      }
    };
    Runnable stop = () -> {
      try { if (scanner != null) scanner.stopScan(found); } catch (RuntimeException ignored) {}
      busy.setVisibility(View.GONE);
      if (devices.isEmpty()) hint.setText(R.string.bt_none_found);
    };

    AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
        .setTitle(R.string.bt_title)
        .setView(content)
        .setNegativeButton(R.string.cancel, null)
        .create();
    dialog.setOnDismissListener(d -> { ui.removeCallbacks(stop); stop.run(); });
    list.setOnItemClickListener((parent, view, position, id) -> {
      BluetoothDevice chosen = devices.get(position);
      String name = names.get(position);
      DiagLog.log("scan", "chose " + name);
      dialog.dismiss();
      picked.onPicked(chosen, name);
    });

    // Keyboards this phone is already connected to (for example through another MIDI app).
    try {
      BluetoothManager manager = activity.getSystemService(BluetoothManager.class);
      for (BluetoothDevice d : manager.getConnectedDevices(BluetoothProfile.GATT)) {
        if (devices.contains(d)) continue;
        devices.add(d);
        names.add(activity.getString(R.string.bt_already_connected, nameOf(d, null)));
        DiagLog.log("scan", "already connected to this device, " + nameOf(d, null));
      }
    } catch (RuntimeException e) {
      // Not available on this phone; the scan below still runs.
      DiagLog.log("scan", "could not list current connections, " + e);
    }

    dialog.show();
    if (scanner == null) { DiagLog.log("scan", "this device has no way to search"); stop.run(); hint.setText(R.string.bt_scan_failed); return; }
    try {
      DiagLog.log("scan", "searching for Bluetooth MIDI keyboards");
      ScanFilter midiOnly = new ScanFilter.Builder().setServiceUuid(new ParcelUuid(MIDI_SERVICE)).build();
      ScanSettings fast = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
      scanner.startScan(Collections.singletonList(midiOnly), fast, found);
      ui.postDelayed(stop, SCAN_MS);
    } catch (RuntimeException e) {
      DiagLog.log("scan", "the search threw " + e);
      stop.run();
      hint.setText(R.string.bt_scan_failed);
    }
  }
}
