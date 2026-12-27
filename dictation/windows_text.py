"""Insert dictated text without taking clipboard ownership."""

import ctypes as ct
from ctypes import wintypes
import time


class _Keyboard(ct.Structure):
    _fields_ = [
        ("vk", ct.c_uint16),
        ("scan", ct.c_uint16),
        ("flags", ct.c_uint32),
        ("time", ct.c_uint32),
        ("extra", ct.c_size_t),
    ]


class _Mouse(ct.Structure):
    # MOUSEINPUT is the largest member of the Win32 INPUT union.
    _fields_ = [
        ("dx", ct.c_int32),
        ("dy", ct.c_int32),
        ("data", ct.c_uint32),
        ("flags", ct.c_uint32),
        ("time", ct.c_uint32),
        ("extra", ct.c_size_t),
    ]


class _Payload(ct.Union):
    _fields_ = [("keyboard", _Keyboard), ("mouse", _Mouse)]


class _Input(ct.Structure):
    _fields_ = [("kind", ct.c_uint32), ("payload", _Payload)]


INPUT_KEYBOARD = 1
KEYEVENTF_UNICODE = 4
KEYEVENTF_KEYUP = 2
MODIFIERS = (0x10, 0x11, 0x12, 0x5B, 0x5C)  # Shift, Ctrl, Alt, left/right Win


class _GuiThreadInfo(ct.Structure):
    _fields_ = [
        ("size", wintypes.DWORD),
        ("flags", wintypes.DWORD),
        ("active", wintypes.HWND),
        ("focus", wintypes.HWND),
        ("capture", wintypes.HWND),
        ("menu", wintypes.HWND),
        ("move", wintypes.HWND),
        ("caret", wintypes.HWND),
        ("rect", wintypes.RECT),
    ]


def _focus(user32):
    info = _GuiThreadInfo()
    info.size = ct.sizeof(info)
    if not user32.GetGUIThreadInfo(0, ct.byref(info)) or not info.active or not info.focus:
        return None
    return info.active, info.focus


def paste_target():
    return _focus(ct.WinDLL("user32"))


def _events(text):
    # VK_PACKET takes one UTF-16 code unit. Preserve both halves of non-BMP characters.
    units = memoryview(text.encode("utf-16-le")).cast("H")
    events = (_Input * (2 * len(units)))()
    for i, unit in enumerate(units):
        for up in (0, 1):
            event = events[2 * i + up]
            event.kind = INPUT_KEYBOARD
            event.payload.keyboard.scan = unit
            event.payload.keyboard.flags = KEYEVENTF_UNICODE | (KEYEVENTF_KEYUP if up else 0)
    return events


def _deliver(user32, text, target):
    if not target:
        raise OSError("No active window")
    # Releasing Space alone ends Ctrl+Space. Do not send text as shortcuts
    # or simulate releasing modifier keys the user is still holding.
    deadline = time.monotonic() + 0.5
    while any(user32.GetAsyncKeyState(key) & 0x8000 for key in MODIFIERS):
        if time.monotonic() >= deadline:
            raise OSError("Modifier key still held")
        time.sleep(0.005)
    field = wintypes.HWND(target[1])
    name = ct.create_unicode_buffer(128)
    user32.GetClassNameW(field, name, len(name))
    native = name.value.lower() in ("edit", "richedit20w", "richedit50w", "richeditd2dpt")
    if not native:
        events = _events(text)
    if _focus(user32) != target:
        raise OSError("Active window changed")
    if native:
        # EM_REPLACESEL replaces just the selection and allows one-step Undo.
        # A timeout may mean the edit was already applied. Do not retry.
        if not user32.SendMessageTimeoutW(field, 0x00C2, 1, ct.c_wchar_p(text), 2, 1000, None):
            raise OSError("Text insertion failed")
        return
    sent = user32.SendInput(len(events), events, ct.sizeof(_Input))
    if sent != len(events):
        # Retrying the whole phrase could duplicate a prefix.
        raise OSError(f"Windows accepted {sent} of {len(events)} input events")


def insert_text(text, target):
    if not text:
        return
    user32 = ct.WinDLL("user32")
    user32.GetAsyncKeyState.argtypes = [ct.c_int]
    user32.GetAsyncKeyState.restype = ct.c_short
    user32.SendInput.argtypes = [ct.c_uint32, ct.POINTER(_Input), ct.c_int]
    user32.SendInput.restype = ct.c_uint32
    _deliver(user32, text, target)
