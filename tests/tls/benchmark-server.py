#!/usr/bin/env python3
"""Loopback HTTP over ordinary TLS, shared by brolga, JSSE and curl measurements."""
import asyncio
import json
import pathlib
import ssl
import sys
from servers import certificates

async def main():
    folder = pathlib.Path(sys.argv[1]).resolve()
    certificates(folder)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(folder / 'good.pem', folder / 'leaf.key')
    async def connection(reader, writer):
        try:
            while True:
                header = await reader.readuntil(b'\r\n\r\n')
                first = header.split(b'\r\n')[0]
                size = 0
                for row in header.split(b'\r\n')[1:]:
                    if row.lower().startswith(b'content-length:'):
                        size = int(row.split(b':')[1])
                received = 0
                while received < size:
                    chunk = await reader.readexactly(min(16384,size-received))
                    if chunk != b'*' * len(chunk):
                        raise ValueError('corrupt upload')
                    received += len(chunk)
                down = 100_000_000 if b'/down ' in first else 64
                writer.write(f'HTTP/1.1 200 OK\r\nContent-Length: {down}\r\n\r\n'.encode())
                remaining = down
                while remaining:
                    count = min(16384, remaining)
                    writer.write(b'*' * count)
                    remaining -= count
                    await writer.drain()
        except (OSError, asyncio.IncompleteReadError, ConnectionError):
            pass
        finally:
            writer.close()
    server = await asyncio.start_server(connection,'127.0.0.1',0,ssl=context,backlog=1024)
    print(json.dumps({'port':server.sockets[0].getsockname()[1]}),flush=True)
    async with server:
        await server.serve_forever()
asyncio.run(main())
