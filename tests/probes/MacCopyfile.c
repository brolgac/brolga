/*
 * Facts for issue 526 that Java cannot show: what fcopyfile carries from one held descriptor to
 * another, among extended attributes, the ACL, flags, mode and times, and whether the order the
 * runtime would use works.
 *
 * cc -o mac-copyfile MacCopyfile.c && ./mac-copyfile FOLDER
 *
 * It works in a new folder inside FOLDER, with a fresh folder in it for each way of copying, and
 * runs /bin/chmod there to write ACL entries. A line is "key = value". A line that starts with "#"
 * is detail for the private log.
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

static char root[PATH_MAX];

/* A bit for each attribute the current source was given. */
static unsigned given;

static const struct {
    const char *label;
    const char *name;
} attributes[] = {
    {"note", "org.example.note"},           {"never", "org.example.never#N"},
    {"quarantine", "com.apple.quarantine"}, {"finderinfo", "com.apple.FinderInfo"},
    {"resourcefork", "com.apple.ResourceFork"}, {"onlink", "org.example.onlink"},
};
enum { ATTRIBUTES = sizeof attributes / sizeof *attributes, ONLINK = 5 };

static const char *errname(int number) {
    static const struct {
        int number;
        const char *name;
    } names[] = {
        {EPERM, "EPERM"},     {ENOENT, "ENOENT"}, {EIO, "EIO"},         {EBADF, "EBADF"},
        {EACCES, "EACCES"},   {EEXIST, "EEXIST"}, {ENOTDIR, "ENOTDIR"}, {EISDIR, "EISDIR"},
        {EINVAL, "EINVAL"},   {ENOSPC, "ENOSPC"}, {EROFS, "EROFS"},     {ERANGE, "ERANGE"},
        {ENOTSUP, "ENOTSUP"}, {EOPNOTSUPP, "EOPNOTSUPP"},
    };
    for (size_t i = 0; i < sizeof names / sizeof *names; i++) {
        if (names[i].number == number) {
            return names[i].name;
        }
    }
    return "E-other";
}

static void say(const char *value, const char *format, ...) {
    va_list arguments;
    va_start(arguments, format);
    vprintf(format, arguments);
    va_end(arguments);
    printf(" = %s\n", value);
}

/* Records "ok" or the error of the call that returned code. Call it with that call as argument. */
static void outcome(long code, const char *format, ...) {
    int number = errno;
    va_list arguments;
    va_start(arguments, format);
    vprintf(format, arguments);
    va_end(arguments);
    printf(" = %s\n", code >= 0 ? "ok" : errname(number));
    if (code < 0) {
        printf("# errno %d %s\n", number, strerror(number));
    }
}

