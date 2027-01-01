#!/usr/bin/env python3
"""Loopback HTTPS peers for `HttpClient` and `URL`. A request's path chooses the answer. What each
peer saw is written to a log, which `/log` on the plain port hands to the program under test.

Several runs of a test share one server, so each asks the control port for peers and a log of its
own: a process of this script with `peers` as its second argument."""
import base64
import json
import os
import pathlib
import socket
import ssl
import subprocess
import sys
import threading
import time
from servers import certificates

folder = pathlib.Path(sys.argv[1]).resolve()
seen = []
flipped = set()
# How the client ended its side of the connection that asked for `/goodbye`.
ended = []
has_ended = threading.Event()
lock = threading.Lock()
ports = {}


def note(line):
    with lock:
        seen.append(line)


def context(name="good", key="leaf", low=None, high=None):
    made = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    made.set_ciphers("DEFAULT:@SECLEVEL=0")
    made.load_cert_chain(folder / (name + ".pem"), folder / (key + ".key"))
    made.set_alpn_protocols(["http/1.1"])
    if low:
        made.minimum_version = low
    if high:
        made.maximum_version = high
    return made


def read_request(conn):
    data = b""
    while b"\r\n\r\n" not in data:
        more = conn.recv(16384)
        if not more:
            return None
        data += more
    head, _, body = data.partition(b"\r\n\r\n")
    lines = head.decode("latin1").split("\r\n")
    fields = [line.partition(":")[::2] for line in lines[1:]]
    fields = [(name, value.strip()) for name, value in fields]
    length = next((int(v) for n, v in fields if n.lower() == "content-length"), 0)
    if any(n.lower() == "transfer-encoding" for n, _ in fields):
        return lines[0], fields, chunked(conn, body)
    while len(body) < length:
        more = conn.recv(16384)
        if not more:
            break
        body += more
    return lines[0], fields, body


def chunked(conn, data):
    """The body of a chunked request, of which `data` is what has arrived."""
    body = b""
    while True:
        while b"\r\n" not in data:
            data += conn.recv(16384) or sys.exit()
        size, _, data = data.partition(b"\r\n")
        size = int(size, 16)
        while len(data) < size + 2:
            data += conn.recv(16384) or sys.exit()
        if not size:
            return body
        body += data[:size]
        data = data[size + 2:]


def reset(conn):
    """Ends the TCP stream without close_notify."""
    socket.socket(fileno=conn.detach()).close()


def notify(conn):
    """Sends close_notify and ends the stream."""
    try:
        conn.settimeout(60)
        conn.unwrap().close()
    except (OSError, ValueError):
        conn.close()


def answer(body, status="200 OK", extra=()):
    head = f"HTTP/1.1 {status}\r\n" + "".join(f"{line}\r\n" for line in extra)
    return (head + f"Content-Length: {len(body)}\r\n\r\n").encode() + body


SHOWN = ("authorization", "cookie", "cookie2", "proxy-authorization", "host")


