/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import static io.github.brunopacheco1.praecepta.compiler.GeneratedFunctions.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionCheck.Method;

/** The compiled class calls the methods on the list, and not others that Java would call in their place. */
class ExternalFunctionCheckTest {

    @TempDir
    private Path directory;

    /** Generates and compiles the class from a list, and checks it against that list. */
    private List<String> problems(String... functions) throws IOException {
        var options = options(functions);
        return ExternalFunctionCheck.problems(compiled(options), options.externalFunctions());
    }

    private Path compiled(CompilerOptions options) throws IOException {
        return GeneratedFunctions.compile(directory, options).resolve("com/acme/pricing/PraeceptaFunctions.class");
    }

    @Test
    void methods_that_exist_as_listed_pass() throws IOException {
        assertThat(problems("java.lang.Math.max(double,double)", "java.lang.Math.max(int,int)", "java.lang.Math.max(long,long)",
                "java.lang.Math.max(float,float)", "java.lang.Integer.toUnsignedString(int)", "java.lang.Byte.toUnsignedInt(byte)",
                "java.lang.Short.toUnsignedInt(short)", "java.lang.Character.isDigit(char)", "java.lang.Boolean.toString(boolean)",
                "java.lang.System.nanoTime()", "java.lang.String.valueOf(java.lang.Object)")).isEmpty();
    }

    @Test
    void inherited_interface_nested_array_and_varargs_methods_pass() throws IOException {
        assertThat(problems("app.Fees.inherited(int)", "app.Shape.sides(java.lang.String)", "app.Fees$Rules.twice(int)", "app.Fees.sum(double[])",
                "app.Fees.charge(java.lang.Object[])", "app.Fees.charge(double)", "java.lang.String.format(java.lang.String,[Ljava.lang.Object;)",
                "app.Fees.total(java.util.List,java.util.Map)")).isEmpty();
    }

    @Test
    void a_method_that_java_replaced_by_another_overload_is_found() throws IOException {
        assertThat(problems("java.lang.Math.sqrt(int)", "app.Fees.charge(double)", "app.Fees.charge(long)", "app.Fees.charge(java.lang.String)",
                "java.lang.Math.sqrt(double)")).containsExactly(
                        "java.lang.Math.sqrt(int): java.lang.Math has no public static method sqrt with exactly these parameter types, "
                                + "so Java would call another method",
                        "app.Fees.charge(long): app.Fees has no public static method charge with exactly these parameter types, "
                                + "so Java would call another method",
                        "app.Fees.charge(java.lang.String): app.Fees has no public static method charge with exactly these parameter types, "
                                + "so Java would call another method");
    }

    /** Nothing in the generated class could call anything else, by reflection or otherwise: this is all it refers to. */
    @Test
    void the_class_calls_the_functions_on_the_list_and_nothing_else_but_what_lists_them() throws IOException {
        var feel = "io/github/brunopacheco1/praecepta/engine/feel/ExternalFunctions";
        var metafactory = "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                + "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)";

        assertThat(ExternalFunctionCheck.calledMethods(compiled(options("java.lang.Math.max(double,double)", "app.Shape.sides(java.lang.String)"))))
                .filteredOn(method -> !method.className().equals("com/acme/pricing/PraeceptaFunctions"))
                .containsExactlyInAnyOrder(new Method("java/lang/Math", "max", "(DD)"), new Method("app/Shape", "sides", "(Ljava/lang/String;)"),
                        new Method(feel, "builder", "()"), new Method(feel + "$Builder", "build", "()"),
                        new Method(feel + "$Builder", "add", "(Ljava/lang/String;L" + feel + "$Call;)"),
                        // each value as Object holds it, the lambdas, and the constructor of Object
                        new Method("java/lang/Double", "doubleValue", "()"), new Method("java/lang/Double", "valueOf", "(D)"),
                        new Method("java/lang/Integer", "valueOf", "(I)"), new Method("java/lang/Object", "<init>", "()"),
                        new Method("java/lang/invoke/LambdaMetafactory", "metafactory", metafactory));
    }

    @Test
    void every_function_of_an_empty_list_is_called() throws IOException {
        assertThat(problems()).isEmpty();
    }

    @Test
    void a_class_compiled_from_another_list_does_not_call_what_was_added() throws IOException {
        var classFile = compiled(options("java.lang.Math.sqrt(double)"));

        var longer = ExternalFunctionList.of(List.of("java.lang.Math.sqrt(double)", "java.lang.Math.cbrt(double)"));
        assertThat(ExternalFunctionCheck.problems(classFile, longer)).singleElement().asString().startsWith("java.lang.Math.cbrt(double): ");
    }

    /** The class file format's other constants: a long and a double take two indexes each, and a method may be referred to by a handle. */
    @Test
    void a_class_file_with_every_kind_of_constant_is_read() throws IOException {
        var source = Files.writeString(directory.resolve("Constants.java"), """
                public class Constants {
                    static final Object[] VALUES = {1L << 40, 2.5, 3.5f, 1 << 20, "text", Constants.class};
                    static double run(long value) {
                        Runnable runnable = System::nanoTime;
                        runnable.run();
                        return value * 12345678901L + 0.1 + Math.sqrt(2.5 + value);
                    }
                }
                """);
        NullMarkedClasses.javac(List.of(directory), directory, List.of(source.toString()));

        assertThat(ExternalFunctionCheck.problems(directory.resolve("Constants.class"),
                ExternalFunctionList.of(List.of("java.lang.Math.sqrt(double)", "java.lang.System.nanoTime()", "java.lang.Math.sqrt(float)"))))
                .singleElement().asString().startsWith("java.lang.Math.sqrt(float): ");
    }

    @Test
    void a_file_that_is_not_a_class_is_an_error() throws IOException {
        var list = ExternalFunctionList.of(List.of("java.lang.Math.sqrt(double)"));
        var text = Files.writeString(directory.resolve("Text.class"), "not a class file");
        var empty = Files.createFile(directory.resolve("Empty.class"));
        var cut = Files.write(directory.resolve("Cut.class"), Arrays.copyOf(Files.readAllBytes(compiled(options())), 200));
        var unknown = Files.write(directory.resolve("Unknown.class"),
                "\u00CA\u00FE\u00BA\u00BE\0\0\0\u0041\0\2\u0063".getBytes(StandardCharsets.ISO_8859_1));

        for (var file : List.of(text, empty, cut)) {
            assertThatIOException().isThrownBy(() -> ExternalFunctionCheck.problems(file, list)).withMessage("Not a class file: " + file);
        }
        assertThatIOException().isThrownBy(() -> ExternalFunctionCheck.problems(unknown, list)).withMessageContaining("constant 99");
        assertThatIOException().isThrownBy(() -> ExternalFunctionCheck.problems(directory.resolve("None.class"), list))
                .isInstanceOf(NoSuchFileException.class);
    }
}
