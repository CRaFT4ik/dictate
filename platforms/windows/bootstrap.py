"""
Dictate.exe — single-file Windows launcher for https://github.com/CRaFT4ik/dictate

The executable carries an embeddable CPython, get-pip and the dictate payload.
On first run it unpacks a private runtime into %LOCALAPPDATA%\\Dictate and lets
dictate.py install only the packages its chosen backend needs. Later runs skip
straight to the app.
"""

import ctypes
import hashlib
import os
import shutil
import subprocess
import sys
import traceback
import zipfile
from pathlib import Path

APP_NAME = "Dictate"
PY_VERSION = "3.12.10"
PY_ZIP = f"python-{PY_VERSION}-embed-amd64.zip"
PY_TAG = "python312"

BAR = "=" * 64


# --------------------------------------------------------------------------
# interface language
# Mirrors the same logic in payload/dictate.py — the two run as separate
# processes, so each carries its own copy rather than sharing an import.

def _ui_lang():
    forced = os.environ.get("DICTATE_UI_LANG", "").strip().lower()
    if forced in ("ru", "en", "tt"):
        return forced
    try:
        LANG_RUSSIAN, LANG_TATAR = 0x19, 0x44
        primary = ctypes.windll.kernel32.GetUserDefaultUILanguage() & 0x3FF
        return {LANG_RUSSIAN: "ru", LANG_TATAR: "tt"}.get(primary, "en")
    except Exception:
        return "en"


UI_LANG = _ui_lang()

STRINGS = {
    "title":        {"en": "Dictate — local voice dictation",
                     "ru": "Dictate — голосовой набор",
                     "tt": "Dictate — җайланмада әйтеп яздыру"},
    "banner":       {"en": "  Dictate — offline voice dictation",
                     "ru": "  Dictate — голосовой набор без интернета",
                     "tt": "  Dictate — интернетсыз әйтеп яздыру"},
    "replacing":    {"en": "Replacing runtime (found {old}, want {new})",
                     "ru": "Обновляю среду выполнения (была {old}, нужна {new})",
                     "tt": "Эш мохите алыштырыла ({old} урынына {new})"},
    "unpacking":    {"en": "Unpacking Python {ver} into {path}",
                     "ru": "Распаковываю Python {ver} в {path}",
                     "tt": "Python {ver} архивы {path} папкасына чыгарыла"},
    "pip_boot":     {"en": "Bootstrapping pip", "ru": "Готовлю установщик пакетов",
                     "tt": "pip әзерләнә"},
    "pip_failed":   {"en": "pip bootstrap failed",
                     "ru": "не удалось подготовить установщик пакетов",
                     "tt": "pip әзерләп булмады"},
    "vcrt_added":   {"en": "Installing Visual C++ runtime: {names}",
                     "ru": "Устанавливаю библиотеки Visual C++: {names}",
                     "tt": "Visual C++ китапханәләре урнаштырыла: {names}"},
    "updated":      {"en": "Updated: {names}", "ru": "Обновлено: {names}",
                     "tt": "Яңартылды: {names}"},
    "starting":     {"en": "Starting", "ru": "Запускаю",
                     "tt": "Эшләтелә"},
    "exit_code":    {"en": "  Exited with code {code}.",
                     "ru": "  Программа завершилась с кодом {code}.",
                     "tt": "  Эш тәмамланды, код {code}."},
    "press_enter":  {"en": "\nPress Enter to close... ",
                     "ru": "\nНажмите Enter, чтобы закрыть... ",
                     "tt": "\nЯбу өчен Enter төймәсенә басыгыз… "},
    "start_failed": {"en": "Startup failed:\n", "ru": "Не удалось запуститься:\n",
                     "tt": "Эшләтеп булмады:\n"},
    "uninst_what":  {"en": "  This deletes {path}",
                     "ru": "  Будет удалена папка {path}",
                     "tt": "  {path} бетереләчәк"},
    "uninst_note":  {"en": "  (private Python runtime, downloaded models, hotkey settings).",
                     "ru": "  (среда выполнения, скачанные модели, настройки клавиши).",
                     "tt": "  (Python мохите, йөкләнгән модельләр, төймә көйләүләре)."},
    "uninst_none":  {"en": "\nNothing installed.", "ru": "\nНичего не установлено.",
                     "tt": "\nБерни дә урнаштырылмаган."},
    "uninst_size":  {"en": "\n  {gb:.2f} GB will be freed.",
                     "ru": "\n  Освободится {gb:.2f} ГБ.",
                     "tt": "\n  {gb:.2f} ГБ урын бушаячак."},
    "uninst_ask":   {"en": "\nType 'yes' to confirm: ",
                     "ru": "\nВведите 'yes' для подтверждения: ",
                     "tt": "\nРаслау өчен 'yes' кертегез: "},
    "uninst_no":    {"en": "Cancelled.", "ru": "Отменено.",
                     "tt": "Кире кагылды."},
    "uninst_ok":    {"en": "Removed.", "ru": "Удалено.",
                     "tt": "Бетерелде."},
    "uninst_part":  {"en": "Partially removed — check {path}",
                     "ru": "Удалено не полностью — проверьте {path}",
                     "tt": "Тулысынча бетерелмәде, {path} тикшерегез"},
}


