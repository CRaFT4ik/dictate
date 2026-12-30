# Copyright (c) 2026 Eldar Timraleev
"""Backend installation, device selection and inference. No desktop imports."""

import os
import platform
import shutil
import subprocess
import sys
from dataclasses import dataclass

from . import model_cache
from .dependencies import ensure_deps
from .i18n import t
from .settings import FS, LANGUAGE

WHISPER_DEPS = [
    ("faster_whisper", "faster-whisper"),
]

# The light path: GigaAM v3 e2e RNN-T exported to ONNX and run by
# sherpa-onnx. Same weights and the same punctuation-aware head as the PyTorch
# backend — measured character-identical output on the test sample — but 417 MB of
# RAM instead of 2 GB, a 0.6s load instead of 7.6s, and no PyTorch at all, which
# takes the install from 1.8 GB down to about 350 MB.
#
# The export is the one the Android app Govorun (github.com/amidexe/govorun-lite)
# ships, republished from salute-developers/GigaAM (MIT). sherpa-onnx is Apache-2.0.
SHERPA_DEPS = [
    ("sherpa_onnx", "sherpa-onnx"),
]

SHERPA_BASE_URL = ("https://github.com/amidexe/govorun-lite/releases/download/"
                   "model-gigaam-v3")
# name -> (size in bytes, sha256). Pinned: a release tag is immutable in practice,
# and these are weights fetched over the network.
SHERPA_FILES = {
    "gigaam_v3_e2e_rnnt_encoder_int8.onnx": (
        318995997, "2cac62d0c270bd128f898f2be1a2d34780d524a6e9483888ebac7b00f97410f1"),
    "gigaam_v3_e2e_rnnt_decoder.onnx": (
        4600058, "781971998e6a355d6a714f6932a30eab295e7ba0d14fd7e0f78c83b87e811860"),
    "gigaam_v3_e2e_rnnt_joint.onnx": (
        2712896, "602ff7017a93311aad34df1437c8d7f49911353c13d6eae7a6ee7b041339465c"),
    "gigaam_v3_e2e_rnnt_tokens.txt": (
        13353, "7ddf22514c42c531358182c81446a8159771e9921019f09ae743ea622d40221d"),
}
SHERPA_FEATURE_DIM = 64      # GigaAM uses 64 mel bins; sherpa defaults to 80

# ctranslate2 loads cuBLAS/cuDNN at runtime but does not depend on them,
# so on an NVIDIA machine they have to be pulled in explicitly.
WHISPER_CUDA_DEPS = [
    ("nvidia.cublas", "nvidia-cublas-cu12"),
    ("nvidia.cudnn",  "nvidia-cudnn-cu12>=9,<10"),
]

# On Windows the PyPI wheels are the CPU build, which is what GigaAM gets by
# default — the CUDA build costs ~4 GB of disk to save 0.37s per utterance. `--gpu`
# switches to the CUDA index.
GIGAAM_TORCH_DEPS = [
    ("torch",     "torch"),
    ("torchaudio", "torchaudio"),
]
TORCH_CUDA_INDEX = "https://download.pytorch.org/whl/cu126"

GIGAAM_DEPS = [
    # Upper bound added: transformers 5.x builds models on the meta device,
    # and GigaAM's remote code allocates real tensors in __init__, so loading dies
    # with "Tensor on device cpu is not on the expected device meta!".
    ("transformers",   "transformers>=4.57.1,<5"),
    ("pyannote.audio", "pyannote-audio"),
    ("sentencepiece",  "sentencepiece"),
    ("omegaconf",      "omegaconf"),
    ("hydra",          "hydra-core"),
]


