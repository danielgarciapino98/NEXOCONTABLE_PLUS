from pathlib import Path
import os, sys

APP_NAME = "NexoContableProServer"
def app_root() -> Path:
    if getattr(sys, "frozen", False):
        return Path(sys.executable).resolve().parent
    return Path(__file__).resolve().parents[1]

def data_root() -> Path:
    base = Path(os.environ.get("APPDATA", Path.home() / ".config")) / APP_NAME
    base.mkdir(parents=True, exist_ok=True)
    (base / "logs").mkdir(exist_ok=True)
    return base

DB_PATH = Path(os.environ.get("NEXO_DB_PATH", data_root() / "nexo_contable.db"))
HOST = os.environ.get("NEXO_HOST", "127.0.0.1")
PORT = int(os.environ.get("NEXO_PORT", "8765"))
TOKEN_TTL_HOURS = int(os.environ.get("NEXO_TOKEN_TTL_HOURS", "24"))
