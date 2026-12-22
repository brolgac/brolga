/*
 * Facts for issue 526 that Java cannot show: what fcopyfile and fclonefileat carry from one held
 * descriptor to another, among extended attributes, the ACL, flags, mode and times.
 *
 * cc -o mac-copyfile MacCopyfile.c && ./mac-copyfile FOLDER
 *
 * It works in a new folder inside FOLDER, and runs /bin/chmod there to write ACL entries.
 */
#include <copyfile.h>
#include <errno.h>
#include <fcntl.h>
#include <spawn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/acl.h>
#include <sys/clonefile.h>
#include <sys/param.h>
#include <sys/stat.h>
#include <sys/time.h>
#include <sys/wait.h>
#include <sys/xattr.h>
#include <unistd.h>

extern char **environ;

static const char *result(long code) {
    static char text[8][128];
    static int next;
    if (code >= 0) {
        return "ok";
    }
    char *out = text[next++ % 8];
    snprintf(out, 128, "E%d %s", errno, strerror(errno));
    return out;
}

static void add_entry(const char *path, const char *entry) {
    char *arguments[] = {"/bin/chmod", "+a", (char *)entry, (char *)path, NULL};
    pid_t child;
    int status = -1;
    if (posix_spawn(&child, arguments[0], NULL, NULL, arguments, environ) == 0) {
        waitpid(child, &status, 0);
    }
    if (status != 0) {
        printf("setup.acl.%s = failed\n", path);
    }
}

static int acl_entries(int fd) {
    acl_t acl = acl_get_fd_np(fd, ACL_TYPE_EXTENDED);
    if (acl == NULL) {
        return 0;
    }
    int count = 0;
    acl_entry_t entry;
    for (int which = ACL_FIRST_ENTRY; acl_get_entry(acl, which, &entry) == 0; which = ACL_NEXT_ENTRY) {
        count++;
    }
    acl_free(acl);
    return count;
}

static const char *attributes(int fd) {
    static char text[2][1200];
    static int next;
    char *out = text[next++ % 2];
    out[0] = 0;
    char names[900];
    ssize_t length = flistxattr(fd, names, sizeof names, 0);
    for (ssize_t at = 0; at < length; at += (ssize_t)strlen(names + at) + 1) {
        size_t end = strlen(out);
        ssize_t size = fgetxattr(fd, names + at, NULL, 0, 0, 0);
        snprintf(out + end, 1200 - end, "[%s %zd]", names + at, size);
    }
    return out;
}

static void report(const char *label, const char *source, const char *target) {
    struct stat from, to;
    int in = open(source, O_SYMLINK | O_CLOEXEC);
    int out = open(target, O_SYMLINK | O_CLOEXEC);
    if (in < 0 || out < 0 || fstat(in, &from) != 0 || fstat(out, &to) != 0) {
        printf("%s.after = %s\n", label, result(-1));
        return;
    }
    printf("%s.xattrs = %s of %s\n", label, attributes(out), attributes(in));
    printf("%s.rest = acl %d of %d, flags %x of %x, mode %o of %o, modified %s, created %s\n", label,
           acl_entries(out), acl_entries(in), (unsigned)to.st_flags, (unsigned)from.st_flags,
           (unsigned)(to.st_mode & 07777), (unsigned)(from.st_mode & 07777),
           to.st_mtimespec.tv_sec == from.st_mtimespec.tv_sec ? "same" : "new",
           to.st_birthtimespec.tv_sec == from.st_birthtimespec.tv_sec ? "same" : "new");
    close(in);
    close(out);
}

static void decorate(const char *path, int folder, unsigned flags) {
    static char resource[5000];
    memset(resource, 'r', sizeof resource);
    char finder[32] = "AAAAAAAA";
    int fd = open(path, O_RDONLY);
    struct {
        const char *name;
        const void *value;
        size_t size;
    } set[] = {
        {"org.example.note", "note", 4},
        {"org.example.never#N", "note", 4},
        {"com.apple.quarantine", "0081;00000000;Probe;", 20},
        {"com.apple.FinderInfo", finder, sizeof finder},
        {"com.apple.ResourceFork", resource, sizeof resource},
    };
    for (size_t i = 0; i < sizeof set / sizeof *set; i++) {
        if (folder && i == 4) {
            continue;
        }
        if (fsetxattr(fd, set[i].name, set[i].value, set[i].size, 0, 0) != 0) {
            printf("setup.%s.%s = %s\n", path, set[i].name, result(-1));
        }
    }
    add_entry(path, "everyone deny chown");
    chmod(path, 0751);
    struct timeval old[2] = {{981173106, 0}, {981173106, 0}};
    utimes(path, old);
    if (fchflags(fd, flags) != 0) {
        printf("setup.%s.flags = %s\n", path, result(-1));
    }
    close(fd);
}

