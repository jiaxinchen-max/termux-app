#!/usr/bin/env python3
"""Embed verified attachments into the five existing Native C-drive packages.

No network, publication, Git operations, or existing-prefix migration.
"""
import argparse
import importlib.util
import json
from pathlib import Path
import tarfile
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[3]
DISTRIBUTION = ROOT / 'distribution/termux-app-packages'


def module(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    result = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(result)
    return result


desktop = module('native_prefix_desktop', DISTRIBUTION / 'native_prefix_desktop.py')
packager = module('package_prefix_assets', DISTRIBUTION / 'package-prefix-assets.py')
LINKS = {'dosdevices/c:': '../drive_c', 'dosdevices/z:': '/', 'dosdevices/com1': '/dev/ttyS0'}


def load(source, wine):
    metadata = json.loads((source / 'bundle.json').read_text())
    if (metadata['backend'] != 'glibc_termux_box' or metadata['winePackage'] != wine or
            wine not in desktop.SUPPORTED or metadata['peMachine'] != 0x8664):
        raise ValueError('unsupported_desktop_bundle')
    for name, digest in metadata['assets'].items():
        if desktop.sha((source / name).read_bytes()) != digest:
            raise ValueError('source_bundle_hash_mismatch:' + name)
    records = {}
    for record in json.loads((source / 'manifest.json').read_text()):
        if record['path'] in records:
            raise ValueError('source_manifest_duplicate')
        records[record['path']] = record
    delta, directories, links = {}, set(), {}
    with tarfile.open(source / 'delta.tgz') as archive:
        seen = set()
        for member in archive:
            name = member.name.rstrip('/')
            if (name.startswith('/') or any(p in ('', '.', '..') for p in name.split('/')) or
                    '\\' in name or name in seen):
                raise ValueError('source_archive_path_invalid')
            seen.add(name)
            if member.isfile():
                data = archive.extractfile(member).read()
                record = records[name]
                if 'source' in record or len(data) != record['bytes'] or desktop.sha(data) != record['sha256']:
                    raise ValueError('source_file_hash_mismatch:' + name)
                delta[name] = data
            elif member.isdir():
                directories.add(name)
            elif member.issym() and LINKS.get(name) == member.linkname:
                links[name] = member.linkname
            else:
                raise ValueError('source_archive_member_invalid')
    if links != LINKS or set(delta) != {n for n, r in records.items() if 'source' not in r}:
        raise ValueError('source_archive_incomplete')
    return metadata, delta, records, directories, links


def build(inputs, output, source_root=None, index_path=None):
    source_root = source_root or DISTRIBUTION / 'native-prefix-assets'
    index_path = index_path or ROOT / 'termux-ui/src/main/assets/termux-app-packages/index-v1.json'
    index = json.loads(index_path.read_text())
    descriptors = {d['id']: d for d in index['packages']}
    if output.exists():
        raise ValueError('output_already_exists')
    output.mkdir(parents=True)
    result = []
    for wine in desktop.SUPPORTED:
        metadata, delta, records, directories, links = load(source_root / wine, wine)
        old_desktop = metadata['provenance'].get('desktopResources')
        new_desktop = desktop.apply(delta, records, inputs)
        descriptor = descriptors[metadata['prefixComponentId']]
        if descriptor['version'] != metadata['prefixComponentVersion']:
            raise ValueError('source_prefix_version_mismatch:' + wine)
        if old_desktop != new_desktop:
            metadata['prefixComponentVersion'] += 1
        metadata['provenance']['desktopResources'] = new_desktop
        candidate = output / 'prefix-assets' / wine
        desktop.write_bundle(candidate, metadata, delta, records, directories, links)
        filename = Path(urlparse(descriptor['url']).path).name
        archive = output / filename
        details = packager.package(candidate, archive)
        descriptor.update(version=metadata['prefixComponentVersion'], size=details['bytes'], sha256=details['sha256'])
        if descriptor['versionName'].isdigit():
            descriptor['versionName'] = str(descriptor['version'])
        result.append(dict(id=descriptor['id'], wine=wine, file=filename, bytes=details['bytes'],
                           sha256=details['sha256'], version=descriptor['version'], url=descriptor['url']))
    (output / 'index-v1.json').write_text(json.dumps(index, ensure_ascii=False, indent=2) + '\n')
    (output / 'prefix-publication-plan.json').write_text(json.dumps(dict(
        status='LocalCandidate_PendingPublicationApproval', operation='ReplaceExistingAssets_SameFilenamesAndURLs',
        packages=result, sharedComponent=False, historicalMigration=False), ensure_ascii=False, indent=2) + '\n')
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--inputs', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--source-prefix-assets', type=Path)
    parser.add_argument('--index', type=Path)
    args = parser.parse_args()
    print(json.dumps(build(args.inputs, args.output, args.source_prefix_assets, args.index), indent=2))
