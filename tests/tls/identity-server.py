#!/usr/bin/env python3
"""Loopback peers whose certificates name only localhost, or only the loopback addresses."""
import json
import pathlib
import sys

from servers import certificates, listen

folder = pathlib.Path(sys.argv[1]).resolve()
certificates(folder)
print(json.dumps({
    "named": listen(folder, "named", "dns-only"),
    "numbered": listen(folder, "numbered", "ip-only"),
    "named6": listen(folder, "named6", "dns-only", ipv6=True),
    "numbered6": listen(folder, "numbered6", "ip-only", ipv6=True),
}), flush=True)
sys.stdin.buffer.read()
