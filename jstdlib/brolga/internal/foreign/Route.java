package brolga.internal.foreign;

import brolga.internal.NativeCalls;
import java.lang.foreign.AddressLayout;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SegmentAllocator;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;

/**
 * What a handle needs for a call that the compiler cannot make from the call site's types: one
 * with a struct or union, with variable arguments, or one that captures {@code errno}. Only a
 * program that makes such a layout or option links it.
 */
public final class Route extends Router {
    /** The most slots a JVM lets a type have, and a call. */
    private static final int MOST_TYPE_SLOTS = 255;
    private static final int MOST_CALL_SLOTS = 254;

    private final Signature signature;
    /** The function, or null when each call passes it as the first argument. */
    private final Region function;
    /** Whether a call passes a segment after the function and the allocator, for the state of C. */
    private final boolean captures;
    /** Whether {@code errno} is written to that segment. */
    private final boolean errno;
    /** The result when it is a struct or union, which a call passes an allocator for. */
    private final Group group;
    /** For a result that C writes to memory, the layout it is allocated with, else null. */
    private final MemoryLayout memoryResult;
    private final long plan;
    private final boolean critical;
    /** Whether C may get an address in the heap, as {@code critical(true)} allows. */
    private final boolean allowHeap;

    private Route(Signature signature, Region function, boolean captures, boolean errno, long plan, boolean critical,
            boolean allowHeap) {
        this.signature = signature;
        this.function = function;
        this.captures = captures;
        this.errno = errno;
        this.plan = plan;
        this.critical = critical;
        this.allowHeap = allowHeap;
        this.group = signature.result() instanceof Group result ? result : null;
        this.memoryResult = NativeCalls.resultInMemory(plan) != 0 ? group.unnamed() : null;
    }

    /**
     * The handle of a routed call. {@code variadic} is the index of the first variable argument,
     * or -1.
     */
    static MethodHandle link(Region function, Signature signature, int variadic, boolean captures, boolean errno) {
        return link(function, signature, variadic, captures, errno, false, false);
    }

    static MethodHandle link(Region function, Signature signature, int variadic, boolean captures, boolean errno,
            boolean critical, boolean allowHeap) {
        MethodType type = unboundType(signature, captures);
        if (function != null) {
            type = type.dropParameterTypes(0, 1);
        }
        Encoding shape = new Encoding();
        shape.add(variadic);
        shape.add(captures ? 1 : 0);
        shape.value((Shape) signature.result());
        int arity = signature.arity();
        shape.add(arity);
        for (int i = 0; i < arity; i++) {
            shape.value((Shape) signature.argument(i));
        }
        long plan = NativeCalls.plan(shape.toArray());
        long slots = NativeCalls.planSlots(plan);
        if (allowHeap) {
            // Native addresses use one more linkage slot when heap access is allowed.
            slots += captures ? 1 : 0;
            slots += NativeCalls.resultInMemory(plan) == 2 ? 1 : 0;
            for (int i = 0; i < arity; i++) {
                if (signature.argument(i) instanceof AddressLayout) {
                    slots++;
                }
            }
        }
        if (slots > MOST_CALL_SLOTS) {
            throw new IllegalArgumentException("bad parameter count " + Math.max(slots, MOST_TYPE_SLOTS + 1));
        }
        // A JVM links an empty struct as a result and fails on one as an argument.
        for (int i = 0; i < arity; i++) {
            if (signature.argument(i).byteSize() == 0) {
                throw new IllegalArgumentException("Stack must be empty after recipe");
            }
        }
        Route route = new Route(signature, function, captures, errno, plan, critical, allowHeap);
        return MethodHandle.__jrtRouted(type, route);
    }

    private static MethodType unboundType(Signature signature, boolean captures) {
        MethodType plain = signature.toMethodType();
        int leading = 1 + (signature.result() instanceof Group ? 1 : 0) + (captures ? 1 : 0);
        Class<?>[] parameters = new Class<?>[leading + plain.parameterCount()];
        int at = 0;
        parameters[at++] = MemorySegment.class;
        if (signature.result() instanceof Group) {
            parameters[at++] = SegmentAllocator.class;
        }
        if (captures) {
            parameters[at++] = MemorySegment.class;
        }
        for (int i = 0; i < plain.parameterCount(); i++) {
            parameters[at + i] = plain.parameterType(i);
        }
        return MethodType.methodType(plain.returnType(), parameters);
    }

