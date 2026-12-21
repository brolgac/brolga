#!/usr/bin/env python3
"""Generates regex cases for RegexBattery: `flags TAB pattern TAB input` per line.

Three sources, all deterministic for a given seed:
  grammar   patterns built from a grammar that covers java.util.regex syntax
  mutated   grammar patterns with one random edit, mostly to reach syntax errors
  curated   hand-picked edge cases

Usage: gen_cases.py [--seed N] [--grammar N] [--mutated N] > cases.tsv
"""
import argparse
import random

FLAGS = {"UNIX_LINES": 1, "CASE_INSENSITIVE": 2, "COMMENTS": 4, "MULTILINE": 8, "LITERAL": 16,
         "DOTALL": 32, "UNICODE_CASE": 64, "CANON_EQ": 128, "UNICODE_CHARACTER_CLASS": 256}

LITERALS = list("abcABC019_ -") + ["é", "É", "ß", "σ", "ς", "Σ", "İ", "ı", "K", "ǅ", "\n", "\r", "\t",
                                   "\u0085", " ", "😀", "\ud83d", "\ude00", "é", "中", "٣"]
INPUT_ATOMS = LITERALS + ["aa", "ab", "abc", "aB", " ", "\r\n", "a\n", "foo", "bar", "1a", "__"]

SIMPLE_ESCAPES = ["\\d", "\\D", "\\w", "\\W", "\\s", "\\S", "\\h", "\\H", "\\v", "\\V", "\\R", "\\X",
                  "\\t", "\\n", "\\r", "\\f", "\\a", "\\e", "\\\\", "\\.", "\\-", "\\[", "\\]", "\\(",
                  "\\$", "\\^", "\\*", "\\{", "\\}", "\\ ", "\\x41", "\\x61", "\\u0061", "\\u00e9",
                  "\\x{1F600}", "\\x{61}", "\\0101", "\\0141", "\\07", "\\cA", "\\cJ", "\\N{LATIN SMALL LETTER A}"]
ANCHORS = ["^", "$", "\\b", "\\B", "\\A", "\\z", "\\Z", "\\G", "\\b{g}"]
PROPS = ["L", "Lu", "Ll", "Lt", "N", "Nd", "P", "Z", "Zs", "S", "C", "Cc", "M", "IsL", "IsLu",
         "Alpha", "Digit", "Alnum", "Upper", "Lower", "Punct", "Space", "Blank", "Cntrl", "XDigit",
         "Graph", "Print", "ASCII", "IsAlphabetic", "IsLetter", "IsUppercase", "IsLowercase",
         "IsWhite_Space", "IsDigit", "IsPunctuation", "IsIdeographic", "IsEmoji", "IsHex_Digit",
         "javaLowerCase", "javaUpperCase", "javaWhitespace", "javaLetter", "javaDigit",
         "javaLetterOrDigit", "javaJavaIdentifierStart", "javaMirrored", "javaSpaceChar",
         "IsLatin", "IsGreek", "IsHan", "script=Latin", "sc=Greek", "InGreek", "InBasicLatin",
         "block=BasicLatin", "blk=Latin-1Supplement", "general_category=Lu", "gc=Ll", "IsCommon",
         "InCombiningDiacriticalMarks", "IsArabic", "LC", "L1", "all", "IsAssigned", "Bogus", "IsBogus",
         "InBogus", "javaBogus", ""]
INLINE_FLAGS = ["i", "s", "m", "x", "u", "d", "U", "im", "is", "iu", "-i", "i-s", "sm", "xi", "c", "z", ""]


