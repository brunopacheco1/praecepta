/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.beans.ColumnType;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.feel.TypeEnv.Checks;

/**
 * A FEEL expression (DMN 1.5, chapter 10), parsed once and evaluated as often as needed: the full expression language
 * of 10.3.1.2, with the semantics of 10.3.2. It is what a literal expression decision of a {@code DecisionGraph}
 * evaluates, and the entry point for any other part of Praecepta that reads FEEL.
 *
 * <pre>{@code
 * var expression = FeelExpression.parse("for x in Amounts return if x > Limit then Limit else x", List.of("Amounts", "Limit"));
 * expression.names();                         // [Amounts, Limit]
 * expression.type(name -> name.equals("Amounts") ? FeelType.listOf(ColumnType.NUMBER) : FeelType.of(ColumnType.NUMBER));
 *                                             // list<number>
 * expression.evaluate(Map.of("Amounts", List.of(new BigDecimal("5"), new BigDecimal("50")), "Limit", BigDecimal.TEN)::get);
 *                                             // [5, 10]
 * }</pre>
 *
 * <p><b>The language.</b> Literals: strings, numbers (decimals of 34 digits, FEEL's decimal128), {@code true},
 * {@code false}, {@code null}, and date time literals, {@code @"2025-01-31"} and {@code date("2025-01-31")},
 * {@code time(...)}, {@code date and time(...)} and {@code duration(...)} of literal arguments; lists {@code [1, 2]},
 * contexts {@code {a: 1, "b c": a + 1}}, whose entries see those before them, and ranges {@code [1..10)},
 * {@code (< 10)}, {@code (= 10)}; arithmetic ({@code + - * / **}, unary minus), comparisons ({@code = != < <= > >=}),
 * {@code and}, {@code or}, {@code between}, {@code in} with positive unary tests, {@code instance of} with FEEL's types
 * ({@code number}, {@code list<number>}, {@code context<a: number>}, {@code range<date>},
 * {@code function<number>->number}, {@code Any}, {@code Null}, and types the model defines), {@code if then else},
 * {@code for} (with {@code partial} and iteration ranges {@code 1..3}), {@code some} and {@code every}, paths
 * ({@code a.b.c}, over lists as projections, and the properties of dates, times, durations and ranges), filters
 * ({@code xs[item > 3]}, {@code xs[1]}, {@code xs[-1]}), function definitions ({@code function(a, b) a + b}, which close
 * over their scope) and their invocation with positional or named arguments, FEEL's built-in functions (10.3.4), and
 * comments.
 *
 * <p><b>External functions.</b> A function defined in Java ({@code function(a, b) external {java: {class:
 * "java.lang.Math", method signature: "max(double,double)"}}}) calls only what the application lists
 * ({@link ExternalFunctions}), for the expressions it parses with that list ({@link Scope#externalFunctions}). Without a
 * list, Praecepta does not evaluate it, by design, as it runs no code from outside the model, and it never evaluates a
 * function defined in PMML: an expression that defines one parses, and {@link #unsupported()} names it.
 *
 * <p><b>Values given.</b> A name's value is a FEEL value, null for a name with none; a {@link Number} that is not a
 * {@code BigDecimal} ({@code Integer}, {@code Long}, {@code Double}...) is taken as the {@code BigDecimal} of its
 * value. A {@link FeelFunction} is a function only if Praecepta made it: the value of a function definition an
 * evaluation gave.
 *
 * <p><b>Names.</b> A name may hold spaces, keywords and the additional name symbols {@code . / - ' + *}, so the
 * expression is parsed against the names in scope, the longest of which wins wherever the text holds one
 * ({@link #parse(String, Collection)}). A name not in scope is read as words up to a keyword or an operator.
 *
 * <p><b>Values.</b> FEEL's values as {@link FeelType} lists them: {@code String}, {@code BigDecimal}, {@code Boolean},
 * {@code LocalDate}, times, date-times, {@code Duration}, {@link YearsAndMonths}, {@code List}, {@code Map} (a
 * context, in entry order), {@link FeelRange} and {@link FeelFunction}; null is FEEL's null. Where FEEL defines no
 * value (operands it does not combine, a division by zero, an entry a context does not have, an invalid date literal),
 * the value is null and an error is reported to whoever listens ({@link #evaluate(Function, Consumer)}, DMN 1.5,
 * 10.3.2.16).
 *
 * <p><b>Limits.</b> An expression's tree nests at most 300 levels, and its text at most 300 levels of parentheses,
 * brackets and braces, fewer of {@code if}, {@code for}, {@code some}, {@code every}, {@code function}, filters and
 * invocations, which take more of the parser's stack; deeper input is a syntax error, so parsing and evaluating it take
 * a bounded amount of the thread's stack, whatever its length. One evaluation takes at most 1,000,000 steps
 * (iterations of its {@code for}, {@code some} and {@code every} and the elements of the ranges they iterate, function
 * invocations, the elements its filters test, its paths project and its {@code in} looks through, and the values its
 * equalities and {@code instance of} look at), nests at most 800 levels (its own depth and that of the function bodies
 * it invokes, each within the other), and makes strings of at most 10,000,000 characters in all with {@code +}; beyond
 * any of these, its value is null, with an error. What a Java function returns counts too, each element of a list a step,
 * and so does an evaluation that it starts on the same thread. It reports at most 100 errors, and then one that counts the others.
 * An expression is immutable and thread-safe.
 */
