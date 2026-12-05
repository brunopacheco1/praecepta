# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
"""Summarises a run of run-benchmarks.sh: reads the JMH JSON files of a results directory and writes
summary.md (tables per suite) and results.csv (one row per measurement) into it.

    python3 praecepta-benchmarks/summarise.py <results directory>
"""

import csv
import json
import statistics
import sys
from pathlib import Path

ENGINES = ["praecepta", "camunda", "drools"]
EVALUATION_SUITES = [
    ("scale", "Latency by table size",
     "One decision on one thread, mean (± 99.9% confidence interval). `synthetic` tables have string columns, "
     "`mixed` ones string, number and date columns, `lookup` ones string columns with many values (a code per "
     "rule); all COLLECT. `real` is the 119-rule FIRST table."),
    ("columns", "Latency by number of columns", "1,000 rules; `x<n>` is the number of input columns."),
    ("policies", "Latency by hit policy",
     "The same 1,000 mixed rules under FIRST, PRIORITY and RULE ORDER (COLLECT is in the size table), and "
     "1,000 non-overlapping rules under UNIQUE."),
    ("nomatch", "Latency when no rule matches", "Inputs with values the table does not cover."),
]
LIFECYCLE_SUITES = [
    ("build", "Building the engine from DMN",
     "Read the DMN document and build a ready engine, in a warm JVM. Milliseconds."),
    ("first-decision", "First decision in a fresh JVM",
     "Read the DMN document, build the engine and evaluate one input, in a new JVM with nothing loaded. "
     "Milliseconds, mean over the forks."),
]
FEATURES = [
    ("bkm", "MonthlyPayment",
     "business knowledge models: a boxed invocation of a literal expression, and a FEEL call of a decision table"),
    ("context", "Quote", "a boxed context whose entries read one another, with a nested context and a final result"),
    ("relation", "ShippingPrice", "a boxed relation of 24 rows, queried with a filter, a path and `min`"),
    ("lists", "OrderTotal",
     "FEEL over a list of 1 to 20 structured lines: `for`, `every`, a filter, a path, `sum`, `count` and `min`"),
    ("strings", "Label",
     "string built-ins: `substring`, `upper case`, `lower case`, `split`, `string join`, `matches`, `replace` and "
     "`string length`"),
    ("dates", "Schedule",
     "date built-ins and arithmetic: `years and months duration`, `day of week`, `week of year` and a date plus `P1M`"),
    ("boxed", "Score", "the boxed filter, iterator (`for`), quantifiers (`some`, `every`) and conditional of DMN 1.4"),
]
BASE_MODES = [
    ("runtime", "Runtime loading", "the DMN document read at startup (`DmnReader`, `DecisionGraph.read`), inputs as maps"),
    ("generated", "Generated classes", "the classes praecepta-maven-plugin generates, inputs as their typed records"),
    ("native", "Native image", "the same generated classes compiled by GraalVM's `native-image`"),
]
# the native images Oracle GraalVM builds (ORACLE_GRAALVM_HOME, #237), compared with the native mode's
NATIVE_VARIANTS = [
    ("oracle", "Native, Oracle GraalVM",
     "the native image built by Oracle GraalVM with its defaults: Serial GC, profiles inferred by its machine-learning "
     "model"),
    ("oracle-pgo", "Native, Oracle GraalVM, PGO",
     "with profile-guided optimisation, from a training run of the harness on the measured workload"),
    ("oracle-g1", "Native, Oracle GraalVM, G1", "with the G1 collector (`--gc=G1`)"),
    ("oracle-pgo-g1", "Native, Oracle GraalVM, PGO and G1", "with both"),
]
MODES = BASE_MODES + NATIVE_VARIANTS
NATIVE_MODES = ["native"] + [mode for mode, _, _ in NATIVE_VARIANTS]
MODELS = [
    ("real", "the bundled 119-rule FIRST table, generated with enums for its value lists"),
    ("mixed-1000", "1,000 COLLECT rules over string, number and date columns"),
    ("credit", "`MonthlyLimit`, a decision of a decision requirement graph (`graphs/credit.dmn`)"),
]
INPUT_PATHS = [
    ("map", "a map of strings, read by runtime loading"),
    ("strings", "the generated record with `String` components"),
    ("enums", "the generated record with enum components, for the columns' value lists"),
]
TO_MICROSECONDS = {"ns/op": 0.001, "us/op": 1, "ms/op": 1000}
TO_NANOSECONDS = {"ns/op": 1, "us/op": 1000, "ms/op": 1e6}
TO_MILLISECONDS = {"us/op": 0.001, "ms/op": 1, "s/op": 1000}


