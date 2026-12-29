# Running and building Dictate

[iOS build, keyboard and signing guide (Russian)](ios.md)

[Dictate](../README.md)

Automatic releases are kept for nine months. Switching from an old debug APK to the release APK requires a one-time reinstall.

## Updates from GitHub Releases

Install a build with update support once. Official builds check for releases automatically. You can also check in Settings. Dismissing a suggestion hides that build on the home screen.

- On Android, choose Download and then Install. WorkManager downloads the APK in the background. Android may ask you to allow installs from Dictate, confirm the update or reopen the app after replacing the full APK. Keep the existing app installed.
- On desktop, choose Download and then Install and restart. Dictate needs write access to its installation directory and its parent. For protected locations, install the archive manually from [Releases](https://github.com/CRaFT4ik/dictate/releases). macOS may ask for permissions again after the bundle changes.

Clients compare build numbers and verify size and SHA-256 against `updates.json` from GitHub Releases. Android also checks the package ID, version code and signing certificate. Source checkouts and local debug builds do not offer automatic updates.

## Quick start

```bash
git clone https://github.com/CRaFT4ik/dictate.git
cd dictate
```


| OS | Command |
|---|---|
| 🪟 Windows | `.\dictate.ps1` |
| 🐧 Linux   | `bash dictate.sh` |
| 🍎 macOS   | `bash dictate.sh` |

Select a model and a microphone in Settings. Hold the microphone test button for up to ten seconds and play the result. Select Auto, CPU or NVIDIA GPU for Whisper and GigaAM PyTorch. GigaAM ONNX runs on CPU.

Hold Ctrl + Space to paste in the active app. On Mac, the default shortcut is ⌃⇧Space. Click the microphone to record into history. Search, expand and copy transcripts. Up to 100 transcripts are stored in plain text in `history.json` unless disabled. The last ten clips stay in memory until exit.

Building from source requires Rust via rustup and a native linker. Linux needs `libwebkit2gtk-4.1-dev libgtk-3-dev` on Debian. Windows needs WebView2 and MSVC build tools. Use `python dictate.py --console` for the CLI.

> Requires Python 3.10+ pre-installed.

---

## Builds and Android

Run `python build.py windows` on Windows after `pip install pyinstaller`.
The EXE supports `--tray`. Minimize hides the window and Close exits.
Run `python build.py linux` on Linux for the target architecture. Extract `dist/Dictate-linux.tar.gz` to a writable directory and run `Dictate/Start-Dictate.sh`. The archive includes the native UI. Install Python and system libraries separately. Cross-host Unix archives include Rust sources.

All three platforms support **Start at login**. Move the app to its permanent location before enabling the checkbox and saving settings.

### macOS 13+

**First launch from GitHub Releases.** The Apple Silicon build is ad hoc signed and has not been notarized by Apple. Extract the ZIP, move Dictate.app to Applications and open that copy. If macOS cannot verify the developer, first check that you trust the source. Compare `shasum -a 256 ~/Downloads/Dictate-macos.zip` with the corresponding entry in the same release’s `SHA256SUMS.txt`. A match confirms that the archive matches the release. It does not replace Apple’s checks.

Follow [Apple’s instructions](https://support.apple.com/en-us/102445). After trying to launch Dictate, choose System Settings → Privacy & Security → Open Anyway. When the warning appears again, click Open. Look for Dictate in the menu bar. If the checksum differs or the system reports malware or damage, do not launch the file. If approval is unavailable, you can build locally without Homebrew.

On a Mac with Xcode Command Line Tools, run `bash platforms/macos/build.sh` from the project root. The script downloads missing uv and Rust tools into your user cache, builds and extracts `dist/Dictate-macos.zip`, and reveals `dist/Dictate.app` in Finder. Quit Dictate with ⌘Q before rebuilding. Each successful build replaces the previous app in `dist`. The ad hoc signed app targets the build Mac’s architecture and includes Python. The first model download requires internet access.

Allow microphone access. The desktop UI registers shortcuts without Input Monitoring. Shortcut dictation pastes into the active app with a trailing space. The microphone button records to history only. For automatic paste, click “Request access” in the Dictate warning and open settings from the macOS prompt. The pane name varies by macOS version. Until access is granted, text is copied to the clipboard.

On first launch after reinstalling, Dictate checks both permissions. If neither is available, Dictate refreshes its Launch Services registration and checks again. Only if both checks still fail does it reset Accessibility once for its own bundle ID and the current user. Grant access in the macOS prompt if requested again. Set `DICTATE_SIGN_IDENTITY` to sign successive builds with the same certificate.

When macOS allows Accessibility but blocks simulated ⌘V, Dictate invokes Paste in the active app’s menu. If the command is missing, Dictate tries to insert text directly into the focused field. If the app refuses, the text stays on the clipboard for manual pasting.

Press ⌘, to choose a model. Recognition runs on CPU. The yellow button hides the window in the menu bar. The red button and ⌘W let you hide or quit and remember the choice. Hold ⌥ while closing to choose again. Reopen from the menu bar. ⌘Q quits Dictate.

### Android 8.0+

Select English, Russian, Tatar or System default in Dictate settings. On Android 13 and later, this also updates the Android app language. The speech model is independent of the interface language.

Enable the Dictate accessibility service to detect the focused editor and insert text. The floating button appears only in editable, non-password fields. By default, closing the on-screen keyboard hides the button and finishes dictation in the same field. For a physical keyboard, uncheck “Only with the keyboard open” in Settings. Leaving the field during recording cancels capture. Tap the floating button to record and tap again to finish. Uncheck “Tap to start and stop” to use press-and-hold. Adjust size and transparency in the same card. You can record and copy text in Dictate without Accessibility.

Choose a language on first launch. While the model downloads, grant permissions and open the app. You can follow progress during setup, on the home screen and in Settings. The floating button starts automatically when you return from system settings with the required permissions. Disable it in Dictate settings if needed.

A pause of about 0.8 seconds ends a sentence. Recording continues, and new speech lets Dictate revise the current phrase. Long recordings are processed in sections of up to 18 seconds. The floating button inserts the transcript once when recording stops, provided the same field is still focused.

The idle floating button has no ongoing notification. While recording, Dictate provides a **Stop** action in the microphone notification. Model downloads have a separate progress notification.

In **Settings → Speech models**, set your primary and additional languages. For Tatar and Bashkir, download the shared TinyASR pack once. Selecting multiple languages enables **Detect spoken language**. Activate TinyASR with one of those languages and install packs for the others. Pause for about a second before switching languages. To use a fixed language, turn detection off and activate the language on its card. You can also choose GigaAM v3 with punctuation for Russian (170 MB) or FastConformer for English (106 MB). If upgrading from Vosk, download a new model once. The first installed model becomes active. Downloads run in the background with progress in the app and, if allowed, in a notification. You can then dictate offline.

The studio previews English as you speak. For Russian, it refines the preview about every two seconds and finalizes each phrase at a pause. External editors receive the final text once when recording stops.

With JDK 17, Android SDK 36, NDK r28+, Python 3, Git and stable Rust via rustup installed, run `cd android` and `./gradlew :app:assembleDebug`. The APK is in `app/build/outputs/apk/debug/`.

For an optimized release with R8 and resource shrinking, run `./gradlew :app:assembleRelease -PsplitApks=true` in `android/`. The `app/build/outputs/apk/release/` directory will contain a universal APK and one per CPU architecture. Sign the desired APK before installing it.

For the desktop HTTP server and build paths see [Architecture](../ARCHITECTURE.md).

## Choosing a model

| | GigaAM ONNX | GigaAM PyTorch | Whisper large-v3-turbo |
|---|---|---|---|
| Language | Russian | Russian | Multilingual |
| Device | CPU | CPU or CUDA | CPU or CUDA |

For a small download, try TinyASR on CPU. One pack can include several languages. For multilingual dictation, add your languages to the filter and select **Auto**. Review the packs and their combined size before saving. Once downloaded, they work offline. The model button shows the provisional language during recording. Pause for about a second before switching languages. For short names or numbers, a fixed language can be more reliable. GigaAM Multilingual v2 supports 21 languages and automatic detection on CPU or CUDA. Its weights take about 1.58 GB. Both engines use model revisions pinned by the app.

For GigaAM v3 and Whisper, opening Settings or changing the selection checks the installed model for updates in the background. Results are cached for 15 minutes. When an update is available, choose Update and then Save. The previous revision stays on disk. Set `HF_HUB_OFFLINE=1` to skip update checks.

---

## Usage

Hold the hotkey, speak a phrase and release.

**Reconfigure:**
- `python dictate.py --rebind`  — change the hotkey
- `python dictate.py --remodel` — switch the model

---

## GPU / CPU

Whisper uses NVIDIA when available. Pass `--gpu` to enable CUDA for GigaAM PyTorch. Set `DICTATE_FORCE_CPU=1` to force CPU.

Dictate checks local files before downloading a model. Windows, Linux and macOS can share a model directory via `DICTATE_MODELS`. Point it to the folder containing `hub` and `gigaam-v3-sherpa`. For example, in WSL use `export DICTATE_MODELS="/mnt/c/Users/<user>/AppData/Local/Dictate/models"`. Use only trusted directories because GigaAM PyTorch includes Python code. Existing Hugging Face caches are also checked. CPU and GPU share weights within each backend.

---

## Hallucination filter

Whisper sometimes hallucinates phrases like "Thanks for watching" on silence. `hallucinations.txt` strips them from the output:

- `some phrase`   — exact match
- `~subscribe`    — substring
- `^thanks.*`     — regex
- `# comment`     — comment

---

## Notes

- Windows runs without elevation. Hotkeys may fail in elevated applications.
- Linux needs X11, GTK 3, WebKitGTK 4.1, PortAudio and Python venv support. External links use `xdg-open`. Global shortcuts may not work under Wayland. For Debian install `libportaudio2 python3-venv python3-dev build-essential linux-libc-dev` before first launch.
- 📋 On Windows, dictation inserts text directly. If focus changes during recognition, copy the transcript from history. Linux and macOS restore text or images after pasting.
