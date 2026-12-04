#!/usr/bin/env python3
"""Package the Android SDK renderer as an external DEX JAR, never as a host dependency."""
import argparse
import hashlib
import importlib.util
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import zipfile
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[2]
SOURCE = ROOT / 'third-party/androidide-designer-drawables'
VERSION = 49
API = ROOT / 'termux-ui/src/main/java/com/termux/ide/plugin/api/DrawablePlugin.java'
WIDGET_API = API.with_name('WidgetPlugin.java')
RESOURCE_API = API.with_name('ResourcePlugin.java')
LAYOUT_API = API.with_name('LayoutArchivePlugin.java')
XML_API = API.with_name('LayoutXmlPlugin.java')
INFLATER_API = API.with_name('LayoutInflaterPlugin.java')
ADAPT_WIDGET = pathlib.Path(__file__).resolve().with_name('adapt-widget-plugin.py')
spec = importlib.util.spec_from_file_location('widget_adapt', ADAPT_WIDGET)
widget_adapt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(widget_adapt)


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def verify():
    lock = json.loads((SOURCE / 'upstream-lock.json').read_text())
    actual = {p.relative_to(SOURCE / 'upstream').as_posix() for p in (SOURCE / 'upstream').rglob('*') if p.is_file()}
    if actual != set(lock['files']):
        raise ValueError('Drawable upstream inventory changed')
    for name, sha in lock['files'].items():
        if digest(SOURCE / 'upstream' / name) != sha:
            raise ValueError('Drawable upstream SHA mismatch: ' + name)
    if digest(SOURCE / 'LICENSE') != lock['license_sha256']:
        raise ValueError('Drawable license SHA mismatch')
    dependency_lock = json.loads((SOURCE / 'dependencies/lock.json').read_text())
    for name, item in dependency_lock.items():
        if digest(SOURCE / 'dependencies' / name) != item['sha256']:
            raise ValueError('Widget dependency SHA mismatch: ' + name)
    resource_lock = json.loads((SOURCE / 'resource-binary-lock.json').read_text())
    for name, sha in resource_lock['sources'].items():
        if digest(SOURCE / 'resource-upstream' / name) != sha:
            raise ValueError('Resource dependency source SHA mismatch: ' + name)
    for item in json.loads((SOURCE / 'widget-resource-lock.json').read_text())['files'].values():
        if digest(SOURCE / item['path']) != item['sha256']:
            raise ValueError('Widget resource SHA mismatch: ' + item['path'])
    palette_lock = json.loads((SOURCE / 'palette-resource-lock.json').read_text())
    for item in palette_lock['files'].values():
        if digest(SOURCE / item['path']) != item['sha256']:
            raise ValueError('Palette resource SHA mismatch: ' + item['path'])
    return lock


def replace_once(text, before, after):
    if text.count(before) != 1:
        raise ValueError('Upstream adaptation no longer matches: ' + before)
    return text.replace(before, after)


