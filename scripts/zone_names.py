"""The English names of every zone ID, from CLDR's names and the tz database's abbreviations."""

import re
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from functools import lru_cache

import tables
import upstream
import zone_table

# ZoneId.SHORT_IDS documents the zone each three-letter ID stands for.
SHORT_IDS = {
    "ACT": "Australia/Darwin", "AET": "Australia/Sydney", "AGT": "America/Argentina/Buenos_Aires",
    "ART": "Africa/Cairo", "AST": "America/Anchorage", "BET": "America/Sao_Paulo", "BST": "Asia/Dhaka",
    "CAT": "Africa/Harare", "CNT": "America/St_Johns", "CST": "America/Chicago", "CTT": "Asia/Shanghai",
    "EAT": "Africa/Addis_Ababa", "ECT": "Europe/Paris", "IET": "America/Indiana/Indianapolis",
    "IST": "Asia/Kolkata", "JST": "Asia/Tokyo", "MIT": "Pacific/Apia", "NET": "Asia/Yerevan",
    "NST": "Pacific/Auckland", "PLT": "Asia/Karachi", "PNT": "America/Phoenix",
    "PRT": "America/Puerto_Rico", "PST": "America/Los_Angeles", "SST": "Pacific/Guadalcanal",
    "VST": "Asia/Ho_Chi_Minh",
}

KINDS = ("standard", "daylight", "generic")

CLDR_FILES = ("common/main/en.xml", "common/main/root.xml", "common/supplemental/metaZones.xml",
              "common/bcp47/timezone.xml")

# British English is English with these files laid over it.
BRITISH_FILES = ("common/main/en_001.xml", "common/main/en_GB.xml")

# What an overlay writes to take a name away.
NO_NAME = "\u2205\u2205\u2205"


def xml(member):
    return ET.fromstring(upstream.cldr_file(member))


@dataclass
class Names:
    """CLDR's zone data for an English locale: the names written for a zone or a metazone, the
    city each zone is shown by, and the metazone each zone is in now."""
    zones: dict
    metazones: dict
    cities: dict
    metazone_of: dict
    aliases: dict
    golden: dict


def exemplar_cities(*trees):
    """The city each zone is shown by, a later file's over an earlier one's."""
    cities = {}
    for tree in trees:
        for zone in tree.find("dates/timeZoneNames").findall("zone"):
            city = zone.find("exemplarCity")
            if city is not None and not city.get("alt"):
                cities[zone.get("type")] = city.text
    return cities


@lru_cache(maxsize=None)
def cldr(overlays=()):
    english = [xml(member) for member in (CLDR_FILES[0], *overlays)]

    def written(tag):
        found = {}
        for tree in english:
            for e in tree.find("dates/timeZoneNames").findall(tag):
                found.setdefault(e.get("type"), {}).update(
                    {(width.tag, kind.tag): kind.text for width in e if width.tag in ("long", "short")
                     for kind in width})
        return found

    cities = exemplar_cities(xml(CLDR_FILES[1]), *english)
    metazone_of = {}
    for zone in xml(CLDR_FILES[2]).find("metaZones/metazoneInfo").iter("timezone"):
        for use in zone.findall("usesMetazone"):
            if not use.get("to"):
                metazone_of[zone.get("type")] = use.get("mzone")
    aliases = {}
    for key in xml(CLDR_FILES[3]).iter("type"):
        group = (key.get("alias") or "").split()
        for name in group:
            aliases[name] = group
    golden = {m.get("other"): m.get("type") for m in xml(CLDR_FILES[2]).iter("mapZone")
              if m.get("territory") == "001"}
    return Names(written("zone"), written("metazone"), cities, metazone_of, aliases, golden)


@lru_cache(maxsize=None)
def departed_names():
    return {row["id"]: row["as"] for row in tables.departures()["named_as"]}


def source_id(zone_id):
    """The zone whose names an ID shows."""
    return departed_names().get(zone_id) or SHORT_IDS.get(zone_id, zone_id)


def candidates(db, zone_id):
    """The IDs CLDR may file a zone's data under, nearest first: the ID, the zone the tz database
    links it to, and the other names CLDR gives either."""
    source = source_id(zone_id)
    target = db.target(source)
    aliases = cldr().aliases
    return (source, target, *aliases.get(source, ()), *aliases.get(target, ()))


def metazone(db, zone_id):
    found = cldr().metazone_of
    return next((found[name] for name in candidates(db, zone_id) if name in found), None)


def written_name(db, zone_id, key, data=None):
    """The name CLDR writes for the zone itself, else for its metazone, else None."""
    data = data or cldr()
    for name in candidates(db, zone_id):
        if key in data.zones.get(name, {}):
            return data.zones[name][key]
    return data.metazones.get(metazone(db, zone_id), {}).get(key)


