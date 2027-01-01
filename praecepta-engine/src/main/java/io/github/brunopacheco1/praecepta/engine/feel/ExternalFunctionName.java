/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

/**
 * The name of one Java function on an application's list of those its models may call (DMN 1.5, 10.3.2.13.3): a static
 * method, by its class, its name and the types of its parameters, as in {@code java.lang.Math.max(double,double)}.
 *
 * <p><b>Only the functions on the list can run, and an empty list allows none.</b> An entry names exactly one method:
 * there is no wildcard, so {@code java.lang.Math.*} is an error, and another method of the class, or the same one with
 * other parameter types, needs an entry of its own.
 *
 * <p>An entry is checked against a strict grammar, in which spaces, tabs and line breaks are ignored:
 * <pre>
 * function = class "." name "(" [ type { "," type } ] ")"
 * class    = name "." name { "." name } { "$" name }     "$" before a nested class
 * name     = letters A to Z, digits and "_", not starting with a digit; not a reserved word of Java
 * type     = element | element "[]"
 * element  = boolean byte short char int long float double
 *          | java.lang. Boolean Byte Short Character Integer Long Float Double String Object
 *          | java.math. BigDecimal BigInteger
 *          | java.util. List Map
 * </pre>
 * An array may also be written as Java names its class, {@code [Ljava.lang.Object;} or {@code [D}: that is another
 * spelling of the same entry. The last parameter of a method with variable arguments is an array. Dates, times and
 * durations are not passed to Java functions yet, so the types of {@code javax.xml.datatype} are an error of their own.
 *
 * <p>A name only names: no class is loaded, and whether the method exists is not checked here.
 *
 * @param className      the class with its package, a nested one after a {@code $}: {@code com.acme.Fraud$Rules}
 * @param method         the method's name
 * @param parameterTypes the types of its parameters, an array's as {@code java.lang.Object[]}
 */
public record ExternalFunctionName(String className, String method, List<String> parameterTypes) {

    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private static final Set<String> RESERVED = Set.of("abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
            "const", "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if",
            "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private", "protected", "public",
            "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void",
            "volatile", "while", "_", "true", "false", "null");

    /** The primitive types, by the letter that names them in an array's class. */
    private static final Map<String, String> PRIMITIVES = Map.of("Z", "boolean", "B", "byte", "S", "short", "C", "char", "I", "int",
            "J", "long", "F", "float", "D", "double");

    /** The types a parameter may have, apart from arrays of them. */
    static final List<String> TYPES = List.of("boolean", "byte", "short", "char", "int", "long", "float", "double",
            "java.lang.Boolean", "java.lang.Byte", "java.lang.Short", "java.lang.Character", "java.lang.Integer", "java.lang.Long",
            "java.lang.Float", "java.lang.Double", "java.lang.String", "java.lang.Object", "java.math.BigDecimal", "java.math.BigInteger",
            "java.util.List", "java.util.Map");

    /** The types for dates, times and durations, which {@link ExternalValues} does not convert yet. */
    private static final Set<String> TEMPORAL_TYPES = Set.of("javax.xml.datatype.XMLGregorianCalendar", "javax.xml.datatype.Duration");

    private static final String ARRAY = "[]";

    /**
     * Checks every part against the grammar, so that no other text ever gets into a name.
     *
     * @throws IllegalArgumentException saying which part is wrong
     */
    public ExternalFunctionName {
        checkClass(className);
        checkName(method);
        parameterTypes = parameterTypes.stream().map(ExternalFunctionName::type).toList();
    }

    /**
     * Reads one entry.
     *
     * @throws IllegalArgumentException if it does not follow the grammar, saying why
     */
    public static ExternalFunctionName parse(String function) {
        var text = withoutSpaces(function);
        int open = text.indexOf('(');
        int dot = text.lastIndexOf('.', open);
        if (dot < 0 || text.indexOf(')') != text.length() - 1) {
            throw notAFunction(text, "write its class, its method and the types of its parameters, as in java.lang.Math.max(double,double)", null);
        }
        var parameters = text.substring(open + 1, text.length() - 1);
        try {
            return new ExternalFunctionName(text.substring(0, dot), text.substring(dot + 1, open),
                    parameters.isEmpty() ? List.of() : List.of(parameters.split(",", -1)));
        } catch (IllegalArgumentException e) {
            throw notAFunction(text, e.getMessage(), e);
        }
    }

