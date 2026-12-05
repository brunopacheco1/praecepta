# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0

"""Generates the website's performance report (site/performance/index.html) from a published benchmark run:
the charts are inline SVG and every number comes from the run's JMH results, so the page changes only by
running this script again on a newer run.

    python3 site/performance/make_page.py [results directory]

The results directory defaults to the run the page shows. Its features/ subdirectory, when present, holds
a later run of the feature suite (SUITES=features), and its modes/ subdirectory one of the modes suite
(SUITES=modes): the page has a section on Praecepta's modes only when the run, or that subdirectory, has
modes.txt. A section on Oracle GraalVM's native images (#237) comes from the latest run under results/ whose modes
suite has them, on its own machine: NATIVE_RUN. The script reads summarise.py for the suites' wording.
"""
import html
import math
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "praecepta-benchmarks"))
import summarise  # noqa: E402  (praecepta-benchmarks/summarise.py)

RUN = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "praecepta-benchmarks/results/2026-12-01-apple-m2-pro-full"
OUT = Path(__file__).resolve().parent / "index.html"
REPOSITORY = "https://github.com/brunopacheco1/praecepta"

ENGINES = summarise.ENGINES
NAMES = {"praecepta": "Praecepta", "camunda": "Camunda", "drools": "Drools"}
SIZES = [10, 100, 1000, 10000]


def esc(text):
    return html.escape(str(text), quote=True)


def number(value):
    return summarise.number(value)


def times(value):
    return f"{value:,.0f}×"


def rounded(value):
    """Two significant figures, for headline ranges."""
    digits = 2 - int(math.floor(math.log10(abs(value)))) - 1
    text = f"{round(value, digits):,.{max(digits, 0)}f}"
    return text.removesuffix(".0")


# ---------------------------------------------------------------------------------------------------- the run

def environment(directory):
    path = directory / "environment.txt"
    pairs = (line.split(": ", 1) for line in path.read_text().splitlines() if ": " in line)
    return {key: value for key, value in pairs}


def score(entry, units):
    metric = entry["primaryMetric"]
    return metric["score"] * units[metric["scoreUnit"]]


def allocated(entry):
    return entry["secondaryMetrics"]["gc.alloc.rate.norm"]["score"]


def latencies(entries):
    """{table: {engine: (µs, bytes, entry)}}"""
    return {table: {engine: (score(entry, summarise.TO_MICROSECONDS), allocated(entry), entry)
                    for engine, entry in engines.items()}
            for table, engines in summarise.by_table(entries).items()}


def footprint(directory):
    rows = {}
    for line in (directory / "footprint.txt").read_text().splitlines()[1:]:
        match = re.match(r"(\S+)\s+(\S+)\s+([\d.]+) MB\s+(\d+) ms", line)
        if match:
            engine, table, heap, build = match.groups()
            rows.setdefault(table, {})[engine] = (float(heap), int(build))
    return rows


env = environment(RUN)
FEATURE_RUN = RUN / "features" if (RUN / "features").is_dir() else RUN
feature_env = environment(FEATURE_RUN)
scale = latencies(summarise.load(RUN, "scale"))
columns = latencies(summarise.load(RUN, "columns"))
policies = latencies(summarise.load(RUN, "policies"))
nomatch = latencies(summarise.load(RUN, "nomatch"))
graph = {entry["params"]["engine"]: (score(entry, summarise.TO_MICROSECONDS), allocated(entry), entry)
         for entry in summarise.load(RUN, "graph")}
features = {}
for model, decision, description in summarise.FEATURES:
    entries = summarise.load(FEATURE_RUN, f"features-{model}")
    features[model] = {entry["params"]["engine"]: (score(entry, summarise.TO_MICROSECONDS), allocated(entry), entry)
                       for entry in entries}
tails = summarise.by_table(summarise.load(RUN, "tails"))
threads = [1, 4, 8]
throughput = {t: summarise.by_table(summarise.load(RUN, f"throughput-{t}")) for t in threads}
build = summarise.by_table(summarise.load(RUN, "build"))
first = summarise.by_table(summarise.load(RUN, "first-decision"))
heap = footprint(RUN)
MODES_RUN = RUN / "modes" if (RUN / "modes" / "modes.txt").exists() else RUN
modes = summarise.modes(MODES_RUN)
modes_jmh = summarise.jmh_modes(MODES_RUN)
modes_inputs = {entry["params"]["input"]: entry for entry in summarise.load(MODES_RUN, "modes-inputs")}
modes_throughput_jmh = summarise.jmh_modes_throughput(MODES_RUN)
MODES_THREADS = sorted({t for entry in modes.values() for t in entry["throughput"]})
modes_env = environment(MODES_RUN) if modes else {}


def native_run():
    """The latest published run whose modes suite has Oracle GraalVM's native images next to the native mode's, or
    None: the runs are named by date first."""
    for directory in sorted((ROOT / "praecepta-benchmarks/results").iterdir(), reverse=True):
        for candidate in (directory / "modes", directory):
            runs = summarise.modes(candidate) if candidate.is_dir() else {}
            if any(mode == "native" for _, mode in runs) and any(mode.startswith("oracle") for _, mode in runs):
                return candidate
    return None


NATIVE_RUN = native_run()
native_runs = summarise.modes(NATIVE_RUN) if NATIVE_RUN else {}
native_env = environment(NATIVE_RUN) if NATIVE_RUN else {}


def micros(table, engine, source=None):
    return (source or scale)[table][engine][0]


def speedup(row, engine):
    return row[engine][0] / row["praecepta"][0] if engine in row else None


# ---------------------------------------------------------------------------------------------------- charts
# Marks take their colour from the series class (.s-praecepta, ...), text from the page's text colours.
# Every mark carries a <title>, the browser's tooltip, on a hit target larger than the mark; each chart has
# its numbers in a table below it.

def log_position(value, low, high, start, length):
    return start + length * (math.log10(value) - math.log10(low)) / (math.log10(high) - math.log10(low))


def decade_label(value, unit=""):
    if unit == "B":
        for size, name in ((1e6, "MB"), (1e3, "kB")):
            if value >= size:
                return f"{value / size:,.0f} {name}"
        return f"{value:,.0f} B"
    return f"{value:,.10g}".rstrip("0").rstrip(".") if value < 1 else f"{value:,.0f}"


def spread(positions, gap, low, high):
    """Moves label positions (sorted by value) apart by at least `gap`, within [low, high]."""
    order = sorted(range(len(positions)), key=lambda i: positions[i])
    placed = [positions[i] for i in order]
    for i in range(1, len(placed)):
        placed[i] = max(placed[i], placed[i - 1] + gap)
    overflow = placed[-1] - high if placed else 0
    if overflow > 0:
        placed = [p - overflow for p in placed]
        for i in range(len(placed) - 2, -1, -1):
            placed[i] = min(placed[i], placed[i + 1] - gap)
    placed = [max(p, low) for p in placed]
    result = [0.0] * len(positions)
    for i, index in enumerate(order):
        result[index] = placed[i]
    return result


