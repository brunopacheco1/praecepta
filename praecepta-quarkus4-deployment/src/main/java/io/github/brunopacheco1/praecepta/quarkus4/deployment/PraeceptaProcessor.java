/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import io.github.brunopacheco1.praecepta.engine.PraeceptaEngine;
import io.github.brunopacheco1.praecepta.engine.TypedDecision;
import io.github.brunopacheco1.praecepta.engine.TypedDecisions;
import io.github.brunopacheco1.praecepta.integration.Decisions;
import io.github.brunopacheco1.praecepta.integration.DecisionsException;
import io.github.brunopacheco1.praecepta.integration.DecisionsLoader;
import io.github.brunopacheco1.praecepta.integration.TableLocations.Location;
import io.github.brunopacheco1.praecepta.integration.TableSource;
import io.github.brunopacheco1.praecepta.quarkus4.PraeceptaDecisions;
import io.github.brunopacheco1.praecepta.quarkus4.deployment.PraeceptaTablesBuildItem.Table;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.ApplicationArchivesBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.HotDeploymentWatchedFileBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourcePatternsBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ServiceProviderBuildItem;
import io.quarkus.deployment.pkg.builditem.CurateOutcomeBuildItem;
import io.quarkus.paths.PathTree;
import io.smallrye.common.annotation.Identifier;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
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

    @BuildStep
    FeatureBuildItem registerFeature() {
        return new FeatureBuildItem(FEATURE);
    }

    /**
     * Finds, compiles and validates the tables. Every problem is listed at once, as one
     * {@link DecisionsException}, which fails the build (and shows on dev mode's error page).
     */
    @BuildStep
    PraeceptaTablesBuildItem validate(PraeceptaBuildTimeConfig config, ApplicationArchivesBuildItem archives,
            CurateOutcomeBuildItem curateOutcome, BuildProducer<HotDeploymentWatchedFileBuildItem> watched) {
        var tables = new TreeMap<String, Table>();
        var problems = new ArrayList<String>();
        var declared = compileDeclaredTables(config, projectDirectory(curateOutcome), watched, problems);
        var finder = new TableFinder(classPath(archives, curateOutcome));
        var decisions = new DecisionsLoader(PREFIX, config.locations().orElse(null), config.failOn())
                .declared(declared.stream().map(PraeceptaProcessor::source).toList(), problems)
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
        declared.forEach(table -> tables.putIfAbsent(table.location(), table));
        return new PraeceptaTablesBuildItem(List.copyOf(tables.values()), decisions);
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
    void beans(PraeceptaTablesBuildItem validated, ServiceRegistrar services, BuildProducer<GeneratedResourceBuildItem> resources,
            BuildProducer<NativeImageResourceBuildItem> nativeResources, BuildProducer<SyntheticBeanBuildItem> beans,
            BuildProducer<ServiceProviderBuildItem> providers, BuildProducer<NativeImageResourcePatternsBuildItem> resourcePatterns) {
        var tables = tableResources(validated, resources, nativeResources);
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
     * A bean of each decision table's engine, qualified by the decision's name, whose value is a service of its own: a
     * decision's name may hold any character. A literal expression of a decision model, or a table that only its
     * model evaluates, has none: it is evaluated through {@code Decisions}.
     */
    private static void mapEngines(PraeceptaTablesBuildItem validated, ServiceRegistrar services, BuildProducer<SyntheticBeanBuildItem> beans) {
        int engines = 0;
        for (var decision : validated.decisions().all()) {
            if (decision.engine() == null) {
                continue; // a literal expression, or a table only its model evaluates: evaluated through Decisions
            }
            var name = decision.name();
            // a service name of its own per engine, as a decision's name may hold any character; registered as an
            // Object, as a service's type cannot be generic: the bean, of the engine's types, takes its value as it is
            var service = ENGINE_SERVICE + engines++;
            services.forService(Object.class, service).atPhase(Phase.STATIC_INIT).require(Decisions.class, DECISIONS_SERVICE)
                    .onStart((context, all) -> all.engine(name));
            beans.produce(SyntheticBeanBuildItem.create(PraeceptaEngine.class)
                    .addType(ENGINE_TYPE)
                    .addQualifier(AnnotationInstance.builder(Identifier.class).value(name).build())
                    .addQualifier(AnnotationInstance.builder(Named.class).value(name).build())
                    .scope(Singleton.class)
                    .unremovable()
                    .serviceValue(Object.class, service)
                    .done());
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

    /** Compiles the Excel and CSV tables declared under {@code quarkus.praecepta.tables}, adding their mistakes to {@code problems}. */
    private static List<Table> compileDeclaredTables(PraeceptaBuildTimeConfig config, Path projectDirectory,
            BuildProducer<HotDeploymentWatchedFileBuildItem> watched, List<String> problems) {
        var tables = new ArrayList<Table>();
        // a declared DMN file compiled as its decision table alone, as its model uses what Praecepta does not evaluate: once per file
        var logged = new HashSet<String>();
        for (var entry : config.tables().entrySet()) {
            entry.getValue().source().ifPresent(source -> watched.produce(new HotDeploymentWatchedFileBuildItem(
                    DeclaredTables.resolve(source, projectDirectory).toString())));
            try {
                tables.add(DeclaredTables.compile(entry.getKey(), entry.getValue(), projectDirectory, line -> {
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
