#!/usr/bin/env python3
"""Changes our TLS client one place at a time and says which test noticed.

mutate.py --check                  every listed text stands in its file once, and nothing that
                                   mutation_sites.py walks lacks an entry; builds nothing
mutate.py --uncovered              the changes that have no entry in mutations.toml
mutate.py --sync                   adds those, choosing for each a replacement that compiles,
                                   and drops the entries whose old text is gone
mutate.py --jobs 8                 runs every entry and prints what noticed it
mutate.py --jobs 8 --record        and writes `noticed-by` into mutations.toml
mutate.py --only REGEX             the entries whose name matches
mutate.py --part 2/6               the second of six parts of them, for a run cut in pieces
mutate.py --survivors FILE         the entries a finished run (its --results file) let through

The compiler and runtime are taken from --release-dir, else from $CARGO_TARGET_DIR/release or
target/release: `cargo build --release -p brolgac -p brolga-rt` and
`cargo build --release -p brolgac --example link_with_library`.

A change is noticed when a test's program ends with another status, prints
something else than the unchanged build does, breaks a rule the test's peers record, or takes
longer than three times as long plus ten seconds. The tests are those of io/tls.rs, built
natively, cheapest first; the first that notices ends the entry. A setting is read once, at
the first use, so the settings tests start a program for each case of settings-cases.json.

A change whose program does not build stops the run, which exits 2: that says nothing about the
tests. Only an entry whose reason says that javac refuses it may fail javac.
"""

import argparse
import concurrent.futures
import json
import os
import pathlib
import queue
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import tomllib

import mutation_sites

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parents[1]
LIST = HERE / "mutations.toml"
FIXTURES = ROOT / "tests" / "fixtures"
# The settings io/tls.rs walks.
CASES = json.loads((HERE / "settings-cases.json").read_text())
# The test programs that live in the client's package.
PACKAGED = ("TlsAnswers", "TlsSettingsNames")
# The two files the library build compiles against the JDK's own java.base.
AGAINST_JDK = ("OpenSsl.java", "LibraryChoice.java")
# The reason of an entry that there is no program for.
REFUSED = "javac refuses it, so there is no such program"


def entries():
    return tomllib.loads(LIST.read_text())["mutation"] if LIST.exists() else []


def quoted(text):
    if "\n" in text and "'''" not in text and not text.endswith("'"):
        return "'''\n" + text + "'''"
    return json.dumps(text)


def write(listed):
    out = ["# One change to our TLS client each: see mutate.py. `noticed-by` names the first test that",
           "# failed with it; `reason` says why no program can see it.", ""]
    for entry in listed:
        out.append("[[mutation]]")
        for key in ("name", "file", "old", "new", "noticed-by", "reason"):
            if key in entry:
                out.append(f"{key} = {quoted(entry[key])}")
        out.append("")
    LIST.write_text("\n".join(out))


def uncovered(listed):
    have = {(e["file"], e["old"], e["new"]) for e in listed}
    return [site for site in mutation_sites.all_sites()
            if not any((site.path, site.old, new) in have for new in site.news)]


def stale(listed):
    """The entries whose old text is not in its file exactly once, or which change nothing."""
    sources, wrong = {}, []
    for entry in listed:
        source = sources.setdefault(entry["file"], (ROOT / entry["file"]).read_text())
        found = source.count(entry["old"])
        if found != 1:
            wrong.append(f"{entry['name']}: the old text stands {found} times in {entry['file']}")
        elif entry["old"] == entry["new"]:
            wrong.append(f"{entry['name']}: changes nothing")
    names = [e["name"] for e in listed]
    wrong += [f"{name}: listed twice" for name in sorted({n for n in names if names.count(n) > 1})]
    return wrong


def check(listed):
    wrong = stale(listed)
    wrong += [f"{site.name}: no entry ({site.path})" for site in uncovered(listed)]
    for line in wrong:
        print(line)
    print(f"{len(listed)} entries, {len(wrong)} faults in the list")
    return 1 if wrong else 0


# ---- building ----

def run(command, **options):
    done = subprocess.run(command, capture_output=True, text=True, errors="replace", **options)
    if done.returncode:
        sys.exit(f"{' '.join(map(str, command))}\n{done.stdout}{done.stderr}")
    return done


def readers(path):
    """The sources into whose classes javac copies this file's constants."""
    path = pathlib.Path(path)
    if path.name != "TlsConstants.java":
        return []
    return [other.relative_to(ROOT) for other in sorted((ROOT / path.parent).glob("*.java"))
            if other.name != path.name and path.stem in other.read_text()]


def javac(source, out, path, library):
    """javac over one changed source, as the library build compiles it. None, or its complaint."""
    command = ["javac", "-J-XX:TieredStopAtLevel=1", "-J-Xss4m", "-proc:none", "-nowarn",
               "-implicit:none", "--release", "25", "-d", str(out)]
    if pathlib.Path(path).name not in AGAINST_JDK:
        # The built library, so that no other source of it is read again.
        patched = f"{source.parents[len(pathlib.Path(path).parts) - 2]}:{library}"
        command += ["-Xprefer:source", "--patch-module", "java.base=" + patched]
        sources = [source] + [ROOT / other for other in readers(path)]
    else:
        # They name each other and are compiled together.
        sources = [source] + [ROOT / pathlib.Path(path).parent / other for other in AGAINST_JDK
                              if other != pathlib.Path(path).name]
    done = subprocess.run(command + [str(s) for s in sources], capture_output=True, text=True, errors="replace")
    return None if done.returncode == 0 else done.stderr


