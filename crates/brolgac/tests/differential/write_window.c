/* Watches the writes of bytes that start with MARK, puts a signal before one, holds one in the
   kernel, and records what happened.

   WRITE_WINDOW_NOWAIT makes pwritev2 of the marked bytes fail: full (EAGAIN) or refused (EPERM).
   WRITE_WINDOW_HOLD holds the first marked write in a full pipe of the shim's own, where only a
   signal ends it. After 1.5 s the pipe is drained, which is recorded as stalled. A held write
   that returns is then made to the real descriptor, unless a signal ended it.
   WRITE_WINDOW_RAISE raises WRITE_WINDOW_SIGNAL: at "write", just before the held write, at
   "wait", at the second marked pwritev2, which follows the wait for room, or at "fstat", inside
   the fstat that fails.
   WRITE_WINDOW_FSTAT makes the first fstat after a marked pwritev2 fail with EINTR.
   WRITE_WINDOW_EINTR makes the first marked write fail with EINTR without making it.
   WRITE_WINDOW_DGRAM turns the descriptor of the first marked pwritev2 into a Unix datagram
   socket whose queue is full, and reports the length of each message left in it. The filler is
   drained when a hook runs, so no write of those bytes can end before one has. After 1.5 s
   without one it is drained all the same, which is recorded as stalled.
   WRITE_WINDOW_REFUSE=arm makes every arming of a timer fail.

   The macOS waits make no pwritev2. Without WRITE_WINDOW_NOWAIT, the descriptor of the first
   marked write is followed instead, and every write to it is recorded. WRITE_WINDOW_EINTR raises
   at "write" before it fails. WRITE_WINDOW_SHORT=N hands each followed write at most N bytes.
   WRITE_WINDOW_DGRAM=open puts the datagram socket where an open of /dev/stdout was, since those
   waits ask for the descriptor's type before their first write.

   A hook writes "SPIN" whenever it runs, and the first such write after a marked pwritev2 is
   recorded as "hook". The events are printed on standard error as the process exits, one a line
   after "shim: ". */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/uio.h>
#include <time.h>
#include <unistd.h>

#include "replace.h"

#define EVENTS 2048
#define NO_VALUE (-1L)
static struct {
    const char *name;
    long value;
    int error;
} events[EVENTS];
static int recorded;

/* Records an event, with the result of a call as `value` or the errno of a failed one as `error`.
   It only stores, so a signal handler may call it. */
static void record(const char *name, long value, int error) {
    int slot = __atomic_fetch_add(&recorded, 1, __ATOMIC_SEQ_CST);
    if (slot >= EVENTS) {
        _exit(95);
    }
    events[slot].name = name;
    events[slot].value = value;
    events[slot].error = error;
}

static ssize_t (*real_write)(int, const void *, size_t);
#ifdef __linux__
static ssize_t (*real_pwritev2)(int, const struct iovec *, int, off_t, int);
static int (*real_fstat)(int, struct stat *);
static int (*real_fstat64)(int, struct stat64 *);
static int (*real_timer_settime)(timer_t, int, const struct itimerspec *, struct itimerspec *);
#endif

static struct {
    const char *nowait, *raise;
    int hold, signo, fail_fstat, refuse_arm, fake_eintr, datagram, datagram_at_open;
    size_t shortest;
} wanted;

/* The descriptor whose writes are all recorded, once a marked write was made to it. */
static int followed = -1;

/* The reading end of the datagram socket, once there is one. */
static int reader = -1;

static void print(const char *line, int length) {
    if (real_write(2, line, (size_t)length) != length) {
        _exit(99);
    }
}

static void report(void) {
    char line[64];
    for (int slot = 0; slot < recorded && slot < EVENTS; slot++) {
        const char *name = events[slot].name;
        if (events[slot].error) {
            print(line, snprintf(line, sizeof line, "shim: %s-failed %d\n", name,
                                 events[slot].error));
        } else if (events[slot].value == NO_VALUE) {
            print(line, snprintf(line, sizeof line, "shim: %s\n", name));
        } else {
            print(line, snprintf(line, sizeof line, "shim: %s %ld\n", name, events[slot].value));
        }
    }
    ssize_t length;
    static char message[1 << 16];
    while (reader >= 0 && (length = recv(reader, message, sizeof message, MSG_DONTWAIT)) >= 0) {
        print(line, snprintf(line, sizeof line, "shim: message %zd\n", length));
    }
}

