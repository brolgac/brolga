#!/usr/bin/env python3
"""Rank structural similarities with pinned JDK 25, exposing only our source.

The comparison reads jstdlib and hand-edited classlib files. For classlib, only lines
that differ from the recorded import are eligible. A recorded import is recovered from
repository history and checked against imported.toml's import_sha256. No JDK source is
written outside a private temporary folder or included in output and exceptions.
The next run removes an interrupted run's folder, including one left by SIGKILL.
Short pieces can be missed; a clean result proves nothing about provenance.

Usage: recalled_code.py scan [--base REV] [--ours-rev REV] [--min-tokens N] [--out FILE]
       recalled_code.py check-verdicts
       recalled_code.py history-test
       recalled_code.py selftest
"""

import argparse
import contextlib
import difflib
import fcntl
import hashlib
import io
import json
import math
import os
import pathlib
import re
import shutil
import signal
import stat
import subprocess
import sys
import tarfile
import tempfile
import time
import tomllib
import urllib.error
import urllib.request
from unittest import mock

sys.dont_write_bytecode = True
ROOT = pathlib.Path(__file__).resolve().parent.parent
COMMIT = "6c48f4ed707bf0b15f9b6098de30db8aae6fa40f"
ARCHIVE_SHA256 = "829e6bae36579c46a3f9222355abe0b0ca7d66b3bfc8659eaf784fa002529692"
URL = f"https://codeload.github.com/openjdk/jdk/tar.gz/{COMMIT}"
LEX = re.compile(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|[A-Za-z_$][\w$]*|\d+|>>>=|>>>|>>=|<<=|>>|<<|\+\+|--|->|::|==|!=|<=|>=|&&|\|\||\+=|-=|\*=|/=|%=|&=|\|=|\^=|\.\.\.|\S')
KEYWORDS = set('abstract assert boolean break byte case catch char class const continue default do double else enum extends final finally float for goto if implements import instanceof int interface long native new package private protected public return short static strictfp super switch synchronized this throw throws transient try void volatile while true false null record var yield'.split())


class ScanStopped(Exception):
    pass


def stop(_signum, _frame):
    raise ScanStopped()


SIGNALS = (signal.SIGINT, signal.SIGTERM, signal.SIGHUP, signal.SIGQUIT)
PREFIX = 'brolgac-recalled-' + hashlib.sha256(str(ROOT.resolve()).encode()).hexdigest()[:12] + '-'


def private_folder():
    """Remove our own abandoned folders, then allocate a new one."""
    base = pathlib.Path(tempfile.gettempdir())
    lock = os.open(base / f'{PREFIX}lock', os.O_RDWR | os.O_CREAT | os.O_NOFOLLOW, 0o600)
    fcntl.flock(lock, fcntl.LOCK_EX)
    try:
        for path in base.iterdir():
            if not path.name.startswith(PREFIX):
                continue
            info = path.lstat()
            if stat.S_ISDIR(info.st_mode) and info.st_uid == os.getuid() and stat.S_IMODE(info.st_mode) == 0o700:
                shutil.rmtree(path)
        return pathlib.Path(tempfile.mkdtemp(prefix=PREFIX)), lock
    except BaseException:
        os.close(lock)
        raise


def clean_private_folder(scratch, lock):
    old = signal.pthread_sigmask(signal.SIG_BLOCK, SIGNALS)
    try:
        if scratch is not None:
            shutil.rmtree(scratch)
    finally:
        if lock is not None:
            os.close(lock)
        # A second signal received during deletion cannot interrupt deletion.
        signal.pthread_sigmask(signal.SIG_SETMASK, old)


def git(*args):
    return subprocess.run(['git', *args], cwd=ROOT, stdout=subprocess.PIPE,
                          stderr=subprocess.DEVNULL, check=True).stdout


def own_file(path, rev):
    if rev:
        return git('show', f'{rev}:{path}').decode('utf-8')
    handle = os.open(ROOT / path, os.O_RDONLY | os.O_NOFOLLOW)
    try:
        if not stat.S_ISREG(os.fstat(handle).st_mode):
            raise ValueError('source is not a regular file')
        with os.fdopen(handle, 'r', encoding='utf-8') as stream:
            handle = -1
            return stream.read()
    finally:
        if handle >= 0:
            os.close(handle)


def own_files(rev):
    if rev:
        entries = git('ls-tree', '-rz', rev, 'jstdlib', 'classlib/src').split(b'\0')
        names = [entry.split(b'\t', 1)[1].decode()
                 for entry in entries if entry and entry.startswith((b'100644 ', b'100755 '))]
    else:
        names = git('ls-files', '-z', '--', 'jstdlib', 'classlib/src').decode().split('\0')
    manifest = tomllib.loads(own_file('classlib/imported.toml', rev))
    edits = {f"classlib/src/{entry['path']}": entry for entry in manifest['file'] if entry.get('edited')}
    for path in sorted(names):
        if not path.endswith('.java'):
            continue
        if not rev and (not stat.S_ISREG((ROOT / path).lstat().st_mode) or
                        any((ROOT.joinpath(*path.split('/')[:i])).is_symlink()
                            for i in range(1, len(path.split('/'))))):
            continue
        if path.startswith('jstdlib/'):
            yield path, own_file(path, rev), None
        elif path in edits:
            yield path, own_file(path, rev), edits[path]


def eligible_lines(source, baseline):
    if baseline is None:
        return set(range(1, len(source.splitlines()) + 1))
    baseline = baseline.decode('utf-8').splitlines()
    current = source.splitlines()
    changed = set()
    for tag, _a, _b, start, end in difflib.SequenceMatcher(None, baseline, current, autojunk=False).get_opcodes():
        if tag != 'equal':
            changed.update(range(start + 1, end + 1))
    return changed


def tokens(source, renamed=False):
    out = []
    line = 1
    previous = 0
    for match in LEX.finditer(source):
        line += source.count('\n', previous, match.start())
        previous = match.start()
        word = match.group()
        if word.startswith('//') or word.startswith('/*'):
            line += word.count('\n')
            previous = match.end()
            continue
        out.append((word, line))
        line += word.count('\n')
        previous = match.end()
    if renamed:
        words = [word for word, _ in out]
        public = set()
        for index, word in enumerate(words):
            if word not in ('public', 'protected'):
                continue
            for end in range(index + 1, min(index + 32, len(words))):
                if words[end] == '(':
                    public.add(words[end - 1])
                    break
                if words[end] in (';', '=', '{'):
                    if words[end] != '{':
                        public.add(words[end - 1])
                    break
        out = [('<name>' if word[0].islower() and word not in KEYWORDS and word not in public
                and re.fullmatch(r'[A-Za-z_$][\w$]*', word) else word, number)
               for word, number in out]
    return out


def method_regions(words, min_statements=2):
    """Token spans of method bodies."""
    stack = []
    regions = []
    for index, word in enumerate(words):
        if word == '{':
            stack.append(index)
        elif word == '}' and stack:
            start = stack.pop()
            close = start - 1
            if close < 0:
                continue
            if words[close] != ')':
                # A throws clause can separate the parameters and opening brace.
                look = next((pos for pos in range(close, -1, -1)
                             if words[pos] in (')', ';', '{', '}')), None)
                if look is None or words[look] != ')' or 'throws' not in words[look + 1:start]:
                    continue
                close = look
            depth = 0
            opening = None
            for pos in range(close, -1, -1):
                depth += (words[pos] == ')') - (words[pos] == '(')
                if depth == 0:
                    opening = pos
                    break
            if opening is None or opening == 0 or words[opening - 1] in ('if', 'for', 'while', 'catch', 'switch', 'synchronized'):
                continue
            depth = 0
            statements = []
            for pos in range(start + 1, index):
                depth += (words[pos] == '(') - (words[pos] == ')')
                if words[pos] == ';' and depth == 0:
                    statements.append(pos)
            if len(statements) >= min_statements:
                regions.append((start, index, statements))
    return regions


def candidates(ours, theirs, eligible, rarity, min_tokens=8, branch=False):
    """Return only positions and scores derived from our tokens, never theirs."""
    a = tokens(ours)
    b = tokens(theirs)
    if not a or not b:
        return []
    regions = method_regions([word for word, _ in a], 1 if branch else 2)
    found = {}
    for renamed in (False, True):
        left = tokens(ours, renamed)
        right = tokens(theirs, renamed)
        matcher = difflib.SequenceMatcher(None, [x[0] for x in left], [x[0] for x in right], autojunk=False)
        for block in matcher.get_matching_blocks():
            if block.size < min_tokens:
                continue
            positions = set()
            for start, end, statements in regions:
                if sum(block.a <= pos < block.a + block.size and a[pos][1] in eligible
                       for pos in statements) >= (1 if branch else 2):
                    positions.update(range(max(block.a, start + 1), min(block.a + block.size, end)))
            # Declarations and constants outside executable bodies never enter the score.
            span = [(left[pos][0], left[pos][1]) for pos in sorted(positions)
                    if left[pos][1] in eligible]
            if len(span) < min_tokens:
                continue
            lines = {line for _, line in span}
            first, last = min(lines), max(lines)
            snippet = '\n'.join(ours.splitlines()[first - 1:last])
            if sum(word[0].isdigit() for word, _ in span) > len(span) // 2:
                continue
            if 'public static final' in snippet and not any(mark in snippet for mark in ('if ', 'for ', 'while ', 'return ')):
                continue
            key = (first, last)
            item = found.setdefault(key, [(0.0, 0), (0.0, 0)])
            weighted = sum(rarity.get(token, 1.0) for token, _ in span)
            item[int(renamed)] = max(item[int(renamed)], (weighted, len(span)))
    # Coalesce windows overlapping in our file; preserve the best exact and renamed counts.
    windows = []
    for (first, last), scores in sorted(found.items()):
        if windows and first <= windows[-1][1]:
            old = windows[-1]
            old[1] = max(old[1], last)
            old[2] = max(old[2], scores[0])
            old[3] = max(old[3], scores[1])
        else:
            windows.append([first, last, *scores])
    return windows


def rarity_weights(own):
    documents = [set(word for word, _ in tokens(source)) for _, source, _ in own]
    counts = {}
    for document in documents:
        for word in document:
            counts[word] = counts.get(word, 0) + 1
    return {word: 1 + math.log2((len(documents) + 1) / (count + 1)) for word, count in counts.items()}


def methods(source):
    lexed = tokens(source)
    words = [word for word, _ in lexed]
    owners = {}
    stack = []
    anonymous = {}
    for index, word in enumerate(words):
        if word == '{':
            boundary = max((i for i in range(index - 1, -1, -1)
                            if words[i] in (';', '{', '}')), default=-1)
            prefix = words[boundary + 1:index]
            named = next(((prefix[pos + 1]) for pos in range(len(prefix) - 1)
                          if prefix[pos] in ('class', 'interface', 'enum', 'record')),
                         None)
            parent = next((owner for owner in reversed(stack) if owner), None)
            if named:
                owner = f'{parent}.{named}' if parent else named
            elif 'new' in prefix and prefix and prefix[-1] == ')':
                anonymous[parent] = anonymous.get(parent, 0) + 1
                owner = f'{parent}.<anonymous{anonymous[parent]}>'
            else:
                owner = None
            stack.append(owner)
            owners[index] = next((item for item in reversed(stack) if item), None)
        elif word == '}' and stack:
            stack.pop()
    for start, end, _ in method_regions(words, 0):
        close = start - 1
        if words[close] != ')':
            close = next(pos for pos in range(close, -1, -1) if words[pos] == ')')
        depth = 0
        opening = None
        for pos in range(close, -1, -1):
            depth += (words[pos] == ')') - (words[pos] == '(')
            if depth == 0:
                opening = pos
                break
        if opening is None or opening == 0:
            continue
        name = words[opening - 1]
        if (not re.fullmatch(r'[A-Za-z_$][\w$]*', name) or
                (opening >= 2 and words[opening - 2] == 'new') or
                '{' in words[opening - 1:start]):
            continue
        parameters = []
        part = []
        depth = 0
        for word in words[opening + 1:close]:
            if word == ',' and depth == 0:
                parameters.append(part)
                part = []
                continue
            depth += (word == '<') - (len(word) if word in ('>', '>>', '>>>') else 0)
            part.append(word)
        if part:
            parameters.append(part)
        types = []
        for part in parameters:
            part = [word for word in part if word not in ('final',)]
            last_name = next((i for i in range(len(part) - 1, -1, -1)
                              if re.fullmatch(r'[A-Za-z_$][\w$]*', part[i])), None)
            if last_name is None:
                continue
            types.append(''.join(part[:last_name] + part[last_name + 1:]))
        owner = owners.get(start) or '<unknown>'
        key = f'{owner}.{name}({",".join(types)})'
        declaration = max((i for i in range(opening - 2, -1, -1)
                           if words[i] in (';', '{', '}')), default=-1) + 1
        if any(word in ('class', 'interface', 'enum', 'record')
               for word in words[declaration:opening]):
            continue
        digest = hashlib.sha256(json.dumps(words[declaration:end + 1],
                                           separators=(',', ':')).encode()).hexdigest()
        yield name, key, digest, lexed[start][1], lexed[end][1], (start, end)


class VerdictFieldError(ValueError):
    pass


def validate_verdict_entries(entries, source, kind, fields):
    for number, entry in enumerate(entries, 1):
        for field, value in entry.items():
            label = f'{source}: {kind}[{number}].{field}'
            if field not in fields:
                raise VerdictFieldError(f'{label}: unknown field')
            if isinstance(value, str) and any(char in value for char in '\n\r\v\f\x85\u2028\u2029'):
                raise VerdictFieldError(f'{label}: line break in value')
            if field == 'reason' and isinstance(value, str) and len(value) > 300:
                raise VerdictFieldError(f'{label}: reason exceeds 300 characters')


def verdict_index(external=None):
    data = tomllib.loads(own_file('tests/status/recalled-verdicts.toml', None))
    extra = tomllib.loads(external.read_text()) if external else {}
    validate_verdict_entries(data.get('verdict', []), 'tests/status/recalled-verdicts.toml',
                             'verdict', {'file', 'method', 'sha256', 'verdict', 'judge', 'reason'})
    if external:
        validate_verdict_entries(extra.get('verdict', []), external, 'verdict',
                                 {'file', 'method', 'sha256', 'verdict', 'judge', 'reason'})
        validate_verdict_entries(extra.get('not_compared', []), external, 'not_compared',
                                 {'file', 'blob', 'reason'})
    records = {}
    for entries in (data.get('verdict', []), extra.get('verdict', [])):
        seen = set()
        for entry in entries:
            path = entry['file']
            if not path.startswith(('jstdlib/', 'classlib/src/')) or not path.endswith('.java'):
                raise ValueError('invalid verdict path')
            if entry['verdict'] not in ('forced', 'common', 'ours') or not entry['reason'].strip() or not entry['judge'].strip():
                raise ValueError('invalid verdict')
            key = (path, entry['method'])
            if key in seen:
                raise ValueError('duplicate verdict in one file')
            seen.add(key)
            records[key] = entry
    notes = {}
    for entry in extra.get('not_compared', []):
        path = entry['file']
        if (path in notes or not entry['reason'].strip() or
                not re.fullmatch(r'[0-9a-f]{40,64}', entry['blob'])):
            raise ValueError('invalid not-compared note')
        notes[path] = entry
    return records, notes


def blob_for_note(path, base, rev):
    if rev is None:
        try:
            return git('hash-object', '--', path).decode().strip()
        except subprocess.CalledProcessError:
            pass
    for commit in ((rev,) if rev else ()) + (base,):
        try:
            return git('rev-parse', '--verify', f'{commit}:{path}').decode().strip()
        except subprocess.CalledProcessError:
            continue
    raise ValueError('changed path has no Git blob')


def uncovered_paths(paths, notes, base, rev):
    return {path for path in paths
            if notes.get(path, {}).get('blob') != blob_for_note(path, base, rev)}


def check_verdicts():
    records, _notes = verdict_index()
    found = set()
    for path in sorted({path for path, _signature in records}):
        source = (ROOT / path).read_text()
        for _name, signature, digest, _first, _last, _span in methods(source):
            key = path, signature
            if key in records:
                if records[key]['sha256'] != digest:
                    raise ValueError(f'the text of {path} {signature} changed after its verdict')
                found.add(key)
    missing = sorted(records.keys() - found)
    if missing:
        raise ValueError(f'no method for the verdict on {missing[0][0]} {missing[0][1]}')


def branch_lines(base, rev):
    if not re.fullmatch(r'[0-9a-fA-F]{40}', git('rev-parse', '--verify', f'{base}^{{commit}}').decode().strip()):
        raise ValueError('invalid base')
    args = ['diff', '--no-renames', '--name-only', '-z', base]
    if rev:
        args.append(rev)
    names = git(*args, '--', 'jstdlib', 'classlib/src').split(b'\0')
    changed = {}
    for name in names:
        if not name or not name.endswith(b'.java'):
            continue
        path = name.decode()
        try:
            before = own_file(path, base).splitlines()
        except subprocess.CalledProcessError:
            before = []
        try:
            after = own_file(path, rev).splitlines()
        except (FileNotFoundError, subprocess.CalledProcessError):
            changed[path] = None
            continue
        changed[path] = changed_line_numbers(before, after)
    return changed


def changed_line_numbers(before, after):
    lines = set()
    for tag, _a, _b, start, stop in difflib.SequenceMatcher(
            None, before, after, autojunk=False).get_opcodes():
        if tag != 'equal':
            lines.update(range(start + 1, stop + 1))
            if start == stop and after:
                lines.add(min(start + 1, len(after)))
    return lines


def unjudged(rows, own, verdicts):
    sources = {path: source for path, source, _ in own}
    regions = {path: list(methods(source)) for path, source in sources.items()}
    pending = []
    for row in rows:
        _score, path, first, last, *_ = row
        overlapping = [(signature, digest) for _name, signature, digest, lo, hi, _span in regions[path]
                       if lo <= last and first <= hi]
        if not overlapping or any(verdicts.get((path, signature), {}).get('sha256') != digest
                                  for signature, digest in overlapping):
            pending.append(row)
    return pending


def code_lines(source):
    """Lines with Java content, including every line inside a text block."""
    found = set()
    line = 1
    index = 0
    state = 'code'
    while index < len(source):
        char = source[index]
        if char == '\n':
            if state == 'text':
                found.add(line)
            line += 1
            if state == 'line_comment':
                state = 'code'
            index += 1
            continue
        if state == 'line_comment':
            index += 1
        elif state == 'block_comment':
            if source.startswith('*/', index):
                state = 'code'
                index += 2
            else:
                index += 1
        elif state in ('text', 'string', 'character'):
            found.add(line)
            if char == '\\':
                index += 2
            elif state == 'text' and source.startswith('"""', index):
                state = 'code'
                index += 3
            elif (state == 'string' and char == '"') or (state == 'character' and char == "'"):
                state = 'code'
                index += 1
            else:
                index += 1
        elif source.startswith('//', index):
            state = 'line_comment'
            index += 2
        elif source.startswith('/*', index):
            state = 'block_comment'
            index += 2
        elif source.startswith('"""', index):
            found.add(line)
            state = 'text'
            index += 3
        elif char in ('"', "'"):
            found.add(line)
            state = 'string' if char == '"' else 'character'
            index += 1
        else:
            if not char.isspace():
                found.add(line)
            index += 1
    return found


def non_method_change(source, lines, compared=True):
    bodies = set()
    covered = set()
    if compared:
        for _name, _key, _digest, first, last, (start, end) in methods(source):
            bodies.update(range(first, last + 1))
            covered.update(range(start, end + 1))
    outside = {number for index, (_word, number) in enumerate(tokens(source))
               if index not in covered}
    content = code_lines(source)
    source_lines = source.splitlines()
    for line in lines:
        if line not in content:
            continue
        text = source_lines[line - 1].strip()
        if re.fullmatch(r'(?:package|import)\s+[^;]+;\s*(?://.*)?', text):
            continue
        if line in bodies and line not in outside:
            continue
        return True
    return False


def not_compared_paths(changed, own, compared, unpaired):
    unpaired.update(changed.keys() - {path for path, _source, _entry in own})
    unpaired.update(path for path, lines in changed.items() if lines is None)
    unpaired.update(path for path, source, _entry in own
                    if non_method_change(source, changed[path], path in compared))
    return unpaired


def scan_pairs(pairs, rarity, minimum=8, fail_after=None, branch=False, changed=None):
    result = []
    for index, (path, ours, theirs, eligible) in enumerate(pairs):
        if fail_after is not None and index == fail_after:
            raise ValueError(theirs)
        found = candidates(ours, theirs, eligible, rarity, minimum, branch)
        if branch:
            # A one-call constructor can have no shared body tokens even when
            # the API shape matches. Surface it for a human judgment, at score 1.
            constructor = pathlib.Path(path).stem
            foreign_arity = {len(signature.split('(', 1)[1].split(')', 1)[0].split(','))
                             if signature.split('(', 1)[1].split(')', 1)[0] else 0
                             for name, signature, _digest, _first, _last, _span in methods(theirs)
                             if name == constructor}
            for name, signature, _digest, first, last, _span in methods(ours):
                if name != constructor or not any(first <= line <= last for line in eligible):
                    continue
                body = [word for word, line in tokens(ours) if first <= line <= last]
                if len(body) > 40 or any(lo <= last and first <= hi for lo, hi, *_ in found):
                    continue
                parameters = signature.split('(', 1)[1].split(')', 1)[0]
                arity = len(parameters.split(',')) if parameters else 0
                if arity in foreign_arity:
                    found.append((first, last, (0.0, 0), (0.0, 0)))
        for first, last, exact, renamed in found:
            if changed is not None and not any(first <= line <= last for line in changed.get(path, ())):
                continue
            signature_only = branch and not exact[1] and not renamed[1]
            result.append((max(exact[0], renamed[0], 1.0 if signature_only else 0),
                           path, first, last, exact, renamed,
                           [(number, line) for number, line in enumerate(ours.splitlines(), 1)
                            if first <= number <= last and number in eligible]))
    return sorted(result, key=lambda row: (-row[0], row[1], row[2]))


def render(rows, minimum, min_score=0):
    rows = [row for row in rows if row[0] >= min_score]
    lines = [f'# Similarity ranking (minimum {minimum} tokens; score at least {min_score:.1f})', '',
             'Scores sum token rarity across our library: exact, then with lowercase identifiers normalized. Length is the matching token count.',
             'A first judgement uses only our text. Short wrappers are obvious; multi-step logic is marked written again. The whole-library scan excludes signatures and one-line bodies; a branch also lists short constructors by name and arity. Public constants, numeric generated tables and unchanged TeaVM import lines do not score.', '']
    for rank, (score, path, first, last, exact, renamed, own_lines) in enumerate(rows, 1):
        code = '\n'.join(line for _, line in own_lines)
        if code.count(';') <= 3 and not any(word in code for word in ('while ', 'for ', 'switch ', 'catch ')):
            judgement = 'obvious way to write it'
        else:
            judgement = 'written again'
        detail = ('Constructor name and arity match; inspect the body.'
                  if not exact[1] and not renamed[1] else
                  f'Exact {exact[0]:.1f} ({exact[1]} tokens); renamed {renamed[0]:.1f} ({renamed[1]} tokens); score {score:.1f}. First judgement: {judgement}.')
        lines += [f'## {rank}. {path}:{first}-{last}', '', detail, '', '```java']
        lines += [f'{number}: {line}' for number, line in own_lines]
        lines += ['```', '']
    return '\n'.join(lines)


def report_error(exc):
    # Use one write. Other errors can contain private comparison text.
    try:
        message = (f'recalled_code: {exc}\n'.encode() if isinstance(exc, VerdictFieldError)
                   else b'recalled_code: comparison failed\n')
        os.write(2, message)
    except BaseException:
        pass


def write_output(path, output):
    handle = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC | os.O_NOFOLLOW, 0o600)
    try:
        if not stat.S_ISREG(os.fstat(handle).st_mode):
            raise ValueError('output is not a regular file')
        with os.fdopen(handle, 'w', encoding='utf-8') as stream:
            handle = -1
            stream.write(output)
    finally:
        if handle >= 0:
            os.close(handle)