def changed_source(folder, entry_file, text):
    # jstdlib/a/b/C.java goes to folder/src/a/b/C.java.
    source = folder / "src" / pathlib.Path(*pathlib.Path(entry_file).parts[1:])
    shutil.rmtree(folder / "src", ignore_errors=True)
    source.parent.mkdir(parents=True)
    source.write_text(text)
    return source


class Build:
    """What every entry shares: the library, the test programs' classes and the stand-ins."""

    def __init__(self, folder, release):
        self.folder = folder
        self.brolgac = release / "brolgac"
        self.runtime = release / "libbrolga_rt.a"
        # Compiles a program from the library's class files and its own.
        self.linker = release / "examples" / "link_with_library"
        for needed in (self.brolgac, self.runtime, self.linker):
            if not needed.exists():
                sys.exit(f"{needed} is missing: see the top of mutate.py for what to build")
        self.library = folder / "library"
        run([self.brolgac, f"--build-stdlib={self.library}"])

    def compile_tests(self):
        folder = self.folder
        self.classes = {}
        https = ("HttpsRefusals", "HttpsRequests", "HttpsRules", "HttpsVerifiers", "HttpsPhases",
                 "HttpsFloor", "HttpsCallbacks", "HttpsKept", "HttpsDisabled", "HttpsSocks")
        for name, sources in {
                **{n: [FIXTURES / "Https.java"] for n in https},
                "TlsStandIn": [HERE / "TlsStandIn.java"], "TlsSignal": [HERE / "TlsSignal.java"],
                "TlsSequences": [HERE / "TlsSequences.java"],
                "TlsClient": [FIXTURES / "TlsClient.java", HERE / "TlsOracleFactory.java"],
                "TlsAlerts": [HERE / "TlsAlerts.java", HERE / "TlsOracleFactory.java"],
                "TlsSockets": [FIXTURES / "TlsSockets.java", HERE / "TlsOracleFactory.java"],
                **{n: [FIXTURES / f"{n}.java"] for n in
                   ("TlsLoader", "TlsCommonName", "TlsIdentities", "TlsFailures", "TlsStreams", "TlsBytes", "TlsSurface",
                    "TlsLocalPort", "TlsSettings", "TlsProtocols", "TlsFloor", "TlsApplicationProtocol", "TlsModes",
                    "TlsLateChoices")}}.items():
            self.classes[name] = folder / "classes" / name
            run(["javac", "-proc:none", "-nowarn", "-d", self.classes[name], *sources])
        for name in ("TlsBytes", "TlsClient", "TlsFailures", "TlsIdentities", "TlsLateChoices",
                     "TlsSurface"):
            self.classes[f"{name}Rules"] = self.classes[name]
        package = ROOT / "jstdlib/brolga/internal/tls"
        run(["javac", "-proc:none", "-nowarn", "-d", folder / "names-all",
             HERE / "TlsSettingsNames.java", package / "TlsSettings.java",
             package / "TlsConstants.java"])
        self.keep("TlsSettingsNames", folder / "names-all")
        # Run the loader fixture on the JVM with this worker's binding classes.
        run(["javac", "-proc:none", "-cp", self.library, "-d", folder / "homebrew",
             HERE / "Homebrew.java"])
        # TlsAnswers lives in the client's package; only its own classes go with the program.
        patch = folder / "patch" / "javax" / "net" / "ssl"
        patch.mkdir(parents=True)
        shutil.copy(ROOT / "jstdlib/javax/net/ssl/SSLSession.java", patch)
        engine = [f for f in package.glob("*.java")
                  if f.name not in ("TlsSocket.java", "TlsSocketFactory.java")]
        run(["javac", "-proc:none", "-nowarn", "--patch-module", f"java.base={folder / 'patch'}",
             "-d", folder / "answers-all", HERE / "TlsAnswers.java", *engine])
        self.keep("TlsAnswers", folder / "answers-all")
        self.stand_ins()
        # The OpenSSL configurations of the floor's cases.
        self.floor = []
        for number, (settings, _) in enumerate(CASES["floor"]):
            conf = None
            if settings is not None:
                conf = folder / f"floor-{number}.cnf"
                conf.write_text("openssl_conf = init\n[init]\nssl_conf = ssl\n[ssl]\n"
                                f"system_default = defaults\n[defaults]\n{settings}\n")
            self.floor.append(conf)

    def keep(self, name, compiled):
        """A test of the client's package: its own classes, without the sources it was built with."""
        self.classes[name] = self.folder / "classes" / name
        kept = self.classes[name] / "brolga" / "internal" / "tls"
        kept.mkdir(parents=True)
        for file in (compiled / "brolga/internal/tls").glob(f"{name}*"):
            shutil.copy(file, kept)

    # What the exception says for each folder of `stand_ins`, as in io/tls.rs.
    SAID = ("Cannot load libssl.so.4", "Cannot load libssl.so.4", "Unsupported libcrypto",
            "Unsupported libcrypto", "Unsupported libssl", "Unsupported libcrypto",
            "Cannot use system libssl", "Unsupported libssl", "Cannot load libssl.so.4",
            "Cannot load libssl.so.4")

    def cc(self, out, source, *flags):
        out.parent.mkdir(parents=True, exist_ok=True)
        run(["cc", "-shared", "-fPIC", "-O2", *flags, HERE / source, "-o", out])

    def stand_ins(self):
        folder = self.folder
        for side, source in (("sim", "standin.c"), ("fake", "answers.c")):
            self.cc(folder / side / "libssl.so.4", source, "-lpthread")
            shutil.copy(folder / side / "libssl.so.4", folder / side / "libcrypto.so.4")
        self.cc(folder / "resolver.so", "resolver.c", "-ldl")
        self.cc(folder / "full.so", "alerts-full.c", "-ldl")
        self.cc(folder / "socketio.so", "socketio.c", "-ldl", "-lpthread")
        # The libraries the loader must refuse, as in io/tls.rs.
        self.unusable = []

        def stub(name, library, *flags):
            self.cc(folder / "loader" / name / library, "library-stub.c", *map(str, flags))

        def place(name):
            (folder / "loader" / name).mkdir(parents=True, exist_ok=True)
            self.unusable.append(folder / "loader" / name)
            return folder / "loader" / name

        (place("invalid") / "libssl.so.4").write_bytes(b"invalid library")
        alone = place("alone")
        stub("alone", "libcrypto.so.4", "-Wl,-soname,libcrypto.so.4")
        stub("alone", "libssl.so.4", "-Wl,--no-as-needed", alone / "libcrypto.so.4")
        (alone / "libcrypto.so.4").unlink()
        place("no-text")
        for library in ("libssl.so.4", "libcrypto.so.4"):
            stub("no-text", library, "-DTEST_TEXT=0")
        place("other")
        for library in ("libssl.so.4", "libcrypto.so.4"):
            stub("other", library, '-DTEST_TEXT="LibreSSL 4.0"')
        for ssl, crypto in ((2, 4), (4, 2), (4, 4), (5, 4)):
            name = f"major-{ssl}-{crypto}"
            place(name)
            stub(name, "libssl.so.4", f"-DTEST_MAJOR={ssl}")
            stub(name, "libcrypto.so.4", f"-DTEST_MAJOR={crypto}")
        place("no-descriptors")
        place("unresolved")
        for library in ("libssl.so.4", "libcrypto.so.4"):
            stub("unresolved", library, "-DTEST_UNRESOLVED")