class Gen:
    def __init__(self, rng):
        self.rng = rng
        self.groups = 0
        self.named = False

    def pick(self, xs):
        return self.rng.choice(xs)

    def prop(self):
        p = self.pick(PROPS)
        letter = self.pick(["p", "p", "P"])
        if len(p) == 1 and self.rng.random() < 0.5:
            return "\\" + letter + p
        caret = "^" if self.rng.random() < 0.05 else ""
        return "\\" + letter + "{" + caret + p + "}"

    def class_item(self, depth):
        r = self.rng.random()
        if r < 0.35:
            return self.pick(list("abcABC019_ -^]&") + ["é", "σ", "😀", "\\]", "\\^", "\\-", "\\\\"])
        if r < 0.55:
            a, b = self.pick([("a", "c"), ("A", "Z"), ("0", "9"), ("a", "z"), ("c", "a"), ("\\x41", "\\x5a"),
                              ("à", "ÿ"), ("\\u0391", "\\u03c9"), ("😀", "😏"), ("a", "\\d"), ("-", "a"),
                              ("\\Q", "\\E")])
            return a + "-" + b
        if r < 0.72:
            return self.pick(["\\d", "\\D", "\\w", "\\W", "\\s", "\\S", "\\h", "\\v", "\\t", "\\n", "\\b",
                              "\\x41", "\\u0061", "\\0101", "\\cA", "\\R", "\\Qa-c\\E", "\\N{DIGIT ONE}"])
        if r < 0.82:
            return self.prop()
        if r < 0.92 and depth < 2:
            return self.char_class(depth + 1)
        return "&&" + (self.char_class(depth + 1) if depth < 2 and self.rng.random() < 0.6 else self.pick(["a-c", "[^b]", "\\w", "", "&&a", "\\p{L}"]))

    def char_class(self, depth=0):
        neg = "^" if self.rng.random() < 0.25 else ""
        first = self.pick(["", "", "", "]", "-", "^"]) if self.rng.random() < 0.15 else ""
        items = "".join(self.class_item(depth) for _ in range(self.rng.randint(0 if depth else 1, 3)))
        close = "" if self.rng.random() < 0.02 else "]"
        return "[" + neg + first + items + close

    def atom(self, depth):
        r = self.rng.random()
        if r < 0.30:
            return self.pick(LITERALS)
        if r < 0.36:
            return "."
        if r < 0.46:
            return self.pick(SIMPLE_ESCAPES)
        if r < 0.52:
            return self.prop()
        if r < 0.62:
            return self.char_class()
        if r < 0.69:
            return self.pick(ANCHORS)
        if r < 0.74 and (self.groups or self.named):
            if self.named and self.rng.random() < 0.4:
                return "\\k<" + self.pick(["n", "n", "x", ""]) + ">"
            return "\\" + str(self.rng.randint(1, max(1, self.groups + 1))) + self.pick(["", "", "0", "1"])
        if r < 0.77:
            return "\\Q" + self.pick(["a.c", "*", "\\", "[a]", "", "a\\Eb"]) + self.pick(["\\E", "\\E", ""])
        if depth >= 3:
            return self.pick(LITERALS)
        body = self.alt(depth + 1)
        k = self.rng.random()
        if k < 0.38:
            self.groups += 1
            return "(" + body + ")"
        if k < 0.50:
            return "(?:" + body + ")"
        if k < 0.58:
            if not self.named:
                self.named = True
                self.groups += 1
                return "(?<n>" + body + ")"
            self.groups += 1
            return "(?<" + self.pick(["m", "n", "N1", "1n", "n_", ""]) + ">" + body + ")"
        if k < 0.66:
            return "(?=" + body + ")"
        if k < 0.72:
            return "(?!" + body + ")"
        if k < 0.80:
            return "(?<=" + body + ")"
        if k < 0.86:
            return "(?<!" + body + ")"
        if k < 0.91:
            return "(?>" + body + ")"
        if k < 0.96:
            return "(?" + self.pick(INLINE_FLAGS) + ":" + body + ")"
        return "(?" + self.pick(INLINE_FLAGS) + ")" + body

    def quantified(self, depth):
        a = self.atom(depth)
        r = self.rng.random()
        if r < 0.55:
            return a
        if self.rng.random() < 0.06:
            q = self.pick(["{2,1}", "{,2}", "{", "{1", "{1,", "{a}", "{ 1}", "{1 }", "{99999999999}"])
        else:
            q = self.pick(["*", "*", "+", "+", "?", "?", "{2}", "{1,}", "{0,2}", "{1,3}", "{0}", "{0,0}",
                           "{0,1}", "{3,}"])
        mode = self.pick(["", "", "", "?", "+"])
        extra = self.pick(["*", "+", "?"]) if self.rng.random() < 0.03 else ""
        return a + q + mode + extra

    def seq(self, depth):
        n = self.rng.choice([0, 1, 1, 2, 2, 3, 4])
        return "".join(self.quantified(depth) for _ in range(n))

    def alt(self, depth):
        n = self.rng.choice([1, 1, 1, 2, 3])
        return "|".join(self.seq(depth) for _ in range(n))

    def pattern(self):
        self.groups = 0
        self.named = False
        p = self.alt(0)
        if self.rng.random() < 0.08:
            p = "(?" + self.pick(INLINE_FLAGS) + ")" + p
        if self.rng.random() < 0.04:
            p = p + self.pick([" # c\n", "#x", " a b ", "\n"])
        return p

    def flags(self):
        r = self.rng.random()
        if r < 0.55:
            return 0
        f = 0
        for name in self.rng.sample(sorted(FLAGS), self.rng.randint(1, 3)):
            if name == "CANON_EQ" and self.rng.random() < 0.7:
                continue
            f |= FLAGS[name]
        return f

    def input(self):
        return "".join(self.pick(INPUT_ATOMS) for _ in range(self.rng.randint(0, 6)))

    def mutate(self, p):
        if not p:
            return self.pick(list("*+?{()[|\\"))
        i = self.rng.randrange(len(p) + 1)
        r = self.rng.random()
        ins = self.pick(list("()[]{}*+?|\\^$.-&<>=!:#,") + ["(?", "\\p", "\\k", "\\x", "\\u", "\\c", "\\0", "{,", "[[", "&&"])
        if r < 0.4:
            return p[:i] + ins + p[i:]
        if r < 0.7 and i < len(p):
            return p[:i] + p[i + 1:]
        if r < 0.85:
            return p[:i]
        j = self.rng.randrange(len(p) + 1)
        return p[:min(i, j)] + p[max(i, j):]


