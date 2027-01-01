package brolga.internal.tls;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.NoSuchElementException;
import javax.net.ssl.SSLException;

import static java.lang.foreign.ValueLayout.*;

/** Opaque OpenSSL calls; signatures checked against the 3.0.0 and 4.0.4 manuals. */
// Restricted FFM operations use only documented system symbols and opaque library pointers.
@SuppressWarnings("restricted")
final class OpenSsl {
    private static OpenSsl loaded;
    private static SSLException unavailable;
    /** The checked libraries, set before {@link Calls} binds from them. */
    private static SymbolLookup symbols;

    static synchronized OpenSsl load() throws SSLException {
        if (unavailable != null) {
            throw new SSLException(unavailable.getMessage(), unavailable);
        }
        if (loaded == null) {
            try {
                loaded = open(LibraryChoice.choose());
            } catch (NoSuchElementException missing) {
                unavailable = new SSLException("Cannot choose system libssl/libcrypto", missing);
                throw unavailable;
            } catch (SSLException failed) {
                unavailable = failed;
                throw failed;
            }
        }
        return loaded;
    }

    private OpenSsl() {}

    static OpenSsl open(LibraryChoice choice) throws SSLException {
        Arena libraries = Arena.ofShared();
        boolean kept = false;
        try {
            SymbolLookup crypto = SymbolLookup.libraryLookup(choice.crypto, libraries);
            SymbolLookup ssl = SymbolLookup.libraryLookup(choice.ssl, libraries);
            checkVersion(crypto, choice.major, choice.crypto);
            checkVersion(ssl, choice.major, choice.ssl);
            symbols = ssl.or(crypto);
            Calls.bindAll();
            kept = true;
            return new OpenSsl();
        } catch (IllegalArgumentException | NoSuchElementException | ExceptionInInitializerError missing) {
            String hint = choice.ssl.endsWith(".dylib") ? ". Install openssl@4 with Homebrew and restart" : "";
            throw new SSLException("Cannot use system libssl/libcrypto: " + choice.ssl + " and " + choice.crypto + hint, missing);
        } finally {
            if (!kept) {
                libraries.close();
            }
        }
    }

    private static MethodHandle bind(SymbolLookup lookup, String name, FunctionDescriptor descriptor) {
        return Linker.nativeLinker().downcallHandle(lookup.findOrThrow(name), descriptor);
    }

    /** Every function, bound at once, so that a missing one is found before any is called. */
    private static final class Calls {
        private static MethodHandle bind(String name, FunctionDescriptor descriptor) {
            return OpenSsl.bind(symbols, name, descriptor);
        }

        static void bindAll() {}

