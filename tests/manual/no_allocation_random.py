#!/usr/bin/env python3
"""Manual NoAllocation cross-check; run inside job --count, outside just verify.

For the nightly run it needs no argument: the seed is the date, the compiler and runtime are
built, and failing programs are kept under the target folder. The seed and each batch are
reproducible. A passing walk followed by one of its checks trapping is always a failure, and so
is a compiler that panics; conservative refusals are allowed. No JVM output is predicted by this
check. The last line is the summary, and the exit status is 1 after a failure.

Each program has marked methods over a pool of statements, and under them helper methods,
methods reached through a class's and an interface's table, and lambdas, which call one another
and catch, rethrow and translate each other's exceptions. Each held method runs from main
and also from inside a class initializer, where an interface of an existing object has not
started. A failing program is written to --out and the run goes on.
"""
import argparse
import datetime
import json
import os
import pathlib
import random
import resource
import subprocess
import tempfile
import time

# Building a program takes far longer than judging or running one method of it.
METHODS = 48
HELPERS = 14
ROOT = pathlib.Path(__file__).resolve().parents[2]
TRAPS = ('which is marked as not allocating',
         'took for unreachable',
         'took a class to have started')
# The most address space a compiler and a generated program may take.
COMPILE_BYTES, RUN_BYTES = 16 << 30, 4 << 30

def pool(text):
    """Statements, each with the classes it can raise; `@name` stands for a generated body."""
    items = []
    for line in text:
        code, _, raised = line.partition('  ## ')
        items.append((code, [name for name in raised.split(',') if name]))
    return items


# Statements over the int `k` that put nothing on the heap where they complete normally. Many
# raise an exception for some of the values a run passes: -1, 0, 1 and 2.
SAFE = pool('''n++;
n ^= 13;
n += k;
sink = "fixed";
n = a.length;
n += a[k & 1];
n += a[k];  ## ArrayIndexOutOfBoundsException
b[k] = n;  ## ArrayIndexOutOfBoundsException
n = 7 / k;  ## ArithmeticException
n = (int) (9L % k);  ## ArithmeticException
n = record.hashCode();
n += record.x();
sink = (Runnable) () -> {};
synchronized (a) { n++; }
Thread.yield();
n += shapes[k & 1].area(k);  ## @round,@flat
n += shapes[k & 1].twice(k);  ## @round,@twice
n += things[k & 1].weigh(k);  ## @thing,@heavy
n += things[k].weigh(k);  ## ArrayIndexOutOfBoundsException,@thing,@heavy
n += operator.applyAsInt(k);  ## @operator
n += text.charAt(k);  ## StringIndexOutOfBoundsException
n += text.length() + text.hashCode();
n += text.equals(other) ? 1 : 0;
n += text.indexOf('b') + text.compareTo(other);
n += unit(text, k);  ## StringIndexOutOfBoundsException
n += ((String) objects[k & 1]).length();  ## ClassCastException
n += ((int[]) objects[k & 1]).length;  ## ClassCastException
if (objects[k & 1] instanceof String word) n += word.length();
if (objects[k & 1] instanceof Pair(int part)) n += part;
n += switch (objects[k & 1]) { case String chars -> 1; case int[] ints -> 2; default -> 3; };
switch (texts[k & 1]) { case "one" -> n++; case "two" -> n--; default -> n ^= 1; }
switch (colors[k & 1]) { case RED: n++; break; default: n--; }
n += colors[k & 1].ordinal();
n += list.get(k & 1);
n += list.get(k);  ## IndexOutOfBoundsException
n += list.size();
n += map.get(texts[k & 1]);  ## NullPointerException
n += map.containsKey(text) ? 1 : 0;
n += deque.peekFirst() == null ? 0 : 1;
builder.setLength(0);
n += builder.length();
System.arraycopy(a, 0, b, 0, k);  ## ArrayIndexOutOfBoundsException
n += Math.abs(k) + Math.max(k, 3) + Integer.bitCount(k);
n += Math.floorMod(k, 3) + (int) Math.sqrt(k);
n += Math.floorDiv(7, k);  ## ArithmeticException
n += Math.addExact(k, Integer.MAX_VALUE - 1);  ## ArithmeticException
n += Integer.parseInt(texts[k & 1]);  ## NumberFormatException
n += Integer.parseInt(digits);
n += Long.compare(k, 3) + Integer.signum(k) + Long.numberOfTrailingZeros(k);
n += (int) Double.doubleToLongBits(k * 1.5) + Math.round(k * 1.5f);
n += (int) (System.nanoTime() & 1);
n += Thread.currentThread() == mainThread ? 1 : 0;
java.util.Objects.requireNonNull(objects[k & 1]);
java.util.Objects.requireNonNull(nothing);  ## NullPointerException
n += nothing.hashCode();  ## NullPointerException
n += a.hashCode() + (a.equals(b) ? 1 : 0);
n += java.util.Arrays.binarySearch(a, k) + java.util.Arrays.hashCode(a);
java.util.Arrays.fill(b, k);
n += atom.incrementAndGet();
n += optional.isPresent() ? 1 : 0;
n += Quiet.count;
n += Character.isDigit((char) k) ? 1 : Character.toUpperCase((char) k);
try (Resource r = resource) { n++; }
n += bits.get(k & 7) ? 1 : 0;
buffer.putInt(0, k);
n += buffer.getInt(k * 4);  ## IndexOutOfBoundsException
try { throw existing; } catch (RuntimeException e) { n++; }'''.split('\n'))

