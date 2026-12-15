"""Desktop worker. Only JSON events leave the process, never microphone audio."""

import json
import os
import queue
import re
import sys
import threading
import time
from collections import deque

from .settings import CONFIG_FILE, DICTATE_HOME, FS, HALLUC_FILE

LIMIT = 100
CLIP_LIMIT = 10
BLOCKS_PER_SECOND = 100
LEAD_BLOCKS = BLOCKS_PER_SECOND * 3 // 10
TAIL_BLOCKS = BLOCKS_PER_SECOND // 4
TEST_BLOCKS = 10 * BLOCKS_PER_SECOND
MIN_BLOCKS = BLOCKS_PER_SECOND * 3 // 10
MAX_BLOCKS = 300 * BLOCKS_PER_SECOND
WINDOWS_INPUT_APIS = ("Windows WASAPI", "Windows DirectSound", "MME")
HISTORY = DICTATE_HOME / "history.json"
DEFAULT_KEYS = [{"type": "keyboard", "key": k} for k in ("ctrl", "space")]


def windows_input_name(name):
    return re.sub(
        r" · (?:Windows WASAPI|Windows DirectSound|Windows WDM-KS|MME)(?=(?: \(\d+\))?$)",
        "",
        name,
    )


def save(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
    tmp.replace(path)


def read(path, default):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return default


def emit(kind, **data):
    print("\n@dictate " + json.dumps(dict(event=kind, **data)), flush=True)


def listen(commands):
    for line in sys.stdin:
        commands.put(json.loads(line))
    os._exit(0)


class WindowsCommands:
    """Poll the pipe without holding stdin open during native DLL imports."""

    def __init__(self):
        import ctypes
        import msvcrt

        self.ctypes = ctypes
        self.pipe = ctypes.c_void_p(msvcrt.get_osfhandle(sys.stdin.fileno()))
        self.pending = b""

    def get(self, timeout):
        if b"\n" not in self.pending:
            available = self.ctypes.c_uint()
            if not self.ctypes.windll.kernel32.PeekNamedPipe(
                self.pipe, None, 0, None, self.ctypes.byref(available), None
            ):
                sys.exit(0)
            if available.value:
                self.pending += os.read(sys.stdin.fileno(), available.value)
            if b"\n" not in self.pending:
                time.sleep(timeout)
                raise queue.Empty
        line, self.pending = self.pending.split(b"\n", 1)
        return json.loads(line)


def run():
    from .cli import CORE_DEPS
    from .dependencies import ensure_deps

    if os.name == "nt":
        commands = WindowsCommands()
    else:
        commands = queue.Queue()
        threading.Thread(target=listen, args=(commands,), daemon=True).start()
    try:
        inputs = (
            [("keyboard", "keyboard"), ("mouse", "mouse")]
            if os.name == "nt"
            else [("pynput", "pynput")]
        )
        ensure_deps(CORE_DEPS + inputs, "Dictate")
        from . import desktop

        Session(desktop, commands).loop()
    except Exception as exc:
        emit("fatal", message=str(exc))
        raise


class Session:
    def __init__(self, desktop, commands):
        self.d = desktop
        self.commands = commands
        self.config = read(CONFIG_FILE, {})
        if not isinstance(self.config, dict):
            self.config = {}
        keys = self.config.get("keys")
        if (
            not isinstance(keys, list)
            or not keys
            or not all(
                isinstance(k, dict)
                and k.get("type") in ("keyboard", "mouse")
                and k.get("key")
                for k in keys
            )
        ):
            self.config["keys"] = DEFAULT_KEYS
        self.config.setdefault("keep", True)
        self.config.setdefault("locale", os.getenv("DICTATE_UI_LANG", "ru"))
        self.mode = "setup"
        self.model = None
        self.filters = desktop.HallucinationFilter(HALLUC_FILE)
        rows = read(HISTORY, []) if self.config["keep"] else []
        self.history = (
            [
                r
                for r in rows
                if isinstance(r, dict)
                and isinstance(r.get("text"), str)
                and isinstance(r.get("id"), int)
                and isinstance(r.get("duration"), (int, float))
            ][:LIMIT]
            if isinstance(rows, list)
            else []
        )
        self.clips = {}
        self.devices = {}
        self.input_formats = {}
        self.config.setdefault("microphone", "")
        self.config.setdefault("pre_roll", False)
        if os.name == "nt":
            # Older versions included the PortAudio host API in the saved name.
            self.config["microphone"] = windows_input_name(self.config["microphone"])
        if self.config.get("compute") not in ("auto", "cpu", "gpu"):
            self.config["compute"] = "auto"
        if "--gpu" in sys.argv:
            self.config["compute"] = "gpu"
        self.probe = None
        self.testing = False
        self.stream = None
        self.blocks = []
        self.lead = deque(maxlen=LEAD_BLOCKS)
        self.input_lock = threading.Lock()
        self.tail_done = threading.Event()
        self.tail_target = None
        self.buffering = False
        self.warm_failed = False
        self.playing = None
        self.paused = False
        self.held = False
        self.message = ""
        self.started = 0

    def snapshot(self):
        emit(
            "state",
            mode=self.mode,
            config=self.config,
            history=self.history,
            playable=list(self.clips),
            playing=self.playing,
            buffering=self.buffering,
            models=self.d.MODELS,
            message=self.message,
            started=self.started,
            byKey=getattr(self, "by_key", False),
            device=self.model.device if self.model else "",
        )

    def load(self):
        self.mode, self.message = "loading", ""
        self.snapshot()
        self.model = None
        try:
            self.model = self.d.engine.load_model(
                self.config["backend"],
                self.config["model_name"],
                gpu={"auto": None, "cpu": False, "gpu": True}[self.config["compute"]],
            )
            if self.config["compute"] == "gpu" and self.model.device != "cuda":
                self.message = "fallback"
            self.mode = "ready"
        except Exception as exc:
            self.mode, self.message = "error", str(exc)
        self.snapshot()

    def persist(self):
        if self.config["keep"] and self.history:
            save(HISTORY, self.history)
        else:
            HISTORY.unlink(missing_ok=True)

    def configure(self, cmd):
        backend, name, _ = self.d.MODELS[cmd["model"]]
        keys = cmd.get("keys")
        if not keys or not all(
            k.get("key") and k.get("type") in ("keyboard", "mouse") for k in keys
        ):
            raise ValueError("Invalid shortcut")
        compute = cmd.get("compute", "auto")
        if compute not in ("auto", "cpu", "gpu"):
            raise ValueError("Invalid compute device")
        if backend == "sherpa":
            compute = "cpu"
        changed = (backend, name, compute) != (
            self.config.get("backend"),
            self.config.get("model_name"),
            self.config["compute"],
        )
        self.end_test(discard=True)
        self.close_input()
        self.warm_failed = False
        self.config["pre_roll"] = bool(cmd.get("pre_roll", False))
        self.config.update(compute=compute, microphone=cmd.get("microphone", ""))
        self.config.update(
            keys=keys,
            backend=backend,
            model_name=name,
            keep=bool(cmd["keep"]),
            locale=cmd["locale"],
        )
        save(CONFIG_FILE, self.config)
        self.persist()
        self.paused = False
        self.held = True
        if changed or not self.model:
            self.load()
        else:
            self.snapshot()

    def stop_audio(self):
        if self.playing is not None:
            self.d.sd.stop()
            self.playing = None

    def play(self, uid):
        if uid not in self.clips:
            return
        previous = self.playing
        self.stop_audio()
        if previous != uid:
            self.close_input()
            self.d.sd.play(self.clips[uid], FS)
            self.playing = uid
        self.snapshot()

    def microphones(self):
        sd = self.d.sd
        hosts = sd.query_hostapis()
        endpoints = sd.query_devices()
        inputs = [
            (i, info["name"], hosts[info["hostapi"]]["name"])
            for i, info in enumerate(endpoints)
            if info["max_input_channels"] > 0
        ]
        # Windows exposes the same endpoints through several host APIs.
        # WDM-KS also exposes driver pins for disconnected and hidden inputs.
        available = {host for _, _, host in inputs}
        preferred = next((api for api in WINDOWS_INPUT_APIS if api in available), None)
        devices = {}
        for i, name, host in inputs:
            if host == "Windows WDM-KS" or (preferred and host != preferred):
                continue
            if preferred and name in (
                "Microsoft Sound Mapper - Input",
                "Primary Sound Capture Driver",
            ):
                continue
            label = name if preferred else f"{name} · {host}"
            key = label
            n = 1
            while key in devices:
                n += 1
                key = f"{label} ({n})"
            devices[key] = i
        self.devices = devices
        # PortAudio's device list stays fixed for the lifetime of this process.
        # WASAPI commonly runs at 48 kHz. Avoid probing 16 kHz on each press.
        self.input_formats = {
            i: int(info["default_samplerate"])
            for i in devices.values()
            if preferred == "Windows WASAPI"
            and (info := endpoints[i]).get("default_samplerate") in (16000, 48000)
        }
        return sorted(devices, key=str.casefold)

    def close_input(self):
        if self.stream is not None:
            self.stream.close()
            self.stream = None
        self.lead.clear()
        self.buffering = False
        self.tail_target = None

    def drain_tail(self):
        # Wait for actual samples, with a deadline for disconnected devices.
        self.tail_done.clear()
        with self.input_lock:
            self.tail_target = len(self.blocks) + TAIL_BLOCKS
        self.tail_done.wait(timeout=0.4)

    def open_input(self, microphone, *, buffering=False):
        if microphone and microphone not in self.devices:
            self.microphones()
            if microphone not in self.devices:
                raise ValueError("missingMic")
        device = self.devices.get(microphone)
        self.blocks = []
        self.buffering = buffering
        self.levels = queue.SimpleQueue()
        sd = self.d.sd
        rate = self.input_formats.get(device, FS)
        if device is not None and device not in self.input_formats:
            try:
                sd.check_input_settings(
                    device=device, channels=1, dtype="float32", samplerate=FS
                )
            except sd.PortAudioError:
                rate = int(sd.query_devices(device)["default_samplerate"])
        self.rate = rate

        peak = 0.0

        def callback(indata, frames, timing, status):
            nonlocal peak
            block = indata[:, 0].copy()
            with self.input_lock:
                if self.buffering:
                    peak = 0.0
                    self.lead.append(block)
                    return
                self.blocks.append(block)
                count = len(self.blocks)
                if self.tail_target is not None and count >= self.tail_target:
                    self.tail_done.set()
            # Report the first block immediately, then combine peaks per UI frame.
            peak = max(peak, float(self.d.np.max(self.d.np.abs(block))))
            if count % 3 == 1:
                self.levels.put(peak)
                peak = 0.0

        stream = sd.InputStream(
            device=device,
            samplerate=rate,
            channels=1,
            dtype="float32",
            blocksize=rate // BLOCKS_PER_SECOND,
            latency="low",
            callback=callback,
        )
        try:
            stream.start()
        except Exception:
            stream.close()
            raise
        self.stream = stream

    def end_test(self, discard=False):
        if self.playing == "test":
            self.stop_audio()
        if self.testing:
            self.testing = False
            if (
                not discard
                and time.monotonic() < self.test_deadline
                and len(self.blocks) < TEST_BLOCKS
            ):
                self.drain_tail()
            self.close_input()
            if self.blocks and not discard:
                self.probe = (
                    self.d.np.concatenate(self.blocks[:TEST_BLOCKS]),
                    self.rate,
                )
            self.blocks = []
            emit("tested", available=self.probe is not None)
        if discard:
            self.probe = None

    def test_command(self, cmd):
        try:
            if cmd["action"] == "test":
                self.end_test(discard=True)
                self.open_input(cmd["microphone"])
                self.testing = True
                self.test_deadline = time.monotonic() + 10
            elif cmd["action"] == "listen" and self.probe is not None:
                if self.playing == "test":
                    self.stop_audio()
                    emit("tested", available=True)
                else:
                    self.d.sd.play(*self.probe)
                    self.playing = "test"
                    emit("tested", available=True, playing=True)
            else:
                self.end_test(discard=cmd.get("discard", False))
        except Exception as exc:
            emit("tested", message=str(exc))

    def start(self, hotkey):
        self.stop_audio()
        self.by_key = hotkey
        self.started = int(time.time() * 1000)
        if self.buffering and self.stream.active:
            with self.input_lock:
                self.blocks = list(self.lead)
                self.lead.clear()
                self.buffering = False
        else:
            self.close_input()
            self.open_input(self.config["microphone"])
        self.mode, self.message = "recording", ""
        self.snapshot()

    def finish(self, cancel=False):
        if not cancel:
            self.mode = "processing"
            self.snapshot()
            self.drain_tail()
        if self.config["pre_roll"] and not self.warm_failed and self.stream.active:
            with self.input_lock:
                self.tail_target = None
                self.buffering = True
                self.levels = queue.SimpleQueue()
        else:
            self.close_input()
        blocks, self.blocks = self.blocks, []
        if not cancel:
            if len(blocks) < MIN_BLOCKS:
                self.message = "short"
            else:
                np = self.d.np
                audio = np.concatenate(blocks)
                if self.rate != FS:
                    # Average native 48 kHz samples in groups of three before decimation.
                    if self.rate % FS == 0:
                        audio = audio.reshape(-1, self.rate // FS).mean(axis=1)
                    else:
                        audio = np.interp(
                            np.arange(round(len(audio) * FS / self.rate))
                            * self.rate
                            / FS,
                            np.arange(len(audio)),
                            audio,
                        ).astype(np.float32)
                self.transcribe(audio)
        self.mode = "ready"
        self.snapshot()

    def transcribe(self, audio):
        text, _ = self.filters.check(self.model.recognize(audio))
        if not text:
            self.message = "silent"
            return
        entry = dict(id=self.started, text=text, duration=round(len(audio) / FS, 2))
        while entry["id"] in self.clips:
            entry["id"] += 1
        np = self.d.np
        self.clips[entry["id"]] = np.rint(np.clip(audio, -1, 1) * 32767).astype(
            np.int16
        )
        while len(self.clips) > min(CLIP_LIMIT, LIMIT):
            del self.clips[next(iter(self.clips))]
        self.history = [entry, *self.history[: LIMIT - 1]]
        try:
            self.persist()
        except OSError:
            self.message = "storage"
        # Button recordings belong to the history. Only push-to-talk targets another app.
        if self.by_key:
            self.d.safe_paste(text)

    def command(self, cmd):
        action = cmd.get("action")
        if action == "hide":
            self.end_test(discard=True)
            self.paused = False
            if self.mode == "recording" and not self.by_key:
                self.finish()
        elif action == "sync":
            self.snapshot()
        elif action == "pause":
            if self.mode == "recording":
                return
            self.held = True
            self.paused = bool(cmd.get("value"))
            if self.paused:
                self.close_input()
                if self.playing is not None:
                    self.stop_audio()
                    self.snapshot()
                try:
                    emit("devices", items=self.microphones())
                except Exception as exc:
                    emit("tested", message=str(exc))
            else:
                self.end_test(discard=True)
        elif (
            action in ("test", "endTest", "listen")
            and self.paused
            and self.mode != "recording"
        ):
            self.test_command(cmd)
        elif action == "copy":
            item = next((r for r in self.history if r["id"] == cmd["id"]), None)
            if item:
                self.d.copykitten.copy(item["text"])
                emit("copied")
        elif self.mode == "recording":
            if action in ("stop", "cancel"):
                self.finish(action == "cancel")
        elif action == "save":
            self.configure(cmd)
        elif action == "retry":
            self.load()
        elif action == "start" and self.mode == "ready" and not self.paused:
            self.start(False)
        elif action == "play":
            self.play(cmd.get("id"))
        elif action in ("clear", "delete"):
            self.history = [
                r for r in self.history if action != "clear" and r["id"] != cmd["id"]
            ]
            for uid in list(self.clips):
                if action == "clear" or uid == cmd["id"]:
                    if uid == self.playing:
                        self.stop_audio()
                    del self.clips[uid]
            self.persist()
            self.snapshot()

    def tick(self):
        if self.testing:
            while not self.levels.empty():
                emit("meter", peak=self.levels.get_nowait())
            if (
                len(self.blocks) >= TEST_BLOCKS
                or time.monotonic() >= self.test_deadline
            ):
                self.end_test()
            return
        if self.playing == "test":
            if not self.d.sd.get_stream().active:
                self.playing = None
                emit("tested", available=True)
            return
        if self.playing and not self.d.sd.get_stream().active:
            self.playing = None
            self.snapshot()
        if self.mode not in ("ready", "recording") or self.paused:
            return
        pressed = self.d.is_combo_pressed(self.config)
        if self.mode == "recording":
            while not self.levels.empty():
                emit("level", peak=self.levels.get_nowait())
            if (self.by_key and not pressed) or len(self.blocks) >= MAX_BLOCKS:
                self.finish()
        elif pressed and not self.held:
            self.held = True
            self.start(True)
        elif (
            self.config["pre_roll"]
            and not self.playing
            and not self.stream
            and not self.warm_failed
        ):
            try:
                self.open_input(self.config["microphone"], buffering=True)
            except Exception:
                self.close_input()
                self.warm_failed = True
                self.message = "warmFailed"
            self.snapshot()
        self.held = pressed

    def loop(self):
        if self.config.get("backend") in self.d.BACKENDS and self.config.get(
            "model_name"
        ):
            if {"--rebind", "--remodel"}.intersection(sys.argv):
                self.snapshot()
            else:
                self.load()
        else:
            self.snapshot()
        while True:
            try:
                try:
                    cmd = self.commands.get(
                        timeout=0.005 if self.mode == "ready" else 0.01
                    )
                except queue.Empty:
                    self.tick()
                else:
                    self.command(cmd)
            except Exception as exc:
                self.close_input()
                self.blocks = []
                self.mode = "ready" if self.model else "error"
                self.message = str(exc)
                self.snapshot()
                time.sleep(0.25)
