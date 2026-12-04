package com.termux.ide.designer.widgets;

/** Public JVM getter of the unchanged compiler's Kotlin-internal factory. */
final class SdkXmlFactory {
    static jaxp.xml.stream.XMLInputFactory factory() {
        return com.android.aaptcompiler.XmlUtilKt.getXmlInputFactory();
    }
}
