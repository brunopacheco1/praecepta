/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.realfiles;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** A DMN file's XML. */
final class Dmn {

    private static final String CAMUNDA = "http://camunda.org/schema/1.0/dmn";
    private static final Pattern STRING = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"", Pattern.DOTALL);

    private Dmn() {
    }

    static Document parse(Path file) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(file.toFile());
    }

    static byte[] bytes(Document document) throws Exception {
        var out = new ByteArrayOutputStream();
        TransformerFactory.newInstance().newTransformer().transform(new DOMSource(document), new StreamResult(out));
        return out.toByteArray();
    }

    static List<Element> children(Node parent, String name) {
        var children = new ArrayList<Element>();
        for (var child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && element.getLocalName().equals(name)) {
                children.add(element);
            }
        }
        return children;
    }

    static List<Element> all(Document document, String name) {
        var elements = new ArrayList<Element>();
        var nodes = document.getElementsByTagNameNS("*", name);
        for (int i = 0; i < nodes.getLength(); i++) {
            elements.add((Element) nodes.item(i));
        }
        return elements;
    }

    /** The FEEL an input expression, an entry or a literal expression holds. */
    static String text(Element expression) {
        var text = children(expression, "text");
        return text.isEmpty() ? "" : text.getFirst().getTextContent();
    }

    static void text(Element expression, String feel) {
        if (children(expression, "text").isEmpty()) {
            expression.appendChild(expression.getOwnerDocument().createElementNS(expression.getNamespaceURI(), "text"));
        }
        children(expression, "text").getFirst().setTextContent(feel);
    }

    static Element expression(Element input) {
        return children(input, "inputExpression").getFirst();
    }

    /** The variable Camunda reads a column from when its input expression is empty. */
    static String inputVariable(Element input) {
        return input.getAttributeNS(CAMUNDA, "inputVariable");
    }

    /** The string literals of some FEEL, without their quotes. */
    static List<String> strings(String feel) {
        return STRING.matcher(feel).results().map(literal -> literal.group(1)).toList();
    }

    /** Some FEEL with every string literal emptied, to look for names in. */
    static String withoutStrings(String feel) {
        return STRING.matcher(feel).replaceAll("\"\"");
    }

    /** Some FEEL whose string literals hold {@code \n} for a line break. */
    static String escapedLineBreaks(String feel) {
        return STRING.matcher(feel).replaceAll(literal ->
                Matcher.quoteReplacement(literal.group().replace("\r", "").replace("\n", "\\n")));
    }
}
