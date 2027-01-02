/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import static java.util.stream.Collectors.toSet;
import static java.util.stream.Collectors.toUnmodifiableSet;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.module.ModuleFinder;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Formatter;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Scanner;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.logging.FileHandler;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import javax.net.ssl.SSLSocketFactory;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

/**
 * What the code that runs in an application may use of the JDK (#258), so that this code has no reflection, finds no code
 * by its name, and reaches no network, file or process, as docs/SECURITY-ASSURANCE.md says. The lists name what is
 * allowed, by package, type or member, so what nobody thought of is not allowed. Only within an allowed package, such as
 * {@code java.lang} and {@code java.util}, is it the other way around: there the types that are not allowed are named. A
 * class that must use something more has an {@link Exemption}, for that and nothing else, with the reason.
 *
 * <p>The test reads the compiled classes of the module in whose build it runs, in {@code target/classes}: the engine, and
 * every module that sets {@code praecepta.code-rules.phase} (the parent POM's {@code code-rules} execution), which are
 * those that run in an application, the compiler, and the converter of Camunda 7's files.
 *
 * <p><b>What it does not check:</b>
 * <ul>
 * <li>libraries: which ones a class uses, such as Spring, Apache POI or Kotlin's, and what they do for it;
 * <li>the sources that the compiler generates;
 * <li>what an allowed type of the JDK does itself, such as looking up the provider of {@code System.getLogger};
 * <li>a type that only the signature of a called method names;
 * <li>threads, and the memory and time the code takes.
 * </ul>
 */
class CodeRulesTest {

    private static final String PRAECEPTA = "io.github.brunopacheco1.praecepta.";

    /** Packages of the JDK whose types may be used, each without the packages within it. */
    private static final Set<String> PACKAGES = Set.of("java.lang", "java.lang.annotation", "java.math", "java.nio.charset", "java.time",
            "java.time.chrono", "java.time.format", "java.time.temporal", "java.time.zone", "java.util", "java.util.concurrent",
            "java.util.concurrent.atomic", "java.util.function", "java.util.regex", "java.util.stream");

    /** The types of these packages that may not be used all the same: they reach processes, modules, files, or classes by name. */
    private static final Set<String> NOT_OF_THE_PACKAGES = Set.of("java.lang.Process", "java.lang.ProcessBuilder", "java.lang.ProcessHandle",
            "java.lang.Runtime", "java.lang.Module", "java.lang.ModuleLayer", "java.lang.StackWalker", "java.lang.SecurityManager",
            "java.util.ServiceLoader", "java.util.ResourceBundle", "java.util.ListResourceBundle", "java.util.PropertyResourceBundle",
            "java.util.Formatter", "java.util.Scanner");

    /**
     * Single types of other packages: streams and buffers that read what they are given, generic types, the DOM that a model
     * is read into, and the dates and durations that Java functions take.
     */
    private static final Set<String> TYPES = Set.of("java.io.InputStream", "java.io.BufferedInputStream", "java.io.ByteArrayInputStream",
            "java.io.DataInputStream", "java.io.Reader", "java.io.BufferedReader", "java.io.InputStreamReader", "java.io.IOException",
            "java.io.EOFException", "java.io.FileNotFoundException", "java.io.UncheckedIOException", "java.io.UTFDataFormatException",
            "java.nio.ByteBuffer", "java.nio.BufferUnderflowException",
            "java.lang.reflect.Type", "java.lang.reflect.ParameterizedType", "java.lang.reflect.TypeVariable",
            "javax.xml.datatype.XMLGregorianCalendar", "javax.xml.datatype.Duration", "javax.xml.datatype.DatatypeConstants",
            "javax.xml.datatype.DatatypeConstants$Field",
            "javax.xml.XMLConstants", "javax.xml.parsers.ParserConfigurationException", "org.xml.sax.SAXException",
            "org.w3c.dom.Document", "org.w3c.dom.Element", "org.w3c.dom.Node", "org.w3c.dom.NodeList",
            "org.w3c.dom.Attr", "org.w3c.dom.NamedNodeMap");

