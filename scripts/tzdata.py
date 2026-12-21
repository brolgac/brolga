"""Reads the tz database's source files and compiles each zone into transitions and rules.

The input format and its meaning are the zic(8) manual's. The files are read in their main form,
where daylight saving can be negative. Java's rules have no negative saving, so a stretch of a
zone that uses one reports a lower standard offset and a saving that is never below zero, with the
same wall time (probe: Europe/Dublin and Africa/Windhoek on the JVM).
"""

import datetime
from collections import defaultdict
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path

import upstream

SOURCES = ("africa", "antarctica", "asia", "australasia", "europe", "northamerica",
           "southamerica", "etcetera", "backward")

MONTHS = ("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
WEEKDAYS = ("mon", "tue", "wed", "thu", "fri", "sat", "sun")
MAX_YEAR = 10 ** 9
EPOCH = datetime.date(1970, 1, 1).toordinal()

WALL, STANDARD, UTC = "w", "s", "u"


def seconds(text):
    """A zic duration, `[-]h[:m[:s[.f]]]` or `-`."""
    if text == "-":
        return 0
    sign = -1 if text.startswith("-") else 1
    fields = text.lstrip("-").split(":")
    total = int(fields[0]) * 3600
    if len(fields) > 1:
        total += int(fields[1]) * 60
    if len(fields) > 2:
        total += round(float(fields[2]))
    return sign * total


def clock(text):
    """An AT or UNTIL time and what it is read against."""
    suffix = text[-1] if text[-1].isalpha() else "w"
    body = text[:-1] if text[-1].isalpha() else text
    return seconds(body), {"w": WALL, "s": STANDARD, "u": UTC, "g": UTC, "z": UTC}[suffix]


def saving(text):
    """A SAVE field; its standard or daylight suffix does not change the offset."""
    return seconds(text[:-1] if text[-1] in "sd" else text)


def month(text):
    return MONTHS.index(text[:3].lower()) + 1


def weekday(text):
    return WEEKDAYS.index(text[:3].lower())


@dataclass(frozen=True)
class Day:
    """An ON field: a day of the month, or a weekday on or after (before) one. `day` is -1 for
    the last weekday of the month. `weekday` counts from Monday as 0."""
    day: int
    weekday: int | None = None
    before: bool = False

    @staticmethod
    def parse(text):
        if text.startswith("last"):
            return Day(-1, weekday(text[4:]), True)
        for sign, before in ((">=", False), ("<=", True)):
            if sign in text:
                name, day = text.split(sign)
                return Day(int(day), weekday(name), before)
        return Day(int(text))

    def date(self, year, month_number):
        """Days since 1970-01-01 of this day in a month."""
        if self.day == -1:
            following = datetime.date(year + month_number // 12, month_number % 12 + 1, 1)
            anchor = following.toordinal() - 1
        else:
            anchor = datetime.date(year, month_number, 1).toordinal() + self.day - 1
        if self.weekday is not None:
            # Ordinal 1 was a Monday.
            have = (anchor - 1) % 7
            anchor += -((have - self.weekday) % 7) if self.before else (self.weekday - have) % 7
        return anchor - EPOCH


@dataclass(frozen=True)
class Rule:
    first: int
    last: int
    month: int
    day: Day
    time: int
    reference: str
    save: int
    letter: str

    def local(self, year):
        return self.day.date(year, self.month) * 86400 + self.time


@dataclass(frozen=True)
class Until:
    year: int
    month: int
    day: Day
    time: int
    reference: str

    def local(self):
        return self.day.date(self.year, self.month) * 86400 + self.time


@dataclass(frozen=True)
class Era:
    offset: int
    rules: str | int
    format: str
    until: Until | None


@dataclass
class Database:
    rules: dict
    zones: dict
    links: dict

    def target(self, name):
        """The zone a name stands for, through any chain of links."""
        while name in self.links:
            name = self.links[name]
        return name


def parse(text, database):
    zone = None
    for line in text.splitlines():
        fields = line.split("#", 1)[0].split()
        if not fields:
            continue
        if fields[0] == "Rule":
            _, name, first, last, _, month_name, day, at, save, letter = fields
            first = int(first)
            last = first if last.startswith("o") else MAX_YEAR if last.startswith("m") else int(last)
            time, reference = clock(at)
            database.rules[name].append(Rule(first, last, month(month_name), Day.parse(day), time, reference,
                                             saving(save), "" if letter == "-" else letter))
            zone = None
        elif fields[0] == "Link":
            database.links[fields[2]] = fields[1]
            zone = None
        else:
            if fields[0] == "Zone":
                zone, fields = fields[1], fields[2:]
                database.zones[zone] = []
            assert zone is not None, line
            offset, rules, form, *until = fields
            if rules == "-":
                rules = 0
            elif rules[0].isdigit() or rules[0] == "-":
                rules = saving(rules)
            end = None
            if until:
                time, reference = clock(until[3]) if len(until) > 3 else (0, WALL)
                end = Until(int(until[0]), month(until[1]) if len(until) > 1 else 1,
                            Day.parse(until[2]) if len(until) > 2 else Day(1), time, reference)
            database.zones[zone].append(Era(seconds(offset), rules, form, end))


@lru_cache(maxsize=None)
def database(extra=()):
    """The release's zones, rules and links, plus any extra source files in the same format."""
    result = Database(defaultdict(list), {}, {})
    for name in SOURCES:
        parse(upstream.tz_file(name).decode("utf-8"), result)
    for path in extra:
        parse(Path(path).read_text(encoding="utf-8"), result)
    return result


def as_utc(local, reference, offset, save):
    if reference == UTC:
        return local
    return local - offset - (save if reference == WALL else 0)


def occurrences(rules, through):
    """Every rule's dates up to a year, in local order, each with its rule."""
    found = []
    for rule in rules:
        for year in range(rule.first, min(rule.last, through) + 1):
            found.append((rule.local(year), year, rule))
    found.sort(key=lambda item: item[0])
    return found


@dataclass(frozen=True)
class Change:
    """The offsets in force from an instant: standard, and wall."""
    instant: int
    standard: int
    wall: int


@dataclass(frozen=True)
class Compiled:
    standard: int
    wall: int
    changes: tuple
    last_standard: int
    open_rules: tuple


def compile_zone(db, name):
    """A zone's offsets: those before its first change, every change, then the standard offset and
    the never-ending rules of its last era."""
    eras = db.zones[db.target(name)]
    first = eras[0]
    base_save = first.rules if isinstance(first.rules, int) else 0
    assert base_save >= 0, f"{name} starts with a negative saving"
    changes = []
    year_started = None
    start = None
    before_standard, before_wall = first.offset, first.offset + base_save
    open_rules = ()
    for index, era in enumerate(eras):
        until = era.until
        if isinstance(era.rules, int):
            save = era.rules
            standard = era.offset + min(save, 0)
            if start is not None:
                changes.append(Change(start, standard, era.offset + save))
            if until is not None:
                start_next = as_utc(until.local(), until.reference, era.offset, save)
        else:
            rules = db.rules[era.rules]
            endless = tuple(r for r in rules if r.last == MAX_YEAR)
            # The most negative saving the rules reach while this era lasts.
            low = min([0] + [r.save for r in rules
                             if (until is None or r.first <= until.year)
                             and (year_started is None or r.last >= year_started)])
            standard = era.offset + low
            if until is not None:
                through = until.year + 1
            else:
                latest = max([r.first for r in endless] + [r.last for r in rules if r.last != MAX_YEAR]
                             + ([year_started] if year_started is not None else []))
                through = latest + 1
                open_rules = endless
            dates = occurrences(rules, through)
            save = 0
            at = 0
            if start is not None:
                # The rules already in force when the era begins.
                while at < len(dates):
                    local, _, rule = dates[at]
                    instant = as_utc(local, rule.reference, era.offset, save)
                    # A rule that falls at the change, read on either side's clock, is part of it.
                    on_old_clock = as_utc(local, rule.reference, before_standard, before_wall - before_standard)
                    if instant > start and on_old_clock != start:
                        break
                    save = rule.save
                    at += 1
                changes.append(Change(start, standard, era.offset + save))
            while at < len(dates):
                local, _, rule = dates[at]
                instant = as_utc(local, rule.reference, era.offset, save)
                if until is not None and instant >= as_utc(until.local(), until.reference, era.offset, save):
                    break
                save = rule.save
                changes.append(Change(instant, standard, era.offset + save))
                at += 1
            if until is not None:
                start_next = as_utc(until.local(), until.reference, era.offset, save)
        before_standard, before_wall = era.offset, era.offset + save
        if until is not None:
            start = start_next
            year_started = until.year
    assert all(a.instant < b.instant for a, b in zip(changes, changes[1:])), f"{name}: changes out of order"
    return Compiled(first.offset, first.offset + base_save, tuple(changes), standard, open_rules)
