"""Serialize ownership of the Wine launcher's private VirGL endpoint."""

import errno
import fcntl
import os
from pathlib import Path
import socket
import stat
import sys
import tempfile


class Busy(Exception):
    def __init__(self, code, reason):
        super().__init__(reason)
        self.code = code


def inspect(path):
    try:
        return path.lstat()
    except FileNotFoundError:
        return None


def identity(info):
    return f"{info.st_dev}:{info.st_ino}:{info.st_ctime_ns}"


def socket_info(path, info):
    if not stat.S_ISSOCK(info.st_mode) or info.st_uid != os.getuid():
        raise Busy(2, f"unexpected endpoint type or owner: {path}")
    return identity(info)


def open_owned_file(path, flags):
    fd = os.open(path, flags | os.O_NOFOLLOW | os.O_NONBLOCK, 0o600)
    try:
        opened = os.fstat(fd)
        if not stat.S_ISREG(opened.st_mode) or opened.st_uid != os.getuid():
            raise ValueError(f"invalid owner file: {path}")
        return fd
    except BaseException:
        os.close(fd)
        raise


def read_owner(lock):
    info = inspect(lock)
    if info is None:
        return None
    if not stat.S_ISDIR(info.st_mode) or info.st_uid != os.getuid():
        raise Busy(3, f"unknown lock owner: {lock}")
    try:
        with os.fdopen(open_owned_file(lock / "pid", os.O_RDONLY)) as stream:
            pid = int(stream.read(32).strip())
        if not 1 < pid <= 2**31 - 1 or set(lock.iterdir()) != {lock / "pid"}:
            raise ValueError("invalid lock contents")
        return pid
    except (OSError, ValueError) as error:
        raise Busy(3, f"unknown lock owner: {lock}") from error


def owner_exited(pid):
    try:
        os.kill(pid, 0)
        status = Path(f"/proc/{pid}/stat").read_text()
        return status.rsplit(")", 1)[-1].split()[0] == "Z"
    except (ProcessLookupError, FileNotFoundError):
        return True
    except (OSError, IndexError):
        return False


def remove_stale_socket(path, info):
    expected = socket_info(path, info)
    try:
        with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as connection:
            connection.settimeout(0.35)
            connection.connect(str(path))
    except OSError as error:
        if error.errno != errno.ECONNREFUSED:
            raise Busy(2, f"endpoint could not be verified: {path}: {error}") from error
    else:
        raise Busy(2, f"endpoint is still listening: {path}")
    after = inspect(path)
    if after is None:
        return
    if socket_info(path, after) != expected:
        raise Busy(2, f"endpoint changed while checking ownership: {path}")
    path.unlink()
    print(f"Recovered stale VirGL socket: {path}")


def retire_lock(lock):
    # Rename as a unit so a forced exit cannot leave an empty lock at the canonical path.
    with tempfile.TemporaryDirectory(prefix=".games-vtest-retired-", dir=lock.parent) as temp:
        lock.rename(Path(temp) / "owner")


def claim(lock, path, pid):
    owner = read_owner(lock)
    if owner is not None and not owner_exited(owner):
        raise Busy(3, f"launch lock is held by PID {owner}")
    endpoint = inspect(path)
    if endpoint is not None:
        if owner is None:
            raise Busy(2, f"no launch owner recorded for endpoint: {path}")
        remove_stale_socket(path, endpoint)
    if owner is not None:
        retire_lock(lock)
        print(f"Recovered stale VirGL lock from PID {owner}")
    with tempfile.TemporaryDirectory(prefix=".games-vtest-claim-", dir=lock.parent) as temp:
        staged = Path(temp) / "owner"
        staged.mkdir(mode=0o700)
        (staged / "pid").write_text(f"{pid}\n", encoding="ascii")
        staged.rename(lock)


def release(lock, path, expected):
    info = inspect(path)
    if info is not None:
        if not expected:
            # Keep the owner record for the next launch if startup was interrupted before readiness.
            return
        if stat.S_ISSOCK(info.st_mode) and info.st_uid == os.getuid() and identity(info) == expected:
            path.unlink()
        else:
            print(f"Preserving replaced VirGL endpoint: {path}", file=sys.stderr)
    retire_lock(lock)


def manage(action, directory, pid, expected):
    if not stat.S_ISDIR(directory.lstat().st_mode) or directory.stat().st_uid != os.getuid():
        raise ValueError(f"invalid private runtime directory: {directory}")
    guard = directory / ".games-vtest.guard"
    fd = open_owned_file(guard, os.O_RDWR | os.O_CREAT)
    try:
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError as error:
            raise Busy(3, "another launch is updating VirGL ownership") from error
        if identity(guard.lstat()) != identity(os.fstat(fd)):
            raise Busy(3, "VirGL ownership guard was replaced")
        lock, path = directory / ".games-vtest.lock", directory / ".virgl_test"
        if action == "claim":
            claim(lock, path, pid)
        elif read_owner(lock) == pid:
            if action == "identify":
                info = inspect(path)
                if info is None:
                    raise Busy(2, "VirGL endpoint disappeared before startup completed")
                print(socket_info(path, info))
            elif action == "release":
                release(lock, path, expected)
        else:
            raise Busy(3, "VirGL launch no longer holds the owner lock")
    finally:
        os.close(fd)


if __name__ == "__main__":
    try:
        action, directory, pid = sys.argv[1:4]
        manage(action, Path(directory), int(pid), sys.argv[4] if len(sys.argv) == 5 else "")
    except Busy as error:
        print(error, file=sys.stderr)
        sys.exit(error.code)
    except (OSError, ValueError) as error:
        print(f"VirGL owner check failed: {error}", file=sys.stderr)
        sys.exit(1)
