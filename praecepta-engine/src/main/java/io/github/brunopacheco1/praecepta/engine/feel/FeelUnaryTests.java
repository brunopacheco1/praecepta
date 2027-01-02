/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

/**
 * FEEL unary tests (DMN 1.5, grammar rules 13 to 17), as a decision table's input entry holds them, parsed once and
 * applied to as many values as needed: whether a value, the value of the entry's input expression, satisfies them.
 *
 * <pre>{@code
 * var tests = FeelUnaryTests.parse("> Limit * 2, [Low..Low + 10]", FeelExpression.scope(List.of("Limit", "Low"), Map.of()));
 * tests.names();                                                  // [Limit, Low]
 * tests.matches(new BigDecimal("25"), Map.of("Limit", BigDecimal.TEN, "Low", BigDecimal.ONE)::get, null); // true
 * }</pre>
 *
 * <p><b>The tests</b> (DMN 1.5, 7.3.2, 10.3.2.10 and Table 55, as FEEL's {@code in} applies a positive unary test):
 * {@code -} is satisfied by every value, a missing one included. Positive unary tests {@code t1, t2, ...} are satisfied
 * when one of them is true, FEEL's three-valued {@code or}; {@code not(t1, t2, ...)} when that is false, so neither a
 * test nor its {@code not(...)} is satisfied where the test is null, as for a comparison with a missing value. Each
 * positive unary test is an expression (grammar rule 13), whose endpoints and values may be any expression: names, as
 * of other inputs, arithmetic, paths, date and time literals, lists and ranges:
 * <ul>
 * <li>one that names {@code ?}, the value tested, is true where its value is true ({@code ? > 5 and ? < 10},
 * 7.3.2(d));</li>
 * <li>{@code = e} and {@code != e} compare the value with {@code e}, {@code ? = e} and {@code ? != e}, as Table 53
 * defines them, so {@code = null} is true for a missing value;</li>
 * <li>an interval {@code [a..b]} is Table 55's {@code ? >= a and ? <= b}; a missing endpoint makes it null, as for a
 * simple cell's interval of inputs (docs/DMN-CONFORMANCE.md, case 3);</li>
 * <li>any other one is evaluated, and is true when its value is a range that holds the value ({@code < e}), a
 * function that is true applied to the value ({@code function(x) x > 3}, 7.3.2(c)), a list one of whose elements holds
 * it (a range element) or equals it (any other, 7.3.2(b)), or a value that equals it, as Table 53 has {@code =}
 * (7.3.2(a)): {@code true} is satisfied by {@code true} alone, and so is a test that does not name {@code ?} but gives
 * a boolean (docs/DMN-CONFORMANCE.md, case 24). A comparison FEEL does not define (a number and a string) is null.</li>
 * </ul>
 *
 * <p>The limits of {@link FeelExpression} apply to each application of the tests, which is an evaluation of its own:
 * the tests nest as deeply as an expression may, and one application takes at most a million steps; beyond them, the
 * tests are not satisfied. The tests may invoke FEEL's built-in functions and the functions among the values they are
 * given; Praecepta does not evaluate an external function that a test defines itself, by design, whatever Java functions
 * the scope has: {@link #unsupported()} names it. Immutable and thread-safe.
 */
public final class FeelUnaryTests {

    private final String text;
    private final List<Node.Test> tests;
    private final boolean negated;
    private final List<String> names;
    private final List<FeelExpression.Unsupported> unsupported;
    private final int depth;

    private FeelUnaryTests(String text, FeelParser.ParsedTests parsed) {
        this.text = text;
        this.tests = parsed.tests();
        this.negated = parsed.negated();
        this.names = parsed.names();
        this.unsupported = parsed.unsupported();
        this.depth = parsed.depth();
    }

