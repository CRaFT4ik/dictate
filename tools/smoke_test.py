"""
Exercises the parts of payload/dictate.py that the interactive UI hides:
device detection, dependency install, model load, transcription.

Run it with the launcher's own interpreter so it sees the real environment:

    %LOCALAPPDATA%\\Dictate\\runtime\\python.exe build\\tools\\smoke_test.py

Add --backend gigaam to check the other backend (downloads ~2.5 GB of PyTorch).
"""

import argparse
import os
import sys
import time
from pathlib import Path

HOME = Path(os.environ.get("LOCALAPPDATA", "")) / "Dictate"
os.environ.setdefault("DICTATE_HOME", str(HOME))
os.environ.setdefault("HF_HOME", str(HOME / "models"))
os.environ.setdefault("HF_HUB_DISABLE_XET", "1")   # matches bootstrap.py
sys.path.insert(0, str(HOME / "app"))

ap = argparse.ArgumentParser()
ap.add_argument("--backend", default="whisper", choices=["whisper", "gigaam"])
args = ap.parse_args()

import dictate  # noqa: E402  (module-level code only checks core deps)

dictate.WANT_GPU = dictate.HAS_GPU   # exercise the GPU path when there is one

print(f"GPU detected : {dictate.HAS_GPU}")
print(f"Config file  : {dictate.CONFIG_FILE}")
print(f"Halluc file  : {dictate.HALLUC_FILE}  exists={os.path.exists(dictate.HALLUC_FILE)}")

model_name = "large-v3-turbo" if args.backend == "whisper" else "e2e_rnnt"
dictate.BACKEND = args.backend

t0 = time.time()
dictate.model = dictate.load_model(args.backend, model_name)
print(f"\nModel loaded in {time.time() - t0:.1f}s on device={dictate.DEVICE}")

# Two seconds of quiet audio: enough to prove the whole inference path runs.
import numpy as np  # noqa: E402

rng = np.random.default_rng(0)
audio = (rng.standard_normal(dictate.FS * 2) * 0.001).astype(np.float32)

t0 = time.time()
text = dictate.recognize(audio)
print(f"Transcribed in {time.time() - t0:.2f}s -> {text!r}")

hf = dictate.HallucinationFilter(dictate.HALLUC_FILE)
clean, removed = hf.check("Спасибо за просмотр! Реальный текст.")
assert clean == "Реальный текст.", clean
assert removed, "hallucination filter matched nothing"
print(f"Hallucination filter: kept {clean!r}, dropped {removed}")

print("\nOK")
