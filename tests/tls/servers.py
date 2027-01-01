#!/usr/bin/env python3
"""Our loopback TLS matrix. Keys are generated into a caller-owned temporary directory."""
import datetime
import json
import os
import pathlib
import socket
import ssl
import struct
import subprocess
import sys
import threading


def command(*args):
    result = subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False)
    if result.returncode:
        raise RuntimeError(f"{args[0]} failed: {result.stderr.decode()}")
    return result.stdout


def homebrew_at_least_4_1_1():
    """Python's ssl can use a different version from the client under test."""
    if sys.platform != "darwin":
        return False
    formula = pathlib.Path("/opt/homebrew/opt/openssl@4")
    if not os.path.lexists(formula):
        return False
    version = command(formula / "bin/openssl", "version").split()[1]
    return tuple(map(int, version.split(b"."))) >= (4, 1, 1)


def certificates(folder):
    folder.mkdir(exist_ok=True)
    (folder / "newcerts").mkdir()
    (folder / "index").write_text("")
    (folder / "serial").write_text("0100\n")
    root = folder / "root.pem"
    key = folder / "root.key"
    command("openssl", "req", "-x509", "-newkey", "rsa:2048", "-noenc", "-days", "3",
            "-subj", "/CN=brolga local test root", "-addext", "basicConstraints=critical,CA:TRUE",
            "-addext", "keyUsage=critical,keyCertSign,cRLSign", "-keyout", str(key), "-out", str(root))
    command("openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048",
            "-out", str(folder / "leaf.key"))
    command("openssl", "req", "-new", "-key", str(folder / "leaf.key"), "-subj", "/CN=localhost",
            "-out", str(folder / "leaf.csr"))
    now = datetime.datetime.now(datetime.timezone.utc)
    date = lambda days: (now + datetime.timedelta(days=days)).strftime("%y%m%d%H%M%SZ")
    def issue(name, *, san="DNS:localhost,IP:127.0.0.1", start=-1, end=2,
              parent="root", ca=False, digest="sha256", leafkey="leaf", purpose="serverAuth",
              constraints=None):
        config = folder / (name + ".cnf")
        config.write_text(f"""[ca]
default_ca = local
[local]
database = {folder}/index
serial = {folder}/serial
new_certs_dir = {folder}/newcerts
certificate = {folder}/{parent}.pem
private_key = {folder}/{parent}.key
default_md = {digest}
policy = policy
unique_subject = no
x509_extensions = extensions
[policy]
commonName = supplied
[extensions]
basicConstraints = critical,CA:{str(ca).upper()}
keyUsage = critical,{"keyCertSign,cRLSign" if ca else "digitalSignature,keyEncipherment"}
""" + ("" if ca else f"extendedKeyUsage = {purpose}\n")
            + (f"subjectAltName = {san}\n" if san else "")
            + (f"nameConstraints = critical,{constraints}\n" if constraints else ""))
        command("openssl", "ca", "-batch", "-notext", "-config", str(config), "-in",
                str(folder / (leafkey + ".csr")), "-out", str(folder / (name + ".pem")),
                "-startdate", date(start), "-enddate", date(end))
    issue("good")
    issue("international", san="DNS:xn--bcher-kva.example")
    issue("cn-only", san=None)
    issue("dns-only", san="DNS:localhost")
    issue("ip-only", san="IP:127.0.0.1,IP:::1,DNS:elsewhere.invalid")
    # For common-name-server.py: a subject of its own where the name is not localhost.
    for name, subject in [("cn-wildcard", "*.example.test"), ("cn-address", "127.0.0.1"),
                          ("cn-elsewhere", "elsewhere.invalid")]:
        command("openssl", "req", "-new", "-key", str(folder / "leaf.key"), "-subj", "/CN=" + subject,
                "-out", str(folder / (name + ".csr")))
    issue("cn-wildcard", san=None, leafkey="cn-wildcard")
    issue("cn-address", san=None, leafkey="cn-address")
    issue("cn-address-dns", san="DNS:localhost", leafkey="cn-address")
    issue("san-only-fits", leafkey="cn-elsewhere")
    issue("cn-ip-san", san="IP:127.0.0.1")
    issue("cn-email-san", san="email:someone@localhost")
    issue("cn-uri-san", san="URI:https://localhost/")
    issue("cn-other-dns", san="DNS:elsewhere.invalid")
    # Authorities under name constraints, each with a server of an IP address whose common name
    # is outside the DNS constraint.
    for authority, network in [("constrained-here", "127.0.0.0/255.0.0.0"),
                               ("constrained-away", "192.0.2.0/255.255.255.0")]:
        command("openssl", "req", "-new", "-newkey", "rsa:2048", "-noenc", "-subj", "/CN=" + authority,
                "-keyout", str(folder / (authority + ".key")), "-out", str(folder / (authority + ".csr")))
        issue(authority, leafkey=authority, ca=True, san=None,
              constraints=f"permitted;DNS:allowed.example,permitted;IP:{network}")
        name = "under-" + authority
        issue(name, parent=authority, san="IP:127.0.0.1", leafkey="cn-elsewhere")
        (folder / (name + "-chain.pem")).write_bytes((folder / (name + ".pem")).read_bytes()
                                                   + (folder / (authority + ".pem")).read_bytes())
    issue("client-auth-only", purpose="clientAuth")
    issue("wildcard", san="DNS:*.example.test")
    issue("wildcard-partial", san="DNS:w*.example.test")
    issue("wildcard-top", san="DNS:*.test")
    issue("wildcard-address", san="DNS:*.0.0.1")
    issue("ipv6", san="IP:::1")
    issue("nul-name", san="DER:30:13:82:11:6c:6f:63:61:6c:68:6f:73:74:00:69:6e:76:61:6c:69:64")
    issue("nonascii-name", san="DER:30:0c:82:0a:6c:6f:63:61:6c:68:6f:73:74:ff")
    issue("wrong-name", san="DNS:wrong.invalid")
    issue("expired", start=-3, end=-2)
    issue("future", start=1, end=2)
    issue("weak-signature", digest="md5")
    command("openssl", "req", "-x509", "-newkey", "rsa:2048", "-noenc", "-days", "3",
            "-subj", "/CN=Untrusted test root", "-addext", "basicConstraints=critical,CA:TRUE",
            "-addext", "keyUsage=critical,keyCertSign,cRLSign", "-keyout", str(folder / "untrusted.key"),
            "-out", str(folder / "untrusted.pem"))
    issue("unknown-root", parent="untrusted")
    command("openssl", "req", "-x509", "-newkey", "rsa:2048", "-noenc", "-days", "3",
            "-subj", "/CN=localhost", "-addext", "subjectAltName=DNS:localhost", "-keyout",
            str(folder / "self-signed.key"), "-out", str(folder / "self-signed.pem"))
    command("openssl", "req", "-new", "-newkey", "rsa:512", "-noenc", "-subj", "/CN=localhost",
            "-keyout", str(folder / "weak.key"), "-out", str(folder / "weak.csr"))
    issue("weak-key", leafkey="weak")
    command("openssl", "req", "-new", "-newkey", "rsa:2048", "-noenc", "-subj", "/CN=Intermediate",
            "-keyout", str(folder / "intermediate.key"), "-out", str(folder / "intermediate.csr"))
    issue("intermediate", leafkey="intermediate", ca=True, san=None)
    issue("via-intermediate", parent="intermediate")
    (folder / "complete-chain.pem").write_bytes((folder / "via-intermediate.pem").read_bytes()
                                              + (folder / "intermediate.pem").read_bytes())
    command("keytool", "-importcert", "-noprompt", "-alias", "local", "-file", str(root),
            "-keystore", str(folder / "trust.p12"), "-storepass", "changeit", "-storetype", "PKCS12")
    (folder / "oracle.security").write_text("ssl.SocketFactory.provider=TlsOracleFactory\n")


