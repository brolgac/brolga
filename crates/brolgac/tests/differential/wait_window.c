/* Raises a signal at a chosen point of a wait, or of a write to a terminal, and records how the
   call then ended.

   A wait is a ppoll with no time limit or one other than zero. WAIT_WINDOW_RAISE picks where the
   first one gets WAIT_WINDOW_SIGNAL:
     before  just before the call, which comes after the runtime's last look for a signal. The
             call is given at most 10 s, and one that takes that long is recorded as stalled
     after   as the call returns ready or at the end of its time
   WAIT_WINDOW_INPUT puts a pipe that holds "g" on the descriptor of that wait first, so that the
   wait returns ready.

   WAIT_WINDOW_STOP stops a terminal's output before the first write to it of bytes that start
   with MARK, and then raises the signal, so that the write waits with nothing written. After
   10 s the output is started again, which is recorded as stalled.

   A descriptor found closed a hundred times ends the process.

   With WAIT_WINDOW_LOG set, the process prints the events on standard error as it exits, one a
   line after "shim: ". */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <termios.h>
#include <time.h>
#include <unistd.h>

#define EVENTS 64
#define NO_VALUE (-1L)
static struct {
    const char *name;
    long value;
} events[EVENTS];
static int recorded;

static void record(const char *name, long value) {
    int slot = __atomic_fetch_add(&recorded, 1, __ATOMIC_SEQ_CST);
    if (slot >= EVENTS) {
        _exit(95);
    }
    events[slot].name = name;
    events[slot].value = value;
}

static int (*real_ppoll)(struct pollfd *, nfds_t, const struct timespec *, const sigset_t *);
static ssize_t (*real_write)(int, const void *, size_t);

static struct {
    const char *raise;
    int signo, input, stop;
} wanted;

static void print(const char *line, int length) {
    if (real_write(2, line, (size_t)length) != length) {
        _exit(99);
    }
}

static void report(void) {
    char line[64];
    for (int slot = 0; slot < recorded && slot < EVENTS; slot++) {
        if (events[slot].value == NO_VALUE) {
            print(line, snprintf(line, sizeof line, "shim: %s\n", events[slot].name));
        } else {
            print(line, snprintf(line, sizeof line, "shim: %s %ld\n", events[slot].name,
                                 events[slot].value));
        }
    }
}

__attribute__((constructor)) static void prepare(void) {
    static int prepared;
    if (__atomic_exchange_n(&prepared, 1, __ATOMIC_SEQ_CST)) {
        return;
    }
    real_ppoll = (int (*)(struct pollfd *, nfds_t, const struct timespec *,
                          const sigset_t *))dlsym(RTLD_NEXT, "ppoll");
    real_write = (ssize_t (*)(int, const void *, size_t))dlsym(RTLD_NEXT, "write");
    const char *signo = getenv("WAIT_WINDOW_SIGNAL");
    wanted.raise = getenv("WAIT_WINDOW_RAISE");
    wanted.signo = signo ? atoi(signo) : 0;
    wanted.input = getenv("WAIT_WINDOW_INPUT") != NULL;
    wanted.stop = getenv("WAIT_WINDOW_STOP") != NULL;
    if (getenv("WAIT_WINDOW_LOG")) {
        atexit(report);
    }
}

static void raise_the_signal(void) {
    record("raise", wanted.signo);
    raise(wanted.signo);
}

static void put_input_on(int fd) {
    int ends[2];
    if (pipe2(ends, O_CLOEXEC) != 0 || real_write(ends[1], "g", 1) != 1 ||
        dup2(ends[0], fd) != fd) {
        _exit(97);
    }
    close(ends[0]);
    close(ends[1]);
}

static int first_wait(struct pollfd *fds, nfds_t count, const struct timespec *limit,
                      const sigset_t *mask) {
    if (wanted.input) {
        if (count != 1) {
            _exit(97);
        }
        put_input_on(fds[0].fd);
    }
    int before = strcmp(wanted.raise, "before") == 0;
    struct timespec rescue = {10, 0};
    int capped = before && (!limit || limit->tv_sec >= rescue.tv_sec);
    if (before) {
        raise_the_signal();
    }
    int result = real_ppoll(fds, count, capped ? &rescue : limit, mask);
    int error = errno;
    if (result < 0) {
        record(error == EINTR ? "wait-interrupted" : "wait-failed", NO_VALUE);
    } else if (result == 0 && capped) {
        record("wait-stalled", NO_VALUE);
    } else {
        record(result ? "wait-ready" : "wait-expired", NO_VALUE);
        if (!before) {
            raise_the_signal();
        }
    }
    errno = error;
    return result;
}

int ppoll(struct pollfd *fds, nfds_t count, const struct timespec *limit, const sigset_t *mask) {
    prepare();
    static int waited, closed;
    int waits = !limit || limit->tv_sec || limit->tv_nsec;
    int result = waits && wanted.raise && !__atomic_exchange_n(&waited, 1, __ATOMIC_SEQ_CST)
                     ? first_wait(fds, count, limit, mask)
                     : real_ppoll(fds, count, limit, mask);
    if (result > 0 && count == 1 && (fds[0].revents & POLLNVAL) &&
        __atomic_add_fetch(&closed, 1, __ATOMIC_SEQ_CST) == 100) {
        static const char line[] = "shim: spinning on a closed descriptor\n";
        print(line, (int)sizeof line - 1);
        _exit(96);
    }
    return result;
}

static int returned;
static int stopped_terminal;

/* Starts the terminal's output again if the write has not returned. */
static void *rescue(void *unused) {
    struct timespec step = {0, 5 * 1000 * 1000};
    for (int waited = 0; waited < 2000; waited++) {
        nanosleep(&step, NULL);
        if (__atomic_load_n(&returned, __ATOMIC_SEQ_CST)) {
            return unused;
        }
    }
    record("write-stalled", NO_VALUE);
    if (tcflow(stopped_terminal, TCOON) != 0) {
        _exit(97);
    }
    return unused;
}

ssize_t write(int fd, const void *bytes, size_t length) {
    prepare();
    static int stopped;
    if (!wanted.stop || length < 4 || memcmp(bytes, "MARK", 4) != 0 || !isatty(fd) ||
        __atomic_exchange_n(&stopped, 1, __ATOMIC_SEQ_CST)) {
        return real_write(fd, bytes, length);
    }
    stopped_terminal = fd;
    if (tcflow(fd, TCOOFF) != 0) {
        _exit(97);
    }
    record("stopped", NO_VALUE);
    /* The helper takes no signal meant for the program. */
    sigset_t all, before;
    pthread_t helper;
    sigfillset(&all);
    pthread_sigmask(SIG_SETMASK, &all, &before);
    if (pthread_create(&helper, NULL, rescue, NULL) != 0) {
        _exit(97);
    }
    pthread_sigmask(SIG_SETMASK, &before, NULL);
    raise_the_signal();
    ssize_t result = real_write(fd, bytes, length);
    int error = errno;
    __atomic_store_n(&returned, 1, __ATOMIC_SEQ_CST);
    pthread_join(helper, NULL);
    if (result < 0) {
        record(error == EINTR ? "write-interrupted" : "write-failed", NO_VALUE);
    } else {
        record("wrote", result);
    }
    errno = error;
    return result;
}
