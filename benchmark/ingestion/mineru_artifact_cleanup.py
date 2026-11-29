"""Preview unreferenced, inactive MinerU attempt directories. Requires PyMySQL.

MYSQL_HOST, MYSQL_PORT, MYSQL_USER, MYSQL_PASSWORD, MYSQL_DATABASE select the backend DB.
Use a maintenance window for --delete: stop ingestion workers first.
"""
from __future__ import annotations

import argparse
import os
from pathlib import Path
import shutil
import time


def candidates(root: Path, referenced: set[Path], active_documents: set[str], min_age_hours: float):
    cutoff = time.time() - min_age_hours * 3600
    for document in sorted(root.iterdir()):
        if not document.is_dir() or document.is_symlink() or not document.name.isdigit():
            continue
        if document.name in active_documents:
            continue
        for fingerprint in document.iterdir():
            if not fingerprint.is_dir() or fingerprint.is_symlink():
                continue
            for attempt in fingerprint.glob("attempt-*"):
                if not attempt.is_dir() or attempt.is_symlink():
                    continue
                resolved = attempt.resolve()
                if root not in resolved.parents or resolved in referenced:
                    continue
                if max((p.stat().st_mtime for p in attempt.rglob("*") if not p.is_symlink()),
                       default=attempt.stat().st_mtime) < cutoff:
                    yield resolved


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--min-age-hours", type=float, default=24)
    parser.add_argument("--delete", action="store_true", help="Delete previewed candidates; workers must be stopped")
    args = parser.parse_args()
    root = args.root.resolve(strict=True)
    if args.min_age_hours < 0:
        parser.error("--min-age-hours must be non-negative")
    import pymysql

    with pymysql.connect(host=os.environ["MYSQL_HOST"], port=int(os.getenv("MYSQL_PORT", "3306")),
                         user=os.environ["MYSQL_USER"], password=os.environ["MYSQL_PASSWORD"],
                         database=os.environ["MYSQL_DATABASE"]) as connection:
        with connection.cursor() as cursor:
            cursor.execute("SELECT parse_artifact_path FROM document_ingest_job WHERE parse_artifact_path IS NOT NULL")
            referenced = {(root / row[0]).resolve() for row in cursor.fetchall()}
            cursor.execute("SELECT document_id FROM document_ingest_job WHERE active_flag=1 "
                           "AND status IN ('PENDING','RUNNING','RETRY_WAITING')")
            active = {str(row[0]) for row in cursor.fetchall()}
    for path in candidates(root, referenced, active, args.min_age_hours):
        print(("DELETE " if args.delete else "PREVIEW ") + str(path))
        if args.delete:
            # Check the absolute target again immediately before recursive deletion.
            if root not in path.resolve().parents or path.is_symlink():
                raise RuntimeError("Cleanup target escaped artifact root")
            shutil.rmtree(path)


if __name__ == "__main__":
    main()
