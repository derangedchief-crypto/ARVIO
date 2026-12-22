import hashlib
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("consumer_installer", ROOT / "deploy/install-consumer-workspace.py")
installer = importlib.util.module_from_spec(spec)
spec.loader.exec_module(installer)


class ConsumerInstallerTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="consumer-installer-")
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.site, self.baseline, self.backups = [self.root / n for n in ("site", "baseline", "backups")]
        (self.site / "public/assets").mkdir(parents=True)
        self.baseline.mkdir()
        self.html = '<meta name="control-version" content="0.43.1"><script src="/assets/old.js?v=0.43.1"></script>Version 0.43.1'
        (self.site / "public/index.html").write_text(self.html.replace("0.43.1", "0.18.0"))
        (self.baseline / "index.html").write_text(self.html)
        (self.site / "VERSION").write_text("0.43.1\n")
        (self.site / "public/assets/old.js").write_text("/* reviewed live bundle */")
        (self.baseline / "manifest.json").write_text(json.dumps({
            "/assets/old.js": hashlib.sha256((self.site / "public/assets/old.js").read_bytes()).hexdigest()
        }))
        (self.site / "private-data").write_text("preserve this existing data")

    def install(self, apply=False):
        return installer.install(ROOT, self.baseline, self.site, self.backups, apply)

    def test_preflight_and_publication_preserve_existing_data(self):
        before = (self.site / "public/index.html").read_bytes()
        self.assertFalse(self.install()["applied"])
        self.assertEqual((self.site / "public/index.html").read_bytes(), before)
        result = self.install(True)
        self.assertTrue(result["applied"])
        self.assertEqual((Path(result["backup"]) / "index.html").read_bytes(), before)
        self.assertEqual((self.site / "private-data").read_text(), "preserve this existing data")
        self.assertEqual((self.site / "public/assets/old.js").read_text(), "/* reviewed live bundle */")
        html = (self.site / "public/index.html").read_text()
        self.assertIn("/assets/consumer-0.44.0/connection-center.js", html)
        self.assertEqual((self.site / "VERSION").read_text().strip(), "0.44.0")
        self.assertEqual(
            (self.site / "public/assets/consumer-0.44.0/consumer.css").read_bytes(),
            (ROOT / "public/assets/consumer.css").read_bytes(),
        )

    def test_changed_live_bundle_refuses_without_writes(self):
        (self.site / "public/assets/old.js").write_text("/* changed by another operator */")
        with self.assertRaisesRegex(ValueError, "asset changed"):
            self.install(True)
        self.assertFalse(self.backups.exists())
        self.assertEqual((self.site / "VERSION").read_text().strip(), "0.43.1")

    def test_changed_shell_refuses(self):
        with (self.site / "public/index.html").open("a") as handle:
            handle.write("<main>Another operator's change</main>")
        with self.assertRaisesRegex(ValueError, "shell changed"):
            self.install(True)
        self.assertFalse(self.backups.exists())

    def test_existing_release_is_never_overwritten(self):
        (self.site / "public/assets/consumer-0.44.0").mkdir()
        with self.assertRaisesRegex(ValueError, "already exists"):
            self.install(True)
        self.assertFalse(self.backups.exists())


if __name__ == "__main__":
    unittest.main()
