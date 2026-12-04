#!/usr/bin/env python3
"""Package the eight pinned AndroidIDE template previews into an on-demand asset."""

import argparse
import hashlib
import json
import zipfile
from pathlib import Path


ICONS = {
    'template_no_activity': 'template_no_activity.png',
    'template_empty': 'template_empty_activity.png',
    'template_basic': 'template_basic_activity.png',
    'template_navigation_drawer': 'template_blank_activity_drawer.png',
    'template_navigation_tabs': 'template_bottom_navigation_activity.png',
    'template_tabs': 'template_blank_activity_tabs.png',
    'template_no_AndroidX': 'template_empty_noandroidx.png',
    'template_compose': 'template_compose_empty_activity.png',
}
ICON_DIR = 'core/resources/src/main/res/drawable-xxxhdpi/'
RELEASE = 'https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/'


def digest(data):
    return hashlib.sha256(data).hexdigest()


def archive(output, entries):
    with zipfile.ZipFile(output, 'w', zipfile.ZIP_DEFLATED) as bundle:
        for name, data in sorted(entries.items()):
            entry = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            entry.compress_type = zipfile.ZIP_DEFLATED
            entry.external_attr = 0o100644 << 16
            bundle.writestr(entry, data)


def package(source, output):
    lock_bytes = (source / 'upstream-lock.json').read_bytes()
    lock = json.loads(lock_bytes)
    original = {name: (source / 'upstream' / name).read_bytes() for name in lock['files']}
    if {name: digest(data) for name, data in original.items()} != lock['files']:
        raise ValueError('Upstream template gallery input changed')
    license_text = (source / 'LICENSE').read_bytes()
    notice = (source / 'NOTICE.txt').read_bytes()
    resources = {'thumbnails/' + template + '.png': original[ICON_DIR + image]
                 for template, image in ICONS.items()}
    output.mkdir(parents=True, exist_ok=True)
    jar = output / 'gallery.jar'
    archive(jar, dict(resources, **{
        'META-INF/MANIFEST.MF': b'Manifest-Version: 1.0\r\nTermux-Template-Gallery-Protocol: 1\r\n\r\n',
        'META-INF/LICENSE.txt': license_text,
        'META-INF/NOTICE.txt': notice,
    }))
    binary = jar.read_bytes()
    sha = digest(binary)
    component = 'androidide-template-gallery-' + sha + '.jar'
    jar.replace(output / component)
    source_name = 'androidide-template-gallery-source-' + sha + '.zip'
    archive(output / source_name, dict({'upstream/' + name: data for name, data in original.items()}, **{
        'upstream-lock.json': lock_bytes,
        'LICENSE': license_text,
        'NOTICE.txt': notice,
        Path(__file__).name: Path(__file__).read_bytes(),
    }))
    source_archive = (output / source_name).read_bytes()
    pin_name = 'template-gallery-' + sha + '.properties'
    pin = (f'schemaVersion=1\nprotocol=1\nversion=1\nurl={RELEASE}{component}\n'
           f'size={len(binary)}\nsha256={sha}\n').encode()
    (output / pin_name).write_bytes(pin)
    return dict(component=component, bytes=len(binary), sha256=sha,
                source=source_name, source_bytes=len(source_archive), source_sha256=digest(source_archive),
                configuration=pin_name, configuration_bytes=len(pin), configuration_sha256=digest(pin),
                upstream_revision=lock['revision'], previews=len(resources))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    print(json.dumps(package(args.source, args.output), indent=2))
