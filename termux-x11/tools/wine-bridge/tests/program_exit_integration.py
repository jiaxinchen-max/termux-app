#!/usr/bin/env python3
"""Process completion with real Wine Jobs; no window-absence exit heuristic."""
import argparse
import json
from pathlib import Path
import socket
import time
import subprocess
import re
import shutil
from types import SimpleNamespace
from integration import Session, wait_for, packet, windows


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--wine', required=True)
    parser.add_argument('--bridge', required=True, type=Path)
    parser.add_argument('--probe', required=True, type=Path)
    parser.add_argument('--output', required=True, type=Path)
    base = parser.parse_args()
    base.bridge = base.bridge.resolve()
    base.probe = base.probe.resolve()
    passed = []
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as android:
        android.bind(('127.0.0.1', 7947))
        # Without /borderless, a live desktop continues to own the session.
        session = Session(base, mode='helper-exit47')
        try:
            wait_for(lambda: 'root-exiting=47' in session.text(), 'helper root exit')
            time.sleep(3)
            assert session.process.poll() is None, 'Desktop lifetime changed'
            android.sendto(packet(0), ('127.0.0.1', 7946))
            assert session.process.wait(timeout=10) == 0
            passed.append('Desktop mode still waits for its owned desktop helper')
        finally:
            # WB_EXIT=0; explicit stop cleans the helper through the owned Job.
            android.sendto(packet(0), ('127.0.0.1', 7946))
            session.close()

        session = Session(base, mode='helper-exit47', options=('/borderless', '1024x768'))
        try:
            wait_for(lambda: 'root-exiting=47' in session.text(), 'program root exit')
            assert session.process.wait(timeout=10) == 47, 'Root crash code lost'
            assert 'only Wine helpers remain' in (session.directory / 'bridge.log').read_text()
            helper = re.search(r'helper=(\d+)', session.text()).group(1)
            subprocess.run([base.wine, str(base.probe), windows(session.directory / 'gone'),
                            windows(session.stop), 'check-gone', helper], check=True, timeout=10)
            passed.append('Program-only finishes with root exit47 despite a live owned Wine explorer')
        finally:
            android.sendto(packet(0), ('127.0.0.1', 7946))
            session.close()

        for mode in ('launcher', 'headless-launcher', 'window'):
            session = Session(base, mode=mode, options=('/borderless', '1024x768'))
            try:
                wait_for(lambda: 'spawn=' in session.text() if mode.endswith('launcher') else 'hwnd=' in session.text(), mode)
                time.sleep(3)
                assert session.process.poll() is None, mode
                session.stop.touch()
                assert session.process.wait(timeout=10) == 0
                passed.append(mode + ': live game descendant/minimized or headless process keeps session alive')
            finally:
                session.close()

        # A program named like a Wine helper outside the system directories is still a game.
        fake = base.probe.parent / 'conhost.exe'
        shutil.copy2(base.probe, fake)
        fake_base = SimpleNamespace(wine=base.wine, bridge=base.bridge, probe=fake)
        session = Session(fake_base, mode='headless-launcher', options=('/borderless', '1024x768'))
        try:
            wait_for(lambda: 'spawn=' in session.text(), 'fake helper descendant')
            time.sleep(3)
            assert session.process.poll() is None
            session.stop.touch()
            assert session.process.wait(timeout=10) == 0
            passed.append('A helper basename outside the Wine system directories never triggers automatic cleanup')
        finally:
            session.close()
    base.output.write_text(json.dumps({'passed': passed}, indent=2) + '\n')
    print(json.dumps({'passed': len(passed)}))


if __name__ == '__main__':
    main()
