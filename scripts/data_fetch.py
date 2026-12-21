#!/usr/bin/env python3
"""Downloads the upstream data releases into the cache (scripts/upstream.py), once.

This is the only table script that uses the network. A file whose hash differs from its pin is
not kept.
"""

import hashlib
import sys
import urllib.request
from pathlib import Path

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))
import upstream  # noqa: E402


def main():
    for release in upstream.RELEASES:
        release.path().parent.mkdir(parents=True, exist_ok=True)
        if not release.present():
            with urllib.request.urlopen(release.url) as response:
                data = response.read()
            found = hashlib.sha256(data).hexdigest()
            if found != release.sha256:
                print(f"{release.url}: sha256 {found}, expected {release.sha256}", file=sys.stderr)
                return 1
            part = release.path().with_suffix(".part")
            part.write_bytes(data)
            part.replace(release.path())
        release.bytes()
        print(f"{release.name} {release.version}: {release.path()}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
