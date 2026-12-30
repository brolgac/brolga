/* Stands between a program and its socket calls, for TlsBytes and TlsLocalPort.

   TLS_LOCAL_PORT=1  report whether a TCP socket has a local port before connect

   TLS_SHORT=N       every receive and send on a socket moves at most N bytes
   TLS_SIGNALS=1     SIGUSR1, with a handler and without SA_RESTART, arrives before each socket call
                     and every 100 us besides, and each wait first ends with EINTR
   TLS_STOP_AT=CALL  SIGTERM arrives during one call: `connect`, `handshake` (the first receive),
                     `write` (the first send of more than 4000 bytes), `read` (the first receive
                     after that one) or `close` (the first close of a socket after that one)


   With TLS_SIGNALS the process prints, as it exits, how many signals arrived at each call. */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <netinet/in.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/uio.h>
#include <time.h>
#include <unistd.h>

enum call { CONNECT, RECEIVE, SEND, WAIT, CLOSE, CALLS };
static const char *const names[CALLS] = {"connect", "receive", "send", "wait", "close"};
static long arrived[CALLS];
static size_t most;
static int signals, sent_much;
static const char *stop_at;
static pthread_t main_thread;

static void handled(int number) { (void)number; }

static void report(void) {
    for (int call = 0; call < CALLS; call++) {
        fprintf(stderr, "signalled %s %ld\n", names[call], arrived[call]);
    }
}

static void *tick(void *unused) {
    (void)unused;
    struct timespec step = {0, 100 * 1000};
    for (;;) {
        nanosleep(&step, NULL);
        pthread_kill(main_thread, SIGUSR1);
    }
    return NULL;
}

__attribute__((constructor)) static void prepare(void) {
    const char *shortest = getenv("TLS_SHORT");
    most = shortest ? (size_t)atol(shortest) : 0;
    stop_at = getenv("TLS_STOP_AT");
    signals = getenv("TLS_SIGNALS") != NULL;
    if (!signals) {
        return;
    }
    struct sigaction action;
    memset(&action, 0, sizeof action);
    action.sa_handler = handled;
    sigaction(SIGUSR1, &action, NULL);
    main_thread = pthread_self();
    sigset_t all, before;
    sigfillset(&all);
    pthread_sigmask(SIG_SETMASK, &all, &before);
    pthread_t ticker;
    if (pthread_create(&ticker, NULL, tick, NULL) != 0) {
        _exit(97);
    }
    pthread_sigmask(SIG_SETMASK, &before, NULL);
    atexit(report);
}

static int is_socket(int fd) {
    struct stat found;
    int saved = errno;
    int socket = fstat(fd, &found) == 0 && S_ISSOCK(found.st_mode);
    errno = saved;
    return socket;
}

static void stop(const char *here) {
    static int stopped;
    if (stop_at && !stopped && strcmp(stop_at, here) == 0) {
        stopped = 1;
        kill(getpid(), SIGTERM);
    }
}

static void interrupt(enum call call) {
    if (signals) {
        arrived[call]++;
        raise(SIGUSR1);
    }
}

#define REAL(name) \
    static __typeof__(name) *real; \
    if (!real) { \
        real = (__typeof__(name) *)dlsym(RTLD_NEXT, #name); \
    }

int connect(int fd, const struct sockaddr *address, socklen_t length) {
    REAL(connect);
    if (address->sa_family == AF_INET || address->sa_family == AF_INET6) {
        if (getenv("TLS_LOCAL_PORT")) {
            int type;
            socklen_t size = sizeof type;
            if (getsockopt(fd, SOL_SOCKET, SO_TYPE, &type, &size) == 0 && type == SOCK_STREAM) {
                struct sockaddr_storage local;
                size = sizeof local;
                if (getsockname(fd, (struct sockaddr *)&local, &size) != 0) {
                    abort();
                }
                int port = local.ss_family == AF_INET ? ((struct sockaddr_in *)&local)->sin_port
                                                     : ((struct sockaddr_in6 *)&local)->sin6_port;
                dprintf(STDOUT_FILENO, "%s\n", port ? "bound" : "unbound");
            }
        }
        interrupt(CONNECT);
        stop("connect");
    }
    return real(fd, address, length);
}

ssize_t recv(int fd, void *bytes, size_t length, int flags) {
    REAL(recv);
    interrupt(RECEIVE);
    stop(sent_much ? "read" : "handshake");
    return real(fd, bytes, most && length > most ? most : length, flags);
}

static size_t sending(size_t length) {
    interrupt(SEND);
    if (length > 4000 && !sent_much) {
        sent_much = 1;
        stop("write");
    }
    return most && length > most ? most : length;
}

ssize_t send(int fd, const void *bytes, size_t length, int flags) {
    REAL(send);
    return real(fd, bytes, sending(length), flags);
}

ssize_t pwritev2(int fd, const struct iovec *parts, int count, off_t offset, int flags) {
    REAL(pwritev2);
    if (count != 1 || !is_socket(fd)) {
        return real(fd, parts, count, offset, flags);
    }
    struct iovec part = {parts->iov_base, sending(parts->iov_len)};
    return real(fd, &part, 1, offset, flags);
}

ssize_t write(int fd, const void *bytes, size_t length) {
    REAL(write);
    if (!is_socket(fd)) {
        return real(fd, bytes, length);
    }
    return real(fd, bytes, sending(length));
}

int ppoll(struct pollfd *fds, nfds_t count, const struct timespec *limit, const sigset_t *mask) {
    REAL(ppoll);
    static int failed;
    if (signals && (failed = !failed)) {
        interrupt(WAIT);
        errno = EINTR;
        return -1;
    }
    return real(fds, count, limit, mask);
}

int close(int fd) {
    REAL(close);
    if (is_socket(fd)) {
        interrupt(CLOSE);
        if (sent_much) {
            stop("close");
        }
    }
    return real(fd);
}
