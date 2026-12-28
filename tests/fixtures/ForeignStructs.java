import java.lang.foreign.*;
import java.lang.foreign.MemoryLayout.PathElement;
import java.lang.invoke.MethodHandle;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.*;
import static java.lang.foreign.MemoryLayout.*;
import static java.lang.foreign.ValueLayout.*;

// Structs and unions by value, variable arguments, errno and critical: what they give, what the
// linker refuses, and what is checked before C runs, in which order.
public class ForeignStructs {
    interface Action { Object run() throws Throwable; }

    static void t(String name, Action action) {
        try {
            System.out.println(name + " = " + mask(String.valueOf(action.run())));
        } catch (NullPointerException e) {
            System.out.println(name + " ! NullPointerException");
        } catch (Throwable e) {
            System.out.println(name + " ! " + e.getClass().getName() + ": " + mask(String.valueOf(e.getMessage())));
        }
    }

    /** Addresses differ from run to run. */
    static String mask(String s) {
        return s.replaceAll("0x[0-9a-f]{6,}", "0xA");
    }

    static final Linker LINKER = Linker.nativeLinker();
    static final SymbolLookup LIB =
            SymbolLookup.libraryLookup(Path.of(System.getenv("FOREIGN_LIB")), Arena.global());
    static final Arena ARENA = Arena.global();

    static final StructLayout PAIR = structLayout(JAVA_INT.withName("a"), JAVA_INT.withName("b")).withName("pair");
    static final StructLayout THREE = structLayout(sequenceLayout(3, JAVA_BYTE));
    static final StructLayout SEVEN = structLayout(sequenceLayout(7, JAVA_BYTE));
    static final StructLayout MIXED = structLayout(JAVA_FLOAT, JAVA_INT, JAVA_DOUBLE);
    static final StructLayout POINT3 = structLayout(JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT);
    static final StructLayout BIG = structLayout(JAVA_LONG, JAVA_LONG, JAVA_LONG);
    static final UnionLayout NUMBER = unionLayout(JAVA_INT, JAVA_FLOAT);
    static final StructLayout TAGGED = structLayout(JAVA_BYTE, paddingLayout(3), NUMBER);
    static final StructLayout STATE = Linker.Option.captureStateLayout();
    static final Linker.Option ERRNO = Linker.Option.captureCallState("errno");

    static MethodHandle handle(String name, FunctionDescriptor descriptor, Linker.Option... options) {
        return LINKER.downcallHandle(LIB.findOrThrow(name), descriptor, options);
    }

    static final MethodHandle MAKE_PAIR = handle("make_pair", FunctionDescriptor.of(PAIR, JAVA_INT, JAVA_INT));
    static final MethodHandle SWAP = handle("swap", FunctionDescriptor.of(PAIR, PAIR));
    static final MethodHandle BOTH = handle("both", FunctionDescriptor.of(JAVA_LONG, PAIR, PAIR));
    static final MethodHandle MAKE_THREE = handle("make_three", FunctionDescriptor.of(THREE));
    static final MethodHandle MAKE_SEVEN = handle("make_seven", FunctionDescriptor.of(SEVEN));
    static final MethodHandle SUM_SEVEN = handle("sum_seven", FunctionDescriptor.of(JAVA_INT, SEVEN));
    static final MethodHandle SCALE = handle("scale", FunctionDescriptor.of(MIXED, MIXED, JAVA_DOUBLE));
    static final MethodHandle ADD = handle("add", FunctionDescriptor.of(POINT3, POINT3, POINT3));
    static final MethodHandle MAKE_BIG = handle("make_big", FunctionDescriptor.of(BIG, JAVA_LONG));
    static final MethodHandle NEXT_BIG = handle("next_big", FunctionDescriptor.of(BIG, BIG));
    static final MethodHandle TAKE_TAGGED = handle("take_tagged", FunctionDescriptor.of(JAVA_INT, TAGGED));
    static final MethodHandle AS_NUMBER = handle("as_number", FunctionDescriptor.of(NUMBER, JAVA_FLOAT));
    static final MethodHandle MAKE_EMPTY = handle("make_empty", FunctionDescriptor.of(structLayout()));
    static final MethodHandle CALLS = handle("calls_made", FunctionDescriptor.of(JAVA_LONG));
    static final MethodHandle FAIL = handle("fail", FunctionDescriptor.of(JAVA_INT, JAVA_INT), ERRNO);
    static final MethodHandle FAIL_PAIR = handle("fail_pair", FunctionDescriptor.of(PAIR, JAVA_INT), ERRNO);
    static final MethodHandle FAIL_BIG = handle("fail_big", FunctionDescriptor.of(BIG, JAVA_INT), ERRNO);
    static final MethodHandle FAIL_DOUBLE = handle("fail_double", FunctionDescriptor.of(JAVA_DOUBLE, JAVA_DOUBLE), ERRNO);

