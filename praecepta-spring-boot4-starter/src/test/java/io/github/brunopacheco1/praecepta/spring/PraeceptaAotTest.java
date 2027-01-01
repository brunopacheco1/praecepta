/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.spring;

import java.util.Map;

import jakarta.inject.Named;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.core.test.tools.CompileWithForkedClassLoader;
import org.springframework.aot.test.generate.TestGenerationContext;
import org.springframework.beans.factory.annotation.BeanFactoryAnnotationUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.aot.ApplicationContextAotGenerator;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.ResolvableType;
import org.springframework.core.test.tools.TestCompiler;
import org.springframework.mock.env.MockEnvironment;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;

/**
 * Spring AOT, which a native image and the JVM's AOT mode need: the auto-configuration is processed ahead of time,
 * the generated code is compiled, and an application started from it has the same beans.
 */
@CompileWithForkedClassLoader
class PraeceptaAotTest {

    @Test
    void the_beans_are_generated_ahead_of_time_and_load_the_tables_when_the_application_starts() {
        var generationContext = new TestGenerationContext();
        var initializer = new ApplicationContextAotGenerator().processAheadOfTime(context(new MockEnvironment()), generationContext);
        generationContext.writeGeneratedContent();

        TestCompiler.forSystem().with(generationContext).compile(compiled -> {
            var application = start(compiled.getInstance(ApplicationContextInitializer.class, initializer.toString()), new MockEnvironment());
            var decisions = application.getBean(PraeceptaAutoConfiguration.DECISIONS_BEAN, Decisions.class);
            Assertions.assertThat(decisions.names()).containsExactly("Carrier", "Discount", "Fee");
            Assertions.assertThat(application.getBeanNamesForType(DecisionsRegistrar.ENGINE_TYPE))
                    .containsExactlyInAnyOrder("praecepta.Carrier", "praecepta.Discount", "praecepta.Fee");
            var carrier = BeanFactoryAnnotationUtils.qualifiedBeanOfType(application.getBeanFactory(), PraeceptaEngine.class, "Carrier");
            Assertions.assertThat(carrier).isSameAs(decisions.engine("Carrier"));
            @SuppressWarnings("unchecked")
            PraeceptaEngine<Map<String, String>, Map<String, String>> engine = carrier;
            Assertions.assertThat(engine.evaluate(Map.of("weight", "30"))).containsExactly(Map.of("Carrier", "freight"));
            Assertions.assertThat(application.getBeanFactory().getBeanDefinition("praecepta.Fee").isLazyInit()).isFalse();
            // the typed decisions the build plugins compiled, by their generic types and qualified by their names (#191)
            var zone = application.getBeanProvider(ResolvableType.forType(ZoneDecisions.ZONE.type())).getObject();
            Assertions.assertThat(zone).isSameAs(ZoneDecisions.ZONE);
            Assertions.assertThat(BeanFactoryAnnotationUtils.qualifiedBeanOfType(application.getBeanFactory(), TypedDecision.class, "Limit"))
                    .isSameAs(ZoneDecisions.LIMIT);
            Assertions.assertThat(application.getBeanProvider(ResolvableType.forType(ZoneDecisions.ZONE.engineType().orElseThrow())).getObject())
                    .isSameAs(ZoneDecisions.ENGINE);
            application.close();

            // the tables are read again when the application starts, with its settings then
            var broken = new MockEnvironment().withProperty("praecepta.fail-on", "sometimes");
            Assertions.assertThatThrownBy(() -> start(compiled.getInstance(ApplicationContextInitializer.class, initializer.toString()), broken))
                    .hasRootCauseInstanceOf(DecisionsException.class)
                    .rootCause().hasMessageContaining("praecepta.fail-on must be ERROR, WARNING or NONE, not sometimes");
        });
    }

    @Test
    void engines_processed_ahead_of_time_are_injected_with_qualifier_and_with_named() {
        var generationContext = new TestGenerationContext();
        var context = context(new MockEnvironment());
        context.registerBean(Shipping.class);
        var initializer = new ApplicationContextAotGenerator().processAheadOfTime(context, generationContext);
        generationContext.writeGeneratedContent();

        TestCompiler.forSystem().with(generationContext).compile(compiled -> {
            var application = start(compiled.getInstance(ApplicationContextInitializer.class, initializer.toString()), new MockEnvironment());
            var decisions = application.getBean(PraeceptaAutoConfiguration.DECISIONS_BEAN, Decisions.class);
            var shipping = application.getBean(Shipping.class);
            Assertions.assertThat(shipping.carrier).isSameAs(decisions.engine("Carrier"));
            Assertions.assertThat(shipping.fee).isSameAs(decisions.engine("Fee"));
            var definition = (AbstractBeanDefinition) application.getBeanFactory().getBeanDefinition("praecepta.Discount");
            var qualifiers = DecisionsRegistrar.QUALIFIER_TYPES.stream().map(type -> definition.getQualifier(type).getAttribute("value")).toList();
            Assertions.assertThat(qualifiers).containsOnly("Discount");
            application.close();
        });
    }

    /** An application bean injecting engines the two ways the starter supports. */
    static class Shipping {