def load(directory, suite):
    path = directory / f"{suite}.json"
    return json.loads(path.read_text()) if path.exists() and path.stat().st_size else []


def number(value):
    if value >= 100:
        return f"{value:,.0f}"
    if value >= 10:
        return f"{value:.1f}"
    return f"{value:.2f}"


def measured(entry, units):
    """Score ± error in the unit of `units`; no error with a single measurement (JMH reports NaN)."""
    if not entry:
        return "–"
    metric = entry["primaryMetric"]
    scale = units[metric["scoreUnit"]]
    error = float(metric["scoreError"]) * scale  # JMH writes "NaN", a string, for a single measurement
    return number(metric["score"] * scale) + ("" if error != error else f" ± {number(error)}")


def allocation(entry):
    metric = entry.get("secondaryMetrics", {}).get("gc.alloc.rate.norm") if entry else None
    return f"{metric['score']:,.0f}" if metric else "–"


def ratio(engines, engine):
    fast, slow = engines.get("praecepta"), engines.get(engine)
    if not fast or not slow:
        return "–"
    return f"{slow['primaryMetric']['score'] / fast['primaryMetric']['score']:,.0f}×"


def by_table(entries):
    tables = {}
    for entry in entries:
        params = entry.get("params", {})
        tables.setdefault(params.get("table"), {})[params.get("engine")] = entry
    return tables


def grid(header, rows, text_columns=1):
    """A Markdown table; the first `text_columns` columns are left-aligned, the others right-aligned."""
    alignment = "|" + "---|" * text_columns + "---:|" * (len(header) - text_columns)
    return ["| " + " | ".join(header) + " |", alignment] + ["| " + " | ".join(row) + " |" for row in rows]


def evaluation_section(entries, title, description):
    tables = by_table(entries)
    latency = [[f"`{table}`"] + [measured(engines.get(e), TO_MICROSECONDS) for e in ENGINES]
               + [ratio(engines, "camunda"), ratio(engines, "drools")]
               for table, engines in tables.items()]
    memory = [[f"`{table}`"] + [allocation(engines.get(e)) for e in ENGINES] for table, engines in tables.items()]
    return ([f"## {title}", "", description, "", "Latency in µs:", ""]
            + grid(["Table"] + ENGINES + ["Camunda / Praecepta", "Drools / Praecepta"], latency)
            + ["", "Memory allocated per decision, in bytes:", ""]
            + grid(["Table"] + ENGINES, memory) + [""])


def graph_section(entries):
    engines = {entry.get("params", {}).get("engine"): entry for entry in entries}
    latency = [["`MonthlyLimit`"] + [measured(engines.get(e), TO_MICROSECONDS) for e in ENGINES]
               + [ratio(engines, "camunda"), ratio(engines, "drools")]]
    memory = [["`MonthlyLimit`"] + [allocation(engines.get(e)) for e in ENGINES]]
    return (["## Decision requirement graph", "",
             "One decision of a graph on one thread: a literal expression that requires a decision table, which "
             "requires another (`graphs/credit.dmn`).", "", "Latency in µs:", ""]
            + grid(["Decision"] + ENGINES + ["Camunda / Praecepta", "Drools / Praecepta"], latency)
            + ["", "Memory allocated per decision, in bytes:", ""]
            + grid(["Decision"] + ENGINES, memory) + [""])


def if_supported(engines, engine, value):
    return value if engine in engines else "not supported"


