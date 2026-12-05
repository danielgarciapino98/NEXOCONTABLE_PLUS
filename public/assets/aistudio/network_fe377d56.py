"""IP local, datos de emparejamiento y anuncio en la red (UDP broadcast y mDNS)."""
from __future__ import annotations

import json
import logging
import socket
import threading

UDP_PORT = 8788
DISCOVER_MESSAGE = b"NEXO_PRO_DISCOVER_V1"
SERVICE_TYPE = "_nexopro._tcp.local."
log = logging.getLogger("nexo")


def local_ip() -> str:
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        for probe in ("10.255.255.255", "192.168.255.255"):
            try:
                s.connect((probe, 1))  # no envía nada; solo elige la interfaz
                return s.getsockname()[0]
            except OSError:
                pass
    return "127.0.0.1"


def pairing_payload(ip: str, port: int, server_id: str) -> dict:
    return {"app": "NEXO_PRO_SERVER", "v": 1, "host": ip, "port": port, "serverId": server_id}


class Announcer:
    """Responde a DISCOVER_MESSAGE y además emite un anuncio cada 3 s."""

    def __init__(self, port: int, server_id: str, udp_port: int = UDP_PORT):
        self.port, self.server_id, self.udp_port = port, server_id, udp_port
        self._stop = threading.Event()
        self._thread = self._sock = self._zeroconf = None

    def _message(self) -> bytes:
        return json.dumps(pairing_payload(local_ip(), self.port, self.server_id)).encode()

    def start(self) -> None:
        try:
            self._sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            self._sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
            self._sock.bind(("", self.udp_port))
            self.udp_port = self._sock.getsockname()[1]
            self._sock.settimeout(3)
            self._thread = threading.Thread(target=self._run, daemon=True)
            self._thread.start()
        except OSError as exc:
            log.warning("No se pudo anunciar por UDP: %s", exc)
        try:
            from zeroconf import ServiceInfo, Zeroconf
            self._zeroconf = Zeroconf()
            self._zeroconf.register_service(ServiceInfo(
                SERVICE_TYPE, f"NexoPro-{self.server_id[:8]}.{SERVICE_TYPE}",
                addresses=[socket.inet_aton(local_ip())], port=self.port,
                properties={"serverId": self.server_id}))
        except Exception as exc:  # mDNS es opcional: UDP sigue funcionando
            log.warning("mDNS no disponible: %s", exc)

    def _run(self) -> None:
        while not self._stop.is_set():
            try:
                data, addr = self._sock.recvfrom(1024)
                if data.strip() == DISCOVER_MESSAGE:
                    self._sock.sendto(self._message(), addr)
            except socket.timeout:
                try:
                    self._sock.sendto(self._message(), ("255.255.255.255", self.udp_port))
                except OSError:
                    pass
            except OSError:
                if self._stop.is_set():
                    break
                self._stop.wait(1)

    def stop(self) -> None:
        self._stop.set()
        if self._thread:
            self._thread.join(timeout=4)
        if self._sock:
            self._sock.close()
        if self._zeroconf:
            self._zeroconf.close()
