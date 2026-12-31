#!/usr/bin/env python3
"""Puts x509-limbo cases in front of TlsLimbo, compiled by brolgac.

limbo.py fetch [--cache DIR]
limbo.py path
limbo.py run CASES.json --brolgac PATH --out RESULTS.json [--only REGEX] [--peer keyed|unsigned] [--jvm]
limbo.py sample CASES.json --results KEYED.json UNSIGNED.json --out SAMPLE.json
limbo.py check SAMPLE.json --program EXE

With --jvm, `run` also asks the JVM and writes its answers to the file --out names. Keep that file
out of the repository.
"""
import argparse
import base64
import collections
import concurrent.futures
import datetime
import hashlib
import json
import os
import pathlib
import re
import socket
import ssl
import struct
import subprocess
import sys
import tempfile
import threading
import urllib.request

HERE = pathlib.Path(__file__).resolve().parent
sys.path.append(str(HERE.parents[1] / "scripts" / "guards"))
import corpus_lib  # noqa: E402

# x509-limbo (Apache-2.0) is fetched, not checked in: its certificates come with private keys.
COMMIT = "815c1fbd1e84768bfb7d4b830f358a3e234a0901"
SHA256 = "5251fb2c621b3d3e46fb2ed618ee4a93097751479eb2d234306d487d99fac540"
URL = f"https://raw.githubusercontent.com/C2SP/x509-limbo/{COMMIT}/limbo.json"
# For cases that name no time: just after the collection's newest certificates were made.
DEFAULT_TIME = "2026-01-19T17:26:00+00:00"
PART = 1200
# Cases the sample always holds.
KEPT = [
    "rfc5280::validity::expired-root", "rfc5280::validity::notafter-exact",
    "rfc5280::root-and-intermediate-swapped", "cve::cve-2025-61727", "webpki::san::no-san",
    "webpki::san::wildcard-embedded-leftmost-san", "rfc5280::san::underscore-dns",
    "bettertls::nameconstraints::tc736", "bettertls::pathbuilding::tc2",
]


def ders(pem):
    return [base64.b64decode(body) for body in
            re.findall(r"-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----", pem, re.S)]


def unshown(case, peer):
    """Why a case cannot be put in front of the client, or None."""
    if case["validation_kind"] != "SERVER":
        return "client certificate case"
    if not case["expected_peer_name"]:
        return "no peer name"
    if case["expected_peer_name"]["kind"] not in ("DNS", "IP"):
        return "peer name is no DNS name or address"
    if peer == "keyed" and not case["peer_certificate_key"]:
        return "no key"
    return None


# DER object identifiers of the key types, as they stand in a SubjectPublicKeyInfo.
KEY_TYPES = [
    (bytes.fromhex("06072a8648ce3d0201"), 0xC02B, 0x0403),  # EC
    (bytes.fromhex("06092a864886f70d010101"), 0xC02F, 0x0804),  # RSA
    (bytes.fromhex("06032b6570"), 0xC02B, 0x0807),  # Ed25519
]


def exactly(sock, count):
    data = b""
    while len(data) < count:
        chunk = sock.recv(count - len(data))
        if not chunk:
            raise ConnectionError("ended")
        data += chunk
    return data


def record(sock):
    head = exactly(sock, 5)
    return head[0], exactly(sock, int.from_bytes(head[3:], "big"))


def message(kind, body):
    return bytes([kind]) + len(body).to_bytes(3, "big") + body


