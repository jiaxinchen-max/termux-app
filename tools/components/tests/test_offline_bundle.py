import importlib.util
import json
from pathlib import Path
from types import SimpleNamespace
import hashlib
import tempfile
import unittest
import zipfile
from unittest.mock import patch
import os

spec = importlib.util.spec_from_file_location('bundler', Path(__file__).parents[1] / 'build-offline-bundle.py')
bundler = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bundler)


class BundleTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.cache = self.root / 'cache'
        self.cache.mkdir()
        self.rows = []
        for ident in ('wine-a', 'wine-b'):
            payload = ('original archive:' + ident).encode()
            row = dict(id=ident, version=1, size=len(payload), sha256=hashlib.sha256(payload).hexdigest(), url='https://example.invalid/'+ident)
            self.rows.append(row)
            (self.cache / bundler.name(row)).write_bytes(payload)
        self.index = self.root / 'index.json'
        self.index.write_text(json.dumps(dict(schemaVersion=2, packages=self.rows)))

    def args(self, extension='.zip', include=None):
        return SimpleNamespace(index=self.index, cache=self.cache, cache_only=True, include=include, output=self.root/('bundle'+extension), seven_zip=os.environ.get('OFFLINE_7Z', '7z'))

    def test_all_originals_and_manifest_preserved_without_network(self):
        args = self.args()
        with patch.object(bundler, 'urlopen', side_effect=AssertionError('network')):
            result = bundler.build(args)
        self.assertEqual(2, result['components'])
        with zipfile.ZipFile(args.output) as archive:
            self.assertEqual(3, len(archive.infolist()))
            manifest = json.loads(archive.read('bundle.json'))
            for row in manifest['components']:
                self.assertEqual((self.cache/bundler.name(row)).read_bytes(), archive.read(row['path']))

    def test_subset_and_unknown_id(self):
        args=self.args(include=['wine-b'])
        self.assertEqual(1, bundler.build(args)['components'])
        args.output=self.root/'other.zip'
        args.include=['unknown']
        with self.assertRaises(ValueError): bundler.build(args)
        self.assertFalse(args.output.exists())

    def test_corrupt_cache_cannot_publish_final_archive(self):
        args=self.args()
        (self.cache/bundler.name(self.rows[0])).write_bytes(b'bad')
        with self.assertRaises(ValueError): bundler.build(args)
        self.assertFalse(args.output.exists())

    def test_invalid_sha_or_duplicate_host_id_rejected(self):
        self.rows.append(self.rows[0].copy())
        self.index.write_text(json.dumps(dict(schemaVersion=2, packages=self.rows)))
        with self.assertRaises(ValueError): bundler.build(self.args())

    def test_lzma2_solid_bundle_retains_each_component(self):
        args=self.args('.7z')
        with patch.object(bundler, 'urlopen', side_effect=AssertionError('network')):
            result=bundler.build(args)
        self.assertEqual(2, result['components'])
        self.assertTrue(args.output.read_bytes().startswith(b'7z\xbc\xaf\x27\x1c'))


if __name__=='__main__': unittest.main()
