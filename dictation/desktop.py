# Copyright (c) 2026 Eldar Timraleev
"""Interactive desktop session shared by local and HTTP recognition."""

import json
import os
import sys
import time

import copykitten
import numpy as np
import sounddevice as sd

from . import engine
from .catalog import MODELS, BACKENDS, MULTILINGUAL, NAMES, WHISPER, languages, select_language, tiny_plan
from .console import console_focused, show_tray_console
from .filtering import HallucinationFilter
from .i18n import UI_LANG, t
from .settings import CONFIG_FILE, FS, HALLUC_FILE, LANGUAGE

if os.name == "nt":
    from . import windows_input as inputs
elif sys.platform == "darwin" and "--worker" in sys.argv:
    from . import macos_input as inputs
else:
    from . import unix_input as inputs

STREAMING_MODE = False

# Streaming timings (only for STREAMING_MODE = True)
SILENCE_RMS = 0.012
SILENCE_FOR_PHRASE = 0.7
MAX_PHRASE_SEC = 4.0
MIN_PHRASE_SEC = 0.3
RMS_WINDOW = 0.2
SPEECH_START_RMS = 0.015


def record_hotkey():
    """
    Listens for a key/combination/mouse button press.
    Supports arbitrary combos: ctrl+shift+z, mouse_x+keyboard_f1, etc.
    Returns dict: {"keys": [{"type": "keyboard"|"mouse", "key": "..."}]}
    """
    print("\n" + "=" * 60)
    print(t("hotkey_title"))
    print("=" * 60)
    print(t("hotkey_hint"))

    time.sleep(0.5)

    pressed_kb, pressed_ms = inputs.capture()

    # Build result
    keys = []
    for k in sorted(pressed_kb):
        keys.append({"type": "keyboard", "key": k})
    for m in sorted(pressed_ms):
        keys.append({"type": "mouse", "key": m})

    time.sleep(0.3)
    return {"keys": keys}


MOUSE_NAMES = {
    "tt": {"right": "Тычканның уң төймәсе", "middle": "Тычканның урта төймәсе",
           "x": "Тычкан X1", "x2": "Тычкан X2", "_other": "Тычкан[{key}]"},
    "en": {"right": "RMB", "middle": "MMB", "x": "Mouse X1", "x2": "Mouse X2",
           "_other": "Mouse[{key}]"},
    # Keyboard key names come from the `keyboard` library and stay English
    # (CTRL, SPACE, F8) — those read fine in any locale. Mouse buttons do not.
    "ru": {"right": "Правая кнопка мыши", "middle": "Средняя кнопка мыши",
           "x": "Мышь X1", "x2": "Мышь X2", "_other": "Мышь[{key}]"},
}


def format_combo(cfg):
    """Pretty name for the combo."""
    parts = []
    mouse_names = MOUSE_NAMES.get(UI_LANG, MOUSE_NAMES["en"])
    for k in cfg["keys"]:
        if k["type"] == "mouse":
            parts.append(mouse_names.get(
                k["key"], mouse_names["_other"].format(key=k["key"])))
        else:
            parts.append(k["key"].upper())
    return " + ".join(parts)


def is_combo_pressed(cfg):
    """Checks that ALL keys/buttons in the combo are currently held."""
    return all(inputs.pressed(key["key"], key["type"]) for key in cfg["keys"])


DEFAULT_CHOICE = "1"


def model_label(backend, model_name):
    if backend in ("tinyasr", "multilingual"):
        return next((label for b, m, label in MODELS.values()
                     if (b, m) == (backend, model_name)), model_name)
    if backend == "sherpa":
        return "GigaAM v3 (ONNX)"
    if backend == "gigaam":
        return f"GigaAM v3 {model_name} (PyTorch)"
    return f"Whisper {model_name}"


def _choose_number(items, default=0):
    # The global key listener does not consume stdin. Mixing it with input()
    # could prepend the model shortcut to the next answer.
    for index, label in enumerate(items, 1):
        print(f"  [{index}] {label}")
    print(t("number_prompt", number=default + 1))
    digits = ""
    while True:
        key = inputs.read_key()
        if key == "enter":
            choice = int(digits) - 1 if digits else default
            if 0 <= choice < len(items):
                return choice
            digits = ""
            print(t("number_prompt", number=default + 1))
        elif key == "backspace":
            digits = digits[:-1]
        elif key and key.isdecimal() and len(key) == 1:
            digits = (digits + key)[:len(str(len(items))) + 1]


