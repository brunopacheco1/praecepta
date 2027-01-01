/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import static io.github.brunopacheco1.praecepta.camunda7.Changes.quoted;
import static io.github.brunopacheco1.praecepta.camunda7.DmnXml.child;
import static io.github.brunopacheco1.praecepta.camunda7.DmnXml.children;
import static io.github.brunopacheco1.praecepta.camunda7.DmnXml.setText;
import static io.github.brunopacheco1.praecepta.camunda7.DmnXml.text;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/** Converts what is particular to Camunda 7 within one decision table: its inputs, its input entries and its outputs. */
final class TableConverter {

    static final String TYPE_REF = "typeRef";

    private static final String CAMUNDA = "http://camunda.org/schema/1.0/dmn";
    /** What an input was called first, which the DOM keeps with it and no file has. */
    private static final String NAME = "praecepta.name";
    private static final String INPUT_VARIABLE = "inputVariable";
    /** The name Camunda 7 gives an input's value where {@code camunda:inputVariable} gives none. */
    private static final String DEFAULT_VARIABLE = "cellInput";

    private final Element table;
    private final String decision;
    private final Cells cells;
    private final NavigableSet<String> paths;
    private final Changes changes;
    private final List<Element> inputs;
    private final List<Element> rules;

    /**
     * @param decision the decision, as the lines name it
     * @param paths    the paths the file reads
     */
    TableConverter(Element table, String decision, Cells cells, NavigableSet<String> paths, Changes changes) {
        this.table = table;
        this.decision = decision;
        this.cells = cells;
        this.paths = paths;
        this.changes = changes;
        this.inputs = children(table, "input");
        this.rules = children(table, "rule");
    }

    void convert() {
        outputs();
        for (int i = 0; i < inputs.size(); i++) {
            input(i);
        }
        distinctExpressions();
    }

    /** An input, as the lines name it: by its place, and its label, or else its expression or variable, as they were first. */
    static String inputName(Element input, int index) {
        if (input.getUserData(NAME) instanceof String name) {
            return name;
        }
        var called = Stream.of(input.getAttribute("label").strip(), text(child(input, "inputExpression")), input.getAttributeNS(CAMUNDA,
                INPUT_VARIABLE))
                .filter(text -> !text.isEmpty()).findFirst().orElse("");
        var name = "input " + (index + 1) + (called.isEmpty() ? "" : " " + quoted(called));
        input.setUserData(NAME, name, null);
        return name;
    }

    private String where(int input) {
        return decision + ", " + inputName(inputs.get(input), input);
    }

    // ---- outputs --------------------------------------------------------------------------------------

    private void outputs() {
        var outputs = children(table, "output");
        for (int o = 0; o < outputs.size(); o++) {
            var output = outputs.get(o);
            var where = "output " + (o + 1) + " " + quoted(output.getAttribute("name"));
            for (var value : children(output, "defaultOutputEntry")) {
                changes.changed(decision + ", " + where, "removed the default output " + quoted(text(value)) + ": Camunda 7 ignores it");
                DmnXml.remove(value);
            }
            var typeRef = output.getAttribute(TYPE_REF);
            var literals = new LinkedHashSet<ColumnType>();
            for (int r = 0; r < rules.size(); r++) {
                var entries = children(rules.get(r), "outputEntry");
                if (o < entries.size()) {
                    unquote(entries.get(o), typeRef, decision + ", rule " + (r + 1) + ", " + where, changes);
                    literals.addAll(cells.literalTypes(text(entries.get(o))));
                }
            }
            dateAndTime(output, literals, decision + ", " + where);
        }
    }

    /** Camunda 7 converts a string to a boolean's or a whole number's type; DMN does not. */
    static void unquote(Element entry, String typeRef, String where, Changes changes) {
        var text = text(entry);
        var value = switch (Types.localName(typeRef)) {
            case "boolean" -> text.matches("\"(?i:true|false)\"") ? text.toLowerCase(Locale.ROOT) : null;
            case "integer", "long" -> text.matches("\"[+-]?\\d+\"") ? text : null;
            case "double" -> text.matches("\"[+-]?\\d+(\\.\\d+)?\"") ? text : null;
            default -> null;
        };
        if (value != null) {
            var literal = value.substring(1, value.length() - 1).replace("+", "");
            setText(entry, literal);
            changes.changed(where, "the string " + quoted(text) + " is now " + quoted(literal) + ", as Camunda 7 converts it to the output's type, "
                    + Types.localName(typeRef));
        }
    }

