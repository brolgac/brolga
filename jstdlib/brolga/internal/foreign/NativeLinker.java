package brolga.internal.foreign;

import brolga.internal.NativeLibraries;
import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.GroupLayout;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** The linker of the platform's C calling convention. */
public final class NativeLinker implements Linker {
    public static final NativeLinker INSTANCE = new NativeLinker();

    /** The most argument slots a handle may pass to C, a long or double taking two. */
    private static final int MOST_SLOTS = 252;
    /** The most slots a method type may have. */
    private static final int MOST_TYPE_SLOTS = 255;

    private NativeLinker() {
    }

    @Override
    public MethodHandle downcallHandle(MemorySegment address, FunctionDescriptor function, Linker.Option... options) {
        Objects.requireNonNull(address);
        Signature signature = (Signature) Objects.requireNonNull(function);
        Region region = (Region) address;
        if (region.address() == 0) {
            throw nullSymbol(region);
        }
        return handle(region, signature, options);
    }

    /**
     * A stub in {@code arena} that C calls to run {@code target}. ForeignUpcallChecks holds the
     * order of the checks: null arguments, layouts, declared exceptions, options, type, arena.
     */
    @Override
    public MemorySegment upcallStub(MethodHandle target, FunctionDescriptor function, Arena arena,
            Linker.Option... options) {
        Objects.requireNonNull(target);
        Signature signature = (Signature) Objects.requireNonNull(function);
        Objects.requireNonNull(arena);
        boolean passable = true;
        MemoryLayout result = signature.result();
        if (result != null) {
            passable = check(result) == null;
        }
        for (int i = 0; i < signature.arity(); i++) {
            MemoryLayout argument = signature.argument(i);
            passable &= check(argument) == null;
        }
        if (target instanceof DeclaresExceptions declaring) {
            throw new IllegalArgumentException(
                    "Target handle may throw exceptions: " + declaring.__jrtExceptions());
        }
        Objects.requireNonNull(options);
        for (Linker.Option option : options) {
            Objects.requireNonNull(option);
            throw new IllegalArgumentException("Not supported for upcall: " + option);
        }
        MethodType type = signature.toMethodType();
        if (!type.equals(target.type())) {
            throw new IllegalArgumentException("Wrong method handle type: " + target.type());
        }
        if (!passable) {
            throw new UnsupportedOperationException(
                    "brolgac does not pass structs or unions to a callback yet (#379): " + signature);
        }
        if (!(target instanceof Upcallable upcallable)) {
            throw new UnsupportedOperationException(
                    "brolgac makes callbacks only of handles of Java methods, not of C functions");
        }
        Lifetime lifetime = (Lifetime) arena.scope();
        lifetime.checkOpen();
        long address = Upcalls.open(upcallable, signature);
        if (address == 0) {
            throw new OutOfMemoryError("Unable to make a callback stub");
        }
        lifetime.onClose(() -> Upcalls.close(address));
        return new Region(address, 0, lifetime, false);
    }

    public static MethodHandle unbound(FunctionDescriptor function, Linker.Option[] options) {
        return handle(null, (Signature) Objects.requireNonNull(function), options);
    }

    public static IllegalArgumentException nullSymbol(MemorySegment function) {
        throw new IllegalArgumentException("Symbol is NULL: " + function);
    }

    /**
     * A handle that calls {@code function}, or the function each call passes when that is null.
     * The faults are reported in the order a JVM finds them: a null array of options, a layout
     * with no C type, each option in turn, a variable argument that C would promote, and too many
     * arguments.
     */
    private static MethodHandle handle(Region function, Signature signature, Linker.Option[] options) {
        Objects.requireNonNull(options);
        MemoryLayout result = signature.result();
        Group group = result == null ? null : check(result);
        for (int i = 0; i < signature.arity(); i++) {
            Group argument = check(signature.argument(i));
            if (argument != null) {
                group = argument;
            }
        }
        LinkOption[] chosen = new LinkOption[LinkOption.KINDS];
        for (Linker.Option option : options) {
            LinkOption given = (LinkOption) Objects.requireNonNull(option);
            int kind = given.kind();
            if (chosen[kind] != null) {
                throw new IllegalArgumentException("Duplicate option: " + given);
            }
            given.check(signature);
            chosen[kind] = given;
        }
        // Virtual, so that only a program that asks for variable arguments links their check.
        LinkOption variadic = chosen[LinkOption.VARIADIC];
        int first = variadic == null ? -1 : variadic.firstVariable(signature);
        MethodType type = signature.toMethodType();
        int slots = type.parameterCount();
        for (int i = 0; i < type.parameterCount(); i++) {
            if (type.parameterType(i) == long.class || type.parameterType(i) == double.class) {
                slots++;
            }
        }
        if (slots > MOST_TYPE_SLOTS) {
            throw new IllegalArgumentException("bad parameter count " + slots);
        }
        LinkOption.Capture capture = (LinkOption.Capture) chosen[LinkOption.CAPTURE];
        boolean captures = capture != null;
        boolean errno = captures && capture.errno;
        if (chosen[LinkOption.CRITICAL] != null) {
            return chosen[LinkOption.CRITICAL].link(function, signature, first, captures, errno);
        }
        if (group != null) {
            return group.link(function, signature, first, captures, errno);
        }
        LinkOption router = variadic != null ? variadic : capture;
        if (router != null) {
            return router.link(function, signature, first, captures, errno);
        }
        if (slots == MOST_TYPE_SLOTS) {
            throw new IllegalArgumentException("bad parameter count " + (MOST_TYPE_SLOTS + 1));
        }
        for (int i = 0; i < signature.arity(); i++) {
            if (signature.argument(i) instanceof AddressLayout) {
                slots++;
            }
        }
        if (slots > MOST_SLOTS) {
            throw new IllegalArgumentException("bad parameter count " + Math.max(slots + 2, MOST_TYPE_SLOTS + 1));
        }
        if (function == null) {
            Class<?>[] parameters = new Class<?>[type.parameterCount() + 1];
            parameters[0] = MemorySegment.class;
            for (int i = 1; i < parameters.length; i++) {
                parameters[i] = type.parameterType(i - 1);
            }
            type = MethodType.methodType(type.returnType(), parameters);
        }
        AddressLayout returned = result instanceof AddressLayout address ? address : null;
        return MethodHandle.__jrtDowncall(type, function, returned);
    }

