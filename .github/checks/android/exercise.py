"""Black-box checks against a universal R8 APK on a disposable Android 14 emulator."""
from contextlib import contextmanager, nullcontext
import io
import os
from PIL import Image
from pathlib import Path
import subprocess
import time
import wave
import emulator_controller_pb2 as api

from google.protobuf.empty_pb2 import Empty
import grpc
import uiautomator2 as u2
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


@contextmanager
def motion(name):
    # Only the disposable device and a public speech sample are recorded.
    target = "/sdcard/" + name + ".mp4"
    adb = ["adb", "-s", "emulator-5554"]
    recorder = subprocess.Popen(adb + ["shell", "screenrecord", "--size", "432x960",
                                      "--bit-rate", "1500000", "--time-limit", "75", target])
    try:
        time.sleep(1)
        yield
    finally:
        if recorder.poll() is None:
            d.shell("pkill -INT -x screenrecord")
            recorder.wait(timeout=12)
        subprocess.run(adb + ["pull", target, str(EVIDENCE)], check=True)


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
    # First-boot launcher ANRs occasionally cover the app on shared runners.
    launcher = d(textMatches="(Quickstep|Pixel Launcher) isn.t responding")
    wait(lambda: launcher.exists or d(text="Dictate").exists, "first frame")
    if launcher.exists:
        d(text="Close app").click()
    d(text="Dictate").must_wait(timeout=25)
    time.sleep(.8)


def edge_back(right=False):
    w, h = d.window_size()
    start, end = (w - 2, 1) if right else (1, w - 2)
    time.sleep(.65)
    sh(f"input swipe {start} {h // 2} {end} {h // 2} 500")
    time.sleep(.8)


def inject(file="speech.wav"):
    with wave.open(file) as wav:
        fmt = api.AudioFormat(samplingRate=wav.getframerate(), format=api.AudioFormat.AUD_FMT_S16)

        assert (wav.getframerate(), wav.getnchannels(), wav.getsampwidth()) == (16000, 1, 2)

        def packets():
            # The Russian sample starts 2 ms into the file. Prime the same
            # injected microphone stream before sending its first syllable.
            # Waiting before injectAudio would leave the virtual input closed.
            silence = api.AudioPacket(format=fmt, audio=bytes(320 * 2))
            for _ in range(100):
                yield silence
            while chunk := wav.readframes(320):
                yield api.AudioPacket(format=fmt, audio=chunk)
            # Keep QEMU's microphone open beyond the 800 ms phrase boundary.
            # Closing the stream does not guarantee delivery of trailing silence.
            for _ in range(100):
                yield silence

        # In buffered mode the emulator controls delivery. Sleeping here as
        # well starves the virtual microphone whenever the host is scheduled late.
        started = time.monotonic()
        controller.injectAudio(packets(), timeout=60)
        print(f"Injected {file} ({wav.getnframes()/16000 + 4:.2f}s including silence)"
              f" in {time.monotonic() - started:.2f}s")


def check_navigation():
    d(description="Settings").click()
    d(text="Tap to start and stop").must_wait()
    for right in [False, True]:
        edge_back(right)
        d(description="Settings").must_wait()
        d(description="Settings").click()
        d(text="Tap to start and stop").must_wait()
    d(text="Speech models").click()
    d(textStartsWith="Download ·").must_wait()
    edge_back()
    d(text="Tap to start and stop").must_wait()
    edge_back(True)
    d(description="Settings").must_wait()
    edge_back()
    wait(lambda: d.app_current()["package"] != PACKAGE, "system back to launcher")
    open_app()
    print("Both back edges returned from Settings")
    sh("cmd uimode night yes")
    sh("wm density 360")  # 320 dp wide
    sh("settings put system font_scale 1.3")
    # Window recreation may take several seconds on software-rendered devices.
    def compact_dark_frame():
        screen = d.screenshot().convert("RGB")
        return (max(screen.getpixel((4, 90))) < 80 and
                d(text="Allow microphone").exists and
                d(text="00:00").info["bounds"]["top"] < d(text="Allow microphone").info["bounds"]["top"] - 80)
    wait(compact_dark_frame, "dark mode and compact timer layout")
    time.sleep(1)
    shot("dark-large")
    sh("wm density reset")
    sh("settings put system font_scale 1.0")
    sh("cmd uimode night no")
    time.sleep(2)


