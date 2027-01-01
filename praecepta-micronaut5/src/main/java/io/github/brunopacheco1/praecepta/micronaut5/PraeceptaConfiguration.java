/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.micronaut5;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.github.brunopacheco1.praecepta.integration.TableLocations;
import io.micronaut.context.annotation.ConfigurationProperties;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.util.StringUtils;
import io.micronaut.core.util.Toggleable;

/**
 * The {@code praecepta.*} settings, with the keys and defaults every Praecepta framework integration uses:
 *
 * <ul>
 * <li>{@code praecepta.enabled}: {@code false} turns the integration off (no beans, no endpoint);</li>
 * <li>{@code praecepta.locations}: the DMN files to load, as a comma-separated list or a list of location
 * patterns ({@link TableLocations#DEFAULT} when not set);</li>
 * <li>{@code praecepta.fail-on}: the validation severity that fails startup, {@code ERROR},
 * {@code WARNING} or {@code NONE};</li>
 * <li>{@code praecepta.external-functions}: the Java functions that models may call, as a comma-separated list or a list,
 * such as {@code java.lang.Math.max(double,double)}.</li>
 * </ul>
 *
 * Bound by Micronaut's compile-time introspection, without reflection.
 */
@ConfigurationProperties(PraeceptaConfiguration.PREFIX)
@Requires(property = PraeceptaConfiguration.ENABLED, notEquals = StringUtils.FALSE)
public class PraeceptaConfiguration implements Toggleable {

    /** The prefix of every setting. */
    public static final String PREFIX = "praecepta";

    /** The setting that turns the integration off when {@code false}. */
    public static final String ENABLED = PREFIX + ".enabled";

    private boolean active = true;
    private List<String> locations;
    private String failOn = "ERROR";
    private List<String> externalFunctions;

    /** Whether the integration is on ({@code praecepta.enabled}, default {@code true}). */
    @Override
    public boolean isEnabled() {
        return active;
    }

    public void setEnabled(boolean enabled) {
        this.active = enabled;
    }

    /**
     * The location patterns of the DMN files to load ({@code praecepta.locations}), or null when not set,
     * which means {@link TableLocations#DEFAULT}. When set, a pattern that finds no file fails startup.
     */
    public List<String> getLocations() {
        return locations;
    }

    public void setLocations(List<String> locations) {
        this.locations = locations == null ? null : List.copyOf(locations);
    }

    /**
     * The validation severity that fails startup ({@code praecepta.fail-on}): {@code ERROR} (the default),
     * {@code WARNING} or {@code NONE}, in any case.
     */
    public String getFailOn() {
        return failOn;
    }

    public void setFailOn(String failOn) {
        this.failOn = failOn;
    }

    /**
     * The Java functions that models may call ({@code praecepta.external-functions}), each of which the application's bean of
     * type {@link io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions} must provide. It is written whole: entries by
     * index, as {@code praecepta.external-functions[0]}, stop the startup. The entries may be split at
     * the commas between an entry's parameters. An empty list allows none. Null when not set: a model that defines a Java
     * function is then not evaluated.
     */
    @Nullable
    public List<String> getExternalFunctions() {
        return externalFunctions;
    }

    /** Nullable for a key without a value, as a YAML file has one whose entries were all removed: Micronaut would not start. */
    public void setExternalFunctions(@Nullable List<String> externalFunctions) {
        // not List.copyOf: a list set by index has null for an index that is left out
        this.externalFunctions = externalFunctions == null ? null : Collections.unmodifiableList(new ArrayList<>(externalFunctions));
    }
}
