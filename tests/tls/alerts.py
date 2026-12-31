#!/usr/bin/env python3
"""What the peer sees when this side ends a handshake: TlsAlerts, compiled.

alerts.py --program EXE [--record]
alerts.py --program EXE --classes DIR --jvm OUT.json

With --jvm the classes also run on the JVM, and its answers are written to the file named. Keep
that file out of the repository.
"""
import argparse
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

sys.dont_write_bytecode = True
HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import servers  # noqa: E402

RECORDED = HERE / "alerts.json"
ALERTS = {0: "close_notify", 10: "unexpected_message", 20: "bad_record_mac", 22: "record_overflow",
          40: "handshake_failure",
          42: "bad_certificate", 43: "unsupported_certificate", 44: "certificate_revoked",
          45: "certificate_expired", 46: "certificate_unknown", 47: "illegal_parameter",
          48: "unknown_ca", 50: "decode_error", 51: "decrypt_error", 70: "protocol_version",
          71: "insufficient_security", 80: "internal_error", 90: "user_canceled",
          109: "missing_extension", 110: "unsupported_extension"}
# How a peer's report names an alert that reached it.
ALERTS_SENT = re.compile("alert|" + "|".join(ALERTS.values()))
# A real server with this certificate, at each version.
CERTIFICATES = {"trusted": ("good", "leaf"), "unknown-root": ("unknown-root", "leaf"),
                "wrong-name": ("wrong-name", "leaf"), "expired": ("expired", "leaf"),
                "not-yet-valid": ("future", "leaf"), "weak-signature": ("weak-signature", "leaf"),
                "weak-key": ("weak-key", "weak"), "self-signed": ("self-signed", "self-signed"),
                "name-before-output": ("good", "leaf"), "own-socket": ("expired", "leaf"),
                "own-socket-fails": ("expired", "leaf")}
# A peer of our own: only the start of a handshake.
RAW = ["refused-by-peer", "old-version", "cipher-not-offered", "malformed", "not-tls", "junk-signature", "ends",
       "reply-then-reset", "time-limit", "close-during"]
# A real server that completes the handshake and then does this.
AFTER = ["after-bad-record", "after-record-too-long", "after-unexpected-record",
         "after-peer-alert", "after-peer-ends", "after-while-writing"]
CASES = [f"{name}/{version}" for name in [*CERTIFICATES, *RAW, *AFTER] for version in ("1.2", "1.3")
         # A junk signature needs no key only before TLS 1.3, and the old version is 1.1 either way.
         if not (version == "1.3" and name in ("junk-signature", "old-version"))]


# What may differ between the supported versions of the library, and so is not compared:
# the wording of its reasons ("sslv3 alert", "ssl/tls alert"), whose codes stay.
WORDING = re.compile(r"(error:[0-9A-F]{8}:[^:]+ routines)::[^:]*?(?=: certificate: | then write |$)")
# For a peer that does not speak TLS, also the reason itself ("packet length too long" in 3.5,
# "wrong version number" in 3.0) and whether an alert is sent (3.5 sends one, 3.0 none).
NOT_TLS = re.compile("error:(0A0000C6|0A00010B):SSL routines")


def comparable(name, result):
    got = WORDING.sub(r"\1", result["got"])
    seen = result["seen"].removeprefix("tls_")
    if name.startswith("not-tls/"):
        got = NOT_TLS.sub("error:<not TLS>:SSL routines", got)
        if seen in ("record_overflow end", "end"):
            seen = "end, with or without record_overflow"
    return {"got": got, "seen": seen}


def exactly(sock, count):
    data = b""
    while len(data) < count:
        chunk = sock.recv(count - len(data))
        if not chunk:
            raise EOFError
        data += chunk
    return data


def record(sock):
    head = exactly(sock, 5)
    return head[0], exactly(sock, int.from_bytes(head[3:], "big"))


def rest(sock, got=()):
    """What arrives until the client ends: the alerts in the clear and how the stream ended."""
    seen = list(got)
    try:
        while True:
            kind, body = record(sock)
            if kind == 21 and len(body) == 2:
                seen.append(ALERTS.get(body[1], str(body[1])))
    except EOFError:
        seen.append("end")
    except ConnectionResetError:
        seen.append("reset")
    except TimeoutError:
        seen.append("still open")
    return " ".join(seen)