def features_section(runs):
    """`runs`: model -> {engine: entry}, for the models that ran; an engine a model lacks cannot evaluate it."""
    models = [(model, decision, text) for model, decision, text in FEATURES if model in runs]
    latency = [[f"`{model}` (`{decision}`)"]
               + [if_supported(runs[model], e, measured(runs[model].get(e), TO_MICROSECONDS)) for e in ENGINES]
               + [ratio(runs[model], "camunda"), ratio(runs[model], "drools")]
               for model, decision, _ in models]
    memory = [[f"`{model}` (`{decision}`)"]
              + [if_supported(runs[model], e, allocation(runs[model].get(e))) for e in ENGINES]
              for model, decision, _ in models]
    return (["## Decision logic beyond a decision table", "",
             "One decision of each model under `features/`, on one thread. Each engine is checked against the "
             "model's answers, computed in plain Java, before it is timed; \"not supported\" marks an engine that "
             "cannot read or evaluate the model.", ""]
            + [f"- `{model}`: {text}." for model, _, text in models]
            + ["", "Latency in µs:", ""]
            + grid(["Model (decision)"] + ENGINES + ["Camunda / Praecepta", "Drools / Praecepta"], latency)
            + ["", "Memory allocated per decision, in bytes:", ""]
            + grid(["Model (decision)"] + ENGINES, memory) + [""])


def tails_section(entries):
    rows = []
    for entry in entries:
        percentiles = entry["primaryMetric"]["scorePercentiles"]
        rows.append([f"`{entry['params']['table']}`", entry["params"]["engine"]]
                    + [number(percentiles[q]) for q in ("50.0", "90.0", "99.0", "99.9", "100.0")])
    return (["## Latency distribution", "", "One decision on one thread, in µs.", ""]
            + grid(["Table", "Engine", "p50", "p90", "p99", "p99.9", "max"], rows, 2) + [""])


def throughput_section(runs):
    """`runs`: (table, engine) -> {threads: entry}."""
    threads = sorted({t for values in runs.values() for t in values})
    rows = [[f"`{table}`", engine]
            + [number(values[t]["primaryMetric"]["score"]) if t in values else "–" for t in threads]
            for (table, engine), values in runs.items()]
    return (["## Throughput with a shared engine", "",
             "Decisions per millisecond, all threads together, one engine instance shared by every thread.", ""]
            + grid(["Table", "Engine"] + [f"{t} thread{'s' if t > 1 else ''}" for t in threads], rows, 2) + [""])


def lifecycle_section(entries, title, description):
    rows = [[f"`{table}`"] + [measured(engines.get(e), TO_MILLISECONDS) for e in ENGINES]
            for table, engines in by_table(entries).items()]
    return [f"## {title}", "", description, ""] + grid(["Table"] + ENGINES, rows) + [""]


def modes(directory):
    """The modes harness's runs (modes.txt), by (model, mode), in the order they ran: the median time to the first
    answer over the "first" runs (with their count, minimum and maximum), the peak memory at the first answer and
    in the steady run (kB), the steady run's latencies (ns), the jar or executable size (bytes), and the throughput
    runs' decisions per ms by thread count ("throughput"). Empty without modes.txt."""
    path = directory / "modes.txt"
    if not path.exists():
        return {}
    lines = path.read_text().splitlines()
    header = lines[0].split("\t")
    runs = {}
    for line in lines[1:]:
        row = dict(zip(header, line.split("\t")))
        runs.setdefault((row["model"], row["mode"]), []).append(row)

    def value(text):
        return None if text in ("-", "") else float(text)

    result = {}
    for key, rows in runs.items():
        first = [value(r["first_ms"]) for r in rows if r["run"] == "first"]
        main = [value(r["main_ms"]) for r in rows if r["run"] == "first"]
        rss_first = [value(r["rss_kb"]) for r in rows if r["run"] in ("first", "first-rss") and value(r["rss_kb"])]
        steady = next((r for r in rows if r["run"] == "steady"), None)
        entry = {
            "first_ms": statistics.median(first) if first else None,
            "first_min_ms": min(first) if first else None,
            "first_max_ms": max(first) if first else None,
            "first_runs": len(first),
            "main_ms": statistics.median(main) if main else None,
            "rss_first_kb": statistics.median(rss_first) if rss_first else None,
            "size_bytes": value(rows[0]["size_bytes"]),
            "throughput": {int(r["threads"]): value(r["ops_ms"]) for r in rows
                           if r["run"] == "throughput" and value(r.get("ops_ms", "-")) is not None},
        }
        for name in ("rss_kb", "decisions", "mean_ns", "p50_ns", "p90_ns", "p99_ns", "p999_ns", "max_ns", "timer_ns"):
            entry[name] = value(steady[name]) if steady else None
        result[key] = entry
    return result