def city(zone_id, cities):
    """The exemplar city CLDR gives any name of the zone, else the one its first name spells."""
    group = cldr().aliases.get(zone_id, (zone_id,))
    for name in (zone_id, *group):
        if name in cities:
            return cities[name]
    return group[0].rsplit("/", 1)[-1].replace("_", " ")


def fixed_name(db, zone_id):
    """Whether the ID stands for an offset, so that its names do not change with the season."""
    return db.target(zone_id).startswith("Etc/")


def gmt(seconds):
    magnitude = abs(seconds)
    return f"GMT{'-' if seconds < 0 else '+'}{magnitude // 3600:02}:{magnitude // 60 % 60:02}"


def offset_name(offset):
    return gmt(offset) if offset else "GMT"


def long_name(db, zone_id, kind, data):
    if fixed_name(db, zone_id):
        kind = "standard"
    name = written_name(db, zone_id, ("long", kind), data)
    if name:
        return name
    # A SystemV ID names a rule and has no city of its own.
    if zone_id.startswith("SystemV/") and kind != "standard":
        return long_name(db, zone_id, "standard", data)
    source = SHORT_IDS.get(zone_id, zone_id)
    if source.startswith("Etc/"):
        return gmt(db.zones[db.target(source)][-1].offset)
    if zone_id in SHORT_IDS:
        offset, save = offsets(db, db.target(source))
        return gmt(offset + (save if kind == "daylight" else 0))
    # A metazone CLDR gives no English names is shown by the city of the linked zone.
    mzone = metazone(db, zone_id)
    place = city(db.target(source) if mzone and mzone not in data.metazones else source, data.cities)
    return f"{place} Time" if kind == "generic" else f"{place} {kind.title()} Time"


def offsets(db, zone):
    """A zone's standard offset today, and the daylight saving it used most recently, or 0."""
    eras = db.zones[zone]
    for index in range(len(eras) - 1, -1, -1):
        era = eras[index]
        if isinstance(era.rules, int):
            if era.rules:
                return eras[-1].offset, era.rules
            continue
        since = eras[index - 1].until.year if index else 0
        used = [r for r in db.rules[era.rules] if r.save and r.last >= since
                and (era.until is None or r.first <= era.until.year)]
        if used:
            return eras[-1].offset, max(used, key=lambda r: min(r.last, 9999)).save
    return eras[-1].offset, 0


def numeric(abbreviation):
    return abbreviation == "%z" or abbreviation[:1] in "+-"


def abbreviations(db, zone):
    """The standard and daylight abbreviations of a zone's present era, and whether the tz
    database writes them as letters. Where it writes numbers, they are the offsets as Java writes
    them."""
    era = db.zones[zone][-1]
    rules = [] if isinstance(era.rules, int) else db.rules[era.rules]
    # With a negative saving in the rules, the rule that saves nothing is the summer one.
    low = min([0] + [r.save for r in rules])
    found = {}
    for rule in sorted(rules, key=lambda r: min(r.last, 9999)):
        found["d" if rule.save != low else "s"] = rule.letter

    def written(which):
        if "/" in era.format:
            parts = era.format.split("/")
            return parts[(which == "s") if low else (which == "d" and bool(found))]
        return era.format.replace("%s", found.get(which, found.get("s", "")))

    standard, daylight = written("s"), written("d")
    if numeric(standard):
        offset, save = offsets(db, zone)
        return offset_name(offset), offset_name(offset + save), False
    return standard, daylight, True


def short_name(db, zone_id, kind, data):
    if fixed_name(db, zone_id):
        kind = "standard"
    name = written_name(db, zone_id, ("short", kind), data)
    if name == NO_NAME:
        offset, save = offsets(db, db.target(source_id(zone_id)))
        # A SystemV ID without a daylight abbreviation has a rule that never saves.
        if zone_id.startswith("SystemV/") and not zone_id.endswith("DT"):
            save = 0
        return offset_name(offset + (save if kind == "daylight" else 0))
    if name:
        return name
    # The abbreviations of a metazone are those of the zone CLDR names it after.
    own = db.target(source_id(zone_id))
    golden = cldr().golden.get(metazone(db, zone_id))
    standard, daylight, lettered = abbreviations(db, db.target(golden) if golden else own)
    if kind == "daylight":
        # A zone that changes its clocks keeps its own name for summer, as London does, and a
        # golden zone with numbers for abbreviations has none to lend.
        mine_standard, mine, mine_lettered = abbreviations(db, own)
        return mine if (mine_lettered and mine != mine_standard) or not lettered else daylight
    # "EST" and "EDT" share the generic "ET".
    if kind == "generic" and standard.endswith("ST") and daylight == standard[:-2] + "DT":
        return standard[:-2] + "T"
    return standard


