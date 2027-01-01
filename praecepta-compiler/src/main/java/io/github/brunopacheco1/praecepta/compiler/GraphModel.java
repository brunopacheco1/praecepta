/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.compiler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.DecisionGraph;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.dmn.DmnReader;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/**
 * What the generated classes of a decision model compiled as a decision requirements graph hold, in any
 * {@link Language}, for a model {@code Credit} whose decisions are {@code Risk Category} and {@code Monthly Limit}: the
 * model class ({@code CreditModel}), which holds a class for each structured input data ({@code CreditModel.Loan}), and
 * per decision its class ({@code MonthlyLimit}), the input data it needs, directly or through the decisions it requires
 * ({@code MonthlyLimitInput}), and the type of its value, a class of its own ({@code PricingOutput}) when it is a context
 * or a list of contexts.
 *
 * <p>FEEL types become JVM types, written as Java names them, as follows: {@code string} a {@code String},
 * {@code number} a {@code BigDecimal}, {@code boolean} a {@code Boolean}, {@code date} a {@code LocalDate},
 * {@code date and time} a {@code TemporalAccessor} (a {@code LocalDateTime} or a {@code ZonedDateTime}, which the graph
 * tells apart by their values, not their types), {@code time} an {@code Object} (a {@code LocalTime}, an
 * {@code OffsetTime} or a {@code ZonedTime}, which share no Java type), the durations a {@code Duration} and a
 * {@code Period}, a list a {@code java.util.List}, a context a class of its components, one of no declared entries
 * ({@code typeRef="context"}) a {@code java.util.Map} of them by name, and {@code Any} an {@code Object}. Each language's
 * generator spells them its own way.
 */
final class GraphModel {

    /** How deep types nest: item definitions and components, as the reader bounds them, and the lists between them. */
    private static final int MAX_DEPTH = 2 * DmnReader.MAX_TYPE_DEPTH + 2;
    /** The JVM type of a value no closer type holds: one of any type, the null type or FEEL time, with or without a zone. */
    private static final String OBJECT = "java.lang.Object";
    /** The suffix of the name of a decision's input class. */
    private static final String INPUT = "Input";

    private final DecisionGraph graph;
    private final String sourceFile;
    private final String modelClass;
    private final Map<String, String> decisionClasses;
    private final Map<String, String> imports;
    private final Generator naming;
    private final boolean callsFunctions;

    /**
     * @param modelClass      the model class's name
     * @param decisionClasses the decisions to generate classes for, in order, each with its class's name
     * @param imports         the DMN resources of the models the model imports, relative to the model class, by namespace
     * @param naming          the generator, which names the members and says which names a nested type must not take
     * @param callsFunctions  whether the model class names {@link ExternalFunctionSources#CLASS_NAME}, whose name a class
     *                        nested in it must then not take
     */
    GraphModel(DecisionGraph graph, String sourceFile, String modelClass, Map<String, String> decisionClasses,
            Map<String, String> imports, Generator naming, boolean callsFunctions) {
        this.graph = graph;
        this.sourceFile = sourceFile;
        this.modelClass = modelClass;
        this.decisionClasses = new LinkedHashMap<>(decisionClasses);
        this.imports = new LinkedHashMap<>(imports);
        this.naming = naming;
        this.callsFunctions = callsFunctions;
    }

    /** The source file's name: {@code chain.dmn}. */
    String sourceFile() {
        return sourceFile;
    }

    /** The model class: {@code CreditModel}. */
    String modelClass() {
        return modelClass;
    }

    /** The provider of the model's typed decisions: {@code CreditModelDecisions}. */
    String providerClass() {
        return modelClass + TypedSources.PROVIDER_SUFFIX;
    }

    /** The model's name, as the DMN gives it. */
    String modelName() {
        return graph.model().name();
    }

    /** The names of all the model's decisions, compiled or not. */
    List<String> decisionNames() {
        return List.copyOf(graph.decisions());
    }

    /** The DMN resources of the models the model imports, relative to the model class, by namespace. */
    Map<String, String> imports() {
        return imports;
    }

    /** The classes of the decisions compiled, in order. */
    List<String> decisionClasses() {
        return List.copyOf(decisionClasses.values());
    }

    // ---- the model's parts ------------------------------------------------------------------------

    /**
     * An input data of the model.
     *
     * @param name its name in the model
     * @param type its type, whose classes the model class holds
     */
    record InputData(String name, Type type) {
    }

    /**
     * A decision compiled.
     *
     * @param name      its name in the model
     * @param className its class: {@code MonthlyLimit}
     * @param inputs    the input data it needs, each with its member in the input class
     * @param value     the type of its value, named after {@code <className>Output}
     * @param logic     what its logic is, for the documentation
     * @param feelType  the FEEL name of its value's type: {@code number}, {@code context<discount: number>}
     * @param table     whether its logic is a decision table, which gives null when no rule matches and it has no
     *                  default output
     */
    record Decision(String name, String className, List<Field> inputs, Type value, Logic logic, String feelType, boolean table) {