__attribute__((constructor)) static void prepare(void) {
    static int prepared;
    if (__atomic_exchange_n(&prepared, 1, __ATOMIC_SEQ_CST)) {
        return;
    }
    real_write = (ssize_t (*)(int, const void *, size_t))SYSTEMS(write);
#ifdef __linux__
    real_pwritev2 = (ssize_t (*)(int, const struct iovec *, int, off_t, int))SYSTEMS(pwritev2);
    real_fstat = (int (*)(int, struct stat *))SYSTEMS(fstat);
    real_fstat64 = (int (*)(int, struct stat64 *))SYSTEMS(fstat64);
    real_timer_settime = (int (*)(timer_t, int, const struct itimerspec *,
                                  struct itimerspec *))SYSTEMS(timer_settime);
#endif
    const char *signo = getenv("WRITE_WINDOW_SIGNAL");
    const char *refused = getenv("WRITE_WINDOW_REFUSE");
    wanted.nowait = getenv("WRITE_WINDOW_NOWAIT");
    wanted.raise = getenv("WRITE_WINDOW_RAISE");
    wanted.signo = signo ? atoi(signo) : 0;
    wanted.hold = getenv("WRITE_WINDOW_HOLD") != NULL;
    wanted.fail_fstat = getenv("WRITE_WINDOW_FSTAT") != NULL;
    wanted.fake_eintr = getenv("WRITE_WINDOW_EINTR") != NULL;
    const char *datagram = getenv("WRITE_WINDOW_DGRAM");
    wanted.datagram_at_open = datagram && strcmp(datagram, "open") == 0;
    wanted.datagram = datagram && !wanted.datagram_at_open;
    const char *shortest = getenv("WRITE_WINDOW_SHORT");
    wanted.shortest = shortest ? (size_t)atol(shortest) : 0;
    wanted.refuse_arm = refused && strcmp(refused, "arm") == 0;
    if (getenv("WRITE_WINDOW_LOG")) {
        atexit(report);
    }
}

static int marked(const void *bytes, size_t length) {
    return length >= 4 && memcmp(bytes, "MARK", 4) == 0;
}

static int raises_at(const char *point) {
    return wanted.raise && strcmp(wanted.raise, point) == 0;
}

static void raise_the_signal(void) {
    record("raise", wanted.signo, 0);
    raise(wanted.signo);
}

static void drain_the_datagrams(void) {
    char first;
    while (recv(reader, &first, 1, MSG_DONTWAIT) >= 0) {
    }
}

/* Puts a datagram socket with a full queue where `fd` was. On macOS a write to one fails and never
   waits, so nothing asks for it there. */
static void make_a_full_datagram(int fd) {
#ifdef __APPLE__
    (void)fd;
    _exit(97);
#else
    int ends[2];
    if (socketpair(AF_UNIX, SOCK_DGRAM | SOCK_CLOEXEC, 0, ends) != 0 ||
        fcntl(ends[1], F_SETFL, O_NONBLOCK) != 0) {
        _exit(97);
    }
    while (real_write(ends[1], ".", 1) == 1) {
    }
    if (errno != EAGAIN || fcntl(ends[1], F_SETFL, 0) != 0 || dup2(ends[1], fd) != fd) {
        _exit(97);
    }
    close(ends[1]);
    reader = ends[0];
#endif
}

static int refused_nowait;
/* Set once a hook has made room in the datagram socket. */
static int drained;

static void notice_the_hook(const void *bytes, size_t length) {
    if (length != 4 || memcmp(bytes, "SPIN", 4) != 0 ||
        !(__atomic_load_n(&refused_nowait, __ATOMIC_SEQ_CST) ||
          __atomic_load_n(&followed, __ATOMIC_SEQ_CST) >= 0) ||
        __atomic_exchange_n(&drained, 1, __ATOMIC_SEQ_CST)) {
        return;
    }
    record("hook", NO_VALUE, 0);
    if (reader >= 0) {
        drain_the_datagrams();
    }
}

