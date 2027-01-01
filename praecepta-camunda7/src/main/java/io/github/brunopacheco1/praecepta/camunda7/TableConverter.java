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

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;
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

    /** The longest name or path that every test of an entry repeats. */
    private static final int LONGEST_REPEATED = 80;

    private final Element table;
    private final String decision;
    private final Cells cells;
    private final Set<String> given;
    private final Changes changes;
    private final List<Element> inputs;
    private final List<Element> outputs;
    private final List<List<Element>> inputEntries;
    private final List<List<Element>> outputEntries;
    /** The inputs' expressions and the outputs whose type was {@code date}, which is Camunda 7's date and time. */
    private final Set<Element> dates = new HashSet<>();
    /** The type of each name or path the inputs of the model so far read, which has one there. */
    private final Map<String, ColumnType> types;

    /**
     * @param decision the decision, as the lines name it
     * @param given    the names of the values that the file's decisions give
     * @param types    the type of each name or path that the tables converted before read
     */
    TableConverter(Element table, String decision, Cells cells, Set<String> given, Map<String, ColumnType> types, Changes changes) {
        this.table = table;
        this.decision = decision;
        this.cells = cells;
        this.given = given;
        this.types = types;
        this.changes = changes;
        this.inputs = children(table, "input");
        this.outputs = children(table, "output");
        var rules = children(table, "rule");
        DmnXml.spend(table, (long) rules.size() * (inputs.size() + outputs.size())); // as each column goes through the rules
        this.inputEntries = rules.stream().map(rule -> children(rule, "inputEntry")).toList();
        this.outputEntries = rules.stream().map(rule -> children(rule, "outputEntry")).toList();
    }

    /** @param paths the paths the file reads */
    void convert(NavigableSet<String> paths) {
        for (int o = 0; o < outputs.size(); o++) {
            output(o);
        }
        for (int i = 0; i < inputs.size(); i++) {
            quantifiers(i);
            input(i, paths);
        }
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

    /** The name Camunda 7 gives an input's value, which its entries may read. */
    static String variable(Element input) {
        var named = input.getAttributeNS(CAMUNDA, INPUT_VARIABLE).strip();
        return named.isEmpty() ? DEFAULT_VARIABLE : named;
    }

    private static String outputName(Element output, int index) {
        return "output " + (index + 1) + " " + quoted(output.getAttribute("name"));
    }

    /** A column's entries, as text. */
    private static Stream<String> entries(List<List<Element>> rules, int column) {
        return rules.stream().filter(entries -> column < entries.size()).map(entries -> text(entries.get(column)));
    }

    // ---- dates ----------------------------------------------------------------------------------------

    /**
     * Makes Camunda 7's {@code date}, which always has a time, a date and time.
     *
     * @return the names that the expressions and entries of those inputs and outputs read
     */
    Stream<String> dates() {
        var read = Stream.<String>builder();
        for (int i = 0; i < inputs.size(); i++) {
            var expression = child(inputs.get(i), "inputExpression");
            // without an expression Camunda 7 ignores the type
            if (expression == null || text(expression).isEmpty()) {
                continue;
            }
            var tests = entries(inputEntries, i).toList();
            if (dateAndTime(expression, List.of(text(expression)), tests, cells, where(i), changes)) {
                dates.add(expression);
                read.add(text(expression));
                tests.forEach(read);
                if (tests.stream().anyMatch(text -> FeelText.calls(text).contains("now"))) {
                    changes.notConverted(where(i), "its entries call now(), which has a time zone: Camunda 7 has no comparison with it hold for "
                            + "a date and time without one, as the values of this input are there");
                }
            }
        }
        for (int o = 0; o < outputs.size(); o++) {
            var values = entries(outputEntries, o).toList();
            if (dateAndTime(outputs.get(o), values, List.of(), cells, decision + ", " + outputName(outputs.get(o), o), changes)) {
                dates.add(outputs.get(o));
                values.forEach(read);
            }
        }
        return read.build().flatMap(cells::namesRead);
    }

    /**
     * Makes an element's type {@code date} {@code dateTime}, unless what gives or tests its value is a date.
     *
     * @param values the expressions that give the value
     * @param tests  the entries that test it
     * @return whether it did
     */
    static boolean dateAndTime(Element typed, List<String> values, List<String> tests, Cells cells, String where, Changes changes) {
        if (!typed.getAttribute(TYPE_REF).equalsIgnoreCase("date")) {
            return false;
        }
        if (Stream.concat(values.stream(), tests.stream()).anyMatch(cells::isDate)) {
            changes.notConverted(where, "its type 'date' is a date and time in Camunda 7, which no date matches, and as which it takes no date: "
                    + "write the dates with a time, and the type as 'dateTime', or leave both if the values have none");
            return false;
        }
        if (!values.stream().allMatch(cells::mayGiveDateTime)) {
            return false; // no date in Camunda 7 either, nor in DMN, which is reported in the end
        }
        DmnXml.setAttribute(typed, TYPE_REF, Types.typeRef(ColumnType.DATE_TIME));
        changes.changed(where, "its type 'date' is now 'dateTime': Camunda 7's date has a time");
        return true;
    }

    /** The type Camunda 7 converts an element's values to; null if it ignores the one the element declares. */
    private @Nullable ColumnType converted(Element typed) {
        var typeRef = typed.getAttribute(TYPE_REF);
        return Types.isConverted(typeRef) || dates.contains(typed) ? Types.builtIn(typeRef) : null;
    }

    // ---- outputs --------------------------------------------------------------------------------------

    private void output(int o) {
        var output = outputs.get(o);
        var where = outputName(output, o);
        for (var value : children(output, "defaultOutputEntry")) {
            changes.changed(decision + ", " + where, "removed the default output " + quoted(text(value)) + ": Camunda 7 ignores it");
            DmnXml.remove(value);
        }
        var type = converted(output);
        var aggregation = table.getAttribute("aggregation").strip();
        if (Set.of("SUM", "MIN", "MAX").contains(aggregation) && type != ColumnType.NUMBER) {
            type = ColumnType.NUMBER;
            if (Types.builtIn(output.getAttribute(TYPE_REF)) != type) {
                DmnXml.setAttribute(output, TYPE_REF, Types.typeRef(type));
                changes.changed(decision + ", " + where, "its type is now 'number', to which Camunda 7 converts what it takes the " + aggregation
                        + " of");
            }
        }
        if (type == null) {
            ignoredType(output, entries(outputEntries, o).toList(), cells, decision + ", " + where, changes);
            return;
        }
        for (int r = 0; r < outputEntries.size(); r++) {
            if (o < outputEntries.get(r).size()) {
                // the text of any value is a value of an output of strings in DMN too, as Praecepta has it
                value(outputEntries.get(r).get(o), type == ColumnType.STRING ? null : type, output.getAttribute(TYPE_REF), cells,
                        decision + ", rule " + (r + 1) + ", " + where, changes);
            }
        }
    }

    /**
     * Removes a type Camunda 7 ignores, where the values may be of another: DMN makes those null.
     *
     * @param values the expressions that give the values
     */
    static void ignoredType(Element typed, List<String> values, Cells cells, String where, Changes changes) {
        var typeRef = typed.getAttribute(TYPE_REF);
        var type = Types.builtIn(typeRef);
        if (!typeRef.isBlank() && !Types.localName(typeRef).equals("Any")
                && (type == null || !values.stream().allMatch(value -> value.isEmpty() || cells.gives(value, type)))) {
            removeType(typed, where, changes);
        }
    }

    static void removeType(Element typed, String where, Changes changes) {
        changes.changed(where, "removed the type " + quoted(typed.getAttribute(TYPE_REF)) + ": Camunda 7 ignores it, and DMN takes no value "
                + "of another type");
        typed.removeAttribute(TYPE_REF);
    }

    /**
     * Converts the value an expression gives as Camunda 7 does: a string to a boolean's, a number's or a date and time's type,
     * and any value to text.
     *
     * @param type the type; null if its values need no conversion
     */
    static void value(Element expression, @Nullable ColumnType type, String typeRef, Cells cells, String where, Changes changes) {
        var text = text(expression);
        if (type == null || text.isEmpty()) {
            return;
        }
        var literal = switch (type) {
            case BOOLEAN -> text.matches("\"(?i:true|false)\"") ? text.toLowerCase(Locale.ROOT).replace("\"", "") : null;
            case NUMBER -> text.matches(Types.isWhole(typeRef) ? "\"[+-]?\\d+\"" : "\"[+-]?\\d+(\\.\\d+)?\"") ? text.replaceAll("[\"+]", "") : null;
            case DATE_TIME -> text.matches(Cells.DATE_AND_TIME) ? "date and time(" + text + ")" : null;
            default -> null;
        };
        var written = literal == null ? cells.converted(text, type) : literal;
        if (!written.equals(text)) {
            setText(expression, written);
            changes.changed(where, literal == null
                    ? "may give a value that is no " + quoted(typeRef) + ": it is now converted to one, as in Camunda 7"
                    : "the string " + quoted(text) + " is now " + quoted(written) + ", as Camunda 7 converts it to the type " + quoted(typeRef));
        }
    }

    // ---- inputs ---------------------------------------------------------------------------------------

    private void input(int i, NavigableSet<String> paths) {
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
        var variable = variable(input);
        boolean isAny = entries(inputEntries, i).allMatch(Cells::isAny);
        if (source.isEmpty() && isAny) {
            setText(expression, constant("null", variable, i));
            changes.changed(where(i), "has no expression, and no rule tests it: it is now null");
        } else if (source.isEmpty() && !FeelText.isName(variable)) {
            changes.notConverted(where(i), "reads the variable " + quoted(variable) + ", which FEEL cannot name: give the input an expression");
        } else if (source.isEmpty()) {
            tested(i, expression, variable, variable, mayGiveStructure(variable, paths));
        } else if (Cells.expression(source, cells.scope()) != null) { // or else it is reported with what the decision reads
            var type = converted(expression);
            boolean structure = mayGiveStructure(source, paths);
            if (structure && isAny) {
                setText(expression, constant("null", variable, i));
                changes.changed(where(i), "may give a list or a structure, which no column holds, and no rule tests it: it is now null");
            } else if (type == null) {
                tested(i, expression, source, variable, structure);
            } else {
                if (!isVariable(source) || !isReadAs(source, type) || type == ColumnType.STRING && (structure || isRead(i, variable))) {
                    value(expression, type, expression.getAttribute(TYPE_REF), cells, where(i), changes);
                }
                conditions(i, source.equals(variable) ? null : variable);
            }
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

    /** A constant in place of an input's expression, with what it was: a word alone would be read as an input's name. */
    private static String constant(String value, String variable, int input) {
        var comment = variable.equals(DEFAULT_VARIABLE) ? "input " + (input + 1) : variable.replace("*/", "* /");
        return value + " /* " + comment + " */";
    }

    /**
     * Whether an input's value is a list or a context, or may be one as far as the file tells: a branch of its expression
     * is one, or a path it gives is read further somewhere ({@code caseData} where an expression reads
     * {@code caseData.status}).
     */
    private boolean mayGiveStructure(String source, NavigableSet<String> paths) {
        return switch (cells.type(source)) {
            case FeelType.ListOf(var element) -> !(element instanceof FeelType.Simple);
            case FeelType.Context context -> true;
            case FeelType.Any any -> FeelText.results(source).stream().anyMatch(result -> result.equals("[") || result.equals("{")
                    || paths.ceiling(result + ".") instanceof String path && path.startsWith(result + "."));
            default -> false;
        };
    }

    /** Whether an input's value is one the caller gives, in a variable or a path into one, rather than one the file computes. */
    private boolean isVariable(String source) {
        return FeelText.isPath(source) && !given.contains(FeelText.firstPart(source));
    }

    /** Whether the inputs of one expression before have a type too: a model has one for what it reads. */
    private boolean isReadAs(String source, ColumnType type) {
        var before = types.putIfAbsent(source, type);
        return before == null || before == type;
    }

    /** Whether an entry reads the input's value in an expression, where a date, say, and its text differ. */
    private boolean isRead(int input, String variable) {
        return entries(inputEntries, input).anyMatch(entry -> cells.readsValue(entry, variable));
    }

    /**
     * An input whose type Camunda 7 ignores, and whose entries it tests with a value of any type: it stays one if its entries
     * tell the type, and else they test the value themselves.
     *
     * @param source the input's expression, or the variable it reads where it has none
     */
    private void tested(int i, Element expression, String source, String variable, boolean structure) {
        boolean hasExpression = !text(expression).isEmpty();
        boolean computed = !isVariable(source) && cells.type(source) instanceof FeelType.Any;
        if (structure || computed || !hasTypeTested(i, expression, source, variable, hasExpression)) {
            asConditions(i, expression, source, variable);
            return;
        }
        if (!hasExpression) {
            setText(expression, source);
            changes.changed(where(i), "has no expression: it now reads " + quoted(source) + ", the variable Camunda 7 reads");
        }
        conditions(i, source.equals(variable) ? null : variable);
    }

    /** Whether the values an input's entries test are of one type, which its own may be, and read as no other; gives it that type. */
    private boolean hasTypeTested(int i, Element expression, String source, String variable, boolean hasExpression) {
        var literals = EnumSet.noneOf(ColumnType.class);
        entries(inputEntries, i).map(cells::literalTypes).forEach(literals::addAll);
        var typeRef = expression.getAttribute(TYPE_REF);
        var declared = Types.builtIn(typeRef);
        var value = cells.type(source);
        if (!typeRef.isBlank() && declared == null || value instanceof FeelType.Null) {
            return true; // a type the file defines
        }
        if (!(value instanceof FeelType.Any)) {
            if (declared != null && !value.equals(FeelType.of(declared))) {
                removeType(expression, where(i), changes);
            }
            return literals.stream().allMatch(literal -> value.equals(FeelType.of(literal)));
        }
        if (literals.size() > 1 || literals.isEmpty() && !hasExpression) {
            return false;
        }
        var tested = literals.isEmpty() ? declared : literals.iterator().next();
        if (tested == null || !isReadAs(source, tested) || tested == ColumnType.STRING && isRead(i, variable)) {
            return false;
        }
        if (tested != declared && !(declared == null && tested == ColumnType.STRING)) {
            DmnXml.setAttribute(expression, TYPE_REF, Types.typeRef(tested));
            changes.changed(where(i), "its type is now " + quoted(Types.typeRef(tested)) + ", which its entries test"
                    + (typeRef.isBlank() ? "" : ": Camunda 7 ignores the type " + quoted(typeRef) + " here"));
        }
        return true;
    }

    /** Makes each entry a condition that reads the value tested itself, where no column can hold the value. */
    private void asConditions(int i, Element expression, String source, String variable) {
        var written = new HashMap<Element, String>();
        for (var entries : inputEntries) {
            if (i < entries.size() && !Cells.isAny(text(entries.get(i)))) {
                var entry = text(entries.get(i));
                var condition = cells.asCondition(entry, nameOfValue(entry, source, variable));
                if (condition == null) {
                    changes.notConverted(where(i), "its entries test " + quoted(source) + ", whose value may be of any type, which no input of DMN's "
                            + "tables holds, and one of them is not FEEL as DMN has it");
                    return;
                }
                written.put(entries.get(i), condition);
            }
        }
        // one after the other, as each may hold the whole of the source
        written.forEach((entry, condition) -> setText(entry, withValue(text(entry), condition, source, variable)));
        setText(expression, constant("true", variable.equals(DEFAULT_VARIABLE) ? source : variable, i));
        DmnXml.setAttribute(expression, TYPE_REF, "boolean");
        inputs.get(i).removeAttributeNS(CAMUNDA, INPUT_VARIABLE);
        changes.changed(where(i), "its value may be of any type, which no input of DMN's tables holds: it is now 'true', and each entry is true "
                + "where Camunda 7 has it satisfied by " + quoted(source));
    }

    /** The name by which an entry's condition reads the value: its own name or path if it can, and else another that the condition gives it. */
    private static String nameOfValue(String entry, String source, String variable) {
        var own = readsVariable(entry, source, variable) ? variable : source;
        // within a filter, say, the value's own name may be that of something else
        boolean readsTested = FeelText.holdsWord(entry, "?");
        return readsTested || own.length() > LONGEST_REPEATED || !FeelText.isPath(own) ? DEFAULT_VARIABLE : own;
    }

    private static boolean readsVariable(String entry, String source, String variable) {
        return !source.equals(variable) && FeelText.holdsWord(entry, variable);
    }

    /** An entry's condition, with the names it reads the value by. */
    private static String withValue(String entry, String condition, String source, String variable) {
        var name = nameOfValue(entry, source, variable);
        boolean readsVariable = readsVariable(entry, source, variable);
        var own = readsVariable ? variable : source;
        var named = name.equals(own) ? condition : Cells.bound(name, FeelText.embedded(own), condition);
        return readsVariable ? Cells.bound(variable, FeelText.embedded(source), named) : named;
    }

    private String entryName(int rule, int input) {
        return decision + ", rule " + (rule + 1) + ", " + inputName(inputs.get(input), input);
    }

    private void quantifiers(int i) {
        for (int r = 0; r < inputEntries.size(); r++) {
            var entry = i < inputEntries.get(r).size() ? text(inputEntries.get(r).get(i)) : "";
            if (FeelText.readsInputWithinQuantifier(entry)) {
                changes.notConverted(entryName(r, i), quoted(entry) + " reads the input only if the list has an element: where it has none, "
                        + "Camunda 7 compares the value of the entry with the input");
            }
        }
    }

    private void conditions(int i, @Nullable String alias) {
        for (int r = 0; r < inputEntries.size(); r++) {
            if (i >= inputEntries.get(r).size()) {
                continue;
            }
            var element = inputEntries.get(r).get(i);
            var entry = text(element);
            var written = cells.withConditions(entry, alias);
            if (!written.equals(entry)) {
                setText(element, written);
                changes.changed(entryName(r, i), "the condition " + quoted(entry)
                        + " is now satisfied when it is true, as in Camunda 7; DMN compares its value with the input");
            }
        }
    }
}
