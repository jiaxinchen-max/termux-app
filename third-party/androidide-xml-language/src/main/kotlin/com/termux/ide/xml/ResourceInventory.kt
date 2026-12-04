package com.termux.ide.xml

import com.android.aaptcompiler.*
import com.android.utils.StdLogger
import com.google.gson.*
import com.itsaky.androidide.xml.internal.widgets.util.WidgetParser
import com.itsaky.androidide.xml.widgets.Widget
import java.io.*
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.*
import jaxp.sun.xml.internal.stream.XMLInputFactoryImpl
import jaxp.xml.stream.XMLInputFactory
import jaxp.xml.stream.XMLStreamConstants
import jaxp.xml.stream.XMLStreamException
import org.eclipse.lemminx.dom.DOMParser
import org.eclipse.lemminx.dom.DOMNode
import java.util.ArrayDeque

/** Read-only bounded inventory backed by AndroidIDE's original AAPT resource parser and model. */
class ResourceInventory private constructor() {
    data class Entry(val namespace: String, val type: AaptResourceType, val name: String,
                     val source: String, val value: Value?)
    val entries = mutableListOf<Entry>()
    val widgets = mutableListOf<Widget>()
    val warnings = mutableListOf<String>()
    private val drafts = mutableMapOf<File, String>()
    private var files = 0
    private var bytes = 0L
    private val visited = mutableSetOf<Pair<File, String>>()
    private val resourceNames = mutableSetOf<Triple<String, AaptResourceType, String>>()
    private val logger = BlameLogger(StdLogger(StdLogger.Level.ERROR))

    private var sdkCache = "disabled"

