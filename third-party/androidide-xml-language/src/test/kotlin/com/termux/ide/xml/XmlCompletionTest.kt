package com.termux.ide.xml

import com.google.gson.*
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class XmlCompletionTest {
    @get:Rule val temp = TemporaryFolder()
    private fun write(path: String, text: String) = File(temp.root, path).apply { parentFile.mkdirs(); writeText(text) }
    private fun complete(marked: String, manifest: Boolean = false, setup: (JsonObject) -> Unit = {}): JsonObject {
        write("sdk/android.jar", "placeholder")
        write("sdk/data/widgets.txt", "Landroid.widget.LinearLayout android.view.ViewGroup android.view.View\nWandroid.widget.TextView android.view.View\n")
        write("sdk/data/res/values/attrs.xml", """<resources>
          <declare-styleable name="View"><attr name="visibility"><enum name="visible" value="0"/><enum name="gone" value="8"/></attr><attr name="enabled" format="boolean"/></declare-styleable>
          <declare-styleable name="TextView"><attr name="text" format="string"/><attr name="gravity"><flag name="top" value="1"/><flag name="bottom" value="2"/><flag name="center" value="4"/></attr></declare-styleable>
          <declare-styleable name="LinearLayout_Layout"><attr name="layout_weight" format="float"/></declare-styleable>
          <declare-styleable name="ViewGroup_MarginLayout"><attr name="layout_margin" format="dimension"/></declare-styleable>
        </resources>""")
        write("sdk/data/res/values/attrs_manifest.xml", """<resources><declare-styleable name="AndroidManifest"/>
          <declare-styleable name="AndroidManifestUsesPermission"><attr name="name" format="string"/></declare-styleable>
          <declare-styleable name="AndroidManifestActivity"><attr name="exported" format="boolean"/></declare-styleable></resources>""")
        write("res/values/strings.xml", "<resources><string name=\"disk\">old</string></resources>")
        val file = write(if (manifest) "AndroidManifest.xml" else "res/layout/main.xml", "<unchanged/>")
        val params = JsonObject().apply {
            addProperty("file", file.path); addProperty("text", marked.replace("¦", "")); addProperty("offset", marked.indexOf('¦'))
            addProperty("version", 73); addProperty("projectIdentity", "synced-draft")
            add("documents", JsonArray())
            add("module", JsonObject().apply {
                add("resources", JsonArray().apply { add(File(temp.root, "res").path) })
                add("bootClasspaths", JsonArray().apply { add(File(temp.root, "sdk/android.jar").path) })
            })
        }
        setup(params)
        return XmlCompletion.complete(params).also {
            assertEquals(73, it.get("version").asInt); assertEquals("synced-draft", it.get("projectIdentity").asString)
            assertEquals("<unchanged/>", file.readText())
        }
    }
    private fun names(result: JsonObject) = result.getAsJsonArray("completions").map { it.asJsonObject.get("name").asString }
    private val ns = "xmlns:a=\"http://schemas.android.com/apk/res/android\""
    @Test fun sdkWidgetAndManifestTagsComeFromOriginalMetadata() {
        assertEquals(listOf("TextView"), names(complete("<Text¦View/>")))
        assertEquals(listOf("uses-permission"), names(complete("<manifest><uses-p¦/></manifest>", true)))
        assertEquals(listOf("manifest"), names(complete("<mani¦/>" , true)))
        assertTrue(names(complete("<Invented¦/>" )).isEmpty())
    }
    @Test fun attributesUseWidgetSuperclassesAndActualParentLayoutStyleables() {
        val result = names(complete("<LinearLayout $ns><TextView a:¦/></LinearLayout>"))
        assertTrue(result.toString(), result.containsAll(listOf("a:text", "a:visibility", "a:layout_weight", "a:layout_margin")))
        assertFalse(names(complete("<TextView $ns a:¦/>")).contains("a:layout_weight"))
        assertFalse(names(complete("<TextView $ns a:text=\"already\" a:¦/>")).contains("a:text"))
        assertTrue(names(complete("<LinearLayout $ns><TextView xmlns:a=\"urn:unbound\" a:¦/></LinearLayout>")).isEmpty())
    }
    @Test fun booleanAndEnumValuesRespectRealAttributeDefinitionsAndNamespaces() {
        assertEquals(listOf("true"), names(complete("<TextView $ns a:enabled=\"tr¦\"/>")))
        assertEquals(listOf("gone"), names(complete("<TextView $ns a:visibility='g¦'/>")))
        assertTrue(names(complete("<TextView $ns a:text=\"tr¦\"/>")).isEmpty())
        assertTrue(names(complete("<TextView a:enabled=\"tr¦\"/>")).isEmpty())
        assertEquals(listOf("true"), names(complete("<manifest $ns><application><activity a:exported=\"t¦\"/></application></manifest>", true)))
    }
    @Test fun flagCompletionOnlyReplacesCurrentSegmentAndAvoidsUsedValues() {
        val text = "<TextView $ns a:gravity=\"top|ce¦nter|bottom\"/>"
        val result = complete(text)
        assertEquals(listOf("center"), names(result))
        val item = result.getAsJsonArray("completions")[0].asJsonObject
        val raw = text.replace("¦", "")
        assertEquals("center", raw.substring(item.get("start").asInt, item.get("end").asInt))
        assertTrue(names(complete("<TextView $ns a:gravity=\"top|¦\"/>")).none { it == "top" })
    }
    @Test fun resourceCompletionUsesDraftsIdsAndPlatformQualifierWithoutWriting() {
        val result = complete("<TextView $ns a:text=\"@string/un¦\"/>") { params ->
            params.getAsJsonArray("documents").add(JsonObject().apply {
                addProperty("file", File(temp.root, "res/values/strings.xml").path)
                addProperty("text", "<resources><string name=\"unsaved\">😀</string></resources>")
            })
        }
        assertEquals(listOf("@string/unsaved"), names(result))
        assertEquals(listOf("@id/button"), names(complete("<LinearLayout $ns><TextView a:id=\"@+id/button\" a:text=\"@id/b¦\"/></LinearLayout>")))
        assertTrue(names(complete("<TextView $ns a:text=\"@android:string/disk¦\"/>")).isEmpty())
        assertTrue(names(complete("<TextView $ns a:text=\"@unbound:string/disk¦\"/>")).isEmpty())
    }
    @Test fun customStyleablesUseOnlyBoundResAutoNamespaceAndConflictsAreReported() {
        write("res/values/attrs.xml", "<resources><declare-styleable name=\"Badge\"><attr name=\"tone\"><enum name=\"dark\" value=\"1\"/></attr></declare-styleable></resources>")
        val custom = "xmlns:app=\"http://schemas.android.com/apk/res-auto\""
        assertEquals(listOf("app:tone"), names(complete("<example.Badge $custom app:t¦/>")))
        assertEquals(listOf("dark"), names(complete("<example.Badge $custom app:tone=\"d¦\"/>")))
        write("res/values-night/attrs.xml", "<resources><attr name=\"tone\" format=\"boolean\"/></resources>")
        val result = complete("<example.Badge $custom app:tone=\"¦\"/>")
        assertTrue(names(result).isEmpty()); assertTrue(result.toString(), result.getAsJsonObject("inventory").getAsJsonArray("warnings").toString().contains("Conflicting"))
    }
    @Test fun commentsTextAndUnsupportedFilesNeverProduceGuessedCandidates() {
        assertTrue(names(complete("<TextView $ns><!-- <Text¦ --></TextView>")).isEmpty())
        assertTrue(names(complete("<TextView $ns>Text¦</TextView>")).isEmpty())
        try { complete("<!DOCTYPE x><Text¦/>"); fail("DTD accepted") } catch (expected: IllegalArgumentException) { }
    }
    @Test fun tolerantOriginalDomCompletesUnfinishedTagAttributeAndValue() {
        assertEquals(listOf("TextView"), names(complete("<Text¦")))
        assertEquals(listOf("a:text"), names(complete("<TextView $ns a:te¦")))
        assertEquals(listOf("true"), names(complete("<TextView $ns a:enabled=\"tr¦")))
    }
}