static int fresh(void) {
    given = 0;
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

/* The ACL as text, "" when there is none, or NULL when it cannot be read. */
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

/* An attribute's bytes. The length is -1 when there is no such attribute. */
static ssize_t value_of(int fd, const char *name, char *into, size_t room) {
    return fgetxattr(fd, name, into, room, 0, 0);
}

static const char *time_relation(struct timespec after, struct timespec before) {
    if (after.tv_sec == before.tv_sec && after.tv_nsec == before.tv_nsec) {
        return "same";
    }
    return llabs((long long)after.tv_sec - (long long)before.tv_sec) < 2 ? "rounded" : "new";
}

/* What the target of one way of copying holds, compared with the source. */
static void compare(const char *way, const char *source, const char *target) {
    static char from_value[8192], to_value[8192];
    struct stat from, to;
    int in = open(source, O_SYMLINK | O_CLOEXEC);
    int out = open(target, O_SYMLINK | O_CLOEXEC);
    if (in < 0 || out < 0 || fstat(in, &from) != 0 || fstat(out, &to) != 0) {
        outcome(-1, "%s.compare", way);
        return;
    }
    for (int i = 0; i < ATTRIBUTES; i++) {
        ssize_t had = value_of(in, attributes[i].name, from_value, sizeof from_value);
        ssize_t has = value_of(out, attributes[i].name, to_value, sizeof to_value);
        int expected = (given & (1u << i)) != 0;
        const char *value = had < 0 ? (expected ? "unreadable" : has < 0 ? NULL : "added")
                            : has < 0 ? "lost"
                            : had == has && memcmp(from_value, to_value, (size_t)had) == 0 ? "same"
                                                                                           : "changed";
        if (value != NULL) {
            say(value, "%s.xattr.%s", way, attributes[i].label);
        }
    }
    int had, has;
    char *source_acl = acl_of(in, &had);
    char *target_acl = acl_of(out, &has);
    const char *value = source_acl == NULL || target_acl == NULL ? "unreadable"
                        : *source_acl == 0 ? (*target_acl == 0 ? "none-at-source" : "added")
                        : *target_acl == 0 ? "lost"
                        : strcmp(source_acl, target_acl) == 0 ? "same"
                                                              : "changed";
    say(value, "%s.acl", way);
    printf("%s.acl-entries = %d\n", way, has);
    free(source_acl);
    free(target_acl);
    printf("%s.source-flags = 0x%x\n", way, (unsigned)from.st_flags);
    printf("%s.flags = 0x%x\n", way, (unsigned)to.st_flags);
    printf("%s.source-mode = %o\n", way, (unsigned)(from.st_mode & 07777));
    printf("%s.mode = %o\n", way, (unsigned)(to.st_mode & 07777));
    say(time_relation(to.st_mtimespec, from.st_mtimespec), "%s.modified", way);
    say(time_relation(to.st_birthtimespec, from.st_birthtimespec), "%s.created", way);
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
 * What the volume refuses is recorded and left off.
 */
static void decorate(const char *way, const char *path, int folder, unsigned flags) {
    static char resource[5000];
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
        if (fsetxattr(fd, attributes[i].name, values[i].value, values[i].size, 0, 0) != 0) {
            outcome(-1, "%s.setup.%s", way, attributes[i].label);
        } else {
            given |= 1u << i;
        }
    }
    if (!add_entry(path, "everyone deny chown")) {
        say("failed", "%s.setup.acl", way);
    }
    if (chmod(path, 0751) != 0) {
        outcome(-1, "%s.setup.mode", way);
    }
    struct timeval modified[2] = {{MODIFIED, 123456}, {MODIFIED, 123456}};
    if (utimes(path, modified) != 0) {
        outcome(-1, "%s.setup.modified", way);
    }
    struct timespec created = {CREATED, 500000000};
    if (set_created(fd, created) != 0) {
        outcome(-1, "%s.setup.created", way);
    }
    if (fchflags(fd, flags) != 0) {
        outcome(-1, "%s.setup.flags", way);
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

/* A source with a locking flag: whether the flag travels, and whether the copy can still move. */
static void locking(const char *way, unsigned flag) {
    if (!pair(way, flag)) {
        return;
    }
    copy(way, "source", "target", COPYFILE_METADATA);
    outcome(rename("target", "renamed"), "%s.rename-the-copy", way);
    chflags("source", 0);
    chflags("target", 0);
    chflags("renamed", 0);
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
    free(acl_of(fd, &entries));
    printf("inherit.new-file-entries = %d\n", entries);
    close(fd);
    copy(way, "source", "heir/target", COPYFILE_ACL);
}

static void existing(void) {
    const char *way = "existing";
    if (!pair(way, 0)) {
        return;
    }
    int fd = open("target", O_RDONLY);
    int set = fsetxattr(fd, "org.example.own", "own", 3, 0, 0);
    if (set != 0) {
        outcome(set, "%s.setup", way);
        close(fd);
        return;
    }
    close(fd);
    copy(way, "source", "target", COPYFILE_XATTR);
    char value[8];
    fd = open("target", O_RDONLY);
    say(value_of(fd, "org.example.own", value, sizeof value) == 3 ? "yes" : "no", "%s.own-kept", way);
    close(fd);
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
    outcome(fcopyfile(in, out, NULL, COPYFILE_METADATA), "%s.result", way);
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
    int set = fsetxattr(in, "org.example.onlink", "x", 1, 0, 0);
    outcome(set, "%s.setxattr", way);
    given = set == 0 ? 1u << ONLINK : 0;
    outcome(fcopyfile(in, out, NULL, COPYFILE_METADATA), "%s.result", way);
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

    const struct {
        const char *way;
        copyfile_flags_t what;
    } ways[] = {
        {"xattr", COPYFILE_XATTR},
        {"acl", COPYFILE_ACL},
        {"stat", COPYFILE_STAT},
        {"metadata", COPYFILE_METADATA},
    };
    for (size_t i = 0; i < sizeof ways / sizeof *ways; i++) {
        if (pair(ways[i].way, UF_HIDDEN | UF_NODUMP)) {
            copy(ways[i].way, "source", "target", ways[i].what);
        }
    }
    staged();
    locking("locked", UF_IMMUTABLE);
    locking("append", UF_APPEND);
    inherited();
    existing();
    folders();
    links();
    return 0;
}