def jmh_modes(directory):
    """ModesBenchmark (modes-jmh.json) by (model, mode) and JMH mode ("avgt", "sample")."""
    return {(e["params"]["model"], e["params"]["mode"], e["mode"]): e for e in load(directory, "modes-jmh")}


def jmh_modes_throughput(directory):
    """ModesThroughputBenchmark (modes-throughput-<threads>.json) by (model, mode, threads)."""
    return {(e["params"]["model"], e["params"]["mode"], e["threads"]): e for suite in modes_throughput_suites(directory)
            for e in load(directory, suite)}


def modes_throughput_suites(directory):
    """The modes-throughput-<threads> suites of a run, by thread count."""
    return sorted((p.stem for p in directory.glob("modes-throughput-*.json")), key=lambda name: int(name.rsplit("-", 1)[1]))


def megabytes(kilobytes):
    return "–" if kilobytes is None else f"{kilobytes / 1024:,.0f}"


def optional(value, digits=None):
    if value is None:
        return "–"
    return number(value) if digits is None else f"{value:,.{digits}f}"


def modes_section(directory):
    runs = modes(directory)
    jmh = jmh_modes(directory)
    models = [(model, text) for model, text in MODELS if any(key[0] == model for key in runs)]
    names = {mode: name for mode, name, _ in MODES}
    out = ["## Praecepta in its three modes", "",
           "Each mode, on each model, in fresh processes started by `run-benchmarks.sh` and timed by a plain `main` "
           "harness (`ModesHarness`), as JMH does not run in a native image. Every mode's answers are checked against "
           "runtime loading's before timing.", ""]
    out += [f"- {name}: {text}." for mode, name, text in MODES if any(key[1] == mode for key in runs)]
    out += [f"- `{model}`: {text}." for model, text in models]
    if not any(key[1] in NATIVE_MODES for key in runs):
        out += ["", "No native image: GraalVM was not found, so the native mode did not run."]
    first = []
    steady = []
    for model, _ in models:
        for mode, name, _ in MODES:
            entry = runs.get((model, mode))
            if not entry:
                continue
            first.append([f"`{model}`", name,
                          f"{optional(entry['first_ms'])} ({optional(entry['first_min_ms'])}–{optional(entry['first_max_ms'])}, "
                          f"{entry['first_runs']} run{'' if entry['first_runs'] == 1 else 's'})",
                          optional(entry["main_ms"]), megabytes(entry["rss_first_kb"]), megabytes(entry["rss_kb"]),
                          "–" if entry["size_bytes"] is None else f"{entry['size_bytes'] / 1048576:,.1f}"])
            steady.append([f"`{model}`", name] + [optional(entry[k]) for k in ("mean_ns", "p50_ns", "p90_ns", "p99_ns", "p999_ns", "max_ns")])
    out += ["", "Start-up and memory: the time from process start to the first answer (median, with the range), to the "
            "start of `main`, the peak resident memory at the first answer and over the steady-state run, and the "
            "size of the jar (both JVM modes run the same jar, which needs a JVM besides) or of the executable:", ""]
    out += grid(["Model", "Mode", "First decision, ms", "Start of main, ms", "Peak RSS at first decision, MB",
                 "Peak RSS in steady state, MB", "Jar or executable, MB"], first, 2)
    out += ["", "Steady state, after the warm-up: nanoseconds per decision. The mean times one loop of decisions; the "
            "percentiles time each decision on its own, so they include reading the clock (`timer_ns` in "
            "`modes.txt`).", ""]
    out += grid(["Model", "Mode", "mean", "p50", "p90", "p99", "p99.9", "max"], steady, 2)
    agreement = []
    for model, _ in models:
        for mode in ("runtime", "generated"):
            entry, avgt, sample = runs.get((model, mode)), jmh.get((model, mode, "avgt")), jmh.get((model, mode, "sample"))
            if not entry or not avgt:
                continue
            jmh_mean = score_in(avgt, TO_NANOSECONDS)
            percentiles = sample["primaryMetric"]["scorePercentiles"] if sample else {}
            scale = TO_NANOSECONDS[sample["primaryMetric"]["scoreUnit"]] if sample else 1
            agreement.append([f"`{model}`", names[mode], optional(entry["mean_ns"]), measured(avgt, TO_NANOSECONDS),
                              f"{entry['mean_ns'] / jmh_mean:.2f}" if entry["mean_ns"] else "–",
                              optional(entry["p50_ns"]), optional(percentiles["50.0"] * scale) if percentiles else "–",
                              optional(entry["p99_ns"]), optional(percentiles["99.0"] * scale) if percentiles else "–"])
    if agreement:
        out += ["", "The harness against JMH (`ModesBenchmark`, the same deciders and workloads), for the JVM modes: "
                "nanoseconds per decision.", ""]
        out += grid(["Model", "Mode", "Harness mean", "JMH mean", "Harness / JMH", "Harness p50", "JMH p50",
                     "Harness p99", "JMH p99"], agreement, 2)
    thread_counts = sorted({t for entry in runs.values() for t in entry["throughput"]})
    if thread_counts:
        jmh_throughput = jmh_modes_throughput(directory)
        rows = []
        for model, _ in models:
            for mode, name, _ in MODES:
                entry = runs.get((model, mode))
                if not entry or not entry["throughput"]:
                    continue
                cells = []
                for t in thread_counts:
                    harness, reference = entry["throughput"].get(t), jmh_throughput.get((model, mode, t))
                    cells.append(optional(harness) + ("" if not reference else f" ({measured(reference, {'ops/ms': 1})})"))
                rows.append([f"`{model}`", name] + cells)
        out += ["", "Throughput: decisions per millisecond with one decider shared by every thread, each thread "
                "walking the workload from its own offset (the harness's `--threads`). In brackets, for the JVM "
                "modes, JMH's measurement of the same (`ModesThroughputBenchmark`).", ""]
        out += grid(["Model", "Mode"] + [f"{t} thread{'' if t == 1 else 's'}" for t in thread_counts], rows, 2)
    out += native_variants_section(runs, models)
    inputs = {e["params"]["input"]: e for e in load(directory, "modes-inputs")}
    if inputs:
        rows = [[f"`{name}`", text, measured(inputs[name], TO_NANOSECONDS), allocation(inputs[name])]
                for name, text in INPUT_PATHS if name in inputs]
        out += ["", "Input paths (`InputPathBenchmark`): the real table fed three ways, under JMH, in nanoseconds "
                "and bytes allocated per decision.", ""]
        out += grid(["Input", "As", "ns per decision", "Bytes per decision"], rows, 2)
    return out + [""]


