#!/usr/bin/env python3
"""Benchmark of the HTTP relays (tests/fixtures/packages/relay), compiled and on the JVM.

`Relay` serves one connection at a time, `RelayThreads` has a virtual thread for each and
`RelaySelector` has one thread and a `Selector`.

    python3 tests/benchmarks/relay/run.py --brolgac /build/release/brolgac --work DIR

The parts, of which `--only` takes a comma-separated choice:

    start    time from the start of a relay to its first answer
    load     requests under load, for each of --connections and --per-connection
    idle     memory and answer time with --idle-connections silent connections open
    channel  one client's messages over a `Socket` and over a blocking `SocketChannel`

The relay (or the exchange's client), the upstream stub (or the echo) and the load client run on
separate cores. The processor use printed with a figure is in percent of one core.

At 10,000 connections the relay holds 20,000 files and the upstream 10,000, which both raise their
own limit to the hard one, and each side of each takes one of the about 28,000 ports a destination
has. With one request per connection more connections are opened in a minute than there are ports,
which works because Linux reuses a closed loopback connection's port (`net.ipv4.tcp_tw_reuse`).
The relay asks for a queue of --backlog waiting connections, and gets at most
`net.core.somaxconn`. A connection that finds the queue full is asked for again a second or more
later, which the slowest times show.
"""

import argparse
import os
import pathlib
import resource
import socket
import statistics
import subprocess
import time
import zlib

HERE = pathlib.Path(__file__).resolve().parent
SOURCES = HERE.parent.parent / "fixtures" / "packages" / "relay" / "relay"
REQUEST = b"GET /many?min=4 HTTP/1.1\r\nHost: relay\r\n\r\n"
PARTS = ("start", "load", "idle", "channel")
TICKS = os.sysconf("SC_CLK_TCK")


def pinned(cpus, command):
    return ["taskset", "-c", cpus, *command]


def ready(path, process):
    deadline = time.monotonic() + 30
    while time.monotonic() < deadline and process.poll() is None:
        try:
            text = path.read_text()
        except FileNotFoundError:
            text = ""
        if text.endswith("\n"):
            return text.split()
        time.sleep(0.0002)
    raise SystemExit(f"{path.name}: never listened")


def reply(connection):
    data = b""
    while b"\r\n\r\n" not in data:
        data += connection.recv(65536) or exit_closed()
    head, _, body = data.partition(b"\r\n\r\n")
    length = int(head.split(b"Content-Length: ")[1].split(b"\r\n")[0])
    while len(body) < length:
        body += connection.recv(65536) or exit_closed()
    return head + b"\r\n\r\n" + body


def exit_closed():
    raise SystemExit("the relay closed in a reply")


def status_kib(pid, field):
    for line in pathlib.Path(f"/proc/{pid}/status").read_text().splitlines():
        if line.startswith(field + ":"):
            return int(line.split()[1])
    raise SystemExit(f"no {field}")


def processor_seconds(pid):
    fields = pathlib.Path(f"/proc/{pid}/stat").read_text().rpartition(")")[2].split()
    return (int(fields[11]) + int(fields[12])) / TICKS


class Relay:
    def __init__(self, work, command, upstream, cpu, options=()):
        port_file = work / "relay-port"
        port_file.unlink(missing_ok=True)
        self.process = subprocess.Popen(
            pinned(cpu, [*command, upstream, str(port_file), *options]))
        self.port = int(ready(port_file, self.process)[0])

    def ask(self):
        with socket.create_connection(("127.0.0.1", self.port), timeout=30) as connection:
            connection.sendall(REQUEST)
            return reply(connection)

    def peak_kib(self):
        return status_kib(self.process.pid, "VmHWM")

    def stop(self):
        with socket.create_connection(("127.0.0.1", self.port), timeout=120) as connection:
            connection.sendall(b"POST /quit HTTP/1.1\r\nContent-Length: 0\r\n\r\n")
            reply(connection)
        self.process.wait(timeout=120)

    def kill(self):
        self.process.kill()
        self.process.wait()


