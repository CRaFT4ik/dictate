"use strict";
const $ = (id) => document.getElementById(id);
const send = (action, fields = {}) => window.ipc.postMessage(JSON.stringify({ action, ...fields }));
const labels = {
  pipDisk: ["Недостаточно места для компонентов модели. Освободите место и повторите.", "Free up space to install model components and retry.", "Модель өчен урын бушатыгыз һәм кабатлагыз."],
  pipProxy: ["Не удалось скачать компоненты модели через прокси. Проверьте SOCKS5.", "Could not download model components through the proxy. Check SOCKS5.", "Модельне прокси аша йөкләп булмады. SOCKS5 көйләүләрен тикшерегез."],
  pipCert: ["Не удалось проверить сертификат сервера при загрузке компонентов модели.", "Could not verify the server certificate while downloading model components.", "Модельне йөкләгәндә сервер сертификатын тикшереп булмады."],
  showLogs: ["Показать логи в Finder", "Show logs in Finder", "Журналны Finder аша күрсәтү"],
  pipDNS: ["Не удалось найти сервер загрузки. Проверьте DNS или прокси.", "Cannot resolve the download server. Check DNS or proxy settings.", "Йөкләү серверы табылмады. DNS яки проксины тикшерегез."],
  pipTimeout: ["Сервер загрузки не ответил вовремя. Повторите загрузку или проверьте прокси.", "Download timed out. Retry or check your proxy.", "Йөкләү вакыты чыкты. Кабатлагыз яки проксины тикшерегез."],
  pipNetwork: ["Загрузка компонентов модели прервалась. Проверьте подключение и повторите.", "Model download interrupted. Check your connection and retry.", "Йөкләү өзелде. Челтәрне тикшерегез һәм кабатлагыз."],
  pipPermission: ["Нет доступа к папке установки компонентов модели.", "Cannot write to the model component folder.", "Модель папкасына язып булмый."],
  speechEdit: ["Ещё языки", "More languages", "Башка телләр"],
  speechMain: ["Основной", "Primary", "Төп"],
  speechFiltered: ["По языкам", "Matching models", "Телләр буенча"],
  speechSearch: ["Найти язык", "Find a language", "Тел эзләү"],
  speechNone: ["Ничего не найдено", "No matches", "Берни дә табылмады"],
  speechNoModel: ["Нет модели для всех выбранных языков.", "No model supports all selected languages.", "Сайланган барлык телләрне дә таный торган модель юк."],
  speechAll: ["Все модели", "All models", "Барлык модельләр"],
  speechSupported: ["Языки пакета", "Pack languages", "Пакет телләре"],
  autoPause: ["При смене языка сделайте паузу.", "Pause when switching languages.", "Телне алыштырганда туктап торыгыз."],
  multilingual: ["GigaAM · 21 язык. Нужен PyTorch. Можно определять язык автоматически.", "GigaAM · 21 languages. Requires PyTorch. Supports automatic language detection.", "GigaAM · 21 тел. PyTorch кирәк. Телне автомат рәвештә таный ала."],
  modelDownload: ["Загрузка", "Download", "Йөкләү"],
  modelStorage: ["На диске", "On disk", "Дискта"],
  modelMemory: ["Оперативная память", "Additional RAM", "Өстәмә оператив хәтер"],
  modelHeavy: ["Требовательная модель", "High memory use", "Күп хәтер кирәк"],
  modelLight: ["Компактная модель", "Compact model", "Җыйнак модель"],
  modelLow: ["Мало свободного места", "Low storage", "Буш урын аз"],
  modelCached: ["На устройстве", "On device", "Җайланмада"],
  modelFits: ["По оценке, памяти достаточно", "Memory looks sufficient", "Хәтер җитәрлек дип көтелә"],
  modelInfo: ["Ресурсы и языки", "Resources and languages", "Ресурслар һәм телләр"],
  appCheck: ["Проверить обновления", "Check for updates", "Яңартуларны тикшерү"],
  appChecking: ["Проверяем…", "Checking…", "Тикшерәбез…"],
  appCurrent: ["Последняя версия", "Up to date", "Соңгы версия"],
  appAvailable: ["Обновление Dictate", "Dictate update", "Dictate яңартуы"],
  appDownload: ["Скачать", "Download", "Йөкләү"],
  appInstall: ["Установить и перезапустить", "Install and restart", "Урнаштырырга һәм яңадан эшләтергә"],
  appPreparing: ["Подготовка…", "Preparing…", "Әзерлибез…"],
  appError: ["Не удалось обновить Dictate", "Update failed", "Яңартып булмады"],
  appLater: ["Пропустить эту версию", "Skip this version", "Бу версияне үткәреп җибәрү"],
  available: ["Доступно обновление модели", "Model update available", "Модель яңартуы бар"],
  update: ["Обновить", "Update", "Яңарту"],
  updating: ["Скачиваем и проверяем обновление…", "Downloading and verifying update…", "Яңарту йөкләнә һәм тикшерелә…"],
  updated: ["Модель обновлена. Сохраните настройки для запуска.", "Model updated. Save settings to start it.", "Модель яңартылды. Эшләтү өчен көйләүләрне саклагыз."],
  updateFailed: ["Не удалось обновить модель", "Model update failed", "Модельне яңартып булмады"],
  preRoll: ["Захватывать 300 мс до нажатия", "Include 300 ms before pressing Record", "Басканчы 300 мс тавышны да язу"],
  preRollHint: [
    "Микрофон остаётся включённым и в трее. Буфер обновляется в памяти.",
    "Keeps the mic on even in the tray. The rolling buffer stays in memory.",
    "Тәрәзә яшерелгәч тә микрофон эшли. Буфер хәтердә генә саклана һәм гел яңара.",
  ],
  buffering: ["Микрофон включён", "Mic on", "Микрофон кабызылган"],
  warmFailed: [
    "Буфер недоступен. Попробуем открыть микрофон при нажатии.",
    "Pre-roll unavailable. Will try to open the mic on press.",
    "Алдан язып булмый. Баскач микрофонны ачып карарбыз.",
  ],
  mic: ["Микрофон", "Microphone", "Микрофон"],
  system: ["По умолчанию в системе", "System default", "Система сайлаган"],
  missingMic: ["Микрофон недоступен. Выберите другой.", "Microphone unavailable. Choose another.", "Микрофонны кулланып булмый. Башкасын сайлагыз."],
  compute: ["Вычисления", "Compute", "Исәпләү"],
  automatic: ["Авто", "Auto", "Авто"],
  fallback: ["GPU недоступен. Распознавание работает на CPU.", "GPU unavailable. Running on CPU.", "GPU эшләми. Сөйләмне CPU таный."],
  test: ["Зажмите для проверки", "Hold to test", "Тикшерү өчен басып торыгыз"],
  testing: ["Говорите · до 10 с", "Speak · up to 10 s", "Сөйләгез · 10 с кадәр"],
  probe: ["Прослушать пробу", "Play test", "Тыңлау"],
  level: ["Уровень микрофона", "Microphone level", "Микрофон дәрәҗәсе"],
  more: ["Развернуть", "Expand", "Җәю"],
  less: ["Свернуть", "Collapse", "Җыю"],
  settings: ["Настройки", "Settings", "Көйләүләр"],
  proxy: ["Прокси SOCKS5", "SOCKS5 proxy", "SOCKS5 прокси"],
  proxyAddress: ["Адрес и порт", "Host and port", "Адрес һәм порт"],
  proxyHint: [
    "Для загрузки и обновления моделей после сохранения. Логин и пароль в адресе сохраняются открытым текстом.",
    "Applies to model downloads and updates after saving. Credentials in the address are stored in plain text.",
    "Саклагач, модельләрне йөкләү һәм яңарту өчен кулланыла. Адреста күрсәтелгән логин һәм серсүз ачык килеш саклана.",
  ],
  invalidProxy: ["Укажите адрес и порт от 1 до 65535, например 127.0.0.1:1080.", "Enter a host and port from 1 to 65535, e.g. 127.0.0.1:1080.", "Адресны һәм 1 дән 65535 кә кадәр портны кертегез, мәсәлән, 127.0.0.1:1080."],
  changeShortcut: ["Изменить горячую клавишу", "Change shortcut", "Төймәләр тезмәсен үзгәртү"],
  captureHint: ["Для кнопки мыши наведите курсор на поле и нажмите её.", "For a mouse shortcut, press the button over this field.", "Тычкан төймәсен билгеләү өчен аны шушы кыр өстендә басыгыз."],
  shortcut: ["Горячая клавиша", "Shortcut", "Төймәләр тезмәсе"],
  autostart: ["Запускать при входе в систему", "Start at login", "Системага кергәндә эшләтү"],
  autostartUnavailable: ["Не удалось проверить автозапуск.", "Could not check login settings.", "Автоматик эшләтүне тикшереп булмады."],
  autostartFailed: ["Не удалось изменить автозапуск. Проверьте права пользователя.", "Could not change login settings. Check your account permissions.", "Автоматик эшләтүне үзгәртеп булмады. Кулланучы хокукларын тикшерегез."],
  invalidShortcut: ["Выберите сочетание с ⌃, ⌥ или ⌘, например ⌃⇧Space.", "Choose a shortcut with ⌃, ⌥ or ⌘, such as ⌃⇧Space.", "⌃, ⌥ яки ⌘ булган тезмәне сайлагыз, мәсәлән, ⌃⇧Space."],
  shortcutUnavailable: ["Это сочетание занято или недоступно. Выберите другое.", "Shortcut in use or unavailable. Choose another.", "Бу тезмә кулланыла яки эшләми. Башкасын сайлагыз."],
  copyFailed: ["Не удалось скопировать. Текст доступен в истории.", "Could not copy. The text is in history.", "Күчереп алып булмады. Текст тарихта сакланды."],
  toClipboard: ["затем ⌘V", "then ⌘V", "аннары ⌘V"],
  toApp: ["автовставка", "auto-paste", "автоматик өстәү"],
  model: ["Модель распознавания", "Speech model", "Сөйләм моделе"],
  language: ["Язык интерфейса", "Interface language", "Интерфейс теле"],
  history: ["История", "History", "Тарих"],
  clear: ["Очистить историю", "Clear history", "Тарихны чистарту"],
  clearQ: ["Очистить историю?", "Clear history?", "Тарихны чистартыргамы?"],
  clearNote: [
    "Все фразы и аудиозаписи будут удалены.",
    "All transcripts and recordings will be deleted.",
    "Барлык текстлар һәм тавыш язмалары бетереләчәк.",
  ],
  cancel: ["Отменить запись", "Cancel recording", "Яздыруны кире кагу"],
  back: ["Отмена", "Cancel", "Кире кагу"],
  save: ["Сохранить", "Save", "Саклау"],
  close: ["Закрыть", "Close", "Ябу"],
  local: ["Локально", "On device", "Җайланмада"],
  ready: ["Начать запись", "Start recording", "Яздыра башлау"],
  recording: ["Идёт запись", "Recording", "Яздырыла"],
  stop: ["Завершить запись", "Finish recording", "Яздыруны туктату"],
  loading: ["Подготовка модели", "Preparing model", "Модель әзерләнә"],
  downloading: ["Скачиваем модель", "Downloading model", "Модель йөкләнә"],
  localModel: ["Запускаем модель", "Starting model", "Модель эшләтелә"],
  waiting: ["Подготовка", "Getting ready", "Әзерлек бара"],
  processing: ["Распознаём речь", "Transcribing", "Сөйләм таныла"],
  setup: ["Выберите модель", "Select a model", "Модель сайлагыз"],
  error: ["Ошибка запуска", "Startup error", "Эшләтү хатасы"],
  failed: ["Не удалось запустить Dictate", "Dictate could not start", "Dictate кушымтасын эшләтеп булмады"],
  startHint: ["Нажмите на микрофон или удерживайте", "Click the mic or hold", "Микрофонга басыгыз яки басып торыгыз"],
  recordHint: ["Нажмите на квадрат для остановки", "Click the square to stop", "Туктату өчен квадратка басыгыз"],
  release: ["Отпустите клавиши для завершения", "Release the shortcut to finish", "Тәмамлау өчен төймәләрне җибәрегез"],
  loadHint: ["Проверяем файлы на устройстве", "Checking local files", "Җайланмадагы файллар тикшерелә"],
  localHint: ["Используем файлы с диска", "Using local model files", "Җайланмадагы модель кулланыла"],
  downloadHint: ["Скачиваем недостающие файлы", "Downloading missing files", "Җитмәгән файллар йөкләнә"],
  workHint: ["Обработка на этом устройстве", "Processing on this device", "Бу җайланмада эшкәртелә"],
  setupHint: ["Откройте настройки, чтобы начать", "Open settings to begin", "Башлау өчен көйләүләрне ачыгыз"],
  search: ["Поиск по истории", "Search history", "Тарихтан эзләү"],
  empty: ["Здесь появятся ваши фразы", "Your transcripts will appear here", "Текстлар монда күренәчәк"],
  emptyHint: [
    "Запишите первую фразу, чтобы увидеть текст и послушать свой голос.",
    "Record a phrase to see the text and hear your voice.",
    "Текстны күрү һәм тавышыгызны ишетү өчен бер гыйбарә әйтеп яздырыгыз.",
  ],
  none: ["Ничего не найдено", "No matches", "Берни дә табылмады"],
  other: ["Попробуйте другой запрос", "Try a different search", "Башкача эзләп карагыз"],
  today: ["Сегодня", "Today", "Бүген"],
  yesterday: ["Вчера", "Yesterday", "Кичә"],
  play: ["Прослушать", "Play", "Тыңлау"],
  playing: ["Остановить", "Stop", "Туктату"],
  copy: ["Скопировать", "Copy", "Күчереп алу"],
  copied: ["Текст скопирован", "Text copied", "Текст күчерелде"],
  delete: ["Удалить", "Delete", "Бетерү"],
  keep: ["Сохранять историю на устройстве", "Save history on this device", "Тарихны бу җайланмада саклау"],
  privacy: [
    "До 100 фраз. Аудио последних 10 фраз хранится в памяти до выхода.",
    "Up to 100 transcripts. The last 10 clips stay in memory until exit.",
    "100 гә кадәр текст. Соңгы 10 язма кушымта ябылганчы хәтердә кала.",
  ],
  forget: [
    "После сохранения история на диске будет удалена. Текст останется до выхода.",
    "Saving will delete history from disk. Text will stay in memory until exit.",
    "Саклагач, тарих дисктан бетереләчәк. Текстлар кушымта ябылганчы хәтердә калачак.",
  ],
  keyNote: [
    "Нажмите на поле, затем зажмите сочетание клавиш или кнопку мыши.",
    "Click the field, then press a shortcut or mouse button.",
    "Кырга басыгыз, аннары төймәләр тезмәсенә яки тычкан төймәсенә басыгыз.",
  ],
  listen: ["Жду сочетание…  Esc — отмена", "Press a shortcut…  Esc to cancel", "Төймәләргә басыгыз…  Esc — кире кагу"],
  whisper: [
    "Мультиязычная модель. В режиме «Авто» использует доступную NVIDIA.",
    "Multilingual. Auto prefers NVIDIA.",
    "Күптелле модель. Автоматик режимда NVIDIA сайлана.",
  ],
  gigaam: [
    "Русская речь. В режиме «Авто» работает на CPU. Для GPU нужна сборка PyTorch с CUDA.",
    "Russian speech. Auto uses CPU. GPU requires PyTorch with CUDA.",
    "Русча сөйләм. Автоматик режимда CPU кулланыла. GPU өчен CUDA белән PyTorch кирәк.",
  ],
  sherpa: ["Русская речь. Лёгкая модель для процессора.", "Russian speech. Lightweight CPU model.", "Русча сөйләм. Процессор өчен җиңел модель."],
  retry: ["Повторить", "Retry", "Кабатлау"],
  restart: ["Перезапустить", "Restart", "Яңадан эшләтү"],
  restartFailed: ["Не удалось перезапустить Dictate. Закройте приложение через ⌘Q и откройте снова.", "Couldn’t restart Dictate. Quit with ⌘Q and open it again.", "Dictate яңадан эшләмәде. ⌘Q белән ябыгыз да яңадан ачыгыз."],
  short: [
    "Слишком короткая запись. Удерживайте клавиши чуть дольше.",
    "Recording too short. Hold the shortcut a little longer.",
    "Язма бик кыска. Төймәләрне озаграк басып торыгыз.",
  ],
  silent: ["Речь не распознана. Попробуйте ещё раз.", "No speech detected. Try again.", "Сөйләм танылмады. Кабатлап карагыз."],
  storage: ["Не удалось сохранить историю на диске.", "Could not save history to disk.", "Тарихны дискка саклап булмады."],
  pasteFailed: [
    "Не удалось вставить весь текст. Скопируйте фразу из истории.",
    "Could not insert the full text. Copy it from history.",
    "Текстны тулысынча өстәп булмады. Аны тарихтан күчереп алыгыз.",
  ],
  saveHint: ["В историю", "Save to history", "Тарихка"],
  auto: ["Вставка по горячей клавише", "Paste via shortcut", "Төймә белән өстәү"],
};
const isMac = navigator.platform.includes("Mac");
if (isMac) {
  $("showLogs").hidden = false;
  $("showLogs").onclick = () => send("showLogs");
  $("compute").querySelector('[value="gpu"]').remove();
  labels.recordHintMac = ["Нажмите на микрофон для записи в историю", "Click the mic to record to history", "Тарихка яздыру өчен микрофонга басыгыз"];
  labels.whisper = ["Мультиязычная модель для CPU.", "Multilingual CPU model.", "CPU өчен күптелле модель."];
  labels.gigaam = ["Русская речь. Распознавание на CPU.", "Russian speech. Runs on CPU.", "Русча сөйләм. CPU кулланыла."];
  labels.hold = ["Удерживайте", "Hold", "Басып торыгыз"];
  labels.requestAccess = ["Запросить доступ", "Request access", "Рөхсәт сорау"];
  labels.openMicrophone = ["Микрофон", "Microphone", "Микрофон"];
  labels.pasteRestart = [
    "Доступ выдан. Перезапустите Dictate, чтобы включить автовставку.",
    "Access granted. Restart Dictate to enable automatic paste.",
    "Рөхсәт бирелде. Автоматик өстәүне кабызу өчен Dictate кушымтасын яңадан эшләтегез.",
  ];
  labels.micPermission = [
    "Разрешите Dictate доступ к микрофону в Системных настройках → Конфиденциальность и безопасность.",
    "Allow microphone access in System Settings → Privacy & Security.",
    "Система көйләүләрендә «Хосусыйлык һәм иминлек» бүлегендә Dictate өчен микрофонга рөхсәт бирегез.",
  ];
  labels.pasteTargetChanged = [
    "Активное приложение сменилось или недоступно. Фраза сохранена в истории.",
    "The active app changed or is unavailable. The text is in history.",
    "Актив кушымта үзгәрде яки эшләми. Текст тарихта сакланды.",
  ];
  labels.pasteClipboardChanged = [
    "Буфер обмена изменился во время вставки. Фраза сохранена в истории.",
    "The clipboard changed during paste. The text is in history.",
    "Өстәгәндә алмашу буферы үзгәрде. Текст тарихта сакланды.",
  ];
  labels.pasteHeld = [
    "Клавиши всё ещё нажаты. Отпустите их и нажмите ⌘V.",
    "Keys are still pressed. Release them and press ⌘V.",
    "Төймәләр һаман басылган. Аларны җибәрегез дә ⌘V төймәләренә басыгыз.",
  ];
  labels.pasteUnsupported = [
    "Не удалось вставить текст в это поле. Текст в буфере, нажмите ⌘V.",
    "Could not insert text into this field. Press ⌘V to paste from the clipboard.",
    "Бу кырга текстны өстәп булмады. Буфердан өстәү өчен ⌘V төймәләренә басыгыз.",
  ];
  labels.pastePermission = [
    "macOS не разрешила этой копии Dictate управлять вводом. Текст копируется в буфер.",
    "macOS has not allowed this copy of Dictate to control input. Text is copied to the clipboard.",
    "macOS бу Dictate нөсхәсенә кертү белән идарә итәргә рөхсәт бирмәде. Текст алмашу буферына күчә.",
  ];
}
const languages = ["ru", "en", "tt"];
let lang = 0,
  state = { mode: "waiting", history: [], config: {} },
  draft = [],
  binding = false,
  openedSetup = false,
  toastTimer,
  lastHistory = null;
