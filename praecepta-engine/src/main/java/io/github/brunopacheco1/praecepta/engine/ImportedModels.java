/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import io.github.brunopacheco1.praecepta.engine.beans.DecisionLogic;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionModel;
import io.github.brunopacheco1.praecepta.engine.beans.DecisionTable;
import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;
import io.github.brunopacheco1.praecepta.engine.feel.FeelType;

/**
 * A decision model and the models it imports (DMN 1.5, 6.3.3), as one: every element of every model, each model once
 * (by namespace, so a model two others import is one), under its name in the graph: the root model's elements under
 * their own names, an imported model's under the names the path of imports that first reaches it gives them
 * ({@code Model B.modelA.Person name}). Each element keeps the names its own model reads, in FEEL and in its requirements:
 * its model's own elements by their names, and those of the models it imports by the names each import gives them
 * ({@code modelA.Greet the Person}), which {@link Flat#aliases} maps to the elements' names in the graph. A decision
 * service's parameters and outputs keep their names in its own model too, which whatever invokes it gives and reads them
 * by: {@link Flat#ownServices}.
 */
final class ImportedModels {

    /**
     * The model as one.
     *
     * @param model       every element of every model, under its name in the graph, requirements by those names too
     * @param aliases     by element (its name in the graph), the names its own model reads, each to its element's name in
     *                    the graph; none for an element of the root model of a model that imports none
     * @param byModel     by imported model's namespace, the prefix of its elements' names in the graph
     * @param ownServices each of {@code model}'s decision services, in their order, as its own model has it: itself, its
     *                    parameters and its outputs by the names that model reads them by
     */
    record Flat(DecisionModel model, Map<String, Map<String, String>> aliases, Map<String, String> byModel,
            List<DecisionModel.DecisionService> ownServices) {
    }

    /** Each model's prefix: what precedes its elements' names in the graph; empty for the root model. */
    private final Map<DecisionModel, String> prefixes = new IdentityHashMap<>();
    /** The root model, and the one instance of each model it imports, by namespace: the model read, not a placeholder. */
    private final DecisionModel root;
    private final Map<String, DecisionModel> byNamespace;
    /** The models, the root first, then the others as the imports first reach them, breadth first. */
    private final List<DecisionModel> order = new ArrayList<>();

    // The parts of the model as one, which add(...) fills, model after model:
    private final List<DecisionModel.InputData> inputData = new ArrayList<>();
    private final List<DecisionModel.Decision> decisions = new ArrayList<>();
    private final List<DecisionModel.BusinessKnowledgeModel> knowledgeModels = new ArrayList<>();
    private final List<DecisionModel.DecisionService> services = new ArrayList<>();
    private final List<DecisionModel.DecisionService> ownServices = new ArrayList<>();
    private final Map<String, FeelType> types = new LinkedHashMap<>();
    private final Map<String, Map<String, String>> aliases = new LinkedHashMap<>();
    private final Map<String, String> byModel = new LinkedHashMap<>();
    /** By name in the graph, the model whose element it names. */
    private final Map<String, DecisionModel> owners = new HashMap<>();

    private ImportedModels(DecisionModel root) {
        this.root = root;
        this.byNamespace = root.importedModels();
    }

    /**
     * The model and those it imports, as one; the model itself where it imports none.
     *
     * @throws InvalidDecisionTableException if an import brings together two elements of one name ({@link #names})
     */
    static Flat flatten(DecisionModel root) {
        if (root.imports().isEmpty()) {
            return new Flat(root, Map.of(), Map.of(), root.decisionServices());
        }
        var models = new ImportedModels(root);
        models.reach();
        models.order.forEach(models::add);
        var flat = new DecisionModel(root.name(), models.inputData, models.decisions, models.knowledgeModels, models.services, models.types,
                root.namespace(), List.of());
        return new Flat(flat, models.aliases, models.byModel, models.ownServices);
    }

    /** Finds every model the root imports, directly or not, each once, and gives each its prefix; with a queue of its own. */
    private void reach() {
        var pending = new ArrayDeque<DecisionModel>();
        prefixes.put(root, "");
        order.add(root);
        pending.add(root);
        while (!pending.isEmpty()) {
            var model = pending.poll();
            for (var imported : model.imports()) {
                var child = canonical(imported.model());
                if (!prefixes.containsKey(child)) {
                    prefixes.put(child, prefixes.get(model) + (imported.name().isEmpty() ? "" : imported.name() + "."));
                    order.add(child);
                    pending.add(child);
                }
            }
        }
    }