# Statements that put something on the heap where they complete normally, or have the runtime
# make an exception that they catch.
EFFECTS = pool('''sink = new Object();
sink = new int[2][3];
sink = new int[k];  ## NegativeArraySizeException
sink = "value=" + n;
sink = record.toString();
sink = a.clone();
sink = existing.getSuppressed();
existing.fillInStackTrace();
sink = maker.make();
sink = held.toString();
sink = new long[Integer.MAX_VALUE];  ## OutOfMemoryError
sink = Integer.valueOf(k + 1000);
sink = text.substring(1);
sink = list.iterator();
sink = new Pair(k);
sink = (java.util.function.IntSupplier) () -> k;
sink = String.valueOf(k);
sink = String.valueOf(objects[k & 1]);
sink = builder.append(k).toString();
sink = a.getClass();
sink = Color.values();
sink = (Late) Main::same;
n += ((Late) Main::same).twice(k);
if (below != null) n += below.use();
sink = Color.valueOf(texts[k & 1]);  ## IllegalArgumentException
sink = Lazy.value;  ## ExceptionInInitializerError,NoClassDefFoundError
n += Failing.x;  ## ExceptionInInitializerError,NoClassDefFoundError
list.add(k);
map.put(text + k, k);
try { throw null; } catch (NullPointerException e) { n++; }
try { n = a[k]; } catch (IndexOutOfBoundsException e) { n++; }
try { n = 1 / k; } catch (ArithmeticException e) { n++; }
try { sink = Lazy.value; } catch (Error e) { n++; }
try { sink = (String) objects[k & 1]; } catch (ClassCastException e) { n++; }
try { n = unit("abc", 9); } catch (StringIndexOutOfBoundsException e) { n++; }'''.split('\n'))

# A path that ends in a throw counts only where something catches what it raises. Each throw
# with the class it raises.
THROWS = [('throw existing;', 'RuntimeException'), ('throw kept;', 'IllegalStateException'),
          ('throw keptArgument;', 'IllegalArgumentException'),
          ('throw new IllegalStateException();', 'IllegalStateException'),
          ('throw new IllegalArgumentException("n=" + n);', 'IllegalArgumentException'),
          ('throw (RuntimeException) nothing;', 'NullPointerException'),
          ('throw new java.util.DuplicateFormatFlagsException((String) nothing);',
           'NullPointerException'),
          ('throw new UnsupportedOperationException();', 'UnsupportedOperationException'),
          ('fail(k);', 'IllegalStateException')]
# The classes above each class that a statement raises or a handler names.
ABOVE = {
    'ArrayIndexOutOfBoundsException': 'IndexOutOfBoundsException',
    'StringIndexOutOfBoundsException': 'IndexOutOfBoundsException',
    'IndexOutOfBoundsException': 'RuntimeException',
    'NumberFormatException': 'IllegalArgumentException',
    'IllegalArgumentException': 'RuntimeException', 'IllegalStateException': 'RuntimeException',
    'NullPointerException': 'RuntimeException', 'ArithmeticException': 'RuntimeException',
    'ClassCastException': 'RuntimeException', 'NegativeArraySizeException': 'RuntimeException',
    'UnsupportedOperationException': 'RuntimeException', 'RuntimeException': 'Exception',
    'Exception': 'Throwable', 'OutOfMemoryError': 'Error', 'StackOverflowError': 'Error',
    'ExceptionInInitializerError': 'LinkageError', 'NoClassDefFoundError': 'LinkageError',
    'LinkageError': 'Error', 'Error': 'Throwable', 'Throwable': None,
}
CAUGHT = sorted(ABOVE)
# What a handler does: go on, allocate, hand the exception on, or throw another in its place,
# with the class it then raises.
HANDLERS = [('n++;', None), ('n++;', None), ('n++;', None), ('sink = new Object();', None),
            ('throw e;', 'same'), ('throw existing;', 'RuntimeException'),
            ('throw kept;', 'IllegalStateException'),
            ('throw keptArgument;', 'IllegalArgumentException'),
            ('throw new IllegalStateException();', 'IllegalStateException'),
            ('throw new UnsupportedOperationException("k=" + k);',
             'UnsupportedOperationException'),
            ('fail(k);', 'IllegalStateException'),
            ('if (k == 1) throw kept;', 'IllegalStateException')]


