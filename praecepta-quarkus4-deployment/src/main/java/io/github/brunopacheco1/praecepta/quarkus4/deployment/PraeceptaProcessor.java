/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import io.github.brunopacheco1.praecepta.compiler.ExternalFunctionList;
import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.github.brunopacheco1.praecepta.engine.TypedDecisions;
import io.github.brunopacheco1.praecepta.engine.ValidationReport.Severity;
import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.integration.Decision;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.github.brunopacheco1.praecepta.integration.DecisionsLoader;
import io.github.brunopacheco1.praecepta.integration.TableLocations.Location;
import io.github.brunopacheco1.praecepta.integration.TableSource;
import io.github.brunopacheco1.praecepta.quarkus4.DecisionsWithFunctions;
import io.github.brunopacheco1.praecepta.quarkus4.PraeceptaDecisions;
import io.github.brunopacheco1.praecepta.quarkus4.deployment.ExternalFunctionMethods.Found;
import io.github.brunopacheco1.praecepta.quarkus4.deployment.PraeceptaTablesBuildItem.Table;
import io.quarkus.arc.SyntheticCreationalContext;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem.ExtendedBeanConfigurator;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.ApplicationArchivesBuildItem;
import io.quarkus.deployment.builditem.ArchiveRootBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.HotDeploymentWatchedFileBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourcePatternsBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ServiceProviderBuildItem;
import io.quarkus.deployment.pkg.builditem.CurateOutcomeBuildItem;
import io.quarkus.gizmo2.Const;
import io.quarkus.gizmo2.desc.MethodDesc;
import io.quarkus.paths.PathTree;
import io.smallrye.common.annotation.Identifier;
import io.smallrye.config.SmallRyeConfig;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.ConfigProvider;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.ClassType;
import org.jboss.jandex.DotName;
import org.jboss.jandex.ParameterizedType;
import org.jboss.jandex.Type;
import org.jboss.logging.Logger;

/**
 * The extension's build steps: find the DMN files, compile the declared Excel and CSV tables, validate
 * everything and fail the build on the configured issues, then hand the validated DMN to the runtime as
 * beans. The design is shared with the Spring Boot and Micronaut integrations (docs/INTEGRATIONS.md).
 */
public class PraeceptaProcessor {

    /** The feature's name in Quarkus' startup log. */
    static final String FEATURE = "praecepta";

    /** The prefix of the extension's settings, as messages name them. */
    static final String PREFIX = "quarkus.praecepta";

    /** Where the validated DMN documents go in the application, one resource per table. */
    static final String RESOURCES = "META-INF/praecepta/tables/";

    private static final Logger LOG = Logger.getLogger(PraeceptaProcessor.class);

    private static final DotName ENGINE = DotName.createSimple(PraeceptaEngine.class);
    private static final Type TEXT_MAP = ParameterizedType.create(DotName.createSimple(Map.class),
            new Type[] {ClassType.create(String.class), ClassType.create(String.class)}, null);

    /** {@code PraeceptaEngine<Map<String, String>, Map<String, String>>}, the type of every engine bean. */
    static final Type ENGINE_TYPE = ParameterizedType.create(ENGINE, new Type[] {TEXT_MAP, TEXT_MAP}, null);

    /** The name of the service whose value is the application's {@link Decisions}. */
    private static final String DECISIONS_SERVICE = "io.github.brunopacheco1.praecepta.decisions";
    /** The prefix of the name of the service whose value is a decision's engine, followed by its position. */
    private static final String ENGINE_SERVICE = "io.github.brunopacheco1.praecepta.engine.";
    /** The name of the service whose value is the typed decisions by name; each one's is this followed by its position (#191). */
    private static final String TYPED_SERVICE = "io.github.brunopacheco1.praecepta.typed";

    private static final MethodDesc LOAD_WITH_FUNCTIONS = MethodDesc.of(DecisionsWithFunctions.class, "load", Decisions.class, List.class,
            List.class, ExternalFunctions.class);
    private static final MethodDesc ENGINE_WITH_FUNCTIONS = MethodDesc.of(DecisionsWithFunctions.class, "engine", PraeceptaEngine.class,
            SyntheticCreationalContext.class, String.class);