def library_member(name):
    parts = name.split('/')
    if (len(parts) < 7 or any(part in ('', '.', '..') for part in parts) or
            parts[0] != f'jdk-{COMMIT}' or parts[1] != 'src' or
            not re.fullmatch(r'[A-Za-z0-9_.]+', parts[2]) or
            parts[3] not in ('share', 'unix', 'linux', 'windows', 'macosx') or
            parts[4] != 'classes' or
            any(part.lower() in ('test', 'tests', 'testlib') for part in parts[5:]) or
            not parts[-1].endswith('.java')):
        return None
    return '/'.join(parts[5:])


def archive_pairs(rev, own, scratch, unpaired=None):
    archive = scratch / 'jdk.tar.gz'
    if not archive.exists():
        for attempt in range(3):
            try:
                request = urllib.request.Request(URL, headers={'User-Agent': 'brolgac-recalled-code'})
                with urllib.request.urlopen(request, timeout=120) as response, archive.open('wb') as sink:
                    while chunk := response.read(1024 * 1024):
                        sink.write(chunk)
                break
            except (urllib.error.URLError, TimeoutError):
                if attempt == 2:
                    raise
                time.sleep(5 * (attempt + 1))
    if hashlib.sha256(archive.read_bytes()).hexdigest() != ARCHIVE_SHA256:
        raise ValueError('archive hash mismatch')
    with tarfile.open(archive) as package:
        index = {}
        for member in package:
            relative = library_member(member.name)
            if member.isfile() and relative:
                index.setdefault(relative, member)
        entries = {entry['class']: entry for _, _, entry in own if entry is not None}
        imports = {}
        if entries:
            # This is the project's pinned TeaVM import tool, using only Python's
            # standard library and the Java renamer already shipped with the repo.
            import classlib_import
            import corpus_lib
            imports = classlib_import.regenerate(corpus_lib.default_cache(), entries)
        for path, ours, entry in own:
            relative = path.split('/', 1)[1] if path.startswith('jstdlib/') else path.removeprefix('classlib/src/')
            member = index.get(relative)
            if member is None:
                matches = [item for name, item in index.items()
                           if pathlib.PurePosixPath(name).name == pathlib.PurePosixPath(relative).name]
                if len(matches) == 1:
                    member = matches[0]
                else:
                    if unpaired is not None:
                        unpaired.add(path)
                    continue
            baseline = imports[entry['class']] if entry is not None else None
            if baseline is not None and hashlib.sha256(baseline).hexdigest() != entry['import_sha256']:
                raise ValueError('pinned TeaVM import hash mismatch')
            eligible = eligible_lines(ours, baseline)
            if not eligible:
                continue
            stream = package.extractfile(member)
            if stream is None:
                continue
            theirs = stream.read().decode('utf-8', errors='replace')
            yield path, ours, theirs, eligible


