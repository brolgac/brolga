#!/usr/bin/env python3
"""Correct loopback peers for our failure handling: echo, a refused certificate, early ends."""
import json
import pathlib
import socket
import ssl
import sys
import threading
from servers import certificates

folder = pathlib.Path(sys.argv[1]).resolve()
certificates(folder)


def context(name, key="leaf"):
    made = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    made.load_cert_chain(folder / (name + ".pem"), folder / (key + ".key"))
    return made


trusted = context("good")
refused = context("self-signed", "self-signed")
trusted12 = context("good")
trusted12.maximum_version = ssl.TLSVersion.TLSv1_2
trusted13 = context("good")
trusted13.minimum_version = ssl.TLSVersion.TLSv1_3


def echo(raw):
    with trusted.wrap_socket(raw, server_side=True) as tls:
        while data := tls.recv(16384):
            tls.sendall(data)


def distrusted(raw):
    """Whatever the client sends as application data would be a leak, so it is written down."""
    with refused.wrap_socket(raw, server_side=True) as tls:
        if data := tls.recv(16384):
            (folder / "leaked").write_bytes(data)


def truncate(raw):
    tls = trusted.wrap_socket(raw, server_side=True)
    tls.recv(16384)
    tls.sendall(b"SECRETFROMPEER")
    # The TCP end without close_notify.
    socket.socket(fileno=tls.detach()).close()


def closing(raw):
    raw.recv(16384)


def ending(raw, end, made=trusted):
    """Sends six bytes, then, where `end`, its close_notify, and takes whatever else arrives. A peer
    that has not ended answers the client's close_notify with its own."""
    incoming, outgoing = ssl.MemoryBIO(), ssl.MemoryBIO()
    tls = made.wrap_bio(incoming, outgoing, server_side=True)

    def feed():
        raw.sendall(outgoing.read())
        data = raw.recv(16384)
        if not data:
            raise OSError("the client left")
        incoming.write(data)

    def pump(step):
        while True:
            try:
                return step()
            except ssl.SSLWantReadError:
                feed()

    pump(tls.do_handshake)
    tls.write(b"abcdef")
    if end:
        try:
            tls.unwrap()
        except ssl.SSLWantReadError:
            pass
    else:
        try:
            while pump(lambda: tls.read(16384)):
                pass
        except ssl.SSLZeroReturnError:
            pass
        tls.unwrap()
    raw.sendall(outgoing.read())
    # Read to the client's end, so that closing never resets what it has yet to read.
    while raw.recv(16384):
        pass


def open_ended(raw):
    ending(raw, False)


def ended(raw):
    ending(raw, True)


def ended12(raw):
    ending(raw, True, trusted12)


def only13(raw):
    ending(raw, True, trusted13)


def anonymous(raw):
    """A client that offers anonymous suites only. Writes down whether the program's server answered
    it with a handshake record or with an alert."""
    offering = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    offering.check_hostname = False
    offering.verify_mode = ssl.CERT_NONE
    offering.maximum_version = ssl.TLSVersion.TLSv1_2
    offering.set_ciphers("aNULL:@SECLEVEL=0")
    incoming, outgoing = ssl.MemoryBIO(), ssl.MemoryBIO()
    tls = offering.wrap_bio(incoming, outgoing)
    try:
        tls.do_handshake()
    except ssl.SSLWantReadError:
        pass
    raw.sendall(outgoing.read())
    first = raw.recv(16384)
    if first:
        with (folder / "anonymous").open("a") as verdicts:
            verdicts.write("answered\n" if first[0] == 22 else "refused\n")


def listen(serve):
    listener = socket.socket()
    listener.bind(("127.0.0.1", 0))
    listener.listen(128)

    def one(raw):
        raw.settimeout(60)
        try:
            serve(raw)
        except (OSError, ssl.SSLError):
            pass
        finally:
            raw.close()

    def accept():
        while True:
            raw, _ = listener.accept()
            threading.Thread(target=one, args=(raw,), daemon=True).start()

    threading.Thread(target=accept, daemon=True).start()
    return listener.getsockname()[1]


print(json.dumps({name: listen(serve) for name, serve in
                  [("echo", echo), ("distrusted", distrusted), ("truncate", truncate),
                   ("closing", closing), ("open", open_ended), ("ended", ended),
                   ("ended12", ended12), ("only13", only13),
                   ("anonymous", anonymous)]}), flush=True)
sys.stdin.buffer.read()
