/* Makes chosen calls of renameat2 and statx fail, to test what a program says when an undo step
   or a look at a file fails. FAIL_RENAMEAT2="4,5" fails the fourth and fifth renameat2 call with
   EACCES, and FAIL_STATX="6" fails the sixth statx call with EIO. WAIT_RENAMEAT2_MISSING delays
   a chosen rename failure until that path has been removed. WAIT_RENAMEAT2_SOURCE names a source
   whose rename to a temporary name is held until a file exists: WAIT_RENAMEAT2_READY holds it
   before the rename, and WAIT_RENAMEAT2_DONE after the rename and before the program goes on. */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

static int wait_until_missing(const char *path) {
    if (!path) {
        return 1;
    }
    for (int i = 0; i < 10000; i++) {
        if (access(path, F_OK) < 0 && errno == ENOENT) {
            return 1;
        }
        usleep(1000);
    }
    return 0;
}

static int wait_until_present(const char *path) {
    for (int i = 0; i < 10000; i++) {
        if (access(path, F_OK) == 0) {
            return 1;
        }
        usleep(1000);
    }
    return 0;
}

static int listed(const char *list, int n) {
    while (list && *list) {
        char *end;
        long value = strtol(list, &end, 10);
        if (value == n) {
            return 1;
        }
        list = *end == ',' ? end + 1 : end;
        if (end == list && *end != ',') {
            break;
        }
    }
    return 0;
}

int renameat2(int old_dir, const char *old_name, int new_dir, const char *new_name, unsigned flags) {
    static int calls;
    static int (*real)(int, const char *, int, const char *, unsigned);
    if (!real) {
        real = (int (*)(int, const char *, int, const char *, unsigned))dlsym(RTLD_NEXT, "renameat2");
    }
    const char *source = getenv("WAIT_RENAMEAT2_SOURCE");
    const char *ready = getenv("WAIT_RENAMEAT2_READY");
    const char *done = getenv("WAIT_RENAMEAT2_DONE");
    int held = source && strcmp(old_name, source) == 0 && strncmp(new_name, ".brolga-tmp-", 12) == 0;
    if (held && ready && !wait_until_present(ready)) {
        errno = ETIMEDOUT;
        return -1;
    }
    if (listed(getenv("FAIL_RENAMEAT2"), ++calls)) {
        errno = wait_until_missing(getenv("WAIT_RENAMEAT2_MISSING")) ? EACCES : ETIMEDOUT;
        return -1;
    }
    int result = real(old_dir, old_name, new_dir, new_name, flags);
    if (held && done && result == 0 && !wait_until_present(done)) {
        errno = ETIMEDOUT;
        return -1;
    }
    return result;
}

int statx(int dir, const char *name, int flags, unsigned mask, void *out) {
    static int calls;
    static int (*real)(int, const char *, int, unsigned, void *);
    if (!real) {
        real = (int (*)(int, const char *, int, unsigned, void *))dlsym(RTLD_NEXT, "statx");
    }
    if (listed(getenv("FAIL_STATX"), ++calls)) {
        errno = EIO;
        return -1;
    }
    return real(dir, name, flags, mask, out);
}
