"""Arranque: python -m nexo_server  (o NexoServidor.exe)."""
from __future__ import annotations

import argparse
import logging
import os
import socket
import threading
import webbrowser
from pathlib import Path


def default_data_dir() -> Path:
    base = os.environ.get("LOCALAPPDATA") or str(Path.home())
    return Path(base) / "NexoContablePro"


def main() -> None:
    parser = argparse.ArgumentParser(description="Servidor Nexo Contable Pro")
    parser.add_argument("--port", type=int, default=8787)
    parser.add_argument("--data-dir", type=Path, default=default_data_dir())
    parser.add_argument("--no-browser", action="store_true")
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")

    with socket.socket() as probe:
        if probe.connect_ex(("127.0.0.1", args.port)) == 0:
            raise SystemExit(f"El puerto {args.port} está ocupado. ¿Ya está abierto el servidor?")

    import uvicorn

    from .api import create_app

    app = create_app(args.data_dir, args.port, announce=True)
    url = f"http://127.0.0.1:{args.port}/"
    print(f"Panel: {url}\nDatos: {args.data_dir}\nCierra esta ventana para detener el servidor.")
    if not args.no_browser:
        threading.Timer(1.5, webbrowser.open, [url]).start()
    uvicorn.run(app, host="0.0.0.0", port=args.port, log_level="warning", proxy_headers=False)


if __name__ == "__main__":
    main()
