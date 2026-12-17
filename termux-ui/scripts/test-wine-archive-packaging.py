#!/usr/bin/env python3
"""Exercise the production packer against Wine aliases on a build filesystem."""
import hashlib
import os
from pathlib import Path
import subprocess
import tarfile
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
PACKER = ROOT / 'termux-ui/scripts/native-wine-vulkan/package-wine-archive.sh'


class WineArchivePackagingTest(unittest.TestCase):
    def test_catalog_and_custom_archives_need_no_hardlinks(self):
        temporary = ROOT / 'build/agent-tmp'
        temporary.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(prefix='wine-archive-', dir=temporary) as work:
            base = Path(work)
            runtime = base / 'wine-10.0-vulkan-r1'
            (runtime / 'bin').mkdir(parents=True)
            compiler = runtime / 'bin/winegcc'
            compiler.write_bytes(b'ELF compiler fixture\0')
            compiler.chmod(0o755)
            # Reproduce tar -h following distinct symbolic aliases to one inode.
            (runtime / 'bin/winecpp').symlink_to('winegcc')
            os.link(compiler, runtime / 'bin/wineg++')
            pe = runtime / 'winevulkan.dll'
            pe.write_bytes(b'MZ' + bytes(62) + b'Wine builtin DLL\0' + bytes(1024))
            catalog = base / 'catalog'
            (catalog / 'glibc').mkdir(parents=True)
            (catalog / 'glibc/glibc_wine_10.0').symlink_to('../../wine-10.0-vulkan-r1')
            for source, member, prefix, options in (
                (base, runtime.name, runtime.name, []),
                (catalog, 'glibc', 'glibc/glibc_wine_10.0', ['--dereference']),
            ):
                with self.subTest(member=member):
                    output = base / (source.name + '.tar.xz')
                    subprocess.run(['bash', str(PACKER), str(source), str(output), member] + options,
                                   check=True, env={**os.environ, 'XZ_OPT': '-1'})
                    with tarfile.open(output) as archive:
                        self.assertFalse(any(e.islnk() for e in archive))
                        if options:
                            self.assertFalse(any(e.issym() for e in archive))
                        for alias in ('winegcc', 'winecpp', 'wineg++'):
                            entry = archive.getmember(prefix + '/bin/' + alias)
                            if alias == 'winecpp' and not options:
                                self.assertTrue(entry.issym())
                                self.assertEqual(entry.linkname, 'winegcc')
                            else:
                                self.assertTrue(entry.isfile())
                                self.assertEqual(entry.mode & 0o777, 0o755)
                            self.assertEqual(archive.extractfile(entry).read(), compiler.read_bytes())
                        self.assertEqual(
                            hashlib.sha256(archive.extractfile(prefix + '/winevulkan.dll').read()).digest(),
                            hashlib.sha256(pe.read_bytes()).digest())


if __name__ == '__main__':
    unittest.main()
