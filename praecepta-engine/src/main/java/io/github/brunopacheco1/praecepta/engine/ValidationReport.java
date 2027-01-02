/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;

/**
 * Static analysis of a decision table, computed when the engine is built. It is exact: every issue
 * corresponds to inputs that actually occur, and every input region is examined (gaps, and pairs of
 * overlapping rules or of rules with conflicting outputs, are each capped at 100 entries), except where
 * the analysis cannot decide, which it leaves unreported rather than report wrongly: rules whose cells
 * compare with another input are judged only as rules that may be unreachable, and those cells by their
 * types alone ({@link Kind#UNMATCHABLE_CELL}), and in a table with several
 * list columns a rule, or the table's gaps, go unreported when a list column can leave more than 1024
 * different sets of rules.
 *
 * <p>A {@link DecisionGraph} reports what is wrong with its decision model the same way: cycles of required decisions,
 * missing requirements and type mismatches ({@link Kind#DECISION_CYCLE}, {@link Kind#MISSING_REQUIREMENT},
 * {@link Kind#TYPE_MISMATCH}), logic whose own type is not its decision's ({@link Kind#CONFLICTING_TYPE_REF}), names
 * that start with a FEEL keyword ({@link Kind#INVALID_NAME}), what it
 * does not evaluate ({@link Kind#UNSUPPORTED_FEATURE}), Java functions that are not on the application's list
 * ({@link Kind#EXTERNAL_FUNCTION}, {@link Kind#UNUSED_EXTERNAL_FUNCTION}), literal expressions
 * that are not valid FEEL ({@link Kind#INVALID_EXPRESSION}) and decisions whose
 * value is always null ({@link Kind#ALWAYS_NULL}), beside each of its tables' own reports. A release may add kinds, so a
 * {@code switch} over {@link Kind} should keep a {@code default} branch.
 *
 * @param issues findings, most severe first
 */
public record ValidationReport(List<Issue> issues) {

    public ValidationReport {
        issues = List.copyOf(issues);
    }

    public enum Severity {
        WARNING,
        ERROR;

        /**
         * Reads a {@code failOn} setting, as every build-tool and framework integration does: {@code ERROR},
         * {@code WARNING} or {@code NONE}, in any case and with surrounding whitespace ignored.
         *
         * @return the severity, or null for {@code NONE}, which fails on no validation issue
         * @throws IllegalArgumentException for any other value, null and blank included; its message,
         *                                  {@code must be ERROR, WARNING or NONE, not <value>}, follows the
         *                                  setting's name as the tool spells it
         */
        public static @Nullable Severity failOn(@Nullable String value) {
            var text = value == null ? "" : value.strip().toUpperCase(Locale.ROOT);
            return switch (text) {
                case "NONE" -> null;
                case "ERROR" -> ERROR;
                case "WARNING" -> WARNING;
                default -> throw new IllegalArgumentException("must be ERROR, WARNING or NONE, not " + value);
            };
        }
    }

