package java.nio.file;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import brolga.internal.NativeFiles;
import brolga.internal.RealPaths;
import brolga.internal.StartDirectory;

/**
 * A path held as its normalized text: no repeated or trailing `/`. The empty path has one empty
 * name; the root has none.
 */
final class UnixPath implements Path {
    private final String path;
    private String[] names;

    private UnixPath(String path) {
        this.path = path;
    }

    static UnixPath of(String first, String... more) {
        StringBuilder joined = new StringBuilder(first);
        for (String segment : more) {
            if (!segment.isEmpty()) {
                if (joined.length() > 0) {
                    joined.append('/');
                }
                joined.append(segment);
            }
        }
        return new UnixPath(normalizeAndCheck(joined.toString()));
    }

    private static String normalizeAndCheck(String input) {
        if (input.indexOf('\0') >= 0) {
            throw new InvalidPathException(input, "Nul character not allowed");
        }
        StringBuilder out = new StringBuilder(input.length());
        char previous = 0;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c != '/' || previous != '/') {
                out.append(c);
            }
            previous = c;
        }
        if (out.length() > 1 && out.charAt(out.length() - 1) == '/') {
            out.setLength(out.length() - 1);
        }
        String normalized = out.toString();
        if (!NativeFiles.encodable(normalized)) {
            throw new InvalidPathException(normalized,
                    "Malformed input or input contains unmappable characters");
        }
        return normalized;
    }

    /**
     * The bytes system calls use. The empty path names the folder relative paths start from,
     * which is the working directory unless a {@code -Duser.dir} option named another.
     */
    byte[] systemPath() {
        if (!isAbsolute() && StartDirectory.redirected()) {
            return NativeFiles.path(((UnixPath) toAbsolutePath()).path);
        }
        return NativeFiles.path(path.isEmpty() ? "." : path);
    }

    private String[] names() {
        if (names == null) {
            if (path.equals("/")) {
                names = new String[0];
            } else {
                names = (isAbsolute() ? path.substring(1) : path).split("/", -1);
            }
        }
        return names;
    }

    private static UnixPath join(boolean absolute, List<String> parts) {
        return new UnixPath((absolute ? "/" : "") + String.join("/", parts));
    }

    /** {@code path} as a path of this file system. A program's own {@code Path} class is refused. */
    static UnixPath of(Path path) {
        if (Objects.requireNonNull(path) instanceof UnixPath unix) {
            return unix;
        }
        throw new ProviderMismatchException();
    }

    @Override
    public boolean isAbsolute() {
        return path.startsWith("/");
    }

    @Override
    public FileSystem getFileSystem() {
        return FileSystems.getDefault();
    }

    @Override
    public Path getRoot() {
        return isAbsolute() ? new UnixPath("/") : null;
    }

    @Override
    public Path getFileName() {
        String[] n = names();
        if (n.length == 0) {
            return null;
        }
        if (n.length == 1 && !isAbsolute()) {
            return this;
        }
        return new UnixPath(n[n.length - 1]);
    }

    @Override
    public Path getParent() {
        String[] n = names();
        if (n.length == 0) {
            return null;
        }
        if (n.length == 1) {
            return getRoot();
        }
        int slash = path.lastIndexOf('/');
        return new UnixPath(slash == 0 ? "/" : path.substring(0, slash));
    }

    @Override
    public int getNameCount() {
        return names().length;
    }

    @Override
    public Path getName(int index) {
        String[] n = names();
        if (index < 0 || index >= n.length) {
            throw new IllegalArgumentException();
        }
        return new UnixPath(n[index]);
    }

    @Override
    public Path subpath(int beginIndex, int endIndex) {
        String[] n = names();
        if (beginIndex < 0 || beginIndex >= n.length || endIndex > n.length || beginIndex >= endIndex) {
            throw new IllegalArgumentException();
        }
        return join(false, List.of(n).subList(beginIndex, endIndex));
    }

    @Override
    public boolean startsWith(Path other) {
        if (!(Objects.requireNonNull(other) instanceof UnixPath that) || that.isAbsolute() != isAbsolute()) {
            return false;
        }
        String[] mine = names();
        String[] theirs = that.names();
        if (theirs.length > mine.length) {
            return false;
        }
        for (int i = 0; i < theirs.length; i++) {
            if (!theirs[i].equals(mine[i])) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean endsWith(Path other) {
        if (!(Objects.requireNonNull(other) instanceof UnixPath that)) {
            return false;
        }
        if (that.isAbsolute()) {
            return equals(that);
        }
        String[] mine = names();
        String[] theirs = that.names();
        if (theirs.length > mine.length) {
            return false;
        }
        int offset = mine.length - theirs.length;
        for (int i = 0; i < theirs.length; i++) {
            if (!theirs[i].equals(mine[offset + i])) {
                return false;
            }
        }
        return true;
    }

    @Override
    public Path normalize() {
        List<String> kept = new ArrayList<>();
        for (String name : names()) {
            if (name.isEmpty() || name.equals(".")) {
                continue;
            }
            if (name.equals("..")) {
                if (!kept.isEmpty() && !kept.get(kept.size() - 1).equals("..")) {
                    kept.remove(kept.size() - 1);
                    continue;
                }
                if (isAbsolute()) {
                    continue;
                }
            }
            kept.add(name);
        }
        return join(isAbsolute(), kept);
    }

    @Override
    public Path relativize(Path other) {
        UnixPath that = of(other);
        if (isAbsolute() != that.isAbsolute()) {
            throw new IllegalArgumentException("'other' is different type of Path");
        }
        if (path.isEmpty()) {
            return that;
        }
        UnixPath base = (UnixPath) normalize();
        UnixPath target = (UnixPath) that.normalize();
        String[] from = base.path.isEmpty() ? new String[0] : base.names();
        String[] to = target.path.isEmpty() ? new String[0] : target.names();
        int common = 0;
        while (common < from.length && common < to.length && from[common].equals(to[common])) {
            common++;
        }
        List<String> result = new ArrayList<>();
        for (int i = common; i < from.length; i++) {
            if (from[i].equals("..")) {
                throw new IllegalArgumentException("Unable to compute relative  path from "
                        + path + " to " + that.path);
            }
            result.add("..");
        }
        for (int i = common; i < to.length; i++) {
            result.add(to[i]);
        }
        return join(false, result);
    }

    @Override
    public Path resolve(Path other) {
        UnixPath that = of(other);
        if (that.isAbsolute() || path.isEmpty()) {
            return that;
        }
        if (that.path.isEmpty()) {
            return this;
        }
        return new UnixPath(path.equals("/") ? "/" + that.path : path + "/" + that.path);
    }

    @Override
    public Path toAbsolutePath() {
        if (isAbsolute()) {
            return this;
        }
        return of(StartDirectory.path()).resolve(this);
    }

    @Override
    public Path toRealPath(LinkOption... options) throws IOException {
        boolean follow = true;
        for (LinkOption option : options) {
            if (Objects.requireNonNull(option) == LinkOption.NOFOLLOW_LINKS) {
                follow = false;
            }
        }
        UnixPath absolute = (UnixPath) toAbsolutePath();
        return new UnixPath(follow
                ? RealPaths.real(absolute.path, path)
                : RealPaths.unresolved(absolute.path));
    }

    private byte[] bytes() {
        return path.getBytes(NativeFiles.pathCharset());
    }

    @Override
    public int compareTo(Path other) {
        byte[] mine = bytes();
        byte[] theirs = ((UnixPath) Objects.requireNonNull(other)).bytes();
        int n = Math.min(mine.length, theirs.length);
        for (int i = 0; i < n; i++) {
            int a = mine[i] & 0xff;
            int b = theirs[i] & 0xff;
            if (a != b) {
                return a - b;
            }
        }
        return mine.length - theirs.length;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof UnixPath that && path.equals(that.path);
    }

    /** Computed over the encoded bytes, as the JVM computes it. */
    @Override
    public int hashCode() {
        int h = 0;
        for (byte b : bytes()) {
            h = 31 * h + (b & 0xff);
        }
        return h;
    }

    @Override
    public String toString() {
        return path;
    }
}
