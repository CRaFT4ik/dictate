# Copyright (c) 2026 Eldar Timraleev
#
# Packaged build of dictate.py for the single-file Windows launcher.
# Differences from upstream are marked with  # [exe]

import os
import sys
import shutil
import subprocess
import importlib.util
import traceback

sys.stdout.reconfigure(encoding="utf-8", errors="replace")
sys.stderr.reconfigure(encoding="utf-8", errors="replace")


# [exe] Writable home for config / models / caches. The launcher sets this;
# running the script directly falls back to the script's own directory.
SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
DICTATE_HOME = os.environ.get("DICTATE_HOME") or SCRIPT_DIR
os.makedirs(DICTATE_HOME, exist_ok=True)


# ============== INTERFACE LANGUAGE ===================================
# [exe] Russian Windows gets Russian prompts. DICTATE_UI_LANG=ru|en overrides.
# Only what the user reads is translated; pip output and Python tracebacks stay
# as they come.

def _ui_lang():
    forced = os.environ.get("DICTATE_UI_LANG", "").strip().lower()
    if forced in ("ru", "en"):
        return forced
    try:
        import ctypes
        LANG_RUSSIAN = 0x19
        primary = ctypes.windll.kernel32.GetUserDefaultUILanguage() & 0x3FF
        return "ru" if primary == LANG_RUSSIAN else "en"
    except Exception:
        return "en"


UI_LANG = _ui_lang()

