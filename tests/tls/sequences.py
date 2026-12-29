#!/usr/bin/env python3
"""Seeded real-socket plans against the JVM; all peers listen on loopback."""
import argparse
import collections
import concurrent.futures
import json
import os
import pathlib
import re
import shutil
import socket
import ssl
import struct
import subprocess
import sys
import tempfile
import threading
import time
import zlib

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parents[1]
# A limit that only a hang reaches, also under GC stress and ASan with six jobs. TLS_PATIENCE, in
# milliseconds, shortens it here and in the client for a run that expects hangs.
PATIENCE = int(os.environ.get('TLS_PATIENCE', '60000')) / 1000
# The families of TlsSequences.java; a seed's remainder picks one.
FAMILIES = 20


def certificates(folder):
    folder.mkdir(parents=True, exist_ok=True)
    if (folder / 'trust.p12').exists():
        return
    def run(*args):
        subprocess.run(args, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    run('openssl', 'req', '-x509', '-newkey', 'rsa:2048', '-noenc', '-days', '3',
        '-subj', '/CN=localhost', '-addext', 'subjectAltName=DNS:localhost,IP:127.0.0.1',
        '-keyout', str(folder / 'key.pem'), '-out', str(folder / 'root.pem'))
    run('keytool', '-importcert', '-noprompt', '-alias', 'local', '-file', str(folder / 'root.pem'),
        '-keystore', str(folder / 'trust.p12'), '-storepass', 'changeit', '-storetype', 'PKCS12')


def listener(buffer=0, backlog=16):
    sock = socket.socket()
    if buffer:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, buffer)
    sock.bind(('127.0.0.1', 0))
    sock.listen(backlog)
    sock.settimeout(PATIENCE)
    return sock


def payload(start, count):
    return bytes((i * 17 + 11 + (i >> 8) * 31 + (i >> 14) * 7) & 255 for i in range(start, start + count))


# Above every plan's writes, so a writer that is never stopped cannot take the machine's memory.
MOST = 1 << 28


class Tls:
    """The peer's end of one connection. Records go through memory, so that the peer can send
    close_notify without waiting for the client's, and hold back a part of a record."""

    def __init__(self, raw, context):
        self.raw = raw
        self.incoming = ssl.MemoryBIO()
        self.outgoing = ssl.MemoryBIO()
        self.object = context.wrap_bio(self.incoming, self.outgoing, server_side=True)
        self.received = bytearray()
        self.ended = None
        self.sent = 0

    def flush(self):
        data = self.outgoing.read()
        if data:
            self.raw.sendall(data)

    def step(self, operation):
        while True:
            try:
                result = operation()
            except ssl.SSLWantReadError:
                self.flush()
                data = self.raw.recv(65536)
                if data:
                    self.incoming.write(data)
                else:
                    self.incoming.write_eof()
                continue
            self.flush()
            return result

    def notify(self):
        """Sends close_notify without waiting for the client's."""
        try:
            self.object.unwrap()
        except ssl.SSLWantReadError:
            pass
        self.flush()

    def read_to(self, count):
        """Reads until `count` bytes of the client's have arrived, or its stream has ended:
        by close_notify, without one, or by a reset. A broken record raises ssl.SSLError."""
        while self.ended is None and (count is None or len(self.received) < count):
            try:
                chunk = self.step(lambda: self.object.read(65536))
                if chunk:
                    self.received += chunk
                    if len(self.received) > MOST:
                        raise ValueError('the client sent more than any plan asks for')
                else:
                    self.ended = 'notify'
            except ssl.SSLZeroReturnError:
                self.ended = 'notify'
            except ssl.SSLEOFError:
                # Also what a JVM's close gives under TLS 1.3 when no close_notify of the
                # peer's preceded it, with the transport still open.
                self.ended = 'eof'
            except (ConnectionResetError, BrokenPipeError):
                self.ended = 'reset'

    def send(self, count):
        data = payload(self.sent, count)
        self.sent += count
        if data:
            self.step(lambda: self.object.write(data))


