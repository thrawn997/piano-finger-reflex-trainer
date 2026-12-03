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
    final MidiDevice device;
    final List<MidiOutputPort> ports;
    Opened(String n, MidiDevice d, List<MidiOutputPort> p) { name = n; device = d; ports = p; }
  }

  private final MidiManager midiManager;
  private final Handler mainHandler = new Handler(Looper.getMainLooper());
  private final Listener listener;
  private final Map<Integer, Opened> opened = new ConcurrentHashMap<>();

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
    Bundle p = info.getProperties();
    String label = p != null ? p.getString(MidiDeviceInfo.PROPERTY_NAME) : null;
    if (label == null && p != null) label = p.getString(MidiDeviceInfo.PROPERTY_PRODUCT);
    final String devName = (label != null && !label.isEmpty()) ? label : "USB MIDI Keyboard";

    midiManager.openDevice(info, device -> {
      if (device == null) return;
      List<MidiOutputPort> ports = new ArrayList<>();
      for (int i = 0; i < info.getOutputPortCount(); i++) {
        MidiOutputPort port = device.openOutputPort(i);
        if (port != null) { port.connect(new StreamParser(devName)); ports.add(port); }
      }
      if (!ports.isEmpty()) {
        opened.put(info.getId(), new Opened(devName, device, ports));
        notifyDevices();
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

  private void notifyDevices() {
    List<String> names = new ArrayList<>();
    for (Opened o : opened.values()) names.add(o.name);
    Collections.sort(names);
    mainHandler.post(() -> listener.onDevicesChanged(names));
  }

  public void close() {
    if (midiManager != null) { try { midiManager.unregisterDeviceCallback(callback); } catch (Exception ignored) {} }
    for (Integer id : new ArrayList<>(opened.keySet())) closeDevice(id);
  }

  private class StreamParser extends MidiReceiver {
    private final String devName;
    private int status = 0, expected = 0, d1 = 0, idx = 0;
    private boolean sysex = false;
    StreamParser(String devName) { this.devName = devName; }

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
              mainHandler.post(() -> listener.onNoteOn(note, vel, devName));
            }
          }
        }
      }
    }
  }
}