def adapt(name, text):
    widget = widget_adapt.adapt_widget(name, text)
    if widget is not None: return widget
    if name.endswith('.kt'):
        text = text.replace('import org.jetbrains.annotations.Contract\n', '').replace('  @Contract(pure = true)\n', '')
        text = text.replace('import androidx.annotation.ChecksSdkIntAtLeast\n', '').replace('  @get:ChecksSdkIntAtLeast(api = VERSION_CODES.Q)\n', '')
        text = text.replace('XmlPullParser?', 'XmlPullParser').replace('parser!!', 'parser')
        if name.endswith('/IDrawableParser.kt'):
            text = replace_once(text, 'import com.itsaky.androidide.inflater.AbstractParser',
                                'import com.termux.ide.designer.drawables.LiteralDrawableValues as AbstractParser')
            text = replace_once(text, 'parser.getAttributeName(i) == name', 'parser.getAttributeName(i).equals(name)')
            text = replace_once(text, '''  companion object {
    const val ANY_DEPTH = -1
  }''', '')
        if name.endswith('/ShapeDrawableParser.kt'):
            text = replace_once(text, 'val colors = IntArray(3)', 'val colors = IntArray(if (attrIndex("centerColor") == -1) 2 else 3)')
            text = replace_once(text, 'colors[2] = parseColor', 'colors[colors.size - 1] = parseColor')
            text = replace_once(text, 'drawable.colors = colors', '''if (colors.size == 3 && isApi29) {
        val stop = if (drawable.gradientCenterX != 0.5f) drawable.gradientCenterX else drawable.gradientCenterY
        drawable.setColors(colors, floatArrayOf(0f, stop, 1f))
      } else drawable.colors = colors''')
            text = replace_once(text, '    center = if (index == -1) drawable.gradientCenterX else value(index).toFloat()',
                                '    center = if (index == -1) drawable.gradientCenterY else value(index).toFloat()')
            text = replace_once(text, 'Arrays.fill(radii, 0f)', 'Arrays.fill(radii, drawable.cornerRadius)')
            text = replace_once(text, 'radii[5] = parseDimension(context, value(index)).toFloat()\n      radii[4] = radii[5]',
                                'radii[7] = parseDimension(context, value(index)).toFloat()\n      radii[6] = radii[7]')
            # Swap the other corner in its original block, not the just-adapted block above.
            text = replace_once(text, '''index = attrIndex("bottomRightRadius")
    if (index != -1) {
      radii[7] = parseDimension(context, value(index)).toFloat()
      radii[6] = radii[7]''', '''index = attrIndex("bottomRightRadius")
    if (index != -1) {
      radii[5] = parseDimension(context, value(index)).toFloat()
      radii[4] = radii[5]''')
            text = text.replace('parseDimension(context, value(index)).toFloat()', 'parseFloatDimension(context, value(index))')
            text = replace_once(text, 'var dashWidth = 0', 'var dashWidth = 0f')
            text = replace_once(text, 'parseDimension(context, value(index)).also { dashWidth = it }.toFloat()',
                                'parseFloatDimension(context, value(index)).also { dashWidth = it }')
            text = replace_once(text, 'drawable.setStroke(parseDimension(context, value(index)).also { strokeWidth = it }, Color.TRANSPARENT)',
                                'strokeWidth = parseDimension(context, value(index))\n      drawable.setStroke(strokeWidth, Color.TRANSPARENT)')
            text = replace_once(text, 'drawable.setStroke(strokeWidth, parseColor(context, value(index)).also { strokeColor = it })',
                                'strokeColor = parseColor(context, value(index))\n      drawable.setStroke(strokeWidth, strokeColor)')
            text = replace_once(text, '''drawable.setStroke(
        strokeWidth, strokeColor, parseFloatDimension(context, value(index)).also { dashWidth = it }, 0f)''',
                                '''dashWidth = parseFloatDimension(context, value(index))
      drawable.setStroke(strokeWidth, strokeColor, dashWidth, 0f)''')
            for side in ['left', 'top', 'right', 'bottom']:
                text = replace_once(text, 'rect.' + side + ' = parseDimension(', 'rect.' + side + ' = parseDimensionOffset(')
            # XML corners use getDimensionPixelSize, while dash lengths retain float dimensions.
            corner_at = text.index('  private fun parseCorners')
            text = text[:corner_at] + text[corner_at:].replace('parseFloatDimension(context, value(index))', 'parseDimension(context, value(index)).toFloat()')
            text = replace_once(text, 'if (changed) {\n      drawable.cornerRadii = radii',
                                'if (changed && (radii[0] != drawable.cornerRadius || radii[2] != drawable.cornerRadius || radii[4] != drawable.cornerRadius || radii[6] != drawable.cornerRadius)) {\n      drawable.cornerRadii = radii')
        if name.endswith(('/StateListParser.kt', '/LayerListParser.kt')):
            text = text.replace('if ("item" == name)', 'if ("item".equals(name))')
        if name.endswith('/StateListParser.kt'):
            text = text.replace('import com.itsaky.androidide.inflater.InflateException', 'import java.io.IOException as InflateException')
            text = text.replace('import org.slf4j.LoggerFactory\n', '')
            text = replace_once(text, '  companion object {\n\n    private val log = LoggerFactory.getLogger(StateListParser::class.java)\n  }', '')
            text = replace_once(text, 'while (parser.next().also { event = it } != XmlPullParser.END_DOCUMENT) {',
                                'while (true) {\n      event = parser.next()\n      if (event == XmlPullParser.END_DOCUMENT) break')
            text = replace_once(text, 'if (!name.startsWith("state_"))', 'if (!isStateName(name))')
            text = replace_once(text, 'for (i in stateList.indices)', 'for (i in 0 until stateList.size)')
            text = replace_once(text, 'log.error("Unable to get state ID with name: {}", name)',
                                'android.util.Log.e("DrawablePlugin", "Unable to get state ID: " + name)')
        if name.endswith('/InsetDrawableParser.kt'):
            text = text.replace('import com.itsaky.androidide.inflater.InflateException', 'import java.io.IOException as InflateException')
            text = text.replace('parseDimension(context, value(index))', 'parseDimensionOffset(context, value(index))')
        if name.endswith('/ScaleDrawableParser.kt'):
            text = text.replace('import com.itsaky.androidide.inflater.InflateException', 'import java.io.IOException as InflateException')
            text = replace_once(text, 'if (!value.endsWith("%"))', 'if (!isPercent(value))')
            text = replace_once(text, 'value.substring(0, value.length - 1).toFloat() / 100', 'percentNumber(value) / 100')
        if name.endswith('/ClipDrawableParser.kt'):
            text = replace_once(text, '      "horizontal" -> ClipDrawable.HORIZONTAL', '      "horizontal" -> ClipDrawable.HORIZONTAL\n      "horizontal|vertical", "vertical|horizontal" -> ClipDrawable.HORIZONTAL or ClipDrawable.VERTICAL')
        if name.endswith('/LayerListParser.kt'):
            text = text.replace('import com.itsaky.androidide.inflater.internal.utils.TextDrawable\n', '')
            text = replace_once(text, '    val layer = LayerDrawable(arrayOfNulls(0))', '    val layer = LayerDrawable(arrayOfNulls(0))\n    val padding = attrIndex("paddingMode")\n    if (padding != -1) layer.paddingMode = if (value(padding).equals("stack")) LayerDrawable.PADDING_MODE_STACK else LayerDrawable.PADDING_MODE_NEST')
            text = replace_once(text, '    layer.setLayerInset(index, left, top, right, bottom)', '    layer.setLayerInset(index, left, top, right, bottom)\n    val id = attrIndex("id")\n    if (id != -1) layer.setId(index, parseLayerId(value(id)))')
            text = text.replace('  @Contract(" -> new")\n', '')
            start = text.index('          val parser = DrawableParserFactory.parserForTag')
            end = text.index('\n        }', start)
            text = text[:start] + '          throw java.io.IOException("Inline layer drawables are unsupported; use references")' + text[end:]
            text = replace_once(text, 'return TextDrawable("Unsupported drawable", context.resources.displayMetrics)',
                                'throw java.io.IOException("Unsupported drawable")')
            text = text.replace('parseDimension(context, value(index))', 'parseDimensionOffset(context, value(index))')
        return text
    # Annotation-only dependencies are not runtime dependencies; keep originals untouched.
    text = re.sub(r'^import (?:androidx\.annotation\.(?:NonNull|Nullable)|org\.jetbrains\.annotations\.Contract);\n', '', text, flags=re.M)
    text = re.sub(r'@(?:NonNull|Nullable)\b\s*', '', text)
    text = text.replace('@Contract("_ -> new")\n', '')
    if name.endswith('/VectorMasterDrawable.java'):
        text = replace_once(text, 'import com.blankj.utilcode.util.FileIOUtils;\n', '')
        text = replace_once(text, '''public static VectorMasterDrawable fromXMLFile(File file) throws XmlPullParserException {
    final var source = FileIOUtils.readFile2String(file);
    return VectorMasterDrawable.fromXML(source);
  }''', '')
    if name.endswith('/VectorMasterDrawable.java'):
        start = text.index('    scaleMatrix.postTranslate(')
        end = text.index('\n  }', start)
        text = text[:start] + """    float widthRatio = width / vectorModel.getViewportWidth();
    float heightRatio = height / vectorModel.getViewportHeight();
    scaleRatio = Math.min(widthRatio, heightRatio);
    scaleMatrix.setScale(widthRatio, heightRatio);""" + text[end:]
        text = replace_once(text, 'strokeRatio = Math.min(width / vectorModel.getWidth(), height / vectorModel.getHeight());',
                            'strokeRatio = Math.min(width / vectorModel.getViewportWidth(), height / vectorModel.getViewportHeight());')
    if name.endswith('/legacyparser/PathParser.java'):
        text = replace_once(text, 'import org.slf4j.Logger;\n', 'import android.util.Log;\n')
        text = replace_once(text, 'import org.slf4j.LoggerFactory;\n', '')
        text = replace_once(text, '  private static final Logger LOG = LoggerFactory.getLogger(PathParser.class);\n', '')
        text = replace_once(text, 'LOG.warn("Points are coincident");', 'Log.w("VectorMaster", "Points are coincident");')
        text = replace_once(text, 'LOG.warn("Points are too far apart {}", dsq);', 'Log.w("VectorMaster", "Points are too far apart " + dsq);')
    return text


