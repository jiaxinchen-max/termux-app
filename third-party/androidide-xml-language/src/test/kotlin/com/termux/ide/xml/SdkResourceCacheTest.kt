package com.termux.ide.xml

import com.android.aaptcompiler.*
import com.google.gson.*
import java.io.*
import java.nio.file.Files
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class SdkResourceCacheTest {
    @get:Rule val temp = TemporaryFolder()
    private fun write(path: String, text: String) = File(temp.root, path).apply { parentFile.mkdirs(); writeText(text) }
    private fun input(sdk: String = "sdk", cache: String = "cache"): JsonObject {
        write("$sdk/android.jar", "jar")
        write("$sdk/data/widgets.txt", "Wandroid.widget.TextView android.view.View\n")
        return JsonObject().apply {
            addProperty("sdkCacheDirectory", File(temp.root, cache).path)
            add("module", JsonObject().apply {
                add("resources", JsonArray().apply { add(File(temp.root, "project/res").path) })
                add("bootClasspaths", JsonArray().apply { add(File(temp.root, "$sdk/android.jar").path) })
            })
            add("documents", JsonArray())
        }
    }
    private fun attrs(sdk: String = "sdk") = write("$sdk/data/res/values/attrs.xml", """
        <resources><attr name="enabled" format="boolean"/>
        <attr name="gravity"><flag name="left" value="1"/><flag name="top" value="2"/></attr>
        <declare-styleable name="TextView"><attr name="enabled"/><attr name="gravity"/></declare-styleable>
        <string name="platform">text</string></resources>
    """.trimIndent())
    private fun state(index: ResourceInventory) = index.summary().get("sdkCache").asString
    private fun projection(index: ResourceInventory) = index.entries.map {
        listOf(it.namespace, it.type, it.name, it.source, when (val value = it.value) {
            is AttributeResource -> listOf(value.typeMask, value.minInt, value.maxInt, value.symbols.map { s -> listOf(s.symbol.name, s.value, s.type) })
            is Styleable -> value.entries.map { r -> r.name }
            else -> null
        })
    }
    private fun cacheFile() = File(temp.root, "cache").listFiles()!!.single { it.extension == "idx" }

    @Test fun coldAndWarmPreserveCompletionProjectionWidgetsAndWarnings() {
        attrs(); write("sdk/data/res/values/bad.xml", "<resources>")
        val params = input()
        val cold = ResourceInventory(params); val hot = ResourceInventory(params)
        assertEquals("miss", state(cold)); assertEquals("hit", state(hot))
        assertEquals(projection(cold), projection(hot)); assertEquals(cold.warnings, hot.warnings)
        assertEquals(cold.widgets.map { it.qualifiedName }, hot.widgets.map { it.qualifiedName })
        assertTrue(hot.warnings.any { it.contains("bad.xml") })
    }
    @Test fun changingProjectDraftsAndDeletedOpenResourcesNeverEnterSharedCache() {
        attrs(); val file = write("project/res/values/strings.xml", "<resources><string name=\"disk\">x</string></resources>")
        val params = input(); ResourceInventory(params)
        val cached = cacheFile().readBytes()
        params.getAsJsonArray("documents").add(JsonObject().apply {
            addProperty("file", file.path); addProperty("text", "<resources><string name=\"draft\">x</string></resources>")
        })
        file.delete()
        val hot = ResourceInventory(params)
        assertEquals("hit", state(hot)); assertTrue(hot.entries.any { it.name == "draft" })
        assertFalse(hot.entries.any { it.name == "disk" })
        assertArrayEquals(cached, cacheFile().readBytes())
        val clean = ResourceInventory(input())
        assertFalse(clean.entries.any { it.name == "draft" })
    }
    @Test fun sameSizeAndMtimeSdkEditInvalidatesIndex() {
        val file = attrs(); val params = input(); ResourceInventory(params)
        val oldTime = Files.getLastModifiedTime(file.toPath()); val size = file.length()
        file.writeText(file.readText().replace("platform", "replaced"))
        Files.setLastModifiedTime(file.toPath(), oldTime); assertEquals(size, file.length())
        val updated = ResourceInventory(params)
        assertEquals("miss", state(updated)); assertTrue(updated.entries.any { it.name == "replaced" })
        assertFalse(updated.entries.any { it.name == "platform" }); assertEquals("hit", state(ResourceInventory(params)))
    }
    @Test fun addedRemovedResourcesAndSdkLocationsInvalidateIndependently() {
        attrs(); val params = input(); ResourceInventory(params)
        val extra = write("sdk/data/res/drawable/icon.png", "png")
        assertTrue(ResourceInventory(params).entries.any { it.name == "icon" })
        extra.delete(); val removed = ResourceInventory(params)
        assertEquals("miss", state(removed)); assertFalse(removed.entries.any { it.name == "icon" })
        attrs("sdk2"); val second = input("sdk2"); assertEquals("miss", state(ResourceInventory(second)))
        assertEquals("hit", state(ResourceInventory(params)))
    }
    @Test fun corruptTruncatedOversizeAndSymlinkIndexesRebuildWithoutFollowingLinks() {
        attrs(); val params = input(); ResourceInventory(params)
        val file = cacheFile(); val good = file.readBytes()
        for (bad in listOf(byteArrayOf(1), good.copyOf(good.size / 2), good.clone().apply { this[50] = (this[50].toInt() xor 1).toByte() })) {
            file.writeBytes(bad); assertEquals("miss", state(ResourceInventory(params)))
            assertEquals("hit", state(ResourceInventory(params)))
        }
        RandomAccessFile(file, "rw").use { it.setLength(16L * 1024 * 1024 + 1) }
        assertEquals("miss", state(ResourceInventory(params)))
        val outside = write("outside.idx", "untouched"); file.delete(); Files.createSymbolicLink(file.toPath(), outside.toPath())
        assertEquals("miss", state(ResourceInventory(params)))
        assertEquals("untouched", outside.readText()); assertFalse(Files.isSymbolicLink(file.toPath()))
    }
    @Test fun symlinkCacheDirectoryIsBypassed() {
        attrs(); val outside = File(temp.root, "outside").apply { mkdirs() }
        Files.createSymbolicLink(File(temp.root, "cache").toPath(), outside.toPath())
        val index = ResourceInventory(input())
        assertEquals("unavailable", state(index)); assertTrue(outside.listFiles()!!.isEmpty())
    }
    @Test fun sdkDraftBypassesCacheAndCannotPoisonNextRequest() {
        val file = attrs(); val params = input(); ResourceInventory(params)
        params.getAsJsonArray("documents").add(JsonObject().apply {
            addProperty("file", file.path); addProperty("text", "<resources><string name=\"sdkDraft\">x</string></resources>")
        })
        val draft = ResourceInventory(params); assertTrue(draft.entries.any { it.name == "sdkDraft" })
        val clean = ResourceInventory(input()); assertEquals("hit", state(clean))
        assertFalse(clean.entries.any { it.name == "sdkDraft" })
    }
    @Test fun cancellationPropagatesWithoutPublishingTemporaryFiles() {
        attrs(); val root = File(temp.root, "sdk/data/res"); val cache = File(temp.root, "cache")
        try {
            SdkResourceCache.load(root, cache) {
                Thread.currentThread().interrupt()
                SdkResourceCache.Snapshot(emptyList(), emptyList(), 0, 0)
            }
            fail("Cancellation swallowed")
        } catch (expected: InterruptedIOException) { }
        finally { Thread.interrupted() }
        assertTrue(cache.listFiles().orEmpty().isEmpty())
    }
    @Test fun prunesOnlyOwnedIndexesAndKeepsAtMostFourPlatforms() {
        val unrelated = write("cache/keep.idx", "keep")
        val orphan = write("cache/.xml-sdk-123.tmp", "killed writer")
        repeat(6) { n -> attrs("sdk$n"); ResourceInventory(input("sdk$n")) }
        assertEquals(4, File(temp.root, "cache").listFiles()!!.count { it.name.startsWith("sdk-") && it.extension == "idx" })
        assertEquals("keep", unrelated.readText())
        assertFalse(orphan.exists())
    }
    @Test fun concurrentSdkChangeDoesNotPublishAnInconsistentIndex() {
        val file = attrs(); val cache = File(temp.root, "cache")
        SdkResourceCache.load(File(temp.root, "sdk/data/res"), cache) {
            file.writeText(file.readText().replace("platform", "modified"))
            SdkResourceCache.Snapshot(emptyList(), emptyList(), 0, 0)
        }
        assertTrue(cache.listFiles().orEmpty().isEmpty())
    }
}
