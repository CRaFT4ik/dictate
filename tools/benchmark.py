"""
Times a backend on a fixed Russian speech sample.

    ...\\runtime\\python.exe build\\tools\\benchmark.py --backend gigaam --device cpu

Reports load time and per-utterance recognition time, plus the realtime factor
(sample duration / recognition time) — above 1.0 means faster than speaking.
"""

import argparse
import os
import statistics
import sys
import time
import wave
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from procinfo import memory_mb, vram_mb  # noqa: E402

MODEL_NAMES = {"sherpa": "gigaam-v3-e2e", "gigaam": "e2e_rnnt",
               "whisper": "large-v3-turbo"}

HOME = Path(os.environ.get("LOCALAPPDATA", "")) / "Dictate"
os.environ.setdefault("DICTATE_HOME", str(HOME))
os.environ.setdefault("HF_HOME", str(HOME / "models"))
os.environ.setdefault("HF_HUB_DISABLE_XET", "1")
sys.path.insert(0, str(HOME / "app"))

ap = argparse.ArgumentParser()
ap.add_argument("--backend", default="sherpa",
                choices=["sherpa", "whisper", "gigaam"])
ap.add_argument("--device", default="cpu", choices=["cuda", "cpu"])
ap.add_argument("--runs", type=int, default=3)
ap.add_argument("--threads", type=int, default=0,
                help="cap worker threads to imitate a weaker CPU (0 = no cap)")
ap.add_argument("--wav", default=str(Path(__file__).parent / "assets" / "speech_ru.wav"))
args = ap.parse_args()

if args.device == "cpu":
    os.environ["DICTATE_FORCE_CPU"] = "1"

if args.threads:
    # Must be set before torch / onnxruntime read them at import time.
    for var in ("OMP_NUM_THREADS", "MKL_NUM_THREADS", "OPENBLAS_NUM_THREADS"):
        os.environ[var] = str(args.threads)

import dictate  # noqa: E402
import numpy as np  # noqa: E402

if args.threads:
    if args.backend == "gigaam":
        import torch
        torch.set_num_threads(args.threads)
    elif args.backend == "sherpa":
        dictate._sherpa_threads = lambda: args.threads

cap = f" / {args.threads} threads" if args.threads else f" / {os.cpu_count()} cpus"
print(f"{args.backend} / {args.device}{cap}")

with wave.open(args.wav, "rb") as w:
    assert w.getframerate() == dictate.FS and w.getnchannels() == 1 and w.getsampwidth() == 2
    pcm = w.readframes(w.getnframes())
audio = (np.frombuffer(pcm, dtype=np.int16).astype(np.float32) / 32768.0)
seconds = len(audio) / dictate.FS

dictate.BACKEND = args.backend
dictate.WANT_GPU = args.device == "cuda"   # load_model() resolves DEVICE from this
model_name = MODEL_NAMES[args.backend]

print(f"sample          : {seconds:.1f}s")
print(f"ram before load : {memory_mb()[0]:.0f} MB")

t0 = time.perf_counter()
dictate.model = dictate.load_model(args.backend, model_name)
load = time.perf_counter() - t0
if dictate.DEVICE != args.device:
    print(f"!! fell back to {dictate.DEVICE}")
print(f"ram after load  : {memory_mb()[0]:.0f} MB")

dictate.recognize(audio)          # warm up kernels / allocator

times = []
cpu0 = time.process_time()
for _ in range(args.runs):
    t0 = time.perf_counter()
    text = dictate.recognize(audio)
    times.append(time.perf_counter() - t0)
cpu_used = time.process_time() - cpu0

best = min(times)
# CPU seconds burned per wall second = how many cores this actually keeps busy.
print(f"cpu load : {cpu_used / sum(times):.1f} cores busy while recognizing")

if dictate.DEVICE == "cuda":
    print(f"vram     : {vram_mb()} MB used by this process")
current, peak = memory_mb()
print(f"load     : {load:.1f}s")
print(f"recognize: median {statistics.median(times):.2f}s, best {best:.2f}s "
      f"({seconds / best:.1f}x realtime)")
print(f"ram idle : {current:.0f} MB, peak {peak:.0f} MB")
print(f"text     : {text}")