const t = (k) => labels[k]?.[lang] ?? k;
const pad = (n) => String(n).padStart(2, "0");
const duration = (s) => pad(Math.floor(s / 60)) + ":" + pad(Math.floor(s % 60));
const keyName = (k) =>
  ({
    ctrl: isMac ? "⌃" : "Ctrl",
    ctrl_l: "Ctrl",
    shift: isMac ? "⇧" : "Shift",
    alt: isMac ? "⌥" : "Alt",
    space: "Space",
    cmd: isMac ? "⌘" : "Cmd",
    windows: "Win",
    right: "RMB",
    middle: "MMB",
    x: "X1",
    x2: "X2",
  })[k] || k.toUpperCase();
const combo = (keys) => (keys || []).map((k) => keyName(k.key)).join(" + ");
function icon(name) {
  return '<svg aria-hidden="true"><use href="#' + name + '"/></svg>';
}
function tip(el, text) {
  el.title = text;
  el.setAttribute("aria-label", text);
}
function locale(value) {
  lang = Math.max(0, languages.indexOf(value));
  document.documentElement.lang = languages[lang];
  document.querySelectorAll("[data-i]").forEach((el) => (el.textContent = t(el.dataset.i)));
  document.querySelectorAll("[data-tip]").forEach((el) => tip(el, t(el.dataset.tip)));
  $("query").placeholder = t("search");
  $("query").setAttribute("aria-label", t("search"));
  renderRelease();
}
function element(parent, tag, txt, cls) {
  const el = document.createElement(tag);
  if (cls) el.className = cls;
  if (txt !== undefined) el.textContent = txt;
  parent.append(el);
  return el;
}
function action(parent, glyph, key, fn, cls, show = false) {
  const el = element(parent, "button", undefined, cls);
  el.innerHTML = icon(glyph);
  if (show) el.append(t(key));
  tip(el, t(key));
  el.onclick = fn;
  el.disabled = ["recording", "processing", "loading"].includes(state.mode);
  return el;
}
const expanded = new Set();
function fitRows() {
  const rows = [...document.querySelectorAll("article")];
  const overflow = rows.map((row) => {
    const p = row.querySelector("p");
    return p.scrollHeight > p.clientHeight + 1 || row.classList.contains("open");
  });
  rows.forEach((row, i) => (row.querySelector(".expand").hidden = !overflow[i]));
}
new ResizeObserver(fitRows).observe($("list"));
let renderedHistory;
function historyList() {
  const q = $("query").value.trim().toLowerCase();
  const list = $("list");
  const busy = ["processing", "recording", "loading"].includes(state.mode);
  $("clear").disabled = !state.history.length || busy;
  // Recording and processing change button availability, not transcript contents.
  const key = JSON.stringify([
    q, lang, new Date().toDateString(), state.playing, state.playable, state.history.map(r => r.id),
  ]);
  if (renderedHistory === key) {
    for (const button of list.querySelectorAll(".tools button, .play")) {
      if (button.disabled !== busy) button.disabled = busy;
    }
    return;
  }
  renderedHistory = key;
  const items = state.history.filter((r) => r.text.toLowerCase().includes(q));
  $("count").textContent = items.length;
  const fragment = document.createDocumentFragment();
  if (!items.length) {
    const empty = element(fragment, "div", undefined, "empty");
    empty.innerHTML = icon(q ? "search" : "clock");
    element(empty, "strong", t(q ? "none" : "empty"));
    element(empty, "p", t(q ? "other" : "emptyHint"));
  }
  let day;
  const now = new Date(),
    prev = new Date();
  prev.setDate(prev.getDate() - 1);
  for (const item of items) {
    const date = new Date(item.id);
    if (day !== date.toDateString()) {
      day = date.toDateString();
      const label =
        day === now.toDateString()
          ? t("today")
          : day === prev.toDateString()
            ? t("yesterday")
            : date.toLocaleDateString(languages[lang], {
                day: "numeric",
                month: "long",
                year: "numeric",
              });
      element(fragment, "div", label, "group");
    }
    const card = element(fragment, "article"),
      meta = element(card, "div", undefined, "meta");
    element(meta, "time", pad(date.getHours()) + ":" + pad(date.getMinutes()));
    element(meta, "span", duration(item.duration));
    const slot = element(card, "div", undefined, "slot");
    if (state.playable?.includes(item.id)) {
      const on = state.playing === item.id;
      action(
        slot,
        on ? "stop" : "play",
        on ? "playing" : "play",
        () => send("play", { id: item.id }),
        "play",
      ).classList.toggle("active", on);
    }
    const body = element(card, "div", undefined, "body");
    element(body, "p", item.text);
    const toggle = element(body, "button", undefined, "expand");
    function expand(value) {
      card.classList.toggle("open", value);
      toggle.setAttribute("aria-expanded", String(value));
      toggle.textContent = t(value ? "less" : "more");
    }
    toggle.onclick = () => {
      if (expanded.has(item.id)) expanded.delete(item.id);
      else expanded.add(item.id);
      expand(expanded.has(item.id));
      fitRows();
    };
    expand(expanded.has(item.id));
    const tools = element(card, "div", undefined, "tools");
    action(tools, "copy", "copy", () => send("copy", { id: item.id }));
    action(tools, "bin", "delete", () => send("delete", { id: item.id }), "delete");
  }
  const top = list.scrollTop;
  list.replaceChildren(fragment);
  fitRows();
  list.scrollTop = state.history[0]?.id === lastHistory ? top : 0;
  lastHistory = state.history[0]?.id;
}
function renderRelease() {
  const update = state.appUpdate;
  const busy = ["loading", "processing", "recording"].includes(state.mode);
  for (const id of ["release", "releaseSettings"]) {
    const row = $(id);
    const settings = id === "releaseSettings";
    row.hidden = !update || (!settings && (busy || update.hidden ||
      (!update.next && update.status !== "preparing")));
    if (row.hidden) continue;
    const { build, status, next, percent } = update;
    const message = {
      checking: t("appChecking"), current: t("appCurrent"), failed: t("appError"),
      preparing: t("appPreparing"), downloading: t("appAvailable") + " · " + percent + "%",
    }[status] || (next ? t("appAvailable") : "Dictate");
    const text = message + " · Build " + (next || build);
    if (row.dataset.status === status && row.dataset.lang === String(lang) && row.dataset.busy === String(busy)) {
      row.firstChild.textContent = text;
      continue;
    }
    Object.assign(row.dataset, { status, lang, busy });
    row.replaceChildren();
    element(row, "span", text);
    const button = (operation, title) => {
      const btn = element(row, "button", title);
      btn.type = "button";
      btn.disabled = busy;
      btn.onclick = () => send("appUpdate", { operation });
      return btn;
    };
    if (status === "ready") button("install", t("appInstall"));
    else if (status === "available") button("download", t("appDownload"));
    else if (!["checking", "preparing", "downloading"].includes(status)) {
      button("check", t("appCheck"));
      if (status === "failed") button("website", "GitHub");
    }
    if (!settings && !["downloading", "preparing"].includes(status)) tip(button("dismiss", "×"), t("appLater"));
  }
}

