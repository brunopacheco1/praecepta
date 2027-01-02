/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import javax.xml.datatype.DatatypeFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What a Java function receives for FEEL's values, and what FEEL receives for what the function returns. */
@Timeout(30)
class ExternalValuesTest {

    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final Object NONE = ExternalValues.NOT_CONVERTED;
    private static final DatatypeFactory XML = DatatypeFactory.newDefaultInstance();

    private final List<String> errors = new ArrayList<>();
    private final Env env = Env.detached(errors::add);

    private Object toJava(Object value, String type) {
        return ExternalValues.toJava(value, type, env);
    }

    private Object toFeel(Object value) {
        return ExternalValues.toFeel(value, env);
    }

    private static BigDecimal number(String text) {
        return new BigDecimal(text);
    }

    // ---- FEEL to Java -------------------------------------------------------------------------------

    /** One row for each type of a parameter: a value in FEEL and what the function receives. */
    static Stream<Arguments> a_value_becomes_one_of_the_parameter_type() {
        var three = number("3");
        return Stream.of(
                Arguments.of("boolean", true, true),
                Arguments.of("byte", three, (byte) 3),
                Arguments.of("short", three, (short) 3),
                Arguments.of("char", "a", 'a'),
                Arguments.of("int", three, 3),
                Arguments.of("long", three, 3L),
                Arguments.of("float", number("456.78"), 456.78f),
                Arguments.of("double", number("456.78"), 456.78),
                Arguments.of("java.lang.Boolean", false, false),
                Arguments.of("java.lang.Byte", three, (byte) 3),
                Arguments.of("java.lang.Short", three, (short) 3),
                Arguments.of("java.lang.Character", "a", 'a'),
                Arguments.of("java.lang.Integer", three, 3),
                Arguments.of("java.lang.Long", three, 3L),
                Arguments.of("java.lang.Float", number("0.5"), 0.5f),
                Arguments.of("java.lang.Double", number("0.5"), 0.5),
                Arguments.of("java.lang.String", "abc", "abc"),
                Arguments.of("java.lang.Object", "abc", "abc"),
                Arguments.of("java.math.BigDecimal", number("1.50"), number("1.50")),
                Arguments.of("java.math.BigInteger", three, BigInteger.valueOf(3)),
                Arguments.of("javax.xml.datatype.XMLGregorianCalendar", LocalDate.EPOCH, XML.newXMLGregorianCalendar("1970-01-01")),
                Arguments.of("javax.xml.datatype.Duration", Duration.ofHours(1), XML.newDuration("P0DT1H0M0S")),
                Arguments.of("java.util.List", List.of(ONE, "a"), List.of(ONE, "a")),
                Arguments.of("java.util.Map", Map.of("a", ONE), Map.of("a", ONE)));
    }

    @ParameterizedTest
    @MethodSource
    void a_value_becomes_one_of_the_parameter_type(String type, Object value, Object expected) {
        assertThat(toJava(value, type)).isEqualTo(expected).hasSameClassAs(toJava(value, type));
        // an array holds the same, in an array of exactly that type, which a direct call casts it to
        var array = toJava(List.of(value, value), type + "[]");
        assertThat(array.getClass().getTypeName()).isEqualTo(type + "[]");
        assertThat(java.lang.reflect.Array.getLength(array)).isEqualTo(2);
        assertThat(java.lang.reflect.Array.get(array, 1)).isEqualTo(expected);
        assertThat(errors).isEmpty();
    }