STRINGS = {
    "dep_core":       {"en": "core",           "ru": "основные"},
    "deps_installing": {
        "en": "\nInstalling {label} dependencies: {names}",
        "ru": "\nУстанавливаю компоненты ({label}): {names}",
    },
    "deps_wait": {
        "en": "(one-time download, this can take a while)\n",
        "ru": "(разовая загрузка, это может занять время)\n",
    },

    "halluc_missing":  {"en": "⚠ Hallucinations file not found: {path}",
                        "ru": "⚠ Файл галлюцинаций не найден: {path}"},
    "halluc_loaded":   {"en": "Hallucination filter: {e} exact, {s} substrings, {r} regex",
                        "ru": "Фильтр галлюцинаций: {e} точных, {s} подстрок, {r} регулярок"},
    "halluc_hit":      {"en": "\n  ⛔ HALLUCINATION [{kind}]: «{text}»",
                        "ru": "\n  ⛔ ГАЛЛЮЦИНАЦИЯ [{kind}]: «{text}»"},

    "hotkey_title":    {"en": "  RECORD KEY / COMBINATION SETUP",
                        "ru": "  ВЫБОР КЛАВИШИ ДЛЯ ЗАПИСИ"},
    "hotkey_hint": {
        "en": ("  Hold the desired key, key combo, or mouse button.\n"
               "  You can combine keyboard + mouse.\n"
               "  Hold for ~1 second, then release.\n"
               "  Waiting...\n"),
        "ru": ("  Зажмите нужную клавишу, сочетание или кнопку мыши.\n"
               "  Клавиатуру и мышь можно сочетать.\n"
               "  Подержите около секунды и отпустите.\n"
               "  Жду...\n"),
    },
    "hotkey_chosen":   {"en": "\n  → Selected combo: [{combo}]",
                        "ru": "\n  → Выбрано: [{combo}]"},
    "confirm_or_redo": {"en": "  ENTER — confirm, ESC — choose again.",
                        "ru": "  ENTER — подтвердить, ESC — выбрать заново."},

    "model_title":     {"en": "  MODEL SELECTION", "ru": "  ВЫБОР МОДЕЛИ"},
    "model_sherpa": {
        "en": ("  [1]  GigaAM v3, light          Russian only  — default\n"
               "       Same model as [2] and the same punctuation, run by ONNX:\n"
               "       ~0.4 GB of RAM instead of 2 GB, and it loads instantly."),
        "ru": ("  [1]  GigaAM v3, облегчённая    только русский  — по умолчанию\n"
               "       Та же модель и та же пунктуация, что в [2], но через ONNX:\n"
               "       0.4 ГБ памяти вместо 2 ГБ и мгновенный запуск."),
    },
    "model_gigaam": {
        "en": ("  [2]  GigaAM v3, PyTorch        Russian only\n"
               "       The heavyweight original: ~2 GB of RAM, slower to start.\n"
               "       Can use an NVIDIA GPU with --gpu."),
        "ru": ("  [2]  GigaAM v3, PyTorch        только русский\n"
               "       Тяжёлый вариант: ~2 ГБ памяти, дольше запускается.\n"
               "       Умеет считать на видеокарте NVIDIA с флагом --gpu."),
    },
    "model_whisper":   {"en": "  [3]  Whisper large-v3-turbo    99 languages",
                        "ru": "  [3]  Whisper large-v3-turbo    99 языков"},
    "model_whisper_gpu": {
        "en": "       Pick it if you dictate in something other than Russian.",
        "ru": "       Берите, если диктуете не только на русском.",
    },
    "model_whisper_cpu": {
        "en": ("       No NVIDIA GPU detected — Whisper would run at ~1.4x\n"
               "       realtime here: ~10s of waiting per 15s of speech."),
        "ru": ("       Видеокарта NVIDIA не найдена — здесь Whisper будет\n"
               "       думать около 10 секунд над каждыми 15 секундами речи."),
    },
    "model_prompt":    {"en": "  Press 1, 2 or 3, or just ENTER for the default [1]:",
                        "ru": "  Нажмите 1, 2 или 3, либо просто ENTER для варианта [1]:"},
    "model_chosen":    {"en": "\n  → Selected: {label}", "ru": "\n  → Выбрано: {label}"},

    "cfg_key":         {"en": "Record key: [{combo}]", "ru": "Клавиша записи: [{combo}]"},
    "cfg_model":       {"en": "Model: {label}", "ru": "Модель: {label}"},
    "start_key":       {"en": "  Record key : {combo}", "ru": "  Клавиша : {combo}"},
    "start_model":     {"en": "  Model      : {label}", "ru": "  Модель  : {label}"},
    "start_actions":   {"en": "  K — change key     M — change model     ENTER — start now",
                        "ru": "  K — сменить клавишу   M — сменить модель   ENTER — старт"},
    "start_countdown": {"en": "\r  starting in {left:.0f}s...   ",
                        "ru": "\r  запуск через {left:.0f} с...   "},

    "loading_sherpa":  {"en": "Loading GigaAM v3 (ONNX, {threads} threads)...",
                        "ru": "Загружаю GigaAM v3 (ONNX, потоков: {threads})..."},
    "sherpa_downloading": {
        "en": "\nDownloading the recognition model, {mb:.0f} MB (one time):",
        "ru": "\nСкачиваю модель распознавания, {mb:.0f} МБ (один раз):",
    },
    "loading_gigaam":  {"en": "Loading GigaAM v3 {name} on {device}...",
                        "ru": "Загружаю GigaAM v3 {name} ({device})..."},
    "loading_whisper": {"en": "Loading Whisper {name} on {device} ({ct})...",
                        "ru": "Загружаю Whisper {name} ({device}, {ct})..."},
    "gpu_failed":      {"en": "\n⚠ GPU init failed ({err})",
                        "ru": "\n⚠ Не удалось задействовать видеокарту ({err})"},
    "gpu_fallback":    {"en": "⚠ Falling back to CPU — recognition will be slower.\n",
                        "ru": "⚠ Переключаюсь на процессор — будет медленнее.\n"},
    "torch_no_cuda":   {"en": "\n--gpu was requested but torch {ver} has no CUDA support.",
                        "ru": "\nЗапрошен --gpu, но установленный torch {ver} без поддержки CUDA."},
    "torch_replacing": {"en": "Replacing it with the CUDA build (~2.5 GB download).\n",
                        "ru": "Заменяю его на сборку с CUDA (~2.5 ГБ загрузки).\n"},
    "torch_replaced":  {"en": "\nPyTorch replaced — restart the app.",
                        "ru": "\nPyTorch заменён — запустите программу заново."},
    "tf_incompatible": {"en": "\nGigaAM is incompatible with transformers {ver}; "
                              "installing the 4.x line instead.",
                        "ru": "\nGigaAM несовместим с transformers {ver}; "
                              "ставлю версию ветки 4.x."},
    "tf_downgraded":   {"en": "\nDependency downgraded — restart the app.",
                        "ru": "\nКомпонент заменён — запустите программу заново."},

    "loading_filter":  {"en": "\nLoading hallucination filter...",
                        "ru": "\nЗагружаю фильтр галлюцинаций..."},
    "lang_line":       {"en": "Selected detection language: {lang}",
                        "ru": "Язык распознавания: {lang}"},
    "lang_auto":       {"en": "auto-detect", "ru": "автоопределение"},
    "cpu_notice": {
        "en": ("Running on CPU — fast enough (~23x realtime). Add --gpu for ~2.6x\n"
               "more speed, at the cost of a ~2.5 GB CUDA download."),
        "ru": ("Работаю на процессоре — этого достаточно. Флаг --gpu даёт ускорение\n"
               "примерно в 2.6 раза ценой загрузки ~2.5 ГБ."),
    },
    "mode_line":       {"en": "Mode: {mode}", "ru": "Режим: {mode}"},
    "mode_streaming":  {"en": "STREAMING (chunked)", "ru": "ПОТОКОВЫЙ (по кускам)"},
    "mode_full":       {"en": "FULL (after release)", "ru": "ЦЕЛИКОМ (после отпускания)"},
    "ready":           {"en": "Model is ready.", "ru": "Модель готова."},
    "hold_and_speak":  {"en": "\nHold [{combo}] and speak.",
                        "ru": "\nЗажмите [{combo}] и говорите."},
    "hint_streaming":  {"en": "Pauses → text is inserted during recording.",
                        "ru": "На паузах текст вставляется прямо во время записи."},
    "hint_full":       {"en": "Release → text will be recognized and inserted.",
                        "ru": "Отпустите — текст распознается и вставится."},
    "hint_exit":       {"en": "Ctrl+C — exit.", "ru": "Ctrl+C — выход."},

    "rec_recording":   {"en": "\n🎙  recording... ", "ru": "\n🎙  запись... "},
    "rec_empty":       {"en": "(empty)", "ru": "(пусто)"},
    "rec_too_short":   {"en": "(too short: {sec:.1f}s)", "ru": "(слишком коротко: {sec:.1f} с)"},
    "rec_duration":    {"en": "({sec:.1f}s) → ", "ru": "({sec:.1f} с) → "},
    "rec_nothing":     {"en": "(nothing recognized)", "ru": "(ничего не распознано)"},

    "bye":             {"en": "\nBye.", "ru": "\nПока."},
    "error_title":     {"en": "  ERROR", "ru": "  ОШИБКА"},
    "dll_hint": {
        "en": ("A Windows library failed to load. Install the Microsoft Visual C++\n"
               "Redistributable and try again:\n"
               "  https://aka.ms/vs/17/release/vc_redist.x64.exe"),
        "ru": ("Не загрузилась системная библиотека Windows. Установите\n"
               "Microsoft Visual C++ Redistributable и запустите снова:\n"
               "  https://aka.ms/vs/17/release/vc_redist.x64.exe"),
    },
}


