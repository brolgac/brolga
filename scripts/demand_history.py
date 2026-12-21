"""The committed history of `just demand-coverage` and the text derived from it.

tests/status/demand-coverage-history.tsv holds one row per measured commit, in the order the
runs were made, so the last row is the current one. A row's note says what moved its figures
other than the library, and is left out when empty. The demand line on the release status page
and the history table of tests/status/demand-coverage.md are rendered from it. check() holds
the report history to the committed history.
"""

import os
import pathlib
import re
from typing import NamedTuple

REPO = pathlib.Path(__file__).resolve().parent.parent
HISTORY = REPO / "tests" / "status" / "demand-coverage-history.tsv"
REPORT = REPO / "tests" / "status" / "demand-coverage.md"
DIFFERENCES = REPO / "docs" / "jdk-differences.md"

SCOPES = ("all", "planned", "release")
SCOPE_TITLES = {"all": "All `java.*`", "planned": "Without Not Planned", "release": "0.1 scope"}
MEASURES = ("sites", "classes", "members")
FIGURES = tuple((measure, scope) for measure in MEASURES for scope in SCOPES)
COLUMNS = ("date", "commit", "libraries", "complete_libraries", *(f"{m}_{s}" for m, s in FIGURES), "note")
SHOWN_ROWS = 10
HISTORY_HEADING = "## History\n"
DEMAND_PREFIX = "- Library demand"


class Share(NamedTuple):
    have: int
    total: int

    def tenths(self):
        """Percent in tenths, rounded down so a gap never prints as 100.0%."""
        return 1000 * self.have // self.total

    def percent(self):
        return f"{self.tenths() // 10}.{self.tenths() % 10}%"


class Row(NamedTuple):
    date: str
    commit: str
    libraries: int
    complete_libraries: int
    """Libraries with every class complete in 0.1 scope."""
    figures: dict
    """{(measure, scope): Share}"""
    note: str = ""

    def line(self):
        shares = (f"{self.figures[f].have}/{self.figures[f].total}" for f in FIGURES)
        cells = (self.date, self.commit, str(self.libraries), str(self.complete_libraries), *shares)
        return "\t".join((*cells, self.note) if self.note else cells)


def note(text):
    """A note that fits one cell of the history file and of the report's table."""
    if any(c in text for c in "\t\n\r|"):
        raise ValueError(f"a note holds no tab, line break or `|`: {text!r}")
    return text


def parse_row(line):
    cells = line.split("\t")
    if len(cells) == len(COLUMNS) - 1:
        cells.append("")
    if len(cells) != len(COLUMNS):
        raise ValueError(f"{len(cells)} columns, not {len(COLUMNS)}")
    date, commit, libraries, complete, *shares, remark = cells
    if not re.fullmatch(r"\d{4}-\d\d-\d\d", date) or not re.fullmatch(r"[0-9a-f]{12}", commit):
        raise ValueError(f"bad date or commit: {date} {commit}")
    figures = {}
    for figure, cell in zip(FIGURES, shares):
        share = Share(*map(int, cell.split("/")))
        if not 0 <= share.have <= share.total or not share.total:
            raise ValueError(f"bad share {cell}")
        figures[figure] = share
    return Row(date, commit, int(libraries), int(complete), figures, note(remark))


def read():
    if not HISTORY.exists():
        return []
    header, *lines = HISTORY.read_text().splitlines()
    if header.split("\t") != list(COLUMNS):
        raise ValueError(f"{HISTORY.name}: the header is not {COLUMNS}")
    rows = [parse_row(line) for line in lines]
    if len({r.commit for r in rows}) != len(rows):
        raise ValueError(f"{HISTORY.name}: a commit has two rows")
    return rows


def with_row(rows, row):
    """The history after a run: the commit's earlier row, if any, is replaced. Its note stays
    unless the run gives one."""
    earlier = [r for r in rows if r.commit == row.commit]
    if earlier and not row.note:
        row = row._replace(note=earlier[0].note)
    return [r for r in rows if r.commit != row.commit] + [row]


def render(rows):
    return "".join(line + "\n" for line in ("\t".join(COLUMNS), *(r.line() for r in rows)))


def history_section(rows):
    """The last rows, newest first, each figure with its change from the row before it."""
    def cell(index, figure):
        share = rows[index].figures[figure]
        if index == 0:
            return share.percent()
        change = share.tenths() - rows[index - 1].figures[figure].tenths()
        sign = "-" if change < 0 else "+"
        return f"{share.percent()} ({sign}{abs(change) // 10}.{abs(change) % 10})"

    def complete(index):
        row = rows[index]
        change = "" if index == 0 else f" ({row.complete_libraries - rows[index - 1].complete_libraries:+d})"
        return f"{row.complete_libraries} of {row.libraries}{change}"

    header = ["Date", "Commit", *(f"{m.title()}, {SCOPE_TITLES[s]}" for m, s in FIGURES), "Complete libraries", "Note"]
    lines = ["| " + " | ".join(header) + " |", "|" + " --- |" * len(header)]
    for index in range(len(rows) - 1, max(len(rows) - SHOWN_ROWS, 0) - 1, -1):
        row = rows[index]
        cells = [row.date, f"`{row.commit}`", *(cell(index, f) for f in FIGURES), complete(index), row.note]
        lines.append("| " + " | ".join(cells) + " |")
    return (HISTORY_HEADING + "\n"
            f"The last {SHOWN_ROWS} measurements, newest first, with the change in percentage points from the "
            "one before. The date is the measured commit's, and complete libraries are counted in 0.1 scope.\n\n" + "\n".join(lines) + "\n")


def summary_line(rows):
    row = rows[-1]
    sites, classes = row.figures["sites", "release"], row.figures["classes", "release"]
    report_link = pathlib.Path(os.path.relpath(REPORT, DIFFERENCES.parent)).as_posix()
    return (f"{DEMAND_PREFIX}: in {row.libraries} popular libraries, {sites.percent()} of the `java.*` calls and "
            f"field accesses in 0.1 scope resolve, and {classes.percent()} of classes miss nothing in that scope. "
            "The scope leaves out [library areas that are planned for later or not planned](#library-areas-left-out) "
            f"([report]({report_link})).")


def check():
    """Problems in the committed files that show without the jars or a build."""
    try:
        rows = read()
    except ValueError as e:
        return [str(e)]
    if not rows:
        return [f"{HISTORY.name} has no rows"]
    problems = []
    if history_section(rows) not in REPORT.read_text():
        problems.append(f"{REPORT.name}'s history table does not match {HISTORY.name}")
    return problems