function render() {
  renderRelease();
  const { config: c, mode, models = {}, message } = state;
  document.body.dataset.mode = mode;
  const rec = mode === "recording",
    busy = rec || mode === "processing" || mode === "loading" || mode === "waiting";
  const model = Object.values(models).find((m) => m[0] === c.backend && m[1] === c.model_name)
    || Object.values(models).find((m) => m[0] === c.backend);
  $("badge").textContent =
    t(mode === "ready" ? (state.buffering ? "buffering" : "local") : mode) +
    (mode === "ready" && state.device ? " · " + (state.device === "cuda" ? "GPU" : "CPU") : "");
  $("record").disabled = !["ready", "recording"].includes(mode);
  $("record").innerHTML = icon(rec ? "stop" : "mic");
  tip($("record"), t(rec ? "stop" : "ready"));
  $("cancel").hidden = !rec;
  const loadPhase = mode === "loading" ? state.loadPhase : null;
  $("prompt").textContent = t(
    loadPhase === "downloading" ? "downloading" : loadPhase === "local" ? "localModel" : mode,
  );
  const shortcut = combo(c.keys).replaceAll(" ", "\u00a0");
  let readyHint = t("startHint") + " " + shortcut;
  if (isMac) {
    const destination = state.permission ? "toClipboard" : "toApp";
    readyHint = state.shortcutError ? t("recordHintMac") : t("hold") + " " + shortcut + " · " + t(destination);
  }
  $("hint").textContent =
    mode === "ready"
      ? readyHint
      : rec
        ? t(state.byKey ? "release" : "recordHint")
        : t(
            {
              waiting: "workHint",
              setup: "setupHint",
              error: "setupHint",
              processing: "workHint",
              loading: loadPhase === "downloading" ? "downloadHint" : loadPhase === "local" ? "localHint" : "loadHint",
            }[mode],
          );
  for (const id of ["engine", "shortcut", "settings"]) $(id).disabled = busy || !state.models;
  $("engine").querySelector("span").textContent = model
    ? (model[0] === "tinyasr" ? "TinyASR" : model[2].replace(" (PyTorch)", "").replace(" (ONNX)", " ONNX")) +
      (c.speech_language === "auto" ? " · " + t("automatic") : c.speech_language ? " · " + c.speech_language.toUpperCase() : "")
    : t("model");
  $("shortcut").replaceChildren();
  for (const [i, key] of (c.keys || []).entries()) {
    if (i) $("shortcut").append("+");
    element($("shortcut"), "kbd", keyName(key.key));
  }
  const alert = message || state.shortcutError || state.permission;
  $("alert").hidden = !alert;
  $("alert").querySelector("span").textContent = alert ? t(alert) : "";
  permissionAction($("alert"), state.event === "fatal" && alert !== "micPermission" ? "fatal" : alert, busy);
  if ($("prefs").open) showAccessNotice();
  $("retry").hidden = mode !== "error" || !state.models;
  $("dismiss").hidden = mode === "error" || !message;
  historyList();
  if (mode === "setup" && !openedSetup && !$("prefs").open) {
    openedSetup = true;
    settings();
  }
  animate();
}
let speechChoices = [], allPacks = false, deviceSpace = {}, selectedModel, pickingPrimary = false;

