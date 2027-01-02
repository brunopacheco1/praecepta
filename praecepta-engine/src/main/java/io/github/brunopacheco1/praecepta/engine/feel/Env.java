/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

/**
 * Where an expression is evaluated: a {@linkplain Scope scope} of names (DMN 1.5, 10.3.2.11), and what one evaluation
 * shares: where its errors go, and the limits that keep a small expression from taking unbounded time, memory or stack.
 * A function value keeps the scope it was defined in, not the evaluation: invoked inside an evaluation, its body counts
 * against that evaluation's limits and reports to it; invoked from Java, it is an evaluation of its own.
 */
final class Env implements FeelValues.Budget {

    /**
     * At most this many steps in one evaluation: iterations of every {@code for}, {@code some} and {@code every} and
     * the elements of the ranges they iterate, function invocations, the elements a filter tests, a path projects or
     * {@code in} looks through, and the values equality and {@code instance of} look at. So
     * {@code for i in 1..1000000000 return i}, or a function that invokes itself twice over, gives null, with an error,
     * rather than run out of memory or time.
     */
    static final int MAX_STEPS = 1_000_000;
    /**
     * At most this many characters in all the strings {@code +} makes in one evaluation: a context whose entries each
     * join the one before with itself would otherwise double its length entry after entry, and a loop would make many
     * such strings. The strings a Java function returns count too.
     */
    static final int MAX_CHARACTERS = 10_000_000;
    /**
     * At most this much nesting at once, counted as the depth of the expression being evaluated plus that of each
     * function body being invoked: a function that invokes itself without end gives null, with an error, rather than
     * overflow the thread's stack (a 512 KiB stack holds it, with room).
     */
    static final int MAX_NESTING = 800;
    /**
     * The nesting an embedded expression takes ({@link #embedding}): a decision table evaluated by its engine takes many
     * more of the thread's stack frames than a level of FEEL's tree, so that a business knowledge model whose table
     * invokes it again stops within {@link #MAX_NESTING} with room on a 512 KiB stack, whatever the JDK's frame sizes. A
     * call of a Java function takes as much, since the function may evaluate what calls it again.
     */
    static final int EMBEDDED_WEIGHT = 16;
    /** At most this many errors one evaluation reports; those beyond are counted, and reported as one more at its end. */
    static final int MAX_ERRORS = 100;

    /**
     * The names in scope: the frames the expression's constructs bind (iteration variables, parameters, context entries,
     * a filter's {@code item} and the entries of the item it tests), innermost first, then the values the evaluation is
     * given, a {@link Number} among them read as the {@code BigDecimal} FEEL takes it as. A function value keeps it.
     */
    static final class Scope {
        private final Map<String, ?> frame;
        private final @Nullable Scope parent;
        /** The values given; replaced only in a thread's {@link Pool} root, which no function value keeps. */
        private Function<String, @Nullable Object> names;

        private Scope(Map<String, ?> frame, @Nullable Scope parent, Function<String, @Nullable Object> names) {
            this.frame = frame;
            this.parent = parent;
            this.names = names;
        }

        /** A scope inside this one, binding the names of {@code frame}, which it reads as it is when a name is looked up. */
        Scope with(Map<String, ?> frame) {
            return new Scope(frame, this, names);
        }

        @Nullable Object lookup(String name) {
            for (var scope = this; scope != null; scope = scope.parent) {
                if (scope.frame.containsKey(name)) {
                    return scope.frame.get(name);
                }
            }
            return FeelNumbers.normalise(names.apply(name));
        }
    }

    /**
     * What one evaluation counts against its limits: steps, nesting and characters. An evaluation that an embedded
     * expression starts, as a decision table within a boxed expression evaluates its FEEL from within the FEEL around
     * it, counts against the one that embeds it, so that a business knowledge model whose table invokes it again stops
     * at the limits rather than overflow the thread's stack.
     */
    private static class Budget {
        private int steps;
        private int nesting;
        private long characters;

        /** Counts nothing, as a new budget does. */
        void clear() {
            steps = 0;
            nesting = 0;
            characters = 0;
        }
    }

