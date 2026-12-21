#!/usr/bin/env python3
"""Settles the two points of the zone table's rule-set layout that the Serialized Form page leaves open.

The page's serial data for ZoneRules.writeReplace writes each transition count once, then loops
over the transitions and then over the offsets, without saying how many offsets there are. It
writes each last rule with `rule.writeExternal(out)`, while ZoneOffsetTransitionRule's own serial
data starts with the type byte 3, so whether a rule inside ZoneRules carries that byte is open.

This parses every rule set in crates/brolga-rt/data/tzdb.bin.gz under each reading and counts the
sets that read to exactly their end. It also checks that neighbouring offsets always differ and
that transitions are sorted, which building rules through the public ZoneRules.of needs.

On tzdata 2026f: only "offsets = transitions + 1, no type byte" reads all 349 sets. 111 sets
have last rules and fail when each rule is given a type byte. No neighbouring offsets are equal,
and every transition list is sorted.

Run: python3 tests/probes/ZoneTableLayout.py
"""

import gzip
import struct
from pathlib import Path

TABLE = Path(__file__).resolve().parent.parent.parent / "crates" / "brolga-rt" / "data" / "tzdb.bin.gz"


class Bytes:
    def __init__(self, data):
        self.data, self.at = data, 0

    def u8(self):
        self.at += 1
        return self.data[self.at - 1]

    def i32(self):
        self.at += 4
        return struct.unpack(">i", self.data[self.at - 4:self.at])[0]

    def epoch(self):
        first = self.u8()
        if first == 255:
            self.at += 8
            return struct.unpack(">q", self.data[self.at - 8:self.at])[0]
        return ((first << 16) | (self.u8() << 8) | self.u8()) * 900 - 4575744000

    def offset(self):
        quarters = struct.unpack(">b", bytes([self.u8()]))[0]
        return self.i32() if quarters == 127 else quarters * 900


def rule_sets():
    data = gzip.decompress(TABLE.read_bytes())
    b = Bytes(data)
    b.at = 1 + data[0]
    count = struct.unpack(">H", data[b.at:b.at + 2])[0]
    b.at += 2
    sets = []
    for _ in range(count):
        length = b.i32()
        sets.append(data[b.at:b.at + length])
        b.at += length
    return sets


def parse(data, extra_offsets, type_byte):
    """The arrays of one rule set, or None when this reading does not end exactly at its end."""
    b = Bytes(data)
    arrays = []
    try:
        for _ in range(2):
            n = b.i32()
            transitions = [b.epoch() for _ in range(n)]
            arrays.append((transitions, [b.offset() for _ in range(n + extra_offsets)]))
        for _ in range(b.u8()):
            if type_byte and b.u8() != 3:
                return None
            packed = b.i32() & 0xFFFFFFFF
            for present in ((packed >> 14) & 31 == 31, (packed >> 4) & 255 == 255,
                            (packed >> 2) & 3 == 3, packed & 3 == 3):
                if present:
                    b.i32()
    except (IndexError, struct.error):
        return None
    return arrays if b.at == len(data) else None


def main():
    sets = rule_sets()
    for extra in (0, 1):
        for type_byte in (False, True):
            exact = sum(1 for s in sets if parse(s, extra, type_byte) is not None)
            print(f"offsets = transitions + {extra}, type byte before each rule {str(type_byte).lower()}: "
                  f"{exact} of {len(sets)} sets read to their end")
    equal = unsorted = 0
    for s in sets:
        for transitions, offsets in parse(s, 1, False):
            equal += sum(1 for i in range(len(transitions)) if offsets[i] == offsets[i + 1])
            unsorted += transitions != sorted(transitions)
    print(f"equal neighbouring offsets: {equal}; unsorted transition lists: {unsorted}")


if __name__ == "__main__":
    main()
