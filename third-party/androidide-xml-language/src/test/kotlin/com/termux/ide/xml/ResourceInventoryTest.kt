package com.termux.ide.xml

import com.android.aaptcompiler.*
import com.google.gson.*
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class ResourceInventoryTest {
    @get:Rule val temp = TemporaryFolder()
    private fun write(path: String, text: String): File = File(temp.root, path).apply { parentFile.mkdirs(); writeText(text) }
    private fun params(res: File) = JsonObject().apply {
        add("module", JsonObject().apply {
            add("resources", JsonArray().apply { add(res.path) }); add("bootClasspaths", JsonArray())
        }); add("documents", JsonArray())
    }
    @Test fun originalResourceParserUsesUnsavedValuesQualifiersAndNinePatchNames() {
        val source = write("res/values/strings.xml", "<resources><string name=\"disk\">old</string></resources>")
        write("res/values-fr/strings.xml", "<resources><string name=\"translated\">bonjour</string></resources>")
        write("res/drawable/button.9.png", "placeholder")
        val input = params(File(temp.root, "res"))
        input.getAsJsonArray("documents").add(JsonObject().apply {
            addProperty("file", source.path); addProperty("text", "<resources><string name=\"unsaved\">😀</string></resources>")
        })
        val index = ResourceInventory(input)
        assertTrue(index.entries.any { it.name == "unsaved" && it.type == AaptResourceType.STRING })
        assertFalse(index.entries.any { it.name == "disk" })
        assertTrue(index.entries.any { it.name == "translated" })
        assertTrue(index.entries.any { it.name == "button" && it.type == AaptResourceType.DRAWABLE })
        assertTrue(source.readText().contains("disk"))
    }
    @Test fun readsOriginalSdkWidgetHierarchyAndSeparateManifestStyleables() {
        write("sdk/android.jar", "placeholder")
        write("sdk/data/widgets.txt", "Landroid.widget.LinearLayout android.view.ViewGroup android.view.View\nWandroid.widget.TextView android.view.View\n")
        write("sdk/data/res/values/attrs.xml", "<resources><attr name=\"text\" format=\"string\"/></resources>")
        write("sdk/data/res/values/attrs_manifest.xml", "<resources><declare-styleable name=\"AndroidManifestActivity\"><attr name=\"exported\" format=\"boolean\"/></declare-styleable></resources>")
        val input = params(File(temp.root, "res"))
        input.getAsJsonObject("module").getAsJsonArray("bootClasspaths").add(File(temp.root, "sdk/android.jar").path)
        val index = ResourceInventory(input)
        assertEquals(2, index.widgets.size)
        assertEquals(listOf("android.view.ViewGroup", "android.view.View"), index.widgets.first().superclasses)
        assertTrue(index.entries.any { it.namespace == "android" && it.name == "text" })
        assertTrue(index.entries.any { it.namespace == "android-manifest" && it.name == "AndroidManifestActivity" })
    }
    @Test fun refusesDtdEntitiesAndDeepResourceTreesBeforeOriginalParser() {
        for (text in listOf("<!DOCTYPE resources [<!ENTITY read SYSTEM 'file:///should-not-read'>]><resources>&read;</resources>",
                "<resources>" + "<item>".repeat(130) + "</item>".repeat(130) + "</resources>")) {
            try { ResourceInventory.validateXml(text); fail("Unsafe XML accepted") } catch (expected: Exception) { }
        }
        write("res/values/bad.xml", "<!DOCTYPE resources SYSTEM 'https://invalid.invalid/unsafe'><resources/>")
        write("res/values/good.xml", "<resources><bool name=\"enabled\">true</bool></resources>")
        val index = ResourceInventory(params(File(temp.root, "res")))
        assertTrue(index.entries.any { it.name == "enabled" }); assertTrue(index.warnings.any { it.contains("bad.xml") })
    }
}
