#!/usr/bin/env python3
"""Explicit, stopped-prefix font maintenance. Never called to mutate at game launch."""
import argparse
from contextlib import contextmanager
import fcntl
import json
import os
from pathlib import Path
import shutil
import signal
import stat
import uuid

from wine_font_registry import normalize, sections, effective_section, multi_string, BASE, WOW, SANS, SERIF

HIVES = ('system.reg', 'user.reg')
MARKER = 'wine-fonts-v3'


def regular(path):
    try:
        return stat.S_ISREG(path.lstat().st_mode)
    except FileNotFoundError:
        return False


def atomic(path, data):
    temporary = path.with_name(path.name + '.font-tmp-' + uuid.uuid4().hex)
    try:
        with temporary.open('xb') as stream:
            os.chmod(temporary, 0o600)
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)


def require_prefix(prefix):
    if prefix.is_symlink() or not prefix.is_dir():
        raise ValueError('font_prefix_invalid')
    for relative in ('termux-boxmeta', 'drive_c', 'drive_c/windows', 'drive_c/windows/Fonts'):
        path = prefix/relative
        if path.is_symlink() or not path.is_dir():
            raise ValueError('font_directory_invalid')
    for hive in HIVES:
        if not regular(prefix/hive) or (prefix/hive).stat().st_size > 64*1024*1024:
            raise ValueError('font_registry_invalid')


def require_stopped(prefix, proc=Path('/proc')):
    for process in proc.iterdir():
        if not process.name.isdigit():
            continue
        try:
            uid = process.stat().st_uid
        except (FileNotFoundError, ProcessLookupError, PermissionError):
            # Android exposes numeric names for other UIDs while denying even stat().
            # Those entries cannot belong to this application's inspectable process set.
            continue
        if uid != os.getuid():
            continue
        try:
            command = (process/'cmdline').read_bytes()
            if b'wineserver' not in command.lower():
                continue
            environment = (process/'environ').read_bytes().split(b'\0')
            values = [v.split(b'=', 1)[1] for v in environment if v.startswith(b'WINEPREFIX=')]
            if not values or any(Path(os.fsdecode(v)).resolve() == prefix.resolve() for v in values):
                raise ValueError('font_stop_wine_first')
        except (FileNotFoundError, ProcessLookupError):
            continue
        except PermissionError:
            # A same-UID process that cannot be inspected cannot prove the prefix idle.
            raise ValueError('font_process_check_failed')


def reserve(lock):
    try:
        lock.mkdir()
    except FileExistsError:
        # A killed repair can leave its PID lock behind. Reclaim only a known dead
        # owner; missing/invalid PID, a live owner, symlinks and unknown files fail closed.
        if lock.is_symlink() or not regular(lock/'pid'):
            raise ValueError('font_runtime_busy')
        text = (lock/'pid').read_text().strip()
        if not text.isdecimal() or not 0 < int(text) < 2**31:
            raise ValueError('font_runtime_busy')
        try:
            os.kill(int(text), 0)
        except ProcessLookupError:
            (lock/'pid').unlink()
            lock.rmdir()
            lock.mkdir()
        else:
            raise ValueError('font_runtime_busy')
    (lock/'pid').write_text(str(os.getpid()))


@contextmanager
def stopped_locks(prefix, run_directory):
    locks = (run_directory/'glibc-wine.lock', prefix.with_name(prefix.name+'.bootstrap.lock'))
    acquired = []
    try:
        for lock in locks:
            reserve(lock)
            acquired.append(lock)
        fd = os.open(prefix.with_name(prefix.name+'.prebuilt-lock'), os.O_CREAT | os.O_RDWR | os.O_NOFOLLOW, 0o600)
        with os.fdopen(fd, 'w') as stream:
            fcntl.flock(stream, fcntl.LOCK_EX | fcntl.LOCK_NB)
            require_stopped(prefix)
            yield
    finally:
        for lock in reversed(acquired):
            (lock/'pid').unlink(missing_ok=True)
            lock.rmdir()


def ready(prefix, allow_pending=False):
    return readiness_error(prefix, allow_pending) is None


def readiness_error(prefix, allow_pending=False):
    require_prefix(prefix)
    meta = prefix/'termux-boxmeta'
    if (meta/'font-repair-pending').exists() and not allow_pending:
        return 'font_repair_pending'
    if not (meta/MARKER).is_file():
        return 'font_marker_missing'
    available = [p for p in (prefix/'drive_c/windows/Fonts').iterdir() if p.is_file()]
    if not all(any(p.name.casefold() == filename.casefold() and p.stat().st_size > 0 for p in available)
               for filename, _ in (SANS, SERIF)):
        return 'font_file_missing'
    # Validate both registry views and actual fallback data, rather than trusting a marker.
    try:
        registry_ready(prefix)
    except UnicodeError:
        return 'font_registry_encoding_invalid'
    except ValueError as error:
        return str(error)
    return None


def registry_ready(prefix):
    data = sections((prefix/'system.reg').read_text())
    for base in (BASE, WOW):
        for filename, family in (SANS, SERIF):
            values = effective_section(data, base+'Fonts')
            value = next((v for k, v in values.items() if k.casefold() == ('"'+family+' (TrueType)"').casefold()), '')
            if not registered_font_exists(prefix, value, filename):
                raise ValueError('font_registered_file_missing')
        for family in ('Arial', 'Times New Roman', 'Courier New'):
            values = effective_section(data, base+'FontLink\\\\SystemLink')
            value = next((v for k, v in values.items() if k.casefold() == ('"'+family+'"').casefold()), '')
            filename, fallback = SERIF if family == 'Times New Roman' else SANS
            if (filename+','+fallback).casefold() not in {v.casefold() for v in multi_string(value)}:
                raise ValueError('font_fallback_missing')
    return True


