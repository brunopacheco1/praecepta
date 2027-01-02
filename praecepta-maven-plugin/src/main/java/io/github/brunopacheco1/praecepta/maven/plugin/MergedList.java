/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.maven.plugin;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.maven.model.ConfigurationContainer;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.Profile;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

/**
 * An {@code <externalFunctions>} that allows more than it says. Maven merges the configurations of a parent pom, a profile
 * and an execution element by element: an empty list, or an empty entry, takes over what it was to replace, and entries
 * under another element name are added to the others.
 */
final class MergedList {

    private static final String SETTING = "externalFunctions";

    private MergedList() {
    }

    /**
     * What is wrong if the list that Maven gives an execution is longer than the one in the place nearest to it: in the
     * project's own pom, then in each parent's, and there in an active profile first. Nothing if that place asks for the
     * others' entries too.
     */
    static Optional<String> problem(MavenProject project, String execution, List<String> merged) {
        for (var pom = project; pom != null; pom = pom.getParent()) {
            var nearest = nearest(pom, execution);
            if (nearest.isPresent()) {
                var owner = pom == project ? "The pom" : "The pom of " + pom.getId();
                return nearest.flatMap(list -> problem(list, merged)).map(problem -> owner + problem);
            }
        }
        return Optional.empty();
    }

    private static Optional<Xpp3Dom> nearest(MavenProject pom, String execution) {
        var model = pom.getOriginalModel();
        if (model == null) {
            return Optional.empty();
        }
        // in Maven 4 a project's active profiles are also those of its parents
        var active = pom.getActiveProfiles().stream().map(Profile::getId).collect(Collectors.toSet());
        var builds = Stream.concat(model.getProfiles().stream().filter(profile -> active.contains(profile.getId())).map(Profile::getBuild),
                Stream.of(model).map(Model::getBuild));
        return builds.filter(Objects::nonNull).flatMap(build -> Stream.concat(build.getPlugins().stream(),
                        build.getPluginManagement() == null ? Stream.empty() : build.getPluginManagement().getPlugins().stream()))
                .filter(plugin -> plugin.getKey().equals(CheckFunctionsMojo.PLUGIN))
                .flatMap(plugin -> places(plugin, execution))
                .map(place -> place.getConfiguration() instanceof Xpp3Dom configuration ? configuration.getChild(SETTING) : null)
                .filter(Objects::nonNull).findFirst();
    }

    private static Stream<ConfigurationContainer> places(Plugin plugin, String execution) {
        return Stream.concat(plugin.getExecutions().stream().filter(own -> execution.equals(own.getId())), Stream.of(plugin));
    }

    private static Optional<String> problem(Xpp3Dom list, List<String> merged) {
        long entries = entries(Arrays.stream(list.getChildren()).map(Xpp3Dom::getValue));
        // a list as one text has no entries to count, and Maven merges none into it
        boolean adds = entries > 0 && Xpp3Dom.CHILDREN_COMBINATION_APPEND.equals(list.getAttribute(Xpp3Dom.CHILDREN_COMBINATION_MODE_ATTRIBUTE))
                || entries(Stream.of(list).map(Xpp3Dom::getValue)) > 0;
        if (adds || entries >= entries(merged.stream())) {
            return Optional.empty();
        }
        String has;
        String write;
        if (entries == 0) {
            has = "an empty <externalFunctions/>, which allows no Java function";
            write = "<externalFunctions combine.self=\"override\"/> for an empty list, or remove the element to take that list";
        } else {
            has = "an <externalFunctions> with %d %s".formatted(entries, entries == 1 ? "entry" : "entries");
            write = "<externalFunctions combine.self=\"override\"> for its own entries alone, or combine.children=\"append\" to add them to the "
                    + "others";
        }
        return Optional.of((" has %s, but Maven merges it with the list of a parent pom, a profile or the plugin's other <configuration>: %s. "
                + "Write %s. If the other list is in an <execution>, write yours in the same one: Maven takes an execution's list before the "
                + "plugin's own").formatted(has, String.join(", ", merged), write));
    }

    private static long entries(Stream<String> texts) {
        return texts.filter(text -> text != null && !text.isBlank()).count();
    }
}
