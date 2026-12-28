// Sends every connect to port 7 to a listener whose queue is full, so that nothing answers it,
// as for a host that drops what it is sent. Put in front of the system with `LD_PRELOAD`.
#define _GNU_SOURCE
#include <dlfcn.h>
#include <netinet/in.h>
#include <string.h>
#include <sys/socket.h>

typedef int (*connect_call)(int, const struct sockaddr *, socklen_t);

// The port of a listener on 127.0.0.1 with no room left, in network order.
static in_port_t full_port(connect_call real) {
    static in_port_t port;
    if (port)
        return port;
    struct sockaddr_in at = {.sin_family = AF_INET};
    at.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    socklen_t length = sizeof at;
    int listener = socket(AF_INET, SOCK_STREAM | SOCK_CLOEXEC, 0);
    bind(listener, (struct sockaddr *)&at, sizeof at);
    listen(listener, 0);
    getsockname(listener, (struct sockaddr *)&at, &length);
    // One connection fills the queue, and it stays open.
    int held = socket(AF_INET, SOCK_STREAM | SOCK_CLOEXEC, 0);
    real(held, (struct sockaddr *)&at, sizeof at);
    return port = at.sin_port;
}

int connect(int fd, const struct sockaddr *to, socklen_t length) {
    connect_call real = (connect_call)dlsym(RTLD_NEXT, "connect");
    struct sockaddr_storage copy;
    if (to->sa_family != AF_INET && to->sa_family != AF_INET6)
        return real(fd, to, length);
    memcpy(&copy, to, length);
    // Both families keep the port in the same place.
    struct sockaddr_in *four = (struct sockaddr_in *)&copy;
    if (four->sin_port != htons(7))
        return real(fd, to, length);
    four->sin_port = full_port(real);
    if (to->sa_family == AF_INET6) {
        // A dual-stack socket reaches the listener at the mapped address.
        struct sockaddr_in6 *six = (struct sockaddr_in6 *)&copy;
        static const unsigned char loopback[16] = {[10] = 0xff, [11] = 0xff, [12] = 127, [15] = 1};
        memcpy(&six->sin6_addr, loopback, 16);
    }
    return real(fd, (struct sockaddr *)&copy, length);
}