def write_zip(path, entries):
    with zipfile.ZipFile(path, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name, data in sorted(entries.items()):
            info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100444 << 16
            archive.writestr(info, data)


def generate_palette(generated):
    base = SOURCE / 'palette-resources/upstream/core/resources/src/main/res'
    labels = {}
    for locale in ['values', 'values-zh-rCN']:
        labels[locale] = {e.attrib['name']: ''.join(e.itertext()).replace("\\'", "'") for e in ET.parse(base / locale / 'strings.xml').getroot() if e.tag == 'string' and e.attrib['name'].startswith('widget_')}
    providers = []
    for p in sorted((SOURCE / 'upstream').rglob('*Adapter.kt')):
        text = p.read_text()
        group = re.search(r'@IncludeInDesigner\(group = (\w+)\)', text)
        if 'override fun createUiWidgets' in text:
            providers.append((p.stem.removesuffix('Adapter'), group.group(1) if group else 'WIDGETS'))
    icons = {p.stem: p.read_text() for p in sorted((base / 'drawable').glob('*.xml'))}
    refs = set(re.findall(r'[@?][A-Za-z_:/.0-9]+', ''.join(icons.values())))
    if refs - {'@color/primaryIconColor'}:
        raise ValueError('Unresolved palette icon resources: ' + repr(refs))
    def switch(mapping, fallback):
        return ''.join('case ' + json.dumps(k) + ':return ' + json.dumps(v, ensure_ascii=True) + ';' for k,v in sorted(mapping.items())) + 'default:return ' + fallback + ';'
    code = 'package com.termux.ide.designer.widgets; final class PaletteData {\n'
    code += 'static final String[] TAGS = {' + ','.join(json.dumps(tag) for tag, group in providers) + '};\n'
    code += 'static String group(String tag){switch(tag){' + switch(dict(providers), '"WIDGETS"') + '}}\n'
    code += 'static String label(String key,boolean zh){if(zh)switch(key){' + switch(labels['values-zh-rCN'], 'label(key,false)') + '}switch(key){' + switch(labels['values'], 'key') + '}}\n'
    code += 'static String icon(String key){switch(key){' + switch(icons, 'null') + '}}\n}\n'
    target = generated / 'com/termux/ide/designer/widgets/PaletteData.java'
    target.write_text(code)
    return target


def main():
    resource_inputs = json.loads((SOURCE / 'resource-binary-lock.json').read_text())['inputs']
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--sdk', type=pathlib.Path, default=os.environ.get('ANDROID_HOME', str(pathlib.Path.home() / 'Library/Android/sdk')))
    parser.add_argument('--java-home', type=pathlib.Path, default=os.environ.get('JAVA_HOME'))
    parser.add_argument('--output', type=pathlib.Path, default=ROOT / f'build/ide-plugins/designer-drawables-v{VERSION}')
    parser.add_argument('--gradle-cache', type=pathlib.Path, default=pathlib.Path.home() / '.gradle/caches/modules-2/files-2.1')
    parser.add_argument('--xml-component', type=pathlib.Path, default=ROOT / 'build/ide-components' / ('xml-' + resource_inputs['xml']['sha256'] + '.jar'))
    parser.add_argument('--resource-tooling-component', type=pathlib.Path, default=ROOT / 'build/ide-components' / ('tooling-' + resource_inputs['tooling']['sha256'] + '.jar'))
    parser.add_argument('--module-graph-component', type=pathlib.Path, default=ROOT / 'build/ide-components' / ('xml-' + resource_inputs['module_graph']['sha256'] + '.jar'))
    parser.add_argument('--verify-only', action='store_true')
    args = parser.parse_args()
    lock = verify()
    if args.verify_only:
        print(json.dumps({'upstream_files': len(lock['files']), 'revision': lock['revision'], 'status': 'passed'}))
        return
    javac = args.java_home / 'bin/javac' if args.java_home else pathlib.Path(shutil.which('javac') or '')
    android = args.sdk / 'platforms/android-34/android.jar'
    d8 = args.sdk / 'build-tools/34.0.0/d8'
    for tool in (javac, android, d8):
        if not tool.is_file():
            raise ValueError('Required SDK plugin tool missing: ' + str(tool))
    kotlin_lock = json.loads((SOURCE / 'kotlin-compiler-lock.json').read_text())
    compiler_jars = []
    for item in kotlin_lock['artifacts']:
        directory = args.gradle_cache / item['group'] / item['name'] / item['version']
        matches = [p for p in directory.glob('*/*.jar') if p.name == item['name'] + '-' + item['version'] + '.jar']
        if len(matches) != 1 or digest(matches[0]) != item['sha256']:
            raise ValueError('Required pinned Kotlin tool missing or changed: ' + item['name'])
        compiler_jars.append(matches[0])
    stdlib = next(p for p in compiler_jars if p.name.startswith('kotlin-stdlib-'))
    resource_lock = json.loads((SOURCE / 'resource-binary-lock.json').read_text())
    component_inputs = {'xml': args.xml_component, 'tooling': args.resource_tooling_component, 'module_graph': args.module_graph_component}
    for key, path in component_inputs.items():
        expected = resource_lock['inputs'][key]
        if not path.is_file() or path.stat().st_size != expected['bytes'] or digest(path) != expected['sha256']:
            raise ValueError('Missing or changed verified remote component input: ' + key)
    args.output.mkdir(parents=True, exist_ok=True)
    # Everything compiled here depends on android.jar. No independent JVM service or remote-only task.
    with tempfile.TemporaryDirectory(prefix='sdk-drawable-', dir=args.output) as temporary:
        work = pathlib.Path(temporary)
        generated = work / 'source'; generated.mkdir()
        api_classes = work / 'api'; api_classes.mkdir()
        classes = work / 'classes'; classes.mkdir()
        dex = work / 'dex'; dex.mkdir()
        dependency_jar = work / 'remote-resource-classes.jar'
        dependencies = {}
        for name, item in resource_lock['classes'].items():
            with zipfile.ZipFile(component_inputs[item['input']]) as archive:
                data = archive.read(name)
            if hashlib.sha256(data).hexdigest() != item['sha256']:
                raise ValueError('Remote resource class SHA mismatch: ' + name)
            dependencies[name] = data
        runtime_resources = {}
        for name, item in resource_lock.get('resources', {}).items():
            with zipfile.ZipFile(component_inputs[item['input']]) as archive:
                data = archive.read(name)
            if hashlib.sha256(data).hexdigest() != item['sha256']:
                raise ValueError('Remote parser resource SHA mismatch: ' + name)
            runtime_resources[name] = data
        write_zip(dependency_jar, dependencies)
        changes = {}
        sources = []
        for name in lock['files']:
            original = (SOURCE / 'upstream' / name).read_text()
            adapted = adapt(name, original)
            target = generated / name
            target.parent.mkdir(parents=True, exist_ok=True); target.write_text(adapted)
            sources.append(target)
            if adapted != original:
                changes[name] = digest(target)
        adapters = sorted((SOURCE / 'src').rglob('*.java'))
        icon = generated / 'com/termux/ide/designer/widgets/WidgetIcons.java'
        icon.parent.mkdir(parents=True, exist_ok=True)
        icon.write_text('package com.termux.ide.designer.widgets; final class WidgetIcons { static final String ANDROID = ' + json.dumps((SOURCE / 'widget-resources/ic_android.xml').read_text()) + '; static final String HIGHLIGHT = ' + json.dumps((SOURCE / 'widget-resources/bg_designer_view.xml').read_text()) + '; }\n')
        adapters.extend([icon, generate_palette(generated)])
        sources.extend(sorted((SOURCE / 'src').rglob('*.kt')))
        values = next(p for p in adapters if p.name == 'LiteralDrawableValues.java')
        common = [str(javac), '-J-Xmx512m', '-J-XX:ActiveProcessorCount=2', '-encoding', 'UTF-8',
                  '--release', '11']
        subprocess.run(common + ['-classpath', str(android), '-d', str(api_classes), str(API), str(WIDGET_API), str(RESOURCE_API), str(LAYOUT_API), str(XML_API), str(INFLATER_API)], check=True)
        api_jar = work / 'api.jar'
        write_zip(api_jar, {p.relative_to(api_classes).as_posix(): p.read_bytes() for p in api_classes.rglob('*.class')})
        subprocess.run(common + ['-classpath', os.pathsep.join(map(str, (android, api_jar))), '-d', str(classes)] +
                       list(map(str, [p for p in sources if p.suffix == '.java'] + [values])), check=True)
        java = javac.parent / 'java'
        subprocess.run([str(java), '-Xmx512m', '-XX:ActiveProcessorCount=2', '-cp', os.pathsep.join(map(str, compiler_jars)),
                        'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-jvm-target', '11', '-no-stdlib', '-no-reflect',
                        '-Xno-param-assertions', '-Xno-call-assertions', '-Xno-receiver-assertions',
                        '-classpath', os.pathsep.join(map(str, (android, api_jar, classes, stdlib, dependency_jar))), '-d', str(classes)] +
                       list(map(str, [p for p in sources if p.suffix == '.kt'] + adapters)), check=True)
        inspected = subprocess.check_output([str(javac.parent / 'javap'), '-c', '-p', '-classpath', str(classes),
                       'com.itsaky.androidide.inflater.drawable.IDrawableParser',
                       'com.itsaky.androidide.inflater.drawable.ShapeDrawableParser',
                       'com.itsaky.androidide.inflater.drawable.StateListParser',
                       'com.itsaky.androidide.inflater.drawable.LayerListParser',
                       'com.itsaky.androidide.inflater.drawable.InsetDrawableParser',
                       'com.itsaky.androidide.inflater.drawable.ClipDrawableParser',
                       'com.itsaky.androidide.inflater.drawable.ScaleDrawableParser'], text=True)
        runtime_calls = [line.strip() for line in inspected.splitlines() if re.search(r'(invoke|new|checkcast|getstatic).*kotlin/', line)]
        drawable_runtime_calls = [line for line in runtime_calls]
        if drawable_runtime_calls:
            (args.output / 'kotlin-inspection-failed.txt').write_text(inspected)
            raise ValueError('Unexpected Kotlin runtime code dependency: ' + repr(runtime_calls))
        subprocess.run(common + ['-classpath', os.pathsep.join(map(str, (android, api_jar, classes, stdlib, dependency_jar))), '-d', str(classes)] +
                       list(map(str, [p for p in adapters if p != values])), check=True)
        bytecode = work / 'renderer.jar'
        write_zip(bytecode, {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob('*.class')})
        env = dict(os.environ, JAVA_OPTS='-Xmx512m -XX:ActiveProcessorCount=2')
        if args.java_home: env['JAVA_HOME'] = str(args.java_home)
        subprocess.run([str(d8), '--release', '--min-api', '26', '--lib', str(android), '--classpath', str(api_jar), '--output', str(dex), str(bytecode), str(stdlib), str(dependency_jar)], env=env, check=True)
        if {p.name for p in dex.iterdir()} != {'classes.dex'}:
            raise ValueError('Expected one DEX file')
        manifest = ('Manifest-Version: 1.0\r\nTermux-Drawable-Protocol: 1\r\n' +
                    'AndroidIDE-Revision: ' + lock['revision'] + '\r\n\r\n').encode()
        assets = args.output / 'device-assets'; assets.mkdir(exist_ok=True)
        artifact = assets / 'designer-drawables.jar'
        write_zip(artifact, {'classes.dex': (dex / 'classes.dex').read_bytes(),
                             'META-INF/MANIFEST.MF': manifest,
                             'LICENSE.txt': (SOURCE / 'LICENSE').read_bytes(),
                             'NOTICE.txt': (SOURCE / 'NOTICE.txt').read_bytes(), **runtime_resources})
        sha = digest(artifact)
        name = f'designer-drawables-v{VERSION}-{sha[:12]}'
        pin = (f'schemaVersion=1\nversion={VERSION}\nprotocol=1\nsize={artifact.stat().st_size}\nsha256={sha}\n'
               f'url=https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/{name}.jar\n')
        (assets / 'component.properties').write_text(pin)
        delivery = args.output / 'delivery'; delivery.mkdir(exist_ok=True)
        shutil.copyfile(artifact, delivery / (name + '.jar'))
        (delivery / (name + '.properties')).write_text(pin)
        source_entries = {p.relative_to(ROOT).as_posix(): p.read_bytes() for p in SOURCE.rglob('*') if p.is_file()}
        for p in (API, WIDGET_API, RESOURCE_API, LAYOUT_API, XML_API, INFLATER_API, ADAPT_WIDGET, ADAPT_WIDGET.with_name("adapt-parser-plugin.py"), pathlib.Path(__file__).resolve()):
            source_entries[p.relative_to(ROOT).as_posix()] = p.read_bytes()
        source_zip = delivery / (name + '-sources.zip')
        write_zip(source_zip, source_entries)
        report = {'status': 'built-private-not-published', 'upstream_revision': lock['revision'],
                  'upstream_compiled_files': len(lock['files']), 'widget_resource_files': len(json.loads((SOURCE / 'widget-resource-lock.json').read_text())['files']), 'widget_resource_lock': json.loads((SOURCE / 'widget-resource-lock.json').read_text()), 'adapted_compilation_copies': changes,
                  'api_sha256': digest(API), 'widget_api_sha256': digest(WIDGET_API), 'resource_api_sha256': digest(RESOURCE_API), 'layout_api_sha256': digest(LAYOUT_API), 'artifact': str(artifact.resolve()), 'bytes': artifact.stat().st_size,
                  'sha256': sha, 'host_runtime_dependency': False, 'host_payload_embedded': False,
                  'source_zip': str(source_zip.resolve()), 'source_zip_bytes': source_zip.stat().st_size,
                  'source_zip_sha256': digest(source_zip),
                  'kotlin_compiler': kotlin_lock['compiler'], 'drawable_kotlin_runtime_code_references': runtime_calls,
                  'kotlin_runtime_bundled': True, 'widget_adapter_sources': sum('/internal/adapters/' in name for name in lock['files']), 'widget_runtime_sources': sum('/inflater/' in name and not any(part in name for part in ['/adapters/', '/drawable/', '/vectormaster/']) for name in lock['files']),
                  'resource_dependency_classes': len(dependencies), 'resource_dependency_sources': len(resource_lock['sources']),
                  'resource_remote_input_pins': resource_lock['inputs'], 'resource_dependency_compiled_locally': False, 'generated_source_newlines': 'LF',
                  'java': subprocess.check_output([str(javac), '-version'], text=True).strip(),
                  'sdk_platform': 34, 'build_tools': '34.0.0'}
        (args.output / 'build.json').write_text(json.dumps(report, indent=2) + '\n')
        print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
