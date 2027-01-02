/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import javax.xml.datatype.Duration;
import javax.xml.datatype.XMLGregorianCalendar;

import org.jspecify.annotations.Nullable;

/**
 * Converts FEEL's values to the arguments of a Java function, and its result to a FEEL value, as the documentation of
 * {@link ExternalFunctions} has it. A value converts exactly, but for a number to the nearest {@code float} or
 * {@code double}, or not at all ({@link #NOT_CONVERTED}), a list, a context or an array with all it holds: no element of
 * it becomes null, which neither side could tell from a null that was there. A number is never cut, and no object of
 * another class, a subclass of {@code BigDecimal} included, reaches FEEL. Lists and contexts are copied, each way, so that
 * neither side sees what the other does to them later; each element, entry and array element is a step of the evaluation,
 * those of an array counted before it is made, and the characters of the strings that a function returns count against its
 * limit.
 * {@link ExternalTemporals} converts dates, times and durations.
 */
final class ExternalValues {

    /**
     * What {@link #toJava} and {@link #toFeel} give for a value that does not convert, or once the evaluation has gone
     * beyond its limits, for which it has then reported an error ({@link Env#stopped}).
     */
    static final Object NOT_CONVERTED = new Object();

    /** How deep lists and contexts may be within one another, which also stops a list that contains itself. */
    private static final int MAX_LEVELS = 64;

    private static final String CALENDAR = "javax.xml.datatype.XMLGregorianCalendar";
    private static final String DURATION = "javax.xml.datatype.Duration";

    private ExternalValues() {
    }

    // ---- FEEL to Java -------------------------------------------------------------------------------

    /**
     * The argument for a parameter: null only for a null value and a parameter that is not of a primitive type.
     *
     * @param type the parameter's type, as {@link ExternalFunctionName#parameterTypes} has it
     */
    static @Nullable Object toJava(@Nullable Object value, String type, Env env) {
        if (!type.endsWith(ExternalFunctionName.ARRAY)) {
            return element(value, type, env);
        }
        if (value == null) {
            return null;
        }
        // one value as the array of it: the one variable argument of a call
        var values = value instanceof List<?> list ? list : List.of(value);
        var elementType = type.substring(0, type.length() - ExternalFunctionName.ARRAY.length());
        int size = values.size();
        // counted whole before the array is made: one whose first element does not convert would else cost a single step
        if (!env.step(size)) {
            return NOT_CONVERTED;
        }
        var array = array(elementType, size);
        var elements = values.iterator();
        for (int i = 0; i < size; i++) {
            var converted = element(elements.next(), elementType, env);
            if (converted == NOT_CONVERTED) {
                return NOT_CONVERTED;
            }
            set(array, i, converted);
        }
        return array;
    }

    /** A value as one of a type that is not an array. */
    private static @Nullable Object element(@Nullable Object given, String type, Env env) {
        var value = FeelNumbers.normalise(given);
        if (value == null) {
            return ExternalFunctionName.isPrimitive(type) ? NOT_CONVERTED : null;
        }
        return switch (type) {
            case "boolean", "java.lang.Boolean" -> value instanceof Boolean ? value : NOT_CONVERTED;
            case "byte", "java.lang.Byte" -> exact(value, BigDecimal::byteValueExact);
            case "short", "java.lang.Short" -> exact(value, BigDecimal::shortValueExact);
            case "int", "java.lang.Integer" -> exact(value, BigDecimal::intValueExact);
            case "long", "java.lang.Long" -> exact(value, BigDecimal::longValueExact);
            case "float", "java.lang.Float" -> toFloat(value);
            case "double", "java.lang.Double" -> toDouble(value);
            case "char", "java.lang.Character" -> value instanceof String text && text.length() == 1 ? (Object) text.charAt(0) : NOT_CONVERTED;
            case "java.lang.String" -> value instanceof String ? value : NOT_CONVERTED;
            case "java.math.BigDecimal" -> value instanceof BigDecimal ? value : NOT_CONVERTED;
            // a caller's own number may be 1E+999999999, whose digits would fill the memory
            case "java.math.BigInteger" -> value instanceof BigDecimal number && FeelNumbers.isDecimal128(number)
                    ? exact(number, BigDecimal::toBigIntegerExact) : NOT_CONVERTED;
            case CALENDAR -> ExternalTemporals.toJava(value) instanceof XMLGregorianCalendar calendar ? calendar : NOT_CONVERTED;
            case DURATION -> ExternalTemporals.toJava(value) instanceof Duration duration ? duration : NOT_CONVERTED;
            case "java.util.List" -> value instanceof List ? copy(value, ExternalValues::argument, env, 1) : NOT_CONVERTED;
            case "java.util.Map" -> value instanceof Map ? copy(value, ExternalValues::argument, env, 1) : NOT_CONVERTED;
            default -> copy(value, ExternalValues::argument, env, 1); // java.lang.Object: of the type the value has
        };
    }