def line_panel(title, series, *, xs, x_labels, x_title, x_log, y_low, y_high, y_ticks, y_log, y_unit,
               y_title, tooltip):
    """One panel of a line chart: `series` maps an engine to one value per x (None for a gap)."""
    width, height, left, right, top, bottom = 520, 300, 62, 92, 34, 50
    plot_w, plot_h = width - left - right, height - top - bottom

    def x_at(x):
        if x_log:
            return log_position(x, xs[0], xs[-1], left, plot_w)
        return left + plot_w * (x - xs[0]) / (xs[-1] - xs[0])

    def y_at(y):
        if y_log:
            return top + plot_h - log_position(y, y_low, y_high, 0, plot_h)
        return top + plot_h - plot_h * (y - y_low) / (y_high - y_low)

    parts = [f'<text class="axis-title" x="0" y="14">{esc(y_title)}</text>']
    for tick in y_ticks:
        y = y_at(tick)
        parts.append(f'<line class="grid" x1="{left}" x2="{width - right}" y1="{y:.1f}" y2="{y:.1f}"/>')
        parts.append(f'<text class="tick" x="{left - 8}" y="{y + 4:.1f}" text-anchor="end">'
                     f'{esc(decade_label(tick, y_unit))}</text>')
    base = top + plot_h
    parts.append(f'<line class="axis" x1="{left}" x2="{width - right}" y1="{base}" y2="{base}"/>')
    for x, label in zip(xs, x_labels):
        parts.append(f'<text class="tick" x="{x_at(x):.1f}" y="{base + 20}" text-anchor="middle">{esc(label)}</text>')
    parts.append(f'<text class="axis-title" x="{left + plot_w / 2:.1f}" y="{height - 8}" text-anchor="middle">'
                 f'{esc(x_title)}</text>')

    ends = []
    for engine, values in series.items():
        points = [(x_at(x), y_at(v), x, label, v) for x, label, v in zip(xs, x_labels, values) if v is not None]
        path = " ".join(f"{'M' if i == 0 else 'L'}{px:.1f},{py:.1f}" for i, (px, py, *_) in enumerate(points))
        parts.append(f'<g class="s-{engine}"><path class="line" d="{path}"/>')
        for px, py, _, label, v in points:
            parts.append(f'<g class="pt"><title>{esc(tooltip(engine, title, label, v))}</title>'
                         f'<circle class="hit" cx="{px:.1f}" cy="{py:.1f}" r="12"/>'
                         f'<circle class="dot" cx="{px:.1f}" cy="{py:.1f}" r="4"/></g>')
        parts.append("</g>")
        ends.append((engine, points[-1][0], points[-1][1]))
    label_ys = spread([y for _, _, y in ends], 15, top, base)
    for (engine, x, _), y in zip(ends, label_ys):
        parts.append(f'<text class="direct" x="{x + 12:.1f}" y="{y + 4:.1f}">{esc(NAMES[engine])}</text>')

    return (f'<div class="panel"><p class="panel-title">{esc(title)}</p>'
            f'<div class="chart-scroll"><svg viewBox="0 0 {width} {height}" role="img" aria-label="{esc(title)}">'
            + "".join(parts) + "</svg></div></div>")


def legend(engines=ENGINES, shapes=False):
    items = []
    for engine in engines:
        mark = f'<span class="key key-{engine}{" key-shape" if shapes else ""}" aria-hidden="true"></span>'
        items.append(f"<li>{mark}{esc(NAMES[engine])}</li>")
    return '<ul class="legend">' + "".join(items) + "</ul>"


def figure(caption, body, legend_html=None):
    return (f'<figure class="chart">{legend_html or legend()}<div class="panels">{body}</div>'
            f'<figcaption>{caption}</figcaption></figure>')


def size_series(source, family, value):
    return {engine: [value(source[f"{family}-{n}"][engine]) if f"{family}-{n}" in source else None for n in SIZES]
            for engine in ENGINES}


SIZE_AXIS = {"xs": SIZES, "x_labels": ["10", "100", "1,000", "10,000"], "x_title": "rules in the table", "x_log": True}
FAMILIES = [("synthetic", "String columns (synthetic)"), ("mixed", "String, number and date columns (mixed)")]


def latency_chart():
    panels = [line_panel(title, size_series(scale, family, lambda m: m[0]), **SIZE_AXIS,
                         y_low=0.1, y_high=10000, y_ticks=[0.1, 1, 10, 100, 1000, 10000], y_log=True, y_unit="",
                         y_title="µs per decision (log scale)",
                         tooltip=lambda e, t, x, v: f"{NAMES[e]}, {x} rules: {number(v)} µs")
              for family, title in FAMILIES]
    return figure("Mean latency of one decision on one thread, as the table grows from 10 to 10,000 rules. "
                  "The scale is logarithmic: each grid line is ten times the one below it.", "".join(panels))


def allocation_chart():
    panels = [line_panel(title, size_series(scale, family, lambda m: m[1]), **SIZE_AXIS,
                         y_low=10, y_high=1e8, y_ticks=[10, 1e3, 1e5, 1e7], y_log=True, y_unit="B",
                         y_title="bytes allocated per decision (log scale)",
                         tooltip=lambda e, t, x, v: f"{NAMES[e]}, {x} rules: {v:,.0f} bytes")
              for family, title in FAMILIES]
    return figure("Memory allocated on the heap by one decision, as measured by JMH's GC profiler. Every byte "
                  "allocated is work for the garbage collector.", "".join(panels))


def heap_chart():
    def series(family):
        return {engine: [heap[f"{family}-{n}"][engine][0] for n in SIZES] for engine in ENGINES}

    panels = [line_panel(title, series(family), **SIZE_AXIS, y_low=0, y_high=150, y_ticks=[0, 50, 100, 150],
                         y_log=False, y_unit="", y_title="MB of heap retained",
                         tooltip=lambda e, t, x, v: f"{NAMES[e]}, {x} rules: {v:.1f} MB")
              for family, title in FAMILIES]
    return figure("Heap retained by one built engine, measured in a fresh JVM after a full garbage collection. "
                  "This scale is linear.", "".join(panels))


def throughput_chart():
    panels = []
    for table, title in (("real", "The real table (119 rules)"), ("mixed-1000", "A mixed table of 1,000 rules")):
        series = {engine: [score(throughput[t][table][engine], {"ops/ms": 1}) for t in threads] for engine in ENGINES}
        panels.append(line_panel(title, series, xs=threads, x_labels=[str(t) for t in threads],
                                 x_title="threads sharing one engine", x_log=False,
                                 y_low=1, y_high=100000, y_ticks=[1, 10, 100, 1000, 10000, 100000], y_log=True,
                                 y_unit="", y_title="decisions per millisecond (log scale)",
                                 tooltip=lambda e, t, x, v: f"{NAMES[e]}, {x} threads: {number(v)} decisions per ms"))
    return figure("Decisions per millisecond of all threads together, with one engine instance shared by every "
                  "thread. Higher is better.", "".join(panels))


