/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.gradle;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Task;
import org.gradle.api.tasks.compile.JavaCompile;

import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionCheck;
import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionSources;

/**
 * The end of a Java compilation: checks that each class {@code PraeceptaFunctions} that {@link GeneratePraecepta} wrote calls
 * the functions it was written from. Java calls the overload that fits best where the one listed does not exist: for
 * {@code java.lang.Math.sqrt(int)} it calls {@code sqrt(double)}, without a word.
 *
 * <p>It takes the class and its list from the sources compiled, so it does nothing in a compilation without such a class,
 * and needs no other input. It reads the class file and loads no class.
 */
final class CheckFunctions implements Action<Task> {

    static final String NAME = "check the Java functions that models may call";

    @Override
    public void execute(Task task) {
        var compile = (JavaCompile) task;
        var classes = compile.getDestinationDirectory().get().getAsFile().toPath();
        var problems = new ArrayList<String>();
        try {
            for (var file : compile.getSource().matching(files -> files.include("**/" + ExternalFunctionSources.CLASS_NAME + ".java"))) {
                addProblems(file.toPath(), classes, problems);
            }
        } catch (IOException e) {
            throw new GradleException("Cannot check the Java functions of %s: %s".formatted(setting(), e), e);
        }
        if (!problems.isEmpty()) {
            throw new GradleException("Functions of %s do not exist as listed:\n%s".formatted(setting(), String.join("\n", problems)));
        }
    }

    private static void addProblems(Path file, Path classes, List<String> problems) throws IOException {
        var source = ExternalFunctionSources.read(file);
        if (source != null && !source.functions().functions().isEmpty()) {
            problems.addAll(ExternalFunctionCheck.problems(source.classFile(classes), source.functions()));
        }
    }

    private static String setting() {
        return GeneratePraecepta.SETTING_NAMES.apply(GeneratePraecepta.EXTERNAL_FUNCTIONS);
    }
}