def t(key, **kw):
    text = STRINGS[key].get(UI_LANG) or STRINGS[key]["en"]
    return text.format(**kw) if kw else text


# ============== DEPENDENCY AUTO-INSTALL ==============================
# Core packages are needed for the script to even start.
# Per-backend packages (Whisper / GigaAM) are installed lazily inside
# load_model() — no point pulling ~2 GB of GigaAM deps if the user picked
# Whisper, and vice versa.

CORE_DEPS = [
    # (import name, pip name)
    ("numpy",       "numpy"),
    ("copykitten",  "copykitten"),
    ("sounddevice", "sounddevice"),
    ("keyboard",    "keyboard"),
    ("mouse",       "mouse"),
]

WHISPER_DEPS = [
    ("faster_whisper", "faster-whisper"),
]

# [exe] The light path: GigaAM v3 e2e RNN-T exported to ONNX and run by
# sherpa-onnx. Same weights and the same punctuation-aware head as the PyTorch
# backend — measured character-identical output on the test sample — but 417 MB of
# RAM instead of 2 GB, a 0.6s load instead of 7.6s, and no PyTorch at all, which
# takes the install from 1.8 GB down to about 350 MB.
#
# The export is the one the Android app Govorun (github.com/amidexe/govorun-lite)
# ships, republished from salute-developers/GigaAM (MIT). sherpa-onnx is Apache-2.0.
SHERPA_DEPS = [
    ("sherpa_onnx", "sherpa-onnx"),
]

SHERPA_BASE_URL = ("https://github.com/amidexe/govorun-lite/releases/download/"
                   "model-gigaam-v3")
# name -> (size in bytes, sha256). Pinned: a release tag is immutable in practice,
# and these are weights fetched over the network.
SHERPA_FILES = {
    "gigaam_v3_e2e_rnnt_encoder_int8.onnx": (
        318995997, "2cac62d0c270bd128f898f2be1a2d34780d524a6e9483888ebac7b00f97410f1"),
    "gigaam_v3_e2e_rnnt_decoder.onnx": (
        4600058, "781971998e6a355d6a714f6932a30eab295e7ba0d14fd7e0f78c83b87e811860"),
    "gigaam_v3_e2e_rnnt_joint.onnx": (
        2712896, "602ff7017a93311aad34df1437c8d7f49911353c13d6eae7a6ee7b041339465c"),
    "gigaam_v3_e2e_rnnt_tokens.txt": (
        13353, "7ddf22514c42c531358182c81446a8159771e9921019f09ae743ea622d40221d"),
}
SHERPA_DIR = os.path.join(DICTATE_HOME, "models", "gigaam-v3-sherpa")
SHERPA_FEATURE_DIM = 64      # GigaAM uses 64 mel bins; sherpa defaults to 80

# [exe] ctranslate2 loads cuBLAS/cuDNN at runtime but does not depend on them,
# so on an NVIDIA machine they have to be pulled in explicitly.
WHISPER_CUDA_DEPS = [
    ("nvidia.cublas", "nvidia-cublas-cu12"),
    ("nvidia.cudnn",  "nvidia-cudnn-cu12>=9,<10"),
]

# [exe] On Windows the PyPI wheels are the CPU build, which is what GigaAM gets by
# default — the CUDA build costs ~4 GB of disk to save 0.37s per utterance. `--gpu`
# switches to the CUDA index.
GIGAAM_TORCH_DEPS = [
    ("torch",     "torch"),
    ("torchaudio", "torchaudio"),
]
TORCH_CUDA_INDEX = "https://download.pytorch.org/whl/cu126"