def speedup_chart():
    """A dot plot: how many times longer each engine takes than Praecepta, per table and model."""
    rows = [("group", "Decision tables")]
    for table in scale:
        rows.append(("row", table, {e: speedup(scale[table], e) for e in ("camunda", "drools")}))
    rows.append(("group", "Decision requirement graph"))
    rows.append(("row", "MonthlyLimit", {e: speedup(graph, e) for e in ("camunda", "drools")}))
    rows.append(("group", "Decision logic beyond a table"))
    for model, *_ in summarise.FEATURES:
        rows.append(("row", model, {e: speedup(features[model], e) for e in ("camunda", "drools")}))

    width, left, right, top, row_h, group_h = 880, 170, 36, 40, 24, 34
    height = top + sum(group_h if kind == "group" else row_h for kind, *_ in rows) + 46
    low, high = 1, 10000
    plot_w = width - left - right

    def x_at(v):
        return log_position(v, low, high, left, plot_w)

    parts = []
    base = height - 46
    for tick in (1, 10, 100, 1000, 10000):
        x = x_at(tick)
        parts.append(f'<line class="grid" x1="{x:.1f}" x2="{x:.1f}" y1="{top - 8}" y2="{base}"/>')
        parts.append(f'<text class="tick" x="{x:.1f}" y="{base + 20}" text-anchor="middle">{tick:,}×</text>')
    parts.append(f'<text class="axis-title" x="{left + plot_w / 2:.1f}" y="{height - 6}" text-anchor="middle">'
                 "times the time Praecepta takes (log scale)</text>")
    y = top
    for kind, label, *rest in rows:
        if kind == "group":
            parts.append(f'<text class="group" x="0" y="{y + 22}">{esc(label)}</text>')
            y += group_h
            continue
        ratios = rest[0]
        middle = y + row_h / 2
        # the two marks of a row sit just above and below its guide, so close values stay visible
        offsets = {"camunda": -3.5, "drools": 3.5}
        parts.append(f'<line class="row-guide" x1="{left}" x2="{width - right}" y1="{middle:.1f}" y2="{middle:.1f}"/>')
        parts.append(f'<text class="row-label" x="{left - 12}" y="{middle + 4:.1f}" text-anchor="end">{esc(label)}</text>')
        for engine, value in ratios.items():
            if value is None:
                parts.append(f'<text class="note-text" x="{x_at(high) - 4:.1f}" y="{middle + 4:.1f}" text-anchor="end">'
                             f"{esc(NAMES[engine])}: not supported</text>")
                continue
            x, cy = x_at(value), middle + offsets[engine]
            tip = f"{label}: {NAMES[engine]} takes {times(value)} the time of Praecepta"
            mark = (f'<circle class="dot" cx="{x:.1f}" cy="{cy:.1f}" r="5"/>' if engine == "camunda" else
                    f'<rect class="dot" x="{x - 4.5:.1f}" y="{cy - 4.5:.1f}" width="9" height="9" '
                    f'transform="rotate(45 {x:.1f} {cy:.1f})"/>')
            parts.append(f'<g class="pt s-{engine}"><title>{esc(tip)}</title>'
                         f'<circle class="hit" cx="{x:.1f}" cy="{cy:.1f}" r="11"/>{mark}</g>')
        y += row_h
    svg = (f'<div class="panel wide"><div class="chart-scroll"><svg viewBox="0 0 {width} {height}" role="img" '
           f'aria-label="How many times longer Camunda and Drools take than Praecepta">' + "".join(parts) + "</svg></div></div>")
    return figure("Each mark is one benchmark: how many times longer Camunda (circles) or Drools (diamonds) take for "
                  "one decision than Praecepta. 1× would be as fast; the scale is logarithmic.",
                  svg, legend(("camunda", "drools"), shapes=True))


def first_decision_chart():
    tables = list(first)
    width, left, right, top, bar_h, gap, group_gap = 880, 150, 70, 12, 16, 2, 22
    height = top + len(tables) * (3 * bar_h + 2 * gap + group_gap) + 30
    high = 1000
    plot_w = width - left - right

    def x_at(v):
        return left + plot_w * v / high

    parts = []
    base = height - 30
    for tick in range(0, high + 1, 200):
        x = x_at(tick)
        parts.append(f'<line class="grid" x1="{x:.1f}" x2="{x:.1f}" y1="{top - 4}" y2="{base}"/>')
        parts.append(f'<text class="tick" x="{x:.1f}" y="{base + 20}" text-anchor="middle">{tick:,} ms</text>')
    y = top
    for table in tables:
        group_height = 3 * bar_h + 2 * gap
        parts.append(f'<text class="row-label" x="{left - 12}" y="{y + group_height / 2 + 4:.1f}" text-anchor="end">'
                     f'{esc(table)}</text>')
        for engine in ENGINES:
            value = score(first[table][engine], summarise.TO_MILLISECONDS)
            x0, x1, r = left, x_at(value), 4
            path = (f"M{x0},{y} H{x1 - r:.1f} Q{x1:.1f},{y} {x1:.1f},{y + r} V{y + bar_h - r} "
                    f"Q{x1:.1f},{y + bar_h} {x1 - r:.1f},{y + bar_h} H{x0} Z")
            tip = f"{NAMES[engine]}, {table}: {number(value)} ms to the first decision"
            parts.append(f'<g class="pt s-{engine}"><title>{esc(tip)}</title>'
                         f'<rect class="hit" x="{x0}" y="{y - 1}" width="{max(x1 - x0, 24):.1f}" height="{bar_h + 2}"/>'
                         f'<path class="bar" d="{path}"/></g>')
            parts.append(f'<text class="value" x="{x1 + 6:.1f}" y="{y + bar_h - 4}">{number(value)} ms</text>')
            y += bar_h + gap
        y += group_gap - gap
    parts.append(f'<line class="axis" x1="{left}" x2="{left}" y1="{top - 4}" y2="{base}"/>')
    svg = (f'<div class="panel wide"><div class="chart-scroll"><svg viewBox="0 0 {width} {height}" role="img" '
           f'aria-label="Milliseconds from a fresh JVM to the first decision">' + "".join(parts) + "</svg></div></div>")
    return figure("From a new JVM with nothing loaded: read the DMN document, build the engine and evaluate one "
                  "input. Mean over ten JVMs. Shorter is better.", svg)


# ---------------------------------------------------------------------------------------------------- tables

def table(caption, header, rows, numeric_from=1):
    head = "".join(f'<th scope="col"{" class=num" if i >= numeric_from else ""}>{h}</th>' for i, h in enumerate(header))
    body = []
    for row in rows:
        cells = []
        for i, cell in enumerate(row):
            if i == 0:
                cells.append(f'<th scope="row">{cell}</th>')
            else:
                cells.append(f'<td{" class=num" if i >= numeric_from else ""}>{cell}</td>')
        body.append("<tr>" + "".join(cells) + "</tr>")
    return (f'<div class="settings-wrap"><table class="settings data-table"><caption>{caption}</caption>'
            f"<thead><tr>{head}</tr></thead><tbody>{''.join(body)}</tbody></table></div>")


