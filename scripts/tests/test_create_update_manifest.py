import hashlib
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "create_update_manifest.py"
MAX_APK_BYTES = 150 * 1024 * 1024


def run_cli(*args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run([sys.executable, str(SCRIPT), *args], capture_output=True, text=True, encoding="utf-8")


class CreateUpdateManifestCliTest(unittest.TestCase):
    def _write_valid_inputs(self, root: Path) -> tuple[Path, Path, Path, bytes]:
        apk_bytes = b"danub-test-apk-payload"
        apk = root / "app.apk"
        apk.write_bytes(apk_bytes)
        props = root / "version.properties"
        props.write_text("# comment\nMAJOR=1\nMINOR=0\nPATCH=197\nVERSION_CODE=198\n", encoding="utf-8")
        notes = root / "notes.txt"
        notes.write_text("Fix <tag> & café\nLine 2\tOK", encoding="utf-8")
        return apk, props, notes, apk_bytes

    def _assert_rejected(self, apk: Path, props: Path, notes: Path, out: Path, err_substr: str) -> None:
        res = run_cli("--apk", str(apk), "--version-properties", str(props), "--notes-file", str(notes), "--output", str(out))
        self.assertNotEqual(res.returncode, 0)
        self.assertIn(err_substr, res.stderr)
        self.assertFalse(out.exists())

    def test_help_documents_cli_options(self) -> None:
        res = run_cli("--help")
        self.assertEqual(res.returncode, 0, res.stderr)
        for flag in ("--apk", "--version-properties", "--notes-file", "--output", "--tag", "--asset-name"):
            self.assertIn(flag, res.stdout)

    def test_valid_manifest_deterministic_output(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            apk, props, notes, apk_bytes = self._write_valid_inputs(root)
            out1, out2 = root / "update1.json", root / "update2.json"

            res1 = run_cli("--apk", str(apk), "--version-properties", str(props), "--notes-file", str(notes), "--output", str(out1))
            res2 = run_cli("--apk", str(apk), "--version-properties", str(props), "--notes-file", str(notes), "--output", str(out2))

            self.assertEqual(res1.returncode, 0, res1.stderr)
            self.assertEqual(res1.stderr, "")
            self.assertIn(str(out1), res1.stdout)
            self.assertIn("1.0.197", res1.stdout)
            self.assertEqual(res2.returncode, 0, res2.stderr)

            raw = out1.read_bytes()
            self.assertEqual(raw, out2.read_bytes())
            self.assertTrue(raw.endswith(b"\n"))
            self.assertEqual(
                json.loads(raw.decode("utf-8")),
                {
                    "versionCode": 198,
                    "versionName": "1.0.197",
                    "apkUrl": "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.197/danub-v1.0.197.apk",
                    "sha256": hashlib.sha256(apk_bytes).hexdigest(),
                    "sizeBytes": len(apk_bytes),
                    "releaseNotes": "Fix <tag> & café\nLine 2\tOK",
                },
            )

    def test_supports_prerelease_tag_and_asset_name(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            apk, props, notes, apk_bytes = self._write_valid_inputs(root)
            out = root / "update-prerelease.json"

            res = run_cli(
                "--apk", str(apk), "--version-properties", str(props), "--notes-file", str(notes),
                "--output", str(out), "--tag", "v1.0.197-test.1", "--asset-name", "danub-v1.0.197-test.1.apk",
            )

            self.assertEqual(res.returncode, 0, res.stderr)
            payload = json.loads(out.read_text(encoding="utf-8"))
            self.assertEqual(
                "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.197-test.1/danub-v1.0.197-test.1.apk",
                payload["apkUrl"],
            )
            self.assertEqual(hashlib.sha256(apk_bytes).hexdigest(), payload["sha256"])

    def test_rejects_unsafe_tag_and_asset_name(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            apk, props, notes, _ = self._write_valid_inputs(root)
            bad_args = (
                (("--tag", "../v1.0.197"), "Invalid tag"),
                (("--tag", "v1.0.197/evil"), "Invalid tag"),
                (("--asset-name", "../danub.apk"), "Invalid asset name"),
                (("--asset-name", "danub.zip"), "Invalid asset name"),
            )
            for index, (extra, err_substr) in enumerate(bad_args):
                with self.subTest(extra=extra):
                    out = root / f"bad-{index}.json"
                    res = run_cli(
                        "--apk", str(apk), "--version-properties", str(props), "--notes-file", str(notes),
                        "--output", str(out), *extra,
                    )
                    self.assertNotEqual(res.returncode, 0)
                    self.assertIn(err_substr, res.stderr)
                    self.assertFalse(out.exists())

    def test_rejects_missing_input_files(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            apk, props, notes, _ = self._write_valid_inputs(root)
            missing = root / "missing"
            for label, a, p, n in (
                ("missing_apk", missing, props, notes),
                ("missing_props", apk, missing, notes),
                ("missing_notes", apk, props, missing),
            ):
                with self.subTest(label):
                    self._assert_rejected(a, p, n, root / f"{label}.json", "not accessible")

    def test_rejects_invalid_version_properties(self) -> None:
        bad_cases = {
            "duplicate_key": ("MAJOR=1\nMAJOR=2\nMINOR=0\nPATCH=1\nVERSION_CODE=2\n", "Duplicate property"),
            "malformed_line": ("MAJOR=1\nBROKEN\nMINOR=0\nPATCH=1\nVERSION_CODE=2\n", "Malformed version.properties"),
            "missing_field": ("MAJOR=1\nMINOR=0\nPATCH=1\n", "Missing required property"),
            "negative_patch": ("MAJOR=1\nMINOR=0\nPATCH=-1\nVERSION_CODE=2\n", "exact base-10 integer"),
            "zero_version_code": ("MAJOR=1\nMINOR=0\nPATCH=1\nVERSION_CODE=0\n", "positive integer"),
            "decimal_coercion": ("MAJOR=1\nMINOR=0\nPATCH=1\nVERSION_CODE=2.0\n", "exact base-10 integer"),
            "leading_zero": ("MAJOR=01\nMINOR=0\nPATCH=1\nVERSION_CODE=2\n", "without leading zeros"),
            "exceeds_max_long": ("MAJOR=1\nMINOR=0\nPATCH=1\nVERSION_CODE=9223372036854775808\n", "64-bit signed integer"),
        }
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            apk, _, notes, _ = self._write_valid_inputs(root)
            for label, (content, err_substr) in bad_cases.items():
                with self.subTest(label):
                    props = root / f"{label}.properties"
                    props.write_text(content, encoding="utf-8")
                    self._assert_rejected(apk, props, notes, root / f"{label}.json", err_substr)

    def test_rejects_invalid_notes_and_json_size_limit(self) -> None:
        bad_notes = {
            "invalid_utf8": (b"\xff\xfe\xfd", "not valid UTF-8"),
            "nul_control": (b"bad\x00notes", "unsafe control character"),
            "us_control": (b"bad\x1fnotes", "unsafe control character"),
            "del_control": (b"bad\x7fnotes", "unsafe control character"),
            "exceeds_64kib": (b"a" * (64 * 1024), "64 KiB"),
        }
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            apk, props, _, _ = self._write_valid_inputs(root)
            for label, (raw, err_substr) in bad_notes.items():
                with self.subTest(label):
                    notes = root / f"{label}.txt"
                    notes.write_bytes(raw)
                    self._assert_rejected(apk, props, notes, root / f"{label}.json", err_substr)

    def test_rejects_empty_and_oversized_apk(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _, props, notes, _ = self._write_valid_inputs(root)
            empty_apk, big_apk = root / "empty.apk", root / "too-big.apk"
            empty_apk.write_bytes(b"")
            with big_apk.open("wb") as fh:
                fh.truncate(MAX_APK_BYTES + 1)
            self._assert_rejected(empty_apk, props, notes, root / "empty.json", "non-empty")
            self._assert_rejected(big_apk, props, notes, root / "big.json", "150 MiB")

    def test_preserves_existing_output_without_overwrite(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            apk, props, notes, _ = self._write_valid_inputs(root)
            out = root / "update.json"
            sentinel = b'{"keep":"unchanged"}\n'
            out.write_bytes(sentinel)

            for args in (
                ("--apk", str(apk), "--version-properties", str(props), "--notes-file", str(notes), "--output", str(out)),
                ("--apk", str(root / "missing.apk"), "--version-properties", str(props), "--notes-file", str(notes), "--output", str(out)),
            ):
                res = run_cli(*args)
                self.assertNotEqual(res.returncode, 0)
                self.assertIn("already exists", res.stderr)
                self.assertEqual(out.read_bytes(), sentinel)


if __name__ == "__main__":
    unittest.main()
