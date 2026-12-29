import gzip
from hashlib import sha256
from pathlib import Path
import runpy

import pytest

from dictation import catalog, engine, tinyasr


def test_mobile_and_desktop_use_the_same_verified_packs():
    root = Path(__file__).resolve().parents[1]
    generate = runpy.run_path(str(root / "native/catalog.py"))["generate"]
    for path, content in generate():
        assert path.read_text(encoding="utf-8") == content, "Run python native/catalog.py"
    assert runpy.run_path(str(root / "native/build.py"))["REV"] == tinyasr.REVISION
    models = catalog.describe(catalog.MODELS)["models"]
    assert len(models["4"]["codes"]) == 21
    assert models["1"]["codes"] == ("ru",)
    for info in models.values():
        assert set(info["codes"]) <= catalog.NAMES.keys()
    for pack, (size, disk, _, _, codes) in catalog.PACKS.items():
        info = models["tiny-" + pack]
        assert info["disk"] == disk + catalog.VAD[1]
        assert info["size"] == size + catalog.VAD[0]
        for code in codes:
            assert catalog.select_language("tinyasr", pack, code) == code
    with pytest.raises(ValueError):
        catalog.select_language("tinyasr", "tt-ba", "ru")
    assert catalog.select_language("tinyasr", "en-ru-uk", "auto") == "auto"


def test_auto_uses_only_selected_languages_and_reuses_the_selected_pack():
    plan = catalog.tiny_plan("en-ru-uk", ["tt", "ru", "en", "unknown", "ru"])
    assert list(plan.items()) == [("ru", "en-ru-uk"), ("en", "en-ru-uk"), ("tt", "tt-ba")]
    assert not catalog.tiny_plan("en-ru-uk", ["tt", "ba"])
    with pytest.raises(ValueError):
        tinyasr.TinyASR("en-ru-uk/auto", pytest.fail, ["ru"])


def test_tiny_pack_is_reusable_offline_and_bad_download_cannot_replace_it(tmp_path, monkeypatch):
    raw = b"speech model"
    data = gzip.compress(raw)
    spec = len(data), len(raw), sha256(data).hexdigest(), sha256(raw).hexdigest()
    monkeypatch.setattr(tinyasr.model_cache, "model_dirs", lambda: [tmp_path])
    calls = []

    def download(url, target, size, digest):
        assert tinyasr.REVISION in url
        assert (size, digest) == (spec[0], spec[2])
        calls.append(url)
        Path(target).write_bytes(data)

    monkeypatch.setattr(engine, "_download_verified", download)
    installed = tinyasr._file("en-ru-uk.tzf", spec, lambda _: None)
    assert tinyasr._file(installed.name, spec, pytest.fail) == installed
    assert len(calls) == 1
    with pytest.raises(ValueError, match="Corrupt"):
        tinyasr._file(installed.name, (*spec[:3], "0" * 64), lambda _: None)
    assert installed.read_bytes() == raw
    assert list(installed.parent.iterdir()) == [installed]