class Peer:
    def __init__(self, folder):
        self.socket = listener()
        self.stopping = threading.Event()
        self.threads = []
        self.failures = []
        self.contexts = {}
        for name, version in [('TLSv1.2', ssl.TLSVersion.TLSv1_2), ('TLSv1.3', ssl.TLSVersion.TLSv1_3)]:
            ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            ctx.load_cert_chain(folder / 'root.pem', folder / 'key.pem')
            ctx.minimum_version = ctx.maximum_version = version
            self.contexts[name] = ctx
        self.thread = threading.Thread(target=self.serve)
        self.thread.start()

    def serve(self):
        while not self.stopping.is_set():
            try:
                control, _ = self.socket.accept()
            except TimeoutError:
                continue
            except OSError:
                break
            if self.stopping.is_set():
                control.close()
                break
            thread = threading.Thread(target=self.plan, args=(control,))
            self.threads = [t for t in self.threads if t.is_alive()]
            self.threads.append(thread)
            thread.start()

    def plan(self, control):
        """Does what the client says, one command a line."""
        opened = []
        with control, control.makefile('rwb', buffering=0) as stream:
            control.settimeout(PATIENCE)
            control.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)

            def say(text):
                stream.write((text + '\n').encode())

            data = raw = tls = context = None
            held = b''

            def accept():
                nonlocal raw
                if raw is None:
                    raw, _ = data.accept()
                    opened.append(raw)
                    raw.settimeout(PATIENCE)
                    raw.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)

            def raw_end():
                accept()
                count = 0
                try:
                    while chunk := raw.recv(65536):
                        count += len(chunk)
                except ConnectionResetError:
                    pass
                say(f'ended {count}')

            try:
                while line := stream.readline():
                    command, *words = line.decode().split()
                    if command == 'listen':
                        context = self.contexts[words[0]]
                        data = listener(int(words[1]))
                        opened.append(data)
                        say(f'port {data.getsockname()[1]}')
                    elif command == 'full':
                        # A queue that holds one connection nobody accepts drops the next SYN.
                        full = listener(backlog=0)
                        opened.append(full)
                        opened.append(socket.create_connection(full.getsockname(), PATIENCE))
                        try:
                            socket.create_connection(full.getsockname(), 0.1).close()
                            raise ValueError('this machine connects past a full queue')
                        except TimeoutError:
                            say(f'port {full.getsockname()[1]}')
                    elif command == 'hello':
                        accept()
                        if not raw.recv(1, socket.MSG_PEEK):
                            raise ValueError('no ClientHello')
                        say('hello')
                    elif command == 'shake':
                        accept()
                        tls = Tls(raw, context)
                        tls.step(tls.object.do_handshake)
                        say('shaken')
                    elif command == 'shake-refused':
                        # The client sends no more than its first flight, so this cannot finish.
                        try:
                            refused = Tls(raw, context)
                            refused.step(refused.object.do_handshake)
                        except (ssl.SSLError, OSError):
                            # A server closes what it refuses.
                            raw.close()
                            say('refused')
                        else:
                            say('peer-error the handshake finished')
                    elif command == 'fail':
                        # Takes the ClientHello, then ends the handshake: each a conforming end.
                        raw.recv(65536)
                        if words[0] == 'alert':
                            # A fatal handshake_failure.
                            raw.sendall(bytes([21, 3, 3, 0, 2, 2, 40]))
                        else:
                            if words[0] == 'reset':
                                raw.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack('ii', 1, 0))
                            raw.close()
                        say('failed')
                    elif command == 'raw-end':
                        raw_end()
                    elif command == 'raw-end-after-close':
                        say('closing')
                        raw_end()
                    elif command == 'send':
                        tls.send(int(words[0]))
                        say('sent')
                    elif command == 'try-send':
                        # The client may have shut its input, or gone.
                        try:
                            tls.send(int(words[0]))
                        except (ConnectionResetError, BrokenPipeError):
                            pass
                        say('sent')
                    elif command == 'cut':
                        data_part = payload(tls.sent, int(words[0]))
                        tls.sent += len(data_part)
                        tls.object.write(data_part)
                        record = tls.outgoing.read()
                        # A part of the first record: its header and one byte of its body.
                        raw.sendall(record[:6])
                        held = record[6:]
                        say('cut')
                    elif command == 'rest':
                        raw.sendall(held)
                        say('sent')
                    elif command == 'recv':
                        wanted = int(words[0])
                        tls.read_to(wanted)
                        if len(tls.received) != wanted:
                            raise ValueError(f'{len(tls.received)} bytes, not {wanted}, ended {tls.ended}')
                        say(f'got {wanted} {zlib.crc32(tls.received)}')
                    elif command == 'data':
                        say(f'data {len(tls.received)}')
                        control.sendall(tls.received)
                    elif command == 'notify':
                        tls.notify()
                        say('notified')
                    elif command in ('drain', 'bye'):
                        if tls is None:
                            raise ValueError('no handshake')
                        if command == 'bye':
                            # Sent ahead of the client's close: a JVM's close can wait for it.
                            tls.notify()
                            say('notified')
                        tls.read_to(None)
                        say(f'end {len(tls.received)} {zlib.crc32(tls.received)} {tls.ended}')
                    elif command in ('drop', 'reset'):
                        if command == 'reset':
                            raw.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack('ii', 1, 0))
                        raw.close()
                        say('dropped')
                    else:
                        raise ValueError('unknown command ' + command)
            except ssl.SSLEOFError as error:
                # A missing close_notify, which is no broken record.
                try:
                    say('peer-error ' + str(error))
                except OSError:
                    pass
            except ssl.SSLError as error:
                self.failures.append(str(error))
                try:
                    say('broken ' + str(error))
                except OSError:
                    pass
            except (OSError, ValueError) as error:
                try:
                    say('peer-error ' + str(error))
                except OSError:
                    pass
            finally:
                for sock in opened:
                    sock.close()

    def close(self):
        self.stopping.set()
        # Wake accept without leaving a handler behind.
        with socket.create_connection(self.socket.getsockname()):
            pass
        self.thread.join()
        self.socket.close()
        for thread in self.threads:
            thread.join()


