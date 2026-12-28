/* Has readdir return the name "twice" two times, as a directory may while its entries change. */
#define _GNU_SOURCE
#include <dirent.h>
#include <string.h>

#include "replace.h"

/* The entry to return again, which stays valid until the system's next readdir on the stream. */
static __thread DIR *held_dir;
static __thread void *held;

#define TWICE(name, entry)                                                                \
    struct entry *REPLACEMENT(name)(DIR *dir) {                                           \
        if (held != NULL && held_dir == dir) {                                            \
            struct entry *again = held;                                                   \
            held = NULL;                                                                  \
            return again;                                                                 \
        }                                                                                 \
        struct entry *next = ((struct entry * (*)(DIR *)) SYSTEMS(name))(dir);            \
        if (next != NULL && strcmp(next->d_name, "twice") == 0) {                         \
            held_dir = dir;                                                               \
            held = next;                                                                  \
        }                                                                                 \
        return next;                                                                      \
    }                                                                                     \
    REPLACE(name)

TWICE(readdir, dirent);
#ifdef __linux__
TWICE(readdir64, dirent64);
#endif
