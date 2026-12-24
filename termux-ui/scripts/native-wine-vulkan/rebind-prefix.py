#!/usr/bin/env python3
"""Prepare a Wine 10.0 revision's paired Native prefix resource, without executing Wine.

Reuses the fixed, published Native Wine 10.0 registry/overlay skeleton. Only Wine
source records and their provenance change; game/user prefixes are never inputs.
"""
import argparse
import copy
import hashlib
import io
import json
from pathlib import Path, PurePosixPath
import re
import tarfile

def sha(path):
    result = hashlib.sha256()
    with Path(path).open('rb') as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            result.update(block)
    return result.hexdigest()


def build(base_archive, wine_archive, archive_prefix, catalog_sha256, output, *,
          base_sha256, component_version, prefix_component_version, revision):
    if not re.fullmatch('[0-9a-f]{64}', base_sha256) or sha(base_archive) != base_sha256:
        raise ValueError('base_prefix_digest_mismatch')
    if not re.fullmatch('[0-9a-f]{64}', catalog_sha256):
        raise ValueError('catalog_sha256_required')
    if sha(wine_archive) != catalog_sha256:
        raise ValueError('wine_archive_digest_mismatch')
    if not archive_prefix.endswith('/') or PurePosixPath(archive_prefix).is_absolute() or '..' in PurePosixPath(archive_prefix).parts:
        raise ValueError('wine_archive_prefix_invalid')
    if type(component_version) is not int or component_version < 1 or type(prefix_component_version) is not int or prefix_component_version < 1 or not revision:
        raise ValueError('explicit_revision_required')
    with tarfile.open(base_archive) as archive:
        if sorted(archive.getnames()) != ['bundle.json', 'delta.tgz', 'manifest.json']:
            raise ValueError('base_prefix_layout_invalid')
        assets = {name: archive.extractfile(name).read() for name in archive.getnames()}
    metadata = json.loads(assets['bundle.json'])
    if metadata['schemaVersion'] != 3 or metadata['winePackage'] != 'glibc_wine_10.0':
        raise ValueError('base_prefix_identity_invalid')
    for name in ('delta.tgz', 'manifest.json'):
        if hashlib.sha256(assets[name]).hexdigest() != metadata['assets'][name]:
            raise ValueError('base_prefix_asset_digest_mismatch')
    original_records = json.loads(assets['manifest.json'])
    records = {r['path']: copy.deepcopy(r) for r in original_records}
    if len(records) != len(original_records):
        raise ValueError('duplicate_prefix_record')
    wine = {}
    with tarfile.open(wine_archive) as archive:
        for entry in archive:
            if not entry.isfile() or not entry.name.startswith(archive_prefix):
                continue
            relative = entry.name[len(archive_prefix):]
            if relative.startswith('/') or '..' in PurePosixPath(relative).parts or relative in wine:
                raise ValueError('wine_archive_path_invalid')
            stream = archive.extractfile(entry)
            header = stream.read(81)
            digest = hashlib.sha256(header)
            for block in iter(lambda: stream.read(1024 * 1024), b''):
                digest.update(block)
            wine[relative] = dict(bytes=entry.size, sha256=digest.hexdigest())
            if relative in ('lib/wine/x86_64-windows/ntdll.dll', 'lib/wine/i386-windows/ntdll.dll'):
                if header[64:81] != b'Wine builtin DLL\0':
                    raise ValueError('wine_builtin_marker_invalid')
    for record in records.values():
        if record.get('sourceRoot') == 'wine':
            record.update(wine[record['source']])
    for arch, target in (('x86_64', 'system32'), ('i386', 'syswow64')):
        prefix = 'lib/wine/' + arch + '-windows/'
        for source, content in wine.items():
            if source.startswith(prefix):
                path = 'drive_c/windows/' + target + '/' + source[len(prefix):]
                # Preserve deliberate non-Wine overlays from the verified base skeleton.
                if path in records and records[path].get('sourceRoot') != 'wine':
                    continue
                records[path] = dict(path=path, mode=0o600, mtime=0, source=source,
                                     sourceRoot='wine', **content)
    metadata['componentVersion'] = component_version
    metadata['prefixComponentVersion'] = prefix_component_version
    metadata['sourceComponentSha256'] = catalog_sha256
    metadata['expandedBytes'] = sum(r['bytes'] for r in records.values())
    if metadata['expandedBytes'] > 2 * 1024**3:
        raise ValueError('prefix_exceeds_restorer_limit')
    metadata['wineRuntimeFiles'] = {name: wine[name]['sha256'] for name in metadata['wineRuntimeFiles']}
    metadata['provenance'].update(baseNativePrefixArchiveSha256=base_sha256,
                                  revision=revision, nativeAcceptance='Pending')
    manifest = (json.dumps(sorted(records.values(), key=lambda r: r['path']), separators=(',', ':')) + '\n').encode()
    assets['manifest.json'] = manifest
    metadata['assets']['manifest.json'] = hashlib.sha256(manifest).hexdigest()
    assets['bundle.json'] = (json.dumps(metadata, indent=2) + '\n').encode()
    with Path(output).open('xb') as target, tarfile.open(fileobj=target, mode='w:gz') as archive:
        for name, data in sorted(assets.items()):
            entry = tarfile.TarInfo(name); entry.size = len(data); entry.mode = 0o600
            archive.addfile(entry, io.BytesIO(data))
    print(json.dumps(dict(output=str(output), sha256=sha(output), expandedBytes=metadata['expandedBytes'])))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base-prefix', type=Path, required=True)
    parser.add_argument('--base-sha256', required=True)
    parser.add_argument('--wine-archive', type=Path, required=True)
    parser.add_argument('--archive-prefix', required=True)
    parser.add_argument('--catalog-sha256', required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--component-version', type=int, required=True)
    parser.add_argument('--prefix-component-version', type=int, required=True)
    parser.add_argument('--revision', required=True)
    args = parser.parse_args()
    build(args.base_prefix, args.wine_archive, args.archive_prefix, args.catalog_sha256, args.output,
          base_sha256=args.base_sha256, component_version=args.component_version,
          prefix_component_version=args.prefix_component_version, revision=args.revision)
