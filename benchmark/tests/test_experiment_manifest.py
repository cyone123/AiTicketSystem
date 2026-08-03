from benchmark.tools.experiment_manifest import REDACTED, sanitize


def test_sanitize_redacts_nested_secrets_but_preserves_experiment_parameters():
    result = sanitize({
        "concurrency": 20,
        "model": "fault-injection",
        "password": "do-not-store",
        "nested": {"apiKey": "do-not-store", "timeoutMs": 3000},
        "url": "https://alice:secret@example.test:8443/path?q=1&access_token=hidden",
        "jdbcUrl": "jdbc:mysql://alice:secret@example.test/db?password=hidden",
    })
    assert result["concurrency"] == 20
    assert result["password"] == REDACTED
    assert result["nested"]["apiKey"] == REDACTED
    assert result["nested"]["timeoutMs"] == 3000
    assert result["url"] == "https://<redacted>@example.test:8443/path?q=1&access_token=%3Credacted%3E"
    assert "alice" not in result["jdbcUrl"]
    assert "secret" not in result["jdbcUrl"]
    assert "hidden" not in result["jdbcUrl"]


def test_sanitize_redacts_authorization_and_token_variants():
    result = sanitize({
        "Authorization": "Bearer abc", "admin_token": "abc", "tokenCount": 32,
        "tokenUsage": 10, "tokenizer": "mock",
    })
    assert result["Authorization"] == REDACTED
    assert result["admin_token"] == REDACTED
    # tokenCount is an experiment workload parameter, not a credential.
    assert result["tokenCount"] == 32
    assert result["tokenUsage"] == 10
    assert result["tokenizer"] == "mock"
