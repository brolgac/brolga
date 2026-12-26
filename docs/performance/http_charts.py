#!/usr/bin/env python3
"""Draws the HTTP charts of PERFORMANCE.md from results.json, one SVG for each theme.

usage: http_charts.py RESULTS_JSON OUT_DIR
"""
import json
import math
import pathlib
import statistics
import sys
from html import escape

THEMES = {
    "light": {"ink": "#1f2328", "muted": "#59636e", "grid": "#d1d9e0", "surface": "#ffffff",
              "brolgac": "#257de0", "native-image": "#f59b42",
              "native-image-oracle": "#d1500a", "native-image-pgo": "#7a2800", "java": "#00b894"},
    "dark": {"ink": "#f0f6fc", "muted": "#9198a1", "grid": "#3d444d", "surface": "#0d1117",
             "brolgac": "#338ced", "native-image": "#c2500f",
             "native-image-oracle": "#f59238", "native-image-pgo": "#ffd0a8", "java": "#00a888"},
}
NAMES = {"brolgac": "brolga", "native-image": "Native Image", "native-image-oracle": "Native Image (Oracle)",
         "native-image-pgo": "Native Image (PGO)",
         "java": "OpenJDK"}
WIDTH, LEFT, RIGHT = 720, 64, 16
PANELS = ["Median", "p90 (one request in 10 takes longer)", "p99 (one in 100 takes longer)",
          "p99.9 (one in 1,000 takes longer)"]

TIMES = [(0.1, "0.1 ms"), (1, "1 ms"), (10, "10 ms"), (100, "0.1 s"), (1000, "1 s"), (10000, "10 s"),
         (100000, "100 s")]


class Chart:
    def __init__(self, theme, title, seconds):
        self.t, self.title, self.seconds, self.body, self.height = THEMES[theme], title, seconds, [], 0

    def x(self, s): return LEFT + s / self.seconds * (WIDTH - LEFT - RIGHT)

    def text(self, x, y, s, anchor="start", ink="ink", size=14):
        self.body.append(f'<text x="{x:.1f}" y="{y:.1f}" text-anchor="{anchor}" fill="{self.t[ink]}" '
                         f'font-size="{size}">{escape(s)}</text>')

    def line(self, x1, y1, x2, y2, ink="grid", dash=""):
        dashes = f' stroke-dasharray="{dash}"' if dash else ""
        self.body.append(f'<line x1="{x1:.1f}" y1="{y1:.1f}" x2="{x2:.1f}" y2="{y2:.1f}" '
                         f'stroke="{self.t[ink]}"{dashes}/>')

    def legend(self, series, y):
        x = LEFT
        for s in series:
            self.body.append(f'<rect x="{x}" y="{y - 10}" width="12" height="12" rx="3" fill="{self.t[s]}"/>')
            self.text(x + 18, y, NAMES[s])
            x += 18 + 6.9 * len(NAMES[s]) + 18

    def path(self, points, series):
        """`points` are places on the page. None breaks the line."""
        d, pen = "", "M"
        for p in points:
            if p is None:
                pen = "M"
                continue
            d += f"{pen}{p[0]:.1f} {p[1]:.1f}"
            pen = "L"
        self.body.append(f'<path d="{d}" fill="none" stroke="{self.t[series]}" stroke-width="2" '
                         'stroke-linejoin="round" stroke-linecap="round"/>')

    def rates(self, rates, step, y):
        for i, r in enumerate(rates):
            self.text((self.x(i * step) + self.x((i + 1) * step)) / 2, y, f"{r:,}/s", "middle", "muted", 13)

    def steps(self, rates, step, top, bottom):
        for i in range(1, len(rates)): self.line(self.x(i * step), top, self.x(i * step), bottom, "grid", "3 3")

    def clock(self, y):
        for s in range(0, int(self.seconds) + 1, 60):
            anchor = "start" if s == 0 else "end" if s == self.seconds else "middle"
            self.text(self.x(s), y, f"{s // 60} min", anchor, "muted", 13)

    def render(self, height):
        return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{WIDTH}" height="{height}" '
                f'viewBox="0 0 {WIDTH} {height}" role="img" '
                "font-family=\"-apple-system, BlinkMacSystemFont, 'Segoe UI', 'Noto Sans', Helvetica, Arial, "
                "sans-serif\">"
                f"<title>{escape(self.title)}</title>" + "".join(self.body) + "</svg>\n")


