/* Map only our TLS test identities to loopback; never query public DNS for them. */
#define _GNU_SOURCE
#include "../../crates/brolgac/tests/differential/replace.h"
#include <netdb.h>
#include <string.h>

int REPLACEMENT(getaddrinfo)(const char *node, const char *service,
                const struct addrinfo *hints, struct addrinfo **answer) {
    __typeof__(&getaddrinfo) next = (__typeof__(&getaddrinfo))SYSTEMS(getaddrinfo);
    if (!next) {
        return EAI_SYSTEM;
    }
    if (node && (!strcmp(node, "www.example.test") || !strcmp(node, "example.test") || !strcmp(node, "one.example.test") || !strcmp(node, "one.two.example.test")
            || !strcmp(node, "localhost.") || !strcmp(node, "xn--bcher-kva.example")
            || !strcmp(node, "b\xc3\xbc" "cher.example"))) {
        return next("127.0.0.1", service, hints, answer);
    }
    return next(node, service, hints, answer);
}
REPLACE(getaddrinfo);
