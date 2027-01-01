/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.module.ModuleFinder;
import java.lang.module.ModuleReference;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.Index;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.Type;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctionName;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.quarkus.gizmo2.desc.ClassMethodDesc;
import io.quarkus.gizmo2.desc.InterfaceMethodDesc;
import io.quarkus.gizmo2.desc.MethodDesc;
import io.quarkus.paths.PathTree;
import io.quarkus.paths.PathVisit;

/**
 * Finds the methods of the Java functions listed in {@code quarkus.praecepta.external-functions}, as the Java compiler would:
 * a public static method, of the class or inherited, with exactly the types listed, whose class the application may use. The
 * class files are read, in the application, its dependencies and the JDK, and no class is loaded.
 */
final class ExternalFunctionMethods {

    /** A listed function, and the method it is. */
    record Found(ExternalFunctionName function, MethodDesc method) {
    }

    // the access flags of a class file; java.lang.reflect.Modifier is left out of this feature, with the rest of its package
    private static final int PUBLIC = 0x0001;
    private static final int STATIC = 0x0008;
    private static final int INTERFACE = 0x0200;

    /** The primitive types, by their names. */
    private static final Map<String, ClassDesc> PRIMITIVES = List.of("Z", "B", "S", "C", "I", "J", "F", "D").stream().map(ClassDesc::ofDescriptor)
            .collect(Collectors.toMap(ClassDesc::displayName, Function.identity()));