#ifdef __linux__
ssize_t REPLACEMENT(pwritev2)(int fd, const struct iovec *part, int count, off_t offset,
                              int flags) {
    prepare();
    if (count == 1) {
        notice_the_hook(part->iov_base, part->iov_len);
    }
    if (!wanted.nowait || count != 1 || !marked(part->iov_base, part->iov_len)) {
        return real_pwritev2(fd, part, count, offset, flags);
    }
    if (wanted.datagram && reader < 0) {
        make_a_full_datagram(fd);
    }
    if (__atomic_add_fetch(&refused_nowait, 1, __ATOMIC_SEQ_CST) == 2 && raises_at("wait")) {
        raise_the_signal();
    }
    record("nowait", (long)part->iov_len, 0);
    errno = strcmp(wanted.nowait, "full") == 0 ? EAGAIN : EPERM;
    return -1;
}

/* Returns nonzero when this `fstat` is the one that must fail. */
static int fails_the_fstat(void) {
    static int failed;
    if (!wanted.fail_fstat || !__atomic_load_n(&refused_nowait, __ATOMIC_SEQ_CST) ||
        __atomic_exchange_n(&failed, 1, __ATOMIC_SEQ_CST)) {
        return 0;
    }
    record("fstat-failed", NO_VALUE, 0);
    if (raises_at("fstat")) {
        raise_the_signal();
    }
    errno = EINTR;
    return 1;
}

int REPLACEMENT(fstat)(int fd, struct stat *out) {
    prepare();
    return fails_the_fstat() ? -1 : real_fstat(fd, out);
}

int REPLACEMENT(fstat64)(int fd, struct stat64 *out) {
    prepare();
    return fails_the_fstat() ? -1 : real_fstat64(fd, out);
}
#endif

static int returned;

/* Drains the pipe of a held write that no signal ended. */
static void *rescue(void *pipe_end) {
    struct timespec step = {0, 5 * 1000 * 1000};
    for (int waited = 0; waited < 300; waited++) {
        nanosleep(&step, NULL);
        if (__atomic_load_n(&returned, __ATOMIC_SEQ_CST)) {
            return NULL;
        }
    }
    record("stalled", NO_VALUE, 0);
    char drain[4096];
    while (!__atomic_load_n(&returned, __ATOMIC_SEQ_CST)) {
        if (read(*(int *)pipe_end, drain, sizeof drain) <= 0) {
            break;
        }
    }
    return NULL;
}

/* A blocking pipe with no room. */
static void full_pipe(int ends[2]) {
    static const char filler[4096];
    if (private_pipe(ends) != 0 || fcntl(ends[1], F_SETFL, O_NONBLOCK) != 0) {
        _exit(97);
    }
    while (real_write(ends[1], filler, sizeof filler) > 0) {
    }
    if (fcntl(ends[1], F_SETFL, 0) != 0) {
        _exit(97);
    }
}

/* Makes a marked write and records what it returned. */
static ssize_t write_and_record(int fd, const void *bytes, size_t length) {
    ssize_t result = real_write(fd, bytes, length);
    int error = result < 0 ? errno : 0;
    record(result < 0 && error == EINTR ? "interrupted" : "wrote", result < 0 ? NO_VALUE : result,
           error == EINTR ? 0 : error);
    if (result < 0) {
        errno = error;
    }
    return result;
}

/* Drains the datagram socket's filler if no hook has run after 1.5 s. */
static void *rescue_datagram(void *unused) {
    (void)unused;
    struct timespec step = {0, 5 * 1000 * 1000};
    for (int waited = 0; waited < 300; waited++) {
        nanosleep(&step, NULL);
        if (__atomic_load_n(&drained, __ATOMIC_SEQ_CST)) {
            return NULL;
        }
    }
    record("stalled", NO_VALUE, 0);
    drain_the_datagrams();
    return NULL;
}