    /** Types of which only these members may be used: others of theirs find a class or member by its name, open a URL, or end the JVM. */
    private static final Map<Class<?>, Set<String>> MEMBERS = Map.of(
            Class.class, Set.of("cast", "getClassLoader", "getDeclaringClass", "getEnumConstants", "getName", "getResourceAsStream",
                    "getSimpleName", "getTypeName", "getTypeParameters", "isInstance"),
            ClassLoader.class, Set.of("getResource", "getResources", "getResourceAsStream"),
            System.class, Set.of("arraycopy", "getLogger", "identityHashCode"),
            DocumentBuilderFactory.class, Set.of("newDefaultInstance", "newDocumentBuilder", "setAttribute", "setExpandEntityReferences",
                    "setFeature", "setNamespaceAware", "setXIncludeAware"),
            DocumentBuilder.class, Set.of("parse(java.io.InputStream)"),
            DatatypeFactory.class, Set.of("newDefaultInstance", "newDuration", "newXMLGregorianCalendar"));

    /**
     * A class that may use more, by a pattern of its name (the classes nested in it included).
     *
     * @param uses packages, types, or members of the {@link #MEMBERS}
     */
    private record Exemption(String className, Set<String> uses, String reason) {

        boolean covers(JavaClass type) {
            return type.getName().matches(PRAECEPTA.replace(".", "\\.") + className + "(\\$.*)?");
        }
    }

    private static final List<Exemption> EXEMPTIONS = List.of(
            new Exemption("engine\\.TypedDecisions", Set.of("java.util.ServiceLoader"),
                    "finds the typed decisions the build plugins generated, and no function (#191)"),
            new Exemption("integration\\.TableLocations", Set.of("java.net", "java.nio.file", "java.nio.file.spi", "java.util.jar"),
                    "finds the files and resources of the locations the application's settings name"),
            new Exemption("integration\\.TableSource", Set.of("java.net", "java.nio.file"), "reads a file or resource that TableLocations found"),
            new Exemption("spring\\.DecisionsRegistrar", Set.of("java.net.URL"),
                    "opens the resources Spring found for the locations the application's settings name, by their URL"),
            new Exemption("spring\\.ApplicationFunctions", Set.of("java.net.URL", "java.lang.reflect.Method"),
                    "counts the parameters of the @Bean method that Spring found for the application's Java functions, and names the files that "
                            + "set their list (#250)"),
            new Exemption("camunda7\\.DmnXml", Set.of("org.xml.sax.helpers.DefaultHandler",
                    "javax.xml.parsers.DocumentBuilder.setErrorHandler"), "keeps the JDK's parser from printing a file's errors, by a handler "
                            + "that does nothing"),
            new Exemption("camunda7\\.Main", Set.of("java.nio.file", "java.nio.file.attribute", "java.io.PrintStream", "java.lang.System.out",
                    "java.lang.System.err", "java.lang.System.exit"),
                    "the command, which converts the file that it is given, writes the one it is told to and ends with an exit code; an "
                            + "application calls Camunda7Converter, which has none of it"),
            new Exemption("micronaut5?\\..*\\$Exec", Set.of("java.lang.reflect.Method"),
                    "generated by Micronaut's annotation processor, for a bean's methods"),
            new Exemption("micronaut5\\..*\\$Definition", Set.of("java.lang.Class.isAssignableFrom"),
                    "generated by Micronaut 5's annotation processor, to compare a bean's type with the one asked for"),
            new Exemption("compiler\\..*", Set.of("java.nio.file"), "runs in a build, which names the files"));

    /** A type or member of the JDK that a class uses without being allowed to, and where. */
    private record Use(String packageName, String type, String name, String where) {

        boolean allowedBy(Exemption exemption) {
            return Stream.of(packageName, type, name).anyMatch(exemption.uses()::contains);
        }

        @Override
        public String toString() {
            return name + ": " + where;
        }
    }

    private static final Set<String> JDK = ModuleFinder.ofSystem().findAll().stream()
            .flatMap(module -> module.descriptor().packages().stream()).collect(toUnmodifiableSet());

    /** Everything of the JDK that a class uses beyond the lists. */
    private static List<Use> uses(JavaClass user) {
        var uses = new ArrayList<Use>();
        for (var dependency : user.getDirectDependenciesFromSelf()) {
            var type = dependency.getTargetClass().getBaseComponentType();
            if (JDK.contains(type.getPackageName()) && !allowed(type)) {
                uses.add(new Use(type.getPackageName(), type.getName(), type.getName(), dependency.getDescription()));
            }
        }
        for (var access : user.getAccessesFromSelf()) {
            MEMBERS.forEach((type, members) -> {
                if (access.getTargetOwner().isAssignableTo(type) && !members.contains(access.getName()) && !members.contains(signature(access))) {
                    uses.add(new Use(type.getPackageName(), type.getName(), type.getName() + "." + access.getName(), access.getDescription()));
                }
            });
        }
        return uses;
    }