    /**
     * What every scope of one evaluation shares: where its errors go, and the budget it counts against: its own, as it
     * is a budget too, unless an embedded expression started it (#157: one object fewer per evaluation).
     */
    private static final class Shared extends Budget {
        private @Nullable Consumer<String> errors;
        private Budget budget;
        /** The nesting this evaluation started with, given back when it finishes. */
        private int depth;
        /** The errors reported so far, those beyond {@link #MAX_ERRORS} included, which are only counted. */
        private int errorCount;
        /**
         * The pool of a thread's reusable root whose evaluation this is, to give it back to when it finishes; null for
         * another, or once a function value keeps its scope (#208). The object is no larger for it (#157).
         */
        private @Nullable Pool pool;

        Shared(@Nullable Consumer<String> errors, @Nullable Budget budget) {
            this.errors = errors;
            this.budget = budget == null ? this : budget;
        }
    }

    /**
     * A platform thread's reusable root of an evaluation: its environment, scope and shared state, so that an
     * evaluation allocates none of them (#208). An evaluation takes it, and gives it back when it finishes, unless a
     * function value keeps its scope ({@link #scope()}), which reads the values it was given: the pool then makes a new
     * one. While it is taken, an evaluation started on the same thread (an embedded decision table, a decision service)
     * makes a root of its own. A virtual thread has none, as it would be made again for each thread. Taking and giving
     * back only set a flag, so as to write no reference into an object that has lived long, which costs the garbage
     * collector more than allocating anew.
     */
    private static final class Pool {
        private Env root = fresh();
        private boolean taken;

        private Env fresh() {
            var shared = new Shared(null, null);
            shared.pool = this;
            return new Env(new Scope(Map.of(), null, NO_VALUES), shared, false);
        }

        /** Takes the root for an evaluation, which starts as {@link #start} starts one; null if it is taken. */
        @Nullable Env take(Function<String, @Nullable Object> names, @Nullable Consumer<String> errors, int depth) {
            if (taken) {
                return null;
            }
            taken = true;
            var env = root;
            env.scope.names = names;
            var shared = env.shared;
            shared.errors = errors;
            var embedding = EMBEDDING.get();
            shared.budget = embedding == null ? shared : embedding;
            shared.clear();
            shared.errorCount = 0;
            shared.depth = depth;
            shared.budget.nesting += depth;
            return env;
        }

        /** Gives the root back, holding no value of the evaluation. */
        void giveBack(Env env) {
            env.scope.names = NO_VALUES;
            env.shared.errors = null;
            env.shared.budget = env.shared;
            taken = false;
        }

        /** Lets the evaluation that has taken the root keep it, as a function value keeps its scope, and makes another. */
        void renew() {
            root = fresh();
            taken = false;
        }
    }

    // kept for the thread's life on purpose: reusing it is the point, and it holds no value of an evaluation once given back
    @SuppressWarnings("java:S5164")
    private static final ThreadLocal<Pool> POOL = ThreadLocal.withInitial(Pool::new);

    /** The values of a root given back to its {@link Pool}: none, so that the thread keeps no value of the evaluation. */
    private static final Function<String, @Nullable Object> NO_VALUES = name -> null;

    /**
     * The budget of the evaluation that is evaluating an embedded expression on each thread ({@link #embedding}), which
     * an evaluation the embedded expression starts counts against; set only for the time of that call.
     */
    private static final ThreadLocal<Budget> EMBEDDING = new ThreadLocal<>();

    /**
     * A call of a Java function that runs on a thread: whether an evaluation that it started was beyond a limit it shares
     * with the one that calls it, so that its result may rest on a value that is null only for that. Kept beside the
     * budget rather than in it, which every evaluation allocates (#157).
     */
    private static final class Call {
        private final Shared caller;
        private final @Nullable Call outer;
        private boolean beyondLimits;

        Call(Shared caller, @Nullable Call outer) {
            this.caller = caller;
            this.outer = outer;
        }
    }

    /** The innermost call of a Java function that runs on each thread ({@link #calling}); set only for the time of that call. */
    private static final ThreadLocal<Call> CALLING = new ThreadLocal<>();

    private static final Scope EMPTY = new Scope(Map.of(), null, name -> null);

    private final Scope scope;
    private final Shared shared;
    /** Whether this part of the evaluation reports no error, as a filter's probe of its condition does not. */
    private final boolean quiet;

    private Env(Scope scope, Shared shared, boolean quiet) {
        this.scope = scope;
        this.shared = shared;
        this.quiet = quiet;
    }

