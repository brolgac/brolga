"""What the table generators share: writing their outputs, and checking the committed copies.

A generator gives a function that returns every file it writes, as a map from path to bytes.
"""

import argparse
import gzip
import sys
import tomllib
from functools import lru_cache
from pathlib import Path

import upstream

ROOT = Path(__file__).resolve().parent.parent
DEPARTURES = ROOT / "scripts" / "data" / "jdk_departures.toml"


@lru_cache(maxsize=None)
def departures():
    return tomllib.loads(DEPARTURES.read_text(encoding="utf-8"))


def contents(path, data):
    """What two copies of an output are compared by: a gzip file by what it unpacks to, so that a
    different zlib cannot fail a check."""
    return gzip.decompress(data) if path.suffix == ".gz" else data


def check(generate, what, releases=upstream.ARCHIVES):
    """Returns (passed, skipped, message) for the committed files against what `generate` makes of
    the cached `releases`."""
    missing = upstream.absent(releases)
    if missing:
        return True, True, missing
    stale = [str(path.relative_to(ROOT)) for path, data in generate().items()
             if not path.is_file() or contents(path, path.read_bytes()) != contents(path, data)]
    if stale:
        return False, False, f"stale: {', '.join(stale)}; run {what[0]}"
    return True, False, f"{what[1]} up to date"


def main(doc, generate, what, releases=upstream.ARCHIVES):
    parser = argparse.ArgumentParser(description=doc, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    if args.check:
        passed, skipped, message = check(generate, what, releases)
        print(f"SKIP: {message}" if skipped else message)
        return 0 if passed else 1
    for path, data in generate().items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
        print(f"wrote {path.relative_to(ROOT)}: {len(data)} bytes")
    return 0


def literal(text):
    """Java string literal text, with every character above ASCII as a Unicode escape. javac reads
    those escapes before it splits tokens, so a quote and a backslash get escapes of their own."""
    out = []
    for char in text:
        assert 0x20 <= ord(char) <= 0xFFFF, repr(text)
        if char in '"\\':
            out.append("\\" + char)
        else:
            out.append(char if ord(char) <= 0x7E else f"\\u{ord(char):04x}")
    return "".join(out)


def quoted(text):
    return f'"{literal(text)}"'
