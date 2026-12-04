package com.termux.ide.treesitter

import android.util.JsonReader
import android.util.JsonToken
import com.itsaky.androidide.editor.schemes.IDEColorScheme
import com.itsaky.androidide.editor.schemes.LanguageScheme
import com.itsaky.androidide.editor.schemes.internal.parser.LanguageParser
import java.io.StringReader

/** Filesystem-free adapter to the original AndroidIDE language parser and style model. */
internal class LanguagePalette(definitions: Map<String, Int>, sources: List<String>) {
    val colors: Map<Int, Int>
    val languages = mutableMapOf<String, LanguageScheme>()
    init {
        require(definitions.size <= 256 && sources.size <= 16 && sources.sumOf { it.length } <= 256 * 1024)
        val scheme = IDEColorScheme()
        scheme.definitions = definitions.toSortedMap().mapValues { (_, color) -> scheme.putColor(color) }
        for (source in sources) {
            checkCancelled()
            require(source.length <= 64 * 1024)
            val language = JsonReader(StringReader(source)).use { reader ->
                val value = LanguageParser(reader).parseLang(scheme)
                require(reader.peek() == JsonToken.END_DOCUMENT) { "Trailing language palette data" }
                value
            }
            require(language.getStyles().size <= 256 && language.getFileTypes().size <= 16) { "Language palette too large" }
            require(listOf(language.localScopes, language.localMembersScopes, language.localDefs,
                language.localDefVals, language.localRefs).all { it.size <= 256 })
            for (type in language.getFileTypes()) {
                require(type.matches(Regex("[a-z0-9][a-z0-9_-]{0,31}"))) { "Invalid palette file type" }
                require(!languages.containsKey(type)) { "Duplicate palette file type" }
                languages[type] = language
            }
        }
        colors = mutableMapOf<Int, Int>().also { result -> scheme.colorIds.forEach { id, color -> result[id] = color } }
    }
}
