package brolga.internal.tls;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import javax.net.ssl.SSLException;

import static java.lang.foreign.ValueLayout.*;

/** Distinguishes an absent major from an installed but broken library, through the OS loader. */
// Restricted FFM operations use only documented system symbols and opaque library pointers.
@SuppressWarnings("restricted")
final class LibraryChoice {
    final int major;
    final String crypto;
    final String ssl;

    private LibraryChoice(int major, String crypto, String ssl) {
        this.major = major;
        this.crypto = crypto;
        this.ssl = ssl;
    }

    static LibraryChoice choose() throws SSLException {
        SymbolLookup system = Linker.nativeLinker().defaultLookup();
        // Use the platform's naming rule, independent of the writable os.name property.
        if (System.mapLibraryName("ssl").equals("libssl.dylib")) {
            return homebrew("/opt/homebrew/opt", call(system, "geteuid"), call(system, "issetugid"));
        }
        int major = linuxMajor(system);
        return new LibraryChoice(major, "libcrypto.so." + major, "libssl.so." + major);
    }

    // Darwin unistd.h: uid_t is 32 bits, issetugid returns int.
    private static int call(SymbolLookup system, String name) {
        MethodHandle function = Linker.nativeLinker().downcallHandle(system.findOrThrow(name),
                FunctionDescriptor.of(JAVA_INT));
        try {
            return (int) function.invokeExact();
        } catch (RuntimeException | Error error) {
            throw error;
        } catch (Throwable impossible) {
            throw new AssertionError(impossible);
        }
    }

    static LibraryChoice homebrew(String opt, int euid, int tainted) throws SSLException {
        if (euid == 0 || tainted != 0) {
            throw new SSLException("Refusing Homebrew OpenSSL with raised privileges");
        }
        // Only a missing formula permits 3. A broken symlink, inaccessible directory,
        // missing member of the pair or failed load of 4 must never select an older ABI.
        int major = Files.notExists(Path.of(opt + "/openssl@4"), LinkOption.NOFOLLOW_LINKS) ? 3 : 4;
        String lib = opt + "/openssl@" + major + "/lib/";
        return new LibraryChoice(major, lib + "libcrypto." + major + ".dylib",
                lib + "libssl." + major + ".dylib");
    }

    // dlopen(3): RTLD_NOW, from glibc's public dlfcn constants.
    private static final int RTLD_NOW = 2;
    // asm-generic/errno-base.h
    private static final int ENOENT = 2;

    private static int linuxMajor(SymbolLookup system) throws SSLException {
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
