/* Puts signals at chosen points of an open, refuses timer calls, and records the order of what
   happened.

   The first open of OPEN_WINDOW_PATH does what OPEN_WINDOW_MODE says with OPEN_WINDOW_SIGNAL:
     window    raises it after the program's last look and before the system call, then waits
               several timer periods and opens
     enoent    raises it at the same point, then fails with ENOENT without opening
     failed    fails with ENOENT without opening, and raises it once errno is set
     ticked    raises it and holds it back until its timer's tick is pending, then fails with
               ENOENT without opening, so that the tick is handled once errno is set
     blocked   sends it once the thread waits inside the system call
     rescue    raises it at that point, then sends it again once the thread waits inside the call
     rearm     as rescue, but opens only after an arm was refused
     statfail  as window, and the first three stats of the path after the signal fail with EINTR
     statslow  as window, and each stat of the path after the signal takes several timer periods
     statstale as window, and every stat of the path or its .after file that succeeds after the
               signal leaves EINTR in errno. Each is recorded, and more than 20 end the run
   OPEN_WINDOW_REFUSE names the timer calls that fail: create (of the signal's timer), arm,
   rearm (every arm but the first), stop. A successful stop leaves EIO in errno.
   OPEN_WINDOW_BREAK names a call, arm or stop, that the system itself refuses, which is
   recorded as unexpected.

   The first system call that opens the path is recorded as enter, each later one as retry.
   The macOS alarm's handler writes a byte to wake its helper, which is recorded as rang when it
   comes of a signal this library raised, and leaves EIO in errno.
   Only the timers of SIGHUP, SIGINT and SIGTERM are followed.

   With OPEN_WINDOW_LOG set, the process prints the events on standard error as it exits, one a
   line after "shim: ". */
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
#include <sys/stat.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

#include "replace.h"

enum kind {
    NONE,
    CREATE_OK,
    CREATE_REFUSED,
    ARM_OK,
    ARM_REFUSED,
    STOP_OK,
    STOP_REFUSED,
    PERIODIC,
    UNEXPECTED,
    SIGNAL,
    ENTER,
    RETRY,
    STAT,
    STAT_INTERRUPTED,
    AFTER_STAT,
    MARKER,
    RANG
};

static const char *const names[] = {
    "",       "create-ok",  "create-refused", "arm-ok", "arm-refused", "stop-ok",
    "stop-refused", "periodic", "unexpected",  "signal", "enter",       "retry",
    "stat",   "stat-interrupted", "after-stat", "marker", "rang"};

#define EVENTS 512
/* An event is its kind and signal in one word, so that a reader on another thread sees both or
   neither. A slot that was taken and never filled reads as 0. */
static int events[EVENTS];
static int recorded;

static void record(enum kind kind, int signo) {
    int slot = __atomic_fetch_add(&recorded, 1, __ATOMIC_SEQ_CST);
    if (slot >= EVENTS) {
        _exit(95);
    }
    __atomic_store_n(&events[slot], (int)kind << 8 | signo, __ATOMIC_SEQ_CST);
}

/* The place of the first event of `kind` at or after `from`, or -1. */
static int find(enum kind kind, int from) {
    for (int slot = from; slot < EVENTS; slot++) {
        if (__atomic_load_n(&events[slot], __ATOMIC_SEQ_CST) >> 8 == (int)kind) {
            return slot;
        }
    }
    return -1;
}

static void report(void) {
    int taken = __atomic_load_n(&recorded, __ATOMIC_SEQ_CST);
    for (int slot = 0; slot < taken && slot < EVENTS; slot++) {
        int event = __atomic_load_n(&events[slot], __ATOMIC_SEQ_CST);
        char line[64];
        int length = snprintf(line, sizeof line, "shim: %s %d\n",
                              event ? names[event >> 8] : "empty-slot", event & 0xff);
        if (write(2, line, (size_t)length) != length) {
            _exit(99);
        }
    }
}

/* What the environment asks for, read before any signal can arrive. */
static struct {
    const char *path;
    const char *mode;
    int signo;
    int refuse_create, refuse_arm, refuse_rearm, refuse_stop;
    int break_arm, break_stop;
} wanted;

static int lists(const char *list, const char *call) {
    size_t length = strlen(call);
    while (list && *list) {
        size_t word = strcspn(list, ",");
        if (word == length && strncmp(list, call, length) == 0) {
            return 1;
        }
        list += word + (list[word] == ',');
    }
    return 0;
}

static int mode_is(const char *mode) { return wanted.mode && strcmp(wanted.mode, mode) == 0; }

typedef int (*open_call)(const char *, int, ...);

