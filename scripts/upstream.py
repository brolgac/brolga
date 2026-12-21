"""The upstream data releases the generated tables come from, and the cache that holds them.

The releases are the ones the target JDK ships: `java -XshowSettings:locale` reports the tzdata
version, the JDK's installed licence notice for CLDR names the CLDR release, and
scripts/unicode_tables.py says how the Unicode version was found. Only scripts/data_fetch.py
downloads; every generator reads the cached files, checks their hashes and works offline.

The cache is $BROLGAC_DATA_CACHE, or brolgac/data under the user's cache folder, so one download
serves every checkout.
"""

import hashlib
import io
import os
import tarfile
import zipfile
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path


@dataclass(frozen=True)
class Release:
    name: str
    version: str
    file: str
    url: str
    sha256: str
    licence: str

    def path(self):
        return cache() / self.file

    def present(self):
        return self.path().is_file()

    def bytes(self):
        """The file's contents, once its hash matches the pin."""
        data = self.path().read_bytes()
        found = hashlib.sha256(data).hexdigest()
        if found != self.sha256:
            raise RuntimeError(f"{self.path()}: sha256 {found}, expected {self.sha256}; delete it and run "
                             f"scripts/data_fetch.py")
        return data


TZDATA = Release(
    "tzdata", "2026f", "tzdata2026f.tar.gz",
    "https://data.iana.org/time-zones/releases/tzdata2026f.tar.gz",
    "01b4a91cec5167ed48c11e8ab78f2048cead78ce94b0cafcad0ae8c5a3044d3d",
    "public domain")

CLDR = Release(
    "CLDR", "47", "cldr-common-47.zip",
    "https://unicode.org/Public/cldr/47/cldr-common-47.zip",
    "d5ee2abac64158c04884a722f8ef4830ea22b6c74aac20185be2838db8eda788",
    "Unicode License v3")

UCD_VERSION = "16.0.0"

# The Unicode Character Database is published as loose files, so each one is pinned on its own.
UCD = {
    name: Release("UCD", UCD_VERSION, f"ucd/{UCD_VERSION}/{name}",
                  f"https://www.unicode.org/Public/{UCD_VERSION}/ucd/{name}", sha256,
                  "Unicode License v3")
    for name, sha256 in (
        ("UnicodeData.txt", "ff58e5823bd095166564a006e47d111130813dcf8bf234ef79fa51a870edb48f"),
        ("PropList.txt", "53d614508e2a0b2305a8aa21cd60d993de9326cdf65993660dfcce4503548583"),
        ("DerivedCoreProperties.txt", "39d35161f2954497f69e08bdb9e701493f476a3d30222de20028feda36c1dabd"),
        ("SpecialCasing.txt", "8d5de354eef79f2395a54c9c7dcebbaf3d30fc962d0f85611ea97aa973a0c451"),
        ("emoji/emoji-data.txt", "f1365a5173eee18e1f98b240cdc492e84a25f1ce7e0c9d1094eb29c41a22696a"),
        ("Scripts.txt", "9e88f0a677df47311106340be8ede2ecdacd9c1c931831218d2be6d5508e0039"),
        ("Blocks.txt", "f3907b395d410f1b97342292ca6bc83dd12eb4b205f2a0c48efdef99e517d7b0"),
        ("PropertyValueAliases.txt", "440fd3e5460b9bfe31da67b6f923992e1989d31fe2ed91e091c4b8f8e2620bf9"),
    )
}

# What the tz, week and text tables are generated from.
ARCHIVES = (TZDATA, CLDR)

# Everything scripts/data_fetch.py downloads.
RELEASES = (*ARCHIVES, *UCD.values())


def cache():
    override = os.environ.get("BROLGAC_DATA_CACHE")
    if override:
        return Path(override)
    base = os.environ.get("XDG_CACHE_HOME") or Path.home() / ".cache"
    return Path(base) / "brolgac" / "data"


def absent(releases):
    """What a check says when it cannot run, or None when each of `releases` is cached."""
    missing = [r.file for r in releases if not r.present()]
    if not missing:
        return None
    return f"{', '.join(missing)} not in {cache()}; run scripts/data_fetch.py"


@lru_cache(maxsize=None)
def _tz_archive():
    with tarfile.open(fileobj=io.BytesIO(TZDATA.bytes()), mode="r:gz") as tar:
        return {m.name: tar.extractfile(m).read() for m in tar.getmembers() if m.isfile()}


def tz_file(name):
    return _tz_archive()[name]


@lru_cache(maxsize=None)
def _cldr_archive():
    return zipfile.ZipFile(io.BytesIO(CLDR.bytes()))


def cldr_file(name):
    return _cldr_archive().read(name)


def header(files):
    """The lines that name what a generated file was made from. `files` maps each release to the
    members read from its archive."""
    lines = []
    for release, members in files:
        lines.append(f"{release.name} {release.version} ({release.licence}): {', '.join(members)}")
        lines.append(f"{release.file} sha256 {release.sha256}")
    return lines


def javadoc(lines):
    """A Javadoc comment of the given lines, long ones wrapped."""
    out = ["/**"]
    for line in lines:
        words, current = line.split(" "), ""
        for word in words:
            if current and len(current) + len(word) + 1 > 96:
                out.append(f" * {current}".rstrip())
                current = word
            else:
                current = f"{current} {word}" if current else word
        out.append(f" * {current}".rstrip())
    out.append(" */")
    return "\n".join(out) + "\n"