def unsigned_peer(sock, case):
    """A TLS 1.2 server's first flight with the case's certificates and a signature of nothing.

    A client that accepts the chain and the name goes on to refuse the signature, with the alert
    decrypt_error or its own; one that refuses the certificates never gets there. It needs no key.
    Returns the number of the alert the client sent, or None."""
    chain = ders(case["peer_certificate"])[:1]
    for pem in case["untrusted_intermediates"]:
        chain += ders(pem)
    # The leaf's own key type: an issuer's signature identifier differs from a key identifier.
    found = [(chain[0].find(oid), suite, scheme) for oid, suite, scheme in KEY_TYPES if oid in chain[0]]
    _, suite, scheme = min(found) if found else (0, 0xC02B, 0x0403)
    kind, hello = record(sock)
    assert kind == 22 and hello[0] == 1
    extensions = bytes.fromhex("ff01000100" "000b00020100")
    if bytes.fromhex("00170000") in hello:
        extensions += bytes.fromhex("00170000")
    server_hello = (b"\x03\x03" + bytes(range(32)) + b"\x00" + suite.to_bytes(2, "big") + b"\x00"
                    + len(extensions).to_bytes(2, "big") + extensions)
    listed = b"".join(len(der).to_bytes(3, "big") + der for der in chain)
    # The base point of secp256r1: any valid point does.
    point = bytes.fromhex("04"
                          "6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296"
                          "4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5")
    signature = bytes(256) if suite == 0xC02F else (
        bytes(64) if scheme == 0x0807 else bytes.fromhex("3006020101020101"))
    exchange = (b"\x03\x00\x17" + bytes([len(point)]) + point + scheme.to_bytes(2, "big")
                + len(signature).to_bytes(2, "big") + signature)
    flight = (message(2, server_hello) + message(11, len(listed).to_bytes(3, "big") + listed)
              + message(12, exchange) + message(14, b""))
    for at in range(0, len(flight), 16384):
        part = flight[at:at + 16384]
        sock.sendall(b"\x16\x03\x03" + len(part).to_bytes(2, "big") + part)
    while True:
        kind, body = record(sock)
        if kind == 21:
            return body[1]


