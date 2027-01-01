/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.realfiles;

import static io.github.brunopacheco1.praecepta.realfiles.Dmn.children;
import static io.github.brunopacheco1.praecepta.realfiles.Dmn.text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * Inputs for a decision table, from the file alone: the paths its expressions read say what an input looks like, and its
 * cells which values matter. Most cases aim at one rule, each in turn; the others are random. The seed is fixed, so a
 * file always gets the same inputs.
 */
final class Inputs {

    /** A name, or a path of names, each with an index or none: {@code additionalData.Data.types[1]}. */
    private static final Pattern PATH = Pattern.compile("(?<![\\w.\"])([A-Za-z_]\\w*(?:\\s*\\[\\s*-?\\d+\\s*])?"
            + "(?:\\s*\\.\\s*[A-Za-z_]\\w*(?:\\s*\\[\\s*-?\\d+\\s*])?)*)");
    /** FEEL's keywords, and the words of its functions and types that the files use. */
    private static final Set<String> WORDS = Set.of(("if then else null not and or true false count some every in satisfies for return "
            + "function sort flatten number string date time duration today now contains list lower upper case replace substring length "
            + "matches is defined between instance of get value entries item x y index append concatenate union distinct values "
            + "join split before after starts ends with min max sum all any floor ceiling decimal abs day month year week reverse "
            + "remove insert sublist").split(" "));
    private static final Set<String> TYPED = Set.of("boolean", "integer", "long", "double", "number");
    private static final List<Object> NUMBERS = List.of(0, 1, 5, 100, 5000, 100000, 100001, 250000);
    private static final List<Object> TEXTS = List.of("Yes", "No", "text", "7");

    /** What the files read at one path: an entry of a context, a list's elements, a value. */
    private static final class Shape {
        private final Map<String, Shape> entries = new LinkedHashMap<>();
        private final Set<Object> values = new LinkedHashSet<>();
        private boolean list;
        private String type = "";
    }

    private final Random random = new Random(42);
    private final Shape root = new Shape();
    /** The {@code value} of a collection's elements, whose expressions bind them to names of their own. */
    private final Shape element;
    /** The names that are decisions' values, not inputs. */
    private final Set<String> decisionNames = new HashSet<>();
    private final List<Element> rules;
    /** Per column of the main table, the values its input expression reads. */
    private final List<List<Shape>> columns;
    private int next;

    Inputs(Document document, Element main) {
        var decisions = Dmn.all(document, "decision");
        for (var decision : decisions) {
            decisionNames.add(decision.getAttribute("id"));
            decisionNames.add(decision.getAttribute("name"));
            children(decision, "variable").forEach(variable -> decisionNames.add(variable.getAttribute("name")));
            if (decision != decisions.getFirst()) {
                children(decision, "decisionTable").forEach(table -> children(table, "output")
                        .forEach(output -> decisionNames.add(output.getAttribute("name"))));
            }
        }
        var byTable = new HashMap<Element, List<List<Shape>>>();
        for (var decision : decisions) {
            children(decision, "literalExpression").forEach(expression -> literalExpression(text(expression)));
            children(decision, "decisionTable").forEach(table -> byTable.put(table, table(table)));
        }
        rules = children(main, "rule");
        columns = byTable.get(main);
        element = root.entries.getOrDefault("value", new Shape());
        root.entries.remove("value");
    }

    private void literalExpression(String feel) {
        for (var path : paths(feel)) {
            var shape = shape(path);
            var last = path.replaceAll(".*\\.", "");
            if (shape.type.isEmpty() && !Pattern.compile(Pattern.quote(last) + "\\s*!?=\\s*(true|false)").matcher(feel).find()) {
                shape.type = "string";
            }
            Dmn.strings(feel).stream().limit(8).forEach(shape.values::add);
        }
    }

    private List<List<Shape>> table(Element table) {
        var read = new ArrayList<List<Shape>>();
        for (var input : children(table, "input")) {
            var written = text(Dmn.expression(input));
            var feel = written.isBlank() ? Dmn.inputVariable(input) : written;
            var shapes = new ArrayList<Shape>();
            for (var path : paths(feel)) {
                var shape = shape(path);
                shapes.add(shape);
                type(shape, Dmn.expression(input).getAttribute("typeRef"), feel);
                Dmn.strings(feel).stream().filter(string -> !string.isEmpty()).forEach(shape.values::add);
            }
            read.add(shapes);
        }
        for (var rule : children(table, "rule")) {
            var cells = children(rule, "inputEntry");
            for (int i = 0; i < cells.size(); i++) {
                var cell = text(cells.get(i));
                paths(cell).forEach(path -> shape(path).values.addAll(Dmn.strings(cell)));
                read.get(i).stream().filter(shape -> shape.entries.isEmpty()).forEach(shape -> shape.values.addAll(Dmn.strings(cell)));
            }
            children(rule, "outputEntry").forEach(entry -> paths(text(entry)).forEach(this::shape));
        }
        return read;
    }