def names_of(db, zone_id, data=None):
    """The six names of an ID, in the order DateFormatSymbols.getZoneStrings gives them: long and
    short standard, daylight and generic."""
    data = data or cldr()
    return tuple(name(db, zone_id, kind, data) for kind in KINDS for name in (long_name, short_name))


# The columns of those six names, as scripts/data/jdk_departures.toml calls them.
COLUMNS = tuple(f"{kind}_{width}" for kind in KINDS for width in ("long", "short"))


def with_departures(locale, zone_id, names):
    for row in tables.departures()["locale_names"]:
        if row["locale"] == locale and row["id"] == zone_id:
            return tuple(row.get(column, name) for column, name in zip(COLUMNS, names))
    return names


def british_names(db, zone_id):
    return with_departures("en_GB", zone_id, names_of(db, zone_id, cldr(BRITISH_FILES)))


@lru_cache(maxsize=None)
def root_cities():
    return exemplar_cities(xml(CLDR_FILES[1]))


def root_names(db, zone_id):
    """The root locale's six names. It has no words, so a short name is an offset and a long name
    is a city, marked (+0) in standard time and (+1) in daylight time."""
    own = db.target(source_id(zone_id))
    offset, save = offsets(db, own)
    # Where the tz database saves a negative amount, the lower offset is the standard one.
    if save < 0:
        offset, save = offset + save, -save
    if own == "Etc/UTC":
        long, short = ("GMT",) * 3, ("UTC",) * 3
    elif fixed_name(db, zone_id):
        long = short = (offset_name(offset),) * 3
    else:
        short = (offset_name(offset), offset_name(offset + save), offset_name(offset))
        # A POSIX rule such as EST5EDT and a SystemV ID name no place. EST, MST and HST are
        # links to one.
        if zone_id.startswith("SystemV/") or re.fullmatch(r"[A-Z]{3}\d[A-Z]{3}", zone_id):
            long = short
        else:
            place = city(db.target(zone_id) if zone_id in ("EST", "MST", "HST") else zone_id, root_cities())
            long = (f"{place} (+0)", f"{place} (+1)", place)
    return with_departures("root", zone_id, tuple(name for pair in zip(long, short) for name in pair))


# The order of DateFormatSymbols.getZoneStrings, which decides the zone SimpleDateFormat takes for
# a name that several zones share. These first and last rows were found by probe.
FIRST_ROWS = (
    "America/Los_Angeles", "America/Denver", "America/Phoenix", "America/Chicago", "America/New_York",
    "America/Indianapolis", "Pacific/Honolulu", "America/Anchorage", "America/Halifax", "America/Sitka",
    "America/St_Johns", "Europe/Paris", "GMT", "Africa/Casablanca", "Asia/Jerusalem", "Asia/Tokyo",
    "Europe/Bucharest", "Asia/Shanghai", "UTC",
)
LAST_ROWS = (
    "Asia/Kashgar", "Europe/Istanbul", "America/Fort_Wayne", "Asia/Istanbul", "US/East-Indiana",
    "Asia/Urumqi", "Turkey", "America/Argentina/ComodRivadavia", "America/Rosario",
)


def all_ids(db):
    """Every ID TimeZone.getAvailableIDs returns: ZoneId's, and the three-letter ones."""
    return sorted({*zone_table.zone_ids(db), *SHORT_IDS, "EST", "MST", "HST"})


def has_names(db, zone_id):
    """Whether CLDR writes an English name for the zone or its metazone."""
    return any(written_name(db, zone_id, ("long", kind)) for kind in KINDS)


def row_order(db):
    """Between the listed rows, the IDs CLDR names and then the others, each group by length and
    then by ID."""
    rest = sorted(set(all_ids(db)) - set(FIRST_ROWS) - set(LAST_ROWS),
                  key=lambda z: (not has_names(db, z), len(z), z))
    return [*FIRST_ROWS, *rest, *LAST_ROWS]


def parsed_names(db, order, names):
    """The zone and kind (0 standard, 1 daylight, 2 generic) each name parses to, in the short and
    the full style. Rows are read in getZoneStrings order and a later row wins. A row's names lead
    to the zone CLDR names its metazone after, through the tz database's links. A name that starts
    with GMT or UTC reads as an offset, so it is not listed."""
    data = cldr()
    departed = {row["id"]: row["as"] for row in tables.departures()["parses_as"]}
    found = {"short": {}, "full": {}}
    for zone_id in order:
        golden = data.golden.get(metazone(db, zone_id))
        zone = departed.get(zone_id) or db.target(golden or source_id(zone_id))
        for kind in range(3):
            for style, column in (("full", kind * 2), ("short", kind * 2 + 1)):
                name = names[zone_id][column]
                if not name.startswith(("GMT", "UTC")):
                    found[style][name] = (zone, kind)
    return found
