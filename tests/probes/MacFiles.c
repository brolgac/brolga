/*
 * Facts for issue 526 that Java cannot show: what a held descriptor allows, how a link is read,
 * which renames and unlinks are refused, and what reports a creation time and a stored name.
 *
 * cc -o mac-files MacFiles.c && ./mac-files FOLDER
 *
 * It works in a new folder inside FOLDER, uses relative names there, and reads the metadata of /,
 * /dev and /dev/null. Run it as an ordinary user.
 */
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/attr.h>
#include <sys/param.h>
#include <sys/mount.h>
#include <sys/resource.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/time.h>
#include <sys/un.h>
#include <sys/xattr.h>
#include <unistd.h>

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

/* Bytes outside ASCII appear in hex. */
static const char *plain(const char *name) {
    static char text[8][1100];
    static int next;
    char *out = text[next++ % 8];
    size_t at = 0;
    for (; *name != 0 && at < 1090; name++) {
        unsigned char c = (unsigned char)*name;
        if (c >= 32 && c < 127) {
            out[at++] = (char)c;
        } else {
            at += (size_t)snprintf(out + at, 8, "\\x%02x", c);
        }
    }
    out[at] = 0;
    return out;
}

static const char *listing(DIR *folder) {
    static char text[4][600];
    static int next;
    char *out = text[next++ % 4];
    out[0] = 0;
    if (folder == NULL) {
        snprintf(out, 600, "%s", result(-1));
        return out;
    }
    struct dirent *entry;
    while ((entry = readdir(folder)) != NULL) {
        if (strcmp(entry->d_name, ".") != 0 && strcmp(entry->d_name, "..") != 0) {
            size_t at = strlen(out);
            snprintf(out + at, 600 - at, "[%s]", plain(entry->d_name));
        }
    }
    closedir(folder);
    return out;
}

static unsigned mode_of(const char *path) {
    struct stat st;
    return lstat(path, &st) == 0 ? (unsigned)(st.st_mode & 07777) : 077777;
}

