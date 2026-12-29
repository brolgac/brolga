package brolga.internal.tls;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/** Owns allocations independently of the record engine registered for phantom cleanup. */
final class TlsResources {
    final OpenSsl api;
    final Arena arena;
    MemorySegment ssl = MemorySegment.NULL;
    MemorySegment network = MemorySegment.NULL;
    AutoCloseable socket;
    private boolean closed;

    TlsResources(OpenSsl api, Arena arena) {
        this.api = api;
        this.arena = arena;
    }

    synchronized void release() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            if (ssl.address() != 0) {
                api.SSL_free(ssl);
            }
            if (network.address() != 0) {
                api.BIO_free(network);
            }
        } finally {
            arena.close();
        }
    }

    void abandoned() {
        release();
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // The native close has already invalidated the handle and canceled its waits.
            } catch (RuntimeException | Error failed) {
                throw failed;
            } catch (Exception impossible) {
                throw new AssertionError("the socket cleanup only throws IOException", impossible);
            }
        }
    }
}
