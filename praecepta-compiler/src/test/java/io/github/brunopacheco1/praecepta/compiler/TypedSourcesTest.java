/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The expressions of generated types, and the services file of the typed decisions (#191). */
class TypedSourcesTest {

    @Test
    void a_type_with_arguments_is_given_as_nested_parameterized_types() {
        Assertions.assertThat(TypedSources.typeExpression("java.math.BigDecimal")).isEqualTo("java.math.BigDecimal.class");
        Assertions.assertThat(TypedSources.typeExpression("java.util.List<CreditModel.Loan>"))
                .isEqualTo("parameterized(java.util.List.class, CreditModel.Loan.class)");
        Assertions.assertThat(TypedSources.typeExpression("java.util.Map<String, java.util.List<java.util.Optional<A>>>"))
                .isEqualTo("parameterized(java.util.Map.class, String.class, parameterized(java.util.List.class, "
                        + "parameterized(java.util.Optional.class, A.class)))");
    }

    @Test
    void the_services_file_lists_the_providers_and_keeps_those_of_another_execution_whose_source_remains(@TempDir Path root)
            throws IOException {
        var sources = root.resolve("java");
        var resources = root.resolve("resources");
        var file = resources.resolve(TypedDecisionsServices.PATH);
        Files.createDirectories(file.getParent());
        // another execution's providers: one whose source is still there, one whose source is gone
        Files.writeString(file, "# a comment\ncom.acme.KeptDecisions\ncom.acme.GoneDecisions\n\n", StandardCharsets.UTF_8);
        Files.createDirectories(sources.resolve("com/acme"));
        Files.writeString(sources.resolve("com/acme/KeptDecisions.java"), "", StandardCharsets.UTF_8);

        var written = TypedDecisionsServices.write(resources, sources, List.of(compiled("com.acme", "Discount"), compiled("", "Fees")));

        Assertions.assertThat(written).isEqualTo(file);
        Assertions.assertThat(Files.readAllLines(file)).containsExactly("com.acme.KeptDecisions", "com.acme.DiscountDecisions", "FeesDecisions");
    }

    @Test
    void a_first_execution_writes_its_providers_alone(@TempDir Path root) throws IOException {
        var file = TypedDecisionsServices.write(root.resolve("resources"), root.resolve("java"), List.of(compiled("com.acme", "Discount")));
        Assertions.assertThat(Files.readString(file)).isEqualTo("com.acme.DiscountDecisions\n");
    }

    private static CompiledTable compiled(String packageName, String className) {
        return new CompiledTable(null, packageName, className, new io.github.brunopacheco1.praecepta.engine.ValidationReport(List.of()), "",
                Map.of());
    }
}