function initSpeech(config) {
  const cat = state.catalog;
  const previous = Object.keys(state.models).find((key) => {
    const [backend, name] = state.models[key];
    return backend === config.backend && name === config.model_name;
  });
  const system = (navigator.languages || [navigator.language]).map(tag => {
    const base = tag.split("-")[0].toLowerCase();
    return [tag, base, Object.keys(cat.names).find(code => code.startsWith(base + "-"))]
      .find(code => cat.names[code]);
  });
  const primary = [config.speech_language, ...system, config.locale, cat.default, "en"]
    .find(code => cat.names[code]);
  speechChoices = (config.speech_languages || []).filter(code => cat.names[code]);
  if (!speechChoices.length) speechChoices = [primary];
  // Migrate a previously fixed decoder that differed from the old search filter.
  if (previous && !cat.models[previous].codes.some(c => speechChoices.includes(c))) {
    speechChoices = [cat.models[previous].codes.includes(primary) ? primary : cat.models[previous].codes[0]];
  }
  allPacks = false;
  $("speechPicker").hidden = true;
  $("modelDetails").open = false;
  renderSpeechChips();
  renderModels(previous);
}

function modelInfo(id) {
  const cat = state.catalog, model = cat.models[id], plan = tinyPlan(id);
  const packs = plan ? plan.packs : [id];
  const codes = [...new Set(packs.flatMap(key => cat.models[key].codes))];
  const matched = speechChoices.filter(code => codes.includes(code));
  const size = model.size + (plan ? cat.detector[0] : 0);
  const disk = model.disk + (plan ? cat.detector[1] : 0);
  return {
    ...model, codes, matched, plan, packs,
    size: packs.slice(1).reduce((sum, key) => sum + cat.models[key].size - cat.vad[0], size),
    disk: packs.slice(1).reduce((sum, key) => sum + cat.models[key].disk - cat.vad[1], disk),
    speech: matched.length > 1 && (model.auto || plan) ? "auto" : matched[0] || codes[0],
  };
}

