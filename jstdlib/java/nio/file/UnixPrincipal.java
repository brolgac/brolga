package java.nio.file;

import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.UserPrincipal;
import brolga.internal.NativeFiles;

/** A user or group known by its numeric id; the name comes from the system's user and group tables. */
class UnixPrincipal implements UserPrincipal {
    private final int id;
    private String name;

    private UnixPrincipal(int id) {
        this.id = id;
    }

    /** A group. Its class differs from a user's, so a user never equals a group of the same id. */
    private static final class Group extends UnixPrincipal implements GroupPrincipal {
        Group(int id) {
            super(id);
        }

        @Override
        boolean isGroup() {
            return true;
        }
    }

    static UnixPrincipal user(int id) {
        return new UnixPrincipal(id);
    }

    static UnixPrincipal group(int id) {
        return new Group(id);
    }

    boolean isGroup() {
        return false;
    }

    int id() {
        return id;
    }

    @Override
    public String getName() {
        if (name == null) {
            String found = NativeFiles.principalName(isGroup(), id);
            name = found != null ? found : Integer.toString(id);
        }
        return name;
    }

    @Override
    public boolean equals(Object other) {
        return this == other
                || other instanceof UnixPrincipal that && that.isGroup() == isGroup() && that.id == id;
    }

    @Override
    public int hashCode() {
        return id;
    }

    @Override
    public String toString() {
        return getName();
    }
}