    @BuildStep
    FeatureBuildItem registerFeature() {
        return new FeatureBuildItem(FEATURE);
    }

    /**
     * Finds, compiles and validates the tables. Every problem is listed at once, as one
     * {@link DecisionsException}, which fails the build (and shows on dev mode's error page).
     */
    @BuildStep
    PraeceptaTablesBuildItem validate(PraeceptaBuildTimeConfig config, ApplicationArchivesBuildItem archives, ArchiveRootBuildItem application,
            CurateOutcomeBuildItem curateOutcome, BuildProducer<HotDeploymentWatchedFileBuildItem> watched,
            BuildProducer<ExternalFunctionsBuildItem> functions) {
        var tables = new TreeMap<String, Table>();
        var problems = new ArrayList<String>();
        var classPath = classPath(archives, curateOutcome);
        var listed = ExternalFunctionsSetting.read(ConfigProvider.getConfig().unwrap(SmallRyeConfig.class),
                ownConfiguration(application, curateOutcome));
        var declared = compileDeclaredTables(config, listed.map(ExternalFunctionsSetting::list).orElse(null), projectDirectory(curateOutcome),
                watched, problems);
        var warnings = unlistedFunctions(declared, config.failOn(), problems);
        var distinct = DeclaredTables.distinct(declared);
        var finder = new TableFinder(classPath);
        var loader = new DecisionsLoader(PREFIX, config.locations().orElse(null), config.failOn());
        listed.ifPresent(setting -> allow(setting, loader, classPath, functions, problems));
        var decisions = loader
                .declared(distinct.stream().map(compiled -> source(compiled.table())).toList(), problems)
                .load(location -> {
                    var matches = finder.find(location);
                    watch(location, matches, watched);
                    matches.forEach(table -> tables.putIfAbsent(table.location(), table));
                    return matches.stream().map(PraeceptaProcessor::source).toList();
                }, new DecisionsLoader.Log() {
                    @Override
                    public void info(String message) {
                        LOG.info(message);
                    }

                    @Override
                    public void warn(String message) {
                        LOG.warn(message);
                    }
                });
        warnings.forEach(LOG::warn);
        declared.forEach(compiled -> DeclaredTables.notLoaded(compiled, decisions.names()).ifPresent(LOG::warn));
        // as the loader has them: what the locations find, and the declared tables of other files
        var all = new ArrayList<>(tables.values());
        distinct.stream().map(DeclaredTables.Compiled::table).filter(table -> !tables.containsKey(table.location())).forEach(all::add);
        all.sort(Comparator.comparing(Table::location));
        return new PraeceptaTablesBuildItem(List.copyOf(all), decisions);
    }

    /**
     * Lets the models call the functions of a list, and adds to {@code problems} what is wrong with it. While the application is
     * built the models are checked with functions that are never called; the beans get the methods found.
     */
    private static void allow(ExternalFunctionsSetting listed, DecisionsLoader loader, List<PathTree> classPath,
            BuildProducer<ExternalFunctionsBuildItem> functions, List<String> problems) {
        problems.addAll(listed.problems());
        try {
            functions.produce(new ExternalFunctionsBuildItem(new ExternalFunctionMethods(classPath).find(listed.wellFormed())));
        } catch (DecisionsException e) {
            problems.addAll(e.problems());
        }
        loader.externalFunctions(listed.list().uncalled()).externalFunctionsSetIn(List.of(), List.of(listed.source()));
    }

    /**
     * The warnings of the Java functions that a declared table's file defines and the application does not list. A table's DMN
     * no longer has them, so {@link DecisionsLoader} does not see them; as it does, those as severe as {@code fail-on} are
     * problems.
     */
    private static List<String> unlistedFunctions(List<DeclaredTables.Compiled> declared, String failOn, List<String> problems) {
        var severity = severity(failOn);
        var warnings = new ArrayList<String>();
        for (var compiled : declared) {
            for (var issue : compiled.unlisted()) {
                var message = compiled.setting() + ": " + issue;
                if (severity != null && issue.severity().compareTo(severity) >= 0) {
                    problems.add("%s%n  To let models call a Java function, add it to %s.".formatted(message, ExternalFunctionsSetting.NAME));
                } else {
                    warnings.add(message);
                }
            }
        }
        return warnings;
    }