    /** A value has its column's type when the column's expression only passes it on. */
    private static void type(Shape shape, String type, String feel) {
        boolean computed = Pattern.compile("count|contains|string length|[<>]|[^!]=\\s*(true|false)").matcher(feel).find();
        if (TYPED.contains(type) && !computed && Dmn.strings(feel).stream().allMatch(String::isEmpty)) {
            shape.type = type;
        } else if (type.equals("string") && shape.type.isEmpty()) {
            shape.type = "string";
        }
    }

    private List<String> paths(String feel) {
        var paths = new ArrayList<String>();
        for (var match : PATH.matcher(Dmn.withoutStrings(feel)).results().toList()) {
            var path = match.group(1).replaceAll("\\s+", "");
            var name = path.replaceAll("[.\\[].*", "");
            if (path.startsWith("value.")) {
                paths.add(path);
            } else if (Set.of("item", "x", "y").contains(name) && path.contains(".value.")) {
                paths.add(path.substring(path.indexOf("value.")));
            } else if (!WORDS.contains(name) && !decisionNames.contains(name)) {
                paths.add(path);
            }
        }
        return paths;
    }

    private Shape shape(String path) {
        var shape = root;
        for (var step : path.split("\\.")) {
            var name = step.replaceAll("\\[.*", "");
            shape = shape.entries.computeIfAbsent(name, missing -> new Shape());
            shape.list |= step.contains("[");
        }
        return shape;
    }

    /** The next case: eight of ten aim at a rule. */
    Map<String, Object> next() {
        var aimed = new HashMap<Shape, Object>();
        if (next % 10 < 8 && !rules.isEmpty()) {
            aimAt(rules.get((next / 10 * 8 + next % 10) % rules.size()), aimed);
        }
        next++;
        var inputs = new LinkedHashMap<String, Object>();
        root.entries.forEach((name, shape) -> inputs.put(name, value(name, shape, aimed, 0)));
        return inputs;
    }

    private void aimAt(Element rule, Map<Shape, Object> aimed) {
        var cells = children(rule, "inputEntry");
        for (int i = 0; i < cells.size(); i++) {
            var cell = text(cells.get(i)).strip();
            var shapes = columns.get(i).stream().filter(shape -> shape.entries.isEmpty()).toList();
            var strings = Dmn.strings(cell);
            Object value = null;
            if (!strings.isEmpty()) {
                value = strings.get(random.nextInt(strings.size()));
            } else if (cell.equals("true") || cell.equals("false")) {
                value = shapes.stream().anyMatch(shape -> TYPED.contains(shape.type)) ? Boolean.valueOf(cell) : cell.equals("true") ? "Yes" : "No";
            }
            if (value != null) {
                for (var shape : shapes) {
                    aimed.put(shape, value);
                }
            }
        }
    }

    private Object value(String name, Shape shape, Map<Shape, Object> aimed, int depth) {
        Object value;
        if (aimed.containsKey(shape)) {
            value = aimed.get(shape);
        } else if (!shape.entries.isEmpty()) {
            value = aimedWithin(shape, aimed) || random.nextInt(12) > 0 ? context(shape, aimed, depth) : null;
        } else {
            value = random.nextInt(9) == 0 ? null : simple(name, shape);
        }
        boolean list = shape.list || name.endsWith("Collection");
        return list && !(value instanceof List) ? elements(value, aimed, depth) : value;
    }

    private Object simple(String name, Shape shape) {
        if (shape.type.equals("boolean")) {
            return random.nextBoolean();
        }
        if (TYPED.contains(shape.type)) {
            return pick(NUMBERS);
        }
        if (!shape.values.isEmpty() && random.nextInt(6) > 0) {
            return pick(List.copyOf(shape.values));
        }
        var lowerCase = name.toLowerCase(Locale.ROOT);
        if (lowerCase.contains("date") || lowerCase.contains("until")) {
            return "2026-0" + (1 + random.nextInt(9)) + "-1" + random.nextInt(10);
        }
        if (shape.type.isEmpty() && random.nextInt(5) == 0) {
            return true;
        }
        return pick(TEXTS);
    }

    private Object pick(List<?> values) {
        return values.get(random.nextInt(values.size()));
    }

    private Map<String, Object> context(Shape shape, Map<Shape, Object> aimed, int depth) {
        var context = new LinkedHashMap<String, Object>();
        shape.entries.forEach((name, entry) -> context.put(name,
                aimedWithin(entry, aimed) || random.nextInt(10) > 0 ? value(name, entry, aimed, depth + 1) : null));
        return context;
    }

    /** A collection as the case system writes one: elements with an id and a value. */
    private List<Object> elements(Object value, Map<Shape, Object> aimed, int depth) {
        var elements = new ArrayList<>();
        int size = depth < 4 ? random.nextInt(4) : 0;
        for (int i = 0; i < size; i++) {
            if (value instanceof Map || element.entries.isEmpty()) {
                elements.add(value);
            } else {
                var entry = new LinkedHashMap<String, Object>();
                entry.put("id", "id" + i);
                entry.put("value", context(element, aimed, depth + 2));
                elements.add(entry);
            }
        }
        return elements;
    }

    private static boolean aimedWithin(Shape shape, Map<Shape, Object> aimed) {
        return aimed.containsKey(shape) || shape.entries.values().stream().anyMatch(entry -> aimedWithin(entry, aimed));
    }
}