CURATED_PATTERNS = r"""
(a*)*
(a*)+
(a|){2}
(a|b)*?c
(a+)+b
(?:a|ab)(?:c|bcd)(?:d*)
(a)|(b)
((a)|(b))+
(a)?\1
(?<n>a)\k<n>
(a)\10
\1(a)
(a)(b)(c)(d)(e)(f)(g)(h)(i)(j)\10
(a)(b)(c)(d)(e)(f)(g)(h)(i)(j)\11
(?i)straße
(?iu)straße
(?i)[à-ÿ]
(?i)K
(?iu)K
(?iu)[k]
(?i)σ
(?iu)ς
(?iu)İ
(?i)\x{130}
(?i)[^a]
(?i)(a)\1
(?x) a b # c
(?x)[ a b ]
(?x)a\ b
(?x)a{1, 2}
a{1,2}{3}
a**
a*+
a++a
a?+a
(?>a*)a
(?>a|ab)c
(?=a)a
(?!a).
(?<=a)b
(?<!a)b
(?<=a*)b
(?<=a+)b
(?<=a{1,3})b
(?<=a|bc)d
(?<=(a))b\1
(?<=\b)a
(?=(a))\1
(?!(a))b\1
^$
(?m)^$
(?m)^a$
(?d)(?m)^a$
(?s).
.
\R
\R\n
\X
\X+
\b{g}
\G
\Ga
\Aa\z
a\Z
a$
a\z
\ba\b
\Ba\B
(?U)\w+
(?U)\b
(?U)\d
\p{L}+
\p{IsLatin}+
\p{InGreek}
\p{javaLowerCase}
\p{Lu}\p{Ll}
\P{L}
\p{^L}
[\p{L}&&[^\p{Lu}]]
[a-z&&[^aeiou]]
[a-z&&b-d&&c]
[a&&]
[&&a]
[a&&&&b]
[^a&&b]
[[a-c][^b]]
[]a]
[^]a]
[a-]
[-a]
[a-\d]
[\d-a]
[a\-z]
[\Qa-c\E]
[\q]
[a
[]
[^]
[z-a]
[\x{1F600}-\x{1F64F}]
[😀-😏]
\ud83d
\ude00
😀
[😀]
.\ude00
\x{110000}
\x{}
\x4
\u00
\0
\08
\0377
\0400
\c
\N{BOGUS}
\N{LATIN SMALL LETTER A}
\p{Bogus}
\p
\pL
\p{L
\k<
\k<n>
(?<n>a)(?<n>b)
(?<1>a)
(?<>a)
(?<n
(?
(?:
(?i
(?z)a
(?i-)a
(?-)a
(
)
a)
(a
*
+a
?
{1}
a{
a{1
a{1,
a{,1}
a{2,1}
a{2147483648}
a{2147483647}
|
a|
|a
a||b
()
(|)
\
a\
\q
\y
\i
\j
\E
\Qa
\Q\E
\Qa\E*
\Q\Qa\E\E
x*
x*?
(x*)(x*)
(x+x+)+y
(a|ab|abc)*d
(a*)(b*)(c*)
(?:(a)|b)*
(?:(a)|(b))*
((a)|b)*?c
(a)*\1
(a*)*\1
(?:a(?=b)|b)*
a(?=b)b
(?<=^|,)[^,]*
(?<=\G..)
\d+(?:\.\d+)?
[+-]?\d+
^[A-Za-z0-9+/]*={0,2}$
^/api/(\w+)/(\d+)$
(\w+)@(\w+)\.(\w+)
^\s+|\s+$
\s*,\s*
(?<n>\d{4})-(?<m>\d{2})
\$\{(\w+)\}
"([^"\\]|\\.)*"
<([a-z]+)>.*?</\1>
(?s)/\*.*?\*/
(?i)content-type:\s*(.*)
é
é
(?iu)é
.{3}
^.{0,3}$
(?:){3}
(?:a{0}){3}
(a{0,1}){2}
(a?){2,3}
(a??)(a*)
(a+?)(a*)
(a*?)(a*?)
(.*)(\d+)
(.*?)(\d+)
(.*+)(\d+)
""".strip("\n").split("\n")

