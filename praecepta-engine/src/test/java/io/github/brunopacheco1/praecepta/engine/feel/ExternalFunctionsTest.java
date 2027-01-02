/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions.Call;

class ExternalFunctionsTest {

    private static final String MAX = "java.lang.Math.max(double,double)";
    private static final String FORMAT = "java.lang.String.format(java.lang.String,java.lang.Object[])";

    private static final Call FIRST = arguments -> "first";
    private static final Call SECOND = arguments -> "second";

    private static final ExternalFunctions FUNCTIONS = ExternalFunctions.builder()
            .add(MAX, a -> Math.max((double) a[0], (double) a[1]))
            .add(FORMAT, a -> String.format((String) a[0], (Object[]) a[1]))
            .build();

    private static Object call(ExternalFunctions functions, String className, String signature, Object... arguments) throws Exception {
        return Objects.requireNonNull(functions.find(className, signature)).call().invoke(arguments);
    }

    // ---- what a model names -------------------------------------------------------------------------

    @Test
    void a_model_reaches_the_call_that_was_added_for_the_function() throws Exception {
        assertThat(call(FUNCTIONS, "java.lang.Math", "max(double,double)", 1.0, 2.0)).isEqualTo(2.0);
        assertThat(call(FUNCTIONS, "java.lang.String", "format(java.lang.String, java.lang.Object[])", "%s!", new Object[] {"a"})).isEqualTo("a!");
        assertThat(FUNCTIONS.find("java.lang.Math", "max(double,double)")).extracting(ExternalFunctions.Listed::name).hasToString(MAX);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "format(java.lang.String,java.lang.Object[])", "format(java.lang.String, java.lang.Object[])",
            "format(java.lang.String,[Ljava.lang.Object;)", "format(java.lang.String, [Ljava.lang.Object;)"})
    void a_model_may_use_the_usual_spellings_of_a_signature(String signature) {
        assertThat(FUNCTIONS.find("java.lang.String", signature)).isNotNull();
    }

    @Test
    void an_array_of_a_primitive_type_has_its_usual_spellings_too() {
        var functions = ExternalFunctions.builder().add("a.B.sum(double[])", FIRST).add("a.B.join(char[],long)", FIRST).build();

        assertThat(functions.find("a.B", "sum(double[])")).isNotNull();
        assertThat(functions.find("a.B", "sum([D)")).isNotNull();
        assertThat(functions.find("a.B", "join([C, long)")).isNotNull();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
            // the model's text is compared as it is
            "java.lang.Math|max(double,  double)", "java.lang.Math| max(double,double)", "java.lang.Math|max(double,double) ",
            "java.lang.Math|max( double,double)", "java.lang.Math|max (double,double)", "java.lang.Math|max(double ,double)",
            " java.lang.Math|max(double,double)", "java.lang.math|max(double,double)", "java.lang.Math|MAX(double,double)",
            "java/lang/Math|max(double,double)", "Math|max(double,double)", "java.lang|Math.max(double,double)", "|java.lang.Math.max(double,double)",
            "java.lang.Math|max", "java.lang.Math|max()", "java.lang.Math|", "java.lang.Math|*", "java.lang.Math|max(*)",
            // the other methods of a listed class
            "java.lang.Math|max(int,int)", "java.lang.Math|max(double)", "java.lang.Math|min(double,double)", "java.lang.Runtime|getRuntime()"})
    void a_model_reaches_nothing_else(String className, String signature) {
        assertThat(FUNCTIONS.find(className == null ? "" : className, signature == null ? "" : signature)).isNull();
    }

    @Test
    void a_spelling_mixed_within_one_signature_is_another_text() {
        var functions = ExternalFunctions.builder().add("a.B.c(int[],int[],int)", FIRST).build();

        assertThat(functions.find("a.B", "c(int[],int[],int)")).isNotNull();
        assertThat(functions.find("a.B", "c(int[],[I,int)")).isNull();
        assertThat(functions.find("a.B", "c(int[], int[],int)")).isNull();
    }

    // ---- the list -----------------------------------------------------------------------------------

    @Test
    void the_empty_list_allows_no_function() {
        var none = ExternalFunctions.builder().build();

        assertThat(none.names()).isEmpty();
        assertThat(none.find("java.lang.Math", "max(double,double)")).isNull();
    }

    @Test
    void the_names_are_canonical_and_in_the_order_added() {
        var functions = ExternalFunctions.builder().add("b.B.b( [I )", FIRST).add("a.A.a(int, int)", FIRST).build();

        assertThat(functions.names()).containsExactly("b.B.b(int[])", "a.A.a(int,int)");
        var names = functions.names();
        assertThatThrownBy(() -> names.add("a.A.b()")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void an_entry_outside_the_grammar_is_not_added() {
        var builder = ExternalFunctions.builder();
        for (var wildcard : List.of("java.lang.Math.*", "java.lang.*", "*", "java.lang.Math.max(*)")) {
            assertThatIllegalArgumentException().isThrownBy(() -> builder.add(wildcard, FIRST)).withMessageContaining("is not a Java function");
        }
        assertThatNullPointerException().isThrownBy(() -> builder.add(MAX, null)).withMessage("call");
        assertThat(builder.build().names()).isEmpty();
    }

    @Test
    void a_function_is_not_added_twice_in_another_spelling_either() {
        var builder = ExternalFunctions.builder().add(MAX, FIRST).add(FORMAT, FIRST);

        assertThatIllegalArgumentException().isThrownBy(() -> builder.add("java.lang.Math.max(double, double)", SECOND))
                .withMessage("The Java function java.lang.Math.max(double,double) is added twice");
        assertThatIllegalArgumentException().isThrownBy(() -> builder.add("java.lang.String.format(java.lang.String,[Ljava.lang.Object;)", SECOND));
    }

    @Test
    void a_list_does_not_change_when_its_builder_goes_on() {
        var builder = ExternalFunctions.builder().add(MAX, FIRST);
        var before = builder.build();
        builder.add(FORMAT, FIRST);

        assertThat(before.names()).containsExactly(MAX);
        assertThat(before.find("java.lang.String", "format(java.lang.String,java.lang.Object[])")).isNull();
    }

    @Test
    void the_lists_of_two_modules_become_one_and_an_entry_added_before_stays() throws Exception {
        var pricing = ExternalFunctions.builder().add("a.B.c()", FIRST).add("a.B.d()", FIRST).build();
        var fraud = ExternalFunctions.builder().add("a.B.e()", SECOND).add("a.B.c()", SECOND).build();

        var both = ExternalFunctions.builder().addAll(pricing).addAll(fraud).build();

        assertThat(both.names()).containsExactly("a.B.c()", "a.B.d()", "a.B.e()");
        assertThat(call(both, "a.B", "c()")).isEqualTo("first");
        assertThat(call(both, "a.B", "e()")).isEqualTo("second");
        assertThat(pricing.names()).containsExactly("a.B.c()", "a.B.d()");
    }

    // ---- a shorter list -----------------------------------------------------------------------------

    @Test
    void only_keeps_the_functions_named_and_nothing_else() {
        var one = FUNCTIONS.only(List.of("java.lang.Math.max(double", "double)"));

        assertThat(one.names()).containsExactly(MAX);
        assertThat(one.find("java.lang.Math", "max(double,double)")).isNotNull();
        assertThat(one.find("java.lang.String", "format(java.lang.String,java.lang.Object[])")).isNull();
        assertThat(FUNCTIONS.only(List.of()).names()).isEmpty();
        assertThat(FUNCTIONS.names()).containsExactly(MAX, FORMAT);
    }

    @Test
    void only_fails_for_a_function_that_is_not_on_the_list() {
        assertThatIllegalArgumentException().isThrownBy(() -> FUNCTIONS.only(List.of(MAX, "a.B.c()", "java.lang.Math.max(int,int)")))
                .withMessage("Not among the Java functions provided (%s, %s): a.B.c(), java.lang.Math.max(int,int)".formatted(MAX, FORMAT));
        assertThatIllegalArgumentException().isThrownBy(() -> ExternalFunctions.builder().build().only(List.of(MAX)))
                .withMessage("Not among the Java functions provided (none): " + MAX);
        assertThatIllegalArgumentException().isThrownBy(() -> FUNCTIONS.only(List.of("java.lang.Math.*")))
                .withMessageContaining("is not a Java function");
    }
}
