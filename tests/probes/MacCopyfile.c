/*
 * Facts for issue 526 that Java cannot show: what fcopyfile carries from one held descriptor to
 * another, among extended attributes and the ACL, and whether the order the runtime would copy in
 * keeps the mode, times and flags too.
 *
 * cc -o mac-copyfile MacCopyfile.c && ./mac-copyfile FOLDER
 *
 * It works in a new folder inside FOLDER, with a fresh folder in it for each way of copying, and
 * runs /bin/chmod there to write ACL entries. A line is "key = value". A line that starts with "#"
 * is detail.
 */
#include <copyfile.h>
#include <errno.h>
#include <fcntl.h>
#include <spawn.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/acl.h>
#include <sys/attr.h>
#include <sys/param.h>
#include <sys/stat.h>
#include <sys/time.h>
#include <sys/wait.h>
#include <sys/xattr.h>
#include <unistd.h>

extern char **environ;

#define MODIFIED 981173106
#define CREATED 915148800
#define MODE 0751

static char root[PATH_MAX];

static const struct {
    const char *label;
    const char *name;
} attributes[] = {
    {"note", "org.example.note"},           {"never", "org.example.never#N"},
    {"quarantine", "com.apple.quarantine"}, {"finderinfo", "com.apple.FinderInfo"},
    {"resourcefork", "com.apple.ResourceFork"}, {"onlink", "org.example.onlink"},
};

/* What a source can be given. The attributes come first, so that their bits match the table. */
enum {
    ATTRIBUTES = sizeof attributes / sizeof *attributes,
    ONLINK = 5,
    ACL = ATTRIBUTES,
    PERMISSIONS,
    TIME_MODIFIED,
    TIME_CREATED,
    FLAGS
};

/* What was tried on the current source, and what the source then held. */
static unsigned attempted, given;

static void say(const char *value, const char *format, ...) {
    va_list arguments;
    va_start(arguments, format);
    vprintf(format, arguments);
    va_end(arguments);
    printf(" = %s\n", value);
}

/* "errno N (text)", for the number saved right after the call that failed. */
static const char *failure(int number) {
    static char text[128];
    snprintf(text, sizeof text, "errno %d (%s)", number, strerror(number));
    return text;
}

/* Records "ok" or the error of the call that returned code. Call it with that call as argument. */
static void outcome(long code, const char *format, ...) {
    int number = errno;
    va_list arguments;
    va_start(arguments, format);
    vprintf(format, arguments);
    va_end(arguments);
    printf(" = %s\n", code >= 0 ? "ok" : failure(number));
}

/* The errno of a failed call, or 0. Call it with that call as argument. */
static int error_of(long code) {
    return code < 0 ? errno : 0;
}

static int fresh(void) {
    attempted = given = 0;
    static int count;
    char name[32];
    snprintf(name, sizeof name, "d%d", ++count);
    return chdir(root) == 0 && mkdir(name, 0700) == 0 && chdir(name) == 0;
}

static int empty_file(const char *path) {
    int fd = open(path, O_WRONLY | O_CREAT | O_EXCL, 0600);
    return fd >= 0 && close(fd) == 0;
}

static int add_entry(const char *path, const char *entry) {
    char *arguments[] = {"/bin/chmod", "+a", (char *)entry, (char *)path, NULL};
    pid_t child;
    int status = -1;
    fflush(stdout);
    if (posix_spawn(&child, arguments[0], NULL, NULL, arguments, environ) == 0) {
        waitpid(child, &status, 0);
    }
    return status == 0;
}

/* The ACL as text, "" when there is none, or NULL with errno set when it cannot be read. */
static char *acl_of(int fd, int *entries) {
    *entries = 0;
    errno = 0;
    acl_t acl = acl_get_fd_np(fd, ACL_TYPE_EXTENDED);
    if (acl == NULL) {
        return errno == ENOENT ? strdup("") : NULL;
    }
    acl_entry_t entry;
    for (int which = ACL_FIRST_ENTRY; acl_get_entry(acl, which, &entry) == 0; which = ACL_NEXT_ENTRY) {
        (*entries)++;
    }
    ssize_t length;
    char *text = acl_to_text(acl, &length);
    char *copy = text == NULL ? NULL : strdup(text);
    if (text != NULL) {
        acl_free(text);
    }
    acl_free(acl);
    return copy;
}