def serve(conn, name, serial):
    """Answers requests on one connection until the path or the client ends it."""
    count = 0
    while True:
        request = read_request(conn)
        if request is None:
            return
        line, fields, body = request
        count += 1
        path = line.split(" ")[1]
        shown = [f"{n.lower()}={v}" for n, v in sorted(fields) if n.lower() in SHOWN
                 and n.lower() != "host"]
        note(" ".join([name, f"c{serial}.{count}", line, *shown]))
        route, _, rest = path.partition("?")
        if route == "/ok":
            conn.sendall(answer(f"ok {name}".encode()))
        elif route == "/goodbye":
            # The client is the one to close, and what it sends to do so is kept for `/ended`.
            conn.suppress_ragged_eofs = False
            conn.sendall(answer(b"bye", extra=["Connection: close"]))
            try:
                ended.append("cut" if conn.recv(1) else "close_notify")
            except OSError:
                ended.append("cut")
            has_ended.set()
            return
        elif route == "/ended":
            has_ended.wait(60)
            has_ended.clear()
            conn.sendall(answer(" ".join(ended).encode(), extra=["Connection: close"]))
            ended.clear()
            return
        elif route == "/once":
            conn.sendall(answer(f"ok {name}".encode(), extra=["Connection: close"]))
            return
        elif route == "/extra":
            # A second answer nobody asked for: in one record with the first, or in a record
            # of its own that leaves in the same packet.
            first = answer(b"real")
            second = answer(b"forged")
            # Darwin netinet/tcp.h: TCP_NOPUSH is 0x04, not exposed by Python.
            cork = 0x04 if sys.platform == "darwin" else socket.TCP_CORK
            conn.setsockopt(socket.IPPROTO_TCP, cork, 1)
            if rest == "split":
                # The second answer is behind the end of a long body, in the body's last record.
                first = answer(b"r" * 20000)
                conn.sendall(first[:16000])
                conn.sendall(first[16000:] + second)
            elif rest == "records":
                conn.sendall(first + second)
            else:
                conn.sendall(first)
                conn.sendall(second)
            conn.setsockopt(socket.IPPROTO_TCP, cork, 0)
        elif route == "/garbled":
            os.write(conn.fileno(), b"\x17\x03\x03\x00\x20" + bytes(32))
            conn.recv(1)
            return
        elif route == "/drop-once":
            # The first of these since the last `/log` gets no answer.
            with lock:
                first = "drop" not in flipped
                flipped.add("drop")
            if first:
                return reset(conn)
            conn.sendall(answer(b"again"))
        elif route.endswith("/login-close"):
            wanted = "Basic " + base64.b64encode(b"user:secret").decode()
            if any(n.lower() == "authorization" and v == wanted for n, v in fields):
                conn.sendall(answer(b"in", extra=["Connection: close"]))
            else:
                conn.sendall(answer(b"who", "401 Unauthorized",
                                    ['WWW-Authenticate: Basic realm="r"', "Connection: close"]))
            return
        elif route == "/proxy407":
            # A server that asks for the login of a proxy.
            conn.sendall(answer(b"who", "407 Proxy Authentication Required",
                                ['Proxy-Authenticate: Basic realm="p"']))
        elif route == "/echo":
            conn.sendall(answer(body))
        elif route == "/silent":
            conn.recv(1)
            return
        elif route == "/drop":
            return reset(conn)
        elif route == "/drop-notify":
            return notify(conn)
        elif route == "/cut-head":
            conn.sendall(b"HTTP/1.1 200 OK\r\nContent-Le")
            return reset(conn) if rest == "reset" else notify(conn)
        elif route in ("/length", "/chunked", "/close"):
            # rest: whole, short or cut inside a chunk, then how the stream ends.
            size, _, end = rest.partition("-")
            if route == "/length":
                declared = 6 if size == "whole" else 20
                conn.sendall(f"HTTP/1.1 200 OK\r\nContent-Length: {declared}\r\n\r\nabcdef"
                             .encode())
            elif route == "/chunked":
                chunk = b"abc" if size == "inside" else b"abcdef\r\n"
                conn.sendall(b"HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n6\r\n" + chunk)
                if size == "whole":
                    conn.sendall(b"0\r\n\r\n")
            else:
                conn.sendall(b"HTTP/1.1 200 OK\r\nConnection: close\r\n\r\nabcdef")
            if end == "reset":
                return reset(conn)
            return notify(conn)
        elif route == "/redirect":
            code, _, target = rest.partition(",")
            for key, port in ports.items():
                target = target.replace("~" + key + "~", str(port))
            conn.sendall(answer(b"", f"{code} Moved", [f"Location: {target}"]))
        elif route == "/set-cookie":
            conn.sendall(answer(b"set", extra=["Set-Cookie: plain=1; Path=/",
                                               "Set-Cookie: secret=2; Path=/; Secure"]))
        elif route == "/login":
            wanted = "Basic " + base64.b64encode(b"user:secret").decode()
            if any(n.lower() == "authorization" and v == wanted for n, v in fields):
                conn.sendall(answer(b"in"))
            else:
                conn.sendall(answer(b"who", "401 Unauthorized",
                                    ['WWW-Authenticate: Basic realm="r"']))
        else:
            conn.sendall(answer(b"none", "404 Not Found"))


