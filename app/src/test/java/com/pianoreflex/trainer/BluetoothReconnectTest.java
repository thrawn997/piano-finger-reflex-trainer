package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.content.Context;
import android.os.Looper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowBluetoothDevice;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = BluetoothReconnectTest.Keyboard.class)
public class BluetoothReconnectTest {
  @Implements(BluetoothDevice.class)
  public static class Keyboard extends ShadowBluetoothDevice {
    final List<Boolean> attempts = new ArrayList<>();
    boolean throwOnOpen, allowDirect;

    @Override @Implementation
    protected BluetoothGatt connectGatt(Context context, boolean autoConnect, BluetoothGattCallback callback, int transport) {
      attempts.add(autoConnect);
      if (throwOnOpen) throw new IllegalStateException("Bluetooth is unavailable");
      return allowDirect && !autoConnect ? super.connectGatt(context, false, callback, transport) : null;
    }
  }

  private final BluetoothDevice piano = ShadowBluetoothDevice.newInstance("02:00:00:00:00:01");
  private final Keyboard keyboard = Shadow.extract(piano);
  private final List<Boolean> results = new ArrayList<>();
  private final NativeMidiController controller = new NativeMidiController(RuntimeEnvironment.getApplication(),
      new NativeMidiController.Listener() {
        @Override public void onDevicesChanged(List<String> names) {}
        @Override public void onDetails(String lines) {}
        @Override public void onNoteOn(int note, int velocity, String name, long at) {}
      });

  @Before public void noSystemMidiFallback() {
    ReflectionHelpers.setField(controller, "midiManager", null);
  }

  @After public void close() { controller.close(); }

  private void advance(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

  @Test public void nullGattRetriesWithBackoffAndReportsFailureOnce() {
    controller.openBluetooth(piano, "Piano", results::add);
    advance(699);
    assertEquals(List.of(false), keyboard.attempts);
    advance(1400);
    assertEquals(List.of(false, false), keyboard.attempts);
    assertTrue(results.isEmpty());
    advance(1);
    assertEquals(List.of(false), results);
    advance(60000);
    assertEquals(List.of(false, false, false), keyboard.attempts);
    assertEquals(List.of(false), results);
  }

  @Test public void exceptionFromAndroidStopsAfterThreeAttempts() {
    keyboard.throwOnOpen = true;
    controller.openBluetooth(piano, "Piano", results::add);
    assertEquals(1, keyboard.attempts.size());
    advance(60000);
    assertEquals(3, keyboard.attempts.size());
    assertEquals(List.of(false), results);
  }

  @Test public void pickingAnotherKeyboardAndClosingEachCancelPendingRetries() {
    controller.openBluetooth(piano, "Piano", results::add);
    BluetoothDevice other = ShadowBluetoothDevice.newInstance("02:00:00:00:00:02");
    Keyboard second = Shadow.extract(other);
    controller.openBluetooth(other, "Other", results::add);
    advance(800);
    assertEquals(1, keyboard.attempts.size());
    assertEquals(2, second.attempts.size());
    controller.close();
    advance(60000);
    assertEquals(2, second.attempts.size());
    assertTrue(results.isEmpty());
  }

  @Test public void aSilentKeyboardStillGetsAutoConnectButRefusedAutoConnectIsBounded() {
    keyboard.allowDirect = true;
    controller.openBluetooth(piano, "Piano", results::add);
    advance(60000);
    assertEquals(List.of(false, true, true, true), keyboard.attempts);
    assertEquals(List.of(false), results);
  }
}
