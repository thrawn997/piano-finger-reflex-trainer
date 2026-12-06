package com.pianoreflex.trainer;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.util.UUID;

/**
 * A Bluetooth MIDI keyboard the app talks to itself, without the system's Bluetooth MIDI service,
 * which some devices don't have. It connects, finds the MIDI characteristic, asks to be notified,
 * and turns the packets that arrive into notes.
 */
@SuppressLint("MissingPermission")
final class BleMidiLink {
  static final UUID MIDI_IO = UUID.fromString("7772E5DB-3868-4112-A1A9-F2669D106BF3");
  private static final UUID CLIENT_CONFIG = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
  private static final long CONNECT_TIMEOUT_MS = 12000L;
  private static final int CONNECT_TRIES = 3, SUBSCRIBE_TRIES = 3;

  /** All called on the main thread. */
  interface Events {
    void onReady(BleMidiLink link);
    /**
     * No working connection. {@code reached} says whether the keyboard answered at all: if it did not,
     * it is off, out of range or busy with another device, and no other way of connecting will do better.
     */
    void onFailed(BleMidiLink link, String why, boolean reached);
    /** A working connection dropped. */
    void onLost(BleMidiLink link);
    void onNoteOn(BleMidiLink link, int note, int velocity);
    void onDetail(String line);
  }

  final BluetoothDevice device;
  final String name;
  private final Context context;
  private final Events events;
  private final Handler main = new Handler(Looper.getMainLooper());
  private BluetoothGatt gatt;
  private volatile boolean ready, closed;
  private boolean waitingToReturn, reached;
  private int connectTries, subscribeTries;

  BleMidiLink(Context context, BluetoothDevice device, String name, Events events) {
    this.context = context.getApplicationContext();
    this.device = device;
    this.name = name;
    this.events = events;
  }

  boolean ready() { return ready; }

  private final Runnable timeout = () -> fail("no answer");

  /**
   * Starts connecting. With {@code whenInRange} the system keeps trying for as long as it takes, which
   * is how a keyboard that was switched off comes back on its own.
   */
  void connect(boolean whenInRange) {
    if (closed) return;
    waitingToReturn = whenInRange;
    try {
      if (gatt != null) gatt.close();
      gatt = device.connectGatt(context, whenInRange, callback, BluetoothDevice.TRANSPORT_LE);
    } catch (RuntimeException e) {
      gatt = null;
    }
    if (gatt == null) { fail("Bluetooth refused the connection"); return; }
    main.removeCallbacks(timeout);
    if (!whenInRange) main.postDelayed(timeout, CONNECT_TIMEOUT_MS);
  }

  void close() {
    closed = true;
    ready = false;
    main.removeCallbacksAndMessages(null);
    try { if (gatt != null) { gatt.disconnect(); gatt.close(); } } catch (RuntimeException ignored) {}
    gatt = null;
  }

  private void fail(String why) {
    if (closed) return;
    boolean wasReady = ready;
    close();
    if (wasReady) events.onLost(this); else events.onFailed(this, why, reached);
  }

  private final BluetoothGattCallback callback = new BluetoothGattCallback() {
    @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
      main.post(() -> {
        if (closed || g != gatt) return;
        if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
          reached = true;
          events.onDetail(name + ": link up, looking for MIDI");
          try {
            g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
            if (!g.discoverServices()) fail("could not read its services");
          } catch (RuntimeException e) {
            fail("could not read its services");
          }
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
          if (ready) { fail("dropped"); return; }
          // A first attempt often fails for no reason the keyboard is to blame for; try again before giving up.
          if (!waitingToReturn && ++connectTries < CONNECT_TRIES) {
            events.onDetail(name + ": no link (code " + status + "), trying again");
            main.postDelayed(() -> connect(false), 700L);
          } else if (!waitingToReturn) {
            fail("no link (code " + status + ")");
          }
        }
      });
    }

    @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
      main.post(() -> {
        if (closed || g != gatt) return;
        BluetoothGattService service = status == BluetoothGatt.GATT_SUCCESS ? g.getService(BluetoothMidi.MIDI_SERVICE) : null;
        BluetoothGattCharacteristic io = service == null ? null : service.getCharacteristic(MIDI_IO);
        if (io == null) { fail(status == BluetoothGatt.GATT_SUCCESS ? "it has no MIDI service" : "services unreadable (code " + status + ")"); return; }
        subscribe(g, io);
      });
    }

    @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
      main.post(() -> {
        if (closed || g != gatt || !CLIENT_CONFIG.equals(d.getUuid())) return;
        if (status == BluetoothGatt.GATT_SUCCESS) { becomeReady(g, d.getCharacteristic()); return; }
        // Usually the keyboard wants to be paired first. The system starts that itself; give it time.
        if (++subscribeTries < SUBSCRIBE_TRIES) {
          events.onDetail(name + ": not allowed to listen yet (code " + status + "), trying again");
          main.postDelayed(() -> { if (!closed && g == gatt) subscribe(g, d.getCharacteristic()); }, 3000L);
        } else {
          fail("it would not send notes (code " + status + ")");
        }
      });
    }

    // Android 13 and later call the three-argument form; earlier versions the two-argument one.
    @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
      packet(c, value);
    }

    @SuppressWarnings("deprecation")
    @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
      packet(c, c.getValue());
    }
  };

  @SuppressWarnings("deprecation")
  private void subscribe(BluetoothGatt g, BluetoothGattCharacteristic io) {
    try {
      g.setCharacteristicNotification(io, true);
      BluetoothGattDescriptor config = io.getDescriptor(CLIENT_CONFIG);
      // A keyboard without the switch sends notes anyway.
      if (config == null) { becomeReady(g, io); return; }
      boolean sent;
      if (Build.VERSION.SDK_INT >= 33) {
        sent = g.writeDescriptor(config, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == android.bluetooth.BluetoothStatusCodes.SUCCESS;
      } else {
        config.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
        sent = g.writeDescriptor(config);
      }
      if (!sent) fail("it would not send notes");
    } catch (RuntimeException e) {
      fail("it would not send notes");
    }
  }

  private void becomeReady(BluetoothGatt g, BluetoothGattCharacteristic io) {
    if (ready) return;
    main.removeCallbacks(timeout);
    connectTries = 0;
    subscribeTries = 0;
    waitingToReturn = false;
    ready = true;
    // The Bluetooth MIDI rules ask for one read after connecting; some keyboards wait for it.
    try { g.readCharacteristic(io); } catch (RuntimeException ignored) {}
    events.onReady(this);
  }

  private void packet(BluetoothGattCharacteristic c, byte[] value) {
    if (closed || value == null || !MIDI_IO.equals(c.getUuid())) return;
    BleMidi.parse(value, value.length, (note, velocity) -> main.post(() -> { if (!closed) events.onNoteOn(this, note, velocity); }));
  }
}