    private static Object toFloat(Object value) {
        return value instanceof BigDecimal number && Float.isFinite(number.floatValue()) ? number.floatValue() : NOT_CONVERTED;
    }

    private static Object toDouble(Object value) {
        return value instanceof BigDecimal number && Double.isFinite(number.doubleValue()) ? number.doubleValue() : NOT_CONVERTED;
    }

    /** A whole number in the range of the type that the conversion gives. */
    private static Object exact(Object value, Function<BigDecimal, Object> conversion) {
        try {
            return value instanceof BigDecimal number ? conversion.apply(number) : NOT_CONVERTED;
        } catch (ArithmeticException e) {
            return NOT_CONVERTED;
        }
    }

    /** A value that is no list and no context, as it is in a list, in a map or for a parameter of the type Object. */
    private static Object argument(Object given) {
        var value = Objects.requireNonNull(FeelNumbers.normalise(given));
        return value instanceof BigDecimal || value instanceof String || value instanceof Boolean ? value
                : ExternalTemporals.toJava(value);
    }

    /** An array of exactly that type, made without reflection. */
    private static Object array(String type, int size) {
        return switch (type) {
            case "boolean" -> new boolean[size];
            case "byte" -> new byte[size];
            case "short" -> new short[size];
            case "char" -> new char[size];
            case "int" -> new int[size];
            case "long" -> new long[size];
            case "float" -> new float[size];
            case "double" -> new double[size];
            case "java.lang.Boolean" -> new Boolean[size];
            case "java.lang.Byte" -> new Byte[size];
            case "java.lang.Short" -> new Short[size];
            case "java.lang.Character" -> new Character[size];
            case "java.lang.Integer" -> new Integer[size];
            case "java.lang.Long" -> new Long[size];
            case "java.lang.Float" -> new Float[size];
            case "java.lang.Double" -> new Double[size];
            case "java.lang.String" -> new String[size];
            case "java.math.BigDecimal" -> new BigDecimal[size];
            case "java.math.BigInteger" -> new BigInteger[size];
            case CALENDAR -> new XMLGregorianCalendar[size];
            case DURATION -> new Duration[size];
            case "java.util.List" -> new List<?>[size];
            case "java.util.Map" -> new Map<?, ?>[size];
            default -> new Object[size];
        };
    }

    private static void set(Object array, int i, @Nullable Object value) {
        switch (array) {
            case @Nullable Object[] objects -> objects[i] = value;
            case boolean[] booleans when value instanceof Boolean element -> booleans[i] = element;
            case byte[] bytes when value instanceof Byte element -> bytes[i] = element;
            case short[] shorts when value instanceof Short element -> shorts[i] = element;
            case char[] chars when value instanceof Character element -> chars[i] = element;
            case int[] ints when value instanceof Integer element -> ints[i] = element;
            case long[] longs when value instanceof Long element -> longs[i] = element;
            case float[] floats when value instanceof Float element -> floats[i] = element;
            case double[] doubles when value instanceof Double element -> doubles[i] = element;
            default -> throw new IllegalStateException("an element of another type than its array");
        }
    }