    public enum Kind {
        /**
         * No input ever selects this rule: earlier or higher-priority rules match every input it matches (FIRST, PRIORITY).
         * A rule that matches no input at all is an {@link #UNMATCHABLE_CELL} instead.
         */
        UNREACHABLE_RULE(Severity.WARNING),
        /**
         * Two rules that some inputs match together (UNIQUE): evaluating those inputs raises a violation. At most 100
         * pairs are listed, the first in rule order: rules that each name another value of a list column all overlap.
         */
        OVERLAPPING_RULES(Severity.ERROR),
        /** Two rules with different outputs that some inputs match together (ANY): a violation. At most 100 pairs are listed. */
        CONFLICTING_OUTPUTS(Severity.ERROR),
        /**
         * Declared input values that no rule matches (evaluation returns the default output, or none). Only reported
         * when every string column the rules constrain declares its input values; at most 100 gaps are
         * listed.
         */
        GAP(Severity.WARNING),
        /**
         * A default output that no input can reach: the table is complete, as every input, with a missing value in
         * any column too, matches some rule, so the default is never given. DMN 1.5, 10.3.2.10: "A complete decision
         * table SHALL NOT specify a default output value." A column holding lists is searched as every list it
         * takes, a missing one and ones holding missing elements included. Rules that compare with another input are
         * left out of the search, as from the other analyses, so a table that is complete only through them is not
         * reported.
         */
        UNREACHABLE_DEFAULT_OUTPUT(Severity.ERROR),
        /**
         * Decisions of a decision model that require one another in a cycle, directly or indirectly ({@code DecisionGraph}):
         * DMN 1.5, 6.3.7, "a Decision element SHALL not require itself, directly or indirectly". None of them, nor any
         * decision that requires one of them, can be evaluated. The detail names the cycle.
         */
        DECISION_CYCLE(Severity.ERROR),
        /**
         * A decision of a decision model that requires a decision or an input data the model does not have, or one of
         * the other kind, or whose logic reads a name none of its information requirements provides (DMN 1.5, 6.3.13, and
         * 7.3.4: "each variable that is referenced by a decision's expression must be associated with a required decision,
         * required input data, or required knowledge"). It cannot be evaluated, nor can any decision that requires it.
         * The detail names the decision and what is missing.
         */
        MISSING_REQUIREMENT(Severity.ERROR),
        /**
         * A value one element of a decision model gives a decision that cannot fit where it goes: a value of another type
         * than the decision table input it feeds (a string into a number column, a list into a column of single values),
         * or a path into a value that has no such component. The decision cannot be evaluated, nor can any decision that
         * requires it. The detail names the decision, the value and both types.
         */
        TYPE_MISMATCH(Severity.ERROR),
        /**
         * Logic of a decision model that DMN 1.5 defines but Praecepta does not evaluate, such as an external
         * function a literal expression defines (DMN 1.5, 10.3.2.13.3), or a path a decision table's column
         * reads to a property of a date, time or duration ({@code Birth.year}, Table 65). The model is not wrong: the
         * detail names the decision and what it uses. Where the application gives a list of Java functions, one that a model
         * defines is not reported so, but as an {@link #EXTERNAL_FUNCTION} if it is not on the list.
         * The decision cannot be evaluated, nor can any decision that requires it.
         */
        UNSUPPORTED_FEATURE(Severity.ERROR),
        /**
         * A decision of a decision model whose literal expression is not valid FEEL (DMN 1.5, chapter 10): a syntax error,
         * or a type its {@code instance of} or a function's parameters name that neither FEEL nor the model's item
         * definitions define. A decision table with such an entry is rejected when the graph is built
         * ({@code InvalidDecisionTableException}), as one read alone is. The decision cannot be evaluated, nor can any
         * decision that requires it; the detail names the decision and the error.
         */
        INVALID_EXPRESSION(Severity.ERROR),
        /**
         * A decision whose logic declares a {@code typeRef} of its own that names another type than the decision's
         * variable: DMN 1.5, 7.3.1, "If an instance of Expression that defines the output of a Decision element includes
         * a typeRef, the referenced type SHALL be the same as the type of the containing Decision element". It holds for
         * any expression that is a decision's logic: a literal expression, a decision table or another boxed expression.
         * Two {@code typeRef}s are the same type when they name the same type once their item definitions are resolved
         * ({@code number}, and an item definition {@code tNumber} of base type {@code number}, are); allowed values do not
         * count, as they are no part of the type an element is read as. {@code DmnReader} finds it
         * ({@code DecisionModel.Decision#typeRefConflict}, {@code DecisionTable#typeRefConflict}). A decision table's is in
         * the table's own report: its engine's, or the graph's {@code validationReport(decision)}. The model is not valid,
         * but the decision is evaluated, its value bound to its variable's type (10.3.2.9.4); the detail names the
         * decision, the expression and both types.
         */
        CONFLICTING_TYPE_REF(Severity.ERROR),
        /**
         * A name of a decision model that starts with a FEEL keyword ({@code for x}, {@code if then}): DMN 1.5, 10.3.1.4,
         * "A name start (grammar rule 26) SHALL NOT be a literal terminal symbol." It holds for the names of input data,
         * decisions, business knowledge models, the components of item definitions and the entries of contexts, which
         * FEEL reads. A later word may be a keyword ({@code date of birth}). The model is not valid, but it is evaluated:
         * an expression reads such a name where it is in scope; the detail names the element and the keyword.
         */
        INVALID_NAME(Severity.ERROR),
        /**
         * A decision whose value DMN 1.5 defines as null whatever its inputs: its literal expression combines operands FEEL
         * does not combine, such as a string and a number, or reads a component its type does not have (FEEL gives
         * null, DMN 1.5, 10.3.2.15, Tables 56 to 59), or
         * its logic gives values of a type that does not conform to the type its variable declares (10.3.2.9.4, binding
         * contexts). The decision is evaluated, to null, and so are the decisions that require it; the detail names the
         * decision and both types. In a decision table's report, an output entry whose value is so null: its operands
         * do not combine, or it gives values of another type than its output's; the rule is evaluated, the output null,
         * and the issue names the rule ({@code ruleIds}) and the output. In the report of a table evaluated without its
         * model, also an input expression, a cell or an output entry of which a part is so null, as it reads a component
         * ({@code customer.age > 17}) of an input, which is one simple value there.
         */
        ALWAYS_NULL(Severity.WARNING),
        /**
         * FEEL of which a part never works on values of the types of what it reads, whatever they are, though the whole may give a
         * value: {@code amount > 5} for a string, which is null, a condition that is no boolean, which never holds, or
         * {@code string length} of a number. Reported for the input expressions and output entries of a decision table, evaluated
         * through a graph or alone, and for a decision's literal or boxed expression; not for a cell, of which one test of several
         * may never hold by design. The FEEL is evaluated; the detail says which it is, and why.
         */
        NEVER_WORKS(Severity.WARNING),
        /**
         * A decision whose model does not say enough, or whose table is evaluated without it. Reported where input data are given
         * as text, as by the framework integrations ({@link DecisionGraph.Builder#inputDataFromText}): an input data that the
         * decision's FEEL reads declares no type, so the text given for it is no number, date, boolean or list to that FEEL. Also by
         * the integrations for a table that needs its model to read its inputs ({@code DecisionModel.Decision#needsModel}), where
         * the model does not evaluate it, so that it is evaluated alone; and for one of a file evaluated through its graph, where
         * its engine, which evaluates it alone, takes other inputs than the model declares. The detail names the decision, and
         * the input data or why.
         */
        NEEDS_MODEL(Severity.WARNING),
        /**
         * A cell of a decision table that matches no value of its column, whatever the hit policy, so that its rule is lost:
         * one that holds for none of the column's declared input values, such as {@code "MULTI"} where they are
         * {@code "FAST","SMALL"}, as a value outside them is rejected, or for no value at all, such as
         * {@code < time("00:00:00")}. A cell that a missing value satisfies, which every column takes, is not reported so.
         *
         * <p>In a DMN table, also a cell in the full FEEL language whose types show that no value of the column satisfies it
         * ({@link io.github.brunopacheco1.praecepta.engine.feel.FeelUnaryTests#mismatch}): above all a condition on other
         * inputs ({@code kind = "A"}) in a column that is not boolean, as DMN 1.5, 7.3.2, compares its boolean with the input.
         * A missing value may still match such a cell, so the detail does not say that the rule never matches. A cell is not
         * reported where the type of something it reads is not known.
         *
         * <p>The table is evaluated all the same. {@code ruleIds} names the rule; the detail names it, the column and the
         * cell, and says why.
         */
        UNMATCHABLE_CELL(Severity.WARNING),
        /**
         * A decision of a decision model that needs a Java function that is not on the list the application gives
         * ({@link io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions}): its own logic defines the function, or a
         * business knowledge model does that the decision requires, directly or not. The decision cannot be evaluated, nor can
         * any decision that requires it; the others can. The detail names the element that defines the function, and the
         * function as the model writes it, with the number of its parameters. It says the same of a function nobody listed, a
         * class that does not exist, another spelling of the signature and another number of parameters. Without a list, such
         * a function is an {@link #UNSUPPORTED_FEATURE}.
         */
        EXTERNAL_FUNCTION(Severity.ERROR),
        /**
         * A business knowledge model that defines a Java function that is not on the list the application gives, and that no
         * decision requires, directly or not. Every decision is evaluated; the business knowledge model cannot be
         * ({@code DecisionGraph#invokeKnowledgeModel}). The detail is that of an {@link #EXTERNAL_FUNCTION}.
         */
        UNUSED_EXTERNAL_FUNCTION(Severity.WARNING);

