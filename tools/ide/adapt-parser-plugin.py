"""Instance-scoped SDK compilation copies of the pinned AndroidIDE parser helpers."""
import re


def functions(text, name):
    pattern = re.compile(r'^(?:internal )?(?:inline )?fun (?:<[^\n]+?>\s+)?' + (r'\(\(Value\?\) -> T\?\)\.' if name == 'arrayResolver' else '') + re.escape(name) + r'\(', re.M)
    result = []
    for match in pattern.finditer(text):
        start = match.start()
        while start and text[text.rfind('\n', 0, start - 1) + 1:start].startswith('@'):
            start = text.rfind('\n', 0, start - 1) + 1
        begin = text.index('{', match.end()); at = begin; depth = 0; quote = None
        while at < len(text):
            c = text[at]
            if quote:
                if c == '\\': at += 2; continue
                if c == quote: quote = None
            elif text.startswith('//', at):
                at = text.find('\n', at)
                if at < 0: raise ValueError('Unterminated function comment')
                continue
            elif text.startswith('/*', at):
                at = text.index('*/', at) + 2; continue
            elif c in ('"', "'"): quote = c
            elif c == '{': depth += 1
            elif c == '}':
                depth -= 1
                if depth == 0:
                    result.append(text[start:at + 1] + '\n'); break
            at += 1
        else: raise ValueError('Unterminated original parser function: ' + name)
    if not result: raise ValueError('Missing original parser function: ' + name)
    return result