def listen(folder, name, certificate="good", key="leaf", protocol=None, request_cert=False, ipv6=False):
    listener = socket.socket(socket.AF_INET6 if ipv6 else socket.AF_INET)
    listener.bind(("::1" if ipv6 else "127.0.0.1", 0))
    listener.listen(128)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.set_ciphers("DEFAULT:@SECLEVEL=0")
    context.load_cert_chain(str(folder / (certificate + ".pem")), str(folder / (key + ".key")))
    context.maximum_version = protocol or ssl.TLSVersion.TLSv1_2
    context.minimum_version = protocol or ssl.TLSVersion.TLSv1_2
    if request_cert:
        context.verify_mode = ssl.CERT_OPTIONAL
    pem = (folder / (certificate + ".pem")).read_text()
    first = pem[:pem.index("-----END CERTIFICATE-----") + len("-----END CERTIFICATE-----")]
    certificate_bytes = ssl.PEM_cert_to_DER_cert(first)
    evidence = folder / (name + ".evidence")
    # mutate.py and the test without memory ask for this: a reset after the client's end leaves no socket in TIME_WAIT.
    abort = "TLS_PEER_ABORT" in os.environ

    def serve_one(sock):
        sock.settimeout(60)
        incoming, outgoing = ssl.MemoryBIO(), ssl.MemoryBIO()
        engine = context.wrap_bio(incoming, outgoing, server_side=True)
        presented = False
        seen_input = False
        ended = leaving = False
        def flush():
            nonlocal presented
            wire = outgoing.read()
            if certificate_bytes in wire:
                presented = True
            if wire:
                sock.sendall(wire)
        try:
            while True:
                try:
                    engine.do_handshake()
                    flush()
                    break
                except ssl.SSLWantReadError:
                    flush()
                    data = sock.recv(16384)
                    if not data:
                        ended = True
                        return
                    if not seen_input:
                        with (folder / (name + ".input")).open("ab") as observed:
                            observed.write(b"input\n")
                        seen_input = True
                    incoming.write(data)
            received = b""
            while len(received) < 16384:
                try:
                    chunk = engine.read(16384 - len(received))
                    if not chunk:
                        leaving = True
                        return
                    received += chunk
                except ssl.SSLWantReadError:
                    flush()
                    data = sock.recv(16384)
                    if not data:
                        ended = True
                        return
                    incoming.write(data)
            if received != b"*" * 16384:
                return
            engine.write(bytes(range(256)) * 64)
            flush()
            if name != "truncated":
                try:
                    engine.unwrap()
                except ssl.SSLWantReadError:
                    pass
                flush()
        except ssl.SSLError:
            leaving = True  # The client refused the peer.
        except OSError:
            pass
        finally:
            # A negative certificate row only counts when the configured leaf was actually sent.
            if presented:
                with evidence.open("a") as result:
                    result.write("presented\n")
            # After a close_notify or an alert, the client's end follows.
            if abort and leaving:
                try:
                    sock.settimeout(1)
                    while sock.recv(16384):
                        pass
                    ended = True
                except OSError:
                    pass
            if abort and ended:
                sock.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
            sock.close()

    def serve():
        while True:
            sock, _ = listener.accept()
            threading.Thread(target=serve_one, args=(sock,), daemon=True).start()
    threading.Thread(target=serve, daemon=True).start()
    return listener.getsockname()[1]


