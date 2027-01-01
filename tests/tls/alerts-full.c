// Preloaded by tests/tls/alerts.py: a socket that never takes an alert, as with a peer that reads
// nothing; built with -DROOM, one that always has room for it, however slowly the peer reads, so
// that what the peer sees shows only whether the alert was sent. An alert is a record of type 21; under TLS 1.3, 24 bytes of type 23 once the handshake
// is done, or 30 of type 20, a change_cipher_spec of 6 before those 24.
#define _GNU_SOURCE
#include "../../crates/brolgac/tests/differential/replace.h"
#include <errno.h>
#include <poll.h>
#include <sys/socket.h>

ssize_t REPLACEMENT(send)(int socket, const void *bytes, size_t length, int flags) {
    const unsigned char *first = bytes;
    ssize_t (*next)(int, const void *, size_t, int) =
        (ssize_t (*)(int, const void *, size_t, int))SYSTEMS(send);
    if (length > 1 && first[1] == 3 && (first[0] == 21 || (first[0] == 20 && length == 30)
        || (first[0] == 23 && length == 24))) {
#ifdef ROOM
        size_t done = 0;
        while (done < length) {
            ssize_t sent = next(socket, first + done, length - done, flags);
            if (sent >= 0) {
                done += (size_t)sent;
            } else if (errno == EAGAIN || errno == EWOULDBLOCK) {
                struct pollfd room = {.fd = socket, .events = POLLOUT};
                poll(&room, 1, 60000);
            } else {
                return -1;
            }
        }
        return (ssize_t)length;
#else
        errno = EAGAIN;
        return -1;
#endif
    }
    return next(socket, bytes, length, flags);
}
REPLACE(send);
