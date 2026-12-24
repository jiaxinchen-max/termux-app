#!/usr/bin/env python3
"""Execute removal gates with isolated package databases, never the host package manager."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

ASSETS = Path(__file__).resolve().parents[1] / 'src/main/assets/local-games'

class CleanReinstallTests(unittest.TestCase):
    def package_case(self, mode):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary); binary = root / 'bin'; binary.mkdir()
            (root / 'old').write_text('old-only')
            mock = '#!' + sys.executable + '\n' + '''
import json, os, pathlib, sys
r=pathlib.Path(os.environ['CASE_ROOT']); mode=os.environ['CASE_MODE']; args=sys.argv[1:]
with (r/'calls').open('a') as f: f.write(json.dumps([pathlib.Path(sys.argv[0]).name]+args)+'\\n')
if pathlib.Path(sys.argv[0]).name=='dpkg-query':
 if args[-1]!='xfce4': sys.exit(1)
 if args[-2]=='-f=${Essential}': print('yes' if mode=='essential' else 'no'); sys.exit()
 if not (r/'old').exists(): sys.exit(1)
 print('hold ok installed' if mode=='held' else 'install ok installed'); sys.exit()
if '--download-only' in args:
 assert (r/'old').exists()
 sys.exit(43 if mode=='download-failure' else 0)
if '-s' in args:
 print('Purg xfce4 [1]')
 if mode=='conflict': print('Remv shared-base [1]')
 sys.exit()
if 'purge' in args:
 assert (r/'old').exists()
 if mode=='uninstall-failure': sys.exit(71)
 if mode!='residual': (r/'old').unlink()
 sys.exit()
raise AssertionError(args)
'''
            for name in ('apt-get', 'dpkg-query'):
                path = binary / name; path.write_text(mock); path.chmod(0o700)
            command = 'set -e; . "$1"; desktop_uninstall_components xfce4 dbus; test ! -e "$2/old"; printf installed > "$2/new"'
            result = subprocess.run(['sh', '-c', command, 'test', str(ASSETS/'desktop_component_uninstall.sh'), str(root)],
                env=dict(os.environ, PATH=str(binary)+os.pathsep+os.environ['PATH'], CASE_ROOT=str(root), CASE_MODE=mode), capture_output=True, text=True)
            calls = [json.loads(line) for line in (root/'calls').read_text().splitlines()]
            return result, calls, (root/'old').exists(), (root/'new').exists()

    def test_real_purge_precedes_new_install_and_shared_dependency_is_untouched(self):
        result, calls, old, new = self.package_case('success')
        self.assertEqual(0, result.returncode, result.stderr); self.assertFalse(old); self.assertTrue(new)
        actual = [c for c in calls if c[:2] == ['apt-get','purge']]
        self.assertEqual([['apt-get','purge','--allow-change-held-packages','-y','xfce4']], actual)

    def test_download_failure_does_not_uninstall(self):
        result, calls, old, new = self.package_case('download-failure')
        self.assertEqual(43, result.returncode); self.assertTrue(old); self.assertFalse(new)
        self.assertFalse(any(c[:2] == ['apt-get','purge'] for c in calls))

    def test_held_package_is_still_truly_uninstalled(self):
        result, calls, old, new = self.package_case('held')
        self.assertEqual(0, result.returncode, result.stderr); self.assertFalse(old); self.assertTrue(new)
        self.assertTrue(any(c[:2] == ['apt-get','purge'] for c in calls))

    def test_uninstall_failure_never_reaches_install(self):
        result, calls, old, new = self.package_case('uninstall-failure')
        self.assertEqual(71, result.returncode); self.assertTrue(old); self.assertFalse(new)

    def test_exit_zero_with_residual_payload_is_failure(self):
        result, calls, old, new = self.package_case('residual')
        self.assertEqual(74, result.returncode); self.assertTrue(old); self.assertFalse(new)

    def test_shared_package_removal_plan_blocks_before_purge(self):
        result, calls, old, new = self.package_case('conflict')
        self.assertEqual(65, result.returncode); self.assertTrue(old); self.assertFalse(new)
        self.assertFalse(any(c[:2] == ['apt-get','purge'] for c in calls))

    def test_essential_package_is_never_removed(self):
        result, calls, old, new = self.package_case('essential')
        self.assertEqual(65, result.returncode); self.assertTrue(old); self.assertFalse(new)
        self.assertFalse(any(c[0] == 'apt-get' for c in calls))

    def test_native_rebuild_stops_when_reset_fails(self):
        with tempfile.TemporaryDirectory() as temporary:
            root=Path(temporary); prefix=root/'usr'; binary=prefix/'bin'; binary.mkdir(parents=True)
            install=root/'install_termux_glibc_runtime.sh'; shutil.copy2(ASSETS/install.name, install)
            reset=root/'reset_termux_glibc_runtime.sh'; reset.write_text('#!/bin/sh\necho reset >> "$PREFIX/calls"\nexit 79\n')
            for name in ('apt','apt-get'):
                path=binary/name
                path.write_text('#!/bin/sh\nprintf "%s\\n" "$*" >> "$PREFIX/calls"\ncase "$*" in *--download-only*|update) exit 0 ;; *) exit 99 ;; esac\n')
                path.chmod(0o700)
            spec=root/'request'; spec.write_text(f"TERMUX_GLIBC_EVENT_FILE='{root}/event'\nTERMUX_GLIBC_LOG_FILE='{root}/log'\nTERMUX_GLIBC_REINSTALL=1\nTERMUX_GLIBC_REINSTALL_STATE='{root}/removed'\n")
            result=subprocess.run(['sh',str(install),str(spec)],env=dict(os.environ,PREFIX=str(prefix)),capture_output=True,text=True)
            self.assertNotEqual(0,result.returncode); self.assertEqual('FAILED',(root/'event').read_text().strip())
            self.assertFalse((root/'removed').exists()); calls=(prefix/'calls').read_text().splitlines()
            self.assertEqual('reset',calls[-1]); self.assertTrue(any('--download-only' in call for call in calls))
            self.assertFalse(any('install' in call and '--download-only' not in call for call in calls))

if __name__ == '__main__': unittest.main()