public final class FeelExpression {

    /**
     * What DMN 1.5 defines but Praecepta does not evaluate ({@link #unsupported()}): an external function, by design, as
     * Praecepta runs no code from outside the model, but for the Java functions that an application lists.
     *
     * @param feature what it is: {@code an external function (Java or PMML)}
     */
    public record Unsupported(String feature) {

        /** A function in Java or PMML that Praecepta does not evaluate. */
        static final Unsupported EXTERNAL_FUNCTION = new Unsupported("an external function (Java or PMML)");

        public Unsupported {
            java.util.Objects.requireNonNull(feature, "feature");
        }

        /** As messages name it: {@code an external function (Java or PMML), which Praecepta does not evaluate, by design}. */
        @Override
        public String toString() {
            return "%s, which Praecepta does not evaluate, by design".formatted(feature);
        }

        /** What an expression uses, as a message says it: each feature as {@link #toString()} names it. */
        public static String describe(List<Unsupported> unsupported) {
            return String.join(" and ", unsupported.stream().map(Object::toString).toList());
        }
    }

    private final String text;
    private final Node root;
    private final List<String> names;
    private final List<Unsupported> unsupported;
    private final List<String> uninvocable;
    private final List<Node.External.Unlisted> uncallable;
    private final int depth;

    /**
     * A part of a boxed expression that FEEL does not evaluate itself, a decision table within a context or a function's
     * body, which the caller of {@link #compose(DecisionLogic, Scope, Function)} evaluates: given the value of each name
     * in scope where it is, it gives its value. It is shared by every evaluation, from any thread.
     */
    public interface Embedded {

        /**
         * The names it reads, each a name in scope where it is, or such a name and a path into its value
         * ({@code Applicant.age}).
         */
        List<String> names();

        /** The type of its values; {@link FeelType#ANY} where only the values tell. */
        FeelType type();

        /**
         * Its value.
         *
         * @param values the value of each name in scope where it is
         * @param errors receives each error FEEL reports; null to ignore them
         */
        @Nullable Object evaluate(Function<String, @Nullable Object> values, @Nullable Consumer<String> errors);
    }

    /**
     * Where a decision table is within a boxed expression: the table, and the names in scope there, those of the scope
     * the expression is composed in and those its enclosing constructs bind (a context's entries, a function's
     * parameters, an iterator's variable, a filter's {@code item}).
     *
     * @param locals the names the enclosing constructs bind, innermost last
     */
    public record TableSite(DecisionLogic.Table table, Scope scope, List<String> locals) {