    static MemorySegment pair(int a, int b) {
        MemorySegment s = ARENA.allocate(PAIR);
        s.set(JAVA_INT, 0, a);
        s.set(JAVA_INT, 4, b);
        return s;
    }

    static String bytes(MemorySegment s) {
        StringJoiner out = new StringJoiner(" ");
        for (long i = 0; i < s.byteSize(); i++) {
            out.add(String.valueOf(s.get(JAVA_BYTE, i)));
        }
        return "[" + out + "]";
    }

    static String longs(MemorySegment s) {
        StringJoiner out = new StringJoiner(" ");
        for (long i = 0; i < s.byteSize() / 8; i++) {
            out.add(String.valueOf(s.getAtIndex(JAVA_LONG, i)));
        }
        return "[" + out + "]";
    }

    static String floats(MemorySegment s) {
        StringJoiner out = new StringJoiner(" ");
        for (long i = 0; i < s.byteSize() / 4; i++) {
            out.add(String.valueOf(s.getAtIndex(JAVA_FLOAT, i)));
        }
        return "[" + out + "]";
    }

    static String ints(MemorySegment s) {
        return s.get(JAVA_INT, 0) + "," + s.get(JAVA_INT, 4);
    }

    static SegmentAllocator giving(MemorySegment s) {
        return (size, align) -> {
            System.out.println("  allocate(" + size + "," + align + ")");
            return s;
        };
    }

    static SegmentAllocator logging() {
        return new SegmentAllocator() {
            public MemorySegment allocate(long size, long align) {
                System.out.println("  allocate(" + size + "," + align + ")");
                return ARENA.allocate(size, align);
            }

            @Override
            public MemorySegment allocate(MemoryLayout layout) {
                System.out.println("  allocate(layout " + layout + ")");
                return ARENA.allocate(layout);
            }
        };
    }

    static long ran() throws Throwable {
        return (long) CALLS.invokeExact();
    }

    static MemorySegment closed(long size) {
        Arena gone = Arena.ofConfined();
        MemorySegment s = gone.allocate(size, 8);
        gone.close();
        return s;
    }

    static MemorySegment foreignThreads(long size) throws InterruptedException {
        MemorySegment[] made = new MemorySegment[1];
        // No thread can close another's arena, so the memory itself is the global arena's.
        MemorySegment memory = ARENA.allocate(size, 8);
        Thread thread = new Thread(() -> made[0] = memory.reinterpret(size, Arena.ofConfined(), null));
        thread.start();
        thread.join();
        return made[0];
    }

