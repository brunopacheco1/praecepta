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
import textwrap
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "praecepta-benchmarks"))
import summarise  # noqa: E402  (praecepta-benchmarks/summarise.py)

RUN = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "praecepta-benchmarks/results/2026-12-01-apple-m2-pro-full"
OUT = Path(__file__).resolve().parent / "index.html"
# standalone copies of some charts, for the benchmarks README, in the page's colours, light and dark
CHARTS = ROOT / "praecepta-benchmarks/charts"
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
# Marks take their colour from the series class (.s-praecepta, .s-generated, ...), text from the page's text
# colours. Every mark carries a <title>, the browser's tooltip, on a hit target larger than the mark; each chart
# has its numbers in a collapsed table below it. A chart with export= is also written to CHARTS as a standalone
# SVG, with its title and legend drawn in it and the colours of style.css for light and dark.

@dataclass
class Panel:
    """One chart panel: an SVG body of width x height, with an optional title above it."""
    title: str | None
    width: int
    height: int
    body: str
    label: str
    wide: bool = False

    def html(self):
        title = f'<p class="panel-title">{esc(self.title)}</p>' if self.title else ""
        return (f'<div class="panel{" wide" if self.wide else ""}">{title}<div class="chart-scroll">'
                f'<svg viewBox="0 0 {self.width} {self.height}" role="img" aria-label="{esc(self.label)}">'
                f"{self.body}</svg></div></div>")


# the legend of a figure: (series, name, shape), shape one of line, dot, diamond, bar
ENGINE_KEYS = [(engine, name, "line") for engine, name in (("praecepta", "Praecepta"), ("camunda", "Camunda"),
                                                           ("drools", "Drools"))]


def keys_html(keys):
    shapes = {"line": "", "dot": " key-shape", "diamond": " key-shape key-diamond", "bar": " key-shape key-bar"}
    return '<ul class="legend">' + "".join(
        f'<li><span class="key key-{cls}{shapes[shape]}" aria-hidden="true"></span>{esc(name)}</li>'
        for cls, name, shape in keys) + "</ul>"


STANDALONE_CSS = """
svg.chart { --bg: #f4eee3; --card: #fbf8f2; --text: #2b2420; --muted: #66574b; --line: #dccfbb; --second: #3e7c6e;
  --c-praecepta: #b5601a; --c-camunda: #0f8a74; --c-drools: #5b4fc0;
  --c-runtime: #2f6db5; --c-generated: #a3367a; --c-native: #3f8a2e; --c-oracle: #2b6d20; --c-oracle-pgo: #1b5113; }
@media (prefers-color-scheme: dark) {
  svg.chart { --bg: #16120f; --card: #1b1612; --text: #ece3d3; --muted: #b5a691; --line: #3a2f26; --second: #79bba9;
    --c-praecepta: #d98447; --c-camunda: #2fae95; --c-drools: #9184ec;
    --c-runtime: #5b9ae0; --c-generated: #d36aa8; --c-native: #5aa848; --c-oracle: #86c874; --c-oracle-pgo: #b6e6a4; }
}
.s-praecepta { --c: var(--c-praecepta); } .s-camunda { --c: var(--c-camunda); } .s-drools { --c: var(--c-drools); }
.s-runtime { --c: var(--c-runtime); } .s-generated { --c: var(--c-generated); } .s-native { --c: var(--c-native); }
.s-oracle { --c: var(--c-oracle); } .s-oracle-pgo { --c: var(--c-oracle-pgo); }
.chart .bg { fill: var(--bg); } .chart .card { fill: var(--card); stroke: var(--line); }
.chart text { font-family: "EB Garamond", Garamond, Georgia, serif; fill: var(--muted); }
.chart .title { font-size: 19px; fill: var(--text); }
.chart .panel-title { font: 500 12px Georgia, serif; letter-spacing: .06em; fill: var(--second); }
.chart .key-text { font-size: 14px; fill: var(--text); }
.chart .caption { font-size: 13px; }
.chart .tick { font-size: 13px; }
.chart .axis-title, .chart .note-text { font-size: 13px; font-style: italic; }
.chart .direct, .chart .row-label, .chart .value { font-size: 14px; fill: var(--text); }
.chart .row-label { font-family: ui-monospace, Menlo, Consolas, monospace; font-size: 12.5px; }
.chart .group { font: 500 12px Georgia, serif; letter-spacing: .08em; fill: var(--second); }
.chart .grid, .chart .row-guide { stroke: var(--line); stroke-width: 1; }
.chart .row-guide { opacity: .55; }
.chart .axis { stroke: var(--muted); stroke-width: 1; }
.chart .line { fill: none; stroke: var(--c); stroke-width: 2; stroke-linejoin: round; }
.chart .dot, .chart .key-mark { fill: var(--c); stroke: var(--card); stroke-width: 2; }
.chart .key-line { stroke: var(--c); stroke-width: 3; stroke-linecap: round; }
.chart .bar { fill: var(--c); }
.chart .hit { fill: transparent; }
"""


