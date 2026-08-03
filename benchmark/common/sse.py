from __future__ import annotations

import time
from dataclasses import dataclass
from typing import Callable, Iterable


@dataclass(frozen=True)
class StreamObservation:
    ttft_ms: float | None
    close_ms: float
    body_bytes: int
    chunks: int
    captured_body: bytes

    @property
    def text(self) -> str:
        return self.captured_body.decode("utf-8", errors="replace")


def response_chunks(response: object) -> Iterable[bytes]:
    """Expose client-visible transfer chunks without adding a large read buffer.

    With `stream=True`, requests delegates this to urllib3. For Spring's chunked
    Flux response, `chunk_size=None` yields each transfer chunk as it becomes
    readable, which makes the first item the client-observed TTFT boundary.
    """

    return response.iter_content(chunk_size=None)  # type: ignore[attr-defined]


def observe_chunks(
    chunks: Iterable[bytes | str],
    *,
    started_at: float,
    clock: Callable[[], float] = time.perf_counter,
    maximum_capture_bytes: int = 1_048_576,
) -> StreamObservation:
    """Consume all chunks while retaining only a bounded validation sample."""

    first_at: float | None = None
    body_bytes = 0
    chunk_count = 0
    captured = bytearray()
    for chunk in chunks:
        if not chunk:
            continue
        raw = chunk.encode("utf-8") if isinstance(chunk, str) else chunk
        if first_at is None:
            first_at = clock()
        chunk_count += 1
        body_bytes += len(raw)
        room = maximum_capture_bytes - len(captured)
        if room > 0:
            captured.extend(raw[:room])
    closed_at = clock()
    return StreamObservation(
        ttft_ms=None if first_at is None else (first_at - started_at) * 1000,
        close_ms=(closed_at - started_at) * 1000,
        body_bytes=body_bytes,
        chunks=chunk_count,
        captured_body=bytes(captured),
    )


def validate_observation(
    observation: StreamObservation,
    *,
    minimum_body_bytes: int,
    expected_substring: str = "",
) -> None:
    if observation.ttft_ms is None or observation.chunks == 0:
        raise ValueError("chat stream closed before producing a body chunk")
    if observation.body_bytes < minimum_body_bytes:
        raise ValueError(
            f"chat body has {observation.body_bytes} bytes, expected >= {minimum_body_bytes}"
        )
    if expected_substring and expected_substring not in observation.text:
        raise ValueError(f"chat body does not contain {expected_substring!r}")
    if "__TOKEN_USAGE__" in observation.text:
        raise ValueError("internal token-usage sentinel leaked into the response body")