def native_ratios(runs, model, mode, reference="native"):
    """A native image against another on one model, as ratios (mode / reference): the median first decision, the
    peak RSS in steady state, the steady state's mean and p99, the throughput by thread count, and the size. None
    where either lacks the measurement."""
    entry, base = runs.get((model, mode)), runs.get((model, reference))
    if not entry or not base:
        return None

    def ratio(key):
        return entry[key] / base[key] if entry.get(key) and base.get(key) else None
    return {key: ratio(key) for key in ("first_ms", "rss_kb", "mean_ns", "p99_ns", "size_bytes")} | {
        "throughput": {t: entry["throughput"][t] / base["throughput"][t] for t in entry["throughput"]
                       if base["throughput"].get(t)}}


def native_variants_section(runs, models):
    """The native images of Oracle GraalVM against the native mode (GraalVM Community, as published), when the run
    has both."""
    variants = [(mode, name) for mode, name, _ in NATIVE_VARIANTS if any(key[1] == mode for key in runs)]
    if not variants or not any(key[1] == "native" for key in runs):
        return []
    thread_counts = sorted({t for (_, mode), entry in runs.items() if mode in NATIVE_MODES for t in entry["throughput"]})
    rows = []
    for model, _ in models:
        for mode, name in variants:
            ratios = native_ratios(runs, model, mode)
            if not ratios:
                continue
            rows.append([f"`{model}`", name] + [optional(ratios[k], 2) for k in ("first_ms", "mean_ns", "p99_ns", "rss_kb")]
                        + [optional(ratios["throughput"].get(t), 2) for t in thread_counts]
                        + [optional(ratios["size_bytes"], 2)])
    out = ["", "Oracle GraalVM's native images against the native mode's (`native`, built by the GraalVM in "
           "`environment.txt`), on the same machine: each measurement as a ratio, variant / `native`. Below 1 is "
           "less time, memory or size; for throughput, above 1 is more decisions per ms. Oracle GraalVM is not open "
           "source (GraalVM Free Terms and Conditions); its PGO profile comes from a training run on the measured "
           "workload, which suits it better than a profile of production traffic would.", ""]
    return out + grid(["Model", "Image", "First decision", "Mean", "p99", "Peak RSS"]
                      + [f"Throughput, {t} thread{'' if t == 1 else 's'}" for t in thread_counts] + ["Size"], rows, 2)