function renderModels(previous) {
  const list = $("models"), cat = state.catalog;
  let rows = Object.keys(state.models).map(id => ({ id, ...modelInfo(id) }))
    .filter(row => allPacks || row.matched.length === speechChoices.length)
    .sort((a, b) => b.matched.length - a.matched.length ||
      Number(b.matched.includes(speechChoices[0])) - Number(a.matched.includes(speechChoices[0])) ||
      a.size - b.size);
  if (!allPacks) {
    // Offer one combined TinyASR download only when no single pack covers the selection.
    const bundle = rows.find(row => row.packs.length > 1 && cat.models[row.id].codes.includes(speechChoices[0]));
    const single = rows.some(row => row.packs.length === 1 && state.models[row.id][0] === "tinyasr");
    rows = rows.filter(row => row.packs.length === 1 || (!single && row === bundle));
  }
  selectedModel = rows.find(row => row.id === previous)?.id || rows[0]?.id;
  list.replaceChildren();
  if (!selectedModel) element(list, "small", t("speechNoModel"));
  for (const { id, codes, size, matched, packs } of rows) {
    const [backend, , name] = state.models[id];
    const row = element(list, "label");
    const radio = element(row, "input");
    radio.type = "radio";
    radio.name = "speechModel";
    radio.value = id;
    radio.checked = selectedModel === id;
    const body = element(row, "span");
    element(body, "strong", packs.length > 1 ? "TinyASR × " + packs.length : backend === "tinyasr" ? "TinyASR" : name);
    const ordered = [...new Set([...matched, ...["en", "ru", "tt", "es", "de"].filter(c => codes.includes(c)), ...codes])];
    const names = ordered.map(c => cat.names[c]);
    const caption = names.slice(0, 4).join(" · ") + (names.length > 4 ? "  +" + (names.length - 4) : "");
    element(body, "small", caption).title = names.join(", ");
    element(row, "span", sizeLabel(size), "modelSize");
    radio.onchange = () => {
      selectedModel = id;
      if (!matched.length) {
        speechChoices = [codes[0]];
        renderSpeechChips();
        renderSpeechResults();
        renderModels(id);
      }
      $("compute").value = "auto";
      syncForm();
      checkSelectedModel();
    };
  }
  if ($("prefs").open) revealSelectedModel();
}
function revealSelectedModel() {
  if (!selectedModel) return;
  const list = $("models");
  list.scrollTop = list.querySelector(":checked").parentElement.offsetTop;
}
// Match catalog.tiny_plan so the user sees the complete download before saving.
function tinyPlan(id) {
  const models = state.catalog.models;
  if (state.models[id][0] !== "tinyasr") return null;
  const codes = speechChoices.filter(code => models[id].codes.includes(code));
  if (!codes.length) return null;
  const packs = new Set([id]);
  for (const code of speechChoices) {
    if (codes.includes(code)) continue;
    const owner = Object.keys(models).find(key => state.models[key][0] === "tinyasr" && models[key].codes.includes(code));
    if (owner) {
      packs.add(owner);
      codes.push(code);
    }
  }
  return codes.length > 1 ? { codes, packs: [...packs] } : null;
}
function changeSpeech() {
  allPacks = false;
  $("speechPicker").hidden = true;
  renderSpeechChips();
  renderModels(selectedModel);
  syncForm();
  checkSelectedModel();
}

function openLanguages(primary) {
  const picker = $("speechPicker");
  picker.hidden = !picker.hidden && primary === pickingPrimary;
  pickingPrimary = primary;
  renderSpeechChips();
  if (!picker.hidden) {
    $("speechSearch").value = "";
    renderSpeechResults();
    $("speechSearch").focus();
  }
}

function renderSpeechChips() {
  const container = $("speechChips");
  container.replaceChildren();
  speechChoices.forEach((code, index) => {
    const name = state.catalog.names[code];
    const chip = element(container, "button", index ? name + "  ×" : t("speechMain") + ": " + name + "  ▾");
    chip.type = "button";
    if (!index) {
      chip.title = t("speechMain");
      chip.setAttribute("aria-expanded", String(!$("speechPicker").hidden && pickingPrimary));
      chip.onclick = () => openLanguages(true);
    } else chip.onclick = () => {
      speechChoices = speechChoices.filter(c => c !== code);
      changeSpeech();
    };
  });
  const add = element(container, "button", "+ " + t("speechEdit"));
  add.type = "button";
  add.setAttribute("aria-expanded", String(!$("speechPicker").hidden && !pickingPrimary));
  add.onclick = () => openLanguages(false);
  $("speechAll").textContent = t(allPacks ? "speechFiltered" : "speechAll");
  $("speechSearch").placeholder = t("speechSearch");
  $("speechSearch").setAttribute("aria-label", t("speechSearch"));
}
$("speechAll").onclick = () => {
  allPacks = !allPacks;
  $("speechPicker").hidden = true;
  renderSpeechChips();
  renderModels(selectedModel);
  syncForm();
  checkSelectedModel();
};

