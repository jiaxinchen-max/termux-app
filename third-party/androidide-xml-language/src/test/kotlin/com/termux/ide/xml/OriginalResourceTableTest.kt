package com.termux.ide.xml

import com.android.aaptcompiler.*
import com.android.utils.StdLogger
import org.junit.Assert.*
import org.junit.Test

/** Runs only on the remote builder: real original parser/table, no synthesized resource inventory. */
class OriginalResourceTableTest {
    @Test fun extractsRealResourceValuesStyleablesAndEnumMetadata() {
        val table = ResourceTable()
        val extractor = TableExtractor(table, Source("values/resources.xml"), ConfigDescription(),
            TableExtractorOptions(errorOnPositionalArgs = false), BlameLogger(StdLogger(StdLogger.Level.ERROR)))
        extractor.extract("""<resources>
            <string name="greeting">Hello 😀</string>
            <color name="accent">#123456</color>
            <declare-styleable name="CustomView"><attr name="mode"><enum name="small" value="0"/><enum name="large" value="1"/></attr></declare-styleable>
        </resources>""".byteInputStream())
        assertNotNull(table.findResource(parseResourceName("string/greeting")!!.resourceName))
        assertNotNull(table.findResource(parseResourceName("color/accent")!!.resourceName))
        assertNotNull(table.findResource(parseResourceName("styleable/CustomView")!!.resourceName))
        val attr = table.findResource(parseResourceName("attr/mode")!!.resourceName)!!
        val value = attr.entry.values.first().value as AttributeResource
        assertEquals(2, value.symbols.size)
    }
}
