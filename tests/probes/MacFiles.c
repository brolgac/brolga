/*
 * Facts for issue 526 that Java cannot show: what a held descriptor allows, how a link is read,
 * which renames and unlinks are refused, and what reports a creation time and a stored name.
 *
 * cc -o mac-files MacFiles.c && ./mac-files FOLDER
 *
 * It works in a new folder inside FOLDER, with a fresh folder in it for each probe, and reads the
 * metadata of /, /dev and /dev/null. Run it as an ordinary user. A line is "key = value". A line
 * that starts with "#" is detail for the private log.
 */
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/attr.h>
#include <sys/param.h>
#include <sys/mount.h>
#include <sys/resource.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <sys/time.h>
#include <sys/un.h>
#include <sys/xattr.h>
#include <unistd.h>

static char root[PATH_MAX];

static const char *errname(int number) {
    static const struct {
        int number;
        const char *name;
    } names[] = {
        {EPERM, "EPERM"},       {ENOENT, "ENOENT"},   {EIO, "EIO"},         {ENXIO, "ENXIO"},
        {EBADF, "EBADF"},       {EACCES, "EACCES"},   {EBUSY, "EBUSY"},     {EEXIST, "EEXIST"},
        {EXDEV, "EXDEV"},       {ENODEV, "ENODEV"},   {ENOTDIR, "ENOTDIR"}, {EISDIR, "EISDIR"},
        {EINVAL, "EINVAL"},     {ENOTTY, "ENOTTY"},   {ENOSPC, "ENOSPC"},   {EROFS, "EROFS"},
        {EMLINK, "EMLINK"},     {ERANGE, "ERANGE"},   {ENAMETOOLONG, "ENAMETOOLONG"},
        {ENOTEMPTY, "ENOTEMPTY"}, {ELOOP, "ELOOP"},   {EILSEQ, "EILSEQ"},   {ENOTSUP, "ENOTSUP"},
        {EOPNOTSUPP, "EOPNOTSUPP"}, {ENOSYS, "ENOSYS"}, {ENOTSOCK, "ENOTSOCK"},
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

/* A setter's outcome, which is "no-effect" when it reported success and nothing changed. */
static void setter(long code, int took, const char *format, ...) {
    int number = errno;
    va_list arguments;
    va_start(arguments, format);
    vprintf(format, arguments);
    va_end(arguments);
    printf(" = %s\n", code < 0 ? errname(number) : took ? "ok" : "no-effect");
}

/* Starts a probe in a folder of its own. */
static int fresh(void) {
    static int count;
    char name[32];
    snprintf(name, sizeof name, "d%d", ++count);
    return chdir(root) == 0 && mkdir(name, 0700) == 0 && chdir(name) == 0;
}

static int make_file(const char *path, mode_t mode) {
    int fd = open(path, O_WRONLY | O_CREAT | O_EXCL, 0600);
    if (fd < 0) {
        return 0;
    }
    int good = write(fd, "data", 4) == 4 && fchmod(fd, mode) == 0;
    return close(fd) == 0 && good;
}

static int make_socket(const char *path) {
    struct sockaddr_un address;
    memset(&address, 0, sizeof address);
    address.sun_family = AF_UNIX;
    snprintf(address.sun_path, sizeof address.sun_path, "%s", path);
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    int good = fd >= 0 && bind(fd, (struct sockaddr *)&address, sizeof address) == 0;
    if (fd >= 0) {
        close(fd);
    }
    return good;
}

/* Creates one subject under its own name in the current folder. */
static int make_subject(const char *name) {
    int good = 0;
    if (strcmp(name, "file") == 0) {
        good = make_file("file", 0600);
    } else if (strcmp(name, "unreadable") == 0) {
        good = make_file("unreadable", 0000);
    } else if (strcmp(name, "link") == 0) {
        good = make_file("file", 0600) && symlink("file", "link") == 0;
    } else if (strcmp(name, "dangling") == 0) {
        good = symlink("nowhere", "dangling") == 0;
    } else if (strcmp(name, "folder") == 0) {
        good = mkdir("folder", 0700) == 0 && make_file("folder/inside", 0600) && make_file("folder/second", 0600);
    } else if (strcmp(name, "closed") == 0) {
        good = mkdir("closed", 0700) == 0 && make_file("closed/inside", 0600) && chmod("closed", 0000) == 0;
    } else if (strcmp(name, "unsearchable") == 0) {
        good = mkdir("unsearchable", 0700) == 0 && make_file("unsearchable/inside", 0600)
               && chmod("unsearchable", 0600) == 0;
    } else if (strcmp(name, "fifo") == 0) {
        good = mkfifo("fifo", 0600) == 0;
    } else if (strcmp(name, "socket") == 0) {
        good = make_socket("socket");
    }
    return good;
}

/* A fresh folder that holds the subject, or a failed setup recorded under the probe's key. */
static int with_subject(const char *name, const char *format, ...) {
    if (fresh() && make_subject(name)) {
        return 1;
    }
    int number = errno;
    va_list arguments;
    va_start(arguments, format);
    vprintf(format, arguments);
    va_end(arguments);
    printf(".setup = failed\n# setup %s: %s\n", name, strerror(number));
    return 0;
}

static struct stat look(const char *path) {
    struct stat st;
    if (lstat(path, &st) != 0) {
        memset(&st, 0, sizeof st);
    }
    return st;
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

static void held(const char *how, int flags, const char *name) {
    if (!with_subject(name, "open.%s.%s", how, name)) {
        return;
    }
    int fd = open(name, flags | O_CLOEXEC | O_NONBLOCK | O_NOCTTY);
    outcome(fd, "open.%s.%s.result", how, name);
    if (fd < 0) {
        return;
    }
    struct stat st;
    int code = fstat(fd, &st);
    outcome(code, "open.%s.%s.fstat", how, name);
    if (code != 0) {
        close(fd);
        return;
    }
    char names[2000];
    outcome(flistxattr(fd, names, sizeof names, 0), "open.%s.%s.flistxattr", how, name);

    mode_t mode = (st.st_mode & 07777) == 0640 ? 0650 : 0640;
    code = fchmod(fd, mode);
    setter(code, (look(name).st_mode & 07777) == mode, "open.%s.%s.fchmod", how, name);
    struct timespec times[2] = {{1000000000, 0}, {1000000000, 0}};
    code = futimens(fd, times);
    setter(code, look(name).st_mtimespec.tv_sec == 1000000000, "open.%s.%s.futimens", how, name);
    code = set_created(NULL, fd, 900000000, 0);
    setter(code, look(name).st_birthtimespec.tv_sec == 900000000, "open.%s.%s.fsetattrlist-created", how, name);

    if (S_ISLNK(st.st_mode)) {
        const char *expected = strcmp(name, "link") == 0 ? "file" : "nowhere";
        char target[200];
        ssize_t n = freadlink(fd, target, sizeof target - 1);
        target[n < 0 ? 0 : n] = 0;
        setter(n, strcmp(target, expected) == 0, "open.%s.%s.freadlink", how, name);
        n = readlinkat(fd, "", target, sizeof target - 1);
        target[n < 0 ? 0 : n] = 0;
        setter(n, strcmp(target, expected) == 0, "open.%s.%s.readlinkat-empty", how, name);
    } else {
        char target[200];
        outcome(freadlink(fd, target, sizeof target), "open.%s.%s.freadlink", how, name);
    }
    close(fd);
}

/* The calls a runtime would make by path, which needs no open. */
static void by_path(const char *name) {
    if (with_subject(name, "path.chmod.%s", name)) {
        mode_t mode = 0640;
        int code = chmod(name, mode);
        setter(code, (look(name).st_mode & 07777) == mode, "path.chmod.%s.result", name);
    }
    if (with_subject(name, "path.utimensat.%s", name)) {
        struct timespec times[2] = {{1000000000, 0}, {1000000000, 0}};
        int code = utimensat(AT_FDCWD, name, times, AT_SYMLINK_NOFOLLOW);
        setter(code, look(name).st_mtimespec.tv_sec == 1000000000, "path.utimensat.%s.result", name);
    }
    if (with_subject(name, "path.set-created.%s", name)) {
        int code = set_created(name, -1, 900000000, FSOPT_NOFOLLOW);
        setter(code, look(name).st_birthtimespec.tv_sec == 900000000, "path.set-created.%s.result", name);
    }
}

static const char *relation(struct timespec created, const struct stat *st) {
    if (created.tv_sec == 0 && created.tv_nsec == 0) {
        return "epoch";
    }
    if (created.tv_sec == st->st_mtimespec.tv_sec && created.tv_nsec == st->st_mtimespec.tv_nsec) {
        return "as-modified";
    }
    if (created.tv_sec == st->st_ctimespec.tv_sec && created.tv_nsec == st->st_ctimespec.tv_nsec) {
        return "as-changed";
    }
    return "other";
}

static void created_time(const char *label, const char *path) {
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
    int code = lstat(path, &st);
    outcome(code, "created.%s.lstat", label);
    if (code != 0) {
        return;
    }
    say(relation(st.st_birthtimespec, &st), "created.%s.birthtime", label);
    code = getattrlist(path, &wanted, &buffer, sizeof buffer, FSOPT_NOFOLLOW);
    outcome(code, "created.%s.getattrlist", label);
    if (code != 0) {
        return;
    }
    if ((buffer.returned.commonattr & ATTR_CMN_CRTIME) == 0) {
        say("no", "created.%s.getattrlist-returned", label);
        return;
    }
    say("yes", "created.%s.getattrlist-returned", label);
    struct timespec value;
    memcpy(&value, buffer.rest, sizeof value);
    int same = value.tv_sec == st.st_birthtimespec.tv_sec && value.tv_nsec == st.st_birthtimespec.tv_nsec;
    say(relation(value, &st), "created.%s.getattrlist-relation", label);
    say(same ? "yes" : "no", "created.%s.getattrlist-as-stat", label);
}

/* How many entries a stream over fd holds, or the error. The stream takes fd. */
static void count(int fd, int rewound, const char *folder, const char *step) {
    DIR *stream = fd < 0 ? NULL : fdopendir(fd);
    if (stream == NULL) {
        outcome(-1, "list.%s.%s", folder, step);
        if (fd >= 0) {
            close(fd);
        }
        return;
    }
    if (rewound) {
        rewinddir(stream);
    }
    int entries = 0;
    errno = 0;
    struct dirent *entry;
    while ((entry = readdir(stream)) != NULL) {
        if (strcmp(entry->d_name, ".") != 0 && strcmp(entry->d_name, "..") != 0) {
            entries++;
        }
    }
    if (errno != 0) {
        outcome(-1, "list.%s.%s", folder, step);
    } else {
        printf("list.%s.%s = %d\n", folder, step, entries);
    }
    closedir(stream);
}

/* Listing through a held descriptor, twice each way, so that a shared offset shows. */
static void listing(const char *folder) {
    if (!with_subject(folder, "list.%s", folder)) {
        return;
    }
    int fd = open(folder, O_SYMLINK | O_CLOEXEC);
    outcome(fd, "list.%s.open", folder);
    if (fd < 0) {
        return;
    }
    count(dup(fd), 0, folder, "dup-first");
    count(dup(fd), 0, folder, "dup-second");
    count(dup(fd), 1, folder, "dup-rewound");
    count(openat(fd, ".", O_RDONLY | O_DIRECTORY | O_CLOEXEC), 0, folder, "openat-first");
    count(openat(fd, ".", O_RDONLY | O_DIRECTORY | O_CLOEXEC), 0, folder, "openat-second");
    close(fd);
}

static int order(const void *a, const void *b) {
    return strcmp(a, b);
}

/* The names in the current folder, which are all the probe's own, such as "B twin". */
static const char *entries(void) {
    static char out[64];
    char found[8][8];
    int count = 0;
    DIR *stream = opendir(".");
    if (stream == NULL) {
        return "other";
    }
    struct dirent *entry;
    while ((entry = readdir(stream)) != NULL) {
        const char *name = entry->d_name;
        if (strcmp(name, ".") == 0 || strcmp(name, "..") == 0 || strncmp(name, "._", 2) == 0) {
            continue;
        }
        if (count == 8 || strlen(name) >= sizeof found[0]) {
            closedir(stream);
            return "other";
        }
        snprintf(found[count++], sizeof found[0], "%s", name);
    }
    closedir(stream);
    qsort(found, (size_t)count, sizeof found[0], order);
    out[0] = 0;
    for (int i = 0; i < count; i++) {
        size_t at = strlen(out);
        snprintf(out + at, sizeof out - at, "%s%s", i == 0 ? "" : " ", found[i]);
    }
    return count == 0 ? "none" : out;
}

/* One rename in a folder that holds "from", and "to" as another file or a link to it. */
static void rename_case(const char *label, const char *from, const char *to, const char *other,
                        int linked, int exclusive) {
    int good = fresh() && make_file(from, 0600);
    if (good && other != NULL) {
        good = linked ? link(from, other) == 0 : make_file(other, 0600);
    }
    int folder = good ? open(".", O_RDONLY | O_DIRECTORY | O_CLOEXEC) : -1;
    if (folder < 0) {
        say("failed", "rename.%s.setup", label);
        return;
    }
    int code = exclusive ? renameatx_np(folder, from, folder, to, RENAME_EXCL)
                         : renameat(folder, from, folder, to);
    outcome(code, "rename.%s.result", label);
    say(entries(), "rename.%s.names", label);
    close(folder);
}

static const char *spelled(const char *name, const char *stored, const char *asked) {
    return strcmp(name, stored) == 0 ? "as-stored" : strcmp(name, asked) == 0 ? "as-asked" : "other";
}

static void stored_name(const char *label, const char *stored, const char *asked, int linked) {
    int good = fresh() && (linked ? make_file("target", 0600) && symlink("target", stored) == 0
                                  : make_file(stored, 0600));
    if (!good) {
        say("failed", "name.%s.setup", label);
        return;
    }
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
        say(spelled(name, stored, asked), "name.%s.getattrlist", label);
    } else {
        outcome(code, "name.%s.getattrlist", label);
    }
    char full[PATH_MAX];
    if (realpath(asked, full) != NULL) {
        const char *name = strrchr(full, '/') + 1;
        say(linked && strcmp(name, "target") == 0 ? "as-target" : spelled(name, stored, asked),
            "name.%s.realpath", label);
    } else {
        outcome(-1, "name.%s.realpath", label);
    }
}

static void volume_facts(void) {
    struct statfs volume;
    if (statfs(".", &volume) != 0) {
        outcome(-1, "volume.statfs");
        return;
    }
    say(volume.f_fstypename, "volume.type");
    printf("volume.block = %u\n", (unsigned)volume.f_bsize);
    say((volume.f_flags & MNT_RDONLY) != 0 ? "yes" : "no", "volume.read-only");
    say(volume.f_bavail > 0 ? "yes" : "no", "volume.usable-positive");

    unsigned long long usable = (unsigned long long)volume.f_bavail * volume.f_bsize;
    printf("private.statfs.usable = %llu\n", usable);
    printf("private.statfs.total = %llu\n", (unsigned long long)volume.f_blocks * volume.f_bsize);
    struct statvfs other;
    if (statvfs(".", &other) != 0) {
        outcome(-1, "volume.statvfs");
        return;
    }
    unsigned long long narrow = (unsigned long long)other.f_bavail * other.f_frsize;
    unsigned long long apart = narrow > usable ? narrow - usable : usable - narrow;
    say(apart <= usable / 100 + (1ULL << 26) ? "yes" : "no", "volume.statvfs-usable-matches-statfs");
}

static void link_modes(void) {
    if (with_subject("link", "link.open-nofollow")) {
        int fd = open("link", O_RDONLY | O_NOFOLLOW);
        outcome(fd, "link.open-nofollow.result");
        if (fd >= 0) {
            close(fd);
        }
    }
    /* The mode asked for is one that neither the link nor its target starts with. */
    if (with_subject("link", "link.fchmodat-nofollow")) {
        printf("link.fchmodat-nofollow.link-before = %o\n", (unsigned)(look("link").st_mode & 07777));
        outcome(fchmodat(AT_FDCWD, "link", 0710, AT_SYMLINK_NOFOLLOW), "link.fchmodat-nofollow.result");
        printf("link.fchmodat-nofollow.link-after = %o\n", (unsigned)(look("link").st_mode & 07777));
        printf("link.fchmodat-nofollow.target-after = %o\n", (unsigned)(look("file").st_mode & 07777));
    }
    if (with_subject("link", "link.fchmod-symlink-fd")) {
        printf("link.fchmod-symlink-fd.link-before = %o\n", (unsigned)(look("link").st_mode & 07777));
        int fd = open("link", O_SYMLINK | O_CLOEXEC);
        if (fd < 0) {
            outcome(fd, "link.fchmod-symlink-fd.setup-open");
            return;
        }
        outcome(fchmod(fd, 0710), "link.fchmod-symlink-fd.result");
        printf("link.fchmod-symlink-fd.link-after = %o\n", (unsigned)(look("link").st_mode & 07777));
        printf("link.fchmod-symlink-fd.target-after = %o\n", (unsigned)(look("file").st_mode & 07777));
        close(fd);
    }
}

static void unlinks(void) {
    struct stat st;
    if (with_subject("folder", "unlink.folder")) {
        outcome(unlink("folder"), "unlink.folder.result");
        say(lstat("folder", &st) == 0 ? "yes" : "no", "unlink.folder.folder-kept");
    }
    if (with_subject("folder", "unlink.unlinkat-folder")) {
        outcome(unlinkat(AT_FDCWD, "folder", 0), "unlink.unlinkat-folder.result");
        say(lstat("folder", &st) == 0 ? "yes" : "no", "unlink.unlinkat-folder.folder-kept");
    }
    if (fresh() && mkdir("empty", 0700) == 0) {
        outcome(unlink("empty"), "unlink.empty-folder.result");
        say(lstat("empty", &st) == 0 ? "yes" : "no", "unlink.empty-folder.folder-kept");
    } else {
        say("failed", "unlink.empty-folder.setup");
    }
}

static void times(void) {
    if (with_subject("file", "times.set-created")) {
        time_t born = look("file").st_birthtimespec.tv_sec;
        struct timeval old[2] = {{1000000000, 0}, {1000000000, 0}};
        outcome(utimes("file", old), "times.utimes-older.result");
        time_t after = look("file").st_birthtimespec.tv_sec;
        say(after == 1000000000 ? "as-modified" : after == born ? "unchanged" : "other",
            "times.utimes-older.created");

        outcome(set_created("file", -1, 1200000000, 0), "times.set-created.result");
        struct stat st = look("file");
        time_t created = st.st_birthtimespec.tv_sec, modified = st.st_mtimespec.tv_sec;
        say(created == 1200000000 ? "as-set" : created == modified ? "as-modified" : "other",
            "times.set-created.created");
        say(modified == 1000000000 ? "as-set" : modified == 1200000000 ? "as-created" : "other",
            "times.set-created.modified");
    }
    if (with_subject("link", "times.set-created-on-link")) {
        time_t born = look("link").st_birthtimespec.tv_sec;
        time_t target = look("file").st_birthtimespec.tv_sec;
        outcome(set_created("link", -1, 800000000, FSOPT_NOFOLLOW), "times.set-created-on-link.result");
        time_t link = look("link").st_birthtimespec.tv_sec;
        say(link == 800000000 ? "as-set" : link == born ? "unchanged" : "other",
            "times.set-created-on-link.link");
        time_t after = look("file").st_birthtimespec.tv_sec;
        say(after == target ? "unchanged" : after == 800000000 ? "as-set" : "other",
            "times.set-created-on-link.target");
    }
}

int main(int argc, char **argv) {
    if (argc != 2 || geteuid() == 0) {
        fprintf(stderr, "usage: mac-files FOLDER, as an ordinary user\n");
        return 2;
    }
    setvbuf(stdout, NULL, _IOLBF, 0);
    snprintf(root, sizeof root, "%s/cXXXXXX", argv[1]);
    if (mkdtemp(root) == NULL || chdir(root) != 0) {
        perror("work folder");
        return 1;
    }

    printf("errno.ENOTEMPTY = %d\nerrno.ELOOP = %d\nerrno.EILSEQ = %d\n", ENOTEMPTY, ELOOP, EILSEQ);
    printf("errno.ENAMETOOLONG = %d\nerrno.ENOTSUP = %d\nerrno.EOPNOTSUPP = %d\n", ENAMETOOLONG, ENOTSUP,
           EOPNOTSUPP);
    struct rlimit limit;
    if (getrlimit(RLIMIT_NOFILE, &limit) == 0) {
        const rlim_t values[] = {limit.rlim_cur, limit.rlim_max};
        const char *labels[] = {"soft", "hard"};
        for (int i = 0; i < 2; i++) {
            if (values[i] == RLIM_INFINITY) {
                say("unlimited", "limit.open-files.%s", labels[i]);
            } else {
                printf("limit.open-files.%s = %llu\n", labels[i], (unsigned long long)values[i]);
            }
        }
    }
    volume_facts();

    const char *all[] = {"file", "unreadable", "link", "dangling", "folder", "closed", "unsearchable",
                         "fifo", "socket"};
    for (size_t i = 0; i < sizeof all / sizeof *all; i++) {
        if (with_subject(all[i], "created.%s", all[i])) {
            created_time(all[i], all[i]);
        }
    }
    created_time("root", "/");
    created_time("dev", "/dev");
    created_time("dev-null", "/dev/null");
    for (size_t i = 0; i < sizeof all / sizeof *all; i++) {
        held("symlink", O_SYMLINK, all[i]);
        held("evtonly", O_EVTONLY | O_SYMLINK, all[i]);
    }
    by_path("file");
    by_path("unreadable");
    by_path("socket");

    const char *folders[] = {"folder", "closed", "unsearchable"};
    for (size_t i = 0; i < 3; i++) {
        if (with_subject(folders[i], "open.search.%s", folders[i])) {
            int fd = open(folders[i], O_SEARCH | O_CLOEXEC);
            outcome(fd, "open.search.%s.result", folders[i]);
            if (fd >= 0) {
                close(fd);
            }
        }
        listing(folders[i]);
    }

    link_modes();
    unlinks();

    rename_case("exclusive-onto-existing", "a", "b", "b", 0, 1);
    rename_case("exclusive-onto-missing", "a", "c", NULL, 0, 1);
    rename_case("exclusive-case-only", "c", "C", NULL, 0, 1);
    rename_case("plain-case-only", "b", "B", NULL, 0, 0);
    rename_case("exclusive-onto-own-link", "twin", "B", "B", 1, 1);
    rename_case("plain-onto-own-link", "twin", "B", "B", 1, 0);

    stored_name("other-case", "Stored", "stored", 0);
    stored_name("nfc-asked-by-nfd", "caf\xc3\xa9", "cafe\xcc\x81", 0);
    stored_name("nfd-asked-by-nfc", "nfd-cafe\xcc\x81", "nfd-caf\xc3\xa9", 0);
    stored_name("link-other-case", "Alias", "alias", 1);
    if (fresh()) {
        int fd = open("bad-\xff", O_WRONLY | O_CREAT | O_EXCL, 0600);
        outcome(fd, "name.invalid-bytes.create");
        if (fd >= 0) {
            close(fd);
        }
    } else {
        say("failed", "name.invalid-bytes.setup");
    }

    times();
    return 0;
}