# Loopback connections leave their port taken for a minute, and a test that binds a local port
# then fails on its own: no program starts while more than this many are waiting.
CALM = 8000


def waiting_sockets():
    fields = pathlib.Path("/proc/net/sockstat").read_text().split("TCP:")[1].split("\n")[0].split()
    return int(fields[fields.index("tw") + 1])


def calm():
    until = time.monotonic() + 120
    while waiting_sockets() > CALM and time.monotonic() < until:
        time.sleep(1)


# ---- one worker ----

class Noticed(Exception):
    pass


class Broken(Exception):
    """There is no program to judge, so the run has no verdict for the entry."""


class Peers:
    """A loopback peer script with its certificates, started once for a worker."""

    def __init__(self, script, certs):
        self.certs = certs
        self.process = subprocess.Popen([sys.executable, HERE / script, certs],
                                        stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                        stderr=subprocess.DEVNULL, text=True,
                                        env=dict(os.environ, TLS_PEER_ABORT="1"))
        self.ports = json.loads(self.process.stdout.readline())

    def forget(self):
        """Removes what the peers wrote down about an earlier program."""
        for pattern in ("leaked", "invalid-payload", "*.input", "*.evidence", "operation-results"):
            for file in self.certs.glob(pattern):
                file.unlink()

    def stop(self):
        self.process.kill()
        self.process.wait()


