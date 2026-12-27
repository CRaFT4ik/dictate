"""Unicode delivery tests. Never send input to the machine running pytest."""

import ctypes as ct
from unittest.mock import Mock

import pytest

from dictation import windows_text as win


FIELD = (41, 42)


@pytest.fixture
def api(monkeypatch):
    api = Mock()
    monkeypatch.setattr(win, "_focus", Mock(return_value=FIELD))
    api.GetAsyncKeyState.return_value = 0
    api.SendInput.side_effect = lambda count, events, size: count
    return api


def test_unicode_batch(api):
    text = "Привет, Ёж! 🦊 " * 300
    win._deliver(api, text, FIELD)
    api.SendInput.assert_called_once()
    count, events, stride = api.SendInput.call_args.args
    assert stride == (40 if ct.sizeof(ct.c_void_p) == 8 else 28)
    assert count == len(events) == len(text.encode("utf-16-le"))
    raw = bytearray()
    for down, up in zip(events[::2], events[1::2]):
        assert down.kind == up.kind == 1
        a, b = down.payload.keyboard, up.payload.keyboard
        assert a.vk == b.vk == 0
        assert a.scan == b.scan
        assert (a.flags, b.flags) == (4, 6)
        raw.extend(a.scan.to_bytes(2, "little"))
    assert raw.decode("utf-16-le") == text


def test_native_field_receives_whole_phrase_after_ctrl_release(api, monkeypatch):
    def edit_class(hwnd, name, size):
        name.value = "Edit"

    api.GetClassNameW.side_effect = edit_class
    sleep = Mock()
    monkeypatch.setattr(win.time, "sleep", sleep)
    api.GetAsyncKeyState.side_effect = [0, -32768] + [0] * len(win.MODIFIERS)
    win._deliver(api, "Текст", FIELD)
    sleep.assert_called_once()
    api.SendInput.assert_not_called()
    assert api.SendMessageTimeoutW.call_args.args[3].value == "Текст"


def test_no_input_after_focus_change(api):
    win._focus.return_value = (41, 43)
    with pytest.raises(OSError):
        win._deliver(api, "Текст", FIELD)
    api.SendMessageTimeoutW.assert_not_called()
    api.SendInput.assert_not_called()


def test_no_duplicate_after_partial_write(api):
    api.SendInput.side_effect = None
    api.SendInput.return_value = 2
    with pytest.raises(OSError):
        win._deliver(api, "Текст", FIELD)
    api.SendInput.assert_called_once()