def numbers(*tables_html, label="The numbers"):
    return f'<details class="numbers"><summary>{label}</summary>{"".join(tables_html)}</details>'


def with_error(entry, units):
    return esc(summarise.measured(entry, units))


def latency_tables(source, caption, label="Table"):
    header = [label] + [NAMES[e] for e in ENGINES] + ["Camunda / Praecepta", "Drools / Praecepta"]
    rows = []
    for name, engines in source.items():
        row = [f"<code>{esc(name)}</code>"]
        row += [with_error(engines[e][2], summarise.TO_MICROSECONDS) if e in engines else "not supported" for e in ENGINES]
        row += [times(speedup(engines, e)) if e in engines else "–" for e in ("camunda", "drools")]
        rows.append(row)
    alloc = [[f"<code>{esc(name)}</code>"] + [f"{engines[e][1]:,.0f}" if e in engines else "not supported" for e in ENGINES]
             for name, engines in source.items()]
    return (table(f"{caption}: µs per decision, mean ± 99.9% confidence interval", header, rows)
            + table(f"{caption}: bytes allocated per decision", [label] + [NAMES[e] for e in ENGINES], alloc))


def heap_table():
    rows = [[f"<code>{esc(t)}</code>"] + [f"{heap[t][e][0]:.1f} MB" for e in ENGINES] + [f"{heap[t][e][1]:,} ms" for e in ENGINES]
            for t in heap]
    header = ["Table"] + [f"{NAMES[e]} heap" for e in ENGINES] + [f"{NAMES[e]} build" for e in ENGINES]
    return table("Retained heap of one built engine, and the time to build it once in a fresh JVM", header, rows)


def tails_table():
    rows = []
    for engine in ENGINES:
        for name, engines in tails.items():
            percentiles = engines[engine]["primaryMetric"]["scorePercentiles"]
            rows.append([f"<code>{esc(name)}</code>", esc(NAMES[engine])]
                        + [number(percentiles[p]) for p in ("50.0", "90.0", "99.0", "99.9", "100.0")])
    return table("Latency distribution of one decision on one thread, µs", ["Table", "Engine", "p50", "p90", "p99", "p99.9", "max"],
                 rows, numeric_from=2)


def throughput_table():
    rows = []
    for engine in ENGINES:
        for name in throughput[1]:
            rows.append([f"<code>{esc(name)}</code>", esc(NAMES[engine])]
                        + [number(score(throughput[t][name][engine], {"ops/ms": 1})) for t in threads])
    return table("Decisions per millisecond, all threads together", ["Table", "Engine"] + [f"{t} thread{'s' if t > 1 else ''}" for t in threads],
                 rows, numeric_from=2)


def lifecycle_table(source, caption):
    rows = [[f"<code>{esc(name)}</code>"] + [with_error(engines[e], summarise.TO_MILLISECONDS) for e in ENGINES]
            for name, engines in source.items()]
    return table(caption, ["Table"] + [NAMES[e] for e in ENGINES], rows)


def feature_rows():
    rows = []
    for model, decision, description in summarise.FEATURES:
        text = re.sub(r"`([^`]+)`", r"<code>\1</code>", esc(description))
        engines = [NAMES[e] for e in ENGINES if e in features[model]]
        rows.append(f"<li><code>{model}</code> (<code>{decision}</code>): {text}."
                    + ("" if len(engines) == 3 else f" Only {' and '.join(engines)} can evaluate it.") + "</li>")
    return '<ul class="plain">' + "".join(rows) + "</ul>"


def optional(value, digits=None):
    if value is None:
        return "–"
    return number(value) if digits is None else f"{value:,.{digits}f}"


def megabytes(kilobytes):
    return "–" if kilobytes is None else f"{kilobytes / 1024:,.0f} MB"


MODE_NAMES = {mode: name for mode, name, _ in summarise.MODES}


def code(text):
    """Escaped text, with `quoted` parts as code."""
    return re.sub(r"`([^`]+)`", r"<code>\1</code>", esc(text))


def modes_rows():
    """(model, mode, entry) for each run of the modes suite, models first, as summarise.MODELS orders them."""
    return [(model, mode, modes[(model, mode)]) for model, _ in summarise.MODELS for mode, _, _ in summarise.MODES
            if (model, mode) in modes]


def modes_startup_table():
    rows = [[f"<code>{esc(model)}</code>", esc(MODE_NAMES[mode]),
             f"{optional(e['first_ms'])} ({optional(e['first_min_ms'])}–{optional(e['first_max_ms'])})",
             optional(e["main_ms"]), megabytes(e["rss_first_kb"]), megabytes(e["rss_kb"]),
             "–" if e["size_bytes"] is None else f"{e['size_bytes'] / 1048576:,.1f} MB"]
            for model, mode, e in modes_rows()]
    return table("Start-up and memory: ms from process start to the first answer (median, and range over the runs) and to "
                 "the start of <code>main</code>, peak resident memory, and the size of the jar or executable",
                 ["Model", "Mode", "First decision", "Start of main", "Peak RSS, first decision", "Peak RSS, steady state",
                  "Jar or executable"], rows, numeric_from=2)


def modes_latency_table():
    rows = [[f"<code>{esc(model)}</code>", esc(MODE_NAMES[mode])]
            + [optional(e[k]) for k in ("mean_ns", "p50_ns", "p90_ns", "p99_ns", "p999_ns", "max_ns")]
            for model, mode, e in modes_rows()]
    return table("Steady state after the warm-up: ns per decision", ["Model", "Mode", "mean", "p50", "p90", "p99", "p99.9", "max"],
                 rows, numeric_from=2)


def modes_throughput_table():
    if not MODES_THREADS:
        return ""
    rows = []
    for model, mode, e in modes_rows():
        if not e["throughput"]:
            continue
        cells = []
        for t in MODES_THREADS:
            reference = modes_throughput_jmh.get((model, mode, t))
            cells.append(optional(e["throughput"].get(t))
                         + ("" if not reference else f" <small>(JMH {number(score(reference, {'ops/ms': 1}))})</small>"))
        rows.append([f"<code>{esc(model)}</code>", esc(MODE_NAMES[mode])] + cells)
    return table("Throughput: decisions per ms with one decider shared by every thread (JMH's measurement of the JVM "
                 "modes in brackets)", ["Model", "Mode"] + [f"{t} thread{'' if t == 1 else 's'}" for t in MODES_THREADS],
                 rows, numeric_from=2)


