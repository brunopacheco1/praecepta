/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** An application with functions of its own, and its generated {@code PraeceptaFunctions}, compiled as a build would. */
final class GeneratedFunctions {

    static final String PACKAGE = "com.acme.pricing";

    private static final String BASE = """
            package app;

            public class Base {
                public static int inherited(int value) {
                    return value + 1;
                }
            }
            """;

    private static final String FEES = """
            package app;

            public final class Fees extends Base {
                public static String charge(double amount) {
                    return "double " + amount;
                }

                public static String charge(Object... amounts) {
                    return "varargs " + amounts.length;
                }

                public static int total(java.util.List<Integer> amounts, java.util.Map<String, Integer> more) {
                    return amounts.size() + more.size();
                }

                public static double sum(double[] amounts) {
                    return java.util.Arrays.stream(amounts).sum();
                }

                public static String any(Object value) {
                    return "any " + value;
                }

                public static javax.xml.datatype.XMLGregorianCalendar due(javax.xml.datatype.XMLGregorianCalendar from,
                        javax.xml.datatype.Duration[] terms) {
                    var due = (javax.xml.datatype.XMLGregorianCalendar) from.clone();
                    java.util.Arrays.stream(terms).forEach(due::add);
                    return due;
                }

                public static String checked(boolean fail) throws java.io.IOException {
                    if (fail) {
                        throw new java.io.IOException("checked");
                    }
                    return "checked";
                }

                /** @deprecated to see that the generated class compiles without a warning */
                @Deprecated
                public static int old(int value) {
                    return value;
                }

                /** @deprecated to see that the generated class compiles without a warning */
                @Deprecated(forRemoval = true)
                public static int going(int value) {
                    return value;
                }

                public static final class Rules {
                    public static int twice(int value) {
                        return 2 * value;
                    }
                }
            }
            """;

    private static final String SHAPE = """
            package app;

            public interface Shape {
                static int sides(String name) {
                    return name.length();
                }
            }
            """;

    /** What Kotlin makes of a class with a companion object, whose function {@code total} is {@code @JvmStatic}. */
    private static final String SCORE = """
            package app;

            public final class Score {
                public static final Companion Companion = new Companion();

                public static int total(int value) {
                    return Companion.total(value);
                }

                public static final class Companion {
                    public int total(int value) {
                        return 3 * value;
                    }
                }
            }
            """;

    private GeneratedFunctions() {
    }

    static CompilerOptions options(String... functions) {
        return CompilerOptions.of(PACKAGE, "praecepta-maven-plugin").withSettingNames(CompilerOptions.XML_ELEMENTS)
                .withExternalFunctions(ExternalFunctionList.of(List.of(functions)));
    }

    /** Writes and compiles the application and {@code PraeceptaFunctions}, with every lint warning an error, and gives the classes' directory. */
    static Path compile(Path directory, CompilerOptions options) throws IOException {
        var classes = Files.createDirectories(directory.resolve("classes"));
        var app = Files.createDirectories(directory.resolve("app"));
        var files = List.of(Files.writeString(app.resolve("Base.java"), BASE), Files.writeString(app.resolve("Fees.java"), FEES),
                Files.writeString(app.resolve("Shape.java"), SHAPE), Files.writeString(app.resolve("Score.java"), SCORE));
        NullMarkedClasses.javac(List.of(classes), classes, files.stream().map(Path::toString).toList());
        var functions = ExternalFunctionSources.write(directory.resolve("generated"), options);
        NullMarkedClasses.javac(List.of(NullMarkedClasses.engine(), NullMarkedClasses.jspecify(), classes), classes, List.of(functions.toString()));
        return classes;
    }
}