    /**
     * The outermost scope of an evaluation.
     *
     * @param names  the value of each name the expression is given (null for one it does not have)
     * @param errors receives each error's message; null to ignore them
     * @param depth  the depth of the expression's tree, the nesting its evaluation starts with
     */
    static Env root(Function<String, @Nullable Object> names, @Nullable Consumer<String> errors, int depth) {
        if (!Thread.currentThread().isVirtual()) {
            var pooled = POOL.get().take(names, errors, depth);
            if (pooled != null) {
                return pooled;
            }
        }
        return new Env(new Scope(Map.of(), null, names), start(errors, depth), false);
    }

    /**
     * An evaluation of its own with no names in scope, as a function invoked from Java is; one an embedded expression
     * starts counts against the limits of the evaluation that embeds it.
     */
    static Env detached(@Nullable Consumer<String> errors) {
        return new Env(EMPTY, start(errors, 0), false);
    }

    /** Starts an evaluation, counting against that of the embedded expression being evaluated on this thread, if any. */
    private static Shared start(@Nullable Consumer<String> errors, int depth) {
        var shared = new Shared(errors, EMBEDDING.get());
        shared.depth = depth;
        shared.budget.nesting += depth;
        return shared;
    }

    /**
     * Evaluates an embedded expression ({@link FeelExpression.Embedded}, a decision table within a boxed expression) in this
     * evaluation: the evaluations it starts on this thread count against this one's limits. {@link #calling} calls a Java
     * function so.
     */
    @Nullable Object embedding(Supplier<@Nullable Object> evaluation) {
        if (!enter(EMBEDDED_WEIGHT)) {
            return error("functions invoke one another more deeply than Praecepta evaluates (" + MAX_NESTING + " levels)");
        }
        var previous = EMBEDDING.get();
        EMBEDDING.set(shared.budget);
        try {
            return evaluation.get();
        } finally {
            leave(EMBEDDED_WEIGHT);
            if (previous == null) {
                EMBEDDING.remove();
            } else {
                EMBEDDING.set(previous);
            }
        }
    }

    /**
     * Calls a Java function in this evaluation, as {@link #embedding} evaluates an embedded expression. Where an evaluation
     * that the function started is refused a level of nesting, stops at the limit of steps or characters, or has a value
     * that is null because the thread's stack overflowed ({@link #beyondLimits}), the value is null, with an error, whatever
     * the function makes of that: it may not see it, and a model could otherwise change the answer of the application's own
     * rules by calling the function near a limit, or deep in the stack. Every function being called at the time gives null
     * so, as the result of each may rest on that of the one it called.
     *
     * @param function   the function, for the message
     * @param evaluation calls it
     */
    @Nullable Object calling(ExternalFunctionName function, Supplier<@Nullable Object> evaluation) {
        var outer = CALLING.get();
        var call = new Call(shared, outer);
        int nesting = shared.budget.nesting;
        var value = embedding(() -> {
            CALLING.set(call);
            try {
                return evaluation.get();
            } finally {
                if (outer == null) {
                    CALLING.remove();
                } else {
                    CALLING.set(outer);
                }
            }
        });
        // an evaluation that the function started gives its nesting back, but not where the stack had no room left for it
        shared.budget.nesting = nesting;
        if (!call.beyondLimits) {
            return value;
        }
        // where the evaluation has stopped, its value is null for this, so that the error is reported as that of stop is
        return (stopped() ? new Env(scope, shared, false) : this).error(() ->
                "the Java function %s evaluated rules beyond the limits of the evaluation that calls it: its result is not used".formatted(function));
    }

    /**
     * Notes, for each Java function being called that is not this evaluation's own, that it is beyond a limit they share, as
     * the thread's stack is one: whatever makes a {@link StackOverflowError} null, which would be none with more stack, calls
     * this first.
     */
    void beyondLimits() {
        for (var call = CALLING.get(); call != null; call = call.outer) {
            call.beyondLimits |= call.caller != shared;
        }
    }

    /** A scope inside this one, binding the names of {@code frame}, which it reads as it is when a name is looked up. */
    Env with(Map<String, ?> frame) {
        return new Env(scope.with(frame), shared, quiet);
    }

    /** A scope with no names, as a function made in Java has. */
    static Scope noNames() {
        return EMPTY;
    }

    /** The names in scope, as a function value keeps them: the evaluation's root is then not reused ({@link Pool}). */
    Scope scope() {
        var pool = shared.pool;
        if (pool != null) {
            pool.renew();
            shared.pool = null;
        }
        return scope;
    }

