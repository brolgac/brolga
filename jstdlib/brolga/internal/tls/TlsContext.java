package brolga.internal.tls;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import javax.net.ssl.SSLException;

import static brolga.internal.tls.TlsConstants.*;

/**
 * The default factory is configured once, before SSL_new uses it; then it is immutable. Settings
 * are read then, so a later change has no effect, also after a refusal (fixture `TlsSettings`).
 */
final class TlsContext {
    private static MemorySegment context;
    private static SSLException failure;

    private TlsContext() {}

    static synchronized MemorySegment get(OpenSsl api) throws SSLException {
        if (failure != null) {
            throw new SSLException(failure.getMessage(), failure);
        }
        if (context != null) {
            return context;
        }
        TlsSettings.Versions versions;
        try {
            versions = TlsSettings.read(System::getProperty, TlsSettings::security);
        } catch (SSLException refused) {
            failure = refused;
            throw refused;
        }
        api.ERR_clear_error();
        MemorySegment made = api.SSL_CTX_new(api.TLS_client_method());
        boolean kept = false;
        try {
            check(api, made.address() != 0, "creating the default context");
            check(api, api.SSL_CTX_set_default_verify_paths(made) == 1, "loading default trusted roots");
            api.SSL_CTX_ctrl(made, SET_MODE, AUTO_RETRY, MemorySegment.NULL);
            api.SSL_CTX_set_verify(made, VERIFY_PEER, MemorySegment.NULL);
            long min = api.SSL_CTX_ctrl(made, GET_MIN_VERSION, 0, MemorySegment.NULL);
            long max = api.SSL_CTX_ctrl(made, GET_MAX_VERSION, 0, MemorySegment.NULL);
            check(api, api.SSL_CTX_ctrl(made, SET_MIN_VERSION, Math.max(min, versions.oldest()),
                    MemorySegment.NULL) == 1,
                    "setting the minimum protocol");
            check(api, api.SSL_CTX_ctrl(made, SET_MAX_VERSION, max == 0 ? versions.newest() : Math.min(max, versions.newest()),
                    MemorySegment.NULL) == 1, "setting the maximum protocol");
            api.SSL_CTX_set_security_level(made, Math.max(2, api.SSL_CTX_get_security_level(made)));
            api.SSL_CTX_clear_options(made, IGNORE_UNEXPECTED_EOF | LEGACY_SERVER_CONNECT
                    | UNSAFE_RENEGOTIATION | ENABLE_KTLS);
            api.SSL_CTX_set_options(made, NO_RENEGOTIATION | NO_COMPRESSION);
            context = made;
            kept = true;
            return made;
        } catch (SSLException failed) {
            failure = failed;
            throw failed;
        } finally {
            if (!kept && made.address() != 0) {
                api.SSL_CTX_free(made);
            }
        }
    }

    private static void check(OpenSsl api, boolean valid, String step) throws SSLException {
        if (!valid) {
            String reason = "";
            try (Arena temporary = Arena.ofConfined()) {
                var text = temporary.allocate(512);
                long code = api.ERR_get_error();
                if (code != 0) {
                    api.ERR_error_string_n(code, text, text.byteSize());
                    reason = ": " + text.getString(0);
                    while (api.ERR_get_error() != 0) {
                        // No error belonging to context initialization stays on the OS thread.
                    }
                }
            }
            throw new SSLException("OpenSSL: " + step + reason);
        }
    }
}
