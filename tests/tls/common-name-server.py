#!/usr/bin/env python3
"""Loopback peers for TlsCommonName: a TLS server for each certificate, and a proxy that tunnels.

A server answers one request a connection. What reaches a server that should be refused is kept in
`leaked`, in the folder of the certificates."""
import json
import pathlib
import socket
import ssl
import sys
import threading

from servers import certificates

folder = pathlib.Path(sys.argv[1]).resolve()
ACCEPTED = ("good", "san-only-fits", "under-constrained-here")


def listen(handle):
    listener = socket.socket()
    listener.bind(("127.0.0.1", 0))
    listener.listen(128)

    def run(sock):
        sock.settimeout(60)
        try:
            handle(sock)
        except OSError:
            pass  # The client refused the peer, or ended its side.
        finally:
            sock.close()

    def accept():
        while True:
            sock, _ = listener.accept()
            threading.Thread(target=run, args=(sock,), daemon=True).start()

    threading.Thread(target=accept, daemon=True).start()
    return listener.getsockname()[1]


def head(sock):
    data = b""
    while b"\r\n\r\n" not in data:
        more = sock.recv(16384)
        if not more:
            return None
        data += more
    return data


def server(name):
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    chain = folder / (name + "-chain.pem")
    context.load_cert_chain(chain if chain.exists() else folder / (name + ".pem"), folder / "leaf.key")

    def handle(sock):
        with context.wrap_socket(sock, server_side=True) as conn:
            if head(conn) is None:
                return
            if name not in ACCEPTED:
                (folder / "leaked").write_text(name)
            conn.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok")
            conn.unwrap()  # Sends close_notify.

    return listen(handle)


def relay(source, target):
    try:
        while data := source.recv(16384):
            target.sendall(data)
        target.shutdown(socket.SHUT_WR)
    except OSError:
        pass


def tunnel(sock):
    request = head(sock)
    if request is None:
        return
    port = int(request.split(b" ")[1].rpartition(b":")[2])
    with socket.create_connection(("127.0.0.1", port)) as upstream:
        sock.sendall(b"HTTP/1.1 200 Connection established\r\n\r\n")
        back = threading.Thread(target=relay, args=(upstream, sock), daemon=True)
        back.start()
        relay(sock, upstream)
        back.join(60)


certificates(folder)
names = ["good", "wrong-name", "cn-only", "cn-ip-san", "cn-email-san", "cn-uri-san", "cn-other-dns",
         "cn-wildcard", "cn-address", "cn-address-dns", "san-only-fits", "under-constrained-here",
         "under-constrained-away"]
ports = {name: server(name) for name in names}
ports["proxy"] = listen(tunnel)
print(json.dumps(ports), flush=True)
sys.stdin.read()
