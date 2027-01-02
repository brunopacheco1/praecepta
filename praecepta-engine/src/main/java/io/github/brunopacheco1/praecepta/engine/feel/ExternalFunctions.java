/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * The list of Java functions an application lets its models call (DMN 1.5, 10.3.2.13.3), each with the code that calls
 * it.
 *
 * <p><b>Only the functions on the list can run.</b> An empty list allows none. There is no wildcard: each entry names
 * one method with its parameter types, as in {@code java.lang.Math.max(double,double)} ({@link ExternalFunctionName}
 * has the grammar). Nothing else adds a function: none is looked for on the class path.
 *
 * <p>No class or method is ever found by a name a model gives. The application, or the class a build plugin generates
 * from its list, writes each call in Java, and the text in a model is only compared with the entries:
 * <pre>{@code
 * var functions = ExternalFunctions.builder()
 *         .add("java.lang.Math.max(double,double)", a -> Math.max((double) a[0], (double) a[1]))
 *         .build();
 * }</pre>
 *
 * <p><b>Arguments.</b> Each converts to the type of its parameter:
 * <ul>
 * <li>a number to {@code BigDecimal} as it is; to {@code byte}, {@code short}, {@code int}, {@code long} and
 * {@code BigInteger} only if it is whole and in the type's range; to {@code float} and {@code double} as the nearest one,
 * unless that is infinite;</li>
 * <li>a string to {@code String}, and one of a single {@code char} to {@code char}; a boolean to {@code boolean};</li>
 * <li>a date, a time and a date and time to {@code javax.xml.datatype.XMLGregorianCalendar}, and both durations to
 * {@code javax.xml.datatype.Duration} (DMN 1.5, Table 47), field for field, if the class has the value: a calendar has no
 * time in a zone whose offset changes, no offset with seconds or beyond 14 hours, and no year 0. A date and time in a named
 * zone has the offset of that moment. Each call gets objects of its own;</li>
 * <li>a list to {@code List} and a context to {@code Map}, as an unmodifiable copy whose numbers are
 * {@code BigDecimal};</li>
 * <li>any of these to {@code Object}, as the type it has;</li>
 * <li>a list to an array, each element as above, and a single value to an array of one, so that it may be a variable
 * argument;</li>
 * <li>null to null, but not for a primitive type.</li>
 * </ul>
 * In the place of an argument that does not convert, null is passed, with an error that names the function and the
 * parameter (DMN 1.5, 10.3.2.13.3): the whole of it where it is a list, a context or an array that holds one value that
 * does not. A parameter of a primitive type has no null, so the function is not called and the invocation is null, with an
 * error. So a function may get null for any other parameter, whatever the model's author meant to pass, and should throw an
 * exception rather than take it for a harmless value. Ranges and functions do not convert.
 *
 * <p><b>Results.</b> A {@code String} or {@code Character} becomes a string, a {@code Boolean} a boolean, a number of the
 * types above a number of 34 digits, a calendar the date, the time or the date and time of its fields, a
 * {@code javax.xml.datatype.Duration} of years and months or of days to seconds a duration, a {@code List} a list, a
 * {@code Map} whose keys are strings a context, and null is null. Any other result, or one that holds another, gives null
 * with an error: an array, a {@code NaN}, an {@code Optional}, a date of {@code java.time}, a calendar of a year alone, a
 * date with an offset, or a second with more than 9 decimals. Lists and maps convert to 64 levels, one within the other.
 *
 * <p><b>Errors and limits.</b> An exception the function throws gives null with an error, as do a {@link LinkageError} and
 * a {@link StackOverflowError}. Any other {@link Error} reaches the caller of the evaluation. What the function returns,
 * and an evaluation that it starts on the same thread, count against the limits of the evaluation that calls it. Where such
 * an evaluation goes beyond them, or has a null because a regular expression or another listed function overflowed the
 * thread's stack, which it shares too, the function's result is not used, as it may rest on a null that only the limit
 * gave: the invocation is null, with an error that names the function. A function that evaluates rules itself should check
 * their errors, and not keep a result that came with any: a null from rules that failed is no answer.
 *
 * <p>A function runs with the application's permissions, and the model chooses its arguments. So list functions written
 * for decisions, which are fast, thread-safe and without side effects, rather than general tools.
 *
 * <p>Immutable and thread-safe, as far as the calls are.
 */
public final class ExternalFunctions {

