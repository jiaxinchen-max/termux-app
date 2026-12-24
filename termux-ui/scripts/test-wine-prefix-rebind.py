#!/usr/bin/env python3
"""New Wine revisions bind current prefix overlays to explicit versions/hashes."""
import contextlib
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import tarfile
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('rebind', Path(__file__).resolve().parent / 'native-wine-vulkan/rebind-prefix.py')
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)


def pack(path, records):
    with tarfile.open(path, 'w:gz') as archive:
        for name, data in records.items():
            member = tarfile.TarInfo(name); member.size = len(data)
            archive.addfile(member, io.BytesIO(data))


class PrefixRevisionTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(); self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        pe = b'MZ' + b'\0' * 62 + b'Wine builtin DLL\0' + b'new runtime'
        self.wine_files = {'bin/wine': b'loader', 'bin/wineserver': b'server'}
        for arch in ('i386', 'x86_64'):
            for name in ('ntdll.dll', 'winepulse.drv', 'wfm.exe'):
                self.wine_files['lib/wine/' + arch + '-windows/' + name] = pe + arch.encode()
        self.prefix = 'glibc/glibc_wine_10.0/'
        self.wine = self.root / 'wine.tar.gz'
        pack(self.wine, {self.prefix + k: v for k, v in self.wine_files.items()})
        self.records = [dict(path='drive_c/windows/system32/ntdll.dll', sourceRoot='wine',
                             source='lib/wine/x86_64-windows/ntdll.dll', bytes=999, sha256='old', mode=384, mtime=0),
                        dict(path='drive_c/windows/system32/wfm.exe', bytes=7, sha256='overlay', mode=384, mtime=0)]
        self.delta = b'current white theme and desktop overlay'
        manifest = json.dumps(self.records).encode()
        self.metadata = dict(schemaVersion=3, winePackage='glibc_wine_10.0', componentVersion=2,
                             prefixComponentVersion=3, wineRuntimeFiles={'bin/wine': 'old'},
                             assets={'manifest.json': hashlib.sha256(manifest).hexdigest(),
                                     'delta.tgz': hashlib.sha256(self.delta).hexdigest()},
                             provenance={'desktopResources': {'defaultTheme': 'light'}})
        self.base = self.root / 'base.tar.gz'
        pack(self.base, {'bundle.json': json.dumps(self.metadata).encode(),
                         'manifest.json': manifest, 'delta.tgz': self.delta})
        self.output = self.root / 'candidate.tar.gz'

    def build(self, **overrides):
        args = dict(base_sha256=m.sha(self.base), component_version=7,
                    prefix_component_version=9, revision='wine-10.0-vulkan-r1-slim')
        args.update(overrides)
        with contextlib.redirect_stdout(io.StringIO()):
            m.build(self.base, self.wine, self.prefix, m.sha(self.wine), self.output, **args)

    def test_explicit_versions_and_current_overlays_preserved(self):
        self.build()
        with tarfile.open(self.output) as archive:
            meta = json.load(archive.extractfile('bundle.json'))
            manifest = json.load(archive.extractfile('manifest.json'))
            self.assertEqual(archive.extractfile('delta.tgz').read(), self.delta)
        self.assertEqual((meta['componentVersion'], meta['prefixComponentVersion']), (7, 9))
        self.assertEqual(meta['sourceComponentSha256'], m.sha(self.wine))
        self.assertEqual(meta['provenance']['desktopResources']['defaultTheme'], 'light')
        records = {r['path']: r for r in manifest}
        self.assertEqual(records['drive_c/windows/system32/wfm.exe']['sha256'], 'overlay')
        for target, arch in (('system32', 'x86_64'), ('syswow64', 'i386')):
            for name in ('ntdll.dll', 'winepulse.drv'):
                record = records['drive_c/windows/' + target + '/' + name]
                self.assertEqual(record['sha256'], hashlib.sha256(self.wine_files['lib/wine/' + arch + '-windows/' + name]).hexdigest())
        self.assertEqual(meta['expandedBytes'], sum(r['bytes'] for r in manifest))

    def test_wrong_skeleton_digest_rejected_without_output(self):
        with self.assertRaisesRegex(ValueError, 'base_prefix_digest_mismatch'):
            self.build(base_sha256='a' * 64)
        self.assertFalse(self.output.exists())

    def test_wrong_wine_digest_rejected(self):
        with self.assertRaisesRegex(ValueError, 'wine_archive_digest_mismatch'):
            m.build(self.base, self.wine, self.prefix, 'f' * 64, self.output,
                    base_sha256=m.sha(self.base), component_version=7, prefix_component_version=9, revision='slim')
        self.assertFalse(self.output.exists())

    def test_versions_must_be_explicit_valid_integers(self):
        for overrides in ({'component_version': 0}, {'prefix_component_version': True}, {'revision': ''}):
            with self.subTest(overrides=overrides), self.assertRaisesRegex(ValueError, 'explicit_revision_required'):
                self.build(**overrides)

    def test_existing_output_is_never_overwritten(self):
        self.output.write_bytes(b'existing output')
        with self.assertRaises(FileExistsError):
            self.build()
        self.assertEqual(self.output.read_bytes(), b'existing output')


if __name__ == '__main__':
    unittest.main()