static int tried(int what) {
    return (attempted & (1u << what)) != 0;
}

static int held(int what) {
    return (given & (1u << what)) != 0;
}

/* Notes one thing as tried, and as given when the call succeeded and a readback shows it. */
static void gave(const char *way, const char *what, int bit, int error, int shows) {
    attempted |= 1u << bit;
    if (error != 0) {
        say(failure(error), "%s.setup.%s", way, what);
    } else if (!shows) {
        say("not as given", "%s.setup.%s", way, what);
    } else {
        given |= 1u << bit;
    }
}

/* One attribute of the source against the same one of the target. */
static void compare_attribute(const char *way, int in, int out, int i) {
    static char from_value[8192], to_value[8192];
    ssize_t had = fgetxattr(in, attributes[i].name, from_value, sizeof from_value, 0, 0);
    int had_error = error_of(had);
    ssize_t has = fgetxattr(out, attributes[i].name, to_value, sizeof to_value, 0, 0);
    int has_error = error_of(has);
    const char *value;
    if (has_error != 0 && has_error != ENOATTR) {
        value = failure(has_error);
    } else if (had_error != 0 && had_error != ENOATTR) {
        value = failure(had_error);
    } else if (!held(i)) {
        value = has < 0 ? (tried(i) ? "setup failed" : NULL) : "added";
    } else if (has < 0) {
        value = "lost";
    } else {
        value = had == has && memcmp(from_value, to_value, (size_t)had) == 0 ? "same" : "changed";
    }
    if (value != NULL) {
        say(value, "%s.xattr.%s", way, attributes[i].label);
    }
}

static const char *time_relation(struct timespec after, struct timespec before) {
    if (after.tv_sec == before.tv_sec && after.tv_nsec == before.tv_nsec) {
        return "same";
    }
    return llabs((long long)after.tv_sec - (long long)before.tv_sec) < 2 ? "rounded" : "new";
}

static void compare_acl(const char *way, int in, int out) {
    int had, has;
    char *source = acl_of(in, &had);
    int source_error = errno;
    char *target = acl_of(out, &has);
    int target_error = errno;
    if (source == NULL || target == NULL) {
        say(failure(source == NULL ? source_error : target_error), "%s.acl", way);
    } else {
        if (tried(ACL)) {
            say(!held(ACL) ? "setup failed"
                : *target == 0 ? "lost"
                : strcmp(source, target) == 0 ? "same"
                                              : "changed",
                "%s.acl", way);
        }
        printf("%s.acl-entries = %d\n", way, has);
    }
    free(source);
    free(target);
}

/* What the target of one way of copying holds, compared with what the source was given. */
static void compare(const char *way, const char *source, const char *target) {
    struct stat from, to;
    int in = open(source, O_SYMLINK | O_CLOEXEC);
    int out = open(target, O_SYMLINK | O_CLOEXEC);
    if (in < 0 || out < 0 || fstat(in, &from) != 0 || fstat(out, &to) != 0) {
        outcome(-1, "%s.compare", way);
        return;
    }
    for (int i = 0; i < ATTRIBUTES; i++) {
        compare_attribute(way, in, out, i);
    }
    compare_acl(way, in, out);
    if (held(FLAGS)) {
        printf("%s.source-flags = 0x%x\n", way, (unsigned)from.st_flags);
        printf("%s.flags = 0x%x\n", way, (unsigned)to.st_flags);
    } else if (tried(FLAGS)) {
        say("setup failed", "%s.flags", way);
    }
    if (held(PERMISSIONS)) {
        printf("%s.mode = %o\n", way, (unsigned)(to.st_mode & 07777));
    } else if (tried(PERMISSIONS)) {
        say("setup failed", "%s.mode", way);
    }
    if (tried(TIME_MODIFIED)) {
        say(held(TIME_MODIFIED) ? time_relation(to.st_mtimespec, from.st_mtimespec) : "setup failed",
            "%s.modified", way);
    }
    if (tried(TIME_CREATED)) {
        say(held(TIME_CREATED) ? time_relation(to.st_birthtimespec, from.st_birthtimespec) : "setup failed",
            "%s.created", way);
    }
    close(in);
    close(out);
}

