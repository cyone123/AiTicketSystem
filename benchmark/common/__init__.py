"""Shared helpers for benchmark drivers.

The modules in this package deliberately keep HTTP/result parsing separate from
Locust so the important correctness rules can be unit-tested without a running
service or a Locust installation.
"""

