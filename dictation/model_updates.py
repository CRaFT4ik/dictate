"""Metadata checks and explicit, revision-pinned model updates."""

import hashlib
import json
import os
import re
import shutil
from dataclasses import dataclass
from pathlib import Path

from . import engine, model_cache, network


@dataclass(frozen=True)
class Update:
    directory: Path
    revision: str
    files: dict
    repo: str = ""
    key: str = "sherpa"


def _metadata(url):
    with network.open_url(url, timeout=6) as response:
        return json.load(response)


def _matches(path, size, digest):
    if not path.is_file() or path.stat().st_size != size:
        return False
    # Git tracks small files by blob ID and LFS weights by SHA-256.
    h = hashlib.sha256() if len(digest) == 64 else hashlib.sha1(usedforsecurity=False)
    if len(digest) == 40:
        h.update(f"blob {size}\0".encode())
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest() == digest


def check(backend, name):
    if backend in ("tinyasr", "multilingual"):
        # The catalog and decoder are versioned together with the application.
        return None
    if os.getenv("HF_HUB_OFFLINE", "").upper() in ("1", "TRUE", "YES", "ON"):
        return None
    if backend == "sherpa":
        directory = engine.installed_sherpa()
        if not directory:
            return None
        data = _metadata(
            "https://api.github.com/repos/amidexe/govorun-lite/releases/tags/model-gigaam-v3"
        )
        assets = {a["name"]: a for a in data["assets"]}
        files = {}
        for filename in engine.SHERPA_FILES:
            asset = assets[filename]
            digest = asset["digest"].removeprefix("sha256:")
            if not re.fullmatch("[0-9a-f]{64}", digest):
                raise ValueError("Missing release checksum")
            files[filename] = (asset["size"], digest)
        stamp = " ".join(digest for _, digest in files.values())
        if (directory / ".verified").read_text(encoding="ascii").strip() == stamp:
            return None
        return Update(directory, hashlib.sha256(stamp.encode()).hexdigest(), files)

    if backend == "gigaam":
        repo, ref = "ai-sage/GigaAM-v3", name
        local = model_cache.gigaam(name, None)
        required = model_cache.GIGAAM_FILES
        key = "gigaam-" + ref
    elif backend == "whisper" and name == "large-v3-turbo":
        repo, ref = "mobiuslabsgmbh/faster-whisper-large-v3-turbo", "main"
        local = model_cache.whisper(name, None)
        required = (
            *model_cache.WHISPER_FILES,
            "preprocessor_config.json",
            "vocabulary.json",
        )
        key = "whisper"
    else:
        return None
    if not local:
        return None
    directory = Path(local)
    data = _metadata(
        f"https://huggingface.co/api/models/{repo}/revision/{ref}?blobs=true"
    )
    revision = data["sha"]
    if not re.fullmatch("[0-9a-f]{40}", revision):
        raise ValueError("Invalid model revision")
    if directory.name == revision:
        return None
    siblings = {s["rfilename"]: s for s in data["siblings"]}
    files = {}
    for filename in required:
        entry = siblings[filename]
        digest = entry["lfs"]["sha256"] if entry.get("lfs") else entry["blobId"]
        files[filename] = (entry["size"], digest)
    # Don't prompt on README-only changes.
    if all(_matches(directory / n, *spec) for n, spec in files.items()):
        return None
    return Update(directory, revision, files, repo, key)


def install(plan):
    """Keep the previous version usable until every new file is verified."""
    if plan.repo:
        from huggingface_hub import snapshot_download

        root = plan.directory.parent.parent
        new = Path(
            snapshot_download(
                plan.repo,
                revision=plan.revision,
                cache_dir=str(root.parent),
                allow_patterns=list(plan.files),
            )
        )
        if new.parent != plan.directory.parent or new.name != plan.revision:
            raise ValueError("Unexpected model cache location")
        for name, spec in plan.files.items():
            if not _matches(new / name, *spec):
                raise ValueError(f"Checksum mismatch: {name}")
    else:
        root = plan.directory
        if root.parent.name == "versions":
            root = root.parent.parent
        new = root / "versions" / plan.revision
        new.mkdir(parents=True, exist_ok=True)
        for name, spec in plan.files.items():
            dst, src = new / name, plan.directory / name
            if _matches(dst, *spec):
                continue
            if _matches(src, *spec):
                if dst.exists():
                    dst.unlink()
                try:
                    os.link(src, dst)
                except OSError:
                    shutil.copyfile(src, dst)
            else:
                engine._download_verified(
                    f"{engine.SHERPA_BASE_URL}/{name}", str(dst), *spec
                )
        stamp = " ".join(digest for _, digest in plan.files.values())
        (new / ".verified").write_text(stamp, encoding="ascii")
    model_cache.select_version(root, plan.key, plan.revision)
