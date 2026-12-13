import os
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DICTATE_HOME = Path(os.environ.get("DICTATE_HOME") or ROOT).expanduser().resolve()
CONFIG_FILE = DICTATE_HOME / "voice_key.json"
HALLUC_FILE = ROOT / "hallucinations.txt"
FS = 16000
LANGUAGE = os.getenv("DICTATE_LANG", "ru") or None
