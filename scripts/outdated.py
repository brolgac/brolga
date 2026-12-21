#!/usr/bin/env python3
"""Prints the locked and the latest stable version of every direct third-party dependency.

Direct dependencies are those named in a workspace member's Cargo.toml, of any kind (normal,
dev, build). Workspace crates and other path dependencies are skipped. The locked version comes
from `cargo metadata`, the latest stable release from the crates.io API, so this needs the
network. It only reports; upgrade with `cargo add`.

usage: outdated.py
"""

import concurrent.futures
import json
import subprocess
import sys
import urllib.request

API = "https://crates.io/api/v1/crates/{}"
USER_AGENT = "brolgac-outdated (dependency report)"


def direct_dependencies():
    """Maps each direct registry dependency to its locked versions, from `cargo metadata`."""
    meta = json.loads(subprocess.run(["cargo", "metadata", "--format-version", "1", "--locked"],
                                     check=True, capture_output=True, text=True).stdout)
    members = set(meta["workspace_members"])
    packages = {p["id"]: p for p in meta["packages"]}
    locked = {}
    for node in meta["resolve"]["nodes"]:
        if node["id"] not in members:
            continue
        # A resolve node's deps are the member's direct dependencies; path crates have no source.
        for dep in node["deps"]:
            pkg = packages[dep["pkg"]]
            if pkg["source"]:
                locked.setdefault(pkg["name"], set()).add(pkg["version"])
    return locked


def latest_stable(name):
    request = urllib.request.Request(API.format(name), headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)["crate"]["max_stable_version"]


def version_key(version):
    return tuple(int(part) for part in version.split("+")[0].split("-")[0].split("."))


def main():
    if len(sys.argv) > 1:
        raise SystemExit(__doc__.strip().splitlines()[-1])
    locked = direct_dependencies()
    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
        latest = dict(zip(locked, pool.map(latest_stable, locked)))
    print(f"{'crate':<24} {'locked':<16} {'latest stable':<16} status")
    stale = 0
    for name in sorted(locked):
        versions = sorted(locked[name], key=version_key)
        behind = version_key(versions[-1]) < version_key(latest[name])
        stale += behind
        print(f"{name:<24} {', '.join(versions):<16} {latest[name]:<16} {'behind' if behind else 'current'}")
    print(f"{stale} of {len(locked)} direct dependencies are behind the latest stable release")


if __name__ == "__main__":
    main()