def export_svg(name, title, caption, panels, keys):
    """Writes the figure to CHARTS/<name>.svg: its title, legend, panels (two a row unless wide) and caption."""
    pad, gap, inset = 20, 18, 12
    columns = 1 if len(panels) == 1 or any(p.wide for p in panels) else 2
    panel_w = max(p.width for p in panels) + 2 * inset
    width = pad * 2 + columns * panel_w + (columns - 1) * gap
    parts = [f'<text class="title" x="{pad}" y="{pad + 16}">{esc(title)}</text>']
    y = pad + 36
    x = pad
    for cls, key_name, shape in keys:
        if shape == "line":
            mark = (f'<line class="key-line" x1="{x}" x2="{x + 18}" y1="{y - 5}" y2="{y - 5}"/>'
                    f'<circle class="key-mark" cx="{x + 9}" cy="{y - 5}" r="4"/>')
            step = 26
        elif shape == "diamond":
            mark = f'<rect class="key-mark" x="{x}" y="{y - 10}" width="9" height="9" transform="rotate(45 {x + 4.5} {y - 5.5})"/>'
            step = 16
        elif shape == "bar":
            mark = f'<rect class="key-mark" x="{x}" y="{y - 11}" width="12" height="12" rx="2"/>'
            step = 18
        else:
            mark = f'<circle class="key-mark" cx="{x + 5}" cy="{y - 5}" r="5"/>'
            step = 16
        parts.append(f'<g class="s-{cls}">{mark}</g><text class="key-text" x="{x + step}" y="{y}">{esc(key_name)}</text>')
        x += step + 9 * len(key_name) + 22
    y += 16
    for start in range(0, len(panels), columns):
        row = panels[start:start + columns]
        row_h = max(p.height + (30 if p.title else 16) for p in row)
        for i, panel in enumerate(row):
            px = pad + i * (panel_w + gap)
            parts.append(f'<rect class="card" x="{px}" y="{y}" width="{panel_w}" height="{row_h}" rx="4"/>')
            top = y + 8
            if panel.title:
                parts.append(f'<text class="panel-title" x="{px + 12}" y="{y + 20}">{esc(panel.title.upper())}</text>')
                top = y + 22
            parts.append(f'<svg x="{px + (panel_w - panel.width) / 2:.1f}" y="{top + 4}" width="{panel.width}" '
                         f'height="{panel.height}" viewBox="0 0 {panel.width} {panel.height}">{panel.body}</svg>')
        y += row_h + gap
    for line in textwrap.wrap(caption, int((width - 2 * pad) / 6.4)):
        parts.append(f'<text class="caption" x="{pad}" y="{y + 10}">{esc(line)}</text>')
        y += 18
    height = y + pad - 4
    # REUSE-IgnoreStart (the licence header of the SVG this writes)
    svg = (f'<svg xmlns="http://www.w3.org/2000/svg" class="chart" viewBox="0 0 {width} {height}" width="{width}" '
           f'height="{height}" role="img" aria-label="{esc(title)}">\n<!--\nSPDX-FileCopyrightText: Bruno Pacheco\n\n'
           f'SPDX-License-Identifier: Apache-2.0\n\nGenerated by site/performance/make_page.py from the published '
           f'benchmark runs: edit the script, not this file.\n-->\n<style>{STANDALONE_CSS}</style>'
           f'<rect class="bg" width="{width}" height="{height}" rx="6"/>' + "".join(parts) + "</svg>\n")
    # REUSE-IgnoreEnd
    CHARTS.mkdir(exist_ok=True)
    (CHARTS / f"{name}.svg").write_text(svg)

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
               y_title, tooltip, names=None):
    """One panel of a line chart: `series` maps a series (an engine, by default) to one value per x (None for a gap),
    each named by `names` at its end."""
    names = names or NAMES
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
        parts.append(f'<text class="direct" x="{x + 12:.1f}" y="{y + 4:.1f}">{esc(names[engine])}</text>')

    return Panel(title, width, height, "".join(parts), title)