static void make_file(const char *path, mode_t mode) {
    int fd = open(path, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (fd >= 0) {
        (void)!write(fd, "data", 4);
        fchmod(fd, mode);
        close(fd);
    }
}

static void make_socket(const char *path) {
    struct sockaddr_un address;
    memset(&address, 0, sizeof address);
    address.sun_family = AF_UNIX;
    snprintf(address.sun_path, sizeof address.sun_path, "%s", path);
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (bind(fd, (struct sockaddr *)&address, sizeof address) != 0) {
        printf("setup.socket = %s\n", result(-1));
    }
    close(fd);
}

static int set_created(const char *path, int fd, time_t seconds, unsigned long options) {
    struct attrlist wanted;
    memset(&wanted, 0, sizeof wanted);
    wanted.bitmapcount = ATTR_BIT_MAP_COUNT;
    wanted.commonattr = ATTR_CMN_CRTIME;
    struct timespec time = {seconds, 0};
    if (path == NULL) {
        return fsetattrlist(fd, &wanted, &time, sizeof time, options);
    }
    return setattrlist(path, &wanted, &time, sizeof time, options);
}

static void held(const char *name, const char *label, int flags) {
    int fd = open(name, flags | O_CLOEXEC | O_NONBLOCK | O_NOCTTY);
    printf("open.%s.%s = %s\n", label, name, result(fd));
    if (fd < 0) {
        return;
    }
    struct stat st;
    printf("open.%s.%s.fstat = %s\n", label, name, result(fstat(fd, &st)));
    char names[2000];
    printf("open.%s.%s.flistxattr = %s\n", label, name, result(flistxattr(fd, names, sizeof names, 0)));
    printf("open.%s.%s.fchmod = %s\n", label, name, result(fchmod(fd, st.st_mode & 07777)));
    struct timespec times[2] = {{1000000000, 0}, {1000000000, 0}};
    printf("open.%s.%s.futimens = %s\n", label, name, result(futimens(fd, times)));
    printf("open.%s.%s.fsetattrlist-created = %s\n", label, name, result(set_created(NULL, fd, 900000000, 0)));
    if (S_ISLNK(st.st_mode)) {
        char target[200];
        ssize_t n = freadlink(fd, target, sizeof target - 1);
        target[n < 0 ? 0 : n] = 0;
        printf("open.%s.%s.freadlink = %s %s\n", label, name, result(n), target);
        n = readlinkat(fd, "", target, sizeof target - 1);
        target[n < 0 ? 0 : n] = 0;
        printf("open.%s.%s.readlinkat-empty = %s %s\n", label, name, result(n), target);
    } else {
        char target[200];
        printf("open.%s.%s.freadlink = %s\n", label, name, result(freadlink(fd, target, sizeof target)));
    }
    close(fd);
}

static const char *relation(struct timespec created, const struct stat *st) {
    if (created.tv_sec == 0 && created.tv_nsec == 0) {
        return "epoch";
    }
    if (created.tv_sec == st->st_mtimespec.tv_sec && created.tv_nsec == st->st_mtimespec.tv_nsec) {
        return "equals modified";
    }
    if (created.tv_sec == st->st_ctimespec.tv_sec && created.tv_nsec == st->st_ctimespec.tv_nsec) {
        return "equals changed";
    }
    return "differs";
}

static void created_time(const char *path) {
    struct attrlist wanted;
    memset(&wanted, 0, sizeof wanted);
    wanted.bitmapcount = ATTR_BIT_MAP_COUNT;
    wanted.commonattr = ATTR_CMN_RETURNED_ATTRS | ATTR_CMN_CRTIME;
    struct {
        uint32_t length;
        attribute_set_t returned;
        char rest[64];
    } __attribute__((packed, aligned(4))) buffer;
    struct stat st;
    if (lstat(path, &st) != 0) {
        printf("created.%s = lstat %s\n", path, result(-1));
        return;
    }
    printf("created.%s.stat-birthtime = %s\n", path, relation(st.st_birthtimespec, &st));
    int code = getattrlist(path, &wanted, &buffer, sizeof buffer, FSOPT_NOFOLLOW);
    if (code != 0) {
        printf("created.%s.getattrlist = %s\n", path, result(code));
        return;
    }
    if ((buffer.returned.commonattr & ATTR_CMN_CRTIME) == 0) {
        printf("created.%s.getattrlist = not returned\n", path);
        return;
    }
    struct timespec value;
    memcpy(&value, buffer.rest, sizeof value);
    int same = value.tv_sec == st.st_birthtimespec.tv_sec && value.tv_nsec == st.st_birthtimespec.tv_nsec;
    printf("created.%s.getattrlist = returned, %s, %s stat\n", path, relation(value, &st),
           same ? "as" : "unlike");
}

static void stored_name(const char *label, const char *asked) {
    struct attrlist wanted;
    memset(&wanted, 0, sizeof wanted);
    wanted.bitmapcount = ATTR_BIT_MAP_COUNT;
    wanted.commonattr = ATTR_CMN_NAME;
    struct {
        uint32_t length;
        attrreference_t name;
        char bytes[1100];
    } __attribute__((packed, aligned(4))) buffer;
    int code = getattrlist(asked, &wanted, &buffer, sizeof buffer, FSOPT_NOFOLLOW);
    if (code == 0) {
        const char *name = (const char *)&buffer.name + buffer.name.attr_dataoffset;
        printf("name.%s.getattrlist = %s\n", label, plain(name));
    } else {
        printf("name.%s.getattrlist = %s\n", label, result(code));
    }
    char full[PATH_MAX];
    if (realpath(asked, full) != NULL) {
        const char *slash = strrchr(full, '/');
        printf("name.%s.realpath = %s\n", label, plain(slash + 1));
    } else {
        printf("name.%s.realpath = %s\n", label, result(-1));
    }
}

static void rename_case(const char *label, const char *from, const char *to, int exclusive) {
    int folder = open("renames", O_SEARCH | O_CLOEXEC);
    int code = exclusive ? renameatx_np(folder, from, folder, to, RENAME_EXCL)
                         : renameat(folder, from, folder, to);
    printf("rename.%s = %s", label, result(code));
    printf(" now %s\n", listing(opendir("renames")));
    close(folder);
}

int main(int argc, char **argv) {
    if (argc != 2 || geteuid() == 0) {
        fprintf(stderr, "usage: mac-files FOLDER, as an ordinary user\n");
        return 2;
    }
    char root[PATH_MAX];
    snprintf(root, sizeof root, "%s/cXXXXXX", argv[1]);
    if (mkdtemp(root) == NULL || chdir(root) != 0) {
        perror("work folder");
        return 1;
    }

    printf("errno.numbers = ENOTEMPTY %d ELOOP %d EILSEQ %d ENAMETOOLONG %d ENOTSUP %d EOPNOTSUPP %d\n",
           ENOTEMPTY, ELOOP, EILSEQ, ENAMETOOLONG, ENOTSUP, EOPNOTSUPP);
    struct rlimit limit;
    getrlimit(RLIMIT_NOFILE, &limit);
    printf("limit.open-files = soft %llu hard %llu\n", (unsigned long long)limit.rlim_cur,
           (unsigned long long)limit.rlim_max);
    struct statfs volume;
    if (statfs(".", &volume) == 0) {
        printf("volume.statfs = type %s block %u read-only %d usable>0 %d\n", volume.f_fstypename,
               (unsigned)volume.f_bsize, (volume.f_flags & MNT_RDONLY) != 0, volume.f_bavail > 0);
    }

    make_file("file", 0600);
    make_file("unreadable", 0000);
    printf("setup.link = %s\n", result(symlink("file", "link")));
    printf("setup.dangling = %s\n", result(symlink("nowhere", "dangling")));
    mkdir("folder", 0700);
    make_file("folder/inside", 0600);
    mkdir("closed", 0000);
    mkdir("unsearchable", 0700);
    make_file("unsearchable/inside", 0600);
    chmod("unsearchable", 0600);
    printf("setup.fifo = %s\n", result(mkfifo("fifo", 0600)));
    make_socket("socket");

    const char *all[] = {"file", "unreadable", "link", "dangling", "folder", "closed", "unsearchable",
                         "fifo", "socket"};
    for (size_t i = 0; i < sizeof all / sizeof *all; i++) {
        created_time(all[i]);
    }
    created_time("/");
    created_time("/dev");
    created_time("/dev/null");
    for (size_t i = 0; i < sizeof all / sizeof *all; i++) {
        held(all[i], "symlink", O_SYMLINK);
        held(all[i], "evtonly", O_EVTONLY | O_SYMLINK);
    }

    const char *folders[] = {"folder", "closed", "unsearchable"};
    for (size_t i = 0; i < 3; i++) {
        int fd = open(folders[i], O_SEARCH | O_CLOEXEC);
        printf("open.search.%s = %s\n", folders[i], result(fd));
        if (fd >= 0) {
            close(fd);
        }
        fd = open(folders[i], O_SYMLINK | O_CLOEXEC);
        if (fd >= 0) {
            printf("list.dup.%s = %s\n", folders[i], listing(fdopendir(dup(fd))));
            int again = openat(fd, ".", O_RDONLY | O_DIRECTORY | O_CLOEXEC);
            printf("list.openat-dot.%s = %s\n", folders[i], result(again));
            if (again >= 0) {
                close(again);
            }
            close(fd);
        }
    }

    printf("link.open-nofollow = %s\n", result(open("link", O_RDONLY | O_NOFOLLOW)));
    int code = fchmodat(AT_FDCWD, "link", 0700, AT_SYMLINK_NOFOLLOW);
    printf("link.fchmodat-nofollow = %s link %o target %o\n", result(code), mode_of("link"), mode_of("file"));
    int fd = open("link", O_SYMLINK | O_CLOEXEC);
    code = fchmod(fd, 0750);
    printf("link.fchmod-symlink-fd = %s link %o target %o\n", result(code), mode_of("link"), mode_of("file"));
    close(fd);

    printf("unlink.folder = %s\n", result(unlink("folder")));
    printf("unlink.unlinkat-folder = %s\n", result(unlinkat(AT_FDCWD, "folder", 0)));
    mkdir("empty", 0700);
    printf("unlink.empty-folder = %s\n", result(unlink("empty")));

    mkdir("renames", 0700);
    make_file("renames/a", 0600);
    make_file("renames/b", 0600);
    rename_case("exclusive-onto-existing", "a", "b", 1);
    rename_case("exclusive-onto-missing", "a", "c", 1);
    rename_case("exclusive-case-only", "c", "C", 1);
    rename_case("plain-case-only", "b", "B", 0);
    printf("setup.hard-link = %s\n", result(link("renames/B", "renames/twin")));
    rename_case("exclusive-onto-own-link", "twin", "B", 1);
    rename_case("plain-onto-own-link", "twin", "B", 0);

    mkdir("names", 0700);
    make_file("names/Stored", 0600);
    make_file("names/caf\xc3\xa9", 0600);
    make_file("names/nfd-cafe\xcc\x81", 0600);
    (void)!symlink("Stored", "names/Alias");
    stored_name("other-case", "names/stored");
    stored_name("nfc-asked-by-nfd", "names/cafe\xcc\x81");
    stored_name("nfd-asked-by-nfc", "names/nfd-caf\xc3\xa9");
    stored_name("link-other-case", "names/alias");

    make_file("timed", 0600);
    struct timeval old[2] = {{1000000000, 0}, {1000000000, 0}};
    utimes("timed", old);
    code = set_created("timed", -1, 1200000000, 0);
    struct stat st;
    stat("timed", &st);
    printf("times.created-after-modified = %s created %lld modified %lld\n", result(code),
           (long long)st.st_birthtimespec.tv_sec, (long long)st.st_mtimespec.tv_sec);
    code = set_created("link", -1, 800000000, FSOPT_NOFOLLOW);
    lstat("link", &st);
    printf("times.created-on-link = %s link %lld\n", result(code), (long long)st.st_birthtimespec.tv_sec);
    return 0;
}