    private static boolean allowed(JavaClass type) {
        var topLevel = type.getName().replaceAll("\\$.*", "");
        return PACKAGES.contains(type.getPackageName()) && !NOT_OF_THE_PACKAGES.contains(topLevel) || TYPES.contains(type.getName())
                || MEMBERS.keySet().stream().anyMatch(type::isEquivalentTo);
    }

    /** A member as {@code parse(java.io.InputStream)}. */
    private static String signature(JavaAccess<?> access) {
        return access.getTarget().getFullName().substring(access.getTargetOwner().getName().length() + 1);
    }

    private static JavaClasses module;

    @BeforeAll
    static void readTheCompiledClassesOfTheModule() {
        module = new ClassFileImporter().importPath(Path.of(System.getProperty("basedir", ""), "target", "classes"));
        assertFalse(module.isEmpty(), "the module has no compiled classes in target/classes");
    }

    @Test
    void the_module_uses_only_what_is_allowed() {
        var beyond = module.stream().flatMap(type -> uses(type).stream()
                .filter(use -> EXEMPTIONS.stream().noneMatch(exemption -> exemption.covers(type) && use.allowedBy(exemption))))
                .map(Use::toString).sorted().toList();

        assertEquals("", String.join("\n", beyond));
    }

    @Test
    void an_exemption_that_is_no_longer_needed_goes() {
        for (var exemption : EXEMPTIONS) {
            var classes = module.stream().filter(exemption::covers).toList();
            var used = classes.stream().flatMap(type -> uses(type).stream()).flatMap(use -> Stream.of(use.packageName(), use.type(), use.name()))
                    .collect(toSet());
            used.retainAll(exemption.uses());
            assertEquals(classes.isEmpty() ? Set.of() : exemption.uses(), used, exemption.className());
        }
    }

    /** An exemption may let a class name a method or constructor, which Spring or Micronaut found, but no class may call it. */
    @Test
    void no_class_calls_what_reflection_found_whatever_its_exemption() {
        assertEquals(List.of(), module.stream().flatMap(type -> reflectiveCalls(type).stream()).toList());

        var reflection = new ClassFileImporter().importClass(Reflection.class);
        assertEquals(List.of("java.lang.reflect.Constructor.newInstance", "java.lang.reflect.Method.invoke"),
                reflectiveCalls(reflection).stream().sorted().toList());
    }

    private static List<String> reflectiveCalls(JavaClass user) {
        return user.getAccessesFromSelf().stream().filter(access -> Set.of("invoke", "newInstance").contains(access.getName())
                && access.getTargetOwner().getPackageName().equals("java.lang.reflect"))
                .map(access -> access.getTargetOwner().getName() + "." + access.getName()).toList();
    }

    /** A test that passes has seen nothing, which one that sees nothing does too: this shows what it sees. */
    @ParameterizedTest
    @MethodSource
    void each_way_around_the_rules_is_found(Class<?> offender, Set<String> uses) {
        assertEquals(uses, uses(new ClassFileImporter().importClass(offender)).stream().map(Use::name).collect(toSet()));
    }

    static List<Arguments> each_way_around_the_rules_is_found() {
        return List.of(
                Arguments.of(Reflection.class, Set.of("java.lang.Class.getDeclaredConstructor", "java.lang.invoke.MethodHandles",
                        "java.lang.invoke.MethodHandles$Lookup", "java.lang.invoke.MethodHandle", "java.lang.invoke.MethodType",
                        "java.lang.reflect.Constructor", "java.lang.reflect.Method", "java.lang.reflect.Proxy")),
                Arguments.of(CodeByName.class, Set.of("java.lang.Class.forName", "java.lang.ClassLoader.loadClass", "java.util.ResourceBundle",
                        "java.util.ServiceLoader", "javax.xml.parsers.DocumentBuilderFactory.newInstance",
                        "javax.xml.datatype.DatatypeFactory.newInstance", "java.lang.System.load")),
                Arguments.of(CodeByAMethodReference.class, Set.of("java.lang.Class.forName")),
                Arguments.of(DefinesAClass.class, Set.of("java.lang.ClassLoader.<init>", "java.lang.ClassLoader.defineClass")),
                Arguments.of(Network.class, Set.of("java.net.URI", "java.net.URL", "java.nio.channels.SocketChannel",
                        "javax.net.SocketFactory", "javax.net.ssl.SSLSocketFactory", "javax.xml.parsers.DocumentBuilder.parse")),
                Arguments.of(FilesByName.class, Set.of("java.io.File", "java.io.FileInputStream", "java.io.FileOutputStream", "java.io.FileReader",
                        "java.io.FileWriter", "java.io.PrintStream", "java.io.PrintWriter", "java.io.RandomAccessFile", "java.nio.file.Files",
                        "java.nio.file.Path", "java.util.Formatter", "java.util.Scanner", "java.util.jar.JarFile", "java.util.logging.FileHandler",
                        "java.util.zip.ZipFile")),
                Arguments.of(Processes.class, Set.of("java.lang.ProcessBuilder", "java.lang.ProcessHandle", "java.lang.Runtime",
                        "java.lang.System.exit")),
                Arguments.of(Deserialization.class, Set.of("java.io.ObjectInputStream")));
    }

