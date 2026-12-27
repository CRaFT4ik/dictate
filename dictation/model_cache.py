"""Find installed model files before allowing any network-backed resolution."""

import os
import re
import sys
from pathlib import Path

from .settings import DICTATE_HOME, ROOT

GIGAAM_FILES = (
    "pytorch_model.bin",
    "config.json",
    "modeling_gigaam.py",
    "tokenizer.model",
)
WHISPER_FILES = ("model.bin", "config.json", "tokenizer.json")


def selected_version(directory, key):
    """Only use a completed revision explicitly selected in Dictate."""
    try:
        version = (directory / (".dictate-" + key)).read_text(encoding="ascii").strip()
    except (OSError, UnicodeError):
        return None
    return version if re.fullmatch(r"[a-f0-9]{40}|[a-f0-9]{64}", version) else None


def select_version(directory, key, revision):
    marker = directory / (".dictate-" + key)
    tmp = marker.with_suffix(".tmp")
    tmp.write_text(revision, encoding="ascii")
    tmp.replace(marker)


def model_dirs():
    home = Path.home()
    if sys.platform == "win32":
        data = Path(os.getenv("LOCALAPPDATA") or home / "AppData/Local") / "Dictate"
    elif sys.platform == "darwin":
        data = home / "Library/Application Support/Dictate"
    else:
        data = Path(os.getenv("XDG_DATA_HOME") or home / ".local/share") / "dictate"
    paths = []
    if os.getenv("DICTATE_MODELS"):
        paths.append(Path(os.environ["DICTATE_MODELS"]).expanduser())
    if os.getenv("DICTATE_HOME"):
        paths.append(DICTATE_HOME / "models")
    paths.extend([data / "models", ROOT / "models"])
    return list(dict.fromkeys(paths))


def hub_dirs():
    from huggingface_hub.constants import HF_HUB_CACHE

    standard = (
        Path(os.getenv("XDG_CACHE_HOME") or Path.home() / ".cache") / "huggingface/hub"
    )
    paths = [root / "hub" for root in model_dirs()]
    # Honour an explicit hub location, including the original Unix user cache.
    if any(
        os.getenv(key) for key in ("HF_HOME", "HF_HUB_CACHE", "HUGGINGFACE_HUB_CACHE")
    ):
        paths.insert(1 if os.getenv("DICTATE_MODELS") else 0, Path(HF_HUB_CACHE))
    else:
        paths.append(Path(HF_HUB_CACHE))
    return list(dict.fromkeys([*paths, standard]))


def _present(path):
    return path.is_file() and path.stat().st_size > 0


def _resolve(fetch, required, status, key):
    from huggingface_hub.constants import HF_HUB_OFFLINE
    from huggingface_hub.errors import LocalEntryNotFoundError

    caches = hub_dirs()
    partial = None
    for cache in caches:
        if not cache.is_dir():
            continue
        try:
            path = Path(fetch(cache_dir=str(cache), local_files_only=True))
        except LocalEntryNotFoundError:
            continue
        revision = selected_version(path.parent.parent, key)
        if revision:
            selected = path.parent / revision
            if all(_present(selected / name) for name in required):
                return str(selected)
        if all(_present(path / name) for name in required):
            return str(path)
        if partial is None or _present(path / required[0]):
            partial = (cache, path)

    # Repair the same revision in place rather than downloading a newer set
    # of weights just because a small file such as the tokenizer is missing.
    cache, revision = caches[0], None
    if partial:
        cache, path = partial
        revision = path.name
    if status is None:
        return None
    if HF_HUB_OFFLINE:
        raise FileNotFoundError(
            "Model files missing from the local cache (HF_HUB_OFFLINE)"
        )
    status("downloading")
    path = Path(fetch(cache_dir=str(cache), local_files_only=False, revision=revision))
    missing = [name for name in required if not _present(path / name)]
    if missing:
        raise FileNotFoundError(f"Incomplete model in {path}: {', '.join(missing)}")
    return str(path)


def gigaam(revision, status):
    from huggingface_hub import snapshot_download

    def fetch(**kwargs):
        ref = kwargs.pop("revision", None) or revision
        return snapshot_download(
            "ai-sage/GigaAM-v3",
            revision=ref,
            allow_patterns=list(GIGAAM_FILES),
            **kwargs,
        )

    return _resolve(fetch, GIGAAM_FILES, status, "gigaam-" + revision.replace("/", "-"))


def whisper(name, status):
    from faster_whisper.utils import download_model

    if Path(name).is_dir():
        return name

    def fetch(**kwargs):
        return download_model(name, **kwargs)

    return _resolve(fetch, WHISPER_FILES, status, "whisper")
