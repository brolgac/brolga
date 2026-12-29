"""Walks every statement of the TLS client's sources and says which changes each one needs.

A site is one change to one place: its text is found from the source, so a list of changes that
lacks one is known to be incomplete. `mutate.py` reads this; it runs nothing.
"""

import pathlib
import re

ROOT = pathlib.Path(__file__).resolve().parents[2]
PACKAGE = "jstdlib/brolga/internal/tls/"

# Each file, and the methods of it that are ours to test; None for every method.
SUBJECTS = {
    **{PACKAGE + name + ".java": None for name in (
        "OpenSsl", "LibraryChoice", "TlsConstants", "TlsContext", "TlsReaper", "TlsRecords",
        "TlsResources", "TlsSession", "TlsSettings", "TlsSocket", "TlsSocketFactory")},
    "jstdlib/javax/net/ssl/SSLSocket.java": None,
    "jstdlib/javax/net/ssl/SSLSocketFactory.java": None,
    "jstdlib/javax/net/SocketFactory.java": ("getDefault", "createSocket"),
    "jstdlib/java/net/InetAddress.java": ("__jrtCreationName",),
    "jstdlib/java/net/Socket.java": ("__jrtTlsCleanup", "__jrtTlsSendNow"),
}

TOKEN = re.compile(
    r"(?P<skip>\s+|//[^\n]*|/\*.*?\*/)"
    r'|(?P<tok>"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|[A-Za-z_$][\w$]*|\d[\w.]*'
    r"|>>>=|<<=|>>=|\.\.\.|&&|\|\||==|!=|<=|>=|\+=|-=|\*=|/=|&=|\|=|\^=|%=|\+\+|--|->|::|<<"
    r"|.)", re.S)


class Token:
    def __init__(self, text, start, end):
        self.text, self.start, self.end = text, start, end


def tokens(source):
    return [Token(m["tok"], m.start(), m.end()) for m in TOKEN.finditer(source) if m["tok"]]


OPEN = {"(": ")", "[": "]", "{": "}"}
ASSIGN = {"=", "+=", "-=", "*=", "/=", "&=", "|=", "^=", "%="}
DEFAULTS = ("return null;", "return false;", "return 0;")


class Site:
    def __init__(self, path, method, kind, start, end, candidates):
        self.path, self.method, self.kind = path, method, kind
        self.start, self.end = start, end
        self.candidates = candidates
        self.name = None
        self.old = None
        self.news = None


