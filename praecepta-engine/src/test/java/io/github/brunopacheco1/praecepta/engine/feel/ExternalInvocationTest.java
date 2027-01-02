/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.math.BigDecimal;
import java.util.AbstractList;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions.Call;

/** FEEL that defines functions in Java: which of them it calls, with what, and what it gives when one cannot be called or fails. */
@Timeout(60)
class ExternalInvocationTest {

    private static final ExternalFunctions JAVA_LANG = ExternalFunctions.builder()
            .add("java.lang.Math.cos(double)", a -> Math.cos((double) a[0]))
            .add("java.lang.Math.max(double,double)", a -> Math.max((double) a[0], (double) a[1]))
            .add("java.lang.Math.max(int,int)", a -> Math.max((int) a[0], (int) a[1]))
            .add("java.lang.Math.max(long,long)", a -> Math.max((long) a[0], (long) a[1]))
            .add("java.lang.Math.max(float,float)", a -> Math.max((float) a[0], (float) a[1]))
            .add("java.lang.Short.valueOf(short)", a -> Short.valueOf((short) a[0]))
            .add("java.lang.Byte.valueOf(byte)", a -> Byte.valueOf((byte) a[0]))
            .add("java.lang.String.valueOf(char)", a -> String.valueOf((char) a[0]))
            .add("java.lang.Integer.valueOf(java.lang.String)", a -> Integer.valueOf((String) a[0]))
            .add("java.lang.String.format(java.lang.String,java.lang.Object[])", a -> String.format((String) a[0], (Object[]) a[1]))
            .build();
    private static final ExternalFunctions NONE = ExternalFunctions.builder().build();

    private static final String MAX = "function(a, b) external {java: {class: \"java.lang.Math\", method signature: \"max(double,double)\"}}";
    private static final String NOT_LISTED = ", which the application has not listed";

    private final List<String> errors = new ArrayList<>();

    /** A list with one function, {@code a.B.f} and its parameters' types, and the text that defines it in FEEL as {@code function(p0, p1...)}. */
    private record One(ExternalFunctions functions, String definition) {
        static One of(Call call, String... types) {
            var names = new ArrayList<String>();
            for (int i = 0; i < types.length; i++) {
                names.add("p" + i);
            }
            var signature = "f(" + String.join(",", types) + ")";
            return new One(ExternalFunctions.builder().add("a.B." + signature, call).build(), java("function(" + String.join(", ", names) + ")",
                    "a.B", signature));
        }
    }

    private static String java(String function, String className, String signature) {
        return "%s external {java: {class: \"%s\", method signature: \"%s\"}}".formatted(function, className, signature);
    }

    private static FeelExpression parse(String text, ExternalFunctions functions, String... names) {
        return FeelExpression.parse(text, FeelExpression.scope(List.of(names), Map.of()).externalFunctions(functions));
    }

    private Object evaluate(String text, ExternalFunctions functions) {
        return parse(text, functions).evaluate(name -> null, errors::add);
    }

    /** What calling the one function with these arguments gives. */
    private Object call(One one, String arguments) {
        return evaluate("(%s)(%s)".formatted(one.definition(), arguments), one.functions());
    }

    private static BigDecimal number(String text) {
        return new BigDecimal(text);
    }

    /** A function that an entry defines may invoke itself by the entry's name (10.3.2.6); one in Java has no body that could. */
    @Test
    void functions_in_java_and_in_feel_are_called_by_the_entries_of_a_context_that_define_them() {
        var one = One.of(a -> (int) a[0] + 1, "int");
        assertThat(evaluate("{next: %s, count: function(n) if n <= 0 then 0 else 2 + count(next(n - 2)), r: count(3)}.r".formatted(one.definition()),
                one.functions())).isEqualTo(number("6"));
        assertThat(evaluate("{p0: %s, r: p0(1)}.r".formatted(one.definition()), one.functions())).as("the entry of its parameter's name")
                .isEqualTo(number("2"));
        assertThat(errors).isEmpty();
    }

    /** What tells whether a table needs its model: an argument is read for its value, and a parameter is no name from outside. */
    @Test
    void the_names_read_for_more_than_their_text_are_the_arguments_and_not_the_parameters() {
        var one = One.of(a -> a[0], "double");
        var call = parse("(%s)(amount)".formatted(one.definition()), one.functions(), "amount");
        assertThat(call.namesRead(true)).containsExactly("amount");
        var text = parse("[string(p0), %s]".formatted(one.definition()), one.functions(), "p0");
        assertThat(text.names()).containsExactly("p0");
        assertThat(text.namesRead(true)).isEmpty();
        assertThat(call.nullParts(name -> FeelType.of(ColumnType.STRING))).isEmpty();
    }