connections = [0]


def listen(name, handle):
    listener = socket.socket()
    listener.bind(("127.0.0.1", 0))
    listener.listen(128)
    ports[name] = listener.getsockname()[1]

    def run(sock, serial):
        sock.settimeout(60)
        try:
            handle(sock, serial)
        except (OSError, ValueError) as failed:
            if "TLS_PEER_TRACE" in __import__("os").environ:
                print(name, failed, file=sys.stderr)
        finally:
            sock.close()

    def accept():
        while True:
            sock, _ = listener.accept()
            with lock:
                connections[0] += 1
                serial = connections[0]
            threading.Thread(target=run, args=(sock, serial), daemon=True).start()

    threading.Thread(target=accept, daemon=True).start()


def secure(name, made, later=None):
    """`later` is what every connection after the first since the last `/log` is shown."""
    def handle(sock, serial):
        chosen = made
        if later:
            with lock:
                chosen = later if name in flipped else made
                flipped.add(name)
        conn = chosen.wrap_socket(sock, server_side=True)
        if conn.selected_alpn_protocol() not in (None, "http/1.1"):
            note(f"{name} offered {conn.selected_alpn_protocol()}")
        try:
            serve(conn, name, serial)
        finally:
            conn.close()
    listen(name, handle)


def both(name, made):
    """One port that speaks TLS to a client that does, and plain http to one that does not."""
    def handle(sock, serial):
        if sock.recv(1, socket.MSG_PEEK) != b"\x16":
            return serve(sock, name, serial)
        conn = made.wrap_socket(sock, server_side=True)
        try:
            serve(conn, name, serial)
        finally:
            conn.close()
    listen(name, handle)


def plain(sock, serial):
    request = sock.recv(65536, socket.MSG_PEEK)
    if request.startswith(b"\x16"):
        note("plain got a hello")
        sock.recv(65536)
        sock.sendall(answer(b"no", "400 Bad Request", ["Connection: close"]))
        return
    if request.startswith(b"GET /log "):
        read_request(sock)
        with lock:
            text = "".join(line + "\n" for line in seen)
            seen.clear()
            flipped.clear()
        sock.sendall(answer(text.encode(), extra=["Connection: close"]))
        return
    serve(sock, "plain", serial)


def hangup(sock, serial):
    note("hangup accepted")
    # An end and no reset, whether the client has sent by now or not.
    sock.shutdown(socket.SHUT_WR)
    while sock.recv(16384):
        pass


def hangup_hello(sock, serial):
    sock.recv(16384)
    note("hangup-hello read the hello")


def mute(sock, serial):
    while sock.recv(16384):
        pass


def relay(source, target, name=None):
    """Copies one direction. With a `name`, what a client sends must not be readable."""
    try:
        while data := source.recv(16384):
            if name and (b" HTTP/1." in data or b"Cookie" in data):
                note(f"{name} got bytes in the clear")
            target.sendall(data)
        target.shutdown(socket.SHUT_WR)
    except OSError:
        pass


def pipe(sock, upstream, name):
    other = threading.Thread(target=relay, args=(upstream, sock), daemon=True)
    other.start()
    relay(sock, upstream, name)
    other.join(60)
    upstream.close()


def tap(name, target):
    """A peer in front of `target` that looks at every byte a client sends."""
    def handle(sock, serial):
        pipe(sock, socket.create_connection(("127.0.0.1", ports[target])), name)
    listen(name, handle)