        /** Every name in scope where the table is, those of the enclosing constructs last. */
        public List<String> names() {
            var names = new ArrayList<>(scope.given);
            names.addAll(locals);
            return List.copyOf(names);
        }

        /** The types the model names, which the table's FEEL may name; empty where the scope gives none. */
        public Map<String, FeelType> types() {
            return scope.types == null ? Map.of() : scope.types;
        }
    }

    private FeelExpression(String text, FeelParser.Parsed parsed) {
        this.text = text;
        this.depth = parsed.depth();
        this.root = parsed.root();
        this.names = parsed.names();
        this.unsupported = parsed.unsupported();
        this.uninvocable = parsed.uninvocable();
        this.uncallable = parsed.uncallable();
    }

    /**
     * The FEEL keyword a name starts with ({@code for} in {@code for x}), if any: DMN 1.5, 10.3.1.4, "A name start
     * (grammar rule 26) SHALL NOT be a literal terminal symbol." The keywords are the words of FEEL's grammar ({@code if},
     * {@code for}, {@code in}, {@code instance}, {@code of}, {@code external}, {@code true} and the others) but those that
     * also name a built-in function ({@code not}, {@code date}, {@code time}, {@code duration}). A name part after the
     * first may be one ({@code date of birth}).
     *
     * @param name a name as a model gives it, such as a decision's
     * @return the keyword, or null if the name starts with none
     */
    public static @Nullable String keywordStart(String name) {
        return FeelParser.keywordStart(Objects.requireNonNull(name, "name"));
    }

    /**
     * Parses an expression with no names in scope but those it binds itself, and FEEL's built-in functions: every other
     * name is read as words. This checks its syntax; to evaluate it, parse it with the names it reads in scope.
     *
     * @throws ExpressionSyntaxException if it is not a FEEL expression, or nests too deeply
     */
    public static FeelExpression parse(String text) {
        return new FeelExpression(Objects.requireNonNull(text, "text"), FeelParser.parse(text, NO_NAMES.names(), null));
    }

    /** No names, indexed when first parsed against, so that loading this class does not load the parser. */
    private static final Scope NO_NAMES = new Scope(List.of(), Map.of(), false, null, new AtomicReference<>());

    /**
     * Parses an expression with names in scope: those its values will be given for (DMN 1.5, 10.3.2.11).
     *
     * @throws ExpressionSyntaxException if it is not a FEEL expression, or nests too deeply
     */
    public static FeelExpression parse(String text, Collection<String> names) {
        return parse(text, scope(names, Map.of()));
    }

    /**
     * Parses an expression with names in scope, and the types a model defines (its item definitions), which
     * {@code instance of} and a function's parameters may name. A type that is neither FEEL's nor one of them makes
     * what names it null, with an error (DMN 1.5, Table 61), and its type {@link FeelType#NULL}.
     *
     * @param types the types, by name
     * @throws ExpressionSyntaxException if it is not a FEEL expression, or nests too deeply
     */
    public static FeelExpression parse(String text, Collection<String> names, Map<String, FeelType> types) {
        return parse(text, scope(names, types));
    }

    /**
     * Parses an expression in a scope made once for many expressions ({@link #scope}), as a decision model's names are.
     *
     * @throws ExpressionSyntaxException if it is not a FEEL expression, or nests too deeply
     */
    public static FeelExpression parse(String text, Scope scope) {
        Objects.requireNonNull(text, "text");
        return new FeelExpression(text, FeelParser.parse(text, scope.names(), scope.types, List.of(), List.of(), false, scope.functions));
    }

