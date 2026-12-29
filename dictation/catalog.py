"""Stable model keys, independent of display language and speech preferences."""
from .settings import LANGUAGE
from .speech_packs import PACKS, LID, VAD, WHISPER, NAMES, SEARCH

MULTILINGUAL = ("ru", "en", "kk", "ky", "uz", "be", "fr", "es", "ba", "ka", "hy",
                "ro", "tk", "az", "tg", "de", "it", "nl", "pl", "pt", "tt")
MODELS = {
    "1": ("sherpa", "gigaam-v3-e2e", "GigaAM v3 (ONNX)"),
    "2": ("gigaam", "e2e_rnnt", "GigaAM v3 (PyTorch)"),
    "3": ("whisper", "large-v3-turbo", "Whisper large-v3-turbo"),
    "4": ("multilingual", "multilingual-v2", "GigaAM Multilingual v2"),
}
for pack in PACKS:
    MODELS["tiny-" + pack] = ("tinyasr", pack, "TinyASR · " + pack.upper())
BACKENDS = tuple(dict.fromkeys(m[0] for m in MODELS.values()))


def languages(backend, name):
    if backend == "tinyasr":
        return PACKS[name][4]
    if backend == "multilingual":
        return MULTILINGUAL
    if backend == "whisper":
        return WHISPER
    return ("ru",)


def select_language(backend, name, requested):
    codes = languages(backend, name)
    if requested == "auto" and backend in ("whisper", "multilingual", "tinyasr"):
        return requested
    if requested in codes:
        return requested
    if requested is not None:
        raise ValueError(f"{backend} does not support {requested}")
    if backend == "multilingual" or (backend == "whisper" and not LANGUAGE):
        return "auto"
    return LANGUAGE if LANGUAGE in codes else codes[0]


def tiny_plan(pack, preferences):
    """Match the selected pack first, then reuse packs in catalog order."""
    routes = {code: pack for code in preferences if code in PACKS[pack][4]}
    if not routes:
        return {}
    for code in preferences:
        if code not in routes:
            owner = next((name for name, spec in PACKS.items() if code in spec[4]), None)
            if owner:
                routes[code] = owner
    return routes


def describe(models):
    result = {}
    for key, (backend, name, _) in models.items():
        size = {"sherpa": 326322304, "gigaam": 449234505, "whisper": 1621665983,
                "multilingual": 1580406688}.get(backend)
        disk = size
        if backend == "tinyasr":
            size = PACKS[name][0] + VAD[0]
            disk = PACKS[name][1] + VAD[1]
        reserve = {"tinyasr": 192 * 1024**2, "multilingual": 5 * 1024**3}.get(backend)
        result[key] = dict(codes=languages(backend, name), size=size, disk=disk, reserve=reserve,
                           auto=backend in ("whisper", "multilingual"))
    return dict(models=result, detector=LID[:2], vad=VAD[:2], names=NAMES, search=SEARCH, default=LANGUAGE or "auto")


def available_memory():
    """OS estimate, not physical RAM or a guarantee of inference speed."""
    import ctypes
    from pathlib import Path
    import re
    import subprocess
    import sys

    try:
        if sys.platform == "win32":
            class Status(ctypes.Structure):
                _fields_ = [("length", ctypes.c_uint32), ("load", ctypes.c_uint32),
                            ("total", ctypes.c_uint64), ("available", ctypes.c_uint64),
                            ("other", ctypes.c_uint64 * 5)]

            status = Status()
            status.length = ctypes.sizeof(status)
            return status.available if ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(status)) else None
        if sys.platform == "darwin":
            stats = subprocess.check_output(["/usr/bin/vm_stat"], timeout=2, text=True)
            page = int(re.search(r"page size of (\d+)", stats)[1])
            return sum(map(int, re.findall(r"Pages (?:free|inactive):\s+(\d+)", stats))) * page
        stats = Path("/proc/meminfo").read_text()
        return int(re.search(r"MemAvailable:\s+(\d+)", stats)[1]) * 1024
    except (OSError, ValueError, TypeError, subprocess.SubprocessError):
        return None


def resources():
    """Only stat files here. Verification belongs to the loader, off the UI path."""
    import shutil
    from . import engine, model_cache, multilingual

    roots = model_cache.model_dirs()
    location = next(p for p in (roots[0], *roots[0].parents) if p.is_dir())
    try:
        free = shutil.disk_usage(location).free
    except OSError:
        free = None

    def present(name, size):
        for root in roots:
            try:
                if (root / "tinyasr" / name).stat().st_size == size:
                    return True
            except OSError:
                continue
        return False

    cached = []
    if present("silero_vad.onnx", VAD[1]):
        cached = ["tiny-" + name for name, pack in PACKS.items() if present(name + ".tzf", pack[1])]
    if engine.installed_sherpa():
        cached.append("1")
    try:
        hubs = model_cache.hub_dirs()
    except ImportError:
        hubs = [root / "hub" for root in roots]
    for key, repo, files in (
        ("2", "ai-sage--GigaAM-v3", model_cache.GIGAAM_FILES),
        ("3", "mobiuslabsgmbh--faster-whisper-large-v3-turbo", model_cache.WHISPER_FILES),
        ("4", "ai-sage--GigaAM-Multilingual-v2", multilingual.FILES),
    ):
        for hub in hubs:
            snapshots = hub / ("models--" + repo) / "snapshots"
            folders = [snapshots / multilingual.REVISION] if key == "4" else snapshots.glob("*")
            if any(all((folder / f).is_file() for f in files) for folder in folders):
                cached.append(key)
                break
    return dict(ram=available_memory(), free=free, cached=cached, detector=present("tinylid.bin", LID[1]))
