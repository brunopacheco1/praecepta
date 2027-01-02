/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.spring;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import io.github.brunopacheco1.praecepta.integration.TableLocations;

/**
 * The settings under {@code praecepta}, the same keys, defaults and values as in every Praecepta framework
 * integration.
 *
 * <pre>
 * praecepta.locations=classpath*:rules/**&#47;*.dmn,file:/etc/acme/rules/*.dmn
 * praecepta.fail-on=WARNING
 * praecepta.external-functions=java.lang.Math.max(double,double)
 * </pre>
 */
@ConfigurationProperties(PraeceptaProperties.PREFIX)
public class PraeceptaProperties {

    /** The prefix of every key. */
    public static final String PREFIX = "praecepta";

    /** Whether to load the decision tables and register their beans and the Actuator endpoint. */
    private boolean enabled = true;

    /**
     * The DMN files to load, as location patterns. "classpath:" and "classpath*:" both search every class path
     * root, "file:" searches the file system; "*" matches within a path segment and "**" across segments.
     * A pattern set here that finds no file stops startup.
     */
    private List<String> locations = List.of(TableLocations.DEFAULT);

    /**
     * The validation severity that stops startup: ERROR, WARNING or NONE, in any case. Tables that cannot be
     * read or built stop it whatever this says.
     */
    private String failOn = "ERROR";

    /**
     * The Java functions that models may call, each with its parameter types, such as
     * "java.lang.Math.max(double,double)". The application's bean of type ExternalFunctions must provide each of them.
     * Empty allows none. When not set, a model that defines a Java function is not evaluated.
     */
    private List<String> externalFunctions;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public List<String> getLocations() {
        return locations;
    }

    public void setLocations(List<String> locations) {
        this.locations = locations == null ? List.of() : List.copyOf(locations);
    }

    public String getFailOn() {
        return failOn;
    }

    public void setFailOn(String failOn) {
        this.failOn = failOn;
    }

    /** The entries of the list, which may be split at the commas between an entry's parameters; null when not set. */
    public List<String> getExternalFunctions() {
        return externalFunctions;
    }

    public void setExternalFunctions(List<String> externalFunctions) {
        this.externalFunctions = externalFunctions == null ? null : List.copyOf(externalFunctions);
    }
}