class Walker:
    def __init__(self, path, source, methods):
        self.path, self.source, self.methods = path, source, methods
        self.t = tokens(source)
        self.sites = []
        self.statements = []
        self.method = "<class>"
        self.returns = None

    # ---- helpers over tokens ----

    def text(self, i, j):
        """The source of tokens i up to, not including, j."""
        return self.source[self.t[i].start:self.t[j - 1].end] if j > i else ""

    def close(self, i):
        """The index of the bracket that closes the one at i."""
        depth = 0
        for j in range(i, len(self.t)):
            if self.t[j].text in OPEN:
                depth += 1
            elif self.t[j].text in OPEN.values():
                depth -= 1
                if depth == 0:
                    return j
        raise ValueError(f"{self.path}: unbalanced at {self.t[i].start}")

    def top(self, i, j):
        """The token indexes of i..j that are inside no bracket of that range."""
        k = i
        while k < j:
            yield k
            k = self.close(k) + 1 if self.t[k].text in OPEN else k + 1

    def split(self, i, j, separators):
        parts, first = [], i
        for k in self.top(i, j):
            if self.t[k].text in separators:
                parts.append((first, k))
                first = k + 1
        parts.append((first, j))
        return parts

    def add(self, kind, start, end, *candidates):
        if self.methods is None or self.method in self.methods:
            self.sites.append(Site(self.path, self.method, kind, start, end, list(candidates)))

    def span(self, kind, i, j, *candidates):
        self.add(kind, self.t[i].start, self.t[j - 1].end, *candidates)

    def spaced(self, k):
        """A comparison has a space on both sides; the angle brackets of a type have not."""
        return self.source[self.t[k].start - 1].isspace() and self.source[self.t[k].end].isspace()

    # ---- members ----

    def members(self, i, end):
        while i < end:
            k = i
            method_paren = None
            assigned = False
            while k < end and self.t[k].text not in (";", "{"):
                if self.t[k].text == "@" and self.t[k + 1].text != "interface":
                    k += 2
                    if self.t[k].text == "(":
                        k = self.close(k) + 1
                    continue
                if self.t[k].text == "=":
                    assigned = True
                if self.t[k].text == "(":
                    if not assigned and method_paren is None:
                        method_paren = k
                    k = self.close(k) + 1
                    continue
                if self.t[k].text == "[":
                    k = self.close(k) + 1
                    continue
                if self.t[k].text == "{" or (assigned and self.t[k].text == "{"):
                    break
                k += 1
            words = [self.t[x].text for x in range(i, method_paren or k)]
            if self.t[k].text == "{" and assigned:
                k = self.close(k) + 1
                continue
            if self.t[k].text == ";":
                self.method = "<field>"
                self.field(i, k, method_paren)
                i = k + 1
                continue
            last = self.close(k)
            if any(w in ("class", "interface", "record", "enum") for w in words):
                self.members(k + 1, last)
            elif method_paren is not None:
                self.method = self.t[method_paren - 1].text
                # The return type is the token before the name.
                self.returns = self.t[method_paren - 2].text
                for x in range(i, method_paren):
                    if self.t[x].text == "synchronized":
                        self.add("unsynchronized", self.t[x].start, self.t[x + 1].start, "")
                self.block(k + 1, last)
            else:
                self.method = "<static>"
                self.block(k + 1, last)
            i = last + 1

    def field(self, i, semicolon, method_paren):
        if method_paren is not None:
            return  # an abstract method
        self.statements.append((self.path, self.t[i].start, self.t[semicolon].end))
        for k in range(i, semicolon):
            if self.t[k].text == "volatile":
                self.add("not-volatile", self.t[k].start, self.t[k + 1].start, "")
            if self.t[k].text == "=":
                self.expression(k + 1, semicolon, boolean=False)

    # ---- statements ----

    def block(self, i, end):
        while i < end:
            i = self.statement(i, end)

    def statement(self, i, end):
        word = self.t[i].text
        if word == "{":
            last = self.close(i)
            self.block(i + 1, last)
            return last + 1
        if word == ";":
            return i + 1
        self.statements.append((self.path, self.t[i].start, self.t[i].end))
        if word in ("if", "while"):
            last = self.close(i + 1)
            self.condition(i + 2, last)
            after = self.statement(last + 1, end)
            if word == "if" and after < end and self.t[after].text == "else":
                after = self.statement(after + 1, end)
            return after
        if word == "do":
            after = self.statement(i + 1, end)
            last = self.close(after + 1)
            self.condition(after + 2, last)
            return last + 2
        if word == "for":
            last = self.close(i + 1)
            parts = self.split(i + 2, last, {";"})
            if len(parts) == 3:
                self.condition(*parts[1])
            return self.statement(last + 1, end)
        if word == "switch":
            raise ValueError(f"{self.path}: the walker reads no switch statement")
        if word == "try":
            k = i + 1
            if self.t[k].text == "(":
                k = self.close(k) + 1
            k = self.statement(k, end)
            while k < end and self.t[k].text in ("catch", "finally"):
                if self.t[k].text == "catch":
                    k = self.close(k + 1) + 1
                else:
                    k += 1
                k = self.statement(k, end)
            return k
        if word == "synchronized":
            last = self.close(i + 1)
            self.add("unsynchronized", self.t[i].start, self.t[last + 1].start, "")
            return self.statement(last + 1, end)
        semicolon = next(k for k in self.top(i, end) if self.t[k].text == ";")
        self.simple(i, semicolon)
        return semicolon + 1

    def simple(self, i, semicolon):
        word = self.t[i].text
        whole = semicolon + 1
        if word == "throw":
            after = ["return;"] if self.returns == "void" else list(DEFAULTS)
            self.span("no-throw", i, whole, ";", *after)
            self.expression(i + 1, semicolon, boolean=False)
            return
        if word == "return":
            if semicolon > i + 1:
                self.expression(i + 1, semicolon, boolean=self.returns == "boolean")
            returned = self.text(i + 1, semicolon)
            # Where the method cannot fall through, leaving the answer out gives the default one.
            self.span("no-return", i, whole, ";",
                      *[d for d in DEFAULTS if semicolon > i + 1 and d != f"return {returned};"])
            return
        if word in ("break", "continue"):
            self.span("no-" + word, i, whole, ";")
            return
        assign = next((k for k in self.top(i, semicolon) if self.t[k].text in ASSIGN), None)
        names = list(self.top(i, assign if assign is not None else semicolon))
        # `Type name`, `Type[] name`, `Type<A> name`: two words side by side make a declaration.
        declaration = assign is not None and len(names) > 1 and not any(
            self.t[k].text == "." for k in names[-2:]) and self.t[assign - 2].text not in (".",) \
            and re.match(r"[A-Za-z_]|\]|>|\[", self.t[assign - 2].text) is not None \
            and self.t[assign - 1].text != "]"
        # `int count;` declares and does nothing that could be left out.
        bare = assign is None and semicolon - i >= 2 and re.match(r"[A-Za-z_$]", self.t[semicolon - 1].text) \
            and re.match(r"[A-Za-z_$]|\]|>", self.t[semicolon - 2].text)
        if not declaration and not bare:
            candidates = [";"]
            if assign is not None and self.t[assign].text == "=":
                # What a field or a variable held before the first assignment to it.
                head = self.text(i, assign)
                candidates += [f"{head} = {v};" for v in ("null", "0", "false")
                               if self.text(assign + 1, semicolon) != v]
            self.span("removed", i, whole, *candidates)
        if assign is not None:
            self.ignored(i, assign, semicolon, declaration)
            self.expression(assign + 1, semicolon, boolean=False)
        else:
            self.expression(i, semicolon, boolean=False)

    def ignored(self, i, assign, semicolon, declaration):
        """The value a call of the library returned, replaced by what success would look like."""
        value = self.text(assign + 1, semicolon)
        call = re.search(r"\bapi\.\w+\(|invokeExact\(", value)
        if not call:
            return
        head = self.text(i, assign)
        values = {"int": ("1", "0"), "long": ("0L",), "boolean": ("true",),
                  "MemorySegment": ("MemorySegment.NULL",)}.get(
                      self.t[i].text if declaration else "MemorySegment", ())
        if not declaration and head in ("taken", "written"):
            values = ("1",)
        # The call stays, cast and all, since a handle's descriptor is taken from it.
        candidates = [f"var dropped = {value}; {head} = {v};" for v in values]
        if candidates:
            self.span("value-ignored", i, semicolon + 1, *candidates)

    # ---- setting names ----

    def names(self):
        """Each setting name and value the settings are read by, misread."""
        def literal(k, kind, new=None):
            if self.t[k].text.startswith('"'):
                self.span(kind, k, k + 1, new or self.t[k].text[:-1] + 'x"')

        words = [t.text for t in self.t]
        for k, word in enumerate(words):
            before, after = words[k - 1], words[k + 1:k + 2]
            if after != ["("]:
                continue
            last = self.close(k + 1)
            arguments = [first for first, _ in self.split(k + 2, last, {","})]
            if word in ("refuse", "unless") and before != "void":
                self.method = "read"
                literal(arguments[1], "misread")
                if word == "unless":
                    value = words[arguments[2]]
                    literal(arguments[2], "other-value", OTHER[value])
            elif word in ("get", "equals") and words[k - 3:k - 2] != ["("]:
                if words[arguments[0]].startswith('"'):
                    self.method = "versions" if word == "equals" or "protocols" in words[arguments[0]] else "read"
                    literal(arguments[0], "misread")

    # ---- expressions ----

    def condition(self, i, j):
        if self.text(i, j) == "true":
            return
        whole = self.text(i, j)
        self.span("always", i, j, f"({whole}) | true")
        self.span("never", i, j, f"({whole}) & false")
        self.expression(i, j, boolean=True, condition=True)

    def expression(self, i, j, boolean, condition=False):
        """Sites inside an expression. `condition` says the whole already has its two changes."""
        if i >= j:
            return
        parts = self.split(i, j, {","})
        if len(parts) > 1:
            for first, last in parts:
                self.expression(first, last, boolean=False)
            return
        question = next((k for k in self.top(i, j) if self.t[k].text == "?"
                         and self.t[k - 1].text != "<"), None)
        if question is not None:
            colon = next(k for k in self.top(question, j) if self.t[k].text == ":")
            self.condition(i, question)
            self.expression(question + 1, colon, boolean)
            self.expression(colon + 1, j, boolean)
            return
        for operator in ("||", "&&"):
            operands = self.split(i, j, {operator})
            if len(operands) > 1:
                if not condition:
                    self.whole(i, j)
                for first, last in operands:
                    self.condition(first, last)
                return
        top = list(self.top(i, j))
        compares = [k for k in top if self.t[k].text in ("==", "!=", "<=", ">=", "instanceof")
                    or self.t[k].text in ("<", ">") and self.spaced(k)]
        if not condition and (compares or boolean and self.text(i, j) not in ("true", "false")):
            self.whole(i, j)
        for k in compares:
            moved = {"<": "<=", "<=": "<", ">": ">=", ">=": ">"}.get(self.t[k].text)
            if moved:
                self.span("boundary", k, k + 1, moved)
        flags = self.split(i, j, {"|"})
        if len(flags) > 1 and not compares:
            for index, (first, last) in enumerate(flags):
                rest = [self.text(*p) for n, p in enumerate(flags) if n != index]
                self.span("flag-left-out", i, j, " | ".join(rest))
        for k in top:
            word = self.t[k].text
            if word in ("true", "false"):
                self.span("flipped", k, k + 1, "false" if word == "true" else "true")
        self.nested(i, j)

    def whole(self, i, j):
        text = self.text(i, j)
        self.span("always", i, j, f"(({text}) | true)")
        self.span("never", i, j, f"(({text}) & false)")

    def nested(self, i, j):
        k = i
        while k < j:
            word = self.t[k].text
            if word in OPEN:
                last = self.close(k)
                if word == "{" and self.t[k - 1].text == "->":
                    self.block(k + 1, last)
                else:
                    if word == "(" and k >= 3 and self.t[k - 3].text == "Math" \
                            and self.t[k - 1].text in ("min", "max"):
                        for first, end in self.split(k + 1, last, {","}):
                            self.add("one-bound", self.t[k - 3].start, self.t[last].end,
                                     self.text(first, end))
                    self.expression(k + 1, last, boolean=False)
                k = last + 1
            else:
                k += 1


