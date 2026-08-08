import tempfile
import unittest
import zipfile
from pathlib import Path

import yaml

from benchmark.ingestion.corpus import (
    CorpusError,
    freeze_chunk_counts,
    generate_format_smoke,
    generate_text_corpus,
    load_manifest,
    verify_corpus,
)
from benchmark.ingestion.matrix import DEFAULT_MATRIX, MatrixError, load_matrix


class MatrixTests(unittest.TestCase):
    def test_frozen_matrix_resolves_all_required_families_deterministically(self):
        first = load_matrix(DEFAULT_MATRIX)
        second = load_matrix(DEFAULT_MATRIX)
        self.assertEqual([group.to_dict() for group in first.groups], [group.to_dict() for group in second.groups])
        ids = {group.id for group in first.groups}
        for required in ("A0", "A4", "W8", "C8", "F4", "EB60", "VB220", "E200", "R2", "Q16", "P16"):
            self.assertIn(required, ids)
        self.assertEqual(first.group("A4").environment["RAG_INGESTION_WORKER_COUNT"], "4")
        self.assertNotIn("DOCUMENT_CONCURRENCY", " ".join(first.group("A4").environment))

    def _write(self, root: Path, payload):
        path = root / "matrix.yaml"
        path.write_text(yaml.safe_dump(payload), encoding="utf-8")
        return path

    def _base(self):
        matrix = yaml.safe_load(DEFAULT_MATRIX.read_text(encoding="utf-8"))
        matrix["groups"] = [matrix["groups"][0]]
        return matrix

    def test_invalid_unknown_duplicate_obsolete_and_ranges_fail_before_execution(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            cases = []
            unknown = self._base(); unknown["groups"][0]["surprise"] = 1; cases.append(unknown)
            duplicate = self._base(); duplicate["groups"].append(dict(duplicate["groups"][0])); cases.append(duplicate)
            obsolete = self._base(); obsolete["groups"][0]["rag.ingestion.document-concurrency"] = 2; cases.append(obsolete)
            bad_range = self._base(); bad_range["groups"][0]["W"] = 0; cases.append(bad_range)
            bad_type = self._base(); bad_type["groups"][0]["EB"] = "30"; cases.append(bad_type)
            too_large = self._base(); too_large["groups"][0]["W"] = 65; cases.append(too_large)
            for index, payload in enumerate(cases):
                with self.subTest(index=index), self.assertRaises(MatrixError):
                    load_matrix(self._write(root, payload))

    def test_duplicate_yaml_keys_are_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "matrix.yaml"
            path.write_text("schema_version: '1'\ndefaults: {}\ngroups: []\ngroups: []\n", encoding="utf-8")
            with self.assertRaises(MatrixError):
                load_matrix(path)

    def test_model_mode_and_role_ambiguity_fail(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            mock_real = self._base(); mock_real["groups"][0].update(role="real_confirmation", model_mode="mock")
            with self.assertRaises(MatrixError): load_matrix(self._write(root, mock_real))
            missing_model = self._base(); missing_model["groups"][0].update(role="real_confirmation", model_mode="real")
            with self.assertRaises(MatrixError): load_matrix(self._write(root, missing_model))


class CorpusTests(unittest.TestCase):
    def test_repeated_generation_is_identical_and_changed_seed_differs(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            path = generate_text_corpus("ingest-real-8", root, seed=7)
            first = verify_corpus(path).to_dict()
            second = verify_corpus(generate_text_corpus("ingest-real-8", root, seed=7)).to_dict()
            self.assertEqual(first, second)
            changed = verify_corpus(generate_text_corpus("ingest-real-8", root, seed=8)).to_dict()
            self.assertNotEqual([item["sha256"] for item in first["files"]],
                                [item["sha256"] for item in changed["files"]])

    def test_unique_sections_checksum_tamper_and_freeze(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            manifest_path = generate_text_corpus("ingest-large-1", root, seed=9)
            manifest = verify_corpus(manifest_path)
            text = (manifest_path.parent / manifest.files[0].name).read_text(encoding="utf-8")
            identities = [line.split("]", 1)[0] for line in text.splitlines() if line.startswith("[DOC-")]
            self.assertEqual(2400, len(identities))
            self.assertEqual(len(identities), len(set(identities)))
            counts = {item.name: 2401 for item in manifest.files}
            frozen = freeze_chunk_counts(manifest_path, counts)
            self.assertEqual(2401, frozen.expected_total_chunks)
            self.assertEqual(2401, load_manifest(manifest_path).files[0].expected_chunk_count)
            source = manifest_path.parent / manifest.files[0].name
            source.write_text(text + "tampered", encoding="utf-8")
            with self.assertRaises(CorpusError):
                verify_corpus(manifest_path)

    def test_format_smoke_is_deterministic_and_valid_docx_pdf(self):
        with tempfile.TemporaryDirectory() as directory:
            manifest_path = generate_format_smoke(Path(directory), seed=11)
            manifest = verify_corpus(manifest_path)
            self.assertEqual({".txt", ".md", ".pdf", ".docx"}, {Path(item.name).suffix for item in manifest.files})
            self.assertTrue((manifest_path.parent / "format-smoke.pdf").read_bytes().startswith(b"%PDF-1.4"))
            with zipfile.ZipFile(manifest_path.parent / "format-smoke.docx") as archive:
                self.assertIn("word/document.xml", archive.namelist())
            self.assertIn("no private", (manifest_path.parent / "PROVENANCE.md").read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
