"""Use an isolated Windows runner and send keystrokes only to our own test field."""
import ctypes as ct
from ctypes import wintypes as w
import os
from pathlib import Path
import sys
import time

if os.getenv("GITHUB_ACTIONS") != "true" or os.getenv("RUNNER_OS") != "Windows":
    raise SystemExit("Requires a disposable Windows runner")

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from dictation import desktop, windows_text

ui = ct.WinDLL("user32", use_last_error=True)
ui.CreateWindowExW.restype = w.HWND
ui.CreateWindowExW.argtypes = [w.DWORD, w.LPCWSTR, w.LPCWSTR, w.DWORD, ct.c_int, ct.c_int,
                               ct.c_int, ct.c_int, w.HWND, w.HMENU, w.HINSTANCE, w.LPVOID]
window = ui.CreateWindowExW(0, "STATIC", "Dictate test", 0x10CF0000, 0, 0, 450, 180, None, None, None, None)
edit = ui.CreateWindowExW(0, "EDIT", "A---B", 0x50000080, 5, 5, 380, 50, window, None, None, None)
assert window and edit
combo = {"keys": [{"type": "keyboard", "key": k} for k in ("ctrl", "space")]}


def pump(until):
    msg = w.MSG()
    deadline = time.monotonic() + 4
    while time.monotonic() < deadline:
        while ui.PeekMessageW(ct.byref(msg), None, 0, 0, 1):
            ui.TranslateMessage(ct.byref(msg))
            ui.DispatchMessageW(ct.byref(msg))
        if until():
            return
        time.sleep(0.01)
    raise AssertionError("Windows did not reach the expected focus or shortcut state")


try:
    ui.SetForegroundWindow(w.HWND(window))
    ui.SetFocus(w.HWND(edit))
    pump(lambda: windows_text.paste_target() == (window, edit))
    assert not desktop.is_combo_pressed(combo)
    try:
        ui.keybd_event(0x11, 0x1D, 0, 0)
        ui.keybd_event(0x20, 0x39, 0, 0)
        pump(lambda: desktop.is_combo_pressed(combo))
    finally:
        ui.keybd_event(0x20, 0x39, 2, 0)
        ui.keybd_event(0x11, 0x1D, 2, 0)
    pump(lambda: not desktop.is_combo_pressed(combo))
    print("Ctrl+Space down and up detected")
    ui.SetWindowTextW(w.HWND(edit), "A---B")
    ui.SendMessageW(w.HWND(edit), 0xB1, 1, 4)
    windows_text.insert_text("Привет 🌊 ", (window, edit))
    value = ct.create_unicode_buffer(128)
    ui.GetWindowTextW(w.HWND(edit), value, len(value))
    assert value.value == "AПривет 🌊 B", repr(value.value)
    print("Unicode selection replacement verified")
finally:
    ui.DestroyWindow(w.HWND(window))
