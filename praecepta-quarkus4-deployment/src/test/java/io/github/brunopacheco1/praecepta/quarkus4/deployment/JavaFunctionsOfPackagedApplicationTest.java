/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import io.quarkus.bootstrap.app.QuarkusBootstrap;
import io.quarkus.bootstrap.app.QuarkusBootstrap.Mode;
import org.assertj.core.api.Assertions;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.exporter.ZipExporter;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An application that Quarkus is given as a jar, as its Maven plugin does where the project was packaged before and the pom has no
 * {@code generate-code} goal, or the plugin no {@code extensions}: the list in that jar is the application's own (#250).
 */
class JavaFunctionsOfPackagedApplicationTest {

    private static final Logger LOG = Logger.getLogger(PraeceptaProcessor.class.getName());

    private final List<String> logged = new CopyOnWriteArrayList<>();
    private final Handler handler = new Handler() {
        @Override
        public void publish(LogRecord line) {
            logged.add(line.getMessage());
        }

        @Override
        public void flush() {
            // nothing is kept back
        }

        @Override
        public void close() {
            // nothing is open
        }
    };

    @BeforeEach
    void listen() {
        LOG.addHandler(handler);
    }

    @AfterEach
    void stop_listening() {
        LOG.removeHandler(handler);
    }

    @Test
    void the_list_in_the_application_s_jar_is_its_own(@TempDir Path directory) throws Exception {
        var jar = directory.resolve("app.jar");
        ShrinkWrap.create(JavaArchive.class).addClass(Fraud.class).addAsResource("tables/quote.dmn", "rules/quote.dmn")
                .addAsResource(new StringAsset("quarkus.praecepta.external-functions=java.lang.Math.max(double,double)"), "application.properties")
                .as(ZipExporter.class).exportTo(jar.toFile());
        var testClasses = Path.of(getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
        try (var application = QuarkusBootstrap.builder().setApplicationRoot(jar).setMode(Mode.PROD).setLocalProjectDiscovery(true)
                .setIsolateDeployment(true).addExcludedPath(testClasses).setProjectRoot(testClasses).setTargetDirectory(directory).setBaseName("app")
                .build().bootstrap()) {
            Assertions.assertThat(application.createAugmentor().createProductionApplication().getJar().getPath()).exists();
        }
        Assertions.assertThat(logged).contains("Models may call the Java functions of quarkus.praecepta.external-functions: "
                + "java.lang.Math.max(double,double) (set in jar:" + jar.toRealPath().toUri() + "!/application.properties)");
    }
}
