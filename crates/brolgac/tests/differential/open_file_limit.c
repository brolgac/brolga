/* Prints the process's limits for open files on standard output as it exits. A built program cannot
   start another to ask, and macOS has no way to read the limits of a running process. */
#include <stdio.h>
#include <sys/resource.h>

__attribute__((destructor)) static void report(void) {
    struct rlimit files;
    if (getrlimit(RLIMIT_NOFILE, &files) == 0) {
        dprintf(1, "limits at exit: soft %llu, hard %llu\n", (unsigned long long)files.rlim_cur,
                (unsigned long long)files.rlim_max);
    }
}
