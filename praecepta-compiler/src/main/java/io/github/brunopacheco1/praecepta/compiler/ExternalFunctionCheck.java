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
import java.io.UTFDataFormatException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctionName;

/**
 * Checks that the compiled {@code PraeceptaFunctions} ({@link ExternalFunctionSources}) calls the methods on the list, as
 * <b>only the functions on the list can run</b>. Java's own rules are laxer: for {@code java.lang.Math.sqrt(int)}, which
 * does not exist, the compiler calls {@code sqrt(double)} without a word, and {@code com.acme.Fraud$Rules.score(int)} may
 * be a method of an object that the class {@code Fraud} holds in a field named {@code Rules}. That is what a companion
 * object in Kotlin is: give its function {@code @JvmStatic}, and list it as {@code com.acme.Fraud.score(int)}.
 *
 * <p>The code of a class names every method it calls with the exact types of its parameters, and calls a static one by
 * an instruction of its own. This reads both from that one file (Java Virtual Machine Specification, 4 and 6.5), and
 * loads no class. What that file does not say is whether a method is {@code public}: one that is not, in the package of
 * {@code PraeceptaFunctions}, passes.
 */
public final class ExternalFunctionCheck {

    private static final int MAGIC = 0xCAFEBABE;
    private static final int INVOKESTATIC = 184;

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
        var called = read(classFile).staticCalls();
        return functions.functions().stream().filter(function -> !called.contains(Method.of(function)))
                .map(function -> problem(function, called)).toList();
    }

    /** What is wrong with a function that is not called: also how to write it, if its nested class is after a dot, as in Java source. */
    private static String problem(ExternalFunctionName function, Set<Method> called) {
        var listed = Method.of(function);
        return called.stream().filter(method -> method.name().equals(listed.name()) && method.parameters().equals(listed.parameters())
                        && method.className().replace('$', '/').equals(listed.className())).findFirst()
                .map(method -> "%s: write %s%s, as the name of a nested class follows a $".formatted(function,
                        method.className().replace('/', '.'), function.toString().substring(function.className().length())))
                .orElseGet(() -> "%s: %s has no static method %s with exactly these parameter types, so Java would call another method"
                        .formatted(function, function.className(), function.method()));
    }

    /** Every method a class refers to, called or not. */
    static Set<Method> methods(Path classFile) throws IOException {
        return read(classFile).methods();
    }

    private static ClassFile read(Path classFile) throws IOException {
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(classFile)))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("Not a class file: " + classFile);
            }
            in.readInt(); // the version
            return new ClassFile(in);
        } catch (EOFException | UTFDataFormatException | IndexOutOfBoundsException | IllegalArgumentException | BufferUnderflowException e) {
            throw new IOException("Not a class file: " + classFile, e);
        }
    }

    /** What a class file says of the methods its code calls. */
    private static final class ClassFile {

        private final @Nullable String[] texts;
        /** The first and second index that a constant holds. */
        private final int[] first;
        private final int[] second;
        private final List<Integer> methods = new ArrayList<>();
        private final Set<Method> staticCalls = new HashSet<>();

        ClassFile(DataInputStream in) throws IOException {
            int count = in.readUnsignedShort();
            texts = new String[count];
            first = new int[count];
            second = new int[count];
            int index = 1;
            while (index < count) {
                index += readConstant(in, index);
            }
            in.skipNBytes(6); // the access flags, the class and its superclass
            in.skipNBytes(2L * in.readUnsignedShort()); // the interfaces
            readMembers(in); // the fields
            readMembers(in); // the methods
        }

        /** Reads one constant and returns how many indexes it takes. */
        private int readConstant(DataInputStream in, int index) throws IOException {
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

        /** Reads the fields or the methods, and the calls in their code, which only methods have. */
        private void readMembers(DataInputStream in) throws IOException {
            for (int members = in.readUnsignedShort(); members > 0; members--) {
                in.skipNBytes(6); // the access flags, the name and the descriptor
                for (int attributes = in.readUnsignedShort(); attributes > 0; attributes--) {
                    boolean code = text(in.readUnsignedShort()).equals("Code");
                    var attribute = ByteBuffer.wrap(in.readNBytes(in.readInt()));
                    if (code) {
                        attribute.getInt(); // the sizes of the stack and the local variables
                        int length = attribute.getInt();
                        readCode(attribute.slice(attribute.position(), length));
                    }
                }
            }
        }

        private void readCode(ByteBuffer code) throws IOException {
            while (code.hasRemaining()) {
                int instruction = Byte.toUnsignedInt(code.get());
                int operands = operands(instruction);
                if (instruction == INVOKESTATIC) {
                    staticCalls.add(method(Short.toUnsignedInt(code.getShort(code.position()))));
                }
                code.position(code.position() + operands);
            }
        }

        /** How many bytes follow an instruction. */
        private static int operands(int instruction) throws IOException {
            return switch (instruction) {
                case 16, 18, 21, 22, 23, 24, 25, 54, 55, 56, 57, 58, 169, 188 -> 1; // bipush, ldc, loads and stores, ret, newarray
                case 17, 19, 20, 132 -> 2; // sipush, ldc_w, ldc2_w, iinc
                case 153, 154, 155, 156, 157, 158, 159, 160, 161, 162, 163, 164, 165, 166, 167, 168, 198, 199 -> 2; // jumps
                case 178, 179, 180, 181, 182, 183, INVOKESTATIC, 187, 189, 192, 193 -> 2; // fields, calls, new, anewarray, casts
                case 197 -> 3; // multianewarray
                case 185, 186, 200, 201 -> 4; // invokeinterface, invokedynamic, goto_w, jsr_w
                case 170, 171, 196 -> // tableswitch, lookupswitch, wide: of variable length
                    throw new IOException("Not the class PraeceptaFunctions, which has no instruction " + instruction);
                default -> 0;
            };
        }

        Set<Method> methods() {
            return methods.stream().map(this::method).collect(Collectors.toSet());
        }

        Set<Method> staticCalls() {
            return staticCalls;
        }

        private Method method(int index) {
            int nameAndType = second[index];
            var descriptor = text(second[nameAndType]);
            return new Method(text(first[first[index]]), text(first[nameAndType]), descriptor.substring(0, descriptor.indexOf(')') + 1));
        }

        private String text(int index) {
            var text = texts[index];
            return text == null ? "" : text;
        }
    }
}