function renderSpeechResults() {
  if ($("speechPicker").hidden) return;
  const cat = state.catalog, results = $("speechResults");
  const query = $("speechSearch").value.trim().toLowerCase();
  const fragment = document.createDocumentFragment();
  const rank = ([code, name]) => {
    const words = [code, name, ...(cat.search[code] || "").split(" ")].map(v => v.toLowerCase());
    return words.includes(query) ? 0 : words.some(v => v.startsWith(query)) ? 1 : 2;
  };
  const options = Object.entries(cat.names);
  if (query) options.sort((a, b) => rank(a) - rank(b));
  for (const [code, name] of options) {
    if (!pickingPrimary && speechChoices.includes(code)) continue;
    if (!(code + " " + name + " " + cat.search[code]).toLowerCase().includes(query)) continue;
    const row = element(fragment, "button");
    row.type = "button";
    element(row, "span", name);
    element(row, "small", code);
    row.onclick = () => {
      if (pickingPrimary) {
        const rest = speechChoices.includes(code) ? speechChoices : speechChoices.slice(1);
        speechChoices = [code, ...rest.filter(c => c !== code)];
      } else speechChoices.push(code);
      changeSpeech();
    };
  }
  if (!fragment.childNodes.length) element(fragment, "small", t("speechNone"));
  results.replaceChildren(fragment);
}
$("speechSearch").oninput = renderSpeechResults;
$("speechSearch").onkeydown = ev => {
  if (ev.key === "Enter") {
    ev.preventDefault();
    $("speechResults").querySelector("button")?.click();
  } else if (ev.key === "Escape") {
    ev.preventDefault();
    openLanguages(pickingPrimary);
  }
};
function sizeLabel(bytes) {
  const gb = bytes >= 1e9;
  return (bytes / (gb ? 1e9 : 1e6)).toLocaleString(languages[lang], { maximumFractionDigits: gb ? 2 : 1 }) +
    (gb ? " GB" : " MB");
}
function showSpeechInfo() {
  $("modelDetails").hidden = !selectedModel;
  if (!selectedModel) {
    $("modelNote").hidden = true;
    return;
  }
  const cat = state.catalog, id = selectedModel, info = modelInfo(id);
  const backend = state.models[id][0];
  const summary = $("modelSummary");
  const { size, disk, plan, packs } = info;
  const cached = (!plan || deviceSpace.detector) && packs.every(key => deviceSpace.cached?.includes(key));
  $("modelNote").textContent = plan ? t("autoPause") : "";
  $("modelNote").hidden = !plan;
  const low = deviceSpace.free && deviceSpace.free < disk && !cached;
  const budget = info.reserve && deviceSpace.ram && deviceSpace.ram / info.reserve;
  const heavy = budget && budget < 1.5;
  summary.dataset.warning = String(!!(low || heavy));
  summary.textContent = t(low ? "modelLow" : heavy ? "modelHeavy" : budget ? "modelFits" : backend === "tinyasr" ? "modelLight" : "modelInfo");
  if (cached) summary.textContent += " · " + t("modelCached");
  const specs = $("modelSpecs");
  specs.replaceChildren();
  element(specs, "div", t("modelDownload") + " · " + sizeLabel(size));
  element(specs, "div", t("modelStorage") + " · " + sizeLabel(disk));
  if (info.reserve) element(specs, "div", t("modelMemory") + " · ≈ " + sizeLabel(info.reserve));
  element(specs, "div", t("speechSupported") + " · " + info.codes.length);
  $("modelLanguages").textContent = info.codes.map(code => cat.names[code]).join(" · ");
  if (plan) element(specs, "div", packs.map(key => state.models[key][1].toUpperCase()).join(" + "));
  if (backend !== "tinyasr") element(specs, "div", t(backend));
  $("computeOptions").hidden = $("compute").disabled;
}

