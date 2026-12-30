"""Mac Studio uses registered hotkeys. Only mouse and modifier-only
shortcuts need the current AppKit button state.
"""

import time

from AppKit import (
    NSEvent, NSEventModifierFlagCommand, NSEventModifierFlagControl,
    NSEventModifierFlagOption, NSEventModifierFlagShift,
)

MODIFIERS = {
    "cmd": NSEventModifierFlagCommand,
    "ctrl": NSEventModifierFlagControl,
    "alt": NSEventModifierFlagOption,
    "shift": NSEventModifierFlagShift,
}
BUTTONS = {"right": 1, "middle": 2, "x1": 3, "x2": 4}


def polling_shortcut(keys):
    return all(k["key"] in (BUTTONS if k["type"] == "mouse" else MODIFIERS) for k in keys)


def combo_pressed(keys):
    # Read each device once. Separate modifierFlags() calls can straddle a change.
    flags = NSEvent.modifierFlags()
    buttons = NSEvent.pressedMouseButtons() if any(k["type"] == "mouse" for k in keys) else 0
    return all((buttons & (1 << BUTTONS[k["key"]])) if k["type"] == "mouse"
               else (flags & MODIFIERS[k["key"]]) for k in keys)


def pressed(key, kind="keyboard"):
    if kind == "mouse":
        return bool(NSEvent.pressedMouseButtons() & (1 << BUTTONS[key]))
    return bool(NSEvent.modifierFlags() & MODIFIERS[key])


def wait_for_release():
    # A modifier-only shortcut ends when the first key is released. Sending
    # Cmd+V while Shift is still physically down may invoke another command.
    deadline = time.monotonic() + 1.5
    mask = sum(MODIFIERS.values())
    while NSEvent.modifierFlags() & mask:
        if time.monotonic() >= deadline:
            raise OSError("Modifier still held")
        time.sleep(0.01)