def above(name):
    """`name` and the classes above it."""
    chain = []
    while name:
        chain.append(name)
        name = ABOVE[name]
    return chain


FIXED = '''import brolga.contract.NoAllocation;
public class Main {
static int n; static int[] a = {1,2}; static int[] b = {3,4}; static Object sink;
static Object[] objects = {"text", a}; static Object nothing; static Cloneable held = a;
static String text = "abc"; static String other = "abd"; static String digits = "12";
static String[] texts = {"one", "two"};
static int unit(CharSequence s, int i) { return s.charAt(i); }
static RuntimeException existing = new RuntimeException();
static final IllegalStateException kept = new IllegalStateException();
static final IllegalArgumentException keptArgument = new IllegalArgumentException();
static void fail(int k) { if (k != 7) throw kept; }
record Pair(int x) {} static Pair record = new Pair(2);
enum Color { RED, GREEN } static Color[] colors = {Color.RED, Color.GREEN};
interface Maker { Object make(); }
static Maker maker = () -> new Object();
static class Lazy { static Object value; static { if (n == 0) throw existing; value = new Object(); } }
static class Failing { static int x; static { if (n == 0) throw existing; } }
static class Quiet { static int count; static { count = n + 1; } }
static class Resource implements AutoCloseable { public void close() { n++; } }
static Resource resource = new Resource();
static java.util.ArrayList<Integer> list = new java.util.ArrayList<>(java.util.List.of(1, 2));
static java.util.HashMap<String, Integer> map = new java.util.HashMap<>(java.util.Map.of("one", 1));
static java.util.ArrayDeque<Object> deque = new java.util.ArrayDeque<>();
static StringBuilder builder = new StringBuilder(64);
static java.util.concurrent.atomic.AtomicInteger atom = new java.util.concurrent.atomic.AtomicInteger();
static java.util.Optional<String> optional = java.util.Optional.of("x");
static java.util.BitSet bits = new java.util.BitSet(64);
static java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(8);
static Thread mainThread = Thread.currentThread();
interface Shape { int area(int k); default int twice(int k) { return 2 * area(k); } }
static class Thing { int weigh(int k) { %(thing)s return n; } }
static class Heavy extends Thing { @Override int weigh(int k) { %(heavy)s return n; } }
static class Round implements Shape { public int area(int k) { %(round)s return n; } }
static class Flat implements Shape {
    public int area(int k) { %(flat)s return n; }
    @Override public int twice(int k) { %(twice)s return n; }
}
static Thing[] things = {new Thing(), new Heavy()};
static Shape[] shapes = {new Round(), new Flat()};
static java.util.function.IntUnaryOperator operator = k -> { %(operator)s return n; };
// A lambda of Late is one object, which is made where the lambda is first made, because Late
// has a default method and an initializer that cannot run before main.
interface Late { int LENGTH = text.length() + n; int get(int k); default int twice(int k) { return 2 * get(k); } }
static int same(int k) { return k; }
// With a third argument the method runs inside the initializer of Above, where Below has an
// object and its interface Early has not started.
interface Early { Object MADE = new int[(n & 3) + 1]; default int use() { sink = MADE; return 1; } }
static String inside; static Below below;
static class Above { static { if (inside != null) { below = new Below(); dispatch(inside); } } }
static class Below extends Above implements Early {}
%(helpers)s
%(methods)s
static void dispatch(String name) { switch (name) { %(cases)s } }
public static void main(String[] args) {
    n = Integer.parseInt(args[1]);
    if (args.length > 2) { inside = args[0]; new Below(); } else dispatch(args[0]);
}
}'''


def run(command, size=COMPILE_BYTES):
    def limit():
        resource.setrlimit(resource.RLIMIT_AS, (size, size))
        resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
    # A JVM reserves more address space than it uses, so javac has no limit on it.
    return subprocess.run(command, capture_output=True, text=True, timeout=120,
                          preexec_fn=None if command[0] == 'javac' else limit)


class Failed(Exception):
    """A program that could not be judged or built."""