function settings() {
  if (!state.models || $("prefs").open) return;
  const c = state.config;
  initSpeech(c);
  $("language").value = languages[lang];
  $("keep").checked = c.keep;
  $("autostart").disabled = true;
  $("autostartError").hidden = true;
  $("keyError").hidden = !state.shortcutError;
  $("keyError").textContent = t(state.shortcutError || "");
  $("proxyAddress").value = (c.proxy || "").replace(/^socks5h?:\/\//i, "");
  $("useProxy").checked = !!c.proxy;
  updateProxyForm();
  $("preRoll").checked = !!c.pre_roll;
  $("compute").value = c.compute || "auto";
  populateDevices([]);
  resetProbe();
  draft = c.keys;
  binding = false;
  syncForm();
  send("pause", { value: true });
  $("prefs").showModal();
  revealSelectedModel();
  checkSelectedModel();
}
let updateState = "";
function showUpdate(status) {
  updateState = status;
  const row = $("modelUpdate");
  const button = $("updateModel");
  row.hidden = !["available", "updating", "updated", "failed"].includes(status);
  row.dataset.status = status;
  row.querySelector("span").textContent = t(status === "failed" ? "updateFailed" : status);
  button.hidden = !["available", "failed"].includes(status);
  button.textContent = t(status === "failed" ? "retry" : "update");
  $("form").querySelector(".primary").disabled = !selectedModel || status === "updating";
  $("shortcutNotice").querySelector("button").disabled = status === "updating";
}
function checkSelectedModel() {
  showUpdate("");
  if (selectedModel) send("checkModel", { model: selectedModel });
}
$("updateModel").onclick = () => {
  showUpdate("updating");
  send("updateModel", { model: selectedModel });
};
function showAccessNotice() {
  const notice = $("shortcutNotice");
  notice.hidden = !state.permission;
  if (!notice.hidden) {
    notice.querySelector("span").textContent = t(state.permission);
    permissionAction(notice, state.permission, updateState === "updating");
  }
}
function syncForm() {
  $("compute").disabled = !selectedModel || isMac || ["sherpa", "tinyasr"].includes(state.models[selectedModel][0]);
  if ($("compute").disabled) $("compute").value = "cpu";
  showSpeechInfo();
  showAccessNotice();
  $("privacy").textContent = t($("keep").checked ? "privacy" : "forget");
  $("keys").textContent = binding ? (combo(modifiers) || t("listen")) : combo(draft);
  $("keys").classList.toggle("listening", binding);
  $("keyNote").dataset.i = binding ? "captureHint" : "keyNote";
  $("keyNote").textContent = t($("keyNote").dataset.i);
}
let modifiers = [];
function beginBinding() {
  // WebKit does not always focus a clicked button. Keep scrolling independent of focus.
  $("keys").focus({ preventScroll: true });
  $("keyError").hidden = true;
  modifiers = [];
  binding = true;
  syncForm();
}
$("keys").onclick = beginBinding;
$("keys").onblur = () => {
  binding = false;
  syncForm();
};
function capture(e, mouse) {
  if (!binding) return;
  e.preventDefault();
  e.stopPropagation();
  if (e.repeat) return;
  if (e.key === "Escape") {
    binding = false;
    syncForm();
    return;
  }
  const keys = [];
  const win = navigator.platform.includes("Win");
  for (const [flag, key] of [
    ["ctrlKey", "ctrl"],
    ["altKey", "alt"],
    ["shiftKey", "shift"],
    ["metaKey", win ? "windows" : "cmd"],
  ]) {
    if (e[flag]) keys.push({ type: "keyboard", key });
  }
  if (mouse) {
    const key = ["", "middle", "right", win ? "x" : "x1", "x2"][e.button];
    if (!key) return;
    keys.push({ type: "mouse", key });
  } else {
    if (["Control", "Shift", "Alt", "Meta"].includes(e.key)) {
      if (isMac) {
        modifiers = keys;
        syncForm();
      }
      return;
    }
    const key =
      { Space: "space", Enter: "enter", Tab: "tab", Backspace: "backspace" }[e.code] ||
      (/^Key[A-Z]$/.test(e.code) ? e.code.slice(3).toLowerCase() :
        /^Digit[0-9]$/.test(e.code) && isMac ? e.code.slice(5) : e.key.toLowerCase());
    if (!/^([a-z0-9а-яё]|f[1-9]|f1[0-9]|f2[0-4]|space|enter|tab|backspace)$/i.test(key)) return;
    const entry = { type: "keyboard", key };
    if (isMac && /^(Key[A-Z]|Digit[0-9])$/.test(e.code)) entry.code = e.code;
    keys.push(entry);
  }
  draft = keys;
  binding = false;
  syncForm();
}
if (isMac) {
  document.addEventListener("keydown", (e) => capture(e, false), true);
  document.addEventListener("keyup", (e) => {
    if (!binding || !modifiers.length) return;
    if (!["Control", "Shift", "Alt", "Meta"].includes(e.key)) return;
    e.preventDefault();
    draft = modifiers;
    binding = false;
    syncForm();
  }, true);
} else {
  $("keys").onkeydown = (e) => capture(e, false);
}
$("keys").onmousedown = (e) => capture(e, true);
$("keys").oncontextmenu = (e) => e.preventDefault();
$("language").onchange = () => {
  locale($("language").value);
  renderSpeechChips();
  renderSpeechResults();
  renderModels(selectedModel);
  showUpdate(updateState);
  $("microphone").options[0].text = t("system");
  syncForm();
};
$("keep").onchange = syncForm;
let initialAutostart;
let testing = false;
function populateDevices(items) {
  const mic = $("microphone"),
    selected = state.config.microphone || "";
  mic.replaceChildren(new Option(t("system"), ""));
  for (const name of items) mic.add(new Option(name, name));
  if (selected && !items.includes(selected)) mic.add(new Option("⚠ " + selected, selected));
  mic.value = selected;
}
function meter(peak) {
  const n = Math.min(100, Math.round(Math.sqrt(peak) * 140));
  $("meter").firstElementChild.style.transform = "scaleX(" + n / 100 + ")";
  $("meter").setAttribute("aria-valuenow", n);
}
function resetProbe(data = {}) {
  testing = false;
  meter(0);
  $("testMic").textContent = t("test");
  $("testMic").classList.remove("pressed");
  $("listenMic").disabled = !data.available;
  $("listenMic").innerHTML = icon(data.playing ? "stop" : "play");
  tip($("listenMic"), t(data.playing ? "playing" : "probe"));
  $("micError").hidden = !data.message;
  $("micError").textContent = data.message ? t(data.message) : "";
}
function startProbe() {
  if (testing) return;
  resetProbe();
  testing = true;
  $("testMic").textContent = t("testing");
  $("testMic").classList.add("pressed");
  send("test", { microphone: $("microphone").value });
}
function endProbe() {
  if (!testing) return;
  testing = false;
  send("endTest");
}
const test = $("testMic");
test.onpointerdown = (e) => {
  if (e.button !== 0 || !e.isPrimary) return;
  test.setPointerCapture(e.pointerId);
  startProbe();
};
test.onpointerup = test.onpointercancel = test.onlostpointercapture = test.onblur = endProbe;
window.addEventListener("blur", endProbe);
test.onkeydown = (e) => {
  if (["Space", "Enter"].includes(e.code)) {
    e.preventDefault();
    if (!e.repeat) startProbe();
  }
};
test.onkeyup = (e) => {
  if (["Space", "Enter"].includes(e.code)) endProbe();
};
$("listenMic").onclick = () => send("listen");
$("microphone").onchange = () => {
  send("endTest", { discard: true });
  resetProbe();
};

function updateProxyForm() {
  const input = $("proxyAddress");
  $("proxyFields").hidden = !$("useProxy").checked;
  input.type = input.value.includes("@") ? "password" : "text";
  input.removeAttribute("aria-invalid");
  $("proxyError").hidden = true;
}
$("useProxy").onchange = () => {
  updateProxyForm();
  if ($("useProxy").checked) $("proxyAddress").focus();
};
$("proxyAddress").oninput = updateProxyForm;
function proxyValue() {
  if (!$("useProxy").checked) return "";
  const value = $("proxyAddress").value.trim();
  if (/[\s?#\\]/.test(value)) return null;
  try {
    const url = new URL(value.includes("://") ? value : "socks5h://" + value);
    if (!["socks5:", "socks5h:"].includes(url.protocol) || !url.hostname ||
        !Number(url.port) || !["", "/"].includes(url.pathname)) return null;
    return url.href.replace(/^socks5h?:/, "socks5h:").replace(/\/$/, "");
  } catch {
    return null;
  }
}
$("form").onsubmit = (e) => {
  e.preventDefault();
  if (!selectedModel) return;
  const proxy = proxyValue();
  if (proxy === null) {
    $("proxyError").hidden = false;
    $("proxyAddress").setAttribute("aria-invalid", "true");
    $("proxyAddress").focus();
    return;
  }
  send("save", {
    proxy,
    autostart: !$("autostart").disabled && $("autostart").checked !== initialAutostart
      ? $("autostart").checked : undefined,
    microphone: $("microphone").value,
    compute: $("compute").value,
    model: selectedModel,
    speech: modelInfo(selectedModel).speech,
    speech_languages: speechChoices,
    keys: draft,
    keep: $("keep").checked,
    pre_roll: $("preRoll").checked,
    locale: $("language").value,
  });
  if (!isMac) $("prefs").close();
};
$("prefs").onclose = () => {
  binding = false;
  send("pause", { value: false });
  locale(state.config.locale);
};
$("settings").onclick = $("engine").onclick = settings;
$("shortcut").onclick = () => {
  if ($("prefs").open || !state.models) return;
  settings();
  beginBinding();
  $("keys").scrollIntoView({ block: "center", behavior: reduced.matches ? "auto" : "smooth" });
};
// Start on press. The same pointer's click may arrive after the UI turns into Stop.
let startedOnPress = false;
$("record").onpointerdown = (event) => {
  if (!event.isPrimary || event.button !== 0) return;
  startedOnPress = state.mode === "ready";
  if (startedOnPress) send("start");
};
$("record").onclick = (event) => {
  const consumed = startedOnPress && event.detail > 0;
  startedOnPress = false;
  if (!consumed) send(state.mode === "recording" ? "stop" : "start");
};
$("cancel").onclick = () => send("cancel");
$("query").oninput = historyList;
$("clear").onclick = () => $("confirm").showModal();
$("yes").onclick = () => {
  send("clear");
  $("confirm").close();
};
function permissionAction(notice, reason, busy) {
  const button = notice.querySelector(".permissionAction");
  const action = {
    pastePermission: "requestAccess",
    micPermission: "openMicrophone",
    pasteRestart: "restart",
    fatal: "restart",
  }[reason];
  button.hidden = !isMac || !action;
  if (button.hidden) return;
  button.textContent = t(action);
  button.disabled = busy;
  button.onclick = () => {
    if (action === "restart") button.disabled = true;
    send(action);
  };
}
$("retry").onclick = () => send("retry");
$("dismiss").onclick = () => ($("alert").hidden = true);
document.querySelectorAll(".close").forEach((el) => (el.onclick = () => el.closest("dialog").close()));

const canvas = document.querySelector("canvas"),
  ctx = canvas.getContext("2d");
const reduced = matchMedia("(prefers-reduced-motion: reduce)");
let frame, lastDraw = 0;
let phase = 0, lastPaint, voice = 0, peak = 0, peakTime = 0;
function paint(now) {
  const w = canvas.clientWidth,
    h = canvas.clientHeight,
    r = devicePixelRatio;
  if (!w || !h) return;
  if (canvas.width !== Math.round(w * r) || canvas.height !== Math.round(h * r)) {
    canvas.width = Math.round(w * r);
    canvas.height = Math.round(h * r);
  }
  ctx.setTransform(r, 0, 0, r, 0, 0);
  ctx.clearRect(0, 0, w, h);
  const live = state.mode === "recording",
    work = state.mode === "processing" || state.mode === "loading";
  // Fast attack for syllables, slower release between words. Integrate speed
  // so switching modes or changing volume never jumps to a different phase.
  const dt = Math.min(0.1, Math.max(0, now - (lastPaint ?? now)) / 1000);
  lastPaint = now;
  const target = live && now - peakTime < 100 ? peak : 0;
  voice += (target - voice) * (1 - Math.exp(-dt / (target > voice ? 0.038 : 0.34)));
  if (!reduced.matches) phase += dt * (work ? 1.8 : 0.62 + 1.55 * voice);
  const t = phase;
  const energy = voice * (reduced.matches ? 0.45 : 1);
  // Scale the entire ribbon, including the small oscillation at its edges.
  const amplitude = 0.055 + 0.42 * energy;
  const gradient = ctx.createLinearGradient(0, 0, w, 0);
  ["#60d7cd33", "#63dfde", "#a0ffcd", "#54e2b9", "#40c0bd33"].forEach((col, i) =>
    gradient.addColorStop(i / 4, col),
  );
  ctx.strokeStyle = gradient;
  const center = h * 0.52;
  ctx.lineCap = "round";
  for (let j = 0; j <= 32; j++) {
    const layer = j / 32;
    const f = layer + (layer - 0.5) * energy * 0.28;
    ctx.beginPath();
    ctx.globalAlpha = 0.085 + energy * 0.16 + 0.64 * Math.pow(Math.abs(2 * layer - 1), 5);
    ctx.lineWidth = j === 0 || j === 32 ? 1.45 : 0.82;
    for (let px = 0; px <= w + 2; px += 2) {
      const x = Math.min(1, px / w);
      const env = Math.sin(Math.PI * x) ** 1.6;
      const a = Math.sin(x * 13 + 1.8 + 1.85 * f + t * 0.82);
      const b = Math.sin(x * 24 - 2.8 * f - t * 0.76);
      const v = a * 0.58 + b * 0.38 + Math.sin(x * 39 + t * 0.5 + 3 * f) * 0.14;
      const ripple = Math.sin(x * 19 - 3 * f + t * 0.55) * 0.1;
      // Round off only the tallest peaks so the ribbon stays inside the canvas.
      const offset = amplitude * (env * v + ripple);
      const height = Math.abs(offset);
      const y = center + h * (height <= 0.38
        ? offset
        : Math.sign(offset) * (0.38 + 0.09 * Math.tanh((height - 0.38) / 0.09)));
      ctx.lineTo(px, y);
    }
    ctx.stroke();
  }
  ctx.globalAlpha = 1;
}
function draw(now) {
  frame = 0;
  const rec = state.mode === "recording";
  if (now - lastDraw >= (rec ? 32 : 65) || lastDraw === 0) {
    const s = rec ? Math.max(0, (Date.now() - state.started) / 1000) : 0;
    $("timer").innerHTML = duration(s) + "<span>." + (Math.floor(s * 10) % 10) + "</span>";
    paint(now);
    lastDraw = now;
  }
  if (
    !document.hidden &&
    (rec || (!reduced.matches && ["loading", "processing", "ready"].includes(state.mode)))
  ) {
    frame = requestAnimationFrame(draw);
  }
}
function animate() {
  lastDraw = 0;
  if (!frame) frame = requestAnimationFrame(draw);
}
window.onresize = document.onvisibilitychange = animate;
if (isMac) {
  window.addEventListener("focus", () => send("refreshAccess", { probe: true }));
  window.setInterval(() => {
    if (!document.hidden && state.permission) send("refreshAccess");
  }, 1500);
}
window.receive = (data) => {
  if (data.event === "detected") {
    if (state.mode === "recording") $("engine").querySelector("span").textContent = "TinyASR · " + data.code.toUpperCase();
  } else if (data.event === "modelResources") {
    deviceSpace = data;
    if ($("prefs").open) showSpeechInfo();
  } else if (data.event === "appUpdate") {
    state.appUpdate = data.update;
    renderRelease();
  } else if (data.event === "autostart") {
    initialAutostart = data.enabled;
    $("autostart").disabled = initialAutostart === null;
    $("autostart").checked = !!initialAutostart;
    $("autostartError").hidden = initialAutostart !== null;
  } else if (data.event === "shortcutAccepted") {
    $("prefs").close();
  } else if (data.event === "shortcutError") {
    $("keyError").textContent = t(data.message);
    $("keyError").hidden = false;
    $("keys").focus();
  } else if (data.event === "restartFailed") {
    const notice = $("prefs").open ? $("shortcutNotice") : $("alert");
    notice.querySelector("span").textContent = t("restartFailed");
    notice.querySelector(".permissionAction").disabled = false;
  } else if (data.event === "settings") {
    send("settingsShown");
    $("settings").click();
  } else if (data.event === "modelUpdate") {
    if ($("prefs").open && data.model === selectedModel) showUpdate(data.status);
  } else if (data.event === "devices") populateDevices(data.items);
  else if (data.event === "meter") meter(data.peak);
  else if (data.event === "tested") resetProbe(data);
  else if (data.event === "level") {
    // Ignore the noise floor, then compress the full input range without
    // saturating at conversational levels.
    const level = Math.max(0, Math.min(1, data.peak) - 0.006) / 0.994;
    peak = Math.log1p(24 * level) / Math.log(25);
    peakTime = performance.now();
  } else if (data.event === "copied") {
    $("toast").textContent = t("copied");
    $("toast").hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => ($("toast").hidden = true), 1700);
  } else if (data.event === "fatal") {
    if (isMac) {
      // A dead worker cannot handle the open form. Expose the restart action.
      $("prefs").close();
      $("confirm").close();
    }
    state = { event: "fatal", mode: "error", message: data.message || t("error"),
      config: { locale: languages[lang] }, history: [] };
    render();
  } else if (data.event === "state") {
    if (data.mode !== "recording") peak = 0;
    state = data;
    locale($("prefs").open ? $("language").value : data.config.locale);
    render();
  }
};
locale("ru");
render();
send("sync");