def proxy(name, mode):
    def handle(sock, serial):
        count = 0
        while True:
            request = read_request(sock)
            if request is None:
                return
            line, fields, _ = request
            count += 1
            login = [f"{n.lower()}={v}" for n, v in fields
                     if n.lower() in ("proxy-authorization", "authorization", "cookie", "cookie2")]
            note(" ".join([name, f"c{serial}.{count}", line, *login]))
            if not line.startswith("CONNECT "):
                sock.sendall(answer(b"forwarded"))
                continue
            if mode == "refuse":
                sock.sendall(answer(b"no", "403 Forbidden"))
                continue
            if mode == "mute":
                return mute(sock, serial)
            if mode == "drop":
                return
            if mode == "early":
                sock.sendall(b"HTTP/1.1 200 Connection established\r\n\r\nHTTP/1.1 200 OK\r\n"
                             b"Content-Length: 6\r\n\r\nforged")
                return mute(sock, serial)
            wanted = "Basic " + base64.b64encode(b"proxy:pass").decode()
            # A late proxy asks for no login until it has opened a tunnel since the last `/log`.
            asks = mode == "login"
            if mode == "late":
                with lock:
                    asks = name in flipped
                    flipped.add(name)
            if asks and not any(
                    n.lower() == "proxy-authorization" and v == wanted for n, v in fields):
                sock.sendall(answer(b"who", "407 Proxy Authentication Required",
                                    ['Proxy-Authenticate: Basic realm="p"']))
                continue
            host, _, port = line.split(" ")[1].rpartition(":")
            upstream = socket.create_connection(("127.0.0.1", int(port)))
            sock.sendall(b"HTTP/1.1 200 Connection established\r\n\r\n")
            pipe(sock, upstream, name)
            return

    listen(name, handle)


def exactly(sock, count):
    data = b""
    while len(data) < count:
        more = sock.recv(count - len(data))
        if not more:
            raise OSError("the client is gone")
        data += more
    return data


def socks(name, grants):
    """A SOCKS 5 proxy without a login. Every name is this machine."""
    def handle(sock, serial):
        exactly(sock, exactly(sock, 2)[1])
        sock.sendall(b"\5\0")
        kind = exactly(sock, 4)[3]
        if kind == 3:
            asked = exactly(sock, exactly(sock, 1)[0]).decode()
        else:
            asked = f"address of {len(exactly(sock, 4 if kind == 1 else 16))} bytes"
        port = int.from_bytes(exactly(sock, 2), "big")
        note(f"{name} c{serial}.1 {asked}:{port}")
        if not grants:
            sock.sendall(b"\5\5\0\1" + bytes(6))
            return
        upstream = socket.create_connection(("127.0.0.1", port))
        sock.sendall(b"\5\0\0\1" + bytes(6))
        pipe(sock, upstream, name)
    listen(name, handle)


def control(sock, serial):
    read_request(sock)
    made = subprocess.Popen([sys.executable, __file__, str(folder), "peers"],
                            stdin=subprocess.PIPE, stdout=subprocess.PIPE)
    started.append(made)
    # A test has four runs at once; a long series of them must not leave a process each.
    if len(started) > 8:
        started.pop(0).kill()
    theirs = json.loads(made.stdout.readline())
    text = "".join(f"{name} {port}\n" for name, port in theirs.items())
    sock.sendall(answer(text.encode(), extra=["Connection: close"]))


started = []
if sys.argv[2:] == ["peers"]:
    secure("good", context())
    secure("tls12", context(high=ssl.TLSVersion.TLSv1_2))
    secure("tls13", context(low=ssl.TLSVersion.TLSv1_3))
    secure("other", context())
    secure("unknown", context("unknown-root"))
    secure("wrongname", context("wrong-name"))
    secure("expired", context("expired"))
    secure("flip", context(), context("wrong-name"))
    secure("partial", context("wildcard-partial"))
    tap("tapped", "good")
    tap("tapped_wrong", "wrongname")
    both("both", context())
    listen("plain", plain)
    listen("hangup", hangup)
    listen("hangup_hello", hangup_hello)
    listen("mute", mute)
    proxy("proxy", "open")
    proxy("proxy_login", "login")
    proxy("proxy_refuse", "refuse")
    proxy("proxy_mute", "mute")
    proxy("proxy_drop", "drop")
    proxy("proxy_early", "early")
    proxy("proxy_late", "late")
    socks("socks", True)
    socks("socks_refuse", False)
else:
    certificates(folder)
    listen("control", control)
print(json.dumps(ports), flush=True)
sys.stdin.read()
