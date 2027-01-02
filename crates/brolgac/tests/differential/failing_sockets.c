/* Preloaded: a file in the working directory makes closing a socket or making one fail. */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <unistd.h>

int close(int fd) {
    int (*real)(int) = (int (*)(int))dlsym(RTLD_NEXT, "close");
    struct stat status;
    int fails = access("fail_close", F_OK) == 0 && fstat(fd, &status) == 0 &&
                S_ISSOCK(status.st_mode);
    int result = real(fd);
    if (fails) {
        errno = EIO;
        return -1;
    }
    return result;
}

int socket(int domain, int type, int protocol) {
    int (*real)(int, int, int) = (int (*)(int, int, int))dlsym(RTLD_NEXT, "socket");
    if (access("fail_socket", F_OK) == 0 && (domain == AF_INET || domain == AF_INET6)) {
        errno = EMFILE;
        return -1;
    }
    return real(domain, type, protocol);
}