    /** What C gets for a segment it is to read or write. */
    private long address(Region segment) {
        return allowHeap ? segment.reachable() : segment.argument();
    }

    @Override
    public Router bind(MemorySegment address) {
        if (function != null) {
            return super.bind(address);
        }
        return new Bound(this, address);
    }

    private static final class Bound extends Router {
        private final Route route;
        private final MemorySegment address;

        Bound(Route route, MemorySegment address) {
            this.route = route;
            this.address = address;
        }

        @Override
        public CallFrame frame() {
            CallFrame frame = route.frame();
            frame.putSegment(address);
            return frame;
        }
    }

    @Override
    public CallFrame frame() {
        return new Frame(this, (function == null ? 1 : 0) + (group != null ? 1 : 0) + (captures ? 1 : 0)
                + signature.arity());
    }

    /**
     * The encoding of a signature that the runtime reads: a value is 0 for none, 1 or 2 and a
     * size for an integer or a floating-point number, or 3, a size, a number of members and for
     * each its offset, whether it is floating-point, and its size. An integer of size 0
     * after them stands for arrays without elements.
     */
    private static final class Encoding {
        private int[] ints = new int[32];
        private int count;

        void add(int value) {
            if (count == ints.length) {
                int[] grown = new int[2 * count];
                System.arraycopy(ints, 0, grown, 0, count);
                ints = grown;
            }
            ints[count++] = value;
        }

        void value(Shape layout) {
            if (layout == null) {
                add(0);
            } else if (layout instanceof Scalar value) {
                add(value.floating() ? 2 : 1);
                add((int) value.size);
            } else {
                add(3);
                add((int) Math.min(layout.size, Integer.MAX_VALUE));
                Members members = new Members();
                // No convention looks into anything larger.
                if (layout.size <= Members.LARGEST) {
                    layout.addMembers(0, members);
                }
                add(members.count + (members.emptyArray ? 1 : 0));
                for (int i = 0; i < 3 * members.count; i++) {
                    add(members.triples[i]);
                }
                if (members.emptyArray) {
                    add(0);
                    add(0);
                    add(0);
                }
            }
        }

        int[] toArray() {
            int[] all = new int[count];
            System.arraycopy(ints, 0, all, 0, count);
            return all;
        }
    }

    private static final class Frame extends CallFrame {
        private final Route route;
        /** The segments and the allocator, and the bits of the numbers, each by its position. */
        private final Object[] given;
        private final long[] bits;
        private int count;
        private long block;
        private SegmentAllocator allocator;
        /** The segment C writes its result to, when it writes one to memory. */
        private Region written;
        private MemorySegment called;
        private int firstArgument;

        private void releaseScopes() {
            if (route.critical) {
                NativeCalls.critical(0);
            }
            Region.release(called);
            if (written != null) {
                Region.release(written);
            }
            if (route.captures) {
                Region.release((MemorySegment) given[firstArgument - 1]);
            }
            for (int i = 0; i < route.signature.arity(); i++) {
                if (route.signature.argument(i) instanceof AddressLayout) {
                    Region.release((MemorySegment) given[firstArgument + i]);
                }
            }
        }

        Frame(Route route, int positions) {
            this.route = route;
            this.given = new Object[positions];
            this.bits = new long[positions];
        }

        @Override
        public void putByte(byte x) {
            bits[count++] = x;
        }

        @Override
        public void putChar(char x) {
            bits[count++] = x;
        }

        @Override
        public void putShort(short x) {
            bits[count++] = x;
        }

        @Override
        public void putInt(int x) {
            bits[count++] = x;
        }

        @Override
        public void putLong(long x) {
            bits[count++] = x;
        }

        @Override
        public void putFloat(float x) {
            bits[count++] = Float.floatToRawIntBits(x);
        }

        @Override
        public void putDouble(double x) {
            bits[count++] = Double.doubleToRawLongBits(x);
        }

        @Override
        public void putSegment(MemorySegment x) {
            given[count++] = x;
        }

        @Override
        public void putAllocator(SegmentAllocator x) {
            given[count++] = x;
        }

