package com.pianoreflex.trainer;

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
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class NativeMidiController {
  public interface Listener {
    void onDevicesChanged(List<String> names);
    void onNoteOn(int midiNote, int velocity, String deviceName);
  }

  private static class Opened {
    final String name;
    final int type;
    final MidiDevice device;
    final List<MidiOutputPort> ports;
    volatile long lastRxMs = 0L;
    Opened(String n, int t, MidiDevice d, List<MidiOutputPort> p) {
      name = n; type = t; device = d; ports = p;
    }
    boolean isTrulyActive(long nowMs) {
      if (type == MidiDeviceInfo.TYPE_USB) return true;
      return lastRxMs > 0L && (nowMs - lastRxMs) <= 2500L;
    }
  }

  private final MidiManager midiManager;
  private final Handler mainHandler = new Handler(Looper.getMainLooper());
  private final Listener listener;
  private final Map<Integer, Opened> opened = new ConcurrentHashMap<>();
  private List<String> lastReported = null;
  private boolean closed = false;

  private final Runnable watchdog = new Runnable() {
    @Override public void run() {
      if (closed) return;
      notifyDevices(false);
      mainHandler.postDelayed(this, 1500L);
    }
  };

  private final MidiManager.DeviceCallback callback = new MidiManager.DeviceCallback() {
    @Override public void onDeviceAdded(MidiDeviceInfo d) { connectDevice(d); }
    @Override public void onDeviceRemoved(MidiDeviceInfo d) { closeDevice(d.getId()); notifyDevices(true); }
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
    mainHandler.removeCallbacks(watchdog);
    mainHandler.postDelayed(watchdog, 1500L);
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
    notifyDevices(true);
  }

  private void connectDevice(MidiDeviceInfo info) {
    if (midiManager == null || info.getOutputPortCount() <= 0 || opened.containsKey(info.getId())) return;
    Bundle p = info.getProperties();
    String label = p != null ? p.getString(MidiDeviceInfo.PROPERTY_NAME) : null;
    if (label == null && p != null) label = p.getString(MidiDeviceInfo.PROPERTY_PRODUCT);
    final String baseName = (label != null && !label.isEmpty()) ? label : "MIDI Keyboard";
    final int devType = info.getType();
    final String tag = (devType == MidiDeviceInfo.TYPE_USB) ? baseName + " (USB-C)" : baseName + " (BLE)";

    midiManager.openDevice(info, device -> {
      if (device == null || closed) return;
      List<MidiOutputPort> ports = new ArrayList<>();
      Opened entry = new Opened(tag, devType, device, ports);
      for (int i = 0; i < info.getOutputPortCount(); i++) {
        MidiOutputPort port = device.openOutputPort(i);
        if (port != null) { port.connect(new StreamParser(entry)); ports.add(port); }
      }
      if (!ports.isEmpty()) {
        opened.put(info.getId(), entry);
        notifyDevices(true);
      } else {
        try { device.close(); } catch (Exception ignored) {}
      }
    }, mainHandler);
  }

  private void closeDevice(int id) {
    Opened o = opened.remove(id);
    if (o == null) return;
    for (MidiOutputPort p : o.ports) { try { p.close(); } catch (Exception ignored) {} }
    try { o.device.close(); } catch (Exception ignored) {}
  }

  private void notifyDevices(boolean force) {
    long now = SystemClock.elapsedRealtime();
    List<String> names = new ArrayList<>();
    for (Opened o : opened.values()) {
      if (o.isTrulyActive(now)) names.add(o.name);
    }
    Collections.sort(names);
    if (!force && names.equals(lastReported)) return;
    lastReported = new ArrayList<>(names);
    mainHandler.post(() -> listener.onDevicesChanged(names));
  }

  public void close() {
    closed = true;
    mainHandler.removeCallbacks(watchdog);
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
      if (count > 0) {
        long now = SystemClock.elapsedRealtime();
        boolean wasIdle = (entry.type != MidiDeviceInfo.TYPE_USB) && (entry.lastRxMs == 0L || (now - entry.lastRxMs) > 2500L);
        entry.lastRxMs = now;
        if (wasIdle) notifyDevices(false);
      }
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