        static final MethodHandle X509_verify_cert_error_string = bind("X509_verify_cert_error_string",
                FunctionDescriptor.of(ADDRESS, JAVA_LONG));
        static final MethodHandle SSL_pending = bind("SSL_pending",
                FunctionDescriptor.of(JAVA_INT, ADDRESS));
        static final MethodHandle SSL_SESSION_get_id = bind("SSL_SESSION_get_id",
                FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
        static final MethodHandle SSL_get_session = bind("SSL_get_session",
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        static final MethodHandle SSL_get_version = bind("SSL_get_version",
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        static final MethodHandle SSL_CIPHER_get_name = bind("SSL_CIPHER_get_name",
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        static final MethodHandle SSL_CIPHER_standard_name = bind("SSL_CIPHER_standard_name",
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        static final MethodHandle SSL_get_current_cipher = bind("SSL_get_current_cipher",
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        static final MethodHandle SSL_get0_peer_certificate = bind("SSL_get0_peer_certificate",
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        static final MethodHandle OPENSSL_version_major = bind("OPENSSL_version_major",
                FunctionDescriptor.of(JAVA_INT));
        static final MethodHandle OpenSSL_version = bind("OpenSSL_version",
                FunctionDescriptor.of(ADDRESS, JAVA_INT));
        static final MethodHandle TLS_client_method = bind("TLS_client_method",
                FunctionDescriptor.of(ADDRESS));
        static final MethodHandle TLS_server_method = bind("TLS_server_method",
                FunctionDescriptor.of(ADDRESS));
        static final MethodHandle SSL_accept = bind("SSL_accept",
                FunctionDescriptor.of(JAVA_INT, ADDRESS));
        static final MethodHandle SSL_certs_clear = bind("SSL_certs_clear",
                FunctionDescriptor.ofVoid(ADDRESS));
        static final MethodHandle SSL_CTX_new = bind("SSL_CTX_new",
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        static final MethodHandle SSL_CTX_free = bind("SSL_CTX_free",
                FunctionDescriptor.ofVoid(ADDRESS));
        static final MethodHandle SSL_CTX_set_default_verify_paths = bind("SSL_CTX_set_default_verify_paths",
                FunctionDescriptor.of(JAVA_INT, ADDRESS));
        static final MethodHandle SSL_CTX_set_verify = bind("SSL_CTX_set_verify",
                FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT, ADDRESS));
        static final MethodHandle SSL_CTX_ctrl = bind("SSL_CTX_ctrl",
                FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG, ADDRESS));
        static final MethodHandle SSL_ctrl = bind("SSL_ctrl",
                FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG, ADDRESS));
        static final MethodHandle SSL_CTX_set_options = bind("SSL_CTX_set_options",
                FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_LONG));
        static final MethodHandle SSL_CTX_clear_options = bind("SSL_CTX_clear_options",
                FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_LONG));
        static final MethodHandle SSL_CTX_get_security_level = bind("SSL_CTX_get_security_level",
                FunctionDescriptor.of(JAVA_INT, ADDRESS));
        static final MethodHandle SSL_CTX_set_security_level = bind("SSL_CTX_set_security_level",
                FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT));
        static final MethodHandle SSL_new = bind("SSL_new",
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        static final MethodHandle SSL_free = bind("SSL_free",
                FunctionDescriptor.ofVoid(ADDRESS));
        static final MethodHandle SSL_set_bio = bind("SSL_set_bio",
                FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS));
        static final MethodHandle SSL_get0_param = bind("SSL_get0_param",
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        static final MethodHandle X509_VERIFY_PARAM_set1_host = bind("X509_VERIFY_PARAM_set1_host",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG));
        static final MethodHandle X509_VERIFY_PARAM_set1_ip = bind("X509_VERIFY_PARAM_set1_ip",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG));
        static final MethodHandle X509_VERIFY_PARAM_set_hostflags = bind("X509_VERIFY_PARAM_set_hostflags",
                FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT));
        static final MethodHandle X509_VERIFY_PARAM_clear_flags = bind("X509_VERIFY_PARAM_clear_flags",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG));
        static final MethodHandle BIO_new_bio_pair = bind("BIO_new_bio_pair",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG, ADDRESS, JAVA_LONG));
        static final MethodHandle BIO_free = bind("BIO_free",
                FunctionDescriptor.of(JAVA_INT, ADDRESS));
        static final MethodHandle BIO_read_ex = bind("BIO_read_ex",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS));
        static final MethodHandle BIO_write_ex = bind("BIO_write_ex",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS));
        static final MethodHandle BIO_ctrl_pending = bind("BIO_ctrl_pending",
                FunctionDescriptor.of(JAVA_LONG, ADDRESS));
        static final MethodHandle BIO_ctrl = bind("BIO_ctrl",
                FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG, ADDRESS));
        static final MethodHandle X509_check_host = bind("X509_check_host",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, JAVA_INT, ADDRESS));
        static final MethodHandle X509_check_ip = bind("X509_check_ip",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, JAVA_INT));
        static final MethodHandle SSL_connect = bind("SSL_connect",
                FunctionDescriptor.of(JAVA_INT, ADDRESS));
        static final MethodHandle SSL_get_error = bind("SSL_get_error",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
        static final MethodHandle SSL_write_ex = bind("SSL_write_ex",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS));
        static final MethodHandle SSL_read_ex = bind("SSL_read_ex",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS));
        static final MethodHandle SSL_shutdown = bind("SSL_shutdown",
                FunctionDescriptor.of(JAVA_INT, ADDRESS));
        static final MethodHandle SSL_get_verify_result = bind("SSL_get_verify_result",
                FunctionDescriptor.of(JAVA_LONG, ADDRESS));
        static final MethodHandle ERR_clear_error = bind("ERR_clear_error",
                FunctionDescriptor.ofVoid());
        static final MethodHandle ERR_get_error = bind("ERR_get_error",
                FunctionDescriptor.of(JAVA_LONG));
        static final MethodHandle ERR_peek_error = bind("ERR_peek_error",
                FunctionDescriptor.of(JAVA_LONG));
        static final MethodHandle ERR_peek_last_error = bind("ERR_peek_last_error",
                FunctionDescriptor.of(JAVA_LONG));
        static final MethodHandle ERR_error_string_n = bind("ERR_error_string_n",
                FunctionDescriptor.ofVoid(JAVA_LONG, ADDRESS, JAVA_LONG));
    }

    // invokeExact declares Throwable, and a call to C throws none that is checked.
    private static AssertionError unchecked(Throwable thrown) {
        if (thrown instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (thrown instanceof Error error) {
            throw error;
        }
        throw new AssertionError("a C function cannot throw a checked Java exception", thrown);
    }

    // Only the major version is checked. dlsym(3) on a library also searches its dependencies, so
    // libssl can answer with libcrypto's version, and OpenSSL offers no version call of libssl's own.
    private static void checkVersion(SymbolLookup lookup, int major, String library) throws SSLException {
        MethodHandle version = bind(lookup, "OPENSSL_version_major", FunctionDescriptor.of(JAVA_INT));
        MethodHandle text = bind(lookup, "OpenSSL_version", FunctionDescriptor.of(ADDRESS, JAVA_INT));
        int actual;
        MemorySegment name;
        try {
            actual = (int) version.invokeExact();
            name = (MemorySegment) text.invokeExact(0);
        } catch (Throwable t) {
            throw unchecked(t);
        }
        if (actual != major || name.address() == 0) {
            throw new SSLException("Unsupported " + library + ": expected OpenSSL " + major);
        }
        MemorySegment prefix = name.reinterpret(8);
        for (int i = 0; i < 8; i++) {
            if (prefix.get(JAVA_BYTE, i) != "OpenSSL ".charAt(i)) {
                throw new SSLException("Unsupported " + library + ": expected OpenSSL " + major);
            }
        }
    }

    // SSL_get_peer_certificate(3), OpenSSL 3.0.0 and 4.0.4. Borrowed X509*, never free.
    MemorySegment SSL_get0_peer_certificate(MemorySegment ssl) {
        try { return (MemorySegment) Calls.SSL_get0_peer_certificate.invokeExact(ssl); } catch (Throwable t) { throw unchecked(t); }
    }

    // OpenSSL_version(3), OpenSSL 3.0.0 and 4.0.4.
    int OPENSSL_version_major() {
        try { return (int) Calls.OPENSSL_version_major.invokeExact(); } catch (Throwable t) { throw unchecked(t); }
    }

    MemorySegment OpenSSL_version(int a0) {
        try { return (MemorySegment) Calls.OpenSSL_version.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_CTX_new(3), OpenSSL 3.0.0 and 4.0.4.
    MemorySegment TLS_client_method() {
        try { return (MemorySegment) Calls.TLS_client_method.invokeExact(); } catch (Throwable t) { throw unchecked(t); }
    }

    MemorySegment SSL_CTX_new(MemorySegment a0) {
        try { return (MemorySegment) Calls.SSL_CTX_new.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_CTX_free(3), OpenSSL 3.0.0 and 4.0.4.
    void SSL_CTX_free(MemorySegment a0) {
        try { Calls.SSL_CTX_free.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_CTX_load_verify_locations(3), OpenSSL 3.0.0 and 4.0.4.
    int SSL_CTX_set_default_verify_paths(MemorySegment a0) {
        try { return (int) Calls.SSL_CTX_set_default_verify_paths.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_CTX_set_verify(3), OpenSSL 3.0.0 and 4.0.4.
    void SSL_CTX_set_verify(MemorySegment a0, int a1, MemorySegment a2) {
        try { Calls.SSL_CTX_set_verify.invokeExact(a0, a1, a2); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_CTX_ctrl(3), OpenSSL 3.0.0 and 4.0.4.
    long SSL_CTX_ctrl(MemorySegment a0, int a1, long a2, MemorySegment a3) {
        try { return (long) Calls.SSL_CTX_ctrl.invokeExact(a0, a1, a2, a3); } catch (Throwable t) { throw unchecked(t); }
    }

    long SSL_ctrl(MemorySegment a0, int a1, long a2, MemorySegment a3) {
        try { return (long) Calls.SSL_ctrl.invokeExact(a0, a1, a2, a3); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_CTX_set_options(3), OpenSSL 3.0.0 and 4.0.4.
    long SSL_CTX_set_options(MemorySegment a0, long a1) {
        try { return (long) Calls.SSL_CTX_set_options.invokeExact(a0, a1); } catch (Throwable t) { throw unchecked(t); }
    }

    long SSL_CTX_clear_options(MemorySegment a0, long a1) {
        try { return (long) Calls.SSL_CTX_clear_options.invokeExact(a0, a1); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_CTX_set_security_level(3), OpenSSL 3.0.0 and 4.0.4.
    int SSL_CTX_get_security_level(MemorySegment a0) {
        try { return (int) Calls.SSL_CTX_get_security_level.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    void SSL_CTX_set_security_level(MemorySegment a0, int a1) {
        try { Calls.SSL_CTX_set_security_level.invokeExact(a0, a1); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_new(3), OpenSSL 3.0.0 and 4.0.4.
    MemorySegment SSL_new(MemorySegment a0) {
        try { return (MemorySegment) Calls.SSL_new.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_free(3), OpenSSL 3.0.0 and 4.0.4.
    void SSL_free(MemorySegment a0) {
        try { Calls.SSL_free.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_set_bio(3), OpenSSL 3.0.0 and 4.0.4.
    void SSL_set_bio(MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try { Calls.SSL_set_bio.invokeExact(a0, a1, a2); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_CTX_get0_param(3), OpenSSL 3.0.0 and 4.0.4.
    MemorySegment SSL_get0_param(MemorySegment a0) {
        try { return (MemorySegment) Calls.SSL_get0_param.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // X509_VERIFY_PARAM_set_flags(3), OpenSSL 3.0.0 and 4.0.4.
    int X509_VERIFY_PARAM_set1_host(MemorySegment a0, MemorySegment a1, long a2) {
        try { return (int) Calls.X509_VERIFY_PARAM_set1_host.invokeExact(a0, a1, a2); } catch (Throwable t) { throw unchecked(t); }
    }

    int X509_VERIFY_PARAM_set1_ip(MemorySegment a0, MemorySegment a1, long a2) {
        try { return (int) Calls.X509_VERIFY_PARAM_set1_ip.invokeExact(a0, a1, a2); } catch (Throwable t) { throw unchecked(t); }
    }

    void X509_VERIFY_PARAM_set_hostflags(MemorySegment a0, int a1) {
        try { Calls.X509_VERIFY_PARAM_set_hostflags.invokeExact(a0, a1); } catch (Throwable t) { throw unchecked(t); }
    }

    int X509_VERIFY_PARAM_clear_flags(MemorySegment a0, long a1) {
        try { return (int) Calls.X509_VERIFY_PARAM_clear_flags.invokeExact(a0, a1); } catch (Throwable t) { throw unchecked(t); }
    }

    // BIO_s_bio(3), OpenSSL 3.0.0 and 4.0.4.
    int BIO_new_bio_pair(MemorySegment a0, long a1, MemorySegment a2, long a3) {
        try { return (int) Calls.BIO_new_bio_pair.invokeExact(a0, a1, a2, a3); } catch (Throwable t) { throw unchecked(t); }
    }

    // BIO_new(3), OpenSSL 3.0.0 and 4.0.4.
    int BIO_free(MemorySegment a0) {
        try { return (int) Calls.BIO_free.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // BIO_read(3), OpenSSL 3.0.0 and 4.0.4.
    int BIO_read_ex(MemorySegment a0, MemorySegment a1, long a2, MemorySegment a3) {
        try { return (int) Calls.BIO_read_ex.invokeExact(a0, a1, a2, a3); } catch (Throwable t) { throw unchecked(t); }
    }

    int BIO_write_ex(MemorySegment a0, MemorySegment a1, long a2, MemorySegment a3) {
        try { return (int) Calls.BIO_write_ex.invokeExact(a0, a1, a2, a3); } catch (Throwable t) { throw unchecked(t); }
    }

    // BIO_ctrl(3), OpenSSL 3.0.0 and 4.0.4.
    long BIO_ctrl_pending(MemorySegment a0) {
        try { return (long) Calls.BIO_ctrl_pending.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    long BIO_ctrl(MemorySegment a0, int a1, long a2, MemorySegment a3) {
        try { return (long) Calls.BIO_ctrl.invokeExact(a0, a1, a2, a3); } catch (Throwable t) { throw unchecked(t); }
    }

    // X509_check_host(3), OpenSSL 3.0.0.
    int X509_check_host(MemorySegment a0, MemorySegment a1, long a2, int a3, MemorySegment a4) {
        try { return (int) Calls.X509_check_host.invokeExact(a0, a1, a2, a3, a4); } catch (Throwable t) { throw unchecked(t); }
    }

    int X509_check_ip(MemorySegment a0, MemorySegment a1, long a2, int a3) {
        try { return (int) Calls.X509_check_ip.invokeExact(a0, a1, a2, a3); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_connect(3), OpenSSL 3.0.0 and 4.0.4.
    int SSL_connect(MemorySegment a0) {
        try { return (int) Calls.SSL_connect.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // TLS_server_method(3), OpenSSL 3.0.0 and 4.0.4.
    MemorySegment TLS_server_method() {
        try { return (MemorySegment) Calls.TLS_server_method.invokeExact(); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_accept(3), OpenSSL 3.0.0 and 4.0.4.
    int SSL_accept(MemorySegment a0) {
        try { return (int) Calls.SSL_accept.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_CTX_set_cert_cb(3), OpenSSL 3.0.0 and 4.0.4.
    void SSL_certs_clear(MemorySegment a0) {
        try { Calls.SSL_certs_clear.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_get_error(3), OpenSSL 3.0.0 and 4.0.4.
    int SSL_get_error(MemorySegment a0, int a1) {
        try { return (int) Calls.SSL_get_error.invokeExact(a0, a1); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_write(3), OpenSSL 3.0.0 and 4.0.4.
    int SSL_write_ex(MemorySegment a0, MemorySegment a1, long a2, MemorySegment a3) {
        try { return (int) Calls.SSL_write_ex.invokeExact(a0, a1, a2, a3); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_read(3), OpenSSL 3.0.0 and 4.0.4.
    int SSL_read_ex(MemorySegment a0, MemorySegment a1, long a2, MemorySegment a3) {
        try { return (int) Calls.SSL_read_ex.invokeExact(a0, a1, a2, a3); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_shutdown(3), OpenSSL 3.0.0 and 4.0.4.
    int SSL_shutdown(MemorySegment a0) {
        try { return (int) Calls.SSL_shutdown.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_get_verify_result(3), OpenSSL 3.0.0 and 4.0.4.
    long SSL_get_verify_result(MemorySegment a0) {
        try { return (long) Calls.SSL_get_verify_result.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // ERR_clear_error(3), OpenSSL 3.0.0 and 4.0.4.
    void ERR_clear_error() {
        try { Calls.ERR_clear_error.invokeExact(); } catch (Throwable t) { throw unchecked(t); }
    }

    // ERR_get_error(3), OpenSSL 3.0.0 and 4.0.4.
    long ERR_get_error() {
        try { return (long) Calls.ERR_get_error.invokeExact(); } catch (Throwable t) { throw unchecked(t); }
    }

    long ERR_peek_error() {
        try { return (long) Calls.ERR_peek_error.invokeExact(); } catch (Throwable t) { throw unchecked(t); }
    }

    long ERR_peek_last_error() {
        try { return (long) Calls.ERR_peek_last_error.invokeExact(); } catch (Throwable t) { throw unchecked(t); }
    }

    // ERR_error_string(3), OpenSSL 3.0.0 and 4.0.4.
    void ERR_error_string_n(long a0, MemorySegment a1, long a2) {
        try { Calls.ERR_error_string_n.invokeExact(a0, a1, a2); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_get_current_cipher(3), OpenSSL 3.0.0 and 4.0.4. Returned pointers are borrowed.
    MemorySegment SSL_get_current_cipher(MemorySegment a0) {
        try { return (MemorySegment) Calls.SSL_get_current_cipher.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_CIPHER_get_name(3), OpenSSL 3.0.0 and 4.0.4. Returned pointers are borrowed.
    MemorySegment SSL_CIPHER_standard_name(MemorySegment a0) {
        try { return (MemorySegment) Calls.SSL_CIPHER_standard_name.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_get_version(3), OpenSSL 3.0.0 and 4.0.4. Returned pointers are borrowed.
    MemorySegment SSL_get_version(MemorySegment a0) {
        try { return (MemorySegment) Calls.SSL_get_version.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_get_session(3), OpenSSL 3.0.0 and 4.0.4. Returned pointers are borrowed.
    MemorySegment SSL_get_session(MemorySegment a0) {
        try { return (MemorySegment) Calls.SSL_get_session.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_SESSION_set1_id(3), OpenSSL 3.0.0 and 4.0.4. Returned pointers are borrowed.
    MemorySegment SSL_SESSION_get_id(MemorySegment a0, MemorySegment a1) {
        try { return (MemorySegment) Calls.SSL_SESSION_get_id.invokeExact(a0, a1); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_pending(3), OpenSSL 3.0.0 and 4.0.4. Returned pointers are borrowed.
    int SSL_pending(MemorySegment a0) {
        try { return (int) Calls.SSL_pending.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // X509_STORE_CTX_get_error(3), OpenSSL 3.0.0 and 4.0.4. Returned pointers are borrowed.
    MemorySegment X509_verify_cert_error_string(long a0) {
        try { return (MemorySegment) Calls.X509_verify_cert_error_string.invokeExact(a0); } catch (Throwable t) { throw unchecked(t); }
    }

    // SSL_CIPHER_get_name(3), both versions: a nonstandard cipher has no RFC name.
    String cipherName(MemorySegment cipher) {
        MemorySegment standard = SSL_CIPHER_standard_name(cipher);
        if (standard.address() != 0) {
            return text(standard);
        }
        try {
            return text((MemorySegment) Calls.SSL_CIPHER_get_name.invokeExact(cipher));
        } catch (Throwable t) {
            throw unchecked(t);
        }
    }

    String text(MemorySegment pointer) {
        if (pointer.address() == 0) {
            throw new AssertionError("OpenSSL returns a string for an established session or verification error");
        }
        return pointer.reinterpret(4096).getString(0);
    }
}
