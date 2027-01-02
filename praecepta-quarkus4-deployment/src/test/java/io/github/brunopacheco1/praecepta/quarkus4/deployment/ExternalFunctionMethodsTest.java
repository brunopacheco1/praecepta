/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.nio.file.Path;
import java.util.List;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctionName;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.quarkus.gizmo2.desc.InterfaceMethodDesc;
import io.quarkus.gizmo2.desc.MethodDesc;
import io.quarkus.paths.PathTree;

/** The methods of the Java functions listed, found in class files: {@link Fraud} has some that are functions, and some that are not. */
class ExternalFunctionMethodsTest {

    private static final String FRAUD = Fraud.class.getName();

    private final ExternalFunctionMethods methods = new ExternalFunctionMethods(
            List.of(PathTree.ofDirectoryOrArchive(Path.of("target/test-classes"))));

    private MethodDesc find(String function) {
        return methods.find(List.of(ExternalFunctionName.parse(function))).getFirst().method();
    }

    private static String shown(MethodDesc method) {
        return method.owner().descriptorString() + method.name() + method.type().descriptorString();
    }

    @Test
    void a_public_static_method_of_the_jdk_or_the_application_is_found_by_its_exact_types() {
        Assertions.assertThat(shown(find("java.lang.Math.max(double,double)"))).isEqualTo("Ljava/lang/Math;max(DD)D");
        Assertions.assertThat(shown(find("java.lang.String.format(java.lang.String,java.lang.Object[])")))
                .isEqualTo("Ljava/lang/String;format(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;");
        Assertions.assertThat(shown(find(FRAUD + ".score(java.lang.String,int)")))
                .endsWith("/Fraud;score(Ljava/lang/String;I)Ljava/math/BigDecimal;");
    }

    /** As javac writes a call: it names the class listed, and not the one that declares the method, which may not be public. */
    @Test
    void an_inherited_method_is_called_through_the_class_listed() {
        Assertions.assertThat(shown(find(FRAUD + "$Rules.score(java.math.BigDecimal)"))).endsWith("/Fraud$Rules;score(Ljava/math/BigDecimal;)I");
    }

    @Test
    void a_static_method_of_an_interface_is_called_as_one() {
        Assertions.assertThat(find(FRAUD + "$Limits.limit(double)")).isInstanceOf(InterfaceMethodDesc.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            a.B.c()                                          | NOTHING has the class a.B
            java.lang.Maths.max(double,double)               | NOTHING has the class java.lang.Maths
            java.lang.Math.maximum(double,double)            | the class has no such method
            java.lang.Math.abs(java.lang.Double)             | the class has no such method, but abs(double), abs(float), abs(int), abs(long)
            jdk.internal.misc.VM.maxDirectMemory()           | the JDK keeps the package jdk.internal.misc to itself (module java.base)
            sun.nio.ch.DirectBuffer.address()                | the JDK keeps the package sun.nio.ch to itself (module java.base)
            java.lang.Math.toString()                        | the method is not public and static
            java.lang.System.gc()                            | the method gives no result
            FRAUD.score(java.lang.String)                    | the method is not public and static
            FRAUD.score(int)                                 | the method is not public and static
            FRAUD.score(long)                                | the method gives no result
            FRAUD$Inherited.score(java.math.BigDecimal)      | the class FRAUD$Inherited is not public
            FRAUD$Inherited$Hidden.score()                   | the class FRAUD$Inherited is not public
            FRAUD$Limits.toString()                          | the class has no such method
            """)
    void any_other_entry_is_a_problem_that_says_why(String entry, String why) {
        var function = entry.replace("FRAUD", FRAUD);
        var reason = why.replace("FRAUD", FRAUD).replace("NOTHING", "neither the application, its dependencies at run time nor the JDK");
        Assertions.assertThatThrownBy(() -> find(function)).isInstanceOfSatisfying(DecisionsException.class, e -> Assertions.assertThat(e.problems())
                .singleElement().asString().isEqualTo("quarkus.praecepta.external-functions: '%s' cannot be called: %s", function, reason));
    }

    @Test
    void every_problem_is_listed_and_no_class_is_loaded() {
        var functions = ExternalFunctionName.parseAll(List.of("a.B.c()", "java.lang.Math.max(double,double)", FRAUD + "Trap.spring(int)", "a.C.d()"));
        Assertions.assertThatThrownBy(() -> methods.find(functions)).isInstanceOfSatisfying(DecisionsException.class,
                e -> Assertions.assertThat(e.problems()).hasSize(2));
        Assertions.assertThat(System.getProperty("praecepta.trap")).isNull();
    }
}
