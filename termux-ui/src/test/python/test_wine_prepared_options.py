"""Exercise the persistent prefix options without a game session."""
import importlib.util
import hashlib
import struct
import tempfile
import unittest
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[2] / 'main' / 'assets' / 'local-games'
spec = importlib.util.spec_from_file_location('wine_prepared_options', ASSETS / 'wine_prepared_options.py')
settings = importlib.util.module_from_spec(spec)
spec.loader.exec_module(settings)


class WinePreparedOptionsTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.prefix = self.root / 'prefix'
        (self.prefix / 'drive_c/windows/system32').mkdir(parents=True)
        (self.prefix / '.games-runtime').mkdir()
        (self.prefix / 'dosdevices').mkdir()
        self.actual = self.prefix / 'user.reg'
        self.write_hive(96)
        self.options = {name: '' for name in settings.REGISTRY_OPTIONS}
        self.options.update(wine='rootfs_wine_10.0', GAMES_WINE_THEME='', GAMES_DRIVE_D='', GAMES_DRIVE_E='')

    def write_hive(self, dpi):
        self.actual.write_text('WINE REGISTRY Version 2\n\n'
                               '[Control Panel\\\\Desktop] 1234\n'
                               f'"LogPixels"=dword:{dpi:08x}\n'
                               '"Unmanaged"="Keep me"\n', encoding='utf-8')

    def apply(self, dpi):
        self.options['GAMES_WINE_DPI'] = dpi
        settings.apply(self.prefix, self.options)

    def test_repeat_launch_requires_no_registry_rewrite(self):
        self.apply('120')
        self.assertIn('"LogPixels"=dword:00000078', self.actual.read_text())
        prior = self.actual.stat().st_ino, self.actual.stat().st_mtime_ns
        self.apply('120')
        self.assertEqual(prior, (self.actual.stat().st_ino, self.actual.stat().st_mtime_ns))
        settings.apply(self.prefix, self.options, check_only=True)
        self.assertIn('"Unmanaged"="Keep me"', self.actual.read_text())

    def test_switches_value_and_recovers_default(self):
        self.apply('120')
        self.apply('144')
        self.assertIn('"LogPixels"=dword:00000090', self.actual.read_text())
        self.apply('')
        self.assertIn('"LogPixels"=dword:00000060', self.actual.read_text())

    def test_does_not_acknowledge_an_invalidated_hive(self):
        self.apply('120')
        self.write_hive(96)
        with self.assertRaisesRegex(ValueError, 'settings changed'):
            settings.apply(self.prefix, self.options, check_only=True)
        self.apply('120')
        settings.apply(self.prefix, self.options, check_only=True)

    def test_missing_value_joins_existing_section_and_round_trips_unicode(self):
        background = r'C:\照片🌻.bmp'
        self.options['GAMES_WINE_BACKGROUND'] = background
        self.apply('')
        text = self.actual.read_text()
        self.assertEqual(1, text.count('[' + settings.DESKTOP.replace(chr(92), chr(92) * 2) + ']'))
        owned = settings.key(settings.DESKTOP, 'Wallpaper')
        self.assertEqual(background, settings.read_hive(text, {owned})[owned])

    def test_imported_wallpaper_is_copied_to_c_drive_and_restores_default(self):
        # One blue pixel in a bottom-up, 24-bit BMP row with one padding byte.
        bmp = (struct.pack('<2sIHHI', b'BM', 58, 0, 0, 54)
               + struct.pack('<IiiHHIIiiII', 40, 1, 1, 1, 24, 0, 4, 0, 0, 0, 0)
               + b'\xff\x00\x00\x00')
        digest = hashlib.sha256(bmp).hexdigest()
        store = self.root / 'wallpapers'
        store.mkdir()
        (store / (digest + '.bmp')).write_bytes(bmp)
        self.options[settings.WALLPAPER] = settings.WALLPAPER_ASSET + digest

        settings.apply(self.prefix, self.options, wallpaper_directory=store)
        installed = self.prefix / 'drive_c/windows/termux-wallpapers' / (digest + '.bmp')
        self.assertEqual(bmp, installed.read_bytes())
        wallpaper_key = settings.key(settings.DESKTOP, 'Wallpaper')
        self.assertEqual(r'C:\windows\termux-wallpapers' + '\\' + installed.name,
                         settings.read_hive(self.actual.read_text(), {wallpaper_key})[wallpaper_key])
        settings.apply(self.prefix, self.options, check_only=True)

        installed.write_bytes(b'invalid image')
        with self.assertRaisesRegex(ValueError, 'prepared Wine wallpaper changed'):
            settings.apply(self.prefix, self.options, check_only=True)
        settings.apply(self.prefix, self.options, wallpaper_directory=store)
        self.assertEqual(bmp, installed.read_bytes())

        self.options[settings.WALLPAPER] = ''
        settings.apply(self.prefix, self.options)
        self.assertNotIn(wallpaper_key, settings.read_hive(self.actual.read_text(), {wallpaper_key}))
        self.assertFalse(installed.exists())

    def test_switches_and_restores_only_its_drive(self):
        original = self.root / 'original'
        selected = self.root / 'selected'
        original.mkdir()
        selected.mkdir()
        link = self.prefix / 'dosdevices/d:'
        link.symlink_to(original)
        self.options['GAMES_DRIVE_D'] = str(selected)
        self.apply('')
        self.assertEqual(selected, link.readlink())
        self.options['GAMES_DRIVE_D'] = ''
        self.apply('')
        self.assertEqual(original, link.readlink())

    def test_prepared_dll_change_invalidates_resource_check(self):
        dll = self.prefix / 'drive_c/windows/system32/d3d11.dll'
        dll.write_bytes(b'original')
        settings.resources(self.prefix, 'rootfs-dx', 'v1', publish=True)
        settings.resources(self.prefix, 'rootfs-dx', 'v1', publish=False)
        dll.write_bytes(b'different')
        with self.assertRaises(SystemExit):
            settings.resources(self.prefix, 'rootfs-dx', 'v1', publish=False)


if __name__ == '__main__':
    unittest.main()