def registered_font_exists(prefix, value, filename):
    if not value.startswith('"') or not value.endswith('"'):
        return False
    path = value[1:-1].replace('\\\\', '\\')
    if path.startswith('\\??\\unix'):
        target = Path(path[len('\\??\\unix'):].replace('\\', '/'))
    elif path.lower().startswith('c:\\windows\\fonts\\'):
        target = prefix/'drive_c/windows/Fonts'/path.rsplit('\\', 1)[-1]
    elif '\\' not in path and '/' not in path:
        target = prefix/'drive_c/windows/Fonts'/path
    else:
        return False
    return (target.name.casefold() == filename.casefold() and target.is_file()
            and target.stat().st_size > 0 and os.access(target, os.R_OK))


def repair(prefix, shared_fonts, run_directory):
    prefix = Path(prefix).absolute()
    require_prefix(prefix)
    run_directory.mkdir(parents=True, exist_ok=True)
    with stopped_locks(prefix, run_directory):
        return repair_locked(prefix, shared_fonts)


def repair_locked(prefix, shared_fonts):
    """Caller holds the Native session/bootstrap/restore locks."""
    meta = prefix/'termux-boxmeta'
    pending = meta/'font-repair-pending'
    backups = meta/'font-repair-backups'
    if backups.is_symlink() or pending.is_symlink():
        raise ValueError('font_backup_invalid')
    backups.mkdir(exist_ok=True)
    # Recover a process interruption before accepting a new transaction.
    if pending.exists():
        task = pending.read_text().strip()
        if len(task) != 32 or any(c not in '0123456789abcdef' for c in task):
            raise ValueError('font_backup_invalid')
        rollback(prefix, backups/task)
        pending.unlink()
    font_directory = prefix/'drive_c/windows/Fonts'
    for filename, _ in (SANS, SERIF):
        font = font_directory/filename
        if not font.exists():
            source = shared_fonts/filename
            if not regular(source) or source.stat().st_size == 0:
                raise ValueError('font_source_missing')
            # Missing managed fonts only. Existing user bytes are never overwritten.
            temporary = font.with_name('.font-copy-'+uuid.uuid4().hex)
            try:
                with source.open('rb') as src, temporary.open('xb') as dst:
                    shutil.copyfileobj(src, dst)
                    dst.flush()
                    os.fsync(dst.fileno())
                os.link(temporary, font)  # Fails rather than replace an intervening user file.
            finally:
                temporary.unlink(missing_ok=True)
        if not regular(font) or font.stat().st_size == 0:
            raise ValueError('font_source_invalid')
    paths = ['drive_c/windows/Fonts/'+p.name for p in font_directory.iterdir() if p.is_file()]
    changes = {hive: normalize((prefix/hive).read_bytes().decode('utf-8'), hive, paths, preserve_custom=True).encode()
               for hive in HIVES}
    if all((prefix/hive).read_bytes() == data for hive, data in changes.items()) and ready(prefix):
        return 'unchanged'
    task = uuid.uuid4().hex
    backup = backups/task
    backup.mkdir(mode=0o700)
    for hive in HIVES:
        atomic(backup/hive, (prefix/hive).read_bytes())
    marker = meta/MARKER
    if marker.is_symlink():
        raise ValueError('font_marker_invalid')
    atomic(backup/'marker.json', json.dumps({'previous': marker.read_text() if marker.is_file() else None}).encode())
    atomic(pending, task.encode())
    try:
        for hive, data in changes.items():
            atomic(prefix/hive, data)
        atomic(marker, b'3\n')
        # Publish the commit only after validating both hives. An interruption before
        # this point leaves a journal that launch rejects and the next repair rolls back.
        if not ready(prefix, allow_pending=True):
            raise ValueError('font_verification_failed')
        pending.unlink()
    except BaseException:
        rollback(prefix, backup)
        pending.unlink(missing_ok=True)
        raise
    return task


def rollback(prefix, backup):
    if backup.is_symlink() or not backup.is_dir():
        raise ValueError('font_backup_invalid')
    for hive in HIVES:
        if not regular(backup/hive):
            raise ValueError('font_backup_invalid')
        atomic(prefix/hive, (backup/hive).read_bytes())
    marker = prefix/'termux-boxmeta'/MARKER
    previous = json.loads((backup/'marker.json').read_text())['previous']
    if previous is None:
        marker.unlink(missing_ok=True)
    else:
        atomic(marker, previous.encode())


if __name__ == '__main__':
    def interrupted(signum, frame):
        raise KeyboardInterrupt('font_repair_interrupted')
    signal.signal(signal.SIGTERM, interrupted)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--prefix', type=Path, required=True)
    parser.add_argument('--check', action='store_true')
    parser.add_argument('--shared-fonts', type=Path)
    parser.add_argument('--run-directory', type=Path)
    args = parser.parse_args()
    try:
        if args.check:
            reason = readiness_error(args.prefix)
            if reason:
                raise ValueError('font_repair_required:'+reason)
        else:
            if args.shared_fonts is None or args.run_directory is None:
                raise ValueError('font_arguments_missing')
            print('font_repair_completed:'+repair(args.prefix, args.shared_fonts, args.run_directory))
    except KeyboardInterrupt:
        print('font_repair_interrupted', flush=True)
        raise SystemExit(130)
    except (OSError, ValueError) as error:
        # Stable error only; no user registry or private paths in public diagnostics.
        print(str(error) if isinstance(error, ValueError) else 'font_storage_error', flush=True)
        raise SystemExit(1)