    // ---- Java to FEEL -------------------------------------------------------------------------------

    /** The FEEL value of a function's result. It may throw what a list or map of the application's own throws. */
    static @Nullable Object toFeel(@Nullable Object result, Env env) {
        return copy(result, value -> result(value, env), env, 1);
    }

    /** A result, or a part of one, that is no list and no map. */
    private static Object result(Object value, Env env) {
        return switch (value) {
            case String text -> env.characters(text.length()) ? text : NOT_CONVERTED;
            case Character character -> env.characters(1) ? character.toString() : NOT_CONVERTED;
            case Boolean bool -> bool;
            case Byte number -> number(number);
            case Short number -> number(number);
            case Integer number -> number(number);
            case Long number -> number(number);
            case Float number -> number(number);
            case Double number -> number(number);
            case BigInteger number -> number(plain(number));
            case BigDecimal number -> number(plain(number));
            case XMLGregorianCalendar calendar -> ExternalTemporals.toFeel(calendar);
            case Duration duration -> ExternalTemporals.toFeel(duration);
            default -> NOT_CONVERTED;
        };
    }

    /**
     * The number as an object of the JDK's class itself: one of a subclass, which the application may write, would have
     * FEEL's arithmetic run that class's code outside the call. Reading it here runs it within.
     */
    static BigDecimal plain(BigDecimal number) {
        var unscaled = number.unscaledValue();
        return number.getClass() == BigDecimal.class && unscaled.getClass() == BigInteger.class ? number
                : new BigDecimal(plain(unscaled), number.scale());
    }

    static BigInteger plain(BigInteger number) {
        return number.getClass() == BigInteger.class ? number : new BigInteger(number.toByteArray());
    }

    private static Object number(Number number) {
        var decimal = FeelNumbers.decimal(number);
        return decimal == null || !FeelNumbers.isDecimal128(decimal) ? NOT_CONVERTED : FeelNumbers.plain(decimal);
    }

    // ---- lists and contexts -------------------------------------------------------------------------

    /**
     * A value whose lists and maps, at any level, are unmodifiable copies.
     *
     * @param simple converts a value that is neither null, a list nor a map, and a map's key
     * @param level  how many lists and maps it would be within, itself included
     */
    private static @Nullable Object copy(@Nullable Object value, UnaryOperator<Object> simple, Env env, int level) {
        return switch (value) {
            case null -> null;
            case List<?> list -> level > MAX_LEVELS ? NOT_CONVERTED : list(list, simple, env, level);
            case Map<?, ?> map -> level > MAX_LEVELS ? NOT_CONVERTED : map(map, simple, env, level);
            default -> simple.apply(value);
        };
    }

    private static Object list(List<?> list, UnaryOperator<Object> simple, Env env, int level) {
        var copy = new ArrayList<@Nullable Object>();
        for (var element : list) {
            var converted = env.step() ? copy(element, simple, env, level + 1) : NOT_CONVERTED;
            if (converted == NOT_CONVERTED) {
                return NOT_CONVERTED;
            }
            copy.add(converted);
        }
        return Collections.unmodifiableList(copy);
    }

    private static Object map(Map<?, ?> map, UnaryOperator<Object> simple, Env env, int level) {
        var copy = new LinkedHashMap<String, @Nullable Object>();
        for (var entry : map.entrySet()) {
            if (!env.step() || !(entry.getKey() instanceof String key) || simple.apply(key) == NOT_CONVERTED) {
                return NOT_CONVERTED;
            }
            var converted = copy(entry.getValue(), simple, env, level + 1);
            if (converted == NOT_CONVERTED) {
                return NOT_CONVERTED;
            }
            copy.put(key, converted);
        }
        return Collections.unmodifiableMap(copy);
    }
}
