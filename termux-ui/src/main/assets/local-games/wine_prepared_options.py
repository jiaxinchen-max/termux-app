#!/usr/bin/env python3
"""Apply owned HKCU values while the selected Wine prefix is idle."""

import base64
import hashlib
import json
import os
import re
import sys
import tempfile
from pathlib import Path

THEME = r'Software\Microsoft\Windows\CurrentVersion\ThemeManager'
DESKTOP = r'Control Panel\Desktop'
WALLPAPER = 'GAMES_WINE_BACKGROUND'
WALLPAPER_ASSET = 'termux-wallpaper:'
WALLPAPER_DIGEST = re.compile(r'[0-9a-f]{64}')
WALLPAPER_MAX_BYTES = 54 + 2048 * 2048 * 3
REGISTRY_OPTIONS = {
    'GAMES_MOUSE_WARP': (r'Software\Wine\X11 Driver', 'MouseWarpOverride', ('disable', 'force')),
    'GAMES_WINE_DPI': (DESKTOP, 'LogPixels', ('96', '120', '144', '192')),
    'GAMES_WINE_FONT': (r'Software\Microsoft\Windows NT\CurrentVersion\FontSubstitutes',
                       'MS Shell Dlg', ('Tahoma', 'Arial', 'Segoe UI')),
    WALLPAPER: (DESKTOP, 'Wallpaper', None),
    'GAMES_WINDOWS_VERSION': (r'Software\Wine', 'Version', ('Windows 7', 'Windows 10', 'Windows 11')),
}
THEME_BUNDLES = {'glibc_wine_8.18-staging', 'glibc_wine_9.0-staging',
                 'glibc_wine_9.3-vanilla', 'glibc_wine_10.0', 'glibc_proton_11.0'}
VALUE_LINE = re.compile(r'^"((?:[^"\\]|\\.)*)"=(.*)$')
HIVE_SECTION = re.compile(r'^\[([^\n]+)\](?: \d+)?$')
WIN_ESCAPE = re.compile(r'\\(?:x([0-9a-fA-F]{1,4})|(.))')


def wine_unescape(text):
    escapes = {'n': '\n', 'r': '\r', 't': '\t', '0': '\0'}
    value = WIN_ESCAPE.sub(lambda m: chr(int(m[1], 16)) if m[1]
                           else escapes.get(m[2], m[2]), text)
    # Wine writes UTF-16 escape pairs for characters outside the basic plane.
    return value.encode('utf-16le', 'surrogatepass').decode('utf-16le')


def reg_quote(text):
    return '"' + text.replace('\\', '\\\\').replace('"', '\\"') + '"'


def read_options(path):
    lines = path.read_text(encoding='ascii').splitlines()
    if not lines or lines.pop(0) != 'version=1':
        raise ValueError('invalid options version')
    result = {}
    for line in lines:
        key, sep, value = line.partition('=')
        if not sep or key in result:
            raise ValueError('invalid options field')
        result[key] = base64.b64decode(value, validate=True).decode('utf-8')
    return result


def key(section, name):
    return section.casefold() + '\0' + name.casefold()


def theme_options(prefix, options):
    theme = options['GAMES_WINE_THEME']
    if options['wine'] not in THEME_BUNDLES:
        return {(THEME, 'AppsUseLightTheme'): int(theme == 'light')} if theme in ('light', 'dark') else {}
    file = prefix / 'drive_c' / 'windows' / ('termux-desktop-dark.reg' if theme == 'dark'
                                            else 'termux-desktop-light.reg')
    values = {}
    section = ''
    for line in file.read_text(encoding='utf-16').splitlines():
        if line.startswith('[HKEY_CURRENT_USER\\') and line.endswith(']'):
            section = line[len('[HKEY_CURRENT_USER\\'):-1]
        elif match := VALUE_LINE.fullmatch(line):
            if not section:
                raise ValueError('invalid theme registry section')
            values[(section, wine_unescape(match[1]))] = decode_value(match[2])
    if not values:
        raise ValueError('empty theme registry')
    return values


