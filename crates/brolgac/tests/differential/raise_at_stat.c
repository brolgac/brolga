/* Raises SIGTERM once, inside the first stat of the path that RAISE_AT_STAT names, so the
   signal has arrived by the time that stat returns. */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>

#include "replace.h"

static int (*real_stat)(const char *, struct stat *);
static const char *marker;
static int raised;

__attribute__((constructor)) static void find(void) {
    real_stat = (int (*)(const char *, struct stat *))SYSTEMS(stat);
    marker = getenv("RAISE_AT_STAT");
}

int REPLACEMENT(stat)(const char *path, struct stat *out) {
    if (marker != NULL && !raised && strcmp(path, marker) == 0) {
        raised = 1;
        raise(SIGTERM);
    }
    return real_stat(path, out);
}
REPLACE(stat);
