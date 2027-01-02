/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Writes an XML document as Camunda's Modeler does, so that a converted file differs from its source in few lines: white
 * space, comments and CDATA sections as they are, {@code <a />} for an element without content, and the attributes, whose order the
 * parser does not keep, in the Modeler's usual order. It goes through the document without recursion.
 */
final class XmlWriter {

    /** Namespaces, then the id, then the others by name, those of other vocabularies last. */
    private static final Comparator<Attr> MODELER_ORDER = Comparator.comparingInt(XmlWriter::group).thenComparing(Attr::getName);

    /** The elements that hold text, which the Modeler writes with both tags when they are empty. */
    private static final Set<String> TEXTS = Set.of("text", "description");

    private final StringBuilder xml = new StringBuilder();

    private XmlWriter() {
    }

    /** The document as text, which says it is in UTF-8. */
    static String write(Document document) {
        var writer = new XmlWriter();
        writer.xml.append("<?xml version=\"").append(document.getXmlVersion()).append("\" encoding=\"UTF-8\"?>\n");
        for (var node = document.getFirstChild(); node != null; node = node.getNextSibling()) {
            writer.writeTree(node);
            writer.xml.append('\n');
        }
        return writer.xml.toString();
    }

    /** The characters a text takes in the file, where some are references ({@code &amp;}). */
    static int length(String text, boolean attribute) {
        var writer = new XmlWriter();
        writer.escape(text, attribute);
        return writer.xml.length();
    }

    private void writeTree(Node top) {
        var node = top;
        while (true) {
            open(node);
            if (node.getFirstChild() != null) {
                node = node.getFirstChild();
                continue;
            }
            while (node != top && node.getNextSibling() == null) {
                node = node.getParentNode();
                close(node);
            }
            if (node == top) {
                return;
            }
            node = node.getNextSibling();
        }
    }

    private void open(Node node) {
        switch (node.getNodeType()) {
            case Node.ELEMENT_NODE -> {
                xml.append('<').append(node.getNodeName());
                for (var attribute : attributes((Element) node)) {
                    xml.append(' ').append(attribute.getName()).append("=\"");
                    escape(attribute.getValue(), true);
                    xml.append('"');
                }
                if (node.getFirstChild() != null) {
                    xml.append('>');
                } else if (TEXTS.contains(node.getLocalName())) {
                    xml.append("></").append(node.getNodeName()).append('>');
                } else {
                    xml.append(" />");
                }
            }
            case Node.TEXT_NODE -> escape(node.getNodeValue(), false);
            case Node.CDATA_SECTION_NODE -> xml.append("<![CDATA[").append(node.getNodeValue()).append("]]>");
            case Node.COMMENT_NODE -> xml.append("<!--").append(node.getNodeValue()).append("-->");
            case Node.PROCESSING_INSTRUCTION_NODE ->
                    xml.append("<?").append(node.getNodeName()).append(' ').append(node.getNodeValue()).append("?>");
            default -> throw new IllegalStateException("a parsed document without a DTD has no " + node);
        }
    }

    private void close(@Nullable Node element) {
        if (element != null) {
            xml.append("</").append(element.getNodeName()).append('>');
        }
    }

    private static List<Attr> attributes(Element element) {
        var attributes = element.getAttributes();
        return IntStream.range(0, attributes.getLength()).mapToObj(i -> (Attr) attributes.item(i)).sorted(MODELER_ORDER).toList();
    }

    private static int group(Attr attribute) {
        var name = attribute.getName();
        if (name.equals("xmlns")) {
            return 0;
        }
        if (name.startsWith("xmlns:")) {
            return 1;
        }
        if (name.equals("id")) {
            return 2;
        }
        return name.contains(":") ? 4 : 3;
    }

    /**
     * Whether a character is written as a reference. A parser reads white space as a space in an attribute, and a carriage return
     * as a line feed, unless they are written so, as XML 1.1's control characters have to be.
     */
    private static boolean isReference(char c, boolean attribute) {
        if (c == '\n' || c == '\t') {
            return attribute;
        }
        return c < ' ' || c >= 0x7F && c < 0xA0 || c == 0x2028;
    }

    private void escape(String text, boolean attribute) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> xml.append("&amp;");
                case '<' -> xml.append("&lt;");
                case '>' -> xml.append("&gt;");
                case '"' -> xml.append(attribute ? "&quot;" : "\"");
                default -> {
                    if (isReference(c, attribute)) {
                        xml.append("&#").append((int) c).append(';');
                    } else {
                        xml.append(c);
                    }
                }
            }
        }
    }
}
