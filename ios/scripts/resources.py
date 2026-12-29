"""Reuse mobile copy from the Android resources and add platform-specific strings."""
import json
from pathlib import Path
import xml.etree.ElementTree as ET

ios = Path(__file__).resolve().parents[1]
res = ios.parent / "android/app/src/main/res"
extra = {
    "keyboard": ("Dictate keyboard", "Клавиатура Dictate", "Dictate клавиатурасы"),
    "try_keyboard": ("Try the keyboard here", "Проверьте клавиатуру здесь", "Клавиатураны монда сынагыз"),
    "keyboard_help": (
        "In Settings → General → Keyboard → Keyboards, add Dictate and allow full access. Switch to it with the globe key. Access lets Dictate send the result to your keyboard on this device.",
        "В Настройках → Основные → Клавиатура → Клавиатуры добавьте Dictate и разрешите полный доступ. Переключитесь на неё кнопкой с глобусом. Доступ нужен для передачи результата на клавиатуру внутри устройства.",
        "Көйләүләр → Төп → Клавиатура → Клавиатуралар бүлегендә Dictate өстәгез һәм тулы рөхсәт бирегез. Глобус төймәсе белән күчегез. Рөхсәт нәтиҗәне җайланма эчендә клавиатурага тапшыру өчен кирәк."),
    "keyboard_usage": (
        "Start in Dictate, switch to a text field and stop on the Dictate keyboard to insert your phrase.",
        "Начните запись в Dictate, перейдите в поле ввода и остановите запись на клавиатуре Dictate. Фраза вставится автоматически.",
        "Язуны Dictate эчендә башлагыз. Текст кырына күчеп, Dictate клавиатурасында туктатыгыз. Җөмлә автоматик рәвештә куелачак."),
    "keyboard_start": ("Start recording in Dictate", "Начните запись в Dictate", "Язуны Dictate эчендә башлагыз"),
    "keyboard_access": ("Allow full access in Settings to insert dictation", "Для вставки разрешите полный доступ в настройках клавиатуры", "Кертү өчен клавиатура көйләүләрендә тулы рөхсәт бирегез"),
    "history_result": ("Saved in Dictate", "Сохранено в Dictate", "Dictate эчендә сакланды"),
    "standby": ("Keep microphone active for 1 minute", "Оставлять микрофон включённым на минуту", "Микрофонны бер минутка кабызылган килеш калдыру"),
    "standby_hint": (
        "After insertion, start the next phrase directly from the keyboard. Audio between phrases is discarded. Tap × to turn off the microphone.",
        "После вставки можно начать следующую фразу прямо с клавиатуры. Звук между фразами отбрасывается. Нажмите ×, чтобы выключить микрофон.",
        "Киләсе җөмләне клавиатурадан башларга була. Җөмләләр арасындагы тавыш сакланмый. Микрофонны сүндерү өчен × басыгыз."),
    "open_update": ("View release", "Открыть выпуск", "Чыгарылышны ачу"),
}

for i, locale in enumerate(["en", "ru", "tt"]):
    folder = res / ("values" if not i else "values-" + locale)
    strings = {item.attrib["name"]: item.text for name in ["strings.xml", "stats.xml"]
               for item in ET.parse(folder / name).findall("string")}
    strings.update({key: value[i] for key, value in extra.items()})
    out = ios / "Generated" / (locale + ".lproj")
    out.mkdir(parents=True, exist_ok=True)
    (out / "Localizable.strings").write_text("".join(
        f'"{key}" = {json.dumps(value, ensure_ascii=False)};\n' for key, value in strings.items()))
    (out / "InfoPlist.strings").write_text(f'"NSMicrophoneUsageDescription" = "{strings["setup_mic"]}";\n')

# Bundle the same terms with the app and its keyboard as with Android.
for source in ["LICENSE", "LICENSE-APACHE-2.0.txt", "THIRD-PARTY-NOTICES.txt"]:
    destination = "Dictate-LICENSE.txt" if source == "LICENSE" else source
    (ios / "Generated" / destination).write_bytes((ios.parent / source).read_bytes())