    /** Camunda 7's {@code date} is a date and time. */
    private void dateAndTime(Element typed, LinkedHashSet<ColumnType> literals, String where) {
        if (Types.builtIn(typed.getAttribute(TYPE_REF)) == ColumnType.DATE && literals.equals(new HashSet<>(List.of(ColumnType.DATE_TIME)))) {
            typed.setAttribute(TYPE_REF, Types.typeRef(ColumnType.DATE_TIME));
            changes.changed(where, "its type 'date' is now 'dateTime': Camunda 7's date has a time");
        }
    }

    // ---- inputs ---------------------------------------------------------------------------------------

    private void input(int i) {
        var input = inputs.get(i);
        for (var values : children(input, "inputValues")) {
            changes.changed(where(i), "removed the list of input values " + quoted(text(values)) + ": Camunda 7 ignores it, and DMN rejects "
                    + "other values");
            DmnXml.remove(values);
        }
        var expression = child(input, "inputExpression");
        if (expression == null) {
            expression = DmnXml.create(input, "inputExpression");
            DmnXml.insert(input, expression, firstElement(input));
        }
        var source = text(expression);
        if (FeelText.withoutComments(source).equals("true")) {
            return; // its entries are conditions, true or false by themselves, as this converter writes them
        }
        var named = input.getAttributeNS(CAMUNDA, INPUT_VARIABLE).strip();
        var variable = named.isEmpty() ? DEFAULT_VARIABLE : named;
        if (source.isEmpty()) {
            withoutExpression(i, expression, variable);
            return;
        }
        if (Cells.expression(source, cells.scope()) == null) {
            return; // not FEEL, which is reported with what the decision reads
        }
        var type = Types.builtIn(expression.getAttribute(TYPE_REF));
        boolean structure = mayGiveStructure(source);
        if (structure && entries(i).allMatch(Cells::isAny)) {
            setText(expression, constant("null", named, i));
            changes.changed(where(i), "may give a list or a structure, which no column holds, and no rule tests it: it is now null");
        } else if (type == ColumnType.STRING && (structure || cells.isNoString(source) || !cells.isString(source) && isRead(i, variable))) {
            setText(expression, "string(" + FeelText.embedded(source) + ")");
            changes.changed(where(i), "may give a value that is no string: it is now that value's text, as in Camunda 7, but that DMN writes "
                    + "a list as [\"a\", \"b\"] and a structure as {k: \"a\"}, Camunda 7 as [a, b] and {k=a}");
            conditions(i, variable);
        } else if (structure && !Types.isConverted(expression.getAttribute(TYPE_REF))) {
            asConditions(i, expression, variable, source);
        } else {
            conditions(i, source.equals(variable) ? null : variable);
            inferType(i, expression, variable, false);
        }
    }

