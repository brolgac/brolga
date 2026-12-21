#!/usr/bin/env python3
"""Builds the project's web page from files in the repository.

  web_page.py build --status PAGE [--main-status PAGE] --repo URL [--out DIR]
  web_page.py selftest

`build` writes a folder of static files and publishes nothing:

  index.html              docs/site/front.html, with the figures and charts of docs/site/*.json
  install.html            INSTALL.md
  status/index.html       the status page of the newest release (--status)
  status/main/index.html  the status page of `main`, marked as unreleased (--main-status)

A `{{NAME}}` in front.html is filled in here, and a name without a value stops the build. A link to a
file of the repository points at that file in the newest release's tag.
"""

import argparse
import html
import json
import math
import posixpath
import re
import shutil
import sys
import tempfile
from dataclasses import dataclass
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
RELEASES = Path("docs/releases")
FRONT = Path("docs/site")
IMAGES = [Path("docs/brand/brolga.svg"), Path("docs/brand/brolga-large.svg")]
RUNTIMES = {"brolga": "brolga", "ni": "Native Image", "java": "OpenJDK"}

# Where a link to one of these goes instead of to the repository.
PAGES = {"INSTALL.md": "install.html"}


class SiteError(Exception):
    """The site cannot be built from these files."""


@dataclass(frozen=True)
class Release:
    version: str
    name: str
    date: str

    @property
    def tag(self):
        return f"v{self.version}"

    @property
    def order(self):
        return tuple(int(n) for n in self.version.split("."))


def read_release(path):
    """A release's version, name and date, from the heading and the date its notes open with."""
    lines = path.read_text().splitlines()
    heading = re.fullmatch(r'# brolgac (\d+(?:\.\d+)+) "(.+)"', lines[0])
    date = re.match(r"(\d{4}-\d{2}-\d{2})(?:\.|$)", lines[2]) if len(lines) > 2 else None
    if not heading or not date:
        raise SiteError(f"{path}: the notes open with `# brolgac <version> \"<name>\"`, a blank line and the date")
    if heading[1] != path.stem:
        raise SiteError(f"{path}: the heading names version {heading[1]}")
    return Release(heading[1], heading[2], date[1])


def releases(root):
    notes = [p for p in (root / RELEASES).glob("*.md") if p.stem[0].isdigit()]
    if not notes:
        raise SiteError(f"{root / RELEASES} holds no release notes")
    return sorted((read_release(p) for p in notes), key=lambda r: r.order, reverse=True)


def slug(title):
    """The anchor GitHub gives a heading."""
    return re.sub(r"[^\w\- ]", "", title.lower()).replace(" ", "-")


