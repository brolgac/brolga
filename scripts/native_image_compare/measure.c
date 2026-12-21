/*
 * Runs a command WARMUP + RUNS times and appends one JSON line per measured run to JSON_FILE:
 * wall, user and system seconds, peak resident set size, and exit status. The resource figures
 * come from wait4, so they cover the command and every descendant it waited for; the peak is
 * that of the largest single process. Each run's stdout replaces STDOUT_FILE.
 *
 * Built static by scripts/native_image_compare.py, so the same binary runs on the host and in
 * any container.
 *
 * usage: measure WARMUP RUNS STDOUT_FILE JSON_FILE command [args...]
 * Exits 0 when every run exits 0, otherwise 1 after the first failing run.
 */
#define _GNU_SOURCE
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/resource.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

static double now(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec + t.tv_nsec / 1e9;
}

static double seconds(struct timeval t) {
    return t.tv_sec + t.tv_usec / 1e6;
}

int main(int argc, char **argv) {
    if (argc < 6) {
        fprintf(stderr, "usage: measure WARMUP RUNS STDOUT_FILE JSON_FILE command [args...]\n");
        return 2;
    }
    int warmup = atoi(argv[1]);
    int runs = atoi(argv[2]);
    const char *stdout_path = argv[3];
    FILE *json = fopen(argv[4], "a");
    if (json == NULL) {
        perror(argv[4]);
        return 2;
    }

    for (int i = 0; i < warmup + runs; i++) {
        double start = now();
        pid_t pid = fork();
        if (pid < 0) {
            perror("fork");
            return 2;
        }
        if (pid == 0) {
            int fd = open(stdout_path, O_WRONLY | O_CREAT | O_TRUNC, 0644);
            if (fd < 0 || dup2(fd, STDOUT_FILENO) < 0) {
                perror(stdout_path);
                _exit(127);
            }
            close(fd);
            execvp(argv[5], &argv[5]);
            perror(argv[5]);
            _exit(127);
        }
        int status;
        struct rusage usage;
        if (wait4(pid, &status, 0, &usage) < 0) {
            perror("wait4");
            return 2;
        }
        double wall = now() - start;
        int code = WIFEXITED(status) ? WEXITSTATUS(status) : 128 + WTERMSIG(status);
        if (i >= warmup || code != 0) {
            fprintf(json, "{\"wall\": %.6f, \"user\": %.6f, \"sys\": %.6f, \"maxrss_kb\": %ld, \"status\": %d}\n",
                    wall, seconds(usage.ru_utime), seconds(usage.ru_stime), usage.ru_maxrss, code);
            fflush(json);
        }
        if (code != 0) {
            return 1;
        }
    }
    return 0;
}