    /**
     * Composes a boxed expression (DMN 1.5, 10.2), {@link DecisionLogic} other than a decision table, into the FEEL
     * expression it boxes, as {@link #parse(String, Scope)} parses a text: its literal expressions are parsed with the
     * names of {@code scope} in scope and those its own constructs bind, and its {@link #names()} are the names it reads
     * from the scope. Its {@link #text()} describes it by its kind. A decision table within it is rejected: it is
     * evaluated only within a decision model, whose graph composes it with {@link #compose(DecisionLogic, Scope, Function)}.
     *
     * @throws ExpressionSyntaxException if a literal expression within it is not FEEL, saying where it is, or it holds a
     *                                   decision table
     */
    public static FeelExpression compose(DecisionLogic logic, Scope scope) {
        return compose(logic, scope, null);
    }

    /**
     * Composes a boxed expression as {@link #compose(DecisionLogic, Scope)} does, each decision table within it being the
     * expression {@code tables} embeds there; the names an embedded table reads that its enclosing constructs do not
     * bind are among the composed expression's {@link #names()}.
     *
     * @throws ExpressionSyntaxException if a literal expression within it is not FEEL, saying where it is
     */
    public static FeelExpression compose(DecisionLogic logic, Scope scope, @Nullable Function<TableSite, Embedded> tables) {
        Objects.requireNonNull(logic, "logic");
        Objects.requireNonNull(scope, "scope");
        if (logic instanceof DecisionLogic.LiteralExpression literal) {
            return parse(literal.text(), scope);
        }
        return new FeelExpression(BoxedComposer.describe(logic), BoxedComposer.compose(logic, scope, tables));
    }

    /**
     * A function of these parameters, each bound to its declared type when it is invoked (DMN 1.5, 10.3.2.9.4, as a
     * function definition's are), whose body FEEL does not evaluate itself: given the scope of the invocation, its
     * parameters bound, the embedded expression gives the value, which is bound to {@code result} the same way (null,
     * with an error, where it does not conform). A decision service is one. Invoked within an evaluation, it counts
     * against that evaluation's limits, as any function does, and so does what its body evaluates.
     *
     * @param result the type its value is bound to; {@link FeelType#ANY} to take it as it is
     */
    public static FeelFunction function(List<DecisionLogic.Parameter> parameters, Embedded body, FeelType result) {
        var names = new ArrayList<String>();
        var types = new ArrayList<FeelType>();
        for (var parameter : parameters) {
            names.add(parameter.name());
            types.add(parameter.type());
        }
        Node node = new Node.Embedded(Objects.requireNonNull(body, "body"));
        if (!(Objects.requireNonNull(result, "result") instanceof FeelType.Any)) {
            node = new Node.Bound(node, result);
        }
        return new Closure(new Node.FunctionDefinition(List.copyOf(names), List.copyOf(types), node, FeelParser.depthOf(node)), Env.noNames());
    }

    /**
     * The property {@code value.name} reads of a date, time, date and time, duration or range, as FEEL's path does (DMN
     * 1.5, Table 65): {@code year} of a date, {@code time offset} of a time, {@code days} of a duration... A decision
     * graph reads it where a path goes into a value whose type the model does not declare.
     *
     * @return the property's value; null if the value has no such property, or is null
     */
    public static @Nullable Object property(@Nullable Object value, String name) {
        var property = value == null ? FeelValues.NO_PROPERTY : FeelValues.property(value, name);
        return property == FeelValues.NO_PROPERTY ? null : property;
    }

    /**
     * Whether two values are equal, as FEEL's {@code a = b} is true (DMN 1.5, Table 53): numbers by value, lists element by
     * element, contexts whatever the order of their entries, and null only with null; false where {@code a = b} is null, as
     * it is for values of two types ({@code "10" = 10}).
     */
    public static boolean areEqual(@Nullable Object a, @Nullable Object b) {
        return a == b || Boolean.TRUE.equals(FeelValues.equality(a, b));
    }

