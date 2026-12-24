#!/usr/bin/env python3
"""Build an offline bundle from the APK's pinned runtime index, preserving every archive."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from urllib.parse import urlsplit
from urllib.request import Request, urlopen
import zipfile


def digest(path):
    result = hashlib.sha256()
    with path.open('rb') as source:
        for block in iter(lambda: source.read(1024 * 1024), b''):
            result.update(block)
    return result.hexdigest()


def catalog(path):
    value = json.loads(path.read_text(encoding='utf-8'))
    if value.get('schemaVersion') != 2 or not value.get('packages'):
        raise ValueError('Expected the current APK index schema 2')
    seen = set()
    for row in value['packages']:
        ident = row['id']
        if not isinstance(ident, str) or not re.fullmatch(r'[A-Za-z0-9_][A-Za-z0-9._-]{0,239}', ident) or ident in seen:
            raise ValueError('Invalid or duplicate component ID')
        seen.add(ident)
        if type(row['version']) is not int or row['version'] < 1 or type(row['size']) is not int or row['size'] < 1:
            raise ValueError('Invalid component version/size: ' + ident)
        if not re.fullmatch(r'[a-f0-9]{64}', row['sha256']):
            raise ValueError('Missing pinned SHA-256: ' + ident)
        url = urlsplit(row['url'])
        if url.scheme != 'https' or not url.hostname or url.username or url.password:
            raise ValueError('Expected a pinned HTTPS URL: ' + ident)
    return sorted(value['packages'], key=lambda row: row['id'])


def name(row):
    return row['id'] + '-' + str(row['version']) + '.archive'


def valid(path, row):
    return path.is_file() and not path.is_symlink() and path.stat().st_size == row['size'] and digest(path) == row['sha256']


def fetch(row, cache, cache_only):
    target = cache / name(row)
    if valid(target, row):
        return target
    if cache_only:
        raise ValueError('Missing or corrupt verified cache: ' + row['id'])
    handle, temporary = tempfile.mkstemp(prefix='.download-', dir=cache)
    temporary = Path(temporary)
    try:
        with os.fdopen(handle, 'wb') as output, urlopen(Request(row['url'], headers={'User-Agent': 'termux-offline-bundle/1'}), timeout=90) as source:
            if urlsplit(source.geturl()).scheme != 'https':
                raise ValueError('Non-HTTPS download redirect')
            size = 0
            for block in iter(lambda: source.read(1024 * 1024), b''):
                size += len(block)
                if size > row['size']:
                    raise ValueError('Payload too large: ' + row['id'])
                output.write(block)
            output.flush()
            os.fsync(output.fileno())
        if not valid(temporary, row):
            raise ValueError('Downloaded size/SHA-256 mismatch: ' + row['id'])
        temporary.replace(target)
    finally:
        temporary.unlink(missing_ok=True)
    return target


MENU = Path(__file__).resolve().parents[2] / 'termux-ui/src/main/resources/component-menu.json'


def menu_for(rows, path):
    menu = json.loads(path.read_text(encoding='utf-8'))
    if menu.get('schemaVersion') != 1 or set(menu) != {'schemaVersion', 'groups', 'components', 'ownedComponents'}:
        raise ValueError('Invalid shared component menu')
    groups = set()
    for group in menu['groups']:
        ident = group['id']
        if not re.fullmatch(r'[a-z0-9-]+(?:/[a-z0-9-]+){0,3}', ident) or ident in groups:
            raise ValueError('Invalid or duplicate menu group')
        if '/' in ident and ident.rsplit('/', 1)[0] not in groups:
            raise ValueError('Menu parent must precede its child')
        groups.add(ident)
    ids = {row['id'] for row in rows}
    if set(menu['components']) != ids or any(group not in groups for group in menu['components'].values()):
        raise ValueError('Menu must classify every pinned component exactly once')
    for owner, related in menu['ownedComponents'].items():
        if owner not in ids or not isinstance(related, list) or len(set(related)) != len(related) or owner in related or not set(related) <= ids:
            raise ValueError('Invalid owned component relationship')
    return menu


def member(row, menu):
    return menu['components'][row['id']] + '/' + name(row)


def build(args):
    rows = catalog(args.index)
    menu = menu_for(rows, getattr(args, "menu", MENU))
    if args.include:
        requested = set(args.include)
        unknown = requested - {row['id'] for row in rows}
        if unknown:
            raise ValueError('Unknown component IDs: ' + ', '.join(sorted(unknown)))
        for ident in list(requested):
            requested.update(menu['ownedComponents'].get(ident, []))
        rows = [row for row in rows if row['id'] in requested]
    args.cache.mkdir(parents=True, exist_ok=True)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    if args.output.exists():
        raise ValueError('Refusing to replace an existing output')
    if args.output.suffix.lower() not in ('.zip', '.7z'):
        raise ValueError('Output must be .zip or .7z')
    archives = [(row, fetch(row, args.cache, args.cache_only)) for row in rows]
    manifest = {'schemaVersion': 2, 'components': [{
        'id': row['id'], 'version': row['version'], 'size': row['size'],
        'sha256': row['sha256'], 'path': member(row, menu)
    } for row in rows]}
    manifest_bytes = (json.dumps(manifest, ensure_ascii=False, indent=2) + '\n').encode('utf-8')
    if len(manifest_bytes) > 1024 * 1024:
        raise ValueError('Manifest too large')
    # Staging is on the output filesystem. Hard links preserve original archives; they do not
    # deduplicate components or change their identities. Different IDs remain separate members.
    with tempfile.TemporaryDirectory(prefix='.offline-bundle-', dir=args.output.parent) as temporary:
        work = Path(temporary)
        output = work / ('bundle' + args.output.suffix.lower())
        if args.output.suffix.lower() == '.zip':
            with zipfile.ZipFile(output, 'w', compression=zipfile.ZIP_STORED, allowZip64=True) as archive:
                archive.writestr('bundle.json', manifest_bytes)
                for row, path in archives:
                    archive.write(path, member(row, menu))
            with zipfile.ZipFile(output) as archive:
                for row in manifest['components']:
                    checksum = hashlib.sha256()
                    with archive.open(row['path']) as source:
                        for block in iter(lambda: source.read(1024 * 1024), b''):
                            checksum.update(block)
                    if checksum.hexdigest() != row['sha256']:
                        raise ValueError('ZIP verification failed')
        else:
            tool = shutil.which(args.seven_zip)
            if not tool:
                raise ValueError('7z tool is required to create a .7z bundle')
            (work / 'bundle.json').write_bytes(manifest_bytes)
            paths = ['bundle.json']
            for row, path in archives:
                relative = member(row, menu)
                (work / relative).parent.mkdir(parents=True, exist_ok=True)
                try:
                    os.link(path, work / relative)
                except OSError:
                    shutil.copyfile(path, work / relative)
                paths.append(relative)
            subprocess.run([tool, 'a', '-t7z', '-m0=LZMA2', '-mx=9', '-md=256m', '-ms=on', '-mmt=4', '-mfb=273', '-mqs=on',
                            '-bd', '-bsp0', str(output.resolve())] + paths, cwd=work, check=True)
            subprocess.run([tool, 't', '-bd', '-bsp0', str(output.resolve())], check=True)
        # Recheck original bytes after compression too; no repacking of inner archives occurs.
        for row, path in archives:
            if not valid(path, row):
                raise ValueError('Cache changed while building: ' + row['id'])
        with output.open('rb') as source:
            os.fsync(source.fileno())
        output.replace(args.output)
    return {'path': str(args.output), 'components': len(rows), 'payloadBytes': sum(row['size'] for row in rows),
            'bytes': args.output.stat().st_size, 'sha256': digest(args.output)}


def main():
    parser = argparse.ArgumentParser(description=__doc__, epilog='Runtime catalog only; separate IDE, apt/npm and base extraction tools are excluded.')
    parser.add_argument('--index', type=Path, default=Path(__file__).resolve().parents[2] / 'termux-ui/src/main/assets/termux-app-packages/index-v1.json')
    choice = parser.add_mutually_exclusive_group(required=True)
    choice.add_argument('--all', action='store_true')
    choice.add_argument('--include', action='append')
    parser.add_argument('--menu', type=Path, default=MENU)
    parser.add_argument('--cache', type=Path, required=True)
    parser.add_argument('--cache-only', action='store_true')
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--seven-zip', default='7z')
    args = parser.parse_args()
    try:
        print(json.dumps(build(args), ensure_ascii=False))
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError) as error:
        parser.exit(1, str(error) + '\n')


if __name__ == '__main__':
    main()
