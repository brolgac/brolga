"""An HTTP peer that ends or resets a kept connection, for `UrlHttpEnded.java`.

    ending_peer.py FOLDER

Prints its port, and then a line `CONNECTION PATH` for each request, before it answers. A moment after
it has answered a path that ends in `/one` it ends the connection, or resets it when the path has
`/reset/` in it, and puts a file named after the path's number into FOLDER. It runs until its input ends.

It is a process of its own because an end arrives only once every copy of the socket is closed. The
test program starts other programs all the time, and each has a copy between its fork and its exec.
"""

import os
import re
import socket
import struct
import sys
import threading
import time


def request(peer):
    """The path of the next request, or None when the client has ended the connection."""
    head = b""
    while not head.endswith(b"\r\n\r\n"):
        line = peer.readline()
        if not line:
            return None
        head += line
    if re.search(rb"(?i)\r\ntransfer-encoding: chunked\r\n", head):
        body = b""
        while not body.endswith(b"0\r\n\r\n"):
            line = peer.readline()
            assert line, "the body ended early"
            body += line
    elif length := re.search(rb"(?i)\r\ncontent-length: (\d+)\r\n", head):
        assert len(peer.read(int(length[1]))) == int(length[1]), "the body ended early"
    return head.split(b" ")[1].decode()


def answer(number, connection, folder):
    with connection, connection.makefile("rb") as peer:
        while path := request(peer):
            print(number, path, flush=True)
            connection.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok")
            if path.endswith("/one"):
                time.sleep(0.05)
                if "/reset/" in path:
                    connection.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
                break
        else:
            return
    # Both `with` items are closed here, so the end is on its way.
    open(os.path.join(folder, path.split("/")[-2]), "w").close()


def accept(listener, folder):
    for number in range(1 << 30):
        connection, _ = listener.accept()
        threading.Thread(target=answer, args=(number, connection, folder), daemon=True).start()


listener = socket.create_server(("127.0.0.1", 0), backlog=64)
print(listener.getsockname()[1], flush=True)
threading.Thread(target=accept, args=(listener, sys.argv[1]), daemon=True).start()
sys.stdin.read()
