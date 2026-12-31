package brolga.internal.tls;

import java.nio.file.Files;
import java.nio.file.Path;
import javax.net.ssl.SSLException;

/** The caller supplies an empty temporary directory in place of Homebrew's opt. */
public final class Homebrew {
    private static void refused(String opt, boolean privileged, String... expected) throws Exception {
        try {
            OpenSsl.open(LibraryChoice.homebrew(opt, privileged));
            throw new AssertionError("accepted " + expected[0]);
        } catch (SSLException failure) {
            for (String part : expected) {
                if (!failure.getMessage().contains(part)) {
                    throw new AssertionError("expected " + part, failure);
                }
            }
        }
    }

    private static void expectPair(String opt, int major) throws Exception {
        LibraryChoice pair = LibraryChoice.homebrew(opt, false);
        String lib = opt + "/openssl@" + major + "/lib/";
        if (pair.major != major || !pair.ssl.equals(lib + "libssl." + major + ".dylib")
                || !pair.crypto.equals(lib + "libcrypto." + major + ".dylib")) {
            throw new AssertionError("expected the OpenSSL " + major + " pair");
        }
    }

    public static void main(String[] args) throws Exception {
        String opt = args[0];
        refused(opt, true, "raised privileges");
        expectPair(opt, 3);
        refused(opt, false, opt + "/openssl@3/lib/libcrypto.3.dylib", "openssl@4");

        Path four = Path.of(opt, "openssl@4");
        Path target = Path.of(opt, "cellar");
        Files.createSymbolicLink(four, target);
        expectPair(opt, 4);
        String ssl = four + "/lib/libssl.4.dylib";
        refused(opt, false, ssl);
        Files.createDirectories(target.resolve("lib"));
        Files.writeString(target.resolve("lib/libcrypto.4.dylib"), "broken");
        refused(opt, false, four + "/lib/libcrypto.4.dylib");
    }
}