# The other value that a setting of one value could be taken to mean.
OTHER = {'"true"': '"false"', '"false"': '"true"', '""': '"x"'}


def walk(path, source=None):
    if source is None:
        source = (ROOT / path).read_text()
    walker = Walker(path, source, SUBJECTS[path])
    # The bound handles and their wrappers are one line each, and a call to C throws nothing:
    # the calls are tested where they are made. What the file does besides is walked.
    if path.endswith("OpenSsl.java"):
        walker.methods = ("load", "open", "checkVersion", "cipherName", "text")
    first = next(k for k, t in enumerate(walker.t) if t.text in ("class", "interface", "record"))
    brace = next(k for k in range(first, len(walker.t)) if walker.t[k].text == "{")
    walker.members(brace + 1, walker.close(brace))
    if path.endswith("TlsSettings.java"):
        walker.names()
    finish(walker)
    return walker


def finish(walker):
    """Gives each site its name, and the shortest run of whole lines that stands once."""
    source = walker.source
    counts = {}
    for site in walker.sites:
        key = (site.method, site.kind)
        counts[key] = counts.get(key, 0) + 1
        stem = pathlib.Path(site.path).stem
        site.name = f"{stem}.{site.method.strip('<>')} {site.kind} {counts[key]}"
        start = source.rfind("\n", 0, site.start) + 1
        end = source.find("\n", site.end)
        end = len(source) if end < 0 else end
        before = True
        while source.count(source[start:end]) != 1 or not source[start:end].strip():
            if before and start > 0:
                start = source.rfind("\n", 0, start - 1) + 1
            elif end < len(source):
                end = source.find("\n", end + 1)
                end = len(source) if end < 0 else end
            before = not before
        site.old = source[start:end]
        site.news = [source[start:site.start] + new + source[site.end:end]
                     for new in site.candidates]


def all_sites():
    return [site for path in SUBJECTS for site in walk(path).sites]
