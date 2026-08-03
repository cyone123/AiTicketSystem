"""Optimistic-lock/state-machine contention against a small ticket set."""

from __future__ import annotations

import random

from locust import task
from locust.exception import StopUser

from benchmark.common.api import ApiContractError, parse_result
from benchmark.common.config import ConfigError, env_csv, env_int, env_str
from benchmark.common.locust_runtime import AuthenticatedBenchmarkUser


class TicketHotspotUser(AuthenticatedBenchmarkUser):
    def on_start(self) -> None:
        super().on_start()
        raw_ids = env_csv("BENCHMARK_HOTSPOT_TICKET_IDS")
        if not raw_ids:
            raise ConfigError(
                "BENCHMARK_HOTSPOT_TICKET_IDS is required; pre-create NEW or ASSIGNED tickets"
            )
        self.ticket_ids = tuple(int(value) for value in raw_ids)
        self.assignee_id = env_int(
            "BENCHMARK_TICKET_ASSIGNEE_ID", self.identity.user_id, minimum=1
        )
        self.maximum_operations = env_int(
            "BENCHMARK_HOTSPOT_OPERATIONS_PER_USER", 1, minimum=1
        )
        self.completed_operations = 0
        self.action = env_str("BENCHMARK_HOTSPOT_ACTION", "assign").lower()
        if self.action not in {"assign", "reassign", "resolve", "cancel", "resolve_cancel"}:
            raise ConfigError(
                "BENCHMARK_HOTSPOT_ACTION must be assign/reassign/resolve/cancel/resolve_cancel"
            )

    def _operation(self) -> tuple[str, dict[str, object]]:
        action = self.action
        if action == "resolve_cancel":
            action = random.choice(("resolve", "cancel"))
        if action in {"assign", "reassign"}:
            return action, {
                "assigneeId": self.assignee_id,
                "reason": f"hotspot {self.common_config.experiment_id}",
            }
        return action, {"reason": f"hotspot {self.common_config.experiment_id}"}

    @task
    def mutate_hot_ticket(self) -> None:
        ticket_id = random.choice(self.ticket_ids)
        action, body = self._operation()
        with self.client.post(
            f"/ticket/{ticket_id}/{action}",
            name=f"/ticket/hotspot/{action}",
            json=body,
            catch_response=True,
            timeout=self.common_config.timeout,
        ) as response:
            try:
                parse_result(response)
            except ApiContractError as exc:
                # code=0 is an expected shape under contention, but remains a
                # Locust failure so illegal extra winners cannot hide in HTTP 200.
                response.request_meta["name"] = f"/ticket/hotspot/{action} [conflict]"
                response.failure(str(exc))
            else:
                response.request_meta["name"] = f"/ticket/hotspot/{action} [winner]"
                response.success()
        self.completed_operations += 1
        if self.completed_operations >= self.maximum_operations:
            # Default one operation per user creates a single contention burst;
            # increase the env value only for sustained hot-key capacity tests.
            raise StopUser()