def handshake_message(kind, body):
    return bytes([kind]) + len(body).to_bytes(3, "big") + body


def reply(sock, payload, kind=22):
    sock.sendall(bytes([kind]) + b"\x03\x03" + len(payload).to_bytes(2, "big") + payload)


def server_hello(hello, version, suite, offered13):
    session = hello[38:39 + hello[38]]
    body = b"\x03\x03" + bytes(range(32)) + session + suite.to_bytes(2, "big") + b"\x00"
    if offered13:
        extensions = bytes.fromhex("002b00020304" "00330024001d0020") + bytes([9]) * 32
    else:
        body = version + bytes(range(32)) + b"\x00" + suite.to_bytes(2, "big") + b"\x00"
        extensions = bytes.fromhex("ff01000100")
    return handshake_message(2, body + len(extensions).to_bytes(2, "big") + extensions)


class Peers:
    def __init__(self, folder):
        self.folder = folder
        self.seen = {}
        self.hello = {}
        self.contexts = {}
        self.go = {}
        for name, (certificate, key) in [*CERTIFICATES.items(),
                                         *((name, ("good", "leaf")) for name in AFTER)]:
            for version, tls in (("1.2", ssl.TLSVersion.TLSv1_2), ("1.3", ssl.TLSVersion.TLSv1_3)):
                context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
                context.set_ciphers("DEFAULT:@SECLEVEL=0")
                context.load_cert_chain(folder / f"{certificate}.pem", folder / f"{key}.key")
                context.minimum_version = context.maximum_version = tls
                self.contexts[f"{name}/{version}"] = context
        self.listener = socket.socket()
        self.listener.bind(("127.0.0.1", 0))
        self.listener.listen(64)
        self.port = self.listener.getsockname()[1]
        threading.Thread(target=self.serve, daemon=True).start()

    def serve(self):
        while True:
            try:
                sock, _ = self.listener.accept()
            except OSError:
                return
            threading.Thread(target=self.one, args=(sock,), daemon=True).start()

    def event(self, table, name):
        return table.setdefault(name, [threading.Event(), ""])

    def one(self, sock):
        with sock:
            sock.settimeout(60)
            line = b""
            while not line.endswith(b"\n"):
                line += exactly(sock, 1)
            line = line.decode().strip()
            if line.startswith("go "):
                self.event(self.go, line.split()[1])[0].set()
                sock.sendall(b"ok")
                return
            if line.startswith(("seen ", "hello ")):
                question, name = line.split()
                done, answer = slot = self.event(self.seen if question == "seen" else self.hello, name)
                done.wait(90)
                sock.sendall((slot[1] or "nothing").encode())
                slot[0].clear()
                return
            slot = self.event(self.seen, line)
            try:
                if line.startswith("after-"):
                    slot[1] = self.after(sock, line)
                else:
                    slot[1] = self.real(sock, line) if line in self.contexts else self.raw(sock, line)
            except Exception as failed:  # reported as what the peer saw, so that no case hangs
                slot[1] = f"peer failed: {failed!r}"
            slot[0].set()

    def real(self, sock, name):
        incoming, outgoing = ssl.MemoryBIO(), ssl.MemoryBIO()
        engine = self.contexts[name].wrap_bio(incoming, outgoing, server_side=True)
        received = False
        while True:
            try:
                engine.do_handshake()
                sock.sendall(outgoing.read())
                return "handshake done"
            except ssl.SSLWantReadError:
                sock.sendall(outgoing.read())
                try:
                    data = sock.recv(16384)
                except ConnectionResetError:
                    return "reset"
                if not data:
                    return "end" if received else "nothing sent, end"
                received = True
                incoming.write(data)
            except ssl.SSLError as failed:
                reason = failed.reason or str(failed)
                return reason.lower().replace("sslv3_", "").replace("tlsv1_", "").replace("tlsv13_", "")

    def after(self, sock, name):
        """Completes the handshake, breaks the connection when told to, and reports what then
        arrives: the client's alert, decrypted, or how the stream ended."""
        case = name.split("/")[0]
        incoming, outgoing = ssl.MemoryBIO(), ssl.MemoryBIO()
        engine = self.contexts[name].wrap_bio(incoming, outgoing, server_side=True)
        while True:
            try:
                engine.do_handshake()
                break
            except ssl.SSLWantReadError:
                sock.sendall(outgoing.read())
                incoming.write(sock.recv(16384))
        sock.sendall(outgoing.read())
        go = self.event(self.go, name)[0]
        assert go.wait(60), "never told to go on"
        # An application data record that no key made.
        broken = b"\x17\x03\x03\x00\x40" + bytes(64)
        if case in ("after-bad-record", "after-while-writing"):
            sock.sendall(broken)
        elif case == "after-record-too-long":
            sock.sendall(b"\x17\x03\x03\x48\x00" + bytes(0x4800))
        elif case == "after-unexpected-record":
            sock.sendall(b"\x63\x03\x03\x00\x40" + bytes(64))
        elif case == "after-peer-alert":
            # This side refuses a record of its own making, which makes its library write a real
            # fatal alert.
            incoming.write(broken)
            try:
                engine.read(1)
            except ssl.SSLError:
                pass
            sock.sendall(outgoing.read())
        elif case == "after-peer-ends":
            sock.shutdown(socket.SHUT_WR)
        if case == "after-while-writing":
            # Long enough for the client's read to fail while its writer still waits.
            threading.Event().wait(1)
        return self.reads(sock, engine, incoming, case == "after-peer-alert")

    def reads(self, sock, engine, incoming, broken):
        """What the client sends until it ends. After an alert of its own this side's engine reads
        nothing more, so what follows is only counted."""
        extra = 0
        try:
            while True:
                data = sock.recv(16384)
                if not data:
                    return f"{extra} bytes, end" if broken else "end"
                if broken:
                    extra += len(data)
                    continue
                incoming.write(data)
                try:
                    while engine.read(16384):
                        pass
                    return "close_notify"
                except ssl.SSLWantReadError:
                    pass
                except ssl.SSLError as failed:
                    reason = failed.reason or str(failed)
                    for prefix in ("sslv3_", "tlsv1_", "tlsv13_"):
                        reason = reason.lower().replace(prefix, "")
                    return reason
        except ConnectionResetError:
            return "reset"
        except TimeoutError:
            return "still open"

    def raw(self, sock, name):
        case, version = name.split("/")
        newer = version == "1.3"
        try:
            kind, hello = record(sock)
        except EOFError:
            return "nothing sent, end"
        assert kind == 22 and hello[0] == 1
        slot = self.event(self.hello, name)
        slot[1] = "hello"
        slot[0].set()
        suite = 0x1301 if newer else 0xC02F
        if case == "refused-by-peer":
            reply(sock, b"\x02\x28", kind=21)
        elif case == "old-version":
            reply(sock, server_hello(hello, b"\x03\x02", 0x002F, False))
        elif case == "cipher-not-offered":
            reply(sock, server_hello(hello, b"\x03\x03", 0x0004, newer))
        elif case == "malformed":
            reply(sock, handshake_message(2, b"\x03\x03\x01"))
        elif case == "not-tls":
            sock.sendall(b"HTTP/1.1 400 Bad Request\r\n\r\n")
        elif case == "junk-signature":
            der = ssl.PEM_cert_to_DER_cert((self.folder / "good.pem").read_text())
            listed = len(der).to_bytes(3, "big") + der
            point = bytes.fromhex("04"
                                  "6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296"
                                  "4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5")
            exchange = (b"\x03\x00\x17" + bytes([len(point)]) + point + b"\x08\x04"
                        + (256).to_bytes(2, "big") + bytes(256))
            reply(sock, server_hello(hello, b"\x03\x03", suite, False)
                  + handshake_message(11, len(listed).to_bytes(3, "big") + listed)
                  + handshake_message(12, exchange) + handshake_message(14, b""))
        elif case == "ends":
            sock.shutdown(socket.SHUT_WR)
        elif case == "reply-then-reset":
            reply(sock, handshake_message(2, b"\x03\x03\x01"))
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
            sock.close()
            return "gone"
        return rest(sock)