def legend(engines=ENGINES, shapes=False):
    items = []
    for engine in engines:
        mark = f'<span class="key key-{engine}{" key-shape" if shapes else ""}" aria-hidden="true"></span>'
        items.append(f"<li>{mark}{esc(NAMES[engine])}</li>")
    return '<ul class="legend">' + "".join(items) + "</ul>"


def figure(caption, panels, legend_html=None, keys=None, export=None):
    """A chart: its legend, panels and caption; with export=(name, title), also a standalone SVG of it."""
    if export:
        export_svg(export[0], export[1], re.sub(r"<[^>]+>", "", html.unescape(caption)), panels, keys or ENGINE_KEYS)
    return (f'<figure class="chart">{legend_html or (keys_html(keys) if keys else legend())}<div class="panels">'
            f'{"".join(p.html() for p in panels)}</div><figcaption>{caption}</figcaption></figure>')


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
                  "The scale is logarithmic: each grid line is ten times the one below it.", panels,
                  export=("latency", "Time per decision as the table grows: Praecepta, Camunda 8 and Drools"))


def allocation_chart():
    panels = [line_panel(title, size_series(scale, family, lambda m: m[1]), **SIZE_AXIS,
                         y_low=10, y_high=1e8, y_ticks=[10, 1e3, 1e5, 1e7], y_log=True, y_unit="B",
                         y_title="bytes allocated per decision (log scale)",
                         tooltip=lambda e, t, x, v: f"{NAMES[e]}, {x} rules: {v:,.0f} bytes")
              for family, title in FAMILIES]
    return figure("Memory allocated on the heap by one decision, as measured by JMH's GC profiler. Every byte "
                  "allocated is work for the garbage collector.", panels)


def heap_chart():
    def series(family):
        return {engine: [heap[f"{family}-{n}"][engine][0] for n in SIZES] for engine in ENGINES}

    panels = [line_panel(title, series(family), **SIZE_AXIS, y_low=0, y_high=150, y_ticks=[0, 50, 100, 150],
                         y_log=False, y_unit="", y_title="MB of heap retained",
                         tooltip=lambda e, t, x, v: f"{NAMES[e]}, {x} rules: {v:.1f} MB")
              for family, title in FAMILIES]
    return figure("Heap retained by one built engine, measured in a fresh JVM after a full garbage collection. "
                  "This scale is linear.", panels)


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
                  "thread. Higher is better.", panels)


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
    panel = Panel(None, width, height, "".join(parts), "How many times longer Camunda and Drools take than Praecepta",
                  wide=True)
    return figure("Each mark is one benchmark: how many times longer Camunda (circles) or Drools (diamonds) take for "
                  "one decision than Praecepta. 1× would be as fast; the scale is logarithmic.",
                  [panel], legend(("camunda", "drools"), shapes=True),
                  keys=[("camunda", "Camunda", "dot"), ("drools", "Drools", "diamond")],
                  export=("speedup", "How many times longer Camunda 8 and Drools take than Praecepta"))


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
    panel = Panel(None, width, height, "".join(parts), "Milliseconds from a fresh JVM to the first decision", wide=True)
    return figure("From a new JVM with nothing loaded: read the DMN document, build the engine and evaluate one "
                  "input. Mean over ten JVMs. Shorter is better.", [panel])


def nice_ceiling(value):
    """The axis end above value: 1, 2, 2.5 or 5 times a power of ten, and its tick step."""
    power = 10 ** math.floor(math.log10(value))
    for factor, step in ((1, .25), (2, .5), (2.5, .5), (4, 1), (5, 1), (8, 2), (10, 2.5)):
        if value <= factor * power:
            return factor * power, step * power
    return 10 * power, 2.5 * power


