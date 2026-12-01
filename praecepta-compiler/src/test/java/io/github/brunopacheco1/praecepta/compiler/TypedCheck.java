/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.assertj.core.api.Assertions;

/**
 * A generated typed decision, checked through reflection, as the generated classes load with an engine of their own
 * class loader (#191).
 *
 * @param decision the {@code TypedDecision} a generated provider lists
 * @param owner    the generated class whose {@code decision()} it is
 */
record TypedCheck(Object decision, Class<?> owner) {

    /** The decisions the provider class lists, in its order. */
    static List<TypedCheck> provided(ClassLoader loader, String providerClass) throws ReflectiveOperationException {
        var provider = loader.loadClass(providerClass).getConstructor().newInstance();
        var checks = new ArrayList<TypedCheck>();
        for (var decision : (List<?>) provider.getClass().getMethod("decisions").invoke(provider)) {
            checks.add(new TypedCheck(decision, decision.getClass().getEnclosingClass()));
        }
        return checks;
    }

    String name() {
        return (String) call("name");
    }

    Optional<?> engineType() {
        return (Optional<?>) call("engineType");
    }

    /**
     * Its types are those of the generated class's methods, generics included: {@code outputType()} what
     * {@code evaluate} returns, {@code type()} what {@code decision()} returns, {@code engineType()} what
     * {@code engine()} returns; and {@code decision()} gives this very decision.
     */
    @SuppressWarnings("unchecked")
    void typesMatchEvaluate() throws ReflectiveOperationException {
        var input = (Class<?>) call("inputType");
        Assertions.assertThat((Type) call("outputType")).as(name()).isEqualTo(owner.getMethod("evaluate", input).getGenericReturnType());
        Assertions.assertThat((Type) call("type")).as(name()).isEqualTo(owner.getMethod("decision").getGenericReturnType());
        Assertions.assertThat(owner.getMethod("decision").invoke(null)).isSameAs(decision);
        if (engineType().isPresent()) {
            Assertions.assertThat((Optional<Object>) engineType()).as(name()).contains(owner.getMethod("engine").getGenericReturnType());
            Assertions.assertThat((Optional<Object>) call("engine")).containsSame(owner.getMethod("engine").invoke(null));
        }
        Assertions.assertThat(call("validationReport")).isEqualTo(owner.getMethod("validationReport").invoke(null));
    }

    /** Evaluates it on an input record made of these components. */
    Object evaluate(ClassLoader loader, String inputRecord, Object... components) throws ReflectiveOperationException {
        var input = loader.loadClass(inputRecord).getDeclaredConstructors()[0].newInstance(components);
        var evaluate = decision.getClass().getMethod("evaluate", Object.class);
        evaluate.setAccessible(true);
        return evaluate.invoke(decision, input);
    }

    private Object call(String method) {
        try {
            var found = decision.getClass().getMethod(method);
            found.setAccessible(true);
            return found.invoke(decision);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
