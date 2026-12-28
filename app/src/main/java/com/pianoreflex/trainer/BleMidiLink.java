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
import android.os.SystemClock;
import androidx.core.os.HandlerCompat;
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
  private static final int LOGGED_PACKETS = 12;

  /** All called on the main thread. */
  interface Events {
    void onReady(BleMidiLink link);
    /**
     * Try the system service if Android refused to open a GATT client or the keyboard answered but
     * setup failed. Only wait for the keyboard to come into range if we actually started listening.
     */
    void onFailed(BleMidiLink link, String why, boolean trySystem);
    /** A working connection dropped. */
    void onLost(BleMidiLink link);
    /** @param at when the note reached this device, on the {@link SystemClock#elapsedRealtime} clock. */
    default void onNoteOff(BleMidiLink link, int note, long at) {}
    void onNoteOn(BleMidiLink link, int note, int velocity, long at);
    default void onSustain(BleMidiLink link, boolean down, long at) {}
    void onDetail(String line);
  }

  final BluetoothDevice device;
  final String name;
  private final Context context;
  private final Events events;
  private final Handler main = new Handler(Looper.getMainLooper());
  /**
   * Key presses go to the main thread through here. While a redraw is waiting for the next frame the
   * ordinary queue is held back, which would keep a press waiting up to a whole frame; these are not held.
   */
  private final Handler urgent = HandlerCompat.createAsync(Looper.getMainLooper());
  private BluetoothGatt gatt;
  private volatile boolean ready, closed;
  private boolean waitingToReturn, reached, up, discovered, firstData, watchingBond;
  private int connectTries, subscribeTries;
  private String step = "connecting";
  private boolean stalePairing;
  /** Counted on the Bluetooth thread, only for the diagnostic record. */
  private volatile int packets, notes, strays;

  BleMidiLink(Context context, BluetoothDevice device, String name, Events events) {
    this.context = context.getApplicationContext();
    this.device = device;
    this.name = name;
    this.events = events;
  }

  boolean ready() { return ready; }

  /** The fine detail, for the diagnostic record only. */
  private void log(String line) { DiagLog.log("ble", name + ": " + line); }

  private static String hex(byte[] value, int most) {
    if (value == null) return "nothing";
    StringBuilder hex = new StringBuilder();
    for (int i = 0; i < Math.min(value.length, most); i++) hex.append(String.format(java.util.Locale.US, "%02X ", value[i]));
    if (value.length > most) hex.append("… ");
    return hex.append('(').append(value.length).append(" bytes)").toString();
  }

  /** The last eight digits are the same for every standard service, so the first eight say which it is. */
  private static String brief(UUID id) {
    String s = id.toString();
    return s.endsWith("-0000-1000-8000-00805f9b34fb") ? s.substring(4, 8) : s.substring(0, 8);
  }

  private String kind() {
    try {
      int t = device.getType();
      return t == BluetoothDevice.DEVICE_TYPE_LE ? "low energy" : t == BluetoothDevice.DEVICE_TYPE_DUAL ? "dual" : t == BluetoothDevice.DEVICE_TYPE_CLASSIC ? "classic" : "unknown type";
    } catch (RuntimeException e) {
      return "type unreadable";
    }
  }

  private final Runnable timeout = () -> {
    log("gave up waiting while " + step + " (link " + (up ? "up" : "down") + ", " + bondWord() + ")");
    stalePairing = up && !discovered && bonded();
    fail("no answer while " + step);
  };

  /** Restarts the clock for the step that has just begun. Pairing may need the player to accept a request. */
  private void allow(String doing, long ms) {
    step = doing;
    main.removeCallbacks(timeout);
    if (!waitingToReturn || reached) main.postDelayed(timeout, pairing() ? PAIRING_MS : ms);
  }

  /**
   * True once a paired keyboard has connected and then never answered. That is what an out-of-date
   * pairing looks like: one side has forgotten the other, so nothing gets through until it is paired afresh.
   */
  boolean stalePairing() { return stalePairing; }

  private boolean bonded() {
    try { return device.getBondState() == BluetoothDevice.BOND_BONDED; } catch (RuntimeException e) { return false; }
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
      log("pairing state " + before + " -> " + now + ", reason " + intent.getIntExtra("android.bluetooth.device.extra.REASON", -1));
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
      log("connecting, attempt " + (connectTries + 1) + (whenInRange ? ", waiting for it to appear" : "") + " (" + kind() + ", " + bondWord() + ")");
      gatt = device.connectGatt(context, whenInRange, callback, BluetoothDevice.TRANSPORT_LE);
    } catch (RuntimeException e) {
      log("connecting threw " + e);
      gatt = null;
    }
    if (gatt == null) {
      // An immediate refusal also affects auto-connect. Keep retries on this link so close()
      // cancels them and never start a fresh, unbounded wait-for-range cycle on this failure.
      if (++connectTries < CONNECT_TRIES) {
        events.onDetail(name + ": Bluetooth refused the connection, trying again");
        main.postDelayed(() -> connect(whenInRange), 700L * connectTries);
      } else {
        fail("Bluetooth refused the connection", true);
      }
      return;
    }
    watchBond(true);
    allow("connecting", LINK_MS);
  }

  private void discover(BluetoothGatt g) {
    if (closed || g != gatt || discovered || !up) return;
    try {
      boolean asked = g.discoverServices();
      log("asked for its services, accepted " + asked);
      if (!asked) { fail("could not read its services"); return; }
    } catch (RuntimeException e) {
      log("asking for its services threw " + e);
      fail("could not read its services");
      return;
    }
    // Some keyboards ignore the first request made while they are still settling in. Ask once more.
    main.postDelayed(() -> {
      if (closed || g != gatt || discovered || !up) return;
      events.onDetail(name + ": still reading its services (" + bondWord() + "), asking again");
      try { log("asked for its services again, accepted " + g.discoverServices()); } catch (RuntimeException e) { log("asking again threw " + e); }
    }, NUDGE_MS);
  }

  private void resubscribe(BluetoothGatt g) {
    BluetoothGattService service = g.getService(BluetoothMidi.MIDI_SERVICE);
    BluetoothGattCharacteristic io = service == null ? null : service.getCharacteristic(MIDI_IO);
    if (io != null) subscribe(g, io);
  }

  void close() {
    if (!closed) log("closing (" + step + ", " + packets + " packets, " + notes + " key presses heard)");
    closed = true;
    ready = false;
    watchBond(false);
    main.removeCallbacksAndMessages(null);
    try { if (gatt != null) { gatt.disconnect(); gatt.close(); } } catch (RuntimeException ignored) {}
    gatt = null;
  }

  private void fail(String why) {
    fail(why, reached);
  }

  private void fail(String why, boolean trySystem) {
    if (closed) return;
    log("failed, " + why);
    boolean wasReady = ready;
    close();
    if (wasReady) events.onLost(this); else events.onFailed(this, why, trySystem);
  }

  private final BluetoothGattCallback callback = new BluetoothGattCallback() {
    @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
      log("link state " + newState + " (2 is connected, 0 is not), code " + status);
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
        if (closed || g != gatt) return;
        describe(g, status);
        if (ready) return;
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
      log("answer to the request to send notes, code " + status + " (0 is yes)");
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

    @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value, int status) {
      log("first read answered, code " + status + ", " + hex(value, 12));
    }

    @SuppressWarnings("deprecation")
    @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
      // Android 13 and later answer through the form above instead.
      if (Build.VERSION.SDK_INT < 33) log("first read answered, code " + status + ", " + hex(c.getValue(), 12));
    }

    @Override public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
      log("packet size now " + mtu + ", code " + status);
    }

    @Override public void onServiceChanged(BluetoothGatt g) {
      log("the keyboard says its services changed");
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

  /** Writes down everything the keyboard offers, which is what shows why MIDI could not be found or used. */
  private void describe(BluetoothGatt g, int status) {
    try {
      StringBuilder all = new StringBuilder();
      for (BluetoothGattService s : g.getServices()) all.append(brief(s.getUuid())).append(' ');
      log("services read, code " + status + ", " + g.getServices().size() + " of them, " + all.toString().trim());
      BluetoothGattService midi = g.getService(BluetoothMidi.MIDI_SERVICE);
      if (midi == null) { log("no MIDI service among them"); return; }
      for (BluetoothGattCharacteristic c : midi.getCharacteristics()) {
        StringBuilder switches = new StringBuilder();
        for (BluetoothGattDescriptor d : c.getDescriptors()) switches.append(brief(d.getUuid())).append(' ');
        // Properties are a set of flags: 0x10 means it can send notes unasked, 0x02 read, 0x04 and 0x08 write.
        log("MIDI part " + brief(c.getUuid()) + ", properties 0x" + Integer.toHexString(c.getProperties())
            + ", permissions 0x" + Integer.toHexString(c.getPermissions()) + ", switches " + switches.toString().trim());
      }
    } catch (RuntimeException e) {
      log("could not list its services, " + e);
    }
  }

  @SuppressWarnings("deprecation")
  private void subscribe(BluetoothGatt g, BluetoothGattCharacteristic io) {
    try {
      boolean listening = g.setCharacteristicNotification(io, true);
      BluetoothGattDescriptor config = io.getDescriptor(CLIENT_CONFIG);
      // A keyboard without the switch sends notes anyway.
      if (config == null) { log("listening " + listening + ", and it has no switch to turn on"); becomeReady(g, io); return; }
      boolean sent;
      String answer;
      if (Build.VERSION.SDK_INT >= 33) {
        int code = g.writeDescriptor(config, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
        sent = code == android.bluetooth.BluetoothStatusCodes.SUCCESS;
        answer = "code " + code;
      } else {
        config.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
        sent = g.writeDescriptor(config);
        answer = String.valueOf(sent);
      }
      log("listening " + listening + ", request to send notes made, " + answer + " (attempt " + (subscribeTries + 1) + ")");
      if (!sent) again(g, io, "busy");
    } catch (RuntimeException e) {
      log("request to send notes threw " + e);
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
      boolean read = g.readCharacteristic(io);
      // Shorter gaps between radio slots, so a key press is heard sooner. Asked for last, once the setting up is done.
      boolean faster = g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
      log("ready. First read asked for " + read + ", faster link asked for " + faster);
    } catch (RuntimeException e) {
      log("ready, but the first read threw " + e);
    }
    events.onReady(this);
  }

  private void packet(BluetoothGattCharacteristic c, byte[] value) {
    if (closed || value == null) return;
    // Taken here, on the Bluetooth thread, so the time of a press does not include any wait for the main thread.
    final long at = SystemClock.elapsedRealtime();
    if (!MIDI_IO.equals(c.getUuid())) {
      if (strays++ < LOGGED_PACKETS) log("data from somewhere else (" + brief(c.getUuid()) + ") " + hex(value, 12));
      return;
    }
    if (!firstData) {
      firstData = true;
      StringBuilder hex = new StringBuilder();
      for (int i = 0; i < Math.min(value.length, 8); i++) hex.append(String.format(java.util.Locale.US, "%02X ", value[i]));
      main.post(() -> { if (!closed) events.onDetail(name + ": first data " + hex.toString().trim()); });
    }
    int before = notes;
    final int EVENT_NOTE = 0, EVENT_SUSTAIN = 1;
    java.util.ArrayList<int[]> heard = new java.util.ArrayList<>(2);
    int last = BleMidi.parseKeys(value, value.length,
        (note, velocity, stamp) -> heard.add(new int[]{EVENT_NOTE, note, velocity, stamp}),
        (down, stamp) -> heard.add(new int[]{EVENT_SUSTAIN, down ? 1 : 0, 0, stamp}));
    for (int[] one : heard) {
      // Events that waited for the same radio slot arrive together. The keyboard's clock says how far apart they were played.
      final long played = at - BleMidi.earlier(one[3], last);
      if (one[0] == EVENT_SUSTAIN) {
        final boolean down = one[1] != 0;
        urgent.post(() -> {
          if (!closed) events.onSustain(this, down, played);
        });
      } else {
        if (one[2] > 0) notes++;
        final int note = one[1], velocity = one[2];
        urgent.post(() -> {
          if (closed) return;
          if (velocity == 0) events.onNoteOff(this, note, played);
          else events.onNoteOn(this, note, velocity, played);
        });
      }
    }
    // The first packets are kept whole. After that only the ones with a key press in them, so a
    // keyboard that sends a steady stream of timing data can't push everything else out of the record.
    packets++;
    if (packets <= LOGGED_PACKETS) log("packet " + packets + ", " + hex(value, 20) + ", key presses in it " + (notes - before));
    else if (notes > before) DiagLog.key("ble", name + ": packet " + packets + " with a key press, " + hex(value, 12));
    else if (packets % 500 == 0) log(packets + " packets so far, " + notes + " key presses");
  }
}