def has_nvidia_gpu():
    """True if an NVIDIA driver is present. Cheap, no CUDA toolkit required."""
    if os.environ.get("DICTATE_FORCE_CPU"):
        return False
    exe = shutil.which("nvidia-smi")
    if exe is None and os.name == "nt":
        candidate = os.path.join(
            os.environ.get("SystemRoot", r"C:\Windows"), "System32", "nvidia-smi.exe")
        exe = candidate if os.path.exists(candidate) else None
    if exe is None:
        return False
    try:
        out = subprocess.run(
            [exe, "--query-gpu=name", "--format=csv,noheader"],
            capture_output=True, text=True, timeout=15,
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
        return out.returncode == 0 and bool(out.stdout.strip())
    except Exception:
        return False


def _enable_nvidia_dlls():
    """Put pip-installed cuBLAS/cuDNN DLLs where ctranslate2 can find them."""
    if not hasattr(os, "add_dll_directory"):
        return
    try:
        import nvidia
    except ImportError:
        return
    for root in nvidia.__path__:
        for sub in ("cublas", "cudnn", "cuda_runtime"):
            binpath = os.path.join(root, sub, "bin")
            if os.path.isdir(binpath):
                try:
                    os.add_dll_directory(binpath)
                except OSError:
                    pass
                os.environ["PATH"] = binpath + os.pathsep + os.environ.get("PATH", "")


def _downgrade_transformers_v5():
    """_ensure_deps only installs what is missing, so an already-present
    transformers 5.x would slip past the pin in GIGAAM_DEPS."""
    try:
        import transformers
    except ImportError:
        return
    if int(transformers.__version__.split(".")[0]) < 5:
        return
    print(t("tf_incompatible", ver=transformers.__version__))
    subprocess.check_call([
        sys.executable, "-m", "pip", "install",
        "--disable-pip-version-check", "--no-warn-script-location",
        "transformers>=4.57.1,<5",
    ])
    print(t("tf_downgraded"))
    sys.exit(0)


def _sherpa_model_ready(directory):
    """All four files present at the right size, and verified at least once."""
    stamp = os.path.join(directory, ".verified")
    if not os.path.exists(stamp):
        return False
    try:
        with open(stamp, encoding="ascii") as f:
            if f.read().strip() != _sherpa_expected_stamp():
                return False
    except OSError:
        return False
    for name, (size, _) in SHERPA_FILES.items():
        path = os.path.join(directory, name)
        if not os.path.exists(path) or os.path.getsize(path) != size:
            return False
    return True


def _sherpa_expected_stamp():
    return " ".join(sha for _, sha in SHERPA_FILES.values())


def _download_verified(url, dst, size, sha):
    """Download with progress, check the hash, then move into place."""
    import hashlib
    from .network import open_url

    tmp = dst + ".part"
    digest = hashlib.sha256()
    label = os.path.basename(dst)
    got = 0
    with open_url(url, timeout=60) as resp, open(tmp, "wb") as out:
        total = int(resp.headers.get("Content-Length") or size or 0)
        while True:
            chunk = resp.read(1 << 20)
            if not chunk:
                break
            out.write(chunk)
            digest.update(chunk)
            got += len(chunk)
            if total:
                print(f"\r    {label}  {got * 100 // total}%   ", end="", flush=True)
    print(f"\r    {label}  100%   ")

    if digest.hexdigest() != sha:
        os.remove(tmp)
        raise RuntimeError(f"checksum mismatch for {label}")
    os.replace(tmp, dst)


def installed_sherpa():
    for root in model_cache.model_dirs():
        directory = root / "gigaam-v3-sherpa"
        revision = model_cache.selected_version(directory, "sherpa")
        if revision:
            selected = directory / "versions" / revision
            if (selected / ".verified").is_file() and all(
                (selected / name).is_file() for name in SHERPA_FILES
            ):
                return selected
        if _sherpa_model_ready(directory):
            return directory
    return None


def _ensure_sherpa_model(status):
    """Fetch the ONNX model on first use. ~326 MB, no huggingface_hub needed."""
    import hashlib
    installed = installed_sherpa()
    if installed:
        return installed
    dirs = [root / "gigaam-v3-sherpa" for root in model_cache.model_dirs()]
    # Prefer the directory with the most reusable data after an interrupted install.
    def available(directory):
        return sum(size for name, (size, _) in SHERPA_FILES.items()
                   if (directory / name).is_file() and (directory / name).stat().st_size == size)

    directory = max(dirs, key=available)
    directory.mkdir(parents=True, exist_ok=True)
    missing = []
    for name, (size, sha) in SHERPA_FILES.items():
        path = directory / name
        if path.is_file() and path.stat().st_size == size:
            digest = hashlib.sha256()
            with path.open("rb") as f:
                for block in iter(lambda: f.read(1 << 20), b""):
                    digest.update(block)
            if digest.hexdigest() == sha:
                continue
        missing.append(name)
    if missing:
        status("downloading")
        print(t("sherpa_downloading", mb=sum(SHERPA_FILES[n][0] for n in missing) / 2**20))
        for name in missing:
            _download_verified(f"{SHERPA_BASE_URL}/{name}", str(directory / name), *SHERPA_FILES[name])
    (directory / ".verified").write_text(_sherpa_expected_stamp(), encoding="ascii")
    return directory


def _sherpa_threads():
    """Leave a core for the rest of the machine; more than 4 buys little."""
    return max(1, min(4, (os.cpu_count() or 2)))


def _load_sherpa(directory, device):
    import sherpa_onnx
    threads = _sherpa_threads()
    print(t("loading_sherpa", threads=threads))
    return sherpa_onnx.OfflineRecognizer.from_transducer(
        encoder=os.path.join(directory, "gigaam_v3_e2e_rnnt_encoder_int8.onnx"),
        decoder=os.path.join(directory, "gigaam_v3_e2e_rnnt_decoder.onnx"),
        joiner=os.path.join(directory, "gigaam_v3_e2e_rnnt_joint.onnx"),
        tokens=os.path.join(directory, "gigaam_v3_e2e_rnnt_tokens.txt"),
        num_threads=threads,
        sample_rate=FS,
        feature_dim=SHERPA_FEATURE_DIM,
        decoding_method="greedy_search",
        model_type="nemo_transducer",
    )


def _load_gigaam(model_name, device):
    import torch
    from transformers import AutoModel
    print(t("loading_gigaam", name=model_name, device=device))
    m = AutoModel.from_pretrained(
        model_name,
        local_files_only=True,
        trust_remote_code=True,
    )
    if device == "cuda":
        if not torch.cuda.is_available():
            raise RuntimeError("torch was built without CUDA support")
        m = m.cuda()
    m.eval()
    return m


def _load_whisper(model_name, device):
    from faster_whisper import WhisperModel
    compute_type = "float16" if device == "cuda" else "int8"   # float16 is GPU-only
    print(t("loading_whisper", name=model_name, device=device, ct=compute_type))
    return WhisperModel(model_name, device=device, compute_type=compute_type, local_files_only=True)


def _gpu_for(backend, gpu):
    """Whisper is unusable on a CPU — ~1.4x realtime, i.e. 10s of waiting for
    a 15s phrase — so it takes the GPU whenever one exists. GigaAM hits ~23x
    realtime on a CPU, so it only uses the GPU when asked: the CUDA build of torch
    costs ~4 GB of disk to shave 0.37s off an utterance. The sherpa backend is
    CPU-only here and needs no GPU to be fast."""
    if backend in ("sherpa", "tinyasr") or gpu is False or not has_nvidia_gpu():
        return False
    return backend == "whisper" or bool(gpu)


def _ensure_torch_flavor(want_cuda):
    """Install torch, and replace a CPU build if --gpu asked for CUDA."""
    if sys.platform == "darwin" and platform.machine() == "arm64" and not want_cuda:
        # Keep the audio extension and torch on matching macOS 13+ wheels.
        ensure_deps([(name, name + "==2.9.1") for name, _ in GIGAAM_TORCH_DEPS],
                    "PyTorch", extra_args=("--only-binary=:all:",), together=True)
        return
    ensure_deps(
        GIGAAM_TORCH_DEPS, "PyTorch (CUDA)" if want_cuda else "PyTorch (CPU)",
        extra_args=("--index-url", TORCH_CUDA_INDEX) if want_cuda else (),
    )
    if not want_cuda:
        return

    import torch
    if torch.cuda.is_available():
        return

    print(t("torch_no_cuda", ver=torch.__version__))
    print(t("torch_replacing"))
    subprocess.check_call([
        sys.executable, "-m", "pip", "install",
        "--disable-pip-version-check", "--no-warn-script-location",
        "--force-reinstall", "--no-deps",
        "--index-url", TORCH_CUDA_INDEX, "torch", "torchaudio",
    ])
    print(t("torch_replaced"))
    sys.exit(0)


def ensure_multilingual_deps(want_cuda=False):
    _ensure_torch_flavor(want_cuda)
    ensure_deps([(imp, package) for imp, package in GIGAAM_DEPS if imp != "pyannote.audio"]
                + [("soundfile", "soundfile")], "GigaAM Multilingual")
    _downgrade_transformers_v5()


def load_model(backend, model_name, *, gpu=None, speech=None, speech_languages=(), status=lambda phase: None):
    """Installs the right deps for the chosen device and falls back to CPU."""
    from .catalog import select_language
    speech = select_language(backend, model_name, speech)
    if backend == "tinyasr":
        from .tinyasr import TinyASR
        return Recognizer(backend, "cpu", TinyASR(model_name + "/" + speech, status, speech_languages), speech)
    device = "cuda" if _gpu_for(backend, gpu) else "cpu"

    if backend == "sherpa":
        ensure_deps(SHERPA_DEPS, "GigaAM ONNX")
        source = _ensure_sherpa_model(status)
        loader = _load_sherpa
    elif backend == "multilingual":
        from . import multilingual
        ensure_multilingual_deps(device == "cuda")
        source = multilingual.resolve(status)
        loader = multilingual.load
    elif backend == "gigaam":
        _ensure_torch_flavor(device == "cuda")
        ensure_deps(GIGAAM_DEPS, "GigaAM")
        _downgrade_transformers_v5()
        source = model_cache.gigaam(model_name, status)
        loader = _load_gigaam
    elif backend == "whisper":
        ensure_deps(WHISPER_DEPS, "Whisper")
        if device == "cuda":
            ensure_deps(WHISPER_CUDA_DEPS, "CUDA runtime")
            _enable_nvidia_dlls()
        source = model_cache.whisper(model_name, status)
        loader = _load_whisper
    else:
        raise ValueError(f"Unknown backend: {backend}")

    status("local")
    try:
        model = loader(source, device)
    except Exception as e:
        if device != "cuda":
            raise
        print(t("gpu_failed", err=f"{type(e).__name__}: {e}"))
        print(t("gpu_fallback"))
        device = "cpu"
        model = loader(source, device)
    return Recognizer(backend, device, model, speech)


@dataclass
class Recognizer:
    backend: str
    device: str
    model: object
    speech: str | None = LANGUAGE

    def recognize(self, audio_flat, prev_text=""):
        if self.backend == "multilingual":
            from .multilingual import recognize
            return recognize(self.model, audio_flat, self.speech)
        if self.backend == "tinyasr":
            return self.model.recognize(audio_flat)
        if self.backend == "sherpa":
            from .quiet_speech import recognize

            def decode(audio):
                stream = self.model.create_stream()
                stream.accept_waveform(FS, audio)
                self.model.decode_stream(stream)
                return stream.result

            return recognize(audio_flat, decode)
        elif self.backend == "gigaam":
            import torch
            asr = self.model.model
            wav = torch.FloatTensor(audio_flat).to(asr._device).to(asr._dtype).unsqueeze(0)
            length = torch.full([1], wav.shape[-1], device=asr._device)
            with torch.inference_mode():
                encoded, encoded_len = asr.forward(wav, length)
                result = asr.decoding.decode(asr.head, encoded, encoded_len)[0]
            return result.strip() if result else ""
        else:
            short = len(audio_flat) <= 2 * FS
            if short and len(audio_flat):
                # Preserve the original recording. Limit gain on quiet clips
                # and avoid amplifying near-silence or clipping loud speech.
                peak = max(abs(float(audio_flat.min())), abs(float(audio_flat.max())))
                if 0.01 <= peak < 0.707:
                    audio_flat = audio_flat * min(6.0, 0.707 / peak)
            segments, _ = self.model.transcribe(
                audio_flat,
                language=None if self.speech == "auto" else self.speech,
                beam_size=5,
                vad_filter=True,
                vad_parameters=dict(
                    min_silence_duration_ms=200,
                    speech_pad_ms=300 if short else 100,
                ),
                condition_on_previous_text=True,
                initial_prompt=prev_text[-300:] if prev_text else None,
            )
            return " ".join(s.text.strip() for s in segments).strip()
