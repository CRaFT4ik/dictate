import os
import locale


def _ui_lang():
    forced = os.environ.get("DICTATE_UI_LANG", "").strip().lower()
    if forced in ("ru", "en", "tt"):
        return forced
    if os.name != "nt":
        language = (locale.getlocale()[0] or "").split("_")[0]
        return language if language in ("ru", "tt") else "en"
    try:
        import ctypes
        LANG_RUSSIAN, LANG_TATAR = 0x19, 0x44
        primary = ctypes.windll.kernel32.GetUserDefaultUILanguage() & 0x3FF
        return {LANG_RUSSIAN: "ru", LANG_TATAR: "tt"}.get(primary, "en")
    except Exception:
        return "en"


UI_LANG = _ui_lang()

STRINGS = {
    "dep_core":       {"en": "core",           "ru": "основные",
                       "tt": "төп"},
    "deps_installing": {
        "en": "\nInstalling {label} dependencies: {names}",
        "ru": "\nУстанавливаю компоненты ({label}): {names}",
        "tt": "\n{label} өчен бәйлелекләр урнаштырыла: {names}",
    },
    "deps_wait": {
        "en": "(one-time download, this can take a while)\n",
        "ru": "(разовая загрузка, это может занять время)\n",
        "tt": "(бер тапкыр йөкләнә, бераз вакыт кирәк булырга мөмкин)\n",
    },

    "halluc_missing":  {"en": "⚠ Hallucinations file not found: {path}",
                        "ru": "⚠ Файл галлюцинаций не найден: {path}",
                        "tt": "⚠ Ялгыш танылган гыйбарәләр файлы табылмады: {path}"},
    "halluc_loaded":   {"en": "Hallucination filter: {e} exact, {s} substrings, {r} regex",
                        "ru": "Фильтр галлюцинаций: {e} точных, {s} подстрок, {r} регулярок",
                        "tt": "Ялгыш тану фильтры: {e} төгәл, {s} өлешчә, {r} регуляр аңлатма"},
    "halluc_hit":      {"en": "\n  ⛔ HALLUCINATION [{kind}]: «{text}»",
                        "ru": "\n  ⛔ ГАЛЛЮЦИНАЦИЯ [{kind}]: «{text}»",
                        "tt": "\n  ⛔ ЯЛГЫШ ТАНУ [{kind}]: «{text}»"},

    "hotkey_title":    {"en": "  RECORD KEY / COMBINATION SETUP",
                        "ru": "  ВЫБОР КЛАВИШИ ДЛЯ ЗАПИСИ",
                        "tt": "  ЯЗДЫРУ ТӨЙМӘСЕН ЯКИ ТЕЗМӘНЕ САЙЛАУ"},
    "hotkey_hint": {
        "en": ("  Hold the desired key, key combo, or mouse button.\n"
               "  You can combine keyboard + mouse.\n"
               "  Hold for ~1 second, then release.\n"
               "  Waiting...\n"),
        "ru": ("  Зажмите нужную клавишу, сочетание или кнопку мыши.\n"
               "  Клавиатуру и мышь можно сочетать.\n"
               "  Подержите около секунды и отпустите.\n"
               "  Жду...\n"),
        "tt": "  Төймәне, төймәләр тезмәсен яки тычкан төймәсен басып торыгыз.\n  Клавиатура белән тычканны бергә кулланып була.\n  Бер секунд чамасы басып торыгыз да җибәрегез.\n  Көтәм…\n",
    },
    "hotkey_chosen":   {"en": "\n  → Selected combo: [{combo}]",
                        "ru": "\n  → Выбрано: [{combo}]",
                        "tt": "\n  → Сайланган тезмә: [{combo}]"},
    "confirm_or_redo": {"en": "  ENTER — confirm, ESC — choose again.",
                        "ru": "  ENTER — подтвердить, ESC — выбрать заново.",
                        "tt": "  ENTER — раслау, ESC — яңадан сайлау."},

    "model_title":     {"en": "  MODEL SELECTION", "ru": "  ВЫБОР МОДЕЛИ",
                        "tt": "  МОДЕЛЬ САЙЛАУ"},
    "model_sherpa": {
        "en": ("  [1]  GigaAM v3, light          Russian only  — default\n"
               "       Same model as [2] and the same punctuation, run by ONNX:\n"
               "       ~0.4 GB of RAM instead of 2 GB, and it loads instantly."),
        "ru": ("  [1]  GigaAM v3, облегчённая    только русский  — по умолчанию\n"
               "       Та же модель и та же пунктуация, что в [2], но через ONNX:\n"
               "       0.4 ГБ памяти вместо 2 ГБ и мгновенный запуск."),
        "tt": "  [1]  GigaAM v3, җиңел           Русча гына — төп вариант\n       [2] белән бер үк модель һәм тыныш билгеләре, ONNX кулланыла.\n       2 ГБ урынына якынча 0,4 ГБ хәтер кирәк, тиз йөкләнә.",
    },
    "model_gigaam": {
        "en": ("  [2]  GigaAM v3, PyTorch        Russian only\n"
               "       The heavyweight original: ~2 GB of RAM, slower to start.\n"
               "       Can use an NVIDIA GPU with --gpu."),
        "ru": ("  [2]  GigaAM v3, PyTorch        только русский\n"
               "       Тяжёлый вариант: ~2 ГБ памяти, дольше запускается.\n"
               "       Умеет считать на видеокарте NVIDIA с флагом --gpu."),
        "tt": "  [2]  GigaAM v3, PyTorch         Русча гына\n       Тулы модель, якынча 2 ГБ хәтер кирәк, озаграк йөкләнә.\n       --gpu белән NVIDIA кулланып була.",
    },
    "model_whisper":   {"en": "  [3]  Whisper large-v3-turbo    {count} languages",
                        "ru": "  [3]  Whisper large-v3-turbo    языков — {count}",
                        "tt": "  [3]  Whisper large-v3-turbo     {count} тел"},
    "model_whisper_gpu": {
        "en": "       Pick it if you dictate in something other than Russian.",
        "ru": "       Берите, если диктуете не только на русском.",
        "tt": "       Русчадан башка телдә әйтеп яздырсагыз, шуны сайлагыз.",
    },
    "model_whisper_cpu": {
        "en": ("       No NVIDIA GPU detected — Whisper would run at ~1.4x\n"
               "       realtime here: ~10s of waiting per 15s of speech."),
        "ru": ("       Видеокарта NVIDIA не найдена — здесь Whisper будет\n"
               "       думать около 10 секунд над каждыми 15 секундами речи."),
        "tt": "       NVIDIA табылмады. Whisper якынча 1,4 тапкыр тизрәк эшли.\n       15 секунд сөйләм өчен якынча 10 секунд көтәргә кирәк.",
    },
    "model_prompt":    {"en": "  Press 1–5 or ENTER for the default [1].",
                        "ru": "  Выберите 1–5 или нажмите Enter для варианта [1].",
                        "tt": "  1–5 арасыннан сайлагыз. Төп вариант [1] өчен Enter төймәсенә басыгыз."},
    "number_prompt":   {"en": "  Enter a number and press Enter. Default [{number}].",
                        "ru": "  Введите номер и нажмите Enter. По умолчанию [{number}].",
                        "tt": "  Номерны язып, Enter төймәсенә басыгыз. Төп вариант [{number}]."},
    "model_languages": {"en": "{count} languages", "ru": "Языков — {count}", "tt": "{count} тел"},
    "server_language": {"en": "Server language is {actual}. Restart server.py to use {wanted}.",
                        "ru": "Язык сервера — {actual}. Для выбора {wanted} перезапустите server.py.",
                        "tt": "Сервер теле — {actual}. {wanted} өчен server.py файлын яңадан эшләтегез."},
    "model_chosen":    {"en": "\n  → Selected: {label}", "ru": "\n  → Выбрано: {label}",
                        "tt": "\n  → Сайланган модель: {label}"},

    "cfg_key":         {"en": "Record key: [{combo}]", "ru": "Клавиша записи: [{combo}]",
                        "tt": "Яздыру төймәсе: [{combo}]"},
    "cfg_model":       {"en": "Model: {label}", "ru": "Модель: {label}",
                        "tt": "Модель: {label}"},
    "start_key":       {"en": "  Record key : {combo}", "ru": "  Клавиша : {combo}",
                        "tt": "  Яздыру төймәсе : {combo}"},
    "start_model":     {"en": "  Model      : {label}", "ru": "  Модель  : {label}",
                        "tt": "  Модель         : {label}"},
    "start_actions":   {"en": "  K — change key     M — change model     ENTER — start now",
                        "ru": "  K — сменить клавишу   M — сменить модель   ENTER — старт",
                        "tt": "  K — төймәне үзгәртү     M — модельне үзгәртү     ENTER — башлау"},
    "start_countdown": {"en": "\r  starting in {left:.0f}s...   ",
                        "ru": "\r  запуск через {left:.0f} с...   ",
                        "tt": "\r  {left:.0f} с соң эшли башлый…   "},

    "loading_sherpa":  {"en": "Loading GigaAM v3 (ONNX, {threads} threads)...",
                        "ru": "Загружаю GigaAM v3 (ONNX, потоков: {threads})...",
                        "tt": "GigaAM v3 йөкләнә (ONNX, {threads} агым)…"},
    "sherpa_downloading": {
        "en": "\nDownloading the recognition model, {mb:.0f} MB (one time):",
        "ru": "\nСкачиваю модель распознавания, {mb:.0f} МБ (один раз):",
        "tt": "\nСөйләм тану моделе йөкләнә, {mb:.0f} МБ (бер тапкыр):",
    },
    "loading_gigaam":  {"en": "Loading GigaAM v3 {name} on {device}...",
                        "ru": "Загружаю GigaAM v3 {name} ({device})...",
                        "tt": "GigaAM v3 {name} йөкләнә, җайланма — {device}…"},
    "loading_whisper": {"en": "Loading Whisper {name} on {device} ({ct})...",
                        "ru": "Загружаю Whisper {name} ({device}, {ct})...",
                        "tt": "Whisper {name} йөкләнә, җайланма — {device} ({ct})…"},
    "gpu_failed":      {"en": "\n⚠ GPU init failed ({err})",
                        "ru": "\n⚠ Не удалось задействовать видеокарту ({err})",
                        "tt": "\n⚠ GPU эшләмәде ({err})"},
    "gpu_fallback":    {"en": "⚠ Falling back to CPU — recognition will be slower.\n",
                        "ru": "⚠ Переключаюсь на процессор — будет медленнее.\n",
                        "tt": "⚠ CPU кулланыла, сөйләм тану акрынаячак.\n"},
    "torch_no_cuda":   {"en": "\n--gpu was requested but torch {ver} has no CUDA support.",
                        "ru": "\nЗапрошен --gpu, но установленный torch {ver} без поддержки CUDA.",
                        "tt": "\n--gpu сайланган, ләкин torch {ver} CUDA белән эшләми."},
    "torch_replacing": {"en": "Replacing it with the CUDA build (~2.5 GB download).\n",
                        "ru": "Заменяю его на сборку с CUDA (~2.5 ГБ загрузки).\n",
                        "tt": "CUDA версиясенә алыштырыла (якынча 2,5 ГБ йөкләнә).\n"},
    "torch_replaced":  {"en": "\nPyTorch replaced — restart the app.",
                        "ru": "\nPyTorch заменён — запустите программу заново.",
                        "tt": "\nPyTorch алыштырылды. Кушымтаны яңадан эшләтегез."},
    "tf_incompatible": {"en": "\nGigaAM is incompatible with transformers {ver}; "
                              "installing the 4.x line instead.",
                        "ru": "\nGigaAM несовместим с transformers {ver}; "
                              "ставлю версию ветки 4.x.",
                        "tt": "\nGigaAM transformers {ver} белән эшләми. 4.x версиясе урнаштырыла."},
    "tf_downgraded":   {"en": "\nDependency downgraded — restart the app.",
                        "ru": "\nКомпонент заменён — запустите программу заново.",
                        "tt": "\nЭлекке версия урнаштырылды. Кушымтаны яңадан эшләтегез."},

    "loading_filter":  {"en": "\nLoading hallucination filter...",
                        "ru": "\nЗагружаю фильтр галлюцинаций...",
                        "tt": "\nЯлгыш тану фильтры йөкләнә…"},
    "lang_line":       {"en": "Selected detection language: {lang}",
                        "ru": "Язык распознавания: {lang}",
                        "tt": "Сөйләм тану теле: {lang}"},
    "lang_auto":       {"en": "auto-detect", "ru": "автоопределение",
                        "tt": "автоматик билгеләү"},
    "cpu_notice": {
        "en": ("Running on CPU — fast enough (~23x realtime). Add --gpu for ~2.6x\n"
               "more speed, at the cost of a ~2.5 GB CUDA download."),
        "ru": ("Работаю на процессоре — этого достаточно. Флаг --gpu даёт ускорение\n"
               "примерно в 2.6 раза ценой загрузки ~2.5 ГБ."),
        "tt": "CPU кулланыла (сөйләмнән якынча 23 тапкыр тизрәк). --gpu белән тагын 2,6 тапкыр\nтизләтеп була, CUDA өчен якынча 2,5 ГБ йөкләргә кирәк.",
    },
    "mode_line":       {"en": "Mode: {mode}", "ru": "Режим: {mode}",
                        "tt": "Режим: {mode}"},
    "mode_streaming":  {"en": "STREAMING (chunked)", "ru": "ПОТОКОВЫЙ (по кускам)",
                        "tt": "АГЫМ (өлешләп)"},
    "mode_full":       {"en": "FULL (after release)", "ru": "ЦЕЛИКОМ (после отпускания)",
                        "tt": "ТУЛЫ (төймәне җибәргәч)"},
    "ready":           {"en": "Model is ready.", "ru": "Модель готова.",
                        "tt": "Модель әзер."},
    "hold_and_speak":  {"en": "\nHold [{combo}] and speak.",
                        "ru": "\nЗажмите [{combo}] и говорите.",
                        "tt": "\n[{combo}] төймәләрен басып торыгыз һәм сөйләгез."},
    "hint_streaming":  {"en": "Pauses → text is inserted during recording.",
                        "ru": "На паузах текст вставляется прямо во время записи.",
                        "tt": "Тәнәфесләрдә текст яздыру вакытында ук өстәлә."},
    "hint_full":       {"en": "Release → text will be recognized and inserted.",
                        "ru": "Отпустите — текст распознается и вставится.",
                        "tt": "Төймәне җибәргәч, сөйләм танылып текст өстәләчәк."},
    "hint_exit":       {"en": "Ctrl+C — exit.", "ru": "Ctrl+C — выход.",
                        "tt": "Ctrl+C — чыгу."},

    "rec_recording":   {"en": "\n🎙  recording... ", "ru": "\n🎙  запись... ",
                        "tt": "\n🎙  языла… "},
    "rec_empty":       {"en": "(empty)", "ru": "(пусто)",
                        "tt": "(буш)"},
    "rec_too_short":   {"en": "(too short: {sec:.1f}s)", "ru": "(слишком коротко: {sec:.1f} с)",
                        "tt": "(бик кыска: {sec:.1f} с)"},
    "rec_duration":    {"en": "({sec:.1f}s) → ", "ru": "({sec:.1f} с) → ",
                        "tt": "({sec:.1f} с) →"},
    "rec_nothing":     {"en": "(nothing recognized)", "ru": "(ничего не распознано)",
                        "tt": "(берни дә танылмады)"},

    "bye":             {"en": "\nBye.", "ru": "\nПока.",
                        "tt": "\nСау булыгыз."},
    "error_title":     {"en": "  ERROR", "ru": "  ОШИБКА",
                        "tt": "  ХАТА"},
    "dll_hint": {
        "en": ("A Windows library failed to load. Install the Microsoft Visual C++\n"
               "Redistributable and try again:\n"
               "  https://aka.ms/vs/17/release/vc_redist.x64.exe"),
        "ru": ("Не загрузилась системная библиотека Windows. Установите\n"
               "Microsoft Visual C++ Redistributable и запустите снова:\n"
               "  https://aka.ms/vs/17/release/vc_redist.x64.exe"),
        "tt": "Windows китапханәсе йөкләнмәде. Microsoft Visual C++ Redistributable\nурнаштырыгыз да яңадан сынап карагыз:\n  https://aka.ms/vs/17/release/vc_redist.x64.exe",
    },
}


def t(key, **kw):
    text = STRINGS[key].get(UI_LANG) or STRINGS[key]["en"]
    return text.format(**kw) if kw else text