    static void values() throws Throwable {
        t("make_pair", () -> ints((MemorySegment) MAKE_PAIR.invokeExact(logging(), 3, -4)));
        t("swap", () -> ints((MemorySegment) SWAP.invokeExact((SegmentAllocator) ARENA, pair(5, 6))));
        t("both", () -> (long) BOTH.invokeExact(pair(1, 2), pair(3, 4)));
        t("three", () -> bytes((MemorySegment) MAKE_THREE.invokeExact(logging())));
        t("seven", () -> bytes((MemorySegment) MAKE_SEVEN.invokeExact(logging())));
        t("sum_seven", () -> {
            MemorySegment s = ARENA.allocate(SEVEN);
            for (int i = 0; i < 7; i++) s.set(JAVA_BYTE, i, (byte) (i + 1));
            return (int) SUM_SEVEN.invokeExact(s);
        });
        t("scale", () -> {
            MemorySegment m = ARENA.allocate(MIXED);
            m.set(JAVA_FLOAT, 0, 1.5f);
            m.set(JAVA_INT, 4, 4);
            m.set(JAVA_DOUBLE, 8, 2.25);
            MemorySegment r = (MemorySegment) SCALE.invokeExact((SegmentAllocator) ARENA, m, 3.0);
            return r.get(JAVA_FLOAT, 0) + " " + r.get(JAVA_INT, 4) + " " + r.get(JAVA_DOUBLE, 8);
        });
        t("add", () -> {
            MemorySegment a = ARENA.allocate(POINT3);
            MemorySegment b = ARENA.allocate(POINT3);
            for (int i = 0; i < 3; i++) {
                a.setAtIndex(JAVA_FLOAT, i, i + 0.5f);
                b.setAtIndex(JAVA_FLOAT, i, 10 * i);
            }
            MemorySegment r = (MemorySegment) ADD.invokeExact((SegmentAllocator) ARENA, a, b);
            return floats(r);
        });
        // A result C writes to memory is allocated by its layout, without names.
        t("make_big", () -> longs((MemorySegment) MAKE_BIG.invokeExact(logging(), 7L)));
        t("next_big", () -> {
            MemorySegment b = ARENA.allocate(BIG);
            b.set(JAVA_LONG, 16, 40L);
            return longs((MemorySegment) NEXT_BIG.invokeExact((SegmentAllocator) ARENA, b));
        });
        t("make_big named", () -> {
            StructLayout named = structLayout(JAVA_LONG.withName("x"), JAVA_LONG, JAVA_LONG.withName("z")).withName("big");
            MethodHandle h = handle("make_big", FunctionDescriptor.of(named, JAVA_LONG));
            return ((MemorySegment) h.invokeExact(logging(), 1L)).byteSize();
        });
        t("tagged int", () -> {
            MemorySegment s = ARENA.allocate(TAGGED);
            s.set(JAVA_INT, 4, 77);
            return (int) TAKE_TAGGED.invokeExact(s);
        });
        t("tagged float", () -> {
            MemorySegment s = ARENA.allocate(TAGGED);
            s.set(JAVA_BYTE, 0, (byte) 1);
            s.set(JAVA_FLOAT, 4, 12.5f);
            return (int) TAKE_TAGGED.invokeExact(s);
        });
        t("as_number", () -> ((MemorySegment) AS_NUMBER.invokeExact((SegmentAllocator) ARENA, 1.0f)).get(JAVA_INT, 0));
        t("empty", () -> ((MemorySegment) MAKE_EMPTY.invokeExact(logging())).byteSize());
        t("empty type", () -> MAKE_EMPTY.type());
    }

    static void narrow() throws Throwable {
        MethodHandle whole = handle("whole", FunctionDescriptor.of(JAVA_LONG, JAVA_BYTE), ERRNO);
        MethodHandle wholeShort = handle("whole", FunctionDescriptor.of(JAVA_LONG, JAVA_SHORT), ERRNO);
        MethodHandle wholeChar = handle("whole", FunctionDescriptor.of(JAVA_LONG, JAVA_CHAR), ERRNO);
        MethodHandle wholeBoolean = handle("whole", FunctionDescriptor.of(JAVA_LONG, JAVA_BOOLEAN), ERRNO);
        MemorySegment state = ARENA.allocate(STATE);
        t("whole byte", () -> (byte) (long) whole.invokeExact(state, (byte) -2));
        t("whole short", () -> (short) (long) wholeShort.invokeExact(state, (short) -3));
        t("whole char", () -> (long) wholeChar.invokeExact(state, '\uffff') & 0xffff);
        t("whole boolean", () -> (long) wholeBoolean.invokeExact(state, true) & 0xff);
    }

    static void errno() throws Throwable {
        MemorySegment state = ARENA.allocate(STATE);
        long at = STATE.byteOffset(PathElement.groupElement("errno"));
        t("state layout", () -> STATE + " " + STATE.byteSize() + " " + STATE.byteAlignment()
                + " " + (STATE == Linker.Option.captureStateLayout()));
        t("fail", () -> (int) FAIL.invokeExact(state, 33) + " errno " + state.get(JAVA_INT, at));
        t("fail_pair", () -> ints((MemorySegment) FAIL_PAIR.invokeExact((SegmentAllocator) ARENA, state, 4))
                + " errno " + state.get(JAVA_INT, at));
        t("fail_big", () -> longs((MemorySegment) FAIL_BIG.invokeExact((SegmentAllocator) ARENA, state, 5))
                + " errno " + state.get(JAVA_INT, at));
        t("fail_double", () -> (double) FAIL_DOUBLE.invokeExact(state, 6.0) + " errno " + state.get(JAVA_INT, at));
        t("read-only state", () -> {
            MemorySegment held = ARENA.allocate(STATE);
            int result = (int) FAIL.invokeExact(held.asReadOnly(), 12);
            return result + " errno " + held.get(JAVA_INT, at);
        });
        t("both options", () -> {
            MethodHandle h = handle("fail", FunctionDescriptor.of(JAVA_INT, JAVA_INT), ERRNO, Linker.Option.critical(false));
            return (int) h.invokeExact(state, 2) + " " + state.get(JAVA_INT, at) + " " + h;
        });
        t("critical alone", () -> {
            MethodHandle h = handle("swap", FunctionDescriptor.of(PAIR, PAIR), Linker.Option.critical(true));
            return ints((MemorySegment) h.invokeExact((SegmentAllocator) ARENA, pair(1, 2))) + " " + h;
        });
        t("critical numbers", () -> {
            MethodHandle h = handle("whole", FunctionDescriptor.of(JAVA_LONG, JAVA_LONG), Linker.Option.critical(true));
            return (long) h.invokeExact(9L) + " " + h;
        });
    }