def modes_agreement_table():
    rows = []
    for model, mode, e in modes_rows():
        avgt = modes_jmh.get((model, mode, "avgt"))
        if not avgt:
            continue
        jmh_mean = score(avgt, summarise.TO_NANOSECONDS)
        rows.append([f"<code>{esc(model)}</code>", esc(MODE_NAMES[mode]), optional(e["mean_ns"]),
                     with_error(avgt, summarise.TO_NANOSECONDS),
                     f"{e['mean_ns'] / jmh_mean:.2f}" if e["mean_ns"] else "–"])
    if not rows:
        return ""
    return table("The harness against JMH on the JVM modes: mean ns per decision", ["Model", "Mode", "Harness", "JMH",
                                                                                   "Harness / JMH"], rows, numeric_from=2)


def modes_inputs_table():
    if not modes_inputs:
        return ""
    rows = [[f"<code>{esc(name)}</code>", esc(text), with_error(modes_inputs[name], summarise.TO_NANOSECONDS),
             f"{allocated(modes_inputs[name]):,.0f}"]
            for name, text in summarise.INPUT_PATHS if name in modes_inputs]
    return table("The real table fed three ways, under JMH: ns and bytes allocated per decision",
                 ["Input", "As", "ns", "Bytes"], rows, numeric_from=2)


def modes_findings():
    """What each mode is good for, as this run's numbers show it: only when it has all three modes on every model."""
    models = [model for model, _ in summarise.MODELS if all((model, m) in modes for m, _, _ in summarise.BASE_MODES)]
    if not models:
        return ""

    def values(mode, key):
        return [modes[(model, mode)][key] for model in models]

    def span(numbers, unit=""):
        low, high = min(numbers), max(numbers)
        return f"{rounded(low)}{unit}" if rounded(low) == rounded(high) else f"{rounded(low)}–{rounded(high)}{unit}"

    native_first = values("native", "first_ms")
    jvm_first = values("runtime", "first_ms") + values("generated", "first_ms")
    native_rss = [kb / 1024 for kb in values("native", "rss_kb")]
    jvm_rss = [kb / 1024 for kb in values("runtime", "rss_kb") + values("generated", "rss_kb")]
    generated_gain = [r / g for r, g in zip(values("runtime", "mean_ns"), values("generated", "mean_ns"))]
    native_cost = [n / g for n, g in zip(values("native", "mean_ns"), values("generated", "mean_ns"))]
    first_gap = max(abs(g / r - 1) for r, g in zip(values("runtime", "first_ms"), values("generated", "first_ms")))
    size_mb = modes[(models[0], "native")]["size_bytes"] / 1048576
    threads = [t for t in MODES_THREADS if all(t in modes[(model, m)]["throughput"] for model in models
                                                for m, _, _ in summarise.BASE_MODES)]
    scaling = ""
    if len(threads) > 1:
        low, high = threads[0], threads[-1]

        def gain(mode):
            return [modes[(model, mode)]["throughput"][high] / modes[(model, mode)]["throughput"][low] for model in models]

        def share(mode):
            return [modes[(model, mode)]["throughput"][high] / modes[(model, "generated")]["throughput"][high]
                    for model in models]
        scaling = (f" With {high} threads sharing one decider, throughput is {span(gain('generated'), '×')} that of "
                   f"{low} thread{'' if low == 1 else 's'} for the generated classes, {span(gain('runtime'), '×')} for "
                   f"runtime loading and {span(gain('native'), '×')} for the native image, which then makes "
                   f"{span([100 * v for v in share('native')], '%')} of the generated classes' decisions per ms.")
        spread = {}
        for t in threads:
            ratios = [modes[(model, mode)]["throughput"][t] / score(reference, {"ops/ms": 1})
                      for model in models for mode in ("runtime", "generated")
                      if (reference := modes_throughput_jmh.get((model, mode, t)))]
            if ratios:
                spread[t] = max(max(r, 1 / r) for r in ratios) - 1
        if spread:
            parts = [f"{spread[t]:.0%} with {t} thread{'' if t == 1 else 's'}" for t in spread]
            scaling += (f" On the JVM modes, the harness's throughput is within {', '.join(parts[:-1])} and "
                        f"{parts[-1]} of JMH's" if len(parts) > 1 else f" On the JVM modes, the harness's throughput is "
                        f"within {parts[0]} of JMH's")
            worst = max(spread, key=spread.get)
            scaling += (f": the figures for {worst} threads are rough." if spread[worst] > 0.25 else ".")
    jar_mb = modes[(models[0], "generated")]["size_bytes"] / 1048576
    return f"""
      <p>
        What each mode is good for, as this run shows it. <strong>Start-up and memory: the native image.</strong> It
        answers its first decision in {span(native_first, " ms")} from process start, against {span(jvm_first, " ms")}
        on the JVM, and its peak resident memory over the steady-state run is {span(native_rss, " MB")}, against
        {span(jvm_rss, " MB")} (the JVM ran with its default heap settings, so that figure is how far its heap grew, not
        what the engine needs). Its executable is {size_mb:,.0f} MB and needs nothing else; the jar is
        {jar_mb:,.1f} MB and needs a JVM. <strong>Steady state: the generated classes.</strong> They are
        {span(generated_gain, "×")} as fast as runtime loading, the most on <code>real</code>, whose value lists
        become enums (see the input paths below); the native image, with no JIT compiler, takes
        {span(native_cost, "×")} the time of the generated classes per decision. The generated classes do not start
        faster: they read the same DMN document when they load, and their first decision is within
        {first_gap:.0%} of runtime loading's.{scaling}
      </p>"""


def modes_section():
    """The section on Praecepta's modes, only for a run with the modes suite."""
    if not modes:
        return ""
    graalvm = modes_env.get("graalvm", "")
    native = any(mode == "native" for _, mode in modes)
    items = "".join(f"<li><strong>{esc(name)}</strong>: {code(text)}.</li>"
                    for mode, name, text in summarise.MODES if any(m == mode for _, m in modes))
    models = "".join(f"<li><code>{esc(model)}</code>: {code(text)}.</li>"
                     for model, text in summarise.MODELS if any(m == model for m, _ in modes))
    compiled = (f"The native image was built by {esc(graalvm)}." if native
                else "This run has no native image: GraalVM was not found.")
    praecepta, java = modes_env.get("praecepta", ""), modes_env.get("java", "").split("+")[0]
    if praecepta and MODES_RUN != RUN:
        commit = modes_env.get("commit", "").split(" ")[0]
        compiled = (f"This is a later run than the rest of the page, of Praecepta {esc(praecepta)}"
                    f"{f' (commit <code>{esc(commit)}</code>)' if commit else ''}, with Java {esc(java)} for the JVM "
                    f"modes. {compiled}")
    return f"""

    <section id="modes" class="wrap section prose" aria-labelledby="modes-title">
      <h2 id="modes-title">Runtime loading, generated classes and native image</h2>
      <p>
        Praecepta runs in three ways. Each was timed on the same models, in fresh processes, by a plain
        <code>main</code> harness, since JMH does not run in a native image; every mode's answers were checked
        against runtime loading's before timing. {compiled}
      </p>
      <ul class="plain">{items}</ul>
      <ul class="plain">{models}</ul>{modes_findings()}
      {modes_startup_table()}
      {modes_latency_table()}
      {modes_throughput_table()}
      {numbers(modes_agreement_table(), modes_inputs_table(), label="Against JMH, and the input paths")}
    </section>"""


