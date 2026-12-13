import os
import sys
import traceback

from .console import show_tray_console
from .dependencies import ensure_deps
from .i18n import t

CORE_DEPS = [
    # (import name, pip name)
    ("numpy",       "numpy"),
    ("copykitten",  "copykitten"),
    ("sounddevice", "sounddevice"),
]


def run(*, remote=False):
    if "--help" in sys.argv or "-h" in sys.argv:
        print("Dictate [--rebind] [--remodel] [--gpu]")
        return
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8", errors="replace")
    try:
        inputs = [("keyboard", "keyboard"), ("mouse", "mouse")] if os.name == "nt" else [("pynput", "pynput")]
        ensure_deps(CORE_DEPS + inputs, t("dep_core"))
        from .desktop import main
        main(remote=remote)
    except KeyboardInterrupt:
        print(t("bye"))
    except Exception as exc:
        # The launcher keeps the window open, but print something useful first.
        print("\n" + "=" * 60)
        print(t("error_title"))
        print("=" * 60)
        traceback.print_exc()
        # WinError 126 = "module not found", i.e. a missing native DLL. The
        # bundled VC++ runtime should prevent this; say what to do if it happens.
        if isinstance(exc, OSError) and getattr(exc, "winerror", None) == 126:
            print("\n" + t("dll_hint"))
        if os.getenv("DICTATE_TRAY"):
            show_tray_console()
            input("Enter ...")
        sys.exit(1)