    /**
     * Parses unary tests with names in scope, those of the values they may read (DMN 1.5, 10.3.2.11), as a decision
     * table's input entry is parsed with the names of the table's inputs and its decision's requirements.
     *
     * @throws ExpressionSyntaxException if they are not unary tests, or nest too deeply
     */
    public static FeelUnaryTests parse(String text, FeelExpression.Scope scope) {
        Objects.requireNonNull(text, "text");
        return new FeelUnaryTests(text, FeelParser.parseUnaryTests(text, scope.names(), scope.types));
    }

    /**
     * Reads a decision table's input entry that {@link CellParser#parseFeel} rejected: as FEEL unary tests, unless they
     * are made only of what that subset reads ({@link #isSimple()}), whose rejection then stands, as such an entry is
     * wrong (a literal of another type than its column's, an interval that starts after it ends), not beyond the
     * subset.
     *
     * @param rejected why the subset rejected it
     * @throws CellSyntaxException {@code rejected}, if the entry is simple, or why it is not FEEL unary tests
     */
    public static FeelUnaryTests parseCell(@Nullable String cell, FeelExpression.Scope scope, CellSyntaxException rejected) {
        FeelUnaryTests tests;
        try {
            tests = parse(cell == null ? "" : cell, scope);
        } catch (ExpressionSyntaxException e) {
            throw rejected;
        }
        if (tests.isSimple()) {
            throw rejected;
        }
        return tests;
    }

    /** The tests as written. */
    public String text() {
        return text;
    }

    /**
     * The names the tests read from outside, in the order first written: those of other inputs, in scope or read as
     * words; not {@code ?}, which is the value tested.
     */
    public List<String> names() {
        return names;
    }

    /** The literal values the tests hold, in the order written, as {@link FeelExpression#literals()} gives them. */
    public List<Object> literals() {
        return Node.literals(tests.stream().map(Node.Test::expression).toList());
    }

    /**
     * What the tests use that DMN 1.5 defines but Praecepta does not evaluate, as {@link FeelExpression#unsupported()}
     * names it; empty if they use none.
     */
    public List<FeelExpression.Unsupported> unsupported() {
        return unsupported;
    }

    /** Whether they are {@code -}, satisfied by every value. */
    public boolean isAny() {
        return tests.isEmpty();
    }

    /**
     * Whether every test is one of DMN 1.5's simple positive unary tests (grammar rule 7), or {@code null}: a literal or a
     * name, a comparison with one, or an interval between two, which {@link CellParser} reads into the tests the bitset
     * index of a decision table evaluates. A negative number is a literal written with its minus attached ({@code -1});
     * {@code - 1} is a negation, which is FEEL beyond them.
     */
    public boolean isSimple() {
        return tests.stream().allMatch(FeelUnaryTests::simple);
    }

    private static boolean simple(Node.Test test) {
        return switch (test.expression()) {
            case Node.Equality equality -> simpleValue(equality.value());
            case Node.UnaryRange range -> simpleValue(range.endpoint());
            case Node.RangeLiteral range -> simpleValue(range.start()) && simpleValue(range.end());
            default -> !test.questionMark() && simpleValue(test.expression());
        };
    }

    /** A literal, or a name as {@link CellParser} reads one: words, with dots between them. */
    private static boolean simpleValue(Node node) {
        return switch (node) {
            case Node.Constant constant -> true;
            case Node.Invalid invalid -> true;
            case Node.Name(var name) -> CellParser.isName(name);
            case Node.Path path -> CellParser.isName(pathText(path));
            default -> false;
        };
    }

    /** A path of names as text ({@code a.b.c}), or text that is no name if it is anything else. */
    private static String pathText(Node node) {
        var text = new StringBuilder();
        var at = node;
        while (at instanceof Node.Path(var target, var name)) {
            text.insert(0, "." + name);
            at = target;
        }
        return at instanceof Node.Name(var name) ? name + text : "(" + text;
    }