    /** A scope of names, in this evaluation: a function's body invoked from it. */
    Env in(Scope names) {
        return new Env(names, shared, quiet);
    }

    /** This scope in a part of the evaluation that reports no error, but counts against its limits. */
    Env quiet() {
        return quiet ? this : new Env(scope, shared, true);
    }

    /** The value of a name: the innermost binding of it, else the value the expression is given for it. */
    @Nullable Object lookup(String name) {
        return scope.lookup(name);
    }

    /** Whether errors are reported, so that a message is worth building. */
    boolean reporting() {
        return shared.errors != null && !quiet;
    }

    /** Reports an error (DMN 1.5, 10.3.2.16), as {@link #error(Supplier)} does, and gives null, FEEL's value for it. */
    @Nullable Object error(String message) {
        return error(() -> message);
    }

    /**
     * Reports an error whose message is built only if it is reported: where errors are, and fewer than
     * {@link #MAX_ERRORS} have been; gives null. Whatever a message quotes, a listener gets it {@linkplain
     * FeelStrings#visible visible}, so that no value or name of a model starts a line of its own in a log.
     */
    @Nullable Object error(Supplier<String> message) {
        var sink = shared.errors;
        if (sink != null && !quiet && ++shared.errorCount <= MAX_ERRORS) {
            sink.accept(FeelStrings.visible(message.get()));
        }
        return null;
    }

    /**
     * Ends the evaluation: reports how many errors were beyond {@link #MAX_ERRORS}, if any were, and gives back the
     * nesting it started with to the evaluation it counted against.
     */
    void finish() {
        var sink = shared.errors;
        if (shared.errorCount > MAX_ERRORS && sink != null) {
            sink.accept("and %d more errors".formatted(shared.errorCount - MAX_ERRORS));
            shared.errorCount = MAX_ERRORS;
        }
        shared.budget.nesting -= shared.depth;
        shared.depth = 0;
        var pool = shared.pool;
        if (pool != null && pool.root == this) {
            pool.giveBack(this);
        }
    }

    /** Counts a step; false once there have been more than {@link #MAX_STEPS} in this evaluation, with an error reported. */
    boolean step() {
        return step(1);
    }

    /** Counts that many steps, as {@link #step()} does. */
    boolean step(long count) {
        if (!stopped() && count <= MAX_STEPS - (long) shared.budget.steps) {
            shared.budget.steps += (int) count;
            return true;
        }
        stop("the evaluation takes more than " + MAX_STEPS + " steps");
        return false;
    }

    /**
     * Stops the evaluation, once: every step after it fails, and its value is null ({@link #result}). The error is
     * reported even from a part of it that reports none, as it is the whole evaluation's.
     */
    private void stop(String message) {
        if (!stopped()) {
            shared.budget.steps = MAX_STEPS + 1;
            beyondLimits();
            new Env(scope, shared, false).error(message);
        }
    }

    /**
     * Whether the evaluation has gone beyond {@link #MAX_STEPS} steps or {@link #MAX_CHARACTERS} characters, after which
     * its value is null.
     */
    boolean stopped() {
        return shared.budget.steps > MAX_STEPS;
    }

    /** The evaluation's value: its root's, or null if it stopped on the way, beyond its limits. */
    @Nullable Object result(@Nullable Object value) {
        return stopped() ? null : value;
    }

    @Override
    public boolean spend() {
        return step(1);
    }

    /**
     * Counts the characters of a string {@code +} makes; false, stopping the evaluation with an error, if that makes more
     * than {@link #MAX_CHARACTERS} in this evaluation.
     */
    boolean characters(long count) {
        if (!stopped() && count <= MAX_CHARACTERS - shared.budget.characters) {
            shared.budget.characters += count;
            return true;
        }
        stop("the strings + makes would hold more than %d characters".formatted(MAX_CHARACTERS));
        return false;
    }

    /** Enters a function body of that depth; false, entering nothing, if that is more nesting than {@link #MAX_NESTING}. */
    boolean enter(int depth) {
        if (shared.budget.nesting + depth > MAX_NESTING) {
            beyondLimits();
            return false;
        }
        shared.budget.nesting += depth;
        return true;
    }

    /** Leaves a function body of that depth. */
    void leave(int depth) {
        shared.budget.nesting -= depth;
    }
}
