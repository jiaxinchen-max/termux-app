#!/usr/bin/env python3
"""Real windows, Job ownership and client geometry; uses an isolated 1024x768 X display."""
import argparse
import json
from pathlib import Path
import socket
import struct
import subprocess
import time

from integration import Session, packet, wait_for, windows


def geometries(text, name="geometry"):
    return [tuple(map(int, line.split("=", 1)[1].split(",")))
            for line in text.splitlines() if line.startswith(name + "=")]


def full(geometry):
    # pid, HWND, client x/y/w/h, style, exstyle, has-menu
    return geometry[2:6] == (0, 0, 1024, 768) and not geometry[6] & 0x00cf0000


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--wine", required=True)
    parser.add_argument("--bridge", required=True, type=Path)
    parser.add_argument("--probe", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    base = parser.parse_args()
    base.bridge = base.bridge.resolve(); base.probe = base.probe.resolve()
    passed, fixtures = [], []

    def inspect(session, hwnd):
        target = session.directory / f"inspect-{time.monotonic_ns()}"
        subprocess.run([base.wine, str(base.probe), windows(target), windows(session.stop), "inspect", str(hwnd)],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=10)
        return geometries(target.read_text(), "inspect")[-1]

    def last_full(session):
        values = [value for value in geometries(session.text()) if value[6] & 0x10000000]
        return values[-1] if values and full(values[-1]) else None

    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as android:
        android.bind(("127.0.0.1", 7947))

        def send(value):
            android.sendto(value, ("127.0.0.1", 7946))

        session = Session(base, mode="child")
        fixtures.append(str(session.directory))
        try:
            original = wait_for(lambda: geometries(session.text()), "baseline window")[-1]
            assert original[2] > 0 and original[3] > 0 and original[4] < 1024 and original[5] < 768, original
            assert original[6] & 0x00c00000 and original[8] == 1, original
            passed.append({"case": "Unchanged ordinary launch reproduces smaller offset client inside container", "geometry": original})
        finally:
            session.close()

        session = Session(base, mode="child", options=("/borderless", "1024x768"),
                          extra=("中文 参数", "", 'quote"inside'))
        fixtures.append(str(session.directory))
        unrelated = None
        try:
            first = wait_for(lambda: last_full(session), "borderless main client")
            assert "arg1=中文 参数\n" in session.text() and "arg2=\n" in session.text()
            assert 'arg3=quote"inside\n' in session.text()
            wait_for(lambda: "borderless applied" in (session.directory / "bridge.log").read_text(), "confirmed geometry")
            assert first[8] == 1  # The menu object remains intact; its row is above the visible container.
            passed.append({"case": "Borderless hides non-client area, fills exact container, preserves menu object/argv", "geometry": first})

            # Absolute input near the bottom-right reaches the fullscreen client.
            send(packet(7, struct.pack("<IIHHhB", 10, 0x8001, 900 * 65535 // 1024, 700 * 65535 // 768, 0, 0)))
            for flags in (2, 4):
                send(packet(7, struct.pack("<IIhhhB", 10, flags, 0, 0, 0, 0)))
            for flags in (0, 2):
                send(packet(11, struct.pack("<BI", 65, flags)))
            wait_for(lambda: all(value in session.text() for value in
                     ("mouse-down\n", "mouse-up\n", "key-down=65\n", "key-up=65\n")), "fullscreen input")
            position = next(line.split("=", 1)[1] for line in session.text().splitlines() if line.startswith("mouse-position="))
            x, y = map(int, position.split(",")); assert abs(x - 900) <= 2 and abs(y - 700) <= 2, position
            passed.append({"case": "Fullscreen client receives bottom-right click and keyboard", "client_click": [x, y]})

            Path(str(session.stop) + ".dialog").touch()
            dialog = wait_for(lambda: geometries(session.text(), "dialog-geometry"), "owned dialog")[-1]
            # Inspect after the policy has had several opportunities to process the modal.
            time.sleep(1)
            after = inspect(session, dialog[1])
            assert after[2:9] == dialog[2:9] and not full(after), (dialog, after)
            assert full(inspect(session, first[1]))
            passed.append({"case": "Owned dialog retains its geometry and decorations", "geometry": after})

            other_log = session.directory / "unrelated"
            other_stop = session.directory / "unrelated-stop"
            unrelated = subprocess.Popen([base.wine, str(base.probe), windows(other_log), windows(other_stop), "child"],
                                         stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            other = wait_for(lambda: geometries(other_log.read_text()) if other_log.exists() else None, "unrelated window")[-1]
            time.sleep(1)
            after = inspect(session, other[1])
            assert after[2:9] == other[2:9], (other, after)
            other_stop.touch(); assert unrelated.wait(timeout=10) == 0
            passed.append({"case": "Same-class unrelated process is never resized", "geometry": after})

            count = len(geometries(session.text()))
            Path(str(session.stop) + ".resize").touch()
            wait_for(lambda: len(geometries(session.text())) > count + 1 and last_full(session), "resize reconciliation")
            old_hwnd = first[1]
            Path(str(session.stop) + ".recreate").touch()
            replacement = wait_for(lambda: value if (value := last_full(session)) and value[1] != old_hwnd else None,
                                   "recreated window")
            passed.append({"case": "Resize and replacement window are reconciled without relaunch", "geometry": replacement})
            Path(str(session.stop) + ".handoff").touch()
            handed_off = wait_for(lambda: value if (value := last_full(session)) and value[0] != replacement[0] else None,
                                 "hidden launcher handoff")
            parent = inspect(session, replacement[1])
            assert not parent[6] & 0x10000000, parent
            assert parent[8] == 1, parent
            passed.append({"case": "Hidden launcher stays hidden when fullscreen passes to its child", "geometry": handed_off})
        finally:
            if unrelated and unrelated.poll() is None:
                (session.directory / "unrelated-stop").touch(); unrelated.wait(timeout=10)
            session.close()
        assert session.process.returncode == 0

        session = Session(base, mode="launcher", options=("/borderless", "1024x768"))
        fixtures.append(str(session.directory))
        try:
            child = wait_for(lambda: last_full(session), "launcher descendant fullscreen")
            assert session.process.poll() is None
            assert session.text().count("pid=") == 3, session.text()
            passed.append({"case": "Job policy follows grandchild after two intermediate launchers exit", "geometry": child})
            send(packet(0)); assert session.process.wait(timeout=10) == 0
            assert not session.stop.exists()
        finally:
            session.close()

        session = Session(base, mode="fixed", options=("/borderless", "1024x768"))
        fixtures.append(str(session.directory))
        try:
            log = session.directory / "bridge.log"
            wait_for(lambda: "adjustment stopped" in log.read_text(), "bounded rejected resize")
            attempts = log.read_text().count("borderless attempt=")
            time.sleep(1)
            assert log.read_text().count("borderless attempt=") == attempts == 3
            assert session.process.poll() is None and not last_full(session)
            fixed = geometries(session.text())[-1]
            assert fixed[2] == (1024 - fixed[4]) // 2 and fixed[3] == (768 - fixed[5]) // 2, fixed
            passed.append({"case": "Fixed-size game stays centered/alive; retries stop after three attempts", "attempts": attempts,
                           "geometry": fixed})
        finally:
            session.close()

        for value in ("0x768", "32768x1", "1x32768", "01024x768", "+1024x768", "1024X768", "1024x768junk", "1024x", "1", "-1x768"):
            completed = subprocess.run([base.wine, str(base.bridge), "/borderless", value, "Z:\\missing.exe"],
                                       stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=10)
            assert completed.returncode == 2, (value, completed.stdout)
        passed.append({"case": "Malformed and out-of-range geometry is rejected before target creation", "inputs": 10})

    base.output.write_text(json.dumps({"passed": passed, "fixtures": fixtures}, indent=2) + "\n")
    print(f"{len(passed)} real borderless Wine scenarios passed")


if __name__ == "__main__":
    main()
