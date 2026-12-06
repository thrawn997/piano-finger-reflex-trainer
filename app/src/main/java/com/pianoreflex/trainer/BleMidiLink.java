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
  /** How long each step may take before the keyboard is given up on. The clock restarts at every step. */
  private static final long LINK_MS = 25000L, STEP_MS = 20000L, PAIRING_MS = 90000L;
  /** A keyboard that was paired before needs a moment to switch encryption on before it will answer. */
  private static final long SETTLE_MS = 600L, NUDGE_MS = 8000L;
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
  private boolean waitingToReturn, reached, up, discovered, firstData, watchingBond;
  private int connectTries, subscribeTries;
  private String step = "connecting";

  BleMidiLink(Context context, BluetoothDevice device, String name, Events events) {
    this.context = context.getApplicationContext();
    this.device = device;
    this.name = name;
    this.events = events;
  }

  boolean ready() { return ready; }

  private final Runnable timeout = () -> fail("no answer while " + step);

  /** Restarts the clock for the step that has just begun. Pairing may need the player to accept a request. */
  private void allow(String doing, long ms) {
    step = doing;
    main.removeCallbacks(timeout);
    if (!waitingToReturn || reached) main.postDelayed(timeout, pairing() ? PAIRING_MS : ms);
  }

  private boolean pairing() {
    try { return device.getBondState() == BluetoothDevice.BOND_BONDING; } catch (RuntimeException e) { return false; }
  }

  private String bondWord() {
    try {
      int b = device.getBondState();
      return b == BluetoothDevice.BOND_BONDED ? "paired" : b == BluetoothDevice.BOND_BONDING ? "pairing" : "not paired";
    } catch (RuntimeException e) {
      return "pairing unknown";
    }
  }

  /** Pairing is run by the system, sometimes with a request the player has to accept; this follows it. */
  private final android.content.BroadcastReceiver bondWatcher = new android.content.BroadcastReceiver() {
    @Override public void onReceive(Context c, android.content.Intent intent) {
      BluetoothDevice d = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
      if (closed || d == null || !d.equals(device)) return;
      int now = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE);
      int before = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE);
      if (now == BluetoothDevice.BOND_BONDING) {
        events.onDetail(name + ": pairing. If a pairing request appears, accept it");
        allow("pairing", PAIRING_MS);
      } else if (now == BluetoothDevice.BOND_BONDED) {
        events.onDetail(name + ": paired");
        // Whatever was waiting on the pairing is asked for again.
        BluetoothGatt g = gatt;
        if (g == null || ready) return;
        allow(discovered ? "asking it to send notes" : "reading its services", STEP_MS);
        main.postDelayed(() -> { if (!closed && g == gatt && !ready && up) { if (discovered) resubscribe(g); else discover(g); } }, SETTLE_MS);
      } else if (before == BluetoothDevice.BOND_BONDING) {
        events.onDetail(name + ": pairing did not complete");
      }
    }
  };

  private void watchBond(boolean on) {
    try {
      if (on && !watchingBond) {
        androidx.core.content.ContextCompat.registerReceiver(context, bondWatcher,
            new android.content.IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        watchingBond = true;
      } else if (!on && watchingBond) {
        watchingBond = false;
        context.unregisterReceiver(bondWatcher);
      }
    } catch (RuntimeException ignored) {
      // Without the receiver the link still works; it just can't narrate the pairing.
    }
  }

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
    watchBond(true);
    allow("connecting", LINK_MS);
  }

  private void discover(BluetoothGatt g) {
    if (closed || g != gatt || discovered || !up) return;
    try {
      if (!g.discoverServices()) { fail("could not read its services"); return; }
    } catch (RuntimeException e) {
      fail("could not read its services");
      return;
    }
    // Some keyboards ignore the first request made while they are still settling in. Ask once more.
    main.postDelayed(() -> {
      if (closed || g != gatt || discovered || !up) return;
      events.onDetail(name + ": still reading its services (" + bondWord() + "), asking again");
      try { g.discoverServices(); } catch (RuntimeException ignored) {}
    }, NUDGE_MS);
  }

  private void resubscribe(BluetoothGatt g) {
    BluetoothGattService service = g.getService(BluetoothMidi.MIDI_SERVICE);
    BluetoothGattCharacteristic io = service == null ? null : service.getCharacteristic(MIDI_IO);
    if (io != null) subscribe(g, io);
  }

  void close() {
    closed = true;
    ready = false;
    watchBond(false);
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
          up = true;
          discovered = false;
          events.onDetail(name + ": link up (" + bondWord() + "), reading its services");
          allow("reading its services", STEP_MS);
          main.postDelayed(() -> discover(g), SETTLE_MS);
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
          up = false;
          if (ready) { fail("dropped"); return; }
          main.removeCallbacks(timeout);
          // While waiting for the keyboard to appear the system keeps trying by itself.
          if (waitingToReturn) return;
          String what = reached ? "link dropped (code " + status + ") while " + step : "no link (code " + status + ")";
          // A first attempt often fails for no reason the keyboard is to blame for; try again before giving up.
          if (++connectTries < CONNECT_TRIES) {
            events.onDetail(name + ": " + what + ", trying again");
            main.postDelayed(() -> connect(false), 700L);
          } else {
            fail(what);
          }
        }
      });
    }

    @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
      main.post(() -> {
        if (closed || g != gatt || ready) return;
        BluetoothGattService service = status == BluetoothGatt.GATT_SUCCESS ? g.getService(BluetoothMidi.MIDI_SERVICE) : null;
        BluetoothGattCharacteristic io = service == null ? null : service.getCharacteristic(MIDI_IO);
        if (io == null) { fail(status == BluetoothGatt.GATT_SUCCESS ? "it has no MIDI service" : "services unreadable (code " + status + ")"); return; }
        if (discovered) return;
        discovered = true;
        events.onDetail(name + ": MIDI found, asking it to send notes");
        allow("asking it to send notes", STEP_MS);
        subscribe(g, io);
      });
    }

    @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
      main.post(() -> {
        if (closed || g != gatt || !CLIENT_CONFIG.equals(d.getUuid())) return;
        if (status == BluetoothGatt.GATT_SUCCESS) { becomeReady(g, d.getCharacteristic()); return; }
        // Usually the keyboard wants to be paired first. The system normally starts that itself; make sure, and give it time.
        if (++subscribeTries < SUBSCRIBE_TRIES) {
          events.onDetail(name + ": not allowed to listen yet (code " + status + ", " + bondWord() + "), trying again");
          try { if (device.getBondState() == BluetoothDevice.BOND_NONE) device.createBond(); } catch (RuntimeException ignored) {}
          allow("pairing", PAIRING_MS);
          main.postDelayed(() -> { if (!closed && g == gatt && !ready && up) subscribe(g, d.getCharacteristic()); }, 4000L);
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
      if (!sent) again(g, io, "busy");
    } catch (RuntimeException e) {
      again(g, io, e.getClass().getSimpleName());
    }
  }

  /** The request to send notes could not even be made, usually because pairing is still going on. Wait and repeat. */
  private void again(BluetoothGatt g, BluetoothGattCharacteristic io, String why) {
    if (++subscribeTries >= SUBSCRIBE_TRIES + 2) { fail("it would not send notes (" + why + ")"); return; }
    events.onDetail(name + ": could not ask yet (" + why + ", " + bondWord() + "), trying again");
    main.postDelayed(() -> { if (!closed && g == gatt && !ready && up) subscribe(g, io); }, 2500L);
  }

  private void becomeReady(BluetoothGatt g, BluetoothGattCharacteristic io) {
    if (ready) return;
    main.removeCallbacks(timeout);
    connectTries = 0;
    subscribeTries = 0;
    waitingToReturn = false;
    ready = true;
    step = "connected";
    try {
      // The Bluetooth MIDI rules ask for one read after connecting; some keyboards wait for it.
      g.readCharacteristic(io);
      // Shorter gaps between radio slots, so a key press is heard sooner. Asked for last, once the setting up is done.
      g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
    } catch (RuntimeException ignored) {}
    events.onReady(this);
  }

  private void packet(BluetoothGattCharacteristic c, byte[] value) {
    if (closed || value == null || !MIDI_IO.equals(c.getUuid())) return;
    if (!firstData) {
      firstData = true;
      StringBuilder hex = new StringBuilder();
      for (int i = 0; i < Math.min(value.length, 8); i++) hex.append(String.format(java.util.Locale.US, "%02X ", value[i]));
      main.post(() -> { if (!closed) events.onDetail(name + ": first data " + hex.toString().trim()); });
    }
    BleMidi.parse(value, value.length, (note, velocity) -> main.post(() -> { if (!closed) events.onNoteOn(this, note, velocity); }));
  }
}
