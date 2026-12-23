#!/usr/bin/env python3
"""Exercise extraction boundaries and immutable build workspaces."""
import importlib.util
import io
import json
from pathlib import Path
import tarfile
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("prepare", Path(__file__).with_name("prepare.py"))
prepare = importlib.util.module_from_spec(spec)
spec.loader.exec_module(prepare)


class PrepareTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="dxvk-vortek-prepare-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def archive(self, names, entry_type=tarfile.REGTYPE):
        archive = self.root / "source.tar.gz"
        with tarfile.open(archive, "w:gz") as stream:
            for name in names:
                info = tarfile.TarInfo(name)
                info.type = entry_type
                info.linkname = "../../outside"
                if entry_type == tarfile.REGTYPE:
                    info.size = 4
                    info.mode = 0o755
                    stream.addfile(info, io.BytesIO(b"data"))
                else:
                    stream.addfile(info)
        return archive

    def test_source_root_is_removed_and_executable_permissions_preserved(self):
        prepare.extract(self.archive(["source/tools/generator.py"]), self.root / "tree")
        script = self.root / "tree/tools/generator.py"
        self.assertEqual(b"data", script.read_bytes())
        self.assertTrue(script.stat().st_mode & 0o100)

    def test_parent_traversal_is_rejected(self):
        for name in ["source/../../outside", "source/../outside", "/outside"]:
            with self.subTest(name=name), self.assertRaises(ValueError):
                prepare.extract(self.archive([name]), self.root / "tree")
        self.assertFalse((self.root / "outside").exists())

    def test_links_and_special_files_are_rejected(self):
        for kind in [tarfile.SYMTYPE, tarfile.LNKTYPE, tarfile.FIFOTYPE, tarfile.CHRTYPE]:
            with self.subTest(kind=kind), self.assertRaises(ValueError):
                prepare.extract(self.archive(["source/link"], kind), self.root / "tree")

    def test_multiple_source_roots_are_rejected(self):
        with self.assertRaises(ValueError):
            prepare.extract(self.archive(["one/a", "two/b"]), self.root / "tree")

    def test_existing_build_directory_is_never_overwritten(self):
        marker = self.root / "keep"
        marker.write_text("user data")
        with self.assertRaises(ValueError):
            prepare.prepare(self.root)
        self.assertEqual("user data", marker.read_text())

    def test_relative_build_directory_is_rejected(self):
        with self.assertRaises(ValueError):
            prepare.prepare("relative-build")

    def test_wrong_source_digest_is_rejected_before_extraction(self):
        recipe = self.root / "recipe"
        (recipe / "inputs").mkdir(parents=True)
        (recipe / "inputs/dxvk.tar.gz").write_bytes(b"untrusted source")
        (recipe / "sources.json").write_text(json.dumps({"source": {"url": "https://invalid.example/not-requested",
            "sha256": "0" * 64}, "patches": []}))
        destination = self.root / "build"
        with patch.object(prepare, "RECIPE", recipe), \
                patch.object(prepare.urllib.request, "urlopen") as network:
            with self.assertRaisesRegex(ValueError, "source digest mismatch"):
                prepare.prepare(destination)
            network.assert_not_called()
        self.assertFalse((destination / "source").exists())

    def test_patch_digest_mismatch_is_rejected_before_creating_workspace(self):
        import hashlib
        recipe = self.root / "recipe"
        (recipe / "inputs").mkdir(parents=True)
        data = b"pinned source"
        (recipe / "inputs/dxvk.tar.gz").write_bytes(data)
        (recipe / "changed.patch").write_bytes(b"changed patch")
        (recipe / "sources.json").write_text(json.dumps({
            "source": {"sha256": hashlib.sha256(data).hexdigest()},
            "patches": [{"file": "changed.patch", "sha256": "0" * 64}]
        }))
        destination = self.root / "new-build"
        with patch.object(prepare, "RECIPE", recipe), self.assertRaisesRegex(ValueError, "patch digest mismatch"):
            prepare.prepare(destination, fixed=True)
        self.assertFalse(destination.exists())


if __name__ == "__main__":
    unittest.main()