    /**
     * Names and the types a model defines, in scope for parsing expressions ({@link #parse(String, Scope)}): indexed once,
     * so that each expression parsed against many names costs no more than one parsed against few.
     *
     * @param names the names in scope
     * @param types the types the model defines, by name
     */
    public static Scope scope(Collection<String> names, Map<String, FeelType> types) {
        return new Scope(List.copyOf(names), Map.copyOf(types), false, null, new AtomicReference<>());
    }

    /**
     * Names, and the types a model defines, in scope for parsing expressions that read no other names, as a decision of
     * a decision requirements graph reads only its requirements: a word that is none of them, but a built-in function's
     * name ({@code abs}, {@code string length}), is that function as a value, where it would be a free name of an open
     * scope, as a table read alone has, whose columns may be named {@code date} or {@code count}.
     */
    public static Scope closedScope(Collection<String> names, Map<String, FeelType> types) {
        return new Scope(List.copyOf(names), Map.copyOf(types), true, null, new AtomicReference<>());
    }

    /**
     * Names in scope, without the types of the model they belong to: for finding which names expressions read. As with
     * no scope, a type name that is not FEEL's makes its construct null with an error.
     */
    public static Scope namesScope(Collection<String> names) {
        return new Scope(List.copyOf(names), null, false, null, new AtomicReference<>());
    }

    /** Names, and the types a model defines, in scope for parsing expressions; immutable and thread-safe. */
    public static final class Scope {
        final List<String> given;
        final @Nullable Map<String, FeelType> types;
        final boolean closed;
        final @Nullable ExternalFunctions functions;
        /** The names, indexed when the first expression is parsed, so a scope no expression is parsed in costs nothing. */
        private final AtomicReference<FeelParser.@Nullable Names> names;

        private Scope(List<String> given, @Nullable Map<String, FeelType> types, boolean closed, @Nullable ExternalFunctions functions,
                AtomicReference<FeelParser.@Nullable Names> names) {
            this.given = given;
            this.types = types;
            this.closed = closed;
            this.functions = functions;
            this.names = names;
        }

        /**
         * This scope with the list of Java functions that the expressions parsed in it may call. Without a list, or with
         * null, an expression that defines a function in Java uses what Praecepta does not evaluate
         * ({@link FeelExpression#unsupported()}). With one, even an empty one, the definition is a function: it calls the
         * Java function if that is on the list, and is null, with an error, if it is not
         * ({@link FeelExpression#uncallableFunctions()}). Unary tests, which a decision table's cells are, have no list.
         */
        public Scope externalFunctions(@Nullable ExternalFunctions functions) {
            return new Scope(given, types, closed, functions, names);
        }

        /** The names, indexed once; two threads may both index them, which gives equal indexes. */
        FeelParser.Names names() {
            var indexed = names.get();
            if (indexed == null) {
                indexed = new FeelParser.Names(given, closed);
                names.compareAndSet(null, indexed);
            }
            return indexed;
        }
    }

    /** Whether it only reads a name, or a path into a name's value ({@code a.b.c}). */
    public boolean isPath() {
        var node = root;
        while (node instanceof Node.Path(var target, var name)) {
            node = target;
        }
        return node instanceof Node.Name;
    }

    /** The expression as written. */
    public String text() {
        return text;
    }

    /**
     * The names the expression reads from outside, in the order first written: names in scope when it was parsed, and
     * names that are not, read as words, but for those inside a filter, which may name the entries of the elements it
     * filters. The names it binds itself (iteration variables, parameters, context entries, {@code item}) are not among
     * them, nor are the built-in functions it invokes.
     */
    public List<String> names() {
        return names;
    }

    /**
     * The literal values the expression holds, in the order written: strings, numbers, booleans, and the dates, times,
     * date-times and durations of its date and time literals ({@code @"10:30:00Z"}, {@code time("10:30:00")}); not
     * {@code null}. A code generator reads from them, say, whether the times an expression gives have a time zone.
     */
    public List<Object> literals() {
        return Node.literals(List.of(root));
    }

