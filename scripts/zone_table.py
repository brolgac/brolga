"""The runtime's zone table, built from the tz database. brolga.internal.ZoneTable reads it
and documents each rule set's encoding, which is the JDK's Serialized Form page's for
ZoneRules. The layout, big-endian throughout:

    u8 length, ASCII    the tz version
    u16 count           then per distinct rule set: u32 length, the bytes
    u16 count           then per zone ID, sorted: u8 length, ASCII, u16 rule set index
"""

import calendar
import struct
from functools import lru_cache
from pathlib import Path

import tables
import tzdata
import upstream

SYSTEMV = Path(__file__).resolve().parent / "data" / "systemv.zi"

# ZoneId.SHORT_IDS documents these tz database names as aliases of offsets, so they are not zone IDs.
OFFSET_ALIASES = ("EST", "MST", "HST")


def database():
    return tzdata.database((SYSTEMV,))


def zone_ids(db):
    left_out = {row["id"] for row in tables.departures()["left_out"]}
    return sorted((set(db.zones) | set(db.links)) - set(OFFSET_ALIASES) - left_out)


def offset_bytes(seconds):
    if seconds % 900 == 0:
        return struct.pack(">b", seconds // 900)
    return struct.pack(">bi", 127, seconds)


def instant_bytes(instant):
    if -4575744000 <= instant < 10413792000 and instant % 900 == 0:
        return ((instant + 4575744000) // 900).to_bytes(3, "big")
    return struct.pack(">Bq", 255, instant)


def transitions(base, changes):
    """The changes of one offset, from (instant, offset) pairs that may repeat a value."""
    found, current = [], base
    for instant, offset in changes:
        if offset != current:
            found.append((instant, offset))
            current = offset
    return found


def transition_bytes(base, found):
    out = [struct.pack(">i", len(found))]
    out += [instant_bytes(instant) for instant, _ in found]
    out.append(offset_bytes(base))
    out += [offset_bytes(offset) for _, offset in found]
    return b"".join(out)


def rule_fields(rule):
    """A rule's date and time in the form ZoneOffsetTransitionRule.of takes: month, day of month,
    weekday (Monday is 1, 0 for none), seconds of the day and the end-of-day flag. The JDK writes
    "the last Sunday" of a month of fixed length as "Sunday on or after" its seventh day from the
    end, and moves such a rule's 24:00 to the next day."""
    month, day, time = rule.month, rule.day.day, rule.time
    weekday = rule.day.weekday
    length = calendar.monthrange(2001, month)[1]
    last = day == -1 and month != 2
    if last:
        day = length - 6
    elif weekday is not None and rule.day.before and day != -1:
        assert day >= 7, f"a weekday on or before day {day} can fall in the month before: {rule}"
        day -= 6
    end_of_day = time == 86400 and not last
    if end_of_day:
        time = 0
    elif not 0 <= time < 86400:
        shift, time = divmod(time, 86400)
        assert day != -1, f"the last weekday of February cannot be moved by a day: {rule}"
        day += shift
        if weekday is not None:
            weekday = (weekday + shift) % 7
    # -1 stands for the last day of February, whose length varies.
    assert 1 <= day <= length or (day == -1 and month == 2), f"day {day} is not in month {month}: {rule}"
    return month, day, 0 if weekday is None else weekday + 1, time, end_of_day


@lru_cache(maxsize=None)
def in_year_order(rules):
    """The never-ending rules in the order they take effect within a year, which must be the same in
    every year of the Gregorian cycle."""
    orders = {tuple(sorted(rules, key=lambda r: r.local(year))) for year in range(2001, 2401)}
    assert len(orders) == 1, f"the rules take effect in an order that changes with the year: {rules}"
    return orders.pop()


def rule_bytes(rule, standard, before, after):
    month, day, weekday, time, end_of_day = rule_fields(rule)
    time_field = 24 if end_of_day else time // 3600 if time % 3600 == 0 else 31
    standard_field = standard // 900 + 128 if standard % 900 == 0 else 255
    before_field = (before - standard) // 1800 if before - standard in (0, 1800, 3600) else 3
    after_field = (after - standard) // 1800 if after - standard in (0, 1800, 3600) else 3
    definition = {tzdata.UTC: 0, tzdata.WALL: 1, tzdata.STANDARD: 2}[rule.reference]
    packed = (month << 28 | (day + 32) << 22 | weekday << 19 | time_field << 14 | definition << 12
              | standard_field << 4 | before_field << 2 | after_field)
    out = [struct.pack(">I", packed)]
    if time_field == 31:
        out.append(struct.pack(">i", time))
    if standard_field == 255:
        out.append(struct.pack(">i", standard))
    if before_field == 3:
        out.append(struct.pack(">i", before))
    if after_field == 3:
        out.append(struct.pack(">i", after))
    return b"".join(out)


def rule_set(db, name):
    zone = tzdata.compile_zone(db, name)
    out = [transition_bytes(zone.standard, transitions(zone.standard, [(c.instant, c.standard) for c in zone.changes])),
           transition_bytes(zone.wall, transitions(zone.wall, [(c.instant, c.wall) for c in zone.changes]))]
    last = in_year_order(zone.open_rules)
    out.append(struct.pack(">B", len(last)))
    offset = db.zones[db.target(name)][-1].offset
    # A negative saving lowers the standard offset written here, so a time given in the tz
    # database's standard time would be read against the wrong clock.
    if zone.last_standard != offset:
        assert all(r.reference != tzdata.STANDARD for r in last), f"{name}: standard-time rule with a negative saving"
    for index, rule in enumerate(last):
        before = offset + last[index - 1].save
        out.append(rule_bytes(rule, zone.last_standard, before, offset + rule.save))
    return b"".join(out)


def ascii_bytes(text):
    data = text.encode("ascii")
    return struct.pack(">B", len(data)) + data


def build():
    """The raw table."""
    db = database()
    sets, index_of, entries = [], {}, []
    for name in zone_ids(db):
        data = rule_set(db, name)
        if data not in index_of:
            index_of[data] = len(sets)
            sets.append(data)
        entries.append((name, index_of[data]))
    out = [ascii_bytes(upstream.TZDATA.version), struct.pack(">H", len(sets))]
    out += [struct.pack(">I", len(data)) + data for data in sets]
    out.append(struct.pack(">H", len(entries)))
    out += [ascii_bytes(name) + struct.pack(">H", index) for name, index in entries]
    return b"".join(out)
