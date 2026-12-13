"""Windows global hotkeys and clipboard insertion."""

import time

import keyboard
import mouse


def capture():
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

    return pressed_kb, pressed_ms


def pressed(key, kind="keyboard"):
    return (mouse if kind == "mouse" else keyboard).is_pressed(key)


def read_key():
    while True:
        event = keyboard.read_event(suppress=False)
        if event.event_type == "down":
            return event.name


def paste():
    keyboard.press_and_release("ctrl+v")