static open_call real_open;
#ifdef __linux__
static open_call real_open64;
static int (*real_timer_create)(clockid_t, struct sigevent *, timer_t *);
static int (*real_timer_settime)(timer_t, int, const struct itimerspec *, struct itimerspec *);
static int (*real_stat)(const char *, struct stat *);
static int (*real_stat64)(const char *, struct stat64 *);
#endif

/* Looks the real functions up and reads the settings before any signal, since both may be
   needed inside a handler. */
__attribute__((constructor)) static void prepare(void) {
    static int prepared;
    if (__atomic_exchange_n(&prepared, 1, __ATOMIC_SEQ_CST)) {
        return;
    }
    real_open = (open_call)SYSTEMS(open);
#ifdef __linux__
    real_open64 = (open_call)SYSTEMS(open64);
    real_stat = (int (*)(const char *, struct stat *))SYSTEMS(stat);
    real_stat64 = (int (*)(const char *, struct stat64 *))SYSTEMS(stat64);
    real_timer_create =
        (int (*)(clockid_t, struct sigevent *, timer_t *))SYSTEMS(timer_create);
    real_timer_settime = (int (*)(timer_t, int, const struct itimerspec *,
                                  struct itimerspec *))SYSTEMS(timer_settime);
#endif
    const char *number = getenv("OPEN_WINDOW_SIGNAL");
    const char *refused = getenv("OPEN_WINDOW_REFUSE");
    const char *broken = getenv("OPEN_WINDOW_BREAK");
    wanted.path = getenv("OPEN_WINDOW_PATH");
    wanted.mode = getenv("OPEN_WINDOW_MODE");
    wanted.signo = number ? atoi(number) : 0;
    wanted.refuse_create = lists(refused, "create");
    wanted.refuse_arm = lists(refused, "arm");
    wanted.refuse_rearm = lists(refused, "rearm");
    wanted.refuse_stop = lists(refused, "stop");
    wanted.break_arm = lists(broken, "arm");
    wanted.break_stop = lists(broken, "stop");
    if (getenv("OPEN_WINDOW_LOG")) {
        atexit(report);
    }
}

#ifdef __linux__
/* The timer of each followed signal, in the order SIGHUP, SIGINT, SIGTERM. */
static struct {
    timer_t id;
    int known;
} timers[3];
static const int followed[3] = {SIGHUP, SIGINT, SIGTERM};
static int armed_before;

/* The signal of a followed timer, or 0. */
static int signal_of(timer_t id) {
    for (int slot = 0; slot < 3; slot++) {
        if (__atomic_load_n(&timers[slot].known, __ATOMIC_SEQ_CST) && timers[slot].id == id) {
            return followed[slot];
        }
    }
    return 0;
}

int REPLACEMENT(timer_create)(clockid_t clock, struct sigevent *event, timer_t *id) {
    prepare();
    int slot = -1;
    if (event && event->sigev_notify == SIGEV_SIGNAL) {
        for (int each = 0; each < 3; each++) {
            if (followed[each] == event->sigev_signo) {
                slot = each;
            }
        }
    }
    if (slot < 0) {
        return real_timer_create(clock, event, id);
    }
    if (wanted.refuse_create && event->sigev_signo == wanted.signo) {
        record(CREATE_REFUSED, event->sigev_signo);
        errno = EAGAIN;
        return -1;
    }
    int result = real_timer_create(clock, event, id);
    if (result == 0) {
        if (__atomic_load_n(&timers[slot].known, __ATOMIC_SEQ_CST)) {
            _exit(94);
        }
        timers[slot].id = *id;
        __atomic_store_n(&timers[slot].known, 1, __ATOMIC_SEQ_CST);
        record(CREATE_OK, event->sigev_signo);
    } else {
        record(UNEXPECTED, event->sigev_signo);
    }
    return result;
}

#endif

static void pause_for(long milliseconds) {
    struct timespec left = {0, milliseconds * 1000 * 1000};
    while (nanosleep(&left, &left) != 0 && errno == EINTR) {
    }
}

