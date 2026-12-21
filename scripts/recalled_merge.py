#!/usr/bin/env python3
"""Compare an immutable library branch with the trusted main scanner.

Usage: recalled_merge.py check BRANCH --base REV --verdicts FILE
       recalled_merge.py selftest
Run this from a clean main checkout on a build host with network access.
"""

import argparse
import contextlib
import io
import os
import pathlib
import stat
import subprocess
import sys
import tempfile
from unittest import mock

ROOT = pathlib.Path(__file__).resolve().parent.parent
VERDICTS = 'tests/status/recalled-verdicts.toml'
SCANNER = ('scripts/recalled_code.py', 'scripts/recalled_merge.py',
           'scripts/classlib_import.py', 'scripts/corpus_lib.py')


def git(*args, check=True):
    return subprocess.run(['git', *args], cwd=ROOT, stdout=subprocess.PIPE,
                          stderr=subprocess.DEVNULL, check=check)


def paths(base, tip):
    return {os.fsdecode(name) for name in git('diff', '--no-renames', '--name-only',
                                             '-z', base, tip, '--', 'jstdlib',
                                             'classlib/src').stdout.split(b'\0') if name}


def changed(base, tip, *names):
    return git('diff', '--quiet', base, tip, '--', *names, check=False).returncode != 0


def check(branch, base, verdict_path):
    if git('rev-parse', 'HEAD').stdout != git('rev-parse', 'main').stdout:
        raise ValueError('run from a main checkout')
    if git('diff', '--quiet', 'HEAD', '--', *SCANNER, VERDICTS, check=False).returncode:
        raise ValueError('main scanner or verdicts have local edits')
    tip = git('rev-parse', '--verify', f'{branch}^{{commit}}').stdout.decode().strip()
    baseline = git('rev-parse', '--verify', f'{base}^{{commit}}').stdout.decode().strip()
    library = any(name.endswith('.java') for name in paths(baseline, tip))
    scanner_changed = changed(baseline, tip, *SCANNER)
    print(f'base={baseline} tip={tip} library_changed={str(library).lower()} '
          f'scanner_changed={str(scanner_changed).lower()}', flush=True)
    if not library:
        return 0
    if changed(baseline, tip, VERDICTS):
        print('recalled merge: branch changes tracked verdicts', file=sys.stderr)
        return 1
    if verdict_path is None:
        print('recalled merge: --verdicts FILE is required', file=sys.stderr)
        return 1
    resolved = verdict_path.resolve(strict=True)
    if resolved.is_relative_to(ROOT.resolve()) or not stat.S_ISREG(resolved.stat().st_mode):
        raise ValueError('reviewer verdicts must be a regular file outside the checkout')
    result = subprocess.run([sys.executable, str(ROOT / 'scripts/recalled_code.py'),
                             'scan', '--base', baseline, '--ours-rev', tip,
                             '--verdicts', str(resolved)], cwd=ROOT, check=False)
    return result.returncode


def selftest():
    real_run = subprocess.run
    with tempfile.TemporaryDirectory() as folder, tempfile.TemporaryDirectory() as review:
        root = pathlib.Path(folder)
        (root / 'jstdlib').mkdir()
        (root / 'tests/status').mkdir(parents=True)
        (root / 'scripts').mkdir()
        (root / VERDICTS).write_text('')
        (root / 'scripts/recalled_code.py').write_text('')
        (root / 'jstdlib/Thing.java').write_text('class Thing {}')
        def setup(*args):
            return real_run(['git', *args], cwd=root, check=True, capture_output=True).stdout.decode().strip()
        setup('init', '-q', '-b', 'main')
        setup('config', 'user.name', 'Test')
        setup('config', 'user.email', 'test@example.invalid')
        setup('add', '-A')
        setup('commit', '-qm', 'base')
        base = setup('rev-parse', 'HEAD')
        setup('checkout', '-qb', 'topic')
        (root / 'jstdlib/Café.java').write_text('class Cafe {}')
        setup('add', '-A')
        setup('commit', '-qm', 'library')
        tip = setup('rev-parse', 'HEAD')
        assert 'jstdlib/Café.java' in paths_for_test(root, base, tip)
        review_file = pathlib.Path(review) / 'review.toml'
        review_file.write_text('')
        setup('checkout', '-q', 'main')
        seen = []
        def run(command, *args, **kwargs):
            if command[0] == sys.executable and command[1].endswith('recalled_code.py'):
                seen.append(command)
                return subprocess.CompletedProcess(command, 0)
            return real_run(command, *args, **kwargs)
        with mock.patch.dict(globals(), ROOT=root), mock.patch.object(subprocess, 'run', side_effect=run):
            with contextlib.redirect_stdout(io.StringIO()) as output:
                assert check('topic', 'main', review_file) == 0
            assert f'tip={tip}' in output.getvalue()
            assert seen[-1][3:7] == ['--base', base, '--ours-rev', tip]
            assert '--min-score' not in seen[-1]
        setup('checkout', '-q', 'topic')
        (root / VERDICTS).write_text('[[verdict]]\n')
        setup('add', VERDICTS)
        setup('commit', '-qm', 'self verdict')
        setup('checkout', '-q', 'main')
        with mock.patch.dict(globals(), ROOT=root):
            with contextlib.redirect_stdout(io.StringIO()):
                assert check('topic', 'main', review_file) == 1
        setup('checkout', '-qb', 'moved', base)
        setup('mv', 'jstdlib/Thing.java', 'jstdlib/Other.java')
        setup('commit', '-qm', 'move')
        moved = setup('rev-parse', 'HEAD')
        assert paths_for_test(root, base, moved) == {'jstdlib/Thing.java', 'jstdlib/Other.java'}
    with mock.patch.object(sys, 'argv', ['recalled_merge.py', 'check', 'selftest']), \
            mock.patch.dict(globals(), check=lambda *args: 7):
        assert main() == 7
    print('recalled merge selftest: ok')


def paths_for_test(root, base, tip):
    with mock.patch.dict(globals(), ROOT=root):
        return paths(base, tip)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest='command', required=True)
    check_command = commands.add_parser('check')
    check_command.add_argument('branch')
    check_command.add_argument('--base', default='main')
    check_command.add_argument('--verdicts', type=pathlib.Path)
    commands.add_parser('selftest')
    args = parser.parse_args()
    if args.command == 'selftest':
        selftest()
        return 0
    try:
        return check(args.branch, args.base, args.verdicts)
    except (OSError, subprocess.CalledProcessError, ValueError):
        print('recalled merge: comparison failed', file=sys.stderr)
        return 1


if __name__ == '__main__':
    sys.exit(main())
