"""Exercise the UI protocol with deterministic microphone blocks."""

import json
from types import SimpleNamespace
from unittest.mock import Mock

import numpy as np
import pytest

from dictation import studio
from dictation.filtering import HallucinationFilter


class Audio:
    def __init__(self):
        self.play = Mock()
        self.stop = Mock()
        self.stream = Mock()

    def InputStream(self, **kwargs):
        self.push_block = lambda amplitude: kwargs["callback"](
            np.full((kwargs["blocksize"], 1), amplitude, dtype=np.float32),
            kwargs["blocksize"],
            None,
            None,
        )
        return self.stream

    def push(self, amplitude):
        # Existing fixtures describe 50 ms slices of audio.
        for _ in range(studio.BLOCKS_PER_SECOND // 20):
            self.push_block(amplitude)

    def get_stream(self):
        return self.stream


@pytest.fixture
def session(tmp_path, monkeypatch):
    monkeypatch.setattr(studio, "HISTORY", tmp_path / "history.json")
    monkeypatch.setattr(studio, "CONFIG_FILE", tmp_path / "voice_key.json")
    monkeypatch.setattr(studio, "emit", Mock())
    model = SimpleNamespace(
        device="cpu", recognize=Mock(return_value="Спасибо за просмотр! Привет.")
    )
    desktop = SimpleNamespace(
        np=np,
        sd=Audio(),
        HallucinationFilter=HallucinationFilter,
        is_combo_pressed=Mock(return_value=False),
        safe_paste=Mock(),
        paste_target=Mock(return_value=(41, 42)),
        engine=SimpleNamespace(load_model=Mock(return_value=model)),
        MODELS={"1": ("sherpa", "gigaam-v3-e2e", "GigaAM")},
        copykitten=Mock(),
    )
    s = studio.Session(desktop, None)
    # Simulate a device that has no further samples unless a test supplies them.
    s.tail_done.wait = Mock(return_value=False)
    s.configure(dict(keys=studio.DEFAULT_KEYS, locale="ru", keep=True, model="1"))
    s.tick()
    return s


def record(session, hotkey=False):
    if hotkey:
        session.d.is_combo_pressed.return_value = True
        session.tick()
    else:
        session.command({"action": "start"})
    for _ in range(10):
        session.d.sd.push(0.25)
    session.tick()
    assert session.mode == "recording"
    studio.emit.assert_called_with("level", peak=0.25)
    if hotkey:
        session.d.is_combo_pressed.return_value = False
        session.tick()
    else:
        session.command({"action": "stop"})


def test_first_level_after_ten_ms_and_no_idle_capture(session):
    session.start(False)
    session.d.sd.push_block(0.5)
    assert len(session.blocks[0]) == session.rate // 100
    session.tick()
    studio.emit.assert_called_with("level", peak=0.5)
    session.finish(cancel=True)
    session.tick()
    assert session.stream is None


@pytest.mark.parametrize("legacy_output,held", [
    (None, False), ("copy", False), ("history", False), ("paste", False), ("paste", True),
])
def test_mac_shortcut_output(session, legacy_output, held):
    mac = Mock()
    mac.polling_shortcut.return_value = False
    if held:
        mac.wait_for_release.side_effect = OSError("Modifier still held")
    if legacy_output:
        studio.save(studio.CONFIG_FILE, dict(session.config, output=legacy_output))
    session = studio.Session(session.d, None, native_input=mac)
    session.tail_done.wait = Mock(return_value=False)
    session.configure(dict(keys=studio.DEFAULT_KEYS, locale="ru", keep=True, model="1"))
    session.tick()
    assert "output" not in json.loads(studio.CONFIG_FILE.read_text(encoding="utf-8"))
    session.command(dict(action="shortcut", down=True))
    for _ in range(10):
        session.d.sd.push(0.25)
    session.command(dict(action="shortcut", down=True))
    session.tick()
    assert session.mode == "recording"
    session.command(dict(action="shortcut", down=False))
    assert session.mode == "ready"
    assert session.history[0]["text"] == "Привет."
    session.d.safe_paste.assert_not_called()
    session.d.paste_target.assert_not_called()
    assert session.d.copykitten.copy.called == held
    mac.wait_for_release.assert_called_once_with()
    if held:
        assert session.message == "pasteHeld"
        session.d.copykitten.copy.assert_called_once_with("Привет.")
    session.d.copykitten.copy.reset_mock()
    record(session)
    requests = [c.kwargs for c in studio.emit.call_args_list if c.args == ("paste",)]
    expected = [{"text": "Привет. "}] if not held else []
    assert requests == expected
    session.d.safe_paste.assert_not_called()
    session.d.copykitten.copy.assert_not_called()


def test_proxy_settings_invalidate_stale_model_checks(session):
    options = dict(keys=studio.DEFAULT_KEYS, locale="ru", keep=True, model="1")
    session.updates["1"] = ("checking", None, 0)
    session.configure(dict(options, proxy="127.0.0.1:1080"))
    saved = json.loads(studio.CONFIG_FILE.read_text(encoding="utf-8"))
    assert saved["proxy"] == "socks5h://127.0.0.1:1080"
    session.update_results.put(("1", "", "available", object()))
    session.tick()
    assert not session.updates
    with pytest.raises(ValueError, match="invalidProxy"):
        session.configure(dict(options, proxy="localhost:99999"))
    assert session.config["proxy"] == saved["proxy"]
    session.configure(dict(options, proxy=""))
    assert session.config["proxy"] == ""


def test_levels_and_text_and_playback(session):
    record(session)
    assert session.mode == "ready"
    (entry,) = session.history
    assert entry["text"] == "Привет."
    assert entry["duration"] == 0.5
    session.d.safe_paste.assert_not_called()
    session.command(dict(action="copy", id=entry["id"]))
    session.d.copykitten.copy.assert_called_once_with("Привет.")
    session.command(dict(action="play", id=session.history[0]["id"]))
    audio, rate = session.d.sd.play.call_args.args
    assert len(audio) == 8000 and rate == 16000
    assert audio.dtype == np.int16
    np.testing.assert_array_equal(audio, 8192)
    session.d.sd.stream.active = False
    session.tick()
    assert not session.playing
    restored = studio.Session(session.d, None)
    assert restored.history == [entry] and not restored.clips
    assert {p.name for p in studio.HISTORY.parent.iterdir()} == {
        "voice_key.json",
        "history.json",
    }


def test_hotkey_pastes_once_and_filter_skips_empty(session):
    record(session, True)
    session.d.safe_paste.assert_called_once_with("Привет.", target=(41, 42))
    session.model.recognize.return_value = "Спасибо за просмотр!"
    record(session, True)
    assert len(session.history) == 1
    assert session.message == "silent"
    session.d.safe_paste.assert_called_once()


def test_failed_insertion_keeps_transcript_without_touching_clipboard(session):
    session.d.safe_paste.side_effect = OSError("partial input")
    record(session, True)
    assert session.message == "pasteFailed"
    assert session.history[0]["text"] == "Привет."
    assert not session.d.copykitten.mock_calls
    session.d.safe_paste.assert_called_once()


def test_cancel_short_and_hide(session):
    session.start(False)
    session.command(dict(action="cancel"))
    assert not session.history
    session.start(False)
    session.d.sd.push(0.5)
    session.command(dict(action="hide"))
    assert session.mode == "ready" and session.message == "short"
    session.model.recognize.assert_not_called()


def test_delete_clear_and_disable_history(session):
    record(session)
    session.command(dict(action="play", id=session.history[0]["id"]))
    session.command(dict(action="delete", id=session.history[0]["id"]))
    session.d.sd.stop.assert_called_once()
    assert not session.history and not session.clips and not studio.HISTORY.exists()
    record(session)
    session.configure(
        dict(keys=studio.DEFAULT_KEYS, locale="en", keep=False, model="1")
    )
    assert not studio.HISTORY.exists()
    assert not json.loads(studio.CONFIG_FILE.read_text())["keep"]
    record(session)
    assert not studio.HISTORY.exists()
    session.command(dict(action="clear"))
    assert not session.clips and not session.history


def test_bounded_history_and_pause(session, monkeypatch):
    monkeypatch.setattr(studio, "LIMIT", 2)
    for i in range(3):
        session.start(False)
        session.started = i + 1
        for _ in range(6):
            session.d.sd.push(0.4)
        session.finish()
    assert [r["id"] for r in session.history] == [3, 2]
    session.command(dict(action="pause", value=True))
    session.d.is_combo_pressed.return_value = True
    session.tick()
    assert session.mode == "ready"


def test_ten_clips_switch_and_delete(session):
    for _ in range(11):
        record(session)
    ids = [r["id"] for r in session.history]
    assert list(session.clips) == ids[:10][::-1]
    session.play(ids[-1])
    session.d.sd.play.assert_not_called()
    session.play(ids[8])
    session.play(ids[0])
    session.d.sd.stop.assert_called_once()
    session.command(dict(action="delete", id=ids[8]))
    assert len(session.clips) == 9 and session.playing == ids[0]
    session.play(ids[0])
    assert session.playing is None


def test_device_probe_and_gpu(session):
    sd = session.d.sd
    sd.query_hostapis = lambda: [dict(name="Audio")]
    sd.query_devices = lambda: [
        dict(max_input_channels=0),
        dict(name="Mic", hostapi=0, max_input_channels=1),
    ]
    sd.check_input_settings = Mock()
    session.command(dict(action="pause", value=True))
    assert session.devices == {"Mic · Audio": 1}
    session.command(dict(action="test", microphone="Mic · Audio"))
    sd.push(0.5)
    session.tick()
    studio.emit.assert_called_with("meter", peak=0.5)
    session.command(dict(action="endTest"))
    session.command(dict(action="listen"))
    sd.play.assert_called_once()
    session.command(dict(action="pause", value=False))
    assert not session.history and not session.clips and session.probe is None
    session.d.MODELS["2"] = ("whisper", "turbo", "Whisper")
    for mode, flag in [("gpu", True), ("cpu", False), ("auto", None)]:
        session.configure(
            dict(
                keys=studio.DEFAULT_KEYS,
                locale="ru",
                keep=True,
                model="2",
                compute=mode,
                microphone="Mic · Audio",
            )
        )
        session.d.engine.load_model.assert_called_with(
            "whisper", "turbo", gpu=flag, status=session.load_status
        )
        if flag:
            assert session.message == "fallback"
    record(session)
    assert sd.check_input_settings.call_args.kwargs["device"] == 1


def test_probe_timeout_and_missing_input(session, monkeypatch):
    session.d.sd.query_hostapis = lambda: []
    session.d.sd.query_devices = lambda: []
    session.command(dict(action="pause", value=True))
    session.command(dict(action="test", microphone="unplugged"))
    studio.emit.assert_called_with("tested", message="missingMic")
    session.command(dict(action="test", microphone=""))
    session.d.sd.push(0.1)
    monkeypatch.setattr(studio.time, "monotonic", lambda: session.test_deadline + 1)
    session.tick()
    assert not session.testing and session.stream is None
    assert session.probe is not None
    session.command(dict(action="hide"))
    assert session.probe is None and not session.paused


def test_windows_inputs_show_only_active_endpoints(session):
    sd = session.d.sd
    sd.query_hostapis = lambda: [
        dict(name=name)
        for name in ("MME", "Windows WASAPI", "Windows WDM-KS", "Windows DirectSound")
    ]
    rows = [
        ("Microsoft Sound Mapper - Input", 0),
        ("Camera", 0),
        ("Realtek", 0),
        ("Camera", 1),
        ("Realtek", 1),
        ("NVIDIA Broadcast", 1),
        ("Stereo Mix", 2),
        ("Disconnected headset", 2),
        ("Primary Sound Capture Driver", 3),
        ("Camera", 3),
    ]
    sd.query_devices = lambda: [
        dict(name=name, hostapi=host, max_input_channels=1) for name, host in rows
    ]
    assert session.microphones() == ["Camera", "NVIDIA Broadcast", "Realtek"]
    assert session.devices["Camera"] == 3
    rows.append(("Camera", 1))
    assert "Camera (2)" in session.microphones()
    assert studio.windows_input_name("Camera · Windows WASAPI (2)") == "Camera (2)"
    assert studio.windows_input_name("Camera · MME") == "Camera"
    rows[:] = [row for row in rows if row[1] != 1]
    assert session.microphones() == ["Camera"]
    rows[:] = [row for row in rows if row[1] != 3]
    assert session.microphones() == ["Camera", "Realtek"]


@pytest.mark.parametrize("hotkey", [True, False])
def test_capture_boundaries(session, hotkey):
    sd = session.d.sd
    session.config["pre_roll"] = True
    session.tick()
    assert session.buffering
    for i in range(10):
        sd.push(i / 16)
    assert len(session.lead) == studio.LEAD_BLOCKS and session.levels.empty()
    session.d.is_combo_pressed.return_value = hotkey
    if hotkey:
        session.tick()
    else:
        session.command(dict(action="start"))
    for _ in range(8):
        sd.push(0.75)

    remaining = iter([-0.25] * 25 + [0.0] * 15)

    def deliver_tail(timeout):
        assert timeout <= 0.75
        for value in remaining:
            sd.push_block(value)
            if session.tail_done.is_set():
                break
        assert session.tail_done.is_set()
        return True

    session.tail_done.wait.side_effect = deliver_tail
    if hotkey:
        session.d.is_combo_pressed.return_value = False
        session.tick()
    else:
        session.command(dict(action="stop"))
    (audio,) = session.model.recognize.call_args.args
    expected = np.repeat(
        [i / 16 for i in range(4, 10)] + [0.75] * 8 + [-0.25] * 5 + [0] * 3, 800
    )
    np.testing.assert_array_equal(audio, expected)
    np.testing.assert_array_equal(
        session.clips[session.started], np.rint(expected * 32767)
    )
    assert session.buffering
    sd.push(0.5)
    sd.query_hostapis = sd.query_devices = lambda: []
    session.command(dict(action="pause", value=True))
    assert not session.lead and session.stream is None


def test_cold_input_and_immediate_cancel(session):
    assert not session.config["pre_roll"]
    assert session.stream is None
    session.start(False)
    session.d.sd.push(0.5)
    session.finish(cancel=True)
    session.tail_done.wait.assert_not_called()
    assert not session.clips and session.stream is None and not session.lead


def test_cold_input_includes_delayed_samples_at_48k(session):
    sd = session.d.sd
    sd.query_hostapis = lambda: [dict(name="Windows WASAPI")]
    sd.query_devices = lambda *args: (
        dict(default_samplerate=48000)
        if args
        else [dict(name="Broadcast", hostapi=0, max_input_channels=1)]
    )
    sd.PortAudioError = RuntimeError
    sd.check_input_settings = Mock(side_effect=RuntimeError())
    session.config["microphone"] = "Broadcast"
    session.start(False)
    for _ in range(8):
        sd.push(0.25)

    def deliver(timeout):
        for i in range(5):
            sd.push(-0.5 if i < 2 else 0)
        return True

    session.tail_done.wait.side_effect = deliver
    session.finish()
    (audio,) = session.model.recognize.call_args.args
    np.testing.assert_array_equal(
        audio, np.repeat([0.25] * 8 + [-0.5] * 2 + [0] * 3, 800)
    )
    assert session.stream is None


def test_wasapi_prepared_but_stopped_until_hotkey(session):
    sd = session.d.sd
    session.config["microphone"] = "Mic"
    session.devices = {"Mic": 7}
    session.input_formats = {7: 48000}
    sd.InputStream = Mock(wraps=sd.InputStream)
    session.tick()
    session.tick()
    assert session.prepared is sd.stream and session.stream is None
    assert not session.buffering and not session.blocks and not session.lead
    sd.stream.start.assert_not_called()
    session.d.is_combo_pressed.return_value = True
    session.tick()
    sd.stream.start.assert_called_once()
    sd.InputStream.assert_called_once()
    sd.push_block(0.5)
    assert session.blocks[0].size == 480
    session.finish(cancel=True)
    sd.stream.close.assert_called_once()
    session.d.is_combo_pressed.return_value = False
    session.tick()
    session.command(dict(action="pause", value=True))
    assert session.prepared is None and session.stream is None
    assert sd.stream.close.call_count == 2


def test_stale_wasapi_handle_reopens_on_press(session):
    session.config["microphone"] = "Mic"
    session.devices = {"Mic": 7}
    session.input_formats = {7: 48000}
    session.tick()
    session.prepared.start.side_effect = [RuntimeError("Device invalidated"), None]
    session.start(False)
    assert session.mode == "recording" and session.stream.start.call_count == 2
    session.finish(cancel=True)


@pytest.mark.parametrize("speech,expected", [(0, 25), (22, 37), (38, 53), (100, 60)])
def test_tail_waits_for_quiet_but_is_bounded(session, speech, expected):
    session.start(False)
    sd = session.d.sd
    for _ in range(10):
        sd.push(0.0)
    tail = iter([0.05] * speech + [0.0001] * 60)

    def advance(timeout):
        for value in tail:
            sd.push_block(value)
            if session.tail_done.is_set():
                return True
        pytest.fail("tail did not terminate")

    session.tail_done.wait.side_effect = advance
    session.finish()
    (audio,) = session.model.recognize.call_args.args
    assert len(audio) == (50 + expected) * 160


@pytest.mark.parametrize(
    "length,peak,gain,pad",
    [
        (16000, 0.001, 1, 300),
        (16000, 0.1, 6, 300),
        (16000, 0.9, 1, 300),
        (48000, 0.1, 1, 100),
    ],
)
def test_whisper_short_clip_preserves_source(length, peak, gain, pad):
    from dictation.engine import Recognizer

    model = Mock()
    model.transcribe.return_value = ([], None)
    audio = np.full(length, -peak, dtype=np.float32)
    Recognizer("whisper", "cpu", model).recognize(audio)
    sent = model.transcribe.call_args.args[0]
    np.testing.assert_allclose(audio, -peak)
    np.testing.assert_allclose(sent, -peak * gain)
    assert model.transcribe.call_args.kwargs["vad_parameters"]["speech_pad_ms"] == pad


def test_mac_modifier_dropout_keeps_middle_and_one_paste(session, monkeypatch):
    mac = Mock()
    mac.polling_shortcut.return_value = True
    s = studio.Session(session.d, None, native_input=mac)
    s.configure(dict(keys=[{"key": k, "type": "keyboard"} for k in ("cmd", "shift")],
                     locale="ru", keep=True, model="1"))
    clock = Mock(return_value=100.0)
    monkeypatch.setattr(studio.time, "monotonic", clock)
    mac.combo_pressed.return_value = False
    s.tick()
    mac.combo_pressed.return_value = True
    s.tick()
    sd = s.d.sd
    for _ in range(10):
        sd.push(.25)
    mac.combo_pressed.return_value = False
    s.tick()
    assert s.mode == "recording"
    sd.push(.125)
    clock.return_value += .05
    mac.combo_pressed.return_value = True
    s.tick()
    for _ in range(10):
        sd.push(.5)
    mac.combo_pressed.return_value = False
    s.tick()
    for _ in range(2):
        sd.push(0)
    clock.return_value += .11

    def feed_tail(timeout):
        for _ in range(studio.TAIL_BLOCKS - 10):
            sd.push_block(0)
        return s.tail_done.is_set()

    s.tail_done.wait = Mock(side_effect=feed_tail)
    s.tick()
    s.tick()
    assert s.mode == "ready" and not s.message and len(s.history) == 1
    s.model.recognize.assert_called_once()
    audio, = s.model.recognize.call_args.args
    expected = [.25] * 50 + [.125] * 5 + [.5] * 50 + [0] * studio.TAIL_BLOCKS
    np.testing.assert_array_equal(audio, np.repeat(expected, studio.FS // 100))
    assert [c.kwargs for c in studio.emit.call_args_list if c.args == ("paste",)] == [{"text": "Привет. "}]


def test_empty_take_notice_expires_without_clearing_later_errors(session, monkeypatch):
    clock = Mock(return_value=200.0)
    monkeypatch.setattr(studio.time, "monotonic", clock)
    session.model.recognize.return_value = ""
    record(session)
    assert session.message == "silent"
    clock.return_value += studio.TAKE_NOTICE_SECONDS + 1
    session.tick()
    assert studio.emit.call_args.args == ("state",)
    assert session.message == studio.emit.call_args.kwargs["message"] == ""
    record(session)
    session.model.recognize.return_value = "Слышно."
    session.d.safe_paste.side_effect = OSError()
    record(session, True)
    clock.return_value += studio.TAKE_NOTICE_SECONDS + 1
    session.tick()
    assert session.message == "pasteFailed"