def bar_panel(title, groups, *, axis_title, fmt, width=520):
    """Horizontal bars from zero, grouped: groups = [(label, [(series, name, value)])]. Every bar is labelled with its
    name and value, so a reader needs no colour to tell them apart."""
    longest = max(len(name) + 1 + len(fmt(value)) for _, b in groups for _, name, value in b)
    left, right, top, bar_h, gap, group_gap = 92, max(70, 16 + round(7.6 * longest)), 6, 15, 2, 14
    bars = sum(len(b) for _, b in groups)
    base = top + bars * (bar_h + gap) + len(groups) * group_gap
    height = base + 44
    high, step = nice_ceiling(max(v for _, b in groups for *_, v in b) * 1.02)
    plot_w = width - left - right

    def x_at(v):
        return left + plot_w * v / high

    parts = []
    tick = 0.0
    while tick <= high + 1e-9:
        x = x_at(tick)
        parts.append(f'<line class="grid" x1="{x:.1f}" x2="{x:.1f}" y1="{top}" y2="{base}"/>')
        parts.append(f'<text class="tick" x="{x:.1f}" y="{base + 18}" text-anchor="middle">{tick:,.10g}</text>')
        tick += step
    parts.append(f'<text class="axis-title" x="{left + plot_w / 2:.1f}" y="{height - 6}" text-anchor="middle">'
                 f'{esc(axis_title)}</text>')
    y = top + group_gap / 2
    for label, series in groups:
        group_h = len(series) * (bar_h + gap) - gap
        parts.append(f'<text class="row-label" x="{left - 10}" y="{y + group_h / 2 + 4:.1f}" text-anchor="end">'
                     f'{esc(label)}</text>')
        for cls, name, value in series:
            x0, x1, r = left, max(x_at(value), left + 4), 3
            path = (f"M{x0},{y:.1f} H{x1 - r:.1f} Q{x1:.1f},{y:.1f} {x1:.1f},{y + r:.1f} V{y + bar_h - r:.1f} "
                    f"Q{x1:.1f},{y + bar_h:.1f} {x1 - r:.1f},{y + bar_h:.1f} H{x0} Z")
            tip = f"{label}, {name}: {fmt(value)}"
            parts.append(f'<g class="pt s-{cls}"><title>{esc(tip)}</title>'
                         f'<rect class="hit" x="{x0}" y="{y - 1:.1f}" width="{max(x1 - x0, 24):.1f}" height="{bar_h + 2}"/>'
                         f'<path class="bar" d="{path}"/></g>')
            parts.append(f'<text class="value" x="{x1 + 6:.1f}" y="{y + bar_h - 3:.1f}">{esc(name)} '
                         f'<tspan class="tick">{esc(fmt(value))}</tspan></text>')
            y += bar_h + gap
        y += group_gap - gap
    parts.append(f'<line class="axis" x1="{left}" x2="{left}" y1="{top}" y2="{base}"/>')
    return Panel(title, width, height, "".join(parts), title)


def percentile_chart():
    """Latency percentiles of one decision, per table, on a log scale."""
    points = [("50.0", "p50"), ("90.0", "p90"), ("99.0", "p99"), ("99.9", "p99.9")]
    values = [tails[t][e]["primaryMetric"]["scorePercentiles"][p] for t in tails for e in ENGINES for p, _ in points]
    low, high = 10 ** math.floor(math.log10(min(values))), 10 ** math.ceil(math.log10(max(values)))
    y_ticks = [10 ** k for k in range(round(math.log10(low)), round(math.log10(high)) + 1)]
    panels = []
    for table in tails:
        series = {e: [tails[table][e]["primaryMetric"]["scorePercentiles"][p] for p, _ in points] for e in ENGINES}
        panels.append(line_panel(f"{table}", series, xs=[1, 2, 3, 4], x_labels=[label for _, label in points],
                                 x_title="percentile", x_log=False, y_low=low, y_high=high, y_ticks=y_ticks, y_log=True,
                                 y_unit="", y_title="µs per decision (log scale)",
                                 tooltip=lambda e, t, x, v: f"{NAMES[e]}, {t}, {x}: {number(v)} µs"))
    return figure("Each decision timed on its own, on one thread: the share of decisions faster than each value. "
                  "The scale is logarithmic. The maximum, a pause of the JVM, is in the table.", panels)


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