def score_in(entry, units):
    metric = entry["primaryMetric"]
    return metric["score"] * units[metric["scoreUnit"]]


def write_csv(path, measurements):
    with open(path, "w", newline="") as file:
        writer = csv.writer(file)
        writer.writerow(["suite", "benchmark", "mode", "threads", "engine", "table", "model", "workload",
                         "score", "error", "unit", "alloc_bytes_per_op", "variant"])
        for suite, entry in measurements:
            params, metric = entry.get("params", {}), entry["primaryMetric"]
            alloc = entry.get("secondaryMetrics", {}).get("gc.alloc.rate.norm")
            writer.writerow([suite, entry["benchmark"].rsplit(".", 2)[-2], entry["mode"], entry["threads"],
                             params.get("engine"), params.get("table"), params.get("model", ""),
                             params.get("workload", ""),
                             metric["score"], metric["scoreError"], metric["scoreUnit"],
                             alloc["score"] if alloc else "",
                             # the Praecepta mode of ModesBenchmark, the input path of InputPathBenchmark
                             params.get("input", params.get("mode", "")) if suite.startswith("modes-") else ""])


def main(directory):
    out = ["# Benchmark results", ""]
    measurements = []
    environment = directory / "environment.txt"
    if environment.exists():
        out += ["```", environment.read_text().strip(), "```", ""]

    for suite, title, description in EVALUATION_SUITES:
        entries = load(directory, suite)
        if entries:
            out += evaluation_section(entries, title, description)
            measurements += [(suite, e) for e in entries]

    entries = load(directory, "graph")
    if entries:
        out += graph_section(entries)
        measurements += [("graph", e) for e in entries]

    features = {}
    for model, _, _ in FEATURES:
        entries = load(directory, f"features-{model}")
        if entries:
            features[model] = {entry["params"]["engine"]: entry for entry in entries}
            measurements += [(f"features-{model}", e) for e in entries]
    if features:
        out += features_section(features)

    entries = load(directory, "tails")
    if entries:
        out += tails_section(entries)
        measurements += [("tails", e) for e in entries]

    runs = {}
    for path in sorted(directory.glob("throughput-*.json"), key=lambda p: int(p.stem.split("-")[1])):
        for entry in load(directory, path.stem):
            runs.setdefault((entry["params"]["table"], entry["params"]["engine"]), {})[entry["threads"]] = entry
            measurements.append((path.stem, entry))
    if runs:
        out += throughput_section(runs)

    for suite, title, description in LIFECYCLE_SUITES:
        entries = load(directory, suite)
        if entries:
            out += lifecycle_section(entries, title, description)
            measurements += [(suite, e) for e in entries]

    if (directory / "modes.txt").exists():
        out += modes_section(directory)
        measurements += [(suite, e) for suite in ["modes-jmh", *modes_throughput_suites(directory), "modes-inputs"]
                         for e in load(directory, suite)]

    footprint = directory / "footprint.txt"
    if footprint.exists():
        out += ["## Retained heap and build time", "",
                "Heap retained by one built engine, and the time to build it once in a fresh JVM.", "",
                "```", footprint.read_text().strip(), "```", ""]

    (directory / "summary.md").write_text("\n".join(out))
    write_csv(directory / "results.csv", measurements)
    print(f"Wrote {directory / 'summary.md'} and {directory / 'results.csv'}")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
