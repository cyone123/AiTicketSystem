from collections import namedtuple

import pytest

from benchmark.tools.resource_sampler import (
    find_listening_pid,
    poll_json,
    sample_resources,
    validate_java_process,
)


Address = namedtuple("Address", "ip port")
Connection = namedtuple("Connection", "laddr status pid")


class FakeMemory:
    rss = 100
    vms = 200


class FakeSystemMemory:
    total = 1000
    available = 400
    percent = 60.0


class FakeProcess:
    pid = 42

    def name(self):
        return "java.exe"

    def cmdline(self):
        return ["java", "-jar", "app.jar"]

    def memory_info(self):
        return FakeMemory()

    def cpu_percent(self, interval=None):
        return 12.5

    def num_threads(self):
        return 9

    def num_handles(self):
        return 44


class FakePsutil:
    CONN_LISTEN = "LISTEN"

    def net_connections(self, kind):
        assert kind == "inet"
        return [Connection(Address("127.0.0.1", 8080), "LISTEN", 42)]

    def Process(self, pid):
        assert pid == 42
        return FakeProcess()

    def virtual_memory(self):
        return FakeSystemMemory()

    def cpu_percent(self, interval=None):
        return 33.0


def test_find_pid_validate_java_and_sample_all_required_fields():
    ps = FakePsutil()
    pid = find_listening_pid(8080, ps)
    process = validate_java_process(pid, ps)
    sample = sample_resources(process, ps)
    assert sample["pid"] == 42
    assert sample["processCpuPercent"] == 12.5
    assert sample["systemCpuPercent"] == 33.0
    assert sample["rssBytes"] == 100
    assert sample["vmsBytes"] == 200
    assert sample["threadCount"] == 9
    assert sample["handleCount"] == 44
    assert sample["systemMemoryTotalBytes"] == 1000


def test_missing_listener_has_actionable_error():
    ps = FakePsutil()
    ps.net_connections = lambda kind: []
    with pytest.raises(RuntimeError, match="no process is listening"):
        find_listening_pid(9999, ps)


def test_resilience_poll_uses_raw_token_by_default_and_configurable_prefix(monkeypatch):
    captured = []

    class FakeHttpResponse:
        status = 200

        def __enter__(self):
            return self

        def __exit__(self, *_):
            return False

        def read(self):
            return b'{"code":1,"data":[]}'

    def fake_urlopen(request, timeout):
        captured.append((request.get_header("Authorization"), timeout))
        return FakeHttpResponse()

    monkeypatch.setattr("urllib.request.urlopen", fake_urlopen)

    assert poll_json("http://localhost/metrics", "raw-jwt", 2.0)["ok"] is True
    assert poll_json("http://localhost/metrics", "jwt", 3.0, "Bearer ")["ok"] is True
    assert captured == [("raw-jwt", 2.0), ("Bearer jwt", 3.0)]
