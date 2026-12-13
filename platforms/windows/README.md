# Dictate.exe — single-file Windows build

Packages [CRaFT4ik/dictate](https://github.com/CRaFT4ik/dictate) into one executable
an ordinary user can double-click.

## For users

Download `Dictate.exe`, double-click it.

The first run sets itself up: it unpacks a private Python into
`%LOCALAPPDATA%\Dictate`, asks for a hotkey and a model, then downloads only what
that model needs. Measured on a clean profile with GigaAM PyTorch on CPU:
**1.8 GB and about 5 minutes** — 1.4 GB of runtime and packages plus a 429 MB
model. Every later run starts in seconds.

The interface follows the Windows display language: Russian on a Russian system,
English everywhere else. `DICTATE_UI_LANG=ru` or `=en` overrides it.

Each subsequent manual launch opens with a five-second window:

```
  Record key : RMB
  Model      : GigaAM v3 e2e_rnnt
  K — change key     M — change model     ENTER — start now
```

Ignore it and dictation starts on its own. The same thing is available as
`--rebind` / `--remodel` for anyone who prefers flags.

| | |
|---|---|
| Change the hotkey | press `K` at startup, or `Dictate.exe --rebind` |
| Switch the model | press `M` at startup, or `Dictate.exe --remodel` |
| Run GigaAM on the GPU | `Dictate.exe --gpu` (see below) |
| Remove everything | `Dictate.exe --uninstall` |
| Start in the tray after setup | `Dictate.exe --tray` |

## Which model

Three backends. `tools/benchmark.py` on a Ryzen 9 5900X / RTX 4080, 13.5 s of
Russian speech:

| | RAM | load | recognize | realtime |
|---|---|---|---|---|
| **GigaAM v3 ONNX, CPU (default)** | **0.42 GB** | **0.6 s** | **0.29 s** | 46x |
| GigaAM v3 ONNX, CPU, 2 threads | 0.42 GB | 0.6 s | 0.50 s | 27x |
| GigaAM v3 PyTorch, CPU | 2.0 GB | 7.6 s | 0.57 s | 24x |
| GigaAM v3 PyTorch, `--gpu` | 1.9 GB | 8.3 s | 0.23 s | 58x |
| Whisper turbo, GPU | 0.9 GB | 4.5 s | 0.38 s | 37x |
| Whisper turbo, CPU | 0.9 GB | 3.8 s | 9.4 s | 1.4x |

**`sherpa` — GigaAM v3 through ONNX — is the default.** It is the same model and
the same punctuation-aware `e2e_rnnt` head as the PyTorch path, running under
[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) with an int8-quantized
encoder. It needs no PyTorch at all, which takes a fresh install from 1.8 GB down
to roughly 0.4 GB, and it holds 0.42 GB of RAM instead of 2 GB.

The ONNX export is the one the Android app
[Govorun](https://github.com/amidexe/govorun-lite) ships, republished from
[salute-developers/GigaAM](https://github.com/salute-developers/GigaAM) (MIT).

### What int8 quantization costs

Measured, not assumed — `tools/compare_backends.py` over 8 clips (one real human
recording, four TTS, two TTS with added noise at 15 and 10 dB SNR):

| | mean WER vs reference |
|---|---|
| GigaAM v3 PyTorch (fp32) | 16.5% |
| GigaAM v3 ONNX (int8) | 17.2% |

Mean disagreement between the two backends is 2.6%. On six of the eight clips —
including the only real human recording — the output is **character-identical,
punctuation and capitalization included**. The disagreements are confined to
English brand names (`GitLab`, `задеплоить`) and the noisiest clip, where both
backends fail in similar ways; that is a GigaAM limitation, not a quantization
artifact.

So int8 costs about 0.7 WER points for a 5x cut in memory. Pick backend `[2]`
(PyTorch) if you want those points back.

> The absolute WER figures are inflated because five of the clips are TTS and the
> reference for the numbers clip is the spoken form — the model correctly
> normalizes "двадцать третьего сентября две тысячи двадцать шестого" into
> "23 сентября 2026 г.", which scores as errors. Use the columns to compare the
> backends to each other, not as a WER benchmark.

**PyTorch GigaAM runs on the CPU even when a GPU is present.** The CUDA build of
PyTorch takes 4.0 GB of disk to turn 0.57 s into 0.23 s, which nobody notices
while dictating. `--gpu` opts in; the first `--gpu` run replaces the CPU build of
torch and asks you to restart once. Whisper does the opposite — it claims the GPU
whenever one exists, because on a CPU it is unusable. The ONNX backend ignores
`--gpu`: it is already fast on a CPU.

Disk use lives in `%LOCALAPPDATA%\Dictate`:

```
voice_key.json   hotkey + model choice
runtime\         private Python and packages
models\          HuggingFace cache
app\             dictate.py + hallucinations.txt
```

Nothing is written next to the executable, so it can sit on the desktop. Deleting
the folder resets everything. The PyTorch GigaAM install on CPU is 1.8 GB and `--gpu`
adds the 4.0 GB CUDA build of torch, and Whisper on a GPU adds 2.0 GB of cuBLAS
and cuDNN (all measured).

## Resource use

Measured with `tools/benchmark.py` on a Ryzen 9 5900X (12 cores) and an RTX 4080,
against 13.5 s of Russian speech. Memory is the process working set, the same
number Task Manager shows.

| configuration | RAM idle | RAM peak | VRAM | recognize | x realtime |
|---|---|---|---|---|---|
| **GigaAM ONNX, CPU (default)** | **0.43 GB** | 0.43 GB | **none** | 0.29 s | 47x |
| GigaAM ONNX, CPU, 2 threads | 0.43 GB | 0.43 GB | none | 0.61 s | 22x |
| GigaAM PyTorch, CPU | 2.0 GB | 2.0 GB | none | 0.57 s | 24x |
| GigaAM PyTorch, CPU, 2 threads | 2.0 GB | 2.0 GB | none | 1.40 s | 10x |
| GigaAM PyTorch, `--gpu` | 1.9 GB | 2.1 GB | 1.25 GB | 0.23 s | 58x |
| Whisper, CPU | 0.9 GB | 1.9 GB | none | 9.4 s | 1.4x |

The default configuration needs **no video memory at all** and holds about 0.43 GB
of RAM for as long as the window is open — the model stays resident, which is the
whole point. CPU is idle between phrases; recognition briefly uses the worker
threads it is given (`_sherpa_threads()` caps at 4) and then drops back to nothing.

Recognition degrades gently with fewer cores: halving from 4 threads to 2 roughly
doubles the time but still returns a 13-second phrase in 0.6 s, so a weak dual-core
is comfortable. RAM does not move with thread count.

A fresh install with the default backend is **465 MB** on disk: 154 MB of runtime
and packages plus a 312 MB model. Choosing the PyTorch backend instead takes it to
1.8 GB, and `--gpu` to about 5 GB.

Dictate runs with your current permissions. Hotkeys and pasting may fail
in elevated windows. Add `--tray` to the Startup shortcut to skip the countdown
and hide the console. Click the microphone to toggle the console or right-click
it to exit. Minimizing hides the console in the tray. Closing the window exits Dictate.

Windows SmartScreen will warn about an unsigned executable — "More info" →
"Run anyway", or sign the binary yourself.

## For maintainers

```
platforms/windows/
  bootstrap.py   launcher: tray mode, runtime setup, payload sync, app start
  build.py       downloads vendor files, drives PyInstaller
  tray.py        notification icon and window lifecycle
  docs/          end-user note, copied next to the exe by build.py
  tools/         smoke test, benchmark, speech sample
  vendor/        embeddable CPython + get-pip.py (downloaded, not committed)
  dist/          Dictate.exe + the note
```

Build:

```bash
pip install pyinstaller pystray pillow
python build.py windows
```

Any 64-bit Windows Python works as the build host — the exe carries its own
embeddable interpreter, so the build Python is only a packaging tool. `build.py`
downloads `python-3.12.10-embed-amd64.zip` and `get-pip.py` into `vendor/` on
first run; keep `PY_VERSION` in `build.py` and `bootstrap.py` in sync.

### Why a launcher and not a fat one-file bundle

GigaAM pulls in PyTorch, transformers and pyannote; the CUDA path adds cuBLAS and
cuDNN. Bundling all of it produces a 2–4 GB executable, and PyInstaller's
`--onefile` mode re-extracts its payload to `%TEMP%` on *every* launch — a
minute of startup and 4 GB of temp churn each time. The models come from
HuggingFace at first run either way, so bundling buys no offline installation.

The launcher keeps the executable at ~20 MB, preserves both backends and CUDA,
and reuses the upstream lazy-install logic instead of fighting it.

### Shared desktop implementation

The EXE packages the root `dictate.py`, `dictation/` and `hallucinations.txt`.

- **Writable home.** Config, models and the HuggingFace cache live in
  `%LOCALAPPDATA%\Dictate` (`DICTATE_HOME`), not next to the executable.
- **Device detection.** Upstream hardcodes `DEVICE = "cuda"` and
  `compute_type="float16"`; both crash on a machine without an NVIDIA GPU. The
  build probes `nvidia-smi`, picks `cuda`/`float16` or `cpu`/`int8`, and falls
  back to CPU if GPU init throws anyway.
- **Per-backend device policy.** `_gpu_for()` sends Whisper to the GPU whenever
  one exists and keeps GigaAM on the CPU unless `--gpu` is passed, on the
  benchmark numbers above. `_ensure_torch_flavor()` installs the matching build
  of torch — `pip install torch` on Windows yields a CPU-only wheel, so the cu126
  index is needed for `.cuda()` to work — and force-reinstalls torch if `--gpu`
  finds a CPU build already in place.
- **CUDA runtime for Whisper.** ctranslate2 loads cuBLAS and cuDNN at runtime but
  does not depend on them. The build installs `nvidia-cublas-cu12` and
  `nvidia-cudnn-cu12` and registers their DLL directories via
  `os.add_dll_directory`.
- **transformers pinned below 5.0.** Upstream asks for `transformers>=4.57.1`,
  which now resolves to 5.x. transformers 5 builds models on the meta device and
  GigaAM's remote code allocates real tensors in `__init__`, so loading dies with
  `Tensor on device cpu is not on the expected device meta!`. Verified working on
  4.57.6.
- **Third backend, `sherpa`.** GigaAM v3 run by sherpa-onnx instead of PyTorch —
  see "Which model" above for the measurements. Additive: `_load_sherpa()`,
  `_ensure_sherpa_model()` (download of four files with pinned SHA-256, no
  `huggingface_hub` needed) and one branch in `recognize()`. The PyTorch and
  Whisper paths are untouched.
- **Model menu.** The ONNX GigaAM is entry `[1]` and the ENTER default, on the
  benchmark numbers above; PyTorch GigaAM moved to `[2]` and Whisper to `[3]`. The
  Whisper entry is `large-v3-turbo` (upstream's own default; its menu offered
  `large-v3`, which never matched). Without a GPU the menu says outright what
  picking Whisper costs.
- **Reconfiguration without flags.** A five-second countdown at startup accepts
  `K` for the hotkey and `M` for the model. Someone who double-clicks an exe
  never discovers `--rebind`.
- **Localization.** A `STRINGS` table plus `t()` in both `bootstrap.py` and
  `dictation/i18n.py`; language comes from `GetUserDefaultUILanguage()` and the
  launcher passes its answer down in `DICTATE_UI_LANG` so both processes agree.
  The two files keep separate tables on purpose — they run as separate processes
  and one of them lives inside the frozen exe. Only what a user reads is
  translated: pip output, Python tracebacks and the `⚠ Bad regex` complaint about
  `hallucinations.txt` stay in English. Keyboard key names come from the
  `keyboard` library and stay English too (`CTRL`, `SPACE`, `F8`); mouse buttons
  are translated, since "RMB" means nothing in Russian.
- **Crash visibility.** `main()` is wrapped so a traceback survives to the
  console instead of vanishing with the window.

### Launcher-side workarounds

- **App-local Visual C++ runtime.** The embeddable distribution ships
  `vcruntime140.dll` and `vcruntime140_1.dll` — enough for Python and pip, not for
  `msvcp140.dll`, the C++ standard library that ctranslate2, onnxruntime and torch
  all link against. A dev machine has it in System32 because the redistributable
  is installed; a clean Windows 10 does not, and torch dies with
  `Error loading ... c10.dll or one of its dependencies` after politely printing
  that the redistributable is missing. `build.py` copies eight DLLs out of
  System32 (list and rationale in `VCRT_FILES`) and `ensure_vcruntime()` drops
  them next to `python.exe` **on every start**, so an install that predates the
  fix is topped up without redownloading 1.8 GB. `LOAD_LIBRARY_SEARCH_DEFAULT_DIRS`
  searches the application directory before System32, which is what makes the
  app-local copies win — verified with `GetModuleFileNameW` on the loaded handles.
  Redistributing these files app-local is supported by Microsoft; a public release
  should source them from `VC\Redist\MSVC\<ver>\x64\Microsoft.VC143.CRT\` rather
  than from the build machine's System32.
- **`HF_HUB_DISABLE_XET=1`.** HuggingFace's Xet transfer backend stalled twice at
  the same point (~159 MB of a 1.6 GB model) on Windows with no error and no
  timeout. The plain HTTP downloader finished the same file in about three
  minutes. Set the variable to `0` in your environment to opt back in.

### Environment variables

| variable | effect |
|---|---|
| `DICTATE_UI_LANG` | `ru` or `en`; default follows the Windows display language |
| `DICTATE_LANG` | recognition language, default `ru`, empty for auto-detect |
| `DICTATE_FORCE_CPU` | `1` makes GPU detection report nothing |
| `HF_HUB_DISABLE_XET` | `0` re-enables the Xet downloader (see above) |

### Testing

`tools/smoke_test.py` covers what the interactive UI hides — device detection,
dependency install, model load, a real transcription call and the hallucination
filter:

```bash
%LOCALAPPDATA%\Dictate\runtime\python.exe platforms\windows\tools\smoke_test.py
%LOCALAPPDATA%\Dictate\runtime\python.exe platforms\windows\tools\smoke_test.py --backend gigaam
```

`tools/benchmark.py` times a backend on `tools/assets/speech_ru.wav` — 13.5 s of
Russian generated with the Windows SAPI voice Irina, so the numbers come from real
speech rather than silence, which Whisper's VAD would short-circuit:

```bash
... platforms\windows\tools\benchmark.py --backend gigaam --device cpu
... platforms\windows\tools\benchmark.py --backend gigaam --device cpu --threads 2
```

It also reports RAM, VRAM and how many cores recognition keeps busy. `--threads`
caps the worker threads to imitate a weaker CPU than the build machine's.

`tools/compare_backends.py` runs two backends over `tools/assets/corpus/` and
reports per-clip output, WER against the `.txt` reference next to each wav, how
often the two agree, and whether punctuation matches. Use it before changing
anything about a model:

```bash
... platforms\windows\tools\compare_backends.py sherpa gigaam
```

The corpus holds one real human recording (`real_example.wav`, from the sherpa-onnx
model repo), four TTS clips generated with the Windows voice Irina, and two noisy
variants at 15 and 10 dB SNR. TTS is cleaner and more uniform than real speech, so
treat agreement on it as a floor, not a guarantee.

The hotkey capture and the record loop still need a human at the keyboard.

`tools/pe_imports.py` reads PE import tables; two checkers build on it.

`tools/check_crt.py` reports which Visual C++ runtime DLLs the installed wheels
need and which of those are not shipped beside the interpreter. **Run it after
adding or upgrading any dependency** — it is the check that would have caught the
`msvcp140.dll` failure before a user did. It knows that `msvcrt.dll` comes with
Windows and that delvewheel-repaired wheels vendor hash-suffixed copies into
`<package>.libs`, so a clean run means clean:

```bash
python platforms\windows\tools\check_crt.py %LOCALAPPDATA%\Dictate\runtime
```

`tools/check_win7.py` flags API sets that postdate Windows 7, which is how the
Windows-version floor below was established:

```bash
python platforms\windows\tools\check_win7.py %LOCALAPPDATA%\Dictate\runtime\python312.dll
```

### Windows version floor

**Windows 8.1 is the hard minimum, Windows 10 the practical one.** The embeddable
`python312.dll` imports `api-ms-win-core-path-l1-1-0.dll`, an API set introduced
in Windows 8 — on Windows 7 the loader fails before any of this code runs. Python
3.8 was the last release to support Windows 7, and no version of faster-whisper,
ctranslate2, onnxruntime or PyTorch that these backends need still builds for it,
so dropping the bundled interpreter back would not help.