    /** What {@code fail-on} says; ERROR where it says nothing that it may, which {@link DecisionsLoader} reports. */
    private static Severity severity(String failOn) {
        try {
            return Severity.failOn(failOn);
        } catch (IllegalArgumentException e) {
            return Severity.ERROR;
        }
    }

    /**
     * What sets the application's own settings: its files, in a test the test's too, and the directories it is built in. The files
     * are in directories, or in the jar that Quarkus was given; the root of {@link ApplicationArchivesBuildItem} is inside that jar.
     */
    private static OwnConfiguration ownConfiguration(ArchiveRootBuildItem application, CurateOutcomeBuildItem curateOutcome) {
        return new OwnConfiguration(application.getResolvedPaths().stream().toList(),
                List.of(projectDirectory(curateOutcome), Path.of("")));
    }

    private static TableSource source(Table table) {
        return TableSource.of(table.location(), table.dmn());
    }

    /**
     * Dev mode restarts the application when a table changes: for a class path pattern, when a matching resource
     * changes or one is added; for a {@code file:} pattern, when one of the files it found changes (a file added
     * there needs a manual restart, as Quarkus watches files, not directories).
     */
    private static void watch(Location location, List<Table> matches, BuildProducer<HotDeploymentWatchedFileBuildItem> watched) {
        if (location.classpath()) {
            watched.produce(HotDeploymentWatchedFileBuildItem.builder().setLocationPredicate(location::matches).build());
        } else {
            matches.forEach(table -> watched.produce(new HotDeploymentWatchedFileBuildItem(table.location())));
        }
    }

    /**
     * Writes the validated DMN into the application and registers the beans: the application's
     * {@link Decisions}, and one engine per decision table, qualified by the decision's name (a literal expression
     * of a decision model, or a table that only its model evaluates, has none: it is evaluated through {@code Decisions}, as every
     * decision of a model is).
     *
     * <p>Each bean's value is a service ({@link ServiceRegistrar}, which replaces Quarkus 3's bytecode recorders),
     * started at static init: at startup on the JVM, and while the image is built for a native executable. A service's
     * action is recorded as bytecode, so it captures only immutable lists and strings, and calls the runtime module.
     */
    @BuildStep
    void beans(PraeceptaTablesBuildItem validated, Optional<ExternalFunctionsBuildItem> functions, ServiceRegistrar services,
            BuildProducer<GeneratedResourceBuildItem> resources, BuildProducer<NativeImageResourceBuildItem> nativeResources,
            BuildProducer<SyntheticBeanBuildItem> beans, BuildProducer<ServiceProviderBuildItem> providers,
            BuildProducer<NativeImageResourcePatternsBuildItem> resourcePatterns) {
        var tables = tableResources(validated, resources, nativeResources);
        if (functions.isPresent()) {
            beansWithFunctions(validated, functions.get().functions(), tables, beans);
            typedBeans(services, beans, providers, resourcePatterns);
            return;
        }
        // the start action is recorded with what it captures, which must be types the application can load
        var tableLocations = tables.locations();
        var tableResources = tables.names();
        services.forService(Decisions.class, DECISIONS_SERVICE).atPhase(Phase.STATIC_INIT)
                .onStart(context -> PraeceptaDecisions.load(tableLocations, tableResources));
        beans.produce(SyntheticBeanBuildItem.configure(Decisions.class)
                .scope(Singleton.class)
                .unremovable()
                .startup()
                .serviceValue(Decisions.class, DECISIONS_SERVICE)
                .done());
        mapEngines(validated, services, beans);
        typedBeans(services, beans, providers, resourcePatterns);
    }

