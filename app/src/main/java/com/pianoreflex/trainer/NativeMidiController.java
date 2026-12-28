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
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class NativeMidiController {
  public interface Listener {
    void onDevicesChanged(List<String> names);
    /** @param at when the note reached this device, on the {@link SystemClock#elapsedRealtime} clock. */
    void onNoteOn(int midiNote, int velocity, String deviceName, long at);
    default void onNoteOff(int midiNote, String deviceName, long at) {}
    default void onSustain(boolean down, String deviceName, long at) {}
    default void onNoteOn(int midiNote, int velocity, String deviceName) {
      onNoteOn(midiNote, velocity, deviceName, SystemClock.elapsedRealtime());
    }
    /** A short running account of what the connections are doing, newest line last. */
    void onDetails(String lines);
  }

  private static class Opened {
    final String name;
    final MidiDevice device;
    final List<MidiOutputPort> ports;
    /** The Bluetooth address when this is a Bluetooth keyboard, so it is never listened to twice. */
    final String address;
    boolean heard, anyData;
    /** How many deliveries of data have been written to the diagnostic record. */
    int chunks;
    Opened(String n, MidiDevice d, List<MidiOutputPort> p, String a) { name = n; device = d; ports = p; address = a; }
  }

  private static final int DETAIL_LINES = 14;
  private static final int LOGGED_CHUNKS = 12;

  private final MidiManager midiManager;
  private final Handler mainHandler = new Handler(Looper.getMainLooper());
  /** Key presses are not held back while a redraw waits for the next frame, as the ordinary queue is. */
  private final Handler urgent = androidx.core.os.HandlerCompat.createAsync(Looper.getMainLooper());
  private final Listener listener;
  private final Map<Integer, Opened> opened = new ConcurrentHashMap<>();
  /** Bluetooth keyboards the app is connected to itself, by address. */
  private final Map<String, BleMidiLink> links = new ConcurrentHashMap<>();
  private final List<String> details = new ArrayList<>();
  private final Context context;
  private boolean closed = false, heardDirect = false;

  private final MidiManager.DeviceCallback callback = new MidiManager.DeviceCallback() {
    @Override public void onDeviceAdded(MidiDeviceInfo d) { connectDevice(d); }
    @Override public void onDeviceRemoved(MidiDeviceInfo d) {
      Opened o = opened.get(d.getId());
      if (o != null) detail(o.name + ": the system dropped it");
      closeDevice(d.getId());
      notifyDevices();
    }
  };

  public NativeMidiController(Context ctx, Listener listener) {
    this.context = ctx.getApplicationContext();
    this.midiManager = context.getSystemService(MidiManager.class);
    this.listener = listener;
  }

  /** Adds a line to the account shown in Settings. Safe from any thread. */
  private void detail(String line) {
    DiagLog.log("midi", line);
    mainHandler.post(() -> {
      String stamped = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date()) + "  " + line;
      details.add(stamped);
      while (details.size() > DETAIL_LINES) details.remove(0);
      if (!closed) listener.onDetails(String.join("\n", details));
    });
  }

  @SuppressWarnings("deprecation")
  public void start() {
    closed = false;
    if (midiManager == null) { detail("This device has no system MIDI service. Bluetooth keyboards still work; USB ones can't."); return; }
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
      DiagLog.log("midi", "system device " + label(info) + ", type " + info.getType() + ", sends on " + info.getOutputPortCount()
          + " ports, receives on " + info.getInputPortCount() + (opened.containsKey(info.getId()) ? ", already open" : ""));
      if (info.getOutputPortCount() > 0 && !opened.containsKey(info.getId())) connectDevice(info);
    }
    detail("System lists " + infos.length + (infos.length == 1 ? " MIDI device" : " MIDI devices"));
    notifyDevices();
  }

  private void connectDevice(MidiDeviceInfo info) {
    if (midiManager == null || info.getOutputPortCount() <= 0 || opened.containsKey(info.getId())) return;
    try {
      midiManager.openDevice(info, device -> {
        if (device == null) DiagLog.log("midi", label(info) + ": the system could not open it");
        adopt(device);
      }, mainHandler);
    } catch (RuntimeException e) {
      // The device went away between being listed and being opened.
      DiagLog.log("midi", label(info) + ": opening threw " + e);
    }
  }

  /**
   * Connects to a Bluetooth MIDI keyboard, so no helper app is needed. The app first talks to the
   * keyboard itself; if that fails it asks the system's Bluetooth MIDI service instead. The caller must
   * hold the Bluetooth permission. {@code done} hears whether either way worked.
   */
  public void openBluetooth(BluetoothDevice bluetooth, String name, Consumer<Boolean> done) {
    String address = bluetooth.getAddress();
    BleMidiLink old = links.get(address);
    if (old != null && old.ready()) { done.accept(true); return; }
    // Only one keyboard is waited for at a time: picking another drops any that never answered.
    for (BleMidiLink l : new ArrayList<>(links.values())) if (!l.ready()) { l.close(); links.remove(l.device.getAddress(), l); }
    detail(name + ": connecting");
    link(bluetooth, name, false, done);
  }

  private void link(BluetoothDevice bluetooth, String name, boolean whenInRange, Consumer<Boolean> done) {
    String address = bluetooth.getAddress();
    BleMidiLink link = new BleMidiLink(context, bluetooth, name, new BleMidiLink.Events() {
      @Override public void onReady(BleMidiLink l) {
        detail(name + ": connected, waiting for notes");
        notifyDevices();
        if (done != null) done.accept(true);
      }
      @Override public void onFailed(BleMidiLink l, String why, boolean trySystem) {
        links.remove(address, l);
        if (trySystem) {
          detail(name + ": " + why + ". Asking the system instead");
          if (l.stalePairing()) detail(name + ": if no notes arrive, its pairing is probably out of date. In Bluetooth settings forget the keyboard, pair it again, then connect here");
          openThroughSystem(bluetooth, name, done);
        } else {
          // Off, out of range, or held by another phone or tablet. Keep an ear out for it.
          detail(name + ": " + why + ". Waiting for it to appear");
          if (done != null) done.accept(false);
          if (!closed) link(bluetooth, name, true, null);
        }
      }
      @Override public void onLost(BleMidiLink l) {
        links.remove(address, l);
        detail(name + ": connection lost. It will come back when the keyboard does");
        notifyDevices();
        if (!closed) link(bluetooth, name, true, null);
      }
      @Override public void onNoteOff(BleMidiLink l, int note, long at) {
        if (!closed) listener.onNoteOff(note, name, at);
      }
      @Override public void onNoteOn(BleMidiLink l, int note, int velocity, long at) {
        if (!heardDirect) { heardDirect = true; detail(name + ": notes are arriving"); }
        DiagLog.key("midi", name + ": note " + note + " at strength " + velocity + (closed ? ", ignored, the app is closing" : ""));
        if (!closed) listener.onNoteOn(note, velocity, name, at);
      }
      @Override public void onSustain(BleMidiLink l, boolean down, long at) {
        if (!closed) listener.onSustain(down, name, at);
      }
      @Override public void onDetail(String line) { detail(line); }
    });
    links.put(address, link);
    link.connect(whenInRange);
  }

  /** The system's own Bluetooth MIDI service: the fallback, since not every device has a working one. */
  private void openThroughSystem(BluetoothDevice bluetooth, String name, Consumer<Boolean> done) {
    Consumer<Boolean> report = ok -> {
      detail(name + (ok ? ": the system opened it" : ": the system could not open it either"));
      if (done != null) done.accept(ok);
    };
    if (midiManager == null) { DiagLog.log("midi", "no system MIDI service to ask"); report.accept(false); return; }
    try {
      midiManager.openBluetoothDevice(bluetooth, device -> {
        DiagLog.log("midi", name + ": the system answered with " + (device == null ? "nothing" : "a device"));
        report.accept(adopt(device));
      }, mainHandler);
    } catch (RuntimeException e) {
      DiagLog.log("midi", name + ": asking the system threw " + e);
      report.accept(false);
    }
  }

  /** True while the app holds its own working connection to the Bluetooth keyboard at this address. */
  private boolean linked(String address) {
    BleMidiLink link = address == null ? null : links.get(address);
    return link != null && link.ready();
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
    Opened entry = new Opened(label(info), device, ports, address(info));
    for (int i = 0; i < info.getOutputPortCount(); i++) {
      MidiOutputPort port = device.openOutputPort(i);
      if (port != null) { port.connect(new StreamParser(entry)); ports.add(port); }
    }
    DiagLog.log("midi", entry.name + ": type " + info.getType() + ", opened " + ports.size() + " of " + info.getOutputPortCount()
        + " sending ports" + (entry.address != null ? ", a Bluetooth keyboard" : ""));
    if (ports.isEmpty()) {
      try { device.close(); } catch (Exception ignored) {}
      detail(entry.name + ": opened, but it has nothing to listen to");
      return false;
    }
    opened.put(info.getId(), entry);
    detail(entry.name + ": listening through the system");
    notifyDevices();
    return true;
  }

  /** The Bluetooth address of a system MIDI device, or null for USB and anything unreadable. */
  private static String address(MidiDeviceInfo info) {
    if (info.getType() != MidiDeviceInfo.TYPE_BLUETOOTH || info.getProperties() == null) return null;
    try {
      BluetoothDevice b = info.getProperties().getParcelable(MidiDeviceInfo.PROPERTY_BLUETOOTH_DEVICE);
      return b == null ? null : b.getAddress();
    } catch (RuntimeException e) {
      return null;
    }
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
    // A keyboard reached both ways is one keyboard: the app's own connection is the one that counts.
    for (Opened o : opened.values()) if (!linked(o.address)) names.add(o.name);
    for (BleMidiLink l : links.values()) if (l.ready()) names.add(l.name + " (Bluetooth)");
    Collections.sort(names);
    mainHandler.post(() -> { if (!closed) listener.onDevicesChanged(names); });
  }

  public void close() {
    closed = true;
    if (midiManager != null) { try { midiManager.unregisterDeviceCallback(callback); } catch (Exception ignored) {} }
    for (Integer id : new ArrayList<>(opened.keySet())) closeDevice(id);
    for (BleMidiLink l : new ArrayList<>(links.values())) l.close();
    links.clear();
  }

  /** Package-private test hook for feeding raw MIDI byte chunks through {@link StreamParser}. */
  MidiReceiver createTestParser(String name) {
    return new StreamParser(new Opened(name, null, Collections.emptyList(), null));
  }

  private class StreamParser extends MidiReceiver {
    private final Opened entry;
    private int status = 0, expected = 0, d1 = 0, idx = 0;
    private boolean sysex = false;
    StreamParser(Opened entry) { this.entry = entry; }

    @Override
    public void onSend(byte[] msg, int offset, int count, long timestamp) {
      // Taken on the thread the data arrives on, so the time of a press does not include any wait for the main thread.
      final long at = SystemClock.elapsedRealtime();
      int end = offset + count;
      if (count > 0 && entry.chunks++ < LOGGED_CHUNKS) {
        StringBuilder hex = new StringBuilder();
        for (int i = offset; i < Math.min(end, offset + 16); i++) hex.append(String.format(java.util.Locale.US, "%02X ", msg[i]));
        DiagLog.log("midi", entry.name + ": through the system, " + hex + "(" + count + " bytes)");
      }
      if (!entry.anyData && count > 0) {
        entry.anyData = true;
        StringBuilder hex = new StringBuilder();
        for (int i = offset; i < Math.min(end, offset + 8); i++) hex.append(String.format(java.util.Locale.US, "%02X ", msg[i]));
        detail(entry.name + ": first data through the system " + hex.toString().trim());
      }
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
            int hi = status & 0xF0;
            if (hi == 0x80 || (hi == 0x90 && b == 0)) {
              final int note = d1;
              urgent.post(() -> {
                if (!closed && !linked(entry.address)) listener.onNoteOff(note, entry.name, at);
              });
            } else if (hi == 0x90) {
              final int note = d1, vel = b;
              urgent.post(() -> {
                if (closed) return;
                if (!entry.heard) { entry.heard = true; detail(entry.name + ": notes are arriving"); }
                // The same press also arrives over the app's own connection; count it once.
                boolean twice = linked(entry.address);
                DiagLog.key("midi", entry.name + ": note " + note + " at strength " + vel + " through the system"
                    + (twice ? ", not counted, it also came directly" : ""));
                if (!twice) listener.onNoteOn(note, vel, entry.name, at);
              });
            } else if (hi == 0xB0 && d1 == BleMidi.CC_SUSTAIN) {
              final boolean down = b >= 64;
              urgent.post(() -> {
                if (!closed && !linked(entry.address)) listener.onSustain(down, entry.name, at);
              });
            }
          }
        }
      }
    }
  }
}
