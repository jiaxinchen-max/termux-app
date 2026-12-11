#!/usr/bin/env python3
"""Durable, idempotent receipts for completed judgements; also wraps older recipes."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
import uuid


def record(root, report, attempt=None, imported=False):
    number, passed, total = (report[k] for k in ('problem', 'passed', 'total'))
    if (any(type(v) is not int for v in (number, passed, total))
            or not 1 <= number <= 9999 or not 0 <= passed <= total or total <= 0
            or report['status'] != ('accepted' if passed == total else 'failed')
            or report['language'] not in ('java', 'c', 'cpp')):
        raise ValueError('Invalid completed judgement')
    attempt = attempt or os.environ.get('IDE_PRACTICE_ATTEMPT') or uuid.uuid4().hex
    if not re.fullmatch(r'[a-f0-9]{32}|legacy-[a-f0-9]{64}', attempt):
        raise ValueError('Invalid judgement receipt')
    receipt = {key: report[key] for key in ('problem', 'language', 'timestamp', 'passed', 'total', 'status')}
    receipt.update(version=1, attempt=attempt, imported=imported,
                   finishedNs=report["timestamp"] * 1_000_000_000 if imported else time.time_ns())
    folder = Path(root) / '.practice/history' / f'p{number:04d}'
    folder.mkdir(parents=True, exist_ok=True)
    destination = folder / (attempt + '.json')
    if destination.exists():
        return
    with tempfile.NamedTemporaryFile('w', dir=folder, prefix='.', delete=False, encoding='utf-8') as stream:
        temporary = Path(stream.name)
        json.dump(receipt, stream, ensure_ascii=False)
        stream.flush()
        os.fsync(stream.fileno())
    # Android's Python omits os.link. Rename within the same directory keeps each
    # receipt atomic. The wrapper waits for its judge, so their shared id is serialized.
    temporary.replace(destination)


def seed_legacy(root, selected):
    folder = Path(root) / '.practice/history' / selected
    if folder.is_dir() and any(folder.glob('*.json')):
        return
    result = Path(root) / '.practice/results' / (selected + '.json')
    if result.is_file():
        raw = result.read_bytes()
        report = json.loads(raw)
        if f'p{report["problem"]:04d}' != selected:
            raise ValueError('Mismatched legacy judgement')
        record(root, report, 'legacy-' + hashlib.sha256(raw).hexdigest(), imported=True)


def fingerprint(path):
    try:
        info = path.stat()
        return info.st_ino, info.st_mtime_ns, info.st_size
    except FileNotFoundError:
        return None


def wrap(command):
    root = Path.cwd()
    selected = os.environ.get('IDE_PRACTICE_ID')
    if not selected:
        active = root / '.practice/active'
        selected = active.read_text().strip() if active.is_file() else None
    if not selected or not re.fullmatch(r'p[0-9]{4}', selected):
        return subprocess.call(command)
    seed_legacy(root, selected)
    result = root / '.practice/results' / (selected + '.json')
    before = fingerprint(result)
    attempt = uuid.uuid4().hex
    environment = dict(os.environ, IDE_PRACTICE_ATTEMPT=attempt)
    code = subprocess.call(command, env=environment)
    if fingerprint(result) != before and result.is_file():
        report = json.loads(result.read_text())
        marker = json.loads((root / '.termux-ide-algorithm.json').read_text())
        if f'p{report["problem"]:04d}' != selected or report['language'] != marker['language']:
            raise ValueError('Mismatched judgement result')
        record(root, report, attempt)
    return code


if __name__ == '__main__':
    try:
        sys.exit(wrap(sys.argv[1:]))
    except (OSError, ValueError, KeyError) as error:
        print(f'挑战记录保存失败：{error}', file=sys.stderr)
        sys.exit(2)