static void copy(const char *label, const char *source, const char *target, copyfile_flags_t what) {
    int in = open(source, O_RDONLY | O_CLOEXEC);
    int out = open(target, O_RDWR | O_CLOEXEC);
    if (out < 0) {
        out = open(target, O_RDONLY | O_CLOEXEC);
    }
    printf("%s.fcopyfile = %s\n", label, result(fcopyfile(in, out, NULL, what)));
    close(in);
    close(out);
    report(label, source, target);
}

static void empty_file(const char *path) {
    int fd = open(path, O_WRONLY | O_CREAT | O_EXCL, 0600);
    close(fd);
}

int main(int argc, char **argv) {
    if (argc != 2) {
        fprintf(stderr, "usage: mac-copyfile FOLDER\n");
        return 2;
    }
    char root[PATH_MAX];
    snprintf(root, sizeof root, "%s/aXXXXXX", argv[1]);
    if (mkdtemp(root) == NULL || chdir(root) != 0) {
        perror("work folder");
        return 1;
    }

    empty_file("source");
    decorate("source", 0, UF_HIDDEN | UF_NODUMP);
    struct {
        const char *label;
        copyfile_flags_t what;
    } ways[] = {
        {"xattr", COPYFILE_XATTR},
        {"acl", COPYFILE_ACL},
        {"stat", COPYFILE_STAT},
        {"metadata", COPYFILE_METADATA},
    };
    for (size_t i = 0; i < sizeof ways / sizeof *ways; i++) {
        char target[32];
        snprintf(target, sizeof target, "to-%s", ways[i].label);
        empty_file(target);
        copy(ways[i].label, "source", target, ways[i].what);
    }

    mkdir("heir", 0700);
    add_entry("heir", "everyone allow list,search,add_file,delete_child,file_inherit,directory_inherit");
    empty_file("heir/bare");
    int fd = open("heir/bare", O_RDONLY);
    printf("inherit.new-file-entries = %d\n", acl_entries(fd));
    close(fd);
    empty_file("heir/target");
    copy("inherit.acl", "source", "heir/target", COPYFILE_ACL);

    empty_file("own");
    fd = open("own", O_RDONLY);
    fsetxattr(fd, "org.example.own", "own", 3, 0, 0);
    close(fd);
    copy("existing.xattr", "source", "own", COPYFILE_XATTR);

    int in = open("source", O_RDONLY);
    int folder = open(".", O_RDONLY);
    printf("clone.fclonefileat = %s\n", result(fclonefileat(in, folder, "clone", 0)));
    report("clone", "source", "clone");
    printf("clone-acl.fclonefileat = %s\n", result(fclonefileat(in, folder, "clone-acl", CLONE_ACL)));
    report("clone-acl", "source", "clone-acl");
    close(in);

    empty_file("locked");
    decorate("locked", 0, UF_IMMUTABLE);
    empty_file("to-locked");
    copy("locked.metadata", "locked", "to-locked", COPYFILE_METADATA);
    printf("locked.rename-the-copy = %s\n", result(rename("to-locked", "renamed")));
    chflags("locked", 0);
    chflags("to-locked", 0);
    chflags("renamed", 0);

    mkdir("tree", 0700);
    decorate("tree", 1, UF_HIDDEN);
    mkdir("to-tree", 0700);
    copy("folder.metadata", "tree", "to-tree", COPYFILE_METADATA);

    (void)!symlink("source", "link");
    (void)!symlink("source", "to-link");
    int from = open("link", O_SYMLINK);
    int to = open("to-link", O_SYMLINK);
    printf("link.setxattr = %s\n", result(fsetxattr(from, "org.example.onlink", "x", 1, 0, 0)));
    printf("link.metadata.fcopyfile = %s\n", result(fcopyfile(from, to, NULL, COPYFILE_METADATA)));
    close(from);
    close(to);
    report("link.metadata", "link", "to-link");
    return 0;
}
