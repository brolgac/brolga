#!/usr/bin/env python3
"""Loopback servers that each offer one thing a client's floor or settings decide on."""
import importlib.util
import json
import pathlib
import socket
import ssl
import sys
import threading

spec = importlib.util.spec_from_file_location("servers", pathlib.Path(__file__).with_name("servers.py"))
servers = importlib.util.module_from_spec(spec)
spec.loader.exec_module(servers)


def listen(folder, certificate, key, oldest, newest):
    listener = socket.socket()
    listener.bind(("127.0.0.1", 0))
    listener.listen(128)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.set_ciphers("DEFAULT:@SECLEVEL=0")
    context.load_cert_chain(str(folder / (certificate + ".pem")), str(folder / (key + ".key")))
    context.minimum_version = oldest
    context.maximum_version = newest

    def serve_one(sock):
        sock.settimeout(60)
        try:
            with context.wrap_socket(sock, server_side=True) as tls:
                tls.recv(1)
        except (OSError, ssl.SSLError):
            sock.close()

    def serve():
        while True:
            sock, _ = listener.accept()
            threading.Thread(target=serve_one, args=(sock,), daemon=True).start()
    threading.Thread(target=serve, daemon=True).start()
    return listener.getsockname()[1]


def main():
    folder = pathlib.Path(sys.argv[1]).resolve()
    servers.certificates(folder)
    # 1024 bits is below security level 2 and above level 1.
    servers.command("openssl", "req", "-new", "-newkey", "rsa:1024", "-noenc", "-subj",
                    "/CN=localhost", "-keyout", str(folder / "short.key"), "-out",
                    str(folder / "short.csr"))
    config = folder / "good.cnf"
    servers.command("openssl", "ca", "-batch", "-notext", "-config", str(config), "-in",
                    str(folder / "short.csr"), "-out", str(folder / "short.pem"), "-days", "2")
    version = ssl.TLSVersion
    ports = {
        "tls11": listen(folder, "good", "leaf", version.TLSv1_1, version.TLSv1_1),
        "tls12": listen(folder, "good", "leaf", version.TLSv1_2, version.TLSv1_2),
        "tls13": listen(folder, "good", "leaf", version.TLSv1_3, version.TLSv1_3),
        "both": listen(folder, "good", "leaf", version.TLSv1_2, version.TLSv1_3),
        "short": listen(folder, "short", "short", version.TLSv1_2, version.TLSv1_3),
    }
    print(json.dumps(ports), flush=True)
    sys.stdin.read()


if __name__ == "__main__":
    main()