    static void variable() throws Throwable {
        MemorySegment kinds = ARENA.allocateFrom("ijd");
        MethodHandle three = handle("variable",
                FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG, JAVA_DOUBLE),
                Linker.Option.firstVariadicArg(1));
        t("variable ijd", () -> (long) three.invokeExact(kinds, -1, 1L << 40, 2.5));
        // Enough to use up the registers.
        MemoryLayout[] layouts = new MemoryLayout[25];
        layouts[0] = ADDRESS;
        for (int i = 1; i < 25; i += 2) {
            layouts[i] = JAVA_INT;
            layouts[i + 1] = JAVA_DOUBLE;
        }
        MethodHandle many = handle("variable", FunctionDescriptor.of(JAVA_LONG, layouts),
                Linker.Option.firstVariadicArg(1));
        t("variable many", () -> (long) many.invokeExact(ARENA.allocateFrom("idididididididididididid"),
                1, 1.5, 2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6, 6.5, 7, 7.5, 8, 8.5, 9, 9.5, 10, 10.5, 11, 11.5, 12, 12.5));
        MethodHandle structs = handle("variable",
                FunctionDescriptor.of(JAVA_LONG, ADDRESS, PAIR, BIG, POINT3, PAIR),
                Linker.Option.firstVariadicArg(1));
        t("variable structs", () -> {
            MemorySegment b = ARENA.allocate(BIG);
            b.set(JAVA_LONG, 0, 100L);
            b.set(JAVA_LONG, 16, 200L);
            MemorySegment p = ARENA.allocate(POINT3);
            p.set(JAVA_FLOAT, 0, 1f);
            p.set(JAVA_FLOAT, 4, 2f);
            p.set(JAVA_FLOAT, 8, 3f);
            return (long) structs.invokeExact(ARENA.allocateFrom("pbPp"), pair(1, 2), b, p, pair(3, 4));
        });
        MethodHandle none = handle("variable", FunctionDescriptor.of(JAVA_LONG, ADDRESS), Linker.Option.firstVariadicArg(1));
        t("variable none", () -> (long) none.invokeExact(ARENA.allocateFrom("")));
    }

    static void link(String name, FunctionDescriptor descriptor, Linker.Option... options) {
        t("link " + name, () -> LINKER.downcallHandle(descriptor, options).type());
        t("link bound " + name, () -> LINKER.downcallHandle(MemorySegment.ofAddress(1), descriptor, options).type());
    }

    static void arg(String name, MemoryLayout layout) {
        link(name, FunctionDescriptor.ofVoid(layout));
    }

    static MemoryLayout[] repeated(int n, MemoryLayout layout) {
        MemoryLayout[] all = new MemoryLayout[n];
        Arrays.fill(all, layout);
        return all;
    }

    static void layouts() {
        arg("padded", structLayout(JAVA_BYTE, paddingLayout(3), JAVA_INT));
        arg("excess padding", structLayout(JAVA_BYTE, paddingLayout(7), JAVA_INT));
        arg("split padding", structLayout(JAVA_BYTE, paddingLayout(1), paddingLayout(2), JAVA_INT));
        arg("no trailing", structLayout(JAVA_INT, JAVA_BYTE));
        arg("excess trailing", structLayout(JAVA_INT, paddingLayout(4)));
        arg("leading padding", structLayout(paddingLayout(4), JAVA_INT));
        arg("only padding", structLayout(paddingLayout(4)));
        arg("empty struct", structLayout());
        arg("empty union", unionLayout());
        arg("over-aligned", structLayout(JAVA_INT, JAVA_INT).withByteAlignment(8));
        arg("long double alignment", structLayout(sequenceLayout(16, JAVA_BYTE)).withByteAlignment(16));
        arg("packed", structLayout(JAVA_BYTE, JAVA_INT.withByteAlignment(1)));
        arg("big-endian member", structLayout(JAVA_INT.withOrder(ByteOrder.BIG_ENDIAN)));
        arg("zero tail", structLayout(JAVA_LONG, sequenceLayout(0, JAVA_INT)));
        arg("zero in the middle", structLayout(JAVA_INT, paddingLayout(4), sequenceLayout(0, JAVA_LONG)));
        arg("union uneven", unionLayout(sequenceLayout(5, JAVA_BYTE), JAVA_INT));
        arg("union padded", unionLayout(sequenceLayout(5, JAVA_BYTE), JAVA_INT, paddingLayout(8)));
        arg("union padding too large", unionLayout(JAVA_INT, paddingLayout(16)));
        arg("union padding too small", unionLayout(JAVA_INT, paddingLayout(2)));
        arg("union two paddings", unionLayout(JAVA_INT, paddingLayout(8), paddingLayout(2)));
        arg("union only padding", unionLayout(paddingLayout(4)));
        arg("sequence", sequenceLayout(4, JAVA_INT));
        link("sequence result", FunctionDescriptor.of(sequenceLayout(4, JAVA_INT)));
        arg("sequence over-aligned", structLayout(sequenceLayout(2, JAVA_LONG).withByteAlignment(16)));
        arg("sequence of padding", structLayout(sequenceLayout(2, structLayout(paddingLayout(4)))));
        arg("empty sequence of a bad struct", structLayout(JAVA_INT, sequenceLayout(0, structLayout(JAVA_INT, paddingLayout(4)))));
        arg("nested bad", structLayout(structLayout(JAVA_INT, JAVA_BYTE)));
        arg("two faults", structLayout(structLayout(JAVA_INT, paddingLayout(4)), JAVA_BYTE));
        arg("named", PAIR);
        link("result struct unbound", FunctionDescriptor.of(PAIR, JAVA_INT), ERRNO);
        link("too many structs", FunctionDescriptor.ofVoid(repeated(84, structLayout(sequenceLayout(9, JAVA_BYTE)))));
        link("one struct too many", FunctionDescriptor.ofVoid(repeated(85, structLayout(sequenceLayout(9, JAVA_BYTE)))));
        link("large struct", FunctionDescriptor.ofVoid(structLayout(sequenceLayout(126, JAVA_LONG))));
        link("larger struct", FunctionDescriptor.ofVoid(structLayout(sequenceLayout(127, JAVA_LONG))));
        link("huge struct", FunctionDescriptor.ofVoid(structLayout(sequenceLayout(100000, JAVA_LONG))));
        link("capture 250 ints", FunctionDescriptor.ofVoid(repeated(250, JAVA_INT)), ERRNO);
        link("capture 251 ints", FunctionDescriptor.ofVoid(repeated(251, JAVA_INT)), ERRNO);
        link("variadic 251 ints", FunctionDescriptor.ofVoid(repeated(251, JAVA_INT)), Linker.Option.firstVariadicArg(0));
        link("300 longs", FunctionDescriptor.ofVoid(repeated(300, JAVA_LONG)));
        for (int n : new int[] {84, 85, 126, 127, 128, 253, 254, 255}) {
            FunctionDescriptor addresses = FunctionDescriptor.ofVoid(repeated(n, ADDRESS));
            link("pointer slots " + n, addresses);
            link("critical pointer slots " + n, addresses, Linker.Option.critical(false));
            link("heap pointer slots " + n, addresses, Linker.Option.critical(true));
        }
        for (int n = 248; n <= 252; n++) {
            FunctionDescriptor scalar = FunctionDescriptor.ofVoid(repeated(n, JAVA_INT));
            link("critical int slots " + n, scalar, Linker.Option.critical(false));
            link("heap int slots " + n, scalar, Linker.Option.critical(true));
            link("heap capture slots " + n, scalar, Linker.Option.critical(true), ERRNO);
        }
        MemoryLayout[] results = {PAIR, MIXED, POINT3, BIG, structLayout(JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE)};
        for (int r = 0; r < results.length; r++) {
            for (int n = 250; n <= 254; n++) {
                FunctionDescriptor descriptor = FunctionDescriptor.of(results[r], repeated(n, JAVA_INT));
                link("result slots " + r + " " + n, descriptor);
                link("heap result slots " + r + " " + n, descriptor, Linker.Option.critical(true));
            }
        }
    }

    static void options() {
        FunctionDescriptor d = FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_FLOAT, JAVA_BYTE, JAVA_SHORT,
                JAVA_CHAR, JAVA_BOOLEAN, PAIR);
        for (int i = -1; i <= 8; i++) {
            link("variadic " + i, d, Linker.Option.firstVariadicArg(i));
        }
        link("variadic twice", FunctionDescriptor.ofVoid(JAVA_INT), Linker.Option.firstVariadicArg(0), Linker.Option.firstVariadicArg(1));
        link("duplicate out of range", FunctionDescriptor.ofVoid(JAVA_INT), Linker.Option.firstVariadicArg(0), Linker.Option.firstVariadicArg(9));
        link("out of range before duplicate", FunctionDescriptor.ofVoid(JAVA_INT), Linker.Option.firstVariadicArg(9), Linker.Option.firstVariadicArg(0));
        link("duplicate before null", FunctionDescriptor.ofVoid(JAVA_INT), Linker.Option.firstVariadicArg(0), Linker.Option.firstVariadicArg(0), null);
        link("out of range before null", FunctionDescriptor.ofVoid(JAVA_INT), Linker.Option.firstVariadicArg(9), null);
        link("critical twice", FunctionDescriptor.ofVoid(JAVA_INT), Linker.Option.critical(true), Linker.Option.critical(false));
        link("capture twice", FunctionDescriptor.ofVoid(JAVA_INT), ERRNO, ERRNO);
        link("bad layout before index", FunctionDescriptor.ofVoid(sequenceLayout(1, JAVA_INT)), Linker.Option.firstVariadicArg(9));
        link("index before duplicate", FunctionDescriptor.ofVoid(JAVA_INT), Linker.Option.firstVariadicArg(9), Linker.Option.firstVariadicArg(9));
        link("duplicate before promotion", FunctionDescriptor.ofVoid(JAVA_FLOAT), Linker.Option.firstVariadicArg(0),
                Linker.Option.critical(true), Linker.Option.critical(true));
        link("index before null", FunctionDescriptor.ofVoid(JAVA_INT), Linker.Option.firstVariadicArg(9), null);
        link("promotion before count", FunctionDescriptor.ofVoid(repeated(300, JAVA_FLOAT)), Linker.Option.firstVariadicArg(0));
        // The messages after the layouts have been checked leave their names out.
        link("named variadic", FunctionDescriptor.ofVoid(JAVA_FLOAT.withName("f")), Linker.Option.firstVariadicArg(0));
        link("named index", FunctionDescriptor.ofVoid(ADDRESS.withTargetLayout(PAIR).withName("p")),
                Linker.Option.firstVariadicArg(9));
        link("empty before promotion", FunctionDescriptor.ofVoid(structLayout(), JAVA_FLOAT), Linker.Option.firstVariadicArg(0));
        t("NULL before options", () -> LINKER.downcallHandle(MemorySegment.NULL, FunctionDescriptor.ofVoid(),
                Linker.Option.critical(true), Linker.Option.critical(true)));
        t("unknown state", () -> Linker.Option.captureCallState("errno", "GetLastError", "no2"));
        t("null state", () -> Linker.Option.captureCallState((String) null));
        t("no states", () -> Linker.Option.captureCallState((String[]) null));
        // The names are looked at in turn, so the first that is null or unknown decides.
        t("null after a state", () -> Linker.Option.captureCallState("errno", null));
        t("null before unknown", () -> Linker.Option.captureCallState(null, "no2"));
        t("unknown before null", () -> Linker.Option.captureCallState("no2", null));
        t("texts", () -> Linker.Option.firstVariadicArg(-1) + " " + Linker.Option.critical(true) + " "
                + Linker.Option.critical(false) + " " + ERRNO);
        t("equals", () -> Linker.Option.firstVariadicArg(1).equals(Linker.Option.firstVariadicArg(1))
                + " " + Linker.Option.firstVariadicArg(1).equals(Linker.Option.firstVariadicArg(2))
                + " " + Linker.Option.critical(true).equals(Linker.Option.critical(true))
                + " " + Linker.Option.critical(true).equals(Linker.Option.critical(false))
                + " " + Linker.Option.captureCallState("errno", "errno").equals(ERRNO)
                + " " + (Linker.Option.captureCallState("errno").hashCode() == ERRNO.hashCode()));
    }

    /** What is wrong with a call is found in a fixed order, and C has not run unless it says so. */
    static void order() throws Throwable {
        MemorySegment good = pair(1, 2);
        MemorySegment small = ARENA.allocate(4, 4);
        MemorySegment closed = closed(8);
        MemorySegment theirs = foreignThreads(8);
        long before = ran();
        t("null arg", () -> (long) BOTH.invokeExact(good, (MemorySegment) null));
        t("closed arg before null", () -> (long) BOTH.invokeExact(closed, (MemorySegment) null));
        t("small arg", () -> (long) BOTH.invokeExact(good, small));
        t("small arg before closed", () -> (long) BOTH.invokeExact(small, closed));
        t("closed arg before small", () -> (long) BOTH.invokeExact(closed, small));
        t("NULL arg", () -> (long) BOTH.invokeExact(good, MemorySegment.NULL));
        t("their arg", () -> (long) BOTH.invokeExact(good, theirs));
        for (int size : new int[] {0, 3, 4, 5, 6}) {
            t("seven bytes from " + size, () -> (int) SUM_SEVEN.invokeExact(ARENA.allocate(size, 8)));
        }
        System.out.println("ran " + (ran() - before));
        t("longer arg", () -> (long) BOTH.invokeExact(ARENA.allocate(32, 8), good));
        t("misaligned arg", () -> (long) BOTH.invokeExact(good, ARENA.allocate(16, 8).asSlice(1, 8)));
        t("read-only arg", () -> (long) BOTH.invokeExact(good.asReadOnly(), good));

        // A result in registers is allocated when C has returned.
        before = ran();
        t("given segment", () -> {
            MemorySegment given = ARENA.allocate(32, 8);
            MemorySegment r = (MemorySegment) MAKE_PAIR.invokeExact(giving(given), 3, 4);
            return (r == given) + " " + r.byteSize();
        });
        t("null allocator", () -> (MemorySegment) MAKE_PAIR.invokeExact((SegmentAllocator) null, 3, 4));
        t("allocator gives null", () -> (MemorySegment) MAKE_PAIR.invokeExact(giving(null), 3, 4));
        t("allocator gives odd", () -> ((MemorySegment) MAKE_PAIR.invokeExact(giving(ARENA.allocate(16, 8).asSlice(1, 8)), 3, 4)).byteSize());
        t("allocator gives closed", () -> (MemorySegment) MAKE_PAIR.invokeExact(giving(closed), 3, 4));
        t("allocator gives theirs", () -> (MemorySegment) MAKE_PAIR.invokeExact(giving(theirs), 3, 4));
        t("allocator gives read-only", () -> (MemorySegment) MAKE_PAIR.invokeExact(giving(good.asReadOnly()), 3, 4));
        t("allocator gives NULL", () -> (MemorySegment) MAKE_PAIR.invokeExact(giving(MemorySegment.NULL), 3, 4));
        for (int size : new int[] {3, 4, 5, 6}) {
            MemorySegment into = ARENA.allocate(size, 8);
            t("seven bytes into " + size, () -> (MemorySegment) MAKE_SEVEN.invokeExact(giving(into)));
            System.out.println("  " + bytes(into));
        }
        t("allocator throws", () -> (MemorySegment) MAKE_PAIR.invokeExact((SegmentAllocator) (x, y) -> {
            throw new IllegalStateException("mine");
        }, 3, 4));
        System.out.println("ran " + (ran() - before));
        t("allocator closes arg", () -> {
            Arena mine = Arena.ofConfined();
            MemorySegment arg = mine.allocate(PAIR);
            MemorySegment r = (MemorySegment) SWAP.invokeExact((SegmentAllocator) (size, align) -> {
                mine.close();
                return ARENA.allocate(size, align);
            }, arg);
            return r.byteSize();
        });

        // A result C writes to memory is allocated before anything else is checked.
        before = ran();
        t("big null allocator, null arg", () -> (MemorySegment) NEXT_BIG.invokeExact((SegmentAllocator) null, (MemorySegment) null));
        t("big closed arg", () -> (MemorySegment) NEXT_BIG.invokeExact(logging(), closed(24)));
        t("big null arg", () -> (MemorySegment) NEXT_BIG.invokeExact(logging(), (MemorySegment) null));
        t("big gives null", () -> (MemorySegment) MAKE_BIG.invokeExact(giving(null), 7L));
        t("big gives closed", () -> (MemorySegment) MAKE_BIG.invokeExact(giving(closed(64)), 7L));
        System.out.println("ran " + (ran() - before));
        t("big gives read-only", () -> {
            MemorySegment r = (MemorySegment) MAKE_BIG.invokeExact(giving(ARENA.allocate(64, 8).asReadOnly()), 7L);
            return r.isReadOnly() + " " + r.get(JAVA_LONG, 0);
        });
        t("big allocator closes arg", () -> {
            Arena mine = Arena.ofConfined();
            MemorySegment arg = mine.allocate(BIG);
            return (MemorySegment) NEXT_BIG.invokeExact((SegmentAllocator) (size, align) -> {
                mine.close();
                return ARENA.allocate(size, align);
            }, arg);
        });

        // The segment for errno: that it is there, has room and is aligned comes first of all.
        MemorySegment state = ARENA.allocate(STATE);
        MethodHandle unbound = LINKER.downcallHandle(FunctionDescriptor.of(PAIR, PAIR), ERRNO);
        MethodHandle unboundBig = LINKER.downcallHandle(FunctionDescriptor.of(BIG, BIG), ERRNO);
        MemorySegment swap = LIB.findOrThrow("swap");
        MemorySegment next = LIB.findOrThrow("next_big");
        Arena library = Arena.ofConfined();
        MemorySegment gone = swap.reinterpret(1, library, null);
        library.close();
        MemorySegment tiny = ARENA.allocate(2, 4);
        MemorySegment odd = ARENA.allocate(16, 8).asSlice(1, 4);
        MemorySegment big = ARENA.allocate(BIG);
        before = ran();
        t("null state", () -> (int) FAIL.invokeExact((MemorySegment) null, 1));
        t("NULL state", () -> (int) FAIL.invokeExact(MemorySegment.NULL, 1));
        t("small state", () -> (int) FAIL.invokeExact(tiny, 1));
        t("misaligned state", () -> (int) FAIL.invokeExact(odd, 1));
        t("closed state", () -> (int) FAIL.invokeExact(closed(4), 1));
        t("closed small state", () -> (int) FAIL.invokeExact(closed(2), 1));
        t("their state", () -> (int) FAIL.invokeExact(theirs, 1));
        t("NULL function", () -> (MemorySegment) unbound.invokeExact(MemorySegment.NULL, logging(), state, good));
        t("null function", () -> (MemorySegment) unbound.invokeExact((MemorySegment) null, logging(), state, good));
        t("closed function", () -> (MemorySegment) unbound.invokeExact(gone, logging(), state, good));
        t("closed function, null allocator", () -> (MemorySegment) unbound.invokeExact(gone, (SegmentAllocator) null, state, good));
        t("NULL function, small state", () -> (MemorySegment) unbound.invokeExact(MemorySegment.NULL, logging(), tiny, good));
        t("closed function, null state", () -> (MemorySegment) unbound.invokeExact(gone, logging(), (MemorySegment) null, good));
        t("NULL function, closed state", () -> (MemorySegment) unbound.invokeExact(MemorySegment.NULL, logging(), closed(4), good));
        t("closed state, null arg", () -> (MemorySegment) unbound.invokeExact(swap, logging(), closed(4), (MemorySegment) null));
        t("big NULL function", () -> (MemorySegment) unboundBig.invokeExact(MemorySegment.NULL, logging(), state, big));
        t("big small state", () -> (MemorySegment) unboundBig.invokeExact(next, logging(), tiny, big));
        t("big misaligned state", () -> (MemorySegment) unboundBig.invokeExact(next, logging(), odd, big));
        t("big NULL state", () -> (MemorySegment) unboundBig.invokeExact(next, logging(), MemorySegment.NULL, big));
        t("big their state", () -> (MemorySegment) unboundBig.invokeExact(next, logging(), theirs, big));
        t("big small state, null allocator", () -> (MemorySegment) unboundBig.invokeExact(next, (SegmentAllocator) null, tiny, big));
        System.out.println("ran " + (ran() - before));
        t("unbound", () -> ints((MemorySegment) unbound.invokeExact(swap, (SegmentAllocator) ARENA, state, good)));

        t("wrong type", () -> (int) MAKE_PAIR.invokeExact(1, 2));
        t("wrong type, not a handle's", () -> (String) MAKE_PAIR.invokeExact("x"));
        t("subtype of an allocator", () -> (MemorySegment) MAKE_PAIR.invokeExact(ARENA, 1, 2));
        t("types", () -> MAKE_PAIR.type() + " " + unbound.type() + " " + FAIL);
    }

    public static void main(String[] args) throws Throwable {
        values();
        narrow();
        errno();
        variable();
        layouts();
        options();
        order();
    }
}