def select_model_backend(preferences=()):
    print("\n" + "=" * 60)
    print(t("model_title"))
    print("=" * 60)
    print(t("model_sherpa"))
    print()
    print(t("model_gigaam"))
    print()
    print(t("model_whisper", count=len(WHISPER)))
    # Without a GPU Whisper is barely faster than speaking. Say so.
    print(t("model_whisper_gpu") if engine.has_nvidia_gpu() else t("model_whisper_cpu"))
    print()
    print("  [4] GigaAM Multilingual v2 · " + t("model_languages", count=len(MULTILINGUAL)))
    print("  [5] TinyASR · INT4")
    print(t("model_prompt"))

    while True:
        ev = inputs.read_key()

        if ev == "enter":
            backend, model_name, label = MODELS[DEFAULT_CHOICE]
            print(t("model_chosen", label=label))
            return backend, model_name

        if ev == "5":
            packs = [item for item in MODELS.values() if item[0] == "tinyasr"]
            priority = {code: i for i, code in enumerate(preferences)}
            packs.sort(key=lambda item: min(priority.get(code, len(priority))
                                            for code in languages(*item[:2])))
            labels = [", ".join(NAMES[code] for code in languages(backend, name))
                      for backend, name, _ in packs]
            return packs[_choose_number(labels)][:2]
        if ev in MODELS:
            backend, model_name, label = MODELS[ev]
            print(t("model_chosen", label=label))
            print(t("confirm_or_redo"))
            while True:
                confirm = inputs.read_key()
                if confirm == "enter":
                    return backend, model_name
                if confirm == "esc":
                    return select_model_backend(preferences)


# Upstream only reconfigures through command-line flags, which a user who
# double-clicks the exe never sees. Offer it on every start instead.
STARTUP_WAIT = 5.0


def _wait_release(key):
    """Keeps a still-held menu key out of the combo we are about to record."""
    while inputs.pressed(key):
        time.sleep(0.02)
    time.sleep(0.3)


def startup_prompt(hotkey_cfg, backend, model_name):
    """Returns 'rebind', 'remodel' or None once the countdown runs out."""
    print("\n" + "=" * 60)
    print(t("start_key", combo=format_combo(hotkey_cfg)))
    print(t("start_model", label=model_label(backend, model_name)))
    print("=" * 60)
    print(t("start_actions"))

    deadline = time.time() + STARTUP_WAIT
    action = None
    while True:
        left = deadline - time.time()
        if left <= 0:
            break
        print(t("start_countdown", left=left), end="", flush=True)
        if not console_focused():
            time.sleep(0.05)
            continue
        if inputs.pressed("k"):
            action = "rebind"
        elif inputs.pressed("m"):
            action = "remodel"
        elif not inputs.pressed("enter"):
            time.sleep(0.05)
            continue
        break

    print("\r" + " " * 44 + "\r", end="", flush=True)
    if action:
        _wait_release("k" if action == "rebind" else "m")
    return action


def load_or_setup_config():
    rebind  = "--rebind"  in sys.argv
    remodel = "--remodel" in sys.argv

    cfg = {}
    if os.path.exists(CONFIG_FILE):
        try:
            with open(CONFIG_FILE, "r", encoding="utf-8") as f:
                cfg = json.load(f)
        except Exception:
            pass

    hotkey_cfg = {"keys": cfg["keys"]} if cfg.get("keys") else None
    backend    = cfg.get("backend")
    model_name = cfg.get("model_name")
    model_ok   = backend in BACKENDS and bool(model_name)

    # Everything is already configured and no flag was passed: show what we
    # have and give the user a few seconds to change it without knowing any flags.
    if hotkey_cfg and model_ok and not rebind and not remodel:
        action = None
        if os.getenv("DICTATE_TRAY") == "visible":
            action = startup_prompt(hotkey_cfg, backend, model_name)
        rebind  = action == "rebind"
        remodel = action == "remodel"

    # --- Hotkey ---
    if not rebind and hotkey_cfg:
        print(t("cfg_key", combo=format_combo(hotkey_cfg)))
    else:
        show_tray_console()
        hotkey_cfg = record_hotkey()
        print(t("hotkey_chosen", combo=format_combo(hotkey_cfg)))
        print(t("confirm_or_redo"))
        while True:
            ev = inputs.read_key()
            if ev == "enter":
                break
            if ev == "esc":
                hotkey_cfg = record_hotkey()
                print(t("hotkey_chosen", combo=format_combo(hotkey_cfg)))
                print(t("confirm_or_redo"))

    # --- Model ---
    if not remodel and model_ok:
        print(t("cfg_model", label=model_label(backend, model_name)))
    else:
        show_tray_console()
        preferences = cfg.get("speech_languages") or [LANGUAGE or UI_LANG]
        backend, model_name = select_model_backend(preferences)
        cfg.pop("speech_language", None)
        if backend in ("tinyasr", "multilingual", "whisper"):
            codes = list(languages(backend, model_name))
            if backend != "tinyasr":
                codes.insert(0, "auto")
            default = select_language(backend, model_name, None)
            if backend == "tinyasr":
                default = next((code for code in preferences if code in codes), default)
                if len(tiny_plan(model_name, preferences)) > 1:
                    # Loading additional packs requires an explicit selection.
                    codes.append("auto")
            labels = [t("lang_auto") if code == "auto" else f"{NAMES[code]} · {code}" for code in codes]
            selected = _choose_number(labels, codes.index(default)) if len(codes) > 1 else 0
            cfg["speech_language"] = codes[selected]

    new_cfg = {**cfg, "keys": hotkey_cfg["keys"], "backend": backend, "model_name": model_name}
    CONFIG_FILE.parent.mkdir(parents=True, exist_ok=True)
    with open(CONFIG_FILE, "w", encoding="utf-8") as f:
        json.dump(new_cfg, f, ensure_ascii=False, indent=2)

    time.sleep(0.3)
    return hotkey_cfg, backend, model_name, cfg.get("speech_language"), cfg.get("speech_languages", [])


