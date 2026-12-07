"""Offline release checks. Run with python3 -B -m unittest discover -s tools."""

import hashlib
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

from prepare_release import prepare


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        (self.root / "build/libs").mkdir(parents=True)
        self.configure("2.0.0")

    def configure(self, version):
        self.jar = f"townsfolk-ce-{version}-mc1.21.1-neoforge.jar"
        (self.root / "build/libs" / self.jar).write_bytes(b"tested build")
        (self.root / "gradle.properties").write_text(
            f"mod_version={version}\nminecraft_version=1.21.1\nneo_version=21.1.268\n",
            encoding="utf-8",
        )
        for name, title in [("CHANGELOG.md", "Watch"), ("CHANGELOG.ru.md", "Дозор")]:
            (self.root / name).write_text(
                f"## Unreleased\nNewer changes\n## {version} — {title}\n"
                f"{title} [Guide](docs/guide.md#start) [Link](https://example.org)\n"
                "## Archive\nOlder changes\n",
                encoding="utf-8",
            )

    def test_only_selected_release_is_staged(self):
        (self.root / "build/libs/old.jar").write_bytes(b"old")
        base = "https://example.org/owner/repo/blob/abc123/"
        output = prepare(self.root, "v2.0.0", base)
        self.assertEqual({p.name for p in output.iterdir()}, {
            self.jar, self.jar + ".sha256", "title.txt", "notes.md",
        })
        self.assertEqual((output / self.jar).read_bytes(), b"tested build")
        digest = hashlib.sha256(b"tested build").hexdigest()
        self.assertEqual((output / (self.jar + ".sha256")).read_text(), f"{digest}  {self.jar}\n")
        self.assertEqual((output / "title.txt").read_text(encoding="utf-8").strip(),
                         "Townsfolk Community Edition 2.0.0 — Watch")
        notes = (output / "notes.md").read_text(encoding="utf-8")
        for text in ["Watch", "Дозор", base + "docs/guide.md#start", "(https://example.org)", self.jar]:
            self.assertIn(text, notes)
        self.assertNotIn("Newer changes", notes)
        self.assertNotIn("Older changes", notes)

    def test_prerelease_and_local_preview(self):
        self.configure("2.1.0-rc.1")
        output = prepare(self.root, "v2.1.0-rc.1", "../../")
        self.assertIn("(../../docs/guide.md#start)", (output / "notes.md").read_text(encoding="utf-8"))

    def test_next_version_replaces_previous_preview(self):
        output = prepare(self.root, "", "../../")
        previous = self.jar
        self.configure("2.0.1")
        prepare(self.root, "v2.0.1", "../../")
        self.assertFalse((output / previous).exists())
        self.assertFalse((output / (previous + ".sha256")).exists())
        self.assertTrue((output / self.jar).is_file())

    def test_mismatched_tag(self):
        with self.assertRaisesRegex(ValueError, "Expected v2.0.0"):
            prepare(self.root, "v2.0.1", "../../")

    def test_unsupported_version(self):
        self.configure("2.0.0-preview")
        with self.assertRaisesRegex(ValueError, "Unsupported mod_version"):
            prepare(self.root, "", "../../")

    def test_incomplete_or_duplicate_changelog(self):
        heading = "## 2.0.0 — Test\n"
        for content in ["## Archive\n", heading, (heading + "Body\n") * 2]:
            with self.subTest(content=content), self.assertRaisesRegex(ValueError, "CHANGELOG.ru.md"):
                (self.root / "CHANGELOG.ru.md").write_text(content, encoding="utf-8")
                prepare(self.root, "", "../../")

    def test_missing_jar(self):
        (self.root / "build/libs" / self.jar).unlink()
        with self.assertRaises(FileNotFoundError):
            prepare(self.root, "", "../../")