        final PraeceptaEngine<Map<String, String>, Map<String, String>> carrier;
        final PraeceptaEngine<Map<String, String>, Map<String, String>> fee;

        Shipping(@Named("Carrier") PraeceptaEngine<Map<String, String>, Map<String, String>> carrier,
                @Qualifier("Fee") PraeceptaEngine<Map<String, String>, Map<String, String>> fee) {
            this.carrier = carrier;
            this.fee = fee;
        }
    }

    /**
     * A decision found when the application was processed ahead of time but not when it starts, its file gone or the
     * locations set otherwise, stops the startup with a message that says so, rather than an engine bean of null.
     */
    @Test
    void a_decision_found_ahead_of_time_but_not_when_the_application_starts_stops_it() {
        var generationContext = new TestGenerationContext();
        var initializer = new ApplicationContextAotGenerator().processAheadOfTime(context(new MockEnvironment()), generationContext);
        generationContext.writeGeneratedContent();

        TestCompiler.forSystem().with(generationContext).compile(compiled -> {
            var fewer = new MockEnvironment().withProperty("praecepta.locations", "classpath:rules/discount.dmn");
            var aotInitializer = compiled.getInstance(ApplicationContextInitializer.class, initializer.toString());
            Assertions.assertThatThrownBy(() -> start(aotInitializer, fewer))
                    .rootCause().isInstanceOf(IllegalStateException.class)
                    .hasMessage("Decision 'Carrier' was found when the application was processed ahead of time, but not when it started; "
                            + "there are [Discount]");
        });
    }

    /** An application whose bean counts the calls of its function. */
    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(PraeceptaAutoConfiguration.class)
    static class WithFunctions {

        static int calls;

        @Bean
        static ExternalFunctions externalFunctions() {
            return ExternalFunctions.builder().add(PraeceptaFunctions.MAX, arguments -> {
                calls++;
                return Math.max((double) arguments[0], (double) arguments[1]);
            }).build();
        }
    }

    private static MockEnvironment withFunctions(String list) {
        return new MockEnvironment().withProperty("praecepta.locations", "classpath:java-functions/*.dmn")
                .withProperty("praecepta.external-functions", list);
    }

    /**
     * The Java functions that models may call (#250): the models are checked when the application is processed ahead of time,
     * which calls no function, and the setting and the bean are read again when it starts.
     */
    @Test
    void the_java_functions_of_the_application_s_bean_are_called_in_an_application_processed_ahead_of_time() {
        var generationContext = new TestGenerationContext();
        var context = context(withFunctions(PraeceptaFunctions.MAX), WithFunctions.class);
        var initializer = new ApplicationContextAotGenerator().processAheadOfTime(context, generationContext);
        generationContext.writeGeneratedContent();
        Assertions.assertThat(WithFunctions.calls).isZero();

        TestCompiler.forSystem().with(generationContext).compile(compiled -> {
            var application = start(compiled.getInstance(ApplicationContextInitializer.class, initializer.toString()),
                    withFunctions(PraeceptaFunctions.MAX));
            Assertions.assertThat(application.getBean(Decisions.class).evaluate("Total", Map.of("Amount", "42")))
                    .containsExactly(Map.of("Total", "42"));
            application.close();

            Assertions.assertThatThrownBy(() -> start(compiled.getInstance(ApplicationContextInitializer.class, initializer.toString()),
                    withFunctions(PraeceptaFunctions.MIN)))
                    .rootCause().isInstanceOf(DecisionsException.class)
                    .hasMessageContaining("praecepta.external-functions lists what the application's ExternalFunctions bean does not provide: "
                            + PraeceptaFunctions.MIN);
            Assertions.assertThatThrownBy(() -> start(compiled.getInstance(ApplicationContextInitializer.class, initializer.toString()),
                    withFunctions("")))
                    .rootCause().isInstanceOf(DecisionsException.class).hasMessageContaining("which the application has not registered");
        });
    }

    /** A model that calls an unlisted function fails the build, as any error of a table does. */
    @Test
    void an_unlisted_java_function_stops_the_processing_ahead_of_time() {
        var context = context(withFunctions(""));
        var generationContext = new TestGenerationContext();
        Assertions.assertThatThrownBy(() -> new ApplicationContextAotGenerator().processAheadOfTime(context, generationContext))
                .isInstanceOf(DecisionsException.class).hasMessageContaining("which the application has not registered");
    }

    private static GenericApplicationContext context(MockEnvironment environment) {
        return context(environment, PraeceptaAutoConfiguration.class);
    }

    private static GenericApplicationContext context(MockEnvironment environment, Class<?> configuration) {
        var context = new GenericApplicationContext();
        context.setEnvironment(environment);
        AnnotationConfigUtils.registerAnnotationConfigProcessors(context);
        context.registerBean(configuration);
        return context;
    }

    @SuppressWarnings("unchecked")
    private static GenericApplicationContext start(ApplicationContextInitializer<?> initializer, MockEnvironment environment) {
        var application = new GenericApplicationContext();
        application.setEnvironment(environment);
        ((ApplicationContextInitializer<GenericApplicationContext>) initializer).initialize(application);
        application.refresh();
        return application;
    }
}
