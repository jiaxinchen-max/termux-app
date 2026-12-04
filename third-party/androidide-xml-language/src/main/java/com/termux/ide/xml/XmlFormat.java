package com.termux.ide.xml;

import com.itsaky.androidide.lsp.models.TextEdit;
import com.itsaky.androidide.lsp.xml.providers.format.XMLFormatter;
import java.io.*;
import java.util.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.eclipse.lemminx.dom.*;
import org.w3c.dom.*;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/** Original formatter with host-side preservation of XML data and bounded parsing. */
public final class XmlFormat {
    public static String format(String text, String uri) throws Exception {
        if (text.length() > 128 * 1024) throw new IOException("XML document exceeds editor limit");
        boolean bom = text.startsWith("\ufeff");
        if (bom) text = text.substring(1);
        String before = signature(text);
        DOMDocument original = DOMParser.getInstance().parse(text, uri, null, false);
        List<? extends TextEdit> edits = new XMLFormatter().format(original, null);
        if (edits == null || edits.size() != 1) throw new IOException("XML formatter did not produce a document edit");
        TextEdit edit = edits.get(0);
        if (original.getTextDocument().offsetAt(edit.getRange().getStart()) != 0 ||
                original.getTextDocument().offsetAt(edit.getRange().getEnd()) != text.length())
            throw new IOException("XML formatter returned an incomplete edit");
        String formatted = preserveContent(text, original, edit.getNewText(), uri);
        if (formatted.length() + (bom ? 1 : 0) > 128 * 1024 || !before.equals(signature(formatted)))
            throw new IOException("XML formatting would change document content");
        return (bom ? "\ufeff" : "") + formatted;
    }

    private static String preserveContent(String source, DOMDocument original, String output, String uri) throws IOException {
        List<DOMElement> a = new ArrayList<>(), b = new ArrayList<>();
        collect(original, a); collect(DOMParser.getInstance().parse(output, uri, null, false), b);
        if (a.size() != b.size()) throw new IOException("XML element inventory changed");
        StringBuilder result = new StringBuilder(output);
        List<int[]> regions = new ArrayList<>();
        int protectedEnd = -1;
        for (int i = 0; i < a.size(); i++) {
            DOMElement old = a.get(i), next = b.get(i);
            if (!old.getTagName().equals(next.getTagName())) throw new IOException("XML element order changed");
            if (old.getStart() < protectedEnd || !old.hasEndTag()) continue;
            boolean protect = "preserve".equals(old.getAttribute("xml:space")) ||
                old.getTagName().equals("string") || old.getTagName().equals("item");
            boolean hasElement = false, hasText = false;
            for (DOMNode child : old.getChildren()) {
                hasElement |= child.isElement(); hasText |= child.isText();
                protect |= child.isCDATA() || (child.isText() && !((DOMText) child).isWhitespace());
            }
            protect |= hasText && !hasElement;
            if (!protect) continue;
            if (!next.hasEndTag()) throw new IOException("XML text container was removed");
            regions.add(new int[] {next.getStartTagCloseOffset() + 1, next.getEndTagOpenOffset(),
                old.getStartTagCloseOffset() + 1, old.getEndTagOpenOffset()});
            protectedEnd = old.getEnd();
        }
        for (int i = regions.size() - 1; i >= 0; i--) {
            int[] r = regions.get(i); result.replace(r[0], r[1], source.substring(r[2], r[3]));
        }
        return result.toString();
    }
    private static void collect(DOMNode node, List<DOMElement> result) {
        if (node.isElement()) result.add((DOMElement) node);
        for (DOMNode child : node.getChildren()) collect(child, result);
    }

    // Use the JDK's non-resolving strict parser before the upstream tolerant parser.
    // The signature includes data/attributes/comments/CDATA; only element indentation is ignored.
    private static String signature(String text) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        var builder = factory.newDocumentBuilder();
        builder.setEntityResolver((publicId, systemId) -> { throw new IOException("External XML entities are unsupported"); });
        builder.setErrorHandler(new DefaultHandler() {
            @Override public void error(SAXParseException e) throws SAXParseException { throw e; }
            @Override public void fatalError(SAXParseException e) throws SAXParseException { throw e; }
        });
        Document document = builder.parse(new InputSource(new StringReader(text)));
        StringBuilder result = new StringBuilder();
        append(result, document.getXmlVersion());
        append(result, Boolean.toString(document.getXmlStandalone()));
        append(result, Objects.toString(document.getXmlEncoding(), ""));
        signature(document, result, false, 0, new int[1]);
        return result.toString();
    }
    private static void signature(Node node, StringBuilder out, boolean preserve, int depth, int[] count) throws IOException {
        if (depth > 256 || ++count[0] > 20000) throw new IOException("XML structure exceeds formatter limits");
        if (node instanceof Element) {
            Element element = (Element) node;
            String space = element.getAttributeNS(XMLConstants.XML_NS_URI, "space");
            if (!space.isEmpty()) preserve = "preserve".equals(space);
            preserve |= element.getTagName().equals("string") || element.getTagName().equals("item");
            boolean hasElement = false, hasText = false;
            for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
                hasElement |= child instanceof Element; hasText |= child.getNodeType() == Node.TEXT_NODE;
                preserve |= child.getNodeType() == Node.CDATA_SECTION_NODE ||
                    (child.getNodeType() == Node.TEXT_NODE && !child.getNodeValue().trim().isEmpty());
            }
            preserve |= hasText && !hasElement;
            append(out, "element"); append(out, node.getNodeName());
            TreeMap<String, String> attributes = new TreeMap<>();
            for (int i = 0; i < node.getAttributes().getLength(); i++) {
                Node attr = node.getAttributes().item(i); attributes.put(attr.getNodeName(), attr.getNodeValue());
            }
            for (var entry : attributes.entrySet()) { append(out, entry.getKey()); append(out, entry.getValue()); }
            append(out, "/attributes");
        } else if (node.getNodeType() != Node.DOCUMENT_NODE) {
            if (node.getNodeType() == Node.TEXT_NODE && !preserve && node.getNodeValue().trim().isEmpty()) return;
            append(out, Integer.toString(node.getNodeType())); append(out, node.getNodeName()); append(out, node.getNodeValue());
        }
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling())
            signature(child, out, preserve, depth + 1, count);
        append(out, "/node");
    }
    private static void append(StringBuilder out, String value) { out.append(value.length()).append(':').append(value); }
    private XmlFormat() { }
}
