import java.io.IOException;
import java.net.Socket;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocketFactory;

/** Loader failures belong to OpenSSL; the JVM has its own TLS and reaches the refused port. */
public class TlsLoader {
    /** The library is tried once; a later attempt gets an exception of its own. */
    static void again(IOException first) throws Exception {
        try (Socket socket = SSLSocketFactory.getDefault().createSocket("localhost", 0)) {
            throw new AssertionError("the test port must not have a listener");
        } catch (SSLException second) {
            if (second == first || second.getCause() != first) {
                throw new AssertionError("a new exception with the first as its cause", second);
            }
            second.addSuppressed(first);
        }
    }

    /** A library that was refused is not left in the process. */
    static void released(String folder) throws IOException {
        try (var maps = new java.io.FileInputStream("/proc/self/maps")) {
            String mapped = new String(maps.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            if (mapped.contains(folder + "/")) {
                throw new AssertionError("still loaded from " + folder);
            }
        }
    }

    /** Opens files until the process may open no more, with a low limit so that few are needed. */
    static java.util.List<java.io.FileInputStream> everyDescriptor() throws Throwable {
        var linker = java.lang.foreign.Linker.nativeLinker();
        var set = linker.downcallHandle(linker.defaultLookup().findOrThrow("setrlimit"),
                java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT,
                        java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.ADDRESS));
        try (var arena = java.lang.foreign.Arena.ofConfined()) {
            // RLIMIT_NOFILE, from asm-generic/resource.h.
            var limit = arena.allocateFrom(java.lang.foreign.ValueLayout.JAVA_LONG, 64L, 64L);
            if ((int) set.invokeExact(7, limit) != 0) {
                throw new AssertionError("setrlimit");
            }
        }
        var held = new java.util.ArrayList<java.io.FileInputStream>();
        try {
            while (true) {
                held.add(new java.io.FileInputStream("/dev/null"));
            }
        } catch (IOException full) {
            return held;
        }
    }

    public static void main(String[] args) throws Throwable {
        boolean compiled = System.getProperty("java.vm.name").equals("brolgac");
        // A third argument: the libraries are asked for while no file can be opened.
        var held = compiled && args.length > 2 ? everyDescriptor() : null;
        try (Socket socket = SSLSocketFactory.getDefault().createSocket("localhost", 0)) {
            throw new AssertionError("the test port must not have a listener");
        } catch (IOException failure) {
            if (compiled && (!(failure instanceof SSLException)
                    || !(failure.getMessage().contains("libssl") || failure.getMessage().contains("libcrypto")))) {
                throw new AssertionError("the exception must name the unusable TLS library", failure);
            }
            if (held != null) {
                for (var file : held) file.close();
                if (!failure.getMessage().contains("Too many open files")) {
                    throw new AssertionError("expected the loader's reason", failure);
                }
            }
            if (compiled && failure.getMessage().contains("Homebrew")) {
                throw new AssertionError("Homebrew advice on Linux", failure);
            }
            if (compiled) again(failure);
            if (compiled && args.length > 0) {
                if (!failure.getMessage().contains(args[0])) {
                    throw new AssertionError("expected " + args[0], failure);
                }
                if (args.length > 1) released(args[1]);
            }
            System.out.println("checked library failure");
        }
    }
}
