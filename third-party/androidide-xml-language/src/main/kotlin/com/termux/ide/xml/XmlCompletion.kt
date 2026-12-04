package com.termux.ide.xml

import com.android.aapt.Resources.Attribute.FormatFlags
import com.android.aaptcompiler.*
import com.google.gson.*
import org.eclipse.lemminx.dom.*
import com.itsaky.androidide.xml.widgets.WidgetType
import java.io.File
import java.util.ArrayDeque

/** Manual completion subset using the original tolerant DOM, AAPT tables and SDK widgets. */
object XmlCompletion {
    private const val ANDROID = "http://schemas.android.com/apk/res/android"
    private const val AUTO = "http://schemas.android.com/apk/res-auto"
    @JvmStatic fun complete(params: JsonObject): JsonObject {
        val text = params.get("text").asString
        val offset = params.get("offset").asInt
        val file = File(params.get("file").asString).canonicalFile
        require(file.extension == "xml" && text.length <= 128 * 1024 && offset in 0..text.length) { "Invalid XML completion document or offset" }
        require(!text.contains("<!DOCTYPE") && !text.contains("<!ENTITY")) { "DTD/entity declarations are unsupported" }
        val manifest = file.name == "AndroidManifest.xml"
        val layout = file.parentFile?.name?.substringBefore('-') == "layout"
        require(manifest || layout) { "XML completion currently supports Manifest and layout documents" }
        val dom = DOMParser.getInstance().parse(text, file.toURI().toString(), null, false)
        val nodes = ArrayDeque<Pair<DOMNode, Int>>()
        nodes.add(dom to 0)
        var count = 0
        var element: DOMElement? = null
        while (!nodes.isEmpty()) {
            val (node, depth) = nodes.removeLast()
            require(depth <= 128 && ++count <= 20000) { "XML completion tree exceeds limit" }
            if (node is DOMElement && node.start < offset && offset <= node.end && node.isInStartTag(offset)) {
                if (element == null || node.start >= element.start) element = node
            }
            node.children.forEach { nodes.add(it to depth + 1) }
        }
        val result = JsonObject().apply {
            addProperty("file", file.path); add("version", params.get("version"))
            add("projectIdentity", params.get("projectIdentity")); add("completions", JsonArray())
        }
        val target = element ?: return result
        val inventory = ResourceInventory(params)
        val candidates = sortedMapOf<String, JsonObject>()
        fun add(name: String, detail: String, start: Int, end: Int, prefix: String) {
            if (!name.startsWith(prefix) || start < 0 || end < offset || end > text.length) return
            candidates.putIfAbsent(name, JsonObject().apply {
                addProperty("name", name); addProperty("detail", detail)
                addProperty("start", start); addProperty("end", end)
            })
        }
        val tagStart = target.startTagOpenOffset + 1
        val tagEnd = tagStart + target.tagName.orEmpty().length
        if (offset in tagStart..tagEnd) {
            val prefix = text.substring(tagStart, offset)
            if (manifest) inventory.entries.filter { it.namespace == "android-manifest" && it.type == AaptResourceType.STYLEABLE }
                .map { it.name }.filter { it.startsWith("AndroidManifest") }.forEach {
                    val suffix = it.removePrefix("AndroidManifest")
                    val tag = if (suffix.isEmpty()) "manifest" else suffix.replace(Regex("([A-Z])"), "-$1").trimStart('-').lowercase()
                    add(tag, "Android SDK Manifest styleable: $it", tagStart, tagEnd, prefix)
                }
            else inventory.widgets.filter { it.type != WidgetType.LAYOUT_PARAM }.forEach {
                val tag = if (it.qualifiedName.substringBeforeLast('.') in setOf("android.widget", "android.view", "android.webkit")) it.simpleName else it.qualifiedName
                add(tag, it.qualifiedName, tagStart, tagEnd, prefix)
            }
        } else {
            val attr = target.attributeNodes?.firstOrNull {
                val range = it.nodeAttrValue
                range != null && range.start < offset && offset <= range.end &&
                    range.start < text.length && text[range.start] in "\"'" &&
                    (offset < range.end || range.end == text.length && text.lastOrNull() != text[range.start])
            }
            if (attr != null) {
                val range = attr.nodeAttrValue
                val start = range.start + 1
                val quote = text[range.start]
                val end = if (range.end > start && text[range.end - 1] == quote) range.end - 1 else range.end
                if (offset in start..end && attr.namespaceURI in setOf(ANDROID, AUTO)) {
                    val namespace = if (attr.namespaceURI == ANDROID) if (manifest) "android-manifest" else "android" else ""
                    val definitions = inventory.entries.filter { it.namespace == namespace && it.type == AaptResourceType.ATTR && it.name == attr.localName }
                        .mapNotNull { it.value as? AttributeResource }
                    val signatures = definitions.map { definition -> definition.typeMask to definition.symbols.map { it.symbol.name.entry.orEmpty() to it.value }.sortedBy { it.first } }.distinct()
                    if (signatures.size > 1) inventory.warnings.add("Conflicting attribute definitions: ${attr.name}")
                    else definitions.firstOrNull()?.let { definition ->
                        val before = text.substring(start, offset)
                        if (before.startsWith("@")) {
                            val platform = before.startsWith("@android:")
                            if (!before.contains(':') || platform) inventory.entries.asSequence()
                                .filter { it.namespace == if (platform) "android" else "" }
                                .filter { it.type !in setOf(AaptResourceType.ATTR, AaptResourceType.STYLEABLE, AaptResourceType.UNKNOWN, AaptResourceType.MACRO) }
                                .forEach { add("@" + (if (platform) "android:" else "") + it.type.tagName + "/" + it.name, it.source, start, end, before) }
                        } else {
                            val flags = definition.typeMask and FormatFlags.FLAGS_VALUE != 0
                            val segmentStart = if (flags) text.lastIndexOf('|', offset - 1).let { if (it >= start) it + 1 else start } else start
                            val segmentEnd = if (flags) text.indexOf('|', offset).let { if (it in offset until end) it else end } else end
                            val tokenStart = (segmentStart until offset).firstOrNull { !text[it].isWhitespace() } ?: offset
                            val prefix = text.substring(tokenStart, offset)
                            val used = (text.substring(start, segmentStart) + "|" + text.substring(segmentEnd, end)).split('|').map { it.trim() }.toSet()
                            definition.symbols.forEach { symbol ->
                                if (!flags || symbol.symbol.name.entry.orEmpty() !in used) add(symbol.symbol.name.entry.orEmpty(), attr.name, tokenStart, segmentEnd, prefix)
                            }
                            if (definition.typeMask and FormatFlags.BOOLEAN_VALUE != 0)
                                listOf("true", "false").forEach { add(it, attr.name, start, end, before) }
                        }
                    }
                }
            } else {
                var start = offset; var end = offset
                fun nameChar(c: Char) = c.isLetterOrDigit() || c in "_:.-"
                while (start > tagEnd && nameChar(text[start - 1])) start--
                while (end < text.length && nameChar(text[end])) end++
                // Do not offer attribute names inside comments, closing tags, values or delimiters.
                val existing = target.attributeNodes.orEmpty()
                val nameRegion = existing.any { it.nodeAttrName?.let { r -> start == r.start && offset <= r.end } == true }
                if (nameRegion || start == offset && offset > tagEnd && text.getOrNull(offset - 1)?.isWhitespace() == true) {
                    val prefixes = linkedMapOf<String, String>()
                    var ancestor: DOMElement? = target
                    val bound = mutableSetOf<String>()
                    while (ancestor != null) {
                        ancestor.attributeNodes.orEmpty().filter { it.name.startsWith("xmlns:") }.forEach {
                            val prefix = it.name.removePrefix("xmlns:")
                            if (bound.add(prefix) && it.value in setOf(ANDROID, AUTO)) prefixes[prefix] = if (it.value == ANDROID) if (manifest) "android-manifest" else "android" else ""
                        }
                        ancestor = ancestor.parentElement
                    }
                    val styleables = styleables(target, manifest, inventory)
                    for ((prefix, namespace) in prefixes) {
                        val names = inventory.entries.filter { it.namespace == namespace && it.type == AaptResourceType.STYLEABLE && it.name in styleables }
                            .flatMap { (it.value as? Styleable)?.entries.orEmpty() }.map { it.name }
                        for (name in names) {
                            if (!name.pck.isNullOrEmpty() && name.pck != "android") continue
                            if ((name.pck == "android") != (namespace != "") && !name.pck.isNullOrEmpty()) continue
                            val label = "$prefix:${name.entry}"
                            if (existing.any { it.name == label && it.nodeAttrName?.start != start }) continue
                            add(label, "styleable: " + target.tagName, start, end, text.substring(start, offset))
                        }
                    }
                }
            }
        }
        val values = result.getAsJsonArray("completions")
        candidates.values.take(500).forEach { values.add(it) }
        result.addProperty("incomplete", candidates.size > 500)
        result.add("inventory", inventory.summary())
        return result
    }
    private fun styleables(element: DOMElement, manifest: Boolean, inventory: ResourceInventory): Set<String> {
        if (manifest) return setOf("AndroidManifest" + element.tagName.orEmpty().split('-').joinToString("") { it.replaceFirstChar { c -> c.uppercaseChar() } }.let { if (it == "Manifest") "" else it })
        fun hierarchy(tag: String): List<String> {
            val widget = inventory.widgets.firstOrNull { it.qualifiedName == tag || it.simpleName == tag }
            return if (widget == null) listOf(tag.substringAfterLast('.'), "View") else listOf(widget.simpleName) + widget.superclasses.map { it.substringAfterLast('.') }
        }
        val names = hierarchy(element.tagName.orEmpty()).toMutableSet()
        element.parentElement?.let { parent -> hierarchy(parent.tagName.orEmpty()).forEach {
            names.add(it + "_Layout")
            if (it == "ViewGroup") names.add("ViewGroup_MarginLayout")
        } }
        return names
    }
}
