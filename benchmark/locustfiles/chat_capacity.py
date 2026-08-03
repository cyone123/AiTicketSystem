"""SSE chat capacity scenario.

Run from the repository root, for example:
  locust -f benchmark/locustfiles/chat_capacity.py --host http://localhost:8080
"""

from locust import task

from benchmark.common.locust_runtime import ChatBenchmarkUser


class ChatCapacityUser(ChatBenchmarkUser):
    @task
    def chat(self) -> None:
        self.perform_chat()
