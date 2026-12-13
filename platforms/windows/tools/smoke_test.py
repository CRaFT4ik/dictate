"""
Exercises the parts of dictation.engine that the interactive UI hides:
device detection, dependency install, model load, transcription.

Run it with the launcher's own interpreter so it sees the real environment:

    %LOCALAPPDATA%\\Dictate\\runtime\\python.exe platforms\\windows\\tools\\smoke_test.py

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

from dictation.filtering import HallucinationFilter
from dictation.settings import CONFIG_FILE, HALLUC_FILE
from dictation import engine  # noqa: E402


print(f"GPU detected : {engine.has_nvidia_gpu()}")
print(f"Config file  : {CONFIG_FILE}")
print(f"Halluc file  : {HALLUC_FILE}  exists={os.path.exists(HALLUC_FILE)}")

model_name = "large-v3-turbo" if args.backend == "whisper" else "e2e_rnnt"

t0 = time.time()
recognizer = engine.load_model(args.backend, model_name, gpu=True)
print(f"\nModel loaded in {time.time() - t0:.1f}s on device={recognizer.device}")

# Two seconds of quiet audio: enough to prove the whole inference path runs.
import numpy as np  # noqa: E402

rng = np.random.default_rng(0)
audio = (rng.standard_normal(engine.FS * 2) * 0.001).astype(np.float32)

t0 = time.time()
text = recognizer.recognize(audio)
print(f"Transcribed in {time.time() - t0:.2f}s -> {text!r}")

hf = HallucinationFilter(HALLUC_FILE)
clean, removed = hf.check("Спасибо за просмотр! Реальный текст.")
assert clean == "Реальный текст.", clean
assert removed, "hallucination filter matched nothing"
print(f"Hallucination filter: kept {clean!r}, dropped {removed}")

print("\nOK")