class Markdown:
    """Renders the part of Markdown these files use. Anything else is a SiteError, never wrong text."""

    BLOCK = re.compile(r"#{1,6} |```|- |\d+\. |\||<!--|<img ")

    def __init__(self, source, link):
        self.source = source
        self.link = link

    def fail(self, line, why):
        raise SiteError(f"{self.source}: {why}: {line!r}")

    def inline(self, text):
        out = []
        at = 0
        token = re.compile(r"`([^`]+)`|\[((?:[^\[\]]|`[^`]*`)+)\]\(([^()\s]+)\)|\*\*(.+?)\*\*")
        for m in token.finditer(text):
            out.append(self.plain(text[at:m.start()], text))
            if m[1] is not None:
                out.append(f"<code>{html.escape(m[1])}</code>")
            elif m[2] is not None:
                out.append(f'<a href="{html.escape(self.link(m[3]))}">{self.inline(m[2])}</a>')
            else:
                out.append(f"<strong>{self.inline(m[4])}</strong>")
            at = m.end()
        out.append(self.plain(text[at:], text))
        return "".join(out)

    def plain(self, text, line):
        if re.search(r"[`*\[\]]|<[a-zA-Z/!]|(?<!\w)_|_(?!\w)", text):
            self.fail(line, "this Markdown is not handled")
        return html.escape(text, quote=False)

    def cells(self, line):
        parts = re.findall(r"(?:[^|`]|`[^`]*`)+", line.strip().strip("|"))
        return [p.strip() for p in parts]

    def render(self, text):
        lines = text.splitlines()
        out = []
        i = 0
        while i < len(lines):
            line = lines[i]
            if not line.strip():
                i += 1
            elif m := re.fullmatch(r"(#{1,6}) (.+)", line):
                level = len(m[1])
                out.append(f'<h{level} id="{slug(m[2])}">{self.inline(m[2])}</h{level}>')
                i += 1
            elif line.startswith("```"):
                end = next((n for n in range(i + 1, len(lines)) if lines[n] == "```"), None)
                if end is None:
                    self.fail(line, "this code block has no end")
                out.append(f"<pre><code>{html.escape(chr(10).join(lines[i + 1:end]))}</code></pre>")
                i = end + 1
            elif line.startswith("|"):
                rows = []
                while i < len(lines) and lines[i].startswith("|"):
                    rows.append(lines[i])
                    i += 1
                out.append(self.table(rows))
            elif line.startswith("- ") or re.match(r"\d+\. ", line):
                tag = "ul" if line.startswith("- ") else "ol"
                marker = re.compile(r"- " if tag == "ul" else r"\d+\. ")
                items = []
                while i < len(lines) and lines[i].strip():
                    if m := marker.match(lines[i]):
                        items.append(lines[i][m.end():])
                    elif lines[i].startswith("  ") and not self.BLOCK.match(lines[i].strip()):
                        items[-1] += " " + lines[i].strip()
                    else:
                        self.fail(lines[i], "this list is not handled")
                    i += 1
                out.append(f"<{tag}>" + "".join(f"<li>{self.inline(x)}</li>" for x in items) + f"</{tag}>")
            elif self.BLOCK.match(line) or line.startswith((" ", ">")):
                self.fail(line, "this Markdown is not handled")
            else:
                words = []
                while i < len(lines) and lines[i].strip() and not self.BLOCK.match(lines[i]):
                    words.append(lines[i].strip())
                    i += 1
                out.append(f"<p>{self.inline(' '.join(words))}</p>")
        return "\n".join(out)

    def table(self, rows):
        if len(rows) < 2 or not all(re.fullmatch(r":?-+:?", c) for c in self.cells(rows[1])):
            self.fail(rows[0], "this table has no line under its header")
        head = self.cells(rows[0])
        body = [self.cells(r) for r in rows[2:]]
        for cells, row in zip(body, rows[2:]):
            if len(cells) != len(head):
                self.fail(row, f"this table row has {len(cells)} cells and the header {len(head)}")
        th = "".join(f"<th>{self.inline(c)}</th>" for c in head)
        trs = "".join("<tr>" + "".join(f"<td>{self.inline(c)}</td>" for c in r) + "</tr>" for r in body)
        return f'<div class="wide"><table><thead><tr>{th}</tr></thead><tbody>{trs}</tbody></table></div>'


def linker(root, repo, tag, source):
    """Turns a link written in `source` into one that works on the site."""
    def link(target):
        if re.match(r"https?://", target):
            return target
        path, _, anchor = target.partition("#")
        path = posixpath.normpath(posixpath.join(posixpath.dirname(source), path)) if path else source
        full = path + (f"#{anchor}" if anchor else "")
        if not (root / path).exists():
            raise SiteError(f"{source}: the link to {target} names no file")
        if path in PAGES:
            return (PAGES[path] if path != source else "") + (f"#{anchor}" if anchor else "")
        kind = "tree" if (root / path).is_dir() else "blob"
        return f"{repo}/{kind}/{tag}/{full}"
    return link


