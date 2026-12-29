package brolga.internal.tls;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import javax.net.ssl.SSLException;

import static java.lang.foreign.ValueLayout.*;

/** Distinguishes an absent major from an installed but broken library, through the OS loader. */
// Restricted FFM operations use only documented system symbols and opaque library pointers.
@SuppressWarnings("restricted")
final class LibraryChoice {
    private LibraryChoice() {}

    // dlopen(3): RTLD_NOW, from glibc's public dlfcn constants.
    private static final int RTLD_NOW = 2;
    // asm-generic/errno-base.h
    private static final int ENOENT = 2;

    static int major() throws SSLException {
        SymbolLookup system = Linker.nativeLinker().defaultLookup();
        MethodHandle open = Linker.nativeLinker().downcallHandle(system.findOrThrow("dlopen"),
                FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT));
        MethodHandle error = Linker.nativeLinker().downcallHandle(system.findOrThrow("dlerror"),
                FunctionDescriptor.of(ADDRESS));
        MethodHandle close = Linker.nativeLinker().downcallHandle(system.findOrThrow("dlclose"),
                FunctionDescriptor.of(JAVA_INT, ADDRESS));
        MethodHandle strerror = Linker.nativeLinker().downcallHandle(system.findOrThrow("strerror"),
                FunctionDescriptor.of(ADDRESS, JAVA_INT));
        try (Arena temporary = Arena.ofConfined()) {
            MemorySegment name = temporary.allocateFrom("libssl.so.4");
            MemorySegment ignored = (MemorySegment) error.invokeExact();
            MemorySegment handle = (MemorySegment) open.invokeExact(name, RTLD_NOW);
            if (handle.address() != 0) {
                int result = (int) close.invokeExact(handle);
                if (result != 0) {
                    throw new SSLException("Cannot release loader check for libssl.so.4");
                }
                return 4;
            }
            MemorySegment why = (MemorySegment) error.invokeExact();
            String reason = why.address() == 0 ? "loader gave no reason"
                    : why.reinterpret(4096).getString(0);
            MemorySegment missing = (MemorySegment) strerror.invokeExact(ENOENT);
            String absent = missing.reinterpret(4096).getString(0);
            // A missing dependency names that dependency, not libssl.so.4. Never fall back then.
            if (reason.startsWith("libssl.so.4:") && reason.endsWith(": " + absent)) {
                return 3;
            }
            throw new SSLException("Cannot load libssl.so.4: " + reason);
        } catch (SSLException failed) {
            throw failed;
        } catch (RuntimeException | Error failed) {
            throw failed;
        } catch (Throwable impossible) {
            throw new AssertionError("a C loader call cannot throw a checked Java exception", impossible);
        }
    }
}