GIGAAM_DEPS = [
    # [exe] Upper bound added: transformers 5.x builds models on the meta device,
    # and GigaAM's remote code allocates real tensors in __init__, so loading dies
    # with "Tensor on device cpu is not on the expected device meta!".
    ("transformers",   "transformers>=4.57.1,<5"),
    ("pyannote.audio", "pyannote-audio"),
    ("sentencepiece",  "sentencepiece"),
    ("omegaconf",      "omegaconf"),
    ("hydra",          "hydra-core"),
]


def _ensure_deps(deps, label, extra_args=()):
    """Install missing packages from `deps` (list of (import_name, pip_name))."""
    missing = []
    for imp_name, pip_name in deps:
        try:
            if importlib.util.find_spec(imp_name) is None:
                missing.append(pip_name)
        except (ImportError, ValueError, ModuleNotFoundError):
            missing.append(pip_name)
    if not missing:
        return
    print(t("deps_installing", label=label, names=" ".join(missing)))
    print(t("deps_wait"), flush=True)
    subprocess.check_call([
        sys.executable, "-m", "pip", "install",
        "--disable-pip-version-check", "--no-warn-script-location",
        *extra_args, *missing,
    ])


# [exe] ---------- GPU detection ----------

def _has_nvidia_gpu():
    """True if an NVIDIA driver is present. Cheap, no CUDA toolkit required."""
    if os.environ.get("DICTATE_FORCE_CPU"):
        return False
    exe = shutil.which("nvidia-smi")
    if exe is None:
        candidate = os.path.join(
            os.environ.get("SystemRoot", r"C:\Windows"), "System32", "nvidia-smi.exe")
        exe = candidate if os.path.exists(candidate) else None
    if exe is None:
        return False
    try:
        out = subprocess.run(
            [exe, "--query-gpu=name", "--format=csv,noheader"],
            capture_output=True, text=True, timeout=15,
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
        return out.returncode == 0 and bool(out.stdout.strip())
    except Exception:
        return False


def _enable_nvidia_dlls():
    """Put pip-installed cuBLAS/cuDNN DLLs where ctranslate2 can find them."""
    if not hasattr(os, "add_dll_directory"):
        return
    try:
        import nvidia
    except ImportError:
        return
    for root in nvidia.__path__:
        for sub in ("cublas", "cudnn", "cuda_runtime"):
            binpath = os.path.join(root, sub, "bin")
            if os.path.isdir(binpath):
                try:
                    os.add_dll_directory(binpath)
                except OSError:
                    pass
                os.environ["PATH"] = binpath + os.pathsep + os.environ.get("PATH", "")


_ensure_deps(CORE_DEPS, t("dep_core"))


import re
import json
import time
import numpy as np
import sounddevice as sd
import copykitten
import keyboard
import mouse

# ========================= SETTINGS =========================
HAS_GPU = _has_nvidia_gpu()                      # [exe] was: hardcoded DEVICE = "cuda"
WANT_GPU = "--gpu" in sys.argv                   # [exe] opt-in, see _gpu_for()
DEVICE = "cpu"                                   # [exe] resolved per backend in load_model()
FS = 16000
LANGUAGE = os.environ.get("DICTATE_LANG", "ru")  # e.g. "en", "de", "uk", "es". Empty for auto-detect.
LANGUAGE = LANGUAGE or None

# Populated from config at startup by load_or_setup_config():
BACKEND = "gigaam"          # [exe] was "whisper"; GigaAM is the default now
MODEL_NAME = "e2e_rnnt"

CONFIG_FILE = os.path.join(DICTATE_HOME, "voice_key.json")   # [exe] was: SCRIPT_DIR
HALLUC_FILE = os.path.join(SCRIPT_DIR, "hallucinations.txt")

# ---- OPERATION MODE ----
# False (default) = records while the key is held, recognizes after release.
#                   Best quality: Whisper sees the whole phrase at once.
# True            = streaming: splits speech into chunks by pauses/timer
#                   and inserts while recording. Faster, but less coherent.
STREAMING_MODE = False

# Streaming timings (only for STREAMING_MODE = True)
SILENCE_RMS = 0.012
SILENCE_FOR_PHRASE = 0.7
MAX_PHRASE_SEC = 4.0
MIN_PHRASE_SEC = 0.3
RMS_WINDOW = 0.2
SPEECH_START_RMS = 0.015
# =============================================================


# ============== HALLUCINATION FILTER =========================

class HallucinationFilter:
    def __init__(self, filepath):
        self.exact = set()
        self.substrings = []
        self.regexes = []
        self._load(filepath)

    def _load(self, filepath):
        if not os.path.exists(filepath):
            print(t("halluc_missing", path=filepath))
            return
        with open(filepath, "r", encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if not line or line.startswith("#"):
                    continue
                if line.startswith("^"):
                    try:
                        self.regexes.append(re.compile(line, re.IGNORECASE | re.UNICODE))
                    except re.error as e:
                        print(f"⚠ Bad regex '{line}': {e}")
                elif line.startswith("~"):
                    self.substrings.append(line[1:].strip().lower())
                else:
                    self.exact.add(self._normalize(line))
        print(t("halluc_loaded", e=len(self.exact),
                s=len(self.substrings), r=len(self.regexes)))

    @staticmethod
    def _normalize(text):
        return " ".join(text.lower().split())

    def check(self, text):
        if not text:
            return "", []
        removed = []
        norm = self._normalize(text)

        if norm in self.exact:
            removed.append(("exact", text.strip()))
            return "", removed

        for rx in self.regexes:
            if rx.fullmatch(text.strip()):
                removed.append(("regex", text.strip()))
                return "", removed

        fragments = re.split(r'(?<=[.!?…])\s+', text.strip())
        clean_fragments = []

        for frag in fragments:
            frag_stripped = frag.strip()
            if not frag_stripped:
                continue
            frag_norm = self._normalize(frag_stripped)
            is_halluc = False

            if frag_norm in self.exact:
                removed.append(("exact", frag_stripped))
                is_halluc = True

            if not is_halluc:
                for sub in self.substrings:
                    if sub in frag_norm:
                        removed.append(("substr", frag_stripped))
                        is_halluc = True
                        break

            if not is_halluc:
                for rx in self.regexes:
                    if rx.fullmatch(frag_stripped) or rx.search(frag_stripped):
                        removed.append(("regex", frag_stripped))
                        is_halluc = True
                        break

            if not is_halluc:
                clean_fragments.append(frag_stripped)

        clean = " ".join(clean_fragments).strip()
        return clean, removed


# ============== HOTKEY SETUP ====================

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

    pressed_kb = set()   # Names of pressed keyboard keys
    pressed_ms = set()   # Names of pressed mouse buttons

    def on_key(event):
        if event.event_type == "down":
            pressed_kb.add(event.name)
        # Ignore "up" to collect simultaneous presses

    def on_mouse(event):
        if isinstance(event, mouse.ButtonEvent) and event.event_type == "down":
            if event.button == "left":
                return
            pressed_ms.add(event.button)

    keyboard.hook(on_key)
    mouse.hook(on_mouse)

    # Wait for the first press
    while not pressed_kb and not pressed_ms:
        time.sleep(0.01)

    # Give some time to press the full combo
    time.sleep(0.8)

    keyboard.unhook_all()
    mouse.unhook_all()

    # Build result
    keys = []
    for k in sorted(pressed_kb):
        keys.append({"type": "keyboard", "key": k})
    for m in sorted(pressed_ms):
        keys.append({"type": "mouse", "key": m})

    time.sleep(0.3)
    return {"keys": keys}


MOUSE_NAMES = {
    "en": {"right": "RMB", "middle": "MMB", "x": "Mouse X1", "x2": "Mouse X2",
           "_other": "Mouse[{key}]"},
    # [exe] Keyboard key names come from the `keyboard` library and stay English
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
    for k in cfg["keys"]:
        if k["type"] == "mouse":
            if not mouse.is_pressed(k["key"]):
                return False
        else:
            if not keyboard.is_pressed(k["key"]):
                return False
    return True


# [exe] GigaAM leads now: on Russian it is roughly twice as accurate as Whisper
# and, unlike Whisper, it stays usable without a GPU — measured ~23x realtime on
# CPU against Whisper's ~1.4x.
MODELS = {
    "1": ("sherpa",  "gigaam-v3-e2e",  "GigaAM v3 (ONNX)"),
    "2": ("gigaam",  "e2e_rnnt",       "GigaAM v3 (PyTorch)"),
    "3": ("whisper", "large-v3-turbo", "Whisper large-v3-turbo"),
}
DEFAULT_CHOICE = "1"
BACKENDS = ("sherpa", "gigaam", "whisper")


def model_label(backend, model_name):
    if backend == "sherpa":
        return "GigaAM v3 (ONNX)"
    if backend == "gigaam":
        return f"GigaAM v3 {model_name} (PyTorch)"
    return f"Whisper {model_name}"


def select_model_backend():
    print("\n" + "=" * 60)
    print(t("model_title"))
    print("=" * 60)
    print(t("model_sherpa"))
    print()
    print(t("model_gigaam"))
    print()
    print(t("model_whisper"))
    # [exe] Without a GPU Whisper is barely faster than speaking. Say so.
    print(t("model_whisper_gpu") if HAS_GPU else t("model_whisper_cpu"))
    print()
    print(t("model_prompt"))

    while True:
        ev = keyboard.read_event(suppress=False)
        if ev.event_type != "down":
            continue

        if ev.name == "enter":
            backend, model_name, label = MODELS[DEFAULT_CHOICE]
            print(t("model_chosen", label=label))
            return backend, model_name

        if ev.name in MODELS:
            backend, model_name, label = MODELS[ev.name]
            print(t("model_chosen", label=label))
            print(t("confirm_or_redo"))
            while True:
                confirm = keyboard.read_event(suppress=False)
                if confirm.event_type != "down":
                    continue
                if confirm.name == "enter":
                    return backend, model_name
                if confirm.name == "esc":
                    return select_model_backend()


# [exe] Upstream only reconfigures through command-line flags, which a user who
# double-clicks the exe never sees. Offer it on every start instead.
STARTUP_WAIT = 5.0


def _wait_release(key):
    """Keeps a still-held menu key out of the combo we are about to record."""
    while keyboard.is_pressed(key):
        time.sleep(0.02)
    time.sleep(0.3)


def _console_focused():
    """[exe] True when our own console window is in the foreground.

    The `keyboard` hooks are global, so without this check any K or M typed in
    another application during the startup countdown silently drops the user into
    hotkey setup — and whatever they were typing becomes the new hotkey.
    """
    try:
        import ctypes
        # HWNDs are pointer-width; the default c_int restype would truncate them.
        get_console = ctypes.windll.kernel32.GetConsoleWindow
        get_foreground = ctypes.windll.user32.GetForegroundWindow
        get_console.restype = ctypes.c_void_p
        get_foreground.restype = ctypes.c_void_p
        console = get_console()
        if not console:
            return True          # no console to compare against; do not block
        return get_foreground() == console
    except Exception:
        return True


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
        if not _console_focused():
            time.sleep(0.05)
            continue
        if keyboard.is_pressed("k"):
            action = "rebind"
        elif keyboard.is_pressed("m"):
            action = "remodel"
        elif not keyboard.is_pressed("enter"):
            time.sleep(0.05)
            continue
        break

    print("\r" + " " * 44 + "\r", end="", flush=True)
    if action:
        _wait_release("k" if action == "rebind" else "m")
    return action


def show_tray_console():
    if os.name == "nt" and os.getenv("DICTATE_TRAY"):
        import ctypes
        kernel = ctypes.windll.kernel32
        kernel.GetConsoleWindow.restype = ctypes.c_void_p
        ctypes.windll.user32.ShowWindow(ctypes.c_void_p(kernel.GetConsoleWindow()), 9)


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

    # [exe] Everything is already configured and no flag was passed: show what we
    # have and give the user a few seconds to change it without knowing any flags.
    if hotkey_cfg and model_ok and not rebind and not remodel:
        action = None
        if os.getenv("DICTATE_TRAY") != "hidden":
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
            ev = keyboard.read_event(suppress=False)
            if ev.event_type == "down":
                if ev.name == "enter":
                    break
                elif ev.name == "esc":
                    hotkey_cfg = record_hotkey()
                    print(t("hotkey_chosen", combo=format_combo(hotkey_cfg)))
                    print(t("confirm_or_redo"))

    # --- Model ---
    if not remodel and model_ok:
        print(t("cfg_model", label=model_label(backend, model_name)))
    else:
        show_tray_console()
        backend, model_name = select_model_backend()

    new_cfg = {"keys": hotkey_cfg["keys"], "backend": backend, "model_name": model_name}
    with open(CONFIG_FILE, "w", encoding="utf-8") as f:
        json.dump(new_cfg, f, ensure_ascii=False, indent=2)

    time.sleep(0.3)
    return hotkey_cfg, backend, model_name


def _downgrade_transformers_v5():
    """[exe] _ensure_deps only installs what is missing, so an already-present
    transformers 5.x would slip past the pin in GIGAAM_DEPS."""
    try:
        import transformers
    except ImportError:
        return
    if int(transformers.__version__.split(".")[0]) < 5:
        return
    print(t("tf_incompatible", ver=transformers.__version__))
    subprocess.check_call([
        sys.executable, "-m", "pip", "install",
        "--disable-pip-version-check", "--no-warn-script-location",
        "transformers>=4.57.1,<5",
    ])
    print(t("tf_downgraded"))
    sys.exit(0)


def _sherpa_model_ready():
    """All four files present at the right size, and verified at least once."""
    stamp = os.path.join(SHERPA_DIR, ".verified")
    if not os.path.exists(stamp):
        return False
    try:
        with open(stamp, encoding="ascii") as f:
            if f.read().strip() != _sherpa_expected_stamp():
                return False
    except OSError:
        return False
    for name, (size, _) in SHERPA_FILES.items():
        path = os.path.join(SHERPA_DIR, name)
        if not os.path.exists(path) or os.path.getsize(path) != size:
            return False
    return True


def _sherpa_expected_stamp():
    return " ".join(sha for _, sha in SHERPA_FILES.values())


def _download_verified(url, dst, size, sha):
    """Download with progress, check the hash, then move into place."""
    import hashlib
    import urllib.request

    tmp = dst + ".part"
    digest = hashlib.sha256()
    label = os.path.basename(dst)
    got = 0
    with urllib.request.urlopen(url, timeout=60) as resp, open(tmp, "wb") as out:
        total = int(resp.headers.get("Content-Length") or size or 0)
        while True:
            chunk = resp.read(1 << 20)
            if not chunk:
                break
            out.write(chunk)
            digest.update(chunk)
            got += len(chunk)
            if total:
                print(f"\r    {label}  {got * 100 // total}%   ", end="", flush=True)
    print(f"\r    {label}  100%   ")

    if digest.hexdigest() != sha:
        os.remove(tmp)
        raise RuntimeError(f"checksum mismatch for {label}")
    os.replace(tmp, dst)


def _ensure_sherpa_model():
    """Fetch the ONNX model on first use. ~326 MB, no huggingface_hub needed."""
    if _sherpa_model_ready():
        return SHERPA_DIR

    os.makedirs(SHERPA_DIR, exist_ok=True)
    total_mb = sum(size for size, _ in SHERPA_FILES.values()) / 2**20
    print(t("sherpa_downloading", mb=total_mb))
    for name, (size, sha) in SHERPA_FILES.items():
        dst = os.path.join(SHERPA_DIR, name)
        if os.path.exists(dst) and os.path.getsize(dst) == size:
            continue
        _download_verified(f"{SHERPA_BASE_URL}/{name}", dst, size, sha)

    with open(os.path.join(SHERPA_DIR, ".verified"), "w", encoding="ascii") as f:
        f.write(_sherpa_expected_stamp())
    return SHERPA_DIR


def _sherpa_threads():
    """Leave a core for the rest of the machine; more than 4 buys little."""
    return max(1, min(4, (os.cpu_count() or 2)))


def _load_sherpa(model_name, device):
    import sherpa_onnx
    directory = _ensure_sherpa_model()
    threads = _sherpa_threads()
    print(t("loading_sherpa", threads=threads))
    return sherpa_onnx.OfflineRecognizer.from_transducer(
        encoder=os.path.join(directory, "gigaam_v3_e2e_rnnt_encoder_int8.onnx"),
        decoder=os.path.join(directory, "gigaam_v3_e2e_rnnt_decoder.onnx"),
        joiner=os.path.join(directory, "gigaam_v3_e2e_rnnt_joint.onnx"),
        tokens=os.path.join(directory, "gigaam_v3_e2e_rnnt_tokens.txt"),
        num_threads=threads,
        sample_rate=FS,
        feature_dim=SHERPA_FEATURE_DIM,
        decoding_method="greedy_search",
        model_type="nemo_transducer",
    )


def _load_gigaam(model_name, device):
    import torch
    from transformers import AutoModel
    print(t("loading_gigaam", name=model_name, device=device))
    m = AutoModel.from_pretrained(
        "ai-sage/GigaAM-v3",
        revision=model_name,
        trust_remote_code=True,
    )
    if device == "cuda":
        if not torch.cuda.is_available():
            raise RuntimeError("torch was built without CUDA support")
        m = m.cuda()
    m.eval()
    return m


def _load_whisper(model_name, device):
    from faster_whisper import WhisperModel
    compute_type = "float16" if device == "cuda" else "int8"   # [exe] float16 is GPU-only
    print(t("loading_whisper", name=model_name, device=device, ct=compute_type))
    return WhisperModel(model_name, device=device, compute_type=compute_type)


def _gpu_for(backend):
    """[exe] Whisper is unusable on a CPU — ~1.4x realtime, i.e. 10s of waiting for
    a 15s phrase — so it takes the GPU whenever one exists. GigaAM hits ~23x
    realtime on a CPU, so it only uses the GPU when asked: the CUDA build of torch
    costs ~4 GB of disk to shave 0.37s off an utterance. The sherpa backend is
    CPU-only here and needs no GPU to be fast."""
    if not HAS_GPU or backend == "sherpa":
        return False
    return True if backend == "whisper" else WANT_GPU


def _ensure_torch_flavor(want_cuda):
    """[exe] Install torch, and replace a CPU build if --gpu asked for CUDA."""
    _ensure_deps(
        GIGAAM_TORCH_DEPS, "PyTorch (CUDA)" if want_cuda else "PyTorch (CPU)",
        extra_args=("--index-url", TORCH_CUDA_INDEX) if want_cuda else (),
    )
    if not want_cuda:
        return

    import torch
    if torch.cuda.is_available():
        return

    print(t("torch_no_cuda", ver=torch.__version__))
    print(t("torch_replacing"))
    subprocess.check_call([
        sys.executable, "-m", "pip", "install",
        "--disable-pip-version-check", "--no-warn-script-location",
        "--force-reinstall", "--no-deps",
        "--index-url", TORCH_CUDA_INDEX, "torch", "torchaudio",
    ])
    print(t("torch_replaced"))
    sys.exit(0)


def load_model(backend, model_name):
    """[exe] Installs the right deps for the chosen device and falls back to CPU."""
    global DEVICE
    DEVICE = "cuda" if _gpu_for(backend) else "cpu"

    if backend == "sherpa":
        _ensure_deps(SHERPA_DEPS, "GigaAM ONNX")
        loader = _load_sherpa
    elif backend == "gigaam":
        _ensure_torch_flavor(DEVICE == "cuda")
        _ensure_deps(GIGAAM_DEPS, "GigaAM")
        _downgrade_transformers_v5()
        loader = _load_gigaam
    else:
        _ensure_deps(WHISPER_DEPS, "Whisper")
        if DEVICE == "cuda":
            _ensure_deps(WHISPER_CUDA_DEPS, "CUDA runtime")
            _enable_nvidia_dlls()
        loader = _load_whisper

    try:
        return loader(model_name, DEVICE)
    except Exception as e:
        if DEVICE != "cuda":
            raise
        print(t("gpu_failed", err=f"{type(e).__name__}: {e}"))
        print(t("gpu_fallback"))
        DEVICE = "cpu"
        return loader(model_name, "cpu")


# ====================== COMMON FUNCTIONS ========================

### Cross-platform clipboard save/restore via copykitten.
### Backed by Rust's arboard crate — talks directly to Win32 / NSPasteboard /
### X11 / Wayland with no external tools (no xclip, pywin32, PyObjC needed).
### Preserves text and images across the dictation paste.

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


_PASTE_HOTKEY = "command+v" if sys.platform == "darwin" else "ctrl+v"


def safe_paste(text):
    snapshot = _clipboard_snapshot()
    copykitten.copy(text)
    time.sleep(0.03)
    keyboard.press_and_release(_PASTE_HOTKEY)
    time.sleep(0.05)
    _clipboard_restore(snapshot)


def get_rms(audio_flat):
    n = int(RMS_WINDOW * FS)
    if len(audio_flat) == 0:
        return 0.0
    chunk = audio_flat[-n:] if len(audio_flat) >= n else audio_flat
    return float(np.sqrt(np.mean(chunk ** 2)))


def recognize(audio_flat, prev_text=""):
    if BACKEND == "sherpa":
        stream = model.create_stream()
        stream.accept_waveform(FS, audio_flat)
        model.decode_stream(stream)
        return stream.result.text.strip()
    elif BACKEND == "gigaam":
        import torch
        asr = model.model
        wav = torch.FloatTensor(audio_flat).to(asr._device).to(asr._dtype).unsqueeze(0)
        length = torch.full([1], wav.shape[-1], device=asr._device)
        with torch.inference_mode():
            encoded, encoded_len = asr.forward(wav, length)
            result = asr.decoding.decode(asr.head, encoded, encoded_len)[0]
        return result.strip() if result else ""
    else:
        segments, _ = model.transcribe(
            audio_flat,
            language=LANGUAGE,
            beam_size=5,
            vad_filter=True,
            vad_parameters=dict(
                min_silence_duration_ms=200,
                speech_pad_ms=100,
            ),
            condition_on_previous_text=True,
            initial_prompt=prev_text[-300:] if prev_text else None,
        )
        return " ".join(s.text.strip() for s in segments).strip()


def filter_and_paste(raw_text, prev_text, halluc_filter):
    """Filters, pastes, and returns updated prev_text."""
    if not raw_text:
        return prev_text

    clean_text, removed = halluc_filter.check(raw_text)

    if removed:
        for rule_type, halluc_text in removed:
            print(t("halluc_hit", kind=rule_type, text=halluc_text), end="", flush=True)

    if not clean_text:
        return prev_text

    prefix = " " if prev_text else ""
    safe_paste(prefix + clean_text)
    print(clean_text, end=" ", flush=True)
    return prev_text + prefix + clean_text


# ============== MODE 1: FULL PHRASE (default) ==============

def record_full(hotkey_cfg, halluc_filter):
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

def record_streaming(hotkey_cfg, halluc_filter):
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

def main():
    global BACKEND, MODEL_NAME, model

    hotkey_cfg, BACKEND, MODEL_NAME = load_or_setup_config()

    print(t("loading_filter"))
    halluc_filter = HallucinationFilter(HALLUC_FILE)

    model = load_model(BACKEND, MODEL_NAME)

    if BACKEND == "whisper":
        print(t("lang_line", lang=LANGUAGE if LANGUAGE is not None else t("lang_auto")))

    # [exe] There is a GPU here and GigaAM is not using it. Say so once.
    if BACKEND == "gigaam" and HAS_GPU and DEVICE == "cpu":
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
            record_fn(hotkey_cfg, halluc_filter)
        time.sleep(0.01)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print(t("bye"))
    except Exception as exc:
        # [exe] The launcher keeps the window open, but print something useful first.
        print("\n" + "=" * 60)
        print(t("error_title"))
        print("=" * 60)
        traceback.print_exc()
        # [exe] WinError 126 = "module not found", i.e. a missing native DLL. The
        # bundled VC++ runtime should prevent this; say what to do if it happens.
        if isinstance(exc, OSError) and getattr(exc, "winerror", None) == 126:
            print("\n" + t("dll_hint"))
        if os.getenv("DICTATE_TRAY"):
            show_tray_console()
            input("Enter ...")
        sys.exit(1)
