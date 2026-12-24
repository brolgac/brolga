/* How a library that is loaded into a program puts its own functions in front of the system's.

   On Linux the library is named in LD_PRELOAD, and a function of the same name comes first. What
   the library calls by that name is its own function too, so it looks the system's up.

   On macOS it is named in DYLD_INSERT_LIBRARIES. A program there binds each call to the library
   that has it, so a table of pairs tells the loader what to call in its place. The library's own
   calls stay as they are.

     int REPLACEMENT(close)(int fd) { ... }   defines the function
     REPLACE(close);                          puts it in place, and follows the definition
     SYSTEMS(close)                           is the system's, as a `void *` */
#include <dlfcn.h>
#include <fcntl.h>
#include <unistd.h>

#ifdef __APPLE__
#define REPLACEMENT(name) replacement_##name
#define REPLACE(name)                                                                     \
    __attribute__((used, section("__DATA,__interpose"))) static const struct {            \
        const void *mine, *systems;                                                       \
    } pair_##name = {(const void *)replacement_##name, (const void *)name}
#define SYSTEMS(name) ((void *)name)
#else
#define REPLACEMENT(name) name
#define REPLACE(name) struct replaced_##name
#define SYSTEMS(name) dlsym(RTLD_NEXT, #name)
#endif

/* Whether an open with these flags takes a mode. */
#ifdef __APPLE__
#define MAKES_A_FILE(flags) ((flags) & O_CREAT)
#else
#define MAKES_A_FILE(flags) (((flags) & O_CREAT) || ((flags) & O_TMPFILE) == O_TMPFILE)
#endif

/* A pipe that a program started later doesn't get. macOS has no pipe2. */
__attribute__((unused)) static int private_pipe(int ends[2]) {
#ifdef __APPLE__
    return pipe(ends) != 0 || fcntl(ends[0], F_SETFD, FD_CLOEXEC) != 0 ||
                   fcntl(ends[1], F_SETFD, FD_CLOEXEC) != 0
               ? -1
               : 0;
#else
    return pipe2(ends, O_CLOEXEC);
#endif
}
