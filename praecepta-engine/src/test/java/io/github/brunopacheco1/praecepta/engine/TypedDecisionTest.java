/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The typed decisions the build plugins generate, and how the framework integrations find them (#191). */
class TypedDecisionTest {

    record Order(String country) {
    }

    record Zone(String name) {
    }

    /** As a plugin generates it for a table: its types, its engine and its engine's type. */
    static final class ZoneDecision extends TypedDecision<Order, Optional<Zone>> {

        ZoneDecision(String name) {
            super(name, Order.class);
        }

        @Override
        public Type outputType() {
            return parameterized(Optional.class, Zone.class);
        }

        @Override
        public Optional<Zone> evaluate(Order input) {
            return "PT".equals(input.country()) ? Optional.of(new Zone("EU")) : Optional.empty();
        }

        @Override
        public ValidationReport validationReport() {
            return new ValidationReport(List.of());
        }
    }

    /** As a plugin generates it for a decision of a graph: its value's type, nested generics included. */
    static final class LimitsDecision extends TypedDecision<Order, List<Map<String, BigDecimal>>> {

        LimitsDecision() {
            super("Limits", Order.class);
        }

        @Override
        public Type outputType() {
            return parameterized(List.class, parameterized(Map.class, String.class, BigDecimal.class));
        }

        @Override
        public List<Map<String, BigDecimal>> evaluate(Order input) {
            return List.of();
        }

        @Override
        public ValidationReport validationReport() {
            return new ValidationReport(List.of());
        }
    }

    public static final class Provider implements TypedDecisions {
        @Override
        public List<TypedDecision<?, ?>> decisions() {
            return List.of(new ZoneDecision("Zone"), new LimitsDecision());
        }
    }

    public static final class Duplicate implements TypedDecisions {
        @Override
        public List<TypedDecision<?, ?>> decisions() {
            return List.of(new ZoneDecision("Zone"));
        }
    }

    // fields whose generic types the JDK gives, to compare with
    Optional<Zone> optionalZone;
    List<Map<String, BigDecimal>> limits;
    TypedDecision<Order, Optional<Zone>> zoneDecision;

    @Test
    void a_typed_decision_gives_its_types_as_the_jdk_gives_them() throws ReflectiveOperationException {
        var zone = new ZoneDecision("Zone");
        var limit = new LimitsDecision();

        assertThat(zone.outputType()).isEqualTo(field("optionalZone")).hasSameHashCodeAs(field("optionalZone"));
        assertThat(field("optionalZone")).isEqualTo(zone.outputType());
        assertThat(limit.outputType()).isEqualTo(field("limits")).hasSameHashCodeAs(field("limits"));
        assertThat(zone.type()).isEqualTo(field("zoneDecision"));
        assertThat(zone.type().getTypeName()).isEqualTo(field("zoneDecision").getTypeName());
        assertThat(zone).hasToString("TypedDecision[Zone, " + field("zoneDecision").getTypeName() + "]");
        assertThat(zone.engine()).isEmpty();
        assertThat(zone.engineType()).isEmpty();
        assertThat(zone.evaluate(new Order("PT"))).contains(new Zone("EU"));
    }

    @Test
    void a_parameterized_type_takes_as_many_arguments_as_its_class_declares() {
        assertThatThrownBy(() -> TypedDecision.parameterized(Optional.class, String.class, String.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("java.util.Optional takes 1 type arguments, not 2");
    }

    /**
     * The providers' decisions, in their order. (Found through {@code META-INF/services} on the class path, where the
     * plugins' providers are, as the framework modules' tests show; this module's tests run on the module path, where
     * a services file does not name a named module's classes.)
     */
    @Test
    void the_typed_decisions_of_the_providers_are_collected_in_their_order(@TempDir Path root) throws IOException {
        assertThat(Collected.of(List.of(new Provider()))).extracting(TypedDecision::name).containsExactly("Zone", "Limits");
        try (var loader = services(root, "")) {
            assertThat(TypedDecisions.load(loader)).isEmpty();
        }
    }

    /** A framework may have no class loader to give (Spring's {@code ResourceLoader#getClassLoader} may be null). */
    @Test
    void without_a_class_loader_the_system_one_is_searched() {
        assertThat(TypedDecisions.load(null)).isEqualTo(TypedDecisions.load(ClassLoader.getSystemClassLoader()));
    }

    @Test
    void two_typed_decisions_of_one_name_are_refused() {
        var providers = List.of(new Provider(), new Duplicate());
        assertThatThrownBy(() -> Collected.of(providers)).isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("Two typed decisions have the same name: 'Zone' (" + Order.class.getName() + " and "
                        + Order.class.getName() + ")");
    }

    @Test
    void a_provider_that_is_gone_says_to_rebuild(@TempDir Path root) throws IOException {
        try (var loader = services(root, "com.acme.GoneDecisions")) {
            assertThatThrownBy(() -> TypedDecisions.load(loader)).isInstanceOf(IllegalStateException.class)
                    .hasMessageStartingWith("Cannot load the typed decisions the build plugins generated: ")
                    .hasMessageEndingWith("; rebuild the project from clean");
        }
    }

    private Type field(String name) throws ReflectiveOperationException {
        return TypedDecisionTest.class.getDeclaredField(name).getGenericType();
    }

    /** A class loader whose one services file for {@link TypedDecisions} lists these providers. */
    private static URLClassLoader services(Path root, String providers) throws IOException {
        var file = root.resolve("META-INF/services/" + TypedDecisions.class.getName());
        Files.createDirectories(file.getParent());
        Files.writeString(file, providers, StandardCharsets.UTF_8);
        return new URLClassLoader(new URL[] {root.toUri().toURL()}, TypedDecisionTest.class.getClassLoader()) {
            @Override
            public java.util.Enumeration<URL> getResources(String name) throws IOException {
                // the services file of this loader alone, not those the parent's class path may hold
                return findResources(name);
            }
        };
    }
}