    /**
     * The same beans where the application lists the Java functions that models may call, even none. Their creators are bytecode
     * that calls the functions directly ({@link ExternalFunctionCalls}), which a service's action cannot hold. So the tables are
     * read when the application starts, and in a native executable too, rather than at static init.
     */
    private static void beansWithFunctions(PraeceptaTablesBuildItem validated, List<Found> functions, TableResources tables,
            BuildProducer<SyntheticBeanBuildItem> beans) {
        beans.produce(SyntheticBeanBuildItem.configure(Decisions.class)
                .scope(Singleton.class)
                .unremovable()
                .startup()
                // the application's class loader has it, as it calls the application's classes
                .forceApplicationClass()
                .creator(bean -> {
                    var code = bean.createMethod();
                    code.return_(code.invokeStatic(LOAD_WITH_FUNCTIONS, code.listOf(tables.locations(), Const::of),
                            code.listOf(tables.names(), Const::of), ExternalFunctionCalls.write(code, functions)));
                })
                .done());
        for (var name : engineNames(validated)) {
            beans.produce(engineBean(name)
                    .addInjectionPoint(ClassType.create(Decisions.class))
                    .creator(bean -> {
                        var code = bean.createMethod();
                        code.return_(code.invokeStatic(ENGINE_WITH_FUNCTIONS, bean.syntheticCreationalContext(), Const.of(name)));
                    })
                    .done());
        }
    }

    /**
     * The names of the decisions that have an engine: the decision tables, but for one that only its model evaluates. It and a
     * literal expression are evaluated through {@code Decisions}.
     */
    private static List<String> engineNames(PraeceptaTablesBuildItem validated) {
        return validated.decisions().all().stream().filter(decision -> decision.engine() != null).map(Decision::name).toList();
    }

    /** The bean of a decision's engine, qualified by the decision's name, without what creates it. */
    private static ExtendedBeanConfigurator engineBean(String name) {
        return SyntheticBeanBuildItem.create(PraeceptaEngine.class)
                .addType(ENGINE_TYPE)
                .addQualifier(AnnotationInstance.builder(Identifier.class).value(name).build())
                .addQualifier(AnnotationInstance.builder(Named.class).value(name).build())
                .scope(Singleton.class)
                .unremovable();
    }

    /**
     * A bean of each decision table's engine, qualified by the decision's name, whose value is a service of its own: a
     * decision's name may hold any character.
     */
    private static void mapEngines(PraeceptaTablesBuildItem validated, ServiceRegistrar services, BuildProducer<SyntheticBeanBuildItem> beans) {
        int engines = 0;
        for (var name : engineNames(validated)) {
            // a service name of its own per engine, as a decision's name may hold any character; registered as an
            // Object, as a service's type cannot be generic: the bean, of the engine's types, takes its value as it is
            var service = ENGINE_SERVICE + engines++;
            services.forService(Object.class, service).atPhase(Phase.STATIC_INIT).require(Decisions.class, DECISIONS_SERVICE)
                    .onStart((context, all) -> all.engine(name));
            beans.produce(engineBean(name).serviceValue(Object.class, service).done());
        }
    }

    /**
     * Writes each validated table as a resource of the application ({@code RESOURCES}0.dmn...), included in a native
     * image, and gives where each came from and its resource, in the same order.
     */
    private static TableResources tableResources(PraeceptaTablesBuildItem validated, BuildProducer<GeneratedResourceBuildItem> resources,
            BuildProducer<NativeImageResourceBuildItem> nativeResources) {
        var locations = new ArrayList<String>();
        var names = new ArrayList<String>();
        var tables = validated.tables();
        for (int i = 0; i < tables.size(); i++) {
            var name = RESOURCES + i + ".dmn";
            resources.produce(new GeneratedResourceBuildItem(name, tables.get(i).dmn()));
            locations.add(tables.get(i).location());
            names.add(name);
        }
        if (!names.isEmpty()) {
            nativeResources.produce(new NativeImageResourceBuildItem(names));
        }
        return new TableResources(List.copyOf(locations), List.copyOf(names));
    }

    /** Where each validated table came from, and the resource holding its DMN, in the same order. */
    private record TableResources(List<String> locations, List<String> names) {
    }