def selftest():
    ours = 'class Demo {\n private int count(int value) {\n int next = value + 1;\n if (next > 2) { next += value; }\n return next;\n }\n}\n'
    foreign = ours.replace('count', 'hidden').replace('value', 'secret').replace('next', 'state')
    rarity = rarity_weights([('jstdlib/Demo.java', ours, None)])
    assert candidates(ours, foreign, set(range(1, 8)), rarity, 10)
    assert not candidates(ours, foreign, set(), rarity, 10)
    assert not candidates(ours, foreign, {1, 2}, rarity, 10), 'unchanged import lines cannot score'
    rows = scan_pairs([('jstdlib/Demo.java', ours, foreign, set(range(1, 8)))], rarity, 10)
    output = render(rows, 10)
    for forbidden in ('hidden', 'secret', 'state'):
        assert forbidden not in output
    error_output = io.StringIO()
    try:
        scan_pairs([('jstdlib/Demo.java', ours, foreign, set(range(1, 8))),
                    ('jstdlib/Other.java', ours, foreign, set(range(1, 8)))], rarity, 10, fail_after=1)
    except ValueError as exc:
        # A message that contains foreign text is never rendered.
        assert str(exc) == foreign
        assert 'secret' not in 'recalled_code: comparison failed'
    else:
        raise AssertionError('failure injection did not run')
    assert not error_output.getvalue()
    short_copies = [
        ('class A {\n int fold(int n) {\n int s = n * 37;\n s ^= n >>> 3;\n return s;\n }\n}',
         'class A {\n int fold(int n) {\n int s=n*37;\n s^=n>>>3;\n return s;\n }\n}'),
        ('class B {\n private int measure(int ticks) {\n int whole = ticks / 17;\n return ticks - whole * 17;\n }\n}',
         'class B {\n private int length(int input) {\n int units=input/17;\n return input-units*17;\n }\n}'),
        ('class C {\n void visit(int x) {\n if (x > 41) {\n x = (x ^ 19) + 2;\n }\n emit(x);\n }\n}',
         'class C {\n void visit(int y) {\n if (y>41) {\n y=(y^19)+2;\n }\n emit(y);\n }\n}'),
    ]
    for left, right in short_copies:
        assert candidates(left, right, set(range(1, 9)), rarity, 8)
    one_line = 'class Pebble {\n int first(){return 4;}\n int second(){return 8;}\n}\n'
    assert not candidates(one_line, one_line, set(range(1, 5)), rarity)
    short_branch = 'class Pebble {\n int first(){ return build(new File("sample"), true, null); }\n}'
    assert candidates(short_branch, short_branch, {2}, rarity, branch=True)
    assert not candidates(one_line, one_line, {1}, rarity, branch=True)
    sample_methods = list(methods(one_line))
    assert len(sample_methods) == 2 and sample_methods[0][1] != sample_methods[1][1]
    one_statement_loop = 'class Pebble { int run(){ for(int i=0;i<3;i++) emit(i); } }'
    assert not candidates(one_statement_loop, one_statement_loop, {1}, rarity)
    declaration = 'abstract class Pebble {\n public abstract int first();\n public abstract int second();\n}\n'
    assert not candidates(declaration, declaration, set(range(1, 5)), rarity)
    assert not list(methods(declaration))
    # A throws clause belongs to no block past the next brace or semicolon.
    for source, keys, bodies in (
        ('interface Demo<X extends Throwable> { void call() throws X; }\n'
         'class Next { int run(){ return 1; } }', ['Next.run()'], 1),
        ('abstract class Demo { abstract void call() throws Exception;\n'
         'static class Next { int run(){ return 1; } } }', ['Demo.Next.run()'], 1),
        ('class Demo { void call() throws Exception {\n'
         'class Local { int run(){ return 1; } } } }', ['Demo.Local.run()', 'Demo.call()'], 2),
        ('class Demo { void call() throws java.io.IOException, java.lang.InterruptedException,\n'
         'java.lang.ReflectiveOperationException { run(); } }', ['Demo.call()'], 1),
    ):
        assert sorted(key for _name, key, *_ in methods(source)) == keys, source
        assert len(method_regions([word for word, _ in tokens(source)], 0)) == bodies, source
    changed_source = 'class Demo {\n int run() {\n int x = 3;\n return x * 41;\n }\n}\n'
    changed_row = scan_pairs([('jstdlib/Demo.java', changed_source, changed_source,
                               {3, 4})], rarity, branch=True)
    assert changed_row
    method = next(item for item in methods(changed_source) if item[0] == 'run')
    verdict = {('jstdlib/Demo.java', method[1]): {'sha256': method[2]}}
    assert not unjudged(changed_row, [('jstdlib/Demo.java', changed_source, None)], verdict)
    assert unjudged(changed_row, [('jstdlib/Demo.java', changed_source, None)], {})
    assert scan_pairs([('jstdlib/Demo.java', changed_source, changed_source,
                        set(range(1, 7)))], rarity, branch=True,
                      changed={'jstdlib/Demo.java': {3}})
    assert not scan_pairs([('jstdlib/Demo.java', changed_source, changed_source,
                            set(range(1, 7)))], rarity, branch=True,
                          changed={'jstdlib/Demo.java': {1}})
    assert changed_line_numbers(['a', 'delete', 'b'], ['a', 'b']) == {2}
    field_source = 'class Demo {\n static int value = 4;\n int run(){ int x=3; return x; }\n}'
    assert non_method_change(field_source, {2})
    assert non_method_change('class Demo {\n static { value = 4; }\n}', {2})
    for source, line in (
        ('class Demo {\n static final int VALUE =\n 1 + 2 + 3 +\n 4;\n}', 3),
        ('class Demo {\n /* comment */ static int value =\n 4 + 5;\n}', 2),
        ('class Demo { int run(){ return 3; } static int value = 4; }', 1),
        ('class Demo {\n @Deprecated\n static int value = 4;\n}', 2),
        ('enum Demo {\n FIRST(1 +\n 2), SECOND(3);\n Demo(int n) {}\n}', 3),
        ('record Demo(\n int first,\n int second\n) { int run(){ return first; } }', 2),
        ('class Demo {\n static final String FORMAT = """\n example\n """;\n}', 3),
        ('class Demo {\n static final String FORMAT = """\n // example\n """;\n}', 3),
    ):
        assert non_method_change(source, {line}), source
    assert not non_method_change(changed_source, {3, 4})
    assert non_method_change(changed_source, {3}, compared=False)
    assert not non_method_change('package sample;\nimport java.util.List;\n// note\n\n', {1, 2, 3, 4})
    hash_a = 'class Demo { int f(){ int x=1; return x + ++x; } }'
    hash_b = 'class Demo { int f(){ int x=1; return x++ + x; } }'
    assert list(methods(hash_a))[0][2] != list(methods(hash_b))[0][2]
    assert list(methods(hash_a))[0][2] != list(methods(hash_a.replace('int f()', 'long f()')))[0][2]
    assert list(methods('class Demo { int f(int x){int y=x;return y;} }'))[0][1] != \
           list(methods('class Demo { int f(long x){long y=x;return y;} }'))[0][1]
    nested = 'class Demo { int f(int x){int y=x;return y;} class Inner { int f(int x){int y=x;return y;} } }'
    nested_keys = [key for _name, key, _digest, _first, _last, _span in methods(nested)]
    assert len(nested_keys) == 2 and len(set(nested_keys)) == 2
    constructor_ours = 'class Demo {\n Demo(File file) { this(new Stream(file), false); }\n}'
    constructor_foreign = 'class Demo {\n Demo(File source) { super(); close(); }\n}'
    signature_rows = scan_pairs([('jstdlib/Demo.java', constructor_ours,
                                  constructor_foreign, {2})], rarity, branch=True)
    assert any(row[0] == 1 and row[4][1] == 0 for row in signature_rows)
    assert 'Constructor name and arity match' in render(signature_rows, 8)
    two_statements = 'class Pebble { int run(){ int x=3; return x*41; } }'
    reflow = two_statements.replace(' ', '\n  ')
    assert candidates(two_statements, reflow, {1}, rarity)
    mixed = 'class Pebble {\n public static final int FLAG = 41;\n int run(){ int x=3; return x*41; }\n}'
    assert all(first >= 3 for first, _last, _exact, _renamed in
               candidates(mixed, mixed, set(range(1, 5)), rarity))
    assert 'first' in [word for word, _ in tokens('public int first(){ return 1; }', True)]
    assert '<name>' in [word for word, _ in tokens('private int hidden(){ return 1; }', True)]
    valid = f'jdk-{COMMIT}/src/java.base/share/classes/java/io/Pebble.java'
    assert library_member(valid) == 'java/io/Pebble.java'
    assert not library_member('root/test/fixture/classes/java/io/Pebble.java')
    assert not library_member(f'jdk-{COMMIT}/src/java.base/share/classes/test/Pebble.java')
    assert not library_member(f'jdk-{COMMIT}/src/java.base/share/classes/../io/Pebble.java')
    for name, expected in ((valid, True),
                           ('root/test/fixture/classes/java/io/Pebble.java', False),
                           (f'jdk-{COMMIT}/src/java.base/share/classes/../io/Pebble.java', False)):
        blob = io.BytesIO()
        with tarfile.open(fileobj=blob, mode='w') as package:
            payload = foreign.encode()
            member = tarfile.TarInfo(name)
            member.size = len(payload)
            package.addfile(member, io.BytesIO(payload))
        data = blob.getvalue()
        with tempfile.TemporaryDirectory() as folder:
            with mock.patch.object(urllib.request, 'urlopen', return_value=io.BytesIO(data)), \
                    mock.patch.dict(globals(), ARCHIVE_SHA256=hashlib.sha256(data).hexdigest()):
                pairs = list(archive_pairs(None, [('jstdlib/java/io/Pebble.java', ours, None)],
                                           pathlib.Path(folder)))
            assert bool(pairs) == expected
    blob = io.BytesIO()
    with tarfile.open(fileobj=blob, mode='w') as package:
        payload = foreign.encode()
        member = tarfile.TarInfo(valid)
        member.size = len(payload)
        package.addfile(member, io.BytesIO(payload))
    data = blob.getvalue()
    with tempfile.TemporaryDirectory() as folder:
        missing = set()
        with mock.patch.object(urllib.request, 'urlopen', return_value=io.BytesIO(data)), \
                mock.patch.dict(globals(), ARCHIVE_SHA256=hashlib.sha256(data).hexdigest()):
            pairs = list(archive_pairs(None, [('jstdlib/other/Pebble.java', ours, None),
                                              ('jstdlib/other/Missing.java', ours, None)],
                                       pathlib.Path(folder), missing))
        assert [path for path, *_ in pairs] == ['jstdlib/other/Pebble.java']
        assert missing == {'jstdlib/other/Missing.java'}
    with tempfile.TemporaryDirectory() as testroot:
        root = pathlib.Path(testroot)
        (root / 'jstdlib').mkdir()
        (root / 'classlib').mkdir()
        (root / 'classlib/imported.toml').write_text('file=[]')
        (root / 'outside').write_text(foreign)
        (root / 'jstdlib/Link.java').symlink_to('../outside')
        with mock.patch.dict(globals(), ROOT=root, git=lambda *args: b'jstdlib/Link.java\0'):
            assert not list(own_files(None))
        (root / 'output').write_text('ours')
        (root / 'link').symlink_to('output')
        try:
            write_output(root / 'link', foreign)
        except OSError:
            pass
        else:
            raise AssertionError('output symlink was followed')
        assert (root / 'output').read_text() == 'ours'
        with mock.patch.object(tempfile, 'tempdir', testroot):
            orphan = pathlib.Path(tempfile.mkdtemp(prefix=PREFIX))
            (orphan / 'jdk.tar.gz').write_text(foreign)
            scratch, lock = private_folder()
            assert not orphan.exists()
            assert scratch.exists()
            clean_private_folder(scratch, lock)
            assert not scratch.exists()
            old_quit = signal.signal(signal.SIGQUIT, stop)
            scratch, lock = private_folder()
            (scratch / 'jdk.tar.gz').write_text(foreign)
            try:
                try:
                    signal.raise_signal(signal.SIGQUIT)
                except ScanStopped:
                    clean_private_folder(scratch, lock)
                assert not scratch.exists()
            finally:
                signal.signal(signal.SIGQUIT, old_quit)
            old = signal.signal(signal.SIGTERM, stop)
            scratch, lock = private_folder()
            (scratch / 'jdk.tar.gz').write_text(foreign)
            real_remove = shutil.rmtree
            def second_signal(path):
                signal.raise_signal(signal.SIGTERM)
                real_remove(path)
            try:
                with mock.patch.object(shutil, 'rmtree', second_signal):
                    try:
                        clean_private_folder(scratch, lock)
                    except ScanStopped:
                        pass
                assert not scratch.exists()
            finally:
                signal.signal(signal.SIGTERM, old)
    with mock.patch.object(os, 'write', side_effect=OSError('broken diagnostic')):
        report_error(ValueError(foreign))
    with tempfile.TemporaryDirectory() as testroot:
        root = pathlib.Path(testroot)
        (root / 'tests/status').mkdir(parents=True)
        (root / 'tests/status/recalled-verdicts.toml').write_text(
            '[[verdict]]\nfile="jstdlib/Pebble.java"\n'
            f'method="{sample_methods[0][1]}"\n'
            f'sha256="{sample_methods[0][2]}"\nverdict="forced"\n'
            'judge="reviewer"\nreason="probe"\n')
        (root / 'jstdlib').mkdir()
        (root / 'jstdlib/Pebble.java').write_text(one_line)
        with mock.patch.dict(globals(), ROOT=root):
            check_verdicts()
            replacement = root / 'replacement.toml'
            replacement.write_text(
                '[[verdict]]\nfile="jstdlib/Pebble.java"\n'
                f'method="{sample_methods[0][1]}"\n'
                'sha256="' + '1' * 64 + '"\nverdict="ours"\n'
                'judge="reviewer"\nreason="new text reviewed"\n')
            records, _notes = verdict_index(replacement)
            assert records[('jstdlib/Pebble.java', sample_methods[0][1])]['sha256'] == '1' * 64
            replacement.write_text(replacement.read_text() * 2)
            try:
                verdict_index(replacement)
            except ValueError:
                pass
            else:
                raise AssertionError('duplicate external verdict accepted')
            (root / 'tests/status/recalled-verdicts.toml').write_text(
                (root / 'tests/status/recalled-verdicts.toml').read_text().replace(
                    sample_methods[0][2], '0' * 64))
            try:
                check_verdicts()
            except ValueError:
                pass
            else:
                raise AssertionError('stale verdict accepted')
            (root / 'jstdlib/Pebble.java').unlink()
            try:
                check_verdicts()
            except FileNotFoundError:
                pass
            else:
                raise AssertionError('verdict on a missing file accepted')
            replacement.write_text(
                '[[not_compared]]\nfile="jstdlib/Pebble.java"\n'
                'blob="' + 'a' * 40 + '"\nreason="manual review"\n')
            _records, notes = verdict_index(replacement)
            with mock.patch.dict(globals(), blob_for_note=lambda *_args: 'a' * 40):
                assert not uncovered_paths({'jstdlib/Pebble.java'}, notes, 'main', 'tip')
            with mock.patch.dict(globals(), blob_for_note=lambda *_args: 'b' * 40):
                assert uncovered_paths({'jstdlib/Pebble.java'}, notes, 'main', 'tip')
            verdict_text = ('[[verdict]]\nfile="jstdlib/Pebble.java"\n'
                            f'method="{sample_methods[0][1]}"\n'
                            f'sha256="{sample_methods[0][2]}"\nverdict="forced"\n'
                            'judge="reviewer"\nreason="probe"\n')
            note_text = ('[[not_compared]]\nfile="jstdlib/Pebble.java"\n'
                         'blob="' + 'a' * 40 + '"\nreason="manual review"\n')
            for kind, base_text in (('verdict', verdict_text),
                                    ('not_compared', note_text)):
                for field, changed, complaint in (
                    ('surprise', base_text + 'surprise="yes"\n', 'unknown field'),
                    ('reason', base_text.replace('reason="', 'reason="line\\n'), 'line break'),
                    (('judge' if kind == 'verdict' else 'blob'),
                     base_text.replace(('judge="' if kind == 'verdict' else 'blob="'),
                                       ('judge="line\\n' if kind == 'verdict' else 'blob="line\\n')),
                     'line break'),
                    ('reason', base_text.replace('reason="',
                                                 'reason="' + 'x' * 301), '300 characters'),
                ):
                    replacement.write_text(changed)
                    try:
                        verdict_index(replacement)
                    except ValueError as error:
                        assert f'{replacement}: {kind}[1].{field}' in str(error), error
                        assert complaint in str(error), error
                        with mock.patch.object(os, 'write') as write:
                            report_error(error)
                        assert str(error).encode() in write.call_args.args[1]
                    else:
                        raise AssertionError(f'{kind} {field} accepted')
    with tempfile.TemporaryDirectory() as testroot:
        stderr = io.StringIO()
        with mock.patch.object(tempfile, 'tempdir', testroot), \
                mock.patch.object(sys, 'argv', ['recalled_code.py', 'scan']), \
                mock.patch.dict(globals(), own_files=lambda _rev: (_ for _ in ()).throw(ValueError(foreign))), \
                mock.patch.object(os, 'write', side_effect=OSError('broken diagnostic')), \
                contextlib.redirect_stderr(stderr):
            assert main() == 1
        assert not stderr.getvalue()
        assert not [path for path in pathlib.Path(testroot).glob(f'{PREFIX}*')
                    if path.name != f'{PREFIX}lock']
    print('recalled_code selftest: ok')


