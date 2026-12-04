package com.termux.ide.treesitter

import com.termux.ide.plugin.api.IncrementalSyntaxPlugin
import com.itsaky.androidide.treesitter.*
import com.itsaky.androidide.treesitter.java.TSLanguageJava
import com.itsaky.androidide.treesitter.json.TSLanguageJson
import com.itsaky.androidide.treesitter.kotlin.TSLanguageKotlin
import com.itsaky.androidide.treesitter.log.TSLanguageLog
import com.itsaky.androidide.treesitter.xml.TSLanguageXml
import com.itsaky.androidide.editor.language.treesitter.predicates.*
import com.itsaky.androidide.editor.language.newline.TSCStyleBracketsHandler
import com.itsaky.androidide.editor.schemes.LanguageScheme
import io.github.rosemoe.sora.editor.ts.*
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandler
import io.github.rosemoe.sora.lang.styling.*
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme as C
import java.io.InterruptedIOException
import java.util.Locale
import org.json.JSONObject
import com.itsaky.androidide.editor.language.treesitter.TreeSitterSpanFactory
import io.github.rosemoe.sora.text.ContentReference

/** Thin Android/Sora adapter. Native parsing, queries, locals and span generation are upstream. */
class SnapshotSyntax : IncrementalSyntaxPlugin {
    private var paletteDefinitions: Map<String, Int> = emptyMap()
    private var paletteSources: List<String> = emptyList()
    private var cachedPalette: LanguagePalette? = null
    private val indentQueries: Map<String, String>
    private val indentTrees = mutableMapOf<String, IndentSnapshot>()
    private data class IndentSnapshot(val owner: Any, val text: String, val tree: TSTree)
    init {
        TreeSitter.loadLibrary()
        indentQueries = listOf("java", "xml", "json", "kt").associateWith { query(it, "indents") }
    }
    override fun protocol() = 1
    override fun supports(filename: String) = type(filename) != null
    override fun newlineHandlers(filename: String, useTab: Boolean): Array<NewlineHandler> {
        val kind = type(filename) ?: return emptyArray()
        return when (kind) {
            "java" -> arrayOf(TSCStyleBracketsHandler { useTab })
            "json", "kt", "xml" -> arrayOf(SyntaxBracketsHandler(kind, language(kind)) { useTab })
            else -> emptyArray()
        }
    }
    override fun supportsIndentation(filename: String) = type(filename)?.let { !indentQueries[it].isNullOrBlank() } ?: false
    override fun indentAdvance(filename: String, text: String, offset: Int, tabWidth: Int): Int {
        val kind = type(filename) ?: return 0
        val source = indentQueries[kind] ?: return 0
        // The worker owns its tree. Enter edits only an independent copy of the exact LF snapshot.
        val baseline = synchronized(indentTrees) { indentTrees[kind]?.takeIf { it.text == text }?.tree?.copy() }
        baseline.use {
            return QueryIndentation.advance(language(kind), source, text, offset, tabWidth,
                localQuery = kind == "kt", baseline = it)
        }
    }

    private fun rememberIndentTree(kind: String, owner: Any, text: String, tree: TSTree) {
        if (kind !in indentQueries || '\r' in text) {
            releaseIndentTree(kind, owner)
            return
        }
        val snapshot = IndentSnapshot(owner, text, tree.copy())
        val previous = synchronized(indentTrees) { indentTrees.put(kind, snapshot) }
        previous?.tree?.close()
    }

    private fun releaseIndentTree(kind: String, owner: Any) {
        val previous = synchronized(indentTrees) {
            if (indentTrees[kind]?.owner === owner) indentTrees.remove(kind) else null
        }
        previous?.tree?.close()
    }

    private fun type(filename: String): String? = when (filename.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "java" -> "java"
        "xml" -> "xml"
        "json" -> "json"
        "kt", "kts" -> "kt"
        "log" -> "log"
        else -> null
    }

    private fun query(type: String, name: String): String = javaClass.classLoader!!
        .getResourceAsStream("queries/$type/$name.scm")?.bufferedReader()?.use { it.readText() } ?: ""

    private fun palette(definitions: Map<String, Int>, sources: List<String>): LanguagePalette {
        if (cachedPalette == null || definitions != paletteDefinitions || sources != paletteSources) {
            val parsed = LanguagePalette(definitions, sources)
            paletteDefinitions = definitions.toMap(); paletteSources = sources.toList(); cachedPalette = parsed
        }
        return cachedPalette!!
    }
    @Synchronized override fun languageColors(definitions: Map<String, Int>, sources: List<String>): Map<Int, Int> =
        palette(definitions, sources).colors.toMap()