def _clipboard_snapshot():
    """Returns ('text', str), ('image', (rgba_bytes, w, h)), or None."""
    try:
        return ("text", copykitten.paste())
    except copykitten.CopykittenError:
        pass
    try:
        return ("image", copykitten.paste_image())
    except copykitten.CopykittenError:
        pass
    return None


def _clipboard_restore(snapshot):
    if snapshot is None:
        return
    kind, data = snapshot
    try:
        if kind == "text":
            copykitten.copy(data)
        elif kind == "image":
            pixels, w, h = data
            copykitten.copy_image(pixels, w, h)
    except copykitten.CopykittenError:
        pass


def paste_target():
    if os.name == "nt":
        from .windows_text import paste_target as focused_window

        return focused_window()
    if sys.platform == "darwin":
        from AppKit import NSWorkspace

        app = NSWorkspace.sharedWorkspace().frontmostApplication()
        return app.processIdentifier() if app else None
    return None


def safe_paste(text, *, target):
    if os.name == "nt":
        from .windows_text import insert_text

        return insert_text(text, target)

    if sys.platform == "darwin" and (target is None or target != paste_target()):
        raise OSError("Frontmost application changed during recognition")
    snapshot = _clipboard_snapshot()
    copykitten.copy(text)
    pasteboard = None
    if sys.platform == "darwin":
        from AppKit import NSPasteboard

        pasteboard = NSPasteboard.generalPasteboard()
        change = pasteboard.changeCount()
    try:
        time.sleep(0.03)
        if pasteboard is not None and (target != paste_target() or pasteboard.changeCount() != change):
            raise OSError("Paste destination or clipboard changed")
        inputs.paste()
        # Apps can read the pasteboard asynchronously after handling Cmd+V.
        time.sleep(0.3 if pasteboard is not None else 0.05)
    finally:
        if pasteboard is None or pasteboard.changeCount() == change:
            _clipboard_restore(snapshot)


def get_rms(audio_flat):
    n = int(RMS_WINDOW * FS)
    if len(audio_flat) == 0:
        return 0.0
    chunk = audio_flat[-n:] if len(audio_flat) >= n else audio_flat
    return float(np.sqrt(np.mean(chunk ** 2)))


def filter_and_paste(raw_text, prev_text, halluc_filter):
    """Filters, pastes, and returns updated prev_text."""
    if not raw_text:
        return prev_text

    clean_text, removed = halluc_filter.check(raw_text) if halluc_filter else (raw_text, [])

    if removed:
        for rule_type, halluc_text in removed:
            print(t("halluc_hit", kind=rule_type, text=halluc_text), end="", flush=True)

    if not clean_text:
        return prev_text

    prefix = " " if prev_text else ""
    safe_paste(prefix + clean_text, target=paste_target())
    print(clean_text, end=" ", flush=True)
    return prev_text + prefix + clean_text


# ============== MODE 1: FULL PHRASE (default) ==============

