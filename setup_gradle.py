import os

FILES = {
"settings.gradle": """pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "PianoFingerReflexTrainer"
include(":app")
""",
"build.gradle": """plugins { id 'com.android.application' version '8.7.2' apply false }
""",
"gradle.properties": """org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
android.useAndroidX=true
""",
"app/build.gradle": """plugins { id 'com.android.application' }
android {
  namespace 'com.pianoreflex.trainer'
  compileSdk 35
  defaultConfig {
    applicationId "com.pianoreflex.trainer"
    minSdk 26
    targetSdk 35
    versionCode 1
    versionName "1.0.0"
  }
  compileOptions {
    sourceCompatibility JavaVersion.VERSION_17
    targetCompatibility JavaVersion.VERSION_17
  }
}
dependencies {}
""",
"app/src/main/AndroidManifest.xml": """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
  <uses-feature android:name="android.hardware.midi" android:required="false" />
  <uses-feature android:name="android.hardware.usb.host" android:required="false" />
  <application
      android:allowBackup="true"
      android:icon="@drawable/ic_launcher"
      android:label="Finger Reflex Trainer"
      android:theme="@android:style/Theme.DeviceDefault.NoActionBar">
    <activity
        android:name=".MainActivity"
        android:configChanges="orientation|screenSize|screenLayout|keyboardHidden|keyboard|uiMode"
        android:exported="true">
      <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
      </intent-filter>
    </activity>
  </application>
</manifest>
""",
"app/src/main/res/drawable/ic_launcher.xml": """<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
  <path android:fillColor="#181C26" android:pathData="M0,0h108v108h-108z"/>
  <path android:fillColor="#F8FAFC" android:pathData="M20,26h20v56h-20z"/>
  <path android:fillColor="#FB923C" android:pathData="M44,26h20v56h-20z"/>
  <path android:fillColor="#F8FAFC" android:pathData="M68,26h20v56h-20z"/>
  <path android:fillColor="#090D16" android:pathData="M36,26h12v34h-12z"/>
  <path android:fillColor="#090D16" android:pathData="M60,26h12v34h-12z"/>
</vector>
"""
}

for p, c in FILES.items():
  d = os.path.dirname(p)
  if d: os.makedirs(d, exist_ok=True)
  open(p, "w", encoding="utf-8").write(c)