def native_variants_section():
    """Oracle GraalVM's native images against GraalVM Community's, from NATIVE_RUN (#237), only once one is published."""
    if not NATIVE_RUN:
        return ""
    variants = [(mode, name) for mode, name, _ in summarise.NATIVE_VARIANTS if any(m == mode for _, m in native_runs)]
    models = [model for model, _ in summarise.MODELS if (model, "native") in native_runs]
    threads = sorted({t for (_, mode), e in native_runs.items() if mode in summarise.NATIVE_MODES for t in e["throughput"]})
    ratios = {(model, mode): summarise.native_ratios(native_runs, model, mode) for model in models for mode, _ in variants}

    def span(mode, key, thread=None):
        values = [r["throughput"].get(thread) if thread else r[key] for (_, m), r in ratios.items() if m == mode and r]
        values = [v for v in values if v]
        if not values:
            return "–"
        low, high = min(values), max(values)
        return f"{low:.2f}×" if f"{low:.2f}" == f"{high:.2f}" else f"{low:.2f}–{high:.2f}×"

    names = {mode: name for mode, name, _ in summarise.MODES}
    top = threads[-1] if threads else None

    def against_generated(mode, key, thread=None):
        """A native image against the generated classes on the JVM, in the same run: a span over the models."""
        values = []
        for model in models:
            e, g = native_runs.get((model, mode)), native_runs.get((model, "generated"))
            if not e or not g:
                continue
            a, b = (e["throughput"].get(thread), g["throughput"].get(thread)) if thread else (e[key], g[key])
            if a and b:
                values.append(a / b)
        if not values:
            return None
        low, high = min(values), max(values)
        return f"{low:.2f}×" if f"{low:.2f}" == f"{high:.2f}" else f"{low:.2f}–{high:.2f}×"

    generated = "".join(
        f"<li><strong>{esc(names[mode])}</strong>: {against_generated(mode, 'mean_ns')} the generated classes' mean time "
        f"per decision" + (f", {against_generated(mode, None, top)} their throughput with {top} threads"
                           if top and against_generated(mode, None, top) else "") + ".</li>"
        for mode in summarise.NATIVE_MODES if against_generated(mode, "mean_ns"))
    g1 = any(mode.endswith("g1") for mode, _ in variants)
    no_g1 = "" if g1 else (" This run has no G1 variants: native images have G1 on Linux only, and this machine runs "
                           f"{esc(native_env.get('os', 'another system'))}.")
    findings = "".join(
        f"<li><strong>{esc(name)}</strong>: mean time per decision {span(mode, 'mean_ns')} that of GraalVM Community's "
        f"image, p99 {span(mode, 'p99_ns')}, first decision {span(mode, 'first_ms')}, peak memory {span(mode, 'rss_kb')}"
        + (f", throughput with {top} thread{'' if top == 1 else 's'} {span(mode, None, top)}" if top else "")
        + f", executable {span(mode, 'size_bytes')}.</li>" for mode, name in variants)
    rows = []
    for model in models:
        for mode in summarise.NATIVE_MODES:
            e = native_runs.get((model, mode))
            if not e:
                continue
            rows.append([f"<code>{esc(model)}</code>", esc(names[mode]), optional(e["first_ms"]), optional(e["mean_ns"]),
                         optional(e["p99_ns"]), megabytes(e["rss_kb"])]
                        + [optional(e["throughput"].get(t)) for t in threads]
                        + ["–" if e["size_bytes"] is None else f"{e['size_bytes'] / 1048576:,.1f} MB"])
    absolute = table("Each native image: first decision (median ms), ns per decision (mean, p99), peak RSS in steady "
                     "state, decisions per ms, and the executable's size",
                     ["Model", "Image", "First decision", "Mean", "p99", "Peak RSS"]
                     + [f"{t} thread{'' if t == 1 else 's'}" for t in threads] + ["Size"], rows, numeric_from=2)
    oracle_graalvm = next((value for key, value in native_env.items() if key.startswith("oracle") and key.endswith(" graalvm")), "")
    run_name = NATIVE_RUN.relative_to(ROOT / "praecepta-benchmarks/results")
    return f"""

    <section id="native-tuning" class="wrap section prose" aria-labelledby="native-tuning-title">
      <h2 id="native-tuning-title">Tuning the native image: Oracle GraalVM</h2>
      <p>
        The native image above is GraalVM Community's, with its defaults: Serial GC and no profile-guided
        optimisation. Oracle GraalVM adds profile-guided optimisation (PGO), profiles inferred by a machine-learning
        model when there is none, and the G1 collector (on Linux only). This comparison ran on one machine,
        {esc(native_env.get("cpu", ""))} ({esc(native_env.get("os", ""))}), apart from the rest of the page: GraalVM
        Community's image, built by {esc(native_env.get("graalvm", ""))}, against Oracle GraalVM's
        ({esc(oracle_graalvm)}), each figure below as a ratio to GraalVM Community's.
        Oracle GraalVM is free to use under the GraalVM Free Terms and Conditions, but not open source, so the
        figures elsewhere on this page stay on GraalVM Community. The PGO profile comes from a training run on the
        measured workload itself, which suits it better than a profile of production traffic would.{no_g1}
      </p>
      <ul class="plain">{findings}</ul>{f"""
      <p>Against the generated classes on the JIT compiler, in the same run, the gap this section is about:</p>
      <ul class="plain">{generated}</ul>""" if generated else ""}
      {numbers(absolute, label=f"The numbers (<code>results/{esc(run_name)}</code>)")}
    </section>"""


# ---------------------------------------------------------------------------------------------------- the page

def ratios(source, names):
    return [speedup(source[n], e) for n in names for e in ("camunda", "drools")]


size_tables = [f"{family}-{n}" for family, _ in FAMILIES for n in SIZES]
size_ratios = ratios(scale, size_tables)
lookup_ratios = ratios(scale, [t for t in scale if t.startswith("lookup")])
graph_ratios = [speedup(graph, e) for e in ("camunda", "drools")]
feature_ratios = [r for m in features for r in (speedup(features[m], e) for e in ("camunda", "drools")) if r]
others = {table: [heap[table][e][0] for e in ("camunda", "drools")] for table in heap}
first_others = [score(first["real"][e], summarise.TO_MILLISECONDS) for e in ("camunda", "drools")]
real_us = micros("real", "praecepta")
real_others = [micros("real", e) for e in ("camunda", "drools")]
mixed_big = "mixed-10000"
tails_real = tails["real"]["praecepta"]["primaryMetric"]["scorePercentiles"]
camunda_first = scale.get("mixed-1000", {})
policy_first = policies.get("mixed-1000-first", {})
date = env["date"][:10]
year, month, _ = date.split("-")
month_name = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October",
              "November", "December"][int(month) - 1]
