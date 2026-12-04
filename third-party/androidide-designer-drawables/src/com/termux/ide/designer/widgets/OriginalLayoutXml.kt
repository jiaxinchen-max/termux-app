package com.termux.ide.designer.widgets

import android.util.Xml
import com.android.aapt.Resources.XmlNode
import com.android.aaptcompiler.*
import com.termux.ide.plugin.api.LayoutXmlPlugin
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import jaxp.xml.stream.XMLInputFactory
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xmlpull.v1.XmlPullParser

/** SDK boundary around the unchanged remotely compiled AndroidIDE/AAPT XmlProcessor. */
class OriginalLayoutXml : LayoutXmlPlugin {
    override fun parse(sourcePath: String, xml: String): Document {
        try {
            val processor = process(sourcePath, xml)
            if (processor.xmlResources.size != 1) throw IOException("Inline aapt resources require the full inflater resource bridge")
            val proto = processor.xmlResources.singleOrNull()?.xmlProto ?: throw IOException("Missing layout root")
            if (proto.nodeCase != XmlNode.NodeCase.ELEMENT) throw IOException("Missing layout element")
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument()
            append(document, null, proto, emptyMap())
            return document
        } catch (failure: IOException) { throw failure
        } catch (failure: Exception) { throw IOException("Original layout XML: ${failure.message}", failure) }
    }

    fun process(sourcePath: String, xml: String): XmlProcessor {
            checkInput(xml)
            val source = Source(sourcePath)
            val entry = java.io.File(sourcePath).name.substringBeforeLast('.').ifEmpty { "preview" }
            val file = ResourceFile(ResourceName("", AaptResourceType.LAYOUT, entry), ConfigDescription(), source, ResourceFile.Type.ProtoXml)
            val processor = XmlProcessor(source, null)
            // The original compiler exposes a shared factory. Configure and use it under
            // the same monitor; no resolver/network/filesystem access is permitted.
            val xmlInputFactory = SdkXmlFactory.factory()
            synchronized(xmlInputFactory) {
                xmlInputFactory.setProperty(XMLInputFactory.SUPPORT_DTD, false)
                xmlInputFactory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
                xmlInputFactory.xmlResolver = jaxp.xml.stream.XMLResolver { _, _, _, _ -> throw IOException("External XML entities are disabled") }
                ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)).use { processor.process(file, it) }
            }
            return processor
    }

    fun validateSnapshot(xml: String) = checkInput(xml)

    private fun checkInput(xml: String) {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Layout XML cancelled")
        if (xml.length > 1024 * 1024 || xml.contains("<!DOCTYPE") || xml.contains("<!ENTITY")) throw IOException("Unsupported layout declaration or size")
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))
        var nodes = 0; var events = 0; var roots = 0
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Layout XML cancelled")
            val event = parser.nextToken()
            if (++events > 32768) throw IOException("Layout XML event limit")
            if (event == XmlPullParser.END_DOCUMENT) break
            if (event == XmlPullParser.DOCDECL || event == XmlPullParser.ENTITY_REF && parser.text == null) throw IOException("Unsupported XML entity")
            if (event == XmlPullParser.START_TAG) {
                if (++nodes > 4096 || parser.depth > 64 || parser.attributeCount > 128 || parser.depth == 1 && ++roots > 1) throw IOException("Layout XML structure limit")
            }
        }
        if (roots != 1) throw IOException("Missing layout root")
    }

    private fun append(document: Document, parent: Element?, node: XmlNode, inherited: Map<String,String>) {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Layout XML cancelled")
        if (node.nodeCase == XmlNode.NodeCase.TEXT) { parent?.appendChild(document.createTextNode(node.text)); return }
        if (node.nodeCase != XmlNode.NodeCase.ELEMENT) return
        val source = node.element
        val scope = inherited.toMutableMap()
        for (ns in source.namespaceDeclarationList) scope[ns.prefix] = ns.uri
        fun prefix(uri: String, attribute: Boolean): String {
            if (uri.isEmpty()) return ""
            if (uri == "http://www.w3.org/XML/1998/namespace") return "xml:"
            val name = scope.entries.firstOrNull { it.value == uri && (!attribute || it.key.isNotEmpty()) }?.key
                ?: throw IOException("Undeclared namespace: $uri")
            return if (name.isEmpty()) "" else "$name:"
        }
        val element = document.createElementNS(source.namespaceUri.ifEmpty { null }, prefix(source.namespaceUri, false) + source.name)
        for (ns in source.namespaceDeclarationList) element.setAttributeNS("http://www.w3.org/2000/xmlns/", if (ns.prefix.isEmpty()) "xmlns" else "xmlns:${ns.prefix}", ns.uri)
        for (attr in source.attributeList) element.setAttributeNS(attr.namespaceUri.ifEmpty { null }, prefix(attr.namespaceUri, true) + attr.name, attr.value)
        if (parent == null) document.appendChild(element) else parent.appendChild(element)
        for (child in source.childList) append(document, element, child, scope)
    }
}