    // ---- classes that break the rules: read, never run ----------------------------------------------

    private static final class Reflection {
        static Object handle(Class<?> type) throws Throwable {
            return MethodHandles.lookup().findStatic(type, "run", MethodType.methodType(void.class)).invoke();
        }

        static Object method(Method method) throws ReflectiveOperationException {
            return method.invoke(null);
        }

        static Object proxy(ClassLoader loader) {
            return java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[] {Runnable.class}, (proxy, method, arguments) -> null);
        }

        static Object constructor(Class<?> type) throws ReflectiveOperationException {
            return type.getDeclaredConstructor().newInstance();
        }
    }

    private static final class CodeByName {
        static Object ofAClass(String name) throws ClassNotFoundException {
            return Class.forName(name);
        }

        static Object ofALoader(String name) throws ClassNotFoundException {
            return Thread.currentThread().getContextClassLoader().loadClass(name);
        }

        static Object ofAService(Class<?> type) {
            return ServiceLoader.load(type).findFirst();
        }

        static Object ofABundle(String name) {
            return ResourceBundle.getBundle(name);
        }

        static Object ofAParser(String name) {
            return DocumentBuilderFactory.newInstance(name, null);
        }

        static Object ofADatatypeFactory() throws Exception {
            return DatatypeFactory.newInstance();
        }

        static void ofALibrary(String file) {
            System.load(file);
        }
    }

    private interface Loading {
        Class<?> load(String name) throws ClassNotFoundException;
    }

    private static final class CodeByAMethodReference {
        static Loading run() {
            return Class::forName;
        }
    }

    private static final class DefinesAClass extends ClassLoader {
        Class<?> run(byte[] code) {
            return defineClass(null, code, 0, code.length);
        }
    }

    private static final class Network {
        static InputStream url(String address) throws IOException {
            return URI.create(address).toURL().openStream();
        }

        static Object channel() throws IOException {
            return SocketChannel.open();
        }

        static Object socket(String host) throws IOException {
            return SSLSocketFactory.getDefault().createSocket(host, 443);
        }

        static Object document(DocumentBuilder parser, String uri) throws IOException, org.xml.sax.SAXException {
            return parser.parse(uri);
        }
    }

    private static final class FilesByName {
        static String path(String file) throws IOException {
            return Files.readString(Path.of(file));
        }

        static boolean file(String file) {
            return new File(file).delete();
        }

        static List<Object> opened(String file) throws IOException {
            return List.of(new FileInputStream(file), new FileOutputStream(file), new FileReader(file), new FileWriter(file),
                    new RandomAccessFile(file, "r"), new PrintWriter(file), new PrintStream(file), new Formatter(file), new Scanner(file),
                    new ZipFile(file), new JarFile(file), new FileHandler(file));
        }
    }

    private static final class Processes {
        static Object started(String command) throws IOException {
            return new ProcessBuilder(command).start();
        }

        static Object run(String[] command) throws IOException {
            return Runtime.getRuntime().exec(command);
        }

        static boolean ended(long pid) {
            return ProcessHandle.of(pid).map(ProcessHandle::destroyForcibly).orElse(false);
        }

        /** In a lambda, as its code is a method of its own. */
        static Runnable exit() {
            return () -> System.exit(1);
        }
    }

    private static final class Deserialization {
        static Object run(InputStream in) throws IOException, ClassNotFoundException {
            return new ObjectInputStream(in).readObject();
        }
    }
}