class Peer:
    """The server side of one client process."""

    def __init__(self, folder, cases, peer):
        self.folder, self.cases, self.peer = folder, cases, peer
        self.notes = {}
        self.clock = folder / "clock"
        self.clock.write_bytes(bytes(8))
        self.listener = socket.socket()
        self.listener.bind(("127.0.0.1", 0))
        self.listener.listen(16)
        self.port = self.listener.getsockname()[1]
        threading.Thread(target=self.serve, daemon=True).start()

    def serve(self):
        while True:
            try:
                sock, _ = self.listener.accept()
            except OSError:
                return
            with sock:
                sock.settimeout(60)
                try:
                    self.one(sock)
                except (OSError, ssl.SSLError, ValueError) as failed:
                    self.notes.setdefault(self.current, {})["server"] = str(failed)

    def one(self, sock):
        line = b""
        while not line.endswith(b"\n"):
            line += exactly(sock, 1)
        self.current = line.decode().strip()
        case = self.cases[self.current]
        note = self.notes[self.current] = {}
        wanted = datetime.datetime.fromisoformat(case["validation_time"] or DEFAULT_TIME)
        epoch = datetime.datetime(1970, 1, 1, tzinfo=datetime.timezone.utc)
        with self.clock.open("r+b") as clock:
            clock.write(struct.pack("=q", (wanted - epoch) // datetime.timedelta(microseconds=1) * 1000))
        if self.peer == "unsigned":
            sock.sendall(b"+")
            note["alert"] = unsigned_peer(sock, case)
            return
        chain, key = self.folder / "chain.pem", self.folder / "leaf.key"
        chain.write_text("\n".join([case["peer_certificate"], *case["untrusted_intermediates"]]))
        key.write_text(case["peer_certificate_key"])
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.set_ciphers("ALL:@SECLEVEL=0")
        context.minimum_version = ssl.TLSVersion.TLSv1_2
        if os.environ.get("TLS_LIMBO_12"):
            context.maximum_version = ssl.TLSVersion.TLSv1_2
        try:
            context.load_cert_chain(str(chain), str(key))
        except (ssl.SSLError, ValueError) as failed:
            note["unloadable"] = str(failed)
            sock.sendall(b"-")
            return
        sock.sendall(b"+")
        incoming, outgoing = ssl.MemoryBIO(), ssl.MemoryBIO()
        engine = context.wrap_bio(incoming, outgoing, server_side=True)

        def flush():
            wire = outgoing.read()
            if wire:
                if wire[0] == 0x16:
                    note["presented"] = True
                sock.sendall(wire)
        try:
            while True:
                try:
                    engine.do_handshake()
                    flush()
                    break
                except ssl.SSLWantReadError:
                    flush()
                    data = sock.recv(65536)
                    if not data:
                        return
                    note["hello"] = True
                    incoming.write(data)
        except ssl.SSLError:
            flush()
            raise
        while sock.recv(65536):
            pass


def run_part(folder, cases, ids, peer, command, env):
    """Runs one client over `ids`, again after a case that ended or hung it."""
    results, left = {}, list(ids)
    server = Peer(folder, cases, peer)
    while left:
        listing = folder / "cases.tsv"
        listing.write_text("".join(f"{i}\t{cases[i]['expected_peer_name']['value']}\n" for i in left))
        variables = env | {"TLS_PORT": str(server.port), "TLS_CASES": str(listing),
                           "TLS_CLOCK": str(server.clock)}
        try:
            done = subprocess.run(command, env=variables, capture_output=True, timeout=480)
            out, err, status = done.stdout, done.stderr, done.returncode
        except subprocess.TimeoutExpired as late:
            out, err, status = late.stdout or b"", late.stderr or b"", "timeout"
        current = None
        for line in out.decode("utf-8", "replace").splitlines():
            fields = line.split("\t")
            if fields[0] == "begin":
                current = fields[1]
            elif fields[0] in cases:
                results[fields[0]] = fields[1:]
                current = None
        rest = [i for i in left if i not in results]
        if rest:
            broken = current or rest[0]
            results[broken] = ["died", str(status), err.decode("utf-8", "replace")[-600:]]
            rest = [i for i in rest if i != broken]
        left = rest
    server.listener.close()
    return {i: {"answer": results[i], **server.notes.get(i, {})} for i in ids}


def prepare(work, cases, ids, peer):
    """Folders of at most PART cases that share their roots, with both kinds of root store."""
    groups = collections.defaultdict(list)
    for i in ids:
        groups[tuple(cases[i]["trusted_certs"])].append(i)
    parts = []
    for roots, members in groups.items():
        for at in range(0, len(members), PART):
            folder = work / f"{peer}-{len(parts)}"
            folder.mkdir()
            for n, pem in enumerate(roots):
                (folder / f"root-{n}.pem").write_text(pem)
            (folder / "roots.pem").write_text("\n".join(roots))
            (folder / "oracle.security").write_text("ssl.SocketFactory.provider=TlsOracleFactory\n")
            parts.append((folder, members[at:at + PART]))
    return parts


def javac(classes, jvm):
    names = ["TlsLimbo", *(["TlsOracleFactory", "TlsLimboStores"] if jvm else [])]
    subprocess.run(["javac", "-d", str(classes), *[str(HERE / f"{n}.java") for n in names]],
                   check=True)


def shown(work, program, cases, peer, jobs, classes=None):
    """Every case that can be shown, as {id: {"brolga": ...}}, and the rest by reason. With the
    classes of the JVM's side, each also has "jvm"."""
    skipped = {i: unshown(c, peer) for i, c in cases.items() if unshown(c, peer)}
    ids = [i for i in cases if i not in skipped]
    clock = work / "clock.so"
    subprocess.run(["cc", "-shared", "-fPIC", "-O2", "-Wall", "-Wextra", "-Werror",
                    str(HERE / "clock.c"), "-ldl", "-o", str(clock)], check=True)
    parts = prepare(work, cases, ids, peer)
    if classes:
        stores = subprocess.run(["java", "-cp", str(classes), "TlsLimboStores",
                                 *[str(folder) for folder, _ in parts]],
                                check=True, capture_output=True, text=True).stdout
        for line in stores.splitlines():
            print("root the JVM cannot read:", line, file=sys.stderr)
    base = {k: v for k, v in os.environ.items() if not k.startswith("SSL_CERT")}
    variable = "DYLD_INSERT_LIBRARIES" if sys.platform == "darwin" else "LD_PRELOAD"
    base[variable] = ":".join(filter(None, (str(clock), base.get(variable))))

    def one(part):
        folder, members = part
        missing = str(folder / "missing")
        ours = run_part(folder, cases, members, peer, [str(program)],
                        base | {"SSL_CERT_FILE": str(folder / "roots.pem"), "SSL_CERT_DIR": missing})
        results = {i: {"brolga": ours[i]} for i in members}
        if classes:
            theirs = run_part(folder, cases, members, peer, [
                "java", "-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC",
                f"-Djava.security.properties={folder / 'oracle.security'}",
                f"-Djavax.net.ssl.trustStore={folder / 'trust.p12'}",
                "-Djavax.net.ssl.trustStorePassword=changeit", "-cp", str(classes), "TlsLimbo"], base)
            for i in members:
                results[i]["jvm"] = theirs[i]
        return results

    results = {}
    with concurrent.futures.ThreadPoolExecutor(jobs) as pool:
        for done in pool.map(one, parts):
            results.update(done)
    return results, skipped


def verdict(peer, side, outcome):
    """accepted, refused, or why the case shows neither."""
    answer = outcome["answer"]
    if answer[0] == "died":
        return "died"
    if peer == "unsigned" and "wrong certificate type" in " ".join(answer):
        return "peer cannot present"
    if "unloadable" in outcome:
        return "server cannot load"
    if peer == "keyed":
        # A client that sent nothing has refused the name by itself.
        if answer[0] == "refused" and not outcome.get("hello"):
            return "refused"
        if not outcome.get("presented"):
            # The client offered nothing this key can sign with: its own refusal.
            if "NO_SUITABLE_SIGNATURE_ALGORITHM" in outcome.get("server", "") \
                    or "NO_SHARED_CIPHER" in outcome.get("server", ""):
                return "refused"
            return "server cannot present"
        return answer[0]
    if answer[0] == "accepted":
        return "accepted a junk signature"
    text = answer[2]
    # OpenSSL reports the first error of its queue, which for a signature is its provider's.
    signature = re.search(r"(bad signature|digital envelope routines|rsa routines)(?!.*certificate:)",
                          text) if side == "brolga" \
        else re.search(r"(Invalid|Cannot verify) .*signature", text)
    return "accepted" if signature else "refused"


def reason(side, outcome):
    """The part of a refusal that says why, without the names of this case."""
    answer = outcome["answer"]
    if len(answer) < 3:
        return ""
    text = answer[2]
    if side == "brolga":
        found = re.search(r"certificate: (.*)$", text)
        if found:
            return found.group(1)
        return re.sub(r"^TLS expected (peer|host) \S+ ?", "", text)
    text = re.sub(r"matching \S+ found", "matching X found", text.split(" [SSL:")[0])
    return re.sub(r"^\((\w+)\) (PKIX path \w+ failed: )?(\S+Exception: )?", "", text)


def family(name):
    parts = name.split("::")
    return "::".join(parts[:2]) if len(parts) > 2 else parts[0]


def expected(case):
    return "accepted" if case["expected_result"] == "SUCCESS" else "refused"


def sample(cases, keyed, unsigned, count):
    """One case for each kind of answer and each family, with a key where any has one, then more
    of the families that have the most kinds, up to `count`."""
    have_key = {family(i) for i in keyed}
    pool = {i: ("keyed", o) for i, o in keyed.items()}
    pool.update({i: ("unsigned", o) for i, o in unsigned.items() if family(i) not in have_key})
    # The collection's largest cases would be most of the test's time.
    pool = {i: p for i, p in pool.items() if len(json.dumps(cases[i])) < 100_000}
    # What a case shows: the verdict beside the expected one, and the reason.
    shows = {}
    for i, (peer, outcome) in pool.items():
        got = outcome["brolga"]["verdict"]
        if got not in ("accepted", "refused"):
            continue
        shows[i] = {("answers", peer, expected(cases[i]), got), ("family", family(i))}
        if got == "refused":
            shows[i].add(("reason", reason("brolga", outcome["brolga"])))
    size = lambda i: (len(json.dumps(cases[i])), i)
    chosen = set(KEPT)
    left = set().union(*shows.values()).difference(*(shows[i] for i in chosen))
    while left:
        best = min(shows, key=lambda i: (-len(shows[i] & left), size(i)))
        chosen.add(best)
        left -= shows[best]
    spread = collections.Counter(family(i) for i in chosen)
    rest = sorted((i for i in pool if i not in chosen and i in shows),
                  key=lambda i: (size(i)[0] > 8000, -spread[family(i)], i))
    taken = collections.Counter()
    for i in rest:
        if len(chosen) >= count:
            break
        if taken[family(i)] < 2:
            taken[family(i)] += 1
            chosen.add(i)
    lines = []
    for i in sorted(chosen):
        _, outcome = pool[i]
        entry = {"id": i, "expected": expected(cases[i]), "recorded": {
            "brolga": outcome["brolga"]["verdict"],
            "brolga_reason": reason("brolga", outcome["brolga"])
            if outcome["brolga"]["verdict"] == "refused" else "",
        }}
        # ML-DSA came with OpenSSL 3.5.
        if i.startswith("rfc9881::"):
            entry["needs_openssl"] = [3, 5]
        lines.append(json.dumps(entry))
    return lines


def cached(cache):
    return pathlib.Path(cache) / "x509-limbo" / COMMIT / "limbo.json"


def pinned(path, data):
    found = hashlib.sha256(data).hexdigest()
    if found != SHA256:
        raise SystemExit(f"{path}: sha256 {found}, expected {SHA256}")


def fetch(cache):
    path = cached(cache)
    if not path.is_file():
        with urllib.request.urlopen(URL, timeout=300) as answer:
            data = answer.read()
        pinned(URL, data)
        path.parent.mkdir(parents=True, exist_ok=True)
        part = path.with_suffix(".part")
        part.write_bytes(data)
        part.replace(path)
    pinned(path, path.read_bytes())
    return path


def collection():
    """The file X509_LIMBO names, or the one in the corpus cache. Exits with 3 where there is
    none to read, and with 1 for a file that is not the pinned one."""
    named = os.environ.get("X509_LIMBO")
    path = pathlib.Path(named) if named else cached(corpus_lib.default_cache())
    if not named and not path.is_file():
        print(f"no {path}: run `just online-checks --only x509-limbo`, or set X509_LIMBO")
        sys.exit(3)
    pinned(path, path.read_bytes())
    return path


def with_case(entry, cases):
    """A line of the sample with its case, and the peer and time that its recording used."""
    case = cases[entry["id"]]
    return case | entry | {"peer": "keyed" if case["peer_certificate_key"] else "unsigned"}


def load(path):
    return {c["id"]: c for c in json.loads(pathlib.Path(path).read_text())["testcases"]}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=["fetch", "path", "run", "sample", "check"])
    parser.add_argument("cases", nargs="?")
    parser.add_argument("--cache", default=str(corpus_lib.default_cache()))
    parser.add_argument("--brolgac")
    parser.add_argument("--classes")
    parser.add_argument("--program")
    parser.add_argument("--out")
    parser.add_argument("--results", nargs=2)
    parser.add_argument("--count", type=int, default=80)
    parser.add_argument("--only", default="")
    parser.add_argument("--peer", default="keyed", choices=["keyed", "unsigned"])
    parser.add_argument("--jobs", type=int, default=8)
    parser.add_argument("--tls12", action="store_true", help="the keyed server offers TLS 1.2 only")
    parser.add_argument("--jvm", action="store_true", help="`run` asks the JVM too")
    options = parser.parse_args()
    if options.command == "fetch":
        print(fetch(options.cache))
        return
    if options.command == "path":
        print(collection())
        return
    cases = load(options.cases)
    if options.command == "check":
        everything = load(collection())
        cases = {i: with_case(entry, everything) for i, entry in cases.items()}
    if options.command == "sample":
        keyed, unsigned = [json.loads(pathlib.Path(p).read_text())["results"] for p in options.results]
        lines = sample(cases, keyed, unsigned, options.count)
        pathlib.Path(options.out).write_text('{"testcases": [\n' + ",\n".join(lines) + "\n]}\n")
        print(len(lines), "cases")
        return
    if options.tls12:
        os.environ["TLS_LIMBO_12"] = "1"
    with tempfile.TemporaryDirectory() as temporary:
        work = pathlib.Path(temporary)
        if options.command == "run":
            cases = {i: c for i, c in cases.items() if re.search(options.only, i)}
            classes, program = work / "classes", work / "program"
            javac(classes, options.jvm)
            subprocess.run([options.brolgac, "-cp", str(classes), "--main", "TlsLimbo",
                            "-o", str(program)], check=True)
            results, skipped = shown(work, program, cases, options.peer, options.jobs,
                                     classes if options.jvm else None)
            sides = ["brolga", *(["jvm"] if options.jvm else [])]
            for outcome in results.values():
                for side in sides:
                    outcome[side]["verdict"] = verdict(options.peer, side, outcome[side])
            pathlib.Path(options.out).write_text(json.dumps(
                {"peer": options.peer, "results": results, "skipped": skipped}, indent=1))
            for side in sides:
                print(side, collections.Counter(o[side]["verdict"] for o in results.values()))
            print("not shown", collections.Counter(skipped.values()))
            return
        # The pinned sample was recorded on 3.5.5. With Homebrew 4.1.1 the
        # exact last second is valid, as in the collection. The other two
        # differences are wording only. Keep checking the exact results.
        import servers
        if servers.homebrew_at_least_4_1_1():
            for key, case in cases.items():
                if key == "rfc5280::validity::notafter-exact":
                    case["recorded"] = {"brolga": "accepted", "brolga_reason": ""}
                elif key == "rfc5280::validity::not-yet-valid-5-seconds":
                    case["recorded"]["brolga_reason"] = "certificate is not yet valid or the system clock is incorrect"
                elif key == "webpki::forbidden-p192-leaf":
                    case["recorded"]["brolga_reason"] = "OpenSSL error 1: error:0A000410:SSL routines::tls alert handshake failure"
        wrong = [f"{i}: the collection expects {expected(c)}, the sample says {c['expected']}"
                 for i, c in cases.items() if c["expected"] != expected(c)]
        total = len(cases)
        cases = {i: c for i, c in cases.items()
                 if ssl.OPENSSL_VERSION_INFO[:2] >= tuple(c.get("needs_openssl", [3, 0]))}
        for peer in ("keyed", "unsigned"):
            chosen = {i: c for i, c in cases.items() if c["peer"] == peer}
            (work / peer).mkdir()
            results, skipped = shown(work / peer, pathlib.Path(options.program), chosen, peer,
                                     options.jobs)
            assert not skipped, skipped
            for i, outcome in results.items():
                got = verdict(peer, "brolga", outcome["brolga"])
                if got == "refused":
                    why = reason("brolga", outcome["brolga"])
                    if why != chosen[i]["recorded"]["brolga_reason"]:
                        got = f"refused: {why}"
                if got != chosen[i]["recorded"]["brolga"]:
                    wrong.append(f"{i}: recorded {chosen[i]['recorded']['brolga']}, got "
                                 f"{got}: {outcome['brolga']}")
        print("\n".join(wrong) if wrong
              else f"{len(cases)} of {total} cases answer as recorded")
        sys.exit(1 if wrong else 0)


if __name__ == "__main__":
    main()