def t(key, **kw):
    text = STRINGS[key].get(UI_LANG) or STRINGS[key]["en"]
    return text.format(**kw) if kw else text


# --------------------------------------------------------------------------
# console

def setup_console():
    try:
        ctypes.windll.kernel32.SetConsoleOutputCP(65001)
        ctypes.windll.kernel32.SetConsoleCP(65001)
        ctypes.windll.kernel32.SetConsoleTitleW(t("title"))
    except Exception:
        pass
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except Exception:
            pass


def step(text):
    print(f"\n>> {text}", flush=True)


def fail(text):
    print(f"\n!! {text}", flush=True)


def hold_window(code):
    """Frozen exes launched from Explorer lose their window on exit."""
    if code != 0:
        print(f"\n{BAR}\n{t('exit_code', code=code)}\n{BAR}")
    try:
        input(t("press_enter"))
    except (EOFError, KeyboardInterrupt):
        pass
    sys.exit(code)


# --------------------------------------------------------------------------
# paths

def resource(name):
    """A file bundled into the exe (or sitting next to this script when unfrozen)."""
    base = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))
    return base / name


def app_home():
    root = os.environ.get("LOCALAPPDATA") or os.environ.get("USERPROFILE")
    if not root:
        raise RuntimeError("Neither %LOCALAPPDATA% nor %USERPROFILE% is set")
    return Path(root) / APP_NAME


# --------------------------------------------------------------------------
# runtime

def ensure_runtime(home):
    runtime = home / "runtime"
    python = runtime / "python.exe"
    stamp = runtime / ".python-version"

    if python.exists() and stamp.exists() and stamp.read_text().strip() == PY_VERSION:
        return python

    if runtime.exists():
        old = stamp.read_text().strip() if stamp.exists() else "?"
        step(t("replacing", old=old, new=PY_VERSION))
        shutil.rmtree(runtime, ignore_errors=True)

    step(t("unpacking", ver=PY_VERSION, path=runtime))
    runtime.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(resource(PY_ZIP)) as zf:
        zf.extractall(runtime)

    # The embeddable distribution ships with site-packages disabled.
    pth = runtime / f"{PY_TAG}._pth"
    pth.write_text(
        f"{PY_TAG}.zip\n"
        ".\n"
        "Lib\\site-packages\n"
        "\n"
        "import site\n",
        encoding="ascii",
    )
    (runtime / "Lib" / "site-packages").mkdir(parents=True, exist_ok=True)

    step(t("pip_boot"))
    run_checked([str(python), str(resource("get-pip.py")),
                 "--no-warn-script-location", "--disable-pip-version-check"],
                t("pip_failed"))

    # Not every dependency ships a wheel for every Python; keep a builder around.
    subprocess.call([str(python), "-m", "pip", "install", "--upgrade",
                     "--no-warn-script-location", "--disable-pip-version-check",
                     "setuptools", "wheel"], creationflags=subprocess.CREATE_NO_WINDOW)

    stamp.write_text(PY_VERSION, encoding="ascii")
    return python


def run_checked(cmd, message):
    if subprocess.call(cmd, creationflags=subprocess.CREATE_NO_WINDOW) != 0:
        raise RuntimeError(message)


# --------------------------------------------------------------------------
# payload

def ensure_vcruntime(runtime):
    """Put the app-local Visual C++ runtime next to python.exe.

    The embeddable distribution ships vcruntime140*.dll but not msvcp140.dll, so
    on a machine without the VC++ redistributable every native wheel — torch,
    ctranslate2, onnxruntime — fails to load. Runs on every start, not just on a
    fresh unpack, so an existing install is topped up without reinstalling.
    LOAD_LIBRARY_SEARCH_DEFAULT_DIRS searches the application directory before
    System32, which is what makes these copies win.
    """
    src_dir = resource("vcrt")
    if not src_dir.is_dir():
        return
    added = []
    for src in sorted(src_dir.glob("*.dll")):
        dst = runtime / src.name
        if not dst.exists() or dst.stat().st_size != src.stat().st_size:
            shutil.copyfile(src, dst)
            added.append(src.name)
    if added:
        step(t("vcrt_added", names=", ".join(added)))


PAYLOAD_FILES = ("dictate.py", "hallucinations.txt")


