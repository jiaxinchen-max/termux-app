#!/usr/bin/env python3
"""Check defined DEX classes and component boundaries in the assembled host APK."""
import argparse
import hashlib
import json
import pathlib
import struct
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
REQUIRED = {'Lcom/termux/app/TermuxApplication;', 'Lcom/termux/ui/activity/IdeActivity;',
            'Lcom/termux/ide/plugin/api/DrawablePlugin;',
            'Lcom/termux/ide/plugin/api/WidgetPlugin;', 'Lcom/termux/ide/plugin/api/WidgetPlugin$Values;',
            'Lcom/termux/ide/plugin/api/ResourcePlugin;', 'Lcom/termux/ide/plugin/api/ResourcePlugin$Selection;',
            'Lcom/termux/ide/plugin/api/LayoutArchivePlugin;',
            'Lcom/termux/ide/plugin/api/SyntaxPlugin;',
            'Lcom/termux/ide/plugin/api/ThemedSyntaxPlugin;',
            'Lcom/termux/ide/plugin/api/NewlineSyntaxPlugin;',
            'Lcom/termux/ide/plugin/api/IndentSyntaxPlugin;',
            'Lcom/google/common/io/MoreFiles;', 'Lcom/google/common/io/RecursiveDeleteOption;',
            'Lcom/google/common/collect/ImmutableSet;'}


def definitions(data):
    if not data.startswith(b'dex\n'):
        raise ValueError('Invalid DEX magic')
    string_count, strings, type_count, types = struct.unpack_from('<4I', data, 56)
    class_count, classes = struct.unpack_from('<2I', data, 96)
    for i in range(class_count):
        type_index = struct.unpack_from('<I', data, classes + i * 32)[0]
        if type_index >= type_count:
            raise ValueError('Invalid class type index')
        string_index = struct.unpack_from('<I', data, types + type_index * 4)[0]
        if string_index >= string_count:
            raise ValueError('Invalid class string index')
        offset = struct.unpack_from('<I', data, strings + string_index * 4)[0]
        while data[offset] & 128:
            offset += 1
        offset += 1
        yield data[offset:data.index(0, offset)].decode('utf-8', errors='replace')


def verify(apk):
    classes, duplicates, dex_count, errors = set(), set(), 0, []
    with zipfile.ZipFile(apk) as archive:
        for name in archive.namelist():
            if name.startswith('lib/') and ('libtree-sitter-' in name or 'libandroid-tree-sitter.' in name):
                errors.append('Optional syntax JNI embedded in host: ' + name)
            if name.startswith('classes') and name.endswith('.dex'):
                dex_count += 1
                for descriptor in definitions(archive.read(name)):
                    if descriptor in classes:
                        duplicates.add(descriptor)
                    classes.add(descriptor)
            if name.startswith('assets/ide/') and name != 'assets/ide/gradle/wrapper/gradle-wrapper.jar':
                if name.lower().endswith(('.jar', '.aar', '.apk', '.zip', '.dex')):
                    errors.append('Optional IDE payload embedded in APK: ' + name)
                elif not name.endswith('/'):
                    # Detect code renamed to bypass the extension check. Only inspect the header.
                    with archive.open(name) as content:
                        magic = content.read(8)
                    if magic.startswith((b'dex\n', b'PK\x03\x04')):
                        errors.append('Disguised IDE payload embedded in APK: ' + name)
        legacy_pins = ['xml/tooling.properties', 'templates/java.properties',
                       'templates/xml.properties', 'templates/tooling.properties']
        for pin in legacy_pins:
            if 'assets/ide/' + pin in archive.namelist():
                errors.append('Legacy IDE dependency pin: ' + pin)
        gallery_pin = 'ide/templates/gallery.properties'
        if archive.read('assets/' + gallery_pin) != (ROOT / 'termux-ui/src/main/assets' / gallery_pin).read_bytes():
            errors.append('Stale template gallery pin')
        if any(name.startswith('assets/ide/templates/') and name.endswith('.png') for name in archive.namelist()):
            errors.append('Optional template previews embedded in host')
        for component in ['tooling', 'java', 'xml', 'templates', 'logsender', 'drawables', 'resources', 'syntax', 'debug']:
            name = f'ide/{component}/component.properties'
            if archive.read('assets/' + name) != (ROOT / 'termux-ui/src/main/assets' / name).read_bytes():
                errors.append('Stale component pin: ' + component)
    missing = sorted(REQUIRED - classes)
    forbidden = sorted(c for c in classes if c.startswith(('Lopenjdk/', 'Lorg/eclipse/lemminx/', 'Lmf/', 'Lcom/squareup/javapoet/',
                       'Lcom/android/aaptcompiler/', 'Lcom/itsaky/androidide/inflater/', 'Lcom/termux/ide/designer/drawables/', 'Lcom/termux/ide/designer/widgets/',
                       'Lcom/termux/ide/treesitter/', 'Lcom/itsaky/androidide/treesitter/',
                       'Lio/github/rosemoe/sora/editor/ts/', 'Lcom/itsaky/androidide/editor/language/treesitter/',
                       'Lcom/itsaky/androidide/editor/schemes/')) or
                       c.startswith('Lcom/itsaky/androidide/editor/language/newline/') or
                       c.startswith(('Lcom/itsaky/androidide/xml/versions/', 'Lcom/itsaky/androidide/xml/internal/versions/',
                                     'Lcom/termux/ide/apiversions/')) or
                       c in ('Lcom/termux/ide/java/Main;', 'Lcom/termux/ide/xml/Main;', 'Lcom/termux/ide/logsender/LogSenderInstaller;'))
    if missing:
        errors.append('Required startup classes missing: ' + ', '.join(missing))
    if duplicates:
        errors.append('Duplicate class definitions: ' + ', '.join(sorted(duplicates)[:10]))
    if forbidden:
        errors.append('Optional component implementations embedded in host: ' + ', '.join(forbidden[:10]))
    return {'status': 'failed' if errors else 'passed', 'apk_sha256': hashlib.sha256(apk.read_bytes()).hexdigest(),
            'apk_bytes': apk.stat().st_size, 'dex_count': dex_count, 'defined_classes': len(classes),
            'missing_classes': missing, 'errors': errors}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=pathlib.Path)
    parser.add_argument('--report', type=pathlib.Path)
    args = parser.parse_args()
    result = verify(args.apk)
    text = json.dumps(result, indent=2) + '\n'
    if args.report:
        args.report.write_text(text)
    print(text, end='')
    raise SystemExit(0 if result['status'] == 'passed' else 1)