    /**
     * The names the expression invokes as functions that nothing in scope names, in the order first written: each
     * invocation is null, with an error (the TCK's {@code 1131-feel-function-invocation}), and its type always null.
     * A caller that knows more than the scope, as a decision requirements graph knows its model's elements, may report
     * such a name as a requirement missing.
     */
    public List<String> uninvocable() {
        return uninvocable;
    }

    /**
     * What the expression uses that DMN 1.5 defines but Praecepta does not evaluate: an external function
     * ({@code an external function (Java or PMML)}), but for one defined in Java where the scope has a list of Java
     * functions. Empty if it uses none; where it uses one, its value there is null,
     * with an error.
     */
    public List<Unsupported> unsupported() {
        return unsupported;
    }

    /**
     * The Java functions the expression defines that it cannot call, as they are not on the list of its scope
     * ({@link Scope#externalFunctions}), in the order written, each as a message names it: {@code the Java function
     * java.lang.Math.max(int,int) with 2 parameter(s), which the application has not listed}. Invoking one is null, with
     * an error. The count is the definition's own, which may differ from that of the function listed. One defined twice, of
     * the same class, method signature and number of parameters, is there once. Empty where the scope has no list, and
     * {@link #unsupported()} names such a definition.
     */
    public List<String> uncallableFunctions() {
        return uncallable.stream().map(Node.External.Unlisted::toString).toList();
    }

    /**
     * The type of the expression's value (DMN 1.5, 10.3.2.9), given the types of the names it reads: {@link FeelType#ANY}
     * where only its values will tell, {@link FeelType#NULL} where its value is null whatever its inputs (operands FEEL
     * does not combine, such as a string and a number, which give null rather than fail).
     *
     * @param types the type of each name it reads; null for a name of unknown type
     */
    public FeelType type(Function<String, @Nullable FeelType> types) {
        return type(types, null);
    }

    /**
     * The type of the expression's value, as {@link #type(Function)} gives it, telling {@code nullReasons} why a part of
     * it is null whatever its inputs ({@code + combines a string and a number, which gives null in FEEL}); the first
     * reason given is why the whole is, when its type is {@link FeelType#NULL}.
     *
     * @param nullReasons receives each reason; may be null
     */
    public FeelType type(Function<String, @Nullable FeelType> types, @Nullable Consumer<String> nullReasons) {
        return root.type(TypeEnv.root(Objects.requireNonNull(types, "types"), nullReasons));
    }

    /**
     * Why parts of the expression are null for every value of these types, though other types would give them a value: a
     * component of a name that is a string, or the product of a string and a number. Each reason once; empty if the types
     * make no part null.
     *
     * @param types the type of each name it reads; null for a name of unknown type
     */
    public List<String> nullParts(Function<String, @Nullable FeelType> types) {
        return nullParts(List.of(root), Map.of(), types);
    }

    /**
     * Why the expression does not work on values of these types: its {@link #nullParts}, and the comparisons in it of values
     * FEEL does not compare, such as a string and a number (DMN 1.5, Tables 53 and 54).
     *
     * @param types the type of each name it reads; null for a name of unknown type
     */
    public List<String> mismatches(Function<String, @Nullable FeelType> types) {
        return mismatches(List.of(root), Map.of(), types);
    }

    /**
     * The type of a value that is given as text and that nothing declares a type for, for {@link #misreadParts}: a string,
     * as any other, but one that may stand for a value of another type, such as a number or a list. It is told by its
     * identity. The components of such a value are given as text too, and are of this type.
     */
    public static final FeelType UNTYPED_TEXT = new FeelType.Simple(ColumnType.STRING);

    /** The type of a context that declares no components, each of which is {@link #UNTYPED_TEXT}; told by its identity. */
    public static final FeelType TEXT_CONTEXT = new FeelType.AnyContext();

