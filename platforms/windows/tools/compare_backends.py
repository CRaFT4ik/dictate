"""
Runs two backends over the same corpus and reports how far apart they are.

    ...\\runtime\\python.exe build\\tools\\compare_backends.py sherpa gigaam

The int8 ONNX export and the fp32 PyTorch model are not guaranteed to agree, so
this measures the disagreement instead of assuming it away. For clips that ship a
.txt reference it also reports WER against that reference, which says which of the
two is actually closer to the truth rather than merely different.

Punctuation and case are ignored for WER (they are compared separately) because a
comma is not a word error.
"""

import argparse
import os
import re
import sys
import time
import wave
from pathlib import Path

HOME = Path(os.environ.get("LOCALAPPDATA", "")) / "Dictate"
os.environ.setdefault("DICTATE_HOME", str(HOME))
os.environ.setdefault("HF_HOME", str(HOME / "models"))
os.environ.setdefault("HF_HUB_DISABLE_XET", "1")
sys.path.insert(0, str(HOME / "app"))
sys.path.insert(0, str(Path(__file__).parent))

ap = argparse.ArgumentParser()
ap.add_argument("backends", nargs="*", default=["sherpa", "gigaam"])
ap.add_argument("--corpus", default=str(Path(__file__).parent / "assets" / "corpus"))
args = ap.parse_args()

import dictate  # noqa: E402
import numpy as np  # noqa: E402
from procinfo import memory_mb  # noqa: E402

MODEL_NAMES = {"sherpa": "gigaam-v3-e2e", "gigaam": "e2e_rnnt",
               "whisper": "large-v3-turbo"}


def load_wav(path):
    with wave.open(str(path), "rb") as w:
        assert w.getframerate() == 16000 and w.getnchannels() == 1
        pcm = w.readframes(w.getnframes())
    return np.frombuffer(pcm, dtype=np.int16).astype(np.float32) / 32768.0


def words(text):
    """Lowercased word list, punctuation stripped — for WER."""
    return re.findall(r"[а-яёa-z0-9]+", text.lower().replace("ё", "е"))


def edit_distance(a, b):
    prev = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        cur = [i]
        for j, y in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (x != y)))
        prev = cur
    return prev[-1]


def wer(ref, hyp):
    r, h = words(ref), words(hyp)
    return edit_distance(r, h) / max(1, len(r))


clips = sorted(Path(args.corpus).glob("*.wav"))
if not clips:
    raise SystemExit(f"no wav files in {args.corpus}")
print(f"corpus: {len(clips)} clips from {args.corpus}\n")

results = {}
for backend in args.backends:
    dictate.BACKEND = backend
    dictate.WANT_GPU = False              # compare both on the CPU
    base_ram = memory_mb()[0]
    t0 = time.perf_counter()
    dictate.model = dictate.load_model(backend, MODEL_NAMES[backend])
    load_s = time.perf_counter() - t0
    ram = memory_mb()[0] - base_ram

    out, total_audio, total_time = {}, 0.0, 0.0
    for clip in clips:
        audio = load_wav(clip)
        t0 = time.perf_counter()
        out[clip.stem] = dictate.recognize(audio)
        total_time += time.perf_counter() - t0
        total_audio += len(audio) / 16000
    results[backend] = out
    print(f"[{backend}]  load {load_s:.1f}s   +{ram:.0f} MB RAM   "
          f"{total_audio / total_time:.0f}x realtime over {total_audio:.0f}s of audio")
    dictate.model = None

print()
a, b = args.backends[0], args.backends[1] if len(args.backends) > 1 else None

for clip in clips:
    name = clip.stem
    ref_file = clip.with_suffix(".txt")
    ref = ref_file.read_text(encoding="utf-8").strip() if ref_file.exists() else None
    print("=" * 78)
    print(name)
    if ref:
        print(f"  reference : {ref}")
    for backend in args.backends:
        text = results[backend][name]
        line = f"  {backend:<9}: {text}"
        if ref:
            line += f"\n             WER vs reference: {wer(ref, text) * 100:.1f}%"
        print(line)
    if b:
        ta, tb = results[a][name], results[b][name]
        same_words = words(ta) == words(tb)
        print(f"  -> words identical: {same_words}"
              f"{'' if same_words else f', disagreement {wer(tb, ta) * 100:.1f}%'}"
              f" | punctuation identical: {ta.strip() == tb.strip()}")

if b:
    print("\n" + "=" * 78)
    refs = [(c, c.with_suffix(".txt")) for c in clips]
    scored = [(c, r) for c, r in refs if r.exists()]
    for backend in args.backends:
        vals = [wer(r.read_text(encoding="utf-8").strip(), results[backend][c.stem])
                for c, r in scored]
        print(f"mean WER vs reference, {backend:<9}: {sum(vals) / len(vals) * 100:.1f}% "
              f"over {len(vals)} clips with a reference")
    dis = [wer(results[b][c.stem], results[a][c.stem]) for c in clips]
    print(f"mean disagreement {a} vs {b}: {sum(dis) / len(dis) * 100:.1f}%")