def decode_value(value):
    if value.startswith('"') and value.endswith('"'):
        return wine_unescape(value[1:-1])
    if re.fullmatch(r'dword:[0-9a-fA-F]{8}', value):
        return int(value[6:], 16)
    # Untouched registry data is copied verbatim if the app later releases this key.
    if re.fullmatch(r'hex(?:\([0-9a-fA-F]+\))?:(?:[0-9a-fA-F]{2},)*[0-9a-fA-F]{2}', value):
        return {'raw': value}
    raise ValueError('unsupported managed registry value')


def wine_quote(value):
    result = ['"']
    for char in value:
        if char in ('\\', '"'):
            result.append('\\' + char)
        elif 32 <= ord(char) <= 126:
            result.append(char)
        else:
            units = char.encode('utf-16be')
            result.extend('\\x' + units[i:i + 2].hex() for i in range(0, len(units), 2))
    return ''.join(result) + '"'


def encode_value(value):
    if isinstance(value, int):
        return f'dword:{value:08x}'
    if isinstance(value, dict):
        return value['raw']
    return wine_quote(value)


def hive_text(prefix):
    hive = prefix / 'user.reg'
    if hive.is_symlink():
        raise ValueError('symbolic Wine user hive')
    with hive.open(encoding='utf-8', newline='') as stream:
        text = stream.read()
    if not text.startswith('WINE REGISTRY Version 2'):
        raise ValueError('invalid Wine user hive')
    return text


def read_hive(text, managed):
    values = {}
    section = ''
    for line in re.sub(r'\\\r?\n[ \t]+', '', text).splitlines():
        if match := HIVE_SECTION.fullmatch(line):
            section = match[1].replace('\\\\', '\\')
        elif match := VALUE_LINE.fullmatch(line):
            identity = key(section, wine_unescape(match[1]))
            if identity in managed:
                values[identity] = decode_value(match[2])
    return values


def patch_hive(text, differences):
    # Preserve untouched lines, including section metadata and unsupported value types.
    by_section = {}
    for section, name, value in differences:
        by_section.setdefault(section.casefold(), {})[name.casefold()] = (section, name, value)
    existing = set()
    emitted = set()
    section = ''
    output = []
    continuation = False

    def emit_new_values():
        if section in emitted:
            return
        emitted.add(section)
        pending = by_section.get(section, {})
        for _, name, value in pending.values():
            if value is not None:
                if output and not output[-1].endswith('\n'):
                    output.append('\n')
                output.append(f'{wine_quote(name)}={encode_value(value)}\n')

    for line in text.splitlines(keepends=True):
        if continuation:
            continuation = line.rstrip('\r\n').endswith('\\')
            continue
        record = line.rstrip('\r\n')
        if match := HIVE_SECTION.fullmatch(record):
            emit_new_values()
            section = match[1].replace('\\\\', '\\').casefold()
            existing.add(section)
        elif match := VALUE_LINE.fullmatch(record):
            name = wine_unescape(match[1]).casefold()
            pending = by_section.get(section, {})
            if name in pending:
                continuation = record.endswith('\\')
                original_section, original_name, value = pending[name]
                if value is not None:
                    output.append(f'{wine_quote(original_name)}={encode_value(value)}\n')
                    pending[name] = (original_section, original_name, None)
                continue
        output.append(line)
    emit_new_values()
    for section, pending in by_section.items():
        if section not in existing and any(value is not None for _, _, value in pending.values()):
            original_section = next(iter(pending.values()))[0]
            output.append('\n[' + original_section.replace('\\', '\\\\') + ']\n')
            emit_new_values()
    return ''.join(output)


def desired_options(prefix, options, wallpaper=None):
    registry = theme_options(prefix, options)
    for option, (section, name, choices) in REGISTRY_OPTIONS.items():
        value = options[option]
        if option == WALLPAPER and wallpaper:
            value = 'C:\\windows\\termux-wallpapers\\' + wallpaper + '.bmp'
            registry[(DESKTOP, 'TileWallpaper')] = '0'
        if value and (choices is None or value in choices):
            registry[(section, name)] = int(value) if option == 'GAMES_WINE_DPI' else value
    return {key(section, name): [section, name, value]
            for (section, name), value in registry.items()}