    private final List<PathTree> classPath;
    /** The modules of the JDK, by each package that they have. */
    private final Map<String, ModuleReference> jdk = ModuleFinder.ofSystem().findAll().stream()
            .flatMap(module -> module.descriptor().packages().stream().map(name -> Map.entry(name, module)))
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (first, second) -> first));

    /** @param classPath the application's class path roots, its own first */
    ExternalFunctionMethods(List<PathTree> classPath) {
        this.classPath = List.copyOf(classPath);
    }

    /**
     * The method of each function.
     *
     * @throws DecisionsException saying of each function that cannot be called why
     */
    List<Found> find(List<ExternalFunctionName> functions) {
        var found = new ArrayList<Found>();
        var problems = new ArrayList<String>();
        for (var function : functions) {
            try {
                found.add(new Found(function, find(function)));
            } catch (IllegalArgumentException e) {
                problems.add("%s: '%s' cannot be called: %s".formatted(ExternalFunctionsSetting.NAME, function, e.getMessage()));
            }
        }
        if (!problems.isEmpty()) {
            throw new DecisionsException(problems);
        }
        return found;
    }

    private MethodDesc find(ExternalFunctionName function) {
        var listed = read(function.className()).orElseThrow(() -> new IllegalArgumentException(
                "neither the application, its dependencies at run time nor the JDK has the class " + function.className()));
        checkUsable(listed);
        var parameters = function.parameterTypes().stream().map(ExternalFunctionMethods::type).toList();
        var others = new ArrayList<MethodInfo>();
        for (var type = Optional.of(listed); type.isPresent(); type = superclass(type.get())) {
            var named = type.get().methods().stream().filter(method -> method.name().equals(function.method()) && !method.isSynthetic()).toList();
            var method = named.stream().filter(one -> MethodTypeDesc.ofDescriptor(one.descriptor()).parameterList().equals(parameters)).findFirst();
            if (method.isPresent()) {
                checkCallable(method.get());
                return method(listed, method.get());
            }
            others.addAll(named);
        }
        throw new IllegalArgumentException("the class has no such method" + (others.isEmpty() ? "" : ", but "
                + others.stream().map(ExternalFunctionMethods::signature).distinct().sorted().collect(Collectors.joining(", "))));
    }

    /** The call names the class listed, which the method may be inherited by: the JVM looks for it there first, as it was found. */
    private static MethodDesc method(ClassInfo listed, MethodInfo method) {
        var owner = ClassDesc.of(listed.name().toString());
        var type = MethodTypeDesc.ofDescriptor(method.descriptor());
        return is(listed.flags(), INTERFACE) ? InterfaceMethodDesc.of(owner, method.name(), type) : ClassMethodDesc.of(owner, method.name(), type);
    }

    private static void checkCallable(MethodInfo method) {
        if (!is(method.flags(), PUBLIC) || !is(method.flags(), STATIC)) {
            throw new IllegalArgumentException("the method is not public and static");
        }
        if (method.returnType().kind() == Type.Kind.VOID) {
            throw new IllegalArgumentException("the method gives no result");
        }
    }

    /** Checks that the application may use a class: it and the classes it is nested in are public, and in the JDK, its package is exported. */
    private void checkUsable(ClassInfo listed) {
        for (var type = Optional.of(listed); type.isPresent(); type = enclosing(type.get())) {
            if (!is(type.get().flags(), PUBLIC)) {
                throw new IllegalArgumentException("the class %s is not public".formatted(type.get().name()));
            }
        }
        var inPackage = listed.name().packagePrefix();
        var module = jdk.get(inPackage);
        if (module != null && module.descriptor().exports().stream().noneMatch(exported -> exported.source().equals(inPackage)
                && !exported.isQualified())) {
            throw new IllegalArgumentException("the JDK keeps the package %s to itself (module %s)".formatted(inPackage, module.descriptor().name()));
        }
    }

    private Optional<ClassInfo> enclosing(ClassInfo type) {
        return Optional.ofNullable(type.enclosingClass()).map(DotName::toString).flatMap(this::read);
    }

    /** The superclass, whose static methods a class inherits; an interface inherits none. */
    private Optional<ClassInfo> superclass(ClassInfo type) {
        return is(type.flags(), INTERFACE) ? Optional.empty() : Optional.ofNullable(type.superName()).map(DotName::toString).flatMap(this::read);
    }

    /** What a class file says of its class: the JDK's, or the first on the class path. */
    private Optional<ClassInfo> read(String className) {
        var resource = className.replace('.', '/') + ".class";
        try {
            var module = jdk.get(className.substring(0, Math.max(0, className.lastIndexOf('.'))));
            if (module != null) {
                try (var reader = module.open()) {
                    var file = reader.open(resource);
                    return file.isPresent() ? Optional.of(index(file.get())) : Optional.empty();
                }
            }
            for (var tree : classPath) {
                var found = tree.apply(resource, visit -> visit == null ? null : index(visit));
                if (found != null) {
                    return Optional.of(found);
                }
            }
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the class %s: %s".formatted(className, e.getMessage()), e);
        }
    }

    private static ClassInfo index(InputStream file) throws IOException {
        try (file) {
            return Index.singleClass(file);
        }
    }

    private static ClassInfo index(PathVisit visit) {
        try {
            return index(Files.newInputStream(visit.getPath()));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read %s: %s".formatted(visit.getPath(), e.getMessage()), e);
        }
    }

    /** A parameter's type, as the list writes it, in a class file. */
    private static ClassDesc type(String written) {
        return written.endsWith("[]") ? type(written.substring(0, written.length() - 2)).arrayType()
                : Optional.ofNullable(PRIMITIVES.get(written)).orElseGet(() -> ClassDesc.of(written));
    }

    private static String signature(MethodInfo method) {
        return MethodTypeDesc.ofDescriptor(method.descriptor()).parameterList().stream().map(ExternalFunctionMethods::written)
                .collect(Collectors.joining(",", method.name() + "(", ")"));
    }

    /** A type as the list writes it. */
    private static String written(ClassDesc type) {
        if (type.isArray()) {
            return written(type.componentType()) + "[]";
        }
        return type.packageName().isEmpty() ? type.displayName() : type.packageName() + "." + type.displayName();
    }

    private static boolean is(int flags, int flag) {
        return (flags & flag) != 0;
    }
}