        private final Severity severity;

        Kind(Severity severity) {
            this.severity = severity;
        }

        public Severity severity() {
            return severity;
        }
    }

    /**
     * @param kind    what was found
     * @param ruleIds identifiers ({@code Praeceptum.priority}) of the rules involved, in rule order
     *                (empty for gaps and for an unreachable default output)
     * @param detail  for gaps, the uncovered region, e.g. {@code country = "FR", age in (18..21)};
     *                columns not mentioned may take any declared value; for the issues of a decision model
     *                ({@link Kind#DECISION_CYCLE}, {@link Kind#MISSING_REQUIREMENT}, {@link Kind#TYPE_MISMATCH},
     *                {@link Kind#UNSUPPORTED_FEATURE}, {@link Kind#INVALID_EXPRESSION}, {@link Kind#CONFLICTING_TYPE_REF},
     *                {@link Kind#INVALID_NAME}, {@link Kind#ALWAYS_NULL}, {@link Kind#NEVER_WORKS}, {@link Kind#NEEDS_MODEL},
     *                {@link Kind#EXTERNAL_FUNCTION}, {@link Kind#UNUSED_EXTERNAL_FUNCTION}), what is
     *                found, naming the decision; for a cell that matches no value ({@link Kind#UNMATCHABLE_CELL}), the
     *                rule, the column, the cell and why. Null otherwise.
     * @param example for gaps, one concrete uncovered input (columns not mentioned: any value).
     *                Empty otherwise.
     */
    public record Issue(Kind kind, List<Integer> ruleIds, @Nullable String detail, Map<String, @Nullable Object> example) {

