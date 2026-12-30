"""Desktop worker. Only JSON events leave the process, never microphone audio."""

import json
import os
import queue
import re
import sys
import threading
import time
from collections import deque

from . import app_updates, autostart, catalog, diagnostics, model_updates, network
from .settings import CONFIG_FILE, DICTATE_HOME, FS, HALLUC_FILE

LIMIT = 100
CLIP_LIMIT = 10
BLOCKS_PER_SECOND = 100
LEAD_BLOCKS = BLOCKS_PER_SECOND * 3 // 10
TAIL_BLOCKS = BLOCKS_PER_SECOND // 4
QUIET_BLOCKS = BLOCKS_PER_SECOND * 15 // 100
MAX_TAIL_BLOCKS = BLOCKS_PER_SECOND * 6 // 10
TEST_BLOCKS = 10 * BLOCKS_PER_SECOND
MIN_BLOCKS = BLOCKS_PER_SECOND * 3 // 10
MAX_BLOCKS = 300 * BLOCKS_PER_SECOND
MAC_RELEASE_GRACE = 0.10
TAKE_NOTICE_SECONDS = 5
WINDOWS_INPUT_APIS = ("Windows WASAPI", "Windows DirectSound", "MME")
HISTORY = DICTATE_HOME / "history.json"
DEFAULT_SHORTCUT = ("ctrl", "shift", "space") if sys.platform == "darwin" else ("ctrl", "space")
DEFAULT_KEYS = [{"type": "keyboard", "key": k} for k in DEFAULT_SHORTCUT]


def windows_input_name(name):
    return re.sub(
        r" · (?:Windows WASAPI|Windows DirectSound|Windows WDM-KS|MME)(?=(?: \(\d+\))?$)",
        "",
        name,
    )


