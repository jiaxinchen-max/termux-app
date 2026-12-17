"""Build-time Native font assets, using the same defaults as prefix preparation."""
import importlib.util
from pathlib import Path
_registry_path = Path(__file__).resolve().parents[2]/'termux-ui/src/main/assets/local-games/wine_font_registry.py'
_spec = importlib.util.spec_from_file_location('wine_font_registry', _registry_path)
_registry = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(_registry)
SANS, SERIF, BASE, WOW, EXTERNAL, REPLACEMENTS = (_registry.SANS, _registry.SERIF, _registry.BASE, _registry.WOW, _registry.EXTERNAL, _registry.REPLACEMENTS)
SANS_FAMILIES, SERIF_FAMILIES = _registry.SANS_FAMILIES, _registry.SERIF_FAMILIES
sections, quote, normalize = _registry.sections, _registry.quote, _registry.normalize

def repair_bundle(source, output):
    """Regenerate only registry bytes in an existing Native build artifact."""
    import copy
    import gzip
    import hashlib
    import io
    import json
    import tarfile
    digest = lambda data: hashlib.sha256(data).hexdigest()
    metadata = json.loads((source/'bundle.json').read_text())
    if not metadata['winePackage'].startswith(('glibc_wine_', 'glibc_proton_')) or metadata['schemaVersion'] != 3:
        raise ValueError('proton_bundle_required')
    for name in ('manifest.json', 'delta.tgz'):
        if digest((source/name).read_bytes()) != metadata['assets'][name]:
            raise ValueError('input_asset_mismatch:' + name)
    records = json.loads((source/'manifest.json').read_text())
    by_name = {r['path']: r for r in records}
    if len(by_name) != len(records):
        raise ValueError('duplicate_manifest_path')
    updated = {}
    with tarfile.open(source/'delta.tgz') as archive:
        members = archive.getmembers()
        if len({m.name for m in members}) != len(members):
            raise ValueError('duplicate_archive_path')
        payload = {m.name: archive.extractfile(m).read() for m in members if m.isfile()}
    for hive in ('system.reg', 'user.reg'):
        data = normalize(payload[hive].decode(), hive, by_name).encode()
        updated[hive] = data
        record = by_name[hive]
        if 'source' in record:
            raise ValueError('registry_must_be_in_delta')
        record.update(bytes=len(data), sha256=digest(data))
    output.mkdir(parents=True, exist_ok=False)
    with (output/'delta.tgz').open('xb') as raw:
        with gzip.GzipFile(filename='', fileobj=raw, mode='wb', mtime=0) as gz:
            with tarfile.open(fileobj=gz, mode='w') as archive:
                for member in members:
                    member = copy.copy(member)
                    data = updated.get(member.name, payload.get(member.name))
                    if member.isfile():
                        member.size = len(data)
                    archive.addfile(member, io.BytesIO(data) if member.isfile() else None)
    (output/'manifest.json').write_text(json.dumps(records, separators=(',', ':'))+'\n')
    # Font configuration revisions do not rename or upgrade the existing component.
    metadata['prefixComponentVersion'] = metadata.get('prefixComponentVersion', 1)
    metadata['expandedBytes'] = sum(r['bytes'] for r in records)
    metadata['assets'] = {name: digest((output/name).read_bytes()) for name in ('manifest.json', 'delta.tgz')}
    metadata['provenance']['fontConfigurationVersion'] = 3
    metadata['provenance']['nativeAcceptance'] = 'Pending'
    (output/'bundle.json').write_text(json.dumps(metadata, indent=2)+'\n')
    return metadata


if __name__ == '__main__':
    import argparse
    from pathlib import Path
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    repair_bundle(args.source, args.output)
