package com.termux.ide.xml

import com.android.aaptcompiler.*
import java.io.*
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.*
import java.security.MessageDigest

/** Cross-process SDK completion projection. Never contains project resources or editor drafts. */
internal object SdkResourceCache {
    data class Snapshot(val entries: List<ResourceInventory.Entry>, val warnings: List<String>, val files: Int, val bytes: Long)
    private const val LIMIT = 16 * 1024 * 1024
    private const val MAGIC = "termux-xml-sdk-index-v1"
    private val owned = Regex("sdk-[0-9a-f]{64}\\.idx")
    private val temporaryName = Regex("\\.xml-sdk-[0-9]+\\.tmp")
    private fun check() { if (Thread.currentThread().isInterrupted) throw InterruptedIOException("SDK indexing cancelled") }
    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    fun load(root: File, directory: File, build: () -> Snapshot): Pair<Snapshot, String> {
        check()
        // An optional cache must never prevent ordinary resource indexing.
        val fingerprint = optional { fingerprint(root) } ?: return build() to "unavailable"
        val cache = optional {
            val dir = directory.absoluteFile.toPath().normalize().toFile()
            require(dir == dir.canonicalFile) { "SDK cache path contains a symbolic link" }
            Files.createDirectories(dir.toPath())
            require(dir == dir.canonicalFile && Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS))
            // A killed writer can leave a temporary file. Unlinking an active writer only
            // prevents its optional publish; readers still see complete atomic indexes.
            Files.newDirectoryStream(dir.toPath()).use { stream ->
                for (child in stream) {
                    check()
                    if (temporaryName.matches(child.fileName.toString()) && Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS))
                        Files.deleteIfExists(child)
                }
            }
            File(dir, "sdk-" + hex(digest(root.path.toByteArray(UTF_8))) + ".idx")
        } ?: return build() to "unavailable"
        optional { decode(cache, fingerprint) }?.let { return it to "hit" }
        val snapshot = build()
        check()
        optional {
            // Do not commit an index built across a concurrent SDK update.
            if (fingerprint.contentEquals(fingerprint(root))) publish(cache, fingerprint, snapshot)
        }
        return snapshot to "miss"
    }

    private fun <T> optional(action: () -> T): T? = try { action() }
        catch (error: InterruptedIOException) { throw error }
        catch (error: Exception) { null }

    /** Hash the exact two-level inventory; XML bytes matter even with unchanged size/mtime. */
    private fun fingerprint(root: File): ByteArray {
        val hash = MessageDigest.getInstance("SHA-256")
        fun token(text: String) {
            val data = text.toByteArray(UTF_8)
            hash.update(ByteBuffer.allocate(4).putInt(data.size).array()); hash.update(data)
        }
        token(MAGIC); token(root.path)
        var files = 0; var bytes = 0L
        fun children(path: Path): List<Path> = Files.newDirectoryStream(path).use { stream ->
            val result = ArrayList<Path>()
            for (child in stream) { check(); require(result.size < 16384); result.add(child) }
            result.sortedBy { it.fileName.toString() }
        }
        for (folder in children(root.toPath())) {
            check()
            if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) continue
            token("dir:" + folder.fileName)
            for (file in children(folder)) {
                check()
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue
                require(++files <= 16384)
                token("file:" + root.toPath().relativize(file))
                if (file.toString().endsWith(".xml")) {
                    var count = 0
                    val content = MessageDigest.getInstance("SHA-256")
                    Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS).use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            check(); val n = input.read(buffer); if (n < 0) break
                            count += n; bytes += n
                            require(count <= 4 * 1024 * 1024 && bytes <= 48L * 1024 * 1024)
                            content.update(buffer, 0, n)
                        }
                    }
                    token("xml:$count"); hash.update(content.digest())
                }
            }
        }
        return hash.digest()
    }

    private fun DataOutputStream.string(value: String) {
        val data = value.toByteArray(UTF_8); require(data.size <= 262144)
        writeInt(data.size); write(data)
    }
    private fun DataInputStream.string(): String {
        val size = readInt(); require(size in 0..262144 && size <= available())
        val data = ByteArray(size); readFully(data)
        return UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString()
    }
    private fun DataOutputStream.reference(value: Reference) {
        string(value.name.pck ?: ""); string(value.name.type.tagName); string(value.name.entry ?: "")
    }
    private fun DataInputStream.type(): AaptResourceType = resourceTypeFromTag(string()) ?: error("Unknown resource type")
    private fun DataInputStream.reference() = Reference(ResourceName(string(), type(), string()))
    private fun DataInputStream.count(max: Int): Int = readInt().also { require(it in 0..max) }

    private fun encode(fingerprint: ByteArray, snapshot: Snapshot): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.string(MAGIC); out.write(fingerprint)
            out.writeInt(snapshot.files); out.writeLong(snapshot.bytes)
            out.writeInt(snapshot.warnings.size); snapshot.warnings.forEach { out.string(it) }
            out.writeInt(snapshot.entries.size)
            snapshot.entries.forEach { entry ->
                check(); require(buffer.size() < LIMIT)
                out.string(entry.namespace); out.string(entry.type.tagName); out.string(entry.name); out.string(entry.source)
                when (val value = entry.value) {
                    is AttributeResource -> {
                        out.writeByte(1); out.writeInt(value.typeMask); out.writeInt(value.minInt); out.writeInt(value.maxInt)
                        out.writeInt(value.symbols.size)
                        value.symbols.forEach { out.reference(it.symbol); out.writeInt(it.value); out.writeByte(it.type.toInt()) }
                    }
                    is Styleable -> { out.writeByte(2); out.writeInt(value.entries.size); value.entries.forEach { out.reference(it) } }
                    else -> out.writeByte(0)
                }
            }
        }
        require(buffer.size() <= LIMIT - 32)
        val data = buffer.toByteArray()
        return data + digest(data)
    }

    private fun decode(file: File, fingerprint: ByteArray): Snapshot {
        require(Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) && file.length() in 32..LIMIT.toLong())
        val data = Files.newInputStream(file.toPath(), LinkOption.NOFOLLOW_LINKS).use { input ->
            val out = ByteArrayOutputStream(); val buffer = ByteArray(8192)
            while (true) { check(); val n = input.read(buffer); if (n < 0) break; require(out.size() + n <= LIMIT); out.write(buffer, 0, n) }
            out.toByteArray()
        }
        require(data.size >= 32)
        val payload = data.copyOfRange(0, data.size - 32)
        require(MessageDigest.isEqual(digest(payload), data.copyOfRange(data.size - 32, data.size)))
        return DataInputStream(ByteArrayInputStream(payload)).use { input ->
            require(input.string() == MAGIC)
            val stored = ByteArray(32); input.readFully(stored); require(stored.contentEquals(fingerprint))
            val files = input.count(16384); val bytes = input.readLong(); require(bytes in 0..48L * 1024 * 1024)
            val warnings = List(input.count(100)) { input.string() }
            val entries = List(input.count(60000)) {
                check()
                val namespace = input.string(); require(namespace in setOf("android", "android-manifest"))
                val type = input.type(); val name = input.string(); val source = input.string()
                val value: Value? = when (input.readUnsignedByte()) {
                    0 -> null
                    1 -> {
                        require(type == AaptResourceType.ATTR)
                        AttributeResource(input.readInt()).apply {
                            minInt = input.readInt(); maxInt = input.readInt()
                            repeat(input.count(20000)) { symbols.add(AttributeResource.Symbol(input.reference(), input.readInt(), input.readByte())) }
                        }
                    }
                    2 -> { require(type == AaptResourceType.STYLEABLE); Styleable().apply { repeat(input.count(20000)) { entries.add(input.reference()) } } }
                    else -> error("Unknown SDK index value")
                }
                ResourceInventory.Entry(namespace, type, name, source, value)
            }
            require(input.available() == 0)
            Snapshot(entries, warnings, files, bytes)
        }
    }

    private fun publish(file: File, fingerprint: ByteArray, snapshot: Snapshot) {
        val data = encode(fingerprint, snapshot)
        val temporary = Files.createTempFile(file.parentFile.toPath(), ".xml-sdk-", ".tmp")
        try {
            Files.newOutputStream(temporary, LinkOption.NOFOLLOW_LINKS).use { it.write(data) }
            check()
            Files.move(temporary, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            // Only this format's direct, ordinary files may be pruned. Keep at most four SDKs.
            val indexes = file.parentFile.listFiles().orEmpty().filter {
                owned.matches(it.name) && Files.isRegularFile(it.toPath(), LinkOption.NOFOLLOW_LINKS)
            }.sortedByDescending { if (it == file) Long.MAX_VALUE else it.lastModified() }
            indexes.drop(4).forEach { Files.deleteIfExists(it.toPath()) }
        } finally { Files.deleteIfExists(temporary) }
    }
}