class Bench:
    def __init__(self, args):
        self.args = args
        self.work = args.work.resolve()
        self.classes = self.work / "classes"
        self.classes.mkdir(parents=True, exist_ok=True)
        # What the summary takes the median of, by (case, program, figure).
        self.figures = {}
        subprocess.run(["javac", "-d", self.classes, *sorted(SOURCES.glob("*.java")),
                        HERE / "LoadClient.java", HERE / "ChannelExchange.java"],
                       check=True, stderr=subprocess.DEVNULL)

    def build(self, main_class, name):
        binary = self.work / name
        subprocess.run([self.args.brolgac, "-cp", self.classes, "--main", main_class, "-o",
                        binary], check=True)
        print(f"{name}: binary {binary.stat().st_size} bytes")
        return str(binary)

    def java(self, main_class):
        return ["java", "-cp", str(self.classes), main_class]

    def relays(self):
        """The relays' commands by the name they are reported under."""
        built = {name: self.build(f"relay.{name}", name)
                 for name in ("Relay", "RelayThreads", "RelaySelector")}
        return {
            "compiled-blocking": [built["Relay"]],
            "compiled-virtual": [built["RelayThreads"]],
            "compiled-selector": [built["RelaySelector"]],
            "jvm-virtual": self.java("relay.RelayThreads"),
            "jvm-selector": self.java("relay.RelaySelector"),
        }

    def options(self):
        """More than the load opens, so that neither limit is what is measured."""
        return ["--backlog", str(self.args.backlog), "--connections", "20000"]

    def note(self, case, program, figure, value):
        self.figures.setdefault((case, program, figure), []).append(value)

    def summary(self):
        lines = {}
        for (case, program, figure), values in self.figures.items():
            lines.setdefault((case, program), []).append(
                f"{figure} {statistics.median(values):g}")
        print(f"\nmedians of {self.args.rounds} rounds:")
        for (case, program), figures in lines.items():
            print(f"{case} | {program} | {', '.join(figures)}")


def note_line(bench, case, program, line):
    """Keeps the figures of a line `label: 1 req/s, p50 2 ms, ...` for the summary."""
    label, _, rest = line.partition(": ")
    for part in rest.split(", "):
        words = part.split()
        if words[-1] == "req/s":
            bench.note(case, program, f"{label} req/s", float(words[0]))
        elif words[0].startswith(("p", "max")):
            bench.note(case, program, f"{label} {words[0]} ms", float(words[1]))


def start_part(bench, relays, upstream, expected):
    args = bench.args
    for kind, command in relays.items():
        times = []
        for _ in range(args.starts):
            start = time.perf_counter()
            relay = Relay(bench.work, command, upstream, args.relay_cpu)
            answer = relay.ask()
            times.append((time.perf_counter() - start) * 1000)
            assert answer == expected, "a different answer"
            relay.stop()
        print(f"{kind}: start to first answer {statistics.median(times):.1f} ms "
              f"(median of {args.starts}, {min(times):.1f} to {max(times):.1f})")


