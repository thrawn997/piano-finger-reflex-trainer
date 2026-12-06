package com.pianoreflex.trainer;

import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.media.midi.MidiDevice;
import android.media.midi.MidiDeviceInfo;
import android.media.midi.MidiManager;
import android.media.midi.MidiOutputPort;
import android.media.midi.MidiReceiver;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class NativeMidiController {
  public interface Listener {
    void onDevicesChanged(List<String> names);
    void onNoteOn(int midiNote, int velocity, String deviceName);
  }

  private static class Opened {
    final String name;
    final MidiDevice device;
    final List<MidiOutputPort> ports;
    Opened(String n, MidiDevice d, List<MidiOutputPort> p) { name = n; device = d; ports = p; }
  }

  private final MidiManager midiManager;
  private final Handler mainHandler = new Handler(Looper.getMainLooper());
  private final Listener listener;
  private final Map<Integer, Opened> opened = new ConcurrentHashMap<>();
  private boolean closed = false;

  private final MidiManager.DeviceCallback callback = new MidiManager.DeviceCallback() {
    @Override public void onDeviceAdded(MidiDeviceInfo d) { connectDevice(d); }
    @Override public void onDeviceRemoved(MidiDeviceInfo d) { closeDevice(d.getId()); notifyDevices(); }
  };

  public NativeMidiController(Context ctx, Listener listener) {
    this.midiManager = ctx.getApplicationContext().getSystemService(MidiManager.class);
    this.listener = listener;
  }

  @SuppressWarnings("deprecation")
  public void start() {
    if (midiManager == null) return;
    closed = false;
    if (Build.VERSION.SDK_INT >= 33) {
      midiManager.registerDeviceCallback(MidiManager.TRANSPORT_MIDI_BYTE_STREAM, mainHandler::post, callback);
    } else {
      midiManager.registerDeviceCallback(callback, mainHandler);
    }
    rescan();
  }

  @SuppressWarnings("deprecation")
  public void rescan() {
    if (midiManager == null) return;
    MidiDeviceInfo[] infos = (Build.VERSION.SDK_INT >= 33)
        ? midiManager.getDevicesForTransport(MidiManager.TRANSPORT_MIDI_BYTE_STREAM).toArray(new MidiDeviceInfo[0])
        : midiManager.getDevices();
    for (MidiDeviceInfo info : infos) {
      if (info.getOutputPortCount() > 0 && !opened.containsKey(info.getId())) connectDevice(info);
    }
    notifyDevices();
  }

  private void connectDevice(MidiDeviceInfo info) {
    if (midiManager == null || info.getOutputPortCount() <= 0 || opened.containsKey(info.getId())) return;
    try {
      midiManager.openDevice(info, device -> adopt(device), mainHandler);
    } catch (RuntimeException ignored) {
      // The device went away between being listed and being opened.
    }
  }

  /**
   * Connects to a Bluetooth MIDI keyboard directly, so no helper app is needed. The caller must hold the
   * Bluetooth permission. {@code done} hears whether it worked; a keyboard that is switched off may never answer.
   */
  public void openBluetooth(BluetoothDevice bluetooth, Consumer<Boolean> done) {
    if (midiManager == null) { done.accept(false); return; }
    try {
      midiManager.openBluetoothDevice(bluetooth, device -> done.accept(adopt(device)), mainHandler);
    } catch (RuntimeException e) {
      done.accept(false);
    }
  }

  /** Starts listening to an opened device. Returns false if there was nothing to listen to. */
  private boolean adopt(MidiDevice device) {
    if (device == null) return false;
    MidiDeviceInfo info = device.getInfo();
    // Already listening: the system announced this device while it was being opened another way.
    if (closed || opened.containsKey(info.getId())) {
      try { device.close(); } catch (Exception ignored) {}
      return !closed;
    }
    List<MidiOutputPort> ports = new ArrayList<>();
    Opened entry = new Opened(label(info), device, ports);
    for (int i = 0; i < info.getOutputPortCount(); i++) {
      MidiOutputPort port = device.openOutputPort(i);
      if (port != null) { port.connect(new StreamParser(entry)); ports.add(port); }
    }
    if (ports.isEmpty()) {
      try { device.close(); } catch (Exception ignored) {}
      return false;
    }
    opened.put(info.getId(), entry);
    notifyDevices();
    return true;
  }

  private static String label(MidiDeviceInfo info) {
    Bundle p = info.getProperties();
    String name = p != null ? p.getString(MidiDeviceInfo.PROPERTY_NAME) : null;
    if ((name == null || name.isEmpty()) && p != null) name = p.getString(MidiDeviceInfo.PROPERTY_PRODUCT);
    if ((name == null || name.isEmpty()) && p != null && info.getType() == MidiDeviceInfo.TYPE_BLUETOOTH) {
      try {
        BluetoothDevice b = p.getParcelable(MidiDeviceInfo.PROPERTY_BLUETOOTH_DEVICE);
        if (b != null) name = b.getName();
      } catch (SecurityException ignored) {
        // No Bluetooth permission: the generic name will do.
      }
    }
    if (name == null || name.isEmpty()) name = "MIDI keyboard";
    return name + (info.getType() == MidiDeviceInfo.TYPE_USB ? " (USB)" : info.getType() == MidiDeviceInfo.TYPE_BLUETOOTH ? " (Bluetooth)" : "");
  }

  private void closeDevice(int id) {
    Opened o = opened.remove(id);
    if (o == null) return;
    for (MidiOutputPort p : o.ports) { try { p.close(); } catch (Exception ignored) {} }
    try { o.device.close(); } catch (Exception ignored) {}
  }

  /** A device counts as connected from the moment it is opened until the system reports it gone. */
  private void notifyDevices() {
    List<String> names = new ArrayList<>();
    for (Opened o : opened.values()) names.add(o.name);
    Collections.sort(names);
    mainHandler.post(() -> { if (!closed) listener.onDevicesChanged(names); });
  }

  public void close() {
    closed = true;
    if (midiManager != null) { try { midiManager.unregisterDeviceCallback(callback); } catch (Exception ignored) {} }
    for (Integer id : new ArrayList<>(opened.keySet())) closeDevice(id);
  }

  private class StreamParser extends MidiReceiver {
    private final Opened entry;
    private int status = 0, expected = 0, d1 = 0, idx = 0;
    private boolean sysex = false;
    StreamParser(Opened entry) { this.entry = entry; }

    @Override
    public void onSend(byte[] msg, int offset, int count, long timestamp) {
      int end = offset + count;
      for (int i = offset; i < end; i++) {
        int b = msg[i] & 0xFF;
        if (b >= 0xF8) continue;
        if (b >= 0x80) {
          if (b == 0xF0) { sysex = true; status = 0; }
          else if (b == 0xF7) { sysex = false; status = 0; }
          else if (b > 0xF0) { sysex = false; status = 0; idx = 0; expected = 0; }
          else {
            sysex = false; status = b; idx = 0;
            int hi = b & 0xF0;
            expected = (hi == 0xC0 || hi == 0xD0) ? 1 : 2;
          }
        } else if (!sysex && status != 0 && expected == 2) {
          if (idx == 0) { d1 = b; idx = 1; }
          else {
            idx = 0;
            if ((status & 0xF0) == 0x90 && b > 0) {
              final int note = d1, vel = b;
              mainHandler.post(() -> listener.onNoteOn(note, vel, entry.name));
            }
          }
        }
      }
    }
  }
}
