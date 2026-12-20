#!/usr/bin/env python3
"""Execute the shipped Wine mapping/launch code against isolated directories."""
import os
from pathlib import Path
import shlex
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'termux-ui/src/main/assets/local-games'
HELPER = ASSETS / 'wine_shared_storage.sh'
TMP = ROOT / 'build/agent-tmp/wine-desktop-shared-storage/tests'
TMP.mkdir(parents=True, exist_ok=True)


class SharedStorageTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=TMP)
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.shared = self.root / 'shared storage'
        self.shared.mkdir()
        (self.shared / 'photo.txt').write_text('shared contents')
        self.home = self.root / 'home'
        (self.home / 'storage').mkdir(parents=True)
        (self.home / 'storage/shared').symlink_to(self.shared)
        self.prefix = self.root / 'prefix'
        (self.prefix / 'dosdevices').mkdir(parents=True)
        self.game = self.root / 'game'
        self.game.mkdir()
        self.env = dict(os.environ, TEST_ROOT=str(self.root), TEST_HOME=str(self.home),
                        TEST_SHARED=str(self.shared), TEST_PREFIX=str(self.prefix), TEST_GAME=str(self.game))

    def shell(self, code, helper=True, check=True):
        source = '. ' + shlex.quote(str(HELPER)) + '\n' if helper else ''
        result = subprocess.run(['sh', '-eu', '-c', source + code], env=self.env,
                                capture_output=True, text=True, timeout=15)
        if check:
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        return result

    def test_fallback_resolves_real_directory_and_reads_same_file(self):
        result = self.shell('wine_shared_storage_resolve "$TEST_HOME" "$TEST_ROOT/missing"; '
                            'cat "$WINE_SHARED_SOURCE/photo.txt"; printf "|%s" "$WINE_SHARED_SOURCE"')
        self.assertEqual(result.stdout, 'shared contents|' + str(self.shared))

    def test_primary_alias_wins_without_hardcoded_android_user(self):
        other = self.root / 'storage/emulated/12'
        other.mkdir(parents=True)
        result = self.shell('wine_shared_storage_resolve "$TEST_HOME" "$TEST_ROOT/storage/emulated/12"; '
                            'printf "%s" "$WINE_SHARED_SOURCE"')
        self.assertEqual(result.stdout, str(other))

    def test_root_and_dangling_link_never_become_a_bind(self):
        (self.home / 'storage/shared').unlink()
        (self.home / 'storage/shared').symlink_to(self.root / 'missing')
        result = self.shell('wine_shared_storage_resolve "$TEST_HOME" / && exit 9; '
                            'test -z "$WINE_SHARED_SOURCE"')
        self.assertEqual(result.returncode, 0)

    def test_proot_delimiter_in_path_is_rejected(self):
        invalid = self.root / 'invalid:source'
        invalid.mkdir()
        (self.home / 'storage/shared').unlink()
        result = self.shell('wine_shared_storage_resolve "$TEST_HOME" "$TEST_ROOT/invalid:source" && exit 9; '
                            'test -z "$WINE_SHARED_SOURCE"')
        self.assertEqual(result.returncode, 0)

    def test_native_g_reads_and_writes_same_files_and_preserves_d(self):
        (self.prefix / 'dosdevices/d:').symlink_to(self.game)
        self.shell('wine_shared_storage_drive "$TEST_PREFIX" "$TEST_SHARED" "$TEST_GAME"; '
                   'test "$(cat "$TEST_PREFIX/dosdevices/g:/photo.txt")" = "shared contents"; '
                   'printf modified > "$TEST_PREFIX/dosdevices/g:/created.txt"')
        self.assertEqual((self.shared / 'created.txt').read_text(), 'modified')
        self.assertEqual(os.readlink(self.prefix / 'dosdevices/d:'), str(self.game))
        self.assertFalse((self.prefix / 'dosdevices/s:').exists())

    def test_old_empty_game_g_is_replaced_and_repeat_is_safe(self):
        (self.prefix / 'dosdevices/g:').symlink_to(self.game)
        self.shell('wine_shared_storage_drive "$TEST_PREFIX" "$TEST_SHARED" "$TEST_GAME"; '
                   'wine_shared_storage_drive "$TEST_PREFIX" "$TEST_SHARED" "$TEST_GAME"')
        self.assertEqual(os.readlink(self.prefix / 'dosdevices/g:'), str(self.shared))
        self.assertEqual(list((self.prefix / 'dosdevices').iterdir()), [self.prefix / 'dosdevices/g:'])

    def test_managed_source_changes_and_disappears_without_stale_g(self):
        self.shell('wine_shared_storage_drive "$TEST_PREFIX" "$TEST_SHARED" "$TEST_GAME"')
        replacement = self.root / 'replacement'
        replacement.mkdir()
        self.shell('wine_shared_storage_drive "$TEST_PREFIX" "$TEST_ROOT/replacement" "$TEST_GAME"')
        self.assertEqual(os.readlink(self.prefix / 'dosdevices/g:'), str(replacement))
        self.shell('wine_shared_storage_drive "$TEST_PREFIX" "" "$TEST_GAME"', check=False)
        self.assertFalse((self.prefix / 'dosdevices/g:').is_symlink())
        self.assertTrue((self.shared / 'photo.txt').exists())

    def test_user_g_link_and_real_directory_are_preserved(self):
        custom = self.root / 'custom'
        custom.mkdir()
        drive = self.prefix / 'dosdevices/g:'
        drive.symlink_to(custom)
        self.assertNotEqual(self.shell('wine_shared_storage_drive "$TEST_PREFIX" "$TEST_SHARED" "$TEST_GAME"',
                                       check=False).returncode, 0)
        self.assertEqual(os.readlink(drive), str(custom))
        drive.unlink()
        drive.mkdir()
        (drive / 'keep.txt').write_text('keep')
        self.assertNotEqual(self.shell('wine_shared_storage_drive "$TEST_PREFIX" "$TEST_SHARED" "$TEST_GAME"',
                                       check=False).returncode, 0)
        self.assertEqual((drive / 'keep.txt').read_text(), 'keep')

    def test_symlinked_ownership_receipt_is_not_written_through(self):
        outside = self.root / 'user-file'
        outside.write_text('keep')
        (self.prefix / '.games-shared-drive-g').symlink_to(outside)
        self.shell('wine_shared_storage_drive "$TEST_PREFIX" "$TEST_SHARED" "$TEST_GAME"', check=False)
        self.assertEqual(outside.read_text(), 'keep')
        self.assertFalse((self.prefix / 'dosdevices/g:').exists())

    def test_receipt_preparation_failure_preserves_legacy_g(self):
        (self.prefix / 'dosdevices/g:').symlink_to(self.game)
        result = self.shell('mktemp() { case "$1" in */.shared-g-owner.*) return 1 ;; '
                            '*) command mktemp "$@" ;; esac; }; '
                            'wine_shared_storage_drive "$TEST_PREFIX" "$TEST_SHARED" "$TEST_GAME"', check=False)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(os.readlink(self.prefix / 'dosdevices/g:'), str(self.game))

    def test_receipt_publish_failure_rolls_back_a_new_mapping(self):
        result = self.shell('mv() { for arg do case "$arg" in */.games-shared-drive-g) return 1 ;; esac; done; '
                            'command mv "$@"; }; '
                            'wine_shared_storage_drive "$TEST_PREFIX" "$TEST_SHARED" "$TEST_GAME"', check=False)
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse((self.prefix / 'dosdevices/g:').is_symlink())
        self.assertFalse((self.prefix / '.games-shared-drive-g').exists())

    def native_launch(self, desktop):
        script = (ASSETS / 'start_termux_box_game.sh').read_text()
        body = script[script.index('# Mount the imported root'):script.index('WINE_PID=$!')]
        files = self.root / 'files'
        (files / 'home/storage').mkdir(parents=True)
        (files / 'home/storage/shared').symlink_to(self.shared)
        setup = '\n'.join([
            'TERMUX_FILES_DIR=' + shlex.quote(str(files)),
            'GAMES_RUNTIME_SCRIPT_DIR=' + shlex.quote(str(ASSETS)),
            'TERMUX_BOX_GAME_ID=test; TERMUX_BOX_GAME_ROOT="$TEST_GAME"; TERMUX_BOX_GAME_WORKDIR="$TEST_GAME"',
            'TERMUX_BOX_GAME_EXECUTABLE=game.exe; WINEPREFIX="$TEST_PREFIX"; RESOLUTION=800x600; LC_ALL=C',
            'TERMUX_BOX_DESKTOP_ONLY=' + str(int(desktop)),
            "TERMUX_BOX_LAUNCH_LOG=\"$TEST_ROOT/wine.log\"; CONTROLLER_WRAPPER='C:\\windows\\wine-bridge.exe'",
            'run_container_wine() { printf "%s\\n" "$@"; }',
        ])
        self.shell(setup + '\n' + body + '\nwait $!\n', helper=False)
        return (self.root / 'wine.log').read_text()

    def test_actual_native_desktop_launcher_g_points_to_shared(self):
        output = self.native_launch(True)
        self.assertEqual(os.readlink(self.prefix / 'dosdevices/g:'), str(self.shared))
        self.assertIn('C:\\windows\\wine-bridge.exe\n/desktop-service\n', output)

    def test_actual_native_game_still_launches_from_game_g(self):
        output = self.native_launch(False)
        self.assertEqual(os.readlink(self.prefix / 'dosdevices/g:'), str(self.game))
        self.assertIn('G:\\game.exe', output)

    def test_proot_arguments_keep_spaces_and_map_all_aliases(self):
        result = self.shell('WINE_SHARED_SOURCE="$TEST_SHARED"; '
                            'proot_exec_bound() { printf "<%s>\\n" "$@"; }; '
                            'wine_shared_proot_exec -r rootfs /bin/sh -c "echo hello"')
        for target in ['/sdcard', str(self.shared), '/root/storage/shared']:
            self.assertIn('<' + str(self.shared) + ':' + target + '!>', result.stdout)
        self.assertIn('<echo hello>', result.stdout)

    def test_proot_unavailable_source_adds_no_bind(self):
        result = self.shell('WINE_SHARED_SOURCE=; proot_exec_bound() { printf "%s\\n" "$@"; }; '
                            'wine_shared_proot_exec -r rootfs /bin/true')
        self.assertEqual(result.stdout, '-r\nrootfs\n/bin/true\n')

    def test_actual_proot_desktop_arguments_keep_hangover_translation(self):
        script = (ASSETS / 'start_rootfs_game.sh').read_text()
        body = script[script.index('if [ "$DESKTOP_ONLY" = 1 ]; then',
                                  script.index('# X11 is needed')):
                      script.index('GAMES_EFFECTIVE_CPU_CORES=')]
        for translator in ['box64', 'hangover']:
            with self.subTest(translator=translator):
                setup = '\n'.join([
                    'DESKTOP_ONLY=1; RESOLUTION=1280x720; LOG_PATH=/dev/null',
                    'RUNTIME_TRANSLATOR=' + translator,
                    "GUEST_WINE=/opt/wine/bin/wine; CONTROLLER_WRAPPER='C:\\windows\\wine-bridge.exe'",
                ])
                result = self.shell(setup + '\n' + body + '\nprintf "%s\\n" "$@"', helper=False)
                expected = ['explorer', '/desktop=shell,1280x720',
                            'C:\\windows\\wine-bridge.exe', '/desktop-service']
                if translator != 'hangover':
                    expected.insert(0, '/opt/wine/bin/wine')
                self.assertEqual(result.stdout.splitlines(), expected)


if __name__ == '__main__':
    unittest.main(verbosity=2)