version = env["praecepta"].removesuffix("-SNAPSHOT")
minor = ".".join(version.split(".")[:2])
java = env["java"].split(".")[0]
run_url = f"{REPOSITORY}/tree/main/praecepta-benchmarks/results/{RUN.name}"
camunda_version = env["camunda dmn-scala"]
drools_version = env["drools (kie-dmn-core)"]


def stat(value, text):
    return f"<li><strong>{value}</strong><span>{text}</span></li>"


def block(name, lines):
    return f'<figure class="code"><figcaption>{esc(name)}</figcaption><pre><code>{esc(chr(10).join(lines))}</code></pre></figure>'


page = f"""<!doctype html>
<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0

The performance report. Generated by make_page.py from praecepta-benchmarks/results/{RUN.name}: edit the
script, not this file.
-->
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>Praecepta performance: DMN decisions against Camunda 8 and Drools</title>
  <meta name="description" content="Latency, memory, throughput and start-up of the Praecepta DMN engine against Camunda 8 and Drools, measured with JMH on the same DMN documents.">
  <meta property="og:title" content="Praecepta performance report">
  <meta property="og:description" content="Latency, memory, throughput and start-up of Praecepta against Camunda 8 and Drools, with every raw result published.">
  <meta property="og:type" content="website">
  <meta property="og:image" content="https://bruno.pacheco.lu/praecepta/brand/social.png">
  <meta property="og:image:alt" content="Praecepta: DMN decision tables for Java">
  <meta name="theme-color" content="#f4eee3" media="(prefers-color-scheme: light)">
  <meta name="theme-color" content="#16120f" media="(prefers-color-scheme: dark)">
  <meta name="color-scheme" content="light dark">
  <link rel="icon" href="../favicon.svg" type="image/svg+xml">
  <link rel="stylesheet" href="../style.css">
</head>
<body>
  <a class="skip" href="#main">Skip to content</a>

  <header class="top">
    <div class="wrap top-row">
      <a class="brand" href="../" aria-label="Praecepta home">
        <img src="../brand/mark.svg" alt="" width="56" height="32">
        <span aria-hidden="true">Præcepta</span>
      </a>
      <nav aria-label="Main">
        <ul>
          <li><a href="#size">Latency</a></li>
          <li><a href="#memory">Memory</a></li>
          <li><a href="#beyond">Beyond tables</a></li>{chr(10) + '          <li><a href="#modes">Modes</a></li>' if modes else ""}{chr(10) + '          <li><a href="#native-tuning">Native tuning</a></li>' if NATIVE_RUN else ""}
          <li><a href="#reproduce">Reproduce</a></li>
          <li><a href="../">Home</a></li>
          <li><a href="{REPOSITORY}">GitHub</a></li>
        </ul>
      </nav>
    </div>
  </header>

  <main id="main">
    <section class="hero">
      <div class="wrap">
        <p class="eyebrow">Performance report · Praecepta {minor} · {esc(env["cpu"])} · Java {java} · {month_name} {year}</p>
        <h1>How fast Praecepta decides, against Camunda 8 and Drools.</h1>
        <p class="lede">
          Every engine reads the <em>same DMN document</em> and is checked to give the <em>same answers</em> before
          it is timed. On decision tables Praecepta is <em>tens to thousands of times faster</em>, allocates under
          2 kB per decision where the others allocate tens of kilobytes to megabytes, and starts sooner. Beyond decision tables,
          in FEEL and boxed expressions, the lead is smaller: a few times to tens of times.
        </p>
      </div>
    </section>

    <section class="band" aria-labelledby="headline-title">
      <div class="wrap">
        <h2 id="headline-title" class="visually-hidden">Headline numbers</h2>
        <ul class="stats">
          {stat(f"{number(real_us)} µs", f"per decision on a real 119-rule table, against {number(min(real_others))}–{number(max(real_others))} µs")}
          {stat(f"{rounded(min(size_ratios))}–{rounded(max(size_ratios))}×", "faster than Camunda 8 and Drools, from 10 to 10,000 rules")}
          {stat(f"{heap[mixed_big]['praecepta'][0]:.1f} MB", f"of heap for 10,000 rules, against {min(others[mixed_big]):.0f}–{max(others[mixed_big]):.0f} MB")}
          {stat(f"{number(score(first['real']['praecepta'], summarise.TO_MILLISECONDS))} ms", f"from a fresh JVM to the first decision, against {number(min(first_others))}–{number(max(first_others))} ms")}
        </ul>
      </div>
    </section>

    <section id="method" class="wrap section prose" aria-labelledby="method-title">
      <h2 id="method-title">How it was measured</h2>
      <ul class="plain">
        <li><a href="https://github.com/openjdk/jmh">JMH</a> {esc(env["jmh"])}, {esc(env["profile"].split(" ", 1)[1].strip("()"))}:
          three JVMs per benchmark, five warm-up iterations of two seconds and five measured iterations of three
          seconds. Means carry a 99.9% confidence interval; allocation comes from JMH's GC profiler.</li>
        <li>Praecepta {minor} (commit <code>{esc(env["commit"])}</code>), Camunda 8's DMN engine dmn-scala
          {esc(camunda_version)} as Zeebe embeds it, and Drools DMN (kie-dmn-core) {esc(drools_version)}, in the same
          JVM: {esc(env["java"])} on an {esc(env["cpu"])} with {esc(env["cores"])} cores and {esc(env["memory"])},
          {esc(env["os"])}, on mains power with nothing else running.</li>
        <li>Each engine reads the same DMN file. Before timing, every engine is run on the whole workload and
          compared with Praecepta built straight from the rules; the harness refuses to time an engine that
          disagrees. The models beyond decision tables are checked against answers computed in plain Java, judged by
          the DMN 1.5 specification.</li>
        <li>Inputs are maps generated before timing and taken in turn from a workload of many, so consecutive
          decisions get different inputs. Each engine is called through its public API, as an application
          would.</li>
        <li>One machine and one run: quote a number together with this machine and version. The raw JMH results,
          logs and command lines of the run are <a href="{run_url}">published</a>.</li>
      </ul>
    </section>

    <section id="size" class="wrap section prose" aria-labelledby="size-title">
      <h2 id="size-title">Latency as tables grow</h2>
      <p>
        The time Camunda and Drools take grows with the number of rules: about ten times as long for ten times as
        many rules. Praecepta indexes the rules when it builds the table and
        reads only the rules an input can match, so going from 10 rules to 10,000 costs it a few times, not a
        thousand: {number(micros("mixed-10", "praecepta"))} µs to {number(micros(mixed_big, "praecepta"))} µs on the mixed tables.
      </p>
      {latency_chart()}
      <p>
        Tables where each rule tests a code, as a price list by product code does, favour the index the most: on
        10,000 codes Praecepta answers in {number(micros("lookup-10000", "praecepta"))} µs, {rounded(min(lookup_ratios[2:]))}–{rounded(max(lookup_ratios[2:]))}
        times faster than the others.
      </p>
      {numbers(latency_tables(scale, "Latency by table size"))}
    </section>

    <section id="memory" class="wrap section prose" aria-labelledby="memory-title">
      <h2 id="memory-title">Memory</h2>
      <p>
        A decision in Praecepta allocates little more than its result: {scale["mixed-10"]["praecepta"][1]:,.0f} bytes on 10 mixed rules,
        {scale[mixed_big]["praecepta"][1]:,.0f} on 10,000. What the other engines allocate grows with the rules, up to {max(scale[mixed_big][e][1] for e in ("camunda", "drools")) / 1e6:.0f} MB per decision.
      </p>
      {allocation_chart()}
      <p>
        A built engine is compact too: Praecepta keeps its index of the rules in bit sets and arrays.
      </p>
      {heap_chart()}
      {numbers(heap_table())}
    </section>

    <section id="speedup" class="wrap section prose" aria-labelledby="speedup-title">
      <h2 id="speedup-title">How much faster, benchmark by benchmark</h2>
      <p>
        The lead depends on what a decision does. It is largest where the index does the work, on decision tables
        ({rounded(min(size_ratios + lookup_ratios))}–{rounded(max(size_ratios + lookup_ratios))}×). It is
        {rounded(min(graph_ratios))}–{rounded(max(graph_ratios))}× on a decision requirement graph, and smallest in FEEL
        expressions, business knowledge models and boxed expressions
        ({rounded(min(feature_ratios))}–{rounded(max(feature_ratios))}×).
      </p>
      {speedup_chart()}
    </section>

    <section id="beyond" class="wrap section prose" aria-labelledby="beyond-title">
      <h2 id="beyond-title">Beyond decision tables</h2>
      <p>
        One decision of a graph (<code>graphs/credit.dmn</code>): a literal expression that requires a decision
        table, which requires another. And one decision of seven models that exercise DMN 1.5 beyond decision
        tables, measured on Praecepta's commit <code>{esc(feature_env["commit"])}</code>:
      </p>
      {feature_rows()}
      <p>
        The <code>dates</code> workload adds a month only to days 1–28: DMN 1.5 (Table 57) keeps the day of the
        month, so 31 January plus one month has no answer, where Camunda and Drools move to the end of the month.
      </p>
      {table("Decision requirement graph: µs per decision", ["Decision"] + [NAMES[e] for e in ENGINES] + ["Camunda / Praecepta", "Drools / Praecepta"],
             [["<code>MonthlyLimit</code>"] + [with_error(graph[e][2], summarise.TO_MICROSECONDS) for e in ENGINES]
              + [times(speedup(graph, e)) for e in ("camunda", "drools")]])}
      {latency_tables(features, "Models beyond decision tables", "Model")}
    </section>

    <section id="shapes" class="wrap section prose" aria-labelledby="shapes-title">
      <h2 id="shapes-title">Columns, hit policies and inputs that match nothing</h2>
      <p>
        More input columns, other hit policies and inputs no rule matches move every engine by a few times at
        most. One exception: under FIRST, Camunda stops at the first matching rule and takes
        {number(policy_first["camunda"][0])} µs instead of {number(camunda_first["camunda"][0])} µs on the same 1,000 rules.
      </p>
      {numbers(latency_tables(columns, "1,000 rules, by number of input columns"),
               latency_tables(policies, "1,000 rules, by hit policy"),
               latency_tables(nomatch, "Inputs that match no rule"))}
    </section>

    <section id="tails" class="wrap section prose" aria-labelledby="tails-title">
      <h2 id="tails-title">Latency distribution</h2>
      <p>
        Sampled one decision at a time: on the real table, 99.9% of Praecepta's decisions take under
        {number(tails_real["99.9"])} µs. The maximum of each run is a pause of the JVM, garbage collection or
        compilation, and is not repeatable.
      </p>
      {tails_table()}
    </section>

    <section id="threads" class="wrap section prose" aria-labelledby="threads-title">
      <h2 id="threads-title">Threads sharing one engine</h2>
      <p>
        A built Praecepta engine is immutable and needs no locks, so threads share one instance. Every engine scales
        with threads on this machine's eight performance cores, so the gap between them stays about as it is on one
        thread.
      </p>
      {throughput_chart()}
      {numbers(throughput_table())}
    </section>

    <section id="startup" class="wrap section prose" aria-labelledby="startup-title">
      <h2 id="startup-title">Start-up</h2>
      <p>
        What a short-lived process or a scaled-out service pays before its first answer. Praecepta has no
        runtime dependencies to load.
      </p>
      {first_decision_chart()}
      {numbers(lifecycle_table(first, "First decision in a fresh JVM, ms, mean ± 99.9% confidence interval"),
               lifecycle_table(build, "Reading the DMN and building the engine in a warm JVM, ms"))}
    </section>{modes_section()}{native_variants_section()}

    <section id="reproduce" class="wrap section prose" aria-labelledby="reproduce-title">
      <h2 id="reproduce-title">Reproduce it</h2>
      <p>
        The benchmarks live in <a href="{REPOSITORY}/tree/main/praecepta-benchmarks"><code>praecepta-benchmarks</code></a>.
        The full matrix takes about three and a half hours; use a quiet machine on mains power. The native mode of the
        modes suite needs GraalVM (<code>GRAALVM_HOME</code>, or <code>native-image</code> on the path); without it the
        suite skips that mode.
      </p>
      {block("Shell", ["./mvnw -B -pl praecepta-benchmarks -am package -DskipTests",
                        "praecepta-benchmarks/run-benchmarks.sh full",
                        "SUITES=features praecepta-benchmarks/run-benchmarks.sh full <directory>   # only some suites",
                        "SUITES=modes praecepta-benchmarks/run-benchmarks.sh full <directory>/modes   # the three modes"])}
      <p>The run on this page, with every log, the SHA-256 of the jar and each command line:</p>
      <ul class="plain">
        <li><a href="{run_url}"><code>results/{RUN.name}</code></a></li>
        {"" if FEATURE_RUN == RUN else f'<li><a href="{run_url}/features"><code>results/{RUN.name}/features</code></a>, the models beyond decision tables</li>'}{"" if not modes or MODES_RUN == RUN else chr(10) + f'        <li><a href="{run_url}/modes"><code>results/{RUN.name}/modes</code></a>, Praecepta in its three modes</li>'}
      </ul>
    </section>
  </main>

  <footer class="foot">
    <div class="wrap foot-row">
      <p>© Bruno Pacheco · Apache-2.0</p>
      <ul>
        <li><a href="../">Praecepta</a></li>
        <li><a href="{REPOSITORY}/blob/main/CHANGELOG.md">Changelog</a></li>
        <li><a href="../api/engine/">API</a></li>
        <li><a href="{REPOSITORY}">GitHub</a></li>
      </ul>
    </div>
  </footer>
  <script src="../copy.js" defer></script>
</body>
</html>
"""

OUT.write_text(re.sub(r"[ \t]+\n", "\n", page))
print(f"Wrote {OUT}")