CSS = """
:root { color-scheme: light dark; --night: #0f172a; --fg: #0f172a; --bg: #f1f5f9; --muted: #475569; --line: #cbd5e1;
  --crest: #d63b2a; --code: #e2e8f0; }
@media (prefers-color-scheme: dark) { :root { --fg: #f1f5f9; --bg: #17223a; --muted: #b3c0d2; --line: #33435f;
  --crest: #ef4e3a; --code: #0b1222; } }
* { box-sizing: border-box; }
body { margin: 0; font: 1.0625rem/1.6 system-ui, -apple-system, "Segoe UI", "Noto Sans", sans-serif; color: var(--fg);
  background: var(--bg); }
a { color: inherit; text-decoration-color: var(--crest); text-decoration-thickness: 2px; text-underline-offset: 4px; }
a:hover { text-decoration-thickness: 4px; }
:focus-visible { outline: 3px solid #fbbf24; outline-offset: 3px; }
header { background: var(--night); color: #f8fafc; }
header nav, main, footer { width: min(50rem, 100% - 3rem); margin-inline: auto; }
header nav { display: flex; flex-wrap: wrap; align-items: baseline; gap: .5rem 1.75rem; padding-block: 1.5rem; font-size: 1rem; }
header a { text-decoration: none; } header a:hover { text-decoration: underline; }
header .home { margin-right: auto; font-size: 1.25rem; font-weight: 700; letter-spacing: -0.02em; }
h1, h2, h3 { line-height: 1.15; letter-spacing: -0.025em; } h1 { font-size: 2.6rem; margin-top: 3rem; } h2 { margin-top: 3rem; }
code, pre { font-family: ui-monospace, "Cascadia Code", "SF Mono", Menlo, "DejaVu Sans Mono", monospace; font-size: .9em; }
code { padding: 0 .25em; background: var(--code); border-radius: 3px; overflow-wrap: anywhere; }
pre { padding: 1rem 1.2rem; background: var(--night); color: #e2e8f0; border-radius: 10px; overflow-x: auto; }
pre code { padding: 0; font-size: 1em; background: none; overflow-wrap: normal; }
.wide { overflow-x: auto; }
table { border-collapse: collapse; width: 100%; }
th, td { text-align: left; vertical-align: top; padding: .5rem .8rem .5rem 0; border-bottom: 1px solid var(--line); }
footer { margin-top: 4rem; padding-block: 2rem; border-top: 1px solid var(--line); color: var(--muted); font-size: 1rem; }
"""


def page(title, body, repo, licence):
    nav = "".join(f'<a href="{html.escape(to)}">{name}</a>' for name, to in (
        ("Install", "install.html"), ("What works", "status/index.html"), ("Source", repo)))
    return f"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>{html.escape(title)}</title><link rel="icon" href="brolga.svg"><style>{CSS}</style></head><body>