def save(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    if path == CONFIG_FILE and os.name == "posix":
        tmp.touch(mode=0o600)
        tmp.chmod(0o600)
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
        if sys.platform == "darwin":
            inputs = [("AppKit", "pyobjc-framework-Cocoa")]
        elif os.name == "nt":
            inputs = [("keyboard", "keyboard"), ("mouse", "mouse")]
        else:
            inputs = [("pynput", "pynput")]
        ensure_deps(CORE_DEPS + inputs, "Dictate")
        from . import desktop

        native_input = desktop.inputs if sys.platform == "darwin" else None
        Session(desktop, commands, native_input=native_input).loop()
    except Exception as exc:
        diagnostics.failure("Worker", exc)
        emit("fatal", message=str(exc))
        raise


class Session:
    def __init__(self, desktop, commands, *, native_input=None):
        self.native_input = native_input
        self.shortcut_down = False
        self.pending_release = None
        self.notice_until = None
        self.input_overflows = 0
        self.d = desktop
        self.catalog = catalog.describe(desktop.MODELS)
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
        if self.native_input:
            self.config.pop("output", None)
            self.poll_shortcut = self.native_input.polling_shortcut(self.config["keys"])
        self.config.setdefault("keep", True)
        self.config.setdefault("proxy", "")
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
        self.prepared = None
        self.prepare_failed = False
        self.blocks = []
        self.lead = deque(maxlen=LEAD_BLOCKS)
        self.input_lock = threading.Lock()
        self.detection = None
        self.detected = queue.SimpleQueue()
        self.next_detection = 0
        self.tail_done = threading.Event()
        self.tail_target = None
        self.recent_peaks = deque(maxlen=BLOCKS_PER_SECOND)
        self.buffering = False
        self.warm_failed = False
        self.playing = None
        self.paused = False
        self.held = False
        self.message = ""
        self.started = 0
        self.load_phase = None
        self.app_updates = app_updates.AppUpdates()
        self.update_results = queue.SimpleQueue()
        self.updates = {}
        self.refresh_models = set()

    @staticmethod
    def read_resources():
        try:
            emit("modelResources", **catalog.resources())
        except OSError:
            pass  # The catalog stays usable while storage is unavailable.

    def read_autostart(self):
        try:
            emit("autostart", enabled=autostart.enabled())
        except OSError:
            emit("autostart", enabled=None)

    def snapshot(self):
        emit(
            "state",
            mode=self.mode,
            paused=self.paused,
            loadPhase=self.load_phase if self.mode == "loading" else None,
            config=self.config,
            history=self.history,
            playable=list(self.clips),
            playing=self.playing,
            buffering=self.buffering,
            models=self.d.MODELS,
            catalog=self.catalog,
            appUpdate=self.app_updates.info(),
            message=self.message,
            started=self.started,
            byKey=getattr(self, "by_key", False),
            device=self.model.device if self.model else "",
        )

    def load_status(self, phase):
        diagnostics.log.info("Model phase=%s", phase)
        self.load_phase = phase
        self.snapshot()

    def load(self):
        self.mode, self.message = "loading", ""
        self.model = None
        diagnostics.log.info("Loading backend=%s proxy=%s", self.config["backend"], bool(self.config["proxy"]))
        self.load_status("checking")
        try:
            with network.model_network(self.config["proxy"]):
                self.model = self.d.engine.load_model(
                    self.config["backend"],
                    self.config["model_name"],
                    gpu={"auto": None, "cpu": False, "gpu": True}[self.config["compute"]],
                    status=self.load_status,
                    **({"speech_languages": self.config.get("speech_languages", [])}
                       if self.config.get("backend") == "tinyasr" and self.config.get("speech_language") == "auto" else {}),
                    **({"speech": self.config["speech_language"]} if self.config.get("speech_language") else {}),
                )
            if self.config["compute"] == "gpu" and self.model.device != "cuda":
                self.message = "fallback"
            self.mode = "ready"
            diagnostics.log.info("Model ready")
        except Exception as exc:
            diagnostics.failure("Model load", exc)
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
        proxy = network.normalize_proxy(cmd.get("proxy", self.config["proxy"]))
        compute = cmd.get("compute", "auto")
        if compute not in ("auto", "cpu", "gpu"):
            raise ValueError("Invalid compute device")
        if backend in ("sherpa", "tinyasr"):
            compute = "cpu"
        speech = cmd.get("speech")
        if speech is not None:
            speech = catalog.select_language(backend, name, speech)
        languages = cmd.get("speech_languages", [])
        if not isinstance(languages, list) or not all(isinstance(s, str) and s in catalog.NAMES for s in languages):
            raise ValueError("Invalid speech preferences")
        changed = (backend, name, compute, speech) != (
            self.config.get("backend"),
            self.config.get("model_name"),
            self.config["compute"],
            self.config.get("speech_language"),
        )
        if backend == "tinyasr" and speech == "auto":
            if len(catalog.tiny_plan(name, languages)) < 2:
                raise ValueError("Invalid automatic language selection")
            changed |= self.config.get("speech_languages") != languages
        self.end_test(discard=True)
        self.close_input()
        self.warm_failed = False
        self.config["pre_roll"] = bool(cmd.get("pre_roll", False))
        self.prepare_failed = False
        if proxy != self.config["proxy"]:
            self.updates.clear()
        self.config.update(proxy=proxy, compute=compute, microphone=cmd.get("microphone", ""))
        self.config.update(
            keys=keys,
            backend=backend,
            model_name=name,
            speech_language=speech,
            speech_languages=list(dict.fromkeys(languages)),
            keep=bool(cmd["keep"]),
            locale=cmd["locale"],
        )
        if self.native_input:
            self.poll_shortcut = self.native_input.polling_shortcut(keys)
            self.shortcut_down = False
        save(CONFIG_FILE, self.config)
        startup_error = False
        if isinstance(cmd.get("autostart"), bool):
            try:
                autostart.set_enabled(cmd["autostart"])
            except OSError:
                startup_error = True
        self.persist()
        self.paused = False
        self.held = True
        if changed or not self.model or cmd["model"] in self.refresh_models:
            self.load()
            if self.mode == "ready":
                self.refresh_models.discard(cmd["model"])
                if self.updates.get(cmd["model"], (None,))[0] == "updated":
                    self.updates[cmd["model"]] = ("current", None, time.monotonic())
        else:
            self.snapshot()
        if startup_error:
            self.message = "autostartFailed"
            self.snapshot()

    def request_update(self, model, install):
        if not self.paused or model not in self.d.MODELS:
            return
        backend, name, _ = self.d.MODELS[model]
        state, plan, checked = self.updates.get(model, ("", None, 0))
        if state in ("checking", "updating") or (
            not install and time.monotonic() - checked < 900 and state
        ):
            emit("modelUpdate", model=model, status=state)
            return
        if install and not plan:
            return
        state = "updating" if install else "checking"
        self.updates[model] = (state, plan, checked)
        emit("modelUpdate", model=model, status=state)

        proxy = self.config["proxy"]

        def run_update():
            try:
                with network.model_network(proxy):
                    if install:
                        model_updates.install(plan)
                        result = ("updated", None)
                    else:
                        available = model_updates.check(backend, name)
                        result = ("available" if available else "current", available)
            except Exception:
                # Offline checks should not interrupt dictation or discard a retry.
                result = ("failed", plan) if install else ("", None)
            self.update_results.put((model, proxy, *result))

        threading.Thread(target=run_update, daemon=True).start()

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
        if self.prepared is not None:
            self.prepared.close()
            self.prepared = None
        if self.stream is not None:
            self.stream.close()
            self.stream = None
        self.lead.clear()
        self.buffering = False
        self.tail_target = None

    def drain_tail(self, *, adaptive=False):
        # A processed input can still be delivering speech after key-up.
        # Extend only for recent activity, bounded even in continuous noise.
        with self.input_lock:
            # Confirmation on the Mac overlaps the existing audio tail.
            released = self.pending_release[1] if self.pending_release else len(self.blocks)
            peaks = sorted(self.recent_peaks)
        floor = peaks[len(peaks) // 10] if peaks else 0
        threshold = max(0.002, min(0.015, 3 * floor))
        target = released + TAIL_BLOCKS
        limit = released + MAX_TAIL_BLOCKS
        deadline = time.monotonic() + MAX_TAIL_BLOCKS / BLOCKS_PER_SECOND + 0.15
        while True:
            with self.input_lock:
                count = len(self.blocks)
                if count >= target:
                    if not adaptive or count >= limit:
                        return
                    quiet = 0
                    for peak in reversed(self.recent_peaks):
                        if peak >= threshold:
                            break
                        quiet += 1
                    if quiet >= QUIET_BLOCKS:
                        return
                    target = min(limit, count + QUIET_BLOCKS - quiet)
                self.tail_done.clear()
                self.tail_target = target
            remaining = deadline - time.monotonic()
            if remaining <= 0 or not self.tail_done.wait(timeout=remaining):
                return

    def create_input(self, microphone, *, buffering=False):
        if microphone and microphone not in self.devices:
            self.microphones()
            if microphone not in self.devices:
                raise ValueError("missingMic")
        device = self.devices.get(microphone)
        self.blocks = []
        self.recent_peaks.clear()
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
                if status and status.input_overflow:
                    self.input_overflows += 1
                self.blocks.append(block)
                level = float(self.d.np.max(self.d.np.abs(block)))
                self.recent_peaks.append(level)
                count = len(self.blocks)
                if self.tail_target is not None and count >= self.tail_target:
                    self.tail_done.set()
            # Report the first block immediately, then combine peaks per UI frame.
            peak = max(peak, level)
            if count % 3 == 1:
                self.levels.put(peak)
                peak = 0.0

        return sd.InputStream(
            device=device,
            samplerate=rate,
            channels=1,
            dtype="float32",
            blocksize=rate // BLOCKS_PER_SECOND,
            latency="low",
            callback=callback,
        )

    def open_input(self, microphone, *, buffering=False):
        stream = self.create_input(microphone, buffering=buffering)
        try:
            stream.start()
        except Exception:
            stream.close()
            raise
        self.stream = stream

    def prepare_input(self):
        # A stopped WASAPI stream negotiates the format but delivers no audio.
        # Leave the system default unresolved until the actual button press.
        microphone = self.config["microphone"]
        if not microphone or self.prepare_failed or self.prepared is not None:
            return
        try:
            if microphone not in self.devices:
                self.microphones()
            if self.devices.get(microphone) not in self.input_formats:
                self.prepare_failed = True
                return
            self.prepared = self.create_input(microphone)
        except Exception:
            # Optional optimization. Retry normally when the user presses Record.
            self.prepare_failed = True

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
        if self.app_updates.status == "preparing" or self.app_updates.helper:
            return
        self.stop_audio()
        self.by_key = hotkey
        self.pending_release = None
        self.notice_until = None
        self.input_overflows = 0
        self.detected = queue.SimpleQueue()
        self.next_detection = 2 * BLOCKS_PER_SECOND
        self.started = int(time.time() * 1000)
        if self.buffering and self.stream.active:
            with self.input_lock:
                self.blocks = list(self.lead)
                self.recent_peaks.clear()
                self.lead.clear()
                self.buffering = False
        elif self.prepared is not None:
            self.stream, self.prepared = self.prepared, None
            try:
                self.stream.start()
            except Exception:
                self.close_input()
                self.prepare_failed = True
                self.open_input(self.config["microphone"])
        else:
            self.close_input()
            self.open_input(self.config["microphone"])
        trigger = "button"
        if hotkey:
            trigger = "poll" if self.native_input and self.poll_shortcut else "hotkey"
        diagnostics.log.info("Take %d started backend=%s trigger=%s", self.started, self.config["backend"], trigger)
        self.mode, self.message = "recording", ""
        self.snapshot()

    def samples(self, blocks, rate):
        np = self.d.np
        audio = np.concatenate(blocks)
        if rate != FS:
            # Average native 48 kHz samples in groups of three before decimation.
            if rate % FS == 0:
                audio = audio.reshape(-1, rate // FS).mean(axis=1)
            else:
                audio = np.interp(
                    np.arange(round(len(audio) * FS / rate))
                    * rate
                    / FS,
                    np.arange(len(audio)),
                    audio,
                ).astype(np.float32)
        return audio

    def preview_language(self):
        if self.config.get("backend") != "tinyasr" or self.config.get("speech_language") != "auto":
            return
        while not self.detected.empty():
            code = self.detected.get_nowait()
            if code:
                emit("detected", code=code)
        if len(self.blocks) < self.next_detection or (self.detection and self.detection.is_alive()):
            return
        # A take owns its result queue. Late results never reach another take.
        self.next_detection = len(self.blocks) + BLOCKS_PER_SECOND
        blocks = self.blocks[-8 * BLOCKS_PER_SECOND:]
        results, rate, decoder = self.detected, self.rate, self.model.model

        def detect():
            results.put(decoder.detect(self.samples(blocks, rate)))

        self.detection = threading.Thread(target=detect, daemon=True)
        self.detection.start()

    def finish(self, cancel=False):
        # On macOS, the AppKit event loop captures the frontmost app on
        # entry to processing. The worker has no AppKit run loop.
        target = self.d.paste_target() if self.by_key and not self.native_input and not cancel else None
        if not cancel:
            self.mode = "processing"
            self.snapshot()
            self.drain_tail(adaptive=True)
        if self.config["pre_roll"] and not self.warm_failed and self.stream.active:
            with self.input_lock:
                self.tail_target = None
                self.buffering = True
                self.levels = queue.SimpleQueue()
        else:
            self.close_input()
        blocks, self.blocks = self.blocks, []
        self.pending_release = None
        diagnostics.log.info("Take %d captured blocks=%d overflows=%d cancelled=%s",
                             self.started, len(blocks), self.input_overflows, cancel)
        if not cancel:
            if len(blocks) < MIN_BLOCKS:
                self.message = "short"
            else:
                self.transcribe(self.samples(blocks, self.rate), target)
            if self.message in ("short", "silent"):
                self.notice_until = time.monotonic() + TAKE_NOTICE_SECONDS
        self.mode = "ready"
        self.snapshot()

    def transcribe(self, audio, target=None):
        text, removed = self.filters.check(self.model.recognize(audio))
        diagnostics.log.info("Take %d result characters=%d filtered=%d", self.started, len(text), len(removed))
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
        if not self.by_key:
            return
        if self.native_input:
            try:
                self.native_input.wait_for_release()
            except OSError:
                try:
                    self.d.copykitten.copy(text)
                    self.message = "pasteHeld"
                    emit("copied")
                except self.d.copykitten.CopykittenError:
                    self.message = "copyFailed"
            else:
                emit("paste", text=text.rstrip(" ") + " ")
            return
        try:
            self.d.safe_paste(text, target=target)
        except OSError:
            self.message = "pasteFailed"

    def command(self, cmd):
        action = cmd.get("action")
        if action == "appUpdate":
            if self.mode not in ("recording", "processing", "loading") and not self.testing:
                self.app_updates.action(cmd.get("operation"), self.config["proxy"])
            emit("appUpdate", update=self.app_updates.info())
            return
        if action == "shortcut" and self.native_input and not self.poll_shortcut:
            down = bool(cmd.get("down"))
            if self.paused or down == self.shortcut_down:
                return
            self.shortcut_down = down
            if down and self.mode == "ready":
                self.start(True)
            elif not down and self.mode == "recording" and self.by_key:
                self.finish()
            return
        if action == "hide":
            self.end_test(discard=True)
            self.paused = False
            if self.native_input:
                self.snapshot()
            if self.mode == "recording" and not self.by_key:
                self.finish()
        elif action == "sync":
            self.snapshot()
        elif action == "pause":
            if self.mode == "recording":
                return
            self.held = True
            self.paused = bool(cmd.get("value"))
            if self.native_input:
                self.shortcut_down = False
                self.snapshot()
            if self.paused:
                self.read_autostart()
                threading.Thread(target=self.read_resources, daemon=True).start()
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
        elif action in ("checkModel", "updateModel"):
            self.request_update(cmd.get("model"), action == "updateModel")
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

    def polled_mac_shortcut(self):
        down = self.native_input.combo_pressed(self.config["keys"])
        if self.mode != "recording" or not self.by_key:
            return down
        if down:
            if self.pending_release:
                diagnostics.log.info("Take %d ignored transient key release", self.started)
                self.pending_release = None
            return True
        now = time.monotonic()
        if self.pending_release is None:
            self.pending_release = (now, len(self.blocks))
        return now - self.pending_release[0] < MAC_RELEASE_GRACE

    def tick(self):
        if self.notice_until is not None and time.monotonic() >= self.notice_until:
            self.notice_until = None
            if self.message in ("silent", "short"):
                self.message = ""
                self.snapshot()
        self.app_updates.poll(self.config["proxy"],
                              self.testing or self.mode in ("recording", "processing", "loading"), emit)
        while not self.update_results.empty():
            model, proxy, status, plan = self.update_results.get_nowait()
            if proxy != self.config["proxy"] and status != "updated":
                continue
            self.updates[model] = (status, plan, time.monotonic())
            if status == "updated":
                self.refresh_models.add(model)
            emit("modelUpdate", model=model, status=status)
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
        if self.native_input:
            pressed = self.polled_mac_shortcut() if self.poll_shortcut else self.shortcut_down
        else:
            pressed = self.d.is_combo_pressed(self.config)
        if self.mode == "recording":
            while not self.levels.empty():
                emit("level", peak=self.levels.get_nowait())
            if (self.by_key and not pressed) or len(self.blocks) >= MAX_BLOCKS:
                self.finish()
            else:
                self.preview_language()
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
        elif not self.config["pre_roll"] and not self.playing and self.stream is None:
            self.prepare_input()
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
                diagnostics.failure("Studio command", exc)
                self.close_input()
                self.blocks = []
                self.mode = "ready" if self.model else "error"
                self.message = str(exc)
                self.snapshot()
                time.sleep(0.25)
