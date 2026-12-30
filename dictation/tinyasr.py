"""On-device TinyASR. A language is a decoder selection, not another download."""
import ctypes as c
import gzip
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import weakref
from threading import Lock
from typing import NamedTuple

from .catalog import tiny_plan

from . import model_cache
from .speech_packs import PACKS, REVISION, VAD, LID


def _library():
    name = {"darwin": "libdictate_asr.dylib", "win32": "dictate_asr.dll"}.get(sys.platform, "libdictate_asr.so")
    path = Path(__file__).with_name(name)
    if not path.is_file():
        build = path.parents[1] / "native/build.py"
        if not build.exists():
            raise FileNotFoundError(path)
        subprocess.run([sys.executable, build, "desktop"], check=True)
    lib = c.CDLL(str(path))
    lib.dictate_open.argtypes = [c.c_char_p] * 3
    lib.dictate_open.restype = c.c_void_p
    lib.dictate_add_language.argtypes = [c.c_void_p] + [c.c_char_p] * 3
    lib.dictate_close.argtypes = [c.c_void_p]
    lib.dictate_close.restype = None
    lib.dictate_decode.argtypes = [c.c_void_p, c.c_void_p, c.c_size_t]
    lib.dictate_detect.argtypes = lib.dictate_decode.argtypes
    lib.dictate_decode.restype = c.c_char_p
    return lib


def _file(name, spec, status):
    from .engine import _download_verified
    size, disk, digest, raw_digest = spec[:4]
    paths = [root / "tinyasr" / name for root in model_cache.model_dirs()]
    for path in paths:
        if path.is_file() and path.stat().st_size == disk:
            with path.open("rb") as stream:
                h = hashlib.sha256()
                for block in iter(lambda: stream.read(1024 * 1024), b""):
                    h.update(block)
            if h.hexdigest() == raw_digest:
                return path
    status("downloading")
    path = paths[0]
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=path.parent) as stage:
        archive = Path(stage) / (name + ".gz")
        url = f"https://raw.githubusercontent.com/dkaraush/tinyasr/{REVISION}/models/{name}.gz"
        _download_verified(url, str(archive), size, digest)
        target = Path(stage) / name
        with gzip.open(archive, "rb") as src, target.open("wb") as out:
            h = hashlib.sha256()
            while block := src.read(1024 * 1024):
                if out.tell() + len(block) > disk:
                    raise ValueError(f"Oversized {name}")
                h.update(block)
                out.write(block)
        if target.stat().st_size != disk or h.hexdigest() != raw_digest:
            raise ValueError(f"Corrupt {name}")
        os.replace(target, path)
    return path


class _Transcript(NamedTuple):
    text: str
    tokens: list[str]
    timestamps: list[float]


class TinyASR:
    def __init__(self, selection, status, preferences=()):
        pack, language = selection.split("/", 1)
        routes = {}
        if language == "auto":
            routes = tiny_plan(pack, preferences)
            if len(routes) < 2:
                raise ValueError("Select at least two TinyASR languages")
            language = next(iter(routes))
        self.languages = list(routes)
        self.lock = Lock()
        if pack not in PACKS or language not in PACKS[pack][4]:
            raise ValueError("Invalid TinyASR language or pack")
        self.lib = _library()
        asr = _file(pack + ".tzf", PACKS[pack], status)
        vad = _file("silero_vad.onnx", VAD, status)
        paths = {pack: asr}
        if routes:
            detector = _file("tinylid.bin", LID, status)
            for name in dict.fromkeys(routes.values()):
                if name != pack:
                    paths[name] = _file(name + ".tzf", PACKS[name], status)
        status("local")
        self.handle = self.lib.dictate_open(str(asr).encode(), str(vad).encode(), language.encode())
        if not self.handle:
            raise RuntimeError(f"TinyASR failed to load {selection}")
        self.close = weakref.finalize(self, self.lib.dictate_close, self.handle)

        for code, name in routes.items():
            if code != language and not self.lib.dictate_add_language(
                self.handle, str(detector).encode(), str(paths[name]).encode(), code.encode()
            ):
                self.close()
                raise RuntimeError(f"TinyASR failed to configure {code}")

    def detect(self, audio):
        import numpy as np
        samples = np.ascontiguousarray(audio, dtype=np.float32)
        with self.lock:
            index = self.lib.dictate_detect(self.handle, samples.ctypes.data, samples.size)
        return self.languages[index] if 0 <= index < len(self.languages) else None

    def recognize(self, audio):
        import numpy as np
        samples = np.ascontiguousarray(audio, dtype=np.float32)
        if not samples.size:
            return ""
        from .quiet_speech import recognize
        return recognize(samples, self._decode)

    def _decode(self, samples):
        with self.lock:
            result = self.lib.dictate_decode(self.handle, samples.ctypes.data, samples.size)
        if result is None:
            raise RuntimeError("TinyASR decoding failed")
        tokens, timestamps = [], []
        for row in result.decode().splitlines():
            stamp, token = row.split("\t", 1)
            timestamps.append(float(stamp))
            tokens.append(token)
        return _Transcript("".join(tokens).strip(), tokens, timestamps)
