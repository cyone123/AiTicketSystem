"""Reusable 5/10/20/50 (or custom) concurrency step shape.

Load this alongside exactly one scenario locustfile. It is intentionally kept
separate so ordinary `-u/-r/-t` runs are not silently replaced by a long shape.
"""

from __future__ import annotations

from locust import LoadTestShape

from benchmark.common.config import env_float, env_str, parse_load_stages


class EnvironmentStepLoadShape(LoadTestShape):
    """Run fixed-duration concurrency levels from BENCHMARK_LOAD_STAGES."""

    use_common_options = True

    def __init__(self) -> None:
        super().__init__()
        self.stages = parse_load_stages(
            env_str("BENCHMARK_LOAD_STAGES", "5:600,10:600,20:600,50:600")
        )
        self.spawn_rate = env_float("BENCHMARK_LOAD_SPAWN_RATE", 5.0, minimum=0.1)

    def tick(self):
        elapsed = self.get_run_time()
        boundary = 0.0
        for users, duration in self.stages:
            boundary += duration
            if elapsed < boundary:
                return users, self.spawn_rate
        return None