    // ---- calling a function on the list ---------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "n1     | java.lang.Math    | cos(double)               | 123             | -0.8879689066918555",
            "n1, n2 | java.lang.Math    | max(double,double)        | 123.45, 456.78  | 456.78",
            "n1, n2 | java.lang.Math    | max(double, double)       | 123, 456        | 456",
            "n1, n2 | java.lang.Math    | max(int,int)              | 123, 456        | 456",
            "n1, n2 | java.lang.Math    | max(long,long)            | 123, 456        | 456",
            "n1, n2 | java.lang.Math    | max(float,float)          | 123.46, 456.78  | 456.78",
            "n1     | java.lang.Short   | valueOf(short)            | 123             | 123",
            "n1     | java.lang.Byte    | valueOf(byte)             | 3               | 3",
            "n1     | java.lang.String  | valueOf(char)             | \"a\"           | \"a\"",
            "n1     | java.lang.Integer | valueOf(java.lang.String) | \"123\"         | 123",
            "s, n   | java.lang.String  | format(java.lang.String, [Ljava.lang.Object;) | \"foo %s\", \"bar\"        | \"foo bar\"",
            "s, n   | java.lang.String  | format(java.lang.String, [Ljava.lang.Object;) | \"%s-%s\", [\"a\", \"b\"]  | \"a-b\""})
    void the_functions_of_the_tck_are_called(String parameters, String className, String signature, String arguments, String expected) {
        // the definitions of the DMN TCK's 0076-feel-external-java
        var definition = java("function(" + parameters + ")", className, signature);
        assertThat(evaluate("{f: %s, r: f(%s), same: r = %s}.same".formatted(definition, arguments, expected), JAVA_LANG)).isEqualTo(true);
        assertThat(errors).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "(MAX)(1, 2)                                                            | 2",
            "(MAX)(b: 1, a: 2)                                                      | 2",
            "[MAX][1](1, 2)                                                         | 2",
            "{a: {max: MAX}, r: a.max(1, 2)}.r                                      | 2",
            "(function(g) g(1, 2))(MAX)                                             | 2",
            "(function(g: function<number, number>->Any) g(1, 2))(MAX)              | 2",
            "(function(x) {max: MAX, r: max(x, 2)}.r)(5)                            | 5",
            "{max: MAX, r: sum(for i in 1..3 return max(i, 2))}.r                   | 7",
            "{max: MAX, r: count([1, 2, 3][max(item, 2) > 2])}.r                    | 1",
            "{max: MAX, r: if max(1, 2) = 2 then 3 else 4}.r                        | 3",
            "{descending: MAX, r: sort([1, 3, 2], function(x, y) descending(x, y) = x)[1]}.r    | 3",
            "{over: function(x, y) external {java: {class: \"java.lang.Math\", method signature: \"max(int,int)\"}}, "
                    + "r: list replace([1, 2], function(item, n) over(item, 1) = 2, 9)[2]}.r          | 9"})
    void a_java_function_is_a_function_like_any_other(String text, String expected) {
        assertThat((BigDecimal) evaluate(text.replace("MAX", MAX), JAVA_LANG)).isEqualByComparingTo(expected);
        assertThat(errors).isEmpty();
    }

    @Test
    void a_parameter_of_a_declared_type_is_bound_as_any_functions_is() {
        var seen = new ArrayList<Object>();
        var one = One.of(a -> seen.add(a[0]), "java.lang.Object");
        var listed = one.definition().replace("p0", "p0: list<number>");

        assertThat(evaluate("(" + listed + ")(7)", one.functions())).isEqualTo(true);
        assertThat(seen).containsExactly(List.of(number("7")));
        assertThat(evaluate("(" + listed + ")(\"x\")", one.functions())).isNull();
        assertThat(errors).containsExactly("argument \"x\" is not a list<number>");
        assertThat(evaluate("(" + listed + ")(1, 2)", one.functions())).isNull();
        assertThat(seen).hasSize(1);
        // a type the model does not define makes the definition null, as any function's
        assertThat(evaluate("(" + one.definition().replace("p0", "p0: tPrice") + ")(1)", one.functions())).isNull();
        assertThat(seen).hasSize(1);
    }

    @Test
    void a_function_without_parameters_is_called_and_null_is_a_result() {
        assertThat(call(One.of(a -> a.length), "")).isEqualTo(number("0"));
        assertThat(call(One.of(a -> null), "")).isNull();
        assertThat(errors).isEmpty();
    }

    @Test
    void the_type_of_its_result_is_known_only_once_it_is_called() {
        // as for a function of FEEL whose body tells no type: a parameter that wants a function to a number does not take it
        for (var function : List.of(MAX, "function(a, b) a")) {
            errors.clear();
            assertThat(evaluate("(function(g: function<number, number>->number) g(1, 2))(%s)".formatted(function), JAVA_LANG)).isNull();
            assertThat(errors).containsExactly("argument a function is not a function<number, number>->number");
        }
    }

    @Test
    void its_value_may_be_invoked_from_java() {
        var max = (FeelFunction) evaluate(MAX, JAVA_LANG);

        assertThat(max.invoke(List.of(1, 2.5), errors::add)).isEqualTo(number("2.5"));
        assertThat(max.parameters()).containsExactly("a", "b");
        assertThat(max.type()).isEqualTo(new FeelType.FunctionOf(List.of(FeelType.ANY, FeelType.ANY), FeelType.ANY));
        assertThat(max.invoke(List.of("x", 1), errors::add)).isNull();
        assertThat(errors).hasSize(1);
    }

    @Test
    void two_definitions_are_equal_when_they_name_the_same_function_with_the_same_text() {
        var other = java("function(a, b)", "java.lang.Math", "max(int,int)");
        var unlisted = java("function(a, b)", "x".repeat(70) + "1", "f()");

        assertThat(evaluate("{f: %s, g: %s, r: f = g}.r".formatted(MAX, MAX), JAVA_LANG)).isEqualTo(true);
        assertThat(evaluate("{f: %s, g: %s, r: f = g}.r".formatted(MAX, other), JAVA_LANG)).isEqualTo(false);
        assertThat(evaluate("{f: %s, g: %s, r: f = g}.r".formatted(MAX, MAX.replace("a, b", "b, a")), JAVA_LANG)).isEqualTo(false);
        // the messages show the first 64 characters alone, which these two share
        assertThat(evaluate("{f: %s, g: %s, r: f = g}.r".formatted(unlisted, unlisted), JAVA_LANG)).isEqualTo(true);
        assertThat(evaluate("{f: %s, g: %s, r: f = g}.r".formatted(unlisted, unlisted.replace("x1", "x2")), JAVA_LANG)).isEqualTo(false);
    }

    /** DMN 1.5, Table 53: the same parameters and mapping information make two external functions equal, whereas others need the same scope. */
    @Test
    void definitions_in_two_scopes_are_equal_as_a_java_function_reads_no_names() {
        var apart = "{f: %s, in: {more: 1, g: %s}, r: f = in.g}.r";

        assertThat(evaluate(apart.formatted(MAX, MAX), JAVA_LANG)).isEqualTo(true);
        assertThat(evaluate(apart.formatted(MAX, MAX), NONE)).isEqualTo(true);
        assertThat(evaluate(apart.formatted(MAX, MAX.replace("max(", "min(")), JAVA_LANG)).isEqualTo(false);
        assertThat(evaluate(apart.formatted(MAX, MAX.replace("a, b", "a: number, b")), JAVA_LANG)).isEqualTo(false);
        assertThat(evaluate(apart.formatted("function(a, b) a", "function(a, b) a"), JAVA_LANG)).isEqualTo(false);
        assertThat(evaluate(MAX, JAVA_LANG)).isEqualTo(evaluate(MAX, JAVA_LANG)).hasSameHashCodeAs(evaluate(MAX, JAVA_LANG));
        assertThat(evaluate("function(a) a", null)).isNotEqualTo(evaluate("function(a) a", null));

        var boxed = boxed(FeelType.ANY, FeelType.ANY, FeelType.ANY, "java.lang.Math", "max(int,int)");
        assertThat(invoking(boxed, "f", JAVA_LANG).evaluate(name -> null)).isEqualTo(invoking(boxed, "f", JAVA_LANG).evaluate(name -> null));
    }

    /** DMN 1.5, 10.3.2.13.5: positional arguments must all be there, and a parameter that no named argument is for is null. */
    @Test
    void a_parameter_that_is_not_named_is_null_and_one_without_a_position_is_an_error() {
        var seen = new ArrayList<List<Object>>();
        var one = One.of(a -> seen.add(java.util.Arrays.asList(a)), "java.lang.String", "java.lang.Integer");

        assertThat(call(one, "p1: 2")).isEqualTo(true);
        assertThat(call(one, "p0: \"a\"")).isEqualTo(true);
        assertThat(errors).isEmpty();
        assertThat(seen).containsExactly(java.util.Arrays.asList(null, 2), java.util.Arrays.asList("a", null));
        for (var arguments : List.of("", "\"a\"", "\"a\", 2, 3", "p0: \"a\", p2: 2", "p0: \"a\", p0: \"b\"")) {
            errors.clear();
            assertThat(call(one, arguments)).as(arguments).isNull();
            assertThat(errors).as(arguments).hasSize(1);
        }
        assertThat(seen).hasSize(2);

        errors.clear();
        assertThat(evaluate("(%s)(a: 1)".formatted(MAX), JAVA_LANG)).as("a double has no null").isNull();
        assertThat(errors).containsExactly("parameter 2 of the Java function java.lang.Math.max(double,double) does not take null: not called");
    }

    @Test
    void parsing_typing_and_composing_call_no_function() {
        var calls = new AtomicInteger();
        var one = One.of(a -> calls.incrementAndGet());
        var text = "{f: %s, r: f()}.r".formatted(one.definition());
        var scope = FeelExpression.closedScope(List.of(), Map.of()).externalFunctions(one.functions());
        var boxed = new DecisionLogic.Context(List.of(new DecisionLogic.ContextEntry("f", new DecisionLogic.LiteralExpression(one.definition())),
                new DecisionLogic.ContextEntry("r", new DecisionLogic.LiteralExpression("f()"))), null, FeelType.ANY);

        var parsed = FeelExpression.parse(text, scope);
        var composed = FeelExpression.compose(boxed, scope);
        for (var expression : List.of(parsed, composed)) {
            expression.type(name -> null);
            assertThat(expression.literals()).as("the names in the definition are no literals of the expression").isEmpty();
            assertThat(expression.names()).isEmpty();
            assertThat(expression.unsupported()).isEmpty();
            assertThat(expression.uncallableFunctions()).isEmpty();
        }
        assertThat(calls).hasValue(0);

        assertThat(parsed.evaluate(name -> null)).isEqualTo(number("1"));
        assertThat(composed.evaluate(name -> null)).extracting("r").isEqualTo(number("2"));
    }

    // ---- what is not on the list ------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            // a method the class does not have, a class that does not exist, other parameter types, one that is there but not listed
            "java.lang.Math    | foo(double,double)",
            "java.lang.Foo     | max(double,double)",
            "java.lang.Math    | max(java.lang.String, java.lang.String)",
            "java.lang.Math    | min(double,double)",
            "java.lang.System  | exit(int)",
            // another spelling
            "java.lang.Math    | max(double,  double)",
            "java/lang/Math    | max(double,double)",
            "java.lang.Math    | *",
            // another number of parameters than the definition's
            "java.lang.Math    | cos(double)",
            "java.lang.Integer | valueOf(java.lang.String)"})
    void a_function_not_on_the_list_gives_null_with_one_and_the_same_message(String className, String signature) {
        var definition = java("function(a, b)", className, signature);
        var message = "the Java function %s.%s with 2 parameter(s)".formatted(className, signature) + NOT_LISTED;

        for (var functions : List.of(JAVA_LANG, NONE)) {
            errors.clear();
            var expression = parse("{f: %s, g: %s, r: f(1, 2)}.r".formatted(definition, definition), functions);
            assertThat(expression.uncallableFunctions()).containsExactly(message);
            assertThat(expression.unsupported()).isEmpty();
            assertThat(expression.evaluate(name -> null, errors::add)).isNull();
            assertThat(errors).containsExactly(message + ": not called");
        }
    }

    @Test
    void the_functions_that_cannot_be_called_are_named_in_the_order_written_wherever_they_are() {
        var expression = parse("{a: [%s], b: %s, c: for x in [1] return (%s)(x), d: if true then 1 else (%s)(1)}".formatted(
                java("function(x)", "a.B", "one(int)"), MAX, java("function(x)", "a.B", "two(int)"), java("function()", "a.B", "three()")),
                JAVA_LANG);

        assertThat(expression.uncallableFunctions()).containsExactly(
                "the Java function a.B.one(int) with 1 parameter(s)" + NOT_LISTED,
                "the Java function a.B.two(int) with 1 parameter(s)" + NOT_LISTED,
                "the Java function a.B.three() with 0 parameter(s)" + NOT_LISTED);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            // a parameter of a type that is not there makes the definition null, and what it is in
            "function(n: tNope) external MAPPING",
            "{f: function(n: tNope) external MAPPING, r: f(1)}.r",
            "function(x: tNope) function(n) external MAPPING",
            "function(x: tNope) {g: [function(n) external MAPPING]}",
            // so does such a type, or an argument named twice, where the function is an operand or an argument
            "(function(n) external MAPPING) instance of tNope",
            "count(list: function(n) external MAPPING, list: 1)"})
    void a_function_that_cannot_be_called_is_named_where_the_definition_is_null_too(String text) {
        var expression = parse(text.replace("MAPPING", "{java: {class: \"a.B\", method signature: \"nope(int)\"}}"), NONE);

        assertThat(expression.uncallableFunctions()).containsExactly("the Java function a.B.nope(int) with 1 parameter(s)" + NOT_LISTED);
        assertThat(expression.evaluate(name -> null, errors::add)).isNull();
        assertThat(errors).isNotEmpty();
    }

    @Test
    void two_functions_that_differ_late_in_a_textsignature_are_both_named() {
        var same = "check(" + "java.lang.String,".repeat(4);
        var text = new ArrayList<String>();
        for (var signature : List.of(same + "int)", same + "java.util.List)", same + "int)")) {
            text.add(java("function(a, b, c, d, e)", "com.acme.pricing.internal.rules.of.the.european.market.and.others.Rules", signature));
        }
        // the same function with another number of parameters is another definition; other names of its parameters are not
        text.add(text.getFirst().replace("(a, b, c, d, e)", "(a)"));
        text.add(text.getFirst().replace("(a, b, c, d, e)", "(v, w, x, y, z)"));
        var message = "the Java function com.acme.pricing.internal.rules.of.the.european.market.and.others.Rules.%s%s) with %d parameter(s)%s";

        assertThat(parse(text.toString(), NONE).uncallableFunctions()).containsExactly(
                message.formatted(same, "int", 5, NOT_LISTED),
                message.formatted(same, "java.util.List", 5, NOT_LISTED),
                message.formatted(same, "int", 1, NOT_LISTED));
    }

    /** Never on a list, and named by the models below: nothing loads it, which would run its static initializer. */
    private static final class Trap {
        static {
            Trace.LOADED.set(true);
        }

        public static boolean run() {
            return true;
        }
    }

    private static final class Trace {
        static final AtomicBoolean LOADED = new AtomicBoolean();
    }

    @Test
    void a_class_that_a_model_names_is_never_loaded() {
        var text = "(%s)()".formatted(java("function()", ExternalInvocationTest.class.getName() + "$Trap", "run()"));

        assertThat(evaluate(text, null)).isNull();
        assertThat(evaluate(text, NONE)).isNull();
        assertThat(evaluate(text, JAVA_LANG)).isNull();
        assertThat(errors).filteredOn(error -> error.endsWith(": not called")).hasSize(2);
        assertThat(Trace.LOADED).isFalse();
        assertThat(Trap.run()).isTrue();
        assertThat(Trace.LOADED).as("the class leaves its trace when something does load it").isTrue();
    }

    @Test
    void one_place_alone_looks_up_what_a_model_names() {
        var engine = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("io.github.brunopacheco1.praecepta.engine");

        assertThat(engine.get(ExternalFunctions.class).getMethodCallsToSelf()).filteredOn(call -> call.getName().equals("find"))
                .singleElement().extracting(call -> call.getOriginOwner().getName()).isEqualTo(Node.External.class.getName());
    }

    @Test
    void characters_that_cannot_be_seen_do_not_reach_a_message_and_textnames_are_cut() {
        var hidden = "a\\n1\\u00852\\u20283\\u20294\\u202E5\\u200B6\\uD8007\\uDC008\\u0000";
        var text = "(%s)()".formatted(java("function()", hidden, hidden + "\\U01F600()"));
        var clean = "a\uFFFD1\uFFFD2\uFFFD3\uFFFD4\uFFFD5\uFFFD6\uFFFD7\uFFFD8\uFFFD";

        assertThat(evaluate(text, NONE)).isNull();
        assertThat(errors).containsExactly(
                "the Java function %s.%s\uD83D\uDE00() with 0 parameter(s)%s: not called".formatted(clean, clean, NOT_LISTED));

        var full = "x".repeat(512);
        assertThat(parse(java("function()", full, full + "y"), NONE).uncallableFunctions())
                .containsExactly("the Java function %s.%s… with 0 parameter(s)%s".formatted(full, full, NOT_LISTED));
        // the cut does not halve a character
        assertThat(FeelValues.printable("x".repeat(63) + "\uD83D\uDE00", 64)).isEqualTo("x".repeat(63) + "…");
        assertThat(FeelValues.printable("x".repeat(62) + "\uD83D\uDE00y", 64)).isEqualTo("x".repeat(62) + "\uD83D\uDE00…");
    }

    // ---- boxed function definitions ---------------------------------------------------------------------

    private static final FeelType NUMBER = FeelType.of(ColumnType.NUMBER);
    private static final FeelType STRING = FeelType.of(ColumnType.STRING);

    /** A boxed function of a number and {@code name}, in Java, of a declared type, and the names it gives, each of a type. */
    private static DecisionLogic.FunctionDefinition boxed(FeelType type, FeelType mappingType, FeelType nameType, String className,
            String signature) {
        var names = List.of(new DecisionLogic.ContextEntry("class", new DecisionLogic.LiteralExpression("\"" + className + "\"", nameType)),
                new DecisionLogic.ContextEntry("method signature", new DecisionLogic.LiteralExpression("\"" + signature + "\"", nameType)));
        return new DecisionLogic.FunctionDefinition(
                List.of(new DecisionLogic.Parameter("a", NUMBER), new DecisionLogic.Parameter("b", FeelType.ANY)),
                new DecisionLogic.Context(names, null, mappingType), type, DecisionLogic.FunctionDefinition.Kind.JAVA);
    }

    /** What {@code result} gives with {@code f} bound to a boxed function. */
    private static FeelExpression invoking(DecisionLogic.FunctionDefinition function, String result, ExternalFunctions functions) {
        var context = new DecisionLogic.Context(List.of(new DecisionLogic.ContextEntry("f", function)),
                new DecisionLogic.LiteralExpression(result, FeelType.ANY), FeelType.ANY);
        return FeelExpression.compose(context, FeelExpression.scope(List.of(), Map.of()).externalFunctions(functions));
    }

    @Test
    void a_boxed_java_function_is_called_and_bound_to_the_types_it_declares() {
        var any = boxed(FeelType.ANY, FeelType.ANY, FeelType.ANY, "java.lang.Math", "max(int, int)");
        assertThat(invoking(any, "f(1, 2)", JAVA_LANG).evaluate(name -> null, errors::add)).isEqualTo(number("2"));
        assertThat(invoking(any, "f(b: 1, a: [3])", JAVA_LANG).evaluate(name -> null, errors::add)).isEqualTo(number("3"));
        assertThat(errors).isEmpty();
        assertThat(invoking(any, "f(\"x\", 2)", JAVA_LANG).evaluate(name -> null, errors::add)).isNull();
        assertThat(errors).containsExactly("argument \"x\" is not a number");

        var listed = new FeelType.FunctionOf(List.of(NUMBER, NUMBER), new FeelType.ListOf(NUMBER));
        assertThat(invoking(boxed(listed, FeelType.ANY, FeelType.ANY, "java.lang.Math", "max(int,int)"), "f(1, 2)", JAVA_LANG)
                .evaluate(name -> null)).as("bound to the result's type").isEqualTo(List.of(number("2")));
    }

    @Test
    void the_types_that_the_names_of_a_boxed_java_function_declare_do_not_matter() {
        var mapping = new FeelType.Context(Map.of("class", STRING));
        for (var function : List.of(boxed(FeelType.ANY, FeelType.ANY, STRING, "java.lang.Math", "max(int,int)"),
                boxed(FeelType.ANY, mapping, FeelType.ANY, "java.lang.Math", "max(int,int)"),
                boxed(FeelType.ANY, mapping, STRING, "java.lang.Math", "max(int,int)"))) {
            assertThat(invoking(function, "f(1, 2)", JAVA_LANG).evaluate(name -> null)).isEqualTo(number("2"));
        }
    }

    @Test
    void a_boxed_java_function_that_is_not_on_the_list_cannot_be_called_and_without_a_list_is_not_evaluated() {
        var function = boxed(FeelType.ANY, FeelType.ANY, FeelType.ANY, "a.B", "f(int,int)");
        var message = "the Java function a.B.f(int,int) with 2 parameter(s)" + NOT_LISTED;

        var listed = invoking(function, "f(1, 2)", JAVA_LANG);
        assertThat(listed.uncallableFunctions()).containsExactly(message);
        assertThat(listed.unsupported()).isEmpty();
        assertThat(listed.evaluate(name -> null, errors::add)).isNull();
        assertThat(errors).containsExactly(message + ": not called");

        var unlisted = invoking(function, "f(1, 2)", null);
        assertThat(unlisted.uncallableFunctions()).isEmpty();
        assertThat(unlisted.unsupported()).containsExactly(UNSUPPORTED);
        assertThat(unlisted.evaluate(name -> null)).isNull();
    }

    // ---- what stays rejected ----------------------------------------------------------------------------

    private static final FeelExpression.Unsupported UNSUPPORTED = new FeelExpression.Unsupported("an external function (Java or PMML)");

    @ParameterizedTest
    @ValueSource(strings = {
            "{pmml: {document: \"d.pmml\", model: \"m\"}}",
            "{java: {class: \"java.lang.Math\", method signature: \"max(double,double)\"}, pmml: {document: \"d\", model: \"m\"}}",
            "{Java: {class: \"java.lang.Math\", method signature: \"max(double,double)\"}}",
            "{class: \"java.lang.Math\", method signature: \"max(double,double)\"}",
            "{java: {class: \"java.lang.Math\"}}",
            "{java: {method signature: \"max(double,double)\"}}",
            "{java: {class: \"java.lang.Math\", method: \"max(double,double)\"}}",
            "{java: {class: \"java.lang.Math\", method signature: \"max(double,double)\", more: 1}}",
            "{java: {class: \"java.lang.\" + \"Math\", method signature: \"max(double,double)\"}}",
            "{java: {class: C, method signature: \"max(double,double)\"}}",
            "{java: {class: \"java.lang.Math\", method signature: null}}",
            "{java: {class: \"java.lang.Math\", method signature: 1}}",
            "{java: if true then {class: \"java.lang.Math\", method signature: \"max(double,double)\"} else null}",
            "{java: \"java.lang.Math.max(double,double)\"}",
            "\"java.lang.Math.max(double,double)\"",
            "M",
            "{}"})
    void anything_but_two_literal_names_stays_unsupported_with_a_list_too(String mapping) {
        var expression = parse("(function(a, b) external %s)(1, 2)".formatted(mapping), JAVA_LANG, "C", "M");

        assertThat(expression.unsupported()).containsExactly(UNSUPPORTED);
        assertThat(expression.uncallableFunctions()).isEmpty();
        assertThat(expression.evaluate(Map.of("C", "java.lang.Math")::get, errors::add)).isNull();
        assertThat(errors).first().isEqualTo("an external function (Java or PMML), which Praecepta does not evaluate, by design: not evaluated");
    }

    @Test
    void without_a_list_every_definition_in_java_stays_unsupported() {
        var names = List.of("x");
        for (var scope : List.of(FeelExpression.scope(names, Map.of()), FeelExpression.closedScope(names, Map.of()), FeelExpression.namesScope(names),
                FeelExpression.scope(names, Map.of()).externalFunctions(JAVA_LANG).externalFunctions(null))) {
            var expression = FeelExpression.parse("(" + MAX + ")(1, 2)", scope);
            assertThat(expression.unsupported()).containsExactly(UNSUPPORTED);
            assertThat(expression.uncallableFunctions()).isEmpty();
            assertThat(expression.evaluate(name -> null)).isNull();
        }
    }

    @Test
    void a_scope_given_a_list_is_another_scope_with_the_same_names_and_types() {
        var scope = FeelExpression.scope(List.of("the price"), Map.of("tPrice", FeelType.of(ColumnType.NUMBER)));
        var listed = scope.externalFunctions(JAVA_LANG);
        var text = "if the price instance of tPrice then (%s)(the price, 2) else 0".formatted(MAX);

        assertThat((BigDecimal) FeelExpression.parse(text, listed).evaluate(name -> number("5"))).isEqualByComparingTo("5");
        assertThat(FeelExpression.parse(text, scope).unsupported()).containsExactly(UNSUPPORTED);
    }

    @Test
    void a_cell_has_no_list_but_may_invoke_a_function_it_is_given() {
        var scope = FeelExpression.scope(List.of("max"), Map.of()).externalFunctions(JAVA_LANG);
        var max = evaluate(MAX, JAVA_LANG);

        assertThat(FeelUnaryTests.parse("> (" + MAX + ")(1, 2)", scope).unsupported()).containsExactly(UNSUPPORTED);
        assertThat(FeelUnaryTests.parse("not(> (" + MAX + ")(1, 2))", scope).unsupported()).containsExactly(UNSUPPORTED);
        var cell = FeelUnaryTests.parse("> max(1, 2)", scope);
        assertThat(cell.unsupported()).isEmpty();
        assertThat(cell.matches(3, name -> max, null)).isTrue();
        assertThat(cell.matches(2, name -> max, null)).isFalse();
    }

    // ---- what fails -------------------------------------------------------------------------------------

    @Test
    void null_takes_the_place_of_an_argument_that_does_not_convert_and_the_function_is_called() {
        var seen = new ArrayList<List<Object>>();
        var types = List.of("java.lang.String", "java.lang.Integer", "java.util.List", "int[]", "javax.xml.datatype.XMLGregorianCalendar");
        var one = One.of(a -> seen.add(java.util.Arrays.asList(a)), types.toArray(String[]::new));
        var wrong = List.of("1", "1.5", "\"x\"", "[1, null]", "@\"10:30:00@Europe/Paris\"");
        var function = "the Java function a.B.f(%s)".formatted(String.join(",", types));

        assertThat(call(one, String.join(", ", wrong))).isEqualTo(true);
        assertThat(errors).containsExactly(
                "parameter 1 of " + function + " does not take 1: null is passed",
                "parameter 2 of " + function + " does not take 1.5: null is passed",
                "parameter 3 of " + function + " does not take \"x\": null is passed",
                "parameter 4 of " + function + " does not take [1, null]: null is passed",
                "parameter 5 of " + function + " does not take 10:30:00@Europe/Paris: null is passed");
        assertThat(call(one, "\"a\", 1.5, [], null, null")).isEqualTo(true);
        assertThat(errors).hasSize(6);
        assertThat(seen).containsExactly(java.util.Arrays.asList(null, null, null, null, null),
                java.util.Arrays.asList("a", null, List.of(), null, null));
    }

    @Test
    void an_argument_that_holds_a_value_that_does_not_convert_is_null_as_a_whole() {
        var seen = new ArrayList<Object>();
        var one = One.of(a -> seen.add(a[0]), "java.lang.Object");

        for (var argument : List.of("[1, [1..2]]", "{a: {b: [1..2]}}", "[1, function(x) x]", "[@\"10:30:00@Europe/Paris\"]")) {
            assertThat(call(one, argument)).as(argument).isEqualTo(true);
        }
        assertThat(seen).hasSize(4).containsOnlyNulls();
        assertThat(errors).hasSize(4).allSatisfy(error -> assertThat(error).endsWith(": null is passed"));
    }

    @Test
    void a_function_is_not_called_without_a_value_for_a_parameter_of_a_primitive_type() {
        var calls = new AtomicInteger();
        var one = One.of(a -> calls.incrementAndGet(), "java.lang.Object", "int");

        for (var argument : List.of("\"x\"", "1.5", "null", "3000000000")) {
            assertThat(call(one, "1, " + argument)).isNull();
        }
        assertThat(errors).containsExactly(
                "parameter 2 of the Java function a.B.f(java.lang.Object,int) does not take \"x\": not called",
                "parameter 2 of the Java function a.B.f(java.lang.Object,int) does not take 1.5: not called",
                "parameter 2 of the Java function a.B.f(java.lang.Object,int) does not take null: not called",
                "parameter 2 of the Java function a.B.f(java.lang.Object,int) does not take 3000000000: not called");
        assertThat(calls).hasValue(0);
        assertThat(call(one, "null, 1")).isEqualTo(number("1"));
        assertThat(call(one, "[1..2], 1")).isEqualTo(number("2"));
        var passed = "parameter 1 of the Java function a.B.f(java.lang.Object,int) does not take [1..2]: null is passed";
        assertThat(errors).hasSize(5).last().isEqualTo(passed);
        // no error says that null is passed where there is no call
        assertThat(call(one, "[1..2], null")).isNull();
        assertThat(errors).hasSize(6).last().asString().endsWith(" does not take null: not called");
    }

    @Test
    void a_function_is_not_called_once_its_arguments_reach_a_limit() {
        var calls = new AtomicInteger();
        var one = One.of(a -> calls.incrementAndGet(), "java.util.List");
        var text = "{f: %s, r: f(for i in 1..600000 return i)}.r".formatted(one.definition());

        assertThat(evaluate(text, one.functions())).isNull();
        assertThat(calls).hasValue(0);
        assertThat(errors).containsExactly("the evaluation takes more than 1000000 steps");
    }

    @Test
    void a_value_in_a_message_has_no_character_that_cannot_be_seen_and_is_itself_left_as_it_is() {
        var one = One.of(a -> 1, "int");
        var forged = "\"a\\nERROR forged\\u2028\\u202E\"";

        for (var value : List.of(forged, "[1, " + forged + "]", "[" + forged + "..\"b\"]")) {
            errors.clear();
            assertThat(call(one, value)).isNull();
            assertThat(evaluate("abs(" + value + ")", null)).isNull();
            assertThat(errors).hasSize(2).allSatisfy(error -> assertThat(error).contains("\"a\uFFFDERROR forged\uFFFD\uFFFD\"")
                    .doesNotContain("\n", "\u2028", "\u202E"));
        }
        assertThat(evaluate(forged, null)).isEqualTo("a\nERROR forged\u2028\u202E");
        assertThat(evaluate("string([" + forged + "..\"b\"])", null)).isEqualTo("[\"a\nERROR forged\u2028\u202E\"..\"b\"]");
    }

    @Test
    void a_result_feel_has_no_type_for_gives_null_with_an_error() {
        for (var result : List.of(Optional.of(1), Double.NaN, new int[] {1}, List.of(Optional.empty()))) {
            errors.clear();
            assertThat(call(One.of(a -> result), "")).isNull();
            assertThat(errors).containsExactly("the Java function a.B.f() gave a value FEEL has no type for");
        }
    }

    /** Throws any exception, declared or not. */
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> Object sneakily(Throwable thrown) throws E {
        throw (E) thrown;
    }

    private static List<Throwable> whatGivesNull() {
        return List.of(new IllegalStateException("secret"), new java.io.IOException("secret"), new Throwable("secret"),
                new NoSuchMethodError("secret"), new ExceptionInInitializerError("secret"));
    }

    @Test
    void a_function_that_throws_gives_null_with_an_error_that_names_the_exception_and_not_its_message() {
        for (var thrown : whatGivesNull()) {
            errors.clear();
            assertThat(call(One.of(a -> ExternalInvocationTest.<RuntimeException>sneakily(thrown)), "")).isNull();
            assertThat(errors).containsExactly("the Java function a.B.f() threw " + thrown.getClass().getName());
        }
    }

    @Test
    void a_returned_list_or_map_that_throws_gives_null_with_an_error_too() {
        var list = new AbstractList<Object>() {
            @Override
            public Object get(int index) {
                throw new IllegalStateException("secret");
            }

            @Override
            public int size() {
                return 1;
            }
        };
        var map = new AbstractMap<String, Object>() {
            @Override
            public Set<Entry<String, Object>> entrySet() {
                throw new IllegalStateException("secret");
            }
        };
        for (var result : List.of(list, map, List.of(list), Map.of("a", map))) {
            errors.clear();
            assertThat(call(One.of(a -> result), "")).isNull();
            assertThat(errors).containsExactly("the Java function a.B.f() threw java.lang.IllegalStateException");
        }
    }

    @Test
    void an_interrupted_function_leaves_its_thread_interrupted() {
        assertThat(call(One.of(a -> {
            throw new InterruptedException("secret");
        }), "")).isNull();
        assertThat(Thread.interrupted()).isTrue();
        assertThat(errors).containsExactly("the Java function a.B.f() threw java.lang.InterruptedException");
    }

    @Test
    void an_error_of_the_jvm_reaches_the_caller_and_leaves_the_next_evaluation_as_it_was() {
        var one = One.of(a -> {
            throw new OutOfMemoryError("test");
        });
        for (int i = 0; i < 100; i++) {
            assertThatExceptionOfType(OutOfMemoryError.class).isThrownBy(() -> call(one, "")).withMessage("test");
        }
        // were the nesting of each, or its steps, not given back, this would fail
        assertThat(evaluate("{f: function(n) if n = 0 then 0 else 1 + f(n - 1), r: f(100)}.r", NONE)).isEqualTo(number("100"));
        assertThat(errors).isEmpty();
        var own = One.of(a -> {
            throw new AssertionError("the application's own");
        });
        assertThatExceptionOfType(AssertionError.class).isThrownBy(() -> call(own, "")).withMessage("the application's own");
    }

    private static int depth(int n) {
        return n == 0 ? 0 : 1 + depth(n - 1);
    }

    @Test
    void a_function_that_recurses_beyond_the_stack_gives_null_with_an_error() {
        var one = One.of(a -> depth((int) a[0]), "int");

        assertThat(evaluate("{f: %s, r: [f(10), f(1000000000), f(20)]}.r".formatted(one.definition()), one.functions()))
                .isEqualTo(java.util.Arrays.asList(number("10"), null, number("20")));
        assertThat(errors).containsExactly("the Java function a.B.f(int) threw java.lang.StackOverflowError");
    }

    @Test
    void a_stack_that_overflows_in_rules_that_a_function_evaluates_leaves_the_evaluation_as_it_was() {
        var name = FeelExpression.parse("n", List.of("n"));
        var evaluating = new AtomicReference<Call>();
        evaluating.set(a -> name.evaluate(any -> {
            try {
                return evaluating.get().invoke(a);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }));
        var one = One.of(a -> evaluating.get().invoke(a));

        // the nesting of all those evaluations is given back, though the stack had no room left to do so
        assertThat(evaluate("{f: %s, d: function(n) if n = 0 then 0 else 1 + d(n - 1), r: [f(), d(100), f(), d(100)]}.r"
                .formatted(one.definition()), one.functions()))
                .isEqualTo(java.util.Arrays.asList(null, number("100"), null, number("100")));
        assertThat(errors).hasSize(2).containsOnly("the Java function a.B.f() threw java.lang.StackOverflowError");
        assertThat(evaluate("{d: function(n) if n = 0 then 0 else 1 + d(n - 1), r: d(100)}.r", NONE)).isEqualTo(number("100"));
    }

    // ---- the log ----------------------------------------------------------------------------------------

    /** What is logged at DEBUG while the task runs, by the JDK's own logging, which backs System.Logger. */
    private static List<LogRecord> logged(Runnable task) {
        var records = new ArrayList<LogRecord>();
        var handler = new Handler() {
            @Override
            public void publish(LogRecord logRecord) {
                records.add(logRecord);
            }

            @Override
            public void flush() {
                // nothing buffered
            }

            @Override
            public void close() {
                // nothing to release
            }
        };
        var logger = Logger.getLogger(ExternalFunctions.class.getName());
        var level = logger.getLevel();
        logger.setLevel(Level.ALL);
        logger.addHandler(handler);
        try {
            task.run();
        } finally {
            logger.removeHandler(handler);
            logger.setLevel(level);
        }
        return records;
    }

    @Test
    void an_exception_is_logged_with_its_frames_and_without_its_message_where_the_error_is_reported() {
        var one = One.of(a -> {
            throw new IllegalStateException("secret\nforged line");
        });
        var failing = parse("for i in 1..1000 return (%s)()".formatted(one.definition()), one.functions());

        assertThat(logged(() -> failing.evaluate(name -> null))).as("nobody listens to the errors").isEmpty();
        var records = logged(() -> failing.evaluate(name -> null, errors::add));

        assertThat(errors).hasSize(Env.MAX_ERRORS + 1);
        assertThat(records).hasSize(Env.MAX_ERRORS).allSatisfy(logged -> {
            assertThat(logged.getLevel()).isEqualTo(Level.FINE);
            assertThat(logged.getThrown()).isNull();
            assertThat(logged.getMessage()).startsWith("the Java function a.B.f() threw java.lang.IllegalStateException\n\tat ")
                    .contains(ExternalInvocationTest.class.getName()).doesNotContain("secret", "forged");
        });
    }

    // ---- limits -----------------------------------------------------------------------------------------

    private static final String TOO_MANY_STEPS = "the evaluation takes more than 1000000 steps";
    private static final String TOO_DEEP = "functions invoke one another more deeply than Praecepta evaluates (800 levels)";

    @Test
    void the_strings_a_function_returns_count_against_the_limit_of_characters() {
        var text = "x".repeat(9_000_000);
        var one = One.of(a -> text);

        assertThat(evaluate("string length((%s)())".formatted(one.definition()), one.functions())).isEqualTo(number("9000000"));
        assertThat(evaluate("{f: %s, r: count(for i in 1..30 return f())}.r".formatted(one.definition()), one.functions())).isNull();
        assertThat(errors).containsExactly("the strings + makes would hold more than 10000000 characters");
    }

    @Test
    void a_returned_list_that_never_ends_stops_the_evaluation() {
        var endless = new AbstractList<Object>() {
            @Override
            public Object get(int index) {
                return 1;
            }

            @Override
            public int size() {
                return Integer.MAX_VALUE;
            }
        };
        assertThat(call(One.of(a -> endless), "")).isNull();
        assertThat(errors).containsExactly(TOO_MANY_STEPS);
    }

    @Test
    void an_argument_of_many_elements_counts_a_step_for_each() {
        var one = One.of(a -> ((List<?>) a[0]).size(), "java.util.List");
        var text = "{l: for i in 1..200000 return i, f: %s, r: for k in 1..%d return f(l)}.r";

        assertThat(evaluate(text.formatted(one.definition(), 1), one.functions())).isEqualTo(List.of(number("200000")));
        assertThat(evaluate(text.formatted(one.definition(), 12), one.functions())).isNull();
        assertThat(errors).containsExactly(TOO_MANY_STEPS);
    }

    @Test
    void an_evaluation_that_a_function_starts_shares_the_limits_on_its_thread_and_has_its_own_on_another() {
        // about 600,000 steps: one is within the limit, two together are not
        var work = FeelExpression.parse("count(for i in 1..300000 return i)");
        var here = One.of(a -> work.evaluate(name -> null));
        var elsewhere = One.of(a -> CompletableFuture.supplyAsync(() -> work.evaluate(name -> null)).get());
        var twice = "{f: %s, r: [f(), f()]}.r";

        assertThat(evaluate(twice.formatted(elsewhere.definition()), elsewhere.functions())).isEqualTo(List.of(number("300000"), number("300000")));
        assertThat(errors).isEmpty();
        assertThat(evaluate(twice.formatted(here.definition()), here.functions())).isNull();
        assertThat(errors).containsExactly(beyondLimits("a.B.f()"));
    }

    /** The error of a function that evaluates rules beyond a limit, which every evaluation that calls one on the way reports. */
    private static String beyondLimits(String function) {
        return "the Java function %s evaluated rules beyond the limits of the evaluation that calls it: its result is not used".formatted(function);
    }

    /** {@code f} called with nothing within {@code depth} invocations of a function of the model. */
    private static String within(int depth, One one) {
        return "{f: %s, g: function(n) if n = 0 then f() else g(n - 1), r: g(%d)}.r".formatted(one.definition(), depth);
    }

    @Test
    void a_model_cannot_change_what_a_function_answers_by_calling_it_near_the_limit_of_nesting() {
        // rules of the application's own, which say that it is blocked: always, but null beyond the limit
        var blocked = FeelExpression.parse("{b: function(n) if n = 0 then true else b(n - 1), r: b(20)}.r");
        var allowed = One.of(a -> !Boolean.TRUE.equals(blocked.evaluate(name -> null)));
        var refused = new ArrayList<Integer>();
        for (int depth = 0; depth < 150; depth++) {
            errors.clear();
            var value = evaluate(within(depth, allowed), allowed.functions());
            assertThat(value).as("at depth %d", depth).isIn(false, null);
            if (value == null && errors.equals(List.of(beyondLimits("a.B.f()")))) {
                refused.add(depth);
            } else {
                assertThat(errors).as("at depth %d", depth).isEqualTo(value == null ? List.of(TOO_DEEP) : List.of());
            }
        }
        assertThat(refused).as("depths at which the function is called and its rules are not evaluated").hasSizeGreaterThan(10);
    }

    /** Rules of the application's own, which are true, but null where the stack does not hold them, and what they read at each size. */
    private static Stream<Arguments> rulesThatTakeStack() {
        IntFunction<String> text = size -> "a".repeat(size) + "!";
        var depth = One.of(a -> depth((int) a[0]) > 0, "int");
        return Stream.of(
                Arguments.of("a match", parse("matches(t, \"(a|b)*!\")", null, "t"), text),
                Arguments.of("a replacement", parse("replace(t, \"(a|b)*!\", \"x\") = \"x\"", null, "t"), text),
                Arguments.of("a split", parse("split(t, \"(a|b)*!\") = [\"\", \"\"]", null, "t"), text),
                // Java's regular expressions report a pattern that overflows the stack as one that is no pattern
                Arguments.of("a pattern", parse("matches(\"a\", t)", null, "t"),
                        (IntFunction<String>) size -> "(".repeat(size) + "a" + ")".repeat(size)),
                Arguments.of("a listed function", parse("(%s)(t)".formatted(depth.definition()), depth.functions(), "t"),
                        (IntFunction<Integer>) size -> size));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rulesThatTakeStack")
    void a_model_cannot_change_what_a_function_answers_by_calling_it_near_the_end_of_the_stack(String name, FeelExpression blocked,
            IntFunction<Object> size) throws InterruptedException {
        var given = new AtomicReference<Object>();
        var allowed = One.of(a -> !Boolean.TRUE.equals(blocked.evaluate(any -> given.get())));
        var wrong = new ArrayList<String>();
        var refusedForTheDepthAlone = new AtomicInteger();

        onStack(512, () -> {
            boolean fits = true;
            // the JIT makes the frames smaller as it goes, so each size is tried at once at both depths, up to one that fits at none
            for (int n = 50; fits; n += 1 + n / 40) {
                given.set(size.apply(n));
                fits = isAnswered(allowed, 0, n, wrong);
                if (!isAnswered(allowed, 100, n, wrong) && fits) {
                    refusedForTheDepthAlone.incrementAndGet();
                }
            }
        });

        assertThat(wrong).isEmpty();
        assertThat(refusedForTheDepthAlone).as("sizes that fit unless the model calls the function within its recursion").hasPositiveValue();
    }

    /** Whether the function gives its right answer, false, at that depth; all but that, or null with an error that names it, is wrong. */
    private static boolean isAnswered(One allowed, int depth, int size, List<String> wrong) {
        var reported = new ArrayList<String>();
        var value = parse(within(depth, allowed), allowed.functions()).evaluate(name -> null, reported::add);
        // the stack may end in the rules' own FEEL too, which the function then throws
        boolean refused = value == null && reported.size() == 1
                && List.of(beyondLimits("a.B.f()"), "the Java function a.B.f() threw java.lang.StackOverflowError").contains(reported.getFirst());
        if (!refused && !(Boolean.FALSE.equals(value) && reported.isEmpty())) {
            wrong.add("size %d at depth %d: %s %s".formatted(size, depth, value, reported));
        }
        return Boolean.FALSE.equals(value);
    }

    /** Runs a task on a thread whose stack has that many KiB, and expects it to throw nothing. */
    private static void onStack(int size, Runnable task) throws InterruptedException {
        var thrown = new AtomicReference<Throwable>();
        var thread = new Thread(null, task, "stack of " + size, size * 1024L);
        thread.setUncaughtExceptionHandler((any, e) -> thrown.set(e));
        thread.start();
        thread.join();
        assertThat(thrown).hasNullValue();
    }

    @Test
    void every_function_on_the_way_to_rules_beyond_the_stack_gives_null_and_rules_outside_a_function_only_their_own_error() {
        var text = "a".repeat(1_000_000) + "!";
        var blocked = FeelExpression.parse("matches(t, \"(a|b)*!\")", List.of("t"));
        var functions = new AtomicReference<ExternalFunctions>();
        var call = "(%s)()".formatted(java("function()", "a.B", "%s()"));
        functions.set(ExternalFunctions.builder()
                .add("a.B.outer()", a -> parse(call.formatted("inner"), functions.get()).evaluate(name -> null) == null)
                .add("a.B.inner()", a -> blocked.evaluate(name -> text) == null)
                .add("a.B.other()", a -> true)
                .build());

        assertThat(evaluate("[%s, %s]".formatted(call.formatted("outer"), call.formatted("other")), functions.get()))
                .isEqualTo(java.util.Arrays.asList(null, true));
        assertThat(errors).containsExactly(beyondLimits("a.B.outer()"));
        errors.clear();
        assertThat(blocked.evaluate(name -> text, errors::add)).isNull();
        assertThat(errors).containsExactly(
                "matches(...) takes a regular expression that matches the text without nesting deeper than the thread's stack");
    }

    @Test
    void a_list_that_evaluates_rules_beyond_the_limit_when_it_is_read_is_not_used_either() {
        var endless = FeelExpression.parse("{g: function(n) g(n), r: g(1)}.r");
        var one = One.of(a -> new AbstractList<Object>() {
            @Override
            public Object get(int index) {
                return endless.evaluate(name -> null) == null;
            }

            @Override
            public int size() {
                return 1;
            }
        });
        assertThat(call(one, "")).isNull();
        assertThat(errors).containsExactly(beyondLimits("a.B.f()"));
    }

    @Test
    void every_function_on_the_way_to_rules_beyond_the_limit_of_nesting_gives_null_and_the_others_their_result() {
        var endless = FeelExpression.parse("{g: function(n) g(n), r: g(1)}.r");
        var inner = new ArrayList<Object>();
        var functions = new AtomicReference<ExternalFunctions>();
        var call = "(function(a) external {java: {class: \"a.B\", method signature: \"%s(int)\"}})(%s)";
        functions.set(ExternalFunctions.builder()
                .add("a.B.outer(int)", a -> {
                    inner.add(parse(call.formatted("middle", a[0]), functions.get()).evaluate(name -> null));
                    return true;
                })
                .add("a.B.middle(int)", a -> (int) a[0] == 0 || endless.evaluate(name -> null) == null)
                .build());

        assertThat(evaluate("[%s, %s, %s]".formatted(call.formatted("outer", 0), call.formatted("outer", 1), call.formatted("outer", 0)),
                functions.get())).isEqualTo(java.util.Arrays.asList(true, null, true));
        assertThat(inner).containsExactly(true, null, true);
        assertThat(errors).containsExactly(beyondLimits("a.B.outer(int)"));
    }

    @Test
    void rules_beyond_the_limits_of_steps_or_characters_end_the_evaluation_with_an_error_that_names_the_function() {
        var text = "x".repeat(6_000_000);
        var steps = FeelExpression.parse("count(for i in 1..600000 return i)");
        var characters = FeelExpression.parse("s + s", List.of("s"));
        for (var rules : List.of(steps, characters)) {
            // the function takes no error, and answers whatever its rules give
            var one = One.of(a -> rules.evaluate(name -> text) == null);
            // in a filter too, which tries its condition once without reporting its errors
            for (var model : List.of("[f()]", "[1, 2][f()]", "if f() then 1 else 2")) {
                errors.clear();
                assertThat(evaluate("{f: %s, r: %s}.r".formatted(one.definition(), model), one.functions())).as(model).isNull();
                assertThat(errors).as(model).containsExactly(beyondLimits("a.B.f()"));
            }
        }
    }

    @Test
    void rules_beyond_the_limits_of_their_own_thread_are_the_functions_own_matter() {
        var endless = FeelExpression.parse("{g: function(n) g(n), r: g(1)}.r");
        var one = One.of(a -> CompletableFuture.supplyAsync(() -> endless.evaluate(name -> null) == null).get());

        assertThat(call(one, "")).isEqualTo(true);
        assertThat(errors).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {512, 256})
    void a_function_that_evaluates_what_calls_it_stops_at_the_limit_of_nesting(int stack) throws InterruptedException {
        var calls = new AtomicInteger();
        var itself = new AtomicReference<FeelExpression>();
        var one = One.of(a -> {
            calls.incrementAndGet();
            return itself.get().evaluate(name -> null, errors::add);
        });
        itself.set(parse("(%s)()".formatted(one.definition()), one.functions()));

        onStack(stack, () -> itself.get().evaluate(name -> null, errors::add));

        assertThat(calls).hasValueBetween(30, 50);
        // where it stops, and then each function that evaluated it, the last one called first
        assertThat(errors.getFirst()).isEqualTo(TOO_DEEP);
        assertThat(errors.subList(1, errors.size())).hasSize(calls.get()).containsOnly(beyondLimits("a.B.f()"));
    }
}
