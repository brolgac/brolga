package brolga.internal.tls;

import java.nio.file.Files;
import java.nio.file.Path;
import javax.net.ssl.SSLException;

/** The caller supplies an empty temporary directory in place of Homebrew's opt. */
public final class Homebrew {
    private static void refused(String opt, int uid, int tainted, String expected) throws Exception {
        try {
            OpenSsl.open(LibraryChoice.homebrew(opt, uid, tainted));
            throw new AssertionError("accepted " + expected);
        } catch (SSLException failure) {
            if (!failure.getMessage().contains(expected)) {
                throw new AssertionError("expected " + expected, failure);
            }
        }
    }

    private static void expectPair(String opt, int major) throws Exception {
        LibraryChoice pair = LibraryChoice.homebrew(opt, 501, 0);
        String lib = opt + "/openssl@" + major + "/lib/";
        if (pair.major != major || !pair.ssl.equals(lib + "libssl." + major + ".dylib")
                || !pair.crypto.equals(lib + "libcrypto." + major + ".dylib")) {
            throw new AssertionError("expected the OpenSSL " + major + " pair");
        }
    }

    public static void main(String[] args) throws Exception {
        String opt = args[0];
        refused(opt, 0, 0, "raised privileges");
        refused(opt, 501, 1, "raised privileges");
        expectPair(opt, 3);
        refused(opt, 501, 0, opt + "/openssl@3/lib/libcrypto.3.dylib");

        Path four = Path.of(opt, "openssl@4");
        Path target = Path.of(opt, "cellar");
        Files.createSymbolicLink(four, target);
        expectPair(opt, 4);
        String ssl = four + "/lib/libssl.4.dylib";
        refused(opt, 501, 0, ssl);
        Files.createDirectories(target.resolve("lib"));
        Files.writeString(target.resolve("lib/libcrypto.4.dylib"), "broken");
        refused(opt, 501, 0, four + "/lib/libcrypto.4.dylib");
    }
}
