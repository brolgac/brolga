import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Writes the text to post for issue 526. {@code java MacReport mac|linux} reads the private log on
 * standard input and prints the report. {@code java MacReport keys} prints every key that a report
 * can hold, with the values it may have.
 *
 * <p>A line reaches the report only when its key matches a rule here, and its value only when it
 * matches that rule. A key with no rule is left out and counted. Any other value is replaced by
 * {@link #UNEXPECTED}. Nothing else of the log is copied.
 */
public class MacReport {
    private static final String UNEXPECTED = "unexpected, see the private log";

    private static final String YN = "yes|no";
    private static final String NUMBER = "[0-9]{1,6}";
    private static final String VERSION = "[0-9]{1,4}(\\.[0-9]{1,4}){0,4}";
    private static final String ERRNO = "E(PERM|NOENT|IO|NXIO|BADF|ACCES|BUSY|EXIST|XDEV|NODEV|NOTDIR|ISDIR|INVAL|NFILE"
            + "|MFILE|NOTTY|NOSPC|ROFS|MLINK|RANGE|NAMETOOLONG|NOTEMPTY|LOOP|ILSEQ|NOTSUP|OPNOTSUPP|NOSYS|NOTSOCK"
            + "|-other)";
    private static final String THROWS = "throws (IOException|FileSystemException|NoSuchFileException"
            + "|FileAlreadyExistsException|DirectoryNotEmptyException|NotDirectoryException|AccessDeniedException"
            + "|AtomicMoveNotSupportedException|NotLinkException|FileSystemLoopException|FileNotFoundException"
            + "|UnsupportedOperationException|IllegalArgumentException|InvalidPathException|UncheckedIOException"
            + "|SecurityException|ClosedChannelException|IllegalStateException|NullPointerException"
            + "|ClassCastException|UnsupportedCharsetException)( " + ERRNO + ")?";
    private static final String OUTCOME = "ok|returned (true|false)|unfinished|" + THROWS;
    private static final String RESULT = "ok|no-effect|" + ERRNO;
    private static final String PERMISSIONS = "([r-][w-][x-]){3}";
    private static final String OCTAL = "[0-7]{1,4}";
    private static final String SHAPE = "empty|[lU9]{1,8}([-_#]{1,2}[lU9]{1,8}){0,5}(@keywords)?";
    private static final String ENCODING = "UTF-8|US-ASCII|ANSI_X3\\.4-1968|ISO-8859-1|ISO8859-1|ISO_8859-1"
            + "|ISO-8859-15|ISO8859-15|MacRoman|x-MacRoman";
    private static final String UNITS = "none|several|[0-9a-f]{4}( [0-9a-f]{4}){0,7}";
    private static final String FILE_SYSTEM = "apfs|hfs|exfat|msdos|devfs|tmpfs|devtmpfs|ext2|ext3|ext4|btrfs|xfs"
            + "|zfs|overlay|nfs|smbfs|afpfs|webdav|autofs|ramfs|squashfs|fuseblk|fuse|f2fs|bcachefs";
    private static final String TIME = "as-set|as-set-rounded|unchanged|as-modified|other";
    private static final String HOLDS = "stored|asked|both|neither|other";
    private static final String SPELLED = "stored|asked|other|" + THROWS;
    private static final String FLAG = "(arch|opaque|nodump|sappnd|schg|sunlnk|uappnd|uchg|uunlnk|hidden|compressed"
            + "|restricted|dataless|archived|tracked|datavault)";
    private static final String FLAGS = "-|unreadable|" + FLAG + "(," + FLAG + ")*";
    private static final String VIEW = "(acl|basic|dos|owner|posix|unix|user)";
    private static final String VIEWS = "|" + VIEW + "(," + VIEW + ")*";
    private static final String EXTENSION = "(txt|htm|html|css|csv|js|md|markdown|json|xml|pdf|ps|eps|rtf|wasm|bin"
            + "|zip|gz|tar|7z|rar|jar|doc|xls|ppt|docx|xlsx|pptx|odt|ods|odp|png|jpg|jpeg|gif|svg|webp|bmp|tif|tiff"
            + "|mp3|m4a|ogg|wav|flac|mp4|mpg|mpeg|webm|mov|java|class|sh|c|h|py|rs|toml|yaml|yml|heic|avif|log|TXT)";
    private static final String CONTENT_TYPE = "none|text/(plain|html|css|csv|javascript|markdown|x-markdown|xml|rtf"
            + "|x-java|x-java-source|x-shellscript|x-csrc|x-c|x-chdr|x-python|x-python-script|rust|x-rust|yaml"
            + "|x-yaml|x-log)"
            + "|application/(javascript|x-javascript|json|xml|pdf|postscript|rtf|wasm|octet-stream|mac-binary"
            + "|rls-services\\+xml"
            + "|macbinary|zip|x-zip-compressed|gzip|x-gzip|x-tar|x-7z-compressed|x-rar-compressed|vnd\\.rar"
            + "|java-archive|x-java-archive|msword|vnd\\.ms-excel|vnd\\.ms-powerpoint"
            + "|vnd\\.openxmlformats-officedocument\\.(wordprocessingml\\.document|spreadsheetml\\.sheet"
            + "|presentationml\\.presentation)|vnd\\.oasis\\.opendocument\\.(text|spreadsheet|presentation)"
            + "|java-vm|x-java-class|java|x-sh|x-shellscript|x-python-code|toml|x-yaml|yaml|x-log)"
            + "|image/(png|jpeg|gif|svg\\+xml|webp|bmp|x-ms-bmp|tiff|heic|heif|avif)"
            + "|audio/(mpeg|mp4|x-m4a|mp4a-latm|ogg|wav|x-wav|vnd\\.wave|flac|x-flac)"
            + "|video/(mp4|mpeg|webm|quicktime)";

    private record Rule(Pattern key, Pattern value) {
    }

    private static final Map<String, List<Rule>> RULES = new LinkedHashMap<>();

    private static void rule(String kind, String key, String value) {
        RULES.computeIfAbsent(kind, k -> new ArrayList<>()).add(new Rule(Pattern.compile(key), Pattern.compile(value)));
    }

    /** What every probe of these names may also say about its setup and its end. */
    private static void probes(String kind, String names) {
        rule(kind, "(" + names + ")\\.setup", "failed|unsupported");
        rule(kind, "(" + names + ")\\.probe", "failed|unfinished|not run");
        rule(kind, "(" + names + ")\\.waited-for-fifo", "yes");
    }

    static {
        machine();
        host();
        environments();
        settings();
        copies();
        names();
        attributes();
        files();
        copyfile();
    }

    private static void machine() {
        rule("machine", "uname\\.s", "Darwin|Linux");
        rule("machine", "uname\\.m", "arm64|x86_64|aarch64");
        rule("machine", "kernel|macos|java", VERSION);
        rule("machine", "ulimit\\.open-files", NUMBER + "|unlimited");
        rule("machine", "c-compiler|built\\.(files|copyfile|settings)|volume\\.(exfat|cs|shm)", YN);
    }

    private static void host() {
        rule("host", "property\\.os\\.name", "Mac OS X|Linux");
        rule("host", "property\\.os\\.version", VERSION);
        rule("host", "property\\.os\\.arch", "aarch64|x86_64|amd64");
        rule("host", "property\\.(file\\.separator-is-slash|path\\.separator-is-colon|line\\.separator-is-LF"
                + "|user\\.dir-is-cwd)", YN);
        rule("host", "temporary\\.java\\.io\\.tmpdir-(ends-with-slash|under-var-folders|is-TMPDIR)", YN);
        rule("host", "file\\.(mime\\.types-exists|proc-exists|localtime\\.is-link|localtime\\.names-zoneinfo)", YN);
        String zoneinfo = "(/private)?/var/db/timezone/(tz/[0-9]{4}[a-z](\\.[0-9]{1,3}){0,3}/)?zoneinfo";
        rule("host", "file\\.localtime\\.up-to-zoneinfo", "(" + zoneinfo + "|(\\.\\.)?/usr/share/zoneinfo)/");
        rule("host", "file\\.zoneinfo", "link|folder|missing");
        rule("host", "file\\.zoneinfo\\.link-to", zoneinfo + "|/usr/share/zoneinfo\\.default");
        rule("host", "limit\\.open-files", NUMBER + "|12000 or more");
        probes("host", "property\\.user\\.dir-is-cwd|file\\.localtime|file\\.zoneinfo|limit\\.open-files");
    }

    private static void environments() {
        rule("env", "locale\\.(default|display|format|user\\.language|user\\.country)-is-asked", YN);
        rule("env", "locale\\.(default|display|format)\\.shape", SHAPE);
        rule("env", "encoding\\.(file\\.encoding|native\\.encoding|stdout\\.encoding|stderr\\.encoding"
                + "|stdin\\.encoding|sun\\.jnu\\.encoding|default-charset)", ENCODING);
        rule("env", "name\\.argument|name\\.listed\\.(stream|File\\.list)|name\\.created\\.listed", UNITS);
        rule("env", "name\\.created\\.result", OUTCOME);
        rule("env", "zone\\.(id-is-asked|id-is-GMT|id-is-GMT-or-UTC|TimeZone-agrees|is-localtime-link-tail)", YN);
        rule("env", "temporary\\.java\\.io\\.tmpdir-(ends-with-slash|under-var-folders|is-TMPDIR)", YN);
        rule("env", "temporary\\.confstr", "failed");
        rule("env", "temporary\\.confstr-(ends-with-slash|under-var-folders|writable|is-TMPDIR)", YN);
        rule("env", "codeset\\.setlocale", "accepted|refused");
        rule("env", "codeset\\.nl_langinfo", ENCODING);
        probes("env", "name\\.listed|name\\.created|zone\\.is-localtime-link-tail");
    }

    private static void settings() {
        rule("settings", "version\\.kern\\.osproductversion", VERSION);
        rule("settings", "version\\.uname\\.sysname", "Darwin");
        rule("settings", "version\\.uname\\.machine", "arm64|x86_64");
        rule("settings", "temporary\\.confstr", "failed");
        rule("settings", "temporary\\.confstr-(ends-with-slash|under-var-folders|writable|is-TMPDIR)", YN);
        rule("settings", "(preferred|current)\\.shape", SHAPE);
        rule("settings", "zone\\.CFTimeZone-is-localtime-link-tail", YN);
        rule("settings", "nfc\\.(212b|2126|f900|958|1e9b|ac00)\\.(decomposed|then-composed)", UNITS);
    }

    private static void copies() {
        String transfer = "copy\\.(FILE|LOCKED|APPEND_ONLY|UNREADABLE|COMPRESSED|LINK|DANGLING_LINK|EMPTY_FOLDER"
                + "|LOCKED_FOLDER|FULL_FOLDER|FIFO|SOCKET|HARD_LINKED)\\.(COPY|COPY_WITH_ATTRIBUTES|MOVE)";
        String replace = "replace\\.(decorated|locked|link-to-file|link-to-folder|empty-folder|full-folder|fifo)"
                + "\\.(COPY|COPY_WITH_ATTRIBUTES|MOVE)";
        String either = "(" + transfer + "|" + replace + ")\\.";
        probes("copy", transfer + "|" + replace);
        rule("copy", either + "result", OUTCOME);
        rule("copy", either + "source", "kept|gone");
        rule("copy", either + "target", "file|folder|link|fifo|socket|none");
        rule("copy", either + "flags", FLAGS);
        rule("copy", either + "xattr\\.(note|never|quarantine|finderinfo|resourcefork|onlink)",
                "kept|lost|changed|gone|old-target|setup failed");
        rule("copy", either + "acl", "kept|lost|changed|gone|old-target|setup failed");
        rule("copy", transfer + "\\.content", "same|empty|different|unreadable");
        rule("copy", transfer + "\\.mode", "same|" + PERMISSIONS);
        rule("copy", transfer + "\\.(modified|accessed)", "kept|kept-rounded|new");
        rule("copy", transfer + "\\.created", "kept|kept-rounded|as-modified|new");
        rule("copy", transfer + "\\.source-flags", FLAGS);
        rule("copy", transfer + "\\.links", NUMBER);
        rule("copy", replace + "\\.victim", "intact|changed|gone");
        rule("copy", replace + "\\.extra-files", YN);
        rule("copy", replace + "\\.content", "new|old|empty|different");
        rule("copy", replace + "\\.mode", PERMISSIONS);
        rule("copy", replace + "\\.modified", "source|old-target|new");
        rule("copy", replace + "\\.created", "source|old-target|new");
    }

    private static void names() {
        String moves = "case\\.(move|move-replace|move-atomic|copy|copy-replace|renameTo)";
        rule("names", "case\\.(exists|equals|matcher)", YN);
        rule("names", "case\\.compareTo", "-1|0|1");
        rule("names", "case\\.(isSameFile|createFile)", OUTCOME);
        rule("names", "case\\.(toRealPath|toRealPath-nofollow|getCanonicalPath)", SPELLED);
        rule("names", "(" + moves + "|case\\.(delete-other-case|move-folder-into-itself|hard-link-onto-other-name))"
                + "\\.result", OUTCOME);
        rule("names", "(" + moves + "|case\\.(delete-other-case|move-folder-into-itself|hard-link-onto-other-name))"
                + "\\.names", HOLDS);
        rule("names", moves + "\\.content", "same|different");
        rule("names", "case\\.move-folder-into-itself\\.inside-kept", YN);
        probes("names", moves + "|case\\.(exists|equals|matcher|compareTo|isSameFile|createFile|toRealPath"
                + "|toRealPath-nofollow|getCanonicalPath|delete-other-case|move-folder-into-itself"
                + "|hard-link-onto-other-name)");

        String form = "form\\.(nfc|nfd)-stored\\.";
        rule("names", form + "(exists-other|glob-other|matcher-other|equals)", YN);
        rule("names", form + "compareTo", "-1|0|1");
        rule("names", form + "(createFile-other|move-to-other\\.result)", OUTCOME);
        rule("names", form + "(directory-stream|File\\.list|File\\.listFiles|walk|move-to-other\\.names)", HOLDS);
        rule("names", form + "(toRealPath-other|toRealPath-other-nofollow)", SPELLED);
        String composition = "form\\.File\\.list-of-(212b|2126|f900|958|1e9b|ac00)\\.(stored-as-is|stored-decomposed)";
        rule("names", composition + "\\.(File\\.list|stream)", UNITS);
        probes("names", composition + "|" + form + "(exists-other|glob-other|matcher-other|equals|compareTo"
                + "|createFile-other|move-to-other|directory-stream|File\\.list|File\\.listFiles|walk"
                + "|toRealPath-other|toRealPath-other-nofollow)");

        String stream = "stream\\.(open-link-nofollow|chmod-link-nofollow|deleteFile-folder|deleteDirectory-link"
                + "|deleteFile-link|deleteDirectory-full|after-rename-of-folder)";
        rule("names", "stream\\.is-SecureDirectoryStream", YN);
        rule("names", stream + "\\.result", OUTCOME);
        rule("names", stream + "\\.(link-before|link-after|target-after)", PERMISSIONS);
        rule("names", stream + "\\.(folder-kept|link-kept|target-kept|inside-kept|moved-folder-kept|new-folder-kept)",
                YN);
        probes("names", "stream\\.is-SecureDirectoryStream|" + stream);

        String link = "link\\.(Files\\.delete|File\\.delete|move-over|walk-and-delete|chmod-nofollow"
                + "|setAttribute-mode-nofollow)";
        rule("names", link + "\\.result", OUTCOME);
        rule("names", link + "\\.link", "kept|gone");
        rule("names", link + "\\.target", "intact|changed|gone");
        rule("names", link + "\\.(link-before|link-after|target-after)", PERMISSIONS);
        String folder = "folder\\.(File\\.delete-empty|File\\.delete-full|Files\\.delete-full"
                + "|File\\.renameTo-empty-folder)";
        rule("names", folder + "\\.result", OUTCOME);
        rule("names", folder + "\\.(folder-kept|inside-kept)", YN);
        rule("names", folder + "\\.names", HOLDS);
        probes("names", link + "|" + folder);
    }

    private static void attributes() {
        String times = "time\\.(created-equals-modified-when-new|created-after-a-write|set-modified-older"
                + "|setTimes-created-older|setTimes-created-after-modified|setTimes-all-three"
                + "|setAttribute-creationTime|before-1970|link-setTimes-nofollow|secure-stream-setTimes-created"
                + "|of-dev-null|of-dev|of-root|of-fifo|set-on-mode-000|set-on-socket|chmod-on-mode-000"
                + "|chmod-on-socket)";
        rule("attrs", "view\\.names", VIEWS);
        rule("attrs", "time\\.created-equals-modified-when-new", YN);
        rule("attrs", "time\\.created-after-a-write\\.(created|modified)", "unchanged|other");
        rule("attrs", times + "\\.result", OUTCOME);
        rule("attrs", times + "\\.(modified|accessed|created|link-modified|link-created)", TIME);
        rule("attrs", "time\\.link-setTimes-nofollow\\.target", "unchanged|other");
        rule("attrs", "time\\.of-(dev-null|dev|root)\\.(created-equals-modified|created-is-epoch)", YN);
        rule("attrs", "time\\.chmod-on-(mode-000|socket)\\.mode", PERMISSIONS);
        probes("attrs", "view\\.names|" + times);

        rule("attrs", "link\\.read", "as-made|other");
        rule("attrs", "link\\.permissions", PERMISSIONS);
        rule("attrs", "link\\.(read-not-a-link|createLink-to-folder|loop-toRealPath|loop-read|chain-of-33"
                + "|createLink-to-link-is-link\\.result)", OUTCOME);
        rule("attrs", "link\\.(isSameFile-hard|createLink-to-link-is-link\\.is-link|loop-exists\\.exists"
                + "|loop-exists\\.notExists)", YN);
        rule("attrs", "link\\.(tmp-toRealPath|tmp-getCanonicalPath)", "/tmp|/private/tmp");
        rule("attrs", "link\\.dot-dot-after-link\\.(follow|nofollow)", "of-the-link|of-the-target|other");
        rule("attrs", "hidden\\.(dot|flag)|access\\.locked-file\\.(readable|writable|canWrite)", YN);
        probes("attrs", "link\\.(read|permissions|read-not-a-link|createLink-to-folder|loop-toRealPath|loop-read"
                + "|chain-of-33|createLink-to-link-is-link|isSameFile-hard|loop-exists|tmp-toRealPath"
                + "|tmp-getCanonicalPath|dot-dot-after-link)|hidden\\.(dot|flag)|access\\.locked-file");

        rule("attrs", "store\\.(here|dev)\\.type", FILE_SYSTEM);
        rule("attrs", "store\\.(here|dev)\\.(name-is-device|toString-is-mount-then-name|read-only)", YN);
        rule("attrs", "store\\.sizes\\.(usable-positive|total-at-least-usable|File-usable-matches)", YN);
        rule("attrs", "store\\.sizes\\.block", NUMBER);
        rule("attrs", "store\\.views", VIEWS);
        rule("attrs", "store\\.of-missing", OUTCOME);
        probes("attrs", "store\\.(here|dev|sizes|views|of-missing)");

        rule("attrs", "content-type\\." + EXTENSION, CONTENT_TYPE);
        probes("attrs", "content-type\\." + EXTENSION);

        String errors = "error\\.(delete-full-folder|delete-missing|deleteIfExists-under-a-file|create-under-a-file"
                + "|create-existing|read-folder|write-folder|list-file|move-file-onto-folder|move-folder-into-itself"
                + "|FileInputStream-folder|FileInputStream-missing|FileOutputStream-no-parent"
                + "|createNewFile-no-parent|delete-in-read-only-folder|read-in-closed-folder|open-fifo-as-folder"
                + "|delete-acl-denied|(uchg|uappnd)\\.(write|delete|File\\.delete))";
        rule("attrs", errors, OUTCOME);
        rule("attrs", "error\\.exists-in-closed-folder\\.(exists|notExists)", YN);
        probes("attrs", errors + "|error\\.exists-in-closed-folder");

        String limits = "limit\\.name-(61x255|61x256|e9x255|e9x256|4e00x255|1f600x127|1f600x128)";
        rule("attrs", limits, "created|refused( " + ERRNO + ")?");
        rule("attrs", "limit\\.path-bytes", NUMBER + "|20000 or more");
        probes("attrs", limits + "|limit\\.path-bytes");
    }

    private static void files() {
        String subject = "(file|unreadable|link|dangling|folder|closed|unsearchable|fifo|socket)";
        rule("files", "errno\\.(ENOTEMPTY|ELOOP|EILSEQ|ENAMETOOLONG|ENOTSUP|EOPNOTSUPP)", NUMBER);
        rule("files", "limit\\.open-files\\.(soft|hard)", "[0-9]{1,12}|unlimited");
        rule("files", "volume\\.type", FILE_SYSTEM);
        rule("files", "volume\\.block", "[0-9]{1,8}");
        rule("files", "volume\\.(read-only|usable-positive|statvfs-usable-matches-statfs)", YN);
        rule("files", "volume\\.(statfs|statvfs)", RESULT);

        String created = "created\\.(" + subject + "|root|dev|dev-null)";
        rule("files", created + "\\.(lstat|getattrlist)", RESULT);
        rule("files", created + "\\.(birthtime|getattrlist-relation)", "epoch|as-modified|as-changed|other");
        rule("files", created + "\\.(getattrlist-returned|getattrlist-as-stat)", YN);

        String held = "open\\.(symlink|evtonly)\\." + subject;
        rule("files", held + "\\.(result|fstat|flistxattr|fchmod|futimens|fsetattrlist-created|freadlink"
                + "|readlinkat-empty)", RESULT);
        String path = "path\\.(chmod|utimensat|set-created)\\.(file|unreadable|socket)";
        rule("files", path + "\\.result", RESULT);
        String folder = "(folder|closed|unsearchable)";
        rule("files", "open\\.search\\." + folder + "\\.result", RESULT);
        rule("files", "list\\." + folder + "\\.open", RESULT);
        rule("files", "list\\." + folder + "\\.(dup-first|dup-second|dup-rewound|openat-first|openat-second)",
                NUMBER + "|" + ERRNO);

        String link = "link\\.(fchmodat-nofollow|fchmod-symlink-fd)";
        rule("files", "link\\.open-nofollow\\.result|" + link + "\\.(result|setup-open)", RESULT);
        rule("files", link + "\\.(link-before|link-after|target-after)", OCTAL);
        String unlink = "unlink\\.(folder|unlinkat-folder|empty-folder)";
        rule("files", unlink + "\\.result", RESULT);
        rule("files", unlink + "\\.folder-kept", YN);

        String rename = "rename\\.(exclusive-onto-existing|exclusive-onto-missing|exclusive-case-only"
                + "|plain-case-only|exclusive-onto-own-link|plain-onto-own-link)";
        rule("files", rename + "\\.result", RESULT);
        rule("files", rename + "\\.names", "none|other|(B|C|a|b|c|twin)( (B|C|a|b|c|twin))*");
        String stored = "name\\.(other-case|nfc-asked-by-nfd|nfd-asked-by-nfc|link-other-case)";
        rule("files", stored + "\\.(getattrlist|realpath)", "as-stored|as-asked|as-target|other|" + ERRNO);
        rule("files", "name\\.invalid-bytes\\.create", RESULT);

        rule("files", "times\\.(utimes-older|set-created|set-created-on-link)\\.result", RESULT);
        rule("files", "times\\.utimes-older\\.created", "as-modified|unchanged|other");
        rule("files", "times\\.set-created\\.created", "as-set|as-modified|other");
        rule("files", "times\\.set-created\\.modified", "as-set|as-created|other");
        rule("files", "times\\.set-created-on-link\\.link", "as-set|unchanged|other");
        rule("files", "times\\.set-created-on-link\\.target", "as-set|unchanged|other");

        rule("files", "(" + created + "|" + held + "|" + path + "|open\\.search\\." + folder + "|list\\." + folder
                + "|link\\.open-nofollow|" + link + "|" + unlink + "|" + rename + "|" + stored
                + "|name\\.invalid-bytes|times\\.set-created|times\\.set-created-on-link)\\.setup", "failed");
    }

    private static void copyfile() {
        String way = "(xattr|acl|stat|metadata|staged|locked|append|inherit|existing|folder|link)";
        rule("copyfile", way + "\\.(result|compare)", RESULT);
        rule("copyfile", way + "\\.setup", "failed|" + ERRNO);
        rule("copyfile", way + "\\.setup\\.(note|never|quarantine|finderinfo|resourcefork|acl|mode|modified|created"
                + "|flags)", "failed|" + ERRNO);
        rule("copyfile", way + "\\.xattr\\.(note|never|quarantine|finderinfo|resourcefork|onlink)",
                "same|changed|lost|added|unreadable");
        rule("copyfile", way + "\\.acl", "same|changed|lost|added|none-at-source|unreadable");
        rule("copyfile", way + "\\.acl-entries", NUMBER);
        rule("copyfile", way + "\\.(source-flags|flags)", "0x[0-9a-f]{1,8}");
        rule("copyfile", way + "\\.(source-mode|mode)", OCTAL);
        rule("copyfile", way + "\\.(modified|created)", "same|rounded|new");
        rule("copyfile", "staged\\.step\\.(fchmod|xattr|futimens|created|acl|flags|rename)", RESULT);
        rule("copyfile", "(locked|append)\\.rename-the-copy|link\\.setxattr", RESULT);
        rule("copyfile", "inherit\\.new-file-entries", NUMBER);
        rule("copyfile", "existing\\.own-kept", YN);
    }

    // ---- the log ---------------------------------------------------------------

    private static final class Section {
        String status = "not run";
        final Map<String, String> facts = new LinkedHashMap<>();

        boolean complete() {
            return status.equals("complete");
        }
    }

    private static final Pattern FACT = Pattern.compile("([A-Za-z0-9_./-]+) = (.*)");

    private static final List<String> VOLUME_KINDS = List.of("copy", "names", "attrs", "files", "copyfile");

    private static List<String> sections(boolean mac) {
        List<String> sections = new ArrayList<>(List.of("machine", "host", "env.lc-all-c", "env.lang-is-utf8",
                "env.lang-is-latin1", "env.no-locale", "env.tz-tokyo", "env.tz-unknown", "env.tz-empty",
                "env.tz-unset", "env.tmpdir-moved"));
        if (mac) {
            sections.addAll(List.of("settings", "settings.lang-is"));
        }
        for (String volume : mac ? List.of("same", "exfat", "cs") : List.of("same", "shm")) {
            for (String kind : VOLUME_KINDS) {
                if (mac || !kind.startsWith("copyfile") && !kind.equals("files")) {
                    sections.add(kind + "." + volume);
                }
            }
        }
        return sections;
    }

    private static Map<String, Section> read(List<String> log, List<String> expected) {
        Map<String, Section> sections = new LinkedHashMap<>();
        for (String name : expected) {
            sections.put(name, new Section());
        }
        Section open = null;
        for (String line : log) {
            if (line.startsWith("== ")) {
                String[] words = line.split(" ");
                Section named = words.length > 2 ? sections.get(words[2]) : null;
                open = null;
                if (named == null) {
                    continue;
                }
                if (words[1].equals("begin")) {
                    named.status = "interrupted";
                    open = named;
                } else if (words.length > 3 && words[1].equals("end")) {
                    named.status = switch (words[3]) {
                        case "complete" -> "complete";
                        case "timed-out" -> "timed out";
                        case "interrupted" -> "interrupted";
                        default -> "failed";
                    };
                } else if (words.length > 3 && words[1].equals("skip")) {
                    named.status = switch (words[3]) {
                        case "no-compiler" -> "skipped, no C compiler";
                        case "build-failed" -> "skipped, C build failed";
                        default -> "skipped, volume not available";
                    };
                }
            } else if (open != null) {
                Matcher fact = FACT.matcher(line);
                if (fact.matches()) {
                    String value = fact.group(2).strip();
                    open.facts.merge(fact.group(1), value,
                            (first, second) -> first.equals(second) ? first : "said twice: " + first);
                }
            }
        }
        return sections;
    }

    /** The value to post for a key of a section, or null when no rule knows the key. */
    private static String checked(String section, String key, String value) {
        String kind = section.split("\\.", 2)[0];
        String found = null;
        for (Rule rule : RULES.get(kind)) {
            if (rule.key.matcher(key).matches()) {
                if (rule.value.matcher(value).matches()) {
                    return value;
                }
                found = UNEXPECTED;
            }
        }
        return found;
    }

    // ---- the report ------------------------------------------------------------

    private static String report(Map<String, Section> sections) {
        Map<String, Map<String, String>> posted = new LinkedHashMap<>();
        int leftOut = 0;
        for (var section : sections.entrySet()) {
            Map<String, String> lines = new LinkedHashMap<>();
            for (var fact : section.getValue().facts.entrySet()) {
                if (fact.getKey().startsWith("private.")) {
                    continue;
                }
                String value = checked(section.getKey(), fact.getKey(), fact.getValue());
                if (value == null) {
                    leftOut++;
                } else {
                    lines.put(fact.getKey(), value);
                }
            }
            posted.put(section.getKey(), lines);
        }

        List<String> missing = sections.entrySet().stream()
                .filter(section -> !section.getValue().complete()).map(Map.Entry::getKey).toList();
        StringBuilder out = new StringBuilder("brolga #526 probe results\n");
        out.append("sections.missing = ").append(missing.isEmpty() ? "none" : String.join(", ", missing)).append('\n');
        out.append("report.lines-left-out = ").append(leftOut).append('\n');
        out.append("# A volume other than \"same\" lists only the lines that differ from it.\n");

        for (var section : sections.entrySet()) {
            String name = section.getKey();
            out.append('\n').append(name).append(".section = ").append(section.getValue().status).append('\n');
            Map<String, String> lines = posted.get(name);
            String base = name.substring(0, Math.max(0, name.lastIndexOf('.'))) + ".same";
            boolean differences = VOLUME_KINDS.contains(name.split("\\.", 2)[0]) && !name.equals(base)
                    && section.getValue().complete() && sections.get(base).complete();
            for (var line : lines.entrySet()) {
                boolean same = differences && !line.getValue().equals(UNEXPECTED)
                        && line.getValue().equals(posted.get(base).get(line.getKey()));
                if (!same) {
                    out.append(name).append('.').append(line.getKey()).append(" = ").append(line.getValue())
                            .append('\n');
                }
            }
            if (differences) {
                for (String key : posted.get(base).keySet()) {
                    if (!lines.containsKey(key)) {
                        out.append(name).append('.').append(key).append(" = not reported\n");
                    }
                }
            }
        }
        compare(sections, out);
        return out.toString();
    }

    // ---- comparisons of private values -----------------------------------------

    private static String secret(Map<String, Section> sections, String section, String key) {
        Section found = sections.get(section);
        return found == null ? null : found.facts.get("private." + key);
    }

    private static void compared(StringBuilder out, String key, Boolean answer) {
        out.append("compare.").append(key).append(" = ")
                .append(answer == null ? "not compared" : answer ? "yes" : "no").append('\n');
    }

    private static Boolean equal(String a, String b) {
        return a == null || b == null ? null : a.equals(b);
    }

    /** The language, script or country of a locale name such as {@code zh-Hans-CN}. */
    private static String part(String locale, String want) {
        if (locale == null) {
            return null;
        }
        String[] parts = locale.replaceFirst("@.*", "").split("[-_]");
        if (want.equals("language")) {
            return parts[0];
        }
        String shape = want.equals("script") ? "[A-Z][a-z]{3}" : "[A-Z]{2}|[0-9]{3}";
        for (int i = 1; i < parts.length; i++) {
            if (parts[i].matches(shape)) {
                return parts[i];
            }
        }
        return "";
    }

    private static Boolean near(String a, String b) {
        if (a == null || b == null || !a.matches("[0-9]{1,18}") || !b.matches("[0-9]{1,18}")) {
            return null;
        }
        long other = Long.parseLong(b);
        return Math.abs(Long.parseLong(a) - other) <= other / 100 + (1L << 26);
    }

    private static String folder(String path) {
        return path == null ? null : path.replaceAll("(?<=.)/+$", "");
    }

    private static void compare(Map<String, Section> sections, StringBuilder out) {
        out.append('\n');
        String preferred = secret(sections, "settings", "preferred");
        String current = secret(sections, "settings", "current");
        for (String want : List.of("language", "script", "country")) {
            String value = secret(sections, "env.no-locale", "user." + want);
            String format = secret(sections, "env.no-locale", "user." + want + ".format");
            compared(out, "user." + want + ".is-empty", equal(value, value == null ? null : ""));
            compared(out, "user." + want + ".equals-preferred", equal(value, part(preferred, want)));
            compared(out, "user." + want + ".equals-current", equal(value, part(current, want)));
            compared(out, "user." + want + ".format.is-empty", equal(format, format == null ? null : ""));
            compared(out, "user." + want + ".format.equals-current", equal(format, part(current, want)));
        }
        String otherPreferred = secret(sections, "settings.lang-is", "preferred");
        String otherCurrent = secret(sections, "settings.lang-is", "current");
        Boolean unchanged = preferred == null || current == null || otherPreferred == null || otherCurrent == null
                ? null : preferred.equals(otherPreferred) && current.equals(otherCurrent);
        compared(out, "CoreFoundation-same-under-LANG", unchanged);
        compared(out, "confstr-is-java.io.tmpdir", equal(folder(secret(sections, "settings", "confstr")),
                folder(secret(sections, "host", "java.io.tmpdir"))));
        for (String name : sections.keySet()) {
            if (name.startsWith("files.")) {
                String volume = name.substring(name.indexOf('.') + 1);
                for (String size : List.of("usable", "total")) {
                    compared(out, volume + ".store." + size + "-matches-statfs",
                            near(secret(sections, "attrs." + volume, "store." + size),
                                    secret(sections, name, "statfs." + size)));
                }
            }
        }
    }

    private static void keys() {
        RULES.forEach((kind, rules) -> rules.forEach(
                rule -> System.out.println(kind + "\t" + rule.key.pattern() + "\t" + rule.value.pattern())));
    }

    public static void main(String[] args) throws IOException {
        if (args[0].equals("keys")) {
            keys();
            return;
        }
        List<String> log = new String(System.in.readAllBytes(), StandardCharsets.ISO_8859_1).lines().toList();
        System.out.print(report(read(log, sections(args[0].equals("mac")))));
    }
}
