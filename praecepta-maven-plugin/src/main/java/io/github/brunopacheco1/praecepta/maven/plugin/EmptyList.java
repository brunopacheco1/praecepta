/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.maven.plugin;

import java.util.Objects;
import java.util.stream.Stream;

import org.apache.maven.model.ConfigurationContainer;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.Profile;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

/**
 * An empty {@code <externalFunctions/>} in a project's pom, which allows no Java function. Maven merges the configurations of
 * a parent pom, a profile and an execution element by element, so an empty one takes over the entries it was to replace.
 */
final class EmptyList {

    private static final String SETTING = "externalFunctions";

    private EmptyList() {
    }

    /**
     * Whether the pom gives an execution the empty list, in the place nearest to it, without the attribute that keeps Maven
     * from merging: a list that is not empty then has entries of another place.
     */
    static boolean isMerged(MavenProject project, String execution) {
        var builds = Stream.concat(project.getActiveProfiles().stream().map(Profile::getBuild),
                Stream.ofNullable(project.getOriginalModel()).map(Model::getBuild));
        return builds.filter(Objects::nonNull).flatMap(build -> Stream.concat(build.getPlugins().stream(),
                        build.getPluginManagement() == null ? Stream.empty() : build.getPluginManagement().getPlugins().stream()))
                .filter(plugin -> plugin.getKey().equals(CheckFunctionsMojo.PLUGIN))
                .flatMap(plugin -> places(plugin, execution))
                .map(place -> place.getConfiguration() instanceof Xpp3Dom configuration ? configuration.getChild(SETTING) : null)
                .filter(Objects::nonNull).findFirst().filter(EmptyList::isEmptyAndMerged).isPresent();
    }

    private static Stream<ConfigurationContainer> places(Plugin plugin, String execution) {
        return Stream.concat(plugin.getExecutions().stream().filter(own -> execution.equals(own.getId())), Stream.of(plugin));
    }

    private static boolean isEmptyAndMerged(Xpp3Dom list) {
        return list.getChildCount() == 0 && (list.getValue() == null || list.getValue().isBlank())
                && !Xpp3Dom.SELF_COMBINATION_OVERRIDE.equals(list.getAttribute(Xpp3Dom.SELF_COMBINATION_MODE_ATTRIBUTE));
    }
}
