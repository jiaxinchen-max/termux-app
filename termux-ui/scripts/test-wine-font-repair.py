#!/usr/bin/env python3
"""Exercise font maintenance on real registry files, including rollback and user data."""
import importlib.util
import os
from pathlib import Path
import sys
import subprocess
import tempfile
import unittest
from unittest.mock import patch

ASSETS = Path(__file__).resolve().parents[1]/'src/main/assets/local-games'
sys.path.insert(0, str(ASSETS))
import repair_wine_fonts as repair
import wine_font_registry as fonts


class FontRepairTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.prefix = self.root/'prefix'
        self.directory = self.prefix/'drive_c/windows/Fonts'
        self.directory.mkdir(parents=True)
        (self.prefix/'termux-boxmeta').mkdir()
        self.run = self.root/'run'
        self.run.mkdir()
        for name in ('NotoSansCJK-Regular.ttc', 'NotoSerifCJK-Regular.ttc', 'Custom.ttf', 'Arial.ttf'):
            (self.directory/name).write_bytes(b'user font bytes')
        self.unrelated = '[Software\\\\MyGame] 123\n#time=ab\n"save"=hex:01,\\\n  02,03\n\n'
        for hive in repair.HIVES:
            (self.prefix/hive).write_text('WINE REGISTRY Version 2\n#arch=win64\n'+self.unrelated)
        system = self.prefix/'system.reg'
        system.write_text(system.read_text()+'['+fonts.BASE+'Fonts]\n'
                          '"Custom"="Z:\\\\custom\\\\Custom.ttf"\n'
                          '"Arial (TrueType)"="Z:\\\\usr\\\\share\\\\fonts\\\\Arial.ttf"\n'
                          '['+fonts.BASE+'FontLink\\\\SystemLink]\n'
                          '"Courier New"=str(7):"Custom.ttf,Custom\\0"\n')
        (self.prefix/'save.dat').write_bytes(b'game state')

    def execute(self):
        # The process enumerator is covered separately; never inspect unrelated host Wine jobs.
        with patch.object(repair, 'require_stopped'):
            return repair.repair(self.prefix, self.directory, self.run)

    def test_repair_preserves_custom_fonts_games_and_registry_and_is_idempotent(self):
        original = {h: (self.prefix/h).read_bytes() for h in repair.HIVES}
        first = self.execute()
        self.assertNotEqual(first, 'unchanged')
        self.assertTrue(repair.ready(self.prefix))
        for hive in repair.HIVES:
            self.assertEqual((self.prefix/'termux-boxmeta/font-repair-backups'/first/hive).read_bytes(), original[hive])
            self.assertIn(self.unrelated, (self.prefix/hive).read_text())
        result = fonts.sections((self.prefix/'system.reg').read_text())
        self.assertEqual(result[fonts.BASE+'Fonts']['"Custom"'], '"Z:\\\\custom\\\\Custom.ttf"')
        self.assertEqual(result[fonts.BASE+'Fonts']['"Arial (TrueType)"'], '"Arial.ttf"')
        self.assertIn('Custom.ttf,Custom', result[fonts.BASE+'FontLink\\\\SystemLink']['"Courier New"'])
        self.assertEqual((self.directory/'Custom.ttf').read_bytes(), b'user font bytes')
        self.assertEqual((self.prefix/'save.dat').read_bytes(), b'game state')
        before = {h: (self.prefix/h).read_bytes() for h in repair.HIVES}
        self.assertEqual(self.execute(), 'unchanged')
        self.assertEqual(before, {h: (self.prefix/h).read_bytes() for h in repair.HIVES})

    def test_write_failure_restores_both_original_hives_and_marker(self):
        original = {h: (self.prefix/h).read_bytes() for h in repair.HIVES}
        atomic = repair.atomic
        failed = False
        def write(path, data):
            nonlocal failed
            if path == self.prefix/'user.reg' and not failed:
                failed = True
                raise OSError('injected write failure')
            atomic(path, data)
        with patch.object(repair, 'atomic', side_effect=write), self.assertRaises(OSError):
            self.execute()
        self.assertEqual(original, {h: (self.prefix/h).read_bytes() for h in repair.HIVES})
        self.assertFalse((self.prefix/'termux-boxmeta'/repair.MARKER).exists())
        self.assertFalse((self.prefix/'termux-boxmeta/font-repair-pending').exists())
        self.assertTrue(repair.ready(self.prefix) is False)
        self.execute()
        self.assertTrue(repair.ready(self.prefix))

    def test_running_session_or_bootstrap_is_rejected_without_changes(self):
        for lock in (self.run/'glibc-wine.lock', self.prefix.with_name('prefix.bootstrap.lock')):
            lock.mkdir()
            before = (self.prefix/'system.reg').read_bytes()
            with self.assertRaisesRegex(ValueError, 'font_runtime_busy'):
                self.execute()
            self.assertEqual(before, (self.prefix/'system.reg').read_bytes())
            self.assertTrue(lock.is_dir())
            lock.rmdir()

    def test_wineserver_process_even_without_task_state_is_rejected(self):
        proc = self.root/'proc'
        process = proc/'123'
        process.mkdir(parents=True)
        (process/'cmdline').write_bytes(b'box64\0bin/wineserver\0')
        (process/'environ').write_bytes(b'WINEPREFIX='+os.fsencode(self.prefix)+b'\0')
        with self.assertRaisesRegex(ValueError, 'font_stop_wine_first'):
            repair.require_stopped(self.prefix, proc)

    def test_android_denied_foreign_proc_stat_does_not_mask_same_uid_inspection(self):
        proc = self.root/'proc'
        (proc/'1').mkdir(parents=True)
        (proc/'123').mkdir()
        (proc/'123/cmdline').write_bytes(b'python\0worker.py\0')
        original_stat, original_read = Path.stat, Path.read_bytes
        def process_stat(path, *args, **kwargs):
            if path == proc/'1':
                raise PermissionError('foreign Android UID')
            return original_stat(path, *args, **kwargs)
        with patch.object(Path, 'stat', process_stat):
            repair.require_stopped(self.prefix, proc)
            def read(path):
                if path == proc/'123/cmdline':
                    raise PermissionError('same UID cannot be inspected')
                return original_read(path)
            with patch.object(Path, 'read_bytes', read), self.assertRaisesRegex(ValueError, 'font_process_check_failed'):
                repair.require_stopped(self.prefix, proc)

    def test_registry_symlinks_and_linked_font_directory_are_rejected(self):
        original = self.prefix/'system.reg'
        original.rename(self.root/'outside.reg')
        original.symlink_to(self.root/'outside.reg')
        with self.assertRaisesRegex(ValueError, 'font_registry_invalid'):
            self.execute()

    def test_unmanaged_crlf_registry_bytes_are_unchanged(self):
        path = self.prefix/'system.reg'
        unrelated = self.unrelated.replace('\n', '\r\n').encode()
        path.write_bytes(path.read_bytes().replace(self.unrelated.encode(), unrelated))
        self.execute()
        self.assertIn(unrelated, path.read_bytes())

    def test_readiness_checks_both_views_and_real_font_paths_without_writing(self):
        self.execute()
        system = self.prefix/'system.reg'
        key = fonts.WOW+'Fonts'
        text = system.read_text()
        values = fonts.sections(text)[key]
        values['"Noto Serif CJK SC (TrueType)"'] = '"Z:\\\\usr\\\\share\\\\fonts\\\\NotoSerifCJK-Regular.ttc"'
        broken = fonts.replace_sections(text, {key: values}).encode()
        system.write_bytes(broken)
        self.assertFalse(repair.ready(self.prefix))
        self.assertEqual(system.read_bytes(), broken)
        self.execute()
        self.assertTrue(repair.ready(self.prefix))

    def test_hex7_custom_font_links_are_preserved_and_extended(self):
        chain = 'Custom.ttf,Custom\0\0'.encode('utf-16le')
        text = ('WINE REGISTRY Version 2\n['+fonts.BASE+'FontLink\\\\SystemLink]\n'
                '"Courier New"=hex(7):'+','.join('%02x'%b for b in chain)+'\n')
        paths = ['drive_c/windows/Fonts/'+p.name for p in self.directory.iterdir()]
        result = fonts.normalize(text, 'system.reg', paths, preserve_custom=True)
        self.assertIn('Custom.ttf,Custom\\0NotoSansCJK', result)
        self.assertEqual(result, fonts.normalize(result, 'system.reg', paths, preserve_custom=True))

    def wine_shared_fontlink(self):
        """Wine 10 persists WOW FontLink as a registry link, as on the Xiaomi 11."""
        system = self.prefix/'system.reg'
        text = system.read_text()
        key = fonts.WOW+'FontLink\\\\SystemLink'
        start = text.index('['+key+']')
        end = text.find('\n[', start+1)
        text = text[:start] + (text[end+1:] if end >= 0 else '')
        target = r'\Registry\Machine\Software\Microsoft\Windows NT\CurrentVersion\FontLink'
        raw = ','.join('%02x'%b for b in target.encode('utf-16le'))
        system.write_text(text+'\n['+fonts.WOW+'FontLink]\n"SymbolicLinkValue"=hex(6):'+raw+'\n')

    def test_wine_shared_wow_fontlink_is_ready_without_writing(self):
        self.execute()
        self.wine_shared_fontlink()
        before = {p: (p.read_bytes(), p.stat().st_mtime_ns)
                  for p in self.prefix.rglob('*') if p.is_file()}
        self.assertTrue(repair.ready(self.prefix))
        self.assertEqual(before, {p: (p.read_bytes(), p.stat().st_mtime_ns) for p in before})
        # Explicit maintenance must not re-create a shadow WOW child under a valid link.
        self.execute()
        self.assertNotIn(fonts.WOW+'FontLink\\\\SystemLink',
                         fonts.sections((self.prefix/'system.reg').read_text()))
        self.assertEqual(self.execute(), 'unchanged')

    def test_semantically_equivalent_hex7_fontlinks_are_ready(self):
        self.execute()
        system = self.prefix/'system.reg'
        text = system.read_text()
        for filename, family in (fonts.SANS, fonts.SERIF):
            old = 'str(7):"'+filename+','+family+'\\0"'
            raw = (filename+','+family+'\0\0').encode('utf-16le')
            text = text.replace(old, 'hex(7):'+','.join('%02x'%b for b in raw))
        system.write_text(text)
        self.assertTrue(repair.ready(self.prefix))

    def test_fontlink_must_contain_the_required_font_not_just_noto_text(self):
        self.execute()
        system = self.prefix/'system.reg'
        system.write_text(system.read_text().replace(
            'NotoSansCJK-Regular.ttc,Noto Sans CJK SC', 'Missing.ttf,Noto Something'))
        self.assertFalse(repair.ready(self.prefix))

    def test_registry_links_reject_outside_targets_and_cycles(self):
        self.execute()
        self.wine_shared_fontlink()
        system = self.prefix/'system.reg'
        good = system.read_text()
        link = fonts.WOW+'FontLink'
        for target in (r'\Registry\Machine\Software\Elsewhere',
                       r'\Registry\Machine\Software\Wow6432Node\Microsoft\Windows NT\CurrentVersion\FontLink'):
            raw = ','.join('%02x'%b for b in target.encode('utf-16le'))
            system.write_text(fonts.replace_sections(good, {link: {'"SymbolicLinkValue"': 'hex(6):'+raw}}))
            self.assertFalse(repair.ready(self.prefix))
        system.write_text(fonts.replace_sections(good, {link: {'"SymbolicLinkValue"': 'hex(6):ff'}}))
        self.assertFalse(repair.ready(self.prefix))

    def test_shared_link_does_not_hide_missing_base_fallback_or_font(self):
        self.execute()
        self.wine_shared_fontlink()
        system = self.prefix/'system.reg'
        good = system.read_text()
        system.write_text(good.replace('"Arial"=str(7):', '"NotArial"=str(7):'))
        self.assertFalse(repair.ready(self.prefix))
        system.write_text(good)
        (self.directory/fonts.SANS[0]).unlink()
        self.assertFalse(repair.ready(self.prefix))

    def test_killed_worker_is_recovered_before_retry_without_losing_original_backup(self):
        before = {h: (self.prefix/h).read_bytes() for h in repair.HIVES}
        program = '''import os,sys
from pathlib import Path
sys.path.insert(0,sys.argv[1])
import repair_wine_fonts as m
p=Path(sys.argv[2]); original=m.atomic
def crash(path,data):
 original(path,data)
 if path==p/'system.reg': os._exit(99)
m.atomic=crash
m.require_stopped=lambda prefix: None
m.repair(p,p/'drive_c/windows/Fonts',Path(sys.argv[3]))
'''
        result = subprocess.run([sys.executable, '-c', program, str(ASSETS), str(self.prefix), str(self.run)], timeout=10)
        self.assertEqual(result.returncode, 99)
        pending = self.prefix/'termux-boxmeta/font-repair-pending'
        self.assertTrue(pending.is_file())
        self.assertFalse(repair.ready(self.prefix))
        backup = self.prefix/'termux-boxmeta/font-repair-backups'/pending.read_text()
        self.execute()
        self.assertTrue(repair.ready(self.prefix))
        self.assertFalse(pending.exists())
        for hive, data in before.items():
            self.assertEqual((backup/hive).read_bytes(), data)


if __name__ == '__main__':
    unittest.main()
