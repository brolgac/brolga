"""Reads values from CLDR's locale files (UTS #35): a locale inherits from its parents, and root's
aliases send a missing value to another path."""

import re
import xml.etree.ElementTree as ET
from functools import lru_cache

import upstream

# Each locale and its parents (supplementalData.xml's parentLocales puts en_GB under en_001).
CHAINS = {"root": ("root",), "en": ("en", "root"), "en_001": ("en_001", "en", "root"),
          "en_GB": ("en_GB", "en_001", "en", "root")}

STEP = re.compile(r"([\w-]+)((?:\[@\w+=['\"][^'\"]*['\"]\])*)")
ATTRIBUTE = re.compile(r"\[@(\w+)=['\"]([^'\"]*)['\"]\]")


@lru_cache(maxsize=None)
def tree(name):
    return ET.fromstring(upstream.cldr_file(f"common/main/{name}.xml"))


def split(path):
    return re.findall(r"(?:[^/\[]|\[[^\]]*\])+", path)


def find(node, parts):
    """The element at a path, never an alternative form."""
    for part in parts:
        tag, attributes = STEP.fullmatch(part).groups()
        wanted = ATTRIBUTE.findall(attributes)
        node = next((child for child in node
                     if child.tag == tag and not child.get("alt")
                     and all(child.get(name) == value for name, value in wanted)), None)
        if node is None:
            return None
    return node


def lookup(locale, path):
    """The text a locale has at a path, or None."""
    parts = split(path)
    for name in CHAINS[locale]:
        node = find(tree(name), parts)
        if node is not None and node.find("alias") is None and node.text and node.text.strip() != "↑↑↑":
            return node.text
    for end in range(len(parts), 0, -1):
        node = find(tree("root"), parts[:end])
        alias = None if node is None else node.find("alias")
        if alias is None:
            continue
        target = parts[:end]
        for step in split(alias.get("path")):
            if step == "..":
                target.pop()
            else:
                target.append(step)
        return lookup(locale, "/".join(target + parts[end:]))
    return None


def get(locale, path):
    value = lookup(locale, path)
    assert value is not None, f"CLDR has nothing at {path} for {locale}"
    return value
