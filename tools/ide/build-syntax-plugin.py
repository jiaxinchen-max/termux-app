#!/usr/bin/env python3
"""SDK/D8 assembly of pinned AndroidIDE Tree-sitter, outside the host APK."""
import argparse
import hashlib
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
SOURCE = ROOT / 'third-party/androidide-treesitter'
API = ROOT / 'termux-ui/src/main/java/com/termux/ide/plugin/api/SyntaxPlugin.java'
THEMED_API = API.with_name('ThemedSyntaxPlugin.java')
NEWLINE_API = API.with_name('NewlineSyntaxPlugin.java')
INDENT_API = API.with_name('IndentSyntaxPlugin.java')
INCREMENTAL_API = API.with_name('IncrementalSyntaxPlugin.java')


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def write_zip(path, entries):
    with zipfile.ZipFile(path, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name, data in sorted(entries.items()):
            info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100444 << 16
            archive.writestr(info, data)


def adapt_indent_query(name, text):
    # Move the pinned token-level captures onto their grammar scopes for the shared provider.
    if name.endswith('/json/indents.scm'):
        return replace_once(text, '''(object
  "{" @indent
  "}" @outdent)

(array
  "[" @indent
  "]" @outdent)''', '''[(object) (array)] @indent.begin
["}" "]"] @indent.branch @indent.end
(ERROR ["{" "["] @indent.begin)
(ERROR) @indent.auto''')
    if name.endswith('/xml/indents.scm'):
        return '''; Adapted from the pinned AndroidIDE XML indents query.
[(xml_decl) (empty_element) (tag_start) (end_tag_element)] @indent.begin
(xml_decl "?>" @indent.branch @indent.end)
(empty_element ">" @indent.branch @indent.end)
(tag_end) @indent.branch
(tag_end ">" @indent.end)
[(comment) (cdata_sect) (char_data)] @indent.auto
'''
    return text


def adapt(name, text):
    if name.endswith('/TreeSitterIndentProvider.kt') or name.endswith('/contentExt.kt'):
        text = text.replace('import androidx.core.text.trimmedLength\n', '')
        text = text.replace('content.getLine(line).trimmedLength()', 'android.text.TextUtils.getTrimmedLength(content.getLine(line))')
        text = text.replace('import io.github.rosemoe.sora.text.Content\n', 'import com.termux.ide.treesitter.IndentText\n')
        text = re.sub(r'\bContent\b', 'IndentText', text)
        text = text.replace('fun IndentText.', 'internal fun IndentText.')
    if name.endswith('/TreeSitterIndentProvider.kt'):
        text = text.replace('class TreeSitterIndentProvider(', 'internal class TreeSitterIndentProvider(')
        text = text.replace('import io.github.rosemoe.sora.editor.ts.TsAnalyzeWorker\n', '')
        text = text.replace('import com.itsaky.androidide.utils.IntPair', 'import io.github.rosemoe.sora.util.IntPair')
        text = replace_once(text, '''  private val languageSpec: TreeSitterLanguageSpec,
  private val analyzer: TsAnalyzeWorker,
  private val indentSize: Int''', '''  private val query: TSQuery?,
  private val snapshotTree: TSTree,
  private val indentSize: Int,
  private val deadline: Long,
  private val queryRange: IntRange?''')
        start = text.index('    val document = analyzer.document')
        end = text.index('\n  private fun computeIndents(', start)
        text = text[:start] + '''    return computeIndents(snapshotTree, content, positions, defaultIndents)
  }

  private var workUnits = 0
  private fun checkBudget() {
    check(++workUnits <= 20_000 && System.nanoTime() <= deadline && !Thread.currentThread().isInterrupted) { "Indent budget exceeded" }
  }
''' + text[end:]
        text = text.replace('languageSpec.indentsQuery', 'query')
        text = text.replace('getIndents(query, cursor)', 'getIndents(indentsQuery, cursor)')
        text = text.replace('LoggerFactory.getLogger(TreeSitterIndentProvider::class.java)', 'com.termux.ide.treesitter.QuietLog')
        text = text.replace('      cursor.addPredicateHandler(SetDirectiveHandler())', '      checkBudget()\n      cursor.matchLimit = 4096\n      cursor.addPredicateHandler(SetDirectiveHandler())')
        text = replace_once(text, '      cursor.exec(indentsQuery, tree.rootNode)',
                            '      queryRange?.let { cursor.setByteRange(it.first, it.last + 1) }\n      cursor.exec(indentsQuery, tree.rootNode)')
        text = text.replace('      val indents = getIndents(indentsQuery, cursor)', '      val indents = getIndents(indentsQuery, cursor)\n      if (cursor.didExceedMatchLimit()) return@use defaultIndents')
        text = text.replace('while (match != null) {', 'while (match != null) {\n      checkBudget()')
        text = text.replace('while (node != null && node.canAccess()) {', 'while (node != null && node.canAccess()) {\n      checkBudget()')
        text = text.replace('for (i in 0 until node.childCount) {', 'for (i in 0 until node.childCount) {\n      checkBudget()')
        text = replace_once(text, 'val indentBytes = TextUtils.countLeadingSpaceCount(prevline, indentSize) shl 1', '''val indentBytes = TextUtils.countLeadingSpacesAndTabs(prevline).let {
        (IntPair.getFirst(it) + IntPair.getSecond(it)) shl 1
      }''')
        text = text.replace('(indentBytes + prevline.length shl 1) - 2', 'indentBytes + (prevline.length shl 1) - 2')
        # The original Lua algorithm tests the boolean value, not key membership.
        # A false marker must not hide a later indent.begin ancestor on the same row.
        text = text.replace('processedLines.containsKey(srow)', '(processedLines[srow] == true)')
        text = text.replace('processedLines.getOrDefault(srow, isProcessed)', '(processedLines[srow] == true || isProcessed)')
    if name.endswith('/TSBracketsHandler.kt') or name.endswith('/TSCStyleBracketsHandler.kt'):
        text = text.replace('import com.itsaky.androidide.editor.language.treesitter.TreeSitterLanguage\n', '')
        text = text.replace('private val language: TreeSitterLanguage', 'private val useTabs: () -> Boolean')
        text = text.replace('language: TreeSitterLanguage', 'useTabs: () -> Boolean')
        text = text.replace('TSBracketsHandler(language)', 'TSBracketsHandler(useTabs)')
        text = text.replace('language.useTab()', 'useTabs()')
        if name.endswith('/TSBracketsHandler.kt'):
            # Preserve the edited line's separator (or the preceding line on EOF).
            text = text.replace('    val count = TextUtils.countLeadingSpaceCount', '''    val separator = text.getLine(position.line).lineSeparator.content.ifEmpty {
      if (position.line > 0) text.getLine(position.line - 1).lineSeparator.content.ifEmpty { "\\n" } else "\\n"
    }
    val count = TextUtils.countLeadingSpaceCount''')
            text = text.replace('StringBuilder("\\n")', 'StringBuilder(separator)')
            text = text.replace('.append("\\n")', '.append(separator)')
            text = text.replace('txt.length + 1', 'txt.length + separator.length')
    text = text.replace('import com.google.gson.stream.JsonReader', 'import android.util.JsonReader')
    text = text.replace('import com.google.gson.stream.JsonToken.', 'import android.util.JsonToken.')
    text = text.replace('import com.google.gson.JsonParseException', 'import java.lang.IllegalArgumentException as JsonParseException')
    if name.endswith('/IDEColorScheme.kt'):
        text = text[:text.index('package ')] + '''package com.itsaky.androidide.editor.schemes
import java.util.TreeSet
import androidx.collection.MutableIntIntMap
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
// Snapshot adapter for original model/parser; IDs never collide with Sora's built-ins.
class IDEColorScheme {
  internal val colorIds = MutableIntIntMap()
  var definitions: Map<String, Int> = emptyMap()
  internal fun putColor(color: Int): Int {
    require(colorIds.size < 2048) { "Too many language colors" }
    val id = 1024 + colorIds.size
    colorIds[id] = color
    return id
  }
}
''' + text[text.index('class LanguageScheme {'):]
    if name.endswith('/parser/common.kt'):
        start = text.index('fun IDEColorScheme.parseColorValue(')
        end = text.index('\nfun IDEColorScheme.parseDefinitions(', start)
        style = text.index('fun IDEColorScheme.parseStyleDef(')
        text = text[:text.index('package ')] + '''package com.itsaky.androidide.editor.schemes.internal.parser
import android.util.JsonReader
import com.itsaky.androidide.editor.schemes.IDEColorScheme
import com.itsaky.androidide.editor.schemes.StyleDef
import com.itsaky.androidide.utils.parseHexColor
''' + text[start:end] + '\n' + text[style:]
    if name.endswith('/TreeSitterSpanFactory.kt'):
        # Host minSdk desugars static interface helpers; use the stable concrete factory ABI.
        text = text.replace('Span.obtain(', 'SpanFactory.obtain(')
        text = text.replace('private val log = LoggerFactory.getLogger(TreeSitterSpanFactory::class.java)',
                            'private val log = com.termux.ide.treesitter.QuietLog')
    if name.endswith('/ColorUtil.kt'):
        text = text.replace('  var str = hexColor', '''  require(hexColor.matches(Regex("#?(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})"))) { "Invalid HEX color" }
  var str = hexColor''')
    # Use the binding's original DefaultObjectFactory instead of AndroidIDE's global pool.
    # Every native owner is scoped to one worker snapshot and closed before publication.
    text = re.sub(r'^import com\.itsaky\.androidide\.treesitter\.api\.TreeSitter(?:Node|QueryCapture|QueryMatch)\n', '', text, flags=re.M)
    text = text.replace('import org.slf4j.LoggerFactory\n', '')
    text = text.replace('internal val log = LoggerFactory.getLogger("TsUtilsKt")',
                        'internal val log = com.termux.ide.treesitter.QuietLog')
    text = re.sub(r'^\s*\((?:capture|match|rootNode) as\? TreeSitter\w+\?\)\?\.recycle\(\)\n', '\n', text, flags=re.M)
    text = text.replace('''          (capture as? TreeSitterQueryCapture?)?.apply {
            if (!isRecycled) {
              recycle()
            }
          }''', '')
    text = text.replace('''  if (recycleNodeAfterUse && node is TreeSitterNode && !node.isRecycled) {
    node.recycle()
  }''', '')
    if name.endswith('tsUtils.kt'):
        text = text.replace('  while (matchCondition(match) && whileTrue(match)) {', '''  var matchBudget = 200_000
  while (matchCondition(match) && whileTrue(match)) {
    com.termux.ide.treesitter.checkCancelled()
    require(--matchBudget >= 0) { "Syntax query match budget exceeded" }''')
    if name.endswith('TsScopedVariables.kt'):
        text = text.replace('while (startIndex >= scopeStack.peek().endIndex)',
                            'while (scopeStack.size > 1 && startIndex >= scopeStack.peek().endIndex)')
    if name.endswith('LineSpansGenerator.kt'):
        # Local queries describe metadata, not fallback-colored source ranges. In a
        # custom palette with no local.* rules, scope captures must still not mask code.
        text = text.replace('captures.addAll(match.captures)', '''captures.addAll(match.captures.filter { capture ->
            match.patternIndex >= languageSpec.highlightPatternOffset || capture.index in languageSpec.localsReferenceIndices
          })''')
        # Resolve local references first, then let later, more specific captures win ties.
        text = text.replace('captures.sortBy { it.node.startByte }', '''captures.sortWith(compareBy<TSQueryCapture> { it.node.startByte }
        .thenBy { if (it.index in languageSpec.localsReferenceIndices) 0 else 1 }
        .thenByDescending { it.index })''')
        # This grammar hides '?' as _quest. The original nullable_type capture spans
        # the complete type; restrict its punctuation range using the parsed node's suffix.
        text = text.replace('''      captures.sortWith(compareBy<TSQueryCapture> { it.node.startByte }''', '''      val starts = captures.associateWith { capture ->
        val node = capture.node
        var start = node.startByte
        if (languageSpec.tsQuery.getCaptureNameForId(capture.index) == "punctuation.special"
          && node.type == "nullable_type") {
          var suffix = node.endByte / 2
          val end = suffix
          while (suffix > node.startByte / 2 && content[suffix - 1] == '?') suffix--
          if (suffix < end) start = suffix * 2
        }
        start
      }
      captures.sortWith(compareBy<TSQueryCapture> { starts.getValue(it) }''')
        text = text.replace('val startByte = capture.node.startByte', 'val startByte = starts.getValue(capture)')
        # Upstream compares a line-relative column to an absolute document index.
        text = text.replace('(endByte / 2 - startIndex).coerceAtMost(endIndex)',
                            '(endByte / 2 - startIndex).coerceIn(start, endIndex - startIndex)')
        text = text.replace('if (lastIndex != endIndex)', 'if (lastIndex != endIndex - startIndex)')
    if name.endswith('AnyOfPredicate.kt'):
        text = text.replace('steps.size > 4', 'steps.size >= 4')
        text = text.replace('it.subList(2, it.lastIndex - 1)', 'it.subList(2, it.lastIndex)')
        text = text.replace('predicateSteps.subList(2, predicateSteps.lastIndex - 1)',
                            'predicateSteps.subList(2, predicateSteps.lastIndex)')
    if name.endswith('EqualPredicate.kt'):
        # Both operands must be collections; the original compared List<String> with String.
        text = text.replace('''          it.content
''', '''          listOf(it.content)
''')
    return text


def replace_once(text, before, after):
    if text.count(before) != 1:
        raise ValueError('Indent adaptation no longer matches: ' + before)
    return text.replace(before, after)


def extract_blocks(text):
    start = text.index('  private fun updateCodeBlocks() {')
    body = text[start: text.index('\n}\n', start)]
    body = body.replace('  private fun updateCodeBlocks() {',
        'internal fun snapshotBlocks(languageSpec: TsLanguageSpec, tree: TSTree, text: UTF16String, content: Content): MutableList<CodeBlock> {')
    body = body.replace('      return\n', '      return mutableListOf()\n')
    body = body.replace('!isDestroyed', '!Thread.currentThread().isInterrupted')
    body = body.replace('val block = ObjectAllocator.obtainBlockLine()', 'val block = CodeBlock()')
    body = body.replace('val start = node.startPoint', 'val start = content.indexer.getCharPosition(node.startByte / 2)')
    body = body.replace('node.startPoint\n          } else {\n            node.endPoint',
                        'content.indexer.getCharPosition(node.startByte / 2)\n          } else {\n            content.indexer.getCharPosition(node.endByte / 2)')
    for name in ('start', 'end'):
        body = body.replace(f'{name}.row', f'{name}.line').replace(f'{name}.column / 2', f'{name}.column')
    body = body.replace('''          (capture as? TreeSitterQueryCapture?)?.recycle()''', '')
    body = body.replace('''    styles.blocks = distinct
    styles.finishBuilding()''', '''    checkCancelled()
    return distinct''')
    notice = text[:text.index('package ')]
    return notice + '''package com.termux.ide.treesitter
import com.itsaky.androidide.treesitter.*
import com.itsaky.androidide.treesitter.api.safeExecQueryCursor
import com.itsaky.androidide.treesitter.string.UTF16String
import io.github.rosemoe.sora.editor.ts.TsLanguageSpec
import io.github.rosemoe.sora.lang.styling.CodeBlock
import io.github.rosemoe.sora.text.Content
''' + body + '\n'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--sdk', type=pathlib.Path, default=pathlib.Path.home() / 'Library/Android/sdk')
    parser.add_argument('--android-jar', type=pathlib.Path, help='Android API jar for component compilation')
    parser.add_argument('--java-home', type=pathlib.Path, required=True)
    parser.add_argument('--output', type=pathlib.Path, default=ROOT / 'build/ide-plugins/treesitter-v5')
    parser.add_argument('--version', type=int, default=5)
    parser.add_argument('--sora-jar', type=pathlib.Path, default=ROOT / 'third-party/sora-editor/build/intermediates/compile_library_classes_jar/debug/bundleLibCompileToJarDebug/classes.jar')
    parser.add_argument('--gradle-cache', type=pathlib.Path, default=pathlib.Path.home() / '.gradle/caches/modules-2/files-2.1')
    stages = parser.add_mutually_exclusive_group()
    stages.add_argument('--compile-only', action='store_true', help='Emit JVM bytecode for packaging with the Android SDK')
    stages.add_argument('--compiled-input', type=pathlib.Path, help='Package an existing compiler output with D8')
    args = parser.parse_args()
    lock = json.loads((SOURCE / 'upstream-lock.json').read_text())
    inventory = {p.relative_to(SOURCE / 'upstream').as_posix() for p in (SOURCE / 'upstream').rglob('*') if p.is_file()}
    if inventory != set(lock['files']):
        raise ValueError('Tree-sitter source inventory changed')
    for name, expected in lock['files'].items():
        if sha(SOURCE / 'upstream' / name) != expected:
            raise ValueError('Tree-sitter source hash mismatch: ' + name)
    for name, item in lock['dependencies'].items():
        if sha(SOURCE / 'dependencies' / name) != item['sha256']:
            raise ValueError('Tree-sitter AAR hash mismatch: ' + name)
    native_inventory = {p.relative_to(SOURCE / 'native-source').as_posix() for p in (SOURCE / 'native-source').rglob('*') if p.is_file()}
    if native_inventory != set(lock['native_source_files']): raise ValueError('Native source inventory changed')
    for name, expected in lock['native_source_files'].items():
        if sha(SOURCE / 'native-source' / name) != expected: raise ValueError('Native source hash mismatch: ' + name)
    kotlin = json.loads((SOURCE / 'kotlin-compiler-lock.json').read_text())
    compiler = []
    for item in kotlin['artifacts']:
        matches = list((args.gradle_cache / item['group'] / item['name'] / item['version']).glob('*/' + item['name'] + '-' + item['version'] + '.jar'))
        if len(matches) != 1 or sha(matches[0]) != item['sha256']:
            raise ValueError('Missing or changed Kotlin tool: ' + item['name'])
        compiler += matches
    stdlib = next(p for p in compiler if p.name.startswith('kotlin-stdlib-'))
    collection = list((args.gradle_cache / 'androidx.collection/collection-jvm/1.4.0').glob('*/*.jar'))
    if len(collection) != 1 or sha(collection[0]) != lock['collection_sha256']:
        raise ValueError('Missing or changed shared collection ABI')
    if sha(args.sora_jar) != lock['shared_sora_jar_sha256']:
        raise ValueError('Shared Sora ABI jar changed')
    android = args.android_jar or args.sdk / 'platforms/android-34/android.jar'
    d8 = args.sdk / 'build-tools/34.0.0/d8'
    source_entries = {p.relative_to(ROOT).as_posix(): p.read_bytes() for p in SOURCE.rglob('*') if p.is_file()}
    for p in [API, THEMED_API, NEWLINE_API, INDENT_API, INCREMENTAL_API, pathlib.Path(__file__).resolve()]:
        source_entries[p.relative_to(ROOT).as_posix()] = p.read_bytes()
    source_hashes = {name: hashlib.sha256(data).hexdigest() for name, data in source_entries.items()}
    compiler_inputs = json.dumps({
        'version': args.version,
        'android_sha256': sha(android),
        'source_sha256': hashlib.sha256(json.dumps(source_hashes, sort_keys=True).encode()).hexdigest(),
    }, sort_keys=True).encode()
    args.output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='sdk-syntax-', dir=args.output) as temporary:
        work = pathlib.Path(temporary)
        generated = work / 'source'; generated.mkdir()
        classes = work / 'classes'; classes.mkdir()
        apiclasses = work / 'api'; apiclasses.mkdir()
        dex = work / 'dex'; dex.mkdir()
        changes, native, bindings, queries = {}, {}, {}, {}
        nvim = SOURCE / 'queries/nvim-treesitter'
        folds = nvim / 'kotlin-folds.scm'
        fold_license = nvim / 'LICENSE'
        fold_lock = lock['nvim_kotlin_folds']
        if sha(folds) != fold_lock['sha256'] or sha(fold_license) != fold_lock['license_sha256']:
            raise ValueError('Kotlin folding query or license changed')
        queries['queries/kt/blocks.scm'] = replace_once(folds.read_text(), '@fold', '@scope').encode()
        queries['queries/kt/indents.scm'] = (SOURCE / 'queries/kotlin-indents.scm').read_bytes()
        core_lock = lock['shared_androidx_core']
        core = list((args.gradle_cache / 'androidx.core/core' / core_lock['version']).glob('*/*.aar'))
        if len(core) != 1 or sha(core[0]) != core_lock['aar_sha256']: raise ValueError('Shared AndroidX core ABI changed')
        with zipfile.ZipFile(core[0]) as archive:
            core_jar = work / 'shared-core.jar'; core_jar.write_bytes(archive.read('classes.jar'))
        for name in lock['dependencies']:
            with zipfile.ZipFile(SOURCE / 'dependencies' / name) as archive:
                jar = work / (name + '.jar'); jar.write_bytes(archive.read('classes.jar')); bindings[name] = jar
                for entry in archive.namelist():
                    if entry.startswith('jni/') and entry.endswith('.so'):
                        native['lib/' + entry[4:]] = archive.read(entry)
        sources = []
        for name in lock['files']:
            original = (SOURCE / 'upstream' / name).read_text()
            if name.endswith('.json'):
                queries['schemes/' + pathlib.Path(name).name] = original.encode(); continue
            if name.endswith('.scm'):
                adapted = adapt_indent_query(name, original)
                queries['queries/' + name.split('/treesitter/', 1)[1]] = adapted.encode()
                if adapted != original: changes[name] = hashlib.sha256(adapted.encode()).hexdigest()
                continue
            if name.endswith('TsAnalyzeWorker.kt'):
                messages = generated / 'original-messages/OriginalTextMessages.kt'
                messages.parent.mkdir(parents=True, exist_ok=True)
                messages.write_text(original[:original.index('package ')] + 'package io.github.rosemoe.sora.editor.ts\nimport com.itsaky.androidide.treesitter.TSInputEdit\n' + original[original.index('internal interface Message<'):])
                sources.append(messages)
                text = extract_blocks(original)
            else:
                text = adapt(name, original)
            target = generated / name; target.parent.mkdir(parents=True, exist_ok=True); target.write_text(text)
            sources.append(target)
            if text != original: changes[name] = sha(target)
        sources += sorted((SOURCE / 'src').rglob('*.kt'))
        api = work / 'api.jar'
        program = work / 'syntax.jar'
        if args.compiled_input:
            with zipfile.ZipFile(args.compiled_input) as compiled:
                if sorted(compiled.namelist()) != ['api.jar', 'inputs.json', 'syntax.jar']:
                    raise ValueError('Unexpected compiled archive entries')
                if compiled.read('inputs.json') != compiler_inputs:
                    raise ValueError('Compiled bytecode does not match the source or Android API inputs')
                api.write_bytes(compiled.read('api.jar'))
                program.write_bytes(compiled.read('syntax.jar'))
        else:
            javac = args.java_home / 'bin/javac'
            java = args.java_home / 'bin/java'
            subprocess.run([str(javac), '-J-Xmx512m', '--release', '11', '-cp', os.pathsep.join(map(str, [android, args.sora_jar])),
                            '-d', str(apiclasses), str(API), str(THEMED_API), str(NEWLINE_API), str(INDENT_API), str(INCREMENTAL_API)], check=True)
            write_zip(api, {p.relative_to(apiclasses).as_posix(): p.read_bytes() for p in apiclasses.rglob('*.class')})
            cp = [android, api, args.sora_jar, stdlib, collection[0], core_jar] + list(bindings.values())
            subprocess.run([str(java), '-Xmx512m', '-XX:ActiveProcessorCount=2', '-cp', os.pathsep.join(map(str, compiler)),
                            'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-jvm-target', '11', '-no-stdlib', '-no-reflect',
                            '-classpath', os.pathsep.join(map(str, cp)), '-d', str(classes)] + list(map(str, sources)), check=True)
            write_zip(program, {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob('*.class')})
        if args.compile_only:
            compiled_path = args.output / 'compiled.zip'
            write_zip(compiled_path, {'api.jar': api.read_bytes(), 'syntax.jar': program.read_bytes(), 'inputs.json': compiler_inputs})
            print(json.dumps({'compiled': str(compiled_path.resolve()), 'sha256': sha(compiled_path)}))
            return
        command = [str(d8), '--release', '--min-api', '26', '--lib', str(android), '--output', str(dex)]
        for p in [api, args.sora_jar, stdlib, collection[0], core_jar]: command += ['--classpath', str(p)]
        subprocess.run(command + [str(program)] + list(map(str, bindings.values())),
                       env=dict(os.environ, JAVA_HOME=str(args.java_home), JAVA_OPTS='-Xmx512m -XX:ActiveProcessorCount=2'), check=True)
        if {p.name for p in dex.iterdir()} != {'classes.dex'}: raise ValueError('Expected single DEX')
        entries = dict(native, **queries)
        entries['licenses/nvim-treesitter.txt'] = fold_license.read_bytes()
        for license in (SOURCE / 'native-source').glob('*/LICENSE'):
            entries['licenses/' + license.parent.name + '.txt'] = license.read_bytes()
        entries.update({'classes.dex': (dex / 'classes.dex').read_bytes(),
                        'META-INF/MANIFEST.MF': b'Manifest-Version: 1.0\r\nTermux-Syntax-Protocol: 1\r\n\r\n',
                        'LICENSE.txt': (SOURCE / 'LICENSE-GPL-3.0.txt').read_bytes(),
                        'LICENSE-LGPL-2.1.txt': (SOURCE / 'LICENSE-LGPL-2.1.txt').read_bytes(),
                        'NOTICE.txt': (SOURCE / 'NOTICE.txt').read_bytes()})
        assets = args.output / 'device-assets'; assets.mkdir(exist_ok=True)
        artifact = assets / 'treesitter.jar'; write_zip(artifact, entries)
        name = 'treesitter-v' + str(args.version) + '-' + sha(artifact)[:12]
        pin = 'schemaVersion=1\nversion=' + str(args.version) + '\nprotocol=1\nsize=' + str(artifact.stat().st_size) + '\nsha256=' + sha(artifact) + '\nurl=https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/' + name + '.jar\n'
        (assets / 'syntax.properties').write_text(pin)
        delivery = args.output / 'delivery'; delivery.mkdir(exist_ok=True)
        shutil.copyfile(artifact, delivery / (name + '.jar')); (delivery / (name + '.properties')).write_text(pin)
        source_zip = delivery / (name + '-sources.zip');write_zip(source_zip, source_entries)
        report = {'status': 'built-not-published', 'bytes': artifact.stat().st_size, 'sha256': sha(artifact),
                  'artifact': str(artifact.resolve()), 'source_zip': str(source_zip.resolve()),
                  'source_bytes': source_zip.stat().st_size, 'source_sha256': sha(source_zip),
                  'compiled_upstream_files': len(sources) - len(list((SOURCE / 'src').rglob('*.kt'))),
                  'compiled_input_sha256': sha(args.compiled_input) if args.compiled_input else None,
                  'adaptations': changes, 'native_inputs': lock['dependencies'],
                  'native_libraries_rebuilt': False, 'host_embedded': False,
                  'shared_sora_sha256': sha(args.sora_jar), 'shared_kotlin_version': '1.9.24',
                  'native_libraries': {n: hashlib.sha256(v).hexdigest() for n,v in native.items()}}
        (args.output / 'build.json').write_text(json.dumps(report, indent=2) + '\n');print(json.dumps(report, indent=2))


if __name__ == '__main__': main()