<header><nav><a class="home" href="index.html">brolga</a>{nav}</nav></header>
<main>
{body}
</main>
<footer>{licence}</footer>
</body></html>
"""


def run_time(value):
    return f"{value:.1f} ms" if value < 10 else f"{value:.0f} ms"


def bars(run_ms, slower=None):
    """A bar for each runtime. With `slower`, each one takes that many times its run time to grow."""
    longest = max(run_ms.values())
    rows = []
    for key in (k for k in RUNTIMES if k in run_ms):
        timing = f' data-ms="{run_ms[key] * slower:.0f}"' if slower else ""
        rows.append(f'<div class="lane {key}"><span class="who">{RUNTIMES[key]}</span><span class="track">'
                    f'<span class="bar" style="--share:{100 * run_ms[key] / longest:.2f}%"{timing}></span></span>'
                    f'<span class="value">{run_time(run_ms[key])}</span></div>')
    return "\n".join(rows)


def scatter(programs, field, keys, top, step, unit, what):
    """One figure of each program against its lines of code, with a dot for each runtime."""
    left, above, width, height = 78, 48, 574, 400
    fewest, most = 30, 30_000
    right, below = left + width, above + height

    def x(lines):
        return left + width * math.log(lines / fewest) / math.log(most / fewest)

    def y(value):
        return below - value * height / top

    parts = []
    for i, key in enumerate(keys):
        at = left + 130 * i
        parts.append(f'<circle class="{key}" cx="{at + 8}" cy="14" r="8"/>'
                     f'<text class="key" x="{at + 24}" y="20">{RUNTIMES[key]}</text>')
    for tick in range(0, top + 1, step):
        parts.append(f'<line class="grid" x1="{left}" x2="{right}" y1="{y(tick):.1f}" y2="{y(tick):.1f}"/>'
                     f'<text class="end" x="{left - 10}" y="{y(tick) + 6:.1f}">{tick}</text>')
    for tick in (100, 1_000, 10_000):
        parts.append(f'<line class="grid" x1="{x(tick):.1f}" x2="{x(tick):.1f}" y1="{above}" y2="{below}"/>'
                     f'<text x="{x(tick):.1f}" y="{below + 28}">{tick:,}</text>')
    parts.append(f'<text x="{left + width / 2}" y="{below + 58}">Lines of code in the program</text>'
                 f'<text transform="translate(18 {above + height / 2}) rotate(-90)">{what} ({unit})</text>')
    for p in programs:
        values = {key: p[f"{key}_{field}"] for key in keys}
        if max(values.values()) > top or not fewest <= p["lines"] <= most:
            raise SiteError(f"programs.json: {p['name']} is outside the chart of {what.lower()}")
        name, at = p["name"].split("/")[-1], f"{x(p['lines']):.1f}"
        figures = ", ".join(f"{value:.3g} {unit} on {RUNTIMES[key]}" for key, value in values.items())
        title = html.escape(f"{name[0].upper()}{name[1:]}, {p['lines']:,} lines: {figures}")
        ends = [f"{y(value):.1f}" for value in values.values()]
        dots = "".join(f'<circle class="{key}" cx="{at}" cy="{end}" r="7"/>' for key, end in zip(keys, ends))
        parts.append(f'<g class="program"><title>{title}</title>'
                     f'<line x1="{at}" x2="{at}" y1="{ends[0]}" y2="{ends[-1]}"/>{dots}</g>')
    label = f"{what} of {len(programs)} programs, by lines of code, on {' and on '.join(RUNTIMES[k] for k in keys)}."
    return f'<svg class="scatter" viewBox="0 0 {right + 24} {below + 64}" role="img" aria-label="{label}">{"".join(parts)}</svg>'


def front_page(root, repo, newest, with_main):
    """The front page, with every `{{NAME}}` filled in."""
    figures = json.loads((root / FRONT / "figures.json").read_text())
    program_data = json.loads((root / FRONT / "programs.json").read_text())
    programs = program_data["programs"] if isinstance(program_data, dict) else program_data
    if isinstance(program_data, dict):
        for key in ("commit", "date", "machine", "run_placement", "run_locale"):
            if program_data[key] != figures[key]:
                raise SiteError(f"figures.json and programs.json have different {key}")
    for p in programs:
        if not p["same_stdout"]:
            raise SiteError(f"programs.json: {p['name']} printed something else on brolga, so its figures compare nothing")
    built = [p for p in programs if "ni_build_s" in p]
    largest = max(built, key=lambda p: p["lines"])
    tool = figures["tool"]

    def lines(program):
        return f"{round(next(p for p in programs if p['name'] == program)['lines'], -2):,}"

    def least(field):
        return f"{min(p[field] for p in programs if field in p):.0f}"

    unreleased = '<a href="status/main/index.html">What works in unreleased builds</a>' if with_main else ""
    values = {
        "HELLO_RUN": run_time(figures["hello_run_ms"]),
        "RACE": bars(tool["run_ms"], figures["race_slower"]),
        "SLOWER": str(figures["race_slower"]),
        "TOOL_LINES": lines(tool["program"]),
        "TOOL_NI": run_time(tool["native_image_ms"]),
        "MEMORY": scatter(programs, "mib", ["brolga", "java"], 130, 40, "MiB", "Peak memory"),
        "MEMORY_COUNT": str(len(programs)),
        "JAVA_LEAST": least("java_mib"),
        "BROLGA_LEAST": least("brolga_mib"),
        "BUILD": scatter(built, "build_s", ["brolga", "ni"], 20, 5, "seconds", "Build time"),
        "BUILD_COUNT": str(len(built)),
        "LARGEST_LINES": lines(largest["name"]),
        "BROLGA_LARGEST": f"{largest['brolga_build_s']:.1f}",
        "NI_LARGEST": f"{largest['ni_build_s']:.1f}",
        "NI_LEAST": least("ni_build_s"),
        "MEASURED": html.escape(figures["measured"]),
        "MAIN_STATUS": unreleased,
        "REPO": repo,
        "REPO_NAME": "/".join(repo.split("/")[-2:]),
        "TAG": newest.tag,
        "VERSION": newest.version,
    }
    source = (root / FRONT / "front.html").read_text()
    for path in re.findall(r"\{\{REPO\}\}/blob/\{\{TAG\}\}/([^\"#]+)", source):
        if not (root / path).is_file():
            raise SiteError(f"front.html: the link to {path} names no file")

    def value(m):
        if m[1] not in values:
            raise SiteError(f"front.html: {m[0]} has no value")
        return values[m[1]]

    return re.sub(r"\{\{(\w+)\}\}", value, source)


def mark_unreleased(status_page):
    """The status page of `main` with a line above its title that says it is not a release's."""
    note = '<p><strong>Unreleased.</strong> This page describes <code>main</code>. <a href="../index.html">The newest ' \
           'release\'s page</a> describes what you can install.</p>\n'
    if status_page.count("<body>") != 1:
        raise SiteError("--main-status: this is not a page `just status` wrote")
    return status_page.replace("<body>", "<body>\n" + note)