HISTORY_CASES = (
    ('422', '3ce9343c', 'TimeUnit.java', 'excessNanos'),
    ('453', 'cac5deda', 'Runtime.java', 'hashCode'),
    ('366', 'cb7d9a56', 'PrintStream.java', 'PrintStream'),
    ('ordinary-402', '986f1bb1', None, None),
    ('ordinary-375', '64b4be04', None, None),
    ('ordinary-434', '78187240', None, None),
    ('ordinary-421', 'c7c4adce', None, None),
    ('ordinary-417', '24d70b82', None, None),
)


def history_test(scratch, minimum):
    missed = []
    for label, revision, target_file, target_name in HISTORY_CASES:
        base = f'{revision}^'
        all_own = list(own_files(revision))
        changed = branch_lines(base, revision)
        own = [(path, source, entry) for path, source, entry in all_own if path in changed]
        rarity = rarity_weights(all_own)
        unpaired = set()
        pairs = list(archive_pairs(revision, own, scratch, unpaired))
        rows = scan_pairs(pairs, rarity, minimum,
                         branch=True, changed=changed)
        notes = not_compared_paths(changed, own, {path for path, *_rest in pairs}, unpaired)
        counts = ' '.join(f'{cutoff}:{sum(row[0] >= cutoff for row in rows)}'
                          for cutoff in (0, 20, 40, 60, 80, 120))
        target = []
        if target_file:
            for path, source, _ in own:
                if not path.endswith('/' + target_file):
                    continue
                for name, signature, _digest, first, last, _span in methods(source):
                    if name != target_name or (label == '366' and '.PrintStream(File' not in signature):
                        continue
                    overlaps = [row[0] for row in rows if row[1] == path and
                                row[2] <= last and first <= row[3]]
                    if overlaps:
                        target.append(max(overlaps))
        print(f'{label} {counts} target={max(target) if target else "missed"} notes={len(notes)}', flush=True)
        if label == '366':
            print('  candidates: ' + ', '.join(f'{path}:{first}-{last}' for _, path, first, last, *_ in rows),
                  flush=True)
        if target_file and len(target) < (3 if label == '366' else 1):
            missed.append(label)
    own = list(own_files(None))
    rows = scan_pairs(archive_pairs(None, own, scratch), rarity_weights(own))
    pending = unjudged([row for row in rows if row[0] >= 120], own, verdict_index()[0])
    print(f'current whole-library unjudged above 120: {len(pending)}', flush=True)
    for score, path, first, last, *_ in pending:
        print(f'  {path}:{first}-{last} {score:.1f}', flush=True)
    if missed:
        raise AssertionError('historical recall case missed')
    print('recalled history test: ok')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=('scan', 'selftest', 'check-verdicts', 'history-test'))
    parser.add_argument('--base')
    parser.add_argument('--ours-rev')
    parser.add_argument('--min-tokens', type=int, default=8)
    parser.add_argument('--min-score', type=float, default=0)
    parser.add_argument('--out', type=pathlib.Path)
    parser.add_argument('--verdicts', type=pathlib.Path)
    args = parser.parse_args()
    if args.command == 'selftest':
        selftest()
        return 0
    if args.command == 'check-verdicts':
        try:
            check_verdicts()
            print('recalled verdicts: ok')
            return 0
        except (ValueError, OSError) as exc:
            # Only our own files are read here, so the message can be shown.
            print(f'recalled verdicts: {exc}', file=sys.stderr)
            return 1
    old = {kind: signal.signal(kind, stop) for kind in SIGNALS}
    scratch = None
    lock = None
    status = 0
    try:
        scratch, lock = private_folder()
        if args.command == 'history-test':
            history_test(scratch, args.min_tokens)
        else:
            all_own = list(own_files(args.ours_rev))
            changed = branch_lines(args.base, args.ours_rev) if args.base else None
            own = ([(path, source, entry) for path, source, entry in all_own if path in changed]
                   if changed is not None else all_own)
            rarity = rarity_weights(all_own)
            unpaired = set()
            pairs = archive_pairs(args.ours_rev, own, scratch,
                                  unpaired if changed is not None else None)
            if changed is not None:
                pairs = list(pairs)
            rows = scan_pairs(pairs, rarity, args.min_tokens, branch=changed is not None,
                              changed=changed)
            rows = [row for row in rows if row[0] >= args.min_score]
            verdicts, notes = verdict_index(args.verdicts)
            rows = unjudged(rows, own, verdicts)
            if changed is not None:
                not_compared_paths(changed, own, {path for path, *_rest in pairs}, unpaired)
            output = render(rows, args.min_tokens, args.min_score)
            if unpaired:
                output += '\n# Not compared\n\n' + '\n'.join(
                    f'{path} blob={blob_for_note(path, args.base, args.ours_rev)}'
                    for path in sorted(unpaired)) + '\n'
            if args.out:
                write_output(args.out, output)
            else:
                print(output)
            if rows or uncovered_paths(unpaired, notes, args.base, args.ours_rev):
                status = 1
    except BaseException as exc:
        report_error(exc)
        status = 1
    finally:
        try:
            clean_private_folder(scratch, lock)
        except BaseException as exc:
            report_error(exc)
            status = 1
        for kind, handler in old.items():
            try:
                signal.signal(kind, handler)
            except BaseException as exc:
                report_error(exc)
                status = 1
    return status


if __name__ == '__main__':
    try:
        result = main()
        sys.stdout.flush()
        sys.stderr.flush()
    except BaseException as exc:
        report_error(exc)
        result = 1
    os._exit(result)
