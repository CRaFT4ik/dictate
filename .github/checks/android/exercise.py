"""Black-box checks against the published universal APK on a disposable Android 15 emulator."""
import os
from pathlib import Path
import subprocess
import time
import wave

from google.protobuf.empty_pb2 import Empty
import grpc
import uiautomator2 as u2
import emulator_controller_pb2 as api
import emulator_controller_pb2_grpc as rpc

PACKAGE = "ru.er_log.dictate"
EVIDENCE = Path("evidence")
EVIDENCE.mkdir(exist_ok=True)
if os.getenv("GITHUB_ACTIONS") != "true":
    raise SystemExit("Run only on a fresh CI emulator")
d = u2.connect("emulator-5554")
assert d.shell("getprop ro.kernel.qemu").output.strip() == "1"
d.settings["wait_timeout"] = 10
controller = rpc.EmulatorControllerStub(grpc.insecure_channel("127.0.0.1:8554"))


def shot(name):
    d.screenshot(str(EVIDENCE / (name + ".png")))


def sh(command):
    result = d.shell(command)
    assert result.exit_code == 0, (command, result.output)
    return result.output


def wait(predicate, why, timeout=25):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if predicate():
            return
        time.sleep(.4)
    raise AssertionError(why)


def open_app():
    sh("am start -W -n " + PACKAGE + "/.MainActivity")
    d(text="Floating button").must_wait()


def inject():
    # Send known, non-personal speech into the emulator microphone, not directly to Vosk.
    with wave.open("speech.wav") as wav:
        assert wav.getnchannels() == 1 and wav.getsampwidth() == 2
        fmt = api.AudioFormat(samplingRate=wav.getframerate(), format=api.AudioFormat.AUD_FMT_S16)
        def packets():
            while chunk := wav.readframes(320):
                yield api.AudioPacket(format=fmt, audio=chunk)
        controller.injectAudio(packets(), timeout=20)


def check_navigation():
    d(description="Settings").click()
    d(text="Share diagnostic log").must_wait()
    w, h = d.window_size()
    for start, end in [(1, w - 2), (w - 2, 1)]:
        sh(f"input swipe {start} {h // 2} {end} {h // 2} 500")
        time.sleep(.8)
        d(text="Floating button").must_wait()
        d(description="Settings").click()
        d(text="Share diagnostic log").must_wait()
    d.press("back")
    print("Both back edges returned from Settings")
    sh("cmd uimode night yes")
    sh("settings put system font_scale 1.3")
    time.sleep(2)
    shot("dark-large")
    sh("settings put system font_scale 1.0")
    sh("cmd uimode night no")
    time.sleep(2)


def models():
    d(text="Speech models").click()
    download = d(textStartsWith="Download ·")
    download.must_wait()
    shot("catalog")
    download[0].click()
    d(text="Cancel").must_wait()
    wait(lambda: "speech_models" in sh("dumpsys notification --noredact"), "download notification")
    shot("downloading")
    d(text="Cancel").click()
    wait(lambda: download.count == 2, "cancel")
    print("Notification and cancellation verified")
    download[1].click()
    wait(lambda: d(text="In use").exists, "English model did not install", 180)
    download[0].click()
    wait(lambda: d(text="Use model").exists, "Russian model did not install", 180)
    d(text="Use model").click()
    time.sleep(.7)
    shot("switch")
    d(text="Use model").click()
    time.sleep(.7)
    d(description="Delete model")[0].click()
    d(text="Delete model").must_wait()
    d(text="Delete model")[d(text="Delete model").count - 1].click()
    download.must_wait()
    d.press("back")
    d(textContains="English (US)").must_wait()
    print("Model installation, switching and deletion verified")


def speech():
    sh("svc wifi disable")
    sh("svc data disable")
    time.sleep(2)
    wait(lambda: d.shell("ip route get 1.1.1.1").exit_code != 0, "offline routing")
    d(description="Start dictation").click()
    d(text="Listening").must_wait()
    shot("recording")
    inject()
    d(description="Stop recording").click()
    wait(lambda: d(text="Copy").exists, "offline recognition", 50)
    shot("history")
    d(text="Copy").click()
    wait(lambda: "zero" in controller.getClipboard(Empty(), timeout=4).text.lower(), "clipboard")
    print("Offline microphone, recognition, history and copy verified")
    d(text="Month").click()
    shot("stats")


def overlay():
    sh("appops set " + PACKAGE + " SYSTEM_ALERT_WINDOW allow")
    sh("settings put secure enabled_accessibility_services " + PACKAGE + "/.core.accessibility.PasteAccessibilityService")
    sh("settings put secure accessibility_enabled 1")
    d.press("home")
    open_app()
    wait(lambda: not d(text="Automatic paste").exists, "accessibility service did not start")
    d(text="Floating button").click()
    wait(lambda: d(descriptionStartsWith="Hold to dictate").exists, "overlay attachment")
    sh("am start -W -n test.dictate.editor/.Editor")
    editor = d(className="android.widget.EditText")
    editor.must_wait()
    x, y = d(descriptionStartsWith="Hold to dictate").center()
    shot("editor")
    hold = subprocess.Popen(["adb", "-s", "emulator-5554", "shell", "input", "swipe",
                             str(x), str(y), str(x), str(y), "11500"])
    time.sleep(1)
    inject()
    hold.wait(timeout=20)
    wait(lambda: "zero" in editor.get_text(), "external insertion", 30)
    assert editor.get_text().startswith("Before ") and editor.get_text().endswith(" after")
    shot("inserted")
    print("Overlay press, recognition and external selection replacement verified")
    sh("appops set " + PACKAGE + " SYSTEM_ALERT_WINDOW deny")
    sh("pm revoke " + PACKAGE + " android.permission.RECORD_AUDIO")
    sh("settings delete secure enabled_accessibility_services")
    time.sleep(1)
    open_app()
    d(text="Allow microphone").must_wait()
    assert not d(descriptionStartsWith="Hold to dictate").exists
    print("Permission revocation verified")


def report():
    # Intentional crash only after checking for unexpected failures.
    assert "FATAL EXCEPTION" not in sh("logcat -d -b crash")
    sh("am crash " + PACKAGE)
    time.sleep(3)
    d.press("back")
    open_app()
    d(description="Settings").click()
    d(text="Share diagnostic log").click()
    d(text="Fixture").click()
    d(text="Crash report verified").must_wait()
    print("Crash report exported and read by the test editor")


try:
    sh("logcat -c")
    sh("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural")
    open_app()
    shot("home")
    d(text="Floating button").click()
    wait(lambda: d.app_current()["package"] == "com.android.settings", "overlay settings")
    shot("overlay-permission")
    d.press("back")
    open_app()
    check_navigation()
    models()
    speech()
    overlay()
    report()
finally:
    shot("last")
    (EVIDENCE / "ui.xml").write_text(d.dump_hierarchy())
    (EVIDENCE / "crash.txt").write_text(sh("logcat -d -b crash")[-12000:])
    print("Last screen:", d.app_current())