def build(root, repo, status, main_status, out):
    all_releases = releases(root)
    newest = all_releases[0]

    licence = f'brolga is offered under the <a href="{repo}/blob/{newest.tag}/LICENSE-MIT">MIT licence</a> or the ' \
              f'<a href="{repo}/blob/{newest.tag}/LICENSE-APACHE">Apache License 2.0</a>, at your choice.'

    install = Markdown("INSTALL.md", linker(root, repo, newest.tag, "INSTALL.md")).render((root / "INSTALL.md").read_text())
    files = {
        "index.html": front_page(root, repo, newest, main_status is not None),
        "install.html": page("Install brolga", install, repo, licence),
        "status/index.html": status.read_text(),
    }
    if main_status is not None:
        files["status/main/index.html"] = mark_unreleased(main_status.read_text())
    for name, text in files.items():
        (out / name).parent.mkdir(parents=True, exist_ok=True)
        (out / name).write_text(text)
    for image in IMAGES:
        shutil.copyfile(root / image, out / image.name)
    check_links(out)
    return sorted([*files, *(i.name for i in IMAGES)])


def check_links(out):
    """Every link between the site's own pages leads to a file, and to an anchor that is there."""
    for name in out.rglob("*.html"):
        for target in re.findall(r'(?:href|src)="([^"]*)"', name.read_text()):
            if re.match(r"https?:|data:", target):
                continue
            path, _, anchor = html.unescape(target).partition("#")
            file = (name.parent / path).resolve() if path else name
            if not file.is_file():
                raise SiteError(f"{name.relative_to(out)}: the link to {target} leads nowhere")
            if anchor and f'id="{anchor}"' not in file.read_text():
                raise SiteError(f"{name.relative_to(out)}: {target} names no anchor")


