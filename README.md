# 🎙️ Local Voice Dictation

Offline speech-to-text by hotkey: hold a key (or mouse button), speak, release — text is recognized locally and pasted into the active window.

🇷🇺 Russian: [README.ru.md](./README.ru.md)

---

## ✨ Features

- 🔒 **Offline in local mode** — nothing leaves your machine
- 🧠 **Three ASR backends** — pick one at first launch
  - **GigaAM v3 ONNX** — lightweight CPU default via Sherpa
  - **Whisper large-v3-turbo** — multilingual (99 languages)
  - **GigaAM v3 e2e_rnnt** — Russian-only, ~2× more accurate, better punctuation
- ⚡ **CUDA acceleration** (CPU also works)
- ⌨️🖱️ **Custom hotkey** — keyboard, mouse, or any combo
- 📋 **Clipboard preservation** — Windows dictation leaves all clipboard formats untouched
- 📦 **Auto-installs its own dependencies** on first run — no `pip install` needed

---

## 🚀 Quick start

```bash
git clone https://github.com/CRaFT4ik/dictate.git
cd dictate
```

Then run:

| OS | Command |
|---|---|
| 🪟 Windows | `.\dictate.ps1` |
| 🐧 Linux   | `bash dictate.sh` |
| 🍎 macOS   | `bash dictate.sh` |

Select a model and a microphone in Settings. Hold the microphone test button for up to ten seconds and play the result. Select Auto, CPU or NVIDIA GPU for Whisper and GigaAM PyTorch. GigaAM ONNX runs on CPU.

Hold Ctrl + Space to paste in the active app or click the microphone to record into history. Search, expand and copy transcripts. Up to 100 transcripts are stored in plain text in `history.json` unless disabled. The last ten clips stay in memory until exit.

Building from source requires Rust via rustup and a native linker. Linux needs `libwebkit2gtk-4.1-dev libgtk-3-dev` on Debian. Windows needs WebView2 and MSVC build tools. Use `python dictate.py --console` for the CLI.

> Requires Python 3.10+ pre-installed.

---

## Builds and Android

Run `python build.py windows` on Windows after `pip install pyinstaller`.
The EXE supports `--tray`. Minimize hides the window and Close exits.
`python build.py linux` and `python build.py macos` include the native UI on the matching OS and Rust sources on other hosts.
For the HTTP server, Android client and build paths see [Architecture](ARCHITECTURE.md).

## 🎯 Choosing a model

| | GigaAM ONNX | GigaAM PyTorch | Whisper large-v3-turbo |
|---|---|---|---|
| Language | Russian | Russian | Multilingual |
| Device | CPU | CPU or CUDA | CPU or CUDA |

Start with ONNX for Russian. For other languages use Whisper and set `DICTATE_LANG`, e.g. `en`.

Opening Settings or changing the selection checks the installed model for updates in the background. Results are cached for 15 minutes. When an update is available, choose Update and then Save. The previous revision stays on disk. Set `HF_HUB_OFFLINE=1` to skip update checks.

---

## ▶️ Usage

Hold the hotkey, speak a phrase, release — recognized text is pasted into the active app.

**Reconfigure:**
- `python dictate.py --rebind`  — change the hotkey
- `python dictate.py --remodel` — switch the model

---

## ⚙️ GPU / CPU

Whisper uses NVIDIA when available. Pass `--gpu` to enable CUDA for GigaAM PyTorch. Set `DICTATE_FORCE_CPU=1` to force CPU.

Dictate checks local files before downloading a model. Windows, Linux and macOS can share a model directory via `DICTATE_MODELS`. Point it to the folder containing `hub` and `gigaam-v3-sherpa`. For example, in WSL use `export DICTATE_MODELS="/mnt/c/Users/<user>/AppData/Local/Dictate/models"`. Use only trusted directories because GigaAM PyTorch includes Python code. Existing Hugging Face caches are also checked. CPU and GPU share weights within each backend.

---

## 🧽 Hallucination filter

Whisper sometimes hallucinates phrases like "Thanks for watching" on silence. `hallucinations.txt` strips them from the output:

- `some phrase`   — exact match
- `~subscribe`    — substring
- `^thanks.*`     — regex
- `# comment`     — comment

---

## 📝 Notes

- Windows runs without elevation. Hotkeys may fail in elevated applications.
- Linux needs X11, PortAudio and Python venv support. For Debian install `libportaudio2 python3-venv python3-dev build-essential linux-libc-dev` before first launch. macOS needs microphone, input monitoring and accessibility permissions.
- 📋 On Windows, dictation inserts text directly. If focus changes during recognition, copy the transcript from history. Linux and macOS restore text or images after pasting.

---

## 📄 License

Apache-2.0 — see [LICENSE](./LICENSE).
