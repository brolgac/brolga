#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/resource.h>
#include <sys/time.h>
#include <unistd.h>

enum { LAUNCH_FAILED = 125 };

static int fail(const char *call) {
    int error = errno;
    fprintf(stderr, "brolgac fixture launcher: %s: %s\n", call, strerror(error));
    return LAUNCH_FAILED;
}

static unsigned long long count(const char *text) {
    char *end;
    errno = 0;
    unsigned long long number = strtoull(text, &end, 10);
    if (errno || *text < '0' || *text > '9' || *end) {
        errno = EINVAL;
        exit(fail("invalid limit"));
    }
    return number;
}

int main(int argc, char **argv) {
    if (argc < 5) {
        errno = EINVAL;
        return fail("missing program or limits");
    }

    // `PR_SET_PDEATHSIG` is Linux's, so this file builds only there.
    //
    // The program leads its own process group, so a signal to the test run's group misses it.
    // The kernel ends it instead when the supervising thread goes.
    if (prctl(PR_SET_PDEATHSIG, SIGKILL) != 0) {
        return fail("prctl");
    }

    // A program starts with the default action for the signals a test sends, whatever started
    // the test run. A run started in the background by a shell without job control inherits
    // SIGINT and SIGQUIT as ignored, which a program would keep through the exec below.
    // A test of the file size limit needs SIGXFSZ the same way.
    const int stopping[] = { SIGHUP, SIGINT, SIGQUIT, SIGTERM, SIGXFSZ };
    for (size_t i = 0; i < sizeof stopping / sizeof stopping[0]; i++) {
        if (signal(stopping[i], SIG_DFL) == SIG_ERR) {
            return fail("signal");
        }
    }

    const char *cgroup_procs = argv[1];
    if (*cgroup_procs) {
        int procs = open(cgroup_procs, O_WRONLY | O_CLOEXEC);
        if (procs == -1 || write(procs, "0", 1) != 1 || close(procs) != 0) {
            return fail("join fixture cgroup");
        }
    }

    unsigned long long address_space = count(argv[2]);
    if (address_space) {
        struct rlimit limit;
        if (getrlimit(RLIMIT_AS, &limit) != 0) {
            return fail("getrlimit");
        }
        if (limit.rlim_cur > address_space) {
            limit.rlim_cur = address_space;
        }
        if (limit.rlim_max > address_space) {
            limit.rlim_max = address_space;
        }
        if (setrlimit(RLIMIT_AS, &limit) != 0) {
            return fail("setrlimit");
        }
    }

    // The kernel counts the whole process's CPU time, so the limit holds however loaded the
    // machine is, and it survives the exec below.
    unsigned long long micros = count(argv[3]);
    if (!micros) {
        errno = EINVAL;
        return fail("missing CPU limit");
    }
    struct itimerval timer = {
        .it_value = { .tv_sec = micros / 1000000, .tv_usec = micros % 1000000 },
    };
    if (setitimer(ITIMER_PROF, &timer, NULL) != 0) {
        return fail("setitimer");
    }

    // A byte on the captured stderr lets the monitor distinguish this image from
    // the address space briefly inherited from the test harness.
    const char ready = 0;
    if (write(STDERR_FILENO, &ready, 1) != 1) {
        return fail("signal readiness");
    }
    execvp(argv[4], &argv[4]);
    return fail("execvp");
}