def adapt_parser(name, text):
    if name.endswith('/AbstractParser.kt'):
        text = text.replace('abstract class AbstractParser {', 'abstract class AbstractParser {\n  protected val parserRuntime = com.itsaky.androidide.inflater.internal.utils.BasicParserRuntime()')
        text = text.replace('return com.itsaky.androidide.inflater.internal.utils.', 'return parserRuntime.')
        text = text.replace('def: Drawable = unknownDrawable()\n  ): Drawable {', 'def: Drawable = unknownDrawable()\n  ): Drawable? {')
        text = text.replace('  ): ColorStateList {', '  ): ColorStateList? {')
        text = text.replace('    return parseDimensionF(context = context, value = value, def = def.toFloat()).toInt()', '''    val dimension = parseDimensionF(context = context, value = value, def = def.toFloat())
    val pixels = kotlin.math.round(dimension).toInt()
    return if (pixels != 0) pixels else if (dimension > 0f) 1 else if (dimension < 0f) -1 else 0''')
        # Keep the established XML pixel-size rounding (Math.round, not banker's rounding).
        text = text.replace('kotlin.math.round(dimension).toInt()', 'java.lang.Math.round(dimension)')
        return text
    if name.endswith('/lookup.kt'):
        head = text[:text.index('import com.android.SdkConstants')]
        start = text.index('internal data class LookupResult('); end = text.index('\n}\n', text.index('internal fun lookupUnqualifedResource'))
        data = text[start:text.index('internal fun lookupUnqualifedResource')]
        body = text[text.index('internal fun lookupUnqualifedResource'):]
        body = body.replace('SdkConstants.ANDROID_PKG', '"android"').replace('log.warn(', 'ParserLog.warn(')
        body = body.replace('return entry?.findValue(ConfigDescription())?.value as? AttributeResource', 'return entry?.let { module.select(it) } as? AttributeResource')
        return head + '''import com.android.aaptcompiler.*
import com.itsaky.androidide.xml.res.*
import com.termux.ide.designer.widgets.SelectedValuesModule

''' + data + 'abstract class BasicParseLookup {\n  protected abstract val module: SelectedValuesModule\n' + body + '\n}\n'
    if not name.endswith('/basicParseUtils.kt'): return None
    header = text[:text.index('private val log =')]
    for line in ['import androidx.core.text.isDigitsOnly', 'import com.android.SdkConstants.EXT_XML', 'import com.android.aaptcompiler.android.stringToFloat', 'import com.android.aaptcompiler.tryParseBool', 'import com.android.aaptcompiler.tryParseFlagSymbol', 'import com.android.aaptcompiler.tryParseInt', 'import com.android.aaptcompiler.tryParseReference', 'import com.itsaky.androidide.inflater.drawable.DrawableParserFactory', 'import com.itsaky.androidide.inflater.utils.module', 'import org.slf4j.LoggerFactory']:
        header = header.replace(line + '\n', '')
    header += '''import com.termux.ide.designer.widgets.SdkReferences.tryParseReference
import com.termux.ide.designer.widgets.SdkReferences.tryParseInt
import com.termux.ide.designer.widgets.SdkReferences.tryParseBool
import com.termux.ide.designer.widgets.SdkReferences.tryParseFlagSymbol
import com.termux.ide.designer.widgets.SdkReferences.stringToFloat
import com.termux.ide.designer.widgets.SelectedValuesModule
import com.termux.ide.plugin.api.WidgetPlugin

internal object ParserLog { fun warn(vararg ignored: Any?) {} }
private val log = ParserLog

'''
    resolvers = text[text.index('private const val DEFAULT_STRING_VALUE'):text.index('inline fun <reified T> ((Value?)')]
    pure = ''.join(functions(text, n)[0] for n in ['parseResourceReference', 'parseDate', 'unknownDrawable', 'newColorDrawable', 'parseHexColor', 'defaultGravity'])
    pure = pure.replace('value.isDigitsOnly()', 'android.text.TextUtils.isDigitsOnly(value)')
    names = ['arrayResolver', 'parseString', 'parseStringArray', 'parseIntegerArray', 'parseArray', 'parseInteger', 'parseBoolean', 'parseColorDrawable', 'parseColor', 'parseColorStateList', 'parseDimension', 'parseFloat', 'parseLong', 'parseGravity', 'parseFlag', 'parseReference', 'resolveUnqualifiedResourceReference', 'resolveQualifiedResourceReference', 'resolveResourceReference']
    body = '\n'.join(fn for n in names for fn in functions(text, n))
    body = body.replace('com.android.aaptcompiler.tryParseInt(', 'tryParseInt(').replace('com.android.aaptcompiler.tryParseBool(', 'tryParseBool(').replace('com.android.aaptcompiler.tryParseFlagSymbol(', 'tryParseFlagSymbol(')
    body = body.replace('inline fun <reified T>', 'private inline fun <reified T>')
    body = body.replace('Array(value.elements.size) { invoke(value.elements[it]) ?: return null }', '''Array(value.elements.size.also { require(it <= 128) { "Array item limit" } }) {
      val item = value.elements[it]
      val resolved = if (item is Reference) module.resolveReference(item) else item
      val result = invoke(resolved) ?: throw IllegalArgumentException("Unresolved array item")
      if (result is String) require(result.length <= 4096) { "Array text limit" }
      result
    }''')
    body = body.replace('resolver = resolver::arrayResolver', 'resolver = { raw -> resolver.arrayResolver(raw) }')
    body = body.replace("  if (value[0] == '@') {\n    return parseReference(\n      value = value,\n      expectedType = STRING,", "  if (value[0] == '@' && !literalInput()) {\n    return parseReference(\n      value = value,\n      expectedType = STRING,")
    body = body.replace('    return DEFAULT_STRING_VALUE', '    return value')
    body = body.replace('  return parseArray(value = value, def = def, resolver = stringResolver)', '''  if (value.isNotEmpty() && module.getAllResourceTables().isEmpty()) return values.stringArray(value)
  return parseArray(value = value, def = def, resolver = stringResolver)''')
    body = body.replace('  if (value[0] == \'@\') {\n    return parseReference(\n      value = value,\n      expectedType = ARRAY,', '  if (value[0] == \'@\') {\n    require(module.rawReference(value) is ArrayResource) { \"Missing selected array\" }\n    return parseReference(\n      value = value,\n      expectedType = ARRAY,')
    body = body.replace('  if (value.isDigitsOnly()) {\n    tryParseInt(value)', '  run {\n    tryParseInt(value)')
    body = body.replace('value.toFloat()', 'scalarLiteral(value).toFloat()').replace('value.toLong()', 'scalarLiteral(value).toLong()')
    body = body.replace('  val displayMetrics = context.resources.displayMetrics', '''  if (value == "0") return 0f
  if (!values.nativeLiterals() && value[0] != '@' && value !in setOf("wrap_content", "match_parent", "fill_parent")) return values.dimension(value)
  val displayMetrics = context.resources.displayMetrics''')
    body = body.replace('if (c.isDigit()) {', 'if (c.isDigit() || c in "+-.") {')
    body = body.replace('val attr = findAttributeResource("android", ATTR, "gravity") ?: return defaultGravity()', 'val attr = findAttributeResource("android", ATTR, "gravity") ?: return values.gravity(scalarLiteral(value))')
    body = body.replace('  return ColorStateList.valueOf(parseColor(context, value, def = def.defaultColor))', '  if (scalarLiteral(value) == "@null") return null\n  return ColorStateList.valueOf(parseColor(context, value, def = def.defaultColor))')
    body = body.replace('): ColorStateList {', '): ColorStateList? {')
    body = body.replace('  val value = entry.findValue(ConfigDescription())!!.value', '  val value = module.select(entry) ?: return def')
    before = '''    return resolveResourceReference(
      table = table,
      type = type,
      pck = pck.name,
      name = value.name.entry!!,
      def = def,
      resolver = resolver
    )'''
    assert before in body
    body = body.replace(before, '    return resolver(module.resolveReference(value,pck.name)) ?: def')
    bridge = '''
  var values: WidgetPlugin.Values = com.termux.ide.designer.widgets.PreviewModelTree.NO_VALUES
  override val module = SelectedValuesModule { values.snapshot() }
  fun literalInput(): Boolean = (values as? WidgetPlugin.LiteralInput)?.literalInput() == true
  fun scalarLiteral(value: String): String = if (!literalInput() && value.startsWith("@")) values.snapshot()?.resolve(value)?.text ?: value else value
  fun parseId(resName: String,value: String,def: Int = 0): Int = values.identifier(value,def)
  fun parseDate(value: String,format: String = "MM/dd/yyyy",def: Long = 0L): Long = com.itsaky.androidide.inflater.internal.utils.parseDate(scalarLiteral(value),format,def)
  fun parseDrawable(context: Context,value: String,def: Drawable = unknownDrawable()): Drawable? {
    if(value.isEmpty())return def
    if(value == "@null")return null
    if(value.startsWith("#"))return parseColorDrawable(context,value)
    return values.drawable(value)
  }
'''
    return header + resolvers + pure + '\nclass BasicParserRuntime : BasicParseLookup() {\n' + bridge + '\n' + body + '\n}\n'
