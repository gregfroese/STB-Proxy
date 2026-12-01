"""A tiny per-key TTL cache (spec 1.2 caching)."""

from __future__ import annotations

import threading
import time
from typing import Any


class TTLCache:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._data: dict[Any, tuple[Any, float]] = {}
        self._sets = 0

    def get(self, key: Any) -> Any | None:
        with self._lock:
            entry = self._data.get(key)
            if entry is None:
                return None
            value, expires = entry
            if time.time() > expires:
                self._data.pop(key, None)
                return None
            return value

    _SWEEP_EVERY = 256

    def set(self, key: Any, value: Any, ttl: float) -> None:
        with self._lock:
            now = time.time()
            self._data[key] = (value, now + ttl)
            # Keys that are never read again would otherwise stay for good.
            self._sets += 1
            if self._sets % self._SWEEP_EVERY == 0:
                for stale in [k for k, (_, expires) in self._data.items() if expires < now]:
                    del self._data[stale]