def installed(label):
    if d(text="Retry").exists:
        raise AssertionError("WorkManager reported a model failure")
    return d(text=label).exists


def models():
    d(description="Settings").click()
    d(text="Speech models").click()
    download = d(textStartsWith="Download ·")
    wait(lambda: installed("In use"), "English model did not install", 300)
    download.must_wait()
    if d(textStartsWith="Primary ·").exists:
        d(textStartsWith="Primary ·").click()
        d(className="android.widget.EditText").set_text("Русский")
        # The input and result share the same name. The code only appears in the row.
        d(text="ru", className="android.widget.TextView").click()
        d(textStartsWith="Primary · Русский").must_wait()
        d(text="+ More languages").click()
        # Dismiss the IME before tapping the result. It can reposition the whole
        # Compose dialog while UiAutomator is resolving the row coordinates.
        d(className="android.widget.EditText").set_text("английский")
        english = d(text="en", className="android.widget.TextView")
        english.must_wait()
        time.sleep(1)
        if "mInputShown=true" in sh("dumpsys input_method"):
            d.press("back")
        time.sleep(1)
        shot("languages-search")
        english.click()
        time.sleep(.7)
        shot("languages-selected")
        d(text="Done").click()
        d(textStartsWith="English  ×").must_wait()
        wait(lambda: d(textContains="TinyASR").exists and not d(textContains="GigaAM").exists
             and not d(textContains="FastConformer").exists and download.count == 1, "language intersection")
        shot("languages")
        d(textStartsWith="English  ×").click()
        d(textContains="GigaAM").must_wait()
    time.sleep(.7)
    shot("catalog")
    download[0].click()
    d(text="Cancel").must_wait()
    wait(lambda: "channel=speech_models" in sh("dumpsys notification --noredact | grep NotificationRecord || true"),
         "download notification")
    shot("downloading")
    d(text="Cancel").click()
    wait(lambda: download.exists and not d(text="Cancel").exists, "cancel")
    print("Notification and cancellation verified")
    time.sleep(.8)
    download[0].click()
    wait(lambda: installed("Use model"), "Russian model did not install", 300)
    time.sleep(.6)
    d(text="Use model").click()
    time.sleep(.7)
    shot("switch")
    d.press("back")
    d(textContains="GigaAM").must_wait()
    d.press("back")
    d(description="Start dictation").click()
    d(text="Listening").must_wait()
    time.sleep(.8)
    vibration = sh("dumpsys vibrator_manager | grep -i dictate || true")
    print("Vibration service history:", vibration[-550:])
    inject("russian.wav")
    preview = d(textContains="похвал").wait(timeout=30)
    shot("russian-preview")
    if not preview:
        (EVIDENCE / "russian-preview.xml").write_text(d.dump_hierarchy())
        print("Missing preview, checking the final transcript separately")
    d(description="Stop recording").click()
    d(description="Start dictation").must_wait(timeout=60)
    d.swipe(.5, .82, .5, .13, .45)
    time.sleep(.8)
    shot("russian")
    d(textContains="похвал").must_wait()
    assert d(textContains="дуб").exists or d(textContains="любви").exists
    assert preview, "GigaAM final transcript passed but preview did not contain похвал"
    print("GigaAM Russian microphone recognition verified")
    d.swipe(.5, .2, .5, .9, .4)
    d(description="Settings").click()
    d(text="Speech models").click()
    installed_filter = d(textStartsWith="Installed ·")
    if installed_filter.exists(timeout=2):
        d(text="All models").click()
        installed_filter.click()
        d(textContains="FastConformer").must_wait()
        time.sleep(.6)
    d(text="Use model").click()
    time.sleep(.7)
    d(description="Delete model")[0].click()
    d(text="Delete model").must_wait()
    time.sleep(.6)
    d(text="Delete model")[d(text="Delete model").count - 1].click()
    if installed_filter.exists:
        installed_filter.click()
        d(text="All models").click()
    download.must_wait()
    d.press("back")
    d(textContains="English (US)").must_wait()
    d.press("back")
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
    d(textContains="zero").must_wait(timeout=15)
    shot("partial")
    started = time.monotonic()
    d(description="Stop recording").click()
    wait(lambda: d(description="Start dictation").exists, "decoding", 50)
    print("Live partial verified. Stop to idle in seconds:", round(time.monotonic() - started, 2))
    time.sleep(.7)
    d(text="Last 7 days").must_wait()
    shot("stats")
    d.swipe(.5, .82, .5, .32, .45)
    time.sleep(.7)
    if not d(text="Copy").exists:
        d.swipe(.5, .82, .5, .22, .45)
    d(text="Copy").must_wait()
    shot("history")
    if not d(textContains="zero").exists:
        d.swipe(.5, .2, .5, .46, .35)
    d(text="Copy")[0].click()
    wait(lambda: "zero" in controller.getClipboard(Empty(), timeout=4).text.lower(), "clipboard")
    print("Offline microphone, recognition, history and copy verified")
    d.swipe(.5, .2, .5, .9, .4)
    d.swipe(.5, .2, .5, .9, .4)
    time.sleep(.8)