def main():
    folder = pathlib.Path(sys.argv[1]).resolve()
    certificates(folder)
    cases = {}
    for name in ["good", "wrong-name", "expired", "future"]:
        cases[name] = listen(folder, name, name)
    cases["address-international"] = listen(folder, "address-international", "international")
    cases["unconnected-international"] = listen(folder, "unconnected-international", "international")
    cases["layered-international"] = listen(folder, "layered-international", "international")
    cases["null-name"] = listen(folder, "null-name")
    cases["string-international"] = listen(folder, "string-international", "international")
    for name in ["ip-good", "address-good", "bind-address", "bind-dns"]:
        cases[name] = listen(folder, name)
    for name in ["wrong-connect", "wrong-layered", "wrong-bind-name"]:
        cases[name] = listen(folder, name, "wrong-name")
    cases["wrong-bind-address"] = listen(folder, "wrong-bind-address", "dns-only")
    cases["client-auth-only"] = listen(folder, "client-auth-only", "client-auth-only")
    cases["wildcard-good"] = listen(folder, "wildcard-good", "wildcard")
    for name in ["wildcard-partial", "wildcard-top", "wildcard-address", "nul-name", "nonascii-name"]:
        cases[name] = listen(folder, name, name)
    cases["ipv6-short"] = listen(folder, "ipv6-short", "ipv6", ipv6=True)
    cases["ipv6-long"] = listen(folder, "ipv6-long", "ipv6", ipv6=True)
    cases["wildcard-deep"] = listen(folder, "wildcard-deep", "wildcard")
    cases["trailing-dot"] = listen(folder, "trailing-dot")
    cases["empty-name"] = listen(folder, "empty-name")
    cases["named-address-dns-only"] = listen(folder, "named-address-dns-only", "dns-only")
    cases["ip-no-ip-san"] = listen(folder, "ip-no-ip-san", "dns-only")
    cases["self-signed"] = listen(folder, "self-signed", "self-signed", "self-signed")
    cases["unknown-root"] = listen(folder, "unknown-root", "unknown-root")
    cases["weak-key"] = listen(folder, "weak-key", "weak-key", "weak")
    cases["missing-intermediate"] = listen(folder, "missing-intermediate", "via-intermediate")
    cases["complete-chain"] = listen(folder, "complete-chain", "complete-chain")
    cases["tls12"] = listen(folder, "tls12", protocol=ssl.TLSVersion.TLSv1_2)
    cases["tls13"] = listen(folder, "tls13", protocol=ssl.TLSVersion.TLSv1_3)
    cases["weak-signature"] = listen(folder, "weak-signature", "weak-signature")
    # Refused under TLS 1.3 too, for TlsLowMemory. OpenSSL signs no TLS 1.3 handshake with a weak key.
    for name in ["wrong-name", "nul-name", "unknown-root", "expired", "client-auth-only", "weak-signature"]:
        cases[name + "-13"] = listen(folder, name + "-13", name, protocol=ssl.TLSVersion.TLSv1_3)
    cases["ip-no-ip-san-13"] = listen(folder, "ip-no-ip-san-13", "dns-only", protocol=ssl.TLSVersion.TLSv1_3)
    # Version floors and unusual protocol-library answers are tested by answers.c.
    cases["client-cert-request"] = listen(folder, "client-cert-request", request_cert=True)
    cases["truncated"] = listen(folder, "truncated")
    print(json.dumps(cases), flush=True)
    # Parent closes stdin to stop; tests also terminate the process on unwinding.
    sys.stdin.buffer.read()


if __name__ == "__main__":
    main()