        /** The input class: {@code MonthlyLimitInput}. */
        String inputType() {
            return className + INPUT;
        }
    }

    /**
     * An input data as a member of a decision's input class.
     *
     * @param name   the input data's name in the model
     * @param member its member in the input class
     * @param type   its type
     */
    record Field(String name, String member, Type type) {
    }

    /**
     * A decision's logic, for the documentation: {@code format} with its one {@code %s} replaced by {@code code} as the
     * language's documentation marks code, or {@code format} alone when {@code code} is null.
     */
    record Logic(String format, @Nullable String code) {
    }

    /** The input data of the model, in order, with their types. */
    List<InputData> inputData() {
        var inputData = new ArrayList<InputData>();
        graph.inputData().keySet().forEach(name -> inputData.add(new InputData(name, inputType(name))));
        return inputData;
    }

    /** The decisions compiled, in order. */
    List<Decision> decisions() {
        var decisions = new ArrayList<Decision>();
        decisionClasses.forEach((decision, className) -> decisions.add(decision(decision, className)));
        return decisions;
    }

    private Decision decision(String decision, String className) {
        var output = className + "Output";
        var value = type(graph.type(decision), new Name(output, output, null), 0);
        var needed = graph.requiredInputData(decision);
        var members = JavaNames.distinct(needed, naming::member, "Decision '" + decision + "' input data", naming.language());
        var fields = new ArrayList<Field>();
        for (int i = 0; i < needed.size(); i++) {
            fields.add(new Field(needed.get(i), members.get(i), inputType(needed.get(i))));
        }
        var logic = graph.model().decision(decision).orElseThrow().logic();
        var description = switch (logic) {
            // a binding the case does not read: Java 21 needs its name; the LTS baseline after it, Java 25, has _ (#227)
            case DecisionLogic.Table(var table, var declared) -> new Logic("a decision table (hit policy %s%s)".formatted(table.hitPolicy(),
                    table.aggregation() == null ? "" : ", " + table.aggregation()), null);
            case DecisionLogic.LiteralExpression literal -> new Logic("the literal expression %s", literal.text().strip());
            default -> new Logic("a boxed expression (%s)", logic.element());
        };
        return new Decision(decision, className, fields, value, description, graph.type(decision).feelName(),
                logic instanceof DecisionLogic.Table);
    }

    /** Whether a class of the model gives a context of no declared entries, which the model class then makes a map of. */
    boolean givesEntries() {
        return Stream.concat(inputData().stream().map(InputData::type), decisions().stream().map(Decision::value)).anyMatch(GraphModel::holdsEntries);
    }

    private static boolean holdsEntries(Type type) {
        return switch (type) {
            case Simple(var javaType, var conversion) -> conversion == Conversion.ENTRIES;
            case ListOf(var element) -> holdsEntries(element);
            case Context(var name, var components) -> components.stream().anyMatch(component -> holdsEntries(component.type()));
        };
    }

    /** The type of an input data, whose classes the model class holds. */
    private Type inputType(String inputData) {
        var names = List.copyOf(graph.inputData().keySet());
        var typeNames = JavaNames.distinct(names, JavaNames::type, "Decision model '" + graph.model().name() + "' input data",
                naming.language());
        var name = nested(typeNames.get(names.indexOf(inputData)), List.of(modelClass));
        var type = Objects.requireNonNull(graph.inputData().get(inputData), "each input data has a type");
        return type(type, new Name(name, modelClass + "." + name, List.of(modelClass)), 1);
    }

    // ---- types --------------------------------------------------------------------------------------

    /**
     * Where a context's class goes.
     *
     * @param simple    its simple name
     * @param qualified its name as other classes of the package write it, in Java and Kotlin alike
     * @param enclosing the simple names of the classes it is nested in, outermost first; null for a top-level class
     */
    record Name(String simple, String qualified, @Nullable List<String> enclosing) {

        /** How deep the class nests: 0 for a top-level class. */
        int level() {
            var outer = enclosing;
            return outer == null ? 0 : outer.size();
        }
    }

    /** A value's type. */
    sealed interface Type permits Simple, ListOf, Context {

        /** Its JVM type, as Java writes it: {@code java.util.List<CreditModel.Loan>}. */
        String javaType();

        /** The contexts it holds, outermost first, each with those nested in its own class left to it. */
        List<Context> contexts();
    }

    /** How a value of the graph becomes one of a {@link Simple} type, and back. */
    enum Conversion {
        /** The graph's value as it is: the type is {@code Object}. */
        AS_IS,
        /** Cast to the type, and given back as it is. */
        CAST,
        /** A years and months duration, as a {@code Period}. */
        PERIOD,
        /** A context of no declared entries, as a map of them, and given back as it is. */
        ENTRIES
    }