def build(folder, options):
    classes = folder / 'classes'
    subprocess.run(['javac', '-proc:none', '-d', str(classes), str(HERE / 'TlsSequences.java')], check=True)
    if options.classes:
        return options.classes
    library = options.stdlib or folder / 'stdlib'
    if not options.stdlib:
        subprocess.run([options.brolgac, f'--build-stdlib={library}'], check=True)
    subprocess.run([options.brolgac, '-cp', str(classes), f'--stdlib={library}',
                    '--main=TlsSequences', '-o', str(folder / 'driver')], check=True)
    return classes


def commands(folder, classes, program):
    certs = folder / 'certs'
    java = ['java', '-Xms16m', '-Xmx128m', '-Dtls.oracle=true',
            f'-Djavax.net.ssl.trustStore={certs / "trust.p12"}',
            '-Djavax.net.ssl.trustStorePassword=changeit', '-cp', str(classes), 'TlsSequences']
    return java, program


def run(folder, command, first, count, drop=0, size=-1, turns=-1, threads=-1, survey=False):
    """One client over its own peer: status, standard output and standard error."""
    certs = folder / 'certs'
    peer = Peer(certs)
    env = dict(os.environ, SSL_CERT_FILE=str(certs / 'root.pem'),
               TLS_CONTROL_PORT=str(peer.socket.getsockname()[1]),
               LSAN_OPTIONS=os.environ.get('LSAN_OPTIONS', '') +
               f':suppressions={HERE / "lsan.supp"}:print_suppressions=0')
    if survey:
        env['TLS_SURVEY'] = '1'
    args = list(map(str, (first, count, drop, size, turns, threads)))
    limit = ['prlimit', '--core=1:1', '--'] if shutil.which('prlimit') else []
    try:
        result = subprocess.run(limit + command + args, env=env, capture_output=True, text=True,
                                errors='replace', timeout=3 * PATIENCE + count)
        status, out, err = result.returncode, result.stdout, result.stderr
    except subprocess.TimeoutExpired as error:
        status = 124
        out, err = ((b or b'').decode(errors='replace') for b in (error.stdout, error.stderr))
    finally:
        peer.close()
    if peer.failures:
        status, err = status or 1, err + ''.join(f'peer got a broken record: {f}\n' for f in peer.failures)
    return status, out, err


def differs(results):
    """The index of the first seed whose lines differ, or that a failed side did not finish."""
    lines = [r[1].splitlines() for r in results]
    for index, pair in enumerate(zip(*lines)):
        if pair[0] != pair[1]:
            return index
    if any(r[0] != 0 for r in results) or len(lines[0]) != len(lines[1]):
        return min(map(len, lines))
    return None


def compare(folder, classes, program, first, count, drop=0, size=-1, turns=-1, threads=-1):
    results = [run(folder, command, first, count, drop, size, turns, threads)
               for command in commands(folder, classes, program)]
    return differs(results) is None, results


def shrink(folder, classes, program, seed):
    okay, original = compare(folder, classes, program, seed, 1)
    if okay:
        return {'seed': seed, 'reproduces': False, 'results': original}

    def signature(results):
        if results[0][0] != 0:
            return None
        error = re.search(r'(?:AssertionError|Exception|Error): ([^\n]+)', results[1][2])
        return (results[1][0], re.sub(r'\d+', 'N', error[1]) if error else 'output')

    wanted = signature(original)
    if wanted is None:
        return {'seed': seed, 'invalid-jvm-plan': original}
    chosen = [0, -1, -1, -1]

    def keeps(trial):
        okay, result = compare(folder, classes, program, seed, 1, *trial)
        return not okay and signature(result) == wanted

    for bit in range(4):
        trial = chosen.copy()
        trial[0] |= 1 << bit
        if keeps(trial):
            chosen = trial
    for field, values in ((1, [0, 1, 2, 16383, 16384, 16385]), (2, [1, 2, 3]), (3, [1, 2, 3])):
        for value in values:
            trial = chosen.copy()
            trial[field] = value
            if keeps(trial):
                chosen = trial
                break
    return {'seed': seed, 'drop-mask,size,turns,threads': chosen,
            'replay-args': [seed, 1, *chosen],
            'results': compare(folder, classes, program, seed, 1, *chosen)[1]}


