#!/usr/bin/env python3
"""Build-time desktop files for fresh Native x64 Wine C-drive archives only."""
import hashlib
import json
from pathlib import Path, PureWindowsPath
import re
import struct

SUPPORTED = ('glibc_wine_8.18-staging', 'glibc_wine_9.0-staging',
             'glibc_wine_9.3-vanilla', 'glibc_wine_10.0', 'glibc_proton_11.0')
RESOURCES = Path(__file__).with_name('native-desktop-resources.json')

THEME_KEY = r'Software\Microsoft\Windows\CurrentVersion\ThemeManager'
COLORS_KEY = r'Control Panel\Colors'
PERSONALIZE_KEY = r'Software\Microsoft\Windows\CurrentVersion\Themes\Personalize'
SHELL_KEY = r'Software\Microsoft\Windows\CurrentVersion\Explorer\Shell Folders'
TARGET = r'C:\windows\system32\wfm.exe'
LIGHT_VALUES = {
    THEME_KEY: {'ThemeActive': '1', 'DllName': r'C:\windows\resources\themes\light\light.msstyles',
                'ColorName': 'Blue', 'SizeName': 'NormalSize', 'AppsUseLightTheme': 1},
    PERSONALIZE_KEY: {'AppsUseLightTheme': 1, 'SystemUsesLightTheme': 1},
    COLORS_KEY: {
        'ActiveBorder': '255 255 255', 'ActiveTitle': '50 150 250', 'AppWorkSpace': '128 128 128',
        'Background': '37 111 149', 'ButtonAlternateFace': '255 255 255',
        'ButtonDkShadow': '106 106 106', 'ButtonFace': '245 245 245',
        'ButtonHilight': '255 255 255', 'ButtonLight': '227 227 227', 'ButtonShadow': '166 166 166',
        'ButtonText': '0 0 0', 'GradientActiveTitle': '50 150 250',
        'GradientInactiveTitle': '128 128 128', 'GrayText': '106 106 106',
        'Hilight': '48 150 250', 'HilightText': '255 255 255', 'HotTrackingColor': '0 102 204',
        'InactiveBorder': '255 255 255', 'InactiveTitle': '128 128 128',
        'InactiveTitleText': '200 200 200', 'InfoText': '0 0 0', 'InfoWindow': '255 255 255',
        'Menu': '255 255 255', 'MenuBar': '255 255 255', 'MenuHilight': '48 150 250',
        'MenuText': '0 0 0', 'Scrollbar': '255 255 255', 'TitleText': '255 255 255',
        'Window': '255 255 255', 'WindowFrame': '158 158 158', 'WindowText': '0 0 0'},
}


def sha(data):
    return hashlib.sha256(data).hexdigest()


def quoted(value):
    return '"' + value.replace('\\', '\\\\').replace('"', '\\"') + '"'


def value_lines(values):
    return [quoted(k) + '=' + ('dword:%08x' % v if isinstance(v, int) else quoted(v)) + '\n'
            for k, v in values.items()]


def theme_reg(theme='light'):
    text = 'Windows Registry Editor Version 5.00\r\n\r\n'
    values_by_key = LIGHT_VALUES
    if theme == 'dark':
        # Same classic dark palette shipped by the prebuilt prefix. Disable the
        # newly applied light visual style so switching back to dark works too.
        dark_colors = dict(LIGHT_VALUES[COLORS_KEY])
        dark_colors.update({
            'ActiveBorder': '20 20 20', 'ActiveTitle': '20 20 20', 'AppWorkSpace': '55 55 55',
            'Background': '0 0 0', 'ButtonDkShadow': '0 0 0', 'ButtonFace': '30 30 30',
            'ButtonHilight': '30 30 30', 'ButtonLight': '50 50 50', 'ButtonShadow': '0 0 0',
            'ButtonText': '255 255 255', 'GradientActiveTitle': '20 20 20',
            'GradientInactiveTitle': '20 20 20', 'GrayText': '90 90 90', 'Hilight': '120 120 120',
            'HotTrackingColor': '209 209 209', 'InactiveBorder': '20 20 20',
            'InactiveTitle': '20 20 20', 'InactiveTitleText': '255 255 255',
            'InfoText': '255 255 255', 'InfoWindow': '220 220 220', 'Menu': '30 30 30',
            'MenuBar': '30 30 30', 'MenuHilight': '120 120 120', 'MenuText': '255 255 255',
            'Scrollbar': '40 40 40', 'TitleText': '255 255 255', 'Window': '55 55 55',
            'WindowFrame': '55 55 55', 'WindowText': '255 255 255'})
        values_by_key = {THEME_KEY: {'ThemeActive': '0', 'AppsUseLightTheme': 0},
                         PERSONALIZE_KEY: {'AppsUseLightTheme': 0, 'SystemUsesLightTheme': 0},
                         COLORS_KEY: dark_colors}
    for key, values in values_by_key.items():
        text += '[HKEY_CURRENT_USER\\' + key + ']\r\n'
        text += ''.join(value_lines(values)).replace('\n', '\r\n') + '\r\n'
    return b'\xff\xfe' + text.encode('utf-16le')


