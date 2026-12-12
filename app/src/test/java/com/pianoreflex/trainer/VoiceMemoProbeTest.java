package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.pm.PackageManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class VoiceMemoProbeTest {
  @Test public void theLineSaysWhatTheDeviceHasAndThatNothingMayBeRecordedYet() {
    Application app = RuntimeEnvironment.getApplication();
    shadowOf(app.getPackageManager()).setSystemFeature(PackageManager.FEATURE_MICROPHONE, true);
    String line = VoiceMemoProbe.describe(app);
    assertTrue(line, line.startsWith("voice memo: microphone yes, speech recognition on the device "));
    assertTrue(line, line.contains(", speech recognition by a service "));
    // Declared in the manifest but never asked for, so it is not held.
    assertTrue(line, line.endsWith(", permission to record no"));
  }

  @Test public void aDeviceWithoutAMicrophoneSaysSo() {
    Application app = RuntimeEnvironment.getApplication();
    shadowOf(app.getPackageManager()).setSystemFeature(PackageManager.FEATURE_MICROPHONE, false);
    assertTrue(VoiceMemoProbe.describe(app).startsWith("voice memo: microphone no,"));
  }

  @Test public void theAppDeclaresThePermissionWithoutRequiringAMicrophone() throws Exception {
    Application app = RuntimeEnvironment.getApplication();
    String[] asked = app.getPackageManager().getPackageInfo(app.getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions;
    assertEquals(1, java.util.Arrays.stream(asked).filter("android.permission.RECORD_AUDIO"::equals).count());
  }
}