        // an explicit canonical constructor: javac drops a type argument's @Nullable from a compact one's parameters
        public Issue(Kind kind, List<Integer> ruleIds, @Nullable String detail, Map<String, @Nullable Object> example) {
            this.kind = kind;
            this.ruleIds = List.copyOf(ruleIds);
            this.detail = detail;
            this.example = Collections.unmodifiableMap(new LinkedHashMap<>(example));
        }

        public Issue(Kind kind, List<Integer> ruleIds) {
            this(kind, ruleIds, null, Map.of());
        }

        public Severity severity() {
            return kind.severity();
        }

        @Override
        public String toString() {
            return switch (kind) {
                case UNREACHABLE_RULE -> "WARNING rule %s can never be selected".formatted(ruleIds.getFirst());
                case OVERLAPPING_RULES -> "ERROR rules %s both match some inputs (UNIQUE)".formatted(ruleIds);
                case CONFLICTING_OUTPUTS -> "ERROR rules %s both match some inputs but differ in outputs (ANY)".formatted(ruleIds);
                case GAP -> "WARNING no rule matches " + detail;
                case UNREACHABLE_DEFAULT_OUTPUT -> "ERROR every input matches a rule, so the default output is never given "
                        + "(a complete table declares no default output: DMN 1.5, 10.3.2.10)";
                case DECISION_CYCLE, MISSING_REQUIREMENT, TYPE_MISMATCH, UNSUPPORTED_FEATURE, INVALID_EXPRESSION, CONFLICTING_TYPE_REF,
                        INVALID_NAME, EXTERNAL_FUNCTION -> "ERROR " + detail;
                case ALWAYS_NULL, NEVER_WORKS, NEEDS_MODEL, UNMATCHABLE_CELL, UNUSED_EXTERNAL_FUNCTION -> "WARNING " + detail;
            };
        }
    }

    /**
     * The issue of a decision whose logic declares another type than the decision ({@link Kind#CONFLICTING_TYPE_REF}), as a
     * decision graph and a decision table's engine report it alike.
     */
    static Issue conflictingTypeRef(String decision, DecisionModel.TypeRefConflict conflict) {
        var element = conflict.expression().replaceAll("([A-Z])", " $1").toLowerCase(Locale.ROOT);
        var detail = ("decision '%s' declares the type '%s', but its %s declares '%s'; the type of the expression that defines a "
                + "decision's output SHALL be the same as the decision's (DMN 1.5, 7.3.1), so its value is bound to '%s' (10.3.2.9.4)")
                .formatted(decision, conflict.variableTypeRef(), element, conflict.expressionTypeRef(), conflict.variableTypeRef());
        return new Issue(Kind.CONFLICTING_TYPE_REF, List.of(), detail, Map.of());
    }

    /**
     * The issue of a name that starts with a FEEL keyword ({@link Kind#INVALID_NAME}).
     *
     * @param element the element the name is of, as the detail names it: {@code input data 'for x'}
     */
    static Issue keywordName(String element, String keyword) {
        var detail = ("%s starts with the FEEL keyword '%s'; a name SHALL NOT start with one (DMN 1.5, 10.3.1.4: \"A name start "
                + "(grammar rule 26) SHALL NOT be a literal terminal symbol.\")").formatted(element, keyword);
        return new Issue(Kind.INVALID_NAME, List.of(), detail, Map.of());
    }

    public boolean isEmpty() {
        return issues.isEmpty();
    }

    /** Whether any issue is at least as severe as {@code severity}. */
    public boolean hasIssuesAtLeast(Severity severity) {
        return issues.stream().anyMatch(issue -> issue.severity().compareTo(severity) >= 0);
    }

    public List<Issue> issues(Kind kind) {
        return issues.stream().filter(issue -> issue.kind() == kind).toList();
    }

    @Override
    public String toString() {
        return issues.isEmpty() ? "no issues" : issues.stream().map(Issue::toString).collect(Collectors.joining("\n"));
    }
}
