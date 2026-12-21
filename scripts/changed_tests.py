"""Which differential tests a change adds, edits or feeds a fixture to.

The tests are those of the `differential` test binary, found by following its `mod` declarations. A
fixture's tests are the ones that name it in a string literal, their own or one in a helper or const
they refer to, in their module, a parent module or `common.rs`. `fixture_tests` says which spellings
count. A test is edited when a changed line falls inside it, or inside a helper or const of its own
module that it refers to. A changed helper in `common.rs` selects nothing, since most tests reach most
of it.
"""

import dataclasses
import re
import sys

TESTS = "crates/brolgac/tests/"
MODULES = TESTS + "differential/"
ROOT = TESTS + "differential.rs"
FIXTURES = "tests/fixtures/"
SHARED = "common"

# Comments and literals, which hold braces and names that are not code.
TOKEN = re.compile(r'''
    (?P<comment> //[^\n]* | /\*.*?\*/ )
  | b?r(?P<hashes>\#*)" (?P<raw>.*?) "(?P=hashes)
  | b?" (?P<string> (?:\\.|[^"\\])* ) "
  | (?P<char> b?'(?:\\u\{[0-9a-fA-F_]+\}|\\x[0-9a-fA-F]{2}|\\.|[^'\\\n])' )
''', re.S | re.X)
BLOCK_ITEM = re.compile(r"\b(?:fn|impl|mod|struct|enum|trait|union|macro_rules|extern)\b")
NAMED = re.compile(r"\b(?:fn|const|static|struct|enum|trait|mod|type|union|macro_rules!)\s+(?:mut\s+)?([A-Za-z_]\w*)")
IMPL = re.compile(r"\bimpl\b.*?\b([A-Z]\w*)\s*(?:<[^{]*)?$", re.S)
WORD = re.compile(r"\b[A-Za-z_]\w*\b")
CAPTURE = re.compile(r"\{([A-Za-z_]\w*)")
TEST = re.compile(r"#\[\s*test\s*\]")
MOD = re.compile(r'^(?:#\[path\s*=\s*"([^"]+)"\]\s*)?(?:pub(?:\([^)]*\))?\s+)?mod\s+(\w+)\s*;', re.M)
MOD_DECLARATION = re.compile(r"\bmod\s+\w+\s*;")


@dataclasses.dataclass
class Item:
    """A top-level item of a module, with its doc comment and attributes."""

    name: str | None
    first: int
    last: int
    test: bool
    words: set[str]
    strings: set[str]


def items(source):
    """The top-level items of a Rust source file."""
    strings = []

    def blank(match):
        for group in ("raw", "string"):
            if match[group] is not None:
                strings.append((match.start(), match[group]))
        return re.sub(r"[^\n]", " ", match[0])

    code = TOKEN.sub(blank, source)
    found = []
    depth, start, head, end = 0, 0, None, 0
    for match in re.finditer(r"[{}()\[\];]", code):
        char, at = match[0], match.start()
        if char == "{" and depth == 0 and head is None:
            head = code[start:at]
        depth += 1 if char in "{([" else -1 if char in "})]" else 0
        block = char == "}" and head is not None and BLOCK_ITEM.search(head)
        if depth != 0 or not (char == ";" or block):
            continue
        end = at + 1
        text = code[start:end]
        declared = text[:text.index("{")] if "{" in text else text
        # A `mod` declaration is wiring, so a change to it is no change to a helper.
        name = None if MOD_DECLARATION.search(declared) else NAMED.search(declared) or IMPL.search(declared)
        inside = {value for where, value in strings if start <= where < end}
        words = set(WORD.findall(text)).union(*(CAPTURE.findall(value) for value in inside))
        leading = len(source[start:]) - len(source[start:].lstrip())
        found.append(Item(name[1] if name else None, source.count("\n", 0, start + leading) + 1,
                          source.count("\n", 0, at) + 1, bool(TEST.search(declared)), words, inside))
        start, head = end, None
    assert depth == 0, "unbalanced brackets: the source holds a form this reader does not know"
    return found


def module_files(repo):
    """(path in the repository, module path) for every source file of the test binary."""
    # A crate root, a `mod.rs` and a file loaded by `#[path]` look for their modules beside themselves.
    todo = [(repo / ROOT, (), True)]
    while todo:
        file, module, beside = todo.pop()
        yield file.relative_to(repo).as_posix(), module
        for path, name in MOD.findall(file.read_text()):
            folder = file.parent if beside else file.parent / file.stem
            if path:
                todo.append((file.parent / path, (*module, name), True))
            elif (folder / f"{name}.rs").is_file():
                todo.append((folder / f"{name}.rs", (*module, name), False))
            else:
                todo.append((folder / name / "mod.rs", (*module, name), True))