def sync_payload(home):
    appdir = home / "app"
    appdir.mkdir(parents=True, exist_ok=True)
    updated = []
    modules = sorted(resource("dictation").glob("*.py"))
    if not modules:
        raise RuntimeError("Missing dictation package")
    (appdir / "dictation").mkdir(exist_ok=True)
    for name in [*PAYLOAD_FILES, "dictation/dictate_asr.dll", *(f"dictation/{p.name}" for p in modules)]:
        src = resource(name)
        dst = appdir / name
        if not dst.exists() or _digest(dst) != _digest(src):
            shutil.copyfile(src, dst)
            updated.append(name)
    if updated:
        step(t("updated", names=", ".join(updated)))
    return appdir


def _digest(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


# --------------------------------------------------------------------------
# uninstall

def uninstall(home):
    print(BAR)
    print(t("uninst_what", path=home))
    print(t("uninst_note"))
    print(BAR)
    if not home.exists():
        print(t("uninst_none"))
        return 0
    size = sum(f.stat().st_size for f in home.rglob("*") if f.is_file())
    print(t("uninst_size", gb=size / 2**30))
    if input(t("uninst_ask")).strip().lower() != "yes":
        print(t("uninst_no"))
        return 1
    if getattr(sys, "frozen", False):
        # Remove only this launcher's login item, before deleting its profile.
        import winreg
        try:
            with winreg.OpenKey(winreg.HKEY_CURRENT_USER,
                                r"Software\Microsoft\Windows\CurrentVersion\Run",
                                0, winreg.KEY_QUERY_VALUE | winreg.KEY_SET_VALUE) as key:
                value, _ = winreg.QueryValueEx(key, APP_NAME)
                if value == subprocess.list2cmdline([sys.executable, "--tray"]):
                    winreg.DeleteValue(key, APP_NAME)
        except FileNotFoundError:
            pass
    shutil.rmtree(home, ignore_errors=True)
    print(t("uninst_ok") if not home.exists() else t("uninst_part", path=home))
    return 0


# --------------------------------------------------------------------------

def main():
    args = [a for a in sys.argv[1:] if a not in ("--no-elevate", "--tray")]
    hidden = ("--tray" in sys.argv and (app_home() / "voice_key.json").exists()
              and not {"--uninstall", "--rebind", "--remodel"}.intersection(args))
    if "--uninstall" in args and sys.stdin is None:
        if not ctypes.windll.kernel32.AllocConsole():
            raise ctypes.WinError()
        sys.stdin = open("CONIN$", encoding="utf-8")
        sys.stdout = sys.stderr = open("CONOUT$", "w", encoding="utf-8", buffering=1)
    setup_console()

    print(BAR)
    print(t("banner"))
    print(BAR)

    home = app_home()

    if "--uninstall" in args:
        return uninstall(home)

    home.mkdir(parents=True, exist_ok=True)
    python = ensure_runtime(home)
    ensure_vcruntime(python.parent)
    appdir = sync_payload(home)

    env = os.environ.copy()
    env["DICTATE_HOME"] = str(home)
    if getattr(sys, "frozen", False):
        env["DICTATE_LAUNCHER"] = sys.executable
    env["WEBVIEW2_USER_DATA_FOLDER"] = str(home / "WebView2")
    env.setdefault("HF_HOME", str(home / "models"))
    # HuggingFace's Xet transfer backend stalls partway through large model
    # downloads on Windows; the plain HTTP path is slower in theory and finishes
    # in practice. Set HF_HUB_DISABLE_XET=0 yourself to opt back in.
    env.setdefault("HF_HUB_DISABLE_XET", "1")
    env["DICTATE_UI_LANG"] = UI_LANG    # already honours a user-set value
    env["PYTHONUTF8"] = "1"
    env["PYTHONIOENCODING"] = "utf-8"
    env["PIP_DISABLE_PIP_VERSION_CHECK"] = "1"

    step(t("starting"))
    print()
    command = [str(python), str(appdir / "dictate.py"), *args]
    if hidden:
        command.append("--tray")
    result = subprocess.call([str(resource("dictate-ui.exe")), *command],
                             cwd=appdir, env=env, creationflags=subprocess.CREATE_NO_WINDOW)
    if result == 12:
        raise RuntimeError("Dictate requires Microsoft Edge WebView2 Runtime.")
    if result:
        raise RuntimeError(f"Dictate UI exited with code {result}")
    return result


if __name__ == "__main__":
    try:
        code = main()
    except KeyboardInterrupt:
        code = 130
    except Exception:
        if sys.stderr is None:
            ctypes.windll.user32.MessageBoxW(None, traceback.format_exc(), t("title"), 16)
            sys.exit(1)
        fail(t("start_failed"))
        traceback.print_exc()
        code = 1
    if sys.stdin is None:
        sys.exit(code)
    hold_window(code)