def run(command, env, peers, cases=CASES):
    peers.seen.clear()
    peers.hello.clear()
    peers.go.clear()
    done = subprocess.run(command, env=env | {"TLS_PORT": str(peers.port), "TLS_CASES": ",".join(cases)},
                          capture_output=True, timeout=300)
    assert done.returncode == 0, (done.returncode, done.stdout, done.stderr.decode()[-3000:])
    lines = [line.split("\t") for line in done.stdout.decode().splitlines()]
    assert [line[0] for line in lines] == cases, lines
    return {name: {"got": got, "seen": seen} for name, got, seen in lines}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--classes")
    parser.add_argument("--program", required=True)
    parser.add_argument("--record", action="store_true")
    parser.add_argument("--show", action="store_true")
    parser.add_argument("--jvm", metavar="OUT", help="ask the JVM too and write its answers here")
    options = parser.parse_args()
    if options.jvm and not options.classes:
        parser.error("--jvm needs --classes")
    with tempfile.TemporaryDirectory() as temporary:
        folder = pathlib.Path(temporary) / "certs"
        servers.certificates(folder)
        peers = Peers(folder)
        env = {k: v for k, v in os.environ.items() if not k.startswith("SSL_CERT")}
        variable = "DYLD_INSERT_LIBRARIES" if sys.platform == "darwin" else "LD_PRELOAD"
        preloads = {}
        for kind, flags in (("full", []), ("room", ["-DROOM"])):
            library = pathlib.Path(temporary) / f"{kind}.so"
            subprocess.run(["cc", "-shared", "-fPIC", "-O2", "-Wall", "-Wextra", "-Werror", *flags,
                            str(HERE / "alerts-full.c"), "-ldl", "-o", str(library)], check=True)
            preloads[kind] = ":".join(filter(None, [str(library), env.get(variable)]))
        # An alert never waits, so one that a slow peer has left no room for is dropped. What the
        # peer sees is compared with room for every alert.
        ours = run([options.program],
                   env | {"SSL_CERT_FILE": str(folder / "root.pem"),
                          "SSL_CERT_DIR": str(folder / "missing"),
                          variable: preloads["room"]}, peers)
        # With no room for an alert, the program gets the same, at once. A subclass's own stream
        # is written as any record is, and an accepted connection ends with a close_notify that
        # waits as data does: both are left out.
        plain = [name for name in CASES if not name.startswith(("own-socket", "trusted"))]
        stuffed = run([options.program], env | {
            "SSL_CERT_FILE": str(folder / "root.pem"), "SSL_CERT_DIR": str(folder / "missing"),
            variable: preloads["full"]}, peers, plain)
        for name in plain:
            assert stuffed[name]["got"] == ours[name]["got"], (name, stuffed[name], ours[name])
            # A server of the library's own sends weak-key/1.3's alert, not this client.
            if name != "weak-key/1.3":
                assert not ALERTS_SENT.search(stuffed[name]["seen"]), (name, stuffed[name])
        if options.jvm:
            theirs = run(["java", f"-Djava.security.properties={folder / 'oracle.security'}",
                          f"-Djavax.net.ssl.trustStore={folder / 'trust.p12'}",
                          "-Djavax.net.ssl.trustStorePassword=changeit",
                          "-cp", options.classes, "TlsAlerts"], env, peers)
            pathlib.Path(options.jvm).write_text(json.dumps(theirs, indent=1) + "\n")
    now = {name: comparable(name, ours[name]) for name in CASES}
    if options.show:
        print(json.dumps(ours, indent=1))
        return
    if options.record:
        RECORDED.write_text(json.dumps(now, indent=1) + "\n")
        print(len(now), "cases recorded")
        return
    recorded = json.loads(RECORDED.read_text())
    # Keep checking the alert and exception. Homebrew 4.1.1 reports the
    # provider error for a bad MAC and a different code for record overflow.
    if servers.homebrew_at_least_4_1_1():
        for name, expected in recorded.items():
            if name in ("after-bad-record/1.3", "after-while-writing/1.3"):
                expected["got"] = expected["got"].replace("0A000119:SSL routines", "1C800064:Provider routines")
            elif name.startswith("after-record-too-long/"):
                expected["got"] = expected["got"].replace("0A0000C6:", "0A000096:")
            elif name.startswith("not-yet-valid/"):
                expected["got"] += " or the system clock is incorrect"
    wrong = [f"{name}: recorded {recorded.get(name)}, got {now[name]}"
             for name in CASES if recorded.get(name) != now[name]]
    print("\n".join(wrong) if wrong else f"{len(now)} cases answer as recorded")
    sys.exit(1 if wrong else 0)


if __name__ == "__main__":
    main()