    @Test
    void every_type_of_the_grammar_has_its_row() {
        assertThat(a_value_becomes_one_of_the_parameter_type().map(row -> row.get()[0])).containsExactlyElementsOf(ExternalFunctionName.TYPES);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "byte   | 127  | 128", "byte | -128 | -129",
            "short  | 32767 | 32768", "java.lang.Short | -32768 | -32769",
            "int    | 2147483647 | 2147483648", "java.lang.Integer | -2147483648 | 3000000000",
            "long   | 9223372036854775807 | 9223372036854775808", "java.lang.Long | 1E+18 | 1E+19",
            "int    | 2.0  | 1.5", "long | 1E+3 | 0.1", "byte | 0 | 1E-6000", "long | -0.0 | 1E+6144",
            "java.math.BigInteger | 12345678901234567890123456789012340000 | 0.5", "java.math.BigInteger | 2.00 | 1E-6176",
            "float  | 3.4028235E+38  | 1E+39", "java.lang.Float | -3.4028235E+38 | -1E+39",
            "double | 1.7976931348623157E+308 | 1E+309", "java.lang.Double | 0.1 | -1E+6144"})
    void a_number_converts_within_the_range_of_the_type_and_is_never_cut(String type, String fits, String doesNot) {
        assertThat(toJava(number(fits), type)).isInstanceOfSatisfying(Number.class,
                converted -> assertThat(new BigDecimal(converted.toString())).isEqualByComparingTo(fits));
        assertThat(toJava(number(doesNot), type)).isSameAs(NONE);
    }

    @Test
    void a_number_becomes_the_nearest_float_or_double() {
        assertThat(toJava(number("0.1000000000000000000000000000000001"), "double")).isEqualTo(0.1);
        assertThat(toJava(number("16777217"), "float")).isEqualTo(16777216f);
        assertThat(toJava(number("1E-400"), "double")).isEqualTo(0.0);
    }

    @Test
    void a_number_beyond_feels_own_does_not_become_an_integer_of_a_billion_digits() {
        assertThat(toJava(number("1E+999999999"), "java.math.BigInteger")).isSameAs(NONE);
        assertThat(toJava(number("1E+999999999"), "long")).isSameAs(NONE);
    }

    @ParameterizedTest
    @CsvSource({"char,abc", "java.lang.Character,''", "char,\uD83D\uDE00", "int,1", "boolean,true", "java.math.BigDecimal,1", "java.util.List,a",
            "java.util.Map,a"})
    void a_string_converts_only_to_a_string_or_one_character(String type, String text) {
        assertThat(toJava(text, type)).isSameAs(NONE);
    }

    @Test
    void a_value_of_another_type_does_not_convert() {
        assertThat(toJava(ONE, "java.lang.String")).isSameAs(NONE);
        assertThat(toJava(ONE, "boolean")).isSameAs(NONE);
        assertThat(toJava(ONE, "char")).isSameAs(NONE);
        assertThat(toJava(ONE, "java.util.List")).isSameAs(NONE);
        assertThat(toJava(true, "int")).isSameAs(NONE);
        assertThat(toJava(List.of(ONE), "int")).isSameAs(NONE);
        assertThat(toJava(List.of(), "java.util.Map")).isSameAs(NONE);
        assertThat(toJava(Map.of(), "java.util.List")).isSameAs(NONE);
        assertThat(errors).isEmpty();
    }

    private static final List<String> PRIMITIVES = List.of("boolean", "byte", "short", "char", "int", "long", "float", "double");

    @ParameterizedTest
    @FieldSource("PRIMITIVES")
    void null_does_not_convert_to_a_primitive_type(String type) {
        assertThat(toJava(null, type)).isSameAs(NONE);
        assertThat(toJava(Arrays.asList(null, null), type + "[]")).isSameAs(NONE);
    }

    @Test
    void null_stays_null_for_any_other_type() {
        for (var type : ExternalFunctionName.TYPES) {
            if (!PRIMITIVES.contains(type)) {
                assertThat(toJava(null, type)).as(type).isNull();
                assertThat((Object[]) toJava(Collections.singletonList(null), type + "[]")).as(type).containsExactly((Object) null);
            }
            assertThat(toJava(null, type + "[]")).as(type).isNull();
        }
    }

    @Test
    void a_single_value_becomes_an_array_of_one_so_that_it_can_be_a_variable_argument() {
        assertThat((Object[]) toJava("bar", "java.lang.Object[]")).containsExactly("bar");
        assertThat((int[]) toJava(ONE, "int[]")).containsExactly(1);
        assertThat((Object[]) toJava(List.of(), "java.lang.Object[]")).isEmpty();
        assertThat((Object[]) toJava(List.of(List.of(ONE), "a"), "java.lang.Object[]")).containsExactly(List.of(ONE), "a");
    }

    @Test
    void an_array_with_an_element_that_does_not_convert_does_not_convert() {
        assertThat(toJava(List.of(ONE, "a"), "int[]")).isSameAs(NONE);
        assertThat(toJava(List.of(ONE, number("1.5")), "java.lang.Integer[]")).isSameAs(NONE);
        assertThat(toJava("a", "double[]")).isSameAs(NONE);
    }

    @Test
    void a_list_or_context_is_passed_as_a_copy_that_cannot_be_changed() {
        var inner = new ArrayList<Object>(List.of(ONE));
        var context = new LinkedHashMap<String, Object>();
        context.put("z", inner);
        context.put("a", null);

        var map = (Map<?, ?>) toJava(context, "java.util.Map");
        var list = (List<?>) toJava(inner, "java.util.List");
        inner.add("later");

        assertThat(map.keySet().stream().map(Object::toString)).containsExactly("z", "a");
        assertThat(map).asInstanceOf(MAP).containsEntry("z", List.of(ONE));
        assertThat(list).isEqualTo(List.of(ONE));
        assertThatThrownBy(map::clear).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(list::clear).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void a_number_given_to_the_evaluation_as_a_java_number_is_the_decimal_of_its_value() {
        assertThat(toJava(5L, "java.math.BigDecimal")).isEqualTo(number("5"));
        assertThat(toJava(List.of(1, 2.5), "java.util.List")).isEqualTo(List.of(ONE, number("2.5")));
        assertThat(toJava(Double.NaN, "double")).isSameAs(NONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"java.lang.Object", "java.lang.Object[]", "java.lang.String"})
    void a_range_and_a_function_do_not_convert(String type) {
        var function = FeelExpression.parse("function(x) x").evaluate(name -> null);
        var range = FeelExpression.parse("[1..2]").evaluate(name -> null);
        for (var value : List.of(function, range)) {
            assertThat(toJava(value, type)).as("%s", value).isSameAs(NONE);
            assertThat(toJava(List.of(List.of(value)), type)).as("within a list: %s", value).isSameAs(NONE);
            assertThat(toJava(Map.of("a", value), type)).as("within a context: %s", value).isSameAs(NONE);
        }
    }

    // ---- Java to FEEL -------------------------------------------------------------------------------

    static Stream<Arguments> a_result_becomes_a_feel_value() {
        return Stream.of(
                Arguments.of(null, null),
                Arguments.of("abc", "abc"),
                Arguments.of('a', "a"),
                Arguments.of(true, true),
                Arguments.of((byte) 3, number("3")),
                Arguments.of((short) 3, number("3")),
                Arguments.of(3, number("3")),
                Arguments.of(3L, number("3")),
                Arguments.of(456.78f, number("456.78")),
                Arguments.of(-0.8879689066918555, number("-0.8879689066918555")),
                Arguments.of(1e10, number("10000000000")),
                Arguments.of(BigInteger.valueOf(3), number("3")),
                Arguments.of(number("1.50"), number("1.50")),
                Arguments.of(number("1E+3"), number("1000")),
                Arguments.of(number("1." + "0".repeat(40) + "1"), number("1." + "0".repeat(33))),
                Arguments.of(BigInteger.TEN.pow(40).add(BigInteger.ONE), new BigDecimal(BigInteger.TEN.pow(40))),
                Arguments.of(Arrays.asList(1, null, 'a', List.of(2L)), Arrays.asList(ONE, null, "a", List.of(number("2")))),
                Arguments.of(Map.of("a", 1, "b", List.of()), Map.of("a", ONE, "b", List.of())));
    }

    @ParameterizedTest
    @MethodSource
    void a_result_becomes_a_feel_value(Object result, Object expected) {
        assertThat(toFeel(result)).isEqualTo(expected);
        assertThat(errors).isEmpty();
    }

    static Stream<Arguments> a_result_of_a_type_feel_does_not_have_does_not_convert() {
        return Stream.<Object>of(Double.NaN, Double.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, number("1E+6145"), number("1E+999999999"),
                number("1E-6177"), BigInteger.TEN.pow(6145), Optional.of("a"), LocalDate.EPOCH, Duration.ZERO, new int[] {1}, new Object[] {"a"},
                Set.of("a"), new AtomicInteger(1), new StringBuilder("a"), Thread.State.NEW, new Object(), Map.of(1, "a"),
                Collections.singletonMap(null, "a"))
                .map(Arguments::of);
    }

    @ParameterizedTest
    @MethodSource
    void a_result_of_a_type_feel_does_not_have_does_not_convert(Object result) {
        assertThat(toFeel(result)).isSameAs(NONE);
        assertThat(toFeel(List.of(1, result))).as("within a list").isSameAs(NONE);
        assertThat(toFeel(Map.of("a", Map.of("b", result)))).as("within a map").isSameAs(NONE);
    }

    /** A number of a class of the application's own, which FEEL would otherwise calculate with. */
    private static final class OwnDecimal extends BigDecimal {
        private static final long serialVersionUID = 1L;
        private final RuntimeException thrown;

        OwnDecimal(String text, RuntimeException thrown) {
            super(text);
            this.thrown = thrown;
        }

        @Override
        public BigDecimal add(BigDecimal augend, java.math.MathContext mc) {
            throw new IllegalStateException("secret row 42");
        }

        @Override
        public BigInteger unscaledValue() {
            if (thrown != null) {
                throw thrown;
            }
            return new OwnInteger(super.unscaledValue().toString());
        }
    }

    /** A whole number of a class of the application's own. */
    private static final class OwnInteger extends BigInteger {
        private static final long serialVersionUID = 1L;

        OwnInteger(String text) {
            super(text);
        }

        @Override
        public BigInteger multiply(BigInteger val) {
            throw new IllegalStateException("secret row 42");
        }
    }

    @Test
    void a_number_of_another_class_becomes_a_plain_one() {
        for (var text : List.of("1.50", "-7", "12345678901234567890.123456789", "1E+3")) {
            var value = toFeel(List.of(new OwnDecimal(text, null)));
            assertThat(value).isEqualTo(toFeel(List.of(number(text))));
            assertPlain(((List<?>) value).getFirst());
        }
        var digits = "1234567890123456789012345678901234";
        for (var result : List.of(new OwnInteger(digits), new BigDecimal(new OwnInteger(digits)))) {
            var value = toFeel(result);
            assertThat(value).isEqualTo(number(digits));
            assertPlain(value);
        }
    }

    private static void assertPlain(Object value) {
        assertThat(value).isExactlyInstanceOf(BigDecimal.class);
        assertThat(((BigDecimal) value).unscaledValue()).isExactlyInstanceOf(BigInteger.class);
    }

    @Test
    void what_a_number_of_another_class_throws_gives_null_as_what_a_function_throws() {
        var scope = FeelExpression.scope(List.of(), Map.of()).externalFunctions(ExternalFunctions.builder()
                .add("a.B.add(int)", a -> new OwnDecimal("1", null))
                .add("a.B.fail(int)", a -> new OwnDecimal("1", new IllegalStateException("secret row 42"))).build());
        var text = "(function(a) external {java: {class: \"a.B\", method signature: \"%s(int)\"}})(1) + 1";

        assertThat(FeelExpression.parse(text.formatted("add"), scope).evaluate(name -> null, errors::add)).isEqualTo(number("2"));
        assertThat(errors).isEmpty();
        assertThat(FeelExpression.parse(text.formatted("fail"), scope).evaluate(name -> null, errors::add)).isNull();
        assertThat(errors).first().isEqualTo("the Java function a.B.fail(int) threw java.lang.IllegalStateException");
    }

    @Test
    void a_returned_list_or_map_is_copied() {
        var list = new ArrayList<Object>(List.of("a"));
        var map = new HashMap<String, Object>(Map.of("list", list));

        var value = (Map<?, ?>) toFeel(map);
        list.clear();
        map.clear();

        assertThat(value).isEqualTo(Map.of("list", List.of("a")));
        assertThatThrownBy(value::clear).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(((List<?>) value.get("list"))::clear).isInstanceOf(UnsupportedOperationException.class);
    }

    // ---- limits -------------------------------------------------------------------------------------

    private static List<Object> nested(int levels) {
        var list = List.<Object>of();
        for (int i = 1; i < levels; i++) {
            list = List.of(list);
        }
        return list;
    }

    @Test
    void lists_within_lists_convert_to_64_levels() {
        assertThat(toFeel(nested(64))).isEqualTo(nested(64));
        assertThat(toFeel(nested(65))).isSameAs(NONE);
        assertThat(toJava(nested(64), "java.util.List")).isEqualTo(nested(64));
        assertThat(toJava(nested(65), "java.lang.Object")).isSameAs(NONE);

        var itself = new ArrayList<Object>();
        itself.add(itself);
        assertThat(toFeel(itself)).isSameAs(NONE);
        var twice = new HashMap<String, Object>();
        twice.put("a", twice);
        twice.put("b", twice);
        assertThat(toFeel(twice)).isSameAs(NONE);
    }

    private static List<Object> endless(Object element) {
        return new AbstractList<>() {
            @Override
            public Object get(int index) {
                return element;
            }

            @Override
            public int size() {
                return Integer.MAX_VALUE;
            }
        };
    }

    @Test
    void every_element_and_entry_is_a_step() {
        var values = FeelExpression.parse("for i in 1..n return i", List.of("n")).evaluate(name -> number("400000"));

        assertThat(toFeel(values)).isNotSameAs(NONE);
        assertThat(toJava(values, "int[]")).isNotSameAs(NONE);
        assertThat(toJava(values, "java.util.List")).isSameAs(NONE);
        assertThat(errors).containsExactly("the evaluation takes more than 1000000 steps");
    }

    @Test
    void a_list_that_never_ends_stops_at_the_limit_of_steps() {
        assertThat(toFeel(endless(1))).isSameAs(NONE);
        assertThat(errors).containsExactly("the evaluation takes more than 1000000 steps");
    }

    @Test
    void the_strings_characters_and_keys_a_function_returns_count_against_the_limit_of_characters() {
        var million = "x".repeat(1_000_000);
        // what is passed to a function is not copied, and does not count
        assertThat(toJava(endless(million).subList(0, 100), "java.util.List")).isNotSameAs(NONE);

        assertThat(toFeel(List.of(million, Map.of(million, million)))).isNotSameAs(NONE);
        assertThat(toFeel(endless(million).subList(0, 6))).isNotSameAs(NONE);
        assertThat(toFeel(endless('x').subList(0, 400_000))).isNotSameAs(NONE);
        assertThat(toFeel(Map.of(million, 1))).isSameAs(NONE);
        assertThat(env.stopped()).isTrue();
        assertThat(errors).containsExactly("the strings + makes would hold more than 10000000 characters");
    }

    @Test
    void the_elements_of_an_array_are_counted_before_it_is_made() {
        var read = new AtomicInteger();
        var strings = new AbstractList<Object>() {
            @Override
            public Object get(int index) {
                read.incrementAndGet();
                return "x";
            }

            @Override
            public int size() {
                return 300_000;
            }
        };
        // the first element does not convert, and each call costs what the whole list does
        for (int i = 0; i < 3; i++) {
            assertThat(toJava(strings, "long[]")).isSameAs(NONE);
        }
        assertThat(errors).isEmpty();
        assertThat(read).hasValue(3);

        assertThat(toJava(strings, "long[]")).isSameAs(NONE);
        assertThat(read).as("the evaluation has stopped").hasValue(3);
        assertThat(errors).containsExactly("the evaluation takes more than 1000000 steps");
    }

    @Test
    void no_array_is_made_for_a_list_beyond_the_limit_of_steps() {
        // an array of 2147483647 elements would not fit in the memory
        assertThat(toJava(endless(ONE), "long[]")).isSameAs(NONE);
        assertThat(errors).containsExactly("the evaluation takes more than 1000000 steps");
    }

    @Test
    void what_a_returned_list_throws_is_left_to_the_caller() {
        var failing = new AbstractList<Object>() {
            @Override
            public Object get(int index) {
                throw new IllegalStateException("row 42");
            }

            @Override
            public int size() {
                return 1;
            }
        };
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> toFeel(failing));
    }
}