    private static @Nullable Element firstElement(Element parent) {
        for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                return element;
            }
        }
        return null;
    }

    private Stream<String> entries(int input) {
        return rules.stream().map(rule -> children(rule, "inputEntry")).filter(entries -> input < entries.size())
                .map(entries -> text(entries.get(input)));
    }

    /** An input without an expression: Camunda 7 reads the variable, of any type, in the entries that test the input. */
    private void withoutExpression(int i, Element expression, String variable) {
        var where = where(i);
        if (entries(i).allMatch(Cells::isAny)) {
            setText(expression, constant("null", inputs.get(i).getAttributeNS(CAMUNDA, INPUT_VARIABLE), i));
            changes.changed(where, "has no expression, and no rule tests it: it is now null");
        } else if (!FeelText.isName(variable)) {
            changes.notConverted(where, "reads the variable " + quoted(variable) + ", which FEEL cannot name: give the input an expression");
        } else if (entries(i).anyMatch(cells::testsValue) && !mayGiveStructure(variable)) {
            setText(expression, variable);
            changes.changed(where, "has no expression: it now reads " + quoted(variable) + ", the variable Camunda 7 reads");
            conditions(i, null);
            inferType(i, expression, variable, true);
        } else {
            asConditions(i, expression, variable, null);
        }
    }

    /** A constant in place of an input's expression, with what it was: a word alone would be read as an input's name. */
    private static String constant(String value, String variable, int input) {
        var comment = variable.isBlank() ? "input " + (input + 1) : variable.strip().replace("*/", "* /");
        return value + " /* " + comment + " */";
    }

    /**
     * Whether an input's value is a list or a context, or may be one as far as the file tells: a branch of its expression
     * is one, or a path it gives is read further somewhere ({@code caseData} where an expression reads
     * {@code caseData.status}).
     */
    private boolean mayGiveStructure(String source) {
        return switch (cells.type(source)) {
            case FeelType.ListOf(var element) -> !(element instanceof FeelType.Simple);
            case FeelType.Context context -> true;
            case FeelType.Any any -> FeelText.results(source).stream().anyMatch(result -> result.equals("[") || result.equals("{")
                    || paths.ceiling(result + ".") instanceof String path && path.startsWith(result + "."));
            default -> false;
        };
    }

    /** Whether an entry reads the input's value in an expression, where a date, say, and its text differ. */
    private boolean isRead(int input, String variable) {
        return entries(input).anyMatch(entry -> cells.readsValue(entry, variable));
    }

    /** Makes each entry a condition that reads the value tested by name, where no column can hold the value. */
    private void asConditions(int i, Element expression, String variable, @Nullable String source) {
        var where = where(i);
        var written = rules.stream().map(rule -> condition(rule, i, variable, source)).toList();
        if (!FeelText.isName(variable) || written.stream().anyMatch(Objects::isNull)) {
            changes.notConverted(where, "its entries test " + quoted(source == null ? variable : source) + ", which may be a list or a structure, "
                    + "and one of them is not FEEL as DMN has it");
            return;
        }
        for (int r = 0; r < rules.size(); r++) {
            var entries = children(rules.get(r), "inputEntry");
            if (i < entries.size() && !Cells.isAny(text(entries.get(i)))) {
                setText(entries.get(i), Objects.requireNonNull(written.get(r)));
            }
        }
        setText(expression, constant("true", variable, i));
        expression.setAttribute(TYPE_REF, "boolean");
        inputs.get(i).removeAttributeNS(CAMUNDA, INPUT_VARIABLE);
        changes.changed(where, (source == null ? "has no expression, and its entries are conditions: " : "gives a list or a structure, which "
                + "no input of a table holds: ")
                + "it is now 'true', and each entry is true where Camunda 7 has it satisfied by " + quoted(variable));
    }

    /** A rule's entry as a condition; empty if the rule has none or tests nothing there, null if it is not FEEL. */
    private @Nullable String condition(Element rule, int input, String variable, @Nullable String source) {
        var entries = children(rule, "inputEntry");
        return input >= entries.size() || Cells.isAny(text(entries.get(input))) ? ""
                : cells.asCondition(text(entries.get(input)), variable, source);
    }

    private void conditions(int i, @Nullable String alias) {
        for (int r = 0; r < rules.size(); r++) {
            var entries = children(rules.get(r), "inputEntry");
            if (i >= entries.size()) {
                continue;
            }
            var entry = text(entries.get(i));
            var written = cells.withConditions(entry, alias);
            if (!written.equals(entry)) {
                setText(entries.get(i), written);
                changes.changed(decision + ", rule " + (r + 1) + ", " + inputName(inputs.get(i), i), "the condition " + quoted(entry)
                        + " is now satisfied when it is true, as in Camunda 7; DMN compares its value with the input");
            }
        }
    }

    /**
     * Gives an input whose type Camunda 7 ignores the type of the literals its entries test, where they have one and the
     * input's value may be of it; none instead of a string where an entry reads the value, which may be no string.
     *
     * @param ignored whether Camunda ignores the type whatever it is, as it does without an expression
     */
    private void inferType(int i, Element expression, String variable, boolean ignored) {
        var literals = new LinkedHashSet<ColumnType>();
        entries(i).map(cells::literalTypes).forEach(literals::addAll);
        dateAndTime(expression, literals, where(i));
        var typeRef = expression.getAttribute(TYPE_REF);
        var type = Types.builtIn(typeRef);
        if (!ignored && Types.isConverted(typeRef) || type == null && !typeRef.isBlank()) {
            return;
        }
        var tested = literals.size() == 1 ? literals.getFirst() : null;
        var given = cells.type(text(expression));
        boolean fits = tested != null && (given instanceof FeelType.Any || given.equals(FeelType.of(tested)));
        var inferred = fits && !(type == null && tested == ColumnType.STRING) ? tested : type;
        if (inferred == ColumnType.STRING && isRead(i, variable)) {
            expression.removeAttribute(TYPE_REF);
            changes.changed(where(i), "removed its type " + quoted(typeRef) + ", which Camunda 7 ignores here: its entries read the value as "
                    + "it is");
        } else if (inferred != null && inferred != type) {
            expression.setAttribute(TYPE_REF, Types.typeRef(inferred));
            changes.changed(where(i), "its type is now " + quoted(Types.typeRef(inferred)) + ", which its entries test"
                    + (typeRef.isBlank() ? "" : ": Camunda 7 ignores the type " + quoted(typeRef) + " here"));
        }
    }

    /** DMN's names of a table's inputs are their expressions, so that no two may be the same. */
    private void distinctExpressions() {
        var seen = new HashSet<String>();
        for (int i = 0; i < inputs.size(); i++) {
            var expression = child(inputs.get(i), "inputExpression");
            if (expression != null && !text(expression).isEmpty() && !seen.add(text(expression))) {
                setText(expression, text(expression) + " /* input " + (i + 1) + " */");
                changes.changed(where(i), "has the expression of another input, so that a comment now tells them apart");
            }
        }
    }
}
