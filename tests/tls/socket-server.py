#!/usr/bin/env python3
"""A correct loopback TLS peer for our socket lifecycle tests, with no protocol mutations."""
import json
import pathlib
import socket
import ssl
import sys
import threading
from servers import certificates

folder = pathlib.Path(sys.argv[1]).resolve()
certificates(folder)
context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
context.load_cert_chain(folder / 'good.pem', folder / 'leaf.key')
context12 = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
context12.minimum_version = context12.maximum_version = ssl.TLSVersion.TLSv1_2
context12.load_cert_chain(folder / 'good.pem', folder / 'leaf.key')

def listener():
    sock = socket.socket()
    sock.bind(('127.0.0.1', 0)); sock.listen(128)
    return sock

def serve(listener, silent=False, duplex=False, legacy=False):
    def one(raw):
        raw.settimeout(60)
        try:
            if silent:
                while raw.recv(16384):
                    pass
                return
            with (context12 if legacy else context).wrap_socket(raw, server_side=True) as tls:
                if duplex:
                    # Deliberately fill our send side before reading the client's full send side.
                    tls.sendall(b'*' * 4_000_000)
                    remaining = 4_000_000
                    while remaining:
                        data = tls.recv(min(16384,remaining))
                        if not data or data != b'*' * len(data):
                            raise ValueError('bad duplex payload')
                        remaining -= len(data)
                    tls.unwrap().close()
                    return
                tls.sendall(b'ab')
                total = b''
                while True:
                    chunk = tls.recv(16384)
                    if not chunk:
                        break
                    total += chunk
                if any(x not in (42, 99) for x in total) or len(total) > 2:
                    (folder / 'invalid-payload').write_text(repr(total))
                try:
                    tls.unwrap().close()
                except (OSError, ssl.SSLError):
                    pass
        except (OSError, ssl.SSLError):
            raw.close()
    while True:
        sock, _ = listener.accept()
        threading.Thread(target=one, args=(sock,), daemon=True).start()

normal, silent, duplex, tls12 = listener(), listener(), listener(), listener()
threading.Thread(target=serve, args=(normal,), daemon=True).start()
threading.Thread(target=serve, args=(silent, True), daemon=True).start()
threading.Thread(target=serve, args=(duplex, False, True), daemon=True).start()
threading.Thread(target=serve, args=(tls12, False, False, True), daemon=True).start()
print(json.dumps({'tls12': tls12.getsockname()[1], 'duplex': duplex.getsockname()[1], 'normal': normal.getsockname()[1], 'silent': silent.getsockname()[1]}), flush=True)
sys.stdin.buffer.read()