    constructor(params: JsonObject) : this() {
        val documents = params.getAsJsonArray("documents") ?: JsonArray()
        require(documents.size() <= 12) { "Too many XML draft overlays" }
        documents.forEach {
            val document = it.asJsonObject
            val file = File(document.get("file").asString).canonicalFile
            if (file.extension == "xml") {
                val text = document.get("text").asString
                require(text.length <= 128 * 1024) { "XML draft exceeds editor limit" }
                drafts[file] = text
            }
        }
        if (params.has("file") && params.has("text")) {
            val text = params.get("text").asString
            require(text.length <= 128 * 1024) { "XML draft exceeds editor limit" }
            drafts[File(params.get("file").asString).canonicalFile] = text
        }
        val module = params.getAsJsonObject("module") ?: error("XML completion requires a synchronized module")
        val dirs = module.getAsJsonArray("resources") ?: JsonArray()
        require(dirs.size() <= 128) { "Too many resource directories" }
        dirs.forEach { scanDirectory(File(it.asString).canonicalFile, "") }
        val boot = module.getAsJsonArray("bootClasspaths") ?: JsonArray()
        require(boot.size() <= 32) { "Too many platform classpaths" }
        val platforms = boot.map { File(it.asString).canonicalFile }
            .filter { it.name == "android.jar" }.mapNotNull { it.parentFile }.distinct()
        require(platforms.size <= 1) { "Ambiguous Android platform for XML completion" }
        if (platforms.isEmpty()) warn("No Android platform resource metadata in this module")
        platforms.forEach { platform ->
            val res = File(platform, "data/res")
            if (!res.isDirectory) warn("Android SDK platform resources are missing")
            else {
                val root = res.canonicalFile
                val cache = params.get("sdkCacheDirectory")?.asString?.let { File(it) }
                if (cache == null || drafts.keys.any { it.toPath().startsWith(root.toPath()) }) {
                    scanDirectory(root, "android")
                } else {
                    val loaded = SdkResourceCache.load(root, cache) {
                        ResourceInventory().apply { scanDirectory(root, "android") }.let {
                            SdkResourceCache.Snapshot(it.entries, it.warnings, it.files, it.bytes)
                        }
                    }
                    sdkCache = loaded.second
                    val snapshot = loaded.first
                    require(files.toLong() + snapshot.files <= 16384) { "XML resource file limit reached" }
                    files += snapshot.files; bytes += snapshot.bytes; checkLimits()
                    snapshot.entries.forEach { entry ->
                        checkLimits()
                        if (entry.type == AaptResourceType.ATTR || entry.type == AaptResourceType.STYLEABLE ||
                            resourceNames.add(Triple(entry.namespace, entry.type, entry.name))) entries.add(entry)
                    }
                    snapshot.warnings.forEach { warn(it) }
                }
            }
            readWidgets(File(platform, "data/widgets.txt"))
        }
    }
    private fun warn(message: String) { if (warnings.size < 100) warnings.add(message) }
    private fun scanDirectory(root: File, namespace: String) {
        if (!root.isDirectory || !visited.add(root to namespace)) return
        Files.newDirectoryStream(root.toPath()).use { children ->
            for (child in children) {
                val folder = child.toFile().absoluteFile
                if (Files.isSymbolicLink(child) || !folder.isDirectory) continue
                val type = resourceTypeFromTag(folder.name.substringBefore('-'))
                Files.newDirectoryStream(child).use { sourceFiles ->
                    for (path in sourceFiles) {
                        checkLimits()
                        val file = path.toFile().absoluteFile
                        if (Files.isSymbolicLink(path) || !file.isFile || file.parentFile != folder) continue
                        if (++files > 16384) throw IOException("XML resource file limit reached")
                        if (folder.name.substringBefore('-') == "values") {
                            if (file.extension != "xml") continue
                            val text = try { read(file) } catch (error: IOException) { warn("Cannot read resource " + file.name); continue }
                            extract(file, text, namespace)
                        } else if (type != null && type != AaptResourceType.UNKNOWN) {
                            val data = extractPathData(file)
                            val table = ResourceTable()
                            table.addFileReference(ResourceName(namespace, type, data.name), data.config, data.source, file.path)
                            collect(table, namespace)
                            if (type == AaptResourceType.LAYOUT && file.extension == "xml") extractIds(file, namespace)
                        }
                    }
                }
            }
        }
        // Existing opened drafts remain meaningful even when a resource file was removed externally.
        drafts.keys.filter { it.parentFile?.parentFile == root && !it.exists() }.forEach {
            when (it.parentFile.name.substringBefore('-')) {
                "values" -> extract(it, drafts.getValue(it), namespace)
                "layout" -> {
                    val data = extractPathData(it)
                    val table = ResourceTable()
                    table.addFileReference(ResourceName(namespace, AaptResourceType.LAYOUT, data.name), data.config, data.source, it.path)
                    collect(table, namespace); extractIds(it, namespace)
                }
            }
        }
    }
    private fun extractIds(file: File, namespace: String) {
        try {
            val text = read(file)
            require(!text.contains("<!DOCTYPE") && !text.contains("<!ENTITY")) { "DTD/entity declarations are unsupported" }
            val dom = DOMParser.getInstance().parse(text, file.toURI().toString(), null, false)
            val nodes = ArrayDeque<Pair<DOMNode, Int>>()
            nodes.add(dom to 0); var count = 0
            val data = extractPathData(file)
            val table = ResourceTable()
            while (!nodes.isEmpty()) {
                val (node, depth) = nodes.removeLast()
                require(depth <= 128 && ++count <= 20000) { "XML layout tree exceeds limit" }
                node.attributeNodes.orEmpty().forEach {
                    if (it.namespaceURI == "http://schemas.android.com/apk/res/android" && it.value.orEmpty().matches(Regex("@\\+id/[a-zA-Z_][a-zA-Z_0-9]*"))) {
                        table.addResource(ResourceName(namespace, AaptResourceType.ID, it.value.substringAfter('/')), data.config, "", Id().apply { source = data.source })
                    }
                }
                node.children.forEach { nodes.add(it to depth + 1) }
            }
            collect(table, namespace)
        } catch (error: InterruptedIOException) { throw error }
        catch (error: Exception) { warn("Cannot index layout IDs " + file.name) }
    }
    private fun extract(file: File, text: String, namespace: String) {
        try {
            validateXml(text)
            val data = extractPathData(file)
            val table = ResourceTable()
            TableExtractor(table, data.source, data.config,
                TableExtractorOptions(errorOnPositionalArgs = false), logger).extract(text.byteInputStream())
            collect(table, if (namespace == "android" && file.name == "attrs_manifest.xml") "android-manifest" else namespace)
        } catch (error: InterruptedIOException) { throw error }
        catch (error: Exception) { warn("Cannot parse resource " + file.name) }
    }
    private fun collect(table: ResourceTable, namespace: String) {
        for (pkg in table.packages) for (type in AaptResourceType.values()) {
            val group = pkg.findGroup(type) ?: continue
            for (entry in group.findEntries(null) { true }) for (value in entry.values) {
                checkLimits()
                // Configuration variants share one completion name. Do not retain every SDK translation.
                if (type != AaptResourceType.ATTR && type != AaptResourceType.STYLEABLE &&
                    !resourceNames.add(Triple(namespace, type, entry.name))) continue
                entries.add(Entry(namespace, type, entry.name, value.value?.source?.path ?: "", value.value))
            }
        }
    }
    private fun checkLimits() {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Resource indexing cancelled")
        require(entries.size < 60000 && bytes <= 48L * 1024 * 1024) { "XML resource inventory exceeds limit" }
    }
    private fun read(file: File): String {
        drafts[file.canonicalFile]?.let { bytes += it.length.toLong() * 2; checkLimits(); return it }
        require(file.length() <= 4 * 1024 * 1024) { "XML resource file exceeds limit" }
        Files.newInputStream(file.toPath(), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS).use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer); if (n < 0) break
                bytes += n; checkLimits()
                require(output.size() + n <= 4 * 1024 * 1024) { "XML resource file grew beyond limit" }
                output.write(buffer, 0, n)
            }
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(output.toByteArray())).toString()
        }
    }
    private fun readWidgets(file: File) {
        if (!file.isFile) { warn("Android SDK widgets metadata is missing"); return }
        val text = read(file)
        for (line in text.lineSequence()) {
            if (widgets.size >= 10000) throw IOException("SDK widget limit exceeded")
            if (line.isBlank() || line.startsWith('#')) continue
            runCatching { WidgetParser.parse(line) }.getOrNull()?.let { widgets.add(it) }
        }
    }
    fun summary(): JsonObject = JsonObject().apply {
        addProperty("entries", entries.size); addProperty("widgets", widgets.size); addProperty("sdkCache", sdkCache)
        add("warnings", JsonArray().apply { warnings.forEach { add(it) } })
    }
    companion object {
        /** The original parser gets only prevalidated UTF-8 text: no DTDs/entities or deep trees. */
        fun validateXml(text: String) {
            require(!text.contains("<!DOCTYPE") && !text.contains("<!ENTITY")) { "DTD/entity declarations are unsupported" }
            val factory = XMLInputFactoryImpl()
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false)
            factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
            factory.setXMLResolver { _, _, _, _ -> throw XMLStreamException("External XML resources are disabled") }
            val reader = factory.createXMLStreamReader(StringReader(text))
            try {
                var depth = 0; var nodes = 0
                while (reader.hasNext()) when (reader.next()) {
                    XMLStreamConstants.START_ELEMENT -> { require(++depth <= 128 && ++nodes <= 200000) { "XML resource tree exceeds limit" } }
                    XMLStreamConstants.END_ELEMENT -> depth--
                    XMLStreamConstants.DTD, XMLStreamConstants.ENTITY_REFERENCE -> throw IOException("XML entity/DTD rejected")
                }
            } finally { reader.close() }
        }
    }
}
