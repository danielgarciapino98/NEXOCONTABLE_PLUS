"""Difusión por WebSocket. Los eventos solo llevan tipo, revisión e ids: nunca precios ni dinero."""
from __future__ import annotations

import asyncio


class Hub:
    def __init__(self):
        self.loop: asyncio.AbstractEventLoop | None = None
        self.clients: dict[asyncio.Queue, str] = {}  # cola -> token de sesión

    def subscribe(self, token: str) -> asyncio.Queue:
        queue: asyncio.Queue = asyncio.Queue(maxsize=200)
        self.clients[queue] = token
        return queue

    def unsubscribe(self, queue) -> None:
        self.clients.pop(queue, None)

    def publish(self, events: list[dict]) -> None:
        """Se llama desde hilos de trabajo."""
        if self.loop and events and not self.loop.is_closed():
            self.loop.call_soon_threadsafe(self._push, list(events))

    def _push(self, events):
        for queue in list(self.clients):
            for event in events:
                if queue.full():
                    # Cliente lento: se vacía y se le pide sincronizar todo.
                    while not queue.empty():
                        queue.get_nowait()
                    queue.put_nowait({"type": "resync", "revision": event["revision"]})
                    break
                queue.put_nowait(event)
