/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import io.quarkus.test.QuarkusDevModeTest;
import io.quarkus.test.common.http.TestHTTPResource;
import org.assertj.core.api.Assertions;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** In dev mode, a change to the class of a listed Java function, or to the list, takes effect as a change to a table does. */
class JavaFunctionsDevModeTest {

    private static final String FUNCTION = "io.github.brunopacheco1.praecepta.quarkus4.deployment.Tariff.discount(int)";
    private static final String SETTING = "quarkus.praecepta.external-functions=";

    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot(app -> app
                    .addClasses(DiscountRoute.class, Tariff.class)
                    .addAsResource("tables/discount.dmn", "rules/discount.dmn")
                    .addAsResource("tables/tariff.dmn", "rules/tariff.dmn")
                    .addAsResource(new StringAsset("quarkus.http.port=0\n" + SETTING + FUNCTION + "\n"), "application.properties"));

    @TestHTTPResource
    URL root;

    @Test
    void a_changed_function_or_list_is_reloaded() throws Exception {
        Assertions.assertThat(get()).isEqualTo("[10]");

        TEST.modifySourceFile(Tariff.class, java -> java.replace("amount / 10", "amount / 4"));
        Assertions.assertThat(get()).isEqualTo("[25]");

        // a function that is no longer there breaks the build, which shows why, and the application comes back once it is
        TEST.modifySourceFile(Tariff.class, java -> java.replace("int discount(int amount)", "int discount(long amount)")
                .replace("return amount", "return (int) amount"));
        Assertions.assertThat(get()).contains("cannot be called: the class has no such method, but discount(long)");
        TEST.modifySourceFile(Tariff.class, java -> java.replace("long amount", "int amount"));
        Assertions.assertThat(get()).isEqualTo("[25]");

        TEST.modifyResourceFile("application.properties", properties -> properties.replace(SETTING + FUNCTION, SETTING));
        Assertions.assertThat(get()).contains("To let models call a Java function, add it to quarkus.praecepta.external-functions.");
        TEST.modifyResourceFile("application.properties", properties -> properties.replace(SETTING, SETTING + FUNCTION));
        Assertions.assertThat(get()).isEqualTo("[25]");
    }

    private String get() throws IOException, InterruptedException {
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(URI.create(root.toString()).resolve("/decisions/discount?Amount=100"))
                    .timeout(Duration.ofMinutes(1)).build();
            return client.send(request, HttpResponse.BodyHandlers.ofString()).body();
        }
    }
}
