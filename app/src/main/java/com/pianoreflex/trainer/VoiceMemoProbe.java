package com.pianoreflex.trainer;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.speech.SpeechRecognizer;

/**
 * What the device offers for a spoken memo, for the diagnostic log. It only asks the system what is
 * there: nothing is recorded and no permission is asked for.
 */
final class VoiceMemoProbe {
  private VoiceMemoProbe() {}

  /** One line: whether there is a microphone, speech recognition on the device or otherwise, and the permission. */
  static String describe(Context context) {
    return "voice memo: microphone " + yesNo(() -> context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_MICROPHONE))
        + ", speech recognition on the device " + (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ? yesNo(() -> SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) : "not before Android 12")
        + ", speech recognition by a service " + yesNo(() -> SpeechRecognizer.isRecognitionAvailable(context))
        + ", permission to record " + yesNo(() -> context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED);
  }

  private interface Fact { boolean is(); }

  /** A device that throws when asked is written down as that, not left out. */
  private static String yesNo(Fact fact) {
    try {
      return fact.is() ? "yes" : "no";
    } catch (RuntimeException e) {
      return "could not be asked (" + e.getClass().getSimpleName() + ")";
    }
  }
}