CURATED_INPUTS = ["", "a", "aa", "aaa", "ab", "abc", "abcd", "b", "ba", "A", "aA", "AB", "abab", "aab",
                  "aaaaaaaaaaaaaaaa", "aaaaaaaaaaaaaaab", "strasse", "STRASSE", "straße", "k", "K",
                  "K", "σ", "ς", "Σ", "i", "I", "İ", "ı", "\n", "a\n", "a\r\n", "\r\n", "a\nb",
                  "a\rb", "a\u0085b", "a b", "\n\n", "a b", " a ", "a,b,,c", ",a,", "é", "É",
                  "é", "é́a", "😀", "😀a😀", "\ud83d", "\ude00", "\ude00\ud83d", "中文",
                  "αβγ", "Ωmega", "12", "1.5", "+12", "-", "a1_", "2024-06", "/api/item/42",
                  "x@y.z", "\"a\\\"b\"", "<b>x</b>", "/* a */ b /* c */", "Content-Type: text/html",
                  "${name}", "abc=", "QUJD", "aaaaaaaaaaa", "xxxxxxxxxxxx", "abcabcabcd", "ac", "bc",
                  "abcbcd", "d", "bd", "abd", "aabbcc", "\t", "\u000b", " ", " ", "٣", "Ⅷ"]


def enc(s):
    out = []
    for ch in s:
        o = ord(ch)
        if ch == "\\":
            out.append("\\\\")
        elif ch == "\t":
            out.append("\\t")
        elif ch == "\n":
            out.append("\\n")
        elif ch == "\r":
            out.append("\\r")
        elif 0x20 <= o < 0x7f:
            out.append(ch)
        elif o > 0xffff:
            o -= 0x10000
            out.append("\\u%04x\\u%04x" % (0xd800 + (o >> 10), 0xdc00 + (o & 0x3ff)))
        else:
            out.append("\\u%04x" % o)
    return "".join(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--seed", type=int, default=1)
    ap.add_argument("--grammar", type=int, default=20000)
    ap.add_argument("--mutated", type=int, default=10000)
    args = ap.parse_args()
    rng = random.Random(args.seed)
    g = Gen(rng)
    lines = []
    for p in CURATED_PATTERNS:
        py = p
        for inp in rng.sample(CURATED_INPUTS, 12) + ["", "a", "ab", "aab"]:
            lines.append((0, py, inp))
        for f in (2, 2 | 64, 8, 32, 4, 1 | 8, 256, 16, 128):
            lines.append((f, py, rng.choice(CURATED_INPUTS)))
    for _ in range(args.grammar):
        p = g.pattern()
        f = g.flags()
        for _ in range(2):
            lines.append((f, p, g.input()))
    for _ in range(args.mutated):
        lines.append((g.flags(), g.mutate(g.pattern()), g.input()))
    seen = set()
    for f, p, i in lines:
        key = (f, p, i)
        if key in seen:
            continue
        seen.add(key)
        print("%d\t%s\t%s" % (f, enc(p), enc(i)))


if __name__ == "__main__":
    main()