    /** Adds a model's elements under their names in the graph, each requiring its requirements by their names in the graph. */
    private void add(DecisionModel model) {
        var prefix = Objects.requireNonNull(prefixes.get(model), "every model reached has a prefix");
        byModel.putIfAbsent(model.namespace(), prefix);
        var local = names(model);
        for (var element : elements(model)) {
            own(owners, prefix + element, model);
        }
        model.types().forEach(types::putIfAbsent);
        for (var input : model.inputData()) {
            inputData.add(new DecisionModel.InputData(prefix + input.name(), input.type()));
            aliases.put(prefix + input.name(), local);
        }
        for (var decision : model.decisions()) {
            var name = prefix + decision.name();
            var logic = decision.logic() instanceof DecisionLogic.Table(var table, var type) && !prefix.isEmpty()
                    ? new DecisionLogic.Table(renamed(table, name), type) : decision.logic();
            decisions.add(new DecisionModel.Decision(name, global(decision.requiredDecisions(), local),
                    global(decision.requiredInputs(), local), global(decision.requiredKnowledge(), local), logic,
                    decision.typeRefConflict(), decision.needsModel(), decision.untypedInputs()));
            aliases.put(name, local);
        }
        for (var knowledgeModel : model.knowledgeModels()) {
            var name = prefix + knowledgeModel.name();
            knowledgeModels.add(new DecisionModel.BusinessKnowledgeModel(name, global(knowledgeModel.requiredKnowledge(), local),
                    knowledgeModel.logic()));
            aliases.put(name, local);
        }
        for (var service : model.decisionServices()) {
            var name = prefix + service.name();
            services.add(new DecisionModel.DecisionService(name, global(service.outputDecisions(), local),
                    global(service.encapsulatedDecisions(), local), global(service.inputDecisions(), local),
                    global(service.inputData(), local), service.type()));
            ownServices.add(service);
            aliases.put(name, local);
        }
    }

    /**
     * The one instance of a model of that namespace, so a model two others import is one; for an import that closes a cycle,
     * which holds a model of that namespace without elements, the model that was read (#211).
     */
    private DecisionModel canonical(DecisionModel model) {
        if (model.namespace().isEmpty()) {
            return model;
        }
        return model.namespace().equals(root.namespace()) ? root : byNamespace.getOrDefault(model.namespace(), model);
    }

    /**
     * The names a model reads, each to its element's name in the graph: its own elements' names, and the names each of its
     * imports gives the imported model's elements.
     *
     * @throws InvalidDecisionTableException if one name is that of two elements: of the model and of one it imports
     *                                       without a name, for instance. Which one a requirement or FEEL means is not
     *                                       said, so the model is rejected, wherever it is imported from
     */
    private Map<String, String> names(DecisionModel model) {
        var prefix = prefixes.get(model);
        var names = new LinkedHashMap<String, String>();
        var read = new HashMap<String, DecisionModel>();
        for (var element : elements(model)) {
            names.put(element, prefix + element);
            own(read, element, model);
        }
        for (var imported : model.imports()) {
            var child = canonical(imported.model());
            var childPrefix = prefixes.get(child);
            for (var element : elements(child)) {
                names.put(imported.qualified(element), childPrefix + element);
                own(read, imported.qualified(element), child);
            }
        }
        return Map.copyOf(names);
    }

    /** Notes the model whose element has a name; two models' elements may not have the same. */
    private static void own(Map<String, DecisionModel> owners, String name, DecisionModel model) {
        var other = owners.putIfAbsent(name, model);
        if (other != null && other != model) {
            throw new InvalidDecisionTableException(("'%s' names two elements once the models are imported: one of %s and one of %s. Their names "
                    + "must differ (DMN 1.5, 6.3.7 and 6.3.11): give the import another name").formatted(name, described(other), described(model)));
        }
    }

    private static String described(DecisionModel model) {
        return "the decision model '%s'%s".formatted(model.name(), model.namespace().isEmpty() ? "" : " (" + model.namespace() + ")");
    }

    private static List<String> elements(DecisionModel model) {
        var names = new ArrayList<String>();
        model.inputData().forEach(input -> names.add(input.name()));
        model.decisions().forEach(decision -> names.add(decision.name()));
        model.knowledgeModels().forEach(knowledgeModel -> names.add(knowledgeModel.name()));
        model.decisionServices().forEach(service -> names.add(service.name()));
        return names;
    }

    private static List<String> global(List<String> names, Map<String, String> local) {
        return names.stream().map(name -> local.getOrDefault(name, name)).toList();
    }

    private static DecisionTable renamed(DecisionTable table, String name) {
        return new DecisionTable(name, table.hitPolicy(), table.aggregation(), table.inputs(), table.outputs(), table.rules(),
                table.feelCells(), table.listInputs(), table.typeRefConflict());
    }
}
