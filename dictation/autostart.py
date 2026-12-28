"""Per-user desktop login entries. Never point at a temporary extraction directory."""

import os
from pathlib import Path
import plistlib
import subprocess
import sys
import tempfile

from .settings import ROOT

LABEL = "io.github.craft4ik.dictate"
RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"


def command():
    if sys.platform == "win32" and os.getenv("DICTATE_LAUNCHER"):
        return [os.environ["DICTATE_LAUNCHER"], "--tray"]
    if sys.platform == "darwin" and ROOT.parent.parent.suffix == ".app":
        return ["/usr/bin/open", "-g", str(ROOT.parent.parent), "--args", "--tray"]
    if sys.platform == "linux" and (ROOT / "Start-Dictate.sh").is_file():
        return [str(ROOT / "Start-Dictate.sh")]
    python = Path(sys.executable)
    if sys.platform == "win32" and python.with_name("pythonw.exe").is_file():
        python = python.with_name("pythonw.exe")
    args = [str(python), str(ROOT / "dictate.py")]
    if sys.platform in ("win32", "darwin"):
        args.append("--tray")
    return args


def entry_path():
    if sys.platform == "darwin":
        return Path.home() / "Library/LaunchAgents" / (LABEL + ".plist")
    config = Path(os.getenv("XDG_CONFIG_HOME") or Path.home() / ".config")
    return config / "autostart" / (LABEL + ".desktop")


def desktop_arg(value):
    # Exec has its own quoting rules, followed by desktop-file escaping.
    value = value.replace("%", "%%")
    for char in ('\\', '"', '$', chr(96)):
        value = value.replace(char, '\\' + char)
    return '"' + value.replace('\\', '\\\\') + '"'


def entry_data():
    args = command()
    if sys.platform == "darwin":
        return plistlib.dumps(dict(Label=LABEL, ProgramArguments=args, RunAtLoad=True,
                                    LimitLoadToSessionType="Aqua"))
    executable = " ".join(desktop_arg(arg) for arg in args)
    return ("[Desktop Entry]\nType=Application\nName=Dictate\n"
            f"Exec={executable}\nTerminal=false\n").encode()


def enabled():
    try:
        if sys.platform == "win32":
            import winreg

            with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as key:
                value, _ = winreg.QueryValueEx(key, "Dictate")
            return value == subprocess.list2cmdline(command())
        return entry_path().read_bytes() == entry_data()
    except FileNotFoundError:
        return False


def set_enabled(value):
    if sys.platform == "win32":
        import winreg

        with winreg.CreateKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as key:
            if value:
                winreg.SetValueEx(key, "Dictate", 0, winreg.REG_SZ, subprocess.list2cmdline(command()))
            else:
                try:
                    winreg.DeleteValue(key, "Dictate")
                except FileNotFoundError:
                    pass
        return
    path = entry_path()
    if not value:
        path.unlink(missing_ok=True)
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=path.parent) as directory:
        tmp = Path(directory) / path.name
        tmp.write_bytes(entry_data())
        tmp.replace(path)