def response(theme, runs, title):
    first = next(iter(runs.values()))
    step = first["step_s"]
    rates = [s["rate"] for s in first["steps"]]
    c = Chart(theme, title, step * len(rates))
    c.legend(runs, 20)
    c.rates(rates, step, 48)
    low, high, tall, y = math.log10(0.02), math.log10(200000), 130, 78
    for k, name in enumerate(PANELS):
        c.text(LEFT, y, name)
        top = y + 10
        bottom = top + tall
        place = lambda ms: bottom - (math.log10(ms) - low) / (high - low) * tall
        for ms, label in TIMES:
            c.line(LEFT, place(ms), WIDTH - RIGHT, place(ms))
            c.text(LEFT - 8, place(ms) + 4, label, "end", "muted", 12)
        c.steps(rates, step, top, bottom)
        for series, run in runs.items():
            c.path([None if s is None else (c.x((i + .5) * run["slice_s"]), place(max(s[k], 0.02)))
                    for i, s in enumerate(run["slices"])], series)
        y = bottom + 32
    c.clock(y - 14)
    return c.render(y)


def memory(theme, runs, title):
    first = next(iter(runs.values()))
    step = first["step_s"]
    rates = [s["rate"] for s in first["steps"]]
    c = Chart(theme, title, step * len(rates))
    c.legend(runs, 20)
    c.rates(rates, step, 48)
    peak = max(m for r in runs.values() for _, m in r["memory_mib"])
    gap = next(g for g in (10, 20, 25, 50, 100, 200) if peak / g <= 5.5)
    top_value = math.ceil(peak / gap) * gap
    top, bottom = 62, 282
    for v in range(0, top_value + 1, gap):
        at = bottom - v / top_value * (bottom - top)
        c.line(LEFT, at, WIDTH - RIGHT, at)
        c.text(LEFT - 8, at + 4, f"{v} MiB", "end", "muted", 12)
    c.steps(rates, step, top, bottom)
    for series, run in runs.items():
        c.path([(c.x(s), bottom - m / top_value * (bottom - top))
                for s, m in run["memory_mib"] if s <= c.seconds], series)
    c.clock(bottom + 20)
    return c.render(bottom + 32)


def limits(theme, results, title):
    """The most requests a second each server answers, as bars for one and four cores."""
    c = Chart(theme, title, 1)
    groups = [("One core", "one"), ("Four cores", "four")]
    c.legend(NAMES, 20)
    most = max(max(v) for v in results.values())
    left, y = 110, 44
    for words, cores in groups:
        c.text(left - 10, y + 41, words, "end")
        for series in NAMES:
            value = statistics.median(results[f"{cores}-{series}"])
            width = value / most * (WIDTH - left - 80)
            c.body.append(f'<path d="M{left} {y}h{width - 4:.1f}a4 4 0 0 1 4 4v8a4 4 0 0 1 -4 4h-{width - 4:.1f}z" '
                          f'fill="{c.t[series]}"/>')
            c.text(left + width + 8, y + 13, f"{value:,.0f}", ink="muted", size=13)
            y += 18
        y += 20
    return c.render(y - 8)


def main():
    results = json.loads(pathlib.Path(sys.argv[1]).read_text())
    out = pathlib.Path(sys.argv[2])
    for theme in THEMES:
        (out / f"http-limit-{theme}.svg").write_text(
            limits(theme, results["limits"], "Most requests a second an HTTP server answers"))
        for cores in ("one", "four"):
            runs = {r: results["ramps"][f"{cores}-{r}"] for r in NAMES}
            words = "one core" if cores == "one" else "four cores"
            (out / f"http-response-{cores}-{theme}.svg").write_text(
                response(theme, runs, f"Response time of an HTTP server on {words} as requests rise"))
            (out / f"http-memory-{cores}-{theme}.svg").write_text(
                memory(theme, runs, f"Memory of an HTTP server on {words} as requests rise"))


if __name__ == "__main__":
    main()