def shortcut():
    """MS-SHLLINK: local LinkInfo plus Unicode description/workdir/icon strings."""
    flags = 0x2 | 0x4 | 0x10 | 0x40 | 0x80
    header = struct.pack('<I16sIIQQQIIIHHII', 76,
                         bytes.fromhex('0114020000000000c000000000000046'), flags, 0x20,
                         0, 0, 0, 0, 0, 1, 0, 0, 0, 0)
    volume = struct.pack('<IIII', 18, 3, 0, 16) + b'C\0'
    base = TARGET.encode('ascii') + b'\0'
    # LinkInfoHeaderSize=0x24 includes Unicode offsets.
    off_base = 36 + len(volume)
    off_suffix = off_base + len(base)
    off_unicode = off_suffix + 1
    wide = TARGET.encode('utf-16le') + b'\0\0'
    size = off_unicode + len(wide) + 2
    link = struct.pack('<IIIIIIIII', size, 36, 1, 36, off_base, 0, off_suffix,
                       off_unicode, off_unicode + len(wide))
    link += volume + base + b'\0' + wide + b'\0\0'
    strings = b''
    for text in ('文件管理器', 'C:\\', TARGET):
        data = text.encode('utf-16le')
        strings += struct.pack('<H', len(data) // 2) + data
    return header + link + strings + b'\0\0\0\0'


def section_name(line):
    match = re.match(r'^\[([^\n]+)\](?:\s|$)', line)
    return match.group(1).replace('\\\\', '\\') if match else None


def registry_string(registry, section, name):
    current = None
    result = None
    for line in registry.splitlines():
        header = section_name(line)
        if header is not None:
            current = header
        elif current == section:
            match = re.fullmatch(r'"' + re.escape(name) + r'"="((?:\\.|[^"\\])*)"', line)
            if match:
                result = re.sub(r'\\([\\"])', r'\1', match.group(1))
    return result


def patch_registry(registry):
    """Replace only owned values, including duplicates appended by old prefix packs."""
    blocks = re.split(r'(?m)(?=^\[)', registry)
    seen = set()
    for i, block in enumerate(blocks):
        lines = block.splitlines(keepends=True)
        section = section_name(lines[0]) if lines else None
        if section not in LIGHT_VALUES:
            continue
        values = LIGHT_VALUES[section]
        lines = [line for line in lines if not any(
            line.startswith(quoted(key) + '=') for key in values)]
        blocks[i] = ''.join(lines).rstrip('\n') + '\n'
        if section not in seen:
            blocks[i] += ''.join(value_lines(values))
            seen.add(section)
        blocks[i] += '\n'
    result = ''.join(blocks)
    for section, values in LIGHT_VALUES.items():
        if section not in seen:
            result = result.rstrip('\n') + '\n\n[' + section.replace('\\', '\\\\') + ']\n'
            result += ''.join(value_lines(values)) + '\n'
    return result


def shortcut_paths(registry):
    result = {}
    for kind, name in (('desktop', 'Desktop'), ('programs', 'Programs')):
        value = registry_string(registry, SHELL_KEY, name)
        if not value:
            raise ValueError('desktop_shell_folder_missing:' + name)
        win = PureWindowsPath(value)
        if win.drive.lower() != 'c:' or not win.root or '..' in win.parts:
            raise ValueError('desktop_shell_folder_invalid:' + name)
        relative = Path('drive_c', *win.parts[1:], '文件管理器.lnk').as_posix()
        result[kind] = relative
    if result['desktop'] == result['programs']:
        raise ValueError('desktop_shell_folders_duplicate')
    return result



def apply(delta, records, inputs):
    """Embed owned files, never reference a runtime/rootfs copy of the theme."""
    metadata = json.loads(RESOURCES.read_text())
    files = {}
    for entry in metadata['files']:
        data = (Path(inputs) / entry['name']).read_bytes()
        if len(data) != entry['size'] or sha(data) != entry['sha256']:
            raise ValueError('desktop_attachment_mismatch:' + entry['name'])
        files[entry['target']] = data
    registry = delta['user.reg'].decode('utf-8')
    paths = shortcut_paths(registry)
    files.update({p: shortcut() for p in paths.values()})
    files['drive_c/windows/termux-desktop-light.reg'] = theme_reg()
    files['drive_c/windows/termux-desktop-dark.reg'] = theme_reg('dark')
    for hive in ('user.reg', 'userdef.reg'):
        files[hive] = patch_registry(delta[hive].decode('utf-8')).encode('utf-8')
    # Remove case-duplicated owned theme targets and any source mappings so restore
    # cannot replace the supplied attachment with another Wine/rootfs build.
    theme = 'drive_c/windows/resources/themes/light/light.msstyles'
    for name in list(records):
        if name.lower() == theme:
            records.pop(name)
            delta.pop(name, None)
    for name, data in files.items():
        delta[name] = data
        records[name] = dict(path=name, bytes=len(data), mode=0o600, mtime=0, sha256=sha(data))
    return dict(schemaVersion=1, resources={e['name']: e['sha256'] for e in metadata['files']},
                shortcuts=paths, defaultTheme='light', colorName='Blue', sizeName='NormalSize')


def write_bundle(output, metadata, delta, records, directories, links):
    """Write deterministic regular files with explicit manifests and fixed links."""
    import gzip
    import io
    import tarfile
    from pathlib import PurePosixPath
    output = Path(output)
    output.mkdir(parents=True, exist_ok=False)
    needed = set()
    for name in set(records) | set(links):
        needed.update(str(p) for p in PurePosixPath(name).parents if str(p) != '.')
    owned_parents = {'drive_c/windows/resources', 'drive_c/windows/resources/themes',
                     'drive_c/windows/resources/themes/light'}
    directories = {p for p in directories if p.lower() not in owned_parents or p in needed}
    directories.update(needed)
    with (output / 'delta.tgz').open('wb') as raw:
        with gzip.GzipFile(filename='', fileobj=raw, mode='wb', mtime=0) as gz:
            with tarfile.open(fileobj=gz, mode='w') as archive:
                for name in sorted(directories):
                    m = tarfile.TarInfo(name); m.type = tarfile.DIRTYPE; m.mode = 0o700
                    archive.addfile(m)
                for name, data in sorted(delta.items()):
                    if name not in records or 'source' in records[name]:
                        continue
                    m = tarfile.TarInfo(name); m.size = len(data); m.mode = records[name]['mode']
                    archive.addfile(m, io.BytesIO(data))
                for name, target in sorted(links.items()):
                    m = tarfile.TarInfo(name); m.type = tarfile.SYMTYPE; m.linkname = target
                    archive.addfile(m)
    (output / 'manifest.json').write_text(json.dumps(sorted(records.values(), key=lambda r: r['path']),
                                                   separators=(',', ':')) + '\n')
    metadata['assets'] = {name: sha((output / name).read_bytes()) for name in ('manifest.json', 'delta.tgz')}
    metadata['expandedBytes'] = sum(r['bytes'] for r in records.values())
    (output / 'bundle.json').write_text(json.dumps(metadata, indent=2) + '\n')
    return metadata
