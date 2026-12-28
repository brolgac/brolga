#!/usr/bin/env python3
"""Every method of every fixture judged as if marked `@NoAllocation`, then run under the checks.

For the nightly run; run inside job --count. Each fixture is built with the optimizer off and
proof checks trapping, with every method that has a body marked and only the marks that hold
kept (crates/brolgac/examples/mark_all.rs). A run that trips one of the walk's checks is a hole:
a held method allocated, a handler taken for unreachable ran, or a class taken to have started
had not. So is a compiler that panics. No JVM output is compared.

Every program has a limit on time and address space, for its build and for its run. The last line
is the summary; the exit status is 1 when there was a hole. With --out, a second call goes on
where the first stopped.
"""
import argparse
import concurrent.futures
import json
import os
import pathlib
import resource
import subprocess
import tempfile
import time

ROOT = pathlib.Path(__file__).resolve().parents[2]
TRAPS = ('which is marked as not allocating',
         'took for unreachable',
         'took a class to have started')
BUILD_SECONDS, RUN_SECONDS = 300, 30
BUILD_BYTES, RUN_BYTES = 16 << 30, 4 << 30


def limit(size):
    def apply():
        resource.setrlimit(resource.RLIMIT_AS, (size, size))
        resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
    return apply


def run(command, seconds, **kwargs):
    """The exit status, None past the time limit, and what the command wrote."""
    try:
        done = subprocess.run(command, capture_output=True, timeout=seconds,
                              stdin=subprocess.DEVNULL, **kwargs)
    except subprocess.TimeoutExpired as late:
        return None, (late.stderr or b'').decode(errors='replace')
    return done.returncode, (done.stderr + done.stdout).decode(errors='replace')


def one(tools, deadline, source):
    result = dict(fixture=source.name)
    if time.monotonic() > deadline:
        return dict(result, status='skipped')
    with tempfile.TemporaryDirectory(prefix='mark-all-') as temporary:
        work = pathlib.Path(temporary)
        classes, running, binary = work/'classes', work/'run', work/'program'
        classes.mkdir()
        running.mkdir()
        code, said = run(['javac', '-proc:none', '-nowarn', '-g', '-d', str(classes), str(source)],
                         BUILD_SECONDS)
        if code != 0:
            return dict(result, status='javac', detail=said[-600:])
        code, said = run([str(tools['driver']), str(tools['stdlib']), str(tools['runtime']),
                          str(classes), source.stem, str(binary)],
                         BUILD_SECONDS, preexec_fn=limit(BUILD_BYTES))
        if code is None:
            return dict(result, status='build_timeout')
        if 'panicked at' in said:
            return dict(result, status='PANIC', detail=said[-1500:])
        if code != 0:
            return dict(result, status='build', detail=said[-600:])
        held = [int(line.split()[1]) for line in said.splitlines() if line.startswith('held ')]
        result['held'] = held[0]
        code, said = run([str(binary)], RUN_SECONDS, cwd=running, preexec_fn=limit(RUN_BYTES))
        for line in said.splitlines():
            if any(trap in line for trap in TRAPS):
                return dict(result, status='TRAP', detail=line)
        return dict(result, status='timeout' if code is None else 'ran')


def built(args, work):
    """The driver, runtime and library folder, building what the caller did not name."""
    target = pathlib.Path(os.environ.get('CARGO_TARGET_DIR', ROOT/'target'))/'release'
    if not (args.driver and args.compiler and args.runtime):
        subprocess.run(['cargo', 'build', '--release', '-p', 'brolgac', '-p', 'brolga-rt',
                        '--bin', 'brolgac', '--example', 'mark_all', '--lib'],
                       cwd=ROOT, check=True)
    stdlib = args.stdlib
    if not stdlib:
        stdlib = work/'stdlib'
        compiler = args.compiler or target/'brolgac'
        subprocess.run([str(compiler), f'--build-stdlib={stdlib}'], check=True,
                       capture_output=True)
    return dict(driver=(args.driver or target/'examples/mark_all').resolve(),
                runtime=(args.runtime or target/'libbrolga_rt.a').resolve(),
                stdlib=stdlib.resolve())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--driver', type=pathlib.Path, help='the mark_all example, built')
    parser.add_argument('--compiler', type=pathlib.Path, help='brolgac, to build the library')
    parser.add_argument('--runtime', type=pathlib.Path)
    parser.add_argument('--stdlib', type=pathlib.Path, help='a library folder already built')
    parser.add_argument('--jobs', type=int, default=8)
    parser.add_argument('--seconds', type=float, default=7200, help='start nothing after this')
    parser.add_argument('--out', type=pathlib.Path, help='one result a line, resumed from')
    parser.add_argument('sources', nargs='*', type=pathlib.Path)
    args = parser.parse_args()
    sources = args.sources or sorted((ROOT/'tests/fixtures').glob('*.java'))
    results = []
    if args.out and args.out.exists():
        results = [json.loads(line) for line in args.out.read_text().splitlines()]
    done = {result['fixture'] for result in results}
    deadline = time.monotonic() + args.seconds
    with tempfile.TemporaryDirectory(prefix='mark-all-tools-') as temporary:
        tools = built(args, pathlib.Path(temporary))
        with concurrent.futures.ThreadPoolExecutor(args.jobs) as pool:
            waiting = [pool.submit(one, tools, deadline, source)
                       for source in sources if source.name not in done]
            for future in concurrent.futures.as_completed(waiting):
                result = future.result()
                if result['status'] == 'skipped':
                    continue
                results.append(result)
                if args.out:
                    with open(args.out, 'a') as out:
                        out.write(json.dumps(result)+'\n')
                if result['status'] in ('TRAP', 'PANIC'):
                    print(json.dumps(result), flush=True)
    counts = {}
    for result in results:
        counts[result['status']] = counts.get(result['status'], 0) + 1
    holes = counts.get('TRAP', 0) + counts.get('PANIC', 0)
    print('mark-all: %d of %d fixtures, %d held methods watched, %d holes; %s' % (
        len(results), len(sources), sum(result.get('held', 0) for result in results), holes,
        ', '.join('%s %d' % pair for pair in sorted(counts.items()))), flush=True)
    raise SystemExit(1 if holes else 0)


if __name__ == '__main__':
    main()
