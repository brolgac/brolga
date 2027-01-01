// Preloaded into a client under tests/tls/limbo.py: stops the wall clock at the instant in the
// file TLS_CLOCK names, in nanoseconds since 1970, which the peer rewrites between cases. A zero
// and every other clock are left alone.
#define _GNU_SOURCE
#include "../../crates/brolgac/tests/differential/replace.h"
#include <fcntl.h>
#include <stdint.h>
#include <stdlib.h>
#include <sys/mman.h>
#include <sys/time.h>
#include <time.h>
#include <unistd.h>

static volatile int64_t *instant;
static int (*real_clock)(clockid_t, struct timespec *);

__attribute__((constructor)) static void start(void) {
    real_clock = (int (*)(clockid_t, struct timespec *))SYSTEMS(clock_gettime);
    const char *path = getenv("TLS_CLOCK");
    if (!path) return;
    int file = open(path, O_RDONLY | O_CLOEXEC);
    if (file < 0) abort();
    void *map = mmap(NULL, sizeof *instant, PROT_READ, MAP_SHARED, file, 0);
    if (map == MAP_FAILED) abort();
    close(file);
    instant = map;
}

int REPLACEMENT(clock_gettime)(clockid_t clock, struct timespec *now) {
    if (!real_clock) start();
    int result = real_clock(clock, now);
    int wall = clock == CLOCK_REALTIME;
#ifdef CLOCK_REALTIME_COARSE
    wall |= clock == CLOCK_REALTIME_COARSE;
#endif
    if (result == 0 && instant && *instant && wall) {
        int64_t at = *instant;
        // Floor, so that an instant before 1970 keeps the nanoseconds positive.
        int64_t seconds = at / 1000000000 - (at % 1000000000 < 0);
        now->tv_sec = seconds;
        now->tv_nsec = at - seconds * 1000000000;
    }
    return result;
}

int REPLACEMENT(gettimeofday)(struct timeval *restrict now, void *restrict zone) {
    (void)zone;
    struct timespec precise;
    if (REPLACEMENT(clock_gettime)(CLOCK_REALTIME, &precise) != 0) return -1;
    now->tv_sec = precise.tv_sec;
    now->tv_usec = precise.tv_nsec / 1000;
    return 0;
}

time_t REPLACEMENT(time)(time_t *out) {
    struct timespec precise;
    if (REPLACEMENT(clock_gettime)(CLOCK_REALTIME, &precise) != 0) return (time_t)-1;
    if (out) *out = precise.tv_sec;
    return precise.tv_sec;
}

REPLACE(clock_gettime);
REPLACE(gettimeofday);
REPLACE(time);