class Worker:
    def __init__(self, build, number, baseline):
        self.build, self.baseline = build, baseline
        self.folder = build.folder / f"worker-{number}"
        self.folder.mkdir()
        self.library = self.folder / "library"
        shutil.copytree(build.library, self.library, copy_function=os.link)
        self.peers = {}

    def peer(self, script):
        if script not in self.peers:
            certs = self.folder / f"certs-{script.removesuffix('.py')}"
            self.peers[script] = Peers(script, certs)
            if script == "servers.py":
                for step in (["-importcert", "-noprompt", "-file", certs / "root.pem"],
                             ["-delete", "-noprompt"]):
                    run(["keytool", *step, "-alias", "gone", "-storepass", "changeit",
                         "-storetype", "PKCS12", "-keystore", certs / "empty.p12"])
        self.peers[script].forget()
        return self.peers[script]

    def stop(self):
        for peers in self.peers.values():
            peers.stop()

    def replace(self, entry):
        """Puts the changed class in this worker's library; gives back what undoes it."""
        path = pathlib.Path(entry["file"])
        source_text = (ROOT / path).read_text().replace(entry["old"], entry["new"], 1)
        source = changed_source(self.folder, path, source_text)
        out = self.folder / "changed"
        shutil.rmtree(out, ignore_errors=True)
        complaint = javac(source, out, entry["file"], self.build.library)
        if complaint:
            if entry.get("reason") == REFUSED:
                return None
            raise Broken(f"javac refuses it:\n{complaint[-3000:]}")
        package = pathlib.Path(*path.parts[1:-1])
        stems = [path.stem] + [other.stem for other in readers(path)]
        mine = re.compile(f"({'|'.join(map(re.escape, stems))})" + r"(\$.*)?\.class")
        touched = [f.name for f in (self.library / package).iterdir() if mine.fullmatch(f.name)]
        for name in touched:
            (self.library / package / name).unlink()
        made = [f.name for f in (out / package).iterdir() if mine.fullmatch(f.name)]
        for name in made:
            shutil.copy(out / package / name, self.library / package / name)
        assert set(made) == set(touched), (entry["name"], made, touched)

        def undo():
            for name in made:
                (self.library / package / name).unlink()
            for name in touched:
                os.link(self.build.library / package / name, self.library / package / name)

        return undo

    def program(self, name):
        """Links the test's program against this worker's library, once for an entry."""
        if name not in self.programs:
            out = self.folder / name
            # Linked from the class files: an index would keep the unchanged library's facts.
            main = f"brolga/internal/tls/{name}" if name in PACKAGED else name
            command = [self.build.linker, self.library, self.build.classes[name], main,
                       self.build.runtime, out]
            try:
                done = subprocess.run(command, capture_output=True, text=True, errors="replace",
                                      timeout=300)
            except subprocess.TimeoutExpired:
                raise Broken(f"the build of {name} does not end")
            if done.returncode:
                raise Broken(f"{name} does not build:\n{done.stderr[-3000:]}")
            self.programs[name] = out
        return self.programs[name]

    def execute(self, key, command, environment, limit=None):
        """Runs one program; its status and output must be those of the unchanged build."""
        expected = self.baseline.get(key)
        limit = limit or (expected[2] * 3 + 10 if expected else 120)
        started = time.monotonic()
        # A preloaded library goes to the program alone, not to what starts it.
        environment = dict(environment)
        preload = environment.pop("LD_PRELOAD", None)
        if preload:
            command = ["env", f"LD_PRELOAD={preload}", *command]
        # A core limit of one byte skips the core pipe on an abort.
        process = subprocess.Popen(
            ["prlimit", "--core=1:1", *map(str, command)], cwd=self.folder,
            env=dict(os.environ, **environment), stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE, stderr=subprocess.PIPE, start_new_session=True)
        try:
            out, err = process.communicate(timeout=limit)
        except subprocess.TimeoutExpired:
            os.killpg(process.pid, signal.SIGKILL)
            process.communicate()
            raise Noticed(f"{key} (no end)")
        seen = (process.returncode, out.decode(errors="replace"), time.monotonic() - started)
        if expected is None:
            if seen[0] != 0:
                sys.exit(f"the unchanged build fails {key}: {seen[0]}\n{seen[1]}{err.decode()}")
            self.baseline[key] = seen
        elif seen[:2] != expected[:2]:
            if self.build.show:
                lines = zip(seen[1].splitlines() + [""], expected[1].splitlines() + [""])
                differs = next(((a, b) for a, b in lines if a != b), None)
                print(f"{key}: status {seen[0]}, first difference {differs}\n"
                      f"{err.decode(errors='replace')[-1500:]}", flush=True)
            raise Noticed(key)

    # ---- the tests, as io/tls.rs runs them ----

    def test_standin(self):
        for failing in ("SSL_accept", "SSL_CTX_new", "SSL_new", "BIO_new_bio_pair"):
            self.execute(f"stand-in serving {failing}", [self.program("TlsStandIn"), "serving", failing],
                         {"LD_LIBRARY_PATH": str(self.build.folder / "sim")})
        self.execute("stand-in", [self.program("TlsStandIn"), "fixed"],
                     {"LD_LIBRARY_PATH": str(self.build.folder / "sim")})

    def test_answers(self):
        program = self.program("TlsAnswers")
        base = {"LD_LIBRARY_PATH": str(self.build.folder / "fake")}
        self.execute("TlsAnswers", [program], base)
        self.execute("TlsAnswers first use", [program, "first use"], base)
        self.execute("TlsAnswers lax context", [program], dict(base, TLS_FAKE_LAX="1"))
        for cap in ("tls12", "future"):
            self.execute(f"TlsAnswers context {cap}", [program], dict(base, TLS_FAKE_CAP=cap))
        for variable, value, step in (
                ("TLS_FAKE_FAIL", "SSL_CTX_new", "creating the default context"),
                ("TLS_FAKE_FAIL", "paths", "loading default trusted roots"),
                ("TLS_FAKE_FAIL", "min", "setting the minimum protocol"),
                ("TLS_FAKE_FAIL", "max", "setting the maximum protocol"),
                ("TLS_FAKE_TEXT", "LibreSSL 4.0.0", "Unsupported libcrypto"),
                ("TLS_FAKE_MAJOR", "5", "Unsupported libcrypto")):
            key = f"TlsAnswers {variable}={value}"
            self.execute(key, [program, step], dict(base, **{variable: value}))
            self.execute(f"{key} quiet", [program, step],
                         dict(base, TLS_FAKE_QUIET="1", **{variable: value}))

    def test_loader(self):
        with tempfile.TemporaryDirectory(dir=self.folder) as opt:
            self.execute("Homebrew", ["java", "--enable-native-access=ALL-UNNAMED", "-cp",
                         f"{self.build.folder / 'homebrew'}:{self.library}",
                         "brolga.internal.tls.Homebrew", opt], {})
        program = self.program("TlsLoader")
        for folder, said in zip(self.build.unusable, self.build.SAID, strict=True):
            extra = [folder.name] if folder.name == "no-descriptors" else []
            self.execute(f"TlsLoader {folder.name}", [program, said, folder, *extra],
                         {"LD_LIBRARY_PATH": str(folder)})

    def test_names(self):
        self.execute("TlsSettingsNames", [self.program("TlsSettingsNames")], {})

    def test_settings(self):
        program = self.program("TlsSettings")
        for kind, before in (("system", []), ("security", ["security"])):
            for row in CASES[f"{kind}_refused"] + CASES[f"{kind}_accepted"]:
                name, value = row[:2]
                self.execute(f"TlsSettings {kind} {name}={value}", [program, *before, name, value], {})
        self.execute("TlsSettings nothing set", [program], {})
        for option in ("-Djavax.net.ssl.trustStore=store", "-Djdk.tls.client.protocols=TLSv1.2"):
            self.execute(f"TlsSettings {option}", [program], {"JAVA_TOOL_OPTIONS": option})

    def floor_ports(self):
        peers = self.peer("floor-server.py")
        return peers, {"SSL_CERT_FILE": str(peers.certs / "root.pem")}

    def test_protocols(self):
        peers, base = self.floor_ports()
        base.update({f"TLS_{n.upper()}_PORT": str(peers.ports[n]) for n in ("both", "tls12", "tls13")})
        for value in CASES["protocols"]:
            self.execute(f"TlsProtocols {value!r}",
                         [self.program("TlsProtocols"), *([] if value is None else [value])], base)

    def test_floor(self):
        peers, base = self.floor_ports()
        servers = [f"{n}:{peers.ports[n]}" for n in ("tls11", "tls12", "tls13", "short")]
        for number, conf in enumerate(self.build.floor):
            environment = base if conf is None else dict(base, OPENSSL_CONF=str(conf))
            self.execute(f"TlsFloor {number}", [self.program("TlsFloor"), *servers], environment)

    def against(self, name, script, **environment):
        peers = self.peer(script)
        environment.update({f"TLS_{n.upper()}_PORT": str(p) for n, p in peers.ports.items()})
        environment["SSL_CERT_FILE"] = str(peers.certs / "root.pem")
        self.execute(name, [self.program(name)], environment)
        if (peers.certs / "leaked").exists():
            raise Noticed(f"{name} (a refused peer got data)")

    def test_identities(self):
        self.against("TlsIdentities", "identity-server.py")
        self.against("TlsIdentitiesRules", "identity-server.py")

    def test_failures(self):
        self.against("TlsFailures", "failure-server.py")
        self.against("TlsFailuresRules", "failure-server.py")

    def test_streams(self):
        self.against("TlsStreams", "failure-server.py")

    def test_bytes(self):
        self.against("TlsBytes", "failure-server.py")
        self.against("TlsBytesRules", "failure-server.py")
        peers = self.peers["failure-server.py"]
        base = {"TLS_ECHO_ONLY": "1", "TLS_ECHO_PORT": str(peers.ports["echo"]),
                "SSL_CERT_FILE": str(peers.certs / "root.pem"),
                "LD_PRELOAD": str(self.build.folder / "socketio.so")}
        for variable, value in (("TLS_SHORT", "7"), ("TLS_SIGNALS", "1")):
            self.execute(f"TlsBytes {variable}", [self.program("TlsBytes")],
                         dict(base, **{variable: value}))

    def test_alerts(self):
        self.execute("TlsAlerts", [sys.executable, "-B", HERE / "alerts.py", "--program",
                                   self.program("TlsAlerts")], {})

    def test_sequences(self):
        peers = self.peer("sequences.py")
        self.execute("TlsSequences", [self.program("TlsSequences"), "1", "160"], {
            "TLS_CONTROL_PORT": str(peers.ports["control"]),
            "SSL_CERT_FILE": str(peers.certs / "root.pem")})

    def test_surface(self):
        self.execute("TlsLocalPort", [self.program("TlsLocalPort")], {
            "LD_PRELOAD": str(self.build.folder / "socketio.so"), "TLS_LOCAL_PORT": "1"})
        self.against("TlsSurface", "failure-server.py")
        self.against("TlsSurfaceRules", "failure-server.py")

    def test_application_protocol(self):
        self.against("TlsApplicationProtocol", "failure-server.py")

    def test_modes(self):
        self.against("TlsModes", "failure-server.py")

    def test_late_choices(self):
        self.against("TlsLateChoices", "failure-server.py")
        peers = self.peers["failure-server.py"]
        environment = {f"TLS_{n.upper()}_PORT": str(p) for n, p in peers.ports.items()}
        environment["SSL_CERT_FILE"] = str(peers.certs / "root.pem")
        self.execute("TlsLateChoices first", [self.program("TlsLateChoices"), "first"], environment)
        self.execute("TlsLateChoices preset", [self.program("TlsLateChoicesRules"), "preset"], environment)
        configuration = self.folder / "anonymous.cnf"
        configuration.write_text("openssl_conf = init\n[init]\nssl_conf = ssl\n[ssl]\n"
                                 "system_default = system\n[system]\nCipherString = ALL:@SECLEVEL=0\n")
        verdicts = peers.certs / "anonymous"
        verdicts.unlink(missing_ok=True)
        self.against("TlsLateChoicesRules", "failure-server.py", OPENSSL_CONF=str(configuration))
        if set(verdicts.read_text().split()) != {"refused"}:
            raise Noticed("TlsLateChoicesRules (an anonymous client was answered)")

    def test_https(self):
        for name in ("HttpsRefusals", "HttpsRequests", "HttpsRules", "HttpsVerifiers",
                     "HttpsPhases", "HttpsCallbacks", "HttpsKept", "HttpsDisabled", "HttpsSocks"):
            self.against(name, "https-server.py")
        peers = self.peers["https-server.py"]
        # Once more with a socket that never has room for a goodbye.
        environment = {f"TLS_{n.upper()}_PORT": str(p) for n, p in peers.ports.items()}
        environment["SSL_CERT_FILE"] = str(peers.certs / "root.pem")
        environment["LD_PRELOAD"] = str(self.build.folder / "full.so")
        peers.forget()
        self.execute("HttpsPhases no-room", [self.program("HttpsPhases")], environment)
        # And with a kernel that takes few bytes of each send, so that no write may give up.
        environment.update(LD_PRELOAD=str(self.build.folder / "socketio.so"), TLS_SHORT="1000")
        peers.forget()
        self.execute("HttpsRequests short", [self.program("HttpsRequests")], environment)
        base = {"TLS_CONTROL_PORT": str(peers.ports["control"]),
                "SSL_CERT_FILE": str(peers.certs / "root.pem")}
        for bound, left_out in (("MinProtocol = TLSv1.3", "TLSv1.2"),
                                ("MaxProtocol = TLSv1.2", "TLSv1.3")):
            conf = self.folder / f"https-{left_out}.cnf"
            conf.write_text("openssl_conf = init\n[init]\nssl_conf = ssl\n[ssl]\n"
                            f"system_default = defaults\n[defaults]\n{bound}\n")
            self.execute(f"HttpsFloor {left_out}", [self.program("HttpsFloor"), left_out],
                         dict(base, OPENSSL_CONF=str(conf)))

    def test_client(self):
        peers = self.peer("servers.py")
        program = self.program("TlsClient")
        rules = self.program("TlsClientRules")
        cases = ",".join(f"{n}:{p}" for n, p in peers.ports.items())
        preload = {"LD_PRELOAD": str(self.build.folder / "resolver.so")}
        for name, binary in (("TlsClient", program), ("TlsClientRules", rules)):
            self.execute(name, [binary], dict(
                preload, TLS_CASES=cases, SSL_CERT_FILE=str(peers.certs / "root.pem")))
        missing = str(self.folder / "missing")
        self.execute("TlsClient no roots", [program], dict(
            preload, TLS_CASES=f"no-roots:{peers.ports['good']}", SSL_CERT_FILE=missing,
            SSL_CERT_DIR=missing))
        for name in ("address-international", "string-international", "unconnected-international",
                     "layered-international", "empty-name"):
            seen = peers.certs / f"{name}.input"
            if seen.exists() and seen.read_text():
                raise Noticed(f"TlsClient ({name} got handshake bytes)")

    def test_sockets(self):
        peers = self.peer("socket-server.py")
        ports = peers.ports
        self.execute("TlsSockets", [self.program("TlsSockets")], {
            "SSL_CERT_FILE": str(peers.certs / "root.pem"),
            "TLS_SOCKET_OBSERVATIONS": str(peers.certs / "operation-results"),
            "TLS_NORMAL_PORT": str(ports["normal"]), "TLS_SILENT_PORT": str(ports["silent"]),
            "TLS_DUPLEX_PORT": str(ports["duplex"]), "TLS_12_PORT": str(ports["tls12"])})
        if (peers.certs / "invalid-payload").exists():
            raise Noticed("TlsSockets (writes interleaved or repeated)")

    def test_signals(self):
        peers = self.peer("socket-server.py")
        program = self.program("TlsSignal")
        for mode, port in (("handshake", "silent"), ("read", "normal")):
            child = subprocess.Popen(
                ["prlimit", "--core=1:1", program, mode, str(peers.ports[port])],
                env=dict(os.environ, SSL_CERT_FILE=str(peers.certs / "root.pem")),
                stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
            try:
                ready = child.stdout.readline()
                time.sleep(0.2)
                child.send_signal(signal.SIGTERM)
                out, err = child.communicate(timeout=60)
                if ready != "ready\n" or out != "hook\n" or err or child.returncode not in (
                        -signal.SIGTERM, 128 + signal.SIGTERM):
                    raise Noticed(f"TlsSignal {mode}")
            except subprocess.TimeoutExpired:
                raise Noticed(f"TlsSignal {mode} (no end)")
            finally:
                if child.poll() is None:
                    child.kill()
                    child.communicate()

    def test_common_name(self):
        peers = self.peer("common-name-server.py")
        environment = {f"TLS_{n.upper()}_PORT": str(p) for n, p in peers.ports.items()}
        environment["SSL_CERT_FILE"] = str(peers.certs / "root.pem")
        environment["LD_PRELOAD"] = str(self.build.folder / "resolver.so")
        self.execute("TlsCommonName", [self.program("TlsCommonName")], environment)
        if (peers.certs / "leaked").exists():
            raise Noticed("TlsCommonName (a refused peer got a request)")

    # The identity walk makes thousands of connections, so only what the others pass reaches it.
    # The first CHEAP tests run one program a few times; an entry with a reason stops after them.
    TESTS = (test_standin, test_answers, test_names, test_loader, test_streams, test_failures,
             test_surface, test_application_protocol, test_modes,
             test_late_choices, test_common_name, test_https, test_alerts, test_bytes, test_sockets, test_client, test_signals, test_protocols,
             test_floor, test_settings, test_identities, test_sequences)
    CHEAP = 3

    def judge(self, entry):
        """What noticed the entry, or None. A test notices when the changed build fails it twice."""
        undo = None
        self.programs = {}
        try:
            undo = self.replace(entry)
            if undo is None:
                return None
            # An entry with a reason runs every test to its end; --all asks for that.
            tests = self.TESTS[:self.CHEAP] if "reason" in entry and not self.build.everything else self.TESTS
            # Only the https programs link the HTTP clients.
            if not entry["file"].startswith(("jstdlib/brolga/internal/tls/", "jstdlib/javax/",
                                             "jstdlib/java/net/InetAddress",
                                             "jstdlib/java/net/Socket")):
                tests = (Worker.test_https,)
            for test in tests:
                calm()
                try:
                    test(self)
                except Noticed:
                    calm()
                    test(self)
        except Noticed as noticed:
            return str(noticed)
        except Broken as broken:
            raise Broken(f"{entry['name']}: {broken}")
        finally:
            if undo:
                undo()
        return None


def release_dir(given):
    target = pathlib.Path(os.environ.get("CARGO_TARGET_DIR", ROOT / "target"))
    return pathlib.Path(given) if given else target / "release"


def mutate(listed, options):
    chosen = [e for e in listed if not options.only or re.search(options.only, e["name"])]
    if options.part:
        number, parts = map(int, options.part.split("/"))
        chosen = chosen[number - 1::parts]
    started = time.monotonic()
    with tempfile.TemporaryDirectory() as scratch:
        build = Build(pathlib.Path(scratch), release_dir(options.release_dir))
        build.show = options.show
        build.everything = options.all
        build.compile_tests()
        baseline = {}
        # The unchanged build sets what each test must print, before any change is judged.
        first = Worker(build, "unchanged", baseline)
        first.programs = {}
        try:
            for test in Worker.TESTS:
                test(first)
        except (Noticed, Broken) as failed:
            sys.exit(f"the unchanged build fails {failed}")
        finally:
            first.stop()
        print(f"the unchanged build passes every test ({time.monotonic() - started:.0f} s)",
              flush=True)
        workers = queue.Queue()
        all_workers = [Worker(build, n, baseline) for n in range(options.jobs)]
        for worker in all_workers:
            workers.put(worker)

        def one(entry):
            worker = workers.get()
            try:
                return entry, worker.judge(entry)
            finally:
                workers.put(worker)

        results = {}
        if options.resume and pathlib.Path(options.results).exists():
            results = json.loads(pathlib.Path(options.results).read_text())
            chosen = [e for e in chosen if e["name"] not in results]
        total = len(results) + len(chosen)
        try:
            with concurrent.futures.ThreadPoolExecutor(options.jobs) as pool:
                futures = [pool.submit(one, entry) for entry in chosen]
                for done in concurrent.futures.as_completed(futures):
                    try:
                        entry, noticed = done.result()
                    except Broken as broken:
                        # Nothing is recorded; --resume goes on from --results.
                        pool.shutdown(cancel_futures=True)
                        print(f"error: {broken}", flush=True)
                        return 2
                    results[entry["name"]] = noticed
                    print(f"{len(results)}/{total} {entry['name']}: {noticed or 'NOTHING'}",
                          flush=True)
                    if options.results:
                        pathlib.Path(options.results).write_text(json.dumps(results, indent=0))
        finally:
            for worker in all_workers:
                worker.stop()
    counts = {}
    for noticed in results.values():
        key = noticed.split()[0] if noticed else "nothing"
        counts[key] = counts.get(key, 0) + 1
    print(f"{len(results)} changes in {time.monotonic() - started:.0f} s; noticed by: "
          + ", ".join(f"{k} {v}" for k, v in sorted(counts.items(), key=lambda i: -i[1])))
    if options.record:
        for entry in listed:
            if entry["name"] in results:
                noticed = results[entry["name"]]
                entry.pop("noticed-by", None)
                if noticed:
                    entry["noticed-by"] = noticed
                    entry.pop("reason", None)
        write(listed)
    # An entry with a reason may stay unnoticed; any other is a gap in the tests.
    gaps = [e["name"] for e in listed
            if e["name"] in results and not results[e["name"]] and "reason" not in e]
    for name in gaps:
        print("unnoticed and without a reason:", name)
    return 1 if gaps else 0


def sync(listed, options):
    for line in stale(listed):
        print("dropped:", line)
    sources = {e["file"]: (ROOT / e["file"]).read_text() for e in listed}
    listed[:] = [e for e in listed
                 if sources[e["file"]].count(e["old"]) == 1 and e["old"] != e["new"]]
    missing = uncovered(listed)
    with tempfile.TemporaryDirectory() as scratch:
        folder = pathlib.Path(scratch)
        library = folder / "library"
        run([release_dir(options.release_dir) / "brolgac", f"--build-stdlib={library}"])

        def choose(numbered):
            number, site = numbered
            place = folder / str(number)
            complaint = None
            for new in site.news:
                text = (ROOT / site.path).read_text().replace(site.old, new, 1)
                source = changed_source(place, site.path, text)
                complaint = javac(source, place / "out", site.path, library)
                if complaint is None:
                    return site, new, True, None
            return site, site.news[0], False, complaint

        with concurrent.futures.ThreadPoolExecutor(options.jobs) as pool:
            chosen = list(pool.map(choose, enumerate(missing)))
    names = {e["name"] for e in listed}
    for site, new, compiles, complaint in chosen:
        if not compiles:
            said = next((l for l in complaint.splitlines() if "error:" in l), complaint[:200])
            print(f"refused: {site.name}: {said.split('error:')[-1].strip()}")
        name, number = site.name, 1
        while name in names:
            number += 1
            name = f"{site.name}.{number}"
        names.add(name)
        entry = {"name": name, "file": site.path, "old": site.old, "new": new}
        if not compiles:
            entry["reason"] = REFUSED
        listed.append(entry)
    order = list(mutation_sites.SUBJECTS) + ["jstdlib/brolga/internal/tls/TlsConstants.java"]
    # Entries of files that nothing walks are written by hand and stay at the end.
    listed.sort(key=lambda e: order.index(e["file"]) if e["file"] in order else len(order))
    write(listed)
    refused = sum(not compiles for _, _, compiles, _ in chosen)
    print(f"added {len(chosen)} entries, {refused} of which javac refuses")


def main():
    parser = argparse.ArgumentParser(description=__doc__,
                                     formatter_class=argparse.RawTextHelpFormatter)
    for flag in ("--check", "--uncovered", "--sync", "--record"):
        parser.add_argument(flag, action="store_true")
    parser.add_argument("--jobs", type=int, default=1)
    parser.add_argument("--all", action="store_true",
                        help="try the entries that have a reason against every test, not the cheap ones")
    parser.add_argument("--only")
    parser.add_argument("--part", help="I/N: every Nth entry, from the Ith")
    parser.add_argument("--results", help="write what noticed each entry here, as JSON")
    parser.add_argument("--resume", action="store_true",
                        help="keep what --results already holds and run the rest")
    parser.add_argument("--survivors")
    parser.add_argument("--show", action="store_true", help="print how a noticing program differed")
    parser.add_argument("--release-dir")
    options = parser.parse_args()
    listed = entries()
    # The tests set these themselves where a case needs one.
    for name in ("OPENSSL_CONF", "JAVA_TOOL_OPTIONS"):
        os.environ.pop(name, None)
    if options.check:
        return check(listed)
    if options.uncovered:
        for site in uncovered(listed):
            print(f"{site.name} ({site.path}): {site.candidates[0]!r}\n{site.old}\n")
        return 0
    if options.sync:
        sync(listed, options)
        return 0
    if options.survivors:
        results = json.loads(pathlib.Path(options.survivors).read_text())
        for entry in listed:
            if entry["name"] in results and not results[entry["name"]] and "reason" not in entry:
                print(f"== {entry['name']}\n{entry['old']}\n-- new:\n{entry['new']}")
        return 0
    wrong = stale(listed)
    if wrong:
        sys.exit("\n".join(wrong))
    return mutate(listed, options)


if __name__ == "__main__":
    sys.exit(main())
