#!/usr/bin/env bash
# Run only on a fresh CI emulator. Test data never enters the app packages.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "$(adb shell getprop ro.kernel.qemu)" == 1 ]]
package=ru.er_log.dictate
apk=android/app/build/outputs/apk
python3 - <<'PY'
from pathlib import Path
import wave
for source, code in (("russian.wav", "ru"), ("speech.wav", "en")):
    with wave.open(source) as audio:
        assert audio.getparams()[:3] == (1, 2, 16000)
        Path(code + ".pcm").write_bytes(audio.readframes(audio.getnframes()))
PY

cleanup() {
    adb shell svc wifi enable
    adb shell svc data enable
    adb uninstall "$package.test" || true
    adb uninstall "$package" || true
}
trap cleanup EXIT
adb install "$apk/debug/app-debug.apk"
adb install -t "$apk/androidTest/debug/app-debug-androidTest.apk"
adb shell pm grant "$package" android.permission.POST_NOTIFICATIONS
adb shell run-as "$package" mkdir -p cache
for file in ru.pcm en.pcm giga.tar.bz2; do
    adb shell -T "run-as $package sh -c 'cat > cache/$file'" < "$file"
    test "$(adb shell run-as "$package" stat -c %s cache/"$file")" = "$(stat -c %s "$file")"
done
adb shell am instrument -w -e fixtures emulator \
    -e class "$package.core.models.OfflineDecoderTest" \
    "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$RUNNER_TEMP/decoder-results"
adb logcat -d -s DecoderCheck:I
grep -Fq 'OK (1 test)' "$RUNNER_TEMP/decoder-results"
