import os
import re

from .i18n import t


class HallucinationFilter:
    def __init__(self, filepath):
        self.exact = set()
        self.substrings = []
        self.regexes = []
        self._load(filepath)

    def _load(self, filepath):
        if not os.path.exists(filepath):
            print(t("halluc_missing", path=filepath))
            return
        with open(filepath, "r", encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if not line or line.startswith("#"):
                    continue
                if line.startswith("^"):
                    try:
                        self.regexes.append(re.compile(line, re.IGNORECASE | re.UNICODE))
                    except re.error as e:
                        print(f"⚠ Bad regex '{line}': {e}")
                elif line.startswith("~"):
                    self.substrings.append(line[1:].strip().lower())
                else:
                    self.exact.add(self._normalize(line))
        print(t("halluc_loaded", e=len(self.exact),
                s=len(self.substrings), r=len(self.regexes)))

    @staticmethod
    def _normalize(text):
        return " ".join(text.lower().split())

    def check(self, text):
        if not text:
            return "", []
        removed = []
        norm = self._normalize(text)

        if norm in self.exact:
            removed.append(("exact", text.strip()))
            return "", removed

        for rx in self.regexes:
            if rx.fullmatch(text.strip()):
                removed.append(("regex", text.strip()))
                return "", removed

        fragments = re.split(r'(?<=[.!?…])\s+', text.strip())
        clean_fragments = []

        for frag in fragments:
            frag_stripped = frag.strip()
            if not frag_stripped:
                continue
            frag_norm = self._normalize(frag_stripped)
            is_halluc = False

            if frag_norm in self.exact:
                removed.append(("exact", frag_stripped))
                is_halluc = True

            if not is_halluc:
                for sub in self.substrings:
                    if sub in frag_norm:
                        removed.append(("substr", frag_stripped))
                        is_halluc = True
                        break

            if not is_halluc:
                for rx in self.regexes:
                    if rx.fullmatch(frag_stripped) or rx.search(frag_stripped):
                        removed.append(("regex", frag_stripped))
                        is_halluc = True
                        break

            if not is_halluc:
                clean_fragments.append(frag_stripped)

        clean = " ".join(clean_fragments).strip()
        return clean, removed