        /**
         * Checks in the order a JVM does. First the segment for the state of C: that there is one,
         * that it has room and is aligned. A result that C writes to memory is allocated next.
         * Then come the function, the thread and lifetime of that segment, and the arguments from
         * left to right.
         */
        @Override
        public long prepare() {
            int at = 0;
            MemorySegment passed = null;
            if (route.function == null) {
                passed = (MemorySegment) given[at++];
            }
            if (route.group != null) {
                allocator = (SegmentAllocator) given[at++];
            }
            Region state = null;
            if (route.captures) {
                state = (Region) given[at++];
                if (state.isNull()) {
                    throw new IllegalArgumentException("Capture segment is NULL: " + state);
                }
                state.checkState();
            }
            if (route.memoryResult != null) {
                written = (Region) allocator.allocate(route.memoryResult);
                // The segment has to hold the whole result, because C writes all of it.
                route.address(written);
                written.checkRoom(route.group.size);
            }
            long function;
            if (passed == null) {
                function = route.function.argument();
            } else if (((Region) passed).isNull()) {
                throw NativeLinker.nullSymbol(passed);
            } else {
                function = ((Region) passed).argument();
            }
            long capture = 0;
            if (route.captures) {
                // A JVM names only the bytes of the state when it refuses a heap segment.
                long usable = route.address(
                        route.allowHeap || state.isNative() ? state : (Region) state.asSlice(0, 4));
                if (route.errno) {
                    capture = usable;
                }
            }
            firstArgument = at;
            long[] values = new long[route.signature.arity()];
            for (int i = 0; i < values.length; i++) {
                MemoryLayout layout = route.signature.argument(i);
                if (layout instanceof Group struct) {
                    values[i] = ((Region) given[at + i]).structArgument(struct.size);
                } else if (layout instanceof AddressLayout) {
                    values[i] = route.address((Region) given[at + i]);
                } else {
                    values[i] = bits[at + i];
                }
            }
            long result = written == null ? 0 : route.address(written);
            block = NativeCalls.prepare(route.plan, values, function, capture, result);
            if (block == 0) {
                throw new OutOfMemoryError("Unable to allocate a native call frame");
            }
            called = route.function == null ? passed : route.function;
            Region.acquire(called);
            if (written != null) {
                Region.acquire(written);
            }
            if (route.captures) {
                Region.acquire(state);
            }
            for (int i = 0; i < route.signature.arity(); i++) {
                if (route.signature.argument(i) instanceof AddressLayout) {
                    Region.acquire((MemorySegment) given[firstArgument + i]);
                }
            }
            if (route.critical) {
                NativeCalls.critical(1);
            }
            return block;
        }

        @Override
        public long entry() {
            return NativeCalls.entry();
        }

        @Override
        public void end() {
            releaseScopes();
            NativeCalls.release(block);
        }

        private long scalar(int vector) {
            long result = NativeCalls.result(block, vector);
            releaseScopes();
            NativeCalls.release(block);
            return result;
        }

        @Override
        public boolean booleanResult() {
            return (scalar(0) & 0xff) != 0;
        }

        @Override
        public byte byteResult() {
            return (byte) scalar(0);
        }

        @Override
        public char charResult() {
            return (char) scalar(0);
        }

        @Override
        public short shortResult() {
            return (short) scalar(0);
        }

        @Override
        public int intResult() {
            return (int) scalar(0);
        }

        @Override
        public long longResult() {
            return scalar(0);
        }

        @Override
        public float floatResult() {
            return Float.intBitsToFloat((int) scalar(1));
        }

        @Override
        public double doubleResult() {
            return Double.longBitsToDouble(scalar(1));
        }

        @Override
        public MemorySegment segmentResult() {
            if (route.group == null) {
                AddressLayout returned = (AddressLayout) route.signature.result();
                return Region.returned(returned, scalar(0));
            }
            releaseScopes();
            if (written != null) {
                NativeCalls.release(block);
                return written;
            }
            try {
                // A struct that came back in registers is copied once C has returned.
                MemorySegment to = allocator.allocate(route.group.size, route.group.alignment);
                ((Region) to).storeResult(route.plan, block, route.group.size);
                return to;
            } finally {
                NativeCalls.release(block);
            }
        }
    }
}
