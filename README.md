# Dictate

[Русский](README.ru.md)

Dictate into a chat, editor or terminal. Dictate transcribes speech on your device and inserts the text at the cursor. Once you download a model, you can work offline.

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="docs/media/dictate-en.png">
  <img src="docs/media/dictate-en.gif" alt="Hold Ctrl + Space to dictate, then release to insert the sentence into a note." width="100%">
</picture>

## Download

[Windows x64](https://github.com/CRaFT4ik/dictate/releases/latest/download/Dictate-windows.zip) · [macOS Apple Silicon](https://github.com/CRaFT4ik/dictate/releases/latest/download/Dictate-macos.zip) · [Linux x64](https://github.com/CRaFT4ik/dictate/releases/latest/download/Dictate-linux.tar.gz) · [Android · universal](https://github.com/CRaFT4ik/dictate/releases/latest/download/Dictate-android.apk) · [Android arm64-v8a](https://github.com/CRaFT4ik/dictate/releases/latest/download/Dictate-android-arm64-v8a.apk)

## Desktop

1. Extract the archive, open Dictate and choose a microphone and model. Filter by your languages. TinyASR, GigaAM Multilingual v2 and Whisper can detect the spoken language. With TinyASR, select Auto and pause between languages.
2. Place the cursor in a text field. Hold **Ctrl + Space** on Windows and Linux or **⌃ ⇧ Space** on Mac.
3. Speak and release the keys to insert the text. To save a transcript to history only, use the microphone button in Dictate.

On macOS, grant Accessibility access for automatic paste. On Linux, use X11 for reliable global shortcuts.

## Android

During setup, grant microphone access and choose your languages and download a matching model. TinyASR can switch between selected languages in installed packs after a pause. For the floating button, allow Dictate to display over other apps and enable its Accessibility service.

By default the button appears in a focused text field when the on-screen keyboard is open. For a physical keyboard, turn off **Only with the keyboard open** in Settings. Password fields are always excluded. Tap once to record and again to insert. Leaving the field cancels recording. In Settings, you can switch to press-and-hold and adjust the button’s size and transparency.

Select English, Russian, Tatar or System default in Dictate settings. On Android 13 and later, this also updates the Android app language.

## iPhone and iPad

Start recording in Dictate, switch to a text field and stop on the Dictate keyboard to insert your phrase. Speech recognition runs offline. [Run in Simulator or sign for a device](docs/ios.md) with Xcode on a Mac. No App Store build is available yet.

[Setup and builds](docs/setup.md) · [All releases](https://github.com/CRaFT4ik/dictate/releases)

## License

Personal use, including everyday work and freelancing, is free. You can modify Dictate and share noncommercial forks with attribution.

Standalone products pay **5% on annual revenue above US$10,000**. Business deployments and embedding in another commercial product require a separate agreement.

[Dictate Community License 1.0](LICENSE) · [Examples and FAQ](docs/licensing.md) · [Contact Eldar Tim](https://t.me/CRaFT4ik)
