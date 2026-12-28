# Dictate

[English](README.md)

Диктуйте прямо в чат, редактор или терминал. Dictate распознаёт речь на устройстве и вставляет текст в активное поле. После загрузки модели можно работать без интернета.

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="docs/media/dictate-ru.png">
  <img src="docs/media/dictate-ru.gif" alt="Удерживайте Ctrl + Space во время диктовки и отпустите клавиши, чтобы вставить фразу в заметку." width="100%">
</picture>

## Скачать

[Windows x64](https://github.com/CRaFT4ik/dictate/releases/latest/download/Dictate-windows.zip) · [macOS Apple Silicon](https://github.com/CRaFT4ik/dictate/releases/latest/download/Dictate-macos.zip) · [Linux x64](https://github.com/CRaFT4ik/dictate/releases/latest/download/Dictate-linux.tar.gz) · [Android · универсальный](https://github.com/CRaFT4ik/dictate/releases/latest/download/Dictate-android.apk) · [Android arm64-v8a](https://github.com/CRaFT4ik/dictate/releases/latest/download/Dictate-android-arm64-v8a.apk)

## На компьютере

1. Распакуйте архив, запустите Dictate и выберите микрофон и модель. Для русского языка начните с GigaAM ONNX, для других языков выберите Whisper.
2. Поставьте курсор в поле ввода. Зажмите **Ctrl + Пробел** на Windows и Linux или **⌃ ⇧ Пробел** на Mac.
3. Произнесите фразу и отпустите клавиши. Чтобы сохранить фразу только в истории, используйте кнопку микрофона в Dictate.

На macOS для автовставки разрешите «Универсальный доступ». На Linux для глобальных сочетаний клавиш рекомендуется X11.

## На Android

При первом запуске разрешите доступ к микрофону и скачайте GigaAM v3 для русского или FastConformer для английского. Для плавающей кнопки включите показ поверх других приложений и службу Dictate в специальных возможностях.

Кнопка появляется в активном поле ввода, кроме полей пароля. Нажмите один раз для начала записи и ещё раз для вставки. При потере фокуса запись отменяется. В настройках можно включить запись при удержании, изменить размер и прозрачность кнопки.

Интерфейс доступен на русском, татарском и английском. В Android 13 и новее язык выбирается в системных настройках → Приложения → Dictate → Язык.

[Запуск и сборка](docs/setup.ru.md) · [Все релизы](https://github.com/CRaFT4ik/dictate/releases)

## Лицензия

Личное использование бесплатно, в том числе для работы и фриланса. Можно изменять Dictate и распространять некоммерческие форки с сохранением авторства.

Для самостоятельных продуктов роялти составляют **5% с части годовой выручки свыше 10 000 долларов США**. Для корпоративного внедрения и встраивания в другой коммерческий продукт нужен отдельный договор.

[Dictate Community License 1.0](LICENSE) · [Примеры и условия](docs/licensing.md#условия-на-русском) · [Связаться с автором](https://t.me/CRaFT4ik)