    /**
     * A type with no components: a FEEL simple type, a range, a function, a context of no declared entries, {@code Any} or
     * the null type.
     *
     * @param javaType its JVM type
     */
    record Simple(String javaType, Conversion conversion) implements Type {

        @Override
        public List<Context> contexts() {
            return List.of();
        }
    }

    /** A list. */
    record ListOf(Type element) implements Type {

        @Override
        public String javaType() {
            return "java.util.List<" + element.javaType() + ">";
        }

        @Override
        public List<Context> contexts() {
            return element.contexts();
        }
    }

    /** A context: a class of its components, which classes nested in it hold the contexts among. */
    record Context(Name name, List<Component> components) implements Type {

        @Override
        public String javaType() {
            return name.qualified();
        }

        @Override
        public List<Context> contexts() {
            return List.of(this);
        }
    }

    /**
     * A context's component.
     *
     * @param key    its name in the context
     * @param member its member in the context's class
     */
    record Component(String key, String member, Type type) {
    }

    /** The type of a FEEL type, with the classes of its contexts named after {@code name}. */
    private Type type(FeelType type, Name name, int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("Decision model '%s': the type of '%s' nests more than %d levels"
                    .formatted(graph.model().name(), name.simple(), MAX_DEPTH));
        }
        return switch (type) {
            case FeelType.Simple(var simple) -> switch (simple) {
                case STRING -> new Simple("java.lang.String", Conversion.CAST);
                case NUMBER -> new Simple("java.math.BigDecimal", Conversion.CAST);
                case BOOLEAN -> new Simple("java.lang.Boolean", Conversion.CAST);
                case DATE -> new Simple("java.time.LocalDate", Conversion.CAST);
                case DATE_TIME -> new Simple("java.time.temporal.TemporalAccessor", Conversion.CAST);
                case TIME -> new Simple(OBJECT, Conversion.AS_IS);
                case DAY_TIME_DURATION -> new Simple("java.time.Duration", Conversion.CAST);
                case YEAR_MONTH_DURATION -> new Simple("java.time.Period", Conversion.PERIOD);
            };
            case FeelType.ListOf(var element) -> new ListOf(type(element, name, depth + 1));
            case FeelType.Context(var components) -> context(components, name, depth);
            // the bindings below are not read: Java 21 needs their names; the LTS baseline after it, Java 25, has _ (#227)
            case FeelType.RangeOf range -> new Simple("io.github.brunopacheco1.praecepta.engine.feel.FeelRange", Conversion.CAST);
            case FeelType.FunctionOf function -> new Simple("io.github.brunopacheco1.praecepta.engine.feel.FeelFunction", Conversion.CAST);
            case FeelType.AnyFunction any -> new Simple("io.github.brunopacheco1.praecepta.engine.feel.FeelFunction", Conversion.CAST);
            case FeelType.AnyContext any -> new Simple("java.util.Map<java.lang.String, java.lang.Object>", Conversion.ENTRIES);
            case FeelType.Any any -> new Simple(OBJECT, Conversion.AS_IS);
            case FeelType.Null nothing -> new Simple(OBJECT, Conversion.AS_IS);
        };
    }

    /** A class of a context's components, nested classes for the contexts among them. */
    private Context context(Map<String, FeelType> components, Name name, int depth) {
        var where = "Context '" + name.simple() + "'";
        var componentNames = List.copyOf(components.keySet());
        var members = JavaNames.distinct(componentNames, text -> {
            var member = naming.member(text);
            return member.equals("toMap") ? member + "_" : member;
        }, where + " components", naming.language());
        var nestedIn = new ArrayList<String>(name.enclosing() == null ? List.of() : name.enclosing());
        nestedIn.add(name.simple());
        var typeNames = JavaNames.distinct(componentNames, JavaNames::type, where + " components", naming.language());
        var fields = new ArrayList<Component>();
        int i = 0;
        for (var component : components.entrySet()) {
            var nested = nested(typeNames.get(i), nestedIn);
            var type = type(component.getValue(), new Name(nested, name.qualified() + "." + nested, List.copyOf(nestedIn)), depth + 1);
            fields.add(new Component(component.getKey(), members.get(i++), type));
        }
        return new Context(name, fields);
    }

    /**
     * A nested class's name, which differs from the classes it is nested in, as Java requires, and from the names the
     * language reserves ({@link Generator#reservedTypeNames()}) or the model class refers to.
     */
    private String nested(String name, List<String> enclosing) {
        var reserved = naming.reservedTypeNames();
        var nested = new StringBuilder(name);
        while (enclosing.contains(nested.toString()) || reserved.contains(nested.toString())
                || callsFunctions && ExternalFunctionSources.CLASS_NAME.contentEquals(nested)) {
            nested.append("Value");
        }
        return nested.toString();
    }

    /** A list of names as the documentation gives them, each marked as code by {@code code}. */
    static String names(List<String> names, UnaryOperator<String> code) {
        var joined = new StringJoiner(", ");
        names.forEach(name -> joined.add(code.apply(name)));
        return joined.toString();
    }
}
