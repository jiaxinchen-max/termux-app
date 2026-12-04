#!/usr/bin/env python3
"""Run one Linux build as a child subreaper, including Gradle's single-use daemon."""
import ctypes
import os
import signal
import subprocess
import sys
import time
from pathlib import Path


def run(command):
    if sys.platform != 'linux':
        raise SystemExit('Build supervision requires the remote Linux builder')
    if ctypes.CDLL(None, use_errno=True).prctl(36, 1, 0, 0, 0):  # PR_SET_CHILD_SUBREAPER
        raise OSError(ctypes.get_errno(), 'Cannot enable child subreaping')
    process = subprocess.Popen(command, start_new_session=True)
    interrupted = []
    def forward(number, frame):
        interrupted.append(number)
        try: os.killpg(process.pid, number)
        except ProcessLookupError: pass
    for number in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP):
        signal.signal(number, forward)
    code = process.wait()
    # Daemons may briefly outlive the wrapper. Reap adopted children; terminate only
    # this supervisor's remaining descendants, never unrelated builder processes.
    start = time.monotonic()
    while True:
        try:
            while os.waitpid(-1, os.WNOHANG)[0]: pass
        except ChildProcessError:
            break
        children = Path('/proc/self/task/%d/children' % os.getpid()).read_text().split()
        if not children: break
        elapsed = time.monotonic() - start
        if elapsed > 10:
            for pid in children:
                try: os.kill(int(pid), signal.SIGKILL if elapsed > 13 else signal.SIGTERM)
                except ProcessLookupError: pass
        if elapsed > 16:
            raise RuntimeError('Build children were not reaped; stopped')
        time.sleep(.05)
    return 128 + interrupted[-1] if interrupted else code if code >= 0 else 128 - code


if __name__ == '__main__':
    command = sys.argv[1:]
    if command[:1] == ['--']: command.pop(0)
    if not command: raise SystemExit('Expected a build command')
    raise SystemExit(run(command))
