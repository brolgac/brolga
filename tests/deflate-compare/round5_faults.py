#!/usr/bin/env python3
"""Restore the output cap and remove each scheduling safeguard in copied libraries."""
from pathlib import Path
import os
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
COMPILER = Path(os.environ['BROLGAC']).resolve()


def run(argv, log):
    result = subprocess.run([str(x) for x in argv], text=True, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, timeout=110)
    log.write_text(result.stdout)
    return result


def main():
    work = Path(sys.argv[1]); work.mkdir()
    classes = work / 'classes'; classes.mkdir()
    subprocess.run(['javac', '-proc:none', '-d', classes,
                    ROOT / 'tests/fixtures/DeflaterWriteBuffers.java',
                    ROOT / 'tests/fixtures/DeflaterBoundedSteps.java'], check=True)
    subprocess.run([COMPILER, '-cp', classes, '--main=DeflaterWriteBuffers',
                    '-o', work / 'refresh'], check=True)
    library_root = COMPILER.parent / 'stdlib'
    owner = 'java/util/zip/Deflater.java'
    output = 'java/util/zip/DeflaterOutputStream.java'
    gzip = 'java/util/zip/GZIPOutputStream.java'
    input_stream = 'java/util/zip/DeflaterInputStream.java'
    helper = 'brolga/internal/ZipCompressor.java'
    originals = {name: (ROOT / 'jstdlib' / name).read_text() for name in [owner, output, gzip, input_stream, helper]}
    capped_owner = originals[owner].replace('    private ZipCompressor open()',
        '    final int streamOutputSize(int size) { return getClass() == Deflater.class ? Math.min(size, 512) : size; }\n\n    private ZipCompressor open()')
    capped_output = originals[output].replace('compressor.deflate(buf, 0, buf.length)', 'compressor.deflate(buf, 0, compressor.streamOutputSize(buf.length))')
    capped_output = capped_output.replace('            int count;\n            do {', '            int count;\n            int capacity = def.streamOutputSize(room.length);\n            do {')
    capped_output = capped_output.replace('compressor.deflate(room, 0, room.length, Deflater.SYNC_FLUSH)', 'compressor.deflate(room, 0, capacity, Deflater.SYNC_FLUSH)').replace('while (count == room.length)', 'while (count == capacity)')
    cases = [
        ('512-cap', 'DeflaterWriteBuffers', {owner: capped_owner, output: capped_output,
            gzip: originals[gzip].replace('compressor.deflate(buf, 0, buf.length)', 'compressor.deflate(buf, 0, compressor.streamOutputSize(buf.length))'),
            input_stream: originals[input_stream].replace('compressor.deflate(b, off + count, len - count)', 'compressor.deflate(b, off + count, compressor.streamOutputSize(len - count))')}),
        ('missing-barrier', 'DeflaterBoundedSteps', {output: originals[output].replace('synchronized (streamLock) { }', '')}),
        ('missing-compression-scope', 'DeflaterBoundedSteps', {output: originals[output].replace('synchronized (streamLock) { count = compressor.deflate(buf, 0, buf.length); }', 'count = compressor.deflate(buf, 0, buf.length);')}),
        ('missing-input-bound', 'DeflaterBoundedSteps', {helper: originals[helper].replace('availIn > 8192 || availOut > 65536', 'availOut > 65536')}),
    ]
    reindex = Path(sys.argv[2])
    for name, fixture, changes in [('control', 'DeflaterWriteBuffers', {})] + cases:
        library = work / name / 'stdlib'; library.parent.mkdir()
        shutil.copytree(library_root, library)
        paths = []
        for path, source in changes.items():
            assert source != originals[path], name
            target = library / path; target.write_text(source); paths.append(target)
        if paths:
            result = run(['javac', '-proc:none', '--release', '25', '--patch-module',
                          'java.base=' + str(library), '-d', library] + paths, library.parent / 'javac.txt')
            assert result.returncode == 0, 'compile failure is not a detection: ' + name
            subprocess.run([reindex, library], check=True, stdout=subprocess.DEVNULL)
        exe = library.parent / 'program'
        result = run([COMPILER, '-cp', classes, '--stdlib=' + str(library), '--main=' + fixture,
                      '-o', exe], library.parent / 'compile.txt')
        assert result.returncode == 0, 'native compile failure is not a detection: ' + name
        result = run([exe], library.parent / 'execution.txt')
        if name == 'control':
            oracle = run(['java', '-cp', classes, fixture], work / 'oracle.txt')
            assert result.returncode == oracle.returncode == 0 and result.stdout == oracle.stdout
            print('property control: passed', flush=True)
        else:
            assert result.returncode != 0 and 'AssertionError' in result.stdout, name + ': NOT CAUGHT'
            print(name + ': caught', flush=True)


if __name__ == '__main__':
    main()
