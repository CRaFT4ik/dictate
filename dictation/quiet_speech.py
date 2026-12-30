"""Guarded recovery of quiet speech in gaps between timestamped sentences."""

import re

from . import diagnostics
from .settings import FS


def _quiet_speech(samples):
    import numpy as np

    # A pause, a single click or a steady noise floor is not missing speech.
    frame = FS // 50
    frames = samples[:len(samples) // frame * frame].reshape(-1, frame)
    power = np.mean(frames * frames, axis=1)
    floor, high = np.percentile(power, (30, 95))
    if high < (4 / 32768) ** 2 or high < floor * 16:
        return False
    active = np.flatnonzero(power > max(floor * 9, high / 64))
    return active.size >= 15 and active[-1] - active[0] >= 25


def _quiet_interval(audio, left, right):
    import numpy as np

    # TinyASR timestamps a whole word at its start, while GigaAM timestamps
    # punctuation separately. Trim the previous word before measuring the gap.
    start, end = round((left + .16) * FS), round((right - .16) * FS)
    if not 0 <= start < end <= len(audio):
        return None
    gap = audio[start:end]
    loud = np.flatnonzero(np.abs(gap) >= .05)
    if loud.size:
        start += int(loud[-1]) + FS // 10
        gap = audio[start:end]
    if len(gap) < FS or not _quiet_speech(gap):
        return None
    return start, end


def _merge(prefix, suffix, candidate, start, end):
    # Re-decoding the whole take can change distant words. Only borrow the
    # missing passage, anchored to the last sentence and the following words.
    if not any(start <= t * FS <= end and re.search(r"\w", token)
               for t, token in zip(candidate.timestamps, candidate.tokens)):
        return None
    before = re.findall(r"\w+", prefix.casefold())
    after = list(re.finditer(r"\w+", suffix))
    text = candidate.text.strip()
    spans = list(re.finditer(r"\w+", text))
    words = [w.group().casefold() for w in spans]
    if not before or not after or words[:len(before)] != before or len(words) <= len(before) + len(after):
        return None
    # The first word after a gap can actually be the last word of the
    # missed phrase. Allow it to move into the gap only if it is still there.
    for offset in (0, 1):
        anchor = [w.group().casefold() for w in after[offset:offset + 3]]
        if offset and len(anchor) < 3:
            break
        pos = len(words) - len(after) + offset
        if words[pos:pos + len(anchor)] != anchor:
            continue
        if offset and after[0].group().casefold() not in words[len(before):pos]:
            continue
        return text[:spans[pos].end()] + suffix[after[offset].end():]
    return None


def recognize(audio, decode):
    result = decode(audio)
    original = result.text.strip()
    # Do not double the latency of long takes. Normal dictation takes one pass.
    if not original or not 1.5 * FS <= len(audio) <= 30 * FS:
        return original
    times, tokens = getattr(result, "timestamps", ()), getattr(result, "tokens", ())
    if not tokens or not times or len(tokens) != len(times) or "".join(tokens).strip() != original:
        return original
    for i, (left, right) in enumerate(zip(times, times[1:])):
        if right - left < 1.4 or not tokens[i].endswith((".", "!", "?", "…")):
            continue
        interval = _quiet_interval(audio, left, right)
        if interval is None:
            continue
        start, end = interval
        peak = float(abs(audio[start:end]).max())
        retry = audio.copy()
        retry[start:end] *= min(.25 / peak, 128)
        try:
            candidate = decode(retry)
        except Exception as exc:
            diagnostics.failure("Quiet speech retry", exc)
            return original
        recovered = _merge("".join(tokens[:i + 1]), "".join(tokens[i + 1:]), candidate, start, end)
        diagnostics.log.info("Quiet speech retry gap_ms=%d accepted=%s",
                             round((right - left) * 1000), bool(recovered))
        return recovered or original
    return original