static int set_created(int fd, struct timespec time) {
    struct attrlist wanted;
    memset(&wanted, 0, sizeof wanted);
    wanted.bitmapcount = ATTR_BIT_MAP_COUNT;
    wanted.commonattr = ATTR_CMN_CRTIME;
    return fsetattrlist(fd, &wanted, &time, sizeof time, 0);
}

/*
 * Extended attributes, an ACL, a mode, flags and two different old times on a new file or folder.
 * What the volume refuses is recorded, and not compared.
 */
static void decorate(const char *way, const char *path, int folder, unsigned flags) {
    static char resource[5000], back[5000];
    for (size_t i = 0; i < sizeof resource; i++) {
        resource[i] = (char)(i * 7 % 251);
    }
    char finder[32] = "AAAAAAAA";
    const struct {
        const void *value;
        size_t size;
    } values[] = {
        {"note", 4},
        {"note", 4},
        {"0081;00000000;Probe;", 20},
        {finder, sizeof finder},
        {resource, sizeof resource},
    };
    int fd = open(path, O_RDONLY);
    for (int i = 0; i < 5; i++) {
        if (folder && i == 4) {
            continue;
        }
        int error = error_of(fsetxattr(fd, attributes[i].name, values[i].value, values[i].size, 0, 0));
        int shows = error == 0
                    && fgetxattr(fd, attributes[i].name, back, sizeof back, 0, 0) == (ssize_t)values[i].size
                    && memcmp(back, values[i].value, values[i].size) == 0;
        gave(way, attributes[i].label, i, error, shows);
    }

    int added = add_entry(path, "everyone deny chown");
    int entries;
    char *acl = acl_of(fd, &entries);
    gave(way, "acl", ACL, 0, added && acl != NULL && strstr(acl, "deny") != NULL);
    free(acl);

    struct stat st;
    int error = error_of(chmod(path, MODE));
    gave(way, "mode", PERMISSIONS, error, stat(path, &st) == 0 && (st.st_mode & 07777) == MODE);
    struct timeval modified[2] = {{MODIFIED, 123456}, {MODIFIED, 123456}};
    error = error_of(utimes(path, modified));
    gave(way, "modified", TIME_MODIFIED, error, stat(path, &st) == 0 && st.st_mtimespec.tv_sec == MODIFIED);
    struct timespec created = {CREATED, 500000000};
    error = error_of(set_created(fd, created));
    gave(way, "created", TIME_CREATED, error, stat(path, &st) == 0 && st.st_birthtimespec.tv_sec == CREATED);
    if (flags != 0) {
        error = error_of(fchflags(fd, flags));
        gave(way, "flags", FLAGS, error, stat(path, &st) == 0 && (st.st_flags & flags) == flags);
    }
    close(fd);
}

/* Opens what it can, because a copy that writes attributes needs no write access to the data. */
static int open_target(const char *target) {
    int fd = open(target, O_RDWR | O_CLOEXEC);
    return fd < 0 ? open(target, O_RDONLY | O_CLOEXEC) : fd;
}

static void copy(const char *way, const char *source, const char *target, copyfile_flags_t what) {
    int in = open(source, O_RDONLY | O_CLOEXEC);
    int out = open_target(target);
    if (in < 0 || out < 0) {
        say("failed", "%s.setup", way);
    } else {
        outcome(fcopyfile(in, out, NULL, what), "%s.result", way);
        compare(way, source, target);
    }
    close(in);
    close(out);
}

/* A decorated source and an empty target in a fresh folder. */
static int pair(const char *way, unsigned flags) {
    if (!fresh() || !empty_file("source") || !empty_file("target")) {
        say("failed", "%s.setup", way);
        return 0;
    }
    decorate(way, "source", 0, flags);
    return 1;
}

