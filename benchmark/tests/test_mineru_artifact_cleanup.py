import os
from pathlib import Path
import tempfile
import time
import unittest

from benchmark.ingestion.mineru_artifact_cleanup import candidates


class MineruArtifactCleanupTest(unittest.TestCase):
    def test_preview_preserves_references_and_active_documents(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory).resolve()
            abandoned = root / "1" / "fp" / "attempt-orphan"
            referenced = root / "2" / "fp" / "attempt-published"
            active = root / "3" / "fp" / "attempt-running"
            for path in [abandoned, referenced, active]:
                path.mkdir(parents=True)
            self.assertEqual([abandoned], list(candidates(root, {referenced}, {"3"}, 0)))
            self.assertTrue(abandoned.exists(), "preview must not mutate the filesystem")

    def test_recent_partial_download_is_excluded(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory).resolve()
            attempt = root / "1" / "fp" / "attempt-partial"
            attempt.mkdir(parents=True)
            (attempt / "result.zip").write_bytes(b"partial")
            self.assertEqual([], list(candidates(root, set(), set(), 24)))

    def test_old_unreferenced_attempt_is_selected(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory).resolve()
            attempt = root / "1" / "fp" / "attempt-old"
            attempt.mkdir(parents=True)
            old = time.time() - 48 * 3600
            os.utime(attempt, (old, old))
            self.assertEqual([attempt], list(candidates(root, set(), set(), 24)))


if __name__ == "__main__":
    unittest.main()