def record_full(hotkey_cfg, recognize, halluc_filter):
    """
    Records all audio while the combo is held.
    Recognizes the FULL phrase after release.
    Best quality — Whisper sees the full context.
    """
    incoming = []

    def callback(indata, frames, time_info, status):
        if status:
            print(status, file=sys.stderr)
        incoming.append(indata.copy())

    with sd.InputStream(samplerate=FS, channels=1, callback=callback):
        print(t("rec_recording"), end="", flush=True)

        while is_combo_pressed(hotkey_cfg):
            time.sleep(0.03)

    # Combo released — collect and recognize
    if not incoming:
        print(t("rec_empty"))
        return

    audio = np.concatenate(incoming).flatten()
    duration = len(audio) / FS

    if duration < 0.3:
        print(t("rec_too_short", sec=duration))
        return

    print(t("rec_duration", sec=duration), end="", flush=True)

    raw_text = recognize(audio)

    if raw_text:
        filter_and_paste(raw_text, "", halluc_filter)
    else:
        print(t("rec_nothing"), end="")

    print(" ✅")


# ============== MODE 2: STREAMING ============================

def record_streaming(hotkey_cfg, recognize, halluc_filter):
    """
    Streaming: splits speech by pauses / timer
    and inserts fragments during recording.
    """
    incoming = []

    def callback(indata, frames, time_info, status):
        if status:
            print(status, file=sys.stderr)
        incoming.append(indata.copy())

    phrase_chunks = []
    prev_text = ""
    has_speech = False
    silence_start = None
    phrase_start = None

    def flush_phrase():
        nonlocal prev_text, phrase_chunks, has_speech, silence_start, phrase_start
        if not phrase_chunks:
            return
        audio = np.concatenate(phrase_chunks).flatten()
        if len(audio) / FS >= MIN_PHRASE_SEC:
            raw = recognize(audio, prev_text)
            prev_text = filter_and_paste(raw, prev_text, halluc_filter)
        phrase_chunks.clear()
        has_speech = False
        silence_start = None
        phrase_start = None

    with sd.InputStream(samplerate=FS, channels=1, callback=callback):
        print("\n🎙  ", end="", flush=True)

        while is_combo_pressed(hotkey_cfg):
            time.sleep(0.03)

            if not incoming:
                continue

            new_data = incoming.copy()
            incoming.clear()
            phrase_chunks.extend(new_data)

            current = np.concatenate(phrase_chunks).flatten()
            rms = get_rms(current)
            duration = len(current) / FS
            now = time.time()

            if rms > SPEECH_START_RMS:
                has_speech = True
                silence_start = None
                if phrase_start is None:
                    phrase_start = now
            elif rms < SILENCE_RMS:
                if has_speech and silence_start is None:
                    silence_start = now

            if (has_speech
                    and silence_start is not None
                    and (now - silence_start) >= SILENCE_FOR_PHRASE
                    and duration >= MIN_PHRASE_SEC):
                flush_phrase()

            if (phrase_start is not None
                    and (now - phrase_start) >= MAX_PHRASE_SEC):
                flush_phrase()

        # Recognize the remainder
        if incoming:
            phrase_chunks.extend(incoming)
            incoming.clear()
        flush_phrase()

    print(" ✅")


# ======================== START =============================

def main(*, remote=False):
    hotkey_cfg, backend, name, configured, preferences = load_or_setup_config()
    speech = select_language(backend, name, configured)
    if backend in ("tinyasr", "multilingual", "whisper"):
        print(t("lang_line", lang=NAMES.get(speech, t("lang_auto"))))
    if remote:
        from .remote import connect
        recognize = connect(backend, name, speech, preferences)
        halluc_filter = None  # The server already filtered this transcription.
    else:
        halluc_filter = HallucinationFilter(HALLUC_FILE)
        recognizer = engine.load_model(backend, name, speech=speech, speech_languages=preferences, gpu=True if "--gpu" in sys.argv else None)
        recognize = recognizer.recognize
        if backend == "gigaam" and recognizer.device == "cpu" and engine.has_nvidia_gpu():
            print(t("cpu_notice"))

    print(t("mode_line", mode=t("mode_streaming") if STREAMING_MODE else t("mode_full")))
    print(t("ready"))
    print(t("hold_and_speak", combo=format_combo(hotkey_cfg)))
    print(t("hint_streaming") if STREAMING_MODE else t("hint_full"))
    print(t("hint_exit"))
    print()

    record_fn = record_streaming if STREAMING_MODE else record_full

    while True:
        if is_combo_pressed(hotkey_cfg):
            record_fn(hotkey_cfg, recognize, halluc_filter)
        time.sleep(0.01)
