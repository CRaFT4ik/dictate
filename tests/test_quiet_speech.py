"""A quiet second sentence can start well before the first decoded word."""

from types import SimpleNamespace
from unittest.mock import Mock

import numpy as np
import pytest

from dictation import quiet_speech
from dictation.settings import FS


def result(tokens, timestamps):
    return SimpleNamespace(text="".join(tokens), tokens=tokens, timestamps=timestamps)


@pytest.mark.parametrize("first", [
    result(["Категории", "?", " Уже", " готово."], [.1, .6, 3., 3.4]),
    result(["Категории?", " Уже", " готово."], [.1, 3., 3.4]),
])
def test_quiet_gap_preserves_neighbours_and_recorded_audio(first):
    recovered = result(["Категории", "?", " Даёшь", " ли", " ты", " уже", " готово."],
                       [.1, .6, 1.4, 1.8, 2.2, 3., 3.4])
    audio = np.zeros(4 * FS, dtype=np.float32)
    audio[:FS // 2] = .25
    audio[FS:2 * FS] = np.sin(np.arange(FS) / 10) * .001
    original = audio.copy()
    decode = Mock(side_effect=[first, recovered])
    assert quiet_speech.recognize(audio, decode) == recovered.text
    np.testing.assert_array_equal(original, audio)
    assert decode.call_args.args[0][FS:2 * FS].max() > .01
    np.testing.assert_array_equal(decode.call_args.args[0][:FS], original[:FS])
    recovered.text = "Категории? Даёшь ли ты другое слово."
    decode.side_effect = [first, recovered]
    assert quiet_speech.recognize(audio, decode) == first.text


@pytest.mark.parametrize("noise", ["silence", "background", "click"])
def test_real_pause_does_not_trigger_extra_decode(noise):
    first = result(["Да.", " Нет."], [.4, 3.])
    audio = np.zeros(4 * FS, dtype=np.float32)
    if noise == "background":
        audio[:] = np.random.default_rng(42).normal(0, .001, len(audio))
    elif noise == "click":
        audio[FS] = .01
    decode = Mock(return_value=first)
    assert quiet_speech.recognize(audio, decode) == first.text
    decode.assert_called_once()


def test_recovery_keeps_distant_words_and_requires_a_matching_continuation():
    prefix = "Как сейчас определяются категории?"
    suffix = " Уже готовый список категорий, чтобы она не придумывала новые."
    candidate = result([prefix, " Даёшь ли ты нейросети", " уже готовый список категорий, чтобы она не придумывала новая?"], [.1, 2., 4.])
    assert quiet_speech._merge(prefix, suffix, candidate, FS, 3 * FS) == (
        prefix + " Даёшь ли ты нейросети уже готовый список категорий, чтобы она не придумывала новые."
    )
    candidate.timestamps[1] = 3.9
    assert quiet_speech._merge(prefix, suffix, candidate, FS, 3 * FS) is None
