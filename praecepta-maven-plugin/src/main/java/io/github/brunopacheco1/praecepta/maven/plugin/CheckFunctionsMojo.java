/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.maven.plugin;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionCheck;
import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionSources;

/**
 * Checks that the functions models may call are those that {@code <externalFunctions>} lists, once the class
 * {@code PraeceptaFunctions} that the goal {@code generate} wrote is compiled. Java calls the overload that fits best where the
 * listed one does not exist: for {@code java.lang.Math.sqrt(int)} it calls {@code sqrt(double)}, without a word. Here that fails
 * the build, for every function that is not a static method with exactly the parameter types listed.
 *
 * <p>The goal reads the class file, loads no class, and has no setting. {@code generate} fails if {@code <externalFunctions>}
 * lists a function and this goal is not in the build:
 *
 * <pre>{@code
 * <executions><execution><goals><goal>generate</goal><goal>check-functions</goal></goals></execution></executions>
 * }</pre>
 *
 * <p>{@code mvn compile} stops before it runs; {@code mvn package} does not.
 */
@Mojo(name = CheckFunctionsMojo.GOAL, defaultPhase = LifecyclePhase.PROCESS_CLASSES, threadSafe = true)
public class CheckFunctionsMojo extends AbstractMojo {

    static final String GOAL = "check-functions";

    /** The key of this plugin in a pom. */
    static final String PLUGIN = "io.github.brunopacheco1:praecepta-maven-plugin";

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    /** Maven creates the goal through this constructor. */
    public CheckFunctionsMojo() {
        // Maven sets the project
    }

    /** Whether the project's build runs this goal once its classes are compiled, and not before, when they are an earlier build's. */
    static boolean isIn(MavenProject project) {
        var plugin = project.getPlugin(PLUGIN);
        return plugin != null && plugin.getExecutions().stream().filter(execution -> execution.getGoals().contains(GOAL))
                .anyMatch(execution -> execution.getPhase() == null || execution.getPhase().equals(LifecyclePhase.PROCESS_CLASSES.id()));
    }

    @Override
    public void execute() throws MojoFailureException {
        var files = new LinkedHashSet<Path>();
        var problems = new ArrayList<String>();
        try {
            for (var root : project.getCompileSourceRoots()) {
                files.addAll(FunctionsClasses.in(Path.of(root)));
            }
            for (var file : files) {
                var source = ExternalFunctionSources.read(file);
                if (source != null && !source.functions().functions().isEmpty()) {
                    problems.addAll(problems(source));
                }
            }
        } catch (IOException e) {
            throw new MojoFailureException("Cannot read the project's sources: " + e.getMessage(), e);
        }
        if (!problems.isEmpty()) {
            throw new MojoFailureException("Functions of <externalFunctions> do not exist as listed:\n" + String.join("\n", problems));
        }
    }

    private List<String> problems(ExternalFunctionSources.Source source) throws MojoFailureException {
        var className = FunctionsClasses.className(source.packageName());
        var classFile = source.classFile(FunctionsClasses.compiled(project));
        try {
            var problems = ExternalFunctionCheck.problems(classFile, source.functions());
            if (problems.isEmpty()) {
                getLog().info("%s calls the %d Java functions of <externalFunctions>".formatted(className, source.functions().functions().size()));
            }
            return problems;
        } catch (NoSuchFileException e) {
            throw new MojoFailureException("Cannot check %s: it was not compiled to %s".formatted(className, classFile), e);
        } catch (IOException e) {
            throw new MojoFailureException("Cannot check %s: %s".formatted(className, e.getMessage()), e);
        }
    }
}
