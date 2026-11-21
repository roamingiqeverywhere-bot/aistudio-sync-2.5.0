import time
import threading
from typing import Dict, List

class SlidingWindowRateLimiter:
    """
    Sliding window in-memory rate limiter per client key.
    """
    def __init__(self, limit_per_minute: int = 60):
        self.limit = limit_per_minute
        self.window_seconds = 60
        self._history: Dict[str, List[float]] = {}
        self._lock = threading.Lock()

    def is_allowed(self, client_id: str) -> bool:
        now = time.time()
        cutoff = now - self.window_seconds
        with self._lock:
            timestamps = self._history.setdefault(client_id, [])
            # Filter timestamps outside window
            valid_timestamps = [t for t in timestamps if t > cutoff]
            if len(valid_timestamps) >= self.limit:
                self._history[client_id] = valid_timestamps
                return False
            valid_timestamps.append(now)
            self._history[client_id] = valid_timestamps
            return True

    def reset(self, client_id: str = "") -> None:
        with self._lock:
            if client_id and client_id in self._history:
                del self._history[client_id]
            else:
                self._history.clear()

rate_limiter = SlidingWindowRateLimiter()
