import os
import locale


def _ui_lang():
    forced = os.environ.get("DICTATE_UI_LANG", "").strip().lower()
    if forced in ("ru", "en"):
        return forced
    if os.name != "nt":
        return "ru" if (locale.getlocale()[0] or "").startswith("ru") else "en"
    try:
        import ctypes
        LANG_RUSSIAN = 0x19
        primary = ctypes.windll.kernel32.GetUserDefaultUILanguage() & 0x3FF
        return "ru" if primary == LANG_RUSSIAN else "en"
    except Exception:
        return "en"


UI_LANG = _ui_lang()

STRINGS = {
    "dep_core":       {"en": "core",           "ru": "основные"},
    "deps_installing": {
        "en": "\nInstalling {label} dependencies: {names}",
        "ru": "\nУстанавливаю компоненты ({label}): {names}",
    },
    "deps_wait": {
        "en": "(one-time download, this can take a while)\n",
        "ru": "(разовая загрузка, это может занять время)\n",
    },

    "halluc_missing":  {"en": "⚠ Hallucinations file not found: {path}",
                        "ru": "⚠ Файл галлюцинаций не найден: {path}"},
    "halluc_loaded":   {"en": "Hallucination filter: {e} exact, {s} substrings, {r} regex",
                        "ru": "Фильтр галлюцинаций: {e} точных, {s} подстрок, {r} регулярок"},
    "halluc_hit":      {"en": "\n  ⛔ HALLUCINATION [{kind}]: «{text}»",
                        "ru": "\n  ⛔ ГАЛЛЮЦИНАЦИЯ [{kind}]: «{text}»"},

    "hotkey_title":    {"en": "  RECORD KEY / COMBINATION SETUP",
                        "ru": "  ВЫБОР КЛАВИШИ ДЛЯ ЗАПИСИ"},
    "hotkey_hint": {
        "en": ("  Hold the desired key, key combo, or mouse button.\n"
               "  You can combine keyboard + mouse.\n"
               "  Hold for ~1 second, then release.\n"
               "  Waiting...\n"),
        "ru": ("  Зажмите нужную клавишу, сочетание или кнопку мыши.\n"
               "  Клавиатуру и мышь можно сочетать.\n"
               "  Подержите около секунды и отпустите.\n"
               "  Жду...\n"),
    },
    "hotkey_chosen":   {"en": "\n  → Selected combo: [{combo}]",
                        "ru": "\n  → Выбрано: [{combo}]"},
    "confirm_or_redo": {"en": "  ENTER — confirm, ESC — choose again.",
                        "ru": "  ENTER — подтвердить, ESC — выбрать заново."},

    "model_title":     {"en": "  MODEL SELECTION", "ru": "  ВЫБОР МОДЕЛИ"},
    "model_sherpa": {
        "en": ("  [1]  GigaAM v3, light          Russian only  — default\n"
               "       Same model as [2] and the same punctuation, run by ONNX:\n"
               "       ~0.4 GB of RAM instead of 2 GB, and it loads instantly."),
        "ru": ("  [1]  GigaAM v3, облегчённая    только русский  — по умолчанию\n"
               "       Та же модель и та же пунктуация, что в [2], но через ONNX:\n"
               "       0.4 ГБ памяти вместо 2 ГБ и мгновенный запуск."),
    },
    "model_gigaam": {
        "en": ("  [2]  GigaAM v3, PyTorch        Russian only\n"
               "       The heavyweight original: ~2 GB of RAM, slower to start.\n"
               "       Can use an NVIDIA GPU with --gpu."),
        "ru": ("  [2]  GigaAM v3, PyTorch        только русский\n"
               "       Тяжёлый вариант: ~2 ГБ памяти, дольше запускается.\n"
               "       Умеет считать на видеокарте NVIDIA с флагом --gpu."),
    },
    "model_whisper":   {"en": "  [3]  Whisper large-v3-turbo    99 languages",
                        "ru": "  [3]  Whisper large-v3-turbo    99 языков"},
    "model_whisper_gpu": {
        "en": "       Pick it if you dictate in something other than Russian.",
        "ru": "       Берите, если диктуете не только на русском.",
    },
    "model_whisper_cpu": {
        "en": ("       No NVIDIA GPU detected — Whisper would run at ~1.4x\n"
               "       realtime here: ~10s of waiting per 15s of speech."),
        "ru": ("       Видеокарта NVIDIA не найдена — здесь Whisper будет\n"
               "       думать около 10 секунд над каждыми 15 секундами речи."),
    },
    "model_prompt":    {"en": "  Press 1, 2 or 3, or just ENTER for the default [1]:",
                        "ru": "  Нажмите 1, 2 или 3, либо просто ENTER для варианта [1]:"},
    "model_chosen":    {"en": "\n  → Selected: {label}", "ru": "\n  → Выбрано: {label}"},

    "cfg_key":         {"en": "Record key: [{combo}]", "ru": "Клавиша записи: [{combo}]"},
    "cfg_model":       {"en": "Model: {label}", "ru": "Модель: {label}"},
    "start_key":       {"en": "  Record key : {combo}", "ru": "  Клавиша : {combo}"},
    "start_model":     {"en": "  Model      : {label}", "ru": "  Модель  : {label}"},
    "start_actions":   {"en": "  K — change key     M — change model     ENTER — start now",
                        "ru": "  K — сменить клавишу   M — сменить модель   ENTER — старт"},
    "start_countdown": {"en": "\r  starting in {left:.0f}s...   ",
                        "ru": "\r  запуск через {left:.0f} с...   "},

    "loading_sherpa":  {"en": "Loading GigaAM v3 (ONNX, {threads} threads)...",
                        "ru": "Загружаю GigaAM v3 (ONNX, потоков: {threads})..."},
    "sherpa_downloading": {
        "en": "\nDownloading the recognition model, {mb:.0f} MB (one time):",
        "ru": "\nСкачиваю модель распознавания, {mb:.0f} МБ (один раз):",
    },
    "loading_gigaam":  {"en": "Loading GigaAM v3 {name} on {device}...",
                        "ru": "Загружаю GigaAM v3 {name} ({device})..."},
    "loading_whisper": {"en": "Loading Whisper {name} on {device} ({ct})...",
                        "ru": "Загружаю Whisper {name} ({device}, {ct})..."},
    "gpu_failed":      {"en": "\n⚠ GPU init failed ({err})",
                        "ru": "\n⚠ Не удалось задействовать видеокарту ({err})"},
    "gpu_fallback":    {"en": "⚠ Falling back to CPU — recognition will be slower.\n",
                        "ru": "⚠ Переключаюсь на процессор — будет медленнее.\n"},
    "torch_no_cuda":   {"en": "\n--gpu was requested but torch {ver} has no CUDA support.",
                        "ru": "\nЗапрошен --gpu, но установленный torch {ver} без поддержки CUDA."},
    "torch_replacing": {"en": "Replacing it with the CUDA build (~2.5 GB download).\n",
                        "ru": "Заменяю его на сборку с CUDA (~2.5 ГБ загрузки).\n"},
    "torch_replaced":  {"en": "\nPyTorch replaced — restart the app.",
                        "ru": "\nPyTorch заменён — запустите программу заново."},
    "tf_incompatible": {"en": "\nGigaAM is incompatible with transformers {ver}; "
                              "installing the 4.x line instead.",
                        "ru": "\nGigaAM несовместим с transformers {ver}; "
                              "ставлю версию ветки 4.x."},
    "tf_downgraded":   {"en": "\nDependency downgraded — restart the app.",
                        "ru": "\nКомпонент заменён — запустите программу заново."},

    "loading_filter":  {"en": "\nLoading hallucination filter...",
                        "ru": "\nЗагружаю фильтр галлюцинаций..."},
    "lang_line":       {"en": "Selected detection language: {lang}",
                        "ru": "Язык распознавания: {lang}"},
    "lang_auto":       {"en": "auto-detect", "ru": "автоопределение"},
    "cpu_notice": {
        "en": ("Running on CPU — fast enough (~23x realtime). Add --gpu for ~2.6x\n"
               "more speed, at the cost of a ~2.5 GB CUDA download."),
        "ru": ("Работаю на процессоре — этого достаточно. Флаг --gpu даёт ускорение\n"
               "примерно в 2.6 раза ценой загрузки ~2.5 ГБ."),
    },
    "mode_line":       {"en": "Mode: {mode}", "ru": "Режим: {mode}"},
    "mode_streaming":  {"en": "STREAMING (chunked)", "ru": "ПОТОКОВЫЙ (по кускам)"},
    "mode_full":       {"en": "FULL (after release)", "ru": "ЦЕЛИКОМ (после отпускания)"},
    "ready":           {"en": "Model is ready.", "ru": "Модель готова."},
    "hold_and_speak":  {"en": "\nHold [{combo}] and speak.",
                        "ru": "\nЗажмите [{combo}] и говорите."},
    "hint_streaming":  {"en": "Pauses → text is inserted during recording.",
                        "ru": "На паузах текст вставляется прямо во время записи."},
    "hint_full":       {"en": "Release → text will be recognized and inserted.",
                        "ru": "Отпустите — текст распознается и вставится."},
    "hint_exit":       {"en": "Ctrl+C — exit.", "ru": "Ctrl+C — выход."},

    "rec_recording":   {"en": "\n🎙  recording... ", "ru": "\n🎙  запись... "},
    "rec_empty":       {"en": "(empty)", "ru": "(пусто)"},
    "rec_too_short":   {"en": "(too short: {sec:.1f}s)", "ru": "(слишком коротко: {sec:.1f} с)"},
    "rec_duration":    {"en": "({sec:.1f}s) → ", "ru": "({sec:.1f} с) → "},
    "rec_nothing":     {"en": "(nothing recognized)", "ru": "(ничего не распознано)"},

    "bye":             {"en": "\nBye.", "ru": "\nПока."},
    "error_title":     {"en": "  ERROR", "ru": "  ОШИБКА"},
    "dll_hint": {
        "en": ("A Windows library failed to load. Install the Microsoft Visual C++\n"
               "Redistributable and try again:\n"
               "  https://aka.ms/vs/17/release/vc_redist.x64.exe"),
        "ru": ("Не загрузилась системная библиотека Windows. Установите\n"
               "Microsoft Visual C++ Redistributable и запустите снова:\n"
               "  https://aka.ms/vs/17/release/vc_redist.x64.exe"),
    },
}


def t(key, **kw):
    text = STRINGS[key].get(UI_LANG) or STRINGS[key]["en"]
    return text.format(**kw) if kw else text