/* The order the runtime would copy in, each step recorded, then the rename into place. */
static void staged(void) {
    const char *way = "staged";
    if (!pair(way, UF_HIDDEN | UF_NODUMP)) {
        return;
    }
    int in = open("source", O_RDONLY | O_CLOEXEC);
    int out = open("target", O_RDWR | O_CLOEXEC);
    struct stat from;
    if (in < 0 || out < 0 || fstat(in, &from) != 0) {
        say("failed", "%s.setup", way);
        return;
    }
    outcome(fchmod(out, from.st_mode & 07777), "staged.step.fchmod");
    outcome(fcopyfile(in, out, NULL, COPYFILE_XATTR), "staged.step.xattr");
    struct timespec times[2] = {from.st_atimespec, from.st_mtimespec};
    outcome(futimens(out, times), "staged.step.futimens");
    outcome(set_created(out, from.st_birthtimespec), "staged.step.created");
    outcome(fcopyfile(in, out, NULL, COPYFILE_ACL), "staged.step.acl");
    outcome(fchflags(out, from.st_flags & (UF_HIDDEN | UF_NODUMP)), "staged.step.flags");
    close(in);
    close(out);
    int code = rename("target", "renamed");
    outcome(code, "staged.step.rename");
    compare(way, "source", code == 0 ? "renamed" : "target");
}

/* A target that already holds entries inherited from its folder. */
static void inherited(void) {
    const char *way = "inherit";
    if (!fresh() || !empty_file("source") || mkdir("heir", 0700) != 0
        || !add_entry("heir", "everyone allow list,search,add_file,delete_child,file_inherit,directory_inherit")
        || !empty_file("heir/bare") || !empty_file("heir/target")) {
        say("failed", "%s.setup", way);
        return;
    }
    decorate(way, "source", 0, 0);
    int fd = open("heir/bare", O_RDONLY);
    int entries;
    char *acl = fd < 0 ? NULL : acl_of(fd, &entries);
    if (acl == NULL) {
        outcome(-1, "inherit.new-file-entries");
    } else {
        printf("inherit.new-file-entries = %d\n", entries);
    }
    free(acl);
    close(fd);
    copy(way, "source", "heir/target", COPYFILE_ACL);
}

static void folders(void) {
    const char *way = "folder";
    if (!fresh() || mkdir("source", 0700) != 0 || mkdir("target", 0700) != 0) {
        say("failed", "%s.setup", way);
        return;
    }
    decorate(way, "source", 1, UF_HIDDEN);
    int in = open("source", O_RDONLY | O_CLOEXEC);
    int out = open("target", O_RDONLY | O_CLOEXEC);
    outcome(fcopyfile(in, out, NULL, COPYFILE_XATTR | COPYFILE_ACL), "%s.result", way);
    close(in);
    close(out);
    compare(way, "source", "target");
}

static void links(void) {
    const char *way = "link";
    if (!fresh() || !empty_file("file") || symlink("file", "source") != 0 || symlink("file", "target") != 0) {
        say("failed", "%s.setup", way);
        return;
    }
    int in = open("source", O_SYMLINK);
    int out = open("target", O_SYMLINK);
    if (in < 0 || out < 0) {
        outcome(-1, "%s.setup", way);
        return;
    }
    char back[8];
    int error = error_of(fsetxattr(in, attributes[ONLINK].name, "x", 1, 0, 0));
    gave(way, "onlink", ONLINK, error, fgetxattr(in, attributes[ONLINK].name, back, sizeof back, 0, 0) == 1);
    outcome(fcopyfile(in, out, NULL, COPYFILE_XATTR | COPYFILE_ACL), "%s.result", way);
    close(in);
    close(out);
    compare(way, "source", "target");
}

int main(int argc, char **argv) {
    if (argc != 2) {
        fprintf(stderr, "usage: mac-copyfile FOLDER\n");
        return 2;
    }
    setvbuf(stdout, NULL, _IOLBF, 0);
    snprintf(root, sizeof root, "%s/aXXXXXX", argv[1]);
    if (mkdtemp(root) == NULL || chdir(root) != 0) {
        perror("work folder");
        return 1;
    }

    if (pair("xattr", UF_HIDDEN | UF_NODUMP)) {
        copy("xattr", "source", "target", COPYFILE_XATTR);
    }
    if (pair("acl", UF_HIDDEN | UF_NODUMP)) {
        copy("acl", "source", "target", COPYFILE_ACL);
    }
    staged();
    inherited();
    folders();
    links();
    return 0;
}
