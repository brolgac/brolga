// What the launcher asks of the system. It returns 0, or -1 with `errno` set.

#ifdef __linux__

#include <signal.h>
#include <sys/prctl.h>

// The kernel ends the program when the supervising thread goes.
static int end_with_supervisor(void) {
    return prctl(PR_SET_PDEATHSIG, SIGKILL);
}

#else

// The test process arranges this before it starts the launcher.
static int end_with_supervisor(void) {
    return 0;
}

#endif
