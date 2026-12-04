/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

/**
 * A decision a build plugin compiled into typed classes: its name, the Java types it takes and gives, and how to
 * evaluate it. The Maven and Gradle plugins generate one for each decision they compile ({@code Discount.decision()})
 * and list them through {@link TypedDecisions}, where the Spring Boot, Micronaut and Quarkus integrations find them and
 * make each a bean qualified by its name, beside the engines of the DMN files they load. An application has no need to
 * write one.
 *
 * <p>Its Java types are given as {@link Type}s, type arguments included, so that a framework can register it, and a
 * table's engine, under their full generic types: {@code TypedDecision<DiscountInput, Optional<DiscountOutput>>} and
 * {@code PraeceptaEngine<DiscountInput, DiscountOutput>}.
 *
 * @param <I> the input record
 * @param <O> what {@link #evaluate} returns: of a decision table, an {@code Optional} or a {@code List} of its output
 *            record, as the generated class's {@code evaluate} does; of a decision of a graph, its value, which may be
 *            null (a nullable type: FEEL's null)
 */
public abstract class TypedDecision<I, O extends @Nullable Object> {

    private final String name;
    private final Class<I> inputType;

    /**
     * @param name      the decision's name, which qualifies its beans
     * @param inputType the input record
     */
    protected TypedDecision(String name, Class<I> inputType) {
        this.name = Objects.requireNonNull(name, "name");
        this.inputType = Objects.requireNonNull(inputType, "inputType");
    }

    /** The decision's name: its DMN name, or the table's name for a spreadsheet. */
    public final String name() {
        return name;
    }

    /** The input record. */
    public final Class<I> inputType() {
        return inputType;
    }

    /** The type {@link #evaluate} returns, type arguments included: {@code Optional<DiscountOutput>}, {@code BigDecimal}. */
    public abstract Type outputType();

    /** This decision's own type, {@code TypedDecision<I, O>}, under which a framework registers it. */
    public final Type type() {
        return parameterized(TypedDecision.class, inputType, outputType());
    }

    /**
     * Evaluates the decision, as the generated class's {@code evaluate} does.
     *
     * @throws io.github.brunopacheco1.praecepta.engine.exceptions.HitPolicyViolationException if a hit policy is
     *                                                                                         violated
     * @throws io.github.brunopacheco1.praecepta.engine.exceptions.InvalidInputException       if a value is outside
     *                                                                                         its column's value list
     */
    public abstract O evaluate(I input);

    /** The findings of the build-time analysis of the decision's table; empty for other logic. */
    public abstract ValidationReport validationReport();

    /** The engine of a decision table, as {@code Discount.engine()} gives it; empty for a decision of a graph. */
    public Optional<PraeceptaEngine<I, ?>> engine() {
        return Optional.empty();
    }

    /** The type of {@link #engine()}, {@code PraeceptaEngine<I, R>} with {@code R} the output record; empty without one. */
    public Optional<Type> engineType() {
        return Optional.empty();
    }

    /**
     * A parameterized type, as the generated subclasses describe their types with: {@code parameterized(Optional.class,
     * DiscountOutput.class)} is {@code Optional<DiscountOutput>}. It equals the JDK's own for the same type.
     */
    protected static Type parameterized(Class<?> raw, Type... arguments) {
        if (raw.getTypeParameters().length != arguments.length) {
            throw new IllegalArgumentException("%s takes %d type arguments, not %d".formatted(raw.getName(),
                    raw.getTypeParameters().length, arguments.length));
        }
        return new Parameterized(raw, arguments.clone());
    }

    @Override
    public String toString() {
        return "TypedDecision[" + name + ", " + type().getTypeName() + "]";
    }

    /** A parameterized type, equal to the JDK's for the same raw type and arguments (its owner is the raw type's). */
    private record Parameterized(Class<?> raw, Type[] arguments) implements ParameterizedType {

        @Override
        public Type[] getActualTypeArguments() {
            return arguments.clone();
        }

        @Override
        public Type getRawType() {
            return raw;
        }

        @Override
        public Type getOwnerType() {
            return raw.getDeclaringClass();
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof ParameterizedType type && raw.equals(type.getRawType())
                    && Objects.equals(getOwnerType(), type.getOwnerType()) && Arrays.equals(arguments, type.getActualTypeArguments());
        }

        @Override
        public int hashCode() {
            // as the JDK's ParameterizedTypeImpl, so that the two hash alike
            return Arrays.hashCode(arguments) ^ Objects.hashCode(getOwnerType()) ^ raw.hashCode();
        }

        @Override
        public String toString() {
            return getTypeName();
        }

        @Override
        public String getTypeName() {
            return raw.getTypeName() + Arrays.stream(arguments).map(Type::getTypeName).collect(Collectors.joining(", ", "<", ">"));
        }
    }
}
