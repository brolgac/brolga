// Ends a supervised program when the test process ends, or when the program's memory footprint
// passes its bound. `macos.rs` starts this with posix_spawn between fork and exec, so it is in the
// program's process group. It forks once, so that the program has no child it did not start.
//
// Usage: watcher TEST_PID BOUND_BYTES READY_FD REPORT_FD, where a bound of 0 is no bound. REPORT_FD
// is a copy of the test run's standard error.

#include <errno.h>
#include <libproc.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/event.h>
#include <sys/proc_info.h>
#include <sys/resource.h>
#include <sys/types.h>
#include <time.h>
#include <unistd.h>

// How often the footprint is read.
enum { PAUSE_NANOS = 20 * 1000 * 1000 };

// Where failures are written. The program's own standard error is often a pipe that the test waits
// to see closed, so the watcher writes to the test run's. Holding that one delays nobody, because
// the watcher ends when the test process does.
static int report_to = STDERR_FILENO;

static void report(const char *what) {
    dprintf(report_to, "tests/platform watcher: %s: %s\n", what, strerror(errno));
}

// Ends every process in this one's group, itself included. The group is the program's, and its id
// cannot name another group while this process belongs to it.
static _Noreturn void end_group(void) {
    kill(0, SIGKILL);
    _exit(1);
}

// The program cannot be left running unwatched.
static _Noreturn void give_up(const char *call) {
    report(call);
    end_group();
}

static uint64_t number(const char *text) {
    char *end;
    errno = 0;
    unsigned long long value = strtoull(text, &end, 10);
    if (errno || *text < '0' || *text > '9' || *end) {
        errno = EINVAL;
        report("argument");
        exit(1);
    }
    return value;
}

// Closes every descriptor this process was started with but `queue`, `ready` and `report_to`, so
// that it holds no pipe that a test waits to see closed.
static void close_descriptors(int queue, int ready) {
    struct proc_fdinfo descriptors[256];
    int closed;
    do {
        int size = proc_pidinfo(getpid(), PROC_PIDLISTFDS, 0, descriptors, sizeof descriptors);
        if (size <= 0) {
            give_up("proc_pidinfo(PROC_PIDLISTFDS)");
        }
        closed = 0;
        for (size_t i = 0; i < (size_t)size / sizeof descriptors[0]; i++) {
            int fd = descriptors[i].proc_fd;
            if (fd != queue && fd != ready && fd != report_to) {
                closed |= close(fd) == 0;
            }
        }
    } while (closed);
}

static _Noreturn void watch(pid_t test, pid_t program, uint64_t bound, int ready) {
    // Nothing but SIGKILL ends the watcher, so a test that signals the group leaves it running.
    sigset_t all;
    sigfillset(&all);
    sigprocmask(SIG_SETMASK, &all, NULL);

    int queue = kqueue();
    if (queue == -1) {
        give_up("kqueue");
    }
    struct kevent change;
    EV_SET(&change, test, EVFILT_PROC, EV_ADD, NOTE_EXIT, 0, NULL);
    if (kevent(queue, &change, 1, NULL, 0, NULL) == -1) {
        // A test that is already gone is no failure to report.
        if (errno == ESRCH) {
            end_group();
        }
        give_up("kevent on the test process");
    }
    EV_SET(&change, program, EVFILT_PROC, EV_ADD, NOTE_EXIT | NOTE_EXEC, 0, NULL);
    if (kevent(queue, &change, 1, NULL, 0, NULL) == -1) {
        give_up("kevent on the program");
    }

    close_descriptors(queue, ready);
    if (write(ready, "+", 1) != 1) {
        give_up("write to the program");
    }
    close(ready);

    struct timespec pause = { .tv_nsec = PAUSE_NANOS };
    // The bound starts at the program's exec, since until then the program is a copy of the test
    // process.
    int running = 0;
    for (;;) {
        struct kevent event;
        int got = kevent(queue, NULL, 0, &event, 1, bound ? &pause : NULL);
        if (got == -1 && errno != EINTR) {
            give_up("kevent");
        }
        if (got == 1) {
            if (event.ident == (uintptr_t)test) {
                end_group();
            }
            if (event.fflags & NOTE_EXIT) {
                _exit(0);
            }
            running = 1;
        }
        if (!running || !bound) {
            continue;
        }
        struct rusage_info_v4 usage;
        if (proc_pid_rusage(program, RUSAGE_INFO_V4, (rusage_info_t *)&usage) != 0) {
            // A program that is gone is reported by the queue on the next turn.
            if (errno != ESRCH) {
                give_up("proc_pid_rusage");
            }
        } else if (usage.ri_phys_footprint > bound) {
            dprintf(report_to, "tests/platform watcher: the program passed its memory bound\n");
            end_group();
        }
    }
}

int main(int argc, char **argv) {
    if (argc != 5) {
        errno = EINVAL;
        report("arguments");
        return 1;
    }
    report_to = (int)number(argv[4]);
    pid_t test = (pid_t)number(argv[1]);
    uint64_t bound = number(argv[2]);
    int ready = (int)number(argv[3]);

    // The program leads its group, so the group's id is the program's pid.
    pid_t program = getpgrp();
    switch (fork()) {
    case -1:
        report("fork");
        return 1;
    case 0:
        watch(test, program, bound, ready);
    default:
        return 0;
    }
}
