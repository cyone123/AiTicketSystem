from __future__ import annotations

import argparse
from collections.abc import Sequence

COMMANDS = {
    "matrix": "matrix",
    "corpus": "corpus",
    "run": "runner",
    "logs": "logs",
    "validate": "correctness",
    "cleanup": "cleanup",
    "report": "report",
}


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Document-ingestion benchmark suite")
    parser.add_argument("command", choices=COMMANDS)
    args, remainder = parser.parse_known_args(argv)
    module_name = COMMANDS[args.command]
    module = __import__(f"benchmark.ingestion.{module_name}", fromlist=["main"])
    return int(module.main(remainder))


if __name__ == "__main__":
    raise SystemExit(main())