MODE_KEYS = [("runtime", "Runtime loading", "bar"), ("generated", "Generated classes", "bar"),
             ("native", "Native image", "bar")]
NATIVE_KEYS = [("generated", "Generated classes, JIT", "bar"), ("native", "Native, GraalVM CE", "bar"),
               ("oracle", "Native, Oracle GraalVM", "bar"), ("oracle-pgo", "Native, Oracle GraalVM with PGO", "bar")]
SHORT = {"runtime": "Runtime", "generated": "Generated", "native": "GraalVM CE", "oracle": "Oracle",
         "oracle-pgo": "Oracle PGO"}
# the native images a chart can show; the G1 variants (#243) need colours of their own first
CHART_NATIVE = ["native", "oracle", "oracle-pgo"]


def span(values, unit="", digits=None):
    """A range of values, as text: "7.2–94 ms", or one value when both ends round alike."""
    show = (lambda v: f"{v:.{digits}f}") if digits is not None else rounded
    low, high = show(min(values)), show(max(values))
    return f"{low}{unit}" if low == high else f"{low}–{high}{unit}"


def modes_models():
    return [model for model, _ in summarise.MODELS if all((model, m) in modes for m, _, _ in summarise.BASE_MODES)]


def modes_threads():
    """The thread count the charts show: 4, where the harness and JMH agree, or the most the run has below 8."""
    return 4 if 4 in MODES_THREADS else (MODES_THREADS[-1] if MODES_THREADS else None)


def modes_chart():
    models = modes_models()
    base = [mode for mode, _, _ in summarise.BASE_MODES]

    def groups(value):
        return [(model, [(mode, SHORT[mode] if mode != "native" else "Native", value(modes[(model, mode)]))
                         for mode in base]) for model in models]
    panels = [bar_panel("First decision", groups(lambda e: e["first_ms"]), axis_title="ms from process start (median)",
                        fmt=lambda v: f"{number(v)} ms"),
              bar_panel("Time per decision", groups(lambda e: e["mean_ns"]), axis_title="ns per decision after warm-up",
                        fmt=lambda v: f"{v:,.0f} ns"),
              bar_panel("Peak memory", groups(lambda e: e["rss_kb"] / 1024), axis_title="MB resident in steady state",
                        fmt=lambda v: f"{v:,.0f} MB")]
    t = modes_threads()
    if t and all(t in modes[(model, mode)]["throughput"] for model in models for mode in base):
        panels.append(bar_panel(f"Throughput, {t} threads", groups(lambda e: e["throughput"][t]),
                                axis_title="decisions per ms, one decider shared", fmt=lambda v: f"{v:,.0f}/ms"))
    return figure("Each mode on each model, in fresh processes: shorter bars are better, except throughput. The JVM ran "
                  "with its default heap settings, so its memory is how far the heap grew, not what Praecepta needs.",
                  panels, keys=MODE_KEYS,
                  export=("modes", "Praecepta's three modes: start-up, time per decision, memory and throughput"))


def modes_findings():
    """What each mode is good for, as this run's numbers show it: only when it has all three modes on every model."""
    models = modes_models()
    if not models:
        return ""

    def values(mode, key):
        return [modes[(model, mode)][key] for model in models]
    native_first = values("native", "first_ms")
    jvm_first = values("runtime", "first_ms") + values("generated", "first_ms")
    native_rss = [kb / 1024 for kb in values("native", "rss_kb")]
    jvm_rss = [kb / 1024 for kb in values("runtime", "rss_kb") + values("generated", "rss_kb")]
    generated_gain = [r / g for r, g in zip(values("runtime", "mean_ns"), values("generated", "mean_ns"))]
    native_cost = [n / g for n, g in zip(values("native", "mean_ns"), values("generated", "mean_ns"))]
    first_gap = max(abs(g / r - 1) for r, g in zip(values("runtime", "first_ms"), values("generated", "first_ms")))
    t = modes_threads()
    scaling = ""
    if t and t > 1 and all(1 in modes[(m, mode)]["throughput"] and t in modes[(m, mode)]["throughput"]
                           for m in models for mode, _, _ in summarise.BASE_MODES):
        gains = [modes[(m, mode)]["throughput"][t] / modes[(m, mode)]["throughput"][1]
                 for m in models for mode, _, _ in summarise.BASE_MODES]
        scaling = (f"<li><strong>Every mode shares a decider across threads:</strong> {t} threads make "
                   f"{span(gains, '×')} the decisions of one.</li>")
    return f"""
      <ul class="plain">
        <li><strong>Start-up and memory: the native image.</strong> Its first answer comes {span(native_first, " ms")}
          after the process starts, against {span(jvm_first, " ms")} on the JVM, and it peaks at
          {span(native_rss, " MB")} against {span(jvm_rss, " MB")}.</li>
        <li><strong>Time per decision: the generated classes.</strong> {span(generated_gain, "×")} as fast as runtime
          loading; the native image takes {span(native_cost, "×")} their time{" (but see " if NATIVE_RUN else ""}{'<a href="#native-tuning">tuning the native image</a>)' if NATIVE_RUN else ""}.</li>
        <li><strong>DMN that changes without a build: runtime loading.</strong> It starts as fast as the generated
          classes (within {first_gap:.0%}): both read the DMN document when they load.</li>{scaling}
      </ul>"""