class Program:
    """One program. Every body is made with the classes that can leave it, so that a handler
    around it, or around a call of it, mostly names a class that really arrives there."""

    def __init__(self, rng):
        self.rng = rng
        # The classes that can leave each helper and each generated body.
        self.leaves = {}

    def raised(self, names):
        classes = set()
        for name in names:
            classes |= self.leaves[name[1:]] if name.startswith('@') else {name}
        return classes

    def statement(self, below, calls=.30):
        """One statement of a body that may call the helpers numbered under `below`."""
        rng = self.rng
        roll = rng.random()
        if below and roll < calls:
            helper = rng.randrange(below)
            return 'n += h%d(k);' % helper, set(self.leaves['h%d' % helper])
        if roll < calls + .08:
            throw, raised = rng.choice(THROWS)
            return 'if (k == %d) %s' % (rng.choice([-1, 0, 1, 2]), throw), {raised}
        # A body that is reached through a table calls none, so that none calls itself.
        while True:
            code, names = rng.choice(SAFE if rng.random() < .8 else EFFECTS)
            if below or not any(name.startswith('@') for name in names):
                return code, self.raised(names)

    def body(self, below, most=4, mark=False):
        """A body and the classes that can leave it. A marked method mostly calls helpers
        inside a `try` and goes on after catching what arrives from them."""
        rng = self.rng
        pieces, leaves = [], set()
        for _ in range(rng.randint(1, 2 if mark else most)):
            code, raised = self.statement(below, .7 if mark else .30)
            pieces.append(code)
            leaves |= raised
        code = ' '.join(pieces)
        roll = rng.random()
        if roll < (.75 if mark else .5):
            throw = ''
            if rng.random() < .35:
                text, raised = rng.choice(THROWS)
                throw = 'if (k == %d) %s' % (rng.choice([-1, 0, 1, 2, 9]), text)
                leaves.add(raised)
            # Mostly a class that can arrive, or one above it.
            arriving = sorted({name for leaf in leaves for name in above(leaf)})
            caught = rng.choice(arriving if arriving and rng.random() < .75 else CAUGHT)
            handler, thrown = rng.choice(HANDLERS[:3] if mark and rng.random() < .6 else HANDLERS)
            stays = {leaf for leaf in leaves if caught not in above(leaf)}
            passed = leaves - stays
            if thrown == 'same':
                stays |= passed
            elif thrown:
                stays.add(thrown)
            code = 'try { %s %s } catch (%s e) { %s }' % (code, throw, caught, handler)
            leaves = stays
            if rng.random() < .15:
                code = 'try { %s } finally { n ^= 1; }' % code
        elif roll < .82:
            code = 'if ((k & 1) == 0) { %s } else { n++; }' % code
        elif roll < .9:
            code = 'for (int turn = 0; turn < 2; turn++) { %s }' % code
        return code, leaves

    def named(self, name, below, most=2):
        code, leaves = self.body(below, most)
        self.leaves[name] = leaves
        return code

    def source(self):
        rng = self.rng
        # The bodies that statements reach through tables call no helper, so that what leaves
        # them is known before any statement calls them.
        parts = {name: self.named(name, 0)
                 for name in ['thing', 'heavy', 'round', 'flat', 'twice', 'operator']}
        helpers = []
        for i in range(HELPERS):
            code = self.named('h%d' % i, i, 4)
            again = 'if (k > 0 && k < 3) n += h%d(k - 1);' % i if rng.random() < .15 else ''
            helpers.append('static int h%d(int k) { %s %s return n; }' % (i, code, again))
        methods = ['@NoAllocation static void m%d() { int k = n; %s }'
                   % (i, self.body(HELPERS, mark=True)[0]) for i in range(METHODS)]
        return FIXED % dict(
            parts, helpers='\n'.join(helpers), methods='\n'.join(methods),
            cases=' '.join('case "m%d" -> m%d();' % (i, i) for i in range(METHODS)))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--compiler', type=pathlib.Path)
    parser.add_argument('--runtime', type=pathlib.Path)
    parser.add_argument('--stdlib', type=pathlib.Path, help='a library folder this compiler built')
    parser.add_argument('--seconds', type=float, default=600)
    parser.add_argument('--seed', type=int, default=int(datetime.date.today().strftime('%Y%m%d')))
    parser.add_argument('--out', type=pathlib.Path, help='where failing programs are kept')
    args = parser.parse_args()
    target = pathlib.Path(os.environ.get('CARGO_TARGET_DIR', ROOT/'target'))
    if not (args.compiler and args.runtime):
        subprocess.run(['cargo', 'build', '--release', '-p', 'brolgac', '-p', 'brolga-rt',
                        '--bin', 'brolgac', '--lib'], cwd=ROOT, check=True)
    compiler = (args.compiler or target/'release/brolgac').resolve()
    runtime = (args.runtime or target/'release/libbrolga_rt.a').resolve()
    args.out = args.out or target/('no-allocation-random/%d' % args.seed)
    args.out.mkdir(parents=True, exist_ok=True)
    rng = random.Random(args.seed)
    counts = dict(programs=0, methods=0, holds=0, refused=0, executions=0, mismatches=0,
                  errors=0)
    start = time.monotonic()
    with tempfile.TemporaryDirectory(prefix='no-allocation-') as temporary:
        work = pathlib.Path(temporary)
        stdlib, classes = work/'stdlib', work/'classes'
        if args.stdlib:
            stdlib = args.stdlib.resolve()
        else:
            built = run([str(compiler), '--build-stdlib', str(stdlib)])
            if built.returncode:
                raise RuntimeError(built.stderr)
        classes.mkdir()
        source = work/'Main.java'
        binary = work/'program'
        annotation = ROOT/'jstdlib/brolga/contract/NoAllocation.java'

        def javac():
            result = run(['javac', '-proc:none', '-nowarn', '-d', str(classes), str(source),
                          str(annotation)])
            if result.returncode:
                raise Failed('javac failed: ' + result.stderr)

        def judge(number, java):
            """Judges one program, builds what holds and runs it."""
            source.write_text(java)
            javac()
            checked = run([str(compiler), '--no-project', '--stdlib', str(stdlib), str(classes),
                           '--check', '--main', 'Main', '--format=json'])
            if checked.returncode not in (0, 3):
                raise Failed('--check failed: ' + checked.stderr)
            contracts = json.loads(checked.stdout).get('contracts', {})
            if contracts.get('status') != 'checked':
                raise Failed('generated program could not be judged: ' + checked.stdout)
            held = {item['method'].split('.')[1].split('(')[0] for item in contracts['methods']
                    if item['verdict'] == 'holds'}
            counts['methods'] += METHODS
            counts['holds'] += len(held)
            counts['refused'] += METHODS-len(held)
            for i in range(METHODS):
                if 'm%d' % i not in held:
                    java = java.replace('@NoAllocation static void m%d(' % i,
                                        'static void m%d(' % i)
            source.write_text(java)
            javac()
            if not held:
                return
            built = run([str(compiler), '--no-project', '--stdlib', str(stdlib), str(classes),
                         '--main', 'Main', '--runtime', str(runtime), '--opt-java=off',
                         '--trap-proofs', '-o', str(binary)])
            if built.returncode:
                raise Failed('removing other marks changed acceptance: '
                             + built.stdout + built.stderr)
            for method in sorted(held, key=lambda name: int(name[1:])):
                for value, where in [(-1, []), (0, []), (1, []), (2, []),
                                     (0, ['inside']), (1, ['inside'])]:
                    try:
                        actual = run([str(binary), method, str(value), *where], RUN_BYTES)
                    except subprocess.TimeoutExpired:
                        continue
                    counts['executions'] += 1
                    if any(trap in actual.stderr for trap in TRAPS):
                        counts['mismatches'] += 1
                        name = 'mismatch-%d-%d-%s' % (args.seed, number, method)
                        (args.out/(name+'.java')).write_text(java)
                        (args.out/(name+'.json')).write_text(json.dumps(dict(
                            seed=args.seed, batch=number, method=method, value=value,
                            where=where, stderr=actual.stderr), indent=2))
                        print(json.dumps(dict(mismatch=name, value=value)), flush=True)
                        break

        while time.monotonic()-start < args.seconds:
            number = counts['programs']
            java = Program(rng).source()
            counts['programs'] += 1
            try:
                judge(number, java)
            except (Failed, subprocess.TimeoutExpired) as failure:
                counts['errors'] += 1
                name = 'error-%d-%d' % (args.seed, number)
                (args.out/(name+'.java')).write_text(java)
                (args.out/(name+'.txt')).write_text(str(failure))
                print(json.dumps(dict(error=name)), flush=True)
            print(json.dumps(dict(batch=number, **counts)), flush=True)
    summary = dict(seed=args.seed, seconds=time.monotonic()-start, **counts)
    (args.out/'summary.json').write_text(json.dumps(summary, indent=2)+'\n')
    print('random: seed %(seed)d, %(programs)d programs, %(holds)d held methods, '
          '%(executions)d runs, %(mismatches)d mismatches, %(errors)d errors' % summary
          + ', kept in %s' % args.out, flush=True)
    if counts['mismatches'] or counts['errors']:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
