/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctionName;

/**
 * Checks that the compiled {@code PraeceptaFunctions} ({@link ExternalFunctionSources}) calls the methods on the list, as
 * <b>only the functions on the list can run</b>. Java's own rules are laxer: for {@code java.lang.Math.sqrt(int)}, which
 * does not exist, the compiler calls {@code sqrt(double)} without a word.
 *
 * <p>A class file names every method it calls with the exact types of its parameters. This reads them from that one
 * file (Java Virtual Machine Specification, 4.4), and loads no class.
 */
public final class ExternalFunctionCheck {

    private static final int MAGIC = 0xCAFEBABE;

    private static final Map<String, String> PRIMITIVES = Map.of("boolean", "Z", "byte", "B", "short", "S", "char", "C", "int", "I",
            "long", "J", "float", "F", "double", "D");

    /** A method by its class and the descriptor of its parameters, as a class file has them: {@code java/lang/Math}, {@code (DD)}. */
    record Method(String className, String name, String parameters) {

        static Method of(ExternalFunctionName function) {
            var parameters = new StringBuilder("(");
            for (var type : function.parameterTypes()) {
                boolean array = type.endsWith("[]");
                var element = array ? type.substring(0, type.length() - 2) : type;
                var primitive = PRIMITIVES.get(element);
                parameters.append(array ? "[" : "").append(primitive != null ? primitive : "L" + element.replace('.', '/') + ";");
            }
            return new Method(function.className().replace('.', '/'), function.method(), parameters.append(')').toString());
        }
    }

    private ExternalFunctionCheck() {
    }

    /**
     * The functions on the list that the class does not call, each as a message for the build to fail with; none if it
     * calls them all.
     *
     * @param classFile the class file of {@code PraeceptaFunctions}
     * @param functions the list it was generated from
     * @throws IOException if the file cannot be read, or is not a class file
     */
    public static List<String> problems(Path classFile, ExternalFunctionList functions) throws IOException {
        var called = calledMethods(classFile);
        return functions.functions().stream().filter(function -> !called.contains(Method.of(function)))
                .map(function -> "%s: %s has no public static method %s with exactly these parameter types, so Java would call another method"
                        .formatted(function, function.className(), function.method()))
                .toList();
    }

    /** Every method the code of a class calls or refers to. */
    static Set<Method> calledMethods(Path classFile) throws IOException {
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(classFile)))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("Not a class file: " + classFile);
            }
            in.readInt(); // the version
            return new ConstantPool(in).methods();
        } catch (EOFException e) {
            throw new IOException("Not a class file: " + classFile, e);
        }
    }

    /** The constants of a class file, which its methods' code refers to by their index. */
    private static final class ConstantPool {

        private final @Nullable String[] texts;
        /** The first and second index that a constant holds. */
        private final int[] first;
        private final int[] second;
        private final List<Integer> methods = new ArrayList<>();

        ConstantPool(DataInputStream in) throws IOException {
            int count = in.readUnsignedShort();
            texts = new String[count];
            first = new int[count];
            second = new int[count];
            int index = 1;
            while (index < count) {
                index += read(in, index);
            }
        }

        /** Reads one constant and returns how many indexes it takes. */
        private int read(DataInputStream in, int index) throws IOException {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1 -> texts[index] = in.readUTF();
                case 3, 4 -> in.readInt(); // int, float
                case 5, 6 -> in.readLong(); // long, double
                case 7, 8, 16, 19, 20 -> first[index] = in.readUnsignedShort(); // class, string, method type, module, package
                case 15 -> { // method handle
                    in.readUnsignedByte();
                    in.readUnsignedShort();
                }
                case 9, 10, 11, 12, 17, 18 -> { // field, method, interface method, name and type, dynamic, invokedynamic
                    first[index] = in.readUnsignedShort();
                    second[index] = in.readUnsignedShort();
                }
                default -> throw new IOException("Not a class file this version of Praecepta reads: constant " + tag);
            }
            if (tag == 10 || tag == 11) {
                methods.add(index);
            }
            return tag == 5 || tag == 6 ? 2 : 1;
        }

        Set<Method> methods() {
            var called = new HashSet<Method>();
            for (int method : methods) {
                int nameAndType = second[method];
                var descriptor = text(second[nameAndType]);
                called.add(new Method(text(first[first[method]]), text(first[nameAndType]), descriptor.substring(0, descriptor.indexOf(')') + 1)));
            }
            return called;
        }

        private String text(int index) {
            var text = texts[index];
            return text == null ? "" : text;
        }
    }
}