def modes_section():
    """The section on Praecepta's modes, only for a run with the modes suite."""
    if not modes:
        return ""
    graalvm = modes_env.get("graalvm", "")
    native = any(mode == "native" for _, mode in modes)
    items = "".join(f"<li><strong>{esc(name)}</strong>: {code(text)}.</li>"
                    for mode, name, text in summarise.BASE_MODES if any(m == mode for _, m in modes))
    models = "".join(f"<li><code>{esc(model)}</code>: {code(text)}.</li>"
                     for model, text in summarise.MODELS if any(m == model for m, _ in modes))
    compiled = (f"The native image was built by {esc(graalvm)}." if native
                else "This run has no native image: GraalVM was not found.")
    praecepta, java = modes_env.get("praecepta", ""), modes_env.get("java", "").split("+")[0]
    if praecepta and MODES_RUN != RUN:
        commit = modes_env.get("commit", "").split(" ")[0]
        compiled = (f"A later run than the rest of the page: Praecepta {esc(praecepta)}"
                    f"{f' (commit <code>{esc(commit)}</code>)' if commit else ''}, Java {esc(java)} for the JVM "
                    f"modes. {compiled}")
    how = (f"<p>Each mode was timed on the same models, in fresh processes, by a plain <code>main</code> harness, as "
           f"JMH does not run in a native image; every mode's answers were checked against runtime loading's first. "
           f"{compiled}</p><ul class=\"plain\">{items}</ul><ul class=\"plain\">{models}</ul>")
    chart = modes_chart() if modes_models() else ""
    return f"""

    <section id="modes" class="wrap section prose" aria-labelledby="modes-title">
      <h2 id="modes-title">Runtime loading, generated classes or native image</h2>
      <p>
        An application runs Praecepta in one of three ways. Which to choose, as the numbers show:
      </p>{modes_findings()}
      {chart}
      {numbers(how, modes_startup_table(), modes_latency_table(), modes_throughput_table(), modes_agreement_table(),
               modes_inputs_table(), label="How it was measured, and the numbers")}
    </section>"""