def atomic_write(path, data):
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as stream:
        temporary = Path(stream.name)
        try:
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())
            os.replace(temporary, path)
        finally:
            temporary.unlink(missing_ok=True)


def write_json(path, value):
    atomic_write(path, json.dumps(value, ensure_ascii=True).encode('ascii'))


def wallpaper_target(prefix, digest):
    directory = prefix.resolve() / 'drive_c' / 'windows' / 'termux-wallpapers'
    if directory.resolve() != directory:
        raise ValueError('symbolic Wine wallpaper directory')
    return directory / (digest + '.bmp')


def wallpaper_bytes(path):
    if not path.is_file() or path.is_symlink():
        return b''
    with path.open('rb') as stream:
        data = stream.read(WALLPAPER_MAX_BYTES + 1)
    return data if 54 < len(data) <= WALLPAPER_MAX_BYTES and data.startswith(b'BM') else b''


def prepare_wallpaper(prefix, value, directory, check_only):
    if not value.startswith(WALLPAPER_ASSET):
        return None
    digest = value[len(WALLPAPER_ASSET):]
    if not WALLPAPER_DIGEST.fullmatch(digest):
        raise ValueError('invalid Wine wallpaper identifier')
    target = wallpaper_target(prefix, digest)
    if target.is_symlink():
        raise ValueError('symbolic Wine wallpaper file')
    installed = wallpaper_bytes(target)
    if not installed or hashlib.sha256(installed).hexdigest() != digest:
        if check_only:
            raise ValueError('prepared Wine wallpaper changed')
        source = wallpaper_bytes(directory / target.name) if directory is not None else b''
        if not source or hashlib.sha256(source).hexdigest() != digest:
            raise ValueError('missing or invalid Wine wallpaper image')
        target.parent.mkdir(exist_ok=True)
        atomic_write(target, source)
    return digest


def desired_drives(prefix, options, previous):
    drives = {}
    original = dict(previous)
    for letter in ('d', 'e'):
        requested = options['GAMES_DRIVE_' + letter.upper()]
        link = prefix / 'dosdevices' / (letter + ':')
        if requested:
            target = Path(requested)
            if not target.is_absolute() or '..' in target.parts or not target.is_dir():
                raise ValueError('invalid Wine drive target')
            if letter not in original:
                original[letter] = read_drive(link)
            drives[letter] = requested
        elif letter in original:
            drives[letter] = original[letter]
    return drives, original


def read_drive(link):
    if link.is_symlink():
        return os.readlink(link)
    if link.exists():
        raise ValueError('Wine drive path is not a symlink')
    return None


def apply_drives(prefix, drives):
    for letter, target in drives.items():
        link = prefix / 'dosdevices' / (letter + ':')
        if read_drive(link) == target:
            continue
        if target is None:
            link.unlink()
        else:
            with tempfile.TemporaryDirectory(dir=link.parent) as directory:
                staged = Path(directory) / 'drive'
                staged.symlink_to(target)
                os.replace(staged, link)


def state_path(prefix):
    runtime = prefix / '.games-runtime'
    if not runtime.is_dir() or runtime.is_symlink():
        raise ValueError('invalid Wine prefix state directory')
    return runtime / 'wine-options-state.json'


