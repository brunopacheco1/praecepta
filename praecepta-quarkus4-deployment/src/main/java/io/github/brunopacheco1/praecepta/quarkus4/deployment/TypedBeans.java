/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.smallrye.common.annotation.Identifier;
import jakarta.enterprise.inject.Default;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.ClassType;
import org.jboss.jandex.DotName;
import org.jboss.jandex.ParameterizedType;
import org.jboss.jandex.Type;

/**
 * The beans of the typed decisions the build plugins compiled (#191): of each, the decision, and a decision table's
 * engine, typed as their Java types are, generics included, and qualified by the decision's name as the map engines
 * are. Each also keeps {@code @Default}, which another qualifier would take away, so that it is injected by its type
 * alone: no other bean has it, as the map engines share theirs.
 */
final class TypedBeans {

    private TypedBeans() {
    }

    /** A synthetic singleton of this class and generic type, qualified by the decision's name; its value still to set. */
    static SyntheticBeanBuildItem.ExtendedBeanConfigurator bean(Class<?> beanClass, java.lang.reflect.Type type, String name) {
        return SyntheticBeanBuildItem.create(beanClass)
                .addType(jandex(type))
                .addQualifier(AnnotationInstance.builder(Identifier.class).value(name).build())
                .addQualifier(AnnotationInstance.builder(Named.class).value(name).build())
                .addQualifier(Default.class)
                .scope(Singleton.class)
                .unremovable();
    }

    /** A Java type as Jandex's, its type arguments included. */
    static Type jandex(java.lang.reflect.Type type) {
        return switch (type) {
            case Class<?> plain -> ClassType.create(DotName.createSimple(plain));
            case java.lang.reflect.ParameterizedType parameterized -> ParameterizedType.create(
                    DotName.createSimple((Class<?>) parameterized.getRawType()),
                    Arrays.stream(parameterized.getActualTypeArguments()).map(TypedBeans::jandex).toArray(Type[]::new), null);
            default -> throw new IllegalArgumentException("A typed decision's type is a class or a parameterized type, not " + type);
        };
    }

    /**
     * The class path resources the generated classes read their DMN from, for a native image: every DMN file in the
     * packages of the classes that declare the typed decisions.
     */
    static List<String> resourceGlobs(List<TypedDecision<?, ?>> typed) {
        var globs = new TreeSet<String>();
        for (var decision : typed) {
            var declaring = decision.getClass().getEnclosingClass() != null ? decision.getClass().getEnclosingClass() : decision.getClass();
            var packageName = declaring.getPackageName();
            globs.add(packageName.isEmpty() ? "*.dmn" : packageName.replace('.', '/') + "/*.dmn");
        }
        return List.copyOf(globs);
    }
}