    /**
     * Why parts of the expression never work on values of these types, though they may on others: its {@link #mismatches},
     * its conditions that are no booleans, and the arguments its functions take no value of, such as a number for
     * {@code string length}. For a name of type {@link #UNTYPED_TEXT} also where FEEL reads the text as a string and most likely
     * should not: two such values compared by order or added, and one read as a list.
     *
     * @param types the type of each name it reads; null for a name of unknown type
     */
    public List<String> misreadParts(Function<String, @Nullable FeelType> types) {
        return misreadParts(List.of(root), Map.of(), types);
    }

    /**
     * The names it reads for more than their text, which the type of their values may matter to: {@code amount} in
     * {@code amount > 5}, but not in {@code string(amount)}.
     *
     * @param asText whether its value is taken as text, so that it reads no more of one it only gives
     */
    public Set<String> namesRead(boolean asText) {
        return namesRead(List.of(root), asText, names);
    }

    /** The {@link #namesRead(boolean)} of parts of an expression that reads {@code names}. */
    static Set<String> namesRead(List<Node> parts, boolean asText, List<String> names) {
        var read = new HashSet<String>();
        parts.forEach(part -> Node.addNamesRead(part, asText, read));
        read.retainAll(names); // not those it binds
        return read;
    }

    /** The {@link #mismatches(Function)} of parts of an expression that reads {@code bound} beside its names. */
    static List<String> mismatches(List<Node> parts, Map<String, FeelType> bound, Function<String, @Nullable FeelType> types) {
        var reasons = new LinkedHashSet<String>();
        parts.forEach(part -> part.type(TypeEnv.checking(Checks.COMPARISONS, types, reasons::add).with(bound)));
        return List.copyOf(reasons);
    }

    /** The {@link #misreadParts(Function)} of parts of an expression that reads {@code bound} beside its names. */
    static List<String> misreadParts(List<Node> parts, Map<String, FeelType> bound, Function<String, @Nullable FeelType> types) {
        return partsByType(Checks.USES, parts, bound, types);
    }

    /** The {@link #nullParts(Function)} of parts of an expression that reads {@code bound} beside its names. */
    static List<String> nullParts(List<Node> parts, Map<String, FeelType> bound, Function<String, @Nullable FeelType> types) {
        return partsByType(Checks.NULLS, parts, bound, types);
    }

    private static List<String> partsByType(Checks checks, List<Node> parts, Map<String, FeelType> bound,
            Function<String, @Nullable FeelType> types) {
        var reasons = new LinkedHashSet<String>();
        parts.forEach(part -> part.type(TypeEnv.checking(checks, types, reasons::add).with(bound)));
        parts.forEach(part -> part.type(TypeEnv.checking(checks, name -> null, reasons::remove))); // so whatever the types
        return List.copyOf(reasons);
    }

    /**
     * Evaluates the expression.
     *
     * @param values the value of each name it reads, of its type; null for a name with no value
     * @return its value, null for FEEL's null
     */
    public @Nullable Object evaluate(Function<String, @Nullable Object> values) {
        return evaluate(values, null);
    }

    /**
     * Evaluates the expression, telling {@code errors} of each error FEEL reports on the way (DMN 1.5, 10.3.2.16): where
     * it defines no value, as for operands it does not combine, and the part's value is null. Beyond 100 errors, one
     * more message, at the end, says how many others there were.
     *
     * @param values the value of each name it reads, of its type; null for a name with no value
     * @param errors receives each error's message; may be null
     * @return its value, null for FEEL's null
     */
    public @Nullable Object evaluate(Function<String, @Nullable Object> values, @Nullable Consumer<String> errors) {
        var env = Env.root(Objects.requireNonNull(values, "values"), errors, depth);
        try {
            return env.result(root.evaluate(env));
        } finally {
            env.finish();
        }
    }

    /** The expression as written. */
    @Override
    public String toString() {
        return text;
    }
}
