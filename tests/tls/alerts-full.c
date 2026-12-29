// Preloaded by tests/tls/alerts.py: a socket that never takes an alert, as with a peer that reads
// nothing. An alert is a record of type 21; under TLS 1.3, 24 bytes of type 23 once the handshake
// is done, or 30 of type 20, a change_cipher_spec of 6 before those 24.
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <sys/socket.h>

ssize_t send(int socket, const void *bytes, size_t length, int flags) {
    const unsigned char *first = bytes;
    if (length > 1 && first[1] == 3 && (first[0] == 21 || (first[0] == 20 && length == 30)
        || (first[0] == 23 && length == 24))) {
        errno = EAGAIN;
        return -1;
    }
    ssize_t (*next)(int, const void *, size_t, int) =
        (ssize_t (*)(int, const void *, size_t, int))dlsym(RTLD_NEXT, "send");
    return next(socket, bytes, length, flags);
}