    /** Calls one Java function. */
    @FunctionalInterface
    public interface Call {
        /**
         * Calls the function. A list or map it returns is copied before the call ends. An exception it throws gives null
         * with an error, as for a function of FEEL that fails. So do a {@link LinkageError}, as where the class called is
         * not there, and a {@link StackOverflowError}, which a model can cause by what it passes to a function that
         * recurses. Any other {@link Error}, such as an {@link OutOfMemoryError} or an {@link AssertionError}, reaches the
         * caller of the evaluation.
         *
         * @param arguments one for each parameter of the entry, converted to its type; null, for a parameter that is not of
         *                  a primitive type, where the model passes null or a value that does not convert
         * @return the function's result
         */
        @SuppressWarnings("java:S112") // as Callable: the application's functions throw exceptions of any class
        @Nullable Object invoke(@Nullable Object[] arguments) throws Exception;
    }

    /** A function on the list. */
    record Listed(ExternalFunctionName name, Call call) {
    }

    /** What a model writes to name a function. */
    private record Key(String className, String methodSignature) {
    }

    private final Map<ExternalFunctionName, Call> calls;
    private final Map<Key, Listed> byModelText = new HashMap<>();
    private final Set<String> names;

    private ExternalFunctions(Map<ExternalFunctionName, Call> calls) {
        this.calls = new LinkedHashMap<>(calls);
        var entries = new LinkedHashSet<String>();
        this.calls.forEach((name, call) -> {
            entries.add(name.toString());
            name.spellings().forEach(signature -> byModelText.put(new Key(name.className(), signature), new Listed(name, call)));
        });
        this.names = Collections.unmodifiableSet(entries);
    }

    /** Starts a list, empty until functions are added. */
    public static Builder builder() {
        return new Builder();
    }

    /** The entries of the list as {@link ExternalFunctionName#toString()} writes them, in the order they were added. */
    public Set<String> names() {
        return names;
    }

    /**
     * A shorter list: these functions alone, for instance those of a setting, or fewer for the models of one tenant than
     * for the application's own. An empty collection gives the empty list, which allows no function.
     *
     * @param functions entries, as {@link ExternalFunctionName#parseAll} reads them
     * @throws IllegalArgumentException if an entry does not follow the grammar, or is not on this list
     */
    public ExternalFunctions only(Collection<String> functions) {
        var some = new LinkedHashMap<ExternalFunctionName, Call>();
        var missing = new LinkedHashSet<String>();
        for (var name : ExternalFunctionName.parseAll(functions)) {
            var call = calls.get(name);
            if (call == null) {
                missing.add(name.toString());
            } else {
                some.put(name, call);
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("Not among the Java functions provided (%s): %s"
                    .formatted(names.isEmpty() ? "none" : String.join(", ", names), String.join(", ", missing)));
        }
        return new ExternalFunctions(some);
    }

    /**
     * The function a model names, or null if it is not on the list: the one place where a model's text is looked up. It is
     * compared as it is with the usual spellings of each entry ({@link ExternalFunctionName#spellings}), not read.
     */
    @Nullable Listed find(String className, String methodSignature) {
        return byModelText.get(new Key(className, methodSignature));
    }

    /** Collects the functions of a list. */
    public static final class Builder {

        private final Map<ExternalFunctionName, Call> calls = new LinkedHashMap<>();

        private Builder() {
        }

        /**
         * Adds one function to the list.
         *
         * @param function the entry, as in {@code java.lang.Math.max(double,double)}
         * @param call     the code that calls that function
         * @throws IllegalArgumentException if the entry does not follow the grammar of {@link ExternalFunctionName}, or was
         *                                  added before
         */
        public Builder add(String function, Call call) {
            var name = ExternalFunctionName.parse(function);
            if (calls.putIfAbsent(name, Objects.requireNonNull(call, "call")) != null) {
                throw new IllegalArgumentException("The Java function %s is added twice".formatted(name));
            }
            return this;
        }

        /**
         * Adds the functions of another list, such as that of another module. An entry added before stays as it is, so two
         * modules may both list {@code java.lang.Math.max(double,double)}.
         */
        public Builder addAll(ExternalFunctions other) {
            other.calls.forEach(calls::putIfAbsent);
            return this;
        }

        /** The list of the functions added so far. */
        public ExternalFunctions build() {
            return new ExternalFunctions(calls);
        }
    }
}
