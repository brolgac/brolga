#!/usr/bin/env python3
"""Plant socket faults in disposable library copies and search seeded real-socket plans."""
import argparse
import json
import pathlib
import subprocess
import tempfile
import types

import mutate
import sequences

SOCKET = 'jstdlib/brolga/internal/tls/TlsSocket.java'
SEEDS = 200
FAULTS = [
    ('write-tail', 'length -= count;', 'length = 0;'),
    ('write-offset', 'offset += count;', 'offset += 0;'),
    ('output-state', '                endOutput();\n                outputShutdown = true;',
     '                endOutput();\n                outputShutdown = false;'),
    ('input-state', '        inputShutdown = true;', '        inputShutdown = false;'),
    ('close-wakeup', '            closed = true;\n            notifyAborted |= abort;',
     '            closed = false;\n            notifyAborted |= abort;'),
    ('timeout-reset', 'transport.setSoTimeout(value);', 'if (value != 0) transport.setSoTimeout(value);'),
    ('zero-read', 'if (length == 0) {\n                return 0;', 'if (length == 0) {\n                return -1;'),
    ('available', 'return ended || inputShutdown ? 0 : records.available();', 'return -1;'),
    ('close-notify', 'action = records.shutdown();', 'action = 0;'),
    ('read-wakeup', '                reading.unlock();\n                Reference.reachabilityFence(records);',
     '                if (closed) reading.unlock();\n                Reference.reachabilityFence(records);'),
    ('close-transport', '                if (autoClose) {\n                    closeTransport();\n                }\n            } finally {',
     '                if (false) {\n                    closeTransport();\n                }\n            } finally {'),
    ('read-byte', 'return count < 0 ? -1 : one[0] & 255;', 'return count < 0 ? -1 : (one[0] + 1) & 255;'),
    ('input-eof', 'if (ended || inputShutdown) {', 'if (false) {'),
    ('output-bytes', 'count = records.write(bytes, offset, length);',
     'count = length;'),
    # A read lock held while writing.
    ('write-holds-read-lock', [
        ('            writing.lock();\n            try {\n                connected();\n                // Also',
         '            reading.lock();\n            writing.lock();\n            try {\n                connected();\n                // Also'),
        ('                writing.unlock();\n                // A reader',
         '                writing.unlock();\n                reading.unlock();\n                // A reader')]),
    ('write-lock-not-held', [
        ('            writing.lock();\n            try {\n                connected();\n                // Also',
         '            try {\n                connected();\n                // Also'),
        ('                writing.unlock();\n                // A reader', '                // A reader')]),
    ('available-zero', 'return ended || inputShutdown ? 0 : records.available();', 'return 0;'),
    ('close-wakes-nobody', '                if (autoClose) {\n                    closeTransport();\n                }\n            } finally {',
     '                if (autoClose && !reading.isLocked() && !writing.isLocked() && !handshaking.isLocked()) {\n                    closeTransport();\n                }\n            } finally {'),
    ('second-close-waits', 'if (closed && !again) {\n                return;\n            }',
     'while (closed && !again) {\n                try {\n                    wait();\n                } catch (InterruptedException e) {\n                    throw new AssertionError(e);\n                }\n            }'),
    ('handshake-quiet-close',
     '                sendAlert();\n                transportFailure(failed, false);\n                // A failed',
     '                if (closed) {\n                    return;\n                }\n'
     '                sendAlert();\n                transportFailure(failed, false);\n                // A failed'),
    ('closed-read-eof', 'if (failed instanceof IOException && inputShutdown && !closed) {',
     'if (failed instanceof IOException && (inputShutdown || closed)) {'),
    ('closed-write-quiet', '                    transportFailure(failed, started);\n                    throw failed;',
     '                    transportFailure(failed, started);\n                    if (!closed) {\n                        throw failed;\n                    }\n'
     '                    length = 0;'),
    ('shut-makes-handshake', 'if (abandonHandshake()) {', 'if (false) {'),
    ('shut-leaves-handshake', 'if (abandoned) {\n            throw new SSLHandshakeException',
     'if (false) {\n            throw new SSLHandshakeException'),
    ('shut-early-keeps-transport',
     'shutTransportOutput();\n        }\n        outputShutdown = true;\n        return true;',
     '}\n        outputShutdown = true;\n        return true;'),
    ('shut-early-input', 'if (!abandoned && !records.hasReceivedClose()) {',
     'if (!records.hasReceivedClose()) {'),
    ('peer-end-ignored', 'if (ended && !"TLSv1.3".equals(session.getProtocol())) {', 'if (false) {'),
    ('peer-end-also-13', 'if (ended && !"TLSv1.3".equals(session.getProtocol())) {', 'if (ended) {'),
    ('close-not-answered', 'if (!closed && !records.isFailed() && !records.isClosingOutput()) {',
     'if (false) {'),
    ('overlap-refused', 'boolean again = explicit && session != null;', 'boolean again = explicit;'),
    ('failure-leaves-open', 'if (failed instanceof SocketTimeoutException) {', 'if (true) {'),
    ('limit-closes', 'if (failed instanceof SocketTimeoutException) {', 'if (false) {'),
    ('session-limit-open', 'try (socket) {\n                throw limit;', 'try {\n                throw limit;'),
    ('flush-after-close',
     '            if (closed) {\n                return;\n            }\n            writing.lock();',
     '            writing.lock();'),
    ('unfair-writes', 'new ReentrantLock(true)', 'new ReentrantLock()'),
]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--built', required=True, type=pathlib.Path)
    parser.add_argument('--release', required=True, type=pathlib.Path)
    parser.add_argument('--results', required=True, type=pathlib.Path)
    parser.add_argument('--only')
    args = parser.parse_args()
    source = (sequences.ROOT / SOCKET).read_text()
    results = []
    with tempfile.TemporaryDirectory() as scratch:
        build = types.SimpleNamespace(folder=pathlib.Path(scratch), library=args.built / 'stdlib')
        worker = mutate.Worker(build, 0, {})
        for name, *change in FAULTS:
            if args.only and args.only != name:
                continue
            # One replacement, or a list of them that only make sense together.
            changes = change[0] if len(change) == 1 else [tuple(change)]
            changed = source
            for old, new in changes:
                if changed.count(old) != 1:
                    raise ValueError(f'{name}: expected one site, got {changed.count(old)}')
                changed = changed.replace(old, new)
            undo = worker.replace(dict(name=name, file=SOCKET, old=source, new=changed))
            try:
                program = worker.folder / 'driver'
                subprocess.run([str(args.release / 'examples/link_with_library'), str(worker.library),
                                str(args.built / 'classes'), 'TlsSequences',
                                str(args.release / 'libbrolga_rt.a'), str(program)], check=True)
                okay, out = sequences.compare(args.built, args.built / 'classes', [str(program)], 1, SEEDS)
                found = None
                if not okay:
                    # Confirm an individual seed, twice, rather than accepting a batch failure. A
                    # fault that depends on the schedule may need a later seed than the batch's.
                    first = 1 + min(sequences.differs(out), SEEDS - 1)
                    for seed in range(first, min(SEEDS, first + 3 * sequences.FAMILIES) + 1):
                        trials = []
                        for _ in range(2):
                            trials.append(sequences.compare(args.built, args.built / 'classes',
                                                            [str(program)], seed, 1))
                            if trials[-1][0]:
                                break
                        if all(not ok and result[0][0] == 0 for ok, result in trials):
                            found = seed
                            seen = trials[0][1][1]
                            break
                result = dict(fault=name, seed=found, plans=found if found else SEEDS, changes=changes,
                              said=(seen[1] + seen[2])[-600:] if found else out[1][2][-600:])
                results.append(result)
                args.results.write_text(json.dumps(results, indent=2))
                print(json.dumps({k: result[k] for k in ('fault', 'seed', 'plans')}), flush=True)
            finally:
                undo()
    return int(any(r['seed'] is None for r in results))


if __name__ == '__main__':
    raise SystemExit(main())
