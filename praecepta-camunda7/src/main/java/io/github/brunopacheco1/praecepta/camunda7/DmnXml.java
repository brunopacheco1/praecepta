/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/** Parses DMN XML, safely, and reads and changes its elements. */
final class DmnXml {

    /** The deepest a DMN file's elements nest, as in the engine's reader. */
    private static final int MAX_ELEMENT_DEPTH = 100;

    /** What a CDATA section can hold: no character that only a reference writes, as XmlWriter has them, such as a carriage return. */
    private static final Pattern PLAIN = Pattern.compile("[\\n\\t -~\\u00A0-\\uFFFF&&[^\\u2028]]*+");

    private DmnXml() {
    }

    /**
     * The model's {@code definitions} element. The settings are those of the engine's own reader (its {@code DmnXml}, which
     * is not public), kept the same by {@code HostileFilesTest}: the JDK's parser, no DTD, no external entity, no XInclude,
     * and a limit to how deep elements nest.
     *
     * @throws InvalidDecisionTableException if it is not a DMN model
     */
    static Element parse(InputStream dmn) {
        try {
            var factory = DocumentBuilderFactory.newDefaultInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setAttribute("jdk.xml.maxElementDepth", String.valueOf(MAX_ELEMENT_DEPTH));
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler()); // the parser's own prints on standard error too
            var root = builder.parse(dmn).getDocumentElement();
            if (!"definitions".equals(root.getLocalName())) {
                throw new InvalidDecisionTableException("Not a DMN model: root element is <%s>".formatted(root.getTagName()));
            }
            return root;
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new InvalidDecisionTableException("Cannot read DMN model: " + e.getMessage());
        }
    }

    /** The child elements of that local name, in document order. */
    static List<Element> children(Element parent, String localName) {
        var elements = new ArrayList<Element>();
        for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node.getNodeType() == Node.ELEMENT_NODE && localName.equals(node.getLocalName())) {
                elements.add((Element) node);
            }
        }
        return elements;
    }

    static @Nullable Element child(Element parent, String localName) {
        var found = children(parent, localName);
        return found.isEmpty() ? null : found.getFirst();
    }

    /** The elements of that local name at any depth, in document order, found before any of them is changed. */
    static List<Element> descendants(Element parent, String localName) {
        var nodes = parent.getElementsByTagNameNS("*", localName);
        var elements = new ArrayList<Element>();
        for (int i = 0; i < nodes.getLength(); i++) {
            elements.add((Element) nodes.item(i));
        }
        return elements;
    }

    /** The text an element holds in its {@code <text>}; empty if it has none. */
    static String text(@Nullable Element element) {
        var text = element == null ? null : child(element, "text");
        return text == null ? "" : text.getTextContent().strip();
    }

    /** Replaces an element's text, in a CDATA section if it was in one; the comments beside it stay, after it. */
    static void setText(Element element, String value) {
        var text = child(element, "text");
        if (text == null) {
            text = create(element, "text");
            element.appendChild(text);
        }
        var document = element.getOwnerDocument();
        Node written = document.createTextNode(value);
        for (var node = text.getFirstChild(); node != null;) {
            var next = node.getNextSibling();
            if (node.getNodeType() == Node.CDATA_SECTION_NODE && !value.contains("]]>") && PLAIN.matcher(value).matches()) {
                written = document.createCDATASection(value);
            }
            if (node.getNodeType() != Node.COMMENT_NODE) {
                text.removeChild(node);
            }
            node = next;
        }
        text.insertBefore(written, text.getFirstChild());
    }

    /** A new element of the model's namespace, with these attributes (name, value, ...), not yet in the model. */
    static Element create(Element model, String localName, String... attributes) {
        var root = model.getOwnerDocument().getDocumentElement();
        var name = root.getPrefix() == null ? localName : root.getPrefix() + ":" + localName;
        var element = model.getOwnerDocument().createElementNS(root.getNamespaceURI(), name);
        for (int i = 0; i < attributes.length; i += 2) {
            element.setAttribute(attributes[i], attributes[i + 1]);
        }
        return element;
    }

    /**
     * Adds an element before {@code next}, or after the last element if that is null, on a line of its own, indented as its
     * neighbour is.
     */
    static void insert(Element parent, Element added, @Nullable Element next) {
        var neighbour = next;
        for (var node = parent.getLastChild(); neighbour == null && node != null; node = node.getPreviousSibling()) {
            neighbour = node instanceof Element last ? last : null;
        }
        if (neighbour == null) {
            parent.appendChild(added);
            return;
        }
        var before = neighbour.getPreviousSibling();
        var space = before != null && before.getNodeType() == Node.TEXT_NODE && before.getNodeValue().isBlank() ? before.getNodeValue() : "";
        parent.insertBefore(added, next == null ? neighbour.getNextSibling() : next);
        if (!space.isEmpty()) {
            parent.insertBefore(added.getOwnerDocument().createTextNode(space), next == null ? added : next);
            indent(added, space + "  ");
        }
    }

    /** Puts each element within a new one on a line of its own. */
    private static void indent(Element added, String space) {
        var elements = new ArrayList<Element>();
        for (var node = added.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                elements.add(element);
            }
        }
        for (var element : elements) {
            added.insertBefore(added.getOwnerDocument().createTextNode(space), element);
            indent(element, space + "  ");
        }
        if (!elements.isEmpty()) {
            added.appendChild(added.getOwnerDocument().createTextNode(space.substring(0, space.length() - 2)));
        }
    }

    /** Removes an element and the white space before it. */
    static void remove(Element element) {
        var parent = element.getParentNode();
        var before = element.getPreviousSibling();
        if (before != null && before.getNodeType() == Node.TEXT_NODE && before.getNodeValue().isBlank()) {
            parent.removeChild(before);
        }
        parent.removeChild(element);
    }

    /** What an element is called: its name, or its id if it has none, as the engine's reader has it. */
    static String nameOf(Element element) {
        var name = element.getAttribute("name").strip();
        return name.isEmpty() ? element.getAttribute("id").strip() : name;
    }
}