    override fun analyze(filename: String, text: String): Styles = analyze(filename, text, emptyMap(), emptyList())

    override fun analyze(filename: String, text: String, definitions: Map<String, Int>, sources: List<String>): Styles =
        openDocument(filename).use { it.analyze(text, definitions, sources) }

    private fun language(type: String): TSLanguage = when (type) {
        "java" -> TSLanguageJava.getInstance()
        "xml" -> TSLanguageXml.getInstance()
        "json" -> TSLanguageJson.getInstance()
        "kt" -> TSLanguageKotlin.getInstance()
        else -> TSLanguageLog.getInstance()
    }
    private var activeDocuments = 0
    private data class SpanRows(val definitions: Map<String, Int>, val sources: List<String>, val rows: List<List<Span>>)
    private data class Analysis(val styles: Styles, val rows: List<List<Span>>?, val reusedRows: Int)
    private data class ReusableRows(val oldRows: List<List<Span>>, val dirty: IntRange, val rowDelta: Int) {
        fun at(line: Int): List<Span>? = when {
            line in dirty -> null
            line > dirty.last -> oldRows.getOrNull(line - rowDelta)
            else -> oldRows.getOrNull(line)
        }
    }

    @Synchronized override fun openDocument(filename: String): IncrementalSyntaxPlugin.Session {
        val type = requireNotNull(type(filename)) { "Unsupported syntax language" }
        val extension = filename.substringAfterLast('.').lowercase(Locale.ROOT)
        require(activeDocuments < 16) { "Too many active syntax documents" }
        val document = IncrementalDocument(language(type))
        activeDocuments++
        return object : IncrementalSyntaxPlugin.Session {
            private val indentOwner = Any()
            private var closed = false
            private var spanRows: SpanRows? = null
            private var queriedRows = 0L
            private var reusedRows = 0L
            @Synchronized override fun analyze(text: String, definitions: Map<String, Int>, sources: List<String>): Styles {
                check(!closed) { "Syntax document is closed" }
                require(text.length <= 128 * 1024) { "Tree-sitter snapshot exceeds 128 Ki UTF16 units" }
                val content = Content(text)
                require(content.lineCount <= 8192) { "Too many syntax lines" }
                try {
                    val prior = spanRows?.takeIf { it.definitions == definitions && it.sources == sources }
                    val languagePalette = synchronized(this@SnapshotSyntax) { palette(definitions, sources).languages[extension] }
                    val customLocals = languagePalette?.let {
                        it.localScopes.isNotEmpty() || it.localMembersScopes.isNotEmpty() || it.localDefs.isNotEmpty() ||
                            it.localDefVals.isNotEmpty() || it.localRefs.isNotEmpty()
                    } ?: false
                    val edit = document.update(text, highlightLanguage = type.takeIf { prior != null && !customLocals })
                    val reusable = if (prior != null && edit != null) {
                        val dirty = if (edit.isEmpty()) IntRange.EMPTY else
                            content.indexer.getCharPosition(edit.first).line..content.indexer.getCharPosition(edit.last).line
                        ReusableRows(prior.rows, dirty, content.lineCount - prior.rows.size)
                    } else {
                        null
                    }
                    val result = analyzeDocument(type, content, languagePalette, document.document, reusable)
                    rememberIndentTree(type, indentOwner, text, requireNotNull(document.document.tree))
                    spanRows = result.rows?.let { SpanRows(definitions.toMap(), sources.toList(), it) }
                    reusedRows += result.reusedRows
                    queriedRows += content.lineCount - result.reusedRows
                    return result.styles
                } catch (error: Throwable) { close(); throw error }
            }
            @Synchronized override fun statistics(): Map<String, Long> = document.statistics() + mapOf(
                "closed" to if (closed) 1L else 0L, "queriedRows" to queriedRows, "reusedRows" to reusedRows
            )
            @Synchronized override fun close() {
                if (closed) return
                closed = true
                spanRows = null
                try {
                    releaseIndentTree(type, indentOwner)
                    document.close()
                } finally { synchronized(this@SnapshotSyntax) { activeDocuments-- } }
            }
        }
    }
    @Synchronized private fun analyzeDocument(
        type: String, content: Content, languagePalette: LanguageScheme?, document: TsTextDocument,
        reusable: ReusableRows?
    ): Analysis {
        checkCancelled()
        val language = language(type)
        val scheme = JSONObject(javaClass.classLoader!!.getResourceAsStream("schemes/${if(type == "kt") "kotlin" else type}.json")!!
            .bufferedReader().use { it.readText() })
        fun matches(key: String, name: String): Boolean {
            val values = scheme.optJSONArray(key) ?: return false
            return (0 until values.length()).any { values.getString(it) == name }
        }
        val captures = object : LocalsCaptureSpec() {
            override fun isDefinitionCapture(name: String) = languagePalette?.isLocalDef(name) ?: matches("local.definitions", name)
            override fun isDefinitionValueCapture(name: String) = languagePalette?.isLocalDefVal(name) ?: matches("local.definitions.values", name)
            override fun isReferenceCapture(name: String) = languagePalette?.isLocalRef(name) ?: matches("local.references", name)
            override fun isScopeCapture(name: String) = languagePalette?.isLocalScope(name) ?: matches("local.scopes", name)
            override fun isMembersScopeCapture(name: String) = languagePalette?.isMembersScope(name) ?: matches("local.scopes.members", name)
        }
        TsLanguageSpec(language, query(type, "highlights"), query(type, "blocks"),
            query(type, "brackets"), query(type, "locals"), captures,
            listOf(MatchPredicate, NotMatchPredicate, EqualPredicate, NotEqualPredicate, AnyOfPredicate)).use { spec ->
            val theme = TsTheme(spec.tsQuery)
            fun rule(role: Int, vararg names: String) = names.forEach { theme.putStyleRule(it, TextStyle.makeStyle(role, it == "string")) }
            rule(C.KEYWORD, "keyword", "type.builtin", "constant.builtin", "variable.builtin", "function.builtin", "ns_declarator")
            rule(C.LITERAL, "string", "number", "constant", "attr.value")
            rule(C.COMMENT, "comment")
            rule(C.OPERATOR, "operator", "punctuation")
            rule(C.ANNOTATION, "attribute")
            rule(C.FUNCTION_NAME, "function", "definition.function", "definition.method")
            rule(C.IDENTIFIER_NAME, "type", "import.type", "tag", "constructor", "element.tag", "cdata.start", "cdata.end")
            rule(C.IDENTIFIER_VAR, "variable", "definition", "property", "import.member", "attr.name", "attr.prefix", "xmlns.prefix")
            languagePalette?.getStyles()?.forEach { (name, definition) -> theme.putStyleRule(name, definition.makeStyle()) }
            val nativeText = document.text
            val tree = document.tree ?: throw InterruptedIOException("Tree-sitter parse timed out")
            checkCancelled()
            val locals = TsScopedVariables(tree, nativeText, spec)
            TreeSitterSpanFactory(ContentReference(content), spec.tsQuery, null, languagePalette).use { spanFactory ->
            val generator = LineSpansGenerator(tree, content.lineCount, content, theme, spec, locals, spanFactory)
            val reader = generator.read()
            val spans = MappedSpans.Builder()
            var retainRows: ArrayList<List<Span>>? = ArrayList(content.lineCount)
            var retainedSpans = 0
            var reusedRows = 0
            var count = 0
            for (line in 0 until content.lineCount) {
                checkCancelled()
                val cached = reusable?.at(line)
                val row = if (cached != null) {
                    reusedRows++
                    cached
                } else {
                    val normalized = sortedMapOf<Int, Span>()
                    normalized[0] = SpanFactory.obtain(0, TextStyle.makeStyle(C.TEXT_NORMAL))
                    for (span in reader.getSpansOnLine(line)) {
                        require(++count <= 100_000) { "Too many syntax spans" }
                        require(span.column in 0..content.getColumnCount(line)) { "Invalid syntax column" }
                        // Original lazy readers can repeat a boundary. Preserve its last effective style.
                        normalized[span.column] = span.copy()
                    }
                    normalized.values.toList()
                }
                retainedSpans += row.size
                if (retainedSpans > 24_000) retainRows = null
                retainRows?.add(row)
                // Published spans can be moved or modified by Sora. Keep cached rows detached.
                if (retainRows != null || cached != null) row.forEach { spans.add(line, it.copy()) }
                else row.forEach { spans.add(line, it) }
            }
            spans.determine(content.lineCount - 1)
            val result = Styles(spans.build())
            result.blocks = snapshotBlocks(spec, tree, nativeText, content)
            result.finishBuilding()
            checkCancelled()
            return Analysis(result, retainRows, reusedRows)
            }
        }
    }
}

fun checkCancelled() {
    if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Syntax analysis cancelled")
}

/** Logger-only adaptation: no logging implementation or core application dependency in the payload. */
object QuietLog {
    fun debug(vararg ignored: Any?) {} fun error(vararg ignored: Any?) {}
    fun info(vararg ignored: Any?) {} fun warn(vararg ignored: Any?) {}
}
