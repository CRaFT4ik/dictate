#!/usr/bin/env bash
# A separate, non-networked text editor to test insertion and the share intent.
set -euo pipefail
cd "$(dirname "$0")"
sdk="$ANDROID_HOME/platforms/android-35/android.jar"
mkdir classes
cat >AndroidManifest.xml <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="test.dictate.editor">
  <uses-permission android:name="android.permission.RECORD_AUDIO"/>
  <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35"/>
  <application android:debuggable="true" android:label="Fixture">
    <activity android:name=".Editor" android:exported="true">
      <intent-filter>
        <action android:name="android.intent.action.SEND"/>
        <category android:name="android.intent.category.DEFAULT"/>
        <data android:mimeType="text/plain"/>
      </intent-filter>
    </activity>
  </application>
</manifest>
XML
javac --release 11 -cp "$sdk" -d classes Editor.java
d8 --min-api 26 --lib "$sdk" classes/test/dictate/editor/Editor.class
aapt2 link -I "$sdk" --manifest AndroidManifest.xml -o editor.apk
zip -q editor.apk classes.dex
keytool -genkeypair -keystore "$RUNNER_TEMP/editor.p12" -storepass android -alias editor -keyalg RSA -dname CN=Fixture
apksigner sign --ks "$RUNNER_TEMP/editor.p12" --ks-pass pass:android editor.apk
adb install -g editor.apk