    /**
     * Why no value of a type satisfies the tests, where the types alone show it: in a column of strings, a test that does
     * not name {@code ?} but gives a boolean ({@code kind = "A"}), one that gives a number ({@code count(items)}), a list or
     * a range of numbers, or one that compares {@code ?} with a number. It claims only what is sure: where the type of a
     * part is not known, a value may satisfy the tests. A missing value is left aside, and may still satisfy them:
     * {@code kind < 5} is null for a {@code kind} that is a string, and so equals a missing value.
     *
     * @param value the type of the values tested, {@code ?}
     * @param names the type of each name the tests read, whose every value is of it, or null; null for a name of a type that
     *              is not known
     * @return the reason, a clause about the tests such as {@code it gives a number, which FEEL compares with no string (DMN
     *         1.5, 7.3.2)}; null if a value of the type may satisfy them
     */
    public @Nullable String mismatch(FeelType value, Function<String, @Nullable FeelType> names) {
        return new CellTypes(Objects.requireNonNull(value, "value"), Objects.requireNonNull(names, "names")).mismatch(tests, negated);
    }

    /**
     * Why parts of the tests are null for every value of these types, as {@link FeelExpression#nullParts} says it.
     *
     * @param value the type of the values tested, {@code ?}
     * @param names the type of each name the tests read; null for a name of unknown type
     */
    public List<String> nullParts(FeelType value, Function<String, @Nullable FeelType> names) {
        return FeelExpression.nullParts(tests.stream().map(Node.Test::expression).toList(), Map.of("?", value), names);
    }

    /**
     * Why parts of the tests never work on values of these types, as {@link FeelExpression#misreadParts} says it.
     *
     * @param value the type of the values tested, {@code ?}
     * @param names the type of each name the tests read; null for a name of unknown type
     */
    public List<String> misreadParts(FeelType value, Function<String, @Nullable FeelType> names) {
        return FeelExpression.misreadParts(tests.stream().map(Node.Test::expression).toList(), Map.of("?", value), names);
    }

    /**
     * Why the tests do not work on values of these types, as {@link FeelExpression#mismatches} says it.
     *
     * @param value the type of the values tested, {@code ?}
     * @param names the type of each name the tests read; null for a name of unknown type
     */
    public List<String> mismatches(FeelType value, Function<String, @Nullable FeelType> names) {
        return FeelExpression.mismatches(tests.stream().map(Node.Test::expression).toList(), Map.of("?", value), names);
    }

    /** The names the tests read for more than their text, as {@link FeelExpression#namesRead} gives them. */
    public Set<String> namesRead() {
        return FeelExpression.namesRead(tests.stream().map(Node.Test::expression).toList(), false, names);
    }

    /** Whether the tests read more of the value tested, {@code ?}, than its text: {@code ? = null} does not. */
    public boolean readsValue() {
        return tests.stream().anyMatch(test -> !test.questionMark()
                || FeelExpression.namesRead(List.of(test.expression()), false, List.of("?")).contains("?"));
    }

    /**
     * Whether a value satisfies the tests, as a decision table's rule matches it: when they are true for it. A test that
     * is null for it (a comparison FEEL does not define, or with a missing value) is not satisfied, and neither is its
     * {@code not(...)}.
     *
     * @param value  the value tested, {@code ?}; null for a missing one; a {@link Number} is taken as the
     *               {@code BigDecimal} of its value
     * @param values the value of each name the tests read, of its type; null for a name with no value
     * @param errors receives each error FEEL reports on the way (DMN 1.5, 10.3.2.16); may be null
     */
    public boolean matches(@Nullable Object value, Function<String, @Nullable Object> values, @Nullable Consumer<String> errors) {
        if (tests.isEmpty()) {
            return true;
        }
        var tested = FeelNumbers.normalise(value);
        var env = Env.root(Objects.requireNonNull(values, "values"), errors, depth);
        Object result = false;
        try {
            for (var test : tests) {
                result = env.result(FeelValues.or(result, test.holds(tested, env, true)));
                if (Boolean.TRUE.equals(result)) {
                    break;
                }
            }
        } finally {
            env.finish();
        }
        return negated ? Boolean.FALSE.equals(result) : Boolean.TRUE.equals(result);
    }

    /** The tests as written. */
    @Override
    public String toString() {
        return text;
    }
}
