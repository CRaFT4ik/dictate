# Устройство Dictate

## Точки входа

| Команда из корня | Что происходит |
|---|---|
| `python dictate.py` | Локальная запись, распознавание и вставка текста |
| `python client.py` | Запись и вставка на ПК. Клиент подключается к локальному HTTP-серверу или запускает его |
| `python server.py` | Сервер читает модель из `voice_key.json`. Для первой настройки запустите `dictate.py` |
| `android/` | Отдельный Kotlin-клиент для того же HTTP API |

## Карта кода

В пакете `dictation/` собрана общая логика настольных версий.

- `ui/` содержит общую оболочку Rust (Tao, Wry) и локальный интерфейс. Она запускает `dictate.py --worker` и общается с `dictation/studio.py` через JSON по стандартным потокам. Обработчик хранит 10 аудиозаписей в памяти и до 100 текстов в истории. В Windows сворачивание освобождает WebView и оставляет обработчик активным.
- `cli.py` устанавливает зависимости выбранной платформы. `desktop.py` отвечает за настройки, запись звука, горячую клавишу и буфер обмена.
- `windows_input.py` и `unix_input.py` отслеживают горячие клавиши. В Windows `windows_text.py` проверяет фокус и вводит текст через EM_REPLACESEL или SendInput без обращения к буферу обмена. В Linux используется Ctrl+V. В интерфейсе macOS Rust регистрирует сочетания через `global-hotkey` и передаёт нажатие и отпускание обработчику. Для мыши и одиночных модификаторов `macos_input.py` читает состояние через AppKit. При автовставке основной процесс Dictate.app проверяет независимо доступ Accessibility и право отправки событий. Если разрешён только Accessibility, Dictate вызывает «Вставить» через `AXPress`. Если команда не найдена, Dictate пробует `AXSelectedText` в активном поле. При первом запуске после замены приложения `macos_install.rs` под блокировкой запуска записывает метку `.paste-install`. Если профиль уже настроен и оба разрешения отсутствуют, приложение обновляет регистрацию Launch Services. При повторном отказе оно один раз сбрасывает Accessibility для своего идентификатора. Главный поток AppKit запоминает PID при переходе к распознаванию и проверяет его перед вставкой. Если macOS разрешает отправку событий, Dictate эмулирует ⌘V через Core Graphics. `macos_paste.rs` восстанавливает буфер, только если его содержимое с тех пор не менялось. `console.py` управляет консолью Windows.
- `engine.py` выбирает CPU или CUDA и загружает Sherpa, GigaAM или Whisper. `filtering.py` применяет правила из `hallucinations.txt`. Движок и фильтр общие для сервера и локального режима.
- `remote.py` и корневой `wav_utils.py` передают WAV с одним каналом, 16 кГц, PCM16. `GET /health` сообщает готовность и модель. `POST /transcribe` возвращает `text`, `words` и `duration_sec`. Фильтрация выполняется на сервере один раз.
- `settings.py` задаёт пути и язык распознавания Whisper (`DICTATE_LANG`). `i18n.py` хранит строки интерфейса (`DICTATE_UI_LANG=ru|en`).

По умолчанию сервер слушает `127.0.0.1:7531`. Для Android в доверенной сети задайте
`DICTATE_HOST` равным LAN-адресу ПК и укажите `server.url=http://<адрес-ПК>:7531`
в локальном `android/local.properties` до сборки APK. Порт меняется через
`DICTATE_PORT`. API передаёт аудио по HTTP без аутентификации. Не публикуйте его в интернете.

## Сборка

| Команда | Результат |
|---|---|
| `python build.py windows` | `platforms/windows/dist/Dictate.exe` и ZIP. На Windows нужны 64-битный Python, PyInstaller и Rust MSVC |
| `python build.py linux` | `dist/Dictate-linux.tar.gz` со стартовым файлом `Start-Dictate.sh` |
| `python build.py macos` | На Mac с Python 3.12, uv, rustup и Xcode Command Line Tools получается `dist/Dictate-macos.zip` с `Dictate.app` |
| `cd android` и `./gradlew :app:assembleDebug` | `android/app/build/outputs/apk/debug/app-debug.apk`. В Windows используйте `gradlew.bat`. Нужны JDK 17 и Android SDK 35 |

Все три настольные сборки берут код из корневого пакета `dictation/`.
В `platforms/windows/` находятся [загрузчик, трей и инструменты](platforms/windows/README.md).
EXE разворачивает встроенный Python и приложение в `%LOCALAPPDATA%\Dictate`.
Linux-архив и сборки Unix для другой ОС содержат Python-код и запускаются из распакованного каталога через
`dictate.sh`. Нужны Python 3.10+ и venv. Зависимости устанавливаются при первом запуске.

`dictation/autostart.py` управляет автозапуском для текущего пользователя через Run в HKCU, XDG Autostart или LaunchAgent.

На Mac `platforms/macos/package.py` помещает Rust-приложение, обработчик и архив CPython в подписанный локально пакет. Для подписи сертификатом задайте `DICTATE_SIGN_IDENTITY`. Сборка проверяет подпись после распаковки ZIP перед заменой `dist/Dictate.app`. При первом запуске `ui/src/macos.rs` распаковывает Python в подкаталог `DICTATE_HOME` с хешем архива. При запуске `macos_runtime.py` проверяет список процессов и удаляет устаревшие окружения Dictate, которые больше не используются. `platforms/macos/worker.py` запрашивает системные разрешения и запускает общую сессию. При сборке на другой ОС доступен `dist/Dictate-macos.tar.gz` с `Dictate.command` и исходниками.

`DICTATE_HOME` задаёт каталог настроек и моделей Sherpa. При запуске из исходников
это корень проекта, в Linux-архиве — `$XDG_DATA_HOME/dictate` (обычно `~/.local/share/dictate`),
на macOS — `~/Library/Application Support/Dictate`. Кэш Hugging Face настраивается через `HF_HOME`.

## Проверки

- `python -m pip install pytest numpy flask requests`, затем `python -m pytest -q`.
  Интеграционный тест запускает сервер на свободном порту с временной конфигурацией,
  если Whisper large-v3-turbo уже есть в кэше. Для него установите `faster-whisper`.
- В `android/` выполните `./gradlew :app:testDebugUnitTest`.
- Для Windows проверьте `Dictate.exe --tray`, возврат окна, сворачивание и выход крестиком.