#ifdef __linux__
int REPLACEMENT(timer_settime)(timer_t id, int flags, const struct itimerspec *value,
                               struct itimerspec *old) {
    int signo = signal_of(id);
    if (!signo) {
        return real_timer_settime(id, flags, value, old);
    }
    int stop = value->it_value.tv_sec == 0 && value->it_value.tv_nsec == 0;
    if (value->it_interval.tv_sec != 0 || value->it_interval.tv_nsec != 0) {
        record(PERIODIC, signo);
    }
    int first = !stop && !__atomic_fetch_add(&armed_before, 1, __ATOMIC_SEQ_CST);
    int refused = stop ? wanted.refuse_stop
                       : wanted.refuse_arm || (!first && wanted.refuse_rearm);
    if (refused) {
        record(stop ? STOP_REFUSED : ARM_REFUSED, signo);
        /* The tick a refused stop leaves fires here. Left to chance, it can interrupt the wait
           in LeakSanitizer's check at exit, which then reports that ptrace is blocked. */
        if (stop) {
            pause_for(30);
        }
        errno = EPERM;
        return -1;
    }
    /* A time the system rejects stands for a failure the test did not ask to be faked. */
    struct itimerspec broken = *value;
    /* The first tick waits long enough for the signal to be blocked before it is due. */
    if (first && mode_is("ticked")) {
        broken.it_value.tv_nsec = 200 * 1000 * 1000;
    }
    if (stop ? wanted.break_stop : wanted.break_arm) {
        broken.it_value.tv_nsec = -1;
    }
    int result = real_timer_settime(id, flags, &broken, old);
    if (result != 0) {
        record(UNEXPECTED, signo);
        return result;
    }
    record(stop ? STOP_OK : ARM_OK, signo);
    if (stop) {
        errno = EIO;
    }
    return result;
}

/* Returns nonzero when a `stat` of `path` must fail with EINTR. After the signal, the first
   three of the wanted path fail in the mode statfail, and each one takes several tick periods
   in the mode statslow. Each one is recorded. */
static int interrupts_the_stat(const char *path) {
    static int failed;
    if (!(mode_is("statfail") || mode_is("statslow")) || !wanted.path ||
        strcmp(path, wanted.path) != 0 || find(SIGNAL, 0) < 0) {
        return 0;
    }
    if (mode_is("statslow")) {
        record(STAT, 0);
        pause_for(100);
        return 0;
    }
    if (__atomic_fetch_add(&failed, 1, __ATOMIC_SEQ_CST) < 3) {
        record(STAT_INTERRUPTED, 0);
        return 1;
    }
    record(STAT, 0);
    return 0;
}

static _Noreturn void give_up(const char *missing);

/* In the mode statstale a `stat` that succeeds after the signal leaves EINTR in `errno`, as C
   allows. Records it, and gives up on a look that is made again and again. */
static void leaves_a_stale_errno(const char *path) {
    static int looks;
    const char *target = wanted.path;
    if (!mode_is("statstale") || !target || strncmp(path, target, strlen(target)) != 0 ||
        find(SIGNAL, 0) < 0) {
        return;
    }
    if (strcmp(path, target) == 0) {
        record(STAT, 0);
    } else if (strcmp(path + strlen(target), ".after") == 0) {
        record(AFTER_STAT, 0);
    } else {
        return;
    }
    if (__atomic_add_fetch(&looks, 1, __ATOMIC_SEQ_CST) > 20) {
        give_up("end to the looks at a file");
    }
    errno = EINTR;
}

int REPLACEMENT(stat)(const char *path, struct stat *out) {
    prepare();
    if (interrupts_the_stat(path)) {
        errno = EINTR;
        return -1;
    }
    int result = real_stat(path, out);
    if (result == 0) {
        leaves_a_stale_errno(path);
    }
    return result;
}

int REPLACEMENT(stat64)(const char *path, struct stat64 *out) {
    prepare();
    if (interrupts_the_stat(path)) {
        errno = EINTR;
        return -1;
    }
    int result = real_stat64(path, out);
    if (result == 0) {
        leaves_a_stale_errno(path);
    }
    return result;
}

#endif

static int entered_target;

static _Noreturn void give_up(const char *missing) {
    char line[128];
    int length = snprintf(line, sizeof line, "shim: gave up, no %s\n", missing);
    if (write(2, line, (size_t)length) != length) {
        _exit(99);
    }
    report();
    _exit(96);
}

#ifdef __linux__
static pid_t opener;

/* Whether the opener is in openat, which after ENTER is the open of the target. */
static int waits_in_the_open(void) {
    char path[64], text[256];
    snprintf(path, sizeof path, "/proc/self/task/%d/syscall", (int)opener);
    int fd = real_open(path, O_RDONLY);
    if (fd < 0) {
        give_up("readable procfs");
    }
    ssize_t length = read(fd, text, sizeof text - 1);
    close(fd);
    if (length <= 0) {
        give_up("readable procfs");
    }
    text[length] = 0;
    return atoi(text) == SYS_openat;
}

/* Sends the signal once the opener waits inside the open, after what the mode requires. */
static void *signal_when_blocked(void *unused) {
    int waited = 0;
    while (!__atomic_load_n(&entered_target, __ATOMIC_SEQ_CST) || !waits_in_the_open()) {
        pause_for(5);
        if (++waited > 4000) {
            give_up("blocked open");
        }
    }
    int enter = find(ENTER, 0);
    if (mode_is("rescue")) {
        int refused = find(ARM_REFUSED, 0);
        if (refused < 0 || refused > enter) {
            give_up("refused arm before the open");
        }
    }
    if (mode_is("rearm")) {
        int armed = find(ARM_OK, 0);
        int refused = armed < 0 ? -1 : find(ARM_REFUSED, armed);
        if (refused < 0 || refused > enter) {
            give_up("refused rearm before the open");
        }
    }
    record(SIGNAL, wanted.signo);
    syscall(SYS_tgkill, getpid(), opener, wanted.signo);
    return unused;
}

