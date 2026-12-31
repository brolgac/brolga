#!/usr/bin/env python3
"""Draws the charts of PERFORMANCE.md from results.json, one SVG for each theme.

usage: charts.py RESULTS_JSON OUT_DIR
"""

import json
import pathlib
import sys
from html import escape

THEMES = {
    "light": {"ink": "#1f2328", "muted": "#59636e", "grid": "#d1d9e0", "surface": "#ffffff",
              "brolgac": "#257de0", "brolgac-previous": "#8fbdf0", "ni": "#f47230", "java": "#00b894"},
    "dark": {"ink": "#f0f6fc", "muted": "#9198a1", "grid": "#3d444d", "surface": "#0d1117",
             "brolgac": "#338ced", "brolgac-previous": "#23609f", "ni": "#e76624", "java": "#00a888"},
}
NAMES = {"brolgac": "brolga", "brolgac-previous": "brolga, last release", "ni": "Native Image", "java": "OpenJDK"}
PROGRAMS = [("hello", "Hello world"), ("snakeyaml", "YAML"), ("minimal-json", "JSON"), ("exp4j", "Expressions"),
            ("havlak", "Havlak"), ("storage", "Storage"), ("ablation", "Small objects"), ("nbody", "n-body"),
            ("fannkuchredux", "fannkuch-redux"), ("orbit", "Orbit")]
WIDTH, LEFT, RIGHT = 560, 120, 52
BAR, GAP = 10, 2


class Svg:
    def __init__(self, theme, height, title):
        self.t, self.height, self.title, self.body = THEMES[theme], height, title, []

    def text(self, x, y, s, anchor="start", ink="ink", size=14, halo=False):
        ring = f' stroke="{self.t["surface"]}" stroke-width="4" paint-order="stroke"' if halo else ""
        self.body.append(f'<text x="{x:.1f}" y="{y:.1f}" text-anchor="{anchor}" fill="{self.t[ink]}" '
                         f'font-size="{size}"{ring}>{escape(s)}</text>')

    def line(self, x1, y1, x2, y2, color="grid", width=1, dash=None):
        self.body.append(f'<line x1="{x1:.1f}" y1="{y1:.1f}" x2="{x2:.1f}" y2="{y2:.1f}" stroke="{self.t[color]}" '
                         f'stroke-width="{width}"' + (f' stroke-dasharray="{dash}"' if dash else "") + "/>")

    def bar(self, x, y, w, series):
        r = min(4, w)
        self.body.append(f'<path d="M{x:.1f} {y:.1f}h{w - r:.1f}a{r:.1f} {r:.1f} 0 0 1 {r:.1f} {r:.1f}v{BAR - 2 * r:.1f}'
                         f'a{r:.1f} {r:.1f} 0 0 1 -{r:.1f} {r:.1f}h-{w - r:.1f}z" fill="{self.t[series]}"/>')

    def dot(self, x, y, series):
        self.body.append(f'<circle cx="{x:.1f}" cy="{y:.1f}" r="4" fill="{self.t[series]}" '
                         f'stroke="{self.t["surface"]}" stroke-width="1"/>')

    def legend(self, series, y):
        x = LEFT
        for s in series:
            self.body.append(f'<rect x="{x}" y="{y - 10}" width="12" height="12" rx="3" fill="{self.t[s]}"/>')
            self.text(x + 18, y, NAMES[s])
            x += 18 + 8 * len(NAMES[s]) + 22

    def render(self):
        return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{WIDTH}" height="{self.height}" '
                f'viewBox="0 0 {WIDTH} {self.height}" role="img" '
                "font-family=\"-apple-system, BlinkMacSystemFont, 'Segoe UI', 'Noto Sans', Helvetica, Arial, sans-serif\">"
                f"<title>{escape(self.title)}</title>" + "".join(self.body) + "</svg>\n")


