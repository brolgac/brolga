// Stands in for strace on macOS, for the probes that need a system call to be slow or to fail.
// scripts/release_probes.py loads it with DYLD_INSERT_LIBRARIES into the JVM and the built program.
//
//   PROBE_SLOW_UNLINK   removing any file of this folder waits for three seconds first
//   PROBE_FAIL_LISTING  reading this folder fails with EIO after its last entry
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/param.h>
#include <unistd.h>

#define REPLACE(ours, theirs)                                                                      \
    __attribute__((used, section("__DATA,__interpose"))) static const void *const pair_##theirs[2] = \
        {(const void *)ours, (const void *)theirs}

static int is(const char *variable, const char *path) {
    const char *wanted = getenv(variable);
    return wanted != NULL && strcmp(wanted, path) == 0;
}

static int slow_unlinkat(int folder, const char *name, int flags) {
    char path[2 * MAXPATHLEN] = "";
    if (name[0] != '/' && folder != AT_FDCWD && fcntl(folder, F_GETPATH, path) == 0)
        strlcat(path, "/", sizeof path);
    strlcat(path, name, sizeof path);
    char *end = strrchr(path, '/');
    if (end != NULL) *end = '\0';
    if (is("PROBE_SLOW_UNLINK", path)) sleep(3);
    return unlinkat(folder, name, flags);
}

static int slow_unlink(const char *path) { return slow_unlinkat(AT_FDCWD, path, 0); }

static struct dirent *failing_readdir(DIR *folder) {
    struct dirent *entry = readdir(folder);
    if (entry == NULL && getenv("PROBE_FAIL_LISTING") != NULL) {
        char path[MAXPATHLEN];
        int error = errno;
        int found = fcntl(dirfd(folder), F_GETPATH, path) == 0 && is("PROBE_FAIL_LISTING", path);
        errno = found ? EIO : error;
    }
    return entry;
}

REPLACE(slow_unlinkat, unlinkat);
REPLACE(slow_unlink, unlink);
REPLACE(failing_readdir, readdir);