def survey(folder, classes, program, first, count, jobs, side):
    """Runs one side alone, every result allowed, and counts which each call gave."""
    command = commands(folder, classes, program)[side]
    tally = collections.Counter()
    failures = []
    batch = 100

    def one(start):
        return start, run(folder, command, start, min(batch, first + count - start), survey=True)

    with concurrent.futures.ThreadPoolExecutor(max_workers=jobs) as pool:
        for start, (status, out, err) in pool.map(one, range(first, first + count, batch)):
            for line in err.splitlines():
                if line.startswith('observe '):
                    words = line.split(' ', 3)
                    if words[1] == 'begun':
                        had, of = words[3].split('/')
                        tally[f'begun {words[2]}'] += int(had)
                        tally[f'tried {words[2]}'] += int(of)
                    else:
                        tally[line[len('observe '):]] += 1
            if status:
                failures.append({'first': start, 'done': len(out.splitlines()), 'status': status,
                                 'error': err[-3000:]})
    print(json.dumps({'side': ['jvm', 'native'][side], 'seeds': count, 'tally': dict(sorted(tally.items())),
                      'failures': failures}, indent=1), flush=True)
    return int(bool(failures))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('server_folder', nargs='?', type=pathlib.Path)
    parser.add_argument('--serve', type=pathlib.Path)
    parser.add_argument('--seed', type=int, default=1)
    parser.add_argument('--count', type=int, default=400)
    parser.add_argument('--survey', choices=['jvm', 'native'],
                        help='count the results one side gives, from --seed for --count seeds')
    parser.add_argument('--replay', type=int)
    parser.add_argument('--shrink', type=int)
    parser.add_argument('--drop', type=int, default=0, help='bit mask of omitted writes')
    parser.add_argument('--size', type=int, default=-1)
    parser.add_argument('--turns', type=int, default=-1)
    parser.add_argument('--threads', type=int, default=-1)
    parser.add_argument('--minutes', type=float, default=0)
    parser.add_argument('--jobs', type=int, default=1)
    parser.add_argument('--brolgac', default=str(pathlib.Path(os.environ.get('CARGO_TARGET_DIR', ROOT / 'target')) / 'release/brolgac'))
    parser.add_argument('--stdlib', type=pathlib.Path)
    parser.add_argument('--classes', type=pathlib.Path)
    parser.add_argument('--program', nargs='+')
    parser.add_argument('--out', type=pathlib.Path)
    options = parser.parse_args()
    if options.jobs < 1 or options.count < 1 or options.minutes < 0:
        parser.error("jobs and count must be positive; minutes must be nonnegative")
    options.serve = options.serve or options.server_folder
    if options.serve:
        certificates(options.serve)
        peer = Peer(options.serve)
        print(json.dumps({'control': peer.socket.getsockname()[1]}), flush=True)
        try:
            sys.stdin.read()
        finally:
            peer.close()
        return 0
    with tempfile.TemporaryDirectory() as scratch:
        folder = options.out or pathlib.Path(scratch)
        folder.mkdir(parents=True, exist_ok=True)
        classes = build(folder, options)
        certificates(folder / 'certs')
        program = options.program or [str(folder / 'driver')]
        if options.shrink is not None:
            print(json.dumps(shrink(folder, classes, program, options.shrink), indent=2))
            return 0
        if options.replay is not None:
            os.environ['TLS_TRACE'] = '1'
            okay, results = compare(folder, classes, program, options.replay, 1, options.drop, options.size, options.turns, options.threads)
            print(json.dumps(results, indent=2))
            return 0 if okay else 1
        if options.survey:
            return survey(folder, classes, program, options.seed, options.count, options.jobs,
                          ['jvm', 'native'].index(options.survey))
        end = time.monotonic() + options.minutes * 60
        def worker(index):
            first = options.seed + index * options.count
            plans = batches = 0
            while True:
                okay, results = compare(folder, classes, program, first, options.count)
                if not okay:
                    print(json.dumps({'first': first, 'results': results}), flush=True)
                    seed = first + min(differs(results), options.count - 1)
                    print(json.dumps(shrink(folder, classes, program, seed)), flush=True)
                    return plans, batches, 1
                plans += options.count
                batches += 1
                if time.monotonic() >= end:
                    return plans, batches, 0
                first += options.count * options.jobs
        start = time.monotonic()
        with concurrent.futures.ThreadPoolExecutor(max_workers=options.jobs) as pool:
            results = list(pool.map(worker, range(options.jobs)))
        print(json.dumps({'plans': sum(r[0] for r in results), 'batches': sum(r[1] for r in results),
                          'failures': sum(r[2] for r in results), 'seconds': time.monotonic() - start,
                          'jobs': options.jobs}), flush=True)
        return int(any(r[2] for r in results))


if __name__ == '__main__':
    sys.exit(main())
