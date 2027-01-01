/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.dmn;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/**
 * Parses DMN XML, safely, and reads its elements: the DOM helpers the readers of this package share, and the names of
 * the elements and attributes they read.
 */
final class DmnXml {

    static final String TYPE_REF = "typeRef";
    static final String INPUT_DATA = "inputData";
    static final String DECISION = "decision";
    static final String DECISION_TABLE = "decisionTable";
    static final String VARIABLE = "variable";
    static final String LABEL = "label";
    static final String OUTPUT_ENTRY = "outputEntry";
    static final String DEFAULT_OUTPUT_ENTRY = "defaultOutputEntry";
    static final String AGGREGATION = "aggregation";
    private static final String EXPRESSION_LANGUAGE = "expressionLanguage";
    /** The aggregation that counts the outputs, which says nothing of their type. */
    static final String COUNT = "COUNT";

    /**
     * The deepest a DMN file's elements nest: the limit the JDK's parser sets under secure processing from Java 24
     * ({@code jdk.xml.maxElementDepth}), set here on every JDK, so that a file reads the same on each. Without it, Java
     * 21 read a boxed expression of any depth, by recursion, until the stack overflowed (#178).
     */
    static final int MAX_ELEMENT_DEPTH = 100;

    private DmnXml() {
    }

    /**
     * The model's {@code definitions} element, parsed with DTDs and external entities disabled, and elements nested at
     * most {@link #MAX_ELEMENT_DEPTH} levels. The parser is the JDK's own ({@code newDefaultInstance}), which these
     * settings are written for, never one JAXP would look up on the class path or through the
     * {@code javax.xml.parsers.DocumentBuilderFactory} property.
     */
    static Element parseModel(InputStream dmn) {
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
            var root = factory.newDocumentBuilder().parse(dmn).getDocumentElement();
            if (!root.getLocalName().equals("definitions")) {
                throw new InvalidDecisionTableException("Not a DMN model: root element is <%s>".formatted(root.getTagName()));
            }
            return root;
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new InvalidDecisionTableException("Cannot read DMN model: " + e.getMessage());
        }
    }

    /** A model's namespace, by which other models import it; empty if it has none. */
    static String namespaceOf(Element root) {
        return root.getAttribute("namespace").strip();
    }

    /** The elements of that local name within {@code parent}, at any depth, in document order. */
    static List<Element> descendants(Element parent, String localName) {
        var nodes = parent.getElementsByTagNameNS("*", localName);
        var elements = new ArrayList<Element>(nodes.getLength());
        for (int i = 0; i < nodes.getLength(); i++) {
            elements.add((Element) nodes.item(i));
        }
        return elements;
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

    /** The first child element of that local name, or null if there is none. */
    static @Nullable Element child(Element parent, String localName) {
        var found = children(parent, localName);
        return found.isEmpty() ? null : found.getFirst();
    }

    /** The element's {@code name} attribute, or its {@code fallback} attribute if it has no name. */
    static String nameOr(Element element, String fallback) {
        var name = element.getAttribute("name");
        return name.isBlank() ? element.getAttribute(fallback) : name;
    }

    /** The text of an element's {@code <text>} child (DMN expressions), or its own text. */
    static String textOf(Element element) {
        var text = child(element, "text");
        return (text == null ? element : text).getTextContent();
    }

    /** The text of a child such as {@code <inputValues>}, or null if there is none or it is blank. */
    static @Nullable String nonBlankText(Element parent, String localName) {
        var element = child(parent, localName);
        if (element == null) {
            return null;
        }
        var text = textOf(element);
        return text.isBlank() ? null : text;
    }

    /**
     * Rejects an expression in another language than FEEL: the one its {@code expressionLanguage} names, else the one the
     * model's {@code definitions} names, else FEEL. FEEL is the language by any of the names files give it ({@code feel},
     * each version's namespace), but not B-FEEL, which gives other values for the same text.
     *
     * @param what the expression, as the error names it, with its verb: {@code literal expression is}
     */
    static void checkFeel(Element expression, String what, String where) {
        var language = expression.getAttribute(EXPRESSION_LANGUAGE).strip();
        if (language.isEmpty()) {
            language = expression.getOwnerDocument().getDocumentElement().getAttribute(EXPRESSION_LANGUAGE).strip();
        }
        var name = language.toUpperCase(Locale.ROOT);
        if (!name.isEmpty() && (!name.contains("FEEL") || name.contains("B-FEEL"))) {
            throw new InvalidDecisionTableException("%s: its %s in '%s'; Praecepta reads FEEL".formatted(where, what, language));
        }
    }

    /** As {@link #nonBlankText}, of a child whose text is FEEL ({@link #checkFeel}), checked where it has some. */
    static @Nullable String feelText(Element parent, String localName, String what, String where) {
        var text = nonBlankText(parent, localName);
        if (text != null) {
            checkFeel(Objects.requireNonNull(child(parent, localName), "a child with a text"), what, where);
        }
        return text;
    }

    /** The {@code typeRef} of an element's variable (a decision's, an input data's), blank if it has none. */
    static String variableTypeRef(Element element) {
        var variable = child(element, VARIABLE);
        return variable == null ? "" : variable.getAttribute(TYPE_REF);
    }
}