static void start_observer(void) {
    sigset_t all, before;
    pthread_t helper;
    opener = (pid_t)syscall(SYS_gettid);
    /* The helper takes no signal meant for the program. */
    sigfillset(&all);
    pthread_sigmask(SIG_SETMASK, &all, &before);
    if (pthread_create(&helper, NULL, signal_when_blocked, NULL) != 0) {
        _exit(97);
    }
    pthread_detach(helper);
    pthread_sigmask(SIG_SETMASK, &before, NULL);
}

#else
static void start_observer(void) { give_up("way to see that a thread waits in a call here"); }
#endif

/* Volatile, since a compiler may take `raise` never to call back into this file. */
static __thread volatile int raising;

static void raise_in_the_window(void) {
    record(SIGNAL, wanted.signo);
    raising = 1;
    raise(wanted.signo);
    raising = 0;
}

ssize_t REPLACEMENT(write)(int fd, const void *bytes, size_t length) {
    static ssize_t (*real)(int, const void *, size_t);
    if (!real) {
        real = (ssize_t (*)(int, const void *, size_t))SYSTEMS(write);
    }
    ssize_t result = real(fd, bytes, length);
    if (raising && length == 1 && *(const char *)bytes == 't') {
        record(RANG, 0);
        errno = EIO;
    }
    return result;
}
REPLACE(write);

/* Raises the signal, holds it back until the timer it armed has sent it again, and sets errno
   to ENOENT before letting that tick in. */
static void set_errno_as_a_tick_arrives(void) {
    sigset_t held, before, pending;
    raise_in_the_window();
    sigemptyset(&held);
    sigaddset(&held, wanted.signo);
    pthread_sigmask(SIG_BLOCK, &held, &before);
    for (int waited = 0;; waited++) {
        if (sigpending(&pending) == 0 && sigismember(&pending, wanted.signo) == 1) {
            break;
        }
        if (waited > 1000) {
            give_up("tick of the timer");
        }
        pause_for(5);
    }
    errno = ENOENT;
    pthread_sigmask(SIG_SETMASK, &before, NULL);
}

/* Returns nonzero when the call must fail, with errno set. */
static int in_the_window(const char *path) {
    static int seen;
    const char *target = wanted.path;
    if (!target || strncmp(path, target, strlen(target)) != 0) {
        return 0;
    }
    if (strcmp(path + strlen(target), ".after") == 0) {
        record(MARKER, 0);
        return 0;
    }
    if (strcmp(path, target) != 0 || !wanted.mode) {
        return 0;
    }
    if (__atomic_exchange_n(&seen, 1, __ATOMIC_SEQ_CST)) {
        record(RETRY, 0);
        return 0;
    }
    if (mode_is("enoent")) {
        raise_in_the_window();
        errno = ENOENT;
        return 1;
    }
    if (mode_is("failed")) {
        errno = ENOENT;
        raise_in_the_window();
        return 1;
    }
    if (mode_is("ticked")) {
        set_errno_as_a_tick_arrives();
        return 1;
    }
    if (mode_is("window") || mode_is("statfail") || mode_is("statslow") ||
        mode_is("statstale")) {
        raise_in_the_window();
        pause_for(100);
    } else {
        if (!mode_is("blocked")) {
            raise_in_the_window();
        }
        if (mode_is("rearm")) {
            for (int waited = 0; find(ARM_REFUSED, 0) < 0; waited++) {
                if (waited > 4000) {
                    give_up("refused rearm");
                }
                pause_for(5);
            }
        }
        start_observer();
    }
    record(ENTER, 0);
    __atomic_store_n(&entered_target, 1, __ATOMIC_SEQ_CST);
    return 0;
}

#define WRAP(name)                                                     \
    int REPLACEMENT(name)(const char *path, int flags, ...) {          \
        mode_t mode = 0;                                               \
        if (MAKES_A_FILE(flags)) {                                     \
            va_list rest;                                              \
            va_start(rest, flags);                                     \
            mode = (mode_t)va_arg(rest, int);                          \
            va_end(rest);                                              \
        }                                                              \
        prepare();                                                     \
        if (in_the_window(path)) {                                     \
            return -1;                                                 \
        }                                                              \
        return real_##name(path, flags, mode);                         \
    }                                                                  \
    REPLACE(name)

WRAP(open);
#ifdef __linux__
WRAP(open64);
#endif
