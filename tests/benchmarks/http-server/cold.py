#!/usr/bin/env python3
"""Measures how the shop starts, what memory it needs and how it behaves when something goes wrong.

usage: cold.py WORK JDK OUT

WORK is the folder that build.sh filled. OUT gets results.json, and trouble.txt with what a client
saw of each server. Every start runs in a container without a network, next to cold.rs, which
measures it. Before anything is timed, the servers have to give the same answers, byte for byte
apart from the Date header.
"""
import collections
import concurrent.futures
import json
import pathlib
import re
import statistics
import subprocess
import sys

PORT = "18080"
OWN_CPU = "8"
CPUS = {"one core": "0", "four cores": "0,2,4,6"}
ROUNDS, WARM_UP, STARTS, REQUESTS = 3, 1, 10, 1000
JAVA = ["/jdk/bin/java", "-cp", "/w/shop.jar"]
SERVERS = {
    "brolga": ["/w/shop-brolgac"],
    "brolga 0.3.0": ["/w/shop-previous"],
    "OpenJDK": [*JAVA, "Shop"],
    "OpenJDK with an AOT cache": [*JAVA, "-XX:AOTCache=/w/shop.aot", "Shop"],
    "Native Image": ["/w/shop-ni"],
}


def cold(work, jdk, cpus, mode, *arguments):
    return subprocess.run([
        "docker", "run", "--rm", "--init", "--network", "none", "--read-only", "--cap-drop", "ALL",
        "--security-opt", "no-new-privileges", "--pids-limit", "1024", "--memory", "2g", "--memory-swap", "2g",
        "--user", "65534:65534", "--cpuset-cpus", f"{cpus},{OWN_CPU}", "--tmpfs", "/tmp", "-v", f"{work}:/w:ro",
        "-v", f"{jdk}:/jdk:ro", "ubuntu:24.04", "/w/cold", mode, PORT, cpus, OWN_CPU, *arguments,
    ], check=True, capture_output=True)


def same_answers(work, jdk):
    def without_date(answers):
        return re.sub(rb"(?im)^date: [^\r]*", b"Date:", answers)

    first = None
    for server, command in SERVERS.items():
        answers = without_date(cold(work, jdk, CPUS["one core"], "answers", "1000", *command).stdout)
        first = first or answers
        if answers != first:
            sys.exit(f"{server} answers differently")
    return len(first)


def percentile(values, share):
    values = sorted(values)
    return values[min(len(values) - 1, int(share * len(values)))]


def summary(starts):
    latencies = [value for start in starts for value in start["latencies_us"]]
    figures = {"starts": len(starts), "stop": sorted({start["stop"] for start in starts})}
    for key in ("first_ms", "memory_first_kib", "memory_last_kib", "memory_peak_kib", "stop_ms"):
        values = [start[key] for start in starts]
        figures[key] = [percentile(values, 0.1), statistics.median(values), percentile(values, 0.9)]
    figures["latency_us"] = {
        "mean": statistics.fmean(latencies), "p50": percentile(latencies, 0.5), "p90": percentile(latencies, 0.9),
        "p99": percentile(latencies, 0.99), "max": max(latencies)}
    figures["first_100_us"] = statistics.fmean(v for start in starts for v in start["latencies_us"][:100])
    figures["last_100_us"] = statistics.fmean(v for start in starts for v in start["latencies_us"][-100:])
    return figures


def main():
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    work, jdk, out = (pathlib.Path(argument).resolve() for argument in sys.argv[1:])
    out.mkdir(parents=True, exist_ok=True)
    print(f"{len(SERVERS)} servers give the same {same_answers(work, jdk):,} bytes", flush=True)

    starts = collections.defaultdict(list)
    for _ in range(ROUNDS):
        for cores, cpus in CPUS.items():
            for server, command in SERVERS.items():
                lines = cold(work, jdk, cpus, "time", str(WARM_UP + STARTS), str(REQUESTS), *command).stdout
                starts[cores, server] += [json.loads(line) for line in lines.splitlines()][WARM_UP:]
    results = {cores: {server: summary(starts[cores, server]) for server in SERVERS} for cores in CPUS}
    (out / "results.json").write_text(json.dumps(results, indent=1) + "\n")
    for cores, servers in results.items():
        for server, of in servers.items():
            print(f"{cores:10} {server:26} first {of['first_ms'][1]:7.1f} ms  memory {of['memory_first_kib'][1] / 1024:6.1f}"
                  f" then {of['memory_last_kib'][1] / 1024:6.1f} MiB  p50 {of['latency_us']['p50']} p99"
                  f" {of['latency_us']['p99']} max {of['latency_us']['max']} us  stop {of['stop_ms'][1]:.1f} ms {of['stop']}")

    # Nothing here is a measurement, and each server waits up to 45 s for a stalled client.
    with concurrent.futures.ThreadPoolExecutor() as pool, open(out / "trouble.txt", "w") as text:
        seen = pool.map(lambda command: cold(work, jdk, CPUS["one core"], "trouble", *command), SERVERS.values())
        for server, done in zip(SERVERS, seen):
            text.write(f"== {server}\n{done.stdout.decode()}")
            if done.stderr:
                text.write(f"-- printed by the server\n{done.stderr.decode()}")


if __name__ == "__main__":
    main()
