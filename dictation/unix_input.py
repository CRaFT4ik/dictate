"""X11 and macOS input via pynput. Keep only the currently pressed keys."""

import sys
import time
from queue import Queue

from pynput import keyboard, mouse

_held = {"keyboard": set(), "mouse": set()}
_events = None


def _key_name(key):
    char = getattr(key, "char", None)
    if char and len(char) == 1 and 1 <= ord(char) <= 26:
        return chr(ord(char) + 96)
    return (char or getattr(key, "name", None) or str(key)).lower()


def _update(kind, key, down):
    if down:
        _held[kind].add(key)
        queue = _events
        if queue is not None:
            queue.put((kind, key))
    else:
        _held[kind].discard(key)


def _click(x, y, button, down):
    _update("mouse", button.name, down)


def _listen():
    keys = keyboard.Listener(
        on_press=lambda k: _update("keyboard", _key_name(k), True),
        on_release=lambda k: _update("keyboard", _key_name(k), False),
    )
    buttons = mouse.Listener(on_click=_click)
    for listener in (keys, buttons):
        listener.start()
        listener.wait()
    return keys, buttons


def pressed(key, kind="keyboard"):
    if kind == "keyboard" and key in ("ctrl", "alt", "shift", "cmd"):
        return any(name in _held[kind] for name in (key, key + "_l", key + "_r"))
    return key in _held[kind]


def capture():
    global _events
    events = _events = Queue()
    combo = {"keyboard": set(), "mouse": set()}
    try:
        while not any(combo.values()):
            kind, key = events.get()
            if (kind, key) != ("mouse", "left"):
                combo[kind].add(key)
        time.sleep(0.8)
        while not events.empty():
            kind, key = events.get()
            if (kind, key) != ("mouse", "left"):
                combo[kind].add(key)
        return combo["keyboard"], combo["mouse"]
    finally:
        _events = None


def read_key():
    global _events
    events = _events = Queue()
    try:
        while True:
            kind, key = events.get()
            if kind == "keyboard":
                return key
    finally:
        _events = None


def paste():
    controller = keyboard.Controller()
    modifier = keyboard.Key.cmd if sys.platform == "darwin" else keyboard.Key.ctrl
    with controller.pressed(modifier):
        controller.tap("v")


_listeners = _listen()