    /**
     * Throws unless C can take or return a value of {@code layout}. Returns it if it is a struct
     * or union.
     */
    private static Group check(MemoryLayout layout) {
        if (layout instanceof Group group) {
            group.checkLinkable();
            return group;
        }
        if (layout instanceof Scalar value) {
            value.checkLinkable();
            return null;
        }
        throw new IllegalArgumentException("Unsupported layout: " + layout);
    }

    @Override
    public SymbolLookup defaultLookup() {
        return name -> {
            long address = NativeLibraries.standardSymbol(name);
            return address == 0
                    ? Optional.empty()
                    : Optional.of(new Region(address, 0, Lifetime.GLOBAL, false));
        };
    }

    /** The C types of the platform the program is built for. */
    @Override
    public Map<String, MemoryLayout> canonicalLayouts() {
        // tests/probes/CanonicalLayoutsProbe.java: every call on a JVM returns the same map.
        return CanonicalLayouts.BY_NAME;
    }

    /** 1 in a program built for Windows, whose C types have other widths, else 0. */
    private static native int onWindows();

    /** Apart from the linker, so that only a program that asks for the map links and builds it. */
    private static final class CanonicalLayouts {
        /*
         * CanonicalLayoutsProbe finds that a JVM's map refuses every change, even one with nothing
         * to do, and a null key in a lookup, and that its order differs between runs. Map.ofEntries
         * documents such a map, and Map.of stops at ten pairs.
         *
         * The names are grouped by who decides the width, and sorted within a group. An unsigned
         * type takes the layout of the signed type as wide (Linker's documentation).
         */
        static final Map<String, MemoryLayout> BY_NAME = Map.ofEntries(
                // The platform's ABI decides these: check each of them for a new platform.
                Map.entry("bool", ValueLayout.JAVA_BOOLEAN),
                Map.entry("char", ValueLayout.JAVA_BYTE), // unsigned on Linux aarch64
                Map.entry("double", ValueLayout.JAVA_DOUBLE),
                Map.entry("float", ValueLayout.JAVA_FLOAT),
                Map.entry("int", ValueLayout.JAVA_INT),
                // 64 bits on Linux and macOS (LP64), and 32 on Windows (LLP64).
                Map.entry("long", onWindows() == 0 ? ValueLayout.JAVA_LONG : ValueLayout.JAVA_INT),
                Map.entry("long long", ValueLayout.JAVA_LONG),
                Map.entry("short", ValueLayout.JAVA_SHORT),
                Map.entry("size_t", ValueLayout.JAVA_LONG), // as wide as a pointer
                Map.entry("void*", ValueLayout.ADDRESS),
                // 32 bits, unsigned on Linux aarch64; a UTF-16 unit on Windows.
                Map.entry("wchar_t", onWindows() == 0 ? ValueLayout.JAVA_INT : ValueLayout.JAVA_CHAR),
                // <stdint.h>: the name says the width.
                Map.entry("int16_t", ValueLayout.JAVA_SHORT),
                Map.entry("int32_t", ValueLayout.JAVA_INT),
                Map.entry("int64_t", ValueLayout.JAVA_LONG),
                Map.entry("int8_t", ValueLayout.JAVA_BYTE),
                // <jni.h>: the JNI specification gives each the width of a Java type, everywhere.
                Map.entry("jboolean", ValueLayout.JAVA_BOOLEAN),
                Map.entry("jbyte", ValueLayout.JAVA_BYTE),
                Map.entry("jchar", ValueLayout.JAVA_CHAR),
                Map.entry("jdouble", ValueLayout.JAVA_DOUBLE),
                Map.entry("jfloat", ValueLayout.JAVA_FLOAT),
                Map.entry("jint", ValueLayout.JAVA_INT),
                Map.entry("jlong", ValueLayout.JAVA_LONG),
                Map.entry("jshort", ValueLayout.JAVA_SHORT));
    }
}
