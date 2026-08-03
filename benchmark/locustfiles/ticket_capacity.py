"""Mixed ticket CRUD/workflow capacity scenario."""

from __future__ import annotations

import random
import time

from locust import task

from benchmark.common.config import env_csv, env_int, env_str
from benchmark.common.locust_runtime import AuthenticatedBenchmarkUser


class TicketCapacityUser(AuthenticatedBenchmarkUser):
    def on_start(self) -> None:
        super().on_start()
        self.page_size = env_int("BENCHMARK_TICKET_PAGE_SIZE", 20, minimum=1)
        self.assignee_id = env_int(
            "BENCHMARK_TICKET_ASSIGNEE_ID", self.identity.user_id, minimum=1
        )
        self.title_prefix = env_str("BENCHMARK_TICKET_TITLE_PREFIX", "benchmark-ticket")
        self.ticket_ids = [int(value) for value in env_csv("BENCHMARK_TICKET_IDS")]
        self.ticket_records: dict[int, dict[str, object]] = {}
        self.refresh_ticket_ids()

    def _ticket_id(self, *, statuses: set[int] | None = None, assigned_to_self: bool = False) -> int | None:
        candidates = []
        for ticket_id, ticket in self.ticket_records.items():
            if statuses is not None and int(ticket.get("status", -1)) not in statuses:
                continue
            if assigned_to_self and int(ticket.get("assigneeId") or -1) != self.identity.user_id:
                continue
            candidates.append(ticket_id)
        if not candidates and statuses is None:
            candidates = list(self.ticket_ids)
        return random.choice(candidates) if candidates else None

    def refresh_ticket_ids(self) -> None:
        data = self.result_request(
            "POST",
            "/ticket/listByUser",
            name="/ticket/listByUser",
            require_data=True,
            json={"pageSize": self.page_size, "currentPage": 1},
        )
        if not isinstance(data, dict):
            return
        for ticket in data.get("results") or []:
            if isinstance(ticket, dict) and ticket.get("id") is not None:
                ticket_id = int(ticket["id"])
                self.ticket_records[ticket_id] = ticket
                if ticket_id not in self.ticket_ids:
                    self.ticket_ids.append(ticket_id)

    @task(3)
    def create_ticket(self) -> None:
        unique = f"{time.time_ns()}-{random.randrange(1_000_000)}"
        self.result_request(
            "POST",
            "/ticket/new",
            name="/ticket/new",
            json={
                "userId": self.identity.user_id,
                "title": f"{self.title_prefix}-{unique}",
                "content": f"capacity experiment {self.common_config.experiment_id} {unique}",
            },
        )

    @task(4)
    def list_tickets(self) -> None:
        self.refresh_ticket_ids()

    @task(2)
    def ticket_detail(self) -> None:
        ticket_id = self._ticket_id()
        if ticket_id is not None:
            self.result_request(
                "GET",
                "/ticket/detail",
                name="/ticket/detail",
                require_data=True,
                params={"ticketId": ticket_id},
            )

    @task(1)
    def assign_ticket(self) -> None:
        ticket_id = self._ticket_id(statuses={1})
        if ticket_id is not None:
            self.result_request(
                "POST",
                f"/ticket/{ticket_id}/assign",
                name="/ticket/{id}/assign",
                json={"assigneeId": self.assignee_id, "reason": "capacity benchmark"},
            )

    @task(2)
    def reply_ticket(self) -> None:
        ticket_id = self._ticket_id(statuses={2, 3}, assigned_to_self=True)
        if ticket_id is not None:
            self.result_request(
                "POST",
                f"/ticket/{ticket_id}/reply",
                name="/ticket/{id}/reply",
                json={
                    "ticketId": ticket_id,
                    "replyContent": f"benchmark reply {time.time_ns()}",
                    "replyUserId": self.identity.user_id,
                },
            )

    @task(1)
    def resolve_ticket(self) -> None:
        ticket_id = self._ticket_id(statuses={2, 3}, assigned_to_self=True)
        if ticket_id is not None:
            self.result_request(
                "POST",
                f"/ticket/{ticket_id}/resolve",
                name="/ticket/{id}/resolve",
                json={"reason": "capacity benchmark"},
            )
