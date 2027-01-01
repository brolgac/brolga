"""Compare two release directories (brolgac and libbrolga_rt.a) and their built libraries.

Run from the checkout with the baseline release, candidate release, baseline stdlib,
candidate stdlib, and a fresh destination directory.
If the compiler key changed, pass --baseline-index with the .brolgac-index
made by the old compiler for the candidate class files. Pass --cost to
measure just the three small controls with perf.
"""
import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess


CONTROLS = {
    "HeapLoop": """import java.nio.*;
class HeapLoop {
    public static void main(String[] args) {
        var bytes = ByteBuffer.allocate(512);
        var words = bytes.asIntBuffer();
        int sum = 0;
        for (int i = 0; i < 100000; ++i) {
            words.put(i & 127, i);
            sum += bytes.get((i & 127) * 4 + 3);
        }
        System.out.println(sum);
    }
}""",
    "StopThread": """class StopThread {
    public static void main(String[] args) throws Exception {
        Thread t = Thread.startVirtualThread(() -> {
            while (!Thread.currentThread().isInterrupted()) Thread.yield();
        });
        t.interrupt();
        t.join();
        System.out.println(t.isInterrupted());
    }
}""",
}
NON_USERS = ["Hello", *CONTROLS, "StackTraces", "ScopedValueThreads", "BufferViewModes",
             "ForeignArrays", "SocketLoopback", "SocketThreads", "relay.RelayThreads",
             "Charsets", "TlsClient", "ChannelModes", "ChannelEcho", "ChannelModeThreads"]
FACTORIES = {"ClientOpen": "java.nio.channels.SocketChannel.open()",
             "ListenerOpen": "java.nio.channels.ServerSocketChannel.open()",
             "ProviderClient": "java.nio.channels.spi.SelectorProvider.provider().openSocketChannel()",
             "ProviderListener": "java.nio.channels.spi.SelectorProvider.provider().openServerSocketChannel()"}


def compile_inputs(root, name):
    classes = root / "classes" / name
    classes.mkdir(parents=True, exist_ok=True)
    source = root / (name + ".java")
    if name in CONTROLS:
        source.write_text(CONTROLS[name])
    elif name in FACTORIES:
        source.write_text(f"""class {name} {{
    public static void main(String[] args) throws Exception {{
        try (var channel = {FACTORIES[name]}) {{ System.out.println(channel.isOpen()); }}
    }}
}}""")
    elif name == "Hello":
        source = Path("tests/budget/Hello.java")
    elif name == "relay.RelayThreads":
        source = Path("tests/fixtures/packages/relay/relay/RelayThreads.java")
    else:
        source = Path("tests/fixtures") / (name + ".java")
    subprocess.run(["javac", "-proc:none", "-d", classes, "-sourcepath",
                    "tests/fixtures/packages/relay", source], check=True, timeout=60)
    return classes


def describe(binary):
    sections = subprocess.check_output(["size", "-A", binary], text=True)
    text = next(row.split()[1] for row in sections.splitlines() if row.startswith(".text "))
    data = binary.read_bytes()
    return len(data), text, hashlib.sha256(data).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for field in ["old", "new", "oldlib", "newlib", "root"]:
        parser.add_argument(field, type=Path)
    parser.add_argument("--cost", action="store_true")
    parser.add_argument("--baseline-index", type=Path)
    args = parser.parse_args()
    candidate_index = args.newlib / ".brolgac-index"
    if args.baseline_index:
        # Only the compiler key following the eight-byte magic may change (index.rs).
        old = args.baseline_index.read_bytes()
        new = candidate_index.read_bytes()
        if old[:8] != new[:8] or old[40:] != new[40:]:
            raise SystemExit("the candidate library indexes describe different classes or facts")
    root = args.root
    root.mkdir(parents=True, exist_ok=True)
    exe = root / "program"
    fixed = root / "toolchain"
    fixed.mkdir()
    installed = None
    runs = [("base", args.old, args.oldlib), ("repeat", args.old, args.oldlib),
            ("library", args.old, args.newlib), ("candidate", args.new, args.newlib)]
    failed = []
    for name in NON_USERS[:3] if args.cost else NON_USERS + list(FACTORIES):
        classes = compile_inputs(root, name)
        for tag, release, library in runs if name in NON_USERS else runs[-1:]:
            # Keep even the executable, runtime and library paths identical between jobs.
            for artifact in ("brolgac", "libbrolga_rt.a"):
                shutil.copy2(release / artifact, fixed / artifact)
            if installed != library:
                if installed is not None:
                    shutil.rmtree(fixed / "stdlib")
                shutil.copytree(library, fixed / "stdlib")
                installed = library
            if args.baseline_index and tag in ("library", "candidate"):
                index = args.baseline_index if tag == "library" else candidate_index
                shutil.copy2(index, fixed / "stdlib" / ".brolgac-index")
            cmd = [fixed / "brolgac", "--no-project", f"--stdlib={fixed}/stdlib",
                   f"--runtime={fixed}/libbrolga_rt.a", classes, f"--main={name}", "-o", exe]
            subprocess.run(cmd, check=True, timeout=120)
            print(name, tag, *describe(exe), flush=True)
            if name in NON_USERS[:3] or name in FACTORIES:
                native = subprocess.check_output([exe], timeout=30)
                oracle = subprocess.check_output(["java", "-cp", classes, name], timeout=30)
                if native != oracle:
                    raise SystemExit(f"{name} output differs from JVM: {native!r} vs {oracle!r}")
            dest = root / (name + "." + tag)
            shutil.copyfile(exe, dest)
            other = {"repeat": "base", "candidate": "library"}.get(tag)
            if other and name in NON_USERS:
                if subprocess.run(["cmp", root / (name + "." + other), dest]).returncode:
                    failed.append((name, tag))
            if args.cost and name in NON_USERS[:3] and tag != "repeat":
                for _ in range(3):
                    count = subprocess.run(["perf", "stat", "--no-scale", "-x,", "-e", "instructions:u", "--", *cmd],
                                           capture_output=True, text=True, check=True, timeout=60)
                    print(name, tag, count.stderr.strip(), flush=True)
    if failed:
        raise SystemExit(f"different binaries: {failed}")


if __name__ == "__main__":
    main()