def overlay():
    assert "allow" in sh("appops get " + PACKAGE + " SYSTEM_ALERT_WINDOW")
    # UiAutomation suppresses Android accessibility services. Enable the
    # actual service, then return to Dictate so it refreshes permissions.


    def connect_service():
        d.stop_uiautomator()
        sh("settings put secure enabled_accessibility_services " + PACKAGE +
           "/.core.accessibility.PasteAccessibilityService")
        sh("settings put secure accessibility_enabled 1")
        time.sleep(2)

    sh("settings put secure show_ime_with_hard_keyboard 1")
    connect_service()
    sh("input keyevent HOME")
    sh("am start -W -n " + PACKAGE + "/.MainActivity")
    time.sleep(2)
    wait(lambda: "FloatingButtonService" in sh("dumpsys activity services " + PACKAGE), "overlay service")
    sh("am start -W -n test.dictate.editor/.Editor")
    time.sleep(2)

    def capture(name):
        png = subprocess.check_output(["adb", "-s", "emulator-5554", "exec-out", "screencap", "-p"])
        (EVIDENCE / (name + ".png")).write_bytes(png)
        return Image.open(io.BytesIO(png)).convert("RGB")

    def mic_pixels(name):
        screen = capture(name)
        return [(i % screen.width, i // screen.width) for i, rgb in enumerate(screen.getdata())
                if rgb == (129, 241, 197)]

    def focus(key):
        sh("input keyevent KEYCODE_" + key)
        time.sleep(1)

    def overlay_notification():
        return f"|{PACKAGE}|1001|" in sh("cmd notification list")

    focus("F2")
    assert len(mic_pixels("editor")) > 200, "missing microphone over editor"
    assert not overlay_notification(), "idle microphone notification"
    sh("input keyevent KEYCODE_BACK")
    hidden = False
    deadline = time.monotonic() + 1.5
    while time.monotonic() < deadline:
        visible = len(mic_pixels("keyboard-closing")) > 200
        assert not (hidden and visible), "microphone flashed back while closing keyboard"
        hidden = not visible
    assert hidden and not mic_pixels("keyboard-closed"), "overlay with dismissed keyboard"
    focus("F2")
    assert len(mic_pixels("keyboard-reopened")) > 200, "missing overlay after reopening keyboard"
    focus("F1")
    assert not mic_pixels("no-focus"), "overlay over a non-editable control"
    focus("F5")
    assert len(mic_pixels("ime-only")) > 200, "missing microphone over an IME-only editor"
    focus("F3")
    assert len(mic_pixels("numeric")) > 200, "no microphone over a numeric field"
    sh("input text 123456789012345678901234567890")
    deleting = subprocess.Popen(["adb", "-s", "emulator-5554", "shell",
                                 "for i in 1 2 3 4 5 6 7 8 9 10; do input keyevent DEL DEL DEL; sleep .08; done"])
    try:
        for i in range(3):
            assert len(mic_pixels(f"delete-{i}")) > 200, "microphone vanished while deleting"
    finally:
        assert deleting.wait(timeout=15) == 0
    focus("F4")
    assert not mic_pixels("password"), "overlay over a password"
    focus("F2")
    mint = mic_pixels("returned")
    assert len(mint) > 200
    print("Input focus, numeric editor, protected field and focus return verified")
    x, y = [round(sum(axis) / len(mint)) for axis in zip(*mint)]
    # Move the microphone before recording. A drag must not
    # start dictation, otherwise the next tap will finish it prematurely.
    sh(f"input swipe {x} {y} {x} {y - 200} 350")
    time.sleep(.6)
    moved = capture("moved")
    moved_mint = [(i % moved.width, i // moved.width) for i, rgb in enumerate(moved.getdata())
                  if rgb == (129, 241, 197)]
    assert len(moved_mint) > 200
    previous_y = y
    x, y = [round(sum(axis) / len(moved_mint)) for axis in zip(*moved_mint)]
    assert y < previous_y - 100
    sh(f"input tap {x} {y}")
    time.sleep(.8)
    def recording(frame):
        return sum(1 for r, g, b in frame.getdata() if r > 240 and 120 < g < 170 and b < 150) > 250

    assert recording(capture("before-blur"))
    focus("F1")
    assert not recording(capture("after-blur")) and not mic_pixels("hidden")
    focus("F2")
    assert len(mic_pixels("idle-again")) > 200, "recording did not cancel on focus change"
    print("Capture cancelled when the original field lost focus")
    sh(f"input tap {x} {y}")
    time.sleep(1)
    inject()
    sh(f"input tap {x} {y}")
    # Keep UiAutomation disconnected until offline decoding and paste finish.
    # The progress ring has the same tint as the idle disc. Reconnecting
    # UiAutomation at the ring would disconnect the IME before paste.
    def idle_after_stop():
        frame = capture("after-stop")
        restored = sum(frame.getpixel(point) == (129, 241, 197) for point in moved_mint)
        return restored >= .85 * len(moved_mint)

    wait(idle_after_stop, "external decoding", 40)
    time.sleep(.7)
    assert not overlay_notification(), "microphone notification after stop"
    d.start_uiautomator()
    editor = d(className="android.widget.EditText")
    wait(lambda: "zero" in editor.get_text(), "external insertion", 10)
    text = editor.get_text()
    assert text.startswith("Before ") and "[selection]" not in text and text.endswith("  after"), repr(text)
    shot("inserted")
    print("Two taps, recognition and external selection replacement verified")
    sh("settings delete secure enabled_accessibility_services")
    open_app()
    d(description="Settings").click()
    d(text="Tap to start and stop").must_wait()
    time.sleep(.8)
    controls = capture("preferences")
    # The preview belongs inside settings. The actual window must not
    # cover the checkbox at the position to which it was dragged.
    assert sum(controls.getpixel(point) == (129, 241, 197) for point in moved_mint) < 50
    toggle = d(text="Floating button")
    def overlay_checked():
        # Compose may expose the text separately from the checked parent.
        from xml.etree import ElementTree
        nodes = ElementTree.fromstring(d.dump_hierarchy()).iter("node")
        for node in nodes:
            if node.get("checkable") == "true" and any(n.get("text") == "Floating button" for n in node.iter("node")):
                return node.get("checked") == "true"
        return None

    assert overlay_checked(), "floating button default"
    toggle.click()
    d.press("back")
    d(description="Settings").click()
    toggle.must_wait()
    time.sleep(.6)
    assert overlay_checked() is False
    toggle.click()
    wait(overlay_checked, "floating button switch")
    time.sleep(.6)
    d(text="Only with the keyboard open").click()
    d(text="Tap to start and stop").click()
    d(textContains="hold to record").must_wait()
    d.swipe(.5, .84, .5, .56, .5)
    time.sleep(.7)
    for title in ["Size", "Transparency"]:
        slider = d(description=title)
        slider.must_wait()
        bounds = slider.info["bounds"]
        d.click((bounds["left"] + bounds["right"] * 3) // 4, slider.center()[1])
        time.sleep(.6)
    shot("custom")
    assert not d(text="60 dp").exists and not d(text="0%").exists
    d.press("back")
    time.sleep(.8)
    # Reconnect after revocation and check the new size and mode.
    connect_service()
    sh("input keyevent HOME")
    sh("am start -W -n " + PACKAGE + "/.MainActivity")
    wait(lambda: "FloatingButtonService" in sh("dumpsys activity services " + PACKAGE), "auto reconnect")
    sh("am start -W -n test.dictate.editor/.Editor")
    time.sleep(2)
    screen = capture("custom-editor")
    # Find the tinted border over the editor's light background near the right edge.
    w, h = screen.size
    points = [(i % w, i // w) for i, (r, g, b) in enumerate(screen.getdata())
              if g - r > 20 and g > b and i % w > w * .6 and h * .3 < i // w < h * .7]
    def custom_mic(frame):
        return sum(1 for point in points if frame.getpixel(point) == screen.getpixel(point)) > len(points) * .75

    assert len(points) > len(mint)
    assert not any(screen.getpixel(point) == (129, 241, 197) for point in points)
    x, y = [round(sum(axis) / len(points)) for axis in zip(*points)]
    focus("F1")
    assert not custom_mic(capture("outside-without-ime"))
    focus("F6")
    assert custom_mic(capture("focused-without-ime")), "focus mode missing without keyboard"
    assert "mInputShown=true" not in sh("dumpsys input_method"), "keyboard unexpectedly visible"
    focus("F3")
    assert custom_mic(capture("focused-with-ime")), "focus mode missing with keyboard"
    sh("input keyevent KEYCODE_BACK")
    deadline = time.monotonic() + 1.5
    while time.monotonic() < deadline:
        assert custom_mic(capture("focus-retained")), "button disappeared during IME close in focus mode"
    focus("F4")
    assert not custom_mic(capture("protected-focus-mode"))
    focus("F6")
    assert custom_mic(capture("refocused-without-ime"))
    print("Focus-only overlay works without an IME, during dismissal and on refocus")
    hold = subprocess.Popen(["adb", "-s", "emulator-5554", "shell", "input", "swipe",
                             str(x), str(y), str(x), str(y), "3500"])
    time.sleep(1)
    active = capture("held")
    assert recording(active)
    hold.wait(timeout=8)
    print("Live resizing, transparency and hold mode verified")
    sh("settings delete secure enabled_accessibility_services")
    d.start_uiautomator()
    sh("appops set " + PACKAGE + " SYSTEM_ALERT_WINDOW deny")
    sh("pm revoke " + PACKAGE + " android.permission.RECORD_AUDIO")
    time.sleep(1)
    open_app()
    d(text="Allow microphone").must_wait()
    assert "FloatingButtonService" not in sh("dumpsys activity services " + PACKAGE)
    d(description="Settings").click()
    d(textContains="hold to record").must_wait()
    assert not d(text="60 dp").exists and not d(text="0%").exists
    shot("restored")
    print("Permission revocation and preference persistence verified")


def check_language_picker():
    def choose(title, option, expected_title):
        row = d(text=title)
        if not row.exists:
            d.swipe(.5, .82, .5, .25, .45)
            # screenrecord can leave accessibility one frame behind the fling.
            row.must_wait(timeout=15)
            time.sleep(.8)
        row.click()
        d(text=option).must_wait()
        time.sleep(.5)
        shot("languages-" + option)
        d(text=option).click()
        d(text=expected_title).must_wait(timeout=15)
        time.sleep(.8)

    if os.getenv("CHECKOUT_APK") == "true":
        # English is also the emulator default. These choices must update even
        # when the effective language of every string remains unchanged.
        # Setup already selected English explicitly via Android settings.
        choose("App language", "System default", "Settings")
        d(text="System default").must_wait()
        choose("App language", "English", "Settings")
        d(text="English").must_wait()
    choose("App language", "Русский", "Настройки")
    assert "ru" in sh("cmd locale get-app-locales " + PACKAGE + " --user 0")
    choose("Язык интерфейса", "Татарча", "Көйләүләр")
    assert "tt" in sh("cmd locale get-app-locales " + PACKAGE + " --user 0")
    choose("Кушымта теле", "Системадагыча", "Settings")
    assert "[]" in sh("cmd locale get-app-locales " + PACKAGE + " --user 0")
    print("Language picker updates Android locales and restores the system default")


def report():
    # Intentional crash only after checking for unexpected failures.
    assert PACKAGE not in sh("logcat -d -b crash")
    sh("am crash " + PACKAGE)
    time.sleep(3)
    d.press("back")
    open_app()
    d(description="Settings").click()
    d(text="Tap to start and stop").must_wait()
    time.sleep(.6)
    d.swipe(.5, .82, .5, .23, .4)
    if not d(text="Share diagnostic log").exists:
        d.swipe(.5, .82, .5, .23, .4)
    d(text="Share diagnostic log").click()
    d(text="Fixture").click()
    d(text="Crash report verified").must_wait()
    timings = sh("logcat -d -s DictateTiming:I")
    print(timings)
    assert timings.count("Studio stop-to-result") >= 2 and "Overlay stop-to-result" in timings
    print("Crash report exported and read by the test editor")


try:
    sh("logcat -c")
    open_app()
    d(text="Step 1 of 4").must_wait()
    d(textMatches="Choose a (model|language)").click()
    download = d(textStartsWith="Download ·")
    download.must_wait()
    if d(textStartsWith="Primary ·").exists:
        d(textContains="FastConformer").must_wait()
        download[0].click()
    else:
        wait(lambda: download.count == 2, "setup model picker")
        download[1].click()
    d(text="Allow microphone").must_wait()
    d(text="Step 2 of 4").must_wait()
    d(textContains="FastConformer").must_wait()
    print("Setup continued with the English download in progress")
    shot("setup")
    d(text="Continue").click()
    d(resourceId="com.android.permissioncontroller:id/permission_allow_foreground_only_button").click()
    d(text="Allow display over other apps").must_wait()
    d(text="Step 3 of 4").must_wait()
    for code, title in [("ru", "Продолжить"), ("tt", "Дәвам итү"), ("en", "Continue")]:
        sh(f"cmd locale set-app-locales {PACKAGE} --user 0 --locales {code}")
        d(text=title).must_wait(timeout=20)
        time.sleep(1)
        shot(code)
    print("Android per-app language selection verified")
    d(text="Continue").click()
    d(text="Open Settings").click()
    wait(lambda: d.app_current()["package"] == "com.android.settings", "overlay settings")
    d(text="Dictate").must_wait(timeout=20)
    time.sleep(.6)
    shot("overlay-permission")
    d(text="Dictate").click()
    switch = d(packageName="com.android.settings", checkable=True, clickable=True)
    switch.must_wait()
    assert switch.info["enabled"] and not switch.info["checked"]
    shot("overlay-switch")
    switch.click()
    wait(lambda: switch.info["checked"], "overlay grant")
    print("System overlay switch enabled")
    d.press("back")
    d(text="Dictate").must_wait()
    d.press("back")
    open_app()
    d(text="Automatic paste").must_wait()
    d(text="Step 4 of 4").must_wait()
    d(text="Finish setup later in Settings").click()
    d(description="Settings").must_wait()
    time.sleep(.7)
    assert not d(text="Floating button").exists and not d(text="Speech models").exists
    shot("home")
    d(text="Automatic paste").click()
    d(text="App info").must_wait()
    time.sleep(.6)
    shot("restricted-help")
    d(text="App info").click()
    wait(lambda: d.app_current()["package"] == "com.android.settings", "app details")
    d.press("back")
    d(text="Open Settings").must_wait()
    d.press("back")
    time.sleep(.8)
    models()
    try:
        with motion("speech") if os.getenv("RECORD_SPEECH") == "true" else nullcontext():
            speech()
        overlay()
        with motion("language-switch"):
            sh("logcat -b events -c")
            check_language_picker()
            lifecycle = sh("logcat -b events -d -s wm_on_create_called wm_on_destroy_called")
            restarts = [line for line in lifecycle.splitlines() if PACKAGE + ".MainActivity" in line]
            print("Language switch activity events:", restarts)
            if os.getenv("CHECKOUT_APK") == "true":
                assert not restarts, "Language change recreated MainActivity"
    except Exception:
        shot("failure")
        (EVIDENCE / "failure.xml").write_text(d.dump_hierarchy())
        raise
    finally:
        sh("am force-stop " + PACKAGE)
        open_app()
        report()
        d.press("home")
        sh("am force-stop " + PACKAGE)
        open_app()
        with motion("navigation"):
            check_navigation()
finally:
    shot("last")
    (EVIDENCE / "ui.xml").write_text(d.dump_hierarchy())
    (EVIDENCE / "crash.txt").write_text(sh("logcat -d -b crash")[-12000:])
    print("Last screen:", d.app_current())