def native_variants_section():
    """Oracle GraalVM's native images against GraalVM Community's, from NATIVE_RUN (#237), only once one is published."""
    if not NATIVE_RUN:
        return ""
    variants = [(mode, name) for mode, name, _ in summarise.NATIVE_VARIANTS if any(m == mode for _, m in native_runs)]
    models = [model for model, _ in summarise.MODELS if (model, "native") in native_runs]
    threads_all = sorted({t for (_, mode), e in native_runs.items() if mode in summarise.NATIVE_MODES for t in e["throughput"]})
    names = {mode: name for mode, name, _ in summarise.MODES}
    ratios = {(model, mode): summarise.native_ratios(native_runs, model, mode) for model in models for mode, _ in variants}

    def against_native(mode, key, thread=None):
        values = [r["throughput"].get(thread) if thread else r[key] for (_, m), r in ratios.items() if m == mode and r]
        return span([v for v in values if v], "×", 2)

    def against_generated(mode, key, thread=None):
        values = []
        for model in models:
            e, g = native_runs.get((model, mode)), native_runs.get((model, "generated"))
            if e and g:
                a, b = (e["throughput"].get(thread), g["throughput"].get(thread)) if thread else (e[key], g[key])
                if a and b:
                    values.append(a / b)
        return span(values, "×", 2) if values else "–"

    t = 4 if 4 in threads_all else (threads_all[-1] if threads_all else None)
    findings = []
    if "oracle-pgo" in dict(variants):
        findings.append(
            f"<li><strong>Profile-guided optimisation closes most of the gap to the JIT.</strong> The PGO image takes "
            f"{against_native('oracle-pgo', 'mean_ns')} the time per decision of GraalVM CE's"
            + (f" and makes {against_native('oracle-pgo', None, t)} its decisions per ms with {t} threads" if t else "")
            + f". Against the generated classes on the JIT, the native image goes from "
            f"{against_generated('native', 'mean_ns')} their time to {against_generated('oracle-pgo', 'mean_ns')}. Its "
            f"executable is the smallest ({against_native('oracle-pgo', 'size_bytes')}).</li>")
    if "oracle" in dict(variants):
        findings.append(
            f"<li><strong>Oracle GraalVM's defaults gain less:</strong> {against_native('oracle', 'mean_ns')} the time "
            f"per decision, for an executable {against_native('oracle', 'size_bytes')} as large.</li>")
    findings.append(f"<li><strong>Memory does not change:</strong> peak resident memory "
                    f"{span([v for (_, m), r in ratios.items() if r and r['rss_kb'] for v in [r['rss_kb']]], '×', 2)} "
                    f"that of GraalVM CE's image.</li>")
    shown = [m for m in ["generated"] + CHART_NATIVE if all((model, m) in native_runs for model in models)]
    keys = [k for k in NATIVE_KEYS if k[0] in shown]

    def groups(value):
        return [(model, [(mode, SHORT[mode] if mode != "generated" else "JIT", value(native_runs[(model, mode)]))
                         for mode in shown]) for model in models]
    panels = [bar_panel("Time per decision", groups(lambda e: e["mean_ns"]), axis_title="ns per decision after warm-up",
                        fmt=lambda v: f"{v:,.0f} ns")]
    if t and all(t in native_runs[(model, mode)]["throughput"] for model in models for mode in shown):
        panels.append(bar_panel(f"Throughput, {t} threads", groups(lambda e: e["throughput"][t]),
                                axis_title="decisions per ms, one decider shared", fmt=lambda v: f"{v:,.0f}/ms"))
    chart = figure("The generated classes on the JIT compiler, and the same classes compiled to a native image by "
                   "GraalVM CE, by Oracle GraalVM, and by Oracle GraalVM with a profile of the workload (PGO). Shorter "
                   "is better for time, longer for throughput.", panels, keys=keys,
                   export=("native-tuning", "Tuning the native image: GraalVM CE, Oracle GraalVM and PGO"))
    rows = []
    for model in models:
        for mode in summarise.NATIVE_MODES:
            e = native_runs.get((model, mode))
            if not e:
                continue
            rows.append([f"<code>{esc(model)}</code>", esc(names[mode]), optional(e["first_ms"]), optional(e["mean_ns"]),
                         optional(e["p99_ns"]), megabytes(e["rss_kb"])]
                        + [optional(e["throughput"].get(tt)) for tt in threads_all]
                        + ["–" if e["size_bytes"] is None else f"{e['size_bytes'] / 1048576:,.1f} MB"])
    absolute = table("Each native image: first decision (median ms), ns per decision (mean, p99), peak RSS in steady "
                     "state, decisions per ms, and the executable's size",
                     ["Model", "Image", "First decision", "Mean", "p99", "Peak RSS"]
                     + [f"{tt} thread{'' if tt == 1 else 's'}" for tt in threads_all] + ["Size"], rows, numeric_from=2)
    oracle_graalvm = next((value for key, value in native_env.items() if key.startswith("oracle") and key.endswith(" graalvm")), "")
    g1 = any(mode.endswith("g1") for mode, _ in variants)
    run_name = NATIVE_RUN.relative_to(ROOT / "praecepta-benchmarks/results")
    about = (f"<p>One machine, {esc(native_env.get('cpu', ''))} ({esc(native_env.get('os', ''))}), apart from the rest "
             f"of the page: GraalVM CE's image ({esc(native_env.get('graalvm', ''))}) against Oracle GraalVM's "
             f"({esc(oracle_graalvm)}), the JVM modes on Java {esc(native_env.get('java', '').split('+')[0])}."
             + ("" if g1 else " No G1 variants: native images have G1 on Linux only.")
             + f" Raw results: <a href=\"{REPOSITORY}/tree/main/praecepta-benchmarks/results/{esc(run_name)}\">"
               f"<code>results/{esc(run_name)}</code></a>.</p>")
    return f"""

    <section id="native-tuning" class="wrap section prose" aria-labelledby="native-tuning-title">
      <h2 id="native-tuning-title">Tuning the native image</h2>
      <p>
        The native image above is GraalVM CE's, with its defaults. Oracle GraalVM can also optimise it with a profile
        of the workload. It is free to use but not open source, so the rest of the page stays on GraalVM CE; and the
        profile here was trained on the measured workload, which suits it better than production traffic would.
      </p>
      <ul class="plain">{"".join(findings)}</ul>
      {chart}
      {numbers(about, absolute)}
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


def method_details():
    return numbers(f"""<ul class="plain">
        <li><a href="https://github.com/openjdk/jmh">JMH</a> {esc(env["jmh"])}, {esc(env["profile"].split(" ", 1)[1].strip("()"))}:
          three JVMs per benchmark, five warm-up iterations of two seconds and five measured iterations of three
          seconds. Means carry a 99.9% confidence interval; allocation comes from JMH's GC profiler.</li>
        <li>Praecepta {minor} (commit <code>{esc(env["commit"])}</code>), Camunda 8's DMN engine dmn-scala
          {esc(camunda_version)} as Zeebe embeds it, and Drools DMN (kie-dmn-core) {esc(drools_version)}:
          {esc(env["java"])} on an {esc(env["cpu"])} with {esc(env["cores"])} cores and {esc(env["memory"])},
          {esc(env["os"])}, with nothing else running.</li>
        <li>The models beyond decision tables are checked against answers computed in plain Java, judged by the
          DMN 1.5 specification.</li>
        <li>Inputs are maps generated before timing and taken in turn from a workload of many, so consecutive
          decisions get different inputs. Each engine is called through its public API, as an application
          would.</li>
      </ul>""", label="The details")


def beyond_details():
    return numbers(f"""<p>
        One decision of a graph (<code>graphs/credit.dmn</code>): a literal expression that requires a decision
        table, which requires another. And one decision of seven models that exercise DMN 1.5 beyond decision
        tables, measured on Praecepta's commit <code>{esc(feature_env["commit"])}</code>:
      </p>
      {feature_rows()}
      <p>
        The <code>dates</code> workload adds a month only to days 1–28: DMN 1.5 (Table 57) keeps the day of the
        month, so 31 January plus one month has no answer, where Camunda and Drools move to the end of the month.
      </p>""",
      table("Decision requirement graph: µs per decision", ["Decision"] + [NAMES[e] for e in ENGINES] + ["Camunda / Praecepta", "Drools / Praecepta"],
             [["<code>MonthlyLimit</code>"] + [with_error(graph[e][2], summarise.TO_MICROSECONDS) for e in ENGINES]
              + [times(speedup(graph, e)) for e in ("camunda", "drools")]]),
      latency_tables(features, "Models beyond decision tables", "Model"), label="The models and the numbers")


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
        <li><strong>Same DMN, same answers.</strong> Every engine reads the same DMN file and is checked against
          Praecepta built straight from the rules before it is timed; the harness refuses to time an engine that
          disagrees.</li>
        <li><strong>JMH, one machine.</strong> Praecepta {minor}, Camunda 8's dmn-scala {esc(camunda_version)} and
          Drools {esc(drools_version)} in one JVM, {esc(env["java"])}, on an {esc(env["cpu"])} on mains power.</li>
        <li><strong>Everything published.</strong> The raw results, logs and command lines are
          <a href="{run_url}">in the repository</a>; quote a number with its machine and version.</li>
      </ul>
      {method_details()}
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
        A decision requirement graph and seven models of FEEL, business knowledge models and boxed expressions: the
        lead is smaller here, {rounded(min(graph_ratios + feature_ratios))}–{rounded(max(graph_ratios + feature_ratios))}×
        (the lower rows of the chart above).
      </p>
      {beyond_details()}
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
      {percentile_chart()}
      {numbers(tails_table())}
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