class Suite:
    """The differential tests of one checkout."""

    def __init__(self, repo):
        self.files = dict(sorted(module_files(repo)))
        # Module path, such as ("runtime", "tasks"), to its items.
        self.modules = {module: items((repo / path).read_text()) for path, module in self.files.items()}

    def tests(self):
        """(module path, item) for every test."""
        return [(module, item) for module, found in self.modules.items() for item in found if item.test]

    def reached(self, module, test):
        """`test` and every helper and const it refers to, as (module path, item)."""
        scopes = [module[:n] for n in range(len(module), 0, -1)] + [(SHARED,)]
        seen, todo = [(module, test)], [(module, test)]
        ids = {id(test)}
        while todo:
            here, item = todo.pop()
            visible = [here] + [scope for scope in scopes if scope != here]
            for word in item.words:
                for scope in visible:
                    matches = [other for other in self.modules.get(scope, ()) if other.name == word and not other.test]
                    for other in matches:
                        if id(other) not in ids:
                            ids.add(id(other))
                            seen.append((scope, other))
                            todo.append((scope, other))
                    if matches:
                        break
        return seen


def test_name(module, item):
    """The name libtest gives the test."""
    return "::".join((*module, item.name))


def fixture_tests(rel, literals):
    """The tests whose literals name the fixture at `tests/fixtures/<rel>`. `literals` maps each
    test's name to the strings it reaches.

    A file directly under the fixtures or one folder down is named by its stem, file name or path.
    A file deeper down belongs to a program folder, named by its top folder together with the next
    one. A next folder that starts lower-case, such as `lib` or `src`, is a part of its top folder,
    so the top folder's name alone is enough when nothing names both."""
    parts = rel.split("/")

    def naming(*wanted):
        return sorted(name for name, strings in literals.items() if all(strings & group for group in wanted))

    if len(parts) <= 2:
        file = parts[-1]
        stem = file.rsplit(".", 1)[0]
        return naming({rel, FIXTURES + rel, file, stem, rel.rsplit(".", 1)[0]})
    top, second = parts[0], parts[1]
    both = naming({top, f"{top}/{second}"}, {second, f"{top}/{second}"})
    if both or second[:1].isupper():
        return both
    return naming({top})


def overlaps(item, ranges):
    """Whether a changed range touches the item. A range of lines is (first, last); (n + 1, n) is a
    removal between lines n and n + 1, which touches an item only from inside."""
    return any(first <= item.last and last >= item.first if first <= last
               else item.first <= last and first <= item.last
               for first, last in ranges)


def select(paths, ranges, repo):
    """(test names, report lines) for a change to `paths`. `ranges` maps a changed module to its
    changed line ranges; a module absent from it counts as changed throughout."""
    modules = [p for p in paths if p.startswith(MODULES) and p.endswith(".rs") and (repo / p).is_file()]
    # A generator script among the fixtures is no fixture, because no test reads it.
    fixtures = [p for p in paths if p.startswith(FIXTURES) and not p.endswith(".py") and (repo / p).is_file()]
    if not modules and not fixtures:
        return [], []
    suite = Suite(repo)
    reached = {test_name(module, test): suite.reached(module, test) for module, test in suite.tests()}
    chosen, notes = set(), []

    for path in modules:
        module = suite.files.get(path)
        if module is None:
            notes.append(f"no `mod` declaration reaches {path}")
            continue
        changed = ranges.get(path, [(1, sys.maxsize)])
        for item in suite.modules[module]:
            if not overlaps(item, changed):
                continue
            users = [] if module == (SHARED,) and not item.test else [
                name for name, found in reached.items() if any(other is item for _, other in found)]
            chosen.update(users)
            if not users and item.name:
                notes.append(f"no test selected for the change to `{item.name}` in {path}")

    literals = {name: set().union(*(item.strings for _, item in found)) for name, found in reached.items()}
    for path in fixtures:
        named = fixture_tests(path.removeprefix(FIXTURES), literals)
        chosen.update(named)
        if not named:
            notes.append(f"no differential test names {path}")
    return sorted(chosen), notes