def load_run(bench, relay_command, upstream, crc, connections, per_connection, relay_options,
             before=None):
    """One load on a fresh relay, as the load client's lines and the processor use and peak memory
    during it. A relay of its own warms the client and the upstream first. `before` runs on the
    measured relay before the load, and what it returns is closed after it."""
    args = bench.args
    warm = Relay(bench.work, relay_command["warm"], upstream[0], args.relay_cpu,
                 bench.options())
    load = subprocess.Popen(pinned(args.load_cpus, [
        *bench.java("LoadClient"), str(warm.port), str(crc), str(connections),
        str(per_connection), str(args.warmup), str(args.seconds)]),
        stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
    relay = None
    held = []
    try:
        said = load.stdout.readline().strip()
        if said != "warm":
            raise SystemExit(f"the load client did not warm up: {said}")
        warm.stop()
        relay = Relay(bench.work, relay_command["measured"], upstream[0], args.relay_cpu,
                      relay_options)
        if before:
            held = before(relay)
        load.stdin.write(f"{relay.port}\n")
        load.stdin.flush()
        processes = {"relay": relay.process.pid, "upstream": upstream[1], "load": load.pid}
        lines = []
        marks = {}
        for line in load.stdout:
            line = line.rstrip()
            if line in ("window begins", "window ends"):
                marks[line] = {name: processor_seconds(pid) for name, pid in processes.items()}
            else:
                lines.append(line)
        if load.wait(timeout=60) != 0 or len(marks) != 2:
            raise SystemExit(f"the load client failed: {lines}")
        used = {name: 100 * (marks["window ends"][name] - marks["window begins"][name])
                / args.seconds for name in processes}
        peak = relay.peak_kib()
        for connection in held:
            connection.close()
        held = []
        relay.stop()
        return lines, used, peak
    finally:
        for connection in held:
            connection.close()
        load.kill()
        load.wait()
        warm.kill()
        if relay:
            relay.kill()


def report_load(bench, case, program, round_, lines, used, peak):
    for line in lines:
        print(f"{program} {case} round {round_} {line}", flush=True)
        if line.startswith(("first second", "steady")):
            note_line(bench, case, program, line)
    print(f"{program} {case} round {round_} processor use in the window: "
          + ", ".join(f"{name} {percent:.0f}%" for name, percent in used.items())
          + f"; relay peak memory {peak} KiB", flush=True)
    bench.note(case, program, "relay peak KiB", peak)
    for name, percent in used.items():
        bench.note(case, program, f"{name} processor %", round(percent))


def load_part(bench, relays, upstream, crc):
    args = bench.args
    for per_connection in map(int, args.per_connection.split(",")):
        for connections in map(int, args.connections.split(",")):
            case = f"c={connections} k={per_connection}"
            # The blocking relay leaves all connections but one in the queue. The system resets
            # those that find it full for too long.
            serving = {kind: command for kind, command in relays.items()
                       if kind != "compiled-blocking" or connections <= args.backlog}
            for round_ in range(1, args.rounds + 1):
                for kind, command in serving.items():
                    lines, used, peak = load_run(
                        bench, {"warm": relays["compiled-selector"], "measured": command},
                        upstream, crc, connections, per_connection, bench.options())
                    report_load(bench, case, kind, round_, lines, used, peak)


def idle_part(bench, relays, upstream, expected):
    """Memory for each silent connection, and the answers to one busy client beside them."""
    args = bench.args
    count = args.idle_connections
    case = f"idle={count}"
    # The blocking relay serves one connection to its end: the first silent one would hold it.
    serving = {kind: command for kind, command in relays.items() if kind != "compiled-blocking"}
    for round_ in range(1, args.rounds + 1):
        for kind, command in serving.items():
            memory = {}

            def open_idle(relay):
                for _ in range(200):
                    assert relay.ask() == expected, "a different answer"
                files = pathlib.Path(f"/proc/{relay.process.pid}/fd")
                time.sleep(0.5)
                base = len(list(files.iterdir()))
                memory["before"] = status_kib(relay.process.pid, "VmRSS")
                held = [socket.create_connection(("127.0.0.1", relay.port), timeout=30)
                        for _ in range(count)]
                deadline = time.monotonic() + 60
                while len(list(files.iterdir())) < base + count:
                    if time.monotonic() > deadline:
                        raise SystemExit("the relay did not accept them all")
                    time.sleep(0.05)
                time.sleep(1)
                memory["after"] = status_kib(relay.process.pid, "VmRSS")
                return held

            options = [*bench.options(), "--idle", "600000"]
            lines, used, peak = load_run(
                bench, {"warm": relays["compiled-selector"], "measured": command}, upstream,
                zlib.crc32(expected), 1, 10**9, options, before=open_idle)
            each = (memory["after"] - memory["before"]) / count
            print(f"{kind} {case} round {round_} {each:.2f} KiB for each idle connection "
                  f"(resident {memory['before']} KiB without them, {memory['after']} KiB with)")
            bench.note(case, kind, "KiB for each idle connection", round(each, 2))
            report_load(bench, case, kind, round_, lines, used, peak)


def channel_part(bench):
    args = bench.args
    client = {"compiled": [bench.build("ChannelExchange", "ChannelExchange")],
              "jvm": bench.java("ChannelExchange")}
    port_file = bench.work / "echo-port"
    port_file.unlink(missing_ok=True)
    echo = subprocess.Popen(pinned(args.upstream_cpu,
                                   [*bench.java("ChannelExchange"), "serve", str(port_file)]))
    try:
        port = ready(port_file, echo)[0]
        for size in map(int, args.sizes.split(",")):
            case = f"message={size}"
            for round_ in range(1, args.rounds + 1):
                for kind, command in client.items():
                    for api in ("socket", "channel"):
                        done = subprocess.run(pinned(args.relay_cpu, [
                            *command, api, port, str(size), str(args.warmup),
                            str(args.seconds)]), capture_output=True, text=True, timeout=300)
                        if done.returncode != 0:
                            raise SystemExit(f"{kind} {api} failed: {done.stdout}{done.stderr}")
                        line = done.stdout.strip()
                        print(f"{kind} {case} round {round_} {line}", flush=True)
                        label, _, rest = line.partition(": ")
                        for part in rest.split(", "):
                            words = part.split()
                            if words[-1] in ("trips/s", "way"):
                                figure = "round trips/s" if words[-1] == "trips/s" else "MB/s"
                                bench.note(case, f"{kind} {api}", figure, float(words[0]))
                            else:
                                bench.note(case, f"{kind} {api}", f"{words[0]} ms",
                                           float(words[1]))
    finally:
        echo.kill()
        echo.wait()


def main():
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--brolgac", required=True)
    parser.add_argument("--work", required=True, type=pathlib.Path)
    parser.add_argument("--only", default=",".join(PARTS))
    parser.add_argument("--rounds", type=int, default=3)
    parser.add_argument("--relay-cpu", default="2")
    parser.add_argument("--upstream-cpu", default="4,6")
    parser.add_argument("--load-cpus", default="8-15")
    parser.add_argument("--seconds", type=int, default=5, help="measured, after the warm-up")
    parser.add_argument("--warmup", type=int, default=5, help="seconds skipped")
    parser.add_argument("--starts", type=int, default=20)
    parser.add_argument("--connections", default="1,64,1000,10000")
    parser.add_argument("--per-connection", default="100,1")
    parser.add_argument("--idle-connections", type=int, default=10_000)
    parser.add_argument("--sizes", default="64,1048576")
    parser.add_argument("--backlog", type=int, default=4096)
    args = parser.parse_args()
    parts = args.only.split(",")
    if unknown := set(parts) - set(PARTS):
        parser.error(f"no such part: {', '.join(sorted(unknown))}")
    # The idle part holds its connections open itself.
    hard = resource.getrlimit(resource.RLIMIT_NOFILE)[1]
    resource.setrlimit(resource.RLIMIT_NOFILE, (hard, hard))

    bench = Bench(args)
    if "channel" in parts:
        channel_part(bench)
    if set(parts) - {"channel"}:
        relay_parts(bench, parts)
    bench.summary()


def relay_parts(bench, parts):
    args = bench.args
    relays = bench.relays()
    port_file = bench.work / "upstream-port"
    port_file.unlink(missing_ok=True)
    process = subprocess.Popen(pinned(args.upstream_cpu, [
        *bench.java("relay.Upstream"), str(port_file), "quiet"]))
    try:
        at = ready(port_file, process)[0]
        warm = Relay(bench.work, relays["compiled-blocking"], at, args.relay_cpu)
        # The upstream is warm before anything is timed.
        for _ in range(3000):
            warm.ask()
        expected = warm.ask()
        print(f"reply {len(expected)} bytes, crc {zlib.crc32(expected)}")
        warm.stop()

        upstream = (at, process.pid)
        if "start" in parts:
            start_part(bench, relays, at, expected)
        if "load" in parts:
            load_part(bench, relays, upstream, zlib.crc32(expected))
        if "idle" in parts:
            idle_part(bench, relays, upstream, expected)
    finally:
        process.kill()
        process.wait()


if __name__ == "__main__":
    main()