def grouped_bars(theme, title, rows, series, top, ticks, tick_text, label_text, labelled, reference=None):
    """One group of bars for each program, on one axis from zero to `top`."""
    group = len(series) * (BAR + GAP) + 12
    start = 64
    end = start + group * len(rows)
    svg = Svg(theme, end + 30, title)
    scale = (WIDTH - LEFT - RIGHT) / top
    svg.legend(series, 20)
    for tick in ticks:
        svg.line(LEFT + tick * scale, start - 6, LEFT + tick * scale, end - 6)
        svg.text(LEFT + tick * scale, end + 14, tick_text(tick), "middle", "muted", 13)
    if reference:
        at, text = reference
        svg.line(LEFT + at * scale, start - 10, LEFT + at * scale, end - 6, "muted", 1.5, "6 4")
        svg.text(LEFT + at * scale, start - 16, text, "middle", "muted", 13)
    for i, (name, values) in enumerate(rows):
        y = start + i * group
        svg.text(LEFT - 10, y + (len(series) * (BAR + GAP) - GAP) / 2 + 5, name, "end")
        for k, s in enumerate(series):
            svg.bar(LEFT, y + k * (BAR + GAP), max(values[s] * scale, 1), s)
            if s in labelled:
                text = label_text(values[s])
                x = LEFT + values[s] * scale + 5
                # A label that would sit on the reference line moves to its right.
                if reference and x < LEFT + reference[0] * scale + 5 < x + 8 * len(text) + 5:
                    x = LEFT + reference[0] * scale + 5
                svg.text(x, y + k * (BAR + GAP) + BAR - 0.5, text, size=12, halo=True)
    return svg.render()


def build_scatter(theme, title, growth):
    start, end = 44, 344
    svg = Svg(theme, end + 48, title)
    left = 52
    maximum = max(row["lines"] for row in growth)
    x_scale, y_scale = (WIDTH - left - 24) / maximum, (end - start) / 20
    svg.legend(["brolgac", "ni"], 20)
    for tick in range(0, 21, 5):
        y = end - tick * y_scale
        svg.line(left, y, WIDTH - 24, y)
        svg.text(left - 8, y + 5, f"{tick} s", "end", "muted", 13)
    tick_step = 1000 if maximum <= 5000 else 5000 if maximum <= 30000 else 10000
    for tick in range(0, maximum + 1, tick_step):
        svg.text(left + tick * x_scale, end + 20, f"{tick:,}", "middle", "muted", 13)
    svg.text(left + maximum * x_scale / 2, end + 41, "Lines of Java source compiled", "middle", "muted", 13)
    for s in ("ni", "brolgac"):
        for row in growth:
            wall = row["configs"][s]["wall_s"]
            assert wall <= 20 and row["lines"] <= maximum, row["name"]
            svg.dot(left + row["lines"] * x_scale, end - wall * y_scale, s)
    return svg.render()


def main():
    results = json.loads(pathlib.Path(sys.argv[1]).read_text())
    out = pathlib.Path(sys.argv[2])
    NAMES["brolgac-previous"] = f"brolga {results['previous'].split()[1].split('+')[0]}"
    ours = ("brolgac", "brolgac-previous", "ni")
    by_name = {p["name"]: p["configs"] for p in results["programs"]}
    run = lambda name, s, field: by_name[name][s]["run"][field]
    relative = [(label, {s: 100 * run(name, s, "median_ms") / run(name, "java", "median_ms") for s in ours})
                for name, label in PROGRAMS]
    memory = [(label, {s: run(name, s, "peak_mb") for s in (*ours, "java")}) for name, label in PROGRAMS]
    growth = [g for g in results["growth"] if all("wall_s" in g["configs"].get(s, {}) for s in ("brolgac", "ni"))]
    for theme in THEMES:
        charts = {
            "run-time": grouped_bars(theme, "Run time as a share of OpenJDK's on one core", relative, list(ours),
                                     115, [0, 25, 50, 75], lambda v: f"{v}%", lambda v: f"{v:.0f}%", {"brolgac", "ni"},
                                     (100, "OpenJDK = 100%")),
            "memory": grouped_bars(theme, "Peak memory in MiB", memory, [*ours, "java"], 90,
                                   [0, 20, 40, 60, 80], lambda v: f"{v} MiB", lambda v: f"{v:.0f}", {"brolgac"}),
            "build-time": build_scatter(theme, f"Build time of {len(growth)} programs against their size", growth),
        }
        for name, svg in charts.items():
            (out / f"{name}-{theme}.svg").write_text(svg)
    print(f"{len(growth)} programs in the build chart")


if __name__ == "__main__":
    main()
