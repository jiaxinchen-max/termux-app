#!/usr/bin/env python3
"""Run one bounded ADB client against an explicitly selected device."""

import argparse
import fcntl
import hashlib
import math
import os
import re
import shlex
import signal
import subprocess
import sys
import tempfile
import time
from pathlib import Path


class Cancelled(Exception):
    def __init__(self, signum):
        self.signum = signum


def validate_diagnostic(args, timeout):
    if args[:3] != ["shell", "logcat", "-d"] or timeout > 15:
        raise ValueError("Concurrent diagnosis only supports a short one-shot logcat dump")
    options = iter(args[3:])
    for option in options:
        if option == "-t" and re.fullmatch(r"[1-9][0-9]{0,3}", next(options, "")):
            continue
        if option == "-v" and next(options, "") in {"brief", "threadtime"}:
            continue
        if re.fullmatch(r"--pid=[1-9][0-9]*|(?:[A-Za-z0-9_.-]+|\*):[VDIWEFS]", option):
            continue
        raise ValueError("Unsupported read-only logcat option: " + option)


def stop_client(process):
    if process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=2)
        except subprocess.TimeoutExpired:
            process.kill()
    process.wait()


def run(adb, serial, args, timeout=30, output=None, diagnostic=False):
    """Wait for the client even on timeout or cancellation. Do not stop the shared server."""
    inventory = args in (["devices"], ["devices", "-l"])
    if not args or (not serial and not inventory) or not math.isfinite(timeout) or timeout < 5:
        raise ValueError("ADB requires an explicit device (except inventory), a command, and a timeout of at least 5 seconds")
    if diagnostic:
        validate_diagnostic(args, timeout)
    command = [str(adb)] + (["-s", serial] if serial else [])
    if args[0] == "shell":
        if len(args) == 1 or args[1].startswith("-"):
            raise ValueError("Pass a foreground Android command without adb shell options")
        # Android's watchdog also bounds the shell if the host transport stops responding.
        remote = ["toybox", "timeout", "-k", "1", str(timeout - 3), *args[1:]]
        command += ["shell", "-n", "-T", "exec " + shlex.join(remote)]
    elif inventory or args[0] in {"install", "push", "pull", "get-state", "get-serialno", "features"}:
        command += args
    else:
        raise ValueError("Unsupported device validation command: " + args[0])

    key = hashlib.sha256((os.environ.get("ADB_SERVER_SOCKET", "local") + ":" + (serial or "inventory")).encode()).hexdigest()[:16]
    lock_kind = "-logcat" if diagnostic else ""
    lock_path = Path(tempfile.gettempdir()) / ("termux-ide-adb-" + key + lock_kind + ".lock")
    with lock_path.open("a") as lock, tempfile.TemporaryFile() as captured:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError as busy:
            raise RuntimeError("An IDE ADB command is already running for " + (serial or "inventory")) from busy

        cancellation = None

        def cancel(signum, _frame):
            nonlocal cancellation
            cancellation = signum

        signals = (signal.SIGTERM, signal.SIGHUP, signal.SIGINT)
        previous = {number: signal.signal(number, cancel) for number in signals}
        process = None
        try:
            deadline = time.monotonic() + timeout
            process = subprocess.Popen(command, stdin=subprocess.DEVNULL,
                                       stdout=captured if output is None else output,
                                       stderr=subprocess.STDOUT, start_new_session=True)
            while True:
                if cancellation is not None:
                    raise Cancelled(cancellation)
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    code = 124
                    break
                try:
                    code = process.wait(timeout=min(remaining, 0.25))
                    break
                except subprocess.TimeoutExpired:
                    continue
        finally:
            try:
                if process is not None:
                    stop_client(process)
            finally:
                for number, handler in previous.items():
                    signal.signal(number, handler)
        captured.seek(0)
        return subprocess.CompletedProcess(command, code, captured.read())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", help="required except for read-only devices inventory")
    parser.add_argument("--timeout", type=float, default=30)
    parser.add_argument("--diagnostic", action="store_true", help="allow one short logcat dump during instrumentation")
    parser.add_argument("command", nargs=argparse.REMAINDER)
    options = parser.parse_args()
    command = options.command
    if command[:1] == ["--"]:
        command = command[1:]
    try:
        result = run(options.adb, options.serial, command, options.timeout, diagnostic=options.diagnostic)
    except Cancelled as error:
        return 128 + error.signum
    except (OSError, ValueError, RuntimeError) as error:
        parser.exit(1, str(error) + "\n")
    sys.stdout.buffer.write(result.stdout)
    if result.returncode == 124:
        print("ADB command timed out. Client reaped.", file=sys.stderr)
    return result.returncode


if __name__ == "__main__":
    sys.exit(main())