    /**
     * The typed decisions the build plugins compiled, listed in {@code META-INF/services} ({@link TypedDecisions}),
     * found with the application's class loader while it is built: each a bean of its generic type, and a decision
     * table's typed engine too, qualified by the decision's name (#191). Their values are loaded again at static init,
     * by a service as the map engines are; for a native image, the services file and the DMN resources the generated
     * classes read are included.
     */
    private static void typedBeans(ServiceRegistrar services, BuildProducer<SyntheticBeanBuildItem> beans,
            BuildProducer<ServiceProviderBuildItem> providers, BuildProducer<NativeImageResourcePatternsBuildItem> resourcePatterns) {
        var typed = TypedDecisions.load(Thread.currentThread().getContextClassLoader());
        if (typed.isEmpty()) {
            return;
        }
        providers.produce(ServiceProviderBuildItem.allProvidersFromClassPath(TypedDecisions.class.getName()));
        resourcePatterns.produce(NativeImageResourcePatternsBuildItem.builder().includeGlobs(TypedBeans.resourceGlobs(typed)).build());
        services.forService(Object.class, TYPED_SERVICE).atPhase(Phase.STATIC_INIT).onStart(context -> PraeceptaDecisions.typed());
        int i = 0;
        for (var decision : typed) {
            var name = decision.name();
            var service = TYPED_SERVICE + "." + i++;
            services.forService(Object.class, service).atPhase(Phase.STATIC_INIT).require(Object.class, TYPED_SERVICE)
                    .onStart((context, all) -> PraeceptaDecisions.typedDecision(all, name));
            beans.produce(TypedBeans.bean(TypedDecision.class, decision.type(), name).serviceValue(Object.class, service).done());
            if (decision.engineType().isPresent()) {
                var engineService = service + ".engine";
                services.forService(Object.class, engineService).atPhase(Phase.STATIC_INIT).require(Object.class, TYPED_SERVICE)
                        .onStart((context, all) -> PraeceptaDecisions.typedEngine(all, name));
                beans.produce(TypedBeans.bean(PraeceptaEngine.class, decision.engineType().get(), name)
                        .serviceValue(Object.class, engineService).done());
            }
        }
    }

    /**
     * Compiles the Excel and CSV tables declared under {@code quarkus.praecepta.tables}, adding their mistakes to {@code problems}.
     *
     * @param functions the Java functions that models may call; null without a list
     */
    private static List<DeclaredTables.Compiled> compileDeclaredTables(PraeceptaBuildTimeConfig config, ExternalFunctionList functions,
            Path projectDirectory, BuildProducer<HotDeploymentWatchedFileBuildItem> watched, List<String> problems) {
        var tables = new ArrayList<DeclaredTables.Compiled>();
        // a declared DMN file compiled as its decision table alone, as its model uses what Praecepta does not evaluate: once per file
        var logged = new HashSet<String>();
        for (var entry : config.tables().entrySet()) {
            entry.getValue().source().ifPresent(source -> watched.produce(new HotDeploymentWatchedFileBuildItem(
                    DeclaredTables.resolve(source, projectDirectory).toString())));
            try {
                tables.add(DeclaredTables.compile(entry.getKey(), entry.getValue(), projectDirectory, functions, line -> {
                    if (logged.add(line)) {
                        LOG.info(line);
                    }
                }));
            } catch (IllegalArgumentException e) {
                problems.add(e.getMessage());
            }
        }
        return tables;
    }

    /**
     * The application's class path: its own classes and resources, the other application archives (indexed
     * dependencies, and archives added to the build), then every runtime dependency, each root once.
     */
    private static List<PathTree> classPath(ApplicationArchivesBuildItem archives, CurateOutcomeBuildItem curateOutcome) {
        var seen = new HashSet<Path>();
        var trees = new ArrayList<PathTree>();
        for (var archive : archives.getAllArchives()) {
            for (var root : archive.getResolvedPaths()) {
                if (seen.add(root)) {
                    trees.add(PathTree.ofDirectoryOrArchive(root));
                }
            }
        }
        for (var dependency : curateOutcome.getApplicationModel().getRuntimeDependencies()) {
            var paths = dependency.getResolvedPaths();
            if (paths.stream().noneMatch(seen::contains)) {
                paths.forEach(seen::add);
                trees.add(dependency.getContentTree());
            }
        }
        return trees;
    }

    /** The project's directory, which relative table sources are resolved against; the working directory if unknown. */
    private static Path projectDirectory(CurateOutcomeBuildItem curateOutcome) {
        var module = curateOutcome.getApplicationModel().getApplicationModule();
        return module == null || module.getModuleDir() == null ? Path.of("").toAbsolutePath() : module.getModuleDir().toPath();
    }
}