/* Starts a helper that takes no signal meant for the program. */
static pthread_t start_helper(void *(*run)(void *), void *argument) {
    sigset_t all, before;
    pthread_t helper;
    sigfillset(&all);
    pthread_sigmask(SIG_SETMASK, &all, &before);
    if (pthread_create(&helper, NULL, run, argument) != 0) {
        _exit(97);
    }
    pthread_sigmask(SIG_SETMASK, &before, NULL);
    return helper;
}

ssize_t REPLACEMENT(write)(int fd, const void *bytes, size_t length) {
    prepare();
    static int held, faked;
    notice_the_hook(bytes, length);
    int again = fd == __atomic_load_n(&followed, __ATOMIC_SEQ_CST);
    if (!marked(bytes, length) && !again) {
        return real_write(fd, bytes, length);
    }
    if (!wanted.nowait) {
        __atomic_store_n(&followed, fd, __ATOMIC_SEQ_CST);
    }
    if (wanted.shortest && length > wanted.shortest) {
        length = wanted.shortest;
    }
    if (wanted.fake_eintr && !__atomic_exchange_n(&faked, 1, __ATOMIC_SEQ_CST)) {
        if (!wanted.nowait && raises_at("write")) {
            raise_the_signal();
        }
        record("faked-eintr", NO_VALUE, 0);
        errno = EINTR;
        return -1;
    }
    if (reader >= 0) {
        if (!__atomic_exchange_n(&held, 1, __ATOMIC_SEQ_CST)) {
            pthread_detach(start_helper(rescue_datagram, NULL));
            if (!wanted.nowait && raises_at("write")) {
                raise_the_signal();
            }
        }
        return write_and_record(fd, bytes, length);
    }
    if (!wanted.hold || __atomic_exchange_n(&held, 1, __ATOMIC_SEQ_CST)) {
        return write_and_record(fd, bytes, length);
    }
    static int ends[2];
    full_pipe(ends);
    pthread_t helper = start_helper(rescue, &ends[0]);
    if (raises_at("write")) {
        raise_the_signal();
    }
    record("held", (long)length, 0);
    ssize_t result = real_write(ends[1], bytes, length);
    int error = errno;
    __atomic_store_n(&returned, 1, __ATOMIC_SEQ_CST);
    /* A helper that waits for more of the pipe sees its end. */
    close(ends[1]);
    pthread_join(helper, NULL);
    close(ends[0]);
    if (result < 0) {
        record(error == EINTR ? "interrupted" : "failed", NO_VALUE, error == EINTR ? 0 : error);
        errno = error;
        return -1;
    }
    return write_and_record(fd, bytes, length);
}
REPLACE(write);

#define WRAP_OPEN(name)                                                          \
    int REPLACEMENT(name)(const char *path, int flags, ...) {                    \
        static int (*real)(const char *, int, ...);                              \
        mode_t mode = 0;                                                         \
        if (MAKES_A_FILE(flags)) {                                               \
            va_list rest;                                                        \
            va_start(rest, flags);                                               \
            mode = (mode_t)va_arg(rest, int);                                    \
            va_end(rest);                                                        \
        }                                                                        \
        prepare();                                                               \
        if (!real) {                                                             \
            real = (int (*)(const char *, int, ...))SYSTEMS(name);               \
        }                                                                        \
        int fd = real(path, flags, mode);                                        \
        if (fd >= 0 && wanted.datagram_at_open && reader < 0 &&                  \
            strcmp(path, "/dev/stdout") == 0) {                                  \
            make_a_full_datagram(fd);                                            \
        }                                                                        \
        return fd;                                                               \
    }                                                                            \
    REPLACE(name)

WRAP_OPEN(open);
#ifdef __linux__
WRAP_OPEN(open64);
#endif

#ifdef __linux__
int REPLACEMENT(timer_settime)(timer_t id, int flags, const struct itimerspec *value,
                               struct itimerspec *old) {
    prepare();
    int stop = value->it_value.tv_sec == 0 && value->it_value.tv_nsec == 0;
    if (!stop && wanted.refuse_arm) {
        record("arm-refused", NO_VALUE, 0);
        errno = EPERM;
        return -1;
    }
    int result = real_timer_settime(id, flags, value, old);
    record(stop ? "stop" : "arm", NO_VALUE, result == 0 ? 0 : errno);
    return result;
}
#endif