def apply(prefix, options, check_only=False, wallpaper_directory=None):
    state = state_path(prefix)
    previous = json.loads(state.read_bytes()) if state.is_file() else {'registry': {}, 'drives': {}}
    wallpaper = prepare_wallpaper(prefix, options[WALLPAPER], wallpaper_directory, check_only)
    desired = desired_options(prefix, options, wallpaper)
    original = dict(previous['registry'])
    text = hive_text(prefix)
    actual = read_hive(text, original.keys() | desired.keys())
    for identity, (section, name, _) in desired.items():
        if identity not in original:
            original[identity] = [section, name, actual.get(identity)]
    expected = dict(original)
    expected.update(desired)
    differences = [item for identity, item in expected.items() if actual.get(identity) != item[2]]
    drives, original_drives = desired_drives(prefix, options, previous['drives'])
    drive_dirty = any(read_drive(prefix / 'dosdevices' / (letter + ':')) != target
                      for letter, target in drives.items())
    if check_only:
        if differences or drive_dirty:
            raise ValueError('prepared Wine settings changed')
        return
    if differences or drive_dirty:
        # The baseline survives interruption between registry and drive updates.
        write_json(state, dict(previous, registry=original, drives=original_drives))
    if differences:
        updated = patch_hive(text, differences)
        # Check the complete candidate before replacing the active hive.
        verify_hive(updated, expected)
        atomic_write(prefix / 'user.reg', updated.encode('utf-8'))
        verify_hive(hive_text(prefix), expected)
        print(f'Applied {len(differences)} saved Wine registry values')
    if drive_dirty:
        apply_drives(prefix, drives)
    final = {
        'registry': {identity: original[identity] for identity in desired},
        'drives': {letter: original_drives[letter] for letter in drives
                   if options['GAMES_DRIVE_' + letter.upper()]},
    }
    if wallpaper is not None:
        final['wallpaper'] = wallpaper
    old_wallpaper = previous.get('wallpaper', '')
    if old_wallpaper != wallpaper and WALLPAPER_DIGEST.fullmatch(old_wallpaper):
        old_target = wallpaper_target(prefix, old_wallpaper)
        if old_target.is_file() and not old_target.is_symlink():
            old_target.unlink()
    if differences or drive_dirty or final != previous:
        write_json(state, final)


def verify_hive(text, expected):
    actual = read_hive(text, expected)
    if any(actual.get(identity) != value[2] for identity, value in expected.items()):
        raise ValueError('Wine registry read-back did not match the prepared settings')


DX_NAMES = ('d3d8', 'd3d9', 'd3d10', 'd3d10_1', 'd3d10core', 'd3d11', 'dxgi',
            'd3d12', 'd3d12core', 'ddraw', 'wined3d')


def resource_signature(path):
    try:
        info = path.stat()
        link = path.lstat()
        return [info.st_ino, info.st_size, info.st_mtime_ns, link.st_ino, link.st_mtime_ns]
    except FileNotFoundError:
        return None


def resources(prefix, name, identity, *sources, publish):
    if name not in ('native-dx', 'rootfs-dx'):
        raise ValueError('invalid Wine resource category')
    directory = prefix / 'drive_c' / 'windows'
    signature = [resource_signature(directory / arch / (dll + '.dll'))
                 for arch in ('system32', 'syswow64') for dll in DX_NAMES]
    for source in filter(None, sources):
        root = Path(source)
        signature.append(resource_signature(root))
        signature.extend([str(file.relative_to(root)), resource_signature(file)]
                         for file in sorted(root.glob('*/*.dll')))
    expected = [identity, signature]
    file = state_path(prefix).with_name(name + '.json')
    if publish:
        write_json(file, expected)
    elif not file.is_file() or json.loads(file.read_bytes()) != expected:
        sys.exit(1)


def main():
    operation, prefix, *arguments = sys.argv[1:]
    prefix = Path(prefix)
    if operation in ('apply', 'check'):
        directory = os.environ.get('GAMES_WALLPAPER_DIRECTORY')
        apply(prefix, read_options(Path(arguments[0])), check_only=operation == 'check',
              wallpaper_directory=Path(directory) if directory else None)
    elif operation in ('resource-check', 'resource-publish'):
        resources(prefix, *arguments, publish=operation == 'resource-publish')
    else:
        raise ValueError('invalid Wine settings operation')


if __name__ == '__main__':
    try:
        main()
    except (ValueError, KeyError, OSError, UnicodeError) as error:
        sys.exit(f'wine_configuration_apply_failed: {error}')
