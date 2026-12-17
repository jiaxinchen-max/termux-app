"""Managed Native Wine font registry defaults, shared with the asset builder."""
import re

SANS = ('NotoSansCJK-Regular.ttc', 'Noto Sans CJK SC')
SERIF = ('NotoSerifCJK-Regular.ttc', 'Noto Serif CJK SC')
BASE = r'Software\\Microsoft\\Windows NT\\CurrentVersion\\'
WOW = r'Software\\Wow6432Node\\Microsoft\\Windows NT\\CurrentVersion\\'
EXTERNAL = r'Software\\Wine\\Fonts\\External Fonts'
REPLACEMENTS = r'Software\\Wine\\Fonts\\Replacements'
SANS_FAMILIES = ('Tahoma', 'Arial', 'Arial Black', 'Verdana', 'Segoe UI',
                 'Segoe UI Semibold', 'Microsoft Sans Serif', 'MS Sans Serif',
                 'MS Shell Dlg', 'MS Shell Dlg 2', 'Lucida Sans Unicode',
                 'Courier New', 'Courier', 'Lucida Console', 'Consolas', 'Fixedsys', 'System')
SERIF_FAMILIES = ('Times New Roman', 'Palatino Linotype', 'Georgia')


def sections(text):
    """Merge repeated Wine hive sections, retaining last-value semantics."""
    result = {}
    current = None
    for line in re.sub(r'\\\n[ \t]*', '', text).splitlines():
        if line.startswith('['):
            current = line[1:line.index(']')]
            result.setdefault(current, {})
        elif current is not None and (line.startswith('"') or line.startswith('@=')):
            match = re.match(r'("(?:[^"\\]|\\.)*"|@)=(.*)$', line)
            if not match:
                raise ValueError('font_registry_value_invalid')
            result[current][match[1]] = match[2]
    return result


def quote(value):
    return '"' + value.replace('\\', '\\\\').replace('"', '\\"') + '"'


def replace_sections(text, replacements):
    """Keep unrelated hive bytes intact; emit each managed section exactly once."""
    headers = list(re.finditer(r'^\[([^\n]*)\][^\n]*\n', text, re.M))
    output = [text[:headers[0].start()] if headers else text]
    emitted = set()
    for i, match in enumerate(headers):
        end = headers[i+1].start() if i+1 < len(headers) else len(text)
        key = match[1]
        if key not in replacements:
            output.append(text[match.start():end])
        elif key not in emitted:
            output.append('[' + key + ']\n' + ''.join(
                name + '=' + value + '\n' for name, value in replacements[key].items()) + '\n')
            emitted.add(key)
    for key in replacements:
        if key in emitted:
            continue
        output.append('[' + key + ']\n' + ''.join(
            name + '=' + value + '\n' for name, value in replacements[key].items()) + '\n')
    return ''.join(output)


def normalize(text, hive, font_paths, preserve_custom=False):
    if hive not in ('system.reg', 'user.reg'):
        return text
    # Windows font lookup ignores filename case; Unix host files do not.
    files = {path.rsplit('/', 1)[-1].casefold(): path.rsplit('/', 1)[-1]
             for path in font_paths if path.startswith('drive_c/windows/Fonts/')}
    for filename, _ in (SANS, SERIF):
        if filename.casefold() not in files:
            raise ValueError('proton_cjk_font_missing:' + filename)
    existing = sections(text)
    updates = {}
    font_keys = [BASE+'Fonts', WOW+'Fonts', r'Software\\Microsoft\\Windows\\CurrentVersion\\Fonts']
    if hive == 'user.reg':
        font_keys = [EXTERNAL]
    for key in font_keys:
        mapped = dict(existing.get(key, {})) if preserve_custom else {}
        for name, value in existing.get(key, {}).items():
            if name == '"SymbolicLinkValue"':
                continue
            if value.startswith('"'):
                # Decode only Wine string escaping, never interpret \xNNNN font names.
                filename = value[1:-1].replace('\\\\', '\\').rsplit('\\', 1)[-1]
                filename = files.get(filename.casefold())
                stale_guest = value.startswith(('"Z:\\\\usr\\\\share\\\\fonts', '"Z:\\\\home\\\\'))
                if filename and (not preserve_custom or stale_guest or name in (quote(SANS[1]+' (TrueType)'), quote(SERIF[1]+' (TrueType)'))):
                    mapped[name] = quote('C:\\windows\\Fonts\\' + filename) if key == EXTERNAL else quote(filename)
            elif not preserve_custom:
                raise ValueError('proton_font_path_not_string:' + name)
        if key != EXTERNAL:
            for filename, family in (SANS, SERIF):
                mapped[quote(family + ' (TrueType)')] = quote(filename)
        updates[key] = mapped
    if hive == 'system.reg':
        for base in (BASE, WOW):
            substitutes = dict(existing.get(base+'FontSubstitutes', {}))
            substitutes.pop('"SymbolicLinkValue"', None)
            for family in ('Segoe UI', 'Segoe UI Semibold'):
                if not preserve_custom or quote(family) not in substitutes:
                    substitutes[quote(family)] = quote(SANS[1])
            updates[base+'FontSubstitutes'] = substitutes
    if hive == 'user.reg':
        replacements = dict(existing.get(REPLACEMENTS, {}))
        for family in ('Segoe UI', 'Segoe UI Semibold'):
            if not preserve_custom or quote(family) not in replacements:
                replacements[quote(family)] = quote(SANS[1])
        # Preserve real Verdana and Times/Palatino Latin glyphs. Missing CJK
        # glyphs are handled by explicit links, not by replacing whole families.
        updates[REPLACEMENTS] = replacements
    for base in (BASE, WOW):
        links = dict(existing.get(base+'FontLink\\\\SystemLink', {}))
        links.pop('"SymbolicLinkValue"', None)
        for families, (filename, family) in ((SANS_FAMILIES, SANS), (SERIF_FAMILIES, SERIF)):
            for name in families:
                # Both Wine str(7) and hex(7) are valid; emit the compact form.
                previous = links.get(quote(name), '')
                fallback = filename + ',' + family
                if preserve_custom and previous:
                    if previous.startswith('str(7):"') and previous.endswith('"'):
                        chain = previous[len('str(7):"'):-1]
                        if fallback in chain:
                            continue
                        while chain.endswith('\\0'):
                            chain = chain[:-2]
                        links[quote(name)] = 'str(7):"' + chain + '\\0' + fallback + '\\0"'
                    elif previous.startswith('hex(7):'):
                        raw = bytes.fromhex(previous[len('hex(7):'):].replace(',', ''))
                        values = [v for v in raw.decode('utf-16le').split('\0') if v]
                        if fallback not in values:
                            values.append(fallback)
                        links[quote(name)] = 'str(7):"' + ''.join(quote(v)[1:-1]+'\\0' for v in values) + '"'
                    else:
                        # Do not replace an unrecognized user-defined registry value.
                        continue
                else:
                    links[quote(name)] = 'str(7):"' + fallback + '\\0"'
        updates[base+'FontLink\\\\SystemLink'] = links
    return replace_sections(text, updates)