    /**
     * Reads the entries of a setting, in their order. Where a framework splits a setting's text at every comma, the
     * parts of one entry ({@code java.lang.Math.max(double} and {@code double)}) are joined again. An entry that is there
     * twice counts once, and an empty one names nothing, so a setting without any text is the empty list, which allows
     * no function.
     *
     * @throws IllegalArgumentException if some do not follow the grammar, with a line for each of them
     */
    public static List<ExternalFunctionName> parseAll(Collection<String> entries) {
        var names = new LinkedHashSet<ExternalFunctionName>();
        var problems = new ArrayList<String>();
        // a configured list can hold null, for an element without text
        for (var entry : split(entries.stream().map(entry -> entry == null ? "" : withoutSpaces(entry)).collect(Collectors.joining(",")))) {
            try {
                names.add(parse(entry));
            } catch (IllegalArgumentException e) {
                problems.add(e.getMessage());
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException(String.join("\n", problems));
        }
        return List.copyOf(names);
    }

    /** The entry as the list names it: without spaces, an array as {@code java.lang.Object[]}. */
    @Override
    public String toString() {
        return className + "." + signature(",", false);
    }

    /**
     * The usual ways to write the method's signature, which a model may use: with or without a space after each comma,
     * and arrays as {@code java.lang.Object[]} or {@code [Ljava.lang.Object;}. A model's own text is compared with these
     * and never changed.
     */
    Set<String> spellings() {
        return Set.copyOf(List.of(signature(",", false), signature(", ", false), signature(",", true), signature(", ", true)));
    }

    private String signature(String comma, boolean arraysAsClasses) {
        return parameterTypes.stream().map(type -> arraysAsClasses ? classOfArray(type) : type).collect(Collectors.joining(comma, method + "(", ")"));
    }

    private static String classOfArray(String type) {
        if (!type.endsWith(ARRAY)) {
            return type;
        }
        var element = type.substring(0, type.length() - ARRAY.length());
        return PRIMITIVES.entrySet().stream().filter(primitive -> primitive.getValue().equals(element)).map(primitive -> "[" + primitive.getKey())
                .findFirst().orElse("[L" + element + ";");
    }

    private static void checkClass(String className) {
        int nested = className.indexOf('$');
        var topLevel = (nested < 0 ? className : className.substring(0, nested)).split("\\.", -1);
        if (topLevel.length < 2) {
            throw new IllegalArgumentException("a class needs its package, as in com.acme.Fraud");
        }
        for (var name : topLevel) {
            checkName(name);
        }
        if (nested >= 0) {
            for (var name : className.substring(nested + 1).split("\\$", -1)) {
                checkName(name);
            }
        }
    }

    private static void checkName(String name) {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("'%s' is not a name, which has letters from A to Z, digits and underscores, and no digit first"
                    .formatted(shown(name)));
        }
        if (RESERVED.contains(name)) {
            throw new IllegalArgumentException("'%s' is a reserved word of Java".formatted(name));
        }
    }

    /** A parameter's type as {@link #parameterTypes} has it. */
    private static String type(String written) {
        var element = written;
        var array = ARRAY;
        if (written.endsWith(ARRAY)) {
            element = written.substring(0, written.length() - ARRAY.length());
        } else if (written.startsWith("[L") && written.endsWith(";")) {
            element = written.substring(2, written.length() - 1);
            if (PRIMITIVES.containsValue(element)) {
                element = ""; // [Lint; is no class
            }
        } else if (written.startsWith("[")) {
            element = PRIMITIVES.getOrDefault(written.substring(1), "");
        } else {
            array = "";
        }
        if (TEMPORAL_TYPES.contains(element)) {
            throw new IllegalArgumentException(("the parameter type '%s' is not supported yet: Praecepta does not pass dates, times and "
                    + "durations to Java functions").formatted(written));
        }
        if (!TYPES.contains(element)) {
            throw new IllegalArgumentException(("no FEEL value converts to the parameter type '%s'; the types are %s, "
                    + "and arrays of them with one dimension").formatted(shown(written), String.join(", ", TYPES)));
        }
        return element + array;
    }

    /** The entries of a text: split at its commas, but for those between an entry's parentheses. */
    private static List<String> split(String text) {
        var entries = new ArrayList<String>();
        int start = 0;
        for (int comma = text.indexOf(','); comma >= 0; comma = text.indexOf(',', comma + 1)) {
            int open = text.indexOf('(', comma);
            int close = text.indexOf(')', comma);
            if (close < 0 || open >= 0 && open < close) {
                entries.add(text.substring(start, comma));
                start = comma + 1;
            }
        }
        entries.add(text.substring(start));
        entries.removeIf(String::isEmpty);
        return entries;
    }

    private static String withoutSpaces(String text) {
        return text.replaceAll("[ \\t\\r\\n]", "");
    }

    private static IllegalArgumentException notAFunction(String text, @Nullable String reason, @Nullable IllegalArgumentException cause) {
        return new IllegalArgumentException("'%s' is not a Java function: %s".formatted(shown(text), reason), cause);
    }

    /** A text with every character that is not plain ASCII as its code, since one that cannot be seen may be what is wrong. */
    private static String shown(String text) {
        return text.chars().mapToObj(c -> c > ' ' && c < 0x7F ? String.valueOf((char) c) : "\\u%04X".formatted(c)).collect(Collectors.joining());
    }
}