def selftest():
    def rendered(text):
        return Markdown("t.md", lambda to: f"<{to}>").render(text)

    def refused(action, part):
        try:
            action()
        except SiteError as e:
            assert part in str(e), (part, str(e))
        else:
            raise AssertionError(f"nothing refused: {part}")

    assert rendered("## A `b`, c\n\nOne\ntwo.") == '<h2 id="a-b-c">A <code>b</code>, c</h2>\n<p>One two.</p>'
    assert rendered("**x `a|b`** <- [d `e`](f#g)") \
        == '<p><strong>x <code>a|b</code></strong> &lt;- <a href="&lt;f#g&gt;">d <code>e</code></a></p>'
    assert rendered("- a\n  b\n- c\n\n1. d") == "<ul><li>a b</li><li>c</li></ul>\n<ol><li>d</li></ol>"
    assert rendered("```bash\na < b\n\n# c\n```") == "<pre><code>a &lt; b\n\n# c</code></pre>"
    assert "<th>A</th><th>B</th>" in rendered("| A | B |\n| --- | --- |\n| `x|y` | z |")
    assert "<td><code>x|y</code></td><td>z</td>" in rendered("| A | B |\n| --- | --- |\n| `x|y` | z |")
    for text, part in (("a *b* c", "not handled"), ("<b>x</b>", "not handled"), ("> q", "not handled"), ("- a\n  - b", "list"),
                       ("```\nx", "no end"), ("| a |\n| b |", "no line under"), ("| a | b |\n| - | - |\n| c |", "1 cells")):
        refused(lambda text=text: rendered(text), part)
    assert slug("From the Releases page") == "from-the-releases-page"

    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp) / "repo"
        (root / RELEASES).mkdir(parents=True)
        # The page is the real one, so a change that breaks it fails here.
        shutil.copytree(REPO / FRONT, root / FRONT)
        for path in [*IMAGES, Path("PERFORMANCE.md"), Path("docs/jdk-differences.md")]:
            (root / path).parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(REPO / path, root / path)
        for version, name in (("0.9.0", "Old"), ("0.10.0", "New")):
            (root / RELEASES / f"{version}.md").write_text(f'# brolgac {version} "{name}"\n\n2026-01-02\n\nText.\n')
        (root / RELEASES / "RELEASING.md").write_text("# Steps\n")
        install = "# brolga\n\n## Install\n\nRun it, then read [the steps](docs/releases/RELEASING.md) or [this](#install).\n"
        (root / "INSTALL.md").write_text(install)
        status = Path(tmp) / "status.html"
        status.write_text("<html><body><h1>brolgac status</h1></body></html>")

        def site(main=None):
            out = Path(tmp) / "out"
            shutil.rmtree(out, ignore_errors=True)
            return out, build(root, "https://host/o/r", status, main, out)

        out, files = site()
        assert files == ["brolga-large.svg", "brolga.svg", "index.html", "install.html", "status/index.html"], files
        front, program_data = (out / "index.html").read_text(), json.loads((root / FRONT / "programs.json").read_text())
        programs = program_data["programs"] if isinstance(program_data, dict) else program_data
        assert "{{" not in front and "brolga@0.10.0" not in front and "o/r@0.10.0" in front
        assert 'href="https://host/o/r/blob/v0.10.0/PERFORMANCE.md"' in front
        assert front.count('<g class="program">') == len(programs) + sum("ni_build_s" in p for p in programs)
        assert 'href="https://host/o/r/blob/v0.10.0/docs/releases/RELEASING.md">the steps' in (out / "install.html").read_text()
        assert "status/main" not in front
        out, files = site(status)
        assert "Unreleased." in (out / "status/main/index.html").read_text()
        assert "Unreleased." not in (out / "status/index.html").read_text()
        assert 'href="status/main/index.html"' in (out / "index.html").read_text()

        def broken(path, old, new, part):
            text = (root / path).read_text()
            assert old in text, old
            (root / path).write_text(text.replace(old, new, 1))
            refused(site, part)
            (root / path).write_text(text)

        broken("INSTALL.md", "(#install)", "(#gone)", "names no anchor")
        broken("INSTALL.md", "RELEASING.md", "GONE.md", "names no file")
        broken(FRONT / "front.html", "{{RACE}}", "{{RACES}}", "has no value")
        broken(FRONT / "front.html", "PERFORMANCE.md", "GONE.md", "names no file")
        broken(FRONT / "front.html", 'id="compare"', "", "names no anchor")
        broken(FRONT / "programs.json", '"same_stdout": true', '"same_stdout": false', "compare nothing")
        broken(FRONT / "programs.json", '"java_mib": ', '"java_mib": 9', "outside the chart")
        (root / RELEASES / "0.10.0.md").write_text('# brolgac 0.10.1 "New"\n\n2026-01-02\n')
        refused(site, "names version 0.10.1")
    print("web_page selftest: ok")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("selftest")
    b = commands.add_parser("build")
    b.add_argument("--status", type=Path, required=True, help="the newest release's status.html")
    b.add_argument("--main-status", type=Path, help="target/status/index.html of `main`")
    b.add_argument("--repo", required=True, help="the repository's web address")
    b.add_argument("--out", type=Path, default=REPO / "target" / "site")
    args = parser.parse_args()
    if args.command == "selftest":
        return selftest()
    if args.out.exists():
        sys.exit(f"web_page.py: {args.out} exists; remove it or name another folder with --out")
    try:
        files = build(REPO, args.repo.rstrip("/"), args.status, args.main_status, args.out)
    except SiteError as e:
        sys.exit(f"web_page.py: {e}")
    print(f"{args.out}: {', '.join(files)}")


if __name__ == "__main__":
    main()
